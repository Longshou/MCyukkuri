def edit(p, pairs):
    s=open(p,encoding='utf-8',newline='').read()
    for old,new in pairs:
        assert s.count(old)==1,(p,old[:60],s.count(old))
        s=s.replace(old,new)
    open(p,'w',encoding='utf-8',newline='').write(s)
edit('scripts/museum_scenarios_parts/09c_sweetness.py',[
('''def _ny_speech_in_lockup(window, rows, who):
    """Ticks at which the body spoke while its pose row said lock-up before, at and after the tick (the pose row may lag a tick)."""
    bad = []
    for hit in re.finditer(rf'\[speech\][^\n]* uuid={who} t=(\d+) [^\n]*? line event=', window):
        tick = int(hit[1])
        if all(''','''def _ny_speech_in_lockup(window, rows, who, dying_from=None):
    """Ticks at which the body spoke while its pose row said lock-up before, at and after the tick (the pose row may lag a tick).
    Its last cry once the core is hurt (``dying_from``) is let through on purpose."""
    bad = []
    for hit in re.finditer(rf'\[speech\][^\n]* uuid={who} t=(\d+) [^\n]*? line event=', window):
        tick = int(hit[1])
        if dying_from is not None and tick >= dying_from:
            continue
        if all('''),
('''    for name, who, rows in (('adult', adult, adult_rows), ('baby', baby, baby_rows)):
        bad = _ny_speech_in_lockup(window, rows, who)''','''    for name, who, rows, dying in (('adult', adult, adult_rows, None), ('baby', baby, baby_rows, int(hurt[1]))):
        bad = _ny_speech_in_lockup(window, rows, who, dying)'''),
])
