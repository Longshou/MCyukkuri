"""Layered block-cut hair shells. Coordinates use the fitted rest pose."""
from collections import defaultdict, Counter
from PIL import Image

# Dark to light, anchored on the selected 16 px hair tiles.
PALETTE = {
    'reimu': ('211d21','292427','302d2d','393535','484042','554d4e','6b6060'),
    'marisa': ('ac7131','cb943c','e4b447','efc252','ffd46a','ffdf84','fff0aa'),
    'alice': ('ad9047','cfb85d','e6d46c','f6e67c','fff09a','fff8ac','fffbd0'),
    'myon': ('94a0b1','b1bdce','cbd3df','dfe6ed','e9f0f6','f6fdff','ffffff'),
    'chen': ('4b302d','653d34','78483c','845344','96604e','ac7259','bf8663'),
    'patchouli': ('402963','553c85','644793','7051a1','805fb0','9474c3','ab8dd2'),
}


def strand_tile(species, i):
    """Interrupted, stepped glints and a deeper lip at the cut end."""
    ramp = [tuple(bytes.fromhex(rgb))+(255,) for rgb in PALETTE[species]]
    fringe = i < (5 if species=='patchouli' else 7)
    mid = (2 if species=='reimu' else 3) + (i%5 == 2)
    if fringe:
        mid = {
            'marisa': (3,4,4,3,4,4,3), 'reimu': (2,3,2,3,2,3,2),
            'alice': (3,4,3,4,3,4,3), 'myon': (3,4,3,4,3,4,3),
            'chen': (3,4,3,3,4,3,3), 'patchouli': (3,3,4,3,3),
        }[species][i]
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

    def lock(self,name,rows,tip=None,point=None,end_cap=None,texture=None,corner=None):
        """Use broad square facets, small corner cuts and one continuous UV per side."""
        i = self.tiles
        self.tiles += 1
        u = (i%16)*16
        v = (i//16)*16
        self.strip.paste(texture if texture is not None else strand_tile(self.species,i),(u,v))
        u,v = u+.5,v+192.5

        def ring(y,x,z,w,d):
            l,h=corner or (.86,.78)
            return [(x+w*a,y,z+d*b) for a,b in
                    ((-l,-1),(l,-1),(1,-h),(1,h),(l,1),(-l,1),(-1,h),(-1,-h))]

        def tri(part,a,b,c):
            self.parts[part].append([(*p,px/256,py/256) for p,px,py in (a,b,c)])

        rings = [ring(*r) for r in rows]
        # A point and a tip each span the straight end and its shoulder.
        layers = ([end_cap] if end_cap else []) + ([point]*2 if point else []) + ([tip]*2 if tip else [])
        base,top = rows[0][0],rows[-1][0]
        def tex_y(y):
            return v + (top-y)*15/(top-base)
        for k,(a,b) in enumerate(zip(rings,rings[1:])):
            label = layers[k] if k < len(layers) else name
            y0,y1 = tex_y(rows[k][0]),tex_y(rows[k+1][0])
            assert y0 > y1
            for j in range(8):
                f = (j+1)%8
                left,right = (u,u+15) if j%2==0 or corner else (u+1,u+3)
                p,q = (a[j],left,y0),(a[f],right,y0)
                r,s = (b[j],left,y1),(b[f],right,y1)
                tri(label,p,r,s)
                tri(label,p,s,q)
        for index,part,shade in [(0,end_cap or point or tip or name,v+15),(-1,name,v+1)]:
            row = rings[index]
            center = tuple(sum(c)/len(c) for c in zip(*row))
            for j in range(8):
                p,q = row[j],row[(j+1)%8]
                if index == -1:
                    p,q = q,p
                tri(part,(center,u+7,shade),(p,u+7,shade),(q,u+7,shade))


def stepped_fringe(hair):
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
    if hair.species == 'reimu':
        # Retain Reimu's two square brow openings. End the middle lock at
        # the old broad cut, without the extra narrow spike below it.
        locks = [
            (6.00, -6.03, -4.96, -6.40, -4.45, -5.31),
            (7.00, -4.32, -3.14, -4.53, -2.77, -5.21),
            (6.70, -2.51, -1.33, -2.88, -1.07, -5.37),
            (5.77,  -.69,   .80, -1.07,  1.07, -5.54),
            (6.70,  1.44,  2.61,  1.07,  2.88, -5.37),
            (7.00,  3.25,  4.43,  2.77,  4.53, -5.21),
            (6.00,  5.07,  6.13,  4.45,  6.40, -5.31),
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
    if hair.species == 'reimu':
        hair.parts['centre_bang_tip'] = hair.parts['bang_tip_3'][-8:]
        del hair.parts['bang_tip_3'][-8:]
    # Close the sides behind the outer locks. Nothing crosses the short
    # locks at the brows, even where the braid meets the fringe.
    for s,i in [(-1,0),(1,6)]:
        hair.lock('bang_'+str(i),[
            (6.82,s*5.96,-3.88,.42,.76),
            (7.71,s*5.93,-3.79,.53,.88),
            (8.46,s*5.64,-3.62,.61,.92),
            (9.24,s*5.05,-3.27,.73,.78),
        ])


def split_panels(hair, name, slots):
    """Keep the existing model indices for contiguous faces of one shell."""
    faces = hair.parts.pop(name)
    assert len(faces) >= len(slots)
    for j,slot in enumerate(slots):
        hair.parts[slot] = faces[j*len(faces)//len(slots):(j+1)*len(faces)//len(slots)]


def short_fringe(hair):
    # Original offset points and unequal brow gaps. Make the flat cut
    # above each point broad enough to stay distinct from the next lock.
    chen = hair.species == 'chen'
    silver = hair.species == 'myon'
    prefix = 'chen_bang_' if chen else 'alice_bang_'
    points = ([-5.565,-3.715,-1.87,-.025,1.82,3.665,5.51] if chen else
              [-5.88,-3.91,-1.745,-.135,2.055,3.96,5.915])
    ends = ([6.05,6.88,6.21,5.45,6.76,6.16,5.83] if chen else
            [5.73,6.72,6.34,6.01,6.94,6.56,5.73])
    for i,(x,px,y) in enumerate(zip([-5.55,-3.68,-1.83,.015,1.865,3.705,5.555],points,ends)):
        key = str(i)
        w = .965 if i in (0,6) else .94
        z = [-5.32,-5.23,-5.40,-5.56,-5.29,-5.38,-5.32][i]
        d = .70 if i in (0,6) else .54
        a,b = (.35,.76) if chen else (.37,.81)
        # Chen's tousled ends, Alice's longer fine tips and Myon's
        # blunter bob keep the same silhouette at the hairline.
        tw = .35 if not silver else .48
        flare = (i-3)*(.095 if chen else .03 if silver else .055)
        rows = [(y,px,z+.45,tw,.34),(y+a-.04,px,z+.43,tw,.35),
                (y+a,x,z+.47,.655,.43),(y+b-.04,x,z+.46,.655,.44),
                (y+b,x,z+d,w,d),(8.10,x+flare*.3,z+d+.05,w+.02,d),
                (8.75,x*.94+flare,z+d+.35,w+.07,d),
                (9.46,x*.86+flare,z+d+.79,w,d)]
        cap = None
        if i==3 and not chen:
            rows.insert(0,(5.55,px-.045,z+.475,tw*.76,.31))
            cap = prefix+'centre_point'
        hair.lock(prefix+key, rows, prefix+'tip_'+key, prefix+'point_'+key, cap)
    for s,i in [(-1,0),(1,6)]:
        hair.lock(prefix+str(i),[(6.95,s*5.99,-3.86,.47,.75),
                  (7.85,s*5.83,-3.79,.64,.81),(8.44,s*5.56,-3.62,.75,.90),
                  (9.22,s*5.02,-3.36,.84,.79)])


def patchouli_fringe(hair):
    # The original fan has five groups with an off-centre part. Replace
    # the fine slivers with broad, staggered steps under the bonnet.
    for i,(left,right,x,y,w,z,n) in enumerate([
            (-6.91,-4.52,-6.14,6.24,.53,-5.19,8),
            (-4.52,-.77,-2.94,7.02,.89,-5.47,13),
            (-.77,1.73,.29,7.18,.57,-5.70,9),
            (1.73,4.65,3.26,7.08,.76,-5.53,10),
            (4.65,6.93,6.19,6.28,.53,-5.23,8)]):
        mid,width = (left+right)/2,(right-left)/2
        hair.lock('fan',[(y,x,z+.56,w,.44),(y+.34,x,z+.54,w,.46),
                  (y+.38,(x+mid)/2,z+.54,width*.76,.50),
                  (y+.68,(x+mid)/2,z+.55,width*.76,.52),
                  (y+.72,mid,z+.58,width+.03,.58),
                  (8.86,mid,z+.63,width+.05,.59),
                  (9.59,mid*.95,z+.87,width+.04,.63),
                  (10.19,mid*.89,z+1.19,width,.66)])
        slots = [f'patchouli_soft_fringe_{i}_{col}_{k}' for col in range(n) for k in range(3)]
        if 1 <= i <= 3:
            slots.append('patchouli_fringe_soft_sheen_'+str(i-1))
        split_panels(hair,'fan',slots)


def chen_side_texture():
    # A single low-contrast glint across the bob, broken by the partings.
    # Let the colour suggest the direction of the hair inside the outline.
    tile=Image.new('RGBA',(16,16))
    for y in range(16):
        for x in range(16):
            u=(x+(y//6 if x<8 else -y//7))%16
            shade=-7 if u in (0,5,12) else 4 if u in (2,8,9,14) else 0
            if y in (5,6) and u in (2,3,7,8,9,14):
                shade+=14
            if y in (0,1,14,15) or (y>=11 and u in (4,11)):
                shade-=8
            tile.putpixel((x,y),tuple(c+shade for c in (128,80,66))+(255,))
    return tile


def layered_back(hair):
    chen = hair.species == 'chen'
    long = hair.species == 'patchouli'
    prefix = 'chen_' if chen else 'patchouli_' if long else 'alice_hair_'
    ends = ([3.51,3.01,3.45,3.15,3.34,3.01,3.56] if chen else
            [1.21,.71,1.16,.85,1.04,.71,1.26] if long else
            [2.17,1.62,1.95,1.40,1.95,1.62,2.17])
    for i,y in enumerate(ends):
        x = (i-3)*1.89-.04
        dx = (i-3)*(.03 if long else .19 if chen else .11)
        z = 6.45 + (.16 if i%2 else 0) - abs(dx)*.24
        key = str(i)
        rows = [(y,x+dx,z-.63,.67 if long else .36,.39),
                (y+.39,x+dx,z-.56,.67 if long else .36,.42),
                (y+.44,x+.72*dx,z-.57,.85 if long else .68,.54),
                (y+.86,x+.55*dx,z-.59,.88 if long else .73,.58),
                (y+.91,x+.25*dx,z-.62,1.01,.66),
                (5.32,x,z-.76,1.04,.84),(7.36,x*.98,z-.99,1.06,.93),
                (8.34,x*.94,z-1.43,1.04,.94),(9.15,x*.85,z-2.05,.98,.95)]
        if long:
            hair.lock(prefix+'back_lock_'+key,rows,prefix+'long_back_hem_'+key)
        else:
            hair.lock(prefix+'back_lock_'+key,rows,prefix+('back_point_' if chen else 'back_hem_')+key,
                      prefix+('back_point_tip_' if chen else 'back_tip_')+key)
    if long:
        return
    for s,side in [(-1,'left'),(1,'right')]:
        if chen:
            # A single falling contour from the ear to the nape. The cheek
            # lock is separate because it also serves as a movable hand.
            name='chen_side_'+side
            hair.lock(name,[(3.21,s*6.42,1.16,.49,3.38),
                            (3.91,s*6.47,1.22,.68,3.92),
                            (5.35,s*6.48,1.24,.88,3.94),
                            (6.75,s*6.32,1.24,1.02,3.94),
                            (8.12,s*5.95,1.25,1.04,3.86),
                            (9.51,s*5.18,1.19,.91,3.42)],texture=chen_side_texture())
            split_panels(hair,name,[name,*['chen_ragged_side_'+side+str(i) for i in range(4)],
                                    'chen_crown_tuft_'+side])
            name='chen_side_lock_'+side
            hair.lock(name,[(2.18,s*6.52,-3.18,.35,.45),
                            (2.92,s*6.65,-3.24,.54,.62),
                            (4.31,s*6.67,-3.32,.65,.72),
                            (6.08,s*6.55,-3.31,.79,.73),
                            (7.58,s*6.17,-3.24,.88,.78),
                            (9.11,s*5.42,-2.93,.88,.72)])
            split_panels(hair,name,[name,*['chen_tuft_'+side+str(i) for i in range(3)]])
            continue
        for j,z in enumerate([-1.16,1.01,3.34]):
            b = [3.61,3.18,3.51][j]
            w,depth = 7.93,1.23
            name = f'alice_hair_side_swell{j}_{side}'
            hair.lock(name,[(b,s*(w-.72),z+.12,.54,depth*.55),
                     (b+.39,s*(w-.62),z+.09,.55,depth*.55),
                     (b+.44,s*(w-.83),z,.88,depth*.87),
                     (5.70,s*(w-.92),z,1.05,depth),(7.11,s*(w-1.21),z,1.22,depth),
                     (8.75,s*(w-2.18),z*.9,1.19,depth*.93)])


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


def chen_hat(hair):
    """Fit the hem over the curved temples, keeping the badge face unobstructed."""
    # Three woven bands share one swatch. The little dark breaks between
    # gathers give the pale hem a readable rhythm even at game scale.
    index=hair.tiles
    hair.tiles+=1
    u,v=index%16*16,index//16*16
    for j,base in enumerate([(101,79,52),(194,177,133),(255,246,212),(235,217,178),
                            (26,74,37),(33,99,42),(45,120,48),(59,147,53),
                            (80,167,59),(74,157,58)]):
        for i in range(16):
            delta=(-23 if j<4 else -7) if i in (0,15) else 6 if i in (3,4) else 0
            hair.strip.putpixel((u+i,v+j),tuple(min(255,c+delta) for c in base)+(255,))

    # A short, squared-off corner keeps the ear bases outside the brim.
    # The centre of the crown is about one unit higher than the temples.
    corners=[(-5.46,-4.05,9),(5.46,-4.05,1),(5.83,-3.68,6),(5.83,3.68,1),
             (5.46,4.05,9),(-5.46,4.05,1),(-5.83,3.68,6),(-5.83,-3.68,1)]
    loops=[]
    for k,(x,z,count) in enumerate(corners):
        X,Z,_=corners[(k+1)%len(corners)]
        for i in range(count):
            for t,pleat in [(0,0),(.23,1),(.77,1)]:
                r=(i+t)/count
                a,b=x+(X-x)*r,z+(Z-z)*r
                fall=.86*(a/5.83)**2+.07*(b/4.05)**2
                turn=(a/5.83)**4
                def point(scale,height):
                    return (a*scale,height,.21+b*scale)
                loops.append((t,[
                    point(.81,9.02),
                    point(1.045+.038*pleat,10.53-fall-.24*pleat),
                    point(1.005,10.92-fall*.96),
                    point(1.03,10.9-fall*.96),
                    point(1.035,11.09-fall*.86),
                    point(1.043+.013*pleat,11.36+.34*turn),
                    point(.91,11.55+.25*turn)]))
    def emit(coords,tex):
        hair.parts['gather'].append([(*p,(u+.5+s)/256,(192+v+.5+t)/256)
                                    for p,(s,t) in zip(coords,tex)])
    for k,(t,left) in enumerate(loops):
        end,right=loops[(k+1)%len(loops)]
        s,r=15*t,15*(end or 1)
        for j,(lo,hi) in enumerate([(0,0),(1,3),(4,4),(5,6),(7,9),(9,9)]):
            emit((left[j],left[j+1],right[j+1]),[(s,lo),(s,hi),(r,hi)])
            emit((left[j],right[j+1],right[j]),[(s,lo),(r,hi),(r,lo)])
        emit(((0,9.02,.21),left[0],right[0]),[(5,4)]*3)
        emit(((0,11.55,.21),right[-1],left[-1]),[(5,9)]*3)
    split_panels(hair,'gather',['chen_hat_scallop_'+str(i) for i in range(9)])


def hairstyle(species):
    hair = Hair(species)
    if species in ('marisa','reimu'):
        stepped_fringe(hair)
        side_panels(hair)
        rear(hair)
    else:
        if species == 'patchouli':
            patchouli_fringe(hair)
        else:
            short_fringe(hair)
        layered_back(hair)
        if species=='chen':
            chen_hat(hair)
    check_closed(hair)
    return hair


def check_closed(hair):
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
