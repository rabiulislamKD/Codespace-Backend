const ago = t => { const s = Math.max(0, (Date.now() - t) / 1000); return s < 60 ? 'just now' : s < 3600 ? Math.floor(s / 60) + ' min ago' : s < 86400 ? Math.floor(s / 3600) + ' h ago' : Math.floor(s / 86400) + ' d ago'; };
function renderSessions() {
  const box = $('sessList'), q = $('sessFilter').value.trim().toLowerCase(); box.innerHTML = '';
  sessions.slice().sort((a, b) => b.updated - a.updated).filter(s => !q || s.title.toLowerCase().includes(q)).forEach(s => {
    const row = document.createElement('div'); row.className = 'li click' + (s.id === curId ? ' cur' : ''); row.tabIndex = 0;
    row.innerHTML = '<div class="info"><b>' + esc(s.title) + '</b><span>' + ago(s.updated) + ' · ' + s.messages.filter(m => m.role === 'user').length + ' messages</span></div>';
    const del = document.createElement('button'); del.className = 'btn sm danger'; del.type = 'button'; del.textContent = '✕'; del.title = 'Delete this chat'; del.setAttribute('aria-label', 'Delete chat');
    del.onclick = e => { e.stopPropagation(); deleteSession(s.id); };
    row.appendChild(del); row.onclick = () => switchSession(s.id); row.onkeydown = e => { if (e.key === 'Enter') switchSession(s.id); };
    box.appendChild(row);
  });
  if (!box.children.length) box.innerHTML = '<div class="tnote">No chats found.</div>';
}
function switchSession(id) {
  if (id === curId) return;
  if (ctrl) ctrl.abort();
  curId = id; historyVisible = 80; saveSessionsLocal(); renderHistory(); renderPlanPanel(); renderSessions(); updateMeters();
}
function newSession() {
  if (ctrl) ctrl.abort();
  const c = cur();
  if (c && !c.messages.length) { renderHistory(); return; }
  const s = blankSession(); sessions.push(s); curId = s.id; historyVisible = 80; saveSessionsLocal(); renderHistory(); renderPlanPanel(); renderSessions(); updateMeters();
}
function deleteSession(id) {
  if (ctrl && id === curId) ctrl.abort();
  sessions = sessions.filter(s => s.id !== id);
  if (B.ok) bcall('/sessions/delete', { id }).catch(() => {});
  if (!sessions.length) sessions.push(blankSession());
  if (!sessions.some(s => s.id === curId)) { curId = sessions.slice().sort((a, b) => b.updated - a.updated)[0].id; renderHistory(); }
  saveSessionsLocal(); renderSessions(); updateMeters();
}

/* ================= editor: tabs, code viewer, tables, preview ================= */

/* ================= Firebase chat-history backup / restore =================
 * Cloud snapshots are opt-in and account-scoped. Restore performs a non-destructive
 * merge by session id + updated timestamp; it never treats an absent cloud chat as
 * a local deletion. Inline image blobs are intentionally excluded by stripSession().
 */
const FIREBASE_HISTORY_SCHEMA_VERSION = 1;
let firebaseHistoryAutoBackupEnabled = false;
let firebaseHistoryAutoBackupTimer = null;
function queueFirebaseHistoryAutoBackup() {
  if (!firebaseHistoryAutoBackupEnabled || !window.CodeSpaceNative || typeof window.CodeSpaceNative.firebaseAutoBackupChatHistory !== 'function') return;
  clearTimeout(firebaseHistoryAutoBackupTimer);
  firebaseHistoryAutoBackupTimer = setTimeout(async () => {
    firebaseHistoryAutoBackupTimer = null;
    try {
      const payload = await exportFirebaseChatHistory();
      if (firebaseHistoryAutoBackupEnabled && window.CodeSpaceNative && typeof window.CodeSpaceNative.firebaseAutoBackupChatHistory === 'function') {
        window.CodeSpaceNative.firebaseAutoBackupChatHistory(payload);
      }
    } catch (error) {
      try { window.CodeSpaceNative.firebaseHistoryBridgeError(String(error && error.message || error || 'Automatic history backup failed')); } catch (_) {}
    }
  }, 3000);
}

const FIREBASE_HISTORY_MAX_SESSIONS = 2000;
const FIREBASE_HISTORY_MAX_JSON_CHARS = 12 * 1024 * 1024;
function firebaseHistorySessionIsValid(session) {
  return !!session && typeof session === 'object' &&
    typeof session.id === 'string' && /^[A-Za-z0-9_-]{1,128}$/.test(session.id) &&
    Array.isArray(session.messages) && session.messages.length <= 50000 &&
    session.messages.every(message => !!message && typeof message === 'object' && !Array.isArray(message) &&
      typeof message.role === 'string' && message.role.length <= 32 &&
      (typeof message.content === 'string' || Array.isArray(message.content)));
}
async function exportFirebaseChatHistory() {
  // Wait for the full IndexedDB history to finish hydrating before snapshotting. The
  // localStorage copy is deliberately capped and must never be used as the cloud source.
  if (idbHydrationPromise) await idbHydrationPromise;
  if (!idbHydrationSucceeded) {
    throw new Error('CodeSpace could not load the full IndexedDB chat history. Backup was stopped rather than uploading a possibly incomplete localStorage copy.');
  }
  if (idbBooted) await persistSessionsIDB().catch(() => {});
  const snapshotSessions = sessions.filter(firebaseHistorySessionIsValid).map(s => stripSession(s));
  const payload = {
    schemaVersion: FIREBASE_HISTORY_SCHEMA_VERSION,
    exportedAtMs: Date.now(),
    activeSessionId: curId,
    sessions: snapshotSessions
  };
  const json = JSON.stringify(payload);
  if (json.length > FIREBASE_HISTORY_MAX_JSON_CHARS) {
    throw new Error('Chat history is larger than the 12 MiB backup limit. Reduce or split very large conversations, then try again.');
  }
  return json;
}
function mergeFirebaseHistorySnapshot(localSessions, localCurrentId, snapshot) {
  if (!snapshot || snapshot.schemaVersion !== FIREBASE_HISTORY_SCHEMA_VERSION || !Array.isArray(snapshot.sessions)) {
    throw new Error('This Firebase history backup uses an unsupported format.');
  }
  if (snapshot.sessions.length > FIREBASE_HISTORY_MAX_SESSIONS) {
    throw new Error('The Firebase history backup contains too many chats.');
  }
  const incoming = [];
  let skippedCount = 0;
  for (const item of snapshot.sessions) {
    if (!firebaseHistorySessionIsValid(item)) { skippedCount++; continue; }
    const copy = { ...item, messages: item.messages.map(m => m && typeof m === 'object' ? { ...m } : m) };
    if (typeof copy.title !== 'string') copy.title = 'Restored chat';
    copy.updated = Number.isFinite(Number(copy.updated)) ? Number(copy.updated) : 0;
    if (!Array.isArray(copy.plan)) copy.plan = [];
    if (!Array.isArray(copy.costEntries)) copy.costEntries = [];
    if (!Array.isArray(copy.tasks)) copy.tasks = [];
    incoming.push(copy);
  }
  if (!incoming.length && snapshot.sessions.length) {
    throw new Error('No valid conversations were found in this Firebase history backup.');
  }

  const current = (localSessions || []).find(s => s.id === localCurrentId);
  const keepCurrent = !!(current && current.messages && current.messages.length);
  // Keep pre-existing local records even if an older legacy message is malformed; a cloud
  // restore must not discard local-only data as a side effect of stricter remote validation.
  const merged = new Map((localSessions || []).filter(s => s && typeof s.id === 'string' &&
    /^[A-Za-z0-9_-]{1,128}$/.test(s.id) && Array.isArray(s.messages)).map(s => [s.id, s]));
  let importedCount = 0;
  let mergedCount = 0;
  for (const remote of incoming) {
    const local = merged.get(remote.id);
    if (!local) {
      merged.set(remote.id, remote);
      importedCount++;
      continue;
    }
    const localUpdated = Number(local.updated) || 0;
    const remoteUpdated = Number(remote.updated) || 0;
    const remoteWins = remoteUpdated > localUpdated ||
      (remoteUpdated === localUpdated && remote.messages.length > (local.messages || []).length);
    if (remoteWins) {
      // Inline image blobs are excluded from cloud snapshots. Preserve a local attachment
      // only when its corresponding message still matches by role + exact content.
      remote.messages = remote.messages.map((message, index) => {
        const localMessage = (local.messages || [])[index];
        if (!message || !localMessage || message.role !== localMessage.role || message.content !== localMessage.content) return message;
        const copy = { ...message };
        if (localMessage.image && !copy.image) copy.image = localMessage.image;
        if (localMessage.images && !copy.images) copy.images = localMessage.images;
        return copy;
      });
      merged.set(remote.id, remote);
      mergedCount++;
    }
  }
  const mergedSessions = [...merged.values()].sort((a, b) => (Number(b.updated) || 0) - (Number(a.updated) || 0));
  let nextCurrentId = localCurrentId;
  if (!keepCurrent || !mergedSessions.some(s => s.id === localCurrentId)) {
    const preferred = mergedSessions.find(s => s.id === snapshot.activeSessionId && s.messages && s.messages.length);
    const newestWithMessages = mergedSessions.find(s => s.messages && s.messages.length);
    nextCurrentId = (preferred || newestWithMessages || mergedSessions[0] || { id: '' }).id;
  }
  return { sessions: mergedSessions, curId: nextCurrentId, importedCount, mergedCount, skippedCount };
}
async function importFirebaseChatHistory(raw) {
  if (ctrl) throw new Error('Stop the active chat turn before restoring history. Your current response will not be interrupted.');
  if (typeof raw !== 'string' || raw.length < 2 || raw.length > FIREBASE_HISTORY_MAX_JSON_CHARS) {
    throw new Error('The Firebase history snapshot is empty or exceeds the 12 MiB restore limit.');
  }
  let snapshot;
  try { snapshot = JSON.parse(raw); } catch { throw new Error('The Firebase history backup is not valid JSON.'); }
  const merged = mergeFirebaseHistorySnapshot(sessions, curId, snapshot);
  sessions = merged.sessions;
  curId = merged.curId;
  if (!sessions.length) sessions.push(blankSession());
  if (!sessions.some(s => s.id === curId)) curId = sessions[0].id;
  cleanLegacyInjectedUserContext(sessions);
  if (typeof markRecoveredTasksInterrupted === 'function') markRecoveredTasksInterrupted();

  // Native restore flow will publish one fresh merged snapshot after this import completes.
  firebaseHistoryAutoBackupEnabled = false;
  clearTimeout(firebaseHistoryAutoBackupTimer); firebaseHistoryAutoBackupTimer = null;
  historyVisible = 80;
  saveSessionsLocal();
  let indexedDbSaved = false;
  if (idbBooted) {
    try { await persistSessionsIDB(); indexedDbSaved = true; }
    catch { /* localStorage remains the existing fallback recovery copy */ }
  }
  renderHistory(); renderPlanPanel(); renderSessions(); updateMeters();
  return {
    ok: true,
    importedCount: merged.importedCount,
    mergedCount: merged.mergedCount,
    skippedCount: merged.skippedCount,
    totalSessions: sessions.length,
    indexedDbSaved
  };
}
window.CodeSpaceFirebaseHistory = Object.freeze({
  exportSnapshot: exportFirebaseChatHistory,
  importSnapshot: importFirebaseChatHistory,
  enableAutoBackup() { firebaseHistoryAutoBackupEnabled = true; },
  disableAutoBackup() { firebaseHistoryAutoBackupEnabled = false; clearTimeout(firebaseHistoryAutoBackupTimer); firebaseHistoryAutoBackupTimer = null; }
});

