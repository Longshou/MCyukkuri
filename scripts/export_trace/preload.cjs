'use strict';
// Read tracer for export runs (Node side of sitecustomize.py): same line format, file node-<pid>.txt.
const fs = require('fs');
const path = require('path');
const dir = process.env.EXPORT_TRACE_DIR;
if (dir) {
  let fd = null;
  try { fd = fs.openSync(path.join(dir, 'node-' + process.pid + '.txt'), 'a'); } catch (error) { fd = null; }
  if (fd !== null) {
    const write = fs.writeSync;
    const seen = new Set();
    const log = (kind, target) => {
      try {
        if (typeof target === 'number' || target == null) return;
        if (target instanceof URL) target = require('url').fileURLToPath(target);
        const text = path.resolve(Buffer.isBuffer(target) ? target.toString() : String(target)).split('\\').join('/');
        const key = kind + '\t' + text;
        if (!seen.has(key)) { seen.add(key); write(fd, key + '\n'); }
      } catch (error) { /* tracing must never break the exporter */ }
    };
    const writing = flags => typeof flags === 'string' ? /[wax]/.test(flags) : typeof flags === 'number' && (flags & (fs.constants.O_WRONLY | fs.constants.O_RDWR | fs.constants.O_CREAT)) !== 0;
    const wrap = (target, name, trace) => {
      const original = target[name];
      if (typeof original !== 'function') return;
      target[name] = function (...args) { try { trace(args); } catch (error) { /* ignore */ } return original.apply(this, args); };
    };
    const read = args => log('R', args[0]);
    const put = args => log('W', args[0]);
    const list = args => log('L', args[0]);
    const open = args => log(writing(args[1]) ? 'W' : 'R', args[0]);
    const children = require('child_process');
    for (const name of ['spawn', 'spawnSync', 'execFile', 'execFileSync', 'exec', 'execSync']) {
      wrap(children, name, args => write(fd, 'P\t' + path.basename(String(args[0]).split(' ')[0]) + '\n'));
    }
    for (const target of [fs, fs.promises]) {
      for (const name of ['readFileSync', 'readFile', 'createReadStream']) wrap(target, name, read);
      for (const name of ['readdirSync', 'readdir', 'opendirSync', 'opendir']) wrap(target, name, list);
      for (const name of ['writeFileSync', 'writeFile', 'appendFileSync', 'appendFile', 'createWriteStream', 'unlinkSync', 'unlink', 'rmSync', 'rm']) wrap(target, name, put);
      for (const name of ['openSync', 'open']) wrap(target, name, open);
      for (const name of ['copyFileSync', 'copyFile']) wrap(target, name, args => { log('R', args[0]); log('W', args[1]); });
      for (const name of ['renameSync', 'rename']) wrap(target, name, args => log('W', args[1]));
    }
    // Existence probes: a probed path that is absent is an input (the file appearing changes the run).
    for (const name of ['existsSync', 'statSync', 'lstatSync', 'accessSync']) {
      const original = fs[name];
      if (typeof original !== 'function') continue;
      fs[name] = function (...args) {
        let result;
        try { result = original.apply(this, args); } catch (error) { if (error && error.code === 'ENOENT') log('R', args[0]); throw error; }
        if (name === 'existsSync' ? result === false : name !== 'accessSync' && result === undefined) log('R', args[0]);
        return result;
      };
    }
  }
}
