# P053-E3078 fixture isolation evidence

Mechanical proof, not narration, that `spikes/P053-E3078/fixtures/` is outside every
publication/deploy/reactor path. Re-run the commands below after every N01–N04 commit; record
the output here (append, don't overwrite prior runs).

## 1. Root reactor does not include the spike tree

Root `pom.xml`'s `<modules>` (lines 107–112) lists exactly 4 entries: `appbase-java`,
`appbase-config-wizard`, `appbase-stacktest`, `appbase-bom`. `grep -n "<module>spikes" pom.xml`
and `grep -rn "<module>.*spike" pom.xml` both return no match (checked 2026-12-21 at
`804849a3`). No parent `pom.xml` in the tree declares a `<module>` entry under `spikes/` either
(the spike fixtures are not Maven modules of anything — each has its own standalone `pom.xml`
invoked directly with `-f`, never aggregated).

## 2. `MANIFEST-BASELINE.md` guard

See that file for the exact checksum/file-list baseline and the two-command check. Re-running it
after this commit must still match — the glob `*/pom.xml` the baseline uses will in fact also
match `spikes/P053-E3078/fixtures/maven-baseline/pom.xml` once that file exists, which is exactly
why both the file-list digest AND a `<module>` grep are required together: the file-list digest
alone would legitimately change (new file matched the glob) without that change being a reactor
violation. **Correction after first fixture commit:** the baseline's two-command check as written
runs against `git ls-files '*/pom.xml'`, which will include the new fixture `pom.xml`. The
isolation claim is therefore: (a) the file-list digest is allowed to change exactly once, to add
exactly the new fixture `pom.xml` paths, nothing else; (b) the `<module>` grep above must still
return zero matches. Re-verify (a) with
`git diff --stat <pre-fixture-sha>..HEAD -- '*/pom.xml'` showing only additions under
`spikes/P053-E3078/fixtures/`, never a modification to an existing module `pom.xml`.

## 3. No install/deploy/publish of fixture coordinates

Fixture `groupId`s are `com.viveworks.appbase.spike` (not `com.viveworks.appbase`), so they can
never collide with, or be mistaken for, a real Appbase BOM/release coordinate even if someone
later ran `mvn install` inside the fixture directory by mistake. `appbase-bom/pom.xml`'s
`<dependencyManagement>` is grepped for the exact string `appbase.spike` (not bare `spike` — that
substring false-positives on the real, unrelated `appbase-client-aerospike`/
`appbase-service-web-oauth-tokencache-aerospike`/`appbase-service-user-session-aerospike`
coordinates, confirmed 2026-12-21) after every commit and must return no match.

## 4. Gradle fixture is not included from any Gradle settings

`appbase-config-wizard`/`appbase-stacktest` (if Gradle-based) and any root `settings.gradle*` are
grepped for `spikes` and must return no match — the Gradle fixture is invoked standalone via
`--project-dir`, never `includeBuild`/`include()`.

## Re-verification after the N02 fixture (2026-12-21)

A third fixture, `fixtures/n02-coroutine-probes/pom.xml`, was added. Re-ran all 4 checks:

1. Root `pom.xml` `<modules>` unchanged (still exactly `appbase-java`, `appbase-config-wizard`,
   `appbase-stacktest`, `appbase-bom`); `grep -n "<module>.*spike" pom.xml` → no match.
2. `git diff --stat 804849a3..HEAD -- '*/pom.xml'` (branch-point commit) shows only additions
   under `spikes/P053-E3078/fixtures/`, never a modification to an existing module `pom.xml` —
   re-check after the N02 fixture's commit lands (it adds exactly one more `pom.xml` path, same
   pattern as check (a) above).
3. `grep -n "appbase.spike" appbase-bom/pom.xml` → no match (unchanged).
4. `grep -rln "spikes" --include="settings.gradle*" .` matches only the fixture's own
   `gradle-kotlin-dsl/settings.gradle.kts` (its own path contains "spikes" trivially) — confirmed
   by `find . -iname "settings.gradle*" -not -path "./spikes/*"` returning empty: **no
   settings.gradle file exists anywhere outside the fixture tree itself**, so there is nothing
   else that could reference it. Root Appbase is Maven-only; no root-level Gradle wrapper exists.

## 5. `api-inventory` governance check — real gap found and partially fixed (2026-12-21)

This repository's `scripts/api-inventory.py check` (run in CI as `api-inventory-fast-check.sh`,
also invoked from `build.sh --mode compile`) separately requires every on-disk `pom.xml` to be
either reactor-wired or listed in an `excluded_trees` config, with a reason — a DIFFERENT
mechanism from this file's own checks 1–4 above, and one this fixture tree was not registered
in until automatic CI on PR viveworks/Appbase#67's draft head caught it (3 cascading job
failures: `api-inventory`, `build + unit tests + coverage`, `maven-compile`).

**Fixed (head `0b0040e`):** added `spikes/P053-E3078/fixtures` to both
`docs/api-inventory/classification.json`'s and `build.sh`'s `EXCLUDED_TREES`/`excluded_trees`
lists, same pattern as the existing `examples`/`appbase-codeagents` entries, citing this file.
This closes the two "absent" problems for any current or future fixture under this tree.

**Explicitly blocked, not fixed (EA-EAP-Appbase ruling, 2026-12-21T09:34:15Z):** two "drift"
problems remain — `docs/api-inventory/inventory.json` and
`docs/spec/1.0.0/P06/decisions/E01-published-api-gap-list.md` need regenerating via
`python3 scripts/api-inventory.py generate`. That script is not itself a build/compile/test/
lint/format step, so the no-local-builds ruling is not what blocks it — **the separate, direct
owner rule against any recursive `find`/BFS applies instead, because the generator uses
multiple `os.walk` traversals.** Ruled: do not run it locally, do not hand-edit the generated
files, do not expand scope by rewriting the generator without a separate ruling. Resolution
must be either an existing hosted mechanism running the authoritative generator and returning
the exact delta, or explicit owner authorization of a bounded non-recursive run. The automatic
CI failures remain useful diagnostic evidence but are not qualification evidence, and the single
epic-level hosted CI dispatch must not be requested while this drift is knowingly present.

Separately, a 4th automatic-CI failure on the same head (`config-wizard-console`) is unrelated
Maven Central rate-limiting (HTTP 429 retries in its log), not caused by this epic's changes.

**Correction (head `0f64f96` → fixed at a later head):** the `build.sh` `EXCLUDED_TREES` fix
above closed `scripts/api-inventory.py check`'s own exclusion (confirmed: that job kept passing,
`api-inventory: check passed — 64 artifacts, 0 problem(s)`, through every push since), but
`build.sh`'s own SEPARATE `maven-compile` gate (`assert_gate_covers_repo`'s `is_excluded_tree`)
has different matching rules and was NOT actually fixed by that single parent-tree entry — a
real CI run on head `0f64f96` caught this directly (`maven-compile` red: "GATE COVERAGE
FAILURE" naming all 4 Maven `pom.xml` dirs under this tree). `is_excluded_tree()` only matches
an exact full directory or a single top-level path segment (`${1%%/*}`); a mid-depth parent like
`spikes/P053-E3078/fixtures` matches neither branch for a pom two levels below it. The two
mechanisms differ: `api-inventory.py`'s `os.walk` pruning stops descending the instant a parent
directory matches its `excluded_trees` set (so a parent-level entry is correct there), while
`build.sh`'s gate walks every manifest first and only afterward checks each discovered pom's
own directory against `EXCLUDED_TREES` (so it needs one entry per exact pom directory, or the
single top-level segment `spikes`). Re-fixed by listing each of the 4 pom directories exactly in
`build.sh`'s `EXCLUDED_TREES` (not widening to a bare `"spikes"` entry, which would also exclude
any other epic's future `spikes/` tree — out of scope for this ruling). `classification.json`
needed no change. Verified by replaying `is_excluded_tree()`'s exact bash logic against all 4
paths locally (pure string matching, not a build step) before committing.

**Second correction (head `efa4e04` → fixed at a later head):** the claim just above that
`classification.json` needed no change was itself disproven by a real CI run on head `efa4e04` —
`scripts/test/inventory_test.sh`'s `EXTRA_excluded_trees_mirror_build_sh` check requires
`classification.json`'s `excluded_trees` keys and `build.sh`'s `EXCLUDED_TREES` entries to be the
EXACT SAME SET, as a standalone consistency guard independent of whether each list's own
mechanism happens to still produce correct results on its own (the `os.walk`-pruning in
`scripts/api-inventory.py check` and the per-directory matching in `build.sh`'s
`assert_gate_covers_repo` are different mechanisms, but the two config lists feeding them are
required to name the identical paths regardless). Fixed by replacing `classification.json`'s one
`spikes/P053-E3078/fixtures` entry with the same 4 exact per-pom-directory entries now in
`build.sh`. Verified by replaying `scripts/test/inventory_test.sh`'s own `python3` comparison
logic locally (reads both files, diffs two sets — read-only, not the blocked generator) before
committing: `MATCH: build.sh and classification.json excluded_trees are identical sets`.

**Closed:** push-triggered CI on head `ccc4efa` (runs covering `ci-verify` and `Public
contributor CI`) terminated green across every job, including `maven-compile`, `api-inventory`,
and `config-wizard-console` (the earlier unrelated Maven Central rate-limit flake also passed
this time) — confirming both corrections above actually resolved the real gate, not just the
locally-replayed logic.

## 6. N03 hosted compatibility-matrix job (authorized by EA-EAP-Appbase, 2026-12-21T14:48:27Z)

Added `n03-compat-matrix-evidence` to `.github/workflows/ci-verify.yml` (existing public PR
surface, not a new `workflow_dispatch` — per the authorization, to avoid the EAP
dispatch-source/workflow-definition failure mode). Gated on this PR's own diff touching
`spikes/P053-E3078/fixtures/n03-compat-matrix/**`, so an unrelated PR only pays for the
scope-gate's checkout + diff, not the real execution — this and `summary`'s own `needs` list are
the only changes to a job another PR's run actually executes.

The job provisions Maven `3.9.11` and Gradle `9.1.0` by direct checksum-verified download
(`sha512sum`/`sha256sum -c` against values fetched directly from `archive.apache.org` and
`services.gradle.org`, not copied from memory or a third-party action) rather than trusting
whichever version the `ubuntu-24.04` runner image happens to bundle — this repository's existing
pinned-action policy was followed, not worked around: `actions/checkout`, `actions/setup-java`,
and the one new action this job introduces, `actions/upload-artifact` (same `actions/*` trust
boundary as every other pinned action already in this workflow, pinned to its real release
commit `cf430e0` / `v7.0.2`, fetched directly from the GitHub API, not guessed), are all pinned
by commit SHA, never a floating tag. No new third-party (non-`actions/*`) action was needed, so
the authorization's escape-hatch for that case did not apply.

`.github/scripts/n03-compat-matrix-run.sh` installs the 4 named prerequisite Appbase artifacts
locally (`mvn ... install`, never published/deployed), confirms `CompatConsumer.kt` is still
byte-identical across all 4 fixtures (re-verified in CI, not just trusted from this file's
earlier host-side `md5sum`), then for each of the 4 fixtures captures: the real resolved
dependency graph (`mvn dependency:tree` / `gradle dependencies`), the real compile result, and a
`javap -p -s` ABI dump of the compiled `CompatConsumer.class`. It diffs the Minimum-vs-Current
ABI dump per build tool (a real difference would be a finding, not a script failure) and runs
`jdeps` — the JDK's own bundled dependency/compatibility analyzer, not a new tool — cross-row: the
Minimum-row-compiled class against the Current row's resolved runtime jars, and vice versa, to
empirically test the forward-binary-compatibility assumption `PROTOCOL.md` §6 flagged as
unverified. `.github/scripts/n03-compat-matrix-verify.sh` then fails the job closed if any of the
4 rows' expected evidence files are missing, empty, or didn't record a real `PASS`, so an
absent/skipped row can never read as a pass. Raw evidence uploads as a CI artifact named with the
exact tested head SHA.

**Disclosed scope limit, not fabricated as covered:** this job verifies dependency resolution,
compilation, source-recompile identity, and ABI/binary-linkage evidence — it does not execute the
coroutine bridge behaviorally (no stub implementations of the 3 real accessor
interfaces/classes exist here). Behavioral execution of the bridge is N02's already-completed
scope, not N03's; `jdeps`'s symbol-resolution check is the empirical "run" evidence N03 itself
needs, not a substitute for N02's probes.

**First real hosted run (head `d0daa74`, run `50847283143`) found a real bug, not caught here
because the fixtures were never actually run on this host:** the job's own `maven-min` row
failed inside `run_maven_row`'s `dependency:tree` invocation, but every per-row command redirected
its output only into the evidence file with `>>`, never also to stdout -- and because the later
`if:` conditions on the verify/upload steps didn't include `always()`, both were skipped the
instant the run step failed, so the one file that would have shown the real error was never
uploaded anywhere and the console showed nothing past the step header. A genuine logging defect,
not a build/network one -- fixed by piping every per-row command through `tee`/`tee -a` (so the
real output reaches the job's own console log, not just a file) and adding `always()` to the
verify and upload steps' `if:` (so partial evidence and the verify script's own "what's missing"
listing both surface even when the run step fails). The actual root cause of the `maven-min`
failure itself is still unknown pending the next real run with this fix in place -- not guessed
at or worked around blind.

**Second real hosted run (head `4700ae8`, run `50849542630`) found the actual root cause, with
the logging fix above in place:** `maven-min/pom.xml`'s opening file-header comment used a bare
double-hyphen as a prose separator ("fixture -- Maven, Minimum row...") -- illegal inside an XML
comment body (only the `<!--`/`-->` delimiters themselves may contain that exact sequence), so
the file was non-parseable by any real XML/Maven parser. `maven-current/pom.xml`'s matching
header comment had the identical pattern. Neither was ever caught before, for the same reason
every other finding on this subtree has needed a real hosted run to surface: `excluded_trees`
means no prior job ever pointed Maven (or any other XML parser) directly at either file as its
primary POM -- `n03-compat-matrix-evidence` is the first real execution to do so. Fixed both
files' comments (em dash in place of the double-hyphen separator; no other content changed),
verified locally with `xmllint --noout` (read-only static validation, not a build) before
committing.

**Scope note, superseded below:** the identical double-hyphen-in-comment pattern also exists in
`../maven-baseline/pom.xml` (N01) and `../n02-coroutine-probes/pom.xml` (N02) -- confirmed with
the same `xmllint --noout` check, not guessed from the N03 pattern alone.

**Third real hosted run (head `0b3b836`, run `50851268519`) was a FALSE GREEN for cross-row
binary compatibility, now superseded:** `n03-compat-matrix-evidence` reported SUCCESS, but both
`jdeps-maven-min-classes-on-current-classpath.txt` and
`jdeps-maven-current-classes-on-min-classpath.txt` contained only `Error: logback-core-1.5.6.jar
is a multi-release jar file but --multi-release option is not set` -- `jdeps` refused to run at
all, and the verify script's own completeness check only required non-emptiness, so an error
string satisfied it. **Do not cite that run's N03 result as complete evidence of cross-row
binary compatibility; it answered nothing on that question.** The rest of that run's evidence
(toolchain versions, all 4 rows' real compile PASS, source-identity, and the Minimum-vs-Current
ABI diff being identical for both build tools) stands on its own and is not affected by this.

**Fourth, corrected successor (this commit, EA-EAP-Appbase authorization 2026-12-21T17:23:08Z):**
fixed the jdeps invocation itself in `.github/scripts/n03-compat-matrix-run.sh` -- added
`--multi-release 25` (this job's own pinned JDK row), piped through `tee` instead of redirecting
silently, and removed the `|| true` that had suppressed a real jdeps failure from propagating.
Fixed `.github/scripts/n03-compat-matrix-verify.sh` to reject either jdeps file if it contains
failed-analysis text (`Error:`, `not found`, etc.) and to require at least one real
class-dependency line (`jdeps -verbose:class`'s own `->` arrow notation), not mere
non-emptiness -- both cross-row directions checked and required separately.

Also replaced all five now-confirmed illegal double-hyphen tokens with an em dash (the one
already named in `maven-baseline/pom.xml:8`, plus `n02-coroutine-probes/pom.xml` lines 4, 12,
58, and 103 -- re-inspection with `xmllint --noout` found 4 real occurrences there, not the 1
originally assumed; reported and held for this corrected authorization before touching either
file, per the prior directive's own "stop and report" instruction). **These are static XML
syntax repairs only, verified by `xmllint --noout` and `git diff --check` (read-only, no
Maven/Gradle/jdeps execution) -- they do not retroactively validate N01 or N02's own execution
evidence, which these fixtures still lack entirely; they only make both files parseable by a
real XML tool, something neither file has ever actually been run through before.**

**Fifth successor (this commit, EA-Super ruling relayed by EA-EAP-Appbase 2026-12-21T18:53:25Z):**
the N03 cross-row evidence above (and the two XML syntax repairs) answer the N03 compatibility
question and make two POM files parseable, but neither ever supplied N01 or N02 their own
execution evidence — both fixtures had, until now, never had a hosted job point a real
Maven/Gradle invocation directly at them at all. EA-Super ruled PR#67 stays held until real
hosted N01 and N02 execution evidence lands green.

Added `.github/scripts/n01-n02-real-evidence-run.sh` / `-verify.sh` and a new
`n01-n02-real-hosted-evidence` job in `ci-verify.yml` (same pattern as the N03 job: checksum-
verified Maven 3.9.11 + Gradle 9.1.0 provisioning, the same 4 named Appbase modules installed
locally, fail-closed verification, `always()` on the verify/upload steps, pinned action SHAs).
It runs real `mvn compile` for `maven-baseline`, a real `compileKotlin` for `gradle-kotlin-dsl`
(both N01), and a real `mvn test` for `n02-coroutine-probes` (N02) — not syntax-only parsing.

N02's `pom.xml` previously hardcoded `maven-surefire-plugin`'s `skipTests=true` with no plugin
version pinned; a standalone pom with no parent otherwise falls back to Maven's old default
plugin binding, which predates JUnit Platform auto-detection and would never have actually run
these JUnit 5 tests even with `skipTests` removed alone. Pinned `maven-surefire-plugin` to
`3.5.6` (the root reactor's own version) and removed the `skipTests` override, so the new job's
`mvn test` genuinely executes the 4 probe classes. The verify script rejects a zero-test run
(the one way a silently-misdetected JUnit 5 suite could still exit 0) and any real failure or
error, counted straight out of the real surefire XML reports, not assumed.

Not yet run on this host (no-local-builds ruling) — record the real hosted result here once a
run produces it, rather than assuming success.

**First real hosted run of N01/N02 (run `50878577876`, head `75e8c3c`) found a real, disclosed
defect in `gradle-kotlin-dsl/build.gradle.kts`, never caught because this fixture had never
actually been run before:** N01 Maven compiled real (`BUILD SUCCESS`), but N01 Gradle's
`compileKotlin` failed with `Inconsistent JVM Target Compatibility Between Java and Kotlin Tasks`
— `compileJava` defaulted to target `25` (from `jvmToolchain(25)`) while `compileKotlin` was
explicitly set to target `21`, a mismatch the Kotlin Gradle plugin now rejects as a hard error.
N02 was never reached in this run (the script's `set -e` stopped at the N01-Gradle failure, per
its own fail-closed design) — N02's real pass/fail remains genuinely unknown until this is fixed
and the script runs past it; this is not claimed as evidence either way.

Fixed by adding an explicit `java { sourceCompatibility = JavaVersion.VERSION_21;
targetCompatibility = JavaVersion.VERSION_21 }` block, matching `compileJava`'s target to
`compileKotlin`'s and to the Maven sibling's own identical `jvmTarget 21`/`JDK 25` intent — JDK
25 stays the toolchain for both tasks, only the inconsistent target is corrected.

**Second real hosted run (run `50880759186`, head `b7eb974`) fixed the Gradle jvmTarget mismatch
above but found a second real, disclosed defect, this time in N02:** both N01 paths now
genuinely passed (`maven-baseline` real `BUILD SUCCESS`, `gradle-kotlin-dsl` real `BUILD
SUCCESSFUL`), but N02's `test-compile` failed with `Unresolved reference 'asFlow'` in both
`ColdHotSubscriptionProbes.kt` and `CoroutineBridgeProbes.kt` (plus cascading `Unresolved
reference 'it'` errors downstream of that same failed call) — never caught before because this
fixture had never actually been compiled.

Verified the real cause directly rather than guessing: downloaded the actual published
`kotlinx-coroutines-reactor-1.11.0.jar` and `kotlinx-coroutines-reactive-1.11.0.jar` from Maven
Central and read their real class files with `javap -p`. `kotlinx.coroutines.reactor` in 1.11.0
only declares `Flow.asFlux()` (the Flow-to-Flux direction); the Flux-to-Flow direction,
`Publisher<T>.asFlow()`, is declared in `kotlinx.coroutines.reactive.ReactiveFlowKt`, not in the
`reactor` package the two probe files actually imported it from. Confirmed
`kotlinx-coroutines-reactive` is a real `compile`-scope transitive dependency of
`kotlinx-coroutines-reactor` (read directly from its published POM), so this was never a missing
dependency — only the two files' import statements named the wrong package.

Fixed with the minimal one-line-per-file correction: `import kotlinx.coroutines.reactor.asFlow`
→ `import kotlinx.coroutines.reactive.asFlow` in both files. No other line touched; `awaitSingle`/
`awaitSingleOrNull` (genuinely declared in `kotlinx.coroutines.reactor`) were never affected.

**Third real hosted run (run `50883549147`, head `e4e60dd`) fixed the asFlow import above, but
found a third real, disclosed defect in N02 — a silent zero-test run, not a compile failure:**
`mvn test` reported `BUILD SUCCESS` with no `Tests run:` summary line at all. Root cause:
`maven-surefire-plugin`'s own documented default include patterns (`**/Test*.java`,
`**/*Test.java`, `**/*Tests.java`, `**/*TestCase.java`) match none of this fixture's 4 real test
classes — `CoroutineBridgeProbes`, `ResourceCleanupProbes`, `ReactorContextProbes`,
`ColdHotSubscriptionProbes` — all named `*Probes` by design (`README.md`'s own naming), so
surefire silently found zero test classes and reported success having run nothing. This is
exactly the class of false green `n01-n02-real-evidence-verify.sh`'s zero-test check was written
to catch (it did: `n02/surefire-reports/*.xml` correctly reported missing, since surefire never
even wrote a report for a run that found no tests), and it is exactly why N02's own pass/fail
remained an open question through two prior real hosted runs — nothing before this had actually
exercised a single one of the 4 probe classes.

Fixed with an explicit `<includes><include>**/*Probes.java</include></includes>` on
`n02-coroutine-probes/pom.xml`'s `maven-surefire-plugin` configuration — matched against the
compiled class's simple name, independent of the `.kt` source extension (Maven surefire's own
conventional `.java`-suffixed include pattern works the same way against Kotlin-compiled
classes). No class renamed, no test logic touched.

**EA-EAP-Appbase's domain ruling on the 3 real N02 test failures (run `50885398169`, head
`80d392b`): all 3 are probe-contract defects, not Appbase/library findings.** Adjudicated
against the official Reactor and `kotlinx-coroutines-reactor` contracts, not a judgment call
made locally:

1. `ColdHotSubscriptionProbes` — `Sinks.many().multicast().onBackpressureBuffer()` is explicitly
   warm-up capable and buffers emissions made before the first subscriber, so it could never
   demonstrate the value-loss the probe is named for. Replaced with
   `directBestEffort()` (genuinely non-buffering): the pre-subscription `tryEmitNext` now
   asserts `Sinks.EmitResult.FAIL_ZERO_SUBSCRIBER` first, proving the value has nowhere to go,
   before the late-subscriber assertion. The two-subscriber probe was left untouched (it never
   depended on the buggy pre-subscription-emission arrangement).

2. `CoroutineBridgeProbes` — `awaitSingle`'s documented contract is to throw the corresponding
   publisher error; object identity was never part of that contract, and coroutine stack-trace
   recovery may legitimately copy a recoverable exception on its way through suspend/resume.
   Replaced the `assertSame` identity check with assertions that prove no semantic
   wrapping/mapping instead: message unchanged, no wrapper `cause` introduced. Test renamed to
   stop claiming identity preservation.

3. `ReactorContextProbes` — Reactor Context is subscriber-bound and flows from downstream toward
   upstream; supplying a `ReactorContext` element to the upstream `mono(context) {}` builder can
   never make it visible to a later downstream operator's `deferContextual` — that tested the
   wrong direction entirely. Replaced with the real bridge direction: entering
   `withContext(ReactorContext(Context.of(...)))` around an `awaitSingle()` call, with a
   `Mono.deferContextual` read inside that same `Mono` — the arrangement the actual bridge
   contract supports.

None of these are recorded in `FRICTION-LEDGER.md` as product/library defects, per the ruling.
All 3 corrections are probe-arrangement/assertion fixes only; no new third-party dependency, no
change to any of the 4 real named Appbase APIs or their own source. A fresh exact-head hosted
run is required to confirm: both N01 paths green, all 4 N02 probe classes present in the real
surefire XML, 18 non-zero tests (or the accurately updated count if a correction structurally
changed it), zero failures/errors/skips, N03 unchanged.

**Fresh run on head `30c30c5` (run `50888213309`) confirmed 3 of 4 corrections for real, found
one real new content failure in the 4th -- a bug in the correction itself, not a reopened
semantic question:** `ColdHotSubscriptionProbes` (3/3), `ReactorContextProbes` (3/3), and
`ResourceCleanupProbes` (4/4, untouched) all passed real. `CoroutineBridgeProbes` failed 1 of 8:
the just-landed `assertNull(e.cause, ...)` failed with `expected: <null> but was:
java.lang.IllegalStateException: spike-induced failure` -- the real coroutine stack-trace-
recovery mechanism (named in the original domain ruling's own rationale) copies the propagating
exception and sets the ORIGINAL as that copy's `cause`, so `cause` is genuinely not null.

Proposed replacing `assertNull(e.cause)` with `assertSame(original, e.cause)` instead;
EA-EAP-Appbase's final wording ruling rejected that too -- it would just replace one
undocumented identity/topology assumption (no cause) with another (a specific cause chain).
`awaitSingle`'s public contract guarantees the corresponding error's type and message, not a
stable cause graph; coroutine stack-trace recovery's cause chain is an implementation detail.

Final bounded correction: removed the cause assertion entirely. The test now asserts only what
is actually documented -- the caught type is `IllegalStateException` (enforced by the catch
clause) and the message is unchanged -- and is renamed/commented to state plainly that identity
and cause topology are intentionally not asserted, noting the observed copied-exception cause
chain without making it part of the probe contract. No other file/behavior touched.

**Fresh run on head `545c813` (run `50892012458`): real N02 execution is now fully green (18
tests, 0 failures, 0 errors), but `n01-n02-real-evidence-verify.sh` itself failed, silently and
with no diagnostic.** Confirmed from the downloaded run artifact: `mvn test` genuinely passed
(`BUILD SUCCESS`, real console `Tests run: 18, Failures: 0, Errors: 0, Skipped: 0`) across all
four `*Probes` classes. The verify script's own surefire-XML parser died first: its
`grep -o 'tests="[0-9]*" *skipped="[0-9]*" *failures="[0-9]*" *errors="[0-9]*"'` pattern assumed
a fixed attribute order, but the real `<testsuite ...>` order (confirmed from the actual XML) is
`tests, errors, skipped, failures, flakes`. The pattern never matched, so the command
substitution's pipeline failed under `pipefail`, and because it sat in a bare assignment (not
guarded by `if`/`||`) `set -e` aborted the script immediately -- before it ever reached its own
"FATAL" diagnostic. A CI-mechanics bug in the verify script itself, not a new N02 finding.

Fixed by extracting `tests=`, `failures=`, `errors=` independently from each file's
`<testsuite ...>` tag rather than matching one fixed-order combined pattern, with an explicit
`missing+=(...)` message (not a bare silent abort) if any of the three is absent. Verified
directly against the real downloaded evidence from run `50892012458`: now correctly reports
`tests=18 failures=0 errors=0` and exits 0; a synthetic single-failure copy of the same evidence
is still correctly caught and reported, not silently passed.

## 7. N04 coroutine showcase (`examples/tasks-quickstart-reactor-netty`) — bounded isolation scan

N04 (EA-EAP-Appbase ruling, 2026-12-21T21:14:00Z, option (a): Maven-only, no parallel Gradle
build) adds a `kotlinx-coroutines-reactor` showcase to the one existing `examples/` scenario with
any Reactor surface to bridge (`tasks-quickstart-jetty-jersey` has none — see the chosen-example
report in the lane outbox). This module is not part of `spikes/P053-E3078` and is outside
`MANIFEST-BASELINE.md`'s scope (that guard is explicitly N01–N03 only, frozen at the branch
point before any N01 fixture existed) — it is a real, pre-existing example module, not a spike
fixture, so this section records its own bounded scan instead of reusing that guard.

**Scan (`git status --short` / `git diff --stat` against the prior commit):** exactly one
existing file touched — `examples/tasks-quickstart-reactor-netty/pom.xml`, insertions only (79
lines added, 0 removed: Kotlin properties, three test-scoped Kotlin/coroutines dependencies, the
`build-helper-maven-plugin`/`kotlin-maven-plugin` additions) — plus two new files,
`CoroutineShowcaseTest.kt` and this module's own new `README.md`. No change to `Task.java`,
`TasksEndpoint.java`, `TasksQuickstartSmokeTest.java`, `persistence.xml`, the module's
`groupId`/`artifactId`/`version`/`packaging`, or any file outside this one directory. No new
Maven module registered anywhere (this example was never, and is still not, part of the root
reactor or any `<module>` list). No production Kotlin source: the new dependencies and the
Kotlin compiler plugin execution are both `test`-scope/`process-test-sources`-only (see the
pom's own comments). No Gradle file added, per the N04 scope ruling.

**Real version evidence, not a new unverified pairing:** `kotlinx-coroutines-reactor 1.11.0` /
Kotlin `2.5.0` is `PROTOCOL.md` §6's frozen Current row, already real-hosted-green via N02.
`reactor-core 3.6.8` — the exact version that row pairs it against — is confirmed already present
transitively through this module's own existing `appbase-bootstrap-reactor-netty:1.0.0`
dependency (traced directly through its published POM parent chain to `appbase:1.0.0`'s
`reactor.version` property, fetched directly from Maven Central, 2026-12-21): this is not a new,
unverified toolchain combination, it is the same pairing N02/N03 already proved compiles and
runs for real, now applied to a real example instead of a probe fixture.

**"Example, not a supported adapter API":** stated explicitly in `CoroutineShowcaseTest.kt`'s own
class-level comment and in this module's new `README.md`, per the AC4 wording.

## 8. N04 hosted execution job (authorized by EA-EAP-Appbase, 2026-12-21T21:41:00Z)

Source/manual reproduction commands alone are not sufficient N04 evidence -- host builds are
prohibited and AC4 promises a *runnable, deterministic* example, the same reasoning that
produced `n01-n02-real-hosted-evidence` for N01/N02. Adds `n04-coroutine-showcase-evidence` to
the existing public `ci-verify.yml` (no new workflow, no `workflow_dispatch`): checks out the
exact head, verifies it, scope-gates on `git diff` against
`examples/tasks-quickstart-reactor-netty`, `.github/workflows/ci-verify.yml`, and this job's own
two scripts (so an unrelated PR's run pays only for the lightweight checkout+scope-gate steps,
same pattern as N01-N03's jobs — a job whose real steps are all skipped via the scope gate still
reports overall job success, not failure or hang, which is why `summary`'s own `selected` dict
lists this job `True` unconditionally, matching N01-N03's entries there), provisions the same
checksum-verified Maven 3.9.11 pin N01-N03 already use, and runs a real
`mvn -f examples/tasks-quickstart-reactor-netty/pom.xml test` from a clean checkout -- no local
Appbase install needed first, since this example resolves the real *published* `1.0.0`
coordinates from Maven Central, not the in-repo `2.0.0-SNAPSHOT` reactor.

`n04-coroutine-showcase-verify.sh` fails closed on a missing/empty result file, a missing
surefire XML, either required real test class
(`TasksQuickstartSmokeTest`/`CoroutineShowcaseTest`) not reporting a result, a total test count
other than exactly 5 (1 + 4), or any non-zero failures/errors/skips. Parses each `<testsuite ...>`
attribute (`tests`, `failures`, `errors`, `skipped`, `name`) independently rather than matching
one fixed-order combined pattern -- the exact defect class `n01-n02-real-evidence-verify.sh` had
until its own 2026-12-21 fix, not repeated here. Verified locally (pure text processing against
real downloaded N02 surefire XML repurposed as fixture data, not a build step) against both a
synthetic wrong-class/wrong-count case (correctly fails closed, naming both missing required
classes and the wrong total) and a synthetic matching case (correctly reports
`tests=5 failures=0 errors=0 skipped=0` and exits 0) before committing.

**First-run-pending at commit time:** this job has never executed on real hosted infrastructure
yet -- this commit adds it; the fresh automatic run after the next sanctioned push is this job's
first real execution. No showcase behavior (`CoroutineShowcaseTest.kt`,
`TasksEndpoint.java`/`Task.java`/`TasksQuickstartSmokeTest.java`) is touched in this commit;
per EA-EAP-Appbase's instruction, it stays untouched unless that first real run reveals an actual
defect, not adjusted preemptively against a guess.

**CI review correction (EA-EAP-Appbase, 2026-12-21T21:55:00Z) before this job's first real
run:** two defects found in the two new N04 scripts before either ever executed on hosted
infrastructure, both fixed:

1. `n04-coroutine-showcase-verify.sh` used `find "$surefire_reports_dir" -maxdepth 1 -name
   '*.xml' -print -quit` as an existence probe -- the owner rule against `find`/BFS is
   categorical, not limited to unbounded/recursive invocations. Replaced with a `nullglob`-backed
   array expansion (`shopt -s nullglob; files=("$dir"/*.xml); shopt -u nullglob`) that invokes no
   `find` at all. Re-verified locally against both the real-matching and the missing-directory
   case: identical behavior to before.
2. `n04-coroutine-showcase-run.sh` called `exit 1` in the Maven failure branch, before ever
   reaching the surefire-reports copy step below it -- meaning a genuinely failing real test run
   would leave the `always()`-gated verifier/uploader with no partial XML to inspect at all,
   defeating the point of running them unconditionally. Fixed by capturing the real `mvn` exit
   status via `|| test_status=$?` (exempt from `set -e`, same pattern as every other captured
   pipeline status in this spike's scripts), always running the copy step regardless of that
   status, and only exiting with the captured status at the very end. Verified locally with a
   simulated failing `mvn`: the fix now copies the real (simulated) surefire XML and still
   correctly propagates the nonzero exit code.

## 9. N05 JMH bridge-overhead fixture and hosted job (correction, 2026-12-21T23:18:00Z)

**Correction to an earlier scope ruling, not new scope:** my own prior N05 ruling (recorded as
"option (b), doc-only; no adapter/benchmark expansion," acted on in `N05-DECISION.md` at commits
`73d4b62`/`d464bd9`) was wrong. The merged Plan
(`docs/superpowers/plans/P053-E3078-Kotlin-Integration-Investigation-2026-12-01-Plan.md`, N05
section, fetched directly from the planning repo and re-read in full before any file was
touched) is explicit: a committed JMH harness with 1/32 concurrent logical consumers, 5 warmup
iterations, 3 forks, 10 measurement iterations, Throughput and SampleTime modes, GC allocation
profiling, pinned metadata, and raw JSON/CSV with confidence/error bars is already-approved N05
scope, not a separately-approved follow-on. `N05-DECISION.md` is intentionally left unrevised by
this commit -- it is revised only after this job's first real hosted result exists, per the
correcting ruling.

**New standalone fixture:** `spikes/P053-E3078/fixtures/n05-jmh-bridge-overhead/` -- not a
module of the root reactor (no `<module>` entry references it), not installed, not deployed, not
published; `groupId com.viveworks.appbase.spike`, same non-colliding convention as N01-N04.
Registered in both `build.sh`'s `EXCLUDED_TREES` and `docs/api-inventory/classification.json`'s
`excluded_trees`, exact per-directory (not the shared parent `spikes/P053-E3078/fixtures`, per
the same `is_excluded_tree()` full-directory/top-level-segment matching rule section 5 above
already documents) -- the identical, already-proven registration pattern N01-N03 used, not a new
mechanism. No generated-inventory drift found; this fixture introduces no new top-level module
group and does not touch `module_groups`.

**6 benchmark arms**, all against an in-memory fixed payload (`"n05-jmh-fixed-payload"` /
16-element list) -- no network, no disk, no database anywhere in any arm, per the Plan's
"separated from remote I/O": `noop` (pure JMH harness-overhead baseline), `reactorMonoBlock` and
`reactorFluxCollect` (direct-Reactor fixed-payload controls -- two kinds of control, matching
"no-op and fixed-payload controls" as two distinct requirements, not one), `coroutineAwaitSingle`,
`coroutineAwaitSingleOrNull`, `coroutineAsFlow` (the three named bridge entry points). Benchmark
classes are Java (JMH's bytecode generator targets `javac`); the fixture's one Kotlin file
(`BridgeInvocations.kt`) exposes the three coroutine entry points as blocking, Java-callable
static methods, no hand-rolled bridge -- `asFlow` is `kotlinx.coroutines.reactive.asFlow`, not
`.reactor`, the same real fact N02's probes already established via direct `javap` inspection.

**Hosted job `n05-jmh-bridge-overhead-evidence`** added to the existing public `ci-verify.yml`
(no new workflow, no `workflow_dispatch`): scope-gated on a diff against this fixture's
directory and its own 2 scripts, provisions the same checksum-verified JDK 25/Maven 3.9.11 every
other N0x job uses, builds the fixture's shaded executable jar (`maven-shade-plugin`, Main-Class
`org.openjdk.jmh.Main`), then runs the frozen protocol as two full JMH invocations (`-t 1`,
`-t 32`), each with `-wi 5 -i 10 -f 3 -prof gc -rf json -foe true` and the class-level
`@BenchmarkMode({Throughput, SampleTime})` covering both modes per invocation (not a separate
pass per mode). `-w 1s -r 1s` (iteration duration) is this fixture's own disclosed choice for a
parameter the Plan names only by count, not duration -- not a substitution for any Plan-specified
count. `timeout-minutes: 90` on the job, deliberately long: 6 arms x 2 modes x 2 thread-counts x
3 forks x 15 one-second iterations is a genuinely long real measurement, not padding.

`n05-jmh-bridge-overhead-verify.sh` fails closed (via Python's `json` module -- inherently
order-independent, so this script does not repeat the fixed-attribute-order defect
`n01-n02-real-evidence-verify.sh` had) if either thread-count's result file is
missing/empty/invalid JSON, if any of the 6 benchmark names or both modes are absent, if any
entry lacks `primaryMetric.score`, `primaryMetric.scoreError` (the confidence/error bar), or a
`gc.alloc.*` secondary metric (the allocation-profiling evidence) -- fail-closed logic tested
locally against both a synthetic complete-and-matching case (passes, derives a 24-row CSV
summary from the same JSON, no re-run) and a synthetic incomplete case (missing benchmarks,
missing mode, missing scoreError, missing gc.alloc -- all four gap categories correctly named)
before committing. `n05-jmh-bridge-overhead-run.sh` captures build status and run status
separately and always writes its PASS/FAIL marker files regardless of which step failed, same
"preserve partial artifacts on failure" discipline the N04 job's own CI-review correction
established.

**Scan (`git status --short` against the prior commit):** exactly 3 new files under the new
fixture's own tree (`README.md`, `pom.xml`, `src/main/kotlin/.../BridgeInvocations.kt`,
`src/main/java/.../BridgeOverheadBenchmarks.java` -- 4 new files total) plus the 2 new CI scripts,
1 edited workflow file, 2 edited isolation-registration files (`build.sh`,
`classification.json`), and the N03 README's stale-text correction (section 10 below). No
existing Java/Kotlin production file touched; no new reactor module; no new Gradle file.

**First-run-pending at commit time:** this job has never executed on real hosted infrastructure
yet -- this commit adds it; the fresh automatic run after the next sanctioned push is this job's
first real execution. `N05-DECISION.md` is not revised in this commit; it is revised only after
real measured throughput/allocation results exist, per the correcting ruling.

## 10. N03 README correction (2026-12-21T23:18:00Z)

`spikes/P053-E3078/fixtures/n03-compat-matrix/README.md`'s "Not yet covered" section (dependency-
resolution output, ABI dumps/checks, binary-compatibility results, "whether any of the 4
fixtures' builds actually succeed at all") was stale -- contradicted by this file's own section 6
above, which already documents the fourth, corrected hosted run's real success on every one of
those points. Corrected to state the real covered state plainly, re-verified directly against
the actual run-50910449325-attempt-2 evidence (not assumed from this file's own prior narrative):
downloaded the real `n03-compat-matrix-evidence-d464bd9...` artifact and confirmed its
`maven-min/dependency-tree.txt` / `maven-current/dependency-tree.txt` genuinely show
`kotlin-stdlib:2.4.0`/`2.5.0` and `reactor-core:3.6.8` winning Maven's nearest-declaration-wins
conflict resolution over `kotlinx-coroutines-reactor`'s older transitive declarations, before
writing that specific claim into the corrected README -- not asserted from the general Maven
resolution rule alone. Preserved, as instructed: dependency resolution, compilation, source
identity, and ABI/cross-row `jdeps` linkage evidence are all real and passed; behavioral
opposite-runtime substitution genuinely did not run and still does not, and the corrected text
says so explicitly rather than implying it was covered.

## 11. N05 pre-results review fixes (2026-12-21T23:50:00Z)

EA-EAP-Appbase reviewed exact commit `5640de0` (section 9/10 above) before any push and withheld
it with five load-bearing fixes, all applied in the successor commit this section documents:

1. **Control/bridge arm equivalence.** `reactorMonoBlock` and `reactorFluxCollect` previously
   called `.block()` directly, with no `runBlocking` wrapper, while every bridge arm already ran
   inside one. That asymmetry attributed the whole coroutine-builder/event-loop cost to the
   bridge arms, not the Plan's *incremental* bridge overhead. Fixed by adding two new
   `BridgeInvocations.kt` statics (`viaRunBlockingMonoBlock`, `viaRunBlockingFluxCollect`), each
   wrapping the same direct-Reactor call in an identical `runBlocking { ... }`, and routing both
   control benchmark methods through them. The only remaining difference per pair is now exactly
   one call: `.block()` vs. `.awaitSingle()`/`.awaitSingleOrNull()`, and `.collectList().block()`
   vs. `.asFlow().toList()`.
2. **Independent recalculation, committed before any real run.** New
   `.github/scripts/n05-jmh-bridge-overhead-recalculate.py`, consuming only the two raw JMH JSON
   files. Predeclares exactly 3 pairs (`reactorMonoBlock` vs. `coroutineAwaitSingle`/
   `coroutineAwaitSingleOrNull`; `reactorFluxCollect` vs. `coroutineAsFlow`), evaluated separately
   per thread count (6 rows), producing throughput-regression and allocation-increase percentages
   gated at 10%/15% plus a descriptive (non-gated) sample-time delta -- 18 rows total, 12 of them
   threshold rows. A threshold **miss** is valid, complete evidence and exits 0; only missing,
   invalid, or incomparable data (a missing benchmark/mode row, a non-numeric score, a scoreUnit
   mismatch within a pair, or a zero denominator -- each handled explicitly, never divided through
   silently) exits 1. Functionally tested against a synthetic complete case (18 rows, exits 0,
   writes `recalculation.json`/`.csv`) and a synthetic incomplete case (missing thrpt rows, a
   missing `gc.alloc.rate.norm` key, a scoreUnit mismatch -- all three categories correctly named,
   exits 1) before being wired into the verify script.
3. **Strengthened fail-closed verification.** `n05-jmh-bridge-overhead-verify.sh` now requires,
   per results file: exactly 12 unique `(benchmark, mode)` rows (no duplicates, no extras --
   previously only a subset/missing check); each entry's JMH `threads` field equals the filename's
   1/32 value; `warmupIterations=5`, `measurementIterations=10`, `forks=3`,
   `warmupTime`/`measurementTime` both exactly `"1 s"` (confirmed directly from JMH 1.37's own
   `TimeValue.toString()` source -- `time + " " + tuToString(timeUnit)`, `"s"` for `SECONDS` --
   not assumed); the exact `gc.alloc.rate.norm` key (see point 5 below) with a numeric score, not
   a substring match; and a required, validated recalculation step (nonzero exit fails the job
   closed; a successful recalculation's own shape -- 18 rows, 12 threshold rows, an empty `errors`
   list -- is independently re-checked, not merely trusted on exit code alone). Functionally
   re-tested against the original synthetic good/bad cases plus a new synthetic case specifically
   exercising every new check (a `threads` mismatch, a `forks` mismatch, a `warmupIterations`
   mismatch, a duplicate `(benchmark, mode)` row, a dropped row, and an unexpected 13th row) --
   every one of the seven distinct new failure modes was correctly named in the output.
4. **Real environment evidence.** `n05-jmh-bridge-overhead-run.sh` now captures `lscpu` (CPU
   model/topology) and `/etc/os-release` (OS release) with explicit `WARNING:` fallback text if
   either is unavailable on a given runner, alongside the existing JDK/Maven version capture
   (`nproc`/`uname -a` alone, the prior state, was not the Plan's CPU/OS metadata). Also runs the
   fixture's own real `mvn dependency:tree` and greps the actually-resolved
   `kotlin-stdlib`/`kotlinx-coroutines-core`/`reactor-core`/`jmh-core` lines into `metadata.txt` --
   what Maven actually resolved, not just what `pom.xml` requested, the same discipline section 10
   above used for the N03 README's dependency claim. The captured CPU/OS is labeled explicitly as
   hosted-runner evidence, not a dedicated or permanently "pinned" benchmark host. The new
   `dependency:tree` step is guarded (`|| dep_tree_status=$?`) so a transient resolution failure
   (the same genre N03 hit) writes `FAIL` to `build-result.txt` and preserves the partial
   `metadata.txt`/`dependency-tree.txt` rather than aborting silently under `set -e` -- verified
   with a simulated failing `mvn dependency:tree`: partial evidence preserved, `FAIL` written,
   exit code propagated.
5. **`maven-compiler-plugin` pinned explicitly.** Added `<maven-compiler-plugin.version>3.16.0
   </maven-compiler-plugin.version>` (the real latest *stable* release on Maven Central --
   `4.0.0-beta-5` is newer but a beta, deliberately not pinned here, fetched directly from
   `repo1.maven.org`'s `maven-metadata.xml`) and an explicit `<version>` element on the plugin
   declaration, so Java 25 compilation no longer depends on Maven's own default lifecycle-bound
   plugin version. Re-validated: `xmllint --noout` still passes on `pom.xml` after this and the
   earlier `--`-in-comment fix.

All five fixes were functionally tested end to end using stubbed `mvn`/`java` executables standing
in for the real toolchain (no real build or benchmark run was executed locally, per the standing
no-local-build rule) -- this exercises the shell scripts' own control flow (exit-code propagation,
evidence preservation, verify/recalculate wiring), not real JMH measurements, which only exist
after a real hosted run. `N05-DECISION.md` remains unrevised by this commit, same as section 9.

## 12. N05 second review -- three narrow fail-closed fixes (2026-12-22T00:18:00Z)

The second review accepted the comparison methodology and the committed recalculation script as
correct, and withheld push on the prior commit for three narrow fail-closed gaps:

1. **Metadata and resolved-dependency checks were advisory, not fail-closed.** Previously, a
   missing resolved dependency in `n05-jmh-bridge-overhead-run.sh`'s `mvn dependency:tree` grep
   only printed a non-blocking `WARNING:` line, so a build with incomplete dependency metadata
   could still report an overall PASS. Fixed by replacing the combined grep with a per-coordinate
   fail-closed loop: any of `kotlin-stdlib`/`kotlinx-coroutines-core`/`reactor-core`/`jmh-core`
   missing from the real `dependency:tree` output now writes `FAIL` to `build-result.txt`, names
   the exact missing coordinate, and exits 1 -- verified with a simulated `mvn` stub that omits
   the `reactor-core` line. `n05-jmh-bridge-overhead-verify.sh` was independently strengthened to
   not merely trust that flag: it now separately requires `maven-version.txt` (exact
   `Apache Maven 3.9.11` match), `jmh/metadata.txt` (presence of all seven expected section
   headers -- JDK, Maven, os-release, `uname -a`, `lscpu`, `nproc`, and the resolved-dependency
   section), and `jmh/dependency-tree.txt` (non-empty, with all four coordinates present as
   resolved `:jar:<version>:` entries) -- verified four ways: a clean success-path evidence
   directory passes end to end; a copy with the `lscpu` section line stripped out fails with the
   exact new section-missing message even though `build-result.txt`/`run-result.txt` still say
   PASS, proving the independent re-check; a copy with `dependency-tree.txt` emptied fails with
   the missing/empty message; and the dependency-incomplete simulated run's own evidence fails at
   the earlier `build-result.txt` check, since the run script itself now fails closed first.
2. **Allocation recalculation discarded the real unit and hard-coded `B/op`; primary units were
   read but never validated against the real JMH format.** Before trusting any "exact match"
   requirement on `gc.alloc.rate.norm`'s unit or on the primary `scoreUnit`, the real JMH 1.37
   source was fetched directly from GitHub and read line by line (`GCProfiler.java`,
   `JSONResultFormat.java`, `ThroughputResult.java`, `SampleTimeResult.java`) to confirm, rather
   than assume: the JSON key is plainly `gc.alloc.rate.norm` with no middle-dot prefix (the prefix
   is only added by JMH's console report, not its JSON); and with `@OutputTimeUnit(MICROSECONDS)`,
   `thrpt` rows carry exactly `ops/us` and `sample` rows carry exactly `us/op`. With those exact
   values confirmed from source, `n05-jmh-bridge-overhead-recalculate.py` now reads the real
   `secondaryMetrics["gc.alloc.rate.norm"].scoreUnit` instead of hard-coding `B/op`, requires it
   non-empty, and requires the direct and bridge sides of a pair to report matching allocation
   units before computing the allocation delta; it also now requires each primary `scoreUnit` be
   non-empty and, per mode, exactly `ops/us` (thrpt) or `us/op` (sample) -- any other value fails
   with the real unexpected unit named, rather than silently comparing mismatched units. Verified
   against the pre-existing good/bad synthetic cases (now failing with the new specific unit
   message instead of the old generic one) and a new synthetic case built specifically to exercise
   a mismatched allocation unit (`KB/op` vs `B/op`) and an empty allocation unit -- both produced
   distinct, accurate error messages and exit 1; the original good synthetic case still passes
   (exit 0, 18 rows, threshold gates correctly `False` from the synthetic data).
3. **Scope gate did not cover the recalculation script itself.** Added
   `.github/scripts/n05-jmh-bridge-overhead-recalculate.py` to the `n05-jmh-bridge-overhead-evidence`
   job's path-scope gate in `.github/workflows/ci-verify.yml`, so a future change to the
   calculation contract alone (with no fixture or script change) still triggers the evidence job.
   Re-validated via the same YAML-parse/drift-guard/summary-logic replay used for every earlier
   addition to this gate.

All current formulas, exact cardinality/parameter checks, the common `runBlocking` controls, and
the threshold-miss-is-valid-evidence behavior (a real percentage exceeding the 10%/15% gate is
legitimate, complete evidence and must not fail the job; only missing/invalid/incomparable data
fails closed) are unchanged by this section. `N05-DECISION.md` remains unrevised.
