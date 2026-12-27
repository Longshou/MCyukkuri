const $ = s => document.querySelector(s), q = $('#q'), hits = $('#hits'), light = $('#light');
const esc = s => s.replace(/[&<>"]/g, c => ({'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;'})[c]);
const load = name => window[name] ? Promise.resolve(window[name]) : new Promise(done => {
    const s = document.createElement('script');
    s.src = name + '.js'; s.onload = () => done(window[name]); document.head.append(s);
});
const WEIGHT = {card: 9, page: 7, picture: 6, wiki: 5, fact: 4, novel: 3, game: 2, community: 2};

function rank(rows, words) {
    const found = [];
    for (const row of rows) {
        const [title, head, , kind, text] = row, t = title.toLowerCase(), h = head.toLowerCase(), x = text.toLowerCase();
        let score = WEIGHT[kind] || 1;
        if (words.every(w => {
            const at = x.indexOf(w), hit = t.includes(w) * 12 + h.includes(w) * 7 + (at >= 0) * 2;
            score += hit + Math.min(3, x.split(w).length - 1);
            return hit;
        })) found.push([score, row]);
    }
    return found.sort((a, b) => b[0] - a[0]).map(f => f[1]);
}

function snippet(text, words) {
    const low = text.toLowerCase(), at = Math.max(0, Math.min(...words.map(w => low.indexOf(w)).filter(i => i >= 0), text.length) - 30);
    let out = esc(text.slice(at, at + 130));
    for (const w of words) out = out.replace(new RegExp(esc(w).replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'gi'), '<mark>$&</mark>');
    return out;
}

const row = (r, words, far) => `<a class="${far ? 'far' : ''}" href="${r[2]}"><b>${esc(r[0])}${r[1] ? ' · ' + esc(r[1]) : ''}</b>${snippet(r[4], words)}</a>`;
let turn = 0;
async function search() {
    const words = q.value.trim().toLowerCase().split(/\s+/).filter(Boolean), mine = ++turn;
    if (!words.length) return hits.hidden = true;
    const near = rank(await load('search'), words).slice(0, 40).map(r => row(r, words)).join('');
    if (mine !== turn) return;
    hits.innerHTML = near; hits.hidden = !near;
    if (words.join('').length < 2) return;
    const far = rank(await load('originals'), words).slice(0, 20).map(r => row(r, words, true)).join('');
    if (mine !== turn) return;
    hits.innerHTML = near + far; hits.hidden = !(near + far);
}
q.addEventListener('input', search);
q.addEventListener('focus', () => q.value && search());
q.addEventListener('keydown', e => {
    const all = [...hits.querySelectorAll('a')], at = all.findIndex(a => a.classList.contains('on'));
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
        e.preventDefault();
        const next = all[(at + (e.key === 'ArrowDown' ? 1 : -1) + all.length) % all.length];
        all[at]?.classList.remove('on'); next?.classList.add('on'); next?.scrollIntoView({block: 'nearest'});
    } else if (e.key === 'Enter') (all[at] || all[0])?.click();
    else if (e.key === 'Escape') { hits.hidden = true; q.blur(); }
});
document.addEventListener('keydown', e => {
    if (e.key === '/' && document.activeElement !== q) { e.preventDefault(); q.focus(); }
    if (light.hidden) return;
    if (e.key === 'Escape') light.hidden = true;
    if (e.key === 'ArrowRight' || e.key === 'ArrowLeft') show(shown + (e.key === 'ArrowRight' ? 1 : -1));
});

const shots = [...document.querySelectorAll('[data-full]')];
let shown = 0;
function show(i) {
    const a = shots[shown = (i + shots.length) % shots.length], box = a.dataset.box?.split(',').map(Number), mark = light.querySelector('i');
    light.querySelector('img').src = a.dataset.full;
    mark.hidden = !box;
    if (box) Object.assign(mark.style, {left: box[0] * 100 + '%', top: box[1] * 100 + '%', width: (box[2] - box[0]) * 100 + '%', height: (box[3] - box[1]) * 100 + '%'});
    light.querySelector('figcaption').innerHTML = esc(a.dataset.text || '') + (a.dataset.work ? ` <a href="${a.dataset.work}.html">${a.dataset.work}</a>` : '');
    light.hidden = false;
}
document.addEventListener('click', e => {
    const a = e.target.closest('[data-full]');
    if (a && !e.ctrlKey && !e.metaKey) { e.preventDefault(); show(shots.indexOf(a)); }
    else if (e.target.closest('#light') && !e.target.closest('figcaption')) light.hidden = true;
    if (!e.target.closest('.find')) hits.hidden = true;
});
$('#menu').addEventListener('click', () => document.body.classList.toggle('open'));

const marks = [...document.querySelectorAll('.toc a')];
if (marks.length) {
    const heads = marks.map(a => document.getElementById(decodeURIComponent(a.hash.slice(1))));
    const follow = () => {
        let at = 0;
        heads.forEach((h, i) => { if (h && h.getBoundingClientRect().top < 120) at = i; });
        marks.forEach((a, i) => a.classList.toggle('on', i === at));
    };
    addEventListener('scroll', follow, {passive: true}); follow();
}
