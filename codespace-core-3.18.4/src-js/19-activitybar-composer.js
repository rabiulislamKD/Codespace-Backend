let curView = 'explorer';
function onViewOpen(v) {
  if (v === 'explorer') refreshExplorer();
  if (v === 'sessions') renderSessions();
  if (v === 'git') { gitRefresh(); if (typeof scheduleGitRefresh === 'function') scheduleGitRefresh(12000); }
  if (v === 'checkpoints') { $('cpAuto').checked = S.autoCheckpoint !== false; renderCheckpoints(); refreshCheckpoints(); }
  if (v === 'codebase') refreshCodeIndexStatus();
  if (v === 'log') renderActivity();
  if (v === 'models') renderProviders();
  if (v === 'skills') { renderSkills(); if (B.ok) refreshSkills().then(renderSkills).catch(() => {}); }
  if (v === 'ext') { extTries = 0; refreshExtUI(); }
  if (v === 'tools') renderTools();
  if (v === 'conn') refreshConnUI();
}
function showView(v) {
  const app = $('app');
  if (curView === v && !app.classList.contains('nosidebar')) app.classList.add('nosidebar'); else { app.classList.remove('nosidebar'); curView = v; }
  const open = !app.classList.contains('nosidebar');
  document.querySelectorAll('.abtn[data-view]').forEach(b => b.classList.toggle('on', open && b.dataset.view === curView));
  document.querySelectorAll('.view').forEach(x => x.classList.toggle('on', x.dataset.view === curView));
  if (open) onViewOpen(curView);
  if (typeof syncDockState === 'function') syncDockState();
}
/* Adds a visible close control to every mounted sidebar view. The button uses
   showView(), so its behavior is identical to tapping the active activity-bar item. */
function installPanelCloseButtons() {
  const names = { explorer: 'Workspace', git: 'Source control', checkpoints: 'Checkpoints', codebase: 'Codebase', log: 'Activity', sessions: 'Sessions', models: 'Providers', skills: 'Skills', ext: 'Extensions', tools: 'Installed Tools', conn: 'Connections' };
  document.querySelectorAll('#side .view > .vh').forEach(head => {
    const view = head.closest('.view');
    const key = view && view.dataset.view;
    if (!key || head.querySelector('.view-close')) return;
    const close = document.createElement('button');
    close.type = 'button'; close.className = 'btn sm view-close'; close.textContent = '×';
    close.title = 'Close ' + (names[key] || 'panel');
    close.setAttribute('aria-label', close.title);
    close.addEventListener('click', () => { if (curView === key && !$('app').classList.contains('nosidebar')) showView(key); });
    head.appendChild(close);
  });
}
/* Highlights the footer and workspace-dock shortcuts. Tapping an active item
   again closes its panel through the same showView() toggle. */
function syncDockState() {
  const dockOpen = !$('app').classList.contains('nosidebar');
  const statusPanels = { sbWorkspace: 'explorer', sbProvider: 'models', sbExtensions: 'ext', sbTools: 'tools', sbConnections: 'conn' };
  Object.entries(statusPanels).forEach(([id, view]) => {
    const button = $(id); if (!button) return;
    const on = dockOpen && curView === view;
    button.classList.toggle('on', on); button.setAttribute('aria-pressed', String(on));
  });
  document.querySelectorAll('#chatToolDock [data-tool]').forEach(b => {
    let on = false;
    if (b.dataset.tool === 'folder') {
      const hasRoot = (B.ok && B.info && B.info.root) || (!B.ok && typeof dirHandle !== 'undefined' && dirHandle);
      if (hasRoot) on = dockOpen && curView === 'explorer';
      b.title = hasRoot ? 'Show workspace files' : 'Open workspace folder';
      b.setAttribute('aria-label', b.title);
      b.classList.toggle('on', !!on);
      return;
    }
    if (['models', 'ext', 'conn', 'tools', 'skills'].includes(b.dataset.tool)) on = dockOpen && curView === b.dataset.tool;
    else if (b.dataset.tool === 'browser') on = tabs.some(t => t.id === 'preview') && activeTab === 'preview';
    b.classList.toggle('on', on);
  });
}
document.querySelectorAll('.abtn[data-view]').forEach(b => { b.onclick = () => showView(b.dataset.view); });
installPanelCloseButtons();
if ($('sbWorkspace')) $('sbWorkspace').onclick = () => {
  const hasWorkspace = !!((B.ok && B.info && B.info.root) || (!B.ok && typeof dirHandle !== 'undefined' && dirHandle));
  if (hasWorkspace) showView('explorer'); else openFolder();
};
if ($('sbProvider')) $('sbProvider').onclick = () => showView('models');
if ($('sbExtensions')) $('sbExtensions').onclick = () => showView('ext');
if ($('sbTools')) $('sbTools').onclick = () => showView('tools');
if ($('sbConnections')) $('sbConnections').onclick = () => showView('conn');
syncDockState();

// Compact Android workspace dock: keep every shortcut bound to an existing app action.
document.querySelectorAll('#chatToolDock [data-tool]').forEach(button => {
  button.addEventListener('click', () => {
    const action = button.dataset.tool;
    if (action === 'folder') {
      // Once a folder is open this shortcut shows the files instead of asking again;
      // the Explorer header now has its own "Open folder…" button to switch folders.
      if ((B.ok && B.info && B.info.root) || (!B.ok && dirHandle)) showView('explorer');
      else openFolder();
      return;
    }
    if (['models', 'ext', 'conn', 'tools', 'skills'].includes(action)) { showView(action); return; }
    if (action === 'browser') {
      // Toggle: a second tap closes/hides the browser, otherwise open it.
      if (tabs.some(t => t.id === 'preview') && activeTab === 'preview') {
        setBrowserFullscreen(false);
        closeTab('preview');
      } else {
        showPanel(true);
      }
      syncDockState();
    }
  });
});
$('cpCreate').onclick = createCheckpoint; $('cpRefresh').onclick = refreshCheckpoints;
$('codeIndexBuild').onclick = rebuildCodeIndex; $('codeIndexRefresh').onclick = refreshCodeIndexStatus; $('codeSearchBtn').onclick = searchCodeIndex; $('codeMapBtn').onclick = showCodeProjectMap;
$('codeQuery').addEventListener('keydown', e => { if (e.key === 'Enter') { e.preventDefault(); searchCodeIndex(); } });
$('cpAuto').onchange = () => { S.autoCheckpoint = $('cpAuto').checked; S.updated = Date.now(); saveLocal(); if (B.ok) pushConfig(); cpSay('Automatic checkpointing ' + (S.autoCheckpoint ? 'enabled.' : 'disabled.') ); };
const autoSize = () => { const t = $('input'); t.style.height = 'auto'; t.style.height = Math.min(t.scrollHeight, 200) + 'px'; };
const pendingFilePaths = [], pendingImages = [], pendingTextFiles = [], pendingElements = []; let pendingSelection = '';
function renderAttachTray() {
  const box = $('attachTray'); box.innerHTML = '';
  const entries = [ ...pendingFilePaths.map((path, i) => ({ kind: 'file', label: '@' + path, remove: () => pendingFilePaths.splice(i, 1) })), ...pendingImages.map((im, i) => ({ kind: 'image', label: im.name, remove: () => pendingImages.splice(i, 1) })), ...pendingTextFiles.map((f, i) => ({ kind: 'text', label: 'File: ' + f.name, remove: () => pendingTextFiles.splice(i, 1) })), ...pendingElements.map((el, i) => ({ kind: 'element', label: el.kind === 'selection' ? 'Page text · ' + String(el.text || '').slice(0, 28) : '🌐 ' + (el.label || el.tag || 'element'), remove: () => pendingElements.splice(i, 1) })), ...(pendingSelection ? [{ kind: 'selection', label: 'Editor selection (' + pendingSelection.length + ' chars)', remove: () => { pendingSelection = ''; } }] : []) ];
  box.hidden = !entries.length; entries.forEach((x, i) => { const chip = document.createElement('span'); chip.className = 'attachchip'; const label = document.createElement('span'); label.textContent = x.label; const rm = document.createElement('button'); rm.type = 'button'; rm.textContent = '×'; rm.title = 'Remove attachment'; rm.onclick = () => { x.remove(); renderAttachTray(); }; chip.append(label, rm); box.appendChild(chip); });
  csUpdatePrimaryButton();
}
async function addFilesToComposer(files) {
  for (const file of [...(files || [])]) {
    if (file.type && file.type.startsWith('image/')) {
      if (pendingImages.length >= 4) { addErr('You can attach up to 4 images per message.'); break; }
      if (file.size > 12 * 1024 * 1024) { addErr(file.name + ' is larger than 12 MB.'); continue; }
      if (!P().vision) { addErr('The active model is not marked as vision-capable. Select a vision model in Models before attaching images.'); continue; }
      try {
        let dataUrl;
        if (typeof createImageBitmap === 'function') {
          const bmp = await createImageBitmap(file), max = 1600, scale = Math.min(1, max / Math.max(bmp.width, bmp.height));
          const canvas = document.createElement('canvas'); canvas.width = Math.max(1, Math.round(bmp.width * scale)); canvas.height = Math.max(1, Math.round(bmp.height * scale));
          const ctx = canvas.getContext('2d'); ctx.drawImage(bmp, 0, 0, canvas.width, canvas.height); bmp.close();
          dataUrl = canvas.toDataURL(file.type === 'image/png' ? 'image/png' : 'image/jpeg', 0.82);
        } else dataUrl = await new Promise((resolve, reject) => { const r = new FileReader(); r.onload = () => resolve(r.result); r.onerror = reject; r.readAsDataURL(file); });
        pendingImages.push({ name: file.name || 'image', dataUrl });
      } catch (e) { addErr('Could not attach ' + file.name + ': ' + e.message); }
    } else {
      if (pendingTextFiles.length >= 8) { addErr('You can attach up to 8 text files.'); break; }
      if (file.size > 1024 * 1024) { addErr(file.name + ' exceeds the 1 MB text attachment limit. Use @ to attach a project file excerpt instead.'); continue; }
      const ext = (file.name.split('.').pop() || '').toLowerCase();
      if (!/^(txt|md|json|js|mjs|cjs|ts|tsx|jsx|py|php|html?|css|xml|ya?ml|sql|java|kt|dart|go|rs|sh|bat|ps1|log|csv|toml|ini|env|gitignore|dockerfile)$/i.test(ext) && !/^(readme|license|makefile|dockerfile)$/i.test(file.name)) { addErr(file.name + ' is not a supported text attachment.'); continue; }
      try { pendingTextFiles.push({ name: file.name, content: await file.text() }); } catch (e) { addErr('Could not read ' + file.name + ': ' + e.message); }
    }
  }
  renderAttachTray();
}

/* Phase 3J: request-aware code retrieval. Heuristic import discovery and focused excerpts; no UI changes. */
function wfExtractImports(source) {
  const out = new Set(), text = String(source || '').slice(0, 180000);
  const patterns = [/(?:import|export)\s+(?:[^'";]*?\s+from\s*)?['"]([^'"]+)['"]/g, /require\s*\(\s*['"]([^'"]+)['"]\s*\)/g, /(?:include|require_once|include_once)\s*\(?\s*['"]([^'"]+)['"]/g];
  for (const re of patterns) { let m; while ((m = re.exec(text)) && out.size < 30) { const spec=String(m[1]||'').trim(); if (spec && (spec.startsWith('.') || spec.startsWith('@/') || spec.startsWith('~/'))) out.add(spec); } }
  return [...out];
}
function wfFocusedExcerpt(source, query, maxChars) {
  const text=String(source||''); if(text.length<=maxChars) return text;
  const lines=text.split(/\r?\n/), terms=[...wfContextTokens(query)].filter(t=>t.length>2).slice(0,18), hits=[];
  for(let i=0;i<lines.length;i++){const low=lines[i].toLowerCase();let score=0;for(const t of terms)if(low.includes(t))score++;if(score)hits.push({i,score});}
  if(!hits.length) return text.slice(0,Math.max(0,maxChars-40))+'\n…[focused excerpt truncated; no keyword match in prefix]';
  hits.sort((a,b)=>b.score-a.score || a.i-b.i);
  const windows=[]; let used=0;
  for(const hit of hits){let a=Math.max(0,hit.i-5),b=Math.min(lines.length,hit.i+9); if(windows.some(w=>a<=w.b+2&&b>=w.a-2))continue; const chunk=lines.slice(a,b).join('\n'); if(used+chunk.length>maxChars)continue; windows.push({a,b,chunk,score:hit.score});used+=chunk.length+30;if(used>=maxChars*0.8)break;}
  windows.sort((a,b)=>a.a-b.a);
  if(!windows.length) return text.slice(0,Math.max(0,maxChars-35))+'\n…[excerpt truncated]';
  return windows.map(w=>'[… lines '+(w.a+1)+'–'+w.b+' …]\n'+w.chunk).join('\n…\n').slice(0,maxChars);
}
function wfPathBase(spec) { return String(spec||'').replace(/\\/g,'/').split('/').filter(Boolean).pop().replace(/\.(?:js|jsx|ts|tsx|mjs|cjs|py|php|java|kt|go|rs|vue|svelte)$/i,'').toLowerCase(); }
async function wfSmartContext(userRequest) {
  if (!B.ok || !userRequest || userRequest.trim().length < 4 || !wfShouldRetrieveContext(userRequest)) return '';
  try {
    const query=userRequest.replace(/```[\s\S]*?```/g,' ').replace(/https?:\/\/\S+/g,' ').replace(/[^\p{L}\p{N}_$./ -]/gu,' ').replace(/\s+/g,' ').trim().slice(0,220);
    if(query.length<4)return '';
    const found=await bcall('/index/search',{query,limit:20});
    const results=found.results||[]; if(!results.length)return '';
    const queryTokens=wfContextTokens(query), byPath=new Map();
    function addHit(hit, extra=0, reason='search'){
      const p=String(hit.path||'').replace(/\\/g,'/');
      if(!p || p.split('/').some(part=>/^(node_modules|vendor|dist|build|coverage|\.git|\.agent)$/i.test(part)))return;
      if(/(^|\/)(\.env(?:\..*)?|.*(?:secret|credential|private.?key|id_rsa).*)$/i.test(p))return;
      const pathTokens=wfContextTokens(p);let overlap=0;for(const t of pathTokens)if(queryTokens.has(t))overlap++;
      const score=(Number(hit.score)||0)+overlap*2+extra, prev=byPath.get(p);
      if(!prev||score>prev.score)byPath.set(p,{path:p,score,reason});
    }
    results.forEach(h=>addHit(h));
    // Read a small seed set, then use relative imports to discover likely dependency files.
    const seeds=[...byPath.values()].sort((a,b)=>b.score-a.score).slice(0,5), seedContents=[];
    for(const seed of seeds){try{const r=await bcall('/fs/read',{path:seed.path});const content=String(r.content||'');if(content)seedContents.push({path:seed.path,content});}catch{}}
    const importSpecs=[...new Set(seedContents.flatMap(x=>wfExtractImports(x.content)))].slice(0,12);
    for(const spec of importSpecs){
      const base=wfPathBase(spec);if(!base||base.length<2)continue;
      try{const dep=await bcall('/index/search',{query:base,limit:5});for(const h of(dep.results||[])){const hp=String(h.path||'').replace(/\\/g,'/');const name=wfPathBase(hp.split('/').pop());const exact=name===base;addHit(h,exact?7:0,'import '+spec);}}catch{}
    }
    // Phase 3K: use the existing relationship index to find files that depend on, or are imported by, seed files.
    const relationNotes=[];
    for(const seed of seeds.slice(0,4)){
      try{
        const rel=await bcall('/index/related',{path:seed.path});
        for(const item of (rel.importedBy||[]).slice(0,8)){
          if(item.path){addHit({path:item.path,score:0},4,'depends on '+seed.path);relationNotes.push(item.path+' imports '+seed.path);}
        }
        for(const item of (rel.imports||[]).slice(0,8)){
          if(item.path){addHit({path:item.path,score:0},2,'dependency of '+seed.path);}
        }
      }catch{}
    }
    // If the request mentions likely identifiers, use indexed symbol references to expose possible change impact.
    const identifiers=[...new Set(query.match(/\b[A-Za-z_$][\w$]{2,}\b/g)||[])].filter(x=>!['please','change','update','modify','fix','file','function','class','method','project','this','that','with','from'].includes(x.toLowerCase())).slice(0,4);
    for(const symbol of identifiers){
      try{const refs=await bcall('/index/references',{symbol,limit:18});for(const ref of(refs.references||[])){if(ref.path)addHit({path:ref.path,score:0},ref.definition?4:2,'symbol '+symbol);}}catch{}
    }
    const chosen=[...byPath.values()].sort((a,b)=>b.score-a.score).slice(0,14), blocks=[], fingerprints=new Set();let budget=6500;
    for(const item of chosen){
      if(budget<=0||blocks.length>=5)break;
      try{
        const cached=seedContents.find(x=>x.path===item.path);const r=cached?{content:cached.content}:await bcall('/fs/read',{path:item.path});let content=String(r.content||'');
        if(!content||/(?:api[_-]?key|client[_-]?secret|password|access[_-]?token)\s*[:=]\s*['"`][^'"`\r\n]{8,}/i.test(content))continue;
        const fingerprint=wfContextNormalize(content.slice(0,6000)).slice(0,1200);if(!fingerprint||fingerprints.has(fingerprint))continue;fingerprints.add(fingerprint);
        const cap=Math.min(item.reason.startsWith('import ')?900:1700,budget);content=wfFocusedExcerpt(content,query,cap);
        const block='['+item.path+(item.reason.startsWith('import ')?' · '+item.reason:'')+']\n```\n'+content+'\n```';
        blocks.push(block);budget-=content.length+item.path.length+60;
      }catch{}
    }
    if(!blocks.length)return '';
    return 'Files:\n'+(relationNotes.length?'Related: '+[...new Set(relationNotes)].slice(0,8).join('; ')+'\n':'')+blocks.join('\n\n');
  }catch(e){console.warn('Smart context unavailable:',e);return '';}
}

/* The model currently chosen for OpenCode CLI. In OpenCode mode the selector holds opencode::...
   values; fall back to the configured OpenCode model. The native /opencode/run uses the model in
   OpenCode's own auth config when this is empty. */
function currentOpenCodeModel() {
  try {
    const q = $('provQuick');
    if (q && q.value && q.value.startsWith('opencode::')) return q.value.slice('opencode::'.length);
  } catch {}
  return (openCodeModelsCache && openCodeModelsCache.configured) || '';
}

/* v43: Android-local OpenCode execution calls the native adapter DIRECTLY (never bcall), so a
   remote bridge URL can never redirect an Android-folder run to the remote agent-server, which
   has no Android folder. Falls back to bcall only if the native adapter is somehow absent. */
function ocLocalCall(pathname, body) {
  try {
    if (typeof csNativeCall === 'function' && window.CodeSpaceNative &&
        typeof window.CodeSpaceNative.localApiCall === 'function') {
      return csNativeCall(pathname, body, undefined);
    }
  } catch (e) { /* fall through to bcall */ }
  return bcall(pathname, body);
}

/* v44 execution-lifecycle diagnostics. Prefix `[OPENCODE_EXEC_V44]`, mirrored to the native
   /diag/log endpoint so a physical-device capture of /sdcard/Download/codespace-diagnostics.txt
   shows the REAL lifecycle (request id, route, workspace, state, exit code). Never logs prompts,
   API keys or authorization headers. */
function ocExecLog(event, data) {
  let line;
  try { line = '[OPENCODE_EXEC_V44] ' + event + (data === undefined ? '' : ' ' + JSON.stringify(data)); }
  catch (e) { line = '[OPENCODE_EXEC_V44] ' + event; }
  // Defense in depth: never persist a credential, even if a CLI error message echoes one back.
  line = line.replace(/oc_sk_[A-Za-z0-9_]+/g, 'oc_sk_***')
             .replace(/ghp_[A-Za-z0-9]+/g, 'ghp_***')
             .replace(/github_pat_[A-Za-z0-9_]+/g, 'github_pat_***')
             .replace(/sk-[A-Za-z0-9_-]{12,}/g, 'sk-***')
             .replace(/Bearer\s+[A-Za-z0-9._~+\/-]+/gi, 'Bearer ***')
             .replace(/x-access-token:[^\s@]+/gi, 'x-access-token:***');
  try { console.log(line); } catch (e) {}
  try {
    if (typeof csNativeCall === 'function' && window.CodeSpaceNative &&
        typeof window.CodeSpaceNative.localApiCall === 'function') {
      csNativeCall('/diag/log', { msg: line }).catch(() => {});
    }
  } catch (e) {}
  return line;
}

/* Classify known OpenCode free models. Most current free IDs end in "-free"; Big Pickle is a
   confirmed current free-catalog exception without that suffix. Free status does not guarantee
   unlimited usage or available provider quota. */
function isFreeOpenCodeModel(id) {
  const model = String(id || '').trim().toLowerCase();
  // OpenCode's temporary free catalog includes Big Pickle, whose id has no -free suffix.
  return /-free$/.test(model) || model === 'opencode/big-pickle';
}

/* v46: normalize an OpenCode structured error event (stdout JSONL) into a stable shape so the
   lifecycle can report it without ever rendering provider error JSON as an assistant answer.
   Confirmed shape: {"type":"error","error":{type,message,status,retryAfterMs,"response":{"body":…}}} */
function normalizeProviderError(ev, part) {
  const p = (part && typeof part === 'object') ? part : {};
  const e = (ev && ev.error && typeof ev.error === 'object') ? ev.error
    : (p.error && typeof p.error === 'object') ? p.error : {};
  const bodySrc = (e.response && typeof e.response === 'object' && e.response.body != null) ? e.response.body
    : (e.body != null) ? e.body : (ev && ev.body != null) ? ev.body : '';
  let body = ''; try { body = typeof bodySrc === 'string' ? bodySrc : JSON.stringify(bodySrc); } catch { body = String(bodySrc || ''); }
  const statusRaw = (e.status != null) ? e.status : (ev && ev.status != null) ? ev.status : (p.status != null) ? p.status : null;
  const statusNum = Number(statusRaw);
  const retryRaw = (e.retryAfterMs != null) ? e.retryAfterMs : (ev && ev.retryAfterMs != null) ? ev.retryAfterMs : null;
  const retryNum = Number(retryRaw);
  return {
    type: String(e.type || (ev && ev.errorType) || (ev && ev.type === 'error' ? 'error' : '') || p.type || 'error').slice(0, 120),
    message: String(e.message || (ev && ev.message) || p.message || 'The OpenCode provider returned an error.').slice(0, 2000),
    status: statusRaw == null ? null : (Number.isFinite(statusNum) ? statusNum : String(statusRaw).slice(0, 40)),
    retryAfterMs: (retryRaw != null && Number.isFinite(retryNum) && retryNum > 0) ? retryNum : null,
    body: body.slice(0, 2000)
  };
}

/* Adaptive native-run polling avoids repeatedly crossing the WebView/native bridge while
   OpenCode is waiting on a provider. Keep the existing 350ms cadence while active; back off only
   during silence, where another read cannot make text appear sooner. */
function openCodePollDelayMs(silenceMs) {
  const idle = Math.max(0, Number(silenceMs) || 0);
  if (idle < 2000) return 350;
  if (idle < 10000) return 500;
  if (idle < 30000) return 800;
  return 1200;
}

/* Genuine Android-local OpenCode CLI execution: poll NDJSON output from the native bridge and
   turn it into the same progress/live/done events the remote SSE path produces. Never falls back
   to an AI API — the real CLI binary output drives the result. */
async function runOpenCodeAndroidLocalOnce(text, sess) {
  const reqId = 'req_' + Date.now().toString(36) + Math.random().toString(36).slice(2, 8);
  const startedAt = Date.now();
  const started = await ocLocalCall('/opencode/run', {
    prompt: text, sessionId: sess.openCodeSessionId || '', autoApprove: !!S.openCodeAutoApprove, title: sess.title,
    model: currentOpenCodeModel(),
    thinkLevel: (typeof S !== 'undefined' && S.thinkLevel) ? S.thinkLevel : 'off'
  });
  if (!started || started.ok === false) {
    const err = (started && started.error) || 'Could not start OpenCode CLI on this device.';
    ocExecLog('launch-failed', { reqId, error: err, needsInstall: !!(started && started.needsInstall) });
    if (started && started.needsInstall) {
      addErr(err + ' Open Settings → OpenCode CLI to install/set up the CLI (Termux or a bundled Android-compatible binary). OpenCode CLI will NOT be silently switched to OpenCode Zen.');
    } else addErr('OpenCode CLI failed: ' + err);
    return null;
  }
  // runId is CodeSpace's stable polling/cancellation handle. session is the real OpenCode
  // ses_* id (empty for new sessions until the CLI emits it in JSONL). Never interchange them.
  const runHandle = String(started.runId || started.sessionId || '');
  if (!runHandle) throw new Error('OpenCode CLI started without a run handle.');
  let session = String(started.sessionId || '').trim();
  if (session) sess.openCodeSessionId = session;
  if (started.mirrored) feedPush && feedPush('Android folder mirrored to a local workspace; changes will sync back after the run.');
  // Parse OpenCode NDJSON events from the growing output file.
  const messageParts = new Map(); const order = []; const seen = new Set(); let plain = '';
  // v50: retain event-to-feed identity so step/tool lifecycle events update one row instead of
  // producing duplicate generic messages. These are observable CLI actions, not private reasoning.
  const activeToolRows = new Map(); let activeStepRow = 0; let lastStepStartedAt = 0;
  const closeProgressRow = status => { if (maFeed && maFeed.progId) { feedEnd(maFeed.progId, status || 'ok'); maFeed.progId = 0; } };
  const closeLiveTextRow = status => { if (maFeed && maFeed.liveRowId) { feedEnd(maFeed.liveRowId, status || 'ok'); maFeed.liveRowId = 0; } };
  const shortLabel = (value, max) => { const v = String(value == null ? '' : value).replace(/\s+/g, ' ').trim(); return v.length > max ? v.slice(0, max - 1) + '…' : v; };
  const openCodeToolLabel = (name, input) => {
    const n = String(name || 'tool').toLowerCase().replace(/[^a-z0-9_.-]/g, '');
    const a = input && typeof input === 'object' ? input : {};
    const path = shortLabel(a.filePath || a.path || a.file || '', 64);
    if (/^(read|read_file|readfile)$/.test(n)) return 'Reading ' + (path || 'a file');
    if (/^(edit|edit_file|write|write_file|multiedit)$/.test(n)) return 'Editing ' + (path || 'project files');
    if (/^(bash|shell|run_command|terminal)$/.test(n)) return 'Running ' + shortLabel(a.command || a.description || 'a terminal command', 72);
    if (/search/.test(n)) return 'Searching ' + shortLabel(a.query || a.pattern || 'the project', 64);
    if (/^(todowrite|todo_write|update_plan)$/.test(n)) return 'Updating the task plan';
    if (/^(todoread|todo_read)$/.test(n)) return 'Reviewing the task plan';
    return 'Using ' + shortLabel(name || 'tool', 56);
  };
  const applyOpenCodeTodoPlan = (input) => {
    const raw = Array.isArray(input) ? input : (input && (input.todos || input.steps || input.items));
    // An explicit empty list means the native todo/plan was cleared. Do not leave a stale plan
    // visible. Missing/non-array payloads are ignored rather than interpreted as a clear.
    if (!Array.isArray(raw) || raw.length > 30 || typeof cur !== 'function') return false;
    const plan = raw.map(item => {
      const title = String(item && (item.content || item.title || item.text || item.description) || '').trim().slice(0, 240);
      const rawStatus = String(item && (item.status || item.state) || 'pending').toLowerCase().replace(/[\s-]+/g, '_');
      const status = /^(done|complete|completed)$/.test(rawStatus) ? 'completed' : /^(in_progress|doing|active)$/.test(rawStatus) ? 'in_progress' : /^(blocked|error)$/.test(rawStatus) ? 'blocked' : /^(cancelled|canceled|abandoned|skipped)$/.test(rawStatus) ? 'cancelled' : 'pending';
      return title ? { title, status } : null;
    }).filter(Boolean);
    const current = cur(); if (!current) return false;
    current.plan = plan;
    current.planExpanded = plan.length > 0;
    current.planCompletedForTurn = plan.length > 0 && plan.every(x => x.status === 'completed');
    current.updated = Date.now();
    if (typeof renderPlanPanel === 'function') renderPlanPanel();
    if (typeof persistSession === 'function') persistSession();
    return true;
  };
  // v46: terminal provider errors from the CLI's stdout JSONL are captured SEPARATELY from assistant
  // text so provider error JSON is never rendered as an AI answer.
  let providerError = null;
  const onLine = line => {
    line = String(line || '').trim(); if (!line) return;
    let ev; try { ev = JSON.parse(line); } catch { plain = (plain + line + '\n').slice(-40000); return; }
    if (typeof ev.sessionID === 'string' && /^ses_[A-Za-z0-9_-]{4,200}$/.test(ev.sessionID)) session = ev.sessionID;
    const part = ev.part || {};
    if (typeof part.sessionID === 'string' && /^ses_[A-Za-z0-9_-]{4,200}$/.test(part.sessionID)) session = part.sessionID;
    if (session) sess.openCodeSessionId = session;
    const typ = String(ev.type || ev.event || ''), ptyp = String(part.type || '');
    // v48: OpenCode emits retry lifecycle events that may include the original provider error
    // object. They are NOT terminal errors: OpenCode has scheduled its own retry (for example,
    // after retryAfterMs). Do not mark the run failed or cancel the CLI; keep polling for the
    // retry result. A later `type:error` event remains terminal and is handled below.
    if (typ === 'retry') {
      const retryError = (ev.error && typeof ev.error === 'object') ? ev.error : {};
      const retryAt = Number(ev.nextRetryAt);
      const retryAfterMs = Number(ev.retryAfterMs != null ? ev.retryAfterMs : retryError.retryAfterMs != null ? retryError.retryAfterMs : (Number.isFinite(retryAt) ? retryAt - Date.now() : NaN));
      const waitMs = Number.isFinite(retryAfterMs) && retryAfterMs > 0 ? retryAfterMs : null;
      const retryLabel = 'OpenCode retrying' + (Number(ev.attempt) > 0 ? ' (attempt ' + Number(ev.attempt) + ')' : '') + (waitMs ? ' in ' + humanDuration(waitMs) : ' after a connection interruption');
      closeProgressRow('ok');
      if (maFeed && typeof feedPush === 'function') maFeed.progId = feedPush(retryLabel, { force: true });
      if (typeof setBusy === 'function') setBusy(true, retryLabel);
      if (typeof updateTurnActivity === 'function') updateTurnActivity('assistant', 'working', retryLabel);
      ocExecLog('provider-retry-scheduled', { reqId, session, attempt: Number(ev.attempt) || null, nextRetryAt: Number.isFinite(retryAt) ? retryAt : null, retryAfterMs: waitMs, errorType: retryError.type || null, status: retryError.status == null ? null : retryError.status });
      return;
    }
    // A real event means the CLI is no longer silent. Close its previous waiting row before
    // processing this event. Structured errors close it as failed instead of looking successful.
    const isErrorEvent = typ === 'error' || ptyp === 'error' || (ev.error && typeof ev.error === 'object');
    closeProgressRow(isErrorEvent ? 'err' : 'ok');
    // v46: {"type":"error",...} / {"part":{"type":"error"}} / any event carrying an `error` object.
    // Captured separately; never appended to plain/assistant text.
    if (isErrorEvent) {
      // v47: the FIRST structured error is the ORIGINAL provider failure. A subsequent wrapper
      // error or the exit-130 produced by cancelling the process must never replace it.
      if (providerError) return;
      providerError = normalizeProviderError(ev, part);
      ocExecLog('provider-error-event', { reqId, session, type: providerError.type, status: providerError.status, retryAfterMs: providerError.retryAfterMs });
      return;
    }
    // OpenCode's JSONL lifecycle events are the source of truth for observable progress.
    if (typ === 'step_start' || ptyp === 'step-start') {
      if (activeStepRow) feedEnd(activeStepRow, 'ok');
      lastStepStartedAt = Date.now();
      activeStepRow = feedPush('OpenCode started a new model step', { force: true });
      setBusy(true, 'OpenCode is processing the next step…');
      updateTurnActivity('assistant', 'working', 'OpenCode is processing the next step…');
      ocExecLog('step-start', { reqId, session, messageId: ev.messageID || part.messageID || null });
      return;
    }
    if (typ === 'step_finish' || typ === 'step-finish' || ptyp === 'step-finish') {
      const reason = String(part.reason || ev.reason || '');
      if (activeStepRow) { feedEnd(activeStepRow, 'ok'); activeStepRow = 0; }
      // Close an outstanding silence/wait row before adding the terminal step marker.
      if (maFeed && maFeed.progId) { feedEnd(maFeed.progId, 'ok'); maFeed.progId = 0; }
      const duration = lastStepStartedAt ? Date.now() - lastStepStartedAt : 0;
      const label = /tool/.test(reason) ? 'Model step finished; tools may run next' : 'Model step finished' + (duration >= 1000 ? ' · ' + humanDuration(duration) : '');
      if (maFeed && typeof feedPush === 'function') { const doneRow = feedPush(label, { force: true }); feedEnd(doneRow, 'ok'); }
      lastStepStartedAt = 0;
      ocExecLog('step-finish', { reqId, session, reason: shortLabel(reason, 60), durationMs: duration || null });
      return;
    }
    if (typ === 'tool_use' || ptyp === 'tool' || typ === 'tool_result' || typ === 'tool-result') {
      const stateObj = part.state && typeof part.state === 'object' ? part.state : {};
      const toolName = String(part.tool || part.name || ev.tool || ev.name || 'tool');
      const input = stateObj.input || part.input || ev.input || part.args || {};
      const callId = String(part.callID || part.callId || part.id || ev.callID || ev.callId || ev.id || toolName);
      // `opencode run --format json` emits tool_use as a terminal event (normally only
      // status=completed); other OpenCode surfaces may also provide pending/running updates.
      const defaultStatus = (typ.indexOf('result') >= 0 || typ === 'tool_use') ? 'completed' : 'running';
      const status = String(stateObj.status || part.status || ev.status || defaultStatus).toLowerCase();
      const toolNameLower = toolName.toLowerCase();
      const label = shortLabel(stateObj.title || input.description || openCodeToolLabel(toolName, input), 140);
      if (/^(todowrite|todo_write|update_plan)$/.test(toolNameLower)) {
        const todoInput = input && typeof input === 'object' ? input : {};
        const todoPayload = Array.isArray(todoInput) ? todoInput : (todoInput.todos || todoInput.steps || todoInput.items);
        if (Array.isArray(todoPayload)) applyOpenCodeTodoPlan(todoPayload);
      }
      const isFailed = /^(error|failed|failure)$/.test(status);
      const isCancelled = /^(cancelled|canceled|aborted)$/.test(status);
      const isCompleted = /^(completed|complete|success|succeeded|done|ok)$/.test(status) || typ.indexOf('result') >= 0;
      const terminal = isFailed || isCancelled || isCompleted;
      if (terminal) {
        let rowId = activeToolRows.get(callId);
        const time = stateObj.time && typeof stateObj.time === 'object' ? stateObj.time : {};
        const toolDuration = Number(time.end) - Number(time.start);
        const durationLabel = Number.isFinite(toolDuration) && toolDuration >= 1000 ? ' · ' + humanDuration(toolDuration) : '';
        const finalLabel = label + (isFailed ? ' · failed' : isCancelled ? ' · cancelled' : ' · completed') + durationLabel;
        if (rowId) {
          feedSet(rowId, finalLabel);
          feedEnd(rowId, isFailed ? 'err' : isCancelled ? 'skip' : 'ok');
          activeToolRows.delete(callId);
        } else {
          // JSONL CLI commonly gives only the completed event. Create a historical row and
          // immediately terminate it; never leave a finished tool looking like it is still running.
          rowId = feedPush(finalLabel, { force: true });
          feedEnd(rowId, isFailed ? 'err' : isCancelled ? 'skip' : 'ok');
        }
      } else {
        let rowId = activeToolRows.get(callId);
        if (rowId && maFeed.rows.has(rowId)) feedSet(rowId, label + '…');
        else { rowId = feedPush(label + '…', { force: true }); activeToolRows.set(callId, rowId); }
        if (rowId) activeToolRows.set(callId, rowId);
      }
      const busyLabel = terminal ? 'OpenCode completed ' + label : label + '…';
      setBusy(true, busyLabel);
      updateTurnActivity('assistant', 'working', busyLabel);
      ocExecLog('tool-lifecycle', { reqId, session, tool: shortLabel(toolName, 60), callId: shortLabel(callId, 80), status, durationMs: Number.isFinite(Number(stateObj.time && stateObj.time.end) - Number(stateObj.time && stateObj.time.start)) ? Number(stateObj.time.end) - Number(stateObj.time.start) : null });
      return;
    }
    if (typ === 'text' || ptyp === 'text') {
      const t = typeof part.text === 'string' ? part.text : (typeof ev.text === 'string' ? ev.text : '');
      if (t) {
        if (!firstTextLogged) { firstTextLogged = true; ocExecLog('first-assistant-text', { reqId, session, elapsedMs: Date.now() - startedAt }); }
        const mid = String(part.messageID || ev.messageID || session + ':m');
        const pid = String(part.id || ev.id || mid + ':' + messageParts.size);
        if (!messageParts.has(mid)) { messageParts.set(mid, new Map()); order.push(mid); }
        seen.add(mid + '|' + pid); messageParts.get(mid).set(pid, t.slice(0, 150000));
        const tail = t.replace(/\s+/g, ' ').trim().slice(-140);
        if (tail && maFeed) { if (!maFeed.liveRowId || !maFeed.rows.has(maFeed.liveRowId)) maFeed.liveRowId = feedPush('OpenCode is writing… · ' + tail, { force: true }); else feedSet(maFeed.liveRowId, 'OpenCode is writing… · ' + tail); }
      }
    } else if (/session\.status/i.test(typ + ' ' + ptyp)) {
      const status = String(ev.status || part.status || 'working');
      const label = 'OpenCode session ' + shortLabel(status, 40);
      setBusy(true, label); updateTurnActivity('assistant', 'working', label);
      ocExecLog('session-status', { reqId, session, status });
    }
  };
  const timeoutMs = (Number(started.timeoutMs) > 0 ? Number(started.timeoutMs) : 30 * 60 * 1000);
  let state = String(started.state || 'STARTING');
  let sawRunning = false;
  ocExecLog('launch', { reqId, runHandle, session, state, runtime: started.runtime, route: 'android-local:/opencode/run', workspace: started.posixPath, workspaceId: started.workspaceId, mirrored: !!started.mirrored, model: started.model, timeoutMs });
  let since = 0; let carried = ''; let lastProbeAt = Date.now(); let lastActivityAt = Date.now(); let silenceBand = 0; let firstOutputLogged = false; let firstTextLogged = false; const deadline = Date.now() + timeoutMs + 90 * 1000;
  while (Date.now() < deadline) {
    if (ctrl && ctrl.signal.aborted) { try { await ocLocalCall('/opencode/run/cancel', { sessionId: runHandle }); } catch {} ocExecLog('cancelled', { reqId, session }); throw new DOMException('Aborted', 'AbortError'); }
    let snap; try { snap = await ocLocalCall('/opencode/run/read', { sessionId: runHandle, since }); } catch (e) { ocExecLog('read-error', { reqId, runHandle, session, error: String(e && e.message || e) }); throw e; }
    if (snap && snap.error) {
      // Lost session (e.g. the app process was restarted, or the run was cancelled elsewhere):
      // fail fast with a clear message, never poll forever.
      if (ctrl && ctrl.signal.aborted) throw new DOMException('Aborted', 'AbortError');
      ocExecLog('session-lost', { reqId, runHandle, session, error: snap.error });
      throw new Error('OpenCode CLI session was lost (' + snap.error + '). The task was not left running — press Send to retry.');
    }
    if (snap && snap.state) state = String(snap.state);
    if (snap && snap.started && !sawRunning) {
      sawRunning = true; setBusy(true, 'OpenCode CLI is running…'); updateTurnActivity('assistant', 'working', 'OpenCode CLI is running…');
      ocExecLog('running', { reqId, session, pid: snap.pid });
    }
    // v46: while RUNNING with no new output, periodically ask the native layer for the REAL process
    // state (alive? state/wchan? children? output-file size/mtime? elapsed?) so a "zero-byte" run is
    // diagnosable instead of guessed at. Never logs prompts or secrets.
    if (snap && snap.started && !snap.exited && Date.now() - lastActivityAt > 20000 && Date.now() - lastProbeAt > 20000) {
      lastProbeAt = Date.now();
      try {
        const pr = await ocLocalCall('/opencode/run/probe', { sessionId: runHandle });
        ocExecLog('probe', { reqId, session, alive: pr && pr.alive, procState: pr && pr.procState, wchan: pr && pr.wchan, children: pr && pr.children, outSize: pr && pr.outSize, errSize: pr && pr.errSize, sinceOutputMs: pr && pr.sinceOutputMs, elapsedMs: pr && pr.elapsedMs });
      } catch (e) { ocExecLog('probe-error', { reqId, runHandle, session, error: String(e && e.message || e) }); }
    }
    if (snap && snap.data) {
      carried += snap.data; lastActivityAt = Date.now(); silenceBand = 0;
      if (!firstOutputLogged) { firstOutputLogged = true; ocExecLog('first-cli-output', { reqId, session, elapsedMs: Date.now() - startedAt, bytes: snap.data.length }); }
      ocExecLog('stdout-chunk', { reqId, session, bytes: snap.data.length });
      let at; while ((at = carried.indexOf('\n')) >= 0) { onLine(carried.slice(0, at)); carried = carried.slice(at + 1); }
    }
    if (typeof snap.next === 'number') since = snap.next;
    // v50: make provider/tool silence visible without pretending to know which subsystem is waiting.
    // Thresholds update one progress row only; they do not increase native polling frequency.
    if (snap && snap.started && !snap.exited) {
      const silentFor = Date.now() - lastActivityAt;
      const nextBand = silentFor >= 30000 ? 3 : silentFor >= 10000 ? 2 : silentFor >= 2500 ? 1 : 0;
      if (nextBand > silenceBand) {
        silenceBand = nextBand;
        const waitLabel = nextBand === 1 ? 'OpenCode is running; waiting for its next event…'
          : nextBand === 2 ? 'Still waiting for OpenCode output; the current tool or provider request may be in progress…'
          : 'OpenCode has not exited, but no new output has arrived for 30 seconds. Waiting for the current operation…';
        if (maFeed && typeof feedPush === 'function') {
          if (!maFeed.progId || !maFeed.rows.has(maFeed.progId)) maFeed.progId = feedPush(waitLabel, { force: true });
          else feedSet(maFeed.progId, waitLabel);
        }
        setBusy(true, waitLabel);
        updateTurnActivity('assistant', 'working', waitLabel);
        ocExecLog('waiting-no-output', { reqId, session, silentForMs: silentFor, processExited: false, band: nextBand });
      }
    }
    // v46: a terminal provider error (structured JSONL) stops the wait for assistant text. If the CLI
    // is still alive, terminate ONLY this session's process, wait for its exit result, and return the
    // structured error to the caller. Never leave "Starting OpenCode CLI" up after a terminal error.
    if (providerError) {
      closeProgressRow('err');
      closeLiveTextRow('err');
      if (activeStepRow) { feedEnd(activeStepRow, 'err'); activeStepRow = 0; }
      for (const rowId of activeToolRows.values()) feedEnd(rowId, 'err');
      activeToolRows.clear();
      ocExecLog('provider-error-terminal', { reqId, session, type: providerError.type, status: providerError.status, retryAfterMs: providerError.retryAfterMs });
      if (!snap.exited) { try { await ocLocalCall('/opencode/run/cancel', { sessionId: runHandle }); } catch {} }
      let code = (snap.code == null ? -1 : snap.code);
      let waited = 0;
      while (!snap.exited && waited < 15000) {
        await new Promise(r => setTimeout(r, 250)); waited += 250;
        let fin; try { fin = await ocLocalCall('/opencode/run/read', { sessionId: runHandle, since }); } catch { break; }
        if (fin && typeof fin.next === 'number') since = fin.next;
        if (fin && fin.data) { carried += fin.data; let at; while ((at = carried.indexOf('\n')) >= 0) { onLine(carried.slice(0, at)); carried = carried.slice(at + 1); } }
        if (fin && fin.exited) { snap = fin; code = (fin.code == null ? code : fin.code); break; }
      }
      closeProgressRow('err');
      closeLiveTextRow('err');
      if (activeStepRow) { feedEnd(activeStepRow, 'err'); activeStepRow = 0; }
      for (const rowId of activeToolRows.values()) feedEnd(rowId, 'err');
      activeToolRows.clear();
      const lastMid = order.slice().reverse().find(m => [...(messageParts.get(m) || new Map()).values()].join('').trim());
      let finalText = lastMid ? [...messageParts.get(lastMid).values()].join('') : '';
      if (!finalText.trim() && plain.trim()) finalText = plain.trim();
      ocExecLog('provider-error-return', { reqId, session, code, state: 'FAILED' });
      return { exitCode: code, sessionId: session, runId: runHandle, text: finalText, stderr: String(snap.stderr || ''), timedOut: false, state: 'FAILED', providerError, diagnosis: String(snap.diagnosis || '') };
    }
    if (snap && snap.exited) {
      if (carried.trim()) onLine(carried);
      if (activeStepRow) { feedEnd(activeStepRow, snap.code === 0 ? 'ok' : 'err'); activeStepRow = 0; }
      closeProgressRow(snap.code === 0 ? 'ok' : 'err');
      closeLiveTextRow(snap.code === 0 ? 'ok' : 'err');
      for (const rowId of activeToolRows.values()) feedEnd(rowId, snap.code === 0 ? 'ok' : 'err');
      activeToolRows.clear();
      const lastMid = order.slice().reverse().find(m => [...(messageParts.get(m) || new Map()).values()].join('').trim());
      let finalText = lastMid ? [...messageParts.get(lastMid).values()].join('') : '';
      if (!finalText.trim() && plain.trim()) finalText = plain.trim();
      if (started.mirrored) { try { const s = await ocLocalCall('/opencode/workspace/sync-out', {}); if (s.conflicts && s.conflicts.length) addErr('Some OpenCode changes were not synced back (conflicts): ' + s.conflicts.map(c => c.path).join(', ')); else feedPush('Android folder synchronized (' + (s.written || 0) + ' file(s)).'); } catch {} }
      const code = snap.code == null ? -1 : snap.code;
      const stderr = String(snap.stderr || '');
      if (stderr.trim()) ocExecLog('stderr', { reqId, session, bytes: stderr.length, preview: stderr.replace(/\s+/g, ' ').slice(0, 300) });
      ocExecLog('completed', { reqId, session, code, state: snap.state || state, textLen: finalText.length });
      return { exitCode: code, sessionId: session, runId: runHandle, text: finalText, stderr, timedOut: (snap.state === 'TIMED_OUT'), state: snap.state || state, providerError: providerError || null, diagnosis: String(snap.diagnosis || '') };
    }
    await new Promise(r => setTimeout(r, openCodePollDelayMs(Date.now() - lastActivityAt)));
  }
  try { await ocLocalCall('/opencode/run/cancel', { sessionId: runHandle }); } catch {}
  closeProgressRow('err');
  closeLiveTextRow('err');
  if (activeStepRow) { feedEnd(activeStepRow, 'err'); activeStepRow = 0; }
  for (const rowId of activeToolRows.values()) feedEnd(rowId, 'err');
  activeToolRows.clear();
  ocExecLog('client-timeout', { reqId, session, state });
  return { exitCode: -1, sessionId: session, runId: runHandle, text: '', stderr: 'Timed out after ' + Math.round(timeoutMs / 60000) + ' minutes.', timedOut: true, state: 'TIMED_OUT', providerError: providerError || null };
}

/* v46: human-readable duration for a provider retry delay. */
function humanDuration(ms) {
  const s = Math.round(Number(ms) / 1000);
  if (!Number.isFinite(s) || s <= 0) return '';
  if (s < 60) return s + 's';
  const m = Math.round(s / 60);
  if (m < 60) return m + ' min';
  const h = Math.floor(m / 60), mm = m % 60;
  return h + 'h' + (mm ? ' ' + mm + 'm' : '');
}

/* v46: an actionable, non-JSON provider-error message. Preserves the exact provider error type and
   the retry delay. This is a provider quota/availability error — never reported as a missing model
   or an installation failure, and the selected model/configuration is preserved. */
/* v47.1: a model-reference error is NOT a quota failure. Never rotate keys or show quota advice
   for it, and never claim the configuration was fine when the CLI rejected the model id. */
function isOpenCodeModelReferenceError(pe) {
  if (!pe) return false;
  const low = (String(pe.type || '') + ' ' + String(pe.message || '')).toLowerCase();
  return /invalid model|model reference|\(unknown\)|unknown model|no such model|no[- ]route|model .*(not found|unavailable|not available)|model is not available/.test(low);
}

function formatProviderError(pe) {
  if (!pe) return 'OpenCode CLI failed.';
  const type = String(pe.type || '').toLowerCase();
  const msg = String(pe.message || '').trim();
  const low = type + ' ' + msg.toLowerCase();
  const quotaTail = 'Your selected model and configuration were kept. This is a provider quota/availability error, not a missing model or an installation problem.';
  const modelTail = 'Your configuration was kept. Choose an available model from the OpenCode model list (provider/model, for example opencode/big-pickle) to continue. Ids are case-sensitive and the provider prefix is lowercase. This is a model-selection problem, not a quota or installation problem.';
  const authTail = 'Your selected model was kept. If this provider uses OpenCode native login, sign in with the official OpenCode login flow; if it requires an API key, check it in Settings → OpenCode CLI. This is a credential problem, not a quota or installation problem.';
  let head, tail = quotaTail;
  if (/free[-_.]?limit|free[-_.]?usage/.test(type)) head = 'Free quota exhausted — this OpenCode provider account has reached its free usage limit.';
  else if (pe.status === 429 || /rate.?limit|too many requests/.test(low)) head = 'The OpenCode provider is rate-limiting requests (HTTP 429).';
  else if (pe.status === 401 || pe.status === 403 || /unauthor|invalid api key|authentication/.test(low)) { head = 'The OpenCode provider rejected the credentials for this model.'; tail = authTail; }
  else if (/insufficient|credit|balance|billing|payment|402/.test(low)) head = 'The OpenCode provider account has insufficient credits or a billing restriction.';
  else if (/no[- ]route/.test(low)) { head = 'The selected OpenCode model has no provider route — check the exact id and casing.'; tail = modelTail; }
  else if (isOpenCodeModelReferenceError(pe) || /not found|unavailable|no such model/.test(low)) { head = 'The selected OpenCode model is not available from its provider.'; tail = modelTail; }
  else { head = 'The OpenCode provider returned an error.'; tail = 'Your selected model and configuration were kept.'; }
  const parts = [head];
  if (msg && msg.toLowerCase() !== head.toLowerCase()) parts.push(msg);
  if (pe.type && !/^error$/.test(String(pe.type))) parts.push('(' + pe.type + (pe.status != null ? ' · HTTP ' + pe.status : '') + ')');
  if (pe.retryAfterMs) { const d = humanDuration(pe.retryAfterMs); if (d) parts.push('Try again in about ' + d + '.'); }
  parts.push(tail);
  return parts.join(' ');
}

/* Detect a quota / rate-limit / exhausted-key failure from OpenCode CLI output so we can fall
   back to the next saved API key against the SAME model. v46: also inspects the STRUCTURED
   provider error captured from stdout JSONL (type/status/message/body), not just stderr + text. */
function looksLikeQuotaFailure(r) {
  if (!r) return false;
  if (r.exitCode === 0 && !r.providerError) return false;
  if (isOpenCodeModelReferenceError(r.providerError)) return false; // v47.1: never rotate keys for a bad model id
  const pe = r.providerError || {};
  const structured = String((pe.type || '') + ' ' + (pe.status != null ? pe.status : '') + ' ' + (pe.message || '') + ' ' + (pe.body || ''));
  const s = (structured + '\n' + String((r.stderr || '') + '\n' + (r.text || ''))).toLowerCase();
  return /provider\.free-limit|free[-_.]?limit|rate.?limit|quota|too many requests|\b429\b|insufficient (quota|credits|balance)|credit balance|exhausted|billing|payment required|\b402\b|upgrade (your )?plan|resource.?exhausted|overloaded/.test(s);
}

/* v46: a free / account-wide quota limit is NOT a per-key exhaustion. Rotating to another saved key
   on the SAME provider/account will not restore quota, so we must never auto-rotate for these. */
function isAccountWideQuotaFailure(r) {
  if (!r) return false;
  const pe = r.providerError || null;
  const type = String((pe && pe.type) || '').toLowerCase();
  const msg = String((pe && pe.message) || '').toLowerCase();
  if (/free[-_.]?limit|free[-_.]?usage|account[-_.]?(wide|limit|quota)|daily[-_.]?limit/.test(type)) return true;
  if (/free usage limit|free (tier|plan) limit|account[- ]wide|daily (free )?(usage )?limit/.test(msg)) return true;
  return false;
}

/* Run OpenCode CLI, and when a key is rate-limited/exhausted, rotate to the next saved API key
   and retry with the SAME prompt and model. Bounded by the number of keys to avoid loops.
   v44: single-flight — a second Android-local run is never started while one is live. */
let ocRunActive = false;
async function runOpenCodeAndroidLocal(text, sess) {
  // v34: ordinary Android OpenCode chat must follow the exact Termux CLI execution path
  // validated by the user (`opencode run --format json --model ...`). Do not intercept this
  // path with Phase 12 or the AntiGem HTTP bridge: that bridge starts its own `opencode serve`
  // process with a separately generated OPENCODE_CONFIG and uses the server API instead.
  // Specialized AntiGem/Phase 12 workflows may still call their bridge explicitly.
  if (ocRunActive) {
    ocExecLog('duplicate-suppressed', {});
    addErr('An OpenCode CLI task is already running on this device. Stop it before starting another.');
    return null;
  }
  ocRunActive = true;
  try {
    ocExecLog('execution-route', { route: 'termux-opencode-run-direct', bridgeBypassed: true });
    let result = null;
    const maxAttempts = 8;
    for (let attempt = 0; attempt < maxAttempts; attempt++) {
      result = await runOpenCodeAndroidLocalOnce(text, sess);
      if (!result || result.exitCode === 0 || ctrl && ctrl.signal.aborted) return result;
      if (!looksLikeQuotaFailure(result)) return result;
      // v46: an account-wide free/usage limit cannot be fixed by switching to another saved key for
      // the same provider/account. Another key for the same provider/account will not restore quota.
      if (isAccountWideQuotaFailure(result)) {
        ocExecLog('quota-account-wide-no-rotate', { type: (result.providerError && result.providerError.type) || '' });
        addErr('OpenCode provider quota is exhausted for this account (' + ((result.providerError && result.providerError.type) || 'provider limit') + '). Another key for the same provider/account will not restore quota, so no automatic key switch was attempted. ' + ((result.providerError && result.providerError.retryAfterMs) ? 'Try again in about ' + humanDuration(result.providerError.retryAfterMs) + ', ' : '') + 'or choose a different model/provider.');
        return result;
      }
      let rotated;
      try { rotated = await bcall('/opencode/keys/rotate', { reason: 'quota' }); } catch { return result; }
      if (!rotated || !rotated.rotated) {
        addErr('OpenCode API key hit its limit and there is no other saved key to fall back to. Add more keys in Settings → OpenCode CLI.');
        return result;
      }
      feedPush && feedPush('OpenCode key hit its limit — switched to ' + (rotated.label || 'next key') + ', retrying with the same model…');
      // A fresh session per attempt so a failed session does not pollute the retry.
      sess.openCodeSessionId = '';
      await new Promise(r => setTimeout(r, 400));
    }
    return result;
  } finally { ocRunActive = false; }
}

async function runOpenCodeChat(text, userDisplayText = text, privateContext = '') {
  await refreshWorkspaceInfo();
  // Authoritative routing: an Android-selected workspace (or local mode) ALWAYS uses the real
  // device CLI — never the remote server, which has no Android folder.
  const hasAndroidWorkspace = !!(activeWorkspaceState && activeWorkspaceState.platform === 'android');
  const nativeMode = (L.bridgeUrl === 'codespace-native://local' || isAndroidFolderWorkspace());
  // v43 workspace trace. The full workspace/state dump is logged by refreshWorkspaceInfo(); this
  // records the final routing decision and the endpoint it selects.
  try { ocWsLog('runOpenCodeChat:route', { nativeMode, isAndroidFolderWorkspace: isAndroidFolderWorkspace(), endpoint: nativeMode ? 'android-local:/opencode/run' : (L.bridgeUrl.replace(/\/+$/, '') + '/opencode/run') }); } catch (e) {}
  if (nativeMode) {
    // Missing/revoked/unavailable folder: clear, actionable error; no remote/Zen fallback.
    if (hasAndroidWorkspace && !activeWorkspaceState.available) {
      addErr('OpenCode CLI cannot start: ' + (activeWorkspaceState.error || 'the selected folder is unavailable') + ' Open Folder to select a valid project folder.');
      return;
    }
    // Cached-first availability (same rule as the tap): await an in-flight probe, and only run a
    // fresh one when we have no valid status. A transient probe failure must NOT reset the current
    // selection (that would silently restore CodeSpace) — it only blocks this dispatch with a
    // clear reason. The actual run below is the real execution gate.
    if (!opencodeRuntimeAvailable()) { await awaitOpenCodeStatusIfInFlight(); }
    let status = lastOpenCodeStatus || {};
    if (!opencodeRuntimeAvailable()) { await refreshOpenCodeStatus(); status = lastOpenCodeStatus || {}; }
    ocLog('runOpenCodeChat:dispatch-check', JSON.stringify({ nativeMode, available: opencodeRuntimeAvailable(), termuxState: status.termuxState }));
    if (!opencodeRuntimeAvailable()) {
      const why = status && status.message ? status.message : '';
      const st = status && status.termuxState ? ' [' + status.termuxState + ']' : '';
      addErr('OpenCode CLI is unavailable' + st + '. ' + why + ' Open Settings → OpenCode CLI to set it up. OpenCode CLI is NOT silently switched to OpenCode Zen.');
      S.openCodeCLI = false; S.updated = Date.now(); saveLocal(); if (typeof syncMode === 'function') syncMode(); if (typeof updateMeters === 'function') updateMeters();
      return;
    }
  }
  const sess = cur(), h = sess.messages;
  const privatePromptContext = String(privateContext || '').trim()
    ? '\n\nINTERNAL ATTACHMENT REFERENCE (not the user request):\n' + String(privateContext).slice(0, 26000) + '\n\nUse this reference only to answer the users actual request. Never dump or quote this reference, its headers, excerpt markers, or full file contents unless explicitly asked. Keep the answer concise.'
    : '';
  for (let i = h.length - 1; i >= 0; i--) if (isInternalAgentMessage(h[i])) h.splice(i, 1);
  // 3.12.7: same continuation context as the built-in engines — a stopped OpenCode run must
  // not leave the next "continue" prompt contextless.
  const continuationNote = buildContinuationNote(sess, h);
  resetPlanForNewTurn(sess);
  chatAutoFollowActiveTurn = true;
  h.push({ role: 'user', content: userDisplayText, images: [] });
  if (sess.title === 'New chat') sess.title = userDisplayText.replace(/\s+/g, ' ').slice(0, 48);
  sess.updated = Date.now();
  if (chat.querySelector('.empty')) chat.innerHTML = '';
  appendItem(h[h.length - 1], true); $('chatTitle').textContent = sess.title; renderPlanPanel();
  persistSession();
  ctrl = new AbortController(); setBusy(true, 'OpenCode CLI: starting…');
  startAssistantActivity('OpenCode CLI', 'Starting your task');
  maFeed.liveRowId = 0; maFeed.progId = feedPush('Starting OpenCode CLI');
  ocExecLog('turn-start', { nativeMode });
  let result = null, readError = '', openCodeSuccess = false;
  try {
    const fullPrompt = text + privatePromptContext + continuationNote;
    if (nativeMode) {
      result = await runOpenCodeAndroidLocal(fullPrompt, sess);
      if (!result) return;
    } else {
    const response = await fetch(L.bridgeUrl.replace(/\/+$/, '') + '/opencode/run', {
      method: 'POST', signal: ctrl.signal,
      headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + L.bridgeToken, Accept: 'text/event-stream' },
      body: JSON.stringify({ prompt: fullPrompt, sessionId: sess.openCodeSessionId || '', autoApprove: !!S.openCodeAutoApprove, title: sess.title, model: (typeof P === 'function' && P() && P().model) ? P().model : '', thinkLevel: (typeof S !== 'undefined' && S.thinkLevel) ? S.thinkLevel : 'off' })
    });
    if (!response.ok) { const d = await response.json().catch(() => ({})); throw new Error(d.error || ('OpenCode bridge error ' + response.status)); }
    if (!response.body) throw new Error('The browser does not support streaming this OpenCode response.');
    const reader = response.body.getReader(), decoder = new TextDecoder(); let buf = '';
    const eventPacket = packet => {
      for (const line of packet.split(/\r?\n/)) {
        if (!line.startsWith('data:')) continue;
        let ev; try { ev = JSON.parse(line.slice(5).trim()); } catch { continue; }
        if (ev.type === 'progress') { const progress = String(ev.message || 'OpenCode CLI is working…').slice(0, 180); setBusy(true, progress); updateTurnActivity('assistant', 'working', progress); feedEnd(maFeed.progId, 'ok'); maFeed.progId = feedPush(progress); }
        else if (ev.type === 'live') {
          // Live model detail (writing tail / waiting heartbeat): updates one row instead of stacking lines.
          const live = String(ev.message || 'OpenCode is working…').slice(0, 120) + (ev.tail ? ' · ' + String(ev.tail).slice(0, 140) : '');
          if (!maFeed.liveRowId || !maFeed.rows.has(maFeed.liveRowId)) maFeed.liveRowId = feedPush(live, { force: true });
          else feedSet(maFeed.liveRowId, live);
          setBusy(true, live); updateTurnActivity('assistant', 'working', live);
        }
        else if (ev.type === 'done') result = ev;
        else if (ev.type === 'error') readError = String(ev.error || 'OpenCode CLI failed');
      }
    };
    while (true) {
      const part = await reader.read(); if (part.done) break;
      buf += decoder.decode(part.value, { stream: true });
      let at; while ((at = buf.indexOf('\n\n')) >= 0) { eventPacket(buf.slice(0, at)); buf = buf.slice(at + 2); }
    }
    if (buf.trim()) eventPacket(buf);
    }
    // 3.12.7: a Stop pressed mid-run can surface as a clean stream end (see readSSE note);
    // without this check an interrupted OpenCode run was reported as a generic failure
    // instead of "cancelled", and the next turn lost the unfinished-work context.
    if (ctrl.signal.aborted) throw new DOMException('Aborted', 'AbortError');
    if (!result) throw new Error(readError || 'OpenCode CLI ended without a completion event. Check that OpenCode is installed and its provider is logged in.');
    if (result.sessionId) sess.openCodeSessionId = result.sessionId;
    if (result.providerError) {
      // v46: a terminal provider error is delivered as an actionable provider message — never as
      // provider JSON shown as an AI answer, and never as an indefinite "Starting OpenCode CLI".
      const pe = result.providerError;
      ocExecLog('turn-provider-error', { type: pe.type, status: pe.status, retryAfterMs: pe.retryAfterMs });
      addErr('OpenCode CLI provider error. ' + formatProviderError(pe));
    } else if (result.exitCode !== 0) {
      const st = String(result.state || '');
      const raw = String(result.stderr || '').replace(/\s+/g, ' ').trim();
      let detail;
      if (result.timedOut || st === 'TIMED_OUT') detail = 'The run exceeded the execution limit and was stopped. ' + raw;
      else if (result.exitCode === 130) detail = 'Stopped by you. ' + raw;
      else if (result.exitCode === 70) detail = 'The OpenCode CLI process never started. ' + raw;
      else if (result.exitCode === 78) detail = 'Termux could not enter the selected workspace folder. ' + raw;
      else if (result.exitCode === 125) detail = 'The OpenCode CLI was stopped after a real process probe found it genuinely stuck. ' + raw;
      else detail = raw || ('Process exited with code ' + result.exitCode);
      if (result.diagnosis) detail += ' ' + result.diagnosis;
      // Phase 12 and the AntiGem bridge return a real user-facing diagnostic in result.text even
      // with a non-zero exit code. Never discard it in favour of a generic exit message.
      const reported = String(result.text || '').trim();
      if (reported) detail += (detail ? '\n' : '') + reported.slice(0, 1200);
      ocExecLog('turn-failed', { code: result.exitCode, state: st, detail: detail.slice(0, 300) });
      addErr('OpenCode CLI failed. ' + detail.slice(0, 1800));
    } else if (String(result.text || '').trim()) {
      let cleanText = stripInternalContextDump(String(result.text).trim(), userDisplayText);
      if (!cleanText && isWorkspaceVisibilityQuestion(userDisplayText)) cleanText = workspaceVisibilityAnswer();
      if (cleanText) {
        const answer = { role: 'assistant', content: cleanText,
          model: result.model || 'OpenCode CLI', engine: result.engine || 'opencode-cli' };
        h.push(answer); appendItem(answer, true); updateMeters(); openCodeSuccess = true;
      } else addErr('No answer.');
    } else {
      addErr('OpenCode CLI finished without a visible text answer. Check the terminal output or OpenCode session.');
    }
  } catch (e) {
    if (e && e.name === 'AbortError') addErr('OpenCode CLI task cancelled. Review Git diff/checkpoints if it already changed files.');
    else addErr('OpenCode CLI request failed: ' + String(e && e.message || e));
  } finally {
    if (maFeed.liveRowId) { feedEnd(maFeed.liveRowId, ctrl && ctrl.signal.aborted ? 'skip' : (openCodeSuccess ? 'ok' : 'err')); maFeed.liveRowId = 0; }
    const activityStatus = ctrl && ctrl.signal.aborted ? 'cancelled' : (openCodeSuccess ? 'completed' : 'failed');
    ocExecLog('turn-end', { status: activityStatus });
    setMultiAgentActivity('assistant', activityStatus, activityStatus === 'completed' ? 'Response complete' : activityStatus === 'cancelled' ? 'Stopped by you' : 'OpenCode run ended');
    sess.lastRunStop = ctrl && ctrl.signal.aborted ? 'cancelled' : (openCodeSuccess ? 'completed' : 'error'); // 3.12.7: feeds buildContinuationNote on the next turn
    ctrl = null; finishChatAutoFollow(); finishTurn(); setBusy(false); sess.updated = Date.now(); persistSession(); renderSessions();
  }
}

let sendPreparing = false;
async function send(queued) {
  if (queued) {
    // A queued message replays the exact composer state captured when the user pressed Send.
    pendingFilePaths.splice(0, pendingFilePaths.length, ...(queued.files || []));
    pendingTextFiles.splice(0, pendingTextFiles.length, ...(queued.textFiles || []));
    pendingImages.splice(0, pendingImages.length, ...(queued.images || []));
    pendingElements.splice(0, pendingElements.length, ...(queued.elements || []));
    pendingSelection = queued.selection || '';
    $('input').value = queued.text || '';
  }
  const v = $('input').value.trim();
  const hasContent = !!(v || pendingFilePaths.length || pendingImages.length || pendingTextFiles.length || pendingSelection || pendingElements.length);
  if (!hasContent) return;
  if (ctrl || sendPreparing || (typeof ocRunActive !== 'undefined' && ocRunActive)) {
    // v47.5: never drop a user message while an agent turn is live. Queue it in order and let the
    // it remains unsent until the user presses Send now. Stop discards the queue.
    csQueueMessage({
      text: $('input').value,
      files: pendingFilePaths.slice(),
      textFiles: pendingTextFiles.map(x => ({ ...x })),
      images: pendingImages.map(x => ({ ...x })),
      elements: pendingElements.map(x => ({ ...x })),
      selection: pendingSelection || '',
      sessionId: curId
    });
    $('input').value = ''; autoSize();
    pendingFilePaths.length = 0; pendingTextFiles.length = 0; pendingImages.length = 0; pendingElements.length = 0; pendingSelection = '';
    renderAttachTray();
    return;
  }
  // OpenCode CLI mode is now genuinely supported on Android Local (real CLI process). The
  // runOpenCodeChat() entry point re-checks the real status and reports a clear setup error if
  // the CLI is unavailable — it never silently switches providers.
  if (S.openCodeCLI && pendingImages.length) { addErr('OpenCode CLI mode currently accepts text and file context, not image attachments. Turn OpenCode off to send images through a vision-capable CodeSpace model.'); return; }
  if (pendingImages.length && !P().vision) { addErr('Select a vision-capable model before sending attached images.'); return; }

  // Show the thin activity line synchronously on send, before any asynchronous
  // project-memory retrieval or attachment reads. Move it back under the new user
  // message when the agent run creates that transcript entry.
  sendPreparing = true;
  startAssistantActivity(S.openCodeCLI ? 'OpenCode CLI' : 'AI assistant', 'Thinking about your request');
  placeActivityBeforeTranscript();
  csSetPrimaryPreparing(true);

  // The transcript shows only what the user typed and short attachment names.
  // Retrieved context and file contents travel separately to the model.
  const visibleParts = [v || (pendingImages.length ? 'Please inspect the attached image(s).' : (pendingFilePaths.length || pendingTextFiles.length || pendingSelection || pendingElements.length ? 'Review the attached files.' : 'Please inspect the workspace.'))];
  const contextParts = [];
  try {
    if (!S.openCodeCLI) {
      const memRow = feedPush('Searching project memory');
      const memoryContext = await wfMemoryContext(v);
      feedEnd(memRow, 'ok');
      if (memoryContext) contextParts.push(memoryContext);
      const ctxRow = feedPush('Finding relevant files');
      const smartContext = await wfSmartContext(v);
      feedEnd(ctxRow, 'ok');
      if (smartContext) contextParts.push(smartContext);
    }
  } catch (e) {
    sendPreparing = false; csSetPrimaryPreparing(false);
    setMultiAgentActivity('assistant', 'failed', 'Failed');
    addErr('Request preparation failed: ' + String(e && e.message || e).slice(0, 500));
    return;
  }
  const attachmentLabels = [];
  const fileBlocks = [];
  for (const file of pendingTextFiles) {
    let content = file.content;
    if (content.length > 30000) content = content.slice(0, 15000) + '\n…[trimmed]…\n' + content.slice(-15000);
    const ext = typeof file.ext === 'string' ? file.ext.replace(/[^a-z0-9_-]/gi, '') : (file.name.split('.').pop() || '').replace(/[^a-z0-9_-]/gi, '');
    fileBlocks.push((file.header ? String(file.header) : '[File: ' + file.name + ']') + '\n```' + ext + '\n' + content + '\n```');
    attachmentLabels.push(file.name);
  }
  for (const path of pendingFilePaths) {
    try {
      let content = await fsRead(path);
      if (content.length > 30000) content = content.slice(0, 15000) + '\n…[trimmed]…\n' + content.slice(-15000);
      const ext = (path.split('.').pop() || '').replace(/[^a-z0-9_-]/gi, '');
      fileBlocks.push('[File: ' + path + ']\n```' + ext + '\n' + content + '\n```');
      attachmentLabels.push(path.split(/[\\/]/).pop() || path);
    } catch (e) { fileBlocks.push('[File read error: ' + path + ' · ' + e.message + ']'); attachmentLabels.push(path.split(/[\\/]/).pop() || path); }
  }
  if (pendingSelection) { fileBlocks.push('[Editor selection]\n```\n' + pendingSelection.slice(0, 30000) + '\n```'); attachmentLabels.push('Editor selection'); }
  for (const el of pendingElements) { fileBlocks.push(browserAttachmentBlock(el)); attachmentLabels.push(el.kind === 'selection' ? 'Page text' : (el.label || el.tag || 'element')); }
  if (fileBlocks.length) contextParts.push(fileBlocks.join('\n\n'));
  if (attachmentLabels.length) visibleParts.push('Attachments: ' + attachmentLabels.slice(0, 8).join(', '));
  const userDisplayText = visibleParts.filter(Boolean).join('\n');
  const privateContext = contextParts.join('\n\n');
  const imgs = pendingImages.slice();
  if (P().vision) for (const el of pendingElements) { if (el.image && imgs.length < 4) imgs.push({ name: (el.label || 'element') + '.jpg', dataUrl: el.image }); }
  pendingFilePaths.length = 0; pendingTextFiles.length = 0; pendingImages.length = 0; pendingElements.length = 0; pendingSelection = ''; renderAttachTray();
  $('input').value = ''; autoSize();
  sendPreparing = false; csSetPrimaryPreparing(false);
  if (S.openCodeCLI) await runOpenCodeChat(userDisplayText, userDisplayText, privateContext);
  else await runAgent(userDisplayText, imgs, privateContext);
}
$('sendBtn').onclick = () => { if (csPrimaryMode() === 'stop') csStopActiveRun(); else send(); };
$('input').addEventListener('keydown', e => { if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); if (csPrimaryMode() === 'stop') csStopActiveRun(); else send(); } });
$('input').addEventListener('input', () => { autoSize(); csUpdatePrimaryButton(); });
$('sessNew').onclick = newSession;
$('sessFilter').addEventListener('input', renderSessions);
// Chat history / compress / new now live in the File menu. Keep shared helpers so the
// context popover and menubar invoke the exact same implementations.
function csNewChat() { return newSession(); }
function csOpenHistory() { if (!(curView === 'sessions' && !$('app').classList.contains('nosidebar'))) showView('sessions'); }
function csCompress() { if (!ctrl && !compressing) { setBusy(true, 'Compressing context…'); return compressNow(true).finally(() => { setBusy(false); }); } }
$('sbCtx').onclick = () => $('ctxRing').click();
$('csQueuedSendNow')?.addEventListener('click', () => csSendQueuedNow());
$('csQueuedInput')?.addEventListener('input', e => csUpdateQueuedDraft(e.target.value));
$('ctxRing').onclick = e => { e.stopPropagation(); const pop = $('ctxPop'); pop.hidden = !pop.hidden; if (!pop.hidden) updateMeters(); };
$('ctxCompress').onclick = () => { $('ctxPop').hidden = true; csCompress(); };
document.addEventListener('click', e => { if (!$('ctxPop').hidden && !e.target.closest('#ctxPop')) $('ctxPop').hidden = true; });
document.addEventListener('keydown', e => { if (e.key === 'Escape') $('ctxPop').hidden = true; });
$('provQuick').onchange = e => {
  const v = String(e.target.value), at = v.indexOf('::'), pid = at < 0 ? v : v.slice(0, at), mid = at < 0 ? '' : v.slice(at + 2);
  // OpenCode CLI model selection: store it in OpenCode's own config, not the CodeSpace providers.
  if (pid === 'opencode') {
    if (mid) bcall('/opencode/auth/set', { model: mid }).then(() => { addNote('OpenCode model set to ' + mid + '.'); }).catch(err => addErr('Could not save OpenCode model: ' + err.message));
    if (openCodeModelsCache) openCodeModelsCache.configured = mid;
    syncModelBtn && syncModelBtn();
    return;
  }
  if (v === 'copilot::auto') {
    const act = P();
    if (!act || !copilotEligibleModel(act, act.model)) {
      const first = modelPickerItems().free[0]; // first free model of any enabled provider
      if (!first || !first.id) { addNote('CodeSpace Copilot needs at least one free model. Add or refresh free models in Models.'); S.copilotAuto = false; fillQuick(); return; }
      S.activeId = first.p.id; first.p.model = first.id;
    }
    S.copilotAuto = true; COPILOT_LAST_OK = '';
    S.updated = Date.now(); saveLocal(); fillQuick(); updateMeters(); syncOpenCodeUI(); if (B.ok) pushConfig();
    return;
  }
  const p = S.providers.find(x => x.id === pid); if (!p) return;
  S.copilotAuto = false; COPILOT_LAST_OK = '';
  if (S.chatZaiCLI && !isChatZaiProvider(p)) {
    S.chatZaiCLI = false; S.chatZaiPrevId = ''; S.updated = Date.now(); saveLocal();
    if (B.ok) { pushConfig(); bcall('/chat-zai/stop').catch(() => {}); }
    addNote('Chat Z.ai mode disabled because you selected another provider.');
  }
  S.activeId = pid; if (mid) p.model = mid;
  S.updated = Date.now(); saveLocal(); updateMeters(); syncOpenCodeUI();
  const mi = modelReasoningInfo(p);
  if (mi && (mi.supported === false || (Array.isArray(mi.efforts) && !mi.efforts.includes(S.thinkLevel))) && S.thinkLevel !== 'off') setThinkingStatus('unsupported', 'Thinking level not supported', 'The selected model does not advertise the requested effort. Choose a supported level or Think: Off.');
  else if (S.thinkLevel !== 'off') setThinkingStatus('warning', 'Think: ' + S.thinkLevel + ' · support not yet verified', 'CodeSpace will send a reasoning request parameter. Provider documentation and model support vary; a returned reasoning delta/token signal confirms reasoning data, but not necessarily the exact requested effort level.');
  if (B.ok) pushConfig();
};
const ROUTE_LABEL = { codespace: 'CodeSpace', opencode: 'OpenCode', zai: 'Chat Z.ai' };
const currentRoute = () => S.openCodeCLI ? 'opencode' : S.chatZaiCLI ? 'zai' : 'codespace';
let lastOpenCodeStatus = null; // result of the real /opencode/status probe (never faked)

/* v42 diagnostics. Unique prefix so a device logcat/console capture can be filtered:
   `adb logcat | grep OPENCODE_SELECT_V42`. Temporary instrumentation for the selection bug. */
function ocLog(...args) { try { console.log('[OPENCODE_SELECT_V42]', ...args); } catch {} }

/* v43 workspace-routing diagnostics. Unique prefix `[OPENCODE_WORKSPACE_V43]`. Written to the
   WebView console AND pushed to the native /diag/log endpoint so a physical-device capture of
   /sdcard/Download/codespace-diagnostics.txt shows the REAL workspace state and route (the web
   console alone is not captured there). Never throws, never blocks. */
function ocWsLog(event, data) {
  let line;
  try { line = '[OPENCODE_WORKSPACE_V43] ' + event + (data === undefined ? '' : ' ' + JSON.stringify(data)); }
  catch (e) { line = '[OPENCODE_WORKSPACE_V43] ' + event; }
  try { console.log(line); } catch (e) {}
  try {
    if (typeof csNativeCall === 'function' && window.CodeSpaceNative &&
        typeof window.CodeSpaceNative.localApiCall === 'function') {
      csNativeCall('/diag/log', { msg: line }).catch(() => {});
    }
  } catch (e) {}
  return line;
}

/* True when the Android-native OpenCode runtime is genuinely usable. The native /opencode/status
   reports termuxState OK only after a real `opencode --version` succeeded. We do NOT require an
   API key, a remote server, OpenCode Zen or a model list to enable the CLI *execution* option —
   auth/models are configured inside OpenCode separately. */
function opencodeRuntimeAvailable() {
  const s = lastOpenCodeStatus;
  if (!s || typeof s !== 'object') return false;
  if (s.termuxState === 'OK') return true;
  return !!(s.installed && s.runtimeKind && s.runtimeKind !== 'NONE');
}

/* Single-flight probe of the real runtime. Multiple UI paths (boot, menu-open, tap, settings, send)
   previously each launched their own /opencode/status RUN_COMMAND probe with no coordination; two
   concurrent Termux probes can make one fail transiently, which vetoed selection. All callers now
   share one in-flight promise and the SAME result is written to lastOpenCodeStatus. */
let opencodeStatusInFlight = null;
function refreshOpenCodeStatus() {
  if (opencodeStatusInFlight) return opencodeStatusInFlight;
  ocLog('probe:start /opencode/status');
  opencodeStatusInFlight = (async () => {
    try {
      if (typeof bcall === 'function') {
        const s = await bcall('/opencode/status', {}, undefined);
        if (s && typeof s === 'object') lastOpenCodeStatus = s;
      }
    } catch (e) { ocLog('probe:error', e && e.message); }
    ocLog('probe:done', JSON.stringify({ termuxState: lastOpenCodeStatus && lastOpenCodeStatus.termuxState, installed: lastOpenCodeStatus && lastOpenCodeStatus.installed, runtimeKind: lastOpenCodeStatus && lastOpenCodeStatus.runtimeKind }));
    if (typeof syncOpenCodeUI === 'function') syncOpenCodeUI();
    return lastOpenCodeStatus;
  })();
  opencodeStatusInFlight.then(
    () => { opencodeStatusInFlight = null; },
    () => { opencodeStatusInFlight = null; }
  );
  return opencodeStatusInFlight;
}
/* Wait for an already-running probe (boot/menu-open) without starting a new one. A tap must never
   launch a *fresh* Termux probe: a transient failure would overwrite a valid cached OK status and
   veto the selection even though the menu already showed the CLI as ready. */
async function awaitOpenCodeStatusIfInFlight() {
  if (opencodeStatusInFlight) { try { await opencodeStatusInFlight; } catch {} }
  return lastOpenCodeStatus;
}
/* Canonical "select OpenCode CLI" commit. Writes the SAME state the selector reads (currentRoute)
   and the composer dispatches on (send), persists it, and synchronizes the UI. Nothing else owns
   the selection — this is the single source of truth, so a refresh cannot overwrite it. */
function selectOpenCodeLocal(status) {
  ocLog('selectOpenCodeLocal:enter', JSON.stringify({ before: { openCodeCLI: S.openCodeCLI, chatZaiCLI: S.chatZaiCLI, copilotAuto: S.copilotAuto }, status: status && status.termuxState }));
  S.openCodeCLI = true;
  S.chatZaiCLI = false;
  S.copilotAuto = false;
  S.updated = Date.now();
  saveLocal();
  ocLog('selectOpenCodeLocal:after-assign+save', JSON.stringify({ openCodeCLI: S.openCodeCLI, chatZaiCLI: S.chatZaiCLI, copilotAuto: S.copilotAuto, updated: S.updated, persisted: (() => { try { return JSON.parse(localStorage.getItem('agent3.state') || '{}').openCodeCLI; } catch { return 'n/a'; } })(), currentRoute: currentRoute() }));
  try { if (typeof syncMode === 'function') syncMode(); } catch {}
  try { if (typeof updateMeters === 'function') updateMeters(); } catch {}
  try { if (typeof syncOpenCodeUI === 'function') syncOpenCodeUI(); } catch {}
  if (B.ok) { try { pushConfig(); } catch {} }
  ocLog('selectOpenCodeLocal:after-ui-sync', JSON.stringify({ currentRoute: currentRoute(), btnRoute: (() => { try { return $('routeBtn').dataset.route; } catch { return 'n/a'; } })(), btnLabel: (() => { try { const t = $('routeBtn').querySelector('.rt-txt'); return t ? t.textContent : 'n/a'; } catch { return 'n/a'; } })() }));
  const ver = status && status.version ? status.version : 'version unknown';
  const kind = status && status.runtimeKind ? status.runtimeKind : 'local';
  addNote('OpenCode CLI — Android Local enabled (' + ver + ', ' + kind + '). Chat messages now run the real OpenCode CLI on this device against your selected Android folder. Click the engine selector again to go back.');
}

let openCodeModelsCache = null; // OpenCode's own model IDs, shown only while OpenCode CLI mode is active
let openCodeModelsShown = false;

/* Populate the model selector with ONLY OpenCode models while OpenCode CLI mode is active. Uses
   the real /opencode/models endpoint (dynamic discovery from the installed CLI); CodeSpace/Chat-Z
   providers are never shown in this mode. Known free IDs are grouped Free (including Big Pickle,
   whose ID has no `-free` suffix); unavailable selections are never silently replaced. */
async function fillOpenCodeQuick(force) {
  const q = $('provQuick'); if (!q) return;
  openCodeModelsShown = true;
  // Capture the user's current selection BEFORE any await: a concurrent provider refresh (fillQuick)
  // must never make us forget which OpenCode model the user had picked.
  const prev = q.value;
  const prevId = prev.startsWith('opencode::') ? prev.slice('opencode::'.length) : '';
  try {
    if (!openCodeModelsCache || force) openCodeModelsCache = await bcall('/opencode/models', force ? { refresh: true } : {});
    const cache = openCodeModelsCache || {};
    const models = Array.isArray(cache.models) ? cache.models.map(String).filter(Boolean) : [];
    if (cache.error && !models.length) {
      // Discovery failed: keep whatever options exist and report clearly (never a silent empty list).
      addNote('OpenCode model list could not be loaded: ' + String(cache.error).slice(0, 240) + (q.children.length ? ' Keeping the previously loaded models.' : ' Check the CLI in Settings → OpenCode CLI.'));
      if (typeof syncModelBtn === 'function') syncModelBtn();
      return;
    }
    if (!models.length) { addNote('OpenCode reported no models for the current setup. Sign in to a provider or add a key in Settings → OpenCode CLI.'); return; }
    // Publish to the shared model picker so the popup shows only OpenCode models.
    if (typeof globalThis !== 'undefined') globalThis.__opencodeModelIds = models.slice();
    const free = Array.isArray(cache.free) && cache.free.length ? cache.free.map(String) : models.filter(isFreeOpenCodeModel);
    const paid = Array.isArray(cache.paid) && cache.paid.length ? cache.paid.map(String) : models.filter(id => !isFreeOpenCodeModel(id));
    const cur = String(cache.configured || cache.default || '');
    // v47.2: ids are case-sensitive. Map a mis-cased saved id to the exact discovered id instead of
    // showing it as unavailable (the CLI rejects "Opencode/big-pickle" with provider.no-route).
    const exactId = id => models.find(m => m.toLowerCase() === String(id || '').toLowerCase()) || '';
    const exactCur = exactId(cur), exactPrev = exactId(prevId);
    // v47.1: OpenCode requires provider/model. A bare id is rejected with "Invalid model reference".
    if (cur && !cur.includes('/')) addErr('The saved OpenCode model "' + cur + '" has no provider prefix. Set it to provider/model (for example opencode/big-pickle) in Settings → OpenCode CLI.');
    q.innerHTML = '';
    const addGroup = (label, list) => {
      if (!list.length) return;
      const g = document.createElement('optgroup'); g.label = label + ' (' + list.length + ')';
      list.forEach(id => { const o = document.createElement('option'); o.value = 'opencode::' + id; o.textContent = id; g.appendChild(o); });
      q.appendChild(g);
    };
    // A previously selected model that is gone is shown as unavailable (never silently swapped).
    if (prevId && !exactPrev) {
      const o = document.createElement('option'); o.value = 'opencode::' + prevId; o.textContent = prevId + ' (unavailable)'; o.disabled = true; q.appendChild(o);
    }
    addGroup('Free models', free);
    addGroup('Paid models', paid);
    // Selection precedence: keep the user's current pick (a mis-cased id resolves to the exact
    // discovered id); if it is truly gone it stays selected as unavailable and is reported below.
    const want = prevId ? (exactPrev || prevId) : (exactCur || models[0] || '');
    q.value = 'opencode::' + want;
    if (prevId && !exactPrev) addErr('The selected OpenCode model "' + prevId + '" is no longer available. The list was refreshed — choose a model to continue.');
    if (typeof syncModelBtn === 'function') syncModelBtn();
  } catch (e) {
    addNote('OpenCode model list could not be loaded: ' + String(e && e.message || e) + (q.children.length ? ' Keeping the current selection.' : ''));
  }
}
function syncThinkVisibility() {
  const ts = $('thinkSel'); if (!ts) return;
  const p = S.providers.find(x => x.id === S.activeId) || S.providers[0];
  ts.hidden = !thinkingSupported(p);                 // unsupported model (or OpenCode): the control disappears entirely
}
function syncOpenCodeUI() {
  const btn = $('routeBtn'); if (!btn) return;
  const route = currentRoute(), ready = !!(B.ok && B.info && B.info.root), on = route === 'opencode';
  ocLog('syncOpenCodeUI:render', JSON.stringify({ route, on, openCodeCLI: S.openCodeCLI, chatZaiCLI: S.chatZaiCLI }));
  btn.dataset.route = route; btn.classList.toggle('on', route !== 'codespace');
  btn.querySelector('.rt-txt').textContent = ROUTE_LABEL[route];
  btn.setAttribute('aria-label', 'Chat engine: ' + ROUTE_LABEL[route]);
  btn.title = route === 'opencode' ? 'OpenCode CLI is answering. Open the menu to switch back to CodeSpace.'
    : route === 'zai' ? 'Chat Z.ai is answering. Open the menu to switch back to CodeSpace.'
    : 'Choose which engine answers your messages.';
  $('routeMenu').querySelectorAll('[data-route]').forEach(o => {
    const r = o.dataset.route; o.setAttribute('aria-checked', String(r === route));
    const localNative = L.bridgeUrl === 'codespace-native://local';
    const androidFolder = isAndroidFolderWorkspace();
    const nativeMode = localNative || androidFolder;
    const cliOk = opencodeRuntimeAvailable();
    // Android/Termux runtime OK -> CLI is enabled regardless of API keys or model lists.
    // Remote workspaces keep the previous "needs bridge + folder" rule.
    const ocReady = nativeMode ? cliOk : ready;
    o.classList.toggle('notready', (r === 'opencode' && !ocReady) || (r === 'zai' && !B.ok));
    if (r === 'opencode') {
      o.disabled = false; // never block the click; an unavailable runtime shows a clear message on tap
      o.title = nativeMode
        ? (cliOk
            ? 'OpenCode CLI — Android Local is available; it runs on this device against your selected folder.'
            : 'OpenCode CLI is unavailable on this Android device: ' + ((lastOpenCodeStatus && lastOpenCodeStatus.message) || 'runtime not ready') + '. Tap to see setup steps. No automatic switch to OpenCode Zen.')
        : (!ready ? 'Needs a connected bridge and an open workspace folder.' : 'OpenCode CLI on the remote server.');
      // Small inline availability hint without changing the layout.
      const small = o.querySelector('.perm-option-copy small');
      if (small) small.textContent = nativeMode
        ? (cliOk ? 'Android Termux · ready' : 'Android Termux · unavailable')
        : 'Uses OpenCode’s own login';
    }
  });
  $('modeSel').disabled = on; $('saverBtn').disabled = on;
  // Keep the model and thinking-level selectors enabled in OpenCode CLI mode so the user can
  // choose the model (`opencode run --model`) and reasoning effort passed on every run.
  const ts = $('thinkSel'); if (ts) ts.disabled = false;
  $('provQuick').disabled = false;
  if (ts) ts.title = on ? 'Thinking effort passed to OpenCode CLI for this run.' : 'Requests a thinking effort from the model (depends on provider/model support).';
  $('modeSel').title = on ? 'OpenCode CLI uses its own agent; the CodeSpace mode selector is paused.' : 'Ask chats only; Agent uses tools; Multi-agent adds separate planning and independent QA calls.';
  $('provQuick').title = on ? 'Choose the model passed to OpenCode CLI (opencode run --model).' : 'Choose a model. CodeSpace Copilot switches models automatically; Free models are IDs ending in :free and Chat Z.ai models; Paid models are everything else.';
  // In OpenCode CLI mode show ONLY OpenCode models; otherwise restore the CodeSpace provider list.
  if (on) { if (typeof fillOpenCodeQuick === 'function') fillOpenCodeQuick(); }
  else if (openCodeModelsShown) {
    openCodeModelsShown = false; openCodeModelsCache = null;
    if (typeof globalThis !== 'undefined') globalThis.__opencodeModelIds = null;
    if (typeof fillQuick === 'function') fillQuick();
  }
  syncThinkVisibility();
  if (typeof syncModelBtn === 'function') syncModelBtn();
}
const syncMode = () => { $('modeSel').value = !S.agentOn ? 'ask' : (S.multiAgent ? 'multi' : 'agent'); const ts = $('thinkSel'); if (ts) ts.value = ['low', 'medium', 'high'].includes(S.thinkLevel) ? S.thinkLevel : 'off'; if (typeof syncPermissionUI === 'function') syncPermissionUI(); const on = S.tokenSaver !== false; $('saverBtn').classList.toggle('on', on); $('saverBtn').setAttribute('aria-checked', String(on)); syncOpenCodeUI(); };

/* ================= Chat Z.ai: local bridge + composer toggle ================= */
function ensureChatZaiProvider() {
  // Match only the built-in local bridge provider; do not overwrite a user's separately configured Chat Z.ai API endpoint.
  let p = S.providers.find(x => x && (x.providerKey === 'chat-zai' || x.id === 'chat-zai' || x.id === 'chat-zai-local'));
  if (!p) {
    p = { id: 'chat-zai-local', name: 'Chat Z.ai (local bridge)', format: 'openai', base: 'http://127.0.0.1:9876/v1', path: '/chat/completions', model: '', models: [], key: '', auth: 'none', ctx: 128000, vision: false, chatZai: true, extra: '', extraBody: '' };
    S.providers.push(p);
  }
  p.chatZai = true; p.providerKey = 'chat-zai'; p.format = 'openai';
  p.base = 'http://127.0.0.1:9876/v1'; p.path = '/chat/completions'; p.auth = 'none'; p.key = '';
  if (!Array.isArray(p.models)) p.models = [];
  return p;
}
function applyChatZaiModels(provider, models) {
  const list = [...new Set((Array.isArray(models) ? models : []).map(x => String(x || '').trim()).filter(Boolean))];
  if (!list.length) throw new Error('Chat Z.ai did not provide any model IDs.');
  provider.models = list;
  if (!list.includes(provider.model)) provider.model = list[0];
  provider.vision = false; // the current chat.z.ai guest adapter does not expose image input.
}
let chatZaiResumePromise = null;
async function resumeChatZaiMode() {
  if (chatZaiResumePromise) return chatZaiResumePromise;
  chatZaiResumePromise = (async () => {
    const p = ensureChatZaiProvider();
    try {
      const result = await bcall('/chat-zai/start');
      applyChatZaiModels(p, result.models);
      S.chatZaiCLI = true; S.openCodeCLI = false; S.activeId = p.id; S.copilotAuto = false; COPILOT_LAST_OK = '';
      S.updated = Date.now(); saveLocal(); fillQuick(); syncMode(); updateMeters();
      addNote('Chat Z.ai bridge restored. Select a Chat Z.ai model in the model selector and send your next message.');
      return true;
    } catch (e) {
      S.chatZaiCLI = false;
      const prev = S.providers.find(x => x.id === S.chatZaiPrevId && !isChatZaiProvider(x)) || S.providers.find(x => !isChatZaiProvider(x));
      if (prev) S.activeId = prev.id;
      S.chatZaiPrevId = ''; S.updated = Date.now(); saveLocal(); fillQuick(); syncMode();
      addErr('Could not restore Chat Z.ai mode: ' + e.message);
      throw e;
    }
  })().finally(() => { chatZaiResumePromise = null; });
  return chatZaiResumePromise;
}
async function toggleChatZai() {
  const btn = $('routeBtn');
  if (S.chatZaiCLI) {
    S.chatZaiCLI = false;
    const prev = S.providers.find(x => x.id === S.chatZaiPrevId && !isChatZaiProvider(x)) || S.providers.find(x => !isChatZaiProvider(x));
    if (prev) S.activeId = prev.id;
    S.chatZaiPrevId = ''; S.updated = Date.now(); saveLocal(); if (B.ok) pushConfig(); fillQuick(); syncMode(); updateMeters();
    if (B.ok) bcall('/chat-zai/stop').catch(e => console.warn('Chat Z.ai stop failed:', e));
    addNote('Chat Z.ai mode disabled. New messages will use your selected CodeSpace provider.');
    return;
  }
  if (!B.ok) { addErr('Chat Z.ai cannot start: the Agent Bridge is not connected. Open Settings > Bridge, connect the bridge URL and token, then click Chat Z.ai again.'); return; }
  if (S.openCodeCLI) { S.openCodeCLI = false; }
  const previous = S.providers.find(x => x.id === S.activeId && !isChatZaiProvider(x)) || S.providers.find(x => !isChatZaiProvider(x));
  const p = ensureChatZaiProvider();
  if (previous) S.chatZaiPrevId = previous.id;
  btn.disabled = true; btn.title = 'Starting the local Chat Z.ai browser bridge…';
  try {
    const result = await bcall('/chat-zai/start');
    applyChatZaiModels(p, result.models);
    S.activeId = p.id; S.chatZaiCLI = true; S.openCodeCLI = false; S.copilotAuto = false; COPILOT_LAST_OK = '';
    S.updated = Date.now(); saveLocal(); if (B.ok) pushConfig(); fillQuick(); syncMode(); updateMeters();
    addNote('Chat Z.ai mode enabled. The next message will use the selected Chat Z.ai model directly in this chat. Click Chat Z.ai again to switch back.');
  } catch (e) {
    S.chatZaiCLI = false;
    const prev = S.providers.find(x => x.id === S.chatZaiPrevId && !isChatZaiProvider(x)) || S.providers.find(x => !isChatZaiProvider(x));
    if (prev) S.activeId = prev.id;
    S.chatZaiPrevId = ''; S.updated = Date.now(); saveLocal(); if (B.ok) pushConfig(); fillQuick(); syncMode();
    addErr('Could not start Chat Z.ai: ' + e.message);
    /* 3.13.19: in the desktop app the sign-in now happens inside CodeSpace — open chat.z.ai in
       the Integrated Browser panel; once signed in, the session is captured automatically and
       the next click on Chat Z.ai succeeds without any external browser window. */
    if (DESKTOP_EMBED) {
      addNote('Opening chat.z.ai in the CodeSpace Browser panel. Sign in there if needed — CodeSpace captures the session automatically — then click Chat Z.ai again.');
      openChatZaiInBrowser();
    } else {
      addErr('Check that Chrome or Edge is installed and that the CodeSpace folder has been installed with npm install.');
    }
  } finally { btn.disabled = false; syncOpenCodeUI(); }
}

/* ================= OpenCode: install + saved API key ================= */
const ocMsg = (t, bad) => { const e = $('ocMsg'); if (!e) return; e.textContent = t || ''; e.style.color = bad ? 'var(--err)' : ''; };
async function ocRefresh() {
  const st = $('ocStatus'); if (!st) return;
  try {
    const s = await bcall('/opencode/status');
    lastOpenCodeStatus = s;
    const android = !!(s.platform === 'android' || s.runtimeKind || s.termuxInstalled !== undefined || L.bridgeUrl === 'codespace-native://local');
    let detail = '';
    if (android && s.termuxInstalled !== undefined) {
      const perm = s.termuxPermissionGranted ? 'permission granted' : 'permission NOT granted';
      const inst = s.termuxInstalled ? 'Termux installed' : 'Termux NOT installed';
      detail = ' [Termux: ' + inst + ', ' + perm + ', state: ' + (s.termuxState || '?') + ']';
      // Auto-request the RUN_COMMAND permission once when Termux is installed but not granted.
      window.__ocPermTried = window.__ocPermTried || {};
      if (s.termuxInstalled && !s.termuxPermissionGranted && !window.__ocPermTried.termux) {
        window.__ocPermTried.termux = true;
        bcall('/opencode/termux/permission', {}).then(() => setTimeout(() => ocRefresh(), 800)).catch(() => {});
      }
    }
    st.textContent = (s.installed
      ? 'OpenCode ' + (s.version || '') + ' is ready' + (android ? ' on this Android device (' + (s.runtimeKind || 'local') + ')' : ' on this computer') + '.'
      : (s.message || 'OpenCode is not installed on this computer.')) + detail;
    $('ocInstall').hidden = !!s.installed || !s.canInstall;
    const a = await bcall('/opencode/auth/get');
    $('ocProvList').innerHTML = ''; a.providers.forEach(p => { const o = document.createElement('option'); o.value = p.id; o.label = p.label; $('ocProvList').appendChild(o); });
    const saved = a.providers.filter(p => p.saved).map(p => p.label + ' (' + p.hint + ')');
    $('ocSaved').textContent = saved.length ? 'Saved keys: ' + saved.join(', ') : 'No OpenCode API key saved yet.';
    if (document.activeElement !== $('ocModel')) $('ocModel').value = a.model || '';
    if (typeof ocRenderKeys === 'function') ocRenderKeys();
    // Keep the chat route menu's OpenCode ready-state in sync with the real probe result.
    if (typeof syncOpenCodeUI === 'function') syncOpenCodeUI();
  } catch (e) { st.textContent = 'Could not check OpenCode: ' + e.message; }
}
async function ocInstallRun() {
  const btn = $('ocInstall'); btn.disabled = true; ocMsg('Starting the install…');
  let good = false;
  try {
    if (L.bridgeUrl === 'codespace-native://local' || isAndroidFolderWorkspace()) {
      // Native: setup guidance is returned as JSON, not SSE. Installation of a real CLI on
      // Android requires Termux or a bundled binary; this never fakes success.
      const res = await bcall('/opencode/install', {});
      ocMsg(res.message || 'OpenCode CLI setup requires Termux or a bundled Android-compatible binary.');
      good = false; // a fresh --version probe decides availability; never assume installed
      return false;
    }
    const r = await fetch(L.bridgeUrl.replace(/\/+$/, '') + '/opencode/install', { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + L.bridgeToken }, body: '{}' });
    if (!r.ok || !r.body) { const d = await r.json().catch(() => ({})); throw new Error(d.error || 'The install request failed (' + r.status + ').'); }
    const reader = r.body.getReader(), dec = new TextDecoder(); let buf = '', done = null;
    for (;;) {
      const { value, done: end } = await reader.read(); if (end) break;
      buf += dec.decode(value, { stream: true }); let i;
      while ((i = buf.indexOf('\n\n')) >= 0) {
        const line = buf.slice(0, i).replace(/^data: /, ''); buf = buf.slice(i + 2);
        try { const ev = JSON.parse(line); if (ev.type === 'progress') ocMsg(ev.message); else if (ev.type === 'done') done = ev; } catch {}
      }
    }
    if (!done) throw new Error('The install ended without a result.');
    if (!done.ok) throw new Error(done.error || 'The install failed.');
    ocMsg('OpenCode ' + ((done.status && done.status.version) || '') + ' is installed.'); good = true;
  } catch (e) { ocMsg('Install failed: ' + e.message + ' You can also install OpenCode yourself (npm i -g opencode-ai) or set OPENCODE_BIN, then restart the bridge.', true); }
  finally { btn.disabled = false; ocRefresh(); }
  return good;
}
$('ocInstall').onclick = () => { if (!B.ok) { ocMsg('Connect the terminal bridge first.', true); return; } ocInstallRun(); };
$('ocRecheck').onclick = () => { ocMsg(''); ocRefresh(); };
// Native reports the RUN_COMMAND permission result; refresh settings so the state is current.
try {
  window.addEventListener('codespace-termux-permission', () => {
    if (typeof ocRefresh === 'function') setTimeout(() => ocRefresh(), 300);
  });
} catch {}
/* Render saved OpenCode API keys as clickable chips. Clicking a key makes it active (so when one
   key hits its quota you switch to the next). A ✕ removes a key. */
async function ocRenderKeys() {
  const box = $('ocKeyList'); if (!box) return;
  try {
    const data = await bcall('/opencode/keys/list', {});
    const keys = (data && data.keys) || [];
    box.textContent = '';
    if (!keys.length) { box.textContent = 'No API keys saved yet.'; return; }
    keys.forEach(k => {
      const chip = document.createElement('span');
      chip.style.cssText = 'display:inline-flex;align-items:center;gap:4px;border:1px solid var(--line);border-radius:6px;padding:2px 6px;margin:2px;cursor:pointer;' + (k.active ? 'border-color:var(--accent);' : '');
      const label = document.createElement('span');
      label.textContent = (k.active ? '● ' : '') + (k.label || k.provider) + ' ' + (k.hint || '');
      label.title = k.active ? 'Active — click to keep' : 'Click to use this key';
      label.onclick = async () => {
        if (k.active) return;
        try { await bcall('/opencode/keys/select', { id: k.id }); ocMsg('Switched to ' + (k.label || k.provider) + '.'); ocRenderKeys(); }
        catch (e) { ocMsg(e.message, true); }
      };
      const x = document.createElement('span'); x.textContent = '✕'; x.title = 'Remove this key';
      x.onclick = async e => { e.stopPropagation(); try { await bcall('/opencode/keys/remove', { id: k.id }); ocMsg('Key removed.'); ocRenderKeys(); } catch (er) { ocMsg(er.message, true); } };
      chip.appendChild(label); chip.appendChild(x); box.appendChild(chip);
    });
  } catch (e) { box.textContent = 'Could not load keys: ' + e.message; }
}

$('ocSaveKey').onclick = async () => {
  if (!B.ok) { ocMsg('Connect the terminal bridge first.', true); return; }
  const key = $('ocKey').value.trim(), model = $('ocModel').value.trim();
  if (model) { try { await bcall('/opencode/auth/set', { model }); } catch (e) { ocMsg(e.message, true); return; } }
  if (key) {
    const provider = $('ocProv').value.trim().toLowerCase() || 'opencode';
    try { await bcall('/opencode/keys/add', { provider, key }); $('ocKey').value = ''; ocMsg('API key saved. Click it below to switch to it when a key hits its limit.'); }
    catch (e) { ocMsg(e.message, true); return; }
  } else if (model) ocMsg('Default model saved.');
  ocRefresh();
};
$('ocClearKey').onclick = async () => {
  if (!B.ok) { ocMsg('Connect the terminal bridge first.', true); return; }
  const id = $('ocProv').value.trim().toLowerCase() || 'opencode';
  if (!confirm('Remove the saved OpenCode API key for \"' + id + '\"?')) return;
  try { await bcall('/opencode/auth/set', { provider: id, clear: true }); ocMsg('Removed the saved key for ' + id + '.'); ocRefresh(); }
  catch (e) { ocMsg(e.message, true); }
};

/* True when the active workspace is a folder on the Android device (SAF tree or built-in
   device-storage browser). Such folders exist only behind the native bridge — no native CLI
   (OpenCode included) running on the remote sandbox can access them.
   Prefer the authoritative native answer (hasLocalWorkspace) so detection survives stale
   B.info after a folder pick, server switch, reconnect or app restart; fall back to the
   cached /info indicators for builds/hosts where the native method is unavailable. */
/* Canonical workspace state from the native bridge — the single source of truth shared by chat,
   file tools and OpenCode CLI. Set by refreshWorkspaceInfo(); null until first successful read. */
let activeWorkspaceState = null;

function isAndroidFolderWorkspace() {
  // v43: canonical native state is definitive when it carries the workspace kind. A non-app-private
  // kind means the user HAS selected a folder on the device, even if it is currently unavailable
  // (revoked permission) — that must never be mistaken for "no Android workspace" and fall through
  // to the remote server.
  if (activeWorkspaceState && activeWorkspaceState.platform === 'android' && activeWorkspaceState.kind) {
    return activeWorkspaceState.kind !== 'app-private';
  }
  try {
    if (window.CodeSpaceNative && typeof window.CodeSpaceNative.hasLocalWorkspace === 'function' &&
        window.CodeSpaceNative.hasLocalWorkspace()) return true;
  } catch {}
  if (activeWorkspaceState && activeWorkspaceState.available && activeWorkspaceState.platform === 'android') return true;
  const i = B.info || {};
  return i.platform === 'android' || i.fileProvider === 'android-native-bridge' ||
    i.safWorkspace === true || /^saf:\/\//.test(String(i.root || ''));
}

/* Re-fetch the canonical native workspace state + /info so all consumers see one consistent,
   validated workspace (survives folder pick, server switch, reconnect, restart, permission loss).
   v43: query the native adapter DIRECTLY — /workspace/state and /info are pure device endpoints,
   so a stale hasLocalWorkspace()/remote /info can no longer hide a selected Android folder (the
   old bcall() gate did exactly that and sent OpenCode to the remote server, which has no Android
   folder and replied "Open a workspace folder in My Chat Agent first."). */
async function refreshWorkspaceInfo() {
  const log = (typeof ocWsLog === 'function') ? ocWsLog : function () {};
  const nativeAdapter = !!(typeof csNativeCall === 'function' && window.CodeSpaceNative &&
    typeof window.CodeSpaceNative.localApiCall === 'function');
  if (nativeAdapter) {
    try {
      const st = await csNativeCall('/workspace/state', {}, undefined);
      if (st && typeof st === 'object' && st.ok) activeWorkspaceState = st;
    } catch (e) { log('workspace/state error', String((e && e.message) || e)); }
    const androidSelected = !!(activeWorkspaceState && activeWorkspaceState.platform === 'android' &&
      activeWorkspaceState.kind && activeWorkspaceState.kind !== 'app-private');
    if (androidSelected) {
      // The device is authoritative: never overwrite a valid Android workspace with stale remote /info.
      try {
        const info = await csNativeCall('/info', {}, undefined);
        if (info && typeof info === 'object') { B.info = info; B.ok = true; }
      } catch (e) { log('/info (native) error', String((e && e.message) || e)); }
    } else {
      // No Android folder selected: the selected remote/Local bridge owns /info.
      try {
        const info = await bcall('/info', {}, undefined);
        if (info && typeof info === 'object') { B.info = info; B.ok = true; }
      } catch (e) { log('/info error', String((e && e.message) || e)); }
    }
    const i = B.info || {};
    log('refreshWorkspaceInfo', {
      bridgeUrl: L.bridgeUrl,
      hasLocalWorkspace: (() => { try { return !!(window.CodeSpaceNative && typeof window.CodeSpaceNative.hasLocalWorkspace === 'function' && window.CodeSpaceNative.hasLocalWorkspace()); } catch (e) { return 'error'; } })(),
      workspaceState: activeWorkspaceState,
      info: { platform: i.platform || null, root: i.root || null, fileProvider: i.fileProvider || null, safWorkspace: !!i.safWorkspace, workspaceKind: i.workspaceKind || null },
      isAndroidFolderWorkspace: isAndroidFolderWorkspace()
    });
    return;
  }
  // No native adapter (desktop/browser): the remote bridge is authoritative.
  try {
    if (typeof bcall === 'function') {
      try {
        const st = await bcall('/workspace/state', {}, undefined);
        if (st && typeof st === 'object' && st.ok) activeWorkspaceState = st;
      } catch {}
      const info = await bcall('/info', {}, undefined);
      if (info && typeof info === 'object') { B.info = info; B.ok = true; }
    }
  } catch {}
}

/* Permanently decline OpenCode CLI against an Android folder: clear any stale mode state and
   route the user to OpenCode Zen. Returns true when it handled the request. */
function declineOpenCodeForAndroidFolder(why) {
  if (S.openCodeCLI) {
    S.openCodeCLI = false; S.updated = Date.now(); saveLocal();
    if (typeof syncMode === 'function') syncMode();
    if (typeof updateMeters === 'function') updateMeters();
    if (B.ok && typeof pushConfig === 'function') pushConfig();
  }
  redirectToOpenCodeZen(why || 'OpenCode CLI cannot read files from a folder on your Android device.');
  return true;
}

/* Send the user to Providers → OpenCode Zen with an explanation. OpenCode Zen runs through
   the normal CodeSpace engine, whose file tools are routed to the Android folder by the native
   bridge, so it works with phone folders (some Zen models are free). */
function redirectToOpenCodeZen(reason) {
  addNote((reason || 'OpenCode CLI is not available for Android folders.') + ' Opening Providers — choose “OpenCode Zen” (key from https://opencode.ai/zen; some models are free).');
  try { if (typeof openView === 'function') openView('models'); else showView('models'); } catch {}
  try { if (typeof pickCard === 'function') pickCard('opencodezen'); } catch {}
}

async function toggleOpenCode() {
  if (S.openCodeCLI) {
    S.openCodeCLI = false; S.updated = Date.now(); saveLocal(); syncMode(); updateMeters();
    addNote('OpenCode CLI mode disabled. New messages will use the selected CodeSpace provider again.'); return;
  }
  if (S.chatZaiCLI) {
    const prev = S.providers.find(x => x.id === S.chatZaiPrevId && !isChatZaiProvider(x)) || S.providers.find(x => !isChatZaiProvider(x));
    if (prev) S.activeId = prev.id;
    S.chatZaiCLI = false; S.chatZaiPrevId = ''; S.updated = Date.now(); saveLocal(); fillQuick(); syncMode(); updateMeters();
    if (B.ok) { pushConfig(); bcall('/chat-zai/stop').catch(() => {}); }
  }
  // Refresh/validate workspace first (survives folder pick, server switch, reconnect, restart).
  await refreshWorkspaceInfo();
  const nativeMode = (L.bridgeUrl === 'codespace-native://local' || isAndroidFolderWorkspace());
  if (!B.ok && !nativeMode) { addErr('OpenCode cannot start: the terminal bridge is not connected. Open Settings > Bridge, paste the URL and token from the agent-server window, and press Connect. Then click OpenCode again.'); return; }
  if ((!B.info || !B.info.root) && !nativeMode) { addErr('OpenCode cannot start: no workspace folder is open. Use File > Open Folder (or the Open folder button in the empty Explorer), choose your project folder, then click OpenCode again.'); return; }
  const btn = $('routeBtn'); btn.disabled = true; btn.title = 'Checking OpenCode CLI…';
  try {
    ocLog('toggleOpenCode:enter', JSON.stringify({ nativeMode, openCodeCLI: S.openCodeCLI, chatZaiCLI: S.chatZaiCLI }));
    if (nativeMode) {
      // v42 root-cause fix: the tap must NOT launch a *fresh* Termux probe. The menu-open probe
      // (and the boot probe) already populate lastOpenCodeStatus; opencodeRuntimeAvailable() reads
      // that authoritative cached status. A redundant tap-time probe could transiently fail and
      // overwrite the valid OK status, which vetoed selection (the reported bug). If a valid status
      // is already cached we commit immediately; otherwise we await an in-flight probe, and only
      // start a real probe when we still have no valid status.
      if (!opencodeRuntimeAvailable()) {
        await awaitOpenCodeStatusIfInFlight();
      }
      let status = lastOpenCodeStatus || {};
      ocLog('availability:cached', JSON.stringify({ available: opencodeRuntimeAvailable(), termuxState: status.termuxState, installed: status.installed, runtimeKind: status.runtimeKind }));
      if (!opencodeRuntimeAvailable()) {
        ocLog('availability:cached-miss -> one real probe');
        await refreshOpenCodeStatus();
        status = lastOpenCodeStatus || {};
        ocLog('availability:after-probe', JSON.stringify({ available: opencodeRuntimeAvailable(), termuxState: status.termuxState, installed: status.installed, runtimeKind: status.runtimeKind }));
      }
      if (!opencodeRuntimeAvailable()) {
        const why = status && status.message ? status.message : '';
        const st = status && status.termuxState ? ' [' + status.termuxState + ']' : '';
        ocLog('toggleOpenCode:BLOCKED runtime unavailable', JSON.stringify({ termuxState: status.termuxState, message: why }));
        addErr('OpenCode CLI is unavailable on this device' + st + '. ' + why + ' Open Settings → OpenCode CLI → Check again to retry. OpenCode CLI is NOT silently switched to OpenCode Zen or a remote provider.');
        return;
      }
      if (S.openCodeAutoApprove && !confirm('OpenCode CLI auto-approval is enabled. It may edit files and run commands without normal permission prompts. Enable OpenCode mode?')) { addNote('OpenCode mode was not enabled (you cancelled).'); return; }
      // Commit the canonical selection IMMEDIATELY. currentRoute()/send() both read S.openCodeCLI,
      // so this single write is the authoritative state — no separate selector variable. Persist it.
      selectOpenCodeLocal(status);
      return;
    }
    // Remote server workspace -> OpenCode CLI Remote. (Needs a fresh probe of the remote server.)
    await refreshOpenCodeStatus();
    let status = lastOpenCodeStatus || {};
    if (!status.installed && status.canInstall) {
      if (!confirm('OpenCode is not installed on the remote server.\n\nInstall it for CodeSpace now? It is downloaded from the npm registry and checked, goes into CodeSpace\u2019s own data folder, and needs no administrator rights.')) { addNote('OpenCode install cancelled.'); return; }
      addNote('Installing OpenCode for CodeSpace…'); btn.title = 'Installing OpenCode…';
      if (!await ocInstallRun()) throw new Error('The install did not finish. See Settings > OpenCode CLI for details.');
      status = await bcall('/opencode/status'); lastOpenCodeStatus = status;
    }
    if (!status.installed) throw new Error(status.message || 'OpenCode CLI was not found.');
    if (!status.workspace) throw new Error('Open a workspace folder first.');
    if (S.openCodeAutoApprove && !confirm('OpenCode CLI auto-approval is enabled. It may edit files and run commands without normal permission prompts. Enable OpenCode mode?')) { addNote('OpenCode mode was not enabled (you cancelled). Click the OpenCode toggle again if you change your mind.'); return; }
    S.openCodeCLI = true; S.updated = Date.now(); saveLocal(); syncMode(); updateMeters();
    addNote('OpenCode CLI — Remote enabled (' + (status.version || 'version unknown') + '). Chat messages now use the provider/model configured inside OpenCode on the remote server. Click the toggle again to go back.');
  } catch (e) { addErr('Could not enable OpenCode CLI: ' + e.message + ' Add a key in Settings > OpenCode CLI or run `opencode auth login` as the OS user that runs agent-server.js.'); }
  finally { btn.disabled = false; syncOpenCodeUI(); }
}

/* 3.18.3: one "engine" dropdown replaces the separate OpenCode and Chat Z.ai switches. */
function closeRouteMenu() { const m = $('routeMenu'); if (m) m.hidden = true; $('routeBtn').setAttribute('aria-expanded', 'false'); }
async function setRoute(route) {
  ocLog('setRoute:enter', JSON.stringify({ route, before: { openCodeCLI: S.openCodeCLI, chatZaiCLI: S.chatZaiCLI } }));
  closeRouteMenu();
  if (route === 'opencode') { if (!S.openCodeCLI) await toggleOpenCode(); }
  else if (route === 'zai') { if (!S.chatZaiCLI) await toggleChatZai(); }
  else if (S.openCodeCLI) await toggleOpenCode();
  else if (S.chatZaiCLI) await toggleChatZai();
  ocLog('setRoute:done', JSON.stringify({ route, after: { openCodeCLI: S.openCodeCLI, chatZaiCLI: S.chatZaiCLI }, currentRoute: currentRoute() }));
}
$('routeBtn').onclick = e => {
  e.stopPropagation(); const m = $('routeMenu');
  if (typeof closePermissionMenu === 'function') closePermissionMenu();
  m.hidden = !m.hidden; $('routeBtn').setAttribute('aria-expanded', String(!m.hidden));
  // Refresh the real runtime state each time the menu opens so the OpenCode option is never
  // shown as unavailable because of a stale/null status. Selection is never reset here.
  if (!m.hidden && typeof refreshOpenCodeStatus === 'function') refreshOpenCodeStatus().catch(() => {});
};
$('routeMenu').addEventListener('click', e => { const o = e.target.closest('[data-route]'); ocLog('menu:click', JSON.stringify({ target: e.target && e.target.tagName, route: o && o.dataset.route })); if (o) setRoute(o.dataset.route).catch(err => { ocLog('menu:click-error', err && err.message); addErr(err.message); }); });
document.addEventListener('pointerdown', e => { if (!$('routeWrap').contains(e.target)) closeRouteMenu(); });
document.addEventListener('keydown', e => { if (e.key === 'Escape' && !$('routeMenu').hidden) { closeRouteMenu(); $('routeBtn').focus(); } });
/* busy / retry text no longer takes space in the composer; it stays available as the Stop button's tooltip */
try { new MutationObserver(() => csUpdatePrimaryButton()).observe($('ctxHint'), { childList: true, characterData: true, subtree: true }); } catch {}

$('modeSel').onchange = e => { S.agentOn = e.target.value !== 'ask'; S.multiAgent = e.target.value === 'multi'; S.updated = Date.now(); saveLocal(); updateMeters(); if (B.ok) pushConfig(); };

/* Android sandbox selector: Local (on this device), the free Render server, or a
   GitHub Codespace agent server. The native side reloads the WebView after
   switching, so this control only reflects the saved mode and asks the native
   layer to change it. */
(() => {
  const sel = $('sandboxSel'); if (!sel) return;
  const api = window.CodeSpaceNative;
  if (!api || typeof api.setSandboxMode !== 'function') { sel.hidden = true; return; }
  const names = ['Local', 'Render', 'GitHub'];
  const paint = mode => { sel.dataset.mode = String(mode || 'Local').toLowerCase(); };
  try {
    const current = typeof api.sandboxMode === 'function' ? String(api.sandboxMode() || 'Local') : 'Local';
    sel.value = names.includes(current) ? current : 'Local';
  } catch { sel.value = 'Local'; }
  sel.hidden = false;
  paint(sel.value);
  sel.onchange = () => {
    const mode = sel.value;
    if (mode === 'configure' || mode === 'configure-github') {
      const github = mode === 'configure-github';
      const current = sel.dataset.mode === 'render' ? 'Render' : sel.dataset.mode === 'github' ? 'GitHub' : 'Local';
      sel.value = current;
      let res = {};
      try { res = JSON.parse(api.setSandboxMode(github ? 'configure-github' : 'configure') || '{}'); }
      catch (e) { res = { ok: false, error: String((e && e.message) || e) }; }
      if (res.error) addErr('Could not open ' + (github ? 'GitHub Codespace' : 'Render') + ' settings: ' + res.error);
      else addNote(github
        ? 'Opening GitHub Codespace settings. Run the agent server in a Codespace on port 8787, make the port public, then paste its URL and token.'
        : 'Opening Render settings. Add or replace the URL and token, then tap Save and test.');
      return;
    }
    if (mode === 'Render' && typeof api.renderEndpoint === 'function' && !String(api.renderEndpoint() || '').trim()) {
      addNote('Add your Render Agent Server URL and token in the dialog. The app switches to the free server after saving.');
    }
    if (mode === 'GitHub' && typeof api.githubEndpoint === 'function' && !String(api.githubEndpoint() || '').trim()) {
      addNote('Add your GitHub Codespace Agent Server URL and token in the dialog. The app switches to it after saving.');
    }
    let res = {};
    try { res = JSON.parse(api.setSandboxMode(mode) || '{}'); }
    catch (e) { res = { ok: false, error: String((e && e.message) || e) }; }
    if (!res.ok) {
      if (res.reason === 'render-unconfigured') addNote('Render is not configured yet. Add its URL and token to use the free server.');
      else if (res.reason === 'render-configure') addNote('Opening Render settings.');
      else if (res.reason === 'github-unconfigured') addNote('GitHub Codespace is not configured yet. Add its public port URL and token to use it.');
      else if (res.reason === 'github-configure') addNote('Opening GitHub Codespace settings.');
      else if (res.error) addErr('Could not switch sandbox: ' + res.error);
      sel.value = names.includes(res.mode) ? res.mode : 'Local';
      paint(sel.value);
      return;
    }
    paint(mode);
    addNote(mode === 'Local' ? 'Switching to Local (on this device)…' : mode === 'GitHub' ? 'Connecting to your GitHub Codespace…' : 'Connecting to your free Render server…');
  };
})();
$('thinkSel').onchange = e => { S.thinkLevel = ['low', 'medium', 'high'].includes(e.target.value) ? e.target.value : 'off'; S.updated = Date.now(); saveLocal(); setThinkingStatus(S.thinkLevel === 'off' ? 'off' : 'warning', S.thinkLevel === 'off' ? '' : 'Think: ' + S.thinkLevel + ' · checking support', S.thinkLevel === 'off' ? 'Thinking is off.' : 'The selected effort is sent to the provider when selected. Support is model/provider-specific; rejected parameters show an error, and missing reasoning data is marked unverified.'); };
chat.addEventListener('click', e => { const b = e.target.closest('.sugg'); if (b) { $('input').value = b.dataset.p; autoSize(); $('input').focus(); } });
document.addEventListener('keydown', e => { if (e.ctrlKey && e.key === '`') { e.preventDefault(); toggleTerminal(); } });
(() => {
  const app = $('app'), sp = $('split'); if (!sp) return; let drag = false;
  const savedW = Number(localStorage.getItem('agent3.chatw')); if (savedW) app.style.setProperty('--chatw', savedW + 'px');
  const savedH = Number(localStorage.getItem('agent3.chath')); if (savedH) app.style.setProperty('--chath', savedH + 'px');
  const stacked = () => window.matchMedia('(max-width:900px)').matches;
  const chatPane = $('chatPane');
  sp.addEventListener('pointerdown', e => { drag = true; document.body.classList.add('cs-dragging'); sp.classList.add('dragging'); sp.setPointerCapture(e.pointerId); e.preventDefault(); });
  sp.addEventListener('pointercancel', () => { drag = false; document.body.classList.remove('cs-dragging'); sp.classList.remove('dragging'); });
  sp.addEventListener('pointermove', e => {
    if (!drag) return;
    const r = app.getBoundingClientRect();
    if (stacked()) {
      // Phones: the divider resizes the CHAT box. Its bottom/composer stays pinned: we derive
      // the height from the chat's real bottom edge (not a drifting cached rect), so the box
      // grows/shrinks from the top only and never shifts position.
      const bottom = (chatPane ? chatPane.getBoundingClientRect().bottom : r.bottom) || r.bottom;
      const h = Math.round(Math.min(Math.max(bottom - e.clientY, 140), r.height * 0.78));
      app.style.setProperty('--chath', h + 'px');
    } else {
      app.style.setProperty('--chatw', Math.round(Math.min(Math.max(r.right - e.clientX, 320), r.width * 0.7)) + 'px');
    }
  });
  sp.addEventListener('pointerup', () => {
    drag = false; document.body.classList.remove('cs-dragging'); sp.classList.remove('dragging');
    try {
      if (stacked()) {
        const ch = parseInt(app.style.getPropertyValue('--chath')) || '';
        if (ch) localStorage.setItem('agent3.chath', String(ch));
      } else localStorage.setItem('agent3.chatw', String(parseInt(app.style.getPropertyValue('--chatw')) || ''));
    } catch {}
  });
})();

/* 3.13.2: resizable side panel — drag the strip between the sidebar and the editor.
   The width is persisted in localStorage and survives restarts. */
(() => {
  const app = $('app'), sp = $('sideSplit'); if (!sp) return; let drag = false;
  const saved = Number(localStorage.getItem('agent3.sidew')); if (saved) app.style.setProperty('--sidew', saved + 'px');
  sp.addEventListener('pointerdown', e => { drag = true; sp.classList.add('dragging'); sp.setPointerCapture(e.pointerId); document.body.style.cursor = 'col-resize'; document.body.style.userSelect = 'none'; });
  sp.addEventListener('pointermove', e => {
    if (!drag) return;
    const r = app.getBoundingClientRect();
    const w = Math.round(Math.min(Math.max(e.clientX - r.left - 48, 170), Math.max(300, r.width * 0.55)));
    app.style.setProperty('--sidew', w + 'px');
  });
  const end = () => { if (!drag) return; drag = false; sp.classList.remove('dragging'); document.body.style.cursor = ''; document.body.style.userSelect = ''; try { localStorage.setItem('agent3.sidew', String(parseInt(app.style.getPropertyValue('--sidew')) || '')); } catch {} };
  sp.addEventListener('pointerup', end);
  sp.addEventListener('pointercancel', end);
  sp.addEventListener('dblclick', () => { app.style.removeProperty('--sidew'); try { localStorage.removeItem('agent3.sidew'); } catch {} });
})();

/* ================= undo for the agent's changes ================= */

/* v35: OpenCode MCP bridge. OpenCode tools are sourced dynamically from CodeSpace's Agent
   registry and executed through execTool(), preserving CodeSpace approvals and device routing. */
(function installCodeSpaceOpenCodeMcpBridge() {
  if (typeof window === 'undefined' || window.__csOpenCodeMcpDispatch) return;
  let queue = Promise.resolve();
  const excluded = new Set(['enable_tools']);
  const activeControllers = new Map();
  const queuedRequestIds = new Set();
  const cancelledBeforeStart = new Set();

  function send(callbackId, result) {
    try {
      if (window.CodeSpaceNative && typeof window.CodeSpaceNative.openCodeMcpResult === 'function') {
        window.CodeSpaceNative.openCodeMcpResult(String(callbackId), JSON.stringify(result));
      }
    } catch (_) {}
  }

  function dispatchCancel(callbackId, request) {
    const requestId = String(request.requestId == null ? '' : request.requestId);
    if (!requestId) {
      send(callbackId, { error: 'Cancellation request is missing requestId' });
      return;
    }
    const active = activeControllers.get(requestId);
    if (active) {
      active.abort();
      send(callbackId, { text: 'Cancellation requested', isError: false });
    } else if (queuedRequestIds.has(requestId)) {
      cancelledBeforeStart.add(requestId);
      send(callbackId, { text: 'Cancellation queued', isError: false });
    } else {
      // A late cancellation is harmless; do not retain an unbounded set of stale IDs.
      send(callbackId, { text: 'Request is no longer active', isError: false });
    }
  }

  window.__csOpenCodeMcpDispatch = function (callbackId, requestJson) {
    let req;
    try {
      req = JSON.parse(String(requestJson || '{}'));
      if (!req || typeof req !== 'object' || Array.isArray(req)) throw new Error('MCP dispatch payload must be an object');
    } catch (e) {
      send(callbackId, reqActionError(e));
      return;
    }

    // Cancellation must bypass the serialized execution queue or it could never interrupt
    // the tool call that currently owns that queue.
    if (req.action === 'cancel') {
      dispatchCancel(callbackId, req);
      return;
    }

    const requestId = req.action === 'call' ? String(req.requestId == null ? '' : req.requestId) : '';
    if (requestId) queuedRequestIds.add(requestId);

    queue = queue.then(async () => {
      let result;
      const priorAgent = S && S.agentOn;
      const priorGroups = (typeof turnGroups !== 'undefined' && turnGroups instanceof Set) ? new Set(turnGroups) : null;
      let controller = null;
      try {
        if (typeof toolDefs !== 'function' || typeof execTool !== 'function' || typeof S === 'undefined') {
          throw new Error('CodeSpace Agent tool registry is not ready');
        }
        // Refresh dynamic integrations/skills on their normal cache interval before listing.
        if (typeof ensureFresh === 'function') await ensureFresh(false);
        // OpenCode is the active agent for this dispatch. Temporarily expose all registered
        // tool groups; the user's saved Agent toggle and normal chat settings are restored below.
        S.agentOn = true;
        if (typeof turnGroups !== 'undefined' && typeof GROUP_WORDS !== 'undefined') turnGroups = new Set(Object.keys(GROUP_WORDS));
        const defs = toolDefs().filter(d => d && d.name && !excluded.has(d.name));

        if (req.action === 'list') {
          result = {
            tools: defs.map(d => ({
              name: String(d.name),
              description: String(d.description || '').slice(0, 4000),
              inputSchema: d.parameters && typeof d.parameters === 'object'
                ? d.parameters
                : { type: 'object', properties: {} }
            }))
          };
        } else if (req.action === 'call') {
          const name = String(req.name || '');
          const def = defs.find(d => d.name === name);
          if (!def) throw new Error('Tool is unavailable in the current CodeSpace workspace: ' + name);
          const args = req.arguments && typeof req.arguments === 'object' && !Array.isArray(req.arguments) ? req.arguments : {};
          if (requestId && cancelledBeforeStart.has(requestId)) {
            cancelledBeforeStart.delete(requestId);
            throw new DOMException('Cancelled before execution', 'AbortError');
          }
          controller = new AbortController();
          if (requestId) activeControllers.set(requestId, controller);
          let out;
          try {
            // execTool is the existing CodeSpace Agent dispatcher. It retains workspace jail,
            // permission prompts, native bridge routing and per-tool AbortSignal handling.
            out = await execTool({ name, args }, controller.signal);
          } finally {
            if (requestId && activeControllers.get(requestId) === controller) activeControllers.delete(requestId);
          }
          const normalized = typeof norm === 'function'
            ? norm(out)
            : (typeof out === 'string' ? { text: out, st: 'ok' } : out);
          const text = normalized && normalized.text != null ? String(normalized.text) : JSON.stringify(normalized);
          result = { text: String(text == null ? '' : text).slice(0, 100000), isError: !!(normalized && normalized.st === 'err') };
          // Match the built-in Agent's post-tool lifecycle so Explorer, editor, Git and browser
          // previews stay in sync after OpenCode-driven operations as well.
          try { if (typeof afterTool === 'function') afterTool({ name, args }, normalized || { text }); } catch (_) {}
          try { if (typeof logActivity === 'function') logActivity({ name, args }, normalized || { text }); } catch (_) {}
        } else {
          throw new Error('Unknown CodeSpace MCP action');
        }
      } catch (e) {
        result = reqActionError(e);
      } finally {
        if (requestId) {
          queuedRequestIds.delete(requestId);
          cancelledBeforeStart.delete(requestId);
          activeControllers.delete(requestId);
        }
        try { if (typeof turnGroups !== 'undefined' && priorGroups) turnGroups = priorGroups; } catch (_) {}
        try { if (typeof S !== 'undefined') S.agentOn = priorAgent; } catch (_) {}
      }
      send(callbackId, result || { error: 'CodeSpace MCP request returned no result' });
    }).catch(e => send(callbackId, reqActionError(e)));
  };

  function reqActionError(e) { return { error: String(e && e.message || e || 'CodeSpace tool failed').slice(0, 2000) }; }
})();
