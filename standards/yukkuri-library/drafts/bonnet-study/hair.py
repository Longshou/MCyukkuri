"""Layered block-cut hair shells. Coordinates use the fitted rest pose."""
from collections import defaultdict, Counter
from PIL import Image

# Dark to light, anchored on the selected 16 px hair tiles.
PALETTE = {
    'reimu': ('211d21','292427','302d2d','393535','484042','554d4e','6b6060'),
    'marisa': ('ac7131','cb943c','e4b447','efc252','ffd46a','ffdf84','fff0aa'),
}


def strand_tile(species, i):
    """Interrupted, stepped glints and a deeper lip at the cut end."""
    ramp = [tuple(bytes.fromhex(rgb))+(255,) for rgb in PALETTE[species]]
    fringe = species == 'marisa' and i < 7
    mid = (3 if species=='marisa' else 2) + (i%5 == 2)
    if fringe:
        mid = (3,4,4,3,4,4,3)[i]
    tile = Image.new('RGBA',(16,16))
    # Each strand has a single broken highlight across its width. Keep
    # strokes broad enough to read in the standard 420 px comparison.
    for x in range(8):
        for y in range(8):
            u = 7-x if i%3==1 else x
            h = 2 + (i%3==2)
            value = mid
            if u == 0 or (y == 7 and not fringe):
                value -= 1
            if u in (2,3) and 1 <= y <= 4:
                value += 1
            if (u in (1,2,3,5) and y == h) or (u == 4 and y == h-1):
                value += 1
            if u == 6 and y >= 5 and i%3==1:
                value -= 1
            tile.paste(ramp[value], (x*2,y*2,x*2+2,y*2+2))
    if fringe:
        # Short flecks, like the reference. A dark band across the tips
        # visually joins the locks at normal viewing distance.
        for x in (3+i%3, 10+i%2):
            tile.paste(ramp[mid-1], (x,14,x+2,15))
    return tile


class Hair:
    def __init__(self,species):
        self.parts = defaultdict(list)
        self.strip = Image.new('RGBA',(256,64))
        self.tiles = 0
        self.species = species

    def lock(self,name,rows,tip=None):
        """Use broad square facets, small corner cuts and one continuous UV per side."""
        i = self.tiles
        self.tiles += 1
        u = (i%16)*16
        v = (i//16)*16
        self.strip.paste(strand_tile(self.species,i),(u,v))
        u,v = u+.5,v+192.5

        def ring(y,x,z,w,d):
            return [(x+w*a,y,z+d*b) for a,b in
                    ((-.86,-1),(.86,-1),(1,-.78),(1,.78),(.86,1),(-.86,1),(-1,.78),(-1,-.78))]

        def tri(part,a,b,c):
            self.parts[part].append([(*p,px/256,py/256) for p,px,py in (a,b,c)])

        rings = [ring(*r) for r in rows]
        base,top = rows[0][0],rows[-1][0]
        def tex_y(y):
            return v + (top-y)*15/(top-base)
        for k,(a,b) in enumerate(zip(rings,rings[1:])):
            label = tip if tip and k<2 else name
            y0,y1 = tex_y(rows[k][0]),tex_y(rows[k+1][0])
            assert y0 > y1
            for j in range(8):
                f = (j+1)%8
                left,right = (u,u+15) if j%2==0 else (u+1,u+3)
                p,q = (a[j],left,y0),(a[f],right,y0)
                r,s = (b[j],left,y1),(b[f],right,y1)
                tri(label,p,r,s)
                tri(label,p,s,q)
        for index,part,shade in [(0,tip or name,v+15),(-1,name,v+1)]:
            row = rings[index]
            center = tuple(sum(c)/len(c) for c in zip(*row))
            for j in range(8):
                p,q = row[j],row[(j+1)%8]
                if index == -1:
                    p,q = q,p
                tri(part,(center,u+7,shade),(p,u+7,shade),(q,u+7,shade))


def marisa_fringe(hair):
    # Fitted stock footprint at the two flat cuts of each lock. Keep the
    # lateral offsets of the tips independent of the wider sections above.
    # bottom, tip left/right, shoulder left/right, front surface
    locks = [
        (6.005, -6.03, -4.91, -6.40, -4.69, -5.37),
        (7.054, -4.32, -3.09, -4.69, -2.88, -5.26),
        (6.471, -2.51, -1.17, -2.88,  -.96, -5.42),
        (5.655,  -.59,   .96,  -.96,  1.17, -5.60),
        (6.705,  1.55,  2.77,  1.17,  2.99, -5.45),
        (7.171,  3.36,  4.48,  2.98,  4.68, -5.28),
        (6.238,  5.07,  6.19,  4.69,  6.40, -5.39),
    ]
    for i,(y,lo,hi,left,right,z) in enumerate(locks):
        # A single broad step at each end. Bend only the roots under the hat.
        tip,tw = (lo+hi)/2,(hi-lo)/2
        x,w = (left+right)/2,(right-left)/2
        d = .68 if i in (0,6) else .52
        hair.lock('bang_'+str(i),[
            (y,tip,z+.09+d*.72,tw,d*.72),
            (y+.49,tip,z+.06+d*.79,tw,d*.79),
            (y+.525,x,z+d,w,d),
            (7.93,x,z+.04+d,w+.035,d),
            (8.48,x*.958,z+.17+d,w+.06,d),
            (8.97,x*.905,z+.44+d,w+.04,d),
            (9.38,x*.85,z+.78+d,w*.93,d),
        ],'bang_tip_'+str(i))
    # Close the sides behind the outer locks. Nothing crosses the short
    # locks at the brows, even where the braid meets the fringe.
    for s,i in [(-1,0),(1,6)]:
        hair.lock('bang_'+str(i),[
            (6.82,s*5.96,-3.88,.42,.76),
            (7.71,s*5.93,-3.79,.53,.88),
            (8.46,s*5.64,-3.62,.61,.92),
            (9.24,s*5.05,-3.27,.73,.78),
        ])


def reimu_fringe(hair):
    locks = [(-5.34,1.35,6.02,-.36,-5.26),(-3.68,1.12,7.05,-.12,-5.43),
             (-2.04,1.10,6.71,.43,-5.56),(-.11,1.37,5.88,.20,-5.74),
             (1.90,1.13,6.76,-.28,-5.55),(3.63,1.16,7.08,.17,-5.38),
             (5.34,1.33,6.04,.34,-5.29)]
    for i,(x,w,bottom,dx,z) in enumerate(locks):
        edge = i in (0,6)
        dz = .92 if edge else .68
        top = 9.46
        rows = []
        end = (.41,.55,.36,.30,.38,.54,.42)[i]
        shoulder = .56 if i==3 else .71
        for y,width,t,surface,depth in [
            (bottom,end,1,z+.17,dz*.69), (bottom+.36,end+.02,.98,z+.15,dz*.70),
            (bottom+.40,shoulder,.81,z+.08,dz*.90), (bottom+.76,shoulder+.06,.74,z+.05,dz*.90),
            (bottom+.82,1,.55,z,dz),(8.53,1,.24,z+.14,dz),
            (9.02,.94,.09,z+.48,dz),(top,.86,0,z+.95,dz)]:
            inset = max(0,y-8.2)*.045
            rows.append((y,x*(1-inset)+dx*t,surface+depth,w*width,depth))
        hair.lock('bang_'+str(i),rows,'bang_tip_'+str(i))
    # Two shallow overlapping temple layers soften the step from the
    # front to the hand-linked locks. Keep their tips above the cuffs.
    for s,i in [(-1,0),(1,6)]:
        bottom = 6.52 if s<0 else 6.38
        hair.lock('bang_'+str(i),[(bottom,s*5.27,-5.04,.40,.46),
                  (bottom+.38,s*5.22,-5.07,.42,.50),(bottom+.42,s*5.08,-5.02,.65,.61),
                  (7.79,s*4.81,-4.98,.83,.69),(8.41,s*4.61,-4.88,.93,.67),
                  (9.15,s*4.35,-4.12,.79,.77)])
    # Reuse the former forehead spike as a second, short overlapping layer.
    hair.lock('centre_bang_tip', [(7.51,-1.41,-5.47,.38,.30),(7.70,-1.39,-5.46,.42,.34),
                                  (7.76,-1.29,-5.43,.67,.39),(8.52,-1.12,-5.23,.72,.43),
                                  (9.34,-.96,-4.51,.65,.48),(9.78,-.9,-3.89,.51,.42)])


def side_panels(hair):
    reimu = hair.species=='reimu'
    for s,name in [(-1,'left'),(1,'right')]:
        # The live sideburns and braid still use their own geometry, hinges
        # and contacts. Start behind them and step down towards the nape.
        panels = ([(-1.47,.86,2.55,7.58),(.11,.97,2.88,7.82),
                   (1.87,1.06,2.11,7.77),(3.64,1.28,2.55,7.36)] if reimu else
                  [(-.34,.81,2.22,7.75),(.95,.94,1.86,7.94),
                   (2.46,1.12,2.29,7.73),(3.96,1.04,1.90,7.28)])
        for j,(z,d,b,w) in enumerate(panels):
            if s>0 and j in (0,2):
                b += .25
            hair.lock('rear_side_hair_'+name,[
                (b,s*(w-.46),z+.28,.59,d*.44),
                (b+.42,s*(w-.39),z+.20,.61,d*.47),
                (b+.47,s*(w-.65),z+.11,.94,d*.85),
                (b+1.07,s*(w-.74),z,.98,d*.91),
                (4.64,s*(w-.97),z,1.14,d),
                (6.24,s*(w-1.21),z-.05,1.24,d),
                (7.89,s*(w-1.51),z*.94,1.29,d),
                (8.74,s*(w-2.13),z*.84,1.04,d*.94),
                (9.13,s*(w-2.75),z*.77,.88,d*.87)])


def rear(hair):
    reimu = hair.species=='reimu'
    for i,(x,w,b,dx) in enumerate([(-5.27,1.56,2.38,-.59),(-2.75,1.45,3.07,-.33),
                                    (-.33,1.51,3.27,.28),(2.27,1.54,2.97,.41),
                                    (5.08,1.64,2.29,.56)]):
        if not reimu:
            dx *= 1.42
            b -= .31
        # The red ribbon streamers rest directly on the hair at x=2..4.
        surface = ([6.07,6.08,6.06,6.06,6.08] if reimu else [6.15,6.53,6.43,6.62,6.12])[i]
        hair.lock('back_lock_'+str(i),[
            (b,x+dx,surface-.74,w*.52,.52),(b+.43,x+dx,surface-.69,w*.56,.57),
            (b+.48,x+dx*.75,surface-.71,w*.84,.67),(b+1.02,x+dx*.55,surface-.77,w*.92,.78),
            (5.73,x,surface-.88,w,.88),(7.17,x*.99,surface-1.07,w,.94),
            (8.41,x*.95,surface-1.52,w,.99),(9.35,x*.83,surface-2.26,w*.94,.93)])


def hairstyle(species):
    hair = Hair(species)
    if species == 'marisa':
        marisa_fringe(hair)
    else:
        reimu_fringe(hair)
    side_panels(hair)
    rear(hair)
    edges = Counter()
    for name, faces in hair.parts.items():
        for tri in faces:
            a,b,c = [tuple(round(x,6) for x in row[:3]) for row in tri]
            ab = [x-y for x,y in zip(a,b)]
            bc = [x-y for x,y in zip(b,c)]
            normal = [ab[i-2]*bc[i-1] - ab[i-1]*bc[i-2] for i in range(3)]
            assert sum(x*x for x in normal) > 1e-12, name
            edges.update([(a,b),(b,c),(c,a)])
    assert all(edges[b,a]==1 for a,b in edges)
    return hair
