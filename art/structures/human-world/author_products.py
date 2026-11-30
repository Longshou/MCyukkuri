"""Original native pixel assets for the four rank badges (16 x 16 source, shared by the item, the worn decal and the handbook)."""
from pathlib import Path
import io,json,hashlib,sys
ROOT=Path(__file__).resolve().parents[3]
sys.path.insert(0,str(ROOT/'scripts'));sys.path.insert(0,str(ROOT/'art/props/badges'))
import author_badges
from asset_export_checks import preserve_equivalent_png
ART=Path(__file__).parent/'products'
ASSET=ROOT/'src/main/resources/assets/mcyukkuri'
def write(path,data):path.parent.mkdir(parents=True,exist_ok=True);path.write_text(json.dumps(data,indent=2)+'\n',encoding='utf-8',newline='\n')
def write_bytes(path,data):
    path.parent.mkdir(parents=True,exist_ok=True)
    if not path.is_file() or path.read_bytes()!=data:path.write_bytes(data)
def write_png(path,image):
    stream=io.BytesIO();image.save(stream,format='PNG')
    data=preserve_equivalent_png(path,stream.getvalue())
    write_bytes(path,data)
    return data
def export():
    records={}
    for name in ['bronze_yukkuri_badge','silver_yukkuri_badge','gold_yukkuri_badge','platinum_yukkuri_badge']:
        im=author_badges.badge(name.split('_')[0])
        source=ART/(name+'.png');source_data=write_png(source,im);target=ASSET/'textures/item'/source.name
        write_bytes(target,source_data)
        write(ASSET/'models/item'/f'{name}.json',{'parent':'minecraft:item/generated','textures':{'layer0':'mcyukkuri:item/'+name}})
        records[name]={'source':source.relative_to(ROOT).as_posix(),'target':target.relative_to(ROOT).as_posix(),'sha256':hashlib.sha256(source_data).hexdigest()}
    write(ART/'manifest.json',{'status':'pending_visual_approval','author':'Original procedural pixel art; no external source pixels.','assets':records})
    return records
if __name__=='__main__':export()
