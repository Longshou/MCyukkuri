"""Offline unit tests for demo_record.py: log -> subtitle timeline, segmentation, and MP4/inbox output."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import types
import unittest
from unittest import mock

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT / 'scripts') not in sys.path:
    sys.path.insert(0, str(ROOT / 'scripts'))

import demo_record as dr
import preview


UUID_SOFT = '11111111-1111-1111-1111-111111111111'
UUID_TOUGH = '22222222-2222-2222-2222-222222222222'
UUID_BOLD = '33333333-3333-3333-3333-333333333333'


def _trace(t, uid, **st):
    row = dict(v=1, run='r1', seq=t, t=t, dim='minecraft:overworld', win='pet_answers', u=uid, k='st', src='s', st=st)
    return '[0312月2026 19:00:00.000] [Server thread/INFO] [MCYukkuri/]: [trace] ' + json.dumps(row)


def _ev(cat, species, eid, uid, t, msg):
    return (f'[0312月2026 19:00:00.000] [Server thread/INFO] [MCYukkuri/]: '
            f'[{cat}] {species} #{eid} uuid={uid} t={t} dim=minecraft:overworld pos=-6, 64, 3 {msg}')


class DemoRecordTimelineTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.labels = dr.Labels.load(ROOT)

    def _sample_frames(self, start_gt=1000, first_tick=80, last_tick=260, step=2):
        return [
            dict(requested=t, tick=t, gameTime=start_gt + t, poseFrame=i, seconds=(t - first_tick) / 20.0,
                 file=f'f_{t:04d}.png', visible=False, focused=False, cameraReady=True)
            for i, t in enumerate(range(first_tick, last_tick + 1, step))
        ]

    def test_log_to_subtitle_timeline_and_dedupe(self):
        start_gt = 1000
        frames = self._sample_frames(start_gt=start_gt, first_tick=80, last_tick=260, step=2)
        logs = [
            # Out-of-window noise before scene start and hold-phase chatter ending before first captured frame must be ignored.
            _ev('speech', 'reimu', 1, UUID_SOFT, 950,
                'line event=idle line=old key=dialogue.mcyukkuri.deficient.babble until=990 voiceTier=adult shown=旧台词'),
            _ev('speech', 'reimu', 1, UUID_SOFT, 1000,
                'line event=lesson_learned line=hold_chatter key=dialogue.mcyukkuri.deficient.babble until=1060 voiceTier=adult shown=定格期台词'),
            # Initial dense trace states.
            _trace(1080, UUID_SOFT, face='neutral', animation='idle'),
            _trace(1080, UUID_TOUGH, face='neutral', animation='idle'),
            _trace(1080, UUID_BOLD, face='neutral', animation='idle'),
            # Tick 1120 (scene +120): player clicks sing on soft reimu -> refused (same-tick answered + event must dedupe).
            _ev('interaction', 'reimu', 1, UUID_SOFT, 1120,
                'interaction answered by the pet; player=00000000-0000-0000-0000-000000000001 action=sing reason=leisure'),
            _ev('interaction', 'reimu', 1, UUID_SOFT, 1120,
                'event invite_refuse reason=leisure action=sing variant=shy face=teary shown=true escalated=false player=00000000-0000-0000-0000-000000000001'),
            _ev('speech', 'reimu', 1, UUID_SOFT, 1120,
                'line event=invite_refuse line=reimu_refuse_1 key=k.refuse1 until=1170 voiceTier=adult shown=灵梦现在还不想唱啦……'),
            _trace(1120, UUID_SOFT, face='teary', animation='shy_shuffle'),
            # Tick 1124 (scene +124): rapid second click -> escalated, overlaps previous speech which gets clamped to 1124.
            _ev('interaction', 'reimu', 1, UUID_SOFT, 1124,
                'event invite_refuse reason=leisure action=sing variant=shy face=sulk shown=true escalated=true player=00000000-0000-0000-0000-000000000001'),
            _ev('speech', 'reimu', 1, UUID_SOFT, 1124,
                'line event=invite_refuse line=reimu_refuse_2 key=k.refuse2 until=1180 voiceTier=adult shown=真的唱不动了油！'),
            _trace(1124, UUID_SOFT, face='sulk'),
            # Tick 1160 (scene +160): praise on soft reimu (ack + care_result + event on same tick -> one player action).
            _ev('interaction', 'reimu', 1, UUID_SOFT, 1160,
                'ack action=praise latency=0 variant=warm face=happy shown=true escalated=false player=00000000-0000-0000-0000-000000000001'),
            _ev('interaction', 'reimu', 1, UUID_SOFT, 1160,
                'care result; actor=00000000-0000-0000-0000-000000000001 action=PRAISE success=true health=20.0/20.0 pose=NONE'),
            _ev('interaction', 'reimu', 1, UUID_SOFT, 1160,
                'event pet_praised variant=warm face=happy player=00000000-0000-0000-0000-000000000001'),
            # Tick 1180 (scene +180): tough reimu also refuses sing (different variant, confirms 2nd reimu disambiguation).
            _ev('interaction', 'reimu', 2, UUID_TOUGH, 1180,
                'event invite_refuse reason=leisure action=sing variant=proud face=smug shown=true escalated=false player=00000000-0000-0000-0000-000000000001'),
            # Tick 1200 (scene +200): stern question on bold marisa + interrogation answer at 1212.
            _ev('interaction', 'marisa', 3, UUID_BOLD, 1200,
                'ack action=question latency=0 variant=bold face=surprise shown=true escalated=false player=00000000-0000-0000-0000-000000000001'),
            _trace(1200, UUID_BOLD, face='surprise', animation='idle'),
            _ev('interrogation', 'marisa', 3, UUID_BOLD, 1212, 'answer latency=12 beat=defiant shown=true'),
            _ev('speech', 'marisa', 3, UUID_BOLD, 1212,
                'line event=question_defiant line=marisa_def_1 key=k.def1 until=1255 voiceTier=adult shown=魔理沙才没有做坏事ze！'),
            # Out-of-window noise after last frame must be ignored.
            _ev('speech', 'marisa', 3, UUID_BOLD, 1300,
                'line event=idle line=late key=k.late until=1340 voiceTier=adult shown=窗口外台词'),
        ]

        tl = dr.build_timeline(logs, frames, self.labels, scene_meta=dict(id='pet_answers'))
        self.assertEqual(tl['start_game_time'], 1000)
        self.assertEqual(tl['end_game_time'], 1260)

        # Two reimus disambiguated as ①/②, unique marisa has no suffix.
        self.assertEqual(tl['actors'][UUID_SOFT]['name'], '灵梦①')
        self.assertEqual(tl['actors'][UUID_TOUGH]['name'], '灵梦②')
        self.assertEqual(tl['actors'][UUID_BOLD]['name'], '魔理沙')

        # Exactly 5 deduplicated player actions: sing(1120), sing-escalated(1124), praise(1160), sing-tough(1180), question(1200).
        self.assertEqual([(a['tick'], a['action'], a['escalated']) for a in tl['player_actions']], [
            (1120, 'sing', False),
            (1124, 'sing', True),
            (1160, 'praise', False),
            (1180, 'sing', False),
            (1200, 'question', False),
        ])
        self.assertIn('玩家：唱油库里之歌（灵梦①）', tl['player_actions'][0]['text'])
        self.assertIn('玩家：再次点击 唱油库里之歌（灵梦①）', tl['player_actions'][1]['text'])
        self.assertIn('玩家：夸夸它（灵梦①）', tl['player_actions'][2]['text'])
        self.assertIn('玩家：唱油库里之歌（灵梦②）', tl['player_actions'][3]['text'])
        self.assertIn('玩家：严厉盘问（魔理沙）', tl['player_actions'][4]['text'])

        # 3 in-window speeches; first speech clamped to 1124 when second began.
        self.assertEqual(len(tl['speeches']), 3)
        self.assertEqual(tl['speeches'][0]['end_tick'], 1124)
        self.assertEqual(tl['speeches'][1]['shown'], '真的唱不动了油！')
        self.assertEqual(tl['speeches'][2]['shown'], '魔理沙才没有做坏事ze！')

        # Verify exact tick alignment and pure-Chinese captions (no raw face/clip/variant ids).
        sub_1120 = dr.subtitle_at(tl, 1120, self.labels)
        self.assertEqual(sub_1120['action'], '玩家：唱油库里之歌（灵梦①）')
        self.assertEqual(sub_1120['speeches'], ['灵梦①：「灵梦现在还不想唱啦……」'])
        self.assertIn('表情：含泪', sub_1120['beat'])
        self.assertIn('动作：害羞挪动', sub_1120['beat'])
        self.assertNotIn('teary', sub_1120['beat'])
        self.assertNotIn('shy_shuffle', sub_1120['beat'])

        # Trace delta carry-forward: at 1126, face changed to sulk while animation stayed shy_shuffle.
        sub_1126 = dr.subtitle_at(tl, 1126, self.labels)
        self.assertEqual(sub_1126['action'], '玩家：再次点击 唱油库里之歌（灵梦①）')
        self.assertEqual(sub_1126['speeches'], ['灵梦①：「真的唱不动了油！」'])
        self.assertIn('表情：闹别扭', sub_1126['beat'])
        self.assertIn('动作：害羞挪动', sub_1126['beat'])
        self.assertNotIn('sulk', sub_1126['beat'])
        self.assertNotIn('shy_shuffle', sub_1126['beat'])

        # Interrogation answer beat + speech at 1212.
        sub_1212 = dr.subtitle_at(tl, 1212, self.labels)
        self.assertEqual(sub_1212['speeches'], ['魔理沙：「魔理沙才没有做坏事ze！」'])
        self.assertIn('盘问回答·不服顶嘴', sub_1212['beat'])
        self.assertNotIn('defiant', sub_1212['beat'])

    def test_chinese_labels_cover_all_runtime_faces_clips_and_never_emit_raw_ids(self):
        # Puff and derived faces resolve from preview/review/app.js & face_library.json.
        self.assertEqual(self.labels.face_name('puff_open'), '睁眼噗咕')
        self.assertEqual(self.labels.face_name('squeezed_sob'), '挤眼抽泣')
        self.assertEqual(self.labels.face_name('afraid_b'), '持续害怕')
        self.assertEqual(self.labels.face_name('closed_smile'), '闭口微笑')
        self.assertEqual(self.labels.face_name('confused_small'), '困惑小嘴')
        self.assertEqual(self.labels.face_name('sad'), '难过')
        self.assertEqual(self.labels.face_name('afraid'), '害怕')
        self.assertEqual(self.labels.clip_name('idle'), '待机')
        self.assertEqual(self.labels.clip_name('waddle'), '行走')
        self.assertEqual(self.labels.clip_name('sing'), '唱歌')

        # Every runtime yukkuri face texture and YukkuriAction clip maps cleanly without underscores or raw id leak.
        yukkuri_dirs = {'reimu', 'marisa', 'alice', 'chen', 'patchouli', 'remilia', 'flandre', 'myon', 'house_reimu', 'house_marisa'}
        tex_root = ROOT / 'src/main/resources/assets/mcyukkuri/textures/entity'
        for d in tex_root.iterdir():
            if not d.is_dir() or d.name not in yukkuri_dirs:
                continue
            for png in d.glob('*.png'):
                if png.stem.startswith('remains_'):
                    continue
                label = self.labels.face_name(png.stem)
                self.assertTrue(label, f'empty label for face {png.stem}')
                self.assertNotEqual(label, png.stem, f'raw face id leaked: {png.stem}')
                self.assertNotIn('_', label, f'underscore leaked for face {png.stem}: {label}')

        # Unknown fallback never returns the raw snake_case id.
        unknown_face = self.labels.face_name('totally_novel_face')
        self.assertNotEqual(unknown_face, 'totally_novel_face')
        self.assertNotIn('_', unknown_face)
        unknown_clip = self.labels.clip_name('custom_spin_dance')
        self.assertNotEqual(unknown_clip, 'custom_spin_dance')
        self.assertNotIn('_', unknown_clip)
        self.assertEqual(self.labels.clip_name('feed_peck'), '喂食啄食')

    def test_demo_follow_schedule_tracks_acting_pets_and_skips_setup_clicks(self):
        import build_museum_full as bmf
        scenes = {s.id: s for s in bmf.museum_scenarios.S}
        hold = bmf.HOLD_TICKS
        sched = dr.demo_follow_schedule(scenes['pet_answers'], hold)
        self.assertEqual(sched, [
            (0, '@e[tag=scn_ans_soft,distance=..48,limit=1]'),
            (hold + 289, '@e[tag=scn_ans_tough,distance=..48,limit=1]'),
            (hold + 359, '@e[tag=scn_ans_soft,distance=..48,limit=1]'),
        ])  # the scene is about the two Reimu: the Marisa's interrogation never takes the camera
        _, camera = dr.demo_camera(scenes['pet_answers'], hold)
        self.assertNotIn('extra', camera)

        # Several protagonists and no scripted cuts: the first leads, the second is filmed alongside.
        _, camera = dr.demo_camera(scenes['pred_range_watch'], hold)
        self.assertEqual(camera['selector'], '@e[tag=scn_watch_prey,distance=..48,limit=1]')
        self.assertEqual(camera['extra'], '@e[tag=scn_turn_prey,distance=..48,limit=1]')
        _, camera = dr.demo_camera(scenes['cold_stiff_negative'], hold)
        self.assertEqual(camera['extra'], '@e[tag=scn_stiff_fire,distance=..48,limit=1]')
        _, camera = dr.demo_camera(scenes['rump_dance_boat'], hold)
        self.assertNotIn('extra', camera)
        self.assertEqual(camera['selector'], '@e[tag=scn_a,distance=..48,limit=1]')

        # Fallback to scn_lead when no targeted smoke commands exist.
        simple = types.SimpleNamespace(
            smoke={'ticks': 100, 'commands': [(1, 'yukkuri scenario tool_operator enter')]},
            capture={},
            body=lambda: ['summon mcyukkuri:yukkuri ~ ~ ~ {Tags:["scn_lead"]}'],
        )
        self.assertEqual(dr.demo_follow_schedule(simple, hold), [(0, '@e[tag=scn_lead,distance=..48,limit=1]')])

        # Autonomous scenes without a lead: the first summoned yukkuri, or the first pet the scene tags.
        self.assertEqual(dr.demo_follow_schedule(scenes['rain_hat_fetch'], hold),
                         [(0, '@e[tag=scn_a,distance=..48,limit=1]')])
        self.assertEqual(dr.demo_follow_schedule(scenes['shop_kin_room'], hold),
                         [(0, '@e[tag=scn_kin_bold,distance=..48,limit=1]')])

    def test_camera_actor_pins_blue_caption_and_expect_beats_scn_lead(self):
        tl = {
            'actors': {UUID_SOFT: {'name': '帕秋莉', 'species': 'patchouli'}, UUID_BOLD: {'name': '蕾米莉亚', 'species': 'remilia'}},
            'player_actions': [],
            'speeches': [dict(tick=100, end_tick=140, actor=UUID_SOFT, text='帕秋莉：「呜哇！」')],
            'beats': [],
            'trace_states': {
                UUID_SOFT: [(100, 'afraid', 'run', False)],
                UUID_BOLD: [(100, 'angry_stare', 'predator_fly', False)],
            },
        }
        # Without camera_actor, speech steals the blue caption; with camera_actor, the filmed predator keeps it.
        self.assertTrue(dr.subtitle_at(tl, 105, self.labels)['beat'].startswith('帕秋莉'))
        sub_cam = dr.subtitle_at(tl, 105, self.labels, camera_actor=UUID_BOLD)
        self.assertTrue(sub_cam['beat'].startswith('蕾米莉亚'))
        self.assertEqual(sub_cam['speeches'], ['帕秋莉：「呜哇！」'])

        # Autonomous scene with scn_lead but an explicit expect UUID prefers the expect actor over scn_lead.
        sc = types.SimpleNamespace(
            id='auto_x', smoke={'ticks': 200, 'expect': [rf'\[intent\][^\n]*uuid={UUID_BOLD}\b[^\n]* start id=set_out']},
            capture={}, body=lambda: ['summon mcyukkuri:yukkuri ~ ~ ~ {Tags:["scn_lead"]}'],
        )
        self.assertEqual(dr.demo_follow_schedule(sc, 80), [(0, UUID_BOLD)])
        # Shot sheet reports tripod mode targeting the stage actor.
        _, cam = dr.demo_camera(sc, 80, stage_plan={
            'scene': 'auto_x', 'question': 'ok?', 'stages': [{
                'title': 'S1', 'who': {'name': '蕾米', 'uuid': UUID_BOLD, 'counterpart': {'name': '帕秋莉', 'uuid': UUID_SOFT}},
                'cause': 'c', 'act': 'a', 'end': 'e', 'what': 'w', 'must_see': ['脸'], 'camera_side': 'front',
                'from_tick': 80, 'to_tick': 180,
            }],
        })
        self.assertEqual(cam['mode'], 'tripod')
        self.assertEqual(cam['selector'], UUID_BOLD)
        self.assertEqual(cam['source'], 'shot_sheet')
        self.assertEqual(dr.camera_actor_at(cam, 120, tl), UUID_BOLD)

    def test_expedition_cuts_keep_the_captain_and_recovery_in_view(self):
        import build_museum_full as bmf
        scenes = {s.id: s for s in bmf.museum_scenarios.S}
        hold = bmf.HOLD_TICKS
        for name, cutaway in [('marisa_explore', 'baby'), ('marisa_explore_danger', 'hunter')]:
            scene = scenes[name]
            schedule, camera = dr.demo_camera(scene, hold)
            self.assertEqual(camera['extra'], dr.follow_selector('captain'))
            self.assertEqual(schedule[0], (0, dr.follow_selector('scout')))
            self.assertEqual(schedule[1], (hold + scene.demo_track[0][0], dr.follow_selector(cutaway)))
        danger = scenes['marisa_explore_danger']
        frames = [dict(tick=t, gameTime=1000 + t) for t in range(hold, hold + danger.demo_ticks + 1)]
        hunt = ['[predator] remilia #2 uuid=f t=1150 dim=minecraft:overworld pos=1, 2, 3 hunting']
        kept = dr.trim_to_story(frames, hunt, dr.story_seconds(danger, 40.0))
        self.assertEqual(kept[-1], frames[-1])
        watcher = dr.StoryStopWatcher(danger, hold, frames[-1]['tick'])
        self.assertEqual(watcher.max_seconds * 20, danger.demo_ticks)

    def test_predator_demo_stops_after_first_kill_and_first_segment(self):
        frames = [dict(tick=t, gameTime=1000 + t, requested=t) for t in range(0, 2000, 4)]
        quiet = ['[meal] reimu #1 uuid=a t=1100 dim=minecraft:overworld pos=1, 2, 3 swallowed apple']
        self.assertEqual(dr.trim_to_story(frames, quiet, 40.0), frames)
        hunt = ['[predator] flandre #2 uuid=f t=1010 dim=minecraft:overworld pos=1, 2, 3 prey bite target=#1',
                '[body] reimu #1 uuid=a t=1300 dim=minecraft:overworld pos=1, 2, 3 death settled into remains; cause=mob']
        kept = dr.trim_to_story(frames, hunt, 40.0)
        self.assertEqual(kept[-1]['gameTime'], 1300 + dr.STORY_TAIL_TICKS)
        self.assertEqual(kept[0], frames[0])
        # No kill: still only the first video segment.
        kept = dr.trim_to_story(frames, hunt[:1], 40.0)
        self.assertEqual(kept[-1]['tick'], 800)
        # First-attack scene stop trims cleanly a few seconds after the first contact, before any kill/corpse.
        swat_stop = (r'\[predator\] \S+ #\d+ uuid=\S+ t=(\d+) [^\n]* swat impact ', 80)
        swat_log = [
            '[predator] flandre #2 uuid=f t=1120 dim=minecraft:overworld pos=1, 2, 3 swat impact prey=#1 uuid=a accepted=true',
            '[body] reimu #1 uuid=a t=1500 dim=minecraft:overworld pos=1, 2, 3 death settled into remains; cause=mob',
        ]
        kept = dr.trim_to_story(frames, swat_log, 40.0, stop=swat_stop)
        self.assertEqual(kept[-1]['gameTime'], 1120 + 80)

    def test_second_view_pairs_frames_by_requested_tick(self):
        with tempfile.TemporaryDirectory() as tmp:
            view = Path(tmp)
            (view / 'b').mkdir()
            frames = [dict(tick=t, gameTime=t, requested=t) for t in range(4)]
            for t in range(4):
                Image.new('RGB', (8, 6), (t, 0, 0)).save(view / 'b' / f'f{t}.png')
            (view / 'b' / 'frames.json').write_text(json.dumps(
                [dict(requested=t, file=f'f{t}.png') for t in range(4)]), encoding='utf-8')
            second = dr.load_second_view(view, frames)
            self.assertEqual(sorted(second), [0, 1, 2, 3])
            with Image.new('RGB', (8, 6)) as left:
                joined = dr.side_by_side(left, second[2])
            self.assertEqual(joined.size, (16, 6))
            self.assertEqual(joined.getpixel((12, 3)), (2, 0, 0))
            # Fewer than half the frames paired: the demo plays with one camera.
            (view / 'b' / 'frames.json').write_text(json.dumps([dict(requested=0, file='f0.png')]), encoding='utf-8')
            self.assertEqual(dr.load_second_view(view, frames), {})

    def test_split_segments_respects_max_seconds_and_prefers_action_boundary(self):
        # 1200 ticks = 60 seconds -> must split into <= 40s segments, cutting right at action at scene_tick=600.
        frames = [dict(tick=t, gameTime=2000 + t) for t in range(0, 1201, 4)]
        actions = [dict(scene_tick=100), dict(scene_tick=600), dict(scene_tick=950)]
        segs = dr.split_segments(frames, actions, max_seconds=40.0)
        self.assertEqual(len(segs), 2)
        self.assertEqual(segs[0][0]['tick'], 0)
        self.assertEqual(segs[1][0]['tick'], 600)
        for seg in segs:
            self.assertLessEqual(seg[-1]['tick'] - seg[0]['tick'], 800)

        # Short run stays single segment.
        short = [dict(tick=t, gameTime=2000 + t) for t in range(80, 461, 2)]
        self.assertEqual(len(dr.split_segments(short, [dict(scene_tick=120)], max_seconds=40.0)), 1)

    def test_render_demo_page_produces_video_subtitles_and_motion_inbox(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            view_dir = base / 'capture/pet_answers'
            view_dir.mkdir(parents=True)
            log_file = base / 'capture/instance/logs/latest.log'
            log_file.parent.mkdir(parents=True)

            frames = []
            for i, t in enumerate(range(80, 100, 2)):
                fname = f'frame_{i:03d}.png'
                Image.new('RGB', (640, 360), (40 + i * 8, 70, 95)).save(view_dir / fname)
                frames.append(dict(requested=t, tick=t, gameTime=5000 + t, poseFrame=i,
                                   seconds=(t - 80) / 20.0, file=fname, visible=False, focused=False,
                                   cameraReady=True, cam=[0.0, 65.0, 2.2, 180.0, 14.0], tripodStage=0))
            (view_dir / 'frames.json').write_text(json.dumps(frames), encoding='utf-8')
            log_file.write_text('\n'.join([
                _trace(5080, UUID_SOFT, face='neutral', animation='idle'),
                '[0312月2026 19:00:00.000] [Server thread/INFO] [MCYukkuri/]: [trace] ' + json.dumps(
                    dict(v=1, run='r1', seq=1, t=5080, dim='minecraft:overworld', win='pet_answers', u=UUID_SOFT, k='pr',
                         species='reimu', form='reimu', stage='adult', traits={})),
                '[0312月2026 19:00:00.000] [Server thread/INFO] [MCYukkuri/]: [trace] ' + json.dumps(
                    dict(v=1, run='r1', seq=2, t=5080, dim='minecraft:overworld', win='pet_answers', u=UUID_SOFT, k='st',
                         st=dict(p=[0.0, 64.0, 0.0], by=0.0))),
                '[0312月2026 19:00:00.000] [Server thread/INFO] [MCYukkuri/]: [capture] tripod scene=pet_answers stage=0 tick=80 chosen=0 rank=200000 solid=0 foliage=0 body=0 pos=(0.00,65.00,2.20) aim=(0.00,64.45,0.00) yaw=180.0 pitch=14.0',
                _ev('interaction', 'reimu', 1, UUID_SOFT, 5084,
                    'ack action=ask latency=0 variant=warm face=open_smile shown=true escalated=false player=00000000-0000-0000-0000-000000000001'),
                _ev('speech', 'reimu', 1, UUID_SOFT, 5084,
                    'line event=ask_ok line=reimu_ok_1 key=k.ok until=5110 voiceTier=adult shown=灵梦今天很油库里哦！'),
                _trace(5084, UUID_SOFT, face='open_smile', animation='greet'),
            ]) + '\n', encoding='utf-8')

            scene = types.SimpleNamespace(
                id='pet_answers', number='HS-99', title='点轮盘测试',
                label='HS-99 点轮盘测试', field='house', watch='测试自动录像与字幕烧录。',
            )
            shot_sheet = {
                'scene': 'pet_answers',
                'title': '点轮盘测试',
                'question': '表情和回应清楚吗？',
                'stages': [{
                    'title': '回应问话',
                    'who': {'name': '灵梦', 'uuid': UUID_SOFT},
                    'cause': r'ack action=ask',
                    'act': r'line event=ask_ok',
                    'end': r'line event=ask_ok',
                    'what': '灵梦微笑回应玩家',
                    'must_see': ['灵梦的脸'],
                    'camera_side': 'front',
                    'from_tick': 80,
                    'to_tick': 98,
                }],
            }
            old_out = preview.OUT
            preview.OUT = base / 'previews'
            try:
                with self.assertRaisesRegex(ValueError, 'shot sheet'):
                    dr.render_demo_page(scene, view_dir, log_file, 'demo-pet_answers', self.labels,
                                        max_seconds=40.0, fps=20, add_inbox=True)
                result = dr.render_demo_page(scene, view_dir, log_file, 'demo-pet_answers', self.labels,
                                             max_seconds=40.0, fps=20, add_inbox=True,
                                             stage_plan=shot_sheet, camera={'mode': 'tripod'})
            finally:
                preview.OUT = old_out
            self.assertTrue(result['shot_check']['ok'], result['shot_check'])

            out_dir = Path(result['preview_dir'])
            self.assertTrue((out_dir / 'demo.mp4').is_file())
            self.assertGreater((out_dir / 'demo.mp4').stat().st_size, 1000)
            self.assertTrue((out_dir / 'thumb.jpg').is_file())
            subs = json.loads((out_dir / 'subtitles.json').read_text(encoding='utf-8'))
            self.assertEqual(subs['speeches'][0]['shown'], '灵梦今天很油库里哦！')
            self.assertEqual(subs['player_actions'][0]['tick'], 5084)
            self.assertTrue(any(f['tick'] == 84 and '玩家：问问它' in f['action'] for f in subs['frame_subtitles']))
            for row in subs['frame_subtitles']:
                self.assertNotIn('_', row['beat'], f'raw id leaked in frame subtitle: {row["beat"]}')
                self.assertNotIn('open_smile', row['beat'])
                self.assertNotIn('greet', row['beat'])

            inbox_items = json.loads((base / 'previews/inbox/items.json').read_text(encoding='utf-8'))
            self.assertEqual(len(inbox_items), 1)
            self.assertEqual(inbox_items[0]['id'], 'demo-pet_answers')
            self.assertEqual(inbox_items[0]['kind'], 'motion')
            self.assertTrue((out_dir / 'shot_check.json').is_file())
            # A shot sheet whose act never occurred refuses inbox registration without raising.
            bad_sheet = json.loads(json.dumps(shot_sheet))
            bad_sheet['stages'][0]['act'] = r'never_happened_event'
            old_out = preview.OUT
            preview.OUT = base / 'previews-bad'
            try:
                bad_res = dr.render_demo_page(scene, view_dir, log_file, 'demo-pet_answers', self.labels,
                                              max_seconds=40.0, fps=20, add_inbox=True,
                                              stage_plan=bad_sheet, camera={'mode': 'tripod'})
            finally:
                preview.OUT = old_out
            self.assertFalse(bad_res['shot_check']['ok'])
            self.assertIsNone(bad_res['inbox_id'])
            self.assertFalse((base / 'previews-bad/inbox/items.json').exists())
            inbox_html = (base / 'previews/inbox/index.html').read_text(encoding='utf-8')
            self.assertIn('data-kind="motion"', inbox_html)
            self.assertIn('../demo-pet_answers/thumb.jpg', inbox_html)
            # The demo rides in the collection, not as a card of its own; its page links the AI digest written beside the videos.
            self.assertIn('data-collection="demo-pet_answers"', inbox_html)
            self.assertNotIn('data-verdict-id="demo-pet_answers"', inbox_html)
            collection = (base / 'previews/demos/index.html').read_text(encoding='utf-8')
            self.assertIn('data-verdict-id="demo-pet_answers"', collection)
            self.assertIn('src="../demo-pet_answers/demo.mp4"', collection)
            digest = json.loads((out_dir / 'digest.json').read_text(encoding='utf-8'))
            self.assertEqual(digest['segments'][0]['file'], 'demo.mp4')
            self.assertTrue(any(m['kind'] == 'say' and m['pos'] == '1@00.2' for m in digest['moments']))
            self.assertIn('1@00.2 A say ask_ok', (out_dir / 'digest.md').read_text(encoding='utf-8'))
            self.assertIn('href="digest.md"', (out_dir / 'index.html').read_text(encoding='utf-8'))

            # A checkout without the presentation library (the Colab job tree) still publishes the recording, without a digest.
            for name in ('digest.json', 'digest.md'):
                (out_dir / name).unlink()
            old_out, old_available = preview.OUT, dr.demo_digest.available
            preview.OUT, dr.demo_digest.available = base / 'previews', lambda root=None: False
            try:
                dr.render_demo_page(scene, view_dir, log_file, 'demo-pet_answers', self.labels, max_seconds=40.0, fps=20,
                                    add_inbox=False)
            finally:
                preview.OUT, dr.demo_digest.available = old_out, old_available
            self.assertTrue((out_dir / 'subtitles.json').is_file())
            self.assertFalse((out_dir / 'digest.json').exists())


class DemoSourceWorktreeTests(unittest.TestCase):
    """Detached worktree selection when checkout HEAD differs from the installed runtime commit."""

    def _make_repo(self, base):
        repo = base / 'repo'
        repo.mkdir()
        git = lambda *a: subprocess.check_output(['git', '-C', str(repo), *a], text=True, encoding='utf-8').strip()
        git('init', '-q')
        git('config', 'user.email', 'test@example.com')
        git('config', 'user.name', 'Test')
        (repo / 'note.txt').write_text('v1\n', encoding='utf-8')
        git('add', 'note.txt')
        git('commit', '-q', '-m', 'c1')
        c1 = git('rev-parse', 'HEAD')
        (repo / 'note.txt').write_text('v2\n', encoding='utf-8')
        git('add', 'note.txt')
        git('commit', '-q', '-m', 'c2')
        c2 = git('rev-parse', 'HEAD')
        return repo, c1, c2

    def _write_runtime(self, repo, commit):
        cfg = repo / '.local/experimental-map/museum-runtime.json'
        cfg.parent.mkdir(parents=True, exist_ok=True)
        cfg.write_text(json.dumps({'commit': commit}), encoding='utf-8')

    def _args(self, **kw):
        defaults = dict(worktree=None, reuse=None, list_cameras=False)
        defaults.update(kw)
        return types.SimpleNamespace(**defaults)

    def test_head_matches_runtime_uses_checkout_without_worktree(self):
        with tempfile.TemporaryDirectory() as td:
            repo, _c1, c2 = self._make_repo(Path(td))
            self._write_runtime(repo, c2)
            source, note = dr.resolve_demo_source(self._args(), root=repo, common=repo)
            self.assertEqual(source, repo.resolve())
            self.assertIn('HEAD matches runtime', note)
            self.assertFalse((repo / '.worktrees').exists())

    def test_head_differs_creates_and_reuses_detached_worktree_at_runtime_commit(self):
        import smoke_museum as smoke
        with tempfile.TemporaryDirectory() as td:
            base = Path(td)
            repo, c1, c2 = self._make_repo(base)
            self._write_runtime(repo, c1)

            # First call creates detached worktree .worktrees/demo-<sha9> at c1.
            source1, note1 = dr.resolve_demo_source(self._args(), root=repo, common=repo)
            expected = (repo / '.worktrees' / f'demo-{c1[:9]}').resolve()
            self.assertEqual(source1.resolve(), expected)
            self.assertIn('created detached worktree', note1)
            self.assertIn('leave cleanup to lead', note1)
            self.assertEqual((source1 / 'note.txt').read_text(encoding='utf-8'), 'v1\n')
            head1 = subprocess.check_output(['git', '-C', str(source1), 'rev-parse', 'HEAD'], text=True).strip()
            self.assertEqual(head1, c1)
            # Detached HEAD has no branch name.
            branch = subprocess.check_output(['git', '-C', str(source1), 'branch', '--show-current'], text=True).strip()
            self.assertEqual(branch, '')

            # Smoke's runtime commit guard now passes against the selected tree.
            rt_dir = base / 'runtime'
            rt_dir.mkdir()
            (rt_dir / 'mcyukkuri-runtime.json').write_text(json.dumps({'commit': c1}), encoding='utf-8')
            with mock.patch.object(smoke.server, 'ROOT', source1):
                smoke.require_runtime_commit(rt_dir)

            # Second call reuses the existing worktree (preserves marker file, no recreate).
            marker = source1 / '.reuse-marker'
            marker.write_text('keep', encoding='utf-8')
            source2, note2 = dr.resolve_demo_source(self._args(), root=repo, common=repo)
            self.assertEqual(source2.resolve(), expected)
            self.assertIn('reused detached worktree', note2)
            self.assertTrue(marker.is_file())

            # Corrupt/wrong-commit existing worktree refuses loudly instead of recording the wrong commit.
            subprocess.run(['git', '-C', str(source2), 'checkout', '-q', '--detach', c2], check=True)
            with self.assertRaises(RuntimeError) as caught:
                dr.resolve_demo_source(self._args(), root=repo, common=repo)
            self.assertIn(c1[:9], str(caught.exception))
            self.assertIn(c2[:9], str(caught.exception))

            # Clean up worktree before TemporaryDirectory removes repo.
            subprocess.run(['git', '-C', str(repo), 'worktree', 'remove', '--force', str(expected)], check=True)

    def test_explicit_worktree_and_missing_runtime_manifest(self):
        with tempfile.TemporaryDirectory() as td:
            repo, _c1, _c2 = self._make_repo(Path(td))
            explicit, note = dr.resolve_demo_source(self._args(worktree=repo), root=repo, common=repo)
            self.assertEqual(explicit, repo.resolve())
            self.assertEqual(note, 'explicit --worktree')
            with self.assertRaises(FileNotFoundError):
                dr.resolve_demo_source(self._args(), root=repo, common=repo)


class EarlyStopAndBatchTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.labels = dr.Labels.load(ROOT)

    def _scene(self, sid='demo_test', *, ticks=2400, expect=(), milestones=(), commands=(), demo_stop=None):
        smoke = {'ticks': ticks}
        if expect:
            smoke['expect'] = list(expect)
        if milestones:
            smoke['milestones'] = list(milestones)
        if commands:
            smoke['commands'] = list(commands)
        return types.SimpleNamespace(
            id=sid, number='T-01', title='测试', label='T-01 测试', field='house',
            watch='测试录像控制', smoke=smoke, capture={}, demo_ticks=None, demo_stop=demo_stop,
            body=lambda: ['summon mcyukkuri:yukkuri ~ ~ ~ {Tags:["scn_a"]}'],
        )

    def _run_watcher_chunkings(self, scene, first, last, start_gt, lines, max_seconds=40.0):
        # 1. Single chunk (all lines at once).
        w_one = dr.StoryStopWatcher(scene, first, last, max_seconds=max_seconds)
        w_one.set_start_gt(start_gt)
        w_one.feed_lines(lines)
        res_one = w_one.target_stop_tick()

        # 2. One line per poll, stopping at the first trigger (live poll simulation).
        w_line = dr.StoryStopWatcher(scene, first, last, max_seconds=max_seconds)
        w_line.set_start_gt(start_gt)
        res_line = (None, None)
        for ln in lines:
            w_line.feed_lines([ln])
            cand = w_line.target_stop_tick()
            if cand != (None, None):
                res_line = cand
                break

        # 3. Late start_gt resolution (lines arrive before first PNGs resolve start_gt).
        w_late = dr.StoryStopWatcher(scene, first, last, max_seconds=max_seconds)
        for i in range(0, len(lines), 2):
            w_late.feed_lines(lines[i:i + 2])
            if i == 2:
                w_late.set_start_gt(start_gt)
        w_late.set_start_gt(start_gt)
        res_late = w_late.target_stop_tick()
        return res_one, res_line, res_late

    def test_scenes_without_demo_stop_never_cut_early_even_when_smoke_criteria_match(self):
        # Trace the four real scenes from rv-wp-demo-throughput (hat_ferry, den_raid, bed_contest_even, toy_contest):
        # even when every smoke expect and milestone matches early, StoryStopWatcher must return (None, None).
        import build_museum_full as bmf
        scenes = {s.id: s for s in bmf.museum_scenarios.S}
        start_gt = 1000
        traces = {
            'hat_ferry': [
                '[aquatic] marisa #1 uuid=fca0665d-c4c3-d6da-c31b-58dc5e473248 t=1200 set_out left_ashore={kid2=hull_full}',
                '[intent] marisa #1 uuid=fca0665d-c4c3-d6da-c31b-58dc5e473248 t=1500 start id=come_ashore land_food=true',
                '[intent] marisa #1 uuid=fca0665d-c4c3-d6da-c31b-58dc5e473248 t=1700 end id=come_ashore result=DONE',
                '[aquatic] marisa #1 uuid=fca0665d-c4c3-d6da-c31b-58dc5e473248 t=1900 set_out left_ashore={kid1=ferry_stay}',
                '[family] marisa #1 uuid=fca0665d-c4c3-d6da-c31b-58dc5e473248 t=2400 headcount settled how=reunited',
                _trace(2500, UUID_SOFT, face='happy'),
                _trace(16000, UUID_SOFT, face='happy'),
            ],
            'den_raid': [
                '[settlement] reimu #1 uuid=123eb92d-3d05-9e55-652e-d5a3c83ce67c t=1400 den raid approach den=1',
                '[settlement] reimu #1 uuid=123eb92d-3d05-9e55-652e-d5a3c83ce67c t=1627 den raid bite den=1',
                _trace(1800, UUID_SOFT, face='happy'),
                _trace(3400, UUID_SOFT, face='neutral'),
            ],
            'bed_contest_even': [
                '[bed] reimu #1 uuid=577a13b6-7577-7752-9a9d-af4c3315497f t=1200 approaching unclaimed bed',
                '[bed] reimu #2 uuid=11111111-1111-1111-1111-111111111111 t=1340 approaching unclaimed bed',
                _trace(1500, UUID_SOFT, face='angry'),
                _trace(3000, UUID_SOFT, face='happy'),
            ],
            'toy_contest': [
                '[facility] reimu #1 uuid=8fbcb9bb-01fd-b107-ea28-b1d947bfd824 t=1250 facility session started',
                '[facility] reimu #2 uuid=22222222-2222-2222-2222-222222222222 t=1460 facility session started',
                _trace(1600, UUID_SOFT, face='happy'),
                _trace(3400, UUID_SOFT, face='neutral'),
            ],
        }
        for sid, lines in traces.items():
            sc = scenes[sid]
            first, last = dr.scene_capture_window(sc, bmf.HOLD_TICKS)
            self.assertIsNone(getattr(sc, 'demo_stop', None), sid)
            res_one, res_line, res_late = self._run_watcher_chunkings(sc, first, last, start_gt, lines)
            self.assertEqual(res_one, (None, None), sid)
            self.assertEqual(res_line, (None, None), sid)
            self.assertEqual(res_late, (None, None), sid)
            # trim_to_story also preserves every frame of the full window.
            frames = [dict(tick=t, gameTime=start_gt + t, requested=t) for t in range(first, last + 1, 20)]
            self.assertEqual(dr.trim_to_story(frames, lines, 40.0, stop=getattr(sc, 'demo_stop', None)), frames, sid)

    def test_demo_stop_trims_as_on_main_and_is_chunk_invariant(self):
        import build_museum_full as bmf
        scenes = {s.id: s for s in bmf.museum_scenarios.S}
        sc = scenes['pred_hunt_kill']
        first, last = dr.scene_capture_window(sc, bmf.HOLD_TICKS)
        start_gt = 1000
        lines = [
            _trace(1080, UUID_SOFT, face='neutral'),
            '[predator] flandre #2 uuid=f t=1220 dim=minecraft:overworld pos=1, 2, 3 prey bite target=#1',
            _trace(1240, UUID_SOFT, face='afraid'),
            '[predator] flandre #2 uuid=f t=1270 dim=minecraft:overworld pos=1, 2, 3 prey bite target=#1',
            _trace(1360, UUID_SOFT, face='dead'),
        ]
        res_one, res_line, res_late = self._run_watcher_chunkings(sc, first, last, start_gt, lines)
        expected_tick = 220 + sc.demo_stop[1]  # 256
        self.assertEqual(res_one, (expected_tick, 'demo_stop'))
        self.assertEqual(res_line, res_one)
        self.assertEqual(res_late, res_one)

        frames = [dict(tick=t, gameTime=start_gt + t, requested=t) for t in range(first, last + 1)]
        trimmed = dr.trim_to_story(frames, lines, 40.0, stop=sc.demo_stop)
        self.assertEqual(trimmed[-1]['tick'], expected_tick)

    def test_predator_kill_and_cap_match_main_and_are_chunk_invariant(self):
        sc = self._scene(ticks=2400)
        start_gt = 1000
        kill_lines = [
            _trace(1080, UUID_SOFT, face='neutral'),
            '[predator] flandre #2 uuid=f t=1090 dim=minecraft:overworld pos=1, 2, 3 prey bite target=#1',
            '[body] reimu #1 uuid=a t=1300 dim=minecraft:overworld pos=1, 2, 3 death settled into remains; cause=mob',
            _trace(1450, UUID_SOFT, face='dead'),
        ]
        res_one, res_line, res_late = self._run_watcher_chunkings(sc, 80, 2480, start_gt, kill_lines)
        self.assertEqual(res_one, (300 + dr.STORY_TAIL_TICKS, 'predator_kill'))
        self.assertEqual(res_line, res_one)
        self.assertEqual(res_late, res_one)
        frames = [dict(tick=t, gameTime=start_gt + t, requested=t) for t in range(80, 2481, 4)]
        self.assertEqual(dr.trim_to_story(frames, kill_lines, 40.0)[-1]['tick'], res_one[0])

        # Without a kill before max_seconds (40s = 800t after first=80 -> tick 880), caps reproducibly at 880.
        cap_lines = [
            _trace(1080, UUID_SOFT, face='neutral'),
            '[predator] flandre #2 uuid=f t=1090 dim=minecraft:overworld pos=1, 2, 3 prey bite target=#1',
            _trace(1500, UUID_SOFT, face='afraid'),
            _trace(1880, UUID_SOFT, face='afraid'),
            '[body] reimu #1 uuid=a t=2000 dim=minecraft:overworld pos=1, 2, 3 death settled into remains; cause=mob',
        ]
        c_one, c_line, c_late = self._run_watcher_chunkings(sc, 80, 2480, start_gt, cap_lines)
        self.assertEqual(c_one, (880, 'predator_cap'))
        self.assertEqual(c_line, c_one)
        self.assertEqual(c_late, c_one)
        self.assertEqual(dr.trim_to_story(frames, cap_lines, 40.0)[-1]['tick'], 880)

    def test_trim_to_story_isolates_multi_scene_logs(self):
        frames = [dict(tick=t, gameTime=2000 + t, requested=t) for t in range(0, 1200, 4)]
        # Earlier scene (t=500..700) had a predator kill; current scene (t=2000..3200) is peaceful.
        logs = [
            '[predator] flandre #2 uuid=f t=510 dim=minecraft:overworld pos=1, 2, 3 prey bite target=#1',
            '[body] reimu #1 uuid=a t=600 dim=minecraft:overworld pos=1, 2, 3 death settled into remains; cause=mob',
            '[meal] reimu #3 uuid=c t=2200 dim=minecraft:overworld pos=1, 2, 3 swallowed apple',
        ]
        self.assertEqual(dr.trim_to_story(frames, logs, 40.0), frames)

    def test_synthesize_frames_json_leaves_visibility_unverified_and_drops_corrupt_tail(self):
        with tempfile.TemporaryDirectory() as tmp:
            view = Path(tmp) / 'scene_a'
            (view / 'b').mkdir(parents=True)
            start_gt = 4000
            pose_lines = []
            for idx, tick in enumerate((80, 81, 82, 83, 84)):
                fname = f'tick-{tick:06d}-at-{tick:06d}-frame-{idx:06d}.png'
                Image.new('RGB', (16, 12), (idx * 20, 40, 80)).save(view / fname)
                Image.new('RGB', (16, 12), (80, 40, idx * 20)).save(view / 'b' / fname)
                pose_lines.append(json.dumps({'k': 'pose', 'f': idx, 't': start_gt + tick}))
            # Truncated trailing PNG written while client was terminated.
            (view / 'tick-000085-at-000085-frame-000005.png').write_bytes(b'\x89PNG\r\n\x1a\ncorrupt')
            (view / 'pose.jsonl').write_text('\n'.join(pose_lines) + '\n', encoding='utf-8')

            frames = dr.synthesize_frames_json(view, max_tick=85)
            self.assertEqual([f['tick'] for f in frames], [80, 81, 82, 83, 84])
            self.assertEqual(frames[0]['gameTime'], 4080)
            # S1: never fabricate visible=False/focused=False on synthesized early-stop frames.
            self.assertTrue(all(f['visible'] is None and f['focused'] is None for f in frames))
            self.assertTrue((view / 'frames.json').is_file())
            b_frames = json.loads((view / 'b/frames.json').read_text(encoding='utf-8'))
            self.assertEqual([f['tick'] for f in b_frames], [80, 81, 82, 83, 84])
            self.assertTrue(all(f['visible'] is None and f['focused'] is None for f in b_frames))

    def test_pack_demo_batches_shares_client_and_places_demo_stop_at_tail(self):
        sc_plain = self._scene('plain')
        sc_stop = self._scene('stop', demo_stop=(r't=(\d+)', 40))
        mk = lambda sid, last, scene=sc_plain, dual=False: dict(
            sid=sid, scene=scene, first=80, last=last,
            follow_extra=('@e[tag=b]' if dual else None), allow_early_stop=True,
        )
        # Non-demo_stop medium scenes share a client up to BATCH_MAX_COST; short demo_stop attaches at tail and closes
        # the batch; giant runs solo.
        batches = dr.group_client_batches([
            mk('m1', 2080), mk('m2', 1880), mk('stop1', 480, scene=sc_stop),
            mk('m3', 1880), mk('giant', 16080),
        ])
        self.assertEqual([[s['sid'] for s in b] for b in batches], [
            ['m1', 'm2', 'stop1'],
            ['m3'],
            ['giant'],
        ])
        # A second demo_stop does not share a batch with the first; a long demo_stop after a heavy prefix splits.
        split_batches = dr.group_client_batches([
            mk('m1', 2080), mk('long_stop', 1680, scene=sc_stop), mk('stop2', 480, scene=sc_stop),
        ])
        self.assertEqual([[s['sid'] for s in b] for b in split_batches], [['m1'], ['long_stop'], ['stop2']])

    def test_record_client_batch_harvest_error_is_per_scene_not_fatal(self):
        # S3: a visible window or broken harvest on scene 2 must not abort scene 1 or raise out of record_client_batch.
        import capture_museum as cap
        import smoke_museum as smoke
        import smoke_slots as slots

        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            sc1 = self._scene('good_scene', ticks=200)
            sc2 = self._scene('visible_scene', ticks=200)
            spec1 = dict(sid='good_scene', scene=sc1, view_id='good_scene', view_settings={}, first=80, last=280,
                         step=1, schedule=[], camera={'mode': 'vantage'}, follow_extra=None, offset=(0, 0, 0),
                         allow_early_stop=False)
            spec2 = dict(sid='visible_scene', scene=sc2, view_id='visible_scene', view_settings={}, first=80, last=280,
                         step=1, schedule=[], camera={'mode': 'vantage'}, follow_extra=None, offset=(0, 0, 0),
                         allow_early_stop=False)
            args = types.SimpleNamespace(
                no_capture_lock=True, slots=None, no_wait=True, worktree=ROOT, camera='vantage',
                follow_offset=None, size=[640, 360], max_seconds=40.0,
            )

            def fake_prepare(builder, output, entries, **kw):
                inst = output / 'instance'
                (inst / 'logs').mkdir(parents=True)
                (inst / 'crash-reports').mkdir(parents=True)
                (inst / 'logs/latest.log').write_text('log\n', encoding='utf-8')
                return inst, []

            class FakeProc:
                returncode = 0
                pid = 99999

                def __init__(self, output):
                    # Write good frames.json for scene 1 and visible=True frames.json for scene 2 before exiting.
                    for sid, vis in (('good_scene', False), ('visible_scene', True)):
                        vd = output / sid
                        vd.mkdir(parents=True, exist_ok=True)
                        (vd / 'frames.json').write_text(json.dumps([
                            dict(requested=80, tick=80, gameTime=1080, poseFrame=0, seconds=0.0,
                                 file='f0.png', visible=vis, focused=False, cameraReady=True),
                        ]), encoding='utf-8')
                    (output / 'complete.json').write_text('{}', encoding='utf-8')

                def poll(self):
                    return 0

            ready_sids = []
            with mock.patch.object(slots, 'slot', lambda *a, **k: dr.nullcontext()), \
                    mock.patch.object(dr.server, 'installed_runtime', lambda: (base, base / 'java')), \
                    mock.patch.object(smoke, 'assemble_mod', lambda *a, **k: base / 'mod'), \
                    mock.patch.object(cap, 'prepare_capture_run', fake_prepare), \
                    mock.patch.object(cap, 'client_command', lambda *a, **k: ['echo']), \
                    mock.patch.object(dr.subprocess, 'Popen', lambda cmd, cwd, **kw: FakeProc(Path(cwd).parent)):
                _, errs, _ = dr.record_client_batch(
                    ROOT, None, [spec1, spec2], args, capture_root=base / 'caps',
                    on_scene_ready=lambda spec, vd, lp: ready_sids.append(spec['sid']),
                )
            self.assertEqual(ready_sids, ['good_scene'])
            self.assertIn('visible_scene', errs)
            self.assertIn('visible or focused', errs['visible_scene'])

    def test_burn_subtitles_cache_matches_uncached(self):
        fonts = (preview.font(14), preview.font(18), preview.font(20), preview.font(15))
        base = Image.new('RGB', (640, 360), (45, 85, 110))
        sub1 = dict(action='玩家：摸摸头（灵梦）', speeches=['灵梦：「好油库里哦！」'], beat='灵梦：表情：微笑｜动作：待机')
        sub2 = dict(action='', speeches=['魔理沙：「太好了ze！」'], beat='魔理沙：表情：开心｜动作：跳跃')
        cache = {}
        for header, sub in (('00:01.0 (t=100)', sub1), ('00:01.1 (t=102)', sub1), ('00:05.0 (t=180)', sub2)):
            uncached = dr.burn_subtitles(base, header, sub, fonts)
            cached = dr.burn_subtitles(base, header, sub, fonts, _cache=cache)
            self.assertEqual(cached.tobytes(), uncached.tobytes())

    def test_main_retries_failed_scene_once_and_reports_by_name(self):
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            complete_dir = base / 'complete'
            sc_flaky = self._scene('flaky_one', ticks=400)
            sc_bad = self._scene('bad_one', ticks=400)
            fake_builder = types.SimpleNamespace(
                HOLD_TICKS=80,
                museum_scenarios=types.SimpleNamespace(S=[sc_flaky, sc_bad]),
            )
            attempts = {'flaky_one': 0, 'bad_one': 0}

            def fake_record(source, builder, batch_specs, args, capture_root=None, on_scene_ready=None):
                out_dir = base / f'cap-{sum(attempts.values())}'
                out_dir.mkdir(parents=True, exist_ok=True)
                errs = {}
                for spec in batch_specs:
                    sid = spec['sid']
                    attempts[sid] += 1
                    if sid == 'flaky_one' and attempts[sid] == 2:
                        vd = out_dir / sid
                        vd.mkdir()
                        lp = out_dir / f'{sid}.scene.log'
                        lp.write_text('', encoding='utf-8')
                        if on_scene_ready:
                            on_scene_ready(spec, vd, lp)
                    else:
                        errs[sid] = f'crash-{attempts[sid]}'
                return out_dir, errs, {'pack_s': 0.1, 'compile_s': 0.1, 'client_s': 0.5}

            def fake_render(scene, view_dir, log_path, topic, labels, **kw):
                return {'scene': scene.id, 'topic': topic, 'videos': ['demo.mp4']}

            err_buf = []
            real_import = dr.importlib.import_module
            with mock.patch.object(dr, 'resolve_demo_source', lambda args: (ROOT, 'test')), \
                    mock.patch.object(dr.importlib, 'import_module',
                                      lambda name, *a, **k: fake_builder if name == 'build_museum_full' else real_import(name, *a, **k)), \
                    mock.patch.object(dr, 'record_client_batch', fake_record), \
                    mock.patch.object(dr, 'render_demo_page', fake_render), \
                    mock.patch.object(sys, 'stderr', types.SimpleNamespace(write=err_buf.append, flush=lambda: None)):
                rc = dr.main(['--no-inbox', '--complete-dir', str(complete_dir), 'flaky_one', 'bad_one'])

            self.assertEqual(rc, 1)
            self.assertEqual(attempts, {'flaky_one': 2, 'bad_one': 2})
            summary = json.loads((complete_dir / 'summary.json').read_text(encoding='utf-8'))
            self.assertEqual(summary['succeeded'], ['flaky_one'])
            self.assertEqual(summary['retried'], ['flaky_one'])
            self.assertEqual(list(summary['failed']), ['bad_one'])
            self.assertIn('DEMO_SCENE_FAILED bad_one', ''.join(err_buf))

    def test_prepare_capture_run_shared_plan_writer(self):
        # S4: verify capture_museum.prepare_capture_run writes plan.json, options.txt and mcfunctions cleanly.
        import capture_museum as cap
        import smoke_museum as smoke

        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            output = base / 'cap_run'
            field = types.SimpleNamespace(chunks=lambda: [(0, 0), (16, 0)], dimension='minecraft:overworld', base_y=64)
            scene = types.SimpleNamespace(
                id='sample_scn', field='house', anchor=(10, 20), reads=[('r1', 'say hi')],
                smoke={'commands': [(5, 'say go')], 'milestones': []}, capture={},
            )
            fake_builder = types.SimpleNamespace(
                FEET=64, BY_ID={'house': field},
                level_metadata=lambda seed: types.SimpleNamespace(save=lambda dst: Path(dst).write_bytes(b'lvl')),
            )

            def fake_build_pack(builder, instance):
                pack = instance / 'saves/MCyukkuri-Museum/datapacks/mcylab'
                (pack / 'data/mcylab/function/field/house').mkdir(parents=True)
                (pack / 'data/mcylab/function/field/house/clear.mcfunction').write_text('# clear\n', encoding='utf-8')
                return pack

            with mock.patch.object(smoke, 'build_pack', fake_build_pack):
                instance, plan = cap.prepare_capture_run(
                    fake_builder, output,
                    [(scene, 'sample_scn', {'follow': '@e[tag=scn_a]', 'sample_window': True}, [80, 81])],
                    hide_names=True, smoke_commands=True, vantage=False,
                )
            self.assertEqual(len(plan), 1)
            self.assertEqual(plan[0]['id'], 'sample_scn')
            self.assertEqual(plan[0]['ticks'], [80, 81])
            self.assertTrue((output / 'plan.json').is_file())
            self.assertTrue((instance / 'options.txt').is_file())
            fn_dir = instance / 'saves/MCyukkuri-Museum/datapacks/mcylab/data/mcylab/function'
            self.assertTrue((fn_dir / 'capture/sample_scn_names.mcfunction').is_file())
            self.assertIn('schedule clear mcylab:capture/sample_scn_names',
                          (fn_dir / 'field/house/clear.mcfunction').read_text(encoding='utf-8'))

    def test_capture_watchdog_fails_only_a_stalled_or_runaway_capture(self):
        import capture_museum as cap
        with tempfile.TemporaryDirectory(dir=ROOT / '.local/tmp') as tmp:
            output = Path(tmp)
            (output / 'view').mkdir()
            frame = output / 'view' / 'tick-000001.png'
            frame.write_bytes(b'x')
            now = [1000.0]
            dog = cap.Watchdog(output, cap_s=10_000, stall_s=600, clock=lambda: now[0])
            for _ in range(5):   # slow but steady: a new frame every 100 s never stalls, however long it runs
                now[0] += 100
                os.utime(frame, (now[0], now[0]))
                (output / 'view' / f'tick-{now[0]:.0f}.png').write_bytes(b'x')
                dog.check()
            now[0] += 601        # then nothing changes for longer than the stall window
            with self.assertRaisesRegex(TimeoutError, 'stalled'):
                dog.check()
            capped = cap.Watchdog(output, cap_s=50, stall_s=600, clock=lambda: now[0])
            now[0] += 51
            os.utime(frame, (now[0], now[0]))
            with self.assertRaisesRegex(TimeoutError, 'safety cap'):
                capped.check()

    def test_from_demo_needed_empty_exits_zero(self):
        import playtest_list
        with mock.patch.object(playtest_list, 'demo_needed', lambda: []):
            self.assertEqual(dr.main(['--from-demo-needed']), 0)


if __name__ == '__main__':
    unittest.main()
