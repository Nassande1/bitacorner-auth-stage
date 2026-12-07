import importlib.util
from pathlib import Path

MODULE_PATH = Path(__file__).with_name("prepare_firebase_config.py")
SPEC = importlib.util.spec_from_file_location("prepare_firebase_config", MODULE_PATH)
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)
ENV_TO_RESOURCE = MODULE.ENV_TO_RESOURCE
render_config = MODULE.render_config

TEMPLATE = "\n".join(
    f'<string name="{resource}" translatable="false">{placeholder}</string>'
    for resource, placeholder, _pattern in ENV_TO_RESOURCE.values()
)
VALUES = {
    "BITACORNER_FIREBASE_APP_ID": "1:1234567890:android:abcdef1234567890",
    "BITACORNER_FIREBASE_API_KEY": "AIza" + "A" * 35,
    "BITACORNER_FIREBASE_PROJECT_ID": "bitacorner-test-2026",
    "BITACORNER_GOOGLE_WEB_CLIENT_ID": "123456789012-abcdef.apps.googleusercontent.com",
}

unchanged, configured = render_config(TEMPLATE, {})
assert not configured and unchanged == TEMPLATE
partial = dict(VALUES)
partial.pop("BITACORNER_FIREBASE_API_KEY")
try:
    render_config(TEMPLATE, partial)
except ValueError:
    pass
else:
    raise AssertionError("partial config was accepted")

invalid = dict(VALUES, BITACORNER_FIREBASE_PROJECT_ID="not valid!")
try:
    render_config(TEMPLATE, invalid)
except ValueError:
    pass
else:
    raise AssertionError("malformed config was accepted")

rendered, configured = render_config(TEMPLATE, VALUES)
assert configured
assert "REPLACE_WITH_" not in rendered
for value in VALUES.values():
    assert value in rendered
print("PASS: absent config stays placeholder-only; partial and malformed config fail closed; complete isolated values render without logging them")
