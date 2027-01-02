# Runner-only life-area behaviour marks (smoke['life']) for scenes whose strict smoke `expect` cannot be
# generalized automatically (DENSE-only [status] lines, wrong emitters, museum-stage items/routes/reasons,
# roost setup steps, obsolete legacy claims, or client-only rendering). Smoke `expect` itself is never touched.

_BY_ID = {s.id: s for s in S}


def _life(sid, value):
    scene = _BY_ID[sid]
    assert scene.smoke is not None, sid
    scene.smoke['life'] = value


# Client-only visual deformation (WallClearance runs only in YukkuriRenderer); headless life runs emit no event.
_life('wall_tuck', '纯客户端渲染变形（WallClearance，无服务端日志事件）')

# DENSE-only [status] aquatic.stick_in_braid replaced by real server grip handover line ([body] held moved ... to=GRIP / kit place -> GRIP).
_life('sail', dict(
    scope='actor', window=12000,
    steps=[
        r'\[intent\][^\n]* start id=set_out\b',
        r'\[hat\][^\n]* placed [^\n]*water=true kit=minecraft:stick\b',
        r'\[body\][^\n]* mount [^\n]*cause=hop_contact\b',
        r'\[intent\][^\n]* end id=set_out result=DONE\b',
        r'\[(?:body|headwear)\][^\n]* (?:held moved from=\S+ to=GRIP item=minecraft:stick\b|kit place \S+ -> GRIP\b)',
        r'\[intent\][^\n]* end id=come_ashore result=DONE\b',
        r'\[intent\][^\n]* start id=cruise\b',
    ],
))

# Real wild fetches run via SetOut/launch ashore into worn_hat (afloat=false, stowed_in=worn_hat) as well as afloat Provision.
_life('afloat_stick', dict(
    scope='episode', window=3600,
    steps=[
        r'\[intent\][^\n]* start id=(?:fetch_stick|launch)\b',
        r'\[aquatic\][^\n]* stick target chosen [^\n]*afloat=(?:true|false)\b',
        r'\[aquatic\][^\n]* stick taken [^\n]*stowed_in=(?:hat|worn_hat)\b',
    ],
))

# Adults log place=cabin; young log place=brim.
_life('boat_toilet', dict(
    scope='episode', window=2400,
    steps=[
        r'\[aquatic\][^\n]* boat_toilet turn [^\n]*place=(?:brim|cabin)\b',
        r'\[aquatic\][^\n]* boat_toilet dropped [^\n]*place=(?:brim|cabin)\b',
        r'\[needs\][^\n]* relieved source=boat\b',
    ],
))

# Natural boat dance completes with reason=done as well as museum reason=loosened.
_life('rump_dance_boat', dict(
    scope='episode', window=2400,
    steps=[
        r'\[daily\][^\n]* seated dance begun ',
        r'\[aquatic\][^\n]* boat_dance end [^\n]*result=DONE reason=(?:done|loosened)\b',
    ],
))

# Wild first voyages launch from bank or none as well as brim.
_life('first_voyage_brim', dict(
    scope='episode', window=4800,
    steps=[
        r'\[aquatic\][^\n]* first_voyage start [^\n]*from=(?:parent_hat|bank|brim)\b',
        r'\[aquatic\][^\n]* first_voyage success [^\n]*route=(?:brim|bank|none)\b',
    ],
))

# Replace DENSE-only [status] come_ashore:70(weather=70) with the real come_ashore intent and rain reaction.
_life('rain_ashore', dict(
    scope='episode', window=2400,
    steps=[
        r'\[intent\][^\n]* start id=come_ashore\b',
        r'\[intent\][^\n]* end id=come_ashore result=DONE\b',
        r'\[aquatic\][^\n]* rain reaction [^\n]*line=rain_run [^\n]*wetness=[1-9]\d* [^\n]*reason=ashore\b',
    ],
))

# Real hat recoveries run via resolve_own_hat / fetch_hat rather than loose accessory retrieval.
_life('rain_hat_fetch', dict(
    scope='episode', window=6000,
    steps=[
        r'\[(?:forage|aquatic)\][^\n]* drive evaluated [^\n]*to=(?:aquatic:resolve_own_hat|forage:fetch_hat)\b',
        r'\[intent\][^\n]* end id=resolve_own_hat result=DONE\b',
        r'\bevent=hat_recovered\b',
    ],
))

# Drop DENSE-only [choreo] beat id=live_birth and museum birth=[1-9] suffix; keep full shore-return birth arc.
_life('birth_boat_missed', dict(
    scope='episode', window=12000,
    steps=[
        r'\[aquatic\][^\n]* birth shore return brood=\S+ remaining=\d+',
        r'\[intent\][^\n]* start id=come_ashore\b',
        r'\[family\][^\n]* (?:feed source selected|delivery complete)\b',
        r'\[family\][^\n]* birth landed [^\n]*outcome=(?:HAT|GROUND|NEST|CUSHION)\b',
    ],
))

# Replace DENSE-only [status] behavior.expression with light-mode [emotion] course begun kind=terror.
_life('thunder_captain', dict(
    scope='episode', window=2400,
    steps=[
        r'\[weather\][^\n]* thunder clap heard [^\n]*distance=\d+ via=(?:HEARD|SAW)\b',
        r'\[emotion\][^\n]* course begun kind=terror\b',
    ],
))

# A leak has no face of its own; what it makes of it afterwards is the reaction.
_life('excited_leak', dict(
    scope='episode', window=6000,
    steps=[
        r'\[leak\][^\n]* stage=(?:baby|juvenile|adult) [^\n]*stimulus=drop result=(?:flow|dry)\b',
        r'\[needs\][^\n]* puddle placed\b',
        r'\[leak\][^\n]*self_reaction style=',
    ],
))

# Wild pit slaves eat droppings outside the pit (in_pit=false) as well as returning into it.
_life('settle_pit_slave', dict(
    scope='actor', window=24000,
    steps=[
        r'\[settlement\][^\n]* pit slave (?:eats droppings|back in pit)\b',
        r'\[mind\][^\n]* stage calm -> uneasy\b',
    ],
))

# Two distinct homes chosen in the same run (replaces museum BlockPos coordinates).
_life('settle_mixed_dens', dict(
    scope='run', window=24000, distinct_actors=True,
    distinct_group=r'home=(BlockPos\{[^}]+\})',
    steps=[
        r'\[habitat\][^\n]* home chosen [^\n]*home=BlockPos\{x=-?\d+, y=-?\d+, z=-?\d+\}',
        r'\[habitat\][^\n]* home chosen [^\n]*home=BlockPos\{x=-?\d+, y=-?\d+, z=-?\d+\}',
    ],
))

# Real bed disputes log nest dispute peer=... response=declare / yield instead of museum approaching unclaimed bed.
_bed_dispute = dict(
    scope='episode', window=6000,
    steps=[
        r'\[home-claim\][^\n]* nest dispute peer=[0-9a-f-]{36} [^\n]*response=declare\b',
        r'\[home-claim\][^\n]* nest dispute peer=[0-9a-f-]{36} [^\n]*response=yield\b',
    ],
)
_life('single_bed_contest', _bed_dispute)
_life('bed_contest_even', _bed_dispute)

# Generalize food item and snatch/share outcome; keep both branches (transfer + refuse-leave).
_life('choice_snatch', dict(
    scope='run', window=24000,
    steps=[
        r'\[badge\][^\n]* beg transfer [^\n]*result=(?:snatched|shared) received=\S+',
        r'\[badge\][^\n]* beg refusal [^\n]*response=LEAVE\b',
    ],
))

# Any treasure item and species (replaces amethyst_shard + marisa).
_life('marisa_explore', dict(
    scope='actor', window=12000,
    steps=[
        r'\[treasure\][^\n]* picked up [^\n]*remaining=\d+ holder=mouth',
        r'\[treasure\][^\n]* stored item=\S+ count=\d+ held=\d+',
    ],
))

# Any food item and hesitation ticks (replaces minecraft:apple and ticks=[7-9]\d).
_life('stray_strange_food', dict(
    scope='episode', window=12000,
    steps=[
        r'\[meal\][^\n]* strange_food_pause item=\S+ ticks=\d+ ',
        r'\[meal\][^\n]* swallowed item=\S+',
        r'\[social\][^\n]* contest verdict prize=food\b',
    ],
))

# Drop paper and junk_headwear (not stocked in life_park bins); keep food pickup, ram, tip, and give-up.
_life('stray_rubbish', dict(
    scope='episode', window=24000,
    steps=[
        r'\[forage\][^\n]* garbage pickup item=\S+ [^\n]*food=true',
        r'\[meal\][^\n]* swallowed item=',
        r'\[forage\][^\n]* garbage ram [^\n]*tipped=false',
        r'\[forage\][^\n]* garbage ram [^\n]*tipped=true',
        r'\[forage\][^\n]* garbage gave_up [^\n]*reason=too_heavy',
    ],
))

# Wild grain tasting: require the same actor to receive budget grain and emit a picky complaint.
_life('graze', dict(
    scope='actor', window=24000,
    steps=[
        r'\[meal\][^\n]* received item=mcyukkuri:oil_grain_budget\b',
        r'\[speech\][^\n]* line event=food_complain\b',
    ],
))

# Remove pinned response=protect_child_worry on the same actor; link parent diversion and predator chase.
_life('sacrifice', dict(
    scope='episode', window=6000,
    steps=[
        r'\[grief\][^\n]* protection diverted predator=[0-9a-f-]{36} child=[0-9a-f-]{36}',
        r'\[predator\][^\n]* beat=predator_chase\b',
    ],
))

# Drop only the early roost-assignment setup line ([home] remilia assigned kind=care); keep all flight/carry beats.
_life('family_flight_hat', dict(
    scope='episode', window=6000, radius=48,
    steps=[
        r'\[family\][^\n]* carry flight choice .*gather=true',
        r'\[family\][^\n]* carry flight reaching child=\S+ distance=\d+(?:\.\d+)?',
        r'\[family\][^\n]* carry lift started hold=brim [^\n]*purpose=PROTECT\b',
        r'\[family\][^\n]* carry flight pickup ended aboard=\d\b',
        r'\[predator\][^\n]* (?:activity started; task=(?:RETURN|PERCH)\b|taunt accepted|eat pause started; reason=prey_kill\b|landing started; previous_task=(?:CHASE|DIVE))',
        r'\[family\][^\n]* carry set down started reason=reached_nest\b',
        r'\[family\][^\n]* carry put down reason=reached_nest\b',
    ],
))
_life('family_flight_home', dict(
    scope='episode', window=6000, radius=48,
    steps=[
        r'\[family\][^\n]* carry flight choice .*gather=true',
        r'\[family\][^\n]* carry flight reaching child=\S+ distance=\d+(?:\.\d+)?',
        r'\[family\][^\n]* carry pickup hold=mouth purpose=PROTECT\b',
        r'\[family\][^\n]* carry flight pickup ended aboard=[12]\b',
        r'\[predator\][^\n]* (?:activity started; task=(?:RETURN|PERCH)\b|taunt accepted|eat pause started; reason=prey_kill\b|landing started; previous_task=(?:CHASE|DIVE))',
        r'\[family\][^\n]* carry set down started reason=reached_nest\b',
        r'\[family\][^\n]* carry put down reason=reached_nest\b',
        r'\[choreo\][^\n]* beat=pickup face=\w+ line=none\b',
    ],
))
_life('family_flight_timid', dict(
    scope='episode', window=6000, radius=48,
    steps=[
        r'\[family\][^\n]* carry flight choice .*gather=true',
        r'\[family\][^\n]* carry flight reaching child=\S+ distance=\d',
        r'\[family\][^\n]* carry flight leaves child=\S+ left=1 aboard=1 attachment=\d+\b',
        r'\[family\][^\n]* carry flight pickup ended aboard=1 follow=\[[0-9a-f-]{36}\]',
        r'\[predator\][^\n]* (?:activity started; task=(?:RETURN|PERCH)\b|taunt accepted|eat pause started; reason=prey_kill\b|landing started; previous_task=(?:CHASE|DIVE))',
        r'\[family\][^\n]* carry set down started reason=reached_nest\b',
        r'\[family\][^\n]* carry put down reason=reached_nest\b',
        r'\[choreo\][^\n]* beat=abandon_look face=\w+ line=(?:protect_child_flee|protect_child_worry)\b',
    ],
))

# Collapse asymmetric alternation into clean 2-actor nuzzle rub + completion steps.
_life('nuzzle_shapes', dict(
    scope='episode', window=2400, distinct_actors=True,
    steps=[
        r'\[daily\][^\n]* session result kind=NUZZLE\b',
        r'\[daily\][^\n]* session result kind=NUZZLE\b',
        r'\[daily\][^\n]* peer rub started partner=[0-9a-f-]{36} mode=LEVEL\b',
        r'\[daily\][^\n]* peer rub started partner=[0-9a-f-]{36} mode=LEVEL\b',
    ],
))

# Allow wider pursuit radius and any predator species (remilia or flandre).
_life('pred_range', dict(
    scope='episode', window=6000, radius=64,
    steps=[
        r'\[predator\][^\n]* prey selected [^\n]* distance=[2-9]\d\.',
        r'\[predator\][^\n]* prey bite [^\n]* accepted=true',
        r'\[predator\][^\n]* prey bite [^\n]* alive=false',
        r'\[predator\][^\n]* remains feeding via=(?:eat_pause|scavenge) [^\n]* accepted=true',
        r'\[predator\][^\n]* beat=predator_chase\b',
        r'\[predator\][^\n]* beat=predator_dive\b',
        r'\[predator\][^\n]* beat=predator_feed\b',
    ],
))

# Drop obsolete legacy factory claim cleared and north-facing burial staging; keep full water-dissolving lifecycle.
_life('remains_forms', dict(
    scope='episode', window=6000,
    steps=[
        r'\[body\][^\n]* remains water stage dry -> softened;',
        r'\[body\][^\n]* remains water stage dissolving -> gone;',
    ],
))

# Keep play, rain reaction, thunder clap, thunder hide, and hide-behind without requiring 19 simultaneous museum placements.
_life('kid_boat_play', dict(
    scope='episode', window=24000,
    steps=[
        r'\[aquatic\][^\n]* play kind=(?:kid_brim_splash|kid_mimic_paddle|hat_cradle) start ',
        r'\[aquatic\][^\n]* rain reaction ',
        r'\[weather\][^\n]* thunder clap heard ',
        r'\[choreo\][^\n]* beat=thunder_hide ',
        r'\[aquatic\][^\n]* play kind=kid_hide_behind start ',
    ],
))

# Keep full attached farewell arc without requiring both attached=true and attached=false, ticks=75, and count=2/2.
_life('indep_near', dict(
    scope='episode', window=12000,
    steps=[
        r'\[independence\][^\n]* farewell started',
        r'\[independence\][^\n]* farewell exchange ',
        r'\[independence\][^\n]* see off answer ',
        r'\[independence\][^\n]* farewell rub started ',
        r'\[emotion\][^\n]* course begun kind=parting\b',
    ],
))

# Relax absent=[] and reason=danger_passed; still require predator danger seal and twig return.
_life('den_barrier_predator', dict(
    scope='episode', window=12000,
    steps=[
        r'\[home\][^\n]* den seal completed [^\n]* danger=[0-9a-f-]{36}',
        r'den barrier removed [^\n]* twig_returned=true',
    ],
))

# Wild accessories usually mend one step (e.g. damage=1 -> 0) rather than starting at damage=2 -> 1.
_life('hat_damage', dict(
    scope='actor', window=9000,
    steps=[
        r'\[headwear\][^\n]* accessory mended damage=\d+ -> \d+ where=worn\b',
    ],
))

# Longer windows for genuine multi-stage arcs (same behaviour steps as derived expect).
_life('non_yukkuri_death', dict(
    scope='episode', window=24000,
    steps=[
        r'\[mind\][^\n]* non-yukkuri onset ',
        r'\[body\][^\n]* core hurt \(non_yukkuri\)',
    ],
))
_life('pred_perch_hunt', dict(
    scope='episode', window=24000,
    steps=[
        r'\[home\][^\n]* assigned kind=care',
        r'\[meal\][^\n]* swallowed bodyFood',
    ],
))
_life('rest_aboard', dict(
    scope='actor', window=12000,
    steps=[
        r'\[intent\][^\n]* start id=come_ashore [^\n]*land_food=true\b',
        r'\[intent\][^\n]* end id=come_ashore result=EXHAUSTED\b',
        r'\[aquatic\][^\n]* rest_aboard asked\b',
        r'\[sleep\][^\n]* begin source=fatigue full=true [^\n]*carrier=true\b',
        r'\[sleep\][^\n]* end source=fatigue full=true cause=rested\b',
        r'\[intent\][^\n]* end id=come_ashore result=DONE\b',
        r'\[meal\][^\n]* swallowed item=\S+',
    ],
))
_life('need_tell', dict(
    scope='actor', window=12000,
    steps=[
        r'\[needs\][^\n]* beat=urge face=\w+ line=need_toilet',
        r'\[needs\][^\n]* beat=leak[^\n]*skin=flow\b',
        r'\[needs\][^\n]* beat=relief face=closed_smile[^\n]*skin=flow\b',
    ],
))
_life('marisa_explore_danger', dict(
    scope='episode', window=12000, radius=48,
    steps=[
        r'\[explore\][^\n]* decision=join',
        r'\[threat\][^\n]* flight away ',
        r'\[explore\][^\n]* turn reason=shaken',
        r'\[explore\][^\n]* ended reason=home [^\n]*homeward=shaken',
    ],
))
_life('convoy_night_boat', dict(
    scope='episode', window=12000, distinct_actors=True,
    steps=[
        r'\[aquatic\][^\n]* convoy choice choice=CONVOY',
        r'\[aquatic\][^\n]* night_rest asked captain=true\b',
        r'\[aquatic\][^\n]* night_rest asked captain=true\b',
    ],
))
_life('rain_huddle', dict(
    scope='episode', window=6000, radius=32,
    steps=[
        r'\[weather\][^\n]* huddle sought partner=[0-9a-f-]{36} kin=true',
        r'\[weather\][^\n]* huddle pressed partner=[0-9a-f-]{36} ',
        r'\[weather\][^\n]* sheltered alone pose=tremble',
        r'\[weather\][^\n]* thunder clap heard [^\n]*stage=HUDDLE partner=[0-9a-f-]{36}',
    ],
))
_life('bean_bow', dict(
    scope='episode', window=6000, distinct_actors=True,
    steps=[
        r'\[meal\][^\n]* pickup item=\S+ [^\n]*holder=mouth',
        r'\[meal\][^\n]* pickup item=\S+ [^\n]*holder=mouth',
        r'\[family\][^\n]* feed handed to meal child=',
    ],
))
_life('choice_nest', dict(
    scope='episode', window=6000,
    steps=[
        r'declared site=.*spoken=true',
        r'nest gave space ',
        r'nest dispute [^\n]*response=declare',
        r'nest dispute [^\n]*response=yield',
    ],
))
_life('pred_family_night', dict(
    scope='episode', window=12000, distinct_actors=True,
    steps=[
        r'\[home\][^\n]* assigned kind=care',
        r'\[home\][^\n]* assigned kind=care',
        r'\[home\][^\n]* assigned kind=care',
        r'\[home\][^\n]* assigned kind=care',
        r'\[home\][^\n]* aerie sleep facing seat=',
        r'\[home\][^\n]* aerie sleep facing seat=',
        r'\[home\][^\n]* aerie sleep facing seat=',
        r'\[home\][^\n]* aerie sleep facing seat=',
    ],
))
_life('den_family', dict(
    scope='episode', window=24000,
    steps=[
        r'\[habitat\][^\n]* home chosen',
        r'\[habitat\][^\n]* home chosen',
        r'\[forage\][^\n]* begin role=',
        r'\[emotion\][^\n]* course begun kind=grief\b',
        r'\[emotion\][^\n]* course stage kind=grief stage=easing\b',
        r'\[emotion\][^\n]* mourn focus target=(?:remains|place)[^\n]* approach=true\b',
        r'\[emotion\][^\n]* grief vow event=vow_partner_young [^\n]*spoken=true\b',
        r'\[speech\][^\n]* line event=(?:vow_to_father|vow_blame_parent) ',
        AnyOf(r'\[home-claim\][^\n]* territory warn target=[0-9a-f-]{36}\b',
              r'\[home-claim\][^\n]* territory yield target=[0-9a-f-]{36}\b'),
    ],
))

# The scene's claim is a sleeping parent woken by its hungry child at night who then feeds it: a natural night's sleep
# ends as source=life as often as an exhausted one ends as source=fatigue.
_life('night_hungry_child', dict(
    scope='actor', window=2400, ordered=True,
    steps=[
        r'\[sleep\][^\n]* end source=(?:life|fatigue)\b[^\n]*cause=child_hungry night=true\b',
        r'\[family\][^\n]* feed started child=',
    ],
))

# One young that fell in, fished out by the braid and saved: every step names the same victim. Only a parent rescues, and only
# its own young (AquaticLife.splashing).
_life('rescue_child', dict(
    scope='episode', window=2400, ordered=True, bind=True,
    steps=[
        r'\[incident\][^\n]* open id=water#[^\n]*subject=(?P<bind>[0-9a-f-]{36})',
        r'\[action\][^\n]* start id=grab [^\n]*reach=braid [^\n]*target=(?P<bind>[0-9a-f-]{36})',
        r'\[aquatic\][^\n]* rescue end result=DONE outcome=(?:rescued|set_down) faller=(?P<bind>[0-9a-f-]{36})',
    ],
))

# Either way out of the pit (the spring or the earth step), and the same body eats afterwards.
_life('egress_over', dict(
    scope='actor', window=2400, ordered=True,
    steps=[
        AnyOf(r'\[move\][^\n]* charged jump ', r'\[move\][^\n]* place earth '),
        r'\[meal\][^\n]* swallowed item=',
    ],
))

del _BY_ID, _life, _bed_dispute
