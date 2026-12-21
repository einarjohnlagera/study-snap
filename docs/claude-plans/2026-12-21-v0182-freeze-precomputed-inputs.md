# v0.182.0 freeze-record inputs, precomputed 2026-12-21 (superseded by the freeze cut of 2026-12-21: see PP-40; kept as the record of the inputs; authorizes nothing)
Computed from the tree at release tip `5918e811` (read-only). **Recompute both at the cut** (the prompts only change if `backend/src/main/resources/prompts/study-pack-v1/` changes; the forecasts only if the cost script's inputs change). The freeze guard refuses any prompt file that is not listed.

## 1. `prompts` (30 files, relative path to sha256)
```json
{
 "adaptive-practice-developer.txt": "2e760adb6aeaf13d68a6e7095e6c7f0c6396b31fa588f9623dfffba8eaa9ca3e",
 "adaptive-practice-system.txt": "f2a26686601852c2aaeaa29f93ad30fd518531bbee78757bfb21bae40231b356",
 "ask-companion-developer.txt": "3eaf50470d36d6071eff51f19b693929d13adba0e71fbd7769dedac42782ca11",
 "ask-companion-system.txt": "b58ad38dbbbf226e631fd4e04a6b16dfd872de53af7241dbf6c9b97b9ba223f7",
 "board-exam-developer.txt": "13685085ca065a52067da98adebc0cf61c68a3d9f5648fce871e555a6f2b8b28",
 "board-exam-system.txt": "3857fd8719f0423cbefbb7a0da6312ffa5e97e65a8decc819755512de2864b8f",
 "challenge-more-no-statement-pair-developer.txt": "c84d40de0dfde3250a2a9faa3306e83498af51a60df08d487e8f161fd4fa8445",
 "challenge-quiz-developer.txt": "5bf4a8e9c93aa3644811c96a302d5c078d88f72e2b442656c2627991539a3fe7",
 "challenge-quiz-system.txt": "c9aa45094889c1baf0951f499f2d276aef0997219ed1ebba47ea78e1f0206314",
 "companion-developer.txt": "72d5a91540f3834c2fef38aae6ff87fae5042613662ed0c971f46faa3139c01c",
 "companion-system.txt": "73448e70fae9d3f0bc726a68820b5ecd3542a0df075d6a85cd1a5e55cb6c7d6c",
 "developer.txt": "9e13e37709ea700a92d8fe56cd94da2c24b03d6de8cc156552f198255a0afeb3",
 "interview-critique-developer.txt": "4a4effd408cd906c7969c5d0890cfc4a732b83bfc9834a768c1e520ffd81e59d",
 "interview-critique-system.txt": "88c01b9ab44609d19f0c3637f4dae10f66503de966be5625affda38b00ba9aea",
 "interview-practice-developer.txt": "ffceb33de8314920582aaf041badd543c3d3f43b21efea0882a055d15ca69c32",
 "interview-practice-system.txt": "fa4ff3aed29fc63a843c5dd0d983e7557deb5fe119afda08068546bbd6322319",
 "long-exam-developer.txt": "1979ac529db96d9192259e908071d599ac6f5fa64c21a53e2b19e9de53722e15",
 "long-exam-system.txt": "08b52f39e3d5025ac97f6bf10b415f408440535e898604b8fbdfc2fb7bc199be",
 "note-generation-developer.txt": "620cdfe9fdaffaf2b367c85b04428a5958a75b2550ea17f4da46ebc1bea2e464",
 "note-generation-system.txt": "e4cd1cd55c6abe4cdf25972ca211272046e1f301d7c03416a00b47987b8a166f",
 "schema.json": "30d4bfd1559387282b260fb92a3b999e586f7479171da6c1c21575afe562e47d",
 "statement-pair-replacement-developer.txt": "c97bdf190fbb72703fd5c90c9308c6f147e01bebdbc2c8ce79aeac5c746b5003",
 "statement-pair-replacement-user.txt": "6c6e0b673ee7b03d355d86300ca674b6cb608449189ade403d2ca400e852eace",
 "statement-pair-verifier-developer.txt": "7ab8d24452b3dabd9024a2cf62eefc090b6cdca2283cdd06136099cd42fbcb59",
 "statement-pair-verifier-schema.json": "9b864ceee399b28b72484324e1d2fc5d03026e9e91d562080c5e42b4be001d26",
 "statement-pair-verifier-system.txt": "7a562282227aec5879e60afefea7784e759ad7ec51eea991145dd58bfcd7a7b2",
 "statement-pair-verifier-user.txt": "14ea765967f2bd1ab9b8a45e32e402e98406cef4f179d0caf71b67b4e696ea9d",
 "system.txt": "b3b321a2937eb2870afb440f467918b9e11041a24acec309f38fa647830b954b",
 "teacher-quiz-developer.txt": "4e76b60422656df819a8a49a4e6da2a1e5e9a0aad48de85f1b1447e6b0895e28",
 "teacher-quiz-system.txt": "791dd4b180ce13044ff2f1ea400d484c6d0878eba1972fdff05f6ce8d5ac820d"
}
```

## 2. `costForecastUsdPerDeliveredCase` (10 keys)
Method (runbook section 1): Luna-only expected billed cost per delivered case = measured lean call count x (registered input tokens x 0.10 + registered output tokens x 3 (high reasoning) x 0.50) / 1e6, x 1.02, from `2026-12-18-v0182-stage1-cost-recompute.py` (its `LEAN` call counts and `SIZES`, 246-case design). BOARD_EXAM is the case-weighted mean of BOARD_EXAM_DIRECT (30) and BOARD_POOL (10); LONG_EXAM of LONG_DIRECT (10) and LONG_POOL (10). Under Addendum 7 the verdict is baseline-relative (candidate mean > 1.25x baseline mean), so this only fills the `ceilingUsd` field. Sum of forecast x cases = about USD 1.97 for Luna alone, consistent with the Stage 1 total of USD 3.89 to 6.55 expected for both arms.
```json
{
 "NOTE_ADAPTIVE": 0.00222,
 "PLAN_ADAPTIVE": 0.00666,
 "TEACHER_QUIZ": 0.00586,
 "STUDY_TIP": 8e-05,
 "BOARD_EXAM": 0.00953,
 "LONG_EXAM": 0.02928,
 "INTERVIEW_GENERATION": 0.01171,
 "COLLECTION_COMPANION": 0.00586,
 "ASK_COMPANION": 0.00586,
 "INTERVIEW_CRITIQUE": 0.00586
}
```
Owner may overrule the method; the values are required positive numbers and are not a verdict input.
