"""Negative reference checks; runtime files are never changed."""
import copy
import unittest
from export_moments import read, SOURCE, validate, validate_performances


class PerformanceTest(unittest.TestCase):
    def test_broken_performances(self):
        def data():
            return copy.deepcopy(read(SOURCE))
        cases = [
            (lambda d: d['performances']['fear.cower'].__setitem__('family', 'rage'), 'unknown family'),
            (lambda d: (d['families'].__setitem__('joy', {'face': 'happy', 'default': 'fear_default'}),
                        d['performances']['fear.cower'].__setitem__('family', 'joy')), 'id outside its family'),
            (lambda d: d['performances']['fear.cower']['rows'].pop(), 'last row must be the unconditional one'),
            (lambda d: d['performances']['fear.cower']['rows'].insert(0, {'when': {'colour': 'red'}, 'row': 'fear_default'}), 'unknown fact'),
            (lambda d: d['performances']['fear.hull_rocked']['rows'][0]['when'].__setitem__('stage', 'elder'), 'unknown stage'),
            (lambda d: d['performances']['fear.hull_rocked']['rows'][0]['when'].__setitem__('witnessed', 'yes'), 'witnessed must be a boolean'),
            (lambda d: d['performances']['fear.cower']['rows'][-1].__setitem__('row', 'missing_row'), 'unknown row'),
            (lambda d: d['moments']['fear_tremble_afraid_short'].__setitem__('hold', 'TINY'), 'needs a hold tier'),
            (lambda d: d['moments']['fear_tremble_afraid_short']['steps'].append(copy.deepcopy(d['moments']['fear_tremble_afraid_short']['steps'][0])), 'must play one clip'),
        ]
        for change, message in cases:
            with self.subTest(message=message):
                doc = data()
                change(doc)
                with self.assertRaisesRegex(ValueError, message):
                    validate_performances(doc)
                print('Rejected:', message)

    def test_broken_lean(self):
        for lean, message in [
            ({}, 'empty lean'),
            ({'courage': 1}, 'unknown lean trait courage'),
            ({'boldness': 'one'}, 'lean weight must be a number'),
            ({'boldness': None}, 'lean weight must be a number')]:
            with self.subTest(lean=lean):
                doc = copy.deepcopy(read(SOURCE))
                doc['moments']['fear_tremble_afraid_short']['lean'] = lean
                with self.assertRaisesRegex(ValueError, message):
                    validate(doc)
                print('Rejected:', message)


class MomentExportTest(unittest.TestCase):
    def test_broken_rows(self):
        for key,value,message in [
            ('clip','missing_clip','unknown clip'),
            ('faces',[[0,'missing_face']],'Unselectable emitted face'),
            ('emote','missing_emote','unknown emote'),
            ('tempo',0,'invalid tempo'),
            ('intensity',float('nan'),'invalid intensity'),
            ('faces',[[.1,'neutral'],[0,'happy']],'invalid face time'),
            ('faces',[[10000,'neutral']],'invalid face time'),
            ('sound','other:noise','vanilla resource id')]:
            with self.subTest(key=key,value=value):
                data=copy.deepcopy(read(SOURCE))
                data['moments']['wet_relief']['steps'][0][key]=value
                with self.assertRaisesRegex(ValueError,message): validate(data)
                print('Rejected:',key,value)

    def test_missing_mapping(self):
        data=read(SOURCE)
        data['behaviors']['sleep']='missing_moment'
        with self.assertRaisesRegex(ValueError,'unknown moment'): validate(data)


if __name__=='__main__': unittest.main()
