"""Draft accessories in the fitted coordinate frame. One shared material strip."""
from collections import defaultdict, Counter
from math import cos, sin, pi, radians, copysign

from PIL import Image

# Texture steps run from deep crease through reflected light.
COLORS = {
    'red': ('83122d', 'ab162f', 'ce2334', 'e63340', 'f4484a', 'ff7162'),
    'ivory': ('a37762', 'c8a385', 'e4c8a3', 'f4debc', 'fff1d6', 'ffffed'),
    'felt': ('1c1a29', '272434', '333042', '403b51', '514b64', '69617b'),
}


class Study:
    def __init__(self):
        self.parts = defaultdict(list)
        self.strip = Image.new('RGBA', (256,64))
        for i, shades in enumerate(COLORS.values()):
            for j, tone in enumerate(shades):
                self.strip.paste(tuple(bytes.fromhex(tone)) + (255,), (16*j,16*i,16*j+16,16*i+16))

    def span(self, part, a, b, material, shades, *, start=False, stop=False, reverse=False):
        """Join two oriented rings, cap only the ends of a continuous fabric shell."""
        assert len(a) == len(b)

        def tri(p, q, r, tone):
            uv = ((16*tone+8.5)/256, (192+16*list(COLORS).index(material)+8.5)/256)
            points = (p,r,q) if reverse else (p,q,r)
            self.parts[part].append([(*v,*uv) for v in points])

        def center(points):
            return tuple(sum(values)/len(values) for values in zip(*points))

        for j in range(len(a)):
            k = (j+1) % len(a)
            shade = shades[j] if isinstance(shades, (list, tuple)) else shades
            tri(a[j], a[k], b[k], shade)
            tri(a[j], b[k], b[j], shade)
            if start:
                tri(center(a),a[k],a[j],shade)
            if stop:
                tri(center(b),b[j],b[k],shade)

    def knot(self, name, pos, scale, material):
        x,y,z = pos
        rx,ry,rz = scale
        rings = [[(x+rx*r*cos(t),y+ry*h,z-rz*r*sin(t)) for t in angles(10)]
                 for h,r in [(-1,.66),(-.74,.92),(-.16,1),(.7,.95),(1,.72)]]
        for i, tone in enumerate((1,3,4,5)):
            self.span(name,rings[i],rings[i+1],material,tone,start=i==0,stop=i==3)


def angles(n):
    return [i*2*pi/n for i in range(n)]


# Slightly concave front and back with two raised ridges on each side.
FOLD = [(-.92,-.40),(-.72,-.91),(-.31,-1),(.01,-.68),(.23,-.88),(.68,-1),
        (.93,-.73),(1,-.10),(.89,.66),(.51,.97),(.12,.68),(-.43,.98),(-.84,.67),(-1,.08)]
RIBBON = [2,3,2,1,3,4,5,4,3,2,1,3,2,1]


def bow_ring(x,y,z,h,depth,lean):
    return [(x+lean*v,y+h*v,z+depth*w) for v,w in FOLD]


def streamer(x,y,z,w,d,notch=0):
    # V cut at the loose end. The stiff rolled edges follow the same line.
    return [(x+w*u,y+notch*(1-abs(u)),z+d*v) for u,v in [
        (-1,-.42),(-.82,-1),(0,-.74),(.82,-1),(1,-.42),
        (1,.52),(.82,1),(0,.74),(-.82,1),(-1,.52)]]


def reimu(out):
    out.knot('bow_knot',(0,9.99,5.58),(1.34,1.74,1.26),'red')
    # Narrow highlighted ridge on the rear of the cinch.
    out.knot('bow_knot_fold',(.49,10.10,6.66),(.19,1.19,.18),'red')
    for side in (-1,1):
        def part(name):
            return 'bow_'+name+'_'+str(side)

        sections = [( .58,9.92,5.64,1.12,.64,0),
                    (2.45,10.72,5.84,1.70,1.10,.25),
                    (4.95,11.40,5.83,2.67,1.33,.53),
                    (6.72,11.92,5.52,3.08,1.43,.63),
                    (8.04,12.00,5.07,3.31,1.23,.75),
                    (8.55,12.05,4.90,3.34,1.14,.77),
                    (8.93,12.07,4.79,3.30,.91,.79)]
        rings = [bow_ring(side*x,y,z,h,d,side*lean) for x,y,z,h,d,lean in sections]
        for i,label in enumerate(['inner','middle','outer','outer','hem','edge']):
            ivory = label == 'hem'
            out.span(part(label),rings[i],rings[i+1],'ivory' if ivory else 'red',
                     [min(t+1,5) for t in RIBBON] if ivory else RIBBON,
                     start=i==0,stop=i==5,reverse=side<0)

        # Rolled scallops taper away from the two outer corners.
        for j, label in enumerate(['bottom','0','1','2','3','top']):
            v = (j-2.5)/3
            def lace(u,h,d):
                return bow_ring(side*(8.77+.79*v+u),12.07+v*3.28,4.79-.25*u,h,d,side*.13)
            a,b,c = lace(0,.56,.57),lace(.48,.61,.62),lace(.84,.40,.39)
            out.span(part('frill_'+label),a,b,'ivory',4,start=True,reverse=side<0)
            out.span(part('frill_'+label),b,c,'ivory',[3,4,3,4,4,5,5,5,4,4,4,3,3,3],
                     stop=True,reverse=side<0)

        # Cinch and two raised creases visible from the front and back.
        for j,facing in enumerate((-1,1)):
            line = [(1.04,10.05,5.61,.65,.15),(2.45,10.67,5.84,1.01,.19),(4.36,11.32,5.84,1.03,.04)]
            rings = [bow_ring(side*x,y,z+facing*d,h,.11,0) for x,y,z,d,h in line]
            for i in range(2):
                out.span(part('fold_'+str(j)),rings[i],rings[i+1],'red',1,
                         start=i==0,stop=i==1,reverse=side<0)
        tails = [streamer(side*x,y,z,w,d,k) for x,y,z,w,d,k in (
            (.7,9.60,5.96,.72,.42,0),(1.78,7.94,6.36,.90,.39,0),
            (2.71,6.30,6.90,1.18,.44,0),(4.01,4.59,7.43,1.34,.38,.58),
            (4.30,4.12,7.51,1.32,.36,.58))]
        for i,label in enumerate(['top','mid','end','hem']):
            out.span(part('tail_'+label),tails[i],tails[i+1],'ivory' if i==3 else 'red',
                     [1,3,2,1,1,3,4,3,4,2] if i<3 else 4,start=i==0,stop=i==3)


def marisa(out):
    # Wide, rolled felt brim. The back dips gently and the left corner kicks up.
    def brim(r,dy):
        def point(t):
            x,z = cos(t),-sin(t)
            lift = r**3 * (1.4*x**2 + .72*x + .52*sin(3*t+.2) - .56)
            return (11.46*x*r,9.43+dy+lift,8.22*z*r+.18)
        return [point(t) for t in angles(24)]
    edges = [brim(r,y) for r,y in [(.54,-.40),(.87,-.43),(.98,-.32),(1,0),(.98,.26),(.86,.39),(.52,.63)]]
    for i, (label,tone) in enumerate([('center',1),('sides',0),('front',1),('front',3),('back',2),('center',2)]):
        out.span('brim_'+label, edges[i],edges[i+1],'felt',tone,start=i==0,stop=i==5)

    # The whole crown bends around an off-center arc. Rings rotate with the
    # centerline, so the final three segments hang instead of shearing flat.
    def crown(x,y,z,w,d,angle,wrinkle=0):
        a = radians(angle)
        # Ease from a rounded rectangle around the hair cap to a round crown.
        power = .55 + .45*min(1,max(0,(y-10.4)/3.6))

        def curve(v):
            return copysign(abs(v)**power,v)

        def point(t):
            r = curve(cos(t))*w
            return (x+r*cos(a),y-r*sin(a)+wrinkle*sin(2*t+.6),z-d*curve(sin(t)))
        return [point(t) for t in angles(16)]
    bands = [
        ('base', 1, (0,8.93,.2,6.84,5.84,0)),
        ('base', 2, (0,10.36,.2,6.80,5.77,0,.08)),
        ('taper_1', 2, (-.13,11.67,.28,6.08,5.15,-2,.10)),
        ('taper_1', 1, (-.28,12.20,.32,5.57,4.83,-3,.15)),
        ('taper_1', 3, (-.30,12.40,.34,5.66,4.87,-3,.18)),
        ('taper_2', 2, (-.34,14.01,.43,4.35,3.93,-6,.25)),
        ('taper_2', 1, (-.31,14.48,.45,3.91,3.48,-4,.25)),
        ('taper_2', 3, (-.30,14.75,.45,4.03,3.55,0,.18)),
        ('taper_3', 2, (.03,16.17,.5,3.18,2.82,13,.18)),
        ('taper_3', 3, (.58,17.30,.58,2.65,2.25,26,.13)),
        ('tip_bend', 2, (1.58,18.30,.64,2.11,1.86,43,.10)),
        ('tip_bend', 3, (3.03,18.89,.68,1.64,1.47,75,.03)),
        ('tip', 2, (4.55,18.77,.61,1.28,1.19,103)),
        ('tip', 2, (5.78,18.11,.39,.93,.92,123)),
        ('tip_end', 3, (6.83,16.96,.10,.54,.58,134)),
        ('tip_end', 2, (7.79,16.70,-.24,.14,.19,87))]
    for i, (label,tone,params) in enumerate(bands[1:]):
        colors = [tone + (j in [2,3,9,10]) if tone>1 else tone for j in range(16)]
        out.span('hat_'+label,crown(*bands[i][2]),crown(*params),'felt',colors,
                 start=i==0,stop=i==len(bands)-2)
    # Both turned edges finish inside the crown, also when viewed from below.
    hatband = [crown(*p) for p in [(0,9.81,.2,6.64,5.6,0,.07),(0,9.94,.2,6.89,5.90,0,.07),
                                  (0,10.24,.2,7.03,6.01,0,.08),(-.12,11.44,.2,6.55,5.65,-2,.10),
                                  (-.13,11.68,.24,6.20,5.42,-2,.1),(-.13,11.67,.28,5.89,4.99,-2,.1)]]
    for i,tone in enumerate([1,2,4,5,4]):
        out.span('hat_band',hatband[i],hatband[i+1],'ivory',tone,start=i==0,stop=i==4)

    # Ivories are warm in shadow, with a brighter lip than the band.
    out.knot('bow_knot',(-1.46,12.11,-5.64),(1.27,1.34,1.15),'ivory')
    for side,label in [(-1,'left'),(1,'right')]:
        def part(name):
            return 'bow_'+label+'_'+name

        stations = [(.50,12.12,-5.64,.71,.55), (2.2,12.54,-5.67,1.39,.91),
                    (3.94,12.87,-5.17,2.30,1.20), (5.12,12.97,-4.85,2.61,1.10),
                    (5.62,13.04,-4.66,2.39,.75)]
        rings = [bow_ring(-1.46+side*x,y-side*.105*x,z+.12*x*(side<0),h,d,side*x*.1)
                 for x,y,z,h,d in stations]
        for i in range(4):
            out.span(part('inner' if i<2 else 'outer'),rings[i],rings[i+1],'ivory',
                     [2,4,3,2,4,5,5,5,4,3,2,4,3,2],start=i==0,stop=i==3,reverse=side<0)
        a = bow_ring(-1.46+side*.92,12.07,-6.12,.13,.14,0)
        b = bow_ring(-1.46+side*2.18,12.51-side*.23,-6.33+.15*(side<0),.17,.11,0)
        c = bow_ring(-1.46+side*3.52,12.75-side*.36,-6.14+.37*(side<0),.05,.06,0)
        out.span(part('fold'),a,b,'ivory',1,start=True,reverse=side<0)
        out.span(part('fold'),b,c,'ivory',2,stop=True,reverse=side<0)
        tail = [streamer(-1.46+side*x,y,z,w,d,k) for x,y,z,w,d,k in (
            (.62,11.99,-5.32,.58,.38,0),(1.38,10.74,-6.03,.82,.32,0),
            (2.17,9.96,-7.16,1.02,.36,.12),(2.64,9.52,-7.77,1.13,.27,.42))]
        for i in range(3):
            out.span(part('tail'), tail[i],tail[i+1],'ivory',[3,4,5,3,2,3,4,3,4,2],start=i==0,stop=i==2)


def accessories(species):
    result = Study()
    {'reimu': reimu, 'marisa': marisa}[species](result)
    # Check the joined fabric shell across named subparts. Every edge
    # should have exactly one neighbour with the opposite winding.
    edges = Counter()
    for name, faces in result.parts.items():
        for tri in faces:
            a,b,c = [tuple(round(x, 6) for x in row[:3]) for row in tri]
            ab = [x-y for x,y in zip(a,b)]
            bc = [x-y for x,y in zip(b,c)]
            normal = [ab[i-2]*bc[i-1] - ab[i-1]*bc[i-2] for i in range(3)]
            assert sum(x*x for x in normal) > 1e-12, name
            edges.update([(a,b),(b,c),(c,a)])
    assert all(edges[b,a] == 1 for a,b in edges), species
    return result
