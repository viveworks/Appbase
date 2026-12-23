# P053-E3078 manifest-equality baseline

Recorded at `viveworks/Appbase` `develop`@`804849a37c7e57dd293f47cdac5f1a87c2d4fe48`
(the branch-point commit for `P09-E3078-kotlin-integration-investigation`), before any N01
fixture file existed.

## Scope

Every `pom.xml` in the tree (root + every module, 64 files total at the branch point), including
the BOM (`appbase-bom/pom.xml`) and any deploy/release profile. No other file is in scope for
this guard — it exists only to prove the spike fixtures never register themselves as, or mutate,
a real reactor module, BOM entry, or deploy profile.

## Baseline

- File list digest (`git ls-files '*/pom.xml' | sort | sha256sum`): `35190b0dcc043a43ac97ebd98ebde16597e6a875393f03adacaf842f8411b556`
- Content digest (`{ sha256sum pom.xml; git ls-files '*/pom.xml' | sort | xargs sha256sum; } | sha256sum`): `e90c9a63a5d5ea6b33d030ee94bcbfd7a4cc196d5b5a726ca7a64d0e9be2edcf`
- File count: 64 module `pom.xml` files + the root `pom.xml`.

## Check command (run after every N01–N03 commit)

```sh
git ls-files '*/pom.xml' | sort | sha256sum            # must equal the file-list digest above
{ sha256sum pom.xml; git ls-files '*/pom.xml' | sort | xargs sha256sum; } | sha256sum  # must equal the content digest above
```

Both must still match after adding every spike fixture file. A mismatch means a fixture
accidentally became a reactor module (new `pom.xml` matched by the glob, or an existing one
edited) and the commit must be fixed before proceeding — this guard exists specifically to make
that violation mechanically detectable rather than caught only by manual review.

`spikes/P053-E3078/fixtures/*/pom.xml` and `spikes/P053-E3078/fixtures/*/build.gradle.kts` are
**intentionally outside this glob's reactor meaning** only because they are never referenced by
any `<module>` entry in the root or any parent `pom.xml` — see `ISOLATION.md` for the mechanical
proof of that, not just the naming coincidence.
