# ENG-61 — Canary prefix and personal scorer S

## Files and verification

| File | Lines before → after |
| --- | ---: |
| `real_run_common.py` | 192 → 202 |
| `classa_score_driver.py` | 505 → 507 |
| `classb_score_driver.py` | 495 → 494 |
| `test_real_run_common.py` | 128 → 185 |
| `test_classa_score_driver.py` | 284 → 288 |
| `test_classb_score_driver.py` | 274 → 281 |
| `ENG-61-REPORT.md` | new → 42 |

Python tests: 33 before, 37 after; all pass by exit code. Existing copied-source runners: ENG-57 17/17 killed; ENG-58 17/17 killed. `git diff --check` passes. No real scorer, network, or Maven command ran.

## ENG-61 copied-source mutants

| Mutant | Killing test |
| --- | --- |
| Whole-file expectation restored | `CommonTest.test_canary_requires_positive_negative_and_write_denial` |
| Prefix length changed to 63 | `CommonTest.test_canary_requires_positive_negative_and_write_denial` |
| Newline prefix accepted | `CommonTest.test_canary_refuses_invalid_prefix_before_launch` |
| Canary run for S | `DriverTest.test_score_and_check_rebuild_provenance_and_gate_each_call` (class A) |
| Canary skipped for P | `DriverTest.test_score_gate_p_then_s_and_merge_check` (class B) |
| Profile built for S | `DriverTest.test_score_gate_p_then_s_and_merge_check` (class B) |
| Custody gate skipped for S | `DriverTest.test_score_gate_p_then_s_and_merge_check` (class B) |
| `--safe-mode` removed | `CommonTest.test_s_command_safe_mode_and_empty_tools` |
| Config directory restored to `.claude-work` | `CommonTest.test_s_launch_uses_personal_config_and_refuses_api_keys` |
| API-key refusal removed | `CommonTest.test_s_launch_uses_personal_config_and_refuses_api_keys` |

All 10 killed; survivors: none.

## Brief versus code and read-only checks

- Before this change, class B ran its canary once per scoring batch, while class A ran it for every P and S call. The brief's three-launch cost per S call applied to class A; class B had no per-S canary launches. Both now run three controls per P call only.
- Before this change, only class A refused S when either API key was set. The shared S launcher now enforces this for class B too; class A's direct check remains. Class A standalone `canary` mode still denies only output and raw directories (`classa_score_driver.py:475-479`), while its score loop also denies prompts and registry (`:344-348`). Thus a seed registry used as `--denied` works in class A scoring but is **not denied by the standalone profile**. The standalone mode was left unchanged as instructed.
- Class B accepts the exact 28-byte `{"maxPacketLinesPerSlice":1}` file without a trailing LF: it parses JSON without a newline check (`classb_score_driver.py:60-65`), then chunks at the rule limit and requires exactly two placements per packet line (`:76-108`). A local read-only check returned three synthetic slices with two items each.
- For a real negative canary, class A score's P profile denies output, raw, prompts, and registry; the seed registry exists and is suitable. Its standalone profile denies output and raw only. Class B denies output and raw in standalone (`classb_score_driver.py:142-150`) and score (`:327-332`); use a pre-existing file beneath either directory, such as an output sentinel. An absent file cannot prove denial. The test fixtures now use existing targets within these deny paths.
- Other size assumptions remain: both drivers read each sealed packet file completely to hash and split it (`classa_score_driver.py:73-75`; `classb_score_driver.py:89-90`). They also read complete raw outputs and score fragments for checks, concatenate aggregate scores in memory, and capture full scorer stdout. Packet content is passed in a prompt through stdin, not in process arguments or logs; logs hold digests and metadata. No other whole-file echo remains in the canary.

Not verified: behavior against sealed real exports or live scorer accounts. All launcher calls in tests were stubbed. Pre-existing untracked `_synthetic/` and `__pycache__/` were left untouched.

## Release-session addendum (2026-12-22)
A release-session check of the real sealed packets (booleans only, no content) found that the strict whitespace rule refused two real files, including the only file in the 41-vs-luna export. The canary now strips both the expected prefix and the reply before the exact comparison, keeps the 16-character floor and the no-line-break rule, and a new test covers a prefix that ends in a space and a reply with trailing whitespace. Three release-session mutants (reply not stripped, floor on unstripped text, line break allowed) were all killed. All twelve real packet files now pass the prefix rule.
Second finding in the same review: the delivery moved class B's custody gate (`run_inspector`) to AFTER the canary, so a P launch could run before custody passed. Both drivers now run profile, then the gate, then the canary (P only), and each scoring test asserts that every `sandbox-exec` launch is preceded by the inspector; both order-swap mutants are killed. Final counts: 12 + 13 + 13 = 38 tests, all exit 0; mutant runners 17/17 and 17/17.
