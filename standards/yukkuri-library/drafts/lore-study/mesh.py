"""Lofted cloth that goes into the part slots of an approved study model."""
import math
from collections import Counter

from PIL import Image

FRONT = 8         # pixels across a sheet


def stock(raw, fit, model):
    """Vertex rows (x, y, z, u, v, bone a, bone b, blend) of a part as the coarse fit leaves it."""
    if fit:
        v, w = fit['vertices'], fit['weights']
        return [(*v[5*i:5*i+5], *w[3*i:3*i+3]) for i in fit['indices']]
    return [(*model['vertices'][8*i:8*i+5], *model['weights'][i]) for i in range(raw['start'], raw['start']+raw['count'])]


def paint(ramp, level, base):
    ramp = [tuple(bytes.fromhex(c))+(255,) for c in ramp]
    tile = Image.new('RGBA',(FRONT,-(-len(level)//16)*16))
    for y in range(tile.height):
        for x,v in enumerate(level[min(y,len(level)-1)]):
            tile.putpixel((x,y),ramp[max(0,min(len(ramp)-1,base+v))])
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
        self.study = study
        self.raw = {p['name']:p for p in model['parts']}
        self.names = [p['name'] for p in model['parts']]
        self.model, self.fits = model, fits
        self.cells, self.finish, self.tiles, self.sheets = {}, {}, {}, {}
        self.free = (32,0,0)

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

    def sheet(self, image):
        """A picture 8 px wide and a multiple of 16 px high. compact() moves it as one piece."""
        key = image.size,image.tobytes()
        if key not in self.tiles:
            n = image.height//16
            if self.free[0]>=32 or self.free[2]<n:
                # Sheets hang side by side over rows of their own on the scratch strip.
                top = -(-self.study.tiles//16)
                self.free = (0,top,n)
                self.study.tiles = (top+n)*16
                if self.study.strip.height<(top+n)*16:
                    strip = Image.new('RGBA',(256,(top+n)*16+64))
                    strip.paste(self.study.strip,(0,0))
                    self.study.strip = strip
            x,y,room = self.free
            self.free = (x+1,y,room)
            self.study.strip.paste(image,(8*x,16*y))
            for k in range(n):
                self.sheets[x,y+k] = (x,y,1,n)
            self.tiles[key] = (8*x,16*y)
        return self.tiles[key]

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

    # ---- geometry -----------------------------------------------------
    @staticmethod
    def uv(at, s, t):
        return (at[0]+.5+15*s)/256,(192+at[1]+.5+15*t)/256

    def loft(self, rings, paint):
        """Closed rings from low to high. paint(j,i) gives a flat cell or (tile,s0,s1,t0,t1)."""
        n = len(rings[0])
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
        for ring,j in ((rings[0],0),(rings[-1][::-1],len(rings)-2)):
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
        # A plain shape has fewer faces than the old one had parts. The rest of the parts stay empty.
        used = slots[:len(tris)]
        for j, slot in enumerate(used):
            self.study.parts[slot] = [list(t) for t in tris[j*len(tris)//len(used):(j+1)*len(tris)//len(used)]]
        self.study.parts.update({n:[] for n in slots[len(tris):]})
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
        """Drop every tile that the new parts made unused and pack the rest into the free quarter of the atlas."""
        study = self.study
        def key(v):
            x,y = int(v[3]*256//8),int((v[4]*256-192)//16)
            return self.sheets.get((x,y),(x//2*2,y,2,1))
        used = sorted({key(v) for faces in study.parts.values() for t in faces for v in t},key=lambda k:(-k[3],-k[2],k[1],k[0]))
        size = sum(w*n for _,_,w,n in used)
        assert size<=128,(size,used)
        self.used = size
        strip = Image.new('RGBA',(256,64))
        taken,move = set(),{}
        for a,b,w,n in used:
            x,y = next((x,y) for y in range(0,5-n) for x in range(0,33-w,w)
                       if all((x+i,y+k) not in taken for i in range(w) for k in range(n)))
            taken |= {(x+i,y+k) for i in range(w) for k in range(n)}
            strip.paste(study.strip.crop((a*8,b*16,(a+w)*8,(b+n)*16)),(x*8,y*16))
            move[a,b,w,n] = ((x-a)*8/256,(y-b)*16/256)
        for faces in study.parts.values():
            for t in faces:
                for i,v in enumerate(t):
                    du,dv = move[key(v)]
                    t[i] = (*v[:3],v[3]+du,v[4]+dv,*v[5:])
        study.strip,study.tiles = strip,size
