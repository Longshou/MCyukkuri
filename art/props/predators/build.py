"""Predator twig nest and its frame stages (care-props/wild.py, vanilla texture references) and detached copies of the
selected predator bonnets. The finished nest is a prop mesh (CareBlock renderer); the frame stages are native block models
(no renderer) whose twigs sample the vanilla oak and spruce log sides.

--check is read-only: it compares every output with the files on disk and fails on a stale output this exporter removed."""
from pathlib import Path
import argparse,sys,json,hashlib
ROOT=Path(__file__).resolve().parents[3]
LIB=ROOT/'standards/yukkuri-library'
sys.path[:0]=[str(LIB/'subspecies/predator'),str(LIB/'ecology/house-yukkuri'),str(LIB),str(LIB/'drafts/care-props'),str(ROOT/'scripts')]
from mesh_geometry import vertices
from asset_export_checks import check_output
import wild
ASSETS=ROOT/'src/main/resources/assets/mcyukkuri'
DATA=ROOT/'src/main/resources/data/mcyukkuri'
SOURCE=Path(__file__).resolve().parent
STALE=(SOURCE/'assembled/predator_nest_frame/texture.png',ASSETS/'textures/block/predator_nest_frame.png')   # the block-style frame atlas
def dumps(d):return (json.dumps(d,ensure_ascii=False,separators=(',',':'))+'\n').encode('utf-8')
def outputs():
    out,index={},{}
    for ident in ('remilia','flandre'):
        folder=LIB/'subspecies/predator/assembled'/ident;name=ident+'_bonnet'
        bb=json.loads((folder/(ident+'.bbmodel')).read_text(encoding='utf-8'))
        flat,parts=[],[]
        for e in bb['elements']:
            if not e['name'].startswith('predator_cap_'):continue
            vv=vertices(e,256);parts.append(dict(name=e['name'],start=len(flat)//8,count=len(vv)//8));flat.extend(vv)
        model=dumps(dict(format=1,units_per_block=16,vertices=flat,parts=parts,bounds=[[min(flat[k::8]),max(flat[k::8])] for k in range(3)]))
        out[SOURCE/'assembled'/name/(name+'.mesh.json')]=out[ASSETS/'yukkuri_props'/(name+'.json')]=model
        out[ASSETS/'textures/props'/(name+'.png')]=(folder/'textures/neutral.png').read_bytes()
        out[ASSETS/'models/item'/(name+'.json')]=dumps(dict(parent='minecraft:builtin/entity',textures={'particle':'mcyukkuri:props/'+name}))
        index[name]=dict(mesh='art/props/predators/assembled/'+name+'/'+name+'.mesh.json',sha256=hashlib.sha256(model).hexdigest())
    # wp-aerie-block: the 2x2 canopy aerie (promoted from wp-pred-nest-family's draft; frame stages stay 1x1 for now).
    nest=wild.predator_nest_large()
    mesh=dumps(nest.mesh())
    out[SOURCE/'assembled/predator_nest/predator_nest.mesh.json']=out[ASSETS/'yukkuri_props/predator_nest.json']=mesh
    out[SOURCE/'assembled/predator_nest/predator_nest.bbmodel']=dumps(nest.bbmodel())
    out[SOURCE/'assembled/predator_nest/texture.png']=out[ASSETS/'textures/props/predator_nest.png']=nest.png()
    # The 2x2 mesh needs the same display scale-down as the other large nests (large_wild_nest), not the old 1x1 defaults.
    out[ASSETS/'models/item/predator_nest.json']=dumps(dict(parent='minecraft:builtin/entity',gui_light='front',
        textures={'particle':'mcyukkuri:props/predator_nest'},
        display={'gui':{'rotation':[25,225,0],'translation':[0,0,0],'scale':[0.85,0.85,0.85]},
                 'ground':{'translation':[0,3,0],'scale':[0.25,0.25,0.25]},
                 'fixed':{'scale':[0.4,0.4,0.4]},
                 'thirdperson_righthand':{'rotation':[0,0,0],'translation':[0,3,0],'scale':[0.25,0.25,0.25]},
                 'firstperson_righthand':{'rotation':[0,0,0],'translation':[0,2,0],'scale':[0.3,0.3,0.3]}}))
    index['predator_nest']=dict(mesh='art/props/predators/assembled/predator_nest/predator_nest.mesh.json',sha256=hashlib.sha256(mesh).hexdigest())
    # The unfinished nest: a plain block (no block entity renderer) drawn by native models, one per twigs value.
    frames=wild.predator_nest_frames()
    variants={}
    for n,frame in enumerate(frames,1):
        model=dumps(frame);name=f'predator_nest_frame_{n}'
        out[ASSETS/'models/block'/(name+'.json')]=model;variants[f'twigs={n}']={'model':'mcyukkuri:block/'+name}
        index[name]=dict(model='src/main/resources/assets/mcyukkuri/models/block/'+name+'.json',sha256=hashlib.sha256(model).hexdigest())
    out[ASSETS/'blockstates/predator_nest_frame.json']=dumps({'variants':variants})
    counts=[{'function':'minecraft:set_count','count':n,'add':False,'conditions':[{'condition':'minecraft:block_state_property',
             'block':'mcyukkuri:predator_nest_frame','properties':{'twigs':str(n)}}]} for n in range(2,len(frames)+1)]
    out[DATA/'loot_table/blocks/predator_nest_frame.json']=dumps({'type':'minecraft:block','pools':[{'rolls':1,'entries':[{'type':'minecraft:item',
        'name':'minecraft:stick','functions':counts}],'conditions':[{'condition':'minecraft:survives_explosion'}]}]})
    out[ASSETS/'yukkuri_props/predators-index.json']=dumps({k:v for k,v in index.items() if 'mesh' in v})
    # wp-aerie-block: a real 2x2 LargeNestBlock footprint (life/LargeNestBlock "large_predator_nest"), same scheme as
    # large_wild_nest: one model for all four parts (the block entity renderer draws the real geometry), the loot keyed
    # on part 0 so breaking any corner of the 2x2 drops the sticks exactly once.
    out[ASSETS/'models/block/predator_nest.json']=dumps({'textures':{'particle':'mcyukkuri:props/predator_nest'},'elements':[]})
    out[ASSETS/'blockstates/predator_nest.json']=dumps({'variants':{f'part={n}':{'model':'mcyukkuri:block/predator_nest'} for n in range(4)}})
    out[DATA/'loot_table/blocks/predator_nest.json']=dumps({'type':'minecraft:block','pools':[{'rolls':1,'entries':[{'type':'minecraft:item',
        'name':'minecraft:stick','functions':[{'function':'minecraft:set_count','count':7}]}],
        'conditions':[{'condition':'minecraft:survives_explosion'},{'condition':'minecraft:block_state_property',
            'block':'mcyukkuri:predator_nest','properties':{'part':'0'}}]}]})
    out[DATA/'recipe/predator_nest.json']=dumps({'type':'minecraft:crafting_shaped','category':'misc','pattern':['S S','SWS','SSS'],'key':{'S':{'item':'minecraft:stick'},'W':{'item':'minecraft:wheat'}},'result':{'id':'mcyukkuri:predator_nest','count':1}})
    out[SOURCE/'provenance.json']=dumps({'status':'pending_confirmation','source':'build.py; drafts/care-props/wild.py; selected predator cap elements','outputs':index})
    return out
def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--check',action='store_true');args=parser.parse_args()
    out=outputs()
    changed=[p for p,v in out.items() if not check_output(p,v)]+[p for p in STALE if p.exists()]
    if args.check:
        if changed:raise SystemExit('Predator exports differ: '+', '.join(p.relative_to(ROOT).as_posix() for p in changed))
        print('Predator nest and bonnets match.');return
    for p in changed:
        if p in out:p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(out[p])
        else:
            p.unlink()
            if not any(p.parent.iterdir()):p.parent.rmdir()
    print(f'Two selected bonnets, the twig nest and its seven frame stages exported; {len(changed)} files written or removed.')
if __name__=='__main__':main()
