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

    def test_rung_that_differs_from_the_java_table_flagged(self):
        doc = registry()
        doc['faces']['happy']['rung'] = 0.5
        self.assertTrue(any('happy: rung 0.5 differs' in p for p in faces(doc)))

    def test_family_against_the_java_mood_flagged(self):
        doc = registry()
        doc['faces']['cry']['family'] = 'joy'
        self.assertTrue(any('cry: FaceMood says SAD' in p for p in faces(doc)))

    def test_b_frame_with_its_own_family_flagged(self):
        doc = registry()
        doc['faces']['cry_b']['family'] = 'sad'
        self.assertTrue(any('cry_b: a B frame' in p for p in faces(doc)))

    def test_face_in_the_java_table_but_not_the_registry_flagged(self):
        doc = registry()
        del doc['faces']['smug']
        self.assertTrue(any('FaceMood lists smug' in p for p in faces(doc)))

    def test_identical_faces_are_found_and_teary_twins_are_not(self):
        pairs = C.identical_pairs()
        self.assertIn(['dull', 'flick_dull'], pairs)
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
        found, _, _ = C.problems(allow)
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


if __name__ == '__main__':
    unittest.main()
