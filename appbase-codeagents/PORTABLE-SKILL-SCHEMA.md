# Portable skill schema v1

`schema/portable-skill-v1.schema.json` defines a runtime-neutral manifest for the Markdown skill
packages shipped in this directory. The contract describes content and behavior; it does not define
where any particular agent runtime discovers, installs, or enables that content.

## Current package inventory

At the `7a0b2ba5bb85191c819ab94017564fcfa917a2fc` baseline,
`claude/skills/add-appbase-service/` contains one 90-line entrypoint and six recipe references (3,141
lines total). The entrypoint asks eight ordered questions, requires a confirmation before writing, and
dispatches by layer. Three recipes are marked tested, one partially tested, and two experimental. All
six as-is recipes have the explicit `retained` migration disposition; every inventoried recipe must be
classified as `retained`, `replaced`, or `owner-approved-retired`.

The package declares repository reads and writes, read-only network lookup for library candidates, and
process execution. These are declarations for a runtime or reviewer; the v1 schema grants no
permission and executes nothing.

The as-is dispatch table has a `Container` recipe but the layer question does not offer `Container`.
The manifest records both facts without silently repairing the behavior. A behavioral correction is a
separate change.

## Existing consumers and boundary

- `docs/user-guide/08-agent-integration.md` documents the entrypoint and six recipes.
- `scripts/test/user_guide_test.sh` checks that the package directory and guide reference exist.
- `.gitignore` reserves a runtime-specific discovery entry, but the baseline has no tracked
  `.claude/skills/add-appbase-service` entry. Therefore runtime discovery is not an as-is consumer at
  this revision.

The sibling `portable-skill.json` is the v1 instance for the existing package. It remains beside the
current content to avoid moving recipes or changing runtime discovery in N01. Runtime adapters,
content migration, generated discovery targets, and additional skills belong to later slices.

## Versioning and invariants

- `schemaVersion` versions the manifest contract. V1 is `1.0` and rejects unknown fields.
- `version` versions the skill package independently and uses semantic versioning.
- Entrypoint and reference paths are package-relative POSIX paths. Absolute paths, backslashes, and
  parent traversal are invalid.
- Reference IDs, input IDs, and dispatch references are stable machine-readable keys.
- Every reference inventory row has a closed migration disposition. Missing or unclassified
  dispositions are invalid.
- Workflow step IDs form one acyclic graph in which every step is reachable from `entryStep` and
  every edge names a declared step.
- Recipe placeholder IDs must resolve to declarations in the manifest; duplicate IDs and tokens are
  invalid.
- A manifest must require an explicit confirmation gate before mutations.
- Consumers must reject unsupported major schema versions instead of guessing.

The schema deliberately contains no runtime or vendor discovery keys. A runtime adapter may consume a
validated manifest, but its install location and enablement rules are outside this contract.

Run `python3 scripts/test/portable_skill_schema_test.py` for draft-2020-12 engine validation,
cross-field/filesystem validation, and the deterministic negative mutation set. The check fails closed
when the Python `jsonschema` package is unavailable; JSON parsing alone is not schema validation.
