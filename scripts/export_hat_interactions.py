"""Derive removable-hat motion scales and real brim support from current game geometry.

Hats and child footprints are measured on the placement-fitted meshes the game shows."""
from pathlib import Path
import hashlib,json,math
import placement_fit

ROOT=Path(__file__).resolve().parents[1]
ASSETS=ROOT/'src/main/resources/assets/mcyukkuri'
OUT=ROOT/'art/source/hat-interactions'
IDS=['marisa','marisa_sparse','marisa_face','marisa_bean','house_marisa']
def read(p):return json.loads(p.read_text(encoding='utf-8'))
def bounds(m,p):
    v=m['vertices'][p['start']*8:(p['start']+p['count'])*8]
    return [min(v[k::8]) for k in range(3)]+[max(v[k::8]) for k in range(3)]
HEAD_BAND=.5  # model units below the highest hair point that still count as the flat top of the head (project design)
HEAD_CELL=1.  # support cell size, model units
def head_top(m,unit):
    """The bare head's flat top (hat off): highest hair/body surface per HEAD_CELL cell over the crown, the cells within
    HEAD_BAND of the peak, as [x0, z0, x1, z1, top] in model space at rest, and the bone that carries that surface (the
    one most of its vertices are skinned to), so a rider follows the hair it stands on in every clip."""
    skip=('brim_','hat_','bow_','face_','braid_lock_','puff_','mamu','peni','rounded_rump')
    top={};parts=[]
    for p in m['parts']:
        if p.get('anatomy') or p['name'].startswith(skip):continue
        parts.append(p)
        v=m['vertices'][p['start']*8:(p['start']+p['count'])*8];pts=[v[i:i+3] for i in range(0,len(v),8)]
        for a,b,c in zip(pts[0::3],pts[1::3],pts[2::3]):
            den=(b[2]-c[2])*(a[0]-c[0])+(c[0]-b[0])*(a[2]-c[2])
            if abs(den)<1e-9:continue
            x0,x1=min(a[0],b[0],c[0]),max(a[0],b[0],c[0]);z0,z1=min(a[2],b[2],c[2]),max(a[2],b[2],c[2])
            step=HEAD_CELL/4;i=math.floor(x0/step)
            while i*step<=x1:
                j=math.floor(z0/step)
                while j*step<=z1:
                    x,z=i*step,j*step
                    wa=((b[2]-c[2])*(x-c[0])+(c[0]-b[0])*(z-c[2]))/den;wb=((c[2]-a[2])*(x-c[0])+(a[0]-c[0])*(z-c[2]))/den
                    if min(wa,wb,1-wa-wb)>=-1e-6:
                        y=wa*a[1]+wb*b[1]+(1-wa-wb)*c[1];key=(math.floor(x/HEAD_CELL),math.floor(z/HEAD_CELL))
                        top[key]=max(top.get(key,-1e9),y)
                    j+=1
                i+=1
    peak=max(top.values())
    cells=sorted(k for k,y in top.items() if y>=peak-HEAD_BAND)
    carriers={}
    for p in parts:
        for i in range(p['start'],p['start']+p['count']):
            if m['vertices'][i*8+1]>=peak-HEAD_BAND:
                first,second,w=m['weights'][i];bone=second if w>=.5 else first;carriers[bone]=carriers.get(bone,0)+1
    return {'supports':[[k[0]*HEAD_CELL,k[1]*HEAD_CELL,(k[0]+1)*HEAD_CELL,(k[1]+1)*HEAD_CELL,round(top[k],4)] for k in cells],
            'peak':round(peak,4),'bone':max(carriers,key=carriers.get),'margin':.10*unit,'obstacles':[],
            'note':'hat off only (worn crown and tip are no seat); riders stand on the highest support under their foot on the posed bone, footprints and worn-headwear discs apart; they may turn, not walk, and do no water actions'}
# Authored lift-off of the ornaments that are not a hat, on the game meshes from the front and the owner's eye height:
# [phase, rise as a share of the clearing height, back, pitch (negative swings the lower edge out backwards, positive
# raises the front edge), droop of a bow's two wings].
# Lengths are model units of an adult; the put-back plays the same keys backwards.
TIED = {
    # A tied bow loosens first (wings sag, the knot gives), its tails swing out of the hair, then it goes up over the head.
    'bow_': ([[0, 0, 0, 0, 0], [.2, -.03, .9, -4, 13], [.45, .13, 3.4, -28, 10], [.75, .74, 4.6, -32, -3], [1, 1, 3.4, -14, 0]], 1.9),
    # A headband tips off the fringe front edge first and goes up over the crown.
    'headband': ([[0, 0, 0, 0, 0], [.2, .05, -.3, 8, 0], [.5, .4, .1, 15, 0], [.8, .9, 1.2, 7, 0], [1, 1, 1.5, 2, 0]], 5.5),
}
TRACK_STEPS = 20  # the track is stored densely, so the game only interpolates between neighbours
def eased(keys, q):
    """Monotone cubic through the keys: no stop at an inner key and no overshoot."""
    x = [k[0] for k in keys]
    i = next((i for i in range(len(x)-1) if q <= x[i+1]), len(x)-2)
    out = []
    for y in list(zip(*keys))[1:]:
        d = [(y[j+1]-y[j])/(x[j+1]-x[j]) for j in range(len(x)-1)]
        slope = [0] + [0 if a*b <= 0 else 2*a*b/(a+b) for a, b in zip(d, d[1:])] + [0]
        h = x[i+1]-x[i]; t = (q-x[i])/h
        out.append((2*t**3-3*t*t+1)*y[i] + (t**3-2*t*t+t)*h*slope[i] + (3*t*t-2*t**3)*y[i+1] + (t**3-t*t)*h*slope[i+1])
    return out
def tied_track(m, bones, keys, rise, scale):
    """[phase step][bone] = [x, y, z, rx, ry, rz]: one rigid pitch about the ornament's middle, plus the droop of each bow wing."""
    pivots = [m['bones'][b]['pivot'] for b in bones]
    middle = [sum(p[k] for p in pivots)/len(pivots) for k in range(3)]
    rows = []
    for step in range(TRACK_STEPS+1):
        up, back, pitch, droop = eased(keys, step/TRACK_STEPS)
        a = math.radians(pitch); row = []
        for b, p in zip(bones, pivots):
            r = math.radians(droop*{'bow_left': 1, 'bow_right': -1}.get(m['bones'][b]['name'], 0))
            y, z = p[1]-middle[1], p[2]-middle[2]
            # Pitch after droop, as the runtime's Z-Y-X bone angles.
            matrix = [[math.cos(r), -math.sin(r), 0], [math.cos(a)*math.sin(r), math.cos(a)*math.cos(r), -math.sin(a)],
                      [math.sin(a)*math.sin(r), math.sin(a)*math.cos(r), math.cos(a)]]
            turn = (math.atan2(matrix[2][1], matrix[2][2]), -math.asin(matrix[2][0]), math.atan2(matrix[1][0], matrix[0][0]))
            row.append([round(v, 4)+0. for v in (0, up*rise+math.cos(a)*y-math.sin(a)*z-y, back*scale+math.sin(a)*y+math.cos(a)*z-z,
                                                *map(math.degrees, turn))])
        rows.append(row)
    return rows
def ornament_motion(m, ident, prefixes, skin_w):
    """Authored lift-off motion of any species' removable accessory: the worn-hat curve (lift, forward), or a baked track for the tied ones.
    Every ornament rises until its lowest point is over the bare head, so none leaves for the hand with a part still in the hair."""
    bnames = [b['name'] for b in m['bones']]
    used, pts, bare = set(), [], -1e9
    for pt in m['parts']:
        if pt.get('anatomy') or pt['name'].startswith('face_'):
            continue
        if not any(pt['name'].startswith(pr) for pr in prefixes):
            bare = max(bare, bounds(m, pt)[4])
            continue
        v = m['vertices'][pt['start']*8:(pt['start']+pt['count'])*8]
        pts += [v[i:i+3] for i in range(0, len(v), 8)]
        for vi in range(pt['start'], pt['start'] + pt['count']):
            w = m['weights'][vi]
            for bi, wt in ((w[0], 1 - w[2]), (w[1], w[2])):
                if wt > 0.01:
                    used.add(bi)
    if not used or not pts:
        return None
    # Keep only bones exclusively carrying accessory parts so body/hair slices never move during ornament lift-off.
    non_acc = set()
    for pt in m['parts']:
        if pt.get('anatomy') or any(pt['name'].startswith(pr) for pr in prefixes):
            continue
        for vi in range(pt['start'], pt['start'] + pt['count']):
            w = m['weights'][vi]
            for bi, wt in ((w[0], 1 - w[2]), (w[1], w[2])):
                if wt > 0.01:
                    non_acc.add(bi)
    used -= non_acc
    if not used:
        return None
    scale = skin_w / 12.8
    clearing = bare - min(p[1] for p in pts)
    bones = sorted(used)
    motion = {'bones': bones, 'bone_names': [bnames[i] for i in bones]}
    tied = next((v for k, v in TIED.items() if k in bnames[bones[0]]), None)
    if tied:
        return motion | {'track': tied_track(m, bones, tied[0], clearing + tied[1]*scale, scale)}
    return motion | {'lift': max(3.0*scale, clearing + .5*scale), 'forward': -3.0*scale}

def main():
    result={'version':1,'variants':{},'ornaments':{},'children':{}}
    fingerprints={};fits=placement_fit.load()
    living=read(ASSETS/'yukkuri_presentation/living.json')['variants']
    subs=read(ASSETS/'yukkuri_presentation/subspecies.json')
    prefixes={k:v['accessory_prefixes'] for k,v in living.items()}
    for k,v in subs.items():
        if isinstance(v,dict) and 'accessory_prefixes' in v:
            prefixes[k]=v['accessory_prefixes']
    for path in sorted((ASSETS/'yukkuri').glob('*.json')):
        m=read(path)
        if 'vertices' not in m:continue
        m=placement_fit.fitted(path,fits)
        ident=path.stem
        skin=next((p for p in m['parts'] if p['name'] in ('rounded_body_surface','deficient_body_surface','house_body_surface','predator_body_surface')),None)
        skin_w=12.8
        if skin:
            v=m['vertices'][skin['start']*8:(skin['start']+skin['count'])*8]
            low=min(v[1::8]);points=[v[i:i+3] for i in range(0,len(v),8) if v[i+1]<=low+.001]
            skin_w=max(v[0::8])-min(v[0::8])
            result['children'][ident]={'foot':[min(p[k] for p in points) for k in range(3)]+[max(p[k] for p in points) for k in range(3)],
                'parts':[bounds(m,p) for p in m['parts'] if not p['anatomy'] and 'puff' not in p['name']]}
        if ident in IDS:
            parts={p['name']:p for p in m['parts']}
            brim=bounds(m,parts['brim_center']);band=bounds(m,parts['hat_band'])
            unit=(brim[3]-brim[0])/18.3466666
            seat=[brim[3]-.8*unit,brim[4]+.02*unit,0]
            support=[band[3]+.10*unit,brim[1],-2*unit,brim[3]-.08*unit,brim[4],2*unit]
            seat[0]=(support[0]+support[3])/2
            # The brim ring around the crown: the top faces children can stand on and one seat line per side, placed
            # 42% of the way in from the outer edge towards the crown (project design; HatCarry.layout fills it).
            brims=[bounds(m,parts[n]) for n in ('brim_center','brim_sides','brim_front','brim_back') if n in parts]
            base=bounds(m,parts['hat_base']);crown=[min(base[0],band[0]),min(base[2],band[2]),max(base[3],band[3]),max(base[5],band[5])]
            outer=[min(b[0] for b in brims),min(b[2] for b in brims),max(b[3] for b in brims),max(b[5] for b in brims)]
            ring={'front':outer[1]+.42*(crown[1]-outer[1]),'back':outer[3]-.42*(outer[3]-crown[3]),'side':outer[2]-.42*(outer[2]-crown[2]),
                  'supports':[[b[0],b[2],b[3],b[5],b[4]] for b in brims]}
            bone=next(i for i,b in enumerate(m['bones']) if b['name']=='hat_follow')
            result['variants'][ident]={'bone':bone,
                'bone_name':'hat_follow','lift':3*unit,'forward':-3*unit,'seat':seat,'support':support,'ring':ring,'margin':.10*unit,
                'obstacles':[bounds(m,p) for p in m['parts'] if p['name'].startswith(('hat_','bow_'))],
                'head':head_top(m,unit),
                'runtime_sha256':hashlib.sha256(path.read_bytes()).hexdigest()}
            result['ornaments'][ident]={'bones':[bone],'bone_names':['hat_follow'],'lift':3*unit,'forward':-3*unit}
            fingerprints[path.relative_to(ROOT).as_posix()]=hashlib.sha256(path.read_bytes()).hexdigest()
        elif ident in prefixes:
            orn=ornament_motion(m,ident,prefixes[ident],skin_w)
            if orn is not None:
                result['ornaments'][ident]=orn
                fingerprints[path.relative_to(ROOT).as_posix()]=hashlib.sha256(path.read_bytes()).hexdigest()
    target=ASSETS/'yukkuri_presentation/hat_interactions.json'
    target.write_text(json.dumps(result,separators=(',',':'))+'\n',encoding='utf-8',newline='\n')
    OUT.mkdir(parents=True,exist_ok=True)
    (OUT/'recipe.json').write_text(json.dumps({'status':'pending_user_confirmation','scope':IDS,'ornament_scope':sorted(result['ornaments']),
        'motion':'Hats, caps, bonnets and shells rise until they are clear of the bare head and slide towards the hand; tied bows and headbands loosen, peel out of the hair and then rise clear. The put-back reverses the same motion. Hair stays on the body.',
        'carry':'Young entities around the brim ring (front, then sides, then back), facing outward; feet on the real brim top, whole bodies apart and clear of the hat and bow.',
        'head':'Hat off: young on the flat top of the bare head (hair top within the head band of its peak, per cell), feet on the real hair top, footprints and worn-headwear discs apart; they follow the bone that carries the hair top (project design, user 2026-11-04).',
        'exporter':'scripts/export_hat_interactions.py','exporter_sha256':hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
        'runtime':target.relative_to(ROOT).as_posix(),'runtime_sha256':hashlib.sha256(target.read_bytes()).hexdigest(),
        'sources':fingerprints,'placement_fit':placement_fit.RESOURCE.relative_to(ROOT).as_posix(),
        'placement_fit_sha256':hashlib.sha256(placement_fit.RESOURCE.read_bytes()).hexdigest()},ensure_ascii=False,indent=2)+'\n',encoding='utf-8',newline='\n')
    print('Exported five hat roots,',len(result['ornaments']),'ornament lift-offs and',len(result['children']),'child footprints.')
if __name__=='__main__':main()
