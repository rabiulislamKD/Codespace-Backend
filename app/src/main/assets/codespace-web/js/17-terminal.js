const T = { list: [], active: null, since: {}, text: {}, drafts: {}, inputQueues: new Map(), sizes: {}, timer: null, listTimer: null, streams: new Map(), hist: [], hi: 0, xterms: new Map(), xtermLoading: null, xtermCssLoading: null, xtermPending: new Map(), fallbackAltScreen: new Set(), fallbackControlCarry: new Map(), pollBusy: false, pollGeneration: 0, pollAbort: null, pollDelay: 600, outputPending: new Map(), outputFrame: 0, fitFrame: 0, renderedTermId: null, renderedNode: null, extraModifiers: { ctrl: false, alt: false } };
function queueTermOutput(id, data) {
  if (!data) return;
  const entry = T.outputPending.get(id) || { chunks: [], length: 0, truncated: false };
  const limit = 1048576;
  entry.chunks.push(data); entry.length += data.length;
  while (entry.length > limit && entry.chunks.length > 1) {
    entry.length -= entry.chunks.shift().length; entry.truncated = true;
  }
  if (entry.length > limit && entry.chunks.length === 1) {
    entry.chunks[0] = entry.chunks[0].slice(-limit); entry.length = entry.chunks[0].length; entry.truncated = true;
  }
  T.outputPending.set(id, entry);
  if (T.outputFrame) return;
  T.outputFrame = requestAnimationFrame(() => {
    T.outputFrame = 0;
    const pending = [...T.outputPending.entries()]; T.outputPending.clear();
    for (const [termId, queued] of pending) {
      const chunk = (queued.truncated ? '[terminal output backlog truncated by the display queue]\r\n' : '') + queued.chunks.join('');
      const xt = T.xterms.get(termId);
      if (xt) xt.term.write(chunk);
      else {
        const visibleChunk = filterFallbackTerminalOutput(termId, chunk);
        if (visibleChunk) {
          T.text[termId] = ((T.text[termId] || '') + visibleChunk).slice(-120000);
          if (termId === T.active) appendTermOutput(termId, visibleChunk);
        }
      }
    }
  });
}
function scheduleActiveTermFit() {
  if (T.fitFrame) return;
  T.fitFrame = requestAnimationFrame(() => {
    T.fitFrame = 0;
    const x = T.xterms.get(T.active);
    if (x) { try { x.fit.fit(); } catch {} return; }
    const t = T.list.find(item => item.id === T.active);
    const screen = $('termScreen');
    if (!t || !t.pty || !screen || screen.hidden || !screen.clientWidth || !screen.clientHeight) return;
    const fontSize = 13;
    const cols = Math.max(20, Math.min(300, Math.floor((screen.clientWidth - 20) / (fontSize * 0.62))));
    const rows = Math.max(5, Math.min(120, Math.floor((screen.clientHeight - 24) / (fontSize * 1.45))));
    const previous = T.sizes[t.id];
    if (previous && previous.cols === cols && previous.rows === rows) return;
    T.sizes[t.id] = { cols, rows };
    bcall('/term/resize', { id: t.id, cols, rows }).catch(() => {});
  });
}
// Plain-text fallback is deliberately conservative: it removes terminal control
// sequences and box-drawing borders, but is not a substitute for xterm.js. Full-screen
// alternate-buffer applications are hidden with an explicit notice instead of leaking
// fragments of their redraw frames into the normal shell transcript.
const stripAnsi = s => String(s)
  .replace(/\x1b\][\s\S]*?(?:\x07|\x1b\\)/g, '')
  .replace(/\x1b[P^_X][\s\S]*?\x1b\\/g, '')
  .replace(/\x1b\[[0-?]*[ -\/]*[@-~]/g, '')
  .replace(/\x1b[@-_]/g, '')
  .replace(/\r\n/g, '\n').replace(/\r/g, '\n')
  .replace(/[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]/g, '')
  .replace(/^[\t ]*[\u2500-\u257f]+[\t ]*(?:\r?\n|$)/gm, '')
  .replace(/[\u2500-\u257f]/g, '');
function filterFallbackTerminalOutput(id, data) {
  const marker = /\x1b\[\?(?:47|1047|1049)([hl])/g;
  let value = (T.fallbackControlCarry.get(id) || '') + String(data || '');
  T.fallbackControlCarry.delete(id);
  // PTY reads may split an escape sequence across chunks; retain only a suffix
  // that could still become one of the alternate-screen mode markers.
  const markers = ['\x1b[?47h', '\x1b[?47l', '\x1b[?1047h', '\x1b[?1047l', '\x1b[?1049h', '\x1b[?1049l'];
  for (let i = Math.max(0, value.length - 7); i < value.length; i++) {
    const suffix = value.slice(i);
    if (suffix.length < 8 && markers.some(marker => marker.startsWith(suffix))) {
      T.fallbackControlCarry.set(id, suffix);
      value = value.slice(0, i);
      break;
    }
  }
  let offset = 0, output = '';
  let inAlt = T.fallbackAltScreen.has(id), match;
  while ((match = marker.exec(value))) {
    if (!inAlt) output += stripAnsi(value.slice(offset, match.index));
    if (match[1] === 'h') {
      inAlt = true;
      if (!T.fallbackAltScreen.has(id)) {
        T.text[id] = '';
        if (id === T.active) {
          const out = $('termOut');
          if (out) out.textContent = '';
          T.renderedTermId = id; T.renderedNode = null;
        }
        output += '[Full-screen terminal interface hidden: the xterm renderer is not installed.\nInstall the bundled terminal assets to use interactive full-screen apps.]\n';
      }
    } else {
      inAlt = false;
      output += '[Full-screen terminal interface closed.]\n';
    }
    offset = marker.lastIndex;
  }
  if (!inAlt) output += stripAnsi(value.slice(offset));
  if (inAlt) T.fallbackAltScreen.add(id); else T.fallbackAltScreen.delete(id);
  return output;
}
function appendTermOutput(id, chunk) {
  const out = $('termOut'); if (!out || id !== T.active || !chunk) return;
  const nearBottom = out.scrollHeight - out.scrollTop - out.clientHeight < 50;
  if (T.renderedTermId !== id || !T.renderedNode || T.renderedNode.parentNode !== out) {
    out.textContent = T.text[id] || '';
    T.renderedTermId = id;
    T.renderedNode = out.firstChild || out.appendChild(document.createTextNode(''));
  } else {
    T.renderedNode.appendData(chunk);
    const excess = T.renderedNode.length - 120000;
    if (excess > 0) T.renderedNode.deleteData(0, excess);
  }
  if (nearBottom) out.scrollTop = out.scrollHeight;
}
function fillTermShells() {
  const s = $('termShell'); s.innerHTML = '';
  ((B.info && B.info.shells) || []).forEach(x => { const o = document.createElement('option'); o.value = x.id; o.textContent = x.label; s.appendChild(o); });
}
function drawTermTabs() {
  const box = $('termTabs'); box.innerHTML = '';
  T.list.forEach(t => {
    const el = document.createElement('div'); el.className = 'ttab' + (t.id === T.active ? ' on' : ''); el.tabIndex = 0;
    el.textContent = (t.exited ? '○ ' : '● ') + t.name + ' '; el.onclick = () => { T.active = t.id; T.extraModifiers.ctrl = false; T.extraModifiers.alt = false; clearTerminalModifierButtons(); const field = $('termCmd'); if (field) field.value = T.drafts[t.id] || ''; renderTerminalInput(); drawTermTabs(); if (t.pty) ensureXterm(t).then(drawTermOut); drawTermOut(); connectTermStream(t.id); if (!t.pty || !T.xterms.has(t.id)) focusTerminalInput(); };
    const x = document.createElement('button'); x.className = 'btn sm'; x.style.padding = '0 4px'; x.textContent = '✕'; x.setAttribute('aria-label', 'Close terminal');
    x.onclick = async e => { e.stopPropagation(); try { const r = await bApproved('/term/close', { id: t.id }, undefined, 'Close this terminal (server permission)?', 'term_close'); if (r && r.needsApproval) return; } catch {} refreshTerms(); };
    el.appendChild(x); box.appendChild(el);
  });
}
function terminalPromptText(t) {
  const shell = String(t && t.shell || '').toLowerCase();
  if (shell === 'cmd') return 'C:\\> ';
  if (shell === 'powershell' || shell === 'pwsh') return 'PS> ';
  return '~ $ ';
}
function renderTerminalInput() {
  const field = $('termCmd');
  if (!field) return;
  // The normal pipe-mode editor is a borderless input sitting directly after the prompt.
  // A raw PTY without xterm uses the same input only as an invisible keyboard capture;
  // the shell's own PTY echo supplies the visible characters in that degraded mode.
  const t = activeTerminal();
  const rawPtyCapture = !!(t && t.pty && !T.xterms.has(t.id));
  field.classList.toggle('term-key-capture', rawPtyCapture);
  field.classList.toggle('term-inline-input', !rawPtyCapture);
  const prompt = $('termPrompt');
  if (prompt) prompt.hidden = rawPtyCapture;
}
function focusTerminalInput() {
  const field = $('termCmd');
  if (!field) return;
  renderTerminalInput();
  try { field.focus({ preventScroll: true }); } catch { field.focus(); }
}
function focusActiveTerminal() {
  const t = activeTerminal();
  const x = t && t.pty ? T.xterms.get(t.id) : null;
  if (x) { try { x.term.focus(); } catch {} } else focusTerminalInput();
}
function terminalControlCode(key) {
  if (!key || key.length !== 1) return '';
  const code = key.toLowerCase().charCodeAt(0);
  if (code >= 97 && code <= 122) return String.fromCharCode(code - 96);
  const controls = { '@': '\x00', ' ': '\x00', '2': '\x00', '[': '\x1b', '3': '\x1b', '\\': '\x1c', '4': '\x1c', ']': '\x1d', '5': '\x1d', '^': '\x1e', '6': '\x1e', '_': '\x1f', '7': '\x1f', '?': '\x7f', '8': '\x7f' };
  return controls[key] || '';
}
function clearTerminalModifierButtons() {
  document.querySelectorAll('[data-term-key="CTRL"],[data-term-key="ALT"]').forEach(button => {
    button.classList.remove('is-active'); button.setAttribute('aria-pressed', 'false');
  });
}
function sendTerminalExtraKey(key) {
  const t = activeTerminal(); if (!t) return;
  const field = $('termCmd');
  const modifiers = T.extraModifiers || (T.extraModifiers = { ctrl: false, alt: false });
  if (key === 'CTRL' || key === 'ALT') {
    const name = key.toLowerCase(); modifiers[name] = !modifiers[name];
    const button = document.querySelector('[data-term-key="' + key + '"]');
    if (button) { button.classList.toggle('is-active', modifiers[name]); button.setAttribute('aria-pressed', String(modifiers[name])); }
    focusActiveTerminal(); return;
  }
  const sequences = { ESC: '\x1b', TAB: '\t', UP: '\x1b[A', DOWN: '\x1b[B', RIGHT: '\x1b[C', LEFT: '\x1b[D', HOME: '\x1b[H', END: '\x1b[F', PGUP: '\x1b[5~', PGDN: '\x1b[6~', INS: '\x1b[2~', DEL: '\x1b[3~', '-': '-', '/': '/', '|': '|' };
  let data = sequences[key];
  if (modifiers.ctrl && key.length === 1) data = terminalControlCode(key) || data;
  if (modifiers.alt && data) data = '\x1b' + data;
  if (t.pty) { if (data) queueTermInput(t.id, data); }
  else if (field) {
    if (key === 'ESC') { field.value = ''; T.drafts[t.id] = ''; renderTerminalInput(); }
    else if (key === 'TAB' || key === '-' || key === '/' || key === '|') {
      const value = key === 'TAB' ? '  ' : key;
      const a = field.selectionStart == null ? field.value.length : field.selectionStart;
      const b = field.selectionEnd == null ? a : field.selectionEnd;
      field.setRangeText(value, a, b, 'end'); onTerminalInput({ target: field });
    } else if (key === 'UP' || key === 'DOWN') {
      if (T.hist.length) { T.hi = key === 'UP' ? Math.max(0, T.hi - 1) : Math.min(T.hist.length, T.hi + 1); field.value = T.hist[T.hi] || ''; T.drafts[t.id] = field.value; renderTerminalInput(); }
    } else if (key === 'LEFT' || key === 'RIGHT') {
      const pos = field.selectionStart == null ? field.value.length : field.selectionStart;
      const next = Math.max(0, Math.min(field.value.length, pos + (key === 'LEFT' ? -1 : 1)));
      try { field.setSelectionRange(next, next); } catch {}
    } else if (key === 'HOME' || key === 'END') {
      const pos = key === 'HOME' ? 0 : field.value.length; try { field.setSelectionRange(pos, pos); } catch {}
    }
  }
  modifiers.ctrl = false; modifiers.alt = false; clearTerminalModifierButtons(); focusActiveTerminal();
}
function installTerminalExtraKeys() {
  const bar = $('termExtraKeys'); if (!bar || bar.dataset.bound === '1') return;
  bar.dataset.bound = '1';
  bar.addEventListener('pointerdown', e => { if (e.target.closest('button')) e.preventDefault(); });
  bar.addEventListener('click', e => { const button = e.target.closest('button[data-term-key]'); if (button) sendTerminalExtraKey(button.dataset.termKey); });
}
function drawTermOut() {
  const t = T.list.find(x => x.id === T.active), box = $('termXterm'), screen = $('termScreen'), out = $('termOut'), prompt = $('termPrompt');
  const useXterm = !!(t && t.pty && window.Terminal && T.xterms.has(t.id));
  box.hidden = !useXterm; box.style.display = useXterm ? 'flex' : 'none'; screen.hidden = useXterm;
  if (useXterm) {
    for (const child of box.children) child.style.display = child.dataset.terminalId === t.id ? 'block' : 'none';
    T.renderedTermId = t.id; T.renderedNode = null;
    try { T.xterms.get(t.id).fit.fit(); T.xterms.get(t.id).term.focus(); } catch {}
    return;
  }
  const promptLine = $('termPromptLine');
  if (prompt) prompt.textContent = terminalPromptText(t);
  if (promptLine) promptLine.hidden = false;
  const field = $('termCmd'); if (field && T.active && field.value !== (T.drafts[T.active] || '')) field.value = T.drafts[T.active] || '';
  const near = out.scrollHeight - out.scrollTop - out.clientHeight < 50;
  out.textContent = T.text[T.active] || '';
  T.renderedTermId = T.active; T.renderedNode = out.firstChild || out.appendChild(document.createTextNode(''));
  renderTerminalInput();
  if (near) out.scrollTop = out.scrollHeight;
}
async function loadXtermAssets() {
  if (window.Terminal && window.FitAddon) return true;
  if (T.xtermLoading) return T.xtermLoading;
  const loading = (async () => {
    const nativeAndroidAssetContext = !!window.CodeSpaceNative && location.protocol === 'file:';
    const base = nativeAndroidAssetContext || L.bridgeUrl === 'codespace-native://local'
      ? 'file:///android_asset/codespace-web'
      : (L.bridgeUrl || '').replace(/\/+$/, '');
    if (!base) throw new Error('Terminal asset base URL is unavailable.');
    const asset = name => base + '/vendor/' + name;
    const cssUrl = asset('xterm.css');
    let existingCss = document.querySelector('link[data-codespace-xterm-css]');
    if (existingCss && existingCss.dataset.assetHref !== cssUrl) {
      existingCss.remove();
      existingCss = null;
    }
    if (!(existingCss && existingCss.dataset.loaded === '1') && !T.xtermCssLoading) {
      const cssJob = new Promise((resolve, reject) => {
        const css = existingCss || document.createElement('link');
        css.rel = 'stylesheet';
        css.href = cssUrl;
        css.dataset.codespaceXtermCss = '1';
        css.dataset.assetHref = cssUrl;
        css.onload = () => { css.dataset.loaded = '1'; resolve(true); };
        css.onerror = () => { css.remove(); reject(new Error('Could not load terminal stylesheet: ' + cssUrl)); };
        if (css.sheet) { css.dataset.loaded = '1'; resolve(true); return; }
        if (!existingCss) document.head.appendChild(css);
      });
      T.xtermCssLoading = cssJob;
    }
    if (T.xtermCssLoading) {
      const cssJob = T.xtermCssLoading;
      try { await cssJob; }
      finally { if (T.xtermCssLoading === cssJob) T.xtermCssLoading = null; }
    }
    const load = src => new Promise((resolve, reject) => {
      const el = document.createElement('script');
      el.src = src;
      el.onload = () => resolve(el);
      el.onerror = () => { el.remove(); reject(new Error('Could not load terminal asset: ' + src)); };
      document.head.appendChild(el);
    });
    if (!window.Terminal) await load(asset('xterm.js'));
    if (!window.FitAddon) await load(asset('addon-fit.js'));
    if (typeof window.Terminal !== 'function' || !window.FitAddon || typeof window.FitAddon.FitAddon !== 'function') {
      throw new Error('Terminal vendor files loaded but did not expose Terminal and FitAddon browser globals.');
    }
    return true;
  })();
  T.xtermLoading = loading;
  let loaded = false;
  try { loaded = await loading; }
  catch (e) { console.warn(e); }
  finally { if (T.xtermLoading === loading) T.xtermLoading = null; }
  return loaded;
}
// 3.11: terminal input respects the server-side terminal permission. In 'ask' mode each input
// batch needs a token; the first one shows the approval dialog, later ones reuse your choice
// for this session ("don't ask again until reload"). In the default 'allow' mode nothing changes.
async function bTermWrite(id, data) {
  const r = await bApproved('/term/write', { id, data }, undefined, 'Send input to terminal ' + id + '?', 'term_write');
  // bApproved reports denied operations as a normal result object (not a rejected
  // request). Treat that as a failed write so the input queue cannot acknowledge
  // keystrokes that never reached the PTY.
  if (!r || r.needsApproval || r.denied || r.st === 'err') {
    const reason = r && (r.note || r.text);
    throw new Error(String(reason || 'Terminal input was blocked; no data was sent.'));
  }
  return r;
}
function scheduleTermInputFlush(id, state) {
  if (state.timer || state.running || !state.buffer) return;
  state.timer = setTimeout(() => { state.timer = null; flushTermInput(id); }, 12);
}
function flushTermInput(id) {
  const state = T.inputQueues.get(id);
  if (!state || !state.buffer) return state && state.runningPromise ? state.runningPromise : Promise.resolve();
  if (state.running) return state.runningPromise || Promise.resolve();
  if (state.timer) { clearTimeout(state.timer); state.timer = null; }
  const data = state.buffer; state.buffer = '';
  const waiters = state.waiters.splice(0);
  state.running = true;
  const job = (async () => {
    try { await bTermWrite(id, data); waiters.forEach(([resolve]) => resolve()); }
    catch (error) {
      const reason = String(error && error.message || error).replace(/[\r\n\x00-\x1f\x7f]/g, ' ').slice(0, 180);
      queueTermOutput(id, '\r\n[Terminal input failed: ' + reason + ']\r\n');
      waiters.forEach(([, reject]) => reject(error));
    }
    finally {
      state.running = false; state.runningPromise = null;
      if (state.buffer) {
        if (state.flushImmediately) {
          state.flushImmediately = false;
          Promise.resolve().then(() => flushTermInput(id));
        } else scheduleTermInputFlush(id, state);
      } else if (!state.waiters.length && !state.timer) T.inputQueues.delete(id);
    }
  })();
  state.runningPromise = job;
  return job;
}
function queueTermInput(id, data) {
  if (!data) return Promise.resolve();
  let state = T.inputQueues.get(id);
  if (!state) {
    state = { buffer: '', timer: null, waiters: [], running: false, runningPromise: null, flushImmediately: false };
    T.inputQueues.set(id, state);
  }
  state.buffer += data;
  const promise = new Promise((resolve, reject) => state.waiters.push([resolve, reject]));
  // xterm onData and extra-key callbacks do not await this promise. Attach a
  // rejection observer while preserving the original promise for explicit callers.
  promise.catch(() => {});
  const urgent = /[\r\n\t\x1b\x7f\x01-\x1f]/.test(data);
  if (urgent) {
    state.flushImmediately = true;
    if (state.timer) { clearTimeout(state.timer); state.timer = null; }
    if (!state.running) { state.flushImmediately = false; flushTermInput(id); }
  } else scheduleTermInputFlush(id, state);
  return promise;
}
async function ensureXterm(t) {
  if (!t || !t.pty || T.xterms.has(t.id)) return;
  if (T.xtermPending.has(t.id)) return T.xtermPending.get(t.id);
  const job = mountXterm(t).finally(() => T.xtermPending.delete(t.id));
  T.xtermPending.set(t.id, job);
  return job;
}
async function mountXterm(t) {
  if (!await loadXtermAssets()) return false;
  if (T.xterms.has(t.id)) return true;
  const host = $('termXterm');
  let mount = null, term = null;
  try {
    if (!host) throw new Error('Terminal display container is unavailable.');
    mount = document.createElement('div'); mount.className = 'xterm-session'; mount.dataset.terminalId = t.id; mount.style.display = T.active === t.id ? 'block' : 'none'; host.appendChild(mount);
    term = new window.Terminal({ cursorBlink: true, convertEol: false, scrollback: 5000, fontFamily: 'Consolas, "Cascadia Mono", monospace', fontSize: 12, theme: { background: '#111111', foreground: '#eeeeee', cursor: '#eeeeee' } });
    const fit = new window.FitAddon.FitAddon(); term.loadAddon(fit); term.open(mount);
    term.onData(data => { if (T.active === t.id) queueTermInput(t.id, data); });
    term.attachCustomKeyEventHandler(ev => {
      if (ev.type !== 'keydown') return true;
      const modifiers = T.extraModifiers || {};
      if (!modifiers.ctrl && !modifiers.alt) return true;
      const key = ev.key || ''; if (key.length !== 1) return true;
      let data = modifiers.ctrl ? terminalControlCode(key) : key; if (!data) return true;
      if (modifiers.alt) data = '\x1b' + data;
      queueTermInput(t.id, data); modifiers.ctrl = false; modifiers.alt = false; clearTerminalModifierButtons();
      ev.preventDefault(); return false;
    });
    term.onResize(({ cols, rows }) => bcall('/term/resize', { id: t.id, cols, rows }).catch(() => {}));
    T.fallbackAltScreen.delete(t.id); T.fallbackControlCarry.delete(t.id);
    const old = T.text[t.id]; if (old) { term.write(old.replace(/\n/g, '\r\n')); T.text[t.id] = ''; }
    T.xterms.set(t.id, { term, fit });
    requestAnimationFrame(() => { try { fit.fit(); term.focus(); } catch {} });
    return true;
  } catch (e) {
    T.xterms.delete(t.id);
    try { if (term && typeof term.dispose === 'function') term.dispose(); } catch {}
    try { if (mount && mount.parentNode) mount.parentNode.removeChild(mount); } catch {}
    const reason = String(e && e.message || e).replace(/[\r\n\x00-\x1f\x7f]/g, ' ').slice(0, 160);
    console.warn('Could not initialize xterm renderer; using basic terminal fallback:', reason);
    T.text[t.id] = (T.text[t.id] || '') + '[Terminal renderer unavailable: ' + reason + ']\n';
    return false;
  }
}
async function refreshTerms() {
  if (document.hidden || !B.ok) return;
  try { T.list = (await bcall('/term/list')).terminals; } catch { return; }
  if (!T.list.some(t => t.id === T.active)) T.active = T.list.length ? T.list[0].id : null;
  drawTermTabs(); const active = T.list.find(x => x.id === T.active); if (active && active.pty) ensureXterm(active).then(drawTermOut); drawTermOut(); if (T.active) connectTermStream(T.active);
}
async function termPoll() {
  if (document.hidden || T.pollBusy || $('termPanel').hidden || !B.ok || !T.active) return;
  const id = T.active; if (T.streams.has(id)) return;
  T.pollBusy = true; const generation = T.pollGeneration;
  const controller = new AbortController(); T.pollAbort = controller;
  try {
    const r = await bcall('/term/read', { id, since: T.since[id] || 0 }, controller.signal);
    if (generation !== T.pollGeneration) return;
    if (r.data) { T.lastOut = Date.now(); T.pollDelay = 350; queueTermOutput(id, r.data); }
    else T.pollDelay = Math.min(1600, Math.max(500, Math.round((T.pollDelay || 600) * 1.25)));
    T.since[id] = r.next;
    const t = T.list.find(x => x.id === id); if (t && t.exited !== r.exited) { t.exited = r.exited; drawTermTabs(); }
  } catch {
    T.pollDelay = Math.min(2400, Math.max(700, Math.round((T.pollDelay || 600) * 1.5)));
  } finally {
    if (T.pollAbort === controller) T.pollAbort = null;
    if (generation === T.pollGeneration) T.pollBusy = false;
  }
}
function scheduleTermPoll(delay = 500) {
  clearTimeout(T.timer); T.timer = null;
  if (document.hidden || $('termPanel').hidden || !B.ok || L.bridgeUrl !== 'codespace-native://local') return;
  T.timer = setTimeout(async () => { T.timer = null; await termPoll(); scheduleTermPoll(T.pollDelay || 600); }, delay);
}
function connectTermStream(id) {
  if (L.bridgeUrl === 'codespace-native://local') return; // Android Local PTY output is polled over the native API.
  if (!id || !B.ok || $('termPanel').hidden || T.streams.has(id)) return;
  const ac = new AbortController(); T.streams.set(id, ac);
  consumeSSE('/term/stream?id=' + encodeURIComponent(id) + '&since=' + encodeURIComponent(T.since[id] || 0), ac.signal, ev => {
    if (!ev || ev.type !== 'terminal') return;
    if (ev.data) { T.lastOut = Date.now(); queueTermOutput(id, ev.data); }
    if (Number.isFinite(ev.next)) T.since[id] = ev.next;
    const t = T.list.find(x => x.id === id); if (t && ev.exited) { t.exited = true; t.code = ev.code; drawTermTabs(); }
    if (ev.exited) ac.abort();
  }).catch(() => {}).finally(() => {
    if (T.streams.get(id) === ac) T.streams.delete(id);
    if (!$('termPanel').hidden && B.ok && T.list.some(x => x.id === id && !x.exited)) setTimeout(() => connectTermStream(id), 2500);
  });
}
async function newTerm() {
  if (!B.ok) return;
  try { const r = await bApproved('/term/start', { shell: $('termShell').value || undefined }, undefined, 'Start a terminal (server permission)?', 'term_start'); if (r && r.needsApproval) return; T.list.push(r); T.active = r.id; T.since[r.id] = 0; T.text[r.id] = ''; T.drafts[r.id] = ''; drawTermTabs(); if (r.pty) await ensureXterm(r); drawTermOut(); connectTermStream(r.id); if (!T.xterms.has(r.id)) focusTerminalInput(); refreshWorkflow(); scheduleWorkflowRefresh(WF_REFRESH_ACTIVE_MS); }
  catch (e) { addErr('Could not start a terminal: ' + e.message); }
}
function showTerminal(id, opt = {}) {
  if (!B.ok) { addErr('The terminal needs the bridge. Connect it in Settings.'); return; }
  $('termPanel').hidden = false; if (id) T.active = id;
  // Persistent workspace: the terminal is a tab. opt.focus === false (AI-started sessions) adds the tab
  // and keeps polling in the background without switching away from the current tab.
  if (typeof WS_SHELL !== 'undefined' && WS_SHELL) {
    if (!tabs.some(t => t.id === 'term')) tabs.push({ id: 'term', type: 'term' });
    if (opt.focus === false) { renderTabs(); wsApplyMode(wsKind()); } else activate('term');
  }
  if (!document.hidden) {
    if (!T.listTimer) { scheduleTermPoll(0); T.listTimer = setInterval(refreshTerms, 8000); }
    refreshTerms().then(() => { if (document.hidden) return; if (!T.list.length) newTerm(); else { termPoll(); const t = T.list.find(x => x.id === T.active); if (t && t.pty) ensureXterm(t).then(drawTermOut); } });
  }
  const active = T.list.find(x => x.id === T.active); if (opt.focus !== false && (!active || !active.pty || !T.xterms.has(active.id))) focusTerminalInput();
}
// Invalidate any in-flight snapshot before restarting polling. The native read endpoint is
// offset-based and non-consuming, so an aborted response can safely be fetched again on resume.
function cancelTermPoll() {
  T.pollGeneration++;
  if (T.pollAbort) T.pollAbort.abort();
  T.pollAbort = null; T.pollBusy = false;
}
/* Stops polling and hides the panel. Terminal sessions on the bridge keep running. */
function termDetach() { $('termPanel').hidden = true; clearTimeout(T.timer); clearInterval(T.listTimer); T.timer = T.listTimer = null; cancelTermPoll(); for (const ac of T.streams.values()) ac.abort(); T.streams.clear(); }
function hideTerminal() {
  if (typeof WS_SHELL !== 'undefined' && WS_SHELL && tabs.some(t => t.id === 'term')) closeTab('term', true);   // closeTab calls termDetach
  else termDetach();
}
// Stop Android's local terminal read/list timers while the app is backgrounded.
// The native terminal keeps running and its incremental read cursor is preserved; resume
// performs one list refresh and immediately reads from the last acknowledged offset.
function syncTermPollingVisibility() {
  if (document.hidden) {
    clearTimeout(T.timer); T.timer = null;
    clearInterval(T.listTimer); T.listTimer = null;
    cancelTermPoll();
    return;
  }
  if ($('termPanel').hidden || !B.ok) return;
  if (!T.listTimer) T.listTimer = setInterval(refreshTerms, 8000);
  refreshTerms().then(() => scheduleTermPoll(0));
}
document.addEventListener('visibilitychange', syncTermPollingVisibility);
const toggleTerminal = () => {
  if (typeof WS_SHELL !== 'undefined' && WS_SHELL) { if (activeTab === 'term') hideTerminal(); else showTerminal(); return; }
  if ($('termPanel').hidden) showTerminal(); else hideTerminal();
};
window.addEventListener('resize', scheduleActiveTermFit);
// Coalesce repeated layout notifications into one terminal fit per animation frame.
if (typeof ResizeObserver === 'function') new ResizeObserver(scheduleActiveTermFit).observe($('termPanel'));
$('termNew').onclick = newTerm; $('termHide').onclick = hideTerminal; $('sbTerm').onclick = toggleTerminal;
$('termClear').onclick = () => { if (T.xterms.has(T.active)) T.xterms.get(T.active).term.clear(); else T.text[T.active] = ''; drawTermOut(); };
// Phase 13: use the explicit signal endpoint (upstream terminal_kill_process schema).
// The endpoint itself requires approval; the visible control is unchanged.
async function bTermSignal(id, signal) {
  // Native /term/signal requires its own explicit approval; avoid a duplicate UI prompt.
  return bcall('/term/signal', { session_id: id, signal });
}
$('termKill').onclick = async () => { if (T.active) { try { const r = await bTermSignal(T.active, 'SIGTERM'); if (r && r.needsApproval) return; } catch {} setTimeout(refreshTerms, 400); } };
let termCommandPending = false;
function activeTerminal() { return T.list.find(x => x.id === T.active) || null; }
function syncPtyDraft(field) {
  const t = activeTerminal(); if (!t || !t.pty) return;
  const previous = T.drafts[t.id] || '', next = field.value || '';
  if (previous === next) return;
  if (next.startsWith(previous)) queueTermInput(t.id, next.slice(previous.length));
  else if (previous.startsWith(next)) queueTermInput(t.id, '\x7f'.repeat(Math.max(1, Array.from(previous).length - Array.from(next).length)));
  else queueTermInput(t.id, '\x15' + next);
  T.drafts[t.id] = next;
}
function onTerminalInput(e) {
  const field = e && e.target ? e.target : $('termCmd'), t = activeTerminal();
  if (t && t.pty) {
    // Diff-based sync handles normal typing, deletion, paste and IME composition. It also
    // prevents duplicate text when Android emits both compositionend and a final input event.
    if (e && e.isComposing) return;
    syncPtyDraft(field);
    return; // The PTY echoes typed characters into the terminal screen itself.
  }
  if (T.active) T.drafts[T.active] = field.value || '';
  renderTerminalInput();
}
function sendPtyControl(data, clearDraft = false) {
  const t = activeTerminal(); if (!t || !t.pty) return false;
  queueTermInput(t.id, data);
  if (clearDraft) { const field = $('termCmd'); if (field) field.value = ''; T.drafts[t.id] = ''; renderTerminalInput(); }
  return true;
}
async function submitTermCommand() {
  const field = $('termCmd');
  if (termCommandPending || !field) return;
  if (!B.ok) {
    addErr('Terminal bridge is not connected. Connect Agent Bridge in Settings, then try again.');
    focusTerminalInput();
    return;
  }
  const cmd = field.value;
  if (!cmd.trim()) { focusActiveTerminal(); return; }
  termCommandPending = true;
  field.value = '';
  if (T.active) T.drafts[T.active] = '';
  renderTerminalInput();
  try {
    if (!T.active) {
      await newTerm();
      if (!T.active) {
        field.value = cmd;
        renderTerminalInput();
        addErr('Terminal session was not started. Check the bridge connection and approve the terminal-start request.');
        return;
      }
    }
    const id = T.active;
    const t = activeTerminal();
    T.drafts[id] = T.drafts[id] || '';
    if (t && t.pty) {
      // Programmatic commands (for example Run Active File) use the same PTY input path.
      if (field.value !== cmd) field.value = cmd;
      syncPtyDraft(field);
      field.value = ''; T.drafts[id] = '';
      queueTermInput(id, '\r');
      T.hist.push(cmd); T.hi = T.hist.length;
      return;
    }
    // Pipe fallback has no TTY echo, so render the command line only after the write is approved.
    try {
      const ending = t && t.shell === 'cmd' ? '\r\n' : '\n';
      const r = await bApproved('/term/write', { id, data: cmd + ending }, undefined, 'Run this command in the terminal (server permission)?', 'term_cmd');
      if (r && r.needsApproval) {
        if (!field.value) field.value = cmd;
        T.drafts[id] = field.value;
        T.text[id] = (T.text[id] || '') + '[' + (r.note || 'blocked by permission settings') + ']\n';
        drawTermOut();
      } else {
        T.text[id] = (T.text[id] || '') + terminalPromptText(t) + cmd + '\n';
        T.hist.push(cmd); T.hi = T.hist.length;
        drawTermOut();
      }
    } catch (er) {
      if (!field.value) field.value = cmd;
      T.drafts[id] = field.value;
      T.text[id] = (T.text[id] || '') + '[' + er.message + ']\n';
      drawTermOut();
    }
  } finally {
    termCommandPending = false;
    renderTerminalInput();
    focusActiveTerminal();
  }
}
const termCmdField = $('termCmd');
termCmdField.addEventListener('input', onTerminalInput);
termCmdField.addEventListener('compositionend', e => onTerminalInput({ target: e.target, isComposing: false }));
termCmdField.addEventListener('keydown', async e => {
  const t = activeTerminal(), ptyFallback = !!(t && t.pty && !T.xterms.has(t.id));
  if (e.key === 'Enter') {
    e.preventDefault();
    if (t && t.pty) {
      syncPtyDraft(e.target);
      queueTermInput(t.id, '\r');
      e.target.value = ''; T.drafts[t.id] = ''; renderTerminalInput();
    } else await submitTermCommand();
    return;
  }
  const extraModifiers = T.extraModifiers || {};
  if (t && (extraModifiers.ctrl || extraModifiers.alt) && e.key && e.key.length === 1) {
    if (t.pty) {
      let data = extraModifiers.ctrl ? terminalControlCode(e.key) : e.key;
      e.preventDefault();
      if (data) { if (extraModifiers.alt) data = '\x1b' + data; queueTermInput(t.id, data); e.target.value = ''; T.drafts[t.id] = ''; }
      extraModifiers.ctrl = false; extraModifiers.alt = false; clearTerminalModifierButtons(); return;
    } else if (extraModifiers.ctrl) {
      const key = e.key.toLowerCase(), field = e.target;
      e.preventDefault();
      if (['a','e','c','u','k','w'].includes(key)) {
        const pos = field.selectionStart == null ? field.value.length : field.selectionStart;
        if (key === 'a') field.setSelectionRange(0, 0);
        else if (key === 'e') field.setSelectionRange(field.value.length, field.value.length);
        else if (key === 'c' || key === 'u') { if (key === 'c' && !field.value) addNote('This shell is running without a PTY. Use Stop to end the terminal session.'); field.value = ''; }
        else if (key === 'k') field.value = field.value.slice(0, pos);
        else if (key === 'w') field.value = field.value.slice(0, pos).replace(/\s*\S+$/, '') + field.value.slice(pos);
        T.drafts[t.id] = field.value; onTerminalInput({ target: field });
      }
      extraModifiers.ctrl = false; extraModifiers.alt = false; clearTerminalModifierButtons(); return;
    } else if (extraModifiers.alt) {
      // Pipe-mode has no terminal escape processing; let the normal character insert, but consume ALT.
      extraModifiers.ctrl = false; extraModifiers.alt = false; clearTerminalModifierButtons();
    }
  }
  if (ptyFallback) {
    const sequences = { ArrowUp: '\x1b[A', ArrowDown: '\x1b[B', ArrowRight: '\x1b[C', ArrowLeft: '\x1b[D', Home: '\x1b[H', End: '\x1b[F', Insert: '\x1b[2~', Delete: '\x1b[3~', PageUp: '\x1b[5~', PageDown: '\x1b[6~' };
    if (sequences[e.key]) { e.preventDefault(); queueTermInput(t.id, sequences[e.key]); return; }
    if (e.key === 'Backspace') { e.preventDefault(); queueTermInput(t.id, '\x7f'); if (e.target.value) { e.target.value = e.target.value.slice(0, -1); T.drafts[t.id] = e.target.value; } return; }
    if (e.key === 'Tab') { e.preventDefault(); queueTermInput(t.id, '\t'); return; }
    if (e.key === 'Escape') { e.preventDefault(); queueTermInput(t.id, '\x1b'); return; }
    if (e.ctrlKey || e.metaKey) {
      const key = e.key.toLowerCase(), controls = { a: '\x01', b: '\x02', c: '\x03', d: '\x04', e: '\x05', k: '\x0b', l: '\x0c', u: '\x15', w: '\x17' };
      if (controls[key]) {
        e.preventDefault();
        const clear = ['c', 'd', 'u'].includes(key);
        sendPtyControl(controls[key], clear);
        if (key === 'l') { T.text[t.id] = ''; drawTermOut(); }
        return;
      }
    }
    // Backspace and ordinary/IME text are delivered by the input event in their natural order.
    return;
  }
  if (e.key === 'ArrowUp' || e.key === 'ArrowDown') {
    if (T.hist.length) {
      T.hi = e.key === 'ArrowUp' ? Math.max(0, T.hi - 1) : Math.min(T.hist.length, T.hi + 1);
      e.target.value = T.hist[T.hi] || '';
      if (T.active) T.drafts[T.active] = e.target.value;
      renderTerminalInput();
    }
    e.preventDefault(); return;
  }
  if (e.key === 'Tab') {
    e.preventDefault();
    const a = e.target.selectionStart, b = e.target.selectionEnd;
    e.target.setRangeText('  ', a, b, 'end'); onTerminalInput({ target: e.target }); return;
  }
  if (e.key === 'Escape') { e.target.value = ''; onTerminalInput({ target: e.target }); e.preventDefault(); return; }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'l') {
    e.preventDefault(); T.text[T.active] = ''; drawTermOut(); return;
  }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'c') {
    e.preventDefault();
    if (e.target.value) { e.target.value = ''; onTerminalInput({ target: e.target }); }
    else addNote('This shell is running without a PTY. Use Stop to end the terminal session.');
  }
});
installTerminalExtraKeys();
$('termScreen').addEventListener('click', e => {
  if (e.target && e.target.closest && e.target.closest('a,button,select')) return;
  focusTerminalInput();
});
$('termPromptLine').addEventListener('click', focusTerminalInput);
(() => {
  const drag = $('termDrag'), work = $('termPanel'), app = $('app'); let on = false;
  drag.addEventListener('pointerdown', e => { on = true; document.body.classList.add('cs-dragging'); drag.setPointerCapture(e.pointerId); });
  drag.addEventListener('pointermove', e => { if (!on) return; const r = app.getBoundingClientRect(), sb = $('statusbar').offsetHeight; work.style.setProperty('--termh', Math.round(Math.min(Math.max(r.bottom - sb - e.clientY, 120), r.height * 0.6)) + 'px'); });
  drag.addEventListener('pointerup', () => { on = false; document.body.classList.remove('cs-dragging'); });
  drag.addEventListener('pointercancel', () => { on = false; document.body.classList.remove('cs-dragging'); });
})();

/* ---------- development workflow dashboard ---------- */
let WF_LAST_RENDER_SIGNATURE = null;
let WF_HAS_RUNNING_SESSIONS = false;
let WF_REFRESH_BUSY = false;
function renderWorkflow(data) {
  const sessions = (data && data.sessions) || [];
  WF_HAS_RUNNING_SESSIONS = sessions.some(s => !!s.running);
  // Status polling is frequent while a process is active. Avoid replacing identical chips,
  // which otherwise causes needless DOM allocation and layout work on every poll.
  let signature;
  try { signature = JSON.stringify(sessions); } catch { signature = null; }
  if (signature !== null && signature === WF_LAST_RENDER_SIGNATURE) return false;
  WF_LAST_RENDER_SIGNATURE = signature;
  const host = $('devWorkflow'); if (!host) return false;
  host.querySelectorAll('.wf-chip').forEach(n => n.remove());
  const summary = $('wfSummary');
  summary.textContent = sessions.length ? `${sessions.filter(s => s.running).length} running · ${sessions.length} session${sessions.length === 1 ? '' : 's'}` : 'No terminal sessions yet';
  for (const s of sessions.slice(0, 8)) {
    const chip = document.createElement('span'); chip.className = 'wf-chip'; chip.dataset.state = s.status || (s.running ? 'running' : 'stopped');
    const label = document.createElement('span'); label.textContent = (s.running ? '● ' : '○ ') + s.name + (s.signal ? ` · ${s.signal}` : s.exitCode != null ? ` · exit ${s.exitCode}` : ''); chip.appendChild(label);
    if (s.urls && s.urls.length) {
      for (const url of s.urls.slice(0, 2)) { const a = document.createElement('a'); a.href = url; a.target = '_blank'; a.rel = 'noopener noreferrer'; a.textContent = new URL(url).host; a.title = 'Open development server ' + url; a.addEventListener('click', e => e.stopPropagation()); chip.appendChild(a); }
    } else if (s.result) { const tag = document.createElement('span'); tag.textContent = s.result; chip.appendChild(tag); }
    chip.title = [s.name, s.cwd, s.result, ...(s.urls || [])].filter(Boolean).join('\n');
    chip.addEventListener('click', () => showTerminal(s.id)); host.insertBefore(chip, $('wfRefresh'));
  }
  return true;
}
async function refreshWorkflow() {
  if (!B.ok) { WF_HAS_RUNNING_SESSIONS = false; if ($('wfSummary')) $('wfSummary').textContent = 'Connect Agent Bridge to inspect workflow'; return null; }
  if (WF_REFRESH_BUSY) return null;
  WF_REFRESH_BUSY = true;
  try { return await bcall('/workflow/status').then(data => { renderWorkflow(data); return data; }); }
  catch (e) { if ($('wfSummary')) $('wfSummary').textContent = 'Workflow status unavailable'; return null; }
  finally { WF_REFRESH_BUSY = false; }
}
$('wfRefresh')?.addEventListener('click', refreshWorkflow);
/* Phase 3E: lightweight repair history. Hidden until at least one repair event exists; inherits active theme. */
const WF_HISTORY_KEY = 'my-agent-repair-history-v1';
function wfHistoryRead() { try { const a = JSON.parse(localStorage.getItem(WF_HISTORY_KEY) || '[]'); return Array.isArray(a) ? a.slice(0, 60) : []; } catch { return []; } }
function wfHistoryAdd(event) {
  const items = wfHistoryRead();
  items.unshift({ id: (crypto.randomUUID ? crypto.randomUUID() : String(Date.now()) + Math.random()), at: Date.now(), ...event });
  try { localStorage.setItem(WF_HISTORY_KEY, JSON.stringify(items.slice(0, 60))); } catch {}
  wfHistoryRender();
}
function wfHistoryRender() {
  const host = $('devWorkflow'); if (!host) return;
  let box = $('wfHistoryBox'); const items = wfHistoryRead();
  if (!items.length) { if (box) box.remove(); return; }
  if (!box) {
    box = document.createElement('details'); box.id = 'wfHistoryBox';
    box.style.cssText = 'flex-basis:100%;color:var(--muted);border-top:1px solid var(--line);padding:5px 0 2px;margin-top:2px';
    const summary = document.createElement('summary'); summary.textContent = 'Repair history'; summary.style.cssText = 'cursor:pointer;color:var(--ink);font-size:11px';
    const list = document.createElement('div'); list.id = 'wfHistoryItems'; list.style.cssText = 'display:grid;gap:5px;padding:6px 0';
    box.append(summary, list); host.appendChild(box);
  }
  const list = $('wfHistoryItems'); if (!list) return; list.replaceChildren();
  for (const item of items.slice(0, 8)) {
    const row = document.createElement('div'); row.style.cssText = 'display:flex;align-items:center;gap:8px;flex-wrap:wrap;font-size:11px';
    const text = document.createElement('span');
    const date = new Date(item.at || Date.now()).toLocaleString();
    text.textContent = `${date} · ${item.status || 'started'} · ${item.terminal || 'terminal'} · attempt ${item.attempt || 1}${item.detail ? ' · ' + item.detail : ''}`;
    row.appendChild(text);
    const restore = document.createElement('button'); restore.type = 'button'; restore.className = 'btn sm'; restore.textContent = 'Checkpoints'; restore.title = 'Open workspace checkpoints to compare or restore a saved version'; restore.addEventListener('click', () => openView('checkpoints')); row.appendChild(restore);
    list.appendChild(row);
  }
}

/* Phase 3F: workspace-scoped project memory; panel is opened on demand and uses theme tokens. */
let WF_MEMORY = [];
function wfMemoryRender() {
  const host = $('wfMemoryItems'); if (!host) return; host.replaceChildren();
  $('wfMemoryMeta').textContent = WF_MEMORY.length + ' saved note' + (WF_MEMORY.length === 1 ? '' : 's');
  if (!WF_MEMORY.length) { const p=document.createElement('div'); p.textContent='No project notes yet. Add durable decisions, commands, constraints, or known issues.'; p.style.color='var(--muted)'; host.appendChild(p); }
  WF_MEMORY.forEach((entry, i) => {
    const row=document.createElement('div'); row.style.cssText='display:grid;grid-template-columns:minmax(0,1fr) auto;gap:6px;align-items:start';
    const ta=document.createElement('textarea'); ta.value=entry.text; ta.rows=Math.min(5,Math.max(2,Math.ceil(entry.text.length/90))); ta.setAttribute('aria-label','Project memory note '+(i+1)); ta.style.cssText='width:100%;resize:vertical;background:var(--panel);color:var(--ink);border:1px solid var(--line);border-radius:6px;padding:7px;font:inherit'; ta.addEventListener('input',()=>{entry.text=ta.value;});
    const del=document.createElement('button'); del.className='btn sm'; del.type='button'; del.textContent='×'; del.title='Remove note'; del.addEventListener('click',()=>{WF_MEMORY.splice(i,1);wfMemoryRender();}); row.append(ta,del); host.appendChild(row);
  });
}
async function wfMemoryLoad() { if(!B.ok) { addErr('Connect Agent Bridge and open a workspace to use Project Memory.'); return; } try { const r=await bcall('/project-memory/get'); WF_MEMORY=r.entries||[]; wfMemoryRender(); $('wfMemoryPanel').hidden=false; } catch(e) { addErr('Could not load project memory: '+e.message); } }
$('wfMemoryBtn')?.addEventListener('click',()=>{ if($('wfMemoryPanel').hidden) wfMemoryLoad(); else $('wfMemoryPanel').hidden=true; });
$('wfMemoryClose')?.addEventListener('click',()=>{$('wfMemoryPanel').hidden=true;});
$('wfMemoryAdd')?.addEventListener('click',()=>{WF_MEMORY.push({id:(crypto.randomUUID?crypto.randomUUID():String(Date.now())),category:'note',text:'',updatedAt:Date.now()});wfMemoryRender();const a=$('wfMemoryItems').querySelector('textarea:last-of-type');if(a)a.focus();});
$('wfMemorySave')?.addEventListener('click',async()=>{if(!B.ok){addErr('Connect Agent Bridge first.');return;}try{const entries=WF_MEMORY.map(x=>({...x,text:String(x.text||'').trim()})).filter(x=>x.text);const r=await bcall('/project-memory/set',{entries});WF_MEMORY=entries;wfMemoryRender();addNote('Project memory saved ('+r.count+' notes).');}catch(e){addErr('Could not save project memory: '+e.message);}});
function wfContextNormalize(s) { return String(s||'').toLowerCase().replace(/```[\s\S]*?```/g,' ').replace(/[^\p{L}\p{N}]+/gu,' ').trim().replace(/\s+/g,' '); }
function wfContextTokens(s) { return new Set(wfContextNormalize(s).split(' ').filter(t=>t.length>2)); }
function wfShouldRetrieveContext(userRequest) {
  const q = String(userRequest || '').trim().toLowerCase().replace(/[’']/g, '').replace(/\s+/g, ' ');
  if (!q) return false;
  // Capability/status questions should get a direct answer, not an unsolicited source dump.
  if (/\b(did you see|can you see|do you see|are you able to see|can you access|do you have access to|is .*\b(workspace|project)\b .*\b(open|connected|available)\b|workspace (open|connected|available)|project (open|connected|available)|what do you see in my workspace)\b/.test(q)) return false;
  if (/^(hi|hello|hey|thanks|thank you|ok|okay|great|nice|got it|are you there|can you hear me)[.!? ]*$/.test(q)) return false;
  return true;
}
async function wfMemoryContext(userRequest='') {
  if(!B.ok || !wfShouldRetrieveContext(userRequest)) return '';
  try {
    const r=await bcall('/project-memory/get');
    const reqNorm=wfContextNormalize(userRequest), reqTokens=wfContextTokens(userRequest);
    const seen=new Set(), picked=[]; let budget=3200;
    for(const x of (r.entries||[])) {
      const raw=String(x.text||'').trim(); if(!raw) continue;
      const norm=wfContextNormalize(raw); if(!norm || seen.has(norm)) continue; seen.add(norm);
      // Avoid injecting a note that simply repeats the current user request.
      if(reqNorm && (norm===reqNorm || (norm.length>40 && reqNorm.includes(norm)))) continue;
      const tokens=wfContextTokens(raw); let overlap=0; for(const t of tokens) if(reqTokens.has(t)) overlap++;
      const text=raw.length>700?raw.slice(0,700)+'…[note trimmed]':raw;
      const cost=text.length+24; if(cost>budget) continue;
      picked.push({category:String(x.category||'note').slice(0,40),text,overlap}); budget-=cost;
    }
    // Relevant notes first; stable order for ties.
    picked.sort((a,b)=>b.overlap-a.overlap);
    if(!picked.length) return '';
    return 'Memory:\n'+picked.map(x=>'- ['+x.category+'] '+x.text).join('\n');
  } catch { return ''; }
}

/* Phase 3G: on-demand project understanding; keeps existing layout and theme tokens. */
let WF_PROJECT_SCAN = null;
function wfProjectScanRender(scan) {
  const host=$('wfProjectScanResults'); if(!host)return; host.replaceChildren();
  const add=(label,value)=>{const row=document.createElement('div');row.style.cssText='display:grid;grid-template-columns:minmax(110px,150px) minmax(0,1fr);gap:8px;padding:5px 0;border-bottom:1px solid var(--line)';const a=document.createElement('span');a.textContent=label;a.style.color='var(--muted)';const b=document.createElement('span');b.textContent=Array.isArray(value)?(value.join(', ')||'None detected'):String(value||'None detected');b.style.overflowWrap='anywhere';row.append(a,b);host.appendChild(row);};
  add('Project type',scan.projectType);add('Frameworks',scan.frameworks);add('Files scanned',scan.fileCount+(scan.truncated?' (limit reached)':''));add('Languages / extensions',Object.entries(scan.languageCounts||{}).sort((a,b)=>b[1]-a[1]).slice(0,12).map(([k,v])=>k+' ('+v+')'));add('Top-level folders',scan.topLevel);add('Entry point candidates',scan.entryCandidates);add('Manifest/config files',scan.manifests);add('Package scripts',Object.entries(scan.scripts||{}).map(([k,v])=>k+': '+v));add('Suggested commands', (scan.recommendedCommands||[]).map(x=>x.command+' — '+x.reason));
  (scan.notes||[]).forEach((n,i)=>{if(i===0){const p=document.createElement('p');p.textContent=n;p.style.color='var(--muted)';host.appendChild(p);}});
  $('wfProjectScanMeta').textContent='Scanned '+new Date(scan.scannedAt||Date.now()).toLocaleTimeString(); $('wfProjectDraft').disabled=false;
}
$('wfProjectScan')?.addEventListener('click',async()=>{if(!B.ok){addErr('Connect Agent Bridge and open a workspace first.');return;}const panel=$('wfProjectScanPanel');panel.hidden=false;$('wfProjectScanMeta').textContent='Scanning…';$('wfProjectScanResults').replaceChildren();$('wfProjectDraft').disabled=true;try{WF_PROJECT_SCAN=await bcall('/project/understand');wfProjectScanRender(WF_PROJECT_SCAN); }catch(e){$('wfProjectScanMeta').textContent='Scan failed';addErr('Project scan failed: '+e.message);}});
$('wfProjectScanClose')?.addEventListener('click',()=>{$('wfProjectScanPanel').hidden=true;});
$('wfProjectDraft')?.addEventListener('click',async()=>{if(!B.ok)return;try{const r=await bcall('/project/understand/draft-memory');const existing=WF_MEMORY.map(x=>({...x}));const seen=new Set(existing.map(x=>x.text.trim().toLowerCase()));for(const e of (r.proposedEntries||[])){if(!seen.has(e.text.trim().toLowerCase()))existing.push(e);}WF_MEMORY=existing.slice(0,80);wfMemoryRender();$('wfProjectScanPanel').hidden=true;addNote('Project memory draft prepared. Review the notes, then press Save to keep them.');}catch(e){addErr('Could not prepare project memory draft: '+e.message);}});

/* Workflow diagnostics are passive: terminal failures must never trigger an unsolicited agent prompt.
   Users can still ask the agent to diagnose or repair an issue explicitly. */
const WF_REFRESH_IDLE_MS = 30000;
const WF_REFRESH_ACTIVE_MS = 20000;
let WF_REFRESH_TIMER = null;
function stopWorkflowRefresh() {
  if (WF_REFRESH_TIMER !== null) { clearTimeout(WF_REFRESH_TIMER); WF_REFRESH_TIMER = null; }
}
function scheduleWorkflowRefresh(delay) {
  stopWorkflowRefresh();
  if (document.hidden) return;
  WF_REFRESH_TIMER = setTimeout(async () => {
    WF_REFRESH_TIMER = null;
    if (!document.hidden) await refreshWorkflow();
    scheduleWorkflowRefresh(WF_HAS_RUNNING_SESSIONS ? WF_REFRESH_ACTIVE_MS : WF_REFRESH_IDLE_MS);
  }, Math.max(0, delay));
  // Avoid leaving a live Node timer in the lightweight VM test harness; browser timers are numeric.
  if (WF_REFRESH_TIMER && typeof WF_REFRESH_TIMER.unref === 'function') WF_REFRESH_TIMER.unref();
}
function startWorkflowRefresh() { scheduleWorkflowRefresh(15000); }
startWorkflowRefresh();
document.addEventListener('visibilitychange', () => {
  if (document.hidden) stopWorkflowRefresh();
  else refreshWorkflow().finally(() => scheduleWorkflowRefresh(WF_HAS_RUNNING_SESSIONS ? WF_REFRESH_ACTIVE_MS : WF_REFRESH_IDLE_MS));
});
wfHistoryRender();

/* ================= sidebar: skills, extensions, connections ================= */
