"""A padded kotatsu quilt draped around the original seated opening."""
from PIL import Image
from hair import split_panels
from finish import panel

BOARD=('hat_taper_1','hat_taper_2','brim_center')
FIXED=(*BOARD,'brim_front','hat_base')


def fabric(name):
    if name=='hat_taper_1': return (166,94,51),'walnut'
    if name in BOARD: return (97,49,35),'rail'
    return (158,42,35),'binding' if name=='hat_base' else 'sash'


def tile(base,style):
    image=Image.new('RGBA',(16,16))
    for y in range(16):
        for x in range(16):
            edge=min(y,15-y)
            if style=='walnut':
                grain=(y+(x//5 if y<6 else (15-x)//6))%6
                level=(4,1,-6,-3,3,4)[grain]
                if x in (1,14) or y in (1,14): level=23
                if min(x,15-x,edge)==0: level=-16
            elif style=='rail':
                level=18 if y<3 else -11 if y>=11 else 0
            elif style=='sash':
                level=13 if x%4<2 else -2
                if edge in (2,3): level+=10
                if edge in (1,5): level-=12
            else:
                level=-20 if edge<2 else 14 if edge==3 else 0
                if y==10 and x%3!=2: level=36
            image.putpixel((x,y),tuple(c+level for c in base)+(255,))
    return image


def bolster(name,rows):
    if name=='brim_center': return rows
    if name in BOARD:
        return panel(rows,.49,.996,.85)
    # Fold the red padding under the board on all four sides.
    return panel(rows,.86,.965,.92)


def weave(h,model):
    # The original front face carries the badge. The new fabric turns under
    # that face at the lip, leaving the badge and the opening in place.
    slots=[p['name'] for p in model['parts'] if p['name'].startswith(('brim_','bow_','hat_'))
           and p['name'] not in FIXED]
    h.rigid.update(slots)
    i=h.tiles
    h.tiles+=1
    u,v=i%16*16,i//16*16
    # A small eight-petal flower in a woven border. The larger red fields
    # are quieter, with only two bands of alternating warp and weft.
    for y in range(16):
        for x in range(16):
            g=(12 if x%8<3 else -4)+(9 if y%7<3 else -3)
            color=(161+g,45+g,37+g)
            if y==7: color=(104,33,32)
            if y in (8,14): color=(225,155,78)
            if 9<=y<=13:
                a,b=abs(x%8-4),abs(y-11)
                color=(118,31,36)
                if (a,b) in ((1,1),(2,0),(0,2)): color=(255,227,174)
                if a+b==0: color=(238,164,74)
            if y==15: color=(250,217,163)
            h.strip.putpixel((u+x,v+y),(*color,255))

    # Width and height of each fabric panel vary together. The front sits
    # above the eyes, the bottom curves down near the cheeks and pools behind.
    corners=[(-8.65,-7.06,7.22,4),(8.65,-7.06,7.22,1),
             (9.07,-6.55,6.79,1),(9.07,-3.72,5.72,1),
             (9.07,-2.42,3.24,1),(9.07,-1.09,.64,2),(9.07,7.43,.32,1),(8.48,7.96,.32,4),
             (-8.48,7.96,.32,1),(-9.07,7.43,.32,2),(-9.07,-1.09,.64,1),
             (-9.07,-2.42,3.24,1),(-9.07,-3.72,5.72,1),(-9.07,-6.55,6.79,1)]
    sections=[]
    for k,(x,z,y,count) in enumerate(corners):
        X,Z,Y,_=corners[(k+1)%len(corners)]
        for j in range(count):
            for t in (0,.24,.5,.76):
                r=(j+t)/count
                a,b=x+(X-x)*r,z+(Z-z)*r
                puff=4*t*(1-t)
                bottom=y+(Y-y)*r-.15*puff
                if k==0: bottom+=.40*(1-(a/8.65)**2)
                # Keep the flower band legible as it turns up at the opening.
                bias=.68*max(0,1-abs(b+2.42)/2.42)
                front=b < -7.05
                # Tuck the border into the front sash below the lowest
                # point of a worn badge. Leave a broad flat mounting area.
                lip=1.09 if front else 1.45+bias
                def p(height,offset):
                    return (a*(1+offset/9),height,.45+(b-.45)*(1+offset/7.5))
                sections.append((t,[
                    p(bottom+.20,-.51),p(bottom,-.22),p(bottom,.31+.13*puff),
                    p(bottom+.21,.50+.16*puff),p(bottom+.43,.49+.18*puff),
                    p(bottom+lip,.43+.19*puff),p(bottom+lip+.18,.12 if front else .37+.18*puff),
                    p((bottom+12.5)/2,.1 if front else .21+.24*puff),p(10.36,.08+.1*puff),
                    p(10.94,.13),p(11.03,-.58)]))

    def vertex(p,s,t):
        return (*p,(u+.5+s)/256,(192+v+.5+t)/256)

    for k,(t,left) in enumerate(sections):
        end,right=sections[(k+1)%len(sections)]
        for j,(lo,hi) in enumerate([(7,7),(14,14),(15,15),(14,14),(13,9),(8,8),
                                    (7,4),(4,1),(1,0),(0,0),(7,7)]):
            n=(j+1)%len(left)
            a,b=15*t,15*(end or 1)
            A,B=vertex(left[j],a,lo),vertex(left[n],a,hi)
            C,D=vertex(right[n],b,hi),vertex(right[j],b,lo)
            h.parts['quilt'].extend(([A,B,C],[A,C,D]))
    split_panels(h,'quilt',slots)
