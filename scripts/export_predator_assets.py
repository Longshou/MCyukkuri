"""Export the two selected predator models without re-exporting other species.

    python export_predator_assets.py            # writes snapshots, runtime models, textures, provenance and the ledger
    python export_predator_assets.py --check    # compares the same computed outputs with the existing files, writes nothing
"""
from pathlib import Path
import base64
import copy
import json
import sys

ROOT=Path(__file__).resolve().parents[1]
LIB=ROOT/'standards/yukkuri-library'
SOURCE=LIB/'subspecies/predator'
ASSETS=ROOT/'src/main/resources/assets/mcyukkuri'
OUT=ROOT/'art/source/standard-runtime'
PREVIEW=ROOT/'art/source/predator-runtime'
PREVIEW_DATA=ROOT/'.local/previews/predator-runtime'
sys.path[:0]=[str(SOURCE),str(LIB/'ecology/house-yukkuri'),str(LIB)]
from author_species import read,sha,weights_for
from mesh_geometry import vertices


def relative(path):return path.relative_to(ROOT).as_posix()


CHECK=False


def put(path,data):
    """Copy bytes into an export, or in --check mode assert the existing file already holds them."""
    if CHECK:assert path.read_bytes()==data,'Outdated predator export: '+relative(path)
    else:path.parent.mkdir(parents=True,exist_ok=True);path.write_bytes(data)


def put_json(path,value,pretty=False,trailing_newline=False):
    text=json.dumps(value,ensure_ascii=False,indent=2 if pretty else None,separators=None if pretty else (',',':'),allow_nan=False)+('\n' if trailing_newline else '')
    if CHECK:assert path.read_text(encoding='utf-8')==text,'Outdated predator export: '+relative(path)
    else:path.parent.mkdir(parents=True,exist_ok=True);path.write_text(text,encoding='utf-8',newline='\n')


def update_body_geometry(models):
    """Export remilia/flandre body bounds and mamu outlet into the shared body_geometry resource."""
    site=read(LIB/'body-standard/anatomy.json')['surface_site']
    target=ASSETS/'yukkuri_presentation/body_geometry.json'
    data=read(target)
    variants=data.setdefault('variants',{})
    for ident,model in models.items():
        p=next(part for part in model['parts'] if part['name']=='predator_body_surface')
        v=model['vertices'][p['start']*8:(p['start']+p['count'])*8]
        bounds=[[min(v[k::8]),max(v[k::8])] for k in range(3)]
        variants[ident]={'bounds':bounds,'height':bounds[1][1]-bounds[1][0],'outlet':site,'form_scale':model.get('form_scale',1)}
    put_json(target,data,pretty=True,trailing_newline=True)


def load_curved_expression_patches(model):
    """Remap the standard body's baked curved expression_patches onto a predator model by face_* part name."""
    marisa=read(LIB/'assembled/marisa/runtime.model.json')
    src_parts={i:p for i,p in enumerate(marisa['parts'])}
    dst_parts={p['name']:(i,p) for i,p in enumerate(model['parts']) if p['name'].startswith('face_')}
    verts=model['vertices']
    remapped={}
    for face,edits in marisa['expression_patches'].items():
        mapped=[]
        for edit in edits:
            sp=src_parts[edit['index']]
            di,dp=dst_parts[sp['name']]
            pv=edit['vertices']
            assert dp['count']==sp['count'] and len(pv)==dp['count']*8,f'face patch mismatch: {face}/{sp["name"]}'
            for k in range(0,len(pv),8):
                assert abs(pv[k+3]-verts[dp['start']*8+k+3])<=1e-6 and abs(pv[k+4]-verts[dp['start']*8+k+4])<=1e-6,f'face patch UV mismatch: {face}/{sp["name"]}'
            mapped.append({'index':di,'vertices':[round(v,7) if idx%8<3 else v for idx,v in enumerate(pv)]})
        remapped[face]=mapped
    return remapped


def export(ident):
    source=SOURCE/'assembled'/ident
    bbpath=source/(ident+'.bbmodel');rigpath=source/'animation-rig.json'
    bb=read(bbpath);rig=copy.deepcopy(read(rigpath))
    names={b['name']:i for i,b in enumerate(rig['bones'])}
    # Each element carries its own bone; a rig authored for another element list must fail, not shift every later part.
    groups=[e['bone'] for e in bb['elements']]
    if rig['groups']!=groups or rig['element_vertex_counts']!=[len(vertices(e,256))//8 for e in bb['elements']]:
        raise SystemExit(f'{relative(bbpath)} and {relative(rigpath)} disagree on elements; rerun author_species.py')
    flat=[];weights=[];parts=[]
    for e,group in zip(bb['elements'],groups):
        vv=vertices(e,256);start=len(weights)
        for i in range(0,len(vv),24):
            a=[vv[i+8+k]-vv[i+k] for k in range(3)];b=[vv[i+16+k]-vv[i+k] for k in range(3)]
            n=[a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]]
            if sum(n[k]*vv[i+5+k] for k in range(3))<0:vv[i+8:i+24]=vv[i+16:i+24]+vv[i+8:i+16]
        weights.extend(weights_for(e,group,names,vv))
        flat.extend(round(v,7) for v in vv)
        parts.append(dict(name=e['name'],start=start,count=len(vv)//8,anatomy=group.removeprefix('anatomy_') if group.startswith('anatomy_') else ''))
        if e['name'].startswith('face_'):parts[-1]['feature_bone']=names[group]
    clips={}
    for name,clip in rig['clips'].items():
        clips[name]=dict(duration=clip['duration'],loop=clip['loop'],tracks=[dict(bone=names[bone],channel=channel,
            keys=[[float(t),*value] for t,value in sorted(keys.items(),key=lambda pair:float(pair[0]))])
            for bone,channels in clip['tracks'].items() for channel,keys in channels.items()])
        for optional in ('parameters','markers','expression_spans','expression_yield'):
            if optional in clip:clips[name][optional]=clip[optional]
    behavior={k:clips.pop(k) for k in list(clips) if k.startswith('predator_')}
    model=dict(format=1,id=ident,units_per_block=16,house=False,texture_size=256,
               vertices=flat,weights=weights,parts=parts,bones=[dict(name=b['name'],parent=-1 if b['parent'] is None else names[b['parent']],pivot=b['pivot']) for b in rig['bones']],
               clips=clips,behavior_clips=behavior)
    model['expression_patches']=load_curved_expression_patches(model)
    target=OUT/ident;target.mkdir(parents=True,exist_ok=True)
    put(target/(ident+'.bbmodel'),bbpath.read_bytes())
    rig['vertex_weights']=weights;rig['binding_mode']='two_bone_linear_skinning'
    put_json(target/'animation-rig.json',rig);put_json(target/'runtime.model.json',model)
    runtime=ASSETS/'yukkuri'/(ident+'.json');put_json(runtime,model)
    textures={};records={}
    expressions=read(LIB/'ecology/house-yukkuri/config.json')['expressions']+['biting']
    for expression in expressions:
        original=source/'textures'/(expression+'.png');output=ASSETS/'textures/entity'/ident/(expression+'.png')
        put(output,original.read_bytes())
        put(target/'textures'/(expression+'.png'),original.read_bytes())
        textures[expression]='data:image/png;base64,'+base64.b64encode(original.read_bytes()).decode()
        records[expression]=dict(source=relative(original),runtime=relative(output),sha256=sha(output))
    record=dict(selected_model=relative(bbpath),selected_model_sha256=sha(bbpath),selected_rig=relative(rigpath),selected_rig_sha256=sha(rigpath),
                standard_motion_source=relative(rigpath),standard_motion_sha256=sha(rigpath),snapshot=relative(target/(ident+'.bbmodel')),
                rig=relative(target/'animation-rig.json'),runtime=relative(runtime),runtime_sha256=sha(runtime),geometry_identifier=ident,
                bone_count=len(model['bones']),clips=list(clips),behavior_clips=list(behavior),textures=records,shape_status='user_approved_predator_redesign',
                game_acceptance='not_executed',retargeting=dict(body='shared profile with continuous two-bone binding',wings='one articulated hinge per complete wing'))
    return model,textures,record


def main():
    global CHECK
    CHECK='--check' in sys.argv
    catalog={};records={}
    for ident in ('remilia','flandre'):
        model,textures,record=export(ident);catalog[ident]=dict(model=model,textures=textures);records[ident]=record
        print(ident,len(model['weights']),'vertices',len(model['clips']),'base clips',len(model['behavior_clips']),'flight clips')
    update_body_geometry({ident:entry['model'] for ident,entry in catalog.items()})
    if not CHECK:put_json(PREVIEW_DATA/'preview-data.json',catalog)
    put_json(PREVIEW/'provenance.json',dict(exporter=relative(Path(__file__)),exporter_sha256=sha(Path(__file__)),entities=records),True)
    ledger=ROOT/'art/runtime-sources.json';data=read(ledger)
    data['models']={**data.get('models',{}),**records};data['predator_preview']=relative(PREVIEW/'preview.html')
    if CHECK:
        assert read(ledger)==data,'Outdated predator registry: '+relative(ledger)
    else:
        from export_registry import save
        save(ledger,data)
    print('verified' if CHECK else 'exported',len(records),'predator models')


if __name__=='__main__':main()
