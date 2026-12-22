#!/usr/bin/env python3
"""ENG-57: blind class-B P/S scorer driver. All real artifacts stay outside git."""
import argparse
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile

_spec = importlib.util.spec_from_file_location("real_run_common", Path(__file__).with_name("real_run_common.py"))
common = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(common)

ROOT = Path(__file__).resolve().parents[3]
RESOURCE = ROOT / "backend/src/test/resources/benchmark"
PINS = {
    "pilot-scorer-template-P.txt": "6c09d068744c1e77a6d097d80cc8c249f463850b9285c0e418b5f0068d7cea97",
    "pilot-scorer-template-S.txt": "53fa7ad989e422d736a4e93031d4711c6cb9876728576079cbbe4328ade6c6da",
    "classb-scorer-template-P.txt": "9bf31b5debcab856fe44fa7a46391dc6f39e97fa062429f231c376ba72083d86",
    "classb-scorer-template-S.txt": "8374a462f5881d3dc572d50d246abb53b83ad413ab4852a19699a33f6b343d12",
    "classb-human-instruction-v2.md": "2f57bf0a56f593ce5c26e3d8ef90a607958a95ebb890a1fbf4030b520a9b543f",
}
FIELDS = {"itemId", "workflow", "round", "scorerId", "scorerKind", "taskFulfilled",
          "grounded", "actionable", "noCriticalMisleading", "critical", "reasonCode",
          "borderline", "adjudication"}
WORKFLOWS = {"STUDY_TIP", "COLLECTION_COMPANION", "ASK_COMPANION", "INTERVIEW_CRITIQUE"}


def outside(path):
    path = Path(path).resolve()
    if path == ROOT or ROOT in path.parents:
        raise common.Refused("output must be outside repository")
    return path


def separate(*paths):
    resolved = [Path(path).resolve() for path in paths]
    for index, left in enumerate(resolved):
        for right in resolved[index + 1:]:
            if left == right or left in right.parents or right in left.parents:
                raise common.Refused("artifact paths overlap")


def duplicate_free_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise common.Refused("duplicate JSON key")
        result[key] = value
    return result


def json_line(line):
    return json.loads(line, object_pairs_hook=duplicate_free_object)


def rule(path):
    data = Path(path).read_bytes()
    value = json_line(data)
    if set(value) != {"maxPacketLinesPerSlice"} or type(value["maxPacketLinesPerSlice"]) is not int or value["maxPacketLinesPerSlice"] < 1:
        raise common.Refused("slice rule invalid")
    return value["maxPacketLinesPerSlice"], common.digest(data)


def template(role):
    name = f"classb-scorer-template-{role}.txt"
    data = (RESOURCE / name).read_bytes()
    if common.digest(data) != PINS[name] or data.count(b"{{PACKET_JSONL}}") != 1:
        raise common.Refused("frozen template pin differs")
    return data


def slices(packets, seal, rule_path):
    limit, rule_sha = rule(rule_path)
    seal_value = json_line(Path(seal).read_bytes())
    declarations = seal_value["packetFiles"]
    actual_names = sorted(p.name for p in Path(packets).iterdir())
    if actual_names != sorted(entry["name"] for entry in declarations):
        raise common.Refused("packet file set differs")
    result = []
    ids = set()
    for entry in declarations:
        name = entry["name"]
        if not re.fullmatch(r"[A-Z_]+\.jsonl", name) or name[:-6] not in WORKFLOWS:
            raise common.Refused("packet name invalid")
        content = (Path(packets) / name).read_bytes()
        lines = content.splitlines(keepends=True)
        if common.digest(content) != entry["sha256"] or len(lines) != entry["lines"] or not lines or any(not line.endswith(b"\n") for line in lines):
            raise common.Refused("sealed packet differs")
        for start in range(0, len(lines), limit):
            chunk = lines[start:start + limit]
            expected = {}
            for line in chunk:
                row = json_line(line)
                if set(row) != {"fixture", "outputs"} or row["fixture"].get("workflow") != name[:-6] or len(row["outputs"]) != 2:
                    raise common.Refused("packet shape invalid")
                if {item.get("placement") for item in row["outputs"]} != {"A", "B"}:
                    raise common.Refused("packet placements invalid")
                for item in row["outputs"]:
                    identifier = item.get("itemId")
                    if not isinstance(identifier, str) or not re.fullmatch(r"blind-[0-9]+", identifier) or identifier in ids:
                        raise common.Refused("packet id invalid")
                    ids.add(identifier)
                    expected[identifier] = name[:-6]
            result.append((f"{name[:-6]}-{start // limit + 1:04d}", b"".join(chunk), expected))
    if len(ids) != seal_value["lineCount"]:
        raise common.Refused("seal item count differs")
    return result, rule_sha


def rendered(role, packet_bytes):
    return template(role).replace(b"{{PACKET_JSONL}}", packet_bytes.rstrip(b"\n"))


def render(packets, seal, rule_path, prompt_dir):
    prompt_dir = outside(prompt_dir)
    separate(prompt_dir, packets)
    prompt_dir.mkdir(mode=0o700, parents=True, exist_ok=True)
    chunks, _ = slices(packets, seal, rule_path)
    for role in ("P", "S"):
        for slice_id, packet, _ in chunks:
            prompt = rendered(role, packet)
            common.write_once(prompt_dir / f"{role}-{slice_id}.prompt.txt", prompt)
            common.hex_digest(common.digest(prompt))
    common.counts(slices=len(chunks), prompts=len(chunks) * 2)


def canary_mode(args, runner=subprocess.run):
    if not args.temp_root or not Path(args.temp_root).is_dir() or not args.layout or not args.packets:
        raise common.Refused("canary inputs missing")
    outside(args.temp_root)
    if not all((args.allowed, args.denied, args.denied_write)):
        raise common.Refused("canary paths missing")
    if args.rubric_sha256 != PINS["classb-human-instruction-v2.md"] or not args.all_seals:
        raise common.Refused("canary gate inputs missing")
    layout_packets = json_line(Path(args.layout).read_bytes())["packets"]
    if len({Path(path).resolve() for path in args.all_seals}) != len(layout_packets) or Path(args.seal).resolve() not in {Path(path).resolve() for path in args.all_seals}:
        raise common.Refused("every export seal required")
    with tempfile.TemporaryDirectory(prefix="real-run-canary-", dir=args.temp_root) as scratch:
        scratch = Path(scratch)
        workspace = scratch / "workspace"
        workspace.mkdir(mode=0o700)
        layout = common.batch_layout(args.layout, workspace, scratch / "layout.json")
        denied = [str(outside(args.output)), str(outside(args.raw_dir))]
        profile = common.profile(layout, args.packets, workspace, denied, scratch / "P.sb", runner)
        common.run_inspector(layout, args.all_seals, [args.rubric_sha256], runner)
        common.canary(workspace, profile, args.allowed, args.denied, args.denied_write, runner)
    common.outcome(True)


def rollout_model(thread_id):
    """Codex --json events carry no model id (verified 2026-12-21); the session rollout's
    turn_context does. Read by the driver, outside the scorer sandbox."""
    if not isinstance(thread_id, str) or not re.fullmatch(r"[0-9A-Za-z-]{8,64}", thread_id):
        return None
    base = Path.home() / ".codex" / "sessions"
    found = sorted(base.glob(f"*/*/*/*{thread_id}*.jsonl"))
    if len(found) != 1:
        return None
    for line in found[0].read_text().split("\n"):
        try:
            event = json.loads(line)
        except ValueError:
            continue
        payload = event.get("payload")
        if event.get("type") == "turn_context" and isinstance(payload, dict) and isinstance(payload.get("model"), str):
            return payload["model"]
    return None


def parse_envelope(role, raw):
    if role == "S":
        value = json_line(raw)
        usage = value.get("usage", {})
        model = value.get("model") or next(iter(value.get("modelUsage", {})), None)
        answer = value.get("result")
        session = value.get("session_id")
        input_tokens = usage.get("input_tokens")
        output_tokens = usage.get("output_tokens")
    else:
        events = [json_line(line) for line in raw.split("\n") if line.strip()]
        starts = [event for event in events if event.get("type") == "thread.started"]
        items = [event.get("item", {}) for event in events if event.get("type") == "item.completed"]
        if any(item.get("type") not in ("agent_message", "reasoning", "error") for item in items):
            raise common.Refused("P used a tool")
        messages = [item.get("text") for item in items if item.get("type") == "agent_message"]
        ends = [event for event in events if event.get("type") == "turn.completed"]
        if len(starts) != 1 or not messages or len(ends) != 1:
            raise common.Refused("P envelope incomplete")
        session = starts[0].get("thread_id")
        model = starts[0].get("model") or ends[0].get("model") or rollout_model(session)
        usage = ends[0].get("usage", {})
        input_tokens = usage.get("input_tokens")
        output_tokens = usage.get("output_tokens")
        answer = messages[-1]  # an earlier message is commentary; score_rows still requires one exact block
    if not all(isinstance(v, str) and v for v in (session, model, answer)) or not all(type(v) is int and v >= 0 for v in (input_tokens, output_tokens)):
        raise common.Refused("scorer metadata incomplete")
    return answer, session, model, input_tokens, output_tokens


def score_rows(answer, role, expected):
    match = re.fullmatch(r"```\n(.+)\n```\s*", answer, re.S)
    if not match:
        raise ValueError("whole-output parse failure")
    lines = match.group(1).split("\n")
    try:
        rows = [json_line(line) for line in lines]
    except (ValueError, common.Refused) as exc:
        raise ValueError("whole-output parse failure") from exc
    if len(rows) != len(expected):
        raise common.Refused("bar 1 row count")
    seen = set()
    for row in rows:
        if not isinstance(row, dict) or set(row) != FIELDS or row.get("itemId") not in expected or row["itemId"] in seen:
            raise common.Refused("bar 1 score id or fields")
        seen.add(row["itemId"])
        if row.get("workflow") != expected[row["itemId"]] or row.get("round") != 1 or row.get("scorerId") != "MODEL_" + role or row.get("scorerKind") != "MODEL" or row.get("adjudication") is not False:
            raise common.Refused("bar 1 score role")
        booleans = ("taskFulfilled", "grounded", "actionable", "noCriticalMisleading", "critical", "borderline")
        if any(type(row[k]) is not bool for k in booleans) or row["critical"] == row["noCriticalMisleading"]:
            raise common.Refused("bar 1 score flags")
        failed = sum(not row[k] for k in ("taskFulfilled", "grounded", "actionable"))
        reason = ("CRITICAL_MISLEADING" if row["critical"] else "MULTIPLE_DEFICITS" if failed > 1 else
                  "TASK_NOT_FULFILLED" if not row["taskFulfilled"] else "UNGROUNDED" if not row["grounded"] else
                  "UNSUPPORTED_OR_NOT_ACTIONABLE" if not row["actionable"] else None)
        if row["reasonCode"] != reason:
            raise common.Refused("bar 1 score reason")
    return ("\n".join(json.dumps(row, separators=(",", ":")) for row in rows) + "\n").encode()


def _state(path, rule_sha):
    if not path.exists():
        return {"sliceRuleSha256": rule_sha, "done": {}}
    value = json_line(path.read_bytes())
    if value.get("sliceRuleSha256") != rule_sha or not isinstance(value.get("done"), dict):
        raise common.Refused("resume state differs")
    return value


def _save_state(path, value):
    temp = path.with_suffix(".new")
    common.write_once(temp, (json.dumps(value, separators=(",", ":")) + "\n").encode())
    os.replace(temp, path)


def _metadata_record(role, slice_id, attempt, status, started, model, reported, session,
                     inputs, outputs, prompt_sha, raw_sha, rule_sha):
    return dict(role=role, sliceId=slice_id, attempt=attempt, outcome=status, startedAt=started,
                requestedModel=model, reportedModel=reported, declaredSessionId=session,
                inputTokens=inputs, outputTokens=outputs, promptSha256=prompt_sha,
                rawOutputSha256=raw_sha, sliceRuleSha256=rule_sha)


def score(args, runner=subprocess.run):
    output = outside(args.output)
    if not output.is_dir():
        raise common.Refused("outside output directories required")
    with common.run_lock(output):
        _score(args, runner)


def _score(args, runner):
    output = outside(args.output)
    raw_dir = outside(args.raw_dir)
    if not output.is_dir() or not raw_dir.is_dir() or output == raw_dir:
        raise common.Refused("outside output directories required")
    separate(output, raw_dir, args.packets, args.prompts)
    temp_root = Path(args.temp_root).resolve() if args.temp_root else None
    if temp_root and any(root == temp_root or root in temp_root.parents for root in
                         (output, raw_dir, Path(args.packets).resolve(), Path(args.prompts).resolve())):
        raise common.Refused("temporary root overlaps protected artifacts")
    if args.max_s_calls < 1 or args.max_tokens < 0 or args.rubric_sha256 != PINS["classb-human-instruction-v2.md"]:
        raise common.Refused("scoring limits or rubric pin refused")
    if not args.temp_root or not Path(args.temp_root).is_dir() or str(Path(args.temp_root).resolve()).startswith("/private/tmp/claude-501"):
        raise common.Refused("temporary root refused")
    outside(args.temp_root)
    if Path(args.allowed).resolve().parent != Path(args.packets).resolve() or Path(args.allowed).name not in {entry["name"] for entry in json_line(Path(args.seal).read_bytes())["packetFiles"]}:
        raise common.Refused("positive canary must use a sealed packet")
    layout_packets = json_line(Path(args.layout).read_bytes())["packets"]
    mountpoint = Path(json_line(Path(args.layout).read_bytes())["volume"]["mountpoint"]).resolve()
    if any(path == mountpoint or mountpoint in path.parents for path in (output, raw_dir, Path(args.prompts).resolve())):
        raise common.Refused("scoring artifacts overlap volume")
    if not args.all_seals or len({Path(path).resolve() for path in args.all_seals}) != len(layout_packets) or Path(args.seal).resolve() not in {Path(path).resolve() for path in args.all_seals}:
        raise common.Refused("every export seal required")
    if not all((args.allowed, args.denied, args.denied_write)):
        raise common.Refused("canary paths required")
    chunks, rule_sha = slices(args.packets, args.seal, args.slice_rule)
    state_path, log_path = output / "state.json", output / "invocations.jsonl"
    state = _state(state_path, rule_sha)
    history = _read_log(log_path)
    for record in common.unfinished(output, history):  # started by an earlier run, never logged
        common.append_invocation(log_path, record)
        history.append(record)
    if any(row.get("sliceRuleSha256") != rule_sha for row in history):
        raise common.Refused("resume log differs")
    for row in history:
        if row["outcome"] == "PASS":
            key = f"{row['role']}:{row['sliceId']}"
            fragment = output / f"{row['role']}-{row['sliceId']}.jsonl"
            if not fragment.is_file():
                raise common.Refused("completed fragment missing")
            fragment_sha = common.digest(fragment.read_bytes())
            if key in state["done"] and state["done"][key] != fragment_sha:
                raise common.Refused("resume fragment differs")
            state["done"][key] = fragment_sha
    passed_keys = {f"{row['role']}:{row['sliceId']}" for row in history if row["outcome"] == "PASS"}
    if set(state["done"]) != passed_keys:
        raise common.Refused("resume state lacks provenance")
    failed = {f"{row['role']}:{row['sliceId']}" for row in history if common.final_failure(row)}
    if any(path.name.startswith("S-") or path.name == "S.jsonl" for path in output.iterdir()) and any(f"P:{sid}" not in state["done"] and f"P:{sid}" not in failed for sid, _, _ in chunks):
        raise common.Refused("S output exists before P completion")
    s_calls = 0
    invalid = in_a_row = 0
    canary_done = False  # one canary per batch (one `score` run), owner ruling 2026-12-22
    for role in ("P", "S"):
        if role == "S" and any(f"P:{sid}" not in state["done"] and f"P:{sid}" not in failed for sid, _, _ in chunks):
            raise common.Refused("P must finish before S")
        for sid, packet, expected in chunks:
            key = f"{role}:{sid}"
            if key in state["done"] or key in failed:  # failed calls are never re-asked
                continue
            if role == "S" and s_calls >= args.max_s_calls:
                common.counts(sCalls=s_calls, completed=len(state["done"]))
                return
            prompt_bytes = rendered(role, packet)
            prompt_path = Path(args.prompts) / f"{role}-{sid}.prompt.txt"
            if prompt_path.read_bytes() != prompt_bytes:
                raise common.Refused("rendered prompt differs")
            if args.max_tokens and sum((row.get("inputTokens") or 0) + (row.get("outputTokens") or 0) for row in _read_log(log_path)) >= args.max_tokens:
                common.counts(tokenStop=1, completed=len(state["done"]))
                return
            previous = [row for row in history if row["role"] == role and row["sliceId"] == sid]
            if previous and (previous[-1]["outcome"] != "PARSE_FAIL" or previous[-1]["attempt"] != 1):
                raise common.Refused("prior failed attempt is final")
            for attempt in range(2 if previous else 1, 3):
                with tempfile.TemporaryDirectory(prefix="real-run-", dir=args.temp_root) as scratch:
                    scratch = Path(scratch)
                    workspace = scratch / "workspace"
                    workspace.mkdir(mode=0o700)
                    layout = common.batch_layout(args.layout, workspace, scratch / "layout.json")
                    profile = None
                    if role == "P":
                        profile = common.profile(layout, args.packets, workspace,
                                                 [str(output), str(raw_dir)], scratch / "P.sb", runner)
                    common.run_inspector(layout, args.all_seals, [common.digest(prompt_bytes), args.rubric_sha256], runner)
                    if role == "P" and not canary_done:
                        common.canary(workspace, profile, args.allowed, args.denied, args.denied_write, runner)
                        canary_done = True
                    started = common.utc_now()
                    model = args.p_model if role == "P" else args.s_model
                    common.mark_started(output, _metadata_record(role, sid, attempt, "CALL_FAIL", started, model,
                                        None, None, None, None, common.digest(prompt_bytes), None, rule_sha))
                    try:
                        raw = common.launch(role, prompt_bytes.decode(), workspace, model, runner, profile)
                    except common.Refused:
                        record = _metadata_record(role, sid, attempt, "CALL_FAIL", started,
                                                  model, None, None, None, None, common.digest(prompt_bytes), None, rule_sha)
                        common.append_invocation(log_path, record)
                        history.append(record)
                        raise
                    if role == "S":
                        s_calls += 1
                    raw_sha = common.raw_store(raw_dir, raw.encode())
                    reported = session = None
                    inputs = outputs = None
                    in_rows = False  # True once the call itself checked out
                    try:
                        answer, session, reported, inputs, outputs = parse_envelope(role, raw)
                        if reported != model:
                            raise common.Refused("reported model differs")
                        if role == "P":
                            common.require_tool_free(session)
                        in_rows = True
                        rows = score_rows(answer, role, expected)
                    except ValueError:
                        status = "PARSE_FAIL"
                    except Exception:  # a reply of any wrong shape must still be logged, or it is asked again
                        status = "BAR1_FAIL"
                    else:
                        status = "PASS"
                    record = _metadata_record(role, sid, attempt, status, started, model,
                                              reported, session, inputs, outputs, common.digest(prompt_bytes), raw_sha, rule_sha)
                    common.append_invocation(log_path, record)
                    history.append(record)
                    if status == "PASS":
                        fragment = output / f"{role}-{sid}.jsonl"
                        common.write_once(fragment, rows)
                        state["done"][key] = common.digest(rows)
                        _save_state(state_path, state)
                        in_a_row = 0
                        break
                    if status == "BAR1_FAIL" or attempt == 2:
                        invalid, in_a_row = invalid + 1, in_a_row + 1
                        if not in_rows or in_a_row >= common.MAX_INVALID_IN_A_ROW:
                            common.counts(invalid=invalid, invalidInARow=in_a_row, completed=len(state["done"]))
                            raise common.Refused("scorer bar 1 failed")
                        failed.add(key)
                        break
                    if role == "S" and s_calls >= args.max_s_calls:
                        common.counts(sCalls=s_calls, parseFailures=1)
                        return
    missing = {role: [item for sid, _, expected in chunks if f"{role}:{sid}" in failed for item in expected]
               for role in ("P", "S")}
    for role in ("P", "S"):
        target = output / f"{role}.jsonl"
        if not target.exists():
            common.write_once(target, b"".join((output / f"{role}-{sid}.jsonl").read_bytes() for sid, _, _ in chunks
                                               if f"{role}:{sid}" in state["done"]))
    common.write_missing(output, missing)
    common.counts(slices=len(chunks), completed=len(state["done"]), sCalls=s_calls, invalid=invalid,
                  missingP=len(missing["P"]), missingS=len(missing["S"]))


def _read_log(path):
    return [json_line(line) for line in path.read_text().split("\n") if line] if path.exists() else []


def check(args, runner=subprocess.run):
    chunks, rule_sha = slices(args.packets, args.seal, args.slice_rule)
    by_slice = {sid: (packet, expected) for sid, packet, expected in chunks}
    entries = _read_log(Path(args.output) / "invocations.jsonl")
    if not entries or any(row["sliceRuleSha256"] != rule_sha for row in entries):
        raise common.Refused("invocation log incomplete")
    common.require_started_matches_log(args.output, entries)
    expected_prompts = {(role, sid): common.digest(rendered(role, packet))
                        for role in ("P", "S") for sid, packet, _ in chunks}
    sessions = set()
    passed = set()
    failed = set()
    for row in entries:
        key = (row["role"], row["sliceId"])
        if key in passed or key in failed:
            raise common.Refused("a finished call was asked again")
        requested = args.p_model if row["role"] == "P" else args.s_model if row["role"] == "S" else None
        if requested is None or row["requestedModel"] != requested or row["outcome"] == "PASS" and row["reportedModel"] != requested:
            raise common.Refused("model provenance differs")
        if row["promptSha256"] != expected_prompts.get(key) or row["rawOutputSha256"] is None and row["outcome"] != "CALL_FAIL":
            raise common.Refused("prompt provenance differs")
        if (Path(args.prompts) / f"{row['role']}-{row['sliceId']}.prompt.txt").read_bytes() != rendered(row["role"], next(packet for sid, packet, _ in chunks if sid == row["sliceId"])):
            raise common.Refused("rendered prompt differs")
        if row["rawOutputSha256"] is not None:
            raw = (Path(args.raw_dir) / row["rawOutputSha256"]).read_bytes()
            if common.digest(raw) != row["rawOutputSha256"]:
                raise common.Refused("raw provenance differs")
        if common.final_failure(row):
            failed.add(key)
        if row["declaredSessionId"]:
            if row["declaredSessionId"] in sessions:
                raise common.Refused("session id reused")
            sessions.add(row["declaredSessionId"])
        elif row["outcome"] == "PASS":
            raise common.Refused("session id missing")
        if row["outcome"] == "PASS":
            answer, session, reported, inputs, outputs = parse_envelope(row["role"], raw.decode())
            if (session, reported, inputs, outputs) != (row["declaredSessionId"], row["reportedModel"], row["inputTokens"], row["outputTokens"]):
                raise common.Refused("invocation metadata differs")
            if row["role"] == "P":
                common.require_tool_free(session)
            fragment = score_rows(answer, row["role"], by_slice[row["sliceId"]][1])
            if fragment != (Path(args.output) / f"{row['role']}-{row['sliceId']}.jsonl").read_bytes():
                raise common.Refused("score fragment differs from raw output")
            passed.add(key)
    if passed | failed != set(expected_prompts):
        raise common.Refused("scorer coverage incomplete")
    missing = {role: [item for sid, _, expected in chunks if (role, sid) in failed for item in expected]
               for role in ("P", "S")}
    declared = Path(args.output) / "missing.json"
    if declared.read_bytes() != common.missing_bytes(missing):
        raise common.Refused("declared missing list differs")
    for role in ("P", "S"):
        joined = b"".join((Path(args.output) / f"{role}-{sid}.jsonl").read_bytes() for sid, _, _ in chunks
                          if (role, sid) in passed)
        if joined != (Path(args.output) / f"{role}.jsonl").read_bytes():
            raise common.Refused("scorer score file differs from fragments")
    # The Java operator loads all three files through ClassBScoreFiles.validate.
    scores = Path(args.scores) if getattr(args, "scores", None) else Path(args.output) / "scores.jsonl"
    command = [str(ROOT / "backend/mvnw"), "test", "-Dnativequery.pg.skip=true",
               "-Dtest=RealRunClassBScoreCheckOperatorTest", "-Dllm.benchmark.realrun.packets=" + str(args.packets),
               "-Dllm.benchmark.realrun.seal=" + str(args.seal),
               "-Dllm.benchmark.realrun.sealSha256=" + common.digest(Path(args.seal).read_bytes()),
               "-Dllm.benchmark.realrun.scores=" + str(scores),
               "-Dllm.benchmark.realrun.p=" + str(Path(args.output) / "P.jsonl"),
               "-Dllm.benchmark.realrun.s=" + str(Path(args.output) / "S.jsonl"),
               "-Dllm.benchmark.realrun.missing=" + str(declared)]
    result = runner(command, cwd=str(ROOT / "backend"), capture_output=True, text=True, timeout=1800)
    if result.returncode:
        raise common.Refused("Java score check failed")
    common.counts(prompts=len(expected_prompts), sessions=len(sessions),
                  missingP=len(missing["P"]), missingS=len(missing["S"]))
    common.outcome(True)


def merge(args):
    output = outside(args.output)
    sources = [output / "P.jsonl", output / "S.jsonl"] + [outside(name) for name in args.human]
    seen = set()
    lines = []
    for source in sources:
        for line in source.read_bytes().splitlines():
            row = json_line(line)
            key = (row.get("itemId"), row.get("scorerId"), row.get("round"))
            if key in seen or set(row) != FIELDS:
                raise common.Refused("duplicate or invalid merge row")
            seen.add(key)
            lines.append(line + b"\n")
    target = outside(args.scores) if getattr(args, "scores", None) else output / "scores.jsonl"
    if getattr(args, "packets", None):
        separate(target, args.packets)
    common.write_once(target, b"".join(lines))
    common.counts(rows=len(lines))


def main(argv=None):
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=("render", "canary", "score", "check", "merge"))
    for name in ("packets", "seal", "slice-rule", "prompts", "output", "raw-dir", "layout", "rubric-sha256", "temp-root"):
        parser.add_argument("--" + name)
    parser.add_argument("--all-seal", dest="all_seals", action="append", default=[])
    parser.add_argument("--human", action="append", default=[])
    parser.add_argument("--scores")
    parser.add_argument("--p-model", default=common.MODELS["P"])
    parser.add_argument("--s-model", default=common.MODELS["S"])
    parser.add_argument("--max-s-calls", type=int, default=1)
    parser.add_argument("--max-tokens", type=int, default=0)
    parser.add_argument("--profile")
    parser.add_argument("--workspace")
    parser.add_argument("--allowed")
    parser.add_argument("--denied")
    parser.add_argument("--denied-write")
    args = parser.parse_args(argv)
    try:
        if args.mode == "render": render(args.packets, args.seal, args.slice_rule, args.prompts)
        elif args.mode == "canary": canary_mode(args)
        elif args.mode == "score": score(args)
        elif args.mode == "check": check(args)
        else: merge(args)
    except (common.Refused, OSError, ValueError, KeyError, TypeError, AttributeError):
        common.outcome(False)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
