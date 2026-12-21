import contextlib
import importlib.util
import io
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

HERE = Path(__file__).resolve().parent
SOURCE = Path(os.environ.get("ENG57_COMMON_FILE", HERE / "real_run_common.py"))
spec = importlib.util.spec_from_file_location("eng57_common_test", SOURCE)
common = importlib.util.module_from_spec(spec)
spec.loader.exec_module(common)


class Fake:
    def __init__(self, output="SUMMARY 30/30 checks passed; ALL PASS\n", code=0):
        self.output, self.code, self.calls = output, code, []

    def __call__(self, command, **kwargs):
        self.calls.append((command, kwargs))
        return subprocess.CompletedProcess(command, self.code, self.output, "")


class CommonTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="eng57-common-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def test_inspector_gate_passes_all_seals_and_digests(self):
        fake = Fake()
        common.run_inspector(self.root / "layout", [self.root / "seal1", self.root / "seal2"], ["a" * 64], fake)
        cmd = fake.calls[0][0]
        self.assertEqual(cmd.count("--seal"), 2)
        self.assertEqual(cmd.count("--allow-digest"), 1)
        self.assertNotIn("--lock-record", cmd)

    def test_gate_skipped_or_failure_ignored_is_killed(self):
        for fake in (Fake("SUMMARY 29/30 checks passed; FAILURES PRESENT\n", 1),
                     Fake("FAIL volume UNMOUNTED\nSUMMARY 29/30 checks passed; FAILURES PRESENT\n"),
                     Fake("FAIL scorer workspace clean\nSUMMARY 29/30 checks passed; FAILURES PRESENT\n"),
                     Fake("FAIL hidden condition\nSUMMARY 30/30 checks passed; ALL PASS\n")):
            with self.assertRaises(common.Refused):
                common.run_inspector(self.root / "layout", [self.root / "seal"], ["a" * 64], fake)
        with self.assertRaises(common.Refused):
            common.run_inspector(self.root / "layout", [], ["a" * 64], Fake())

    def test_batch_layout_requires_empty_workspace(self):
        source = self.root / "source.json"
        source.write_text('{"scorerWorkspaces":["old"],"repo":[],"volume":{},"private":[],"packets":[]}')
        workspace = self.root / "workspace"
        workspace.mkdir()
        target = self.root / "layout.json"
        common.batch_layout(source, workspace, target)
        self.assertEqual(__import__("json").loads(target.read_text())["scorerWorkspaces"], [str(workspace.resolve())])
        self.assertEqual(target.stat().st_mode & 0o777, 0o600)
        (workspace / "stray").write_text("x")
        with self.assertRaises(common.Refused):
            common.batch_layout(source, workspace, self.root / "second.json")

    def test_printer_rejects_packet_text(self):
        stream = io.StringIO()
        with contextlib.redirect_stdout(stream):
            common.counts(rows=2)
            with self.assertRaises(common.Refused):
                common.counts(packet="secret output")
            with self.assertRaises(common.Refused):
                common.outcome("secret output")
        self.assertEqual(stream.getvalue(), "rows=2\n")

    def test_raw_store_is_content_addressed_and_never_overwrites(self):
        name = common.raw_store(self.root, b"one")
        self.assertEqual(name, common.digest(b"one"))
        self.assertEqual((self.root / name).stat().st_mode & 0o777, 0o600)
        self.assertEqual(common.raw_store(self.root, b"one"), name)
        (self.root / name).write_bytes(b"other")
        with self.assertRaises(common.Refused):
            common.raw_store(self.root, b"one")

    def test_p_profile_is_mandatory_and_s_has_no_tools(self):
        workspace = self.root / "workspace"
        workspace.mkdir()
        profile = self.root / "P.sb"
        with self.assertRaises(common.Refused):
            common.p_command(profile, workspace)
        profile.write_text("profile")
        cmd = common.p_command(profile, workspace)
        self.assertEqual(cmd[:3], ["sandbox-exec", "-f", str(profile)])
        self.assertIn("danger-full-access", cmd)
        self.assertIn("--json", cmd)
        s = common.s_command()
        self.assertEqual(s[s.index("--tools") + 1], "")
        self.assertIn("--strict-mcp-config", s)

    def test_canary_requires_positive_negative_and_write_denial(self):
        workspace = self.root / "workspace"
        workspace.mkdir()
        profile = self.root / "P.sb"
        profile.write_text("profile")
        allowed = self.root / "allowed"
        allowed.write_text("POSITIVE")

        class CanaryRunner:
            def __init__(self, wrong=None):
                self.calls = 0
                self.wrong = wrong

            def __call__(self, command, **kwargs):
                self.calls += 1
                marker = ["POSITIVE", "CANNOT_READ", "CANNOT_WRITE"][self.calls - 1]
                if self.calls == self.wrong:
                    marker = "WRONG"
                event = '{"type":"item.completed","item":{"type":"agent_message","text":"' + marker + '"}}\n'
                return subprocess.CompletedProcess(command, 0, event, "")

        runner = CanaryRunner()
        common.canary(workspace, profile, allowed, self.root / "denied", self.root / "write", runner)
        self.assertEqual(runner.calls, 3)
        for wrong in (1, 2, 3):
            with self.assertRaises(common.Refused):
                common.canary(workspace, profile, allowed, self.root / "denied", self.root / "write", CanaryRunner(wrong))


if __name__ == "__main__":
    unittest.main()
