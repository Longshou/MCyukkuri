"""The `presentation-literal` scan: where Java writes presentation values that the presentation data owns. Read-only, standard library.

Per Java file it counts five kinds (the same scan the preview page `preview.py presentation-atoms` shows as its baseline):
  face        a reaction call (showReaction, forceReaction, holdReaction, showAmbient, startReaction, struckReaction, ...) whose face
              argument is a literal or a constant
  tick        such a call with an integer tick count or a numeric constant
  tier        such a call with a literal `FaceRules.Tier.X`
  face-chain  a face id literal returned by a face provider, or written in the arbiter's own chain (outside the reaction calls)
  action      a `YukkuriAction` constant that carries a number (clip length and loop belong to the clip data)
New code has none of them; `scripts/presentation_unified_allow.json` holds the counts that exist today and may only go down.
Used by `check_architecture.py` (rule `presentation-literal`).
"""
import json
import re
from collections import Counter, defaultdict

import face_catalog_data as D

KINDS = ('face', 'tick', 'tier', 'face-chain', 'action')
ARBITER = 'src/main/java/io/github/longshou/mcyukkuri/entity/presentation/PresentationArbiter.java'
ACTION_FILE = 'src/main/java/io/github/longshou/mcyukkuri/entity/YukkuriAction.java'
ACTION_WITH_NUMBER = re.compile(r'\n\s+[A-Z][A-Z0-9_]*\(\s*"\w+"\s*,\s*[\d.]+')


def scan():
    """{java file (repo-relative): {kind: count}} of every file that has at least one."""
    ids = frozenset(D.registry())
    out = defaultdict(Counter)
    for s in D.reaction_sites(ids):
        if not s['dynamic_face']:
            out[s['file']]['face'] += 1
        if s['tick_value'] is not None:
            out[s['file']]['tick'] += 1
        if s['tier_name']:
            out[s['file']]['tier'] += 1
    chain = set()
    for face, places in D.java_literals(ids).items():
        for file, line, kind in places:
            if kind == '提供者返回' or file == ARBITER and kind in ('其他', '比较/集合'):
                chain.add((file, line))
    for file, _ in chain:
        out[file]['face-chain'] += 1
    action = D.rel(D.PKG/'entity/YukkuriAction.java')
    numbered = len(ACTION_WITH_NUMBER.findall(D.java_text(D.PKG/'entity/YukkuriAction.java')))
    if numbered:
        out[action]['action'] = numbered
    return {file: dict(counts) for file, counts in sorted(out.items())}


def totals(counts):
    return {kind: sum(c.get(kind, 0) for c in counts.values()) for kind in KINDS}


# ---- the baseline file shared with check_presentation.py --------------------------------------------------------------------------

ALLOW = D.ROOT/'scripts/presentation_unified_allow.json'
NOTE = ('Baseline of the unified presentation checkers. java: per-file counts of presentation values Java writes itself (scripts/'
        'presentation_literal.py, rule presentation-literal of check_architecture.py); data: identical faces that still exist '
        'and clips whose base is missing on a form that has them (scripts/check_presentation.py). Entries may only go away; new code has none.')


def load():
    return json.loads(ALLOW.read_text(encoding='utf-8')) if ALLOW.is_file() else {'java': {}, 'data': {'identical_faces': [], 'unshared_bases': []}}


def save(allow):
    payload = {'note': NOTE, 'java': allow['java'], 'data': allow['data']}
    ALLOW.write_text(json.dumps(payload, ensure_ascii=False, indent=1, sort_keys=True)+'\n', encoding='utf-8', newline='\n')


def above(counts, allow):
    """[(file, kind, count, allowed)] where a file has more of a kind than the baseline allows."""
    return [(file, kind, n, allow.get(file, {}).get(kind, 0)) for file, kinds in counts.items() for kind, n in kinds.items()
            if n > allow.get(file, {}).get(kind, 0)]
