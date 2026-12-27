const labels = {pass: '通过', fail: '不通过'};
const NOTE_LIMIT = 500;

export async function api(path, options) {
    const response = await fetch(path, options);
    const result = await response.json();
    if (!response.ok) throw new Error(result.error);
    return result;
}

function el(tag, props = {}, ...children) {
    const node = Object.assign(document.createElement(tag), props);
    node.append(...children);
    return node;
}

export function formatTime(ts) {
    const date = new Date(ts);
    if (Number.isNaN(date.getTime())) return '';
    const two = value => String(value).padStart(2, '0');
    return `${date.getMonth() + 1}-${date.getDate()} ${two(date.getHours())}:${two(date.getMinutes())}`;
}

function showControls(target, record, onChange) {
    const id = target.dataset.verdictId;
    const title = target.dataset.title;
    let current = record;

    const status = el('output', {className: 'verdict-status'});
    status.setAttribute('role', 'status');
    const summary = el('p', {className: 'verdict-summary'});
    const buttons = Object.entries(labels).map(([value, text]) =>
        el('button', {type: 'button', value, textContent: text, className: 'verdict-' + value}));
    const [passButton, failButton] = buttons;
    const row = el('div', {className: 'verdict-buttons', role: 'group'}, ...buttons);
    row.setAttribute('aria-label', '审阅结论');

    const note = el('textarea', {rows: 2, maxLength: NOTE_LIMIT, placeholder: '留言（可选，通过也能写）'});
    note.setAttribute('aria-label', '留言');
    const counter = el('span', {className: 'note-count'});
    const saveNote = el('button', {type: 'button', textContent: '保存留言', className: 'save-note'});
    const actions = el('div', {className: 'note-actions'}, saveNote, counter);

    // What stands in the box and is not saved yet; a poll must not overwrite it.
    const unsaved = () => note.value !== (current?.note ?? '');
    const updateNote = () => {
        counter.textContent = `${[...note.value].length} / ${NOTE_LIMIT}`;
        saveNote.hidden = !current || !unsaved();
        actions.hidden = saveNote.hidden && !note.value;
    };
    note.oninput = updateNote;

    function render() {
        passButton.setAttribute('aria-pressed', String(current?.verdict === 'pass'));
        failButton.setAttribute('aria-pressed', String(current?.verdict === 'fail'));
        summary.replaceChildren();
        if (current) {
            const text = labels[current.verdict] + (current.ts ? ' · ' + formatTime(current.ts) : '');
            summary.append(el('strong', {textContent: text}));
            const reasons = current.reasons ?? [];
            if (reasons.length) summary.append(' ', ...reasons.map(r => el('span', {className: 'tag', textContent: r})));
        }
        summary.hidden = !current;
        updateNote();
        onChange(current);
    }

    async function save(verdict) {
        const controls = [...buttons, note, saveNote];
        for (const control of controls) control.disabled = true;
        status.textContent = '正在保存…';
        try {
            current = await api('/verdict', {method: 'POST',
                headers: {'Content-Type': 'application/json'}, body: JSON.stringify({id, ...(title && {title}), verdict, note: note.value, reasons: []})});
            status.textContent = '';
            note.value = current.note ?? '';
            render();
        } catch (error) {
            status.textContent = '保存失败。' + error.message;
        } finally {
            for (const control of controls) control.disabled = false;
        }
    }
    passButton.onclick = () => save('pass');
    failButton.onclick = () => save('fail');
    saveNote.onclick = () => save(current.verdict);

    target.replaceChildren(row, status, summary, note, actions);
    note.value = current?.note ?? '';
    render();
    return record => {
        if (!record || (current?.ts ?? '') >= record.ts) return; // Only a newer record: an older in-flight GET must not undo a save.
        const keep = unsaved();
        current = record;
        if (!keep) note.value = record.note ?? '';
        render();
    };
}

function recount(card) {
    const section = card.closest('.kind');
    const count = section?.querySelector('.pending-count');
    if (count) count.textContent = section.querySelectorAll('.card[data-status="pending"]').length;
    const total = document.querySelector('#pending-total');
    if (total) total.textContent = document.querySelectorAll('.card[data-status="pending"]').length;
}

function updateCard(target, record) {
    const card = target.closest('.card');
    if (!card) return;
    const state = record ? record.verdict : 'pending';
    card.dataset.status = state;
    const badge = card.querySelector('.badge');
    if (badge) {
        badge.textContent = record ? labels[record.verdict] + (record.ts ? ' ' + formatTime(record.ts) : '') : '待审';
    }
    recount(card);
}

const mounted = new Map();
const POLL_MS = 5000;

const recordIn = (records, id) => (Object.hasOwn(records, id) ? records[id] : undefined);
// Static inbox/demo pages bake each waiting item's recording cutoff into `data-verdict-after` / `data-collection-after`
// (matching `playtest_list.verdict_stale`: `ts >= after`, or any record when `after === ''`), so newly saved verdicts
// stay visible across page reloads without resurrecting stale pre-recording verdicts. Dynamic `/playtest` cards have no
// `after` attribute and fall back to `firstSeen` for cross-tab updates during the current view.
let firstSeen = null;
const noteFirstSeen = records => { firstSeen ??= Object.fromEntries(Object.entries(records).map(([id, r]) => [id, r.ts ?? ''])); };
function isAfter(ts, after) {
    if (!ts) return false;
    if (!after) return true;
    const tsMs = Date.parse(ts);
    const afterMs = Date.parse(after);
    return Number.isNaN(tsMs) || Number.isNaN(afterMs) ? ts >= after : tsMs >= afterMs;
}
function isNewer(a, b) {
    const aMs = Date.parse(a);
    const bMs = Date.parse(b);
    return Number.isNaN(aMs) || Number.isNaN(bMs) ? a > b : aMs > bMs;
}
function isFresh(records, id, after) {
    const ts = records[id]?.ts ?? '';
    if (!ts) return false;
    if (after !== undefined) return isAfter(ts, after);
    return isNewer(ts, firstSeen[id] ?? '');
}
// A card the server resolved carries the id of the record that judges it now (empty while it waits); a verdict saved
// afterwards (here, in another tab, or before a reload) lands under the card's own verdict id, so the newest decides.
function recordFor(records, target) {
    const lookup = target.dataset.verdictLookupId;
    const resolved = recordIn(records, lookup ?? target.dataset.verdictId);
    const own = lookup !== undefined && isFresh(records, target.dataset.verdictId, target.dataset.verdictAfter)
        ? records[target.dataset.verdictId] : undefined;
    return own && (!resolved || isNewer(own.ts, resolved.ts)) ? own : resolved;
}
const collections = () => document.querySelectorAll('[data-collection]');

// A collection card (the demo collection or a per-item review page on the inbox) has no verdict of its own: it counts
// the ids it folds in that are still waiting beyond their server-baked cutoff.
function updateCollections(records) {
    for (const card of collections()) {
        const waiting = new Set(card.dataset.collectionPending ? card.dataset.collectionPending.split(' ') : []);
        const cutoffs = card.dataset.collectionAfter ? JSON.parse(card.dataset.collectionAfter) : null;
        const pending = card.dataset.collection.split(' ').filter(id =>
            waiting.has(id) && !isFresh(records, id, cutoffs && Object.hasOwn(cutoffs, id) ? cutoffs[id] : undefined)).length;
        card.dataset.status = pending ? 'pending' : 'pass';
        for (const node of card.querySelectorAll('.collection-pending')) node.textContent = pending;
        recount(card);
    }
}

export async function mountVerdicts(targets) {
    if (!targets.length && !collections().length) return;
    try {
        const records = await api('/verdicts');
        noteFirstSeen(records);
        for (const target of targets) {
            mounted.set(target, showControls(target, recordFor(records, target),
                record => updateCard(target, record)));
        }
        updateCollections(records);
    } catch {
        for (const target of targets) target.textContent = '无法读取审阅记录，请检查本地预览服务。';
    }
}

// Pick up verdicts saved from other tabs (or the player page) while this page stays open.
async function refreshVerdicts() {
    if (document.hidden || !mounted.size && !collections().length) return;
    let records;
    try {
        records = await api('/verdicts');
    } catch {
        return; // The server is briefly unreachable; the next poll retries.
    }
    noteFirstSeen(records);
    for (const [target, setRecord] of mounted) {
        setRecord(recordFor(records, target));
    }
    updateCollections(records);
}

setInterval(refreshVerdicts, POLL_MS);
document.addEventListener('visibilitychange', refreshVerdicts);
window.addEventListener('focus', refreshVerdicts);

const filter = document.querySelector('#only-pending');
if (filter) {
    filter.onchange = () => document.body.classList.toggle('only-pending', filter.checked);
}

mountVerdicts(document.querySelectorAll('[data-verdict-id]'));
