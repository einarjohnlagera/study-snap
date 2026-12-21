# ENG-57 delivery report — 2026-12-21

Status: tooling built on `feat/v0182-eng-57-classb-scoring-driver`; synthetic verification only. No real layout, private folder, freeze, packet, score, key or model was read or called. No commit, stage, push, network call or model switch.

## Files

| File | Lines | Purpose |
|---|---:|---|
| `real_run_common.py` | 192 | Per-batch custody gate, profile, canary, launchers, write-once raw store, invocation log, counts-only output |
| `classb_score_driver.py` | 475 | Render, canary, score, check, merge and sealed slice validation |
| `test_real_run_common.py` | 128 | Synthetic common-control tests |
| `test_classb_score_driver.py` | 244 | Synthetic dump-B driver tests |
| `run_mutants.py` | 83 | Copied-source Python mutation runner |
| `RealRunClassBScoreCheckOperatorTest.java` | 92 | Key-free Java score-file check and synthetic fixture test |
| `ENG-57-REPORT.md` | 64 | This delivery record |
| `RELEASES.md` | 1 new bullet | Tooling record |

Line counts are checked with `wc -l` at handoff; the driver and test counts above include the final path-separation and canary-mode changes.

## Verification

- Python: 18 tests, zero failures (`python3 -I`; 7 common, 11 driver). All scorer and custody commands were stubbed; the test runner did not launch `codex`, `claude`, `sandbox-exec`, `hdiutil`, `security` or `mdutil`.
- Java targeted: 14 tests, zero failures, zero skips (2 new operator tests plus 12 `ArmKeyReaderGuardTest` tests).
- Benchmark package: 3,114 tests, zero failures or errors, 16 skips; `StatementPairStage2BenchmarkTest` excluded; `-Dnativequery.pg.skip=true`. No folder-enumerating test failed. Native SQL was **not verified**.
- Synthetic dump-B: three sealed packet lines became three two-output slices, six rendered prompts and, with stubbed scoring, six P rows and six S rows. `check` rebuilt all six prompt digests, checked six distinct session IDs and called the stubbed Java check. The actual Java operator was tested with synthetic score files; the Python test did not launch Maven.

## Copied-source mutants

| Mutant | Killing test | Result |
|---|---|---|
| Gate skipped | `CommonTest.test_gate_skipped_or_failure_ignored_is_killed` | Killed |
| Gate failure ignored | `CommonTest.test_gate_skipped_or_failure_ignored_is_killed` | Killed |
| S before P | `DriverTest.test_score_gate_p_then_s_and_merge_check` | Killed |
| Retry unbounded | `DriverTest.test_retry_once_after_parse_failure` | Killed |
| Stray score row accepted | `DriverTest.test_score_rows_reject_stray_count_and_duplicate` | Killed |
| Row count unchecked | `DriverTest.test_score_rows_reject_stray_count_and_duplicate` | Killed |
| Session ID reuse accepted | `DriverTest.test_check_rebuilds_prompt_and_rejects_reused_session` | Killed |
| Prompt rebuild comparison skipped | `DriverTest.test_check_rebuilds_prompt_and_rejects_reused_session` | Killed |
| Raw output overwritten | `CommonTest.test_raw_store_is_content_addressed_and_never_overwrites` | Killed |
| Printer accepts free text | `CommonTest.test_printer_rejects_packet_text` | Killed |
| `--max-s-calls` ignored | `DriverTest.test_max_s_calls_and_token_stop` | Killed |
| P profile bypassed | `CommonTest.test_p_profile_is_mandatory_and_s_has_no_tools` | Killed |
| Positive canary skipped | `CommonTest.test_canary_requires_positive_negative_and_write_denial` | Killed |
| Merge duplicate accepted | `DriverTest.test_score_gate_p_then_s_and_merge_check` | Killed |
| Token stop removed | `DriverTest.test_max_s_calls_and_token_stop` | Killed |

Survivors: none of 15 executed Python mutants. The Java unknown-ID mutant was not compiled as a copied-source mutant; `RealRunClassBScoreCheckOperatorTest.syntheticFilesRejectUnknownIdAndMissingCoverage` executes the unknown-ID and missing-coverage rejection paths. Java mutation testing remains unverified.

The first copied-source mutation run used the copied driver's temporary path as its repository root, causing false kills. The test harness now pins the production resource root while loading a copied source file. That rerun exposed a surviving retry mutant whose loop bound alone was insufficient to bypass the separate attempt guard; the mutant now changes both conditions and is killed by the persistent parse-failure test. A later provenance check made the session and prompt mutants survive because the fixture violated a second, independent check first; each fixture now isolates the intended property and kills its named mutant.

## Brief versus code and design

- `FreezeInstruments.FROZEN_PINS` has **five** digests, not six: two class-A templates, two class-B templates and one class-B human instruction. The Python constant copies all five and a test compares them with Java source text. `render` checks the two class-B template bytes against their pins.
- The older scoring-driver design suggests packet and rubric files in each workspace and says a Java real-run operator may be unnecessary. The authorized brief instead requires a **fresh empty workspace**, prompt over stdin and a Java score-file check. This implementation follows the brief and Amendment 1 item 7.
- `ClassBScoreFiles.validate` checks row schema and membership but does not require full scorer coverage. The Python slice validator and Java operator add exact P/S coverage checks. `FrbRunManifest.ClassBFiles` contains `scores` and `scorers`, no separate manifest path; the Java operator derives the manifest from the sealed packets through `ClassBReviewSupport.packets`.
- No earlier real-run slicing rule was found. The driver requires a hashed `slice-rule.json` with `maxPacketLinesPerSlice` and never splits a pair.

## Remaining real-machine checks and limits

- The owner/release session must use the real-machine, owner-attended custody inspection and the positive, key-read-denial and write-denial canaries against real paths. These were not run here.
- Verify the actual `codex exec --json` and `claude -p --output-format json` envelopes report model ID, session ID and token usage as the parser requires. The driver fails closed when metadata is absent or the reported model differs. Verify the work account and meter limits before each S batch; the driver cannot inspect the account meter.
- The release session must write and hash the slice rule before scoring; supply every export seal and the frozen rubric digest; render prompts outside the repository; use fresh outside directories for outputs and raw content; merge the owner's HUMAN files; run `check` before key opening. The driver does not mount or open the volume or inspect a key.
- The driver stops a failed scorer call without retry, retries a whole-output parse failure once, and records a structural score-row failure as bar 1. A real command and full real-file end-to-end rehearsal remain unverified.
- One Maven command temporarily redirected its synthetic test log to `/private/tmp/eng57-package-test.log` rather than a `tempfile` directory. That log was removed immediately after the package run; no evaluation content was involved. This was outside the brief's write-location rule and did not recur.
