"""body.bbmodel -> body.json: the ordinary and the full-term body on the same vertices, with the normals that light them."""
import json,math
from pathlib import Path
HERE=Path(__file__).parent
PATCH=176,128   # the painted belly in the atlas of body.bbmodel; body.json counts from its corner

def sub(a,b):return [x-y for x,y in zip(a,b)]
def cross(a,b):return [a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]]
def unit(a):
    l=math.sqrt(sum(x*x for x in a)) or 1
    return [x/l for x in a]
def normals(faces,at):
    """Per vertex: the faces round it, each weighted by its angle there; then evened out once, half its own and half the mean of the
    vertices it shares an edge with. No edge is kept sharp."""
    out={k:[0,0,0] for k in at};near={k:set() for k in at}
    for q in faces:
        for i,k in enumerate(q):
            to,back=q[(i+1)%len(q)],q[i-1];a,b=unit(sub(at[to],at[k])),unit(sub(at[back],at[k]))
            angle=math.acos(max(-1,min(1,sum(x*y for x,y in zip(a,b)))))
            out[k]=[x+angle*y for x,y in zip(out[k],unit(cross(a,b)))];near[k].add(to);near[to].add(k)
    out={k:unit(n) for k,n in out.items()}
    return {k:unit([n[i]+sum(out[j][i] for j in near[k])/len(near[k]) for i in range(3)]) for k,n in out.items()}

def main():
    parts={e['name']:e for e in json.loads((HERE/'body.bbmodel').read_text(encoding='utf-8'))['elements']}
    ordinary,full=parts['body_ordinary'],parts['body_full'];a,b=ordinary['vertices'],full['vertices']
    faces=[f['vertices'] for f in full['faces'].values()];keys=list(b);index={k:i for i,k in enumerate(keys)};lit=normals(faces,a),normals(faces,b)
    triangles,uv=[],[]
    for f in full['faces'].values():
        q=f['vertices']
        # A quad folds along its shorter diagonal at full term.
        if len(q)==4 and math.dist(b[q[0]],b[q[2]])>math.dist(b[q[1]],b[q[3]])+1e-6:q=q[1:]+q[:1]
        painted=min(p[0] for p in f['uv'].values())>=PATCH[0]
        for i in range(2,len(q)):
            t=[q[0],q[i-1],q[i]];triangles.append([index[k] for k in t]);uv.append([[round(f['uv'][k][c]-PATCH[c],3) for c in (0,1)] for k in t] if painted else None)
    row=lambda v:[round(x,5) for x in v]
    data=dict(vertices=keys,ordinary=[row(a[k]) for k in keys],full=[row(b[k]) for k in keys],
              ordinary_normals=[row(lit[0][k]) for k in keys],full_normals=[row(lit[1][k]) for k in keys],triangles=triangles,belly_uv=uv)
    lines=',\n'.join(f' "{k}": {json.dumps(v,separators=(",",":"))}' for k,v in data.items())
    (HERE/'body.json').write_text('{\n'+lines+'\n}\n',encoding='utf-8',newline='\n');print(len(keys),'vertices,',len(triangles),'triangles')
if __name__=='__main__':main()
