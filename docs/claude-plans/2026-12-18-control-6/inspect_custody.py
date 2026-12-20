#!/usr/bin/env python3
"""Metadata-only custody inspection. Lock with volume UNMOUNTED, anchor the hash,
THEN mount, run --phase lock, then open. Private bytes and digests are never printed.
"""
import argparse
import hashlib
import json
import os
import re
import stat
import subprocess

ORDER = ("generation", "export", "scoring", "review", "lock", "open")
MIN_CHECKS = 5
BLIND_CRITICAL = re.compile(r"key|secret|sidecar|receipt|raw|response|run", re.I)
BAD_NAMES = re.compile(r"key|secret|receipt|mapping|arm|placement|seal|lock|anchor|ledger|delivered|recheck|exclusions|baseline|candidate|manifest|leak|raw|response", re.I)
CLOUD = re.compile(r"Mobile Documents|CloudStorage|OneDrive|Dropbox|Google Drive|GoogleDrive|Box|iCloud", re.I)
DEFAULT_FORBID_KEYS = frozenset(("stratum", "sourceLevel", "answerableFromCompanion", "fixtureId"))
HEX = re.compile(r"[0-9a-fA-F]{64}\Z")


def sha(path):
    digest = hashlib.sha256()
    with open(path, "rb") as stream:
        for chunk in iter(lambda: stream.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def under(child, parent):
    child, parent = os.path.realpath(child), os.path.realpath(parent)
    return child == parent or child.startswith(parent.rstrip(os.sep) + os.sep)


def layout(path):
    """Strict schema, including unknown-key rejection at every level."""
    try:
        with open(path, encoding="utf-8") as stream:
            value = json.load(stream)
        if not isinstance(value, dict) or set(value) - {"repo", "volume", "private", "packets", "scorerWorkspaces"}:
            raise ValueError()
        repo = value["repo"]
        if isinstance(repo, str):
            repo = [repo]
        if not isinstance(repo, list) or not repo or any(not isinstance(p, str) or not os.path.isabs(p) for p in repo):
            raise ValueError()
        value["repo"] = repo
        volume = value["volume"]
        if not isinstance(volume, dict) or set(volume) != {"image", "mountpoint"}:
            raise ValueError()
        if any(not isinstance(p, str) or not os.path.isabs(p) for p in volume.values()):
            raise ValueError()
        private = value["private"]
        if not isinstance(private, list):
            raise ValueError()
        names = set()
        for item in private:
            if (not isinstance(item, dict) or set(item) - {"name", "path", "kind", "insideVolume", "existsFrom"}
                    or not isinstance(item["name"], str) or not item["name"] or item["name"] in names
                    or not isinstance(item["path"], str) or not os.path.isabs(item["path"])
                    or item["kind"] not in ("file", "dir")
                    or type(item.get("insideVolume", False)) is not bool
                    or item.get("existsFrom", "generation") not in ORDER):
                raise ValueError()
            names.add(item["name"])
        for key in ("packets", "scorerWorkspaces"):
            paths = value[key]
            if not isinstance(paths, list) or any(not isinstance(p, str) or not os.path.isabs(p) for p in paths):
                raise ValueError()
        return value
    except (OSError, ValueError, TypeError, KeyError):
        raise ValueError("invalid layout") from None


def mount_info(runner):
    try:
        result = runner(["hdiutil", "info"], capture_output=True, text=True, timeout=30)
        if result.returncode != 0 or not result.stdout or not result.stdout.strip():
            return None
        return result.stdout
    except Exception:
        return None


def image_paths(info):
    return re.findall(r"^\s*image-path\s*:\s*(.*)$", info or "", re.I | re.M)


def forbidden_key(value, names):
    if isinstance(value, dict):
        return any(key in names or forbidden_key(child, names) for key, child in value.items())
    if isinstance(value, list):
        return any(forbidden_key(child, names) for child in value)
    return False


def packet_key_violation(path, names):
    try:
        with open(path, encoding="utf-8") as stream:
            if path.endswith(".jsonl"):
                return any(forbidden_key(json.loads(line), names) for line in stream if line.strip())
            return forbidden_key(json.load(stream), names)
    except (OSError, ValueError, UnicodeError):
        return True


def load_seals(paths, volume):
    private, allowed = set(), set()
    for path in paths:
        if not os.path.isabs(path) or under(path, volume["mountpoint"]):
            raise ValueError("invalid seal")
        try:
            with open(path, encoding="utf-8") as stream:
                seal = json.load(stream)
            key = seal["armKeySha256"]
            packets = seal["packetFiles"]
            if not isinstance(key, str) or not HEX.fullmatch(key) or not isinstance(packets, list) or not packets:
                raise ValueError()
            private.add(key.lower())
            sidecar = seal.get("placementSidecarSha256")
            if sidecar is not None:
                if not isinstance(sidecar, str) or not HEX.fullmatch(sidecar):
                    raise ValueError()
                private.add(sidecar.lower())
            for packet in packets:
                digest = packet["sha256"]
                if not isinstance(digest, str) or not HEX.fullmatch(digest):
                    raise ValueError()
                allowed.add(digest.lower())
        except (OSError, ValueError, KeyError, TypeError):
            raise ValueError("invalid seal") from None
    return private, allowed


def main(argv=None, runner=subprocess.run, volumes_dir="/Volumes"):
    parser = argparse.ArgumentParser()
    parser.add_argument("--layout", required=True)
    parser.add_argument("--phase", required=True, choices=ORDER)
    parser.add_argument("--seal", action="append", default=[])
    parser.add_argument("--allow-digest", action="append", default=[])
    parser.add_argument("--lock-record")
    parser.add_argument("--forbid-key", action="append", default=[])
    args = parser.parse_args(argv)
    results = []

    def check(name, ok, detail=""):
        results.append(bool(ok))
        print(("PASS " if ok else "FAIL ") + name + (" :: " + detail if detail else ""))

    try:
        data = layout(args.layout)
    except ValueError:
        check("layout schema", False, "invalid layout")
        print("SUMMARY 0/1 checks passed; FAILURES PRESENT")
        return 1
    phase = args.phase
    volume, repo = data["volume"], data["repo"]
    check("private evidence present", bool(data["private"]))
    check("packet directories present", bool(data["packets"]) or phase not in ("export", "scoring", "review"))
    check("scorer workspaces present", bool(data["scorerWorkspaces"]) or phase not in ("scoring", "review"))
    check("scoring seals present", bool(args.seal) or phase not in ("scoring", "review"))
    check("allow digests valid", all(HEX.fullmatch(v) for v in args.allow_digest))
    try:
        known_private, allowed = load_seals(args.seal, volume)
        allowed.update(v.lower() for v in args.allow_digest if HEX.fullmatch(v))
        check("seal metadata", True)
    except ValueError:
        known_private, allowed = set(), set()
        check("seal metadata", False, "invalid seal")
    info = mount_info(runner)
    mountpoint = volume["mountpoint"]
    images = image_paths(info)
    mounted = info is not None and (
        any(os.path.realpath(volume["image"]) == os.path.realpath(p.strip()) for p in images)
        or os.path.ismount(mountpoint))
    if phase in ("scoring", "review"):
        check("volume UNMOUNTED", info is not None and not mounted, "could not tell" if info is None else "")
        check("no disk image attached", info is not None and not images,
              "could not tell" if info is None else str(len(images)) + " attached")
        check("declared mountpoint unmounted", not os.path.ismount(mountpoint))
        try:
            clones = sum(bool(re.fullmatch(re.escape(os.path.basename(mountpoint)) + r" [0-9]+", name))
                         for name in os.listdir(volumes_dir) if os.path.isdir(os.path.join(volumes_dir, name)))
            check("no numbered alternate mount", clones == 0, str(clones) + " found")
        except OSError:
            check("no numbered alternate mount", False, "could not tell")
    elif phase == "lock":
        check("lock record before mounting", not mounted or bool(args.lock_record and os.path.isfile(args.lock_record)))
    elif phase == "open":
        check("lock record exists", bool(args.lock_record and os.path.isfile(args.lock_record)))
    if phase in ("generation", "export", "open") and any(
            item.get("insideVolume", False) and ORDER.index(phase) >= ORDER.index(item.get("existsFrom", "generation"))
            for item in data["private"]):
        check("volume MOUNTED for due private items", info is not None and mounted)
    if mounted:
        check("volume excluded from Spotlight", os.path.isfile(os.path.join(mountpoint, ".metadata_never_index")))

    private_inodes = set()
    for item in data["private"]:
        name, path = item["name"], item["path"]
        inside = item.get("insideVolume", False)
        check(name + ": blind critical inside volume", not BLIND_CRITICAL.search(name) or inside)
        if inside and phase in ("generation", "export", "lock", "open"):
            check(name + ": inside declared mount", under(path, mountpoint))
        if inside and (phase in ("scoring", "review") or (phase == "lock" and not mounted)):
            check(name + ": unreachable", not os.path.lexists(path) and not os.path.exists(path))
            continue
        if ORDER.index(phase) < ORDER.index(item.get("existsFrom", "generation")):
            continue
        if not os.path.lexists(path):
            check(name + ": exists", False)
            continue
        try:
            candidates = [path]
            if item["kind"] == "dir" and os.path.isdir(path):
                for root, dirs, files in os.walk(path, followlinks=False):
                    candidates.extend(os.path.join(root, child) for child in dirs + files)
            for candidate in candidates:
                st = os.lstat(candidate)
                regular, isdir = stat.S_ISREG(st.st_mode), stat.S_ISDIR(st.st_mode)
                label = name + (": root" if candidate == path else ": member")
                check(label + " no symlink", not stat.S_ISLNK(st.st_mode))
                check(label + " owner", st.st_uid == os.getuid())
                check(label + " mode", stat.S_IMODE(st.st_mode) & 0o077 == 0)
                check(label + " type", (isdir if candidate == path and item["kind"] == "dir" else
                                       regular if candidate == path else regular or isdir))
                if regular:
                    check(label + " single hard link", st.st_nlink == 1)
                    private_inodes.add((st.st_dev, st.st_ino))
                    known_private.add(sha(candidate))
                if inside and phase in ("generation", "export", "lock", "open"):
                    check(label + " inside declared mount", under(candidate, mountpoint))
            check(name + ": outside repo", not any(under(path, r) for r in repo))
            check(name + ": outside cloud sync", not CLOUD.search(os.path.realpath(path)))
        except OSError:
            check(name + ": metadata readable", False)

    forbid = DEFAULT_FORBID_KEYS | set(args.forbid_key)
    for group, roots in (("packets", data["packets"]), ("scorer workspace", data["scorerWorkspaces"])):
        for index, root in enumerate(roots, 1):
            label = group + " " + str(index)
            check(label + ": outside repo", not any(under(root, r) for r in repo))
            check(label + ": outside cloud sync", not CLOUD.search(os.path.realpath(root)))
            if not os.path.isdir(root) or os.path.islink(root):
                check(label + ": directory exists", False)
                continue
            check(label + ": directory exists", True)
            bad_links = bad_names = bad_inodes = bad_copies = bad_allowed = bad_keys = 0
            for path, dirs, files in os.walk(root, followlinks=False):
                for child in dirs + files:
                    candidate = os.path.join(path, child)
                    st = os.lstat(candidate)
                    if stat.S_ISLNK(st.st_mode):
                        bad_links += 1
                        continue
                    bad_names += bool(BAD_NAMES.search(child))
                    if group == "scorer workspace" and stat.S_ISDIR(st.st_mode):
                        bad_allowed += 1
                    if stat.S_ISREG(st.st_mode):
                        digest = sha(candidate)
                        bad_inodes += (st.st_dev, st.st_ino) in private_inodes
                        bad_copies += digest in known_private
                        if group == "scorer workspace" and phase in ("scoring", "review"):
                            bad_allowed += digest not in allowed
                        if phase in ("export", "scoring", "review") and candidate.endswith((".json", ".jsonl")):
                            bad_keys += packet_key_violation(candidate, forbid)
            for title, count in (("symlinks", bad_links), ("forbidden names", bad_names),
                                 ("private hard links", bad_inodes), ("private byte copies", bad_copies),
                                 ("unallowed workspace entries", bad_allowed), ("forbidden JSON keys", bad_keys)):
                check(label + ": no " + title, count == 0, str(count) + " found")
    check("minimum evidence", len(results) >= MIN_CHECKS, "too few checks" if len(results) < MIN_CHECKS else "")
    ok = all(results)
    print(f"SUMMARY {sum(results)}/{len(results)} checks passed; " + ("ALL PASS" if ok else "FAILURES PRESENT"))
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
