"""Build the playable alternate forms in an isolated, editable model study."""
from functools import cache
from pathlib import Path
from PIL import Image, ImageChops
import json
import shutil
import sys
from unittest.mock import patch

import author
from author import ASSETS, SOURCE, ROOT, preview
from hair import Hair, hairstyle, stepped_fringe, rear
from finish import material, swatch, shape, panel

STAGE = ROOT/'.local/tmp/variant-models'
OUT = ROOT/'.local/tmp/variant-review'
TOPIC = 'variant-study'
MODELS = ('marisa','marisa_tsumuri','marisa_kotatsu','reimu_wasa','reimu_deibu','reimu_wasa_deibu',
          'house_reimu','house_marisa','chen_longtail','chen_roundtail','myon_redeye',
          'reimu_sparse','marisa_sparse','reimu_face','marisa_face','reimu_bean','marisa_bean')
EXTRA = ('shell_', 'wasa_', 'rear_side_hair_', 'house_hair_', 'house_bang_', 'house_temple_',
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


def fabric(study,name,base):
    if study.form=='marisa_kotatsu' and name.startswith(('brim_','hat_','bow_')):
        if name in ('hat_taper_1','hat_taper_2','brim_center'):
            return base,'wood'
        return base,'check' if base[1]<140 else 'trim'
    if name.startswith('shell_'):
        return base,'lip' if 'rim' in name or 'spike' in name else 'shell'
    if name.startswith('bean_braid_rim'):
        return base,'trim'
    return material(study.species,name,base)


def tile(base,style):
    if style not in ('wood','check','lip','shell'):
        return swatch(base,style)
    image = Image.new('RGBA',(16,16))
    for i in range(16):
        for j in range(16):
            if style=='wood':
                shift = -22 if j in (0,15) else 13 if j==1 else -8 if (j+i//8)%5==0 else 0
            elif style=='check':
                shift = (13 if i%8<3 else -5)+(12 if j%8<3 else -4)
                if i%8==3 or j%8==3:
                    shift -= 9
            else:
                shift = -12 if j>13 else 10 if j in (1,2) else 0
                if i in (3,4,10) and j in range(2,8):
                    shift += 12 if style=='lip' else 6
            image.putpixel((i,j),tuple(max(0,min(255,c+shift)) for c in base)+(255,))
    return image


def sculpt(study,n,rows,mount):
    if n==mount:
        return rows
    axes = list(zip(*rows))[:3]
    lo,hi = min(axes[1]),max(axes[1])
    mid = (min(axes[0])+max(axes[0]))/2
    rigid_box = len(rows)==36 and len({r[5:] for r in rows})==1 and all(len(set(a))==2 for a in axes)
    if study.form=='reimu_sparse' and n.startswith('bow_tail_'):
        # Ease the loose ribbons away from the strands while keeping their roots sewn in.
        return [(x,y,z+.32*min(1,max(0,(8.9-y)/1.45)),*rest) for x,y,z,*rest in shape(n,rows,mount)]
    if study.form=='marisa_kotatsu' and n.startswith(('brim_','hat_','bow_')):
        # These slots contain a tabletop and futon, not the witch hat.
        if not rigid_box or n=='brim_center':
            return rows
        return panel(rows,.26 if n in ('hat_taper_1','hat_taper_2') else .14,1,.7)
    if n.startswith(('bean_bang_', 'bang_', 'back_lock_')) or n.startswith('wasa_') and '_spray_' in n:
        # Keep each fitted root and each sparse gap. Narrow the bottom cut
        # and bring its leading face forward without adding another strand.
        return [(x+(mid-x)*(.22 if y<lo+.24*(hi-lo) else .02),y,
                 z+(.085 if 'back' in n else -.09)*max(0,1-(y-lo)/max(.01,hi-lo)),*rest)
                for x,y,z,*rest in rows]
    if n.startswith('house_bang_'):
        lock = int(n.split('_')[2])
        depth = (.026,.012,.032,.054,.032,.012,.026)[lock]
        return [(x,y,z-depth,*rest) for x,y,z,*rest in rows]
    if n.startswith('shell_'):
        return panel(rows,.11,.90,.7) if rigid_box and 'spike' in n else rows
    if n.startswith(('house_', 'wasa_', 'bean_')) or '_house_fit_' in n:
        return rows
    if study.form.startswith('house_') or study.form.endswith('_bean'):
        # A fixed adult bevel would consume the little cuff or hat tier.
        if rigid_box and n.startswith(('hat_', 'bow_', 'brim_')):
            return panel(rows,.065,.94 if n.startswith('hat_taper') else 1,.55)
        return rows
    return shape(n,rows,mount)


def mapping(study,name,extent):
    if name.startswith('house_') or '_house_fit_' in name:
        extent[1]=(2.65,1.35) if name.startswith('house_bang') else (1.45,2.6)
    elif name.startswith(('wasa_left_mass','wasa_right_mass')):
        extent[1]=(2,6.7)
    elif name.startswith('shell_coil_'):
        extent[1]=(5,18)


def pack(study,files,size):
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


def build():
    author.STAGE,author.OUT,author.MODELS = STAGE,OUT,MODELS
    def read(path):
        return shared(path) if path.parent.name=='yukkuri_presentation' else direct(path)
    direct=preview.read
    shared=cache(direct)
    with patch.object(preview,'read',read):
        author.build(sys.modules[__name__])
    for rel in ('yukkuri_presentation/hull_bounds/aquatic_basin_hat_turned.json','yukkuri_presentation/aquatic_hull.json'):
        src=SOURCE/ASSETS/rel
        if src.exists():
            dst=STAGE/ASSETS/rel
            dst.parent.mkdir(parents=True,exist_ok=True)
            shutil.copyfile(src,dst)
    preview.write_json(STAGE/ASSETS/'variant-ids.json',list(MODELS))
    from basin import build as basin
    basin(STAGE/ASSETS,author.LIB)


if __name__=='__main__':
    build()
