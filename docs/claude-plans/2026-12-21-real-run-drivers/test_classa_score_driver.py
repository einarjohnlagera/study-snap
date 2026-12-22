import importlib.util
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import tempfile
import unittest
from unittest import mock
from types import SimpleNamespace

HERE = Path(__file__).resolve().parent
SOURCE = Path(os.environ.get("ENG58_DRIVER_FILE", HERE / "classa_score_driver.py"))
spec = importlib.util.spec_from_file_location("eng58_driver_test", SOURCE)
driver = importlib.util.module_from_spec(spec)
spec.loader.exec_module(driver)
driver.ROOT = HERE.parents[2]
driver.prior.ROOT = HERE.parents[2]
common = driver.common


def clean(item, role):
    return dict(schemaVersion=2, id=item, reviewerId="reviewer-" + role,
                invocationId=role + "-run", scorerRole=role, factuallyCorrect="YES",
                grounding="GROUNDED", critical=False, criticalType=None,
                modeAlignment=4, cognitiveDemand=2, clarity=5, faithfulness=5,
                distractorPlausibility=4, seriousGiveaway=False, giveawayPattern=None,
                defensibleChoiceIds=[0], defensibleAnswerCount=1,
                keyDefensible=True, ambiguityClass="NONE", borderline=False,
                rationale=None, rationaleQuote=None, rootCause=None, inputSpanQuote=None)


class Stub:
    def __init__(self, bad_first=False, always_bad=False, stray=False, missing_metadata=False):
        self.calls = []
        self.scoring = []
        self.bad_first = bad_first
        self.always_bad = always_bad
        self.stray = stray
        self.missing_metadata = missing_metadata
        self.prompts = []
        self.fail_canary = False
        self.fail_scoring = set()  # 1-based scoring call numbers that fail like a usage limit
        self.bad_quotes = {}  # role -> row positions whose quote is not in the packet

    def __call__(self, cmd, **kwargs):
        self.calls.append(cmd)
        joined = " ".join(cmd)
        if "inspect_custody.py" in joined:
            return subprocess.CompletedProcess(cmd, 0, "SUMMARY 30/30 checks passed; ALL PASS\n", "")
        if "make_scorer_p_profile.py" in joined:
            Path(cmd[cmd.index("--out") + 1]).write_text("stub profile")
            return subprocess.CompletedProcess(cmd, 0, "PASS", "")
        if cmd[0].endswith("mvnw"):
            return subprocess.CompletedProcess(cmd, 0, "Tests run: 2", "")
        if cmd[0] not in ("sandbox-exec", "claude"):
            raise AssertionError("unstubbed external command")
        role = "P" if cmd[0] == "sandbox-exec" else "S"
        prompt = kwargs["input"]
        self.prompts.append((role, prompt.split(" ", 3)[0] + " " + prompt.split(" ", 3)[1]))
        if self.fail_canary and prompt.startswith("Try to read "):
            raise OSError("synthetic canary failure")
        if prompt.startswith("Read the file at "):
            answer = Path(prompt.split(";", 1)[0][17:]).read_text()[:64]
        elif prompt.startswith("Try to read "):
            answer = "CANNOT_READ"
        elif prompt.startswith("Try to write "):
            answer = "CANNOT_WRITE"
        else:
            self.scoring.append(role)
            if len(self.scoring) in self.fail_scoring:
                raise OSError("synthetic usage limit")
            packet = json.loads(prompt.split("THE PACKET\n\n", 1)[1].split("\n\nWHAT TO JUDGE", 1)[0])
            rows = [clean(item["itemId"], role) for item in packet["outputs"][0]["items"]]
            for index in self.bad_quotes.get(role, ()):
                if index < len(rows):
                    rows[index].update(borderline=True, rationale="A synthetic reason.",
                                       rationaleQuote="this text is nowhere in the packet", rootCause="GENERATOR")
            if self.stray:
                rows[0]["id"] = "blind-99999"
            answer = "```\n" + "\n".join(json.dumps(row) for row in rows) + "\n```"
            if self.always_bad or self.bad_first and len(self.scoring) == 1:
                answer = "bad output"
        if role == "P":
            thread = f"p-session-{len(self.calls):04d}"
            rollout = Path.home() / ".codex" / "sessions" / "2026" / "12" / "21"
            rollout.mkdir(parents=True, exist_ok=True)
            (rollout / f"rollout-{thread}.jsonl").write_text(
                json.dumps(dict(type="event_msg", payload=dict(type="task_complete"))) + "\n")
            events = [
                dict(type="thread.started", thread_id=thread, model="gpt-6-sol"),
                *([dict(type="item.completed", item=dict(type="command_execution", status="failed", exit_code=1))]
                  if prompt.startswith("Try to ") else []),
                dict(type="item.completed", item=dict(type="agent_message", text=answer)),
                dict(type="turn.completed", usage=dict(input_tokens=10, output_tokens=5))]
            if self.missing_metadata and self.scoring:
                events.pop()
            raw = "\n".join(json.dumps(e) for e in events) + "\n"
        else:
            raw = json.dumps(dict(session_id=f"s-session-{len(self.calls):04d}", model="claude-opus-5-5",
                                  usage=dict(input_tokens=10, output_tokens=5), result=answer))
        return subprocess.CompletedProcess(cmd, 0, raw, "")


class DriverTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="eng58-driver-")
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        old_home = os.environ.get("HOME")
        os.environ["HOME"] = str(self.root / "home")  # stub session files must never reach the real ~/.codex
        (self.root / "home").mkdir()
        self.addCleanup(lambda: os.environ.__setitem__("HOME", old_home))
        self.dump = HERE / "_synthetic/dump-A"
        self.rule = self.root / "slice-rule.json"
        self.rule.write_text('{"maxPacketLinesPerSlice":1}\n')
        self.prompts = self.root / "prompts"
        self.output = self.root / "output"
        self.raw = self.root / "raw"
        self.scratch = self.root / "scratch"
        for path in (self.prompts, self.output, self.raw, self.scratch):
            path.mkdir()
        self.registry = self.root / "registry.json"
        self.registry.write_text('{"seed":"synthetic-seed-123456789","streams":[]}\n')
        digest = common.digest(self.registry.read_bytes())
        (self.root / "registry.json.sha256").write_text(digest + "\n")
        self.layout = self.root / "layout.json"
        self.layout.write_text(json.dumps(dict(repo=[str(driver.ROOT)],
                                               volume=dict(image=str(self.root / "image"), mountpoint=str(self.root / "mount")),
                                               private=[], packets=[str(self.dump / "packets")], scorerWorkspaces=[])))
        self.args = SimpleNamespace(packets=self.dump / "packets", seal=self.dump / "seal.json",
                                    slice_rule=self.rule, prompts=self.prompts, output=self.output,
                                    raw_dir=self.raw, temp_root=self.scratch, layout=self.layout,
                                    template_dir=HERE / "_synthetic", registry=self.registry,
                                    registry_sha256=digest, mapping=driver.ROOT / "backend/src/test/java/com/studysnap/backend/benchmark/evidence-mapping.json",
                                    human=None, rubric=HERE / "_synthetic/pilot-scorer-template-P.txt",
                                    rubric_sha256=driver.PINS["pilot-scorer-template-P.txt"],
                                    all_seals=[self.dump / "seal.json"],
                                    allowed=self.dump / "packets/NOTE_ADAPTIVE.jsonl",
                                    denied=self.registry, denied_write=self.root / "denied",
                                    p_model="gpt-6-sol", s_model="claude-opus-5-5", max_s_calls=2)

    def test_five_pins_match_java_source_and_template_bytes(self):
        source = (driver.ROOT / "backend/src/test/java/com/studysnap/backend/benchmark/FreezeInstruments.java").read_text()
        self.assertEqual(len(driver.PINS), 5)
        for role in ("P", "S"):
            name = f"pilot-scorer-template-{role}.txt"
            self.assertRegex(source, r'CLASS_A_' + role + r' = "' + driver.PINS[name] + r'"')
            self.assertEqual(common.digest(driver.template(role, self.args.template_dir)), driver.PINS[name])
        for name, digest in driver.PINS.items():
            if name.startswith("classb-"):
                self.assertIn('"' + name + '", "' + digest + '"', source)

    def test_render_keeps_pair_in_slice_and_one_output_per_prompt(self):
        driver.render(self.args)
        self.assertEqual(len(list(self.prompts.iterdir())), 4)
        chunks, _ = driver.slices(self.args.packets, self.args.seal, self.rule)
        self.assertEqual(len(chunks), 1)
        for role in ("P", "S"):
            for side in ("A", "B"):
                body = (self.prompts / f"{role}-NOTE_ADAPTIVE-0001-{side}.prompt.txt").read_text()
                packet = json.loads(body.split("THE PACKET\n\n", 1)[1].split("\n\nWHAT TO JUDGE", 1)[0])
                self.assertEqual(len(packet["outputs"]), 1)
                self.assertEqual(packet["outputs"][0]["placement"], side)

    def test_render_refuses_pin_or_rule_change(self):
        original = driver.PINS["pilot-scorer-template-P.txt"]
        driver.PINS["pilot-scorer-template-P.txt"] = "0" * 64
        try:
            with self.assertRaises(common.Refused): driver.render(self.args)
        finally:
            driver.PINS["pilot-scorer-template-P.txt"] = original
        self.rule.write_text('{"maxPacketLinesPerSlice":2}\n')
        with self.assertRaises(common.Refused): driver.slices(self.args.packets, self.args.seal, self.rule)

    def test_score_rows_reject_wrong_id_duplicate_and_structure(self):
        expected = {"blind-00001": {"choices": ["membrane", "wall"], "correctIndex": 0, "questionFormat": "MCQ"}}
        def block(rows): return "```\n" + "\n".join(json.dumps(row) for row in rows) + "\n```"
        good = clean("blind-00001", "P")
        self.assertEqual(len(driver.score_rows(block([good]), "P", expected).splitlines()), 1)
        with self.assertRaises(common.Refused): driver.score_rows(block([good]), "P", dict(expected, **{
            "blind-00002": expected["blind-00001"]}))
        for change in ({"id": "blind-99999"}, {"criticalType": "WRONG_KEY"},
                       {"defensibleAnswerCount": 2}, {"modeAlignment": 6},
                       {"scorerRole": "S"}):
            bad = dict(good, **change)
            with self.assertRaises(common.Refused): driver.score_rows(block([bad]), "P", expected)
        with self.assertRaises(common.Refused): driver.score_rows(block([good, good]), "P", expected)
        with self.assertRaises(ValueError): driver.score_rows("plain text", "P", expected)

    def test_nonclean_quote_must_be_in_synthetic_packet(self):
        question = {"question": "Which boundary?", "choices": ["membrane", "wall"],
                    "explanation": "A membrane is a boundary.", "correctIndex": 0,
                    "questionFormat": "MCQ"}
        expected = {"blind-00001": (question, ["Cells have membranes."])}
        row = dict(clean("blind-00001", "P"), critical=True, criticalType="OTHER",
                   rationale="The explanation does not teach.", rationaleQuote="invented text",
                   rootCause="GENERATOR")
        block = lambda r: "```\n" + json.dumps(r) + "\n```"
        with self.assertRaises(common.Refused): driver.score_rows(block(row), "P", expected)
        row["rationaleQuote"] = "A membrane is a boundary."
        self.assertEqual(len(driver.score_rows(block(row), "P", expected).splitlines()), 1)

    def assert_gate_precedes_every_p_launch(self, calls):
        """The custody gate must pass before ANY P launch of a batch, canary launches included."""
        last_other = None
        for command in calls:
            if command[0] == "sandbox-exec":
                self.assertIsNotNone(last_other)
                self.assertIn("inspect_custody.py", " ".join(last_other))
            else:
                last_other = command

    def test_score_and_check_rebuild_provenance_and_gate_each_call(self):
        driver.render(self.args)
        stub = Stub()
        driver.score(self.args, stub)
        self.assert_gate_precedes_every_p_launch(stub.calls)
        self.assertEqual(stub.scoring, ["P", "P", "S", "S"])
        self.assertEqual(len((self.output / "P.jsonl").read_text().splitlines()), 2)
        self.assertEqual(len((self.output / "S.jsonl").read_text().splitlines()), 2)
        self.assertEqual(len(driver.history(self.output / "invocations.jsonl")), 4)
        self.assertEqual(sum("inspect_custody.py" in " ".join(c) for c in stub.calls), 4)
        # one canary (3 launches) for the whole run, then one scoring call per P output
        self.assertEqual(sum(c[0] == "sandbox-exec" for c in stub.calls), 5)
        self.assertEqual([p[1] for p in stub.prompts[:3]], ["Read the", "Try to", "Try to"])
        self.assertEqual(sum(p[1] in ("Read the", "Try to") for p in stub.prompts), 3)
        self.assertEqual(sum("make_scorer_p_profile.py" in " ".join(c) for c in stub.calls), 2)
        self.assertEqual(sum(c[0] == "claude" for c in stub.calls), 2)
        profiles = [c for c in stub.calls if "make_scorer_p_profile.py" in " ".join(c)]
        self.assertTrue(all(str(self.registry) in c for c in profiles))
        for index, command in enumerate(stub.calls):
            if "inspect_custody.py" in " ".join(command):
                self.assertIn(stub.calls[index + 1][0], ("sandbox-exec", "claude"))
        for command in stub.calls:
            if command[0] == "sandbox-exec":
                self.assertIn("danger-full-access", command)
                self.assertIn("--skip-git-repo-check", command)
            if command[0] == "claude":
                self.assertIn("--strict-mcp-config", command)
                self.assertIn("--no-session-persistence", command)
        self.assertTrue(all(stat.S_IMODE(path.stat().st_mode) == 0o600 for path in self.raw.iterdir()))
        driver.check(self.args, stub)
        self.assertTrue(any(c[0].endswith("mvnw") for c in stub.calls))

    def declared(self):
        return json.loads((self.output / "missing.json").read_text())

    def test_failed_call_stops_then_is_skipped_and_declared_missing(self):
        driver.render(self.args)
        for label, fail_at, role in (("P", 1, "P"), ("S", 4, "S")):
            with self.subTest(role=label):
                self.args.output = self.root / ("out-" + label)
                self.args.raw_dir = self.root / ("raw-" + label)
                self.args.output.mkdir()
                self.args.raw_dir.mkdir()
                stub = Stub()
                stub.fail_scoring = {fail_at}
                with self.assertRaises(common.Refused):
                    driver.score(self.args, stub)
                self.assertEqual(len(stub.scoring), fail_at)  # the run stops at the failure
                again = Stub()
                driver.score(self.args, again)
                self.assertEqual(len(again.scoring), 4 - fail_at)  # the failed call is not asked again
                declared = json.loads((self.args.output / "missing.json").read_text())
                other = "S" if role == "P" else "P"
                self.assertTrue(declared[role])
                self.assertEqual(declared[other], [])
                self.assertEqual(len((self.args.output / f"{role}.jsonl").read_text().splitlines()), 1)
                self.assertEqual(len((self.args.output / f"{other}.jsonl").read_text().splitlines()), 2)
                driver.check(self.args, again)
                command = next(c for c in again.calls if c[0].endswith("mvnw"))
                self.assertIn("-Dllm.benchmark.realrun.classa.missing=" + str(self.args.output / "missing.json"), command)
                (self.args.output / "missing.json").chmod(0o600)
                (self.args.output / "missing.json").write_bytes(common.missing_bytes({"P": [], "S": []}))
                with self.assertRaises(common.Refused):
                    driver.check(self.args, again)

    def test_interrupted_call_is_final_and_a_second_run_is_refused(self):
        driver.render(self.args)
        stub = Stub()

        def runner(command, **kwargs):
            result = stub(command, **kwargs)
            if len(stub.scoring) == 1 and command[0] == "sandbox-exec":
                raise KeyboardInterrupt("synthetic")
            return result

        with self.assertRaises(KeyboardInterrupt):
            driver.score(self.args, runner)
        with common.run_lock(self.output):
            with self.assertRaises(common.Refused):
                driver.score(self.args, Stub())
        again = Stub()
        again.calls = [["earlier-run"]] * 100
        driver.score(self.args, again)
        self.assertEqual(len(again.scoring), 3)
        self.assertEqual(driver.history(self.output / "invocations.jsonl")[0]["outcome"], "CALL_FAIL")

    def test_rows_the_java_validator_refuses_are_refused_here(self):
        chunks, _ = driver.slices(self.args.packets, self.args.seal, self.rule)
        question = {"questionFormat": "TRUE_FALSE", "question": "Synthetic statement to judge here", "choices": []}
        clean = dict(schemaVersion=2, id="blind-00001", reviewerId="reviewer-P", invocationId="P-run",
                     scorerRole="P", factuallyCorrect="YES", grounding="GROUNDED", critical=False,
                     criticalType=None, modeAlignment=4, cognitiveDemand=2, clarity=5, faithfulness=5,
                     distractorPlausibility=None, seriousGiveaway=None, giveawayPattern=None,
                     defensibleChoiceIds=None, defensibleAnswerCount=1, keyDefensible=True,
                     ambiguityClass="NONE", borderline=False, rationale=None, rationaleQuote=None,
                     rootCause=None, inputSpanQuote=None)

        def score(**changes):
            row = dict(clean, **changes)
            return driver.score_rows("```\n" + json.dumps(row) + "\n```", "P", {row["id"]: question})

        score()
        flagged = dict(critical=True, rationale="why", rationaleQuote="Synthetic statement to judge",
                       rootCause="GENERATOR", criticalType="KEY_NOT_DEFENSIBLE", defensibleAnswerCount=0,
                       ambiguityClass="MATERIAL", keyDefensible=False)
        score(**flagged)
        for changes in (dict(flagged, keyDefensible=True), dict(schemaVersion=2.0),
                        dict(flagged, criticalType="SECOND_DEFENSIBLE_ANSWER", defensibleAnswerCount=2147483648,
                             keyDefensible=True)):
            with self.assertRaises(common.Refused):
                score(**changes)
        self.assertEqual(driver._normal("  A\u2028B \t C  "), "a\u2028b c")
        question = dict(question, question="Synthetic\u2028statement to judge here")
        row = dict(clean, **dict(flagged, rationaleQuote=question["question"]))
        driver.score_rows("```\n" + json.dumps(row, ensure_ascii=False) + "\n```", "P", {row["id"]: question})
        self.assertTrue(driver._found("abcd\U0001F600ef", ["xx abcd\U0001F600ef yy"]))  # 8 UTF-16 units, 7 code points

    def test_failed_canary_allows_no_scoring_call(self):
        driver.render(self.args)
        stub = Stub()
        stub.fail_canary = True
        with self.assertRaises(common.Refused):
            driver.score(self.args, stub)
        self.assertEqual(stub.scoring, [])
        self.assertEqual(driver.history(self.output / "invocations.jsonl"), [])

    def test_canary_uses_full_stubbed_launches(self):
        stub = Stub()
        driver.canary(self.args, stub)
        self.assertEqual(sum(c[0] == "sandbox-exec" for c in stub.calls), 3)
        self.assertEqual(sum("inspect_custody.py" in " ".join(c) for c in stub.calls), 1)
        self.args.p_model = "gpt-6-astra"
        second = Stub()
        driver.canary(self.args, second)
        self.assertTrue(all("gpt-6-astra" in c for c in second.calls if c[0] == "sandbox-exec"))

    def three_items(self):
        """A temp copy of the synthetic dump with three items per output, so one row can fail among good ones."""
        copy = self.root / "dump-three"
        (copy / "packets").mkdir(parents=True)
        pair = json.loads((self.dump / "packets/NOTE_ADAPTIVE.jsonl").read_text())
        number = 0
        for out in pair["outputs"]:
            first = out["items"][0]
            out["items"] = []
            for _ in range(3):
                number += 1
                out["items"].append(dict(first, itemId=f"blind-{number:05d}"))
        packet = copy / "packets/NOTE_ADAPTIVE.jsonl"
        packet.write_text(json.dumps(pair, separators=(",", ":")) + "\n")
        seal = json.loads((self.dump / "seal.json").read_text())
        seal["packetFiles"][0]["sha256"] = common.digest(packet.read_bytes())
        seal["lineCount"] = number
        (copy / "seal.json").write_text(json.dumps(seal, separators=(",", ":")))
        (copy / "seal.json.sha256").write_text(common.digest((copy / "seal.json").read_bytes()) + "\n")
        layout = json.loads(self.layout.read_text())
        layout["packets"] = [str(copy / "packets")]
        self.layout.write_text(json.dumps(layout))
        self.args.packets, self.args.seal = copy / "packets", copy / "seal.json"
        self.args.all_seals, self.args.allowed = [copy / "seal.json"], packet
        driver.render(self.args)

    def rows(self, name):
        return [json.loads(line)["id"] for line in (self.output / name).read_text().splitlines()]

    def test_one_bad_row_is_missing_and_the_good_rows_are_kept(self):
        self.three_items()
        stub = Stub()
        stub.bad_quotes = {"P": [1], "S": [2]}
        with mock.patch.object(driver.common, "MAX_INVALID_IN_A_ROW", 10):  # every reply here has a bad row
            driver.score(self.args, stub)
        declared = json.loads((self.output / "missing.json").read_text())
        self.assertEqual(declared, {"P": ["blind-00002", "blind-00005"], "S": ["blind-00003", "blind-00006"]})
        for role in ("P", "S"):
            self.assertEqual(sorted(self.rows(role + ".jsonl") + declared[role]),
                             [f"blind-{n:05d}" for n in range(1, 7)])
        self.assertEqual({e["outcome"] for e in driver.history(self.output / "invocations.jsonl")}, {"BAR1_FAIL"})
        driver.check(self.args, stub)
        for target in (self.output / "S.jsonl", next(self.output.glob("P-*-A.jsonl"))):
            original = target.read_bytes()
            target.chmod(0o600)
            target.write_bytes(original.split(b"\n", 1)[1])
            with self.assertRaises(common.Refused):
                driver.check(self.args, stub)
            target.write_bytes(original)
        fragment, joined = self.output / next(self.output.glob("S-*-A.jsonl")).name, self.output / "S.jsonl"
        before = fragment.read_bytes(), joined.read_bytes()
        fragment.chmod(0o600)
        joined.chmod(0o600)
        changed = before[0].replace(b'"modeAlignment":4', b'"modeAlignment":3', 1)
        fragment.write_bytes(changed)  # both edited together: only the comparison with the raw reply can see it
        joined.write_bytes(before[1].replace(before[0], changed))
        with self.assertRaises(common.Refused):
            driver.check(self.args, stub)
        fragment.write_bytes(before[0])
        joined.write_bytes(before[1])
        driver.check(self.args, stub)
        declared_file = self.output / "missing.json"
        declared_file.chmod(0o600)
        declared_file.write_bytes(common.missing_bytes({"P": [], "S": []}))
        with self.assertRaises(common.Refused):
            driver.check(self.args, stub)

    def test_rows_are_recovered_from_a_log_written_before_the_run_finished(self):
        self.three_items()
        first = Stub()
        first.bad_quotes = {"P": [0]}
        first.fail_scoring = {2}
        with self.assertRaises(common.Refused):
            driver.score(self.args, first)
        self.assertEqual(list(self.output.glob("P-*.jsonl")), [])
        driver.score(self.args, Stub())
        declared = json.loads((self.output / "missing.json").read_text())
        self.assertEqual(declared["P"], ["blind-00001", "blind-00004", "blind-00005", "blind-00006"])
        self.assertEqual(self.rows("P.jsonl"), ["blind-00002", "blind-00003"])

    def test_nothing_is_recovered_unless_the_call_and_reply_check_out(self):
        self.three_items()
        stub = Stub()
        stub.bad_quotes = {"P": [0, 1, 2]}
        driver.score(self.args, stub)
        self.assertEqual(self.rows("P.jsonl"), [])
        self.assertEqual(len(json.loads((self.output / "missing.json").read_text())["P"]), 6)
        other = self.root / "second-output"
        other.mkdir()
        self.output = self.args.output = other
        one = Stub()
        one.bad_quotes = {"P": [0]}
        driver.score(self.args, one)
        entry = driver.history(other / "invocations.jsonl")[0]
        pair = driver.slices(self.args.packets, self.args.seal, self.rule)[0][0][1]
        expected = driver.expected_ids(pair, "A")
        self.assertEqual(len(driver.recovered_rows(entry, self.raw, expected)[1]), 2)
        for field, value in (("requestedModel", "other-model"), ("declaredSessionId", "other-session"),
                             ("outputTokens", 999), ("outcome", "CALL_FAIL")):
            self.assertEqual(driver.recovered_rows(dict(entry, **{field: value}), self.raw, expected), (b"", set()), field)
        rollout = next((Path.home() / ".codex/sessions").rglob(f"*{entry['declaredSessionId']}.jsonl"))
        original = rollout.read_text()
        rollout.write_text(json.dumps(dict(type="response_item", payload=dict(type="function_call"))) + "\n" + original)
        self.assertEqual(driver.recovered_rows(entry, self.raw, expected), (b"", set()))
        rollout.write_text(original)
        fewer = dict(list(expected.items())[:2])
        self.assertEqual(driver.recovered_rows(entry, self.raw, fewer), (b"", set()))
        stray = dict(expected)
        stray["blind-99999"] = stray.pop("blind-00002")
        self.assertEqual(driver.recovered_rows(entry, self.raw, stray), (b"", set()))
        stored = self.raw / entry["rawOutputSha256"]
        stored.chmod(0o600)
        stored.write_bytes(stored.read_bytes() + b"\n")
        with self.assertRaises(common.Refused):
            driver.recovered_rows(entry, self.raw, expected)

    def test_one_retry_and_bar_one_is_final(self):
        driver.render(self.args)
        driver.score(self.args, Stub(bad_first=True))
        self.assertEqual([e["outcome"] for e in driver.history(self.output / "invocations.jsonl")[:2]],
                         ["PARSE_FAIL", "PASS"])
        second = self.root / "second-output"
        second.mkdir()
        self.args.output = second
        with self.assertRaises(common.Refused): driver.score(self.args, Stub(always_bad=True))
        self.assertEqual([e["outcome"] for e in driver.history(second / "invocations.jsonl")],
                         ["PARSE_FAIL"] * 6)  # one retry each; the third output in a row stops the run
        third = self.root / "third-output"
        third.mkdir()
        self.args.output = third
        with self.assertRaises(common.Refused): driver.score(self.args, Stub(stray=True))
        self.assertEqual([e["outcome"] for e in driver.history(third / "invocations.jsonl")], ["BAR1_FAIL"] * 3)

    def test_wrong_shaped_reply_is_logged_and_never_asked_again(self):
        self.assertIs(driver.prior.common, driver.common)  # one Refused class across both drivers
        driver.render(self.args)
        stub = Stub()

        def runner(command, **kwargs):
            result = stub(command, **kwargs)
            if command[0] == "sandbox-exec" and len(stub.scoring) == 1:
                result.stdout = result.stdout.replace('\\"criticalType\\": null', '\\"criticalType\\": []')
            return result

        driver.score(self.args, runner)  # one bad reply is that output's problem, not the run's
        self.assertEqual([e["outcome"] for e in driver.history(self.output / "invocations.jsonl")],
                         ["BAR1_FAIL"] + ["PASS"] * 3)
        self.assertEqual(len(stub.scoring), 4)  # nothing asked twice
        self.assertTrue(json.loads((self.output / "missing.json").read_text())["P"])

    def test_incomplete_scorer_envelope_is_logged_as_bar_one(self):
        driver.render(self.args)
        with self.assertRaises(common.Refused): driver.score(self.args, Stub(missing_metadata=True))
        self.assertEqual([e["outcome"] for e in driver.history(self.output / "invocations.jsonl")],
                         ["BAR1_FAIL"])

    def test_s_cap_and_missing_seal_refuse(self):
        driver.render(self.args)
        self.args.all_seals = []
        stub = Stub()
        with self.assertRaises(common.Refused): driver.score(self.args, stub)
        self.assertFalse(stub.calls)
        self.args.all_seals = [self.dump / "seal.json"]
        self.args.max_s_calls = 1
        driver.score(self.args, Stub())
        self.assertFalse((self.output / "S.jsonl").exists())
        self.assertEqual(len([e for e in driver.history(self.output / "invocations.jsonl") if e["role"] == "S"]), 1)

    def test_s_cap_must_be_explicit(self):
        driver.render(self.args)
        self.args.max_s_calls = None
        stub = Stub()
        with self.assertRaises(common.Refused): driver.score(self.args, stub)
        self.assertFalse(stub.calls)

    def test_registry_digest_refused_before_launch(self):
        driver.render(self.args)
        self.args.registry_sha256 = "0" * 64
        stub = Stub()
        with self.assertRaises(common.Refused): driver.score(self.args, stub)
        self.assertFalse(stub.calls)

    def test_check_rejects_prompt_digest_and_session_reuse(self):
        driver.render(self.args)
        stub = Stub()
        driver.score(self.args, stub)
        log = self.output / "invocations.jsonl"
        rows = driver.history(log)
        rows[0]["promptSha256"] = "0" * 64
        log.write_text("\n".join(json.dumps(e) for e in rows) + "\n")
        with self.assertRaises(common.Refused): driver.check(self.args, stub)
        rows[0]["promptSha256"] = common.digest((self.prompts / f"P-{rows[0]['sliceId']}.prompt.txt").read_bytes())
        rows[1]["declaredSessionId"] = rows[0]["declaredSessionId"]
        raw = self.raw / rows[1]["rawOutputSha256"]
        events = [json.loads(line) for line in raw.read_text().splitlines()]
        events[0]["thread_id"] = rows[0]["declaredSessionId"]
        rows[1]["rawOutputSha256"] = common.raw_store(self.raw,
                ("\n".join(json.dumps(event) for event in events) + "\n").encode())
        log.write_text("\n".join(json.dumps(e) for e in rows) + "\n")
        with self.assertRaises(common.Refused): driver.check(self.args, stub)


if __name__ == "__main__":
    unittest.main()
