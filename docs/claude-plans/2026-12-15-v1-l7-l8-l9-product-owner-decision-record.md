# NoteLib v1.0.0 — Product Owner Decision Record: L7, L8, L9

**Date:** 2026-12-15 · **Status:** rulings recorded, including the final rulings on D1, D2, B2 and the Home countdown (**section 8**) and the closure rulings Q1–Q3 (**section 9**). This record is the authoritative source for all of them. Recording the rulings, not authorizing anything. **No implementation, brief, Fable or Codex work, kickoff, entitlement change, database write or deploy is authorized by this record.**
**Source of the rulings:** the Product Owner's rulings of 2026-12-15 on `docs/claude-plans/2026-12-15-v1-learning-context-progress-collections-decision-package.md` (the "package"). **The package takes precedence over the v1 blueprint** (`docs/claude-plans/2026-12-14-v1-learning-os-strategy-and-release-blueprint.md`) where they differ.
**Still closed (not reopened):** L1 Strategy B · L2 conditional staged sequence · L3 interim curation protection · L4 bounded stabilization in principle · L6 Start and Continue before legacy recovery, conditionally · L12a read-only auth rate-limit investigation. `v0.182.0` and its release controls are untouched.

Code claims below were re-read by this session on 2026-12-15 (`file:line`). Nothing was run.

---

## 1. Blocking items

**No Product Owner decision blocks the next design-validation phase** (browser inspection, Fable, learner testing). Two items block later scope. Both exist because a ruling cannot be met as worded on existing records.

### B1 — L7.5 cannot be met for existing records without rewriting them (blocks the M3 brief)
- **Today no record separates a blank from a wrong answer.** All five ConceptHealth writers first reduce each concept to "fully correct" or "has misses" from a per-concept correct/total count, then call `recordCorrectAnswers` / `recordIncorrectAnswers`. The five writers are Quick Review (`QuickReviewSessionService.java:456-469`), Challenge and Board Exam (`ChallengeQuizService.java:1638-1674`), Adaptive (`QuickReviewAdaptivePracticeService.java:813-861`), Long Exam (`LongExamService.java:560-599`) and Interview (`InterviewPracticeService.java:340-384`).
- **How a blank becomes a miss:** in that count every question increments the total (`QuizSessionReviewUtils.java:95`), and a missing selection scores false (`:441-461`). So a skipped or timed-out question becomes a miss, and the concept is written as incorrect. `concept_health` keeps only `last_correct_at`, `last_incorrect_at` and `incorrect_streak`, so the distinction is gone after the write. No "skipped" or "timed-out" marker exists anywhere in the scoring utilities.
- **For new answers, the ruling looks achievable without new metadata** (a hypothesis for the feasibility analysis the ruling requires). At write time the selection maps are still in hand, so the update pathway could count only answered questions and write nothing for a concept whose questions were all blank. That leaves "Not tried" or the previous state, as ruled. It still changes the ConceptHealth update pathway in five writers, so **the ruling's bounded feasibility analysis comes before any brief.**
- **For existing records, the ruling's semantic rules and its own condition "do not silently rewrite historical learning records" conflict.** A concept whose only evidence is a blank already reads as incorrect. After L7.3 it would show as **Needs work** to every plan, which L7.5 says it must not be. Session state may still hold the original selections. Whether it does for every historical session is **unverified**, and using it would be a rewrite.
- **Owner decision needed before M3 scope is final** (options, none approved): (a) apply L7.5 to answers recorded after the change and accept that some existing "needs work" states came from blanks; (b) approve a separately reviewed, disclosed reconstruction from session records, after a feasibility check that the data exists.

> **Owner decision, 2026-12-15 — B1 resolved:** L7.5 applies to **new answers only**. **No historical reconstruction or rewrite.** **Accepted limitation:** a concept whose only recorded evidence is an old blank or timed-out question may show **"Needs work"** until the learner answers it again. This resolves B1 for scope; the bounded feasibility analysis of the new-answer pathway is still required before any brief (see `docs/claude-plans/2026-12-15-v1-l7-l8-feasibility-and-browser-check-plan.md`). Not an implementation authorization.

### B2 — The exam date has no exam attached (blocks the M2 exam-date design, not a ruling)
- `users.exam_date` is one user-level date (`V33`). Changing the main plan writes only `primary_collection_id` and never reads or writes `exam_date` (`NoteCollectionService.java:955-967`). No record says which exam the date is for.
  - An active exam goal names an exam for **7 of the 133 learner accounts with a date** (R1: 4 + 3) [R].
  - For the rest, only the learner's program might imply one; whether every program maps to an exam is unverified.
- So the app **cannot establish date relevance from existing records**. This applies when switching between exam sets, and also the first time an existing date is shown in a Review Set header, which is itself a new association.
- The ruling assigns this to the feasibility and design review. It becomes an owner decision only if that review proposes storing the exam with the date. That would be a schema change and needs separate approval.
- **Update, 2026-12-15:**
  - The feasibility note found that **no option without a schema change fully meets the safeguard**. It recommends storing the exam with the date (O5, a schema change that needs approval) and keeps reusing the active exam goal (O4) only as a fallback.
  - The browser check found that Home's countdown **already** pairs the date with the main plan's concepts, whatever the active goal (section 7).
- **Decided 2026-12-15: O5 approved in principle (product direction only, not a migration); O4 superseded. Gates in section 8.3.**

---

## 2. L7 — Progress, readiness and weakness: **APPROVED WITH CONDITIONS**

| | Record |
|---|---|
| **Ruling** | Four mutually exclusive states, calculated the same on Home, notes, collections and Progress: **Not tried** (no answered attempt); **Needs work** (latest answered attempt incorrect); **Recalled recently** (latest answered attempt correct within the existing three-day window); **Review due** (latest answered attempt correct, more than three days ago). Retire "% ready" and readiness rings; use state counts, coverage with explicit denominators, actual completed assessment scores and clear insufficient-evidence states. Keep the three-day window for v1. **Show Needs work to Free, Plus and Pro** (intentional entitlement change; separately approved implementation). Distinguish incorrect submitted answers from unanswered questions (L7.5 rules as given). Option C hybrid Progress. Fix the Progress selector. Consistent concept-based Weak Areas linked to source notes and practice. |
| **Conditions** | No new spaced-repetition or mastery algorithm. Do not present recent correctness as a prediction of passing. Wording must not imply validated mastery or optimized scheduling. Free learners can identify incorrectly answered concepts, see their note or subject, revisit the source, practise within existing allowances and understand basic progress. Paid review-timing details, higher allowances and other subscription capabilities are preserved. **No pricing, quota, package or other entitlement change.** Monetization: Free must deliver genuine learning value; no obscuring weaknesses, misrepresenting progress or withholding basic answer explanations to drive upgrades; upgrade prompts only where a real paid feature or limit is met, never mid-activity; no tier redesign. Unanswered keeps zero points and stays visible in session review and scoring. No silent rewrite of history. Viewing a plan in Progress never changes the main plan. New aggregate queries meet the database constraints. Current quotas and entitlements kept. |
| **Deferred design questions** | Exact state labels ("Recalled recently", "Review due" especially). How recency and Review due are presented. What replaces the readiness percentage visually. ~~**Within one session, a concept answered both right and wrong:** today any miss writes "incorrect"; "latest answered attempt" needs a rule for questions answered in the same session.~~ **Resolved 2026-12-15 (section 8.2): mixed right and wrong in one session = Needs work (the existing any-miss rule).** Boundary precision: today "due" begins at exactly three days (`ConceptHealthService.java:352-354`, "not after now − 3 days"), and the ruling says "more than three days". |
| **Feasibility dependencies** | **L7.5 update pathway in five writers (B1).** **Unbundling "Needs work" from review timing.** Today the needs-work flag is sent only when review timing is allowed (`ConceptHealthService.java:287-288`, set at `:107-108` from `:375-378`: Plus/Pro **and** Adaptive access). The note page checks the plan again (`private-note-detail-page-client.tsx:1194`) before rendering the chip (`:3173`), and its struggling-first sort (`:1224-1225`) is therefore paid-only in effect. `lastIncorrectAt` and `daysSinceReview` (`:287, 290`), the "concepts due" counts (`canViewConceptHealth`, `:113-116`, used at `NoteCollectionService.java:3866`) and the note-page due timing (`private-note-detail-page-client.tsx:3178-3204`) are review timing and stay paid. **Not gated today:** post-session next steps read full concept health for every plan (`ConceptHealthService.java:125`; `PostSessionNextStepService.java:135`); the Dashboard Weak Areas card is free (`dashboard/page.tsx:908-919, 982-988`). Needs-work list and per-plan state queries sized for the 0.1 CPU database. |
| **Learner testing** | Four state labels; recency wording; whether "% ready" is missed and what replaces it; Weak Areas comprehension. |
| **Placement** | `v0.186.0` Honest Progress (M3): states, readiness retirement, Needs-work entitlement change, Weak Areas, Progress page. L7.5 pathway in M3 after its feasibility analysis and B1. Selector fix in M3, or earlier in `v0.184.0` if the owner wants the defect gone sooner (it is independent). |

## 3. L8 — Main learning context and Exam Focus: **APPROVED WITH CONDITIONS**

| | Record |
|---|---|
| **Ruling** | Option B. The existing primary collection is the learner's main learning context; no new goal entity for v1. Keep automatic first-plan selection; never silently change the main plan on open, adopt or study; provide an explicit "Make this my main plan" action. Exam dates edited in context: the exam Review Set's plan header when it is the main plan; the relevant Home experience when there is no main plan; Profile read-only, linking to the editor; an optional finish-by date for non-exam plans; never two competing dates for one exam. Remove the competing Exam Focus and Study Focus editors once their necessary functions are safely represented elsewhere. The no-plan Home is a primary design case. |
| **Conditions** | Do not silently associate the user-level `exam_date` with a different exam when the main Review Set changes; the review must establish how the app confirms date relevance, preserves existing values and avoids unapproved overwrites. No new multi-exam management without separate justification. Keep existing database records; preserve the no-main-plan experience; retain learner intentions and preferences as appropriate; the exam-date editor exists before its Profile replacement is removed; no silent change of entitlements or learning context. |
| **Deferred design questions** | "Main plan" wording. The no-plan Home, including its exam-date editor. How date relevance is confirmed (B2). Which exam the no-plan Home names when only a program is known. |
| **Feasibility dependencies** | **B2**, exam-date relevance on existing records. ~~Whether the plan-page daily budget for an exam set (today from `target_completion_date`, `NoteCollectionService.java:484-507`) should read the exam date.~~ *Moot: Q2 removes automatic daily budgets (section 9.2).* A bounded inventory of Exam Focus and Study Focus readers before removal: `AuthService`, `MeController`, `UserExamGoalResolver`, `AccountDataExportService`, Dashboard goal card and banner, Progress, post-session goal nudge (package B1). |
| **Learner testing** | "Main plan" understandability; no-plan Home with exam-date editing; date confirmation when switching exam contexts. |
| **Placement** | `v0.184.0` Start and Continue (M2): main-plan header, "Make this my main plan", no-plan Home, both after B2 is designed. `v0.187.0` First Session (M4): adoption asks the date; Exam Focus and Study Focus editors leave Profile, only after the replacement editor has shipped. |

## 4. L9 — Naming and collections: **APPROVED (content-based); navigation wording PROVISIONAL**

| | Record |
|---|---|
| **Ruling** | Option B: names follow the content, not the viewer's profile. "{Exam} Review Set" for exam-oriented collections; "Study plan" for general academic and personal collections; teacher-authored lesson collections keep "Lesson plan" and existing teacher terms; a Review Set's child plans are "Subjects"; no "Goal" as the container name. Remove contradictory profile-derived labels. Keep backend entities and URLs. No "Notebook" as a formal v1 noun; notebook-like presentation stays exploratory; sharing personal collections stays post-v1 unless separately approved. Provisional navigation label **"Study plans"**, compared with "My plan" and "Plans" in testing; final label approved after visual and learner validation; avoid confusion with subscription-plan navigation. |
| **Conditions** | As above; final navigation label needs approval. |
| **Deferred design questions** | Final sidebar and mobile label; teacher naming consistency (for example, teachers viewing official sets). |
| **Feasibility dependencies** | Hard-coded strings that bypass `getCollectionLabels` and tests that pin today's nouns (package I); sweep by surface. The content-based override already exists for exam sets (`frontend/lib/collection-labels.ts:107-117`). |
| **Learner testing** | Review Set / Study plan / personal collection comprehension; navigation label comparison. Teacher naming through teacher conversations. |
| **Placement** | `v0.184.0` (M2): remove contradictory labels on the surfaces M2 redesigns. `v0.187.0` (M4): onboarding nouns. `v1.0.0`: final navigation label. |

---

## 5. What contradicts earlier documents
*Rows added after the browser check are in section 7.3.*

| Earlier statement | Where | Now |
|---|---|---|
| "Needs work = latest answer wrong", and the package's interim item wording "missed or left blank" | Blueprint W-B4; package D2 note 3, Scenario E step 3 | **Superseded by L7.1 and L7.5:** latest *answered* attempt; blanks are not evidence of misunderstanding |
| Once a learner adopts, their stored exam date "appears in the plan header automatically"; in Scenario D, LET's date "reappears if LET becomes main again" | Package C3.2, F (Scenario D) | **Contradicted by the L8 safeguard:** the date may not be silently associated with an exam; relevance must be confirmed (B2) |
| Optional after-adoption "your main plan is still X" note | Package C3.1, L8.2 | **Not in the ruling.** The ruling approves only the explicit action; the note is neither approved nor rejected |
| Exam date "edited in one place" | Blueprint W-B5 | Superseded by contextual editing (plan header, or Home with no plan; Profile read-only) |
| Nav item "My plan" opening the primary plan | Blueprint D1 | Superseded: provisional "Study plans", with "My plan" and "Plans" as test alternatives |
| "Free learners see … 'Needs work' chips" | Phase-1 audit `:498` | False in code (above); L7.3 makes it a deliberate change |
| Weakness = two misses in a row (`incorrect_streak` ≥ 2) | ROADMAP `:856` (v0.77.0); code `ConceptHealthService.java:211-217`, used by the Dashboard weak-concept focus (`DashboardService.java:469`) and plan-wide Adaptive Practice (`QuickReviewAdaptivePracticeService.java:397`) | A second definition of weakness that L7.1's single model must reconcile |
| Package D5 fallback (keep the gate, fix the free Challenge card) | Package D5, K-L7.3 | Moot: L7.3 approved |

---

## 6. Validation items and next step
*Updated by the browser check: see section 7.4. The browser inspection recommended below was run on 2026-12-15.*

| # | Item | Appropriate next step |
|---|---|---|
| 1 | "Main plan" understandability | Fable draft, then learner testing |
| 2 | Exact wording of the four states | Learner testing |
| 3 | Presentation of recency and Review due | Fable, then learner testing |
| 4 | Replacement for the readiness percentage | Fable, then learner testing |
| 5 | No-plan Home, including exam-date editing | Technical feasibility (B2) first, then Fable, then learner testing |
| 6 | Review Set / Study plan / personal collection terms | Learner testing (card sort) |
| 7 | Final sidebar and mobile label | Learner testing, then Fable visual check |
| 8 | Teacher-facing naming consistency | Teacher conversations (outside v1 learner testing) |
| 9 | Plan and Progress pages on mobile | Browser inspection on a non-production learner-role account, then Fable |
| 10 | Skipped vs incorrect answers | Technical feasibility review (B1) |
| 11 | Exam dates when switching exam contexts | Technical feasibility review (B2), then Fable for the confirmation design |

**Recommended next design-validation step (for owner authorization; not started):** a **browser inspection on a non-production stack with learner-role test accounts** of the surfaces M2 changes first: Home with and without a main plan, a multi-subject plan page, the Progress selector, mobile at about 390 px. Run **in parallel a read-only technical feasibility note on B1 and B2**. Both feed the first Fable pass on M2's main-plan header and no-plan Home, and neither needs a production write.

**Release sequence preserved:** `v0.182.0` → `v0.183.0` stabilization → `v0.184.0` Start and Continue → `v0.185.0` safe updates → `v0.186.0` Honest Progress → `v0.187.0` First Session → `v1.0.0`. Each still needs design approval, feasibility, kickoff, brief, implementation authorization and deploy approval.

---

## 7. Browser validation results (2026-12-15)

**What was run:**
- The local stack only, with five synthetic learner accounts (Free ×4, Plus ×1) on an official two-Subject CPALE set and a degree plan.
- Quizzes were mocked. No production data, paid call or email.
- Full evidence: `docs/claude-findings/2026-12-15-v1-browser-validation-results.md` (check numbers in brackets below).
- The test learners stay in the local database for reuse (owner, 2026-12-15).
- **This is observation, not authorization.**

### 7.1 Per ruling
**L7: Progress, readiness and weakness**

| Area | Result |
|---|---|
| One calculation everywhere (L7.1) | **Not met today, confirmed:** |
| | • "Not started" includes concepts answered only wrongly, on every readiness line and on Free concept chips [5, 7] |
| | • Plus shows "Needs work" and "Not started" on the same concept [7] |
| | • "Due" means two things: Home 71, plan and Progress 5 [5] |
| | • Subject and set totals merge concepts by name across notes (**D2**) |
| Retire "% ready" (L7.2) | **Supported:** the percentage is on every surface, reads 0% without recent evidence, and 6%, 9% and 3% with it [5] |
| Needs work for Free (L7.3) | **Confirmed hidden.** Free sees wrongly answered concepts as "Not started", which misrepresents progress [7] |
| Blank vs wrong (L7.5) | **Confirmed:** |
| | • A blank-only concept is written as incorrect (streak 1) [12] |
| | • Weak Areas lists a never-answered concept at 0% [6] |
| | • The session review does show "No answer selected" [12] |
| | • **New:** the Challenge score counts answered questions only (**D1**) |
| Progress selector (L7.6) | **Confirmed:** choosing another plan drops the multi-subject main plan until a reload [1] |
| | • A non-main multi-subject plan is **not offered** in Progress at all ("reads empty" was not reproducible) [2] |
| | • Main and other plans get different cards (Goal vs Overall readiness) [2] |
| | • The multi-subject main plan gets no per-Subject breakdown [11] |
| Weak Areas (L7.7) | **Confirmed:** |
| | • every "0%" row draws a 6% bar [6] |
| | • the card reads Challenge results only and ignores concept-record "needs work" (empty for a learner with 6 such concepts) [6] |
| Unclear | Blank handling in Quick Review, Adaptive, Long Exam, Interview and Board Exam scoring (not run). State wording comprehension (learner testing) |

**L8: Main learning context**

| Area | Result |
|---|---|
| Automatic first plan; never silently change | **Confirmed working:** the first adoption became main; a second adoption did not change it [§1] |
| No silent date association | **On the no-plan Home: met.** The date is unnamed and the CPALE goal suggestion asks explicitly [9] |
| | **In the set header: no date shown** [10] |
| | **New, against the safeguard:** Home's countdown pairs the user-level date with the main plan's concepts ("71 concepts due … your exam in 89 days") even when the active goal is another exam (LET) [10] |
| | A matching goal and a mismatched goal look identical [10a], which confirms B2 |
| Continue | An unfinished Quick Review was not offered as "continue" on Home or the set page (text check only) [§5] |
| No-plan Home | At 390 px: the Free-plan upsell comes first and the first study action is below the fold [11]. A "create your first note" banner shows to learners who already have 8 notes with Study Packs [9] |
| Unclear | "Main plan" understandability (learner testing) |

**L9: Naming**

| Area | Result |
|---|---|
| Profile-derived nouns | **Confirmed:** |
| | • "Review Set" throughout a Software Engineering plan for an Exam Reviewer [4] |
| | • "← Review Set" on Progress [4] |
| | • "Start this Goal" [9] |
| | • "GOAL READINESS" for any main plan, including a non-exam one [2] |
| | • "CPALE Subject Plans" where the ruling says "Subjects" [3] |
| | • the raw lower-case slug "cpale review set" [3] |
| Back links | Subject pages use the parent set's name: **not** profile-derived there [4] |
| Library | **Confirmed:** the set chip returns no notes, and Subjects are not offered as chips [8] |
| Navigation | Sidebar "Review Sets". The 390 px bottom bar is Dashboard · Library · Review Sets · Explore, with **no Progress** [4, 11] |

### 7.2 New findings (not in the package)
1. **The Home countdown pairs the exam date with the main plan's concepts** even when the active goal is a different exam. This is against the L8 no-silent-association safeguard, on Home rather than in the plan header. It affects M2's exam-date design together with B2.
2. **"71 concepts due" on Home against "5 due"** on the plan and Progress:
   - 71 = all key concepts minus the recently recalled ones, so never-tried and wrong ones count as "due";
   - the 5 counts only concepts last correct more than 3 days ago.
3. **The disabled whole-set "Start Challenge Quiz" gives a false reason** ("Generate a Study Pack for at least one note") on a set where every note has one. The same page shows the raw slug ("cpale").
4. **A Free learner sees wrongly answered concepts as "Not started"**, the label for never-tried concepts.
5. **Blank-only concepts are listed as weak**: as a top Weak Area at 0%, and in the session's "weak concepts flagged".
6. **The 6% bar**: every 0% Weak Areas row shows a visible bar.
7. **At 390 px:**
   - Progress grows to **506 px** wide when a plan's Subject rows show (long subject name next to a fixed-width status);
   - **no Progress entry** in the bottom bar;
   - **no per-Subject breakdown** in Progress for the multi-subject main plan;
   - on the **no-plan Home, the first study action is below the fold**.
8. **The Challenge score counts answered questions only**, and **concept states are merged by name across notes**. These are new material decisions: D1 and D2 below.

### 7.3 Additions to "what contradicts earlier documents"
| Earlier statement | Where | Now |
|---|---|---|
| A non-main multi-subject plan opened by URL "reads empty" | Package B3 | Not reproducible. Progress takes no plan from the URL, and that plan is **not offered** at all; its own page shows full readiness. The defect is "not listed" |
| "← Review Set" back link over a non-exam plan | Package B3 | Reproduced on **Progress**; Subject pages use the parent's name |
| "Unanswered keeps zero points and stays visible in session review **and scoring**" | L7 conditions (section 2) | Today the Challenge score counts answered questions only, by documented rule (`docs/features/challenge-quiz.md:339`) → **D1** |
| Feasibility note A1: the breakdown "feeds the score"; blanks keep zero points in the score | Feasibility note | Wrong for Challenge; corrected in that file |
| One calculation for the four states (L7.1); concept records are per learner × Study Pack × concept (`uq_concept_health_user_study_pack_concept`) | L7 ruling; package B4 | Subject and set readouts merge by concept **name** across notes, so the note and the Subject disagree → **D2** |
| Quick Review start "unverified" for LLM use | Feasibility note B3 | Settled: no LLM call |

### 7.4 Validation list updates (section 6)
*Items 2, 5, 11, 12 and 13 are further updated by the final rulings (section 8).*
| # | Item | Change |
|---|---|---|
| 1 | "Main plan" understandability | Baseline captured: "PRIMARY", "Primary Review Set", auto-selection works. **Next step unchanged:** Fable, then learner testing |
| 2 | Wording of the four states | Today's labels contradict each other ("Not started" for wrong answers; "Needs work" + "Not started"). **Wording waits on D2** (and L7.5), because the states are not yet calculated one way |
| 5 | No-plan Home, with exam-date editing | Baseline captured (date unnamed, explicit goal suggestion, upsell first, action below the fold at 390, stale welcome banner). **Still waits on the B2 choice (O5 vs O4)** for the date editor, and must decide what Home's countdown shows |
| 9 | Plan and Progress on mobile | **Browser inspection DONE.** Defects found (506 px overflow, no Progress in the bottom bar, no per-Subject rows for the multi-subject main plan). **Next:** Fable |
| 11 | Exam dates when switching exam contexts | The set header never shows the date; Home's countdown uses it for the main plan regardless of goal; goals are ignored. **B2 confirmed. Next:** owner choice O5 vs O4, then Fable confirmation design |
| 12 | **New:** how assessment scores treat unanswered questions | **D1** (owner) |
| 13 | **New:** how concept states roll up across notes | **D2** (owner) |

### 7.5 New Product Owner decisions (not decided here)
*Decided 2026-12-15: D1 = C, D2 = B (section 8). The options below are kept as history.*

#### D1: How a Challenge or Board Exam score treats unanswered questions
**Facts:**
- Today the headline score counts **answered questions only**, by design: `challenge-quiz.md:339`, with in-quiz copy "Score is based on answered questions" (`:357`); code at `ChallengeQuizService.java:3149-3157`.
- A 12-question quiz with 4 right, 4 wrong and 4 blank stores and lists "**50% (4/8)**, Fair". The same review page's stats block says "Total questions 12 · **33%** · Needs Improvement".
- L7 says unanswered questions keep zero points and stay visible in session review **and scoring**.
- Board Exam probably shares this path (same service; not run). The other modes were not checked.

| Option | For | Against |
|---|---|---|
| A. Keep answered-only | No change; matches today's "finish anytime" promise | Inflates the score; two numbers on one page; contradicts L7's condition; misleading on an exam simulation |
| B. Count every question (blank = 0) as the one score | One honest number; matches L7 and real exam scoring | Lower scores for learners who stop early; the "finish anytime" copy and the feature doc change; old sessions stay as stored (no rewrite), so history mixes two rules unless labelled |
| C. B as the headline, plus a labelled secondary line, e.g. "4 of 8 answered correct · 4 unanswered" | Honest headline, and keeps the information learners use | Slightly more UI; the label must be clear |

**Recommendation: C, applied to new sessions only.** No rewrite of stored scores, with a dated note in the feature doc. Check the other modes before the M3 brief.

#### D2: How concept states roll up when the same concept name appears in several notes
**Facts:**
- Concept records are kept per learner × Study Pack × concept (unique key `uq_concept_health_user_study_pack_concept`).
- Subject and set readouts merge by **name** across notes. In the test, 76 key concepts became 70 (33 + 37, distinct within each Subject).
- "Debits", wrong in one note and right yesterday in another, reads "Needs work" (Plus) or "Not started" (Free) on its note but **mastered** at Subject level.
- L7.1 requires one consistent calculation everywhere.
- Same-name concepts can also be different ideas in different notes (for example "Liquidity", "Balance Sheet").

| Option | For | Against |
|---|---|---|
| A. Keep merging by name, no conflict rule (today) | No change | Note and Subject disagree; unrelated same-name concepts merge; breaks L7.1 |
| B. **Never merge by name in v1:** every state and count is per note × concept, and Subject, set and Home totals are sums of note-level states | Consistent with the note page by construction; matches the record key; simplest rule to explain and query; fits L7's "linked to source notes" | Totals are larger (76 not 70); a concept can appear twice in a needs-work list, though each entry names its note |
| C. Merge by name with a conflict rule (latest answered attempt wins, or worst state wins) | One row per concept name | The note view must merge too or still disagree; wrong merges across contexts; more design and query work on a 0.1-CPU database |
| D. Merge by a curated canonical concept id | Correct merges | Needs a schema change and curation; not v1 |

**Recommendation: B for v1.** Revisit merging only with curated concept ids after v1.

### 7.6 Effect on blocking items and the next step
*Superseded by section 8.6 where they differ.*
- **B1:** resolved for scope (owner, 2026-12-15).
- **B2:** still open. It is now an owner choice between O5 (schema change, recommended) and O4 (fallback), plus what Home's countdown shows. **This blocks the exam-date part of the M2 Fable pass** (plan-header date and no-plan Home editor).
- **The rest of M2's Fable pass can start:** main-plan header, "Make this my main plan", no-plan Home layout, plus the Progress selector if you move it into M2 (section 2). It should use the 390 px findings and copy defects above.
- **D1 and D2 do not block M2.** They **block the M3 (Honest Progress) brief** and the state-wording learner test (item 2).

---

## 8. Final Product Owner rulings (2026-12-15)

Recorded as given. **Not authorized:** implementation, migration, database write, brief, Fable or Codex work, roadmap or release change, entitlement or pricing change, paid evaluation, production configuration change or deploy. **`v0.182.0` stays the active priority** (the 2027-01-14 model retirement). The Product UX queue and the closure summary are in `docs/claude-plans/2026-12-15-v1-product-ux-design-queue-and-closure.md`.

### 8.1 D1: Option C approved (Challenge and Board Exam, new sessions only)
- **Primary score = all questions, with unanswered questions scoring zero.** Example: 4 correct, 4 incorrect, 4 unanswered → **33% (4/12)**.
- Show a breakdown: Correct / Incorrect / Unanswered. Answered-question accuracy may appear **only as a secondary, clearly labelled** statistic.
- **New sessions only.** Stored scores are not rewritten. Old and new scores must not be compared misleadingly. A safe way to mark legacy-scored sessions is a feasibility item.
- **Early finish stays**, with its effect on the score made clear. The planned product contract is to be updated; the contract files are outside this record and need an owner-approved edit (closure file, section 4).
- **Other modes are not changed.** *(Superseded for Long Exam by Q1, section 9.1; Quick Review, Adaptive and Interview remain unchanged.)* Inspected in code, observation only:

| Mode | Denominator today | Code |
|---|---|---|
| Challenge | Answered questions once any answer exists | `ChallengeQuizService.java:1513`, `:3149-3157` |
| Board Exam | **Same path, answered only.** `EXAM_MODES.md:125` already says "full question count (unanswered = wrong)", so code and the locked contract disagree today; D1 moves the code to the contract | single `computeStatistics` call, no mode branch (`:1513`, `:3101-3157`) |
| Long Exam | Answered questions, while the stored total is the full quiz size | `LongExamService.java:846-849`, `:497` |
| Adaptive Practice | All questions (blank = 0) | `QuickReviewAdaptivePracticeService.java:787-797` |
| Interview Practice | All questions | `InterviewPracticeService.java:549` |
| Quick Review | The total the client reports, which is the quiz length | `QuickReviewSessionService.java:360-362`; `quick-review/page.tsx:452, 747` |

- **What "all questions" means for progressive Challenge:** the client reports its loaded quiz length (`challenge-quiz-results.ts:64`; `challenge-quiz/page.tsx:1467-1477`). In normal client use, the server's trim of trailing unanswered questions beyond that count removes only questions generated but not yet delivered (`ChallengeQuizService.java:1493-1506`). So "all questions" = **questions delivered to the learner**, and the 4/12 example holds as worded. **The server does not enforce this.** It trims to whatever count the client sends, so a lowered count could drop delivered questions and shrink the denominator. Bounding the trim is a **condition the M3 brief must carry** (closure file T2c). The ruling itself can be met. *(Replaced by Q1 condition 5: a server-authoritative denominator, section 9.1.)*
- **Scoring and diagnosis stay separate.** L7.5 stands: blank-only concepts create no incorrect ConceptHealth record; no historical rewrite; the B1 accepted limitation remains.

### 8.2 D2: Option B approved
- **No merging by name in v1.** State is identified per Study Pack (note) × concept, matching the record key. Subject, Review Set and learner-level counts aggregate these instances with **one calculation everywhere**.
- No canonical-concept schema. Repeated names show their source context. Larger totals are acceptable, and **no label may imply they are unique concepts.**
- **Mixed right and wrong answers in one session = Needs work** (the existing any-miss rule; resolves the section 2 deferred question). No new algorithm.
- Feasibility item: concept text is matched two ways today, case-insensitively (`ProgressReportService.java:589-600`) and exact after trimming (`ConceptHealthService.java:387-393`). Per-instance counting needs one rule.

### 8.3 B2: O5 approved in principle (product direction, not a migration)
- An exam ↔ date association is created **only by learner confirmation**. Existing dates stay **unassociated** and are never inferred from the program or the active exam goal. **O4 (reuse the active goal) is superseded**, not kept as a fallback.
- Changing the main plan never reassigns the date. No record is overwritten without learner action. No multi-exam management. Non-exam plans keep the finish-by date.
- **Before any implementation (all open):**
  1. propose the smallest data model;
  2. explain migration and rollback;
  3. preserve existing dates;
  4. verify the main-plan change and the no-plan case;
  5. identify compatibility with exam goals and onboarding;
  6. obtain the owner's **separate approval**.
- Product UX designs the confirmation flows: an existing date with no exam, a new adoption, switching exam set, the no-plan Home, edit and remove. No repeated prompts.
- **Consequence to state plainly:** once built, every existing date (133 learner accounts [R]) starts unconfirmed. Learners who see the countdown today lose its exam-specific information until they confirm. Today the countdown renders only for the Board Exam profile type, and only when due concepts are above zero (`DashboardService.java:305, 324`).

### 8.4 Home countdown: approved with conditions
- Never combine one exam's date with another exam's data.
- **Confirmed and matching exam:** countdown plus scoped information using the L7 states; the main action stays prominent.
- **Unconfirmed:** no exam-specific readiness or pacing; offer confirmation.
- **Mismatch** (for example a LET date with a CPALE main plan): do not combine; guidance is scoped to CPALE; the LET date is preserved.
- **No main plan:** may show the confirmed date plus an adoption suggestion. A suggestion is not an adoption.
- **Remove the automatic "study ~X/day" pacing** (`dashboard/page.tsx:711`) unless it is separately validated and approved.
- **Code fact (refines 7.2 finding 1):** the countdown is built only for the Board Exam profile type and counts due concepts across **all the learner's own Study Packs**, not only the main plan (`DashboardService.java:302-336`, packs at `:313`). It can therefore combine one exam's date with another exam's data today.
- ~~**Not ruled:** whether the removal also covers the plan page's daily budget from a finish-by date.~~ **Ruled by Q2 (section 9.2):** the plan page is covered too.

### 8.5 Unchanged and status
- **L7, L8 and L9 stand as recorded in sections 2–4.** The owner's restatement matches them.
- **L3:** the interim curation rule is prepared, uncommitted, in `CLAUDE.md`, `docs/gpt-contexts/REVIEW_SET_SHAPING_CONTEXT.md` and `docs/curriculum/README.md`. It is clarified by Q3 (section 9.3).
- **L12a:** approved, pending; not investigated or tested.
- **Gates kept:**
  - Each v1 item still needs design approval, feasibility, kickoff, brief, implementation authorization and deploy approval.
  - Needs work for Free is a separately approved implementation.
  - No quota, pricing or entitlement change.
  - O5's schema needs separate approval.

### 8.6 Effect on blocking
- **B1:** resolved (unchanged).
- **B2:** direction decided. Exam-date **implementation** stays blocked by the section 8.3 gates. Product UX may **design** the confirmation flows now (any Fable pass needs separate approval).
- **D1, D2:** decided, so they no longer block the M3 brief or the state-wording test. The M3 brief still waits on:
  - the owner-approved contract edits;
  - the server-authoritative denominator (9.1);
  - the L7.5 feasibility analysis;
  - the legacy-score marker;
  - sizing of the D2 aggregate queries on the 0.1 CPU database.

---

## 9. Closure rulings Q1–Q3 (2026-12-15)

The same non-authorization applies as in section 8. These are **approved future contracts, not shipped behaviour**: feature docs and product contracts keep describing deployed behaviour until the implementing release ships (checklist in the closure file). The v1 product-decision round is closed.

### 9.1 Q1: Long Exam joins exam-style scoring (APPROVED)
- **For new Challenge, Board Exam and Long Exam sessions, the primary score = correct ÷ questions assigned to the session.** Unanswered questions score zero.
  - Example: a 50-question Long Exam with 24 correct, 6 incorrect and 20 unanswered scores **48% (24/50)**.
  - Results show the correct, incorrect and unanswered counts. Answered-question accuracy appears only as a secondary, labelled statistic.
- **Conditions:**
  - new sessions only; no rewrite of past scores; legacy scores marked;
  - early finish kept, with its scoring consequence explained;
  - **the denominator comes from the server-side session question set**, never from a client count or a shortened completion payload;
  - Quick Review, Adaptive and Interview are unchanged pending separate evaluation;
  - scoring stays separate from ConceptHealth: L7.5 applies to new writes, and no historical record is rewritten.
- **Code check of the denominator condition (read-only):**

| Mode | Who decides the question set today | Gap to the ruling |
|---|---|---|
| Long Exam | **Server.** The request carries only `durationSeconds` (`LongExamCompleteRequest`); quiz and selections come from session state (`LongExamService.java:479-486`); the stored total is `quiz.size()` (`:497`) | Only the formula: correct ÷ answered (`:846-849`). When generation returns fewer questions than expected (`markShortExam`, `:811-816`), the assigned set is the shorter quiz, so the denominator is the assigned count, not `expectedQuestionCount` (reading applied; the owner may override) |
| Board Exam | **Server.** Fixed set; the trim applies to Challenge only (`ChallengeQuizService.java:1493`) | Formula is answered-only (`:3149-3157`), against `EXAM_MODES.md:125`. Client counts reach the score only through the empty-quiz fallback (`:3110-3122`) |
| Challenge | **Client.** The client's `totalQuestions` drives the trim (`ChallengeQuizCompleteRequest`; `:1493-1506`) | **Condition 5 is not met today.** The server's quiz can hold questions it generated but never delivered (inferred from the claim-release path, `releaseUnappendedClaims`, `:1506`; `generateMoreQuestions` not read), so the server must record delivery itself before the quiz size can be the denominator. This is one engineering gate, not a contradiction |

- Product UX later designs the result presentation, the wording, the early-finish explanation and the legacy distinction. No Fable task is authorized.

### 9.2 Q2: Automatic daily pacing removed from the proposed v1 experience (APPROVED)
- **Covers Home's exam countdown and the plan page.**
- **Removed:**
  - automatic "study X per day" quotas computed as remaining concepts ÷ remaining days;
  - "on track" and "behind schedule" claims;
  - concept counts presented as study-time estimates;
  - pacing that mixes exams, plans or concepts.
- **Kept:** confirmed exam dates, optional finish-by dates, accurate calendar countdowns, evidence-based progress, coverage with clear denominators, and next actions. A countdown is a calendar fact, not a readiness prediction.
- **Conditions:**
  - `exam_date` and `target_completion_date` stay stored, and their meaning does not change without approval;
  - no substitute pacing algorithm and no AI-generated schedule;
  - the main action stays prominent;
  - Product UX designs the presentation.
- **Deployed surfaces this covers** (unchanged until implemented):
  - Home: `examPacingPlan` (`DashboardService.java:302-336`; copy "study ~N/day to stay on track", `dashboard/page.tsx:711`).
  - Plan page: `weeksRemaining`, `conceptsRemaining`, `todaysConceptBudget` and the weekly schedule derived from `targetCompletionDate` and `study_days_per_week` (`NoteCollectionService.java:484-507`; `docs/features/collections.md:188-244`).
  - Curator-written study-strategy text is not an automatic quota and is outside Q2.

### 9.3 Q3: Removing notes from published Subjects (APPROVED WITH SAFEGUARDS)
- **Allowed** through the publication workflow:
  - adding notes;
  - safe non-structural edits;
  - renaming a Subject while keeping its identity;
  - reordering where the update behaviour is understood;
  - **removing a source note's placement** from a published Subject, while adopters' copies stay intact.
- **Conditions for that removal:**
  - it removes only the source placement;
  - adopters' copies, sessions, ConceptHealth, Study Packs and history stay intact;
  - adopters may keep their copies;
  - the update accurately shows the note as retired or removed;
  - the curator knows learners may still study it;
  - the Subject Plan itself is not reorganized or detached.
- **Still prohibited:**
  - deleting a published Subject Plan with adopters;
  - unpublishing or detaching what adopters depend on;
  - delete-and-recreate;
  - splitting or merging Subjects;
  - moving notes between published Subjects while adopters cannot apply moves;
  - rebuilds that strand source identities;
  - destructive deletion of shared source notes without a separately reviewed safety procedure.
- **Placement removal is not source-note deletion.** The application keeps the operations separate:

| Operation | Code | Source side | Adopters |
|---|---|---|---|
| **Remove placement** ("Remove from Subject", Builder) | `removeItem`, `NoteCollectionService.java:1722-1749`; Builder `study-plan-builder-page-client.tsx:2089, 2369` | Deletes only the item row. Note, Study Pack, sessions and ConceptHealth are untouched. Visible at once, not held for "Publish update" | Copies are separate notes with their own Study Packs (`NoteService.java:394, 403, 427`; adoption `NoteCollectionService.java:2161`). The update check reports `RETIRED` and never applies it (`:2633-2646`). Copy, sessions and ConceptHealth are kept. Learners see "{note} was retired from the Official Review Set" in the update panel (`collection-detail-page-client.tsx:700-701, 781-782`) |
| **Delete the source note** (note page Delete) | `NoteService.deleteById`, `:501-509` | Deletes the note and its Study Pack. The owner's sessions and ConceptHealth on that pack cascade (`V4`, `V66`). The placement disappears from **every** collection holding the note (`V72:16`) | Copies, packs, sessions and ConceptHealth survive. But `copied_from_note_id` and `source_note_id` become null (`V21:36`, `V19:51`), so the copy drops out of the update check (`:2451`, `:2963-2968`) with **no `RETIRED` report**. Destructive and silent: prohibited without the safety procedure |
| **Delete a collection** | `NoteCollectionService.delete`, `:1564-1581` | Items cascade (`V72:15`); child Subjects become standalone (`V83`) | `source_plan_id` has no foreign key (`V76:4`), so adopted Subjects point at a deleted source and are reported `RETIRED` (`:2652-2671`). This is the 74/136 mechanism |

- **Safety conditions still open.** These operations do **not** count as permitted until a separate safety review:
  1. **The Builder's drag between Subjects** is a remove plus an add (`study-plan-builder-page-client.tsx:2337-2338`). That makes it a move, reported `MOVED` and never applied, so it is **prohibited** on published Subjects with adopters.
  2. **Removing a placement while the note stays in another Subject of the same set** is reported as `MOVED … Another Subject Plan` (`:2637-2644`), not `RETIRED`. It cannot be told apart from a move.
- The ordinary case (a note placed in one Subject of the set, removed with "Remove from Subject") meets conditions 1–6 as far as the code shows.
- The rule text in the three curation files carries this, uncommitted.

### 9.4 Effect
- **Gates replaced:**
  - "bound the Challenge trim" becomes **a server-authoritative denominator for all three modes**; Challenge needs a server-side record of which questions were delivered;
  - the pacing question is closed (Q2);
  - the note-removal question is closed (Q3), apart from the two safety-review cases.
- Everything else in sections 1–8 stands.

## 10. Owner rulings on L14, L5 and L12 (recorded 2026-12-16; planning only)

The owner approved all three **as recommended in the v1 blueprint (section L)**. They set direction; they authorize no implementation, brief, kickoff, roadmap edit or deploy.

- **L14, November plans: APPROVED.**
  - Study Plan Discovery Phase 0 (publication boundary) sits inside the `v0.183.0` stabilization release.
  - Phase 1a (card wording) is folded into M4 "First Session".
  - Phases 2a/2b (public collection page) are an optional v1 preview or post-v1.
  - The exam-pool proposal (Workstreams B and C) is revisited after `v0.182.0`; their separate Product UX approvals stand.
  - SEO and cost-measurement owner-side reads and measurements may run at any time; their code phases are post-v1.
- **L5, recovery for the 74 affected copies: APPROVED as (c).**
  - The learner confirms a restructure; each note is placed by its exact source; it is offered, never automatic.
  - "Add N new topics" stays available meanwhile, with honest wording.
  - The curator's subject order is a separate opt-in.
  - The curator-recorded supersession fallback is built only if replaced notes are found.
  - The 144 notes whose source is no longer in the set go to one clearly labelled subject in the learner's copy and are never deleted.
  - Milestone order is unchanged: M2 (Start and Continue) before M1 (updates); re-run Q4 before M1 is dated.
- **L12, guardian-consent wording and age threshold: APPROVED as recommended.**
  - Start option A now: counsel supplies the wording and the age threshold, to land in `v0.183.0`.
  - If that wording is not ready when `v0.183.0` freezes its scope, take option B: hide the guardian-consent path until it is.
  - The placeholder text must not remain visible to learners in either case. How many learners use that path was not checked.

**Not yet ruled (deliberately deferred to their milestone briefs):** L10 (onboarding), L11 (note-editing rule; the scoring half is answered), L15 (retention emails). L13 (non-production validation) was effectively performed by the 2026-12-15 local check and was not formally ruled.

**Pending, not decided here:** the `ROADMAP.md` edit and the missing Backlog Index rows for the eight v1 planning and findings files (including the stale rows 634, 654, 655 and 668) need the owner's explicit approval and go through the Release Manager, with milestones marked "proposed, gated" and no dates.
