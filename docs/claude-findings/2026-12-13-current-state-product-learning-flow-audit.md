# NoteLib — Current-State Product & Learning Flow Audit (Phase 1: Current-State Discovery)

**Date:** 2026-12-13 · **Type:** read-only product discovery audit (no redesign, no recommendations)
**Status:** COMPLETE (Phase 1 only). No design, roadmap or recommendation content by intent.
**Audited ref:** `releases/v0.182.0` @ `ef399dd0`; learner-facing code identical to `origin/main` @ `a928029b` (`v0.181.0`).
**No browser was available: all UI behaviour below is reconstructed from the implementation, not observed.**

## Audit scope and method

**Audited ref.** Working tree on `releases/v0.182.0` at commit `ef399dd0b6244494f09a703a7b007b845549058b`.

**Comparison with `origin/main`.** `git diff --stat origin/main HEAD -- frontend backend/src/main` against the local `origin/main` ref (`a928029b8385160804745382a44c45e32a84bc3d`, "Merge pull request #1580 … releases/v0.181.0", 2026-11-12) shows exactly one changed file: `frontend/package.json`, version string `0.181.0` → `0.182.0`. `git status` shows no uncommitted changes under `frontend/` or `backend/`. **Every learner-facing file audited here is byte-identical to `origin/main` `a928029b`**, so this audit describes what `origin/main` contains. The `v0.182.0` commits on this branch change only the benchmark test tree and docs, not the learner experience.

**What was not checked.**
- No `git fetch` was allowed, so the local `origin/main` ref may be behind GitHub.
- That production serves `a928029b` comes from `CLAUDE.md` (deploy state re-read 2026-11-13). This audit did not check it: no network access, no Vercel/Render reads.
- **No browser was available.** Every statement about UI behaviour (what a screen shows, where a button leads, what copy appears) is **reconstructed from the implementation** (route files, components, API client, backend services and tests), not observed on a rendered screen.
- No database, production data, analytics, learner records, `.env` files or secrets were read. No builds or tests were run.

**Evidence labels used throughout.**
- **IMPLEMENTED** means code exists. **ACCESSIBLE** means a learner can reach it from the current UI through an inbound link, a nav item or a redirect. **GUIDED** means the product tells the learner when, why or how to use it.
- **VERIFIED** means read directly in code, tests or current docs. **INFERRED** means reasonably suggested by the evidence but not directly observed. **UNKNOWN** means it cannot be established from the repository.
- A route existing (`page.tsx`) proves IMPLEMENTED only. ACCESSIBLE requires an inbound link.

**Method.** The audit read route files, components, `lib/` modules, backend controllers, services and entities, and feature docs, and used tests where they pin behaviour. Read-only research subagents located evidence in parallel. Findings they returned were spot-checked against the cited lines before being recorded here. Where a finding rests only on a subagent's reading, it is marked so.

## A. Executive Product Snapshot

**What NoteLib is today (from the code at `a928029b`).** A per-note study tool with a curated-collection layer on top.
- **The note level.** Every note can carry one AI-generated **Study Pack** (Summary, Key Concepts, a static Quiz, Full Notes). Up to six practice and assessment modes run from that pack: Quick Review, Challenge Quiz, Adaptive Practice, Long Exam, Board Exam and Interview Practice. Flashcards and spaced-repetition Memorization are separate.
- **The collection level.** Notes are grouped into **collections**. The UI calls them **Study Plans** (students), **Review Sets** (exam reviewers), **Lesson Plans** (teachers) or **Collections** (others). They can nest one level (Goal → Subject Plans), and curators publish **official** ones that learners **adopt as private, editable copies with ready Study Packs**.
- **Progress.** One concept-level signal, **ConceptHealth**, produces readiness percentages per note, plan, goal and subject.

**Core entities.** User (profile type, program, level, plan, optional exam date, primary plan) · Note · Study Pack (1:1 with a note) · Collection plus Collection Item (Section = item label) · Quiz Session (four stored modes) · ConceptHealth · Memorization Card · Generated Quiz / Combined Quiz / Quiz Share Link (teacher-oriented sharing). See B2.

**Terminology finding.** "Study Journey", "Study Plan" and "Review Set" are **not three entities**. Study Plan and Review Set are profile-dependent names for the same collection entity. "Study Journey" does not appear in the shipped UI or backend. It is an internal curation term for degree-Year collections, which learners see as a two-level Study Plan (B1).

**Primary entry points for a learner.**
1. **Onboarding step 4**, "Study with ready-made materials" vs "Build from my own notes". It adopts an official set only when one exists for the learner's program and the learner clicks "Start this…".
2. **Dashboard**, which differs by profile.
3. **Explore** ("Official {Review Sets/Study Plans}" and "Notes" tabs) and the public **exam hubs** (PH licensure exams).
4. **Library / New Note / Import** (manual, AI topic draft, PDF/DOCX/TXT).
5. **Public Library** note pages and shared quiz links for visitors.

**Most consequential current-state facts (verified in code unless marked).**
1. **Two parallel journeys.** The marketing landing page is notes-first ("Build your notes library and turn notes into quizzes."). Onboarding immediately offers a ready-made path that bypasses note creation.
2. **All study material is per note.** Multi-note learning exists only through collection-scoped *practice and assessment* launches and computed roll-ups. There is no multi-note summary, flashcard deck or concept linking (F).
3. **"What next" guidance exists at several layers but is partial and profile-dependent.**
   - Post-session next-step cards are consistent (E3).
   - The dashboard computes six "Today's Focus" types but renders only one (`DUE_CONCEPTS_REVIEW`).
   - The resume spotlight is not shown to BOARD_EXAM or TEACHER profiles.
   - Plan pages point to the most recently practiced note, not the next unstudied one (E1).
4. **On a multi-subject Review Set or degree Year (Goal) page, the plan-wide practice, due-review and terminal-exam actions are absent or disabled** because the Goal holds no notes of its own. They work from each Subject Plan page (F2). This is from a code reading and was not observed in a UI.
5. **Readiness is a 3-day recency measure** (mastered = correct within 3 days). It is the only "am I ready" signal, there is no exam-blueprint model, and readiness decays without practice. True spaced repetition exists only in Memorization, which is not surfaced outside the note page and does not feed readiness (E5, E6).
6. **OCR.** The brief states it is disabled, but in code the kill switch defaults to **on** (`OCR_ENABLED`, `application.yaml:205`). Production's value is an environment variable this audit could not read. The upload UI still advertises image formats and shows an "unavailable" notice only after a failed upload (D2).

**The overarching research question.**

> **Can learners come to NoteLib with a learning goal, discover or provide the appropriate materials, learn and practice effectively, track their progress, and understand what to do next using the existing experience?**

Each part of the question is partly supported, with the following conditions:
- **A learning goal** is captured as profile, program, level and an optional exam date (BOARD_EXAM only in onboarding).
- **Ready-made materials** exist only where an official set or public note exists for the learner's program.
- **Learning material** is per note, plus a curator-authored Companion guide on official sets.
- **Practice** has rich per-note modes and collection-scoped multi-note assessment, gated by plan and profile.
- **Progress** is a recency-based readiness percentage at note, plan, goal and subject level.
- **Next-step guidance** exists after each session and on plan pages. It does not form a single sequenced path through a topic or plan.

Evaluating whether this is *effective* is out of scope for Phase 1.

## B. Current Product Architecture

### B1. Terminology: one entity, five names (VERIFIED)

The four terms in the brief are not four entities. In code there is **one collection entity**, `NoteCollectionEntity` (table `note_collections`, `backend/src/main/java/com/studysnap/backend/entity/NoteCollectionEntity.java:31-98`). The UI gives it a different name depending on the viewer's profile type (`frontend/lib/collection-labels.ts:30-117`):

| Viewer profile | Collection name (singular / nav label) | Parent level | Child level | Grouping inside a plan |
|---|---|---|---|---|
| STUDENT | "Study Plan" / "Study Plans" | "Goal" | "Subject Plan" | "Section" |
| BOARD_EXAM | "Review Set" / "Review Sets". When the root plan resolves to an exam goal it becomes "PNLE Review Set" (or ALE, LET, CPALE, CELE) | "Goal", or "{exam} Review Set" | "Subject Plan" | "Section" |
| TEACHER | "Lesson Plan" / "Lesson Plans" | "Course" | "Unit" | "Part" |
| PROFESSIONAL, and PARENT/null through the fallback | "Collection" / "Collections" | "Goal" | "Collection" | "Section" |

- The name follows the **viewer**, not the content. A STUDENT and a BOARD_EXAM learner opening the same plan see different nouns, except that the exam-slug override (`collection-labels.ts:106-117`, resolved server-side in `backend/.../service/CollectionExamGoalResolver.java:21-48`) applies to any viewer.
- **"Study Journey" is not a product term in the shipped code.** A case-insensitive search for `journey` across `frontend/` and `backend/src/main` returns only one copy string, "continue your review journey" (`frontend/app/dashboard/dashboard-primary-collection-hero.tsx:50`), and no type, route or label. "Study Journey" exists only in internal docs and curation tooling (`docs/playbooks/study-journey-playbook.md`, which defines Study Journeys as "curriculum-based degree Years, such as BSCS, BSIT and BSIS Year 1"; `docs/architecture/ADR-003-…`). **Learners meet a Study Journey as a two-level Study Plan:** a Goal (a Year) whose children are Subject Plans grouped by academic term (`frontend/lib/collection-terms.ts:36-85`). VERIFIED absence in code; the mapping from the docs term to the UI is INFERRED from ADR-003 and `collection-terms.ts`.
- "Official" is not a column either. An official set is a collection that is `PUBLIC`, top-level and not itself an adopted copy (`sourcePlanId` null). Only ADMIN can change visibility (`backend/.../controller/NoteCollectionController.java:260-261`; `NoteCollectionService.java:2094-2099`). Source: subagent reading, spot-checked in part.

### B2. Backend relationships (VERIFIED in code)

```
User ──(profileType, learnerLevel, courseProgram, examDate?, plan FREE/PLUS/PRO, primaryCollectionId)
 │
 ├── Note (NoteEntity) ── owned by one user; PRIVATE or PUBLIC; Subject, Domain Context, Learner Level,
 │     │                   Applicable Programs (note_course_program); copiedFromNoteId / sourceNoteId on copies
 │     └── Study Pack (StudyPackEntity, 1 per note) ── summary, keyConcepts[], quiz[] ; status DONE/…
 │            ├── Quiz sessions (QuickReviewSessionEntity; mode QUICK_REVIEW | CHALLENGE | ADAPTIVE | LONG_EXAM;
 │            │                  Board Exam = CHALLENGE + board_exam flag; Interview = ADAPTIVE tagged INTERVIEW)
 │            ├── Memorization cards (MemorizationCardEntity; per-card spaced-repetition schedule)
 │            └── ConceptHealth (per user × study pack × concept: lastCorrectAt, incorrect streak …)
 │
 └── Collection (NoteCollectionEntity) ── PRIVATE | PUBLIC; optional parentCollectionId (depth ≤ 2);
       │   termLabel/termOrder on children; targetCompletionDate; companion JSON; sourcePlanId on adopted copies
       └── Collection items (NoteCollectionItemEntity: noteId, position, free-text `label` = Section)
```

- **Hierarchy depth is capped at 2.** Only a top-level collection may be a parent ("A collection can only be nested under a top-level goal.", `NoteCollectionService.java:137`). A parent (Goal) cannot hold notes itself ("A goal collection cannot contain direct notes.", `:139`). Shapes are therefore either **Plan → notes** or **Goal → Subject Plans → notes**. A "Section" is only the item's free-text label (`NoteCollectionItemEntity.java:30-31`), grouped client-side; un-labelled items fall into "Not in a section" (`collection-labels.ts:152`).
- **Primary plan.** `users.primaryCollectionId` must point at a top-level collection ("Only a top-level Goal can be primary.", `NoteCollectionService.java:145`). It is set automatically on a learner's first adoption when none is set (`NoteCollectionService.java:1994-2005`). Source: subagent; constant verified.
- **Adoption is a deep copy, not a reference.** Adopting an official set copies every published, public source note into a new **private note owned by the learner**, together with a copy of its Study Pack in status `DONE`, also owned by the learner (`backend/.../service/NoteService.java:381-467`; `copySourceStudyPack` sets `ownerUserId` to the copier at `:446` and status `DONE` at `:463`). An existing copy of the same source note is reused (`:363-378`). The adopted collection records `sourcePlanId`. Later source updates apply **additions only** and report other changes without applying them (`NoteCollectionService.java:1412-1416, 2623-2662`; subagent reading).
- **Study Pack is one-per-note.** Every learning activity hangs off a single note's Study Pack, except the collection-scoped launches listed in section F.
- **ConceptHealth is the shared progress signal.** It is written by Quick Review, Challenge/Board Exam, Adaptive Practice, Long Exam and Interview Practice. Flashcards and Memorization do not write it. It drives due/weak chips, readiness percentages, Adaptive Practice targeting and the dashboard "Today's Focus" (subagent reading of `ConceptHealthService.java`, `ProgressReportService.java:603-619`, and the per-mode services).
- **Session modes.** The enum has exactly four values, `QUICK_REVIEW`, `CHALLENGE`, `ADAPTIVE`, `LONG_EXAM` (`backend/.../entity/QuickReviewSessionMode.java:3-8`, read directly). Board Exam is stored as `CHALLENGE` with a flag; Interview Practice as `ADAPTIVE` tagged `INTERVIEW`.

### B3. Learner-facing navigation (reconstructed from implementation, not observed)

- **Desktop sidebar / mobile drawer** (`frontend/components/app-shell.tsx:192-198, 479-498`): Dashboard · {collection label} (`/collections`) · Library (`/library`) · Explore (`/explore`) · Progress (`/progress`). Secondary items: Profile, Learning connections, Settings, Help.
- **Mobile bottom tab bar:** Dashboard · Library · {collection label} · Explore. **Progress is not in the tab bar** (`frontend/components/mobile-bottom-tab-bar.tsx:36-41`).
- The nav items are identical for every profile. Only the collection label changes.
- **There is no `middleware.ts`.** Route guarding is client-side (`frontend/lib/route-guards.ts:29-61`; `app-shell.tsx:381-411`).
- **A logged-in user visiting `/` sees the marketing page,** because `/` is classed as a marketing route (`app-shell.tsx:53-62`) and `app/page.tsx` has no redirect.

**Where learners reach each entity:**

| Entity | Learner-facing surfaces |
|---|---|
| Notes | `/library` (own notes), `/notes/new`, `/notes/import`, `/notes/[id]`. The Study Pack is rendered **inside** the note page: `/study-packs/[id]` and `/notes/[id]` render the same component (`frontend/app/study-packs/[id]/page.tsx:11`, `frontend/app/notes/[id]/page.tsx:11`) |
| Collections | `/collections` (list), `/collections/[id]` (detail: leaf view, or Goal view when it has children), `/collections/[id]/builder` (edit) |
| Official sets | `/explore` ("Official {plural}" tab, which embeds `/collections/published`), `/exam/[slug]`, the onboarding "ready-made" branch, and the dashboard plan section |
| Activities | Launched from the note page, the mode-selection screen (`/study-packs/[id]/challenge-quiz`), collection detail CTAs, dashboard cards, and post-session "next step" cards |
| Progress | `/progress`, dashboard cards, collection readiness, note readiness |

**The two halves of the product meet only at the collection detail page.** Per-note activity launches from the note page. Plan-level progress, the plan's next-step pointer, plan-scoped practice and the terminal exam live on the collection detail page (sections C and F).

## C. Current Learner Journey Maps

All flows below are **reconstructed from the implementation**; none was observed in a browser.

### C1. First visit → account → onboarding → first app screen

1. **Landing `/`.**
   - Headline "Build your notes library and turn notes into quizzes."; subhead "Write, paste, or generate notes — then turn them into summaries, key concepts, quizzes, and exam-ready practice." (`frontend/app/page.tsx:183-186`).
   - Primary CTA "Start for Free" → `/signup`.
   - Secondary links: How it works, demo, Public Library, pricing, Explore, Exam Hubs, Learn (marketing navbar `frontend/components/navbar.tsx:11-23`).
   - **Positioning on the landing is notes-first.** Review Sets and Study Plans are not the hero message. The exam hubs and Explore are linked from the navbar and the profile section.
2. **Signup** at `/auth?mode=signup` asks for first name, optional display name, email and password, or "Continue with Google" (`frontend/app/auth/page.tsx:194-199, 380-455`).
   - Email signup → `/verify-email` ("Verify your email"). Google signup is pre-verified → `/onboarding` (`frontend/lib/auth.ts:207-215`, read directly).
   - **A `?redirect=` target from a public page is dropped for a user who is not yet verified or onboarded**, because the gated home is returned before the redirect is read (`frontend/lib/auth.ts:231-234`). Intent survives only through cookies: copy-intent and discovery-intent (30 min each), exam-intent, and invite-intent.
3. **Onboarding `/onboarding`** ("Step N of 8"; draft resumes locally; `frontend/app/onboarding/page.tsx`, `frontend/lib/onboarding-v2.ts`). Steps 1–4 have no Skip.
   1. Profile type: Student, Exam Reviewer, Teacher, Professional.
   2. Course / Program: required combobox from the catalog.
   3. Learner level, plus "When is your exam? (optional)" for Exam Reviewers.
   4. "What would you like to do first?": **"Study with ready-made materials"** or **"Build from my own notes"**.
   5. Ready-made branch. A matching official set qualifies only if it has items and at least one practice-ready note (`:1181-1188`).
      - **If one exists:** "Your official Review Set is ready to practice now — no note setup needed." plus "Start this {Review Set/Study Plan}". This adopts the set (deep copy), completes onboarding and lands on `/collections/{adoptedId}`, which becomes the learner's Primary plan (`:1251-1272`; `NoteCollectionService.java:1994-2005`). **Nothing is auto-adopted without that click.**
      - **If none exists:** "We're still building an Official {label} for {program}." with "Build from my own notes", "Explore related public notes" (→ Public Library filtered by program), "Request this Official {label}" (records interest), or "Go to Dashboard".
   6. Own-notes branch: "Create a note" (topic → AI draft) or "Write or paste my own note".
   7. "Generate Study Pack →", then "Building your Study Pack...".
   8. Completion: "Your {topic} Study Pack is ready. Come back tomorrow to keep building on it." with "Open your Study Pack" / "Go to Dashboard" (`:2189-2197`).
4. **Shortcut that skips onboarding.** A visitor who clicked "Quiz yourself on this note" or "Add to Library" on a public note and then signed up is routed straight to `/notes/{copiedId}?copied=1&startQuickReview=1`, with onboarding deferred. A dashboard prompt "Finish setting up your study profile" follows (`frontend/app/auth/page.tsx:273-290`; `frontend/app/verify-email/page.tsx:56-74`; `frontend/lib/auth.ts:185, 191-194`, read directly).
5. **First app screen.**
   - After adoption: the plan page.
   - After own-notes: the Study Pack/note page or the dashboard.
   - The dashboard for a brand-new user shows the following, by profile (G4):
     - goal prompt ("Add {exam} as your active exam goal?" / "Set as my goal")
     - welcome card ("Welcome to NoteLib! Start by creating a note…")
     - first-study modal when the learner owns zero Study Packs ("Welcome to NoteLib" / "Create My First Note")
     - empty state for STUDENT/PROFESSIONAL ("Import files", "Create a note", "Or start from a ready-made {study plan} instead")

### C2. Returning learner

1. Login → `/dashboard`, or the original page if the session expired for the same user (`frontend/lib/auth.ts:246-258`).
2. Dashboard surfaces, in render order (`frontend/app/dashboard/page.tsx:776-1028`):
   - the primary-plan hero: "Current step" text plus a "Continue Studying" button → the plan page, not the step
   - Today's Focus, if concepts are due: "Review due concepts"
   - then by profile:
     - STUDENT/PROFESSIONAL: the "Continue Studying" spotlight (resume, then retry the lowest Quick Review, then a first Challenge, then the latest pack), Weak Concepts (from Challenge results), Recent Notes, plans
     - BOARD_EXAM: exam countdown and pacing, "Start Board Exam", Weak Areas, Adaptive Practice, weekly activity
3. From a plan page: Today's Focus points to **the most recently practiced note** ("Continue from this note. Next step: …"). Per-note rows show status and, on Plus/Pro, concepts due.
4. From a note page: Recent Sessions lists **completed** sessions with links to a focused review. An unfinished Challenge offers "Resume where you left off, or start fresh…"; Quick Review silently resumes; Long Exam has "Resume".
5. Outside the app: retention emails (due-concepts digest, weak concepts, inactivity, weekly summary) bring the learner back to a specific note activity or the dashboard.

### C3. Exam preparation (general, "I have an exam next week") — Scenario A

| | |
|---|---|
| **Entry point** | No "I have an exam on date X" entry exists for a STUDENT. The learner either (a) creates or imports notes for the exam topic, or (b) adopts an official set from Explore or onboarding if one matches their program. Exam date is asked only of BOARD_EXAM profiles in onboarding; any profile can set it on the profile page (`frontend/app/profile/page.tsx:627-650`) |
| **Sequence** | (a) `/notes/new` or `/notes/import` → note page → "Generate Study Pack" → Summary / Key Concepts / Full Notes → "Start Quick Review" (must score N/N to unlock the static Quiz tab) → "Challenge Quiz" (timed, 5→20 questions) → result "What to do next" (e.g. "Practice Weak Concepts" → Adaptive Practice → "Take a Challenge"). Optional: Flashcards, Memorization. (b) Several notes: Library → select → "Add to {Study Plan}", or the "Add these N drafts…" offer after bulk import → plan page → per-note study, "Practice Weak Areas Across This Plan", terminal CTA ("Start Challenge Quiz" Free/Plus; "Take the Long Exam" Pro STUDENT) |
| **Guidance before** | Onboarding branch; empty-state steps; note-page hint "Quick Review uses saved questions • Challenge Quiz generates new timed questions"; first-pack banner |
| **Guidance during** | Per-question explanation (Quick Review, Adaptive); none during Challenge or exams; Challenge nudges at 5/10/15 questions |
| **Guidance after** | Server "What to do next" card; Study Tip; Companion excerpts if the note is in an official set |
| **Scheduling** | A plan target completion date gives "Study about N concepts today to stay on pace." (`NoteCollectionService.java:619-641`). Without a plan, a STUDENT gets no date-based pacing (the dashboard pacing line is BOARD_EXAM only) |
| **Recorded** | Sessions, ConceptHealth, readiness % on the note, plan and `/progress` |
| **Observable flow ends** | At a result screen whose next step loops among Quick Review / Challenge / Adaptive. No "exam-ready" end state exists; readiness decays after 3 days without a correct answer |
| **Missing evidence** | Real copy rendering, LLM output quality, timing |

### C4. Learning a topic across several notes — Scenario B

| | |
|---|---|
| **Entry point** | Library (own notes), via the Library tip "Group related notes into a {Study Plan} you can study as one set." (≥ 3 notes) |
| **Sequence** | Create a plan ("New {singular}" → builder), add notes, optionally label Sections → plan page → open notes one by one from the list; or use plan-scoped launches (Challenge across chosen plan notes; "Practice Weak Areas Across This Plan"; Pro Long Exam across the plan's direct notes) |
| **Manual workarounds required** | Reading the material: each note's Summary/Key Concepts is read separately (no combined summary). Flashcards and Memorization: per note. Moving between notes: back to the plan list, since the note page has no next/previous. Combined quiz needs teacher-style generated quizzes per note first |
| **Guidance** | Plan Today's Focus ("Continue from this note…"); "Next in your plan" after a mastered Quick Review; per-section "N% · M due" |
| **Recorded** | Per-note sessions and ConceptHealth; plan "N of M practiced"; plan readiness %; subject roll-up on `/progress` (concepts merged by name within a subject) |
| **Observable flow ends** | Plan list shows "Completed" when every note has a completed session (leaf plans only, `collections-page-client.tsx:36-44`). No celebration or "topic complete" state. Once anything is practiced, Today's Focus keeps pointing at the most recently practiced note |
| **Missing evidence** | Whether learners discover plans from the Library tip; analytics not read |

### C5. Board / licensure exam preparation — Scenario C

| | |
|---|---|
| **Entry point** | (1) Onboarding as "Exam Reviewer" → program → level + exam date → "Study with ready-made materials" → "Start this Review Set". (2) Public `/exam/{slug}` hub (ALE, PNLE, LET, CPALE, CELE; `frontend/app/exam/page.tsx:9`, slugs in `frontend/lib/exam-hub-config.ts`) → "Official Review Sets for {exam}" → "Preview this plan" / "Start this…" (anonymous visitors: signup with the exam slug only; the plan itself is not carried). (3) In-app Explore → "Official Review Sets" → "Start this …" |
| **Adoption** | Deep copy of published notes and DONE Study Packs into the learner's account. Multi-subject sets copy asynchronously ("Copying Subject Plans: X of Y"). Becomes the Primary plan if none is set. Unpublished or non-public items are skipped and reported ("N items are no longer available and were left out.") |
| **Structure seen** | "PNLE Review Set" (Goal) → Subject Plan cards (with % ready, mastered/due/not started) → Subject Plan page → notes grouped by Section → note page |
| **Sequence / prerequisites** | Notes listed in curator order; **no locking or prerequisites** (every row is a plain link). Goal-view "Continue" always points to the first Subject Plan in display order |
| **Practice** | Per note: Quick Review, Challenge, Adaptive, Flashcards, Memorization. Subject Plan page: "Practice Weak Areas Across This Plan"; terminal "Take the Board Exam" (Pro; 30 questions sampled across **every** Subject Plan of the Review Set, 60 s/question) or "Start Challenge Quiz" (Free/Plus). "Review before the exam?" modal if notes are unpracticed. **On the Goal (Review Set) page these plan-wide actions are absent or disabled** (section F2) |
| **Guidance** | Dashboard exam countdown and "study ~k/day" pacing; Goal readiness ring; Mentor tips; Companion excerpts; Ask Companion (Plus/Pro, 6 turns, answers from the authored guide only); "Set a target completion date…" tip after adoption |
| **Recorded** | Sessions, ConceptHealth, Goal readiness rolled up from children, exam goal summary on `/progress` |
| **Observable flow ends** | Board Exam "Score Report" → "Practice Weak Concepts" / "Take Another Board Exam" / "Review Answers". No completion state for a Review Set; readiness decays |
| **Updates** | When the curator publishes source additions, the learner's copy shows an update card and receives additions only (`NoteCollectionService.java:1412-1416`) |
| **Customising / supplementing** | The adopted copy belongs to the learner. They can add their own notes to a Subject Plan (`addItems` requires only note ownership and a non-Goal target, `NoteCollectionService.java:1602-1607`), rename sections and reorder in the builder ("Build" is shown to every owner, `collection-detail-page-client.tsx:1339-1346`), and remove notes. A removal leaves a tombstone so source updates do not re-add the note (`NoteCollectionService.java:1727-1739`). The term control is hidden on adopted copies (`study-plan-builder-page-client.tsx:2142`), and the curator's target date is not copied (`NoteCollectionService.java:2229-2231`). Copied notes are editable like any owned note (see I-9 for the content-lock contradiction). Source: subagent reading at the cited lines |
| **Missing evidence** | Which official sets exist in production, and with how many ready notes (production read, not run) |

### C6. Returning learner, "continue where I left off" — Scenario D

| | |
|---|---|
| **Entry point** | `/dashboard`, or a retention email link |
| **Finding unfinished work** | Dashboard "Continue Studying" spotlight puts the **newest in-progress session** first ("Resume Quick Review" etc.); **STUDENT/PROFESSIONAL/PARENT only**. BOARD_EXAM sees "Start Board Exam", which routes to the Challenge/Board screen whatever the resume item is (`frontend/app/dashboard/page.tsx:164-175`). TEACHER has no resume surface |
| **Previous results** | Per note only: note page "Recent Sessions" (completed), "Performance Overview". There is no cross-note history page. `/progress` shows subject mastery, not sessions |
| **Next activity** | Primary-plan hero "Current step" text (button opens the plan, not the step); plan page Today's Focus (most recently practiced note); dashboard Today's Focus if concepts are due |
| **Observable flow ends** | At the activity the learner picks. No daily plan or queue is generated except the plan target-date budget and the BOARD_EXAM pacing line |
| **Missing evidence** | How often the spotlight resolves to "resume" vs "retry" in practice (analytics not read) |

### C7. Learner without personal notes — Scenario E

| | |
|---|---|
| **Entry points** | (1) Onboarding "Study with ready-made materials" (only if an official set exists for their program with a ready note). (2) Explore → "Official {plural}" → adopt. (3) Explore "Notes" tab / Public Library → public note → "Add to Library" ("…get the full Study Pack instantly — summary, key concepts, and practice quiz included."). (4) Onboarding "Create a note" from a topic → AI-drafted note → generated Study Pack (uses Note generation and Study Pack quota). (5) "Bulk generate" from topics (up to 50). (6) Dashboard empty state's "Or start from a ready-made {study plan} instead" (STUDENT/PROFESSIONAL) |
| **What they get** | Adopted / copied notes arrive with **DONE Study Packs**, so activities are immediately available without generation. Copies are private and editable |
| **Guidance** | Onboarding copy "no note setup needed"; post-adopt tip to set a target date; plan Today's Focus |
| **Where the flow ends** | Same as C3/C5 |
| **Limits** | If no official set matches the program, onboarding offers "Explore related public notes" or "Request this Official {label}". Exam hubs exist only for PH licensure exams (ALE, PNLE, LET, CPALE, CELE). Degree "Study Journeys" exist only as far as curated sets are published (production catalog not read) |
| **Missing evidence** | Size and coverage of the production public library and official sets |

### C8. Arriving through a shared or public link

| Link | Anonymous visitor can | After signup |
|---|---|---|
| `/exam/[slug]` | Browse official sets and notes; no studying | Exam slug cookie → dashboard goal suggestion; the chosen plan is not carried |
| `/explore`, `/collections/published?highlight=` | Browse; "Start this…" sets the discovery cookie | Adopted on the dashboard **after** onboarding, within 30 min |
| `/collections/published` (no `highlight`) | Browse; "Start this…" → bare `/auth` (login mode) | No intent carried |
| `/public/library/...` note | Read summary, key concepts, 3 flashcards; "Quiz yourself on this note" → signup modal | Copy cookie → copied note with Quick Review started; onboarding deferred |
| `/quiz/[token]` | **Take the full quiz**; see score and explanations | Nothing carried; score not saved |
| `/shared/notes/[id]`, `/shared/study-packs/[id]` | Requires a verified, onboarded account → `/login?redirect=` | Redirect honoured only for existing, onboarded users |
| `/linked-learners/invite/[token]` | Invite flow | Invite-intent cookie honoured after onboarding |

Sources for C8: `frontend/app/collections/published/published-plans-page-client.tsx:71-86`; `frontend/components/exam-hub/exam-hub-official-review-sets.tsx:157-161`; `frontend/components/notes/public-seo-copy-cta.tsx:162-176`; `frontend/app/quiz/[token]/page.tsx:262-297`; `frontend/app/shared/notes/[id]/page.tsx:35` (all V(s)).

## D. Feature Inventory

**Legend.** **I** = implemented · **A** = accessible (inbound UI link, nav item or redirect) · **G** = guided. ✓ yes, ◐ partial or conditional, ✗ no.

The confidence column follows the same pattern throughout. **V** = verified, meaning the lines were read directly during this audit. **V(s)** = verified by a research subagent at the cited lines, with only a spot-check here. **INF** = inferred.

### D1. Entry and discovery

| Feature | I | A | G | Notes | Evidence | Conf. |
|---|---|---|---|---|---|---|
| Landing page `/` | ✓ | ✓ | ✓ | Headline "Build your notes library and turn notes into quizzes." CTAs: "Start for Free" → `/signup`, "See how it works", "Try the demo — no signup", "Browse Public Library" | `frontend/app/page.tsx:183-219, 280-288` | V(s) |
| Demo `/demo` | ✓ | ✓ | ✓ | Client-side simulation with canned content, no API calls | `frontend/app/demo/page.tsx:6, 340-405` | V(s) |
| Demo Quick Review `/demo/quick-review` | ✓ | ✗ | — | Only inbound link is from `/study?demo=true`, which nothing links to | `frontend/app/study/study-pack-results.tsx:75` | V(s) |
| Signup / login / Google | ✓ | ✓ | ✓ | Email signup → `/verify-email`; Google → `/onboarding`. **For a user not yet verified or onboarded, a `?redirect=` target is dropped** | `frontend/lib/auth.ts:207-265` | V |
| Onboarding (8 steps) | ✓ | ✓ | ✓ | Profile type → program → level (+ exam date for BOARD_EXAM) → "ready-made materials" vs "my own notes" → … No Skip on steps 1–4 | `frontend/app/onboarding/page.tsx`; `frontend/lib/onboarding-v2.ts:23-48` | V(s) |
| Dashboard (per profile) | ✓ | ✓ | ◐ | Layout differs for STUDENT/PROFESSIONAL, BOARD_EXAM and TEACHER (section C) | `frontend/app/dashboard/page.tsx:776-1084` | V(s) |
| Explore `/explore` | ✓ | ✓ | ◐ | Tabs "Official {plural}" and "Notes" | `frontend/app/explore/explore-page-client.tsx:47-129` | V(s) |
| Exam hubs `/exam`, `/exam/[slug]` | ✓ | ✓ | ✓ | ALE, PNLE, LET, CPALE, CELE. Official Review Sets plus notes. The signup CTA carries the exam slug only | `frontend/app/exam/page.tsx:9`; `frontend/components/exam-hub/*` | V(s) |
| Learn guides `/learn` | ✓ | ✓ | ✓ | Articles with a signup CTA | `frontend/components/public/learn-article-layout.tsx:107` | V(s) |
| Public Library `/public/library` | ✓ | ✓ | ◐ | Browse, a public note page (summary, key concepts, 3-card flashcard preview), "Add to Library" copy | `frontend/app/public/library/[subject]/[slug]/page.tsx:251-458` | V(s) |
| Shared quiz link `/quiz/[token]` | ✓ | ✓ (via share) | ◐ | Anyone can take it. **The score is not saved**, despite the CTA "Save your score and start studying with your own notes", which only links to `/signup` | `frontend/app/quiz/[token]/page.tsx:262-297`; `QuizShareLinkService.java:185` | V(s) |
| Study Pack share link `/p/[token]` | ✓ | ✗ | — | `createStudyPackShareLink` (`frontend/lib/api.ts:4155`) has no UI caller | grep | V(s) |
| `/study` quick-capture page | ✓ | ✗ in practice | — | Only linked from Today's Focus type `STUDY_SUGGESTION`, which the dashboard never renders | `frontend/app/dashboard/today-focus-card.tsx:28-29`; `page.tsx:867` | V |

### D2. Content: notes, collections, Study Packs

| Feature | I | A | G | Notes | Evidence | Conf. |
|---|---|---|---|---|---|---|
| Manual note creation | ✓ | ✓ | ✓ | Three starts: "Write your own note", "Create from topic" (AI draft), "Import notes". Only content is required. Program required (falls back to profile). New notes are always PRIVATE | `frontend/components/notes/note-editor-form.tsx:861-901`; `NoteService.java:199, 1406-1425` | V(s) |
| Single-file import (PDF/DOCX/TXT/images) | ✓ | ✓ | ◐ | Text appended to the editor. PDF ≤ 30 pages / 10 MB. PDFBox text, POI for DOCX. Scanned PDFs fall back to OCR | `NoteTextExtractionService.java:61-215`; `application.yaml:317-322` | V(s) |
| Bulk import `/notes/import` | ✓ | ✓ | ✓ | Up to 20 files → one draft per file, no generation. Then "Add these N drafts to a {Study Plan}" | `frontend/components/notes/bulk-import-page-client.tsx:26, 129, 339-343` | V(s) |
| OCR (images, scanned PDFs) | ✓ | ◐ | ◐ | Kill switch `OCR_ENABLED`, **code default `true`** (`application.yaml:205`). The production value is an environment variable this audit cannot see. When off: 503, plus a reactive notice "Image reading is temporarily unavailable". **The upload panel still advertises image formats** | `frontend/components/notes/ocr-disabled-notice.tsx:9-12`; `docs/features/ocr-pipeline.md:22-28` | V (code); production state UNKNOWN |
| Library `/library` | ✓ | ✓ | ✓ | Filters: readiness, program, subject, tags, visibility, collection; saved filters. No folders. **`/notes` redirects to the Public Library, not the personal list** | `frontend/app/library/page.tsx:301-321, 2298-2467`; `frontend/app/notes/page.tsx` | V(s) |
| Collections list / create / builder | ✓ | ✓ | ✓ | "New {singular}" → builder. No plan or profile gates on creation or adoption | `frontend/app/collections/collections-page-client.tsx:166, 295-374` | V(s) |
| Official set adoption | ✓ | ✓ | ✓ | Deep copy of notes plus DONE Study Packs into the learner's account. Goal adoption runs async with progress ("Copying Subject Plans: X of Y") | `NoteService.java:381-467`; `NoteCollectionService.java:1147-1185, 2142-2236` | V |
| Collection detail (leaf) | ✓ | ✓ | ✓ | Hero, Today's Focus, readiness, Companion, notes grouped by Section with per-note status, "N of M practiced" | `collection-detail-page-client.tsx:4138-4425` | V(s) |
| Collection detail (Goal / Year) | ✓ | ✓ | ◐ | Child Subject Plan cards (term-grouped when terms exist), rolled-up readiness. **Plan-level practice, due review and terminal exam are null or disabled in this view** (section F) | `collection-detail-page-client.tsx:3080, 3641-3735, 3916-3990` | V (code); UI unobserved |
| Study Pack (summary, key concepts, quiz, full notes) | ✓ | ✓ | ✓ | Rendered inside the note page. The Quiz tab is locked until Quick Review is N/N | `frontend/components/notes/note-detail-tabs.tsx:12-15`; `private-note-detail-page-client.tsx:3039-3041` | V(s) |
| Copy public note | ✓ | ✓ | ✓ | Copies the note and Study Pack, private and editable. Idempotent per user | `NoteService.java:349-467` | V |
| Regeneration | ✓ | ✓ | ✓ | Modal offers "Study Pack" or "Note + Study Pack" | `frontend/components/notes/regenerate-scope-modal.tsx:240-252` | V(s) |

### D3. Learning activities

| Activity | I | A | G | Start point | Saves | Plan gate | Evidence | Conf. |
|---|---|---|---|---|---|---|---|---|
| Quick Review | ✓ | ✓ | ✓ | Note page "Start Quick Review" | Session (`QUICK_REVIEW`), ConceptHealth | All plans | `frontend/app/study-packs/[id]/quick-review/page.tsx`; `QuickReviewSessionService.java:459-463` | V(s) |
| Challenge Quiz (5→20, 90 s/question) | ✓ | ✓ | ✓ | Note page "Challenge Quiz" → mode selection | Session (`CHALLENGE`), ConceptHealth | Free 20 / Plus 100 / Pro 200 per month | `ChallengeQuizService.java:199-209`; `StudySnapProperties.java:195-197` | V(s) |
| Board Exam (60 s/question) | ✓ | ◐ BOARD_EXAM profile only | ✓ | Mode tile; plan terminal CTA (Pro) | Session (`CHALLENGE` + flag), ConceptHealth | Pro, 10/month. **Also uses up one Challenge quota** | `frontend/lib/exam-mode-visibility.ts:25-35`; `ChallengeQuizService.java:311-326` | V(s) |
| Adaptive Practice | ✓ | ◐ | ✓ | Appears after a Challenge with weak concepts, from due-concept links (Plus/Pro), result screens, Today's Focus, plan "Practice Weak Areas" | Session (`ADAPTIVE`), ConceptHealth | Free 3 / Plus 10 / Pro 30 | `private-note-detail-page-client.tsx:3019`; `StudySnapProperties.java:203-205` | V |
| Long Exam | ✓ | ◐ STUDENT/PROFESSIONAL (tile); plan CTA for Pro STUDENT | ◐ | **No button on the note page**; mode-selection tile or plan CTA | Session (`LONG_EXAM`), ConceptHealth | Pro, 12/month | `frontend/app/notes/[id]/long-exam/page.tsx`; `exam-mode-visibility.ts:25-67` | V(s) |
| Interview Practice | ✓ | ◐ PROFESSIONAL + Pro | ✓ | Note page button, dashboard card, mode tile | Session (`ADAPTIVE` tagged `INTERVIEW`), ConceptHealth | Pro, 10/month | `private-note-detail-page-client.tsx:3024-3025` | V |
| Flashcards | ✓ | ✓ (not teachers) | ◐ | Key Concepts tab "Flashcards" | **Nothing saved** | All | `frontend/components/notes/flashcards-page-client.tsx:89-256` | V(s) |
| Memorization (spaced repetition) | ✓ | ✓ (not teachers) | ✓ | Key Concepts tab "Memorization" | `MemorizationCardEntity` (own schedule; not ConceptHealth) | All | `MemorizationCardService.java:27-136` | V(s) |
| Identification / Enumeration | ✓ | (question types) | — | Inside Challenge and Long Exam | — | — | `components/study-pack/quiz-enumeration-input.tsx` | V(s); generation scope UNKNOWN |
| Ask Companion (chat) | ✓ | ◐ collection page only, for sets with an authored Companion | ✓ | Collection detail panel; "Ask Companion about this" card on results | Session-limited, 6 turns | Free 0 / Plus 20 / Pro 20 sessions per month | `ask-companion-panel.tsx:41, 176`; `AskCompanionService.java:68, 147, 174-205` | V(s) |
| Combined quiz | ✓ | ✓ (Library create menu, all users) | ◐ | Select owned notes → share snapshot | Snapshot entity | — | `CombinedQuizService.java:56-180` | V |
| Exam Builder | ✓ | ◐ TEACHER only (frontend) | ◐ | Library "Build exam"; Lesson Plan "Build Exam" | Export | — | `frontend/app/library/exam-builder/page.tsx:444, 484-485` | V(s) |
| Teacher Generate Quiz / Quiz Preview | ✓ | ◐ TEACHER | ✓ | Note page "Generate Quiz" / "View Quiz" | Generated quiz, share links, DOCX | Teacher-specific quotas | `GeneratedQuizService.java:411-451` | V(s) |
| Bulk generate (topics → notes) | ✓ | ✓ all users | ✓ | Library create menu | Notes plus Study Packs | Study Pack quota | `frontend/components/notes/bulk-generation-page-client.tsx:42` | V(s) |
| Session review page | ✓ | ✓ from Recent Sessions | ◐ | Note page "Recent Sessions" | — | PDF export quota | `frontend/lib/note-session-review.ts:26-28` | V(s) |

### D3b. Per-activity material, interaction, feedback and what follows

| Activity | Material presented | Interaction | Feedback | Immediately after | Evidence (V(s)) |
|---|---|---|---|---|---|
| Study Pack tabs | Markdown summary, key concepts with status chips, static quiz (answers visible), full note text | Reading; tab switching | Concept status chips (timing Plus/Pro) | Buttons to Quick Review / Challenge; Flashcards / Memorization on the Key Concepts tab | `note-detail-tabs.tsx:12-15`; `practice-quiz-card.tsx:21-29` |
| Quick Review | The pack's saved quiz questions | One question at a time; "Retry Incorrect Questions" | **Answer and "Explanation:" after each question**; score, "N of M concepts secured", Quiz-tab unlock, previous and best attempt, AI Study Tip | Server "What to do next" card; Companion cards; "Review Answers"; difficulty-level picker | `study-packs/[id]/quick-review/page.tsx:1246-1595` |
| Challenge Quiz | New AI-generated questions, 5 → 20 | Timed (90 s/question), navigator, "+5 questions", "Complete Quiz" | **No answers during the session**; score, concept breakdown; "Review Answers" with explanations afterwards | "Practice Weak Concepts" / "Redo Missed Questions" | `challenge-quiz/page.tsx:3083-3722` |
| Board Exam | Questions sampled across the Review Set (plan launch) | Timed (60 s/question), no "+5", "Submit Exam" | No answers during the session; "Score Report", concept breakdown, Companion excerpt, "Review Answers" | "Practice Weak Concepts", "Take Another Board Exam" | `challenge-quiz/page.tsx:3268-3494` |
| Long Exam | Fixed set across the selected notes, including Identification questions | Timed; "Leave Exam" forfeits | No answers during the session; "Mastery Report": overall mastery, domain breakdown, weak domains, free-text "Suggested Next Step". **No answer review** | "Back to Note" / "Study Again" (both go to the note) | `long-exam/page.tsx:1047-1436` |
| Adaptive Practice | Questions targeted at weak/due concepts, grouped by note, with "Why these questions" chips | "Check Answer" → "Next Question" | **Answer and explanation after each question**; score, targeted weak areas | "Take a Challenge" | `adaptive-practice/page.tsx:958-1211` |
| Interview Practice | Scenario multiple choice | Soft timer; "Submit Answer" | Verdict (Strong / Workable / Reconsider), rationale, follow-up; "Interview Readiness Report" (strengths, gaps, talking points, pacing) | Gaps link to Adaptive Practice; "Practice Again" | `interview-practice/page.tsx:534-650` |
| Flashcards | Key concept on the front; matching quiz explanation on the back (or "No definition yet") | Flip, Previous/Next | **None; not scored, nothing saved** | No end screen | `flashcards-page-client.tsx:89-256` |
| Memorization | Concepts with a matched explanation, soonest due first | "Reveal definition" → grade Again/Hard/Good/Easy | Schedule updated per grade | "You're all caught up", with the next due date | `memorization-page-client.tsx:34-376` |
| Ask Companion | The authored Companion guide only (not note content) | Chat, 6 turns per conversation | Answers | — | `ask-companion-panel.tsx:41, 176` |
| Shared quiz `/quiz/[token]` | A teacher's generated quiz | "Next Question" → "Submit Answers" | Score, per-question explanations; not saved | "View Note"; signup CTA | `quiz/[token]/page.tsx:244-441` |

### D4. Progress and continuity

| Feature | I | A | G | Notes | Evidence | Conf. |
|---|---|---|---|---|---|---|
| `/progress` (concept mastery by subject and goal) | ✓ | ◐ desktop nav; not in mobile tab bar | ✓ | "What to study next: Focus on {subject}" → Library filter | `progress-report-client.tsx:93-223`; `mobile-bottom-tab-bar.tsx:36-41` | V(s) |
| Readiness ring (note, plan, goal) | ✓ | ✓ | ◐ | Mastered ÷ total; mastered decays after 3 days | `readiness-summary.tsx`; `ConceptHealthService.java:32, 352-353` | V |
| Dashboard Continue Studying | ✓ | ◐ not BOARD_EXAM/TEACHER | ✓ | Section E1 | `DashboardService.java:105-178` | V(s) |
| Dashboard Today's Focus | ✓ | ◐ only `DUE_CONCEPTS_REVIEW` rendered | ✓ | Section E1 | `app/dashboard/page.tsx:867` | V |
| Streaks / study engagement | ✓ (API) | ✗ for the learner | — | Only a linked supporter sees them | `frontend/lib/api.ts:5008`; `study-consistency-card.tsx` unused | V |
| Retention emails | ✓ | (email) | ✓ | Due-concepts digest and weak-concept emails link to a specific note activity | `RetentionService.java` | V(s) |
| Exam date, pacing, countdown | ✓ | ◐ BOARD_EXAM | ✓ | Section E6 | `DashboardService.java:302-336` | V(s) |
| Plan target date + daily budget | ✓ | ✓ | ✓ | Section E1 | `NoteCollectionService.java:619-713` | V(s) |
| Exam goals (multi-exam) | ✓ | ✓ | ◐ | Dashboard goal prompt; Progress goal summary | `UserExamGoalService.java`; `goal-prompt-banner.tsx:140-189` | V(s) |
| Linked learners (supporter view) | ✓ | ✓ secondary nav | ◐ | Supporter sees mastery/readiness; streaks with an activity grant | `LinkedLearnerProgressService.java:48-74` | V(s) |

## E. Learning Guidance Inventory

This section describes behaviour, not quality. "Rendered" means the code path reaches the screen under the stated condition. All UI statements are reconstructed from code.

### E1. "What should I study now?"

| Mechanism | Implemented | Accessible / rendered | What it tells the learner | Evidence |
|---|---|---|---|---|
| **Dashboard "Continue Studying" spotlight** | Yes. The backend ranks, in order: (1) resume the newest in-progress session; (2) the lowest latest Quick Review score below 100%; (3) suggest a first Challenge Quiz (STUDENT and BOARD_EXAM only, with quota left); (4) the most recently opened pack; (5) the most recently created pack | **STUDENT, PROFESSIONAL and PARENT only.** BOARD_EXAM gets a "Start Board Exam" card that routes to the Challenge/Board Exam screen regardless of the recommendation. TEACHER has no resume surface | e.g. "Resume Quick Review", "Try Challenge Quiz" | `backend/.../service/DashboardService.java:105-178, 571-759`; `frontend/app/dashboard/continue-spotlight.tsx:85-212`; `frontend/app/dashboard/page.tsx:151-175, 873-879, 966-975` |
| **Dashboard "Today's Focus"** | Yes. Six types, computed in order: RESUME_REVIEW, RETRY_REVIEW, DUE_CONCEPTS_REVIEW, PRACTICE_WEAK_CONCEPT, REVIEW_PACK, STUDY_SUGGESTION | **Rendered only when the type is `DUE_CONCEPTS_REVIEW` and the profile is not TEACHER.** The other five types are computed but never shown | "Review due concepts" → Quick Review or Adaptive Practice | `DashboardService.java:180-208`; `frontend/app/dashboard/page.tsx:867` (read directly); `frontend/app/dashboard/today-focus-card.tsx:16-31` |
| **Primary plan hero** (dashboard) | Yes | When `primaryCollectionId` is set, which happens automatically on first adoption | "Current step" text (due concepts first, then the first Subject with unpracticed concepts). **The "Continue Studying" button opens the plan page, not that step** | `frontend/app/dashboard/dashboard-primary-collection-hero.tsx:18-98` |
| **Collection "Today's Focus" card** (plan page) | Yes | Leaf plans and Goal views | Leaf: **the most recently practiced note** ("Continue from this note. Next step: …"). Only if nothing is practiced yet, the first note needing a Study Pack, then the first unpracticed note. Goal: **always the first child in display order**, whatever its progress. Also "Review Due Concepts", "Practice Weak Areas Across This Plan" and the terminal exam | `frontend/app/collections/[id]/collection-detail-page-client.tsx:3643-3735` (read directly) |
| **Target-date daily budget** | Yes. Concepts due plus ceil(not-started ÷ scheduled study days) | Only after the learner sets a target completion date on a plan. A one-time tip prompts this after a Goal adoption | "Study about N concepts today to stay on pace." | `backend/.../service/NoteCollectionService.java:619-713`; `collection-detail-page-client.tsx:1172-1180, 3750-3756` |
| **BOARD_EXAM exam pacing** | Yes. k = ceil(due ÷ days to the exam) | BOARD_EXAM with a future exam date only | "{n} concepts due — study ~{k}/day to stay on track for your exam in {d} days." | `DashboardService.java:302-336`; `app/dashboard/page.tsx:710-712, 960-965` |
| **Progress page "What to study next"** | Yes | `/progress` (desktop nav; not in the mobile tab bar) | "Focus on {weakest subject}…", linking to `/library?subject=…`, i.e. a note list, not an activity | `frontend/app/progress/…/progress-report-client.tsx:209-223`; `ProgressReportService.java:523-540` |
| **One-time guidance tips** | Yes. About 20 tip ids, one shown per surface at a time; dismissal is stored in localStorage **per device**, not per user | Dashboard, Library, note detail, collection detail, note editor, Explore | Short nudges, e.g. "Group related notes into a {Plan}…", "Try Quick Review or Challenge Quiz to start tracking your performance…" | `frontend/lib/guidance-engine.ts:10-15`; `frontend/lib/guidance.ts:1-22`; per-tip anchors in section J |
| **Mentor tips** (curator-authored, per collection) | Yes. Surface `DAYS_BEFORE_TARGET_DATE` or `AFTER_SUBJECTS_COMPLETED` | Only on collections whose curator authored a Companion | Text plus a link to Continue / Review Due / the terminal exam | `collection-detail-page-client.tsx:156-159, 621-660, 3868-3873` |

**Observed oddity (VERIFIED in code, consequence INFERRED).** The dashboard post-completion tip "Nice work with {topic}…" is gated on `hasCompletedSession`. That flag falls back to "owns a note with quiz questions" (`app/dashboard/page.tsx:669-680`; `DashboardService.java:286`). A learner who adopted a plan therefore owns copied Study Packs with quizzes, and may see "Nice work" before studying anything.

### E2. "How should I learn this topic?"

- **Study Pack structure** (VERIFIED). Each note page has four tabs: Summary · Key Concepts · Quiz · Full Notes (`frontend/components/notes/note-detail-tabs.tsx:12-15`). The Quiz tab is a static list with answers visible, **locked until the learner scores N/N on Quick Review** ("Score N/N on Quick Review to unlock the Quiz", `frontend/components/notes/private-note-detail-page-client.tsx:3039-3041, 3244-3264`; teachers bypass it).
- **Activity choice hint.** The only explicit "how" copy next to the activity buttons is "Quick Review uses saved questions • Challenge Quiz generates new timed questions" (`private-note-detail-page-client.tsx:3056-3059`, read directly).
- **First-pack banner vs Quiz-tab lock.** After a first Study Pack, the banner says "Your Study Pack is ready! Now try the Challenge Quiz". Its "View Next Steps" modal says "Step 3: Try Quick Review" (`:2322-2336, 3863-3886`). Source: subagent reading.
- **Collection Companion** (authored guide per official set). Excerpts ("Common Mistakes", "Study Strategy") appear on result screens (`frontend/components/study-pack/companion-result-bridge-card.tsx:16-29`). Plus/Pro can chat with "Ask Companion", which answers from the authored guide only, not from the notes ("Answers use only the authored Companion guide. Each conversation allows 6 questions.", `frontend/components/collections/ask-companion-panel.tsx:41, 176`; `backend/.../service/AskCompanionService.java:147, 174-179`).
- **Help Center** (`/help`, secondary nav). Fifteen guide cards (`frontend/app/help/page.tsx:38-136`). `progress-focus-guide.tsx` explains Mastered / Due / Not started and spaced review (`frontend/components/help/progress-focus-guide.tsx:23-61, 101-107`). There are board-exam and quiz-mode guides (`components/help/board-exam-guide.tsx`, `quiz-modes-guide.tsx`).
- **No learning-method sequence.** No code prescribes an order such as "read summary → key concepts → flashcards → quiz" beyond the Quiz-tab lock and the post-session next-step rules below. VERIFIED by the absence of any such sequencing in the note page and the guidance engine. Search scope: `guidance-engine.ts`, `private-note-detail-page-client.tsx`.

### E3. "What should I do after this?" (post-session hand-offs, VERIFIED server-side)

`PostSessionNextStepService` returns a "What to do next" card on result screens (`backend/.../service/PostSessionNextStepService.java`):

| After | Condition | Next step offered |
|---|---|---|
| Quick Review | not all correct | "Review the Notes" (primary), "Take a Challenge" (secondary) (`:233-240`) |
| Quick Review | all correct | "Take a Challenge", plus "Next in your plan" when the note is in a collection, or a recommended plan (`:249-265, 346, 434-454`) |
| Challenge / Board Exam | weak concepts | "Practice Weak Concepts" → Adaptive Practice (`:208-215, 392`) |
| Challenge | misses but no weak concepts | "Redo Missed Questions" (`:217-218`) |
| Adaptive Practice | — | "Take a Challenge" (`:177-186`) |
| Long Exam | — | No server next-step. Only "Back to Note" / "Study Again", both returning to the note (`frontend/app/notes/[id]/long-exam/page.tsx:1430-1436`) |
| Interview Practice | gaps | Each gap links to Adaptive Practice (`frontend/app/notes/[id]/interview-practice/page.tsx:619`) |
| Flashcards | — | No end screen; "Next" disables on the last card (`frontend/components/notes/flashcards-page-client.tsx:248`) |
| Memorization | all graded | "You're all caught up", with the next due date and no further CTA (`frontend/components/notes/memorization-page-client.tsx:311-324`) |
| Any result, concept missed twice | collection with a Companion | "Still working on X? Ask Companion about this" (Plus/Pro), or an upgrade nudge (Free) (`frontend/components/study-pack/twice-missed-ask-companion-card.tsx:58-80`) |

Quick Review additionally shows an AI "Study Tip" built from missed questions. It needs a verified email, a config flag on and a minimum number of misses, and is not plan-gated (`frontend/app/study-packs/[id]/quick-review/page.tsx:811-818, 1280-1286`; `backend/.../service/QuickReviewStudyTipService.java:43-54`).

### E4. "What am I struggling with?"

- **ConceptHealth** stores one row per user × study pack × concept, with `lastCorrectAt`, `lastIncorrectAt` and `incorrectStreak` (`backend/.../entity/ConceptHealthEntity.java:19-45`).
  - "Due" = `lastCorrectAt` null or **more than 3 days old**, a fixed threshold rather than an expanding interval (`ConceptHealthService.java:32, 352-353`, read directly).
  - "Persistently weak" = incorrect streak ≥ 2 (`:33, 211-229`).
  - Review timing details (last incorrect, days since) are returned **only to Plus/Pro** (`:375-378`).
- **Two definitions of "weak".**
  - The dashboard "Weak Concepts" card aggregates concept breakdowns from **completed Challenge sessions only**, where weak = under 60% accuracy (`DashboardService.java:271-275, 853-885`; `ChallengeQuizService.java:176`).
  - Adaptive Practice targeting and collection practice use ConceptHealth due/weak (`QuickReviewAdaptivePracticeService.java:378-405`).
  - Source: subagent reading. The 3-day constant was read directly.
- **Two definitions of "due".** Dashboard Today's Focus and BOARD_EXAM pacing count never-answered concepts as due (`isDue(null) = true`). Progress and readiness count them as "not started" (`ProgressReportService.java:603-619`).
- **Key Concepts chips** on the note page: "Needs work", "Due — Nd ago", or a readiness label (`private-note-detail-page-client.tsx:3155-3191`).
- **Per-note "concepts due"** on collection rows: Plus/Pro only. Free sees the upsell "See which concepts are due for review in each note." (`collection-detail-page-client.tsx:2999-3007, 4265-4275`).

### E5. "When should I revisit what I learned?"

- **Spaced repetition exists only in Memorization**: an SM-2-style scheduler with Again/Hard/Good/Easy grades, per card (`backend/.../service/MemorizationCardService.java:27-35, 104-136`). It is reachable only from a note's Key Concepts tab. **Memorization due cards are not surfaced anywhere else** (dashboard, email, notifications), and Memorization does not write ConceptHealth.
- **Everything else uses the fixed 3-day "due" rule** above.
- **"When will you come back?" commitment prompt**: after a session, the learner picks review days (default Mon/Wed/Fri) (`frontend/…/review-commitment-prompt.tsx:22, 192-208`). This gates which day the due-concepts digest email is sent (`backend/.../service/RetentionService.java:446-452`).
- **Retention emails** (scheduler in Asia/Manila time, shared daily send budget; `RetentionEmailScheduler.java`, `RetentionService.java`):
  - Due-concepts digest → `/notes/{id}/quick-review` for the pack with the most due concepts.
  - Weak-concept email → `/notes/{id}/adaptive-practice`, listing up to 3 concepts.
  - Inactivity (3 days) → `/dashboard`.
  - Weekly summary (Sunday) → `/dashboard`.
  - Monthly knowledge impact → `/impact`.
  - The first two point at a specific item. Source: subagent reading of `RetentionService.java:173-444`.
- **In-app notifications contain no review reminders.** The types are ANNOUNCEMENT, REVIEW_SET_UPDATE, CURATION_COST_ALERT, CHALLENGE_QUIZ_READY, BULK_GENERATION_INCOMPLETE and BULK_REGENERATION_COMPLETE (`backend/.../entity/NotificationType.java:7-13`).

### E6. "Am I ready for my examination?"

- **Readiness % = mastered concepts ÷ total key concepts**, where mastered = a correct answer within the last 3 days. Shown as a ring ("{n}% ready"; under 40 rose, under 60 amber) on the note page, the collection page, the Goal view (rolled up across children) and `/progress` (`frontend/components/readiness/readiness-summary.tsx:8-9, 142-256`; `NoteCollectionService.java:470-514, 3686-3723`).
- **There is no exam-specific readiness model.** Readiness is not weighted by exam blueprint and does not use exam performance specifically. Because "mastered" lapses after 3 days, readiness decays without practice (VERIFIED from the `isDue` rule).
- **Exam date** is captured in onboarding (BOARD_EXAM only, optional), on the profile page and in the dashboard prompts. It drives the BOARD_EXAM pacing line and the countdown (`frontend/app/onboarding/page.tsx:1629-1651`; `frontend/app/profile/page.tsx:627-650`).
- **Exam goals** (ALE, PNLE, LET, CPALE, CELE) can be added, set active or removed, and feed the Progress goal summary with six milestones from "First concept mastered" to "All concepts mastered" (`backend/.../service/UserExamGoalService.java:29-74`; `progress-report-client.tsx:54-79`).
- **Board Exam / Long Exam result screens** give a score report, a domain breakdown, weak domains and a free-text "Suggested Next Step" (Long Exam) (`frontend/app/notes/[id]/long-exam/page.tsx:1334-1427`).

### E7. Resuming and history

- **Unfinished sessions.**
  - Quick Review returns the existing non-stale in-progress session on restart (`QuickReviewSessionService.java:105-116`).
  - Challenge shows "Resume where you left off, or start fresh…" (`frontend/app/study-packs/[id]/challenge-quiz/page.tsx:2555-2575`).
  - Long Exam has a Resume button (`frontend/app/notes/[id]/long-exam/page.tsx:1027-1032`).
  - The dashboard spotlight puts resume first, for STUDENT, PROFESSIONAL and PARENT only.
- **History** is per note only: "Recent Sessions" on the note page lists **completed** sessions (`QuizSessionHistoryService.java:94-99`; `frontend/components/notes/quiz-session-history.tsx:48`). It links to a "Focused review" page that accepts only Quick Review, Challenge and Board Exam sessions (`frontend/lib/note-session-review.ts:26-28`). **There is no cross-note session history page** (no route found among the 81 `page.tsx` files).
- **Streaks are implemented but not shown to the learner.** `getStudyEngagement` (`frontend/lib/api.ts:5008`) has no caller, and `StudyConsistencyCard` (`frontend/app/dashboard/study-consistency-card.tsx:13`) is imported nowhere (grep, VERIFIED). Streaks appear only to a linked supporter granted activity access (`frontend/app/linked-learners/page.tsx:245`).

## F. Multi-Note and Topic Learning

**Summary.** The **collection (Study Plan / Review Set) is the only learner-facing container that turns several notes into one study unit.** Every content artifact stays per note: one Study Pack per note, with its summary, key concepts, quiz, flashcards and memorization cards. Multi-note behaviour exists only in **practice/assessment launches scoped to a collection** and in **progress roll-ups computed on request**. There is no multi-note summary, no multi-note flashcard deck, and no concept linking across notes.

### F1. Capability matrix

| Learner need | Status | How (or why not) | Evidence |
|---|---|---|---|
| Study several notes as one topic | **Partial** | Put them in a collection (own plan, or adopt an official one). The plan page lists notes by Section with per-note status and plan readiness. Each note is still opened and studied individually | `collection-detail-page-client.tsx:4248-4425` |
| Generate a **quiz** across notes | **Partial, collection-scoped** | (1) Challenge Quiz launched from a plan: the learner picks notes from the plan's direct items; Free capped at 3 sources, multi-note Challenge quota Free 2 / Plus 10 / Pro 200. (2) Board Exam (Pro, BOARD_EXAM): **walks up to the root Review Set and samples across every Subject Plan**, 30 questions. (3) Long Exam (Pro): the **named collection's direct items only**, sampled by section label. (4) "Practice Weak Areas Across This Plan": Adaptive Practice over due/weak concepts from up to 3 packs | `ChallengeQuizService.java:2446-2645, 2515-2610`; `PlanSourcedExamVerifier.java:61-77`; `QuickReviewAdaptivePracticeService.java:108, 293-405` (V(s)) |
| Generate a quiz across notes **without** a collection | **Limited** | Board Exam can add same-subject notes outside a plan ("Create another note with the same subject to unlock multi-note exam mode"). The Combined quiz (all users, Library menu) **assembles existing teacher-style generated quizzes** from owned notes into a shareable snapshot, with no LLM call. A note qualifies only if it has a `generatedQuiz` (made via "Quiz for someone"); copied public notes do not carry one | `challenge-quiz/page.tsx:165, 735`; `CombinedQuizService.java:86-180` (V) |
| Multi-note summary / flashcards / memorization | **Not implemented** | Flashcards and Memorization are per Study Pack (`/notes/[id]/flashcards`, `/study-packs/{id}/memorization`). No endpoint aggregates them | route list; `StudyPackController.java:119, 128` (V(s)) |
| Navigate between related notes | **Partial** | Private note page: **no next/previous or related-notes links**; only a back link (to the Library or the originating collection via `?ref=`). Collection page: "Continue from this note. Next step: …", and Quick Review mastery offers "Next in your plan". Public note pages: "More in {subject}", "More {program} notes", "More from {author}" | `private-note-detail-page-client.tsx:500, 2293`; `PostSessionNextStepService.java:249-265`; `public/library/[subject]/[slug]/page.tsx:368-458` (V(s)) |
| Understand relationships between concepts across notes | **Not implemented** | No concept graph, prerequisite or concept-link model. The only cross-note linkage is merging same-named concepts within a subject in the progress report | `ProgressReportService.java:542-554, 589-600` (V(s)) |
| Topic-level mastery / progress | **Implemented (computed)** | ConceptHealth is keyed by (user, study pack, concept), i.e. per note. **Subject-level** mastery on `/progress` is computed on request by grouping packs by note subject. **Plan-level** readiness via `/collections/{id}/readiness`; **Goal-level** readiness sums children | `ConceptHealthEntity.java:15-30`; `ProgressReportService.java:249-306`; `NoteCollectionService.java:470-514` (V(s)) |
| Review a topic without repeating every activity per note | **Partial** | Plan-scoped Adaptive Practice and plan-scoped exams cover several notes at once. Quick Review, flashcards and memorization must be run per note. A plan's "practiced" count credits every note that took part in a multi-note Long Exam / Challenge / Adaptive session | `QuizSessionHistoryService.java:53-88` (V(s)) |

### F2. The Goal (Year) view: plan-wide actions are inert (VERIFIED in code; UI unobserved)

For a two-level plan (Goal → Subject Plans: the shape used for degree "Study Journeys" and multi-subject Review Sets), the Goal page has no notes of its own. The backend forbids it: "A goal collection cannot contain direct notes." (`NoteCollectionService.java:139`). The page client loads `items` from `GET /collections/{id}` (`collection-detail-page-client.tsx:3156`). The backend serves that from `NoteCollectionService.get()`, which reads only `itemRepository.findByCollectionIdOrderByPositionAsc(collectionId)`, the collection's own items, with no walk to the children (`NoteCollectionService.java:370-375`, read directly). The existing page tests also mock Goal views (`childCount: 2`) with `items: []` (`frontend/app/collections/[id]/page.test.tsx:715-717, 785-787, 821-823`). Consequences in the Goal view:

- **"Practice Weak Areas Across This Plan" is not rendered.** `planPracticeAction = items.length > 0 ? … : null` (`:3694`). The backend endpoint *would* walk children (`QuickReviewAdaptivePracticeService.java:333-346`), but the button is never shown on the Goal page.
- **The terminal exam CTA is disabled** ("Take the Board Exam", "Take the Long Exam", "Start Challenge Quiz"). `premiumExamDisabled = !primaryExamItem` (`:3641`), and the helper text reads "Generate a Study Pack for at least one note to start an exam." (`:3846-3849`). For Board Exam, the whole-Review-Set sampling is reachable only by launching from a **Subject Plan** page, where the backend walks up to the root.
- **"Review Due Concepts" is absent** (`dueConceptReviewHref` is null with no items, `:3647-3655`).
- **The "Continue" target is always the first child in display order** ("Open the next {subject plan} in this {goal}."), regardless of that child's progress (`:3728-3734`).
- A curator-facing announcement tip, `assessment-covers-whole-plan` (`:3768-3774`), suggests the plan-level assessment is intended to be whole-plan. This audit found no test rendering a Goal view that checks these buttons. Status: **VERIFIED from code reading; not observed in a browser.** See question I-1.

### F3. Organisation primitives that support multi-note study

- A note can belong to many collections (`UNIQUE (collection_id, note_id)`, `backend/src/main/resources/db/migration/V72__note_collections.sql:13-20`).
- Sections are free-text labels on items. There is no folder concept.
- Library filters (subject, program, tags, collection) and saved filters are the other grouping tools (`frontend/app/library/page.tsx:2298-2467, 1860-1955`).
- The Library tip "Group related notes into a {Study Plan} you can study as one set." appears at 3 or more notes for non-teachers (`frontend/app/library/page.tsx:1541-1545`). It is the only guidance that points learners from "several notes" to "one plan".

## G. Free/Paid and Audience Differences

### G1. Plans: monthly quotas and gates (backend defaults; VERIFIED in config by subagent, spot-checked)

| Monthly allowance | FREE | PLUS | PRO | Source |
|---|---|---|---|---|
| Study Pack generations | 10 | 50 | 100 | `backend/src/main/resources/application.yaml:249-286`; `StudySnapProperties.java:248-385` |
| Challenge Quizzes | 20 | 100 | 200 | `StudySnapProperties.java:195-197` |
| Multi-note Challenge | 2 (max 3 source notes) | 10 | 200 | `:199-202`; `ChallengeQuizService.java:2639-2645` |
| Adaptive Practice | 3 | 10 | 30 | `:203-205` |
| Ask Companion sessions | 0 | 20 | 20 | `:207-209`; `FeatureGateService.java:50` |
| Interview Practice | 0 | 0 | 10 | `:206` |
| Long Exam | 0 | 0 | 12 | `:210` |
| Board Exam | 0 | 0 | 10 (each also uses one Challenge) | `:211`; `ChallengeQuizService.java:311-326` |
| OCR uploads | 20 | 50 | 100 | `application.yaml:267-269` |
| Note generation (AI draft from topic) | 10 | 25 | 100 | subagent reading of `application.yaml` |
| DOCX export (non-teacher) / PDF export / quiz share links | 2 / 2 / 3 | 15 / 15 / 10 | ∞ / ∞ / ∞ | subagent reading |

**Free-vs-paid differences outside quotas (VERIFIED by subagents at the cited lines):**
- **Due-concept timing and per-note "concepts due"** are Plus/Pro only, enforced both server-side (`ConceptHealthService.java:375-378`) and in the UI (`collection-detail-page-client.tsx:1439-1441, 4265-4275`; `private-note-detail-page-client.tsx:1194`). Free learners see readiness percentages and "Needs work" chips, but not review timing.
- **Ask Companion** is Plus/Pro. Free learners see an upgrade nudge on the twice-missed card.
- **Collections themselves have no plan gates.** Creation, adoption and readiness are unlimited on every plan, and adopted Study Packs do not use up Study Pack quota (no gate found in `NoteCollectionService`; no usage call in `copyNote`).
- The terminal plan CTA changes with the plan (G3).
- `WEAK_CONCEPT_DETECTION` is a `Feature` enum value whose gate always returns true (`FeatureGateService.java:42-53`).

### G2. Geography (VERIFIED in code by subagent)

- **Country comes from Cloudflare's `CF-IPCountry` header.** It overwrites the stored `user.countryCode`. A missing header defaults to PH; an unknown country defaults to US (`PricingRegionResolver.java:15-29`; `PricingService.java:149-159`).
- **Regions and prices.** Configured regions are US, PH, GB, EU, AU, CA, SG and IN (`application.yaml:335-540`). The pricing page states "Prices shown for your detected region" (`frontend/components/billing/pricing-plans-section.tsx:217`).
- **Philippines-only items.** A Pro 90-day exam pass is enabled by config only for PH (`application.yaml:365-393`).
- **Config may not match production.** CLAUDE.md records owner-set production price variables (₱99 Plus, ₱149 Pro; Pro yearly and the exam pass hidden), which differ from the code defaults (179/249, pass on). **Production pricing is environment-driven and was not checked.**
- **Geography changes price only.** No country-based hiding of content or features was found outside pricing (grep-based).
- **"International learners" get the same learning product.** The exam hubs and official Review Sets are Philippine licensure exams: ALE, PNLE, LET, CPALE and CELE (`frontend/lib/collection-labels.ts:98-100`; `frontend/app/exam/page.tsx:9`). Catalog programs come from the database and their non-PH coverage is UNKNOWN.

### G3. Profile types

| | STUDENT | BOARD_EXAM ("Exam Reviewer") | TEACHER | PROFESSIONAL | PARENT |
|---|---|---|---|---|---|
| Selectable in onboarding | ✓ | ✓ | ✓ | ✓ | **✗** (enum only; renders as STUDENT) |
| Collection noun | Study Plan | Review Set / "{exam} Review Set" | Lesson Plan | Collection | Collection |
| Exam date asked in onboarding | ✗ | ✓ optional | ✗ | ✗ | — |
| Dashboard emphasis | Continue spotlight, Weak Concepts, Recent Notes, plans, community notes | Exam countdown + pacing, "Start Board Exam", Weak Areas, Adaptive Practice, weekly activity | Teaching material, export, generated quizzes | As STUDENT, plus Interview Practice card | As STUDENT |
| Board Exam mode | hidden ("Switch your profile in Settings…") | ✓ (Pro) | hidden | hidden | hidden |
| Long Exam tile | ✓ (Pro) | **hidden** | hidden | "Full Practice Exam" (Pro) | ✓ (Pro) |
| Interview Practice | ✗ | ✗ | ✗ | ✓ (Pro) | ✗ |
| Plan terminal CTA, FREE/PLUS | "Start Challenge Quiz" | "Start Challenge Quiz" | "Build Exam" | "Start Challenge Quiz" | "Start Challenge Quiz" |
| Plan terminal CTA, PRO | "Take the Long Exam" | "Take the Board Exam" | "Build Exam" | "Start Interview Practice" | "Start Challenge Quiz" (`exam-mode-visibility.ts:88-90`) |
| Flashcards / Memorization | ✓ | ✓ | **blocked** | ✓ | ✓ |
| Quick Review → Quiz tab lock | applies | applies | bypassed | applies | applies |
| Teacher tools (Generate Quiz, Quiz Preview, share links, DOCX versions, Exam Builder) | ✗ | ✗ | ✓ | ✗ | ✗ |

Evidence: `frontend/lib/exam-mode-visibility.ts:22-92`; `frontend/lib/collection-labels.ts:45-141`; `frontend/app/dashboard/page.tsx:120-125, 873-1084`; `frontend/lib/onboarding-v2.ts:23-48`; `MemorizationCardService.java:79-85`.

**Backend enforcement differs from UI visibility.** Board Exam, Long Exam and Interview Practice are hidden by **profile** in the UI, but the backend gates them by **plan** only. No profile check was found in those services (`InterviewPracticeService.java:115`; `LongExamService.java:166`). Source: subagent reading.

### G4. New vs returning learners (VERIFIED in code by subagent)

| | New learner | Returning learner |
|---|---|---|
| Dashboard extras | Goal prompt, one-time welcome card, first-study modal, empty state (STUDENT/PROFESSIONAL) | Continue spotlight, Today's Focus (if concepts are due), Weak Concepts data, primary plan hero, tips |
| Empty state | **STUDENT/PROFESSIONAL:** "Start studying smarter" with "Import files", "Create a note" and "Or start from a ready-made {study plan} instead". **BOARD_EXAM: never shown** (its "Start your exam prep" copy is unreachable). **TEACHER:** "Start your teaching workspace" | — |

- **First-study modal.** Shown when the learner owns zero Study Packs (`frontend/lib/first-study-onboarding.ts:18-20`; `AuthService.java:655`). Adoption copies Study Packs into the learner's ownership (`NoteService.java:446`), so **INFERRED:** a learner who adopted a set in onboarding will not see it.
- **Recommended-plan section.** Hidden for STUDENT/PROFESSIONAL with zero notes (`suppressPointerWhenNoPrimary`, `app/dashboard/page.tsx:937`).

### G5. Educators

- Teachers (and ADMIN) are **curators** on note-authoring paths once onboarded. They can set catalog programs, Domain Context and Authored Depth (`CuratorAuthoringPredicate.java:16-21`; `note-editor-form.tsx:480-541`).
- The teacher note page swaps practice buttons for "Generate Quiz" / "View Quiz" (`private-note-detail-page-client.tsx:2971-3011`).
- Shared quiz links let students without accounts take a teacher's quiz, and nothing is saved (`/quiz/[token]`).
- **No class or roster entity was found.** A grep for `class Classroom|Roster|ClassSection|Enrollment` in `backend/src/main/java` returned nothing. The closest relationship model is "Learning connections" (linked learners and supporters).

## H. Evidence Gaps

| Gap | Why it could not be verified | What would close it |
|---|---|---|
| Actual rendered UI: layout, copy truncation, mobile behaviour, what is above the fold | No browser was available; every UI statement is reconstructed from code | Browser walkthrough with synthetic accounts per profile × plan |
| Goal-view (Review Set / Year page) plan actions being inert (F2) | Code reading only; no test renders a Goal view and asserts these buttons | Open an adopted multi-subject Review Set as a test account |
| Production OCR state (`OCR_ENABLED`, `OCR_PROVIDER`) | Environment variables are not in the repo; the prod profile default `provider: google` matches no bean name (`google-vision`) per subagent reading | Owner reads the Render environment |
| Production pricing and region values | Owner-set environment variables override the `application.yaml` defaults | Owner reads the Render environment |
| Which official Review Sets / Study Plans / degree Years are published, with how many ready notes | Production database not queried (read-only queries were out of scope for this audit) | Read-only catalog query by the owner, or an authorized read |
| Public Library size and program coverage; non-PH coverage | Same | Same |
| Whether learners use the flows (onboarding branch choice, adoption rate, plan usage, resume clicks, email click-through) | Analytics not read (CLAUDE.md also notes public analytics are ~97% automated traffic) | Product analytics / admin funnel (`frontend/app/admin/funnel`) read by the owner |
| Quality of generated content (summaries, questions, explanations, Companion answers) | Requires LLM output inspection | Content review |
| Whether retention emails are actually sent in production (scheduler flags, email provider config) | Environment-dependent | Owner reads config and email logs |
| Interview Practice collection scope; which modes generate Enumeration questions | Not traced by this audit | Targeted code read |
| Board Exam / Long Exam / Interview Practice backend profile enforcement | Subagent found plan-only gates; not independently re-read | Targeted code read |
| `/feedback` route entry | No inbound link found; may be reached by email | Grep email templates |
| Freshness of `origin/main` | No `git fetch` allowed | `git fetch` then re-run the diff |
| Learner comprehension of the five collection nouns, the readiness %, and "due" | Requires learner testing | Usability sessions |

## I. Questions for Product Owner Review

These are limited to questions needed to understand current behaviour or to resolve contradictory evidence.

1. **Goal-view plan actions (F2).** On a multi-subject Review Set or a degree Year page, is the absence of "Practice Weak Areas Across This Plan" and the disabled terminal exam ("Generate a Study Pack for at least one note to start an exam.") what learners see today? The code says yes. The curator announcement `assessment-covers-whole-plan` and the backend's whole-plan sampling suggest the plan-wide actions are meant to be reachable there.
2. **OCR in production.** The brief says OCR is disabled. The code default is enabled (`application.yaml:205`), and the prod profile's provider default may not match any bean. What are the production values of `OCR_ENABLED` and `OCR_PROVIDER`? The upload UI still lists image formats.
3. **Which screen is the "Study Journey"?** The audit brief treats Study Journeys as a learner-facing entry point, distinct from Study Plans and Review Sets. The shipped code has no Study Journey surface or label. The nearest match is a two-level collection (a degree "Year" Goal with term-grouped Subject Plans), which a learner sees as a "Study Plan" (STUDENT) or a "Review Set" (BOARD_EXAM). Which screen does the Product Owner mean by "Study Journey", so the next phase evaluates the right surface?
4. **Today's Focus.** Is it intended that the dashboard renders only the `DUE_CONCEPTS_REVIEW` type of the six the backend computes (`app/dashboard/page.tsx:867`)? This makes `/study` effectively unreachable.
5. **Resume for BOARD_EXAM.** Is it intended that BOARD_EXAM learners get no "Continue Studying" resume spotlight, and that their "Start Board Exam" card routes to the exam screen even when an in-progress Quick Review exists?
6. **Readiness definition.** Is "mastered = answered correctly within the last 3 days" the intended meaning of the readiness % shown on Review Sets and in exam countdowns? Separately, "due" counts never-answered concepts on the dashboard but not on Progress.
7. **Streaks.** `getStudyEngagement` and `StudyConsistencyCard` exist but are not rendered for the learner, only for linked supporters. Were they intentionally withdrawn from the learner dashboard?
8. **Shared quiz CTA.** On `/quiz/[token]`, the CTA says "Save your score…", but the score is not saved and nothing is carried through signup. Is that the intended current behaviour?
9. **Note content lock.** The two screens contradict each other:
   - The note page says "Note content cannot be edited after generating a Study Pack…" and "Generating locks this note to preserve its Study Pack. Need changes later? Use Make a Copy." (`private-note-detail-page-client.tsx:2915-2916, 2932`).
   - The `/notes/[id]/edit` route sets `disableContentEditing={false}` and says "You can edit the source note, then regenerate the Study Pack from the note detail page." (`note-editor-page-client.tsx:1266, 1413`). Both were read directly.
   - The backend blocks edits only while a note is `GENERATING` (subagent reading).

   Which statement describes intended current behaviour? It is also UNKNOWN whether any UI link leads to `/notes/[id]/edit` once a pack exists.
10. **`EXAM_MODES.md` vs code.** The subagent found at least eight contradictions. Examples: a `BOARD_EXAM` session mode is documented but does not exist in the enum; "Schedule re-take" is documented but absent; Long Exam is documented as visible to BOARD_EXAM profiles but is hidden; the Challenge setup still says "10 minutes" while the code uses 90 s/question. Which source should the next phase treat as authoritative?

## J. Evidence Index

Paths are relative to the repository root. `B/` = `backend/src/main/java/com/studysnap/backend/`. Line numbers refer to `ef399dd0`, which is identical to `origin/main` `a928029b` for these files.

### J1. Routes (frontend `app/`)

| Area | Routes |
|---|---|
| Marketing / public | `/` (`frontend/app/page.tsx`), `/how-it-works`, `/pricing`, `/demo`, `/demo/quick-review`, `/learn`, `/learn/[slug]`, `/exam`, `/exam/[slug]`, `/explore`, `/public/library`, `/public/library/[subject]`, `/public/library/[subject]/[slug]`, `/public/creator/[username]`, `/public/profile/[userId]`, `/quiz/[token]`, `/p/[token]` (unlinked), `/library/public` and `/notes/public/[id]` and `/public/notes/[id]` (redirects) |
| Auth / onboarding | `/auth`, `/login`, `/signup`, `/verify-email`, `/forgot-password`, `/reset-password`, `/onboarding` |
| Core app | `/dashboard`, `/library`, `/notes` (redirects to the Public Library), `/notes/new`, `/notes/import`, `/notes/[id]`, `/notes/[id]/edit`, `/study-packs/[id]` (same component as the note page), `/collections`, `/collections/[id]`, `/collections/[id]/builder`, `/collections/published`, `/progress`, `/profile`, `/settings`, `/help`, `/linked-learners`, `/impact`, `/study` (effectively unlinked) |
| Activities | `/study-packs/[id]/quick-review`, `/study-packs/[id]/challenge-quiz` (mode selection, Challenge, Board Exam), `/study-packs/[id]/adaptive-practice`, `/adaptive-practice/sessions/[id]`, `/notes/[id]/long-exam`, `/notes/[id]/interview-practice`, `/notes/[id]/flashcards`, `/notes/[id]/memorization`, `/notes/[id]/sessions/[sessionId]`, `/notes/[id]/quiz` (teacher preview); `/notes/[id]/{quick-review,challenge-quiz,adaptive-practice}` re-export the study-pack routes |
| Multi-note / teacher | `/library/combined-quiz`, `/library/combined-quiz/[id]`, `/library/combined-quizzes`, `/library/exam-builder`, `/library/bulk-generate` |

### J2. Key frontend modules

- **Terminology and visibility:**
  - `frontend/lib/collection-labels.ts:30-178` (nouns per profile, terminal action)
  - `frontend/lib/collection-terms.ts` (term grouping for Year pages)
  - `frontend/lib/exam-mode-visibility.ts:22-92` (mode visibility, plan CTA)
- **Auth and routing:** `frontend/lib/auth.ts:180-265`, `frontend/lib/route-guards.ts:29-61`, `frontend/components/app-shell.tsx:53-62, 192-198, 381-411, 479-498`, `frontend/components/mobile-bottom-tab-bar.tsx:36-41`, `frontend/components/navbar.tsx:11-23`
- **Onboarding:** `frontend/app/onboarding/page.tsx` (steps at `:117-126`, ready-made branch `:1181-1272, 1686-1890`, completion `:2134-2197`), `frontend/lib/onboarding-v2.ts:23-321`
- **Dashboard:**
  - `frontend/app/dashboard/page.tsx:120-125, 151-175, 669-712, 776-1084, 1095-1132`
  - `dashboard-primary-collection-hero.tsx:18-98`
  - `dashboard-study-plan-section.tsx:184-483`
  - `dashboard-empty.tsx:29-93`
  - `continue-spotlight.tsx:60-212`
  - `today-focus-card.tsx:16-40`
  - `study-consistency-card.tsx` (unused)
  - `frontend/components/dashboard/goal-prompt-banner.tsx:37-189`
- **Collections:**
  - `frontend/app/collections/[id]/collection-detail-page-client.tsx`:
    - views: `:3080, 3916-3990, 4138-4425`
    - actions: `:3630-3856`
    - status: `:1415-1512`
    - tips: `:3750-3774`
  - `frontend/app/collections/collections-page-client.tsx:36-44, 166, 270-374`
  - `frontend/app/collections/published/published-plans-page-client.tsx:71-151`
  - `frontend/components/collections/ask-companion-panel.tsx:41, 176`
  - `frontend/components/study-plan/public-study-plan-card.tsx:79-83, 267-269`
  - `frontend/components/exam-hub/exam-hub-official-review-sets.tsx:129-161`
- **Notes:**
  - `frontend/components/notes/private-note-detail-page-client.tsx` (actions `:2591-2688, 2971-3060`; tabs and lock `:3039-3041, 3112-3264`; concepts `:3126-3215`; tips `:154-159, 2930-2939, 3353-3356`)
  - `frontend/components/notes/note-editor-form.tsx:374-949`
  - `frontend/components/notes/note-editor-page-client.tsx:516-571, 1266, 1413`
  - `frontend/components/notes/bulk-import-page-client.tsx:26-343`
  - `frontend/components/notes/ocr-disabled-notice.tsx:9-74`
  - `frontend/components/notes/note-detail-tabs.tsx:12-15`
- **Activities:**
  - `frontend/app/study-packs/[id]/quick-review/page.tsx:745-1595`
  - `frontend/app/study-packs/[id]/challenge-quiz/page.tsx` (mode selection `:2516-2724`; resume `:2555-2575`; results `:3304-3722`)
  - `frontend/app/study-packs/[id]/adaptive-practice/page.tsx:937-1211`
  - `frontend/app/notes/[id]/long-exam/page.tsx:1027-1436`
  - `frontend/app/notes/[id]/interview-practice/page.tsx:154-650`
  - `frontend/components/notes/flashcards-page-client.tsx:64-256`
  - `frontend/components/notes/memorization-page-client.tsx:34-376`
  - `frontend/components/study-pack/companion-result-bridge-card.tsx:16-29`
  - `frontend/components/study-pack/twice-missed-ask-companion-card.tsx:58-80`
- **Guidance and progress:**
  - `frontend/lib/guidance-engine.ts:10-15`, `frontend/lib/guidance.ts:1-22`
  - `frontend/components/readiness/readiness-summary.tsx:8-256`
  - `frontend/app/progress/` (`progress-report-client.tsx:54-223`)
  - `frontend/components/help/progress-focus-guide.tsx:23-208`
  - `frontend/app/help/page.tsx:38-152`
- **Sharing:** `frontend/app/quiz/[token]/page.tsx:244-441`, `frontend/app/p/[token]/page.tsx:137-178`, `frontend/lib/api.ts:4155` (`createStudyPackShareLink`, no caller), `frontend/lib/api.ts:5008` (`getStudyEngagement`, no caller)

### J3. Key backend sources

- **Collections:**
  - `B/entity/NoteCollectionEntity.java:31-98`, `B/entity/NoteCollectionItemEntity.java:24-47`
  - `B/service/NoteCollectionService.java`:
    - rules: `:137-159`
    - readiness and goal: `:378-514`
    - pacing: `:619-759`
    - adoption: `:1147-1185, 1994-2005, 2142-2236`
    - source updates: `:1412-1416, 2623-2662`
  - `B/service/CollectionExamGoalResolver.java:21-48`, `B/controller/NoteCollectionController.java:103-113, 260-261`
- **Notes and copying:** `B/service/NoteService.java:188-213, 349-467, 1406-1455`, `B/service/NoteTextExtractionService.java:61-332`, `B/exception/OcrDisabledException.java:8-10`, `B/service/CuratorAuthoringPredicate.java:16-21`
- **Sessions and modes:**
  - `B/entity/QuickReviewSessionMode.java:3-8`
  - `B/service/QuickReviewSessionService.java:105-116, 459-463`
  - `B/service/ChallengeQuizService.java:176, 199-211, 311-326, 2446-2645` (Board Exam root walk `:2530-2550`)
  - `B/service/QuickReviewAdaptivePracticeService.java:108, 293-405`
  - `B/service/LongExamService.java`, `B/service/PlanSourcedExamVerifier.java:61-77`
  - `B/service/InterviewPracticeService.java`
  - `B/service/MemorizationCardService.java:27-136`
  - `B/service/CombinedQuizService.java:41-180`
  - `B/service/QuizSessionHistoryService.java:53-99`
- **Guidance and progress:**
  - `B/service/PostSessionNextStepService.java:177-454`
  - `B/service/DashboardService.java:105-336, 571-885`
  - `B/service/ConceptHealthService.java:32-33, 211-229, 352-384`, `B/entity/ConceptHealthEntity.java:15-45`
  - `B/service/ProgressReportService.java:249-306, 523-619`
  - `B/service/RetentionService.java`, `B/service/RetentionEmailScheduler.java`
  - `B/entity/NotificationType.java:7-13`
  - `B/service/UserExamGoalService.java`
  - `B/service/AskCompanionService.java:64-205`
- **Entitlements and pricing:**
  - `B/service/FeatureGateService.java:42-57`
  - `B/config/StudySnapProperties.java:113, 195-211, 248-393`
  - `backend/src/main/resources/application.yaml:204-217, 249-286, 317-326, 335-540`
  - `backend/src/main/resources/application-prod.yaml:13-14`
  - `B/service/PricingRegionResolver.java:15-29`, `B/service/PricingService.java:149-159`
  - `B/entity/UserUsageEntity.java:38-75`

### J4. Documentation consulted (used to locate code only; code was treated as authoritative)

`CLAUDE.md` (deploy state, version); `docs/playbooks/study-journey-playbook.md` (the Study Journey definition); `docs/architecture/ADR-003-curriculum-placement-and-hierarchy-depth.md`; `docs/features/ocr-pipeline.md:22-28`; `docs/product/EXAM_MODES.md` (compared against code, see I-10).

### J5. Verification log for the most important claims

The following were read directly in this session rather than taken from subagent reports:
- the ref and diff
- `frontend/lib/collection-labels.ts` in full
- the absence of `journey` in code
- `frontend/lib/auth.ts:180-265`
- dashboard `page.tsx:867` (Today's Focus condition) and the single `/study` inbound link
- Goal-view `items` source and the action gates (`collection-detail-page-client.tsx:3072, 3156, 3630-3735, 3825-3856, 3916-3990`)
- backend constants `NoteCollectionService.java:137-145`
- `NoteService.java:345-468` (copy and adoption semantics)
- `NoteCollectionService.java:370-375` (detail endpoint returns own items only) and the Goal-view test fixtures with `items: []`
- `TodayFocusCard` used only by the dashboard (grep across `frontend/`)
- `ChallengeQuizService.java:2515-2559` (Board Exam root walk)
- `QuickReviewSessionMode.java`
- `ConceptHealthService.java:32, 352-384`
- the note-page action buttons `private-note-detail-page-client.tsx:3010-3060`
- the absence of `StudyConsistencyCard` / `getStudyEngagement` usage
- the OCR config lines in `application.yaml` and `application-prod.yaml`
- `CombinedQuizService.java:38-180`
- `exam-mode-visibility.ts:22-92`
- the note content-lock strings
- `frontend/app/exam/page.tsx:9`

Everything else marked V(s) rests on research-subagent reading at the cited lines.
