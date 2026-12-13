"""Build the playable alternate forms in an isolated, editable model study."""
from functools import cache
from pathlib import Path
from PIL import Image, ImageChops
import json
import shutil
import sys
from unittest.mock import patch

import author
import compact
import kotatsu
from author import ASSETS, SOURCE, ROOT, preview
from hair import Hair, hairstyle, stepped_fringe, rear
from finish import material, swatch, shape, panel
from soft_hair import shape_hair

STAGE = ROOT/'.local/tmp/variant-models'
OUT = ROOT/'.local/tmp/variant-review'
TOPIC = 'variant-study'
MODELS = ('marisa','marisa_tsumuri','marisa_kotatsu','reimu_wasa','reimu_deibu','reimu_wasa_deibu',
          'house_reimu','house_marisa','chen_longtail','chen_roundtail','myon_redeye',
          'reimu_sparse','marisa_sparse','reimu_face','marisa_face','reimu_bean','marisa_bean')
EXTRA = ('wasa_', 'rear_side_hair_', 'house_hair_', 'house_bang_', 'house_temple_',
         'bean_bang_', 'bean_hair_', 'bean_braid_', 'bang_', 'back_lock_')


def profile(name):
    family = name.split('_')[0] if not name.startswith('house_') else name[6:]
    if name.endswith(('_sparse','_bean')) or name.startswith('house_'):
        hair = Hair(family)
    elif name=='reimu_deibu':
        hair = Hair(family)
        stepped_fringe(hair)
        rear(hair)
        # Preserve the pointed scalp. Only the roots converge above the cut.
        for part,faces in hair.parts.items():
            if part.startswith('bang_'):
                for triangle in faces:
                    for i,(x,y,z,u,v) in enumerate(triangle):
                        a = max(0,(y-7.93)/1.45)
                        inset = (1,.947,.961,1,.961,.947,1)[int(part[-1])]
                        triangle[i] = (x*inset*(1-.12*a),y+.51*a,z+.42*a,u,v)
    else:
        hair = hairstyle(family)
    hair.form = name
    return hair


SOFT = ('reimu_wasa','reimu_deibu','reimu_wasa_deibu')


def detail(study,model,fits):
    study.rigid=set()
    study.joins={}
    if study.form.startswith('house_') or study.form.endswith('_bean'):
        compact.dress(study,model)
    if study.form in SOFT:
        shape_hair(study,model,fits)
    if study.form=='marisa_kotatsu':
        kotatsu.weave(study,model)


def fabric(study,name,base):
    if study.form in ('house_reimu','reimu_bean') and name.startswith('bow_outer_'):
        return (205,34,55),'fold'
    if study.form in ('marisa','house_marisa','marisa_tsumuri','marisa_bean'):
        # Braid exposed below the boat brim, shell and smaller hats.
        part=name.split('_house_fit_')[0]
        if part.startswith('braid_lock_lobe_'):
            return (239,187,83),'plait' if int(part[-1])%2 else 'cross'
        if part.startswith('braid_lock_core'):
            return (211,149,57),'strand'
        if part=='braid_lock_bow_knot':
            return (255,246,217),'star'
        if part.startswith('braid_lock_bow_loop'):
            return (255,246,217),'satin'
    if name in study.joins:
        return (44,40,46),'lock'
    if study.form=='marisa_kotatsu' and name in kotatsu.FIXED:
        return kotatsu.fabric(name)
    if name.startswith('bean_braid_rim'):
        return base,'trim'
    return material(study.species,name,base)


def tile(base,style):
    if style in ('plait','cross'):
        image=Image.new('RGBA',(16,16))
        for y in range(16):
            for x in range(16):
                lane=(x if style=='plait' else 15-x)+y//2
                shift=(12 if lane%8<3 else -9) + (16 if 4<=y<=6 else -18 if y>=13 else 0)
                if y in (5,6) and lane%8<3: shift+=18
                image.putpixel((x,y),tuple(min(255,c+shift) for c in base)+(255,))
        return image
    if style=='lock':
        from soft_hair import grain
        return grain()
    if style in ('walnut','rail','binding','sash'):
        return kotatsu.tile(base,style)
    return swatch(base,style)


def sculpt(study,n,rows,mount):
    if n==mount:
        return rows
    axes = list(zip(*rows))[:3]
    lo,hi = min(axes[1]),max(axes[1])
    mid = (min(axes[0])+max(axes[0]))/2
    if n in study.joins:
        ends=study.joins[n]
        return [(ends[int(y>(lo+hi)/2)][int(x>mid)],y,z,*rest) for x,y,z,*rest in rows]
    rigid_box = len(rows)==36 and len({r[5:] for r in rows})==1 and all(len(set(a))==2 for a in axes)
    if study.form=='reimu_sparse' and n.startswith('bow_tail_'):
        # Ease the loose ribbons away from the strands while keeping their roots sewn in.
        return [(x,y,z+.32*min(1,max(0,(8.9-y)/1.45)),*rest) for x,y,z,*rest in shape(n,rows,mount)]
    if study.form=='marisa_kotatsu' and n in kotatsu.FIXED:
        return kotatsu.bolster(n,rows)
    if n.startswith(('bang_', 'back_lock_')):
        # Keep each fitted root and each sparse gap. Narrow the bottom cut
        # and bring its leading face forward without adding another strand.
        return [(x+(mid-x)*(.22 if y<lo+.24*(hi-lo) else .02),y,
                 z+(.085 if 'back' in n else -.09)*max(0,1-(y-lo)/max(.01,hi-lo)),*rest)
                for x,y,z,*rest in rows]
    if n.startswith(('house_', 'wasa_', 'bean_')) or '_house_fit_' in n:
        return rows
    if study.form.startswith('house_') or study.form.endswith('_bean'):
        if rigid_box and n.startswith('bow_'):
            return panel(rows,.065,1,.55)
        return rows
    return shape(n,rows,mount)


def mapping(study,name,extent):
    if name.startswith('braid_lock_') and '_house_fit_' in name:
        return
    if name.startswith('house_') or '_house_fit_' in name:
        extent[1]=(2.65,1.35) if name.startswith('house_bang') else (1.45,2.6)
    elif name in study.joins:
        extent[1]=(.93,8.2)


def pack(study,files,size,model):
    atlas = Image.new('RGBA',(size,size))
    if size==128:
        # House and bean faces already occupy the bottom of their atlases.
        # Reserve complete expression rectangles including their transparent
        # pixels, and the parked triangles at (127,47).
        occupied = Image.new('L',atlas.size)
        occupied.paste(255,(0,0,size,25))
        occupied.paste(255,(126,46,128,48))
        for path in files:
            occupied = ImageChops.lighter(occupied,Image.open(path).convert('RGBA').getchannel('A'))
        for side in (8,6,4):
            coords = [(i,j) for i in range(0,size-side+1,side) for j in range(0,size-side+1,side)
                      if not occupied.crop((i,j,i+side,j+side)).getbbox()]
            if len(coords)>=study.tiles:
                break
        assert len(coords)>=study.tiles
        for i,(x,y) in enumerate(coords[:study.tiles]):
            a,b=i%16*16,i//16*16
            atlas.paste(study.strip.crop((a,b,a+16,b+16)).resize((side,side),Image.Resampling.NEAREST),(x,y))
        for faces in study.parts.values():
            for tri in faces:
                for k,(x,y,z,u,v,*weights) in enumerate(tri):
                    s,t=u*256,v*256-192
                    i,j=coords[int(s//16)+16*int(t//16)]
                    tri[k]=(x,y,z,(i+.5+(s%16-.5)*(side-1)/15)/size,
                            (j+.5+(t%16-.5)*(side-1)/15)/size,*weights)
    else:
        atlas.paste(study.strip.resize((size,size//4),Image.Resampling.NEAREST),(0,3*size//4))
    study.strip=atlas
    if study.form=='house_marisa':
        compact.line_brim(study,model)


def build():
    author.STAGE,author.OUT,author.MODELS = STAGE,OUT,MODELS
    def read(path):
        return shared(path) if path.parent.name=='yukkuri_presentation' else direct(path)
    direct=preview.read
    shared=cache(direct)
    with patch.object(preview,'read',read):
        author.build(sys.modules[__name__])
    # Both views must use the original prop. Its UVs lie entirely in
    # the unchanged area of the Marisa atlas.
    for rel in ('yukkuri_presentation/hull_bounds/aquatic_basin_hat_turned.json','yukkuri_presentation/aquatic_hull.json',
                'yukkuri_props/aquatic_basin_hat.json','yukkuri_props/aquatic_basin_hat_turned.json'):
        src=SOURCE/ASSETS/rel
        dst=STAGE/ASSETS/rel
        dst.parent.mkdir(parents=True,exist_ok=True)
        shutil.copyfile(src,dst)
        if rel.startswith('yukkuri_props/'):
            assert max(preview.read(src)['vertices'][4::8])<.75
    preview.write_json(STAGE/ASSETS/'variant-ids.json',list(MODELS))


if __name__=='__main__':
    build()
