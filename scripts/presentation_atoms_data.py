"""Forms and capability groups of the presentation atoms: the runtime forms, the clips each form carries, the lore recipe and its
capability groups. Read-only; used by `check_presentation.py`, `asset_index.py` and the wiki builder.
"""
import fnmatch
import json
from collections import defaultdict
from functools import lru_cache

import face_catalog_data as D


@lru_cache(None)
def forms():
    """[(id, name, group)] of the 24 runtime forms."""
    from build_review_catalog import current_roles
    return current_roles()


@lru_cache(None)
def form_clips():
    """form -> set of clip ids of its own clips, behavior clips and motion corrections (the lore recipe's reach;
    `asset_index.runtime_specs` adds the other clip revisions the runtime model carries)."""
    corrections = json.loads((D.ASSETS/'yukkuri_presentation/motion_corrections.json').read_text(encoding='utf-8'))['models']
    out = {}
    for form, row in corrections.items():
        base = json.loads((D.ASSETS/f'yukkuri/{form}.json').read_text(encoding='utf-8'))
        out[form] = set(base.get('clips', {})) | set(base.get('behavior_clips', {})) | set(row['clips'])
    return out


@lru_cache(None)
def recipe():
    return D.read(D.LIB/'motions/variants/lore/recipe.json')


def group_members(spec, all_forms):
    if isinstance(spec, list):
        return {f for f in all_forms if any(fnmatch.fnmatch(f, p) for p in spec)}
    only = {f for f in all_forms if any(fnmatch.fnmatch(f, p) for p in spec['only'])}
    return {f for f in only if not any(fnmatch.fnmatch(f, p) for p in spec.get('except', []))}


# Display names of the capability groups: motions/tiers.json `groups` names each group of the lore recipe.
GROUP_LABEL = {tag: row['name'][0] for tag, row in D.read(D.LIB/'motions/tiers.json')['groups'].items()}


def capability_groups():
    """group id -> dict(members, clips) from the lore recipe's `groups` and each clip's `requires` tags."""
    all_forms = [f for f, _, _ in forms()]
    groups = recipe()['groups']
    clips_of = defaultdict(list)
    for name, row in recipe()['clips'].items():
        for tag in row.get('requires') or ['all']:
            clips_of[tag].append(name)
    return {g: dict(members=sorted(group_members(spec, all_forms)), clips=sorted(clips_of.get(g, []))) for g, spec in groups.items()}
