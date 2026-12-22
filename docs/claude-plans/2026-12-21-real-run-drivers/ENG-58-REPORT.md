# ENG-58 delivery report — 2026-12-21

Status: implementation on `feat/v0182-eng-58-classa-driver-draw`, synthetic verification only. No real layout, private folder, freeze, packet, score, key or model was read or called. No commit, stage, push, checkout, network call or model switch. The release session owns the `RELEASES.md` bullet.

## Files and line counts

| New file | Lines | Role |
|---|---:|---|
| `classa_score_driver.py` | 505 | Pair-preserving render, canary, score and pre-key check |
| `test_classa_score_driver.py` | 284 | Synthetic dump-A and stubbed launcher tests |
| `run_classa_mutants.py` | 67 | Copied-source mutation runner |
| `RealRunClassAFixtures.java` | 92 | Synthetic registry, plan and V2 scorer rows |
| `RealRunClassADrawOperatorTest.java` | 252 | Opt-in key-free draw and synthetic replay tests |
| `RealRunClassAScoreCheckOperatorTest.java` | 56 | Opt-in `loadBlind` V2 file check |
| `ENG-58-REPORT.md` | 65 | This record |

## Verification

- Python: 13 tests, zero failures, run with `python3 -I`. The runner stubbed `sandbox-exec`, `codex`, `claude`, the custody inspector, profile generator and Maven. No test starts `hdiutil`, `security` or `mdutil` or touches a volume.
- Java focused: 24 tests, zero failures or skips: 12 new tests and 12 `ArmKeyReaderGuardTest` tests. The guard found zero new reader matches. The draw source check found no direct key-reader reference.
- Benchmark package: 3,134 tests, zero failures or errors, 16 skips. `StatementPairStage2BenchmarkTest` was excluded. No folder-enumerating test failed. All Maven commands used `-Dnativequery.pg.skip=true`, so native SQL was **not verified**. The package completed before the final Java temp-file placement and verdict-time check; the focused 24-test run passed afterward.
- Synthetic dump-A: one sealed pair became one slice and four rendered prompts (P and S, one per placement). Stub scoring wrote two P rows and two S rows. `check` rebuilt all four prompt hashes, checked four distinct declared sessions and invoked the stubbed Java checker. The actual Java checker loaded synthetic P/S files against the packet index and mapping. The draw selected the one available synthetic pair, marked exhaustion for the frozen count of three and passed `ClassAEvidenceAssembler.verifyDraws` replay. Its two runs produced identical bytes.

## Copied-source mutants

All 17 Python mutants were made in copies under Python `tempfile` directories; none edited the worktree source. The first mutation pass falsely killed every mutant because the copied ENG-57 dependency resolved its repository root from the temporary directory. The test fixture now pins that dependency's root to this worktree. A second pass exposed three survivors; the fixture and mutants were corrected, then all 17 were rerun.

| Mutant | Killing test |
|---|---|
| Template pin bypass | `test_render_refuses_pin_or_rule_change` |
| Multi-pair slice accepted | `test_render_refuses_pin_or_rule_change` |
| Pair output cardinality changed | `test_render_keeps_pair_in_slice_and_one_output_per_prompt` and the scoring fixture |
| Scorer row count unchecked | `test_score_rows_reject_wrong_id_duplicate_and_structure` |
| Stray scorer id accepted | `test_one_retry_and_bar_one_is_final` |
| Scorer role mismatch accepted | `test_score_rows_reject_wrong_id_duplicate_and_structure` |
| Score range unchecked | `test_score_rows_reject_wrong_id_duplicate_and_structure` |
| Unmatched rationale quote accepted | `test_nonclean_quote_must_be_in_synthetic_packet` |
| ENG-57 parser exception escapes bar-one logging | `test_incomplete_scorer_envelope_is_logged_as_bar_one` |
| Custody gate skipped | `test_score_and_check_rebuild_provenance_and_gate_each_call` |
| Positive and negative canaries skipped | `test_score_and_check_rebuild_provenance_and_gate_each_call` |
| S scheduled before P | `test_score_and_check_rebuild_provenance_and_gate_each_call` and pre-S guard |
| S call cap ignored | `test_s_cap_and_missing_seal_refuse` |
| Parse retry extended beyond one | `test_one_retry_and_bar_one_is_final` |
| Prompt digest comparison skipped | `test_check_rejects_prompt_digest_and_session_reuse` |
| Session id reuse accepted | `test_check_rejects_prompt_digest_and_session_reuse` |
| Registry digest and sidecar checks skipped | `test_registry_digest_refused_before_launch` |

**Survivors:** none of 17 executed Python mutants. Java production-source mutants were not compiled. The draw mutation targets have direct behavior checks: direct key read (`sourceHasNoDirectKeyReaderReference` plus `ArmKeyReaderGuardTest`); nondeterministic selection (`syntheticDrawReplaysAndIsDeterministic`); non-Long count drift (`spotCountAndDeclaredStreamAreRequired`); Long subgroup count drift (`longExamSubgroupCountMustBeOne`); registry after verdicts (`registryMustExistBeforeVerdictTimestamps`, `verdictFilesMustPostdateRegistry`); missing purpose or round (`spotCountAndDeclaredStreamAreRequired`, `seedRoundTwoIsNotAnInitialDrawStream`); and accepted replay mismatch (`assemblerReplayRejectsChangedDraw`). These Java targets are exercised behaviorally, not by copied-source mutation.

## Brief versus code and frozen instruments

- `FreezeInstruments.FROZEN_PINS` has **five** digests, not six: two class-A pilot templates, two class-B templates and one class-B human instruction. The class-A Python constant includes all five and a test checks the Java text. There is no separate class-A human-rubric pin in that map; the driver verifies the supplied rubric file against its supplied digest before a scoring gate.
- The frozen pilot templates describe one packet with **one** output. The sealed class-A exporter writes a packet line with **two** outputs. To preserve both contracts, one sealed pair is one slice, with one prompt per output within that slice. The release session should confirm this two-call slice interpretation before paid scoring.
- The brief says the key-free score checker uses `ClassAScoreFilesV2.load`. That overload reads a key. The assembler itself uses `loadBlind`, so this operator uses `loadBlind` and requires complete valid P/S coverage.
- The brief both says the operator produces a seed registry and says the private registry exists before generation and before verdicts. The operator consumes and verifies the pre-existing owner registry and writes the draw log; it does not generate or copy a seed. `SeedStreamRegistry.load` requires a detached `.sha256` sidecar. The scorer invocation log carries the registry digest, and the draw requires the registry file's modification time before both verdict files and logged scorer starts. A scorer log alone cannot prove the registry was pinned **before generation**; the release session must check that earlier generation-side record.
- A full `ClassAEvidenceAssembler.assemble` call requires an opened key and a lock record, so it cannot be used in the pre-key draw operator. The new synthetic replay test calls the assembler's key-free `verifyDraws` method on the operator's actual draw log and synthetic sealed packet index. Full keyed assembly with this exact operator output remains unverified.
- The existing `ArmKeyReaderGuardTest` checks direct reader patterns, not a complete transitive classpath call graph. The draw invokes only key-free methods of `ClassAEvidenceAssembler`, `PairMap`, `ReviewSets`, `PairSampler` and `SeedStreamRegistry`; transitive reachability is not machine-proven.

## Real-machine work still required

The owner must confirm the requested P and S models (`gpt-6-sol` and `claude-opus-5-5`) before scoring, inspect the actual work-account meters and verify no API key is in the release environment. The release session must pin the private registry and detached digest before generation, write and hash `slice-rule.json` before scoring, supply the actual frozen rubric file and digest, and verify the 8-stem, 18-pair frozen plan. The owner-attended unmounted-volume custody gate, P read/write canaries, actual CLI envelope metadata, and `check` before key opening remain unrun on real files. The driver cannot verify the work account's 5-hour or weekly usage meters or the registry's pre-generation timestamp from the scorer log alone.

## Operator interface

Run `classa_score_driver.py` with `python3 -I` and a mode of `render`, `canary`, `score` or `check`. `render` needs `--packets`, `--seal`, `--slice-rule`, `--template-dir`, `--prompts` and `--layout`; its slice rule must be exactly `{"maxPacketLinesPerSlice":1}`. `score` additionally needs `--output`, `--raw-dir`, `--temp-root`, `--registry`, `--registry-sha256`, `--rubric`, `--rubric-sha256`, every `--all-seal`, the three canary paths and an explicit `--max-s-calls N`. `check` needs the same sealed packet, rule, template, registry, output, raw and prompt paths plus `--mapping`; pass `--human` when H exists. The Java draw operator is opt-in through the `llm.benchmark.realrun.classa.*` properties shown in `RealRunClassADrawOperatorTest`; it consumes the owner-created registry and writes a new draw log.
