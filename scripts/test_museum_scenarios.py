"""Deliberate-break log fixtures for museum scenario verifiers; no game."""
import json
import re
import unittest

from museum_scenarios import BY_ID, FEET, S, _bank_pickup_retries, _carried_boarding, _held_pressure, _rain_motion_faults, _reimu_release_verify, _repeat_heat, _reunion_once, _uuid_text, _verify_carrion, bank_dx, current_drift, elopement_result, sel, uid, uuid_nbt
from smoke_fate import fates


PARENT = '11111111-1111-1111-1111-111111111111'
OTHER_PARENT = '22222222-2222-2222-2222-222222222222'
CHILD = 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa'
OTHER_CHILD = 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb'
PICKUP = f'[family] reimu #1 uuid={PARENT} t=1 carry pickup hold=mouth purpose=RETRIEVE child={CHILD}\n'


class PondShakeStart(unittest.TestCase):
    def test_wet_reimu_starts_in_the_last_flowing_cell_next_to_a_dry_bed(self):
        scene = next(s for s in S if s.id == 'shake_ashore')
        bank = bank_dx(0)
        self.assertIn(f'fill ~{bank - 9} ~-1 ~0 ~{bank} ~-1 ~0 minecraft:air', scene.lines)
        for level in range(1, 8):
            self.assertIn(f'setblock ~{bank + 1 - level} ~-1 ~0 minecraft:water[level={level}]', scene.lines)
        summon = next(line for line in scene.late if line.startswith('summon mcyukkuri:reimu '))  # after the start hold, so the current cannot carry it out unseen
        feet_x = float(summon.split()[2][1:])
        self.assertGreater(feet_x, bank - 6)
        self.assertLess(feet_x + .75 / 2, bank - 6 + 1)
        self.assertEqual(summon.split()[3:5], ['~-1', '~0.5'])
        self.assertIn(f'yukkuri status set {sel("a")} needs.wetness 32', scene.late)


class WindGapStart(unittest.TestCase):
    def test_control_gap_and_spawn_are_outside_the_collectors_paper_search(self):
        scene = next(s for s in S if s.id == 'stray_wind')

        def spawn_column(kind, name):
            line = next(line for line in scene.lines if line.startswith(f'summon {kind} ') and f'scn_{name}"' in line)
            return int(float(line.split()[2][1:]) // 1)

        collector = spawn_column('mcyukkuri:reimu', 'wind_stray')
        control = spawn_column('mcyukkuri:reimu', 'wind_plain')
        paper = spawn_column('minecraft:item', 'wind_paper')
        search = 16  # FoundShelter's eight-block search doubles for a post-baby child.
        self.assertEqual(collector, paper)
        self.assertGreater(abs(control - paper), search + 1)  # The drop's bounding box can cross a cell edge.
        for column in (collector, control):
            self.assertIn(f'setblock ~{column} ~1 ~-1 minecraft:spruce_planks', scene.lines)
        self.assertIn((320, f'setblock ~{collector} ~ ~ minecraft:campfire[lit=true]'), scene.smoke['commands'])
        line = f'[habitat] reimu uuid={_uuid_text(scene.id, "wind_plain")} t=1 wind cover paper approach'
        self.assertTrue(any(re.search(pattern, line) for pattern in scene.smoke['forbid']))


class PondBankPickup(unittest.TestCase):
    def test_keeper_must_reach_her_hull_with_the_same_child_still_held(self):
        approach = f'[aquatic] marisa uuid={PARENT} t=2 boarding from bank child={CHILD} hat=hat1\n'
        contact = f'[body] marisa uuid={PARENT} t=3 mount host=hat1 cause=hop_contact\n'
        release = f'[body] marisa uuid={CHILD} t=4 dismount at=bank\n'
        self.assertIsNone(_carried_boarding(approach + contact + release, PARENT))
        for missed in (contact + approach, approach + release + contact, approach + contact.replace('hat1', 'hat2'),
                       approach + contact.replace(PARENT, OTHER_PARENT)):
            self.assertIn(CHILD, _carried_boarding(missed, PARENT))
        # no boarding attempt of her own at all: the premise never happened, which is not a pass
        for silent in ('', approach.replace(PARENT, OTHER_PARENT) + contact):
            self.assertIn('not exercised', _carried_boarding(silent, PARENT))

    def test_a_second_lift_needs_a_real_approach_to_the_hull(self):
        lift = f'[action] marisa uuid={PARENT} t=12616 end id=grab outcome=DONE detail=mounted target={CHILD}\n'
        blocked = f'[intent] marisa uuid={PARENT} t=12617 end id=set_out result=EXHAUSTED reasons=[TOO_FAR:0]\n'
        walk = f'[action] marisa uuid={PARENT} t=12700 start id=walk owner=drive:aquatic\n'
        self.assertIsNone(_bank_pickup_retries(lift + blocked))
        self.assertIn(CHILD, _bank_pickup_retries((lift + blocked) * 2))
        self.assertIsNone(_bank_pickup_retries(lift + blocked + lift + walk + blocked))


class AfloatFamilyAshoreReunion(unittest.TestCase):
    def test_the_missing_child_is_settled_reunited_exactly_once(self):
        def settled(how):
            return (f'[family] marisa uuid={_uuid_text("afloat_family_ashore", "a")} t=12500 '
                    f'headcount settled child={_uuid_text("afloat_family_ashore", "c1")} how={how}\n')
        self.assertIsNone(_reunion_once(settled('answered') + settled('reunited')))
        self.assertIn('found 2', _reunion_once(settled('reunited') + settled('reunited')))
        self.assertIn('found 0', _reunion_once(settled('answered')))


class PondCurrentBanks(unittest.TestCase):
    def test_both_shoal_banks_rise_away_from_the_three_wide_current(self):
        scene = next(s for s in S if s.id == 'hat_current')
        bank = bank_dx(0)
        for z in (-1, 0, 1):
            self.assertIn(f'setblock ~{bank} ~-1 ~{z} minecraft:water', scene.lines)
        for z, facing in ((-2, 'north'), (2, 'south')):
            self.assertIn(f'fill ~{bank + 2} ~-1 ~{z} ~{bank + 9} ~-1 ~{z} minecraft:cobblestone_stairs[facing={facing}]', scene.lines)

    def test_immersion_hits_to_the_shed_child_stay_between_the_shed_and_its_first_tread(self):
        def entry(category, actor, tick, message):
            return f'[{category}] marisa #1 uuid={actor} t={tick} dim=minecraft:overworld pos=0, 64, 0 {message}\n'

        start = ('[hat] hat travel at=(0,0,0)\n[hat] hat travel at=(4,0,0)\n'
                 + entry('hat', CHILD, 1, 'scenario place hat=hat place=HEAD')
                 + f'[hat] hat left rider={PARENT}\n'
                 + entry('body', PARENT, 2, f'dismount cause=grounded passengers=[{CHILD}]'))
        shed = entry('family', PARENT, 3, f'head rider shed child={CHILD} cause=carrier_eyes_under')
        hit = entry('water', CHILD, 4, 'damage cause=drown health=10.0 -> 9.0 loss=1.0')
        captain_dry = entry('water', PARENT, 5, 'escape done at=(0,0,0) support=stand=(0,0,0)')
        finish = captain_dry + captain_dry.replace(PARENT, CHILD)
        self.assertIsNone(current_drift(start + shed + hit + finish))
        self.assertIsNone(current_drift(start + shed + hit * 2 + finish))
        self.assertIsNotNone(current_drift(start + hit + shed + finish))
        self.assertIsNotNone(current_drift(start + shed + finish + hit))
        self.assertIsNotNone(current_drift(start + shed + hit + captain_dry))
        scene = next(s for s in S if s.id == 'hat_current')
        self.assertEqual([], fates(start + shed + hit + finish, scene.smoke['allow_fate']))
        self.assertTrue(fates(start + shed + hit.replace(CHILD, PARENT) + finish, scene.smoke['allow_fate']))


def event(tick, message, parent=PARENT):
    return f'[family] reimu #1 uuid={parent} t={tick} dim=minecraft:overworld pos=0,64,0 carry {message}\n'


def lower(tick, child=CHILD, parent=PARENT):
    return event(tick, f'lowering hold=mouth child={child} from=(0,1,0) ticks=26 clip=', parent)


def release(tick, child=CHILD, parent=PARENT):
    return event(tick, f'put down reason=arrived_home hold=mouth cause=release purpose=RETRIEVE child={child} at=(0,0,0)', parent)


class ReimuReleaseTransactions(unittest.TestCase):
    def test_full_32_tick_clip_is_accepted(self):
        self.assertIsNone(_reimu_release_verify(PICKUP + lower(100) + release(132)))

    def test_deliberate_31_tick_release_is_rejected(self):
        self.assertIn('31', _reimu_release_verify(PICKUP + lower(100) + release(131)))

    def test_deliberate_immediate_release_is_rejected(self):
        self.assertIn('before her clip ended', _reimu_release_verify(PICKUP + lower(100) + release(100)))

    def test_two_completed_transactions_for_same_child(self):
        self.assertIsNone(_reimu_release_verify(PICKUP + lower(100) + release(132) + lower(1000) + release(1040)))

    def test_deliberate_early_first_release_cannot_be_hidden_by_later_good_release(self):
        result = _reimu_release_verify(PICKUP + lower(100) + release(131) + lower(1000) + release(1032))
        self.assertIn('31', result)
        self.assertIn('100, 131', result)

    def test_deliberate_early_second_release_is_rejected(self):
        result = _reimu_release_verify(PICKUP + lower(100) + release(132) + lower(1000) + release(1031))
        self.assertIn('1000, 1031', result)

    def test_carry_home_18_completed_release_then_window_end_lowering(self):
        self.assertIsNone(_reimu_release_verify(PICKUP + lower(106692) + release(106724) + lower(109944)))

    def test_interleaved_children_keep_their_own_transaction(self):
        log = PICKUP + lower(100) + lower(110, OTHER_CHILD) + release(142, OTHER_CHILD) + release(144)
        self.assertIsNone(_reimu_release_verify(log))

    def test_deliberate_cross_parent_pair_is_rejected(self):
        result = _reimu_release_verify(PICKUP + lower(100) + release(132, parent=OTHER_PARENT))
        self.assertIn('without its own lowering', result)

    def test_deliberate_cross_child_pair_is_rejected(self):
        result = _reimu_release_verify(PICKUP + lower(100) + release(132, OTHER_CHILD))
        self.assertIn('without its own lowering', result)

    def test_only_unfinished_lowering_does_not_prove_release(self):
        self.assertIn('expected a Reimu mouth release', _reimu_release_verify(PICKUP + lower(100)))

    def test_restart_after_interruption_uses_the_restarted_clip(self):
        self.assertIsNone(_reimu_release_verify(PICKUP + lower(10) + lower(100) + release(132)))

    def test_non_reimu_scene_is_outside_this_check(self):
        self.assertIsNone(_reimu_release_verify(''))


class PressureEpisodes(unittest.TestCase):
    actor = _uuid_text('pentup_heat', 'restless')

    def heat(self, tick, phase, pressure):
        return f'[agitation] reimu #1 uuid={self.actor} t={tick} dim=overworld pos=0 phase={phase} energy=80 pentUp={pressure}\n'

    def test_only_the_same_adult_reopens_after_a_full_unmet_period_and_cooldown(self):
        first = self.heat(200, 'IDLE -> HEAT', 55.45)
        unmet = self.heat(1400, 'HEAT -> HEAT_UNMET', 58)
        later = self.heat(25600, 'IDLE -> HEAT', 92)
        self.assertIsNone(_repeat_heat(first + unmet + later))
        for broken in (first + later, first + unmet, first + unmet + later.replace(self.actor, 'other'),
                       first + unmet + later.replace('25600', '25399'), first + unmet.replace('1400', '1000') + later,
                       first + unmet + later.replace('92', '46'), first.replace('55.45', '55.1') + unmet + later):
            self.assertIsNotNone(_repeat_heat(broken))

    def test_an_actual_hold_must_raise_pressure(self):
        held = 'pressure reason=HOLD pentUp=80.25 -> 82.25\n'
        self.assertIsNone(_held_pressure(held))
        self.assertIsNotNone(_held_pressure(held.replace('HOLD', 'WAIT')))
        self.assertIsNotNone(_held_pressure(held + held.replace('82.25', '80.25')))


class ElopementScenes(unittest.TestCase):
    def test_pair_history_and_affinity_are_start_conditions(self):
        for sid, pet_bond, wild_bond, boldness, visits in [('elope', 30, 8, 20, 0), ('elope_leave', 20, 20, 95, 2)]:
            scene = next(s for s in S if s.id == sid)
            pet = next(l for l in scene.lines if l.startswith('summon mcyukkuri:reimu '))
            if visits:
                partner = uuid_nbt(uid(sid, 'wild'))
                self.assertIn('Conscience:{Trysts:[{Partner:' + partner + ',Returns:2}]}', pet)
                self.assertIn('UUID:' + partner, next(l for l in scene.lines if l.startswith('summon mcyukkuri:marisa ')))
            else:
                self.assertNotIn('Trysts:', pet)
            self.assertIn(f'Innate:[I;55,70,{boldness},5,5]', pet)
            self.assertIn(f'yukkuri status relate {sel("pet")} {sel("wild")} {pet_bond}', scene.lines)
            self.assertIn(f'yukkuri status relate {sel("wild")} {sel("pet")} {wild_bond}', scene.lines)

    def meeting(self, sid, visits, chance):
        p, w = (_uuid_text(sid, role) for role in ('pet', 'wild'))
        return '\n'.join([
            f'[rules] uuid={w} t=50 dim=x tryst approach pet={p} from=(15, 0, 0) edge=(10, 0, 0)',
            f'[rules] uuid={w} t=100 dim=x tryst call pet={p} at=(10, 0, 0) yard=(0, 0, 0) spoke=true',
            f'[rules] uuid={p} t=150 dim=x breach rule=no_leaving_yard watched=false owner=player',
            f'[rules] uuid={p} t=170 dim=x tryst met partner={w} petAt=(9, 0, 0) wildAt=(10, 0, 0)',
            f'[rules] uuid={p} t=250 dim=x departure opportunity partner={w} visits={visits} chance={chance} '
            'roll=0.2 pressure=100.0 neglect=85 attachment=5 obedience=0 selfControl=5 bond=20 ownerTrust=0']) + '\n'

    def test_first_tryst_needs_a_real_return(self):
        p, w = (_uuid_text('elope', role) for role in ('pet', 'wild'))
        log = self.meeting('elope', 0, 0) + f'[rules] uuid={p} t=340 dim=x tryst returned partner={w} visits=1 bond=26 petAt=(2, 0, 0) yard=(0, 0, 0)'
        self.assertIsNone(elopement_result(log, 'elope', 0))
        for broken in (log.replace('tryst approach', 'wander'), log.replace('spoke=true', 'spoke=false'),
                       log.replace('watched=false', 'watched=true'), log.replace('t=250', 't=171'),
                       log.replace('petAt=(9', 'petAt=(7'), log.replace('petAt=(2', 'petAt=(7'),
                       log.replace('visits=1', 'visits=2'), log.replace('tryst returned', 'returning')):
            self.assertIsNotNone(elopement_result(broken, 'elope', 0))

    def test_saved_pair_must_leave_together_and_keep_its_token(self):
        sid = 'elope_leave'
        p, w = (_uuid_text(sid, role) for role in ('pet', 'wild'))
        pull = .8775 * 20 / 30
        log = (f'[badge] uuid={p} t=2 dim=x issued grade=NONE -> BRONZE serial=token-12\n'
               + self.meeting(sid, 2, pull*pull*(3-2*pull)) + '\n'.join([
                   f'[rules] uuid={p} t=250 dim=x departure started partner={w} from=(9, 0, 0) to=(26, 0, 0) yard=(0, 0, 0)',
                   f'[rules] uuid={p} t=500 dim=x departure ended reason=arrived partner={w} petAt=(26, 0, 0) wildAt=(28, 0, 0)',
                   f'[custody] uuid={p} t=500 dim=x changed from=pet to=wild_family cause=eloped',
                   f'[badge] uuid={p} t=500 dim=x disqualified cause=eloped',
                   f'[rules] uuid={p} t=500 dim=x eloped partner={w} wildAt=(28, 0, 0) identity=wild_family token=BRONZE serial=token-12']))
        self.assertIsNone(elopement_result(log, sid, 2))
        release = next(l for l in log.splitlines() if '[custody]' in l)
        for broken in (log.replace('visits=2', 'visits=0'), log.replace('roll=0.2', 'roll=0.99'),
                       log.replace('petAt=(26', 'petAt=(24'), log.replace('wildAt=(28, 0', 'wildAt=(28, 5'),
                       log.replace('tryst met', 'approaching'), log.replace(f'partner={w}', f'partner={p}', 1),
                       log.replace(release, ''), log + '\n' + release, log.replace('disqualified cause=eloped', ''),
                       log.replace('token=BRONZE serial=token-12', 'token=BRONZE serial=token-13')):
            self.assertIsNotNone(elopement_result(broken, sid, 2))


class ShopKinRoom(unittest.TestCase):
    def test_requires_both_littermates_to_claim_and_sleep_inside_adjacent_beds(self):
        scene = next(s for s in S if s.id == 'shop_kin_room')
        verify = scene.smoke['verify']
        actors = {'kin_bold': CHILD, 'kin_timid': OTHER_CHILD}
        trace = ['[trace] ' + json.dumps(dict(k='geo', u=actor, tags=[f'scn_{name}']))
                 for name, actor in actors.items()]
        litter = ''.join(f'[family] reimu #1 uuid={actor} t=1 wholesale litter mother=m father=f\n'
                         for actor in actors.values())
        x, z = BY_ID['shop'].anchor
        claim = (f'[home] reimu #1 uuid={CHILD} t=2 assigned kind=care old=null '
                 f'home=ResourceKey[minecraft:dimension / minecraft:overworld] BlockPos{{x={x + 10}, y={FEET + 2}, z={z - 2}}}\n')
        dish_claim = (f'[meal] reimu #1 uuid={CHILD} t=3 dish claimed supply=waterer kind=water '
                      f'peer={OTHER_CHILD} accepted=true\n')
        bold_drink = (f'[needs] reimu #1 uuid={CHILD} t=3 drink source=waterer kind=waterer '
                      'water=2 -> 1 dryness=55.0 -> 25.0\n')
        guard = (f'[meal] reimu #1 uuid={CHILD} t=4 supply guarded supply=waterer kind=water '
                 f'guard={CHILD} approacher={OTHER_CHILD} reason=harsh\n')
        drink = (f'[needs] reimu #2 uuid={OTHER_CHILD} t=5 drink source=waterer kind=waterer '
                 'water=1 -> 0 dryness=55.0 -> 25.0\n')
        second = claim.replace(CHILD, OTHER_CHILD).replace(f'x={x + 10}', f'x={x + 9}').replace(f'z={z - 2}', f'z={z - 3}')
        pair = claim + second
        def feeding(actor):
            prefix = f'[meal] reimu #1 uuid={actor} t=6 dim=minecraft:overworld '
            item = 'item=mcyukkuri:oil_grain_regular count=1 '
            return (prefix + f'pickup {item}source=BlockPos{{x={x + 12}, y={FEET + 2}, z={z - 1}}} holder=mouth\n'
                    + prefix + f'swallowed {item}nutrition=35.0 -> 55.0\n')

        bold_meal, timid_meal = feeding(CHILD), feeding(OTHER_CHILD)
        water = litter + pair + dish_claim + bold_drink + guard + drink
        log = water + bold_meal + timid_meal
        bed = [x + 10, FEET + 2, z - 2]

        def sleeping(actor, offset, nest='INSIDE_SUPPORTED'):
            home = bed if actor == CHILD else [x + 9, FEET + 2, z - 3]
            state = dict(sleeping=True, nest=nest, home=home, p=[home[0] + offset, home[1], home[2] + offset],
                         sleepWidth=.64, sleepReach=.55)
            return ['[trace] ' + json.dumps(dict(k='st', u=actor, t=tick, st=state)) for tick in range(21)]

        bold = sleeping(CHILD, .5)
        timid = sleeping(OTHER_CHILD, .5)
        self.assertIsNone(verify(log, trace + bold + timid))
        self.assertIsNone(verify(water + timid_meal + bold_meal, trace + bold + timid))
        for wrong_meal in ('', timid_meal.splitlines(keepends=True)[0], timid_meal.replace(f'x={x + 12}', f'x={x + 11}')):
            self.assertIn('eat from the family bowl', verify(water + bold_meal + wrong_meal, trace + bold + timid))
        for wrong_claim in (claim, claim + claim.replace(CHILD, OTHER_CHILD), pair + claim.replace(CHILD, OTHER_PARENT)):
            self.assertIn('claim each adjacent bed', verify(litter + wrong_claim + guard + drink, trace + bold + timid))
        self.assertIn('one parent pair', verify(log.replace('father=f', 'father=g', 1), trace + bold + timid))
        for wrong_order in (guard, drink, drink + guard, bold_drink + guard + drink,
                            bold_drink + guard + drink + dish_claim):
            self.assertIn('claim the waterer, drink first', verify(litter + pair + wrong_order, trace + bold + timid))
        self.assertIn('outside its own bed', verify(log, trace + bold + sleeping(OTHER_CHILD, .5, 'OUTSIDE')))
        self.assertIn('asleep together', verify(log, trace + bold + timid[:19]))
        self.assertIn('overlap', verify(log, trace + bold + sleeping(OTHER_CHILD, .8)))


class RainMotionFaults(unittest.TestCase):
    """A contact shift moves a body with its own velocity at zero; the presentation keeps the standing clip for it."""

    def state(self, tick, x, vx, animation, behavior='rain_run'):
        st = dict(p=[x, 64.0, 294.5], v=[vx, -.0784, 0.0], g=True, behavior=behavior, animation=animation)
        return '[trace] ' + json.dumps(dict(k='st', u=PARENT, t=tick, st=st))

    def faults(self, rows, streak):
        return _rain_motion_faults(rows, {'second': PARENT}, streak)

    def test_a_separation_shift_is_not_a_walk_even_for_four_ticks(self):
        rows = [self.state(t, 100.0 + .035 * t, 0.0, 'idle') for t in range(5)]
        self.assertEqual(self.faults(rows, 3), ([], []))
        self.assertEqual(self.faults(rows, 1), ([], []))

    def test_the_bodys_own_walk_with_a_standing_clip_is_a_fault(self):
        rows = [self.state(t, 100.0 + .05 * t, -.1, 'idle') for t in range(5)]
        self.assertEqual([fault[:2] for fault in self.faults(rows, 3)[0]], [('second', 3), ('second', 4)])
        self.assertEqual([fault[:2] for fault in self.faults(rows, 1)[0]],
                         [('second', 1), ('second', 2), ('second', 3), ('second', 4)])

    def test_a_run_clip_on_a_standing_body_is_a_fault(self):
        rows = [self.state(t, 100.0, -.1, 'run') for t in range(5)]
        self.assertEqual(self.faults(rows, 3)[1], [('second', 3), ('second', 4)])


class CarrionG6SceneAndVerifier(unittest.TestCase):
    def _fixture(self):
        pens = (
            ('guard', 'partner_guard', 'mate_guard', 'starving_guard', (-18.0, 0.0), '1.0', 'GUARD', 'body-guard'),
            ('refuse', 'partner_refuse', 'mate_refuse', 'starving_refuse', (0.0, -20.0), '1.0', 'GUARD', 'body-refuse'),
            ('low', 'partner_low', 'mate_brief', 'starving_eat', (18.0, 0.0), '0.41', 'WITNESS', 'body-low'),
        )
        lines, trace = [], []

        def st(actor, tick, pos, anim='idle', face='neutral'):
            return '[trace] ' + json.dumps(dict(k='st', u=actor, t=tick, st=dict(p=[pos[0], 64.0, pos[1]], animation=anim, face=face)))

        for label, p_slot, m_slot, e_slot, (bx, bz), strength, mode, body_id in pens:
            p = _uuid_text('carrion', p_slot)
            m = _uuid_text('carrion', m_slot)
            e = _uuid_text('carrion', e_slot)
            trace.append(st(p, 195, (bx, bz)))
            lines.append(f'[body] reimu #1 uuid={p} t=200 dim=minecraft:overworld pos=0 death settled into remains; cause=core hurt (status) food=6.0')
            lines.append(f'[emotion] chen #2 uuid={m} t=130 dim=minecraft:overworld pos=0 course begun kind=grief strength=0.2 length=400 about=null at=null')
            lines.append(f'[emotion] chen #2 uuid={m} t=200 dim=minecraft:overworld pos=0 course renewed kind=grief strength={strength} length=900 about={p} at=0')
            if label == 'low':
                lines.append(f'[emotion] chen #2 uuid={m} t=200 dim=minecraft:overworld pos=0 bereave band=brief closeness=0.41 mag=12.0 lost={p}')
                trace.append(st(m, 210, (bx + 2.0, bz - 2.0), anim='droop', face='side_teary'))
            else:
                lines.append(f'[emotion] chen #2 uuid={m} t=240 dim=minecraft:overworld pos=0 mourn focus target=remains distance=1.5 approach=true pull=0.9 yawError=0.0')
                trace.append(st(m, 300, (bx + 1.0, bz - 1.0), anim='bereaved', face='cry'))
            lines.append(f'[cannibal] reimu #3 uuid={e} t=310 dim=minecraft:overworld pos=0 decision=carrion_accepted target={body_id} score=40.5 threshold=35.0')
            lines.append(f'[cannibal] reimu #3 uuid={e} t=390 dim=minecraft:overworld pos=0 stench_flinch body={body_id} distance=4.1 excess=0.35 desire=0.23 ticks=22 face=distaste action=shake')
            lines.append(f'[choreo] reimu #3 uuid={e} t=390 dim=minecraft:overworld pos=0 beat=carrion_stench_flinch face=distaste line=stench declared=distaste')
            lines.append(f'[cannibal] reimu #3 uuid={e} t=500 dim=minecraft:overworld pos=0 probe_attempt body={body_id} distance=1.35 excess=1.25 probeElapsed=15 biteIn=20')
            lines.append(f'[cannibal] reimu #3 uuid={e} t=500 dim=minecraft:overworld pos=0 carrion cue emitted kind=probe body={body_id} distance=1.35 witnesses=1 alerted=1')
            lines.append(f'[cannibal] chen #2 uuid={m} t=501 dim=minecraft:overworld pos=0 started mode={mode} body={body_id} prey={e} nutrition=2.0')
            if label == 'guard':
                lines.append(f'[cannibal] chen #2 uuid={m} t=540 dim=minecraft:overworld pos=0 guard ended end=driven_out why=out_of_range style=attack eater={e} body={body_id}')
            elif label == 'refuse':
                lines.append(f'[cannibal] chen #2 uuid={m} t=670 dim=minecraft:overworld pos=0 guard puff n=3 eater={e} answer=flee tearful=true eaterDistance=2.0')
                lines.append(f'[social] reimu #3 uuid={e} t=670 dim=minecraft:overworld pos=0 puff response=flee')
            else:
                lines.append(f'[cannibal] chen #2 uuid={m} t=501 dim=minecraft:overworld pos=0 guard witness eater={e} body={body_id} face=teary_frown stepBack=true stare=70')
                lines.append(f'[cannibal] reimu #3 uuid={e} t=525 dim=minecraft:overworld pos=0 body meal handed off body={body_id} offered=false rot=fresh bite=1 portions=1.0 half=null nutrition=2.0')
                trace.append(st(e, 505, (bx + 1.3, bz), anim='mouth_item_pick', face='bad_taste_small'))
                trace.append(st(e, 540, (bx + 1.3, bz), anim='eat', face='bad_taste_small'))
            lines.append(f'[cannibal] chen #2 uuid={m} t=700 dim=minecraft:overworld pos=0 stopped mode={mode} body={body_id} prey={e} elapsed=199 bites=0 last=done nutrition=2.0')
            if label != 'low':
                lines.append(f'[emotion] chen #2 uuid={m} t=710 dim=minecraft:overworld pos=0 mourn focus target=remains distance=2.0 approach=true pull=0.9 yawError=0.0')
                trace.append(st(m, 720, (bx + 1.0, bz - 1.0), anim='droop', face='teary'))

        cold = _uuid_text('carrion', 'kin_cold')
        p_low = _uuid_text('carrion', 'partner_low')
        lines.append(f'[emotion] chen #4 uuid={cold} t=200 dim=minecraft:overworld pos=0 bereave band=cold closeness=0.02 face=distaste lost={p_low}')
        lines.append(f'[cannibal] chen #4 uuid={cold} t=240 dim=minecraft:overworld pos=0 started mode=AVOID body=null prey=null nutrition=60.0')
        trace.append(st(cold, 250, (20.0, 1.0), anim='waddle', face='pursed'))
        trace.append(st(cold, 320, (23.5, 3.0), anim='idle', face='neutral'))
        return '\n'.join(lines) + '\n', trace

    def test_carrion_setup_bonds_relatives_and_peak_living(self):
        scene = next(s for s in S if s.id == 'carrion')
        initial_summons = [line for line in scene.lines if line.startswith('summon mcyukkuri:')]
        late_summons = [r for r in scene.late if not isinstance(r, str) and r.command.startswith('summon mcyukkuri:')]
        self.assertEqual(len(initial_summons), 7)
        self.assertEqual(len(late_summons), 3)
        self.assertIn(f'yukkuri scenario bond {sel("partner_low")} {sel("mate_brief")}', scene.lines)
        self.assertIn(f'yukkuri scenario relate {sel("partner_low")} {sel("mate_brief")} -20', scene.lines)
        self.assertIn(f'yukkuri scenario relate {sel("partner_low")} {sel("kin_cold")} -10', scene.lines)
        mother = 'Mother:' + uuid_nbt(uid('carrion', 'low_mother'))
        partner_low = next(line for line in initial_summons if 'scn_partner_low' in line)
        kin_cold = next(line for line in initial_summons if 'scn_kin_cold' in line)
        self.assertIn(mother, partner_low)
        self.assertIn(mother, kin_cold)

    def test_carrion_verifier_accepts_honest_g6_run(self):
        scene = next(s for s in S if s.id == 'carrion')
        log, trace = self._fixture()
        self.assertIsNone(_verify_carrion(log, trace))
        for pattern in scene.smoke['expect']:
            self.assertRegex(log, pattern)
        for pattern in scene.smoke['forbid']:
            self.assertNotRegex(log, pattern)

    def test_carrion_verifier_rejects_foreknowledge(self):
        log, trace = self._fixture()
        mate_guard = _uuid_text('carrion', 'mate_guard')
        mate_brief = _uuid_text('carrion', 'mate_brief')
        eater_guard = _uuid_text('carrion', 'starving_guard')
        self.assertIn('foreknowledge', _verify_carrion(
            log.replace(f'uuid={mate_guard} t=501 dim=minecraft:overworld pos=0 started mode=GUARD',
                        f'uuid={mate_guard} t=499 dim=minecraft:overworld pos=0 started mode=GUARD'), trace))
        self.assertIn('foreknowledge', _verify_carrion(
            log.replace(f'uuid={mate_brief} t=501 dim=minecraft:overworld pos=0 started mode=WITNESS',
                        f'uuid={mate_brief} t=450 dim=minecraft:overworld pos=0 started mode=WITNESS'), trace))
        self.assertIn('> 2.2', _verify_carrion(
            log.replace(f'uuid={eater_guard} t=500 dim=minecraft:overworld pos=0 probe_attempt body=body-guard distance=1.35',
                        f'uuid={eater_guard} t=500 dim=minecraft:overworld pos=0 probe_attempt body=body-guard distance=4.15'), trace))
        self.assertIn('foreknowledge', _verify_carrion(
            log.replace(f'uuid={eater_guard} t=500 dim=minecraft:overworld pos=0 carrion cue emitted',
                        f'uuid={eater_guard} t=505 dim=minecraft:overworld pos=0 carrion cue emitted'), trace))

    def test_carrion_verifier_rejects_missing_stench_or_happy_eat(self):
        log, trace = self._fixture()
        eater_eat = _uuid_text('carrion', 'starving_eat')
        no_flinch = '\n'.join(l for l in log.splitlines() if not (eater_eat in l and 'stench_flinch' in l)) + '\n'
        self.assertIn('stench_flinch', _verify_carrion(no_flinch, trace))
        happy_trace = [line.replace('"bad_taste_small"', '"happy"') if eater_eat in line else line for line in trace]
        self.assertIn('happy', _verify_carrion(log, happy_trace))

    def test_carrion_verifier_rejects_wrong_mourning_tiers(self):
        log, trace = self._fixture()
        mate_brief = _uuid_text('carrion', 'mate_brief')
        mate_guard = _uuid_text('carrion', 'mate_guard')
        kin_cold = _uuid_text('carrion', 'kin_cold')
        self.assertIn('>= 0.55', _verify_carrion(
            log.replace(f'uuid={mate_brief} t=200 dim=minecraft:overworld pos=0 course renewed kind=grief strength=0.41',
                        f'uuid={mate_brief} t=200 dim=minecraft:overworld pos=0 course renewed kind=grief strength=0.75'), trace))
        self.assertIn('< 0.55', _verify_carrion(
            log.replace(f'uuid={mate_guard} t=200 dim=minecraft:overworld pos=0 course renewed kind=grief strength=1.0',
                        f'uuid={mate_guard} t=200 dim=minecraft:overworld pos=0 course renewed kind=grief strength=0.40'), trace))
        bereaved_brief = [line.replace('"droop"', '"bereaved"') if mate_brief in line else line for line in trace]
        self.assertIn('bereaved', _verify_carrion(log, bereaved_brief))
        self.assertIn('grief course', _verify_carrion(
            log + f'[emotion] chen #4 uuid={kin_cold} t=205 dim=minecraft:overworld pos=0 course begun kind=grief strength=0.1\n', trace))
        near_cold = [line.replace('23.5, 64.0, 3.0', '19.5, 64.0, 1.0') if kin_cold in line else line for line in trace]
        self.assertIn('< 4.0', _verify_carrion(log, near_cold))


if __name__ == '__main__':
    unittest.main(verbosity=2)
