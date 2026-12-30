#!/usr/bin/env python
"""The census of a long life-area run: who lived in which household over time, births, deaths with cause, homes, stores
and every stretch of standing about (steady-state check of the ecology, wp-steady-1227).

Usage:
    <py> scripts/life_census.py <scene log> [--bucket TICKS] [--idle TICKS] [--json OUT] [--quiet]

Streams one smoke log (trace rows `[trace] {...}` and GameplayLog event lines) once and keeps only small tables, so a five-day
log of several hundred MB costs little memory. `smoke_museum.py --days N` writes `<scene>-<run>.census.json` beside the run's
`checks.json` and prints `CENSUS` lines; this module is also the reader of any older log.
"""
import argparse
from collections import Counter, defaultdict
import json
import math
from pathlib import Path
import re
import sys

sys.dont_write_bytecode = True

EVENT = re.compile(r'\[(?P<cat>[\w-]+)\] (?P<who>\S+) #(?P<id>\d+) uuid=(?P<uuid>[0-9a-f-]{36}) t=(?P<t>\d+) dim=\S+ '
                   r'pos=(?P<x>-?\d+), (?P<y>-?\d+), (?P<z>-?\d+) (?P<msg>[^\n]*)')
WORLD = re.compile(r'\[(?P<cat>[\w-]+)\] t=(?P<t>\d+) dim=\S+ (?P<msg>[^\n]*)')
DEATH = re.compile(r'^death settled (?:into|without) remains; cause=(?P<cause>\S+)(?: internal=(?P<internal>\S+))?')
CORE_HURT = re.compile(r'^core hurt \((?P<cause>[^)]*)\), dying for ')
KV = re.compile(r'\b(mother|father|partner|child|prey|target|by|killer|attacker)=([0-9a-f-]{36}|null)')
LIFE_DAY = 24000
IDLE_MOVE = 1.0   # blocks within which an awake body counts as standing about
IDLE_LIMIT = 2400
# Stages that make a body a child of its household; everything else is an adult for the counts.
YOUNG = {'newborn', 'baby', 'child', 'infant'}
# Species logged by GameplayLog (matches YukkuriVariant asset ids): lets generated bodies without trace pr rows be counted.
SPECIES = {'reimu', 'marisa', 'house_reimu', 'house_marisa', 'chen', 'alice', 'patchouli', 'remilia', 'flandre', 'myon'}


def _tick_of(line):
    found = re.search(r'(?<=[ \]])t=(\d+)\b', line)
    return int(found[1]) if found else None


class Actor:
    __slots__ = ('uuid', 'species', 'stage', 'first', 'last', 'born', 'died', 'cause', 'parents', 'partner', 'home', 'nest', 'need',
                 'pos', 'idle_from', 'idle_pos', 'behavior', 'drive', 'sleeping', 'out', 'min_need', 'name', 'yukkuri', 'active')

    def __init__(self, uuid, t):
        self.uuid, self.first, self.last = uuid, t, t
        self.species = self.stage = self.name = None
        self.born = self.died = self.cause = None
        self.parents, self.partner, self.home, self.nest, self.need = set(), None, None, None, None
        self.pos = self.idle_from = self.idle_pos = None
        self.behavior = self.drive = None
        self.sleeping = False
        self.out = None
        self.min_need = None
        self.yukkuri = False
        self.active = -1


def read(path, idle_limit=IDLE_LIMIT, observer=None):
    """One pass over the log: actors, deaths, births, kills, idle stretches, rule-free tallies. Returns a dict of raw tables.
    An optional ``observer`` with ``on_trace(kind, row, actor)`` and ``on_event(cat, match, actor, line)`` (plus optional
    ``on_world(cat, match, line)`` for ``GameplayLog.world`` lines without ``uuid=``) receives records from the same pass
    without changing any census table (used by ``life_record.py``)."""
    on_world = getattr(observer, 'on_world', None) if observer is not None else None
    actors, deaths, births, meals, idles = {}, [], [], [], []
    kills, mal_events, mal_seen = [], [], set()
    end_tick = None
    start_tick = None

    def actor(uuid, t):
        found = actors.get(uuid)
        if found is None:
            found = actors[uuid] = Actor(uuid, t)
        found.last = max(found.last, t)
        if found.out is not None and found.out[1] == 'scope_exit' and t > found.out[0]:
            found.out = None
        return found

    def close_idle(a, t):
        if a.idle_from is not None and a.yukkuri and t - a.idle_from >= idle_limit:
            idles.append(dict(uuid=a.uuid, species=a.species, start=a.idle_from, ticks=t - a.idle_from, pos=a.idle_pos,
                              behavior=a.behavior, drive=a.drive, stage=a.stage,
                              silent=a.active < a.idle_from + 300))  # no event of its own after its first few seconds: most likely not ticking at all
        a.idle_from = a.idle_pos = None

    with open(path, encoding='utf-8', errors='replace') as log:
        for line in log:
            if '[trace] ' in line:
                is_census = '"k":"st"' in line or '"k":"pr"' in line or '"k":"life"' in line or '"k":"geo"' in line
                is_obs = observer is not None and (
                    '"k":"pf"' in line or '"k":"fs"' in line
                    or ('"k":"ch"' in line and '"behavior.animation"' in line)
                )
                if not is_census and not is_obs:
                    continue
                try:
                    row = json.loads(line.split('[trace] ', 1)[1])
                except ValueError:
                    continue
                kind, who, t = row.get('k'), row.get('u'), row.get('t')
                if not who or t is None:
                    continue
                if not is_census:
                    observer.on_trace(kind, row, actors.get(who))
                    continue
                if kind == 'geo':
                    a = actors.get(who)
                    if a is None:
                        continue
                    start_tick = t if start_tick is None else start_tick
                    end_tick = t if end_tick is None else max(end_tick, t)
                    a.last = max(a.last, t)
                    if a.out is not None and a.out[1] == 'scope_exit' and t > a.out[0]:
                        a.out = None
                    box = row.get('box')
                    if isinstance(box, list) and len(box) == 6:
                        a.pos = [(box[0] + box[3]) * 0.5, box[1], (box[2] + box[5]) * 0.5]
                    if observer is not None:
                        observer.on_trace(kind, row, a)
                    continue
                start_tick = t if start_tick is None else start_tick
                end_tick = t if end_tick is None else max(end_tick, t)
                a = actor(who, t)
                if kind == 'pr':
                    a.species = row.get('species') or a.species
                    a.yukkuri = True
                    a.stage = row.get('stage') or a.stage
                elif kind == 'life':
                    if row.get('in') == 'birth':
                        a.born = t
                        if row.get('parent'):
                            a.parents.add(row['parent'])
                    elif row.get('in') == 'scope_enter' and a.out is not None and a.out[1] == 'scope_exit':
                        a.out = None
                    if 'out' in row:
                        a.out = (t, row['out'])
                        close_idle(a, t)
                else:
                    st = row.get('st') or {}
                    if 'stage' in st:
                        a.stage = st['stage']
                    if isinstance(st.get('parents'), dict):
                        a.parents.update(p for p in st['parents'].values() if p)
                    if 'partner' in st:
                        a.partner = st['partner'] or a.partner
                    if 'home' in st:
                        a.home = st['home']
                    if 'nest' in st:
                        a.nest = st['nest']
                    if st.get('mal'):
                        mal_seen.add(who)
                    if isinstance(st.get('need'), dict):
                        a.need = st['need']
                        nut = a.need.get('nut')
                        if nut is not None and a.stage not in YOUNG:
                            a.min_need = nut if a.min_need is None else min(a.min_need, nut)
                    for key in ('behavior', 'sleeping'):
                        if key in st:
                            setattr(a, key, st[key])
                    if isinstance(st.get('drive'), dict):
                        a.drive = (st['drive'].get('current') or '').split('@')[0]
                    pos = st.get('p')
                    if pos:
                        a.pos = pos
                        awake_still = not a.sleeping and a.behavior != 'sleep' and a.stage not in YOUNG
                        if a.idle_from is None:
                            if awake_still:
                                a.idle_from, a.idle_pos = t, pos
                        elif not awake_still or math.hypot(pos[0] - a.idle_pos[0], pos[2] - a.idle_pos[2]) >= IDLE_MOVE:
                            close_idle(a, t)
                            if awake_still:
                                a.idle_from, a.idle_pos = t, pos
                if observer is not None:
                    observer.on_trace(kind, row, a)
                continue
            if 'uuid=' not in line:
                if on_world is not None and ' t=' in line and ' dim=' in line:
                    world = WORLD.search(line)
                    if world is not None:
                        on_world(world['cat'], world, line)
                continue
            found = EVENT.search(line)
            if found is None:
                continue
            t = int(found['t'])
            end_tick = t if end_tick is None else max(end_tick, t)
            start_tick = t if start_tick is None else start_tick
            cat, msg = found['cat'], found['msg']
            # SiteAccess placement probes never join the world and only log site_check relocations.
            if cat == 'body' and msg.startswith('relocate cause=site_check '):
                if observer is not None:
                    observer.on_event(cat, found, None, line)
                continue
            a = actor(found['uuid'], t)
            who = found['who'].lower()
            a.name = found['who']
            if who in SPECIES:
                a.yukkuri = True
                a.species = a.species or who
                a.pos = [int(found['x']), int(found['y']), int(found['z'])]
            if cat not in ('move', 'status'):
                a.active = t
            if (cat == 'habitat' and msg.startswith('home chosen ')) or (cat == 'home' and msg.startswith('assigned kind=care ')):
                hm = re.search(r'home=(?:ResourceKey\[[^\]]+\]\s+)?BlockPos\{x=(-?\d+), y=(-?\d+), z=(-?\d+)\}', msg)
                if hm:
                    a.home = [int(hm[1]), int(hm[2]), int(hm[3])]
            if cat == 'body':
                if msg.startswith('condition malnutrition '):
                    mal_events.append(dict(t=t, uuid=found['uuid'], species=found['who'], msg=msg[:160]))
                    if 'false->true' in msg:
                        mal_seen.add(found['uuid'])
                death = DEATH.match(msg) or CORE_HURT.match(msg)
                if death:
                    a.died = a.died or t
                    a.cause = a.cause or death['cause']
                    kv = dict(re.findall(r'(\w+)=(\S+)', msg))
                    deaths.append(dict(uuid=found['uuid'], species=found['who'], t=t, cause=death['cause'],
                                       internal=kv.get('internal'), stage=a.stage, pos=[int(found['x']), int(found['y']), int(found['z'])],
                                       settled=msg.startswith('death settled')))
            elif cat == 'family' and msg.startswith('born '):
                kv = dict(KV.findall(msg))
                a.born = t
                for role in ('mother', 'father'):
                    if kv.get(role) not in (None, 'null'):
                        a.parents.add(kv[role])
                births.append(dict(uuid=found['uuid'], species=found['who'], t=t, mother=kv.get('mother'), father=kv.get('father')))
            elif cat == 'family' and msg.startswith('partnership formed '):
                partner = dict(KV.findall(msg)).get('partner')
                if partner and partner != 'null':
                    a.partner = partner
            elif cat in ('predator', 'cannibal', 'hunt') and ('kill' in msg or 'meal' in msg or 'handed off' in msg or 'caught' in msg):
                kills.append(dict(t=t, cat=cat, who=found['who'], uuid=found['uuid'], msg=msg[:200]))
            elif cat == 'meal' or cat == 'forage' and ' ate ' in msg:
                meals.append(t)
            if observer is not None:
                observer.on_event(cat, found, a, line)
    for a in actors.values():
        close_idle(a, end_tick if a.out is None and a.died is None else (a.out[0] if a.out else a.died))
    return dict(actors=actors, deaths=deaths, births=births, kills=kills, idles=idles, meals=len(meals),
                mal_events=mal_events, mal_actors=sorted(mal_seen),
                start=start_tick or 0, end=end_tick or 0)


def households(actors):
    """Union-find over parent and partner links: a household is every connected family; a loner is its own."""
    parent = {}

    def find(x):
        parent.setdefault(x, x)
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    def union(a, b):
        parent[find(a)] = find(b)

    for a in actors.values():
        if not a.yukkuri:
            continue
        find(a.uuid)
        for p in a.parents:
            union(a.uuid, p)
        if a.partner:
            union(a.uuid, a.partner)
    groups = defaultdict(list)
    for u in parent:
        if u in actors and actors[u].yukkuri:
            groups[find(u)].append(u)
    ordered = sorted(groups.values(), key=lambda members: min(actors[m].first for m in members))
    return {m: f'H{i}' for i, members in enumerate(ordered, 1) for m in members}, ordered


def alive_at(a, t):
    if a.first > t:
        return False
    out_end = None if a.out is None or (a.out[1] == 'scope_exit' and a.last > a.out[0]) else a.out[0]
    end = a.died if a.died is not None else out_end
    return end is None or end > t


def build(raw, bucket=LIFE_DAY // 4):
    actors, start, end = raw['actors'], raw['start'], raw['end']
    # A body counted by the trace but never traced again after its death line is dead from that line.
    members, groups = households(actors)
    timeline = []
    t = start
    while t <= end + 1:
        living = Counter()
        by_stage = Counter()
        for a in actors.values():
            if a.yukkuri and alive_at(a, t) and a.last >= t - bucket:
                living[members[a.uuid]] += 1
                by_stage['young' if a.stage in YOUNG else 'adult'] += 1
        timeline.append(dict(t=t - start, day=round((t - start) / LIFE_DAY, 2), living=dict(sorted(living.items())),
                             total=sum(living.values()), adults=by_stage['adult'], young=by_stage['young']))
        t += bucket
    bodies = [a for a in actors.values() if a.yukkuri]
    homes = sum(1 for a in bodies if a.home and alive_at(a, end))
    nests = sum(1 for a in bodies if a.nest and alive_at(a, end))
    housed = len({json.dumps(a.home) for a in bodies if a.home and alive_at(a, end)})
    starving = [dict(uuid=a.uuid, species=a.species, min_nutrition=a.min_need) for a in bodies
                if a.min_need is not None and a.min_need <= 5]
    census = dict(
        ticks=end - start, days=round((end - start) / LIFE_DAY, 2), bucket=bucket,
        actors=sum(1 for a in actors.values() if a.yukkuri),
        households={f'H{i}': [dict(uuid=m, species=actors[m].species, stage=actors[m].stage, first=actors[m].first - start,
                                    died=None if actors[m].died is None else actors[m].died - start, cause=actors[m].cause)
                              for m in sorted(g, key=lambda m: actors[m].first)] for i, g in enumerate(groups, 1)},
        timeline=timeline, births=raw['births'], deaths=raw['deaths'], kills=raw['kills'][:200],
        homes=dict(with_home=homes, with_nest_claim=nests, distinct_homes=housed),
        idle=sorted(raw['idles'], key=lambda row: -row['ticks']), starving_low=starving, meals_logged=raw['meals'],
        malnutrition=dict(actors=len(raw['mal_actors']), onsets=sum('false->true' in e['msg'] for e in raw['mal_events']),
                          recoveries=sum('true->false' in e['msg'] for e in raw['mal_events']), events=raw['mal_events'][:50]),
    )
    return census


def table(census):
    """The text table of one census: living by household over time, then births, deaths by cause, idle stretches."""
    rows = []
    names = [h for h in sorted(census['households'], key=lambda h: int(h[1:])) if len(census['households'][h]) > 1]
    solo = [h for h in census['households'] if h not in names]
    rows.append(f'  living by household (every {census["bucket"]} ticks; day {census["days"]} in all)')
    rows.append('  day   total adult young  solo ' + ' '.join(f'{h:>4}' for h in names))
    for row in census['timeline']:
        rows.append(f'  {row["day"]:<5} {row["total"]:>5} {row["adults"]:>5} {row["young"]:>5}  {sum(row["living"].get(h, 0) for h in solo):>4} '
                    + ' '.join(f'{row["living"].get(h, 0):>4}' for h in names))
    deaths = Counter((d['species'], d['cause'], d['internal']) for d in census['deaths'] if d['settled'])
    rows.append(f'  births {len(census["births"])}; deaths {sum(deaths.values())}: '
                + ('; '.join(f'{n}x {s} {c}/{i}' for (s, c, i), n in deaths.most_common()) or 'none'))
    mal = census.get('malnutrition') or {}
    rows.append(f'  homes {census["homes"]}; low nutrition seen: {len(census["starving_low"])}; '
                f'malnutrition actors={mal.get("actors", 0)} onsets={mal.get("onsets", 0)} recoveries={mal.get("recoveries", 0)}; '
                f'idle stretches >= {IDLE_LIMIT}: '
                f'{sum(not i.get("silent") for i in census["idle"])} (and {sum(bool(i.get("silent")) for i in census["idle"])} silent: no event at all, most likely out of the ticking chunks)')
    for idle in [i for i in census['idle'] if not i.get('silent')][:8]:
        rows.append(f'    idle {idle["species"]} {idle["uuid"][:8]} from {idle["start"]} for {idle["ticks"]} ticks at {idle["pos"] and [round(v) for v in idle["pos"]]}'
                    f' behavior={idle["behavior"]} drive={idle["drive"]}')
    return '\n'.join(rows)


def summary(paths):
    """One line per census.json: the living at the start and the end, births, deaths by cause and the idle stretches over the limit."""
    for path in paths:
        census = json.loads(Path(path).read_text(encoding='utf-8'))
        line = census['timeline']
        deaths = Counter(f'{d["species"]}:{d["cause"]}/{d["internal"]}' for d in census['deaths'] if d['settled'])
        idle = Counter(f'{i["species"]}:{i["behavior"]}' for i in census['idle'] if not i.get('silent'))
        print(f'{path}: days={census["days"]} living {line[0]["total"]}->{line[-1]["total"]} births={len(census["births"])} '
              f'deaths={sum(deaths.values())} {dict(deaths)} idle>={IDLE_LIMIT}={sum(idle.values())} (silent {sum(bool(i.get("silent")) for i in census["idle"])}) {dict(idle.most_common(5))}')


def census_of(path, bucket=LIFE_DAY // 4, idle_limit=IDLE_LIMIT):
    return build(read(path, idle_limit), bucket)


QUIET = ('move', 'layout', 'status', 'presentation', 'emotion', 'mind', 'arbiter', 'choreo', 'threat', 'approach', 'method')


def story(path, who, lo=0, hi=1 << 60, quiet=QUIET):
    """One body's whole story for the ticks ``lo``..``hi``: its event lines (less the ``quiet`` categories) and, from the trace, every
    change of its behaviour or drive with its place and needs, as short lines in tick order. ``who`` is the start of its uuid."""
    last = {}
    with open(path, encoding='utf-8', errors='replace') as log:
        for line in log:
            if who not in line:
                continue
            if '[trace] ' in line:
                if '"k":"st"' not in line:
                    continue
                try:
                    row = json.loads(line.split('[trace] ', 1)[1])
                except ValueError:
                    continue
                if not row.get('u', '').startswith(who) or not lo <= row['t'] <= hi:
                    continue
                st = row.get('st') or {}
                if 'behavior' not in st and 'drive' not in st:
                    continue
                drive = (st.get('drive') or {}).get('current') if isinstance(st.get('drive'), dict) else None
                key = (st.get('behavior'), drive, st.get('sleeping'))
                if last.get('key') != key:
                    last['key'] = key
                    pos = st.get('p')
                    need = st.get('need') or {}
                    yield (f'{row["t"]} ST behavior={st.get("behavior")} drive={drive} sleeping={st.get("sleeping")} nut={need.get("nut")} '
                           f'en={need.get("en")} at={pos and [round(v) for v in pos]}')
                continue
            found = EVENT.search(line)
            if found is None or not found['uuid'].startswith(who) or found['cat'] in quiet:
                continue
            t = int(found['t'])
            if lo <= t <= hi:
                yield f'{t} {found["cat"]} [{found["x"]},{found["y"]},{found["z"]}] {found["msg"][:220]}'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('log', type=Path, nargs='+', help='a smoke log (or, with --summary, census.json files)')
    parser.add_argument('--summary', action='store_true', help='one line per census.json instead of reading a log')
    parser.add_argument('--bucket', type=int, default=LIFE_DAY // 4)
    parser.add_argument('--idle', type=int, default=IDLE_LIMIT)
    parser.add_argument('--json', type=Path)
    parser.add_argument('--quiet', action='store_true')
    parser.add_argument('--story', metavar='UUID', help='print the story of this body (the start of its uuid) instead of the census')
    parser.add_argument('--from', dest='lo', type=int, default=0)
    parser.add_argument('--to', dest='hi', type=int, default=1 << 60)
    args = parser.parse_args()
    if args.summary:
        summary(args.log)
        return
    args.log = args.log[0]
    if args.story:
        for row in story(args.log, args.story, args.lo, args.hi):
            print(row)
        return
    census = census_of(args.log, args.bucket, args.idle)
    if args.json:
        args.json.write_text(json.dumps(census, ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
    if not args.quiet:
        print(table(census))


if __name__ == '__main__':
    main()
