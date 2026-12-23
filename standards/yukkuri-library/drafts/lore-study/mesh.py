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


PX = .25          # one pixel on a lock, the size of a pixel of the face
LEDGE = .03       # height of the nearly flat face between two steps
CUT = .11         # bevel on every upright edge
FRONT = 8         # pixels across the outer face; the narrow faces have their own columns behind it


# Even steps from the gap between two locks (0) to the glint (6).
SURFACE = {
    'myon': ('8e9aac','a9b5c6','bfc9d6','d6dee7','e6edf4','f3f9fd','ffffff'),
}


def tones(species, cloth=None):
    return cloth or SURFACE.get(species,PALETTE[species])


def strands(seed, rows, glint=None, shadow=0, lip=1, deep=True):
    """The common hair surface: whole pixels in whole ramp steps, no gradients.

    A lit edge, one dark and one light strand, one stepped glint in row glint, a dark cut end. shadow: rows at the
    root that lie under the layer above, deep: the upper ones darker still."""
    dark,light = ((2,5),(5,3),(3,6),(5,2),(4,1))[seed%5]
    stairs = [(0,1,1,2,2,1,0,0),(2,2,1,1,0,0,1,1),(0,0,1,1,2,3,3,2),(1,2,2,1,1,0,0,1),(1,0,0,1,1,2,2,1)][seed%5]
    gap = (6,3,4,1,5)[seed%5]
    at = max(shadow,2) if glint is None else glint
    level = [[0]*FRONT for _ in range(rows)]
    for y in range(rows):
        # Strands are strokes of their own length, broken at most once.
        if at+3<=y and (y-at)%11!=9 or 4+seed%3<=y<at-4:
            level[y][dark] = -1
        if at+5<=y<at+5+max(3,rows//4):
            level[y][light] = 1
        if y<rows*.7:
            level[y][0] = 1
        level[y][FRONT-1] = -1
    # The glint is a ring of short dashes round the whole head, broken once on every lock.
    for x in range(1,FRONT-1) if glint is not None else ():
        for k in range((2,3,4,3,2,3)[(x+seed)%6]):
            y = at-stairs[x]+k
            if 0<=y<rows and x!=gap:
                level[y][x] = 2 if x==(3,5,2,4,2)[seed%5] else 1
    for y in range(shadow):
        for x in range(FRONT):
            edge = shadow-stairs[(x+3)%FRONT]
            if y<edge:
                level[y][x] = -2 if deep and y<edge-3 else -1
    if lip:
        level[rows-1] = [-1]*FRONT
    return level


def weave(seed, rows, folds=0, stripe=()):
    """The same pixels for cloth. folds: creases that run out of the knot; stripe: rows of the hem (fourth step up)."""
    level = [[0]*FRONT for _ in range(rows)]
    for y in range(rows):
        for x in range(FRONT):
            v = 1 if x==0 or x==1 and (y+seed)%5<2 else -1 if x==FRONT-1 else 0
            if folds and y>=rows-folds and x in (2,5) and (y+x)%folds:
                v = -2
            if (x,y) in ((3,2),(4,2),(3,3),(2,rows//2+1),(5,rows//2)):
                v = 1 if (x,y)!=(3,2) else 2
            level[y][x] = 3 if y in stripe else v
    return level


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
        self.study, self.species = study, study.species
        self.raw = {p['name']:p for p in model['parts']}
        self.names = [p['name'] for p in model['parts']]
        self.model, self.fits = model, fits
        self.cells, self.finish, self.tiles, self.sheets = {}, {}, {}, {}
        self.free = (32,0,0)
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

    def block(self, rows, place, seed, base=3, lit=-1, wide=False, glint=None, shade=None, cloth=None, **look):
        """One stepped lock, cut like a stack of blocks.

        rows, tip first: (y, x, outer face, half width, depth). Two rows LEDGE apart make a step.
        place maps (x, y, outward) to the model; lit is the side of the lock that faces the light.
        wide: the lit side is as broad as the front and carries the same strands.
        glint, shade: heights of the glint and of the edge of the layer above, so that all locks share one light.
        cloth: colours of a fabric instead of hair.
        The pixels keep their size over the steps instead of being squeezed into the tip."""
        low,high = rows[0][0],rows[-1][0]
        # A few heights only, so that locks can share a picture.
        tall = min((8,12,16,24,28,40,56),key=lambda n:abs(n-(high-low)/PX))
        row = lambda y:None if y is None else max(0,min(tall-1,round((high-y)/(high-low)*tall)))
        ramp = tones(self.species,cloth)
        base = 2 if cloth else base
        flat = lambda v:tuple(c/256+(.75 if k else 0) for k,c in enumerate(self.cell(ramp[max(0,base+v)])))
        at = self.sheet(paint(ramp,weave(seed%3,tall,**look) if cloth else
                        strands(seed%5,tall,row(glint),row(shade) or 0,**look),base))
        x0,x1 = min(x-w for _,x,_,w,_ in rows),max(x+w for _,x,_,w,_ in rows)
        rings,cols = [],[]
        for y,x,o,w,d in rows:
            c,e = min(CUT,w*.35),min(CUT,d*.3)
            ring = [(-w+c,0),(w-c,0),(w,-e),(w,e-d),(w-c,-d),(c-w,-d),(-w,e-d),(-w,-e)]
            rings.append([place(x+a,y,o+b) for a,b in ring])
            cols.append([(x+a-x0)/(x1-x0) for a,b in ring])
        def uv(s,y):
            return (at[0]+.5+s)/256,(192+at[1]+.5+(high-y)/(high-low)*(tall-1))/256
        out = []
        for j,(a,b) in enumerate(zip(rings,rings[1:])):
            y0,y1 = rows[j][0],rows[j+1][0]
            step = y1-y0<LEDGE*1.5
            under = rows[j+1][3]+rows[j+1][4]>rows[j][3]+rows[j][4]
            for i in range(8):
                k = (i+1)%8
                right = i in (1,2,3)
                bright = right==(lit>0)
                if step or i in (3,5) or i in (2,6) and not (wide and bright):
                    q = [flat((-2 if under else 1) if step else 0 if bright else -1)]*4
                else:
                    s = ([1-c if lit>0 else c for c in (cols[j][i],cols[j][k],cols[j+1][k],cols[j+1][i])] if i in (0,4) else
                         [0,1,1,0] if i in (2,6) else [0 if bright else 1]*4)
                    q = [uv(c*(FRONT-1),y) for c,y in zip(s,(y0,y0,y1,y1))]
                p = [(*c,*t) for c,t in zip((a[i],a[k],b[k],b[i]),q)]
                out += [(p[0],p[3],p[2]),(p[0],p[2],p[1])]
        for ring,q in ((rings[0],flat(-2)),(rings[-1][::-1],flat(-1))):
            centre = tuple(sum(c)/8 for c in zip(*ring))
            out += [((*centre,*q),(*ring[i],*q),(*ring[(i+1)%8],*q)) for i in range(8)]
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
