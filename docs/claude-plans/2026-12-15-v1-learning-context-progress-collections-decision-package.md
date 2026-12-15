# NoteLib v1.0.0 — Learning Context, Progress & Collection UX Reconciliation (L7 · L8 · L9)

**Status:** DRAFT decision package for Product Owner review — read-only design investigation. Nothing here authorizes implementation, a roadmap change, a production change, an entitlement change or a deploy.
**Author:** Feature Planner session, 2026-12-15. Companion to `docs/claude-plans/2026-12-14-v1-learning-os-strategy-and-release-blueprint.md` (not edited).

**Sources read for this package:** the v1 blueprint (as revised 2026-12-15), the Fable review and the phase-1 audit (relevant sections, through a read-only extraction pass with line citations), `docs/product/ROADMAP.md` (ratified vision 2026-08-05 at `:134-146`: *"The library is the foundation; the learning journey is the product"*; positioning at `:872`), the owner's three screenshots, and the frontend and backend code cited throughout (three read-only mapping passes, with the decisive lines re-read directly, marked [V*]).

**Revision 2026-12-15 (later the same day):** updated in place with the results of data requests R1-R4 (role `USER`, read-only, run by the launching session). Section A lists what they changed and what they did not; changed passages are marked "(R1-R4)". Counts from these queries carry the label **[R]**.

> **Superseded in part, 2026-12-15 (final owner rulings; see section 8 of `docs/claude-plans/2026-12-15-v1-l7-l8-l9-product-owner-decision-record.md`, which takes precedence):**
> - **D1:** assessment scores count all questions (blank = 0).
> - **D2:** no merging of concepts by name.
> - **B2:** the exam date is linked to an exam only when the learner confirms it (O5 in principle; no migration authorized).
> - **Home countdown:** conditional; no automatic daily pacing.
>
> Passages that now mislead carry a dated note. Nothing here authorizes a schema change.
> *Closure rulings Q1–Q3 (decision record section 9): Long Exam also scores all questions; automatic daily budgets are removed from Home and the plan page, so the items below asking whether the daily budget should read the exam date are moot.*

**Owner rulings this package builds on (not reopened):** Strategy B; the conditional staged release sequence; the interim no-delete / no-restructure curation rule; a bounded stabilization release in principle; Start and Continue before legacy collection recovery, conditionally. In the blueprint's numbering those are L1, L2, L3, L4 and L6. Only **L7, L8 and L9** are open here.

**Evidence labels**

| Label | Meaning |
|---|---|
| **[V]** | Verified in code. `file:line` given. Lines marked [V*] were re-read directly by this session for this package; the rest come from this session's read-only mapping passes, with their citations. |
| **[O]** | Seen in the owner's three screenshots (an administrator account, so its data is not a learner's). |
| **[D]** | Production count reported in the Fable review (2026-12-13/14; includes administrator, curator and test accounts; cells under 5 suppressed). |
| **[Q]** | Production count from the blueprint's queries (2026-12-15; role `USER` only). |
| **[H]** | Design hypothesis; needs testing. |
| **[P]** | This package's recommendation. Not approved. |
| **[F]** | Engineering feasibility concern for the later feasibility review. |
| **[R]** | Production count from this package's queries R1-R4 (2026-12-15; role `USER`; aggregates only; one snapshot). |

No browser was used. Nothing was run. The only thing "observed" is what the three screenshots show.

**Correction to an earlier document, found while checking code for this package:** the phase-1 audit says *"Free learners see readiness percentages and 'Needs work' chips, but not review timing"* (`docs/claude-findings/2026-12-13-current-state-product-learning-flow-audit.md:498`). **Free learners do not see "Needs work".** The server sends `isStruggling` only when review timing is allowed (`ConceptHealthService.java:287-288` [V*]), which needs Plus or Pro (`:375-378` [V*]), and the note page renders the chip only under that same check (`private-note-detail-page-client.tsx:3173` [V*]). This matters for L7 (section D5).

## A. Executive Recommendation

**The unified model [P]: a learner has one main plan — the Study Plan or Review Set they chose — with at most one date beside it; Home and the default Progress view answer for that plan; every concept is in one of four states computed the same way everywhere; and plans are named by what they contain, not by who is looking.** That gives one answer to "What am I studying?" (the main plan), one kind of evidence for "How am I doing?" (the four states, coverage and real test scores), and one place for "What next?" (Home's first block, built from the main plan's evidence).

Why this, in four findings from the code:
1. **The code already has the right core rule and hides it.** The main plan (`primary_collection_id`) changes only when the learner clicks "Set as primary" on that plan's page; viewing, practising or adopting another plan never changes it (`NoteCollectionService.java:1994-2005` [V*]; section B2). Learners are simply not told which plan Home follows, or offered the change when they would want it.
2. **The competing representations are mostly presentation.** Exam goals carry no date and no score (`V155` [V*]), are used by 17 accounts [D], and are read only by display code (B1). The exam date is a user field edited in Profile only while "Board Exam" is the profile type. The plan's target date is a second date for the same exam. None needs a new entity to resolve; all can stay in the database untouched.
3. **"Progress is confusing" has four separate causes, each verified:** "% ready" is correctness within 3 days and decays to zero by itself; a concept answered only wrongly shows as "not started"; Weak Areas reads Challenge accuracy only, counts blanks as wrong and draws a 6% bar at 0% [O]; and the Progress selector drops a multi-subject main plan after another plan is chosen (`plan-picker.tsx:34-38, 65-67` [V*]; seen in screenshots 2-3 [O]). The records needed for an honest four-state model already exist (`last_correct_at`, `last_incorrect_at`).
4. **Names follow the viewer's profile, which produces the contradictions** ("← Review Set" over a Computer Engineering plan [O]; "Start this Goal" in onboarding) — **yet the code already names exam sets by content** ("LET Review Set", `collection-labels.ts:107-117` [V*]). Extending that rule is the smallest fix.

**Recommended rulings:** **L8 — Option B** (main plan as the learning context; exam goals leave the learner UI, data kept). **L7 — Option C** (contextual progress plus a fixed, not rebuilt, Progress page; four states; no readiness percentage; the dropdown fixed). **L9 — Option B, minimal** ("{Exam} Review Set" and "Study plan"; teachers keep their nouns; "Notebook" not introduced in v1 naming; sharing stays post-v1).

**One owner ruling this package cannot make:** "Needs work" is **Plus/Pro-only today** (`ConceptHealthService.java:287-288, 375-378`; `private-note-detail-page-client.tsx:3173` [V*]; this corrects the phase-1 audit). An honest Weak Areas built on the concept record must either show that state to Free learners or take Free learners' current Weak Areas card away. Recommended: show the *state* to all plans and keep review *timing* paid — an entitlement decision for the owner (D5, K-L7.3). **R4 shows what is at stake (R1-R4):** of the 99 learners who have a needs-work concept, about 98 are on Free, so under today's gate the remediation flow would reach about one of them.

**What does not change:** no new backend entity, no URL change, no deleted data, no silent change of anyone's main plan, no quota or price change, and the blueprint's release sequence stays as it is (section L).

**Data requests R1-R4 (run 2026-12-15; queries in `/private/tmp/claude-501/s/698617421590/scratchpad/planner-data-requests-2.sql`) — what they changed and what they did not:**

| Result [R] | Changes | Does not change |
|---|---|---|
| **R1:** of 304 onboarded learner accounts, **125 have a main plan and 179 do not**. Of the 179, **60 have an exam date** (57 date only, 3 date + goal), 8 an exam goal only, 111 none of the three. Exam goals: 17 accounts in all, 6 alongside a main plan | **The no-plan Home becomes a primary design case, not a fallback** (59% of onboarded accounts). **L8.3 changes:** the exam date cannot live only in a plan header, because 60 accounts have a date and no plan; it must also be shown and editable on the no-plan Home's exam card | L8 Option B; exam goals leaving the learner UI (17 accounts, at most 6 with a main plan, matching the earlier [D] count) |
| **R2:** **4 learners** have two or more top-level plans; **none** studied outside the main plan in 90 days (sessions anchored to a plan only) | **v1 scope shrinks:** the Home "make this your main plan" offer (C3.1b) **leaves v1**; the after-adoption offer becomes optional. Only the explicit "Make this my main plan" action stays essential | The rule that the main plan changes only by the learner's action; Scenario D's behaviour, which costs nothing to define |
| **R3:** 2,614 concept records, 157 learners: **needs work 408 (99 learners)**; recalled in 3 days **0**; in 7 days 32; review due **2,206** | **L7.4 can be decided now** (keep 3 days, named): the zero reflects how few learners studied in the last 3 days, not the window, so widening it would not fix it. "Review due" holds most evidence, so its wording carries the design (J-4) | The four states; retiring "% ready", which under today's rule would read 0% for virtually everyone today; "needs work = latest answer wrong" (408 records, against 35 two-miss streaks [D]) |
| **R4:** learners with at least one needs-work concept: **about 98 Free, about 1 paid** (approximate split) | **Raises the stakes of K-L7.3:** if "needs work" stays Plus/Pro, the v1 remediation flow reaches about one learner with evidence; v1 then needs a fallback Weak Areas design for Free (D5) | The recommendation itself (show the state to all, keep timing paid); it remains the owner's entitlement ruling |

**Small counts, read accordingly:** R2's 4 learners and R4's single paid learner say "rare today", not a stable rate; one snapshot cannot show trends.

## B. Current-State Relationship Map

### B1. The records behind "what am I studying?"

| Record | Where it lives | What it is (task §3 classes) | Set by | Read by |
|---|---|---|---|---|
| **Primary collection** `users.primary_collection_id` | User; FK `ON DELETE SET NULL` (`V87` [V*]) | **Learning objective**: the learner's chosen main plan | Automatically: on first create or first adoption, **only if none exists** (`NoteCollectionService.java:1994-2005` [V*]); re-picked only when exactly one top-level collection remains (`:1970-1992` [V*]). Explicitly: "Set as primary" on a top-level plan's own page (`collection-detail-page-client.tsx:3546-3569`; `PUT /collections/{id}/primary`, `NoteCollectionService.java:955-967`) | Dashboard hero and plan section; Progress default; adaptive / challenge / quick-review companion; post-session next step (`DashboardService.java:913-918`; `PostSessionNextStepService.java:328-330`) |
| **Exam date** `users.exam_date` | User; **not tied to any collection** (`V33`) | **Optional deadline** (for an exam) | Profile → Profile Type card, **only while Board Exam is the selected type** (`profile/page.tsx:1153-1172`); onboarding; dashboard completion prompt; review-commitment prompt (`AuthService.java:394, 558-564, 581-583`) | Dashboard "Exam Countdown", Board Exam profile only (`dashboard/page.tsx:706-712, 960-965`); exam pacing, which counts due concepts across **all** packs, not the main plan (`DashboardService.java:302-329`); Profile countdown. **Not Progress** |
| **Exam goals** `user_exam_goals` | User; slug ∈ {ale, pnle, let, cpale, ce}, one active; **no date, no score** (`V155` [V*]) | **Identity/preference** ("which exam") presented as a **learning objective**; largely a **historical representation** | Profile → "Exam Focus" card (add, set active, remove) (`profile/page.tsx:1431-1463`). Adding a goal **clears** focus subjects and study goal (`UserExamGoalService.java:29-55`) | Progress "All subjects" goal header, milestones and next-study card (`ProgressReportService.java:367-389, 430-478`; `progress-report-client.tsx:349-357`); Dashboard goal card **only when there is no primary plan** (`dashboard/page.tsx:442-455, 826, 837`); goal prompt banner; post-session goal nudge (`PostSessionNextStepService.java:554-568`). Not read by Study Pack generation (readers bounded to `AuthService`, `MeController`, `UserExamGoalResolver`, `AccountDataExportService` [V*]) |
| **Study focus** `users.study_goal` (free text) / `focus_subjects` | User | **Preference** | Profile "Study Focus" card (non-teachers); mutually exclusive with exam goals (`profile/page.tsx:1331-1345, 1475-1486`) | Same readers as exam goals through `UserExamGoalResolver.java:20-29` |
| **Target completion date** `note_collections.target_completion_date` | Collection, top level only (`V88` [V*]); never copied on adoption (`NoteCollectionService.java:2229-2231, 2287-2289`) | **Optional deadline** (for a plan) | Plan Edit modal (`collection-detail-page-client.tsx:2043-2058`) | Plan page countdown, daily budget and tips (`NoteCollectionService.java:484-507`; `collection-detail-page-client.tsx:614-686`). **Not** Dashboard hero, **not** Progress |
| **Course program, learner level** | User profile / note | **Identity** (program, depth) | Onboarding, Profile "Learning Profile" card | Generation context (`StudyPackGenerationContextResolver`); exam-set naming (`CollectionExamGoalResolver.java:21-45`) |
| **Profile type** | User | **Identity** (and an entitlement input: Board Exam is shown only to Exam Reviewers) | Onboarding, Profile | Dashboard modules (`dashboard/page.tsx:120-125, 776-792, 873-1027`); collection nouns (`collection-labels.ts:45-106` [V*]); exam-action label (`exam-mode-visibility.ts:71-92`) |
| **Adopted / created collections** | `note_collections` (copies carry `source_plan_id`) | **Learning materials** | Adopt, create | Collections list (primary pinned first, `collections-page-client.tsx:245-283`); Library plan chips (top-level only, direct membership, `library/page.tsx:1417-1419`) |

**Counts behind these records [D]:** 215 Exam Reviewers (108 with a primary plan, 133 with an exam date); 81 Students (16 with a plan, none with a date); 17 accounts with an exam goal (6 with a primary plan, 7 with an exam date); 138 accounts with exactly one plan, fewer than 10 with two or three; 125 of 130 primary plans are multi-subject.

**Role `USER` only, onboarded accounts (R1, 304 accounts) [R]:**

| | No exam date, no exam goal | Exam goal only | Exam date only | Date + goal | Total |
|---|---|---|---|---|---|
| **Has a main plan** | 50 | 2 | 69 | 4 | **125** |
| **No main plan** | 111 | 8 | 57 | 3 | **179** |

So 59% of onboarded learner accounts have no main plan; 60 of those have an exam date and no plan to attach it to; 17 accounts hold an exam goal, 6 of them with a main plan. Learners with two or more top-level plans: **4** (R2).

### B2. What switching collections changes today (Scenario D, traced in code)

| Event | Primary plan | Dashboard | Exam Focus | Progress selector | Weak Areas | Next step |
|---|---|---|---|---|---|---|
| Adopt a second set while a primary exists | **Unchanged**: the new set is not offered as primary (`:1999` [V*]) | Unchanged | Unchanged | New set appears only if it has no subjects | Unchanged | Unchanged |
| Open the second plan | **Unchanged**: viewing writes nothing (`NoteCollectionService.java:370-375`) | Unchanged | Unchanged | Unchanged | Unchanged | Unchanged |
| Choose the second plan in Progress | **Unchanged**: URL only, never `setPrimary` (`progress-report-client.tsx:750-754` [V*]) | Unchanged | Unchanged | **The multi-subject primary disappears from the list** (B3) | Unchanged | Unchanged |
| Practise a note held in both plans | Unchanged | Unchanged | Unchanged | — | Updated, learner-wide | Uses the primary if it holds the note, else the most recently updated plan that does (`DashboardService.java:916-918`) |
| "Set as primary" on the second plan's page | **Changes** | Hero and plan section follow | Unchanged (user-level) | Defaults to it on next mount | Unchanged (learner-wide) | Follows |

**So the model already has one sound rule:** the main plan changes only when the learner says so. What is missing is (a) telling the learner which plan is their main one and how to change it, everywhere it matters; (b) offering the change at the moments it is likely wanted (after adopting a second set; when recent study is mostly in another plan); and (c) the other records (exam goals, exam date, target date) that compete with it.

### B3. The Progress selector defect (confirmed in code; seen in screenshots)

- The picker keeps only collections **without subjects** unless `includeParentCollections` is set (`components/collections/plan-picker.tsx:34-38` [V*]); the Progress page does not set it (`progress-report-client.tsx:763-768` [V*]).
- A selected collection that is not in that list is shown through a one-off stand-in option (`plan-picker.tsx:65-67` [V*]). The page selects the primary once per mount (`progress-report-client.tsx:605-617` [V*], guarded by `primaryDefaultResolvedRef`).
- When the learner picks another plan, the stand-in disappears and the multi-subject primary is no longer listed; "All subjects" loads the learner-wide report, not the primary (`:725, 750-754` [V*]). It returns only on a remount (inferred; not run).
- **Two different cards for the same kind of thing:** the primary gets "Goal readiness", which aggregates its subjects (`getCollectionGoal`, `:640-681` [V*]); any other plan gets "Overall readiness" from direct items only (`getPlanReadiness`, `:683-723` [V*]). A non-primary multi-subject plan opened by URL therefore reads empty, because a top-level set holds no notes directly (`NoteCollectionService.java:1603-1604`). *(Browser check 2026-12-15: "reads empty" was not reproducible. The plan is **not offered** in Progress at all; see decision record 7.3.)*
- **Seen [O]:** screenshot 2 lists LET (checked), shows "GOAL READINESS — LET Comprehensive Review readiness, 0%"; screenshot 3, after choosing Computer Engineering, lists only "All subjects" and Computer Engineering, shows "OVERALL READINESS — How ready this set is right now, 0%", and a "← Review Set" back link above a Computer Engineering plan (the account's profile noun, not the plan's).
- The fix pattern already exists: the exam hub passes `includeParentCollections` (`exam-hub-official-review-sets.tsx:146`).

### B4. The measurement records behind "how am I doing?"

| Record | Fields | Written by | Notes |
|---|---|---|---|
| `concept_health` (per learner × Study Pack × concept text) | `last_correct_at`, `last_incorrect_at`, `incorrect_streak` — **no counts, no due date** (`ConceptHealthEntity.java:15-45`) | Every mode on completion: Quick Review, Challenge and Board Exam (one path), Adaptive, Long Exam, Interview | Correct sets `last_correct_at` and resets the streak; a miss sets `last_incorrect_at` and never clears `last_correct_at` (`ConceptHealthService.java:315-324` [V*]). A concept is "correct" for a session only if every question on it was right. **Unanswered questions score as wrong** (`QuizSessionReviewUtils.java:95-98, 442-460`) |
| Completed sessions | Mode, score, completion time, collection anchor | All modes | Source of content coverage ("X of Y practised", collection page only: `NoteCollectionService.java:3676-3684`; `collection-detail-page-client.tsx:1476-1488`) and of test scores |
| Challenge session concept breakdown | Per-concept accuracy | Challenge and Board Exam | Sole source of the Dashboard Weak Areas card (`DashboardService.java:271-275` [V*]) |

**How today's states are derived** (`ConceptHealthService.java:352-354, 380-385` [V*]; `ProgressReportService.java:603-619`):

| Today's state | Rule | Problem |
|---|---|---|
| Mastered / "ready" | last correct answer within 3 days | A concept answered right 2 days ago and wrong today is still "mastered"; "% ready" = mastered ÷ concepts, so it decays to 0 by itself |
| Due | last correct older than 3 days — **or never correct** (`isDue` is true when `last_correct_at` is null) | Never-practised concepts count as "due" on Dashboard, exam pacing, the due-concepts email and Adaptive focus |
| Not started / Not practised | no correct answer ever | Includes concepts answered **only wrongly**: 395 of 2,753 concept records [D] |
| Struggling ("Needs work") | latest answer wrong (`:371-373` [V*]) | **Plus/Pro only** (see the correction above) |
| Weak Areas card | lowest 3 Challenge accuracies, all time, no floor | Unanswered counts as wrong; bar has a 6% minimum (`dashboard-focus-areas-card.tsx:67`) [O: three "0%" rows with visible red bars]; practice elsewhere never clears it; Exam Reviewers' card has no action (`dashboard/page.tsx:982-986` [V*]) |

## C. L8 — Learning Context Recommendation

### C1. Options compared

| | A — Keep Exam Focus, clarify it | B — The main plan is the learning context, with one optional date | C — A separate goal model |
|---|---|---|---|
| What the learner sees | Profile "Exam Focus" plus a main plan, each explained | "My main plan: LET Comprehensive Review · Exam 14 Mar" on Home, the plan page and Progress | A goal ("Pass LET in March") holding one or more plans |
| Fits the data | No: exam goals have no date and no score (`V155` [V*]) and are used by 17 accounts [D]; the main plan already drives Home and Progress | **Yes**: in practice the goal *is* a plan and a date (125 of 130 primary plans are whole multi-subject sets; 108 of 215 Exam Reviewers have a primary plan, 133 an exam date [D]) | No evidence learners manage goals apart from plans: fewer than 10 accounts have two or more plans [D]; only 2 of 426 had two or more exam goals (ROADMAP:642) |
| Non-exam learners | Still sees an "Exam Focus" heading only if Board Exam profile; Students get "Study Focus", a third concept | **Same model, no exam words**: plan + optional finish-by date | Adds a goal step most learners do not need |
| Backend | No change | **No new entity.** Uses `primary_collection_id`, `exam_date`, `target_completion_date` as they are | New entity, migration, switcher |
| Risk | Keeps two "goal" answers (Fable's competing-goal finding) | Exam goals leave the learner UI: the 11 or so accounts with an exam goal and no primary plan [D: 17 − 6] need a no-plan path | Complexity ahead of evidence |

**Recommendation [P]: Option B.** It is the model the code already half-implements (the main plan drives Home and Progress, and changes only on the learner's word), it covers non-exam learners without exam vocabulary, and it needs no new backend entity.

### C2. The model in one sentence
**Your learning context is your main plan — the Study Plan or Review Set you chose to focus on — with at most one date beside it: the exam date for an exam Review Set, or an optional finish-by date for any other plan.** Everything else (other plans, your library, your profile) is reachable, but Home and the default Progress view answer for the main plan.

### C3. Rules [P]

1. **Choosing the main plan.**
   - Keep today's automatic choice for the *first* plan (first adoption or first creation, `NoteCollectionService.java:1994-2005`). A learner with one plan never has to choose.
   - **Never change it by viewing, practising, or adopting.** This is today's behaviour (B2) and it is right.
   - **Offers to change (revised after R2).** Only **4** learners have two or more top-level plans, and none studied outside their main plan in 90 days [R]. So: (a) a one-line note right after adopting or creating another top-level plan ("Your main plan is still LET Comprehensive Review · Change") is **optional v1**, cheap if the adoption screen is being touched anyway; (b) the Home offer when study is mostly elsewhere is **dropped from v1** (revisit if a re-run of R2 shows multi-plan learners growing). Either offer, if built, is dismissable and never repeated after a "no". R2 counted only sessions anchored to a plan, so note-page practice is invisible to it; the decisive number is the 4-learner denominator, not the zero.
   - The existing "Set as primary" action on the plan page stays, renamed "Make this my main plan", and is also offered on each card in the plans list. Wording of what it changes, in the confirm line: "Home and Progress will follow this plan. Your other plans and progress stay as they are."
   - "Primary" leaves learner-facing copy; "main plan" replaces it [H: test the phrase in J].
2. **Dates.**
   - **Exam Review Set as main plan** (the plan resolves to an exam, `CollectionExamGoalResolver.java:21-45`): the plan header shows **"Exam date"**, stored in `users.exam_date` as today. It is set at adoption ("When is your LET exam? — Not sure yet") and edited where the exam is shown: the plan header when an exam Review Set is the main plan.
   - **Exam date with no exam plan (added after R1):** 60 onboarded accounts have an exam date and no main plan [R]. For them the no-plan Home shows an **exam card** with the date (editable there) and the suggested Review Set; because the date is stored on the learner, it appears in the plan header automatically once they adopt. Which exam the card names comes from the exam goal (3 of the 60) or, for the rest, the learner's program; whether every program maps to an exam is unverified [F].
     - *Superseded 2026-12-15 (B2):* the date does **not** appear automatically, and its exam is **never** inferred from the goal or the program. It is linked only when the learner confirms. Suggesting a Review Set from the program is still allowed.
   - Profile stops being an editor and shows the date read-only with a link to where it is edited (plan header or Home).
   - **Any other plan**: an optional **"Finish by"** date, stored in `target_completion_date` as today, edited in the plan header.
   - **An exam Review Set does not also offer "Finish by"**, so one exam never shows two dates (Fable's "two dates" finding). Existing target dates on exam sets are kept, not deleted; whether the plan-page daily budget then reads the exam date is a feasibility item [F].
   - The Dashboard exam countdown becomes "the main plan's date", shown whenever the main plan has one, instead of "Board Exam profile only" (`dashboard/page.tsx:706-712`). This widens a display, not an entitlement.
     - *Superseded 2026-12-15 (Home countdown ruling):* exam-specific information appears only for a **confirmed, matching** exam. A mismatched or unconfirmed date is never combined with the main plan's data. The automatic "study ~X/day" pacing is removed unless separately approved.
3. **Exam goals.**
   - **Leave the learner-facing interface** (Profile "Exam Focus" list, goal prompt banner, the "All subjects" goal header). **No rows deleted; no migration; tables untouched.**
   - **One remaining reader, read-only:** in the *no-main-plan* state, an active exam goal (or the learner's program) is used to suggest the matching Review Set ("You told us you're preparing for PNLE — start the PNLE Review Set").
   - Learners whose exam goal and main plan already agree lose nothing visible. Learners whose exam goal disagrees with their main plan (at most 6 accounts: R1 confirms 6 learner accounts hold both [R]) see their main plan, which is what Home already shows them today. The other 11 exam-goal accounts have no main plan; their goal feeds the no-plan suggestion, so they lose a Profile entry, not information.
   - "Study Focus" (free-text goal / focus subjects): the editing card leaves Profile with the exam-goal list, because it feeds the same resolver and the same displays. Data kept. Its readers are bounded (B1), none in generation.
4. **Profile type** stays as learner identity and as the input it already is to entitlements (Board Exam shown to Exam Reviewers only). It **stops choosing** the plan noun (L9) and the date display (rule 2).
5. **Several plans.** The plans list shows the main plan first with a "Main plan" badge (already pinned first, `collections-page-client.tsx:245-283`). Opening another plan shows it fully, with "Make this my main plan"; Home does not change. No goal switcher (blueprint W-B5).
6. **No main plan — the majority case (R1).** 179 of 304 onboarded learner accounts have no main plan [R], so this state is designed first, not as a fallback. Home shows the no-plan state (section F, Scenario F): continue with the latest note, "Organise these into a plan", and, if an exam goal or exam program is known, the suggested Review Set. Progress defaults to "All my study".

### C4. The six learner cases

| Case | Context shown | Date | Exam words? |
|---|---|---|---|
| PNLE reviewer with an exam coming up | Main plan = PNLE Review Set (adopted copy) | Exam date in the plan header and on Home | Yes, from the content |
| Computer Engineering student, no exam | Main plan = BS Computer Engineering — 1st Year | Optional "Finish by" (none set) | **No** |
| Learner organizing personal notes | Main plan = their own plan (auto-chosen as their first) or none | Optional "Finish by" | No |
| Learner with several plans (4 learner accounts [R]) | One main plan; the others in the plans list; "Make this my main plan" on each | Main plan's date only | Depends on the main plan |
| Learner with no main plan (179 of 304 [R]) | No-plan Home; Progress "All my study"; suggested set if an exam is known | Exam date on the Home exam card, editable there (60 accounts [R]) | Only if they chose an exam |
| Adopted a Review Set, now studies something else | Main plan unchanged until they use "Make this my main plan" (the Home offer was dropped from v1 after R2) | Unchanged | Unchanged |

## D. L7 — Progress and Weakness Recommendation

### D1. What can be measured honestly with existing records

| Measure | Meaning | Record that supports it | Supported? |
|---|---|---|---|
| **Content coverage** | Notes in the plan the learner has practised at least once | Completed sessions per note (`NoteCollectionService.java:3676-3684`) | **Yes**, already computed for the plan page; not shown on Progress |
| **Concepts tried** | Key concepts with any recorded answer | `concept_health` row exists | **Yes** |
| **Correct / incorrect recall** | Whether the latest answer on a concept was right or wrong | `last_correct_at` vs `last_incorrect_at` | **Yes**. Today's states ignore `last_incorrect_at` except for the paid "struggling" flag |
| **Concepts needing attention** | Latest answer wrong | Same comparison; it is exactly `isStruggling` (`ConceptHealthService.java:371-373` [V*]) | **Yes**, but **Plus/Pro-only today** (D5) |
| **Review due** | Right last time, but not in the recent window | `last_correct_at` older than the window, latest answer right | **Yes**, once never-answered concepts are taken out (today's `isDue` counts them, `:352-354` [V*]) |
| **Assessment results** | Scores on Board Exam, Long Exam, Challenge | Completed session score | **Yes**; shown in each note's session history, **not on Progress** |
| **Activity completion** | Sessions completed, days studied | Completed sessions | **Yes** |
| **Overall progress / exam readiness** | Chance of passing, or one number for "how ready" | Nothing calibrated: no item difficulty, no outcome data, a 3-day window, concept text per Study Pack | **No.** A percentage here would be invented |

**Limits of the record, which shape the rules below:** concepts are free text per Study Pack, and two services match them differently (case-insensitive merge in `ProgressReportService.java:589-600`, exact trimmed match in `ConceptHealthService.java:387-393`); some modes record raw labels such as "Uncategorized" (`ChallengeQuizService.java:128`), so lists must be limited to a pack's key concepts, as the Progress denominator already is; **an unanswered question counts as a wrong answer** (`QuizSessionReviewUtils.java:442-460`), so a skipped or timed-out question can mark a concept as needing work [F, see D2 note 3]. *Superseded 2026-12-15 (D2 ruling):* states and counts are per Study Pack × concept, never merged by name. Subject, set and Home totals aggregate those instances with one calculation, and repeated names show their source.

### D2. Concept-state vocabulary [P]

One concept is always in exactly one state, decided from its own record, the same way on every screen (note, subject, plan, Home, Progress).

| State (learner word) | Exact meaning | Rule on `concept_health` | Today's word for it |
|---|---|---|---|
| **Not tried** | No answer recorded yet | no row, or both timestamps null | "Not started" (also wrongly used for wrong-only concepts) |
| **Needs work** | Your latest answer was wrong | `last_incorrect_at` set, and later than `last_correct_at` (or no correct answer) | "Struggling" (Plus/Pro) or "Not started" (everyone else) |
| **Recalled recently** | Your latest answer was right, within the last 3 days | latest answer right, `last_correct_at` within the window | "Mastered" / counts toward "% ready" |
| **Review due** | You got it right before, but not in the last 3 days | latest answer right, `last_correct_at` older than the window | "Due" (also counted never-tried concepts) |

Notes:
1. **The window stays 3 days and is named in the UI** ("right in the last 3 days"), as the blueprint and Fable recommended; changing it would change what every existing number means. **R3 (R1-R4):** today no concept record is "recalled recently" under 3 days (0), 32 are under 7 days, and 2,206 are "review due" [R]. That zero mostly reflects how few learners studied in the last three days, not the window: a 7-day window would still leave about 1% of records in the positive state. **So the window is not the lever, and K-L7.4 is decided as recommended.** What the result does change is emphasis: for an infrequently active population, **"Review due" is where most evidence sits**, so it must read as a neutral invitation ("You got these right before — a quick review keeps them"), never as failure (J-4).

**Size of each state today (R3, one snapshot, role `USER`) [R]:** 2,614 concept records across 157 learners — needs work 408 (in 99 learners' records), recalled recently 0, review due 2,206; not tried is every key concept without a record and is not counted here. Under today's rule, "% ready" would therefore read 0% for virtually every learner right now, which supports retiring it.
2. **Precedence is "latest answer wins"**, which fixes today's case of a concept right two days ago and wrong today still showing as mastered.
3. **Unanswered questions:** "Needs work" should mean *answered wrongly*. Today a blank answer is recorded as wrong. Recording blanks differently is a change to how answers are scored, so it is the owner's product decision and a feasibility item [F]; until then, the explanation on a needs-work item says "missed or left blank". *Superseded (L7.5, B1, 2026-12-15):* for new answers, blanks are not evidence; "missed or left blank" is not the interim wording. An old blank may still show Needs work (accepted limitation).
4. **Words are a hypothesis** [H]. "Recalled recently" is the least natural of the four; alternatives to test: "Got it recently", "Remembered". "Needs work" and "Not tried" are plain. Test with learners (section J).
5. **Coverage is a separate line, not a fifth state:** "8 of 20 notes practised".

### D3. Numbers and when to show them [P]

- **Show counts, not a readiness percentage:** "12 recalled recently · 5 need work · 9 due for review · 14 not tried" with a small proportional bar *only when at least one concept has been tried*.
- **Percentages are appropriate for:** a test score the learner actually achieved ("Board Exam: 72%, 14 Mar"), and coverage when its denominator is stated alongside ("40% of notes practised — 8 of 20"). *(D1, 2026-12-15: for new Challenge and Board Exam sessions the headline score counts all questions, blank = 0. Older answered-only scores must not be set beside new ones misleadingly.)*
- **Retire "% ready"** and the readiness rings (blueprint L7 recommendation, unchanged). "Ready" survives only as the learner's own test results.
- **With too little evidence, say so and offer the start:** instead of "0% READY" (seen [O] in screenshots 2 and 3), "Nothing tried yet in BS Computer Engineering — start with *{first note}*." No empty ring, no 0%, no bar.
- **Never call untried content weak.** Only "Needs work" (an answered wrong) appears in weakness lists.

### D4. Where progress lives — options compared

| | A — One Progress hub | B — Contextual only | **C — Hybrid** |
|---|---|---|---|
| Fit with usage | 8 Progress plan views in 30 days, fewer than 5 accounts [D]: a hub-first design puts the answer where learners do not go | Puts the answer where they are, but loses the cross-plan and history view | Answer where they are, depth one click away |
| Cost | Full rebuild | Removes a page some use | Fix the page, add strips to existing pages |

**Recommendation [P]: Option C, and fix Progress rather than rebuild it** (blueprint W-B4, unchanged).
- **Note page:** each key concept with its state and when it changed (the timing detail stays Plus/Pro, D5).
- **Plan page (and each subject):** a short progress strip (coverage, counts by state) and the plan's needs-work list with actions.
- **Home:** one block for the main plan: the next step, then "N need work" or "N due for review" with the reason.
- **Progress page:** scope selector ("All my study", every plan including multi-subject ones, the main plan marked); per-subject rows; the needs-work list; test results history. Same states and words as everywhere else.

### D5. Weakness remediation — today and proposed

| Step | Today | Missing | Proposed [P] |
|---|---|---|---|
| Wrong answer → concept identified | Result screens show the concept breakdown and weak concepts (below 60%) (`ChallengeQuizService.java:3172-3175`), but only when no next-step card is returned (`challenge-quiz/page.tsx:3391, 3627`) | Lists elsewhere use other rules | One rule: needs work = latest answer wrong |
| → which note or subject | Result screen: the current note. Dashboard Weak Areas: **no note** | Weak Areas cannot say where a concept lives | Each item names its note and subject |
| → open the source | Result-screen weak concepts link to `/notes/{id}?tab=key-concepts#anchor` (`challenge-quiz/page.tsx:3398-3405`) | No link from Weak Areas or Progress | "Read" on every item, using the existing anchor |
| → targeted practice | "Practice Weak Concepts" opens Adaptive Practice for the *latest* note, not the concepts shown (`dashboard-focus-areas-card.tsx:91-100`); Exam Reviewers' card has no action (`dashboard/page.tsx:986` [V*]). No start accepts a concept list (`NoteController.java:691-701`) | A "practise these" path | v1 minimum: "Practise" per **note**, using the existing note-level Adaptive Practice, which already focuses on that pack's weak and due concepts (`QuickReviewAdaptivePracticeService.java:194-216, 1245-1270`). Cross-note "Practise these" needs a new start parameter [F]. Each start spends one Adaptive session (Free 3, Plus 10, Pro 30 a month); the button says so near the limit. No quota change |
| → updated state | Only by revisiting the note's key concepts | No "what changed" | The result screen names which concepts moved (blueprint J5), and the item leaves the list |

**The entitlement question that L7 cannot avoid.** "Needs work" is Plus/Pro-only today (correction at the top), while Free learners already see weakness in two other forms: result-screen weak concepts and the Dashboard Weak Areas card. Rebuilding Weak Areas on the concept record (blueprint W-B4) either **opens the "needs work" state to Free** or **removes Free learners' Weak Areas card**. A third way, keeping two different weakness models by plan, recreates the inconsistency L7 exists to remove.
- *Recommended, for the owner's entitlement ruling [P]:* show the **state** ("needs work") to every plan, because it is the learner's own answer record and Free already sees weak concepts on result screens; **keep review timing paid** (when it was last right or wrong, days since review, per-note "concepts due" timing). This changes what Free sees, so it is an entitlement decision, not a design detail; this package does not presume it.
- **What R4 shows (R1-R4):** of the 99 learners with at least one needs-work concept, **about 98 are on Free and about 1 is paid** (approximate split from subscription rows) [R]. Keeping the gate therefore means the v1 remediation flow (Scenario E) reaches about one learner with evidence today, and Free learners keep only result-screen weak concepts. It also means the gate is not currently showing weakness to paying learners in any number; whether it drives upgrades is unmeasured. One paid learner is too few to say anything about paid learners' behaviour.
- **If the owner keeps the gate,** M3 cannot rebuild Weak Areas on the concept record without removing Free learners' card. The fallback is to keep the current free, Challenge-based card and fix its defects (no 6% bar at 0%, blanks not counted, name the note, link to Read), with "needs work" on concept records staying Plus/Pro. That keeps two weakness models, which is the inconsistency L7 set out to remove, so it is a fallback, not a recommendation.

### D6. The Progress dropdown defect — explicit fix [P]

1. **List every top-level plan**, including multi-subject sets, with the main plan first and marked "Main plan" (the exam hub already passes `includeParentCollections`, `exam-hub-official-review-sets.tsx:146`). Subjects are shown inside the selected plan, not as separate entries.
2. **One readiness view for every multi-subject plan**, primary or not (aggregate the subjects, as `getCollectionGoal` already does for the primary), so a non-main set no longer reads empty.
3. **Choosing a plan in Progress never changes the main plan.** The header says "Viewing: BS Computer Engineering — 1st Year · Main plan: LET Comprehensive Review" with "Make this my main plan" beside it.
4. **"All my study" replaces "All subjects"** and is no longer shaped by exam goals.
5. The test that pins the current filtering as intended (`page.test.tsx:474`, per the Fable review) has to change with it.

This is a defect fix and does not depend on any L7 vocabulary decision; it can go in M2 or M3 (section L).

## E. L9 — Naming and Collection Recommendation

### E1. How nouns are chosen today [V]
- One helper, `getCollectionLabels(profileType, resolvedExamGoalSlug?)` (`frontend/lib/collection-labels.ts:102-118` [V*]): **by the viewer's profile** — Student "Study Plan / Goal / Subject Plan", Exam Reviewer "Review Set / Goal / Subject Plan", Teacher "Lesson Plan / Course / Unit / Part", Professional and Parent "Collection" — **unless the collection resolves to an exam**, in which case it is "{Exam} Review Set / {Exam} Subject Plan" for every profile (`:107-117` [V*]). **Content-based naming therefore already exists for exam sets.**
- Only three places pass the exam slug (detail page, builder, public card), so the same set reads "Start this ALE Review Set" in Explore and "Start this Goal" on the dashboard and in onboarding (`dashboard-study-plan-section.tsx:171, 361-362`).
- Anonymous visitors get Student labels (`published-plans-page-client.tsx:60`); Explore's header says "Official Review Sets" (`explore-page-client.tsx:76`) while its page metadata says "Study Plans" (`explore/page.tsx:8-11`).
- Official vs personal is not an input to naming at all.
- "Goal" names the top container in the labels and the learner's intention elsewhere (Fable). "Plan" also names the **billing tier** ("View My Plan", `components/billing/paywall-modal.tsx:380` [V*]; `PlanType`; Settings "plans").
- **Seen [O]:** "← Review Set" above a Computer Engineering plan on an Exam Reviewer account (screenshot 3); sidebar "Review Sets" for that account (screenshots 2-3).
- Routes do **not** depend on profile: `/collections`, `/collections/[id]`, `/collections/[id]/builder`, `/collections/published`, `/explore` (Explore's `review-sets` tab id is in its URL).

### E2. Options compared

| | A — By learner profile (today) | **B — By content type** | C — One universal term |
|---|---|---|---|
| Clarity | The same set has different names for different viewers and in different places [O][V] | A set has one name wherever it appears, chosen by what it is | Consistent, but a PNLE set and a personal folder look alike, losing information learners use |
| Fits the code | Current | **Extends an existing rule** (the exam override) to everything | Needs a neutral word; "Collection" is the current fallback and reads like a folder |
| Teachers | Lesson Plan | Teachers keep their own noun for their own lesson collections (sub-decision) | Teachers lose their noun |
| Cost | — | One helper's inputs change; hard-coded strings and pinned tests to update (I3) | Similar cost, less information |

**Recommendation [P]: Option B, minimal.** Name a collection by what it is, with as few kinds as possible in v1:
- **"{Exam} Review Set"** — a set whose content resolves to an exam (official, or a learner's copy). Existing resolver.
- **"Study plan"** — every other plan, official degree-year sets, their copies and personal plans alike.
- **Teacher-authored lesson collections** keep **"Lesson plan / Course / Unit / Part"** (a sub-decision; teacher workflows are outside v1's learner redesign, blueprint I). A teacher viewing an exam set already sees "LET Review Set".
- **Inside a set:** the set's own name is the heading (no "Goal" container noun); its parts are **"Subjects"** (not "Subject Plans"); "Section" stays.
- **"Notebook" is not introduced in v1 naming.** It is reserved for a notebook *presentation* if and when it ships (E4), and should be tested first (J). Naming a personal plan "Notebook" before it behaves like one would promise something the page does not do.
- **Navigation label:** one label for everyone except teachers — **"Study plans"** [H], opening the plan itself when the learner has exactly one (138 accounts have exactly one plan [D]) and the list, main plan first, when they have several. This keeps the blueprint's "My plan opens the plan" benefit without the word clash with the billing "My Plan". (If the owner prefers "My plan", the billing link should be renamed to avoid the clash.)
- **URLs and backend entities unchanged.**

### E3. What a learner sees when opening each kind [P]

| Opening | Heading and kind | Primary action | Structure | Progress |
|---|---|---|---|---|
| **1. Official PNLE Review Set** (not yet adopted) | "PNLE Review Set · Official" | "Start this Review Set" (adopt), with "You get your own copy; your progress stays yours" | **Real preview:** subjects with note counts and first topics. Today's preview is a flat list of up to five notes with subject grouping lost (`NoteCollectionService.getPublic:762-778`; card `:206-255`) | None (not yet studied) |
| **2. Adopted BS Computer Engineering — 1st Year** | "BS Computer Engineering — 1st Year · Study plan · Main plan" | **Continue at {next note}** | Subjects grouped by term (existing term grouping), each with coverage and needs-work count | Strip: coverage + state counts; needs-work list |
| **3. Personal Biology plan** | "Biology · Study plan" (no "Official", no "Adopted") | Continue at the next untried note, or "Add notes" if empty | Sections in the learner's order, acting as a table of contents | Same strip, same words |
| **4. Published set preview** (signed out) | Same as 1; "Sign in to start" keeps the intent (existing cookie, `published-plans-page-client.tsx:71-86`) | Sign in to start | Same preview | — |
| **5. Multi-subject set (top page)** | Set name; "N subjects" | Continue; **whole-set actions available here** (practice and the eligible test), which are hidden or disabled on the top page today (`collection-detail-page-client.tsx:3694, 3641, 3833-3848`, blueprint W-B2) | Subjects as chapters, expandable in place | Set-wide strip and per-subject rows |

**Same underlying model, different presentation by content kind:** official sets lead with provenance and adoption; adopted and personal plans lead with "Continue". No new entity.

### E4. Notebook-like experience — what v1 gives, what waits

| Notebook trait | Status | Placement |
|---|---|---|
| Subject / section organisation | Exists (sections in single-level plans, subjects in sets) | — |
| Table of contents | Exists in substance (the plan page's ordered sections) | Present it as one in the plan page redesign (M2) |
| Previous / next reading | **Missing**: no previous/next on note pages (`private-note-detail-page-client.tsx:498-501`); a "Next in your plan" exists only after practice (`PostSessionNextStepService.java:315-354`) | **Essential v1** (blueprint W-C, M2), and it is what makes a personal plan feel like a book |
| Study activities tied to content | Exists per note and per plan | Whole-plan actions on the top page (M2) |
| Progress within the notebook | Exists (coverage, collection page) | Same strip as every plan (M3) |
| Related notes | Missing | Post-v1 |
| Notebook presentation (reading mode, one-field creation) | Missing | **Optional v1**, unchanged from the blueprint |
| Public preview and sharing of personal plans | **Not possible**: collection pages are owner-only (`NoteCollectionService.java:372`) and only administrators publish (`NoteCollectionController.java:260-261`) | **Post-v1**, unchanged. No evidence found to move it |

### E5. Effects on each surface

| Surface | Change [P] |
|---|---|
| Sidebar | "Study plans" (teachers: "Lesson plans") replaces the profile-driven "Study Plans / Review Sets / Collections" label (`app-shell.tsx:493-498`); opens the single plan directly when there is one |
| Mobile tab bar | Same label (`mobile-bottom-tab-bar.tsx:36-41`); Progress in the tab bar stays a test-first idea (blueprint) |
| Dashboard | The main-plan header uses the plan's content noun ("LET Review Set", "Study plan"), never "Goal"; "Start this Goal" disappears |
| Collection pages | Heading = set name + content noun; back links use the parent's name; no profile-derived "← Review Set" |
| Progress | Plan names, main plan marked; no nouns derived from profile |
| Onboarding | "Start with the official {Exam} Review Set" for exam programs, "Start with an official study plan" otherwise; the hard-coded "Your official Review Set is ready" for every profile (`onboarding/page.tsx:1836`) follows content |
| Public Explore | One name per set wherever it appears; the header and metadata agree ("Official Review Sets and study plans"); visitors no longer get Student labels by default |
| Published Review Sets | Unchanged names ("LET Review Set" already content-based); preview shows subjects |
| Personal Library | Plan filter includes the notes of a set's subjects (today a multi-subject chip filters by direct membership, so it likely returns no notes — inferred, `library/page.tsx:1417-1419`; `NoteLibraryRepositoryImpl.java:366-372`); "Not in a plan" view stays optional v1 (blueprint) |

## F. Unified Learner Journey

**The chain:** *Main plan (learning context) → its subjects and notes (materials) → read, practise, test (activities) → concept states and coverage (evidence) → the next step (Home).* Every scenario below uses only that chain.

### Scenario A — Board examination (LET, exam date set)
1. Adopts LET Comprehensive Review. It is their first plan, so it becomes the main plan automatically (existing). The adoption step asks "When is your LET exam?" ("Not sure yet" allowed); the answer goes to `exam_date`.
2. **Goal shown:** "LET Comprehensive Review · LET Review Set · Exam 14 Mar (88 days)" at the top of Home, the plan page and Progress. Edited only in the plan header. Profile no longer edits it.
3. **Studies:** Home's first block, "Continue: *{subject}*, *{note}*". The set's top page has whole-set practice and the eligible test (Board Exam for Pro Exam Reviewers, per existing gates).
4. **Progress:** the plan page strip ("6 of 43 notes practised · 18 recalled recently · 4 need work · 7 due for review"); Progress shows the same per subject, plus test results.
5. **Struggles:** see Scenario E. Home switches its block to "4 need work in Professional Education — practise" when that is the most useful step.

### Scenario B — General student (Computer Engineering, no exam date)
1. Adopts BS Computer Engineering — 1st Year; it becomes the main plan. No date question, because the plan does not resolve to an exam; "Add a finish-by date" is available in the plan header and never required.
2. Header: "BS Computer Engineering — 1st Year · Study plan". **No exam word anywhere**: the noun comes from the content, and the date is "Finish by", not "Exam".
3. Same Home, same plan page, same states and words as Scenario A. **Same system, different nouns and no countdown.**

### Scenario C — Personal notebook (Biology notes)
1. Groups several Biology notes into a plan ("Biology · Study plan"). If it is their first plan, it is their main plan.
2. The plan page reads like a table of contents (their sections, in their order) with "Continue" at the next untried note and previous/next on each note (essential v1).
3. **A topic spanning several notes:** practise across the plan (exists on a single-level plan's page) or a multi-note Challenge chosen from the plan's notes (existing gates: Free 2 a month, up to 3 notes).
4. Progress strip and states are identical to an official set's. **Nothing depends on an Official Review Set.**
5. What waits: notebook presentation (optional v1) and sharing it (post-v1).

### Scenario D — Two plans (LET and BS Computer Engineering — 1st Year)
The learner adopted LET first (main plan) and later Computer Engineering.

| Moment | Dashboard | Main plan | Exam date / "Exam Focus" | Progress selector | Needs-work list (Weak Areas) | Recommended next step |
|---|---|---|---|---|---|---|
| Adopts Computer Engineering | Unchanged (LET) | **Unchanged**; optionally a one-line note "Your main plan is still LET · Change" (optional v1 after R2) | Unchanged; exam date belongs to LET | Both plans listed; LET marked "Main plan" | LET's (Home) | LET's next note |
| Opens Computer Engineering | Unchanged | Unchanged; the page offers "Make this my main plan" | Unchanged | Unchanged | Computer Engineering's own list on its page | Its page shows its own "Continue" |
| Chooses Computer Engineering in Progress | Unchanged | Unchanged ("Viewing: … · Main plan: LET") | Unchanged | **LET stays listed** (D6) | Progress shows Computer Engineering's list | Unchanged |
| Studies mostly Computer Engineering for a while | Unchanged. (A Home offer was proposed and **dropped from v1 after R2**: 4 learners have two or more plans and none studied outside the main one in 90 days [R]) | Unchanged until they use "Make this my main plan" | Unchanged | Unchanged | Home still shows LET's | Home: LET's next step |
| **Accepts** | Home follows Computer Engineering; **no exam countdown** (its date is "Finish by", if any) | **Changes** | LET's exam date is kept (not deleted) and reappears if LET becomes main again *(superseded 2026-12-15, B2: it is shown for LET only once the learner has confirmed it as LET's)* | Defaults to Computer Engineering; LET still listed | Home shows Computer Engineering's | Computer Engineering's next note |

**"Exam Focus" as a separate item no longer exists in the learner UI (L8), so it never disagrees with the main plan.** No step above changes a learner's context without their action.

### Scenario E — A learner with weak concepts
1. Answers several questions wrongly in a Quick Review or Challenge. The result screen names the concepts that need work, each linked to its note's key concept (existing link), and says what changed ("Electronegativity: needs work").
2. Back on Home: "3 need work in Chemistry 1 — *Periodic trends* (2), *Bonding* (1)". Each item names its **note and subject**.
3. **Why:** the item says "Your latest answer was wrong (missed or left blank), 12 Mar". The date is Plus/Pro review timing unless the owner rules otherwise (D5).
4. **Revisit:** "Read" opens the note at that concept (existing anchor).
5. **Practise:** "Practise" starts Adaptive Practice on that note, which already targets its weak and due concepts (existing; spends one Adaptive session, with the count shown near the limit). Cross-note "Practise these" waits on feasibility [F].
6. **See improvement:** a right answer moves the concept to "Recalled recently"; the result screen says so, and the item leaves the needs-work list. If it stays wrong after repeated practice, the item offers "Read the note" beside "Practise again" (blueprint W-C).
7. **Unattempted concepts never appear in this list.**

### Scenario F — Notes but no plan
**This is the most common state: 179 of 304 onboarded learner accounts have no main plan (R1) [R].** R1 does not say how many of them have notes; the no-notes case is the onboarding path (blueprint M4).
1. Home's first block: "Continue with *{latest note}*" (review it or quiz yourself), plus "Organise these into a plan" (creating one makes it the main plan automatically, existing behaviour).
2. If an exam is known (an existing exam goal or exam program), an **exam card**: "PNLE · 14 Mar (88 days) · Start the PNLE Review Set", with the date editable there. 60 no-plan accounts already have an exam date and 11 an exam goal [R]. This is the one remaining use of exam goals.
3. Progress defaults to "All my study": the same states per note and subject, coverage across the library, test results.
4. Needs-work list on Home covers all their notes. **Nothing requires a plan.**

## G. Proposed Information Architecture

```
Home ──────────── answers for the MAIN PLAN (or "all my study" with none)
│                 header: plan name · content noun · its one date
│                 first block: the next step (resume > needs work > due > continue)
│
Study plans ───── one plan → opens it; several → list, main plan first
│  └─ Plan page   heading · date · Continue · whole-plan actions
│       └─ Subjects (chapters) → Notes (sections) → Note page (prev/next, concepts + states)
│
Library ───────── all notes; filter by plan includes a set's subjects
Explore ───────── official Review Sets and study plans, with real previews
Progress ──────── scope: All my study | each plan (main marked) · same states · test results
Profile ───────── identity: profile type, program, level, public profile
                  (no exam goals, no study focus editor, exam date read-only with a link
                   to where it is edited: the plan header, or Home's exam card with no plan)
Settings ──────── account and app (billing "plan" lives here — distinct word from study plans)
```

| Relationship | Rule [P] |
|---|---|
| Home ↔ main plan | Home always answers for the main plan; it never follows the plan last viewed |
| Main plan ↔ exam date | The date belongs to the plan's header (exam date for exam sets, finish-by otherwise); stored where it is today |
| Exam Focus ↔ everything | Retired from the learner UI; exam goals feed only the no-plan suggestion |
| Progress ↔ Home | Same states and words; Progress adds scope choice, history and tests |
| Plan page ↔ Progress | The strip on the plan page is a summary of the Progress view for that plan; one link between them |
| Profile ↔ plans | Profile describes the learner; plans describe what they study. Profile type no longer names plans |

## G. Proposed Information Architecture

## H. Conceptual Screen Specifications

Conceptual only: order of information and the one primary action per screen. Wording is illustrative and follows `docs/product/VOICE_AND_TONE.md` in spirit; layout, components and copy are for the Fable design step.

### H1. Home (Dashboard)
1. **Main-plan header:** plan name · content noun · its date (exam countdown or finish-by), or "No main plan yet".
2. **One next step** (primary action), chosen in this order: resume an unfinished session (every profile) → needs work in the main plan → review due → continue at the next untried note. One sentence of reason ("You missed 3 in *Bonding* yesterday").
3. **Needs work** (up to 3, each with note and subject, Read · Practise) — only if any exist.
4. **Coverage line** for the main plan ("8 of 43 notes practised").
5. Secondary: other plans (one line each), recent notes. Usage and upgrade cards only near a limit (blueprint W-B3, no entitlement change).
- **Removed:** the Challenge-accuracy Weak Areas card, the exam-goal card and banner, generic tips.
- **No plan (the majority of onboarded accounts, R1):** continue with the latest note; "Organise these into a plan"; the exam card with its editable date and the suggested Review Set, if an exam is known. Designed as a first-class Home, not an empty state.

### H2. Study plan / Review Set page
1. **Heading:** name · content noun · "Main plan" badge or "Make this my main plan" · the date (editable here).
2. **Primary action:** Continue at {next note}.
3. **Whole-plan actions:** practise across the plan; the eligible test (existing gates; disabled text names the real reason).
4. **Progress strip:** coverage + state counts; link to this plan in Progress.
5. **Subjects** (sets) or **sections** (single-level), each with coverage and a needs-work count; expand in place to notes.
6. Needs-work list for the plan. Update card (adopted copies) where it is today.
- **Official, not adopted:** heading with "Official", a real preview of subjects, "Start this Review Set" as the primary action.

### H3. Personal collection (single-level study plan)
Same as H2, without "Official/Adopted" and without the update card; sections act as a table of contents; empty state "Add notes" as the primary action; previous/next on each note page. Notebook presentation is optional v1.

### H4. Progress
1. **Scope selector:** "All my study" + every plan (multi-subject included), main plan marked; header "Viewing: X · Main plan: Y".
2. **Summary for the scope:** coverage + state counts (no ring, no "% ready").
3. **Needs work** list with Read · Practise.
4. **By subject / note:** rows with the same states.
5. **Test results:** Board Exam, Long Exam, Challenge scores with dates.
6. Too little evidence: "Nothing tried yet — start with *{note}*".

### H5. Profile (and where "Exam Focus" went)
1. **Who you are:** profile type, program, learner level, public profile.
2. **Your main plan** (or "No main plan yet") and the exam date as read-only lines, linking to where they are edited — the plan header, or Home's exam card when there is no plan (no exam-goal list, no study-focus editor).
3. Account items move to Settings where the blueprint already proposes consistency changes (optional v1).
- **"Exam Focus" as a heading and editor disappears**; its content is represented by the main plan (Scenario A) or by the no-plan suggestion (Scenario F).

## I. Compatibility and Migration Risks

**Principle: presentation changes over unchanged data.** No table is dropped, no row deleted, no learner's main plan changed by a migration, and no concept history rewritten.

| Area | Risk | How the recommendation avoids it [P] |
|---|---|---|
| Existing adopted plans | Nouns change for the same set | Names are computed at display time; no data change; URLs unchanged |
| Main-plan selection | A silent switch would move a learner's Home | Never automatic beyond today's first-plan rule; changes only through "Make this my main plan" (switch offers dropped or optional after R2) |
| Exam goal records (17 accounts [D]; 17 learner accounts confirmed by R1 [R]) | Learners who set a goal see it disappear | Rows kept; used for the no-plan suggestion; for the ≤6 accounts whose goal and main plan coexist [D], the main plan is already what Home shows. A one-time note on Profile ("Your exam is now shown with your plan") is a design option [H]. The account data export still includes them (`AccountDataExportService`) |
| Exam date | Moving the editor could strand learners who set it in Profile | Same column; edited in the plan header, or on Home's exam card for the 60 accounts with a date and no plan (R1) [R]; shown read-only in Profile with a link; onboarding and adoption still set it. Profile must not stop editing until the exam card exists (M2 before M4) |
| Target dates on exam sets | Hiding "Finish by" on exam sets hides a value some set | Value kept; whether the daily budget reads the exam date instead is a feasibility item [F] |
| Progress history | New states could make history "disappear" | States are computed from the same `concept_health` timestamps; nothing is rewritten. "% ready" stops being shown, which changes what learners see — a "what changed" note for returning learners (blueprint M3) |
| Free / paid entitlements | "Needs work" is Plus/Pro today; Weak Areas is free today | **Owner ruling required** (D5); no quota, price or gate changes otherwise. Adaptive spend shown honestly |
| Profile types | Profile type stops naming plans and stops gating the date display | Still drives Board Exam visibility (an entitlement input) and dashboard defaults; Parent and Professional still fall back as today |
| Teacher workflows | Noun changes would ripple into exam builder and lesson plans | Teachers keep "Lesson plan / Course / Unit / Part" for their own collections (sub-decision K-L9.3) |
| Public links and URLs | Renaming could break links or SEO | No route changes; Explore's `review-sets` tab id stays; page metadata wording is copy only |
| Mobile navigation | A label change in the tab bar | Same tab, new label; no tab added in v1 |
| Pinned strings | Tests and hard-coded strings encode today's nouns: `collection-labels.test.ts` (21), `collections/[id]/page.test.tsx` (113), `library/page.test.tsx` (25), `onboarding/page.test.tsx` (22); strings bypassing the helper (`ask-companion-panel.tsx`, update-card copy, `onboarding/page.tsx:1836`, backend messages in `ReviewSetUpdateNotificationService.java:21-23` and `NoteCollectionService.java:147-182`) | Scope for the feasibility review and the brief; sweep by surface, not by diff (`CLAUDE.md`) |
| Database load | Per-plan needs-work lists and multi-subject readiness for any plan are new aggregate reads on a 0.1 CPU database | One bounded query per view; measured before merge (blueprint K) |
| Progress test pinning the defect | `page.test.tsx:474` asserts the current filtering (Fable) | Changes with the fix |

## I. Compatibility and Migration Risks

## J. Fable Validation Questions

"Fable" = independent design review; "Learners" = 5-8 short sessions with real learners (the blueprint's J7 method); "Browser" = a learner-role test account on a non-production stack (blueprint L13).

| # | Question | Alternatives | Who settles it |
|---|---|---|---|
| J-1 | Do learners understand "main plan", and does it beat "primary" and "focus"? | main plan · current plan · focus | Learners |
| J-2 | Nav label for plans | "Study plans" · "My plan" (with billing link renamed) · "Plans" | Learners (card sort), then Fable |
| J-3 | Content nouns | "Review Set" for exam sets, "Study plan" otherwise · a separate word for personal plans ("Notebook") · one word for all | Learners (card sort) |
| J-4 | State words | "Recalled recently" vs "Got it recently" vs "Remembered"; is "Needs work" discouraging? | Learners |
| J-5 | Is "right in the last 3 days" understood? (The window itself is decided: R3 shows the empty positive state comes from inactivity, not the window) | Wording only | Learners |
| J-6 | Do learners miss "% ready", and does a licensure reviewer read it as pass likelihood? (Fable J3, open) | Counts only · counts + bar · keep a percentage | Learners |
| J-7 | ~~Switch offer timing and wording~~ **Withdrawn after R2** (4 multi-plan learners); only the wording of "Make this my main plan" remains, covered by J-1 | — | — |
| J-8 | Plan page density on mobile (390 px): header, Continue, whole-plan actions, strip, subjects | Order and what collapses | Fable + browser |
| J-9 | Is a subjects-level preview enough to decide to start an official set? | Subjects + counts · subjects + sample notes | Learners |
| J-10 | Do learners who set an exam goal notice or mind its disappearance from Profile? | Silent · one-time note | Learners (few accounts; may be interviews) |
| J-11 | No-plan Home (the majority state, R1): is "Organise these into a plan" understood, and is the exam card with its date and suggested set welcome? | — | Learners, **priority raised by R1** |
| J-12 | Teachers keep "Lesson plan / Course / Unit / Part"? | Keep · content nouns too | Teacher conversations (out of v1 learner testing) |
| J-13 | Defects confirmed in a browser before design: Progress selector, empty non-main set readiness, top-page whole-set actions, Library chip for a set | — | Browser (blueprint M step 3) |

## K. Product Owner Decision Package

**Approving a direction here is not implementation authorization** (each milestone still needs design approval, feasibility, kickoff, brief, implementation authorization and deploy approval, as in the blueprint).

### L8 — Learning context
**Recommended ruling: Option B. The main plan is the learner's learning context, with at most one date beside it.**

| Can be decided now | Needs validation |
|---|---|
| L8.1 Main plan = existing primary collection; changes **only** by the learner's explicit action (today's rule, made visible) | "Main plan" wording (J-1) |
| L8.2 **(changed after R2)** Only the explicit "Make this my main plan" action is essential; the after-adoption note is optional v1; the Home offer is dropped from v1 (4 multi-plan learners, none studying elsewhere [R]) | — |
| L8.3 **(changed after R1)** Exam date: edited where the exam is shown — the exam Review Set's header when it is the main plan, otherwise the no-plan Home's exam card (60 accounts have a date and no plan [R]); asked at adoption; read-only in Profile; exam sets do not also offer "Finish by" | Exam card wording (J-11) |
| L8.6 **(new after R1)** The no-plan Home is designed as a primary state (179 of 304 onboarded accounts [R]) | J-11 |
| L8.4 Exam goals and the Study Focus editor leave the learner UI; **data kept**, used only for the no-plan suggestion | One-time note or silent (J-10) |
| L8.5 No new goal entity, no goal switcher | — |

*Tradeoffs:* loses Profile as the place to "declare" an exam (the plan header replaces it); keeps one stored exam date per learner, which suits the population (fewer than 10 accounts have two or more plans [D]) but would not suit a learner preparing for two exams at once (no evidence such learners exist).
*Unresolved:* whether the plan-page daily budget for an exam set reads the exam date [F]; whether every program maps to an exam for the no-plan exam card [F]; how many of the 179 no-plan accounts have notes (R1 did not ask).

### L7 — Progress, readiness, weakness
**Recommended ruling: four concept states with exact rules, latest answer wins, no readiness percentage, Option C (contextual plus a fixed Progress page).**

| Can be decided now | Needs an owner ruling (not design) | Needs validation |
|---|---|---|
| L7.1 States: Not tried · Needs work · Recalled recently · Review due, defined in D2; one rule everywhere | **L7.3 Entitlement:** show "needs work" to every plan and keep review timing paid (recommended), or keep it Plus/Pro (then the D5 fallback: keep and fix the free Challenge-based card). **R4: about 98 of the 99 learners with needs-work evidence are on Free [R]** | Words (J-4), with "Review due" wording first, since it holds most evidence (R3) |
| L7.2 Retire "% ready" and rings; counts, coverage with denominators, test scores as the only percentages; "nothing tried yet" instead of 0% | — | Window wording (J-5); whether "% ready" is missed (J-6) |
| L7.4 **(decided now after R3)** Keep the 3-day window and name it; the empty positive state reflects inactivity, not the window | — | — |
| L7.6 Progress dropdown fix (D6): list every plan, main marked, one readiness view for any multi-subject plan, choosing never changes the main plan | **L7.5 Unanswered questions:** should a blank answer count toward "needs work"? (recommended: no; a scoring change for feasibility) | — |
| L7.7 Weak Areas rebuilt on the concept record, scoped to the main plan, with note, subject, Read and Practise | — | Cross-note "Practise these" feasibility [F] |

*Tradeoffs:* losing one motivating number, versus learners trusting a number that decays to 0 in three days and cannot predict an exam result; showing "needs work" to Free changes what a tier sees (L7.3).

### L9 — Naming and collections
**Recommended ruling: Option B (by content), minimal — "{Exam} Review Set" and "Study plan"; teachers keep their nouns; no "Goal" container noun; "Subjects" inside sets; URLs and entities unchanged; "Notebook" not introduced in v1 naming.**

| Can be decided now | Needs validation |
|---|---|
| L9.1 Names follow content, not the viewer's profile (extends the existing exam override) | Card sort of nouns (J-3) |
| L9.2 Remove contradictions now: content noun everywhere a plan is named (Home, onboarding, back links), no "Goal" as a container noun, "Subjects" for a set's parts | — |
| L9.3 Teachers keep "Lesson plan / Course / Unit / Part" for their own collections | Teacher conversations (J-12) |
| L9.4 Notebook presentation optional v1; sharing personal plans post-v1 (blueprint, unchanged) | — |
| — | L9.5 Nav label "Study plans" (opens the plan when there is one) vs "My plan" (J-2) |

*Tradeoffs:* "Study plan" covers both official degree-year sets and personal folders, so official provenance must come from the "Official" marker and adoption badge rather than the noun; a third noun ("Notebook") would add precision but promises behaviour v1 may not ship.

### Cross-cutting
- **L7, L8 and L9 are consistent only together:** the main plan (L8) is what Home and the default Progress view (L7) answer for, and its content noun (L9) replaces profile-based nouns and "Exam Focus". Approving L8 without L9 keeps "← Review Set" over a Computer Engineering plan; approving L7 without L8 leaves "All subjects" shaped by exam goals.
- **Not reopened:** L1, L2, L3, L4, L6 (blueprint numbering). No new evidence here bears on them.

## L. Recommended Release Placement

Against the blueprint's sequence after its 2026-12-15 revision (M2 Start and Continue `v0.184.0` → M1 safe updates `v0.185.0` → M3 Honest Progress `v0.186.0` → M4 First Session `v0.187.0` → M5 `v1.0.0`). **Nothing here changes that sequence.** All placements apply only if the decisions in K are later approved and each release is separately authorized.

| Release | Placement [P] | Depends on |
|---|---|---|
| **`v0.184.0` — Start and Continue (M2)** | L8.1-L8.2 main-plan header on Home and the plan page, "Make this my main plan" (the after-adoption note optional; **no Home switch offer, after R2**); **L8.6 the no-plan Home as a primary state with the exam card and its editable date (after R1)**; L9.2 contradiction removal on the surfaces M2 already redesigns (Home, plan page, back links); whole-plan actions on the top page; previous/next; plan page as a table of contents | L8 and L9.1-L9.2 decided; J-13 browser confirmation; J-1 can follow (wording only) |
| `v0.185.0` — Safe updates (M1) | No L7-L9 items; the update card uses the content noun | — |
| **`v0.186.0` — Honest Progress (M3)** | L7.1-L7.2 states and numbers; L7.6 dropdown fix (or earlier in M2 if the owner wants the defect gone sooner; it is independent); L7.7 Weak Areas rebuild; Progress "All my study" without exam goals; plan strip; "what changed" note | **L7.3 entitlement ruling before the brief** (it decides between the Weak Areas rebuild and the D5 fallback, R4); L7.5; J-4 to J-6 |
| **`v0.187.0` — First Session (M4)** | Adoption asks the exam date (L8.3); exam goals and Study Focus leave Profile (L8.4), once the no-plan exam card from M2 exists to carry their one remaining use; onboarding nouns (L9); real preview of official sets (optional v1, blueprint D2) | J-2, J-3, J-9, J-10, J-11 |
| **`v1.0.0` — Learning OS Foundation (M5)** | Final nav label (L9.5); Profile read-only main-plan line; consistency pass across every surface named in E5; optional notebook presentation if a milestone has room | All J items answered; blueprint section J criteria |

**Dependency notes.** The dropdown fix and L9.2 are defect-level and could move earlier without affecting anything else. The Profile changes wait for M4 because the adoption date question and the no-plan suggestion must exist before Profile stops editing the exam date. M3 is the release that changes what numbers mean for existing learners, so it carries the "what changed" note and stays behind a server switch the owner turns on (blueprint H3).

## K. Product Owner Decision Package

## L. Recommended Release Placement
