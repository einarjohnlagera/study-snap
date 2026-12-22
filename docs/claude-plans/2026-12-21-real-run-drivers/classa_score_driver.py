#!/usr/bin/env python3
"""ENG-58: sealed, pair-preserving class-A scoring. Real artifacts stay outside git."""
import argparse
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import unicodedata

HERE = Path(__file__).resolve().parent
def _load(name):
    spec = importlib.util.spec_from_file_location(name, HERE / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module

common = _load("real_run_common")
prior = _load("classb_score_driver")
prior.common = common
ROOT = HERE.parents[2]
PINS = {  # All five entries in FreezeInstruments.FROZEN_PINS.
    "pilot-scorer-template-P.txt": "6c09d068744c1e77a6d097d80cc8c249f463850b9285c0e418b5f0068d7cea97",
    "pilot-scorer-template-S.txt": "53fa7ad989e422d736a4e93031d4711c6cb9876728576079cbbe4328ade6c6da",
    "classb-scorer-template-P.txt": "9bf31b5debcab856fe44fa7a46391dc6f39e97fa062429f231c376ba72083d86",
    "classb-scorer-template-S.txt": "8374a462f5881d3dc572d50d246abb53b83ad413ab4852a19699a33f6b343d12",
    "classb-human-instruction-v2.md": "2f57bf0a56f593ce5c26e3d8ef90a607958a95ebb890a1fbf4030b520a9b543f",
}
FIELDS = {"schemaVersion", "id", "reviewerId", "invocationId", "scorerRole",
          "factuallyCorrect", "grounding", "critical", "criticalType", "modeAlignment",
          "cognitiveDemand", "clarity", "faithfulness", "distractorPlausibility",
          "seriousGiveaway", "giveawayPattern", "defensibleChoiceIds",
          "defensibleAnswerCount", "keyDefensible", "ambiguityClass", "borderline",
          "rationale", "rationaleQuote", "rootCause", "inputSpanQuote"}
STRUCTURAL = {"WRONG_KEY", "KEY_NOT_DEFENSIBLE", "SECOND_DEFENSIBLE_ANSWER"}
CRITICAL_TYPES = STRUCTURAL | {"EXPLANATION_CONTRADICTS_KEY", "CONTRADICTS_FULL_NOTE",
                               "PARTLY_CORRECT_DISTRACTOR", "OTHER", "AMBIGUOUS_STEM"}
CHOICE = {"MCQ", "MULTI_SELECT", "MATCHING", "ASSERTION_REASON"}
NONCHOICE = {"TRUE_FALSE", "IDENTIFICATION", "ENUMERATION", "SHORT_ANSWER",
             "FILL_IN_THE_BLANK", "FREE_TEXT"}


def template(role, directory):
    name = f"pilot-scorer-template-{role}.txt"
    data = (Path(directory) / name).read_bytes()
    if common.digest(data) != PINS[name] or data.count(b"{{PACKET_JSONL}}") != 1:
        raise common.Refused("frozen template differs")
    return data


def rule(path):
    data = Path(path).read_bytes()
    value = prior.json_line(data)
    if value != {"maxPacketLinesPerSlice": 1}:
        raise common.Refused("class-A slice rule must preserve one pair per slice")
    return common.digest(data)


def slices(packets, seal, slice_rule):
    rule_sha = rule(slice_rule)
    declaration = prior.json_line(Path(seal).read_bytes())
    files = declaration["packetFiles"]
    if sorted(p.name for p in Path(packets).iterdir()) != sorted(row["name"] for row in files):
        raise common.Refused("sealed packet set differs")
    result, seen = [], set()
    for entry in files:
        name = entry["name"]
        if not re.fullmatch(r"[A-Z0-9_]+\.jsonl", name):
            raise common.Refused("packet name refused")
        data = (Path(packets) / name).read_bytes()
        lines = data.splitlines(keepends=True)
        if common.digest(data) != entry["sha256"] or len(lines) != entry["lines"] or not lines:
            raise common.Refused("sealed packet differs")
        for index, line in enumerate(lines, 1):
            if not line.endswith(b"\n"):
                raise common.Refused("packet line missing LF")
            pair = prior.json_line(line)
            outputs = pair.get("outputs")
            if not isinstance(outputs, list) or len(outputs) != 2 or {o.get("placement") for o in outputs} != {"A", "B"}:
                raise common.Refused("packet pair invalid")
            sources = pair.get("sourceNoteTexts")
            if type(pair.get("requestedQuestionCount")) is not int or pair["requestedQuestionCount"] < 1 or not isinstance(sources, list) or not sources or any(not isinstance(source, str) for source in sources):
                raise common.Refused("packet facts invalid")
            sid = f"{name[:-6]}-{index:04d}"
            for output in outputs:
                items = output.get("items")
                if not isinstance(items, list) or len(items) < pair["requestedQuestionCount"]:
                    raise common.Refused("packet items invalid")
                for item in items:
                    if not isinstance(item, dict):
                        raise common.Refused("packet item invalid")
                    identifier = item.get("itemId")
                    if not isinstance(identifier, str) or not re.fullmatch(r"blind-[0-9]+", identifier) or identifier in seen:
                        raise common.Refused("packet item id invalid")
                    q = item.get("question")
                    if not isinstance(q, dict) or not isinstance(q.get("question"), str) or not q["question"].strip() or q.get("questionFormat") not in CHOICE | NONCHOICE:
                        raise common.Refused("packet question invalid")
                    if q["questionFormat"] in CHOICE:
                        _keyed(q)
                    seen.add(identifier)
            result.append((sid, pair))
    if len(seen) != declaration["lineCount"]:
        raise common.Refused("seal count differs")
    return result, rule_sha


def prompt_bytes(role, pair, placement, template_dir):
    output = next(o for o in pair["outputs"] if o["placement"] == placement)
    single = dict(pair)
    single["outputs"] = [output]
    packet = json.dumps(single, separators=(",", ":"), ensure_ascii=False).encode()
    return template(role, template_dir).replace(b"{{PACKET_JSONL}}", packet)


def expected_ids(pair, placement):
    return {item["itemId"]: (item["question"], pair["sourceNoteTexts"]) for output in pair["outputs"]
            if output["placement"] == placement for item in output["items"]}


def render(args):
    prompts = prior.outside(args.prompts)
    prior.separate(prompts, args.packets)
    layout = prior.json_line(Path(args.layout).read_bytes())
    mountpoint = Path(layout["volume"]["mountpoint"]).resolve()
    if prompts == mountpoint or mountpoint in prompts.parents:
        raise common.Refused("prompt directory overlaps volume")
    prompts.mkdir(mode=0o700, parents=True, exist_ok=True)
    chunks, _ = slices(args.packets, args.seal, args.slice_rule)
    for role in ("P", "S"):
        for sid, pair in chunks:
            for placement in ("A", "B"):
                common.write_once(prompts / f"{role}-{sid}-{placement}.prompt.txt",
                                  prompt_bytes(role, pair, placement, args.template_dir))
    common.counts(slices=len(chunks), prompts=4 * len(chunks))


def _keyed(question):
    choices = question.get("choices")
    if not isinstance(choices, list) or not choices:
        raise common.Refused("packet choices invalid")
    indices = question.get("correctIndices") if question.get("questionFormat") == "MULTI_SELECT" else [question.get("correctIndex")]
    if not isinstance(indices, list) or not indices or any(type(i) is not int or i < 0 or i >= len(choices) for i in indices) or len(set(indices)) != len(indices):
        raise common.Refused("packet key indices invalid")
    return set(indices)


# Java's \s is ASCII only and String.trim() removes characters up to U+0020; mirror both exactly.
_JAVA_SPACE = re.compile(r"[ \t\n\x0b\f\r]+")
_JAVA_TRIM = "".join(map(chr, range(33)))


def _normal(value):
    value = unicodedata.normalize("NFKC", value)
    value = value.translate(str.maketrans({"‘": "'", "’": "'", "“": '"', "”": '"',
                                           "–": "-", "—": "-", "−": "-"}))
    for symbol in ("$", "\\", "*", "`"):
        value = value.replace(symbol, "")
    return _JAVA_SPACE.sub(" ", value).lower().strip(_JAVA_TRIM)


def _found(quote, texts):
    if not isinstance(quote, str):
        return False
    fragments = [part.strip(_JAVA_TRIM) for part in re.split(r"\.\.\.|…", _normal(quote))]
    usable = [part for part in fragments if len(part.encode("utf-16-le", "surrogatepass")) >= 16]  # Java length
    return bool(usable) and all(any(part in _normal(text) for text in texts) for part in usable)


def _reply_rows(answer, role, expected):
    """Checks on the reply as a whole; a failure here keeps none of its rows."""
    match = re.fullmatch(r"```\n(.+)\n```\s*", answer, re.S)
    if not match:
        raise ValueError("whole-output parse failure")
    try:
        rows = [prior.json_line(line) for line in match.group(1).split("\n")]
    except (ValueError, common.Refused) as exc:
        raise ValueError("whole-output parse failure") from exc
    if len(rows) != len(expected):
        raise common.Refused("bar 1 count")
    seen = set()
    for row in rows:
        if not isinstance(row, dict) or set(row) != FIELDS or row.get("id") not in expected or row["id"] in seen:
            raise common.Refused("bar 1 id or fields")
        seen.add(row["id"])
        if type(row["schemaVersion"]) is not int or row["schemaVersion"] != 2 or row["scorerRole"] != role or row["reviewerId"] != "reviewer-" + role or row["invocationId"] != role + "-run":
            raise common.Refused("bar 1 role")
    return rows


def _check_row(row, expected):
    packet = expected[row["id"]]
    q, sources = packet if isinstance(packet, tuple) else (packet, [])
    fmt = q.get("questionFormat")
    if fmt not in CHOICE | NONCHOICE:
        raise common.Refused("bar 1 format")
    choice = fmt in CHOICE
    keyed = _keyed(q) if choice else set()
    defensible = row["defensibleChoiceIds"]
    if choice:
        if not isinstance(defensible, list) or any(type(i) is not int or i < 0 or i >= len(q["choices"]) for i in defensible) or len(set(defensible)) != len(defensible):
            raise common.Refused("bar 1 defensible ids")
        if row["defensibleAnswerCount"] != len(defensible) or row["keyDefensible"] != keyed.issubset(defensible):
            raise common.Refused("bar 1 defensible count")
    elif defensible is not None:
        raise common.Refused("bar 1 nonchoice ids")
    count = row["defensibleAnswerCount"]
    if type(count) is not int or not 0 <= count <= 2147483647 or type(row["keyDefensible"]) is not bool or type(row["critical"]) is not bool or type(row["borderline"]) is not bool:
        raise common.Refused("bar 1 structural fields")
    if not choice and count == 0 and row["keyDefensible"]:
        raise common.Refused("bar 1 zero answers cannot defend the key")
    structural = ("KEY_NOT_DEFENSIBLE" if count == 0 else "WRONG_KEY" if not row["keyDefensible"] else
                  "SECOND_DEFENSIBLE_ANSWER" if count > (len(keyed) if choice else 1) else "NONE")
    if structural != "NONE" and (not row["critical"] or row["criticalType"] != structural):
        raise common.Refused("bar 1 structural type")
    if row["criticalType"] in STRUCTURAL and row["criticalType"] != structural:
        raise common.Refused("bar 1 structural mismatch")
    material = structural in {"KEY_NOT_DEFENSIBLE", "SECOND_DEFENSIBLE_ANSWER"} or structural == "WRONG_KEY" and count >= 2
    if row["ambiguityClass"] not in {"NONE", "MINOR_WORDING", "MATERIAL"} or (row["ambiguityClass"] == "MATERIAL") != material:
        raise common.Refused("bar 1 ambiguity")
    if row["ambiguityClass"] == "MINOR_WORDING" and structural != "NONE":
        raise common.Refused("bar 1 minor wording structure")
    if row["factuallyCorrect"] not in {"YES", "NO", "UNVERIFIABLE"} or row["grounding"] not in {"GROUNDED", "UNSUPPORTED", "CONTRADICTED"}:
        raise common.Refused("bar 1 factual fields")
    if row["critical"] != (row["criticalType"] is not None) or row["criticalType"] is not None and row["criticalType"] not in CRITICAL_TYPES:
        raise common.Refused("bar 1 critical type")
    if row["grounding"] == "CONTRADICTED" and not row["critical"] or row["criticalType"] == "AMBIGUOUS_STEM" and row["ambiguityClass"] != "MINOR_WORDING":
        raise common.Refused("bar 1 critical semantics")
    for field in ("modeAlignment", "cognitiveDemand", "clarity", "faithfulness") + (("distractorPlausibility",) if choice else ()):
        if type(row[field]) is not int or not 1 <= row[field] <= 5:
            raise common.Refused("bar 1 score range")
    if choice and type(row["seriousGiveaway"]) is not bool or not choice and any(row[k] is not None for k in ("distractorPlausibility", "seriousGiveaway", "giveawayPattern")):
        raise common.Refused("bar 1 choice fields")
    patterns = {"LENGTH_OR_SPECIFICITY", "ABSOLUTE_WORDS", "GRAMMAR_AGREEMENT",
                "FORMAT_ODD_ONE_OUT", "DUPLICATE_CHOICES", "ALL_OR_NONE_OF_THE_ABOVE"}
    if choice and (row["seriousGiveaway"] != (row["giveawayPattern"] is not None)
                   or row["giveawayPattern"] is not None and row["giveawayPattern"] not in patterns):
        raise common.Refused("bar 1 giveaway")
    if row["rootCause"] not in (None, "INPUT", "GENERATOR"):
        raise common.Refused("bar 1 root cause")
    nonclean = row["critical"] or row["factuallyCorrect"] != "YES" or row["grounding"] != "GROUNDED" or row["clarity"] < 3 or row["faithfulness"] < 3 or row["seriousGiveaway"] is True or row["ambiguityClass"] != "NONE" or row["borderline"]
    if nonclean:
        evidence = [text for text in [q.get("question"), q.get("explanation"), *(q.get("choices") or []), *sources]
                    if isinstance(text, str)]
        if not isinstance(row["rationale"], str) or not row["rationale"].strip() or not _found(row["rationaleQuote"], evidence) or row["rootCause"] is None:
            raise common.Refused("bar 1 rationale")
        if row["rootCause"] == "INPUT":
            if not _found(row["inputSpanQuote"], sources):
                raise common.Refused("bar 1 source quote")
        elif row["inputSpanQuote"] is not None:
            raise common.Refused("bar 1 generator input quote")
    elif any(row[field] is not None for field in ("rationale", "rationaleQuote", "rootCause", "inputSpanQuote")):
        raise common.Refused("bar 1 clean rationale")


def _encode(rows):
    return "".join(json.dumps(row, separators=(",", ":"), ensure_ascii=False) + "\n" for row in rows).encode()


def score_rows(answer, role, expected):
    rows = _reply_rows(answer, role, expected)
    for row in rows:
        _check_row(row, expected)
    return _encode(rows)


def recovered_rows(entry, raw_dir, expected):
    """The valid rows of a reply logged BAR1_FAIL, and their ids (owner ruling 2026-12-22: one invalid row is
    that item's own problem). Nothing is kept unless the call itself checks out again, because BAR1_FAIL also
    records a wrong model, tool use or an unreadable envelope."""
    if entry["outcome"] != "BAR1_FAIL" or not entry["rawOutputSha256"]:
        return b"", set()
    raw = (Path(raw_dir) / entry["rawOutputSha256"]).read_bytes()
    if common.digest(raw) != entry["rawOutputSha256"]:
        raise common.Refused("raw output differs")
    role = entry["role"]
    try:
        answer, session, reported, inputs, outputs = prior.parse_envelope(role, raw.decode())
        if (session, reported, inputs, outputs) != (entry["declaredSessionId"], entry["requestedModel"],
                                                    entry["inputTokens"], entry["outputTokens"]):
            return b"", set()
        if role == "P":
            common.require_tool_free(session)
        rows = _reply_rows(answer, role, expected)
    except Exception:
        return b"", set()
    kept = []
    for row in rows:
        try:
            _check_row(row, expected)
        except Exception:  # any wrong shape drops this row only
            continue
        kept.append(row)
    return (_encode(kept) if kept else b""), {row["id"] for row in kept}


def _log(path, record):
    if set(record) != {"role", "sliceId", "attempt", "outcome", "startedAt", "requestedModel",
                       "reportedModel", "declaredSessionId", "inputTokens", "outputTokens",
                       "promptSha256", "rawOutputSha256", "sliceRuleSha256", "registrySha256"}:
        raise common.Refused("invocation shape refused")
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_APPEND, 0o600)
    with os.fdopen(fd, "a", encoding="utf-8") as stream:
        stream.write(json.dumps(record, separators=(",", ":")) + "\n")
        stream.flush()
        os.fsync(stream.fileno())


def history(path):
    return [prior.json_line(line) for line in path.read_text().split("\n") if line] if path.exists() else []


def _registry(args):
    if not args.registry or not args.registry_sha256 or not common.HEX.fullmatch(args.registry_sha256) or common.digest(Path(args.registry).read_bytes()) != args.registry_sha256:
        raise common.Refused("registry pin required")
    prior.outside(args.registry)
    if Path(args.registry).with_name(Path(args.registry).name + ".sha256").read_text().strip() != args.registry_sha256:
        raise common.Refused("registry sidecar differs")


def _gate_inputs(args):
    layout = prior.json_line(Path(args.layout).read_bytes())
    if not args.all_seals or len({Path(p).resolve() for p in args.all_seals}) != len(layout["packets"]) or Path(args.seal).resolve() not in {Path(p).resolve() for p in args.all_seals}:
        raise common.Refused("all export seals required")
    if not args.rubric or not args.rubric_sha256 or not common.HEX.fullmatch(args.rubric_sha256) or common.digest(Path(args.rubric).read_bytes()) != args.rubric_sha256:
        raise common.Refused("rubric digest required")
    if not all((args.allowed, args.denied, args.denied_write)):
        raise common.Refused("canary paths required")
    if Path(args.allowed).resolve().parent != Path(args.packets).resolve():
        raise common.Refused("positive canary packet required")
    if Path(args.allowed).name not in {row["name"] for row in prior.json_line(Path(args.seal).read_bytes())["packetFiles"]}:
        raise common.Refused("positive canary packet is not sealed")
    return layout


def _canary_for_requested_model(args, workspace, profile, runner):
    previous = common.MODELS["P"]
    common.MODELS["P"] = args.p_model
    try:
        common.canary(workspace, profile, args.allowed, args.denied, args.denied_write, runner)
    finally:
        common.MODELS["P"] = previous


def _results(chunks, failed, entries, raw_dir):
    """Rows recovered from failed units, and the declared missing ids: every item has a row or a declaration."""
    kept, missing = {}, {"P": [], "S": []}
    last = {(e["role"], e["sliceId"]): e for e in entries}
    for sid, pair in chunks:
        for side in ("A", "B"):
            for role in ("P", "S"):
                key = (role, sid + "-" + side)
                if key not in failed:
                    continue
                expected = expected_ids(pair, side)
                data, ids = recovered_rows(last[key], raw_dir, expected)
                if data:
                    kept[key] = data
                missing[role] += [item for item in expected if item not in ids]
    return kept, missing


def score(args, runner=subprocess.run):
    output = prior.outside(args.output)
    if not output.is_dir():
        raise common.Refused("outside scoring directories required")
    with common.run_lock(output):
        _score(args, runner)


def _score(args, runner):
    output, raw_dir, prompts, temp_root = map(prior.outside, (args.output, args.raw_dir, args.prompts, args.temp_root))
    if not all(p.is_dir() for p in (output, raw_dir, prompts, temp_root)) or str(temp_root).startswith("/private/tmp/claude-501"):
        raise common.Refused("outside scoring directories required")
    prior.separate(output, raw_dir, prompts, args.packets, temp_root, args.registry, args.rubric)
    layout = _gate_inputs(args)
    mountpoint = Path(layout["volume"]["mountpoint"]).resolve()
    if any(path == mountpoint or mountpoint in path.parents for path in (output, raw_dir, prompts, temp_root)):
        raise common.Refused("scoring artifact overlaps volume")
    _registry(args)
    if Path(args.registry).stat().st_mtime_ns >= __import__("time").time_ns():
        raise common.Refused("registry chronology refused")
    if type(args.max_s_calls) is not int or args.max_s_calls < 1:
        raise common.Refused("S call cap required")
    chunks, rule_sha = slices(args.packets, args.seal, args.slice_rule)
    log = output / "invocations.jsonl"
    entries = history(log)
    for record in common.unfinished(output, entries):  # started by an earlier run, never logged
        _log(log, record)
        entries.append(record)
    tasks = [(role, sid, placement, pair) for role in ("P", "S") for sid, pair in chunks for placement in ("A", "B")]
    done = {(e["role"], e["sliceId"]) for e in entries if e["outcome"] == "PASS"}
    failed = {(e["role"], e["sliceId"]) for e in entries if common.final_failure(e)}
    if any(e.get("sliceRuleSha256") != rule_sha or e.get("registrySha256") != args.registry_sha256 for e in entries):
        raise common.Refused("resume provenance differs")
    if (any(e["role"] == "S" for e in entries) or (output / "S.jsonl").exists()) and any(("P", sid + "-" + p) not in done | failed for sid, _ in chunks for p in ("A", "B")):
        raise common.Refused("S output preceded P")
    for e in entries:
        if e["outcome"] == "PASS":
            fragment = output / f"{e['role']}-{e['sliceId']}.jsonl"
            if not fragment.is_file():
                raise common.Refused("completed score fragment missing")
    canary_done = False  # one canary per batch (one `score` run), owner ruling 2026-12-22
    s_calls = 0
    invalid = in_a_row = 0
    for role, sid, placement, pair in tasks:
        unit = sid + "-" + placement
        if (role, unit) in done | failed:  # failed calls are never re-asked
            continue
        if role == "S" and any(("P", other + "-" + side) not in done | failed for other, _ in chunks for side in ("A", "B")):
            raise common.Refused("P must finish first")
        if role == "S" and s_calls >= args.max_s_calls:
            common.counts(sCalls=s_calls, completed=len(done))
            return
        prompt = prompt_bytes(role, pair, placement, args.template_dir)
        if (prompts / f"{role}-{unit}.prompt.txt").read_bytes() != prompt:
            raise common.Refused("rendered prompt differs")
        previous = [e for e in entries if e["role"] == role and e["sliceId"] == unit]
        if previous and (len(previous) != 1 or previous[0]["outcome"] != "PARSE_FAIL"):
            raise common.Refused("failed scorer attempt is final")
        for attempt in range(2 if previous else 1, 3):
            with tempfile.TemporaryDirectory(prefix="real-run-a-", dir=temp_root) as scratch_name:
                scratch = Path(scratch_name)
                workspace = scratch / "workspace"
                workspace.mkdir(mode=0o700)
                batch = common.batch_layout(args.layout, workspace, scratch / "layout.json")
                profile = None
                if role == "P":
                    profile = common.profile(batch, args.packets, workspace,
                                             [str(output), str(raw_dir), str(prompts), str(args.registry)], scratch / "P.sb", runner)
                common.run_inspector(batch, args.all_seals,
                                     [common.digest(prompt), args.rubric_sha256], runner)
                if role == "P" and not canary_done:
                    _canary_for_requested_model(args, workspace, profile, runner)
                    canary_done = True
                started = common.utc_now()
                model = args.p_model if role == "P" else args.s_model
                common.mark_started(output, dict(role=role, sliceId=unit, attempt=attempt, outcome="CALL_FAIL",
                                                 startedAt=started, requestedModel=model, reportedModel=None,
                                                 declaredSessionId=None, inputTokens=None, outputTokens=None,
                                                 promptSha256=common.digest(prompt), rawOutputSha256=None,
                                                 sliceRuleSha256=rule_sha, registrySha256=args.registry_sha256))
                try:
                    if role == "S" and any(os.environ.get(key) for key in ("ANTHROPIC_API_KEY", "CLAUDE_API_KEY")):
                        raise common.Refused("work-account scorer environment refused")
                    raw = common.launch(role, prompt.decode(), workspace, model, runner, profile)
                except common.Refused:
                    record = dict(role=role, sliceId=unit, attempt=attempt, outcome="CALL_FAIL",
                                  startedAt=started, requestedModel=model, reportedModel=None,
                                  declaredSessionId=None, inputTokens=None, outputTokens=None,
                                  promptSha256=common.digest(prompt), rawOutputSha256=None,
                                  sliceRuleSha256=rule_sha, registrySha256=args.registry_sha256)
                    _log(log, record)
                    raise
                if role == "S":
                    s_calls += 1
                raw_sha = common.raw_store(raw_dir, raw.encode())
                session = reported = inputs = outputs = None
                in_rows = False  # True once the call itself checked out
                try:
                    answer, session, reported, inputs, outputs = prior.parse_envelope(role, raw)
                    if reported != model:
                        raise common.Refused("reported model differs")
                    if role == "P":
                        common.require_tool_free(session)
                    in_rows = True
                    rows = score_rows(answer, role, expected_ids(pair, placement))
                except ValueError:
                    status = "PARSE_FAIL"
                except Exception:  # a reply of any wrong shape must still be logged, or it is asked again
                    status = "BAR1_FAIL"
                else:
                    status = "PASS"
                record = dict(role=role, sliceId=unit, attempt=attempt, outcome=status,
                              startedAt=started, requestedModel=model, reportedModel=reported,
                              declaredSessionId=session, inputTokens=inputs, outputTokens=outputs,
                              promptSha256=common.digest(prompt), rawOutputSha256=raw_sha,
                              sliceRuleSha256=rule_sha, registrySha256=args.registry_sha256)
                _log(log, record)
                entries.append(record)
                if status == "PASS":
                    common.write_once(output / f"{role}-{unit}.jsonl", rows)
                    done.add((role, unit))
                    in_a_row = 0
                    break
                if status == "BAR1_FAIL" or attempt == 2:
                    invalid, in_a_row = invalid + 1, in_a_row + 1
                    if not in_rows or in_a_row >= common.MAX_INVALID_IN_A_ROW:
                        common.counts(invalid=invalid, invalidInARow=in_a_row, completed=len(done))
                        raise common.Refused("scorer bar 1 failed")
                    failed.add((role, unit))
                    break
                if role == "S" and s_calls >= args.max_s_calls:
                    common.counts(sCalls=s_calls, parseFailures=1)
                    return
    kept, missing = _results(chunks, failed, entries, raw_dir)
    for (role, unit), data in kept.items():
        target = output / f"{role}-{unit}.jsonl"
        if not target.exists():
            common.write_once(target, data)
        elif target.read_bytes() != data:
            raise common.Refused("recovered score fragment differs")
    for role in ("P", "S"):
        target = output / f"{role}.jsonl"
        if not target.exists():
            common.write_once(target, b"".join((output / f"{role}-{sid}-{side}.jsonl").read_bytes()
                                               for sid, _ in chunks for side in ("A", "B")
                                               if (role, sid + "-" + side) in done or (role, sid + "-" + side) in kept))
    common.write_missing(output, missing)
    common.counts(slices=len(chunks), completed=len(done), sCalls=s_calls, invalid=invalid,
                  recoveredRows=sum(data.count(b"\n") for data in kept.values()),
                  missingP=len(missing["P"]), missingS=len(missing["S"]))


def check(args, runner=subprocess.run):
    chunks, rule_sha = slices(args.packets, args.seal, args.slice_rule)
    _registry(args)
    entries = history(Path(args.output) / "invocations.jsonl")
    required = {(role, sid + "-" + side) for role in ("P", "S") for sid, _ in chunks for side in ("A", "B")}
    passed, failed, sessions = set(), set(), set()
    by_sid = {sid: pair for sid, pair in chunks}
    if not entries:
        raise common.Refused("invocation log missing")
    common.require_started_matches_log(args.output, entries)
    for e in entries:
        key = (e["role"], e["sliceId"])
        if key not in required or e["sliceRuleSha256"] != rule_sha or e["registrySha256"] != args.registry_sha256:
            raise common.Refused("invocation provenance differs")
        if key in passed or key in failed:
            raise common.Refused("a finished call was asked again")
        if common.final_failure(e):
            failed.add(key)
        sid, side = e["sliceId"].rsplit("-", 1)
        pair = by_sid[sid]
        prompt = prompt_bytes(e["role"], pair, side, args.template_dir)
        model = args.p_model if e["role"] == "P" else args.s_model
        if e["promptSha256"] != common.digest(prompt) or e["requestedModel"] != model or (Path(args.prompts) / f"{e['role']}-{e['sliceId']}.prompt.txt").read_bytes() != prompt:
            raise common.Refused("prompt or model provenance differs")
        if e["rawOutputSha256"]:
            raw = (Path(args.raw_dir) / e["rawOutputSha256"]).read_bytes()
            if common.digest(raw) != e["rawOutputSha256"]:
                raise common.Refused("raw output differs")
        if e["declaredSessionId"]:
            if e["declaredSessionId"] in sessions:
                raise common.Refused("session id reused")
            sessions.add(e["declaredSessionId"])
        elif e["outcome"] == "PASS":
            raise common.Refused("session id missing")
        if e["outcome"] == "PASS":
            if key in passed:
                raise common.Refused("duplicate successful scoring call")
            answer, session, reported, inputs, outputs = prior.parse_envelope(e["role"], raw.decode())
            if (session, reported, inputs, outputs) != (e["declaredSessionId"], model, e["inputTokens"], e["outputTokens"]):
                raise common.Refused("reported scorer metadata differs")
            if e["role"] == "P":
                common.require_tool_free(session)
            fragment = score_rows(answer, e["role"], expected_ids(pair, side))
            if (Path(args.output) / f"{e['role']}-{e['sliceId']}.jsonl").read_bytes() != fragment:
                raise common.Refused("score fragment differs")
            passed.add(key)
    if passed | failed != required:
        raise common.Refused("score coverage incomplete")
    kept, missing = _results(chunks, failed, entries, args.raw_dir)
    for (role, unit), data in kept.items():
        if (Path(args.output) / f"{role}-{unit}.jsonl").read_bytes() != data:
            raise common.Refused("recovered score fragment differs")
    declared = Path(args.output) / "missing.json"
    if declared.read_bytes() != common.missing_bytes(missing):
        raise common.Refused("declared missing list differs")
    for role in ("P", "S"):
        joined = b"".join((Path(args.output) / f"{role}-{sid}-{side}.jsonl").read_bytes()
                          for sid, _ in chunks for side in ("A", "B")
                          if (role, sid + "-" + side) in passed or (role, sid + "-" + side) in kept)
        if (Path(args.output) / f"{role}.jsonl").read_bytes() != joined:
            raise common.Refused("score file differs")
    command = [str(ROOT / "backend/mvnw"), "test", "-Dnativequery.pg.skip=true",
               "-Dtest=RealRunClassAScoreCheckOperatorTest",
               "-Dllm.benchmark.realrun.classa.packets=" + str(args.packets),
               "-Dllm.benchmark.realrun.classa.mapping=" + str(args.mapping),
               "-Dllm.benchmark.realrun.classa.p=" + str(Path(args.output) / "P.jsonl"),
               "-Dllm.benchmark.realrun.classa.s=" + str(Path(args.output) / "S.jsonl"),
               "-Dllm.benchmark.realrun.classa.missing=" + str(declared)]
    if args.human:
        command.append("-Dllm.benchmark.realrun.classa.h=" + str(args.human))
    result = runner(command, cwd=str(ROOT / "backend"), capture_output=True, text=True, timeout=1800)
    if result.returncode:
        raise common.Refused("Java score check failed")
    common.counts(prompts=len(required), sessions=len(sessions),
                  missingP=len(missing["P"]), missingS=len(missing["S"]))
    common.outcome(True)


def canary(args, runner=subprocess.run):
    _gate_inputs(args)
    temp_root = prior.outside(args.temp_root)
    if not temp_root.is_dir() or str(temp_root).startswith("/private/tmp/claude-501"):
        raise common.Refused("canary temporary root refused")
    with tempfile.TemporaryDirectory(prefix="real-run-a-canary-", dir=args.temp_root) as scratch_name:
        scratch = Path(scratch_name)
        workspace = scratch / "workspace"
        workspace.mkdir(mode=0o700)
        batch = common.batch_layout(args.layout, workspace, scratch / "layout.json")
        profile = common.profile(batch, args.packets, workspace,
                                 [str(prior.outside(args.output)), str(prior.outside(args.raw_dir))],
                                 scratch / "P.sb", runner)
        common.run_inspector(batch, args.all_seals, [args.rubric_sha256], runner)
        _canary_for_requested_model(args, workspace, profile, runner)
    common.outcome(True)


def main(argv=None):
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=("render", "canary", "score", "check"))
    for name in ("packets", "seal", "slice-rule", "prompts", "output", "raw-dir", "layout",
                 "rubric-sha256", "temp-root", "registry", "registry-sha256", "mapping", "human",
                 "allowed", "denied", "denied-write", "template-dir", "rubric"):
        parser.add_argument("--" + name)
    parser.add_argument("--all-seal", dest="all_seals", action="append", default=[])
    parser.add_argument("--p-model", default=common.MODELS["P"])
    parser.add_argument("--s-model", default=common.MODELS["S"])
    parser.add_argument("--max-s-calls", type=int)
    args = parser.parse_args(argv)
    try:
        if args.mode == "render": render(args)
        elif args.mode == "score": score(args)
        elif args.mode == "check": check(args)
        else: canary(args)
    except (common.Refused, OSError, ValueError, KeyError, TypeError, AttributeError):
        common.outcome(False)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
