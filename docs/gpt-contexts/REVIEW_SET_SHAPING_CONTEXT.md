# Review Set shaping — module

> **Added 2026-11-07, corrected 2026-11-11:** the "Study Journeys (degree Years)" section below, and the pointer to the playbook and the GPT Note Strategist context. Nothing else in this module changed.
> Last updated: v0.164.0 - 2026-09-30 (Released). **`v0.164.0` ratified `Computing` as a 13th Domain Context value** — see the "Domain Context — the closed vocabulary" section below for the two-test operative rule. This directly changes your fixed list: `COMPUTING` is now legal to emit. --- PRIOR (v0.148.0): - 2026-09-15 (Released). **`v0.148.0` closed the Nursing and Accountancy legs of the "unset note loses computation guidance" defect below** — `"nursing"` and `"accountancy"` are now literal `QUANTITATIVE_KEYWORDS` entries, so an unset Nursing or Accountancy note's program name now matches the keyword scan directly on its next regeneration (not retroactively). The Architecture leg (73 notes) is untouched and still open. See the corrected "MEASURED 2026-09-05" section below for the full before/after. --- PRIOR (v0.133.0): - 2026-09-08 (Released). **⚠️ THE LET CATALOG CHANGED — THIS DIRECTLY CHANGES YOUR INPUT.** `V142` seeds the `Education` program family with EIGHT members, ALL tagged `exam_goal_slug = 'let'`: `Education`, `Special Needs Education`, `Elementary Education`, `Secondary Education`, `Early Childhood Education`, `Technical-Vocational Teacher Education`, `Physical Education`, `Teacher Certification`. Before this, exactly ONE carried the LET slug. **So Q4 (the ready-to-add pool) and Q6 (the exact catalog program names) of `docs/curriculum/review-set-reshape-read.sql` return MORE ROWS than they did before `v0.133.0` — re-run the read; do not reuse a pre-`v0.133.0` result set.** **⚠️ `Special Needs Education – Generalist` NO LONGER EXISTS UNDER THAT NAME** — it was renamed to `Special Needs Education` keeping its `id`, so use the new name in any TSV you emit. **⚠️ `Teacher Certification` is the canonical name for the non-education-graduate LET route — do NOT emit `Professional Education`, which already exists both as a `DomainContext` value and as a Subject, and do NOT emit credential abbreviations (BEEd, BSEd, BPEd, CPE) as program names.** --- PRIOR (v0.132.0): - 2026-09-08 (Released). Rule 5 (the publication boundary) and the
> adopter-update note below it are new in this release.

**Paste with `GPT_CONTEXT.md` when the task is designing or rebuilding a Review Set** (a board-exam
curriculum such as the CE, ALE, LET, CPALE or PNLE review). Not needed for other work.

> **⚠️ CURATION RULE (L3, interim; owner rulings 2026-12-15). Read before proposing any change to a
> published set.** For a published Subject Plan or Official Review Set with adopters, never propose:
> deleting, unpublishing or detaching it; delete-and-recreate; splitting or merging Subjects; moving a
> note from one published Subject to another; or deleting a shared source note. "Rebuilding a Review
> Set" in this module means reshaping it in place by these rules, never tearing it down. **Allowed:**
> adding notes or Subjects; non-structural edits such as a note's content or metadata; renaming a
> Subject while keeping its identity; reordering where the update behaviour is understood; and
> removing a note's **placement** from a Subject, provided adopters' copies stay intact. **Removing a
> placement is not deleting the note:** learners who adopted the set keep their copy and their
> history. **Putting an existing note under a different published Subject is a move.** Emit no
> such row. If a note seems to belong elsewhere, or a subject seems to need splitting, merging or
> replacing, **do not propose it as a change**; record it as an intended change for the owner. Do the
> same for removing a note that would stay in another Subject of the same set (this needs a separate
> safety review). An exceptional retirement needs the owner's separate authorization. *Evidence:*
> 74 of 136 learner copies across ALE, LET and CPALE point to deleted subjects; the owner confirmed
> delete-and-recreate curation as the cause. **Remove or rewrite this rule once the app blocks the
> deletion.**

---

## What a Review Set is, structurally

```
Review Set              root collection          "🏛️ ALE Comprehensive Review"
  └── Subject Plan      child collection         "🏛️ History and Theory of Architecture"
        └── Section     a label on each note      "Ancient Architecture"
              └── Note  the canonical note        "Greek Architecture"
```

Four rules that constrain any proposal:

1. **Membership is a join, not a copy.** One canonical note can sit in several Review Sets at once.
   **Propose reuse, never a program-specific duplicate of shared knowledge.**
2. **A section cannot be empty.** Sections are derived from a label carried by each note, so a
   section exists only because notes are in it. Every section you propose needs at least one note.
3. **Section ≠ Subject.** The section is curriculum placement inside one Review Set. The Subject is
   permanent metadata that travels with the note everywhere. A note in the "Ancient Architecture"
   section keeps `Subject: History of Architecture`. **Never invent a Subject just to mirror a plan
   or section name.**
4. **Bulk Generate batches by Subject**, applying one Subject and one Domain Context to the whole
   batch. So the Subject you assign decides how the note is later generated, in groups.
5. **Adding curriculum is not publishing it (`v0.132.0`).** Notes and Subject Plans you add to an
   already-public Review Set are created **unpublished**: invisible to the public catalog, to new
   adopters, and to the update offered to existing adopters, until the curator presses **Publish
   update** on the Review Set's own page. **So a reshape can be built over several sittings without
   anyone seeing a half-finished subject** — which is what makes a large one safe to do
   incrementally. **⚠️ Hiding covers ADDITIONS ONLY: a note you REMOVE, or a section you rename or
   reorder, changes what people see immediately.** Sequence accordingly — add first, and leave
   removals and renames until close to when you publish. **⚠️ This sequencing advice never licenses
   removing, splitting, merging or re-creating a published Subject Plan that has adopters, or moving
   a note between its Subjects. It covers removing a single note's placement only within the
   curation rule (L3) at the top of this module.**
   **⚠️ The Publish control is NOT in the Builder**, which is where you will actually be adding
   notes; it lives on the Review Set's root page, so work can sit unpublished with nothing prompting
   you.

**How an existing adopter receives your work.** Publishing makes an update **available**, never
forced: the learner sees *"Official Review Set updates available"* on their own copy and chooses to
apply it. **Applying is additive-only — new notes and new Subject Plans arrive; moves, renames and
removals are reported to them but never applied** — and their own added notes and progress are kept.
**So an adopter's copy DRIFTS from your source over time, by design.** Do not propose a reshape that
depends on every adopter ending up with an identical set.

## The four metadata axes

| Axis | Question | Notes |
|---|---|---|
| **Title** | what knowledge does this note contain | knowledge-first; never name the program, review set or curriculum container. "Highway Drainage Systems", not "Drainage Systems in Civil Engineering". Keep a disciplinary qualifier only when it *defines* the knowledge ("Nursing Management of Acute Asthma") |
| **Subject** | which academic subject shelves it | permanent, travels with the note |
| **Domain Context** | which authoring tradition calibrates AI generation | single-valued, generation-only, closed vocabulary — see below |
| **Applicable Programs** | which programs can discover it | many-to-many, discovery-only, never reaches a prompt |

**Authored Depth** (how deep) is a fifth field and is usually uniform across a board-review set.

## Domain Context — the closed vocabulary

Only these thirteen values exist. **Adding one is an architecture decision, not a curation call —
do not propose a new value.**

`ENGINEERING_MATHEMATICS` · `ENGINEERING_SCIENCES` · `CIVIL_ENGINEERING` ·
`PROFESSIONAL_PRACTICE_AND_REGULATION` · `GENERAL_EDUCATION` · `PROFESSIONAL_EDUCATION` ·
`NURSING` · `ACCOUNTANCY` · `ARCHITECTURAL_DESIGN` · `ARCHITECTURAL_HISTORY_AND_THEORY` ·
`PLANNING_AND_SITE_DEVELOPMENT` · `BASIC_MEDICAL_SCIENCES` · `COMPUTING`

**⚠️ Three were added in `v0.111.0`** to close a real gap: 132 of 364 ALE rows had no honest
value under the previous eight, and 8 notes carrying two programs could not be generated at all.

**⚠️ `COMPUTING` was added in `v0.164.0`, `quantitative = false`.** This is the closed vocabulary's
one value with its own two-test operative rule, not just a boundary paragraph — apply both tests to
every candidate note, in order:

1. **Knowledge-domain test.** Is computation, information, algorithms, software, or computational
   systems themselves the object of study? No → not `COMPUTING`; use the honest existing Domain
   Context or the program-name fallback.
2. **Canonical-treatment / sibling test.** Could this exact canonical note, unchanged in framing,
   depth, and explanation, legitimately serve at least one sibling computing program (Computer
   Science, Information Technology, Information Systems, Software Engineering)? Yes → `COMPUTING`.
   No → specialization: Domain Context stays NULL, program-name fallback applies.

**Binding constraint: multi-program tagging alone must never imply `COMPUTING`, and Subject-Plan
membership never determines Domain Context.** Decide per note, always. `COMPUTING` is **not**:
another name for Computer Science; a marker for every note in a BSCS curriculum; a generic
"technical" context; assigned merely because several computing programs are tagged; or a
replacement for General Education, Engineering Mathematics, Engineering Sciences, or
single-program specialization. CS-specific formalism (automata and formal languages, theory of
computation, computability) fails the sibling test and stays `Applicable Programs: Computer
Science` / `Domain Context: NULL`. **The binding negative case: Precalculus is a BSCS Year 1
prerequisite but is NOT `COMPUTING`** — it is classified by its own authoring tradition (pure
mathematics), never by who is about to read it.

**⚠️ `BASIC_MEDICAL_SCIENCES` was added in `v0.145.0`, `quantitative = false`.** Boundary test: does a
professional role appear in the knowledge itself, or only in who is reading it? Role in the knowledge
(medication administration rights, nursing assessment and monitoring duties, prioritization, nursing
documentation) → `NURSING`. Role only in the audience (drug action and therapeutic mechanisms,
pharmacokinetics and pharmacodynamics, drug classes, disease mechanisms and pathophysiology, normal
physiology, shared laboratory or diagnostic parameters) → `BASIC_MEDICAL_SCIENCES`. Licensure, codes,
ethics and professional regulation → `PROFESSIONAL_PRACTICE_AND_REGULATION`, not here. Its initial
population (6 mechanism-framed multi-program Pharmacology notes) is named in
`docs/claude-plans/done/domain-context-biomedical-business-calibration-stage2.md` §A11 — classify those by
reading their content, never their title.

**⚠️ MEASURED 2026-09-05 — READ THIS BEFORE RECOMMENDING `(unset)` ANYWHERE. Leaving a note unset is
NOT a neutral act, and the cost has already been paid at scale.**

- **Classification is driven by the GENERATION GATE, not by curator judgement.** Every note with 2+
  programs is classified because the server forces it; **699 of 809 single-program notes are NOT** —
  they silently fall through to the program *name* as the authoring domain.
- **As measured 2026-09-05, 239 curator notes generated with NO computation guidance** — **Nursing 106,
  Architecture 73, Accountancy 60** — because their program name contained no quantitative keyword and
  they were unset. **⚠️ `v0.148.0` closed the Nursing and Accountancy legs of this specifically**:
  `"nursing"` and `"accountancy"` are now literal `QUANTITATIVE_KEYWORDS` entries (added to fix an
  unrelated regression in that release's own keyword-anchoring work), so an unset Nursing or Accountancy
  note's program name now matches the keyword scan directly. **This is still not retroactive** — Study
  Packs never auto-regenerate, so the 166 notes measured here keep their existing content until each is
  individually regenerated. **Architecture's 73 remain open**: no `architecture`/`architectural` keyword
  was added, so an unset Architecture note is still exactly the gap this section describes.
- **Civil Engineering is the control: 62/62 pass for free**, purely because `engineering` is a keyword.
  That is the whole defect in one comparison — coverage tracks the program's NAME, not its content.
- **⚠️ `Accountancy` was the trap case — now fixed at the keyword level, not the flag level.**
  `ACCOUNTANCY` declares `quantitative = true`, but that flag is still **never reached on an unset
  note** (unchanged: the declared-domain short-circuit only fires on a *classified* note). Before
  `v0.148.0` the keyword scan did not rescue it either — the keyword was `accounting`, and `accountancy`
  does not contain `accounting`. **As of `v0.148.0`, `accountancy` is its own keyword**, so an unset
  Accountancy note's program name now matches directly; the residual reason to classify rather than
  leave `(unset)` is the still-unreached `quantitative = true` declaration itself, which also drives the
  Domain Context sheet's aggregation and other declared-domain behavior, not just this one flag.
- **So for Architecture subjects, `(unset)` is still the WORST option**, not the safe one — classify
  them. Nursing and Accountancy notes now regenerate with computation guidance from the keyword scan
  alone, but remain worth classifying for every OTHER reason a declared Domain Context matters (curation
  intent, Domain Context sheet aggregation, the two hard Domain Context rules above).

**⚠️ The honest-unset rule still stands and is not weakened by any of the above** — a forced wrong value
is worse than an honest gap. What changes is that you must now say *out loud* what an unset costs on a
computational subject, rather than treating unset as cost-free.

Choosing one — ADR-001's rule is **the coarsest label under which the note's treatment is
identical**, with a binary test: *would a student in a sibling program be served by this exact
note, unchanged?* Yes → the shared value. No → the program-specific one.

- Shared engineering principles → `ENGINEERING_SCIENCES`
- Computational method, including engineering economics and cost → `ENGINEERING_MATHEMATICS`
- Codes, law, ethics, contracts, licensure, safety → `PROFESSIONAL_PRACTICE_AND_REGULATION`
- Material genuinely specific to one program that has a value → that value
- Design process and human factors — architectural programming, space planning and circulation,
  anthropometrics, ergonomics, universal design, concept development → `ARCHITECTURAL_DESIGN`
- Chronological or stylistic treatment — history of architecture, Philippine architecture,
  architectural theory and criticism, heritage conservation → `ARCHITECTURAL_HISTORY_AND_THEORY`
- Site- and district-scale planning — site selection and analysis, topography, solar and wind
  siting, land use and zoning, parking provision, urban planning, landscape architecture →
  `PLANNING_AND_SITE_DEVELOPMENT`
  **⚠️ These three are NOT a licence to move existing engineering material.** Bioclimatic design,
  passive cooling, drainage, building services and construction materials stay
  `ENGINEERING_SCIENCES`, which is quantitative; the three new values are not, so misrouting a
  computational note into them SILENTLY REMOVES its computation guidance.
- **No honest fit → leave it unset**, which falls back to the program name. An honest unset is a
  findable backlog marker; a forced value is a decision that only looks made.
  **⚠️ Do NOT assume any particular program is expected to come back unset.** An earlier version
  of this line named Architecture as deliberately having no Domain Context, and that instruction
  produced 215 `(unset)` rows in the ALE plan — the strategist reproducing a pre-committed answer
  rather than assessing each note. **⚠️ That residue is now 88 rows, not 215** (~127 were classified
  after `v0.111.0`), and a 2026-09-05 audit expects the targeted pass to take it to **0-3**. That pre-empts the exact question
  `[CHECKPOINT — due 2026-09-28]` exists to ask. Apply the rules above per note and let the
  distribution fall where it falls.
  **⚠️ Building services — plumbing, HVAC, electrical distribution, lighting, acoustics, fire
  protection, vertical transportation — and construction materials, testing and management are
  `ENGINEERING_SCIENCES`, not unset.** They are shared engineering knowledge, and the value is
  quantitative, which switches on computation guidance those subjects need.

**Two hard constraints:**

- ⚠️ **Unset is illegal on a note with two or more Applicable Programs.** The server rejects it.
  If a note is shared across programs, it must carry a Domain Context.
- ⚠️ **Unset means no computation guidance** unless the program name happens to contain a
  quantitative keyword (`engineering`, `mechanics`, `math`, `physics`, `chemistry`…). For a
  computational subject that is a real loss — say so when you recommend unset.

## Study Journeys (degree Years) — added 2026-11-07

A **Study Journey** is the curriculum-based sibling of a Review Set: a degree Year such as BS Computer Science, BS Information Technology or BS Information Systems, Year 1. It uses the **same Note, same metadata axes and same TSV contract** as a Review Set, with these differences (ADR-003, and the BSCS, BSIT and BSIS builds):

- **Two collection levels:** the Year root, then Subject Plans (one per academic course). **Sections are membership labels** on Notes, not collections. **Academic Term** (for example First Semester) is Subject Plan metadata: set it on all plans or none, and it **freezes at publication**. Emit the `academic_term` column in the TSV.
- **Convention in production:** the root carries the program and `COLLEGE`; each plan carries the root's program, no level, a term and no study hours.
- **Sibling programs share a core.** BSCS, BSIT and BSIS reuse the same General Education, Introduction to Computing and programming plans. A sibling journey should inherit those Notes and research only what is specific to its program.
- **An id manifest, not just titles.** Reuse is by Note id (title-matching copies exist). Each row in the manifest carries `reuse_flag` and `reuse_trigger` for any new Note that could be reused elsewhere; flags are recorded, not reviewed.
- **Missing Notes are generated by NoteLib, not hand-authored** (corrected 2026-11-11). The workbook the owner approves is the only artifact between your proposal and generation. For every proposed **New** Note, give a title that fixes its scope and, after the TSV block, an **objectives block** (`note_title<TAB>objectives`, one to three concise objectives). The generator has no scope field today and emits a short fixed-structure Note, so flag any Note whose correctness depends on a scope its title cannot carry.
- **Process, roles and review cadence:** `docs/playbooks/study-journey-playbook.md`. Your standing context as the GPT Note Strategist: `docs/agents/gpt/NoteLib Note Strategist.md`.

## Costs you must weigh

There is **one curator**. Authoring is the binding constraint, and generation is metered — roughly
100 notes per month. So a 240-note plan is a multi-month commitment, and **reuse is worth far more
than new material**. Always order recommendations cheapest first:

1. **Tag-only** — a note exists and is right, but isn't marked applicable to this program
2. **Place existing** — exists and is tagged, just not in this Review Set
3. **Author new** — the expensive path

## ⚠️ Applicable-Programs pools are OVER-INCLUSIVE — filtering is part of your job

Program tags were partly produced by an authoring surface that defaulted the program from the
curator's own profile. One such default wrongly tagged 106 notes and had to be undone. So when you
are handed "notes already tagged for program X", **do not treat that as a list to add**. Split it:

- **(a) belongs in this review set**
- **(b) legitimately applicable to the program, but out of scope for a board-exam review** — a note
  can apply to a program without belonging in its licensure reviewer
- **(c) mis-tagged; recommend removing the program tag** — this is a real and wanted output

## Required output

Write the proposal however reads best — narrative, rationale, phasing, all welcome. **Then end with
a machine-readable block**, because the workbook that drives the actual build is generated from it,
and hand-transcribing a few hundred rows is where errors enter.

Emit a single fenced code block of **tab-separated values** with exactly this header:

```
plan_no	subject_plan	plan_description	section	note_title	note_subject	domain_context	applicable_programs	status
```

If, and only if, this Study Plan is a multi-term curriculum (for example a degree Year with semesters),
append one more column, `academic_term`, as described below. Otherwise omit it; do not emit it blank.

- `plan_no` — 1-based; groups rows into Subject Plans
- `subject_plan` / `plan_description` — repeat identically on every row of that plan
- `section` — repeats on every row of that section
- `note_subject` — the canonical Subject, **not** the section name
- `domain_context` — an enum value above, or literally `(unset)`
- `applicable_programs` — **required on EVERY row.** The catalog program name(s) the note is applicable to,
  comma-separated when a shared note carries more than one (use the exact names from the catalog list you
  were given). The workbook builder refuses a file without it: it aggregates the column per note subject to
  show which `(unset)` Domain Contexts are legal (a single program only) and which reused notes now need an
  explicit one. It is a discovery axis and never carries a term, level or sequence.
- `status` — exactly one of `Existing` (already in the set) · `Reuse` (exists elsewhere, add it) ·
  `New` (needs authoring) · `Excluded` (deliberately held out — keep these rows, they record a
  decision)

- **One TSV per Study Plan.** Emit one block for one Study Plan (one Year, or one Review Set); never combine
  several Years or Review Sets in one block. The `academic_term` rule below is checked per file, so a combined
  block would wrongly hold an unsequenced Year to a sequenced one's rule. A **Subject Plan is a `plan_no`**, and
  the term belongs to the Subject Plan: if a Year's subjects are emitted as *sections* of a single `plan_no`,
  no term can be expressed, so give every subject its own `plan_no` when the Year has terms.
- `academic_term` — **optional; only for a Year/Study Plan with real terms.** The term the Subject Plan is
  taught in (`First Semester`, `Second Semester`, `Summer`, ...), identical on every row of that plan. It is
  **all or nothing for the whole Study Plan**: either every Subject Plan has a term or none does, and a file
  where only some plans carry one is refused. Leave the column out entirely for a set with no terms. Do not
  invent a term to fill the column, and do not emit a term order: the order is derived from the sequence in
  which you first emit each term, so emit the plans in teaching order. The label is at most 60 characters and
  must never be `Term not specified`.

**Row order is authoritative** — plans, sections and notes are rendered in the order you emit them,
so sequence them the way you want them taught. Do not sort alphabetically.

A note that legitimately belongs to two plans appears **twice**, with the same title and subject.
That is correct and is flagged automatically as one canonical note; do not rename either copy to
make them look distinct.
