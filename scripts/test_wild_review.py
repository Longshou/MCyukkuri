"""Unit tests for scripts/wild_review.py (act cutting, wholeness, 5 new rules, cards, summary cap)."""
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.dont_write_bytecode = True
HERE = Path(__file__).resolve().parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

import wild_review as wr

U1 = '11111111-1111-1111-1111-111111111111'
U2 = '22222222-2222-2222-2222-222222222222'


def _make_run(*, tier='light-trace', end_tick=1000, actors=None, events=None, poses=None,
              clips=None, faces=None, perfs=None, speeches=None, people=None, courses=None,
              existing_hits=None):
    if actors is None:
        actors = {
            U1: dict(uuid=U1, species='marisa', form='marisa', stage='adult',
                     traits=dict(intelligence=50, friendliness=60, boldness=70, attachment=50, self_control=40),
                     name='marisa', first=0, last=end_tick, died=None, out=None, yukkuri=True),
            U2: dict(uuid=U2, species='reimu', form='reimu', stage='baby',
                     traits=dict(intelligence=50, friendliness=70, boldness=40, attachment=80, self_control=60),
                     name='reimu', first=0, last=end_tick, died=None, out=None, yukkuri=True),
        }
    return dict(
        source='mem', label='test_run', tier=tier,
        start_tick=0, end_tick=end_tick, days=max(end_tick / 24000.0, 0.01), head_days=0.05,
        actors=actors, events=events or [], poses=poses or {}, clips=clips or {}, faces=faces or {},
        perfs=perfs or [], speeches=speeches or [], people=people or {}, courses=courses or {},
        existing_hits=existing_hits or [], never_report=None, missing_signals=[], clip_transitions=0,
    )


def _pose(t, x=0.0, y=64.0, z=0.0, by=0.0, hy=None, rx=None, gy=None, g=True, w=False, wr=False,
          att='free', veh=None, acc=True, hl=0, contact='NONE', scale=1.0, sleeping=False,
          nut=60.0, en=80.0, wet=0.0, hp=10.0, max_hp=20.0, seen=(),
          intent_id=None, goals=(), act_id=None, act_owner=None, drive_cur=None, animation=None):
    return dict(t=t, p=(x, y, z), by=by, hy=by if hy is None else hy, yaw=by, rx=rx, gy=gy,
                g=g, w=w, wr=wr, scale=scale, hold=None,
                need=dict(nut=nut, en=en, wet=wet), hp=hp, max_hp=max_hp, acc=acc, hl=hl,
                contact=contact, sleeping=sleeping, seen=tuple(seen),
                person=None, behavior='idle', drive_why=None, drive_cur=drive_cur,
                intent_id=intent_id, intent_method=None, goals=tuple(goals),
                act_id=act_id, act_owner=act_owner,
                att=att, veh=veh, animation=animation, anim_start=None, face=None)


class _StubPoseOracle:
    """Deterministic stub avoiding JVM startup in pure rule unit tests."""
    def __init__(self, values):
        self.values = values

    def has_sleep_clip(self, form):
        return True

    def lowest_body_y(self, form, clip, t_sec, **kw):
        if callable(self.values):
            return self.values(form, clip, t_sec, **kw)
        return self.values.get((form, clip))

    def close(self):
        pass


class WildReviewTests(unittest.TestCase):
    def test_cut_drive_whole_and_broken_and_missing_end(self):
        events = [
            dict(t=80, u=U1, cat='threat', pos=(0, 64, 0), msg='hungry warning nut=10'),
            dict(t=100, u=U1, cat='family', pos=(0, 64, 0), msg='drive evaluated gameTime=100 from=null to=forage:graze top=[graze:70]'),
            dict(t=160, u=U1, cat='family', pos=(0, 64, 0), msg='drive ended key=forage:graze reason=done held=60'),
            dict(t=200, u=U1, cat='family', pos=(0, 64, 0), msg='drive evaluated gameTime=200 from=null to=aquatic:come_ashore top=[come_ashore:90]'),
            dict(t=240, u=U1, cat='action', pos=(0, 64, 0), msg='refused id=paddle owner=come_ashore reason=EXHAUSTED'),
            dict(t=250, u=U1, cat='family', pos=(0, 64, 0), msg='drive ended key=aquatic:come_ashore reason=EXHAUSTED held=50'),
            dict(t=300, u=U1, cat='family', pos=(0, 64, 0), msg='drive evaluated gameTime=300 from=null to=family:child_search top=[child_search:60]'),
            # Inside tail grace (end_tick=1000, start=950): must NOT be flagged missing_end.
            dict(t=950, u=U1, cat='family', pos=(0, 64, 0), msg='drive evaluated gameTime=950 from=null to=roam:wander top=[wander:10]'),
        ]
        occs = wr.cut_occurrences(_make_run(events=events))
        by_key = {o['key']: o for o in occs}
        self.assertEqual(by_key['drive:forage:graze']['status'], 'whole')
        self.assertEqual(by_key['drive:forage:graze']['cause_tick'], 80)
        self.assertEqual(by_key['drive:forage:graze']['end_tick'], 160)
        self.assertEqual(by_key['drive:aquatic:come_ashore']['status'], 'broken')
        self.assertEqual(by_key['drive:aquatic:come_ashore']['broken_reason'], 'EXHAUSTED')
        self.assertEqual(by_key['drive:family:child_search']['broken_reason'], 'missing_end')
        self.assertTrue(any(h['rule'] == 'missing_end' for h in by_key['drive:family:child_search']['hits']))
        self.assertEqual(by_key['drive:roam:wander']['broken_reason'], '')
        self.assertEqual(by_key['drive:roam:wander']['status'], 'whole')

    def test_cut_pair_greet_missing_answer_vs_answered_vs_sleeping(self):
        # Unanswered greet -> broken missing_partner_answer.
        run_silent = _make_run(
            events=[dict(t=100, u=U1, cat='social', pos=(0, 64, 0), msg=f'greet from={U2}')],
            poses={U1: [_pose(100, 0, 64, 0, by=0)], U2: [_pose(100, 0, 64, 4, by=180)]},
        )
        o_silent = [o for o in wr.cut_occurrences(run_silent) if o['key'] == 'pair:greet'][0]
        self.assertEqual(o_silent['broken_reason'], 'missing_end')
        self.assertFalse(o_silent['partner_answered'])
        self.assertTrue(any(h['rule'] == 'missing_partner_answer' for h in o_silent['hits']))

        # Answered greet logged on partner -> whole.
        run_ans = _make_run(
            events=[
                dict(t=100, u=U1, cat='social', pos=(0, 64, 0), msg=f'greet from={U2}'),
                dict(t=120, u=U2, cat='social', pos=(0, 64, 4), msg=f'greet answer from={U1}'),
            ],
            faces={U2: [dict(t=115, face='open_smile', src='fs', id='greet', want=None)]},
            poses={U1: [_pose(100, 0, 64, 0, by=0)], U2: [_pose(100, 0, 64, 4, by=180)]},
        )
        o_ans = [o for o in wr.cut_occurrences(run_ans) if o['key'] == 'pair:greet'][0]
        self.assertEqual(o_ans['status'], 'whole')
        self.assertTrue(o_ans['partner_answered'])

        # Sleeping partner -> exempt from missing_partner_answer.
        run_sleep = _make_run(
            events=[dict(t=100, u=U1, cat='social', pos=(0, 64, 0), msg=f'greet from={U2}')],
            poses={U1: [_pose(100, 0, 64, 0, by=0)], U2: [_pose(100, 0, 64, 4, by=180, sleeping=True)]},
        )
        o_sleep = [o for o in wr.cut_occurrences(run_sleep) if o['key'] == 'pair:greet'][0]
        self.assertFalse(any(h['rule'] == 'missing_partner_answer' for h in o_sleep['hits']))

    def test_turned_away_sustained_and_snap_and_stacked_exempt(self):
        # Partner sits at +z (bearing=0). Actor faces -z (by=180 -> err=180 deg) for 30t -> hit.
        run_away = _make_run(
            events=[dict(t=100, u=U1, cat='social', pos=(0, 64, 0), msg=f'greet from={U2}'),
                    dict(t=140, u=U1, cat='social', pos=(0, 64, 0), msg=f'greet answer from={U2}')],
            poses={
                U1: [_pose(100, 0, 64, 0, by=180), _pose(115, 0, 64, 0, by=180), _pose(130, 0, 64, 0, by=180)],
                U2: [_pose(100, 0, 64, 3, by=0)],
            },
            faces={U2: [dict(t=110, face='open_smile', src='fs', id='g', want=None)]},
        )
        o_away = [o for o in wr.cut_occurrences(run_away) if o['key'] == 'pair:greet'][0]
        self.assertTrue(any(h['rule'] == 'turned_away' for h in o_away['hits']))

        # Stacked / carried distance (<0.35m) -> must NOT hit turned_away.
        run_stack = _make_run(
            events=[dict(t=100, u=U1, cat='social', pos=(0, 64, 0), msg=f'greet from={U2}'),
                    dict(t=140, u=U1, cat='social', pos=(0, 64, 0), msg=f'greet answer from={U2}')],
            poses={
                U1: [_pose(100, 0, 64, 0, by=180), _pose(130, 0, 64, 0, by=180)],
                U2: [_pose(100, 0.1, 64.5, 0.1, by=0)],
            },
            faces={U2: [dict(t=110, face='open_smile', src='fs', id='g', want=None)]},
        )
        o_stack = [o for o in wr.cut_occurrences(run_stack) if o['key'] == 'pair:greet'][0]
        self.assertFalse(any(h['rule'] == 'turned_away' for h in o_stack['hits']))

        # Abrupt snap turn (>=105 deg in <=15t) near partner (<=2.0m) -> hit.
        run_snap = _make_run(
            events=[dict(t=100, u=U1, cat='social', pos=(0, 64, 0), msg=f'greet from={U2}'),
                    dict(t=140, u=U1, cat='social', pos=(0, 64, 0), msg=f'greet answer from={U2}')],
            poses={
                U1: [_pose(100, 0, 64, 0, by=0), _pose(108, 0, 64, 0, by=135)],
                U2: [_pose(100, 0, 64, 1.5, by=180)],
            },
            faces={U2: [dict(t=110, face='open_smile', src='fs', id='g', want=None)]},
        )
        o_snap = [o for o in wr.cut_occurrences(run_snap) if o['key'] == 'pair:greet'][0]
        self.assertTrue(any(h['rule'] == 'turned_away' and 'snap turn' in h['evidence'][0] for h in o_snap['hits']))

    def test_contact_without_target_uses_real_markers(self):
        # lunge_ram impact marker is 0.52s (~10t). Far partner (8m) and no struck event -> hit!
        run_air = _make_run(
            perfs=[dict(t=100, u=U1, sem='anger.contest', row='anger_puff_angry_short', shown=True, face='angry', tone='', line='', facts={}, at=[])],
            clips={U1: [dict(t=100, clip='lunge_ram', src='ch')]},
            poses={U1: [_pose(100, 0, 64, 0), _pose(110, 0, 64, 0)], U2: [_pose(100, 8, 64, 0), _pose(110, 8, 64, 0)]},
        )
        o_air = wr.cut_occurrences(run_air)[0]
        self.assertTrue(any(h['rule'] == 'contact_without_target' for h in o_air['hits']))

        # With confirming struck event -> NOT flagged.
        run_hit = _make_run(
            perfs=[dict(t=100, u=U1, sem='anger.contest', row='anger_puff_angry_short', shown=True, face='angry', tone='', line='', facts={}, at=[])],
            clips={U1: [dict(t=100, clip='lunge_ram', src='ch')]},
            events=[dict(t=111, u=U1, cat='threat', pos=(0, 64, 0), msg=f'struck target={U2} loss=1.0')],
            poses={U1: [_pose(100, 0, 64, 0)], U2: [_pose(100, 1.0, 64, 0)]},
        )
        o_hit = wr.cut_occurrences(run_hit)[0]
        self.assertFalse(any(h['rule'] == 'contact_without_target' for h in o_hit['hits']))

    def test_line_mismatch_row_polarity_and_setting_invariants(self):
        run = _make_run(
            perfs=[dict(t=100, u=U1, sem='sad.wait_child', row='joy_idle_fond_look_medium', shown=True, face='fond_look', tone='', line='wait_family', facts={}, at=[])],
            speeches=[
                dict(t=105, u=U1, end_t=150, event='greet_shy', line_id='x', key='k', shown='怪害羞的', voice_tier='adult'),
                dict(t=120, u=U1, end_t=160, event='airborne', line_id='y', key='k2', shown='好害怕要掉下去啦', voice_tier='adult'),
            ],
        )
        occ = wr.cut_occurrences(run)[0]
        lm = [h for h in occ['hits'] if h['rule'] == 'line_mismatch']
        self.assertGreaterEqual(len(lm), 3)

    def test_card_pick_three_and_summary_line_cap(self):
        perfs = [
            dict(t=100 + i * 100, u=U1, sem='joy.food_received', row='joy_eat_open_smile_short',
                 shown=(i != 3), face='open_smile', tone='welcoming', line='', facts={}, at=[])
            for i in range(6)
        ]
        poses = {U1: [_pose(100 + i * 100, 0, 64, 0, by=10, nut=40 + i) for i in range(6)]}
        run = _make_run(perfs=perfs, poses=poses)
        occs = wr.cut_occurrences(run)
        self.assertEqual(len(occs), 6)
        card = occs[0]['card']
        for key in ('who', 'before', 'timeline', 'end', 'hits', 'status', 'span'):
            self.assertIn(key, card)
        self.assertIn('traits:', card['who'])
        self.assertIn('nut=', card['who'])
        picked = wr.pick_three(occs)
        self.assertEqual(len(picked), 3)
        self.assertEqual(picked[0][0], 'typical')
        self.assertTrue(any(o['broken_reason'] == 'not_shown' for _, o in picked))

        # Summary markdown must never exceed 60 lines even with many kinds.
        kinds = wr.summarize_kinds([run], [(0, o) for o in occs])
        for k in kinds:
            k['samples'] = [dict(tag=t, strip=None, card=o['card']) for t, _, o in k['samples']]
        rep = dict(
            elapsed_s=0.1, runs=[dict(label='r', tier='light-trace', days=1.0, head_days=2.0, occs=6, missing_signals=[])],
            tiers={'light-trace': 1}, total_days=1.0, total_head_days=2.0, total_occs=6,
            whole=5, broken=1, suspicious=0, missing_signals=[], rule_totals={'missing_end': 1},
            kinds=kinds * 20, never=wr.aggregate_never([run]),
        )
        md = wr.render_summary_md(rep)
        self.assertLessEqual(len(md.splitlines()), 60)

    def test_discover_inputs_pairs_notrace_with_trace_gz(self):
        import ast
        import gzip
        import colab_pool
        tree = ast.parse(colab_pool.REMOTE_JOB_RUNNER)
        fn_node = next(n for n in tree.body if isinstance(n, ast.FunctionDef) and n.name == 'split_trace_and_gz')
        ns: dict = {}
        exec(compile(ast.Module(body=[fn_node], type_ignores=[]), 'REMOTE_JOB_RUNNER', 'exec'), ns)
        split_fn = ns['split_trace_and_gz']
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            raw = root / 'raw.log'
            trace_line = '[trace] ' + json.dumps({
                'v': 1, 'run': 'r1', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'wild',
                'u': U1, 'k': 'pr', 'src': 'server', 'species': 'marisa', 'form': 'marisa', 'stage': 'adult',
                'traits': {'intelligence': 50, 'friendliness': 60, 'boldness': 70, 'attachment': 50, 'self_control': 40},
            })
            st_line = '[trace] ' + json.dumps({
                'v': 1, 'run': 'r1', 'seq': 2, 't': 100, 'dim': 'minecraft:overworld', 'win': 'wild',
                'u': U1, 'k': 'st', 'src': 'server',
                'st': {'p': [1.0, 64.0, 2.0], 'by': 45.0, 'scale': 1.0, 'hp': 10.0, 'need': {'nut': 60, 'en': 80, 'wet': 0}},
            })
            ch_line = '[trace] ' + json.dumps({
                'v': 1, 'run': 'r1', 'seq': 3, 't': 102, 'dim': 'minecraft:overworld', 'win': 'wild',
                'u': U1, 'k': 'ch', 'src': 'server', 'key': 'behavior.animation', 'a': 'idle', 'b': 'hop',
            })
            ev_line = f'[00:00:05] [Server thread/INFO]: [family] Marisa #1 uuid={U1} t=100 dim=minecraft:overworld pos=1, 64, 2 drive evaluated gameTime=100 from=null to=forage:graze top=[graze:70]'
            end_line = f'[00:00:08] [Server thread/INFO]: [family] Marisa #1 uuid={U1} t=160 dim=minecraft:overworld pos=1, 64, 2 drive ended key=forage:graze reason=done held=60'
            raw.write_text('\n'.join([trace_line, st_line, ch_line, ev_line, end_line]) + '\n', encoding='utf-8')
            failed = root / 'failed'
            plain = failed / 'life_pond-1.notrace.log'
            gz = failed / 'life_pond-1.trace.log.gz'
            split_fn(raw, plain, gz, ('[trace]',))
            raw.unlink()
            self.assertNotIn('[trace]', plain.read_text(encoding='utf-8'))
            self.assertIn('drive evaluated', plain.read_text(encoding='utf-8'))
            with gzip.open(gz, 'rt', encoding='utf-8') as fh:
                gz_text = fh.read()
            self.assertEqual(gz_text.count('[trace]'), 3)
            items = wr.discover_inputs([root])
            self.assertEqual(len(items), 1)
            self.assertEqual(items[0]['path'], plain.resolve())
            self.assertEqual(items[0]['extra_trace'], gz.resolve())
            run = wr.load_log_run(items[0]['path'], items[0]['checks_dir'], extra_trace=items[0]['extra_trace'])
            self.assertEqual(run['tier'], 'light-trace')
            self.assertEqual(run['clip_transitions'], 1)
            self.assertEqual(run['poses'][U1][0]['by'], 45.0)
            self.assertEqual(run['actors'][U1]['traits']['boldness'], 70)
            self.assertEqual(len(run['events']), 2)

    def test_discover_inputs_prefers_full_over_notrace(self):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            (root / 'failed').mkdir()
            (root / 'failed' / 'life_pond-2.notrace.log').write_text('', encoding='utf-8')
            full = root / 'failed' / 'life_pond-2.log'
            full.write_text('', encoding='utf-8')
            items = wr.discover_inputs([root])
            self.assertEqual(len(items), 1)
            self.assertEqual(items[0]['path'], full.resolve())

    def test_light_trace_log_end_to_end(self):
        with tempfile.TemporaryDirectory() as td:
            log = Path(td) / 'playtest.log'
            lines = [
                '[trace] ' + json.dumps({'v': 1, 'run': 'r1', 'seq': 1, 't': 100, 'dim': 'minecraft:overworld', 'win': 'wild', 'u': U1, 'k': 'pr', 'src': 'server',
                                        'species': 'marisa', 'form': 'marisa', 'stage': 'adult',
                                        'traits': {'intelligence': 55, 'friendliness': 40, 'boldness': 80, 'attachment': 50, 'self_control': 30}}),
                '[trace] ' + json.dumps({'v': 1, 'run': 'r1', 'seq': 2, 't': 100, 'dim': 'minecraft:overworld', 'win': 'wild', 'u': U1, 'k': 'st', 'src': 'server',
                                        'st': {'p': [0.0, 64.0, 0.0], 'by': 0.0, 'scale': 1.0, 'hp': 10.0, 'need': {'nut': 50, 'en': 70, 'wet': 0}, 'att': {'kind': 'free'}, 'hold': {'mouth': []}}}),
                '[trace] ' + json.dumps({'v': 1, 'run': 'r1', 'seq': 3, 't': 102, 'dim': 'minecraft:overworld', 'win': 'wild', 'u': U1, 'k': 'ch', 'src': 'server',
                                        'key': 'behavior.animation', 'a': 'idle', 'b': 'lunge_ram'}),
                '[trace] ' + json.dumps({'v': 1, 'run': 'r1', 'seq': 4, 't': 102, 'dim': 'minecraft:overworld', 'win': 'wild', 'u': U1, 'k': 'fs', 'src': 'server',
                                        'from': 'row', 'id': 'anger_puff_angry_short', 'face': 'angry'}),
                '[trace] ' + json.dumps({'v': 1, 'run': 'r1', 'seq': 5, 't': 102, 'dim': 'minecraft:overworld', 'win': 'wild', 'u': U1, 'k': 'pf', 'src': 'server',
                                        'sem': 'anger.contest', 'row': 'anger_puff_angry_short', 'shown': True, 'facts': {}, 'at': []}),
                '[trace] ' + json.dumps({'v': 1, 'run': 'r1', 'seq': 6, 't': 140, 'dim': 'minecraft:overworld', 'win': 'wild', 'u': U1, 'k': 'st', 'src': 'server',
                                        'st': {'p': [0.0, 64.0, 0.0], 'by': 0.0}}),
            ]
            log.write_text('\n'.join(lines) + '\n', encoding='utf-8')
            out = Path(td) / 'out'
            rep = wr.run_review([log], out, no_strips=True)
            self.assertEqual(rep['tiers'], {'light-trace': 1})
            self.assertEqual(rep['runs'][0]['clip_transitions'], 1)
            self.assertTrue((out / 'index.html').is_file())
            self.assertTrue((out / 'summary.md').is_file())
            self.assertTrue(any(k['key'] == 'row:anger_puff_angry_short' for k in rep['kinds']))
            self.assertEqual(rep['rule_totals'].get('contact_without_target'), 1)

    def test_drive_benign_interrupt_vs_restart_loop_and_long_sleep(self):
        events = [
            # Walk arrived (approach_ended) and drive ended done -> NOT broken.
            dict(t=100, u=U1, cat='family', pos=(0, 64, 0), msg='drive evaluated gameTime=100 from=null to=family:stay_home top=[stay_home:30]'),
            dict(t=140, u=U1, cat='action', pos=(0, 64, 0), msg='end id=walk outcome=INTERRUPTED why=approach_ended navDone=true nodesLeft=0'),
            dict(t=140, u=U1, cat='intent', pos=(0, 64, 0), msg='end id=stay_home result=INTERRUPTED reasons=[]'),
            dict(t=145, u=U1, cat='family', pos=(0, 64, 0), msg='drive ended key=family:stay_home reason=done held=45'),
            # Preempted by stronger need -> NOT broken.
            dict(t=200, u=U1, cat='family', pos=(0, 64, 0), msg='drive evaluated gameTime=200 from=null to=daily:groom top=[groom:20]'),
            dict(t=210, u=U1, cat='action', pos=(0, 64, 0), msg='end id=comfort_lick outcome=INTERRUPTED why=groom_ended'),
            dict(t=210, u=U1, cat='daily', pos=(0, 64, 0), msg='drive ended key=daily:groom reason=drive_switch:forage:graze held=10'),
            # Long sleep (1200t > old 600t cap) ending done -> NOT missing_end.
            dict(t=300, u=U1, cat='life', pos=(0, 64, 0), msg='drive evaluated gameTime=300 from=null to=life:rest top=[rest:50]'),
            dict(t=1500, u=U1, cat='life', pos=(0, 64, 0), msg='drive ended key=life:rest reason=done held=1200'),
            # Rapid restart loop (3x in 300t without done) -> BROKEN (restart_loop).
            dict(t=2000, u=U1, cat='habitat', pos=(0, 64, 0), msg='drive evaluated gameTime=2000 from=null to=habitat:harvest top=[harvest:20]'),
            dict(t=2010, u=U1, cat='habitat', pos=(0, 64, 0), msg='drive ended key=habitat:harvest reason=drive_invalid:habitat:harvest held=10'),
            dict(t=2080, u=U1, cat='habitat', pos=(0, 64, 0), msg='drive evaluated gameTime=2080 from=null to=habitat:harvest top=[harvest:20]'),
            dict(t=2090, u=U1, cat='habitat', pos=(0, 64, 0), msg='drive ended key=habitat:harvest reason=drive_invalid:habitat:harvest held=10'),
            dict(t=2160, u=U1, cat='habitat', pos=(0, 64, 0), msg='drive evaluated gameTime=2160 from=null to=habitat:harvest top=[harvest:20]'),
            dict(t=2170, u=U1, cat='habitat', pos=(0, 64, 0), msg='drive ended key=habitat:harvest reason=drive_invalid:habitat:harvest held=10'),
            # Pair greet answered by social:answer done -> whole.
            dict(t=2500, u=U1, cat='social', pos=(0, 64, 0), msg=f'greet from={U1} to={U2} why=reunion'),
            dict(t=2540, u=U2, cat='social', pos=(0, 64, 2), msg=f'drive ended key=social:answer@{U1} reason=done held=40'),
        ]
        run = _make_run(end_tick=3000, events=events, perfs=[
            dict(t=1600, u=U1, sem='joy.food_received', row='joy_eat_open_smile_short', shown=True, face='open_smile', tone='', line='', facts={}, at=[]),
        ])
        occs = wr.cut_occurrences(run)
        by_key_list = {}
        for o in occs:
            by_key_list.setdefault(o['key'], []).append(o)
        self.assertEqual(by_key_list['drive:family:stay_home'][0]['status'], 'whole')
        self.assertEqual(by_key_list['drive:daily:groom'][0]['status'], 'whole')
        self.assertEqual(by_key_list['drive:life:rest'][0]['status'], 'whole')
        self.assertEqual(by_key_list['drive:habitat:harvest'][-1]['status'], 'broken')
        self.assertEqual(by_key_list['drive:habitat:harvest'][-1]['broken_reason'], 'restart_loop')
        self.assertEqual(by_key_list['pair:greet'][0]['status'], 'whole')
        # Ordering: performances (`row:*`, `pair:*`) come before drives (`drive:*`).
        kinds = wr.summarize_kinds([run], [(0, o) for o in occs])
        perf_idx = [i for i, k in enumerate(kinds) if k['kind'] in ('row', 'pair')]
        drv_idx = [i for i, k in enumerate(kinds) if k['kind'] == 'drive']
        self.assertTrue(perf_idx and drv_idx)
        self.assertLess(max(perf_idx), min(drv_idx))

    def test_analyze_never_reasons_excludes_and_buckets(self):
        run = _make_run(
            perfs=[
                dict(t=100, u=U1, sem='joy.food_received', row='r1', shown=True, face='open_smile', tone='', line='', facts={}, at=[]),
                dict(t=120, u=U1, sem='sad.stray_snubbed', row='r2', shown=False, face='', tone='', line='', facts={}, at=[]),
            ],
            events=[dict(t=140, u=U1, cat='family', pos=(0, 64, 0), msg='leaf swaddle soiled cause=x')],
        )
        cats = wr.lr.get_catalogues()
        res = wr.analyze_never_reasons([run], cats)
        self.assertGreater(res['totals']['performances'], 500)
        self.assertGreater(res['totals']['rows'], 800)
        self.assertGreaterEqual(res['reason_counts'].get('true but always beaten by another wish', 0), 1)
        self.assertIn('excluded_breakdown', res)
        self.assertEqual(len(res['top_20']), 20)
        self.assertTrue(any(x['id'] == 'sad.stray_snubbed' for x in res['top_20']))

    def test_staircase_judge_gemini_guard_cache_and_parse(self):
        self.assertEqual(wr.validate_judge_model('gemini-helium-low'), 'gemini-helium-low')
        with self.assertRaises(ValueError):
            wr.validate_judge_model('claude-sonnet-4')
        with self.assertRaises(ValueError):
            wr.validate_judge_model('gpt-4o')

        parsed = wr.parse_judge_answer('\n'.join([
            'act_01: whole',
            'act_02: wrong: turned away, 2.0s, facing back of partner',
            'act_03: unsure',
            'noise line ignored',
        ]))
        self.assertEqual(parsed['act_01']['verdict'], 'whole')
        self.assertEqual(parsed['act_02']['verdict'], 'wrong')
        self.assertIn('2.0s', parsed['act_02']['detail'])
        self.assertEqual(parsed['act_03']['verdict'], 'unsure')

        s1 = [dict(card=dict(key='row:r1', sem='joy.a', timeline=['t+0.0s: clip=idle face=neutral line=「嗨」']))]
        s2 = [dict(card=dict(key='row:r1', sem='joy.a', timeline=['t+0.0s: clip=hop face=neutral line=「嗨」']))]
        fp1 = wr.verdict_fingerprint('row:r1', s1)
        self.assertEqual(fp1, wr.verdict_fingerprint('row:r1', s1))
        self.assertNotEqual(fp1, wr.verdict_fingerprint('row:r1', s2))

        with tempfile.TemporaryDirectory() as td:
            out = Path(td)
            cache_p = out / 'verdict_cache.json'
            kinds = [
                dict(key='row:r1', broken=0, samples=[dict(tag='typical', strip=None, card=s1[0]['card'])]),
                dict(key='row:r2', broken=0, samples=[dict(tag='typical', strip=None, card=dict(key='row:r2', sem='sad.b', timeline=[]))]),
            ]
            # First pass via external results populates cache + routes `unsure` to to_be_filmed.
            r1 = wr.run_staircase_judge(
                kinds, out, cache_path=cache_p,
                external_results={
                    'row:r1': dict(verdict='whole', detail='', model='gemini-helium-low'),
                    'row:r2': dict(verdict='unsure', detail='needs motion', model='gemini-helium-medium'),
                },
            )
            self.assertEqual(r1['stats']['judged'], 2)
            self.assertEqual(len(r1['to_be_filmed']), 1)
            self.assertEqual(r1['to_be_filmed'][0]['key'], 'row:r2')
            # Second pass hits cache (0 new judgments needed).
            r2 = wr.run_staircase_judge(kinds, out, cache_path=cache_p)
            self.assertEqual(r2['stats']['cache_hits'], 2)
            self.assertEqual(r2['stats']['judged'], 0)

    def test_floats_and_sinks_rules_and_exemptions(self):
        # Floating standing body (>1/16 = 0.0625b) for 40t while looking up -> hit!
        def stub_fn(form, clip, t_sec, **kw):
            if clip == 'float_clip':
                return (0.12, 'rounded_body_surface', 0.22)
            if clip == 'sink_clip':
                return (-0.11, 'rounded_body_surface', 0.0)
            if clip == 'tiny_dip':
                return (-0.03, 'rounded_body_surface', 0.0)
            if kw.get('lean_deg', 0.0) > 10.0 and form == 'marisa':
                return (0.11, 'rounded_body_surface', 0.20)
            return (0.0, 'rounded_body_surface', 0.0)

        oracle = _StubPoseOracle(stub_fn)
        actors = {
            U1: dict(uuid=U1, species='marisa', form='marisa', stage='adult',
                     traits=None, name='marisa', first=0, last=1000, died=None, out=None, yukkuri=True),
        }
        # 1) LookUp lean float sustained 60t -> caught.
        run_float = _make_run(
            actors=actors,
            poses={U1: [_pose(100, rx=-25.0, g=True, intent_id='social:face_person', goals=('PersonGoal',)),
                        _pose(140, rx=-25.0, g=True), _pose(160, rx=-25.0, g=True)]},
            clips={U1: [dict(t=100, clip='idle', src='ch')]},
        )
        run_float['pose_writers'] = {U1: [dict(t=100, intent_id='social:face_person', intent_method=None,
                                               goals=('PersonGoal',), act_id=None, act_owner=None, drive_cur=None)]}
        occs_f = wr.cut_occurrences(run_float, pose_oracle=oracle)
        fl = [o for o in occs_f if o['key'] == 'pose:floats']
        self.assertEqual(len(fl), 1)
        self.assertIn('lookup_lean:marisa', fl[0]['cause_text'])
        self.assertIn('PersonGoal', fl[0]['card']['hits'][0])

        # 2) Brief landing (10t < 16t) -> NOT caught.
        run_brief = _make_run(
            actors=actors,
            poses={U1: [_pose(100, rx=-25.0, g=True), _pose(110, rx=-25.0, g=True)]},
            clips={U1: [dict(t=100, clip='float_clip', src='ch')]},
        )
        self.assertFalse(any(o['key'] == 'pose:floats' for o in wr.cut_occurrences(run_brief, pose_oracle=oracle)))

        # 3) Hop, seat/vehicle, carried, water -> NOT caught.
        for kw, cname in [
            (dict(rx=-25.0, g=True), 'hop'),
            (dict(rx=-25.0, g=True, veh='hat-1'), 'float_clip'),
            (dict(rx=-25.0, g=True, att='held'), 'float_clip'),
            (dict(rx=-25.0, g=True, w=True), 'float_clip'),
        ]:
            r_ex = _make_run(actors=actors, poses={U1: [_pose(100, **kw), _pose(140, **kw)]},
                             clips={U1: [dict(t=100, clip=cname, src='ch')]})
            self.assertFalse(any(o['key'] == 'pose:floats' for o in wr.cut_occurrences(r_ex, pose_oracle=oracle)))

        # 4) Sustained sink (-0.11b for 40t) -> caught; tiny squash dip (-0.03b) -> NOT caught.
        run_sink = _make_run(
            actors=actors,
            poses={U1: [_pose(100, g=True), _pose(140, g=True)]},
            clips={U1: [dict(t=100, clip='sink_clip', src='ch')]},
        )
        sk = [o for o in wr.cut_occurrences(run_sink, pose_oracle=oracle) if o['key'] == 'pose:sinks']
        self.assertEqual(len(sk), 1)
        run_dip = _make_run(
            actors=actors,
            poses={U1: [_pose(100, g=True), _pose(140, g=True)]},
            clips={U1: [dict(t=100, clip='tiny_dip', src='ch')]},
        )
        self.assertFalse(any(o['key'] == 'pose:sinks' for o in wr.cut_occurrences(run_dip, pose_oracle=oracle)))

        # 5) Explicit gy=None clears an earlier non-flat ground height so flat ticks do not inherit a stale float.
        st_flat = wr._merge_state({'p': [0.0, 69.0, 0.0], 'g': True, 'gy': 68.0}, {'p': [1.0, 69.0, 0.0], 'gy': None})
        snap_flat = wr._snapshot_tuple(140, st_flat)
        self.assertIsNone(snap_flat['gy'])
        run_gy_clear = _make_run(
            actors=actors,
            poses={U1: [_pose(100, x=0.0, y=69.0, g=True, gy=68.0), snap_flat, _pose(180, x=2.0, y=69.0, g=True)]},
            clips={U1: [dict(t=100, clip='idle', src='ch')]},
        )
        self.assertFalse(any(o['key'] == 'pose:floats' for o in wr.cut_occurrences(run_gy_clear, pose_oracle=oracle)))

    def test_twitches_rule_writers_and_shake_exemptions(self):
        oracle = _StubPoseOracle({})
        actors = {
            U1: dict(uuid=U1, species='marisa', form='marisa', stage='adult',
                     traits=None, name='marisa', first=0, last=1000, died=None, out=None, yukkuri=True),
        }
        # 1) Explicit k='tw' record during idle -> caught and names intent & goals.
        run_tw = _make_run(actors=actors)
        run_tw['twitches'] = {U1: [dict(
            t=200, axis='rx', revs=6, span=12.0, clip='idle', pf='', behavior='idle',
            intent=dict(id='social:greet', method='walk'), goals=('PersonGoal', 'WildLookAroundGoal'),
            act=None, drive='social:greet', contact='NONE', samples=[],
        )]}
        tw_occs = [o for o in wr.cut_occurrences(run_tw, pose_oracle=oracle) if o['key'] == 'pose:twitches']
        self.assertEqual(len(tw_occs), 1)
        ev = tw_occs[0]['card']['hits'][0]
        self.assertIn('social:greet', ev)
        self.assertIn('PersonGoal', ev)
        self.assertIn('WildLookAroundGoal', ev)

        # 2) Tremble / chew / nod clips or VIBRATE contact -> exempted!
        for cname, contact in [('tremble', 'NONE'), ('eat', 'NONE'), ('nod', 'NONE'), ('idle', 'VIBRATE')]:
            run_ex = _make_run(actors=actors)
            run_ex['twitches'] = {U1: [dict(
                t=200, axis='rx', revs=6, span=12.0, clip=cname, pf='', behavior='idle',
                intent=None, goals=(), act=None, drive=None, contact=contact, samples=[],
            )]}
            self.assertFalse(any(o['key'] == 'pose:twitches' for o in wr.cut_occurrences(run_ex, pose_oracle=oracle)))

        # 3) Dense zigzag on derived LookUp lean (clip bouncing idle <-> waddle while rx=-25) -> caught!
        poses = [_pose(100 + t, rx=-25.0, g=True, intent_id='fear:watch', goals=('PersonGoal',)) for t in range(30)]
        clips = [dict(t=100 + t, clip=('idle' if (t // 2) % 2 == 0 else 'waddle'), src='ch') for t in range(30)]
        run_dense = _make_run(actors=actors, poses={U1: poses}, clips={U1: clips})
        run_dense['pose_writers'] = {U1: [dict(t=100, intent_id='fear:watch', intent_method=None,
                                               goals=('PersonGoal',), act_id=None, act_owner=None, drive_cur=None)]}
        lean_tw = [o for o in wr.cut_occurrences(run_dense, pose_oracle=oracle) if o['key'] == 'pose:twitches']
        self.assertTrue(any('axis=lean' in o['card']['hits'][0] for o in lean_tw))

        # 4) Smooth turn -> NOT caught.
        smooth_poses = [_pose(100 + t, by=t * 4.0, hy=t * 4.0, rx=-t * 0.5, g=True) for t in range(30)]
        run_smooth = _make_run(actors=actors, poses={U1: smooth_poses}, clips={U1: [dict(t=100, clip='idle', src='ch')]})
        self.assertFalse(any(o['key'] == 'pose:twitches' for o in wr.cut_occurrences(run_smooth, pose_oracle=oracle)))

        # 5) Position zigzag -> caught.
        pos_poses = [_pose(100 + t, x=(0.05 if (t // 2) % 2 == 0 else 0.0), g=True) for t in range(30)]
        run_pos = _make_run(actors=actors, poses={U1: pos_poses}, clips={U1: [dict(t=100, clip='idle', src='ch')]})
        pos_tw = [o for o in wr.cut_occurrences(run_pos, pose_oracle=oracle) if o['key'] == 'pose:twitches']
        self.assertTrue(any('axis=px' in o['card']['hits'][0] for o in pos_tw))


if __name__ == '__main__':
    unittest.main()
