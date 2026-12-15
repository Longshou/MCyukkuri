"""Offline unit tests for demo_digest.py: presentation trace records -> moments with locators, the problem flags (each caught on a
deliberately broken input and silent on a clean one), the SEG@SEC clock, the --at window, and the inbox demo collection."""
import argparse
import contextlib
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT / 'scripts') not in sys.path:
    sys.path.insert(0, str(ROOT / 'scripts'))

import demo_digest as dd
import demo_record as dr
import preview

A = '11111111-1111-1111-1111-111111111111'
B = '22222222-2222-2222-2222-222222222222'
START = 1000  # game time of scene tick 0


def trace(t, uid, kind, **body):
    row = dict(v=1, run='r1', seq=t, t=t, dim='minecraft:overworld', win='s', u=uid, k=kind, src='server')
    if kind == 'st':
        row['st'] = body
    else:
        row.update(body)
    return '[00:00:00] [Server thread/INFO] [MCYukkuri/]: [trace] ' + json.dumps(row)


def ev(cat, uid, t, msg, species='reimu'):
    return (f'[00:00:00] [Server thread/INFO] [MCYukkuri/]: [{cat}] {species} #1 uuid={uid} t={t} dim=minecraft:overworld '
            f'pos=0, 64, 0 {msg}')


def speech(uid, t, event, until):
    return ev('speech', uid, t, f'line event={event} line=reimu.adult.{event} key=dialogue.mcyukkuri.original.reimu.adult.w1_{event} '
                                f'until={until} voiceTier=adult shown=台词{event}')


def st(t, uid, face, clip, start=None):
    return trace(START + t, uid, 'st', face=face, animation=clip, animationStart=START + (t if start is None else start),
                 behavior='idle')


TRAITS = dict(intelligence=50, friendliness=50, boldness=50, attachment=80, self_control=30)


def sourced_log():
    """A sourced recording (scene ticks; video from 80): every flag's broken input once, plus clean stretches."""
    at = ['entity/presentation/Performances.java:22', 'pet/rules/RuleReaction.java:76', 'pet/rules/Conscience.java:300']
    return [
        trace(START + 70, A, 'pr', species='reimu', form='reimu', stage='adult', traits=TRAITS),
        trace(START + 70, B, 'pr', species='marisa', form='marisa', stage='adult', traits=TRAITS),
        st(70, A, 'neutral', 'idle'), st(70, B, 'neutral', 'idle'),
        trace(START + 70, A, 'fs', **{'from': 'presenter', 'id': 'idle', 'face': 'neutral'}),
        # 100: a semantic performance (row, its call site) -> droop with teary; the line comes with it.
        trace(START + 100, A, 'pf', sem='fear.cower', row='fear_tremble_afraid_short', shown=True,
              facts=dict(line='rule_yield', stage='adult', state='', band='', witnessed=None, relation='', capability=[]), at=at),
        trace(START + 100, A, 'fs', **{'from': 'row', 'id': 'fear_tremble_afraid_short', 'face': 'teary'}),
        st(100, A, 'teary', 'droop'),
        speech(A, START + 100, 'rule_yield', START + 160),
        trace(START + 100, A, 'ev', cat='speech', msg='line event=rule_yield line=reimu.adult.rule_yield key=dialogue.mcyukkuri.'
              'original.reimu.adult.w1_rule_yield until=1160 voiceTier=adult shown=台词rule_yield', pos=[0, 64, 0],
              at=['entity/YukkuriEntity.java:1768', 'entity/YukkuriEntity.java:1400', *at]),
        st(160, A, 'teary', 'idle'),
        # 200: the same droop again within 12 s (repeat-clip), then a 1-tick face (short-face) and happy straight into cry.
        st(200, A, 'teary', 'droop'),
        st(240, A, 'happy', 'idle'),
        st(261, A, 'neutral', 'idle'),
        st(262, A, 'happy', 'idle'),
        st(300, A, 'cry', 'idle'),
        # 340: neutral -> sukkiri_dazed resizes the eyes 1.06 (eye-jump); then down_angry held 12 s across two own lines (stiff-face).
        st(340, A, 'neutral', 'idle'),
        # 360: a reaction shown by its dialogue event (not a row): its own line's stack names the code that showed it.
        trace(START + 360, A, 'fs', **{'from': 'reaction', 'id': 'rule_sulk', 'face': 'sukkiri_dazed'}),
        st(360, A, 'sukkiri_dazed', 'puff'),
        speech(A, START + 360, 'rule_sulk', START + 390),
        trace(START + 360, A, 'ev', cat='speech', msg='line event=rule_sulk line=reimu.adult.rule_sulk key=dialogue.mcyukkuri.'
              'original.reimu.adult.w1_rule_sulk until=1390 voiceTier=adult shown=台词rule_sulk', pos=[0, 64, 0],
              at=['entity/YukkuriEntity.java:1768', 'entity/YukkuriEntity.java:1295', 'pet/rules/RuleReaction.java:75']),
        st(400, A, 'down_angry', 'brace'),
        speech(A, START + 450, 'rule_mutter', START + 500),
        speech(A, START + 560, 'rule_excuse', START + 600),
        # 640: a grief course at its peak while a row shows a joy face for 2 s (course-mismatch).
        ev('emotion', A, START + 620, 'course begun kind=grief strength=0.6 length=2400 about=null at=null attachment=80 '
                                      'selfControl=30 boldness=50 unease=10'),
        trace(START + 620, A, 'ev', cat='emotion', msg='course begun kind=grief strength=0.6 length=2400 about=null at=null '
              'attachment=80 selfControl=30 boldness=50 unease=10', pos=[0, 64, 0],
              at=['mind/EmotionCourse.java:757', 'mind/EmotionCourse.java:600', 'social/DollSnatch.java:88']),
        ev('emotion', A, START + 630, 'course stage kind=grief stage=peak elapsed=100/2400 comforted=false'),
        trace(START + 640, A, 'fs', **{'from': 'row', 'id': 'joy_bow_happy_short', 'face': 'happy'}),
        st(640, A, 'happy', 'bow'),
        trace(START + 700, A, 'fs', **{'from': 'course', 'id': 'grief.peak', 'face': 'teary'}),
        st(700, A, 'teary', 'droop'),
        ev('presentation', A, START + 700, 'presentation_fallback semantic=sad.lost row=sad_droop form=house_reimu target=idle:sad'),
        # B stays clean: one calm face, one gesture, no lines.
        st(300, B, 'closed_smile', 'greet'),
        st(400, B, 'closed_smile', 'idle'),
    ]


def sourced_timeline():
    frames = [dict(tick=t, gameTime=START + t, file=f'f{t}.png') for t in range(80, 801)]
    timeline = dr.build_timeline(sourced_log(), frames, dr.Labels.load(ROOT),
                                 scene_meta=dict(id='rule_song_sneak', number='TN-48', label='TN-48 测试', field='town', watch='看'))
    timeline['videos'] = [dict(file='demo-01.mp4', first_tick=80, last_tick=480, caption='1'),
                          dict(file='demo-02.mp4', first_tick=482, last_tick=800, caption='2')]
    return timeline


class DigestTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.repo = dd.Repo(ROOT)
        cls.timeline = sourced_timeline()
        cls.digest = dd.Digest(cls.timeline, cls.repo, 'demo-rule_song_sneak', recorded='2026-12-07T10:00:00+00:00').build()

    def flags(self, rule, actor='A'):
        return [f for f in self.digest['flags'] if f['rule'] == rule and f['actor'] == actor]

    def test_timeline_keeps_presentation_sources_and_call_stacks(self):
        t = self.timeline
        self.assertEqual(t['profiles'][A]['traits']['attachment'], 80)
        self.assertEqual([s['from'] for s in t['face_sources'][A]], ['presenter', 'row', 'reaction', 'row', 'course'])
        self.assertEqual(t['performances'][0]['sem'], 'fear.cower')
        self.assertEqual(t['speeches'][0]['at'][-1], 'pet/rules/Conscience.java:300')
        begun = next(c for c in t['courses'] if c['verb'] == 'begun')
        self.assertEqual((begun['kind'], begun['stage'], begun['at'][-1]), ('grief', 'onset', 'social/DollSnatch.java:88'))
        self.assertEqual(t['fallbacks'][0]['row'], 'sad_droop')
        # A restart of the same clip from its first frame is kept as a start; the droop at 200 is a new clip start.
        self.assertTrue(any(r['clip'] == 'droop' and r['scene_tick'] == 200 for r in t['trace_states'][A]))

    def test_clock_names_positions_like_user_feedback(self):
        clock = dd.Clock(self.timeline['videos'])
        self.assertEqual(clock.pos(100), '1@01.0')
        self.assertEqual(clock.pos(722), '2@12.0')
        self.assertEqual(clock.tick(2, 12), 722)
        self.assertEqual(dd.parse_at('2:12', clock), 722)
        self.assertEqual(dd.parse_at('5', clock), 180)

    def test_row_moment_carries_semantic_when_hold_and_call_site(self):
        m = next(m for m in self.digest['moments'] if m['kind'] == 'face' and m['tick'] == 100 and m['actor'] == 'A')
        self.assertEqual((m['from'], m['id'], m['sem'], m['event']), ('row', 'fear_tremble_afraid_short', 'fear.cower', 'rule_yield'))
        self.assertEqual(m['clip_start'], 'start')
        self.assertIsNone(m['when'])  # the unconditional row
        self.assertEqual(m['hold']['tier'], 'SHORT')
        self.assertAlmostEqual(m['hold']['lean'], .5 + .6 * .3 - .4 * -.2)
        self.assertEqual(m['loc']['call'], ['src/main/java/io/github/longshou/mcyukkuri/pet/rules/RuleReaction.java:76',
                                            'src/main/java/io/github/longshou/mcyukkuri/pet/rules/Conscience.java:300'])
        for key in ('row', 'sem', 'clip', 'face'):
            path, line = m['loc'][key].rsplit(':', 1)
            self.assertTrue((ROOT / path).is_file(), m['loc'][key])
            self.assertIn(m['id'] if key == 'row' else m['sem'] if key == 'sem' else m[key],
                          (ROOT / path).read_text(encoding='utf-8').splitlines()[int(line) - 1])
        say = next(m for m in self.digest['moments'] if m['kind'] == 'say' and m['event'] == 'rule_yield')
        self.assertFalse(say['guess'])
        self.assertIn('lang/zh_cn.json:', say['loc']['key'])

    def test_reaction_moment_points_at_the_code_that_showed_it(self):
        m = next(m for m in self.digest['moments'] if m['kind'] == 'face' and m['tick'] == 360)
        self.assertEqual((m['from'], m['id']), ('reaction', 'rule_sulk'))
        self.assertEqual(m['loc']['call'], ['src/main/java/io/github/longshou/mcyukkuri/pet/rules/RuleReaction.java:75'])
        self.assertNotIn('guess', m)

    def test_course_moment_points_at_course_row_and_trigger(self):
        m = next(m for m in self.digest['moments'] if m['kind'] == 'face' and m['tick'] == 700)
        self.assertEqual((m['from'], m['id'], m['course']), ('course', 'grief.peak', 'grief.peak'))
        self.assertIn('presentation/transitions.json:', m['loc']['course'])
        self.assertEqual(m['loc']['call'], ['src/main/java/io/github/longshou/mcyukkuri/social/DollSnatch.java:88'])

    def test_each_flag_catches_its_broken_input(self):
        repeat = self.flags('repeat-clip')
        self.assertEqual([(f['clip'], f['ticks']) for f in repeat], [('droop', [100, 200])])
        short = self.flags('short-face')
        self.assertEqual([(f['face'], f['ticks']) for f in short], [('neutral', [261])])
        self.assertIn(('happy>cry', [300]), [(f['pair'], f['ticks']) for f in self.flags('family-jump')])
        self.assertIn(('neutral>sukkiri_dazed', [360]), [(f['pair'], f['ticks']) for f in self.flags('eye-jump')])
        stiff = self.flags('stiff-face')
        self.assertEqual([(f['face'], f['changes']) for f in stiff], [('down_angry', 4)])
        mismatch = self.flags('course-mismatch')
        self.assertEqual([(f['face'], f['course']) for f in mismatch], [('happy', 'grief.peak')])
        self.assertEqual([f['row'] for f in self.flags('fallback-row')], ['sad_droop'])
        # The flag carries the locators of the moments it names.
        self.assertIn('src/main/java/io/github/longshou/mcyukkuri/pet/rules/RuleReaction.java:76', repeat[0]['loc']['call'])

    def test_facing_reports_the_fastest_turn_next_to_another_body(self):
        def pose(t, uid, x, by):
            return trace(START + t, uid, 'st', p=[x, 64.0, 0.0], by=by, face='open_smile', animation='predator_fly',
                         animationStart=START + 90)
        # A turns 150 deg in 10 ticks beside B at 1 block (a snap); a second turn of 170 deg happens 6 blocks away (ignored).
        log = [line for t in range(90, 140) for line in (pose(t, A, 0.0, 0.0 if t < 100 else 150.0), pose(t, B, 1.0, 0.0))]
        log += [line for t in range(140, 170) for line in (pose(t, A, 6.0 if t > 140 else 0.0, 0.0 if t < 150 else 170.0), pose(t, B, 12.0, 0.0))]
        frames = [dict(tick=t, gameTime=START + t, file=f'f{t}.png') for t in range(90, 170)]
        timeline = dr.build_timeline(log, frames, dr.Labels.load(ROOT), scene_meta=dict(id='x', number='', label='', field='', watch=''))
        timeline['videos'] = [dict(file='demo-01.mp4', first_tick=90, last_tick=169, caption='1')]
        facing = dd.Digest(timeline, self.repo, 'demo-x').facing()
        mine = [f for f in facing if f['actor'] == 'A']
        self.assertEqual([(f['within']['turn'], f['within']['of']) for f in mine], [(150, 'B')])
        self.assertEqual([f['turn'] for f in mine], [170])   # the far turn is reported as the widest, not as a near one
        self.assertIn('150 deg', dd.markdown(dict(self.digest, facing=facing)))

    def test_clean_actor_has_no_flags(self):
        self.assertEqual([f for f in self.digest['flags'] if f['actor'] == 'B'], [])

    def test_old_recording_is_marked_and_guesses_call_sites(self):
        old = {k: v for k, v in self.timeline.items() if k not in ('face_sources', 'performances', 'profiles')}
        old['speeches'] = [{k: v for k, v in s.items() if k != 'at'} for s in old['speeches']]
        digest = dd.Digest(old, self.repo, 'demo-x').build()
        self.assertEqual(digest['recording']['kind'], 'old')
        self.assertIn('face_source', digest['recording']['missing'])
        m = next(m for m in digest['moments'] if m['kind'] == 'face' and m['tick'] == 100 and m['actor'] == 'A')
        self.assertTrue(m['guess'])
        self.assertNotIn('from', m)
        self.assertEqual([f for f in digest['flags'] if f['rule'] == 'course-mismatch'], [])

    def test_markdown_and_window(self):
        text = dd.markdown(self.digest)
        self.assertIn('[repeat-clip] clip=droop', text)
        self.assertIn('1@01.0 A face=teary(含泪) clip=droop(垂头低落)+', text)
        self.assertIn('call=src/main/java/io/github/longshou/mcyukkuri/pet/rules/RuleReaction.java:76', text)
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / 'previews'
            demo = out / 'demo-rule_song_sneak'
            demo.mkdir(parents=True)
            (demo / 'subtitles.json').write_text(json.dumps(self.timeline, ensure_ascii=False), encoding='utf-8')
            old_out = preview.OUT
            preview.OUT = out
            try:
                buffer = io.StringIO()
                with contextlib.redirect_stdout(buffer):
                    dd.show(argparse.Namespace(demo='rule_song_sneak', at='1:06', window=1.0))
            finally:
                preview.OUT = old_out
        shown = buffer.getvalue()
        self.assertIn('window: 1@05.0..1@07.0', shown)
        self.assertIn('1@06.0 A face=teary(含泪) clip=droop(垂头低落)+', shown)
        self.assertIn('[repeat-clip]', shown)
        self.assertNotIn('1@01.0 A', shown)


class CollectionTests(unittest.TestCase):
    def test_inbox_folds_demos_into_one_collection_card(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / 'previews'
            for name, field, recorded in (('demo-a', '城镇', '2026-12-07T01:00:00+00:00'), ('demo-b', '城镇', '2026-12-07T03:00:00+00:00'),
                                          ('demo-c', '池塘', '2026-12-06T01:00:00+00:00')):
                (out / name).mkdir(parents=True)
                (out / name / 'thumb.jpg').write_bytes(b'jpg')
                digest = dict(scene=dict(field_title=field), recording=dict(recorded=recorded),
                              segments=[dict(file='demo-01.mp4'), dict(file='demo-02.mp4')], flags=[{}] * 2)
                (out / name / 'digest.json').write_text(json.dumps(digest, ensure_ascii=False), encoding='utf-8')
            (out / 'inbox').mkdir()
            items = [dict(id=n, title=f'{n} 标题', decision=f'{n} 看点', url=f'../{n}/index.html', kind='motion')
                     for n in ('demo-a', 'demo-b', 'demo-c')]
            items.append(dict(id='boundary', title='其他', decision='看', url='../boundary/index.html', kind='art'))
            (out / 'inbox/items.json').write_text(json.dumps(items, ensure_ascii=False), encoding='utf-8')
            (out / 'reports').mkdir()
            (Path(tmp) / 'reports').mkdir()
            (Path(tmp) / 'reports/verdicts.jsonl').write_text(json.dumps(dict(
                id='demo-b', verdict='fail', reasons=[], note='', ts='2026-12-07T02:00:00.000+00:00')) + '\n', encoding='utf-8')
            old_out = preview.OUT
            preview.OUT = out
            try:
                preview.refresh_inbox(out, [])
            finally:
                preview.OUT = old_out
            inbox = (out / 'inbox/index.html').read_text(encoding='utf-8')
            page = (out / 'demos/index.html').read_text(encoding='utf-8')
        self.assertEqual(inbox.count('data-collection='), 1)
        self.assertIn('动作待审合集（3 段，待审 <span class="collection-pending">3</span>）', inbox)
        self.assertIn('href="../demos/index.html"', inbox)
        self.assertNotIn('data-verdict-id="demo-', inbox)
        self.assertIn('data-verdict-id="boundary"', inbox)
        # The collection: every demo with its own verdict id and videos, newest first, grouped by field, filter and counts.
        self.assertEqual(page.count('data-verdict-id="demo-'), 3)
        self.assertLess(page.index('data-verdict-id="demo-b"'), page.index('data-verdict-id="demo-a"'))
        self.assertLess(page.index('城镇'), page.index('池塘'))
        self.assertIn('src="../demo-a/demo-02.mp4"', page)
        self.assertIn('id="only-pending"', page)
        self.assertIn('待审 <b id="pending-total">3</b> / 共 3 段', page)
        # demo-b's verdict predates its re-recorded video, so that card waits again (playtest_list.resolve_verdict).
        self.assertIn('data-card-id="demo-b"', page)
        self.assertEqual(page.count('data-verdict-lookup-id=""'), 3)
        self.assertIn('自动标记 2', page)


if __name__ == '__main__':
    unittest.main()
