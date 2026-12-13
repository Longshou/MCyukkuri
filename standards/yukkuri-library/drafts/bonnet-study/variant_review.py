"""Render stage and baseline with the same pose sampler and review templates."""
import argparse
from concurrent.futures import ThreadPoolExecutor
from contextlib import nullcontext
from functools import cache
from pathlib import Path
import re
import shutil
import sys
from unittest.mock import patch

from variants import ASSETS, ROOT, SOURCE, STAGE, TOPIC, OUT, MODELS, preview

TITLE = '家魔理沙与豆魔理沙 · 方块帽型对照'
FOCUS = ('house_marisa','marisa_bean','house_reimu','reimu_bean','reimu_deibu',
         'reimu_wasa','reimu_wasa_deibu','reimu_sparse','reimu_face','marisa_sparse','marisa_face')
QUESTIONS = ['前两项的帽檐、帽身和帽尖恢复原来的方块轮廓后，和素色帽结是否协调？']
LABELS = ['水生魔理沙 · 戴帽','水生魔理沙 · 翻帽行船','壳种 · 壳下的刘海和发辫','被炉魔理沙 · 木桌板与织花被褥',
          '多毛灵梦 · 蓬松鬓发','灵胖 · 发顶和鬓角','多毛灵胖 · 发量与轮廓','家灵梦 · 圆短发和红结','家魔理沙 · 方块帽与素色结',
          '长尾橙','圆尾橙','红眼妖梦','稀毛灵梦','稀毛魔理沙','歪脸灵梦','歪脸魔理沙','豆灵梦 · 高刘海和翘起的结翼','豆魔理沙 · 方块帽与素色结']
GALLERY = OUT / TOPIC
read, launch, strip = preview.read, preview.subprocess.run, preview.render_strip
shared = cache(read)


def read_source(path):
    return shared(path) if Path(path).name in ('motion_corrections.json','face_library.json') else read(path)


def local_node(cmd,*args,**kw):
    return launch([str(ROOT/'scripts/render_preview_strip.cjs') if str(c).endswith('render_preview_strip.cjs')
                   else c for c in cmd],*args,**kw)


def render(opts,*args,**kw):
    if opts.model=='marisa':
        if opts.clip.startswith('boat_'):
            opts.hull='aquatic_basin_hat_turned'
        else:
            opts.hat_prop,opts.hat_form='aquatic_basin_hat','aquatic_marisa'
    return strip(opts,*args,**kw)


def shot(spec):
    number,key,label,kind = spec
    model = 'marisa' if key=='boat' else key
    name = key+'-'+kind
    folder=OUT/'shots'/name
    folder.mkdir(exist_ok=True,parents=True)
    fragment=folder/'fragment.html'
    refresh=sys.argv[sys.argv.index('--refresh')+1:] if '--refresh' in sys.argv else ()
    if '--resume' in sys.argv and key not in refresh and fragment.is_file():
        saved=fragment.read_text(encoding='utf8')
        if kind!='front' or f'<h2>{number}. {label}</h2>' in saved:
            return saved
    boat=key=='boat'
    view = [32,25] if boat else [15,9]
    if kind=='rear':
        view=[145,16]
    elif kind=='side':
        view=[60,0] if key.startswith('chen_') else [64,12]
    opts=argparse.Namespace(topic=TOPIC,model=[model],before_rev='origin/main',before=None,
                            size=[440,370],node='node',camera=None,draft_clip=None,append=True,fps=20)
    if kind=='motion':
        opts.clip=['boat_paddle_braid@neutral' if boat else 'waddle@neutral']
        opts.view=[[-37,19] if boat else [39,2] if key.startswith('chen_') else [-29,10]]
        block=preview.video(opts,folder)
    else:
        opts.view=view
        opts.pair=[label+'|'+('boat_paddle_braid' if boat else 'idle')+'|neutral|neutral|0s']
        block=preview.faces(opts,folder)
    if '改前' not in block:
        raise ValueError('Missing baseline for '+name)
    for file in re.findall('src="([^"]+)"',block):
        dest=name+'-'+file
        shutil.copy2(folder/file,GALLERY/dest)
        block=block.replace('"'+file+'"','"'+dest+'"')
    heading={'front':f'{number}. {label}', 'side':'帽沿与耳根' if key.startswith('chen_') else '侧面', 'rear':'背面',
             'motion':'划水' if boat else '走动'}[kind]
    block=re.sub('<h2>.*?</h2>',f'<h2>{heading}</h2>',block)
    preview.atomic_write_text(fragment,block)
    print(name,flush=True)
    return block


def main():
    GALLERY.mkdir(parents=True,exist_ok=True)
    labels=preview.zh_labels()
    labels[0]['marisa']='水生魔理沙'
    order=['marisa','boat',*MODELS[1:]]
    assert len(order)==len(LABELS)
    specs=[(i,key,label,kind) for kind in ('front','side','rear','motion')
           for i,(key,label) in enumerate(zip(order,LABELS),1)
           if kind!='side' or key.startswith(('chen_','reimu_wasa')) or key in ('reimu_deibu','marisa_kotatsu',*FOCUS)
           if not (kind=='rear' and key=='boat')]
    with patch.object(preview,'ROOT',STAGE), patch.object(preview.subprocess,'run',local_node), \
            patch.object(preview,'read',read_source), patch.object(preview,'render_strip',render), \
            patch.object(preview,'zh_labels',lambda: labels), \
            patch.object(preview,'before_rev_checkout',lambda *a: nullcontext(SOURCE)),ThreadPoolExecutor(5) as pool:
        blocks=list(pool.map(shot,specs))
    nav=[]
    sections=[]
    for key in order:
        name=labels[0][key] if key!='boat' else '翻帽行船'
        nav.append(f'<a href="#{key}">{name}</a>')
        section=''.join(block for spec,block in zip(specs,blocks) if spec[1]==key)
        if '--portraits' in sys.argv and key!='boat':
            portrait=OUT/'studio'/(key+'.png')
            if portrait.stat().st_mtime_ns < (STAGE/ASSETS/(key+'-studio.json')).stat().st_mtime_ns:
                raise ValueError('Stale portrait: '+key)
            shutil.copy2(portrait,GALLERY/portrait.name)
            section+='<details><summary>查看大图 · '+name+'</summary>'
            section+=preview.media(portrait.name,name+' · Blender 静态模型')+'</details>'
        sections.append(f'<section id="{key}">'+section+'<a href="#index">返回目录</a></section>')
    indices=sorted(range(len(order)),key=lambda i:FOCUS.index(order[i]) if order[i] in FOCUS else len(FOCUS))
    body='<nav id="index"><p>'+'　'.join(nav[i] for i in indices)+'</p></nav>'
    for number,i in enumerate(indices,1):
        body+=re.sub(r'<h2>\d+\. ',f'<h2>{number}. ',sections[i],count=1)
    preview.atomic_write_text(GALLERY/'index.html',preview.review_page(TITLE,body,'preview.py video',QUESTIONS))
    preview.write_json(GALLERY/'topic.json',dict(command='video',title=TITLE,topic=TOPIC,questions=QUESTIONS))


if __name__=='__main__':
    main()
