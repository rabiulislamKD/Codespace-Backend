'use strict';
/* Phase 12 tests: the engine runs in a VM against a REAL temporary project. File reads/writes,
   snapshots, git status/diff and test commands execute on disk. Agent sessions are scripted
   only to supply reasoning text; success still requires independent verification of real files
   and real command exit codes. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const vm = require('node:vm');
const cp = require('node:child_process');

const root = path.resolve(__dirname, '..', '..');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const js = read('codespace-core-3.18.4/src-js/30-antigem-phase12-engine.js');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const composer = read('codespace-core-3.18.4/src-js/19-activitybar-composer.js');
const gradle = read('app/build.gradle');
const GOOD = 'export function addMystery(a, b) { return a + b; }\n';
const BAD = 'export function addMystery(a, b) { return a - b; }\n';
const TEST = "import test from 'node:test';\nimport assert from 'node:assert/strict';\nimport { addMystery } from '../src/math.js';\ntest('adds', () => assert.equal(addMystery(2, 3), 5));\n";

function walk(dir, prefix = '') {
  const out = [];
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    if (e.name === '.git' || e.name === '.app-private') continue;
    const rel = prefix ? prefix + '/' + e.name : e.name;
    if (e.isDirectory()) { out.push(rel + '/'); out.push(...walk(path.join(dir, rel), rel)); }
    else out.push(rel);
  }
  return out;
}

function gitStatus(dir) {
  const out = cp.execSync('git status --porcelain', { cwd: dir, encoding: 'utf8' });
  const files = out.split('\n').map(l => l.replace(/\r$/, '')).filter(l => l.length > 3).map(line => {
    const code = line.slice(0, 2), p = line.slice(3);
    return { path: p, index: code[0] !== ' ' ? code[0] : null, work: code[1] !== ' ' ? code[1] : null, untracked: code === '??' ? '?' : null };
  });
  return { isRepo: true, files };
}

function fixture() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'codespace-p12-'));
  const appPrivate = path.join(dir, '.app-private');
  fs.mkdirSync(path.join(dir, 'src'));
  fs.mkdirSync(path.join(dir, 'test'));
  fs.mkdirSync(appPrivate);
  fs.writeFileSync(path.join(dir, 'package.json'), JSON.stringify({ name: 'phase12-fixture', type: 'module', scripts: { test: 'node --test' } }, null, 2) + '\n');
  fs.writeFileSync(path.join(dir, 'src', 'math.js'), BAD);
  fs.writeFileSync(path.join(dir, 'test', 'math.test.js'), TEST);
  fs.writeFileSync(path.join(dir, 'notes.txt'), 'user-created note\n');
  cp.execSync('git init -q && git add package.json src test && git -c user.email=t@e -c user.name=test commit -qm init', { cwd: dir, stdio: 'ignore' });
  return { dir, appPrivate };
}

function load(fx, options = {}) {
  const state = {
    fx, calls: [], logs: [], approvals: [], runCalls: [], snapshots: {},
    approve: options.approve !== false, denyPlan: options.denyPlan === true,
    writesAllowed: false, agents: [], seq: 0, queue: options.queue || []
  };
  const safe = p => {
    const rel = String(p).replace(/\\/g, '/').replace(/^\.\//, '').replace(/\/+$/, '');
    assert.ok(rel && !rel.split('/').includes('..'), 'path guard');
    return path.join(fx.dir, rel);
  };
  const ocLocalCall = async (route, body = {}) => {
    state.calls.push([route, body]);
    if (route === '/phase12/context') {
      const entries = walk(fx.dir).filter(p => !p.startsWith('.app-private'));
      return {
        ok: true,
        project: {
          projectType: 'Node.js / ES modules',
          manifests: entries.filter(p => /^(package\.json|go\.mod|pyproject\.toml)$/.test(p)),
          importantFiles: entries,
          entryCandidates: ['src/math.js'],
          recommendedCommands: [{ kind: 'test', command: 'node --test' }]
        },
        workspace: { root: fx.dir, kind: 'local' },
        git: gitStatus(fx.dir)
      };
    }
    if (route === '/fs/list') return { ok: true, entries: walk(fx.dir).filter(p => !p.startsWith('.app-private')) };
    if (route === '/fs/read') {
      const p = safe(body.path);
      if (!fs.existsSync(p)) throw new Error('missing ' + body.path);
      return { ok: true, content: fs.readFileSync(p, 'utf8') };
    }
    if (route === '/fs/write') {
      if (!state.writesAllowed) throw new Error('write denied by approval control');
      const p = safe(body.path);
      fs.mkdirSync(path.dirname(p), { recursive: true });
      fs.writeFileSync(p, String(body.content));
      return { ok: true, bytes: String(body.content).length };
    }
    if (route === '/fs/search') {
      const q = String(body.query || '').toLowerCase();
      const matches = [];
      for (const rel of walk(fx.dir)) {
        if (rel.endsWith('/')) continue;
        const text = fs.readFileSync(safe(rel), 'utf8');
        text.split('\n').forEach((line, i) => { if (line.toLowerCase().includes(q)) matches.push(rel + ':' + (i + 1) + ': ' + line.trim().slice(0, 160)); });
      }
      return { ok: true, matches: matches.slice(0, 40) };
    }
    if (route === '/git/status') return Object.assign({ ok: true }, gitStatus(fx.dir));
    if (route === '/git/diff') return { ok: true, patch: cp.execSync('git diff', { cwd: fx.dir, encoding: 'utf8' }) };
    if (route === '/phase12/snapshot/save') {
      assert.ok(/^p12_[A-Za-z0-9_-]+$/.test(body.taskId));
      const file = path.join(fx.appPrivate, 'snap_' + body.taskId + '.json');
      fs.writeFileSync(file, JSON.stringify({ taskId: body.taskId, files: body.files }, null, 2));
      state.snapshots[body.taskId] = body.files;
      return { ok: true, count: body.files.length };
    }
    if (route === '/phase12/snapshot/load') {
      const file = path.join(fx.appPrivate, 'snap_' + body.taskId + '.json');
      if (!fs.existsSync(file)) throw new Error('no snapshot');
      return Object.assign({ ok: true }, JSON.parse(fs.readFileSync(file, 'utf8')));
    }
    if (route === '/phase12/history/append') {
      fs.appendFileSync(path.join(fx.appPrivate, 'history.jsonl'), JSON.stringify(body) + '\n');
      return { ok: true };
    }
    if (route === '/run') {
      state.runCalls.push(body.command);
      const env = Object.assign({}, process.env);
      delete env.NODE_TEST_CONTEXT;
      delete env.NODE_TEST_REPORTER;
      const r = cp.spawnSync(body.command, { shell: true, cwd: fx.dir, encoding: 'utf8', timeout: 30000, env });
      return { ok: r.status === 0, exitCode: r.status == null ? -1 : r.status, stdout: r.stdout || '', stderr: r.stderr || '', timedOut: r.error && r.error.code === 'ETIMEDOUT' };
    }
    return { ok: true };
  };
  const approve = async (title, preview, key) => {
    state.approvals.push({ title, key, preview: String(preview || '') });
    let allow = state.approve;
    if (state.denyPlan && key.startsWith('phase12:plan:')) allow = false;
    if (allow && (key.startsWith('phase12:plan:') || key.startsWith('phase12:rollback:'))) state.writesAllowed = true;
    return !!allow;
  };
  const window = {};
  window.runOpenCodeAntiGemNative = async (prompt, sess) => {
    const next = state.queue[state.seq++];
    assert.ok(next, 'unexpected extra agent call');
    if (next.engine === undefined) next.engine = 'antigem-opencode-bridge';
    if (!sess || typeof sess !== 'object') throw new Error('agent session object missing');
    const sessionId = next.reuseSession || ('ses_' + next.role + '_' + state.seq);
    state.agents.push({ role: next.role, prompt: String(prompt), sessionId, passedSessionId: sess.openCodeSessionId || null });
    if (next.before) await next.before(state);
    return { ok: next.ok !== false, state: next.state || 'COMPLETED', engine: next.engine, sessionId, text: next.text || '', verification: {} };
  };
  const sandbox = { window, ocLocalCall, approve, ocExecLog: (...a) => state.logs.push(a), setTimeout, clearTimeout, console };
  vm.createContext(sandbox);
  vm.runInContext(js, sandbox);
  return { window, state };
}

function standardQueue() {
  return [
    { role: 'inspector', text: 'src/math.js exists and defines addMystery at line 1.' },
    { role: 'diagnostic', text: 'CONFIRMED: addMystery subtracts instead of adding; minimal fix is one line in src/math.js.' },
    { role: 'repair', text: 'Changed src/math.js to return a + b.', before: s => fs.writeFileSync(path.join(s.fx.dir, 'src/math.js'), GOOD) },
    { role: 'test', text: 'Parent verification captured exit 0 for node --test.' },
    { role: 'reviewer', text: 'VERDICT: APPROVE' }
  ];
}

// ---------------------------------------------------------------- detection / inspection

test('phase12: intent detection stays conservative and preserves normal chat', () => {
  const fx = fixture();
  const { window } = load(fx);
  assert.equal(window.phase12DetectIntent('Fix the test failure in src/math.js'), true);
  assert.equal(window.phase12DetectIntent('autofix: repair the broken build'), true);
  assert.equal(window.phase12DetectIntent('What does this function do?'), false);
  assert.equal(window.phase12DetectIntent('Add a README section'), false);
});

test('phase12: inspection reads real manifests, files, git state and discovers test commands', async () => {
  const fx = fixture();
  const { window, state } = load(fx);
  const ctx = await window.phase12Internals.context();
  const problem = 'Fix the addMystery wrong result in src/math.js:1:1';
  const insp = await window.phase12Internals.inspect(problem, ctx);
  assert.match(insp.project.projectType, /Node/);
  assert.ok(insp.manifests['package.json'].includes('phase12-fixture'));
  assert.ok(insp.knownFiles.includes('src/math.js'));
  assert.ok(insp.candidates.some(c => c.path === 'src/math.js' && c.line === 1));
  assert.equal(insp.readFiles['src/math.js'], BAD);
  assert.ok(insp.commands.some(c => c.command === 'node --test'));
  assert.ok(insp.dirtyFiles.includes('notes.txt'), 'real untracked user file detected');
  assert.ok(state.calls.some(c => c[0] === '/phase12/context'));
});

test('phase12: diagnosis distinguishes confirmed root cause from hypothesis', async () => {
  const fx = fixture();
  const { window } = load(fx);
  const insp = {
    lines: ['TypeError: addMissing is not a function at src/math.js:1:4', 'addMystery looks odd at src/math.js:1:4'],
    tokens: ['addmissing'],
    manifests: { 'package.json': '{}' },
    readFiles: { 'src/math.js': fs.readFileSync(path.join(fx.dir, 'src/math.js'), 'utf8') },
    candidates: [
      { path: 'src/math.js', line: 1, source: 'TypeError: addMissing is not a function at src/math.js:1:4' },
      { path: 'src/math.js', line: 1, source: 'addMystery looks odd at src/math.js:1:4' }
    ]
  };
  const d = window.phase12Internals.diagnose('Fix addMissing', insp, '', '');
  assert.equal(d.confirmed.length, 1);
  assert.match(d.confirmed[0].kind, /absent/);
  assert.equal(d.hypotheses.length, 1);
  assert.equal(d.affectedFiles.join(','), 'src/math.js');
});


test('phase12: plan excludes sensitive paths and dirty files without confirmed evidence', () => {
  const fx = fixture();
  const { window } = load(fx);
  const insp = { knownFiles: ['src/math.js', 'notes.txt', '.env', 'package.json'], dirtyFiles: ['notes.txt', 'src/math.js'], commands: [{ kind: 'test', command: 'node --test' }] };
  const diag = { affectedFiles: ['src/math.js', 'notes.txt', '.env'], confirmed: [{ path: 'src/math.js', line: 1 }], hypotheses: [{ path: 'notes.txt', line: 1 }] };
  const plan = window.phase12Internals.buildPlan(insp, diag);
  assert.deepEqual(plan.files, ['src/math.js']);
  assert.ok(plan.preserveUserChanges.includes('notes.txt'));
  assert.ok(!plan.files.includes('.env'));
  assert.equal(plan.requiresApproval, true);
});

test('phase12: snapshot stores exact real content in app-private storage', async () => {
  const fx = fixture();
  const { window } = load(fx);
  const snap = await window.phase12Internals.snapshot('p12_snap_test', ['src/math.js']);
  assert.equal(snap.files[0].content, BAD);
  const saved = fs.readFileSync(path.join(fx.appPrivate, 'snap_p12_snap_test.json'), 'utf8');
  assert.ok(saved.includes('addMystery'));
  assert.ok(!fs.existsSync(path.join(fx.dir, '.app-private', 'src')), 'no snapshot files enter the workspace');
});

// ---------------------------------------------------------------- full workflow

test('phase12: successful repair uses five real sessions, real writes and a real passing test run', async () => {
  const fx = fixture();
  const { window, state } = load(fx, { queue: standardQueue() });
  const result = await window.runPhase12AutoRepair('Fix the addMystery wrong result in src/math.js:1:1', {}, null);
  assert.equal(result.ok, true);
  assert.equal(result.state, 'COMPLETED');
  assert.equal(result.engine, 'phase12-antigem');
  assert.equal(fs.readFileSync(path.join(fx.dir, 'src/math.js'), 'utf8'), GOOD);
  assert.equal(fs.readFileSync(path.join(fx.dir, 'notes.txt'), 'utf8'), 'user-created note\n');
  assert.ok(result.verification.ok);
  assert.ok(result.verification.commands.some(c => c.command === 'node --test' && c.exitCode === 0));
  assert.deepEqual(state.agents.map(a => a.role), ['inspector', 'diagnostic', 'repair', 'test', 'reviewer']);
  assert.equal(new Set(state.agents.map(a => a.sessionId)).size, 5, 'each role is a distinct real session');
  assert.ok(state.approvals.some(a => a.key.startsWith('phase12:plan:')));
  assert.ok(state.runCalls.includes('node --test'));
  assert.ok(fs.readFileSync(path.join(fx.appPrivate, 'history.jsonl'), 'utf8').includes('completed'));
});

test('phase12: denying the plan prevents snapshots, writes and agent editing', async () => {
  const fx = fixture();
  const { window, state } = load(fx, { queue: standardQueue(), denyPlan: true });
  const result = await window.runPhase12AutoRepair('Fix the addMystery wrong result in src/math.js:1:1', {}, null);
  assert.equal(result.state, 'DENIED');
  assert.equal(fs.readFileSync(path.join(fx.dir, 'src/math.js'), 'utf8'), BAD);
  assert.equal(fs.readdirSync(fx.appPrivate).filter(f => f.startsWith('snap_')).length, 0);
  assert.deepEqual(state.agents.map(a => a.role), ['inspector', 'diagnostic']);
});

test('phase12: failed verification triggers a bounded correction in the SAME repair session', async () => {
  const fx = fixture();
  const queue = standardQueue();
  queue[2].before = s => fs.writeFileSync(path.join(s.fx.dir, 'src/math.js'), 'export function addMystery(a, b) { return a * b; }\n');
  queue[3] = {
    role: 'repair',
    text: 'Correction: return a + b.',
    reuseSession: 'ses_repair_3',
    before: s => fs.writeFileSync(path.join(s.fx.dir, 'src/math.js'), GOOD)
  };
  queue.splice(4, 0, { role: 'test', text: 'Parent verification captured exit 0 after correction.' });
  const { window, state } = load(fx, { queue });
  const result = await window.runPhase12AutoRepair('Fix the addMystery wrong result in src/math.js:1:1', {}, null);
  assert.equal(result.ok, true);
  const correction = state.agents.find(a => a.role === 'repair' && a.passedSessionId === 'ses_repair_3');
  assert.ok(correction, 'correction reused the repair session explicitly');
  assert.equal(result.verification.commands.length, 2, 'verification ran again after correction');
});

test('phase12: persistent failure rolls back to the pre-change file content', async () => {
  const fx = fixture();
  const queue = standardQueue();
  queue[2].before = s => fs.writeFileSync(path.join(s.fx.dir, 'src/math.js'), 'export function addMystery(a, b) { return a * b; }\n');
  queue[3] = { role: 'repair', text: 'No safe correction found.', reuseSession: 'ses_repair_3' };
  queue.splice(4, 0, { role: 'test', text: 'Verification failed with real output.' });
  const { window, state } = load(fx, { queue });
  const result = await window.runPhase12AutoRepair('Fix the addMystery wrong result in src/math.js:1:1', {}, null);
  assert.equal(result.ok, false);
  assert.equal(result.state, 'REPAIR_FAILED');
  assert.equal(fs.readFileSync(path.join(fx.dir, 'src/math.js'), 'utf8'), BAD, 'rollback restored exact snapshot');
  assert.equal(result.rollback.ok, true);
  assert.ok(result.rollback.restored.includes('src/math.js'));
  assert.ok(state.approvals.some(a => a.key.startsWith('phase12:rollback:')));
});

test('phase12: CLI fallback is rejected, never presented as an agent result', async () => {
  const fx = fixture();
  const queue = standardQueue();
  queue[0].engine = 'opencode-cli-fallback';
  const { window } = load(fx, { queue });
  const result = await window.runPhase12AutoRepair('Fix the addMystery wrong result in src/math.js:1:1', {}, null);
  assert.equal(result.ok, false);
  assert.equal(result.state, 'FAILED');
  assert.match(result.error, /AntiGem OpenCode bridge/);
  assert.equal(fs.readFileSync(path.join(fx.dir, 'src/math.js'), 'utf8'), BAD);
});

// ---------------------------------------------------------------- static integration audit

test('phase12: headless integration reuses existing APIs and never exposes tokens', () => {
  for (const route of ['/phase12/context', '/phase12/snapshot/save', '/phase12/snapshot/load', '/phase12/history/append', '/fs/write', '/git/diff', '/run']) {
    assert.ok(main.includes('"' + route + '"'), 'missing route ' + route);
  }
  assert.match(main, /localProjectUnderstand\(\)/);
  assert.match(main, /filesDir, "phase12"/);
  assert.match(main, /Sensitive files are never snapshotted/);
  assert.match(js, /window\.phase12DetectIntent = detectIntent/);
  assert.match(js, /window\.runPhase12AutoRepair = runPhase12AutoRepair/);
  assert.match(gradle, /30-antigem-phase12-engine\.js/);
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:12|13|14|15|16|17|18|19|20|21|22|23|24|25)-GPL-source\.zip/);
  assert.doesNotMatch(js, /autoApprove|approveAll|skipPermission/i);
});
