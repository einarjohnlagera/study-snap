# NoteLib v1.0.0 — Product UX Design Queue and Planning Closure (2026-12-15)

**Status: the v1 product-decision round is CLOSED.**
- **Nothing here authorizes** implementation, a migration, a database write, a brief, Fable or Codex work, a roadmap or release change, an entitlement or pricing change, a paid evaluation, a configuration change or a deploy.
- Each item below needs its own later approval.
- **Authoritative source for every ruling:** `docs/claude-plans/2026-12-15-v1-l7-l8-l9-product-owner-decision-record.md` (sections 8 and 9). This file only queues the remaining work.
- **`v0.182.0` is the active priority.**

---

## 1. Rulings (pointer only)
- L7, L8, L9 (decision record sections 2–4).
- **D1 + Q1:** exam-style scoring, all assigned questions, for new Challenge, Board Exam and Long Exam sessions.
- **D2:** per-note concept states.
- **B2:** O5 in principle, with six gates.
- **Home countdown + Q2:** confirmed exam only; no automatic daily pacing on Home or the plan page.
- **L3 + Q3:** curation rule, with safe placement removal.
- **L12a:** approved, pending.

## 2. Product UX queue (design only; Fable needs separate approval)
Settled decisions are in the decision record. Each line lists only what is left to design.

| # | Priority | Left to design | Learner test |
|---|---|---|---|
| P1 | Main-plan Home and Review Set workspace | Header, main action, Continue (an unfinished Quick Review is not offered today), multi-subject workspace, previous/next, the false disabled-Challenge reason | "Main plan" comprehension |
| P2 | No-plan Home and exam-date confirmation | The five flows (existing date with no exam, adoption, switching set, no-plan Home, edit/remove) with no repeated prompts; how an unconfirmed date and a calendar countdown read; study action above the fold at 390 px; stale first-note banner | No-plan Home; confirmation when switching |
| P3 | Progress state wording | Labels, recency, what replaces "% ready", repeated concept names with their source, totals that do not imply unique concepts, one meaning of "due" | Four-state terms |
| P4 | Free-tier progress and upgrade moments | Where the paid review-timing boundary shows; legitimate upgrade moments; the Free whole-set offer with no quota change | Free comprehension |
| P5 | Score presentation | Primary score with the correct/incorrect/unanswered breakdown, the secondary accuracy label, the early-finish explanation, legacy-score marking, Board Exam and Long Exam reports | Understanding scores and unanswered questions |
| P6 | Names and navigation label | "Study plans" vs "My plan" vs "Plans", kept apart from subscription plans; replacements for the profile-derived strings found | Card sort; label comparison |
| P7 | Mobile | Progress at 506 px on a 390 px screen; Progress in the bottom bar; per-Subject rows for the main plan | After design |

## 3. Engineering feasibility (no implementation authorized)
| # | Item | Key facts |
|---|---|---|
| E1 | Exam ↔ date association | The six O5 gates (decision record 8.3). All 133 existing dates start unconfirmed |
| E2 | New-answer-only ConceptHealth (L7.5) | Five writers (record B1) |
| E3 | **Server-authoritative exam denominator** | Long Exam and Board Exam already use a server-side set; only the formula changes. **Challenge** trims on the client's count (`ChallengeQuizService.java:1493-1506`), so the server needs its own record of delivered questions. Plus a legacy-score marker with no rewrite (record 9.1) |
| E4 | Per-note concept aggregation (D2) | One concept-text matching rule (`ProgressReportService.java:589-600` vs `ConceptHealthService.java:387-393`) |
| E5 | Bounded Progress and Needs-work queries | One bounded query per view, measured on the 0.1 CPU database. Unbundle Needs work from the timing gate (`ConceptHealthService.java:287-288`) |
| E6 | Pacing removal (Q2) | Home `examPacingPlan` (`DashboardService.java:302-336`) and the plan-page budget (`NoteCollectionService.java:484-507`). The stored dates stay |
| E7 | Curation safety review (Q3) | Two cases stay unpermitted until it runs: the Builder's drag between Subjects, and removing a placement while the note stays in another Subject of the same set (record 9.3) |

## 4. Future documentation checklist
These files describe **deployed** behaviour and stay as they are until the implementing release ships. Each must then be revised in that release, swept by surface.

| When it ships | Files |
|---|---|
| Exam-style scoring (D1 + Q1) | `docs/features/challenge-quiz.md:339, 345, 357, 366, 484`; `docs/product/EXAM_MODES.md:80` (Challenge), `:125` (Board Exam: the doc already says full count, the code does not), plus a new Long Exam scoring line (no doc states Long Exam's denominator today); `docs/product/SPEC.md:1088`; `docs/product/ROADMAP.md:634` ("the score is unaffected"); Long Exam and Board Exam result-screen copy |
| Pacing removal (Q2) | `docs/features/collections.md:168-244` (`todaysConceptBudget`, `weeksRemaining`, `conceptsRemaining`, weekly schedule, Today's focus budget); `docs/features/dashboard.md:104` (`examPacingPlan`); any screen that collects `study_days_per_week`, whose only consumer is the budget. Curator-written study-strategy text is out of scope |
| Per-note states, L7 states, naming | Feature docs for progress, collections and dashboard, and the copy modules, at the M3 and M2 releases |

**Owner-approved edits needed now** (outside this task's allowlist):
- `docs/product/ROADMAP.md:668` names delete-and-recreate as the only route to add terms to live Official sets, which contradicts L3.
- ROADMAP has **no Backlog Index row** for any of the v1 planning files: the blueprint, the decision package, the feasibility note, the decision record, this file, the browser findings, and the two 2026-12-13 findings. Kickoff step 8 requires one row per file.

## 5. Final open gates
1. Product UX design for P1–P7 (Fable only with separate approval).
2. Engineering feasibility E1–E7.
3. Learner validation: "main plan", the four states, navigation labels, the no-plan Home, and score and unanswered understanding.
4. The O5 data model and migration need separate owner approval.
5. L12a: approved, pending; not investigated.
6. Each v1 release still needs kickoff, brief, implementation authorization and deploy approval.

## 6. Return to v0.182.0
`v0.182.0` (Remaining Interactive LLM Migration) remains the active engineering priority. Its migration controls, open decisions, evaluation plan and the 2027-01-14 model retirement are unchanged by this closure.
