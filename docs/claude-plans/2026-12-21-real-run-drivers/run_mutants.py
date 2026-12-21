#!/usr/bin/env python3
"""Copied-source ENG-57 Python mutants; never edits working-tree sources."""
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
COMMON = "real_run_common.py"
DRIVER = "classb_score_driver.py"
CASES = [
    ("gate_skipped", COMMON, [('raise Refused("custody gate failed")', 'pass')],
     "test_real_run_common.py", "CommonTest.test_gate_skipped_or_failure_ignored_is_killed"),
    ("gate_failure_ignored", COMMON, [('or "FAIL" in result.stdout:', 'or False:')],
     "test_real_run_common.py", "CommonTest.test_gate_skipped_or_failure_ignored_is_killed"),
    ("s_before_p", DRIVER, [('for role in ("P", "S"):\n        if role == "S"',
                               'for role in ("S", "P"):\n        if role == "S"')],
     "test_classb_score_driver.py", "DriverTest.test_score_gate_p_then_s_and_merge_check"),
    ("retry_unbounded", DRIVER, [('for attempt in range(2 if previous else 1, 3):',
                                   'for attempt in range(2 if previous else 1, 4):'),
                                  ('if status == "BAR1_FAIL" or attempt == 2:',
                                   'if status == "BAR1_FAIL" or attempt == 3:')],
     "test_classb_score_driver.py", "DriverTest.test_retry_once_after_parse_failure"),
    ("stray_accepted", DRIVER, [('row.get("itemId") not in expected', 'False'),
                                  ('expected[row["itemId"]]', 'row["workflow"]')],
     "test_classb_score_driver.py", "DriverTest.test_score_rows_reject_stray_count_and_duplicate"),
    ("p_model_from_event_only", DRIVER, [(' or rollout_model(session)', '')],
     "test_classb_score_driver.py", "DriverTest.test_p_model_comes_from_codex_rollout_not_the_event_and_a_mismatch_fails"),
    ("reported_model_unchecked", DRIVER, [('if reported != model:', 'if False:')],
     "test_classb_score_driver.py", "DriverTest.test_p_model_comes_from_codex_rollout_not_the_event_and_a_mismatch_fails"),
    ("count_unchecked", DRIVER, [('if len(rows) != len(expected):', 'if False:')],
     "test_classb_score_driver.py", "DriverTest.test_score_rows_reject_stray_count_and_duplicate"),
    ("session_reuse", DRIVER, [('if row["declaredSessionId"] in sessions:', 'if False:')],
     "test_classb_score_driver.py", "DriverTest.test_check_rebuilds_prompt_and_rejects_reused_session"),
    ("prompt_rebuild_skipped", DRIVER, [('row["promptSha256"] != expected_prompts.get(key)', 'False')],
     "test_classb_score_driver.py", "DriverTest.test_check_rebuilds_prompt_and_rejects_reused_session"),
    ("raw_overwrite", COMMON, [('if path.exists():\n        if path.is_symlink()',
                                'if path.exists():\n        path.write_bytes(data)\n        return name\n    if path.exists():\n        if path.is_symlink()')],
     "test_real_run_common.py", "CommonTest.test_raw_store_is_content_addressed_and_never_overwrites"),
    ("printer_free_text", COMMON, [('or type(value) is not int or value < 0:',
                                    'or (type(value) is int and value < 0):')],
     "test_real_run_common.py", "CommonTest.test_printer_rejects_packet_text"),
    ("s_call_cap", DRIVER, [('if role == "S" and s_calls >= args.max_s_calls:', 'if False:')],
     "test_classb_score_driver.py", "DriverTest.test_max_s_calls_and_token_stop"),
    ("profile_bypass", COMMON, [('return ["sandbox-exec", "-f", str(profile_path), "codex", "exec", "--json", "-m", model,',
                                  'return ["codex", "exec", "--json", "-m", model,')],
     "test_real_run_common.py", "CommonTest.test_p_profile_is_mandatory_and_s_has_no_tools"),
    ("positive_canary_skipped", COMMON, [('for prompt, marker in zip(prompts, expected):',
                                           'for prompt, marker in list(zip(prompts, expected))[1:]:')],
     "test_real_run_common.py", "CommonTest.test_canary_requires_positive_negative_and_write_denial"),
    ("merge_duplicate", DRIVER, [('if key in seen or set(row) != FIELDS:', 'if False or set(row) != FIELDS:')],
     "test_classb_score_driver.py", "DriverTest.test_score_gate_p_then_s_and_merge_check"),
    ("token_stop", DRIVER, [('if args.max_tokens and sum(', 'if False and args.max_tokens and sum(')],
     "test_classb_score_driver.py", "DriverTest.test_max_s_calls_and_token_stop"),
]


def main():
    killed = 0
    for name, filename, replacements, testfile, method in CASES:
        with tempfile.TemporaryDirectory(prefix="eng57-mutant-") as directory:
            target = Path(directory)
            for source in (COMMON, DRIVER):
                shutil.copyfile(HERE / source, target / source)
            file = target / filename
            body = file.read_text()
            for before, after in replacements:
                if body.count(before) < 1:
                    raise RuntimeError("mutant anchor differs: " + name)
                body = body.replace(before, after, 1)
            file.write_text(body)
            env = os.environ.copy()
            env["ENG57_COMMON_FILE"] = str(target / COMMON)
            env["ENG57_DRIVER_FILE"] = str(target / DRIVER)
            result = subprocess.run([sys.executable, "-I", str(HERE / testfile), method],
                                    env=env, capture_output=True, text=True, timeout=60)
            if result.returncode:
                killed += 1
            print(name + " " + ("KILLED" if result.returncode else "SURVIVED"))
    print(f"{killed}/{len(CASES)} killed")
    return 0 if killed == len(CASES) else 1


if __name__ == "__main__":
    raise SystemExit(main())
