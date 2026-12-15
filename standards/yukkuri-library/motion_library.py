"""Resolve reference-only motion recipes; baked engine tracks are derived output."""
from pathlib import Path
import json,math,copy,bisect
from functools import cache
_CURVE_CACHE={}
D={'position':[0.,0.,0.],'rotation':[0.,0.,0.],'scale':[1.,1.,1.]}

def sample(keys, t):
    if t <= keys[0][0]: return keys[0][1:]
    for a, b in zip(keys, keys[1:]):
        if t <= b[0]:
            q = (t-a[0])/(b[0]-a[0])
            return [x+(y-x)*q for x, y in zip(a[1:], b[1:])]
    return keys[-1][1:]


def align(keys, target, duration, gap=0):
    """Ease the outgoing channel into its neighbour. Keep already matched channels and sub-precision noise off the blend."""
    last = keys[-1][1:]
    if not gap and last == target: return keys
    if not gap and all(round(x-y, 8) == 0 for x, y in zip(last, target)):
        return keys[:-1]+[[keys[-1][0], *target]]
    span = gap or min(.16, duration/4)
    end = round(duration+gap, 8)
    start = round(end-span, 8)
    # Even a held or two-key track needs samples inside the ease, not a single linear jump.
    times = {t for t, *_ in keys if start <= t < end}
    n = max(4, math.ceil(span/.02))
    times.update(round(start+span*i/n, 8) for i in range(n))
    out = [k for k in keys if k[0] < start]
    for t in sorted(times):
        q = (t-start)/span
        w = q*q*(3-2*q)
        out.append([t, *(x+(y-x)*w for x, y in zip(sample(keys, t), target))])
    return out+[[end, *target]]


def sequence(recipe):
    """A → B plays whole clips. =seconds retimes a clip, a bare interval reserves an explicit blend."""
    steps = []
    for part in recipe.split('→'):
        name, _, seconds = part.strip().partition('=')
        if name.replace('.', '', 1).isdigit():
            steps[-1][2] = float(name)
        else:
            steps.append([name, float(seconds) if seconds else None, 0])
    return steps


def splice(parts, loop, rest):
    """Join (duration, gap, channel map) parts. Absent channels take the rig's idle value."""
    tracks = {}
    for key in dict.fromkeys(k for _, _, channels in parts for k in channels):
        idle = rest.get(key, D[key[1]])
        start, rows = 0, []
        for i, (d, gap, channels) in enumerate(parts):
            keys = channels.get(key, [[0, *idle]])
            if loop or i+1 < len(parts):
                following = parts[(i+1) % len(parts)][2]
                keys = align(keys, following[key][0][1:] if key in following else idle, d, gap)
            rows.extend([round(start+t, 8), *v] for t, *v in keys if round(t, 8) < round(d+gap, 8))
            start = round(start+d+gap, 8)
        tracks[key] = rows+[[start, *keys[-1][1:]]]
    return tracks


def compact(keys,tol=1e-5):
 pts=sorted((float(t),v) for t,v in keys.items())
 if len(pts)<3:return keys
 keep={0,len(pts)-1};stack=[(0,len(pts)-1)]
 while stack:
  a,b=stack.pop();ta,va=pts[a];tb,vb=pts[b];err=0;at=-1
  for i in range(a+1,b):
   t,v=pts[i];q=(t-ta)/(tb-ta);e=max(abs(v[j]-va[j]-(vb[j]-va[j])*q) for j in range(3))
   if e>err:err=e;at=i
  if err>tol:keep.add(at);stack.extend([(a,at),(at,b)])
 return {str(pts[i][0]):pts[i][1] for i in sorted(keep)}
class MotionLibrary:
 def __init__(self,root):
  self.root=Path(root);idx=self.read('motions/index.json');self.paths={**idx['base'],**idx['composite']};self.data={k:self.read(v) for k,v in self.paths.items()};self.validate()
 def read(self,p):return json.loads((self.root/p).read_text(encoding='utf-8'))
 def dependencies(self,id):
  c=self.data[id]
  if c['kind']=='base':return [c['requires'].split('@')[0]] if c.get('requires') else []
  op=c['operator']
  if op=='parameter':return [c['source']]
  if op=='layers':return [l['source'] for l in c['layers']]
  if op=='brace_pair':return [c['posture'],c['turn'],c['sway']]
  if op=='escape':return [c[k] for k in ['startle','turn','locomotion','hop']]
  if op=='sequence':return list(dict.fromkeys(n for n,_,_ in sequence(c['sequence'])))
  raise ValueError(op)
 def validate(self):
  def visit(id,stack):
   if id not in self.data:raise ValueError('Missing motion '+id)
   if id in stack:raise ValueError('Motion cycle '+str(stack+[id]))
   for dep in self.dependencies(id):visit(dep,stack+[id])
   c=self.data[id]
   if c.get('operator')=='sequence':c['duration']=round(sum((span or self.data[n]['duration'])+gap for n,span,gap in sequence(c['sequence'])),8)
  for id,c in self.data.items():
   if c['kind']=='composite' and 'tracks' in c:raise ValueError('Composite contains duplicated tracks: '+id)
   visit(id,[])
 @staticmethod
 def sample(keys,t,default,smooth=False):
  entry=_CURVE_CACHE.get(id(keys))
  if entry is None or entry[0] is not keys:
   pts=sorted((float(k),v) for k,v in keys.items());entry=(keys,pts,[p[0] for p in pts]);_CURVE_CACHE[id(keys)]=entry
  _,pts,ts=entry
  if not pts:return copy.deepcopy(default)
  if t<=pts[0][0]:return copy.deepcopy(pts[0][1])
  if t>=pts[-1][0]:return copy.deepcopy(pts[-1][1])
  i=bisect.bisect_right(ts,t);a,x=pts[i-1];b,y=pts[i];q=(t-a)/(b-a)
  if smooth:q=q*q*(3-2*q)
  return [u+(v-u)*q for u,v in zip(x,y)] if isinstance(x,list) else x+(y-x)*q
 @staticmethod
 def mix(a,b,q,additive=False):
  out=copy.deepcopy(a)
  for n,chs in b.items():
   for ch,v in chs.items():
    x=out.setdefault(n,{}).get(ch,D[ch])
    out[n][ch]=[u*(1+(w-1)*q) if ch=='scale' else u+w*q for u,w in zip(x,v)] if additive else [u+(w-u)*q for u,w in zip(x,v)]
  if not additive:
   for n,chs in a.items():
    for ch,x in chs.items():
     if ch not in b.get(n,{}):out[n][ch]=[u+(w-u)*q for u,w in zip(x,D[ch])]
  return out
 def pose(self,id,t,preview=False):
  c=self.data[id];d=c['duration'];t=max(0,t)
  if t>d:t=t%d if c.get('loop') else d
  if c['kind']=='base' or c.get('operator')=='sequence':
   tracks=c['tracks'] if c['kind']=='base' else self.assembled(id)
   p={n:{ch:self.sample(keys,t,D[ch]) for ch,keys in chs.items()} for n,chs in tracks.items()}
   if preview and c.get('requires'):
    dep,at=c['requires'].split('@');p=self.mix(self.pose(dep,float(at)),p,1,True)
   return p
  op=c['operator']
  if op=='parameter':return self.pose(c['source'],self.sample(c['curve'],t,0))
  if op=='layers':
   out={}
   for l in c['layers']:
    p=self.pose(l['source'],l.get('at',t));out=self.mix(out,p,1,l.get('blend')=='additive')
   return out
  if op=='brace_pair':
   dur=self.data[c['posture']]['duration'];cycle=min(1,int(t/dur));q=t-cycle*dur;out=self.pose(c['posture'],q)
   turn=self.sample(c['turn_curve'],q,0,True);turn_pose=self.pose(c['turn'],turn*self.data[c['turn']]['duration']);angle=turn_pose['world_motion']['rotation'][1]/-90*c['turn_degrees'];out[c['turn_target']]={'rotation':[0,angle*(-1 if cycle else 1),0]}
   effort=self.sample(c['effort_curve'],q,0,True);sway=self.pose(c['sway'],(q*c['sway_rate'])%self.data[c['sway']]['duration']);selected={n:v for n,v in sway.items() if n in c['sway_bones']};out.setdefault('body_motion',{}).setdefault('rotation',[0,0,0])[1]=sway.get('rump_sway',{}).get('rotation',[0,0,0])[1]*effort*.2;return self.mix(out,selected,effort*c['sway_weight'],True)
  if op=='escape':
   run=max(0,t-c['run_after']);out=self.pose(c['locomotion'],(run*c['playback_rate'])%self.data[c['locomotion']]['duration'])
   if t<c['startle_until']:return self.mix(out,self.pose(c['startle'],t),1,True)
   out=self.mix(out,self.pose(c['turn'],min(self.data[c['turn']]['duration'],t-c['startle_until'])),1,True)
   if run>0:out=self.mix(out,self.pose(c['hop'],run%self.data[c['hop']]['duration']),1,True)
   return out
  raise ValueError(op)
 @cache
 def assembled(self,id):
  parts=[];out={}
  for name,span,gap in sequence(self.data[id]['sequence']):
   clip=self.compile(name);d=clip['duration'];span=span or d
   parts.append((span,gap,{(n,ch):[[float(t)*span/d,*v] for t,v in ks.items()] for n,cs in clip['tracks'].items() for ch,ks in cs.items()}))
  for (n,ch),keys in splice(parts,self.data[id]['loop'],{}).items():
   out.setdefault(n,{})[ch]={str(t):v for t,*v in keys}
  return out
 def compile(self,id,step=.02):
  c=self.data[id];times=[round(i*step,8) for i in range(int(c['duration']/step)+1)];times=sorted(set(times+[c['duration']]))
  poses=[self.pose(id,t,preview=True) for t in times];channels={}
  for p in poses:
   for n,cs in p.items():channels.setdefault(n,set()).update(cs)
  tracks={n:{ch:{str(t):[round(x,8) for x in p.get(n,{}).get(ch,D[ch])] for t,p in zip(times,poses)} for ch in sorted(cs)} for n,cs in channels.items()}
  for n,chs in tracks.items():
   for ch,keys in chs.items():
    if c.get('loop',True):
     rows=[[float(t),*v] for t,v in keys.items()]
     keys={str(t):v for t,*v in align(rows,rows[0][1:],c['duration'])}
    chs[ch]=compact(keys)
  return dict(id=id,duration=c['duration'],loop=c.get('loop',True),tracks=tracks)
