// Render a 放映室 player entry to an MP4: headless Chrome steps the real player page (`?record=1`) at fixed frame
// times, every frame is screenshotted into ffmpeg, and the entry's voice line is mixed in at its real time.
//   node scripts/player_video.mjs --base URL --entry ID --out FILE --ffmpeg EXE --tools DIR [--fps 30] [--chrome EXE] [--chrome-args "FLAGS"] [--tmp DIR]
// `--tools` is the shared directory holding node_modules/puppeteer-core (.local/tools/player-render).
import {spawn} from 'node:child_process';
import {createRequire} from 'node:module';
import {once} from 'node:events';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import {fileURLToPath} from 'node:url';

export const FRAME = {width: 1280, height: 720};
const AUDIO_RATE = 48000;

// Frame i shows exactly i / fps seconds; the last frame is clamped to the end of the entry.
export function frameTimes(duration, fps) {
    const count = Math.max(1, Math.ceil(duration * fps - 1e-9));
    return Array.from({length: count}, (_, i) => Math.min(i / fps, duration));
}

// The player's voice line plays the buffer [0, end] at playbackRate = pitch from t = 0; asetrate reproduces that rate change.
export function audioFilter(plan, sampleRate, duration) {
    return `atrim=0:${plan.end},asetrate=${Math.round(sampleRate * plan.pitch)},aresample=${AUDIO_RATE},apad=whole_dur=${duration}`;
}

export function ffmpegArgs({fps, out, audio, duration}) {
    const input = ['-f', 'image2pipe', '-framerate', String(fps), '-c:v', 'mjpeg', '-i', '-'];
    const mix = audio ? ['-i', audio.file, '-af', audioFilter(audio.plan, audio.sampleRate, duration),
        '-c:a', 'aac', '-b:a', '128k'] : ['-an'];
    return ['-y', '-loglevel', 'error', ...input, ...mix,
        '-vf', 'scale=in_range=full:out_range=limited,format=yuv420p',
        '-c:v', 'libx264', '-preset', 'medium', '-crf', '20', '-pix_fmt', 'yuv420p',
        '-r', String(fps), '-fps_mode', 'cfr', '-movflags', '+faststart', out];
}

function run(exe, args) {
    return new Promise(resolve => {
        const child = spawn(exe, args, {stdio: ['ignore', 'ignore', 'pipe']});
        let text = '';
        child.stderr.on('data', chunk => { text += chunk; });
        child.on('close', () => resolve(text));
    });
}

async function sampleRate(ffmpeg, file) {
    const info = await run(ffmpeg, ['-hide_banner', '-i', file]);
    const match = /(\d+) Hz/.exec(info);
    if (!match) throw new Error('Cannot read the voice line sample rate: ' + file);
    return Number(match[1]);
}

export const DEFAULT_CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
export const DEFAULT_CHROME_ARGS = ['--use-angle=d3d11', '--enable-gpu', '--ignore-gpu-blocklist'];

export function parseChromeArgs(raw) {
    if (raw === undefined || raw === null || raw === '') return [...DEFAULT_CHROME_ARGS];
    if (Array.isArray(raw)) return raw;
    return String(raw).trim().split(/\s+/).filter(Boolean);
}

function options(argv) {
    const result = {
        fps: 30,
        chrome: process.env.MCYUKKURI_CHROME || DEFAULT_CHROME,
        'chrome-args': process.env.MCYUKKURI_CHROME_ARGS || '',
        tmp: os.tmpdir(),
    };
    for (let i = 0; i < argv.length; i += 2) result[argv[i].slice(2)] = argv[i + 1];
    for (const key of ['base', 'entry', 'out', 'ffmpeg', 'tools']) {
        if (!result[key]) throw new Error('missing --' + key);
    }
    result.fps = Number(result.fps);
    result.chromeArgs = parseChromeArgs(result['chrome-args']);
    return result;
}

async function render(opts) {
    // The machine is also used for work and play: this process, Chrome and ffmpeg all run below normal priority.
    os.setPriority(0, os.constants.priority.PRIORITY_BELOW_NORMAL);
    const puppeteer = createRequire(path.join(opts.tools, 'package.json'))('puppeteer-core');
    const browser = await puppeteer.launch({
        executablePath: opts.chrome, headless: true, defaultViewport: FRAME,
        args: opts.chromeArgs});
    const started = Date.now();
    try {
        const page = await browser.newPage();
        const url = new URL('/.local/previews/player.html', opts.base);
        url.search = new URLSearchParams({entry: opts.entry, record: '1'});
        await page.goto(url.href, {waitUntil: 'load'});
        await page.waitForFunction(() => window.__record || /失败|未找到|HTTP/.test(document.getElementById('status').textContent),
            {timeout: 180000});
        const plan = await page.evaluate(() => window.__record?.speech);
        const duration = await page.evaluate(() => window.__record?.duration);
        if (duration === undefined) throw new Error(await page.evaluate(() => document.getElementById('status').textContent));
        let audio;
        if (plan) {
            const response = await fetch(plan.url);
            if (!response.ok) throw new Error('voice line HTTP ' + response.status);
            const file = path.join(opts.tmp, `player-video-${process.pid}${path.extname(new URL(plan.url).pathname)}`);
            fs.writeFileSync(file, Buffer.from(await response.arrayBuffer()));
            audio = {file, plan, sampleRate: await sampleRate(opts.ffmpeg, file)};
        }
        const times = frameTimes(duration, opts.fps);
        const part = opts.out + '.part.mp4';
        fs.mkdirSync(path.dirname(opts.out), {recursive: true});
        const encoder = spawn(opts.ffmpeg, ffmpegArgs({fps: opts.fps, out: part, audio, duration}), {stdio: ['pipe', 'inherit', 'inherit']});
        const closed = once(encoder, 'close');
        for (const [index, seconds] of times.entries()) {
            await page.evaluate(t => window.__record.seek(t), seconds);
            const frame = await page.screenshot({type: 'jpeg', quality: 92, clip: {x: 0, y: 0, ...FRAME}});
            if (!encoder.stdin.write(frame)) await once(encoder.stdin, 'drain');
            if (index % 300 === 299) console.error(`frame ${index + 1}/${times.length}`);
        }
        encoder.stdin.end();
        const [code] = await closed;
        if (audio) fs.rmSync(audio.file, {force: true});
        if (code !== 0) throw new Error('ffmpeg exited ' + code);
        fs.renameSync(part, opts.out);
        return {entry: opts.entry, out: opts.out, frames: times.length, fps: opts.fps, duration,
            audio: Boolean(audio), seconds: +((Date.now() - started) / 1000).toFixed(1)};
    } finally {
        await browser.close();
    }
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    console.log(JSON.stringify(await render(options(process.argv.slice(2)))));
}
