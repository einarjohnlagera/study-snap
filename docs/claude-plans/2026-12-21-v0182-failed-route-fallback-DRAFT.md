# ACCEPTED 2026-12-21 (owner: "accept the fallback"; the rule below is the owner's ruling; it still authorizes no run, spend or switch): what happens to a route that fails against gpt-6-luna

**Why now:** `gpt-4.1` and `gpt-4.1-mini` shut down 2027-01-14. A route left unswitched after that date breaks in production. There is no time for a second comparison, and Sol (Stage 3, USD 25 to 89) is deferred and unapproved. The decision is easier to take before the results arrive.

## Options for a route (INTERACTIVE_QUIZ, PAID_INTERACTIVE or CRITIQUE) whose per-workflow decision is "do not switch to Luna"
- **A. Switch anyway, with a documented known limitation** (the decision records which gate failed and by how much; mitigation is the existing verifiers and learner-facing retry). Fastest; risk is quality on the failing workflow.
- **B. Switch the route's passing workflows only** is NOT possible (the model is per route, not per workflow). A route with one failing workflow forces A or C.
- **C. Run Stage 3 (Sol) for that route only**, with its own cost estimate (USD 25 to 89 for all; less for one route), a fresh owner approval and a fresh key cap; adds roughly 4 to 7 days (generation, scoring, review). Only feasible if the failure is known by about 2027-01-03.
- **D. Hold the route on the retiring model and escalate to Product UX** for an emergency call (for example a different candidate model) after the shutdown date. Highest risk: production breakage on 2027-01-14.

## Ruling (owner accepted the recommendation 2026-12-21)
Rule in advance: if a route fails on or before 2027-01-03, take C for that route; if it fails later, take A with the failure recorded as a known limitation and a checkpoint row (not D). Any such decision is the owner's; none is authorized by this draft.
