"""Copied-source mutation run. Never edits the worktree source under test."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
SOURCE = (HERE / "classa_score_driver.py").read_text()
MUTANTS = [
    ("template pin bypass", 'common.digest(data) != PINS[name]', 'False'),
    ("slice rule accepts multi-pair prompt", 'value != {"maxPacketLinesPerSlice": 1}', 'False'),
    ("pair output cardinality wrong", 'len(outputs) != 2', 'len(outputs) != 1'),
    ("scorer row count unchecked", 'if len(rows) != len(expected):', 'if False:'),
    ("stray score id accepted", 'row.get("id") not in expected', 'False'),
    ("role mismatch accepted", 'row["scorerRole"] != role', 'False'),
    ("score range unchecked", 'not 1 <= row[field] <= 5', 'False'),
    ("unmatched rationale quote accepted", 'not _found(row["rationaleQuote"], evidence)', 'False'),
    ("ENG-57 parser exception escapes bar-one log", 'prior.common = common', 'prior.common = prior.common'),
    ("wrong-shaped reply escapes the log", "except Exception:  # a reply of any wrong shape", "except common.Refused:  # a reply of any wrong shape"),
    ("custody gate skipped", 'common.run_inspector(batch, args.all_seals,\n                                     [common.digest(prompt), args.rubric_sha256], runner)', 'None'),
    ("positive and negative canaries skipped", '_canary_for_requested_model(args, workspace, profile, runner)\n                    canary_done', 'None\n                    canary_done'),
    ("S starts before P", 'for role in ("P", "S") for sid, pair in chunks for placement', 'for role in ("S", "P") for sid, pair in chunks for placement'),
    ("S cap ignored", 's_calls >= args.max_s_calls', 'False'),
    ("parse retry unbounded", 'range(2 if previous else 1, 3)', 'range(2 if previous else 1, 4)'),
    ("prompt digest unchecked", 'e["promptSha256"] != common.digest(prompt)', 'False'),
    ("whole reply discarded again", 'if data:\n                    kept[key] = data', 'if False:\n                    kept[key] = data'),
    ("bad row kept", "            continue\n        kept.append(row)", "            pass\n        kept.append(row)"),
    ("recovery for a non-bar-one outcome", 'entry["outcome"] != "BAR1_FAIL" or ', ''),
    ("recovery ignores raw digest", 'if common.digest(raw) != entry["rawOutputSha256"]:\n        raise', 'if False:\n        raise'),
    ("recovery ignores call metadata", 'entry["inputTokens"], entry["outputTokens"]):\n            return', 'entry["inputTokens"], entry["outputTokens"]) and False:\n            return'),
    ("recovery ignores tool use", '            common.require_tool_free(session)\n        rows = _reply_rows', '            pass\n        rows = _reply_rows'),
    ("recovered ids still declared missing", 'if item not in ids]', 'if True]'),
    ("check ignores recovered fragment", 'f"{role}-{unit}.jsonl").read_bytes() != data:', 'f"{role}-{unit}.jsonl").read_bytes() != data and False:'),
    ("role file omits recovered rows", 'in done or (role, sid + "-" + side) in kept))', 'in done))'),
    ("session id reused", 'e["declaredSessionId"] in sessions', 'False'),
    ("registry digest unchecked", 'common.digest(Path(args.registry).read_bytes()) != args.registry_sha256', 'False'),
]


def main():
    survivors = []
    for name, old, new in MUTANTS:
        if old not in SOURCE:
            raise RuntimeError("mutation anchor missing: " + name)
        with tempfile.TemporaryDirectory(prefix="eng58-mutant-") as directory:
            directory = Path(directory)
            mutated = directory / "classa_score_driver.py"
            body = SOURCE.replace(old, new, 1)
            if name == "parse retry unbounded":
                body = body.replace('status == "BAR1_FAIL" or attempt == 2',
                                    'status == "BAR1_FAIL" or attempt == 3', 1)
            if name == "registry digest unchecked":
                body = body.replace('if Path(args.registry).with_name(Path(args.registry).name + ".sha256").read_text().strip() != args.registry_sha256:',
                                    'if False:', 1)
            mutated.write_text(body)
            for dependency in ("classb_score_driver.py", "real_run_common.py"):
                shutil.copyfile(HERE / dependency, directory / dependency)
            env = os.environ.copy()
            env["ENG58_DRIVER_FILE"] = str(mutated)
            result = subprocess.run([sys.executable, "-I", str(HERE / "test_classa_score_driver.py"), "-v"],
                                    env=env, capture_output=True, text=True, timeout=120)
            failures = re.findall(r'^test_\w+.*\.\.\. (?:FAIL|ERROR)$', result.stderr, re.M)
            if result.returncode and failures:
                test = failures[0].split(" ", 1)[0]
                print(name + " -> " + test + " KILLED")
            else:
                survivors.append(name)
                print(name + " -> SURVIVED")
    print("mutants=" + str(len(MUTANTS)) + " survivors=" + str(len(survivors)))
    return bool(survivors)


if __name__ == "__main__":
    raise SystemExit(main())
