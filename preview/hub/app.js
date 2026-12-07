/* 油库里工作台 Wiki 前端交互：侧栏抽屉、全站检索、待审角标、分类筛选、内嵌 3D 播放器、按需语音试听 */

const body = document.body;
const TO_OUT = body.dataset.toOut ?? './';
const TO_WIKI = body.dataset.toWiki ?? './wiki/';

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
   1. Mobile Sidebar Drawer
   -------------------------------------------------------------------------- */
function initSidebar() {
    const toggle = document.getElementById('sidebar-toggle');
    const backdrop = document.getElementById('sidebar-backdrop');
    if (!toggle || !backdrop) return;

    function setOpen(open) {
        body.classList.toggle('sidebar-open', open);
        toggle.setAttribute('aria-expanded', String(open));
        backdrop.hidden = !open;
    }

    toggle.addEventListener('click', () => setOpen(!body.classList.contains('sidebar-open')));
    backdrop.addEventListener('click', () => setOpen(false));
    document.addEventListener('keydown', e => {
        if (e.key === 'Escape' && body.classList.contains('sidebar-open')) setOpen(false);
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

function scoreMatch(item, tokens, fullQuery) {
    const name = (item.n || '').toLowerCase();
    const id = (item.id || '').toLowerCase();
    const hay = `${name} ${id} ${(item.s || '').toLowerCase()} ${(item.tl || '').toLowerCase()}`;
    for (const tok of tokens) {
        if (!hay.includes(tok)) return -1;
    }
    let score = 0;
    if (name === fullQuery || id === fullQuery) score += 100;
    else if (name.startsWith(fullQuery) || id.startsWith(fullQuery)) score += 60;
    else if (name.includes(fullQuery)) score += 35;
    if (item.t === 'species' || item.t === 'item' || item.t === 'expression') score += 15;
    if (item.tl === '录像') score += 12;
    return score;
}

function queryRecords(records, rawQuery, typeFilter = '') {
    const q = rawQuery.trim().toLowerCase();
    const tokens = q ? q.split(/\s+/).filter(Boolean) : [];
    const out = [];
    for (const item of records) {
        if (typeFilter && item.t !== typeFilter) continue;
        if (!tokens.length) {
            out.push([0, item]);
            continue;
        }
        const sc = scoreMatch(item, tokens, q);
        if (sc >= 0) out.push([sc, item]);
    }
    if (tokens.length) out.sort((a, b) => b[0] - a[0]);
    return out.map(pair => pair[1]);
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
            if (item.i) row.append(el('img', {src: outUrl(item.i), alt: '', loading: 'lazy'}));
            row.append(
                el('span', {className: 'tag tag-accent', textContent: item.tl}),
                el('div', {className: 'search-item-text'},
                    el('strong', {textContent: item.n}),
                    el('small', {textContent: item.s || item.id})),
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
    let limit = 80;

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
            if (item.i) card.append(el('img', {src: outUrl(item.i), alt: '', loading: 'lazy'}));
            card.append(el('div', {className: 'search-card-body'},
                el('div', {className: 'tag-row'}, el('span', {className: 'tag tag-accent', textContent: item.tl})),
                el('strong', {textContent: item.n}),
                el('small', {textContent: item.s || item.id}),
            ));
            resultsBox.append(card);
        }
        if (hits.length > limit) {
            const more = el('button', {type: 'button', className: 'btn-secondary', textContent: `加载更多（还有 ${hits.length - limit} 条）`});
            more.onclick = () => { limit += 100; render(); };
            resultsBox.append(el('div', {className: 'load-more-wrap', style: 'grid-column: 1 / -1'}, more));
        }
    }

    loadSearchIndex().then(data => {
        records = data;
        render();
    });

    input.addEventListener('input', () => { limit = 80; render(); });
    for (const btn of typeButtons) {
        btn.addEventListener('click', () => {
            currentType = btn.dataset.stype;
            typeButtons.forEach(b => b.classList.toggle('on', b === btn));
            limit = 80;
            render();
        });
    }
}

/* --------------------------------------------------------------------------
   4. Home Portal Filter & Generic Category/Archive Filter Bars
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

        function apply() {
            let shown = 0;
            const q = state.q.trim().toLowerCase();
            for (const item of items) {
                let ok = !q || (item.dataset.filterText || '').includes(q);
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
                    if (v === '' || state.keys[k] === v) {
                        state.keys[k] = v === '' ? '' : '';
                    } else {
                        state.keys[k] = v;
                    }
                    // Toggle button visual state across sibling buttons with same key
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
}

/* --------------------------------------------------------------------------
   5. Inline 3D Player Embed & Model Switcher (Species / Motion / Performance)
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
            frame = el('iframe', {className: 'embed-frame', title: '实时 3D 预览', allow: 'autoplay'});
            stage.prepend(frame);
        }
        frame.src = src;
        frame.hidden = false;
        if (posterImg) posterImg.hidden = true;
        if (toggleBtn) toggleBtn.textContent = '■ 收起 3D 视图';
    }

    function closePlayer() {
        if (frame) {
            frame.remove();
            frame = null;
        }
        if (posterImg) posterImg.hidden = false;
        if (toggleBtn) toggleBtn.textContent = '▶ 播放 3D 预览';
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
   6. Lazy-Loaded Sounds & Lines Browser (wiki/sounds/index.html)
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

    const AGE_LABELS = {adult: '成体口吻', young: '幼语声线', juvenile: '子油声线', baby: '赤油声线', song: '生态哼唱'};
    const cache = new Map();
    const params = new URLSearchParams(location.search);

    let currentSpecies = params.get('species') || speciesBtns[0]?.dataset.soundSpecies || 'reimu';
    if (!speciesBtns.some(b => b.dataset.soundSpecies === currentSpecies)) {
        currentSpecies = speciesBtns[0]?.dataset.soundSpecies || 'reimu';
    }
    let currentAge = '';
    let currentEvent = params.get('event') || '';
    if (currentEvent && ![...eventSelect.options].some(o => o.value === currentEvent)) {
        eventSelect.add(new Option(currentEvent, currentEvent));
    }
    eventSelect.value = currentEvent;
    speciesBtns.forEach(b => b.classList.toggle('on', b.dataset.soundSpecies === currentSpecies));

    let currentRows = [];
    let filtered = [];
    let rendered = 0;
    const BATCH = 60;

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
                ...(dur ? [el('span', {className: 'tag', textContent: `${dur}s`})] : []),
                ...events.slice(0, 5).map(ev => el('span', {className: 'tag tag-soft', textContent: ev})),
            ];
            frag.append(el('div', {className: 'sound-row'},
                el('div', {className: 'sound-text'},
                    el('strong', {textContent: zh || ja || '(无文本)'}),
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
        filtered = currentRows.filter(([zh, ja, age, events]) => {
            if (currentAge && age !== currentAge) return false;
            if (currentEvent && !events.includes(currentEvent)) return false;
            if (q && !(zh.toLowerCase().includes(q) || ja.toLowerCase().includes(q) || events.some(e => e.toLowerCase().includes(q)))) {
                return false;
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

    loadSpecies(currentSpecies);
}

/* --------------------------------------------------------------------------
   Boot
   -------------------------------------------------------------------------- */
initSidebar();
initPendingBadge();
initTopbarSearch();
initSearchPage();
initPortalFilter();
initFilterBars();
initInlinePlayer();
initVideoSwitcher();
initSoundsBrowser();
