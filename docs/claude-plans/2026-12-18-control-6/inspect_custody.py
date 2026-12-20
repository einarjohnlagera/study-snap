#!/usr/bin/env python3
"""Metadata-only custody inspection for v0.182.0 anonymity control 6 (N8 / N12). Run with: python3 -I inspect_custody.py --layout layout.json --phase PHASE
It reads only file METADATA (type, mode, owner, link count, inode, size) and, for the packet-copy check, SHA-256 digests of files in the packet
directory against the digests of the private files. It never prints contents, only check names, PASS/FAIL and counts. Exit 0 only if every check passes.
PHASES: generation | export | scoring | review | lock | open.  Volume expectation: scoring and review require the private volume UNMOUNTED;
generation, export, lock and open are owner-attended and may have it mounted (mounted is not required).
Each private item may carry "existsFrom": a phase name (default "generation"); before that phase a missing item is only noted (INFO), from that phase on it must exist.
Typical: placement-secret existsFrom generation (created before the run); arm-key, receipts, run directory existsFrom export (created by the run and export).
In phases generation, export, lock and open the volume must be MOUNTED when any inside-volume item is due; in scoring and review it must be UNMOUNTED.
layout.json: {"repo": "...", "volume": {"image": "...", "mountpoint": "..."},
  "private": [{"name": "arm-key", "path": "...", "kind": "file|dir", "insideVolume": true}, ...],
  "packets": ["dir", ...], "scorerWorkspaces": ["dir", ...]}"""
import argparse, hashlib, json, os, re, stat, subprocess, sys

CLOUD = re.compile(r"(Mobile Documents|Dropbox|Google Drive|GoogleDrive|OneDrive|iCloud|/Library/CloudStorage/)", re.I)
BAD_NAMES = re.compile(r"(key|secret|receipt|mapping|arm|placement|seal|lock|anchor|ledger|delivered|recheck)", re.I)
results = []

def check(name, ok, detail=""):
    results.append(ok); print(("PASS " if ok else "FAIL ") + name + (" :: " + detail if detail else ""))

def sha(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""): h.update(chunk)
    return h.hexdigest()

ORDER = ["generation", "export", "scoring", "review", "lock", "open"]
def due(item, phase):
    return ORDER.index(phase) >= ORDER.index(item.get("existsFrom", "generation"))

def under(child, parent):
    c, p = os.path.realpath(child), os.path.realpath(parent)
    return c == p or c.startswith(p.rstrip("/") + "/")

def mounted(image, mountpoint):
    try:
        info = subprocess.run(["hdiutil", "info"], capture_output=True, text=True, timeout=30).stdout
    except Exception:
        return None
    if image and os.path.basename(image) in info: return True
    if mountpoint and os.path.ismount(mountpoint): return True
    return False

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--layout", required=True); ap.add_argument("--phase", required=True, choices=["generation", "export", "scoring", "review", "lock", "open"])
    a = ap.parse_args(); L = json.load(open(a.layout)); me = os.getuid()
    repo = L.get("repo"); vol = L.get("volume") or {}
    state = mounted(vol.get("image"), vol.get("mountpoint")) if vol else None
    if a.phase in ("scoring", "review"):
        check("volume UNMOUNTED during " + a.phase, state is False, "mounted" if state else ("could not tell" if state is None else ""))
    else:
        print("INFO volume mounted state:", state)
    if vol and a.phase not in ("scoring", "review") and any(i.get("insideVolume") and due(i, a.phase) for i in L.get("private", [])):
        check("volume MOUNTED (inside-volume items are due in phase " + a.phase + ")", state is True, "" if state is True else ("not mounted" if state is False else "could not tell"))
    private_hashes = {}
    for item in L.get("private", []):
        p, name = item["path"], item["name"]
        if item.get("insideVolume") and a.phase in ("scoring", "review"):
            check(f"{name}: not reachable during {a.phase}", not os.path.exists(p)); continue
        if not due(item, a.phase):
            print(f"INFO {name}: not due before phase {item.get('existsFrom')}; skipped"); continue
        if not os.path.lexists(p):
            check(f"{name}: exists", False, "missing"); continue
        st = os.lstat(p)
        check(f"{name}: not a symlink", not stat.S_ISLNK(st.st_mode))
        check(f"{name}: owned by the current user", st.st_uid == me)
        mode = stat.S_IMODE(st.st_mode); is_dir = stat.S_ISDIR(st.st_mode)
        check(f"{name}: no group or other access", mode & 0o077 == 0, oct(mode))
        check(f"{name}: kind matches", is_dir == (item.get("kind") == "dir"))
        check(f"{name}: outside the git working tree", not repo or not under(p, repo))
        check(f"{name}: not under a cloud-sync folder", not CLOUD.search(os.path.realpath(p)))
        if not is_dir:
            check(f"{name}: single hard link", st.st_nlink == 1, f"nlink={st.st_nlink}")
            private_hashes[name] = (st.st_ino, st.st_dev, sha(p))
        else:
            for root, dirs, files in os.walk(p):
                for f in files:
                    fp = os.path.join(root, f); fs = os.lstat(fp)
                    private_hashes[name + "/" + os.path.relpath(fp, p)] = (fs.st_ino, fs.st_dev, sha(fp)) if not stat.S_ISLNK(fs.st_mode) else (0, 0, "")
    if vol.get("mountpoint") and state:
        check("volume: excluded from Spotlight (.metadata_never_index present)", os.path.exists(os.path.join(vol["mountpoint"], ".metadata_never_index")))
    inodes = {(i, d) for i, d, _ in private_hashes.values() if i}
    digests = {h for _, _, h in private_hashes.values() if h}
    for label, dirs in (("packets", L.get("packets", [])), ("scorer workspace", L.get("scorerWorkspaces", []))):
        for d in dirs:
            if not os.path.isdir(d): check(f"{label} {os.path.basename(d)}: exists", False); continue
            check(f"{label} {os.path.basename(d)}: outside the git working tree", not repo or not under(d, repo) or label == "scorer workspace")
            bad_link = bad_name = bad_inode = bad_copy = n = 0
            for root, dirs2, files in os.walk(d):
                for f in files + dirs2:
                    fp = os.path.join(root, f); s = os.lstat(fp)
                    if stat.S_ISLNK(s.st_mode): bad_link += 1; continue
                    if f in files:
                        n += 1
                        if BAD_NAMES.search(f): bad_name += 1
                        if (s.st_ino, s.st_dev) in inodes: bad_inode += 1
                        if os.path.getsize(fp) and sha(fp) in digests: bad_copy += 1
            check(f"{label} {os.path.basename(d)}: no symlinks", bad_link == 0, f"{bad_link} found")
            check(f"{label} {os.path.basename(d)}: no file named like a key, secret, receipt, mapping or arm file", bad_name == 0, f"{bad_name} of {n}")
            check(f"{label} {os.path.basename(d)}: no hard link to a private file", bad_inode == 0, f"{bad_inode} found")
            check(f"{label} {os.path.basename(d)}: no byte-identical copy of a private file", bad_copy == 0, f"{bad_copy} found")
    print(f"SUMMARY {sum(results)}/{len(results)} checks passed;", "ALL PASS" if all(results) else "FAILURES PRESENT")
    sys.exit(0 if all(results) else 1)

main()
