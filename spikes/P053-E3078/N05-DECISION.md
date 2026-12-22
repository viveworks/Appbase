# P053-E3078 N05 — Results and decision

**Decision: option (b), interop-only documentation.** The frozen option-(a) performance gates
fail on every measured bridge/control pair at both frozen thread counts. Option (c) is not
eligible because the investigation found no High/Critical Java-surface friction. No production
Kotlin module or Java API change is authorized by this result.

The exact-head evidence of record is `ci-verify` run `50933557849` at
`75875300a2fb2a457cf2a8bb2bf42b28012a48d9`. The overall workflow, summary job
`157243509117`, and N05 JMH job `157231788605` are green. The N05 artifact is
`n05-jmh-bridge-overhead-evidence-75875300a2fb2a457cf2a8bb2bf42b28012a48d9`; its raw JMH JSON,
independently generated `recalculation.json`/`.csv`, environment metadata, dependency tree, and
PASS markers are preserved together. A green N05 job means the evidence is complete and
comparable; it does **not** mean the frozen performance thresholds passed.

The hosted runner was Ubuntu 24.04.5 on a 4-logical-CPU AMD EPYC 9V74 VM, with Temurin JDK
25.0.5.1, Maven 3.9.11, Kotlin 2.5.0, `kotlinx-coroutines-reactor` 1.11.0, Reactor 3.6.8, and JMH
1.37. It is explicitly a hosted CI runner, not a dedicated benchmark host. The complete raw
artifact, rather than the rounded table below, remains the reproducible evidence of record.

## 1. Frozen precedence (`PROTOCOL.md` §5)

1. **(c) targeted Java API fixes** if at least 3 High/Critical findings across 2 modules are
   rooted in the Java surface and targeted compatible changes remove at least 70% of them.
2. Otherwise **(a) first-class `appbase-kotlin`** only if **all** listed gates pass.
3. Otherwise **(b) interop-only documentation.**

There is no fourth outcome and no post-results threshold change. Applying the precedence:
option (c) is ineligible, option (a) does not pass all gates, therefore option (b) is forced.

## 2. Gate map — option (c)

| Gate | Requirement | Evidence | Result |
|---|---|---|---|
| Finding count/severity | at least 3 High/Critical findings across at least 2 modules | `FRICTION-LEDGER.md`: F001 Medium across 4 modules; F002 Low in 1 module; F003 retracted after source re-verification | **NOT MET** |
| Targeted fixes remove at least 70% | depends on a qualifying finding population | there are zero qualifying High/Critical findings, so no targeted-fix removal experiment is meaningful | **NOT EVALUATED / INAPPLICABLE** |

Option (c) is excluded.

## 3. N05 measured performance results

The committed recalculation pairs direct-Reactor controls and real coroutine bridge entry points
inside the same `runBlocking` harness. It computes throughput regression as
`(direct - bridge) / direct * 100` and allocation increase as
`(bridge - direct) / direct * 100`. Frozen limits are at most 10% throughput regression and at
most 15% allocation increase. A threshold miss is valid measurement evidence and therefore does
not fail the CI evidence job.

| Pair | Threads | Throughput regression (limit 10%) | Allocation increase (limit 15%) |
|---|---:|---:|---:|
| `reactorMonoBlock` vs `coroutineAwaitSingle` | 1 | 36.9178% — **FAIL** | 157.6919% — **FAIL** |
| `reactorMonoBlock` vs `coroutineAwaitSingleOrNull` | 1 | 33.2202% — **FAIL** | 115.3843% — **FAIL** |
| `reactorFluxCollect` vs `coroutineAsFlow` | 1 | 76.5463% — **FAIL** | 180.5453% — **FAIL** |
| `reactorMonoBlock` vs `coroutineAwaitSingle` | 32 | 34.1304% — **FAIL** | 160.2404% — **FAIL** |
| `reactorMonoBlock` vs `coroutineAwaitSingleOrNull` | 32 | 31.9032% — **FAIL** | 120.4815% — **FAIL** |
| `reactorFluxCollect` vs `coroutineAsFlow` | 32 | 75.9141% — **FAIL** | 173.4624% — **FAIL** |

All 12 frozen threshold rows fail. The artifact also records descriptive sample-time deltas for
each pair; they are not additional gates and are not reweighted into the decision.

## 4. Gate map — option (a)

| Gate | Requirement | Evidence | Result |
|---|---|---|---|
| Correctness traces pass | all required N02 probe traces pass | exact-head N01/N02 job: 18/18 implemented hosted tests, 0 failures/errors/skips; exact request-window, slow-collector-discard, and live-backend traces were not implemented | **NOT MEASURED / PARTIAL** |
| Repeated High/Medium friction spans at least 3 modules | one repeated qualifying root cause | F001 is Medium, one root cause (no `-parameters` javac flag), across 4 modules and 11 named methods/constructors | **PASS** |
| Minimum/current compatibility passes | both frozen rows under Maven and Gradle, including baseline-compiled client execution against the opposite row | exact-head N03 job: all 4 rows resolve and compile; source identity, ABI dumps, and cross-row `jdeps` linkage pass in both directions; opposite-row behavioral client execution was not performed | **NOT MEASURED / PARTIAL** |
| Adapters remove at least 70% of friction | measured adapter-removal result | no `appbase-kotlin` adapter was created; N04 demonstrates the existing bridge and does not address F001 | **NOT MEASURED** |
| Bridge throughput regression at most 10% | every frozen measured row passes | all 6 throughput rows above exceed 10% | **FAIL** |
| Allocation increase at most 15% | every frozen measured row passes | all 6 allocation rows above exceed 15% | **FAIL** |
| Maintenance/dependency score at least 18/25 | score derived under a frozen point-allocation rule | §5 defines weights and this threshold but no per-dimension point-allocation formula; inventing one after results would violate the freeze | **NOT MEASURED** |

Option (a) requires **all** gates to pass. Two performance gates fail on every measured row;
correctness and compatibility are only partially measured; and adapter removal plus numeric
maintenance/dependency scoring remain truthfully `NOT MEASURED` rather than being guessed or
silently passed. Option (a) is excluded.

## 5. Weighted dimensions (qualitative only)

The protocol freezes weights—correctness 40%, ergonomics 20%, maintenance 15%, performance 15%,
dependency/toolchain cost 10%—but no numeric point-allocation formula. The evidence can therefore
be summarized by dimension, but cannot honestly be converted into a new score after results:

- **Correctness:** the exact-head N01/N02 job passed all 18 implemented probes and the N04 job
  passed the plain-Java smoke test plus all 4 coroutine showcase tests. The N02 README preserves
  its request-window, slow-collector-discard, and live-backend limits.
- **Ergonomics:** F001 is repeated Medium positional-argument boilerplate across 4 modules. F002
  is isolated Low nullability friction. There are no High/Critical findings.
- **Maintenance:** numeric result **NOT MEASURED**. Qualitatively, coroutines 1.11.0 was built
  against Kotlin 2.2.20 while the frozen Kotlin 2.4.0/2.5.0 consumer rows resolved, compiled, and
  linked successfully. No bridge release built directly against 2.4.x/2.5.x was available.
- **Performance:** measured and failed. Every throughput and allocation threshold row misses its
  frozen limit; no implementation churn is warranted merely to pursue option (a) after this
  forced option-(b) result.
- **Dependency/toolchain cost:** real nonzero cost is documented, including the correction from
  the Plan's unusable-on-JDK-25 Gradle 8.14.3 candidate to Gradle 9.1.0.

## 6. Consequence and scope

Ship and improve interop documentation from the evidence: Kotlin consumers of the named APIs
must use positional arguments because Appbase is not compiled with `-parameters`; the verified
Kotlin/coroutines/Reactor/JDK rows and their dependency gap must remain explicit; and the N04
showcase remains an example, not a supported adapter API.

This decision closes the investigation with option (b). It does not authorize a production
`appbase-kotlin` module, an adapter prototype, broad Java API changes, or performance tuning to
chase option (a). Any such implementation is separately planned and owner-approved follow-on
scope. Missing or unperformed evidence above remains labeled `NOT MEASURED` or as a disclosed
scope limit; nothing is inferred into a pass.
