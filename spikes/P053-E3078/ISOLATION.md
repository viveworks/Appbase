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
