// Numbered questions of a decision card. Each answer is a verdict record for decision.<item-id>.<n>, carrying the chosen
// option text and the free note, so the page syncs answers the same way it syncs pass/fail verdicts.
import {api, formatTime} from './verdicts.js';

const POLL_MS = 5000;

function el(tag, props = {}, ...children) {
    const node = Object.assign(document.createElement(tag), props);
    node.append(...children);
    return node;
}

function mountCard(card, records) {
    const questions = [...card.querySelectorAll('.question')];
    const answers = new Map();
    const mounted = [];

    const syncCard = () => card.classList.toggle('decided', questions.every(question => answers.get(question.dataset.question)));

    for (const question of questions) {
        const id = `decision.${card.dataset.decisionId}.${question.dataset.question}`;
        const buttons = [...question.querySelectorAll('button.option')];
        const note = question.querySelector('textarea.note');
        const output = question.querySelector('output.choice');
        let current = records[id];

        function render() {
            for (const button of buttons) {
                button.setAttribute('aria-pressed', String(current?.choice === button.dataset.option));
            }
            output.replaceChildren();
            if (current) {
                output.append(el('span', {className: 'chosen', textContent: '已选：' + current.choice}),
                              el('span', {className: 'ts', textContent: current.ts ? ' · ' + formatTime(current.ts) : ''}));
                if (current.note) output.append(el('span', {className: 'note-text', textContent: current.note}));
            }
        }

        function set(record) {
            if (!record || (current?.ts ?? '') >= record.ts) return; // Only a newer record: an in-flight poll must not undo a save.
            current = record;
            render();
            answers.set(question.dataset.question, record);
            syncCard();
        }

        async function save(button) {
            for (const option of buttons) option.disabled = true;
            output.textContent = '正在保存…';
            try {
                current = await api('/verdict', {method: 'POST', headers: {'Content-Type': 'application/json'},
                    body: JSON.stringify({id, choice: button.dataset.option, note: note.value})});
                render();
                answers.set(question.dataset.question, current);
                syncCard();
            } catch (error) {
                output.textContent = '保存失败。' + error.message;
            } finally {
                for (const option of buttons) option.disabled = false;
            }
        }
        for (const button of buttons) button.onclick = () => save(button);

        if (current) note.value = current.note ?? '';
        answers.set(question.dataset.question, current);
        render();
        mounted.push({id, set});
    }
    syncCard();
    return mounted;
}

const cards = [...document.querySelectorAll('[data-decision-id]')];
if (cards.length) {
    const mounted = [];
    try {
        const records = await api('/verdicts');
        for (const card of cards) mounted.push(...mountCard(card, records));
    } catch {
        for (const card of cards) card.append(el('p', {textContent: '无法读取审阅记录，请检查本地预览服务。'}));
    }

    async function refresh() {
        if (document.hidden || !mounted.length) return;
        let records;
        try {
            records = await api('/verdicts');
        } catch {
            return; // The server is briefly unreachable; the next poll retries.
        }
        for (const {id, set} of mounted) set(records[id]);
    }

    setInterval(refresh, POLL_MS);
    document.addEventListener('visibilitychange', refresh);
    window.addEventListener('focus', refresh);
}
