/* Real AntiGem OpenCode bridge client. No simulated responses: every byte comes from the local
   pinned Go bridge and its single `opencode serve` process. Falls back to the existing CLI path.
   Phase 11: multi-session event routing, verified lifecycle and result verification. */
(() => {
  'use strict';

  let active = null;
  /** One run per OpenCode session. Prevents duplicate prompts and cross-chat event leakage. */
  const runsBySession = new Map();

  async function agyCall(method, path, body) {
    const payload = { method: String(method || 'GET').toUpperCase(), path: String(path || '') };
    if (body != null) payload.body = body;
    const r = await ocLocalCall('/opencode/bridge/call', payload);
    if (!r || r.ok !== true) throw new Error((r && r.error) || ('Bridge call failed: ' + path));
    return (r.data && typeof r.data === 'object') ? r.data : {};
  }

  function agyModelRef(model) {
    const id = String(model || '').trim();
    const p = id.indexOf('/');
    if (p <= 0 || p === id.length - 1) return null;
    return { providerID: id.slice(0, p), id: id.slice(p + 1) };
  }

  async function agyListSessions() {
    const r = await agyCall('GET', '/session?limit=200&parentID=null');
    return Array.isArray(r.data) ? r.data : [];
  }

  async function agyGetSession(id) {
    const body = await agyCall('GET', '/session/' + encodeURIComponent(id));
    // OpenCode wraps session objects in {data:{...}}; accept both that and a bare object.
    const session = (body && body.data && typeof body.data === 'object') ? body.data
      : (body && typeof body === 'object') ? body : null;
    return session && Object.keys(session).length ? session : null;
  }
  function agySessionId(result, fallback) {
    const nested = result && result.data && typeof result.data === 'object' ? result.data : null;
    return String((nested && nested.id) || (result && result.id) || fallback || '');
  }
  function agyNewId(prefix) {
    return prefix + '_' + Date.now().toString(16) + Math.random().toString(16).slice(2, 10);
  }
  function agyDelay(ms) { return new Promise(resolve => setTimeout(resolve, ms)); }

  function agyCat(action, resources) {
    const a = String(action || '').toLowerCase();
    const r = (Array.isArray(resources) ? resources : []).join(' ').toLowerCase();
    if (/bash|shell|command|exec|terminal|pty|process/.test(a)) return 'command';
    if (/edit|write|patch|apply|multiedit|save|create/.test(a)) return 'edit';
    if (/fetch|web|http|url|browser/.test(a) || /^https?:\/\//.test(r)) return 'site';
    if (/question/.test(a)) return 'ext';
    return 'ext';
  }

  function agyArray(payload) {
    return Array.isArray(payload && payload.data) ? payload.data : (Array.isArray(payload) ? payload : []);
  }

  function agyExtractText(payload) {
    const list = agyArray(payload);
    for (const m of list) {
      const role = String((m && (m.role || (m.info && m.info.role))) || '');
      if (role !== 'assistant') continue;
      const parts = (m && Array.isArray(m.parts)) ? m.parts : [];
      const text = parts.filter(p => p && p.type === 'text' && typeof p.text === 'string').map(p => p.text).join('\n').trim();
      if (text) return text;
    }
    return '';
  }

  /** Read real persisted tool states; never infer a tool succeeded from an event label alone. */
  function agyPersistedTools(payload) {
    const out = [];
    for (const m of agyArray(payload)) {
      const parts = (m && Array.isArray(m.parts)) ? m.parts : [];
      for (const p of parts) {
        if (!p || p.type !== 'tool') continue;
        const state = (p.state && typeof p.state === 'object') ? p.state : {};
        const status = String(state.status || p.status || '');
        if (!status) continue;
        out.push({
          name: String(p.tool || p.name || 'tool'),
          status,
          error: String((state.error && (state.error.message || state.error)) || p.error || '').slice(0, 300)
        });
      }
    }
    return out;
  }

  async function agyVerifyResult(run) {
    // Fetch the persisted turn from the real OpenCode server: the answer and every tool state
    // must be confirmed by OpenCode before this client can claim completion.
    const msgs = await agyCall('GET', '/session/' + encodeURIComponent(run.sid) + '/message?limit=200&order=desc');
    const text = agyExtractText(msgs) || Array.from(run.parts.values()).join('\n').trim();
    const tools = agyPersistedTools(msgs);
    const errors = tools.filter(t => /error|failed|rejected|aborted/.test(t.status.toLowerCase()));
    let changes = { available: false, files: null };
    try {
      const git = await ocLocalCall('/git/status', {});
      if (git && git.ok) {
        changes.available = true;
        const files = (git.files && Array.isArray(git.files)) ? git.files : (git.changes && Array.isArray(git.changes) ? git.changes : null);
        changes.files = files ? files.length : (typeof git.changed === 'number' ? git.changed : null);
      }
    } catch (_) { /* read-only check; absence is reported as unavailable */ }
    return {
      ok: !!text && errors.length === 0,
      text,
      tools,
      errors,
      changes,
      streamReconnects: run.streamReconnects || 0,
      interruptConfirmed: !!run.interruptConfirmed
    };
  }

  function agyEventSession(ev) {
    if (!ev || typeof ev !== 'object') return '';
    return String(ev.sessionID || (ev.form && ev.form.sessionID) || (ev.info && ev.info.sessionID) || '');
  }

  /* Upstream OpenCode emits {type, properties:{...}} (and some bridge events use `data`).
     The Kotlin supervisor already flattens these, but flatten here too so the client is
     correct regardless of which layer delivered the event. */
  function agyNormalizeEvent(ev) {
    if (!ev || typeof ev !== 'object' || Array.isArray(ev)) return null;
    const props = (ev.properties && typeof ev.properties === 'object') ? ev.properties
      : (ev.data && typeof ev.data === 'object') ? ev.data : null;
    if (!props) return ev;
    const out = Object.assign({}, props, { type: String(ev.type || '') });
    if (ev.id != null && out.eventID == null) out.eventID = ev.id;
    return out;
  }

  function agyAllRuns() {
    const all = [];
    for (const r of runsBySession.values()) all.push(r);
    if (active && all.indexOf(active) < 0) all.push(active);
    return all;
  }

  window.__csAntiGemEvent = function (raw) {
    let ev;
    try { ev = typeof raw === 'string' ? JSON.parse(raw) : raw; } catch (_) { return; }
    ev = agyNormalizeEvent(ev);
    if (!ev || typeof ev !== 'object') return;
    const type = String(ev.type || '');
    if (type.indexOf('bridge.event-stream.') === 0) {
      for (const r of agyAllRuns()) r.handle(ev); // stream state concerns every live run
      return;
    }
    const sid = agyEventSession(ev);
    const run = sid ? runsBySession.get(sid) : null;
    if (run && run.handle) { run.handle(ev); return; }
    if (active && active.handle) active.handle(ev); // run.handle still enforces the session guard
  };

  async function runOpenCodeAntiGemNative(fullPrompt, sess, signal) {
    const previousSid = String(sess.openCodeSessionId || '');
    const previousRun = previousSid ? runsBySession.get(previousSid) : null;
    if (previousRun && !previousRun.finished) {
      ocExecLog('antigem-native', { duplicateSuppressed: true, sessionId: previousSid });
      return { ok: false, exitCode: 1, state: 'DUPLICATE_SUPPRESSED', text: 'An agent task is already running in this session.', sessionId: previousSid };
    }

    let run = null;
    let onAbort = null;
    let finished = false;
    const cleanup = async () => {
      if (finished) return;
      finished = true;
      if (signal && onAbort) signal.removeEventListener('abort', onAbort);
      if (run) {
        run.finished = true;
        if (run.doneResolve) { const resolve = run.doneResolve; run.doneResolve = null; resolve(run.outcome || { kind: 'interrupted' }); }
        if (run.sid) {
          await ocLocalCall('/opencode/bridge/events/stop', { sessionId: run.sid }).catch(() => {});
          if (runsBySession.get(run.sid) === run) runsBySession.delete(run.sid);
        }
      }
      if (active === run) active = null;
    };

    try {
      let st = null;
      try { st = await ocLocalCall('/opencode/bridge/status', {}); } catch (_) { st = null; }
      let started = null;
      if (!st || !st.running || !st.openCodeRunning) {
        try { started = await ocLocalCall('/opencode/bridge/start', {}); }
        catch (e) { started = { ok: false, error: String(e && e.message || e) }; }
        if (!started || started.ok !== true) {
          ocExecLog('antigem-native', { route: 'fallback-cli', reason: String((started && started.error) || 'bridge unavailable').slice(0, 300) });
          return await runOpenCodeAndroidLocal(fullPrompt, sess, true);
        }
      }
      ocExecLog('antigem-native', { route: 'bridge', reused: !!(st && st.running), port: 18764 });

      run = {
        sid: String(sess.openCodeSessionId || ''),
        parts: new Map(),
        tools: new Map(),
        doneResolve: null,
        outcome: null,
        permissions: new Map(),
        seenEvents: new Set(),
        handle: null,
        finished: false,
        streamReconnects: 0,
        resubscribing: false,
        interruptConfirmed: false
      };
      const done = new Promise(resolve => { run.doneResolve = resolve; });

      run.handle = ev => {
        if (run.finished || !ev || typeof ev !== 'object') return;
        const sid = agyEventSession(ev);
        if (sid && run.sid && sid !== run.sid) return; // never leak another chat's events
        const type = String(ev.type || '');
        if (!type) return;
        if (type === 'bridge.event-stream.connected') { run.streamError = ''; return; }
        if (type === 'bridge.event-stream.reconnecting') { run.streamReconnects = Number(ev.attempt || 0); return; }
        if (type === 'bridge.event-stream.closed') {
          if (run.finished || run.resubscribing) return;
          run.resubscribing = true;
          ocLocalCall('/opencode/bridge/events/start', { sessionId: run.sid })
            .then(res => { if (!res || res.ok !== true) throw new Error('event resubscribe rejected'); ocExecLog('antigem-native', { eventsResubscribed: true, sessionId: run.sid }); })
            .catch(err => { run.streamError = String(err && err.message || err).slice(0, 200); ocExecLog('antigem-native', { eventsResubscribeFailed: run.streamError }); })
            .then(() => { run.resubscribing = false; });
          return;
        }
        // Reconnects can replay an event. Ignore exact duplicates without hiding new deltas.
        const dedupeKey = String(ev.eventID || ev.id || '') || (type + '|' + sid + '|' + String(ev.assistantMessageID || ev.messageID || '') + '|' + String(ev.ordinal || '') + '|' + JSON.stringify(ev));
        if (run.seenEvents.has(dedupeKey)) return;
        if (run.seenEvents.size > 2000) run.seenEvents.clear();
        run.seenEvents.add(dedupeKey);
        if (type === 'session.text.delta' || type === 'session.text.ended') {
          const key = 'text:' + String(ev.assistantMessageID || ev.messageID || '') + ':' + Number(ev.ordinal || 0);
          if (type === 'session.text.ended') {
            if (typeof ev.text === 'string') run.parts.set(key, ev.text);
          } else if (typeof ev.delta === 'string') {
            run.parts.set(key, (run.parts.get(key) || '') + ev.delta);
          }
          if (maFeed) {
            const tail = Array.from(run.parts.values()).join('').replace(/\s+/g, ' ').trim().slice(-160);
            if (!maFeed.liveRowId || !maFeed.rows.has(maFeed.liveRowId)) maFeed.liveRowId = feedPush('AntiGem bridge: writing… · ' + tail, { force: true });
            else feedSet(maFeed.liveRowId, 'AntiGem bridge: writing… · ' + tail);
          }
        } else if (type === 'session.reasoning.delta' || type === 'session.reasoning.ended') {
          // Reasoning is shown in the activity feed only; it is never mixed into the answer text.
          const thought = String(ev.delta || ev.text || '').replace(/\s+/g, ' ').trim().slice(-160);
          if (thought && maFeed && maFeed.liveRowId) feedSet(maFeed.liveRowId, 'AntiGem bridge: thinking… · ' + thought);
        } else if (/^session\.tool\.(input\.started|input\.ended|called|progress|success|failed)$/.test(type)) {
          const name = String(ev.name || ev.tool || 'tool');
          const key = String(ev.callID || ev.toolCallID || ev.id || '') || (name + '|' + run.tools.size);
          const status = /failed/.test(type) ? 'error' : /success/.test(type) ? 'success' : 'running';
          run.tools.set(key, { name, status });
          const label = status === 'running' ? ((/called|input\.started/.test(type) ? 'Running ' : 'Updating ') + name)
            : status === 'success' ? ('Completed ' + name) : ('Failed ' + name);
          if (maFeed && maFeed.liveRowId) feedSet(maFeed.liveRowId, 'AntiGem bridge: ' + label);
        } else if (type === 'permission.asked') {
          const id = String(ev.id || '');
          if (!id || run.permissions.has(id)) return;
          const action = String(ev.action || 'tool');
          const resources = Array.isArray(ev.resources) ? ev.resources : [];
          const cat = agyCat(action, resources);
          const preview = action + (resources.length ? '\n' + resources.join('\n') : '');
          const permSid = agyEventSession(ev) || run.sid;
          // Explicit UI approval only. Rejection is the default on any dismiss/error.
          const prompt = approve('OpenCode permission request', preview, 'opencode:' + id, permMeta(cat, resources.join(', ') || action));
          run.permissions.set(id, prompt);
          prompt.then(ok => {
            // Upstream contract: POST /session/{sid}/permission/{id}/reply {decision: once|always|reject}
            return agyCall('POST', '/session/' + encodeURIComponent(permSid) + '/permission/' + encodeURIComponent(id) + '/reply', { decision: ok ? 'once' : 'reject' });
          })
            .catch(err => ocExecLog('antigem-native', { permissionReplyError: String(err && err.message || err).slice(0, 200) }))
            .finally(() => run.permissions.delete(id));
          return;
        } else if (type === 'permission.replied') {
          return;
        } else if (type === 'session.execution.succeeded' || type === 'session.idle') {
          if (!run.outcome) run.outcome = { kind: 'ok' };
          if (run.doneResolve) { const resolve = run.doneResolve; run.doneResolve = null; resolve(run.outcome); }
        } else if (type === 'session.execution.interrupted') {
          if (!run.outcome) run.outcome = { kind: 'interrupted' };
          if (run.doneResolve) { const resolve = run.doneResolve; run.doneResolve = null; resolve(run.outcome); }
        } else if (type === 'session.execution.failed') {
          if (!run.outcome) run.outcome = { kind: 'error', error: String((ev.error && (ev.error.message || ev.error)) || 'OpenCode execution failed').slice(0, 1200) };
          if (run.doneResolve) { const resolve = run.doneResolve; run.doneResolve = null; resolve(run.outcome); }
        }
      };
      active = run;
      if (run.sid) runsBySession.set(run.sid, run);

      onAbort = () => {
        if (run.finished || run.abortHandled) return;
        run.abortHandled = true;
        // Stop only this session through the real upstream interrupt endpoint.
        if (run.sid) {
          run.interruptPromise = agyCall('POST', '/session/' + encodeURIComponent(run.sid) + '/interrupt')
            .then(() => { run.interruptConfirmed = true; })
            .catch(err => { run.interruptError = String(err && err.message || err).slice(0, 200); });
        }
        if (!run.outcome) run.outcome = { kind: 'interrupted' };
        if (run.doneResolve) { const resolve = run.doneResolve; run.doneResolve = null; resolve(run.outcome); }
      };
      if (signal) signal.addEventListener('abort', onAbort, { once: true });

      const model = agyModelRef(currentOpenCodeModel());
      if (!run.sid) {
        const body = { id: agyNewId('ses') };
        const ws = (started && started.workspace) || (st && st.workspace) || '';
        if (ws) body.location = { directory: ws };
        if (model) body.model = model;
        const created = await agyCall('POST', '/session', body);
        run.sid = agySessionId(created, body.id);
        if (!run.sid) throw new Error('The bridge did not return a session id.');
        const restored = await agyGetSession(run.sid); // verify get against the real OpenCode server
        if (!restored) throw new Error('The created OpenCode session could not be read back.');
      } else {
        const restored = await agyGetSession(run.sid);
        // Only an explicit different id proves the persisted session is stale. A transient
        // read failure must not silently start a second session for the same chat.
        if (restored && restored.id && restored.id !== run.sid) {
          ocExecLog('antigem-native', { staleSession: true, sessionId: run.sid });
          run.sid = '';
          sess.openCodeSessionId = '';
        }
        if (!run.sid) {
          const body = { id: agyNewId('ses') };
          const ws = (started && started.workspace) || (st && st.workspace) || '';
          if (ws) body.location = { directory: ws };
          if (model) body.model = model;
          const created = await agyCall('POST', '/session', body);
          run.sid = agySessionId(created, body.id);
          if (!run.sid) throw new Error('The bridge did not return a session id.');
          const restoredNew = await agyGetSession(run.sid);
          if (!restoredNew) throw new Error('The created OpenCode session could not be read back.');
        } else if (model) {
          await agyCall('POST', '/session/' + encodeURIComponent(run.sid) + '/model', { model });
        }
      }
      sess.openCodeSessionId = run.sid;
      runsBySession.delete(run.sid);
      runsBySession.set(run.sid, run);

      // Subscribe BEFORE prompting so an early permission.asked can never be missed.
      const subscription = await ocLocalCall('/opencode/bridge/events/start', { sessionId: run.sid });
      if (!subscription || subscription.ok !== true)
        throw new Error((subscription && subscription.error) || 'Event subscription was rejected.');

      await agyCall('POST', '/session/' + encodeURIComponent(run.sid) + '/prompt', {
        id: agyNewId('msg'), text: String(fullPrompt || '')
      });
      run.promptSent = true; // after this point a CLI fallback would duplicate the task

      let timerHandle = null;
      const timer = new Promise(res => { timerHandle = setTimeout(() => res({ kind: 'timeout' }), 15 * 60 * 1000); });
      let outcome = await Promise.race([done, timer]);
      if (timerHandle) clearTimeout(timerHandle); // never keep the run alive after it finishes
      if (outcome.kind === 'interrupted' && run.interruptPromise) {
        await Promise.race([run.interruptPromise, agyDelay(800)]); // bounded confirmation, never a hang
      }
      if (outcome.kind === 'timeout') {
        await agyCall('POST', '/session/' + encodeURIComponent(run.sid) + '/interrupt').catch(() => {});
        await cleanup();
        return { ok: false, exitCode: 124, state: 'TIMED_OUT', text: '', sessionId: run.sid, streamReconnects: run.streamReconnects };
      }
      if (outcome.kind === 'interrupted') {
        await cleanup();
        return { ok: false, exitCode: 130, state: 'INTERRUPTED', text: '', sessionId: run.sid, interruptConfirmed: run.interruptConfirmed, streamReconnects: run.streamReconnects };
      }
      if (outcome.kind === 'error') {
        await cleanup();
        return { ok: false, exitCode: 1, state: 'FAILED', text: '', sessionId: run.sid, providerError: { type: 'bridge', message: outcome.error }, streamReconnects: run.streamReconnects };
      }

      const verified = await agyVerifyResult(run);
      await cleanup();
      if (!verified.ok) {
        const message = verified.errors.length
          ? 'OpenCode reported tool failures: ' + verified.errors.map(t => t.name + ' (' + t.status + ')').join(', ').slice(0, 400)
          : 'OpenCode reported success but no assistant text was persisted. No change is reported as completed.';
        return { ok: false, exitCode: 1, state: 'FAILED', text: '', sessionId: run.sid, providerError: { type: 'bridge-verification', message }, verification: verified };
      }
      return {
        ok: true, exitCode: 0, state: 'COMPLETED', text: verified.text, sessionId: run.sid,
        engine: 'antigem-opencode-bridge', verification: verified
      };
    } catch (e) {
      await cleanup();
      const reason = String(e && e.message || e).slice(0, 300);
      if (run && run.promptSent) {
        // The task is already running (or ran) on the bridge. Never resend it on the CLI.
        ocExecLog('antigem-native', { route: 'bridge-error', reason });
        return { ok: false, exitCode: 1, state: 'FAILED', text: '', sessionId: run.sid,
          providerError: { type: 'bridge-verification', message: reason } };
      }
      ocExecLog('antigem-native', { route: 'fallback-cli', reason });
      return await runOpenCodeAndroidLocal(fullPrompt, sess, true);
    }
  }

  window.runOpenCodeAntiGemNative = runOpenCodeAntiGemNative;
  window.antigemListOpenCodeSessions = agyListSessions;
})();
