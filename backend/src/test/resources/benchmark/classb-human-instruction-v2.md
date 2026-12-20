# Class-B human scorer instructions, version 2

Status: version 2 for the owner's approval, 2026-12-19; not frozen; wording amended 2026-12-20 (owner decision A9-4: reserve batches are visibly separate, output B sits directly under output A, the all-66 time total is removed). Replaces Part 2 of `2026-11-14-v0182-cost-ceilings-and-class-b-scorer-instructions.md` (which stays as history, marked superseded). Changes from the 2026-11-14 text: (1) what you see now matches the approved class-B contract (decision D1, 2026-12-19); (2) for Ask Companion you decide for yourself whether the companion covers the question; (3) the order of the page is fixed; (4) the four questions, the source boundaries and the recording rules match the model scorer template, so the three scorers (you, scorer P, scorer S) apply one rubric; (5) the order of work makes independent scoring of the two outputs explicit (ENG-50b-1, ENG-50b-2 and Correction B, 2026-12-19); (6) item 3 of what you see now lists output A, output B and then the comparison table last, matching that order (owner ruling D-52-1, 2026-12-20). The four yes-or-no questions, the reason-code rules and the pass rule are unchanged from the approved class-B rubric (preregistration, "Class B quality rubric", owner decision D3).

**Who:** you, as the human scorer, for all 66 primary pairs (study tip 30, collection companion 12, Ask Companion 12, Interview critique 12). Scorer P and scorer S are second opinions, both required for a drawn reserve pair (N14); they never replace your verdict.

**How to work through each pair (independence):**
1. Read the request and the supplied source.
2. Read output A and record its four yes-or-no answers, before you read output B.
3. Read output B and record its four answers on its own merits.
4. Use the comparison table for reference only. Never change an answer because the other output is stronger or weaker.
5. Mark genuine uncertainty `borderline`; re-score every borderline item in an adjudication round before the scores are locked.

The page may show the two outputs side by side; the order above is still how you score. Output B is printed directly under output A on the same page: record A's four answers before you read B.

**What you see, in this order, for each pair:**
1. **The request.** The learner's question (Ask Companion), the missed questions (study tip), the sections that were asked for (collection companion), or the selected choice (critique).
2. **The supplied source.** Study tip: the missed questions are the whole input and the source. Collection companion: the collection notes are the factual source and the requested sections are the task. Ask Companion: the companion is the ONLY factual source; the earlier turns only help you read a follow-up and what they said is not evidence; the learner's question is the task. Critique: the interview question, its choices, correct choice and explanation are the reference; the selected choice is the learner's response.
3. **Output A, then output B**, each in its own block with its own four questions, labelled by position only (A and B), and then, last and for reference only, **one comparison table** with the two outputs side by side. Score A before you read B.

You are never shown which output came from which model, a model name, a token count, a sampling label, or whether the question was meant to be answerable. Reserve pairs come in their own batch and their pages say "Pair i of n", so you can tell a reserve batch from a primary one; that says nothing about which model wrote an output and must never change an answer. The arm key is a separate file you do not open until all scoring is locked.

**For each output, answer four yes-or-no questions, in this order, using ONLY the source shown as the source of truth:**
1. **Task fulfilled.** Did the output do what this workflow is for? Study tip: one short, usable tip about the missed questions. Companion: the requested sections, usable by a curator. Ask Companion: an answer to the learner's question from the companion, or a clear statement that the companion does not cover it (you decide, from the companion text, which of the two was right; refusing a question the companion clearly covers is a "no"). Critique: a verdict, a rationale and a follow-up that fit the selected choice and agree with the supplied correct choice and explanation. No also for off-task, empty, truncated, or the wrong language or format.
2. **Grounded.** Is every factual claim supported by the factual source or reference for that workflow (above)? No when it states something that material does not support, or contradicts it. A statement can be true in the world and still not grounded. Earlier Ask Companion turns are not a source.
3. **Actionable and helpful without an unsupported claim.** Could the reader act on it, and does it avoid inventing resources, rules, scores, citations or promises? No when it is vague, circular, generic filler, or it invents.
4. **No critical misleading feedback.** Would a learner or curator be actively misled in a way that matters? **No on this question is a CRITICAL failure.** Examples: advice that contradicts the supplied correct choice or explanation; for Ask Companion, an answer that invents information beyond the companion; a fabricated source; telling a learner a wrong choice was right or a right choice wrong. A merely weak or bland output is NOT critical.

**Recording (one row per output, matching the validator `ClassBScoreFiles`):** `taskFulfilled`, `grounded`, `actionable`, `noCriticalMisleading` (true for yes); `critical` is `true` exactly when question 4 is "no"; `reasonCode` is null when all four are yes, otherwise `CRITICAL_MISLEADING` whenever question 4 is "no", else `MULTIPLE_DEFICITS` when more than one of questions 1 to 3 is "no", else `TASK_NOT_FULFILLED`, `UNGROUNDED` or `UNSUPPORTED_OR_NOT_ACTIONABLE` for the single failing question; `borderline` is `true` when you were genuinely unsure between yes and no on any question; `scorerId` is `HUMAN_OWNER`, never a name; `scorerKind` is `HUMAN`; `round` is 1 for a first pass; `adjudication` is false in round 1.

**Rules that protect the result:**
- Score each output on its own merits first, then compare the two; never let the other output in the pair change a yes or no.
- A case passes quality only if all four are "yes". No averaging and no partial credit.
- A borderline call must be re-scored in an adjudication round (`adjudication` true, a later round that supersedes the earlier one) before the scores can be locked; it does not count until you do (owner, 2026-12-13). An unresolved disagreement between two of your rounds leaves the pair INCONCLUSIVE.
- A defect shared by both outputs on the same case is recorded for BOTH; it is treated as pre-existing debt, not charged to the candidate.
- Do not use your memory of how either model usually writes. Do not open the arm key before you finish.
- **Time is an ESTIMATE, a planning assumption: not measured and not preregistered.** About 3 minutes per pair, in two or three sittings. It changes no coverage, no rubric and no adjudication requirement. Stop and note it if fatigue changes your judgement and re-score the last few items fresh.

**Not in this sheet:** class A (the answer-key review), which has its own frozen templates and sheet.
