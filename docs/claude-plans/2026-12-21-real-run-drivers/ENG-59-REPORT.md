# ENG-59 class A owner review page and H list converter

2026-12-22. Synthetic data only. No real layout, freeze, packet, key, score, model call, volume, network, commit, stage, push, or production switch was used. The release session owns the `RELEASES.md` bullet under the 2026-12-21 addendum.

## Added files and line counts

| File | Lines | Role |
|---|---:|---|
| `backend/src/test/java/com/studysnap/backend/benchmark/RealRunClassAReviewSupport.java` | 135 | Sealed packet, draw, scorer and path checks shared by the two operators |
| `backend/src/test/java/com/studysnap/backend/benchmark/RealRunClassAReviewSheetOperator.java` | 130 | One self-contained HTML page and an ordered list template for drawn pairs only |
| `backend/src/test/java/com/studysnap/backend/benchmark/RealRunClassAScoreListConverter.java` | 156 | Exact labelled JSON-list grammar, derived H fields, V2 validation, write-once output |
| `backend/src/test/java/com/studysnap/backend/benchmark/RealRunClassAReviewPageTest.java` | 254 | Synthetic dump-A and V2 loader exercises |
| `real-run-classa-human-instruction.md` | 5 | New, unfrozen owner instruction; SHA-256 printed in page and status |
| `ENG-59-REPORT.md` | 62 | This report |

The page and converter use the property prefixes `llm.benchmark.realrun.classareview.` and `llm.benchmark.realrun.classahscores.` respectively. Both require absolute, normalized inputs. The page requires `packets`, `seal`, `sealSha256`, `draw`, `p`, `s`, `mapping`, `instruction`, and `out`; its output is a new directory with `review.html` and `scores-list-template.txt`. The converter requires the same sealed inputs except `instruction`, plus `template`, `list`, and a new `out` JSONL file. It accepts only round 1. Every output must be outside the repository and separate from inputs. Files are mode 0600; the page directory is mode 0700. The tools print counts and PASS/REFUSED only, plus the human instruction digest for the page. No content or path is printed by the entry points.

## Executed checks

- Java: 13 new JUnit tests passed in the focused run. The final benchmark package run passed 3,148 tests across 272 classes, with 0 failures, 0 errors, and 16 skipped. It included all 13 new tests and `ArmKeyReaderGuardTest` (12 tests).
- Python: 0 new Python tests; ENG-59 adds no Python code. No external scorer or volume command is called by the new tests.
- Every Maven command used `-Dnativequery.pg.skip=true`; native SQL was not verified. The package command excluded `StatementPairStage2BenchmarkTest` with the required selector. No Maven process was run in the frozen worktree or against `backend/target/llm-benchmark`.
- The new Java classes did not trigger `ArmKeyReaderGuardTest` or another benchmark-folder enumerating test in the package run.

## Mutant targets

The table names the assertion expected to kill each source mutation. Fixture variants for hidden pairs, missing scores, forbidden text, list grammar, and path refusal were executed. A source mutation runner was not used, so source-mutant survival remains unmeasured.

| Mutant | Killing test |
|---|---|
| Page shows an arm or arm-key name | `pageShowsOnlyDrawnPairAndBothVerdictsWithInstructionDigest`; `pageRefusesPathAndModelTextFromScorerRationale` |
| Page shows a model name | `pageRefusesPathAndModelTextFromScorerRationale` |
| Page omits P or S verdict | `pageShowsOnlyDrawnPairAndBothVerdictsWithInstructionDigest` |
| Page shows a verdict for an undrawn item | `pageExcludesUndrawnPairAndItsVerdicts` |
| Page includes the draw seed | `pageShowsOnlyDrawnPairAndBothVerdictsWithInstructionDigest` (synthetic registry seed is supplied) |
| Converter accepts reordered lines | `converterRejectsReorderedUnknownMissingAndExtraLines` |
| Converter accepts an unknown label | `converterRejectsReorderedUnknownMissingAndExtraLines` |
| Converter accepts an unknown value or extra field | `converterRejectsUnknownValueGrammarAndDerivedContradictions` |
| Converter writes an incorrect derived answer count or key fact | `converterProducesV2HRowsAndDerivesChoiceFacts`; `converterRejectsUnknownValueGrammarAndDerivedContradictions` |
| Output inside the repository accepted | `pageRefusesExistingAndRepositoryOutput`; `converterRefusesRepositoryAndExistingOutputAndRoundTwo` |
| Existing output overwritten | `pageRefusesExistingAndRepositoryOutput`; `converterRefusesRepositoryAndExistingOutputAndRoundTwo` |
| Human instruction digest not printed | `pageShowsOnlyDrawnPairAndBothVerdictsWithInstructionDigest` |
| Page leaks a file path | `pageRefusesPathAndModelTextFromScorerRationale` |
| Page accepts a substitute instruction file | `pageRefusesSubstituteInstruction` |
| Page accepts one reviewer identity under both scorer roles | `pageRefusesReviewerIdentityReusedAcrossRoles` |
| Missing scorer row is silently called CLEAN | `pageMarksMissingScorerRowWithoutInventingVerdict` |
| Critical scorer clearance loses its derived reason | `converterDerivesCriticalClearReasonFromValidScorer` |

No behavior target in this table is left without an assertion. **Source-level survivors: unmeasured**, because no source mutation run was performed. The synthetic fixture tests exercise the listed properties directly; they are not a substitute for source mutation results.

## Brief versus repository and addendum

1. The branch already checked out is `feat/v0182-eng-59-classa-review-page`, not the earlier `feat/v0182-eng-59-classa-human-review-page` spelling. No Git write was made.
2. `FreezeInstruments.FROZEN_PINS` has five digests, not six: two class A templates, two class B templates, and one class B human instruction. ENG-58 already records this. ENG-59 does no template rendering.
3. The class A scorer template and `ClassAScoreSchemaV2` do not define the four class B yes/no questions. They define factual correctness, grounding, defensible answers, defect type, ambiguity, graded quality fields, and evidence. The new human instruction follows that class A rubric.
4. The V2 H shape has no `round` or `adjudication` field, and `ClassAScoreFilesV2` refuses duplicate H ids. A second H row for borderline adjudication cannot be emitted in this shape. The converter refuses round 2; the owner must resolve uncertainty in the one H finding before lock or approve a separate schema change.
5. `ClassAScoreFilesV2.load` reads the key; `loadBlind` is the key-free overload used for the converter's final check. The brief's “loads with `ClassAScoreFilesV2.load`” is satisfied through `loadBlind` before key opening.
6. The 2026-12-21 addendum supersedes the earlier branch-creation and `RELEASES.md` instructions. This work changed neither Git metadata nor `RELEASES.md`. The addendum also replaces freeze commit `5918e811` with `dba49db9`; no frozen worktree was opened.

## Still to verify on the real machine

The release session must run ENG-58's per-batch custody gate, unmounted-volume check, scorer P sandbox profile and canaries, scorer S work-account limit, and pre-key provenance `check` before supplying P/S files to this owner tool. The owner must confirm the P and S model choices before scoring. At the attended human review, verify the real draw log, sealed packet digest, output location/mode, rendered page and instruction digest, and H file coverage and V2 load before the lock. The owner must resolve any borderline H item under the current single-row V2 schema. This synthetic run does not establish real-file custody, model usage, native SQL behavior, or a production model decision.
