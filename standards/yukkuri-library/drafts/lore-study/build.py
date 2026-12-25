"""Build the remaining lore-study headgear drafts on top of the live placement-fit styles, in this worktree's .local only.

build.py [--model NAME ...] writes .local/tmp/lore/src/main/resources/... so preview.py or compare_poses.cjs can inspect
the unpromoted drafts (Reimu's flared bow and Chen's pillow cap, solid ears and dark tails) without touching live assets.
Patchouli's soft cap graduated to ../../presentation/placement-fit/styles/patchouli.py."""
import argparse
import hashlib
import json
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path
from PIL import Image

HERE = Path(__file__).resolve().parent
LIBRARY = HERE.parents[1]
FIT = LIBRARY/'presentation/placement-fit'
STYLES = FIT/'styles'
ROOT = HERE.parents[3]
LIVE = ROOT/'src/main/resources/assets/mcyukkuri'
OUT = ROOT/'.local/tmp/lore'
sys.path[:0] = [str(HERE), str(STYLES), str(ROOT/'scripts')]

SEAT_JS = r"""
const fs = require('fs'), path = require('path'), crypto = require('crypto');
const [fitDir, subDir, assetsDir, chosenJson, outFile] = process.argv.slice(1);
const {author, encode} = require(path.join(fitDir, 'author.cjs'));
const recipe = JSON.parse(fs.readFileSync(path.join(fitDir, 'recipe.json'), 'utf8'));
const formsRecipe = JSON.parse(fs.readFileSync(path.join(subDir, 'recipe.json'), 'utf8'));
const chosen = new Set(JSON.parse(chosenJson));
const rootBase = f => formsRecipe.forms[f].base_form ? rootBase(formsRecipe.forms[f].base_form) : formsRecipe.forms[f].base;
const needed = new Set([...chosen]);
for (const f of chosen) if (formsRecipe.forms[f]) needed.add(rootBase(f));
const sha = b => crypto.createHash('sha256').update(b).digest('hex');
const models = {};
for (const [id, entry] of Object.entries(recipe.models)) {
    if (!needed.has(id)) continue;
    const bytes = fs.readFileSync(path.join(assetsDir, 'yukkuri', id + '.json')), model = JSON.parse(bytes);
    models[id] = {base_sha256: sha(bytes), ...encode(model, author(model, entry).work)};
}
for (const [form, spec] of Object.entries(formsRecipe.forms)) {
    if (!chosen.has(form)) continue;
    const base = rootBase(form);
    const bytes = fs.readFileSync(path.join(assetsDir, 'yukkuri', form + '.json')), model = JSON.parse(bytes);
    const changed = new Set(), tails = spec.tail_parts || [];
    for (let level = form; level;) {
        const derived = JSON.parse(fs.readFileSync(path.join(subDir, 'assembled', level, 'derived.json'), 'utf8'));
        for (const op of ['added_parts', 'collapsed_parts', 'reshaped_parts'])
            for (const name of derived.operations[op] || []) changed.add(name);
        level = derived.base_form;
    }
    const index = new Map(model.parts.map((p, i) => [p.name, i]));
    const baseFit = models[base];
    const parts = baseFit.parts.filter(p => !changed.has(p.name) && !tails.some(t => p.name.startsWith(t)) && index.has(p.name))
        .map(p => ({...p, part_index: index.get(p.name)}));
    models[form] = {base_sha256: sha(bytes), parts, bone_pivots: baseFit.bone_pivots};
}
fs.writeFileSync(outFile, JSON.stringify(models));
"""


def stamp_atlases(form, sheet, dst_dir):
    dst_dir.mkdir(parents=True, exist_ok=True)
    if sheet.width > 128:
        mask = Image.new('L', sheet.size)
        mask.paste(255, (0, 3*sheet.height//4, sheet.width, sheet.height))
    else:
        mask = sheet.getchannel('A')
    for src in sorted((LIVE/'textures/entity'/form).glob('*.png')):
        if src.name.startswith('remains_'):
            shutil.copy2(src, dst_dir/src.name)
            continue
        atlas = Image.open(src).convert('RGBA')
        atlas.paste(sheet, mask=mask)
        atlas.save(dst_dir/src.name)


def main():
    import importlib.util
    import compact
    import forms
    import kit

    spec = importlib.util.spec_from_file_location('styles_build', STYLES/'build.py')
    styles_build = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(styles_build)

    defaults = [f for f in styles_build.STYLES
                if f.split('_')[0] in forms.KINDS and not f.startswith('house_') and not f.endswith('_bean')]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--model', nargs='+', default=defaults)
    args = parser.parse_args()
    chosen = [m for m in args.model if m in styles_build.STYLES]
    if not chosen:
        raise SystemExit(f'No styled form among {args.model}')

    with tempfile.TemporaryDirectory(prefix='lore-seat-') as tmp:
        seated_path = Path(tmp)/'seated.json'
        subprocess.run(
            ['node', '-e', SEAT_JS, str(FIT), str(LIBRARY/'subspecies/rare-forms'), str(LIVE),
             json.dumps(chosen), str(seated_path)],
            cwd=ROOT, check=True,
        )
        seated = json.loads(seated_path.read_text(encoding='utf-8'))

    faces = json.loads((LIBRARY/'expressions/runtime.json').read_text(encoding='utf-8'))['models']
    stage = OUT/'src/main/resources/assets/mcyukkuri'
    (stage/'yukkuri').mkdir(parents=True, exist_ok=True)
    (stage/'yukkuri_presentation').mkdir(parents=True, exist_ok=True)

    fit_file = stage/'yukkuri_presentation/placement_fit.json'
    merged = json.loads((fit_file if fit_file.is_file() else LIVE/'yukkuri_presentation/placement_fit.json')
                        .read_text(encoding='utf-8'))

    for form in chosen:
        fit = seated[form]
        model_src = LIVE/'yukkuri'/f'{form}.json'
        shutil.copy2(model_src, stage/'yukkuri'/f'{form}.json')
        model = json.loads(model_src.read_text(encoding='utf-8'))
        atlas = Image.open(ROOT/faces[form]['neutral_source']).convert('RGBA')
        style = styles_build.STYLES[form]
        h = kit.Hair(form, compact.KINDS[form] if style is compact else style, model, {p['name']: p for p in fit['parts']})
        style.cut(h)
        h.check_closed()
        styles_build.dress(h, style, atlas)
        if hasattr(style, 'finish'):
            style.finish(h)
        done = forms.refine(h, model, h.fits, forms.MOUNTS['variants'].get(form), form)
        sheet = styles_build.place(h, atlas)
        styles_build.bind(h, fit)
        if done:
            entries = {p['part_index']: p for p in fit['parts']}
            for idx, raw in enumerate(model['parts']):
                name = raw['name']
                if name in done and not h.parts.get(name):
                    entries[idx] = dict(part_index=idx, name=name, inplace=False, vertices=[], weights=[], indices=[])
            fit['parts'] = [entries[i] for i in sorted(entries)]
        merged['models'][form] = fit
        stamp_atlases(form, sheet, stage/'textures/entity'/form)
        print(f'{form}: {len(fit["parts"])} fitted parts ({len(done)} lore-study slots), sha256={hashlib.sha256(model_src.read_bytes()).hexdigest()[:10]}')

    fit_file.write_text(json.dumps(merged, separators=(',', ':')), encoding='utf-8')
    print(f'Wrote {fit_file.relative_to(ROOT).as_posix()}')


if __name__ == '__main__':
    main()
