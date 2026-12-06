/* Shared SSE parser for model responses and bridge event streams.
 * It handles LF, CRLF and CR delimiters, multi-line data fields, chunk boundaries,
 * and a final event whose last line is not followed by a newline/blank line. */
async function readSSEBody(reader, onData, signal) {
  const decoder = new TextDecoder();
  let buffer = '', dataLines = [];
  const dispatch = () => {
    if (!dataLines.length) return;
    const payload = dataLines.join('\n').trim();
    dataLines = [];
    if (!payload || payload === '[DONE]') return;
    let parsed;
    try { parsed = JSON.parse(payload); } catch { return; }
    onData(parsed);
  };
  const consumeLine = line => {
    if (line === '') { dispatch(); return; }
    if (line.startsWith(':')) return; // SSE comment/heartbeat
    const colon = line.indexOf(':');
    const field = colon < 0 ? line : line.slice(0, colon);
    if (field !== 'data') return;
    let value = colon < 0 ? '' : line.slice(colon + 1);
    if (value.startsWith(' ')) value = value.slice(1); // SSE removes at most one leading space
    if (value.trim() === '[DONE]') { dispatch(); return; }
    // OpenAI-compatible gateways normally emit one JSON object per data line. Dispatch
    // that common case immediately; if a JSON object is split over multiple data lines,
    // retain the lines until the joined payload becomes valid JSON or the event ends.
    const candidate = dataLines.length ? dataLines.concat(value).join('\n') : value;
    try {
      const parsed = JSON.parse(candidate);
      dataLines = [];
      onData(parsed);
    } catch {
      // Tolerate gateways that omit event separators between independent JSON data lines.
      // Do not let one malformed line poison the next otherwise-valid event.
      if (dataLines.length) {
        try {
          const standalone = JSON.parse(value);
          dataLines = [];
          onData(standalone);
          return;
        } catch { /* still a multi-line JSON payload; keep buffering */ }
      }
      dataLines.push(value);
    }
  };
  const drain = final => {
    for (;;) {
      const at = buffer.search(/[\r\n]/);
      if (at < 0) break;
      const ch = buffer[at];
      // A CR at the end of a chunk may be the first half of CRLF; wait for its LF.
      if (ch === '\r' && at === buffer.length - 1 && !final) break;
      const width = ch === '\r' && buffer[at + 1] === '\n' ? 2 : 1;
      consumeLine(buffer.slice(0, at));
      buffer = buffer.slice(at + width);
    }
    if (final) {
      if (buffer.length) consumeLine(buffer);
      buffer = '';
      dispatch(); // EOF also terminates the final event, even without a blank line.
    }
  };
  for (;;) {
    const part = await reader.read();
    if (part.done) {
      buffer += decoder.decode();
      drain(true);
      break;
    }
    buffer += decoder.decode(part.value, { stream: true });
    drain(false);
  }
  if (signal && signal.aborted) throw new DOMException('Aborted', 'AbortError');
}

async function consumeSSE(pathname, signal, onData) {
  const r = await fetch(L.bridgeUrl.replace(/\/+$/, '') + pathname, {
    method: 'GET', signal, headers: { Authorization: 'Bearer ' + L.bridgeToken, Accept: 'text/event-stream' }, cache: 'no-store'
  });
  if (!r.ok || !r.body) throw new Error('Stream connection failed (' + r.status + ')');
  await readSSEBody(r.body.getReader(), onData, signal);
}

/* ================= bridge client ================= */
