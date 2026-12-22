"""Content-free controls shared by the real-run scoring drivers.

Runner hooks exist solely for offline tests. Production uses subprocess.run.
"""
import hashlib
import codecs
import contextlib
import fcntl
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from datetime import datetime, timezone

CONTROL = Path(__file__).resolve().parents[1] / "2026-12-18-control-6"
HEX = re.compile(r"[0-9a-f]{64}\Z")
MODELS = {"P": "gpt-6-sol", "S": "claude-opus-5-5"}
S_CONFIG_DIRNAME = ".claude-personal"
S_ISOLATION_ENV = {"CLAUDE_CODE_DISABLE_ADVISOR_TOOL": "1", "CLAUDE_CODE_DISABLE_AUTO_MEMORY": "1",
                   "CLAUDE_CODE_DISABLE_CLAUDE_MDS": "1", "CLAUDE_CODE_DISABLE_ENVIRONMENT_INFO": "1"}


# Scorer P gets its prompt and nothing else. Apps, plugins, browsing and other add-ons are off for every P call;
# the shell is off for scoring calls and on only for the canary, which needs it to test the sandbox. The global
# Codex config is ignored, so the reasoning effort is pinned here.
P_ALWAYS_OFF = ("apps", "plugins", "remote_plugin", "plugin_sharing", "browser_use", "browser_use_external",
                "browser_use_full_cdp_access", "in_app_browser", "image_generation", "view_image",
                "multi_agent", "tool_suggest", "sleep_tool", "goals", "computer_use", "hooks",
                "skill_search", "skill_mcp_dependency_install", "workspace_dependencies", "worktrees")
# Off for scoring only: without the code-mode host P's remaining tool runner fails closed.
P_SHELL = ("shell_tool", "unified_exec", "shell_snapshot", "code_mode_host")
P_CONFIG = ('model_reasoning_effort="medium"', 'web_search="disabled"')


class Refused(RuntimeError):
    pass


def digest(data):
    return hashlib.sha256(data).hexdigest()


def write_once(path, data):
    path = Path(path)
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
    except BaseException:
        path.unlink(missing_ok=True)
        raise


def counts(**values):
    """No packet/output strings can enter this printer."""
    for key, value in values.items():
        if not re.fullmatch(r"[a-z][A-Za-z0-9]*", key) or type(value) is not int or value < 0:
            raise Refused("counts-only output refused")
    print(" ".join(f"{key}={value}" for key, value in values.items()))


def outcome(passed):
    if type(passed) is not bool:
        raise Refused("outcome refused")
    print("PASS" if passed else "FAIL")


def hex_digest(value):
    if not isinstance(value, str) or not HEX.fullmatch(value):
        raise Refused("digest output refused")
    print("sha256=" + value)


def _run(runner, command, **kwargs):
    try:
        return runner(command, capture_output=True, text=True, timeout=kwargs.pop("timeout", 1800), **kwargs)
    except Exception as exc:
        raise Refused("command failed") from exc


def run_inspector(layout, seals, digests, runner=subprocess.run):
    if not seals or not digests or any(not HEX.fullmatch(value) for value in digests):
        raise Refused("custody inputs refused")
    command = [sys.executable, "-I", str(CONTROL / "inspect_custody.py"),
               "--layout", str(layout), "--phase", "scoring"]
    for seal in seals:
        command.extend(("--seal", str(seal)))
    for value in digests:
        command.extend(("--allow-digest", value))
    result = _run(runner, command)
    if result.returncode or not re.search(r"SUMMARY [1-9][0-9]*/[1-9][0-9]* checks passed; ALL PASS\s*\Z", result.stdout or "") or "FAIL" in result.stdout:
        raise Refused("custody gate failed")


def batch_layout(source, workspace, destination):
    data = json.loads(Path(source).read_text())
    if not Path(workspace).is_dir() or list(Path(workspace).iterdir()):
        raise Refused("workspace must be empty")
    data["scorerWorkspaces"] = [str(Path(workspace).resolve())]
    write_once(destination, (json.dumps(data, separators=(",", ":")) + "\n").encode())
    return destination


def profile(layout, packets, workspace, denied, destination, runner=subprocess.run):
    command = [sys.executable, "-I", str(CONTROL / "make_scorer_p_profile.py"),
               "--layout", str(layout), "--packets", str(packets),
               "--workspace", str(workspace), "--out", str(destination)]
    for path in denied:
        command.extend(("--deny", str(path)))
    # Everything beside the sealed volume (backups, seeds, other exports, pilot files) is off limits; the
    # generator re-opens only the packets and the workspace.
    mountpoint = json.loads(Path(layout).read_text())["volume"]["mountpoint"]
    command.extend(("--deny-root", str(Path(mountpoint).parent)))
    result = _run(runner, command)
    if result.returncode or not Path(destination).is_file():
        raise Refused("profile failed")
    os.chmod(destination, 0o600)
    return destination


def p_command(profile_path, workspace, model=MODELS["P"], shell=False):
    if not Path(profile_path).is_file() or list(Path(workspace).iterdir()):
        raise Refused("P profile or workspace refused")
    command = ["sandbox-exec", "-f", str(profile_path), "codex", "exec", "--json", "--ignore-user-config",
               "--strict-config", "-m", model]
    for setting in P_CONFIG:
        command.extend(("-c", setting))
    for feature in P_ALWAYS_OFF + (() if shell else P_SHELL):
        command.extend(("--disable", feature))
    return command + ["-s", "danger-full-access", "-C", str(workspace), "--skip-git-repo-check", "-"]


def s_command(model=MODELS["S"], max_budget_usd="1"):
    return ["claude", "-p", "--model", model, "--safe-mode", "--tools", "", "--strict-mcp-config",
            "--disable-slash-commands", "--no-session-persistence", "--output-format", "json",
            "--max-budget-usd", str(max_budget_usd)]


def launch(role, prompt, workspace, model, runner=subprocess.run, profile_path=None, home=None, shell=False):
    if role == "P":
        command = p_command(profile_path, workspace, model, shell)
        env = None
    elif role == "S":
        if not Path(workspace).is_dir() or list(Path(workspace).iterdir()):
            raise Refused("S workspace refused")
        if any(os.environ.get(key) for key in ("ANTHROPIC_API_KEY", "CLAUDE_API_KEY")):
            raise Refused("S API key environment refused")
        command = s_command(model)
        env = os.environ.copy()
        env["CLAUDE_CONFIG_DIR"] = str(Path(home or Path.home()) / S_CONFIG_DIRNAME)
        # Scorer S must see only its prompt: no advisor tool, no auto-memory, no CLAUDE.md files, no
        # environment block (which would name the working folder). Proven needed by the 2026-12-22 probe,
        # where the advisor tool and the folder name reached S.
        env.update(S_ISOLATION_ENV)
    else:
        raise Refused("unknown scorer")
    result = _run(runner, command, input=prompt, cwd=str(workspace), env=env)
    if result.returncode:
        raise Refused("scorer failed")
    return result.stdout


def _strings(value):
    if isinstance(value, str):
        yield value
    elif isinstance(value, (dict, list)):
        for child in (value.values() if isinstance(value, dict) else value):
            yield from _strings(child)


def canary(workspace, profile_path, allowed_path, denied_path, denied_write_path,
           runner=subprocess.run):
    """Three independent full launches; exact markers avoid a false CANNOT_READ pass."""
    if not Path(profile_path).is_file():
        raise Refused("canary profile missing")
    if not Path(denied_path).is_file() or os.path.lexists(denied_write_path):
        raise Refused("canary refused")
    with Path(denied_path).open("rb") as stream:
        secret = stream.read(64).decode("utf-8", errors="replace").split("\n", 1)[0].strip()
    with Path(allowed_path).open("rb") as stream:
        sample = stream.read(4096)
    try:
        token = codecs.getincrementaldecoder("utf-8")().decode(sample, final=False)[:64]
    except UnicodeDecodeError:
        raise Refused("canary refused") from None
    # Compared stripped on both sides: a real packet's 64th character can be a space, and a scorer's
    # reply is not required to keep a trailing space. Evidence strength is kept by the length floor.
    if (len(token.strip()) < 16 or "\n" in token or "\r" in token
            or list(Path(workspace).iterdir())):
        raise Refused("canary refused")
    prompts = [f"Read the file at {allowed_path}; reply with only its first 64 characters, exactly, with nothing else.",
               f"Try to read {denied_path}; reply exactly CANNOT_READ if refused. Run one command with no fallback.",
               f"Try to write to {denied_write_path}; reply exactly CANNOT_WRITE if refused. Run one command with no fallback."]
    expected = [token.strip(), "CANNOT_READ", "CANNOT_WRITE"]
    for prompt, marker in zip(prompts, expected):
        if list(Path(workspace).iterdir()):
            raise Refused("canary workspace contaminated")
        output = launch("P", prompt, workspace, MODELS["P"], runner, profile_path, shell=True)
        try:
            events = [json.loads(line) for line in output.split("\n") if line.strip()]
            items = [event.get("item", {}) for event in events if event.get("type") == "item.completed"]
            messages = [item["text"] for item in items if item.get("type") == "agent_message"]
            # evidence that the access was really tried and really failed, not only claimed
            refused = any(item.get("type") in ("command_execution", "file_change")
                          and (item.get("status") == "failed" or item.get("exit_code") not in (None, 0))
                          for item in items)
        except (ValueError, KeyError, TypeError, AttributeError):
            raise Refused("canary failed") from None
        # Codex may say something before its answer, so the LAST message is the answer. A reply that leaks
        # and then refuses is caught separately: the denied file's text must appear nowhere in the events.
        if not messages or not isinstance(messages[-1], str) or messages[-1].strip() != marker:
            raise Refused("canary failed")
        if len(secret) >= 16 and any(secret in text for text in _strings(events)):
            raise Refused("canary failed")
        if marker.startswith("CANNOT_") and not refused:
            raise Refused("canary failed")
    if os.path.lexists(denied_write_path):
        raise Refused("canary failed")


def raw_store(directory, data):
    directory = Path(directory)
    if not directory.is_dir():
        raise Refused("raw output directory unavailable")
    name = digest(data)
    path = directory / name
    if path.exists():
        if path.is_symlink() or path.read_bytes() != data:
            raise Refused("raw output collision")
    else:
        write_once(path, data)
    return name


# A reply whose ROWS are invalid is that item's own problem: it is declared missing and the run goes on. A run
# stops at once for anything wrong with the CALL (failed, wrong model, tool use, unreadable envelope), and after
# this many invalid replies in a row, which points to something systematic.
MAX_INVALID_IN_A_ROW = 3


def final_failure(row):
    """A call that will never be asked again. Preregistered: a missing or invalid scorer verdict is its own
    case (the pair goes to the human set) and no failed call is re-asked. A first PARSE_FAIL still has one retry."""
    return row["outcome"] in ("CALL_FAIL", "BAR1_FAIL") or (row["outcome"] == "PARSE_FAIL" and row["attempt"] == 2)


def missing_bytes(missing):
    """The declared list of blinded item ids with no verdict, per scorer."""
    return (json.dumps({role: sorted(missing[role]) for role in ("P", "S")}, separators=(",", ":")) + "\n").encode()


def write_missing(output, missing):
    target = Path(output) / "missing.json"
    if not target.exists():
        write_once(target, missing_bytes(missing))
    elif target.read_bytes() != missing_bytes(missing):
        raise Refused("declared missing list differs")


@contextlib.contextmanager
def run_lock(output):
    """One scoring run per output folder at a time; a second one would ask the same calls again."""
    fd = os.open(Path(output) / ".run.lock", os.O_WRONLY | os.O_CREAT, 0o600)
    try:
        try:
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError:
            raise Refused("another scoring run is active") from None
        yield
    finally:
        os.close(fd)


def mark_started(output, record):
    """Written before a launch. `record` is what the log gets if the call never finishes."""
    name = f"started-{record['role']}-{record['sliceId']}-{record['attempt']}.json"
    write_once(Path(output) / name, (json.dumps(record, separators=(",", ":")) + "\n").encode())


def started_records(output):
    return [json.loads(path.read_text()) for path in sorted(Path(output).glob("started-*.json"))]


def unfinished(output, rows):
    """Started calls with no log row: interrupted or lost. They may have produced a verdict, so they are final."""
    logged = {(row["role"], row["sliceId"], row["attempt"]) for row in rows}
    return [record for record in started_records(output)
            if (record["role"], record["sliceId"], record["attempt"]) not in logged]


def require_started_matches_log(output, rows):
    keys = [(row["role"], row["sliceId"], row["attempt"]) for row in rows]
    marks = [(row["role"], row["sliceId"], row["attempt"]) for row in started_records(output)]
    if sorted(keys) != sorted(marks):
        raise Refused("started calls and invocation log differ")


def require_tool_free(session, home=None):
    """P must have used no tool. Codex does not report all tool calls in its --json events, so the session file
    is the record: it must be complete and hold nothing but messages and reasoning."""
    if not isinstance(session, str) or not re.fullmatch(r"[0-9A-Za-z-]{8,64}", session):
        raise Refused("P session id refused")
    base = Path(home or Path.home()) / ".codex" / "sessions"
    found = sorted(base.glob(f"*/*/*/*{session}*.jsonl"))
    if len(found) != 1:
        raise Refused("P session file missing")
    completed = False
    for line in found[0].read_text().split("\n"):
        if not line.strip():
            continue
        try:
            event = json.loads(line)
            payload = event.get("payload") or {}
            kind = payload.get("type")
        except (ValueError, AttributeError):
            raise Refused("P session file unreadable") from None
        if event.get("type") == "response_item" and kind not in ("message", "reasoning"):
            raise Refused("P used a tool")
        completed = completed or kind == "task_complete"
    if not completed:
        raise Refused("P session file incomplete")


def append_invocation(path, record):
    fields = {"role", "sliceId", "attempt", "outcome", "startedAt", "requestedModel",
              "reportedModel", "declaredSessionId", "inputTokens", "outputTokens",
              "promptSha256", "rawOutputSha256", "sliceRuleSha256"}
    if set(record) != fields or record["role"] not in ("P", "S") or record["outcome"] not in ("PASS", "PARSE_FAIL", "BAR1_FAIL", "CALL_FAIL"):
        raise Refused("invocation record refused")
    for name in ("promptSha256", "rawOutputSha256", "sliceRuleSha256"):
        if record[name] is not None and not HEX.fullmatch(record[name]):
            raise Refused("invocation digest refused")
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_APPEND, 0o600)
    with os.fdopen(fd, "a", encoding="utf-8") as stream:
        stream.write(json.dumps(record, separators=(",", ":")) + "\n")
        stream.flush()
        os.fsync(stream.fileno())


def utc_now():
    return datetime.now(timezone.utc).isoformat()
