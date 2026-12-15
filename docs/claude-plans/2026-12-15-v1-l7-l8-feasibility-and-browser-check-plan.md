# NoteLib v1.0.0 — L7/L8 Feasibility Note and Local Browser Check Plan

**Date:** 2026-12-15 · **Status:** read-only planning, prepared under the owner's approval of 2026-12-15. **This authorizes no implementation, brief, Codex or Fable task, database write, environment change or deploy.** Nothing in this file has been run. Every SQL step below is **LOCAL ONLY and owner-run**; this session runs none of them.
> **Update, 2026-12-15: Part B was run** on the owner's approval, on a local stack. Results: `docs/claude-findings/2026-12-15-v1-browser-validation-results.md`; summary in the decision record's section 7.
> - **Corrections made after the run:** the Challenge scoring sentence in Part A1, and the local database port, which is **5435** (container `notelib-postgres`), not 5433.
> - The five test learners were left in the local database for reuse. Their seed and scripts are described in the results file, section 8.
>
> **Superseded in part, 2026-12-15 (final owner rulings, decision record section 8):**
> - **D1 = C:** Challenge and Board Exam scores count all questions, for new sessions only.
> - **D2 = B:** no merging by name.
> - **B2:** O5 approved in principle (no migration authorized; six gates first), and **O4 is superseded**, not a fallback.
> - **Home countdown:** conditional; daily pacing removed unless approved.

**Inputs:** `docs/claude-plans/2026-12-15-v1-l7-l8-l9-product-owner-decision-record.md` (the "record"; B1 and B2; owner decision of 2026-12-15 on B1) and the L7/L8/L9 decision package of the same date. Code claims were re-read on 2026-12-15 (`file:line`).

---

## Part A1 — Skipped versus incorrect (L7.5, new answers only)

**Scope after the owner decision:** only answers recorded after the change. No historical reconstruction. **Accepted limitation (owner, 2026-12-15):** a concept whose only recorded evidence is an old blank or timed-out question may show "Needs work" until it is answered again.

### What happens today
- Every writer builds a per-concept correct/total count with `QuizSessionReviewUtils.computeConceptBreakdown` (`util/QuizSessionReviewUtils.java:76-116`). Every question adds 1 to the total (`:95`), and a question counts as correct only if `isAnswerCorrect` returns true (`:96`).
- `isAnswerCorrect` (`:430-462`) returns false for any missing answer:
  - **Identification:** a blank answer normalizes to null (`:443-446`).
  - **Enumeration:** an empty list (`:473-477`).
  - **Multi-select:** an empty selection (`:457`).
  - **Single choice:** a null selection (`:461`).
- The writers then split concepts into "fully correct" and "has misses" (`computeFullyCorrectConcepts` / `computeConceptsWithMisses`, or the `*ForKnownConcepts` forms) and call `ConceptHealthService.recordCorrectAnswers` / `recordIncorrectAnswers`.
  - A correct write sets `lastCorrectAt` and resets the streak.
  - An incorrect write sets `lastIncorrectAt` and adds 1 to `incorrect_streak` (`ConceptHealthService.java:294-329`).
- **Nothing marks a skip or a timeout.** No sentinel exists in the frontend or in the scoring utilities. A timed-out answer and a skipped answer are the same thing: an absent selection.
- **The selection maps are still available at write time** in all five writers. So the new rule needs no new metadata and no schema change.

### The five writers

| Writer | Code | What it uses today | Change needed |
|---|---|---|---|
| Quick Review | `QuickReviewSessionService.java:456-469` | full-correct / has-misses | Use an answered-only split |
| Challenge Quiz and Board Exam | `ChallengeQuizService.java:1638-1674` | same | Same |
| Adaptive Practice | `QuickReviewAdaptivePracticeService.java:813-861` | same, plus a fallback for legacy rows that have no stored quiz | Same on the main path. The legacy fallback has no selections, so it stays as it is (old sessions only) |
| Long Exam | `LongExamService.java:560-599` | `*ForKnownConcepts` (limited to the study pack's key concepts) | Same, keeping the key-concept filter |
| Interview Practice | `InterviewPracticeService.java:340-384` | `*ForKnownConcepts` | Same, keeping the key-concept filter |

### Proposed rule
**Answered** (a definition to approve):
- Single choice: a selection is present.
- Multi-select: at least one option is selected.
- Identification: the answer is not blank after normalization.
- Enumeration: at least one entry is not blank after normalization. A partly filled enumeration counts as answered, and is incorrect if incomplete.

Each concept is then judged on its **answered** questions in that session only:

| The concept's questions in one session | ConceptHealth write |
|---|---|
| All blank or timed out | **No write.** The concept stays "Not tried", or keeps its earlier state |
| Blank + right (all answered ones right) | **Correct** |
| Blank + wrong | **Incorrect** |
| All answered, all right | Correct (unchanged) |
| All answered, any wrong | Incorrect (unchanged) |
| Right + wrong in the same session | **Incorrect** (today's any-miss rule, unchanged). This remains the **deferred design question** in the record (L7 row). The rule above does not settle it |

### Timed-out handling
- **Challenge, Board Exam and Long Exam:** when the timer runs out, the client auto-submits with whatever has been selected (`challenge-quiz/page.tsx:1618-1660, 1737`; `long-exam/page.tsx:839-900`). Unanswered questions therefore go through normal completion, and the rule above treats them as blank. **No separate timeout path is needed.**
- **Server-side expiry:** `isSessionExpired` (`ChallengeQuizService.java:2343-2350`) leads to `forfeitExpiredSession` (`:2352-2367`). It marks the session forfeited and writes **no** concept health today. Unchanged.

### Scoring and session review: unchanged
- **Corrected 2026-12-15:** the concept breakdown feeds the result screen's per-concept view and the weak-concept list, and it counts a blank as a miss. **The Challenge score does not.**
  - It counts **answered questions only**, documented in `docs/features/challenge-quiz.md:339` and implemented in `ChallengeQuizService.java:3149-3157, 3186-3215`.
  - The browser check verified this: a 12-question quiz with 4 right and 4 blank showed "50% • 4/8" in the header and "33%" in the stats block of the same page.
  - The earlier sentence here, that an unanswered question "keeps zero points" in the score, was wrong for Challenge, and probably for Board Exam, which shares the service.
  - The other modes were not checked.
- *Superseded 2026-12-15 (D1 = C):*
  - The heading's "unchanged" no longer holds for Challenge and Board Exam: new sessions will score all delivered questions, blank = 0. The quiz cited above had 4 right, 4 wrong and 4 blank.
  - The other modes were checked in code and are **not** changed (decision record 8.1 table). *(Q1, 2026-12-15: Long Exam now joins exam-style scoring; decision record 9.1.)*
  - The L7.5 concept-health pathway in this file is unaffected; scoring and diagnosis stay separate.
  - How the score should treat blanks is now a Product Owner decision (record, D1).
- The L7.5 change is a **separate answered-only count used only for the ConceptHealth write.** It does not touch the score or the session review. Tests must pin that the breakdown and the review still show blanks.

### Side effects that need a decision before a brief
1. **`incorrect_streak`** no longer goes up for an all-blank concept. That changes the second weakness rule (streak ≥ 2: `ConceptHealthService.java:211-217`, used by `DashboardService.java:469` and `QuickReviewAdaptivePracticeService.java:397`) and the "twice-missed" values the writers return for nudges. This is the intended direction, but it is a visible change.
2. **The result screen's weak-concept list** is built from the breakdown, so it still includes blanks. Recommendation: leave it as it is, because it is session review, which the ruling keeps showing blanks. The design should still decide whether its wording implies misunderstanding.
3. **Readers that need no change:** post-session next steps (`PostSessionNextStepService.java:135`) and Dashboard Weak Areas read concept health as stored, so they follow the new writes automatically.

### Tests that would change or be added (backend counts from grep; frontend unaffected unless wording changes)
- **Add answered-only and mix-rule cases:** `QuizSessionReviewUtilsTest` (4 references).
- **Adjust or add writer cases:**
  - `ConceptHealthServiceTest` (13 references)
  - `ChallengeQuizServiceTest` (14)
  - `ChallengeQuizBankConcurrencyIntegrationTest` (14)
  - `QuickReviewAdaptivePracticeServiceTest` (11)
  - `LongExamServiceTest` (6)
  - `InterviewPracticeServiceTest` (6)
  - `QuickReviewSessionServiceTest` (2)
  - `ChallengeQuizQuestionBankServiceTest` (4)
- **Check for fixtures that assume a blank means a miss:**
  - `AdaptivePracticeControllerTest` (2)
  - `InterviewPracticeControllerTest` (1)
  - `QuickReviewSessionControllerTest` (1)
  - `NativeQueryPostgresIntegrationTest` (2)
  - `OfficialChallengeQuizTemplateServiceTest` (1)
- **Owed by the CLAUDE.md transport rule:** at least one test per writer that completes a session through the real endpoint (MockMvc) with a blank answer and asserts that no ConceptHealth row is written.

**Verdict A1: feasible without a schema change or new metadata.**
- It changes five writers plus one shared util, and it adds no new query.
- Two design rulings are still open: the right + wrong case, and the streak effect on the second weakness rule. The record already reserves L7.1 for reconciling that rule.

---

## Part A2 — Exam-date relevance (B2)

**Facts:**
- `users.exam_date` is a single date per user (`V33`).
- `setPrimary` changes only `primary_collection_id` (`NoteCollectionService.java:955-967`).
- `user_exam_goals` (`V155`) stores at most one active exam slug (ale, pnle, let, cpale, ce) and **no date**.
- An exam Review Set's slug can be resolved from content (`CollectionExamGoalResolver`; the label override in `collection-labels.ts:102-118`).
- Production: 133 learner accounts have an exam date, and only 7 also have an active exam goal (R1).

**The safeguard (L8):** never silently associate the date with a different exam; preserve existing values; no unapproved overwrites.

| # | Option (no schema change first) | Meets the safeguard? |
|---|---|---|
| O1 | **Pure UI, ask every time:** the header asks "Is 14 Mar your {exam} date?" whenever the date is shown, and stores nothing | **No, not usably.** The answer can't be remembered, so the learner is asked on every visit. Remembering it in browser storage is per-device and not durable |
| O2 | **Infer the exam from the profile's course program** | **No.** That is a silent association, the exact thing the safeguard forbids |
| O3 | **Show the date only on whichever set is the main plan** | **No.** Switching the main plan silently moves the date to another exam (record §5, row 2) |
| O4 | **Use the existing `user_exam_goals` active slug as the date's exam tag.** Show the date in a set's header only when the active slug equals the set's resolved slug. Otherwise ask; confirming sets the active goal without touching the date | **Not fully.** It holds for new confirmations but fails for existing pairs (below) |
| O5 | **Schema change:** store the exam slug with the date (a new column or table), written only by an explicit confirmation | **Yes, cleanly.** **Needs separate owner approval** (record B2) |

**Plainly: no option without a schema change fully meets the safeguard.** Pure UI options fail outright. O4 comes closest, but it fails on existing records:
- **The date and the goal are written by separate actions today, so an existing match is not a confirmation.**
  - The date is written by onboarding (`AuthService.java:799-801`), `updateExamDate` (`:558-563`) and `updateReviewCommitment` (`:581-583`).
  - The goal is written by `updateStudyGoal` and the exam-goal endpoints (`:606-631`), or was migrated from `study_goal` by `V155`.
  - For the 7 learners who already hold both, O4 would show the date under that exam without the learner ever linking the two. That is the first-showing association the record's B2 calls new.
- **No field can mark "confirmed".**
  - `user_exam_goals` has `created_at` but no activation or confirmation timestamp (`V155`).
  - Re-activating an existing goal row keeps its `created_at` (`UserExamGoalService.java:47-49`).
  - A cutoff of "created before release means unconfirmed" therefore can't tell when such a learner later confirms the same exam. The workaround would be deleting and re-inserting the row, which turns `created_at` into a confirmation flag. That is fragile and not recommended.
- **The same problem continues after release.** A goal set through the Exam Focus editor, separately from the date, would also look confirmed, unless that editor is removed or made to ask for date confirmation.
- **It needs a new write path.** `addAndActivate` (`:29-55`) and `setActive` (`:57-71`) both clear `studyGoal` and `focusSubjects` (`:34-35, 51-52, 68-69`), which breaks "retain learner intentions and preferences". That is a code change.
- **It changes other surfaces.** `user_exam_goals` also feeds the Progress goal summary and the post-session goal nudge (record L8 feasibility row), so confirming a date would change those too.
- **What applies to every option:** 126 of the 133 existing dates have no goal, so they start unconfirmed. The value is kept and the learner is asked. The slug list is closed at five exams.

**Recommendation:** put **O5 to the owner as the clean route.** It is a schema change, so it needs separate approval. **O4 is the fallback** only if the owner accepts, in writing, that the 7 existing goal-and-date pairs (and any goal set outside a date confirmation) are shown as confirmed. That would be an accepted limitation of the same kind as B1's, and it is not this file's to accept. Either way, the confirmation design goes to Fable (validation item 11).
*Decided 2026-12-15:* O5 is approved **in principle**. It covers the product direction only; no migration is approved. **O4 is superseded:** the ruling forbids inferring the date's exam from the active goal. The six pre-implementation gates are in decision record 8.3. Any Fable pass needs separate approval.

---

## Part B — Local browser check plan (non-production)

**Purpose:** validation item 9, plus confirming or refuting the current-state defects the package reported, before the first Fable pass on M2. **Local Docker Postgres only** (container `notelib-postgres`, host port **5435**; corrected from 5433, which belongs to another project's database). **No production data, no production URL, no learner data.** A browser is not available to this session; the owner runs the check, or enables Claude in Chrome for it.

### B1. Settings to switch off before the local backend starts
Set these as **process environment variables in the run configuration** (or as `-D` JVM arguments). **Do not rely on, read or edit `backend/.env`**: this session found no dotenv dependency in `pom.xml`, so how that file gets loaded is unverified. In Spring, `-` disables a `@Scheduled` cron.

| Area | Key: value for the check | Source | Why |
|---|---|---|---|
| LLM | `LLM_BASE_URL`: an unroutable local address, e.g. `http://127.0.0.1:9/v1` | `application.yaml:231` | Any real call fails fast instead of spending money, **even if a real key reaches the process** |
| LLM | `LLM_API_KEY`: a **non-empty dummy** | `:230` | Whether an empty key breaks startup is unverified |
| LLM | `QUIZ_GENERATION_MODE`: `mock` | `:242`; `QuizGenerationService.java:329-332` | Mocks the quiz generators listed in B3 |
| LLM | `QUICK_REVIEW_STUDY_TIP_ENABLED`: `false`; `EXAM_POOL_PREWARM_ENABLED`: `false` | `:246, :297` (already the defaults) | Keep them off |
| OCR | `OCR_ENABLED`: `false` (default is `true` with provider `stub`) | `:205-206` | No external OCR |
| Email | `RESEND_API_KEY` and `EMAIL_FROM`: empty; `EMAIL_REENGAGEMENT_ENABLED`: `false` | `:573, 576, 584` | No real email. An empty key makes `ResendEmailService.sendEmail` throw `EMAIL_NOT_CONFIGURED` (`ResendEmailService.java:55, 178-188`). See B2 for what that does to signup |
| Payments | `XENDIT_SECRET_KEY` and `XENDIT_WEBHOOK_TOKEN`: empty | `:570-571` | No checkout |
| Jobs (every minute) | `GOAL_ADOPTION_RECOVERY_CRON`: `-` | `:612`; `GoalAdoptionRecoveryJob.java:15` | Would change adoption state while checks run |
| Jobs | `GENERATION_RECOVERY_ENABLED`: `false`; `GENERATION_RECOVERY_CRON` and `BULK_RESULT_CLEANUP_CRON`: `-` | `:599-602` | Would mark seeded notes as failed |
| Jobs | `RETENTION_DAILY_CRON`, `RETENTION_WEEKLY_CRON`, `RETENTION_KNOWLEDGE_IMPACT_DIGEST_MONTHLY_CRON`: `-` | `:586-588`; `RetentionEmailScheduler.java:29, 66, 79` | Email sends |
| Jobs | `CURATION_COST_ALERT_ENABLED`: `false`; `CURATION_COST_ALERT_CRON`: `-` | `:619-621` | Alert email |
| Jobs | `BILLING_USAGE_RESET_CRON`, `SUBSCRIPTION_EXPIRY_CRON`: `-` | `:330-331` | Would reset quotas or downgrade the seeded paid account |
| Jobs (no YAML key) | `studysnap.billing.expiry-email-cron` and `studysnap.account.purge-cron`: `-`, as `-D` JVM arguments | `SubscriptionExpiryEmailScheduler.java:15`; `AccountPurgeScheduler.java:17` | Expiry email; account purge |
| Jobs | `REQUEST_EXPIRY_CRON`, `NOTIFICATION_CLEANUP_CRON`: `-` | `:307, :616` | Keep state stable |

The remaining `@Scheduled` jobs run only in memory and can stay on: `PoolSaturationDetector`, `PublicApiDiagnosticsAggregator` and the four rate-limit bucket purges.

### B2. Smoke checks before looking at any screen
1. Backend startup logs show no job firing in the first two minutes. `GoalAdoptionRecoveryJob` would fire within one minute if it were still enabled.
2. **The real protection comes first:** the owner confirms that the run configuration contains **no real `LLM_API_KEY`**. The unroutable base URL is the backstop. Then run the **fail-fast check**: trigger one action that is not mocked. Study Pack generation on a throwaway local note is the simplest. It must fail quickly with a connection error to the unroutable address. If it spends time or succeeds, stop.
3. **Signup check:**
   - `register` sends a verification email (`AuthService.java:193`), and `AuthService` is `@Transactional` at class level (`:81`). With no Resend key, email signup is therefore expected to **fail and roll back.**
   - `completeOnboarding` also requires `email_verified_at` (`:382-390`).
   - **So test accounts can't be created through the signup screen. They come from the local seed (B3).** This is a prerequisite, not optional.

### B3. Test accounts and synthetic data
**Steps that would call a paid LLM, and what to do instead:**

| Step | Calls an LLM? | Instead |
|---|---|---|
| Study Pack generation (note → pack), note or bulk generation | **Yes.** It goes through `OpenAiLlmStudyPackService` and is **not** in `QuizGenerationService`'s mocked methods | Seed study packs by local SQL. Never click Generate during the check |
| Challenge, Board Exam, Long Exam (including parallel), Adaptive, Interview quiz and critique, teacher quiz | Mocked when `QUIZ_GENERATION_MODE=mock` (`QuizGenerationService.java:42-327`) | Safe to start |
| Ask Companion, the collection companion, the study tip, exam-pool prewarm, the statement-pair verifiers | **Yes, or not mocked** (outside `QuizGenerationService`) | Don't open them. The base-URL override is the backstop |
| Quick Review start | **Unverified** whether it calls an LLM. It likely reads the stored pack quiz; the study tip is off | Run the fail-fast check first; if it errors, seed the session state |

**Seed (LOCAL ONLY, against `notelib-postgres` on `localhost:5435` only).** No seed script exists in the repo (`V81__seed_deleted_user_sentinel.sql` is unrelated). Columns must be read from `backend/src/main/resources/db/migration/`; this session has not verified them.
1. **Accounts:**
   - Users with `email_verified_at` and `onboarding_completed_at` set, and the role `USER`.
   - Passwords hashed with BCrypt, matching `AppConfig.java:61-62`.
   - Synthetic emails on a reserved domain such as `example.test`.
2. **One local curator account** (role `ADMIN`, local only). It authors:
   - one **official multi-subject exam Review Set**: a top-level PUBLIC collection with child Subject plans and a course program that resolves to an exam slug;
   - one **degree study plan**.
   The catalog program vocabulary must exist locally. Whether migrations seed it is unverified; see `docs/claude-prompt/canonical-knowledge-architecture-out/11-program-vocabulary-seed.sql`.
3. **Notes with seeded study packs:** two or three notes per subject. The `key_concepts` and stored quiz JSON follow the shape the app writes.
4. **Learner accounts adopt the sets through the UI.** Adoption copies study packs, so it needs no LLM. Exercising adoption is itself part of the check.
5. **Concept states:** local SQL into `concept_health` for the learner's study packs:
   - at least one concept **Needs work** (latest wrong);
   - one **Recalled recently** (correct, under 3 days ago);
   - one **Review due** (correct, over 3 days ago);
   - leave others with no row (**Not tried**).
  - Write the timestamps relative to `now()` at seed time. If the check runs more than a day later, seed again; otherwise "Recalled recently" will have become "Review due".
6. **An unfinished session:** start a mocked Challenge Quiz and leave it.
7. **A paid account:** a local subscription row with a future end date (Plus or Pro), so the Free-versus-paid checks work. Xendit stays unconfigured.

| Persona | Minimum data |
|---|---|
| P1 Free, main plan = exam set | Adopted exam set; concepts in all four states; one unfinished session |
| P2 Paid (Plus), same as P1 | Same data plus a paid subscription. Compare with P1. Review timing needs Plus or Pro **and** `ADAPTIVE_QUIZ` (`ConceptHealthService.java:375-378`). `ADAPTIVE_QUIZ` means the plan's monthly Adaptive limit is above 0 (`FeatureGateService.java:47`; `StudySnapProperties.java:367-368`); Plus defaults to 10 (`application.yaml:261`). Leave `ADAPTIVE_PRACTICE_PRO_ONLY` unset or `false` (`:285`), or make P2 Pro |
| P3 Free, no main plan, exam date set, no exam goal | `exam_date` set; no `primary_collection_id`; no adoption. This is the 126-of-133 case |
| P4 Free, two plans | Exam set as main plan plus the adopted degree plan. Used for the selector and non-main checks |
| P5 Free, exam date plus active exam goal for another exam | `exam_date`; an active goal slug that differs from the main set. This is the O4 mismatch case |

### B4. Screens and widths
**Widths:** about 1280 px (desktop) and about 390 px (mobile). Each at both widths in **light and dark** themes.

**Screens:**
- Home with a main plan (P1, P2) and without one (P3)
- The multi-subject Review Set page and one Subject page
- A note page
- Progress and its plan selector (P4)
- Library chips
- The Explore preview of the official set (logged in as P3)

### B5. What each check confirms or refutes (claims from the decision package; this file does not re-check their code anchors)

| # | Screen / persona | Claim being tested | Confirmed if | Refuted if |
|---|---|---|---|---|
| 1 | Progress selector, P4 | Choosing a non-main plan loses the selection or snaps back | The selection resets after a reload or navigation | It holds |
| 2 | Progress / Home, P4 | The non-main plan shows empty readiness | It shows empty or zero despite seeded concepts | It shows data |
| 3 | Review Set page, P1 | Whole-set actions at the top of the page are disabled | The controls render disabled with seeded study packs | They are enabled |
| 4 | Subject page, P1 | The back link says "← Review Set" (the wrong noun for the context) | That string renders | It doesn't |
| 5 | Home / Review Set, P1 | "0% READY" appears with recent correct answers seeded | It is visible | Not visible |
| 6 | Dashboard Weak Areas, P1 | A tiny percentage bar (around 6%) misrepresents progress | A near-empty bar alongside Needs-work concepts | Not present |
| 7 | Note page, P1 vs P2 | Free sees no "Needs work" chip; paid does (`private-note-detail-page-client.tsx:1194, 3173`) | Chip absent for P1 and present for P2 on the same concept | Present for both |
| 8 | Library chips, P1 | A chip for the set returns no notes | An empty result | Notes listed |
| 9 | Home, P3 | No-plan Home: whether and where the exam date appears, and with which exam | Record what is shown; any exam named is a silent association (B2) | No exam implied |
| 10 | Review Set header, P5 | Today's header shows the user-level date under a different exam's set | The date appears unqualified | The date is not shown |
| 10a | Same, P5 with the goal matching the set | Baseline for O4: today, a matching goal and date look identical to a confirmed pair | Recorded as the baseline | n/a |
| 11 | All screens at 390 px | Item 9: plan and Progress pages usable on mobile | Overflow, clipped labels or hidden actions | Clean |
| 12 | Mocked Challenge, P1 | Baseline for A1: leave one question blank, then check the local `concept_health` row (owner's local SELECT) | The concept was written as incorrect (today's behaviour) | No write |

**Evidence:** a screenshot per check and width; the persona and seed version; the result as confirmed, refuted or unclear. **No production comparison.**

### B6. Still unverified
- Whether Quick Review start calls an LLM.
- Which `LLM_PROVIDER` values are accepted.
- Whether an empty `LLM_API_KEY` breaks startup.
- Whether migrations seed the catalog program vocabulary.
- The exact seed columns.
- Whether the Spring environment-variable form works for the two crons that have no YAML key. The `-D` form is the safe route.
