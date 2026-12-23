"""Shapes that follow the wiki pictures, one function per kind. Coordinates use the fitted rest pose."""
import json
import math
from pathlib import Path

from PIL import Image

from finish import stock
from mesh import Sculptor, even, octagon, shades, superellipse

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


BAND = (-104,-88,-76,-66,-57,-48,-14,0,14,28,40,48,57,66,76,88,104)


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


def frill(s, slots, path, edge, colours, weight, depth=.42, wave=.16, lift=.12, thick=.22):
    """A gathered strip along one edge of the band. Every second station is a valley."""
    shade,base,light = [s.cell(c) for c in colours]
    rings = []
    for k,(f,b,n) in enumerate(path):
        away = _unit([u-v for u,v in zip(f,b)] if edge==0 else [v-u for u,v in zip(f,b)])
        origin = f if edge==0 else b
        fold = k%2
        out = depth-(wave if fold else 0)
        def at(t,h):
            return tuple(o+a*t+w*h for o,a,w in zip(origin,away,n))
        rise = lift+(.10 if not fold else 0)
        rings.append([at(-.12,lift-.1),at(-.12,lift+thick),at(out,rise+thick*.8),at(out,rise-.02)])
    s.put(slots,s.loft(rings,lambda j,i:(base,light if j%2 else base,shade,shade)[i]),weight)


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


# ---- Myon -----------------------------------------------------------------
def myon(s, mount):
    """Straight-cut fringe with short slits, straight bob, one large bow at the end of the band
    (M03-011, EH25-006, EH33-004)."""
    dome(s,['alice_hair_cap_left','alice_hair_cap_right','alice_hair_crown'],3.6)
    # A darker sheet behind the panels turns their gaps into drawn slits.
    s.put('alice_bang_centre_point',s.lock([(7.12,0,-4.72,4.95,.30),(8.1,0,-4.70,5.0,.34),(9.0,0,-4.30,4.6,.34)],s.hair(0,.6,0)))
    edges = [-6.42,-4.72,-2.86,-.98,1.10,2.92,4.72,6.42]
    for i,(a,b) in enumerate(zip(edges,edges[1:])):
        outer = i in (0,6)
        x,w = (a+b)/2,(b-a)/2
        y = 5.62 if outer else 6.98+(.05 if i in (2,4) else 0)
        z = [-4.72,-5.02,-5.20,-5.27,-5.20,-5.02,-4.72][i]
        gap = .10 if not outer else .06
        rows = [(y,x,z,w-gap,.40),(y+.50,x,z-.02,w-gap*.8,.46),(y+1.15,x,z,w+.01,.50),
                (8.25,x*.995,z+.10,w+.03,.54),(8.95,x*.965,z+.42,w,.56),(9.55,x*.90,z+.98,w*.93,.52)]
        tris = s.lock(rows,s.hair(i,3.6 if i%2 else 3.3,.7),(.90,.72))
        s.put(['alice_bang_%d'%i,'alice_bang_tip_%d'%i,'alice_bang_point_%d'%i],tris)
    hang = [(0,.10,.94,.44),(.50,.02,.97,.50),(2.8,0,1.0,.56),(4.9,.16,1.0,.66),(5.9,.52,1.0,.78),(6.6,1.10,.98,.86),(7.15,1.85,.92,.84)]
    def cut(t,half,k):
        # Every second lock lies a little deeper, which gives the straight cut its relief.
        y,sink = (2.44,.07) if k%2 else (2.38,0)
        return bob_lock(s,t,half,[(y+h*(9.62-y)/7.15,inset+sink,*rest) for h,inset,*rest in hang],s.hair(k,3.2,.7))
    for sign,side in ((-1,'left'),(1,'right')):
        # The lock before the ear is cut level with the chin.
        rows = [(2.60,sign*6.62,-3.35,.58,.86),(3.10,sign*6.66,-3.35,.66,.92),(5.2,sign*6.68,-3.34,.72,.95),
                (7.3,sign*6.42,-3.30,.80,.92),(8.4,sign*5.85,-3.10,.80,.88),(9.2,sign*5.05,-2.85,.72,.80)]
        s.put(['alice_hair_front_'+side,'alice_hair_front_strand_'+side,*['alice_hair_front_tip%d_%s'%(k,side) for k in range(4)]],
              s.lock(rows,s.hair(5,3.3,.7),(.72,.80)),s.rig('alice_hair_front_'+side))
        panels = []
        for k,t in enumerate((8.75,10.72,12.69,14.66)):
            panels += cut(sign*t,1.07,k)
        s.put(['alice_hair_side_'+side,*['alice_hair_side_swell%d_%s'%(k,side) for k in range(3)],
               *['alice_hair_side_curl%d_%s'%(k,side) for k in range(3)]],panels)
    lining(s,['alice_hair_back_left','alice_hair_back_right'])
    for i in range(7):
        s.put(['alice_hair_back_lock_%d'%i,'alice_hair_back_hem_%d'%i,'alice_hair_back_tip_%d'%i],
              cut((i-3)*2.25,1.21,i))
    # Black band from temple to temple. alice_band_red_2 keeps the badge.
    rig = s.rig('alice_band_red_1')
    black = ('17161b','28262e','454350')
    path = band_path((1.08,.68),(.60,.45))
    band = s.slots('alice_band_red_','alice_band_side_','alice_band_white_','alice_lace_')
    ribbon_band(s,[n for n in band if n!=mount['part']],path,black,rig)
    plate(s,mount['part'],path,badge_point(s,mount),s.cell(black[1]))
    # The large bow stands at one end, so that the black shape alone tells her from Alice.
    cloth = (*black,'b9bfca')
    at = (4.75,10.15,-4.62)
    for sign,name,along,size in ((-1,'in',(-1,.56,.12),1.0),(1,'out',(1,-.36,.46),.94)):
        place = frame(at,along,(-.05 if sign<0 else .30,.30,-1))
        rows = [(.25,0,.55,.42,.15),(1.00,0,1.02,.52,.25),(2.10,.04,1.46,.50,.55),(2.70,.05,1.62,.42,.80),
                (2.98,.05,1.68,.40,.85),(3.42,.05,1.72,.30,1)]
        tris = outward(turned(wing(s,[(x*size,m,w*size,d,c) for x,m,w,d,c in rows],cloth,(3,)),place))
        s.put(['alice_band_myon_bow_loop_'+name,'alice_band_myon_bow_loop_%s_tip'%name],tris,rig)
        place = frame(at,(sign*.42+.18,-1,.02),(.1,.10,-1))
        rows = [(.2,0,.34,.16,1),(1.3,0,.50,.17,1),(2.35,0,.66,.15,1),(2.62,0,.70,.14,1),(2.95,0,.74,.12,1)]
        s.put('alice_band_myon_bow_tail_'+name,
              outward(turned(wing(s,[(x,m,w,d,c) for x,m,w,d,c in rows],cloth,(2,)),place)),rig)
    place = frame(at,(1,-.45,.12),(.1,.25,-1))
    s.put('alice_band_myon_bow_knot',outward(turned(knot(s,0,0,.08,.52,.66,.66,cloth),place)),rig)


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
                (8.3,x*.995,z+.08,w+.03,.56),(9.2,x*.97,z+.40,w,.56),(10.0,x*.92,z+.95,w*.95,.52)]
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
KINDS = {'myon':myon,'patchouli':patchouli}


def refine(study, model, fits, mount, form):
    family = form.split('_')[0]
    s = Sculptor(study,model,fits)
    if family not in KINDS or form.startswith('house_') or form.endswith('_bean'):
        return {}
    KINDS[family](s,MOUNTS['variants'][form] if form in MOUNTS['variants'] else None)
    s.compact()
    return s.finish
