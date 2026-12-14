"""Declared asset export pipeline. No game, browser, build or temporary authoring script.

Usage:
    <py> scripts/export.py --family <id> [--family ...] --write   # export selected families in dependency order
    <py> scripts/export.py --changed [REV] --write                # export families affected since REV (default HEAD)
    <py> scripts/export.py --check [--jobs 3]                     # fast stamp check (PASS/STALE/MODIFIED/MISSING)
    <py> scripts/export.py --verify [--jobs 3]                    # full re-render compare and refresh stamps
    <py> scripts/export.py --list                                 # list table, check flags, deps and notes
    <py> scripts/export.py --rebuild-motion [--full]              # rebuild motion, weather and life families
    <py> scripts/export.py motion <clip>... --beats FILE --model M [--metrics tilt,pass,wet,gap,held] [--context JSON] [--contact TOL]
    <py> scripts/export.py --registries [--check]                 # rebuild or verify art/runtime-sources.json & catalog.json
    <py> scripts/export.py --register entry.json [--dry-run]      # register runtime/catalog fragments & approval SHA-256

Stamps live in art/registry/stamps/<family>.json and record exporter code, declared inputs, traced runtime reads
(via scripts/export_trace/), listed directory names, upstream family output hashes and output digests. With no
selection only --check or --verify is accepted; legacy `runtime-models` runs only when explicitly named.
Outputs per run go to .local/reports/export/results.json (override with --report) and <report>-logs/.
`--register` writes approvals to standards/yukkuri-library/provenance/selections/<id>.json atomically.
`--import-registries` is a one-time migration rejected when split registry fragments already exist.
`--family human-world [--check]` also runs town template checks (art/structures/human-world/check_town.py).
"""
import argparse
from importlib import import_module
import json
from itertools import product
import os
from pathlib import Path
import re
import subprocess
import sys
import time
from export_registry import load as read, save as write, shared_checkout
from export_stamps import (READONLY_ROWS, RepoSnapshot, STAMP_DIR, check_stamp, load_trace,
                           stamp_path, trace_environment, trace_folder, write_stamp)
import headless_server as server

ROOT = Path(__file__).resolve().parents[1]
TOWN = 'art/structures/human-world'
LORE = 'standards/yukkuri-library/motions/variants/lore'
sys.dont_write_bytecode = True


# Dependencies are execution requirements, not inferred from filenames. Source builders
# with no check are listed too; default exports run runtime owners, never legacy builders.
def exporter(ident, path, sources, deps=(), check=('--check',), args=(), note=''):
    return dict(id=ident, path=path, sources=list(sources)+[path], deps=deps,
                check=check, args=args, note=note)


TABLE = [
    exporter('library-validation', 'standards/yukkuri-library/validate.py', ['standards/yukkuri-library/']),
    exporter('rounded', 'scripts/export_rounded_runtime.py', ['standards/yukkuri-library/body-standard/'], check=None),
    exporter('placement-fit', 'scripts/export_placement_fit.cjs', ['standards/yukkuri-library/presentation/placement-fit/', 'src/main/resources/assets/mcyukkuri/yukkuri/', 'standards/yukkuri-library/subspecies/rare-forms/recipe.json']),
    exporter('motion-corrections', 'scripts/export_motion_corrections.py', ['standards/yukkuri-library/motions/', 'art/source/motion-corrections/',
             'standards/yukkuri-library/interactions/braid-water-rescue/', 'standards/yukkuri-library/interactions/marisa-hat-vessel/',
             'standards/yukkuri-library/interactions/aquatic-marisa-hat/', 'standards/yukkuri-library/interactions/toilet-contact/recipe.json',
             'standards/yukkuri-library/expressions/registry.json',
             'standards/yukkuri-library/body-standard/features/marisa-single-braid/check_runtime_clearance.py',
             'scripts/motion_compile_cache.py', 'scripts/placement_fit.py',
             'src/main/resources/assets/mcyukkuri/yukkuri/', 'src/main/resources/assets/mcyukkuri/textures/entity/',
             'src/main/resources/assets/mcyukkuri/yukkuri_props/aquatic_basin_hat.json',
             'src/main/resources/assets/mcyukkuri/yukkuri_presentation/placement_fit.json',
             'src/main/resources/assets/mcyukkuri/yukkuri_presentation/braid_rescue.json',
             'src/main/resources/assets/mcyukkuri/yukkuri_presentation/hat_vessel.json',
             'src/main/resources/assets/mcyukkuri/yukkuri_presentation/living.json',
             'src/main/resources/assets/mcyukkuri/yukkuri_presentation/hull_bounds/'], ['placement-fit', 'braid-water-rescue']),
    exporter('braid-water-rescue', 'standards/yukkuri-library/interactions/braid-water-rescue/author.py', ['standards/yukkuri-library/interactions/braid-water-rescue/'], ['placement-fit'], check=None),
    exporter('braid-sweep', 'scripts/motion_braid_sweep.py', [
        'src/main/resources/assets/mcyukkuri/yukkuri/marisa.json',
        'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json',
        'src/main/resources/assets/mcyukkuri/yukkuri_presentation/placement_fit.json',
    ], ['placement-fit', 'motion-corrections'], note='Generated captain-relative Marisa braid sweep read by motor.geom.BraidSweep.'),
    exporter('hat-interactions', 'scripts/export_hat_interactions.py', ['art/source/hat-interactions/'], ['placement-fit'], check=None),
    exporter('rounded-attachments', 'scripts/export_rounded_attachments.py', ['standards/yukkuri-library/body-standard/'], check=None),
    exporter('wound-surfaces', 'scripts/export_wound_surfaces.cjs', ['art/source/standard-runtime/', 'art/props/body-wounds/',
             'standards/yukkuri-library/ecology/body-wounds/approval.json', 'scripts/rounded_wound_surface.cjs',
             'src/main/resources/assets/mcyukkuri/yukkuri/', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/living.json',
             'src/main/resources/assets/mcyukkuri/yukkuri_presentation/face_library.json', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json']),
    exporter('rounded-wounds', 'scripts/rounded_wound_surface.cjs', ['art/source/rounded-runtime/', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/face_library.json', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json'], check=None),
    exporter('subspecies-wounds', 'scripts/export_subspecies_wounds.cjs', ['art/source/subspecies-runtime/', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/face_library.json', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json'], check=None),
    exporter('subspecies', 'scripts/export_subspecies.py', ['standards/yukkuri-library/subspecies/deficient/'], check=('--check-textures',), args=('--textures-only',), note='Exports and checks textures only, preserving selected geometry.'),
    exporter('rare-forms', 'scripts/export_rare_forms.py', ['standards/yukkuri-library/subspecies/rare-forms/']),
    exporter('predator-assets', 'scripts/export_predator_assets.py', ['standards/yukkuri-library/subspecies/predator/']),
    exporter('predator-language', 'scripts/export_predator_language.py', ['standards/yukkuri-library/subspecies/predator/'], check=None),
    exporter('reimu-deficient', 'scripts/export_reimu_deficient_rounded.py', [
        'standards/yukkuri-library/subspecies/deficient/rounded-reimu/',
        # reimu_face cuts its sideburns into the same lock chain and forehead root cap as the standard Reimu.
        'standards/yukkuri-library/body-standard/features/hair-chains/',
        'standards/yukkuri-library/body-standard/features/hair-contact/',
    ], check=None),
    exporter('marisa-deficient', 'scripts/export_marisa_deficient_rounded.py', ['standards/yukkuri-library/subspecies/deficient/rounded-marisa/'], check=None),
    exporter('bean-assets', 'scripts/export_bean_assets.py', ['standards/yukkuri-library/subspecies/deficient/'], check=None),
    exporter('living-assets', 'scripts/export_living_assets.py', ['art/props/care-facilities/']),
    exporter('family-assets', 'scripts/export_family_assets.py', ['art/props/family-life/', 'standards/yukkuri-library/motions/procedural/']),
    exporter('house-assets', 'scripts/export_house_assets.py', ['art/props/house-care/', 'art/props/runtime-peripheral/recipe.json']),
    exporter('peripheral-assets', 'scripts/export_peripheral_assets.py', ['art/props/runtime-peripheral/']),
    exporter('pet-goods-icons', 'scripts/export_pet_goods_icons.py', ['art/props/pet-goods/']),
    exporter('supply-icons', 'scripts/export_supply_icons.py', ['art/props/supply-icons/']),
    exporter('item-icons', 'scripts/export_item_icons.py', ['art/props/item-icons/']),
    exporter('badges', 'scripts/export_badges.py', ['art/props/badges/']),
    exporter('human-world', 'scripts/export_human_world.py', ['art/structures/human-world/', 'art/props/badges/author_badges.py']),
    exporter('factory-art', 'scripts/export_factory_art.py', ['art/props/factory-machines/', 'art/props/factory-items/', 'art/structures/human-world/author_factory.py']),
    exporter('dialogue', 'scripts/export_dialogue.py', ['art/dialogue/', 'art/audio/aquestalk/', 'src/main/resources/assets/mcyukkuri/sounds/voice/']),
    exporter('ecology-expressions', 'scripts/export_ecology_expressions.py', [
        'standards/yukkuri-library/expressions/', 'standards/yukkuri-library/character_appearance.py',
        'standards/yukkuri-library/tools/face_palette.py', 'scripts/check_face_parts.py',
        'scripts/face_parts_allow.json', 'art/source/ecology/', 'art/source/remains/',
    ]),
    exporter('adult-states', 'scripts/export_adult_states.py', ['standards/yukkuri-library/drafts/rapem-alice/']),
    exporter('alice-appearance', 'scripts/export_alice_appearance.py', ['standards/yukkuri-library/body-standard/features/alice-hakkei/']),
    exporter('hat-damage', 'scripts/export_hat_damage.py', ['art/props/hat-damage/']),
    exporter('house-face-motion', 'scripts/export_house_face_motion.py', ['art/source/standard-runtime/face-motion/'], check=None, args=('--publish',)),
    exporter('house-carry-motion', 'scripts/export_house_carry_motion.py', ['art/source/standard-runtime/carry-motion/'], check=None),
    exporter('runtime-models', 'scripts/export_runtime_models.py', ['art/source/standard-runtime/'], check=None, note='Legacy seven-model recipe; refuses current rounded selections.'),
    exporter('moments', 'scripts/export_moments.py', ['standards/yukkuri-library/presentation/moments.json', 'standards/yukkuri-library/presentation/holds.json', 'standards/yukkuri-library/presentation/state_overrides.json', LORE+'/recipe.json',
        'standards/yukkuri-library/presentation/emotions.json', 'standards/yukkuri-library/presentation/transitions.json',
        'standards/yukkuri-library/presentation/names.json',
        'standards/yukkuri-library/expressions/registry.json', 'standards/yukkuri-library/motions/tiers.json', 'scripts/presentation_fit.py',
        'src/main/resources/assets/mcyukkuri/yukkuri/', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json',
        'src/main/resources/assets/mcyukkuri/yukkuri_presentation/face_library.json',
        'src/main/resources/assets/mcyukkuri/textures/emote/emotes.json'], ['ecology-expressions']),
    exporter('ecology-audio', 'scripts/build_ecology_audio.py', ['art/audio/ecology/']),
    exporter('house-ecology', 'art/source/house-ecology-presentation/build.mjs', ['art/source/house-ecology-presentation/']),
    exporter('prop-mesh-lint', 'scripts/check_prop_meshes.py', [
        'src/main/resources/assets/mcyukkuri/yukkuri_props/', 'src/main/resources/assets/mcyukkuri/textures/props/',
        'scripts/prop_mesh_allow.json',
    ], check=(), args=('--check',), note='Read-only mesh lint for UV boundaries, coplanar overlaps and ground/neighbour planes.'),
    exporter('face-fit', 'scripts/check_face_fit.py', [
        'standards/yukkuri-library/motions/variants/lore/recipe.json', 'standards/yukkuri-library/interactions/toilet-contact/recipe.json',
        'standards/yukkuri-library/presentation/moments.json', 'standards/yukkuri-library/presentation/expressions.json',
        'standards/yukkuri-library/expressions/', 'standards/yukkuri-library/components/common/face.json', 'scripts/face_fit_allow.json',
    ], check=(), args=('--check',), note='Read-only face timing and eye-anchor lint for clip and presentation face timelines (FACE-MOTION.md).'),
    exporter('presentation-data', 'scripts/check_presentation.py', [
        'standards/yukkuri-library/presentation/', 'standards/yukkuri-library/expressions/registry.json',
        'standards/yukkuri-library/motions/variants/lore/recipe.json', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json',
        'standards/yukkuri-library/motions/tiers.json', 'src/main/java/', 'scripts/presentation_unified_allow.json', 'scripts/presentation_fit.py',
    ], check=(), args=('--check',), note='Read-only presentation atom check: face family/rung, clip requires/base, hold bands, selector reachability, coverage by tier and the classification gate (presentation/README.md).'),
    exporter('asset-index', 'scripts/asset_index.py', [
        'standards/yukkuri-library/presentation/', 'standards/yukkuri-library/expressions/registry.json',
        'standards/yukkuri-library/motions/variants/lore/recipe.json', 'standards/yukkuri-library/motions/tiers.json',
        'src/main/resources/assets/mcyukkuri/yukkuri/', 'src/main/resources/assets/mcyukkuri/yukkuri_presentation/',
        'src/main/resources/assets/mcyukkuri/textures/emote/emotes.json', 'src/main/java/', 'scripts/build_player_entries.py',
    ], check=(), args=('--check',), note='Read-only asset index: every face, clip, presentation row, entry and showcase named once in presentation/names.json, no dangling reference.'),
    exporter('presentation-literal', 'scripts/check_architecture.py', [
        'src/main/java/', 'scripts/presentation_unified_allow.json',
    ], check=(), args=('--only', 'presentation-literal', '--check'), note='Read-only: Java writes no new face, tick count or tier into a reaction call, face provider or YukkuriAction constant.'),
    exporter('face-layer-lint', 'scripts/check_face_layers.py', [
        'src/main/resources/assets/mcyukkuri/yukkuri/', 'src/main/resources/assets/mcyukkuri/textures/entity/',
        'src/main/resources/assets/mcyukkuri/yukkuri_presentation/face_library.json',
        'src/main/java/io/github/longshou/mcyukkuri/pose/Skin.java',
    ], check=(), args=('--check',), note='Read-only lint: no two face slots of an expression draw ink on one depth (eye/tear z-fighting).'),
]

# Package-local authoring commands: kept in their source directories. These have no
# read-only export check; importing compile-only modules is deliberately not execution.
BUILDERS = [
    'art/structures/human-world/build.py', 'art/props/body-marks/build.py', 'art/props/predators/build.py',
    'standards/yukkuri-library/build.py', 'standards/yukkuri-library/body-standard/build.py',
    *['standards/yukkuri-library/body-standard/features/'+p+'/author.py' for p in
      ('marisa-single-braid', 'hair-contact', 'deibu-mature', 'alice-hakkei', 'hair-chains')],
    *['standards/yukkuri-library/interactions/'+p+'/build.py' for p in
      ('toilet-contact', 'marisa-hat-vessel', 'marisa-braids', 'aquatic-marisa-hat')],
    'standards/yukkuri-library/interactions/aquatic-marisa-hat/export.py',
    *['standards/yukkuri-library/subspecies/'+p+'/build.py' for p in ('reimu-dos', 'rare-forms')],
    *['standards/yukkuri-library/ecology/'+p+'/build.py' for p in ('wild-shelters', 'house-yukkuri', 'house-nest', 'house-repellent')],
    *['standards/yukkuri-library/drafts/'+p+'/build.py' for p in
      ('remains', 'playgrounds', 'cold-storage', 'care-props', 'body-marks/hair-wounds', 'consumables', 'care-expansion')],
    'standards/yukkuri-library/drafts/remains/export.py',
    'standards/yukkuri-library/drafts/body-marks/export_wounds.py',
    'art/props/family-life/export_shed_stem.py', 'art/props/cold-storage/export_guide.py',
    'standards/yukkuri-library/body-standard/features/marisa-single-braid/export_house_runtime.py',
]
CHECKED_BUILDERS = {
    'art/props/body-marks/build.py', 'art/props/family-life/export_shed_stem.py', 'art/props/cold-storage/export_guide.py',
    'art/props/predators/build.py',
    *['standards/yukkuri-library/interactions/'+p for p in ('toilet-contact/build.py', 'marisa-hat-vessel/build.py',
       'aquatic-marisa-hat/build.py', 'aquatic-marisa-hat/export.py')],
    'standards/yukkuri-library/subspecies/rare-forms/build.py',
    'standards/yukkuri-library/ecology/house-nest/build.py',
    'standards/yukkuri-library/ecology/house-repellent/build.py',
    *['standards/yukkuri-library/drafts/'+p for p in ('playgrounds/build.py', 'cold-storage/build.py',
       'care-props/build.py', 'body-marks/hair-wounds/build.py', 'consumables/build.py',
       'body-marks/export_wounds.py', 'remains/build.py', 'remains/export.py', 'care-expansion/build.py')],
}
TABLE += [exporter('source:'+p, p, [] if p == 'standards/yukkuri-library/build.py' else [Path(p).parent.as_posix()+'/'], check=('--check',) if p in CHECKED_BUILDERS else None,
                   note='Source authoring command.') for p in BUILDERS]
# The den-mouth screen is a source builder of its own: it writes the runtime model, texture and blockstate plus its
# art/source snapshot, so a conflict in its manifest resolves by re-running it like the runtime families.
DEN_BARRIER = 'standards/yukkuri-library/ecology/wild-shelters/den_barrier.py'
TABLE.append(exporter('source:'+DEN_BARRIER, DEN_BARRIER, [
    'standards/yukkuri-library/drafts/care-props/wild_kit.py', 'standards/yukkuri-library/drafts/care-props/kit.py',
], note='Den-mouth screen block model, texture, blockstate and the art/source snapshot.'))
OPERATION_TOOLS = 'standards/yukkuri-library/drafts/operation-tools/build.py'
TABLE.append(exporter('source:'+OPERATION_TOOLS, OPERATION_TOOLS, [
    'standards/yukkuri-library/drafts/operation-tools/', 'src/main/resources/assets/mcyukkuri/yukkuri/',
    'src/main/resources/assets/mcyukkuri/yukkuri_presentation/living.json',
    'src/main/resources/assets/mcyukkuri/yukkuri_presentation/subspecies.json',
], note='Fits operation props to the runtime bodies and their headwear.'))
# Predators copy the shared marisa face, anatomy and rig; a change there must re-author them.
PREDATOR_AUTHOR = 'standards/yukkuri-library/subspecies/predator/author_species.py'
TABLE.append(exporter('source:'+PREDATOR_AUTHOR, PREDATOR_AUTHOR, [
    'standards/yukkuri-library/subspecies/predator/', 'standards/yukkuri-library/assembled/marisa/',
    'standards/yukkuri-library/body-standard/inputs/marisa/', 'standards/yukkuri-library/body-standard/profile.json',
    'standards/yukkuri-library/ecology/house-yukkuri/mesh_geometry.py'], check=None, note='Source authoring command.'))
TABLE += [exporter('source:'+p, p, [Path(p).parent.as_posix()+'/']) for p in [
    'art/props/body-marks/core_filling.py', 'standards/yukkuri-library/emotes/emotes.py',
    'art/props/family-life/fit_stem.py',
    'standards/yukkuri-library/expressions/derived/faces.py',
    *['standards/yukkuri-library/drafts/care-props/'+p+'.py' for p in
      ('wear', 'supplies', 'large_nests')],
    'standards/yukkuri-library/drafts/body-marks/hair-wounds/select_runtime.py',
]]
# The growing stem and the stem kept on remains: read-only clearance check of their shared geometry.
STEM_GROWTH = 'art/props/family-life/stem_growth.py'
TABLE.append(exporter('source:'+STEM_GROWTH, STEM_GROWTH, ['art/props/family-life/', 'standards/yukkuri-v1/components/common/stem.json',
             'standards/yukkuri-v1/profiles/growth.json',
             'standards/yukkuri-library/drafts/remains/recipe.json', 'src/main/resources/assets/mcyukkuri/yukkuri/',
             'src/main/resources/assets/mcyukkuri/yukkuri_presentation/motion_corrections.json',
             'standards/yukkuri-library/motions/variants/lore/preview.py',
             'standards/yukkuri-library/interactions/marisa-hat-vessel/geometry.json'],
             note='Clearance check only; writes nothing.'))
# Menu and shop GUI atlas: its grade chips read the locked badge palettes.
SHOP_UI = 'art/props/ui/author_shop_ui.py'
TABLE.append(exporter('source:'+SHOP_UI, SHOP_UI, ['art/props/ui/', 'art/props/badges/author_badges.py', 'art/props/badges/badge_handbook.png'],
             note='Writes the shop/menu GUI atlas and its runtime copy.'))
# Junk headwear: three props seated on every runtime form with its accessory hidden, plus the item icon.
JUNK_HEADWEAR = 'art/props/junk-headwear/build.py'
TABLE.append(exporter('source:'+JUNK_HEADWEAR, JUNK_HEADWEAR, [
    'art/props/junk-headwear/', 'standards/yukkuri-library/drafts/care-props/kit.py', 'art/props/palette.json',
    'scripts/placement_fit.py', 'src/main/resources/assets/mcyukkuri/yukkuri/',
    *['src/main/resources/assets/mcyukkuri/yukkuri_presentation/'+p+'.json' for p in ('placement_fit', 'living', 'subspecies', 'hat_vessel')],
], note='Junk headwear props, their seats on every runtime form and the item icon.'))

# Inventory icons of the 3D-prop items: drawn with the oni-tool icon kit and the oil-grain sack.
ITEM_ICONS = 'standards/yukkuri-library/drafts/item-icons/draw.py'
TABLE.append(exporter('source:'+ITEM_ICONS, ITEM_ICONS, [
    'standards/yukkuri-library/drafts/item-icons/', 'standards/yukkuri-library/drafts/operation-tools/icons.py',
    'standards/yukkuri-library/drafts/care-props/supplies.py'], note='Inventory icons of the 3D-prop items (snapshots only).'))

ASSET_ROOT = 'src/main/resources/assets/mcyukkuri/'
DATA_ROOT = 'src/main/resources/data/mcyukkuri/'
PRESENTATION_ROOT = ASSET_ROOT+'yukkuri_presentation/'
LANG_FILES = (ASSET_ROOT+'lang/zh_cn.json', ASSET_ROOT+'lang/ja_jp.json', ASSET_ROOT+'lang/en_us.json')
DEFICIENT_OWNED = ('art/source/subspecies-runtime/', ASSET_ROOT+'yukkuri/', ASSET_ROOT+'yukkuri_props/', ASSET_ROOT+'yukkuri_wounds/',
                   PRESENTATION_ROOT+'subspecies.json', PRESENTATION_ROOT+'body_geometry.json', 'art/source/rounded-runtime/',
                   'standards/yukkuri-library/subspecies/deficient/')
LORE_EXPORTED = (PRESENTATION_ROOT+'motion_corrections.json', PRESENTATION_ROOT+'live_birth_pose.json',
                 PRESENTATION_ROOT+'side_profile.json',
                 'art/source/motion-corrections/manifest.json')
# Generated files each exporter writes, relative to the repository root; a trailing '/' covers a directory.
# `export.py` owns this map so `pkg.py land` can tell an exporter-written conflict (take main's side, re-run these
# and stage the fresh output) from a hand-edited one (stop). Authoring commands without a read-only check and the
# read-only linters write nothing they own here; their conflicts, and every source file, still stop the landing for a person.
OUTPUTS = {
    'registries': ('art/runtime-sources.json', 'art/catalog.json'),
    'rounded': ('art/source/rounded-runtime/', ASSET_ROOT+'yukkuri/', ASSET_ROOT+'textures/entity/',
                PRESENTATION_ROOT+'body_geometry.json', PRESENTATION_ROOT+'living.json', PRESENTATION_ROOT+'subspecies.json'),
    'placement-fit': ('art/source/placement-fit/manifest.json', PRESENTATION_ROOT+'placement_fit.json'),
    'motion-corrections': ('art/source/motion-corrections/manifest.json', PRESENTATION_ROOT+'motion_corrections.json'),
    'braid-water-rescue': (PRESENTATION_ROOT+'braid_rescue.json',),
    'braid-sweep': (DATA_ROOT+'braid_sweep.json',),
    'hat-interactions': ('art/source/hat-interactions/', PRESENTATION_ROOT+'hat_interactions.json'),
    'rounded-attachments': ('art/source/rounded-runtime/', ASSET_ROOT+'yukkuri_props/'),
    'wound-surfaces': (ASSET_ROOT+'yukkuri_wounds/', ASSET_ROOT+'textures/props/body_wounds.png', 'art/props/body-wounds/provenance.json'),
    'rounded-wounds': (ASSET_ROOT+'yukkuri_wounds/', 'art/source/rounded-runtime/'),
    'subspecies-wounds': (ASSET_ROOT+'yukkuri_wounds/', 'art/source/subspecies-runtime/'),
    'subspecies': ('art/source/subspecies-runtime/', ASSET_ROOT+'yukkuri/', ASSET_ROOT+'yukkuri_props/',
                   ASSET_ROOT+'models/item/marisa_shell.json', PRESENTATION_ROOT+'subspecies.json'),
    'rare-forms': ('art/source/rare-forms-runtime/', ASSET_ROOT+'yukkuri/', ASSET_ROOT+'yukkuri_props/', PRESENTATION_ROOT+'hat_seat.json'),
    'predator-assets': ('art/source/standard-runtime/remilia/', 'art/source/standard-runtime/flandre/', 'art/source/predator-runtime/',
                        ASSET_ROOT+'yukkuri/', ASSET_ROOT+'textures/entity/', PRESENTATION_ROOT+'body_geometry.json'),
    'predator-language': (*LANG_FILES, ASSET_ROOT+'models/item/remilia_spawn_egg.json', ASSET_ROOT+'models/item/flandre_spawn_egg.json',
                          DATA_ROOT+'tags/worldgen/biome/predator_habitat.json', DATA_ROOT+'neoforge/biome_modifier/predator_spawns.json'),
    'reimu-deficient': DEFICIENT_OWNED,
    'marisa-deficient': DEFICIENT_OWNED,
    'bean-assets': ('art/source/standard-runtime/', 'standards/yukkuri-library/subspecies/deficient/hair-fit-manifest.json'),
    'living-assets': (ASSET_ROOT+'models/block/', ASSET_ROOT+'models/item/', ASSET_ROOT+'blockstates/', ASSET_ROOT+'textures/block/',
                      PRESENTATION_ROOT+'living.json',
                      DATA_ROOT+'recipe/', DATA_ROOT+'advancement/recipes/misc/', 'art/props/care-facilities/provenance.json'),
    'family-assets': (PRESENTATION_ROOT+'family.json', 'art/props/family-life/provenance.json'),
    'house-assets': (ASSET_ROOT+'models/block/', ASSET_ROOT+'models/item/', ASSET_ROOT+'blockstates/', DATA_ROOT+'recipe/',
                     DATA_ROOT+'advancement/recipes/misc/', 'art/props/house-care/provenance.json'),
    'peripheral-assets': (ASSET_ROOT+'yukkuri_props/', ASSET_ROOT+'models/', ASSET_ROOT+'blockstates/', ASSET_ROOT+'textures/',
                          DATA_ROOT+'recipe/', DATA_ROOT+'loot_table/', 'art/props/runtime-peripheral/provenance.json'),
    'pet-goods-icons': (ASSET_ROOT+'textures/item/', ASSET_ROOT+'textures/misc/', 'art/props/pet-goods/provenance.json'),
    'supply-icons': (ASSET_ROOT+'textures/item/', ASSET_ROOT+'models/item/', 'art/props/supply-icons/provenance.json'),
    'item-icons': (ASSET_ROOT+'textures/item/', ASSET_ROOT+'models/item/icon/', 'art/props/item-icons/provenance.json'),
    'badges': (ASSET_ROOT+'yukkuri/badge_mounts.json', ASSET_ROOT+'textures/item/badge_handbook.png',
               ASSET_ROOT+'models/item/badge_handbook.json', DATA_ROOT+'recipe/badge_handbook.json',
               ASSET_ROOT+'lang/zh_cn.json', ASSET_ROOT+'lang/en_us.json', 'art/props/badges/badge_handbook.png'),
    'human-world': (ASSET_ROOT+'lang/', ASSET_ROOT+'models/item/', ASSET_ROOT+'models/block/', ASSET_ROOT+'blockstates/',
                    ASSET_ROOT+'textures/entity/human/', ASSET_ROOT+'textures/block/', ASSET_ROOT+'textures/item/',
                    DATA_ROOT+'structure/', DATA_ROOT+'worldgen/', DATA_ROOT+'loot_table/', DATA_ROOT+'recipe/', DATA_ROOT+'tags/',
                    DATA_ROOT+'neoforge/', 'standards/yukkuri-library/textures/human/', 'standards/yukkuri-library/assembled/humans/',
                    'art/source/human-runtime/', 'art/structures/human-world/products/'),
    'factory-art': (ASSET_ROOT+'lang/', ASSET_ROOT+'models/item/', ASSET_ROOT+'models/block/', ASSET_ROOT+'blockstates/',
                    ASSET_ROOT+'textures/block/', ASSET_ROOT+'textures/item/', ASSET_ROOT+'textures/props/',
                    ASSET_ROOT+'yukkuri_props/', DATA_ROOT+'structure/factory_plant.nbt', DATA_ROOT+'loot_table/blocks/',
                    'art/props/factory-machines/', 'art/props/factory-items/', 'art/structures/human-world/factory-exports.json'),
    'dialogue': (ASSET_ROOT+'lang/', ASSET_ROOT+'dialogue/', ASSET_ROOT+'sounds.json', ASSET_ROOT+'sounds/voice/'),
    'ecology-expressions': (ASSET_ROOT+'textures/entity/', PRESENTATION_ROOT+'face_library.json'),
    'adult-states': ('art/source/adult-states/', PRESENTATION_ROOT+'adult_states.json', ASSET_ROOT+'textures/effects/', ASSET_ROOT+'textures/entity/'),
    'alice-appearance': (ASSET_ROOT+'textures/entity/', 'art/source/adult-states/', 'art/source/rounded-runtime/',
                         'standards/yukkuri-library/assembled/alice/'),
    'hat-damage': (PRESENTATION_ROOT+'hat_damage.json', ASSET_ROOT+'yukkuri_props/', ASSET_ROOT+'models/item/accessory_shard.json',
                   ASSET_ROOT+'textures/props/'),
    'house-face-motion': ('art/source/standard-runtime/', ASSET_ROOT+'yukkuri/'),
    'house-carry-motion': ('art/source/standard-runtime/', ASSET_ROOT+'yukkuri/'),
    'moments': (PRESENTATION_ROOT+'moments.json', PRESENTATION_ROOT+'holds.json', PRESENTATION_ROOT+'state_overrides.json', PRESENTATION_ROOT+'presentation_fit.json'),
    'ecology-audio': ('art/audio/ecology/', ASSET_ROOT+'sounds/ecology/', ASSET_ROOT+'sounds.json'),
    'house-ecology': (PRESENTATION_ROOT+'house_ecology.json',),
    'runtime-models': ('art/source/standard-runtime/',),
}
# Source builders with a read-only check write a snapshot under art/source/ (its manifest included) plus runtime files;
# a conflict on any of them takes main's side and re-runs that builder like the families above.
OUTPUTS.update({
    'source:standards/yukkuri-library/interactions/aquatic-marisa-hat/export.py': (
        'art/source/aquatic-basin-hat/', ASSET_ROOT+'yukkuri_props/aquatic_basin_hat.json',
        ASSET_ROOT+'yukkuri_props/aquatic_basin_hat_turned.json', ASSET_ROOT+'yukkuri_props/subspecies-index.json',
        ASSET_ROOT+'textures/props/aquatic_basin_hat_stores.png',
        PRESENTATION_ROOT+'hull_bounds/aquatic_basin_hat_turned.json'),
    'source:standards/yukkuri-library/drafts/body-marks/export_wounds.py': (
        'art/source/body-wound-materials/', ASSET_ROOT+'textures/props/body_wounds/'),
    'source:standards/yukkuri-library/drafts/body-marks/hair-wounds/select_runtime.py': (
        'art/source/hair-wounds/', ASSET_ROOT+'textures/wounds/hair/', ASSET_ROOT+'yukkuri_wounds/hair/',
        PRESENTATION_ROOT+'hair_wounds.json'),
    'source:standards/yukkuri-library/ecology/house-nest/build.py': (
        'art/source/house-ecology/', 'standards/yukkuri-library/ecology/house-nest/assembled/',
        ASSET_ROOT+'yukkuri_props/nest_lint.json', ASSET_ROOT+'yukkuri_props/house_lint_bedding.json',
        ASSET_ROOT+'yukkuri_props/house_eggshell.json', ASSET_ROOT+'yukkuri_props/house-ecology-index.json',
        ASSET_ROOT+'textures/props/nest_lint.png', ASSET_ROOT+'textures/props/house_lint_bedding.png',
        ASSET_ROOT+'textures/props/house_eggshell.png', PRESENTATION_ROOT+'house_egg_geometry.json',
        ASSET_ROOT+'models/item/nest_lint.json', ASSET_ROOT+'models/item/house_egg.json'),
    'source:standards/yukkuri-library/ecology/house-repellent/build.py': (
        'art/source/house-repellent/', ASSET_ROOT+'models/item/household_guard.json'),
    'source:standards/yukkuri-library/ecology/wild-shelters/den_barrier.py': (
        'art/source/den-barrier/', ASSET_ROOT+'textures/block/den_barrier.png',
        ASSET_ROOT+'models/block/den_barrier.json', ASSET_ROOT+'blockstates/den_barrier.json'),
    'source:standards/yukkuri-library/drafts/remains/export.py': (
        'art/source/remains/', ASSET_ROOT+'textures/entity/', PRESENTATION_ROOT+'remains_forms.json'),
    'source:standards/yukkuri-library/interactions/toilet-contact/build.py': (
        'art/source/toilet-contact/', PRESENTATION_ROOT+'toilet_contact.json', ASSET_ROOT+'textures/entity/care_tongue.png'),
})
# Every recipe export family writes the lore clips back into the shared motion resource and its manifest.
OUTPUTS.update({family: LORE_EXPORTED for family in read(ROOT/LORE/'recipe.json')['export_families']})

# Authoring prerequisites order only the selected builders; selecting a runtime
# owner alone must not silently rebuild its previously accepted source geometry.
SOURCE_ORDER = {
    'rounded': ['standards/yukkuri-library/body-standard/build.py'],
    'rare-forms': ['standards/yukkuri-library/subspecies/rare-forms/build.py'],
    'predator-assets': [PREDATOR_AUTHOR],
    'source:'+PREDATOR_AUTHOR: ['standards/yukkuri-library/body-standard/build.py'],
    'source:standards/yukkuri-library/drafts/remains/build.py': [PREDATOR_AUTHOR],
    'source:standards/yukkuri-library/drafts/remains/export.py': ['standards/yukkuri-library/drafts/remains/build.py'],
    'ecology-expressions': ['standards/yukkuri-library/drafts/remains/export.py'],
    'human-world': ['art/structures/human-world/build.py'],
    'peripheral-assets': ['standards/yukkuri-library/drafts/care-props/build.py'],
    'item-icons': [ITEM_ICONS],
    'placement-fit': ['standards/yukkuri-library/body-standard/build.py'],
    'motion-corrections': ['standards/yukkuri-library/interactions/marisa-hat-vessel/build.py',
                           'standards/yukkuri-library/interactions/aquatic-marisa-hat/export.py'],
    'prop-mesh-lint': [
        'standards/yukkuri-library/drafts/playgrounds/build.py',
        'standards/yukkuri-library/drafts/care-props/build.py',
        'standards/yukkuri-library/drafts/care-expansion/build.py',
        'standards/yukkuri-library/drafts/consumables/build.py',
        'standards/yukkuri-library/drafts/care-props/large_nests.py',
        'standards/yukkuri-library/ecology/wild-shelters/build.py',
        'art/props/junk-headwear/build.py',
        'art/props/predators/build.py',
    ],
}
for row in TABLE:
    row['after'] = ['source:'+p for p in SOURCE_ORDER.get(row['id'], [])]

MODEL_OWNERS = ['rounded', 'subspecies', 'rare-forms', 'predator-assets', 'reimu-deficient',
                'marisa-deficient', 'bean-assets', 'alice-appearance', 'house-face-motion', 'house-carry-motion']
MODEL_READERS = ['placement-fit', 'rounded-attachments', 'wound-surfaces', 'rounded-wounds',
                 'subspecies-wounds', 'hat-interactions', 'badges', 'hat-damage', 'ecology-expressions', 'house-ecology']
# Clip revisions carry each model's bone names, so they follow every model owner and the files they read.
TOILET = 'standards/yukkuri-library/interactions/toilet-contact'
INPUT_LEDGERS = {key: 'art/props/'+folder+'/provenance.json' for key, folder in [
    ('family-assets', 'family-life'), ('living-assets', 'care-facilities'),
    ('peripheral-assets', 'runtime-peripheral'), ('pet-goods-icons', 'pet-goods'), ('supply-icons', 'supply-icons'),
    ('item-icons', 'item-icons'), ('source:'+JUNK_HEADWEAR, 'junk-headwear')]}
# Exporters built on the block-prop kit: its ramps come from the item-icon source and extrusions read the icon snapshots.
BLOCK_KIT_READERS = {'peripheral-assets', 'source:art/props/family-life/export_shed_stem.py',
                     'source:standards/yukkuri-library/drafts/care-props/large_nests.py',
                     *['source:standards/yukkuri-library/drafts/'+p+'/build.py'
                       for p in ('care-props', 'care-expansion', 'consumables', 'playgrounds')]}
# Builders outside care-props that author with its round kit and designs (toys.py, shapes.py; small.py).
CARE_PROP_READERS = {'source:standards/yukkuri-library/drafts/'+p+'/build.py' for p in ('care-expansion', 'consumables')}
HAIR_WOUNDS_BUILD = 'source:standards/yukkuri-library/drafts/body-marks/hair-wounds/build.py'
HAIR_WOUNDS_SELECT = 'source:standards/yukkuri-library/drafts/body-marks/hair-wounds/select_runtime.py'
HAIR_WOUNDS_EXTRA_SOURCES = [
    'standards/yukkuri-library/drafts/body-marks/cavity.cjs',
    'standards/yukkuri-library/drafts/body-marks/recipe.json',
    'standards/yukkuri-library/drafts/body-marks/preview.py',
    'standards/yukkuri-library/drafts/body-marks/export_wounds.py',
    'standards/yukkuri-library/drafts/body-marks/surface.cjs',
    'standards/yukkuri-library/runtime/render.js',
    'standards/yukkuri-library/body-standard/features/deibu-mature/author.py',
    'standards/yukkuri-library/subspecies/rare-forms/recipe.json',
    'src/main/java/io/github/longshou/mcyukkuri/body/InjuryModel.java',
    'src/main/java/io/github/longshou/mcyukkuri/body/BodySigns.java',
    'src/main/java/io/github/longshou/mcyukkuri/body/BodyLife.java',
    'src/main/java/io/github/longshou/mcyukkuri/body/BodyCavity.java',
    'src/main/java/io/github/longshou/mcyukkuri/body/BodyWound.java',
    'src/main/java/io/github/longshou/mcyukkuri/interaction/OperationLife.java',
    'preview/review/pose.js',
    PRESENTATION_ROOT+'placement_fit.json',
    ASSET_ROOT+'yukkuri/reimu.json',
    ASSET_ROOT+'yukkuri/marisa.json',
    ASSET_ROOT+'textures/entity/reimu/',
    ASSET_ROOT+'textures/entity/marisa/',
    'wiki/art-references/ehentai/images/EH16/008.webp',
    'wiki/hakkei-reference/world/rules.md',
    'wiki/hakkei-reference/lore/species/alice/README.md',
    'wiki/hakkei-reference/lore/species/chen/README.md',
    'wiki/hakkei-reference/lore/entities-sources.md',
]
EXTRA_SOURCE_INPUTS = {
    HAIR_WOUNDS_BUILD: HAIR_WOUNDS_EXTRA_SOURCES,
    HAIR_WOUNDS_SELECT: [
        'standards/yukkuri-library/drafts/body-marks/recipe.json',
        PRESENTATION_ROOT+'placement_fit.json',
        ASSET_ROOT+'yukkuri/',
    ],
    'source:'+TOILET+'/build.py': [
        ASSET_ROOT+'yukkuri/', PRESENTATION_ROOT+'placement_fit.json',
        PRESENTATION_ROOT+'motion_corrections.json', 'scripts/placement_fit.py',
    ],
    'source:standards/yukkuri-library/interactions/marisa-hat-vessel/build.py': [
        ASSET_ROOT+'yukkuri/', PRESENTATION_ROOT+'body_geometry.json', PRESENTATION_ROOT+'family.json',
        'standards/yukkuri-library/interactions/aquatic-marisa-hat/recipe.json',
        'standards/yukkuri-library/presentation/placement-fit/recipe.json', 'scripts/placement_fit.py',
    ],
    'source:standards/yukkuri-library/interactions/aquatic-marisa-hat/build.py': [
        ASSET_ROOT+'yukkuri/marisa.json', 'standards/yukkuri-library/presentation/placement-fit/recipe.json',
        'scripts/placement_fit.py',
    ],
    'source:standards/yukkuri-library/interactions/aquatic-marisa-hat/export.py': [
        ASSET_ROOT+'yukkuri/marisa.json', 'standards/yukkuri-library/presentation/placement-fit/recipe.json',
        'standards/yukkuri-library/interactions/marisa-hat-vessel/geometry.json',
        'standards/yukkuri-library/motions/variants/lore/preview.py', 'scripts/placement_fit.py',
        PRESENTATION_ROOT+'placement_fit.json', PRESENTATION_ROOT+'motion_corrections.json',
        PRESENTATION_ROOT+'living.json', PRESENTATION_ROOT+'braid_rescue.json',
    ],
    'source:standards/yukkuri-library/subspecies/rare-forms/build.py': [
        'art/source/rounded-runtime/', ASSET_ROOT+'yukkuri/', ASSET_ROOT+'textures/entity/',
        PRESENTATION_ROOT+'placement_fit.json', 'standards/yukkuri-library/tools/face_palette.py',
    ],
    'source:standards/yukkuri-library/drafts/remains/build.py': [
        'standards/yukkuri-library/drafts/body-marks/hair-wounds/dry_face.py',
        'standards/yukkuri-library/tools/face_palette.py',
        'standards/yukkuri-library/expressions/presets/',
        ASSET_ROOT+'yukkuri/', PRESENTATION_ROOT+'living.json', PRESENTATION_ROOT+'subspecies.json',
    ],
    'source:standards/yukkuri-library/expressions/derived/faces.py': [
        'standards/yukkuri-library/tools/face_palette.py', ASSET_ROOT+'yukkuri/', ASSET_ROOT+'textures/entity/',
    ],
    'source:standards/yukkuri-library/ecology/house-nest/build.py': [
        'art/props/runtime-peripheral/selected/house_egg/',
    ],
    'source:standards/yukkuri-library/ecology/house-repellent/build.py': [
        'art/props/item-icons/household_guard.png',
    ],
    'source:art/props/family-life/export_shed_stem.py': [
        'art/registry/runtime/family_stem.json', 'standards/yukkuri-v1/components/common/stem.json',
    ],
    'source:art/props/family-life/fit_stem.py': [
        'standards/yukkuri-v1/components/common/stem.json', 'standards/yukkuri-v1/profiles/growth.json',
        ASSET_ROOT+'yukkuri/', PRESENTATION_ROOT+'motion_corrections.json',
        'standards/yukkuri-library/motions/variants/lore/preview.py',
        'standards/yukkuri-library/interactions/marisa-hat-vessel/geometry.json',
    ],
    'source:art/props/body-marks/core_filling.py': [
        'standards/yukkuri-library/expressions/derived/faces.py',
        'standards/yukkuri-library/tools/face_palette.py',
    ],
    'source:art/props/predators/build.py': [
        'standards/yukkuri-library/subspecies/predator/assembled/',
        'standards/yukkuri-library/ecology/house-yukkuri/mesh_geometry.py',
        'standards/yukkuri-library/drafts/care-props/', 'art/props/palette.json',
    ],
    'source:standards/yukkuri-library/ecology/wild-shelters/build.py': [
        'standards/yukkuri-library/drafts/care-props/', 'art/props/palette.json',
        'src/main/java/io/github/longshou/mcyukkuri/client/ShelterRenderer.java',
    ],
}


def table():
    rows = [dict(row, sources=list(row['sources']), after=list(row.get('after', []))) for row in TABLE]
    for row in rows:
        if row['id'] == 'source:standards/yukkuri-library/drafts/body-marks/export_wounds.py':
            # Only reads parent recipe/preview/self; excluding hair-wounds/ avoids unrelated churn.
            row['sources'] = [
                'standards/yukkuri-library/drafts/body-marks/recipe.json',
                'standards/yukkuri-library/drafts/body-marks/preview.py',
                'standards/yukkuri-library/drafts/body-marks/export_wounds.py',
            ]
        if row['id'] in EXTRA_SOURCE_INPUTS:
            row['sources'].extend(EXTRA_SOURCE_INPUTS[row['id']])
        if row['id'] in MODEL_READERS:
            row['sources'].append('src/main/resources/assets/mcyukkuri/yukkuri/')
            row['after'] += MODEL_OWNERS
        if row['id'] == 'rounded':
            row['sources'].append('standards/yukkuri-library/assembled/')
        if row['id'] == 'badges':
            row['after'].append('rounded-attachments')
        if row['id'] == 'source:standards/yukkuri-library/drafts/remains/build.py':
            row['after'] += MODEL_OWNERS
        if row['id'] == HAIR_WOUNDS_BUILD:
            row['after'] += MODEL_OWNERS+['placement-fit', 'ecology-expressions', 'motion-corrections']
        if row['id'] == HAIR_WOUNDS_SELECT:
            row['after'] += MODEL_OWNERS+['placement-fit', HAIR_WOUNDS_BUILD]
        if row['id'] == 'source:art/props/body-marks/core_filling.py':
            row['sources'].append('standards/yukkuri-library/drafts/body-marks/hair-wounds/recipe.json')
        if row['id'] == 'source:'+JUNK_HEADWEAR:
            row['after'] += MODEL_OWNERS+['placement-fit']
        if row['id'] == 'source:'+TOILET+'/build.py':
            row['after'] += MODEL_OWNERS+['placement-fit', 'motion-corrections']
        if row['id'] in BLOCK_KIT_READERS:
            row['sources'] += ['standards/yukkuri-library/drafts/block-props/', 'standards/yukkuri-library/drafts/item-icons/',
                               'art/props/item-icons/', 'standards/yukkuri-library/drafts/operation-tools/icons.py',
                               'standards/yukkuri-library/drafts/care-props/supplies.py', 'art/props/palette.json']
            row['after'].append('source:'+ITEM_ICONS)
        if row['id'] in CARE_PROP_READERS:
            row['sources'].append('standards/yukkuri-library/drafts/care-props/')
        if row['id'] == 'runtime-models':
            row['auto'] = False  # historical recipe refuses the selected rounded models
        if row['id'] == 'ecology-audio':
            row['pythonpath'] = '.local/python-audio'
        if row['id'] == 'prop-mesh-lint':
            row['after'] += ['peripheral-assets', 'living-assets', 'family-assets', 'house-assets']
        if row['id'] == 'face-layer-lint':
            row['after'] += MODEL_OWNERS+['ecology-expressions']
        if row['id'] in INPUT_LEDGERS:
            row['input_ledger'] = INPUT_LEDGERS[row['id']]
            row['sources'] += list(read(ROOT/row['input_ledger'])['inputs'])
    cfg = read(ROOT/LORE/'recipe.json')
    for name in cfg['export_families']:
        rows.append(exporter(name, LORE+'/author.py', [LORE+'/'], ['placement-fit'], args=('--family', name)))
    unknown = set(OUTPUTS)-{row['id'] for row in rows}-{'registries'}  # 'registries' is export.py's own rebuild step
    if unknown:
        raise ValueError('OUTPUTS names exporters that do not exist: '+', '.join(sorted(unknown)))
    return {row['id']: row for row in rows}


def ordered(rows, selected, dependencies=True):
    result, visiting = [], set()
    chosen = set(selected)
    if dependencies:
        stack = list(selected)
        while stack:
            ident = stack.pop()
            for dep in rows[ident]['deps']:
                if dep not in chosen:
                    chosen.add(dep)
                    stack.append(dep)
    def visit(ident):
        if ident in visiting:
            raise ValueError('Dependency cycle: '+ident)
        if ident in result:
            return
        visiting.add(ident)
        if dependencies:
            for dep in rows[ident]['deps']:
                visit(dep)
            for dep in rows[ident].get('after', []):
                if dep in chosen:
                    visit(dep)
        visiting.remove(ident)
        result.append(ident)
    for ident in selected:
        visit(ident)
    return [rows[key] for key in result]


def changed_files(rev):
    # Include committed changes from rev, staged/unstaged changes and untracked sources.
    def git(*args):
        return subprocess.check_output(['git', *args], cwd=ROOT).decode('utf-8').split('\0')
    return set(git('diff', '--name-only', '-z', rev, '--')+
               git('ls-files', '--others', '--exclude-standard', '-z'))-{''}


def affected(rows, files):
    selected = {key for key, row in rows.items() if row.get('auto', True) and any(
        f.startswith(p) if p.endswith('/') else f == p for f in files for p in row['sources'])}
    # Consumers must rebuild when a producer changes too.
    while True:
        more = {key for key, row in rows.items() if row.get('auto', True) and
                selected.intersection([*row['deps'], *row.get('after', [])])}
        if more <= selected:
            return selected
        selected |= more


def _stamp_owner(path):
    """Return exporter id when path is a per-family stamp file under STAMP_DIR, else None."""
    prefix = STAMP_DIR + '/'
    if not (path.startswith(prefix) and path.endswith('.json')):
        return None
    rest = path.removeprefix(prefix).removesuffix('.json')
    return 'source:' + rest.removeprefix('source/') if rest.startswith('source/') else rest


def _pure_lore_families():
    cfg = read(ROOT/LORE/'recipe.json')
    return [name for name, data in cfg['export_families'].items()
            if not data.get('birth_pose') and not data.get('side_profile')]


def output_owners(paths):
    """Exporter ids for these generated paths, each with the paths it answers for. A path no exporter writes is
    hand-edited: it raises so the caller stops instead of overwriting a person's file."""
    owners, unknown = {}, []
    for path in paths:
        stamp_id = _stamp_owner(path)
        if stamp_id is not None:
            found = [stamp_id]
        else:
            found = [ident for ident, patterns in OUTPUTS.items()
                     if any(path == pattern or (pattern.endswith('/') and path.startswith(pattern)) for pattern in patterns)]
        if not found:
            unknown.append(path)
        for ident in found:
            owners.setdefault(ident, []).append(path)
    if unknown:
        raise ValueError('hand-edited (no exporter writes): ' + ', '.join(unknown))
    return owners


def declared(path, idents):
    """True when one of these exporters writes this repository path."""
    stamp_id = _stamp_owner(path)
    if stamp_id is not None:
        if stamp_id in idents:
            return True
        if 'motion-corrections' in idents and stamp_id in _pure_lore_families():
            return True
        return False
    return any(path == pattern or (pattern.endswith('/') and path.startswith(pattern))
               for ident in idents for pattern in OUTPUTS.get(ident, ()))


def rerun(root, idents):
    """Re-run the exporters behind these outputs in one call: dependency order and the registry rebuild included."""
    families = sorted(ident for ident in idents if ident != 'registries')
    args = ['--family='+name for name in families] if families else ['--registries']
    return subprocess.run([sys.executable, str(root/'scripts/export.py'), *args], cwd=root,
                          env={**os.environ, 'PYTHONUTF8': '1'}).returncode


def town_authors(directory):
    for path in sorted(directory.glob('author_*.py')):
        module = import_module(path.stem)
        if hasattr(module, 'POOL_ENTRIES'):
            yield module


def run(row, check, logs):
    start = time.monotonic()
    effective_check = check or row['id'] in READONLY_ROWS
    if check and row['check'] is None:
        status, detail = 'NO CHECK', row['note'] or 'Exporter has no read-only check.'
    elif not (ROOT/row['path']).is_file():
        status, detail = 'MISSING', row['path']
    else:
        command = [sys.executable if row['path'].endswith('.py') else 'node', row['path'], *row['args']]
        if effective_check and row['check']:
            command += list(row['check'])
        logs.mkdir(parents=True, exist_ok=True)
        log = logs/(re.sub(r'[^a-zA-Z0-9_-]', '_', row['id'])+'.log')
        with log.open('w', encoding='utf-8', newline='\n') as stream:
            try:
                environment = {**os.environ, 'PYTHONUTF8': '1', 'PYTHONDONTWRITEBYTECODE': '1'}
                if 'pythonpath' in row:
                    environment['PYTHONPATH'] = str(shared_checkout(ROOT)/row['pythonpath'])+os.pathsep+environment.get('PYTHONPATH', '')
                environment = trace_environment(environment, trace_folder(logs, row['id']))
                process = subprocess.run(command, cwd=ROOT, stdout=stream, stderr=subprocess.STDOUT,
                                         env=environment)
                failed = process.returncode != 0
                if row['id'] == 'human-world' and (check or not failed):
                    command = [sys.executable, TOWN+'/check_town.py', *([] if check else ['--export'])]
                    process = subprocess.run(command, cwd=ROOT, stdout=stream, stderr=subprocess.STDOUT,
                                             env=environment)
                    failed |= process.returncode != 0
                status = 'FAIL' if failed else 'PASS'
            except OSError as error:
                stream.write(str(error)+'\n')
                status = 'FAIL'
        detail = str(log)
        if row['id'] == 'motion-corrections':
            # Surface the per-clip cache split so a package sees when it recompiled every form-clip.
            for line in log.read_text(encoding='utf-8', errors='replace').splitlines():
                if line.startswith('motion cache:'):
                    print(f"  {line}", flush=True)
    result = dict(id=row['id'], status=status, seconds=round(time.monotonic()-start, 3), detail=detail)
    print(f"{row['id']}: {status} {result['seconds']:.3f}s {detail}", flush=True)
    return result


def _stamp_after_pass(rows, row, snap, logs, stamped=None):
    """Refresh this row's stamp from the read trace of the run that just passed. motion-corrections compiled the
    pure-clip lore families in that same run, so it also restamps those whose stamp no longer holds (a family's own
    passing run, which traces only that family, wins when it already stamped it in this invocation)."""
    if row['check'] is None:  # no read-only check to stamp against (legacy builders stay NO CHECK)
        return
    snap = RepoSnapshot(ROOT) if snap is None else snap
    trace = load_trace(trace_folder(logs, row['id']), ROOT)
    if trace is None:
        print(f"{row['id']}: no read trace; stamp not written", flush=True)
        return
    write_stamp(ROOT, row, snap, OUTPUTS, trace=trace)
    stamped = set() if stamped is None else stamped
    stamped.add(row['id'])
    if row['id'] == 'motion-corrections':
        for fam in _pure_lore_families():
            held = check_stamp(ROOT, rows[fam], snap, OUTPUTS) if fam in rows else None
            if fam in rows and fam not in stamped and (held is None or held[0] != 'PASS'):
                write_stamp(ROOT, rows[fam], snap, OUTPUTS, trace=trace)


def _check_or_fallback(row, snap, logs):
    start = time.monotonic()
    hit = check_stamp(ROOT, row, snap, OUTPUTS)
    if hit is not None:
        status, detail = hit
        result = dict(id=row['id'], status=status, seconds=round(time.monotonic()-start, 3), detail=detail)
        print(f"{row['id']}: {status} {result['seconds']:.3f}s {detail}", flush=True)
        return result
    if row['check'] is None:
        return run(row, True, logs)
    print(f"{row['id']}: no stamp yet; falling back to --verify", flush=True)
    result = run(row, True, logs)
    result['detail'] = f"no stamp (fallback --verify); {result['detail']}"
    return result


def main():
    server.below_normal_priority()
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('command', nargs='?', choices=['motion'])
    ap.add_argument('clips', nargs='*')
    select = ap.add_mutually_exclusive_group()
    select.add_argument('--family', action='append')
    select.add_argument('--changed', nargs='?', const='HEAD', metavar='REV')
    select.add_argument('--rebuild-motion', action='store_true')
    select.add_argument('--register', type=Path, metavar='ENTRY')
    select.add_argument('--registries', action='store_true')
    select.add_argument('--import-registries', action='store_true')
    mode = ap.add_mutually_exclusive_group()
    mode.add_argument('--check', action='store_true', help='Fast stamp check (PASS/STALE/MODIFIED; falls back to --verify when unstamped)')
    mode.add_argument('--verify', action='store_true', help='Full re-render compare (writes/refreshes stamp on PASS)')
    mode.add_argument('--write', action='store_true', help='Run selected exporters in write mode and refresh their stamps')
    ap.add_argument('--dry-run', action='store_true', help='Inspect --register destinations and fingerprints without writing')
    ap.add_argument('--jobs', type=int, default=1, help='Concurrent independent read-only checks/verifications (default: 1)')
    ap.add_argument('--full', action='store_true', help='Force motion compilation without cache reuse')
    ap.add_argument('--list', action='store_true')
    ap.add_argument('--beats', type=Path)
    ap.add_argument('--model', nargs='+', default=['reimu'], help='Models to preview/check; family export runs once')
    ap.add_argument('--metrics', default='tilt', help='Beat metrics (tilt,pass,wet,gap,held); hard body and requested contact failures gate export')
    ap.add_argument('--context', type=Path, help='Explicit pose evidence JSON for additional metrics')
    ap.add_argument('--water', type=float)
    ap.add_argument('--contact', type=float, metavar='TOL',
                    help='motion: also check the root-driven lowest point between keys (motion_gate.contact_gate), model units')
    ap.add_argument('--report', type=Path, default=ROOT/'.local/reports/export/results.json')
    args = ap.parse_args()
    readonly = args.check or args.verify
    args.model = [name for value in args.model for name in value.split(',')]
    if args.dry_run and not args.register:
        ap.error('--dry-run requires --register')
    if args.jobs < 1 or (args.jobs != 1 and not readonly):
        ap.error('--jobs must be positive and requires --check or --verify for concurrent execution')
    args.report = args.report.resolve()
    if args.beats:
        args.beats = args.beats.resolve()
    if args.context:
        args.context = args.context.resolve()
    rows = table()
    if args.full:
        rows['motion-corrections']['args'] = (*rows['motion-corrections']['args'], '--full')
    if args.list:
        for row in rows.values():
            print(f"{row['id']} | {row['path']} | check={row['check']} | requires={','.join(row['deps'])} | after={','.join(row.get('after', []))} | inputs={row.get('input_ledger', '')} | changed={'auto' if row.get('auto', True) else 'manual'} | {row['note']}")
        return 0
    from export_registry import registries, register, import_registries, prepare_export, finish_export
    if args.register:
        if readonly:
            ap.error('--register cannot be combined with --check or --verify')
        register(ROOT, read(args.register), dry_run=args.dry_run)
        return 0
    if args.import_registries:
        if readonly:
            ap.error('--import-registries cannot be combined with --check or --verify')
        import_registries(ROOT)
        return 0
    if args.registries:
        registries(ROOT, readonly)
        return 0
    if args.command:
        if not args.clips or not args.beats:
            ap.error('motion requires clips and --beats')
        if set(args.metrics.split(','))-{'tilt', 'pass', 'wet', 'gap', 'held'}:
            ap.error('motion beats support per-frame metrics; use pose_check.py --frames for temporal metrics')
        args.check = readonly
        return motion(args, rows)
    selected = args.family
    if args.changed is not None:
        selected = sorted(affected(rows, changed_files(args.changed)))
        if 'motion-corrections' in selected:
            families = read(ROOT/LORE/'recipe.json')['export_families']
            selected = [key for key in selected if key not in families or
                        families[key].get('birth_pose') or families[key].get('side_profile')]
    elif args.rebuild_motion:
        selected = ['motion-corrections'] + [name for name, data in read(ROOT/LORE/'recipe.json')['export_families'].items()
                                           if data.get('birth_pose') or data.get('side_profile')]
    elif not selected:
        if not readonly:
            ap.error('select --family, --changed or --rebuild-motion (use --list to see families)')
        selected = list(rows)
    unknown = set(selected)-rows.keys()
    if unknown:
        ap.error('Unknown families: '+', '.join(sorted(unknown)))
    results = []
    failed = set()
    fail_statuses = ('FAIL', 'MISSING', 'BLOCKED', 'STALE', 'MODIFIED')
    checks = ordered(rows, selected)
    logs = args.report.parent/(args.report.stem+'-logs')
    snap = RepoSnapshot(ROOT)
    stamped = set()
    if args.jobs > 1:
        from concurrent.futures import ThreadPoolExecutor
        # Checkers/verifiers never publish producer outputs, so dependencies do not impose
        # execution order. Keep the report in declared order despite completion order.
        def worker(row):
            return _check_or_fallback(row, snap, logs) if args.check else run(row, True, logs)
        with ThreadPoolExecutor(max_workers=args.jobs) as pool:
            results = list(pool.map(worker, checks))
        if args.verify:
            # Stamp afterwards and in dependency order: a consumer records the stamp of the producer it follows.
            stamped = set()
            for row, res in zip(checks, results):
                if res['status'] == 'PASS':
                    _stamp_after_pass(rows, row, snap, logs, stamped)
        failed = {r['id'] for r in results if r['status'] in fail_statuses}
        checks = []
    for row in checks:
        # Independent checks always run, even when a producer check fails.
        if not readonly and failed.intersection([*row['deps'], *row.get('after', [])]):
            result = dict(id=row['id'], status='BLOCKED', seconds=0, detail='Failed dependency')
            print(f"{row['id']}: BLOCKED 0s Failed dependency", flush=True)
        elif args.check:
            result = _check_or_fallback(row, snap, logs)
        elif args.verify:
            result = run(row, True, logs)
            if result['status'] == 'PASS':
                _stamp_after_pass(rows, row, snap, logs, stamped)
        else:
            is_readonly_row = row['id'] in READONLY_ROWS
            before = None if is_readonly_row else prepare_export(ROOT)
            result = run(row, False, logs)
            if not is_readonly_row:
                finish_export(ROOT, before)
            if result['status'] == 'PASS':
                snap.refresh()
                _stamp_after_pass(rows, row, snap, logs, stamped)
        results.append(result)
        if result['status'] in fail_statuses:
            failed.add(row['id'])
    if not readonly:
        registries(ROOT, False)
    else:
        try:
            registries(ROOT, True)
            results.append(dict(id='registries', status='PASS', seconds=0, detail='Aggregate matches shards'))
        except ValueError as error:
            results.append(dict(id='registries', status='FAIL', seconds=0, detail=str(error)))
            failed.add('registries')
    write(args.report, results)
    return int(bool(failed))


def motion(args, rows):
    # Reuse preview's parser: the exact same seconds feed rendering and pose metrics.
    from preview import beat_times
    times = beat_times(args)
    cfg = read(ROOT/LORE/'recipe.json')
    import runpy
    members = {name: data['clips'] if 'clips' in data else runpy.run_path(str(ROOT/LORE/data['clip_source']))[data['clip_field']]
               for name, data in cfg['export_families'].items()}
    # The later clip revisions replace lore clips of the same name (motion_gate.exported), so their builders own these names.
    members = {'source:'+TOILET+'/build.py': read(ROOT/TOILET/'recipe.json')['clips'],
               'house-ecology': read(ROOT/'art/source/house-ecology-presentation/recipe.json')['clips'], **members}
    # Predator flight and perch clips are authored with the species, then copied into the runtime models.
    members['predator-assets'] = [c for c in read(ROOT/'standards/yukkuri-library/subspecies/predator/assembled/remilia/animation-rig.json')['clips']
                                  if c.startswith('predator_')]
    chains = {'predator-assets': ['source:'+PREDATOR_AUTHOR, 'predator-assets']}
    families = []
    for clip in args.clips:
        matches = [name for name, clips in members.items() if clip in clips]
        if not matches:
            raise ValueError('No declared family for clip: '+clip)
        families += matches[:1]
    for name in dict.fromkeys(families):
        from export_registry import prepare_export, finish_export
        for step in chains.get(name, [name]):
            if args.check and rows[step]['check'] is None:
                continue
            before = prepare_export(ROOT) if not args.check else None
            logs = args.report.parent/(args.report.stem+'-logs')
            result = run(rows[step], args.check, logs)
            if not args.check:
                finish_export(ROOT, before)
                if result['status'] == 'PASS':
                    _stamp_after_pass(rows, rows[step], None, logs)
            if result['status'] != 'PASS':
                return 1
    failed = 0
    # Faces ride on the clips: a new or edited timeline must meet FACE-MOTION.md (the baseline holds the old offenders).
    if subprocess.run([sys.executable, 'scripts/check_face_fit.py', '--check'], cwd=ROOT).returncode:
        failed = 1
    from motion_gate import body_gate, contact_gate
    for clip, model in product(args.clips, args.model):
        try:
            if body_gate(ROOT, model, clip):
                failed = max(failed, 1)
            if getattr(args, 'contact', None) is not None and contact_gate(ROOT, model, clip, args.contact):
                failed = max(failed, 1)
        except (ValueError, OSError, KeyError) as error:
            print(f'{clip}/{model}: body check error: {error}', flush=True)
            failed = 2
        topic = 'motion-'+clip.replace('_', '-')+'-'+model.replace('_', '-')
        subprocess.run([sys.executable, 'scripts/preview.py', 'strip', topic, '--model', model,
                        '--clip', clip, '--beats', str(args.beats)], cwd=ROOT, check=True)
        if not (ROOT/'scripts/pose_check.py').exists():
            print('REMAINING: pose_check.py is not on this checkout; G2 metrics not run.', flush=True)
            return 1
        folder = args.report.parent/'motion'/clip/model
        folder.mkdir(parents=True, exist_ok=True)
        requests = []
        metrics = []
        for metric in args.metrics.split(','):
            if metric in ('pass', 'gap', 'held') and not args.context:
                print(f'{clip}/{model}: {metric} SKIPPED (no --context)', flush=True)
            elif metric == 'wet' and args.water is None and not args.context:
                print(f'{clip}/{model}: wet SKIPPED (no --water or --context)', flush=True)
            else:
                metrics.append(metric)
        for i, t in enumerate(times):
            request = dict(model=model, clip=clip, t=str(t), metric=metrics,
                           pose_out=str(folder/f'pose-{i:03}.jsonl'))
            if args.context:
                request['context'] = read(args.context)
            if args.water is not None:
                request['water'] = args.water
            requests.append(request)
        # G2 supports one time or a uniform range, so its JSON-line service preserves
        # arbitrary storyboard beats without rounding them onto a uniform grid.
        result = subprocess.run([sys.executable, 'scripts/pose_check.py', '--serve'], cwd=ROOT,
                                input=''.join(json.dumps(r, allow_nan=False)+'\n' for r in requests),
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, encoding='utf-8')
        (folder/'metrics.jsonl').write_text(result.stdout, encoding='utf-8', newline='\n')
        (folder/'stderr.log').write_text(result.stderr, encoding='utf-8', newline='\n')
        if result.returncode:
            print(f'{clip}/{model}: pose input/check error; see {folder}', flush=True)
            failed = 2
            continue
        responses = [json.loads(line) for line in result.stdout.splitlines() if line.strip()]
        if len(responses) != len(times) or any('error' in row for row in responses):
            errors = sorted({row['error'] for row in responses if 'error' in row})
            print(f'{clip}/{model}: pose service error: {errors}; received {len(responses)}/{len(times)} beats; see {folder}', flush=True)
            failed = 2
            continue
        counts = {}
        for t, response in zip(times, responses):
            for row in response['results']:
                counts[row['verdict']] = counts.get(row['verdict'], 0)+1
                if row['verdict'] == 'fail' and row.get('metric') in ('pass', 'gap', 'held'):
                    print(f'FAIL {clip}/{model} t={t:g}s {json.dumps(row, ensure_ascii=False)}', flush=True)
                    failed = max(failed, 1)
        print(f'{clip}/{model}: pose report {counts}; {folder}', flush=True)
        if counts.get('error'):
            failed = 2
    return failed


if __name__ == '__main__':
    try:
        sys.exit(main())
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        print(f'export: {error}', file=sys.stderr)
        sys.exit(1)
