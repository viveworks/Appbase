#!/usr/bin/env python3
"""Dependency-free conformance checks for the portable-skill v1 fixture."""

import json
import re
import sys
from pathlib import Path, PurePosixPath


ROOT = Path(__file__).resolve().parents[2]
SCHEMA = ROOT / "appbase-codeagents/schema/portable-skill-v1.schema.json"
PACKAGE = ROOT / "appbase-codeagents/claude/skills/add-appbase-service"
MANIFEST = PACKAGE / "portable-skill.json"
ID = re.compile(r"^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$")
SEMVER = re.compile(r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$")


def fail(message: str) -> None:
    raise AssertionError(message)


def relative_file(value: object, field: str) -> Path:
    if not isinstance(value, str) or not value or "\\" in value:
        fail(f"{field} must be a non-empty POSIX path")
    path = PurePosixPath(value)
    if path.is_absolute() or ".." in path.parts:
        fail(f"{field} must stay inside the package")
    resolved = PACKAGE.joinpath(*path.parts)
    if not resolved.is_file():
        fail(f"{field} does not resolve to a file: {value}")
    return resolved


def main() -> int:
    schema = json.loads(SCHEMA.read_text(encoding="utf-8"))
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))

    if schema.get("$schema") != "https://json-schema.org/draft/2020-12/schema":
        fail("schema must use JSON Schema draft 2020-12")
    if manifest.get("schemaVersion") != "1.0":
        fail("fixture must select portable-skill schema 1.0")
    if not ID.fullmatch(manifest.get("name", "")):
        fail("name is not a portable skill ID")
    if not SEMVER.fullmatch(manifest.get("version", "")):
        fail("version is not semantic")
    relative_file(manifest.get("entrypoint"), "entrypoint")

    references = manifest.get("references")
    if not isinstance(references, list) or len(references) != 6:
        fail("the as-is package must inventory exactly six recipe references")
    reference_ids = []
    for index, reference in enumerate(references):
        if not isinstance(reference, dict):
            fail(f"references[{index}] must be an object")
        reference_id = reference.get("id", "")
        if not ID.fullmatch(reference_id):
            fail(f"references[{index}].id is invalid")
        reference_ids.append(reference_id)
        relative_file(reference.get("path"), f"references[{index}].path")
        if reference.get("status") not in {"tested", "partially-tested", "experimental"}:
            fail(f"references[{index}].status is invalid")
    if len(set(reference_ids)) != len(reference_ids):
        fail("reference IDs must be unique")

    interaction = manifest.get("interaction", {})
    inputs = interaction.get("inputs", [])
    input_ids = [item.get("id") for item in inputs if isinstance(item, dict)]
    if len(input_ids) != 8 or len(set(input_ids)) != 8:
        fail("the as-is ordered interaction must inventory eight unique inputs")
    if interaction.get("mode") != "ordered":
        fail("the as-is interaction must remain ordered")
    if interaction.get("confirmation", {}).get("required") is not True:
        fail("repository mutation must retain the confirmation gate")

    routes = manifest.get("dispatch", [])
    for index, route in enumerate(routes):
        if route.get("selector") not in input_ids:
            fail(f"dispatch[{index}] selects an unknown input")
        if route.get("reference") not in reference_ids:
            fail(f"dispatch[{index}] selects an unknown reference")

    capabilities = manifest.get("capabilities", [])
    expected = {"filesystem-read", "filesystem-write", "network-read", "process-execution"}
    if set(capabilities) != expected or len(capabilities) != len(expected):
        fail("capabilities must truthfully inventory the existing recipes")

    neutral = SCHEMA.read_text(encoding="utf-8") + MANIFEST.read_text(encoding="utf-8")
    for runtime_key in ("discoveryPath", "installPath", "runtime"):
        if f'"{runtime_key}"' in neutral:
            fail(f"runtime-specific field leaked into portable contract: {runtime_key}")

    print("portable-skill schema fixture: PASS")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (AssertionError, json.JSONDecodeError, OSError) as error:
        print(f"portable-skill schema fixture: FAIL: {error}", file=sys.stderr)
        sys.exit(1)
