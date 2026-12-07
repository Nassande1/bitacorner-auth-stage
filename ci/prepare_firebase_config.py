#!/usr/bin/env python3
"""Inject isolated Firebase client values from environment without logging them."""
from pathlib import Path
import os
import re
import sys
from xml.sax.saxutils import escape

ENV_TO_RESOURCE = {
    "BITACORNER_FIREBASE_APP_ID": ("firebase_application_id", "REPLACE_WITH_FIREBASE_APP_ID", re.compile(r"1:\d+:android:[0-9a-fA-F]+\Z")),
    "BITACORNER_FIREBASE_API_KEY": ("firebase_api_key", "REPLACE_WITH_FIREBASE_API_KEY", re.compile(r"AIza[0-9A-Za-z_-]{35}\Z")),
    "BITACORNER_FIREBASE_PROJECT_ID": ("firebase_project_id", "REPLACE_WITH_FIREBASE_PROJECT_ID", re.compile(r"[a-z][a-z0-9-]{4,28}[a-z0-9]\Z")),
    "BITACORNER_GOOGLE_WEB_CLIENT_ID": ("google_web_client_id", "REPLACE_WITH_GOOGLE_WEB_CLIENT_ID", re.compile(r"\d+-[A-Za-z0-9_-]+\.apps\.googleusercontent\.com\Z")),
}


def render_config(template: str, env: dict[str, str]) -> tuple[str, bool]:
    supplied = {key: env.get(key, "") for key in ENV_TO_RESOURCE}
    present = [bool(value) for value in supplied.values()]
    if not any(present):
        return template, False
    if not all(present):
        raise ValueError("All four isolated Firebase client values must be provided together.")

    result = template
    for env_name, (resource, placeholder, pattern) in ENV_TO_RESOURCE.items():
        value = supplied[env_name].strip()
        if not pattern.fullmatch(value):
            raise ValueError(f"Invalid format for {env_name}; no configuration was written.")
        tag = f'<string name="{resource}" translatable="false">{placeholder}</string>'
        if result.count(tag) != 1:
            raise ValueError(f"Expected exactly one placeholder for {resource}; no configuration was written.")
        result = result.replace(tag, f'<string name="{resource}" translatable="false">{escape(value)}</string>')
    return result, True


def main() -> int:
    target = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("app/src/main/res/values/auth_config.xml")
    original = target.read_text(encoding="utf-8")
    try:
        updated, configured = render_config(original, dict(os.environ))
    except ValueError as error:
        print(str(error), file=sys.stderr)
        return 2
    if configured:
        target.write_text(updated, encoding="utf-8")
        print("Isolated Firebase client configuration provisioned from CI secrets.")
    else:
        print("No Firebase config supplied; fail-closed placeholders retained.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
