"""Negative and positive fixture tests for scripts/check_presentation.py and the presentation-literal scan: every checked property
has a deliberately broken input that must be flagged, and the current tree must pass."""
import copy
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import check_presentation as C
import face_catalog_data as D
import presentation_atoms_data as P
import presentation_fit as F
import presentation_literal as L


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

    def test_identical_faces_are_found_and_teary_twins_are_not(self):
        pairs = C.identical_pairs()
        self.assertIn(['flick_dull', 'hollow_smile'], pairs)
        self.assertNotIn(['impact', 'impact_teary'], pairs)


class Holds(unittest.TestCase):
    def test_current_bands_pass(self):
        self.assertEqual(C.hold_problems(), [])

    def test_overlapping_bands_and_bad_fade_rejected(self):
        import export_moments
        good = C.read(C.PRESENTATION/'holds.json')
        bad = copy.deepcopy(good)
        bad['tiers']['MEDIUM']['lo'] = 50
        with self.assertRaises(ValueError):
            export_moments.validate_holds(bad)
        bad = copy.deepcopy(good)
        bad['fade']['min'] = 200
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

    def test_base_missing_where_the_clip_exists_flagged(self):
        r = {'groups': {'all': ['*'], 'tail': ['chen'], 'hat': ['marisa']},
             'clips': {'a': {'requires': ['hat']}, 'b': {'requires': ['tail'], 'base': 'a'}}}
        tags = {'chen': {'all', 'tail'}, 'marisa': {'all', 'hat'}}
        self.assertEqual(C.unshared_bases(r, tags), {'b': 'a'})
        self.assertEqual(C.unshared_bases(self.recipe(), {'chen': {'all', 'tail'}, 'reimu': {'all'}}), {})

    def test_current_recipe_is_clean_apart_from_the_baseline(self):
        allow = L.load()
        found, *_ = C.problems(allow)
        self.assertEqual(found, [])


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


class JavaLiterals(unittest.TestCase):
    """The scan reads D.JAVA; point it at a fixture tree and put the real one back."""

    @staticmethod
    def clear():
        for name in ('java_files', 'java_text', 'java_lines', 'blank_lines', 'blank_comments', 'constants', 'reaction_sites', 'java_literals'):
            if hasattr(getattr(D, name), 'cache_clear'):
                getattr(D, name).cache_clear()

    def scan(self, files):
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
                return L.scan()
            finally:
                D.ROOT, D.JAVA, D.PKG = saved
                self.clear()

    def test_literal_face_tick_and_tier_counted(self):
        found = self.scan({'x/A.java': 'class A { void f(){ e.showReaction("afraid", "afraid", FaceTier.Tier.SHORT);\n'
                                       ' e.holdReaction("teary", "x", 40); } }'})
        counts = found['src/main/java/io/github/longshou/mcyukkuri/x/A.java']
        self.assertEqual((counts['face'], counts['tier'], counts['tick']), (2, 1, 1))

    def test_a_face_from_a_variable_and_a_computed_tier_are_not_literals(self):
        found = self.scan({'x/A.java': 'class A { void f(){ e.showReaction(face, "afraid", tier);\n e.showReaction(f(), "x", Tier.ofTicks(n)); } }'})
        self.assertEqual(found, {})

    def test_face_provider_literal_counted(self):
        found = self.scan({'x/A.java': 'class A { String activityFace(){ return "happy"; } }'})
        self.assertEqual(found['src/main/java/io/github/longshou/mcyukkuri/x/A.java']['face-chain'], 1)

    def test_diagnostic_reason_method_not_counted_as_face_provider(self):
        found = self.scan({'x/A.java': 'class A {\n  String holdProblem(){ return "mouth_full"; }\n  String breakReason(){ return "dying"; }\n}'})
        self.assertEqual(found, {})

    def test_action_constant_with_a_number_counted(self):
        found = self.scan({'entity/YukkuriAction.java': 'enum YukkuriAction {\n    IDLE("idle", 1.0, true),\n    SIT("sit");\n}'})
        self.assertEqual(found['src/main/java/io/github/longshou/mcyukkuri/entity/YukkuriAction.java'], {'action': 1})

    def test_current_tree_is_at_the_baseline(self):
        self.assertEqual(L.above(L.scan(), L.load()['java']), [])

    def test_a_count_above_the_baseline_is_flagged(self):
        counts = L.scan()
        file = next(iter(counts))
        raised = {f: dict(k) for f, k in counts.items()}
        raised[file]['face'] = raised[file].get('face', 0) + 1
        self.assertEqual(L.above(raised, L.load()['java'])[0][:2], (file, 'face'))
        self.assertEqual(L.above({'new/File.java': {'tick': 1}}, L.load()['java']), [('new/File.java', 'tick', 1, 0)])


class Classification(unittest.TestCase):
    """The classification gate (presentation/emotions.json, transitions.json): nothing unclassified or misfit gets past the baseline."""

    @classmethod
    def setUpClass(cls):
        cls.vocab = F.vocabulary()
        cls.tiers = C.read(F.TIERS)
        cls.moments = D.moments()
        cls.forms = P.form_clips()

    def test_cap_steps_down_like_the_runtime(self):
        """The gate's twin of PresentationFit.cap gives the faces PresentationFitTest expects of the Java one."""
        faces = F.classified_faces(registry()['faces'], self.vocab)
        tags, trans = F.tag_table(self.vocab), F.transitions()
        cases = [('teary', ('yield', 'downcast', 1), 'neutral'), ('side_teary', ('rival_gain', 'envy', 2), 'envy'),
                 ('happy', ('greeting', 'glad', 2), 'open_smile'), ('cry', ('loss', 'grief', 4), 'cry'),
                 ('cry', ('loss', 'sorrow', 2), 'teary'), ('closed_smile', ('yield', 'downcast', 1), 'closed_smile'),
                 ('cry', ('cold', 'chilled', 3), 'cold')]
        for face, (cause, tag, level), want in cases:
            self.assertEqual(F.cap(face, dict(cause=cause, tag=tag, intensity=level), faces, tags, trans), want, (face, cause, tag, level))

    def gate(self, doc=None, tiers=None, moments=None):
        hard, soft, java = C.classification(doc or registry(), tiers or copy.deepcopy(self.tiers),
                                            moments or copy.deepcopy(self.moments), self.forms)
        return hard + C.class_gate(L.load(), soft, java)

    def test_current_tree_passes(self):
        self.assertEqual(self.gate(), [])

    def test_a_new_unclassified_face_fails(self):
        doc = registry()
        doc['faces']['grin_new'] = {'kind': 'standard', 'family': 'joy', 'rung': 0}
        self.assertIn('unclassified_faces: grin_new', self.gate(doc))

    def test_a_face_losing_its_classification_fails(self):
        doc = registry()
        del doc['faces']['happy']['tags'], doc['faces']['happy']['intensity']
        self.assertIn('unclassified_faces: happy', self.gate(doc))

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
        self.assertIn('unclassified_clips: sing', self.gate(tiers=tiers))

    def test_a_row_whose_face_misfits_its_clip_fails(self):
        moments = copy.deepcopy(self.moments)
        moments['moments']['behavior_sing']['steps'][0]['faces'] = [[0, 'cry']]
        self.assertTrue(any('row behavior_sing: face cry does not fit clip sing (relaxed_song)' in p for p in self.gate(moments=moments)))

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

    def test_an_entry_opening_with_a_face_that_misfits_its_cause_fails(self):
        moments = copy.deepcopy(self.moments)
        # A laugh for a danger: no stronger than the entry and no tears, so the runtime leaves it standing and the gate names it.
        moments['performances']['joy.meet_peer'].update(cause='danger', tag='terror', intensity=4)
        found = self.gate(moments=moments)
        self.assertTrue(any('entry_misfits: entry joy.meet_peer:' in p and 'does not fit the cause danger' in p for p in found))
        # A laugh stronger than the entry is stepped down at runtime (fit enforced), so it is no gate finding.
        moments['performances']['joy.meet_peer'].update(cause='play', tag='glad', intensity=1)
        self.assertFalse(any('entry_misfits: entry joy.meet_peer:' in p for p in self.gate(moments=moments)))

    def test_a_java_literal_of_an_exclusive_face_counts(self):
        java = F.java_scope_literals(registry()['faces'], self.tiers, self.vocab)
        self.assertNotIn('src/main/java/io/github/longshou/mcyukkuri/predator/PredatorLife.java', java, 'predator code may name biting')
        raised = {f: dict(ids) for f, ids in java.items()}
        raised['src/main/java/new/Bully.java'] = {'biting': 1}
        self.assertTrue(any('scope_java: src/main/java/new/Bully.java' in p for p in C.class_gate(L.load(), C.classification()[1], raised)))

    def test_a_ladder_names_only_registry_faces(self):
        trans = copy.deepcopy(F.transitions())
        trans['ladders']['gate_upper'].insert(0, 'no_such_face')
        trans['ladders']['hunger']['look']['other'] = 'cry_b'
        found = F.transition_problems(trans, registry()['faces'], self.vocab)
        self.assertTrue(any('no_such_face is not a face' in p for p in found))
        self.assertTrue(any('cry_b is not a face' in p for p in found))

    def test_a_ladder_that_rises_or_swings_without_a_bridge_is_flagged(self):
        trans = copy.deepcopy(F.transitions())
        trans['ladders']['calming'][0]['steps'] = ['happy']
        trans['ladders']['recovery'] = ['cry', 'happy']
        found = F.transition_problems(trans, registry()['faces'], self.vocab)
        self.assertTrue(any('ladder calming: cry -> happy changes pole' in p for p in found))
        self.assertTrue(any('ladder recovery: cry -> happy crosses poles' in p for p in found))

    def test_the_baseline_only_shrinks(self):
        allow = copy.deepcopy(L.load())
        _, soft, java = C.classification()
        soft = copy.deepcopy(soft)
        soft['row_misfits'].append('row new_row: face cry does not fit clip sing (relaxed_song)')
        _, _, refused = C.shrunk_classes(allow, soft, java)
        self.assertEqual(refused, ['row_misfits: row new_row: face cry does not fit clip sing (relaxed_song)'])
        # An import may admit a finding that names a formerly unclassified id, and nothing else.
        allow['data']['classes']['unclassified_faces'] = ['cry']
        _, _, refused = C.shrunk_classes(allow, soft, java, opened=True)
        self.assertEqual(refused, [])


class ClipGate(unittest.TestCase):
    """The runtime clip gate (PresentationFit.clipFor): an authored clip may not be swapped silently."""

    def tables(self):
        vocab = F.vocabulary()
        registry_faces = F.classified_faces(registry()['faces'], vocab)
        return (F.clip_classes({'clips': D.tiers()}, vocab)[0], registry_faces, F.tag_table(vocab),
                F.pole_of(F.transitions()))

    def test_a_negative_face_the_clip_does_not_carry_swaps_to_its_else(self):
        fits, faces, tags, poles = self.tables()
        self.assertEqual(C.clip_swaps(fits, faces, tags, poles, 'puff', 'cheek_puff'), 'puff')
        self.assertEqual(C.clip_swaps(fits, faces, tags, poles, 'puff', 'hmph'), 'sulk')
        self.assertEqual(C.clip_swaps(fits, faces, tags, poles, 'sing', 'cry'), 'idle')
        # A plain or glad face never changes the clip; an unclassified face keeps it.
        self.assertEqual(C.clip_swaps(fits, faces, tags, poles, 'sing', 'happy'), 'sing')
        self.assertEqual(C.clip_swaps(fits, faces, tags, poles, 'sing', 'no_such_face'), 'sing')

    def test_a_moment_row_face_the_clip_replaces_is_flagged(self):
        moments = copy.deepcopy(D.moments())
        moments['moments']['behavior_fume']['steps'][0]['faces'] = [[0, 'hmph']]
        self.assertIn('row behavior_fume: the authored clip puff would be replaced by sulk for face hmph',
                      C.clip_swap_problems(moments=moments, java=False))

    def test_a_java_call_that_names_a_clip_and_a_face_is_flagged(self):
        files = {'entity/YukkuriAction.java': 'enum YukkuriAction {\n  IDLE("idle"),\n  SING("sing");\n}',
                 'x/A.java': 'class A { void f(YukkuriEntity y){ PetScenes.act(y, YukkuriAction.SING, "cry", "", 40, null); } }'}
        found = self.scan(files)
        self.assertIn('src/main/java/io/github/longshou/mcyukkuri/x/A.java:1 act: the authored clip sing would be replaced '
                      'by idle for face cry', found)

    def test_the_current_tree_authors_no_replaced_clip(self):
        self.assertEqual(C.clip_swap_problems(), [])

    @staticmethod
    def scan(files):
        """The Java scan reads D.JAVA; point it at a fixture tree and put the real one back (as JavaLiterals.scan)."""
        saved = (D.ROOT, D.JAVA, D.PKG)
        for name in ('java_files', 'java_text', 'java_lines', 'blank_lines', 'blank_comments', 'constants', 'reaction_sites',
                     'java_literals'):
            if hasattr(getattr(D, name), 'cache_clear'):
                getattr(D, name).cache_clear()
        C.action_ids.cache_clear()
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            pkg = root/'src/main/java/io/github/longshou/mcyukkuri'
            for name, text in files.items():
                (pkg/name).parent.mkdir(parents=True, exist_ok=True)
                (pkg/name).write_text(text, encoding='utf-8')
            D.ROOT, D.JAVA, D.PKG = root, root/'src/main/java', pkg
            for name in ('java_files', 'java_text', 'java_lines', 'blank_lines', 'blank_comments', 'constants', 'reaction_sites',
                         'java_literals'):
                if hasattr(getattr(D, name), 'cache_clear'):
                    getattr(D, name).cache_clear()
            C.action_ids.cache_clear()
            try:
                return C.clip_swap_problems(java=True, moments={'moments': {}, 'performances': {}, 'families': {}})
            finally:
                D.ROOT, D.JAVA, D.PKG = saved
                for name in ('java_files', 'java_text', 'java_lines', 'blank_lines', 'blank_comments', 'constants',
                             'reaction_sites', 'java_literals'):
                    if hasattr(getattr(D, name), 'cache_clear'):
                        getattr(D, name).cache_clear()
                C.action_ids.cache_clear()


if __name__ == '__main__':
    unittest.main()
