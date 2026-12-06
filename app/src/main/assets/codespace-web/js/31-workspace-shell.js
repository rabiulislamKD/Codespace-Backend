
/* ================= persistent chat workspace: tab activity status + tab-context import =================
   Chat is always tab one; editor, browser and terminal are background tabs that keep running. This module
   (1) keeps each tab's activity dot current and (2) lets the one shared composer import the active tab's
   content into the message, with a review step. It adds no second chat and no new backend path. */
function wsOnBusy(busy) {
  if (!WS_SHELL) return;
  if (busy) { setTabState(null, 'run'); return; }
  wsParked = false;
  const st = ((($('maActivityPanel') || {}).dataset) || {}).status || '';
  const failed = /^(failed|error)$/i.test(st);
  setTabState(null, activeTab ? (failed ? 'err' : 'ok') : '');   // only flag the Chat tab if the person is elsewhere
}
if (WS_SHELL) (() => {
  /* ---- browser tab: loading / loaded / failed, from the status line the browser code already maintains ---- */
  const bs = $('bStreamStatus'), be = $('bErr');
  let bWasRun = false;
  const syncBrowser = () => {
    if (!tabs.some(t => t.id === 'preview')) { bWasRun = false; return; }
    const txt = (bs && bs.textContent) || '', err = ((be && be.textContent) || '').trim();
    const loading = /loading|connecting|navigating/i.test(txt);
    if (loading) { bWasRun = true; setTabState('preview', 'run'); return; }
    if (err) { bWasRun = false; if (activeTab !== 'preview') setTabState('preview', 'err'); else setTabState('preview', ''); return; }
    if (bWasRun) { bWasRun = false; setTabState('preview', activeTab === 'preview' ? '' : 'ok'); return; }
    if (wsStates.get('preview') === 'run') setTabState('preview', '');
  };
  try {
    const obs = new MutationObserver(syncBrowser);
    if (bs) obs.observe(bs, { childList: true, characterData: true, subtree: true });
    if (be) obs.observe(be, { childList: true, characterData: true, subtree: true });
  } catch {}
  const tt = $('bTabTitle');
  if (tt) { try { new MutationObserver(() => { const el = document.querySelector('#tabs .tab[data-tab-id="preview"]'); if (el) el.title = 'Browser · ' + (tt.textContent || '').trim(); }).observe(tt, { childList: true, characterData: true, subtree: true }); } catch {} }

  /* ---- terminal tab: busy while output is arriving, flagged when a session finishes or fails ---- */
  const seenExit = new Set();
  setInterval(() => {
    // The terminal process keeps running natively; only its UI activity badge needs polling.
    // Skip this DOM/state scan while the WebView is backgrounded and resume on the next tick.
    if (document.hidden || !tabs.some(t => t.id === 'term')) return;
    const recent = T.lastOut && Date.now() - T.lastOut < 3000 && T.list.some(x => !x.exited);
    let fail = false, done = false;
    for (const x of T.list) if (x.exited && !seenExit.has(x.id)) { if (activeTab === 'term') seenExit.add(x.id); else if (Number(x.code) > 0) fail = true; else done = true; }
    const cur = wsStates.get('term') || '';
    if (activeTab === 'term') { if (cur !== 'run' || !recent) setTabState('term', recent ? 'run' : ''); return; }
    if (recent) setTabState('term', 'run');
    else if (fail) setTabState('term', 'err');
    else if (done && cur !== 'err') setTabState('term', 'ok');
    else if (cur === 'run') setTabState('term', '');
  }, 1000);
})();

/* ---------- import the active tab into the message ---------- */
const WS_SENSITIVE_FILE = /(^|[\\/])(\.env(\..*)?|.*\.(pem|key|p12|pfx|jks|keystore|kdbx|ppk)|id_(rsa|dsa|ecdsa|ed25519)|credentials(\.json)?|secrets?\.(json|ya?ml|toml)|\.npmrc|\.netrc|\.pypirc|\.git-credentials)$/i;
const WS_SECRET_RULES = [
  [/-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----/g, '[REDACTED PRIVATE KEY]'],
  [/\b([A-Za-z0-9_.-]*(?:API[_-]?KEY|SECRET|TOKEN|PASSWORD|PASSWD|PWD|CREDENTIAL|PRIVATE[_-]?KEY|ACCESS[_-]?KEY)[A-Za-z0-9_.-]*)(\s*[=:]\s*)("[^"\n]{4,}"|'[^'\n]{4,}'|[^\s'",;]{4,})/gi, '$1$2[REDACTED]'],
  [/\bBearer\s+[A-Za-z0-9._~+\/-]{16,}=*/g, 'Bearer [REDACTED]'],
  [/\b(?:sk-[A-Za-z0-9_-]{16,}|gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|AKIA[0-9A-Z]{16}|AIza[0-9A-Za-z_-]{30,}|xox[baprs]-[A-Za-z0-9-]{10,}|eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,})\b/g, '[REDACTED]']
];
/* Masks anything that looks like a credential. Returns { text, count }. */
function wsRedactSecrets(text) {
  let n = 0, out = String(text == null ? '' : text);
  for (const [re, rep] of WS_SECRET_RULES) out = out.replace(re, (...m) => { n++; return rep.replace(/\$(\d)/g, (_, i) => m[Number(i)] || ''); });
  return { text: out, count: n };
}
function wsSafeUrl(raw) {
  try {
    const u = new URL(String(raw || ''));
    if (u.username || u.password) { u.username = ''; u.password = ''; }
    for (const k of [...u.searchParams.keys()]) if (/token|key|secret|auth|pass|session|sig|code|jwt|bearer/i.test(k)) u.searchParams.set(k, '[REDACTED]');
    if (/token|key|secret|auth|access_token|id_token/i.test(u.hash)) u.hash = '#[REDACTED]';
    return u.href;
  } catch { return String(raw || ''); }
}
function wsTerminalText() {
  const id = T.active, x = T.xterms.get(id);
  let sel = '';
  try { if (x && x.term && x.term.hasSelection()) sel = x.term.getSelection(); else { const s = window.getSelection && window.getSelection(); const box = $('termOut'); if (s && box && s.toString() && box.contains(s.anchorNode)) sel = s.toString(); } } catch {}
  if (sel.trim()) return { text: sel, picked: 'selected output' };
  let all = '';
  try {
    if (x && x.term) { const b = x.term.buffer.active, lines = []; for (let i = Math.max(0, b.length - 80); i < b.length; i++) { const l = b.getLine(i); if (l) lines.push(l.translateToString(true)); } all = lines.join('\n').replace(/\s+$/g, ''); }
    else all = (T.text[id] || '').split('\n').slice(-80).join('\n');
  } catch {}
  return { text: all, picked: 'last 80 lines (nothing selected)' };
}
/* Builds what would be attached for the current tab. Nothing is read from disk or the network here:
   it only uses what is already open in the tab, so existing file permissions are not bypassed. */
function wsBuildTabContext() {
  const t = tabs.find(x => x.id === activeTab) || null;
  if (!t) return null;
  const MAX = 24000;
  if (t.type === 'file') {
    const ta = $('edTa'), hasSel = ta && ta.dataset.path === t.path && ta.selectionStart !== ta.selectionEnd;
    if (WS_SENSITIVE_FILE.test(t.path)) return { name: t.path + ' (path only)', header: '[Open file: ' + t.path + ']', ext: '', text: '(The contents of this file are not included because it looks like it may hold credentials. Add the lines you need by hand.)', meta: 'Code editor · ' + t.path, warn: 'Sensitive file: contents not included.' };
    const lines = String(t.text || '');
    let body = lines, label = 'file', from = 0;
    if (hasSel) { body = ta.value.slice(ta.selectionStart, ta.selectionEnd); from = ta.value.slice(0, ta.selectionStart).split('\n').length; label = 'selection'; }
    const red = wsRedactSecrets(body.length > MAX ? body.slice(0, MAX) + '\n…[trimmed]' : body);
    const ext = (t.path.split('.').pop() || '').replace(/[^a-z0-9_-]/gi, '');
    const lineNote = hasSel ? ' lines ' + from + '–' + (from + body.split('\n').length - 1) : '';
    return { name: t.path.split('/').pop() + (hasSel ? ' (selection)' : ''), header: hasSel ? '[Editor selection from ' + t.path + lineNote + ']' : '[Open file: ' + t.path + ']', ext, text: red.text, meta: 'Code editor · ' + t.path + ' · ' + (hasSel ? 'selected code' : 'whole file'), warn: red.count ? red.count + ' possible secret(s) were masked.' : '' };
  }
  if (t.type === 'preview') {
    const url = wsSafeUrl(lastUrl || ($('bAddr') && $('bAddr').value) || ''), title = (($('bTabTitle') || {}).textContent || '').trim();
    if (!url) return { name: 'Browser (no page)', header: '[Browser tab]', ext: '', text: 'No page is open in the browser tab.', meta: 'Browser', warn: '' };
    return { name: 'Browser page', header: '[Current page in the CodeSpace browser]', ext: '', text: 'URL: ' + url + (title ? '\nTitle: ' + title : ''), meta: 'Browser · URL and title (to include selected page text, select it and use the paperclip in the browser bar)', warn: '', pageText: true };
  }
  if (t.type === 'term') {
    const o = wsTerminalText(), red = wsRedactSecrets(o.text.length > MAX ? o.text.slice(-MAX) : o.text);
    return { name: 'Terminal output', header: '[Terminal output]', ext: 'text', text: red.text, meta: 'Terminal · ' + o.picked, warn: red.count ? red.count + ' possible secret(s) were masked.' : '' };
  }
  if (t.type === 'table') {
    const rows = (t.rows || []).slice(0, 30).map(r => r.map(v => v == null ? '' : String(v)).join('\t')).join('\n');
    const red = wsRedactSecrets((t.columns || []).join('\t') + '\n' + rows);
    return { name: String(t.title || 'Table'), header: '[Result table: ' + (t.title || 'table') + ' (first ' + Math.min(30, (t.rows || []).length) + ' rows)]', ext: '', text: red.text, meta: 'Table · ' + (t.title || ''), warn: red.count ? red.count + ' possible secret(s) were masked.' : '' };
  }
  if (t.type === 'diff') {
    const red = wsRedactSecrets((($('diffBody') || {}).innerText || '').slice(0, MAX));
    return { name: String(t.title || 'Diff'), header: '[Diff: ' + (t.title || '') + ']', ext: 'diff', text: red.text, meta: 'Diff · ' + (t.title || ''), warn: red.count ? red.count + ' possible secret(s) were masked.' : '' };
  }
  return null;
}
let wsCtxDraft = null;
function wsImportTabContext() {
  const dlg = $('ctxReviewDlg'); if (!dlg || typeof dlg.showModal !== 'function') return;
  const ctx = wsBuildTabContext();
  if (!ctx) { if (typeof addNote === 'function') addNote('Open a tab first, then add its content to the message.'); return; }
  wsCtxDraft = ctx;
  $('ctxReviewMeta').textContent = ctx.meta + ' · review and edit before it is attached.';
  $('ctxReviewText').value = ctx.text;
  const warn = $('ctxReviewWarn'); warn.textContent = ctx.warn || ''; warn.hidden = !ctx.warn;
  $('ctxReviewAdd').disabled = !ctx.text.trim();
  if (!dlg.open) dlg.showModal();
  $('ctxReviewText').focus();
}
(() => {
  const dlg = $('ctxReviewDlg'); if (!dlg) return;
  const btn = $('ctxImportBtn'); if (btn) btn.onclick = wsImportTabContext;
  $('ctxReviewText').addEventListener('input', () => { $('ctxReviewAdd').disabled = !$('ctxReviewText').value.trim(); });
  $('ctxReviewCancel').onclick = () => { wsCtxDraft = null; dlg.close(); };
  dlg.addEventListener('cancel', () => { wsCtxDraft = null; });
  $('ctxReviewAdd').onclick = () => {
    const c = wsCtxDraft, edited = $('ctxReviewText').value;
    if (!c || !edited.trim()) return;
    if (pendingTextFiles.length >= 8) { addErr('You can attach up to 8 text files.'); return; }
    // The reviewed (and possibly edited) text is masked once more so a pasted credential cannot slip through.
    const final = wsRedactSecrets(edited);
    pendingTextFiles.push({ name: c.name, header: c.header, ext: c.ext, content: final.text });
    renderAttachTray(); wsCtxDraft = null; dlg.close();
    $('input').focus();
  };
})();
/* Start in the Chat workspace with the tab strip drawn. */
if (WS_SHELL) { renderTabs(); wsApplyMode(wsKind()); }
