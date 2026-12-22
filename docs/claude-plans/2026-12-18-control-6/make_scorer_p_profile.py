#!/usr/bin/env python3
"""Generate a path-canonicalized Scorer P read-deny profile from a checked layout.
The owner must run the positive and negative canaries on the real machine.
"""
import argparse
import importlib.util
import os
from pathlib import Path
import sys

_spec = importlib.util.spec_from_file_location("custody_schema", Path(__file__).with_name("inspect_custody.py"))
_schema = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(_schema)


class Refused(ValueError):
    pass


def real(path):
    if not isinstance(path, str) or not os.path.isabs(path) or not os.path.exists(path):
        raise Refused("profile refused")
    return os.path.realpath(path)


def private_item(path, mountpoint):
    """Scoring runs with the volume unmounted, so private items on it do not exist. Accept a missing item only
    strictly beneath the mountpoint, which is denied as a whole subtree; any other missing item is refused."""
    if isinstance(path, str) and os.path.isabs(path) and not os.path.lexists(path):
        resolved = os.path.realpath(path)
        if resolved != mountpoint and _schema.under(resolved, mountpoint):
            return resolved
    return real(path)


def rule(action, path):
    # Literal covers files; subpath covers the root and descendants of directories.
    kind = "subpath" if os.path.isdir(path) else "literal"
    escaped = path.replace("\\", "\\\\").replace('"', '\\"')
    return f'({action} file-read* ({kind} "{escaped}"))'


def generate(layout_path, packets, workspace, denied, home, out,
             volumes_root="/Volumes", claude_tmp_root="/private/tmp/claude-501", deny_roots=()):
    try:
        data = _schema.layout(layout_path)
        packet_path, workspace_path, home_path = real(packets), real(workspace), real(home)
        if not os.path.isdir(packet_path) or not os.path.isdir(workspace_path) or not os.path.isdir(home_path):
            raise Refused("profile refused")
        output_path = os.path.realpath(out)
        if not os.path.isabs(out) or os.path.lexists(out) or any(_schema.under(output_path, p) for p in data["repo"]):
            raise Refused("profile refused")
        mountpoint = real(data["volume"]["mountpoint"])
        private_paths = [private_item(item["path"], mountpoint) for item in data["private"]]
        if not private_paths:
            raise Refused("profile refused")
        private_root = os.path.commonpath(private_paths)
        if len(private_paths) == 1 and os.path.isfile(private_root):
            private_root = os.path.dirname(private_root)
        deny_paths = private_paths + [private_root, mountpoint,
                                      real(data["volume"]["image"]), real(volumes_root),
                                      real(os.path.join(home_path, ".claude")),
                                      real(os.path.join(home_path, ".claude-work")),
                                      real(os.path.join(home_path, ".claude-personal")),
                                      real(os.path.join(home_path, ".codex", "sessions")),
                                      real(os.path.join(home_path, ".codex", "history.jsonl")),
                                      real(claude_tmp_root)]
        deny_paths += [real(p) for p in denied]
        if any(_schema.under(root, blocked) for root in (packet_path, workspace_path) for blocked in deny_paths):
            raise Refused("profile refused")
        lines = ["(version 1)(allow default)",
                 ";; macOS Seatbelt uses the last matching rule here: explicit packet and workspace allows follow denies."]
        lines.extend(rule("deny", path) for path in dict.fromkeys(deny_paths))
        # A deny root is a whole folder that also holds the packets and the workspace: deny it, then re-open
        # exactly those two below. Metadata stays visible so the paths inside it can be walked.
        roots = [real(p) for p in deny_roots]
        if any(_schema.under(home_path, root) for root in roots):
            raise Refused("profile refused")
        lines.extend(rule("deny", root) for root in roots)
        for root in roots:
            quoted = root.replace("\\", "\\\\").replace('"', '\\"')
            lines.append(f'(allow file-read-metadata (subpath "{quoted}"))')
        lines.extend((rule("allow", packet_path), rule("allow", workspace_path)))
        # Codex must be able to stat ~/.codex/sessions to create today's folder and save its session file, which is
        # the only place the scorer's model id is recorded. Metadata only: old sessions stay unreadable and unlistable.
        sessions = real(os.path.join(home_path, ".codex", "sessions")).replace("\\", "\\\\").replace('"', '\\"')
        lines.append(f'(allow file-read-metadata (subpath "{sessions}"))')
        # Codex runs with -s danger-full-access under this profile (its own sandbox cannot nest), so writes are
        # restricted here too: no write to private data, the volume, any Claude config (scorer S loads it), scorer S
        # outputs, the repositories or the sealed packets. ~/.codex/sessions stays writable: Codex needs it.
        write_denied = [p for p in deny_paths if "/.codex/" not in p] + [real(r) for r in data["repo"]] + [packet_path]
        write_denied += roots
        lines.extend(rule("deny", path).replace("file-read*", "file-write*") for path in dict.fromkeys(write_denied))
        if roots:
            lines.append(rule("allow", workspace_path).replace("file-read*", "file-write*"))
        body = "\n".join(lines) + "\n"
        if not body.strip() or "PLACEHOLDER" in body:
            raise Refused("profile refused")
        with open(out, "x", encoding="utf-8") as stream:
            stream.write(body)
    except (OSError, ValueError, KeyError, TypeError):
        raise Refused("profile refused") from None


def main(argv=None):
    parser = argparse.ArgumentParser()
    parser.add_argument("--layout", required=True)
    parser.add_argument("--packets", required=True)
    parser.add_argument("--workspace", required=True)
    parser.add_argument("--deny", action="append", default=[])
    parser.add_argument("--deny-root", action="append", default=[])
    parser.add_argument("--home", default=os.path.expanduser("~"))
    parser.add_argument("--out", required=True)
    args = parser.parse_args(argv)
    try:
        generate(args.layout, args.packets, args.workspace, args.deny, args.home, args.out,
                 deny_roots=args.deny_root)
    except Refused:
        print("profile refused", file=sys.stderr)
        return 1
    print("PASS scorer profile written")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
