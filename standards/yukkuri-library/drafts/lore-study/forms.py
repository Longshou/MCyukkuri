"""Headgear that follows the wiki pictures, one function per kind. The hair under it is the approved one, block for block.
Coordinates use the fitted rest pose."""
import json
import math
from pathlib import Path

from PIL import Image

from finish import stock
from mesh import Sculptor, even, octagon, paint, superellipse


# ---- shared ---------------------------------------------------------------
def _unit(v):
    n = math.sqrt(sum(x*x for x in v))
    return [x/n for x in v]


def _cross(a,b):
    return [a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]]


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


def stack(s, rows, place, colours):
    """A few plain blocks in a row. rows: (way, half width, half depth); two rows on one way make a step.

    place maps (way, across, outward) to the model."""
    deep,base,light = [s.cell(c) for c in colours]
    section = octagon(.88,.70)
    rings = [[place(t,w*a,-d*b) for a,b in section] for t,w,d in rows]
    # The step towards the wide end shows the shaded side of the next block.
    return outward(s.loft(rings,lambda j,i:deep if i in (3,4,5) or rows[j+1][0]-rows[j][0]<.02 else
                          light if i in (1,7) else base))


def bow(s, at, face, loops, colours, knob, reach, tall, thick=.42, tails=()):
    """Two loops of two blocks each that widen outwards, one fold on every loop, a knot in front of them.

    loops: direction of each loop; reach, tall: length and half height of a loop; tails: (direction, length, half width).
    Returns loops, knot and tails for their slots."""
    deep,base,light = colours
    wings = []
    for away in loops:
        place = frame(at,away,face)
        wings.append(stack(s,[(.1,tall*.5,thick*.8),(reach*.38,tall*.6,thick*.8),(reach*.38,tall*.8,thick),(reach,tall,thick)],place,(deep,base,base))
                     +stack(s,[(.1,tall*.16,.05),(reach*.72,tall*.16,.05)],lambda t,a,o:place(t,a,o+thick),(deep,light,light)))
    place = frame(at,(1,0,0),face)
    w,h,d = knob
    middle = stack(s,[(-h,w,d),(h,w,d)],lambda t,a,o:place(a,t,o+thick*.6),(base,light,light))
    ends = []
    for away,length,w in tails:
        place = frame(at,away,face)
        ends.append(stack(s,[(.2,w*.75,.18),(length,w,.18)],place,(deep,base,base)))
    return wings,middle,ends


def headband(s, slots, section, weight, foot=9.42, top=10.88, reach=(4.6,6.0)):
    """One straight strip across the front of the approved crown. It keeps its lower edge level and falls to the hair at
    both ends in one slant, from the first to the second reach.

    section: (height, z, colour of the face that follows), a closed loop with the lower front edge first; a height is
    counted down from the top or, as (height,), stands fixed."""
    near,far = reach
    rings = []
    for x,y in ((-far,foot-.35),(-near,top),(near,top),(far,foot-.35)):
        rings.append([(x,min(y,h[0]) if isinstance(h,tuple) else y-h,z) for h,z,_ in section])
    s.put(slots,outward(s.loft(rings,lambda j,i:s.cell(section[i][2]))),weight)


# ---- Myon -----------------------------------------------------------------
def myon(s, mount):
    """One black band and one large bow that stands at its end (M03-011, EH25-006, EH33-004)."""
    rig = s.rig('alice_band_red_1')
    deep,base,light,fold = '121116','1f1d24','2e2c36','4a4854'
    band = [n for n in s.slots('alice_band_red_','alice_band_side_','alice_band_white_','alice_lace_') if n!=mount['part']]
    headband(s,band,(((9.42,),-4.92,base),(.28,-4.80,light),(0,-4.45,base),(0,-3.40,deep),(.14,-3.25,deep),(.75,-3.25,deep),((9.42,),-4.30,deep)),rig)
    seat(s,mount,(-2.4,10.16,-4.90),(0,.11,-1),(.5,.5),s.cell(base))
    wings,middle,ends = bow(s,(4.45,10.75,-5.05),(.10,.16,-1),((-1,.72,0),(1,.42,0)),(deep,base,fold),(.44,.56,.42),2.75,1.14,.42,
                            (((-.45,-1,-.07),1.75,.46),((.45,-1,-.07),1.75,.46)))
    for name,tris,tail in zip(('in','out'),wings,ends):
        s.put(['alice_band_myon_bow_loop_'+name,'alice_band_myon_bow_loop_%s_tip'%name],tris,rig)
        s.put('alice_band_myon_bow_tail_'+name,tail,rig)
    s.put('alice_band_myon_bow_knot',middle,rig)


# ---- Alice ----------------------------------------------------------------
def alice(s, mount):
    """The red band with a white edge on both sides (hakkei 7607, 7038; EH33-004)."""
    rig = s.rig('alice_band_red_1')
    deep,base,light = '9a1f28','d02a35','e44a4e'
    shade,white = 'd3d6df','fbfbfd'
    headband(s,[n for n in s.slots('alice_band_red_','alice_band_side_') if n!=mount['part'] and 'lace' not in n],
             (((9.55,),-4.86,base),(.26,-4.76,light),(0,-4.42,base),(0,-3.52,deep),(.14,-3.42,deep),(.70,-3.42,deep),((9.55,),-4.30,deep)),rig)
    # Lower edge in front of the fringe, upper edge standing behind the band.
    headband(s,s.slots('alice_lace_'),(((9.34,),-4.98,white),((9.76,),-4.96,white),((9.76,),-4.50,shade),((9.34,),-4.60,shade)),rig,reach=(4.7,6.1))
    headband(s,s.slots('alice_band_white_','alice_band_side_lace_'),((.40,-3.62,white),(-.18,-3.62,white),(-.18,-3.26,white),(.40,-3.26,white)),rig)
    seat(s,mount,(-2.4,10.16,-4.90),(0,.11,-1),(.5,.5),s.cell(base))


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
    """One lobe of a gathered cap, sixteen pixels wide in two sheets: plain cloth with creases of their own length
    that die away above the seam."""
    ramp = colours
    crease = (11,2,0,4,0,0,7,1,0,3,0,0,6,0,2,5)
    deep = (6,0,0,1,0,0,2,0,0,0,0,0,2,0,0,2)
    out = []
    for half in (0,8):
        level = []
        for y in range(rows):
            up = rows-1-y
            level.append([])
            for x in range(half,half+8):
                v = -2 if up<deep[x] else -1 if up<crease[x] else 0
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


def patchouli(s, mount):
    """Soft mob cap with puffs at the sides and one bow on each side lock (hakkei 8508, 5358; EH14-002, M07-001)."""
    rig = s.rig('patchouli_bonnet_rim')
    ribbons = {'blue':('263f8c','3557b4','4a72d6','6f94ee'),'red':('8c1f2b','b32a35','d23c44','ec6a68')}
    for sign,side,name in ((-1,'left','blue'),(1,'right','red')):
        # The bow lies on the front of the lock and rides on it as one piece.
        chain = s.chain('patchouli_cheek_lock_'+side)
        wings,middle,_ = bow(s,(sign*8.55,2.1,-6.95),(sign*.12,.06,-1),((-1,.10,0),(1,.10,0)),ribbons[name][:3],(.36,.42,.34),1.62,.80,.34)
        s.put(s.slots(*('patchouli_terminal_%s_%s'%(n,side) for n in ('neck','tie','knot'))),wings[0]+wings[1]+middle,chain(2.1))
    # The cap. Its crown keeps the height of the old one, the hem lies over the roots of the hair.
    pink = ('c7a1b8','dcbfd0','f1dbe6','faebf3')
    rows = [(10.20,6.4,5.0,0,1),(9.76,7.9,6.00,.14,1),(9.73,8.25,6.30,.18,1),(10.08,8.28,6.34,.18,1),(10.50,8.05,6.30,.10,.6),
            (10.78,7.25,5.76,.02,.35),(11.00,7.52,5.96,.10,.2),(11.48,7.78,6.16,.06,0),(12.20,7.66,6.06,0,0),
            (12.95,6.94,5.48,0,0),(13.55,5.45,4.32,0,0),(13.88,3.40,2.70,0,0),(13.98,1.20,.95,0,0)]
    bonnet = [n for n in s.slots('patchouli_bonnet_','patchouli_frill_') if n!=mount['part'] and 'corner' not in n]
    weaves = gathers(s,pink)
    mob_cap(s,bonnet,rows,.0,weaves,(pink[0],'f7e6ef','fff8fb'),rig,lift=.28,drop=.30,power=.50)
    for sign,side in ((-1,'-1'),(1,'1')):
        puff = [(10.35,.62,1.0),(10.65,1.22,1.75),(11.20,1.60,2.30),(11.85,1.62,2.36),(12.45,1.28,1.90),(12.80,.66,1.0)]
        rings = s.rings([(y,sign*(8.05-.10*abs(y-11.5)),-.30,rx,rz) for y,rx,rz in puff],superellipse(16,.80))
        way = [(p[0]-puff[0][0])/(puff[-1][0]-puff[0][0]) for p in puff]
        s.put(s.slots('patchouli_bonnet_corner_rim'+side,'patchouli_bonnet_corner_body'+side,'patchouli_bonnet_corner_top'+side),
              s.loft(rings,lambda j,i:weaves(i,.3+.7*(1-way[j+1]),.3+.7*(1-way[j]))),rig)
        tails = []
        for run in ((sign,.02,-.10),(sign*.62,-.86,-.16)):
            place = frame((sign*8.65,10.60,-1.55),run,(0,0,-1))
            tails += outward(turned(wing(s,[(-.2,0,.34,.17,.8),(.9,0,.42,.17,.8),(1.75,0,.52,.14,.8)],ribbons['blue' if sign>0 else 'red']),place))
        s.put(s.slots('patchouli_side_frill_%s_'%side,'patchouli_hat_ribbon_'+side),tails,rig)
    # A flat seat on the front of the crown, and the moon on the other side of it.
    seat(s,mount,(-3.2,11.60,-6.10),(-.10,.06,-1),(.5,.5),s.cell(pink[2]))
    moon(s,s.slots('patchouli_crescent_'),(3.05,11.95,-6.14),(.08,.26,-1),rig)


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
    """Bow for every form; the hair is the approved one."""
    ribbon_bow(s,mount)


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
    (hakkei 7487, 8369; EH01-007). Draft: the cap was cut for a rounder crown and still has to be fitted to the
    approved one, whose corners look out of it."""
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
