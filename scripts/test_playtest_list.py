"""The playtest list: appearance items stay out, only the last two feedback rounds are listed, hints are hand-written,
and only scenes that need the player's hand are listed (watch-only scenes are accepted from their demo)."""
import json
import sys
import unittest
from unittest import mock
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import playtest_list


class AppearanceOnlyTests(unittest.TestCase):
    def test_art_and_cinema_titles_stay_out(self):
        self.assertTrue(playtest_list.appearance_only(('美术遗漏', '美术遗漏：部分接入（待看页逐件通过／不通过）。')))
        self.assertTrue(playtest_list.appearance_only(('放映室首页', '放映室首页：已接入待试玩。打开「晒太阳」。')))

    def test_pointer_to_the_preview_pages_stays_out(self):
        self.assertTrue(playtest_list.appearance_only(('某反馈', '某反馈：部分接入。完成标准可在待你查看里逐件确认。')))

    def test_playtest_items_stay(self):
        self.assertFalse(playtest_list.appearance_only(
            ('窝入口与 2×2 大窝', '窝入口与 2×2 大窝：已接入待试玩。家庭场「灵胖进大草窝过夜」。')))
        self.assertFalse(playtest_list.appearance_only(
            ('纸箱与美术', '纸箱与美术：部分接入。看FG-09是否还有两个纸箱重叠。')))


TODO = (Path(__file__).resolve().parent.parent / 'docs/TODO.md').read_text(encoding='utf-8')
SCENES, NUMBERS, FIELD_ORDER = playtest_list.load_museum()
CURRENT = playtest_list.todo_items(TODO)
ROWS = playtest_list.menu(CURRENT, set(), SCENES, NUMBERS, FIELD_ORDER)
BY_SCENE = {r['scenes'][0]['id']: r for r in ROWS if r['scenes']}
WATCH = playtest_list.load_watch()


def synthetic_menu(text):
    """The rows a TODO text alone makes: the real review inbox's manual cards stay out."""
    with mock.patch.object(playtest_list, 'inbox_scenes', return_value=[]):
        return playtest_list.menu(playtest_list.todo_items(text), set(), SCENES, NUMBERS, FIELD_ORDER)


def synthetic_rows(text):
    with mock.patch.object(playtest_list, 'inbox_scenes', return_value=[]):
        return playtest_list.scene_rows(playtest_list.todo_items(text), set(), SCENES, NUMBERS, FIELD_ORDER)
SYNTHETIC = """- **2026-11-22 反馈**（x）：
  - 甲演出：已接入待试玩。DN-11 看孩子顶嘴。
- **2026-11-20 反馈**（x）：
  - 乙演出：已接入待试玩。WT-06 看追猎。
- **2026-11-19 反馈**（x）：
  - 丙演出：已接入待试玩。FG-01 看挖洞。DN-12 看睡位。
  - 丁演出：已接入待试玩。看一个未指名场景。
"""
UNLINKED = """- **2026-11-22 反馈**（x）：
  - 短项：已接入待试玩。看两只在这里撞上。
"""


class RecentRoundsTests(unittest.TestCase):
    def recent(self, text):
        return playtest_list.recent_feedback(playtest_list.todo_items(text), SCENES, NUMBERS)

    def test_only_two_latest_rounds_name_scenes(self):
        ids, _ = self.recent(SYNTHETIC)
        self.assertEqual({'den_mold_child_exile', 'pred_range'}, ids)
        self.assertNotIn('dig', ids)

    def test_real_list_holds_only_hands_on_scenes(self):
        self.assertTrue(BY_SCENE)
        for sid, row in BY_SCENE.items():
            self.assertFalse(row['watch_only'], sid)
        for sid in ('dig', 'forage', 'excited_leak', 'shop_build'):
            self.assertNotIn(sid, BY_SCENE)

    def test_unnamed_item_outside_recent_rounds_drops(self):
        rows = synthetic_menu(SYNTHETIC)
        self.assertEqual({'den_mold_child_exile'}, {r['scenes'][0]['id'] for r in rows})


class WatchTextTests(unittest.TestCase):
    def test_every_listed_scene_has_a_hint(self):
        for sid, row in BY_SCENE.items():
            self.assertTrue(row['watch'], sid)

    def test_hints_are_short_and_never_quote_the_user(self):
        for sid, text in WATCH.items():
            self.assertNotIn('「', text, sid)
            self.assertNotIn('」', text, sid)
            self.assertLessEqual(len(text), playtest_list.WATCH_MAX, sid)

    def test_hint_keys_are_real_scenes(self):
        self.assertFalse(set(WATCH) - set(SCENES))

    def test_row_hint_is_exactly_the_scene_hint(self):
        for sid, row in BY_SCENE.items():
            self.assertEqual(WATCH[sid], row['watch'])

    def test_no_misattributed_sentences(self):
        # these once got the MD-17 sentence, the SP-01 text or the process item (清单范围)
        for sid in ('den_mold_child_exile', 'den_mold_keep', 'pred_range', 'pred_perch_hunt'):
            if sid not in BY_SCENE:  # its item left the two recent rounds
                continue
            watch = BY_SCENE[sid]['watch']
            for bad in ('漏尿', '清单', 'M 菜单', 'SP-01', '满约'):
                self.assertNotIn(bad, watch, sid)

    def test_scene_without_a_hint_shows_title_only(self):
        with mock.patch.object(playtest_list, 'load_watch', return_value={}):
            rows = synthetic_menu(SYNTHETIC)
        self.assertEqual([''], [r['watch'] for r in rows])


class SplitTests(unittest.TestCase):
    def test_menu_keeps_only_scenes_that_need_the_players_hand(self):
        rows = synthetic_rows(SYNTHETIC)
        self.assertEqual({'den_mold_child_exile'}, {r['scenes'][0]['id'] for r in rows if not r['watch_only']})
        self.assertEqual({'pred_range'}, {r['scenes'][0]['id'] for r in rows if r['watch_only']})

    def test_classification_uses_the_items_the_scene_hands_over_and_the_hand_step_list(self):
        # den_mold_child_exile hands over the mold remover; pred_range hands over nothing and asks nothing.
        self.assertFalse(playtest_list.watch_only('den_mold_child_exile'))
        self.assertTrue(playtest_list.watch_only('pred_range'))
        # Both hand over nothing, but their point is a click in the interaction wheel or a right-click.
        self.assertFalse(playtest_list.watch_only('pile_guard'))
        self.assertFalse(playtest_list.watch_only('pet_answers'))
        # A scene number names the scene too (manual inbox cards may carry one).
        self.assertTrue(playtest_list.watch_only('WT-06'))
        self.assertFalse(playtest_list.watch_only('MD-38'))
        # A demo of a scene that no longer exists cannot claim the scene's playtest id.
        self.assertFalse(playtest_list.watch_only('no_such_scene'))

    def test_verdict_id_carries_the_scene_and_the_runtime(self):
        self.assertEqual('playtest.pred_range.aaaaaaaaa', playtest_list.playtest_verdict('pred_range', 'a' * 40))

    def test_demo_needed_lists_watch_only_scenes_without_a_demo_at_the_installed_runtime(self):
        import subprocess
        import tempfile

        def rev(name):
            return subprocess.run(['git', '-C', str(Path(__file__).resolve().parent), 'rev-parse', name],
                                  capture_output=True, text=True, check=True).stdout.strip()

        head, older = rev('HEAD'), rev('4be8c3ae9')
        with tempfile.TemporaryDirectory() as tmp:
            previews = Path(tmp)
            (previews/'demo-pred_range').mkdir()
            (previews/'demo-pred_range/colab_meta.json').write_text(json.dumps({'commit': head}), encoding='utf-8')
            (previews/'demo-sacrifice_carry').mkdir()
            (previews/'demo-sacrifice_carry/colab_meta.json').write_text(json.dumps({'commit': older}), encoding='utf-8')
            (previews/'demo-shore_family').mkdir()
            (previews/'demo-shore_family/digest.json').write_text(json.dumps({'recording': {'commit': head}}), encoding='utf-8')
            needed = playtest_list.demo_needed(head, previews)
        self.assertNotIn('shore_family', needed)          # recorded on the installed runtime's code
        self.assertNotIn('pred_range', needed)
        self.assertIn('sacrifice_carry', needed)          # recorded before the installed runtime
        self.assertIn('den_raid', needed)                 # no demo at all
        self.assertLessEqual(set(needed), {r['scenes'][0]['id'] for r in playtest_list.scene_rows(
            CURRENT, set(), SCENES, NUMBERS, FIELD_ORDER) if r['watch_only']})

    def test_markdown_marks_watch_only_rows_as_demo_accepts(self):
        d = dict(scenes={'a': ('场地', 'AA-01 甲'), 'b': ('场地', 'AA-02 乙')}, fields=[('场地', ['a', 'b'])],
                 rows={'a': dict(watches=['看'], status='已接入待试玩', watch_only=True),
                       'b': dict(watches=['看'], status='已接入待试玩', watch_only=False)},
                 unnamed=[], gone={}, items=[])
        text = playtest_list.markdown(d, 'a' * 40, 'b' * 40, '--since')
        self.assertIn('AA-01 甲｜已接入待试玩｜录像验收｜看', text)
        self.assertIn('AA-02 乙｜已接入待试玩｜看', text)

    def test_demo_without_a_recorded_commit_counts_as_needed(self):
        import subprocess
        import tempfile

        head = subprocess.run(['git', '-C', str(Path(__file__).resolve().parent), 'rev-parse', 'HEAD'],
                              capture_output=True, text=True, check=True).stdout.strip()
        with tempfile.TemporaryDirectory() as tmp:
            previews = Path(tmp)
            (previews/'demo-den_raid').mkdir()
            (previews/'demo-den_raid/digest.json').write_text('{}', encoding='utf-8')
            needed = playtest_list.demo_needed(head, previews)
        self.assertIn('den_raid', needed)


class DemoRequeueTests(unittest.TestCase):
    """A failed demo is recorded again once its fix landed; one with no fix since, a pass, or a hands-on scene is not."""

    def needed(self, scene, verdict, ts='2026-12-07T18:01:33.830+00:00', recorded='2026-12-06T20:26:32+00:00'):
        import subprocess
        import tempfile

        head = subprocess.run(['git', '-C', str(Path(__file__).resolve().parent), 'rev-parse', 'HEAD'],
                              capture_output=True, text=True, check=True).stdout.strip()
        with tempfile.TemporaryDirectory() as tmp:
            previews = Path(tmp)/'previews'
            (previews/f'demo-{scene}').mkdir(parents=True)
            (previews/f'demo-{scene}'/'digest.json').write_text(
                json.dumps({'recording': {'commit': head, 'recorded': recorded}}), encoding='utf-8')
            (previews.parent/'reports').mkdir()
            (previews.parent/'reports/verdicts.jsonl').write_text(
                json.dumps({'id': f'demo-{scene}', 'verdict': verdict, 'ts': ts}) + '\n', encoding='utf-8')
            with mock.patch.object(playtest_list, 'demo_scenes', return_value=[]):
                return playtest_list.demo_needed(head, previews)

    def test_failed_demo_is_relisted_once_its_fix_landed(self):
        # pred_fall_tend failed on 12-07; the TODO's J1 fix commits (daca6d16a, 2bf401f33) are from 12-08.
        self.assertIn('pred_fall_tend', self.needed('pred_fall_tend', 'fail'))

    def test_failed_demo_without_a_fix_since_is_not_relisted(self):
        # pred_fledging's TODO entries still say 未做：雏鸟不飞 (J5) and 未合入 (PT-02/PT-05).
        self.assertNotIn('pred_fledging', self.needed('pred_fledging', 'fail', ts='2026-12-07T18:12:20.216+00:00'))

    def test_passed_demo_is_not_relisted(self):
        self.assertNotIn('pred_fall_tend', self.needed('pred_fall_tend', 'pass'))

    def test_hands_on_scene_is_never_relisted(self):
        self.assertFalse(playtest_list.watch_only('rule_eat_struck'))
        self.assertNotIn('rule_eat_struck',
                         self.needed('rule_eat_struck', 'fail', ts='2026-12-07T18:18:07.214+00:00'))

    def test_todo_fix_evidence_for_the_failed_watch_only_demos(self):
        cases = {
            'kid_sails_independent': ('2026-12-07T03:41:37.481+00:00', False),
            'pred_fledging': ('2026-12-07T18:12:20.216+00:00', False),
            'kid_boat_play': ('2026-12-07T18:09:18.406+00:00', False),
            'pred_fall_tend': ('2026-12-07T18:01:33.830+00:00', True),
            'rain_ashore': ('2026-12-07T17:59:07.582+00:00', False),
        }
        for scene, (ts, landed) in cases.items():
            self.assertEqual(landed, playtest_list.fix_landed(scene, ts, CURRENT, SCENES, NUMBERS), scene)


class UnlinkedRowTests(unittest.TestCase):
    def test_unlinked_items_are_not_menu_rows(self):
        self.assertEqual([], synthetic_menu(UNLINKED))

    def test_real_menu_has_only_scene_rows(self):
        self.assertTrue(ROWS)
        self.assertTrue(all(row['scenes'] for row in ROWS))


if __name__ == '__main__':
    unittest.main()
