"""Fixture tests for scripts/check_todo.py."""
import contextlib
import io
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))
import check_todo

SCENES = {'hat_ferry', 'cargo', 'pile_guard'}


class CheckTodoTests(unittest.TestCase):
    def check(self, text, scenes=SCENES):
        return check_todo.check_text(text, scenes, label='fixture.md')

    def test_valid_entries_covering_all_six_statuses_pass(self):
        doc = """# 待办

## 玩法待办

- 项一：未做。
- 项二：部分接入（缺收尾）。
- 项三：已接入待自动测（PD-48 `hat_ferry`）。
- 项四：复测失败（现象见反馈）。
- 项五：数值通过·演出待补（待补动作）。
- 项六：已完成（待删）。
- 美术：某整理：未做（余下待接）。
  - 某子项：已接入待自动测（PD-04 `cargo`）。
- **2026-12-08 反馈**（版本 abc123456）：
  - 反馈子项：已接入待自动测（MD-38 `pile_guard`）。
"""
        self.assertEqual(self.check(doc), [])

    def test_entry_over_1500_chars_fails_without_marker(self):
        long_text = '- 超长项：未做。' + '字' * 1500 + '\n'
        problems = self.check(long_text)
        self.assertEqual(len(problems), 1)
        self.assertIn('cap 1500', problems[0][2])

    def test_entry_length_counts_nested_sub_bullets(self):
        doc = (
            '- 顶层项：未做。' + '甲' * 800 + '\n'
            '  - 子项：未做。' + '乙' * 800 + '\n'
        )
        problems = self.check(doc)
        self.assertEqual(len(problems), 1)
        self.assertEqual(problems[0][1], 1)
        self.assertIn('cap 1500', problems[0][2])

    def test_long_ok_marker_with_reason_exempts_entry(self):
        doc = ('- 超长项：未做。 <!-- long-ok: grouped multi-item round -->\n'
               '  - 子项甲：未做。' + '字' * 700 + '\n'
               '  - 子项乙：未做。' + '字' * 700 + '\n'
               '  - 子项丙：未做。' + '字' * 700 + '\n')
        self.assertEqual(self.check(doc), [])

    def test_nested_entry_over_cap_fails_even_under_a_long_ok_round(self):
        doc = '- 轮次：未做。 <!-- long-ok: grouped round -->\n  - 超长子项：未做。' + '字' * 1600 + '\n'
        problems = self.check(doc)
        self.assertEqual(len(problems), 1)
        self.assertEqual(problems[0][1], 2)
        self.assertIn('nested entry', problems[0][2])

    def test_long_ok_marker_without_reason_still_fails(self):
        doc = '- 超长项：未做。 <!-- long-ok:   -->' + '字' * 1500 + '\n'
        problems = self.check(doc)
        self.assertEqual(len(problems), 1)
        self.assertIn('cap 1500', problems[0][2])

    def test_invalid_status_words_fail(self):
        for bad in ('开发中', '已合入', '待试玩', '修法已接入', '阻塞'):
            with self.subTest(bad=bad):
                problems = self.check(f'- 某功能：{bad}（说明）。\n')
                self.assertEqual(len(problems), 1)
                self.assertIn('invalid or missing status', problems[0][2])

    def test_missing_colon_or_status_fails(self):
        problems = self.check('- 没有冒号也没有状态的一行\n')
        self.assertEqual(len(problems), 1)
        self.assertIn('invalid or missing status', problems[0][2])

    def test_ready_entry_without_backticked_scene_fails(self):
        # Bare scene id without backticks must still fail.
        problems = self.check('- 某功能：已接入待自动测（看 hat_ferry）。\n')
        self.assertEqual(len(problems), 1)
        self.assertIn('backticked scene id', problems[0][2])

    def test_ready_entry_with_unknown_backticked_scene_fails(self):
        problems = self.check('- 某功能：已接入待自动测（`no_such_scene`）。\n')
        self.assertEqual(len(problems), 1)
        self.assertIn('backticked scene id', problems[0][2])

    def test_ready_entry_scene_on_continuation_line_passes(self):
        doc = '- 某功能：已接入待自动测。\n  场景 `hat_ferry`。\n'
        self.assertEqual(self.check(doc), [])

    def test_in_progress_section_heading_fails(self):
        doc = '# 待办\n\n## 进行中\n\n- 某项：未做。\n'
        problems = self.check(doc)
        self.assertEqual(len(problems), 1)
        self.assertEqual(problems[0][1], 3)
        self.assertIn('进行中', problems[0][2])

    def test_fenced_code_blocks_are_ignored(self):
        doc = '# 待办\n\n```md\n## 进行中\n- 假条目：开发中。\n```\n\n- 真条目：未做。\n'
        self.assertEqual(self.check(doc), [])

    def test_cli_check_flag_exit_codes(self):
        with tempfile.TemporaryDirectory() as tmp:
            bad = Path(tmp) / 'bad.md'
            bad.write_text('## 进行中\n- 项：开发中。\n', encoding='utf-8')
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                code_warn = check_todo.main([str(bad)])
            self.assertEqual(code_warn, 0)
            self.assertIn('进行中', out.getvalue())

            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                code_fail = check_todo.main(['--check', str(bad)])
            self.assertEqual(code_fail, 1)

    def test_real_repo_todo_passes(self):
        self.assertEqual(check_todo.check_file(check_todo.DEFAULT_TODO), [])

    def test_gates_registers_todo_format_at_land(self):
        import gates
        land_names = {g.name for g in gates.select(['docs/TODO.md'], 'land')}
        ci_names = {g.name for g in gates.select(['docs/TODO.md'], 'ci')}
        self.assertIn('todo-format', land_names)
        self.assertNotIn('todo-format', ci_names)


if __name__ == '__main__':
    unittest.main(verbosity=2)
