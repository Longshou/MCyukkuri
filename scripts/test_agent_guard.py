"""Fixture tables for scripts/agent_guard.py: every rule has denied calls and allowed calls that look similar,
each checked through both the Claude Code protocol and the Gemini adapter."""
import json
import subprocess
import sys
import time
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import agent_guard as guard

MAIN = "F:/yukkuri"
WT = "F:/yukkuri/.worktrees/wp-agent-hooks"
OTHER_WT = "F:/yukkuri/.worktrees/x"
SRC = "F:/yukkuri/src"
GUARD = str(Path(__file__).resolve().parent / "agent_guard.py")
DERIVED_MAIN = guard.MAIN_ROOT_TEXT  # what the subprocess derives from its own path

# (kind, payload) -- kind "shell" is a Bash command, "path" a Write/Edit file path; cwd follows.
DENIED = [
    # recursive search / listing: .local, checkout roots, drive roots, home
    ("shell", "find .local -type f", WT),
    ("shell", "bash -c \"sed -i 's/a/b/' x\"", WT),
    ("shell", "bash -lc 'cd .local && find . -name x'", WT),
    ("shell", "find .local/tmp -name '*.json'", WT),
    ("shell", 'grep -rn foo .local', WT),
    ("shell", 'grep -rn "foo" "./.local"', WT),
    ("shell", "grep --recursive foo .local", WT),
    ("shell", "rg foo .local/smoke", WT),
    ("shell", "ls -R .local", WT),
    ("shell", "ls -aR .local", WT),
    ("shell", "du -sh .local", WT),
    ("shell", "tree .local", WT),
    ("shell", "find .", MAIN),
    ("shell", "grep -R foo .", MAIN),
    ("shell", "grep -rn foo *", WT),
    ("shell", "rg foo", MAIN),
    ("shell", "ls -R .", MAIN),
    ("shell", "du -s .", MAIN),
    ("shell", "tree", MAIN),
    ("shell", "find / -name x", WT),
    ("shell", "find C:/ -name x", WT),
    ("shell", "find /f -name x", WT),
    ("shell", "find ~ -name x", WT),
    ("shell", "find ~/proj -name x", WT),
    ("shell", "cat x | grep -r foo .local", WT),
    ("shell", "cd src && grep -rn foo ../.local", WT),
    ("shell", "find F:/yukkuri -name '*.py'", WT),
    ("shell", "grep -rn foo .local/results", OTHER_WT),
    # in-place stream edits
    ("shell", "sed -i 's/a/b/' src/A.java", WT),
    ("shell", "sed -ni 'p' docs/TODO.md", WT),
    ("shell", "sed --in-place 's/a/b/' x", WT),
    ("shell", "perl -pi -e 's/a/b/' docs/TODO.md", WT),
    ("shell", "perl -i.bak -pe 's/a/b/' x", WT),
    ("shell", "awk -i inplace '{print}' x", WT),
    ("shell", "gawk -i inplace '{print}' x", WT),
    ("shell", 'powershell -Command "Set-Content -Path docs/TODO.md -Value x"', WT),
    ("shell", 'powershell -NoProfile -Command "Out-File -FilePath x.txt"', WT),
    ("shell", "Set-Content -Path x -Value y", WT),
    # kill by image name
    ("shell", "taskkill /IM python.exe /F", WT),
    ("shell", "taskkill //IM java.exe //F", WT),
    ("shell", 'powershell -Command "Stop-Process -Name python"', WT),
    ("shell", "pkill -f smoke", WT),
    ("shell", "killall python", WT),
    ("shell", 'wmic process where "name=\'python.exe\'" delete', WT),
    # environment dumps
    ("shell", "env", WT),
    ("shell", "printenv", WT),
    ("shell", "set", WT),
    ("shell", "export -p", WT),
    ("shell", 'powershell -Command "Get-ChildItem env:"', WT),
    ("shell", "cmd /c dir env:", WT),
    ("shell", "env | grep PATH", WT),
    # destructive git in the main checkout
    ("shell", "git clean -fdx", MAIN),
    ("shell", "git reset --hard origin/main", MAIN),
    ("shell", "git checkout -- .", MAIN),
    ("shell", "git checkout -- '*'", MAIN),
    ("shell", "git restore .", MAIN),
    ("shell", "git stash drop", MAIN),
    ("shell", "git stash clear", MAIN),
    ("shell", "git -C F:/yukkuri reset --hard", WT),
    ("shell", "git -C \"/f/yukkuri\" reset --hard", WT),
    ("shell", "cd . && git clean -fd", MAIN),
    ("shell", "git status && sed -i 's/a/b/' x", WT),
    ("shell", "cd .. && git reset --hard", SRC),
    ("shell", "cd ../.. && git reset --hard", WT),
    ("shell", "FOO=1 git reset --hard", MAIN),
    # Write/Edit of main-checkout files and worktree-relative report paths
    ("path", "F:/yukkuri/docs/TODO.md", WT),
    ("path", "F:\\yukkuri\\src\\main\\java\\io\\X.java", WT),
    ("path", "/f/yukkuri/AGENTS.md", WT),
    ("path", "f:/YUKKURI/scripts/README.md", WT),
    ("path", "F:/yukkuri/scripts/agent_guard.py", WT),
    ("path", "F:/yukkuri/.claude/settings.json", WT),
    ("path", "F:/yukkuri/.worktrees/x/../../.gitignore", WT),
    ("path", "F:/yukkuri/.worktrees/x/.local/refactor/reports/p.md", WT),
    ("path", "F:/yukkuri/.worktrees/x/.local/refactor/briefs/b.md", WT),
    ("path", "F:/yukkuri/.worktrees/x/.local/reports/p.md", WT),
    ("path", ".local/refactor/reports/x.md", WT),
    ("path", "docs/TODO.md", MAIN),
    ("path", "../../AGENTS.md", WT),
]

ALLOWED = [
    ("shell", "grep -rn foo src/", WT),
    ("shell", "git grep foo", WT),
    ("shell", "find scripts -name '*.py'", WT),
    ("shell", "ls .local/tmp", WT),
    ("shell", "cat .local/HANDOFF.md", WT),
    ("shell", "sed -n '1,20p' x", WT),
    ("shell", "sed 's/a/b/' x", WT),
    ("shell", "perl -ne 'print' x", WT),
    ("shell", "perl -pe 's/a/b/' x", WT),
    ("shell", "awk '{print}' x", WT),
    ("shell", "taskkill //PID 123 //F", WT),
    ("shell", "taskkill /PID 123 /F", WT),
    ("shell", "kill 12345", WT),
    ("shell", "printenv PATH", WT),
    ("shell", "printenv USER", WT),
    ("shell", "echo $PATH", WT),
    ("shell", "env FOO=1 python x.py", WT),
    ("shell", "git reset --hard origin/main", WT),
    ("shell", "find . -maxdepth 1", WT),
    ("shell", "find .local/tmp -maxdepth 1 -name 'x*'", WT),
    ("shell", "du -sh .worktrees/x", MAIN),
    ("shell", "du -sh F:/yukkuri/.worktrees/x", WT),
    ("shell", "grep -rn foo .local/refactor/reports/x.md", MAIN),
    ("shell", "cd /f/yukkuri && git log --oneline -3", WT),
    ("shell", "cd /f/yukkuri/.worktrees/x && git status --short", MAIN),
    ("shell", "git -C F:/yukkuri/.worktrees/x diff", MAIN),
    ("shell", "tail -20 .local/tmp/x.log | cut -c1-200", WT),
    ("shell", "ls .local/refactor/briefs | wc -l", MAIN),
    ("shell", "git grep -n foo -- .", WT),
    ("shell", "find src -name '*.java' | wc -l", WT),
    ("shell", 'cmd //c "claude-vps2-usage.cmd" | iconv -f gbk -t utf-8', MAIN),
    ("shell", "bash .local/tools/agy_task.sh run x gemini-4-neon-high F:/yukkuri/.worktrees/x "
              "F:/yukkuri/.local/refactor/briefs/x.md", MAIN),
    ("shell", "PYTHONUTF8=1 py scripts/pkg.py land wp-x --local-smoke --scene a", WT),
    ("shell", 'git commit -m "fix env set taskkill /IM and sed -i handling"', WT),
    ("shell", "git commit -m 'sed -i' -m \"find .local\"", WT),
    ("shell", "py - <<'EOF'\nimport os\nfind .local -type f\nenv\nset\nsed -i x y\nEOF\nls src", WT),
    ("shell", "cat <<-EOF > x.md\n\ttaskkill /IM python.exe\n\tEOF\ngit status", WT),
    ("shell", "echo " + "a " * 200000 + "; sed -i x y", WT),
    ("shell", "git clean -fdx", WT),
    ("shell", "bash -c 'git log --oneline -3 && grep -rn foo src'", WT),
    ("shell", "git stash drop", OTHER_WT),
    ("shell", "git checkout -- .", WT),
    ("shell", "git checkout -- src/A.java", MAIN),
    ("shell", "git checkout -b feature", MAIN),
    ("shell", "git -C F:/yukkuri/.worktrees/x reset --hard", MAIN),
    ("shell", "git -C F:/yukkuri status", WT),
    ("shell", "git log --oneline -5", MAIN),
    ("shell", "git status", MAIN),
    ("shell", "cd .worktrees/x && git reset --hard", MAIN),
    ("shell", "cd src && grep -rn foo .", WT),
    ("shell", "find src -name '*.java'", WT),
    ("shell", "find scripts -name '*.py' -exec grep -l foo {} \\;", WT),
    ("shell", "find scripts -name '*.py' | head", WT),
    ("shell", "du -sh src/", WT),
    ("shell", "du -sh docs", WT),
    ("shell", "tree scripts", WT),
    ("shell", "tree -L 2 scripts", WT),
    ("shell", "ls -R src/main", WT),
    ("shell", "ls -la", MAIN),
    ("shell", "rg foo src/", WT),
    ("shell", "rg -n 'pattern' scripts/", WT),
    ("shell", "rg -g '*.py' foo scripts/", WT),
    ("shell", "rg foo scripts/ | head -5", WT),
    ("shell", "grep -i foo docs/x.md", WT),
    ("shell", "grep --include='*.py' -rn foo src/", WT),
    ("shell", "grep -rn foo scripts README.md", WT),
    ("shell", "grep -rn foo src/ | grep -v test", WT),
    ("shell", "cat x | grep foo", WT),
    ("shell", 'powershell -Command "Stop-Process -Id 123"', WT),
    ("shell", 'powershell -Command "Get-ChildItem Env:PATH"', WT),
    ("shell", 'wmic process where "processid=123" delete', WT),
    ("shell", "dir src", WT),
    ("path", "F:/yukkuri/.worktrees/wp-agent-hooks/src/main/java/A.java", WT),
    ("path", "F:/yukkuri/.local/refactor/reports/x.md", WT),
    ("path", "F:/yukkuri/.local/reports/x.md", WT),
    ("path", "F:/yukkuri/.local/tmp/x.py", WT),
    ("path", "F:/yukkuri/.claude/settings.local.json", WT),
    ("path", "F:/yukkuri/.worktrees/x/.local/tmp/y.txt", WT),
    ("path", "F:/yukkuri/.worktrees/x/docs/design.md", WT),
    ("path", "F:\\yukkuri\\.worktrees\\x\\.local\\tmp\\z.txt", WT),
    ("path", "/f/yukkuri/.worktrees/x/src/B.java", WT),
    ("path", "src/A.java", WT),
    ("path", ".local/refactor/reports/x.md", MAIN),
    ("path", "C:/temp/x.txt", WT),
    ("path", "D:/notes.md", WT),
    ("path", "F:/yukkurix/file.txt", WT),
]

ALTERNATIVES = [
    ("shell", "find .local -type f", WT, "git grep"),
    ("shell", "sed -i 's/a/b/' x", WT, "safe_edit.py"),
    ("shell", "taskkill /IM python.exe", WT, "//PID"),
    ("shell", "env", WT, "printenv PATH"),
    ("shell", "git reset --hard", MAIN, "pkg.py land"),
    ("path", "F:/yukkuri/docs/TODO.md", WT, "pkg.py land"),
    ("path", "F:/yukkuri/.worktrees/x/.local/reports/p.md", WT, ".local/refactor/reports"),
]


def claude_reasons(kind, payload, cwd):
    if kind == "shell":
        return guard.evaluate("Bash", {"command": payload}, cwd)
    return guard.evaluate("Write", {"file_path": payload}, cwd)


def gemini_reasons(kind, payload, cwd):
    if kind == "shell":
        return guard.evaluate_gemini({"name": "run_shell_command", "args": {"command": payload}}, cwd)
    return guard.evaluate_gemini({"name": "write_file", "args": {"file_path": payload}}, cwd)


class AgentGuardTests(unittest.TestCase):
    def test_table_size(self):
        self.assertGreaterEqual(len(DENIED), 30)
        self.assertGreaterEqual(len(ALLOWED), 30)

    def test_denied_claude(self):
        for kind, payload, cwd in DENIED:
            with self.subTest(payload=payload):
                reasons = claude_reasons(kind, payload, cwd)
                self.assertTrue(reasons, f"not blocked: {payload}")
                self.assertTrue(all(r.startswith("Blocked:") for r in reasons), reasons)

    def test_denied_gemini(self):
        for kind, payload, cwd in DENIED:
            with self.subTest(payload=payload):
                self.assertTrue(gemini_reasons(kind, payload, cwd), f"not blocked: {payload}")

    def test_allowed_claude(self):
        for kind, payload, cwd in ALLOWED:
            with self.subTest(payload=payload):
                self.assertEqual(claude_reasons(kind, payload, cwd), [], payload)

    def test_allowed_gemini(self):
        for kind, payload, cwd in ALLOWED:
            with self.subTest(payload=payload):
                self.assertEqual(gemini_reasons(kind, payload, cwd), [], payload)

    def test_messages_name_the_alternative(self):
        for kind, payload, cwd, expected in ALTERNATIVES:
            with self.subTest(payload=payload):
                reasons = claude_reasons(kind, payload, cwd)
                self.assertTrue(any(expected in r for r in reasons), reasons)

    def test_edit_and_write_and_multiedit_share_the_path_rule(self):
        for tool in ("Write", "Edit", "MultiEdit"):
            self.assertTrue(guard.evaluate(tool, {"file_path": "F:/yukkuri/AGENTS.md"}, WT))
            self.assertFalse(guard.evaluate(tool, {"file_path": "F:/yukkuri/.local/tmp/x"}, WT))
        self.assertTrue(guard.evaluate("NotebookEdit", {"notebook_path": "F:/yukkuri/x.ipynb"}, WT))

    def test_unknown_tool_and_missing_input_allow(self):
        self.assertEqual(guard.evaluate("WebFetch", {"url": "https://example.com"}, WT), [])
        self.assertEqual(guard.evaluate("Bash", {}, WT), [])
        self.assertEqual(guard.evaluate_gemini({"name": "search", "args": {"query": "x"}}, WT), [])
        self.assertEqual(guard.evaluate_gemini({}, WT), [])

    def test_claude_hook_exit_codes(self):
        denied = json.dumps({"tool_name": "Bash", "tool_input": {"command": "find .local -type f"}, "cwd": WT})
        result = self.run_guard(denied)
        self.assertEqual(result.returncode, 2)
        self.assertIn("Blocked:", result.stderr)
        allowed = json.dumps({"tool_name": "Bash", "tool_input": {"command": "grep -rn foo src/"}, "cwd": WT})
        result = self.run_guard(allowed)
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stderr, "")
        edit = json.dumps({"tool_name": "Edit", "tool_input": {"file_path": DERIVED_MAIN + "/docs/TODO.md"},
                           "cwd": WT})
        self.assertEqual(self.run_guard(edit).returncode, 2)

    def test_heredoc_body_is_data_but_commands_around_it_are_checked(self):
        self.assertTrue(guard.check_command("cat <<'EOF'\nhello\nEOF\nsed -i a b", WT))
        self.assertTrue(guard.check_command("cat <<EOF\nenv\nEOF\nfind .local", WT))
        self.assertFalse(guard.check_command("cat <<EOF\nenv\nset\nEOF", WT))

    def test_claude_hook_fails_open(self):
        self.assertEqual(self.run_guard("not json").returncode, 0)
        self.assertEqual(self.run_guard("[]").returncode, 0)
        self.assertEqual(self.run_guard("").returncode, 0)
        self.assertEqual(subprocess.run([sys.executable, "-I", GUARD], input=b"\xff\xfe{\x00",
                                        capture_output=True, timeout=30).returncode, 0)
        bad_types = json.dumps({"tool_name": "Bash", "tool_input": {"command": 5}, "cwd": 7})
        self.assertEqual(self.run_guard(bad_types).returncode, 0)
        self.assertEqual(self.run_guard(json.dumps({"tool_name": "WebFetch", "tool_input": {}})).returncode, 0)

    def test_gemini_hook_protocol(self):
        denied = json.dumps({"toolCall": {"name": "run_shell_command", "args": {"command": "taskkill /IM python.exe"}},
                             "cwd": WT})
        result = self.run_guard(denied, gemini=True)
        self.assertEqual(result.returncode, 0)
        output = json.loads(result.stdout)
        self.assertEqual(output["decision"], "deny")
        self.assertIn("Blocked:", output["reason"])
        allowed = json.dumps({"toolCall": {"name": "run_shell_command", "args": {"command": "printenv PATH"}}})
        self.assertEqual(json.loads(self.run_guard(allowed, gemini=True).stdout)["decision"], "allow")
        write = json.dumps({"toolCall": {"name": "write_file",
                                         "args": {"file_path": DERIVED_MAIN + "/AGENTS.md"}}})
        self.assertEqual(json.loads(self.run_guard(write, gemini=True).stdout)["decision"], "deny")
        broken = self.run_guard("not json", gemini=True)
        self.assertEqual(json.loads(broken.stdout)["decision"], "allow")

    def test_settings_wires_the_guard(self):
        settings = json.loads((Path(__file__).resolve().parent.parent / ".claude" / "settings.json")
                              .read_text(encoding="utf-8"))
        commands = [hook["command"] for entry in settings["hooks"]["PreToolUse"] for hook in entry["hooks"]]
        self.assertTrue(commands)
        self.assertTrue(all("scripts/agent_guard.py" in command for command in commands))
        # a checkout without the script must fail open: python itself exits 2 on a missing file, which blocks
        self.assertTrue(all(command.startswith('if [ -f "$CLAUDE_PROJECT_DIR/scripts/agent_guard.py" ]')
                            for command in commands))
        matchers = {entry["matcher"] for entry in settings["hooks"]["PreToolUse"]}
        self.assertIn("Bash", matchers)
        self.assertIn("Write|Edit|MultiEdit|NotebookEdit", matchers)

    def test_timing(self):
        calls = 200
        start = time.perf_counter()
        for _ in range(calls):
            guard.evaluate("Bash", {"command": "grep -rn foo src/ | head -5 && git status"}, WT)
        elapsed = (time.perf_counter() - start) * 1000
        print(f"\nagent_guard timing: {calls} calls in {elapsed:.1f} ms ({elapsed / calls:.2f} ms/call)")
        self.assertLess(elapsed / calls, 200)

    @staticmethod
    def run_guard(stdin_text, gemini=False):
        args = [sys.executable, "-I", GUARD] + (["--gemini"] if gemini else [])
        return subprocess.run(args, input=stdin_text, capture_output=True, text=True, encoding="utf-8",
                              timeout=30)


def setUpModule():
    # Fixtures name the real main checkout; pin the module's derived root so the table is machine-independent.
    guard.MAIN_ROOT_TEXT = MAIN
    guard.MAIN_ROOT = MAIN.lower()


if __name__ == "__main__":
    unittest.main(verbosity=2)
