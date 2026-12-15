"""AnyOf: one expectation entry satisfied by any of several patterns; no game."""
import json
import re
import unittest

import smoke_expect
import smoke_museum
from smoke_expect import AnyOf


class AnyOfExpectation(unittest.TestCase):
    ending = AnyOf(r'\[pair\] .* kept the toy', r'\[pair\] .* gave the toy away')

    def test_either_alternative_satisfies_it(self):
        for window in ('[pair] a kept the toy', 'x\n[pair] b gave the toy away\n'):
            self.assertIsNone(smoke_expect.missing(self.ending, window), window)

    def test_neither_alternative_fails_and_names_both(self):
        reason, text = smoke_expect.missing(self.ending, '[pair] a ignored the toy')
        self.assertEqual(reason, text)
        self.assertIn('kept the toy', reason)
        self.assertIn('gave the toy away', reason)
        self.assertTrue(reason.startswith('missing any of '))

    def test_a_plain_pattern_keeps_its_old_reason(self):
        self.assertEqual(smoke_expect.missing('abc', 'xyz'), ('missing /abc/', 'missing /abc/'))
        self.assertIsNone(smoke_expect.missing('abc', 'xabcx'))

    def test_the_alternatives_do_not_leak_into_each_other(self):
        grouped = AnyOf('a|b', 'c')
        self.assertIsNone(smoke_expect.missing(grouped, 'b'))
        self.assertIsNotNone(smoke_expect.missing(AnyOf('^x$', '^y$'), 'xy'))

    def test_alternatives_keep_their_own_flags_and_capture_groups(self):
        ending = AnyOf(r'(?i)^(?P<word>toy) \1$', r'^(?P<word>cap) \1$')
        self.assertIsNone(smoke_expect.missing(ending, 'TOY toy'))
        self.assertIsNone(smoke_expect.missing(ending, 'cap cap'))
        self.assertIsNotNone(smoke_expect.missing(ending, 'CAP cap'))

    def test_one_pattern_or_a_bad_one_is_refused(self):
        for bad in ((), ('a',), ('a', ''), ('a', '('), ('a', 3)):
            with self.assertRaises((ValueError, re.error)):
                AnyOf(*bad)

    def test_the_runner_files_it_as_one_path_failure_with_the_other_expectations(self):
        smoke = dict(expect=[self.ending, 'present'], forbid=[], ticks=1)
        self.assertEqual(smoke_museum.failure(smoke, 'present\n'), [(
            'missing any of /\\[pair\\] .* kept the toy/ | /\\[pair\\] .* gave the toy away/',) * 2])
        self.assertEqual(smoke_museum.failure(smoke, '[pair] a kept the toy\npresent\n'), [])

    def test_scene_files_get_it_from_museum_scenarios(self):
        import museum_scenarios
        self.assertIs(museum_scenarios.AnyOf, AnyOf)

    def test_the_spec_comparison_against_main_sees_the_same_regex_alternatives(self):
        spec = smoke_museum.smoke_spec(dict(expect=[self.ending], forbid=[], ticks=5))
        main = dict(spec, expect=json.loads(json.dumps([self.ending])))
        self.assertEqual(spec['expect'], [list(self.ending)])
        self.assertEqual(smoke_museum.smoke_differences(spec, main), [])
        self.assertTrue(smoke_museum.smoke_differences(spec, dict(main, expect=['other'])))


if __name__ == '__main__':
    unittest.main()
