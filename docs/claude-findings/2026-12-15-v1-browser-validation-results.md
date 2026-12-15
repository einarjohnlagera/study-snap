# NoteLib v1 — Local Browser Validation Results (Part B)

**Date:** 2026-12-15 · **Status:** results of the owner-approved Part B run of `docs/claude-plans/2026-12-15-v1-l7-l8-feasibility-and-browser-check-plan.md`. **Local stack only.** It records observations and authorizes no implementation, brief, entitlement change, production access or deploy.
**Stack:** the launching session started the local stack with plan section B1 applied as process variables:
- backend `http://localhost:8085/api`;
- frontend dev server `http://localhost:3000`;
- local Postgres in container `notelib-postgres` (host port 5435, database `study_snap`, schema `V156`).

This session did not start, stop or restart any server. It called only `localhost:3000` and `localhost:8085`, and read no `.env` file.

**Correction to the plan:** the local NoteLib database is on **port 5435** (`notelib-postgres`), not 5433 as plan section B said; 5433 belongs to a different project. This session touched no other container.
**Evidence directory:** `/private/tmp/claude-501/s/698617421590/scratchpad/browser-check/` (seed, scripts, logs, screenshots). Screenshots are named `<check>-<persona>-<width>-<theme>.png`.

---

## 1. Seed (plan B3)
**Route and record:**
- Every write went through `docker exec notelib-postgres psql -U ss_user -d study_snap -c "…"`, via `run-sql.js`, which passes each section of `seed.sql` verbatim as the `-c` argument.
- Every statement is in `seed.sql`, which also holds the reversal.
- Existing local users were not altered.

**Personas:** five new accounts on `@example.invalid`.
- All have role `USER`, profile `BOARD_EXAM`, level `BOARD_EXAM_REVIEW` and program Accountancy, with email verified and onboarding plus product onboarding completed.
- All use the password hash from the owner's `htpasswd` command.
- `review_commitment_prompted_at` was set so that prompt does not cover the screens. That is a deviation from a real new learner, stated here.

| Persona | Plan | Context |
|---|---|---|
| P1 | Free | Main plan: CPALE set. Exam date 2027-03-14. No exam goal |
| P2 | **Plus** (local subscription, ends now + 30 days) | Same as P1 |
| P3 | Free | No plan. Exam date 2027-03-14. No exam goal |
| P4 | Free | CPALE set as main plan, plus the degree plan. No exam date |
| P5 | Free | CPALE set as main plan. Exam date 2027-03-14. Active exam goal **LET**, a different exam |

**Content, reusing existing notes and Study Packs:**
- An official **CPALE Review (local check)** set:
  - PUBLIC, top-level, owned by the existing local ADMIN account;
  - `BOARD_EXAM_REVIEW` with Accountancy, which resolves to slug `cpale` (`CollectionExamGoalResolver.java:44-48`);
  - two published Subjects, Fundamentals of Accounting and Financial Reporting, each holding 4 existing PUBLIC notes that have Study Packs.
- A non-exam **Software Engineering Essentials (local check)** plan with 3 existing notes.
- The personas adopt through the real API (section 3).

**Adoption and states (after the safety check):**
- P1, P2, P4 and P5 adopted the CPALE set through `POST /collections/{id}/adopt-goal`, and P4 adopted the degree plan through `POST /collections/{id}/adopt` (`adopt.js`).
- All four jobs `COMPLETED` with 2 Subjects, and 8 notes and 8 Study Packs were copied per persona (P4: 11).
- **The first adopted plan became the main plan automatically. Adopting the second plan (P4) did not change it.** That matches L8's "keep automatic first-plan selection; never silently change".
- Concept states were seeded on three CPALE Study Packs per persona, plus one degree pack for P4 (seed section 2).
  - Per CPALE persona: 6 Needs work (one with streak 2), 5 Recalled recently and 5 Review due.
  - P4: 7, 7 and 6.
  - All other concepts have no row (Not tried).

**Unfinished sessions for P1, created through the API:**
- A mocked Challenge Quiz started in 84 ms with 12 mock questions (`IN_PROGRESS`). It has a 450 s timer, so the server forfeits it later.
- An untimed Quick Review.

**Settles an unverified plan item:** Quick Review start makes **no LLM call**. It returned `IN_PROGRESS` with its quiz in 30 ms while the LLM was unreachable.

## 2. Safety: fail-fast check (plan B2)
**PASS.**
- Ran Study Pack generation (not mocked) on a throwaway local note owned by P3 (`failfast.js`; note `4b0a44a5-…`).
- `POST /notes/{id}/generate` returned within 31 ms.
- The note was `FAILED` with `generation_failure_code = LLM_UNAVAILABLE`, **24 ms** after it was enqueued (local DB read).
- No Study Pack row was created, no time was spent and nothing succeeded.
- **Limit:** this session cannot read the backend log, so the exception class (connection refused to the unroutable base URL) is inferred from the 24 ms failure and the code, not observed.
- Email signup was not attempted. The plan predicts it fails without a Resend key; personas were seeded instead.

**Browser-route deviation (stated plainly):**
- The cached Playwright build expects Chromium revision 1228, and neither its headless shell nor its full build is in the cache. Nothing may be downloaded.
- So the checks drive the **installed Google Chrome (159)** through the same cached Playwright library, headless, with a fresh temporary profile and background networking switched off (`harness.js`).
- **This deviates from the instruction to use the cached Chromium.** Nothing was installed or downloaded.
- Every **page** request is routed, and anything not on `localhost:3000` or `localhost:8085` is aborted.
- **Limit:** routing sees only requests made by pages. Chrome's own process traffic (component updates, safe browsing and the like) is outside it. The background-networking flags were set, but browser-level traffic was **not observed**.
- At page level, the only requests aborted across all runs were to `va.vercel-scripts.com` (Vercel Analytics) and `accounts.google.com` (the Google sign-in script). Both were attempted by the page and stopped locally. No other external page request occurred.
- **Login used the real `/auth` screen** for every persona. In dev mode the form must be filled after hydration, so the harness retries until the button enables.

---

## 3. Checks
Verdicts come from DOM text and elements (`results.json` and the `c*-result.json` files). Only a few screenshots were viewed by eye, and they are named where used.

**Width coverage:**
- DOM verdicts were read at **both** 1280 and 390 for checks 1, 6 and 7.
- For checks 2–5 and 8–10 they were read at **1280 light only**. Their 390 px and dark coverage is the check 11 screenshot set, not a DOM read.
- They were not re-run at 390, because checks 12 and 10a had already changed P1 and P5, so a re-run would compare different states.

| # | Claim | Verdict |
|---|---|---|
| 1 | Progress selector loses the multi-subject main plan | **CONFIRMED** (1280 and 390) |
| 2 | A non-main plan reads empty | **REFUTED as worded.** A non-main multi-subject plan is **not offered** in Progress at all; main and non-main plans get different cards |
| 3 | Whole-set actions disabled on the set's top page | **CONFIRMED**, with a false reason ("Generate a Study Pack…") |
| 4 | "← Review Set" as the wrong noun | **CONFIRMED on Progress**; REFUTED on Subject pages; profile noun on a non-exam plan CONFIRMED |
| 5 | "0% READY" | **CONFIRMED** without recent evidence. Separately, "71 due" on Home vs "5 due" elsewhere |
| 6 | Weak Areas 6% bar at 0% | **CONFIRMED**. A blank-only concept is listed as weak |
| 7 | Free sees no "Needs work" | **CONFIRMED.** Free shows wrong answers as "Not started"; Plus shows "Needs work" and "Not started" together |
| 8 | Library chip for a set returns no notes | **CONFIRMED**. Subjects are not offered as chips |
| 9 | No-plan Home silently names an exam for the date | **REFUTED.** The date is unnamed, and the CPALE suggestion is explicit |
| 10 | Set header shows the date under another exam's set | **REFUTED** for the header; **Home's countdown** pairs the date with the main set's concepts |
| 10a | Matching goal vs mismatched goal | Baseline: **no visible difference** |
| 11 | Plan and Progress usable at 390 | **CONFIRMED defect:** Progress overflows to 506 px when a plan's Subject rows show. Observation: no Progress in the bottom bar |
| 12 | A blank answer is written as incorrect | **CONFIRMED**. Also, by a documented rule, the Challenge score leaves blanks out of its denominator: 50% headline vs 33% completion on one page |

### Check 1: Progress selector loses the main plan (P4, 1280 and 390): **CONFIRMED**
| Step | Selected | Options listed |
|---|---|---|
| Load | CPALE Review (main) | All subjects · **CPALE Review** · Software Engineering Essentials |
| Choose Software Engineering | Software Engineering | All subjects · Software Engineering (**CPALE gone**) |
| Choose "All subjects" | All subjects | All subjects · Software Engineering (**still gone**) |
| Reload | CPALE Review | All three again |

- This is exactly the package's B3 mechanism (`plan-picker.tsx:34-38, 65-67`): the multi-subject main plan appears only as a one-off stand-in and comes back only on a remount.
- It behaves the same at 390 px.
- Evidence: `c1-p4-{1280,390}-light-{0-initial,1-degree-selected,2-all-subjects,3-after-reload}.png`.

### Check 2: A non-main plan shows empty readiness: **REFUTED as worded; the inconsistency the package describes is CONFIRMED**
- **The non-main flat plan (Software Engineering, via the selector) is not empty.** It shows "OVERALL READINESS · How ready this set is right now · 2 mastered · 1 due · 26 not started", with a 7% ring.
- The **main** plan gets a different card: "GOAL READINESS · CPALE Review (local check) readiness · 6% ready · 4/70 mastered · 5 due". That is the package's "two different cards for the same kind of thing" (B3).
- **A non-main multi-subject plan cannot be reached in Progress at all.** I made the degree plan main through the app's own `PUT /collections/{id}/primary` (204), then restored it (204).
  - The selector then listed only All subjects and Software Engineering. CPALE was **not offered**, so the "reads empty" state cannot be reached through the UI.
  - The CPALE set's **own page** as a non-main plan shows full readiness (6% · 4/70 · 5 due).
  - So the defect is "**not listed**", not "**empty**".
- **Unexpected:** with the non-exam degree plan as main, its card reads "**GOAL READINESS**".
- Evidence: `c1-p4-1280-light-1-degree-selected.png`, `c2-p4-1280-light-progress-degree-main.png`, `c2-p4-1280-light-cpale-set-nonmain.png`.

### Check 3: Whole-set actions disabled on the multi-subject top page (P1): **CONFIRMED, with a misleading reason**
- **Top page:** the only quick action is **"Start Challenge Quiz", rendered `disabled`**, with the reason "**Generate a Study Pack for at least one note to start an exam.**"
  - That reason is false: all 8 notes in the set have Study Packs, and the page itself says "8 of 8 notes practice-ready" in Explore and "4/4 notes ready" on each Subject.
  - "Practice Weak Areas Across This Plan" is absent from the top page.
- **Subject page:** "Practice Weak Areas Across This Plan" and "Start Challenge Quiz" are both enabled.
- Seen by eye in `c3-p1-1280-light-set.png`. Also `c3-p1-1280-light-subject.png`.
- **Unexpected copy on the same page:**
  - The raw slug in lower case: "Open the next **cpale** subject plan in this **cpale** review set." and "2 plans in this **cpale** review set."
  - The set page never says how many concepts need work, although 6 were seeded. Its only weakness signal is "5 due", which counts recent-correct-over-3-days, not misses.

### Check 4: "← Review Set" as the wrong noun: **CONFIRMED on Progress; REFUTED on the Subject page; profile noun on a non-exam plan CONFIRMED**
- **Progress page (P4, Software Engineering selected):** the back link reads "**← Review Set**" above a Software Engineering plan. This is the package's screenshot-3 finding, reproduced. It was seen by eye in `c1-p4-390-light-1-degree-selected.png`; the DOM check had looked only at collection pages.
- **Subject page (P1):** the back link uses the parent's name, "← CPALE Review (local check)", so it is **not** profile-derived there. The set page's back link is "← Review Sets" (the list).
- **Degree plan page (P4, profile Exam Reviewer, a Software Engineering plan):**
  - eyebrow "**REVIEW SET**"; card "**REVIEW SET READINESS**"; "Official Review Set is up to date"; back link "Review Sets";
  - 4 mentions of "Review Set" in total.
  - The profile-derived noun covers a non-exam plan, which is what L9 (content-based naming) removes.
- Sidebar for this profile: Dashboard · Review Sets · Library · Explore · Progress. The 390 px bottom bar: Dashboard · Library · Review Sets · Explore, with **no Progress**.
- Evidence: `c4-p1-1280-light-subject.png`, `c4-p4-1280-light-degree.png`.

### Check 5: "0% READY" and the readiness percentage (P1): **CONFIRMED where there is no recent correct answer**
- **Home** shows "READINESS 6% ready" for a learner who has 5 recently recalled concepts out of 70.
- **The set and each Subject** show 6%, 9% and 3%.
- **A note with no concept records** shows "**0% ready · 0/10 mastered · 0 due · 10 not started**" with a "**0% READY**" ring.
- So the percentage is shown everywhere, reads 0% without recent evidence, and stays in single digits with it. This is the package's case for retiring it (R3: recalled-recently was 0 in production).
- **Unexpected, and a numbers contradiction on the same account:**
  - Home's Exam Countdown says "**71 concepts due**", while Progress and the set page say "**5 due**".
  - 71 = all 76 key concepts across the 8 Study Packs, minus the 5 recalled recently. In other words, the countdown counts never-tried and needs-work concepts as "due" (`isDue` with a null `last_correct_at`, package B4).
  - The 5 counts only concepts last correct more than 3 days ago. The note page above says "0 due" for a note that the countdown counts as 10 due.
- Evidence: `c5-p1-1280-light-home.png`, `c5-p1-1280-light-untouched-note.png`.

### Check 6: Weak Areas bar: see section 4 (run after a Challenge Quiz was completed).

### Check 7: Free sees no "Needs work"; Plus does (same note, same seeded states): **CONFIRMED, and worse than the claim**
| Concept (seeded) | Free (P1) | Plus (P2) |
|---|---|---|
| Accounting Equation (latest wrong) | **Not started** | **Needs work** + **Not started** (both chips) |
| Double-Entry Accounting (latest wrong) | **Not started** | **Needs work** + **Not started** |
| Debits (wrong twice) | **Not started** | **Needs work** + **Not started** |
| Assets, Liabilities (correct 5 days ago) | Due | Due — 5d ago |
| Credits, Owner's Equity (correct 1 day ago) | Mastered | Mastered |
| Balance Sheet, Error Detection (no record) | Not started | Not started |

- **On Free, a concept the learner answered wrong reads "Not started"**, the same label as one never tried. That misrepresents progress and goes beyond the hidden chip in the claim.
- **On Plus, each wrong-answered concept carries two contradictory chips** at once. Seen by eye in `c7-p2-390-light-key-concepts.png`.
- **The order differs by plan:** Free lists due concepts first, Plus lists Needs work first (package: the struggling-first sort is paid-only in effect).
- **The prompts differ by plan:**
  - Free: "Review timing for 2 due concepts is available on Plus and Pro. See review timing — get Plus".
  - Plus: "You have 2 concept(s) due for review. Start Adaptive Practice".
- Readiness on both: 22% · 2/9 mastered · 2 due · **5 not started**. The 3 wrong-answered concepts are counted as "not started" (package B4: "includes concepts answered only wrongly").
- The same at 390 px. Evidence: `c7-{p1,p2}-{1280,390}-light-key-concepts.png`.

### Check 8: Library chip for a multi-subject set returns no notes (P1): **CONFIRMED**
- The plan filter sits under **More Filters**. It offers "All" and "**CPALE Review (local check)**" only. **The Subjects are not offered as plan chips.**
- Choosing the set chip gives "**No notes match these filters**", although all 8 of the learner's notes belong to its two Subjects.
- The Library's own "SUBJECTS" chips (Financial Reporting 4, Fundamentals of Accounting 4) still work, so the learner has a workaround that uses a different axis.
- Evidence: `c8-p1-1280-light-filters.png`, `c8-p1-1280-light-chip-set.png`.

### Check 9: No-plan Home: exam date and exam (P3: Free, no plan, date set, no goal): **REFUTED, no silent association**
- Exam Countdown: "**You have 89 days until your exam.**" No exam is named.
- A separate, **explicit** card asks "**SUGGESTED GOAL: CPALE** — Add Certified Public Accountant Licensure Examination (CPALE) as your active exam goal?", with "Set as my goal" and "Dismiss". It is derived from the profile program, but it asks rather than assumes.
- "Recommended Review Set: CPALE Review (local check) … **Start this Goal**". "Goal" is the container noun that L9 rules out.
- Also shown: "Welcome to NoteLib! Start by creating a note, then generate your first Study Pack." The same banner appears for P1 and P5, who each have 8 notes with Study Packs, so it ignores adopted content.
- Evidence: `c9-p3-1280-light-home.png`.

### Check 10: Exam date under a different exam's set (P5: main set CPALE, active goal LET, date set): **REFUTED for the set header; the association happens on Home instead**
- **The CPALE set header shows no exam date** (no date, countdown or "days" text). The set page is identical to P1's.
- **Home's Exam Countdown ties the user-level date to the main CPALE plan's concepts:** "**71 concepts due — study ~1/day to stay on track for your exam in 89 days.**"
  - The learner's only stated exam is LET. The pacing therefore combines the LET-intended date with CPALE's concept pool and names neither exam.
  - This is the silent association the L8 safeguard forbids, on Home rather than in the set header.
- Progress for P5 does not mention LET anywhere. It shows CPALE "Goal readiness".
- Evidence: `c10-p5-1280-light-{set,home,progress}.png`.

### Check 10a: Same persona with the goal matching the set (P5 goal switched LET → CPALE by local seed section 3): **baseline recorded**
- **Nothing on Home, the set page or Progress changes.**
  - Home text is line-for-line identical to the LET-goal state: the same "71 concepts due … your exam in 89 days".
  - Still no date in the set header.
  - Progress is unchanged.
- **The app does not read the exam goal when it shows or uses the date.** A matching goal and a mismatched goal look the same.
- This supports the feasibility note's Part A2 verdict: no existing state marks a date as confirmed for an exam.
- Evidence: `c10a-p5-1280-light-{set,home,progress}-goal-cpale.png`.

### Check 11: Plan and Progress pages at 390 px, light and dark (validation item 9): **CONFIRMED, one layout defect plus observations**
**Coverage:** 10 screens × 1280/390 × light/dark = 40 screenshots, `c11-<screen>-<persona>-<width>-<theme>.png`:
- P1: Home, set, Subject, note, Progress, Library, Review Sets list;
- P3: Home, Explore;
- P4: Progress.

Dark mode was applied on every dark run (body `rgb(3, 7, 18)`), with no light leftovers in the DOM check.

1. **Progress overflows sideways when a plan with a Subject readiness list is selected** (P4, Software Engineering).
   - The document is **506 px wide in a 390 px viewport**.
   - Every Subject readiness card is 490 px wide: the subject name sits on one row with a `shrink-0` status ("Not started", "20% ready"), and the long name "Software Engineering – Programming Paradigms" pushes it out.
   - Evidence: `c11b-progress-p4-390-light-degree.png`, `c11b-result.json`; also visible in `c1-p4-390-light-1-degree-selected.png`.
   - The main multi-subject plan's Progress view at 390 shows **only** the Goal readiness card, with **no per-Subject breakdown**, so the overflow does not appear there. That is itself a gap: the multi-subject main plan gets less detail in Progress than a flat plan does (`c11-progress-p4-390-dark.png`, seen by eye).
2. **Not a defect:** the note page's tab row (Summary · Key Concepts · Quiz · Full Notes) runs to 500 px at 390, but it is a deliberate horizontal scroller (`note-detail-tabs.tsx:34`, `overflow-x-auto`). "Full Notes" needs a swipe (`c11-note-p1-390-*.png`).
3. **Observation for validation item 9, not a confirmed defect:** the 390 px bottom bar has no Progress (Dashboard · Library · Review Sets · Explore on every screen). Progress is reachable through the menu.

**Other 390 px observations (P3 Home, seen by eye in `c11-home-p3-390-light.png`):**
- Before any study action, the first screen shows the greeting, the page header and the Free-plan "Get Plus" card.
- The first study action (Set as my goal / Start Board Exam) is more than one screen down.
- "0 / 20" in the Usage card wraps over three lines.

**Fine at 390:** the other screens (Home, set, Subject, Library, Review Sets list, Explore) showed no sideways overflow.

---

## 4. Checks that change state (run last)

### Check 12: A blank answer is recorded as incorrect (A1 baseline, P1): **CONFIRMED**
**How it was run:**
- A mocked Challenge Quiz on "Depreciation…", a Study Pack with no earlier concept records, driven through the real API (`c12.js`): start, then `start-quiz`, then `progress` with selections, then `complete`.
- All calls returned 200 and no LLM call was made.
- The quiz had 12 questions: by index, every third one answered right, the next one wrong and the next left **blank**.

| Concept's questions | concept_health written | Streak |
|---|---|---|
| Useful Life: **blank** | **incorrect** | 1 |
| Disposal of Assets: **blank** | **incorrect** | 1 |
| Financial Reporting: **blank** | **incorrect** | 1 |
| Straight-line Method: wrong + **blank** | incorrect | 1 |
| Depreciation: wrong + wrong | incorrect | 1 |
| Declining Balance: wrong | incorrect | 1 |
| Residual Value, Impairment: right | correct | 0 |
| Property Plant Equipment: right + right | correct | 0 |

- Every concept whose only questions were blank was written as **incorrect**, with the streak raised to 1. This is the behaviour that L7.5 changes for new answers.
- The **session review shows a blank question as "Incorrect · Your answer: No answer selected"**, so blanks are visible there (the L7 condition).
- Evidence: `c12-result.json`, `c12b-review-full.txt`, `c12-p1-1280-light-session-review-q3.png`.

**⚠️ The same session shows two scores, because the Challenge score leaves blanks out by a documented rule:**
| Where | What it says |
|---|---|
| Session row, completion response, Recent Sessions list, review page header | "**50% • 4/8**", "Fair" |
| Review page stats block (same page) | "Correct **4** · Total questions **12** · **33%** · Needs Improvement" |
- **This is deliberate, not a defect:** `docs/features/challenge-quiz.md:339` says "Score is based on **answered questions** … not the total questions in the session".
  - The quiz tells the learner so: "You can finish anytime. Score is based on answered questions." (`:357`).
  - The result can show a separate "Overall Completion Score" when questions are unanswered (`:366`).
- **Code:** `ChallengeQuizService.java:3149-3157`. Once any answer is selected, the denominator is the count of answered questions (`countAnsweredQuestions`, `:3186-3215`).
- **The real UI sends the same shape this run sent:** the page serializes only valid selections, so unanswered questions are never keys (`lib/quiz.ts:252-258`, used by `app/study-packs/[id]/challenge-quiz/page.tsx:1039, 1083`).
  - So the run reproduces production behaviour. This was verified by code read plus the API run; the UI itself did not drive the quiz.
- **What it means for v1:** with 4 of 12 left blank, the stored and listed score is out of 8. That sits against the L7 condition "**unanswered keeps zero points and stays visible in session review and scoring**".
  - The review keeps blanks visible.
  - The headline score, by design, does not count them.
  - It is a product decision to reconcile, not a bug to fix.
- **Correction to the feasibility note** (`docs/claude-plans/2026-12-15-v1-l7-l8-feasibility-and-browser-check-plan.md`, Part A1, "Scoring and session review"). It says the concept breakdown "also feeds the score" and that unanswered questions keep zero points in scoring. **For Challenge that is not what the code does.** Board Exam runs through the same service and probably behaves the same; that was not run.
  - The per-concept breakdown counts blanks as misses (`:3132-3146`).
  - The headline score excludes blanks from its denominator.
  - That bears directly on L7's condition that "**unanswered keeps zero points and stays visible in session review and scoring**". Today it stays visible in the review, but the stored score drops blanks from the total.
  - Whether Quick Review, Adaptive, Long Exam and Interview do the same was **not checked**.
  - This session may write only this file, so the plan file still carries the original sentence.
- **The session's "6 weak concepts flagged"** includes the three blank-only concepts.

### Check 6: The Weak Areas bar has a 6% minimum (P1, after check 12): **CONFIRMED**
| Row | Label | Bar `width` | Pixels (1280 / 390) |
|---|---|---|---|
| Depreciation | 0% | **6%** | 56 of 926 / 18 of 308 |
| Straight-line Method | 0% | **6%** | 56 / 18 |
| Useful Life (**blank only**) | 0% | **6%** | 56 / 18 |

- Every "0%" row draws a visible coloured bar (`dashboard-focus-areas-card.tsx:67`, `Math.max(6, …)`). This reproduces the package's three "0%" rows with red bars.
- **A concept the learner never answered (Useful Life) is listed as a top weak area at 0%.**
- **Two weakness models on one screen:**
  - Weak Areas lists only the three Challenge concepts.
  - It **ignores the 6 seeded Needs-work concepts** from concept records. Before this Challenge, Home showed "Finish a few Practice Quizzes to reveal the topics that need more exam prep." despite them (`probe_dashboard.txt`, `c5-p1-1280-light-home.png`). That is consistent with the package: the card's sole source is the Challenge breakdown.
- Completing one Challenge also unlocked Adaptive Practice on Home ("Practice Weak Areas").
- The same at 390 and in dark mode. Evidence: `c6-p1-{1280,390}-{light,dark}-home.png`, `c6-result.json`.

---

## 5. Other observations, and where the screens contradict earlier documents
1. **Unfinished sessions are not offered as "continue".**
   - P1 had an unfinished Quick Review and a prepared, never-started Challenge.
   - Home's "Current step" was "Review due concepts — 5 concepts are ready for another review pass · Continue Studying". The set page's "Today's focus" was the next Subject ("Pick up where you left off — you've got this.").
   - Neither named the unfinished session. Checked by text only; the note pages of those two notes were not opened.
   - Relevant to M2 Start and Continue.
2. **"Due" means two things.** Home's Exam Countdown says 71 due; Progress, set and note pages say 5 due, or 0 due for an untouched note (check 5).
3. **"Not started" includes wrong answers** on every plan's readiness line and, for Free, on the concept chips (check 7). That is the package's B4 claim, now seen on screen.
4. **False or stale prompts for adopted learners:**
   - "Welcome to NoteLib! Start by creating a note, then generate your first Study Pack." appears for learners with 8 notes that all have Study Packs.
   - The top-page Challenge says "Generate a Study Pack for at least one note" (check 3).
   - "Nice work with Financial Reporting. Come back to review it again later" appears on Home for P1 and P5 before any session existed. It is plausibly driven by the seeded recent-correct concept, so it is not counted as a defect.
5. **Lower-case slug in learner copy:** "cpale subject plan", "cpale review set" (check 3).
6. **Nouns (L9):**
   - "Review Set" across a Software Engineering plan for an Exam Reviewer (check 4);
   - "← Review Set" on Progress (check 4);
   - "Start this Goal" on the no-plan Home (check 9);
   - "GOAL READINESS" for whichever plan is main, including a non-exam one (check 2);
   - "CPALE Subject Plans" on the set page, where the record's L9 says "Subjects".
7. **Progress gives the multi-subject main plan less detail than a flat plan:** one Goal readiness card and no per-Subject rows (check 11).
8. **Automatic first-plan selection works, and a second adoption did not move the main plan** (section 1). That agrees with the package and the L8 ruling.
9. **The same concept gets different states on the note and at Subject or set level.**
   - P2's 8 Study Packs hold 76 key concepts, 66 distinct names. The set shows **70** = 33 + 37, the distinct names counted within each Subject.
   - So Subject and set readiness merge concepts **by name across notes**.
   - "**Debits**" was answered wrong in the Accounting Equation pack and right yesterday in the Debits and Credits pack. It reads "Needs work" (Plus) or "Not started" (Free) on the Accounting Equation note, but counts as **mastered** at Subject level (3 mastered = Credits, Owner's Equity, Debits).
   - "Accounting Equation" (wrong in one pack, correct 5 days ago in the other) counts as **due** at Subject level.
   - Under L7's ruling, states must be "calculated the same on Home, notes, collections and Progress", and today they are not.
   - Verified from counts on unchanged P2 data (`concept_health` grouped by `lower(concept)`); the aggregation code was not read.

**Contradictions with earlier documents:**
- **Feasibility note, Part A1** (written by this session): the statement that unanswered questions keep zero points in the score is wrong for Challenge.
  - The headline score counts answered questions only, by a documented rule (`challenge-quiz.md:339`).
  - Verified by code read (server and UI serializer) and the API-driven run. See check 12.
- **Decision package, B3 "a non-main multi-subject plan opened by URL reads empty":** not reproducible through the UI.
  - Progress takes no plan from the URL, and the non-main multi-subject plan is not offered in the selector at all.
  - Its own page shows full readiness.
  - The observable defect is "not listed", not "empty" (check 2).
- **Decision package, B3 "← Review Set" back link:** reproduced on the **Progress** page, as in its screenshot 3, but not on Subject pages, whose back link uses the parent set's name (check 4).
- **Feasibility note, unverified item "Quick Review start may call an LLM":** settled. It makes no LLM call (section 1).
- **Feasibility note, B3 plan for test accounts:** confirmed in practice. Accounts had to be seeded, and adoption copies Study Packs with no LLM.

## 6. What could not be checked, and why
- **Email signup:** not attempted (no Resend key by design). The prediction that it fails was not exercised.
- **The backend log:** not readable from this session, so the exact exception behind the fail-fast `LLM_UNAVAILABLE` is inferred.
- **The plan's Chromium build** was missing from the cache. The installed Chrome was used instead (section 2).
- **Scoring with blanks in Quick Review, Adaptive, Long Exam, Interview and Board Exam:** not run. Only Challenge was.
- **Server-side expiry forfeit of the Challenge:** not observed. The prepared Challenge stayed `IN_PROGRESS` because its timer had not started.
- **Teacher views, Explore preview detail pages and the Exam Hub:** not opened. Explore's list was captured in `c11-explore-p3-*`.
- **Anything that needs the network, an email or a paid call:** none was made.

## 7. State left in the local database
- **Personas P1–P5** and their adopted copies, concept records and sessions:
  - P1 has one completed mocked Challenge (check 12) and one unfinished Quick Review.
  - P5's active goal is now **CPALE** (seed section 3).
  - P4's main plan is back on CPALE.
- **Fixture sets** `c0ffee00-…-0100/0101/0102/0110`, owned by the existing local ADMIN account.
- **P3's failed throwaway note** `4b0a44a5-…`.
- **Reversal:** `seed.sql` section R (not run). No existing user, note or Study Pack was altered or deleted.

## 8. Test learners kept for reuse (owner instruction, 2026-12-15)
**The five test learners and their seed stay in the local database on purpose. Do not run the reversal.** To repeat the check:

**Where everything is** (`/private/tmp/claude-501/s/698617421590/scratchpad/browser-check/`):
- `seed.sql`: the sections run, the API actions taken between them, and the reversal (section R).
- `run-sql.js`: runs one section through `docker exec notelib-postgres psql -U ss_user -d study_snap -c`.
- `api.js` and `harness.js`: local-only helpers.
- `failfast.js`, `adopt.js`, `unfinished*.js`, `checks.js`, `c6.js`, `c10a.js`, `c11b.js`, `c12.js`, `c12b.js`: the steps and checks.
- **That folder is a session scratchpad and may not survive.** Copy it somewhere durable before relying on it.

**Accounts:** `p{1..5}-…@example.invalid`, all with the password `LocalCheck!234`. Database: local only, container `notelib-postgres`, port 5435.

**Before a repeat:**
- **Re-seed or shift the concept timestamps.** They are relative to the seed time: "recalled recently" turns into "due" after 3 days.
- **Expect state that differs from the first run:**
  - P1 now holds one completed Challenge (Weak Areas is no longer empty) and an unfinished Quick Review.
  - P5's active goal is CPALE, not LET. To restore the check 10 state, make `cpale` inactive and `let` active for P5.


