# NoteLib — Learning OS: Product UX & Learning Experience Review (Fable)

**Date:** 2026-12-13 · **Type:** read-only design review and recommendation. No code, schema, data, environment or scope was changed.
**Status:** COMPLETE; revised in a second pass against three owner screenshots (section E0) and in a third pass against read-only production numbers (section "What the production numbers show"). Nine of the ten data requests were answered; Q3 timed out and is still open. A fourth pass added two further counts (section "Two further production counts"), a new top-rank finding (item 5a) and a new decision (L12). A fifth pass (2026-12-14) settled which screen affected learners see, widened that finding to 74 of 136 learner copies across three sets, and added item 5b, decision L13 and an immediate curation caution.
**Reviewed ref:** working tree on `feat/v0182-harness-eng-46-prefreeze-fixes`; the phase-1 audit established that learner-facing code is identical to `origin/main` `a928029b` (`v0.181.0`), and this review did not re-check that.
**Input:** `docs/claude-findings/2026-12-13-current-state-product-learning-flow-audit.md` (read in full), plus direct reads of the code named below.

## How to read this report

**No browser was available.** The first pass of this review had no screenshots. A second pass (same day) read three screenshots supplied by the Product Owner: the dashboard Weak Areas card, the Progress page with LET Comprehensive Review selected, and the Progress page after selecting BS Computer Engineering — 1st Year. **Those three images are the only rendered UI this review has seen**; statements checked against them are marked **[O]** and collected in section E0. Everything else is still reconstructed from code.

**The screenshots come from an administrator account** (Admin and Campaigns appear in its sidebar). Its plans and practice history may not resemble a learner's, so the images confirm how the screens behave, not how common a state is.

Every statement carries one of these labels:

| Label | Meaning |
|---|---|
| **[O]** | Directly observed in one of the owner's three screenshots (second pass). Limited to what is visible in the image. |
| **[V]** | Verified in code by this review (file and line given). Describes what the code does, not what a screen looks like. |
| **[A]** | Taken from the phase-1 audit, which read the lines directly (its section J5). Not re-read here. |
| **[A-s]** | Taken from the phase-1 audit, read only by its subagents. Not re-read here. No consequential recommendation rests on one of these alone. |
| **[S]** | Read by a research subagent of this review at the cited lines, not by me. |
| **[R]** | Reported by the Product Owner. Not seen by this review (in the first pass this covered the screenshots; where an image has since confirmed a report, the statement is now marked [O]). |
| **[I]** | Design inference from the evidence. |
| **[H]** | Hypothesis that needs learner testing or analytics before it is acted on. |

**[D]** marks a statement that rests on the production numbers read on 2026-12-13 (third pass). The first two passes marked such statements "pending production data"; each has been replaced with what the numbers show. One remains pending: the split of adopted versus self-built plans (Q3 timed out).

Nothing in this report is approved roadmap work. It proposes; the Product Owner decides.

## What the production numbers show (third pass)

Source: `fable-data-results.md` in the session scratchpad, read-only aggregates run for this review on 2026-12-13. Cells under 5 were reported as "<5".

**Limits that apply to every number here.** The counts are small. They include administrator, curator and test accounts unless a line says otherwise. They are counts of rows, not observations of anyone using a screen, so they can size a problem or rank it; they cannot show that a design is confusing or that a fix would work.

### The numbers

| # | Result [D] |
|---|---|
| Q1 | Onboarded accounts: Exam Reviewer 215 (108 with a primary plan, 133 with an exam date) · Student 81 (16 with a primary plan, none with an exam date) · Professional 7 · Teacher fewer than 5 |
| Q2 | 17 accounts have an exam goal (all active). Of those, 6 have a primary plan and 7 have an exam date |
| Q3 | **Not answered** (timed out twice) |
| Q4 | Accounts by number of top-level private plans: one plan 138 · two plans fewer than 5 · three plans fewer than 5 |
| Q5 | Primary plan is multi-subject for 125 accounts; not multi-subject for 5 |
| Q6 | Concept records: 2,753 rows across 158 learners. 395 answered and never correct. 35 missed twice or more in a row |
| Q7 | Sessions in the last 30 days. Quick Review: 18 completed (8 learners), 30 forfeited (5 learners), 4 in progress. Challenge (includes Board Exam): 12 completed (fewer than 5 learners), 2 forfeited. Adaptive Practice: 3 completed, 2 in progress. Long Exam: none |
| Q8 | Memorisation: 14 cards, 6 learners, none reviewed in the last 30 days |
| Q9 | Plan-readiness views on Progress in the last 30 days: 8 events from fewer than 5 accounts |
| Q10 | 8 official sets covering 8 programs. All 8 are multi-subject |
| Extra | Learner-role adopted copies of the LET set: 49 copies holding 4,053 notes, every one with its own Study Pack |

### What they change

**1. The largest fact in the data is how little practice is happening, and the first two passes did not weigh it.** About 300 accounts are onboarded and about 124 have a primary plan. In the last 30 days roughly 8 learners completed a Quick Review and fewer than 5 completed a Challenge [D]. This review cannot say why (season, acquisition, product), and the numbers are not usability evidence. But it changes what is worth doing first. Work that helps a learner reach and repeat a first session now outranks work that refines what an already-practising learner sees. The staging in section H is reordered accordingly.

**2. The multi-subject plan page is the main path, not an edge.** All 8 official sets are multi-subject, and 125 of 130 primary plans are [D]. Nearly every learner with a plan lands on the page where whole-plan practice is hidden and the exam button is disabled (F4). **This was already item 1; it is now clearly first by a distance.**

**3. Exam Reviewers are the product's main audience.** 215 of about 305 onboarded accounts [D]. That is the profile whose dashboard has no resume surface and loses the due-concepts card while a session is open (D1). **Item 6 moves up to second.**

**4. The Progress page is barely visited.** 8 plan-readiness views in 30 days [D] (the event also fires on the default load of the primary plan, so this is close to all visits by learners with a plan). The selector defect is real and observed, and almost nobody meets it. **Item 2 keeps its fix but drops in urgency. A rebuilt standalone Progress page drops out of the near-term stages**; the progress wording and the needs-work list should appear first where learners already are, on the plan page and the dashboard (E5). Low use could itself be caused by the page (it is absent from the mobile tab bar); the count cannot tell.

**5. The Weak Areas card is empty for almost every learner.** It is built only from completed Challenge sessions, and fewer than 5 learners completed one in 30 days [D]. So the misleading 0% bar reaches very few people, and the more common experience is an empty card asking for Challenge Quizzes. **This strengthens the recommendation to rebuild the card on the shared concept record** (158 learners have one) and lowers the urgency of patching the bar alone. Item 3 moves below items 1, 6 and 4.

**6. Hidden struggle is measurable.** 395 of 2,753 concept records (14%) were answered and never answered correctly, and Progress counts all of them as "not started" [D][V]. Item 4 stands. A design consequence: only 35 records have two or more misses in a row, so **"needs work" must mean "latest answer was wrong"**; a list built on the two-miss streak would be nearly empty.

**7. Exam goals are almost unused; several goals at once is rare.** 17 accounts have an exam goal, against 133 Exam Reviewers with an exam date and 108 with a primary plan. Fewer than 10 accounts have more than one plan; 138 have exactly one [D]. So the learner's goal is, in practice, **a plan and a date**. The goal switcher and the profile-type-to-plan-kind change (scenario F) lose their priority. Decisions L1 and L2 are updated.

**8. Half of Exam Reviewers and four in five Students have no primary plan** [D]. A goal-scoped dashboard therefore needs its no-plan state designed as carefully as its with-plan state. This was a footnote in the first pass and is now a requirement.

**9. Memorisation is not in use** (no card reviewed in 30 days) [D]. Joining its schedule to "review due" is dropped (L5, item 26).

**10. Strategy is unchanged: B, staged.** The numbers remove one argument against a full redesign (with so few active learners, disruption to existing users is a small cost) and strengthen the other (there is no population to validate a redesign against, and the evidence still points at joins between pages). They also show that strategy A's defect fixes land on the main path. B's order changes; see section H.

### What they do not change

- The honesty of "% ready" (L4), plan naming (L3), sharing personal plans (L6), the consent wording (L7), profile type in onboarding (L8) and the note-editing rule (L9). None of the numbers bears on these.
- Any claim about what learners understand. That still needs testing (J3).

### The two screenshot gaps from the second pass

**Gap 1, the BS Computer Engineering plan: closed, and the selector explanation stands.** The check found it is a private, non-adopted plan with no Subject Plans and no notes, an empty shell [D]. That is the shape the code predicted (E0, image 3). It is listed as an option because it has no Subject Plans, and it shows 0% because there is nothing in it.

**Gap 2, why LET shows zero concepts: explained, and it is an artifact of the account, not what learners see.**

- The public LET source has 6 Subject Plans and 321 notes, each with a Study Pack owned by its author. The administrator's adopted copy has 6 Subject Plans, 321 notes and **no Study Pack owned by that account** [D].
- The code explains this [V]. Adoption copies each note through `NoteService.copyNote` (`NoteCollectionService.java:2161`). When the person copying is the note's own author, that method creates the copy as a draft and **skips the Study Pack** (`NoteService.java:354, 396-401, 426-427`); only a copy made by someone else receives one. Readiness counts only Study Packs owned by the viewer (`NoteCollectionService.java:3179-3188`). An author who adopts their own set therefore gets 321 notes with no study material and a readiness of zero.
- This matches the rule in `CLAUDE.md` that owner self-copies exclude generated content. One step is still inferred: that the administrator account in the screenshot is the same account that authored the source notes. The data is consistent with it and does not state it.
- **Learners are not in this state.** All 4,053 notes in the 49 learner copies have their own Study Pack [D].

Two consequences. First, **the owner's account cannot be used to see what a learner sees on an adopted set**: its plan page, Progress and dashboard will all look empty. A separate learner-role test account is needed for the browser checks in J1. Second, the empty sentence on that screen ("Add subject plans with ready Study Packs…") is still wrong for the state it describes, but the state is a curator-only one, so it is a low-priority copy fix.

**One thing the extra check raises that I cannot explain.** 49 learner copies hold 4,053 notes, about 83 per copy, while the source has 321. Copies made before the set grew, adoption jobs that did not finish, or learners removing notes would each produce this, and the numbers do not distinguish them. If unfinished adoptions are part of it, that is a defect on the main path and worth one more read-only count (copies by number of Subject Plans and notes). **That count was run in the fourth pass and the answer is the first of these: the copies predate the set's growth. See the next section.**

## Two further production counts (fourth pass)

Both were run on 2026-12-13 for learner-role accounts only. The same limits apply: small numbers, counts of rows, not usability evidence.

### 1. From adopting a set to studying

| Step [D] | Accounts | Share of adopters |
|---|---|---|
| Adopted at least one top-level set | 135 | 100% |
| Completed at least one study session, ever | 63 | 47% |
| Completed at least two | 40 | 30% |
| Completed sessions on two or more different days | 13 | 10% |

Limits stated with the count: it includes every session mode on the account, not only work inside the adopted set, and not only sessions after adoption. So the true figures for "studied the adopted set" can only be lower.

**What it shows.** There are two losses, and the second is proportionally the larger.

- **Before the first session:** 72 of 135 adopters have never completed a session of any kind.
- **Between the first day and a second day:** of the 63 who completed a session, 13 did so on more than one day. Fifty did not come back on another day.

This is the check the third pass asked for before committing to the reordered staging, and it supports that order (decision L11). It also changes its emphasis: the first-pass and third-pass text concentrated on the first session (a start action on the plan page, intent kept through signup). **Returning on a second day needs equal weight**: the dashboard's single next step, review-due surfaced where the learner lands, and the reminder emails. The counts cannot say why learners do not return, and whether the reminder emails are actually being sent in production is still unverified (the phase-1 audit listed it as a gap). That check has moved up in the validation plan.

### 2. Why learner LET copies are small: most are an early version of the set

| Adopted [D] | Copies | Notes per copy | Subject Plans whose source link points at a current Subject Plan of the source |
|---|---|---|---|
| July and August 2026 | 39 | exactly 43 each, in 4 Subject Plans | 0 of 156 |
| September 2026 | 8 | 43 to 321 (average 217) | 42 of 54 across the September and October copies |
| October 2026 | 2 | 321 | (included above) |

The 39 early copies are uniform, so they are complete adoptions of what the set was then, not interrupted ones. No failed adoption job appeared. **So 39 of 49 learner copies of LET (80%) hold 43 notes of a set that now has 321.** Not established, because the query hung: whether the set those copies were adopted from still exists, is public and is top-level.

**What such a learner is shown. Verified in code; not observed on any screen.** The plan page asks the server to compare the copy with its source every time it loads, for any adopted plan [V] (`collection-detail-page-client.tsx:3250-3262`). What comes back depends on the one fact the data did not establish, so there are three cases.

| If the set the copy was adopted from… | The learner's plan page shows [V] | Can they reach the 321 notes from here? |
|---|---|---|
| **no longer exists, or is no longer public** | A card: "Detached from source. This Review Set is still yours to use. Its original Official Review Set is no longer available, so updates are not offered." (`NoteCollectionService.java:2355-2361, 2928-2938`; card text at `collection-detail-page-client.tsx:1062-1070`) | No. Nothing points to the current set. They would have to find it in Explore and adopt it as a second plan |
| **is the current LET set, whose Subject Plans were replaced with new ones** | A card: "Official Review Set updates available", with a count of new topics "across N subjects", a count of "other curriculum changes", and a button "Add N new topics" (`:1095-1136`) | Partly, and awkwardly. See below |
| **still exists and is public but has no published Subject Plans left** | The card with only "N other curriculum changes" and no add button (the old Subject Plans are reported as retired or moved; there is nothing to add) (`NoteCollectionService.java:2372-2374, 2649-2671`) | No |

**The middle case in detail**, because it is the one that offers the current content [V] (`NoteCollectionService.java:2469-2548, 2649-2671`):

- Each current Subject Plan of the source has no counterpart in the learner's copy, so each is offered as a **new Subject Plan to add, beside the learner's four old ones**. Nothing is merged or replaced; the update applies additions only (`:1412-1416`).
- For the notes the learner already holds, the outcome depends on whether the learner's old Subject Plans still carry a source link (the count says none points at a *current* Subject Plan; it does not say whether the links are stale or empty).
  - **Stale links:** the 43 held notes are reported as "moved" and are not added again. The new Subject Plans arrive holding only the notes the learner does not have. After applying, the learner has ten Subject Plans, with each subject's material split between an old plan and a new one.
  - **Empty links:** the comparison cannot see that the notes are already held, so all 321 are offered. Copying a note the learner already holds returns the existing copy (`NoteService.java:363-378`), which would then sit in two of the learner's Subject Plans at once. The code's own comment describes this as a hazard it was written to avoid in a neighbouring case (`NoteCollectionService.java:2377-2386`). Whether it can happen here is **unknown**.
- The four old Subject Plans are each listed under "other curriculum changes" as retired, or as moved if the old source rows still exist and are public (`:2652-2670`).

**How the learner would find out.**

- **The card on the plan page** [V]. It appears only on the plan's own page and only when they open it.
- **A notification** "This Review Set has been updated — Open your Review Set to review and apply the latest published changes." [V] (`ReviewSetUpdateNotificationService.java:21-23`). It is sent only when the curator publishes an update on the exact set the copy was adopted from, and not again while an earlier one is undismissed (`:33-61`; recipients at `NoteCollectionRepository.java:94-101`). If the current LET set is a different set from the one adopted in July, these learners are never notified.
- **Nothing on the dashboard hero** [V] (`dashboard-primary-collection-hero.tsx`, read in full). Other dashboard cards were not checked for an update signal.

**Whichever case holds, no path gives an early adopter a clean copy of the current set.** The best case leaves a ten-part plan with split subjects; the other two leave them on 43 notes with a message that offers nothing. That is a finding about the main ready-made path, and it needs one fact (the state of the old source) and one owner decision (L12) before any design.

**Fifth-pass note: the fact is now known. The middle case applies, with stale links.** The three-case table above is kept as written; subsection 3 below settles it.

### 3. Fifth pass (2026-12-14): the open facts are settled, and the problem is wider than LET

Three further read-only results, learner copies only [D]:

- **Source state.** All 49 learner LET copies point to one source set that exists, is public and is top-level, with 6 Subject Plans, all published. So the "Detached from source" case and the "no published Subject Plans" case in the table above **do not apply**. The middle case does.
- **Old links.** All 156 Subject Plans in the 39 early LET copies carry a source link to a Subject Plan that **has been deleted**. In the 10 later copies, 42 point to a current subject and 12 to a deleted one. So the stale-link sub-case applies, not the empty-link one. The risk of a held note landing in two plans through empty links does not arise for these copies.
- **All official sets.**

| Set | Learner copies | Copied Subject Plans | …whose source subject was deleted | Copies affected |
|---|---|---|---|---|
| ALE | 49 | 300 | 113 | 28 |
| LET | 49 | 210 | 168 | 42 |
| CPALE | 11 | 46 | 4 | 4 |
| PNLE | 23 | 173 | 0 | 0 |
| CELE | 4 | 40 | 0 | 0 |
| BSCS, BSIS, BSIT 1st Year | 0 | — | — | — |
| **Total** | **136** | | | **74 (54%)** |

**More than half of all learner copies of official sets have at least one Subject Plan whose source no longer exists.** Why the source subjects were deleted is not established.

#### The screen those learners see: settled from code, still not observed

I re-traced the comparison with the facts now known (source present and public; six published source subjects; the learner's old subjects linked to deleted rows) [V]. Each step, with its line:

1. The source set is found, so the copy is not treated as detached (`NoteCollectionService.java:2355-2361`).
2. The learner's Subject Plans are indexed by their source link. Those links point at deleted rows, so **none of the six current source subjects finds a counterpart** in the learner's copy (`:2390-2397, 2470`).
3. The copy's top level holds no notes of its own, so the "restructured flat plan" branch is skipped (`:2471`). The learner has not adopted any of the six elsewhere (`:2491-2493`).
4. For each note in a current source subject: if the learner already holds a copy of it, its recorded location is the deleted subject, which is not where the note is now, so it is reported as **moved** and is **not added** (`:2510-2523`). If the learner does not hold it, it is listed as a **new topic** (`:2529-2534`).
5. Each of the six current subjects is listed as a **new Subject Plan** (`:2537-2547`).
6. Each of the learner's old subjects is reported as **retired**, because its source row cannot be found (`:2652-2670`).

On the plan page this produces the card "Official Review Set updates available", with a line "N new topics across … subjects", a line "K other curriculum changes" (the moved notes and the retired subjects), and two buttons, "Review update" and "Add N new topics" [V] (`collection-detail-page-client.tsx:724-746, 1095-1136`).

**What pressing "Add N new topics" does** [V] (`NoteCollectionService.java:1431-1481, 2730-2764`): it creates each current subject as a new Subject Plan under the learner's copy and fills it with the notes the learner did not hold. Nothing is removed or merged. An early LET adopter ends with **ten Subject Plans: the four old ones holding their original 43 notes, and six new ones holding the rest**, with each subject's material divided between an old plan and a new one. The description on the card says "Your notes, sections, order, and study history stay unchanged", which is true and does not prepare the learner for that result.

For the mixed copies (ALE, CPALE and the later LET copies), subjects whose source still exists receive their new notes in place, as intended; only the subjects whose source was deleted are duplicated.

**Two things remain unknown and are not settled by this trace.**

- Whether the notes an early adopter holds are still among the current source notes. If the curator replaced the notes as well as the subjects, step 4 finds nothing held, **all** current notes are offered as new, and the old subjects keep superseded copies of the same material. The data does not say.
- Whether learners have opened these plans or pressed the button. Nothing here was seen on a screen, and no count of applied updates was requested.

#### Should deleting a published Subject Plan be listed as an immediate caution? Yes.

**The code path that allows it** [V]:

- `DELETE /collections/{id}` is open to any signed-in owner (`NoteCollectionController.java:342-351`).
- `NoteCollectionService.delete` checks only that the caller owns the collection. It does not check whether the collection is published, whether it belongs to a public official set, or whether any learner has adopted it (`NoteCollectionService.java:1563-1581`).
- An adopted copy's source link is a plain column with no foreign key (`V76__collection_visibility_and_plan_source.sql`), so nothing in the database stops the deletion or records it. The adopter's link is left pointing at a row that is gone.
- The confirmation dialog says: "Delete "{title}" from your workspace. This removes only the collection and its ordering; your notes will not be deleted." (`collection-detail-page-client.tsx:2662-2665`). It says nothing about learners who adopted the set. Whether the delete control is shown on a published Subject Plan of an official set was not checked in the interface; the server accepts the request either way.

**Why it deserves a caution now, before any fix.** Each deletion of a published subject, followed by a re-created one, converts every existing adopter's copy of that subject from "receives additions in place" to "is offered a duplicate subject". It is silent, it cannot be undone from the learner's side, and it has already reached 74 of 136 learner copies. Recreating a subject (delete, then add a new one with the same title) looks identical to editing it from the curator's seat and is not identical for adopters.

**Suggested wording for the owner to place where curation rules live** (this review may not edit `CLAUDE.md` or the curriculum docs):

> Do not delete a published Subject Plan from an official set, and do not rebuild one by deleting and re-creating it. Rename, reorder or edit it in place. Every learner who adopted the set holds a copy linked to that Subject Plan; once it is deleted their copy can no longer receive updates for that subject and is offered a duplicate instead.

**Caveat.** How the subjects came to be deleted is not established. It may have been this endpoint used from the interface, a curation script, or a deliberate rebuild during a reshape. The caution is justified by the effect whatever the cause; the cause matters for where the guard goes.

**A side note confirmed while reading this code.** The repository comment at `NoteCollectionRepository.java:87-93` states that a curator can adopt their own public set and that this is treated as a real state. That is the same self-copy state that explains the owner's LET screenshot.

## A. Executive Assessment

### The answer to the central question

**NoteLib has the parts of a learning system, but the learner has to assemble them.** A learner can go from a goal to material to practice to feedback, and each step works on its own. What is missing is the thread: the product does not hold one idea of "what I am working toward" and carry it through the dashboard, the plan page, Progress and the next-step suggestions. Four separate things describe the same exam (an exam date, an exam goal, a primary plan and a plan target date), three different measures are all shown as one percentage called "ready", and two unrelated definitions of "weak" feed two different screens.

This is mostly a problem of **connection and naming, not of missing capability**. The backend already computes more than the screens use: six kinds of "today's focus" (one is shown), whole-Review-Set practice and exams (the Review Set page hides them), per-concept correct and incorrect history (Progress shows only "correct in the last three days").

### What is working and should be kept

1. **Adoption with ready Study Packs.** A learner with no notes can start an official set and practise immediately, with no generation wait and no quota cost [A]. This is the strongest answer NoteLib has to "where do I begin?"
2. **The post-session "What to do next" card.** It is server-decided, consistent across Quick Review, Challenge and Adaptive Practice, and it responds to the result (missed items lead to review, a clean run leads to the next note in the plan) [A]. It is the one place where guidance already follows the learner's task.
3. **Per-question explanations in Quick Review and Adaptive Practice** [A-s]. This is real formative feedback.
4. **Plan-scoped Adaptive Practice.** The server can build one practice session from weak and due concepts across a whole plan, including every Subject Plan under a multi-subject set [V] (`QuickReviewAdaptivePracticeService.java:333-346`). This is exactly the "practise what I am struggling with" action a learning system needs. It is under-exposed, not missing.
5. **The shared concept record (ConceptHealth).** One row per learner, note and concept, with last-correct time, last-incorrect time and a miss streak [A]. It is a sound base for honest progress. The problem is what is shown from it.
6. **Public note pages** and the copy-then-practise shortcut through signup [A]. The owner likes them; the evidence supports keeping them.
7. **Collections with no plan gate** [A-s]. Organising and adopting are free on every plan, so restructuring around plans does not collide with entitlements.

### What is confusing

1. **One container, five names, chosen by who is looking.** The same plan is a "Study Plan" to a student and a "Review Set" to an exam reviewer [A]. A learner who is both (scenario F) sees their Computer Engineering plan called a Review Set.
2. **"Ready" means "answered correctly in the last three days".** It is shown as "% ready" on notes, plans, the dashboard hero and Progress [A][V]. It falls on its own after three days without practice. The dashboard even says "You are ready" when every concept is inside that window [V] (`dashboard-primary-collection-hero.tsx:42-46`). That is a claim the measure cannot support.
3. **"Weak" on the dashboard is a different thing from "weak" everywhere else.** The dashboard card is all-time accuracy from Challenge and Board Exam sessions only, shows the three lowest concepts whatever their score, and counts unanswered questions as wrong [V] (section E). Practice targeting uses the concept record. A learner can fix a concept in Adaptive Practice and still see it at 0% on the dashboard.
4. **A concept answered wrong and never right is shown as "not started" on Progress** [V] (`ProgressReportService.java:603-619`). The page that should show struggle hides it.
5. **Four representations of one exam.** Exam date (on the user), exam goals (a list with one active), the primary plan, and the plan's target completion date. None sets or updates another [V] (section D, Exam Focus).
6. **The Progress selector cannot hold a multi-subject plan.** The disappearance of LET is visible in the owner's screenshots [O] and the code explains it: the list contains only plans without Subject Plans, and the primary plan is injected only while it is the selected value [V] (sections E0 and E1).

### What prevents it from feeling like one system

- **No single "current goal".** The dashboard, Progress and the plan page each decide their own scope. The dashboard shows the primary plan; Progress "All subjects" shows the exam goal; the Weak Areas card covers every Challenge session the learner ever took.
- **Guidance stops one click short.** The dashboard hero names a "Current step" and its button opens the plan, not the step [A]. Progress names a weakest subject and links to a filtered note list, not to practice [V] (`progress-report-client.tsx:207-256`). Weak Areas links to the general Progress page, which does not list those concepts [V].
- **The main ready-made path has the weakest page.** On a multi-subject Review Set, the page a learner lands on after adoption shows no plan-wide practice, no due review and a disabled exam button, although the server supports all three from there [A][V].
- **Reading and practising are stitched per note.** There is no next or previous note, so studying a subject is a loop of plan page, note, back [A-s].
- **Features are named for the mechanism, not the need.** "Quick Review", "Challenge Quiz", "Adaptive Practice", "Memorization" and "Flashcards" are five retrieval tools. The learner has to know which one answers "check I understood", "test me properly" or "fix what I miss".

### Recommendation in one paragraph

**Strategy B, targeted restructuring, in two steps.** First fix the verified defects (step 0, small and independent). Then make **the learner's goal the organising idea**: one active goal that is, in practice, the primary plan plus its date; a dashboard that answers "today" for that goal; a plan page that is the home of the goal with whole-plan actions; and a Progress model that separates coverage, recent recall, needs-work and assessment scores instead of one "ready" percentage. This reuses the existing collection, concept and session foundations and needs no new entity at the start. A full redesign (strategy C) is not justified: the limits are in connection and wording, and there is no usage evidence yet that would justify the disruption (section H).

## B. Learner Mental Model

### Proposed model

```
GOAL            what I am working toward, optionally by a date
  └─ PLAN       the material for that goal (one plan per goal)
       └─ SUBJECT    a part of the plan (optional level)
            └─ NOTE       one topic: read it, then practise it
                 └─ CONCEPT    the unit that progress is recorded on

ACTIVITY        something I do with a note, a subject or the whole plan
                (read · check · practise · test)

EVIDENCE        what my answers show, per concept
                (not yet tried · needs work · recalled recently · due again)

TODAY           the short list the product derives from goal + evidence
```

Five statements the learner should be able to hold without help:

1. **I have a goal.** "Pass the PNLE in March", "Biology exam on Friday", "Keep up with first-year Computer Engineering". A goal has a name and may have a date.
2. **My goal has a plan.** The plan is the material, arranged in order. I got it ready-made or I built it from my notes. It is mine to change either way.
3. **A plan is made of notes, sometimes grouped into subjects.** A note is one topic I can read and practise.
4. **Whatever I practise is recorded per concept.** I can see what I have not tried, what I keep missing, what I got right recently and what is due again.
5. **Today is worked out for me, and I can ignore it.** The product proposes the next thing for my goal. Everything else stays one tap away.

### How this maps to what exists

| Learner idea | Existing foundation | Change needed |
|---|---|---|
| Goal | `users.primaryCollectionId` + `users.examDate` + `user_exam_goals` + plan `targetCompletionDate` | **Presentation first.** Show them as one object. Later decide which fields survive (decision L1). No new table needed to start |
| Plan | `NoteCollectionEntity` (top level) | Name follows the content, not the viewer (decision L3) |
| Subject | child collection, or a Section label in a single-level plan | None in data. Present both as "parts" of the plan |
| Note | `NoteEntity` + its Study Pack | Stop presenting "Study Pack" as a separate thing a learner must know about. It is the note's study material |
| Concept | Study Pack key concepts + `ConceptHealth` | Show more of the record (section E) |
| Activity | the four session modes plus flashcards and memorisation | Group by purpose in the interface. No mode is removed |
| Today | `DashboardService` focus and continue logic, plan budgets | Scope to the active goal and link to the step itself |

### What this model deliberately does not do

- **It does not force a sequence.** The plan has an order and a suggested next step. Nothing is locked.
- **It does not require a goal.** A learner with loose notes and no plan still has a Library and per-note study. The goal layer appears when there is something to attach it to.
- **It does not merge backend entities now.** Exam goals, exam date and primary plan can stay as they are while the interface presents one goal. Merging is a later decision with its own cost.
- **It does not make "Study Journey" a feature.** The audit established it is an internal curation term [A]. A degree-year plan is a plan with subjects grouped by term. It needs no new learner-facing noun.

### Activities grouped by what the learner wants

| The learner wants to | Today's tools | Proposed grouping label |
|---|---|---|
| Understand it | Summary, Key Concepts, Full Notes, Companion guide | **Read** |
| See if it stuck | Quick Review, Flashcards | **Check** |
| Fix what I miss | Adaptive Practice, Memorisation, "Retry incorrect" | **Practise** |
| Find out where I stand | Challenge Quiz, Long Exam, Board Exam, Interview Practice | **Test** |

The mode names can stay on the buttons. The grouping gives the learner a reason to choose one, which the current single hint line ("Quick Review uses saved questions • Challenge Quiz generates new timed questions" [A]) does not. Whether to rename the modes themselves is a hypothesis for testing [H], not a recommendation.

## C. Current vs Proposed Information Architecture

### Current (reconstructed from code [A])

```
Sidebar:   Dashboard · {Study Plans | Review Sets | Lesson Plans | Collections} · Library · Explore · Progress
Secondary: Profile · Learning connections · Settings · Help
Mobile:    Dashboard · Library · {plans} · Explore            (Progress is not in the tab bar)

Dashboard ── profile-specific stack of cards (primary plan hero, banners, focus, weak areas, usage …)
Plans ────── list → plan page (leaf)  or  goal page → subject plan page → note
Library ──── every note I own, filters
Explore ──── official sets · public notes
Progress ─── dropdown: "All subjects" (exam-goal summary + subjects)  |  one plan (readiness)
Note ─────── Summary · Key Concepts · Quiz (locked) · Full Notes  + activity buttons
Profile ──── identity + program + level + exam goals + exam date + study focus (mixed)
```

Conceptual structure today: **features are the top level** (plans, library, progress), and the learner's goal is spread across Profile (exam goals, date), Plans (primary flag, target date) and Dashboard (hero).

### Proposed (strategy B)

```
Sidebar:   Today · My plan · Library · Explore · Progress
Secondary: Profile · Learning connections · Settings · Help
Mobile:    Today · My plan · Library · Progress               (Explore moves into Library / empty states — hypothesis, see below)

Today ────── one goal header (name, date, switch) → one next step → review due → needs work → resume
My plan ──── opens the active goal's plan directly; "All plans" is a link on that page
             plan page: next step · whole-plan actions · parts (subjects or sections) · progress strip
             note page: read → check → practise, with previous / next within the plan
Library ──── every note I own (unchanged), plus "not in any plan"
Explore ──── official sets · public notes (unchanged)
Progress ─── scope = active goal by default ("All my study" is the other scope)
             Coverage · Recent recall · Needs work · Review due · Test results   (five separate things)
Profile ──── who I am (name, public profile)        Settings ── account, notifications, privacy, billing
             Goal settings live with the goal, not in Profile
```

### The differences that matter

| | Current | Proposed |
|---|---|---|
| Organising idea | Feature pages | The learner's active goal |
| Where the goal lives | Profile (exam goals, date) + Plans (primary flag, target date) | One goal header, editable in place, shown on Today, the plan and Progress |
| Plan noun | Chosen by viewer profile | Chosen by what the plan is (decision L3) |
| Dashboard | Up to a dozen cards in a profile-specific order | A short ordered list for the active goal, the same structure for every learner profile |
| Multi-subject plan page | Subject cards only; plan-wide actions missing | Whole-plan practice, review and test at the top; subjects below |
| Progress scope | Dropdown of single-level plans, special case for the primary | Goal (default) or everything; subjects are rows inside, not selector options |
| "Ready %" | One number, four screens | Not used as a percentage. Replaced by named measures (section E) |
| Weak concepts | Two definitions, two screens, no list page | One definition, one list, each item links to its note and to practice |
| Mobile | Progress unreachable from the tab bar | Progress in the tab bar |

**On the mobile tab bar [H].** Swapping Explore for Progress assumes returning learners need Progress more often than discovery. That is plausible for a learner with an adopted plan and wrong for a learner still looking for material. It should be checked against usage before it ships (section J).

**"My plan" opening the active plan directly [I].** For a learner with one plan the list page is an extra step every visit, and that is nearly everyone: 138 accounts have exactly one top-level plan and fewer than 10 have more [D]. A learner with several plans gets an "All plans" link; a switcher in the header can wait.

## D. Page-by-Page UX Assessment

Each page has: what the code does, the problem, a design direction, and the expected impact. "Impact" is a judgement [I] unless marked.

### D1. Dashboard

**Current (reconstructed from code).** One page builds a different stack per profile [V] (`app/dashboard/page.tsx:776-1028`). For a returning Exam Reviewer with an adopted primary Review Set, due concepts and Challenge history, the order is: greeting and description → primary plan hero ("% ready", "Current step", "Continue Studying") → upgrade card (Free) → a one-time tip → "N concepts are due for review" → Exam Countdown → Start Board Exam → Weak Areas → Adaptive Practice → Study Activity This Week → Primary Review Set (again, "Open this plan") → Notes for {program} → Usage [V][S].

**Problems.**

1. **Too many equal-weight actions.** That learner has at least six button-style actions before any conditional prompt, seven or more on the Free plan [S]. Two of them ("Continue Studying" and "Open this plan") open the same page [S].
2. **The first action does not do what it names.** The hero's "Current step" says, for example, "Review due concepts", and its button opens the plan page [V] (`dashboard-primary-collection-hero.tsx:19-24, 95-98`).
3. **Five of six computed focus types are never shown.** The page renders Today's Focus only for due concepts [A]. Worse, when a session is in progress the server returns a resume focus first, so **the due-concepts card disappears and nothing replaces it** for an Exam Reviewer, who has no resume surface [S][A].
4. **An Exam Reviewer cannot resume.** "Start Board Exam" opens the exam setup whatever is in progress [A].
5. **"Start Board Exam" is a Pro action presented as the default** for every Exam Reviewer; its description is about modes ("Exam Reviewer mode opens in Board Exam by default, with Challenge Quiz still available from the setup flow") [V] (`page.tsx:966-975`). It asks the learner to understand the product's mode structure.
6. **Weak Areas misleads** (section E).
7. **The "Nice work with {topic}" tip can appear before the learner has studied anything**, because its condition is "owns a ready note with quiz questions" and adopted notes arrive that way [A][S]. This is the kind of generic praise the owner is concerned about, and here it is also untrue.
8. **Usage and upgrade cards sit in the learning flow.** "You are using the Free Plan" is the third item for a Free learner [S].
9. **The greeting block spends the top of the page on description** ("Your exam prep workspace. Practice, review weak areas, and keep your momentum steady.") that says nothing about this learner's day.

**Does it answer "what matters for my learning today?"** Partly, and only if the learner reads five cards and combines them. Nothing ranks them.

**Direction.** One structure for every learner profile (teachers keep their own):

1. **Goal header**: name, date if any ("PNLE · 84 days"), switch control. One line.
2. **Next step**: exactly one primary action, chosen by the server from the existing focus logic, in this order: resume an unfinished session → review what is due → continue the plan at the next untried note → practise needs-work. The button performs that step.
3. **Then, compact rows** (not cards): Review due · Needs work · This week.
4. **Below the fold**: other plans, recent notes, suggestions from Explore.
5. Usage and upgrade move to Settings and to the moment a limit is near. The near-limit banner stays.

The six focus types already exist server-side [A]; the work is showing them, scoping to the active goal and linking to the step. **Impact: high.** This is the page every returning learner sees first.

**On a learning companion.** A chatbot is not needed for this. What the learner needs from a "companion" is a next step that reflects their own record, with a reason: "3 concepts in Fluids & Electrolytes are due, and you missed Chloride role twice." That is a sentence generated from existing data, placed in the Next step block. It is distinct from **Ask Companion**, which answers questions from a curator-written guide for an official set and knows nothing about the learner's record [A-s]. Recommendation: do not build a second assistant. Rename nothing yet; make the next-step line specific first, then see whether "companion" as a concept still needs a home [H].

### D2. Plans list (`/collections`)

**Current.** A list of top-level plans with "New {noun}"; a plan shows "Completed" when every note has a completed session, single-level plans only [A-s].

**Problem.** For a learner with one plan this page is a pass-through. The primary plan is marked but not otherwise different. Adopted sets and self-built plans look alike.

**Direction.** "My plan" opens the active plan. The list becomes "All plans", grouped as "Working on now" (the active goal), "Other plans", and a link to Explore. Show where a plan came from ("From NoteLib's official PNLE set" or "Built by you"). **Impact: medium.**

### D3. Plan page (`/collections/[id]`) — see section F for the full treatment

**Verified problems.** On a multi-subject plan: no whole-plan practice, no due review, a disabled exam button with the wrong explanation ("Generate a Study Pack for at least one note to start an exam."), and a "Continue" that always points to the first subject [A][V]. On a single-level plan: "Continue from this note" points at the most recently practised note, not the next untried one [A]. On both: "View full progress" can lead to an empty Progress view (section E). **Impact of fixing: very high**; this is the landing page of the ready-made path.

### D4. Note page (`/notes/[id]`)

**Current.** Four tabs (Summary, Key Concepts, Quiz, Full Notes), activity buttons, a one-line hint, Recent Sessions, Performance Overview [A]. Several tips can stack on one ready note (copied-pack hint, quiz-tab nudge, try-a-quiz) [S].

**Problems.**

1. **No previous or next note** [A-s]. In a 40-note subject the learner returns to the plan between every note.
2. **The Quiz tab is locked until a perfect Quick Review** [A-s], while the first-pack banner says "Now try the Challenge Quiz" and its modal says "Step 3: Try Quick Review" [A-s]. Three instructions disagree.
3. **Flashcards and Memorisation are hidden inside the Key Concepts tab** [A-s]; Long Exam has no button here at all [A-s].
4. **Two screens contradict each other about editing a note after generation** [A] (audit question I-9). This needs an owner answer before any note-page redesign.
5. Tips fill gaps the layout leaves: "Try Quick Review or Challenge Quiz to start tracking your performance on this note" exists because the page does not make the first action obvious.

**Direction.** Keep the tabs; they are a familiar pattern. Add: a plan position line ("Note 4 of 12 in Fluids & Electrolytes · Previous · Next"); one primary action that depends on state (not tried → "Check your understanding"; missed some → "Practise what you missed"; all recalled → "Next note" or "Test yourself"); the other activities grouped under Read / Check / Practise / Test. Reconsider the Quiz-tab lock [H]: a lock that requires a perfect score before showing answers is a strong rule with no stated purpose in the interface. **Impact: high** for multi-note study.

### D5. Library (`/library`)

**Current.** All owned notes with filters and saved filters; `/notes` redirects to the Public Library, not here [A-s]. Adopting a 300-note set puts 300 private copies in the Library [A].

**Problem.** After adoption the Library is dominated by notes the learner did not write. "My notes" and "notes from my Review Set" are mixed, with the collection filter as the only separator [I].

**Direction.** A default split: "Written by me" · "From my plans" · "Not in any plan". No data change; adopted copies already carry their source [A]. **Impact: medium.** Needs a browser check of how the Library looks after a large adoption (section J).

### D6. Explore and exam hubs

**Current.** "Official {plans}" and "Notes" tabs; public exam hubs for five Philippine licensure exams [A-s].

**Problems.** (1) A signed-out visitor who clicks "Start this…" on an exam hub carries only the exam slug through signup, not the chosen set [A-s][S]. (2) From `/collections/published` without a highlight parameter, the same click goes to a bare login page with nothing carried [A-s][S]. (3) The public-note callout "Part of {title} · Browse this Review Set" opens the published list with a highlight, not the set, and always says "Review Set" [S].

**Direction.** One rule: **whatever a visitor chose before signup is what they get after it** (section D9). The set callout on a public note should open the set's own preview. **Impact: high for acquisition**, because the ready-made path is the product's best first experience.

### D7. Progress — see section E

### D8. Profile → Exam Focus, and the goal concepts

**Current, verified.** One exam is described in up to six places:

| Concept | Where the learner sets it | What it drives |
|---|---|---|
| Profile type "Exam Reviewer" | Onboarding step 1; Profile → Profile Type | Dashboard layout, plan noun, Board Exam visibility [A] |
| Course / Program | Onboarding step 2; Profile → Learning Profile | Which official set is offered; generation context [A] |
| **Exam date** | Onboarding step 3 (Exam Reviewers); Profile → **Profile Type card**, only while Exam Reviewer is selected [S] | Dashboard countdown and "study ~k/day" line [A-s] |
| **Exam goals** (list, one active) | Dashboard prompt; Profile → Exam Focus [S] | Progress "All subjects" goal summary and milestones [V] |
| Study focus (subjects) | Profile → Study Focus [S] | Same summary, when no exam goal is active; adding an exam goal clears it [V] (`UserExamGoalService.java:51-52`) |
| **Primary plan** | Automatic on first adoption; "Set as primary" on a plan page [A][V] | Dashboard hero; Progress default |
| **Plan target completion date** | A tip after adoption; plan page [S] | Weekly countdown and daily concept budget on the plan [A-s] |

None of these sets another [V]: adoption sets the primary plan and nothing else (`NoteCollectionService.java:1994-2005`); adding an exam goal touches only goals and study focus; the exam date lives on the user and is not attached to a goal or a plan.

**Do they compete? Yes, in three specific ways.**

1. **Two dates for one exam.** The exam date drives the dashboard pacing line; the plan target date drives the plan's budget. A PNLE reviewer is prompted for both and can set them differently. Two "per day" numbers then appear on two pages.
2. **Two "goal" numbers.** With a primary plan the dashboard shows plan readiness. On Progress "All subjects" the same learner sees "{exam} Goal … % mastered", computed over every pack matching the exam's programs [V] (`ProgressReportService.java:352-390`). Different sets of notes, different percentages, same exam.
3. **The exam goal is invisible on the dashboard once a primary plan exists** [V] (`page.tsx:818-827, 837`), yet it still controls Progress. A learner cannot tell why Progress talks about a goal they never see elsewhere.

**Are they different needs?** Two real needs hide in there:

- **"What am I working toward, and by when?"** — the goal. One name, one optional date.
- **"Which material am I using for it?"** — the plan.

Exam goal, exam date, primary flag and target date are four partial answers to the first. Study focus is a goal for learners with no plan. Profile type and program are about **who the learner is**, not what they are working toward, and should stay separate.

**Direction (learner-facing first, no entity merge).**

- **One goal object in the interface**: name, optional date, its plan. Editing the date in one place writes the fields that need it.
- **A learner may keep several goals; one is active.** The active goal is the primary plan. Switching the active goal is a control in the goal header (Today, plan page, Progress).
- **A goal without a plan is allowed** ("LET, September") and immediately offers the matching official set or "build from my notes".
- **Exam Focus leaves Profile.** Profile keeps identity and learner description. The exam-date field stops being conditional on the profile-type radio.
- **Adopting a set for a recognised exam offers to make it the goal in the same step**: "Is the PNLE what you're preparing for? When is it?" That replaces the separate dashboard goal prompt.

**Impact: high.** It removes a class of "why does this page say something different" confusion and is the precondition for a goal-scoped dashboard and Progress. 

**What the numbers show [D].** Among 215 Exam Reviewers, 133 have an exam date and 108 have a primary plan; the two are set independently, so some have a date and no plan and some the reverse (the overlap was not measured). Only 17 accounts have an exam goal, and of those 6 have a primary plan and 7 an exam date. No Student has an exam date. So in practice the goal is **a plan and a date**; the exam-goal list is a third layer that almost nobody uses, and it is the one that drives Progress "All subjects". The direction above holds, with two changes: exam goals can leave the learner-facing interface instead of being folded in, and the switcher between goals is not needed yet (fewer than 10 accounts have more than one plan).

### D9. Onboarding

**Current (reconstructed).** "Step N of 8": profile type → program → level (and optional exam date for Exam Reviewers) → "Study with ready-made materials" or "Build from my own notes" → branch. Steps 1 to 3 cannot be skipped [A-s][S]. The ready-made branch with a matching set finishes at step 5 [S].

**What works.** Step 4's question is the right one, and the ready-made branch ends inside a plan with ready material. The program field accepts a typed value [S], so a learner whose program is not in the catalogue is not blocked.

**Problems.**

1. **Intent from public pages is not used inside onboarding.** A visitor who clicked "Start this…" on a set still walks every step; the set is adopted only if they then reach the dashboard within 30 minutes, and three onboarding exits skip the dashboard (the adopted-plan redirect, "Open your Study Pack", and Explore) [S]. The ready-made branch can adopt a *different* set matched by program first [S]. The auth page promised "Sign up and we'll add that study plan to your library" [S].
2. **The exam hub intent pre-fills nothing.** A visitor from the PNLE hub is asked their profile type and program [S].
3. **Three required questions precede any learning value.** Profile type in particular asks the learner to classify themselves in NoteLib's terms before seeing the product.
4. **"Step N of 8" overstates the length** for the path that ends at step 5 [S].
5. **The own-notes branch ends with "Come back tomorrow to keep building on it"** [A-s]: a retention line at the moment the learner should be invited to try the material.
6. **The public-note shortcut is the best path and the least complete.** It skips all steps and lands in practice [A]. Its deferred profile prompt on the dashboard does not accept a program outside the catalogue [S], and the "onboarding done" flag is stored in the browser, so a second device sends the learner back to onboarding [S].
7. **International learners** can type a program, then meet "We're still building an Official … for {program}" if they chose ready-made [S]. The fallback offers are reasonable; the order of events (ask, then disappoint) is not.

**Direction: progressive personalisation.**

- **Arrived with an intent (a set, an exam, a note): skip to it.** Adopt the chosen set or copy the note, land in it, and ask only what that path needs (for an exam set: "When is your exam?", optional). Profile type and level are inferred from the choice and confirmed later.
- **Arrived with nothing: one question.** "What do you want to do first?" with three options: prepare for an exam · study a course · use my own notes. Each leads to the smallest next step (pick the exam; pick the program; paste, upload or type a topic).
- **Check availability before promising it.** Show "ready-made material" only where it exists for the chosen exam or program; otherwise lead with own notes and public notes.
- **Ask for level when it first changes an outcome** (before the first generation), not before.
- **Drop the step counter** or count only the steps on the learner's path.

**Impact: high**, and it should be measured as time to the first answered question, not onboarding completion (section J). Profile type is used widely in the code [A]; inferring it rather than asking is a feasibility question for engineering, not a visual change.

### D10. Guidance tips

Inventory from this review's subagent [S]: about 20 one-time tips, none with a title, dismissed per browser (not per account), and a tip that is never dismissed shows on every visit.

| Group | Examples | Assessment |
|---|---|---|
| **Motivational, not tied to the learner's state** | "A quick return visit matters: reviewing concepts over time makes recall stronger than one long study session." · "Nice work with {topic}. Come back to review it again later — spaced review helps it stick." · "You're building a solid library. Try filtering by subject…" | **Remove.** They are true and useless at the moment shown. The second can show before any study [A]. This is the "generic, AI-sounding" group |
| **Feature promotion** | "You can turn this note into a quiz for someone else…" · "Export this review as a PDF…" · "Complete a quiz session to unlock session review and export…" | **Remove as tips.** If the feature matters, give it a visible control with a clear label. The export tip describes a button on the same page |
| **Compensating for unclear layout** | "Try Quick Review or Challenge Quiz to start tracking your performance on this note." · "Generate a Study Pack to unlock summary, key concepts, and quiz questions…" · "Haven't reviewed the full notes yet? Skim the source material before testing yourself." | **Replace with design.** A state-dependent primary action on the note page (D4) makes all three unnecessary |
| **Useful, contextual, actionable** | "Set a target completion date to see your weekly countdown and daily study budget." (with a button) · "Group related notes into a {plan} you can study as one set." (with a button) · "This Study Pack was copied. If the difficulty doesn't match your level, regenerate it…" | **Keep the intent, move it into the flow.** The target date belongs in the adoption step. Grouping belongs in the Library's selection bar and after import |
| **Teacher tips** | lesson-notes, DOCX, multi-select | Out of this review's learner scope; same test applies |

One tip is wrong in a way that matters: `assessment-covers-whole-plan` tells the learner "Practice and exams now cover this whole plan" on the multi-subject page where those actions are missing, and there it also shows a "Set target date" button that belongs to another tip [S][A].

**Rule proposed for any future tip:** it must name something true about this learner now, and offer the action. If it would read the same for every learner, it is help content, not a tip.

**Other guidance mechanisms.**

| Mechanism | Verdict |
|---|---|
| Post-session "What to do next" | **Keep and extend** (add "Back to plan", add the result of the practice to the Adaptive screen). The best guidance in the product |
| Quick Review AI Study Tip | Keep; it is built from the learner's misses [A-s]. Needs a content-quality read (section J) |
| Mentor tips, Companion excerpts | Keep; curator-written and tied to plan state [A-s]. Only on official sets |
| Dashboard recommendations | Rebuild as the single next step (D1) |
| Review-day commitment prompt | Keep; it is the learner's own choice and drives the reminder email [A-s] |
| Retention emails | Out of scope to verify; the two that deep-link to an activity are the right pattern [A-s] |

### D11. Help Center

**Current [S].** Fifteen guide cards opening in modals; deep links by URL hash; two callers, both to the progress guide. **The header says "Browse guides or search for answers" and there is no search field** [V] (`app/help/page.tsx:255`). No contact or support channel was found [S].

**Assessment.** Fifteen is not too many, but the list mixes three kinds: how the product works (Study Packs, Quiz Modes, Progress), how to do a task (Creating Notes, Bulk Generation, Export), and profile guides. A guide named "Learning Companion" explains "coach guidance, Today's Focus, and Mentor Tips", which are three separate things in the interface.

**Direction.** Do not expand. (1) Fix the copy or add a simple title filter. (2) Add contextual "How this works" links from the pages that need them most: the plan page, the Progress measures, Learning connections. The pattern exists (`HelpLink`). (3) Rewrite the progress guide when the progress wording changes, since it currently explains "ready" and milestones. (4) Add one way to reach a person. **Impact: low to medium.** The larger gain is needing Help less.

### D12. Learning Connections

**Current [S].** A page titled "Learning connections" under the Account group in the sidebar. Two roles (supporter, learner). Invite by email or single-use link; both sides must confirm. Two separate sharing switches: study activity (streaks, study days) and study progress (readiness, quiz scores, plan progress; "Personal notes and study material are never shown"). Either side can revoke; revoking ends all sharing. A guardian-consent step exists for some connections.

**What is good.** The consent model is careful: mutual confirmation, separate switches, the learner alone grants progress, revocation is one click, and the page says what is never shown.

**Problems.**

1. **The page opens with mechanics.** The first cards are "Invite with a link" and "Send an invitation". Nothing says, in learner terms, what the feature is for or what the other person will see before the learner commits to inviting someone.
2. **The name describes the relation, not the benefit.** The Help guide for the same feature is called "Helping Someone Learn" [S]; the landing page says "Help someone you care about learn" [S]. Three names.
3. **A learner has no entry point outside the sidebar.** The dashboard card appears only for supporters [S].
4. **Live placeholder legal copy.** The guardian-consent checkbox reads "Consent wording placeholder pending counsel: I attest that I am authorized to give guardian consent for this learning connection." with a code comment saying to replace it before relying on it [V] (`app/linked-learners/page.tsx:1063-1064`). **This is a defect to resolve regardless of any redesign** (decision L7).
5. **Revoke has no confirmation** [S]. Acceptable for a privacy control (revoking should be easy), but the page should say it can be re-invited.
6. Streaks are visible to a supporter and not to the learner themselves [A].

**Direction.** Keep it optional and out of the learning flow. Add a short introduction at the top of the page, shown until the first connection exists: who it is for (a parent, tutor, mentor or study partner), what they will see (a sample of the supporter view), what they will never see, and that either person can end it. Place it under Profile rather than as its own sidebar item [H]. Offer it once, contextually, where it is relevant: after setting an exam date ("Want someone to keep you company on this?") — never as a step. **Impact: low for most learners, high for trust.**

### D13. Private Profile and Settings

**Current [S].** Profile: Identity · Sign-in Methods (with password change) · Profile Type (with Exam Date and School Name inside it) · Learning Profile (level, program, bio) · Exam Focus or Study Focus · Top Performance by Note. Settings ("Configuration"): Preferences (theme, mobile nav, **Learning Style**) · Email Preferences · Plan & Billing · Account (sign out, export, delete).

**Problems.**

1. **Profile mixes four responsibilities**: public identity, account security, learner description, and goals.
2. **Account controls are split**: password and Google on Profile; sign-out, export and deletion on Settings.
3. **Near-identical names for unrelated things**: "Learning Profile" (Profile) and "Learning Style" (Settings).
4. **"Save Identity" also saves unsaved Learning Profile edits** because the save sends the whole form [S]. Separate cards with separate buttons that are not separate.
5. **Program has no asterisk and is validated as required** [S].
6. **The public-profile switch is not on Profile**; it is on the public page [S]. Reasonable, but a learner looking for privacy will look in Settings.

**Direction.** Three homes with one sentence each:

- **Profile = how others see me**: name, username, bio, public profile on or off, link to the public page.
- **Learning setup = what NoteLib should assume about me**: learner type, level, program. Goals live with the goal (D8).
- **Settings = account and app**: sign-in methods, password, email preferences, theme, plan and billing, data, delete.

The owner finds Settings satisfactory. The only Settings changes proposed are consistency ones: move sign-in methods and password in, rename the page title from "Configuration" to "Settings" to match the navigation, rename "Learning Style" (it sets how much encouragement and streak emphasis to show) to something like "Encouragement", and mirror the public-profile switch under a Privacy heading. **Impact: medium-low; low risk.**

### D14. Public Profile

**Current [S].** Name, username, bio, level and program chips, metric tiles (public notes, copies, shares, views), a "Learning Focus" summary, a featured note, the top eight public notes, share control. Visible by default; the owner can set it private.

**Assessment.** It works as an author page for notes. For trust it has counts but no reason to believe the author (no role, school or credential field [S]); an "Official" chip exists for official accounts. **It shows no plans**, because only administrators can make a plan public and plans have no share link [S][V] (`NoteCollectionController.java:260-261` as cited by the audit).

**Direction.** Small: show the author's stated role (profile type is already a chip), and, if personal plans become shareable (decision L6), list them here above individual notes. Do not add follower or social mechanics. Check that a new learner knows their profile is public by default [H]; consider asking at the first public note instead of defaulting on. **Impact: low now; medium if sharing plans is approved.**

### D15. Public note pages (preservation candidate)

**Current [S].** Summary → Key Concepts → a mini "Quick Check" quiz → flashcard preview → "Ready to quiz yourself?" → Full Notes → more ways to study → official-set callout → exam-hub callout → related notes (program, subject, author) → copy actions.

**Keep it.** The page lets a visitor learn something before asking for an account, and the copy-then-practise path through signup is the shortest route to value in the product [A].

**Friction worth fixing, nothing more.**

1. **One action, three labels**: "Copy to My Library", "Add to Library" and "Quiz yourself on this note" (twice) all lead to copying [S]. Pick one verb for saving and keep "Quiz yourself" as the practice entry.
2. **The official-set callout is item 12** and opens a list, not the set [S]. For a visitor preparing for an exam, "this note is one of 300 in a ready-made PNLE set" is the most valuable fact on the page. Move it near the top and link to the set preview.
3. **After the copy, onboarding is deferred** and the follow-up prompt has the catalogue-only program field and the per-browser flag (D9).
4. **`/notes` redirects to the Public Library** [A-s], which surprises a signed-in learner looking for their own notes. A routing fix, not a page change.

### D16. Shared quiz link (`/quiz/[token]`)

The page says "Save your score and start studying with your own notes" and the score is not saved or carried through signup [A-s]. Either carry it or change the sentence. A copy defect (audit question I-8).

## E. Progress and Weakness Model

### E0. What the owner's three screenshots show (second pass)

**Third-pass note.** This section is kept as written in the second pass. The two things it could not explain are now resolved in "What the production numbers show": the BS Computer Engineering plan is an empty plan, as predicted, and LET's zero is an artifact of an author adopting their own set, which is not the cause guessed at below (Study Packs owned by another account) but a close relative of it (no Study Packs copied at all).

All three are from an administrator account in dark theme at desktop width. The sidebar reads Dashboard · Review Sets · Library · Explore · Progress, then Profile · Learning connections · Settings · Help · Admin · Campaigns [O].

#### Image 1 — dashboard "Weak Areas" card

| Visible [O] | Against the code reading |
|---|---|
| Heading "Weak Areas", link "View progress report →" at the right | Matches (`dashboard-focus-areas-card.tsx:59-61`). The title "Weak Areas" is the Exam Reviewer variant of the card (`app/dashboard/page.tsx:983`) |
| Three rows: Organ Dysfunction 0%, Calcium role 0%, Chloride role 0% | Matches the "three lowest concepts" rule. All three are at exactly 0% |
| Each row has a rose segment of the same short width. Measured on the image, the segment is about 6% of the track | **Confirms the forced minimum width.** The code sets the width to at least 6% (`:67`), and three identical 6% segments beside "0%" is exactly that |
| No button inside the card, no counts, no dates, no note names | Matches `showAction={false}` for this profile (`page.tsx:986`) and the absence of any evidence fields |

**Still inferred from code, not visible:** that the number is all-time Challenge and Board Exam accuracy; that unanswered questions count as wrong; that there is no threshold or minimum evidence; that other practice does not change the card. The image cannot show whether these three concepts were answered wrongly or never reached. The image is cropped, so the card below it (expected from code to be "Adaptive Practice") is not visible.

#### Image 2 — Progress with LET Comprehensive Review selected

| Visible [O] | Against the code reading |
|---|---|
| Open selector with three options in this order: "All subjects", "LET Comprehensive Review" (ticked), "BS Computer Engineering — 1st Year" | Matches. The injected option for the selected plan is rendered straight after "All subjects" and before the regular options (`plan-picker.tsx:64-72`) |
| No back link above the page header | Matches: the back link is drawn only when the URL carries a plan id, and the default-to-primary step does not put one there (`progress-report-client.tsx:90-92, 605-617`) |
| Card: eyebrow "GOAL READINESS", title "LET Comprehensive Review readiness", text "Add subject plans with ready Study Packs to see this goal readiness.", ring "0% READY" | This is the rolled-up goal view (`:506-519`), so LET is this account's primary plan. The sentence shown is the view's **empty** text, which appears only when the total concept count is zero (`readiness-summary.tsx:180-199`) |
| Selector help text: "Switch between all subjects and one saved study plan." | Matches (`plan-picker.tsx:29`). It says "study plan" in an account whose navigation says "Review Sets" |

**Something I had not stated in the first pass:** in this account LET's rolled-up view is itself empty, at zero concepts. So the first screen is not "LET readiness" in any meaningful sense; it is an empty state with a 0% ring.

**What I cannot explain from the image.** Why LET counts zero concepts. The code allows several causes and the image does not distinguish them: its Subject Plans hold no notes; their notes have no Study Pack concepts; or the Study Packs are owned by a different account. The last is specific to curator accounts: readiness counts only Study Packs **owned by the viewer** [V] (`NoteCollectionService.java:3179-3188, 3215`), so an administrator whose set contains notes authored under another account would see zero. I am not guessing which applies.

The empty sentence is also a poor fit whatever the cause: it tells the reader to "add subject plans" to a plan that, by the selector's behaviour, already has some (see image 3), and it uses the structural word "goal".

#### Image 3 — Progress after selecting BS Computer Engineering — 1st Year

| Visible [O] | Against the code reading |
|---|---|
| Open selector with two options: "All subjects" and "BS Computer Engineering — 1st Year" (ticked). **LET is absent** | **Confirms the reported defect and matches the mechanism.** LET is not a regular option; it was present in image 2 only as the injected selected value |
| A back link "← Review Set" above the header, which image 2 does not have | **Explained by code, and missed in the first pass.** Choosing an option pushes `/progress?collectionId=…` (`progress-report-client.tsx:750-754`). The header draws a back link to that plan whenever the URL carries a plan id (`:90-92, 762`), on the assumption that the learner arrived from the plan page. Its label is the viewer's plan noun, so it reads "Review Set" |
| Card: "OVERALL READINESS", "How ready this set is right now", "Generate Study Packs and practice to see readiness.", ring "0% READY" | The single-plan view with zero concepts (`readiness-summary.tsx:151-157, 219-225`) |
| A second, dashed card: "No readiness yet" / "Generate Study Packs and practice to see readiness." | The same view's empty-subjects card (`:232-236`). **The same sentence appears twice on the screen**, once under a 0% ring |
| No "N of M notes … don't have a Study Pack yet" notice | That notice is drawn above the readiness card whenever the plan has notes without a Study Pack owned by the viewer (`progress-report-client.tsx:432-446`). Its absence means the counts are equal |

**Two consequences of the back link, both new.**

1. It is wrong about where the reader came from. They changed a dropdown; the link offers to go "back" to a plan page they were never on.
2. It labels a Computer Engineering year plan "Review Set". This is the viewer-based naming problem (section A, "What is confusing", item 1) seen on a real screen.

**What the image implies about this plan, and where my explanation has a gap.** Combining the selector rule with the missing notice, the code predicts that this plan, in this account, has **no Subject Plans and no notes of its own**: an empty top-level plan. That is an inference from the image plus the code, not something visible. It is also an odd shape for a plan named "1st Year", which I would expect to hold Subject Plans. **If it does hold Subject Plans in this account, the selector code I read does not explain why it is listed as an option, and the selector finding would need to be re-examined** against what production is actually running. One question to the owner settles it: does this plan have Subject Plans in that account?

#### What the images do not contradict, and what they leave open

Nothing in the three images contradicts a statement in this report. They leave these as code-only readings:

- that LET cannot be reselected without a full reload (the image shows it missing from the list, not the attempts to get it back);
- that "View full progress" from a non-primary multi-subject plan shows an empty view;
- everything about how the Weak Areas percentage is computed;
- what "All subjects" shows (no image of that state was supplied);
- anything about how a learner account, with adopted sets and real practice, would look.

### E1. Verified findings on the reported issues

#### The Progress selector (owner report: LET disappears after choosing another plan)

**The symptom is observed [O] (section E0, images 2 and 3). The root cause below is verified in code and fits both images. It is option filtering, not component state.** One gap remains open and is stated in E0: the shape of the BS Computer Engineering plan in that account.

1. The selector's options come from `GET /collections`, which returns **top-level plans only** [V] (`NoteCollectionService.java:224-226`).
2. `PlanPicker` then keeps only plans with **no Subject Plans** (`childCount === 0`), because Progress does not pass `includeParentCollections` [V] (`plan-picker.tsx:34-39`; `progress-report-client.tsx:763-768`).
3. A multi-subject plan such as LET Comprehensive Review is therefore **never a real option**. It appears only through a fallback that adds the *currently selected* plan when it is not in the list [V] (`plan-picker.tsx:65-67`).
4. On first load Progress selects the primary plan automatically [V] (`progress-report-client.tsx:605-617`), so LET shows through that fallback. The moment the learner picks anything else, LET is no longer the selected value, the fallback option is not rendered, and **there is no way to select LET again from the dropdown.** Only a full page reload brings it back, because the "default to primary" step runs once per page load [V] (`:544, 606-609`).
5. An existing test pins the filter as intended behaviour: "lists only leaf plans in the picker and switches to plan readiness" [V] (`app/progress/page.test.tsx:474`). So this is a design gap that was built deliberately, not a regression.

**The 0% and "No readiness yet" for BS Computer Engineering — 1st Year.** Because that plan was offered as an option, it has no Subject Plans in the owner's account (by the filter above). The plan view then reads readiness from the plan's own notes [V] (`NoteCollectionService.java:377-389`). It shows 0% with "No readiness yet" when those notes have no Study Pack concepts, including when the plan has no notes at all. The screenshot narrows this: the "notes without a Study Pack" notice is absent, which by the code means the plan has no notes of its own (E0, image 3). That remains an inference; the plan's contents are not visible. The presentation is wrong either way, and this is now observed [O]: a ring reading "0% READY", a card titled "No readiness yet", and the same instruction sentence printed twice. A zero and "nothing to measure" are different states shown as one.

**A back link appears as a side effect of using the selector** [O][V]. See E0, image 3. Any replacement for the selector should stop writing the plan into the URL in a way the header reads as "arrived from the plan page", or the header should only draw the link when the reader did arrive from there.

**The primary plan's own view can be empty too** [O]. In the owner's account the first screen (LET) shows the empty sentence and a 0% ring. The recommendation in E3 covers it: no ring and no percentage when there is nothing to measure, and an empty message that names the actual reason.

**A second, related defect found while tracing this.** The multi-subject plan page has a "View full progress" link to `/progress?collectionId={id}` [V] (`collection-detail-page-client.tsx:1257-1264, 3994`). Progress shows the rolled-up goal view **only when the selected plan is the primary plan**; any other plan goes to the single-plan view, which reads only the plan's own notes [V] (`progress-report-client.tsx:640-683`). A multi-subject plan has none [A]. So **"View full progress" from any non-primary multi-subject plan leads to 0% and "No readiness yet"**, however much the learner has practised in it. This follows from the code; it was not observed.

**What "All subjects" shows.** Not the plans. It shows a learner-wide report: an exam-goal summary (if an exam goal or study focus is set), six milestones, a "What to study next" card and one row per note subject [V] (`progress-report-client.tsx:323-386`). So the three selector states lead to **three different page designs with three different headline numbers**: goal mastery over every pack that matches the exam's programs, plan readiness, and rolled-up goal readiness.

**Intended selection model (recommendation).** The selector is trying to be a scope switch, a plan list and a goal view at once. Replace it:

- **Scope has two values: the active goal (default) or "All my study".** Shown as a two-part segmented control, not a dropdown.
- **Switching goal happens in the goal header**, the same control as on Today and the plan page, so there is one place to change context and it means the same thing everywhere.
- **Subjects are rows inside the page**, each expandable to its notes. They are not selector options.
- **Every plan, whatever its shape, uses the rolled-up read.** The primary-only special case goes away.

A single dropdown is the wrong control because its options are of different kinds (everything, a goal, a plan) and its contents change with the selection.

#### Weak Areas at 0% with a red bar (owner report)

**What the number is** [V] (`DashboardService.java:853-885, 1230-1275`; `ChallengeQuizService.java:3125-3170`):

- It is **all-time accuracy per concept name across the learner's completed Challenge sessions** (Board Exam is stored as a Challenge session [A], so it is included). Quick Review, Adaptive Practice and Long Exam answers do not count.
- The card shows **the three lowest concepts, with no threshold**. If a learner's three lowest are at 90%, the card titled "Weak Areas" shows them at 90%.
- **There is no minimum number of questions.** One question is enough for 0% or 100%.
- **An unanswered question counts as wrong.** The per-concept tally adds one to the total for every question in the session and one to correct only when the answer is right [V] (`ChallengeQuizService.java:3127-3147`). A timed session that ran out, or was submitted early, marks every untouched concept at 0%. The session's overall score uses answered questions as its base [V] (`:3149-3154`), so the two numbers on one result disagree about what counts.
- Names are merged by text across notes, so the same concept name in two notes is one line.

**Why a 0% bar is filled.** The bar width is forced to at least 6% [V] (`dashboard-focus-areas-card.tsx:67`), and anything under 40% is coloured rose [V] (`:23-31`). So "0%" renders as a short red bar. **Observed [O]:** in the owner's screenshot all three rows show a rose segment of about 6% of the track beside "0%". It is a deliberate minimum width, and it reads as "some amount of red".

**So what do "Organ Dysfunction 0%", "Calcium role 0%", "Chloride role 0%" mean?** Each concept appeared in at least one completed Challenge or Board Exam question and was never answered correctly there. Whether the learner **answered wrong or never reached the question cannot be told from the card or from the stored breakdown**. Given three concepts all at exactly 0%, a single short or timed-out session is a likely cause [I]. The screenshot shows the three zeros and nothing that would tell the two cases apart [O]. It is not evidence of a demonstrated weakness. On an administrator account the practice history may also be test activity, so the particular concepts carry no weight.

**It also never clears through remediation.** Practising those concepts in Adaptive Practice or Quick Review updates the concept record and leaves this card unchanged, because the card reads Challenge sessions only [V]. The card can only improve by taking more Challenge Quizzes that happen to include the same concept.

#### Dashboard → Progress disconnect (owner report)

Confirmed in code [V]. The link and the absence of any action or evidence inside the card are also visible in the screenshot [O]; where the link leads was not captured.

- "View progress report" is a plain link to `/progress` with no concept, note or plan carried (`dashboard-focus-areas-card.tsx:59-61`). For this account it would open the LET goal view of image 2: an empty state with no concepts on it.
- Progress has no concept-level list anywhere. Its smallest unit is a subject row, which links to the Library filtered by subject (`progress-report-client.tsx:372-380`).
- For an Exam Reviewer the Weak Areas card has **no action at all** (`showAction={false}`, `app/dashboard/page.tsx:982-988`); the practice button is in a separate "Adaptive Practice" card below it (`:989-1010`).
- The practice button targets **one note**, the note of the weakest concept's most recent session (`DashboardService.java:866-870`), not the three concepts shown.

Against the owner's six questions:

| Can the learner… | Today |
|---|---|
| See which concepts are weak | Three names on the dashboard. No full list anywhere |
| Understand why | No. No counts, no dates, no "missed 2 of 3" |
| Find the source notes | No. The concept is not linked to a note |
| Practise the affected concepts | Partly. One note's Adaptive Practice; plan-wide practice for students only |
| Track improvement | No. The card ignores the practice it sends the learner to |
| Return to the goal afterward | The Adaptive result offers "Take a Challenge" [A], not a way back to the plan |

#### One more finding: struggle is hidden on Progress

A concept with answers but **no correct answer yet** has a concept record with an empty last-correct time. Progress classifies a concept by its last-correct times only, and with none it returns "not practised" [V] (`ProgressReportService.java:603-619`). On every readiness surface that concept is counted as **"not started"**. The learner who has tried a concept three times and missed it three times is told they have not begun it. **Size [D]:** 395 of 2,753 concept records (14%) are in this state. Only 35 have two or more misses in a row, so a needs-work list must be built on "latest answer was wrong", not on the two-miss streak.

### E2. Why one percentage cannot carry this

The current "% ready" answers "what share of concepts did I answer correctly in the last three days" [A]. Shown under the word "ready" beside an exam countdown, a learner will read it as "how likely am I to pass". These are different questions, and the first has three properties that make it a poor stand-in for the second:

- **It decays on a timer.** A learner who mastered everything last week is at 0% today.
- **It is not weighted.** Every concept counts the same, whatever the exam emphasises [A].
- **One correct answer is enough.** A lucky guess on a four-option question counts as mastered.

None of that makes the measure useless. It is a fair measure of **recent recall**. It should be named that.

### E3. Proposed learner-facing model

Five separate things, each with a plain name, each answering one question. No combined score.

| Measure | Question it answers | Computed from (existing data) | Shown as |
|---|---|---|---|
| **Coverage** | How much of this have I tried? | Concepts with any answer ÷ all concepts | "142 of 380 concepts tried" + a plain bar |
| **Recent recall** | What do I remember right now? | Concepts correct within the review window (today's "mastered") | "96 recalled this week" — a count, not "% ready" |
| **Needs work** | What do I keep missing? | Concepts whose latest answer was wrong; "keeps slipping" when the miss streak is 2 or more | A list of concepts, with evidence |
| **Review due** | What should I revisit? | Concepts correct before, now outside the window; memorisation cards due (decision L5) | A count and one button |
| **Test results** | How do I do under exam conditions? | Scores of completed Challenge, Long Exam and Board Exam sessions over time | The last few scores as a simple trend |

Rules that keep it honest:

1. **A concept is in exactly one state:** not tried · needs work · recalled recently · due again. "Not tried" means no answers at all. This fixes the hidden-struggle finding above.
2. **Never call anything weak without an answer to show for it.** Unanswered and unseen questions are not evidence. "Needs work" requires at least one wrong answer the learner actually gave.
3. **Show the evidence beside the label.** "Missed 2 of your last 3" or "Missed on 12 Dec". A learner can argue with a label; they can check a count.
4. **Say what the window is.** "Recalled in the last 3 days" in the interface, not only in Help.
5. **Keep the word "ready" for test results, and only as the learner's own scores.** "Your last three Board Exam scores: 58%, 64%, 71%" is a fact. "71% ready" is a prediction NoteLib has no basis for. If a readiness statement is ever wanted, it needs an exam blueprint and outcome data first (decision L4).
6. **No bar for zero, and colour is never the only signal.** A zero is an empty track with the text "0 of 3 correct". Red/amber/blue thresholds get a text label too.
7. **No ring and no percentage when there is nothing to measure.** Both Progress screenshots show "0% READY" for a plan with zero concepts [O]. That state gets a sentence naming the reason (no notes yet; notes without study material; nothing practised) and the action that fixes it, said once.

### E4. How the screens use it

**Dashboard.** "Needs work" replaces "Weak Areas / Weak Concepts", built from the concept record and scoped to the active goal:

```
Needs work                                             See all 14 →
  Chloride role            missed 2 of 2 · Fluids & Electrolytes
  Calcium role             missed 2 of 3 · Fluids & Electrolytes
  Organ dysfunction        missed 1 of 1 · Critical Care
[ Practise these ]
```

- "Practise these" starts plan-scoped Adaptive Practice, which already selects weak and due concepts across the plan [V].
- "See all" opens **Progress filtered to Needs work**, not the top of the report.
- Empty state: "Nothing here yet. Concepts you miss in practice will show up here." It does not ask the learner to take a particular quiz type first.

**Progress.** One page, two scopes (active goal, all my study):

1. Header: goal name and date, with the five measures as a summary strip.
2. **Needs work** list (concept, evidence, source note link, last seen), with one "Practise these" button and a per-concept "Open note".
3. **Review due** with one "Review now" button.
4. **By subject**: one row per subject with coverage and recall counts, expandable to notes.
5. **Test results**: recent scores.
6. Milestones are dropped or reduced to one line [I]. Six checkpoints on a number that decays ("a concept stays mastered only while it's fresh") reward and then un-reward the learner for the same work.

**After practice.** The Adaptive Practice result says what changed: "Chloride role: now recalled. Calcium role: still needs work." Then "Back to {plan}" beside "Take a Challenge". This is the missing "did it help?" and "where was I?"

**Plan and note pages.** The same four concept states and the same words. The note's Key Concepts chips already show "Needs work" and "Due" [A-s]; they become the reference wording.

### E5. Should Progress be a hub, contextual, or both?

**Both, with one model.** A short strip inside the plan (coverage, due, needs work) answers "how is this plan going?" where the learner already is. The Progress page is the same model at full detail and is the only place with the concept list and the test history. What must not happen is what exists now: different numbers under the same word in different places.

### E6. Entitlements

Due timing and per-note "concepts due" are Plus/Pro today [A-s]. The model above does not need that line moved: coverage, the needs-work list and test results can be shown on every plan, while review timing ("due in 2 days", per-note due counts) stays where it is. Whether a Free learner sees the **count** of due concepts is an existing rule this report does not propose to change.

## F. Collections and Learning Journey Experience

### F1. Why collections feel administrative

The owner's concern is supported by how the entity is presented, not by what it can do.

1. **The page is organised around the container's properties**, not the learner's task: readiness card, Today's Focus card, Companion, then a list of rows with status chips [A-s]. It reads like a tracker of items.
2. **The vocabulary is structural**: Goal, Subject Plan, Section, "Not in a section", Primary, Build [A]. "Goal" names a container level here and a learner intention elsewhere (exam goals). The same word means two things.
3. **The name depends on the viewer** [A]. A learner cannot build a stable idea of what a "Review Set" is if the same thing is a "Study Plan" on a classmate's screen.
4. **Reading is not continuous.** Each note is a separate page reached from the list, with no next or previous [A-s]. A plan is a table of contents with no book behind it.
5. **Creating one starts in a builder** [A-s], a tool for arranging rows. That is right for a curator and heavy for a learner who wants to keep four handouts together.
6. **A personal plan cannot be shared.** Only administrators can publish a plan and there is no share link for plans [S]. The answer to "can personal collections become shared learning resources?" is, today, no. Individual notes can be made public or shared privately; the arrangement cannot.

### F2. One entity, three experiences

The data model does not need to change to support different expectations. One collection entity with an optional second level and free-text sections [A] covers all three cases below. What should differ is **presentation, chosen by what the plan is** — which the data already knows:

| | **Notebook** | **Guided set** | **Course plan** |
|---|---|---|---|
| Example | "Anatomy", my four Biology handouts | Official PNLE Review Set | BS Computer Engineering, 1st Year |
| How to recognise it (existing data) | Not adopted (`sourcePlanId` empty), owned by the learner | Adopted from an official set that resolves to an exam [A] | Adopted, children carry term labels [A] |
| Learner expectation | "My material, my order. I read, add and rearrange." | "Someone who knows the exam arranged this. Tell me where I am and what is next." | "This follows my terms. Show me this term." |
| Leading element | Contents (the notes), a visible "Add" | Next step and whole-set actions | Current term, then subjects |
| Emphasis | Reading and adding | Sequence, coverage, tests | Term grouping |
| Editing | Always visible | Present, quiet ("Customise") | Present, quiet |
| End state | None needed | Set covered; exam date reached | Term covered |
| Suggested noun (decision L3) | Notebook | Review Set | Study Plan |

A fourth experience, **textbook**, is what a notebook becomes when read in order: a contents list, continuous reading with previous and next, and "check" points after each note. It is a reading mode of any plan, not a separate type.

**"Study Journey" should not become a learner-facing type.** A journey implies a guided path with a beginning and an end. The guided set already is that, once it has a real next step and a notion of being covered. Adding a noun would add a fifth name to an entity that has too many.

**Can the current entity carry this without expansion? Yes** [I]. Notebook, guided set and course plan are the same rows read differently. The one capability with no data behind it is sharing a personal plan (F6).

### F3. The plan page, redesigned around the learner's task

One page structure, with the leading block chosen by type:

```
← All plans                                           [goal switcher]
PNLE Review Set                          Exam: 14 Mar · 84 days  [edit]
From NoteLib's official set · 6 subjects · 312 notes

┌ Next step ─────────────────────────────────────────────────────┐
│ Continue Fluids & Electrolytes — note 5 of 18: Chloride balance │
│ [ Continue ]        or: Review 12 due · Practise 14 needs-work  │
└─────────────────────────────────────────────────────────────────┘

Across the whole set
[ Practise weak & due ]   [ Review due (12) ]   [ Take a test ▾ ]

Subjects
▸ Fundamentals of Nursing        18 notes   tried 120/140   needs work 3
▾ Fluids & Electrolytes          18 notes   tried 31/96     needs work 9
     1 Body fluid compartments      recalled
     2 Sodium balance               due again
     …
▸ Maternal & Child               …

Progress in this set:  142 of 780 concepts tried · 96 recalled this week · 14 need work   [details]

Guide from the curator (Companion)                                  [open]
Customise this set
```

What changes from today:

- **"Next step" is the next untried note in order**, not the most recently practised one, and on a multi-subject set it is inside the subject the learner is working through, not always the first subject.
- **Whole-set actions are at the top of the top-level page.**
- **Subjects expand in place** to their notes, so the hierarchy is visible on one page. The subject page still exists for depth.
- **The hierarchy is shown as contents** (subject → notes), which learners know from books and courses, and the level names ("Goal", "Subject Plan") do not need to appear at all.
- **Progress is a one-line strip** with the same words as the Progress page.
- **Edit is "Customise"**, at the bottom for adopted sets and prominent for notebooks.

### F4. The multi-subject Review Set problem

**Verification status.** The audit read the gates directly [A]; this review re-read them and confirms the code [V] (`collection-detail-page-client.tsx:3641, 3647-3655, 3694, 3728-3734, 3846-3849`). On the top-level page of a multi-subject plan, `items` is empty, so:

| Action | Top-level page today | What the server supports |
|---|---|---|
| "Practice Weak Areas Across This Plan" | Not rendered (`items.length > 0` is false) | **Supported from the top level**: the service uses the children as strata when a plan has them [V] (`QuickReviewAdaptivePracticeService.java:333-346`) |
| Terminal exam (Board Exam / Long Exam / Challenge) | Disabled, with "Generate a Study Pack for at least one note to start an exam." | Board Exam samples the whole Review Set when started from a Subject Plan [A]. Long Exam covers one plan's own notes only [A-s] |
| "Review Due Concepts" | Not rendered | The plan-scoped practice above already includes due concepts [V] |
| "Continue" | Always the first subject in display order | — |

It has **not been observed in a browser**. It should be confirmed on a test account before work is scheduled (section J). The frontend tests mock the top-level view with empty items [A], which is consistent with the reading.

**This is a functional defect, not styling.** The page a learner lands on after adopting the flagship product is the only plan page where whole-plan actions cannot be started, and the disabled exam button gives an explanation that is false (the set has hundreds of ready Study Packs). A curator-facing tip on the same page says practice and exams "now cover this whole plan" [S].

**Correct interaction.**

1. **Whole-set practice** starts from the top-level page, calling the existing plan-scoped practice with the top-level plan. No server change appears necessary [V]; confirm with a real request.
2. **The test button** on the top-level page starts the same whole-set exam that a Subject Plan page starts today. The client currently needs a note with a Study Pack as the launch anchor (`primaryExamItem`); on the top level it has none. The fix is to resolve an anchor from the children or to let the launch take the plan itself. That is a feasibility question for engineering (section J), and Long Exam's one-plan scope needs a product answer: on a multi-subject course plan, does "Take the Long Exam" mean the whole year or one subject?
3. **Review due** is one button with the count, starting plan-scoped practice.
4. **Continue** goes to the first subject that still has untried concepts, the rule the dashboard hero already uses [V] (`dashboard-primary-collection-hero.tsx:26-32`).
5. **The disabled-state text is specific**: no ready notes, plan limit reached, or Pro only.

**Reach [D]: this defect sits on the main path.** All 8 official sets are multi-subject, and 125 of the 130 accounts with a primary plan have a multi-subject one. The split of adopted versus self-built plans is still unmeasured (Q3 timed out), but with every official set multi-subject, the multi-subject primaries are very likely adopted sets [I]. No Long Exam session was started in the last 30 days, so the Long Exam scope question in item 2 can wait; whole-set practice and the Challenge or Board Exam launch are the parts that matter.

### F5. Creating and organising a personal notebook

**Today.** Library → select notes → "Add to {plan}", or "New {plan}" → builder; after a bulk import, "Add these N drafts to a {plan}" [A-s]. The only pointer from "several notes" to "one plan" is a Library tip at three notes [A-s].

**Direction.**

- **Creation is one field**: a name. Then the notebook page with "Add notes" (pick from Library, upload files, write, or type topics). The builder remains for reordering and sections.
- **Import asks where the files belong first**: "Put these in: [new notebook: Biology] [existing…] [just my Library]". Today the offer comes after the drafts exist.
- **Sections are optional headings** the learner can add inline ("Add heading"). "Not in a section" becomes no heading at all.
- **Reading mode**: open a notebook and read note after note with previous and next and a contents drawer.
- **A notebook's page leads with its contents**, with "Check yourself on this notebook" as the practice action once any note has study material.
- **Notes without study material are obvious and fixable in one action** ("3 notes have no practice questions yet · Generate"), with the quota cost stated.

### F6. Discovery, preview, adoption and sharing

| Step | Today | Direction |
|---|---|---|
| Discover | Explore tab, exam hubs, onboarding branch, dashboard section [A-s] | Unchanged places. Add the set callout near the top of public notes (D15) |
| Preview | "Preview this plan" on hubs; published list with a highlight [A-s][S] | A real preview page for a set: subjects, note count, two or three sample notes readable in full, what adopting does |
| Adopt | Deep copy with ready Study Packs; becomes primary if none [A] | Keep. In the same step ask the one useful question (exam date or target date) and say plainly: "This is now your copy. You can add your own notes or remove any." |
| After adopting | Plan page; a tip suggests a target date [S] | Plan page with next step; date already asked |
| Updates | Additions only, shown on an update card on the plan page and by a notification when the curator publishes [V] | **Revised in the fourth pass: not sufficient.** It works for a set that grows by adding notes to existing Subject Plans. When the Subject Plans themselves are replaced, an early adopter gets new plans beside the old ones or a "Detached from source" message, and 39 of 49 learner LET copies are in that position [D][V]. See "Two further production counts" and decision L12 |
| Copy a single note | Works, with Study Pack [A] | Keep; offer "add to a notebook" at the moment of copying |
| Share a personal plan | **Not possible** for non-administrators [S] | Product bet (decision L6): share a notebook by link as a read-only page whose notes are the learner's public notes; private notes are listed as unavailable. Publication to the public catalogue stays curated |

**Official and personal should look different at a glance**: an "Official" mark and the curator's name on guided sets; "Built by you" on notebooks; "Your copy of {official set}" on adopted ones.

### F7. How multiple notes contribute to one topic

Today, several notes on one topic are connected only by sitting in the same plan and by same-name concept merging inside a subject on Progress [A-s]. Three low-cost improvements, in order of value:

1. **Concept → notes.** On the needs-work list and in practice results, show every note in the plan that teaches the concept (same name match that Progress already uses). This answers "where do I read about this?" for scenario D.
2. **Subject-level check.** "Check yourself on this subject" using plan-scoped practice restricted to one subject. The scoping mechanism exists [V].
3. **Subject summary** (a combined overview of a subject's notes) is a larger bet involving generation cost and quality review. Not recommended now [H].

A concept graph or prerequisite model is not recommended. There is no evidence learners need it, and it would be a new system to maintain.

## G. Learner Journey Recommendations

For each scenario: friction today (with evidence label), the proposed journey, and whether it is a real improvement.

### A. New exam reviewer — "I want to prepare for my upcoming PNLE."

**Today.**

1. Finds the PNLE hub or a public note. On the hub, "Start this…" as a visitor carries only the exam slug through signup [A-s][S].
2. Signs up, verifies email, answers profile type, program, level and exam date, chooses ready-made, clicks "Start this Review Set" [A-s].
3. Lands on the top-level Review Set page: subject cards, a readiness card at "Not started", a "Continue" pointing at the first subject, no whole-set practice, a disabled exam button [A][V].
4. Opens a subject, opens a note, does Quick Review. The result card guides the next step [A].
5. Next day the dashboard shows "% ready", a countdown, "Start Board Exam" (Pro), Weak Areas (empty until a Challenge Quiz is completed) [V].
6. Three days later readiness has dropped by itself [A].

**Friction:** intent lost at signup; four questions before material; the landing page of the set has no start-here action; the daily screen offers a Pro action first; the only "am I ready" number falls without explanation.

**Proposed.** Hub or note → "Start the PNLE Review Set" → signup → adopted immediately → "When is your exam?" (optional) → set page with **Next step: Fundamentals, note 1 · Start**. After the first check: "Next note" or "Practise what you missed". Today screen next morning: "PNLE · 83 days. Continue Fundamentals, note 2. 4 concepts due." Progress shows coverage rising steadily and recall as a separate, explained count. Test results appear after the first Challenge or Board Exam.

**Is it better?** Yes for the first session (fewer steps, intent kept, one start action) and for interpretation (coverage does not decay). **Not solved:** whether the learner is actually ready for the PNLE. The proposal is honest about that rather than answering it.

### B. Student with an exam next week — "I have a Biology exam next Friday, and my teacher gave us four PDF handouts."

**Today.** `/notes/import` takes up to 20 files and creates one draft per file with no generation; then "Add these 4 drafts to a Study Plan" [A-s]. Each draft needs "Generate Study Pack" (four of the Free plan's ten monthly generations [A-s]). The plan page then lists four notes; a target completion date can be set to get a daily budget [A-s]. Study is per note; Challenge across the plan is available, capped at three source notes and two sessions a month on Free [A-s]. There is no exam date for a student outside the profile page, and no dashboard pacing for students [A].

Two risks: scanned PDFs or photos need OCR, which is off in production per the owner's brief while the upload panel still lists image formats [A]; and the 30-page limit per PDF [A-s].

**Friction:** five separate decisions (import, group, generate ×4, set a date in a non-obvious place); nothing connects "exam on Friday" to a schedule; multi-note practice is limited on Free; an image upload fails late.

**Proposed.** "New notebook: Biology exam" → "When is it?" (Friday) → drop four PDFs → one confirmation: "Create study material for 4 notes (uses 4 of your 10 this month)". The notebook page shows the four notes, "Next step: read Handout 1", and a plain schedule from the date: "About 30 concepts a day for 6 days". Reading mode moves through the handouts. "Check yourself on this notebook" runs plan-scoped practice. Image formats are not offered while OCR is off.

**Is it better?** Yes: one flow in place of five, and the date drives the pacing that already exists for plans [A-s]. **Depends on:** a goal with a date for students (D8), and an owner decision on whether the Free multi-note limits fit this case (not proposed for change here).

### C. Returning learner — "I studied yesterday. What should I study today?"

**Today.** A student sees the "Continue Studying" spotlight with a sensible ranking (resume, retry the lowest Quick Review, first Challenge, latest pack) [A-s]. An Exam Reviewer does not: they see the hero whose button opens the plan, a due-concepts card only if nothing is in progress, and "Start Board Exam" [A][S]. The plan page then points at the note practised most recently [A].

**Friction:** the answer exists server-side and the screen shows a fraction of it; the Exam Reviewer, the profile with the clearest goal, gets the least direct answer.

**Proposed.** Today: goal line, then one step with its reason. "Review 6 due concepts from Fundamentals (about 5 minutes)", then "Continue Fluids & Electrolytes, note 5". One button each, performing the action. Same for every learner profile.

**Is it better?** Yes, and it is mostly exposure of existing logic. **Needs deciding:** the order of the four step types when several apply (resume, due, continue, needs-work). The order proposed in D1 is a hypothesis [H].

### D. Learner struggling with a topic — "I keep getting questions about electrolytes wrong."

**Today.** Where can the learner see this?

- Dashboard Weak Areas: three concept names at all-time Challenge accuracy, no note, no reason [V].
- Note page: "Needs work" chips on concepts, per note [A-s].
- Progress: subject rows; concepts never answered correctly count as "not started" [V].
- Result screens: weak concepts → Adaptive Practice [A].

Adaptive Practice does target missed concepts, with explanations after each question [A-s]. But the learner cannot ask "show me everything about electrolytes I keep missing", cannot see which notes cover it, and the dashboard card does not change after they practise [V].

**Proposed.** Needs-work list (dashboard and Progress) grouped by subject: "Fluids & Electrolytes: Chloride role (missed 2 of 2), Calcium role (missed 2 of 3)". Each concept shows its source notes. "Practise these" runs a focused session. The result says which moved out of needs-work. The list shortens. "Back to PNLE Review Set" returns to the plan.

**Is it better?** Yes; this is the scenario where the current product has the right engine and the least visible controls. **Open question [H]:** whether practice alone fixes a misunderstanding. The result screen should offer "Read the note" as prominently as "Practise again" when the same concept is missed repeatedly, which the Quick Review next-step rule already does for a first miss [A].

### E. Learner building a notebook — "I want to organize my Anatomy notes into something I can read, study and eventually share."

**Today.** Organise: possible (plan, sections, builder) [A-s]. Read: note by note from a list, no continuous reading [A-s]. Study: per note, plus plan-scoped practice [A][V]. Share: individual notes can be made public; **the notebook cannot be shared or published** by a non-administrator [S].

**Friction:** the plan is presented as a tracker; the builder is the creation experience; the "eventually share" half of the goal has no path.

**Proposed.** A notebook that leads with contents and reading (F5), "Check yourself on this notebook", and, if approved (decision L6), "Share notebook" producing a read-only link.

**Is it better?** For organise, read and study: yes, with presentation changes only. For share: only if the owner accepts a new capability with moderation and privacy implications. Without it, the honest message to this learner is "you can publish notes one by one".

### F. Learner with several goals — "I'm preparing for LET while also studying Computer Engineering."

**Today.**

- One profile type and one program per account [A]. As an Exam Reviewer, both plans are called "Review Sets" and the dashboard is exam-shaped; as a Student, Board Exam mode is hidden [A-s].
- One primary plan drives the dashboard hero and the Progress default [V]. The other plan is reachable from the plans list.
- Exam goals know LET; nothing represents Computer Engineering as a goal except study focus, which adding an exam goal clears [V].
- Progress: the reported selector defect. After viewing the second plan, the multi-subject primary cannot be reselected [V].
- Weak Areas and due counts mix both subjects [V].
- Switching what "matters today" means going to the other plan page and pressing "Set as primary" [V] (`collection-detail-page-client.tsx:3639-3640`).

**Friction:** the product supports one context at a time and hides the switch in a plan-page menu; the profile type forces one identity for two kinds of study.

**Proposed.** Two goals, one active. The goal header reads "LET · Sept 2027 ▾" and switches to "Computer Engineering, 1st Year" in one tap, on Today, the plan page and Progress. Everything on those pages follows the active goal. "All my study" on Progress shows both side by side. The plan's noun and available test come from the plan, not the profile.

**Is it better?** Yes, and it resolves the selector defect at the root. **Largest dependency:** behaviour that keys off profile type (dashboard shape, exam-mode visibility) would need to key off the active plan's kind. That is the most invasive part of strategy B and should be staged (section H).

**How common this scenario is [D]:** rare. Fewer than 10 accounts have more than one top-level plan, against 138 with exactly one. The selector defect should still be fixed, but the goal switcher and the profile-type change are not justified by current use and move to the bets.

## H. Comparison of Strategies A, B and C

### What each strategy is

- **A. Incremental.** Keep the navigation and the concepts. Fix the verified defects, rebuild Weak Areas on the concept record, make hero buttons perform their step, remove weak tips, rename "ready".
- **B. Targeted restructuring.** Everything in A, plus: one learner-facing goal with a switcher; dashboard, plan page and Progress scoped to it; plan presentation by kind; the five-measure progress model; intent-preserving, shorter onboarding. Existing entities and services are reused.
- **C. Learning OS redesign.** A new top-level structure (for example Today / Learn / Practise / Progress), plans and notes re-presented as a guided path, activity modes consolidated into fewer learner-facing tools, profile types retired from the interface, a new goal entity with migration.

### Assessment

| Criterion | A. Incremental | B. Targeted restructuring | C. Major redesign |
|---|---|---|---|
| **Learner benefit** | Real but local. Removes misleading numbers and dead ends. The learner still assembles the journey | High. One goal carried across the three pages a learner uses daily; struggle becomes visible and actionable | Potentially highest, but unproven. Depends on design bets with no learner evidence yet |
| **Complexity reduction** | Small. Same number of concepts, fewer contradictions | Meaningful. Four goal representations shown as one; one "weak" definition; one progress vocabulary; fewer dashboard cards | Largest on paper. Risk of replacing known complexity with new, untested structure |
| **Learning effectiveness** | Modest. Better feedback honesty | Good. Clear next step, due review and needs-work practice become the default path; coverage and recall separated | Unknown. No evidence that a new structure teaches better than B's |
| **Feature preservation** | Full | Full. No mode or entity removed; some are regrouped | Partial. Consolidating modes and retiring profile types removes or hides things some learners use |
| **Engineering effort and risk** | Low. Mostly frontend, several items of a few files each. Step 0 fits existing release sizes | Medium, staged. Mostly frontend plus a few read endpoints (concept list, goal-scoped focus). The profile-type-to-plan-kind shift is the riskiest piece and can come last | High. Touches most learner-facing routes, the collection page (over 4,000 lines), the note page and the dashboard at once |
| **Data migration** | None | None to start (presentation over existing fields). Optional later consolidation of exam date / target date | Required (goal entity, possibly activity history remapping) |
| **Existing-user disruption** | Minimal. Numbers change meaning (needs a short explanation) | Moderate. Dashboard and Progress look different; plans keep their content and URLs. Needs a "what changed" note | High. Navigation, names and pages all move for every user at once |
| **Subscription and entitlement compatibility** | No conflict | No conflict found. Collections have no plan gates [A-s]; due-timing stays Plus/Pro. Must be re-checked item by item when designed | Conflict likely. Mode consolidation collides with per-mode quotas (Challenge, Adaptive, Long Exam, Board Exam counted separately [A-s]) |
| **Mobile** | Small gain (Progress reachable if added to the tab bar) | Good. Fewer cards, one primary action, goal switcher in the header. Designed mobile-first | Could be best; largest design and test surface |
| **Accessibility** | Fixes specific issues (colour-only bars, native select behaviour) | Fixes those and reduces reading load per screen. New components (switcher, expandable subject rows) need a review | Everything must be re-audited |
| **Maintainability** | Slightly better (one weak definition) | Better. Profile-specific dashboard branches shrink; one progress model; fewer one-off tips | Best in theory after a long period of running two structures |
| **Constraint fit** | Fits a small database and a solo owner | Fits if staged; new reads must be cheap (the database is small and has failed under read bursts, per `CLAUDE.md`) | Poor fit now: the next releases are committed to a dated model migration, and the database cannot absorb heavier aggregate reads |

### Recommendation: B, staged, starting with A's defect fixes

1. **The evidence points at connection, not capability.** Every scenario in section G fails at a join (intent lost at signup, a button that opens the wrong level, a number meaning something else on the next page), and in nearly every case the server already computes what the screen needs. That is the profile of a restructuring problem.
2. **A alone leaves the central question answered "no".** After A the product would be more honest and less buggy, and a learner would still have four goal representations and a per-profile dashboard.
3. **C is not supported by evidence.** There is no usage data, no learner test and no browser observation behind this review. Redesigning navigation and consolidating modes on that basis would be a design preference presented as a finding. C's valuable ideas (activities named by purpose, a goal-first home) are reachable from B without the disruption.
4. **B can stop at any stage and still be an improvement.** Each stage below is useful alone.

### Suggested staging (a proposal, not a roadmap)

| Stage | Contents | Depends on |
|---|---|---|
| **0. Defects** | Multi-subject plan actions; Progress selector and non-primary goal view; Weak Areas card (zero bar, unanswered-as-wrong, no threshold, link target); wrong-only concepts shown as "not started"; consent placeholder copy; Help "search" copy; shared-quiz "save your score" copy; hero button performs its step | Browser confirmation of each (section J) |
| **1. Honest progress** | Five-measure model and wording; needs-work list with evidence and source notes; "ready" retired as a percentage; Progress in the mobile tab bar | Decisions L4, L5 |
| **2. One goal** | Goal header and switcher; exam date, exam goal, primary plan and target date presented as one; Exam Focus leaves Profile; dashboard rebuilt as Today for the active goal | Decisions L1, L2 |
| **3. Plans by kind** | Notebook / Review Set / Study Plan presentation; plan page with next step and contents; previous/next on notes; simpler notebook creation and import | Decision L3 |
| **4. Entry** | Intent-preserving signup; shortened, progressive onboarding; set preview page | Feasibility of inferring profile type |
| **5. Bets** | Shareable notebooks; activities grouped by purpose; behaviour keyed to plan kind instead of profile type | Decision L6; learner testing |

Stages 1 to 4 each touch several areas and would be more than one release at the project's usual release size (three or four items). Nothing here changes the scope of `v0.182.0`.

### Staging revised by the production numbers (third pass)

The table above is the first-pass order, kept so the change is visible. The numbers [D] reorder it. The reason is in "What the production numbers show": very few learners are practising, nearly all plans are multi-subject adopted sets, Exam Reviewers are the main audience, and the Progress page is hardly visited.

| Stage | Contents | Why it is here now |
|---|---|---|
| **0. Defects, reordered** | First: multi-subject plan page actions. Second: Exam Reviewer dashboard (button performs its step, resume, due card not lost). Third: wrong-only concepts shown as tried. Then the selector, the Weak Areas bar and the untrue copy. The consent wording is independent and still urgent | All 8 official sets and 125 of 130 primary plans are multi-subject; 215 of about 305 accounts are Exam Reviewers |
| **1. First and second session** (was parts of stages 2, 3 and 4) | Plan page with a real next step and whole-set actions; previous and next on notes; Today's single next step, including a designed no-plan state; signup that keeps the chosen set; adoption that asks for the date | About 124 accounts have a plan and about 8 learners completed a Quick Review in 30 days. The gap between having material and using it is the largest one visible |
| **2. Honest progress, in place** (was stage 1, reduced) | The wording change and the needs-work list on the plan page and dashboard; Weak Areas rebuilt on the concept record. The standalone Progress page gets the fixes and the wording, not a rebuild | 8 Progress plan views in 30 days; 158 learners have a concept record and almost none a Challenge history |
| **3. One goal, simplified** (was stage 2) | Plan and date shown as one goal; exam goals leave the learner-facing interface; Exam Focus leaves Profile. No switcher | 17 accounts use exam goals; fewer than 10 have more than one plan |
| **4. Onboarding and plans by kind** | Shortened onboarding; notebook presentation and creation | Unchanged in content. Notebook work waits on Q3 (adopted versus self-built is unmeasured) |
| **5. Bets** | Shareable notebooks; activities by purpose; goal switcher; behaviour keyed to plan kind; Memorisation in review-due is dropped | Scenario F is rare today |

**A caution on this reordering.** It follows counts, and the counts cannot say why practice is low. If the cause is outside the product (few new learners, off-season), stage 1 will not move it. One cheap check before committing: of the accounts that adopted a set, how many ever completed a session, and how many completed a second one. That is a read-only count and would say whether the loss is before the first session or after it.

**Fourth-pass result: the check supports this order and adjusts two things.** 135 adopters, 63 with any completed session, 40 with two, 13 with sessions on more than one day [D].

1. **Stage 1 is "first session and second day", with the second day weighted equally.** Fifty of the 63 who studied did not study on another day. Add to stage 1: confirm that the due-concepts and inactivity emails are being sent in production, and make the dashboard's next step the first thing a returning Exam Reviewer sees (already item 6).
2. **Stage 0 gains the stale-copy finding (item 5a)**, pending decision L12. Thirty-nine of 49 learner LET copies hold an early 43-note version. A learner who returns to a plan that is one-eighth of what the catalogue now shows is on the main path, and nothing in the fixes listed so far addresses it.

Strategy is unchanged. Nothing in these two counts bears on the choice between A, B and C beyond what the third pass already said.

**Fifth-pass addition.** The stale-copy finding is wider than LET: 74 of 136 learner copies across three sets [D]. Stage 0 therefore opens with two things that are not interface work: the curation caution and the deletion guard (item 5b, decision L13), so the number stops growing, and the decision on how to move existing copies (L12). The multi-subject plan page fix (item 1) stays first among the interface items, and it should be designed knowing that many of the plans it renders currently have, or will have after an update, old and new subjects side by side. Strategy and the remaining order are unchanged.

## I. Design Concepts

**These are text wireframes.** The tools in this session cannot produce images, and no browser was available. Apart from the three owner screenshots (section E0), nothing below was checked against the current visual design. They show content, order and the primary action. They are exploratory, not specifications.

### I1. Today (dashboard), mobile width

```
┌──────────────────────────────────────────┐
│ PNLE Review Set ▾            84 days left │   ← goal header; ▾ switches goal
├──────────────────────────────────────────┤
│ Good morning, Ana                         │
│                                           │
│ NEXT                                      │
│ Review 6 concepts due                     │
│ From Fundamentals of Nursing · ~5 min     │
│ [        Review now        ]              │   ← the one primary action
│                                           │
│ Then: Continue Fluids & Electrolytes      │
│       Note 5 of 18 · Chloride balance  ›  │
├──────────────────────────────────────────┤
│ Needs work (14)                 See all › │
│  Chloride role     missed 2 of 2          │
│  Calcium role      missed 2 of 3          │
│  Organ dysfunction missed 1 of 1          │
│  Practise these ›                         │
├──────────────────────────────────────────┤
│ This week   4 study days · 62 answers     │
│ Coverage    142 of 780 concepts tried     │
├──────────────────────────────────────────┤
│ Other plans                               │
│  Computer Engineering, 1st Year        ›  │
└──────────────────────────────────────────┘
 [ Today ]  [ My plan ]  [ Library ]  [ Progress ]
```

States to design: no goal yet (one question: what are you working toward?); goal with nothing practised (Next = first note); nothing due and nothing weak (Next = continue; needs-work row hidden, not shown empty); unfinished session (Next = resume).

### I2. Plan page — multi-subject Review Set, desktop width

```
← All plans                                                    PNLE Review Set ▾
────────────────────────────────────────────────────────────────────────────────
PNLE Review Set                                       Exam: 14 Mar 2027 · 84 days
Your copy of NoteLib's official set · 6 subjects · 312 notes            [edit date]

┌ NEXT STEP ───────────────────────────────────────────────────────────────────┐
│ Fluids & Electrolytes · note 5 of 18                                          │
│ Chloride balance                                              [ Continue ]    │
└───────────────────────────────────────────────────────────────────────────────┘

ACROSS THE WHOLE SET
[ Practise weak & due (26) ]     [ Take a practice test ▾ ]
                                   Challenge Quiz · Board Exam (Pro)

SUBJECTS                                     tried        recalled   needs work
▸ Fundamentals of Nursing      18 notes     120 / 140        88          3
▾ Fluids & Electrolytes        18 notes      31 / 96         14          9
    1  Body fluid compartments               recalled recently
    2  Sodium balance                        due again
    3  Potassium balance                     needs work (2)
    4  Calcium balance                       needs work (1)
    5  Chloride balance                      not tried            ← next
    …
▸ Maternal & Child Nursing     52 notes       0 / 210         0          0
▸ …

Guide from the curator                                                   [ open ]
Customise this set · Check for updates
```

Notebook variant: the header is "Anatomy · Built by you · 12 notes", the leading block is the contents with "Add notes" and "Read from the start", and "Check yourself on this notebook" replaces the test menu.

### I3. Progress, desktop width

```
My progress                         [ PNLE Review Set ]  [ All my study ]
────────────────────────────────────────────────────────────────────────────────
PNLE Review Set · exam in 84 days

 TRIED            RECALLED THIS WEEK     NEEDS WORK      DUE AGAIN
 142 of 780       96                     14              26
 concepts         correct in the         latest answer   correct before,
                  last 3 days            was wrong       not seen for 3+ days
                                                               How these work ›

NEEDS WORK (14)                                              [ Practise these ]
 Fluids & Electrolytes
   Chloride role      missed 2 of 2 · last 12 Dec   in: Chloride balance ›
   Calcium role       missed 2 of 3 · last 12 Dec   in: Calcium balance ›
 Critical Care
   Organ dysfunction  missed 1 of 1 · last 10 Dec   in: MODS overview ›
 Show all 14

DUE AGAIN (26)                                                  [ Review now ]

BY SUBJECT
 Fundamentals of Nursing     tried 120/140   recalled 88   needs work 3    ▸
 Fluids & Electrolytes       tried 31/96     recalled 14   needs work 9    ▸
 Maternal & Child            not started                                    ▸

PRACTICE TEST RESULTS
 12 Dec  Challenge Quiz · Fluids & Electrolytes      11 / 20
 09 Dec  Board Exam · whole set                      17 / 30
 02 Dec  Board Exam · whole set                      15 / 30
```

No ring, no single percentage, no "ready". Arriving from the dashboard's "See all" scrolls to Needs work.

### I4. Onboarding entry

Arrived with intent (from a set, an exam hub or a public note):

```
┌──────────────────────────────────────────┐
│ You're set up with                        │
│ PNLE Review Set                           │
│ 6 subjects · 312 notes · ready to practise│
│                                           │
│ When is your exam? (optional)             │
│ [ March 2027            ▾ ]               │
│                                           │
│ [      Start with note 1      ]           │
│ Look around first ›                       │
└──────────────────────────────────────────┘
```

Arrived with nothing:

```
┌──────────────────────────────────────────┐
│ What do you want to do first?             │
│                                           │
│ ( ) Prepare for an exam                   │
│     Ready-made review sets for licensure  │
│     exams, or bring your own material     │
│ ( ) Study a course or subject             │
│     Find notes for your program           │
│ ( ) Use my own notes                      │
│     Paste, upload or type a topic         │
│                                           │
│ You can do the others any time.           │
└──────────────────────────────────────────┘
```

Each choice leads to one more screen at most (pick the exam; pick the program; add the first note) and then into material. Level is asked before the first generation. Profile type is not asked.

## J. Validation Plan

### J1. Live-browser verification (before any work is scheduled)

Nothing in this report was seen on a screen. Each item needs a test account, not production data edits.

| # | What to confirm | Section |
|---|---|---|
| 1 | Top-level page of an adopted multi-subject set: no whole-plan practice, disabled exam with the "Generate a Study Pack…" text, Continue pointing at the first subject | F4 |
| 2 | Progress selector: primary multi-subject plan disappears from the options after choosing another plan (**observed in the owner's screenshots**) and cannot be reselected without a reload (still to confirm). Also confirm on a learner account. (The second plan's shape is now confirmed by data: an empty plan with no Subject Plans) | E0, E1 |
| 3 | "View full progress" from a non-primary multi-subject plan shows 0% and "No readiness yet" | E1 |
| 4 | Weak Areas: a concept at 0% draws a short red bar (**observed**); a concept from an unanswered question appears at 0% after a timed-out Challenge (still to confirm) | E0, E1 |
| 4a | **Closed by data and code:** the owner's LET copy has no Study Packs because an author adopting their own set gets notes without them. **Consequence for every check in this table: use a learner-role test account, not the owner's account**, or adopted sets will look empty | "What the production numbers show" |
| 4b | Back link "← Review Set" appears after any selector change (**observed once**); confirm it also appears, correctly, on arrival from a plan page | E0 |
| 5 | Progress shows a concept answered only incorrectly as "not started" | E1 |
| 6 | Dashboard for an Exam Reviewer with an unfinished Quick Review: no due card, no resume surface | D1 |
| 7 | "Nice work with {topic}" tip on a newly adopted account that has not studied | D1 |
| 8 | Signed-out "Start this…" from an exam hub and from the published list: what is adopted after signup and onboarding, on each exit | D6, D9 |
| 9 | Guardian-consent placeholder sentence visible to a real supporter | D12 |
| 10 | Library after adopting a large set; note page with stacked tips; mobile layouts of dashboard and plan page | D4, D5 |

### J2. Production data (read-only; requests written)

Ten aggregate queries are in `/private/tmp/claude-501/s/698617421590/scratchpad/fable-data-requests.sql`. **Nine were run on 2026-12-13; Q3 timed out.** Results and their effect are in "What the production numbers show" near the top. The table below is the original list of what each query could change, kept for reference. Still worth one more read-only count: learner adopted copies by number of Subject Plans and notes (the 83-notes-per-copy question), and Q3 if it can be made cheaper.

| Query | Could change |
|---|---|
| Q1, Q2 | Priority and shape of goal unification (D8, L1) |
| Q3, Q5, Q10 | Urgency of the multi-subject defect and of the selector defect (F4, E1); whether notebooks or adopted sets are the common case (F2) |
| Q4 | Priority of the goal switcher (scenario F, L2) |
| Q6 | Size of the hidden-struggle problem on Progress (E1) |
| Q7 | Whether the Challenge-only Weak Areas card is empty for most learners (E1) |
| Q8 | Whether Memorisation should join "review due" (L5) |
| Q9 | Whether a standalone Progress page earns investment over an in-plan strip (E5) |

The report's recommendations hold without them; their order may not.

### J3. User testing (hypotheses)

| Hypothesis | Method |
|---|---|
| Learners read "% ready" as likelihood of passing | Five to eight exam reviewers; show the current hero and ask what the number means and what would change it |
| Coverage / recalled / needs work / due again are understood without help | Same sessions, with the I3 wireframe |
| Notebook / Review Set / Study Plan as content-based nouns are clearer than viewer-based ones | Card sort or first-click test with both labelings |
| One next step is preferred to a choice of cards, and the proposed order (resume, due, continue, needs-work) matches expectation | Think-aloud on I1 with returning learners |
| Read / Check / Practise / Test helps mode choice | First-click test on the note page |
| A learner with no intent can answer "What do you want to do first?" | Unmoderated test of I4 with new users, including learners outside the Philippines |
| Learners understand what a supporter sees before inviting one | Comprehension check on the Learning connections introduction |
| The Quiz-tab lock helps or frustrates | Interview plus completion data |

### J4. Analytics

`CLAUDE.md` records that public web analytics are about 97% automated traffic, so page-view counts are not usable. Use authenticated product events:

- **Time to first answered question** from signup, by entry path (set, hub, public note, direct). This is the onboarding metric.
- Onboarding branch choice and exit; share of ready-made choosers who meet "still building".
- Adoption → first session → second-day return, for single-level and multi-subject sets separately.
- Clicks on the dashboard's actions, per profile; how often the spotlight resolves to resume.
- Progress visits; selector changes; "View progress report" clicks followed by any practice within the session.
- Adaptive Practice starts by entry point.

Any new aggregate read must be sized against the database limits first.

### J5. Accessibility review

- Bars that rely on rose / amber / blue alone (Weak Areas, subject rows, readiness ring) [V]; add text states.
- The 6% minimum bar at 0% [V].
- The Progress selector is a native `select` with a visible label [V], which is accessible; any replacement (segmented control, goal switcher, expandable subject rows) needs keyboard and screen-reader checks.
- Gradient card backgrounds on the hero and goal cards [V]: contrast in both themes.
- Emoji used as section markers on public note pages [S]: check how they are announced.
- Help guides and paywalls open in modals [S]: focus handling and return focus.
- Tips: dismissal button is labelled [S]; tips that never auto-dismiss add repeated reading for screen-reader users.

### J6. Technical feasibility

| Question | Why it matters |
|---|---|
| Can the whole-set exam launch from the top-level page without a note anchor? | F4 item 2 |
| What should Long Exam cover on a multi-subject plan? | F4; currently one plan's own notes [A-s] |
| Cost of a concept-level needs-work read for a whole set on the current database | E4; must be one bounded query, not per-note calls |
| Can the six focus types be scoped to the active plan cheaply? | D1 |
| Can profile type be inferred at onboarding and still satisfy every place that reads it? | D9; the audit lists many profile-keyed behaviours [A] |
| Is a goal view (rolled-up read) safe to use for every plan shape on Progress? | E1; it already handles plans without children [V] (`NoteCollectionService.java:470-471`) |
| Which screen is right about editing a note after generation? | D4; audit question I-9 |
| Is concept-name matching reliable enough to link a concept to several notes? | F7 |

## K. Prioritized Opportunities

Scales: benefit, urgency, confidence = High / Medium / Low. Complexity = S (a few files), M (one area, several files), L (several areas). Complexity is an estimate from reading code, not a sized plan. All items marked "defect" still need the browser confirmation in J1.

### Defects (behaviour contradicts the product's own intent or statements)

| # | Opportunity | Benefit | Urgency | Confidence | Complexity |
|---|---|---|---|---|---|
| 1 | Multi-subject plan page: whole-plan practice, due review, working exam button, correct Continue target, truthful disabled text. **Rank 1 [D]:** all 8 official sets and 125 of 130 primary plans are multi-subject | High | High | High (code; reach from data; screen not yet observed) | M |
| 2 | Progress: multi-subject plans selectable; any multi-subject plan uses the rolled-up view; "View full progress" lands on real numbers; no stray back link after a selector change; one empty message, no 0% ring, when there is nothing to measure. **Rank 5 [D]:** urgency lowered, 8 plan views in 30 days | Medium | Medium (was High) | High (symptom observed; cause from code; shape of the second plan confirmed by data) | S–M |
| 3 | Weak Areas: no bar at zero; unanswered questions not counted as wrong; a threshold and minimum evidence; link lands on the concepts. **Rank 4 [D]:** fewer than 5 learners completed a Challenge in 30 days, so the card is empty for most; rebuild on the concept record (item 11) instead of patching | Medium | Medium (was High) | High (zero bar observed; the rest from code) | M |
| 4 | Progress: concepts answered but never correct are shown as tried and needing work, not "not started". **Rank 3 [D]:** 395 of 2,753 records (14%) | High | Medium | High (code; size from data) | S–M |
| 5 | Guardian-consent placeholder wording replaced with approved text | Medium (trust, legal) | High | High (code) | S, plus counsel |
| 5a | **Adopters whose copy is linked to deleted source subjects** (fourth pass; widened in the fifth). **74 of 136 learner copies across LET (42), ALE (28) and CPALE (4)** have at least one Subject Plan whose source was deleted [D]. Their plan page offers the current subjects as new Subject Plans beside the old ones; applying it leaves each subject split in two [V]. **Ranks beside item 1**: same page, same main path, over half of all copies. The screen is settled from code; the remedy waits on decision L12 | High | High | High for the mechanism (data and code agree); no screen observed; unknown whether held notes are still in the source | L (a migration of existing copies, not a page fix) |
| 5b | **New (fifth pass). Nothing stops a published Subject Plan of an official set being deleted** while learners hold copies linked to it: no check in the service, no foreign key, and a confirmation that does not mention adopters [V]. A guard (refuse, or require an explicit acknowledgement naming the number of adopters) and truthful dialog text. Until it exists, an operating caution (see "Two further production counts", subsection 3) | High (prevents 5a growing) | High | High (code) | S–M |
| 6 | Dashboard hero button performs the named step; Exam Reviewer can resume; due card not lost when a session is open. **Rank 2 [D]:** Exam Reviewers are 215 of about 305 accounts | High | High (was Medium) | High (code) | M |
| 7 | Signup keeps the visitor's chosen set on every path; promise text matches behaviour | High | Medium | Medium ([S], needs browser) | M |
| 8 | Copy that states something untrue: Help "search", shared-quiz "save your score", "Nice work" before study, "covers this whole plan" on the page where it does not, "You are ready" | Medium | Medium | High | S |
| 9 | Upload panel offers image formats while OCR is off in production | Medium | Medium | Medium (production state from the owner's brief) | S |

### Usability improvements (strong reasoning, need a design pass and a light test)

| # | Opportunity | Benefit | Urgency | Confidence | Complexity |
|---|---|---|---|---|---|
| 10 | Progress wording: coverage, recalled, needs work, due again, test results; "ready" retired as a percentage | High | Medium | Medium | M |
| 11 | Needs-work list with evidence, source notes and "Practise these"; result screen reports what improved; "Back to plan" | High | Medium | Medium–High | M–L |
| 12 | Today: one next step for the active goal; fewer cards; usage and upgrade out of the learning flow | High | Medium | Medium | L |
| 13 | One goal in the interface (plan and date shown together); Exam Focus out of Profile. **Reduced [D]:** no switcher; exam goals removed from the learner-facing interface instead of merged (17 accounts use them) | High | Medium | Medium | M (was L) |
| 14 | Previous / next and plan position on the note page | Medium–High | Medium | High | S–M |
| 15 | Remove the motivational and feature-promotion tips; move the useful ones into the flow | Medium | Low | High | S |
| 16 | Progress in the mobile tab bar. Progress is hardly visited [D]; the count cannot say whether that is cause or effect of its absence from the tab bar | Medium–Low | Low | Low [H] | S |
| 17 | Profile / Learning setup / Settings separation; naming consistency | Medium–Low | Low | Medium | M |
| 18 | Learning connections introduction; one name for the feature | Low–Medium | Low | Medium | S |
| 19 | Public note: one save verb; official-set callout near the top, linking to the set | Medium | Low | Medium | S |
| 20 | Library split: written by me / from my plans / not in a plan | Medium | Low | Medium | S–M |

### Product bets (larger, need a decision and evidence)

| # | Opportunity | Benefit | Urgency | Confidence | Complexity |
|---|---|---|---|---|---|
| 21 | Plans presented by kind (Notebook / Review Set / Study Plan) with content-based nouns | High | Medium | Medium [H] | L |
| 22 | Shortened, intent-first onboarding with profile type inferred | High | Medium | Medium [H] | L |
| 23 | Behaviour keyed to the plan's kind instead of profile type (enables scenario F fully), with a goal switcher. Fewer than 10 accounts have more than one plan [D] | Low now (was Medium–High) | Low | Low–Medium | L |
| 24 | Shareable personal notebooks | Medium | Low | Low [H] | L, plus moderation and privacy work |
| 25 | Activities grouped or renamed by purpose | Medium | Low | Low [H] | M |
| 26 | Memorisation's schedule joined to "review due" — **dropped**: no card was reviewed in the last 30 days [D] | Low | — | — | — |
| 27 | An exam-specific readiness statement built on a blueprint and outcome data | High if valid | Low | Low | L, plus content work |

**If only three things are done (revised by the numbers [D]):** items 1, 6 and 4. Item 1 is the page nearly every learner with a plan lands on. Item 6 is the daily screen of the largest audience. Item 4 is the cheapest correction to what Progress says about a learner's own answers, and it affects 14% of the concept record. The first pass named items 1, 2 and 3; items 2 and 3 are still defects and still worth fixing, but the selector is met by very few people and the Weak Areas card is empty for most.

## L. Product Owner Decisions

Only decisions that change direction. Each has a recommendation.

**L1. Is the learner's goal the organising idea, and is it one thing?**
Should exam date, exam goal, primary plan and plan target date be presented to the learner as a single goal (a name, an optional date, a plan)? *Recommendation: yes, in the interface first, with no entity merge.* The alternative is to keep them separate and document the difference, which leaves the two-dates and two-numbers conflicts in place (D8).
*Sharpened by the numbers [D]:* the goal is a plan and a date. 133 Exam Reviewers have an exam date and 108 a primary plan; only 17 accounts have an exam goal. So the added question for the owner is whether **exam goals leave the learner-facing interface** (the prompt, the Profile list and the Progress "All subjects" summary built on them) instead of being folded into the goal. Recommended: yes. Half of Exam Reviewers and most Students have no primary plan, so the no-plan state needs designing too.

**L2. One active goal with others saved, or several active at once?**
*Recommendation, revised by the numbers: one active goal, and no switcher yet.* 138 accounts have exactly one plan and fewer than 10 have more [D]. Keep "Set as primary" on the plan page for the few who need it, add an "All plans" link, and revisit a switcher if multi-plan use grows. **This decision is largely answered by the data; it needs the owner's confirmation, not a choice.**

**L3. Should a plan's name follow its content instead of the viewer's profile?**
Options: (a) content-based nouns, for example Notebook (self-built), Review Set (exam set), Study Plan (course); (b) one noun for everything; (c) keep viewer-based names. *Recommendation: (a), tested first.* This changes navigation labels and a lot of copy, and the Lesson Plan naming for teachers would need its own decision.

**L4. Retire "% ready"?**
Should NoteLib stop showing recent recall as a readiness percentage, and reserve "ready" for the learner's own test scores until an exam-specific model exists? *Recommendation: yes.* The cost is losing a single motivating number on the hero. The risk of keeping it is a learner trusting "82% ready" before a licensure exam on the strength of three days of multiple-choice answers.

**L5. Is the three-day window the intended review rule, and should Memorisation's schedule join it?**
The fixed three-day rule drives "due" and "mastered" everywhere except Memorisation, which has a real expanding schedule that nothing else sees [A]. Options: keep both as they are; show Memorisation's due cards in the shared "review due"; move the concept record to an expanding interval (a larger change to what every number means). *Recommendation, revised by the numbers: keep the window and name it plainly; do not join Memorisation.* It has 14 cards from 6 learners and none reviewed in the last 30 days [D]. Whether Memorisation is unused because it is not wanted or because it sits inside a tab cannot be told from a count; that is a question for testing, not a reason to build on it. The expanding-interval option stays a separate, later decision.

**L6. May learners share a personal plan?**
Today only administrators can publish a plan [S]. Allowing a share link for a notebook serves scenario E and creates moderation, privacy and quality obligations. *Recommendation: not now; revisit after stage 3 with evidence that learners ask for it.*

**L7. Guardian-consent wording.**
The live checkbox text is a labelled placeholder awaiting counsel [V]. This needs the owner's action (approved wording, or hiding the path until it exists) independent of everything else here.

**L8. Does onboarding stop asking for profile type?**
Inferring it from the learner's first choice shortens entry and makes scenario F natural, and it touches a field that drives dashboard shape, mode visibility and naming [A]. *Recommendation: agree the direction, then have engineering assess where profile type is read before committing.*

**L9. Which note-editing rule is correct after generation?**
The audit's question I-9 stands: one screen says content is locked, another says it can be edited and regenerated [A]. The note page cannot be redesigned sensibly until this is answered.

**L10. Free-plan limits and the "exam next week" case.**
Scenario B on the Free plan meets ten generations a month, two multi-note Challenges and three Adaptive sessions [A-s]. This report proposes no entitlement change. The owner may want to decide whether that first-week experience is the intended one, with the pricing checkpoints already scheduled in mind.

**L11 (new, from the numbers). Does the next investment after the defect fixes go to getting learners into a first and second session, ahead of the Progress model?**
About 124 accounts have a primary plan; about 8 learners completed a Quick Review in the last 30 days and fewer than 5 a Challenge; Progress had 8 plan views [D]. *Recommendation: yes*, in the order given in "Staging revised by the production numbers". The counts cannot say why practice is low, so the recommendation comes with one inexpensive check first: of accounts that adopted a set, how many completed one session and how many a second. If the owner already knows the cause is outside the product, the first-pass order (progress first) is as defensible as this one.

*Fourth-pass update: the check was run and supports "yes".* Of 135 adopters, 63 completed any session, 40 completed two, and 13 studied on more than one day [D]. The loss is in both places, and the larger share is between the first day and a second. So the recommendation stands with one change of emphasis: the work that brings a learner back the next day (one next step on the dashboard, review-due where they land, reminders that are confirmed to be sent) ranks beside the work that starts the first session. The count still cannot say why learners stop, so a handful of conversations with adopters who stopped after one session would be worth more than further counts.

**L12 (new, from the fourth pass). What should happen to learners holding an early version of an official set?**
39 of 49 learner copies of LET hold 43 notes of a set that now has 321, and no path in the code gives them a clean current copy (see "Two further production counts"). Options: (a) leave them, and fix only the message; (b) offer a one-step "switch to the current set" that adopts the current version and keeps their study history on notes they already hold; (c) make the existing update merge new notes into the learner's existing Subject Plans where the subjects correspond. *Recommendation: establish first whether the old source still exists (the query that hung); then (b), which is the only option that leaves the learner with the set as the curator intends it.* This is a product decision because it changes what an adopted copy is: today it is a snapshot the learner owns, with additions offered. It may also apply to the other seven official sets; only LET was counted.

*Widened in the fifth pass.* The question now covers **74 of 136 learner copies: LET 42, ALE 28, CPALE 4**. PNLE and CELE are unaffected and the three degree-year sets have no learner copies [D]. The LET source exists and is public, so option (a) "fix only the message" would leave these learners being offered a duplicate set of subjects. The recommendation is unchanged in kind and firmer: **(b) a one-step move to the current structure that keeps study history on notes the learner already holds**, designed once for all three sets. Two sub-questions come with it: whether the move is offered or applied automatically, and what happens to notes a learner added to an old subject themselves. One fact is still needed first: whether the notes early adopters hold are still among the current source notes.

**L13 (new, fifth pass). Should deleting a published Subject Plan of an official set be blocked, and is there an immediate curation rule until it is?**
The server allows it with only an ownership check, and each deletion silently strands adopters' copies of that subject [V]. *Recommendation: yes to both.* State the rule now (edit in place; never delete and re-create a published subject), and add a guard as a small defect fix (item 5b). The owner also knows something this review does not: why the ALE, LET and CPALE subjects were deleted. If it was a deliberate reshape through the curriculum pipeline, that pipeline needs the same rule.

**Decisions the numbers did not move:** L3, L4, L6, L7, L8, L9, L10.

---

## Appendix: what this review did and did not do

- **Read directly:** the phase-1 audit in full; `progress-report-client.tsx` (all); `plan-picker.tsx` (all); `dashboard-focus-areas-card.tsx` (all); `dashboard-primary-collection-hero.tsx`; `app/dashboard/page.tsx:700-1030`; `goal-prompt-banner.tsx:130-195`; parts of `collection-detail-page-client.tsx` (action gates, readiness footer); `NoteCollectionService.java:215-520`; `DashboardService.java:255-300, 765-960, 1230-1280`; `ChallengeQuizService.java:3105-3184`; `ProgressReportService.java:50-130, 340-440, 520-625`; `UserExamGoalService.java`; `UserExamGoalResolver.java`; `CollectionExamGoalResolver.java`; `QuickReviewAdaptivePracticeService.java:325-350`; the migrations that define the tables named in the data requests; the consent placeholder and Help header lines.
- **Read by two research subagents and marked [S]:** the guidance-tip inventory, Learning connections, Help Center, dashboard copy and action count, Profile, Settings, public profile, public note page, onboarding steps and intent handling. Two of their claims were re-read here and are marked [V] (consent placeholder, Help search copy).
- **Second pass (same day):** read the owner's three screenshots and `readiness-summary.tsx` (all), `NoteCollectionService.java:3179-3224, 3693-3723`. Added section E0 and the [O] label; marked the selector disappearance, the zero-width bar and the duplicated empty state as observed; added the stray back link, the empty primary-plan view and the "no ring when nothing to measure" rule; recorded one open gap (the shape of the BS Computer Engineering plan) and one unexplained state (why LET counts zero concepts). No image contradicted an earlier statement. The production queries were not run.
- **Third pass (same day):** read `fable-data-results.md` (nine of ten queries answered, plus two checks on the screenshot account) and `NoteService.java:340-470`, `NoteCollectionService.java:2161` to verify the self-copy explanation. Added the [D] label and the section "What the production numbers show"; replaced every "pending production data" statement; closed both screenshot gaps; reordered the staging and the top priorities; revised L1, L2 and L5; added L11.
- **Fourth pass (same day):** received two further learner-only counts (adopter funnel; LET copies by adoption month). Read `NoteCollectionService.java:1404-1453, 2345-2684, 2915-2950, 3985-3990`, `ReviewSetUpdateNotificationService.java` (all), `NoteCollectionRepository.java:87-101`, and `collection-detail-page-client.tsx:724-746, 1041-1153, 3244-3262` to establish what an early adopter is shown. Added the section "Two further production counts", item 5a, decision L12, and the L11 update; revised the "Updates" row in F6. The 83-notes question from the third pass is answered (early copies of a smaller set, not failed adoptions).
- **Fifth pass (2026-12-14):** received the source-state, old-link and all-sets results. Re-traced the update comparison for the stale-link case and read `NoteCollectionService.java:1452-1581, 2686-2771`, `NoteCollectionController.java:336-352`, `collection-detail-page-client.tsx:2645-2677, 3525-3545` and the foreign-key definitions for `source_plan_id` and `parent_collection_id`. Settled which screen affected learners get; widened item 5a and decision L12 to LET, ALE and CPALE; added item 5b, decision L13 and the curation caution. Of the fourth-pass unknowns listed next, the first three are now answered (source exists and is public; links are stale, not empty; ALE and CPALE are affected, PNLE and CELE are not).
- **Still unverified after five passes:** why the source subjects were deleted, and by what route; whether the notes early adopters hold are still among the current source notes; whether any learner has seen or applied the update; whether the delete control is shown in the interface on a published subject; the update card and every other screen besides the three screenshots; whether reminder emails are sent; why learners stop after one session; the adopted versus self-built split (Q3).
- **Still unverified after four passes, added by the fourth (partly answered, see above):** whether the set the 39 early copies were adopted from still exists, is public and is top-level, which decides which of three screens those learners see; whether their old Subject Plans carry stale or empty source links, which decides whether an update would place a held note in two plans; whether the other seven official sets have the same early-version population; whether reminder emails are sent in production; why learners who complete one session do not return. None of the update screens was observed.
- **Still unverified after three passes:** every screen other than the three screenshots, including the multi-subject plan page that is now the top item; how the Weak Areas percentage behaves with unanswered questions on a real session; that the screenshot account is the author of the LET source notes; why learner LET copies average about 83 notes against 321 in the source; the adopted versus self-built split (Q3); why 30 Quick Review sessions were forfeited against 18 completed (what sets that status was not read); the cause of low practice; anything about learner comprehension.
- **Not done:** no browser, no screenshots beyond those three, no build or test run, no database or production access by this session (the queries were run for it), no analytics, no `.env` or secret read, no git state change. No file was written other than this report and the data-request file.
- **Not checked:** that production serves the audited commit; production OCR and pricing settings; the content quality of generated material; teacher-side experience beyond what touches learners.
