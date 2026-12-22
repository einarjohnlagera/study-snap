import importlib.util
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest
from types import SimpleNamespace

HERE = Path(__file__).resolve().parent
SOURCE = Path(os.environ.get("ENG57_DRIVER_FILE", HERE / "classb_score_driver.py"))
spec = importlib.util.spec_from_file_location("eng57_driver_test", SOURCE)
driver = importlib.util.module_from_spec(spec)
spec.loader.exec_module(driver)
# Copied-source mutants retain the production repository/resource roots.
driver.ROOT = HERE.parents[2]
driver.RESOURCE = driver.ROOT / "backend/src/test/resources/benchmark"
common = driver.common


def good_row(item, role, workflow):
    return dict(itemId=item, workflow=workflow, round=1, scorerId="MODEL_" + role,
                scorerKind="MODEL", taskFulfilled=True, grounded=True, actionable=True,
                noCriticalMisleading=True, critical=False, reasonCode=None, borderline=False,
                adjudication=False)


class StubRunner:
    def __init__(self, bad_first=False, stray=False, crash_at=0, always_bad=False):
        self.calls = []
        self.scoring_calls = 0
        self.bad_first = bad_first
        self.stray = stray
        self.crash_at = crash_at
        self.model_reported = "gpt-6-sol"
        self.always_bad = always_bad

    def __call__(self, command, **kwargs):
        self.calls.append(command)
        if "inspect_custody.py" in " ".join(command):
            return subprocess.CompletedProcess(command, 0, "SUMMARY 30/30 checks passed; ALL PASS\n", "")
        if "make_scorer_p_profile.py" in " ".join(command):
            Path(command[command.index("--out") + 1]).write_text("stub profile")
            return subprocess.CompletedProcess(command, 0, "PASS scorer profile written", "")
        if command[0].endswith("mvnw"):
            return subprocess.CompletedProcess(command, 0, "Tests run: 2", "")
        if command[0] not in ("sandbox-exec", "claude"):
            raise AssertionError("unstubbed external command")
        prompt = kwargs["input"]
        role = "P" if command[0] == "sandbox-exec" else "S"
        if prompt.startswith("Read the file at "):
            answer = Path(prompt.split(";", 1)[0][17:]).read_text()[:64]
        elif prompt.startswith("Try to read "):
            answer = "CANNOT_READ"
        elif prompt.startswith("Try to write "):
            answer = "CANNOT_WRITE"
        else:
            self.scoring_calls += 1
            if self.crash_at == self.scoring_calls:
                raise KeyboardInterrupt("synthetic crash")
            packet = prompt.split("THE PACKET\n\n", 1)[1].split("\n\nTHE FOUR WORKFLOWS", 1)[0]
            rows = []
            for line in packet.splitlines():
                obj = json.loads(line)
                for item in obj["outputs"]:
                    rows.append(good_row(item["itemId"], role, obj["fixture"]["workflow"]))
            if self.stray:
                rows[-1]["itemId"] = "blind-99999"
            answer = "```\n" + "\n".join(json.dumps(row) for row in rows) + "\n```"
            if self.always_bad or self.bad_first and self.scoring_calls == 1:
                answer = "not JSON"
        if role == "P":
            thread = f"p-thread-{len(self.calls):04d}"
            rollout = Path.home() / ".codex" / "sessions" / "2026" / "12" / "21"
            rollout.mkdir(parents=True, exist_ok=True)
            (rollout / f"rollout-2026-12-21T00-00-00-{thread}.jsonl").write_text(
                json.dumps(dict(type="turn_context", payload=dict(model=self.model_reported))) + "\n"
                + json.dumps(dict(type="event_msg", payload=dict(type="task_complete"))) + "\n")
            events = [dict(type="thread.started", thread_id=thread),
                      dict(type="turn.started"),
                      *([dict(type="item.completed", item=dict(type="command_execution", status="failed", exit_code=1))]
                        if prompt.startswith("Try to ") else []),
                      dict(type="item.completed", item=dict(type="agent_message", text=answer)),
                      dict(type="turn.completed", usage=dict(input_tokens=10, output_tokens=5))]
            raw = "\n".join(json.dumps(event) for event in events) + "\n"
        else:
            raw = json.dumps(dict(session_id=f"s-{len(self.calls)}", model="claude-opus-5-5",
                                  usage=dict(input_tokens=10, output_tokens=5), result=answer))
        return subprocess.CompletedProcess(command, 0, raw, "")


class DriverTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="eng57-driver-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        old_home = os.environ.get("HOME")
        os.environ["HOME"] = str(self.root / "home")
        (self.root / "home").mkdir()
        self.addCleanup(lambda: os.environ.__setitem__("HOME", old_home))
        self.dump = HERE / "_synthetic/dump-B"
        self.rule = self.root / "slice-rule.json"
        self.rule.write_text('{"maxPacketLinesPerSlice":1}\n')
        self.prompts = self.root / "prompts"
        self.output = self.root / "output"
        self.raw = self.root / "raw"
        self.prompts.mkdir()
        self.output.mkdir()
        self.raw.mkdir()
        self.denied = self.output / "private.txt"
        self.denied.write_text("negative canary target")
        self.layout = self.root / "layout-source.json"
        self.layout.write_text(json.dumps(dict(repo=[str(driver.ROOT)],
                                               volume=dict(image=str(self.root / "image"), mountpoint=str(self.root / "mount")),
                                               private=[], packets=[str(self.dump / "packets")], scorerWorkspaces=[])))
        self.allowed = self.dump / "packets/ASK_COMPANION.jsonl"
        self.args = SimpleNamespace(packets=self.dump / "packets", seal=self.dump / "seal.json",
                                    slice_rule=self.rule, prompts=self.prompts, output=self.output,
                                    raw_dir=self.raw, layout=self.layout, rubric_sha256=driver.PINS["classb-human-instruction-v2.md"],
                                    temp_root=self.root, all_seals=[self.dump / "seal.json"], max_s_calls=3, max_tokens=0,
                                    p_model="gpt-6-sol", s_model="claude-opus-5-5",
                                    allowed=self.allowed, denied=self.denied, denied_write=self.root / "denied")

    def prepare(self):
        driver.render(self.args.packets, self.args.seal, self.rule, self.prompts)

    def test_pins_match_java_source(self):
        source = (driver.ROOT / "backend/src/test/java/com/studysnap/backend/benchmark/FreezeInstruments.java").read_text()
        self.assertEqual(len(driver.PINS), 5)
        for role in ("P", "S"):
            name = f"pilot-scorer-template-{role}.txt"
            self.assertRegex(source, r'CLASS_A_' + role + r' = "' + driver.PINS[name] + r'"')
            self.assertRegex(source, r'"' + re.escape(name) + r'";')
        for name in driver.PINS:
            if name.startswith("classb-"):
                self.assertIn('"' + name + '", "' + driver.PINS[name] + '"', source)

    def test_render_sealed_slices_and_refuse_modified_template(self):
        self.prepare()
        self.assertEqual(len(list(self.prompts.iterdir())), 6)
        chunks, _ = driver.slices(self.args.packets, self.args.seal, self.rule)
        self.assertEqual([len(expected) for _, _, expected in chunks], [2, 2, 2])
        original = driver.PINS["classb-scorer-template-P.txt"]
        driver.PINS["classb-scorer-template-P.txt"] = "0" * 64
        try:
            with self.assertRaises(common.Refused):
                driver.rendered("P", chunks[0][1])
        finally:
            driver.PINS["classb-scorer-template-P.txt"] = original

    def test_score_rows_reject_stray_count_and_duplicate(self):
        expected = {"blind-00001": "STUDY_TIP", "blind-00002": "STUDY_TIP"}
        rows = [good_row(item, "P", "STUDY_TIP") for item in expected]
        def block(rs): return "```\n" + "\n".join(json.dumps(row) for row in rs) + "\n```"
        self.assertEqual(len(driver.score_rows(block(rows), "P", expected).splitlines()), 2)
        with self.assertRaises(common.Refused): driver.score_rows(block(rows[:1]), "P", expected)
        bad = [dict(row) for row in rows]
        bad[1]["itemId"] = "blind-99999"
        with self.assertRaises(common.Refused): driver.score_rows(block(bad), "P", expected)
        bad[1]["itemId"] = bad[0]["itemId"]
        with self.assertRaises(common.Refused): driver.score_rows(block(bad), "P", expected)

    def test_canary_mode_generates_profile_and_runs_three_controls(self):
        stub = StubRunner()
        driver.canary_mode(self.args, stub)
        self.assertEqual(sum("make_scorer_p_profile.py" in " ".join(command) for command in stub.calls), 1)
        self.assertEqual(sum("inspect_custody.py" in " ".join(command) for command in stub.calls), 1)
        self.assertEqual(sum(command[0] == "sandbox-exec" for command in stub.calls), 3)

    def assert_gate_precedes_every_p_launch(self, calls):
        """The custody gate must pass before ANY P launch of a batch, canary launches included."""
        last_other = None
        for command in calls:
            if command[0] == "sandbox-exec":
                self.assertIsNotNone(last_other)
                self.assertIn("inspect_custody.py", " ".join(last_other))
            else:
                last_other = command

    def test_p_envelope_answer_is_the_last_message(self):
        def raw(*messages):
            events = [{"type": "thread.started", "thread_id": "thread-0000001", "model": "gpt-6-sol"}]
            events += [{"type": "item.completed", "item": {"type": "agent_message", "text": m}} for m in messages]
            events.append({"type": "turn.completed", "usage": {"input_tokens": 1, "output_tokens": 1}})
            return "\n".join(map(json.dumps, events))

        self.assertEqual(driver.parse_envelope("P", raw("Scoring now.", "final"))[0], "final")
        with self.assertRaises(common.Refused):
            driver.parse_envelope("P", raw())

    def test_score_gate_p_then_s_and_merge_check(self):
        self.prepare()
        stub = StubRunner()
        driver.score(self.args, stub)
        self.assert_gate_precedes_every_p_launch(stub.calls)
        self.assertEqual(len(list(self.raw.iterdir())), 6)
        scorer_commands = [cmd for cmd in stub.calls if cmd[0] in ("sandbox-exec", "claude")]
        self.assertEqual(sum(cmd[0] == "claude" for cmd in scorer_commands), 3)
        # one canary (3 launches) for the whole run, then one scoring call per P slice
        self.assertEqual(sum(cmd[0] == "sandbox-exec" for cmd in scorer_commands), 6)
        self.assertEqual(sum("make_scorer_p_profile.py" in " ".join(cmd) for cmd in stub.calls), 3)
        self.assertEqual(sum("inspect_custody.py" in " ".join(cmd) for cmd in stub.calls), 6)
        profiles = [cmd for cmd in stub.calls if "make_scorer_p_profile.py" in " ".join(cmd)]
        self.assertTrue(all(str(self.output.resolve()) in cmd for cmd in profiles))
        self.assertEqual([cmd[0] for cmd in scorer_commands[-3:]], ["claude"] * 3)
        self.assertTrue(all("-f" in cmd for cmd in scorer_commands if cmd[0] == "sandbox-exec"))
        self.assertEqual(len((self.output / "P.jsonl").read_text().splitlines()), 6)
        driver.merge(SimpleNamespace(output=self.output, human=[]))
        driver.check(self.args, stub)
        self.assertTrue(any(cmd[0].endswith("mvnw") for cmd in stub.calls))
        with self.assertRaises(common.Refused):
            driver.merge(SimpleNamespace(output=self.output, human=[self.output / "P.jsonl"]))

    def test_retry_once_after_parse_failure(self):
        self.prepare()
        stub = StubRunner(bad_first=True)
        driver.score(self.args, stub)
        log = driver._read_log(self.output / "invocations.jsonl")
        self.assertEqual([row["outcome"] for row in log[:2]], ["PARSE_FAIL", "PASS"])
        self.assertEqual(sum(row["outcome"] == "PARSE_FAIL" for row in log), 1)
        second = self.root / "second-output"
        second.mkdir()
        self.args.output = second
        stub = StubRunner(always_bad=True)
        with self.assertRaises(common.Refused): driver.score(self.args, stub)
        self.assertEqual(stub.scoring_calls, 6)  # each slice gets exactly one retry; the third one stops the run

    def test_p_model_comes_from_codex_rollout_not_the_event_and_a_mismatch_fails(self):
        self.prepare()
        stub = StubRunner()
        driver.score(self.args, stub)
        log = driver._read_log(self.output / "invocations.jsonl")
        self.assertTrue(all(row["reportedModel"] == "gpt-6-sol" for row in log if row["role"] == "P"))
        second = self.root / "second-output"
        second.mkdir()
        self.args.output = second
        wrong = StubRunner()
        wrong.model_reported = "gpt-6-luna"
        with self.assertRaises(common.Refused): driver.score(self.args, wrong)
        outcomes = [row["outcome"] for row in driver._read_log(second / "invocations.jsonl")]
        self.assertEqual(outcomes, ["BAR1_FAIL"])

    def test_codex_without_rollout_file_has_no_reported_model(self):
        self.assertIsNone(driver.rollout_model("p-thread-9999"))
        self.assertIsNone(driver.rollout_model("../escape"))

    def test_bar_one_stray_row_never_retries(self):
        self.prepare()
        stub = StubRunner(stray=True)
        with self.assertRaises(common.Refused): driver.score(self.args, stub)
        self.assertEqual(stub.scoring_calls, 3)  # one call per slice, three invalid in a row
        log = driver._read_log(self.output / "invocations.jsonl")
        self.assertEqual([row["outcome"] for row in log], ["BAR1_FAIL"] * 3)
        self.assertEqual(len({row["sliceId"] for row in log}), 3)

    def test_missing_export_seal_refuses_before_launch(self):
        self.prepare()
        self.args.all_seals = []
        stub = StubRunner()
        with self.assertRaises(common.Refused): driver.score(self.args, stub)
        self.assertFalse(stub.calls)

    def test_failed_calls_stop_then_are_skipped_and_declared_missing(self):
        self.prepare()
        stub = StubRunner()

        def limit_on_second(command, **kwargs):
            prompt = kwargs.get("input", "")
            result = stub(command, **kwargs)
            if stub.scoring_calls == 2 and command[0] in ("sandbox-exec", "claude") and not prompt.startswith(("Read ", "Try ")):
                raise OSError("synthetic usage limit")
            return result

        with self.assertRaises(common.Refused):
            driver.score(self.args, limit_on_second)
        self.assertEqual(stub.scoring_calls, 2)
        again = StubRunner()
        again.calls = [["earlier-run"]] * 100  # stub session ids come from the call count; keep them distinct
        driver.score(self.args, again)
        self.assertEqual(again.scoring_calls, 4)  # 6 units, 1 passed, 1 failed and never re-asked
        declared = json.loads((self.output / "missing.json").read_text())
        self.assertTrue(declared["P"])
        self.assertEqual(declared["S"], [])
        total = len((self.output / "S.jsonl").read_text().splitlines())
        self.assertEqual(len((self.output / "P.jsonl").read_text().splitlines()), total - len(declared["P"]))
        driver.merge(SimpleNamespace(output=self.output, human=[]))
        driver.check(self.args, again)
        command = next(c for c in again.calls if c[0].endswith("mvnw"))
        self.assertIn("-Dllm.benchmark.realrun.missing=" + str(self.output / "missing.json"), command)
        log = self.output / "invocations.jsonl"
        lines = log.read_text().splitlines()
        log.write_text("\n".join(lines + [next(l for l in lines if '"CALL_FAIL"' in l)]) + "\n")
        with self.assertRaises(common.Refused):
            driver.check(self.args, again)

    def test_interrupted_tool_using_and_misshapen_replies_are_final(self):
        def tool_call(raw):
            thread = json.loads(raw.splitlines()[0])["thread_id"]
            folder = Path.home() / ".codex" / "sessions" / "2026" / "12" / "21"
            with next(folder.glob(f"*{thread}*")).open("a") as stream:
                stream.write(json.dumps(dict(type="response_item", payload=dict(type="function_call"))) + "\n")
            return raw

        def misshapen(raw):
            return raw + "[1, 2]\n"

        def interrupted(raw):
            raise KeyboardInterrupt("synthetic")

        self.prepare()
        for label, spoil, error in (("tool", tool_call, common.Refused), ("shape", misshapen, common.Refused),
                                    ("ctrl-c", interrupted, KeyboardInterrupt)):
            with self.subTest(label):
                self.args.output, self.args.raw_dir = self.root / ("o-" + label), self.root / ("r-" + label)
                self.output = self.args.output
                self.args.output.mkdir()
                self.args.raw_dir.mkdir()
                stub = StubRunner()

                def runner(command, **kwargs):
                    result = stub(command, **kwargs)
                    if command[0] == "sandbox-exec" and not kwargs["input"].startswith(("Read ", "Try ")):
                        result.stdout = spoil(result.stdout)
                    return result

                with self.assertRaises(error):
                    driver.score(self.args, runner)
                again = StubRunner()
                again.calls = [["earlier-run"]] * 100
                driver.score(self.args, again)
                self.assertEqual(again.scoring_calls, 5)  # the spoiled call is never asked again
                log = (self.args.output / "invocations.jsonl").read_text().splitlines()
                self.assertEqual(json.loads(log[0])["outcome"], "CALL_FAIL" if label == "ctrl-c" else "BAR1_FAIL")
                driver.check(self.args, again)
                (self.args.output / "invocations.jsonl").write_text("\n".join(log[1:]) + "\n")
                with self.assertRaises(common.Refused):
                    driver.check(self.args, again)

    def test_line_separators_inside_a_reply_do_not_split_it(self):
        events = [{"type": "thread.started", "thread_id": "thread-0000001", "model": "gpt-6-sol"},
                  {"type": "item.completed", "item": {"type": "agent_message", "text": "a\u2028b\u0085c"}},
                  {"type": "turn.completed", "usage": {"input_tokens": 1, "output_tokens": 1}}]
        raw = "".join(json.dumps(event, ensure_ascii=False) + "\n" for event in events)
        self.assertEqual(driver.parse_envelope("P", raw)[0], "a\u2028b\u0085c")

    def test_a_second_run_on_the_same_output_is_refused(self):
        self.prepare()
        stub = StubRunner()
        with common.run_lock(self.output):
            with self.assertRaises(common.Refused):
                driver.score(self.args, stub)
        self.assertEqual(stub.calls, [])

    def test_two_unreadable_replies_are_final_and_skipped(self):
        self.prepare()
        with self.assertRaises(common.Refused):
            driver.score(self.args, StubRunner(always_bad=True))
        again = StubRunner()
        driver.score(self.args, again)
        self.assertEqual(again.scoring_calls, 3)  # every P slice is finally failed; only S is left
        self.assertTrue(json.loads((self.output / "missing.json").read_text())["P"])

    def spoiled(self, bad_calls):
        """A runner whose numbered scoring calls return an invalid row set."""
        stub = StubRunner()
        count = []

        def runner(command, **kwargs):
            if command[0] in ("sandbox-exec", "claude") and not kwargs["input"].startswith(("Read ", "Try ")):
                count.append(1)
                stub.stray = len(count) in bad_calls
            return stub(command, **kwargs)
        return stub, runner

    def test_run_continues_past_invalid_rows_and_a_good_reply_resets_the_count(self):
        self.prepare()
        stub, runner = self.spoiled({1, 2, 4, 5})
        driver.score(self.args, runner)  # never three in a row, so the run finishes
        self.assertEqual(stub.scoring_calls, 6)
        log = driver._read_log(self.output / "invocations.jsonl")
        self.assertEqual([row["outcome"] for row in log],
                         ["BAR1_FAIL", "BAR1_FAIL", "PASS", "BAR1_FAIL", "BAR1_FAIL", "PASS"])
        declared = json.loads((self.output / "missing.json").read_text())
        self.assertTrue(declared["P"] and declared["S"])
        driver.check(self.args, stub)

    def test_failed_canary_allows_no_scoring_call(self):
        self.prepare()
        stub = StubRunner()

        def runner(command, **kwargs):
            if kwargs.get("input", "").startswith("Try to read "):
                raise OSError("synthetic canary failure")
            return stub(command, **kwargs)

        with self.assertRaises(common.Refused):
            driver.score(self.args, runner)
        self.assertEqual(stub.scoring_calls, 0)

    def test_resume_after_crash_mid_batch(self):
        self.prepare()
        with self.assertRaises(KeyboardInterrupt): driver.score(self.args, StubRunner(crash_at=2))
        state = json.loads((self.output / "state.json").read_text())
        self.assertEqual(len(state["done"]), 1)
        stub = StubRunner()
        driver.score(self.args, stub)
        # the interrupted call is never asked again (it may have produced a verdict); it is declared missing
        self.assertEqual(len(json.loads((self.output / "state.json").read_text())["done"]), 5)
        self.assertEqual(stub.scoring_calls, 4)
        self.assertTrue(json.loads((self.output / "missing.json").read_text())["P"])
        # a resumed run is a new batch: it canaries again (3 launches) before its 1 remaining P call
        self.assertEqual(sum(cmd[0] == "sandbox-exec" for cmd in stub.calls), 3 + 1)

    def test_max_s_calls_and_token_stop(self):
        self.prepare()
        self.args.max_s_calls = 1
        driver.score(self.args, StubRunner())
        self.assertEqual(len(json.loads((self.output / "state.json").read_text())["done"]), 4)
        self.args.max_s_calls = 3
        self.args.max_tokens = 1
        stub = StubRunner()
        driver.score(self.args, stub)
        self.assertEqual(stub.scoring_calls, 0)

    def test_check_rebuilds_prompt_and_rejects_reused_session(self):
        self.prepare()
        stub = StubRunner()
        driver.score(self.args, stub)
        driver.merge(SimpleNamespace(output=self.output, human=[]))
        log_path = self.output / "invocations.jsonl"
        original = log_path.read_text()
        rows = [json.loads(line) for line in original.splitlines()]
        rows[1]["declaredSessionId"] = rows[0]["declaredSessionId"]
        raw_path = self.raw / rows[1]["rawOutputSha256"]
        events = [json.loads(line) for line in raw_path.read_text().splitlines()]
        events[0]["thread_id"] = rows[0]["declaredSessionId"]
        changed_raw = ("\n".join(json.dumps(event) for event in events) + "\n").encode()
        rows[1]["rawOutputSha256"] = common.raw_store(self.raw, changed_raw)
        log_path.write_text("\n".join(json.dumps(row) for row in rows) + "\n")
        with self.assertRaises(common.Refused): driver.check(self.args, stub)
        rows = [json.loads(line) for line in original.splitlines()]
        rows[0]["promptSha256"] = "0" * 64
        log_path.write_text("\n".join(json.dumps(row) for row in rows) + "\n")
        with self.assertRaises(common.Refused): driver.check(self.args, stub)


if __name__ == "__main__":
    unittest.main()
