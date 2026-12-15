# NoteLib v1.0.0 — Learning OS Foundation: Product Strategy & Release Blueprint

**Status:** DRAFT for Product Owner review — planning only. Nothing here authorizes implementation, a roadmap change, a production change, spending or a deploy.
**Author:** Feature Planner session (headless, delegated), 2026-12-14.

**Revision 2026-12-15:** updated in place with the results of the eight read-only production queries (Appendix 3). Every statement that was "pending production data" now carries the result, and section A item 6 lists what the numbers changed and what they did not.

> **⚠️ Superseded in part, 2026-12-15.** The owner's rulings on L7, L8 and L9 and the final rulings on D1, D2, B2 and the Home countdown are in `docs/claude-plans/2026-12-15-v1-l7-l8-l9-product-owner-decision-record.md` (section 8), which **takes precedence where they differ**. In short:
> - Challenge and Board Exam scores count all questions (new sessions only).
> - Concept states are never merged by name.
> - An exam date belongs to an exam only after the learner confirms it. This is approved in principle; **no schema change or migration is authorized**.
> - Home shows exam-specific information only for a confirmed, matching exam, with no automatic daily pacing.
> - The interim curation rule (L3) is prepared, uncommitted.
>
> The release sequence below is unchanged. Targeted notes mark statements that would now mislead a brief.
> *Closure rulings Q1–Q3 (decision record section 9): Long Exam also scores all questions; automatic daily pacing is removed from Home and the plan page; removing a note's placement is allowed with safeguards.*

**How to read this document.** Every factual statement carries one label:

| Label | Meaning |
|---|---|
| **[V]** | Verified in code by this session, `file:line` given. Describes what the code does, not what a screen shows. |
| **[V-F]** | Verified in code by the Fable review (`docs/claude-findings/2026-12-13-learning-os-ux-review-fable.md`) and spot-checked here where marked. |
| **[A]** | From the phase-1 audit (`docs/claude-findings/2026-12-13-current-state-product-learning-flow-audit.md`), not re-read here. |
| **[D]** | Production aggregate reported in the Fable review (read-only, 2026-12-13/14). Historical row counts, not cohorts and not usability evidence. Includes the caveats Fable stated. |
| **[O]** | Seen in one of the three Product Owner screenshots (an administrator account). |
| **[PO]** | Product Owner statement or preference given in the brief. |
| **[H]** | Learner-experience hypothesis; needs testing before it is acted on. |
| **[P]** | This blueprint's proposal. Not approved. |
| **[Q]** | Production aggregate from this blueprint's own read-only queries Q1-Q8 (Appendix 3), run 2026-12-15 by the launching session, not by this one. Role `USER` accounts only; the owner's test, curator and staff accounts are **not** excluded unless their role differs. Counts, not causes. |

Nothing in this blueprint was observed in a browser except what the three screenshots show. This session made no build, test, database read or network call; the [Q] results were run and handed over by the launching session.

## A. Executive Recommendation

**1. Yes: "v1.0.0 — Learning OS Foundation" is the right next major product milestone, but it is not the next release, and it should be reached through four or five ordinary, separately deployed releases rather than one large one.** [P]

Why it is the right milestone:
- **The evidence points at joins between existing parts, not at missing capability.** The server already builds plan-wide practice across every Subject Plan of a multi-subject set, records per-concept correct/incorrect history, and computes six "today's focus" types; the screens hide most of it [V-F, spot-checked: `collection-detail-page-client.tsx:3694` gates plan practice on `items.length > 0`, which is always false on a multi-subject top-level page; `ProgressReportService.java:603-619` returns "not practised" for a concept with misses and no correct answer]. A milestone defined around "one coherent learning system" fits that problem exactly.
- **The main path is the one most affected.** All 8 official sets are multi-subject and 125 of 130 primary plans are multi-subject [D]; 215 of ~305 onboarded accounts are Exam Reviewers [D]. The v1 work lands where nearly every learner with a plan already is.
- **The usage numbers argue for activation and return, not more features.** Of 135 adopters, 63 ever completed a session and 13 studied on two or more days [D]. Those are not cohorts and cannot show cause, but they make "start, continue and come back" a better organising goal for v1 than any new capability.

Why it must not be the next release:
- **`v0.182.0` has a hard external date.** `gpt-4.1` and `gpt-4.1-mini` stop on 2027-01-14; the release has not frozen its protocol, run its pilot or switched a route, and its own 2026-12-14 status note says the 2026-12-15 internal target will be missed and asks the owner for schedule and fallback rulings (`docs/claude-plans/2026-12-14-v0182-schedule-and-fallback-product-ux-prompt.md`). It owns the deploy calendar until its switches are made and watched. Nothing in this blueprint adds to its scope.
- **A learner-integrity problem is live and independent of the UX redesign** (Workstream A, section F). It has a cheap prevention fix that should not wait for v1 design decisions.

**2. Strategy B (targeted restructuring) is confirmed, with one refinement.** No evidence found in this session justifies a rewrite or new top-level entities. The one place where "presentation over existing data" is not enough is **adopted-set updates after a structural change**: that needs new backend behaviour, not a new screen: after the 2026-12-15 results, mainly letting a learner apply the "moved" changes the update check already computes, with explicit supersession only as a fallback (F3 P2). That is still B — it reuses the collection, copy and update machinery — but it is backend work and is sized as such (section F).

**3. A bounded stabilization release is justified** [P], placed after `v0.182.0` closes. **Its justification is prevention, not repair:** the production results show the damage already done sits with learners who are not currently studying, while new adopters keep arriving (131 first adoptions in the last 180 days [Q8]), so the next delete-and-recreate would land on active learners. Contents: a server-side guard that refuses to delete a published Subject Plan or official set that learners have adopted, designed together with the Phase 0 publication boundary, with truthful curator UI; the Board Exam Redo Missed confirmation as a separate PR; honest update-card wording (kept, but now the first item to drop if the release needs trimming); and, only if approved wording exists, the guardian-consent placeholder. **Until it ships, an interim curation rule (no code) is the control**, and it is sufficient as long as it is followed, because only the set's owning curator account can delete its Subject Plans [V: `NoteCollectionService.java:1564-1565` checks ownership].

**4. The repair of the 74 affected copies stays a v1 milestone (M1), works in place, and is less urgent and probably smaller than first proposed.** A unique index on `(owner_user_id, source_plan_id)` means a learner can hold only one copy of a given official set, so adopting it again returns the existing stale copy [V: `V76__collection_visibility_and_plan_source.sql:9-11`; `NoteCollectionService.java:1124-1129, 1151-1155`]; any repair must work in place. The results change the design: 2,878 of the 3,022 notes in stale subjects (95%) still come from notes that are in the current published set [Q2], and the update check already works out, for each such note, which current subject it now belongs to (it reports them as "moved") [V: `NoteCollectionService.java:2506-2523`]. So the repair can be **a learner-confirmed "bring my set up to date" that applies those moves note by note**, alongside the additions it already applies, with no curator-authored mapping for these copies and possibly no new table (to be confirmed by the feasibility review). No learner has added their own notes, created a subject or removed a note in an adopted official set [Q2, Q6], no session is anchored to a stale subject [Q3], and at most one copy may already have applied a split update [Q1]. None of the 72 affected learners completed a session in the last 90 days [Q4] (section F4).

**5. Proposed sequence** (section H; no dates, dependency-ordered): `v0.182.0` (unchanged) → interim curation rule now → stabilization `v0.183.0` "Safe Review Set Updates" → v1 milestones as ordinary numbered releases, each deployed and watched, **now with M2 (start and continue) before M1 (updates)** because no affected learner is currently studying [Q4] → the release that meets the acceptance criteria in section J is designated **v1.0.0**. The version number follows the evidence; no release is held back or enlarged to carry the number.

**6. What the production results (2026-12-15, Appendix 3) changed, and what they did not.**

| Area | Changed? | How |
|---|---|---|
| Stabilization release `v0.183.0` | **Contents no; rationale and priority within it, yes** | The guard plus Phase 0 stays, and so does the Redo Missed check. The honest update-card text drops to the lowest priority because no affected learner is studying [Q4] (and no update notification was clicked [Q5]). It stays only because inactivity emails keep inviting dormant learners back to Home (Q7 below); whether those recipients include the affected learners was not measured |
| Repair design (F3, F4) | **Yes** | Exact per-note placement from data the update check already computes, rather than curator-recorded subject supersession as the primary mechanism. Merging already-split copies becomes an edge case (at most 1 copy [Q1]). A new sub-decision covers the 144 notes whose source is no longer in the set [Q2] |
| Repair urgency (F5) | **Lower** | 0 of 72 affected learners completed a session in 30 or 90 days [Q4]; nothing is anchored to the stale subjects [Q3]. The repair matters when they return and for every future restructure, not for anyone studying today |
| Prevention urgency and the P0 rule text (P0, P1) | **Unchanged** | Future damage would hit active adopters: 52 of 131 recent first-time adopters completed a session within 7 days [Q8]. Splits and merges of published subjects still wait for M1; doing them in place is the procedure **after** M1, not before (F3 P0 note) |
| Milestone order | **Yes** | M2 (`v0.184.0`) before M1 (`v0.185.0`); L6 now recommends this, **on condition that P0 holds until M1 ships** |
| Acceptance criteria J1-J7 | **Only J6** | The already-split fixture stays, but as an edge case; J6 adds applying moves |
| Metrics | **Baseline added** | M-1 pre-v1 baseline: 52 of 131 (40%) [Q8], with its limits |
| Owner decisions | **L5, L6 changed; L15 added** | L1-L4 and L7-L14 unchanged |
| Email and notifications | **New observation, not a scope change** | Inactivity emails: 931 sends to 147 recipients in 30 days, and the code sets no end date. The `REVIEW_SET_UPDATE` notifications have gone unread (0 of 64). See K and L15 |

## B. Product Vision and Principles

### What v1 represents [P]

**v1 is the first version in which a learner never has to assemble the system themselves.** Today a learner can go from material to practice to feedback, but each step is a separate page with its own numbers and its own idea of what the learner is working on [V-F]. v1 makes one thing — *what I am working toward and the material I am using for it* — the thread that the dashboard, the plan page, the note page, practice results and Progress all follow.

What distinguishes v1 from NoteLib today:

| Today (verified behaviour) | v1 (proposed) |
|---|---|
| The page a learner lands on after adopting a multi-subject set has no whole-set practice, no due review and a disabled exam button with a false explanation [V-F, spot-checked] | That page is the home of the learner's study: a real next step and whole-set practice, review and test at the top |
| The dashboard hero names a step and its button opens the plan [V-F]; Exam Reviewers have no resume surface [A] | The first action on the dashboard performs the step it names, and resuming is always the first option when something is unfinished |
| "Ready %" means "answered correctly in the last 3 days" and decays on its own [A][V-F] | Progress uses named states with evidence; "ready" is not shown as a percentage unless the owner decides otherwise (decision L7) |
| A concept answered wrong and never right is shown as "not started" [V] | Not tried, needs work, recalled recently and due again are four distinct states |
| A curator can silently break every adopter's update path by deleting and re-creating a published Subject Plan [V] | Published structure with adopters cannot be deleted; structural changes reach learners as an explicit, previewed, learner-confirmed update |

### Principles [P]

1. **Notes stay the foundation; learners may start from either door.** Bring your own notes, or start from a ready-made set. Both arrive at the same plan page, the same activities and the same progress model. v1 does not demote notes; it stops making a learner understand Study Packs, Subject Plans and modes before they can study.
2. **Protect what learners already have before improving what they see.** No v1 change may delete a learner-owned note, lose practice history or restructure an adopted set without the learner's explicit action.
3. **One thread, existing entities.** The learner's goal is presented as one thing (a plan and an optional date) without merging backend entities. No "Study Journey", "Learning Workspace" or "Goal" entity is introduced; those words remain internal unless testing shows a learner-facing need.
4. **Every number answers one question and shows its evidence.** No combined score; no word ("ready", "weak", "mastered") that means different things on different pages.
5. **Guidance is a next step, not an explanation.** A tip must state something true about this learner now and offer the action; otherwise it is Help content.
6. **Expose before you build.** Prefer surfacing server capability that already exists (plan-scoped practice, focus types, concept history) over new generation pipelines or assistants.
7. **Freedom with direction.** Nothing is locked; the product proposes one next step and keeps everything else one tap away.
8. **Small, watched releases.** The database is 256 MB / 0.1 CPU and has been killed under read bursts (`CLAUDE.md`); every new aggregate read is bounded and measured before it ships, and every deploy is separately approved and watched.

## C. Proposed Learning Experience

### C1. The mental model, evaluated

The brief's model — **Learning Goal → Learning Workspace → Materials and Topics → Learning Activities → Progress and Next Step** — is sound as an internal design model. As a learner-facing model it has one too many layers. Mapping it to what exists [V][A]:

| Brief's layer | Existing foundation | What the learner should see [P] |
|---|---|---|
| Learning Goal | `users.exam_date`, `user_exam_goals`, `users.primaryCollectionId`, plan `targetCompletionDate` — four independent fields; none sets another [V-F: `NoteCollectionService.java:1994-2005`; `UserExamGoalService.java:51-52`] | "What I'm working toward": the plan's name plus an optional date, shown as one header. In practice the goal **is** a plan and a date: 133 Exam Reviewers have an exam date, 108 a primary plan, only 17 accounts an exam goal [D] |
| Learning Workspace | A top-level `NoteCollectionEntity` (with optional Subject Plans) | **The plan page.** The word "workspace" need not appear; it collapses into the goal for nearly everyone (138 accounts have exactly one top-level plan; fewer than 10 have more [D]) |
| Materials and Topics | Subject Plans or Sections → notes (each with one Study Pack) → key concepts | Contents: subjects → notes, read as a book (previous / next), with concept states on each note |
| Learning Activities | Quick Review, Challenge, Adaptive Practice, Long Exam, Board Exam, Interview, Flashcards, Memorisation [A] | Grouped by purpose — Read · Check · Practise · Test — with the mode names kept on the buttons [H: grouping helps choice; test first] |
| Progress and Next Step | ConceptHealth, sessions, `DashboardService` focus types, `PostSessionNextStepService` [A] | Four concept states with evidence; one proposed next step everywhere, derived from the same server logic |

So the learner-facing model is effectively **Goal (plan + date) → Contents → Activities → Evidence → Next step**, which is the Fable model with the "workspace" layer folded into the plan.

### C2. How the pieces fit [P]

1. **Establish what I'm working toward.** Arriving with intent (an exam hub, a set, a public note): land in that material and be asked at most one question ("When is your exam?", optional). Arriving with nothing: one question, "What do you want to do first?" (prepare for an exam · study a course · use my own notes). Existing onboarding steps are kept for the no-intent path in v1; inferring profile type is post-v1 (decision L10).
2. **Discover or organise material.** Explore and exam hubs unchanged; a set has a real preview; adopting says plainly "This is now your copy." Personal notes are organised into a plan from the Library as today; notebook-style creation is optional v1.
3. **Understand topics across notes.** The plan page shows contents; a note shows its position ("note 4 of 12 in Fluids & Electrolytes · Previous · Next"); a concept that needs work links to every note in the plan that teaches it (same-name matching that Progress already uses [A-s via Fable]).
4. **Practise and evaluate.** One state-dependent primary action on a note (not tried → check; missed some → practise what you missed; all recalled → next note or test). Whole-set practice and test from the top of a multi-subject plan.
5. **Identify what needs work.** Needs-work list built on the concept record ("latest answer was wrong"), with evidence and a "Practise these" button that starts the existing plan-scoped Adaptive Practice.
6. **See trustworthy progress.** Coverage (tried / total), recalled recently, needs work, due again, and test results as separate facts. No ring or percentage when there is nothing to measure.
7. **Resume and know what to do next.** The dashboard's first block is one next step for the active plan: resume unfinished work → review what is due → continue at the next untried note → practise needs-work (order is [H], to be tested). The button performs the step.

### C3. Different collection types, one content model [P]

One entity, presented by what the plan is, inferred from data that already exists:

| Kind | Recognised by (existing data) | Leads with | v1 scope |
|---|---|---|---|
| **Official set copy** (exam review) | Adopted (`sourcePlanId` set) from an official root | Next step, whole-set actions, subjects | **Essential** — this is the main path (125/130 primary plans multi-subject [D]) |
| **Course plan** (degree year) | Adopted; children carry `termLabel` [A] | Current term, then subjects | Essential only insofar as it shares the multi-subject page; term-first presentation optional |
| **Personal notebook** | Not adopted, owned by the learner | Contents and "Add notes"; reading mode | Optional v1 (the adopted-vs-self-built split is unmeasured; Fable Q3 timed out) |

Content-based nouns (Notebook / Review Set / Study Plan instead of viewer-based nouns) are a **test-first** item (decision L9). In v1, at minimum, the plan page and Progress must stop using a noun that contradicts the plan (for example "← Review Set" above a Computer Engineering year plan [O]).

## D. Information Architecture

### D1. Proposed learner-facing structure (v1) [P]

```
Sidebar (desktop):  Home · My plan · Library · Explore · Progress
Secondary:          Profile · Learning connections · Settings · Help
Mobile tab bar:     Home · My plan · Library · Explore      (Progress stays in the drawer until tested; decision in M5)

Home ────── plan header (name · date) → ONE next step (performs it) → Review due · Needs work · This week
            no-plan state designed as carefully: "What are you working toward?" + ready-made / own-notes doors
My plan ─── opens the primary plan directly; "All plans" link on that page
            plan page: next step · whole-plan actions (practise weak & due · review due · test) · contents
            (subjects expand to notes, each with its concept state) · one-line progress strip · curator guide
            · "Updates to this set" (adopted copies) · Customise
Note ────── position in plan · Previous / Next · one state-dependent primary action · Read / Check / Practise / Test
Library ─── every note I own (unchanged); filter "Written by me / From my plans / Not in a plan" (optional v1)
Explore ─── official sets (with real preview) · public notes (unchanged)
Progress ── default scope = primary plan; other scope = "All my study"; subjects are rows, not selector options
            Needs work (with evidence, source notes, Practise these) · Due again · By subject · Test results
Profile ─── how others see me      Settings ─── account, sign-in, notifications, privacy, plan & billing
```

### D2. What this changes, and what it deliberately does not

- **"Dashboard" becomes "Home" only if testing supports the rename** [H]; the structure change matters more than the label. "My plan" opening the primary plan directly removes a pass-through page for almost everyone [D].
- **No route, URL or entity is removed.** `/collections/[id]`, `/notes/[id]`, `/progress` keep their URLs so links in emails and notifications keep working.
- **The Progress selector stops mixing kinds of option.** Today it lists only plans without Subject Plans and injects the primary plan only while selected, so a multi-subject primary disappears after one switch [V: `plan-picker.tsx:34-39, 65-67`] [O]. v1 replaces it with a two-value scope; any plan shape uses the rolled-up read.
- **Teachers keep their own dashboard and nouns in v1.** Teacher experience is out of scope beyond regressions.
- **Learning connections stays where it is in v1** (decision-free); only its introduction and consent wording change (section E, W8).
- **Backend:** no new entity for the IA. New read endpoints are expected for a needs-work list and a plan-scoped next step; each must be one bounded query, verified against PostgreSQL and measured at 0.1 CPU (section K).

## E. Workstream Breakdown

Each workstream lists the learner outcome, what already exists, and the essential v1 slice. Defect items are marked **defect**; they still need browser confirmation on a learner-role test account before work is scheduled (section M, step 2).

### W-A. Official Review Set integrity (Workstream A) — see section F
Outcome: adopted materials can evolve without unexpected duplication, deletion of learner work or unapproved restructuring.

### W-B1. Plans as learning homes (collections, Study Plans, Review Sets)
- **Outcome:** a learner who opens their plan knows where they are, what is next, and can study across the whole plan from that page.
- **Exists:** plan-scoped Adaptive Practice across children [V-F: `QuickReviewAdaptivePracticeService.java:333-346`]; Board Exam sampling the whole Review Set from a Subject Plan [A]; hero "first subject with untried concepts" rule [V-F: `dashboard-primary-collection-hero.tsx:26-32`].
- **Essential v1:** (defect) whole-set practice, due review and test on the top-level multi-subject page; (defect) truthful disabled-state text; "Continue" goes to the next untried note in order, inside the subject in progress [V: today it is the most recently practised note, `collection-detail-page-client.tsx:3643-3646`, or the first subject, `:3728-3734`]; subjects expand in place to notes with concept states; adopted-copy provenance line ("Your copy of NoteLib's official LET set").
- **Optional v1:** notebook presentation and one-field creation; term-first presentation for course plans; reading mode.
- **Post-v1:** shareable personal plans (needs moderation and privacy design; today only admins can make a plan public [A]).

### W-B2. Multi-subject learning and assessment
- **Outcome:** a reviewer can enter a Review Set, see which subjects need attention, and start relevant whole-set practice or an exam without navigating through subject pages.
- **Functional defects (fix in v1 M2):** the four gated actions above; "View full progress" from a non-primary multi-subject plan leads to an empty single-plan view [V-F]; the curator tip "Practice and exams now cover this whole plan" shown where they do not [A-s via Fable].
- **Restructuring (v1 M2/M3):** per-subject rows with coverage and needs-work counts on the plan page; needs-work across the set; whole-set test launch without a note anchor (feasibility question: the client currently needs `primaryExamItem`, `collection-detail-page-client.tsx:3641-3642` [V]).
- **Product question:** what "Long Exam" covers on a multi-subject plan (today one plan's own notes [A-s]). No Long Exam session was started in 30 days [D], so this can follow v1.
- **Entitlement constraint [A]:** on a multi-subject top page a Free learner has no whole-set test today (Board Exam is Pro and Exam-Reviewer-only; multi-note Challenge picks from the plan's own notes, which the top page lacks, and is capped at 2 a month and 3 source notes). v1 must decide what a Free learner is offered there **without changing a quota** (section K).

### W-B3. Home (dashboard) and continued learning
- **Outcome:** "What should I do next?" is answered by the first block of the page, for every learner state below.

| Learner state | v1 first block [P] |
|---|---|
| First-time, no plan | "What are you working toward?" with the two doors; no generic tips |
| No active plan, has notes | Continue with the most recent note, plus "Organise these into a plan" |
| Just adopted a set | "Start with {subject}, note 1"; exam date question if not set |
| Returning, nothing unfinished | Due review if any, else continue at next untried note |
| Unfinished session (any profile, including Exam Reviewers) | Resume it (today Exam Reviewers have no resume surface and lose the due card when a session is open [A][V-F]) |
| Weak concepts or due reviews | "Review N due" or "Practise N that need work", with the reason |

- **Exists:** six server focus types, one rendered [A]; the student "Continue Studying" spotlight ranking [A].
- **Reminders do reach people, and they land on Home.** In the last 30 days, 931 inactivity emails went to 147 recipients and 754 due-concept digests to 162 [Q7]. The inactivity email links to the dashboard [V: `RetentionService.java:186`]. Home's first block is therefore the landing page of the product's largest outbound channel, which strengthens the case for M2 coming first. The counts are sends, not opens or returns, so the effect of these emails is unknown (section K, L15).
- **Essential v1:** hero button performs the named step (defect); resume for every learner profile; no-plan state; usage and upgrade cards out of the learning flow except near-limit banners (no entitlement change). **No new assistant or LLM call** is needed: the next-step sentence is built from the learner's own records.

### W-B4. Progress and weakness
- **Outcome:** a learner can tell "not tried" from "needs work" from "due again", and go from feedback to practice in one step.
- **Essential v1:** (defect) wrong-only concepts shown as needs work, not "not started" — 395 of 2,753 concept records are in that state [D][V]; (defect) Progress selector holds multi-subject plans; (defect) Weak Areas: no 6% bar at zero, unanswered not counted as wrong [V-F: `ChallengeQuizService.java:3127-3147`; `dashboard-focus-areas-card.tsx:67`] — **rebuilt on the concept record** rather than patched, because it reads Challenge sessions only and fewer than 5 learners completed a Challenge in 30 days [D]; needs-work list with evidence and "Practise these"; result screen says what moved and offers "Back to {plan}".
- **Terminology:** "needs work" = latest answer wrong (only 35 records have a two-miss streak [D], so the streak cannot define it); "recalled recently" = correct within the stated window; window stated in the UI.
- *Note 2026-12-15:*
  - Superseded by L7.1/L7.5: "needs work" = latest **answered** attempt incorrect, and blanks are not evidence (new answers only).
  - D2: states are per Study Pack × concept, never merged by name.
  - D1: Challenge and Board Exam scores count all questions.
- **Decision:** retire "% ready" (L7). The standalone Progress page keeps its fixes and the new wording but is **not rebuilt** in v1: 8 plan-readiness views in 30 days [D] (the event fires on default load, so this is close to all visits).

### W-B5. Exam focus and learning goals
- **Outcome:** one exam is described in one place; a learner never sees two dates or two "goal" numbers for it.
- **Essential v1:** present primary plan + exam date as one header on Home, plan page and Progress; editing the date in one place; adoption of a set for a recognised exam asks for the date in the same step.
- *Note 2026-12-15:*
  - Superseded by L8 and B2: the date is edited in context, and it is paired with an exam **only after learner confirmation**. Existing dates stay unassociated.
  - The Home countdown follows the conditional ruling (no automatic "study ~X/day").
  - O5 is approved in principle only; its data model needs separate approval.
- **Decision (L8):** exam goals (17 accounts [D]) leave the learner-facing interface rather than being folded in; Progress "All subjects" stops being driven by them. Backend tables untouched in v1.
- **Not in v1:** a goal switcher and keying behaviour to plan kind instead of profile type (fewer than 10 accounts have more than one plan [D]).

### W-B6. Onboarding and first session
- **Outcome:** a visitor who chose something before signup gets that thing after signup, and reaches a first answered question quickly.
- **Essential v1:** intent survives signup on every path (today an exam-hub "Start this…" carries only the exam slug, and `/collections/published` without a highlight carries nothing [A-s via Fable]; a `?redirect=` is dropped for a not-yet-onboarded user [A: `frontend/lib/auth.ts:231-234`]); the chosen set is adopted, not a different set matched by program; step counter matches the path; the own-notes completion stops saying "Come back tomorrow".
- **Optional v1:** one-question entry for visitors with no intent. **Post-v1:** profile type inferred instead of asked (touches many readers of `profileType` [A]).

### W-B7. Guidance and help
- **Outcome:** guidance is specific to the learner's state and always offers the action.
- **Essential v1:** remove motivational and feature-promotion tips (including "Nice work with {topic}", which can show before any study [A]); replace layout-compensating tips with the state-dependent primary action; fix untrue copy (Help "search" with no search field [V-F: `app/help/page.tsx:255`]; shared-quiz "save your score" [A]; "covers this whole plan"; "You are ready" [V-F]; image formats advertised on upload while OCR may be off — the production value of `OCR_ENABLED` is unread, owner read [A]). Keep the post-session "What to do next" card (the best guidance in the product [A]) and extend it with "Back to plan".
- **Rule for any new tip:** names something true about this learner now and offers the action; if it would read the same for everyone, it is Help content.

### W-B8. Profiles and Learning connections
- **Outcome:** each settings-like page has one purpose; Learning connections states its purpose and consent before asking for an invitation.
- **Must-fix regardless of v1:** the guardian-consent checkbox shows "Consent wording placeholder pending counsel…" [V-F: `app/linked-learners/page.tsx:1063-1064`] — owner/counsel action (decision L12).
- **Optional v1:** Profile = how others see me; Settings = account and app (move sign-in methods in; page title "Settings" to match nav); an introduction on Learning connections shown until the first connection. The owner finds Settings satisfactory [PO via Fable]; only consistency changes are proposed.

### W-C. Learning beyond quizzes
- **Outcome:** a learner can understand material before and between assessments, not only test it.
- **Foundational v1 (all reuse existing data):** read-in-order within a plan (position, previous/next); concept → source notes on needs-work items; "Read the note" offered as prominently as "Practise again" when a concept is missed repeatedly (the Quick Review next-step rule already does this for a first miss [A]); review-due surfaced where the learner lands; a subject-level check (plan-scoped practice already works from a Subject Plan page [A]).
- **Not v1:** combined subject summaries (new generation cost and quality review), a concept graph or prerequisite model, a conversational learning companion, joining Memorisation's schedule to "review due" (14 cards, none reviewed in 30 days [D]), expanding-interval review for ConceptHealth (changes what every number means). Each would need evidence that existing features cannot deliver the outcome; none exists yet.

## F. Existing Learner Protection Plan

**Boundaries kept throughout:** no production data is modified; no learner copy is repaired or migrated automatically; a deleted *source* reference is not treated as a deleted *learner* note; the 74 affected copies are not assumed to have lost anything.

### F1. How adopted copies work today (verified in code by this session)

| # | Mechanism | Evidence [V] |
|---|---|---|
| 1 | **Adoption is a deep copy.** Each source note becomes a private note owned by the learner, with its own Study Pack copy (non-owner copies) | `NoteService.java:381-399`; `NoteCollectionService.java:1111-1145` |
| 2 | **The copy remembers its source by id only.** The adopted root and each adopted Subject Plan carry `source_plan_id`; there is **no foreign key**, so deleting the source leaves the learner's link pointing at nothing | `V76__collection_visibility_and_plan_source.sql:4` |
| 3 | **One copy per source per learner.** A unique index on `(owner_user_id, source_plan_id)`; adopting the same set again returns the existing copy | `V76:9-11`; `NoteCollectionService.java:1124-1129` (plan), `:1151-1155` (Goal) |
| 4 | **A note copy is reused, not duplicated.** Copying a source note the learner already holds returns that same note (same id, same Study Pack) | `NoteService.java:359-378` (keyed on `copied_from_note_id`) |
| 5 | **Practice history hangs off the learner's own note, not the collection.** ConceptHealth is per user × study pack × concept [A]; completed sessions survive a collection delete (FK `ON DELETE SET NULL`) | `V133__session_anchoring.sql:18-27` |
| 6 | **Update detection is keyed on Subject Plan identity.** The learner's plans are indexed by `source_plan_id`; only **published** source children and items are compared | `NoteCollectionService.java:2363-2371, 2387-2397, 2402-2414` |
| 7 | **A current source Subject Plan with no counterpart is offered as a NEW Subject Plan**, holding only notes the learner does not already hold; a note the learner holds elsewhere is reported "moved" and not added | `:2490-2548` (held → `MOVED` at `:2510-2523`; new → `ADDED_NOTE` at `:2529-2534`; subject → `ADDED_SUBJECT_PLAN` at `:2537-2547`) |
| 8 | **A learner Subject Plan whose source no longer exists is reported "retired"** (or "moved" if the row still exists and is public) | `:2649-2671` |
| 9 | **Apply adds only.** It creates the new Subject Plans and places new notes (appended at the end of each plan), and never removes, merges or reorders | `:1412-1416, 1431-1492`; append at `:2710`; new child at `:2730-2771` |
| 10 | **Unapplied structural changes are re-reported on every visit by design** (only applied additions are acknowledged) | `:2773-2813` |
| 11 | **Learners are notified only when the curator publishes an update on the exact set they adopted**, and not again while an earlier notice is undismissed | `NoteCollectionService.java:820-824`; `ReviewSetUpdateNotificationService.java:33-61` |
| 12 | **Additions are staged; deletions are not.** New source rows stay invisible to adopters until the curator presses Publish (`published_at`, V141; `publishReviewSetUpdate`, `:800-833`), but a delete takes effect immediately | `V141__review_set_publication_boundary.sql:1-3`; `delete` at `:1563-1581` |
| 13 | **Delete checks only ownership.** No check for published state, official set or adopters. It deletes the collection's unfinished plan-scoped sessions and orphans finished ones | `NoteCollectionService.java:1563-1581` |
| 14 | **The curator's builder offers "Delete" on every Subject Plan**, with "This removes only the child plan; your notes will not be deleted." — nothing about adopters | `study-plan-builder-page-client.tsx:978-981, 1340-1341` |
| 15 | **Deleting a top-level plan does not delete its Subject Plans;** the FK promotes them to top-level plans | `V83__collection_parent_hierarchy.sql:2` (`ON DELETE SET NULL`) |
| 16 | **No analytics event records an update being applied** (only `STUDY_PLAN_ADOPTED` exists for this area) | `AnalyticsEventType.java:26` |

### F2. Answers to the seven Workstream A questions

1. **How copies retain source relationships.** By `source_plan_id` on the root and each Subject Plan, by `copied_from_note_id` / `source_note_id` on each note, and by per-placement sync stamps (`source_label_at_sync`, `source_position_at_sync`, V134) [V, F1 rows 2, 4].
2. **How additions and replacements are detected.** By comparing the learner's plans, indexed by `source_plan_id`, with the source's *published* Subject Plans and items. There is no concept of replacement: a Subject Plan is the same subject only if it has the same id [V, row 6].
3. **Why recreated Subject Plans are new subjects.** Identity is the row id. A deleted-and-recreated Subject Plan has a new id; the learner's copy still points at the old id; nothing records that one replaced the other. Title equality is never used [V, rows 6-8]. The owner's confirmed cause — older published Subject Plans deleted and recreated while expanding ALE, LET and CPALE [PO] — produces exactly the 74-of-136 pattern [D].
4. **What happens if a learner applies such an update.** Traced in code [V, rows 7-10]; consistent with Fable's fifth-pass trace; **not observed on any screen**:
   - Each current subject is created as a new Subject Plan beside the learner's old ones; it receives only the notes the learner does not hold. Held notes stay in the old subjects (reported "moved", not re-added), so **no note is duplicated in the stale-link case**.
   - Early LET adopters (39 copies, 4 old subjects, 43 notes [D]) would end with about ten Subject Plans, each subject split between an old and a new plan. New notes are appended, so within a new plan the curator's order is followed but nothing interleaves with the old plan.
   - The old subjects are then reported "retired" on every visit, and the card keeps showing "N other curriculum changes" indefinitely (row 10).
   - Mixed copies (ALE, CPALE, later LET copies) receive additions in place for subjects whose source still exists; only the deleted subjects split.
   - **Answered by production data [Q2]: the curator mostly moved notes, not replaced them.** Of 3,022 notes in stale subjects, 2,878 (95%) come from a source note that is still published in a current subject of the same set, 144 (5%) from a source note that is no longer in the set, and 0 are learner-authored. So the update check reports those 2,878 notes as "moved" and leaves them in the old subjects, and applying today creates new subjects that hold only what the learner lacks. Each new subject is a partial duplicate of an old one, not a full copy. The 144 are either retired material or notes the curator replaced with new ones; the query cannot tell which.
5. **Effect on learner notes, sessions, ConceptHealth, progress and customisation.**
   - **Notes:** none deleted by detection or apply; note identity preserved (row 4) [V].
   - **Completed sessions and ConceptHealth:** unaffected; they belong to the learner's note and Study Pack (row 5) [V][A].
   - **Progress:** readiness roll-ups follow notes, so totals are intact; per-subject rows show the same subject twice after an apply [V-F] [I].
   - **Customisation:** learner-added notes (no source id) are ignored by the diff and stay where placed; removals are tombstoned and not re-added (`:2419-2431, 2563-2565`) [V]; section labels and order are kept (renames/reorders are reported, never applied). **In production there is none to preserve today:** 0 removal tombstones and 0 learner-created subjects in any learner copy of an official set [Q6], and 0 learner-authored notes in stale subjects [Q2]. The invariants (F4) still apply, because the same code will serve future copies.
   - **Hazards created only by self-help, derived from code, not exercised:** (a) deleting an old Subject Plan deletes any *unfinished* plan-scoped session anchored to it (row 13). **No session of any status is anchored to a stale subject today [Q3]**, so this hazard has no current instance. (b) Deleting the whole stale copy to "start again" promotes its Subject Plans to standalone top-level plans (row 15), and re-adopting then places the same notes in the new copy too: the learner ends with their notes in two places and extra plans in their list. **The existing UI offers no safe "start again" path.**
6. **Whether learners have already applied structurally problematic updates: almost certainly not, and at most one copy [Q1].** Of the 74 learner copies with a stale subject, 1 also holds a subject created more than a day after the copy. That is the only shape an applied split can take, but a genuinely new subject looks the same, so the true number is 0 or 1. There is no "update applied" event to confirm it (row 16). Update notifications cannot have prompted an apply either: 64 `REVIEW_SET_UPDATE` notifications went to 63 learner accounts and **none was read or dismissed [Q5]**. "Read" here means clicked: `read_at` is set only when a learner clicks the notification in the inbox, not when the inbox is opened or the plan-page card is seen [V: `NotificationService.java:82-85`; `notification-inbox.test.tsx:90, 195`]. So Q5 shows nobody acted on the notice, not that nobody saw it. The 74 copies belong to **72 learners, none of whom completed a session in the last 30 or 90 days [Q4]**. That does not show they never visited or read a note.
7. **How a curator can safely revise a published Review Set** (today, with no code change):

| Curator wants to… | Safe today? [V] | How |
|---|---|---|
| Add notes to an existing subject | Yes | Add, then Publish; adopters get them in place |
| Add a new subject | Yes | Create, then Publish; adopters are offered it as a new subject |
| Rename a subject or section, reorder | Yes, reported not applied | Edit in place; adopters see "renamed"/"reordered" and keep their order |
| Move a note to another subject | Partly | Learners see "moved" and keep it where it was; nothing breaks |
| Remove a note | Partly | Learners see "retired" and keep their copy |
| **Split, merge or rebuild a subject by delete + recreate** | **No** | Every adopter's copy of that subject stops receiving updates and is offered a duplicate |
| **Delete or unpublish the whole set** | **No** | Every adopter becomes "Detached from source" (`:2355-2361`) |
| Detach a Subject Plan from its Goal | **Unsafe until Phase 0** | Today a public child becomes a public top-level plan and can appear on Explore as an Official card (background triage of the Phase 0 plan, `NoteCollectionService.java:899-908` as read there) |

### F3. Prevention

**P0. Interim curation rule — now, no code, owner action** [P]. Suggested text for the owner to place where curation rules live (`CLAUDE.md` and `docs/curriculum/`, which this session may not edit):

> Do not delete, unpublish or rebuild (delete and re-create) a published Subject Plan or an Official Review Set that learners have adopted. Add, rename, reorder and edit in place. If a subject must be split, merged or replaced, stop and record the intended change instead; structural changes wait until learners can apply them (v1 M1). Before any reshape, run the read-only adopter count for the set.

*Note 2026-12-15:*
- The final L3 wording, prepared uncommitted in `CLAUDE.md`, `REVIEW_SET_SHAPING_CONTEXT.md` and `docs/curriculum/README.md`, also forbids **detaching** a published set.
- It names ordinary non-structural edits as allowed, and requires the owner's separate authorization for any retirement.
- ~~It leaves removing a single note open for the owner.~~ Q3 (decision record 9.3) permits removing a note's placement with safeguards.
- It is to be removed once the app blocks the deletion.

*Why splits wait even when done in place (2026-12-15):* after M1, the safe way to split or merge is in place (keep the existing Subject Plan, create any new one beside it, move notes between them), because adopters' "moved" reports then become appliable. Before M1, an adopter who applies gets the new subject without the moved notes, which stay in the old one (F1 rows 7, 9). That is the same partial-duplicate shape as the existing damage, and it would land on active adopters. This rule is unchanged from the first version of this blueprint. Moving M1 behind M2 (L6) relies on it being followed.

This is an adequate interim control because only the set's owning curator account can delete its Subject Plans (ownership check, `:1564-1565`), and the review-set reshape pipeline in `docs/curriculum/` is run by the owner. Its weakness is that it relies on memory, which is why P1 follows.

**P1. Server-side guard — stabilization release** [P]. Refuse `DELETE /collections/{id}` (and the equivalent unpublish and detach paths) when the target is a published Subject Plan or an official root **and at least one collection has `source_plan_id` equal to it** (the index from `V138` makes this a cheap lookup). Named exception, HTTP 409, curator-facing message naming the adopter count. Builder: replace "Delete" on such rows with an explanation; make the remaining delete dialog truthful. No override in the first version; a deliberate retire path comes with P2. **Design it together with Study Plan Discovery Phase 0**, which rewrites the same `delete`, `updateParent` and `updateVisibility` paths (it makes a deleted original Goal privatise its public children first, makes detach privatise a public child, and makes unpublish cascade; per the background triage of `2026-11-11-collection-publication-boundary-phase0-scope.md`, not yet built). Two releases changing one shared method separately is the pattern `CLAUDE.md` flags as needing a whole-release view.

**P2. Note-level restructure from exact source identity — v1 milestone M1** [P] (**revised 2026-12-15 after Q2**; the first version of this blueprint proposed curator-recorded supersession of Subject Plans as the primary mechanism). The update check already knows, for each held note whose source note sits in a current subject, which subject that is, and reports it as "moved" [V: `NoteCollectionService.java:2506-2523`]; apply ignores moves today (row 9). M1 makes moves appliable, on the learner's confirmation:
- each held note goes to the learner's counterpart of the current subject holding its source note. If the learner has no counterpart, it is created exactly as today's apply creates one (`:2730-2771`, which already sets its source link to the current subject). Notes are moved, never copied (I3), so the same note id and history follow them (I2);
- this handles splits and merges without anyone writing a mapping, because placement is decided per note, not per subject. The first version rejected "inferring counterparts from note overlap" for being invisible and wrong on splits. That objection applied to **subject-level** inference; per-note placement by exact id is deterministic, and the preview lists every move, so it is auditable. 95% of the affected notes qualify [Q2];
- an old subject left empty is removed **only if nothing anchors to it** (row 13). Today nothing does [Q3], but the check stays;
- notes whose source is no longer in the set (144 today [Q2]) have no current subject. They stay in the learner's copy, never deleted (I1); where they are shown is sub-decision L5(e);
- the copy that may already hold a split subject [Q1] is handled by the same rule: its notes go to the one counterpart per current subject;
- **curator-recorded supersession becomes a fallback,** needed only if a curator *replaces* notes with new ones (new ids) and wants adopters' old copies treated as the same material. Whether any of the 144 are replacements is not known; the curator's view below shows it;
- the curator still gets a read-only view, per official set, of the source ids adopters reference that no longer exist, with last-known titles (`source_title_at_sync` on adopted copies) and adopter counts;
- **a migration may not be needed** for the note-level path, because it uses existing columns (the copy's source link and each note's `copied_from_note_id` / `source_note_id`). This is a hypothesis for the feasibility review (section M step 5), not a finding. Any table that is added needs owner approval, the PostgreSQL harness and a scoped cold falsification review.
- **It is also the safe way to restructure in future.** Once the guard (P1) blocks deletion, a curator restructures by moving notes between subjects in place, and adopters see those same "moved" reports. Making moves appliable is therefore needed for every future restructure, not only for the 74 legacy copies. This is why M1 stays in v1 even with no affected learner studying.

**P3. Learner-controlled structural update — v1 milestone M1** [P]. On the plan page's update card:
1. A preview in plain words: "Your 4 subjects will be reorganised into the 6 current subjects. 278 new topics will be added. Your notes, your practice history, notes you added yourself and notes you removed all stay as they are." (Numbers from the inspection.)
2. An explicit "Bring my set up to date" action; **never applied automatically**; resumable and idempotent like today's apply.
3. Optional, separate: "Use the curator's order" (reorders are reported but not applied today).
4. Until P2/P3 ship, the existing "Add N new topics" stays available (it delivers material the learner otherwise cannot reach and loses nothing) but its text must say what will happen — "These are added as new subjects beside your current ones" — instead of only "Your notes, sections, order, and study history stay unchanged" (decision L5). **Priority after Q4/Q5:** low. No affected learner has completed a session in 90 days (and no update notification was clicked), so today few learners are likely to see this text. It is kept in `v0.183.0` because it is a copy-only change and because a returning learner would act on it; it is the first item to move to M1 if the release must shrink.

### F4. Recovery for the 74 affected copies — options

| Option | What the learner gets | Verdict [P] |
|---|---|---|
| (a) Message only | Truthful card; split structure if they apply | Necessary interim (stabilization), not a recovery |
| (b) A one-step "switch to the current set" (Fable L12 recommendation) | Same goal as (c). Constraint found here: it cannot be built as a fresh adoption, because one copy per set per learner is enforced (row 3), and detaching-then-re-adopting would leave notes in two plans and promote old subjects to standalone plans (F2.5). Built in place, it becomes (c) | Merged into (c) |
| (c) **Learner-confirmed restructure** (P2 + P3): note-level placement from exact source identity, with curator-recorded supersession as a fallback for replaced notes (revised after Q2) | Current structure, one plan per subject, same notes and history, own notes and removals kept; notes no longer in the set kept (placement per L5(e)) | **Recommended** |
| (d) Automatic migration of copies | Current structure without consent | Excluded by the brief; also rejected on principle (learner-owned structure) |

**What the production data says about the 74 copies [Q1-Q6]:** 72 learners; 3,022 notes in stale subjects, 95% placeable by exact source identity; 144 with no current subject; 0 learner-authored notes, 0 learner-created subjects, 0 removals; 0 sessions anchored to stale subjects; at most 1 copy already split; 0 completed sessions by these learners in 90 days. **The repair therefore carries little customisation risk for the existing copies, and few learners would meet it soon.** The invariants below are unchanged, because they protect every future copy and every future restructure, not only these 74.

Learner-content invariants any recovery must satisfy, each written as an automated test against real PostgreSQL before M1 ships [P]:

| ID | Invariant |
|---|---|
| I1 | No learner-owned note is deleted by any update path |
| I2 | Every held note keeps its id (so sessions, ConceptHealth and memorisation cards are untouched) |
| I3 | No note ends up in two Subject Plans of the same copy because of an update |
| I4 | Learner-added notes and learner-created Subject Plans stay where the learner put them |
| I5 | Tombstoned removals are not re-added |
| I6 | No unfinished session is deleted; plan-scoped sessions stay anchored |
| I7 | Nothing structural changes without the learner's explicit action |
| I8 | Apply is idempotent and resumable after a partial failure |

### F5. Is a bounded stabilization release justified? **Yes** [P]

- **The failure is silent, easy and irreversible from the learner's side**, and it already reached 74 of 136 learner copies [D; 74 confirmed by Q1]. Curation is ongoing (reshape pipeline, `docs/curriculum/`).
- **Urgency, after the production results: prevention is as urgent as before; repair is less urgent.** The learners already affected are dormant: 0 of 72 completed a session in 30 or 90 days [Q4], nothing is anchored to their stale subjects [Q3], and no update notification was clicked [Q5] (a click, not a view, is what is recorded). The learners a future delete would hit are active: 52 of 131 first-time adopters in the last 180 days completed a session within 7 days [Q8]. The zero in Q4 counts completed sessions only. It does not show that these learners never visited, read a note, or will not return, and inactivity emails keep inviting them back (K).
- **The prevention fix is small and independent of every v1 design decision.** The repair is not (it needs learner-facing design, curator visibility and, possibly, a table), so it goes to v1 M1, which now follows M2 (H3).
- **It should not ship before `v0.182.0` closes:** that release owns the deploy calendar through the 2027-01-14 model retirement (fallback switches planned for 01-04 to 01-06 per its 2026-12-14 note), every deploy needs separate approval and a watch, and P0 covers the gap. **Exception:** if the owner plans a reshape that would delete a published subject before then, the answer is to not do it, not to rush the guard.
- **Proposed scope** (section H), **unchanged by the production results except for priority**: P1 guard + Phase 0 publication-boundary changes; the Board Exam Redo Missed confirmation (a separate, live learner-data defect, section G); honest update-card text (now lowest priority, first to drop); the guardian-consent wording only if counsel wording exists. The data gives no reason to move the repair into the stabilization release; it gives a reason not to.

## G. Roadmap Triage

**Method.** `ROADMAP.md` names **no numbered release after `v0.182.0`**; its only mention of `v0.183.0` says the slot is *not reserved* (Backlog row "Next three releases after `v0.180.0`…", `docs/product/ROADMAP.md:613`). The outstanding work is therefore the unscheduled Backlog rows, the November planning documents, `v0.182.0`'s own open items and the audits' proposals. The November documents were checked against current code by a read-only background pass of this session (file:line citations below come from that pass unless marked [V]); **none of them has shipped except the creator-profile freshness fix (shipped in `v0.180.0`)**. Rows are cited by title with the line number at the time of reading (lines move at every kickoff). "Owner approval" means the disposition itself needs the owner's decision.

### A. Must finish before v1

| # | Item (roadmap reference) | Planned release | Current status | Dependencies | Proposed disposition | Reasoning | Owner approval |
|---|---|---|---|---|---|---|---|
| A1 | **Remaining Interactive LLM Migration** (`RELEASES.md` v0.182.0; Backlog "Next three releases…") | `v0.182.0` (active) | Harness nearly complete; pilot not run; preregistration Revision 2.6 drafted and approved 2026-12-14, not frozen; no paid run; no switch; the 2026-12-15 internal target will be missed (`2026-12-14-v0182-schedule-and-fallback-product-ux-prompt.md`) | Owner rulings Q1-Q4 of the 2026-12-14 note; OD-06, OD-07/OD-13, OD-11 (`docs/releases/v0.182.0/OPEN_DECISIONS.md`); 2027-01-14 retirement | **Finish unchanged.** No Learning OS work enters it | Hard external date; separately approved evaluation controls | No (existing) |
| A2 | v0.182.0 honest-failure / "paused" states (Q4 of the 2026-12-14 note) and, if Q2-B is ruled, a named follow-up evaluation release | Proposed inside `v0.182.0` / a follow-up | Awaiting owner ruling | v0.182.0 rulings | **The owner's call inside v0.182.0.** v1 later reuses any shared "paused" state rather than inventing a second one | Not this blueprint's scope; noted because it may add a release before the stabilization release | Yes (already asked) |
| A3 | Model-pin checkpoint (Backlog `[CHECKPOINT — due 2026-12-15]`, `:635`) | — | **Due 2026-12-15** (the date this blueprint was finished) | v0.182.0 | Owner read; no new work | Overdue reads are the silent-drift risk the kickoff scan exists for | Owner read |
| A4 | **Workstream A prevention** — interim curation rule (P0) and server guard (P1) | **New** (not in roadmap) | Not started; mechanism verified (section F1) | Phase 0 (A5) for the guard | P0 **now** (owner); P1 in stabilization `v0.183.0` | Silent, irreversible for learners; 74/136 copies already affected [D] | **Yes** (L3, L4) |
| A5 | **Study Plan Discovery Phase 0 — publication boundary** (Backlog `:653-655`; `2026-11-11-collection-publication-boundary-phase0-scope.md`) | None | Implementation-ready, not built (`NoteCollectionService.java` unchanged since the plan's base; today's no-cascade behaviour pinned at `NoteCollectionServiceTest.java:4342`). **Rows `:654` and `:655` are stale**: U1, U2, U5 and the spike order were settled in `b5f7c1cb`, and option (g) was approved as P1 Option A | Owner authorization of the Preview spike before its brief is finalized | **Move into stabilization `v0.183.0`, designed with A4's guard** | Withdrawn collections reachable publicly and detached children appearing as Official cards are publication-integrity defects; it changes the same `delete`/`updateParent`/`updateVisibility` paths as A4 and changes what adopters see (RETIRED instead of MOVED on detach) | **Yes** (L4) |
| A6 | **Board Exam forfeited by Redo Missed** (first item of Backlog "Board Exam / Long Exam follow-up release (C6)…", `:630`) | Slot was an owner decision (sequence doc §5) | **Live in code**: unguarded branches at `ChallengeQuizService.java:2277-2282, 2290-2294` (and `:2211`) forfeit a started or generating Board Exam with no confirmation | None; but Board Exam generation is an `INTERACTIVE_QUIZ` route in v0.182.0, so it lands after the switches | **Stabilization `v0.183.0`, as its own PR** | Loses a learner's started, charged session without consent — learner-data integrity, independent of paying-learner counts (Product UX 2026-11-11) | **Yes** (slot) |
| A7 | **Guardian-consent placeholder wording** live on Learning connections (Fable item 5 / Fable L7; [V-F] `app/linked-learners/page.tsx:1063-1064`; pinned by `page.test.tsx:324`, which a fix must update) and the **age threshold** also marked "pending counsel" (`application.yaml:299`) | None: Backlog rows `:792`, `:802`, `:854`, `:855` mention guardian consent but none tracks the placeholder; `:855` reads as fully shipped | Placeholder text and default live | Counsel-approved wording and threshold | Ship in `v0.183.0` **if wording exists**; otherwise the owner decides whether to hide that path | Legal/consent text must not be a placeholder | **Yes** (L12) |
| A9 | **Deleting an adopted copy leaves its Subject Plans behind as standalone plans** in the learner's list (FK `ON DELETE SET NULL`, `V83:2`; `delete` has no child handling, `NoteCollectionService.java:1563-1581`) [V]. Phase 0 changes child handling only for *original* Goals | None (new) | Live; no data loss (notes and finished sessions survive), but the learner's plan list fills with orphaned subjects and a later re-adoption places the same notes in two plans | A4/A5 design | **Design input for the `v0.183.0` delete change**: deleting an adopted Goal should either remove its adopted Subject Plans with it (notes never deleted; unfinished plan sessions handled) or say plainly that they stay | Same method as A4/A5; it is also the trap behind learners "starting over" (F2.5) | **Yes** (part of L4) |
| A8 | Overdue owed reads (not releases): `v0.181.0` proximal (due 2026-11-27) and distal (2026-12-11) pricing checkpoints; retention-email Stage 2 reads (2026-11-23); older rows at `:631-632, 639, 724, 742, 748, 785, 790-806` | — | Past due, unread | Owner reads | Read before v1 scoping is finalized; **the retention-email read bears directly on v1's return loop** (and data request Q7) | Pricing and retention reads are commitments already made | Owner reads |

### B. Essential to v1

All are **new** (not in `ROADMAP.md`); they come from the two audits and this blueprint. Fable item numbers refer to its section K.

| # | Item | Milestone | Status | Dependencies | Disposition / reasoning | Owner approval |
|---|---|---|---|---|---|---|
| B1 | Supersession + learner-confirmed restructure (P2, P3) | M1 | Design only | Data Q1-Q3, Q6; A4/A5 shipped; migration | Only safe path for 74 copies (section F4) | **Yes** (L5) |
| B2 | Multi-subject plan page: whole-set practice, due review, test launch, Continue target, truthful disabled text (Fable 1) | M2 | Defect, code-verified, not seen on screen | Browser check; whole-set exam launch feasibility (`primaryExamItem`) | Main path for nearly every learner with a plan [D] | Direction |
| B3 | Home: button performs its step; resume for every profile; due card kept *(2026-12-15: one "due" definition per L7; countdown per the Home ruling, no automatic pacing)*; no-plan state (Fable 6) | M2 | Defect + design | Bounded next-step read | Daily screen of the largest audience [D] | Direction |
| B4 | Note position and previous/next within a plan (Fable 14) | M2 | Design | None | Makes multi-note study continuous (W-C) | Direction |
| B5 | Concept states (not tried / needs work / recalled / due); wrong-only fix (Fable 4); Weak Areas rebuilt on the concept record with "Practise these" (Fable 3, 11); Progress selector and "View full progress" fixes (Fable 2) | M3 | Defects + design | Bounded needs-work query; L7 | Honest, actionable progress | **Yes** (L7) |
| B6 | Intent kept through signup; adoption asks the exam date; untrue copy fixed; tip cleanup (Fable 7, 8, 15) | M4 | Defects + design | Browser check of each entry path | First-session activation | Direction |
| B7 | Plan + date presented as one goal; exam goals out of learner UI (Fable 13) | M5 | Design | L8 | Removes two-dates / two-numbers conflicts | **Yes** (L8) |
| B8 | v1 instrumentation: events for next-step use and applied set updates (none exist for updates, F1 row 16) | M1-M2 | Not started | `AnalyticsEventType` enum + frontend constant | Without them the v1 metrics in section J cannot be measured | Direction |
| B9 | Accessibility and mobile pass on the v1 journeys | M5 | Not started | Test accounts | Acceptance criterion J7 | Direction |

### C. Can follow v1

| # | Item (roadmap reference) | Planned release | Status | Dependencies | Disposition / reasoning | Owner approval |
|---|---|---|---|---|---|---|
| C1 | Challenge Quiz Quality (Backlog `:613`) | None ("`v0.183.0` not reserved") | On hold | Evaluation results | Post-v1; Challenge is on `TIERED` and outside v1's learner-flow problems | No change |
| C2 | Board/Long Exam follow-up remainder: "press Start first", expiry sweep, pool 48 → 30 (`:630`) | None | Not kicked off | v0.182.0 route outcome | Post-v1 (A6 takes the defect) | Confirm |
| C3 | Challenge Quiz `v0.175.0` known limitations (`:634`) | None | Open, small | — | Post-v1, bundle when picked | No |
| C4 | Structured distractor feedback (`:652`) | None | Proposal awaiting Product UX; not built | Generation cost; v0.182.0 quality rules (OD-16) | Post-v1; revisit under W-C "corrective explanations" once v1 shows where learners need explanation | Yes, later |
| C5 | Googlebot crawl and public-library SEO (`:656-657`) | Queued after Study Plan Discovery | Not built (`NoteService.java:1155,1189` still record views unconditionally; `/analytics/events` open to anonymous callers, `SecurityConfig.java:44`) | **S0 baseline read must precede any code phase**; Render deploy slots | Code phases post-v1; **the S0 owner read can run any time**. v1 metrics must use authenticated events only | Yes |
| C6 | Paid-tier LLM cost measurement (`:658`) | None | Not started (no M1 findings file; Ask Companion still logs no usage) | Render log retention (~1 week); v0.182.0 switches change the costs | Re-baseline **after** the v0.182.0 switches; owner reads, not a release | Yes |
| C7 | Community collections (Discovery Phase 3) and shareable personal notebooks (Fable L6) | None | Deferred | Moderation, privacy | Post-v1 bet | No change |
| C8 | Goal switcher; behaviour keyed to plan kind; profile type inferred; activities renamed by purpose (Fable 22, 23, 25) | None | Proposals | Learner testing | Post-v1 bets (fewer than 10 multi-plan accounts [D]) | Direction |
| C9 | Learning Connections slice 5 / supporter progress (deferred since `v0.121.0`) | None | Deferred | Evidence of use | Post-v1 | No change |
| C10 | Messaging Architecture: landing page still notes-first (`:872`; Prioritization Lens note `:152`) | None | Un-actioned | v1 shipped | Align marketing copy after v1, describing what v1 actually does | Later |

### D. Needs reconsideration

| # | Item (roadmap reference) | Planned release | Status | Dependencies | Overlap / conflict with v1 | Proposed disposition | Owner approval |
|---|---|---|---|---|---|---|---|
| D1 | **Study Plan Discovery Phase 1a — dashboard and onboarding wording** (`:661`; `2026-11-14-phase1a-dashboard-onboarding-wording-scope.md`) | None (after Phase 0 in its settled order) | Copy final per Product UX 2026-11-14; not built (strings absent; `public-study-plan-card.tsx:80,83`, `dashboard-study-plan-section.tsx:361-362,450,460,483` unchanged) | Phase 0; its Vercel deploy must not carry a price change | Rewrites dashboard and onboarding labels that v1 M2/M4 restructure, and depends on the noun decision (L9) | **Fold into v1 M4's copy pass** using its approved strings where they survive the restructure; do not ship separately and reword twice | **Yes** |
| D2 | **Discovery Phases 2a (outline API), 2b (public `/explore/collections/{id}`), 1b (simpler card)** (`:653`) | None | Not built (`frontend/app/explore/collections/` absent) | Phase 0; "after the LLM migration stabilizes" (plan :704) | Overlaps the "real set preview" Fable proposes for first-session; adds anonymous public-catalog reads on a database that has been killed by catalog read bursts | **Reconsider as an optional v1 set preview** limited to the adoption path, or keep post-v1; any public page needs the existing load measures | **Yes** |
| D3 | **On-demand exam pool** (`:659`; `2026-11-16-on-demand-exam-pool-investigation-and-proposal.md`) | None | Not built (no owner-role guard in `ExamQuestionPoolService`; overlay still says "Please keep this page open", `quiz-generation-overlay.tsx:24`) | Separate approvals for its two workstreams; owner read of `EXAM_POOL_PREWARM_ENABLED`; triage of its risks R1, R2 | Backend part depends on which model the pool route ends on (v0.182.0); frontend preparing-screen part overlaps v0.182.0's proposed "paused" state and v1's honest activity states | **Reconsider after v0.182.0 closes**; merge its UX half into v1's activity-state copy | **Yes** |
| D4 | Standalone Progress page rebuild (Fable first-pass stage 1) | None (proposal) | Proposal | — | 8 plan views in 30 days [D] | Fix and re-word in place; no rebuild in v1 | Direction |
| D5 | Memorisation joined to "review due" (Fable 26) | None (proposal) | Proposal | — | 14 cards, none reviewed in 30 days [D] | Drop for v1 | No |
| D6 | Exam goals as a learner-facing feature (`user_exam_goals`) | Shipped | Shipped feature, 17 accounts [D] | L8 | Competes with exam date and primary plan; drives Progress "All subjects" | Remove from learner-facing UI, keep tables (L8) | **Yes** |
| D7 | `docs/product/EXAM_MODES.md` as a "locked contract" | Shipped doc | The phase-1 audit found at least eight contradictions with code (audit question I-10) | Owner ruling on which is authoritative | v1 regroups activities by purpose and changes plan-level test launches; a contradicted contract would mislead every brief | **Reconcile the doc to the code before M2's briefs** (docs-only) | **Yes** (L11) |

### Residual roadmap items (Backlog rows outside the November cluster, What's next, Future Directions, Known UX Fixes, Product Learning Loop)

Classified by a second read-only background pass of this session (line numbers as read on 2026-12-15; rows not opened by me directly unless marked [V]). **Excluded:** about 120 of roughly 360 rows whose own cells say Shipped, Released, Fixed, Resolved, Closed, Superseded or Discharged, and all `[CHECKPOINT]` reads. Rows `:622`, `:753`, `:779-781`, `:789` and `:853` look open but their own cells or the code show them closed (for the next kickoff to correct). "What's next" items 1-2 shipped; item 3 (quiz assignments) is explicitly not a candidate.

| Item | Line | Status | Class | Reason / disposition |
|---|---|---|---|---|
| Auth rate limiter keys on the leftmost `X-Forwarded-For` entry | 605 | Open, unverified | **A** | Security: login, signup and refresh limits may be bypassable. Verify, then fix in its own small release or ride `v0.183.0` if it is in the same review tier; owner decides |
| Repair ALE/PNLE adopters left short (pre-v0.161) | 666 | Not scheduled; production-write decision | **A** | Learner-data integrity on the same population as Workstream A; **fold into M1's recovery design** so one learner-confirmed path covers both |
| Guardian-consent **age threshold** also "pending counsel" (`application.yaml:299`) | (row 855 reads as shipped) | Live default | **A** | Joins A7: counsel owes both the wording and the threshold |
| 2026-11-11 non-deploy DB kill: build the lighter walker list read? | 952 | Open, no decision | A (ops) | Database stability; independent of v1; owner decision |
| Backend restart 2026-10-31, trigger unidentified | 609 | Open | A (ops) | Owner checks only |
| Admin page heavy on database memory | 608 | Open, unscoped | A/C | Read-only `pg_stat_statements` read first |
| `INACTIVITY` email effectiveness ("check the consent basis first") | 694 | Evidence read, no decision | A/C | A if the consent question is real; bears on v1's return loop. **Q7 shows the volume is real:** 931 inactivity sends to 147 recipients in 30 days, with no end date in code (section K, L15) |
| "Not started" wording product-wide | 665 | Judgment pending | **B** | Is the v1 "not tried" state (M3) |
| Review Set update panel grouped by Section | 701 | `[DECISION]`, not built | **B** | Part of M1's update card |
| Comprehensive Review Set Overhaul, Slices 0A/0B and 4-5 (structural updates) | 767 | 0A/0B owner-unstarted; 4-5 deferred | B/D | Slices 4-5 **are** "safe Review Set updates": reconcile with M1 rather than run in parallel |
| Product Learning Loop (framing) | 1260 | "Running, unverified" | B (framing) | v1's metrics are the instrument this loop lacks |
| **Official update placement revisions** (retroactive terms/renames) | 668 | Not built | **D** | It names delete-and-recreate as "the only route" to add terms to live Official sets — **the exact pattern that strands adopters**. Must carry the P0 caution now (no delete-and-recreate; structural changes wait for M1, after which they are made in place); superseded by M1 |
| Review Sets first-class, Slices 2-5 | 808 | Open, "targeting v1.0.0+" | D | Overlaps v1 directly; reconcile into the milestones |
| Adaptive Practice as recommendation engine (later slices) | 856 | First slice shipped | D | Overlaps Home next step (M2) |
| Companion Guidance Doctrine, later phases; Personalization (Runtime Companion) | 910 / 909 | Shipped doctrine / parked | D | Overlap guidance and next step; both wait on a "Primary vs Focus" question that v1's one-goal decision (L8) answers |
| Companion Live Milestones / App Shape Core (Struggle Map) | 900 / 899 | Candidate / held | D | Overlaps honest progress (M3) |
| Note Detail readiness tab | 920 | Blocked (mobile design) | D | Overlaps progress surfaces; re-scope after L7 |
| Subject Review cross-note consolidation | 691-692 | Audit DEFER | D | Overlaps the multi-subject plan page and W-C subject summaries (post-v1) |
| Onboarding coverage-gap capture | 916 | Deferred | D | Overlaps onboarding intent (M4) |
| Smart Review Planning (`docs/claude-prompt/fable-out/01-07`) | 892 | Parked, evidence gate | D | Planning wizard and curriculum pipeline compete with v1's simpler next step; keep parked |
| Future Directions block | 1134-1253 | Stale (row 921 says it needs a fresh audit); partly shipped | D | Re-audit after v1; Lesson Plan, billing self-serve, connected accounts and persona filtering are unrelated to v1 |
| Statement-pair verifier activation | 633 | Built, switches off | C | `v0.182.0` anti-drift forbids touching it |
| Messaging Architecture, remaining surfaces | 872 | Partly un-actioned | C | Copy follows what v1 actually does |
| Manual Official-coverage sprint; journey owner work (BSIT/BSCS/BSCpE, R4 pilot) | 893; 604, 648-651 | Conditional / owner-run | C | Curation time; **any curation follows P0** |
| Supporter progress audit / quiz assignments; Learning Connections Phase 5 | 762-763; 854 | Unscoped / uncommitted | C | Permission substrate; post-v1 |
| Quota legibility; Challenge Quiz Phases 2-3; template mismatch after regeneration; regeneration not structure-preserving; retention budget starvation | 851; 628-629; 844; 877; 675 | Various, open | C | Not needed for v1 criteria |
| Curator data hygiene (contaminated titles, Hydraulics cleanup, section repair, owner-check SQL) | 721, 723, 725, 809 | Owner/curator actions pending | C | **The Hydraulics cleanup deletes 10 source notes; its own `:192-194` warns adopters cannot receive the replacements** — run only under P0 thinking |
| Metadata architecture (Target Audience retirement, academic levels as programs, one catalog, overlapping representations, Publishing Settings) | 833, 834, 839, 860, 863, 866 | Proposed / `[DECISION]` | C | Not learning flow |
| Engineering hygiene (bulk-generation attribution, L9 H2 schema, quota race, H6 identity, question-quality flag, H4 re-scan) | 667, 862, 728, 679, 683, 636 | Unscoped / residual | C | Re-opens with migration and cost work |
| Long tail (Photo Capture, Parent Digest, Offline, Bulk Teacher, Listen/Bilingual, PDF, social proof, deeper nesting, SEO P1/P3, user interviews, others) | 881-931 range | Held / parked | C | Unrelated to v1 (user interviews are worth reviving for the J3 tests) |
| Dual-AI workflow | 637 | Process | n/a | Not product work |
| Known UX Fixes | 1254 | Only item shipped | — | Nothing open |
| "Not releases, but owed": ALE curator pass | 124 | Says unblocked; whether it ran is unrecorded | **Cannot verify** | Needs an owner answer; any further ALE curation follows P0 |
| "Not releases, but owed": healthCheckPath | 127 | Done (row 732) | — | — |

**Reshape plans in progress.** The background pass found **no file in `docs/curriculum/` planning to delete or recreate Subject Plans of ALE, LET, CPALE, PNLE or CELE**, no untracked curriculum files, and no board-exam curriculum commits since September 2026. But two documents point curators the wrong way and should carry the P0 caution before any further reshape: Backlog row `:668` (delete-and-recreate as "the only route") and `docs/gpt-contexts/REVIEW_SET_SHAPING_CONTEXT.md:38-48` (warns that removals are immediate and updates additive-only, but not that deleting a published Subject Plan cuts adopters' update link). `docs/curriculum/LET_COMPREHENSIVE_REVIEW_MASTER_PLAN.md:32-35` records the LET rebuild into six Subject Plans "rather than preserving the old four-bucket NoteLib structure" — consistent with the owner's stated cause of the LET damage.

### Housekeeping found by this triage (for the next kickoff scan; not edited here)

- `docs/claude-findings/2026-12-13-current-state-product-learning-flow-audit.md`, `…-learning-os-ux-review-fable.md` and this blueprint are untracked and have **no Backlog row**; the Phase 0 parked note (`2026-11-16-parked-phase0-cumulative-patch-apply-at-signoff.md`) and the four Phase 0 `.patch` files are untracked, unindexed, and the note is stale (all its items committed in `b8b8d070`, `212b0894`, `e210c690`).
- Rows `:654` and `:655` (Phase 0) are stale as described in A5. Rows `:641-642` still read "NOT YET DEPLOYED"; `:614` still says its +24 h read is due although `CLAUDE.md` records it passed.
- `2026-11-05-creator-profile-freshness-plan.md` shipped in `v0.180.0` (`server-public-profiles.ts:24,46,93,104`) and is a candidate for `docs/claude-plans/done/`.

## H. Proposed Release Sequence

**No calendar dates are assigned.** Each step starts when its dependencies are met; the fixed external date is the model retirement on 2027-01-14, and `v0.182.0`'s own note plans its fallback switches for 2027-01-04 to 01-06.

### H0. Now — no release, no code
- **P0 interim curation rule** adopted by the owner (L3).
- ~~**Read-only data requests Q1-Q8**~~ **Done 2026-12-15** (Appendix 3); sections A, F, H, J, K and L updated.
- **Owed owner reads** (G-A3, G-A8), in particular the retention-email read, which Q7 makes more pressing (L15).
- **Validation environment prepared** (section M step 3), without production writes.

### H1. `v0.182.0` — Remaining Interactive LLM Migration (unchanged)
Finish or safely contain the migration under its own rulings. **Exit for this blueprint's purposes:** the owner's switches made and watched (or each route's disposition recorded), and no deploy owed. If the owner rules Q2-B (close as a labelled fallback, evaluation continues in a named follow-up release), that follow-up is a Group A item; it is mostly test-harness and documents, does not touch the files below, and the owner decides whether it takes the next number or follows the stabilization release.

### H2. `v0.183.0` — "Safe Review Set Updates" (bounded stabilization) [P]

| Item | Area | Why here |
|---|---|---|
| 1. Phase 0 publication boundary (A5) **and** adopter-aware guard on delete / unpublish / detach (A4, P1), designed as one change | Backend `NoteCollectionService` + builder UI | Same methods; stops the 74-of-136 pattern growing, and the next occurrence would hit active adopters [Q8] |
| 2. Honest update-card text for copies whose subjects no longer exist (F3 P3.4) — **lowest priority; first to move to M1** | Frontend copy | A returning learner should know subjects will be added beside theirs; no affected learner is studying today [Q4] |
| 3. Board Exam Redo Missed confirmation (A6), own PR | Backend `ChallengeQuizService` + collision copy | Live learner-data defect; lands after v0.182.0's Board Exam route switch |
| 4. Guardian-consent wording (A7), **only if counsel wording exists** | Frontend copy | Placeholder legal text |

- **Size:** three items plus one conditional — at the top of the project's preferred release size, in two separate areas; the owner may split item 3 into its own release.
- **Verification tier:** one scoped cold falsification agent (an authorization/publication boundary and production-data semantics move), plus a real-request `MockMvc` test for each changed endpoint.
- **Deploy ordering:** the guard alone adds a 409 response to an existing endpoint and removes nothing, so for it backend-first is safe (an old frontend shows its generic delete error). **Phase 0 changes more** (per its plan: `parentCollectionId` always null on the public response, cascades on unpublish, delete and detach), so the release's deploy-ordering statement must be written from Phase 0's own plan at kickoff, not from this line.
- **Preconditions:** `v0.182.0` closed and watched; Phase 0's Preview spike authorized; no deploy within 24 hours of a non-deploy database kill.

### H3. v1 milestones — ordinary numbered releases, each deployed and watched [P]

| Milestone | Proposed release | Contents (section G-B) | Gate before kickoff |
|---|---|---|---|
| **M2 — Start and continue** (first, revised 2026-12-15) | `v0.184.0` | B2 multi-subject plan page; B3 Home next step and resume; B4 previous/next; next-step event | Browser confirmation of the defects on a learner-role account; L11 (note-editing rule) answered |
| **M1 — Updates that keep your work** (second, revised 2026-12-15) | `v0.185.0` | B1 learner-confirmed restructure (moves applied note by note; supersession only as fallback); B8 "update applied" event; curator view of orphaned source subjects | ~~Q1-Q3, Q6 read~~ done; L5 decided, including L5(e); Fable design of the preview/confirm card; feasibility review of whether a table is needed and of the unique-index and session-anchor handling |
| **M3 — Honest progress** | `v0.186.0` | B5 concept states, needs-work list, Weak Areas rebuild, Progress fixes; "what changed" note for returning learners | L7 decided; needs-work query measured at 0.1 CPU |
| **M4 — First session** | `v0.187.0` | B6 intent through signup, adoption asks the date, copy truth, tip cleanup; D1 folded in | L9, L10 decided; entry paths validated |
| **M5 — Learning OS Foundation** | **`v1.0.0`** | B7 one goal; B9 accessibility and mobile pass; chosen optional items; end-to-end validation against section J | Every section J criterion met on test accounts |

- **M2 before M1 (changed 2026-12-15 by Q1 and Q4).** The first version put M1 first so that M2's plan page would not be designed around split subjects, and said M2 could go first if few affected learners still study. The data meets that condition and removes the original reason: **0 of 72 affected learners completed a session in 30 or 90 days [Q4], and at most 1 copy holds a split [Q1]**, so M2's page will almost never show one. M2 instead serves the cohort that is actually arriving: 131 first-time adopters in 180 days, of whom 79 did not complete a session within 7 days [Q8]. M2's page must still render a stale copy sensibly (old subject titles, an update card); M1 then changes structure under a page that already works. **Re-check before M1 is dated:** if Q4 is re-run and affected learners have returned, M1 moves back up.
- **Milestone labels keep their content names** (M1 = updates, M2 = start and continue) so that references elsewhere in this document stay valid; only the order and release numbers changed.
- **Staged exposure inside a milestone:** where a release changes what existing learners see or own (M1 restructure, M3 changed numbers), ship behind a server switch that the owner turns on after a learner-role test account passes; the switch save is a Render redeploy and is the owner's.
- **No big-bang:** each milestone is useful alone and can stop the sequence without leaving a half-built state. The **v1.0.0 number is given to the release that meets section J**, whichever milestone that is; if M4 meets it, M5's leftovers move post-v1.
- **Feasibility assessment (no dates):** five sequential releases, each with design → brief → implementation → audit → deploy → +24 h and +72 h reads, on a solo-owner project whose review time is also needed by `v0.182.0`. The largest unknowns are M1 (whether a table is needed at all after Q2, applying moves safely, curator visibility) and M2 (whole-set exam launch without a note anchor; the 4,000-line collection page). Recommend dating milestones only after step 5 of section M.

### H4. After v1
Resume group C in this order unless evidence changes it: SEO S0 read (any time) → cost re-baseline after the switches → Board/Long Exam follow-up remainder → Discovery 2a/2b if not taken as the v1 preview → distractor feedback → Challenge Quiz quality → community collections and shareable notebooks → goal switcher and plan-kind behaviour.

## I. Scope Boundaries

### Essential v1 scope
Group G-B (B1-B9), with group G-A items shipped first. Concretely: safe structural updates for adopted sets; multi-subject plan page with whole-set actions and a real next step; Home that performs and resumes; previous/next within a plan; four concept states with evidence and a needs-work list that leads to practice; Progress fixes in place; intent kept through signup; untrue copy and generic tips removed; plan + date as one goal; accessibility and mobile pass; instrumentation for the v1 metrics.

### Optional v1 scope (taken only if a milestone has room, never by enlarging one)
Notebook presentation and one-field creation; reading mode; term-first course plans; Library split (written by me / from my plans / not in a plan); one-question entry for visitors with no intent; a set preview on the adoption path (D2); Profile/Settings consistency; Learning connections introduction; Progress in the mobile tab bar (test first); content-based plan nouns (only if the L9 test supports them).

### Out of scope for v1 (post-v1 or not planned)
New AI generation pipelines (subject summaries, new question types); a conversational learning companion or second assistant; a knowledge graph or prerequisite model; a course marketplace; community collections and shareable personal plans; a goal switcher and multi-goal management; inferring profile type; keying behaviour to plan kind; renaming activity modes; joining Memorisation to review due; an expanding-interval review model; an exam-readiness prediction; new backend entities for goal, workspace or journey; any merge of exam date, exam goals and target date in the database; any pricing, entitlement or quota change; database upgrade, paid service or new infrastructure; teacher-side redesign; Challenge Quiz quality work; any change to `v0.182.0`.

### Scope-control rules [P]
1. Each milestone carries three or four items; an addition displaces an item or waits.
2. A new item enters v1 only if it is needed to meet a section J criterion.
3. Every learner-visible change names the criterion it serves.
4. Anything touching learner-owned data carries the F4 invariants.

## J. Acceptance Criteria

All criteria are checked on **learner-role test accounts** (never an administrator or a curator account, whose self-adopted sets have no Study Packs [V-F: `NoteService.java:354, 396-401`]), at desktop (about 1280 px) and mobile (about 390 px) widths, in light and dark themes, on a non-production stack unless the owner authorizes production test accounts (L13). "Pass" means every listed condition holds. **No retention or learning-effectiveness improvement is claimed by passing these.**

| ID | Outcome | Scenario | Pass conditions |
|---|---|---|---|
| J1 | **First learning session** | Visitor starts from (a) an exam hub, (b) the published-sets list with and without a highlight, (c) a public note's set callout, (d) a public note's "Quiz yourself", (e) no intent; signs up by email and by Google | Lands in the material they chose (never a different set matched by program); the first screen offers one primary start action that opens a note to read or practise; a learner with own notes reaches a ready Study Pack and a first question; a learner with no ready-made set for their program is told before choosing, not after |
| J2 | **Multi-subject review** | Learner adopts an official multi-subject set | From the set's top page, without opening a subject page: whole-set practice starts; the eligible test starts (per existing plan gates); "Continue" opens the next untried note; each subject row shows coverage and needs-work; a started whole-set session samples notes from more than one subject |
| J3 | **Return and resume** | Learner leaves a session unfinished (each mode), returns next day; separately, returns with due and needs-work concepts | Home's first block offers to resume, for every learner profile; with nothing unfinished it offers review-due or continue with a stated reason; the button opens the step itself, not the plan page |
| J4 | **Understanding and practice** | Learner studies a subject note by note; misses a concept twice | Note shows its position and previous/next; the primary action follows the note's state; the needs-work item names the notes that teach it; after repeated misses "Read the note" is offered beside "Practise again" |
| J5 | **Progress and weakness** | Seeded account with concepts in each state, including wrong-only | Each concept shows the same state and words on note, plan, Home and Progress; a wrong-only concept is "needs work", never "not started"; nothing shows a percentage or ring when there is nothing to measure; "Practise these" starts a session containing those concepts; the result names which moved; Progress can reselect a multi-subject plan; (if L7 approved) no "% ready" remains. *2026-12-15: also: the note and its Subject agree because nothing merges by name (D2); a blank-only concept is not "needs work" for new answers (L7.5); new Challenge and Board Exam scores count every question, with legacy scores marked (D1)* |
| J6 | **Safe collection updates** | Local stack only. Because the guard will refuse to delete an adopted subject through the app, the stale-copy state is **seeded directly as a local test fixture** (a learner copy whose Subject Plan points at a source id that does not exist, in both the unapplied and the already-split shapes); fixtures also include a source note dropped from the set and, separately, a curator moving notes between two existing subjects in place (the future restructure path); a learner with own notes, removals and an unfinished plan session previews and applies. (Production has none of those customisations today [Q2, Q3, Q6]; the fixture includes them because the invariants protect future copies.) | Guard returns 409 for a published subject or set with adopters; invariants I1-I8 hold (automated PostgreSQL tests); nothing changes until the learner confirms; afterwards one plan per current subject, every held note in the subject that holds its source note, same note ids, sessions and ConceptHealth intact; notes no longer in the set are kept where L5(e) says; an existing split copy (Q1 shape, at most one in production) ends with one plan per subject and no loss |
| J7 | **Accessible learning experience** | Keyboard-only and screen-reader runs of J1-J5; mobile runs | All journeys completable by keyboard with visible focus; primary actions and concept states have accessible names; no state is conveyed by colour alone; contrast meets WCAG 2.2 AA in both themes; no horizontal scroll at 390 px; terminology checked with 5-8 learners (Fable J3 method), results reported to the owner, who decides |

### Metrics to instrument (no targets) [P]

Common exclusions: role other than `USER`; accounts the owner lists as test, curator or staff; self-adoptions (a curator adopting their own set). Calendar day in one stated time zone (owner to confirm; Asia/Manila suggested by the user base). **Pre-v1 baseline for M-1 [Q8]: 52 of 131 (40%).** That is accounts whose first learner copy of an official set was made between 180 and 7 days before 2026-12-15, counting those who completed a session of any mode within 7 days. Its limits: the owner's test, curator and staff accounts are excluded only if their role is not `USER`, so the owner should confirm none are in it; the session need not be on a note of that copy (M-1's strict variant is not measured); it is one 180-day pool, not the rolling 30-day cohorts M-1 specifies, so month-to-month variation is unknown; and with 131 accounts, a few learners move it by several points. **No target is set from it.** The Fable funnel (63 of 135 adopters ever completed a session, 13 on two or more days [D]) is lifetime and unwindowed, so it is context, not a baseline.

| Metric | Denominator | Numerator | Window | Needs |
|---|---|---|---|---|
| M-1 First session after adoption | Accounts whose first official-set adoption falls in the period and is ≥7 days old | Completed session within 7 days of adoption (strict variant: on a note in that copy) | Rolling 30-day adoption cohorts | Existing tables (Q8 shape); baseline 52/131 over 180 days [Q8] || M-2 Eligible learners reaching a first session | Accounts that completed onboarding or acquired material (adopt or copy) in the period | Completed session within 7 days of that event | Rolling 30-day cohorts | Existing tables |
| M-3 Meaningful return | Accounts whose first completed session falls in the period, ≥14 days old | A completed session on a different calendar day within 14 days | Rolling 30-day cohorts | Existing tables |
| M-4 Update success and preservation | Adopted copies shown an available update in the period | Applied; plus count of invariant violations (expected zero — any non-zero is a defect, not a rate) | Per release | **New event** (B8) |
| M-5 Next-step engagement | Home and plan-page views where a next step was shown | Next step clicked and that activity completed the same day | Per release | **New events** (B8) |

All are authenticated-event or table counts; public web analytics are about 97% automated traffic (`CLAUDE.md`) and are not used. Each new aggregate read is sized against the database first.

**M-4's denominator cannot come from notifications.** None of the 64 `REVIEW_SET_UPDATE` notifications was clicked [Q5], and a notification records a click, not a view, so "was notified" would not mean "saw the update". M-4 counts copies whose plan-page update card was displayed, which needs the new event.

## K. Dependencies and Risks

| Area | Dependency or risk | Mitigation [P] |
|---|---|---|
| Release coordination | `v0.182.0` owns the deploy calendar to at least 2027-01-14 and may spawn a follow-up; owner review time is shared | Nothing ships before H1's exit; planning steps 1-5 run in its tail only when its rulings are not waiting |
| Backend reads | Needs-work list, plan-scoped next step and per-subject counts are new aggregate reads on a 256 MB / 0.1 CPU database that has been killed by read bursts | One bounded query each; PostgreSQL harness (`NativeQueryPostgresIntegrationTest`); measured at 0.1 CPU before merge; no per-note fan-out |
| Data preservation | M1 changes adopted-copy structure. Production today: 3,022 notes in 74 copies of 72 learners; no learner-authored notes, created subjects, removals or anchored sessions among them [Q1-Q3, Q6] | Learner-confirmed only; invariants I1-I8 as real-PostgreSQL tests; full or scoped cold falsification review (production-data semantics); owner switch |
| Migration | **Possibly none** after Q2: the note-level path uses existing columns (hypothesis for feasibility). A supersession table is needed only for the fallback | If one is added: small, additive; no backfill of learner rows; curator mappings recorded through the app by the owner, never by Claude |
| Unique index | `(owner_user_id, source_plan_id)` (V76) constrains re-linking and rules out re-adopt recovery | Restructure works in place. Feasibility chooses, per stale subject, between **re-linking** the learner's old Subject Plan to a current subject (keeps the subject id, so completed sessions anchored to it keep their plan link) and **creating a counterpart** as today's apply does, then removing the emptied old subject only if nothing anchors to it. Re-linking cannot be used where the learner already holds a counterpart of that current subject (the unique index), and in a split it can serve only one of the several current subjects the old one maps to. Explicit test for the already-split case |
| Session anchoring | Deleting a learner Subject Plan deletes its unfinished plan-scoped sessions (`NoteCollectionService.java:1573-1576`) | Restructure never deletes an anchoring plan; it moves placements |
| Entitlements | Whole-set test and practice must keep existing gates [A]: Board Exam is Pro **and** shown only to Exam Reviewers (10/month, each also uses a Challenge); Long Exam Pro; multi-note Challenge Free 2/month with at most 3 source notes, **picked from the plan's own notes, which a multi-subject top page does not have**; Adaptive Practice Free 3 / Plus 10 / Pro 30 per month, so every "Practise these" spends one; due timing Plus/Pro. So "take a test across the whole set" has **no Free-plan path today** on a multi-subject set | Re-check each action against `FeatureGateService` at design; decide what Free learners are offered on the top page **without** changing a quota (the owner's call if any change is wanted); disabled text names the real reason; Home must not push a Free learner into spending their last Adaptive session without saying so |
| Production operations | Every backend change redeploys Render; frontend and backend deploy through two integrations and can skew | Separate deploy approval; `scripts/check-deploys.sh` after merge; deploy-ordering statement per release; +24 h and +72 h reads |
| Testing | Component tests mock the API layer; controller tests can bypass content negotiation; the owner's account cannot show a learner's adopted set | Real-request tests for new endpoints; learner-role test accounts; browser validation before visual work |
| Curation | Until the guard ships, only the rule protects adopters | P0 now; adopter count read before any reshape |
| Product | Numbers change meaning for existing learners (M3); proposals untested; very small active population for validation | "What changed" note; test-first items in optional scope; qualitative sessions (5-8 learners) rather than A/B tests |
| Privacy | Test accounts, screenshots and events | No real learner data touched; events carry ids and counts, never note text; test accounts excluded from metrics |
| Scope | v1 becoming an unlimited backlog | Section I rules; each milestone 3-4 items |
| Retention email volume (**observation, not a finding**) | In 30 days, 931 inactivity emails went to 147 recipients (about 6 each) and 754 due-concept digests to 162 (about 5 each) [Q7]. In code, an inactivity email goes to a verified, opted-in account with past study and no meaningful activity for 3 days, at most once every 3 days, **with no end date**: the code has no cap on consecutive sends or on how long ago the learner left [V: `RetentionService.java:173-194`; defaults `application.yaml:589-590`, `RETENTION_INACTIVITY_DAYS` / `RETENTION_INACTIVITY_COOLDOWN_DAYS`, whose production values were not read]. About 6 sends per recipient per 30 days is consistent with that cadence. The only other path to inactive accounts, `ReEngagementCampaignService` (30 days inactive), is a one-time, admin-triggered campaign for marketing opt-ins and sends at most once per account (`:29-31, 75-79`), so it is not a second recurring sender. Together these sends (1,685 in 30 days, about 56 a day) take a large share of the one daily budget all retention types share (`RetentionService.java:88-94, 538-542`: default limit 100 minus a transactional reserve; the code comment at `RetentionEmailScheduler.java:31-32` says inactivity alone saturates it). Q7 did not count `KNOWLEDGE_IMPACT_DIGEST`, which also draws on that budget. The 72 affected learners have completed no session in 90 days [Q4]; whether they are among the 147 was not measured. **Limits:** `email_log` records sends, not deliveries, opens or returns, so these figures cannot show the emails are ineffective, harmful or unwanted. Unsubscribe links and an opt-in flag exist (`RetentionService.java:174, 499`). **The concern** is that the largest outbound channel goes, indefinitely, to people who stopped studying and land on a Home page that M2 has not yet fixed, which bears on sender reputation and learner goodwill, and on the consent question row `:694` already raises | Owner read of opens and returns (G-A8, row `:694`) before M2's design is final; any cap or schedule change is a product decision (L15), not v1 scope |
| Unknowns | Why learners stop after one session; whether retention emails bring anyone back; whether the 147 inactivity recipients include the 72 affected learners | A handful of conversations with adopters who stopped (Fable L11) is worth more than further counts; the owner's retention-email read |

## L. Open Product Owner Decisions

**Effect of the 2026-12-15 production results on these decisions:** L5 and L6 changed (marked), L15 is new, and L1-L4 and L7-L14 are unchanged. L4's recommended scope is the same; only the priority of the update-card text inside it moved down.

**Numbering note:** L1-L15 are this blueprint's own. They do not match the Fable review's L-numbers (Fable L7 = consent wording, here L12; Fable L12 = recovery of existing copies, here L5; Fable L13 = deletion guard, here L4).

**Approving a direction here is not implementation authorization.** Each milestone still needs, in order: design approval, a feasibility sign-off, a kickoff, a brief, the owner's implementation authorization, and a separate deploy approval.

### Direction (approve or amend)
- **L1. Adopt v1.0.0 "Learning OS Foundation" as the next major milestone, delivered as Strategy B in staged releases, with the version number given to the release that meets section J.** *Recommended: approve.* Alternative: a single v1.0.0 release (higher risk, longer without feedback) or no v1 framing (keep incremental fixes; loses the organising goal).
- **L2. Release sequence H1 → H2 → M2 (`v0.184.0`) → M1 (`v0.185.0`) → M3 → M4 → M5** (order of M1 and M2 swapped 2026-12-15, see L6), including where a `v0.182.0` follow-up evaluation release goes if Q2-B is ruled. *Recommended: approve; the owner places the follow-up.*

### Learner data and integrity
- **L3. Adopt the interim curation rule now** and record it in `CLAUDE.md` and `docs/curriculum/` (owner edits). *Recommended: yes, today.*
- **L4. Stabilization scope.** (i) guard only; (ii) guard + Phase 0 as one design; (iii) plus Redo Missed as a separate PR; (iv) plus consent wording if available. Also: whether unpublishing an official set with adopters is blocked or requires an explicit acknowledgement naming the adopter count. *Recommended: (ii) + (iii) + (iv)-if-available; delete blocked, unpublish requires acknowledgement.*
- **L5. Recovery for affected copies (changed 2026-12-15).** (a) message only; (b) Fable's one-step switch (feasible only in place, which makes it (c)); (c) learner-confirmed restructure, **now with notes placed one by one by their exact source, and curator-recorded supersession only as a fallback for replaced notes** (F3 P2); (d) automatic migration. Sub-decisions: (i) offered vs automatic; (ii) keep "Add N new topics" available meanwhile with honest text vs hold it; (iii) offer the curator's order; (iv) build the supersession fallback in M1 or only when a replaced note is found; **(e) new: where the notes whose source is no longer in the set go (144 today [Q2])** — kept in a clearly labelled subject in the learner's copy, kept in the old subject (whose title may now mislead), or the learner chooses in the preview. *Recommended: (c); offered, not automatic; keep the button with honest text; curator's order as a separate opt-in; (iv) defer the fallback until the curator's view (P2) shows replaced notes exist; (e) a single clearly labelled subject, worded in the Fable design step, never deleted.*
- **L6. Milestone order (changed 2026-12-15).** *Recommended now: M2 (start and continue) before M1 (updates)*, because none of the 72 affected learners completed a session in 90 days [Q4] and at most one copy holds a split [Q1]. This holds only while the P0 rule is followed (no split, merge or delete-and-recreate of a published subject before M1 ships); if the owner needs a structural change sooner, M1 moves first. Re-run Q4 before M1 is dated; if affected learners are back, M1 moves up. The previous recommendation was M1 first, conditional on Q4.

### Learner-facing semantics
- **L7. Retire "% ready" and adopt the four-state vocabulary** (not tried · needs work · recalled recently · due again) with test scores as the only "readiness" evidence. *Recommended: yes.* Cost: losing one motivating number; risk of keeping it: learners trusting it before a licensure exam.
- **L8. Goal = primary plan + exam date; exam goals leave the learner-facing interface** (tables kept). *Recommended: yes* (17 accounts use exam goals [D]).
- **L9. Plan nouns:** test content-based nouns before changing; v1 minimum removes contradictions. *Recommended: test first.*
- **L10. Onboarding:** intent-first for arrivals in v1; keep the existing steps for no-intent visitors; profile-type inference post-v1. *Recommended: yes.*
- **L11. Two contradictions to settle before M2's briefs:** which note-editing rule is correct after generation (audit question I-9: one screen says locked, another says editable), and whether `docs/product/EXAM_MODES.md` or the code is authoritative where they disagree (audit question I-10, at least eight contradictions). *Recommended: the code describes current behaviour; reconcile the documents to it unless the owner wants the documented behaviour built.*
- **L12. Guardian-consent wording and age threshold** from counsel, or hide the guardian-consent path until they exist. *Owner/counsel action; independent of v1.*
- **L12a. Security row `:605`** (auth rate limiter trusting the leftmost `X-Forwarded-For` entry): verify and schedule ahead of v1. *Recommended: verify now (read-only); fix in `v0.183.0` or its own release.*

### Process and roadmap
- **L13. Validation environment.** Local or Preview stack with a synthetic seeded official set first; production test accounts only if the owner creates them, labels them, excludes them from metrics, and accepts that adopting a set increments its public adoption count. *Recommended: non-production first.*
- **L14. November plans:** fold Phase 1a into M4; reconsider Phases 2a/2b as an optional v1 preview or post-v1; revisit the exam-pool proposal after `v0.182.0`; SEO and cost-measurement reads may run any time, their code phases post-v1. *Recommended: approve these dispositions.*
- **L15. Retention email review (new 2026-12-15, from Q7).** Inactivity emails have no end date in code, and 931 went to 147 recipients in 30 days (section K, which states the limits). (a) No change; (b) the owner reads opens and returns first (G-A8, row `:694`, read-only) and then decides; (c) cap consecutive inactivity emails, or stop after a period of no response, now. *Recommended: (b), before M2's Home design is final.* Any cap or schedule change is a product decision of its own: it is not v1 scope and not part of `v0.183.0`, and changing the cadence through an environment variable is the owner's Render save, never Claude's.

## M. Next Planning Steps

Each step ends with an owner review; none implies the next is authorized.

1. **Product Owner review of this blueprint.** Decide L1-L15 (direction only). Output: the decisions recorded in a dated decision note. *Gate: owner.*
2. **Production data — done 2026-12-15.** Q1-Q8 ran read-only and the blueprint was updated in place (Appendix 3). **Still owed:** the owner's retention-email read (L15); a re-run of Q4 before M1 is dated; and confirmation that no test, curator or staff account with role `USER` is inside the Q4 and Q8 counts.
3. **Targeted visual and learner validation.** On a non-production stack with learner-role test accounts (and production test accounts only under L13), run Fable's J1 checklist (multi-subject page, Home resume and due card, wrong-only concepts, selector, Weak Areas, entry paths, tips, consent text) with these synthetic profiles:

   | Profile | Set-up | Checks |
   |---|---|---|
   | V1 New Exam Reviewer, Free | Signs up from the LET exam hub; adopts the multi-subject official set | Intent kept; landing page; top-page actions and disabled text; Free-plan test path |
   | V2 Same, Pro | As V1 on Pro | Board Exam launch from the top page vs a Subject Plan page |
   | V3 Student, own notes only | Imports three files, groups them into a plan | Own-notes path; plan page for a single-level plan; "Continue" target |
   | V4 Student, degree-year set | Adopts a BSCS/BSIS/BSIT 1st Year set | Term grouping; plan noun; whole-plan actions |
   | V5 Returning learner | One unfinished session of each mode, due and wrong-only concepts seeded | Home resume and due card per profile; Progress states; Weak Areas |
   | V6 Stale-copy learner | Local fixture of the stale-subject state (unapplied and already-split) | Update card text; what "Add N new topics" produces |
   | V7 Supporter / learner pair | Learning connection invitation | Consent text; introduction |
   | All of the above at about 390 px | — | Mobile layout, tab bar, primary action visibility |

   Claude in Chrome only if the owner enables it, in a separate Chrome profile, never on the administrator account. **No real learner data is touched.** Output: a validation report with screenshots kept outside the repository. *Gate: owner.*
4. **Fable design refinement** for M1 (update preview and confirmation) and M2 (plan page and Home) only, using step 3's evidence and `docs/product/VOICE_AND_TONE.md`. *Gate: owner and Product UX.*
5. **Technical feasibility review:** the note-level restructure (applying "moved" changes) and whether it needs any table, the supersession fallback, and both against the unique-index and session-anchor constraints; whole-set exam launch without a note anchor; bounded needs-work and next-step queries measured at 0.1 CPU; the combined Phase 0 + guard design; the invariant test plan. Output: sizing and a dated sequence. *Gate: owner.*
6. **Roadmap approval.** The owner approves the sequence; the next kickoff adds Backlog rows for both audits, this blueprint, the accepted dispositions and the stale-row fixes in section G. *Gate: owner's commit word.*
7. **Implementation brief preparation**, one release at a time, starting with the `v0.183.0` kickoff after `v0.182.0` closes; `advisor()` before each Codex prompt and again on each diff. *Gate: owner authorization per brief.*

## Appendix 1. Sources read, sources not found

**Read in full:** `docs/claude-findings/2026-12-13-learning-os-ux-review-fable.md` (1,451 lines); `docs/claude-findings/2026-12-13-current-state-product-learning-flow-audit.md` (724 lines); `docs/claude-plans/2026-12-14-v0182-schedule-and-fallback-product-ux-prompt.md`.

**Read in part (disclosed so the gaps are visible):**
- `docs/product/ROADMAP.md`: lines 1-200 (baseline, What's next, Prioritization Lens, Backlog Index preamble) and targeted rows; the remaining Backlog rows, Future Directions, Known UX Fixes and Product Learning Loop were read by this session's background passes (G, "Residual roadmap items").
- `docs/features/collections.md`: the source-update contract (lines 960-1039) and a search for delete, retire and move rules. It documents today's additions-only update and states that a detached adoption "does not create a replacement source relationship"; it has **no curator rule about deleting published Subject Plans**. Supersession (F3 P2) changes this contract, so M1 owes an update to this document.
- `RELEASES.md`: the `v0.182.0` header and planned scope (lines 1-31), not its Shipped log.
- `docs/releases/v0.182.0/OPEN_DECISIONS.md`: lines 1-68 of 111 (digest, owner decisions OD-01 to OD-18, engineering items to ENG-18).

**Read by a background pass of this session (findings re-labelled with its citations):** the Study Plan Discovery plan; the Phase 0 scope, its open-items verification, parked note and four patches; the Phase 1a scope; the Googlebot/SEO plan; the paid-tier LLM cost plan; the on-demand exam pool proposal; the next-releases sequence recommendation; the distractor-feedback and creator-profile-freshness plans; the open checkpoint rows.

**Code read directly by this session:** `NoteCollectionService.java` (`:760-839, 1091-1230, 1404-1603, 2350-2813, 2963-2968`), `NoteService.java:340-399`, `ReviewSetUpdateNotificationService.java:15-85`, `ProgressReportService.java:598-619`, `collection-detail-page-client.tsx:3525-3549, 3636-3745`, `study-plan-builder-page-client.tsx:935-982, 1337-1343, 2225-2258`, `plan-picker.tsx:25-75`, `AnalyticsEventType.java`, `RetentionEmailType.java`, migrations `V29`, `V72`, `V76`, `V83`, `V133`, `V134`, `V138`, `V139`, `V141`.

**Not found or not read:**
- No root-level `OPEN_DECISIONS.md` exists; the only one is `docs/releases/v0.182.0/OPEN_DECISIONS.md` (used).
- The brief's `ROADMAP.md` is at `docs/product/ROADMAP.md` (used).
- Not read: `docs/architecture/ARCHITECTURE.md`, `DATA_MODEL.md`, the ADRs, the rest of `docs/features/collections.md`, and the feature docs for onboarding, progress and dashboard. Behaviour stated here rests on code, not on those documents; where a feature doc disagrees with the code, the code is authoritative, and the feature-doc re-read belongs to each milestone.
- Not read: the preregistration and Revision 2.6 draft (not needed; v0.182.0 is not reopened).
- No Backlog row tracks the guardian-consent placeholder: rows `:792`, `:802`, `:854` and `:855` mention guardian consent for other reasons (configuration example, expired requests, the grant check, the age threshold).

## Appendix 2. Evidence ledger

| Category | Key items |
|---|---|
| **Verified implementation facts** (this session) | Source link has no FK and a unique `(owner, source_plan_id)` index; re-adopt returns the existing copy; update identity is the Subject Plan id; unmatched current subjects are added as new subjects; apply adds only and appends; unapplied structural changes re-report forever; delete checks only ownership, deletes unfinished plan sessions, and Goal delete promotes children; builder shows Delete on every subject; additions staged, deletions immediate; no "update applied" event; multi-subject top-level page has no plan practice (`items.length > 0`); "Continue" uses the latest-practised note; Progress picker filters to plans without children; wrong-only concepts resolve to "not practised" |
| **Verified by the background pass** | None of the November plans has shipped except creator-profile freshness; Phase 0 behaviour and its stale Backlog rows; Redo Missed defect live; SEO, cost and exam-pool code unchanged |
| **This blueprint's production results** [Q], 2026-12-15 | 74 copies with a stale subject, at most 1 possibly split; 72 affected learners, 0 with a completed session in 30 or 90 days; 3,022 notes in stale subjects (2,878 still in the current set, 144 not, 0 learner-authored); 0 anchored sessions; 0 removals, 0 learner-created subjects; 64 update notifications to 63 learners, 0 read or dismissed; 30-day emails: inactivity 931 to 147, due-concept digest 754 to 162, none of the other three types queried; M-1 baseline 52 of 131 |
| **Verified 2026-12-15 for the revision** | The update check reports held notes as "moved" with their current subject (`NoteCollectionService.java:2506-2523`); today's apply creates a counterpart linked to the current subject (`:2754`); inactivity emails have a 3-day threshold and 3-day cooldown with no end date (`RetentionService.java:173-194`, `application.yaml:589-590`) and land on the dashboard (`:186`); all retention types share one daily budget (`:88-94, 538-542`) |
| **Reported production observations** [D] | 135 adopters / 63 ever completed a session / 13 on 2+ days; 74 of 136 learner copies with a deleted-source subject (LET 42, ALE 28, CPALE 4); all 8 official sets multi-subject; 125/130 primary plans multi-subject; 215 Exam Reviewers; 17 exam-goal accounts; 395/2,753 wrong-only concept records; 8 Progress plan views in 30 days; Memorisation unused in 30 days |
| **Owner screenshots** [O] | Weak Areas 0% rows with a 6% bar; Progress selector losing LET; stray "← Review Set" back link; duplicated empty sentence (administrator account; not representative of learners) |
| **Learner-experience hypotheses** [H] | Learners read "% ready" as pass likelihood; one next step is preferred to many cards; the proposed next-step order; Read/Check/Practise/Test grouping helps; content-based nouns are clearer; Progress in the tab bar helps return |
| **Product Owner statements** [PO] | Positioning "Your notes become your study system"; Strategy B as working direction; cause of Workstream A (published Subject Plans deleted and recreated during expansion); finish v0.182.0 first; Settings is satisfactory (via Fable); guidance feels generic |
| **Unresolved decisions** | L1-L15; v0.182.0 Q1-Q4; audit I-9; counsel wording |

## Appendix 3. Production data requests

Written to `/private/tmp/claude-501/s/698617421590/scratchpad/planner-data-requests.sql` (eight SELECT-only aggregate statements; table and column names verified against the migrations listed in Appendix 1). **All eight were run read-only on 2026-12-15 by the launching session**, one at a time, and the results were handed to this session in `planner-data-results.md` in the same scratchpad. No statement in this blueprint is still pending production data.

| Query | Asks | Result [Q] | What it changed |
|---|---|---|---|
| Q1 | Learner copies with a stale subject, and how many also have a subject created a day or more after the copy (an applied split) | 74; 1 | F2.6: almost no applied splits; merging is an edge case in M1 |
| Q2 | Items in stale subjects: still in the current source / not in it / learner's own notes | 3,022: 2,878 / 144 / 0 | F2.4 answered; **repair design revised** (F3 P2: note-level placement); new L5(e) |
| Q3 | Sessions anchored to stale subjects, by status | None | Self-help hazard (a) has no current instance; the anchor check stays in the design |
| Q4 | Affected learners, and how many completed a session in 30 / 90 days | 72; 0; 0 | **Milestone order (M2 before M1), L6**; repair urgency lower (F5) |
| Q5 | Review Set update notifications to learners: sent, read, dismissed | 64 to 63; 0 read; 0 dismissed | Update-card text demoted within `v0.183.0`; M-4 must not use notifications |
| Q6 | Removal tombstones and learner-created subjects inside learner copies | 0; 0 | No customisation to preserve today; invariants unchanged (future copies) |
| Q7 | Retention emails sent in 30 days, by type | Inactivity 931 to 147; due-concept digest 754 to 162; weak-concept, weekly summary, unfinished note: none | **New observation** (K) and L15; W-B3 |
| Q8 | First-adoption cohort (180 days): completed a session within 7 days | 52 of 131 | M-1 baseline (J), with limits; supports prevention urgency |

**Limits that apply to all eight:** role `USER` only; "completed any session" means any mode, not necessarily on the adopted set; `email_log` records sends, not opens; a zero in Q4 does not show that these learners never visited, read without completing a session, or will not return; Q1's later-subject test cannot tell an applied update from a genuinely new subject.

**Still unverified after this revision:** the production values of `RETENTION_INACTIVITY_DAYS` and `RETENTION_INACTIVITY_COOLDOWN_DAYS` (only the code defaults were read); whether the 147 inactivity recipients include the 72 affected learners; email opens and returns; whether any test, curator or staff account with role `USER` is inside Q4 or Q8; whether any of the 144 notes no longer in the set were replaced by new notes; whether M1 can be built without a new table; and whether dormant affected learners visit without completing a session.
