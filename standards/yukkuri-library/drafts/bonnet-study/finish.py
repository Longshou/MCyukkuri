"""Faceted cloth, folded trim and coherent hair grain on the original rig."""
from PIL import Image
from hair import PALETTE


def stock(raw, fit, model):
    if fit:
        v, w = fit['vertices'], fit['weights']
        return [(*v[5*i:5*i+5],*w[3*i:3*i+3]) for i in fit['indices']]
    return [(*model['vertices'][8*i:8*i+5], *model['weights'][i])
            for i in range(raw['start'], raw['start']+raw['count'])]


def panel(rows, cut, crown, lip):
    """Bevel the four upright edges and turn the hem into the upper panel."""
    axes = list(zip(*rows))[:3]
    x,y,z = [(min(a)+max(a))/2 for a in axes]
    w,h,d = [(max(a)-min(a))/2 for a in axes]
    border = min(.16,h*.34,min(w,d)*.35)
    def ring(height, inset, taper):
        W,D = w*taper-inset,d*taper-inset
        a,b = W-min(cut,W*.35), D-min(cut,D*.35)
        return [(x+i,height,z+j) for i,j in
                ((-a,-D),(a,-D),(W,-b),(W,b),(a,D),(-a,D),(-W,b),(-W,-b))]
    rings = [ring(y-h,border*.5,1),ring(y-h+border,0,1),
             ring(y+h-border,0,crown),ring(y+h,border*lip,crown)]
    points = []
    for low,high in zip(rings,rings[1:]):
        for i in range(8):
            j=(i+1)%8
            points.extend((low[i],high[i],high[j],low[i],high[j],low[j]))
    for ring_pts,cy in [(rings[0],y-h),(rings[-1][::-1],y+h)]:
        for i in range(8):
            points.extend(((x,cy,z),ring_pts[i],ring_pts[(i+1)%8]))
    return [(*p,*rows[0][3:]) for p in points]


def shape(name, rows, anchor):
    if name == anchor:
        return rows
    axes = list(zip(*rows))[:3]
    # Only rigid, axis-aligned blocks can take a new cross section without
    # changing the authored hinge or the silhouette of a moving lock.
    box = (len(rows)==36 and len({r[5:] for r in rows})==1
           and all(len(set(a))==2 for a in axes))
    if name.startswith('alice_hair_cap_'):
        # Leave a recess under the headband as it rolls on the soft head.
        return [(x,y,z+.42*min(1,max(0,(y-8.75)*1.65))*max(0,-z-3.8),*etc)
                for x,y,z,*etc in rows]
    if name.startswith('alice_band_white_'):
        return [(x,y+.08,z-.13,*etc) for x,y,z,*etc in rows]
    if name.startswith('alice_lace_'):
        # Seat both rows in the band, including the high middle of the arch.
        high = min(axes[2])>-4
        offset = .045 if int(name.rsplit('_',1)[1])%2 else -.025
        return [(x,y+offset-(.26 if high and abs(x)<4.35 else .06 if high else 0),
                 z-.145 if high else z+.115,*etc) for x,y,z,*etc in rows]
    if name.startswith('alice_band_myon_bow_loop') and name.endswith('_tip'):
        return [(x-.065,y-.26,z,*etc) for x,y,z,*etc in rows]
    if name.startswith(('alice_hair_front_tip','alice_hair_side_curl','side_hair_loose_tip')):
        mid = (min(axes[0])+max(axes[0]))/2
        return [(x+(mid-x)*.12 if y<sum(axes[1])/len(rows) else x,y,z,*etc)
                for x,y,z,*etc in rows]
    if box:
        if name=='chen_hat_rim':
            # Keep the 36 vertices before the badge mount, inset under the gathers.
            return [(x*.84,y-.4,.21+(z-.21)*.84,*rest) for x,y,z,*rest in rows]
        if name in ('chen_hat_upper','chen_hat_top'):
            top = name.endswith('top')
            pad = [((x*(1.35 if top else 1.21))-(.31 if top else 0),
                    (12.68 if y>12.2 else 12.18) if top else (12.24 if y>11.8 else 11.49),
                    .37+(z-.37)*(1.36 if top else 1.175),*rest)
                   for x,y,z,*rest in rows]
            return panel(pad,1.28,.78 if top else .87,.8)
        if name.startswith('hat_taper_'):
            return panel(rows,.52,.84,1)
        if name.startswith(('hat_tip','hat_base','brim_')):
            return panel(rows,.48,.98 if name.startswith('hat_tip') else 1,.85)
        if name.startswith('patchouli_bonnet_'):
            return panel(rows,.42,1,1)
        if 'frill' in name or 'scallop' in name:
            return panel(rows,.13,.88,.78)
        if name.startswith(('bow_','cuff_','braid_lock_bow','patchouli_hat_ribbon','patchouli_terminal_')):
            return panel(rows,.12,.99,.76)
    # Pinch a loop at its knot, leaving both sides of the hinge seated.
    if 'bow_loop' in name or name.startswith(('bow_left_','bow_right_')):
        xmid,ymid = [(min(a)+max(a))/2 for a in axes[:2]]
        knot = 4.56 if 'myon' in name else 7.71 if 'braid' in name else -1.01
        if 'tail' not in name and 'fold' not in name and 'tip' not in name:
            return [(x,y+(ymid-y)*(.25 if abs(x-knot)<abs(xmid-knot) else -.04),z,*etc)
                    for x,y,z,*etc in rows]
    return rows


def swatch(base, style):
    tile = Image.new('RGBA',(16,16))
    for y in range(16):
        for x in range(16):
            if style in ('shrine','cuff','alice','silk','lavender','velvet','satin','silvery'):
                # Borders run along the weave. Keep the interior quiet so that
                # the eye reads the silhouette before the stitching.
                edge=min(y,15-y)
                level = -21 if edge==0 else 12 if edge==1 else (5 if y<6 else -5)
                if style=='shrine':
                    level+=(-16 if abs(y-7) in (3,4) else 7 if abs(y-7)<=1 else 0)
                    if edge==2 and x%5<3:
                        tile.putpixel((x,y),(255,182,150,255))
                        continue
                elif style=='cuff':
                    level+=10 if x in (3,4,10) else -11 if x in (1,12) else 0
                    if edge==2:
                        tile.putpixel((x,y),(255,210,155,255))
                        continue
                elif style=='alice' and (edge==2 or (edge==4 and x%4<2)):
                    tile.putpixel((x,y),(255,210,163,255) if edge==2 else (255,145,125,255))
                    continue
                elif style=='lavender':
                    level+=9 if x%8<3 else -8 if x%8==6 else 0
                    if edge==2 or (edge==3 and x%4==0):
                        tile.putpixel((x,y),(177,124,171,255))
                        continue
                elif style=='silk':
                    level+=18 if 7<=x+y<=10 else -8 if 16<=x+y<=18 else 0
                    if edge==2 and x%4!=0: level+=40
                elif style=='velvet':
                    level=9 if y==3 else -10 if edge==0 else 3 if y<8 else -3
                    if y==13 and x%4!=0: level+=18
                elif style=='satin':
                    level+=8 if x in (2,3,11) else -7 if x in (1,9,14) else 0
                    if edge==1:
                        tile.putpixel((x,y),(199,147,80,255))
                        continue
                elif style=='silvery':
                    level+=18 if (x+y)%9<3 else -7
            elif style=='star':
                a,b=abs(x-7.5),abs(y-7.5)
                star=min(a,b)*2.6+max(a,b)
                tone=(255,249,202) if star<=3 else (244,186,68) if star<=6 else (177,107,43) if star<=8 else base
                tile.putpixel((x,y),(*tone,255))
                continue
            elif style=='strand':
                level = (12 if x in (3,4,11) else -11 if x in (0,8,14) else 0)
                if y in (4,5) and x in (2,3,4,6,10,11,12):
                    level += 13
                if y==15:
                    level -= 6
            elif style=='fold':
                pleat = 7-abs(x-7)//3
                level = -19 if y in (pleat,15-pleat) else 12 if y==pleat-1 else 0
                if y in (1,2,13) and 2<=x<=12:
                    level += 10
                if x in (0,15) or y in (0,15):
                    level -= 12
            elif style=='metal':
                level = 34 if y<4 else -27 if y>=12 else 8
            elif style=='trim':
                level = -16 if x<2 or y>=13 else 14 if y<=3 or x in (4,5) else 0
            else:
                level = -15 if y>=14 else 10 if y<=1 else 0
                if (x==1 and y>=6) or (x==14 and y>=10):
                    level -= 9
                if 2<=x<=5 and y in (3,4) or x==6 and y==3:
                    level += 10
            tile.putpixel((x,y),tuple(max(0,min(255,c+level)) for c in base)+(255,))
    return tile


def material(species,name,base):
    if species=='reimu':
        if name.startswith('bow_outer_'): return base,'shrine'
        if name.startswith('cuff_') and base[0]>base[1]+50: return base,'cuff'
    if species=='marisa':
        if name=='braid_lock_bow_knot': return base,'star'
        if name=='bow_knot': return (249,240,222),'trim'
        if name.startswith(('hat_taper','hat_base','hat_tip','brim_')): return base,'velvet'
        if name.startswith(('hat_band','bow_left_tail','bow_right_tail','braid_lock_bow_tail')): return base,'satin'
    if species=='alice' and name.startswith('alice_band_red_'): return base,'alice'
    if species=='myon':
        if name=='alice_band_myon_bow_knot': return (85,95,109),'silvery'
        if name.startswith(('alice_band_red','alice_band_myon_bow')): return base,'silk'
    if species=='patchouli' and name.startswith(('patchouli_bonnet_rim','patchouli_bonnet_corner_rim','patchouli_hat_ribbon')):
        return base,'lavender'
    if name=='chen_hat_top':
        return (86,176,66),'cloth'
    if 'crescent' in name:
        return base,'metal'
    if 'bow' in name and ('outer' in name or 'inner' in name or 'middle' in name or 'loop' in name):
        return base,'fold'
    if any(k in name for k in ('frill','lace','hem','knot','cuff','scallop','ribbon','tie','bow_fold')):
        return base,'trim'
    if name.startswith(('brim_','bow_','hat_','chen_hat_', 'alice_band_','patchouli_bonnet_','braid_lock_bow')):
        return base,'cloth'
    if 'sheen' in name:
        return base,'strand'
    ramp = [tuple(bytes.fromhex(c)) for c in PALETTE[species]]
    tone = min(range(1,6),key=lambda i:sum((a-b)**2 for a,b in zip(ramp[i],base)))
    return ramp[tone],'strand'


def seat_ribbon(study,form,finish,mount):
    # Lower each bow as one piece. Let the inside of the knot follow
    # the receding crown, easing the loose ends back out over the hair.
    # Drop, knot height, allowance into the crown, root width, tail length.
    drop,level,inset,width,length={
        'reimu':           (.36,9.42,.31,3.0,3.6),
        'reimu_face':      (.36,9.42,.31,3.0,3.6),
        'reimu_sparse':    (.53,9.23,.58,3.0,3.6),
        'reimu_deibu':     (.43,10.22,.44,2.2,2.6),
        'reimu_wasa':      (.61,10.16,.38,3.0,3.6),
        'reimu_wasa_deibu':(.42,10.22,.41,2.2,2.6),
        'house_reimu':     (.175,3.73,.224,.96,1.03),
        'reimu_bean':      (.34,13.1,.32,1.98,2.1),
    }[form]
    for name,faces in study.parts.items():
        if not name.startswith('bow_'):
            continue
        for tri in faces:
            for i,(x,y,z,*rest) in enumerate(tri):
                root=max(0,1-abs(x)/width)
                fold=min(1,max(0,(y-level)/length+.45))
                tail=min(1,max(0,(level-y)/length)) if name.startswith('bow_tail_') else 0
                tri[i]=(x,y-drop*(1-.82*tail),z-inset*root*fold*1.55,*rest)
        finish[name]='translated' if name==mount else 'mesh'


def decorate(study, model, fits, tex, mount, prefixes, variant=None):
    tiles = {}
    original = set(study.parts)
    parts = {}
    for raw in model['parts']:
        n = raw['name']
        if n.startswith(('chen_earring_', 'chen_ear_root_fur_', 'shell_')):
            continue
        if variant and study.form in ('house_marisa','marisa_bean') and n.startswith(('hat_', 'brim_', 'bow_')):
            continue
        extra = variant.EXTRA if variant else ()
        if n in original or not n.startswith(tuple(prefixes)+extra+(
                'hair_', 'back_hair', 'side_hair_', 'forehead_root_', 'tied_lock_', 'cuff_', 'lock_tip_',
                'braid_lock_', 'alice_hair_', 'chen_cap','chen_crown','chen_back','patchouli_')):
            continue
        rows = stock(raw,fits.get(n),model)
        if not rows or len({r[:3] for r in rows})<3:
            continue
        # Choose the part's own dominant colour, including the two different
        # terminal ties. Never paint the body or any of the expression slots.
        uv = list(zip(*rows))[3:5]
        center = tuple(int((min(a)+max(a))*tex.width/2) for a in uv)
        color = tex.getpixel(center)
        assert color[3]==255, (n,center)
        base = color[:3]
        key = variant.fabric(study,n,base) if variant else material(study.species,n,base)
        if key not in tiles:
            i = study.tiles
            assert i<64, (n,tiles)
            study.tiles += 1
            tiles[key] = (16*(i%16),16*(i//16))
            study.strip.paste(variant.tile(*key) if variant else swatch(*key),tiles[key])
        u,v = tiles[key]
        shaped = variant.sculpt(study,n,rows,mount) if variant else shape(n,rows,mount)
        axes = list(zip(*shaped))[:3]
        extent = [(min(a),max(a)-min(a)) for a in axes]
        if variant:
            variant.mapping(study,n,extent)
        # The fine cheek pieces form one long lock. Use the same UV phase
        # on adjoining sections instead of repeating a shine at every joint.
        if n.startswith(('patchouli_cheek_', 'patchouli_lock_sheen')):
            extent[1] = (0,10)
        if n.startswith('patchouli_crescent_'):
            extent[1] = (10.35,3.2)
        def norm(p,k):
            a,d = extent[k]
            return max(0,min(1,(p[k]-a)/d)) if d else .5
        for j in range(0,len(shaped),3):
            tri = shaped[j:j+3]
            a,b,c = tri
            ab,ac = [[p[k]-a[k] for k in range(3)] for p in (b,c)]
            normal = [abs(ab[k-2]*ac[k-1]-ab[k-1]*ac[k-2]) for k in range(3)]
            axis = normal.index(max(normal))
            s,t = [(2,1),(0,2),(0,1)][axis]
            study.parts[n].append([(*p[:3],(u+.5+15*norm(p,s))/256,
                                    (192+v+.5+15*(1-norm(p,t)))/256,*p[5:]) for p in tri])
        parts[n] = 'mesh' if shaped is not rows else 'surface'
    if study.species=='reimu':
        seat_ribbon(study,study.form if variant else 'reimu',parts,mount)
    return parts
