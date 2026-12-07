/* 油库里工作台前端交互：侧栏抽屉、中英双检搜索、待审角标、分类筛选、按需分页加载、内嵌三维播放器、按需语音试听 */

const isBrowser = typeof document !== 'undefined';
const body = isBrowser ? document.body : null;
const TO_OUT = body?.dataset.toOut ?? './';
const TO_WIKI = body?.dataset.toWiki ?? './wiki/';

function el(tag, props = {}, ...children) {
    const node = Object.assign(document.createElement(tag), props);
    node.append(...children);
    return node;
}

function outUrl(rel) {
    if (!rel) return '';
    return TO_OUT + rel;
}

/* --------------------------------------------------------------------------
   Pure Search Matching (exported for offline Node unit tests)
   -------------------------------------------------------------------------- */
export function normQuery(str) {
    return String(str || '').toLowerCase().replace(/[\s_-]+/g, '');
}

export function scoreMatch(item, tokens, fullQuery, compactQuery) {
    const name = (item.n || '').toLowerCase();
    const id = (item.id || '').toLowerCase();
    const sub = (item.s || '').toLowerCase();
    const tl = (item.tl || '').toLowerCase();
    const hay = `${name} ${id} ${sub} ${tl}`;
    const hayCompact = normQuery(hay);

    let allDirect = true;
    for (const tok of tokens) {
        if (!hay.includes(tok)) {
            allDirect = false;
            const ct = normQuery(tok);
            if (!ct || !hayCompact.includes(ct)) return -1;
        }
    }

    const nameCompact = normQuery(name);
    const idCompact = normQuery(id);
    let score = allDirect ? 10 : 0;
    if (name === fullQuery || id === fullQuery || (compactQuery && (nameCompact === compactQuery || idCompact === compactQuery))) {
        score += 120;
    } else if (name.startsWith(fullQuery) || id.startsWith(fullQuery) || (compactQuery && (nameCompact.startsWith(compactQuery) || idCompact.startsWith(compactQuery)))) {
        score += 70;
    } else if (name.includes(fullQuery) || id.includes(fullQuery)) {
        score += 42;
    } else if (compactQuery && (nameCompact.includes(compactQuery) || idCompact.includes(compactQuery))) {
        score += 34;
    } else if (sub.includes(fullQuery) || (compactQuery && normQuery(sub).includes(compactQuery))) {
        score += 20;
    }

    if (item.t === 'species') score += 18;
    else if (item.t === 'item' || item.t === 'expression') score += 14;
    else if (item.t === 'scene') score += item.tl === '录像' ? 16 : 10;
    else if (item.t === 'motion' || item.t === 'performance') score += 12;
    return score;
}

export function queryRecords(records, rawQuery, typeFilter = '') {
    const q = String(rawQuery || '').trim().toLowerCase();
    const compactQ = normQuery(q);
    const tokens = q ? q.split(/\s+/).filter(Boolean) : [];
    const out = [];
    for (const item of records) {
        if (typeFilter && item.t !== typeFilter) continue;
        if (!tokens.length) {
            out.push([0, item]);
            continue;
        }
        const sc = scoreMatch(item, tokens, q, compactQ);
        if (sc >= 0) out.push([sc, item]);
    }
    if (tokens.length) out.sort((a, b) => b[0] - a[0]);
    return out.map(pair => pair[1]);
}

/* --------------------------------------------------------------------------
   1. Mobile Sidebar Drawer
   -------------------------------------------------------------------------- */
function initSidebar() {
    const toggle = document.getElementById('sidebar-toggle');
    const closeBtn = document.getElementById('sidebar-close');
    const sidebar = document.getElementById('wiki-sidebar');
    const backdrop = document.getElementById('sidebar-backdrop');
    if (!toggle || !backdrop) return;

    function setOpen(open, returnFocus = false) {
        body.classList.toggle('sidebar-open', open);
        toggle.setAttribute('aria-expanded', String(open));
        backdrop.hidden = !open;
        if (open && closeBtn) closeBtn.focus();
        else if (!open && returnFocus) toggle.focus();
    }

    toggle.addEventListener('click', () => setOpen(!body.classList.contains('sidebar-open')));
    if (closeBtn) closeBtn.addEventListener('click', () => setOpen(false, true));
    backdrop.addEventListener('click', () => setOpen(false, true));
    if (sidebar) {
        sidebar.addEventListener('click', e => {
            if (e.target.closest('a.nav-link') && body.classList.contains('sidebar-open')) {
                setOpen(false);
            }
        });
    }
    document.addEventListener('keydown', e => {
        if (e.key === 'Escape' && body.classList.contains('sidebar-open')) setOpen(false, true);
    });
}

/* --------------------------------------------------------------------------
   2. Live Pending Inbox Badge (non-blocking, works with serve_review.py)
   -------------------------------------------------------------------------- */
async function initPendingBadge() {
    const badges = [...document.querySelectorAll('[data-pending-badge]')];
    if (!badges.length) return;
    try {
        const [verdictsRes, playtestRes, inboxRes] = await Promise.all([
            fetch('/verdicts').catch(() => null),
            fetch('/playtest').catch(() => null),
            fetch(outUrl('inbox/items.json')).catch(() => null),
        ]);
        const verdicts = verdictsRes?.ok ? await verdictsRes.json() : {};
        const playtest = playtestRes?.ok ? await playtestRes.json() : null;
        const items = inboxRes?.ok ? await inboxRes.json() : [];

        let pending = 0;
        const runtime = (playtest?.until || '').slice(0, 9);
        const liveScenes = new Set();
        if (playtest?.items) {
            for (const row of playtest.items) {
                const sid = row.scenes?.[0]?.id;
                if (!sid) continue;
                liveScenes.add(sid);
                if (!Object.hasOwn(verdicts, `playtest.${sid}.${runtime}`)) pending++;
            }
        }
        for (const item of items) {
            const kind = item.kind || 'art';
            if (kind === 'decision' && Array.isArray(item.questions)) {
                const done = item.questions.every((_, idx) => Object.hasOwn(verdicts, `decision.${item.id}.${idx + 1}`));
                if (!done) pending++;
            } else if (kind === 'playtest' && item.scene) {
                if (runtime && !liveScenes.has(item.scene) && !Object.hasOwn(verdicts, `playtest.${item.scene}.${runtime}`)) pending++;
            } else if (kind === 'motion' || kind === 'art') {
                const vid = item.entry || item.id;
                if (!Object.hasOwn(verdicts, vid)) pending++;
            }
        }
        for (const node of badges) node.textContent = String(pending);
    } catch {
        // Offline / static open without review server: keep placeholder dash.
    }
}

/* --------------------------------------------------------------------------
   3. Global Search Index (lazy-loaded once on focus or search page)
   -------------------------------------------------------------------------- */
let searchCachePromise = null;
function loadSearchIndex() {
    if (!searchCachePromise) {
        searchCachePromise = fetch(TO_WIKI + 'data/search.json')
            .then(res => (res.ok ? res.json() : []))
            .catch(() => []);
    }
    return searchCachePromise;
}

function formatSearchSub(item) {
    const bits = [];
    if (item.s) bits.push(item.s);
    if (item.id && item.id !== item.n && !(item.s || '').includes(item.id)) bits.push(item.id);
    return bits.join(' · ') || item.id || '';
}

function initTopbarSearch() {
    const input = document.getElementById('wiki-search-input');
    const dropdown = document.getElementById('wiki-search-results');
    if (!input || !dropdown) return;

    let activeIndex = -1;

    function close() {
        dropdown.hidden = true;
        activeIndex = -1;
    }

    async function update() {
        const q = input.value.trim();
        if (!q) {
            close();
            return;
        }
        const records = await loadSearchIndex();
        const hits = queryRecords(records, q);
        dropdown.replaceChildren();
        if (!hits.length) {
            dropdown.append(el('div', {className: 'search-footer muted', textContent: `未找到「${q}」相关条目`}));
            dropdown.hidden = false;
            return;
        }
        for (const item of hits.slice(0, 12)) {
            const row = el('a', {className: 'search-item', href: outUrl(item.u)});
            if (item.i) row.append(el('img', {src: outUrl(item.i), alt: '', loading: 'lazy', decoding: 'async'}));
            row.append(
                el('span', {className: 'tag tag-accent', textContent: item.tl}),
                el('div', {className: 'search-item-text'},
                    el('strong', {textContent: item.n}),
                    el('small', {textContent: formatSearchSub(item)})),
            );
            dropdown.append(row);
        }
        dropdown.append(el('a', {
            className: 'search-footer',
            href: `${TO_WIKI}search.html?q=${encodeURIComponent(q)}`,
            textContent: `查看全部 ${hits.length} 条结果 →`,
        }));
        activeIndex = -1;
        dropdown.hidden = false;
    }

    input.addEventListener('focus', () => { loadSearchIndex(); if (input.value.trim()) update(); });
    input.addEventListener('input', update);
    input.addEventListener('keydown', e => {
        if (dropdown.hidden) return;
        const links = [...dropdown.querySelectorAll('a')];
        if (!links.length) return;
        if (e.key === 'ArrowDown') {
            e.preventDefault();
            activeIndex = (activeIndex + 1) % links.length;
        } else if (e.key === 'ArrowUp') {
            e.preventDefault();
            activeIndex = (activeIndex - 1 + links.length) % links.length;
        } else if (e.key === 'Escape') {
            close();
            return;
        } else if (e.key === 'Enter' && activeIndex >= 0) {
            e.preventDefault();
            links[activeIndex].click();
            return;
        } else {
            return;
        }
        links.forEach((a, i) => a.classList.toggle('active', i === activeIndex));
    });
    document.addEventListener('click', e => {
        if (!e.target.closest('.search-wrap')) close();
    });
    document.addEventListener('keydown', e => {
        if (e.key !== '/' || e.ctrlKey || e.metaKey || e.altKey) return;
        const tag = document.activeElement?.tagName;
        if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return;
        e.preventDefault();
        input.focus();
        input.select();
    });
}

function initSearchPage() {
    const root = document.getElementById('search-page');
    if (!root) return;
    const input = document.getElementById('page-search-input');
    const resultsBox = document.getElementById('page-search-results');
    const countBox = document.getElementById('page-search-count');
    const typeButtons = [...root.querySelectorAll('[data-stype]')];

    const params = new URLSearchParams(location.search);
    let currentType = params.get('type') || '';
    input.value = params.get('q') || '';
    const topInput = document.getElementById('wiki-search-input');
    if (topInput && input.value) topInput.value = input.value;
    typeButtons.forEach(btn => btn.classList.toggle('on', btn.dataset.stype === currentType));

    let records = [];
    let limit = 60;

    function render() {
        const hits = queryRecords(records, input.value, currentType);
        countBox.textContent = `共 ${hits.length} 条结果`;
        resultsBox.replaceChildren();
        if (!hits.length) {
            resultsBox.append(el('p', {className: 'empty-msg', textContent: '没有匹配的条目，换个关键词或切换类型试试。'}));
            return;
        }
        for (const item of hits.slice(0, limit)) {
            const card = el('a', {className: 'search-card', href: outUrl(item.u)});
            if (item.i) card.append(el('img', {src: outUrl(item.i), alt: '', loading: 'lazy', decoding: 'async'}));
            const tagRow = el('div', {className: 'tag-row'}, el('span', {className: 'tag tag-accent', textContent: item.tl}));
            if (item.id && item.id !== item.n) {
                tagRow.append(el('span', {className: 'tag id-pill', textContent: item.id}));
            }
            card.append(el('div', {className: 'search-card-body'},
                tagRow,
                el('strong', {textContent: item.n}),
                el('small', {textContent: item.s || item.id}),
            ));
            resultsBox.append(card);
        }
        if (hits.length > limit) {
            const more = el('button', {type: 'button', className: 'btn-secondary', textContent: `加载更多（还有 ${hits.length - limit} 条）`});
            more.onclick = () => { limit += 80; render(); };
            resultsBox.append(el('div', {className: 'load-more-wrap', style: 'grid-column: 1 / -1'}, more));
        }
    }

    loadSearchIndex().then(data => {
        records = data;
        render();
    });

    input.addEventListener('input', () => { limit = 60; render(); });
    for (const btn of typeButtons) {
        btn.addEventListener('click', () => {
            currentType = btn.dataset.stype;
            typeButtons.forEach(b => b.classList.toggle('on', b === btn));
            limit = 60;
            render();
        });
    }
}

/* --------------------------------------------------------------------------
   4. Home Portal Filter, Generic Filter Bars & Hash Drawer Auto-Open
   -------------------------------------------------------------------------- */
function initPortalFilter() {
    const bar = document.querySelector('[data-portal-filter]');
    if (!bar) return;
    const buttons = [...bar.querySelectorAll('[data-pg]')];
    const cards = [...document.querySelectorAll('#catalog .portal-card')];
    for (const btn of buttons) {
        btn.addEventListener('click', () => {
            const group = btn.dataset.pg;
            buttons.forEach(b => b.classList.toggle('on', b === btn));
            for (const card of cards) {
                card.hidden = group !== 'all' && card.dataset.portalGroup !== group;
            }
        });
    }
}

function initFilterBars() {
    const bars = [...document.querySelectorAll('[data-filter-target]')];
    if (!bars.length) return;
    const byTarget = new Map();
    for (const bar of bars) {
        const sel = bar.dataset.filterTarget;
        if (!byTarget.has(sel)) byTarget.set(sel, []);
        byTarget.get(sel).push(bar);
    }

    for (const [selector, groupBars] of byTarget) {
        const items = [...document.querySelectorAll(selector)];
        const state = {q: '', keys: {}};
        const countEl = groupBars.map(b => b.querySelector('.filter-count')).find(Boolean);
        const container = groupBars[0].closest('section') || document;
        const drawers = [...container.querySelectorAll('details.field-drawer')];
        const demoGroups = [...container.querySelectorAll('.demo-cat-group')];

        function apply() {
            let shown = 0;
            const q = state.q.trim().toLowerCase();
            const qCompact = normQuery(q);
            const hasActiveFilter = Boolean(q) || Object.values(state.keys).some(Boolean);
            for (const item of items) {
                const hay = item.dataset.filterText || '';
                let ok = !q || hay.includes(q) || (qCompact && normQuery(hay).includes(qCompact));
                if (ok) {
                    for (const [k, v] of Object.entries(state.keys)) {
                        if (!v) continue;
                        const actual = (item.dataset[k] || '').split(/\s+/);
                        if (!actual.includes(v)) { ok = false; break; }
                    }
                }
                item.hidden = !ok;
                if (ok) shown++;
            }
            for (const drawer of drawers) {
                const visible = drawer.querySelectorAll('.vcard-scene:not([hidden])').length;
                if (hasActiveFilter) {
                    drawer.hidden = visible === 0;
                    if (visible > 0) drawer.open = true;
                } else {
                    drawer.hidden = false;
                }
            }
            for (const grp of demoGroups) {
                const visible = grp.querySelectorAll('.vcard:not([hidden])').length;
                grp.hidden = hasActiveFilter && visible === 0;
            }
            if (countEl) countEl.textContent = `显示 ${shown} / 共 ${items.length}`;
        }

        for (const bar of groupBars) {
            const search = bar.querySelector('.local-search');
            if (search) {
                search.addEventListener('input', () => { state.q = search.value; apply(); });
            }
            for (const btn of bar.querySelectorAll('[data-fk]')) {
                btn.addEventListener('click', () => {
                    const k = btn.dataset.fk;
                    const v = btn.dataset.fv;
                    state.keys[k] = (v === '' || state.keys[k] === v) ? '' : v;
                    for (const ob of groupBars.flatMap(b => [...b.querySelectorAll(`[data-fk="${k}"]`)])) {
                        const isMatch = state.keys[k] ? ob.dataset.fv === state.keys[k] : ob.dataset.fv === '';
                        ob.classList.toggle('on', isMatch);
                    }
                    apply();
                });
            }
        }
        apply();
    }

    for (const jump of document.querySelectorAll('[data-jump-video-only]')) {
        jump.addEventListener('click', () => {
            const btn = document.querySelector('#sec-scenarios [data-fk="hasVideo"][data-fv="yes"]');
            if (btn && !btn.classList.contains('on')) btn.click();
        });
    }
}

function initHashDrawer() {
    function openForHash() {
        const id = decodeURIComponent(location.hash.replace(/^#/, ''));
        if (!id) return;
        const target = document.getElementById(id);
        if (!target) return;
        const drawer = target.tagName === 'DETAILS' ? target : target.closest('details');
        if (drawer) {
            drawer.hidden = false;
            drawer.open = true;
            requestAnimationFrame(() => target.scrollIntoView({block: 'start'}));
        }
    }
    openForHash();
    window.addEventListener('hashchange', openForHash);
}

/* --------------------------------------------------------------------------
   5. Copy Command Helper (Scene No-Video Panel)
   -------------------------------------------------------------------------- */
function initCopyButtons() {
    for (const btn of document.querySelectorAll('[data-copy]')) {
        const orig = btn.textContent;
        btn.addEventListener('click', async () => {
            const text = btn.dataset.copy;
            try {
                if (navigator.clipboard?.writeText) {
                    await navigator.clipboard.writeText(text);
                } else {
                    const ta = el('textarea', {value: text, style: 'position:fixed;opacity:0'});
                    document.body.append(ta);
                    ta.select();
                    document.execCommand('copy');
                    ta.remove();
                }
                btn.textContent = '已复制 ✓';
                setTimeout(() => { btn.textContent = orig; }, 1600);
            } catch {
                btn.textContent = '请手动复制';
                setTimeout(() => { btn.textContent = orig; }, 1600);
            }
        });
    }
}

/* --------------------------------------------------------------------------
   6. Lazy-Loaded Species Overflow (Motions / Faces / Scenes) & Item Scenes
   -------------------------------------------------------------------------- */
const speciesCache = new Map();
function loadSpeciesData(speciesId) {
    if (!speciesCache.has(speciesId)) {
        speciesCache.set(
            speciesId,
            fetch(`${TO_WIKI}data/species/${encodeURIComponent(speciesId)}.json`)
                .then(res => (res.ok ? res.json() : {motions: [], faces: [], scenes: []}))
                .catch(() => ({motions: [], faces: [], scenes: []})),
        );
    }
    return speciesCache.get(speciesId);
}

function renderLazyMotionCard(row) {
    const tags = [
        el('span', {className: 'tag', textContent: row.fl}),
        el('span', {className: 'tag tag-soft', textContent: row.tl}),
    ];
    if (row.lp) tags.push(el('span', {className: 'tag', textContent: '循环'}));
    return el('a', {className: 'chip-card', href: outUrl(row.u)},
        el('strong', {textContent: row.n}),
        el('small', {textContent: `${row.id} · ${row.d}秒 · ${row.mc} 形态`}),
        el('div', {className: 'tag-row'}, ...tags),
    );
}

function renderLazyFaceCard(row) {
    const media = el('div', {className: 'vcard-media face-media'});
    if (row.i) {
        media.append(el('img', {className: 'face-thumb', src: outUrl(row.i), alt: row.n, loading: 'lazy', decoding: 'async'}));
    } else {
        media.append(el('div', {className: 'img-placeholder', textContent: '无图'}));
    }
    const badges = [];
    if (row.ab) badges.push(el('span', {className: 'tag tag-ab', textContent: '双帧'}));
    if (row.sit) badges.push(el('span', {className: 'tag tag-sit', textContent: row.sit}));
    const bodyBox = el('div', {className: 'vcard-body'},
        el('strong', {textContent: row.n}),
        el('small', {textContent: `${row.fl} · 档${row.r}`}),
    );
    if (badges.length) bodyBox.append(el('div', {className: 'tag-row'}, ...badges));
    return el('a', {className: 'vcard vcard-face vcard-compact', href: outUrl(row.u)}, media, bodyBox);
}

function renderLazySceneCard(row) {
    const card = el('a', {
        className: row.v ? 'vcard vcard-scene has-video' : 'vcard vcard-scene vcard-scene-compact',
        href: outUrl(row.u),
    });
    if (row.v && row.i) {
        card.append(el('div', {className: 'vcard-media video-media'},
            el('img', {src: outUrl(row.i), alt: row.n, loading: 'lazy', decoding: 'async'}),
            el('span', {className: 'play-pill', textContent: '▶ 录像'}),
        ));
    }
    const tags = [el('span', {className: row.v ? 'tag tag-video' : 'tag tag-soft', textContent: row.v ? '▶ 含录像' : '游戏内试玩'})];
    if (row.mc) tags.push(el('span', {className: 'tag', textContent: `${row.mc} 形态`}));
    if (row.ic) tags.push(el('span', {className: 'tag', textContent: `${row.ic} 物品`}));
    const bodyBox = el('div', {className: 'vcard-body'},
        el('strong', {textContent: row.n}),
        el('small', {textContent: row.ft}),
        el('div', {className: 'tag-row'}, ...tags),
    );
    if (row.w) bodyBox.append(el('p', {className: 'card-snippet', textContent: row.w}));
    card.append(bodyBox);
    return card;
}

function mountPaginatedList(mount, rows, opts) {
    const {placeholder, gridClass, pageSize, filterGroups, matchRow, renderRow} = opts;
    let query = '';
    let activeGroup = '';
    let limit = pageSize;

    const search = el('input', {type: 'search', className: 'local-search', placeholder});
    const count = el('span', {className: 'filter-count'});
    const pills = el('div', {className: 'filter-pills'});
    const grid = el('div', {className: gridClass});
    const moreBtn = el('button', {type: 'button', className: 'btn-secondary', hidden: true});
    const moreWrap = el('div', {className: 'load-more-wrap'}, moreBtn);

    const groupBtns = [];
    for (const [val, label] of filterGroups) {
        const b = el('button', {type: 'button', className: val === '' ? 'filter-btn on' : 'filter-btn', textContent: label});
        b.addEventListener('click', () => {
            activeGroup = val;
            groupBtns.forEach(x => x.classList.toggle('on', x === b));
            limit = pageSize;
            render();
        });
        groupBtns.push(b);
        pills.append(b);
    }

    function render() {
        const q = query.trim().toLowerCase();
        const qCompact = normQuery(q);
        const hits = rows.filter(r => matchRow(r, q, qCompact, activeGroup));
        count.textContent = `显示 ${Math.min(limit, hits.length)} / 共 ${hits.length}`;
        grid.replaceChildren();
        if (!hits.length) {
            grid.append(el('p', {className: 'empty-msg', textContent: '当前条件下没有匹配条目。'}));
            moreBtn.hidden = true;
            return;
        }
        const frag = document.createDocumentFragment();
        for (const r of hits.slice(0, limit)) frag.append(renderRow(r));
        grid.append(frag);
        moreBtn.hidden = hits.length <= limit;
        if (!moreBtn.hidden) moreBtn.textContent = `加载更多（还有 ${hits.length - limit} 项）`;
    }

    search.addEventListener('input', () => { query = search.value; limit = pageSize; render(); });
    moreBtn.addEventListener('click', () => { limit += pageSize; render(); });

    const bar = el('div', {className: 'filter-bar'}, search, ...(filterGroups.length ? [pills] : []), count);
    mount.replaceChildren(bar, grid, moreWrap);
    render();
}

function initLazySpecies() {
    for (const panel of document.querySelectorAll('[data-lazy-species]')) {
        const spId = panel.dataset.lazySpecies;
        const kind = panel.dataset.lazyKind;
        const trigger = panel.querySelector('[data-lazy-trigger]');
        const mount = panel.querySelector('.lazy-mount');
        if (!trigger || !mount) continue;
        const origLabel = trigger.textContent;
        let loaded = false;

        trigger.addEventListener('click', async () => {
            if (loaded) {
                mount.hidden = !mount.hidden;
                trigger.textContent = mount.hidden ? origLabel : '收起全部列表';
                return;
            }
            trigger.disabled = true;
            trigger.textContent = '正在加载…';
            const data = await loadSpeciesData(spId);
            const rows = data[kind] || [];
            if (kind === 'motions') {
                const fams = [...new Map(rows.map(r => [r.f, r.fl])).entries()];
                mountPaginatedList(mount, rows, {
                    placeholder: '筛选动作中文名或编号…',
                    gridClass: 'chip-grid',
                    pageSize: 24,
                    filterGroups: [['', '全部动作族'], ...fams],
                    matchRow: (r, q, qc, g) => (!g || r.f === g) && (!q || `${r.n} ${r.id} ${r.fl}`.toLowerCase().includes(q) || normQuery(`${r.n}${r.id}`).includes(qc)),
                    renderRow: renderLazyMotionCard,
                });
            } else if (kind === 'faces') {
                const fams = [...new Map(rows.map(r => [r.f, r.fl])).entries()];
                mountPaginatedList(mount, rows, {
                    placeholder: '筛选表情名或编号…',
                    gridClass: 'card-grid card-grid-faces',
                    pageSize: 24,
                    filterGroups: [['', '全部情绪族'], ...fams],
                    matchRow: (r, q, qc, g) => (!g || r.f === g) && (!q || `${r.n} ${r.id} ${r.fl} ${r.sit}`.toLowerCase().includes(q) || normQuery(`${r.n}${r.id}`).includes(qc)),
                    renderRow: renderLazyFaceCard,
                });
            } else if (kind === 'scenes') {
                mountPaginatedList(mount, rows, {
                    placeholder: '筛选场景编号、标题、场地或看点…',
                    gridClass: 'card-grid card-grid-scenes',
                    pageSize: 16,
                    filterGroups: [['', '全部场景'], ['yes', '只看有录像'], ['no', '只看暂无录像']],
                    matchRow: (r, q, qc, g) => (g === '' || (g === 'yes' ? r.v : !r.v)) && (!q || `${r.n} ${r.id} ${r.ft} ${r.w}`.toLowerCase().includes(q) || normQuery(`${r.n}${r.id}`).includes(qc)),
                    renderRow: renderLazySceneCard,
                });
            }
            loaded = true;
            mount.hidden = false;
            trigger.disabled = false;
            trigger.textContent = '收起全部列表';
        });
    }
}

let itemScenesCache = null;
function initLazyItemScenes() {
    for (const panel of document.querySelectorAll('[data-lazy-item-scenes]')) {
        const iid = panel.dataset.lazyItemScenes;
        const trigger = panel.querySelector('[data-lazy-trigger]');
        const mount = panel.querySelector('.lazy-mount');
        if (!trigger || !mount) continue;
        const origLabel = trigger.textContent;
        let loaded = false;

        trigger.addEventListener('click', async () => {
            if (loaded) {
                mount.hidden = !mount.hidden;
                trigger.textContent = mount.hidden ? origLabel : '收起全部场景';
                return;
            }
            trigger.disabled = true;
            trigger.textContent = '正在加载…';
            if (!itemScenesCache) {
                itemScenesCache = fetch(`${TO_WIKI}data/item-scenes.json`)
                    .then(res => (res.ok ? res.json() : {}))
                    .catch(() => ({}));
            }
            const all = await itemScenesCache;
            const rows = all[iid] || [];
            mountPaginatedList(mount, rows, {
                placeholder: '筛选场景编号、标题或场地…',
                gridClass: 'card-grid card-grid-scenes',
                pageSize: 16,
                filterGroups: [['', '全部'], ['yes', '只看有录像'], ['no', '只看暂无录像']],
                matchRow: (r, q, qc, g) => (g === '' || (g === 'yes' ? r.v : !r.v)) && (!q || `${r.n} ${r.id} ${r.ft} ${r.w}`.toLowerCase().includes(q) || normQuery(`${r.n}${r.id}`).includes(qc)),
                renderRow: renderLazySceneCard,
            });
            loaded = true;
            mount.hidden = false;
            trigger.disabled = false;
            trigger.textContent = '收起全部场景';
        });
    }
}

/* --------------------------------------------------------------------------
   7. Paginated Archive Browser (wiki/archive/index.html)
   -------------------------------------------------------------------------- */
function initArchiveBrowser() {
    const root = document.getElementById('archive-browser');
    if (!root) return;
    const queryInput = document.getElementById('archive-query');
    const grid = document.getElementById('archive-grid');
    const countEl = document.getElementById('archive-count');
    const moreBtn = document.getElementById('archive-more');
    const videoBtn = document.getElementById('archive-video-only');
    const catBtns = [...root.querySelectorAll('[data-acat]')];
    const cmdBtns = [...root.querySelectorAll('[data-acmd]')];

    const params = new URLSearchParams(location.search);
    let activeCat = params.get('cat') || '';
    let activeCmd = params.get('cmd') || '';
    let videoOnly = false;
    let query = params.get('q') || '';
    if (query) queryInput.value = query;
    catBtns.forEach(b => b.classList.toggle('on', b.dataset.acat === activeCat));
    cmdBtns.forEach(b => b.classList.toggle('on', b.dataset.acmd === activeCmd));

    let rows = null;
    let limit = 24;
    const BATCH = 24;

    function buildTopicNode(t) {
        const card = el('a', {className: 'vcard vcard-topic', href: outUrl(t.u)});
        if (t.i) {
            const media = el('div', {className: 'vcard-media topic-media'},
                el('img', {src: outUrl(t.i), alt: t.n, loading: 'lazy', decoding: 'async'}),
            );
            if (t.vc) media.append(el('span', {className: 'play-pill', textContent: `▶ ${t.vc} 视频`}));
            card.append(media);
        } else if (t.vc) {
            card.append(el('div', {className: 'vcard-media topic-media'},
                el('div', {className: 'img-placeholder', textContent: `▶ ${t.vc} 视频`}),
            ));
        }
        const tags = [
            el('span', {className: 'tag', textContent: t.d}),
            el('span', {className: 'tag tag-soft', textContent: t.cmdl}),
            el('span', {className: 'tag tag-cat', textContent: t.cl}),
        ];
        if (t.ic) tags.push(el('span', {className: 'tag', textContent: `${t.ic} 图`}));
        card.append(el('div', {className: 'vcard-body'},
            el('strong', {textContent: t.n}),
            el('small', {className: 'id-sub', textContent: t.id}),
            el('div', {className: 'tag-row'}, ...tags),
        ));
        return card;
    }

    async function ensureLoaded() {
        if (rows !== null) return rows;
        const res = await fetch(`${TO_WIKI}data/archive.json`).catch(() => null);
        rows = res?.ok ? await res.json() : [];
        return rows;
    }

    async function render() {
        const all = await ensureLoaded();
        const q = query.trim().toLowerCase();
        const qc = normQuery(q);
        const hits = all.filter(t => {
            if (activeCat && t.c !== activeCat) return false;
            if (activeCmd && t.cmd !== activeCmd) return false;
            if (videoOnly && !t.vc) return false;
            if (q) {
                const hay = `${t.n} ${t.id} ${t.d} ${t.cmdl} ${t.cl}`.toLowerCase();
                if (!hay.includes(q) && (!qc || !normQuery(hay).includes(qc))) return false;
            }
            return true;
        });
        countEl.textContent = `显示 ${Math.min(limit, hits.length)} / 共 ${hits.length} 项`;
        grid.replaceChildren();
        if (!hits.length) {
            grid.append(el('p', {className: 'empty-msg', textContent: '当前条件下没有匹配的专题归档。'}));
            moreBtn.hidden = true;
            return;
        }
        const frag = document.createDocumentFragment();
        for (const t of hits.slice(0, limit)) frag.append(buildTopicNode(t));
        grid.append(frag);
        moreBtn.hidden = hits.length <= limit;
        if (!moreBtn.hidden) moreBtn.textContent = `加载更多（还有 ${hits.length - limit} 项）`;
    }

    queryInput.addEventListener('input', () => { query = queryInput.value; limit = BATCH; render(); });
    for (const btn of catBtns) {
        btn.addEventListener('click', () => {
            activeCat = (btn.dataset.acat === '' || activeCat === btn.dataset.acat) ? '' : btn.dataset.acat;
            catBtns.forEach(b => b.classList.toggle('on', activeCat ? b.dataset.acat === activeCat : b.dataset.acat === ''));
            limit = BATCH;
            render();
        });
    }
    for (const btn of cmdBtns) {
        btn.addEventListener('click', () => {
            activeCmd = (btn.dataset.acmd === '' || activeCmd === btn.dataset.acmd) ? '' : btn.dataset.acmd;
            cmdBtns.forEach(b => b.classList.toggle('on', activeCmd ? b.dataset.acmd === activeCmd : b.dataset.acmd === ''));
            limit = BATCH;
            render();
        });
    }
    if (videoBtn) {
        videoBtn.addEventListener('click', () => {
            videoOnly = !videoOnly;
            videoBtn.classList.toggle('on', videoOnly);
            limit = BATCH;
            render();
        });
    }
    moreBtn.addEventListener('click', () => { limit += BATCH; render(); });

    if (activeCat || activeCmd || query) {
        render();
    } else {
        // Preload index silently so "加载更多" and filtering respond instantaneously.
        ensureLoaded();
    }
}

/* --------------------------------------------------------------------------
   8. Inline 3D Player Embed & Model Switcher (Species / Motion / Performance)
   -------------------------------------------------------------------------- */
function initInlinePlayer() {
    const stage = document.querySelector('.visual-stage[data-embed-src]');
    if (!stage) return;
    const toggleBtn = stage.querySelector('[data-toggle-player]');
    const fullLink = stage.querySelector('[data-full-link]');
    const posterImg = stage.querySelector('.hero-img, .img-placeholder');
    let frame = null;

    function openPlayer(src) {
        if (!frame) {
            frame = el('iframe', {className: 'embed-frame', title: '实时三维预览', allow: 'autoplay'});
            stage.prepend(frame);
        }
        frame.src = src;
        frame.hidden = false;
        if (posterImg) posterImg.hidden = true;
        if (toggleBtn) toggleBtn.textContent = '■ 收起三维视图';
    }

    function closePlayer() {
        if (frame) {
            frame.remove();
            frame = null;
        }
        if (posterImg) posterImg.hidden = false;
        if (toggleBtn) toggleBtn.textContent = '▶ 播放三维预览';
    }

    if (toggleBtn) {
        const origLabel = toggleBtn.textContent;
        toggleBtn.addEventListener('click', () => {
            if (frame) {
                closePlayer();
                toggleBtn.textContent = origLabel;
            } else {
                openPlayer(stage.dataset.embedSrc);
            }
        });
    }

    const pills = [...document.querySelectorAll('.model-switcher:not([data-video-switcher]) .model-pill')];
    for (const pill of pills) {
        pill.addEventListener('click', () => {
            pills.forEach(p => p.classList.toggle('on', p === pill));
            stage.dataset.embedSrc = pill.dataset.playerSrc;
            if (fullLink && pill.dataset.fullSrc) fullLink.href = pill.dataset.fullSrc;
            openPlayer(pill.dataset.playerSrc);
        });
    }
}

function initVideoSwitcher() {
    const switcher = document.querySelector('[data-video-switcher]');
    if (!switcher) return;
    const video = switcher.closest('.video-stage')?.querySelector('video');
    if (!video) return;
    const pills = [...switcher.querySelectorAll('[data-video-src]')];
    function select(idx, autoplay) {
        if (idx < 0 || idx >= pills.length) return;
        pills.forEach((p, i) => p.classList.toggle('on', i === idx));
        video.src = pills[idx].dataset.videoSrc;
        if (autoplay) video.play().catch(() => {});
    }
    pills.forEach((pill, i) => pill.addEventListener('click', () => select(i, true)));
    video.addEventListener('ended', () => {
        const cur = pills.findIndex(p => p.classList.contains('on'));
        if (cur >= 0 && cur + 1 < pills.length) select(cur + 1, true);
    });
}

/* --------------------------------------------------------------------------
   9. Lazy-Loaded Sounds & Lines Browser (wiki/sounds/index.html)
   -------------------------------------------------------------------------- */
function initSoundsBrowser() {
    const root = document.getElementById('sounds-browser');
    if (!root) return;
    const speciesBtns = [...root.querySelectorAll('[data-sound-species]')];
    const ageBtns = [...root.querySelectorAll('[data-sound-age]')];
    const queryInput = document.getElementById('sound-query');
    const eventSelect = document.getElementById('sound-event');
    const countEl = document.getElementById('sound-count');
    const listEl = document.getElementById('sound-list');
    const moreBtn = document.getElementById('sound-more');
    const speciesLink = document.getElementById('sound-species-link');

    const AGE_LABELS = {adult: '成体口吻', young: '幼语声线', juvenile: '子油声线', baby: '赤油声线', song: '生态哼唱'};
    const SPECIES_NAMES = {
        reimu: '灵梦', marisa: '魔理沙', chen: '橙', alice: '爱丽丝',
        patchouli: '帕秋莉', myon: '妖梦', remilia: '蕾米莉亚', flandre: '芙兰',
    };
    const cache = new Map();
    const params = new URLSearchParams(location.search);

    let eventLabels = {};
    let currentSpecies = params.get('species') || speciesBtns[0]?.dataset.soundSpecies || 'reimu';
    if (!speciesBtns.some(b => b.dataset.soundSpecies === currentSpecies)) {
        currentSpecies = speciesBtns[0]?.dataset.soundSpecies || 'reimu';
    }
    let currentAge = '';
    let currentEvent = params.get('event') || '';
    if (params.get('q')) queryInput.value = params.get('q');

    let currentRows = [];
    let filtered = [];
    let rendered = 0;
    const BATCH = 60;

    function eventZh(ev) {
        return eventLabels[ev] || ev;
    }

    function updateSpeciesLink(sp) {
        if (!speciesLink) return;
        speciesLink.href = `${TO_WIKI}species/${encodeURIComponent(sp)}.html`;
        speciesLink.textContent = `查看「${SPECIES_NAMES[sp] || sp}」形态页 →`;
    }

    function pauseOthers(activeAudio) {
        for (const a of listEl.querySelectorAll('audio')) {
            if (a !== activeAudio && !a.paused) a.pause();
        }
    }

    function appendBatch() {
        const frag = document.createDocumentFragment();
        const slice = filtered.slice(rendered, rendered + BATCH);
        for (const [zh, ja, age, events, url, dur] of slice) {
            const audio = el('audio', {controls: true, preload: 'none', src: url});
            audio.addEventListener('play', () => pauseOthers(audio));
            const tags = [
                el('span', {className: 'tag tag-accent', textContent: AGE_LABELS[age] || age}),
                ...(dur ? [el('span', {className: 'tag', textContent: `${dur}秒`})] : []),
                ...events.slice(0, 5).map(ev => el('span', {className: 'tag tag-soft', textContent: eventZh(ev), title: ev})),
            ];
            frag.append(el('div', {className: 'sound-row'},
                el('div', {className: 'sound-text'},
                    el('strong', {textContent: zh || ja || '（无文本）'}),
                    ...(ja && ja !== zh ? [el('span', {className: 'sound-ja', textContent: ja})] : []),
                    el('div', {className: 'tag-row'}, ...tags),
                ),
                audio,
            ));
        }
        listEl.append(frag);
        rendered += slice.length;
        moreBtn.hidden = rendered >= filtered.length;
        if (!moreBtn.hidden) moreBtn.textContent = `加载更多（已显示 ${rendered} / ${filtered.length}）`;
    }

    function applyFilter() {
        const q = queryInput.value.trim().toLowerCase();
        const qc = normQuery(q);
        filtered = currentRows.filter(([zh, ja, age, events]) => {
            if (currentAge && age !== currentAge) return false;
            if (currentEvent && !events.includes(currentEvent)) return false;
            if (q) {
                const hitText = zh.toLowerCase().includes(q) || ja.toLowerCase().includes(q);
                const hitEv = events.some(e => e.toLowerCase().includes(q) || eventZh(e).toLowerCase().includes(q) || (qc && normQuery(e).includes(qc)));
                if (!hitText && !hitEv) return false;
            }
            return true;
        });
        countEl.textContent = `匹配 ${filtered.length} / 共 ${currentRows.length} 条`;
        listEl.replaceChildren();
        rendered = 0;
        if (!filtered.length) {
            listEl.append(el('p', {className: 'empty-msg', textContent: '当前条件下没有匹配的语音条目。'}));
            moreBtn.hidden = true;
            return;
        }
        appendBatch();
    }

    async function loadSpecies(sp) {
        currentSpecies = sp;
        speciesBtns.forEach(b => b.classList.toggle('on', b.dataset.soundSpecies === sp));
        updateSpeciesLink(sp);
        countEl.textContent = '正在加载该物种语音…';
        if (!cache.has(sp)) {
            const res = await fetch(`${TO_WIKI}data/sounds-${encodeURIComponent(sp)}.json`);
            cache.set(sp, res.ok ? await res.json() : []);
        }
        currentRows = cache.get(sp);
        applyFilter();
    }

    for (const btn of speciesBtns) {
        btn.addEventListener('click', () => loadSpecies(btn.dataset.soundSpecies));
    }
    for (const btn of ageBtns) {
        btn.addEventListener('click', () => {
            currentAge = btn.dataset.soundAge;
            ageBtns.forEach(b => b.classList.toggle('on', b === btn));
            applyFilter();
        });
    }
    queryInput.addEventListener('input', applyFilter);
    eventSelect.addEventListener('change', () => { currentEvent = eventSelect.value; applyFilter(); });
    moreBtn.addEventListener('click', appendBatch);

    fetch(`${TO_WIKI}data/sounds-meta.json`)
        .then(res => (res.ok ? res.json() : {}))
        .then(meta => {
            eventLabels = meta.eventLabels || {};
            if (currentEvent && ![...eventSelect.options].some(o => o.value === currentEvent)) {
                eventSelect.add(new Option(eventZh(currentEvent), currentEvent));
            }
            eventSelect.value = currentEvent;
        })
        .catch(() => {})
        .finally(() => loadSpecies(currentSpecies));
}

/* --------------------------------------------------------------------------
   Boot
   -------------------------------------------------------------------------- */
if (isBrowser) {
    initSidebar();
    initPendingBadge();
    initTopbarSearch();
    initSearchPage();
    initPortalFilter();
    initFilterBars();
    initHashDrawer();
    initCopyButtons();
    initLazySpecies();
    initLazyItemScenes();
    initArchiveBrowser();
    initInlinePlayer();
    initVideoSwitcher();
    initSoundsBrowser();
}
