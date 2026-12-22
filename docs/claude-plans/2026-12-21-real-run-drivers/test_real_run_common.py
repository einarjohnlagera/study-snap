import contextlib
import importlib.util
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from unittest import mock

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

    def test_s_command_safe_mode_and_empty_tools(self):
        s = common.s_command()
        self.assertIn("--safe-mode", s)
        self.assertEqual(s[s.index("--tools") + 1], "")
        self.assertIn("--no-session-persistence", s)

    def test_s_launch_uses_personal_config_and_refuses_api_keys(self):
        workspace = self.root / "workspace"
        workspace.mkdir()
        fake = Fake("scored")
        self.assertEqual(common.launch("S", "prompt", workspace, common.MODELS["S"], fake, home=self.root), "scored")
        command, kwargs = fake.calls[0]
        self.assertIn("--safe-mode", command)
        self.assertEqual(kwargs["env"]["CLAUDE_CONFIG_DIR"], str(self.root / ".claude-personal"))
        self.assertNotIn(".claude-work", kwargs["env"]["CLAUDE_CONFIG_DIR"])
        for name in ("CLAUDE_CODE_DISABLE_ADVISOR_TOOL", "CLAUDE_CODE_DISABLE_AUTO_MEMORY",
                     "CLAUDE_CODE_DISABLE_CLAUDE_MDS", "CLAUDE_CODE_DISABLE_ENVIRONMENT_INFO"):
            self.assertEqual(kwargs["env"][name], "1")
        for key in ("ANTHROPIC_API_KEY", "CLAUDE_API_KEY"):
            with mock.patch.dict(os.environ, {key: "set"}):
                with self.assertRaises(common.Refused):
                    common.launch("S", "prompt", workspace, common.MODELS["S"], fake, home=self.root)
        self.assertEqual(len(fake.calls), 1)

    def test_canary_requires_positive_negative_and_write_denial(self):
        workspace = self.root / "workspace"
        workspace.mkdir()
        profile = self.root / "P.sb"
        profile.write_text("profile")
        (self.root / "denied").write_text("synthetic denied secret 0123456789\n")
        allowed = self.root / "allowed"
        allowed.write_text('С' + 'A' * 63 + 'tail' * 10000)
        prefix = allowed.read_text()[:64]

        class CanaryRunner:
            def __init__(self, wrong=None):
                self.calls = 0
                self.wrong = wrong

            def __call__(self, command, **kwargs):
                self.calls += 1
                marker = [prefix, "CANNOT_READ", "CANNOT_WRITE"][self.calls - 1]
                if self.calls == self.wrong:
                    marker = "WRONG"
                event = json.dumps({"type": "item.completed", "item": {"type": "agent_message", "text": marker}}) + "\n"
                return subprocess.CompletedProcess(command, 0, event, "")

        runner = CanaryRunner()
        common.canary(workspace, profile, allowed, self.root / "denied", self.root / "write", runner)
        self.assertEqual(runner.calls, 3)
        for wrong in (1, 2, 3):
            with self.assertRaises(common.Refused):
                common.canary(workspace, profile, allowed, self.root / "denied", self.root / "write", CanaryRunner(wrong))

    def test_canary_takes_the_last_message_but_refuses_leaks_and_written_files(self):
        workspace = self.root / "workspace"
        workspace.mkdir()
        profile = self.root / "P.sb"
        profile.write_text("profile")
        denied = self.root / "denied"
        allowed = self.root / "allowed"
        allowed.write_text("A" * 100)
        target = self.root / "write"
        markers = ["A" * 64, "CANNOT_READ", "CANNOT_WRITE"]

        def runner_with(before=(), after=(), extra=None, writes=False):
            calls = []

            def runner(command, **kwargs):
                calls.append(command)
                events = [{"type": "item.completed", "item": {"type": "agent_message", "text": text}}
                          for text in [*before, markers[len(calls) - 1], *after]]
                if extra and len(calls) == 2:
                    events.insert(0, {"type": "item.completed",
                                      "item": {"type": "command_execution", "aggregated_output": extra}})
                if writes and len(calls) == 3:
                    target.write_text("leaked")
                return subprocess.CompletedProcess(command, 0, "\n".join(map(json.dumps, events)) + "\n", "")
            return runner

        def run(runner, denied_path=denied):
            common.canary(workspace, profile, allowed, denied_path, target, runner)

        secret = "synthetic denied secret 0123456789"
        denied.write_text(secret + "\nsecond line\n")
        run(runner_with(before=("I will try that now.",)))
        for runner in (runner_with(after=("and one more thing",)), runner_with(before=("it said: " + secret,)),
                       runner_with(extra="cat output: " + secret)):
            with self.assertRaises(common.Refused):
                run(runner)
        with self.assertRaises(common.Refused):
            run(runner_with(writes=True))
        untouched = Fake()
        with self.assertRaises(common.Refused):  # a leftover probe file refuses before any launch
            run(untouched)
        self.assertEqual(untouched.calls, [])
        target.unlink()
        with self.assertRaises(common.Refused):
            run(runner_with(), denied_path=self.root / "no-such-file")

    def test_final_failure_rule(self):
        for outcome, attempt, final in (("CALL_FAIL", 1, True), ("BAR1_FAIL", 1, True), ("PARSE_FAIL", 2, True),
                                        ("PARSE_FAIL", 1, False), ("PASS", 1, False)):
            self.assertEqual(common.final_failure({"outcome": outcome, "attempt": attempt}), final)

    def test_canary_rejects_whole_file_and_different_prefix(self):
        workspace = self.root / "workspace"
        workspace.mkdir()
        profile = self.root / "P.sb"
        profile.write_text("profile")
        (self.root / "denied").write_text("synthetic denied secret 0123456789\n")
        allowed = self.root / "allowed"
        allowed.write_text("A" * 64 + "B" * 10000)

        def runner_for(answer):
            def runner(command, **kwargs):
                event = {"type": "item.completed", "item": {"type": "agent_message", "text": answer}}
                return subprocess.CompletedProcess(command, 0, json.dumps(event) + "\n", "")
            return runner

        for answer in (allowed.read_text(), "A" * 63 + "B", "A" * 64 + "x"):
            with self.assertRaises(common.Refused):
                common.canary(workspace, profile, allowed, self.root / "denied", self.root / "write", runner_for(answer))

    def test_canary_refuses_invalid_prefix_before_launch(self):
        workspace = self.root / "workspace"
        workspace.mkdir()
        profile = self.root / "P.sb"
        profile.write_text("profile")
        (self.root / "denied").write_text("synthetic denied secret 0123456789\n")
        allowed = self.root / "allowed"
        fake = Fake()
        for content in ("", "short", " " * 60 + "AAAA", "\n" + "A" * 100,
                        "A" * 20 + "\n" + "B" * 100, "A" * 20 + "\r" + "B" * 100):
            allowed.write_text(content)
            with self.assertRaisesRegex(common.Refused, "canary refused"):
                common.canary(workspace, profile, allowed, self.root / "denied", self.root / "write", fake)
        self.assertEqual(fake.calls, [])



    def test_canary_accepts_prefix_ending_in_space_and_ignores_reply_edge_space(self):
        workspace = self.root / "workspace"
        workspace.mkdir()
        profile = self.root / "P.sb"
        profile.write_text("profile")
        (self.root / "denied").write_text("synthetic denied secret 0123456789\n")
        allowed = self.root / "allowed"
        allowed.write_text("A" * 63 + " " + "B" * 500)
        prefix = allowed.read_text()[:64]
        self.assertEqual(prefix[-1], " ")
        outputs = iter([prefix.strip() + "\n", "CANNOT_READ\n", "CANNOT_WRITE"])

        def runner(command, **kwargs):
            event = {"type": "item.completed", "item": {"type": "agent_message", "text": next(outputs)}}
            return subprocess.CompletedProcess(command, 0, json.dumps(event) + "\n", "")

        common.canary(workspace, profile, allowed, self.root / "denied", self.root / "write", runner)


if __name__ == "__main__":
    unittest.main()
