"""Key-free pre-freeze check that every REQUIRED scorer instrument is listed in the freeze record and its digest is right.

FreezeGuard verifies every listed external entry but never requires one, so a missing instrument passes it. This check
fails on BOTH: (1) a required instrument that is not listed, (2) a listed instrument whose digest differs from the file.
It reads only instrument text files and the freeze JSON. It prints roles, PASS/FAIL and short reasons: no file content.

Usage: python3 -I prefreeze_instrument_check.py --freeze FREEZE.json --repo-root REPO [--classa-dir DIR]
Exit code 0 only when every required instrument passes.
"""
import argparse, hashlib, json, os, sys

# Class-A templates frozen 2026-12-15 (ENG-51): P and S digests the owner approved.
CLASS_A_FROZEN = {"pilot-scorer-template-P.txt": "6c09d068744c1e77a6d097d80cc8c249f463850b9285c0e418b5f0068d7cea97",
                  "pilot-scorer-template-S.txt": "53fa7ad989e422d736a4e93031d4711c6cb9876728576079cbbe4328ade6c6da"}
RESOURCE_DIR = os.path.join("backend", "src", "test", "resources", "benchmark")
CLASS_B = ["classb-scorer-template-P.txt", "classb-scorer-template-S.txt", "classb-human-instruction-v2.md"]


def sha256(path):
    with open(path, "rb") as handle:
        return hashlib.sha256(handle.read()).hexdigest()


def required(repo_root, classa_dir):
    items = []
    for name in CLASS_B:
        items.append(("classB:" + name, os.path.join(os.path.abspath(repo_root), RESOURCE_DIR, name), None, True))
    for name, digest in CLASS_A_FROZEN.items():
        items.append(("classA:" + name, os.path.join(os.path.abspath(classa_dir), name), digest, False))
    return items


def check(freeze_path, repo_root, classa_dir):
    with open(freeze_path, "r", encoding="utf-8") as handle:
        freeze = json.load(handle)
    listed = freeze.get("manifests")
    if not isinstance(listed, dict) or not listed:
        return [("freeze", False, "manifests map missing or empty")]
    results = []
    for role, path, pinned, sidecar in required(repo_root, classa_dir):
        reasons = []
        if not os.path.isabs(path) or os.path.islink(path) or not os.path.isfile(path):
            reasons.append("file missing, symlink or not absolute")
        else:
            actual = sha256(path)
            if path not in listed:
                reasons.append("NOT LISTED in the freeze manifests")  # a missing required instrument
            elif listed[path] != actual:
                reasons.append("LISTED DIGEST differs from the file")  # an incorrect digest
            if sidecar:
                try:
                    with open(path + ".sha256", "r", encoding="utf-8") as handle:
                        if handle.read().strip() != actual:
                            reasons.append("sidecar differs from the file")
                except OSError:
                    reasons.append("sidecar missing")
            if pinned and actual != pinned:
                reasons.append("differs from the digest the owner froze for this instrument")
        results.append((role, not reasons, "; ".join(reasons) or "listed, digest matches"))
    return results


def main(argv):
    parser = argparse.ArgumentParser()
    parser.add_argument("--freeze", required=True)
    parser.add_argument("--repo-root", required=True)
    parser.add_argument("--classa-dir", default=os.path.expanduser("~/quality-eval-v0182-private/pilot-templates"))
    args = parser.parse_args(argv)
    results = check(args.freeze, args.repo_root, args.classa_dir)
    for role, ok, why in results:
        print(("PASS " if ok else "FAIL ") + role + ": " + why)
    print("required=%d passed=%d" % (len(results), sum(1 for r in results if r[1])))
    return 0 if all(r[1] for r in results) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
