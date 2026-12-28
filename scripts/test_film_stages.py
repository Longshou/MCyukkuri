#!/usr/bin/env python
"""Unit tests for scripts/film_stages.py."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))
import film_stages


def _sample_subtitles():
    rows1 = [{'video': 'demo-01.mp4', 'tick': 80 + i, 'seconds': round(i * 0.05, 3)} for i in range(40)]
    # Real subtitles.json uses cumulative seconds across segments.
    rows2 = [{'video': 'demo-02.mp4', 'tick': 120 + i, 'seconds': round(2.0 + i * 0.05, 3)} for i in range(40)]
    return {
        'scene': {'id': 'sample', 'label': 'MD-99 示例'},
        'videos': [
            {'file': 'demo-01.mp4', 'first_tick': 80, 'last_tick': 119, 'frames': 40, 'duration_seconds': 2.0},
            {'file': 'demo-02.mp4', 'first_tick': 120, 'last_tick': 159, 'frames': 40, 'duration_seconds': 2.0},
        ],
        'frame_subtitles': rows1 + rows2,
    }


def _sheet(scene='sample', *, title='示例', question='看得清楚吗？', stages=None):
    return {
        'scene': scene,
        'title': title,
        'question': question,
        'stages': stages if stages is not None else [
            _stage('第一段', '6029f067-67cc-f3f7-7c60-4d9331848eec', from_tick=80, to_tick=100),
        ],
    }


def _stage(title, actor_uuid, *, name='灵梦', counterpart=None, from_tick=80, to_tick=100,
           cause='cause_ev', act='act_ev', end='end_ev', what='触发动作',
           must_see=('主角脸部',), camera_side='front', **extra):
    who = {'name': name, 'uuid': actor_uuid}
    if counterpart is not None:
        who['counterpart'] = counterpart
    return {
        'title': title,
        'who': who,
        'cause': cause,
        'act': act,
        'end': end,
        'what': what,
        'must_see': list(must_see),
        'camera_side': camera_side,
        'from_tick': from_tick,
        'to_tick': to_tick,
        **extra,
    }


class FilmStagesTest(unittest.TestCase):
    def test_resolve_slices_single_and_cross_segment(self):
        spans = film_stages._segment_spans(_sample_subtitles())
        single = film_stages.resolve_stage_slices(spans, 90, 109)
        self.assertEqual(single, [('demo-01.mp4', 0.5, 1.5)])
        cross = film_stages.resolve_stage_slices(spans, 110, 129)
        self.assertEqual(cross, [('demo-01.mp4', 1.5, 2.0), ('demo-02.mp4', 0.0, 0.5)])

    def test_no_sketch_column_when_absent_and_pair_when_present(self):
        plain = _sheet(stages=[_stage('第一段', '6029f067-67cc-f3f7-7c60-4d9331848eec', what='走过去', question='顺不顺？')])
        html_plain = film_stages.render_stages_block(plain, ['stage-01.mp4'])
        self.assertNotIn('class="pair"', html_plain)
        self.assertNotIn('示意里没有这一段', html_plain)
        self.assertIn('src="stage-01.mp4"', html_plain)
        self.assertIn('看这里：', html_plain)

        with_sketch = _sheet(stages=[
            _stage('有示意', '6029f067-67cc-f3f7-7c60-4d9331848eec', what='走过去', question='像吗？', sketch='s1.mp4'),
            _stage('没示意', '6029f067-67cc-f3f7-7c60-4d9331848eec', from_tick=101, to_tick=120, what='回头', question='对吗？'),
        ])
        html_pair = film_stages.render_stages_block(with_sketch, ['stage-01.mp4', 'stage-02.mp4'])
        self.assertIn('class="pair"', html_pair)
        self.assertIn('src="s1.mp4"', html_pair)
        self.assertIn('示意里没有这一段', html_pair)

    def test_inject_idempotent_preserves_full_videos_and_timeline(self):
        existing = (
            '<!doctype html><html><title>old</title><body><h1>old</h1>\n'
            '<figure><video src="demo.mp4"></video></figure>\n'
            '<details><summary>timeline</summary></details></body></html>\n'
        )
        block1 = film_stages.render_stages_block(
            _sheet(stages=[_stage('A', '6029f067-67cc-f3f7-7c60-4d9331848eec', from_tick=80, to_tick=90, what='x', question='y?')]),
            ['stage-01.mp4'],
        )
        once = film_stages.inject_stages_html(existing, '新标题', block1)
        twice = film_stages.inject_stages_html(once, '新标题2', block1)
        self.assertEqual(once.count('<!--stages-->'), 1)
        self.assertEqual(twice.count('<!--stages-->'), 1)
        self.assertLess(once.index('<!--stages-->'), once.index('src="demo.mp4"'))
        self.assertIn('<h1>新标题2</h1>', twice)
        self.assertIn('<details><summary>timeline</summary></details>', twice)
        self.assertIn('src="demo.mp4"', twice)

    def test_dry_run_validates_table(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            topic = root / 'demo-sample'
            topic.mkdir()
            (topic / 'subtitles.json').write_text(json.dumps(_sample_subtitles()), encoding='utf-8')
            table = _sheet(stages=[_stage('S1', '6029f067-67cc-f3f7-7c60-4d9331848eec', from_tick=110, to_tick=129, what='跨段', question='自然吗？')])
            _, report = film_stages.build_stage_page(table, root, dry_run=True)
            self.assertEqual(len(report), 1)
            self.assertAlmostEqual(report[0][4], 1.0, places=2)
            self.assertFalse((topic / 'index.html').exists())

    def test_street_contact_log_selects_acting_actors_not_bystander_marisa(self):
        # Verbatim UUIDs/ticks/events from demo-street_contact (2026-12-28): Marisa (scn_lead) only had
        # ambient fear.give_way_notice (peer_stranger) and zero stray_ask/speech, while the others acted.
        marisa = 'e58b79c3-e3cf-c7e8-1a49-5b7bb126573d'
        reimu = 'cfcaf1f4-bd58-6898-ab59-bf062bdadd17'
        chen = 'f4bc26b2-744c-84cb-8e1b-0194aaefa3e0'
        myon = 'f4d70c9b-54f2-fd59-e6cb-94a8185d1eb9'
        patchouli = '030ba4e1-61c8-d920-47da-f98ae8407c01'
        alice = '3c2ed614-f027-7cc6-8bf5-1ecdfd0e3d93'
        sub = {
            'scene': {'id': 'street_contact', 'label': 'MD-51 街头流浪油主动找人'},
            'start_game_time': 3629,
            'actors': {
                marisa: {'name': '魔理沙', 'species': 'marisa'},
                reimu: {'name': '灵梦', 'species': 'reimu'},
                chen: {'name': '橙', 'species': 'chen'},
                myon: {'name': '妖梦', 'species': 'myon'},
                patchouli: {'name': '帕秋莉', 'species': 'patchouli'},
                alice: {'name': '爱丽丝', 'species': 'alice'},
            },
            'videos': [{'file': 'demo-01.mp4', 'first_tick': 80, 'last_tick': 880, 'frames': 801, 'duration_seconds': 40.05}],
            'performances': [
                {'scene_tick': 0, 'actor': reimu, 'sem': 'joy.skill_shine', 'facts': {'line': ''}},
                {'scene_tick': 92, 'actor': myon, 'sem': 'fear.human_watch', 'facts': {'line': '', 'reason': 'stranger_near'}},
                {'scene_tick': 134, 'actor': marisa, 'sem': 'fear.give_way_notice', 'facts': {'line': '', 'reason': 'peer_stranger'}},
                {'scene_tick': 161, 'actor': reimu, 'sem': 'sad.beg_plea_keep', 'facts': {'line': 'stray_ask_timid'}},
                {'scene_tick': 251, 'actor': chen, 'sem': 'joy.human_greeting', 'facts': {'line': 'take_it_easy_angry'}},
                {'scene_tick': 358, 'actor': patchouli, 'sem': 'fear.no_cover_look', 'facts': {'line': 'mood_bad'}},
                {'scene_tick': 390, 'actor': myon, 'sem': 'sad.beg_plea_keep', 'facts': {'line': 'stray_ask_hesitate'}},
                {'scene_tick': 543, 'actor': patchouli, 'sem': 'sad.beg_plea_keep', 'facts': {'line': 'stray_ask_hesitate'}},
                {'scene_tick': 616, 'actor': alice, 'sem': 'fear.human_retreat', 'facts': {'line': 'person_slip_cry'}},
            ],
            'speeches': [
                {'scene_tick': 161, 'end_tick': 3918, 'actor': reimu, 'event': 'stray_ask_timid'},
                {'scene_tick': 299, 'end_tick': 4015, 'actor': chen, 'event': 'take_it_easy_angry'},
                {'scene_tick': 358, 'end_tick': 4047, 'actor': patchouli, 'event': 'mood_bad'},
                {'scene_tick': 396, 'end_tick': 4137, 'actor': myon, 'event': 'stray_ask_hesitate'},
                {'scene_tick': 543, 'end_tick': 4275, 'actor': patchouli, 'event': 'stray_ask_hesitate'},
                {'scene_tick': 616, 'end_tick': 4290, 'actor': alice, 'event': 'person_slip_cry'},
            ],
        }
        table = film_stages.plan_stages('street_contact', subtitles=sub)
        actors = [film_stages.stage_actor_uuid(st) for st in table['stages']]
        self.assertNotIn(marisa, actors, 'bystander Marisa with only give_way_notice must never be filmed')
        self.assertEqual(actors, [reimu, chen, myon, patchouli, alice])
        # ~2s lead-in before cause (161 - 40 = 121) and speech answer covered (3918 - 3629 = 289, +40 tail = 329).
        self.assertEqual(table['stages'][0]['from_tick'], 121)
        self.assertEqual(table['stages'][0]['to_tick'], 329)
        self.assertEqual(film_stages.stage_counterpart_uuid(table['stages'][0]), film_stages.PLAYER_SELECTOR)

        # Raw log lines with expect + passer-by contact: selects the one bumped/touched (and counterpart), never bystander Marisa.
        logs = [
            f'[social] marisa #1 uuid={marisa} t=3763 dim=minecraft:overworld pos=0, 64, -2 give_way_notice peer_stranger',
            f'[social] reimu #2 uuid={reimu} t=3790 dim=minecraft:overworld pos=2, 64, -2 stray ask start style=TIMID target={chen}',
            f'[social] alice #4 uuid={alice} t=3850 dim=minecraft:overworld pos=5, 64, -2 bumped target={patchouli}',
        ]
        log_table = film_stages.plan_stages(
            'street_contact',
            log_lines=logs,
            expect=[r'\[social\][^\n]* stray ask start ', r'\[social\][^\n]* bumped '],
            start_gt=3629, first_tick=80, last_tick=1000,
        )
        self.assertEqual([(film_stages.stage_actor_uuid(s), film_stages.stage_counterpart_uuid(s)) for s in log_table['stages']], [
            (reimu, chen),
            (alice, patchouli),
        ])

    def test_build_stage_page_rejects_mismatched_camera_actor(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            topic = root / 'demo-street_contact'
            topic.mkdir()
            (topic / 'subtitles.json').write_text(json.dumps(_sample_subtitles()), encoding='utf-8')
            (topic / 'topic.json').write_text(json.dumps({
                'inputs': {'camera': {'mode': 'follow', 'selector': '@e[tag=scn_lead,distance=..48,limit=1]'}}
            }), encoding='utf-8')
            table = _sheet('street_contact', stages=[
                _stage('灵梦怯问', 'cfcaf1f4-bd58-6898-ab59-bf062bdadd17', from_tick=80, to_tick=110, what='ask', question='ok?'),
            ])
            with self.assertRaisesRegex(ValueError, 'camera mismatch'):
                film_stages.build_stage_page(table, root, dry_run=True)
            _, report = film_stages.build_stage_page(table, root, dry_run=True, allow_mismatch=True)
            self.assertEqual(len(report), 1)

    def test_infer_start_gt_never_shifts_by_hold_ticks(self):
        lines = [
            '[seed] t=2000 dim=minecraft:overworld run=2026',
            '[trace] {"t":2000,"k":"life","u":"6029f067-67cc-f3f7-7c60-4d9331848eec","species":"reimu"}',
            'MCYSMOKE_END_TICK 2480',
        ]
        self.assertEqual(film_stages._infer_start_gt(lines, first_tick=80, total_ticks=480), 2000)
        self.assertEqual(film_stages._infer_start_gt(lines[:-1], first_tick=80), 2000)
        self.assertEqual(film_stages._infer_start_gt(lines[1:2], first_tick=80), 2000)

    def test_tripod_chooses_face_side_avoids_third_body_and_keeps_actor_large(self):
        actor = '6029f067-67cc-f3f7-7c60-4d9331848eec'
        partner = 'd11ac75f-f1bc-4590-d99b-b2aa23e46f71'
        bystander = 'e58b79c3-e3cf-c7e8-1a49-5b7bb126573d'
        # Actor faces +Z (yaw 0), partner stands close at x=1.5 facing -X (yaw 90).
        poses = {
            actor: [[t, 0.0, 64.0, 0.0, 0.0] for t in range(80, 181, 2)],
            partner: [[t, 1.5, 64.0, 0.2, 90.0] for t in range(80, 181, 2)],
        }
        profiles = {
            actor: {'species': 'reimu', 'form': 'reimu', 'stage': 'adult'},
            partner: {'species': 'marisa', 'form': 'marisa', 'stage': 'adult'},
        }
        plan = _sheet(stages=[_stage(
            'pair', actor, name='灵梦', counterpart={'name': '魔理沙', 'uuid': partner},
            from_tick=80, to_tick=180, cause_tick=120, answer_end_tick=150, what='talk', question='clear?',
        )])
        _, tripods = film_stages.build_tripod_schedule(plan, {'pose': poses, 'profiles': profiles}, first_tick=80, last_tick=180)
        self.assertEqual(len(tripods), 1)
        top = tripods[0]['candidates'][0]
        # Camera must sit on the +Z side (face visible), eye height 1.0..1.5x actor height, bbox fill ~2/3, actor >= 0.20.
        self.assertGreater(top['pos'][2], 1.0)
        self.assertGreaterEqual(top['eye_factor'], 1.0)
        self.assertLessEqual(top['eye_factor'], 1.5)
        self.assertGreaterEqual(top['bbox_fill'], 0.58)
        self.assertLessEqual(top['bbox_fill'], 0.74)
        self.assertGreaterEqual(top['actor_med_frac'], 0.20)
        # Drop a third body straight between top camera and actor; planner must switch to a clear angle.
        bx = (top['pos'][0] + 0.0) * 0.5
        bz = (top['pos'][2] + 0.0) * 0.5
        poses[bystander] = [[t, bx, 64.0, bz, 0.0] for t in range(80, 181, 2)]
        profiles[bystander] = {'species': 'chen', 'form': 'chen', 'stage': 'adult'}
        _, tripods2 = film_stages.build_tripod_schedule(plan, {'pose': poses, 'profiles': profiles}, first_tick=80, last_tick=180)
        top2 = tripods2[0]['candidates'][0]
        self.assertEqual(top2['third_body_hits'], 0)
        self.assertGreater(abs(top2['pos'][0] - top['pos'][0]) + abs(top2['pos'][2] - top['pos'][2]), 0.4)

    def test_tripod_splits_walking_actor_and_focuses_far_shout_on_real_tracks(self):
        # Verbatim coordinates from demo-hail_shout (2026-12-28): Chen sits in grass (-604.5, 64, 304.5),
        # while Remilia flies from (-610.8, 71.7, 295.5) across to (-589.7, 64.0, 300.4) (>20 blocks!).
        chen = '5b569eb3-e8ae-0039-cc03-4f228b59cdbf'
        remilia = 'dc3dd7ff-7760-8cfc-e36f-ca77d5b5f389'
        reimu = '6029f067-67cc-f3f7-7c60-4d9331848eec'
        poses_hail = {
            chen: [[t, -604.5, 64.0, 304.5, -90.0] for t in range(330, 481, 5)],
            remilia: [
                [330 + i * 5, -610.8 + i * 0.7, 71.7 - i * 0.25, 295.5 + i * 0.16, 120.0]
                for i in range(31)
            ],
            # Walking actor test (verbatim span of Reimu in demo-street_contact-r2: moves >8 blocks).
            reimu: [[80 + i * 4, -597.1 + i * 0.25, 64.0, 298.3 + i * 0.12, -35.0] for i in range(41)],
        }
        profiles = {
            chen: {'species': 'chen', 'form': 'chen', 'stage': 'adult'},
            remilia: {'species': 'remilia', 'form': 'remilia', 'stage': 'adult'},
            reimu: {'species': 'reimu', 'form': 'reimu', 'stage': 'adult'},
        }
        # Far simultaneous counterpart (Chen + flying Remilia): never shrinks Chen below 20% height.
        shout_plan = _sheet(stages=[_stage(
            '草丛闷声', chen, name='橙', counterpart={'name': '蕾米莉亚', 'uuid': remilia},
            from_tick=330, to_tick=480, cause_tick=352, answer_end_tick=420, what='muffled', question='clear?',
        )])
        _, tripods_shout = film_stages.build_tripod_schedule(shout_plan, {'pose': poses_hail, 'profiles': profiles}, first_tick=330, last_tick=480)
        self.assertGreaterEqual(len(tripods_shout), 1)
        for tr in tripods_shout:
            self.assertGreaterEqual(tr['actor_med_frac'], 0.20, f'chen must stay >= 20% tall: {tr}')
            self.assertIn(tr['framing'], ('actor_only', 'pair'))
        # Walking actor (Reimu moving 9+ blocks in 160t): cuts into >=2 still stages, never pans.
        walk_plan = _sheet(stages=[_stage(
            '走动', reimu, name='灵梦', from_tick=80, to_tick=240, cause_tick=100, answer_end_tick=200,
            what='walk', question='still?',
        )])
        _, tripods_walk = film_stages.build_tripod_schedule(walk_plan, {'pose': poses_hail, 'profiles': profiles}, first_tick=80, last_tick=240)
        self.assertGreaterEqual(len(tripods_walk), 2, 'long walk must split into cuts between still tripods')
        for tr in tripods_walk:
            self.assertGreaterEqual(tr['actor_med_frac'], 0.20)
            self.assertGreater(tr['candidates'][0]['face_dot'], 0.15, f'must see actor face, not back of head: {tr["candidates"][0]}')
            self.assertGreaterEqual(tr['candidates'][0]['eye_factor'], 1.0)
            self.assertLessEqual(tr['candidates'][0]['eye_factor'], 1.5)

    def test_tripod_camera_audit_and_player_pose_parse(self):
        lines = [
            '[seed] t=1000 dim=minecraft:overworld run=2026',
            f'[trace] {{"t":1010,"k":"pl","u":"{film_stages.PLAYER_UUID}","p":[-599.5,64.0,300.5],"name":"MuseumOperator"}}',
            '[trace] {"t":1020,"k":"pr","u":"6029f067-67cc-f3f7-7c60-4d9331848eec","species":"reimu","form":"reimu","stage":"adult","traits":{}}',
            '[trace] {"t":1020,"k":"st","u":"6029f067-67cc-f3f7-7c60-4d9331848eec","st":{"p":[-599.5,64.0,302.7],"by":180.0}}',
        ]
        scout = film_stages.parse_scout_tracks(lines)
        self.assertEqual(scout['start_gt'], 1000)
        self.assertIn(film_stages.PLAYER_UUID, scout['pose'])
        self.assertIn(film_stages.PLAYER_UUID, scout['player_uuids'])
        self.assertEqual(film_stages.actor_dimensions(film_stages.PLAYER_UUID, scout['profiles'], scout['actors'], scout['player_uuids']), (1.8, 0.35))
        self.assertTrue(film_stages._actor_matches_camera(
            '6029f067-67cc-f3f7-7c60-4d9331848eec',
            {'mode': 'tripod', 'tripods': [{'actor': '6029f067-67cc-f3f7-7c60-4d9331848eec'}]},
        ))
        self.assertFalse(film_stages._actor_matches_camera(
            'cfcaf1f4-bd58-6898-ab59-bf062bdadd17',
            {'mode': 'tripod', 'tripods': [{'actor': '6029f067-67cc-f3f7-7c60-4d9331848eec'}]},
        ))

    def test_validate_shot_sheet_rejects_incomplete_or_bad_entries(self):
        with self.assertRaisesRegex(ValueError, 'question'):
            film_stages.validate_shot_sheet(_sheet(question=''))
        with self.assertRaisesRegex(ValueError, 'must_see'):
            film_stages.validate_shot_sheet(_sheet(stages=[_stage('S', '6029f067-67cc-f3f7-7c60-4d9331848eec', must_see=())]))
        with self.assertRaisesRegex(ValueError, 'camera_side'):
            film_stages.validate_shot_sheet(_sheet(stages=[_stage('S', '6029f067-67cc-f3f7-7c60-4d9331848eec', camera_side='spin')]))
        with self.assertRaisesRegex(ValueError, 'invalid regex'):
            film_stages.validate_shot_sheet(_sheet(stages=[_stage('S', '6029f067-67cc-f3f7-7c60-4d9331848eec', act='[unclosed')]))
        with self.assertRaisesRegex(ValueError, 'who.uuid'):
            film_stages.validate_shot_sheet(_sheet(stages=[_stage('S', 'not-a-uuid')]))

    def test_camera_side_honors_side_and_side_above(self):
        actor = '6029f067-67cc-f3f7-7c60-4d9331848eec'
        partner = 'd11ac75f-f1bc-4590-d99b-b2aa23e46f71'
        # Pair stands along X axis (actor at 0, partner at 1.8): side view should place camera near +/-Z.
        poses = {
            actor: [[t, 0.0, 64.0, 0.0, -90.0] for t in range(80, 141, 2)],
            partner: [[t, 1.8, 64.0, 0.0, 90.0] for t in range(80, 141, 2)],
        }
        profiles = {
            actor: {'species': 'reimu', 'form': 'reimu', 'stage': 'adult'},
            partner: {'species': 'marisa', 'form': 'marisa', 'stage': 'adult'},
        }
        side_sheet = _sheet(stages=[_stage(
            '侧视', actor, counterpart={'name': '魔理沙', 'uuid': partner},
            from_tick=80, to_tick=140, camera_side='side',
        )])
        _, tr_side = film_stages.build_tripod_schedule(side_sheet, {'pose': poses, 'profiles': profiles}, first_tick=80, last_tick=140)
        top_side = tr_side[0]['candidates'][0]
        self.assertGreater(abs(top_side['pos'][2]), abs(top_side['pos'][0] - 0.9))

        above_sheet = _sheet(stages=[_stage(
            '俯侧', actor, counterpart={'name': '魔理沙', 'uuid': partner},
            from_tick=80, to_tick=140, camera_side='side_above',
        )])
        _, tr_above = film_stages.build_tripod_schedule(above_sheet, {'pose': poses, 'profiles': profiles}, first_tick=80, last_tick=140)
        self.assertGreaterEqual(tr_above[0]['candidates'][0]['eye_factor'], 1.8)

    def test_check_filmed_shot_passes_clean_and_refuses_all_four_failures(self):
        actor = '6029f067-67cc-f3f7-7c60-4d9331848eec'
        intruder = 'e58b79c3-e3cf-c7e8-1a49-5b7bb126573d'
        cam_pos = (0.0, 65.0, 2.2)
        yaw, pitch = film_stages.tripod_yaw_pitch(cam_pos, (0.0, 64.45, 0.0))
        cam_ok = [cam_pos[0], cam_pos[1], cam_pos[2], yaw, pitch]
        sheet = _sheet(stages=[_stage(
            '动作段', actor, from_tick=80, to_tick=160,
            cause=r'cause_hit', act=r'act_hit', end=r'end_hit',
            must_see=[{'label': '小瓶子', 'kind': 'block', 'world': [0.0, 64.0, 0.0], 'height': 0.85}],
        )])
        logs = [
            f'[social] reimu #1 uuid={actor} t=1090 dim=minecraft:overworld pos=0, 64, 0 cause_hit',
            f'[social] reimu #1 uuid={actor} t=1110 dim=minecraft:overworld pos=0, 64, 0 act_hit',
            f'[social] reimu #1 uuid={actor} t=1140 dim=minecraft:overworld pos=0, 64, 0 end_hit',
            '[capture] tripod scene=sample stage=0 tick=80 chosen=0 rank=200000 solid=0 foliage=0 body=0 pos=(0.00,65.00,2.20) aim=(0.00,64.45,0.00) yaw=180.0 pitch=14.0',
        ]
        frames = [{'tick': t, 'cam': list(cam_ok), 'tripodStage': 0} for t in range(80, 161, 2)]
        poses = {actor: [[t, 0.0, 64.0, 0.0, 0.0] for t in range(80, 161, 2)]}
        profiles = {actor: {'species': 'reimu', 'form': 'reimu', 'stage': 'adult'}}
        actors = {actor: {'name': '灵梦', 'species': 'reimu'}}

        ok = film_stages.check_filmed_shot(sheet, log_lines=logs, frames=frames, poses=poses, profiles=profiles,
                                           actors=actors, start_gt=1000, camera={'mode': 'tripod'})
        self.assertTrue(ok['ok'], ok['errors'])

        # 1. Act did not happen inside the stage.
        no_act = film_stages.check_filmed_shot(sheet, log_lines=[logs[0], logs[2], logs[3]], frames=frames, poses=poses,
                                               profiles=profiles, actors=actors, start_gt=1000, camera={'mode': 'tripod'})
        self.assertFalse(no_act['ok'])
        self.assertTrue(any('act pattern' in e for e in no_act['errors']), no_act['errors'])

        # 2. Camera moved inside the stage.
        moved_frames = [dict(f, cam=list(cam_ok)) for f in frames]
        moved_frames[10]['cam'][0] += 0.25
        moved = film_stages.check_filmed_shot(sheet, log_lines=logs, frames=moved_frames, poses=poses,
                                              profiles=profiles, actors=actors, start_gt=1000, camera={'mode': 'tripod'})
        self.assertFalse(moved['ok'])
        self.assertTrue(any('camera moved' in e for e in moved['errors']), moved['errors'])

        # 3a. Actor too small (< 1/5 frame height).
        far_pos = (0.0, 65.5, 12.0)
        fy, fp = film_stages.tripod_yaw_pitch(far_pos, (0.0, 64.45, 0.0))
        far_frames = [{'tick': t, 'cam': [far_pos[0], far_pos[1], far_pos[2], fy, fp], 'tripodStage': 0} for t in range(80, 161, 2)]
        small = film_stages.check_filmed_shot(sheet, log_lines=logs, frames=far_frames, poses=poses,
                                              profiles=profiles, actors=actors, start_gt=1000, camera={'mode': 'tripod'})
        self.assertFalse(small['ok'])
        self.assertTrue(any('too small' in e for e in small['errors']), small['errors'])

        # 3b. Actor out of picture (camera looks away).
        away_frames = [{'tick': t, 'cam': [0.0, 65.0, 2.2, 0.0, 0.0], 'tripodStage': 0} for t in range(80, 161, 2)]
        out = film_stages.check_filmed_shot(sheet, log_lines=logs, frames=away_frames, poses=poses,
                                            profiles=profiles, actors=actors, start_gt=1000, camera={'mode': 'tripod'})
        self.assertFalse(out['ok'])
        self.assertTrue(any('out of picture' in e for e in out['errors']), out['errors'])

        # 3c. Actor hidden behind foliage (tripod log) or behind third body (pose track).
        fol_logs = list(logs)
        fol_logs[3] = '[capture] tripod scene=sample stage=0 tick=80 chosen=0 rank=99800 solid=0 foliage=2 body=0 pos=(0.00,65.00,2.20) aim=(0.00,64.45,0.00) yaw=180.0 pitch=14.0'
        fol = film_stages.check_filmed_shot(sheet, log_lines=fol_logs, frames=frames, poses=poses,
                                            profiles=profiles, actors=actors, start_gt=1000, camera={'mode': 'tripod'})
        self.assertFalse(fol['ok'])
        self.assertTrue(any('hidden' in e for e in fol['errors']), fol['errors'])

        # 3d. Actor hidden behind a third body (pose track ray intersection).
        poses_hid = {
            actor: [[t, 0.0, 64.0, 0.0, 0.0] for t in range(80, 161, 2)],
            intruder: [[t, 0.0, 64.0, 1.0, 0.0] for t in range(80, 161, 2)],
        }
        profiles_int = {**profiles, intruder: {'species': 'marisa', 'form': 'marisa', 'stage': 'adult'}}
        actors_int = {**actors, intruder: {'name': '路人魔理沙', 'species': 'marisa'}}
        hid = film_stages.check_filmed_shot(sheet, log_lines=logs, frames=frames, poses=poses_hid,
                                            profiles=profiles_int, actors=actors_int, start_gt=1000, camera={'mode': 'tripod'})
        self.assertFalse(hid['ok'])
        self.assertTrue(any('hidden behind' in e for e in hid['errors']), hid['errors'])

        # 4. Another body is larger and nearer the centre than the actor (clear line of sight to both).
        poses_int = {
            actor: [[t, -1.1, 64.0, 0.0, 0.0] for t in range(80, 161, 2)],
            intruder: [[t, 0.1, 64.0, 0.8, 0.0] for t in range(80, 161, 2)],
        }
        sheet_int = _sheet(stages=[_stage(
            '动作段', actor, from_tick=80, to_tick=160,
            cause=r'cause_hit', act=r'act_hit', end=r'end_hit',
        )])
        intr = film_stages.check_filmed_shot(sheet_int, log_lines=logs, frames=frames, poses=poses_int,
                                             profiles=profiles_int, actors=actors_int, start_gt=1000, camera={'mode': 'tripod'})
        self.assertFalse(intr['ok'])
        self.assertTrue(any('larger' in e and 'nearer centre' in e for e in intr['errors']), intr['errors'])

    def test_resolve_dynamic_uuid_from_log(self):
        baby = '77777777-8888-9999-aaaa-bbbbbbbbbbbb'
        sheet = _sheet('stalk_vase', stages=[_stage(
            '认亲', 'dynamic:baby', name='新生宝宝', from_tick=None, to_tick=None,
            cause=r'stem culture birth', act=r'stem birth choice outcome=foster', end=r'stem birth choice outcome=foster',
            who_extra=None,
        )])
        sheet['stages'][0]['who']['resolve_re'] = rf'stem birth choice [^\n]*child=(?P<uuid>[0-9a-f-]+)'
        sheet['stages'][0].pop('who_extra', None)
        logs = [
            f'[family] reimu #9 uuid={baby} t=1200 dim=minecraft:overworld pos=0, 64, 0 stem culture birth culture=orange_juice',
            f'[family] reimu #9 uuid={baby} t=1240 dim=minecraft:overworld pos=0, 64, 0 stem birth choice outcome=foster child={baby}',
        ]
        resolved = film_stages.resolve_sheet_from_log(sheet, logs, start_gt=1000)
        st = resolved['stages'][0]
        self.assertEqual(st['resolved_actor'], baby)
        self.assertEqual(st['from_tick'], 160)
        self.assertEqual(st['to_tick'], 280)

    def test_thing_as_main_character_validate_plan_and_check(self):
        mother = '352ea27a-f21a-e812-a4c4-9e4e4e01f036'
        intruder = 'e58b79c3-e3cf-c7e8-1a49-5b7bb126573d'
        thing_sheet = _sheet(
            scene='stalk_vase',
            question='橙汁瓶里的茎和液面看得清楚吗？',
            stages=[{
                'title': '橙汁瓶近景',
                'who': {
                    'name': '橙汁瓶（含茎与幼体）',
                    'offset': [-14.0, 0.0, -14.0],
                    'height': 0.55,
                    'radius': 0.22,
                    'counterpart': {'name': '待剪亲油', 'uuid': mother},
                },
                'cause': r'tool_click [^\n]*bottle_stem orange_juice',
                'act': r'\[family\][^\n]*stem cut [^\n]*bottled=true juice=1\b',
                'end': r'\[family\][^\n]*stem cut [^\n]*bottled=true juice=1\b',
                'what': '主角是橙汁瓶，看清液面里的茎与幼体',
                'must_see': [{'label': '瓶中液面与茎', 'kind': 'block', 'offset': [-14.0, 0.0, -14.0], 'height': 0.55}],
                'camera_side': 'front_3q',
                'actor_min_frac': 0.30,
            }],
        )
        film_stages.validate_shot_sheet(thing_sheet)

        bad_both = _sheet(stages=[{
            **thing_sheet['stages'][0],
            'who': {'name': '瓶', 'uuid': mother, 'world': [0.0, 64.0, 0.0]},
        }])
        with self.assertRaisesRegex(ValueError, 'not both'):
            film_stages.validate_shot_sheet(bad_both)

        bad_vec = _sheet(stages=[{
            **thing_sheet['stages'][0],
            'who': {'name': '瓶', 'offset': [1.0, 2.0]},
        }])
        with self.assertRaisesRegex(ValueError, 'offset'):
            film_stages.validate_shot_sheet(bad_vec)

        anchor = (100.0, 200.0)
        base_y = 64.0
        bx, by, bz = 86.0, 64.0, 186.0
        logs = [
            '[capture] tripod scene=stalk_vase stage=0 tick=80 chosen=0 rank=200000 solid=0 foliage=0 body=0 pos=(86.00,64.70,187.10) aim=(86.00,64.26,186.00) yaw=180.0 pitch=21.8',
            '[cmd] t=1090 tool_click src_foster bottle_stem orange_juice',
            '[family] world t=1100 stem cut bottled=true juice=1',
        ]
        resolved = film_stages.resolve_sheet_from_log(thing_sheet, logs, start_gt=1000, first_tick=80, last_tick=160)
        self.assertIsNone(resolved['stages'][0]['resolved_actor'])
        poses = {mother: [[t, bx - 0.9, by, bz - 0.1, 0.0] for t in range(80, 161, 2)]}
        profiles = {mother: {'species': 'reimu', 'form': 'reimu', 'stage': 'adult'}}
        actors = {mother: {'name': '待剪亲油', 'species': 'reimu'}}
        _, tripods = film_stages.build_tripod_schedule(
            resolved, {'pose': poses, 'profiles': profiles, 'actors': actors},
            first_tick=80, last_tick=160, scene_anchor=anchor, field_base_y=base_y,
        )
        self.assertTrue(tripods)
        self.assertEqual(tripods[0]['actor'], '')
        self.assertGreaterEqual(tripods[0]['actor_med_frac'], 0.30)

        cam_pos = (bx, by + 0.55, bz + 1.05)
        yaw, pitch = film_stages.tripod_yaw_pitch(cam_pos, (bx - 0.2, by + 0.27, bz))
        frames = [{'tick': t, 'cam': [cam_pos[0], cam_pos[1], cam_pos[2], yaw, pitch], 'tripodStage': 0} for t in range(80, 161, 2)]
        ok = film_stages.check_filmed_shot(
            thing_sheet, log_lines=logs, frames=frames, poses=poses, profiles=profiles,
            actors=actors, start_gt=1000, camera={'mode': 'tripod'},
            scene_anchor=anchor, field_base_y=base_y,
        )
        self.assertTrue(ok['ok'], ok['errors'])

        # Far camera makes the bottle smaller than 0.30 height -> refused.
        far_pos = (bx, by + 1.0, bz + 6.0)
        fy, fp = film_stages.tripod_yaw_pitch(far_pos, (bx - 0.2, by + 0.27, bz))
        far_frames = [{'tick': t, 'cam': [far_pos[0], far_pos[1], far_pos[2], fy, fp], 'tripodStage': 0} for t in range(80, 161, 2)]
        small = film_stages.check_filmed_shot(
            thing_sheet, log_lines=logs, frames=far_frames, poses=poses, profiles=profiles,
            actors=actors, start_gt=1000, camera={'mode': 'tripod'},
            scene_anchor=anchor, field_base_y=base_y,
        )
        self.assertFalse(small['ok'])
        self.assertTrue(any('too small' in e for e in small['errors']), small['errors'])

        # Third body standing in front of the bottle -> refused as hidden.
        poses_hid = {**poses, intruder: [[t, bx, by, bz + 0.5, 0.0] for t in range(80, 161, 2)]}
        profiles_hid = {**profiles, intruder: {'species': 'marisa', 'form': 'marisa', 'stage': 'adult'}}
        actors_hid = {**actors, intruder: {'name': '路人魔理沙', 'species': 'marisa'}}
        hid = film_stages.check_filmed_shot(
            thing_sheet, log_lines=logs, frames=frames, poses=poses_hid, profiles=profiles_hid,
            actors=actors_hid, start_gt=1000, camera={'mode': 'tripod'},
            scene_anchor=anchor, field_base_y=base_y,
        )
        self.assertFalse(hid['ok'])
        self.assertTrue(any('hidden' in e for e in hid['errors']), hid['errors'])


if __name__ == '__main__':
    unittest.main()
