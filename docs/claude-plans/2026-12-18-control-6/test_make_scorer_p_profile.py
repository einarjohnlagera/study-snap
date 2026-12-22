"""Synthetic profile generation only; never invokes sandbox-exec."""
import importlib.util
import json
import re
from pathlib import Path
import tempfile
import unittest

MODULE = Path(__file__).with_name("make_scorer_p_profile.py")
spec = importlib.util.spec_from_file_location("make_scorer_p_profile", MODULE)
profile = importlib.util.module_from_spec(spec)
spec.loader.exec_module(profile)


class ProfileTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        root = Path(self.temp.name)
        self.repo = root / "repo"
        self.repo.mkdir()
        self.volumes = root / "Volumes"
        self.mount = self.volumes / "EVAL"
        self.mount.mkdir(parents=True)
        self.image = root / "image.sparsebundle"
        self.image.mkdir()
        self.private = self.mount / "arm-key.jsonl"
        self.private.write_text("synthetic")
        self.packets = root / "packets"
        self.packets.mkdir()
        self.workspace = root / "workspace"
        self.workspace.mkdir()
        self.home = root / "home"
        self.home.mkdir()
        for relative in (".claude", ".claude-work", ".claude-personal", ".codex/sessions"):
            (self.home / relative).mkdir(parents=True)
        (self.home / ".codex/history.jsonl").write_text("")
        self.claude_tmp = root / "claude-501"
        self.claude_tmp.mkdir()
        self.s_output = root / "s-output"
        self.s_output.mkdir()
        self.out = root / "profile.sb"
        self.layout_path = root / "layout.json"
        self.layout_path.write_text(json.dumps({
            "repo": str(self.repo), "volume": {"image": str(self.image), "mountpoint": str(self.mount)},
            "private": [{"name": "arm-key", "path": str(self.private),
                         "kind": "file", "insideVolume": True}],
            "packets": [str(self.packets)], "scorerWorkspaces": [str(self.workspace)]}))

    def generate(self, **changes):
        values = dict(layout_path=str(self.layout_path), packets=str(self.packets),
                      workspace=str(self.workspace), denied=[str(self.s_output)],
                      home=str(self.home), out=str(self.out),
                      volumes_root=str(self.volumes), claude_tmp_root=str(self.claude_tmp))
        values.update(changes)
        return profile.generate(**values)

    def test_every_deny_and_late_allows(self):
        self.generate()
        body = self.out.read_text()
        self.assertTrue(body.startswith("(version 1)(allow default)"))
        for path in (self.private, self.mount, self.image, self.volumes,
                     self.home / ".claude", self.home / ".claude-work",
                     self.home / ".claude-personal", self.home / ".codex/sessions",
                     self.home / ".codex/history.jsonl", self.claude_tmp, self.s_output):
            self.assertIn('(deny file-read*', body)
            self.assertIn('"' + str(path.resolve()) + '"', body)
        self.assertLess(body.rfind("(deny file-read*"), body.find("(allow file-read*"))
        self.assertIn('"' + str(self.packets.resolve()) + '"', body)
        self.assertIn('"' + str(self.workspace.resolve()) + '"', body)
        self.assertNotIn("PLACEHOLDER", body)

    def test_write_denies_cover_config_outputs_repos_packets_and_leave_codex_sessions_writable(self):
        # release-session test (ENG-56 audit): with Codex's own sandbox off, writes must be restricted here
        self.generate()
        body = self.out.read_text()
        for path in (self.private, self.mount, self.image, self.volumes, self.home / ".claude",
                     self.home / ".claude-work", self.home / ".claude-personal", self.s_output,
                     self.repo, self.packets):
            self.assertRegex(body, r'\(deny file-write\* \((?:literal|subpath) "' + re.escape(str(path.resolve())) + '"\\)\\)')
        self.assertNotRegex(body, r'deny file-write\*[^\n]*\.codex')
        self.assertNotRegex(body, r'deny file-write\*[^\n]*"' + re.escape(str(self.workspace.resolve())) + '"')

    def test_codex_sessions_allow_metadata_only(self):
        self.generate()
        body = self.out.read_text()
        sessions = str((self.home / ".codex/sessions").resolve())
        allow = f'(allow file-read-metadata (subpath "{sessions}"))'
        self.assertIn(allow, body)
        self.assertGreater(body.index(allow), body.rindex("(deny file-read*"))
        self.assertEqual([line for line in body.splitlines() if line.startswith("(allow") and sessions in line], [allow])

    def test_deny_root_closes_the_folder_and_reopens_only_packets_and_workspace(self):
        base = self.layout_path.parent / "base"
        for name in ("packets", "workspace", "backups"):
            (base / name).mkdir(parents=True)
        self.generate(packets=str(base / "packets"), workspace=str(base / "workspace"), deny_roots=[str(base)])
        lines = self.out.read_text().splitlines()
        def at(action, operation, path):
            return lines.index(f'({action} {operation} (subpath "{path.resolve()}"))')
        deny = at("deny", "file-read*", base)
        for folder in ("packets", "workspace"):
            self.assertGreater(at("allow", "file-read*", base / folder), deny)
        self.assertGreater(at("allow", "file-read-metadata", base), deny)
        self.assertGreater(at("allow", "file-write*", base / "workspace"), at("deny", "file-write*", base))
        self.assertNotIn(f'(allow file-write* (subpath "{(base / "packets").resolve()}"))', lines)
        self.assertEqual([l for l in lines if "backups" in l], [])

    def test_deny_root_that_holds_home_is_refused(self):
        with self.assertRaises(profile.Refused):
            self.generate(deny_roots=[str(self.home.parent)])
        self.assertFalse(self.out.exists())

    def test_symlinked_spelling_canonicalized(self):
        alias = self.layout_path.parent / "alias"
        alias.symlink_to(self.packets, target_is_directory=True)
        self.generate(packets=str(alias))
        body = self.out.read_text()
        self.assertIn('"' + str(self.packets.resolve()) + '"', body)
        self.assertNotIn('"' + str(alias) + '"', body)

    def test_missing_path_refused_without_output(self):
        with self.assertRaisesRegex(profile.Refused, "^profile refused$"):
            self.generate(denied=[str(self.layout_path.parent / "missing")])
        self.assertFalse(self.out.exists())

    def set_private(self, *paths):
        data = json.loads(self.layout_path.read_text())
        data["private"] = [{"name": f"item-{n}", "path": str(path), "kind": "file", "insideVolume": True}
                           for n, path in enumerate(paths)]
        self.layout_path.write_text(json.dumps(data))

    def test_unmounted_volume_items_are_accepted_and_the_mountpoint_stays_denied(self):
        self.private.unlink()
        # Both under ONE subfolder, so the common private root is not the mountpoint and cannot stand in for it.
        self.set_private(self.mount / "keys" / "a.bin", self.mount / "keys" / "a.armkey")
        self.generate()
        body = self.out.read_text()
        mount = re.escape(str(self.mount.resolve()))
        for action in ("read", "write"):
            self.assertRegex(body, r'\(deny file-' + action + r'\* \(subpath "' + mount + r'"\)\)')

    def test_missing_private_item_outside_the_mountpoint_refused(self):
        root = self.layout_path.parent
        for missing in (root / "elsewhere" / "a.bin", self.volumes / "EVAL-sibling" / "a.bin",
                        self.mount / ".." / "escaped.bin"):
            with self.subTest(missing=missing):
                self.set_private(self.private, missing)
                with self.assertRaises(profile.Refused):
                    self.generate()
                self.assertFalse(self.out.exists())

    def test_packets_or_workspace_beneath_denied_root_refused(self):
        for change in ({"packets": str(self.mount)}, {"workspace": str(self.s_output)}):
            with self.subTest(change=change):
                with self.assertRaises(profile.Refused):
                    self.generate(**change)
                self.assertFalse(self.out.exists())

    def test_existing_output_and_output_in_repo_refused(self):
        self.out.write_text("sentinel")
        with self.assertRaises(profile.Refused):
            self.generate()
        self.assertEqual("sentinel", self.out.read_text())
        self.out.unlink()
        with self.assertRaises(profile.Refused):
            self.generate(out=str(self.repo / "profile.sb"))

    def test_placeholder_refused(self):
        placeholder = self.layout_path.parent / "PLACEHOLDER"
        placeholder.mkdir()
        with self.assertRaises(profile.Refused):
            self.generate(denied=[str(placeholder)])
        self.assertFalse(self.out.exists())

    def test_invalid_layout_refused(self):
        self.layout_path.write_text("{}")
        with self.assertRaises(profile.Refused):
            self.generate()
        self.assertFalse(self.out.exists())


if __name__ == "__main__":
    unittest.main()
