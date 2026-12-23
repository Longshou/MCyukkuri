"""Lofted hair and cloth that go into the part slots of an approved study model."""
import math
from collections import Counter

from PIL import Image

from finish import stock
from hair import PALETTE, split_panels


def shades(species):
    ramp = [tuple(bytes.fromhex(c)) for c in PALETTE[species]]
    def mix(level):
        level = max(0,min(6,level))
        lo = min(5,int(level))
        return tuple(round(a+(b-a)*(level-lo)) for a,b in zip(ramp[lo],ramp[lo+1]))+(255,)
    return mix


def grain(species, i, base=3, gloss=1):
    """A lock in four quiet strokes: one shaded edge, a stepped glint and a darker cut."""
    mix = shades(species)
    tone = [(-.7,0,.35,.35,0,0,.35,-.2),(-.2,.35,.35,0,0,-.45,.2,.2),(-.5,.2,0,.35,.35,.35,0,-.3)][i%3]
    rise = [(0,1,1,0,-1,0,1,0),(1,1,0,0,1,0,0,-1),(0,0,1,1,0,-1,0,0)][i%3]
    tile = Image.new('RGBA',(16,16))
    for x in range(8):
        for y in range(8):
            level = base+tone[x]
            if y==3-rise[x] and 0<x<7:
                level += gloss
            elif y==4-rise[x] and 1<x<6:
                level += gloss*.45
            if y>=6:
                level -= .35*(y-5)
            tile.paste(mix(level),(2*x,2*y,2*x+2,2*y+2))
    return tile


def octagon(l=.80, h=.66):
    """Bevelled box section, front edge first, running towards +X."""
    return ((-l,-1),(l,-1),(1,-h),(1,h),(l,1),(-l,1),(-1,h),(-1,-h))


def superellipse(n=16, power=.62):
    out = []
    for i in range(n):
        a = math.tau*(i-.5)/n
        s,c = math.sin(a),math.cos(a)
        out.append((math.copysign(abs(s)**power,s),-math.copysign(abs(c)**power,c)))
    return tuple(out)


def even(n=48, power=.66):
    """The same plan with points at equal distances, for cloth that is gathered all round."""
    fine = superellipse(n*24,power)
    way = [0]
    for a,b in zip(fine,fine[1:]+fine[:1]):
        way.append(way[-1]+math.dist(a,b))
    start = way[12]
    out,k = [],0
    for i in range(n):
        target = start+way[-1]*(i-.5)/n
        j = min(range(len(fine)),key=lambda k:abs((way[k]-target+way[-1]/2)%way[-1]-way[-1]/2))
        out.append(fine[j])
    return tuple(out)


class Sculptor:
    def __init__(self, study, model, fits):
        self.study, self.species = study, study.species
        self.raw = {p['name']:p for p in model['parts']}
        self.names = [p['name'] for p in model['parts']]
        self.model, self.fits = model, fits
        self.cells, self.finish, self.tiles = {}, {}, {}
        self.bones = [b['name'] for b in model['bones']]

    # ---- texture ------------------------------------------------------
    def place(self, image):
        i = self.study.tiles
        # Room for new tiles next to the ones they replace. compact() drops the unused.
        if i>=self.study.strip.width*self.study.strip.height//256:
            strip = Image.new('RGBA',(256,self.study.strip.height+64))
            strip.paste(self.study.strip,(0,0))
            self.study.strip = strip
        self.study.tiles += 1
        at = (i%16*16,i//16*16)
        self.study.strip.paste(image,at)
        return at

    def tile(self, image):
        key = image.tobytes()
        if key not in self.tiles:
            self.tiles[key] = self.place(image)
        return self.tiles[key]

    def cell(self, rgb):
        """UV of a flat 4 px patch. Sixteen colours share one tile."""
        rgb = tuple(rgb) if not isinstance(rgb,str) else tuple(bytes.fromhex(rgb))
        if rgb not in self.cells:
            k = len(self.cells)
            if k%16==0:
                self.origin = self.place(Image.new('RGBA',(16,16),(*rgb,255)))
            u,v = self.origin[0]+k%4*4,self.origin[1]+k//4%4*4
            self.study.strip.paste((*rgb,255),(u,v,u+4,v+4))
            self.cells[rgb] = (u+2,v+2)
        return self.cells[rgb]

    def ramp(self, i):
        return PALETTE[self.species][i]

    def hair(self, i, base=3, gloss=2):
        return self.tile(grain(self.species,i,base,gloss))

    # ---- geometry -----------------------------------------------------
    @staticmethod
    def uv(at, s, t):
        return (at[0]+.5+15*s)/256,(192+at[1]+.5+15*t)/256

    def loft(self, rings, paint, warp=None, caps=(True,True)):
        """Closed rings from low to high. paint(j,i) gives a flat cell or (tile,s0,s1,t0,t1)."""
        n = len(rings[0])
        if warp:
            rings = [[warp(*p) for p in r] for r in rings]
        out = []
        def uvs(j,i):
            p = paint(j,i) if callable(paint) else paint
            if len(p)==2:
                c = (p[0]/256,(192+p[1])/256)
                return c,c,c,c
            at,s0,s1,t0,t1 = p
            return self.uv(at,s0,t1),self.uv(at,s1,t1),self.uv(at,s1,t0),self.uv(at,s0,t0)
        for j,(a,b) in enumerate(zip(rings,rings[1:])):
            for i in range(n):
                k = (i+1)%n
                q = uvs(j,i)
                out.append(((*a[i],*q[0]),(*b[i],*q[3]),(*b[k],*q[2])))
                out.append(((*a[i],*q[0]),(*b[k],*q[2]),(*a[k],*q[1])))
        for on,ring,j in ((caps[0],rings[0],0),(caps[1],rings[-1][::-1],len(rings)-2)):
            if not on:
                continue
            centre = tuple(sum(c)/n for c in zip(*ring))
            for i in range(n):
                q = uvs(j,i if j==0 else n-1-i)
                q = q[0] if ring is rings[0] else q[3]
                out.append(((*centre,*q),(*ring[i],*q),(*ring[(i+1)%n],*q)))
        out = [t for t in out if len({tuple(round(c,6) for c in v[:3]) for v in t})==3]
        volume = 0
        for a,b,c in out:
            volume += (a[0]*(b[1]*c[2]-b[2]*c[1])+a[1]*(b[2]*c[0]-b[0]*c[2])+a[2]*(b[0]*c[1]-b[1]*c[0]))
        return out if volume>0 else [(a,c,b) for a,b,c in out]

    def lock(self, rows, tile=None, corner=(.80,.66), yaw=0, warp=None, span=1):
        """One hair lock: rows of (y,x,z,half width,half depth), low to high.

        The four broad faces show the whole grain, the bevels only its edge."""
        at = self.hair(len(self.tiles)) if tile is None else tile
        section = octagon(*corner)
        c,s = math.cos(math.radians(yaw)),math.sin(math.radians(yaw))
        low,high = rows[0][0],rows[-1][0]
        rings = [[(x+w*a*c+d*b*s,y,z-w*a*s+d*b*c) for a,b in section] for y,x,z,w,d in rows]
        def paint(j,i):
            t0,t1 = [(high-rows[k][0])/(high-low) for k in (j+1,j)]
            left,right = (0,span) if i%2==0 else (.02,.14)
            return at,left,right,t0,t1
        return self.loft(rings,paint,warp)

    def rings(self, rows, section):
        """Rows of (y,x,z,rx,rz) on a unit section."""
        return [[(x+rx*a,y,z+rz*b) for a,b in section] for y,x,z,rx,rz in rows]

    # ---- slots --------------------------------------------------------
    def slots(self, *prefixes):
        return [n for n in self.names if n.startswith(prefixes)]

    def rig(self, name):
        weights = {tuple(r[5:]) for r in stock(self.raw[name],self.fits.get(name),self.model)}
        assert len(weights)==1,(name,len(weights))
        return weights.pop()

    def box(self, *prefixes):
        rows = [r for n in self.slots(*prefixes) for r in stock(self.raw[n],self.fits.get(n),self.model)]
        return [(min(a),max(a)) for a in list(zip(*rows))[:3]]

    def chain(self, *prefixes):
        """Skinning of an old flexible lock as a function of height."""
        table = {}
        for n in self.slots(*prefixes):
            for r in stock(self.raw[n],self.fits.get(n),self.model):
                table.setdefault(round(r[1],3),tuple(r[5:]))
        heights = sorted(table)
        def at(y):
            i = min(range(len(heights)),key=lambda k:abs(heights[k]-y))
            return table[heights[i]]
        return at

    def put(self, slots, tris, weight=None):
        """Fill old part slots. weight: None for the soft head, one rig, or a function of (x,y,z)."""
        slots = [slots] if isinstance(slots,str) else list(slots)
        if weight is not None:
            fn = weight if callable(weight) else lambda p:weight
            tris = [tuple((*v,*fn(v)) for v in t) for t in tris]
        self.check(tris,slots[0])
        self.study.parts['panel'] = [list(t) for t in tris]
        split_panels(self.study,'panel',slots)
        for n in slots:
            self.finish[n] = 'mesh'

    @staticmethod
    def check(tris, name):
        """Every shell must be closed and consistently wound."""
        edges = Counter()
        for tri in tris:
            a,b,c = [tuple(round(v,6) for v in p[:3]) for p in tri]
            edges.update(((a,b),(b,c),(c,a)))
        loose = [e for e in edges if edges[e[::-1]]!=edges[e]]
        assert not loose,(name,len(loose),loose[:3])

    def compact(self):
        """Drop every tile that the new parts made unused."""
        study = self.study
        def key(v):
            return int(v[3]*256//16),int((v[4]*256-192)//16)
        used = sorted({key(v) for faces in study.parts.values() for t in faces for v in t},key=lambda k:(k[1],k[0]))
        assert len(used)<=64,len(used)
        strip = Image.new('RGBA',(256,64))
        move = {}
        for i,(a,b) in enumerate(used):
            strip.paste(study.strip.crop((a*16,b*16,a*16+16,b*16+16)),(i%16*16,i//16*16))
            move[a,b] = ((i%16-a)*16/256,(i//16-b)*16/256)
        for faces in study.parts.values():
            for t in faces:
                for i,v in enumerate(t):
                    du,dv = move[key(v)]
                    t[i] = (*v[:3],v[3]+du,v[4]+dv,*v[5:])
        study.strip,study.tiles = strip,len(used)
