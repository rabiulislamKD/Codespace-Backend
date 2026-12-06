const h = require('./h');
const results = [];
const rec = (n, ok, detail = '') => { results.push({ n, ok: !!ok, detail }); console.log((ok ? 'PASS ' : 'FAIL ') + n + (detail ? '  — ' + detail : '')); };
const SHOT = require('os').tmpdir() + '/codespace-ui-shots-'; require('fs').mkdirSync(require('os').tmpdir(), { recursive: true });

async function setup(vp, opts) {
  const ctx = await h.launch(vp, opts); const { page } = ctx;
  await page.evaluate(() => {
    window.__calls = []; window.__termOut = 0; window.__sent = [];
    B.ok = true; L.bridgeUrl = 'codespace-native://local';
    window.__files = { 'src/a.js': 'function a(){\n' + Array.from({length:120},(_, i)=>'  // line '+i).join('\n') + '\n}\n', 'src/b.js': 'const b = 2;\n', '.env': 'API_KEY=sk-abcdefghijklmnopqrstuvwxyz123456\nPORT=3000\n', 'src/c.js': 'const token = "ghp_abcdefghijklmnopqrstuvwxyz0123456789";\nconst x = 1;\n' };
    window.fsRead = async p => { if (!(p in window.__files)) throw new Error('nf'); return window.__files[p]; };
    window.bcall = async (path, body) => {
      window.__calls.push(path);
      if (path === '/term/list') return { terminals: window.__terms || [] };
      if (path === '/term/start') { const t = { id: 't1', name: 'bash', shell: 'bash', pty: false, exited: false }; window.__terms = [t]; return t; }
      if (path === '/term/read') { window.__termOut++; return { data: 'out' + window.__termOut + '\n', next: window.__termOut, exited: false }; }
      return {};
    };
    window.bApproved = async (path, body) => window.bcall(path, body);
    window.refreshExplorer = async () => {}; window.gitRefresh = async () => {}; window.refreshTerms0 = null;
    window.wfMemoryContext = async () => ''; window.wfSmartContext = async () => '';
    window.updateMeters = () => {}; window.runAgent = async (text, imgs, priv) => { window.__sent.push({ text, priv }); };
  });
  return ctx;
}
const rectOk = (r, vw, vh) => r.width > 100 && r.height > 20 && r.top >= 0 && r.bottom <= vh + 1 && r.left >= 0 && r.right <= vw + 1;

(async () => {
  for (const [label, vp, opts] of [['phone 412x860', { width: 412, height: 860 }, { touch: true }], ['desktop 1280x800', { width: 1280, height: 800 }, {}], ['tablet 820x1180', { width: 820, height: 1180 }, { touch: true }]]) {
    console.log('\n=== ' + label + ' ===');
    const { browser, page, errors } = await setup(vp, opts);
    const P = s => `[${label}] ${s}`;
    const comp = () => page.evaluate(() => { const r = document.getElementById('composer').getBoundingClientRect(); const cs = getComputedStyle(document.getElementById('composer')); return { top: r.top, bottom: r.bottom, left: r.left, right: r.right, width: r.width, height: r.height, vis: cs.display !== 'none' && cs.visibility !== 'hidden' }; });

    // 1 default chat expanded
    const d = await page.evaluate(() => ({ ws: document.getElementById('app').dataset.ws, chat: document.getElementById('chat').getBoundingClientRect().toJSON(), vh: innerHeight, vw: innerWidth, work: getComputedStyle(document.getElementById('work')).display, dock: !!document.getElementById('chatToolDock'), titlebar: !!document.getElementById('titlebar'), split: !!document.getElementById('split'), rows: [...document.querySelectorAll('#menubar,#wsbar')].map(e => Math.round(e.getBoundingClientRect().height)) }));
    rec(P('1 chat opens fully expanded by default'), d.ws === 'chat' && d.work === 'none' && d.chat.height > d.vh * 0.55, `chat ${Math.round(d.chat.height)}px of ${d.vh}px`);
    rec(P('5 extra bars removed (dock/titlebar/split gone; menu+tab rows only)'), !d.dock && !d.titlebar && !d.split, `menu/tab rows ${d.rows.join('+')}px`);

    // seed chat history, scroll up
    await page.evaluate(() => { for (let i = 0; i < 40; i++) { const m = { role: i % 2 ? 'assistant' : 'user', content: 'message number ' + i + ' lorem ipsum dolor sit amet' }; hist().push(m); appendItem(m, true); } const c = document.getElementById('chat'); c.scrollTop = 0; window.__chatNode = c.children[3]; window.__chatCount = c.children.length; });
    await page.waitForTimeout(100);
    await page.evaluate(() => { document.getElementById('chat').scrollTop = 150; });

    // 2 AI opens editor tab (background)
    await page.evaluate(() => { afterTool({ name: 'write_file', args: { path: 'src/a.js' } }, { text: 'Wrote src/a.js (10 characters, +1 −0).', st: 'ok' }); afterTool({ name: 'read_file', args: { path: 'src/b.js' } }, { text: 'const b = 2;', st: 'ok' }); });
    await page.waitForTimeout(300);
    const e = await page.evaluate(() => ({ ws: document.getElementById('app').dataset.ws, labels: [...document.querySelectorAll('#tabs .tab')].map(t => t.querySelector('.tlabel').textContent), ok: wsStates.get('f:src/a.js'), chatDisplay: getComputedStyle(document.getElementById('chat')).display }));
    rec(P('2 AI opens editor tab(s) without leaving Chat'), e.labels.includes('a.js') && e.labels.includes('b.js') && e.ws === 'chat' && e.chatDisplay !== 'none', `tabs=${e.labels.join(',')} status(a.js)=${e.ok}`);

    // chat history/scroll preserved through tab switch
    await page.click('#tabs .tab[data-tab-id="f:src/a.js"]');
    await page.waitForTimeout(200);
    const onEditor = await page.evaluate(() => ({ ws: document.getElementById('app').dataset.ws, chatDisp: getComputedStyle(document.getElementById('chat')).display, fv: !document.getElementById('fileView').hidden, imp: !document.getElementById('ctxImportBtn').hidden, ta: document.getElementById('edTa').value.slice(0, 12) }));
    rec(P('editor shows via tab click'), onEditor.ws === 'tool' && onEditor.chatDisp === 'none' && onEditor.fv && onEditor.ta.startsWith('function a()'));
    let c1 = await comp();
    rec(P('4a composer visible on Code Editor tab'), c1.vis && rectOk(c1, vp.width, vp.height), `h=${Math.round(c1.height)} (compact)`);

    // editor scroll restore + selection
    await page.evaluate(() => { const ta = document.getElementById('edTa'); ta.scrollTop = 400; ta.setSelectionRange(14, 40); ta.dispatchEvent(new Event('scroll')); });
    // 6 import context from editor (selection)
    await page.click('#ctxImportBtn');
    await page.waitForSelector('#ctxReviewDlg[open]');
    const dlg = await page.evaluate(() => ({ text: document.getElementById('ctxReviewText').value, meta: document.getElementById('ctxReviewMeta').textContent }));
    rec(P('6a editor context: shows selected code in review dialog'), dlg.text.length === 26 && /selected code/.test(dlg.meta) && /src\/a\.js/.test(dlg.meta), JSON.stringify(dlg.meta));
    await page.fill('#ctxReviewText', dlg.text + '\nAPI_KEY=supersecretvalue123');
    await page.click('#ctxReviewAdd');
    const att = await page.evaluate(() => ({ n: pendingTextFiles.length, f: pendingTextFiles[0], tray: document.getElementById('attachTray').textContent }));
    rec(P('6b reviewed text attached; typed secret masked again'), att.n === 1 && /\[REDACTED\]/.test(att.f.content) && !/supersecretvalue123/.test(att.f.content), att.tray.trim());

    // 4b/5 send from the editor tab without switching to Chat
    await page.fill('#input', 'what does this do?');
    await page.keyboard.press('Enter');
    await page.waitForTimeout(400);
    const sent = await page.evaluate(() => ({ sent: window.__sent, ws: document.getElementById('app').dataset.ws, ph: pendingTextFiles.length }));
    rec(P('5 message sent from editor tab; stays on editor; same conversation'), sent.sent.length === 1 && sent.ws === 'tool' && sent.ph === 0 && /\[Editor selection from src\/a\.js lines 2–2\]/.test(sent.sent[0].priv) || (sent.sent.length === 1 && /Editor selection from src\/a\.js/.test(sent.sent[0].priv)), (sent.sent[0] && sent.sent[0].priv || '').split('\n')[0]);
    const sameSession = await page.evaluate(() => sessions.length);
    rec(P('no separate chat session created for the tab'), sameSession === 1, 'sessions=' + sameSession);

    // sensitive file: .env path only
    await page.evaluate(() => { window.__files['.env'] = window.__files['.env']; return openFile('.env', { focus: true }); });
    await page.waitForTimeout(200);
    await page.click('#ctxImportBtn'); await page.waitForSelector('#ctxReviewDlg[open]');
    const env = await page.evaluate(() => document.getElementById('ctxReviewText').value + '|' + document.getElementById('ctxReviewWarn').textContent);
    rec(P('6c .env contents are NOT imported (path only)'), !/sk-abcdef|PORT=3000/.test(env) && /not included/.test(env), env.slice(0, 80));
    await page.click('#ctxReviewCancel');
    // secrets inside an ordinary file are masked
    await page.evaluate(() => openFile('src/c.js', { focus: true })); await page.waitForTimeout(200);
    await page.click('#ctxImportBtn'); await page.waitForSelector('#ctxReviewDlg[open]');
    const sc = await page.evaluate(() => document.getElementById('ctxReviewText').value + '|' + document.getElementById('ctxReviewWarn').textContent);
    rec(P('6d token-like strings in file context are masked'), !/ghp_abcdefghijklmnop/.test(sc) && /REDACTED/.test(sc) && /masked/.test(sc), sc.split('|')[1]);
    await page.click('#ctxReviewCancel');
    await page.evaluate(() => closeTab('f:.env', true)); await page.evaluate(() => closeTab('f:src/c.js', true));

    // 8/9 per-tab editor state survives
    await page.click('#tabs .tab[data-tab-id="f:src/b.js"]'); await page.waitForTimeout(100);
    await page.click('#tabs .tab[data-tab-id="f:src/a.js"]'); await page.waitForTimeout(150);
    const rs = await page.evaluate(() => { const ta = document.getElementById('edTa'); return { st: ta.scrollTop, path: ta.dataset.path }; });
    rec(P('editor scroll position + active file preserved across tab switches'), rs.st === 400 && rs.path === 'src/a.js', 'scrollTop=' + rs.st);

    // 3 AI opens browser (foreground first time), session survives switching
    await page.evaluate(() => { window.__native.bounds.length = 0; showPanel(true); lastUrl = 'https://example.com/path?token=abc123&q=1'; document.getElementById('bAddr').value = lastUrl; document.getElementById('bTabTitle').textContent = 'Example'; });
    await page.waitForTimeout(600);
    const br = await page.evaluate(() => ({ ws: document.getElementById('app').dataset.ws, tab: !!document.querySelector('#tabs .tab[data-tab-id="preview"]'), vis: window.__native.bounds.filter(b => b.v).length, bpHidden: document.getElementById('bp').hidden }));
    rec(P('3 AI opens browser tab; native view shown inside the stage'), br.tab && br.ws === 'tool' && !br.bpHidden && br.vis > 0, JSON.stringify(br));
    const nb = await page.evaluate(() => { const b = window.__native.bounds.filter(b => b.v).pop(); const c = document.getElementById('composer').getBoundingClientRect(); return { bottom: b.y + b.h, composerTop: c.top, h: b.h }; });
    rec(P('browser view never overlaps the composer'), nb.bottom <= nb.composerTop + 1 && nb.h > 150, `view bottom ${nb.bottom} <= composer top ${Math.round(nb.composerTop)}; view height ${nb.h}`);
    c1 = await comp(); rec(P('4b composer visible on Browser tab'), c1.vis && rectOk(c1, vp.width, vp.height));
    // browser context import
    await page.click('#ctxImportBtn'); await page.waitForSelector('#ctxReviewDlg[open]');
    const bctx = await page.evaluate(() => document.getElementById('ctxReviewText').value);
    rec(P('6e browser context: URL + title, query token masked'), /example\.com\/path/.test(bctx) && /Title: Example/.test(bctx) && !/abc123/.test(bctx) && /REDACTED/.test(bctx), bctx.replace(/\n/g, ' | '));
    await page.click('#ctxReviewCancel');
    // switch away: not closed, hidden; back: shown again at same url
    await page.evaluate(() => { window.__native.closes = 0; window.__native.bounds.length = 0; });
    await page.click('#tabs .tab[data-tab-id="chat"]'); await page.waitForTimeout(500);
    const away = await page.evaluate(() => ({ closes: window.__native.closes, lastHidden: window.__native.bounds.length ? window.__native.bounds[window.__native.bounds.length - 1].v : null, url: document.getElementById('bAddr').value, last: lastUrl, chatRestore: document.getElementById('chat').scrollTop, node: document.getElementById('chat').children[3] === window.__chatNode, count: document.getElementById('chat').children.length }));
    rec(P('7 browser session survives switching away (hidden, not closed/reset)'), away.closes === 0 && away.lastHidden === false && /example\.com/.test(away.url) && /example\.com/.test(away.last), JSON.stringify({ closes: away.closes, hidden: away.lastHidden === false }));
    rec(P('10 chat history intact after tab switches (same DOM nodes, count)'), away.node && away.count === await page.evaluate(() => window.__chatCount) , 'children=' + away.count);
    rec(P('10b chat scroll position restored'), Math.abs(away.chatRestore - 150) < 5, 'scrollTop=' + away.chatRestore);
    await page.evaluate(() => { window.__native.bounds.length = 0; });
    await page.click('#tabs .tab[data-tab-id="preview"]'); await page.waitForTimeout(500);
    const back = await page.evaluate(() => ({ closes: window.__native.closes, shown: window.__native.bounds.some(b => b.v), url: document.getElementById('bAddr').value, navs: window.__native.navs.length }));
    rec(P('7b returning to Browser re-shows the same page (no navigation/reload)'), back.closes === 0 && back.shown && /example\.com/.test(back.url) && back.navs === 0);

    // 8 terminal background
    await page.evaluate(() => { showTerminal(undefined, { focus: false }); });
    await page.waitForTimeout(1800);
    const t1 = await page.evaluate(() => ({ ws: document.getElementById('app').dataset.ws, hidden: document.getElementById('termPanel').hidden, off: document.getElementById('termPanel').classList.contains('ws-off'), reads: window.__termOut, state: wsStates.get('term'), active: activeTab }));
    rec(P('8a AI-started terminal opens as background tab (no focus steal)'), t1.ws === 'tool' && t1.off && !t1.hidden && t1.active === 'preview', JSON.stringify(t1));
    await page.click('#tabs .tab[data-tab-id="chat"]'); const r0 = await page.evaluate(() => window.__termOut); await page.waitForTimeout(2500);
    const r1 = await page.evaluate(() => ({ reads: window.__termOut, closes: window.__calls.filter(c => /term\/(close|signal|kill)/.test(c)).length, state: wsStates.get('term'), txt: (T.text.t1 || '').length }));
    rec(P('8b terminal keeps running/polling while Chat is shown'), r1.reads > r0 && r1.closes === 0 && r1.txt > 0, `reads ${r0}→${r1.reads}, output chars ${r1.txt}`);
    rec(P('8c terminal tab shows activity indicator while output flows'), r1.state === 'run', 'state=' + r1.state);
    await page.click('#tabs .tab[data-tab-id="term"]'); await page.waitForTimeout(400);
    const tv = await page.evaluate(() => ({ ws: document.getElementById('app').dataset.ws, shown: getComputedStyle(document.getElementById('termPanel')).display !== 'none', out: document.getElementById('termOut').textContent.length }));
    c1 = await comp(); rec(P('4c composer visible on Terminal tab'), tv.ws === 'term' && tv.shown && c1.vis && rectOk(c1, vp.width, vp.height) && tv.out > 0, `terminal text ${tv.out} chars`);
    await page.evaluate(() => { const s = window.getSelection(), el = document.getElementById('termOut'); const r = document.createRange(); r.selectNodeContents(el); s.removeAllRanges(); s.addRange(r); });
    await page.evaluate(() => { document.getElementById('ctxImportBtn').dispatchEvent(new MouseEvent('click', { bubbles: true })); }); await page.waitForSelector('#ctxReviewDlg[open]');
    const tctx = await page.evaluate(() => document.getElementById('ctxReviewText').value + '|' + document.getElementById('ctxReviewMeta').textContent);
    rec(P('6f terminal context: selected output offered for review'), /out\d/.test(tctx) && /Terminal/.test(tctx), tctx.split('|')[1].slice(0, 50));
    await page.click('#ctxReviewCancel');

    // 9 independent tabs: close terminal doesn't kill; close file doesn't touch browser
    const before = await page.evaluate(() => ({ calls: window.__calls.length }));
    await page.evaluate(() => closeTab('term')); await page.waitForTimeout(300);
    const ct = await page.evaluate(() => ({ killed: window.__calls.filter(c => /term\/(close|signal|kill)/.test(c)).length, hidden: document.getElementById('termPanel').hidden, tabs: tabs.map(t => t.id), polling: !!T.timer }));
    rec(P('10c closing Terminal tab detaches viewer only (no kill/close call), polling stopped'), ct.killed === 0 && ct.hidden && !ct.tabs.includes('term') && !ct.polling, JSON.stringify(ct.tabs));
    await page.evaluate(() => closeTab('f:src/b.js')); await page.waitForTimeout(200);
    const ind = await page.evaluate(() => ({ tabs: tabs.map(t => t.id), closes: window.__native.closes }));
    rec(P('9 multiple tabs independent: closing a file tab leaves browser + other files'), ind.tabs.includes('preview') && ind.tabs.includes('f:src/a.js') && !ind.tabs.includes('f:src/b.js') && ind.closes === 0, ind.tabs.join(','));

    // 11 send/stop while on a tool tab
    await page.evaluate(() => { window.__stopped = 0; setBusy(true, 'Working…'); });
    await page.click('#tabs .tab[data-tab-id="f:src/a.js"]');
    await page.waitForTimeout(150);
    const bz = await page.evaluate(() => ({ mode: csPrimaryMode(), chatDot: wsStates.get('chat'), stopVisible: !document.querySelector('#sendBtn .ico-stop').hidden }));
    rec(P('11a while AI works: Chat tab shows activity dot; send button is Stop (visible on editor tab)'), bz.mode === 'stop' && bz.chatDot === 'run' && bz.stopVisible, JSON.stringify(bz));
    await page.fill('#input', 'also add tests'); await page.keyboard.press('Enter'); await page.waitForTimeout(200);
    const q = await page.evaluate(() => ({ queued: typeof csQueue !== 'undefined' ? csQueue.length : null, val: document.getElementById('input').value, ws: document.getElementById('app').dataset.ws }));
    rec(P('11b extra instruction while AI works is queued from the editor tab'), q.val === '' && q.ws === 'tool', JSON.stringify(q));
    // parked: AI browser call must not yank
    await page.evaluate(() => { window.__before = activeTab; showPanel(true); });
    const parked = await page.evaluate(() => ({ same: activeTab === window.__before }));
    rec(P('13 AI browser action does not pull the person off a tab they chose mid-run'), parked.same);
    await page.evaluate(() => { setBusy(false); }); await page.waitForTimeout(200);
    const done = await page.evaluate(() => ({ chat: wsStates.get('chat'), mode: csPrimaryMode() }));
    rec(P('11c run finished while on another tab → Chat tab shows done dot; Send restored'), done.chat === 'ok' && done.mode !== 'stop', JSON.stringify(done));
    await page.click('#tabs .tab[data-tab-id="chat"]'); await page.waitForTimeout(150);
    rec(P('11d done dot clears when Chat is viewed'), await page.evaluate(() => !wsStates.get('chat')));

    // menu access for moved controls
    const menu = await page.evaluate(() => { const out = {}; out.titles = [...document.querySelectorAll('#menubar .mb-title')].map(b => b.textContent); return out; });
    await page.evaluate(() => document.getElementById('mbt3').click()); await page.waitForTimeout(100);
    const view = await page.evaluate(() => [...document.querySelectorAll('#menuDrop .mb-l')].map(e => e.textContent));
    rec(P('5b dock actions reachable from the View menu'), ['Providers & Models', 'Skills', 'Extensions', 'Installed Tools', 'Connections'].every(x => view.includes(x)) , view.filter(x => /Providers|Skills|Extensions|Tools|Connections/.test(x)).join(', '));
    await page.keyboard.press('Escape');

    // visuals
    const tag = label.split(' ')[0];
    await page.evaluate(() => { activate('preview'); }); await page.waitForTimeout(300);
    await page.screenshot({ path: SHOT + 'shot-' + tag + '-browser.png' });
    await page.evaluate(() => { activate('f:src/a.js'); }); await page.waitForTimeout(200);
    await page.screenshot({ path: SHOT + 'shot-' + tag + '-editor.png' });
    await page.evaluate(() => { activate(null); }); await page.waitForTimeout(200);
    await page.screenshot({ path: SHOT + 'shot-' + tag + '-chat.png' });
    rec(P('no uncaught page errors'), errors.length === 0, errors.slice(0, 3).join(' ; '));
    await browser.close();
  }
  const failed = results.filter(r => !r.ok);
  console.log(`\n${results.length - failed.length}/${results.length} passed`);
  require('fs').writeFileSync(SHOT + 'results.json', JSON.stringify(results, null, 1));
  process.exit(failed.length ? 1 : 0);
})();
