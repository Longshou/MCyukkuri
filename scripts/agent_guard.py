"""Tool-call guard for repository agents: the "never do" rules that a tool can enforce.

Claude Code runs it as a PreToolUse hook (`.claude/settings.json`); `--gemini` speaks the Gemini CLI hook
protocol. A denied call prints the allowed alternative and exits 2. Fail open: any exception, unparsable
input or unknown tool allows the call, so a broken guard never blocks every agent on the machine.

Denied: recursive search/listing of `.local`, the checkout root, a drive root or `~`; in-place stream
edits (`sed -i`, `perl -pi`, `awk -i inplace`, PowerShell `Set-Content`/`Out-File`); killing processes by
image name; whole-environment dumps; destructive git in the main checkout; Write/Edit of main-checkout
files and of a worktree-relative `.local/refactor` or `.local/reports`.
"""
import json
import os
import re
import shlex
import sys


def _derive_main_root():
    script = os.path.abspath(__file__).replace("\\", "/")
    root = script.rsplit("/", 2)[0]
    parent = root.rsplit("/", 1)[0]
    if parent.rsplit("/", 1)[-1].lower() == ".worktrees":
        root = parent.rsplit("/", 1)[0]
    return root


MAIN_ROOT_TEXT = _derive_main_root()
MAIN_ROOT = MAIN_ROOT_TEXT.lower()

EDIT_TOOLS = {"write", "edit", "multiedit", "notebookedit"}

GREP_SHORT_VALUES = {"-e", "-f", "-m", "-A", "-B", "-C", "-d", "-D"}
GREP_LONG_VALUES = {
    "--regexp", "--file", "--max-count", "--after-context", "--before-context", "--context",
    "--include", "--exclude", "--exclude-dir", "--include-dir", "--exclude-from", "--color",
    "--colour", "--binary-files", "--devices", "--directories", "--label", "--group-separator",
}
RG_SHORT_VALUES = {"-e", "-f", "-g", "-t", "-T", "-m", "-A", "-B", "-C", "-j", "-M", "-E", "-r"}
RG_LONG_VALUES = {
    "--regexp", "--file", "--glob", "--iglob", "--type", "--type-not", "--max-count",
    "--after-context", "--before-context", "--context", "--max-depth", "--threads", "--replace",
    "--encoding", "--ignore-file", "--sort", "--sortr", "--pre", "--pre-glob", "--color",
    "--colors", "--engine", "--type-add", "--type-clear",
}


def normalize(path, cwd=None):
    """Absolute, forward-slash, lowercase form; accepts `f:/x`, `/f/x`, `F:\\x`, relative paths."""
    p = path.strip().strip('"').strip("'").replace("\\", "/")
    if p.startswith("~"):
        return os.path.expanduser(p).replace("\\", "/").rstrip("/").lower()
    match = re.match(r"^/([A-Za-z])(/|$)", p)
    if match:
        p = match.group(1).upper() + ":" + p[2:]
    if re.match(r"^[A-Za-z]:", p):
        return os.path.normpath(p).replace("\\", "/").lower()
    if p.startswith("/"):
        return (p.rstrip("/") or "/").lower()
    base = normalize(cwd) if cwd else os.getcwd().replace("\\", "/").lower()
    return os.path.normpath(base.rstrip("/") + "/" + p).replace("\\", "/").lower()


def is_under(path, base):
    return path == base or path.startswith(base.rstrip("/") + "/")


def is_drive_root(path):
    return bool(re.fullmatch(r"(?:[a-z]:/?|/)", path))


def is_tree_root(path):
    return path == MAIN_ROOT or path.rsplit("/", 1)[0] == MAIN_ROOT + "/.worktrees"


def is_main_checkout(path):
    return is_under(path, MAIN_ROOT) and not path.startswith(MAIN_ROOT + "/.worktrees/")


# --------------------------------------------------------------------------- shell command parsing

HEREDOC = re.compile(r"(?<!<)<<-?\s*(['\"]?)([A-Za-z_][A-Za-z0-9_]*)\1")
MAX_COMMAND = 300_000  # longer than any real command; scanning stops being cheap, so fail open


def strip_heredocs(command):
    """Drop heredoc bodies: they are data (Python code, markdown), not commands."""
    kept, end = [], None
    for line in command.split("\n"):
        if end is not None:
            if line.strip() == end:
                end = None
            continue
        kept.append(line)
        match = HEREDOC.search(line)
        if match:
            end = match.group(2)
    return "\n".join(kept)


def split_segments(command):
    """Split on |, ;, & and newlines outside quotes; keeps quoted text intact."""
    command = strip_heredocs(command)
    segments, buf = [], []
    quote = None
    i, n = 0, len(command)
    while i < n:
        c = command[i]
        if quote:
            buf.append(c)
            if c == "\\" and quote == '"' and i + 1 < n:
                buf.append(command[i + 1])
                i += 2
                continue
            if c == quote:
                quote = None
            i += 1
            continue
        if c in ("'", '"'):
            quote = c
            buf.append(c)
        elif c == "\\" and i + 1 < n:
            buf.append(c)
            buf.append(command[i + 1])
            i += 1
        elif c in "|;&\n":
            segments.append("".join(buf))
            buf = []
        else:
            buf.append(c)
        i += 1
    segments.append("".join(buf))
    return [segment.strip() for segment in segments if segment.strip()]


def tokens_of(segment):
    try:
        return shlex.split(segment, posix=True)
    except ValueError:
        return segment.split()


def command_name(token):
    base = token.replace("\\", "/").rsplit("/", 1)[-1].lower()
    return base[:-4] if base.endswith(".exe") else base


def split_opts(args, short_values=(), long_values=()):
    """Options and positionals; skips the separate value of listed options."""
    opts, positional = [], []
    i = 0
    while i < len(args):
        a = args[i]
        if a == "--":
            positional.extend(args[i + 1:])
            break
        if a.startswith("--"):
            opts.append(a)
            if "=" not in a and a in long_values:
                i += 2
                continue
            i += 1
            continue
        if a.startswith("-") and a != "-":
            opts.append(a)
            if a in short_values:
                i += 2
                continue
            i += 1
            continue
        positional.append(a)
        i += 1
    return opts, positional


def has_short_letter(args, letter):
    return any(len(a) > 1 and a[0] == "-" and not a.startswith("--") and letter in a[1:] for a in args)


def has_long(args, name):
    return any(a == name or a.startswith(name + "=") for a in args)


def find_paths(args):
    paths, i = [], 0
    while i < len(args):
        a = args[i]
        if a in ("-L", "-H", "-P"):
            i += 1
            continue
        if a in ("-D", "-O"):
            i += 2
            continue
        if a.startswith("-") or a in ("(", "!", ","):
            break
        paths.append(a)
        i += 1
    return paths or ["."]


def find_depth(args):
    for i, a in enumerate(args[:-1]):
        if a == "-maxdepth" and args[i + 1].isdigit():
            return int(args[i + 1])
    return 99


def grep_info(args):
    opts, pos = split_opts(args, GREP_SHORT_VALUES, GREP_LONG_VALUES)
    recursive = (any(has_long([o], "--recursive") or has_long([o], "--dereference-recursive") for o in opts)
                 or has_short_letter(opts, "r") or has_short_letter(opts, "R"))
    names = {o.split("=", 1)[0] for o in opts if o.startswith("--")}
    pattern_given = "-e" in opts or "-f" in opts or bool(names & {"--regexp", "--file"})
    targets = pos if pattern_given else pos[1:]
    return recursive, targets or ["."]


def rg_info(args):
    opts, pos = split_opts(args, RG_SHORT_VALUES, RG_LONG_VALUES)
    names = {o.split("=", 1)[0] for o in opts if o.startswith("--")}
    pattern_given = "-e" in opts or "-f" in opts or bool(names & {"--regexp", "--file", "--files"})
    targets = pos if pattern_given else pos[1:]
    return targets or ["."]


def ls_info(args):
    opts, pos = split_opts(args, {"-I", "-w", "-T"})
    recursive = any(o == "--recursive" or (not o.startswith("--") and "R" in o[1:]) for o in opts)
    return recursive, pos or ["."]


def du_targets(args):
    _, pos = split_opts(args, {"-d", "-B", "-t"}, {"--max-depth", "--block-size", "--exclude", "--threshold"})
    return pos or ["."]


def tree_targets(args):
    _, pos = split_opts(args, {"-L", "-I", "-P", "-o", "-H"}, {"--filelimit", "--timefmt", "--charset"})
    return pos or ["."]


def bad_target(raw, cwd, worktrees_ok=False):
    """Why this recursive-search target is forbidden, or None."""
    if raw in ("~", "~/", "~\\") or raw.startswith("~/") or raw.startswith("~\\"):
        return "home"
    target = normalize(cwd) if raw in ("*", "./*", ".\\*") else normalize(raw, cwd)
    if is_drive_root(target):
        return "drive"
    if ".local" in target.split("/"):
        if re.search(r"[^/]\.[a-z0-9]+$", target):  # a file such as .local/x/report.md, not a tree
            return None
        return "local"
    if is_tree_root(target) and not (worktrees_ok and target != MAIN_ROOT):
        return "root"
    return None


def search_reason(target, kind, tool):
    if kind == "local":
        detail = (".local/ holds thousands of instances and tens of GB of logs, and a recursive search there "
                  "has stalled this machine for hours")
    elif kind == "home":
        detail = "do not walk the home directory"
    elif kind == "drive":
        detail = "do not walk a drive root"
    else:
        detail = "do not walk the whole checkout"
    return (f"Blocked: {tool} would recursively search {target} ({detail}). "
            f"Name a subdirectory (src/, scripts/, docs/), use `git grep`, or read the run's own log path.")


def _check_targets(targets, cwd, tool, reasons, worktrees_ok=False):
    for raw in targets:
        kind = bad_target(raw, cwd, worktrees_ok)
        if kind:
            reasons.append(search_reason(raw, kind, tool))


# --------------------------------------------------------------------------- per-command rules

def check_git(args, cwd, reasons):
    git_cwd = cwd
    i = 0
    while i < len(args):
        a = args[i]
        if a == "-C" and i + 1 < len(args):
            git_cwd = normalize(args[i + 1], cwd)
            i += 2
            continue
        if a.startswith("-C") and len(a) > 2:
            git_cwd = normalize(a[2:], cwd)
            i += 1
            continue
        if a in ("-c", "--git-dir", "--work-tree", "--namespace", "--exec-path") and i + 1 < len(args):
            i += 2
            continue
        if a.startswith(("--git-dir=", "--work-tree=", "--namespace=", "--exec-path=")):
            i += 1
            continue
        if a in ("--no-pager", "--paginate", "-p", "--bare", "--literal-pathspecs",
                 "--no-optional-locks", "--no-replace-objects", "--no-advice"):
            i += 1
            continue
        break
    sub = args[i] if i < len(args) else ""
    rest = args[i + 1:]
    destructive = False
    if sub == "clean":
        destructive = True
    elif sub == "reset" and "--hard" in rest:
        destructive = True
    elif sub == "checkout":
        if "--" in rest:
            destructive = any(t in (".", "./", ".\\", "*") for t in rest[rest.index("--") + 1:])
        else:
            destructive = any(t in (".", "./", ".\\", "*") for t in rest)
    elif sub == "restore":
        destructive = any(t in (".", "./", ".\\", "*") for t in rest if not t.startswith("-"))
    elif sub == "stash" and rest and rest[0] in ("drop", "clear"):
        destructive = True
    if destructive and is_main_checkout(git_cwd):
        reasons.append(
            f"Blocked: destructive `git {sub}` in the main checkout {MAIN_ROOT_TEXT}; changes land only "
            f"through `scripts/pkg.py land`. Run it in your own worktree under {MAIN_ROOT_TEXT}/.worktrees/<name>.")


def check_command(command, cwd):
    reasons = []
    if len(command) > MAX_COMMAND:
        return reasons
    cwd_now = normalize(cwd) if cwd else os.getcwd().replace("\\", "/").lower()
    for segment in split_segments(command):
        tokens = [t for t in tokens_of(segment) if t]
        if not tokens:
            continue
        i = 0
        while i < len(tokens) and re.match(r"^[A-Za-z_][A-Za-z0-9_]*=", tokens[i]):
            i += 1
        if i >= len(tokens):
            continue
        name = command_name(tokens[i])
        args = tokens[i + 1:]

        if name in ("bash", "sh", "zsh"):
            flag = next((k for k, a in enumerate(args) if re.fullmatch(r"-[a-z]*c[a-z]*", a)), None)
            if flag is not None and flag + 1 < len(args):  # `bash -c "..."`: check the inner command line
                reasons.extend(check_command(args[flag + 1], cwd_now))
                continue

        if name == "cd":
            target = args[0] if args else "~"
            if target != "-":
                cwd_now = normalize(target, cwd_now)
            continue

        if name in ("find",):
            if find_depth(args) > 1:  # `-maxdepth 0/1` lists one level and is cheap
                _check_targets(find_paths(args), cwd_now, "find", reasons)
        elif name in ("grep", "egrep", "fgrep"):
            recursive, targets = grep_info(args)
            if recursive:
                _check_targets(targets, cwd_now, name, reasons)
        elif name in ("rg", "ripgrep"):
            _check_targets(rg_info(args), cwd_now, name, reasons)
        elif name == "ls":
            recursive, targets = ls_info(args)
            if recursive:
                _check_targets(targets, cwd_now, "ls -R", reasons)
        elif name == "du":
            _check_targets(du_targets(args), cwd_now, "du", reasons, worktrees_ok=True)
        elif name == "tree":
            _check_targets(tree_targets(args), cwd_now, "tree", reasons)

        if name == "sed" and (has_short_letter(args, "i") or has_long(args, "--in-place")):
            reasons.append(
                "Blocked: `sed -i` rewrites in place and has damaged CRLF and truncated docs. "
                "Use the Edit tool or `scripts/safe_edit.py replace <file> <old> <new>`.")
        if name == "perl" and (has_short_letter(args, "i") or has_long(args, "--in-place")):
            reasons.append(
                "Blocked: `perl -i` rewrites in place and has damaged CRLF and truncated docs. "
                "Use the Edit tool or `scripts/safe_edit.py replace <file> <old> <new>`.")
        if name in ("awk", "gawk", "mawk", "nawk") and any("inplace" in a.lower() for a in args):
            reasons.append(
                "Blocked: `awk -i inplace` rewrites in place and can damage line endings. "
                "Use the Edit tool or `scripts/safe_edit.py replace <file> <old> <new>`.")
        if name in ("set-content", "out-file") or (
                name in ("powershell", "pwsh") and re.search(r"(?i)\b(?:set-content|out-file)\b", segment)):
            reasons.append(
                "Blocked: Set-Content/Out-File write a BOM or ANSI code page into source and docs. "
                "Use the Edit tool or `scripts/safe_edit.py replace <file> <old> <new>`.")

        if name == "taskkill" and any(a.lower() in ("/im", "//im", "-im") for a in args):
            reasons.append(TASKKILL_REASON)
        if name == "stop-process" and any(a.lower() == "-name" for a in args):
            reasons.append(STOP_PROCESS_REASON)
        if name in ("powershell", "pwsh", "cmd"):
            if re.search(r"(?i)\btaskkill\b[^|;&]*\s//?im\b", segment):
                reasons.append(TASKKILL_REASON)
            if re.search(r"(?i)\bstop-process\b[^|;&]*\s-name\b", segment):
                reasons.append(STOP_PROCESS_REASON)
        if name in ("pkill", "killall"):
            reasons.append(
                f"Blocked: `{name}` kills by image name and hits other workers and the user's programs. "
                "Kill only a PID you started (kill <pid> / taskkill //PID <pid> //F).")
        if name == "wmic" and "delete" in [a.lower() for a in args] and any("name" in a.lower() for a in args):
            reasons.append(
                "Blocked: wmic delete by name kills every process with that image name. "
                "Delete only a PID you started: `wmic process where processid=<pid> delete`.")

        if name == "env" and not args:
            reasons.append(ENV_REASON)
        if name == "printenv" and not args:
            reasons.append(ENV_REASON)
        if name == "set" and not args:
            reasons.append(ENV_REASON)
        if name == "export" and "-p" in args:
            reasons.append(ENV_REASON)
        if name in ("powershell", "pwsh", "cmd", "get-childitem", "gci", "dir") and any(
                t.lower().strip("'\"") in ("env:", "env:*") or t.lower().strip("'\"").endswith(" env:")
                for t in tokens):
            reasons.append(ENV_REASON)

        if name == "git":
            check_git(args, cwd_now, reasons)

    deduped = []
    for reason in reasons:
        if reason not in deduped:
            deduped.append(reason)
    return deduped


ENV_REASON = ("Blocked: dumping the whole environment exposes credentials. "
              "Print one named variable instead (`printenv PATH` or `echo \"$PATH\"`).")
TASKKILL_REASON = ("Blocked: killing by image name hits other workers, the lead's tools and the user's programs. "
                   "Kill only a PID you started: `taskkill //PID <pid> //F`.")
STOP_PROCESS_REASON = ("Blocked: Stop-Process -Name kills every process with that image name, including other "
                       "workers' and the user's. Use `Stop-Process -Id <pid>` for a PID you started.")


# --------------------------------------------------------------------------- write tools

def check_path(path, cwd):
    p = normalize(path, cwd)
    if not is_under(p, MAIN_ROOT):
        return []
    if is_under(p, MAIN_ROOT + "/.local"):
        return []
    if is_under(p, MAIN_ROOT + "/.worktrees"):
        if p.startswith(MAIN_ROOT + "/.worktrees/"):
            rel = p[len(MAIN_ROOT + "/.worktrees/"):]
            if re.match(r"^[^/]+/\.local/(?:refactor|reports)(?:/|$)", rel):
                return [
                    f"Blocked: reports and designs written under a worktree .local/ are deleted when the "
                    f"package lands. Write to the absolute path {MAIN_ROOT_TEXT}/.local/refactor/reports/<package>.md "
                    f"(briefs and designs likewise under {MAIN_ROOT_TEXT}/.local/)."]
        return []
    if p == MAIN_ROOT + "/.claude/settings.local.json":
        return []
    return [
        f"Blocked: {MAIN_ROOT_TEXT} is the main checkout; its files change only through `scripts/pkg.py land`. "
        f"Edit your worktree copy under {MAIN_ROOT_TEXT}/.worktrees/<name>/ or scratch under "
        f"{MAIN_ROOT_TEXT}/.local/."]


def evaluate(tool_name, tool_input, cwd):
    if tool_name == "Bash":
        return check_command(tool_input.get("command") or "", cwd)
    if tool_name.lower() in EDIT_TOOLS:
        for key in ("file_path", "notebook_path", "path"):
            path = tool_input.get(key)
            if isinstance(path, str) and path:
                return check_path(path, cwd)
    return []


def evaluate_gemini(tool_call, cwd):
    if not isinstance(tool_call, dict):
        return []
    name = tool_call.get("name") or ""
    args = tool_call.get("args") or {}
    if not isinstance(args, dict):
        return []
    if isinstance(args.get("command"), str):
        return check_command(args["command"], cwd)
    if any(part in name.lower() for part in ("write", "replace", "edit")):
        for key in ("file_path", "path", "absolute_path"):
            path = args.get(key)
            if isinstance(path, str) and path:
                return check_path(path, cwd)
    return []


def main(argv):
    gemini = "--gemini" in argv
    try:
        data = json.loads(sys.stdin.buffer.read().decode("utf-8", "replace"))
        if not isinstance(data, dict):
            raise ValueError("hook input is not an object")
        cwd = data.get("cwd") or os.getcwd()
        if gemini:
            reasons = evaluate_gemini(data.get("toolCall") or {}, cwd)
            decision = "deny" if reasons else "allow"
            sys.stdout.write(json.dumps({"decision": decision, "reason": "\n".join(reasons)}))
            return 0
        tool_input = data.get("tool_input")
        reasons = evaluate(data.get("tool_name") or "", tool_input if isinstance(tool_input, dict) else {}, cwd)
        if reasons:
            sys.stderr.write("\n".join(reasons) + "\n")
            return 2
        return 0
    except Exception:
        if gemini:
            sys.stdout.write(json.dumps({"decision": "allow", "reason": ""}))
        return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
