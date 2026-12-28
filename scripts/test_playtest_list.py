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
    with mock.patch.object(playtest_list, 'inbox_scenes', return_value=[]), mock.patch.object(playtest_list, 'inbox_playtest_items', return_value=[]):
        return playtest_list.menu(playtest_list.todo_items(text), set(), SCENES, NUMBERS, FIELD_ORDER)


def synthetic_rows(text):
    with mock.patch.object(playtest_list, 'inbox_scenes', return_value=[]), mock.patch.object(playtest_list, 'inbox_playtest_items', return_value=[]):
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
            if sid in WATCH:  # a manually carded scene without a hand-written hint shows its card title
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

    def test_a_scene_with_a_manual_card_is_hands_on_and_needs_no_demo(self):
        card = [dict(id='pt-x', kind='playtest', scene='pred_range', title='x')]
        with mock.patch.object(playtest_list, 'inbox_playtest_items', return_value=[]):
            self.assertTrue(playtest_list.watch_only('pred_range'))
        with mock.patch.object(playtest_list, 'inbox_playtest_items', return_value=card):
            self.assertFalse(playtest_list.watch_only('pred_range'))
            self.assertNotIn('pred_range', playtest_list.demo_scenes())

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
        accepting = ['pred_range_watch', 'sacrifice_carry', 'shore_family', 'den_raid']
        with tempfile.TemporaryDirectory() as tmp:
            previews = Path(tmp)
            (previews/'demo-pred_range_watch').mkdir()
            (previews/'demo-pred_range_watch/colab_meta.json').write_text(json.dumps({'commit': head}), encoding='utf-8')
            (previews/'demo-sacrifice_carry').mkdir()
            (previews/'demo-sacrifice_carry/colab_meta.json').write_text(json.dumps({'commit': older}), encoding='utf-8')
            (previews/'demo-shore_family').mkdir()
            (previews/'demo-shore_family/digest.json').write_text(json.dumps({'recording': {'commit': head}}), encoding='utf-8')
            # Read this checkout's TODO, not the main checkout's: the two differ while a worktree edits it.
            with mock.patch.object(playtest_list, 'ROOT', Path(__file__).resolve().parent.parent), \
                    mock.patch.object(playtest_list, 'demo_scenes', return_value=accepting):
                needed = playtest_list.demo_needed(head, previews)
        self.assertNotIn('shore_family', needed)          # recorded on the installed runtime's code
        self.assertNotIn('pred_range_watch', needed)
        self.assertIn('sacrifice_carry', needed)          # recorded before the installed runtime
        self.assertIn('den_raid', needed)                 # no demo at all
        self.assertLessEqual(set(needed), set(accepting))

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
            with mock.patch.object(playtest_list, 'demo_scenes', return_value=['den_raid']):
                needed = playtest_list.demo_needed(head, previews)
        self.assertIn('den_raid', needed)


FIXTURE_SCENES = {'alpha': ('场地', 'AA-01 甲'), 'beta': ('场地', 'AA-02 乙')}
FIXTURE_NUMBERS = {'AA-01': 'alpha', 'AA-02': 'beta'}


class DemoRequeueTests(unittest.TestCase):
    """A failed demo is recorded again once its own clause records a landed fix; no fix, another scene's 未做 or
    修法 in the same grouped bullet, a commit outside 修法, a stale verdict, a pass or a hands-on scene never does."""

    OLD = '4be8c3ae9'  # a real commit made before HEAD

    @classmethod
    def setUpClass(cls):
        from datetime import datetime
        import subprocess

        cls.head = subprocess.run(['git', '-C', str(Path(__file__).resolve().parent), 'rev-parse', 'HEAD'],
                                  capture_output=True, text=True, check=True).stdout.strip()
        cls.head_short = subprocess.run(['git', '-C', str(Path(__file__).resolve().parent), 'rev-parse', '--short=9', 'HEAD'],
                                        capture_output=True, text=True, check=True).stdout.strip()
        old = datetime.fromisoformat(playtest_list.commit_time(cls.OLD))
        new = datetime.fromisoformat(playtest_list.commit_time(cls.head))
        cls.verdict = (old + (new - old)/2).isoformat()

    def evidence(self, text):
        return playtest_list.fix_landed('alpha', self.verdict, [('某条', text)], FIXTURE_SCENES, FIXTURE_NUMBERS)

    def state(self, text):
        return playtest_list.fix_state('alpha', self.verdict, [('某条', text)], FIXTURE_SCENES, FIXTURE_NUMBERS)

    def needed(self, scene, verdict, ts, recorded, todo):
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            previews = Path(tmp)/'previews'
            (previews/f'demo-{scene}').mkdir(parents=True)
            (previews/f'demo-{scene}'/'digest.json').write_text(
                json.dumps({'recording': {'commit': self.head, 'recorded': recorded}}), encoding='utf-8')
            (previews/'inbox').mkdir()
            (previews/'inbox/items.json').write_text(
                json.dumps([{'id': f'demo-{scene}', 'kind': 'motion'}]), encoding='utf-8')
            (previews.parent/'reports').mkdir()
            (previews.parent/'reports/verdicts.jsonl').write_text(
                json.dumps({'id': f'demo-{scene}', 'verdict': verdict, 'ts': ts}) + '\n', encoding='utf-8')
            with mock.patch.object(playtest_list, 'demo_scenes', return_value=[]), \
                    mock.patch.object(playtest_list, 'todo_items', return_value=todo):
                notes = []
                return playtest_list.demo_needed(self.head, previews, notes), notes

    def test_own_item_with_a_later_fix_is_a_fix(self):
        self.assertTrue(self.evidence(f'AA-01 甲：已接入待试玩。修法（{self.head_short}）：改法。'))

    def test_fix_older_than_the_verdict_is_not_a_fix(self):
        self.assertFalse(self.evidence(f'AA-01 甲：已接入待试玩。修法（{self.OLD}）：改法。'))

    def test_commit_outside_the_fix_segment_is_ignored(self):
        self.assertFalse(self.evidence(f'AA-01 甲：已接入待试玩。12-08 复现于 {self.head_short}。修法（{self.OLD}）：改法。'))

    def test_commit_before_修法_in_the_same_clause_is_ignored(self):
        # The repro commit sits before 修法 in one sentence; only commits after 修法 belong to the fix.
        self.assertFalse(self.evidence(f'AA-01 甲：已接入待试玩。12-08 复现于 {self.head_short} 修法（{self.OLD}）：改法。'))

    def test_commit_not_in_head_is_ignored(self):
        self.assertFalse(self.evidence('AA-01 甲：已接入待试玩。修法（012345678）：改法。'))

    def test_undone_scene_is_not_a_fix(self):
        self.assertFalse(self.evidence(f'AA-01 甲：已接入待试玩。未做：某事。修法（{self.head_short}）：改法。'))

    def test_another_scenes_undone_note_does_not_block_this_scene(self):
        self.assertTrue(self.evidence(
            f'已接入待试玩（`alpha`、`beta`）。beta 未做：某事；alpha「原话」修法（{self.head_short}）：改法。'))

    def test_another_scenes_fix_does_not_trigger_this_scene(self):
        text = f'已接入待试玩（`alpha`、`beta`）。alpha「原话」。beta 修法（{self.head_short}）：改法。'
        self.assertFalse(self.evidence(text))
        self.assertEqual('ambiguous', self.state(text))

    def test_scene_alone_in_a_description_and_a_fix_clause_resolves(self):
        # The scene gets its own description clause and its own 修法 clause; the fix clause decides.
        text = f'已接入待试玩（`alpha`、`beta`）。看 alpha。alpha 修法（{self.head_short}）：改法。'
        self.assertEqual('fixed', self.state(text))
        self.assertEqual('unfixed', self.state(text.replace(self.head_short, self.OLD)))

    def test_a_scene_named_only_in_a_group_has_no_isolatable_fix(self):
        text = f'已接入待试玩（`alpha`、`beta`）。未做：某事；修法（{self.head_short}）：改法。'
        self.assertEqual('ambiguous', self.state(text))

    def test_needed_lists_a_failed_demo_fixed_since_its_verdict(self):
        todo = [('某条', f'PT-11 pred_fall_tend：已接入待试玩。修法（{self.head_short}）：改法。')]
        needed, notes = self.needed('pred_fall_tend', 'fail', self.verdict, '2020-01-01T00:00:00+00:00', todo)
        self.assertIn('pred_fall_tend', needed)
        self.assertEqual([], notes)

    def test_needed_ignores_a_verdict_older_than_its_video(self):
        todo = [('某条', f'PT-11 pred_fall_tend：已接入待试玩。修法（{self.head_short}）：改法。')]
        needed, notes = self.needed('pred_fall_tend', 'fail', self.verdict, '2999-01-01T00:00:00+00:00', todo)
        self.assertNotIn('pred_fall_tend', needed)
        self.assertEqual([], notes)

    def test_needed_ignores_a_pass(self):
        todo = [('某条', f'PT-11 pred_fall_tend：已接入待试玩。修法（{self.head_short}）：改法。')]
        needed, _ = self.needed('pred_fall_tend', 'pass', self.verdict, '2020-01-01T00:00:00+00:00', todo)
        self.assertNotIn('pred_fall_tend', needed)

    def test_needed_never_lists_a_hands_on_scene(self):
        todo = [('某条', f'TN-73 rule_eat_struck：已接入待试玩。修法（{self.head_short}）：改法。')]
        self.assertFalse(playtest_list.watch_only('rule_eat_struck'))
        needed, _ = self.needed('rule_eat_struck', 'fail', self.verdict, '2020-01-01T00:00:00+00:00', todo)
        self.assertNotIn('rule_eat_struck', needed)

    def test_needed_reports_a_scene_only_a_grouped_item_names(self):
        todo = [('某条', f'已接入待试玩（`pred_fall_tend`、`pred_range`）。修法（{self.head_short}）：改法。')]
        needed, notes = self.needed('pred_fall_tend', 'fail', self.verdict, '2020-01-01T00:00:00+00:00', todo)
        self.assertNotIn('pred_fall_tend', needed)
        self.assertEqual(['pred_fall_tend'], notes)

    def test_verdict_stale_compares_parsed_times(self):
        # 12-07T18:01Z is newer than 12-08T01:00+08 (12-07T17:00Z): not stale, though the strings sort the other way.
        self.assertFalse(playtest_list.verdict_stale(
            {'ts': '2026-12-07T18:01:33+00:00'}, '2026-12-08T01:00:00+08:00'))
        self.assertTrue(playtest_list.verdict_stale(
            {'ts': '2026-12-07T18:01:33+00:00'}, '2026-12-08T02:00:00+00:00'))


def commit(rev):
    import subprocess

    return subprocess.run(['git', '-C', str(Path(__file__).resolve().parent), 'rev-parse', rev],
                          capture_output=True, text=True, check=True).stdout.strip()


JUDGED = 'e32ffe263'   # the runtime a hands-on verdict was made on
SAME = 'b325c9d54'     # a docs-only commit after it: identical game content
CHANGED = 'b81a0af07'  # edits src/: different game content


class ResolveVerdictTests(unittest.TestCase):
    """A verdict belongs to what it judged: a demo's recorded video, or a hands-on card's runtime content."""

    def record(self, ident, ts, verdict='fail'):
        return dict(id=ident, verdict=verdict, ts=ts, reasons=[], note='')

    def test_a_demo_keeps_the_verdict_made_after_it_was_recorded_on_any_runtime(self):
        # Judged on b81a0af07 after its 04:44 recording; the runtime then moved to e32ffe263 and no new video was recorded.
        ident = 'playtest.pred_range_watch.b81a0af07'
        records = {ident: self.record(ident, '2026-12-11T12:45:57+00:00')}
        self.assertTrue(playtest_list.watch_only('pred_range_watch'))
        self.assertEqual(records[ident], playtest_list.resolve_verdict(
            'pred_range_watch', records, commit(JUDGED), '2026-12-11T04:44:31+00:00'))

    def test_a_newer_video_waits_again(self):
        ident = 'playtest.pred_range_watch.b81a0af07'
        records = {ident: self.record(ident, '2026-12-11T12:45:57+00:00')}
        self.assertIsNone(playtest_list.resolve_verdict(
            'pred_range_watch', records, commit(JUDGED), '2026-12-11T13:00:00+00:00'))

    def test_a_watch_only_demo_reads_both_id_families_and_keeps_the_newest(self):
        old = self.record('demo-pred_range_watch', '2026-12-11T06:00:00+00:00', 'pass')
        new = self.record('playtest.pred_range_watch.95cc9e1e8', '2026-12-11T12:00:00+00:00')
        records = {old['id']: old, new['id']: new}
        self.assertEqual(new, playtest_list.resolve_verdict(
            'pred_range_watch', records, recorded='2026-12-11T04:44:31+00:00'))

    def test_a_hands_on_card_carries_its_verdict_between_identical_content_runtimes(self):
        ident = f'playtest.pile_guard.{JUDGED}'
        records = {ident: self.record(ident, '2026-12-11T12:00:00+00:00', 'pass')}
        self.assertFalse(playtest_list.watch_only('pile_guard'))
        self.assertEqual(records[ident], playtest_list.resolve_verdict('pile_guard', records, commit(SAME)))
        self.assertIsNone(playtest_list.resolve_verdict('pile_guard', records, commit(CHANGED)))

    def test_a_hands_on_card_ignores_a_demo_record(self):
        ident = 'demo-pile_guard'
        records = {ident: self.record(ident, '2026-12-11T12:00:00+00:00', 'pass')}
        self.assertIsNone(playtest_list.resolve_verdict('pile_guard', records, commit(SAME)))

    def test_a_runtime_the_repository_lacks_matches_nothing(self):
        ident = 'playtest.pile_guard.012345678'
        records = {ident: self.record(ident, '2026-12-11T12:00:00+00:00', 'pass')}
        self.assertIsNone(playtest_list.resolve_verdict('pile_guard', records, commit(SAME)))


class MenuPayloadVerdictTests(unittest.TestCase):
    def test_the_page_gets_the_record_that_still_judges_a_hands_on_row(self):
        ident = f'playtest.pile_guard.{JUDGED}'
        records = {ident: dict(id=ident, verdict='pass', ts='2026-12-11T12:00:00+00:00', reasons=[], note='')}
        with mock.patch('review_verdicts.latest', return_value=records), \
                mock.patch.object(playtest_list, 'last_played', return_value=None):
            same = playtest_list.menu_payload(until=commit(SAME))
            changed = playtest_list.menu_payload(until=commit(CHANGED))
        self.assertEqual(same['verdicts']['pile_guard']['id'], ident)
        self.assertEqual(changed['verdicts'], {})


class UnlinkedRowTests(unittest.TestCase):
    def test_unlinked_items_are_not_menu_rows(self):
        self.assertEqual([], synthetic_menu(UNLINKED))

    def test_real_menu_has_only_scene_rows(self):
        self.assertTrue(ROWS)
        self.assertTrue(all(row['scenes'] for row in ROWS))


class LifeAreaMenuTests(unittest.TestCase):
    def test_scenes_catalog_lists_only_the_six_life_areas(self):
        catalog = playtest_list.life_areas_catalog()
        self.assertEqual([g['title'] for g in catalog['groups']], ['生活区'])
        fields = catalog['groups'][0]['fields']
        self.assertEqual([f['id'] for f in fields], ['life'])
        self.assertEqual([s['id'] for s in fields[0]['scenes']],
                         ['life_woodland', 'life_pond', 'life_park', 'life_riverbank', 'life_village', 'life_snow'])

    def test_life_weather_schedule_deterministic_and_varied(self):
        import museum_scenarios as ms
        for sid in ms.LIFE_AREAS:
            first = ms.weather_schedule(20261228, 48000, sid)
            again = ms.weather_schedule(20261228, 48000, sid)
            other = ms.weather_schedule(20261229, 48000, sid)
            self.assertEqual(first, again)
            self.assertNotEqual(first, other)
            self.assertTrue(any('weather rain ' in cmd for _, cmd in first), (sid, first))
            self.assertTrue(any('weather thunder ' in cmd for _, cmd in first), (sid, first))
            tods = [t % 24000 for t, cmd in first if 'clear' not in cmd]
            self.assertGreaterEqual(abs(tods[0] - tods[1]), 800, (sid, tods))

    def test_cards_only_menu_lists_only_open_inbox_playtest_cards(self):
        cards = [('pile_guard', 'MD-38 偷粮堆'), ('kin_stand', 'FM-37 护孕')]
        passed = f'playtest.pile_guard.{JUDGED}'
        records = {passed: dict(id=passed, verdict='pass', ts='2026-12-11T12:00:00+00:00', reasons=[], note='')}
        with mock.patch.object(playtest_list, 'inbox_scenes', return_value=cards), \
                mock.patch('review_verdicts.latest', return_value=records):
            payload = playtest_list.menu_payload(until=commit(SAME), cards_only=True)
        self.assertIsNone(payload['since'])
        self.assertEqual([row['scenes'][0]['id'] for row in payload['items']], ['kin_stand'])


if __name__ == '__main__':
    unittest.main()
