import {mountVerdicts} from './verdicts.js';

// The in-game 待看 rows, read from the current TODO on every page load. A verdict id carries the scene and the installed
// runtime commit, so a new verdict is written under the current runtime; the server resolves which record judges the card
// now (a demo's verdict belongs to its video, a hands-on card's carries over between identical-content runtimes) and the
// card shows that record until it is judged again.
function el(tag, props = {}, ...children) {
    const node = Object.assign(document.createElement(tag), props);
    node.append(...children);
    return node;
}

function card(row, runtime, resolved) {
    const scene = row.scenes[0];
    const meta = el('div', {className: 'meta'}, el('span', {className: row.status === '复测失败' ? 'chip-status retest' : 'chip-status', textContent: row.status}),
        el('span', {className: 'badge', textContent: '待审'}));
    if (row.fresh) meta.append(el('span', {className: 'chip-new', textContent: '新'}));
    const verdict = el('div', {});
    verdict.dataset.verdictId = `playtest.${scene.id}.${runtime}`;
    verdict.dataset.verdictLookupId = resolved(scene.id);
    verdict.dataset.kind = 'playtest';
    verdict.dataset.title = scene.label;
    const article = el('article', {className: 'card'}, el('h3', {textContent: scene.label}), meta);
    if (row.watch) article.append(el('p', {className: 'decision', textContent: '看点：' + row.watch}));
    article.append(verdict);
    article.dataset.reviewable = '';
    article.dataset.status = 'pending';
    return article;
}

const section = document.querySelector('#playtest-live');
const cards = section.querySelector('.cards');
try {
    const response = await fetch('/playtest');
    const list = await response.json();
    if (!response.ok) throw new Error(list.error);
    const runtime = list.until.slice(0, 9);
    // The record that judges the scene now, or '' while no record applies (the card waits).
    const resolved = scene => list.verdicts?.[scene]?.id ?? '';
    // One heading per field in the scenes-catalog order, rows in payload order inside a field (as the in-game tab).
    const byField = Map.groupBy(list.items, row => row.scenes[0].field);
    const rank = name => (list.fields.includes(name) ? list.fields.indexOf(name) : list.fields.length);
    for (const name of [...byField.keys()].sort((a, b) => rank(a) - rank(b))) {
        cards.append(el('h4', {className: 'field', textContent: name}));
        for (const row of byField.get(name)) cards.append(card(row, runtime, resolved));
    }
    // Manually listed scenes use the same runtime-commit id as the live rows; a scene already listed there is shown once.
    const liveScenes = new Set(list.items.map(row => row.scenes[0].id));
    for (const article of [...cards.querySelectorAll('[data-manual-scene]')]) {
        if (liveScenes.has(article.dataset.manualScene)) {
            article.remove();
            continue;
        }
        const verdict = article.querySelector('.manual-verdict');
        verdict.dataset.verdictId = `playtest.${article.dataset.manualScene}.${runtime}`;
        verdict.dataset.verdictLookupId = resolved(article.dataset.manualScene);
        verdict.dataset.kind = 'playtest';
        verdict.dataset.title = article.dataset.title;
        article.dataset.reviewable = '';
        article.dataset.status = 'pending';
        cards.append(article);
    }
    section.querySelector('small').replaceChildren('待审 ', el('span', {className: 'pending-count', textContent: list.items.length}),
        ` / 共 ${list.items.length} ｜ 运行包 ${runtime}`);
    if (!list.items.length) cards.append(el('p', {textContent: '待办里没有待试玩的场景。'}));
    await mountVerdicts(cards.querySelectorAll('[data-verdict-id]'));
} catch (error) {
    section.querySelector('small').textContent = '读取失败';
    cards.append(el('p', {textContent: '无法读取试玩清单，请检查本地预览服务。' + error.message}));
} finally {
    document.body.classList.remove('loading');
}
