#!/usr/bin/env python3
"""Refresh the bean forms' face atlases; their body, skeleton and clips are authored here for export_bean_assets.py.

The ordinary runtime exports, their motion curves and approval records are read-only.
"""
from pathlib import Path
import argparse, copy, hashlib, io, json, math, sys, uuid

ROOT = Path(__file__).resolve().parents[1]
LIB = ROOT / 'standards/yukkuri-library'
OWN = LIB / 'subspecies/deficient'
OUT = ROOT / 'art/source/subspecies-runtime'
ASSETS = ROOT / 'src/main/resources/assets/mcyukkuri'
sys.path[:0] = [str(LIB / 'ecology/house-yukkuri'), str(LIB), str(OWN)]
from mesh_geometry import vertices, body_mesh, mesh
import bean_face, bean_hair
from export_ecology_expressions import IDS as ECOLOGY_EXPRESSIONS
import hair_swatches

def read(p): return json.loads(p.read_text(encoding='utf-8-sig'))
def save(p, value):
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(json.dumps(value, ensure_ascii=False, separators=(',', ':')), encoding='utf-8', newline='\n')
def sha(p): return hashlib.sha256(p.read_bytes()).hexdigest()
def rel(p): return p.relative_to(ROOT).as_posix()

def export_textures(ident, base, textures, resolution, stage=False, check=False):
    """Resolve every runtime expression explicitly; a missing expression is an error."""
    from PIL import Image
    expressions=list(dict.fromkeys(read(LIB/'ecology/house-yukkuri/config.json')['expressions']+ECOLOGY_EXPRESSIONS))
    approved={entry['id'] for entry in read(LIB/'provenance/standard-expressions.json')['entries']}
    selection=read(LIB/'expressions/runtime.json')['models'][ident]
    records={}
    for expr in expressions:
        source=textures/(expr+'.png')
        if expr=='angry':
            # The bean shares the house atlas. The angry slot comes from the composed face library.
            source=ASSETS/'textures/entity'/('house_'+base)/(expr+'.png')
        elif expr in ECOLOGY_EXPRESSIONS:
            source=ROOT/selection['retained_textures'][expr]
        if expr in ECOLOGY_EXPRESSIONS or expr=='angry':
            preset=read(LIB/'expressions/presets'/(expr+'.json'))
            assert preset['status']=='accepted' and not preset.get('geometry_offsets'), expr
            assert expr in approved, 'Unapproved expression: '+expr
        assert source.is_file(), 'Missing expression source: '+str(source)
        with Image.open(source) as atlas:
            atlas.load()
            assert atlas.size==(resolution['width'],resolution['height']), 'UV atlas size mismatch: '+str(source)
        snapshot=OUT/ident/'textures'/(expr+'.png')
        runtime=ASSETS/'textures/entity'/ident/(expr+'.png')
        data=source.read_bytes()
        if expr=='angry':
            buffer=io.BytesIO();hair_swatches.plain('house_'+base,Image.open(source)).save(buffer,format='PNG');data=buffer.getvalue()
        outputs={snapshot:data} if stage else {snapshot:data,runtime:hair_swatches.stamped(ident,data)}
        for target,content in outputs.items():
            if check:
                assert target.is_file() and target.read_bytes()==content, 'Missing or stale expression: '+str(target)
            else:
                target.parent.mkdir(parents=True,exist_ok=True);target.write_bytes(content)
        records[expr]={'source':rel(source),'sha256':hashlib.sha256(outputs[target]).hexdigest(),'snapshot':rel(snapshot),
                       'runtime':rel(runtime),'width':resolution['width'],'height':resolution['height']}
    return records
def all_points(element): return [element[k] for k in ('from','to','origin') if k in element]+(list(element['vertices'].values()) if element.get('type')=='mesh' else [])

def affine(element, scale, shift=(0,0,0)):
    for point in all_points(element):
        point[:] = [round(point[i]*scale[i]+shift[i],7) for i in range(3)]

def turn(element):
    """Half a turn about the vertical axis (x -> -x, z -> -z): a cube keeps its faces on the turned sides."""
    if element.get('type')=='mesh':
        for point in element['vertices'].values(): point[0],point[2]=-point[0],-point[2]
    for key in ('from','to','origin'):
        if key in element: element[key]=[-element[key][0],element[key][1],-element[key][2]]
    if 'from' in element and element.get('type')!='mesh':
        lo,hi=element['from'],element['to']
        element['from'],element['to']=[min(lo[i],hi[i]) for i in range(3)],[max(lo[i],hi[i]) for i in range(3)]
        faces=element.get('faces',{});swap={'north':'south','south':'north','east':'west','west':'east'}
        element['faces']={swap.get(k,k):v for k,v in faces.items()}
    if 'rotation' in element: element['rotation']=[-element['rotation'][0],element['rotation'][1],-element['rotation'][2]]

def body_part(name):
    return name.startswith(('soft_head_slice','upper_rear_slice','left_cheek_slice','right_cheek_slice','rump_'))

def author(base):
    selected = ROOT / 'art/source/standard-runtime' / base
    bb = read(selected / f'{base}.bbmodel'); rig = read(selected / 'animation-rig.json')
    recipe = read(OWN/'recipes.json')['shape_rules']['bean']
    pairs=[]
    for source, group in zip(bb['elements'], rig['groups']):
        e=copy.deepcopy(source); n=e['name']
        hair = 'hair' in n or 'bang' in n or n.startswith(('crown','tied_lock','side_lock','side_tip','hand_','braid_'))
        if n.startswith(('soft_head_slice','upper_rear_slice','left_cheek_slice','right_cheek_slice','rump_core_slice','rump_round_end_slice')):
            continue
        if body_part(n) or group.startswith('anatomy_'):
            if body_part(n):
                middle=(e['from'][1]+e['to'][1])/2
                q=max(0,min(1,middle/8.48)); width=recipe['lower_width']*(1-q)+recipe['upper_width']*q
                # Slice-local taper preserves original construction and root attachments.
                affine(e,[width,recipe['body_height'],recipe['depth']])
            else:
                # Organs keep their height above the ground (bottom-up), not the long body's proportion, and both
                # sit on the one front lower site like the standard body: the mamu is turned from the old rear site.
                site=recipe['organ_site']
                if group=='anatomy_mamu': turn(e)
                affine(e,[recipe['lower_width'],1,recipe['depth']],site['mamu_shift' if group=='anatomy_mamu' else 'peni_shift'])
        elif n.startswith('puff_'):
            affine(e,[.52,.52,recipe['depth']],[0,recipe['head_raise'],0])
        else:
            s=recipe['head_scale']
            affine(e,[s,s,recipe['depth']],[0,recipe['head_raise'],0])
            if hair:
                # Long rear hair is shortened at its root rather than draped down the whole bean.
                top=e['to'][1]
                for k in ('from','to'):
                    e[k][1]=top+(e[k][1]-top)*.65
        pairs.append((e,group))
    # A continuous ring mesh removes stair steps and the square torso silhouette.
    profile=[]; height=8.48*recipe['body_height']
    for i in range(49):
        q=i/48; y=q*height
        radius=(.76+.24*math.sin(min(1,q/.23)*math.pi/2))*(1-.46*q)
        if q>.90: radius*=math.sqrt(max(.035,1-((q-.90)/.102)**2))
        x=6*recipe['lower_width']*radius
        front=4.6*recipe['depth']*(.78+.22*min(1,q/.12))
        back=4.075*recipe['depth']*(.76+.24*math.sin(math.pi*q))
        if q>.94: front*=max(.35,1-(q-.94)*9);back*=max(.35,1-(q-.94)*9)
        profile.append([y,x,back,front])
    skin=next(e for e in bb['elements'] if e['name']=='soft_head_slice_0')
    surface=body_mesh(profile,skin);surface['name']='deficient_body_surface'
    surface['uuid']=str(uuid.uuid5(uuid.NAMESPACE_URL,base+'/deficient_body_surface'))
    pairs.insert(0,(surface,'body_stretch'))
    # Keep the established rear texture on the actual new skin, without a separate rear block.
    mark_points=[];mark_triangles=[];mark_uv=[]
    for j in range(17):
        y=.65+j*3.5/16; q=y/height; z=4.075*recipe['depth']*(.76+.24*math.sin(math.pi*q))+.006
        mark_points.extend([[-2.25,y,z],[2.25,y,z]])
    for j in range(16):
        a=j*2;b=a+1;c=a+3;d=a+2;v=96+j*32/16;V=v+32/16
        mark_triangles.extend([(a,b,c),(a,c,d)]);mark_uv.extend([[(96,128-v+96),(128,128-v+96),(128,128-V+96)],[(96,128-v+96),(128,128-V+96),(96,128-V+96)]])
    rear=mesh('bean_rear_mark',mark_points,mark_triangles,mark_uv);rear['uuid']=str(uuid.uuid5(uuid.NAMESPACE_URL,base+'/bean_rear_mark'))
    pairs.append((rear,'body_stretch'))
    r=recipe
    for bone in rig['bones']:
        n=bone['name']; p=bone['pivot']; q=max(0,min(1,p[1]/8.48))
        width=r['lower_width']*(1-q)+r['upper_width']*q
        if n.startswith('anatomy'):
            site=r['organ_site']; mamu=n.startswith('anatomy_mamu')
            if mamu: p=[-p[0],p[1],-p[2]]
            shift=site['mamu_shift' if mamu else 'peni_shift']
            bone['pivot']=[p[0]*r['lower_width']+shift[0],p[1]+shift[1],p[2]*r['depth']+shift[2]]
            # The organs ride the skin slice at the site, so the stroke shear and the body bends carry them.
            if n in ('anatomy_mamu','anatomy_peni'):
                bone['parent']=f"soft_head_slice_{int(min(31,max(0,site['height']/(8.48*r['body_height'])*32-.5)))}_bend"
        elif n in ('world_motion','root','body_motion','body_stretch') or 'slice_' in n or n.startswith('rump'):
            bone['pivot']=[p[0]*width,p[1]*r['body_height'],p[2]*r['depth']]
        else: bone['pivot']=[p[0]*r['head_scale'],p[1]*r['head_scale']+r['head_raise'],p[2]*r['depth']]
    pairs=bean_hair.author(pairs,rig,base,recipe)
    bb['elements']=[p[0] for p in pairs];rig['groups']=[p[1] for p in pairs]
    rig['element_vertex_counts']=[len(vertices(e,bb['resolution']['width']))//8 for e,g in pairs]
    rig.pop('vertex_weights',None)
    # Rebuild the editable hierarchy so removed hair elements cannot remain dangling.
    groups={}; roots=[]
    for bone in rig['bones']:
        groups[bone['name']]={'name':bone['name'],'origin':bone['pivot'],'rotation':[0,0,0],
            'uuid':str(uuid.uuid5(uuid.NAMESPACE_URL,base+'_bean/'+bone['name'])),'children':[]}
    for bone in rig['bones']:
        (roots if bone['parent'] is None else groups[bone['parent']]['children']).append(groups[bone['name']])
    for e,g in pairs: groups[g]['children'].append(e['uuid'])
    bb['outliner']=roots; bb['animations']=[]; bb['name']=base+'_bean'
    source=OWN/'assembled'/bb['name']; save(source/(bb['name']+'.bbmodel'),bb); save(source/'animation-rig.json',rig)
    textures=selected/'textures'
    return bb,rig,source/(bb['name']+'.bbmodel'),source/'animation-rig.json',textures

def export(ident, base, selection):
    bb,rig,bp,rp,textures=selection; names={b['name']:i for i,b in enumerate(rig['bones'])}
    flat=[]; weights=[]; parts=[]
    for e,g in zip(bb['elements'],rig['groups']):
        vv=vertices(e,bb['resolution']['width'])
        for i in range(0,len(vv),24):
            a=[vv[i+8+k]-vv[i+k] for k in range(3)]; b=[vv[i+16+k]-vv[i+k] for k in range(3)]
            n=[a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]]
            if sum(n[k]*vv[i+5+k] for k in range(3))<0: vv[i+8:i+24]=vv[i+16:i+24]+vv[i+8:i+16]
        count=len(vv)//8; parts.append({'name':e['name'],'start':len(weights),'count':count,'anatomy':g.removeprefix('anatomy_') if g.startswith('anatomy_') else ''})
        flat.extend(round(v,7) for v in vv)
        if g=='body_stretch':
            for i in range(0,len(vv),8):
                q=max(0,min(31,vv[i+1]/(8.48*1.55)*32-.5));lo=int(q);hi=min(31,lo+1)
                weights.append([names[f'soft_head_slice_{lo}_bend'],names[f'soft_head_slice_{hi}_bend'],round(q-lo,7)])
        else: weights.extend([[names[g],names[g],0] for _ in range(count)])
    bones=[{'name':b['name'],'parent':names[b['parent']] if b['parent'] is not None else -1,'pivot':b['pivot']} for b in rig['bones']]
    clips={}
    # Retarget names from the current selected ordinary curves. Never execute the seven-model exporter.
    ordinary=read(ASSETS/'yukkuri'/(base+'.json'))
    for key,clip in ordinary['clips'].items():
        c=copy.deepcopy(clip); tracks=[]
        for track in c['tracks']:
            bone=ordinary['bones'][track['bone']]['name']
            if bone in names: track['bone']=names[bone]; tracks.append(track)
        c['tracks']=tracks; clips[key]=c
    # Idle defaults must preserve the selected puff visibility.
    clips['idle']={'duration':rig['clips']['idle']['duration'],'loop':True,'tracks':[
        {'bone':names[n],'channel':ch,'keys':[[float(t),*v] for t,v in sorted(keys.items(),key=lambda x:float(x[0]))]}
        for n,channels in rig['clips']['idle']['tracks'].items() for ch,keys in channels.items()]}
    for clip in clips.values():
        for t in clip['tracks']:
            if t['channel']=='position':
                for k in t['keys']: k[1]*=.65; k[2]*=1.3; k[3]*=.82
    model={'format':1,'id':ident,'units_per_block':16,'house':False,'vertices':flat,'weights':weights,'parts':parts,'bones':bones,'clips':clips}
    bean_face.fit(model,bb,rig,read(OWN/'recipes.json')['shape_rules']['bean'])
    save(bp,bb);save(rp,rig)
    dest=OUT/ident; save(dest/(ident+'.bbmodel'),bb); save(dest/'animation-rig.json',rig); save(dest/'runtime.model.json',model)
    save(ASSETS/'yukkuri'/(ident+'.json'),model)
    texture_records=copy.deepcopy(read(OUT/'manifest.json')['models'][ident]['textures'])
    for expr,entry in texture_records.items():
        assert sha(ASSETS/'textures/entity'/ident/(expr+'.png'))==entry['sha256'], expr
    record={'geometry_identifier':ident,'base_species':base,'selected_model':rel(bp),'selected_model_sha256':sha(bp),
        'selected_rig':rel(rp),'selected_rig_sha256':sha(rp),'snapshot':rel(dest/(ident+'.bbmodel')),
        'runtime':rel(ASSETS/'yukkuri'/(ident+'.json')),'runtime_sha256':sha(dest/'runtime.model.json'),
        'bone_count':len(bones),'clips':list(clips),'textures':texture_records,
        'motion_source':rel(ASSETS/'yukkuri'/(base+'.json')),'motion_source_sha256':sha(ASSETS/'yukkuri'/(base+'.json')),
        'shape_status':'pending_user_confirmation','approval_note':'','runtime_acceptance':'not_executed'}
    return model,record

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--check',action='store_true',help='Read-only coverage, decode, size, provenance and snapshot/runtime equality checks')
    check=parser.parse_args().check
    manifest=read(OUT/'manifest.json')
    for ident in ('reimu_bean','marisa_bean'):  # The other forms' atlases belong to the rounded exporters.
        record=manifest['models'][ident]
        source=ROOT/'art/source/standard-runtime'/record['base_species']/'textures'
        records=export_textures(ident,record['base_species'],source,read(ROOT/record['snapshot'])['resolution'],check=check)
        if check:
            assert record['textures']==records, 'Stale texture selection: '+ident
        else:
            record['textures']=records
            record['texture_acceptance']='offline_checked; current client acceptance pending'
    if not check:
        manifest['texture_exporter_sha256']=sha(Path(__file__))
        save(OUT/'manifest.json',manifest)
    print('Bean expressions: '+('verified' if check else 'exported; geometry and motion preserved'))

if __name__=='__main__':main()
