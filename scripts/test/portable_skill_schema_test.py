#!/usr/bin/env python3
"""Validator-backed positive and mutation tests for portable-skill v1."""

from __future__ import annotations

import copy
import json
import re
import sys
from pathlib import Path, PurePosixPath
from typing import Callable

try:
    import jsonschema
except ImportError as error:  # Fail closed: syntax-only checks are not schema validation.
    raise SystemExit("portable-skill schema fixture: FAIL: python jsonschema is required") from error


ROOT = Path(__file__).resolve().parents[2]
SCHEMA = ROOT / "appbase-codeagents/schema/portable-skill-v1.schema.json"
PACKAGE = ROOT / "appbase-codeagents/claude/skills/add-appbase-service"
MANIFEST = PACKAGE / "portable-skill.json"
ID = re.compile(r"^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$")
SEMVER = re.compile(
    r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)"
    r"(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$"
)


def duplicate_ids(items: object, collection: str) -> list[str]:
    if not isinstance(items, list):
        return []
    seen: set[str] = set()
    errors: list[str] = []
    for item in items:
        if not isinstance(item, dict) or not isinstance(item.get("id"), str):
            continue
        item_id = item["id"]
        if item_id in seen:
            errors.append(f"duplicate-id:{collection}:{item_id}")
        seen.add(item_id)
    return errors


def local_target(value: object, field: str) -> tuple[Path | None, list[str]]:
    if not isinstance(value, str) or not value or "\\" in value:
        return None, [f"unsafe-path:{field}"]
    path = PurePosixPath(value)
    if path.is_absolute() or ".." in path.parts:
        return None, [f"unsafe-path:{field}"]
    target = PACKAGE.joinpath(*path.parts)
    if not target.is_file():
        return target, [f"missing-target:{field}:{value}"]
    return target, []


def semantic_errors(manifest: dict[str, object]) -> list[str]:
    """Validate cross-field and filesystem rules JSON Schema cannot express."""
    errors: list[str] = []
    errors.extend(duplicate_ids(manifest.get("references"), "references"))
    errors.extend(duplicate_ids(manifest.get("placeholders"), "placeholders"))

    interaction = manifest.get("interaction", {})
    inputs = interaction.get("inputs", []) if isinstance(interaction, dict) else []
    errors.extend(duplicate_ids(inputs, "inputs"))
    input_ids = {
        item["id"] for item in inputs
        if isinstance(item, dict) and isinstance(item.get("id"), str)
    }

    _, target_errors = local_target(manifest.get("entrypoint"), "entrypoint")
    errors.extend(target_errors)

    references = manifest.get("references", [])
    reference_ids: set[str] = set()
    if isinstance(references, list):
        for index, reference in enumerate(references):
            if not isinstance(reference, dict):
                continue
            reference_id = reference.get("id")
            if isinstance(reference_id, str):
                reference_ids.add(reference_id)
            _, target_errors = local_target(reference.get("path"), f"references[{index}].path")
            errors.extend(target_errors)

    placeholders = manifest.get("placeholders", [])
    placeholder_ids: set[str] = set()
    placeholder_tokens: set[str] = set()
    if isinstance(placeholders, list):
        for placeholder in placeholders:
            if not isinstance(placeholder, dict):
                continue
            placeholder_id = placeholder.get("id")
            token = placeholder.get("token")
            if isinstance(placeholder_id, str):
                placeholder_ids.add(placeholder_id)
            if isinstance(token, str):
                if token in placeholder_tokens:
                    errors.append(f"duplicate-token:{token}")
                placeholder_tokens.add(token)

    if isinstance(references, list):
        for reference in references:
            if not isinstance(reference, dict):
                continue
            reference_id = reference.get("id", "<unknown>")
            used = reference.get("placeholders", [])
            if isinstance(used, list):
                for placeholder_id in used:
                    if placeholder_id not in placeholder_ids:
                        errors.append(f"undeclared-placeholder:{reference_id}:{placeholder_id}")

    if isinstance(inputs, list):
        for item in inputs:
            if not isinstance(item, dict):
                continue
            condition = item.get("when")
            if isinstance(condition, dict) and condition.get("input") not in input_ids:
                errors.append(f"broken-input-reference:{item.get('id')}:{condition.get('input')}")

    routes = manifest.get("dispatch", [])
    if isinstance(routes, list):
        for index, route in enumerate(routes):
            if not isinstance(route, dict):
                continue
            if route.get("selector") not in input_ids:
                errors.append(f"broken-selector:dispatch[{index}]:{route.get('selector')}")
            if route.get("reference") not in reference_ids:
                errors.append(f"broken-reference:dispatch[{index}]:{route.get('reference')}")

    workflow = manifest.get("workflow", {})
    steps = workflow.get("steps", []) if isinstance(workflow, dict) else []
    errors.extend(duplicate_ids(steps, "workflow.steps"))
    step_map = {
        item["id"]: item for item in steps
        if isinstance(item, dict) and isinstance(item.get("id"), str)
    }
    entry = workflow.get("entryStep") if isinstance(workflow, dict) else None
    if entry not in step_map:
        errors.append(f"broken-workflow-entry:{entry}")

    for step_id, step in step_map.items():
        next_steps = step.get("next", [])
        if isinstance(next_steps, list):
            for target in next_steps:
                if target not in step_map:
                    errors.append(f"broken-step-reference:{step_id}:{target}")

    reachable: set[str] = set()
    visiting: set[str] = set()
    visited: set[str] = set()

    def visit(step_id: str) -> None:
        if step_id in visiting:
            errors.append(f"workflow-cycle:{step_id}")
            return
        if step_id in visited or step_id not in step_map:
            return
        visiting.add(step_id)
        reachable.add(step_id)
        next_steps = step_map[step_id].get("next", [])
        if isinstance(next_steps, list):
            for target in next_steps:
                if isinstance(target, str):
                    visit(target)
        visiting.remove(step_id)
        visited.add(step_id)

    if isinstance(entry, str):
        visit(entry)
    for step_id in sorted(set(step_map) - reachable):
        errors.append(f"unreachable-step:{step_id}")

    return sorted(set(errors))


def schema_errors(
    validator: jsonschema.Draft202012Validator,
    manifest: dict[str, object],
) -> list[str]:
    return sorted({f"schema:{error.validator}" for error in validator.iter_errors(manifest)})


def all_errors(
    validator: jsonschema.Draft202012Validator,
    manifest: dict[str, object],
) -> list[str]:
    return schema_errors(validator, manifest) + semantic_errors(manifest)


def mutation(
    name: str,
    source: dict[str, object],
    validator: jsonschema.Draft202012Validator,
    change: Callable[[dict[str, object]], None],
    expected: str,
) -> None:
    candidate = copy.deepcopy(source)
    change(candidate)
    errors = all_errors(validator, candidate)
    if not any(error.startswith(expected) for error in errors):
        raise AssertionError(f"{name} was not rejected as {expected}; errors={errors}")


def main() -> int:
    schema = json.loads(SCHEMA.read_text(encoding="utf-8"))
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
    jsonschema.Draft202012Validator.check_schema(schema)
    validator = jsonschema.Draft202012Validator(
        schema,
        format_checker=jsonschema.Draft202012Validator.FORMAT_CHECKER,
    )

    positive_errors = all_errors(validator, manifest)
    if positive_errors:
        raise AssertionError(f"checked-in manifest is invalid: {positive_errors}")
    if not ID.fullmatch(str(manifest.get("name", ""))):
        raise AssertionError("name is not a portable skill ID")
    if not SEMVER.fullmatch(str(manifest.get("version", ""))):
        raise AssertionError("version is not semantic")

    cases: list[tuple[str, Callable[[dict[str, object]], None], str]] = [
        ("unknown fields", lambda item: item.update({"runtime": "invented"}), "schema:additionalProperties"),
        ("duplicate IDs", lambda item: item["references"].append(copy.deepcopy(item["references"][0])), "duplicate-id:references"),
        ("broken references", lambda item: item["dispatch"][0].update({"reference": "missing"}), "broken-reference"),
        ("cycles", lambda item: item["workflow"]["steps"][-1]["next"].append("elicit"), "workflow-cycle"),
        ("unreachable steps", lambda item: item["workflow"]["steps"].append({"id": "orphan", "kind": "terminal", "next": []}), "unreachable-step"),
        ("missing targets", lambda item: item["references"][0].update({"path": "missing-recipe.md"}), "missing-target"),
        ("undeclared placeholders", lambda item: item["references"][0]["placeholders"].append("not-declared"), "undeclared-placeholder"),
        ("missing dispositions", lambda item: item["references"][0].pop("disposition"), "schema:required"),
        ("unclassified dispositions", lambda item: item["references"][0].update({"disposition": "unclassified"}), "schema:enum"),
        ("incompatible versions", lambda item: item.update({"schemaVersion": "2.0"}), "schema:const"),
        ("unsafe paths", lambda item: item.update({"entrypoint": "../SKILL.md"}), "schema:pattern"),
    ]
    for name, change, expected in cases:
        mutation(name, manifest, validator, change, expected)

    print("portable-skill schema engine: PASS (draft 2020-12)")
    print("portable-skill semantic validation: PASS")
    print("negative mutations rejected: " + ", ".join(name for name, _, _ in cases))
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (AssertionError, json.JSONDecodeError, OSError, jsonschema.SchemaError) as error:
        print(f"portable-skill schema fixture: FAIL: {error}", file=sys.stderr)
        sys.exit(1)
