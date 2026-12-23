"""Shapes that follow the wiki pictures, one function per kind. Coordinates use the fitted rest pose."""
import json
import math
from pathlib import Path

from PIL import Image

from finish import stock
from mesh import LEDGE, PX, Sculptor, even, octagon, shades, superellipse

ROUND = superellipse(16,.62)


# ---- shared ---------------------------------------------------------------
CROWN = [(8.30,0,.24,6.20,4.86),(8.95,0,.24,6.26,4.90),(9.50,0,.24,5.95,4.64),
         (10.08,0,.25,5.05,3.90),(10.54,0,.27,3.62,2.78),(10.80,0,.29,1.95,1.50),(10.88,0,.30,.72,.56)]


def crown_tile(species, base, i):
    """Quiet strokes that run up to the whorl, with one broken ring of light."""
    mix = shades(species)
    tile = Image.new('RGBA',(16,16))
    tone = [(0,.25,.25,0,-.3,0,.2,.2),(.2,0,0,.3,.3,0,-.3,0),(0,-.25,.2,.2,0,.25,0,0)][i]
    for x in range(8):
        for y in range(8):
            level = base+tone[x]-(.25 if y==7 else 0)
            if y==4 and x!=(3*i+1)%8:
                level += .5
            tile.paste(mix(level),(2*x,2*y,2*x+2,2*y+2))
    return tile


def dome(s, slots, base=3, rows=CROWN):
    """One rounded crown instead of a slab with a step."""
    tiles = [s.tile(crown_tile(s.species,base,i)) for i in range(3)]
    way = [0]
    for a,b in zip(rows,rows[1:]):
        way.append(way[-1]+math.hypot(b[0]-a[0],b[4]-a[4]))
    def paint(j,i):
        return tiles[i%3],0,1,1-way[j+1]/way[-1],1-way[j]/way[-1]
    s.put(slots,s.loft(s.rings(rows,ROUND),paint))


def surface(direction, origin=(0,7.6,.2), rows=CROWN, k=2/.62):
    """Where a ray from inside the head leaves the crown."""
    def outside(p):
        y = min(max(p[1],rows[0][0]),rows[-1][0])
        for a,b in zip(rows,rows[1:]):
            if a[0]<=y<=b[0]:
                t = (y-a[0])/(b[0]-a[0])
                rx,rz,cz = [a[i]+(b[i]-a[i])*t for i in (3,4,2)]
                break
        return p[1]>rows[-1][0] or abs(p[0]/rx)**k+abs((p[2]-cz)/rz)**k>1
    lo,hi = 0,20
    for _ in range(40):
        mid = (lo+hi)/2
        lo,hi = (lo,mid) if outside([o+d*mid for o,d in zip(origin,direction)]) else (mid,hi)
    return [o+d*lo for o,d in zip(origin,direction)]


def _unit(v):
    n = math.sqrt(sum(x*x for x in v))
    return [x/n for x in v]


def _cross(a,b):
    return [a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]]


BAND = (-104,-84,-66,-48,-14,14,48,66,84,104)


def band_path(front, back, angles=BAND):
    """Pairs of points on the crown, temple to temple, with the outward normal of the cloth.

    The one long flat step at -48..-14 degrees is the seat of the badge."""
    path = []
    for a in angles:
        a = math.radians(a)
        x,y = math.sin(a),math.cos(a)
        # The band crosses above the fringe and falls back behind the temples.
        lean = [f+(g-f)*(1-abs(y)) if y>0 else g for f,g in (front,back)]
        f,b = [surface((x,y*.45+.0,-n)) for n in lean]
        path.append((f,b))
    out = []
    for k,(f,b) in enumerate(path):
        p,q = path[max(0,k-1)][0],path[min(len(path)-1,k+1)][0]
        n = _unit(_cross(_unit([v-u for u,v in zip(f,b)]),_unit([v-u for u,v in zip(p,q)])))
        if n[1]<0 and abs(n[1])>abs(n[0]) or n[0]*f[0]<0 and abs(n[0])>abs(n[1]):
            n = [-v for v in n]
        out.append((f,b,n))
    return out


def ribbon_band(s, slots, path, colours, weight, lift=.10, thick=.34):
    """A cloth band that lies on the crown: rounded edges, a light fold on the upper side."""
    deep,base,light = [s.cell(c) for c in colours]
    rings = []
    for f,b,n in path:
        def at(t,h):
            return tuple(u+(v-u)*t+w*h for u,v,w in zip(f,b,n))
        rings.append([at(0,-.25),at(-.03,lift+thick*.5),at(.10,lift+thick),
                      at(.90,lift+thick),at(1.03,lift+thick*.5),at(1,-.25)])
    s.put(slots,s.loft(rings,lambda j,i:(deep,base,base,light,deep,deep)[i]),weight)


BLACK = ('121116','1d1b21','2b2932','44424e','62606e','b9bfca')


def block_band(s, slots, path, cloth, weight, lift=.10, thick=.34):
    """The band as a row of blocks that follow the head. Every second one stands a little higher and wider."""
    tris = []
    for k,((f,b,n),(F,B,N)) in enumerate(zip(path,path[1:])):
        tall = k%2
        a,c = [[(u+v)/2 for u,v in zip(p,q)] for p,q in ((f,b),(F,B))]
        n = _unit([u+v for u,v in zip(n,N)])
        run = _unit([v-u for u,v in zip(a,c)])
        side = _unit(_cross(n,run))
        long,wide = math.dist(a,c),(math.dist(f,b)+math.dist(F,B))/2
        place = lambda x,y,o:tuple(p+r*y+t*x+m*o for p,r,t,m in zip(a,run,side,n))
        top,w = lift+thick+.07*tall,wide/2+.05*tall
        rows = [(-.06,0,top,w,top+.3),(long+.06,0,top,w,top+.3)]
        front = place(1,0,0)[2]<place(0,0,0)[2]
        tris += s.block(rows,place,k,cloth=cloth,lit=1 if front else -1)
    s.put(slots,tris,weight)


def frill(s, slots, path, edge, colours, weight, depth=.42, wave=.16, lift=.12, thick=.22, rise=.10):
    """A gathered strip along one edge of the band: two stations on each fold, two in each valley."""
    shade,base,light = [s.cell(c) for c in colours]
    rings = []
    for k,(f,b,n) in enumerate(path):
        away = _unit([u-v for u,v in zip(f,b)] if edge==0 else [v-u for u,v in zip(f,b)])
        origin = f if edge==0 else b
        fold = k%4 in (0,3)
        out = depth-(wave if fold else 0)
        def at(t,h):
            return tuple(o+a*t+w*h for o,a,w in zip(origin,away,n))
        up = lift+(rise if not fold else 0)
        rings.append([at(-.12,lift-.1),at(-.12,lift+thick),at(out,up+thick*.8),at(out,up-.02)])
    s.put(slots,s.loft(rings,lambda j,i:(base,light if j%4==1 else shade if j%4==3 else base,shade,shade)[i]),weight)


def wing(s, rows, colours, stripe=None):
    """A bow loop along +X: rows of (x, middle, half height, half depth, crease 0..1).

    Both faces fold into the knot. Row pairs listed in stripe carry the light hem."""
    deep,base,light,hem = [s.cell(c) for c in colours]
    rings = []
    for x,m,w,d,c in rows:
        k = 1-c
        rings.append([(x,m+w*a,d*b) for a,b in (
            (-.86,-1),(-.34,-.94),(0,-k),(.34,-.94),(.86,-1),(1,-.55),(1,.55),
            (.86,1),(.34,.94),(0,k),(-.34,.94),(-.86,1),(-1,.55),(-1,-.55))])
    def paint(j,i):
        if stripe and j in stripe:
            return hem
        folded = rows[j][4]>.25
        if i in (1,2,8,9) and folded:
            return deep if i in (1,8) else base
        return light if i in (4,5,6) else deep if i in (12,13) else base
    return s.loft(rings,paint)


def frame(origin, along, face):
    """Place a flat bow: along is its length, face the direction it looks at."""
    a = _unit(along)
    up = _unit(_cross(face,a))
    n = _unit(_cross(a,up))
    return lambda x,y,z:tuple(o+x*u+y*v+z*w for o,u,v,w in zip(origin,a,up,n))


def badge_point(s, mount):
    part = s.raw[mount['part']]
    rows = stock(part,s.fits.get(mount['part']),s.model)[mount['triangle']-part['start']:][:3]
    return [sum(w*r[i] for w,r in zip(mount['weights'],rows)) for i in range(3)]


def plate(s, name, path, mount_point, cell, lift=.10, thick=.34):
    """Lay the box that carries the badge flush into the flat step of the band.

    Vertex order and count stay, so the same mount triangle still points at the badge."""
    rows = stock(s.raw[name],s.fits.get(name),s.model)
    lo,hi = [min(r[i] for r in rows) for i in range(3)],[max(r[i] for r in rows) for i in range(3)]
    k = BAND.index(-48)
    def at(a,t,h):
        one = [[u+(v-u)*t+w*h for u,v,w in zip(*path[i])] for i in (k,k+1)]
        return [u+(v-u)*a for u,v in zip(*one)]
    u0,v0 = [(mount_point[i]-lo[i])/(hi[i]-lo[i]) for i in (0,1)]
    out = []
    for r in rows:
        u,v,d = [(c-l)/(g-l) for c,l,g in zip(r,lo,hi)]
        # The badge itself lands on the middle of the step.
        out.append((*at(.5+(u-u0)*.42,.5+(v-v0)*.50,lift+thick+.012-.2*d),cell[0]/256,(192+cell[1])/256,*r[5:]))
    s.study.parts[name] = [out[i:i+3] for i in range(0,len(out),3)]
    s.finish[name] = 'mesh'


def turned(tris, place):
    return [tuple((*place(*v[:3]),*v[3:]) for v in t) for t in tris]


def outward(tris):
    volume = 0
    for a,b,c in tris:
        volume += (a[0]*(b[1]*c[2]-b[2]*c[1])+a[1]*(b[2]*c[0]-b[0]*c[2])+a[2]*(b[0]*c[1]-b[1]*c[0]))
    return tris if volume>0 else [(a,c,b) for a,b,c in tris]


def knot(s, x, y, z, w, h, d, colours):
    deep,base,light,_ = [s.cell(c) for c in colours]
    rows = [(y-h,x,z,w*.78,d*.75),(y-h*.72,x,z,w,d),(y+h*.72,x,z,w,d),(y+h,x,z,w*.78,d*.75)]
    return s.loft(s.rings(rows,octagon(.72,.62)),lambda j,i:(deep,base,light)[j] if i not in (0,4) else (deep,light,light)[j])


def outline(t, X=7.72, Z=6.34, front=-2.55, corner=2.7):
    """Point and outward normal on the plan of a bob: t runs from the back centre (0) round to the temple."""
    side = 1 if t>=0 else -1
    t = abs(t)
    back,arc = X-corner,math.pi/2*corner
    if t<=back:
        p,n = (t,Z),(0,1)
    elif t<=back+arc:
        a = (t-back)/corner
        p,n = (back+corner*math.sin(a),Z-corner+corner*math.cos(a)),(math.sin(a),math.cos(a))
    else:
        p,n = (X,Z-corner-(t-back-arc)),(1,0)
    return (side*p[0],p[1]),(side*n[0],n[1])


def bob_lock(s, t, half, rows, tile, corner=(.88,.74), lean=0):
    """A lock hanging on that outline. rows: (y, inset, width factor, half depth[, slide along the outline])."""
    parts = []
    for y,inset,wide,depth,*slide in rows:
        (px,pz),(nx,nz) = outline(t+(slide[0] if slide else 0)*(1 if t>=0 else -1)+lean)
        # The crown is rounder than the hem, so the corner locks have to reach further in.
        inset += 1.5*abs(nx*nz)*max(0,inset-.4)
        parts.append((y,px-nx*(inset+depth),pz-nz*(inset+depth),half*wide,depth,nx,nz))
    section = octagon(*corner)
    low,high = parts[0][0],parts[-1][0]
    # Seen from outside the lock runs along the tangent; its outer face is +b.
    rings = [[(x+w*a*nz+d*b*nx,y,z-w*a*nx+d*b*nz) for a,b in section] for y,x,z,w,d,nx,nz in parts]
    def paint(j,i):
        t0,t1 = [(high-parts[k][0])/(high-low) for k in (j+1,j)]
        return (tile,0,1,t0,t1) if i%2==0 else (tile,.02,.14,t0,t1)
    return s.loft(rings,paint)


def lining(s, slots, base=2.2):
    """What shows between two locks: one dark shell close to the skin instead of thousands of hidden facets."""
    s.put(slots,s.lock([(3.0,0,5.05,6.0,.55),(5.2,0,5.05,6.2,.62),(7.2,0,4.9,6.0,.75),(8.6,0,4.2,5.4,.85),(9.4,0,3.4,4.5,.9)],
                       s.hair(0,base,0)))


# ---- the common hair: stepped locks in layers -----------------------------
def along(knots, y):
    """Piecewise linear value of every column of the knots at height y."""
    if y<=knots[0][0]:
        return knots[0][1:]
    for a,b in zip(knots,knots[1:]):
        if y<=b[0]:
            t = (y-a[0])/(b[0]-a[0])
            return [u+(v-u)*t for u,v in zip(a[1:],b[1:])]
    return knots[-1][1:]


def stepped(end, x, half, steps, knots, depth, lift=0, recede=.10):
    """Rows of one lock. steps, tip first: (height, pixels cut off at the left, at the right).

    knots: (y, outer face, width factor). Each step towards the tip also lies a little deeper."""
    rows,y = [],end
    for k,(tall,a,b) in enumerate(steps):
        o,_ = along(knots,y)
        w,mid = half-(a+b)*PX/2,x+(a-b)*PX/2
        back = recede*(len(steps)-k)
        rows += [(y,mid,o+lift-back,w,depth-back*.5),(y+tall-LEDGE,mid,along(knots,y+tall)[0]+lift-back,w,depth-back*.5)]
        y += tall
    for h in [y]+[k[0] for k in knots if k[0]>y+.25]:
        o,wide = along(knots,h)
        rows.append((h,x,o+lift,half*wide,depth))
    return rows


def ahead(x, y, o):
    """A lock that hangs down the forehead."""
    return x,y,-o


def over(x, y, o):
    """A strip that runs over the crown from the nape (low) to the brow."""
    return x,o,-y


def round_the_head(t, **plan):
    """A lock on the plan of the bob, seen from outside."""
    (px,pz),(nx,nz) = outline(t,**plan)
    def place(x, y, o):
        # The crown is rounder than the hem, so the corner locks have to reach further in.
        o += 1.5*abs(nx*nz)*min(0,o+.4)
        return px+nz*x+nx*o,y,pz-nx*x+nz*o
    return place


def lit_side(t):
    """The side of a lock on the bob that faces the light, which stands in front and to her left."""
    _,(nx,nz) = outline(t)
    return 1 if nz*-.6-nx*-.8>0 else -1


def terraces(s, slots, strips, base=3):
    """The crown as steps: strips over the head, each with its own edge, over one dark shell that closes the gaps.

    strips: (x, half width, height, start at the brow, width of the low front step, end of the top, end of the
    second step)."""
    under = [(y,x,z,max(.3,rx-.35),max(.3,rz-.35)) for y,x,z,rx,rz in ((r[0]-.42,*r[1:]) for r in CROWN)]
    s.put(slots[0],s.loft(s.rings(under,ROUND),s.cell(s.ramp(max(0,base-2)))))
    tris = []
    for i,(x,w,top,front,step,back,end) in enumerate(strips):
        rows = [(back,x,top,w,1.1),(front+step,x,top,w,1.1),(front+step-LEDGE,x,top-.36,w,.8),(front,x,top-.44,w,.8)]
        # Every second strip has one step more on its way to the nape.
        if i%2:
            rows[:0] = [(end+.55,x*.98,top-.86,w*.97,.7),(end+LEDGE,x*.99,top-.72,w*.98,.8),(end,x,top-.40,w,.9),(back+LEDGE,x,top-.32,w,.9)]
        else:
            rows[:0] = [(end+.40,x*.98,top-.72,w*.97,.7),(back+LEDGE,x*.99,top-.46,w*.98,.8)]
        tris += s.block([(-z,*r) for z,*r in rows],over,i+2,base,glint=(1.1,.7)[i%2],lip=0)
    s.put(slots[1:],tris)


# ---- Myon -----------------------------------------------------------------
def myon(s, mount):
    """Straight-cut fringe with short slits, straight bob, one large bow at the end of the band
    (M03-011, EH25-006, EH33-004)."""
    terraces(s,['alice_hair_cap_left','alice_hair_cap_right','alice_hair_crown'],
             [(-5.18,.76,9.92,-4.35,.25,1.9,3.9),(-3.72,.70,10.46,-3.6,1.2,2.9,3.9),(-1.98,1.02,10.84,-3.7,1.0,2.3,4.1),(-.16,.78,10.98,-3.7,1.0,3.3,4.3),
              (1.58,.94,10.86,-3.7,1.0,2.6,4.0),(3.46,.92,10.50,-3.6,1.2,2.2,3.7),(5.16,.78,9.88,-4.35,.25,2.6,3.9)],4)
    # The fringe: a straight edge with short slits, and a second, shorter layer that lies over the roots.
    s.put('alice_bang_centre_point',s.loft(s.rings([(7.32,0,-4.72,4.95,.30),(8.1,0,-4.70,5.0,.34),(9.0,0,-4.30,4.6,.34)],octagon()),s.cell(s.ramp(0))))
    edges = [-6.42,-4.72,-2.86,-.98,1.10,2.92,4.72,6.42]
    face = [5.16,5.50,5.70,5.78,5.70,5.50,5.16]
    cuts = [[(.50,1,2),(.50,1,0)],[(.25,0,1)],[(.25,1,0)],[(.25,1,1)],[(.25,0,1)],[(.25,1,1)],[(.50,2,1),(.50,0,1)]]
    for i,(a,b) in enumerate(zip(edges,edges[1:])):
        x,w = (a+b)/2,(b-a)/2
        front = lambda out:[(5.4,out,1),(8.30,out-.06,1),(8.95,out-.40,.99),(9.55,out-1.0,.93)]
        end = (5.62,6.98,7.10,6.90,7.06,6.98,5.62)[i]
        tris = s.block(stepped(end,x,w-.05,cuts[i],front(face[i]+(.0 if i%2 else .10)),.85),ahead,i,4,shade=8.05,deep=False)
        s.put(['alice_bang_%d'%i,'alice_bang_tip_%d'%i],tris)
        short = (-4.62,-2.84,-1.16,.98,2.70,4.66,None)[i]
        if short is not None:
            y,half = ((7.90,.90),(8.25,.62),(7.85,.76),(8.20,.88),(7.95,.62),(8.30,.80))[i]
            tris = s.block(stepped(y,short,half,[(.25,1,1),(.25,0,1)],front(min(face[i],face[i+1])+.26),.5),ahead,i+1,5 if i%2 else 4,glint=8.95)
            s.put('alice_bang_point_%d'%i,tris)
        else:
            s.put('alice_bang_point_6',s.block(stepped(7.4,5.75,.42,[(.25,1,0)],front(5.40),.5),ahead,3,5,glint=8.95))
    # The bob: long locks below, shorter ones over them, both cut in steps.
    fall = [(1.2,-.12,1),(2.4,-.02,1),(4.6,-.02,1),(6.4,-.22,1),(7.5,-.62,1),(8.4,-1.25,.97),(9.0,-1.85,.93),(9.3,-2.25,.90)]
    lower = [[(.50,2,2),(.50,1,0)],[(.50,1,3),(.25,0,1)],[(.25,2,1),(.50,1,1)],[(.50,2,2),(.50,1,1)]]
    upper = [[(.25,2,1),(.50,1,0)],[(.50,1,2),(.25,0,1)],[(.50,2,1),(.25,1,0)]]
    def long(t,half,end,k,base=3):
        return s.block(stepped(end,0,half,lower[k%4],fall,.85),round_the_head(t),k,base,lit_side(t),shade=4.9)
    def short(t,half,end,k,base=4):
        return s.block(stepped(end,0,half,upper[k%3],fall,.62,.30),round_the_head(t),k+1,base,lit_side(t),glint=7.0)
    for sign,side in ((-1,'left'),(1,'right')):
        # The lock before the ear is the one that hangs lower. It works as a hand, so it keeps its reach.
        hang = [(1.1,7.18,1),(3.1,7.34,1),(5.2,7.40,1),(7.3,7.20,1),(8.4,6.70,1),(9.2,5.85,.9)]
        beside = lambda x,y,o:(sign*o,y,-3.36-sign*x)
        tris = s.block(stepped(1.20,0,.92,[(.50,2,1),(.50,1,1),(.50,0,1)],hang,1.45),beside,5,4,sign,True,glint=6.4)
        tris += s.block(stepped(3.60,0,.62,[(.50,1,1),(.50,1,0)],hang,.5,.24),beside,2,5,sign,glint=7.0)
        s.put(['alice_hair_front_'+side,'alice_hair_front_strand_'+side,*['alice_hair_front_tip%d_%s'%(k,side) for k in range(4)]],
              tris,s.rig('alice_hair_front_'+side))
        tris = []
        for k,(t,y) in enumerate(((8.75,2.20),(10.72,2.70),(12.69,2.20),(14.66,2.90))):
            tris += long(sign*t,1.0,y,k)
        for k,(t,y) in enumerate(((7.05,4.45),(9.10,5.00),(11.05,4.00),(12.95,4.90),(14.55,4.30))[sign<0:]):
            tris += short(sign*t,(.92,.84,.90,.78,.72)[k+(sign<0)],y,k)
        s.put(['alice_hair_side_'+side,*['alice_hair_side_swell%d_%s'%(k,side) for k in range(3)],
               *['alice_hair_side_curl%d_%s'%(k,side) for k in range(3)]],tris)
    lining(s,['alice_hair_back_left','alice_hair_back_right'])
    for i,(y,over_y) in enumerate(((2.40,4.5),(1.90,4.2),(2.45,5.0),(1.70,4.4),(2.40,4.9),(1.95,4.1),(2.35,4.7))):
        tris = long((i-3)*2.25,1.14,y,i)
        t = (-6.95,-4.95,-2.95,-.98,1.05,3.05,5.05)[i]
        tris += short(t,(.95,.86,.90,.82,.92,.84,.88)[i],over_y,i)
        s.put(['alice_hair_back_lock_%d'%i,'alice_hair_back_hem_%d'%i,'alice_hair_back_tip_%d'%i],tris)
    # Black band from temple to temple. alice_band_red_2 keeps the badge.
    rig = s.rig('alice_band_red_1')
    black = ('17161b','28262e','454350')
    path = band_path((1.00,.62),(.60,.45))
    band = s.slots('alice_band_red_','alice_band_side_','alice_band_white_','alice_lace_')
    block_band(s,[n for n in band if n!=mount['part']],path,BLACK,rig)
    plate(s,mount['part'],path,badge_point(s,mount),s.cell(BLACK[2]))
    # The large bow stands at one end, so that the black shape alone tells her from Alice.
    at = (4.75,10.15,-4.62)
    for sign,name,away in ((-1,'in',(-1,.56,.12)),(1,'out',(1,-.36,.46))):
        place = frame(at,away,(-.05 if sign<0 else .30,.30,-1))
        size = 1 if sign<0 else .94
        # The outline widens from the knot a pixel at a time; a pale line runs before the end.
        rows = [(.15,.56),(.62,.60),(.62,.84),(1.10,.88),(1.10,1.10),(1.62,1.14),(1.62,1.36),(2.20,1.40),(2.20,1.62),(3.42,1.70)]
        rows = [(d*size+(LEDGE if k%2==0 and k else 0),.04,.36,w*size,.72) for k,(d,w) in enumerate(rows)]
        tris = s.block(rows,lambda x,y,o:place(y,x,o),0 if sign<0 else 1,cloth=BLACK,lit=1,folds=6,stripe=(2,))
        s.put(['alice_band_myon_bow_loop_'+name,'alice_band_myon_bow_loop_%s_tip'%name],tris,rig)
        place = frame(at,(sign*.42+.18,-1,.02),(.1,.10,-1))
        rows = [(.2,.34),(1.25,.36),(1.25,.50),(2.15,.52),(2.15,.66),(2.95,.68)]
        rows = [(d+(LEDGE if k%2==0 and k else 0),0,.17,w,.34) for k,(d,w) in enumerate(rows)]
        s.put('alice_band_myon_bow_tail_'+name,s.block(rows,lambda x,y,o:place(y,x,o),2,cloth=BLACK,lit=1,stripe=(2,)),rig)
    place = frame(at,(1,-.45,.12),(.1,.25,-1))
    rows = [(-.62,.06,.62,.40,1.2),(-.40,.06,.66,.40,1.3),(-.40+LEDGE,.06,.74,.54,1.4),(.40,.06,.74,.54,1.4),(.40+LEDGE,.06,.66,.40,1.3),(.62,.06,.62,.40,1.2)]
    s.put('alice_band_myon_bow_knot',s.block(rows,lambda x,y,o:place(x,y,o),1,cloth=('17161b','28262e','454350','5f5d6c','7b7a8a','454350')),rig)


# ---- Alice ----------------------------------------------------------------
def pleats(path, step=.36):
    """Stations at even distances along the band, whole pleats of four."""
    way = [0]
    for (a,b,_),(c,d,_) in zip(path,path[1:]):
        way.append(way[-1]+math.dist([(u+v)/2 for u,v in zip(a,b)],[(u+v)/2 for u,v in zip(c,d)]))
    n = round(way[-1]/step/4)*4+3
    out = []
    for i in range(n+1):
        t = way[-1]*i/n
        k = max(j for j in range(len(path)-1) if way[j]<=t+1e-9)
        f = (t-way[k])/(way[k+1]-way[k])
        out.append(tuple([u+(v-u)*f for u,v in zip(p,q)] for p,q in zip(path[k],path[k+1])))
    return out


def alice(s, mount):
    """Fringe parted over the nose, round bob that turns in at the chin, red band with a white
    frill on both edges (hakkei 7607, 7038; M03-011)."""
    dome(s,['alice_hair_cap_left','alice_hair_cap_right','alice_hair_crown'],3.6)
    # Pointed locks fall away from the parting on both sides; the middle one hangs between the eyes.
    locks = [(-5.72,.94,5.35,-.30,-4.70),(-3.98,.98,6.15,-.34,-5.02),(-2.12,1.02,6.62,-.40,-5.20),(-.10,1.06,5.50,.10,-5.34),
             (2.00,1.04,6.72,.42,-5.20),(3.94,.98,6.08,.34,-5.02),(5.72,.94,5.35,.30,-4.70)]
    for i,(x,w,y,out,z) in enumerate(locks):
        rows = [(y,x+out*1.5,z+.05,w*.10,.22),(y+.50,x+out*1.05,z,w*.40,.36),(y+1.05,x+out*.6,z-.02,w*.74,.46),(7.95,x+out*.1,z,w*1.0,.52),
                (8.5,x*.985,z+.16,w*1.02,.56),(9.1,x*.955,z+.48,w,.56),(9.6,x*.89,z+1.0,w*.92,.52)]
        s.put(['alice_bang_%d'%i,'alice_bang_tip_%d'%i,'alice_bang_point_%d'%i],s.lock(rows,s.hair(i,3.7 if i%2 else 3.3,.8),(.86,.62)))
    s.put('alice_bang_centre_point',s.lock([(7.30,0,-4.70,5.3,.30),(8.2,0,-4.68,5.2,.34),(9.0,0,-4.30,4.6,.34)],s.hair(0,1.2,0)))
    hang = [(0,.82,.22,.28),(.60,.42,.56,.42),(1.4,.04,.86,.56),(2.6,-.26,1.02,.66),(4.1,-.28,1.04,.74),(5.7,.02,1.02,.80),
            (7.0,.62,.99,.84),(7.9,1.40,.95,.86),(8.35,1.95,.92,.84)]
    def fall(t,half,k):
        y,sink = (1.62,.12) if k%2 else (1.28,0)
        return bob_lock(s,t,half,[(y+h*(9.62-y)/8.35,inset+sink,*rest) for h,inset,*rest in hang],s.hair(k,3.2,.8),(.84,.66))
    for sign,side in ((-1,'left'),(1,'right')):
        rows = [(1.12,sign*5.95,-3.55,.22,.26),(1.62,sign*6.32,-3.55,.44,.52),(2.5,sign*6.78,-3.50,.66,.80),(4.0,sign*7.08,-3.45,.80,.96),
                (5.8,sign*6.98,-3.40,.86,1.0),(7.3,sign*6.52,-3.30,.88,.96),(8.4,sign*5.90,-3.05,.86,.90),(9.2,sign*5.05,-2.80,.74,.80)]
        s.put(['alice_hair_front_'+side,'alice_hair_front_strand_'+side,*['alice_hair_front_tip%d_%s'%(k,side) for k in range(4)]],
              s.lock(rows,s.hair(5,3.5,.8),(.72,.72)),s.rig('alice_hair_front_'+side))
        panels = []
        for k,t in enumerate((8.75,10.72,12.69,14.66)):
            panels += fall(sign*t,1.12,k)
        s.put(['alice_hair_side_'+side,*['alice_hair_side_swell%d_%s'%(k,side) for k in range(3)],
               *['alice_hair_side_curl%d_%s'%(k,side) for k in range(3)]],panels)
    lining(s,['alice_hair_back_left','alice_hair_back_right'])
    for i in range(7):
        s.put(['alice_hair_back_lock_%d'%i,'alice_hair_back_hem_%d'%i,'alice_hair_back_tip_%d'%i],fall((i-3)*2.25,1.26,i))
    rig = s.rig('alice_band_red_1')
    red = ('98222e','c8343f','e25d62')
    white = ('cfd2dc','f1f2f6','ffffff')
    path = band_path((1.00,.61),(.60,.42))
    ribbon_band(s,[n for n in s.slots('alice_band_red_','alice_band_side_') if n!=mount['part'] and 'lace' not in n],path,red,rig)
    plate(s,mount['part'],path,badge_point(s,mount),s.cell(red[1]))
    folds = pleats(path)
    lace = s.slots('alice_lace_','alice_band_white_','alice_band_side_lace_')
    half = len(lace)//2
    # Whole pleats only as far as the band itself shows between the locks.
    frill(s,lace[:half],folds[8:-8],0,white,rig,.62,.20,.20,.24,.20)
    frill(s,lace[half:],folds[4:-4],1,white,rig,.66,.20,.24,.24,.34)


# ---- Patchouli ------------------------------------------------------------
def cloth(colours, creases=1):
    """One lobe of gathered cloth: creases that die away upwards and a light shoulder."""
    deep,shade,base,light = [tuple(bytes.fromhex(c))+(255,) for c in colours]
    tile = Image.new('RGBA',(16,16))
    for x in range(8):
        for y in range(8):
            c = light if y==3 and 2<=x<=5 else base
            if creases:
                if x==0 and y>=5 or x in (1,7) and y==7 or x==4 and y==7:
                    c = shade
                if x==0 and y==7:
                    c = deep
            tile.paste(c,(2*x,2*y,2*x+2,2*y+2))
    return tile


def seat(s, mount, at, normal, size, cell, up=(0,1,0)):
    """Turn the box that carries the badge into a thin seat on the cloth. Vertex order and count stay."""
    name = mount['part']
    point = badge_point(s,mount)
    rows = stock(s.raw[name],s.fits.get(name),s.model)
    lo,hi = [min(r[i] for r in rows) for i in range(3)],[max(r[i] for r in rows) for i in range(3)]
    n = _unit(normal)
    along = _unit(_cross(n,up))
    if along[0]<0:
        along = [-v for v in along]
    rise = _unit(_cross([-v for v in n],along))
    out = []
    for r in rows:
        a,b = [(r[i]-point[i])/(hi[i]-lo[i])*size[i] for i in (0,1)]
        d = .012-.2*(r[2]-lo[2])/(hi[2]-lo[2])
        out.append((*[o+u*a+v*b+w*d for o,u,v,w in zip(at,along,rise,n)],cell[0]/256,(192+cell[1])/256,*r[5:]))
    s.study.parts[name] = [out[i:i+3] for i in range(0,len(out),3)]
    s.finish[name] = 'mesh'


def mob_cap(s, slots, rows, z0, tile, colours, weight, lobes=12, lift=.45, drop=.35, power=.70):
    """A gathered cap: wavy hem, seam, soft crown. rows: (y, rx, rz, fold, tilt 0..1), inside of the hem first."""
    section = even(4*lobes,power)
    shade,hem,edge = [s.cell(c) for c in colours]
    rings = []
    for y,rx,rz,fold,tilt in rows:
        ring = []
        for i,(a,b) in enumerate(section):
            wave = (-1,.25,1,.25)[i%4]*fold
            # The hem rises over the forehead and falls over the ears.
            rise = lift*max(0,-b)**2*(1-a*a)-drop*abs(a)**3
            ring.append(((rx+wave)*a,y+tilt*rise-(.5*wave if tilt==1 else 0),z0+(rz+wave)*b))
        rings.append(ring)
    seam = next(k for k,r in enumerate(rows) if r[4]<1)
    low,high = rows[seam][0],rows[-1][0]
    way = [0]
    for a,b in zip(rows[seam:],rows[seam+1:]):
        way.append(way[-1]+math.hypot(b[0]-a[0],(b[1]-a[1])*.6))
    def paint(j,i):
        if j<seam:
            return shade if j<2 else edge if j==2 else hem if i%4 in (1,2) else edge
        return tile,i%4/4,(i%4+1)/4,1-way[j-seam+1]/way[-1],1-way[j-seam]/way[-1]
    s.put(slots,s.loft(rings,paint),weight)


def small_bow(s, slots, at, face, colours, weight, size=1.0, tilt=0):
    """Two short loops and a knot, tied in front of a lock."""
    tris = []
    for sign in (-1,1):
        rows = [(.12,0,.26,.22,.2),(.55,0,.52,.30,.35),(1.12,0,.70,.26,.7),(1.42,0,.72,.18,1)]
        place = frame(at,(sign,.10+sign*tilt,0),face)
        tris += outward(turned(wing(s,[(x*size,m,w*size,d*size,c) for x,m,w,d,c in rows],colours),place))
    place = frame(at,(1,tilt,0),face)
    tris += outward(turned(knot(s,0,0,.06*size,.30*size,.34*size,.36*size,colours),place))
    s.put(slots,tris,weight)


def patchouli(s, mount):
    """Soft mob cap with puffs at the sides, whole locks tied by two bows each, long hair that
    flares at the hem (hakkei 8508, 8511, 5358; EH07-001, M07-001)."""
    dome(s,['patchouli_cap','patchouli_crown'],2.6)
    edges = [-6.90,-4.45,-1.62,1.20,4.25,6.90]
    for i,(a,b) in enumerate(zip(edges,edges[1:])):
        outer = i in (0,4)
        x,w = (a+b)/2,(b-a)/2
        y = 5.62 if outer else (6.92,7.06,6.96)[i-1]
        z = [-4.62,-5.12,-5.28,-5.12,-4.62][i]
        gap = .06 if outer else .08
        rows = [(y,x+(.10 if i<2 else -.10),z,w*.90,.40),(y+.30,x,z-.02,w-gap,.46),(y+1.1,x,z-.02,w,.52),
                (8.3,x*.995,z+.08,w+.03,.56),(9.0,x*.97,z+.40,w,.56),(9.45 if outer else 10.0,x*.92,z+.95,w*.95,.52)]
        s.put([n for n in s.slots('patchouli_soft_fringe_%d_'%i)],s.lock(rows,s.hair(i,3.3 if i%2 else 3.0,.9),(.92,.74)))
    s.put(s.slots('patchouli_fringe_soft_sheen_'),s.lock([(7.0,0,-4.70,5.4,.28),(8.2,0,-4.70,5.6,.32),(9.2,0,-4.3,5.0,.34)],s.hair(0,.4,0)))
    hang = [(0,-.52,.90,.46),(.45,-.56,.97,.54),(1.3,-.46,1.0,.60),(3.2,-.10,1.0,.68),(5.2,.12,1.0,.76),
            (7.0,.46,1.0,.82),(7.9,1.08,.96,.86),(8.45,1.95,.92,.84)]
    def cut(t,half,k):
        y,sink = (.92,.10) if k%2 else (.66,0)
        return bob_lock(s,t,half,[(y+h*(9.28-y)/8.45,inset+sink,*rest) for h,inset,*rest in hang],s.hair(k,2.7,.9))
    lining(s,['patchouli_back'],1.2)
    for i in range(7):
        s.put(['patchouli_back_lock_%d'%i,'patchouli_long_back_hem_%d'%i],cut((i-3)*2.30,1.24,i))
    rig = s.rig('patchouli_bonnet_rim')
    ribbons = {'blue':('263f8c','3557b4','4a72d6','6f94ee'),'red':('8c1f2b','b32a35','d23c44','ec6a68')}
    for sign,side in ((-1,'left'),(1,'right')):
        panels = []
        for k,t in enumerate((9.15,11.25,13.35,15.35)):
            panels += cut(sign*t,1.18,k)
        s.put(s.slots('patchouli_cheek_curtain_%s_'%side),panels)
        # The lock on the hand bones: a tail that swells between its two ties.
        chain = s.chain('patchouli_cheek_lock_'+side,'patchouli_resting_tuft_'+side)
        rows = [(9.32,6.30,-3.35,.72,.75),(8.7,6.66,-3.80,1.04,1.02),(7.6,7.06,-4.25,1.26,1.18),(6.2,7.55,-4.68,1.30,1.22),
                (5.0,7.98,-4.98,1.08,1.05),(4.45,8.14,-5.08,.80,.80),(4.05,8.24,-5.14,.80,.80),(3.5,8.36,-5.22,1.05,1.05),
                (2.7,8.50,-5.42,1.14,1.12),(1.95,8.60,-5.66,.96,.95),(1.55,8.64,-5.82,.72,.72),(1.20,8.66,-6.00,.72,.72),
                (.80,8.70,-6.28,1.00,.86),(.38,8.76,-6.58,1.22,.92),(.06,8.80,-6.74,1.30,.90)]
        tris = s.lock([(y,sign*x,z,w,d) for y,x,z,w,d in rows][::-1],s.hair(1,3.3,1),(.70,.66),warp=None)
        s.put(s.slots('patchouli_cheek_lock_%s_'%side,'patchouli_resting_tuft_%s_'%side),tris,lambda p:chain(p[1]))
        upper,lower = ('red','blue') if sign>0 else ('blue','red')
        face = (sign*.30,.12,-1)
        small_bow(s,s.slots('patchouli_lock_sheen_%s_'%side),(sign*8.26,4.25,-6.00),face,ribbons[upper],chain(4.25),1.05)
        small_bow(s,s.slots('patchouli_terminal_neck_'+side,'patchouli_terminal_tie_'+side,'patchouli_terminal_knot_'+side),
                  (sign*8.72,1.38,-6.70),face,ribbons[lower],chain(1.38),.98)
    # The cap. Its crown keeps the height of the old one, the hem lies over the roots of the hair.
    pink = ('c7a1b8','dcbfd0','f1dbe6','faebf3')
    rows = [(9.95,6.3,5.0,0,1),(9.45,7.5,6.15,.16,1),(9.42,7.95,6.55,.20,1),(9.78,8.00,6.60,.20,1),(10.12,7.30,5.95,.10,.6),
            (10.42,7.02,5.62,.02,.35),(10.70,7.42,5.92,.10,.2),(11.20,7.72,6.14,.06,0),(12.00,7.62,6.06,0,0),
            (12.80,6.90,5.48,0,0),(13.46,5.45,4.32,0,0),(13.84,3.40,2.70,0,0),(13.95,1.20,.95,0,0)]
    bonnet = [n for n in s.slots('patchouli_bonnet_','patchouli_frill_') if n!=mount['part'] and 'corner' not in n]
    mob_cap(s,bonnet,rows,.0,s.tile(cloth(pink)),(pink[0],'f7e6ef','fff8fb'),rig)
    for sign,side in ((-1,'-1'),(1,'1')):
        puff = [(10.05,.62,1.0),(10.35,1.22,1.75),(10.95,1.62,2.30),(11.65,1.66,2.36),(12.30,1.30,1.90),(12.68,.66,1.0)]
        tile = s.tile(cloth(pink))
        rings = s.rings([(y,sign*(7.95-.10*abs(y-11.3)),-.30,rx,rz) for y,rx,rz in puff],superellipse(16,.80))
        way = [(p[0]-puff[0][0])/(puff[-1][0]-puff[0][0]) for p in puff]
        s.put(s.slots('patchouli_bonnet_corner_rim'+side,'patchouli_bonnet_corner_body'+side,'patchouli_bonnet_corner_top'+side),
              s.loft(rings,lambda j,i:(tile,i%4/4,(i%4+1)/4,1-way[j+1],1-way[j])),rig)
        tails = []
        for along in ((sign,.02,-.10),(sign*.62,-.86,-.16)):
            place = frame((sign*8.55,10.30,-1.55),along,(0,0,-1))
            tails += outward(turned(wing(s,[(-.2,0,.34,.17,.8),(.9,0,.42,.17,.8),(1.75,0,.52,.14,.8)],ribbons['blue' if sign>0 else 'red']),place))
        s.put(s.slots('patchouli_side_frill_%s_'%side,'patchouli_hat_ribbon_'+side),tails,rig)
    # A flat seat on the front of the crown, and the moon on the other side of it.
    seat(s,mount,(-3.2,11.60,-5.93),(-.16,.10,-1),(.5,.5),s.cell(pink[2]))
    moon(s,s.slots('patchouli_crescent_'),(3.05,12.10,-6.20),(.10,.16,-1),rig)


# ---- Reimu ----------------------------------------------------------------
def scallops(s, path, colours, depth=.52, thick=.30, wave=.13, step=.30):
    """A gathered white edge along a flat path of ((x,y), outward (x,y), z): two stations on each fold, two in each valley."""
    shade,base,light = [s.cell(c) for c in colours]
    way = [0]
    for (a,*_),(b,*_) in zip(path,path[1:]):
        way.append(way[-1]+math.dist(a,b))
    n = round(way[-1]/step/4)*4+3
    rings = []
    for i in range(n+1):
        t = way[-1]*i/n
        k = max(j for j in range(len(path)-1) if way[j]<=t+1e-9)
        f = (t-way[k])/(way[k+1]-way[k])
        (x,y),(nx,ny),z = [[u+(v-u)*f for u,v in zip(p,q)] if isinstance(p,tuple) else p+(q-p)*f for p,q in zip(path[k],path[k+1])]
        nx,ny = _unit((nx,ny))
        fold = i%4 in (1,2)
        out = depth*(1 if fold else .72)
        push = wave if fold else -wave
        rings.append([(x-.12*nx,y-.12*ny,z-thick*.7),(x+out*nx,y+out*ny,z+push-thick*.55),
                      (x+out*nx,y+out*ny,z+push+thick*.55),(x-.12*nx,y-.12*ny,z+thick*.7)])
    def paint(j,i):
        return light if i in (0,2) and j%4==1 else shade if j%4==3 else base
    return outward(s.loft(rings,paint))


def ribbon_bow(s, mount):
    """The big bow at the back: two loops that open outwards from one knot, white line and gathered white edge,
    two broad tails (hakkei 7017, M04-001, the user's house picture). Place and size are the approved ones."""
    box = s.box('bow_outer_-1')
    dy,dz = sum(box[1])/2-9.375,sum(box[2])/2-5.61
    move = lambda x,y,z:(x,y+dy,z+dz)
    red = ('8f1720','b3202a','cf3a40','f4f1ee')
    white = ('c9c8cf','f1f0f2','ffffff')
    for sign,side in ((-1,'left'),(1,'right')):
        key = '_%d'%sign
        rig = s.rig('bow_hem'+key)
        rows = [(.35,9.05,.78,.52,.10),(1.30,9.08,1.02,.62,.25),(2.90,9.16,1.60,.62,.45),(4.70,9.26,2.12,.56,.70),
                (6.30,9.35,2.38,.46,.90),(6.72,9.36,2.42,.45,.95),(7.05,9.37,2.44,.44,.95),(7.75,9.38,2.46,.40,1),(8.02,9.38,2.40,.34,1)]
        loop = turned(wing(s,rows,red,(5,)),lambda x,y,z:move(sign*x,y,5.61+z))
        edge = [((7.05,6.95),(0,-1),5.61),((7.80,6.98),(.35,-1),5.61),((8.00,7.20),(1,-.35),5.61),((8.04,9.38),(1,0),5.61),
                ((8.00,11.56),(1,.35),5.61),((7.80,11.78),(.35,1),5.61),((7.05,11.81),(0,1),5.61)]
        hem = turned(scallops(s,edge,white),lambda x,y,z:move(sign*x,y,z))
        slots = [n for n in s.slots('bow_inner'+key,'bow_middle'+key,'bow_outer'+key,'bow_hem'+key,'bow_edge'+key,'bow_fold_0'+key,'bow_fold_1'+key)
                 if not mount or n!=mount['part']]
        s.put(slots,outward(loop),rig)
        s.put([n for n in s.slots('bow_frill_') if n.endswith(key)],outward(hem),rig)
        # Tails run along the old path down to the same hem.
        place = frame((sign*.55,8.75,6.02),(sign*2.62,-4.10,.42),(0,.1,1))
        size = math.hypot(2.62,4.10)
        tail = wing(s,[(0,0,.52,.24,.4),(1.3,0,.74,.24,.5),(3.2,0,.88,.22,.6),(size-.62,0,.96,.20,.6),(size-.36,0,.97,.20,.6),(size,0,.98,.18,.6)],red,(3,))
        fringe = scallops(s,[((size-.05,-.95),(1,0),0.),((size-.05,.95),(1,0),0.)],white,.40,.26,.10,.24)
        tris = turned(outward(tail),lambda x,y,z:move(*place(x,y,z)))+turned(outward(fringe),lambda x,y,z:move(*place(x,y,z)))
        half = len(tail)
        s.put(['bow_tail_top'+key,'bow_tail_mid'+key,'bow_tail_end'+key,'bow_tail_hem'+key],outward(tris[:half])+outward(tris[half:]),rig)
    knob = knot(s,0,9.05,5.52,.86,1.08,.78,red)
    folds = knot(s,.30,9.05,6.20,.13,.86,.16,(red[0],red[0],red[1],red[3]))
    s.put(['bow_knot','bow_knot_fold'],turned(knob,move)+turned(folds,move),s.rig('bow_knot'))
    if mount:
        seat(s,mount,move(6.45,11.24,5.10),(0,0,-1),(.4,.4),s.cell(red[2]))


def reimu(s, mount):
    """Bow for every form; the full heads also get a rounded crown. Fringe, tubes and locks are the approved ones."""
    ribbon_bow(s,mount)
    if s.form in ('reimu','reimu_face'):
        dome(s,['hair_cap','crown'],2.2)
        s.put(['back_hair','back_hair_lower'],s.lock([(3.72,0,5.05,6.1,.55),(5.2,0,5.08,6.3,.62),(7.2,0,4.95,6.2,.75),(8.6,0,4.2,5.4,.85),(9.4,0,3.4,4.5,.9)],s.hair(0,1.2,0)))


# ---- Chen -----------------------------------------------------------------
def ear(s, sign, colours):
    """A solid cat ear: dark back that tapers to the tip, hollow front with a pale rim of fur and pink inside."""
    deep,base,light,cream,pink = [s.cell(c) for c in colours]
    tip,root = (sign*8.42,11.05,-4.80),(sign*6.28,8.15,-4.42)
    axis = [a-b for a,b in zip(tip,root)]
    size = math.sqrt(sum(a*a for a in axis))
    place = frame(root,axis,(sign*.16,.05,-1))
    rows = [(0,1.30,.78,.62),(.16,1.42,.80,.80),(.40,1.12,.66,.80),(.66,.70,.47,.65),(.88,.28,.27,.3),(1,.07,.10,0)]
    rings = []
    for t,w,d,hollow in rows:
        rings.append([place(t*size,w*u,d*v) for u,v in (
            (-1,.35),(-.74,1),(-.50,1-.35*hollow),(-.16,1-1.15*hollow),(.16,1-1.15*hollow),(.50,1-.35*hollow),(.74,1),(1,.35),
            (.80,-.55),(.30,-1),(-.30,-1),(-.80,-.55))])
    lit = (base,cream,cream,pink,cream,cream,base,light,light,base,deep,deep)
    return outward(s.loft(rings,lambda j,i:(deep if i in (9,10,11) else base) if j==4 else lit[i]))


def chen(s, mount):
    """Soft pillow cap that sits on the hair, solid ears with a dark back, dark tails with white tips
    (hakkei 7487, 8369; EH01-007). The hair is the approved one."""
    dome(s,['chen_cap','chen_crown'],3)
    s.put('chen_back',s.lock([(4.55,0,5.05,6.1,.56),(5.6,0,5.05,6.2,.62),(7.2,0,4.9,6.0,.75),(8.6,0,4.2,5.4,.85),(9.4,0,3.4,4.5,.9)],s.hair(0,2,0)))
    rig = s.rig('chen_hat_upper')
    green = ('23672b','37862f','4ba73a','68c04f')
    rows = [(9.75,5.2,3.9,0,1),(9.26,5.95,4.50,.13,1),(9.22,6.32,4.80,.17,1),(9.55,6.36,4.83,.17,1),(9.86,5.86,4.40,.08,.6),
            (10.14,5.62,4.20,.02,.3),(10.44,5.98,4.50,.10,.2),(10.95,6.24,4.70,.05,0),(11.62,6.08,4.58,0,0),
            (12.24,5.20,3.92,0,0),(12.64,3.70,2.78,0,0),(12.84,1.40,1.05,0,0)]
    mob_cap(s,[n for n in s.slots('chen_hat_') if n!=mount['part']],rows,.22,s.tile(cloth(green)),('c9b88c','fff6d4','fffbe8'),rig,
            lobes=11,lift=.42,drop=.30,power=.68)
    seat(s,mount,(2.56,11.28,-4.42),(.10,.10,-1),(.4,.4),s.cell(green[2]))
    dark = ('241c1c','362a29','4d3d3a','f6e7c8','e29994')
    for sign,side in ((-1,'left'),(1,'right')):
        slots = [n for n in s.slots('chen_ear_') if n.startswith('chen_ear_') and side in n and 'earring' not in n]
        s.put(slots,ear(s,sign,dark),s.rig('chen_ear_block_%s0'%side))
    # Same tails, other fur: dark with a white end.
    for side in ('left','right'):
        segments = s.slots('chen_tail_'+side)
        for k,name in enumerate(segments):
            rows = stock(s.raw[name],s.fits.get(name),s.model)
            faces = []
            for i in range(0,len(rows),3):
                t = rows[i:i+3]
                n = _cross([b-a for a,b in zip(t[0][:3],t[1][:3])],[b-a for a,b in zip(t[0][:3],t[2][:3])])
                rgb = ('d9d4c8','f3f0e6','ffffff') if k>=len(segments)*.7 else dark[:3]
                c = s.cell(rgb[2 if n[1]>.5*max(map(abs,n)) else 0 if n[1]<-.5*max(map(abs,n)) else 1])
                faces.append([(*r[:3],c[0]/256,(192+c[1])/256,*r[5:]) for r in t])
            s.study.parts[name] = faces
            s.finish[name] = 'mesh'


def moon(s, slots, at, face, weight, radius=1.72, turn=0):
    """A crescent with two sharp tips and a rounded rim, open towards the upper outside."""
    deep,base,light = s.cell('c79a2c'),s.cell('f0cc45'),s.cell('fff0a0')
    place = frame(at,(1,0,0),face)
    rings = []
    n = 14
    for k in range(n+1):
        a = math.radians(turn+168-(246*k/n))
        w = .03+.62*math.sin(math.pi*k/n)**.8
        r = radius-w
        c,q = math.cos(a),math.sin(a)
        d = .10+.18*math.sin(math.pi*k/n)
        rings.append([place((r+w*u)*c,(r+w*u)*q,d*v) for u,v in ((-.72,-1),(.72,-1),(1,-.4),(1,.6),(.72,1),(-.72,1),(-1,.6),(-1,-.4))])
    s.put(slots,s.loft(rings,lambda j,i:(deep,deep,base,light,base,light,base,deep)[i]),weight)


MOUNTS = json.loads((Path(__file__).resolve().parents[4]/'src/main/resources/assets/mcyukkuri/yukkuri/badge_mounts.json')
                    .read_text(encoding='utf-8'))
KINDS = {'reimu':reimu,'myon':myon,'alice':alice,'chen':chen,'patchouli':patchouli}


def refine(study, model, fits, mount, form):
    family = form.split('_')[0]
    s = Sculptor(study,model,fits)
    s.form = form
    if family not in KINDS or form.startswith('house_') or form.endswith('_bean'):
        return {}
    KINDS[family](s,MOUNTS['variants'][form] if form in MOUNTS['variants'] else None)
    s.compact()
    return s.finish
