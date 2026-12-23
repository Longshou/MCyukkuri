"""Shapes that follow the wiki pictures, one function per kind. Coordinates use the fitted rest pose."""
import json
import math
from pathlib import Path

from PIL import Image

from finish import stock
from mesh import LEDGE, PX, Sculptor, even, octagon, paint, shades, superellipse, tones, weave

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
    """One clean band in straight pieces that follow the head: bevelled edges, pixels along its run."""
    ramp = [s.cell(c) for c in cloth]
    at = s.sheet(paint(cloth,weave(1,24),2))
    way = [0]
    for (a,b,_),(c,d,_) in zip(path,path[1:]):
        way.append(way[-1]+math.dist([(u+v)/2 for u,v in zip(a,b)],[(u+v)/2 for u,v in zip(c,d)]))
    rings = [[tuple(u+(v-u)*t+w*h for u,v,w in zip(f,b,n)) for t,h in
              ((0,-.3),(-.04,lift+thick-.10),(.06,lift+thick),(.94,lift+thick),(1.04,lift+thick-.10),(1,-.3))] for f,b,n in path]
    def pixels(j, i):
        if i!=2:
            return ramp[(0,1,3,0,0,0)[i]]
        # The sheet is 6 long; a piece that would run over its end starts again at its root.
        a = way[j]%6
        a = a if a+way[j+1]-way[j]<=6 else 0
        return at,0,.55/2,a/4,(a+way[j+1]-way[j])/4
    s.put(slots,s.loft(rings,pixels),weight)


def over_the_ears(path, back=0):
    """The same band, its last three stations drawn out over the fringe and down behind the side locks."""
    ends = [((4.95,8.80,-4.40),(5.70,9.00,-3.38),(.52,.68,-.50)),((5.92,7.95,-4.22),(6.25,8.05,-3.18),(.88,.20,-.42)),
            ((6.15,6.80,-4.00),(6.35,6.80,-2.95),(.96,0,-.28))]
    ends = [((f[0],f[1],f[2]+back),(b[0],b[1],b[2]+back),n) for f,b,n in ends]
    left = [tuple((-p[0],*p[1:]) for p in e) for e in ends[::-1]]
    return left+list(path[3:-3])+ends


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


def hanging(s, t, half, end, k, cuts, fall, depth=.85, lift=0, base=3, shift=0, **light):
    """One stepped lock on the plan of the bob. shift: another grain than the lock beside it."""
    return s.block(stepped(end,0,half,cuts[k%len(cuts)],fall,depth,lift),round_the_head(t),k+shift,base,lit_side(t),**light)


def swept(points):
    """A lock that follows a line over the head. points: (position, outward normal), root first.

    Returns the map of (x, -way from the root, outward) and the way of every point."""
    way = [0]
    for (a,_),(b,_) in zip(points,points[1:]):
        way.append(way[-1]+math.dist(a,b))
    def place(x, y, o):
        t = min(max(-y,0),way[-1]-1e-6)
        k = max(j for j in range(len(way)-1) if way[j]<=t)
        f = (t-way[k])/(way[k+1]-way[k])
        (a,m),(b,n) = points[k],points[k+1]
        up = _unit([u+(v-u)*f for u,v in zip(m,n)])
        side = _unit(_cross(up,[v-u for u,v in zip(a,b)]))
        return tuple(u+(v-u)*f+w*x+q*o for u,v,w,q in zip(a,b,side,up))
    return place,way


def way_down(place, way, y):
    """Way from the root at which a swept lock has come down to height y."""
    lo,hi = 0,way[-1]
    for _ in range(30):
        mid = (lo+hi)/2
        lo,hi = (mid,hi) if place(0,-mid,0)[1]>y else (lo,mid)
    return lo


def crown(s, slots, strips, base=3, brow=-3.6, sweep=1.30, lift=.31):
    """Locks that run from the band over the crown and fall over the back in one piece, each to its own height,
    with a few short ones on the seams, over one dark shell that closes the gaps.

    strips: (x, half width, height, end on the back or, for a short lock, its length on the crown, cuts)."""
    under = [(y,x,z,max(.3,rx-.35),max(.3,rz-.35)) for y,x,z,rx,rz in ((r[0]-.42,*r[1:]) for r in CROWN)]
    s.put(slots[0],s.loft(s.rings(under,ROUND),s.cell(tones(s.species)[max(0,base-3)])))
    tris = []
    for i,(x,w,top,end,cuts) in enumerate(strips):
        on = round_the_head(x*sweep)
        out = [v-u for u,v in zip(on(0,5,0),on(0,5,1))]
        lean = lambda a:(out[0]*math.sin(a),math.cos(a),out[2]*math.sin(a))
        # All follow one round back; every second lock lies a little higher, so that each has its own edge.
        up = lift+.13*(i%2)
        line = [((x,top,brow),(0,1,0)),((x*1.02,top,.9),(0,1,0)),(on(0,top-.38,up-3.55),lean(.35)),
                *[(on(0,y,up+o),lean(a)) for y,o,a in ((9.20,-2.15,.75),(8.35,-1.24,1.0),(7.35,-.56,1.25),(6.30,-.18,1.45),(4.8,-.02,1.57),(2.8,-.04,1.57))]]
        place,way = swept(line)
        short = end<0
        stop = -end if short else way_down(place,way,end)
        knots = [(-stop-1,0,1.0 if short else 1.16)]+[(-t,0,f) for t,f in list(zip(way,(1,1.04,1.10,1.16,1.18,1.18,1.17,1.16)))[::-1] if t<stop]
        rows = stepped(-stop,0,w*knots[0][2],cuts,knots,.62 if short else .85,0,.08)
        # stepped() widens from the tip; the front ends in one low step behind the band.
        rows = [(y,m,o,min(h,w*along(knots,y)[1]),d) for y,m,o,h,d in rows if y<-.95]
        rows += [(-.9,0,0,w,.8),(-.9+LEDGE,0,-.34,w,.6),(0,0,-.40,w,.6)]
        tris += s.block(rows,place,i+2,base+(1 if short else 0),lit_side(x*sweep or .01),glint=-2.2 if short else -way_down(place,way,7.6))
    s.put(slots[1:],tris)


# ---- Myon -----------------------------------------------------------------
def myon(s, mount):
    """Straight-cut fringe with short slits, straight bob, one large bow at the end of the band
    (M03-011, EH25-006, EH33-004)."""
    long,brief = [(.40,1,2),(.45,1,0)],[(.40,1,1)]
    crown(s,['alice_hair_cap_left','alice_hair_cap_right','alice_hair_crown'],
          [(-5.02,.88,9.92,4.9,long),(-3.42,.86,10.40,4.1,[(.40,2,1),(.45,0,1)]),(-1.72,.88,10.72,5.3,long),(.02,.88,10.80,4.4,[(.45,1,1),(.40,1,0)]),
           (1.76,.88,10.72,5.0,[(.40,2,1),(.45,0,1)]),(3.44,.86,10.40,4.2,long),(5.02,.88,9.92,5.1,[(.45,1,1),(.40,1,0)]),
           (-2.60,.62,10.86,-6.1,brief),(-.78,.58,11.02,-7.2,[(.35,1,0)]),(1.02,.60,11.04,-5.7,brief),(2.66,.60,10.84,-6.8,[(.35,0,1)])],4)
    # The fringe: a straight edge with short slits, and a second, shorter layer that lies over the roots.
    s.put('alice_bang_centre_point',s.loft(s.rings([(7.32,0,-4.72,4.95,.30),(8.1,0,-4.70,5.0,.34),(9.0,0,-4.30,4.6,.34)],octagon()),s.cell(s.ramp(0))))
    edges = [-6.20,-4.72,-2.86,-.98,1.10,2.92,4.72,6.20]
    face = [5.16,5.50,5.70,5.78,5.70,5.50,5.16]
    cuts = [[(.50,1,2),(.50,1,0)],[(.25,0,1)],[(.25,1,0)],[(.25,1,1)],[(.25,0,1)],[(.25,1,1)],[(.50,2,1),(.50,0,1)]]
    for i,(a,b) in enumerate(zip(edges,edges[1:])):
        x,w = (a+b)/2,(b-a)/2
        # Every root ends under the front edge of the band, which falls towards the temples.
        root = lambda x:along([(0,9.58),(1.4,9.58),(3.8,9.15),(4.9,8.72),(5.6,8.30)],abs(x))[0]
        front = lambda out,x:[(5.4,out,1),(root(x)-1.25,out-.06,1),(root(x)-.6,out-.40,.99),(root(x),out-.95,.95)]
        end = (5.62,6.98,7.10,6.90,7.06,6.98,5.62)[i]
        tris = s.block(stepped(end,x,w-.05,cuts[i],front(face[i]+(.0 if i%2 else .10),x),.85),ahead,i,4,glint=8.7)
        s.put(['alice_bang_%d'%i,'alice_bang_tip_%d'%i],tris)
        # Few narrow locks lie over the seams, long enough to read as strands and not as a second row of blocks.
        over_it = {0:(-4.45,7.45,.56),1:(-2.70,7.75,.46),3:(1.30,7.50,.60),4:(3.05,7.80,.44),5:(4.55,7.35,.50)}.get(i)
        if over_it:
            u,y,half = over_it
            tris = s.block(stepped(y,u,half,[(.25,1,1),(.25,0,1)] if half>.5 else [(.25,1,0)],front(min(face[i],face[min(i+1,6)])+.24,u),.5),ahead,i+1,5,glint=8.7)
            s.put('alice_bang_point_%d'%i,tris)
        else:
            s.study.parts['alice_bang_point_%d'%i] = []
            s.finish['alice_bang_point_%d'%i] = 'mesh'
    # The bob: long locks below, shorter ones over them, both cut in steps.
    fall = [(1.2,-.12,1),(2.4,-.02,1),(4.6,-.02,1),(6.4,-.22,1),(7.5,-.62,1),(8.4,-1.25,.97),(9.0,-1.85,.93),(9.3,-2.25,.90)]
    lower = [[(.50,2,2),(.50,1,0)],[(.50,1,3),(.25,0,1)],[(.25,2,1),(.50,1,1)],[(.50,2,2),(.50,1,1)]]
    upper = [[(.25,2,1),(.50,1,0)],[(.50,1,2),(.25,0,1)],[(.50,2,1),(.25,1,0)]]
    long = lambda t,half,end,k:hanging(s,t,half,end,k,lower,fall,shade=4.9)
    short = lambda t,half,end,k:hanging(s,t,half,end,k,upper,fall,.62,.30,4,1,glint=7.0)
    for sign,side in ((-1,'left'),(1,'right')):
        # The lock before the ear comes from behind the band and falls over its end. It works as a hand, so it
        # keeps its reach.
        line = [((5.10,9.70,-2.35),(.5,.86,0)),((6.35,8.95,-2.95),(.82,.57,0)),((7.05,7.60,-3.38),(.98,.2,0)),
                ((7.36,5.20,-3.45),(1,0,0)),((7.34,3.10,-3.45),(1,0,0)),((7.18,1.10,-3.45),(1,0,0))]
        place,way = swept([((sign*p[0],*p[1:]),(sign*n[0],*n[1:])) for p,n in line])
        at = lambda y:-way_down(place,way,y)
        hang = [(-t,0,f) for t,f in zip(way,(.80,.94,1,1,1,1))][::-1]
        tris = s.block(stepped(at(1.20),0,.98,[(.50,2,1),(.50,1,1),(.50,0,1)],hang,1.45),place,5,4,sign,True,glint=at(6.4))
        tris += s.block(stepped(at(3.60),0,.64,[(.50,1,1),(.50,1,0)],[k for k in hang if k[0]<-.9]+[(-.8,0,.9)],.5,.24),place,2,5,sign,glint=at(7.0))
        s.put(['alice_hair_front_'+side,'alice_hair_front_strand_'+side,*['alice_hair_front_tip%d_%s'%(k,side) for k in range(4)]],
              tris,s.rig('alice_hair_front_'+side))
        tris = []
        for k,(t,y) in enumerate(((8.75,2.20),(10.72,2.70),(12.69,2.20),(14.66,2.90))):
            tris += long(sign*t,1.0,y,k)
        for k,(t,y) in enumerate(((7.05,4.45),(9.10,5.00),(11.05,4.00),(12.95,4.90),(14.75,4.30))[sign<0:]):
            tris += short(sign*t,(.92,.84,.90,.86,.92)[k+(sign<0)],y,k)
        s.put(['alice_hair_side_'+side,*['alice_hair_side_swell%d_%s'%(k,side) for k in range(3)],
               *['alice_hair_side_curl%d_%s'%(k,side) for k in range(3)]],tris)
    lining(s,['alice_hair_back_left','alice_hair_back_right'])
    for i,y in enumerate((2.40,1.90,2.45,1.70,2.40,1.95,2.35)):
        tris = long((i-3)*2.25,1.14,y,i)
        s.put(['alice_hair_back_lock_%d'%i,'alice_hair_back_hem_%d'%i,'alice_hair_back_tip_%d'%i],tris)
    # Black band from ear to ear. alice_band_red_2 keeps the badge.
    rig = s.rig('alice_band_red_1')
    path = over_the_ears(band_path((1.00,.62),(.60,.45)))
    band = s.slots('alice_band_red_','alice_band_side_','alice_band_white_','alice_lace_')
    block_band(s,[n for n in band if n!=mount['part']],path,BLACK,rig)
    plate(s,mount['part'],path,badge_point(s,mount),s.cell(BLACK[2]))
    # The large bow stands on the band at one end, so that the black shape alone tells her from Alice.
    at = (3.95,10.45,-4.30)
    for sign,name,away,face in ((-1,'in',(-1,.50,0),(-.06,.14,-1)),(1,'out',(1,.26,.10),(.22,.14,-1))):
        place = frame(at,away,face)
        # The outline widens from the knot a pixel at a time; a pale line runs before the end.
        rows = [(.15,.50),(.62,.52),(.62,.80),(1.10,.84),(1.10,1.10),(1.62,1.14),(1.62,1.36),(2.20,1.40),(2.20,1.62),(3.25,1.70)]
        rows = [(d+(LEDGE if k%2==0 and k else 0),.04,.36,w,.72) for k,(d,w) in enumerate(rows)]
        tris = s.block(rows,lambda x,y,o:place(y,x,o),0 if sign<0 else 1,cloth=BLACK,lit=1,folds=6,stripe=(2,))
        s.put(['alice_band_myon_bow_loop_'+name,'alice_band_myon_bow_loop_%s_tip'%name],tris,rig)
        place = frame(at,(sign*.45+.10,-.86,-.48),(0,.48,-.86))
        rows = [(.2,.34),(1.0,.36),(1.0,.50),(1.7,.52),(1.7,.64),(2.35,.66)]
        rows = [(d+(LEDGE if k%2==0 and k else 0),0,.22,w,.34) for k,(d,w) in enumerate(rows)]
        s.put('alice_band_myon_bow_tail_'+name,s.block(rows,lambda x,y,o:place(y,x,o),2,cloth=BLACK,lit=1,stripe=(2,)),rig)
    # The knot stands out in front of the loops, taller than their roots and a shade lighter.
    place = frame(at,(1,0,0),(.05,.14,-1))
    rows = [(-.80,0,.62,.40,1.2),(-.56,0,.66,.42,1.3),(-.56+LEDGE,0,.78,.56,1.4),(.56,0,.78,.56,1.4),(.56+LEDGE,0,.66,.42,1.3),(.80,0,.62,.40,1.2)]
    s.put('alice_band_myon_bow_knot',s.block(rows,lambda x,y,o:place(x,y,o),1,cloth=('28262e','3a3843','56545f','74727f','918f9d','56545f')),rig)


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
    pointed = [(.30,3,2),(.35,2,1),(.40,1,0)]
    crown(s,['alice_hair_cap_left','alice_hair_cap_right','alice_hair_crown'],
          [(-5.02,.88,9.92,4.6,pointed),(-3.42,.86,10.40,3.9,[(.30,2,3),(.35,1,2),(.40,0,1)]),(-1.72,.88,10.72,4.9,pointed),(.02,.88,10.80,4.0,[(.35,2,2),(.40,1,1)]),
           (1.76,.88,10.72,4.8,[(.30,2,3),(.35,1,2),(.40,0,1)]),(3.44,.86,10.40,4.1,pointed),(5.02,.88,9.92,4.5,[(.30,2,3),(.35,1,2),(.40,0,1)]),
           (-2.58,.58,10.86,-6.6,[(.30,1,2),(.30,0,1)]),(-.86,.60,11.02,-5.6,[(.30,2,1),(.30,1,0)]),(.92,.58,11.04,-7.0,[(.30,1,2),(.30,0,1)]),(2.62,.60,10.84,-6.0,[(.30,2,1),(.30,1,0)])],3)
    # Pointed locks fall away from the parting on both sides; the middle one hangs between the eyes. They stand off
    # the forehead by their whole depth, and the dark lining looks out between their tips as their shadow.
    s.put('alice_bang_centre_point',s.loft(s.rings([(6.75,0,-4.66,5.0,.34),(8.1,0,-4.66,5.0,.36),(9.0,0,-4.30,4.6,.34)],octagon()),s.cell(s.ramp(1))))
    root = lambda x:along([(0,9.58),(1.4,9.58),(3.8,9.15),(4.9,8.72),(5.6,8.30)],abs(x))[0]
    front = lambda out,x:[(5.0,out-.10,1),(6.4,out,1),(root(x)-1.25,out-.06,1),(root(x)-.6,out-.40,.99),(root(x),out-.95,.95)]
    def tip(x, k):
        rows = ([(.35,1,5),(.35,1,4),(.40,0,3),(.35,0,1)],[(.30,1,4),(.40,0,3),(.35,0,1)])[k%2]
        return [(h,b,a) if x>0 else (h,a,b) for h,a,b in rows]
    locks = [(-5.42,.80,5.05,5.20),(-3.92,.92,6.05,5.56),(-2.14,.98,6.50,5.76),(-.06,1.06,5.45,5.96),(2.02,.98,6.60,5.76),(3.84,.92,5.95,5.56),(5.42,.80,5.05,5.20)]
    over_it = [(-4.72,.50,6.55),(-3.02,.46,7.15),(-1.22,.52,6.95),(1.14,.52,7.25),(2.96,.48,6.95),(4.66,.50,6.70),None]
    for i,(x,w,y,out) in enumerate(locks):
        cuts = tip(x,i) if i!=3 else [(.35,3,3),(.35,2,3),(.40,1,2),(.40,0,1)]
        s.put(['alice_bang_%d'%i,'alice_bang_tip_%d'%i],s.block(stepped(y,x,w,cuts,front(out,x),.90),ahead,i,3,glint=8.3))
        name = 'alice_bang_point_%d'%i
        if over_it[i]:
            u,half,y = over_it[i]
            lie = along([(0,6.0),(1.2,5.94),(3,5.72),(4.7,5.44)],abs(u))[0]+.16
            s.put(name,s.block(stepped(y,u,half,[(.30,1,2),(.30,0,1)] if u<0 else [(.30,2,1),(.30,1,0)],front(lie,u),.5),ahead,i+1,4,glint=8.3))
        else:
            s.study.parts[name],s.finish[name] = [],'mesh'
    # A round bob: it swells at the ears and turns in at the hem, every lock ends in a point.
    fall = [(1.0,-.62,1),(1.9,-.28,1),(3.2,.02,1),(5.0,.04,1),(6.5,-.22,1),(7.5,-.62,1),(8.4,-1.25,.97),(9.0,-1.85,.93),(9.3,-2.25,.90)]
    lower = [[(.30,3,3),(.35,2,2),(.40,1,1)],[(.30,2,4),(.40,1,3),(.35,0,1)],[(.35,3,2),(.35,2,1),(.30,1,1)],[(.30,4,2),(.40,3,1),(.35,1,0)]]
    upper = [[(.30,3,1),(.35,2,0),(.30,1,0)],[(.35,1,3),(.35,0,2)],[(.30,2,2),(.35,1,1)]]
    long = lambda t,half,end,k:hanging(s,t,half,end,k,lower,fall,shade=4.6)
    short = lambda t,half,end,k:hanging(s,t,half,end,k,upper,fall,.62,.30,3,1,glint=7.0)
    for sign,side in ((-1,'left'),(1,'right')):
        # The lock before the ear comes from behind the band, falls over its end, swells and turns in to the chin.
        line = [((5.10,9.70,-2.45),(.5,.86,0)),((6.35,8.95,-3.05),(.82,.57,0)),((7.12,7.60,-3.55),(.98,.2,0)),((7.50,5.40,-3.62),(1,0,0)),
                ((7.42,3.60,-3.62),(1,-.05,0)),((6.98,2.10,-3.66),(.96,-.28,0)),((6.45,1.05,-3.72),(.92,-.38,0))]
        place,way = swept([((sign*p[0],*p[1:]),(sign*n[0],*n[1:])) for p,n in line])
        at = lambda y:-way_down(place,way,y)
        hang = [(-t,0,f) for t,f in zip(way,(.80,.96,1.04,1.06,1.04,1,1))][::-1]
        tris = s.block(stepped(at(1.15),0,1.04,[(.35,1,5),(.35,1,4),(.40,0,3),(.40,0,1)],hang,1.40),place,5,3,sign,True,glint=at(6.4))
        tris += s.block(stepped(at(3.40),.10,.66,[(.35,1,3),(.35,0,2),(.40,0,1)],[k for k in hang if k[0]<-.9]+[(-.8,0,.9)],.5,.24),place,2,4,sign,glint=at(7.0))
        s.put(['alice_hair_front_'+side,'alice_hair_front_strand_'+side,*['alice_hair_front_tip%d_%s'%(k,side) for k in range(4)]],
              tris,s.rig('alice_hair_front_'+side))
        tris = []
        for k,(t,y) in enumerate(((8.75,1.70),(10.72,2.10),(12.69,1.60),(14.66,2.00))):
            tris += long(sign*t,1.02,y,k)
        for k,(t,y) in enumerate(((7.05,4.05),(9.10,4.60),(11.05,3.70),(12.95,4.50),(14.75,3.90))[sign<0:]):
            tris += short(sign*t,(.92,.88,.92,.88,.92)[k+(sign<0)],y,k)
        s.put(['alice_hair_side_'+side,*['alice_hair_side_swell%d_%s'%(k,side) for k in range(3)],
               *['alice_hair_side_curl%d_%s'%(k,side) for k in range(3)]],tris)
    lining(s,['alice_hair_back_left','alice_hair_back_right'])
    for i,y in enumerate((1.95,1.50,2.05,1.40,1.95,1.55,1.90)):
        s.put(['alice_hair_back_lock_%d'%i,'alice_hair_back_hem_%d'%i,'alice_hair_back_tip_%d'%i],long((i-3)*2.25,1.16,y,i))
    # The band runs over the head from ear to ear, both ends under the side locks, with a white frill on both edges.
    rig = s.rig('alice_band_red_1')
    red = ('7d1822','a02832','c8343f','dc5056','ee7a78','f6b0aa')
    white = ('cfd2dc','f1f2f6','ffffff')
    path = over_the_ears(band_path((1.00,.62),(.60,.45)),.18)
    block_band(s,[n for n in s.slots('alice_band_red_','alice_band_side_') if n!=mount['part'] and 'lace' not in n],path,red,rig)
    plate(s,mount['part'],path,badge_point(s,mount),s.cell(red[2]))
    folds = pleats(path)
    lace = s.slots('alice_lace_','alice_band_white_','alice_band_side_lace_')
    half = len(lace)//2
    frill(s,lace[:half],folds,0,white,rig,.50,.16,.16,.22,.16)
    frill(s,lace[half:],folds,1,white,rig,.54,.16,.20,.22,.24)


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


def gathers(s, colours, rows=40):
    """One lobe of a gathered cap, sixteen pixels wide in two sheets: creases of their own length that die away
    above the seam and a broken ring of light, in pixels as large as those of the hair."""
    ramp = colours
    crease = (11,2,0,4,0,0,7,1,0,3,0,0,6,0,2,5)
    deep = (6,0,0,1,0,0,2,0,0,0,0,0,2,0,0,2)
    stairs = (0,1,1,2,3,3,4,4,4,4,3,3,2,2,1,0)
    out = []
    for half in (0,8):
        level = []
        for y in range(rows):
            up = rows-1-y
            level.append([])
            for x in range(half,half+8):
                v = -2 if up<deep[x] else -1 if up<crease[x] else 0
                ring = up-rows*.42-stairs[x]
                if 0<=ring<(2,3,2,1)[x%4] and x not in (0,5,10,15) or up==stairs[x]+7 and x in (4,8,9):
                    v = 1
                level[-1].append(v)
        out.append(s.sheet(paint(ramp,level,2)))
    # i counts the four sides of a lobe, t runs from the top (0) to the seam (1).
    return lambda i,t0,t1:(out[i%4//2],i%2*.25,i%2*.25+.22,t0*(rows-1)/16,t1*(rows-1)/16)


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
        top,low = 1-way[j-seam+1]/way[-1],1-way[j-seam]/way[-1]
        return tile(i,top,low) if callable(tile) else (tile,i%4/4,(i%4+1)/4,top,low)
    s.put(slots,s.loft(rings,paint),weight)


def small_bow(s, slots, at, face, cloth, weight, size=1.0, tilt=0):
    """Two short loops that widen in steps and a knot in front of them, tied on a lock."""
    tris = []
    for sign in (-1,1):
        rows = [(.10,.30),(.42,.32),(.42,.52),(.88,.55),(.88,.74),(1.42,.78)]
        rows = [((d+(LEDGE if k in (2,4) else 0))*size,0,.24*size,w*size,.46*size) for k,(d,w) in enumerate(rows)]
        place = frame(at,(sign,.12+sign*tilt,0),face)
        tris += s.block(rows,lambda x,y,o:place(y,x,o),1+(sign>0),cloth=cloth,lit=1,folds=3)
    place = frame(at,(1,tilt,0),face)
    rows = [(-.40,.28,.40),(-.24,.30,.44),(-.24+LEDGE,.36,.52),(.24,.36,.52),(.24+LEDGE,.30,.44),(.40,.28,.40)]
    tris += s.block([(y*size,0,o*size,w*size,.8*size) for y,w,o in rows],lambda x,y,o:place(x,y,o),0,cloth=cloth[1:]+cloth[-1:])
    s.put(slots,tris,weight)


SIDELOCK = [(.1,8.55,-5.10,2.05,1.50),(1.5,8.52,-5.12,2.30,1.66),(3.0,8.34,-4.98,2.22,1.62),(4.6,8.02,-4.72,1.96,1.46),
            (6.2,7.56,-4.38,1.62,1.28),(7.8,7.06,-3.96,1.30,1.10),(9.0,6.66,-3.56,1.02,.94),(9.8,6.45,-3.30,.86,.82)]


def around(sign, angle):
    """A strand on the outside of the thick lock before the ear. angle: 0 looks forward, 90 away from the face."""
    a = math.radians(angle)
    c,n = (math.sin(a),-math.cos(a)),(sign*math.sin(a),-math.cos(a))
    k = (abs(c[0])**3.2+abs(c[1])**3.2)**(-1/3.2)
    def place(x, y, o):
        cx,cz,hx,hz = along(SIDELOCK,y)
        return sign*(cx+hx*c[0]*k)-n[1]*x+n[0]*o,y,cz+hz*c[1]*k+n[0]*x+n[1]*o
    return place


def patchouli(s, mount):
    """Soft mob cap with puffs at the sides, whole locks tied by two bows each, long hair that
    flares at the hem (hakkei 8508, 8511, 5358; EH07-001, M07-001)."""
    dome(s,['patchouli_cap','patchouli_crown'],2.6)
    # The fringe: five broad locks, cut straight in steps, and narrow ones over the seams.
    edges = [-6.70,-4.45,-1.62,1.20,4.25,6.70]
    cuts = [[(.50,1,3),(.50,0,1)],[(.25,2,0),(.25,0,1)],[(.25,1,2)],[(.25,0,2),(.25,1,0)],[(.50,3,1),(.50,1,0)]]
    face = [5.08,5.62,5.84,5.62,5.08]
    front = lambda out:[(5.4,out,1),(8.0,out-.08,1),(8.7,out-.36,.99),(9.4,out-.85,.95)]
    for i,(a,b) in enumerate(zip(edges,edges[1:])):
        names = s.slots('patchouli_soft_fringe_%d_'%i)
        tris = s.block(stepped((5.70,6.86,7.06,6.92,5.70)[i],(a+b)/2,(b-a)/2-.05,cuts[i],front(face[i]),.95),ahead,i,3,glint=8.3)
        for x,y,w,n in {0:((-4.30,6.55,.55,0),),1:((-2.95,7.45,.42,3),(-1.52,7.20,.50,1)),2:((.10,7.50,.44,2),),3:((1.36,7.25,.52,4),(2.95,7.50,.40,0)),4:((4.12,6.45,.58,2),)}[i]:
            out = along([(0,5.84),(1.4,5.80),(3,5.62),(4.3,5.45)],abs(x))[0]
            tris += s.block(stepped(y,x,w,[(.25,1,1),(.25,0,1)] if w>.45 else [(.25,1,0)],front(out+.22),.5),ahead,n,4,glint=8.3)
        s.put(names,tris)
    s.put(s.slots('patchouli_fringe_soft_sheen_'),s.lock([(7.0,0,-4.60,4.7,.28),(8.2,0,-4.55,4.7,.32),(9.2,0,-4.2,4.4,.34)],s.hair(0,.4,0)))
    # Long hair down to the hem that spreads outwards, a shorter layer over it.
    fall = [(.5,.50,1),(1.6,.48,1),(2.6,.36,1),(4.1,.06,1),(5.9,-.12,1),(7.6,-.46,.98),(8.4,-1.08,.95),(9.1,-1.95,.92)]
    lower = [[(.50,2,2),(.50,1,0)],[(.50,1,3),(.25,0,1)],[(.25,2,1),(.50,1,1)],[(.50,2,2),(.50,1,1)]]
    upper = [[(.25,2,1),(.50,1,0)],[(.50,1,2),(.25,0,1)],[(.50,2,1),(.25,1,0)]]
    long = lambda t,half,end,k:hanging(s,t,half,end,k,lower,fall,shade=4.2)
    short = lambda t,half,end,k:hanging(s,t,half,end,k,upper,fall,.62,.30,3,1,glint=7.2)
    lining(s,['patchouli_back'],1.2)
    for i in range(7):
        tris = long((i-3)*2.30,1.17,(.95,.55,1.15,.50,1.05,.60,.90)[i],i)
        tris += short((-6.95,-4.80,-2.75,-.70,1.45,3.60,5.65)[i],(.96,1.0,.84,.98,.92,1.0,.86)[i],(3.6,4.4,3.3,4.7,3.5,4.2,3.2)[i],i)
        s.put(['patchouli_back_lock_%d'%i,'patchouli_long_back_hem_%d'%i],tris)
    rig = s.rig('patchouli_bonnet_rim')
    ribbons = {'blue':('263f8c','3557b4','4a72d6','6f94ee'),'red':('8c1f2b','b32a35','d23c44','ec6a68')}
    silk = {'blue':('1f3374','2d489e','4164ca','5f86e6','8aacf4','b5ccfa'),'red':('6f1822','982330','c4303b','dc4d52','ee7a76','f7a9a0')}
    for sign,side in ((-1,'left'),(1,'right')):
        panels = []
        for k,t in enumerate((9.15,11.25,13.35,15.35)):
            panels += long(sign*t,1.10,(.95,.60,1.10,.80)[k],k)
        for k,t in enumerate((7.75,9.95,12.10,14.20)[sign<0:]):
            panels += short(sign*t,(.98,1.02,.94,1.0)[k],(4.2,3.4,4.6,3.7)[k],k)
        s.put(s.slots('patchouli_cheek_curtain_%s_'%side),panels)
        # The lock on the hand bones is her mark: as thick as in the approved model, wide at the hem and away from
        # the face, built of strands that stand round it in two layers.
        chain = s.chain('patchouli_cheek_lock_'+side,'patchouli_resting_tuft_'+side)
        width = lambda half:[(y,0,half*f) for y,f in ((.1,.97),(1.5,1.04),(3.0,1),(4.6,.90),(6.2,.76),(7.8,.62),(9.0,.50),(9.8,.42))]
        tris = []
        for k,(angle,half,end) in enumerate(((-62,.98,.62),(-24,1.12,.12),(22,1.16,.42),(62,1.10,.10),(102,1.06,.50),(146,1.10,.22),(198,1.20,.45),(250,1.10,.40))):
            knots = [(y,o,f/half) for y,o,f in width(half)]
            tris += s.block(stepped(end,0,half,lower[k%4],knots,.95),around(sign,angle),k,3,sign if angle<90 else -sign,shade=5.0,deep=False)
        for k,(angle,half,end) in enumerate(((-44,.70,3.0),(2,.92,2.2),(43,.80,3.3),(84,.94,2.5),(124,.84,3.2))):
            knots = [(y,o,f/half) for y,o,f in width(half)]
            tris += s.block(stepped(end,0,half,upper[k%3],knots,.6,.30),around(sign,angle),k+1,4,sign if angle<90 else -sign,glint=7.2)
        s.put(s.slots('patchouli_cheek_lock_%s_'%side,'patchouli_resting_tuft_%s_'%side),tris,lambda p:chain(p[1]))
        high,deep = ('red','blue') if sign>0 else ('blue','red')
        aim = (sign*.22,.10,-1)
        for y,name,slots in ((4.75,high,['patchouli_lock_sheen_%s_'%side]),(1.55,deep,['patchouli_terminal_%s_%s'%(n,side) for n in ('neck','tie','knot')])):
            at = around(sign,2)(0,y,.62 if y>4 else .40)
            small_bow(s,s.slots(*slots),at,aim,silk[name],chain(y),1.25)
    # The cap. Its crown keeps the height of the old one, the hem lies over the roots of the hair.
    pink = ('c7a1b8','dcbfd0','f1dbe6','faebf3')
    rows = [(9.95,6.3,5.0,0,1),(9.45,7.5,6.15,.16,1),(9.42,7.95,6.55,.20,1),(9.78,8.00,6.60,.20,1),(10.12,7.30,5.95,.10,.6),
            (10.42,7.02,5.62,.02,.35),(10.70,7.42,5.92,.10,.2),(11.20,7.72,6.14,.06,0),(12.00,7.62,6.06,0,0),
            (12.80,6.90,5.48,0,0),(13.46,5.45,4.32,0,0),(13.84,3.40,2.70,0,0),(13.95,1.20,.95,0,0)]
    bonnet = [n for n in s.slots('patchouli_bonnet_','patchouli_frill_') if n!=mount['part'] and 'corner' not in n]
    weaves = gathers(s,pink)
    mob_cap(s,bonnet,rows,.0,weaves,(pink[0],'f7e6ef','fff8fb'),rig)
    for sign,side in ((-1,'-1'),(1,'1')):
        puff = [(10.05,.62,1.0),(10.35,1.22,1.75),(10.95,1.62,2.30),(11.65,1.66,2.36),(12.30,1.30,1.90),(12.68,.66,1.0)]
        rings = s.rings([(y,sign*(7.95-.10*abs(y-11.3)),-.30,rx,rz) for y,rx,rz in puff],superellipse(16,.80))
        way = [(p[0]-puff[0][0])/(puff[-1][0]-puff[0][0]) for p in puff]
        s.put(s.slots('patchouli_bonnet_corner_rim'+side,'patchouli_bonnet_corner_body'+side,'patchouli_bonnet_corner_top'+side),
              s.loft(rings,lambda j,i:weaves(i,.3+.7*(1-way[j+1]),.3+.7*(1-way[j]))),rig)
        tails = []
        for run in ((sign,.02,-.10),(sign*.62,-.86,-.16)):
            place = frame((sign*8.55,10.30,-1.55),run,(0,0,-1))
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
