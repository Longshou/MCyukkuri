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
        # Cheek puff and derived faces resolve from preview/review/app.js & face_library.json.
        self.assertEqual(self.labels.face_name('cheek_puff'), '鼓腮噗咕（怒目噘嘴）')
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

    def test_demo_follow_schedule_tracks_acting_pets_and_skips_setup_clicks(self):
        import build_museum_full as bmf
        scenes = {s.id: s for s in bmf.museum_scenarios.S}
        hold = bmf.HOLD_TICKS
        sched = dr.demo_follow_schedule(scenes['pet_answers'], hold)
        self.assertEqual(sched, [
            (0, '@e[tag=scn_ans_soft,distance=..48,limit=1]'),
            (hold + 120, '@e[tag=scn_ans_tough,distance=..48,limit=1]'),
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
                                   seconds=(t - 80) / 20.0, file=fname, visible=False, focused=False, cameraReady=True))
            (view_dir / 'frames.json').write_text(json.dumps(frames), encoding='utf-8')
            log_file.write_text('\n'.join([
                _trace(5080, UUID_SOFT, face='neutral', animation='idle'),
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
            old_out = preview.OUT
            preview.OUT = base / 'previews'
            try:
                result = dr.render_demo_page(scene, view_dir, log_file, 'demo-pet_answers', self.labels,
                                             max_seconds=40.0, fps=20, add_inbox=True)
            finally:
                preview.OUT = old_out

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


if __name__ == '__main__':
    unittest.main()
