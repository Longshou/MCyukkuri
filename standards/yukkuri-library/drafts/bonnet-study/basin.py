"""Aquatic Marisa wears the same cloth that becomes the hull. No changes to seats or the basin."""
from unittest.mock import patch
import importlib.util
import json
import numpy as np
from PIL import Image
from finish import swatch, panel


def build(assets, lib):
    location = lib/'interactions/aquatic-marisa-hat/export.py'
    spec = importlib.util.spec_from_file_location('aquatic_export',location)
    exporter = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(exporter)
    b = exporter.B
    assert not b.check_inside()
    atlas_path=assets/'textures/entity/marisa/neutral.png'
    atlas=Image.open(atlas_path).convert('RGBA')
    cells={}
    for i,(key,cell) in enumerate(b.CELLS.items()):
        x,y=cell
        base=atlas.getpixel((x+8,y+8))[:3]
        tile=swatch(base,'trim' if key=='band' else 'cloth')
        cells[key]=(i*16,240)
        atlas.paste(tile,cells[key])
    for name,base in [('outer',(255,245,223)),('knot',(233,226,214))]:
        cells[name]=(len(cells)*16,240)
        atlas.paste(swatch(base,'fold' if name=='outer' else 'trim'),cells[name])

    def weave(key,j):
        x,y=cells[key]
        left=1 if j%2 else 14
        right=15-left
        return (np.array([[left,15],[right,15],[right,0],[left,0]])+[x+.5,y+.5])/256

    def bevel(rings):
        # Ease the outer edge of each tier into a short inset. Leave the entire
        # lining, keel, and support/waterline rings at their measured positions.
        new=[]
        for i,r in enumerate(rings):
            if i in (10,12,14,16):
                new.append(dict(r,y=r['y']-.16,cell=rings[i-1]['cell']))
                r=dict(r,r=r['r']-.15)
            new.append(r)
        return new

    old_worn=b.worn_rings
    land=b.land_parts
    def trims(prefixes):
        blocks=land(prefixes)
        for name,tris in blocks.items():
            if name==b.OUT['tip_base']:
                continue
            key='cloth' if name.startswith('hat_') else 'outer' if name.endswith(('inner','outer')) else 'knot'
            rows=[tuple(r) for r in tris.reshape(-1,8)]
            xyz=np.array(panel(rows,.15,.99,.7))[:,:3].reshape(-1,3,3)
            lo,span=xyz.min(axis=(0,1)),np.ptp(xyz,axis=(0,1))
            data=np.zeros((*xyz.shape[:2],8))
            data[:,:,:3]=xyz
            for t,face in enumerate(xyz):
                normal=np.cross(face[1]-face[0],face[2]-face[0])
                axes=[(2,1),(0,2),(0,1)][np.abs(normal).argmax()]
                st=((face-lo)/span)[:,axes]
                st[:,1]=1-st[:,1]
                data[t,:,3:5]=(np.array(cells[key])+.5+st*15)/256
            blocks[name]=data
        return blocks

    out=assets/'yukkuri_props'
    out.mkdir(parents=True,exist_ok=True)
    # Keep the body atlas unchanged. The hat uses its own local material in both poses.
    atlas.save(assets/'textures/entity/marisa/basin.png')
    with patch.object(b,'cell_uv',weave), patch.object(b,'worn_rings',lambda:bevel(old_worn())), \
            patch.object(b,'land_parts',trims):
        for key,parts in [(exporter.WORN_ID,b.worn_parts()),(exporter.HULL_ID,b.placed_parts())]:
            data=json.loads(exporter.prop(parts))
            stock=json.loads((b.ASSETS/'yukkuri_props'/(key+'.json')).read_bytes())
            assert np.allclose(data['bounds'],stock['bounds'],atol=.02), (key,data['bounds'],stock['bounds'])
            if key==exporter.HULL_ID:
                count=stock['parts'][0]['count']
                assert data['parts'][0]['count']==count
                for obj in (data,stock):
                    assert np.isfinite(obj['vertices']).all()
                def surface(obj):
                    return np.array(obj['vertices']).reshape(-1,8)[:count,:3]
                assert np.array_equal(surface(data),surface(stock))
            for part in data['parts']:
                part['texture']='mcyukkuri:textures/entity/marisa/basin.png'
            (out/(key+'.json')).write_text(json.dumps(data,separators=(',',':')),encoding='utf8')
            print(key,data['bounds'],len(data['vertices'])//8)
