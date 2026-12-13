"""Short cuts for the egg-shaped house heads and the high-set bean faces."""
from math import cos, radians, sin
from hair import check_closed, split_panels, strand_tile
from finish import swatch


def sweep(study, slots, rows, tile, corner=(.65,.63), warp=None, rigid=False):
    """Join whole panels across existing part slots, with one grain per lock."""
    study.lock('panel', rows, texture=tile, corner=corner)
    if warp:
        for tri in study.parts['panel']:
            for j,(x,y,z,u,v) in enumerate(tri):
                tri[j]=(*warp(x,y,z),u,v)
    if rigid:
        study.rigid.update(slots)
    split_panels(study,'panel',slots)


def crop(study, names, bean):
    # The face stops much higher than the nape. Loft the eight corners
    # separately to leave a flat forehead and turn into the temples.
    blonde=study.species=='marisa'
    def grain(i):
        return strand_tile(study.species,i)
    # front y, half width, front z, side y, half width, front z, rear z, back y, half width, back z
    if bean:
        rings=[
            (12.18,2.54,-3.91, 10.56,3.30,-2.60,2.24, 10.20,2.28,3.21),
            (12.34,2.56,-3.98, 11.23,3.28,-2.72,2.26, 10.78,2.32,3.32),
            (12.54,2.41,-3.80, 12.10,3.07,-2.75,2.07, 11.64,2.23,3.14),
            (12.78,2.04,-3.22, 12.61,2.72,-2.30,1.87, 12.46,1.94,2.80),
            (13.08,1.54,-2.51, 13.02,2.06,-1.82,1.39, 12.99,1.43,2.11),
            (13.38,1.00,-1.63, 13.38,1.33,-1.12,.89, 13.38,.93,1.34)]
        if blonde:
            rings=rings[:4]
    else:
        rings=[
            (3.22,1.44,-1.57, 2.00,2.16,-1.08,1.05, 1.85,1.46,1.56),
            (3.33,1.45,-1.59, 2.41,2.13,-1.13,1.10, 2.25,1.47,1.61),
            (3.44,1.32,-1.47, 2.92,1.95,-1.16,1.02, 2.83,1.34,1.53),
            (3.50,1.19,-1.31, 3.45,1.56,-1.01,.89, 3.43,1.16,1.27)]
        if not blonde:
            rings.extend([(3.71,1.04,-1.17, 3.69,1.36,-.86,.78, 3.67,.99,1.15),
                          (3.86,.84,-.96, 3.84,1.07,-.66,.59, 3.82,.77,.94),
                          (3.92,.58,-.66, 3.92,.75,-.47,.43, 3.92,.53,.65)])

    def dome(x,y,z):
        a,b,c,d,e,f,g,h,i,j=rings[int(y)]
        side=1 if x>0 else -1
        if x==0:
            return (0,(a+h)/2,0)
        if z==-1: return side*b,a,c
        if z==1: return side*i,h,j
        return side*e,d,f if z<0 else g

    cap=['bean_hair_cap'] if bean else [n for n in names if n.startswith(('house_temple_','house_hair_'))]
    # Sink the blonde hairline into the brim, including the front corners.
    if blonde:
        limit=12.65 if bean else 3.421
        rings=[(min(a,limit-.045*(3-k)),b,c,min(d,limit),e,f,g,h,i,j)
               for k,(a,b,c,d,e,f,g,h,i,j) in enumerate(rings)]
        if bean:
            # Keep the crown seated inside the hat base during a stretch.
            rings.append((12.98,1.53,-2.45, 12.98,1.98,-1.68,1.32, 12.98,1.35,1.85))
    # Additional loops on the short crown retain all source panel IDs.
    while len(rings)*16<len(cap):
        rings=[r for a,b in zip(rings,rings[1:]) for r in (a,tuple((u+v)/2 for u,v in zip(a,b)))]+[rings[-1]]
    rows=[(i,0,0,1,1) for i in range(len(rings))]
    sweep(study,cap,rows,grain(8),warp=dome)

    # The house braid shortens the seventh lock. Its slots start at 1.
    if bean:
        ends=(10.97,11.76,11.46,11.10,11.56,11.81,11.13) if blonde else (11.12,11.75,11.51,11.26,11.51,11.75,11.12)
        span,root,depth,scale=.815,12.84,-3.91,1.
    else:
        ends=(2.69,3.13,2.98,2.80,3.04,3.15,2.96) if blonde else (2.73,3.13,3.01,2.89,3.01,3.13,2.73)
        span,root,depth,scale=.478,3.48,-1.54,.49
    if blonde:
        root=limit
    for i,y in enumerate(ends):
        slots=[f'bean_bang_{i}'] if bean else [n for n in names if n.startswith(f'house_bang_{i}_')]
        x=(i-3)*span
        lean=span*((-.2,-.09,-.22,.18,.11,.21,.23)[i] if blonde else (i-3)*.061)
        w=span*(.63 if i==3 else .55)
        z=depth-scale*(.16 if i==3 else .10 if i%2==0 else .045)
        h=root-y
        sweep(study,slots,[
            (y,x+lean,z,w*(.38 if blonde else .56),.125*scale),
            (y+.22*h,x+.79*lean,z-.034*scale,w*.79,.212*scale),
            (y+.56*h,x+.26*lean,z+.015*scale,w,.235*scale),
            (y+.80*h,x*.96,z+.16*scale,w*1.03,.255*scale),
            (root,x*.87,depth+.48*scale,w*.95,.24*scale)],grain(i),(.76,.57))

    # A visible short bob around the back, with lifted outer corners.
    for i in range(-2,3):
        x=i*(1.04 if bean else .643)
        h=abs(i)
        if bean:
            locks=[(9.70+.27*h,x,3.28-.14*h,.33,.19),(10.39+.16*h,x*1.03,3.22-.10*h,.55,.33),
                   (11.28,x,3.04-.08*h,.59,.36),(12.14,x*.91,2.69,.55,.32),(12.59,x*.81,2.37,.50,.31)]
        else:
            locks=[(1.81+.105*h,x,1.54-.055*h,.207,.095),(2.15+.05*h,x*1.03,1.56-.044*h,.34,.173),
                   (2.74,x*.96,1.45-.03*h,.36,.21),(3.39,x*.79,1.12,.32,.175)]
        study.lock(cap[0],locks,texture=grain(i+10),corner=(.67,.60))
    for s in (-1,1):
        for j in (-1,1):
            if bean:
                locks=[(9.99+.23*j,s*3.36,j*1.46-.26,.18,.67),
                       (10.86,s*3.25,j*1.29-.28,.36,1.21),
                       (11.96,s*2.98,j*1.23-.32,.39,1.31),
                       (12.61,s*2.51,j*1.02-.23,.29,1.07)]
            else:
                locks=[(1.93+.12*j,s*2.13,j*.62,.098,.32),
                       (2.36,s*2.06,j*.59,.215,.57),
                       (2.95,s*1.83,j*.55,.245,.66),
                       (3.42,s*1.43,j*.47,.145,.53)]
            study.lock(cap[-1],locks,texture=grain(9+j),corner=(.51,.70))
        if not bean:
            prefix='side_hair_loose_house_fit_' if blonde else f'side_hair_{s}_house_fit_'
            if blonde and s>0: continue
            slots=[n for n in names if n.startswith(prefix)]
            bottom=2.21 if blonde else 1.99
            sweep(study,slots,[(bottom,2*s,-1.51,.132,.138),(2.41,2.013*s,-1.52,.16,.176),
                               (2.81,1.89*s,-1.51,.195,.194),(3.19,1.63*s,-1.43,.22,.22),
                               (3.43,1.34*s,-1.21,.175,.175)],grain(9),rigid=True)
            if not blonde:
                slots=[n for n in names if n.startswith(f'tied_lock_{s}_house_fit_')]
                sweep(study,slots,[(1.60,1.99*s,-1.57,.121,.154),(2.18,2.01*s,-1.58,.127,.149),
                                   (2.47,1.99*s,-1.604,.143,.166),(2.77,1.898*s,-1.56,.143,.145),
                                   (2.90,1.84*s,-1.48,.128,.102)],grain(10),rigid=True)


def witch(study,bean):
    # The badge sits on the original hat band. Work relative to that band
    # and leave the front right quadrant exposed.
    def place(x,y,z):
        if bean:
            return x*2.165,13.14+(y-3.64)*2.165,-.393+(z-.196)*2.25
        return x,y,z
    def felt(rgb):
        return swatch(rgb,'velvet')

    def brim(x,y,z):
        # Keep the turned sides outside the badge. The central front
        # edge dips gently under the ribbon instead of tilting across it.
        lift=max(0,abs(x)-1.76)
        return place(x,y+lift*(.27 if bean else .16)-.088*max(0,-z/1.7),z)
    sweep(study,['brim_center','brim_sides','brim_front','brim_back'],[
        (3.365,0,.146,2.33,1.94),(3.40,0,.146,2.45,2.03),
        (3.49,0,.146,2.45,2.03),(3.56,0,.146,2.33,1.94)],
        felt((42,39,57)),(.72,.66),brim,True)

    # Bend the tip with the cross section normal to its centre line. The
    # smaller bean hat has a shorter, more tightly curled tip.
    spine=[(0,3.47,.19,1.48,1.36,0),(0,3.91,.19,1.46,1.34,0),
           (0,4.03,.19,1.40,1.29,0),(-.035,4.42,.24,1.08,1.00,0),
           (.015,4.52,.25,1.095,1.01,0),(.057,4.64,.25,1.03,.96,0),
           (.123,5.06,.29,.766,.74,9),(.29,5.34,.32,.565,.575,28),
           (.55,5.49,.34,.357,.425,58),(.86,5.52,.33,.24,.303,96),
           (1.115,5.42,.29,.192,.238,122),(1.46,5.13,.21,.079,.125,141)]
    if bean:
        spine[-3:]=[(.948,5.51,.31,.24,.324,103),(1.252,5.33,.25,.172,.23,143),
                    (1.394,5.014,.19,.087,.127,167)]
    else:
        # Broaden the shoulder and round the fold before the tip falls.
        spine[6:]=[(.084,5.00,.29,.83,.76,8),(.25,5.26,.32,.597,.593,27),
                   (.54,5.40,.34,.373,.436,61),(.89,5.40,.33,.253,.318,99),
                   (1.17,5.284,.29,.198,.25,124),(1.44,5.034,.21,.102,.145,141)]
    def bend(x,y,z):
        a,b,c,w,d,angle=spine[int(y)]
        angle=radians(angle)
        return place(a+x*w*cos(angle),b-x*w*sin(angle),c+z*d)
    sweep(study,['hat_base','hat_taper_1','hat_taper_2','hat_taper_3','hat_tip_bend','hat_tip','hat_tip_end'],
          [(i,0,0,1,1) for i in range(len(spine))],felt((51,47,66)),(.78,.74),bend,True)
    for s,label in [(-1,'left'),(1,'right')]:
        prefix='bow_'+label+'_'
        def loop(x,y,z):
            return place(-.255+s*y*(.97 if s>0 else 1),4.06-s*x+.08*y,z)
        sweep(study,[prefix+'inner',prefix+'outer'],[
            (.08,0,-1.31,.145,.112),(.40,0,-1.315,.262,.145),(.85,0,-1.29,.418,.17),
            (1.018,0,-1.27,.393,.145),(1.07,0,-1.256,.28,.08)],
            swatch((255,243,216),'fold'),(.83,.70),loop,True)
        sweep(study,[prefix+'fold'],[(.14,0,-1.432,.044,.039),(.36,0,-1.46,.071,.047),
                                     (.76,0,-1.458,.022,.026)],swatch((226,192,139),'trim'),warp=loop,rigid=True)
        sweep(study,[prefix+'tail'],[(3.52,-.23+s*.54,-1.328,.135,.062),
                                     (3.69,-.23+s*.46,-1.33,.168,.081),
                                     (4.07,-.23+s*.16,-1.294,.125,.093)],
              swatch((247,222,184),'satin'),warp=place,rigid=True)
    sweep(study,['bow_knot'],[(3.836,-.255,-1.428,.155,.11),(3.90,-.255,-1.428,.217,.176),
                              (4.25,-.255,-1.428,.217,.176),(4.304,-.255,-1.428,.155,.11)],
          swatch((249,240,222),'trim'),(.84,.6),place,True)


def ribbon(study,names,bean):
    # Build the wings in house units around the two existing outer plates.
    # Their fronts stay clear for the badge. The bean bow flares up higher.
    def place(x,y,z):
        if bean:
            return x*2.16,13.24+(y-3.80)*2.16,2.92+(z-1.68)*3.44
        return x,y,z
    red=swatch((207,35,57),'fold')
    ivory=swatch((255,242,218),'trim')
    for s in (-1,1):
        def wing(x,y,z):
            return place(s*y,3.73-s*x+(.174 if bean else .127)*y,z)
        sweep(study,[f'bow_inner_{s}',f'bow_middle_{s}'],[
            (.09,0,1.679,.16,.118),(.37,0,1.673,.307,.19),
            (.94,0,1.695,.548,.176),(1.10,0,1.72,.597,.15),
            (1.59,0,1.737,.708,.153),(1.886,0,1.737,.648,.15)],
            red,(.80,.53),wing,True)
        for k,face in enumerate((1.507,1.854)):
            sweep(study,[f'bow_fold_{k}_{s}'],[
                (.15,0,face,.023,.045),(.48,0,face,.089,.053),(.99,0,face,.025,.039)],
                swatch((164,22,42),'fold'),warp=wing,rigid=True)
        # A continuous turned edge with a scalloped white underlay.
        mid=4.04 if bean else 3.96
        def edge(x,y,z):
            return place(s*1.869+x+s*.067*y,mid+y,z)
        sweep(study,[f'bow_hem_{s}'],[(-.665,0,1.685,.047,.118),(-.542,0,1.685,.068,.168),
                                      (.585,0,1.685,.068,.168),(.69,0,1.685,.05,.103)],
              ivory,warp=edge,rigid=True)
        sweep(study,[f'bow_edge_{s}'],[(-.66,s*.081,1.69,.053,.118),
                                        (.683,s*.081,1.69,.053,.145)],red,warp=edge,rigid=True)
        for j in range(4):
            y=(j-1.5)*.344
            sweep(study,[f'bow_frill_{j}_{s}'],[
                (y-.171,s*.134,1.685,.046,.107),(y-.104,s*.159,1.69,.083,.13),
                (y+.086,s*.159,1.69,.083,.13),(y+.166,s*.128,1.69,.05,.11)],
                ivory,warp=edge,rigid=True)
        for k,sign in [('top',1),('bottom',-1)]:
            y=sign*.665
            sweep(study,[f'bow_frill_{k}_{s}'],[(y-.052,-s*.029,1.699,.165,.116),
                                                (y+.052,-s*.029,1.699,.158,.113)],
                  ivory,warp=edge,rigid=True)
        def tail(x,y,z):
            # Clear the rounded nape before folding back towards the knot.
            return place(x,y,z+(.142 if bean else 0)*min(1,(3.78-y)/.74))
        slots=[n for n in names if any(n.split('_house_fit_')[0]==f'bow_tail_{k}_{s}'
                                      for k in ('top','mid','end','hem'))]
        sweep(study,slots,[(2.44,s*.836,1.855,.186,.056),(2.56,s*.816,1.823,.241,.062),
                           (2.83,s*.701,1.78,.212,.078),(3.13,s*.49,1.69,.183,.081),
                           (3.43,s*.328,1.64,.18,.135),(3.75,s*.147,1.661,.134,.136)],
              swatch((211,34,54),'cuff'),warp=tail,rigid=True)
    def knot(x,y,z):
        # Deepen only the hidden face against the short house crown.
        if not bean:
            z-=1.28*max(0,1.68-z)
        return place(x,y,z)
    sweep(study,['bow_knot','bow_knot_fold'],[(3.456,0,1.676,.168,.164),(3.53,0,1.676,.245,.241),
                                             (3.96,0,1.676,.245,.241),(4.026,0,1.676,.184,.177)],
          swatch((223,44,65),'fold'),warp=knot,rigid=True)


def dress(study,model):
    bean=study.form.endswith('_bean')
    names=[p['name'] for p in model['parts']]
    crop(study,names,bean)
    if study.species=='marisa':
        witch(study,bean)
    else:
        ribbon(study,names,bean)
    check_closed(study)
