"""Negative and positive fixture tests for scripts/check_presentation.py: every checked property has a deliberately broken input that
must be flagged, and the current tree must pass (the gate itself runs the whole check, the Java emitter scan included)."""
import copy
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import check_presentation as C
import face_catalog_data as D
import presentation_atoms_data as P
import presentation_fit as F


def registry():
    return copy.deepcopy(C.read(C.LIB/'expressions/registry.json'))


def faces(doc):
    return C.face_problems(doc)


class FaceAtoms(unittest.TestCase):
    def test_current_registry_is_clean(self):
        self.assertEqual(faces(registry()), [])

    def test_missing_family_flagged(self):
        doc = registry()
        del doc['faces']['happy']['family']
        self.assertTrue(any('happy: family' in p for p in faces(doc)))

    def test_unknown_family_and_situation_flagged(self):
        doc = registry()
        doc['faces']['happy']['family'] = 'glee'
        doc['faces']['cry']['situation'] = 'upside_down'
        found = faces(doc)
        self.assertTrue(any('happy: family' in p for p in found))
        self.assertTrue(any('cry: situation' in p for p in found))

    def test_missing_or_out_of_range_rung_flagged(self):
        doc = registry()
        del doc['faces']['happy']['rung']
        doc['faces']['cry']['rung'] = 2
        found = faces(doc)
        self.assertTrue(any('happy: rung' in p for p in found))
        self.assertTrue(any('cry: rung' in p for p in found))

    def test_b_frame_with_its_own_family_flagged(self):
        doc = registry()
        doc['faces']['cry_b']['family'] = 'sad'
        self.assertTrue(any('cry_b: a B frame' in p for p in faces(doc)))


class Registry(unittest.TestCase):
    """The registry against its files and emitters; the emitter rules take a hand-made usage map."""

    def problems(self, mutate=None, usage=None):
        original = C.read

        def read(path):
            data = original(path)
            if mutate and Path(path).name == 'registry.json':
                mutate(data['faces'])
            return data
        with patch.object(C, 'read', side_effect=read):
            return C.registry_problems(usage)

    def test_current_registry_is_consistent(self):
        self.assertEqual([], self.problems())

    def test_bad_ids_are_rejected(self):
        for name in ('angry__new', 'Bad', 'reimu_smile', 'young_cry'):
            found = self.problems(lambda faces, n=name: faces.update({n: {'kind': 'domain'}}))
            self.assertTrue(any(name in line for line in found), name)

    def test_b_frame_rules(self):
        self.assertTrue(any('frame_of' in line for line in self.problems(lambda faces: faces.update({'x_b': {'kind': 'domain'}}))))
        self.assertTrue(any('_b' in line for line in self.problems(lambda faces: faces['cry'].pop('frame_ticks'))))

    def test_emitter_rules(self):
        usage = {'neutral': {'x'}, 'cry_b': {'x'}, 'not_a_face': {'x'}}
        found = '\n'.join(self.problems(usage=usage))
        self.assertIn('not registered: not_a_face', found)
        self.assertIn('cry_b: a B frame is emitted directly', found)
        self.assertIn('no emitter and no reserved reason', found)


class Holds(unittest.TestCase):
    def test_current_bands_pass(self):
        self.assertEqual(C.hold_problems(), [])

    def test_overlapping_bands_and_a_hit_under_the_floor_rejected(self):
        import export_moments
        good = C.read(C.PRESENTATION/'holds.json')
        bad = copy.deepcopy(good)
        bad['tiers']['MEDIUM']['lo'] = 50
        with self.assertRaises(ValueError):
            export_moments.validate_holds(bad)
        bad = copy.deepcopy(good)
        bad['struck']['lo'] = 5
        with self.assertRaises(ValueError):
            export_moments.validate_holds(bad)


class Selector(unittest.TestCase):
    def data(self):
        return copy.deepcopy(D.moments())

    def test_current_selector_is_clean(self):
        self.assertEqual(C.selector_problems(), [])

    def test_a_requested_id_missing_from_the_data_is_flagged(self):
        found = C.selector_problems(doc=self.data(), requested={'fear.unknown': ['x/A.java']})
        self.assertIn('fear.unknown: requested by x/A.java, but not in the performances', found)

    def test_a_data_id_no_call_requests_is_flagged(self):
        doc = self.data()
        doc['performances']['fear.unused'] = {'family': 'fear', 'rows': [{'row': 'fear_default'}]}
        found = C.selector_problems(doc=doc, requested={})
        self.assertIn('fear.unused: no Performances.play call requests it', found)

    def test_a_last_row_with_a_condition_is_flagged(self):
        doc = self.data()
        doc['performances']['fear.cower']['rows'][-1]['when'] = {'stage': 'young'}
        found = C.selector_problems(doc=doc, requested={key: ['x'] for key in doc['performances']})
        self.assertIn('fear.cower: no unconditional last row, so the selector can miss', found)

    def test_an_unknown_family_is_flagged(self):
        doc = self.data()
        doc['performances']['fear.cower']['family'] = 'rage'
        found = C.selector_problems(doc=doc, requested={key: ['x'] for key in doc['performances']})
        self.assertIn("fear.cower: family 'rage' is not in the families", found)

    def test_the_semantic_argument_reads_every_literal_of_a_ternary(self):
        ids = C.requested_ids()
        self.assertIn('fear.boxed_shock', ids)
        self.assertIn('fear.boxed_cry', ids)


class ClipSchema(unittest.TestCase):
    def recipe(self):
        return {'groups': {'all': ['*'], 'tail': ['chen']},
                'clips': {'a': {'requires': ['all']}, 'b': {'requires': ['tail'], 'base': 'a'}, 'c': {'base': 'b'}}}

    def test_good_recipe_passes(self):
        self.assertEqual(C.clip_problems(self.recipe()), [])

    def test_missing_requires_flagged(self):
        r = self.recipe()
        del r['clips']['a']['requires']
        self.assertTrue(any('a: no requires' in p for p in C.clip_problems(r)))

    def test_unknown_tag_flagged(self):
        r = self.recipe()
        r['clips']['b']['requires'] = ['wings']
        self.assertTrue(any("requires 'wings'" in p for p in C.clip_problems(r)))

    def test_missing_base_and_base_loop_flagged(self):
        r = self.recipe()
        r['clips']['c']['base'] = 'nowhere'
        self.assertTrue(any("base 'nowhere'" in p for p in C.clip_problems(r)))
        r = {'groups': {'all': ['*']}, 'clips': {'a': {'base': 'b'}, 'b': {'base': 'a'}}}
        self.assertTrue(any('loops' in p for p in C.clip_problems(r)))

    def test_form_missing_or_holding_a_stray_clip_flagged(self):
        r = self.recipe()
        tags = {'chen': {'all', 'tail'}, 'reimu': {'all'}}
        have = {'chen': {'a'}, 'reimu': {'a', 'b'}}
        found = C.clip_problems(r, tags, have)
        self.assertIn('chen: lacks b, which its tags require', found)
        self.assertTrue(any(p.startswith('reimu: has b without') for p in found))

    def test_current_recipe_and_states_are_clean(self):
        _, tags = C.forms_and_tags()
        self.assertEqual(C.clip_problems(P.recipe(), tags, P.form_clips()) + C.state_override_problems(), [])


class Coverage(unittest.TestCase):
    def test_row_a_full_form_cannot_play_is_a_gap(self):
        report = C.coverage(rows=[{'id': 'broken', 'steps': [{'clip': 'no_such_clip'}]}])
        self.assertTrue(any('cannot play broken' in g for g in report['gaps']))

    def test_row_of_an_aquatic_action_is_not_asked_of_other_forms(self):
        rows = [{'id': 'boat', 'steps': [{'clip': 'rump_dance_aq'}]}]
        report = C.coverage(rows=rows)
        self.assertEqual(report['aquatic']['rows'], ['boat'])
        self.assertEqual(report['aquatic']['forms'], ['marisa'])
        self.assertEqual(report['full']['asked'], 0)
        self.assertEqual(report['gaps'], [])

    def test_basic_forms_fall_back_instead_of_failing(self):
        report = C.coverage(rows=[{'id': 'broken', 'steps': [{'clip': 'no_such_clip'}]}])
        self.assertEqual(report['basic']['fallback_rows'], ['broken'])
        self.assertFalse(any(g.startswith('house_') for g in report['gaps']))

    def test_tiers_follow_the_breeding_group(self):
        bad = {'basic_forms': ['house_*'], 'aquatic_tags': ['aquatic_marisa']}
        self.assertTrue(any('differ from the recipe group breeding' in g for g in C.coverage(rows=[], cfg=bad)['gaps']))

    def test_current_tree_has_no_gaps(self):
        self.assertEqual(C.coverage()['gaps'], [])


class JavaFixture(unittest.TestCase):
    """The Java scans read D.JAVA; point them at a fixture tree and put the real one back."""

    @staticmethod
    def clear():
        for name in ('java_files', 'java_text', 'java_lines', 'blank_lines', 'blank_comments', 'constants', 'reaction_sites', 'java_literals'):
            if hasattr(getattr(D, name), 'cache_clear'):
                getattr(D, name).cache_clear()

    def scan(self, files, run):
        files = {'entity/YukkuriAction.java': 'enum YukkuriAction { IDLE("idle") }', **files}
        saved = (D.ROOT, D.JAVA, D.PKG)
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            pkg = root/'src/main/java/io/github/longshou/mcyukkuri'
            for name, text in files.items():
                (pkg/name).parent.mkdir(parents=True, exist_ok=True)
                (pkg/name).write_text(text, encoding='utf-8')
            D.ROOT, D.JAVA, D.PKG = root, root/'src/main/java', pkg
            self.clear()
            try:
                return run()
            finally:
                D.ROOT, D.JAVA, D.PKG = saved
                self.clear()

    def test_action_constant_with_a_number_flagged(self):
        found = self.scan({'entity/YukkuriAction.java': 'enum YukkuriAction {\n    IDLE("idle", 1.0, true),\n    SIT("sit");\n}'},
                          C.action_problems)
        self.assertEqual(len(found), 1)
        self.assertEqual(self.scan({}, C.action_problems), [])

    def test_a_java_literal_of_an_exclusive_face_counts_outside_its_packages(self):
        vocab, tiers, doc = F.vocabulary(), C.read(F.TIERS), registry()['faces']
        found = self.scan({'social/Bully.java': 'class Bully { String f(){ return "biting"; } }',
                           'predator/Hunt.java': 'class Hunt { String f(){ return "biting"; } }'},
                          lambda: F.java_scope_literals(doc, tiers, vocab))
        self.assertEqual(list(found), ['src/main/java/io/github/longshou/mcyukkuri/social/Bully.java'])

    def test_current_tree_names_no_exclusive_face_and_no_clip_length(self):
        self.assertEqual(F.java_scope_literals(registry()['faces'], C.read(F.TIERS), F.vocabulary()), {})
        self.assertEqual(C.action_problems(), [])


class Classification(unittest.TestCase):
    """The classification (presentation/emotions.json, transitions.json): nothing unclassified or misfit passes."""

    @classmethod
    def setUpClass(cls):
        cls.vocab = F.vocabulary()
        cls.tiers = C.read(F.TIERS)
        cls.moments = D.moments()
        cls.forms = P.form_clips()

    def test_an_entry_row_keeps_the_entry_rule(self):
        """The runtime shows the authored face, so a face stronger than the entry or a cry its cause does not fit fails here."""
        faces = F.classified_faces(registry()['faces'], self.vocab)
        tags, trans = F.tag_table(self.vocab), F.transitions()
        yield_ = dict(cause='yield', tag='downcast', intensity=1)
        self.assertIn('cries', F.entry_break('teary', yield_, faces, tags, trans, chosen=True), 'giving way does not cry (E1)')
        self.assertIsNone(F.entry_break('neutral', yield_, faces, tags, trans, chosen=False))
        self.assertIn('above the entry intensity 2', F.entry_break('happy', dict(cause='greeting', tag='glad', intensity=2), faces, tags, trans, chosen=False))
        self.assertIsNone(F.entry_break('happy', dict(cause='greeting', tag='glad', intensity=2), faces, tags, trans, chosen=True),
                          "a row a fact chose is the individual's own feeling")
        self.assertIsNone(F.entry_break('cry', dict(cause='loss', tag='grief', intensity=4), faces, tags, trans, chosen=False))

    def gate(self, doc=None, tiers=None, moments=None):
        return C.classification(doc or registry(), tiers or copy.deepcopy(self.tiers), moments or copy.deepcopy(self.moments), self.forms)

    def test_current_tree_passes(self):
        self.assertEqual(self.gate(), [])

    def test_a_new_unclassified_face_fails(self):
        doc = registry()
        doc['faces']['grin_new'] = {'kind': 'standard', 'family': 'joy', 'rung': 0}
        self.assertIn('face grin_new: not classified (tags, intensity)', self.gate(doc))

    def test_a_face_losing_its_classification_fails(self):
        doc = registry()
        del doc['faces']['happy']['tags'], doc['faces']['happy']['intensity']
        self.assertIn('face happy: not classified (tags, intensity)', self.gate(doc))

    def test_a_bad_face_classification_is_flagged(self):
        doc = registry()
        doc['faces']['happy']['tags'] = ['grief']
        doc['faces']['cry']['intensity'] = 1
        doc['faces']['angry']['tags'] = ['indignant', 'nonsense']
        doc['faces']['smug']['scope'] = {'forms': 'giants'}
        doc['faces']['teary_b']['tags'] = ['sorrow']
        found = self.gate(doc)
        self.assertTrue(any('face happy: the first tag grief is of sad' in p for p in found))
        self.assertTrue(any('face cry: intensity 1 is outside grief' in p for p in found))
        self.assertTrue(any('face angry: unknown tags' in p for p in found))
        self.assertTrue(any("face smug: unknown forms scope 'giants'" in p for p in found))
        self.assertTrue(any('face teary_b: a B frame' in p for p in found))

    def test_a_blind_read_without_a_verdict_is_flagged(self):
        doc = registry()
        del doc['faces']['yawn']['reads_as']['verdict']
        doc['faces']['puff']['reads_as']['verdict'] = 'maybe'
        found = self.gate(doc)
        self.assertTrue(any('face yawn: reads_as is' in p for p in found))
        self.assertTrue(any("face puff: reads_as verdict 'maybe'" in p for p in found))

    def test_a_new_unclassified_clip_fails(self):
        tiers = copy.deepcopy(self.tiers)
        del tiers['clips']['sing']['fit']
        self.assertIn('clip sing: not classified (motions/tiers.json fit)', self.gate(tiers=tiers))

    def test_a_row_whose_face_misfits_its_clip_fails(self):
        moments = copy.deepcopy(self.moments)
        moments['moments']['behavior_sing']['steps'][0]['faces'] = [[0, 'cry']]
        self.assertIn('row behavior_sing: face cry does not fit clip sing (relaxed_song)', self.gate(moments=moments))

    def test_an_exclusive_face_outside_its_forms_fails(self):
        moments = copy.deepcopy(self.moments)
        moments['moments']['behavior_sing']['steps'][0]['faces'] = [[0, 'biting']]
        self.assertTrue(any('row behavior_sing: face biting is scoped to predator' in p for p in self.gate(moments=moments)))

    def test_an_entry_classification_is_checked(self):
        moments = copy.deepcopy(self.moments)
        moments['performances']['sad.street_warning'].update(cause='yield', tag='grief', intensity=4)
        moments['performances']['joy.meet_peer'].update(cause='teleport', tag='glad', intensity=1)
        for key in ('tag', 'intensity'):
            moments['performances']['joy.walk_joy'].pop(key, None)
        moments['performances']['joy.walk_joy'].update(cause='play')
        found = self.gate(moments=moments)
        self.assertTrue(any('entry sad.street_warning: tag grief does not fit the cause yield' in p for p in found))
        self.assertTrue(any("entry joy.meet_peer: unknown cause 'teleport'" in p for p in found))
        self.assertTrue(any('entry joy.walk_joy: cause, tag and intensity go together' in p for p in found))

    def test_an_entry_none_of_whose_rows_shows_its_cause_fails(self):
        moments = copy.deepcopy(self.moments)
        # A laugh for a danger: no stronger than the entry and no tears, but a cause it does not fit.
        moments['performances']['joy.meet_peer'].update(cause='danger', tag='terror', intensity=4)
        self.assertTrue(any(p.startswith('entry joy.meet_peer: no row opens with a face that fits the cause danger')
                            for p in self.gate(moments=moments)))
        # One row that shows the feeling is enough: the others are the individual's own (a plain face for an unattached one).
        moments['performances']['joy.meet_peer']['rows'].insert(0, {'when': {'band': 'scared'}, 'row': 'fear_tremble_afraid_short'})
        self.assertFalse(any(p.startswith('entry joy.meet_peer: no row opens') for p in self.gate(moments=moments)))
        # A laugh stronger than the entry is shown as authored, so the gate fails it outright.
        moments['performances']['joy.meet_peer'].update(cause='play', tag='glad', intensity=0)
        self.assertTrue(any(p.startswith('entry joy.meet_peer: row ') and 'above the entry intensity 0' in p for p in self.gate(moments=moments)))

    def test_a_ladder_names_only_registry_faces(self):
        trans = copy.deepcopy(F.transitions())
        trans['ladders']['recovery'].insert(0, 'no_such_face')
        trans['ladders']['hunger']['look']['other'] = 'cry_b'
        found = F.transition_problems(trans, registry()['faces'], self.vocab)
        self.assertTrue(any('no_such_face is not a face' in p for p in found))
        self.assertTrue(any('cry_b is not a face' in p for p in found))

    def test_a_ladder_that_swings_without_a_bridge_or_a_bad_route_is_flagged(self):
        trans = copy.deepcopy(F.transitions())
        trans['ladders']['recovery'] = ['cry', 'happy']
        trans['cross']['routes']['sad']['*'] = ['confused_small', 'cry']
        found = F.transition_problems(trans, registry()['faces'], self.vocab)
        self.assertTrue(any('ladder recovery: cry -> happy crosses poles' in p for p in found))
        self.assertTrue(any('cross.routes.sad: cry must be' in p for p in found), found)

    def test_a_crossing_lead_passes_its_route_below_the_face_it_reaches(self):
        faces = registry()['faces']
        trans = F.transitions()
        lead_of, lead_faces = F.leads(faces, self.vocab, trans, F.eye_bridges(faces, self.vocab, trans)[0])
        self.assertEqual(lead_of['cry']['joy'], 'confused_small+teary', 'a smile reaches a wail through worry and tears')
        self.assertEqual(lead_of['teary']['joy'], 'confused_small', 'a face of the route no weaker than the face reached is dropped')
        self.assertNotIn('joy', lead_of.get('confused_small', {}), 'worry is its own first step')
        self.assertEqual(lead_of['happy']['sad'], 'teary_smile+closed_smile', 'a cry reaches a laugh through a tearful smile')
        self.assertNotIn('anger', lead_of['smug'], 'the triumph of the quarrel is no crossing')
        self.assertNotIn('surprise', lead_of, 'a startle is itself the in-between step')
        self.assertEqual(lead_faces['confused_small+teary'], [['confused_small', 20], ['teary', 20]])


def kinds(duration, loop, spans):
    return sorted({row[0] for row in C.findings(C.Timeline('t', 'x', duration, loop, [list(s) for s in spans]))})


class FaceFit(unittest.TestCase):
    """FACE-MOTION.md: every timing and eye rule has a case that must be flagged and a case that must pass."""

    def test_short_span_flagged(self):
        self.assertIn('short-span', kinds(3.0, False, [[0, 0.2, 'smug'], [0.2, 3.0, 'angry']]))

    def test_floor_span_passes(self):
        self.assertEqual(kinds(3.0, False, [[0, 0.5, 'smug'], [0.5, 3.0, 'angry']]), [])

    def test_switch_rate_flagged(self):
        spans = [[i*0.5, i*0.5+0.5, f] for i, f in enumerate(['smug', 'angry', 'smug', 'angry', 'smug'])]
        self.assertIn('switch-rate', kinds(2.5, False, spans))

    def test_loop_wrap_counts_as_a_change(self):
        self.assertIn('switch-rate', kinds(1.0, True, [[0, 0.5, 'smug'], [0.5, 1.0, 'angry']]))
        self.assertEqual(kinds(1.0, False, [[0, 0.5, 'smug'], [0.5, 1.0, 'angry']]), [])

    def test_wrap_joins_same_look(self):
        # smug 0.8-1.0 and 0-0.3 are one 0.5 s run in a loop: the run is measured with the wrap, not as two spans
        spans = [[0, 0.3, 'smug'], [0.3, 0.8, 'angry'], [0.8, 1.0, 'smug']]
        runs, sizes = C.lengths(C.Timeline('t', 'x', 1.0, True, spans))
        self.assertEqual([r[2] for r in runs], ['smug', 'angry'])
        self.assertAlmostEqual(sizes[0], 0.5)

    def test_eye_jump_flagged(self):
        # Two open faces whose eye anchors sit 0.54 apart (the unified face parts moved the old pupils).
        self.assertIn('eye-jump', kinds(4.0, False, [[0, 2, 'sukkiri_dazed'], [2, 4, 'hollow_smile']]))

    def test_eye_size_flagged(self):
        # Open eyes of 1.86 and 3.03 units high; the anchors stay within the jump threshold, so the size is the finding.
        self.assertIn('eye-size', kinds(4.0, False, [[0, 2, 'dying'], [2, 4, 'hollow_smile']]))

    def test_closed_eye_bridge_passes(self):
        self.assertEqual(kinds(6.0, False, [[0, 2, 'smug'], [2, 3, 'closed_smile'], [3, 6, 'puff_open']]), [])

    def test_a_half_shut_waking_face_opens_into_surprise(self):
        # waking and sleepy shut one eye: the next face's wide eyes read as the eyes opening (first_wake, reaction_newborn).
        self.assertTrue(D.closed('waking') and D.closed('sleepy'))
        self.assertEqual(kinds(2.0, False, [[0, 0.5, 'sleep'], [0.5, 1.0, 'waking'], [1.0, 2.0, 'surprise']]), [])

    def test_small_anchor_shift_passes(self):
        self.assertEqual(kinds(4.0, False, [[0, 2, 'smug'], [2, 4, 'endure']]), [])

    def test_mouth_change_is_a_change(self):
        # smug and angry share eyes and brows and differ in the mouth: a viewer still reads a new expression
        self.assertIn('short-span', kinds(3.0, False, [[0, 0.2, 'smug'], [0.2, 3.0, 'angry']]))

    def test_closed_eye_chew_cycle_passes(self):
        spans = [[i*0.2, i*0.2+0.2, f] for i, f in enumerate(['chewing', 'mouth_full']*4)]
        self.assertEqual(kinds(1.6, True, spans), [])

    def test_blink_between_one_look_passes(self):
        self.assertEqual(kinds(4.0, False, [[0, 2, 'smug'], [2, 2.15, 'closed_smile'], [2.15, 4, 'smug']]), [])

    def test_long_closed_span_is_not_a_blink(self):
        self.assertIn('short-span', kinds(4.0, False, [[0, 2, 'smug'], [2, 2.4, 'closed_smile'], [2.4, 4, 'smug']]))

    def test_registry_b_frames_are_the_same_face(self):
        self.assertEqual(kinds(4.0, False, [[0, 2, 'cry'], [2, 4, 'cry_b']]), [])

    def test_face_clock_longer_than_the_loop_never_wraps(self):
        self.assertEqual(kinds(1.0, True, [[0, 2.4, 'smug'], [2.4, 63.0, 'angry']]), [])

    def test_a_ladder_pair_keeps_the_eye_rule(self):
        self.assertTrue(C.eye_findings('sukkiri_dazed', 'hollow_smile'))
        self.assertEqual(C.eye_findings('waking', 'hollow_smile'), [])

    def test_current_timelines_and_ladders_are_clean(self):
        self.assertEqual(C.face_fit_problems(), [])


if __name__ == '__main__':
    unittest.main()
