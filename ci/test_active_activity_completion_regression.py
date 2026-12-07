#!/usr/bin/env python3
"""Guard completion cleanup when OAuth callbacks outlive their Activity instance."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
activity = (ROOT / "app/src/main/java/ug/futubiz/bitacorner/MainActivity.java").read_text(encoding="utf-8")
complete = activity[
    activity.index("private void completeBrowserSignIn(") : activity.index("private void clearOperation(")
]
not_owned = complete.index("if (completion == AuthOperationGate.Completion.NOT_OWNED) return;")
active_target = complete.index("MainActivity target = activeActivity;", not_owned)
local_clear = complete.index("clearOperation(operation);", active_target)
active_clear = complete.index(
    "if (target != null && target != this) target.clearOperation(operation);", local_clear
)
stale_branch = complete.index("if (completion == AuthOperationGate.Completion.STALE)", active_clear)
assert not_owned < active_target < local_clear < active_clear < stale_branch

clear = activity[activity.index("private void clearOperation(") : activity.index("private void signOut(")]
assert "if (signInOperation == operation) signInOperation = -1L;" in clear
print("PASS: an owned completion clears its operation on the active recreated Activity")
print("PASS: unowned duplicate callbacks cannot clear an Activity operation")
