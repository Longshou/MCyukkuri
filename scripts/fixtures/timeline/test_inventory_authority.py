"""R colony_migrate_babies-36: leaf display hides habitat grass for 401 ticks.

F controls retain actual loss detection; historical priority displays cannot
establish conservation. The mouth collision and lifecycle checks remain usable.
"""
import copy
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
import smoke_checks as checks
import timeline
from cases import record, state, log


class InventoryAuthority(unittest.TestCase):
    def test_finding_and_storing_one_shard(self):
        shard = {'item': 'minecraft:amethyst_shard', 'n': 1}
        for count in (1, 0, 2):
            rows = [state(0, hold={'mouth': [shard]}), state(1, hold={'treasure': [shard] * count})]
            failures = [f['items'] for f in checks.ledger([], timeline.states(rows)) if f['verdict'] == 'fail']
            self.assertEqual(failures, [] if count == 1 else [{shard['item']: count - 1}])

    def test_one_leaf_store_can_contain_several_stacks(self):
        leaves = [{'item': 'minecraft:oak_leaves', 'n': 1}, {'item': 'minecraft:birch_leaves', 'n': 2}]
        rows = [state(t, hold={'mouth': [copy.deepcopy(leaves)]}) for t in (0, 1)]
        self.assertFalse(checks.ledger([], timeline.states(rows)))
        rows[1]['st']['hold']['mouth'][0][0]['n'] = 0
        self.assertTrue(any(f['verdict'] == 'fail' for f in checks.ledger([], timeline.states(rows))))

    def test_leaf_priority_is_not_a_resource_transfer(self):
        grass = {'item': 'minecraft:short_grass', 'n': 1}
        leaf = {'item': 'minecraft:oak_leaves', 'n': 1}
        receipt = record('ev', 1, cat='family', msg='leaf swaddle leaf harvested item=minecraft:oak_leaves')
        clean = [state(0, hold={'mouth': [grass]}),
                 state(1, hold={'mouth': [grass, leaf]}),
                 state(402, hold={'mouth': [grass, leaf]})]
        found = checks.ledger([receipt], timeline.states(clean))
        self.assertFalse(any(f['verdict'] == 'fail' for f in found))
        # Competing physical mouth stores are still visible as a separate fault.
        self.assertTrue(any(f['detail'] == 'two non-empty mouth stores' for f in found))
        lost = copy.deepcopy(clean)
        lost[1]['st']['hold']['mouth'] = [leaf]
        lost[2]['st']['hold']['mouth'] = [leaf]
        self.assertTrue(any(f['verdict'] == 'fail' and f.get('items', {}).get('minecraft:short_grass') == -1
                            for f in checks.ledger([receipt], timeline.states(lost))))
        # This is the old recorded display: grass, then leaf, then grass.
        missing = copy.deepcopy(lost)
        missing[2]['st']['hold']['mouth'] = [grass]
        for row in missing:
            del row['st']['hold']['mouthAuthority']
        found = checks.ledger([receipt], timeline.states(missing))
        self.assertTrue(any(f['verdict'] == 'no-evidence' for f in found))
        self.assertFalse(any(f['verdict'] == 'fail' for f in found))

    def test_authority_does_not_hide_missing_or_malformed_data(self):
        rows = [state(0), state(1)]
        del rows[1]['st']['hold']['mouthAuthority']
        self.assertTrue(any(f['verdict'] == 'no-evidence' for f in checks.ledger([], timeline.states(rows))))
        rows.append(state(2, hold={'mouth': [{'item': 'minecraft:apple', 'n': 1}]}))
        self.assertFalse(any(f['verdict'] == 'fail' for f in checks.ledger([], timeline.states(rows))))
        rows[1]['st']['hold']['mouthAuthority'] = True
        _, issues = timeline.parse([log(rows)])
        self.assertTrue(issues)

    # PredatorLife.takeRemains: the bite moves from the remains into the predator's mouth, and only
    # the later swallow removes it. Report fixture: sacrifice run 2 t=6776, swallowed at t=6819.
    SCAVENGED = ('remains feeding via=scavenge remains=00000000-0000-0000-0000-000000000009 accepted=true '
                 'portions=0.8000001 remaining=0.8000001 -> 0.0 nutrition=56.0')

    def scavenge_rows(self):
        bite = {'item': 'body_food:fresh', 'n': 0.8000001}
        return [state(100), state(200, hold={'mouth': [bite]}), state(300, hold={'mouth': []})]

    def test_scavenged_remains_bite_explains_the_mouth_portion(self):
        receipt = record('ev', 200, cat='predator', msg=self.SCAVENGED)
        swallow = record('ev', 300, cat='meal', msg='swallowed bodyFood portions=0.8000001 odor=30 nutrition=56.0 -> 96.0')
        self.assertFalse(any(f['verdict'] == 'fail' for f in checks.ledger([receipt, swallow], timeline.states(self.scavenge_rows()))))

    def test_mouth_portion_needs_its_scavenge_receipt(self):
        swallow = record('ev', 300, cat='meal', msg='swallowed bodyFood portions=0.8000001 odor=30 nutrition=56.0 -> 96.0')
        found = checks.ledger([swallow], timeline.states(self.scavenge_rows()))
        self.assertTrue(any(f['verdict'] == 'fail' and f['t'] == 200
                            and f.get('items') == {'body_food:fresh': 0.8000001} for f in found))
        refused = record('ev', 200, cat='predator', msg=self.SCAVENGED.replace('accepted=true', 'accepted=false'))
        self.assertTrue(any(f['verdict'] == 'fail' for f in checks.ledger([refused, swallow], timeline.states(self.scavenge_rows()))))


if __name__ == '__main__':
    unittest.main()
