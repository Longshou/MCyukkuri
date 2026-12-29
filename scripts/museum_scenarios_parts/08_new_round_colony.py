# ====================================================================================================== new since the last round (not yet played)
NEW = '待验证：新场景，尚未在游戏里实测。'
HARSH = 15                     # Low friendliness; fear and recognition remain separate.


# ---- injuries and remains (open ground: nothing to eat, nothing to hide behind)
add('body_mold', 'body', '油霉1／3／6／8级与去霉药', '油霉1／3／6／8级与去霉药',
    '四只灵梦的油霉一只比一只重，身上的灰绿菌落也一只比一只多；最轻的认得油霉，惊叫后发抖，另一只第一次遇到，只摇身喊痒。先绕一圈看侧面和背面，再用去霉药右键它们，看菌落缩小。'
    '最重的一只约 20 秒后自己进入濒死。',
    '立即看外观；终末约 20 秒后濒死', [
        *[yk('reimu', -6 + 4 * i, 0, f'mold{i}', lead=i == 0, label=f'油霉{level}',
             uuid=uid('body_mold', f'mold{i}'), skills={'mold_lore': 2} if i == 0 else None,
             extra='YukkuriSkills:{Assessed:["mold_lore"]}' if i == 1 else '', **pair_ready())
          for i, level in enumerate((1, 3, 6, 8))],
        *[set_status(f'mold{i}', 'health.mold', level) for i, level in enumerate((1, 3, 6, 8))]],
    give=['mcyukkuri:mold_remover 8'], env=DAY, vantage=(0, 10),
    reads=[(f'读油霉{level}', f'yukkuri status {sel(f"mold{i}")} raw') for i, level in enumerate((1, 3, 6, 8))])

add('airborne', 'body', '抛起时普通油惊叫，飞行种不叫', '抛起时普通油惊叫，飞行种不叫',
    '右侧灵梦对照高抛与小跳，左侧蕾米莉亚和弗兰同样高抛；石墙隔开视线，避免捕食威胁打断普通组。普通高抛只感叹一次，小跳与两种原生会飞捕食种不说飞起感叹；'
    '落地后仍按普通规则活动',
    '生成后约 2–6 秒', [
        box(-10, -1, -4, 12, -1, 4, 'minecraft:hay_block'),
        box(1,0,-28,1,5,28,'minecraft:stone'),
        yk('reimu', -7, 0, 'high', label='普通·高抛', lead=True, **pair_ready()),
        yk('reimu', -3, 0, 'low', label='普通·小跳', **pair_ready()),
        yk('remilia', 5, 0, 'native_remilia', label='原生飞行·蕾米莉亚', **pair_ready()),
        yk('flandre', 10, 0, 'native_flandre', label='原生飞行·弗兰', **pair_ready())],
    late=[f'data modify entity {sel("high")} Motion set value [0.0d,0.9d,0.0d]',
          f'data modify entity {sel("low")} Motion set value [0.0d,0.25d,0.0d]',
          *[f'data modify entity {sel(name)} Motion set value [0.0d,0.9d,0.0d]' for name in ('native_remilia', 'native_flandre')]],
    env=DAY, vantage=(0, 14), note=NEW,
    reads=[(label, f'yukkuri status {sel(name)} raw') for name,label in
           (('high','读普通高抛'),('low','读普通小跳'),('native_remilia','读蕾米莉亚'),('native_flandre','读弗兰'))])

add('house_health', 'body', '家油赤油、子油、成体有多脆', '家油赤油、子油、成体有多脆',
    '三只家油分别是赤油、子油和成体，旁边是一只普通的成体灵梦。空手打家油，看越小的越经不起打；家油挨打不显示伤口，但会真的掉血、死亡并留下遗体，用望远镜可以看血量。',
    '你来动手', [
        yk('house_reimu', -6, 0, 'house_baby', stage='baby', label='家油赤油', **pair_ready()),
        yk('house_reimu', -2, 0, 'house_child', stage='child', label='家油子油', **pair_ready()),
        yk('house_reimu', 2, 0, 'house_adult', label='家油成体', lead=True, **pair_ready()),
        yk('reimu', 6, 0, 'ordinary', label='普通成体', **pair_ready())],
    env=DAY, vantage=(0, 10), note=NEW, give=['minecraft:spyglass'],
    reads=[(title, f'yukkuri status {sel(name)}') for title, name in (
        ('读家油赤油', 'house_baby'), ('读家油子油', 'house_child'), ('读家油成体', 'house_adult'), ('读普通成体', 'ordinary'))],
    smoke=dict(ticks=600, expect=[], forbid=[r'\[body\][^\n]* invariant']))

_parts = (('头顶','top'),('正面','front'),('背面','back'),('侧面','side'),('底面','bottom'))
_wound_shapes = (('scratch','scratch','擦伤'),('tear','tear','刀割'),('dent','dent','钝击'),
                 ('puncture','tear','窄刺'),('thorn','scratch','细刺'),('impale','tear','尖锥'),
                 ('bite','tear','啃咬'),('blast','tear','爆裂'))
_wound_materials=[]
for i,(shape,kind,label) in enumerate(_wound_shapes):
    name=f'shape{i}'
    _wound_materials += [yk('reimu',-14+4*i,0,name,label=label+'1/2/3',nutrition=60,energy=95,lead=i==0,also=('wound_shapes',)),
        set_status(name,'marks.scars',0),
        *[set_status(name,'health.wound_at',f'{part}:{kind}:{grade}:{shape}')
          for part,grade in (('front',1),('side',2),('back',3))]]
for i,(species,extra,label) in enumerate((('reimu',{'congenital':'BEAN_BODY'},'豆形'),
        ('reimu',{'congenital':'SPARSE_HAIR'},'先天稀发'),('reimu',{'form':'WASA_REIMU'},'多毛后发'),
        ('marisa',{'aquatic':True},'水生与大帽'))):
    name=f'hair{i}'
    _wound_materials += [yk(species,-9+6*i,8,name,label=label,nutrition=60,energy=95,**extra),
        set_status(name,'marks.scars',0),set_status(name,'health.wound_at','top:dent:2:dent'),
        set_status(name,'health.wound_at','back:tear:3:bite')]
_wound_materials += [*[yk('reimu',-8+4*i,-8,f'part{i}',yaw=0,label=label,**pair_ready()) for i,(label,_) in enumerate(_parts)],
    *[set_status(f'part{i}','marks.scars',0) for i in range(5)],
    *[set_status(f'part{i}','health.wound_at',f'{part}:scratch:2:thorn') for i,(_,part) in enumerate(_parts)]]
add('wound_materials','body','伤口外观：八伤型、五部位与发面','伤口外观：八伤型、五部位与发面',
    '近处一排五只被细刺扎在头顶、正面、背面、侧面和底面；中间一排八只，每只一种伤，正面最轻、侧面重一些、背面最重；最远一排是豆形、先天稀发、多毛和水生大帽，用来对照。'
    '绕着看皮面、发面和断发边。用橙汁合上伤口后看原处留下的疤，再用面粉糊去掉。背面的大裂口会一直漏血，要尽快治。',
    '先看后背三级，再看侧面与正面；可清场重开',_wound_materials,env=DAY,vantage=(0,15),
    give=['mcyukkuri:orange_juice 16','mcyukkuri:flour_paste 16','minecraft:spyglass'],
    reads=[('读八类伤型与锚点',f'execute as {sel_all("wound_shapes")} run yukkuri status @s raw')]
        + [(f'读{label}伤口',f'yukkuri status {sel(f"part{i}")} raw') for i,(label,_) in enumerate(_parts)]
        + [(f'读{label}',f'yukkuri status {sel(f"hair{i}")} raw') for i,label in enumerate(('豆形','先天稀发','多毛后发','水生大帽'))])
_thermal=[]
for i,(scope,grade) in enumerate((('sole',1),('sole',2),('sole',3),('whole',1),('whole',2),('whole',3))):
    name=f'thermal{i}'
    _thermal += [yk('reimu',-15+6*i,0,name,label=('足部' if scope=='sole' else '全身')+str(grade),nutrition=60,energy=95,lead=i==0),
        set_status(name,'marks.scars',0),set_status(name,'health.wound_at',f'{"bottom" if scope=="sole" else "front"}:scorch:{grade}:{scope}')]
for i,scope in enumerate(('sole','whole')):
    name=f'house_heat{i}'
    _thermal += [yk('house_reimu',-6+6*i,8,name,label='家油'+('足部' if i==0 else '全身'),nutrition=60,energy=95),
        set_status(name,'health.wound_at',f'{"bottom" if scope=="sole" else "front"}:scorch:1:{scope}')]
_thermal += [yk('reimu',6,8,'thermal_control',label='健康对照',nutrition=60,energy=95)]
add('thermal_body','body','烧伤外观：足底与全身1–3级','烧伤外观：足底与全身1–3级',
    '前排是脚底烧伤（轻、中、重）和全身烧伤（轻、中、重），后排是家油的两种烧伤和一只健康的。全身烧伤的只是横向干瘦，头发五官一起变；脚底烧伤的只伤脚底。'
    '用橙汁看它们恢复，原处会留疤。',
    '一进来就能看',_thermal,env=DAY,vantage=(0,15),
    give=['mcyukkuri:orange_juice 12','mcyukkuri:flour_paste 12'],
    reads=[(f'读热损{i+1}',f'yukkuri status {sel(f"thermal{i}")} raw') for i in range(6)]
        + [('读家油足烧',f'yukkuri status {sel("house_heat0")} raw'),('读家油全身',f'yukkuri status {sel("house_heat1")} raw')])

_source_cases=(('cut',-12,0,'木剑刀割'),('blunt',-6,0,'空手钝击'),('arrow',0,0,'箭与三叉戟'),
               ('thorn',6,0,'仙人掌细刺'),('cone',12,0,'滴水石尖锥'),('blast',-12,10,'真实爆炸'),
               ('heat',-6,10,'火烧与热地板'),('friction',0,10,'真实滚拖摩擦'))
add('wound_sources','body','用真实武器和环境造成伤','用真实武器和环境造成伤',
    '目标从健康无伤开始，玩家用有限工具真实命中，读实际扣血、wound_sites/anchors的shape与伤级；弓箭和三叉戟用真实投射物，仙人掌/石笋按实际接触，爆炸用TNT。左后玻璃围区有饥饿捕食种和猎物，普通AI自行追咬，观察bite。热地板只足烧，着火整体焦枯；滚拖从互动轮盘（互动键）的「滚动」「放倒」操作。一次MC命中不虚构逐齿逐刺落点',
    '先看左后追咬，再逐类手动操作。针和钩贴在各自刺出的伤口。扎针后走开超过 5 格等 20 秒再回来，看针仍在原处。双手空着右键个体拔针，听脱针声并看生存模式的原针从伤处落下，创造模式可在物品栏找到原针。在台上再点一次松绑。离开固定台使用吊钩需要顶板。剪发和剪饰物看头部掉落并听剪声。清场恢复地形与实体。',[
        *[yk('reimu',dx,dz,name,label=label,nutrition=90,energy=95,lead=i==0) for i,(name,dx,dz,label) in enumerate(_source_cases)],
        box(10,-1,7,20,5,17,'minecraft:glass','hollow'),
        yk('reimu',15,11,'bite_target',label='真实追咬猎物',nutrition=70,energy=95,uuid=uid('wound_sources','bite_target'))],
    late=[yk('remilia',15,15,'bite_hunter',label='饥饿捕食种',nutrition=10,energy=95)],
    env=DAY,vantage=(3,14),give=['minecraft:wooden_sword','minecraft:stick','minecraft:bow','minecraft:arrow 16',
        'minecraft:trident','minecraft:sand 4','minecraft:cactus 4','minecraft:pointed_dripstone 4','minecraft:tnt 2','minecraft:redstone_torch 2',
        'minecraft:flint_and_steel','minecraft:magma_block 4','mcyukkuri:orange_juice 12',
        'mcyukkuri:pin_tool','mcyukkuri:hanging_hook','minecraft:shears','mcyukkuri:iron_enclosure','mcyukkuri:care_awl',
        'mcyukkuri:restraint_frame','mcyukkuri:yukkuri_carrier'],
    reads=[(f'读{label}',f'yukkuri status {sel(name)} raw') for name,_,_,label in _source_cases]
        + [('读真实咬伤',f'yukkuri status {sel("bite_target")} raw'),('读捕食交接',f'yukkuri status {sel("bite_hunter")} raw')])

_punishment_scene = 'punishment'
_punishment_targets = (('a3_freeze', 0, '胆小·僵住', 30, 57, 49),
                       ('a3_plead', 2, '惊慌·哭求', 25, 30, 83),
                       ('a3_defy', -2, '胆大·顶嘴', 80, 68, 0))
_punishment_press = [
    f'damage {sel(name)} 1 minecraft:player_attack by @s'
    for name, *_ in _punishment_targets
]
_punishment_click = json.dumps({'text': '[各打一下／再次施罚]', 'color': 'gold',
                               'clickEvent': {'action': 'run_command', 'value': '/function mcylab:extra/punishment_hit'}},
                              ensure_ascii=False)
add(_punishment_scene, 'body', '制裁反馈：顶嘴、僵住、哭求', '制裁反馈：顶嘴、僵住、哭求',
    '向前走上中央石台，点击聊天里的“各打一下／再次施罚”，或走到各格前亲手用锥子。三只同受一击：胆大的回嘴、惊慌的哭求、胆小的先想逃，发现四面围住逃不掉缩成一团，第二下僵住（胆大的越挨越不容易被吓僵，第二下仍回嘴）；后排隔一层玻璃的三只缩脸、僵住或转向亲属，隔两层的对照看不见。',
    '等约两秒后再点同一按钮，看胆大的个体对同一玩家仍顶嘴、胆小的改为求饶；清场重开才重置关系', [
        box(-3, 0, -2, 3, 0, -2, 'minecraft:glass'),
        block(0, 1, -2, 'minecraft:glass'),
        box(-3, 0, -1, 3, 1, -1, 'minecraft:glass'),
        block(0, 2, -1, 'minecraft:polished_andesite_slab[type=bottom]'),
        *[box(x, 0, 0, x, 0, 4, 'minecraft:polished_andesite') for x in (-3, -1, 1, 3)],
        *[box(x, 1, 0, x, 1, 4, 'minecraft:glass') for x in (-3, -1, 1, 3)],
        *[box(x, 0, z, x, 1, z, 'minecraft:glass_pane[east=true,west=true]') for x in (-2, 0, 2) for z in (1, 3)],
        box(0, 0, 5, 0, 1, 5, 'minecraft:glass'),
        *[yk('reimu', x, 0, name, label=label, boldness=bold, self_control=control, friendliness=15 if x == -2 else 65,
             kin=kin_of(Mother=uid(_punishment_scene, 'a3_kin')) if x == -2 else '',
             lead=x == 0, uuid=uid(_punishment_scene, name))
          for name, x, label, bold, control, _ in _punishment_targets],
        *own('a3_plead'),
        yk('reimu', 2, 2, 'a3_shrink', label='旁观·缩脸', boldness=25, self_control=30, uuid=uid(_punishment_scene, 'a3_shrink')),
        yk('reimu', 0, 2, 'a3_still', label='旁观·噤声', boldness=45, self_control=80, uuid=uid(_punishment_scene, 'a3_still')),
        yk('reimu', -2, 2, 'a3_kin', label='旁观·看向孩子', boldness=30, attachment=80, uuid=uid(_punishment_scene, 'a3_kin')),
        yk('reimu', 0, 4, 'a3_screened', label='两层玻璃·对照', uuid=uid(_punishment_scene, 'a3_screened')),
        *[set_status(name, 'mood.unease', unease) for name, _, _, _, _, unease in _punishment_targets],
        set_status('a3_plead', 'health.health', 8),
        f'tellraw @s {_punishment_click}'],
    env=DAY, vantage=(0, -2, 0, 38), give=['mcyukkuri:care_awl', 'mcyukkuri:orange_juice 3'],
    reads=[(label, f'yukkuri status {sel(name)} raw') for name, _, label, *_ in _punishment_targets]
          + [('读哭求宠物的服从养成值', f'data get entity {sel("a3_plead")} YukkuriPet.Obedience')])

_leak_subjects = ('v0', 'v1', 'v2', 'v3', 'v4')
_leak_actors = [rf'uuid={_uuid_text("wound_leak", name)} [^\n]*' for name in (*_leak_subjects, 'healthy_grazer')]
add('wound_leak', 'body', '伤口漏馅，橙汁止漏', '伤口漏馅，橙汁止漏',
    '绕到「二级背部刺伤」侧后方看馅粒往外掉、泪眼和喊痛。橙汁能合上伤口、补血止漏。旁边还有轻伤、大裂口、多处大裂口和快没血、露出中枢的几只对照；左边没伤的灵梦照常吃草',
    '先等 10 秒看漏馅，再用橙汁；再等 10 秒确认不漏了', [
        *[yk('reimu', -8 + 4 * i, 0, name, yaw=180, lead=i == 1, label=label, nutrition=60, energy=95,
             uuid=uid('wound_leak', name)) for i, (name, label) in
          enumerate(zip(_leak_subjects, ('轻伤', '二级背部刺伤', '三级大伤口', '多处大伤口', '低血露核')))],
        *[set_status(f'v{i}', 'marks.scars', 0) for i in range(5)],
        *[set_status(f'v{i}', 'health.wound_at', f'front:tear:{min(3, i + 1)}') for i in (0, 2, 3, 4)],
        set_status('v1', 'health.wound_at', 'back:tear:2:puncture'),
        set_status('v3', 'health.wound_at', 'back:tear:3'), set_status('v4','health.health',3),
        block(12, -1, 7, 'minecraft:grass_block'), block(12, 0, 7, 'minecraft:short_grass'),
        yk('reimu', 11, 7, 'healthy_grazer', label='无伤吃草', nutrition=75, picky=0, uuid=uid('wound_leak', 'healthy_grazer'))],
    give=['mcyukkuri:flour_paste 5', 'mcyukkuri:orange_juice 5'], note=NEW, env=DAY, vantage=(0, 10),
    reads=[('读二级裂口', f'yukkuri status {sel("v1")}'), ('读三级裂口', f'yukkuri status {sel("v2")}'),
           ('读多处裂口', f'yukkuri status {sel("v3")}'), ('读漏馅露核',f'yukkuri status {sel("v4")} raw')],
    smoke=dict(ticks=480, commands=[
        *[(270, f'yukkuri scenario care_click {sel(name)} orange_juice') for name in ('v1', 'v4')],
        *[(460, f'execute if entity @e[tag={tag(name)},nbt={{Health:10.0f}},distance=..48] run say MCY_LEAK_FULL_HEALTH_{name}')
          for name in ('v1', 'v4', 'healthy_grazer')],
    ], expect=[
        rf'\[body\][^\n]*{_leak_actors[1]} wound leak outlets=1 health=10\.0 -> 9\.5 loss=0\.5',
        rf'\[speech\][^\n]*{_leak_actors[1]} line event=wounded ',
        rf'\[body\][^\n]*{_leak_actors[2]} wound leak outlets=1 health=9\.0 -> 8\.0 loss=1\.0',
        rf'\[body\][^\n]*{_leak_actors[3]} wound leak outlets=2 health=10\.0 -> 9\.0 loss=1\.0',
        rf'\[body\][^\n]*{_leak_actors[4]} wound leak outlets=1 health=3\.0 -> 2\.0 loss=1\.0',
        *[rf'\[body\][^\n]*{_leak_actors[i]} orange juice cleared 1 wound\(s\)' for i in (1, 4)],
        rf'\[meal\][^\n]*{_leak_actors[5]} swallowed item=minecraft:short_grass count=1 nutrition=75\.0 -> 95\.0',
        *[f'MCY_LEAK_FULL_HEALTH_{name}' for name in ('v1', 'v4', 'healthy_grazer')],
    ], forbid=[rf'\[body\][^\n]*{_leak_actors[i]} wound leak ' for i in (0, 5)]))

add('treatment_severe', 'body', '重伤不自愈，橙汁治好留疤', '重伤不自愈，橙汁治好留疤',
    '六只重伤的：四种重伤、一只旧包扎的裂伤、一只烤坏了脚的。放着不管，40 秒后重伤还在，旧包扎的仍漏血。逐只右键橙汁：一剂就合上伤口、补满血，原处留疤，脚也恢复。'
    '面粉糊只去疤',
    '先看 40 秒，再逐只用橙汁', [
        *[yk('reimu', -10 + 4 * i, 0, f'v{i}', label=label, lead=i == 0, also=(f'treatment_pair{i // 2}',), **pair_ready(),
             extra='YukkuriBody:{Bandage:1200}' if i == 4 else '')
          for i, label in enumerate(('裂伤3·低血', '凹伤3·满血', '擦伤3·低血', '烧伤3·满血', '旧包扎', '烤足'))],
        *[set_status(f'v{i}', 'marks.scars', 0) for i in range(6)],
        *[set_status(f'v{i}', 'health.wound_at', f'side:{kind}:3')
          for i, kind in enumerate(('tear', 'dent', 'scratch', 'scorch', 'tear'))],
        set_status('v0', 'health.health', 6), set_status('v2', 'health.health', 6),
        set_status('v5', 'health.wound_at', 'bottom:scorch:3')],
    env=DAY, give=['mcyukkuri:flour_paste 6', 'mcyukkuri:orange_juice 8'],
    vantage=(0, 12), reads=[(f'读{label}', f'execute as {sel_all(f"treatment_pair{i}")} run yukkuri status @s raw')
                           for i, label in enumerate(('裂伤与凹伤', '擦伤与烧伤', '旧包扎与烤足'))]
                          + [('读旧包扎值', f'data get entity {sel("v4")} YukkuriBody.Bandage')])

add('treatment_scars', 'body', '伤口自愈留疤，面粉糊去疤', '伤口自愈留疤，面粉糊去疤',
    '前排五只，从右到左数：前两只都有旧疤和重伤。最右先用面粉糊，只去疤，伤还在；它旁边先用橙汁，伤好了、旧疤还在，重伤处多一道新疤，再交换用药。第三只的裂伤好了可能留疤；'
    '第四只健康，两种药都没用；第五只有油霉和轻伤，橙汁治伤，油霉不变。后排是干净的、脏的、有疤的，和一只轻裂伤：吃饱穿暖时伤口自己合上，可能留疤。',
    '你来用药；自然愈合约 40 秒。创造模式不耗物品', [
        yk('reimu', -6, 0, 'paste_first', label='先去疤', lead=True, nutrition=60, energy=100),
        yk('reimu', -2, 0, 'orange_first', label='先治伤', nutrition=60, energy=100),
        *[command for name in ('paste_first', 'orange_first') for command in (
            set_status(name, 'marks.scars', 0), set_status(name, 'marks.scars', 1), set_status(name, 'health.wound_at', 'side:dent:3'),
            set_status(name, 'health.health', 6))],
        yk('reimu', 2, 0, 'healing', label='伤后留疤', **pair_ready()),
        set_status('healing', 'marks.scars', 0), set_status('healing', 'health.wound_at', 'front:tear:2'),
        yk('reimu', 6, 0, 'healthy', label='无伤无疤', **pair_ready()),
        set_status('healthy', 'marks.scars', 0),
        yk('reimu', 10, 0, 'moldy', label='油霉对照', **pair_ready()),
        set_status('moldy', 'health.mold', 2), set_status('moldy', 'health.wound_at', 'side:dent:1'),
        yk('reimu', -6, 6, 'clean', label='干净'), yk('reimu', -2, 6, 'dirty', label='脏污'), yk('reimu', 2, 6, 'scarred', label='疤痕'),
        yk('reimu', 6, 6, 'light_tear', label='一级裂伤', **pair_ready()),
        *[set_status(name, 'marks.scars', 0) for name in ('clean', 'dirty', 'scarred', 'light_tear')],
        set_status('dirty', 'marks.dirt', 3), set_status('scarred', 'marks.scars', 1), set_status('light_tear', 'health.wound_at', 'front:tear:1')],
    env=DAY, give=['mcyukkuri:flour_paste 8', 'mcyukkuri:orange_juice 8'], vantage=(0, 14),
    reads=[(caption, f'yukkuri status {sel(name)} raw') for caption, name in (
        ('读先去疤', 'paste_first'), ('读先治伤', 'orange_first'), ('读伤后留疤', 'healing'), ('读无效对照', 'healthy'), ('读油霉对照', 'moldy'),
        ('读一级伤留疤', 'light_tear'), ('读预置疤痕', 'scarred'))])

add('treatment_care', 'body', '照料员用橙汁、面粉糊治伤', '照料员用橙汁、面粉糊治伤',
    '街上一只居民把重伤的流浪油圈在街边的矮围栏里，自己蹲在旁边照料。看它手持橙汁停一下、挥手喂下，伤口合上、血回来、留下疤；再换面粉糊，把疤去掉。'
    '它举着药时轻击伤者会打断，那份药不会白费',
    '约 10–40 秒', [
        # A two-cell fence pen holds the wounded stray and its carer together: a street resident never follows a patient past the two-block care reach.
        box(-1, 0, -1, 2, 0, -1, 'minecraft:oak_fence'), box(-1, 0, 2, 2, 0, 2, 'minecraft:oak_fence'),
        box(-1, 0, -1, -1, 0, 2, 'minecraft:oak_fence'), box(2, 0, -1, 2, 0, 2, 'minecraft:oak_fence'),
        street_trial('treatment_care', 'reimu', 0, 0, 'patient', label='伤者', lead=True, **pair_ready()),
        set_status('patient', 'health.wound_at', 'front:tear:3'),
        set_status('patient', 'health.health', 6),
        set_status('patient', 'marks.scars', 0), set_status('patient', 'marks.scars', 1),
        human('caretaker_brother', 1, 1, 'carer', 0, label='照料员')],
    env=DAY, vantage=(0, 10), reads=[('读伤者', f'yukkuri status {sel("patient")} raw'),
                                    ('读医疗余量', f'data get entity {sel("carer")} Medicine')])

add('core_exposed', 'body', '深伤露出中枢，瞄准才打中', '深伤露出中枢，瞄准才打中',
    '前排从右到左是：快没血又多处深伤、后脑勺深伤、满血但炸开、快没血的小伤、快没血但皮面完整、被窄刺扎、被尖锥扎、烧伤；后排一只头顶深伤。只有快没血又有大缺口的才露出里面的中枢。'
    '绕到后脑勺和头顶看，再动手试：打中缺口就是打中中枢，打在别处只受普通伤；橙汁合上伤口并留疤',
    '先绕一圈看，再动手', [
        yk('reimu', -14, 0, 'exposed', label='低血多处深伤', lead=True, **pair_ready()),
        set_status('exposed', 'health.wound_at', 'front:dent:3'), set_status('exposed', 'health.health', 3),
        set_status('exposed', 'health.wound_at', 'back:dent:3'),
        yk('marisa', -10, 0, 'struck', label='厚后发·绕背瞄准', **pair_ready()),
        set_status('struck', 'health.wound_at', 'back:dent:3'), set_status('struck', 'health.health', 3),
        yk('reimu', -6, 0, 'deep_full', label='满血爆裂·不露核', **pair_ready()),
        set_status('deep_full', 'health.wound_at', 'front:tear:3:blast'),
        yk('reimu', -2, 0, 'small', label='低血小裂口', **pair_ready()),
        set_status('small', 'health.wound_at', 'front:tear:2'), set_status('small', 'health.health', 3),
        yk('reimu', 2, 0, 'closed', label='低血完整皮面', **pair_ready()), set_status('closed', 'health.health', 3),
        *[command for name,dx,kind,shape,label in (('pointed',6,'tear','puncture','低血窄刺'),
                ('cone',10,'tear','impale','低血尖锥'),('burnt',14,'scorch','whole','低血烧伤'))
          for command in (yk('reimu',dx,0,name,label=label,**pair_ready()),
              set_status(name,'health.wound_at',f'front:{kind}:3:{shape}'),set_status(name,'health.health',3))],
        yk('reimu',0,7,'hairline',label='头顶深伤',**pair_ready()),
        set_status('hairline','health.wound_at','top:dent:3'),set_status('hairline','health.health',3)],
    give=['mcyukkuri:orange_juice 12','mcyukkuri:flour_paste 12'], note=NEW, vantage=(0, 16),
    reads=[(caption, f'yukkuri status {sel(name)} raw') for caption, name in (
        ('读中枢外露', 'exposed'), ('读厚后发', 'struck'), ('读满血深伤', 'deep_full'), ('读小裂口', 'small'), ('读完整皮面', 'closed'),
        ('读窄刺', 'pointed'), ('读尖锥', 'cone'), ('读烧伤', 'burnt'), ('读头顶深伤', 'hairline'))])

add('magma_sole', 'body', '踩岩浆块烫脚，跳着逃开', '踩岩浆块烫脚，跳着逃开',
    '右边那只站在一片岩浆块中间，左边的站在普通石头上。看右边的一次次被烫得跳起来，连着往不烫的地方逃，能活着离开；离开后用橙汁治伤，看脚底的疤和烤坏的脚',
    '先观察数秒；离开过快可清场重开', [
        box(-13, -1, -4, -5, -1, 4, 'minecraft:magma_block'),
        box(3, -1, -2, 7, -1, 2, 'minecraft:stone'),
        yk('reimu', -9, 0, 'hot', label='半径4格岩浆块', lead=True, **pair_ready()),
        yk('reimu', 5, 0, 'cool', label='普通石头', **pair_ready()),
        set_status('hot', 'marks.scars', 0), set_status('cool', 'marks.scars', 0)],
    env=DAY, give=['mcyukkuri:orange_juice 4'], note=NEW, vantage=(0, 10),
    reads=[('读脚底灼伤', f'yukkuri status {sel("hot")} raw'), ('读普通地面对照', f'yukkuri status {sel("cool")} raw')])

add('learned_holder', 'body', '目击工具后躲开持用者', '目击工具后躲开持用者',
    '在个体面前使用转子，间隔十秒再让它看见一次。空手靠近目击者也会引起退避。封闭隔间里的对照可以走动，始终看不到工具接触。可把食物放在离持用者八格以外，观察极饿时恢复觅食。',
    '站在目标前使用转子，读旁观者的对象关系', [
        yk('reimu',0,0,'target',label='工具接触对象',lead=True),
        yk('reimu',2,1,'witness',label='看得见的旁观者',yaw=103,boldness=0,uuid=uid('learned_holder','witness')),
        box(-8,-1,-1,-4,3,3,'minecraft:stone','hollow'),
        block(-6,3,1,'minecraft:sea_lantern'),
        yk('reimu',-6,1,'screened',label='隔墙对照',boldness=0,uuid=uid('learned_holder','screened')),
    ], env=DAY,vantage=(0,8),give=['mcyukkuri:care_vibrator 2','minecraft:apple 4'],
    reads=[('读旁观者关系',f'yukkuri status {sel("witness")} raw'),('读隔墙对照',f'yukkuri status {sel("screened")} raw')])

_hook_scene = 'hook_kin_rescue'
add(_hook_scene, 'body', '亲属走近吊钩尝试救援', '亲属走近吊钩尝试救援',
    '在透明高顶下的孩子身上使用吊钩，然后留在五格内并给亲油让开通路。亲油按胆量、恐惧与友善决定是否上前。这处钩位偏高，观察亲油走到下方、抬头尝试、够不到时含泪退让。够到钩身才会松开钩子。',
    '用吊钩挂起孩子，观察亲油走近后如何尝试', [
        box(-8,3,-8,8,3,8,'minecraft:glass'),
        yk('reimu',0,0,'hook_child',label='孩子',lead=True,
           uuid=uid(_hook_scene,'hook_child'),kin=f'Mother:{uuid_nbt(uid(_hook_scene,"hook_parent"))}'),
        yk('reimu',2,0,'hook_parent',label='亲油',uuid=uid(_hook_scene,'hook_parent'),boldness=100,friendliness=100),
    ], env=DAY,vantage=(0,-8,0,20,0),give=['mcyukkuri:hanging_hook'],  # on the ground under the glass, not lifted onto it
    reads=[('读孩子状态',f'yukkuri status {sel("hook_child")} raw'),('读亲油状态',f'yukkuri status {sel("hook_parent")} raw')])

add('learned_fire', 'body', '烫伤后看见火会退开', '烫伤后看见火会退开',
    '右边那只先踩一小块岩浆块，左边的从普通地面开始。等右边跳离后，在两只身边各放一堆营火：被烫过的还没碰到火就退开，没烫过的不躲。',
    '几秒后右边那只跳离热地板，再放营火', [
        block(-5,-1,0,'minecraft:magma_block'),
        yk('reimu',-5,0,'burnt',label='先烫伤',lead=True,uuid=uid('learned_fire','burnt'),**pair_ready()),
        yk('reimu',7,0,'unburnt',label='未烫伤对照',uuid=uid('learned_fire','unburnt'),**pair_ready()),
    ],env=DAY,vantage=(0,8),give=['minecraft:campfire 2','mcyukkuri:orange_juice'],
    reads=[('读烫伤',f'yukkuri status {sel("burnt")} raw'),('读对照',f'yukkuri status {sel("unburnt")} raw')])

_rot = [uid('remains_rot', k) for k in ('fresh', 'stale', 'rotten')]
add('remains_rot', 'body', '遗体腐败发臭，旁人走开', '遗体腐败发臭，旁人走开',
    '三具灵梦遗体：新鲜的、陈旧的（偏平、霉斑）、腐坏的（塌陷、冒烟），一具比一具臭得远。旁边吃饱的油闻到受不了的臭味就说“臭”，走到能忍受的地方为止。'
    '放着不管约 3 分钟变陈、9 分钟腐坏',
    '2–5 秒后走开', [
        remains(-16, 0, 'fresh', ident=_rot[0]), remains(0, 0, 'stale', ident=_rot[1], rot=3600), remains(16, 0, 'rotten', ident=_rot[2], rot=10800),
        yk('reimu', -14, 0, 'o1', lead=True, uuid=uid('remains_rot', 'o1'), **pair_ready()),
        yk('marisa', 2, 0, 'o2', uuid=uid('remains_rot', 'o2'), **pair_ready()), yk('chen', 18, 0, 'o3', uuid=uid('remains_rot', 'o3'), **pair_ready())],
    note=NEW, vantage=(2, 17), reads=[('读闻臭者', f'yukkuri status {sel("o2")}')],
    smoke=dict(ticks=700, expect=[rf'\[cannibal\][^\n]*uuid={_uuid_text("remains_rot", who)} [^\n]* started mode=AVOID\b' for who in ('o1', 'o2', 'o3')],
               forbid=[r'\[body\][^\n]* invariant\b']))

# Each victim dies of one real cause: a vanilla damage type through the ordinary hurt path, or the body's own internal cause
# (terminal mould, the end of its lifespan). The pool holds a drowning and two remains with a water clock already running; the dry
# control keeps the same clock on land, where it does not advance. A starved baby is already buried (the same burial as a shovel,
# by someone standing north of it) so its marker can be read at once; the shovel buries the others.
OLD_AGE_FAMILY = f'Version:2,Initialized:1b,Stage:"ADULT",Age:{1056000 - 200}L,Nourishment:{1056000 - 200}L,Maturity:336000L,Lifespan:1056000L,AdultScale:1f,Scale:1f'
_forms = [('old', -20, '寿终'), ('starve', -14, '饿死'), ('fire', -8, '烧死'), ('anvil', -2, '压死'), ('struck', 4, '打死'),
          ('frozen', 10, '冻死'), ('mold', 16, '油霉病死')]
_form_lines = [box(-8, -1, 7, 8, -1, 13, 'minecraft:water')]
for _name, _x, _label in _forms:
    _form_lines.append(yk('reimu', _x, 0, _name, label=_label, lead=_name == 'old', fam=OLD_AGE_FAMILY if _name == 'old' else None, **pair_ready()))
_form_lines += [
    f'damage {sel("starve")} 100 minecraft:starve', f'damage {sel("fire")} 100 minecraft:in_fire',
    f'damage {sel("anvil")} 100 minecraft:falling_anvil', f'damage {sel("struck")} 100 minecraft:mob_attack',
    f'damage {sel("frozen")} 100 minecraft:freeze', set_status('mold', 'health.mold', 8),
    yk('reimu', 0, 10, 'drowned', dy=-1, label='溺死', **pair_ready()), f'damage {sel("drowned")} 100 minecraft:drown',
    remains(-5, 10, 'soaking', dy=-1, soak=400, cause='minecraft:drown', category='drowned', food=0),
    remains(5, 10, 'melting', dy=-1, soak=2200, ident=uid('remains_forms', 'melting'), cause='minecraft:mob_attack', category='violent', food=0),
    remains(12, -10, 'dry_control', soak=2200, cause='minecraft:mob_attack', category='violent', food=0),
    remains(22, 0, 'offered', cause='offering', category='offered', food=6, capacity=6, food_left=3.0, dimensions=(1.44, 0.72)),
    yk('reimu', -3, -7, 'buried_baby', stage='baby', **pair_ready()), f'damage {sel("buried_baby")} 100 minecraft:starve']
_buried_remains = '@e[type=mcyukkuri:yukkuri_remains,distance=..2,limit=1,sort=nearest]'
_buried_at = 'execute positioned ~-3 ~ ~-7'
_legacy_remains_path = 'Remains.components."minecraft:custom_data".FactoryOwner'
_melting_id = uid('remains_forms', 'melting')
_melting_ribbon = (f'execute unless entity {sel("melting")} if entity '
                   f'@e[type=minecraft:item,nbt={{Item:{{id:"mcyukkuri:reimu_ribbon",count:1,'
                   f'components:{{"minecraft:custom_data":{{Owner:{uuid_nbt(_melting_id)}}}}}}}}}] '
                   'run say MCY_WATER_ORNAMENT_LEFT')
add('remains_forms', 'body', '九种死因遗体，泡水消融与立碑', '九种死因遗体，泡水消融与立碑',
    '前面一排七只灵梦从右到左各有各的死法：寿命到了（约 10 秒）、饿死、烧死、被铁砧压死、被打死、冻死、病死（约 25 秒内）；远处水池里一只溺死；'
    '最左边是一具献身劈成两半的遗体。遗体按死因换脸、姿势和表面：寿终灰白、饿死干瘪、烧死焦黑带灰、压死扁平带馅渍、打死歪倒垂舌、冻死挺圆结霜、病死发黄起霉点、溺死白眼泡胀。'
    '水池里另有两具泡过水的：一具约 10 秒后泡软（整具从刚落水算约 30 秒泡软、80 秒溶化、120 秒消融，小体型更快），另一具溶化中约 10 秒后化作馅色粒子消散，只留下原主头饰（干燥对照在陆上不继续消融）。'
    '你前方约 5 格偏右是一只已安葬的饿死赤油：右键小土冢或石碑，读出“无名之墓”、死因和安葬日。'
    '拿铁锹在草地上右键其他遗体也能安葬，有名字的写作“某某之墓”。',
    '约 10–30 秒', _form_lines,
    give=['minecraft:iron_shovel'], note=NEW, vantage=(-2, -21, 0, 14),
    late=[f'{_buried_at} run data modify entity {_buried_remains} {_legacy_remains_path} set value '
          + uuid_nbt(uid('remains_forms', 'legacy_factory')),
          f'{_buried_at} rotated 0 0 run yukkuri body bury {_buried_remains}'],
    reads=[('读遗体', 'yukkuri body info @e[type=mcyukkuri:yukkuri_remains,distance=..40,sort=nearest]')],
    smoke=dict(ticks=400,
               commands=[(380, _melting_ribbon),
                         (380, f'execute if entity {sel("dry_control")} run say MCY_DRY_CONTROL_STAYS')],
               expect=[r'\[remains\][^\n]*legacy factory claim cleared',
                       r'\[remains\][^\n]* buried by \S+ grave=[^\n]* facing=north [^\n]* stage=baby category=starved',
                       r'\[body\][^\n]* remains water stage dry -> softened; soak=600\b',
                       rf'\[body\][^\n]* remains water stage dissolving -> gone; soak=2400 food 0\.0 -> 0 [^\n]*identity={_uuid_text("remains_forms", "melting")} ornament=mcyukkuri:reimu_ribbon junk=none carried=0',
                       r'MCY_WATER_ORNAMENT_LEFT', r'MCY_DRY_CONTROL_STAYS'],
               forbid=[r'\[body\][^\n]* invariant\b']),
    capture=dict(shots=(1, 30, 60, 100, 200, 400), sequences=()))

_carrion_lines = [
    say('右后（西栏·深哀大胆）：伴侣痛哭守尸，饿灵梦闻臭缩步、贴尸试吃后才追撞驱逐并回尸旁。', 'white'),
    say('正前（北栏·深哀胆小）：伴侣痛哭守尸，饿灵梦贴尸试吃后才含泪连噗逼退并回尸旁。', 'white'),
    say('左后（东栏·浅哀＋冷淡＋吃尸）：冷淡同胞不哭直接嫌臭走远；浅哀伴侣短暂垂头、见试吃只惊退旁观；饿油忍臭不情愿地吃。', 'white'),
]
_carrion_late = []
_carrion_allow = []
_carrion_shared_mother = uid('carrion', 'low_mother')
for _label, _partner_slot, _mate_slot, _eater_slot, _x, _z, _friend, _control, _bold, _attach, _nut, _aff_delta, _mate_label in (
        ('guard', 'partner_guard', 'mate_guard', 'starving_guard', -18, 0, 95, 95, 95, 75, 15, 0, '高亲密·大胆'),
        ('refuse', 'partner_refuse', 'mate_refuse', 'starving_refuse', 0, -20, 95, 95, 10, 75, 15, 0, '高亲密·胆小'),
        ('low', 'partner_low', 'mate_brief', 'starving_eat', 18, 0, 20, 40, 25, 55, 60, -20, '低亲密伴侣')):
    _partner, _mate = uid('carrion', _partner_slot), uid('carrion', _mate_slot)
    _partner_kin = kin_of(Partner=_mate, Mother=_carrion_shared_mother) if _label == 'low' else kin_of(Partner=_mate)
    # Each group stands in its own 16x10 fence pen so a starving eater only ever meets that pen's remains.
    # The pen is long enough for the eater to start 9 blocks east of the body and walk in after bereavement begins.
    _carrion_lines += [
        box(_x - 3, 0, _z - 3, _x + 12, 0, _z - 3, 'minecraft:oak_fence'), box(_x - 3, 0, _z + 6, _x + 12, 0, _z + 6, 'minecraft:oak_fence'),
        box(_x - 3, 0, _z - 3, _x - 3, 0, _z + 6, 'minecraft:oak_fence'), box(_x + 12, 0, _z - 3, _x + 12, 0, _z + 6, 'minecraft:oak_fence'),
        yk('reimu', _x, _z, _partner_slot, label='伴侣', uuid=_partner, yaw=0, kin=_partner_kin, **pair_ready()),
        yk('chen', _x + 1, _z - 2, _mate_slot, uuid=_mate, yaw=0, lead=_label == 'guard',
           label=_mate_label, nutrition=_nut, energy=95,
           friendliness=_friend, self_control=_control, boldness=_bold, attachment=_attach,
           kin=kin_of(Partner=_partner)),
        # Settled pairs start at affinity 30 (closeness 1 -> DEEP grief); mate_brief steps down by -20 to affinity 10 (closeness 0.41 -> BRIEF grief, guard will ~44 < 55).
        f'yukkuri scenario bond {sel(_partner_slot)} {sel(_mate_slot)}']
    if _aff_delta:
        _carrion_lines.append(f'yukkuri scenario relate {sel(_partner_slot)} {sel(_mate_slot)} {_aff_delta}')
    if _label == 'low':
        # Cold sibling shares Mother with partner_low so FamilyData.socialKin / Bonds.careKin reaches bereave (COLD band, closeness 0.02);
        # stands 2.2 blocks SSW near the west/south fences so pre-death wander stays within fresh smell reach and AVOID escapes east via CLEAR_FAN.
        _carrion_lines += [
            yk('chen', _x - 1, _z + 2, 'kin_cold', uuid=uid('carrion', 'kin_cold'), yaw=210,
               label='冷淡同胞', nutrition=60, energy=95,
               friendliness=5, self_control=30, boldness=45, attachment=15,
               kin=kin_of(Mother=_carrion_shared_mother)),
            f'yukkuri scenario relate {sel("partner_low")} {sel("kin_cold")} -10']
    # The partner dies for real (its core is hurt), so survivors witness a fresh death; the starving eater arrives once mourning has begun,
    # keeping every beat well inside the 3-minute fresh remains window (3600 ticks).
    _carrion_late += [
        Retry(set_status(_partner_slot, 'health.core', 'damage'), sel(_partner_slot), tries=1, first=1),
        Retry(yk('reimu', _x + 9, _z, _eater_slot, label='饿灵梦', uuid=uid('carrion', _eater_slot), yaw=90,
                 nutrition=2, energy=95, friendliness=10, self_control=10, boldness=50),
              sel(_mate_slot), tries=1, first=180)]
    _carrion_allow.append(dict(kind='death', who=f'uuid={_uuid_text("carrion", _partner_slot)} ', match=r'core hurt \(status\)',
                               why='the partner is the scene: its core is hurt on purpose so the survivors witness a fresh death'))
add('carrion', 'body', '伴侣新死：三档哀悼、忍臭试吃与见动再护', '伴侣新死：三档哀悼、忍臭试吃与见动再护',
    '开场约 6 秒三对伴侣里各有一只死去，约 9 秒来了几只饿着的灵梦，闻到臭味缩步、贴上去试吃，活着的伴侣这时才出手。右后方：深爱伴侣又胆大的追撞驱逐，再回到遗体旁。'
    '正前方：深爱伴侣但胆小的含泪连连噗咕逼退，再回到遗体旁。左后方：冷淡的同胞不哭，嫌臭走远；感情浅的伴侣短暂垂头，只在一旁看着，饿灵梦忍臭不情愿地啃吃。',
    '约 6 秒死亡，约 10–15 秒见冷淡离场与浅哀对照，约 30–60 秒见闻臭试吃与护尸（3 分钟新鲜期内完成）',
    _carrion_lines, late=_carrion_late, note=NEW, vantage=(5, 27),
    reads=[
        ('读西栏·高亲密大胆', f'yukkuri status {sel("mate_guard")} raw'),
        ('读西栏·饿灵梦', f'yukkuri status {sel("starving_guard")} raw'),
        ('读北栏·高亲密胆小', f'yukkuri status {sel("mate_refuse")} raw'),
        ('读北栏·饿灵梦', f'yukkuri status {sel("starving_refuse")} raw'),
        ('读东栏·低亲密伴侣', f'yukkuri status {sel("mate_brief")} raw'),
        ('读东栏·冷淡同胞', f'yukkuri status {sel("kin_cold")} raw'),
        ('读东栏·饿灵梦', f'yukkuri status {sel("starving_eat")} raw'),
    ],
    smoke=dict(ticks=1400, verify_trace=True, allow_fate=_carrion_allow, expect=[
        # Real fresh deaths: all three partners leave edible remains.
        *[rf'\[body\][^\n]*uuid={_uuid_text("carrion", slot)} [^\n]* death settled into remains; [^\n]* food=(?!0\.0\b)'
          for slot in ('partner_guard', 'partner_refuse', 'partner_low')],
        # Three mourning tiers: deep mates renew full grief; brief mate hits bereave band=brief and light grief; cold sibling hits bereave band=cold and avoids stench.
        *[rf'\[emotion\][^\n]*uuid={_uuid_text("carrion", mate)} [^\n]* course renewed kind=grief [^\n]*about={_uuid_text("carrion", partner)}\b'
          for partner, mate in (('partner_guard', 'mate_guard'), ('partner_refuse', 'mate_refuse'), ('partner_low', 'mate_brief'))],
        rf'\[emotion\][^\n]*uuid={_uuid_text("carrion", "mate_brief")} [^\n]* bereave band=brief [^\n]*lost={_uuid_text("carrion", "partner_low")}\b',
        rf'\[emotion\][^\n]*uuid={_uuid_text("carrion", "kin_cold")} [^\n]* bereave band=cold [^\n]*lost={_uuid_text("carrion", "partner_low")}\b',
        rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion", "kin_cold")} [^\n]* started mode=AVOID\b',
        # All three starving eaters feel corpse stench (stench_flinch) and visibly probe before any bite or guard.
        *[rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion", eater)} [^\n]* stench_flinch\b'
          for eater in ('starving_guard', 'starving_refuse', 'starving_eat')],
        *[rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion", eater)} [^\n]* probe_attempt\b'
          for eater in ('starving_guard', 'starving_refuse', 'starving_eat')],
        rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion", "starving_eat")} [^\n]* decision=carrion_accepted\b',
        rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion", "starving_eat")} [^\n]* body meal handed off ',
        # Guard and witness outcomes once Cue.CARRION_ATTEMPT fires.
        rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion", "mate_guard")} [^\n]* guard (?:strike n=2 |ended end=driven_out )',
        rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion", "mate_refuse")} [^\n]* guard puff n=3 ',
        rf'\[social\][^\n]*uuid={_uuid_text("carrion", "starving_refuse")} [^\n]* puff response=(?:puff_back|flinch|flee)\b',
        rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion", "mate_brief")} [^\n]* guard witness '],
        forbid=[r'\[body\][^\n]* invariant\b',
                rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion", "mate_guard")} [^\n]* guard ended end=no_way\b',
                rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion", "mate_brief")} [^\n]* started mode=(?:CARRION|GUARD)\b',
                rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion", "kin_cold")} [^\n]* started mode=(?:CARRION|GUARD)\b',
                rf'\[emotion\][^\n]*uuid={_uuid_text("carrion", "kin_cold")} [^\n]* course (?:begun|renewed) kind=grief\b']))


def _verify_carrion(window, trace):
    """Checks G6 mourning tiers, stench flinch/probe/reluctant eat, and no-foreknowledge guarding across all three pens."""
    where, anims, faces = {}, {}, {}
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['k'] != 'st':
            continue
        st = row['st']
        if 'p' in st:
            where.setdefault(row['u'], []).append((row['t'], st['p']))
        if 'animation' in st:
            anims.setdefault(row['u'], []).append((row['t'], st['animation']))
        if 'face' in st:
            faces.setdefault(row['u'], []).append((row['t'], st['face']))

    def near(who, since, until, point, limit=4.5):
        spots = [p for t, p in where.get(who, ()) if since <= t < until]
        return spots, [p for p in spots if math.hypot(p[0] - point[0], p[2] - point[2]) <= limit]

    pens = (
        ('guard', 'partner_guard', 'mate_guard', 'starving_guard', True),
        ('refuse', 'partner_refuse', 'mate_refuse', 'starving_refuse', True),
        ('low', 'partner_low', 'mate_brief', 'starving_eat', False),
    )
    for label, partner_slot, mate_slot, eater_slot, deep in pens:
        chen = _uuid_text('carrion', mate_slot)
        partner = _uuid_text('carrion', partner_slot)
        eater = _uuid_text('carrion', eater_slot)
        who = f'carrion {label}: '

        died = re.search(rf'\[body\][^\n]*uuid={partner} t=(\d+) [^\n]* death settled into remains;', window)
        if not died:
            return who + 'partner did not settle into remains'
        died_t = int(died[1])
        grave = [p for t, p in where.get(partner, ()) if t <= died_t]
        if not grave:
            return who + 'no traced position of the dying partner'
        body_pos = grave[-1]

        # 1. Mourning tiers (deep vs brief)
        begun = re.findall(rf'\[emotion\][^\n]*uuid={chen} [^\n]* course begun kind=grief ', window)
        if len(begun) != 1:
            return who + f'the mate began {len(begun)} grief courses (mourning is one course, never repeated)'
        renewed = re.search(
            rf'\[emotion\][^\n]*uuid={chen} t=(\d+) [^\n]* course renewed kind=grief strength=([\d.]+) [^\n]*about={partner}\b', window)
        if not renewed:
            return who + 'the mate did not renew grief on the partner death'
        strength = float(renewed[2])
        if deep and strength < .55:
            return who + f'deep mourner grief strength {strength:.2f} < 0.55'
        if not deep:
            if strength >= .55:
                return who + f'brief mourner grief strength {strength:.2f} >= 0.55'
            if not re.search(rf'\[emotion\][^\n]*uuid={chen} t=\d+ [^\n]* bereave band=brief [^\n]*lost={partner}\b', window):
                return who + 'brief mate did not log bereave band=brief'
            brief_anims = [a for t, a in anims.get(chen, ()) if t >= died_t]
            if not brief_anims:
                return who + 'no traced animations for mate_brief after death'
            if 'bereaved' in brief_anims:
                return who + 'brief mate played the full bereaved clip'

        # 2. Eater stench flinch & close-range probe
        flinch = re.search(rf'\[cannibal\][^\n]*uuid={eater} t=(\d+) [^\n]* stench_flinch body=(\S+) ', window)
        flinch_beat = re.search(rf'\[choreo\][^\n]*uuid={eater} t=(\d+) [^\n]* beat=carrion_stench_flinch\b', window)
        if not (flinch and flinch_beat):
            return who + 'eater did not show stench_flinch and carrion_stench_flinch beat'
        probes = [(int(m[1]), m[2], float(m[3])) for m in re.finditer(
            rf'\[cannibal\][^\n]*uuid={eater} t=(\d+) [^\n]* probe_attempt body=(\S+) distance=([\d.]+) ', window)]
        cues = [(int(m[1]), m[2], float(m[3])) for m in re.finditer(
            rf'\[cannibal\][^\n]*uuid={eater} t=(\d+) [^\n]* carrion cue emitted kind=(?:probe|bite) body=(\S+) distance=([\d.]+) ', window)]
        if not probes or not cues:
            return who + 'eater did not emit probe_attempt and carrion cue'

        # 3. No foreknowledge: every GUARD/WITNESS start for this pen must come at or after a close-range probe_attempt & cue for the same remains.
        expected_mode = 'GUARD' if deep else 'WITNESS'
        watches = [(int(m[1]), m[2], m[3]) for m in re.finditer(
            rf'\[cannibal\][^\n]*uuid={chen} t=(\d+) [^\n]* started mode=(GUARD|WITNESS) body=(\S+) ', window)]
        stopped = re.search(rf'\[cannibal\][^\n]*uuid={chen} t=(\d+) [^\n]* stopped mode={expected_mode}\b', window)
        if not watches or not stopped:
            return who + f'the mate did not enter and finish {expected_mode} against the eater'
        if any(mode != expected_mode for _, mode, _ in watches):
            return who + f'the mate entered unexpected mode {[m for _, m, _ in watches]} (expected {expected_mode})'

        watchers = [(mate_slot, chen)]
        if not deep:
            watchers.append(('kin_cold', _uuid_text('carrion', 'kin_cold')))
        for watcher_name, watcher_uuid in watchers:
            for m in re.finditer(rf'\[cannibal\][^\n]*uuid={watcher_uuid} t=(\d+) [^\n]* started mode=(GUARD|WITNESS) body=(\S+) ', window):
                tw, wmode, body_id = int(m[1]), m[2], m[3]
                prior_probes = [(tp, dist) for tp, b, dist in probes if b == body_id and tp <= tw]
                prior_cues = [tc for tc, b, _ in cues if b == body_id and tc <= tw]
                if not prior_probes or not prior_cues:
                    return who + f'foreknowledge: {watcher_name} started {wmode} at t={tw} before {eater_slot} probed body={body_id}'
                tp, dist = prior_probes[-1]
                if dist > 2.2:
                    return who + f'foreknowledge: {eater_slot} probe_attempt at t={tp} was {dist:.2f} blocks from body (> 2.2)'

        # 4. Deep mourners stay beside the body while starving until guard, and return after guard.
        if deep:
            first_watch_t = watches[0][0]
            focus = [(int(m[1]), float(m[2])) for m in re.finditer(
                rf'\[emotion\][^\n]*uuid={chen} t=(\d+) [^\n]*mourn focus target=remains distance=([\d.]+) ', window)]
            first = next(((t, d) for t, d in focus if int(renewed[1]) <= t < first_watch_t), None)
            if not first:
                return who + 'the deep mourner never turned to the body before the eater probed'
            spots, held = near(chen, first[0], first_watch_t, body_pos, max(4.5, first[1] + .5))
            if not spots or len(held) != len(spots):
                return who + f'the starving deep mourner left the body before guard ({len(spots) - len(held)} of {len(spots)} samples beyond {max(4.5, first[1] + .5):.1f} blocks)'
            if not any(t >= int(stopped[1]) for t, _ in focus):
                return who + 'after standing guard the deep mourner did not plan its way back to the body'
            _, back = near(chen, int(stopped[1]) + 1, 10 ** 9, body_pos)
            if not back:
                return who + 'after standing guard the deep mourner never stood beside the body again'
            continue

        # 5. East pen extras: starving_eat eats without happy face; kin_cold skips grief and walks >= 4.0 blocks away via AVOID.
        handoff = re.search(rf'\[cannibal\][^\n]*uuid={eater} t=(\d+) [^\n]* body meal handed off body=(\S+) ', window)
        if not handoff:
            return who + 'starving_eat did not take a bite from the remains'
        handoff_t = int(handoff[1])
        first_probe_t = probes[0][0]
        eat_faces = [(t, f) for t, f in faces.get(eater, ()) if first_probe_t <= t <= handoff_t + 80]
        if not any(t >= handoff_t for t, _ in eat_faces):
            return who + 'no traced faces for starving_eat during carrion meal'
        if any(f == 'happy' for _, f in eat_faces):
            return who + 'starving_eat showed a happy face while probing or eating carrion'

        cold = _uuid_text('carrion', 'kin_cold')
        if not re.search(rf'\[emotion\][^\n]*uuid={cold} t=\d+ [^\n]* bereave band=cold [^\n]*lost={partner}\b', window):
            return who + 'kin_cold did not log bereave band=cold'
        if re.search(rf'\[emotion\][^\n]*uuid={cold} [^\n]* course (?:begun|renewed) kind=grief\b', window):
            return who + 'kin_cold started or renewed a grief course'
        if any(a == 'bereaved' for t, a in anims.get(cold, ()) if t >= died_t):
            return who + 'kin_cold played the bereaved clip'
        avoid = re.search(rf'\[cannibal\][^\n]*uuid={cold} t=(\d+) [^\n]* started mode=AVOID\b', window)
        if not avoid or int(avoid[1]) < died_t:
            return who + 'kin_cold did not start stench AVOID after the death'
        cold_after = [p for t, p in where.get(cold, ()) if t >= int(avoid[1])]
        if not cold_after:
            return who + 'no traced positions for kin_cold after starting AVOID'
        farthest = max(math.hypot(p[0] - body_pos[0], p[2] - body_pos[2]) for p in cold_after)
        if farthest < 4.0:
            return who + f'kin_cold only moved {farthest:.2f} blocks from the remains (< 4.0)'


next(s for s in S if s.id == 'carrion').smoke['verify'] = _verify_carrion

# ---- another yukkuri eating kin remains: the dead one's partner drives it off, protests or only looks on (BD-37) ----
# Three pens side by side, all in one look from the front: solid walls four high keep each eater and mate to its own pen, and
# whoever can hear through them (6 blocks, status/Reactions.menacing) is farther off. The outer eaters land on the far side of
# their pens, clear of the walls' ends seen from the view point.
_cp_lines = [
    *(box(x, 0, -5, x, 3, 4, 'minecraft:stone_bricks') for x in (-7, 7)),
    *(box(-21, 0, z, 21, 0, z, 'minecraft:oak_fence', 'keep') for z in (-5, 5)),
    *(box(x, 0, -5, x, 0, 5, 'minecraft:oak_fence') for x in (-21, 21)),
]
_cp_late = []
_cp_allow = []
for _cp_label, _cp_partner_slot, _cp_mate_slot, _cp_pred_slot, _cp_x, _cp_side, _cp_friend, _cp_control, _cp_bold, _cp_attach, _cp_aff_delta, _cp_mate_label in (
        ('bold', 'cp_partner_bold', 'cp_mate_bold', 'cp_pred_bold', -14, -1, 95, 95, 95, 75, 0, '高亲密·极大胆'),
        ('protest', 'cp_partner_protest', 'cp_mate_protest', 'cp_pred_protest', 0, 1, 95, 95, 35, 75, 0, '高亲密·胆量一般'),
        ('low', 'cp_partner_low', 'cp_mate_low', 'cp_pred_low', 14, 1, 20, 40, 25, 55, -20, '低亲密·胆小')):
    _cp_partner, _cp_mate = uid('carrion_guard', _cp_partner_slot), uid('carrion_guard', _cp_mate_slot)
    _cp_lines += [
        yk('reimu', _cp_x, 0, _cp_partner_slot, label='伴侣', uuid=_cp_partner, yaw=0, kin=kin_of(Partner=_cp_mate), **pair_ready()),
        yk('chen', _cp_x + _cp_side, -2, _cp_mate_slot, uuid=_cp_mate, yaw=0, lead=_cp_label == 'bold',
           label=_cp_mate_label, nutrition=60, energy=95,
           friendliness=_cp_friend, self_control=_cp_control, boldness=_cp_bold, attachment=_cp_attach,
           kin=kin_of(Partner=_cp_partner)),
        f'yukkuri scenario bond {sel(_cp_partner_slot)} {sel(_cp_mate_slot)}']
    if _cp_aff_delta:
        _cp_lines.append(f'yukkuri scenario relate {sel(_cp_partner_slot)} {sel(_cp_mate_slot)} {_cp_aff_delta}')
    _cp_late += [
        Retry(set_status(_cp_partner_slot, 'health.core', 'damage'), sel(_cp_partner_slot), tries=1, first=10),
        # A starved ordinary yukkuri of little kindness and self-control lands beside the remains, facing them.
        Retry(yk('reimu', _cp_x + 3 * _cp_side, 0, _cp_pred_slot, label='饿灵梦', uuid=uid('carrion_guard', _cp_pred_slot), yaw=90 * _cp_side,
                 nutrition=2, energy=95, friendliness=10, self_control=10, boldness=50),
              sel(_cp_mate_slot), tries=1, first=140)]
    _cp_allow.append(dict(kind='death', who=f'uuid={_uuid_text("carrion_guard", _cp_partner_slot)} ', match=r'core hurt \(status\)',
                          why='partner core is hurt on purpose so survivors witness a fresh death before the eater arrives'))

def _carrion_guard_verify(window):
    """Temptation speaks before opening the mouth, and guards never warn or step in on sniff alone."""
    for slot in ('cp_pred_bold', 'cp_pred_protest', 'cp_pred_low'):
        pred = _uuid_text('carrion_guard', slot)
        tempt = re.search(rf'\[cannibal\][^\n]*uuid={pred} [^\n]* tempt_start\b', window)
        open_m = re.search(rf'\[cannibal\][^\n]*uuid={pred} [^\n]* probe_attempt\b', window)
        if not tempt or not open_m or tempt.start() > open_m.start():
            return f'{slot} did not speak temptation before opening mouth'
    for warn in re.finditer(r'\[cannibal\][^\n]* guard warn [^\n]*mouth=(\w+) bite=(\w+)\b', window):
        if warn[1] == 'false' and warn[2] == 'false':
            return f'guard warned on sniff alone: {warn[0]}'
    for mate_slot, pred_slot in (('cp_mate_bold', 'cp_pred_bold'), ('cp_mate_protest', 'cp_pred_protest')):
        pred = _uuid_text('carrion_guard', pred_slot)
        mate = _uuid_text('carrion_guard', mate_slot)
        open_m = re.search(rf'\[cannibal\][^\n]*uuid={pred} [^\n]* probe_attempt\b', window)
        guard = re.search(rf'\[cannibal\][^\n]*uuid={mate} [^\n]* started mode=GUARD\b', window)
        if not open_m or not guard or guard.start() < open_m.start():
            return f'{mate_slot} stepped into GUARD before {pred_slot} opened mouth'
    return None


add('carrion_guard', 'body', '灵梦来啃伴侣的遗体：胆大的赶它，深情的含泪抗议，冷淡的躲开', '饿灵梦来啃伴侣的遗体，活着的那只怎么办？',
    '三个栏里各有一对伴侣，开场时其中一只死去，约 7 秒后各来一只饿极了的灵梦啃遗体。看活着的那只怎么办。'
    '左栏（感情深、胆子极大）：冲上去撞开灵梦。中栏（感情深、胆量一般）：守在遗体旁，含着泪一次次鼓脸抗议，不动手。'
    '右栏（感情淡、胆小）：不护遗体，只在一旁看。',
    '约 40 秒',
    _cp_lines, late=_cp_late, vantage=(0, 15, 180, 14),
    reads=[
        ('读左栏·极大胆伴侣', f'yukkuri status {sel("cp_mate_bold")} raw'),
        ('读中栏·中胆伴侣', f'yukkuri status {sel("cp_mate_protest")} raw'),
        ('读右栏·低亲密伴侣', f'yukkuri status {sel("cp_mate_low")} raw'),
    ],
    smoke=dict(ticks=1600, allow_fate=_cp_allow, verify=_carrion_guard_verify, expect=[
        *[rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion_guard", slot)} [^\n]* probe_attempt\b'
          for slot in ('cp_pred_bold', 'cp_pred_protest', 'cp_pred_low')],
        rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion_guard", "cp_mate_bold")} [^\n]* started mode=GUARD\b',
        rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion_guard", "cp_mate_bold")} [^\n]* guard strike n=1\b',
        rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion_guard", "cp_mate_protest")} [^\n]* started mode=GUARD\b',
        rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion_guard", "cp_mate_protest")} [^\n]* guard puff n=1\b'],
        forbid=[r'\[body\][^\n]* invariant\b',
                rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion_guard", "cp_mate_protest")} [^\n]* guard strike\b',
                rf'\[cannibal\][^\n]*uuid={_uuid_text("carrion_guard", "cp_mate_low")} [^\n]* started mode=GUARD\b']))

_hunt_lines = []
for _label, _x, _friend, _control in (('willing', -16, 10, 10), ('reluctant', 16, 95, 95)):
    _hunt_lines += [
        yk('reimu', _x, 0, 'hunter_' + _label, label='低克制' if _label == 'willing' else '高克制',
           uuid=uid('cannibal_hunt', 'hunter_' + _label), yaw=-90, nutrition=8, energy=95,
           friendliness=_friend, self_control=_control, boldness=60, lead=_label == 'willing'),
        yk('marisa', _x + 2, 0, 'prey_' + _label, accessory=False, boldness=40, energy=0, nutrition=100,
           uuid=uid('cannibal_hunt', 'prey_' + _label))]
add('cannibal_hunt', 'body', '饿油捕食没头饰的同类', '饿油捕食没头饰的同类',
    '两只很饿的灵梦，面前各有一只累得睡着的没头饰的魔理沙。右边的灵梦不友善、忍不住，会追上去咬来吃；魔理沙惊醒后朝远离它的方向跑。左边的灵梦友善、忍得住，不去咬。',
    '约 10–60 秒；再饿下去左边的也可能忍不住', _hunt_lines, note=NEW, vantage=(1, 19),
    reads=[(f'读{role}·{label}', f'yukkuri status {sel(role + "_" + label)} raw')
           for label in ('willing','reluctant') for role in ('hunter','prey')],
    smoke=dict(ticks=900, expect=[
        rf'\[cannibal\][^\n]*uuid={_uuid_text("cannibal_hunt", "hunter_reluctant")} [^\n]* decision=hunt_unwilling target={_uuid_text("cannibal_hunt", "prey_reluctant")}\b',
        rf'\[threat\][^\n]*uuid={_uuid_text("cannibal_hunt", "prey_willing")} [^\n]* struck stance=FLEE\b',
        rf'\[threat\][^\n]*uuid={_uuid_text("cannibal_hunt", "prey_willing")} [^\n]* flight away stand=',
        # the hunt itself: the bite is handed to the hunter's mouth and swallowed (the swallow face is not pinned here)
        rf'\[cannibal\][^\n]*uuid={_uuid_text("cannibal_hunt", "hunter_willing")} [^\n]* started mode=HUNT\b',
        rf'\[cannibal\][^\n]*uuid={_uuid_text("cannibal_hunt", "hunter_willing")} [^\n]* hunt meal handed off prey={_uuid_text("cannibal_hunt", "prey_willing")}\b',
        rf'\[meal\][^\n]*uuid={_uuid_text("cannibal_hunt", "hunter_willing")} [^\n]* swallowed bodyFood\b',
    ], forbid=[r'\[body\][^\n]* invariant\b',
               rf'\[cannibal\][^\n]*uuid={_uuid_text("cannibal_hunt", "hunter_reluctant")} [^\n]* started mode=HUNT\b'],
    verify_trace=True))


def _verify_cannibal_hunt(window, trace):
    prey = _uuid_text('cannibal_hunt', 'prey_willing')
    hunter = _uuid_text('cannibal_hunt', 'hunter_willing')
    handoff = re.search(rf'\[cannibal\][^\n]*uuid={hunter} [^\n]* hunt meal handed off prey={prey}\b', window)
    if not handoff:
        return 'The willing hunter took no meal from its prey'
    after_handoff = window[handoff.end():]
    swallow = re.search(rf'\[meal\][^\n]*uuid={hunter} [^\n]* swallowed bodyFood portions=[\d.]+ odor=\d+ nutrition=([\d.]+) -> ([\d.]+)',
                        after_handoff)
    if not swallow or float(swallow[2]) <= float(swallow[1]):
        return 'The willing hunter did not gain nutrition by swallowing its meal after the handoff'
    before_swallow = window[:handoff.end() + swallow.start()]
    if re.search(rf'\[sanction\][^\n]*uuid={prey} [^\n]* case opened reason=hatless [^\n]* accuser={hunter}\b', before_swallow):
        return 'The willing hunter opened a hatless sanction before eating its prey meal'
    hit = re.search(rf'\[threat\][^\n]*uuid={prey} t=(\d+)[^\n]* struck stance=FLEE attacker={hunter}\b', window)
    if not hit:
        return 'The willing hunter never made its prey flee'
    tick = int(hit[1])
    positions = {}
    running = False
    for line in trace:
        row = json.loads(line.split('[trace] ', 1)[1])
        if row['k'] == 'st' and tick <= row['t'] <= tick + 104 and row['u'] in (prey, hunter):
            state = row['st']
            positions.setdefault(row['t'], {})[row['u']] = state['p']
            if row['u'] == prey and state['behavior'] == 'flee' and state['animation'] == 'run':
                running = True
    distances = [math.dist(bodies[prey], bodies[hunter]) for bodies in positions.values() if len(bodies) == 2]
    if not running or not distances or max(distances) <= distances[0] + 1:
        return 'Struck prey must show the run clip and gain ground on its attacker'


next(s for s in S if s.id == 'cannibal_hunt').smoke['verify'] = _verify_cannibal_hunt



_lw = {k: uid('last_words', k) for k in ('dying', 'mate', 'kid')}
add('last_words', 'body', '濒死灵梦对家人留遗言', '濒死灵梦对家人留遗言',
    '约 6 秒后灵梦受了致命伤，濒死几秒：先说临终的话，再对伴侣和孩子说遗言，家人含泪围拢；它死后孩子难过不安',
    '约 6 秒后开始，约 10 秒看完', [
        # A 9x9 fence pen: the released mate roams on her own and, unpenned, walked 12 blocks off before the death, beyond the
        # 10-block hearing of the dying cry (Cue.DYING_CRY), so she never witnessed it. Inside the pen every kin stays within earshot.
        box(-5, 0, -5, 5, 0, -5, 'minecraft:oak_fence'), box(-5, 0, 5, 5, 0, 5, 'minecraft:oak_fence'),
        box(-5, 0, -5, -5, 0, 5, 'minecraft:oak_fence'), box(5, 0, -5, 5, 0, 5, 'minecraft:oak_fence'),
        yk('reimu', 0, 0, 'dying', uuid=_lw['dying'], lead=True, kin=kin_of(Partner=_lw['mate']), **pair_ready()),
        yk('marisa', 3, 1, 'mate', uuid=_lw['mate'], kin=kin_of(Partner=_lw['dying']), **pair_ready()),
        yk('reimu', -3, 1, 'kid', stage='child', uuid=_lw['kid'], nutrition=95, kin=kin_of(Mother=_lw['dying'], Father=_lw['mate']))],
    late=[Retry(set_status('dying', 'health.core', 'damage'), sel('dying'), tries=1, first=80)],
    note=NEW, vantage=(0, 10), reads=[('读孩子', f'yukkuri status {sel("kid")}')],
    # The kin grieve while it is still dying (a grief course of half strength, free to walk to it) and the death renews that same course.
    smoke=dict(ticks=900, expect=[r'\[grief\][^\n]* last words kin=',
                                  rf'\[emotion\][^\n]*uuid={_uuid_text("last_words", "mate")} [^\n]* course begun kind=grief [^\n]*about=null',
                                  rf'\[emotion\][^\n]*uuid={_uuid_text("last_words", "mate")} [^\n]* course renewed kind=grief [^\n]*about={_uuid_text("last_words", "dying")}'],
                  forbid=[r'\[body\][^\n]* invariant\b'],
                  allow_fate=[dict(kind='death', who=f'uuid={_uuid_text("last_words", "dying")} ', match=r'core hurt \(status\)', why='the dying one is the scene: its core is hurt on purpose')]))

# Each group stands in its own 9x9 fence pen with no food so a hungry parent stays within the 12-block reach of its starving child.
# Front-center (`desperate`) faces south toward the player vantage and close-up split camera, with a non-starving mate and a second
# dependent sibling so the player sees the full 4-beat performance (approach, ask, insist, give -> middle cleave), family ring,
# and dual-half eating from the front-3/4 angle. Other pens cover clinging refusal (`desperate_b`), borderline boldness-40 waver (`waver`),
# dying `dedicate()` cleave (`dedicate`), low-friendliness refusal (`reluctant`) and non-starving control (`ordinary`).
_pen_fence = 'minecraft:oak_fence'
_offering_lines = []
_offering_mate = uid('offering', 'desperate_mate')
_offering_other = uid('offering', 'other_child')
_offering_pens = (
    ('desperate', 0, 0, 95, 85, 90, 1, 3, '绝境·全家围观'),
    ('waver', -18, 0, 95, 40, 80, 1, 3, '犹豫亲油(胆40)'),
    ('reluctant', 18, 0, 30, 85, 90, 1, 3, '低友善对照'),
    ('desperate_b', -18, -12, 95, 85, 90, 1, 4.5, '绝境·拒食子油'),
    ('ordinary', 0, -12, 95, 85, 90, 8, 10, '普通饥饿对照'),
    ('dedicate', 18, -12, 95, 85, 90, 1, 3, '濒死献身'),
)
for _label, _x, _z, _friend, _bold, _attach, _nutrition, _health, _title in _offering_pens:
    _parent, _child = uid('offering', _label + '_parent'), uid('offering', _label + '_child')
    _p_kin = kin_of(Partner=_offering_mate) if _label == 'desperate' else None
    _c_kin = kin_of(Mother=_parent, Father=_offering_mate) if _label == 'desperate' else kin_of(Mother=_parent)
    _c_extra = dict(attachment=95, boldness=15, self_control=15, friendliness=90, label='黏人拒食') if _label == 'desperate_b' else {}
    _offering_lines += [
        box(_x - 4, 0, _z - 4, _x + 4, 0, _z - 4, _pen_fence), box(_x - 4, 0, _z + 4, _x + 4, 0, _z + 4, _pen_fence),
        box(_x - 4, 0, _z - 4, _x - 4, 0, _z + 4, _pen_fence), box(_x + 4, 0, _z - 4, _x + 4, 0, _z + 4, _pen_fence),
        yk('reimu', _x, _z, 'parent_' + _label, uuid=_parent, yaw=0, label=_title, lead=_label == 'desperate',
           nutrition=8, energy=95, friendliness=_friend, boldness=_bold, attachment=_attach, kin=_p_kin),
        yk('reimu', _x, _z + 2, 'child_' + _label, stage='child', uuid=_child, yaw=180,
           nutrition=_nutrition, energy=95, kin=_c_kin, **_c_extra),
        set_status('child_' + _label, 'health.health', _health),
        f'yukkuri status relate {sel("parent_" + _label)} {sel("child_" + _label)} 100',
        f'yukkuri status relate {sel("child_" + _label)} {sel("parent_" + _label)} 100']
# Front-center family ring: non-starving mate and a second hungry sibling who gathers closely (pull >= 0.7) and shares the opposite half.
_offering_lines += [
    yk('reimu', -2, -2, 'other_child', stage='child', uuid=_offering_other, yaw=-45, label='同亲子油',
       nutrition=3, energy=95, friendliness=80, self_control=80, attachment=60, boldness=70,
       kin=kin_of(Mother=uid('offering', 'desperate_parent'), Father=_offering_mate)),
    set_status('other_child', 'health.health', 3),
    f'yukkuri status relate {sel("other_child")} {sel("parent_desperate")} 80',
    f'yukkuri status relate {sel("parent_desperate")} {sel("other_child")} 80',
    yk('marisa', 2, -2, 'mate_desperate', uuid=_offering_mate, yaw=45, label='伴侣',
       nutrition=65, energy=95, friendliness=85, attachment=85, boldness=60,
       kin=kin_of(Partner=uid('offering', 'desperate_parent'))),
    f'yukkuri status relate {sel("mate_desperate")} {sel("parent_desperate")} 80',
    f'yukkuri status relate {sel("parent_desperate")} {sel("mate_desperate")} 80']
_offering_uuid = {role: _uuid_text('offering', role) for role in (
    'desperate_parent', 'desperate_b_parent', 'waver_parent', 'dedicate_parent', 'reluctant_parent', 'ordinary_parent')}
add('offering', 'body', '绝境亲油请孩子吃了自己', '绝境亲油请孩子吃了自己',
    '六组各在没有食物的围栏里，表情和对话最多的是正前方这一栏：亲油见孩子快饿死，约半分钟到四十秒后走近它哀求（不饿的伴侣与另一个孩子围成一圈，最多两只近亲哭着劝阻），最后嘱托几句，从正中劈成左右两半；'
    '孩子们受惊、短暂哀悼后各选一半逐口吃下，那一半越来越小。左前是犹豫的亲油：哀求更久，中途可能动摇收手；左后的孩子极黏人胆小，先伏地大哭拒食，直到快死时才吃；'
    '右后的亲油约 6 秒后重伤濒死，同样献身；右前不友善、中后不算绝境，都不会发起。喂苹果可以中止',
    '约30–40秒首次抽签，约50秒见正中劈分与分半进食；未中可重开', _offering_lines,
    late=[Retry(set_status('parent_dedicate', 'health.core', 'damage'), sel('parent_dedicate'), tries=1, first=120)],
    give=['minecraft:apple 4'], note=NEW, vantage=(0, 13, 180, 18),
    reads=[(f'读{role}·{label}', f'yukkuri status {sel(role + "_" + label)} raw')
           for label in ('desperate', 'waver', 'desperate_b', 'dedicate', 'reluctant', 'ordinary') for role in ('parent', 'child')]
          + [('读同亲子油', f'yukkuri status {sel("other_child")} raw'), ('读伴侣', f'yukkuri status {sel("mate_desperate")} raw')],
    # A fresh offered body is no stench and no sight-corpse: nobody in the scene walks out of its smell.
    # Starving children start at nutrition=1 so starvation damage does not hit within the 1250-tick window.
    smoke=dict(ticks=1250, expect=[
        r'\[offering\][^\n]* decision recipient=\S+ [^\n]*accepted=true',
        r'\[offering\][^\n]* phase=ASK recipient=\S+ line=offer_ask shown=true',
        r'\[offering\][^\n]* phase=INSIST recipient=\S+ line=offer_insist shown=true',
        r'\[offering\][^\n]* phase=GIVE recipient=\S+ line=offer_give shown=true',
        r'\[offering\][^\n]* clip=offer_split ',
        r'\[choreo\][^\n]* beat=self_offer_give face=teary_smile line=offer_give',
        r'\[cannibal\][^\n]* body meal handed off body=\S+ offered=true',
        r'\[meal\][^\n]* swallowed bodyFood',
        rf'\[offering\][^\n]*uuid={_offering_uuid["reluctant_parent"]} [^\n]* offering refused recipient='],
        forbid=[r'\[body\][^\n]* invariant\b', r'\[cannibal\][^\n]* started mode=AVOID\b',
                r'\[mind\][^\n]* non-yukkuri onset\b',
                rf'\[offering\][^\n]*uuid=(?:{_offering_uuid["reluctant_parent"]}|{_offering_uuid["ordinary_parent"]}) [^\n]* (?:approach|phase=\w+) recipient=']),
    capture=dict(shots=(40, 700), sequences=((720, 960, 2), (980, 1250, 15)), observe=False,
                 views={'split': dict(position=(-1.6, 1.40, 3.6), look_at=(0.0, 0.42, 0.6),
                                      criteria='正面偏侧近机位看正中绝境灵梦献身劈分：四拍演出（接近→哀求→坚持→嘱托），'
                                               '1.5–2.2秒身体正中出现裂纹与馅料微粒、子油受惊，'
                                               '2.2–3.5秒沿正中平滑劈成左右两半并向外倾倒露出面皮切面与馅料，'
                                               '完好蝴蝶结保持完整留在右半，80tick平滑交接给遗体，幼油咬食后对应半边缩小。')}))


def _verify_offering(window):
    """BD-20: the accepting child lands in the deduped high grief band [38, 88)."""
    gives = [(int(m[1]), m[2]) for m in re.finditer(r'\[offering\][^\n]* t=(\d+) [^\n]* phase=GIVE recipient=(\S+)', window)]
    if not gives:
        return 'no offering reached phase=GIVE'
    for give_t, child in gives:
        shocks = [(int(m[1]), float(m[2]), m[3]) for m in re.finditer(
            rf'\[mind\][^\n]*uuid={re.escape(child)} t=(\d+) [^\n]* shock ch=LOSS [^\n]* unease=([\d.]+) act=(\S+)', window)
            if int(m[1]) >= give_t]
        if not any(act == 'family_died' for _, _, act in shocks):
            return f'offering recipient {child} had no family_died shock after GIVE at t={give_t}'
        peak = max(u for _, u, _ in shocks)
        if not (38.0 <= peak < 88.0):
            return f'offering recipient {child} post-GIVE peak unease {peak} out of expected [38, 88) range'


next(s for s in S if s.id == 'offering').smoke['verify'] = _verify_offering

# ---- predators: a parent drawing the chase, Youmu standing her ground
_guard_parent, _guard_child = uid('sacrifice', 'parent'), uid('sacrifice', 'child')
add('sacrifice', 'weather', '亲油引开捕食种保护孩子', '亲油引开捕食种保护孩子',
    '芙兰先盯上小灵梦，亲油决定帮忙：靠近、噗咕挑衅，芙兰转怒去追亲油，亲油再逃跑；孩子按和亲油的亲疏喊话。芙兰发怒时俯冲两次就能重伤亲油；亲油被杀后她会在原地停约 5 秒。'
    '亲油也可能不敢上前，每次重开都会重新决定。',
    '约 30 秒内；不同性格可重开对比', [
        # A U-shaped fence open to the east keeps the idle parent from strolling away from the predator, so she stays side-on or facing it (a timid cone is wide).
        box(-2, 0, -3, -2, 0, 3, 'minecraft:oak_fence'), box(-2, 0, -3, 4, 0, -3, 'minecraft:oak_fence'), box(-2, 0, 3, 4, 0, 3, 'minecraft:oak_fence'),
        yk('reimu', 0, 0, 'parent', uuid=_guard_parent, yaw=-90, lead=True, label='亲油', friendliness=90, boldness=40, attachment=60, intelligence=20, **pair_ready()),
        yk('reimu', 7, 1, 'child', stage='child', uuid=_guard_child, yaw=-90, label='子油', nutrition=95, kin=kin_of(Mother=_guard_parent)),
        yk('flandre', 15, 0, 'pred', yaw=90, label='捕食者', nutrition=100, energy=100), set_status('pred', 'needs.nutrition', 10),
        # A child raised by her is close to her (the worry reaction needs affinity >= 40).
        f'yukkuri status relate {sel("child")} {sel("parent")} 80', f'yukkuri status relate {sel("parent")} {sel("child")} 80'],
    env=DAY, spot='pred', vantage=(6, 14), note=NEW,
    reads=[('读亲油反应', f'yukkuri status {sel("parent")} raw'), ('读护子追击', f'yukkuri status {sel("pred")} raw'),
           ('读被护子油', f'yukkuri status {sel("child")} raw'), ('亲油友善降到10（低意愿）', set_status('parent', 'personality.friendliness', 10))])

# ---- a parent that meets a hunter near her young chooses by her own numbers: three single-situation scenes (user 12-08) beside `sacrifice`
# carry and hide share the family and the hunter (user: 「附近有草先钻草丛，开阔地才直接跑远」). The hunter is hungry (nutrition 30, under its
# midday hunt line 39.8 at boldness 40), intelligence 20 (HUNTING grade 1, PreySight), and stands 12 blocks east, inside the mother's
# 16-block sight and the 14-block alarm range of a hunting predator. The closure is the threat leaving the mother's senses: she rises,
# the family settles, and the relief comes once her fright has eased (about a minute; the demos run 70 s). No roost: the 2x2 predator
# aerie has no client mesh yet (Missing prop: large_predator_nest crashes a client that renders it).
# carry: the hunter can afford one pursuit. The baby in front is the quarry until it is carried. The spent hunter can prowl and rest.
# At noon and boldness 40, nutrition below 39.8 permits the hunt. Starting at 35 covers ten awake metabolic cycles before starvation
# could wake a fully recharged hunter for a second hunt during the family's relief beat.
# hide: the hunter starts 15 blocks east (inside the mother's 16-block sight at release, energy 45: enough to fly in and search); it picks the baby
# in the open and takes off. The mother sounds the alarm, picks up the baby and slips into the ferns.
# The .85 fern fully hides the baby but only partly conceals the .60 mother. A still mother is visible
# within 4.8 blocks (hunting grade 1, survival grade 3), so the search may turn into a chase of the mother.
# The baby remains much harder to spot.
def _protect_hunter(scene, energy, dx=12, nutrition=30):
    return yk('remilia', dx, 0, 'predator', uuid=uid(scene, 'predator'), yaw=90, label='饥饿的捕食种',
              nutrition=nutrition, energy=energy, boldness=40, intelligence=20)


_carry_parent = uid('sacrifice_carry', 'parent')
add('sacrifice_carry', 'weather', '亲油带着赤油转移', '亲油带着赤油转移',
    '空地上没有窝也没有草。饥饿的蕾米莉亚一进场就扑向亲油身前的赤油；依恋孩子的亲油喊警报、把赤油含进嘴里，往远离捕食种的方向跑，跑远后放下，和赤油一起低伏不动。'
    '蕾米莉亚扑空后没力气再扑，在原处徘徊；她离远了，母子才起身，缓过来后说“安全了”。',
    '约 2 秒开始接抱，12 秒内跑远放稳；她又被看见时会晚一些', [
        yk('reimu', 0, 0, 'parent', uuid=_carry_parent, yaw=-90, lead=True, label='亲油', boldness=40, attachment=90, intelligence=90, **pair_ready()),
        yk('reimu', 1.0, 0.5, 'baby', stage='baby', uuid=uid('sacrifice_carry', 'baby'), yaw=90, label='赤油',
           kin=kin_of(Mother=_carry_parent), childhood=CHILDHOOD_HOPPING),
        _protect_hunter('sacrifice_carry', 30, nutrition=35)],
    env=DAY, spot='pred', vantage=(0, -24, 14, 10), protagonists=('parent', 'baby'),
    capture=dict(offset=(-0.6, 1.35, 2.0)),
    note='捕食种营养 35、体力 30，恰能起猎，第一次飞行耗力后不够再起猎，休息时也不会因过饿提前醒来。没有窝也没有草时亲油不把赤油就地丢下，朝远离捕食种的方向带着孩子跑远，放下后守在身旁；“安全了”的台词要等她的惊吓过了高峰才说。',
    reads=[('读亲油的携带', f'yukkuri status {sel("parent")} raw'), ('读捕食种', f'yukkuri status {sel("predator")} raw')])

# A 17 x 17 patch of 1-block-tall ferns behind the family (west, away from the hunter): real PreyEyes cover without 2-block tall-grass camera occlusion.
_HIDE_GRASS = [box(-19, 0, -8, -3, 0, 8, 'minecraft:fern')]
_hide_parent = uid('sacrifice_hide', 'parent')
add('sacrifice_hide', 'weather', '亲油带赤油躲进草丛', '亲油带赤油躲进草丛',
    '蕾米莉亚从 15 格外扑来，赤油在亲油身后，旁边紧邻一大片蕨草丛。亲油一看见她就喊警报、含起赤油钻进蕨丛深处放下，母子伏低发抖、谨慎探头张望。'
    '蕾米莉亚追丢后先低空盘旋找，累了再落地慢慢巡视；她可能找不到就离开，也可能发现亲油扑过来。只要还看得见她，亲油就一直躲着，实在等不住就带孩子往更深处走；'
    '她走远后母子才起身，缓过来后说“安全了”。孩子单独留在草里时也不乱走，等亲油回来。',
    '开场就躲进草丛，之后看蕾米莉亚能不能找到', [
        *_HIDE_GRASS,
        yk('reimu', 0, 0, 'parent', uuid=_hide_parent, yaw=-90, lead=True, label='亲油', boldness=40, attachment=90, intelligence=90, self_control=70, **pair_ready()),
        yk('reimu', -0.8, 0.6, 'baby', stage='baby', uuid=uid('sacrifice_hide', 'baby'), yaw=-90, label='赤油',
           kin=kin_of(Mother=_hide_parent), childhood=CHILDHOOD_HOPPING),
        _protect_hunter('sacrifice_hide', 45, 15)],
    env=DAY, spot='pred', vantage=(-8, -24, -20, 10), protagonists=('parent', 'baby'), demo_ticks=1400,
    demo_stop=(rf'\[threat\] \S+ #\d+ uuid={_uuid_text("sacrifice_hide", "parent")} t=(\d+) [^\n]* family alarm settled\b', 80),
    capture=dict(offset=(-0.6, 1.35, 2.0)),
    note='待验证：体型×草高的隐蔽对比。同一片蕨（PreyEyes.margin／concealment），赤油沉得深、只在约 1 格内被发现，静伏的亲油约 4.8 格内被发现；躲藏只按亲油自己的感知结束，不看捕食种的内部状态。',
    reads=[('读亲油的携带', f'yukkuri status {sel("parent")} raw'), ('读捕食种', f'yukkuri status {sel("predator")} raw')])

_lure_parent, _lure_child = uid('sacrifice_lure', 'parent'), uid('sacrifice_lure', 'child')
add('sacrifice_lure', 'weather', '亲油引开捕食种（孩子抱不到）', '亲油引开捕食种（孩子抱不到）',
    '小灵梦在亲油前方 7 格外、抱不到，芙兰逼近。友善的亲油走上前噗咕挑衅，芙兰转怒追亲油，亲油再逃跑；孩子在原地哭喊担心。亲油偶尔会决定不帮，重开可再看。',
    '约 30 秒内', [
        # The same U-shaped fence as `sacrifice`: it keeps the parent from strolling off, so she stands side-on to the predator.
        box(-2, 0, -3, -2, 0, 3, 'minecraft:oak_fence'), box(-2, 0, -3, 4, 0, -3, 'minecraft:oak_fence'), box(-2, 0, 3, 4, 0, 3, 'minecraft:oak_fence'),
        yk('reimu', 0, 0, 'parent', uuid=_lure_parent, yaw=-90, lead=True, label='亲油', friendliness=100, boldness=40, attachment=70, intelligence=20, **pair_ready()),
        yk('reimu', 7, 1, 'child', stage='child', uuid=_lure_child, yaw=-90, label='子油', nutrition=95, kin=kin_of(Mother=_lure_parent)),
        yk('flandre', 15, 0, 'pred', yaw=90, label='捕食者', nutrition=100, energy=100), set_status('pred', 'needs.nutrition', 10),
        f'yukkuri status relate {sel("child")} {sel("parent")} 80', f'yukkuri status relate {sel("parent")} {sel("child")} 80'],
    env=DAY, spot='pred', vantage=(6, 14), protagonists=('parent', 'child'), note=NEW,
    reads=[('读亲油反应', f'yukkuri status {sel("parent")} raw'), ('读护子追击', f'yukkuri status {sel("pred")} raw'),
           ('读被护子油', f'yukkuri status {sel("child")} raw')])

MYON = 'YukkuriMyon:{SpeechQuirk:"%s",Kanroken:%s,Initialized:1b}'
_brave_myon, _brave_pred = uid('myon_brave', 'myon'), uid('myon_brave', 'pred')


def _verify_myon_brave(window):
    """Driven off is enough: once the hunter gives up, no blow falls on it until it goes after somebody again, and it neither hunts nor strolls back to the Myon."""
    myon, pred = _uuid_text('myon_brave', 'myon'), _uuid_text('myon_brave', 'pred')
    gave_up = re.search(rf'\[(?:threat|predator)\] \S+ #\d+ uuid={pred} [^\n]* (?:struck stance=(?!PUFF_FIGHT)\S+ attacker={myon} |withdrawing by air; foe={myon} )', window)
    if not gave_up:
        return 'The hunter never gave up against the Myon'
    after = window[gave_up.end():]
    again = re.search(rf'\[predator\] \S+ #\d+ uuid={pred} [^\n]* activity started; task=TAKEOFF prey=(\S+)', after)
    if again and again[1] == myon:
        return 'The beaten hunter came straight back at the Myon'
    # The blow that made it give up is logged after it, in the same tick.
    at = int(re.search(r' t=(\d+) ', gave_up[0])[1])
    if any(int(t) > at for t in re.findall(rf'\[myon\] \S+ #\d+ uuid={myon} t=(\d+) [^\n]* strike target=\S+ uuid={pred} ', after[:again.start()] if again else after)):
        return 'The Myon struck a hunter that had given up'
    if not re.search(rf'\[myon\] \S+ #\d+ uuid={myon} [^\n]* foe driven off \S+ uuid={pred};', after):
        return 'The Myon did not stop when the hunter gave up'
    at = {}
    for who, x, z, rest in re.findall(r'uuid=(\S+) t=\d+ [^\n]*?pos=(-?\d+), -?\d+, (-?\d+) ([^\n]*)', after):
        at[who] = (int(x), int(z))
        way = who == pred and myon in at and re.match(r'activity started; task=(?:PROWL|PATROL) [^\n]*destination=\((\S+), \S+, (\S+)\)', rest)
        # 16 blocks (WITHDRAW_CLEARANCE_SQR), less the block a logged position is rounded by.
        if way and math.dist((float(way[1]), float(way[2])), at[myon]) < min(15, math.dist(at[pred], at[myon])):
            return 'The beaten hunter strolled back to the Myon'
    return None


add('myon_brave', 'weather', '持棍妖梦打跑饥饿的芙兰', '持棍妖梦打跑饥饿的芙兰',
    '饿着的芙兰扑向拿棍子的妖梦。看妖梦贴上去打她；芙兰挨了几下知道打不过，掉头飞走，落在远处，不马上回来。妖梦停下，鼓着脸看她走，不追也不再打。后面的灵梦照常逃。',
    '约 30 秒', [
        yk('myon', 0, 0, 'myon', yaw=-90, lead=True, uuid=_brave_myon, extra=MYON % ('miyo', '1b'), **pair_ready()),
        # A hunter takes unarmed prey first unless it is much farther off (ARMED_PREY_PENALTY), so the Reimu stands well behind.
        yk('reimu', -5, 3, 'a', yaw=-90, **pair_ready()),
        yk('flandre', 12, 0, 'pred', yaw=90, uuid=_brave_pred, nutrition=100, energy=100), set_status('pred', 'needs.nutrition', 10)],
    env=DAY, spot='pred', vantage=(6, 14), note=NEW, reads=[('读妖梦', f'yukkuri status {sel("myon")} raw'), ('读捕食反击', f'yukkuri status {sel("pred")} raw'),
        ('妖梦胆量20',set_status('myon','personality.boldness',20)),('妖梦胆量90',set_status('myon','personality.boldness',90)),
        ('捕食种胆量20',set_status('pred','personality.boldness',20)),('捕食种胆量90',set_status('pred','personality.boldness',90))],
    smoke=dict(ticks=1200, expect=[
        r'\[myon\][^\n]* strike target=[^\n]* accepted=true\b',
        r'\[predator\] flandre [^\n]* mode predation -> combat; reason=struck_by '],
        forbid=[r'\[body\][^\n]* invariant\b'], verify=_verify_myon_brave))


# ---- headwear and recognition
def hat(damage, mend=0):
    return f'YukkuriHeadwear:{{Damage:{damage},Mend:{mend}}}'


add('hat_damage', 'headwear', '头饰破了，安心时自己长好', '头饰破了，安心时自己长好',
    '四只灵梦：完好／轻损（毛边小缺口）／撕裂（缺一大块）／撕裂但一直不安。安心时头饰一级级自己长好，每升一级开心说台词；不安的那只不自愈',
    '轻损→完好、撕裂→轻损各约 2.5 分钟（可倍速）', [
        box(-11, 0, -5, 11, 0, 5, 'minecraft:oak_fence'), box(-10, 0, -4, 10, 0, 4, 'minecraft:air'),
        yk('reimu', -5, 0, 'ok', yaw=180, lead=True, label='完好', **pair_ready()),
        yk('reimu', -2, 0, 'frayed', yaw=180, label='轻损', extra=hat(1), **pair_ready()),
        yk('reimu', 1, 0, 'torn', yaw=180, label='撕裂', extra=hat(2, 6000), **pair_ready()),
        yk('reimu', 4, 0, 'stuck', yaw=180, label='不安', extra=hat(2), **pair_ready()),
        set_status('stuck', 'mood.unease', 70)],
    env=DAY, note=NEW, vantage=(0, 8), reads=[('读撕裂头饰', f'yukkuri status {sel("torn")} raw')],
    smoke=dict(ticks=9000, expect=[r'\[headwear\][^\n]* accessory mended damage=1 -> 0 ', r'\[headwear\][^\n]* accessory mended damage=2 -> 1 '],
               forbid=[r'\[body\][^\n]* invariant']))

add('hat_shatter', 'headwear', '头饰碎成几块，自己舔回拼好', '头饰碎成几块，自己舔回拼好',
    '2 秒后灵梦的头饰碎成 2–3 块落在身边（哭）：它自己走过去一块块舔起，凑齐后头上是拼起来的碎饰，约 5 分钟长合成撕裂的头饰，再慢慢修好。你也可以捡碎片右键还给它',
    '拾碎片 10–40 秒；拼合约 5 分钟（可倍速）', [
        yk('reimu', 0, 0, 'owner', yaw=180, lead=True, **pair_ready())],
    env=DAY, late=[set_status('owner', 'accessory.state', 'shatter')], note=NEW, vantage=(0, 8),
    reads=[('读头饰', f'yukkuri status {sel("owner")} raw')],
    # The owner gathers the shards naturally (started, then each piece licked up); only the 10-minute natural knit is accelerated during the
    # grief's peak (shortened to ~700t by wp-fright-1226 / PERFORMANCE_RULES T7), so the loss's course can end with the loss and relief begin at once.
    smoke=dict(ticks=1300, commands=[(450, set_status('owner', 'accessory.state', 'knit'))],
               expect=[r'\[headwear\][^\n]* shard gathering started ',
                       r'\[headwear\][^\n]* piece gathered held=0 -> 1 total=[23]\b[\s\S]*\[headwear\][^\n]* piece gathered held=1 -> 2 total=[23]\b',
                       r'\[emotion\][^\n]* course begun kind=grief [^\n]*about=null',
                       r'\[emotion\][^\n]* course resolved kind=grief cause=accessory_lost stage=peak\b[\s\S]*\[emotion\][^\n]* course begun kind=joy\b'],
               forbid=[r'\[emotion\][^\n]* course resolved [\s\S]*\[emotion\][^\n]* course goal behavior kind=grief stage=(?:peak|easing)']))

add('hatless_kin', 'headwear', '失饰子油：笨亲油认不出', '失饰子油：笨亲油认不出',
    '两位亲油都凶悍、胆大，它们的孩子都没了头饰。左边那位不太聪明，认不出自己的孩子，先鄙视，之后可能欺负和驱赶它；右边那位聪明，仍认得孩子。',
    '约 10–30 秒开始鄙视；欺负要看运气，可看 1–3 分钟', [
        yk('reimu', 0, -5, 'mom_blind', yaw=90, label='凶悍亲油·智力40', intelligence=40, friendliness=0, boldness=95, self_control=0, **pair_ready()),
        yk('chen', 3, -5, 'kid_blind', stage='child', nutrition=90, energy=95, yaw=-90, lead=True, accessory=False),
        f'yukkuri scenario kin {sel("mom_blind")} {sel("kid_blind")} false',
        yk('reimu', 0, 5, 'mom_sees', yaw=90, label='凶悍亲油·智力80', intelligence=80, friendliness=0, boldness=95, self_control=0, **pair_ready()),
        yk('chen', 3, 5, 'kid_sees', stage='child', nutrition=90, energy=95, yaw=-90, accessory=False),
        f'yukkuri scenario kin {sel("mom_sees")} {sel("kid_sees")} false'],
    env=DAY, note=NEW, vantage=(-8, 0, -90), reads=[('读低智力亲油', f'yukkuri status {sel("mom_blind")} raw'), ('读高智力亲油', f'yukkuri status {sel("mom_sees")} raw'), ('读被驱赶孩子', f'yukkuri status {sel("kid_blind")} raw')])

add('hatless_scorn', 'headwear', '没头饰：被鄙视、被凶的欺负', '没头饰：被鄙视、被凶的欺负',
    '围栏里的灵梦没戴头饰（胆大、友善、健康）：旁观者认不出它，轮流露出蔑视、鼓腮嘲弄、转身冷斥、向旁人低声议论，几轮后变得厌倦冷淡；灵梦先是含泪，被嘲多了就鼓腮回嘴，凶悍的那只会动手欺负。'
    '聪明的橙认得出它，不鄙视也不躲。',
    '约 10–30 秒开始，之后每 30–40 秒一轮；欺负要看运气，约 1–3 分钟', [
        # The pen keeps wandering actors in sight and leaves ground for a retreat.
        *(block(x, 0, z, 'minecraft:oak_fence') for x in range(-3, 4) for z in range(-3, 4) if abs(x) == 3 or abs(z) == 3),
        box(-1, 0, -5, 1, 0, -5, 'minecraft:oak_planks'),
        # Friendly to bystanders, still bold enough to answer back and defend itself after a hit.
        yk('reimu', 0, 0, 'bare', uuid=uid('hatless_scorn', 'bare'), yaw=-90, lead=True, accessory=False, label='胆大失饰者',
           friendliness=70, boldness=95, self_control=15, **pair_ready()),
        yk('alice', 2, -2, 'proud', uuid=uid('hatless_scorn', 'proud'), yaw=90, label='骄傲旁观者',
           intelligence=65, friendliness=50, boldness=65, self_control=70, **pair_ready()),
        yk('reimu', 2, 2, 'friendly', uuid=uid('hatless_scorn', 'friendly'), yaw=90, label='友善旁观者',
           intelligence=45, friendliness=80, boldness=50, self_control=60, **pair_ready()),
        yk('chen', -2, -2, 'timid', uuid=uid('hatless_scorn', 'timid'), yaw=-90, label='胆小旁观者',
           intelligence=45, friendliness=55, boldness=15, self_control=55, **pair_ready()),
        yk('marisa', 2, 0, 'b1', uuid=uid('hatless_scorn', 'b1'), yaw=90, label='凶悍欺负者', friendliness=0, boldness=80, self_control=0, **pair_ready()),
        yk('chen', -2, 1, 'c', yaw=-90, label='高智力', **pair_ready()), set_status('c', 'personality.intelligence', 90)],
    env=DAY, note=NEW, vantage=(0, -5, 0, 23),
    protagonists=['bare', 'b1'], demo_offset=(1.05, 2.00, 1.80),
    reads=[('读失饰者（含欺凌伤口）', f'yukkuri status {sel("bare")} raw'), ('读欺负者', f'yukkuri status {sel("b1")} raw')])

add('hatless_monster', 'headwear', '失饰重伤才像怪物，普通伤不算', '失饰重伤才像怪物，普通伤不算',
    '左后方没有头饰的灵梦脸上有三处凹伤，左前方那只背上有一处很重的凹伤：旁边的油库里都把它们当怪物，害怕躲开。右边远处那只也没有头饰，伤得轻一些、只是没什么血了：大家只是照常鄙视它，不当怪物。',
    '约 10–60 秒；每 30–40 秒来一轮', [
        yk('reimu', 0, -5, 'victim', yaw=-90, lead=True, accessory=False, label='面部三伤', **pair_ready()),
        set_status('victim', 'health.wound_at', 'front:dent:2'),
        set_status('victim', 'health.wound_at', 'front:dent:2'),
        set_status('victim', 'health.wound_at', 'front:dent:2'),
        yk('marisa', 3, -5, 'timid', yaw=90, intelligence=40, **pair_ready()),
        yk('reimu', 0, 5, 'severe', yaw=-90, accessory=False, label='背部严重伤', **pair_ready()),
        set_status('severe', 'health.wound_at', 'back:dent:3'),
        yk('marisa', 3, 5, 'severe_observer', yaw=90, intelligence=40, **pair_ready()),
        yk('reimu', 20, 0, 'single', yaw=-90, accessory=False, label='两处普通伤', **pair_ready()),
        set_status('single', 'health.wound_at', 'front:dent:2'),
        set_status('single', 'health.wound_at', 'back:dent:2'), set_status('single', 'health.health', 3),
        yk('chen', 23, 0, 'observer', yaw=90, intelligence=40, **pair_ready())],
    env=DAY, note=NEW, vantage=(10, 16, 180),
    reads=[('读面部三伤', f'yukkuri status {sel("victim")} raw'), ('读单处严重伤', f'yukkuri status {sel("severe")} raw'),
           ('读左北反应', f'yukkuri status {sel("timid")} raw'), ('读左南反应', f'yukkuri status {sel("severe_observer")} raw'),
           ('读两处普通伤', f'yukkuri status {sel("single")} raw'), ('读普通鄙视', f'yukkuri status {sel("observer")} raw')])

# Two pens with a hedge between them, so that neither pair sees or reaches the other: the timid child has the long pen to run in.
_puff_pens = [
    box(-13, 0, -4, 9, 0, -4, 'minecraft:oak_fence[east=true,west=true]'),
    box(-13, 0, 4, 9, 0, 4, 'minecraft:oak_fence[east=true,west=true]'),
    box(-13, 0, -3, -13, 0, 3, 'minecraft:oak_fence[north=true,south=true]'),
    box(9, 0, -3, 9, 0, 3, 'minecraft:oak_fence[north=true,south=true]'),
    box(0, 0, -4, 0, 1, 4, 'minecraft:oak_leaves[persistent=true]'),
]
_puff_pairs = []
for _i, (_x, _label, _stats) in enumerate((
        (-5, '胆小子油', dict(stage='child', friendliness=(30, 70), boldness=(5, 30), self_control=60)),
        (3, '成体', dict(friendliness=(0, 95), boldness=(50, 95), self_control=(0, 60))))):
    _puff_pairs += [
        yk('reimu', _x, 0, f'puff_target{_i}', uuid=uid('puff_response', f'puff_target{_i}'), label=_label, accessory=False,
           yaw=-90, nutrition=90, energy=95, lead=_i == 0, **_stats),
        yk('marisa', _x + 3, 0, f'puff_source{_i}', label='凶悍的制裁者', yaw=90,
           intelligence=30, friendliness=0, boldness=95, self_control=0, **pair_ready())]
add('puff_response', 'headwear', '被噗咕：逃、缩一下、回嘴或反击', '被噗咕：逃、缩一下、回嘴或反击',
    '两个围栏各有一只没了头饰的灵梦和一只凶悍的魔理沙，中间隔着树篱。魔理沙认出它没有头饰后鼓脸宣告制裁。左边的胆小子油个头小，多半转身逃到围栏另一头；'
    '右边的成体每次重开性格都不同，会缩一下、鼓脸回嘴或冲上去反击。',
    '约 1–3 分钟；魔理沙没宣告时重开', _puff_pens + _puff_pairs,
    env=DAY, vantage=(-2, 13, 180, 22),
    reads=[(f'读{label}的回应', f'yukkuri status {sel(f"puff_target{i}")} raw') for i, label in enumerate(('子油', '成体'))])
# ---- species traits and rare forms
add('species_fatigue', 'species', '妖梦、灵梦、帕琪体力消耗对照', '妖梦、灵梦、帕琪体力消耗对照',
    '妖梦、灵梦和帕秋莉各在一格玻璃间里，身边都有两个苹果。同样长的时间里妖梦饿得最慢、帕秋莉最快，用望远镜比较三只的营养和精力。',
    '约 3 分钟；可在「实用」页加速', [
        box(-3, 0, -4, -3, 2, 4, 'minecraft:glass'), box(3, 0, -4, 3, 2, 4, 'minecraft:glass'),
        *[command for species,dx,name,label in (('myon',-7,'myon','妖梦·0.9'),('reimu',0,'neutral','灵梦·1'),('patchouli',7,'frail','帕秋莉·1.25'))
          for command in (yk(species,dx,0,name,label=label,nutrition=100,energy=95,lead=name=='myon'),item('minecraft:apple',2,dx,2))]],
    env=DAY, spot='race', vantage=(0, 12),
    reads=[(label,f'yukkuri status {sel(name)} raw') for name,label in
           (('myon','读妖梦代谢'),('neutral','读中性代谢'),('frail','读体弱代谢'))])

add('shell_snap', 'species', '螺壳魔理沙受惊缩壳、慢慢探头', '螺壳魔理沙受惊缩壳、慢慢探头',
    '草地上一只成体螺壳魔理沙和她的赤油。打她一下，她猛地缩进壳里，壳扣到地上；过一会先抬起一条缝往外看，左右看一圈，没事了才松口气站起来。',
    '约 10 秒，可反复打', [
        yk('marisa', 0, 0, 'shell', yaw=180, lead=True, form='SHELL_MARISA', label='螺壳魔理沙', uuid=uid('shell_snap', 'shell'), **pair_ready()),
        yk('marisa', 2, 1, 'little', yaw=180, stage='baby', form='SHELL_MARISA', label='赤油', childhood='Version:2,Newborn:0b',
           kin=kin_of(Mother=uid('shell_snap', 'shell')))],
    env=DAY, vantage=(0, 5),
    reads=[('读螺壳魔理沙', f'yukkuri status {sel("shell")} raw')],
    smoke=dict(ticks=700, commands=[(98, f'execute at {sel("shell")} positioned ~ ~ ~-1.6 run yukkuri scenario tool_operator enter'),
                                    (100, f'damage {sel("shell")} 1 minecraft:player_attack by {OPERATOR}')],
               expect=[r'\[shell\][^\n]* retraction active=true reason=fright[\s\S]*\[shell\][^\n]* retraction active=false reason=emerged'],
               forbid=[r'\[body\][^\n]* invariant']))

add('shell_life', 'meadow', '螺壳与本体两套生命值', '螺壳与本体两套生命值',
    '一只成体螺壳魔理沙面对前方。先从正面打脸，只有本体掉血、壳完好；再连续打在壳上，只有壳掉耐久并依次变成破损 1、2、3 级（伴有敲壳声、碎屑与受惊缩壳发抖），归零后直接碎裂消失、没有碎片可拼合，她也按失饰处理。',
    '约 28 秒', [
        yk('marisa', 0, 0, 'shell', yaw=180, lead=True, form='SHELL_MARISA', label='螺壳魔理沙',
           boldness=70, self_control=70, nutrition=90, energy=90, hygiene=80)],
    env=DAY, vantage=(0, 4.5),
    reads=[('读螺壳魔理沙', f'yukkuri status {sel("shell")} raw')],
    smoke=dict(ticks=580, commands=[
        (10, f'execute at {sel("shell")} positioned ~ ~0.22 ~-1.1 run summon minecraft:arrow ~ ~ ~ {{Motion:[0.0d,0.0d,1.2d],damage:2.0d}}'),
        (116, 'yukkuri scenario tool_operator leave'),
        (118, f'execute at {sel("shell")} positioned ~ ~ ~-1.6 run yukkuri scenario tool_operator enter'),
        (120, f'damage {sel("shell")} 4 minecraft:player_attack by {OPERATOR}'),
        (218, f'execute at {sel("shell")} positioned ~ ~ ~-1.6 run yukkuri scenario tool_operator move'),
        (220, f'damage {sel("shell")} 4 minecraft:player_attack by {OPERATOR}'),
        (318, f'execute at {sel("shell")} positioned ~ ~ ~-1.6 run yukkuri scenario tool_operator move'),
        (320, f'damage {sel("shell")} 4 minecraft:player_attack by {OPERATOR}'),
        (418, f'execute at {sel("shell")} positioned ~ ~ ~-1.6 run yukkuri scenario tool_operator move'),
        (420, f'damage {sel("shell")} 4 minecraft:player_attack by {OPERATOR}'),
        (460, 'yukkuri scenario tool_operator leave')],
               expect=[
                   r'\[body\][^\n]* accepted damage cause=arrow',
                   r'\[headwear\][^\n]* shell struck[^\n]* grade=0 -> 1',
                   r'\[headwear\][^\n]* shell struck[^\n]* grade=1 -> 2',
                   r'\[headwear\][^\n]* shell struck[^\n]* grade=2 -> 3',
                   r'\[headwear\][^\n]* shell shattered[^\n]* shards=0'],
               forbid=[r'\[body\][^\n]* invariant', r'\[headwear\][^\n]* accessory destroyed']))

add('shell_water', 'meadow', '螺壳魔理沙水下生活与水边往返', '螺壳魔理沙水下生活与水边往返',
    '两格深的小水塘长着水草、荷叶，东岸有花和浆果丛。两只螺壳魔理沙在水下：一只饿着啃水底海草、发出含糊气泡声并冒泡泡，一只困了直接在水底睡着；第三只吃饱后从东岸自己走回水里，全程不掉血、不化、不溺水。',
    '约 1 分钟', [
        box(-6, -2, -3, -1, -1, 3, 'minecraft:water'),
        box(-1, -2, -3, -1, -2, 3, 'minecraft:sand'),
        box(-4, -2, -1, -4, -2, -1, 'minecraft:seagrass'),
        box(-3, -2, 0, -3, -2, 0, 'minecraft:seagrass'),
        box(-2, -2, 1, -2, -2, 1, 'minecraft:seagrass'),
        box(-5, -2, 0, -5, -2, 0, 'minecraft:seagrass'),
        box(-3, -2, 2, -3, -2, 2, 'minecraft:seagrass'),
        box(-4, -2, 2, -4, -2, 2, 'minecraft:seagrass'),
        box(-5, 0, -2, -5, 0, -2, 'minecraft:lily_pad'),
        box(1, 0, -2, 1, 0, -2, 'minecraft:dandelion'),
        box(1, 0, 2, 1, 0, 2, 'minecraft:sweet_berry_bush[age=3]'),
        yk('marisa', -3, 0, 'eater', yaw=90, lead=True, form='SHELL_MARISA', label='觅食螺壳', uuid=uid('shell_water', 'eater'),
           boldness=55, attachment=55, nutrition=30, energy=90, hygiene=90),
        yk('marisa', -5, 1, 'sleeper', yaw=90, form='SHELL_MARISA', label='眠螺壳', uuid=uid('shell_water', 'sleeper'),
           boldness=50, attachment=50, nutrition=85, energy=12, hygiene=90),
        yk('marisa', 2, 0, 'walker', yaw=90, form='SHELL_MARISA', label='岸边螺壳', uuid=uid('shell_water', 'walker'),
           boldness=65, attachment=65, nutrition=90, energy=90, hygiene=90)],
    env=DAY, vantage=(-2, 7),
    reads=[('读觅食螺壳', f'yukkuri status {sel("eater")} raw'),
           ('读眠螺壳', f'yukkuri status {sel("sleeper")} raw'),
           ('读岸边螺壳', f'yukkuri status {sel("walker")} raw')],
    smoke=dict(ticks=1800,
               expect=[
                   rf'\[forage\][^\n]*uuid={_uuid_text("shell_water", "eater")} [^\n]* gathered item=minecraft:seagrass\b',
                   rf'\[sleep\][^\n]*uuid={_uuid_text("shell_water", "sleeper")} [^\n]* begin source=',
                   rf'\[aquatic\][^\n]*uuid={_uuid_text("shell_water", "walker")} [^\n]* shell_water enter done\b'],
               forbid=[
                   r'\[body\][^\n]* invariant\b',
                   r'\[body\][^\n]* death settled into remains',
                   r'\[body\][^\n]* cause=drown',
                   r'\[needs\][^\n]* soaking damage',
                   r'\[water\][^\n]* escape start',
                   r'\[water\][^\n]* phase\.STRUGGLE'],
               readout=[f'yukkuri status {sel(n)} raw' for n in ('eater', 'sleeper', 'walker')]))

add('myon_stick', 'species', '妖梦捡木棍或折树枝当剑', '妖梦捡木棍或折树枝当剑',
    '两只还没有楼观剑的妖梦：右边脚下有根木棍，马上捡起来当楼观剑，很开心；左边只有一棵树，过一阵从树上折一根（平均约 20 秒）。两只口癖不同',
    '立即／约 20 秒', [
        yk('myon', -4, 0, 'm1', yaw=180, lead=True, extra=MYON % ('miyo', '0b'), **pair_ready()), item('minecraft:stick', 1, -4, 0, name='stick'),
        yk('myon', 4, 0, 'm2', yaw=180, extra=MYON % ('kinbao', '0b'), **pair_ready()),
        box(6, 0, 1, 6, 3, 1, 'minecraft:oak_log'), box(5, 3, 0, 7, 4, 2, 'minecraft:oak_leaves[persistent=true]', 'keep')],
    env=DAY, spot='race', note=NEW, vantage=(0, 10), reads=[('读折枝妖梦', f'yukkuri status {sel("m2")} raw')],
    smoke=dict(ticks=1800, expect=[r'\[myon\][^\n]* kanroken acquired[\s\S]*\[myon\][^\n]* kanroken acquired', r'\[myon\][^\n]* twig pull '],
               forbid=[r'\[body\][^\n]* invariant']))

add('rare_forms', 'species', '稀有形态：长尾橙、红眼妖梦等', '稀有形态：长尾橙、红眼妖梦等',
    '从右到左：普通橙、长尾橙、圆尾橙；普通妖梦、红眼妖梦；普通魔理沙、暖桌魔理沙。长尾、圆尾只是外观；红眼妖梦被聚落成员看见是凶兆；暖桌魔理沙的冬夏另有两个场景',
    '随意', [
        yk('chen', -9, 0, 'chen', yaw=180, lead=True, label='普通橙', **pair_ready()),
        yk('chen', -6, 0, 'longtail', yaw=180, form='LONGTAIL_CHEN', label='长尾橙', **pair_ready()),
        yk('chen', -3, 0, 'roundtail', yaw=180, form='ROUNDTAIL_CHEN', label='圆尾橙', **pair_ready()),
        yk('myon', 0, 0, 'myon', yaw=180, label='妖梦', **pair_ready()),
        yk('myon', 3, 0, 'redeye', yaw=180, form='REDEYE_MYON', label='红眼妖梦', **pair_ready()),
        yk('marisa', 6, 0, 'marisa', yaw=180, label='魔理沙', **pair_ready()),
        yk('marisa', 9, 0, 'kotatsu', yaw=180, form='KOTATSU_MARISA', label='暖桌魔理沙', **pair_ready())],
    env=DAY, spot='lineup', note=NEW, vantage=(0, 8), reads=[('读红眼妖梦', f'yukkuri status {sel("redeye")} raw')])


def _snow_pen(x1, x2, z):
    """A fence ring inside the snow patch: beyond its edge lies a milder biome, and a chilled body would walk there for warmth."""
    return [box(x1, 0, -z, x2, 0, -z, 'minecraft:oak_fence'), box(x1, 0, z, x2, 0, z, 'minecraft:oak_fence'),
            box(x1, 0, -z, x1, 0, z, 'minecraft:oak_fence'), box(x2, 0, -z, x2, 0, z, 'minecraft:oak_fence')]


def kotatsu(sid, title, hint, biome, watch, roofed=False):
    lines = [f'fillbiome ~-12 56 ~-12 ~12 100 ~12 {biome}']
    if roofed:
        lines += [*shed(-4, 5), *shed(6, 5)]
    rest = 0 if roofed else 1200
    lines += [yk('marisa', 0, 0, 'kotatsu', yaw=180, lead=True, form='KOTATSU_MARISA', label='暖桌魔理沙', rest_wait=rest, **pair_ready()),
              yk('marisa', 3, 0, 'plain', yaw=180, label='普通魔理沙', rest_wait=rest, **pair_ready())]
    if roofed:
        lines += [home('kotatsu', -4, 5), home('plain', 6, 5)]
    season = '夏' if roofed else '冬'   # the summer kotatsu sleeps under its shed
    add(sid, 'species', title, hint, watch, '约 1–3 分钟', lines, env=DAY, spot='kotatsu', note=NEW, vantage=(0, 12),
        reads=[(f'读暖桌（{season}）', f'yukkuri status {sel("kotatsu")} raw'), (f'读对照（{season}）', f'yukkuri status {sel("plain")} raw')],
        smoke=dict(ticks=2400, expect=[], forbid=[r'\[body\][^\n]* invariant']))


add('kotatsu_winter', 'species', '暖桌魔理沙的蘑菇煲', '暖桌魔理沙的蘑菇煲',
    '雪原围栏里三只：暖桌魔理沙开着暖（桌板下的发热框和被子里子像萤石一样亮，照亮脚边的雪地），旁边饿着的普通魔理沙和嘴馋的灵梦凑在她身边取暖。她吃得够饱时桌上慢慢长出一口冒热气的蘑菇煲，大约一分钟煮好：别的油走到桌前看着，开口讨或者抢，跳起来从锅里叼一口，在旁边吃，锅里跟着见底；拿空碗右键她或锅也能舀走，空手对准熟锅右键也能直接连碗拿走（吃后留碗）。她快饿时火变小变暗，再饿就熄了、自己也冷',
    '约 2–3 分钟', [
        'fillbiome ~-12 56 ~-12 ~12 100 ~12 minecraft:snowy_plains', *_snow_pen(-6, 6, 4),
        yk('marisa', 0, 0, 'kotatsu', yaw=180, lead=True, form='KOTATSU_MARISA', label='暖桌魔理沙', nutrition=100, energy=95),
        yk('marisa', 2, 0, 'plain', yaw=90, label='饿着的魔理沙', nutrition=40, energy=95, friendliness=75, self_control=75),
        yk('reimu', -3, 0, 'greedy', yaw=-90, label='嘴馋的灵梦', nutrition=55, energy=95, friendliness=10, self_control=15, boldness=80)],
    env=DAY, spot='kotatsu', note=NEW, vantage=(0, 9),
    reads=[('读暖桌', f'yukkuri status {sel("kotatsu")} raw'), ('读魔理沙', f'yukkuri status {sel("plain")} raw'),
           ('读灵梦', f'yukkuri status {sel("greedy")} raw')],
    demo_offset=(-1.35, 1.4, 1.75), demo_ticks=2500,
    smoke=dict(ticks=2800, commands=[(2150, 'time set 18000')],
               expect=[r'\[kotatsu\][^\n]* stew ripe ', r'\[kotatsu\][^\n]* stew (?:shared|snatched|eaten|refused)'],
               forbid=[r'\[body\][^\n]* invariant', r'\[meal\][^\n]* container_returned item=minecraft:mushroom_stew']))
kotatsu('kotatsu_summer', '暖桌魔理沙在沙漠躲热', '暖桌魔理沙在沙漠躲热', 'minecraft:desert',
        '沙漠：暖桌魔理沙嫌热，白天也回棚下睡（先避暑）；普通魔理沙照常活动，不另说话', roofed=True)

# The broken table: wrapped in the quilt and freezing. Two of them, far apart: one is left alone in the snow and dies of it,
# the other gets a fire and lives.
_broken = {k: uid('kotatsu_broken', k) for k in ('alone', 'saved')}
add('kotatsu_broken', 'meadow', '被炉坏了的魔理沙', '被炉坏了的魔理沙',
    '雪地上两个围栏里各一只暖桌魔理沙，几秒后桌板碎掉：都裹着剩下的被子喊冷、越缩越紧。左边那只一直没人管，约两分钟冻死；右边那只身边生起营火，暖过来活着。'
    '运输篮把它装到暖处、和家人挤在暖窝里、给它换一张完好的被炉或把碎片还给它，也能救回来',
    '约 2–3 分钟', [
        'fillbiome ~-12 56 ~-12 ~12 100 ~12 minecraft:snowy_plains', *_snow_pen(-9, -3, 3), *_snow_pen(3, 9, 3),
        yk('marisa', -6, 0, 'broken', uuid=_broken['alone'], yaw=180, lead=True, form='KOTATSU_MARISA', label='没人管', nutrition=80, energy=95),
        yk('marisa', 6, 0, 'saved', uuid=_broken['saved'], yaw=180, form='KOTATSU_MARISA', label='有营火', nutrition=80, energy=95)],
    env=DAY, late=[set_status('broken', 'accessory.state', 'shatter'), set_status('saved', 'accessory.state', 'shatter')],
    note=NEW, vantage=(0, 14),
    reads=[('读没人管的', f'yukkuri status {sel("broken")} raw'), ('读有营火的', f'yukkuri status {sel("saved")} raw')],
    smoke=dict(ticks=3400, commands=[(500, f'execute at {sel("saved")} run setblock ~2 ~ ~ minecraft:campfire')],
               expect=[r'\[headwear\][^\n]* accessory destroyed ', r'\[kotatsu\][^\n]* broken and cold wrapped=true',
                       rf'\[temperature\][^\n]* uuid={_uuid_text("kotatsu_broken", "alone")} [^\n]* freeze death '],
               forbid=[r'\[body\][^\n]* invariant', rf'\[temperature\][^\n]* uuid={_uuid_text("kotatsu_broken", "saved")} [^\n]* freeze death '],
               allow_fate=[dict(kind='death', who=f'uuid={_uuid_text("kotatsu_broken", "alone")} ', match=r'cause=freeze\b',
                                why='the broken one nobody warms is meant to freeze')]))

# A clear cold (autumn taiga) noon on the kotatsu plot with no heat source: the chilled one settles in its own sunny spot.
add('sunbathe', 'species', '寒冷晴天怕冷的魔理沙晒太阳', '寒冷晴天怕冷的魔理沙晒太阳',
    '寒冷的针叶林，晴天正午，附近没有火和暖桌：普通魔理沙觉得冷，走到阳光下停住、压扁闭眼、脸朝上晒太阳，晒暖了再圆回来，之后约一分钟不再找太阳。阴天、下雨、夜里和树荫下都不晒',
    '约 10–30 秒', [
        'fillbiome ~-12 56 ~-12 ~12 100 ~12 minecraft:taiga',
        box(-4, 0, -3, -4, 3, -3, 'minecraft:spruce_log'), box(-6, 4, -5, -2, 5, -1, 'minecraft:spruce_leaves[persistent=true]', 'keep'),
        yk('marisa', 0, 1, 'basker', yaw=180, lead=True, **pair_ready())],
    env=DAY, spot='kotatsu', note=NEW, vantage=(0, 8),
    reads=[('读晒太阳', f'yukkuri status {sel("basker")} raw')],
    capture=dict(shots=(1, 40, 200, 400, 600), sequences=((40, 600, 6),), follow='@e[tag=scn_basker,limit=1]', offset=(0, .9, 2.8)),
    smoke=dict(ticks=900, expect=[r'\[temperature\][^\n]* refuge route selected warming=true [^\n]*sun=true',
                                  r'\[temperature\][^\n]* refuge stopped warming=true sun=true [^\n]*restTicks=(?:1\d\d|[2-9]\d\d)'],
               forbid=[r'\[body\][^\n]* invariant\b']))

add('patchouli_vomit', 'species', '饿帕琪狼吞后呕吐', '饿帕琪狼吞后呕吐',
    '四只饿坏的帕琪面前各有苹果：饿极狼吞或两餐挨太近时，差不多每两三次有一次把馅吐出来（苦着脸）；同样饿的灵梦照常吃',
    '约 10–60 秒', [
        *[yk('patchouli', -4 + 2 * i, 0, f'p{i}', yaw=180, lead=i == 0, nutrition=10, energy=95) for i in range(4)],
        *[item('minecraft:apple', 3, -4 + 2 * i, 2, name=f'apple{i}') for i in range(4)],
        yk('reimu', 6, 0, 'reimu', yaw=180, nutrition=10, energy=95), item('minecraft:apple', 3, 6, 2, name='apple_r')],
    env=DAY, spot='patchouli', note=NEW, vantage=(0, 10), reads=[('读帕琪', f'yukkuri status {sel("p0")} raw')])

add('chen_speed', 'species', '橙和灵梦赛跑抢苹果', '橙和灵梦赛跑抢苹果',
    '同样饿的橙和灵梦离一个苹果一样远：橙跑得快，先到',
    '约 10 秒，可再按一次', [
        yk('chen', -3, -3, 'chen', yaw=180, lead=True, nutrition=30, energy=95),
        yk('reimu', 3, -3, 'reimu', yaw=180, nutrition=30, energy=95),
        item('minecraft:apple', 1, 0, 3)],
    env=DAY, spot='race', note=NEW, vantage=(0, 10), reads=[('读橙速度', f'yukkuri status {sel("chen")} raw')])

add('marisa_sumo', 'species', '魔理沙相扑，总赢帕琪和橙', '魔理沙相扑，总赢帕琪和橙',
    '三对要好的成体，一开场就开始相扑，之后还会靠近、推挤、分胜负、歇一会儿再来。魔理沙对帕琪、魔理沙对橙时，总是魔理沙把对方推出去',
    '首局立即；之后约 10–60 秒', [
        yk('marisa', -8, 0, 'm1', yaw=-90, lead=True, **pair_ready()), yk('marisa', -6, 0, 'm2', yaw=90, **pair_ready()),
        yk('marisa', -1, 0, 'm3', yaw=-90, **pair_ready()), yk('patchouli', 1, 0, 'pa', yaw=90, **pair_ready()),
        yk('marisa', 6, 0, 'm4', yaw=-90, **pair_ready()), yk('chen', 8, 0, 'ch', yaw=90, **pair_ready()),
        *[f'yukkuri scenario bond {sel(a)} {sel(b)}' for a, b in (('m1', 'm2'), ('m3', 'pa'), ('m4', 'ch'))],
        *[f'yukkuri scenario sumo {sel(a)} {sel(b)}' for a, b in (('m1', 'm2'), ('m3', 'pa'), ('m4', 'ch'))]],
    env=DAY, spot='sumo', note=NEW, vantage=(0, 10))

add('sumo_edge', 'species', '背后是水的相扑', '水边相扑',
    '魔理沙和帕琪在水边相扑：帕琪背后是水，魔理沙背后是石墙。头两下只是往后一晃，最后一下才被推得远；滑到水边就一屁股坐住，撞到墙就停下，谁也不会被推进水里。分出胜负后两只先面对面喘一会儿，才得意或泄气',
    '首局立即；之后约 10–60 秒', [
        # One block of dry ground round either body: a bout opens nowhere narrower.
        box(3, -1, -3, 6, -1, 3, 'minecraft:water'), box(-4, 0, -3, -4, 0, 3, 'minecraft:cobblestone'),
        yk('marisa', -1, 0, 'm', yaw=-90, lead=True, **pair_ready()), yk('patchouli', 1, 0, 'pa', yaw=90, **pair_ready()),
        f'yukkuri scenario bond {sel("m")} {sel("pa")}', f'yukkuri scenario sumo {sel("m")} {sel("pa")}'],
    env=DAY, spot='sumo', note=NEW, vantage=(0, 6), protagonists=['m', 'pa'])

# Alice's housekeeping needs the forage field's burrow
_ac = {k: uid('alice_chores', k) for k in ('alice', 'reimu')}
add('alice_chores', 'forage', '爱丽丝和灵梦一起做家务', '爱丽丝和灵梦一起做家务',
    '同一个空洞里住着一对伴侣爱丽丝和灵梦（没有孩子，不外出）：两只都会割草、铺窝、捡垫料、清理污物；爱丽丝做家务快一半',
    '约 3 分钟对比', [
        yk('alice', 0, 3, 'alice', uuid=_ac['alice'], yaw=180, lead=True, kin=kin_of(Partner=_ac['reimu']), nutrition=90, energy=95),
        yk('reimu', 2, 3, 'reimu', uuid=_ac['reimu'], yaw=180, kin=kin_of(Partner=_ac['alice']), nutrition=90, energy=95)],
    late=[f'yukkuri scenario home {sel(n)} ~ ~ ~-1' for n in ('alice', 'reimu')],
    env=DAY, spot='forage', vantage=(0, 16), note=NEW,
    reads=[('读爱丽丝家务', f'yukkuri status {sel("alice")} raw'), ('读灵梦家务', f'yukkuri status {sel("reimu")} raw')])

# ---- home declaration: one real opening, with an open-door control for the same caller.
def home_pane_result(window):
    protected = window.find('HOME_PANE_GRIEF_OFF_CHECK')
    if protected < 0 or 'start id=bash' in window[:protected]:
        return 'mobGriefing=false window missing or allowed a bash'
    if 'HOME_PANE_FULL_GLASS_INTACT' not in window:
        return 'full glass did not survive'
    hits = re.findall(r'\[action\][^\n]* hit id=bash block=([^\n]*?) hits=(\d+)', window)
    broken = re.findall(r'\[action\][^\n]* break id=bash block=([^\n]*?) hits=(\d+)', window)
    if len(broken) != 1:
        return f'expected one broken pane, observed {len(broken)}'
    if not hits or max(int(n) for _, n in hits) != int(broken[0][1]):
        return 'break was not preceded by its real strokes'
    if any(block != broken[0][0] for block, _ in hits):
        return 'strokes and break name different panes'
    if window.find('GATHER -> HOLD') < window.find('break id=bash'):
        return 'claim declared before opening its route'
    if re.search(r'\[action\][^\n]* start id=bash', window[window.find('break id=bash') + 1:]):
        return 'a second bash started after the one opening was enough'


# The glass door is one pane column set in iron bars of the same face: an adult's brim, side hair and hat are wider and
# taller than one block, so at impact they meet that common face instead of entering stone jambs and a lintel.
for _sid, _window, _title in (
        ('home_pane', ('fill ~-2 ~ ~3 ~1 ~1 ~3 minecraft:iron_bars', 'fill ~ ~ ~3 ~ ~1 ~3 minecraft:glass_pane'),
         '成体撞碎玻璃板，入屋宣言'),
        ('home_open', ('setblock ~ ~ ~3 minecraft:air',), '野生一家进入敞口空屋宣言')):
    _bold, _timid = uid(_sid, 'bold'), uid(_sid, 'timid')
    add(_sid, 'forage', _title, _title,
        '野生的大胆魔理沙带着成年、胆小的女儿灵梦来到一间空石屋前，想在里面安家。' +
        ('入口装着玻璃板：魔理沙走近、转正，一次次用身体撞上去，出现裂纹和碎屑，撞碎后才进屋宣布这是自己的家。女儿过来安抚时它停一下，再接着撞；旁边那块整的玻璃一直完好。女儿随后跟进去。'
         if _sid == 'home_pane' else '入口敞着：魔理沙走进去看一圈，宣布这是自己的家，女儿随后跟进去。'),
        '约 10–60 秒', [
            'fill ~-6 ~ ~-6 ~6 ~5 ~10 minecraft:air',
            'fill ~-3 ~-1 ~-3 ~3 ~2 ~3 minecraft:stone_bricks hollow',
            'setblock ~ ~ ~ minecraft:crafting_table',
            *_window,
            'setblock ~2 ~ ~3 minecraft:glass',
            yk('marisa',0,6,'bold',uuid=_bold,yaw=180,lead=True,boldness=100,**pair_ready()),
            yk('reimu',2,7,'timid',uuid=_timid,yaw=180,boldness=0,kin=kin_of(Mother=_bold),**pair_ready())],
        late=['yukkuri homeclaim start'], env=DAY, spot='graze', vantage=(0,11,180),
        reads=[('读家园阶段','yukkuri homeclaim status'),('读两只状态','yukkuri status @e[type=#mcylab:yukkuri,distance=..24] raw')],
        smoke=dict(ticks=1200, expect=[r'\[home-claim\][^\n]* GATHER -> HOLD'] +
                   ([r'\[action\][^\n]* start id=bash',r'\[action\][^\n]* hit id=bash',
                     r'\[home\][^\n]* pane opened block=.* hits='] if _sid=='home_pane' else []),
                   forbid=[r'\[body\][^\n]* invariant',r'family_collapsed',r'never_arrived'],
                   **({'verify':home_pane_result,
                       'commands':[(1,'gamerule mobGriefing false'),
                                   (10,'yukkuri homeclaim start'),
                                   (20,'execute if block ~ ~ ~3 minecraft:glass_pane run say HOME_PANE_GRIEF_OFF_CHECK'),
                                   (21,'gamerule mobGriefing true'),
                                   (1190,'execute if block ~2 ~ ~3 minecraft:glass run say HOME_PANE_FULL_GLASS_INTACT')]}
                      if _sid=='home_pane' else {})),
        # Fixed world views: the outside profile runs along the glass in front of the bars, clear of the stone;
        # the inside three-quarter view keeps crack stages in front of the actor; the far inside corner sees the window and
        # the declaration spot together. Never follows its yaw.
        capture=(dict(shots=(40,120,200,400,800,1200), sequences=((40,1200,8),), observe=False,
                      views={'side':dict(position=(-1.9,.6,3.8),look_at=(.5,.6,3.8),
                                         criteria='侧面约两格，检查魔理沙身体与帽檐不穿玻璃、蓄力、撞击接触和反冲。'),
                             'crack':dict(position=(-1.0,.85,1.7),look_at=(.5,.65,3.5625),
                                          criteria='看清撞击后裂纹增长，安慰期间裂纹保留，碎开一块玻璃板、真实进入空屋。'),
                             'home':dict(position=(2.6,1.3,-1.9),look_at=(.5,.4,.6),
                                         criteria='屋内远角同时看到窗和宣言处：破窗后魔理沙真实进屋，在工作台旁宣言。')}) if _sid=='home_pane'
                 else dict(shots=(40,80,120,200,400), sequences=((40,200,4),))))

# ---- colony rules: a village that is sure to have a leader (village_led), on the colony field's west plot
COLONY = BY_ID['colony']
COLONY_LEAD = '@e[tag=scn_lead,distance=..70]'

_mold_colony_x, _mold_colony_z = COLONY.spots['colony']
_mold_outer_den, _ = den(_mold_colony_x, _mold_colony_z + 28)
add('colony_mold_exile', 'colony', '聚落驱逐油霉成员', '聚落驱逐油霉成员',
    '看附近成员发现油霉后鼓脸施压，患病成员含泪转身、回头道别，离开聚落的日常活动范围后回来央求一次，再次受拒。',
    '约 1–2 分钟', [
        *_mold_outer_den,
        # The two residents live beside the plaza: a village whose members have homes keeps someone there to turn the sick one away again.
        *shed(-6, -3), *shed(6, -3),
        box(-8, 0, 8, 8, 0, 25, 'minecraft:short_grass', 'keep'),
        yk('patchouli', -2, 0, 'leader', label='族长', also=('mold_colony_member',), **pair_ready()),
        yk('chen', 0, 1, 'witness', yaw=0, label='近处成员', also=('mold_colony_member',),
           friendliness=24, boldness=32, skills={'mold_lore': 2}, **pair_ready()),
        # More than four blocks off: nobody can draw it into a sumo in the same moment its mould is first seen.
        yk('marisa', 0, 5.5, 'molded', lead=True, label='患油霉的成员', also=('mold_colony_member',),
           attachment=70, boldness=35, self_control=60, **pair_ready()),
        f'yukkuri scenario community {sel("leader")} {sel_all("mold_colony_member")}',
        *[f'yukkuri scenario bond {sel(n)} {sel("molded")}' for n in ('leader', 'witness')],
        set_status('molded', 'health.mold', 5)],
    late=[f'yukkuri scenario home {sel("leader")} ~-6 ~ ~-3', f'yukkuri scenario home {sel("witness")} ~6 ~ ~-3'],
    give=['mcyukkuri:mold_remover'], env=DAY, spot='colony', vantage=(0, 24, 180, 12),
    note='等成员回头被拒后，可用去霉药，再看认识它的成员是否友好接纳。',
    reads=[('读成员名册', 'yukkuri settlement info'),
           ('读患病成员与住所', f'yukkuri status {sel("molded")} raw')])


def colony_loss_prompt(sid, members_read, rules_read):
    """A player-chosen, real death after the colony has reached the phase being observed."""
    x, z = COLONY.spots['colony']
    kill = f'/execute positioned {x}.0 {FEET} {z}.0 run kill @e[tag=scn_lead,distance=..140,limit=1,sort=nearest]'
    controls = [
        {'text': '要核验族长死亡后的交接，请先观察当前组织或行军阶段，再点 ', 'color': 'gray'},
        {'text': '[杀死族长]', 'color': 'red', 'bold': True,
         'clickEvent': {'action': 'run_command', 'value': kill}},
        {'text': '；随后点 ', 'color': 'gray'},
        {'text': '[读全体身份与实际Goal]', 'color': 'aqua',
         'clickEvent': {'action': 'run_command', 'value': f'/function mcylab:read/{sid}_{members_read}'}},
        {'text': ' 和 ', 'color': 'gray'},
        {'text': '[读族规、公仓与继任]', 'color': 'gold',
         'clickEvent': {'action': 'run_command', 'value': f'/function mcylab:read/{sid}_{rules_read}'}}
    ]
    if sid == 'colony_ration':
        controls += [{'text': '。若当天已盘点，族长死亡后点 ', 'color': 'gray'},
                     {'text': '[下一天同一时刻]', 'color': 'yellow',
                      'clickEvent': {'action': 'run_command', 'value': '/time add 24000'}}]
    return 'tellraw @s ' + json.dumps(controls, ensure_ascii=False, separators=(',', ':'))


def colony(sid, title, hint, watch, wait, late, env=DAY, lines=(), note='', reads=(), leader_loss=False, village='village_led'):
    reads = list(reads)
    controls = []
    if leader_loss:
        indexes = []
        for caption, command in [('读全体成员身份与实际Goal', 'yukkuri status @e[type=#mcylab:yukkuri,distance=..110] raw'),
                                 ('读族规、公仓与继任', 'yukkuri settlement rules')]:
            index = next((i for i, (_, existing) in enumerate(reads) if existing == command), None)
            if index is None:
                index = len(reads)
                reads.append((caption, command))
            indexes.append(index)
        controls.append(colony_loss_prompt(sid, *indexes))
    population = [f'yukkuri settlement spawn {village} ~ ~ ~',
                  'tag @e[type=mcyukkuri:patchouli,distance=..40,limit=1,sort=nearest] add scn_lead']
    add(sid, 'colony', title, hint, watch, wait,
        [*lines, *population, *controls],
        env=env, spot='colony', vantage=(0, 24, 180, 12), late=late, note=NEW + note, reads=reads, retry='先“清空本场地”再按一次')


def _colony_meadow():
    """A real hunting ground: the leader picks a meadow 32-64 blocks out (CommonHunt.RADIUS), so the ring of the colony plot is
    carpeted with grass wherever the field reaches (only air cells; every clear restores the ground)."""
    px, pz = COLONY.spots['colony']
    x1, x2, z1, z2 = (max(-64, COLONY.x1 + 1 - px), min(64, COLONY.x2 - 1 - px), max(-64, COLONY.z1 + 1 - pz), min(64, COLONY.z2 - 1 - pz))
    rects = [(x1, z1, x2, min(z2, -32)), (x1, max(z1, 32), x2, z2), (x1, max(z1, -31), min(x2, -32), min(z2, 31)), (max(x1, 32), max(z1, -31), x2, min(z2, 31))]
    return [box(a, 0, b, c, 0, d, 'minecraft:short_grass', 'keep') for a, b, c, d in rects if a <= c and b <= d]


colony('colony_hunt', '族长召集狩猎，猎物上缴公仓', '族长召集狩猎，猎物上缴公仓',
       '有族长（帕琪）的村落：2 秒后族长召集大家去狩猎，集合、出发，每只割 6 株草再回来，一部分上缴公仓',
       '约 2–3 分钟', # The leader may be out on her own household trip when first asked (up to about 1200 ticks).
       [Retry('yukkuri settlement rules hunt', COLONY_LEAD, tries=40)],
       lines=_colony_meadow(),
       reads=[('读族规与公仓', 'yukkuri settlement rules')], leader_loss=True)
colony('colony_ration', '黄昏族长给缺粮户分粮', '黄昏族长给缺粮户分粮',
       '黄昏时族长清点公仓：只给自家粮堆不够一天的那户分粮，其余不分',
       '约 1.5 分钟后（家家吃掉一些存粮，才有短缺户）', [Retry('yukkuri settlement rules ration', COLONY_LEAD, first=1800)], env={'time': 'dusk'}, leader_loss=True)
# The empty village 64 blocks east stands on the colony_dest plot.
_migration_young = '@e[type=#mcylab:yukkuri,distance=..40,sort=nearest,limit=4,nbt={YukkuriFamily:{Stage:"BABY"}}]'
_migration_babies = '@e[type=#mcylab:yukkuri,tag=scn_migrant_baby,distance=..110]'
colony('colony_migrate', '族群迁徙：全族搬去东边空村', '族群迁徙：全族搬去东边空村',
       '族长决定迁徙：先商量 30 秒、准备 30 秒，再由先锋（有魔理沙时是魔理沙）先走，其余稍后跟上。看几户亲油怎样把四只赤油带到右边 64 格外的空聚落，到了后怎样认领新窝。',
       '约 2–5 分钟', [f'tag {_migration_young} add scn_migrant_baby',
                       Retry('yukkuri settlement migrate', COLONY_LEAD)],
       lines=['yukkuri settlement site vacant village ~64 ~ ~'],
       note='赤油与亲油同住村里的野生住所。观察先锋是否先到、掉队时是否集合换路，以及亲油在哪儿放下赤油。全体到达地面后才更改聚落中心。',
       reads=[('读迁徙与压力（含先锋）', 'yukkuri settlement rules'),
              ('读族长新住所', 'yukkuri status @e[tag=scn_lead,limit=1,sort=nearest] raw'),
              ('读赤油随迁', f'yukkuri status {_migration_babies} raw'),
              ('读全体成员安置', 'yukkuri status @e[type=#mcylab:yukkuri,distance=..110] raw'),
              ('读新聚落状态', 'execute positioned ~64 ~ ~ run yukkuri settlement site info')],
       leader_loss=True, village='village_led_babies')

# Autonomous family migration: bare ground around the old den, lush meadow ~60 blocks east, one baby that has to be carried; nothing is ordered.
_fm_m, _fm_f, _fm_b = uid('family_migrate', 'mother'), uid('family_migrate', 'father'), uid('family_migrate', 'baby')
_fm_baby_sel = '@e[type=#mcylab:yukkuri,tag=scn_fm_baby,distance=..120]'
add('family_migrate', 'colony', '小家庭自发迁徙：荒地搬去东边草场', '小家庭自发迁徙：荒地搬去东边草场',
    '一家三口住在被啃光的荒地土洞里，没有任何指令。60 格东边有一片有草有水有洞的草场；看父母在空跑、挨饿和空粮后自己决定出发，回头望一眼旧洞、呼唤一声、抱起赤油一起走过去。',
    '用 /tick rate 约 3–5 分钟（不加速约 4–8 分钟）', [
        # Clear edible plants within 30 blocks of the old den so foraging genuinely comes up empty.
        box(-30, 0, -30, 30, 2, 30, 'minecraft:air', 'replace minecraft:short_grass'),
        box(-30, 0, -30, 30, 2, 30, 'minecraft:air', 'replace minecraft:tall_grass'),
        box(-30, 0, -30, 30, 2, 30, 'minecraft:air', 'replace minecraft:fern'),
        box(-30, 0, -30, 30, 2, 30, 'minecraft:air', 'replace minecraft:sweet_berry_bush'),
        # Old earth mound den at (0, 0, -1), doorway facing south (+Z).
        box(-2, 0, -6, 2, 2, -1, 'minecraft:dirt'),
        box(-1, 0, -5, 1, 1, -2, 'minecraft:air'),
        box(0, 0, -1, 0, 1, -1, 'minecraft:air'),
        # Lush meadow ~60 blocks east (on colony_dest): grass, berries, shallow water and a dry cave hollow.
        box(48, 0, -14, 74, 0, 14, 'minecraft:short_grass', 'keep'),
        box(54, 0, -8, 56, 0, -6, 'minecraft:fern', 'replace minecraft:short_grass'),
        block(55, 0, 5, 'minecraft:sweet_berry_bush[age=3]'),
        block(64, 0, -5, 'minecraft:sweet_berry_bush[age=3]'),
        box(62, -1, 6, 65, -1, 8, 'minecraft:water'),
        box(58, 0, -10, 62, 2, -5, 'minecraft:dirt'),
        box(59, 0, -9, 61, 1, -6, 'minecraft:air'),
        box(60, 0, -5, 60, 1, -5, 'minecraft:air'),
        # Family: bold/clever parents and one carried baby (age 18000, past the newborn hold window).
        yk('marisa', -1, 1, 'fm_mother', uuid=_fm_m, lead=True, yaw=0,
           boldness=82, intelligence=78, attachment=28, nutrition=68, energy=100,
           kin=kin_of(Partner=_fm_f)),
        yk('reimu', 1, 1, 'fm_father', uuid=_fm_f, yaw=0,
           boldness=70, intelligence=72, attachment=38, nutrition=68, energy=100,
           kin=kin_of(Partner=_fm_m)),
        yk('reimu', 0, 2, 'fm_baby', stage='baby', uuid=_fm_b, yaw=0,
           boldness=30, friendliness=75, attachment=80, nutrition=85, energy=100,
           kin=kin_of(Mother=_fm_m, Father=_fm_f)),
    ],
    late=[
        f'tag {sel("fm_baby")} add scn_fm_baby',
        f'yukkuri scenario bond {sel("fm_mother")} {sel("fm_father")}',
        *[Retry(f'yukkuri scenario home {sel(n)} ~0 ~0 ~-1', sel(n), tries=1, first=1)
          for n in ('fm_mother', 'fm_father', 'fm_baby')],
    ],
    env=DAY, spot='colony', vantage=(0, 16, 180, 10),
    note=NEW + '无指令触发迁徙；可用 /tick rate 100 加速观察。',
    reads=[('读全家状态', 'yukkuri status @e[type=#mcylab:yukkuri,distance=..120] raw'),
           ('读赤油位置', f'yukkuri status {_fm_baby_sel} raw')])

def _carry_holds(log):
    # Children still held when the window closes, by the tick of their current pickup.
    held = {}
    for tick, event, child in re.findall(r'\[family\][^\n]*? t=(\d+)[^\n]* carry (pickup hold=|put down reason=)[^\n]*?child=([0-9a-f-]{36})', log):
        if event.startswith('pickup'):
            held[child] = int(tick)
        else:
            held.pop(child, None)
    return held


def _carry_outcome_verify(log):
    # A physical refusal may recover after replanning, twice at most for one child.
    refused = re.findall(r'\[family\][^\n]* carry put down refused [^\n]*?child=([0-9a-f-]{36})', log)
    for child in refused:
        if refused.count(child) > 2:
            return f'child {child} exceeded 2 release refusals'
    carried = _carry_holds(log)
    if carried:
        # A later family retrieval or nest-rim recovery can still be under way; measure this child's current hold, not the carrier's first pickup.
        end_tick = int(re.search(r'MCYSMOKE_END_TICK (\d+)', log)[1])
        stuck = {child: end_tick - tick for child, tick in carried.items() if end_tick - tick > 600}
        if stuck:
            return f'children held more than 600 ticks at end: {stuck}'
    return None


# Three real households with their nest, the babies ~8 blocks out: the RETRIEVE carry (ParentCarry.purposeFor), no march needed.
_carry_families = [('marisa', -10, 4, 1.0), ('reimu', 0, 3, 1.0), ('chen', 10, 2, 1.0)]
_carry_lines, _carry_homes = [], []
for _kind, _fx, _n, _size in _carry_families:
    _par = uid('carry_home', _kind)
    _fam = f'Version:2,Initialized:1b,Stage:"ADULT",Age:672000L,Nourishment:672000L,Maturity:336000L,Lifespan:1056000L,AdultScale:{_size}f,Scale:{_size}f'
    _carry_lines += [*shed(_fx, 0), *large_nest(_fx, 0, 'mcyukkuri:large_yukkuri_nest'),
                     yk_on_nest(_kind, _fx, 0, f'{_kind}_parent', large=True, fam=_fam, yaw=0, uuid=_par, lead=_kind == 'reimu', nutrition=95)]
    _carry_homes += [home(f'{_kind}_parent', _fx, 0), home(f'{_kind}_baby', _fx, 0)]
    for _i in range(_n):
        _carry_lines += [yk(_kind, _fx - (_n - 1) / 2 * 1.2 + _i * 1.2, 8, f'{_kind}_baby', stage='baby', uuid=uid('carry_home', f'{_kind}_{_i}'),
                            yaw=180, nutrition=95, kin=f'Mother:{uuid_nbt(_par)}')]

def _carry_verify(log):
    if not re.search(r'\[family\] marisa[^\n]* brim hop child=[0-9a-f-]+ hops=[1-9]\d*\b', log):
        return 'Marisa never completed the brim hop move'
    for walk in re.finditer(r'\[family\] marisa[^\n]* brim hop walk child=([0-9a-f-]{36})\b', log):
        if not re.search(rf'carry pickup hold=brim [^\n]*child={walk[1]}\b', log[walk.end():]):
            return f'brim walk alternative never completed for {walk[1]}'
    # Detect doorway ping-pong, not a later real retrieval with another entry/exit.
    stalled = _bed_walk_verify(log, crossing_window=300) or _carry_outcome_verify(log)
    if stalled:
        return stalled
    grips = {}
    for child, seat in re.findall(r'carry grip child=\d+ uuid=([0-9a-f-]{36})\b[^\n]*brimLocal=\(([^)]+)\)', log):
        grips.setdefault(child, set()).add(seat)
    # A hold still under way at the end is _carry_outcome_verify's to judge.
    held, lowered = _carry_holds(log), set()
    for match in re.finditer(r'carry lowering hold=brim child=([0-9a-f-]{36})\b[^\n]*brimLocal=\(([^)]+)\)', log):
        child, seat = match.groups()
        if child not in grips:
            continue
        if seat not in grips[child]:
            return f'brim-local seat changed for {child}: {grips[child]} -> {seat}'
        if child not in held and not re.search(rf'carry put down [^\n]*hold=brim cause=release [^\n]*child={child}\b', log[match.end():]):
            return f'brim child {child} was not released after lowering'
        lowered.add(child)
    hopped = set(re.findall(r'carry put down [^\n]*hold=brim cause=brim_hop [^\n]*child=([0-9a-f-]{36})\b', log))
    picked = set(re.findall(r'carry pickup hold=brim\b[^\n]*child=([0-9a-f-]{36})\b', log))
    for child in sorted(picked - lowered - hopped - held.keys()):
        return f'brim child {child} was neither lowered by the braid nor hopped off the brim'
    return _carry_chains_verify(log) or _reimu_release_verify(log)


def _carry_chains_verify(log):
    # Distinct initial children carried home; autonomous STAY_HOME returns are checked by END, a hold still under way by _carry_outcome_verify.
    carried, held = set(), _carry_holds(log)
    for kind, _, count, _ in _carry_families:
        for i in range(count):
            child = _uuid_text('carry_home', f'{kind}_{i}')
            pickup = re.search(rf'carry pickup hold=\S+ [^\n]*child={child}\b', log)
            if re.search(rf'carry put down [^\n]*child={child}\b[^\n]*nest=OUTSIDE\b', log):
                return f'initial child {child} released OUTSIDE'
            if pickup:
                released = re.search(rf'carry put down reason=\S+ [^\n]*cause=release [^\n]*child={child}\b[^\n]*nest=(?:INSIDE_SUPPORTED|PARTIAL)\b', log[pickup.end():])
                hopped = re.search(rf'carry put down reason=\S+ [^\n]*cause=brim_hop [^\n]*child={child}\b[^\n]*nest=(?:INSIDE_SUPPORTED|PARTIAL|ON_RIM)\b'
                                   rf'[\s\S]*\[action\][^\n]*uuid={child}\b[^\n]* end id=hop outcome=DONE [^\n]*centre_support=true', log[pickup.end():])
                if not released and not hopped:
                    if child in held:
                        continue
                    return f'initial carried child {child} has no supported nest release'
                carried.add(child)
    return f'fewer than two distinct initial children carried home: {len(carried)}' if len(carried) < 2 else None


def _reimu_release_verify(log):
    # Reimu lets each baby out by her whole mouth_release clip (1.6 s = 32 ticks), not in the first ticks.
    if not re.search(r'\[family\] reimu #[^\n]* carry pickup hold=mouth\b', log):
        return None
    opened, quick, completed = {}, [], 0
    events = re.finditer(
        r'\[family\] reimu #\d+ uuid=(\S+) t=(\d+) [^\n]*?carry '
        r'(lowering hold=mouth|put down reason=\w+ hold=mouth cause=release purpose=\w+) '
        r'child=([0-9a-f-]{36})\b', log)
    for event in events:
        parent, tick, action, child = event.groups()
        tick = int(tick)
        key = parent, child
        if action.startswith('lowering'):
            # A resumed lowering begins its own clip; a later release belongs to this transaction.
            opened[key] = tick
        else:
            if key not in opened:
                return f'Reimu mouth release without its own lowering: parent={parent} child={child} tick={tick}'
            start = opened.pop(key)
            completed += 1
            if tick - start < 32:
                quick.append((child, start, tick, tick - start))
    if not completed:
        return 'expected a Reimu mouth release (carry lowering hold=mouth, then carry put down hold=mouth)'
    return f'Reimu released before her clip ended (ticks): {quick}' if quick else None


add('carry_home', 'family', '亲油把走远的赤油带回窝', '亲油把走远的赤油带回窝',
    '三家各有自己的大窝，赤油在约 8 格外：魔理沙（4 只）、灵梦（3 只）、橙（2 只）各自走去，先把身边够得着、承托还放得下的孩子一只只都抬起，再一起带回窝内；魔理沙用辫子托上帽檐，灵梦口含，橙两尾各托一只，到窝后一只一只放下（灵梦张嘴放出约 1.6 秒）',
    '约 30 秒内开始抬起', _carry_lines, env=DAY, spot='carry_home', vantage=(0.5, 21, 180, 20),
    # Housed from the start: a parent only fetches a young from outside a home it has, and the babies set out for it on their own as well.
    at_spawn=_carry_homes,
    note='孩子离窝超过 4 格即触发找回（purpose=RETRIEVE）；是否接起由亲油自己的照护决定，不指定 Goal。离开前一趟抬起几只看 carry pickup 的 aboard=（橙 2；魔理沙按帽檐空间再口含一只；灵梦按口腔容量），放不下的留给下一趟。可右键问候／按互动键开轮盘、攻击被抬着的孩子（灵梦口里看不见的除外）：孩子不会因此被放下，也不会自己走；攻击亲油则每次受击掷一次摔落（概率＝伤害占最大生命的比例×（1−自制/100），日志 [family] carry hit drop chance= roll= dropped=），命中则最后抱上的一只在原处掉到地面。日志 [family] carry lift started／carry pickup hold=brim／mouth／tail_left／tail_right／carry put down。',
    reads=[('读承托状态（home.family_state 的 carry=）', 'yukkuri status @e[type=#mcylab:yukkuri,tag=scn,distance=..48] raw')],
    capture=dict(shots=(1, 40, 1200, 2400, 3600), sequences=((2, 1000, 4), (2500, 3300, 10)), observe=False,
                 views={kind: dict(follow=f'@e[tag=scn_{kind}_parent,limit=1]',
                                   offset={'marisa':(-2.2,1.15,1.2),'reimu':(-1.4,.65,.8),'chen':(-1.8,.9,-1)}[kind],
                                   criteria={'marisa':'看清魔理沙用辫子抬幼体、帽檐承托以及到窝放下；按当前阶段判断，不要求抬起前已经携带。',
                                             'reimu':'看清灵梦张嘴接幼体与到窝张嘴放出；闭嘴时口含幼体本来不可见，不能当成消失。',
                                             'chen':'看清橙的两条尾巴承托幼体、带回窝并放下；只要求此家庭出现在画面。'}[kind]) for kind, _, _, _ in _carry_families}),
    smoke=dict(ticks=3600,
               expect=[r'\[family\][^\n]* carry lift started\b',
                       r'\[family\][^\n]* carry pickup hold=(?:brim|mouth|tail_left|tail_right)\b',
                       r'\[family\][^\n]* carry put down reason=\S+ [^\n]*cause=release [^\n]*nest=(?:INSIDE_SUPPORTED|PARTIAL)\b'],
               forbid=[r'\[home\][^\n]* assignment refused\b', r'\[family\][^\n]* task stopped task=SEARCH target=null\b',
                       r'\[home\][^\n]*bed crossing[^\n]*opening=false source=walk', r'\[home\][^\n]*nest_not_inside\b',
                       r'\[home\][^\n]*reason=doorway_unreachable\b',
                       r'\[family\][^\n]* carry put down forced\b', r'\[family\][^\n]* cause=carry_release_blocked\b'],
               readout=['yukkuri status @e[type=#mcylab:yukkuri,tag=scn] raw'],
               verify=_carry_verify))

# Both families start outdoors with unmounted children and dry beds nearby.
_walk_home = 'family_walk_home'
_flight_home = 'family_flight_home'
_carry_nest = [*shed(0, 0), *large_nest(0, 0, 'mcyukkuri:large_yukkuri_nest')]
_carry_transport_forbid = [r'\[family\][^\n]* carry put down forced\b',
                           r'\[family\][^\n]* cause=carry_release_blocked\b',
                           r'\[family\][^\n]* carry put down [^\n]*cause=carry_fright\b']
_walk_parent = uid(_walk_home, 'mother')

add(_walk_home, 'family', '天晚了，亲油抱赤油和小子油回窝', '天晚了，亲油抱赤油和小子油回窝',
    '魔理沙和两只赤油、一只刚长成的子油离窝几格。看亲油把赤油放回家窝，再把小子油送进旁边的子油窝。',
    '约半分钟开始接抱', [*_carry_nest, *shed(10, 0), *large_nest(10, 0, 'mcyukkuri:large_yukkuri_nest'),
        yk('marisa', 0, 6, 'mother', uuid=_walk_parent, yaw=0, lead=True, rest_wait=60,
           fam='Version:2,Initialized:1b,Stage:"ADULT",Age:672000L,Nourishment:672000L,Maturity:336000L,Lifespan:1056000L,AdultScale:1.2f,Scale:1.2f'),
        *[yk('marisa', x, 8, name, stage='baby', uuid=uid(_walk_home, name), yaw=180,
             kin=kin_of(Mother=_walk_parent), childhood=CHILDHOOD_HOPPING)
          for x, name in [(-.8, 'baby_a'), (.8, 'baby_b')]],
        *[home(name, 0, 0) for name in ('mother', 'baby_a', 'baby_b')]],
    late=[Retry(yk('marisa', .1, 8.6, 'small_child', stage='child', share=.215, energy=60,
                   uuid=uid(_walk_home, 'small_child'), yaw=180, kin=kin_of(Mother=_walk_parent),
                   childhood=CHILDHOOD_HOPPING), sel('mother'), tries=1, first=1),
          Retry(home('small_child', 10, 0), sel('small_child'), tries=1, first=41)],
    env={'time': 'night'}, spot='carry_home', vantage=(.5, 13, 180, 20),
    note='赤油由亲油用辫子从帽檐平稳放回窝里（carry lowering hold=brim → dismount cause=release → carry put down hold=brim cause=release）。',
    reads=[('读亲油与幼体的承托', 'yukkuri status @e[tag=scn,distance=..48] raw')],
    smoke=dict(ticks=2200, expect=[r'\[family\][^\n]*carry pickup .*purpose=RETRIEVE .*childStage=BABY\b',
                                  r'\[family\][^\n]*carry lowering hold=brim child=(\S+)\b'
                                  r'[\s\S]*\[body\][^\n]*uuid=\1 [^\n]* dismount [^\n]*cause=release\b'
                                  r'[\s\S]*\[family\][^\n]*carry put down [^\n]*hold=brim cause=release [^\n]*child=\1\b'],
               forbid=_carry_transport_forbid))

_FLIGHT_FAM = {'reimu': None, 'marisa': None}
_FLIGHT_ROOST = (14, 34)


def _flight_scene(sid, kind, title, watch, wait, bold, attach, expect, note='', allow_fate=(), pred_z=20, baby_x=1.9, mother_z=5.0,
                  babies=None):
    """One household at its nest (homes known at the summon): in the default home scene the mother stands 5.0 blocks from the nest and
    each baby ~2.4 blocks to her side (inside the 4-block retrieve distance, clear of the shed's removed front posts and roof) with the
    hungry predator summoned 15 blocks from her (20 from the nest). In timid/hat the mother stands 7.5 blocks out with baby_a ~2.4 from
    her, baby_b ~3.6 from her (~10.5 from the nest, ~10.7 from the predator) and the predator 12.5/13.5 blocks from her (20/21 from the
    nest). The predator is summoned with them because with homes known earlier the babies hop home before anything happens; the 4 s
    scene-start hold lets the player watch from the first tick. The player sees the notice, the urgent run to the nearest baby, the lift,
    the run to the nest and the set-down (the hat scene may need the declared second trip when a dive cuts short the second brim lift),
    then the hunt ends at one of its visible stops: a kill and meal, a rest landing after exhaustion, a fight, or the flight back to its roost."""
    parent = uid(sid, 'mother')
    fam = _FLIGHT_FAM[kind]
    smoke = dict(ticks=1800, expect=expect, forbid=[*_carry_transport_forbid])
    if allow_fate:
        smoke['allow_fate'] = list(allow_fate)
    px, pz = _FLIGHT_ROOST
    add(sid, 'family', title, title, watch, wait, [*_carry_nest,
            # No post in the front yard: a lift never loses its contact stand beside one.
            box(-2, 0, 2, -2, 2, 2, 'minecraft:air'), box(2, 0, 2, 2, 2, 2, 'minecraft:air'),
            # The predator's own roost, far on the side it flies away to: its return home after the hunt never picks the family's nest.
            box(px - 4, 0, pz - 4, px + 4, 12, pz + 4, 'minecraft:air'),
            box(px, 0, pz, px + 1, 7, pz + 1, 'minecraft:oak_log'),
            *large_nest(px, pz, 'mcyukkuri:predator_nest', dy=8),
            block(px - 1, 7, pz, 'minecraft:oak_log[axis=x]'),
            # The canopy only edges over the aerie's north-west cell (as in the other aerie scenes): leaves one block over the whole
            # platform leave no room for the predator's bonnet, so the roost claim is refused (no_supported_body_space).
            box(px - 1, 9, pz - 1, px, 9, pz, 'minecraft:oak_leaves[persistent=true]'),
            yk(kind, 0, mother_z, 'mother', uuid=parent, yaw=0, lead=True, boldness=bold, attachment=attach, **({'fam': fam} if fam else {})),
            *[yk(kind, x, z, name, stage='baby', uuid=uid(sid, name),
                 kin=kin_of(Mother=parent), childhood=CHILDHOOD_HOPPING)
              for x, z, name in (babies or [(-baby_x, 3.5, 'baby_a'), (baby_x, 3.5, 'baby_b')])],
            yk('remilia', 0, pred_z, 'predator', uuid=uid(sid, 'predator'), yaw=180,
               label='饥饿的捕食种', nutrition=36, energy=38, boldness=40)],
        at_spawn=[home(name, 0, 0) for name in ('mother', 'baby_a', 'baby_b')],
        late=[Retry(f'yukkuri scenario home {sel("predator")} ~{px} ~8 ~{pz}', sel('predator'), tries=8, every=20, first=3)],
        env=DAY, spot='carry_home', vantage=(13, 9, 90, 20), note=note,
        reads=[('读威胁反应与幼体承托', 'yukkuri status @e[tag=scn,distance=..48] raw')],
        smoke=smoke)


# The predator has its own roost (a nest far on the other side): after the hunt it flies back to it (or perches on a far tree when
# the pursuit ended with energy to spare), so it never claims the family's nest.
_ROOST_ASSIGNED = r'\[home\] remilia [^\n]*assigned kind=care\b'
# A hunt that bit the left young ends in one of its visible stops: the kill and the meal, the mother stepping in front of it (taunt:
# a defender who turns the chase into a fight), the hunter's own exhaustion (it comes down at its rest line, energy 0-14, also after finishing a wounded prey
# it stooped at below the line), or the flight back to its roost.
_HUNT_ENDS = (r'\[predator\] remilia [^\n]*(?:activity started; task=(?:RETURN|PERCH)\b|taunt accepted [^\n]*shield='
              r'|eat pause started; reason=prey_kill\b|landing started; previous_task=(?:CHASE|DIVE) [^\n]*energy=(?:1[0-4]|\d)\.)')
# A beat line with the face the presentation arbiter showed for it.
_FLIGHT_BEAT = r'\[choreo\][^\n]* beat=%s face=\w+ line=%s\b'
# The bound flight in order: armed at the decision, the pickup, (the look-back for a child left), the set-down inside the nest.
_FLIGHT_ORDER = (r'\[family\][^\n]* carry flight bound cause=\w+ leg=GATHER\b[\s\S]*\[family\][^\n]* carry pickup hold=%s purpose=PROTECT\b'
                 r'%s[\s\S]*\[family\][^\n]* carry set down started reason=reached_nest\b'
                 r'[\s\S]*\[family\][^\n]* carry put down reason=reached_nest\b')
_FLIGHT_LEAVES = r'[\s\S]*\[family\][^\n]* carry flight leaves child=\S+ left=1\b'
_flight_timid = 'family_flight_timid'
_flight_hat = 'family_flight_hat'
_flight_scene(_flight_home, 'reimu', '捕食种靠近，亲油抱起赤油躲回窝',
    '灵梦与两只赤油在窝外，南边饥饿的蕾米莉亚主动逼近。看亲油察觉捕食种后跑向最近的赤油、张口含进嘴里，再不减速地跑向第二只，随后径直退回窝边把孩子放到窝里；饥饿的捕食种追猎落到它自己的疲惫停歇或围攻，不一定飞回高巢。',
    '约 5 秒开始接抱，15 秒内回窝放下', 75, 85,
    [r'\[family\][^\n]*carry flight choice .*gather=true',
     r'\[family\][^\n]*carry flight reaching child=\S+ distance=\d+(?:\.\d+)?',
     r'\[family\][^\n]*carry pickup hold=mouth purpose=PROTECT\b',
     r'\[family\][^\n]*carry flight pickup ended aboard=[12]\b',
     _ROOST_ASSIGNED, _HUNT_ENDS,
     r'\[family\][^\n]*carry set down started reason=reached_nest\b',
     _FLIGHT_ORDER % ('mouth', ''), _FLIGHT_BEAT % ('pickup', 'none')],
    note='胆大又依恋的亲油（胆量 75、依恋 85）把两只都带走：两只开场都在约 2.4 格外，看跑向第二只时不减速、要抱的孩子站住等着；抱齐后直奔窝口放下（reached_nest）；捕食种有自己的高巢，不占一家的窝，追猎可能以它的疲惫落地、吃食或飞回高巢结束。若俯冲落在抱第二只的途中，第二只留下、二趟再来接，也算正常结局。')
_flight_scene(_flight_timid, 'reimu', '捕食种靠近，胆小的亲油只带走一只',
    '灵梦与两只赤油在窝外，饥饿的蕾米莉亚靠近。亲油胆小、对孩子也不太上心，只来得及含起一只，停步回头喊一声就逃回窝，另一只自己跟着跑。',
    '约 5 秒开始接抱，15 秒内回窝放下', 31, 31,
    [r'\[family\][^\n]*carry flight choice .*gather=true',
     r'\[family\][^\n]*carry flight reaching child=\S+ distance=\d',
     r'\[family\][^\n]*carry flight leaves child=\S+ left=1 aboard=1 attachment=31\b',
     r'\[family\][^\n]*carry flight pickup ended aboard=1 follow=\[[0-9a-f-]{36}\]',
     _ROOST_ASSIGNED,
     _HUNT_ENDS,
     _FLIGHT_ORDER % ('mouth', _FLIGHT_LEAVES), _FLIGHT_BEAT % ('abandon_look', 'protect_child_flee')],
    note='依恋低于 50 的亲油回头只喊害怕（protect_child_flee），威胁未贴近 4 格内时停步＝12＋依恋/5（31 约 18 tick，近 1 秒；贴近 4 格内停步为 0）；第一只在亲油身边约 2.4 格，第二只在它外侧、距亲油约 3.6 格（离窝约 10.5 格、距捕食种约 10.7 格），耐心只有 13 tick、第一只的口含抱起就要约 18 tick，所以她抱起第一只后不会再开始第二只；留下的孩子面临真实捕食风险。追猎一旦开始只在精力降到休息线 15 时才落地休息（可见的疲惫落地）。若亲油放下孩子后回头挡在追猎前（taunt），捕食种转为战斗去驱赶她：这是真实的阻止，留下的孩子可能被救下或只被咬伤后失血死，亲油自己也可能被杀。',
    # Patience 13 ticks: the mouth lift of the first baby (15-18 ticks) already outlasts it. The second baby lies beyond the first, on
    # the predator's side and ~10.5 blocks from the nest (~3.6 from her, ~10.7 from the predator: inside the 6-block gather range and
    # the 8-block look-back), so the hunt for it ends away from the nest door and the set-down young are not flushed out of the nest.
    mother_z=7.5, babies=[(-1.9, 6.0, 'baby_a'), (2.0, 10.5, 'baby_b')],
    allow_fate=[dict(kind='death', who=f'uuid={_uuid_text(_flight_timid, "baby_b")} ', match=r'cause=(?:mob\b|generic internal=leak\b)',
                     why='the left-behind young is the hunt\'s prey: it dies of the hunter\'s bite or the bleeding wound'),
                dict(kind='death', who=f'uuid={_uuid_text(_flight_timid, "mother")} ', match=r'cause=(?:mob\b|generic internal=leak\b)',
                     why='the mother who steps in front of the hunt to shield the left-behind young may be killed driving it off')])
_flight_scene(_flight_hat, 'marisa', '捕食种靠近，魔理沙把赤油抱上帽檐躲回窝',
    '魔理沙与两只赤油在窝外，饥饿的蕾米莉亚靠近。亲油用辫子把赤油托上帽檐，一只接一只（若俯冲打断第二只抬升，会走已声明的第二趟回接或由留下的赤油自行回窝），然后径直退回窝边放下。',
    '约 5 秒开始接抱，20 秒内回窝放下', 75, 85,
    [r'\[family\][^\n]*carry flight choice .*gather=true',
     r'\[family\][^\n]*carry flight reaching child=\S+ distance=\d+(?:\.\d+)?',
     r'\[family\][^\n]*carry lift started hold=brim [^\n]*purpose=PROTECT\b',
     r'\[family\][^\n]*carry flight pickup ended aboard=\d\b',
     _ROOST_ASSIGNED, _HUNT_ENDS,
     r'\[family\][^\n]*carry set down started reason=reached_nest\b', _FLIGHT_ORDER % ('brim', '')],
    mother_z=7.5, babies=[(-1.9, 6.0, 'baby_a'), (2.0, 10.5, 'baby_b')],
    allow_fate=[dict(kind='death', who=f'uuid={_uuid_text(_flight_hat, "baby_b")} ', match=r'cause=(?:mob\b|generic internal=leak\b)',
                     why='young left behind by a brim lift that the dive cut short is at real risk from the hunting predator: it dies of the bite or the bleeding wound'),
                dict(kind='death', who=f'uuid={_uuid_text(_flight_hat, "mother")} ', match=r'cause=(?:mob\b|generic internal=leak\b)',
                     why='the hunter that finished the young and ate it is still hungry and rested after its meal: it may hunt the mother next, a real new hunt')],
    note='帽檐路线：辫子托上帽檐（一只约 4.5 秒）后同样不减速地跑向下一只，抱齐后直奔窝口放下；俯冲落在抬升途中时，没抱上的一只自己走回或亲油二趟接回。', pred_z=21)

# ====================================================================================================== which concern each scenario answers
# Fresh NPC UUID on every start: confirmed death records are intentionally never reset by scene cleanup. He is hurt already: one blow ends him.
_custody_lines = [human('caretaker_brother', 0, -3, 'custody_owner', 1, label='NPC主人')[:-1] + ',Health:6f}']
for _kind, _dx, _role, _name, _label in (('reimu', -2, 'companion', 'custody_pet', '他的宠物'), ('marisa', 2, 'stock', 'custody_stock', '他要卖的')):
    _commerce = f'Use:"{_role}",OwnerKind:"npc"' + (',ForSaleSince:1L,StaleCuts:1,ShopCandidate:1b' if _role == 'stock' else '')
    _custody_lines += [yk(_kind, _dx, 1, _name, label=_label, grade=1 if _role == 'companion' else None, lead=_name == 'custody_pet',
                          extra='NeoForgeData:{HumanCommerce:{' + _commerce + '}}'),
                       f'data modify entity {sel(_name)} {OWNED}.Owner set from entity {sel("custody_owner")} UUID']
_custody_lines.append(f'yukkuri status relate {sel("custody_pet")} {sel("custody_owner")} 30')
add('custody_death', 'town', 'NPC主人死了，宠物库存无主', 'NPC主人死了，宠物库存无主',
    '打倒「NPC主人」。他的宠物亲眼看见，当场哭起来；它和他要卖的那只从此没有主人，谁都可以收养。',
    '打倒他后几秒内', _custody_lines, env=DAY, vantage=(0, 9), give=['minecraft:iron_sword'],
    reads=[('读宠物归属', f'data get entity {sel("custody_pet")} NeoForgeData.HumanCommerce')],
    smoke=dict(ticks=260, commands=[
        (10, 'yukkuri scenario tool_operator enter'),
        (59, f'execute at {sel("custody_owner")} positioned ~ ~ ~-2 run yukkuri scenario tool_operator move'),
        (60, f'damage {sel("custody_owner")} 6 minecraft:player_attack by {OPERATOR}'),
        (240, 'yukkuri scenario tool_operator leave')],
               expect=[*(rf'\[custody\] {_kind}[^\n]*owner death cleanup completed formerOwner=[a-f0-9-]+' for _kind in ('reimu', 'marisa')),
                       r'\[custody\] reimu[^\n]*keeper grieved owner='],
               forbid=[r'\[body\][^\n]* invariant\b']))

# The three stand on an arc in front of the arrival point (vantage below): nine to ten blocks from it and at least eight apart, so a peer
# is never inside the six-block social scan and no floor food competes with the apple the player holds.
_BALANCE_ARC = ((0, -5), (-8, -8), (8, -8))
_BALANCE_FEAR = ((0, '0'), (45, '45'), (70, '70'))
add('balance_relation', 'meadow', '亲近玩家但对玩家的恐惧0／45／70', '亲近玩家但对玩家的恐惧0／45／70',
    '三只灵梦一样喜欢你，怕你的程度却不同。不怕的自己走过来问候，肯来讨你手里的苹果，也肯让你抱；'
    '有点怕和很怕的先站着打量，你一走近就后退，不来讨苹果，抱它会惊慌躲开。右键递到嘴边的苹果，三只都吃。',
    '约30–60秒', [
        *[command for n, (fear, text) in enumerate(_BALANCE_FEAR)
          for command in (yk('reimu', *_BALANCE_ARC[n], f'fear{fear}', label=f'好感80 恐惧{text}',
                             lead=n == 0, nutrition=90),
                          f'yukkuri status relate {sel(f"fear{fear}")} @s 80',
                          f'yukkuri status fear {sel(f"fear{fear}")} @s {fear}')]],
    env=DAY, give=['minecraft:apple 6'],
    reads=[('读三只关系', 'yukkuri status @e[tag=scn,type=mcyukkuri:reimu,distance=..40] raw')])

def _rump_dance_aq_result(window, trace):
    """The aquatic Marisa danced wearing her basin hat with the aquatic clip (face under the brim), never the ordinary one."""
    who = _uuid_text('rump_dance_aq', 'dancer')
    if not re.search(rf'\[daily\][^\n]*uuid={who} [^\n]*rump dance done ', window):
        return 'the aquatic Marisa never danced to the end'
    if not trace:
        return 'no dense trace to read the clip from'
    clips = {animation for _, _, animation in _clips(trace, who)}
    if 'rump_dance_aq' not in clips:
        return f'she never played rump_dance_aq (saw {sorted(clips)})'
    if 'rump_dance' in clips:
        return 'she played the ordinary rump_dance while wearing the basin hat'
    return None


add('rump_dance_aq', 'headwear', '展示臀部：水生魔理沙戴着帽子摇臀舞', '水生魔理沙戴帽摇臀舞',
    '对信任你的水生魔理沙用互动轮盘「展示臀部」：她转身把屁股对着你，比陆地种更夸张地前倾，脸埋到宽大的圆盆帽檐下，屁股更翘、往外左甩甩右甩甩，帽子随头顶一起摆、不卡进身体；舞完转回来面向你。',
    '约 40 秒', [
        *_rule_court,
        yk('marisa', 0, 1, 'dancer', aquatic=True, uuid=uid('rump_dance_aq', 'dancer'), lead=True, intelligence=80, friendliness=95,
           self_control=20, boldness=85, skills={'wait': 5}, extra='YukkuriDailyLife:{Boredom:0,Affection:0}', **pair_ready()),
        *own('dancer'), home('dancer', 0, -4), *for_visitor([close('dancer', 10)])],
    env=DAY, note=NEW + ' 日志 [daily] session reserved kind=DANCE → dance turn round → rump dance done → dance turn back；动作是 rump_dance_aq（读 trace 的 animation）。',
    vantage=(0, 4, 180, 20),
    reads=[('读水生魔理沙', f'yukkuri status {sel("dancer")} raw')],
    smoke=dict(ticks=600, commands=[(1, 'yukkuri scenario tool_operator enter'), (13, f'yukkuri scenario owner_at {sel("dancer")} away'),
                                    (140, f'yukkuri scenario care_click {sel("dancer")} show_rump'),
                                    (520, 'yukkuri scenario tool_operator leave')],
               expect=[rf'\[daily\][^\n]*uuid={_uuid_text("rump_dance_aq", "dancer")} [^\n]*session reserved kind=DANCE',
                       rf'\[daily\][^\n]*uuid={_uuid_text("rump_dance_aq", "dancer")} [^\n]*dance turn round '],
               forbid=[rf'uuid={_uuid_text("rump_dance_aq", "dancer")} [^\n]*dance turn \w+ given up', r'\[body\][^\n]* invariant\b'],
               verify=_rump_dance_aq_result, verify_trace=True))


# ---- performance benchmark: mixed crowd (adults, young, two families, predators) with food, water, shelter, and nest
def _perf_crowd(total, predators):
    sid = f'perf_crowd_{total}'
    species = ('reimu', 'marisa', 'alice', 'chen', 'patchouli', 'myon')
    pred_species = ('remilia', 'flandre')
    lines = [
        # Shelter roof (open on all sides) and recessed 1-deep shallow pond with solid floor
        box(-16, 2, -20, -12, 2, -16, 'minecraft:stone_bricks'),
        *[box(dx, 0, dz, dx, 1, dz, 'minecraft:stone_brick_wall')
          for dx in (-16, -12) for dz in (-20, -16)],
        box(10, -2, -20, 15, -2, -17, 'minecraft:cobblestone'),
        box(10, -1, -20, 15, -1, -17, 'minecraft:water'),
        # Food patch and dropped items
        box(10, 0, -4, 22, 0, 6, 'minecraft:short_grass', 'keep'),
        item('minecraft:apple', 4, 8, 4, name='perf_apple1'),
        item('minecraft:bread', 4, 12, 2, name='perf_bread1'),
        item('minecraft:apple', 4, 14, 5, name='perf_apple2'),
        item('minecraft:bread', 4, -8, 4, name='perf_bread2'),
        item('minecraft:apple', 4, -12, 2, name='perf_apple3'),
        item('minecraft:bread', 4, 0, 6, name='perf_bread3'),
    ]
    # Two resident families near the existing forage_den (doorway at (0, 0, -1))
    fam_home = []
    for fi, ox in enumerate((-6, 2)):
        tag_p = f'fam{fi}'
        mid, fid = uid(sid, f'{tag_p}_m'), uid(sid, f'{tag_p}_f')
        kin_c = kin_of(Mother=mid, Father=fid)
        members = [
            (f'{tag_p}_m', 'reimu', 'adult', ox, 2, dict(uuid=mid, kin=kin_of(Partner=fid), lead=(fi == 0))),
            (f'{tag_p}_f', 'marisa', 'adult', ox + 2, 2, dict(uuid=fid, kin=kin_of(Partner=mid))),
            (f'{tag_p}_c1', 'reimu', 'child', ox + 4, 2, dict(uuid=uid(sid, f'{tag_p}_c1'), kin=kin_c)),
            (f'{tag_p}_c2', 'marisa', 'child', ox, 4, dict(uuid=uid(sid, f'{tag_p}_c2'), kin=kin_c)),
            (f'{tag_p}_b', 'reimu', 'baby', ox + 2, 4, dict(uuid=uid(sid, f'{tag_p}_b'), kin=kin_c)),
        ]
        for name, sp, stg, dx, dz, kw in members:
            lines.append(yk(sp, dx, dz, name, stage=stg, yaw=180, nutrition=60 + (fi * 10), energy=80, hygiene=75,
                            friendliness=70, attachment=80, boldness=45, **kw))
            fam_home.append(name)
    # Predators at the north/west edges with moderate nutrition (real hunting drive without instant wipeout)
    pred_spots = [(-18, -12), (-10, -12), (18, -12), (0, -16)]
    for pi in range(predators):
        dx, dz = pred_spots[pi]
        lines.append(yk(pred_species[pi % len(pred_species)], dx, dz, f'pred{pi}', uuid=uid(sid, f'pred{pi}'),
                        yaw=0, nutrition=70 + (pi % 2) * 10, energy=85, hygiene=80, boldness=75, friendliness=20))
    # Remaining mixed adults and young on a 2-block grid in the guaranteed tree-free zone
    slots = ([(dx, dz) for dz in (6, 8) for dx in range(-22, 23, 2)]
             + [(dx, dz) for dz in range(-10, 5, 2) for dx in range(-24, -7, 2)]
             + [(dx, dz) for dz in range(-10, 5, 2) for dx in range(8, 25, 2)])
    rest = total - 10 - predators
    assert rest <= len(slots), f'{sid} needs {rest} slots, have {len(slots)}'
    for i in range(rest):
        dx, dz = slots[i]
        sp = species[i % len(species)]
        stg = 'adult' if i % 10 < 7 else ('child' if i % 10 < 9 else 'baby')
        nut = 45 + (i * 13) % 45
        en = 50 + (i * 17) % 45
        hyg = 50 + (i * 11) % 45
        lines.append(yk(sp, dx, dz, f'c{i}', uuid=uid(sid, f'c{i}'), stage=stg, yaw=(i * 45) % 360,
                        nutrition=nut, energy=en, hygiene=hyg,
                        boldness=20 + (i * 19) % 70, friendliness=25 + (i * 23) % 65,
                        attachment=25 + (i * 29) % 65, intelligence=30 + (i * 31) % 60,
                        self_control=25 + (i * 37) % 65))
    # Family home claims on the existing forage_den doorway (relative to spot (cx+4, cz+6), doorway is (0, 0, -1))
    late = [f'yukkuri scenario home {sel(n)} ~ ~ ~-1' for n in fam_home]
    add(sid, 'forage', f'性能基准：{total} 只混合族群', f'性能基准 {total}',
        f'在有窝洞、石顶庇护、浅水池与草地食物的场地投放 {total} 只混合油库里（两个常住家庭、{predators} 只捕食种与自由成体/幼体），'
        '无 NoAI 与强制目标，用于测量每 tick 服务端耗时与热点分布。',
        '约 20 秒', lines, late=late, env=DAY, spot='forage', vantage=(0, 22, 180, 24),
        note='性能基准测试场景（N=' + str(total) + '）。',
        smoke=dict(ticks=400, opt_in=True, expect=[], forbid=[r'\[body\][^\n]* invariant\b']))


_perf_crowd(30, 2)
_perf_crowd(60, 3)
_perf_crowd(100, 4)
