/* Phase 12 autonomous coding and self-repair engine.
   Headless: no controls are added to CodeSpace. It uses the existing AntiGem bridge client
   (real OpenCode sessions) and existing, permission-controlled Android local APIs. Every
   reported outcome must be confirmed by re-read files and real command output. */
(() => {
  'use strict';

  const STOP = new Set(['the','and','for','with','from','that','this','have','has','was','are','not','you','your','its','into','when','cannot','could','would','should','error','exception','failed','failure','undefined','unexpected','invalid','module','package','found','line','file','at','true','false','null']);
  const SENSITIVE = /(^|\/)(\.env(\..*)?|\.git\/|\.ssh\/|id_rsa|\.npmrc|\.aws\/|keystore|credentials)/i;
  const LOC_RE = /([\w./\\-]+\.(?:js|jsx|ts|tsx|mjs|cjs|py|java|kt|kts|go|rs|rb|php|cs|cpp|cc|c|json|gradle|xml|ya?ml|html|css)):(\d+)(?::(\d+))?/g;
  const PY_LOC_RE = /(?:File|at)\s+"?([^"\s(]+\.(?:py|js|ts|jsx|tsx|java|kt|go|rs|rb|php))"?,\s*line\s+(\d+)/g;
  const ERR_RE = /(error|exception|failed|fatal|panic|traceback|cannot|unexpected|wrong|incorrect|mismatch|assertion|expected|received|not found|module not found|eresolve|version conflict|syntaxerror|typeerror|referenceerror)/i;

  const arr = v => Array.isArray(v) ? v : [];
  const str = v => v == null ? '' : String(v);
  const cap = (v, n) => str(v).slice(0, n || 60000);
  const uniq = xs => Array.from(new Set(xs.filter(Boolean)));
  const cleanPath = p => cap(p, 512).replace(/\\/g, '/').replace(/^\.\//, '').replace(/\/+$/, '');
  const sleep = ms => new Promise(r => setTimeout(r, ms));

  function local(path, body) { return ocLocalCall(path, body || {}); }

  /** Conservative: only route clear repair requests; everything else keeps the Phase 11 path. */
  function detectIntent(text) {
    const t = str(text);
    if (/^\s*(?:auto[\s-]?fix|phase\s*12|repair|fix)\s*[:\-–]?\s*/i.test(t)) return true;
    const action = /\b(fix|repair|debug|resolve|correct|patch|restore|get\s+\w+\s+working|make\s+\w+\s+pass)\b/i.test(t);
    const problem = /\b(error|exception|fail(?:s|ing|ed|ure)?|broken|crash(?:es|ed)?|bug|not working|doesn't work|test|build|compile|typeerror|syntaxerror|module not found)\b/i.test(t);
    return action && problem;
  }

  async function context() {
    let ctx = null;
    try { ctx = await local('/phase12/context', {}); } catch (e) { ctx = null; }
    if (ctx && ctx.ok !== false) {
      return {
        ok: true,
        project: ctx.project || {},
        workspace: ctx.workspace || {},
        git: ctx.git || { isRepo: false }
      };
    }
    // Older builds without the internal route: still use only real, read-only APIs.
    const ws = await local('/workspace/state', {});
    const project = await local('/dev/health', {});
    const git = await local('/git/status', {}).catch(() => ({ isRepo: false }));
    return { ok: true, project: project || {}, workspace: ws || {}, git: git || { isRepo: false } };
  }

  function errorLines(text) {
    return cap(text, 20000).split(/\r?\n/).filter(l => ERR_RE.test(l)).map(l => l.trim().slice(0, 400)).slice(0, 60);
  }

  function locationsFrom(lines) {
    const out = [];
    for (const line of lines) {
      let m;
      const re = new RegExp(LOC_RE.source, 'g');
      while ((m = re.exec(line))) out.push({ path: cleanPath(m[1]), line: Number(m[2]) || 1, col: Number(m[3]) || 0, source: line });
      const py = new RegExp(PY_LOC_RE.source, 'g');
      while ((m = py.exec(line))) out.push({ path: cleanPath(m[1]), line: Number(m[2]) || 1, col: 0, source: line });
    }
    return out.slice(0, 40);
  }

  function distinctiveTokens(lines) {
    const words = [];
    for (const line of lines.slice(0, 25)) {
      for (const w of String(line).toLowerCase().match(/[a-z_$][a-z0-9_$-]{3,}/g) || []) {
        if (!STOP.has(w) && w.length >= 5 && words.indexOf(w) < 0) words.push(w);
      }
    }
    return words.slice(0, 10);
  }

  function importsOf(content) {
    const out = [];
    const patterns = [
      /(?:import\s+(?:[^'"]*?\s+from\s+)?|require\s*\(\s*|from\s+)['"]([^'"]+)['"]/g,
      /^\s*use\s+(?:crate|super|self)::([\w:]+)/gm,
      /^\s*#include\s+["<]([^">]+)[">]/gm
    ];
    for (const re of patterns) {
      let m;
      while ((m = re.exec(content))) out.push(m[1]);
    }
    return uniq(out).slice(0, 80);
  }

  async function read(path, limit) {
    const r = await local('/fs/read', { path: cleanPath(path) });
    if (r && typeof r.content === 'string') return r.content.slice(0, limit || 60000);
    throw new Error('No readable content for ' + path);
  }

  async function inspect(problem, ctx) {
    const project = ctx.project || {};
    const known = new Set();
    try {
      const list = await local('/fs/list', { path: '', recursive: true });
      for (const e of arr(list.entries)) known.add(cleanPath(e));
    } catch (e) { /* root listing is best-effort; scanner data below is still real */ }
    for (const p of uniq([].concat(
      arr(project.importantFiles), arr(project.entryCandidates), arr(project.manifests)
    ))) known.add(cleanPath(p));

    const manifests = {};
    const manifestNames = uniq([].concat(arr(project.manifests), ['package.json', 'build.gradle', 'build.gradle.kts', 'go.mod', 'pyproject.toml'])).slice(0, 12);
    for (const name of manifestNames) {
      if (!known.has(name)) continue;
      try { manifests[name] = await read(name, 120000); } catch (e) { /* unreadable manifest is not evidence */ }
    }

    const logNames = Array.from(known).filter(p => /\.log$/i.test(p) || /(^|\/)logs?\//i.test(p) || /build\/(reports|logs)/i.test(p) || /test-results/i.test(p)).slice(0, 8);
    const logs = [];
    for (const p of logNames) {
      try { logs.push({ path: p, text: await read(p, 30000) }); } catch (e) { /* skip unreadable log */ }
    }

    const allText = [str(problem)].concat(logs.map(l => l.text)).join('\n');
    const lines = errorLines(allText);
    const rawLocations = locationsFrom(lines);
    const candidates = [];
    for (const loc of rawLocations) {
      if (!known.has(loc.path)) {
        const hit = Array.from(known).find(p => p === loc.path || p.endsWith('/' + loc.path));
        if (hit) loc.path = hit;
      }
      if (known.has(loc.path) && !candidates.some(c => c.path === loc.path && c.line === loc.line)) candidates.push(loc);
    }

    const tokens = distinctiveTokens(lines);
    const searchMatches = [];
    if (tokens.length) {
      try {
        const r = await local('/fs/search', { path: '', query: tokens[0] });
        for (const m of arr(r.matches)) searchMatches.push(cap(m, 300));
      } catch (e) { /* search is supplementary */ }
    }

    const readFiles = {};
    for (const c of candidates.slice(0, 14)) {
      if (!readFiles[c.path]) {
        try { readFiles[c.path] = await read(c.path, 60000); } catch (e) { /* keep candidate as unverified */ }
      }
    }

    const dependencies = [];
    for (const path of Object.keys(readFiles)) {
      for (const spec of importsOf(readFiles[path])) {
        if (!spec.startsWith('.')) continue;
        const base = path.substring(0, path.lastIndexOf('/') + 1) + spec.replace(/^\.\//, '');
        const norm = cleanPath(base);
        const target = known.has(norm) || known.has(norm + '.js') || known.has(norm + '.ts') ? norm : '';
        dependencies.push({ from: path, specifier: spec, to: target });
      }
    }

    const dirtyFiles = [];
    for (const f of arr((ctx.git || {}).files)) {
      if (f && (f.index || f.work || f.untracked)) dirtyFiles.push(cleanPath(f.path));
    }

    return {
      ok: true,
      project,
      workspace: ctx.workspace || {},
      git: ctx.git || {},
      dirtyFiles: uniq(dirtyFiles),
      knownFiles: Array.from(known).slice(0, 600),
      manifests,
      logs,
      lines,
      tokens,
      candidates: candidates.slice(0, 30),
      readFiles,
      searchMatches,
      dependencies,
      commands: commandsFrom(project, manifests, Array.from(known))
    };
  }

  function commandsFrom(project, manifests, known) {
    const out = [];
    const add = (kind, command, source) => {
      if (!command || out.some(x => x.command === command)) return;
      out.push({ kind, command: cap(command, 300), source });
    };
    for (const r of arr(project.recommendedCommands)) add(r.kind || 'test', r.command, 'codebase scanner');
    const pkg = manifests['package.json'];
    if (pkg) {
      try {
        const obj = JSON.parse(pkg);
        const s = obj.scripts || {};
        if (s.test) add('test', 'npm test', 'package.json scripts.test');
        if (s.build) add('build', 'npm run build', 'package.json scripts.build');
        if (s.typecheck) add('build', 'npm run typecheck', 'package.json scripts.typecheck');
      } catch (e) { /* malformed manifest is itself evidence, not a command source */ }
    }
    if (manifests['build.gradle'] || manifests['build.gradle.kts']) add('build', './gradlew test', 'Gradle build');
    if (manifests['go.mod']) add('test', 'go test ./...', 'Go module');
    if (manifests['pyproject.toml'] || manifests['requirements.txt']) add('test', 'python3 -m pytest -q', 'Python project');
    if (known.some(p => /\.test\.[cm]?[jt]sx?$/.test(p) || /__tests__\//.test(p))) add('test', 'node --test', 'JavaScript test files');
    return out.slice(0, 4);
  }

  function symbolFrom(line) {
    const q = String(line).match(/['"`]([^'"`]{2,80})['"`]/);
    if (q && !/^(error|failed|undefined)$/i.test(q[1])) return q[1];
    const ids = String(line).toLowerCase().match(/[a-z_$][a-z0-9_$-]{3,}/g) || [];
    return ids.find(w => !STOP.has(w)) || '';
  }

  function diagnose(problem, inspection, inspectorText, diagnosticText) {
    const confirmed = [], hypotheses = [];
    for (const c of inspection.candidates) {
      const content = inspection.readFiles[c.path];
      const lineText = content ? (content.split('\n')[c.line - 1] || '') : '';
      const symbol = symbolFrom(c.source);
      let kind = '', evidence = '';
      if (!content) {
        kind = 'unreadable candidate';
      } else if (symbol && !content.toLowerCase().includes(symbol.toLowerCase())) {
        kind = 'referenced symbol is absent from the file';
        evidence = cap(lineText, 300);
      } else if (/syntax|unexpected token|parse error/i.test(c.source)) {
        kind = 'syntax error reported at this line';
        evidence = cap(lineText, 300);
      } else if (/\.test\.|assert|expected|received/i.test(c.source)) {
        kind = 'test assertion failure reported at this line';
        evidence = cap(lineText, 300);
      }
      const item = { path: c.path, line: c.line, kind, evidence, source: cap(c.source, 300) };
      (kind ? confirmed : hypotheses).push(item);
    }
    for (const line of inspection.lines) {
      if (/eresolve|peer dependency|version conflict|duplicate dependency/i.test(line)) {
        const manifest = Object.keys(inspection.manifests).find(k => /package\.json|gradle|go\.mod|pyproject/.test(k));
        if (manifest) confirmed.push({ path: manifest, line: 0, kind: 'dependency conflict reported and manifest present', evidence: cap(line, 300), source: cap(line, 300) });
      }
    }
    const affected = uniq(confirmed.concat(hypotheses).map(x => x.path)).filter(p => !SENSITIVE.test(p)).slice(0, 10);
    return {
      confirmed,
      hypotheses,
      affectedFiles: affected,
      rootCause: cap(str(diagnosticText || inspectorText || ''), 4000),
      agentEvidence: { inspector: cap(str(inspectorText), 4000), diagnostic: cap(str(diagnosticText), 4000) },
      problemTokens: inspection.tokens
    };
  }

  function buildPlan(inspection, diagnosis) {
    const known = new Set(inspection.knownFiles);
    const dirty = new Set(inspection.dirtyFiles || []);
    const confirmed = new Set((diagnosis.confirmed || []).map(x => x.path));
    const files = diagnosis.affectedFiles.filter(p =>
      known.has(p) && !SENSITIVE.test(p) && (!dirty.has(p) || confirmed.has(p))
    ).slice(0, 10);
    const dirtyUnrelated = inspection.dirtyFiles.filter(p => files.indexOf(p) < 0);
    return {
      files,
      commands: inspection.commands.slice(0, 2),
      steps: [
        'Snapshot every affected file before any modification',
        'Implement the smallest source/configuration repair in the affected files only',
        'Run detected tests/build commands and capture real output',
        'Compare output with the original error signature and inspect the real diff',
        'Roll back every affected file if verification fails or unrelated files changed'
      ],
      preserveUserChanges: dirtyUnrelated,
      requiresApproval: true,
      warnings: dirtyUnrelated.length ? ['Unrelated files already have user changes and will not be touched.'] : []
    };
  }

  function planText(task) {
    const p = task.plan || {};
    return [
      'Problem: ' + cap(task.problem, 500),
      'Project: ' + cap((task.inspection.project || {}).projectType || 'unknown', 200),
      'Confirmed causes: ' + ((task.diagnosis.confirmed || []).map(x => x.path + (x.line ? ':' + x.line : '') + ' — ' + x.kind).join('\n') || 'none proven yet'),
      'Hypotheses: ' + ((task.diagnosis.hypotheses || []).map(x => x.path + ':' + x.line).join(', ') || 'none'),
      'Files to modify: ' + (p.files || []).join(', '),
      'Verification commands: ' + (p.commands || []).map(c => c.command).join('; '),
      (p.preserveUserChanges || []).length ? 'User changes preserved: ' + p.preserveUserChanges.join(', ') : '',
      'Snapshots are stored app-private; no project file is deleted. Dismiss = deny.'
    ].filter(Boolean).join('\n\n').slice(0, 4000);
  }

  async function agent(role, prompt, existingSessionId, signal) {
    const sess = existingSessionId ? { openCodeSessionId: existingSessionId } : {};
    const result = await window.runOpenCodeAntiGemNative(cap(prompt, 16000), sess, signal || null);
    if (!result || result.ok !== true || result.state !== 'COMPLETED' || result.engine !== 'antigem-opencode-bridge') {
      throw new Error(role + ' agent did not complete on the AntiGem OpenCode bridge');
    }
    return { role, sessionId: result.sessionId, text: cap(result.text, 8000), verification: result.verification || {} };
  }

  function inspectorPrompt(task) {
    return [
      'ROLE: Inspector. Read-only investigation. Do not modify files.',
      'Problem: ' + task.problem,
      'Real workspace scan: ' + JSON.stringify({ projectType: (task.inspection.project || {}).projectType, manifests: (task.inspection.project || {}).manifests, importantFiles: (task.inspection.project || {}).importantFiles, git: task.inspection.git }).slice(0, 6000),
      'Error lines: ' + JSON.stringify(task.inspection.lines.slice(0, 20)),
      'Candidate files with line numbers: ' + JSON.stringify(task.inspection.candidates.slice(0, 12)),
      'Report: what exists, what is missing, which files matter, and what cannot be concluded. Use only the provided evidence and your own read-only tools.'
    ].join('\n\n');
  }

  function diagnosticPrompt(task, inspector) {
    return [
      'ROLE: Diagnostician. Do not modify files.',
      'Problem: ' + task.problem,
      'Inspector findings (explicit coordination, not shared memory): ' + cap(inspector.text, 5000),
      'Local deterministic findings: ' + JSON.stringify({ confirmed: task.diagnosis.confirmed, hypotheses: task.diagnosis.hypotheses }).slice(0, 5000),
      'Identify the most likely root cause. Label each claim CONFIRMED (evidence in files/logs) or HYPOTHESIS. List the minimum affected files and a repair plan. Do not propose unrelated changes.'
    ].join('\n\n');
  }

  function repairPrompt(task, diag) {
    return [
      'ROLE: Repair agent. Implement the smallest safe repair with your own tools.',
      'Problem: ' + task.problem,
      'Root cause assessment: ' + cap(diag.text || task.diagnosis.rootCause, 5000),
      'Allowed files only: ' + task.plan.files.join(', '),
      'Preserve existing user changes and architecture. Never delete files/directories, never install dependencies or use the network without explicit user approval, and do not touch files outside the allowed list.',
      'After editing, report exactly what you changed and why. Your report is not proof; the parent engine will re-read files and run tests.'
    ].join('\n\n');
  }

  function correctionPrompt(task, verification) {
    return [
      'ROLE: Repair agent, correction pass. Same session and same allowed files.',
      'The parent engine verified the first repair and it FAILED. Real command output:',
      cap(verification.commands.map(c => '$ ' + c.command + '\n' + cap(c.output, 6000)).join('\n'), 12000),
      'Original error tokens: ' + verification.originalSignature.join(', '),
      'Apply one safe correction within the allowed files. No deletions, no dependency installs, no unrelated edits. Then report the exact change.'
    ].join('\n\n');
  }

  function testPrompt(task, verification) {
    return [
      'ROLE: Test agent. Do not claim success without real command output.',
      'Problem: ' + task.problem,
      'Allowed files: ' + task.plan.files.join(', '),
      'Parent engine already executed these commands and captured output: ' + cap(verification.commands.map(c => '$ ' + c.command + ' (exit ' + c.exitCode + ')').join('; '), 2000),
      'Independently inspect the changed files and, if useful, run a read-only check. Report actual failures and whether the original error signature is gone. Do not modify files.'
    ].join('\n\n');
  }

  function reviewerPrompt(task, verification, tester) {
    return [
      'ROLE: Reviewer. Read-only final review.',
      'Problem: ' + task.problem,
      'Repair report: ' + cap(task.agents.repair ? task.agents.repair.text : '', 4000),
      'Test agent report: ' + cap(tester.text, 4000),
      'Independent verification: ' + JSON.stringify({ ok: verification.ok, commands: verification.commands.map(c => ({ command: c.command, exitCode: c.exitCode, matched: c.matched })), changed: verification.changedPaths, unrelated: verification.unrelated, newErrors: verification.newErrors }).slice(0, 5000),
      'Decide whether the original problem is resolved. If any verification evidence is missing, say so explicitly.'
    ].join('\n\n');
  }

  async function gitState() {
    let patch = '';
    let statusChanges = [];
    try { patch = cap((await local('/git/diff', { max: 200000 })).patch, 200000); } catch (e) { patch = ''; }
    try {
      const st = await local('/git/status', {});
      for (const f of arr(st.files)) if (f && (f.index || f.work || f.untracked)) statusChanges.push(cleanPath(f.path));
    } catch (e) { /* non-git workspace: content comparison below is authoritative */ }
    const gitPaths = [];
    const re = /^(?:\+\+\+|---)\s+[ab]\/(.+)$/gm;
    let m;
    while ((m = re.exec(patch))) gitPaths.push(cleanPath(m[1]));
    return { patch, paths: uniq(statusChanges.concat(gitPaths)) };
  }

  async function snapshot(taskId, paths) {
    const files = [];
    for (const p of paths) {
      try { files.push({ path: p, content: await read(p, 1000000) }); } catch (e) { /* record only readable files */ }
    }
    if (!files.length) throw new Error('None of the planned files could be read for a pre-change snapshot.');
    const baseline = await gitState(); // pre-existing user changes must stay preserved
    const r = await local('/phase12/snapshot/save', { taskId, files });
    if (!r || r.ok !== true) throw new Error('Snapshot storage failed.');
    return { count: r.count || files.length, files, baseline: { paths: baseline.paths } };
  }

  async function changes(task) {
    const state = await gitState();
    const baselinePaths = new Set(((task.snapshot || {}).baseline || {}).paths || []);
    const affected = new Set((task.plan || {}).files || []);
    const contentChanged = [];
    for (const f of (task.snapshot ? task.snapshot.files : [])) {
      let now = null;
      try { now = await read(f.path, 1000000); } catch (e) { now = null; }
      if (now !== f.content) contentChanged.push(f.path);
    }
    const all = uniq(contentChanged.concat(state.paths));
    ocExecLog('phase12', { step: 'change-scan', paths: state.paths, affected: Array.from(affected), baseline: Array.from(baselinePaths) });
    return {
      changed: all.filter(p => affected.has(p)),
      unrelated: all.filter(p => !affected.has(p) && !baselinePaths.has(p) && !/\.codespace\/phase12|\.app-private/i.test(p)),
      patch: cap(state.patch, 40000),
      contentChanged,
      baseline: Array.from(baselinePaths)
    };
  }

  async function verify(task, changeSet) {
    const commands = [];
    for (const c of ((task.plan || {}).commands || [])) {
      if (!c || !c.command || /install|add|fetch|push|pull|delete|remove|sudo|chmod|curl|wget/i.test(c.command)) continue;
      try {
        const r = await local('/run', { command: c.command, timeout: 300, cwd: '' });
        const output = cap(str(r.stdout) + '\n' + str(r.stderr), 30000);
        const signature = (task.diagnosis.problemTokens || []).filter(tok => output.toLowerCase().includes(tok));
        commands.push({
          command: c.command,
          source: c.source,
          exitCode: Number(r.exitCode),
          timedOut: !!r.timedOut,
          output: cap(output, 12000),
          matched: signature,
          ok: Number(r.exitCode) === 0 && !r.timedOut && signature.length === 0
        });
      } catch (e) {
        commands.push({ command: c.command, exitCode: -1, output: cap(e.message || e, 1000), matched: [], ok: false });
      }
    }
    const originalSignature = task.diagnosis.problemTokens || [];
    const newErrors = [];
    for (const c of commands) {
      for (const line of c.output.split('\n')) if (ERR_RE.test(line) && newErrors.length < 20) newErrors.push(cap(line.trim(), 300));
    }
    const ok = commands.length > 0 && commands.every(c => c.ok) &&
      changeSet.changed.length > 0 && changeSet.unrelated.length === 0 && newErrors.length === 0;
    return {
      ok,
      commands,
      originalSignature,
      changedPaths: changeSet.changed,
      unrelated: changeSet.unrelated,
      newErrors,
      note: commands.length ? '' : 'No safe test/build command could be derived from the project.'
    };
  }

  async function rollback(task, reason) {
    const approved = await approve('Rollback Phase 12 repair',
      'Reason: ' + reason + '\n\nThis restores ' + ((task.snapshot || {}).files || []).length +
      ' files to their exact pre-repair content. Unrelated user changes are never touched.\nDismiss = deny.',
      'phase12:rollback:' + task.id);
    if (!approved) return { ok: false, denied: true, reason, restored: [] };
    const saved = await local('/phase12/snapshot/load', { taskId: task.id });
    const restored = [];
    for (const f of arr(saved.files)) {
      try {
        await local('/fs/write', { path: f.path, content: str(f.content) });
        restored.push(f.path);
      } catch (e) { /* failure is recorded, never hidden */ }
    }
    return { ok: restored.length === arr(saved.files).length, reason, restored };
  }

  async function history(task) {
    try {
      await local('/phase12/history/append', {
        taskId: task.id,
        problem: cap(task.problem, 5000),
        status: task.status,
        plan: task.plan || {},
        verification: task.verification || {},
        rollback: !!(task.rollback && task.rollback.ok),
        agentSessions: Object.keys(task.agents || {}).map(k => ({ role: k, sessionId: (task.agents[k] || {}).sessionId }))
      });
    } catch (e) { ocExecLog('phase12', { historyError: cap(e.message || e, 200) }); }
  }

  function resultText(task) {
    const v = task.verification || {};
    const changes = (task.changes || {}).changed || [];
    const cmds = v.commands || [];
    const diagnosis = task.diagnosis || {};
    return [
      'Phase 12 autonomous repair: ' + task.status.toUpperCase(),
      'Problem: ' + cap(task.problem, 300),
      'Project: ' + cap(((task.inspection || {}).project || {}).projectType || 'unknown', 160),
      'Root cause: ' + cap(diagnosis.rootCause || '', 1200),
      'Files changed: ' + (changes.join(', ') || 'none'),
      'Verification commands: ' + (cmds.map(c => '$ ' + c.command + ' → exit ' + c.exitCode + (c.matched.length ? ' (original error still present)' : '')).join('\n') || 'none'),
      v.ok ? 'Original error signature is gone and all checks passed.' : 'Verification did not pass; no success is claimed.',
      task.rollback ? 'Rollback: ' + (task.rollback.ok ? 'restored ' + task.rollback.restored.length + ' files' : (task.rollback.denied ? 'denied by user' : 'incomplete')) : '',
      'Agent sessions: ' + Object.keys(task.agents || {}).map(k => k + '=' + (task.agents[k] || {}).sessionId).join(' · ')
    ].filter(Boolean).join('\n\n').slice(0, 8000);
  }

  async function runPhase12AutoRepair(text, sess, signal) {
    const task = {
      id: 'p12_' + Date.now().toString(36) + Math.random().toString(36).slice(2, 7),
      problem: cap(text, 8000),
      status: 'running',
      agents: {},
      startedAt: Date.now()
    };
    const log = (step, data) => ocExecLog('phase12', Object.assign({ step, taskId: task.id }, data || {}));
    log('start', { intent: true });

    try {
      task.context = await context();
      task.inspection = await inspect(task.problem, task.context);
      log('inspected', { files: task.inspection.readFiles && Object.keys(task.inspection.readFiles).length, candidates: task.inspection.candidates.length });

      const inspector = await agent('inspector', inspectorPrompt(task), null, signal);
      task.agents.inspector = inspector;
      // Deterministic evidence must exist before the diagnostic prompt: role sessions receive
      // explicit artifacts only, never another agent's private context.
      task.diagnosis = diagnose(task.problem, task.inspection, inspector.text, '');

      const diagnostic = await agent('diagnostic', diagnosticPrompt(task, inspector), null, signal);
      task.agents.diagnostic = diagnostic;

      task.diagnosis = diagnose(task.problem, task.inspection, inspector.text, diagnostic.text);
      task.plan = buildPlan(task.inspection, task.diagnosis);
      if (!task.plan.files.length) throw new Error('No affected files could be identified from real evidence.');

      const approved = await approve('Autonomous repair plan', planText(task), 'phase12:plan:' + task.id);
      if (!approved) {
        task.status = 'denied';
        await history(task);
        return { ok: false, exitCode: 2, state: 'DENIED', text: 'Autonomous repair was not approved. No files were changed.', taskId: task.id, engine: 'phase12-antigem' };
      }

      task.snapshot = await snapshot(task.id, task.plan.files);
      log('snapshot', { count: task.snapshot.count });

      const repair = await agent('repair', repairPrompt(task, diagnostic), null, signal);
      task.agents.repair = repair;

      let changeSet = await changes(task);
      task.changes = changeSet;
      let verification = await verify(task, changeSet);
      task.verification = verification;

      if (!verification.ok && changeSet.changed.length) {
        log('correction', { reason: 'verification failed' });
        const correction = await agent('repair', correctionPrompt(task, verification), repair.sessionId, signal);
        task.agents.repairCorrection = correction;
        changeSet = await changes(task);
        task.changes = changeSet;
        verification = await verify(task, changeSet);
        task.verification = verification;
      }

      const tester = await agent('test', testPrompt(task, verification), null, signal);
      task.agents.test = tester;
      const reviewer = await agent('reviewer', reviewerPrompt(task, verification, tester), null, signal);
      task.agents.reviewer = reviewer;

      if (!verification.ok) {
        task.status = 'repair_failed';
        task.rollback = await rollback(task, 'verification failed');
        await history(task);
        return {
          ok: false, exitCode: 1, state: 'REPAIR_FAILED', text: resultText(task), taskId: task.id,
          verification, changes: changeSet, rollback: task.rollback, agentSessions: Object.keys(task.agents).map(k => task.agents[k].sessionId),
          engine: 'phase12-antigem'
        };
      }

      task.status = 'completed';
      await history(task);
      log('completed', { files: changeSet.changed.length });
      return {
        ok: true, exitCode: 0, state: 'COMPLETED', text: resultText(task), taskId: task.id,
        sessionId: repair.sessionId, engine: 'phase12-antigem',
        verification, changes: changeSet, agentSessions: Object.keys(task.agents).map(k => ({ role: k, sessionId: task.agents[k].sessionId }))
      };
    } catch (e) {
      task.status = 'error';
      task.error = cap(e.message || e, 1000);
      if (task.snapshot) {
        try { task.rollback = await rollback(task, 'workflow error: ' + task.error); } catch (re) { task.rollback = { ok: false, error: cap(re.message || re, 300) }; }
      }
      await history(task);
      log('error', { error: task.error });
      return {
        ok: false, exitCode: 1, state: 'FAILED', text: resultText(task) + '\n\nError: ' + task.error,
        taskId: task.id, error: task.error, verification: task.verification, changes: task.changes,
        rollback: task.rollback, engine: 'phase12-antigem'
      };
    }
  }

  window.phase12DetectIntent = detectIntent;
  window.runPhase12AutoRepair = runPhase12AutoRepair;
  window.phase12Internals = {
    context, inspect, diagnose, buildPlan, snapshot, changes, verify, rollback,
    commandsFrom, errorLines, locationsFrom, distinctiveTokens, detectIntent
  };
})();
