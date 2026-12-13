"""Continuous hair shells for mature Reimu and the two Wasa profiles."""
from PIL import Image
from hair import split_panels
from finish import stock


def grain(tone=0,tuft=False):
    tile=Image.new('RGBA',(16,16))
    for y in range(16):
        for x in range(16):
            u=(x+(1 if y<4 else -1 if y>11 else 0))%16
            g=40+tone+(3 if u in (2,3,9,13) else -4 if u in (0,7,12) else 0)
            if y in (4,5,6) and u in (2,3,4,8,9,10,13):
                g+=10 if y==5 else 5
            if tuft:
                sweep=8+abs(x-7)//4
                if y in (sweep,sweep+1) and 1<x<14 and x not in (6,11):
                    g+=16 if y==sweep else 9
                if y==sweep+3 and x in (3,4,5,9,10):
                    g+=10
            if y>11: g-=(y-11)*2
            tile.putpixel((x,y),(g+3,g,g+5,255))
    return tile


def shape_hair(h,model,fits):
    names=[p['name'] for p in model['parts']]
    wasa=h.form.startswith('reimu_wasa')
    def slots(*prefixes):
        return [n for n in names if n.startswith(prefixes)]

    def lock(rows,shade=0,corner=(.61,.60),tuft=False):
        h.lock('tuft',rows,texture=grain(shade,tuft),corner=corner)

    # Keep the seven brow openings and original tips, but soften the abrupt
    # transition from the narrow tip to the broad section of each lock.
    for n,faces in h.parts.items():
        if n.startswith('bang_tip_'):
            bottom=min(p[1] for t in faces for p in t)
            for face in faces:
                for i,(x,y,z,u,v) in enumerate(face):
                    if abs(y-bottom-.49)<.001:
                        y-=.20
                    face[i]=(x,y,z,u,v)
    for i in range(h.tiles):
        h.strip.paste(grain((0,2,0,4,-1,2,0)[i%7]),(i%16*16,i//16*16))

    # Give the hair beneath the knot one uninterrupted arc. Keep the raised
    # centre of mature Reimu's head and the wider Wasa hairline distinct.
    if wasa:
        lock([(8.38,0,.14,6.84,4.41),(8.99,0,.14,7.01,4.74),
              (9.86,0,.16,6.26,4.40),(10.58,0,.18,4.73,3.60),
              (11.02,0,.24,2.97,2.60),(11.17,0,.24,1.36,1.55)],1,(.75,.74))
        split_panels(h,'tuft',slots('wasa_scalp_'))
        # Low, swept-over tufts instead of individual upright spikes.
        for s in (-1,1):
            lock([(9.16,s*4.59,-1.25,1.82,2.68),(9.83,s*4.60,-1.4,1.56,2.44),
                  (10.42,s*4.05,-1.24,1.35,2.13),(10.90,s*3.02,-.75,1.06,1.71),
                  (11.12,s*1.73,-.28,.82,1.33)],-1)
            for j in range(3):
                x=s*(1.61+j*1.68)
                lock([(8.37-.18*j,x,-4.88+.14*j,.36,.25),
                      (8.91-.15*j,x,-4.51+.12*j,.76,.61),
                      (9.67-.11*j,x*.91,-3.85+.22*j,1.08,.80),
                      (10.38-.16*j,x*.76,-2.86+.1*j,.94,.88),
                      (10.77-.24*j,x*.61,-1.86,.71,.89)],j-1)
        split_panels(h,'tuft',slots('wasa_crown_','wasa_fringe_'))
    else:
        lock([(8.39,0,.13,6.06,4.35),(9.12,0,.13,5.85,4.42),
              (9.92,0,.17,4.59,3.91),(10.55,0,.22,2.74,2.67),
              (10.84,0,.26,.91,1.41)],1,(.77,.72))
        split_panels(h,'tuft',slots('hair_deibu_pointed_scalp_'))
        for s,side in [(-1,'left'),(1,'right')]:
            lock([(6.31,s*5.66,-3.51,.83,.94),(7.91,s*5.47,-3.31,1.04,1.26),
                  (8.72,s*5.06,-3.11,1.16,1.27),(9.53,s*4.17,-2.58,1.26,1.20)])
            split_panels(h,'tuft',['forehead_root_'+side])

    lock([(3.49,0,5.48,6.36,.47),(4.55,0,5.24,6.94,.81),
          (6.69,0,5.10,6.85,.92),(8.40,0,4.67,6.28,1.11),
          (9.55,0,4.03,5.31,1.17),(10.13,0,3.04,3.77,1.06)],-2)
    # Gather the hair into the knot. The small mature bow is set farther
    # forward, but higher, than the full-size Wasa bow.
    reach=5.86 if h.form=='reimu_wasa' else 5.60
    lock([(8.20,0,4.94,2.64,.64),(9.08,0,reach-.81,2.21,.81),
          (9.84,0,reach-.77,1.46,.77),(10.21,0,reach-1.1,.81,.62)],1)
    split_panels(h,'tuft',slots('back_hair','wasa_rear_spray_'))
    for s,side in [(-1,'left'),(1,'right')]:
        lock([(2.94,s*7.01,1.20,.70,2.93),(3.74,s*6.98,1.15,1.08,3.64),
              (5.33,s*6.71,1.09,1.21,3.78),(7.05,s*6.23,1.05,1.31,3.83),
              (8.47,s*5.77,.91,1.26,3.76),(9.59,s*4.89,.59,1.31,3.58),
              (10.04,s*3.79,.58,1.17,2.67)],0,(.73,.79))
        split_panels(h,'tuft',slots('rear_side_hair_'+side))
        if not wasa:
            continue
        # One mobile sideburn per cheek. The layered tips and bridge to the
        # temple all use that same hinge, including on the mature variant.
        lock([(2.02,s*7.91,-2.72,.72,.66),(2.44,s*7.96,-2.73,1.52,1.22),
              (3.43,s*7.95,-2.78,2.13,1.81),(4.71,s*7.82,-2.72,2.31,2.03),
              (5.89,s*7.55,-2.55,2.10,1.93),(6.95,s*7.23,-2.33,1.69,1.53),
              (8.30,s*6.66,-2.19,1.34,1.22),(8.95,s*6.19,-1.98,.89,1.08)],0,(.46,.46))
        for j,(dx,dz,base) in enumerate([(-.84,-4.11,2.46),(.35,-4.17,1.89),(1.42,-3.43,2.62)]):
            x=7.74+dx
            lock([(base,s*(x-.26),dz+.61,.28,.33),(base+.64,s*x,dz+.32,.71,.62),
                  (4.20,s*(x+.15),dz+.03,.88,.84),(5.61,s*x,dz+.13,.92,.79),
                  (6.69,s*(x-.37),dz+.68,.79,.83),(7.51,s*(x-.87),dz+1.48,.56,.7)],
                 (0,5,1)[j],(.53,.55),tuft=True)
        parts=slots('wasa_'+side+'_')
        split_panels(h,'tuft',parts)
        h.rigid.update(parts)

    # The moving locks have different bone blends at each joint. Share the
    # cross-section between neighbours without replacing their weights.
    h.joins={}
    for prefix in ('side_hair_','tied_lock_'):
        for sign in ('-1','1'):
            chain=[p for p in model['parts'] if p['name'].startswith(prefix+sign+'_taper_')]
            spans=[]
            for p in chain:
                rows=stock(p,fits.get(p['name']),model)
                xs=[r[0] for r in rows]
                spans.append((min(xs),max(xs)))
            for i,p in enumerate(chain):
                h.joins[p['name']]=[tuple((a+b)/2 for a,b in zip(spans[i],spans[j]))
                                     for j in (max(i-1,0),min(i+1,len(chain)-1))]
