'use strict';
(() => {
  const MAX_ACTIVE = 8;
  const MAX_CHUNKS = 64;
  const MAX_ITEMS = 2000;
  const MAX_BYTES = 512 * 1024;
  const STALE_MS = 5 * 60 * 1000;
  const collectors = new Map();
  let sequence = 0;

  function tokenKey(token) {
    if (typeof token === 'string' && token.length > 0 && token.length <= 120) return 's:' + token;
    if (typeof token === 'number' && Number.isSafeInteger(token) && token >= -2147483648 && token <= 2147483647) return 'n:' + token;
    return '';
  }
  function compositeKey(sessionId, token) {
    const normalized = tokenKey(token);
    return normalized ? String(sessionId || '') + '|' + normalized : '';
  }
  function prune(now = Date.now()) {
    for (const [key, item] of collectors) {
      if (now - item.updatedAt > STALE_MS) collectors.delete(key);
    }
  }
  function snapshot(item) {
    return {
      items: item.items.slice(),
      chunks: item.chunks,
      bytes: item.bytes,
      truncated: item.truncated,
      malformed: item.malformed,
      requestId: item.requestId,
      receivedItems: item.items.length,
      completionList: item.completionList ? { ...item.completionList, items: item.items.slice() } : null,
      reason: item.reason
    };
  }
  function create(sessionId, onUpdate, onLimit, kind = 'array') {
    const id = String(sessionId || '');
    if (!/^[a-zA-Z0-9_-]{8,48}$/.test(id) || !['array', 'completion'].includes(kind)) return null;
    const now = Date.now();
    prune(now);
    if (collectors.size >= MAX_ACTIVE) return null;
    const token = 'codespace-partial-' + id + '-' + (++sequence);
    const key = compositeKey(id, token);
    const item = {
      sessionId: id,
      token,
      kind,
      items: [],
      completionList: null,
      chunks: 0,
      bytes: 0,
      truncated: false,
      malformed: false,
      requestId: '',
      reason: '',
      createdAt: now,
      updatedAt: now,
      onUpdate: typeof onUpdate === 'function' ? onUpdate : null,
      onLimit: typeof onLimit === 'function' ? onLimit : null
    };
    collectors.set(key, item);
    return { token };
  }
  function bindRequest(sessionId, token, requestId) {
    const key = compositeKey(sessionId, token), item = key && collectors.get(key);
    if (!item) return false;
    if (typeof requestId !== 'string' || !/^codespace-[1-9][0-9]{0,17}$/.test(requestId)) return false;
    item.requestId = requestId;
    if (item.truncated && item.onLimit) {
      try { item.onLimit(item.requestId, snapshot(item)); } catch (_) {}
    }
    return true;
  }
  function append(sessionId, token, value) {
    const key = compositeKey(sessionId, token), item = key && collectors.get(key);
    if (!item) return null;
    item.updatedAt = Date.now();
    if (item.truncated) return { matched: true, accepted: false, ...snapshot(item) };
    let chunkItems = value, completionEnvelope = null;
    if (!Array.isArray(value)) {
      // LSP 3.18 completion partial results may begin with a CompletionList;
      // following progress notifications then carry CompletionItem[] chunks.
      if (item.kind === 'completion' && item.chunks === 0 && value && typeof value === 'object' &&
          Array.isArray(value.items) && typeof value.isIncomplete === 'boolean') {
        chunkItems = value.items;
        completionEnvelope = value;
      } else {
        item.malformed = true;
        item.truncated = true;
        item.reason = 'The server sent an invalid partial-result payload';
        if (item.requestId && item.onLimit) {
          try { item.onLimit(item.requestId, snapshot(item)); } catch (_) {}
        }
        return { matched: true, accepted: false, limitReached: true, ...snapshot(item) };
      }
    }
    let encoded;
    try { encoded = JSON.stringify(value); } catch (_) { encoded = ''; }
    const byteCount = encoded ? new TextEncoder().encode(encoded).length : 0;
    const nextChunk = item.chunks + 1;
    const nextItems = item.items.length + chunkItems.length;
    const nextBytes = item.bytes + byteCount;
    if (!encoded || nextChunk > MAX_CHUNKS || nextItems > MAX_ITEMS || nextBytes > MAX_BYTES) {
      item.truncated = true;
      item.reason = !encoded ? 'A partial-result chunk could not be serialized safely' :
        nextChunk > MAX_CHUNKS ? 'The partial-result chunk limit was reached' :
          nextItems > MAX_ITEMS ? 'The partial-result item limit was reached' : 'The partial-result memory limit was reached';
      if (item.requestId && item.onLimit) {
        try { item.onLimit(item.requestId, snapshot(item)); } catch (_) {}
      }
      return { matched: true, accepted: false, limitReached: true, ...snapshot(item) };
    }
    if (completionEnvelope) item.completionList = { ...completionEnvelope, items: [] };
    item.items.push(...chunkItems);
    item.chunks = nextChunk;
    item.bytes = nextBytes;
    if (item.onUpdate) {
      try { item.onUpdate(item.items, snapshot(item)); } catch (_) {}
    }
    return { matched: true, accepted: true, ...snapshot(item) };
  }
  function finish(sessionId, token) {
    const key = compositeKey(sessionId, token), item = key && collectors.get(key);
    if (!item) return null;
    collectors.delete(key);
    return snapshot(item);
  }
  function clearSession(sessionId) {
    const id = String(sessionId || '');
    for (const [key, item] of collectors) if (item.sessionId === id) collectors.delete(key);
  }
  function activeCount() { prune(); return collectors.size; }

  const api = Object.freeze({
    create,
    bindRequest,
    append,
    finish,
    clearSession,
    activeCount,
    limits: Object.freeze({ maxActive: MAX_ACTIVE, maxChunks: MAX_CHUNKS, maxItems: MAX_ITEMS, maxBytes: MAX_BYTES, staleMs: STALE_MS })
  });
  if (typeof window !== 'undefined') window.CodeSpaceLspPartialResults = api;
})();
