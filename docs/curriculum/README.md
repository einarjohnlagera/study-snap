# docs/curriculum/

Artifacts for designing and rebuilding **Review Sets** — the board-exam curricula (CE, ALE, LET,
CPALE, PNLE) that the curator builds and publishes.

> **⚠️ CURATION RULE (L3, interim; owner rulings 2026-12-15).** For a published Subject Plan or
> Official Review Set with adopters, **prohibited:** deleting, unpublishing or detaching it;
> delete-and-recreate; splitting or merging Subjects; moving a note between published Subjects
> (including the Builder's drag between Subjects); rebuilds that strand source identities; and
> deleting a shared source note (the note page's Delete) without a separately reviewed safety
> procedure. **Allowed** through the publication workflow: adding notes or Subjects; non-structural
> edits (a note's content or metadata); renaming a Subject while keeping its identity; reordering
> where the update behaviour is understood; and removing a note's **placement** ("Remove from
> Subject"). **Removing a placement is not deleting the note:** adopters keep their copies, Study
> Packs, sessions and ConceptHealth, and they see the note reported as retired. The removal is live
> at once. Removing a placement while the note stays in another Subject of the same set needs a
> separate safety review first, because adopters see it as a move. An exceptional retirement needs
> the owner's separate authorization. Before any reshape, confirm with a read-only count whether the
> set has adopters. *Evidence:* 74 of 136 learner copies across ALE, LET and CPALE point to deleted
> subjects; the owner confirmed delete-and-recreate curation as the cause. **Remove or rewrite this
> rule once the app blocks the deletion.** A workbook "rebuild" (`review-set-workbook-spec.md`)
> regenerates the planning file, never the live set.

| File | Role |
|---|---|
| `review-set-workbook-spec.md` | how a strategist's proposal becomes a working workbook; the sheet contract; the layout rules and why they are not cosmetic |
| `review-set-reshape-read.sql` | read-only production queries that gather the inputs a strategist needs: current shape, the benchmark set, the ready-to-add pool, and the overlap map. Parameterised by collection id — works for any Review Set |
| `build_review_set_workbook.py` | the builder — takes a TSV of rows, emits the .xlsx. No per-set logic |
| `civil-engineering-comprehensive-review.tsv` / `-target-shape.xlsx` | the CE reshape target: 10 plans, 75 sections, 568 notes, all `Unmapped` pending Q7 reconciliation |
| `<set>.tsv` | the source rows for one Review Set. **Edit this, then regenerate** — never hand-edit the workbook |
| `<set>-target-shape.xlsx` | the generated deliverable the curator builds from |
| `bscs-year1-shaping.tsv` / `bscs-year1-study-plan-target-shape.xlsx` | the BS Computer Science 1st-year reference journey (10 Subject Plans); the optional Precalculus plan is `bscs-precalculus-preparatory-*`. Planning material: `docs/claude-plans/bscs-year1/` |

The strategist-facing half is a paste-ready GPT module at
`docs/gpt-contexts/REVIEW_SET_SHAPING_CONTEXT.md`. It and the spec here are two halves of one
contract — the TSV columns are the seam between them, so a change to either needs a check of the
other.

**⚠️ This directory is not covered by the kickoff step-8 scan**, which walks `docs/claude-plans/`
and `docs/claude-prompt/*-out/` only. Nothing here needs a Backlog Index row today, because these
are durable working tools rather than planning documents with open loops. **If a file lands here
that carries an unrun query or an open decision, it needs a row like any plan file** — index it
rather than relying on this note.
