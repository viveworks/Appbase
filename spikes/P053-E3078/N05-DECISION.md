# P053-E3078 N05 — Decision

**Decision: option (b), interop-only documentation.** No adapter prototype, benchmark, new
hosted job, or production module is part of this result — those are separately-approved future
scope, not something this investigation's frozen budget or evidence covers (see §5).

Evidence cited below is exact-head: run `50904491258` attempt 2, head
`59ea5290f1d4be3058e1c928b6458b6a9d150995` — N01-N04's clean aggregate receipt (offline-retry job
`157143269485` and `summary` job `157143917746` both green, confirmed independently by
EA-EAP-Appbase and by this lane). N02: 18/18 real hosted tests. N04: 5/5 real hosted tests
(`TasksQuickstartSmokeTest` 1/1, `CoroutineShowcaseTest` 4/4), its first real execution. N03:
real hosted compile/dependency-resolution/ABI/cross-row `jdeps` binary-compatibility evidence
for all 4 toolchain rows (`ISOLATION.md` §6) — **a resolution/compile/linkage check, not a
behavioral runtime substitution of the bridge** (N02 already owns behavioral coverage).

## 1. Frozen precedence (`PROTOCOL.md` §5, verbatim order, no fourth/indeterminate outcome)

1. **(c) targeted Java API fixes** if ≥3 High/Critical findings across 2 modules are rooted in
   the Java surface and targeted compatible changes remove ≥70% of them.
2. Otherwise **(a) first-class `appbase-kotlin`** only if **all** listed gates pass.
3. Otherwise **(b) interop-only documentation.**

Applying it: (c)'s threshold is not met → step 2. (a) requires every gate to pass; four do not
affirmatively pass ("unmeasured" is not "pass") → step 3 applies. **(b)** is the result.

## 2. Gate map — (c)

| Gate | Requirement | Evidence | Result |
|---|---|---|---|
| Finding count/severity | ≥3 High/Critical findings, ≥2 modules | `FRICTION-LEDGER.md`: F001 Medium (4 modules/11 methods, no in-scope workaround), F002 Low (confirmed isolated to 1 module, not repeated), F003 retracted (traced to my own earlier error, not a real finding) — zero High/Critical rows exist | **NOT MET** |
| ≥70% removed by targeted fixes | depends on the above | precedence already fails on the required finding population above; no targeted-fix removal experiment was run or could meaningfully be run against zero qualifying findings | **NOT EVALUATED / INAPPLICABLE** |

(c) is excluded.

## 3. Gate map — (a)

| Gate | Requirement | Evidence | Result |
|---|---|---|---|
| Correctness traces pass | all N02 probe traces pass | N02, run `50904491258` attempt 2, job `n01-n02-real-hosted-evidence`: 18/18 real, 0 failures/errors/skips, hosted | **PASS** |
| Repeated High/Medium friction, ≥3 modules | same root cause, ≥3 modules, ≥2 modules by the repetition rule | F001: Medium, same root cause (no `-parameters` javac flag), 4 modules, 11 of 12 named methods/constructors | **PASS** |
| Min/current compatibility passes | both frozen toolchain rows compatible | N03, `ISOLATION.md` §6: all 4 rows (Maven/Gradle × Minimum/Current) real compile PASS, identical source-recompile across rows, real cross-row `jdeps` binary-compatibility check both directions, both non-empty with real class-dependency lines | **PASS** |
| Adapters remove ≥70% of friction | a Kotlin adapter demonstrably removes ≥70% of the repeated friction | no `appbase-kotlin` adapter or wrapper exists anywhere in this investigation; N04 showcases the *existing* bridge working, not a *new* adapter addressing F001's positional-args friction | **NOT MEASURED** |
| Bridge throughput regression ≤10% | measured regression vs. direct Java call | no benchmark (JMH or otherwise) exists in this investigation | **NOT MEASURED** |
| Allocation increase ≤15% | measured allocation delta | no benchmark exists | **NOT MEASURED** |
| Maintenance/dependency score ≥18/25 | scored against the weighted rubric | no per-dimension point-allocation formula exists in the frozen protocol to produce this number from (see §4) | **NOT MEASURED** |

(a) requires *all* gates to pass. Four — adapter removal, throughput, allocation, and
maintenance/dependency score — do not. **Per the frozen ruling, "unmeasured" is not "pass" — (a)
is excluded, not left open or treated as a tie.**

## 4. Weighted dimensions (qualitative only — no numeric score is derivable)

`PROTOCOL.md` §5 gives weights (correctness 40%, ergonomics 20%, maintenance 15%, performance
15%, dependency/toolchain cost 10%) and the ≥18/25 maintenance threshold, but **no
per-dimension point-allocation formula** — there is no frozen rule for converting the real
evidence below into a number on any of the five axes. Producing one here would be inventing a
scoring method the protocol itself never specified, which is exactly what §5's closing line
("No fourth option, no threshold change after results") forecloses. What follows is a
qualitative summary of the real evidence against each named dimension, not a score:

- **Correctness (40%):** strong, real evidence. N02's 18 hosted tests and N04's 5 hosted tests
  both pass with 0 failures/errors/skips; N03's cross-row `jdeps` check empirically confirms
  binary linkage in both directions for both frozen toolchain rows.
- **Ergonomics (20%):** mixed. The only repeated friction (F001) is boilerplate-level
  (positional-argument calls), not a blocker — Medium, not High/Critical, with no
  semantic-corruption or missing-use-case component per the Plan's own rubric. F002 is cosmetic
  and confirmed non-repeating.
- **Maintenance (15%):** no number derivable (see above); qualitatively, the frozen toolchain
  carries one documented, load-bearing gap — `PROTOCOL.md` §6: stable `kotlinx-coroutines-reactor
  1.11.0` was built against Kotlin `2.2.20`, while the frozen `2.4.0`/`2.5.0` consumer rows
  compiled and linked successfully in both build tools (N03, `ISOLATION.md` §6); no bridge
  release built directly against Kotlin `2.4.x`/`2.5.x` was available. The resolver mechanism
  that lets the newer rows compile and link anyway is not independently established by this
  investigation's hosted evidence and is not inferred here — a real ongoing maintenance
  consideration, not a pass/fail fact.
- **Performance (15%):** unmeasured, not merely unscored — no throughput or allocation data
  exists at all for the bridge path versus direct Java calls.
- **Dependency/toolchain cost (10%):** real, documented cost exists — this investigation's own
  Gradle correction (the Plan's named `8.14.3` cannot run on JDK 25 at all; `9.1.0` is required)
  is itself evidence of nonzero toolchain friction independent of Kotlin.

None of this qualitative picture is inconsistent with (b); it is offered as the evidentiary
basis a reader would want alongside the gate map, not as a path back to (a).

## 5. Scope and budget — what this decision does and does not authorize

This is a documentation-only result. It does not add, and does not authorize adding, an
`appbase-kotlin` adapter prototype, a throughput/allocation benchmark, a new hosted CI job, or
any production Kotlin module. `PROTOCOL.md`'s ten-working-day/80-engineer-hour/zero-paid-service
budget covers this frozen investigation through N05, not only N01-N04 — this document does not
characterize any part of that budget as exhausted or as scoped only to an earlier subset, and
makes no elapsed-hour claim of any kind, because none is tracked in this investigation's own
artifacts. Any future first-class-module, adapter-prototype, or benchmark work is a separately
approved follow-up to this investigation, not evidence that could be retroactively added to this
frozen decision — per `PROTOCOL.md` §5's own closing line, no threshold changes after results.

## 6. Consequence

Ship and improve **interop documentation** from this investigation's real findings — in
particular F001 (no `-parameters` compiler flag; Kotlin consumers of the 4 named accessor
classes must use positional arguments) and the toolchain rows this investigation froze and
verified (`PROTOCOL.md` §6, `ISOLATION.md` §6). No other change follows from this decision.

PR #67 remains draft. No PR-body or AC-checkbox change is made by this commit.
