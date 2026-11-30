"""Build and verify the automated processing plant art: 8 effect blocks (incl. loading arm, rail, trolley + claw models), 5 §9 items/props, Study B structure, and lang keys."""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
from runtime_model_fingerprint import matches_model_fingerprint

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
DATA = ROOT / 'src/main/resources/data/mcyukkuri'
MANIFEST = ROOT / 'art/structures/human-world/factory-exports.json'
TEXT_SUFFIXES = {'.java', '.json', '.py'}

LANG_KEYS = {
    'zh_cn': {
        'block.mcyukkuri.brood_restraint': '固定产台',
        'block.mcyukkuri.stasis_chiller': '假死定型台',
        'block.mcyukkuri.press_vat': '敞口压榨槽',
        'block.mcyukkuri.dry_brush_cleaner': '干式滚刷除尘机',
        'block.mcyukkuri.auto_shaver': '自动环形剃毛机',
        'block.mcyukkuri.trauma_chamber': '镜音控甜台',
        'block.mcyukkuri.loading_arm': '装载吊臂',
        'block.mcyukkuri.loading_arm_rail': '吊臂导轨',
        'entity.mcyukkuri.arm_claw': '吊爪',
        'block.mcyukkuri.sweet_lure_box': '甜食群捕笼',
        'block.mcyukkuri.small_yukkuri_manju': '小油库里馒头（可放置）',
        'block.mcyukkuri.large_yukkuri_manju': '大油库里馒头（可放置）',
        'item.mcyukkuri.small_yukkuri_manju': '小油库里馒头',
        'item.mcyukkuri.large_yukkuri_manju': '大油库里馒头',
        'item.mcyukkuri.orange_juice_drip': '橙汁点滴',
        'item.mcyukkuri.anti_non_yukkuri_medicine': '非油症预防药',
        'item.mcyukkuri.sweet_lure_box': '甜食群捕笼',
        'item.mcyukkuri.manju.tier.ordinary': '普通档',
        'item.mcyukkuri.manju.tier.sweetened': '甜化档',
        'item.mcyukkuri.manju.tier.rich': '浓甜档',
        'item.mcyukkuri.manju.tier.supreme': '极甜档',
    },
    'en_us': {
        'block.mcyukkuri.brood_restraint': 'Brood Restraint Cradle',
        'block.mcyukkuri.stasis_chiller': 'Stasis Chiller',
        'block.mcyukkuri.press_vat': 'Open Press Vat',
        'block.mcyukkuri.dry_brush_cleaner': 'Dry Brush Cleaner',
        'block.mcyukkuri.auto_shaver': 'Auto Ring Shaver',
        'block.mcyukkuri.trauma_chamber': 'Mirror & Horn Sweetening Booth',
        'block.mcyukkuri.loading_arm': 'Loading Arm',
        'block.mcyukkuri.loading_arm_rail': 'Loading Arm Rail',
        'entity.mcyukkuri.arm_claw': 'Arm Claw',
        'block.mcyukkuri.sweet_lure_box': 'Multi-Catch Sweet Trap',
        'block.mcyukkuri.small_yukkuri_manju': 'Small Yukkuri Manju Block',
        'block.mcyukkuri.large_yukkuri_manju': 'Large Yukkuri Manju Block',
        'item.mcyukkuri.small_yukkuri_manju': 'Small Yukkuri Manju',
        'item.mcyukkuri.large_yukkuri_manju': 'Large Yukkuri Manju',
        'item.mcyukkuri.orange_juice_drip': 'Orange Juice Drip',
        'item.mcyukkuri.anti_non_yukkuri_medicine': 'Anti-Non-Yukkuri Medicine',
        'item.mcyukkuri.sweet_lure_box': 'Multi-Catch Sweet Trap',
        'item.mcyukkuri.manju.tier.ordinary': 'Plain',
        'item.mcyukkuri.manju.tier.sweetened': 'Sweetened',
        'item.mcyukkuri.manju.tier.rich': 'Rich Sweet',
        'item.mcyukkuri.manju.tier.supreme': 'Supreme Sweet',
    },
    'ja_jp': {
        'block.mcyukkuri.brood_restraint': '固定産台',
        'block.mcyukkuri.stasis_chiller': '仮死定着台',
        'block.mcyukkuri.press_vat': '開放圧搾槽',
        'block.mcyukkuri.dry_brush_cleaner': '乾式ロール清掃機',
        'block.mcyukkuri.auto_shaver': '自動リング剃毛機',
        'block.mcyukkuri.trauma_chamber': '鏡音糖度調整ブース',
        'block.mcyukkuri.loading_arm': '積み込みアーム',
        'block.mcyukkuri.loading_arm_rail': '積み込みアームレール',
        'entity.mcyukkuri.arm_claw': '吊りクロー',
        'block.mcyukkuri.sweet_lure_box': '甘味集団捕獲ケージ',
        'block.mcyukkuri.small_yukkuri_manju': '小ゆっくりまんじゅう（設置）',
        'block.mcyukkuri.large_yukkuri_manju': '大ゆっくりまんじゅう（設置）',
        'item.mcyukkuri.small_yukkuri_manju': '小ゆっくりまんじゅう',
        'item.mcyukkuri.large_yukkuri_manju': '大ゆっくりまんじゅう',
        'item.mcyukkuri.orange_juice_drip': 'オレンジジュース点滴',
        'item.mcyukkuri.anti_non_yukkuri_medicine': '非ゆ症予防薬',
        'item.mcyukkuri.sweet_lure_box': '甘味集団捕獲ケージ',
        'item.mcyukkuri.manju.tier.ordinary': '並',
        'item.mcyukkuri.manju.tier.sweetened': '甘口',
        'item.mcyukkuri.manju.tier.rich': '濃甘',
        'item.mcyukkuri.manju.tier.supreme': '極甘',
    },
}

TRACKED_PATHS = (
    'art/props/factory-machines/build.py',
    'art/props/factory-items/build.py',
    'art/structures/human-world/author_factory.py',
    'scripts/export_factory_art.py',
    'src/main/resources/data/mcyukkuri/structure/factory_plant.nbt',
)


def _load(rel_path, mod_name):
    path = ROOT / rel_path
    spec = importlib.util.spec_from_file_location(mod_name, path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def _matches(path, data, digest):
    return (
        hashlib.sha256(data).hexdigest() == digest
        or (path.suffix in TEXT_SUFFIXES and matches_model_fingerprint(data, digest))
    )


def main(check=False):
    machines = _load('art/props/factory-machines/build.py', 'factory_machines_build')
    items = _load('art/props/factory-items/build.py', 'factory_items_build')
    factory = _load('art/structures/human-world/author_factory.py', 'author_factory')

    if check:
        errors = []
        machines.check()
        items.export(check=True)
        try:
            factory.check_factory()
        except AssertionError as exc:
            errors.append(f'factory structure: {exc}')
        if not MANIFEST.is_file():
            errors.append(f'Missing {MANIFEST.relative_to(ROOT).as_posix()}')
        else:
            record = json.loads(MANIFEST.read_text(encoding='utf-8'))
            for rel, digest in record.get('files', {}).items():
                p = ROOT / rel
                if not p.is_file() or not _matches(p, p.read_bytes(), digest):
                    errors.append(rel)
        for lang, keys in LANG_KEYS.items():
            actual = json.loads((ASSETS / f'lang/{lang}.json').read_text(encoding='utf-8'))
            errors.extend(f'{lang}:{k}' for k, v in keys.items() if actual.get(k) != v)
        if errors:
            raise SystemExit('Factory art assets differ: ' + ', '.join(errors))
        print(f'Factory art sources and exports match ({len(TRACKED_PATHS)} tracked files + machines/items/lang).')
        return 0

    machines.export()
    items.export(check=False)
    try:
        factory.check_factory()
    except AssertionError as exc:
        raise SystemExit(f'Factory structure checks failed: {exc}')
    factory.export()

    for lang, keys in LANG_KEYS.items():
        lang_path = ASSETS / f'lang/{lang}.json'
        data = json.loads(lang_path.read_text(encoding='utf-8'))
        data.update(keys)
        lang_path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf-8', newline='\n')

    previous = json.loads(MANIFEST.read_text(encoding='utf-8')) if MANIFEST.is_file() else {'files': {}}
    files = {}
    for rel in TRACKED_PATHS:
        p = ROOT / rel
        content = p.read_bytes()
        recorded = previous.get('files', {}).get(rel)
        files[rel] = recorded if recorded and _matches(p, content, recorded) else hashlib.sha256(content).hexdigest()
    MANIFEST.write_text(json.dumps({'files': files}, indent=2) + '\n', encoding='utf-8', newline='\n')
    print('Factory art exported: 8 machines + trolley and claw models, 5 §9 items/props, factory_plant.nbt, and lang keys.')
    return 0


if __name__ == '__main__':
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--check', action='store_true')
    raise SystemExit(main(ap.parse_args().check))
