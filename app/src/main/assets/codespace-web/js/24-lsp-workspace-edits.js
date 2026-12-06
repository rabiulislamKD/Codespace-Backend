'use strict';
// CodeSpace Android LSP workspace-edit planner. Pure, bounded helpers shared by the
// editor client and regression tests. Storage writes remain in the native transaction API.
(function (global) {
  function fail(message) { throw new Error(message); }

  function uriToRelativePath(uri, workspaceRoot) {
    if (typeof uri !== 'string' || !uri || uri.length > 8192) fail('Invalid language-server document URI');
    if (typeof workspaceRoot !== 'string' || !workspaceRoot.startsWith('/')) fail('Language-server workspace root is unavailable');
    // Inspect the raw URI path before URL parsing: WHATWG URL normalizes literal and
    // percent-encoded dot segments, which could otherwise hide an attempted traversal.
    // Android's java.io.File.toURI() emits file:/absolute/path (one slash),
    // while many LSP clients emit file:///absolute/path. Accept both forms and
    // the explicit localhost authority; reject remote authorities before parsing.
    const rawPathMatch = uri.match(/^file:(?:\/\/([^/?#]*))?(\/[^?#]*)$/i);
    if (!rawPathMatch) fail('Only local workspace file URIs can be edited');
    const rawAuthority = rawPathMatch[1] || '';
    if (rawAuthority && rawAuthority.toLowerCase() !== 'localhost') fail('Only local workspace file URIs can be edited');
    let decodedRawPath;
    try { decodedRawPath = decodeURIComponent(rawPathMatch[2]); } catch { fail('Document URI contains invalid path encoding'); }
    if (decodedRawPath.includes('\\')) fail('Backslashes are not allowed in workspace paths');
    const rawParts = decodedRawPath.split('/');
    if (rawParts.some(part => part === '.' || part === '..')) fail('Language-server edit contains an unsafe workspace path');

    let parsed;
    try { parsed = new URL(uri); } catch { fail('Language server returned an invalid document URI'); }
    if (parsed.protocol !== 'file:' || (parsed.hostname && parsed.hostname !== 'localhost') ||
        parsed.username || parsed.password || parsed.search || parsed.hash) {
      fail('Only local workspace file URIs can be edited');
    }
    let absolute;
    try { absolute = decodeURIComponent(parsed.pathname); } catch { fail('Document URI contains invalid path encoding'); }
    if (absolute.includes('\\')) fail('Backslashes are not allowed in workspace paths');
    absolute = absolute.replace(/\/{2,}/g, '/');
    const root = workspaceRoot.replace(/\\/g, '/').replace(/\/{2,}/g, '/').replace(/\/$/, '');
    if (!root || absolute === root || !absolute.startsWith(root + '/')) fail('Language-server edit targets a file outside the active workspace');
    const relative = absolute.slice(root.length + 1);
    const parts = relative.split('/');
    if (!relative || parts.some(part => !part || part === '.' || part === '..' || /[\u0000-\u001f\u007f]/.test(part))) {
      fail('Language-server edit contains an unsafe workspace path');
    }
    return relative;
  }

  function normalizeWorkspaceResourceOperation(workspaceEdit, workspaceRoot) {
    if (!workspaceEdit || typeof workspaceEdit !== 'object' || Array.isArray(workspaceEdit)) fail('Language server returned an invalid workspace edit');
    const documentChanges = workspaceEdit.documentChanges;
    if (documentChanges === undefined || documentChanges === null) return null;
    if (!Array.isArray(documentChanges)) fail('Workspace edit documentChanges must be an array');
    const resourceRows = documentChanges.filter(change => change && typeof change === 'object' && typeof change.kind === 'string');
    if (!resourceRows.length) return null;
    if (documentChanges.length !== 1 || resourceRows.length !== 1) {
      fail('A workspace edit may contain only one file resource operation; mixed and multi-operation batches are not supported');
    }
    if (workspaceEdit.changes !== undefined && workspaceEdit.changes !== null) {
      if (typeof workspaceEdit.changes !== 'object' || Array.isArray(workspaceEdit.changes)) fail('Workspace edit changes must be a URI-to-edits object');
      if (Object.keys(workspaceEdit.changes).length) fail('Text edits cannot be mixed with a file resource operation');
    }
    const change = resourceRows[0];
    const options = change.options === undefined || change.options === null ? {} : change.options;
    if (!options || typeof options !== 'object' || Array.isArray(options)) fail('Workspace resource operation options must be an object');
    const boolOption = (name, fallback = false) => {
      if (options[name] === undefined) return fallback;
      if (typeof options[name] !== 'boolean') fail('Workspace resource operation option ' + name + ' must be boolean');
      return options[name];
    };
    if (change.kind === 'create') {
      if (typeof change.uri !== 'string') fail('CreateFile is missing its URI');
      const overwrite = boolOption('overwrite');
      const ignoreIfExists = boolOption('ignoreIfExists');
      if (overwrite) fail('CreateFile overwrite is not supported safely');
      return { kind: 'create', path: uriToRelativePath(change.uri, workspaceRoot), ignoreIfExists };
    }
    if (change.kind === 'rename') {
      if (typeof change.oldUri !== 'string' || typeof change.newUri !== 'string') fail('RenameFile is missing its source or destination URI');
      const from = uriToRelativePath(change.oldUri, workspaceRoot);
      const to = uriToRelativePath(change.newUri, workspaceRoot);
      if (from === to) fail('RenameFile source and destination must be different paths');
      const overwrite = boolOption('overwrite');
      const ignoreIfExists = boolOption('ignoreIfExists');
      if (overwrite) fail('RenameFile overwrite is not supported safely');
      return { kind: 'rename', from, to, ignoreIfExists };
    }
    if (change.kind === 'delete') {
      if (typeof change.uri !== 'string') fail('DeleteFile is missing its URI');
      return { kind: 'delete', path: uriToRelativePath(change.uri, workspaceRoot), recursive: boolOption('recursive'), ignoreIfNotExists: boolOption('ignoreIfNotExists') };
    }
    fail('Unsupported workspace resource operation: ' + change.kind);
  }

  function normalizeWorkspaceEdit(workspaceEdit, workspaceRoot) {
    if (!workspaceEdit || typeof workspaceEdit !== 'object' || Array.isArray(workspaceEdit)) fail('Language server returned an invalid workspace edit');
    const rows = [];
    const seen = new Set();
    const add = (uri, edits, version) => {
      const path = uriToRelativePath(uri, workspaceRoot);
      const key = path.toLowerCase();
      if (seen.has(key)) fail('Workspace edit contains duplicate documents: ' + path);
      seen.add(key);
      if (!Array.isArray(edits) || edits.length === 0) fail('Workspace edit contains an empty or invalid edit list for ' + path);
      if (edits.length > 500) fail('Too many text edits for ' + path);
      if (version !== null && version !== undefined && (!Number.isInteger(version) || version < 0)) fail('Workspace edit contains an invalid document version for ' + path);
      const safeEdits = edits.map((edit, index) => {
        if (!edit || typeof edit !== 'object' || Array.isArray(edit) || !edit.range || typeof edit.newText !== 'string') {
          fail('Workspace edit contains an invalid text edit for ' + path + ' (#' + (index + 1) + ')');
        }
        const { start, end } = edit.range;
        for (const pos of [start, end]) {
          if (!pos || !Number.isInteger(pos.line) || !Number.isInteger(pos.character) || pos.line < 0 || pos.character < 0) {
            fail('Workspace edit contains an invalid text position for ' + path);
          }
        }
        if (edit.newText.length > 1_000_000) fail('A language-server text replacement is too large');
        return { range: { start: { line: start.line, character: start.character }, end: { line: end.line, character: end.character } }, newText: edit.newText };
      });
      rows.push({ uri, path, version: version === undefined ? null : version, edits: safeEdits });
    };

    const changes = workspaceEdit.changes;
    if (changes !== undefined && changes !== null) {
      if (typeof changes !== 'object' || Array.isArray(changes)) fail('Workspace edit changes must be a URI-to-edits object');
      const entries = Object.entries(changes);
      if (entries.length > 50) fail('Workspace edit affects too many files (maximum 50)');
      for (const [uri, edits] of entries) add(uri, edits, null);
    }

    const documentChanges = workspaceEdit.documentChanges;
    if (documentChanges !== undefined && documentChanges !== null) {
      if (!Array.isArray(documentChanges)) fail('Workspace edit documentChanges must be an array');
      if (documentChanges.length > 50) fail('Workspace edit affects too many files (maximum 50)');
      for (const change of documentChanges) {
        if (!change || typeof change !== 'object' || !change.textDocument || typeof change.textDocument.uri !== 'string') {
          fail('Workspace resource operations (create, rename or delete) are not supported by this transactional text-edit flow');
        }
        add(change.textDocument.uri, change.edits, change.textDocument.version);
      }
    }
    if (rows.length > 50) fail('Workspace edit affects too many files (maximum 50)');
    if (!rows.length) fail('Language server returned no applicable text edits');
    const total = rows.reduce((sum, row) => sum + row.edits.length, 0);
    if (total > 1000) fail('Workspace edit contains too many text edits (maximum 1000)');
    return rows;
  }

  function lineBounds(text) {
    const starts = [0], ends = [];
    for (let i = 0; i < text.length; i++) {
      const ch = text.charCodeAt(i);
      if (ch === 13 || ch === 10) {
        ends.push(i);
        if (ch === 13 && text.charCodeAt(i + 1) === 10) i++;
        starts.push(i + 1);
      }
    }
    ends.push(text.length);
    return { starts, ends };
  }

  function offsetAt(text, position, bounds) {
    if (!position || !Number.isInteger(position.line) || !Number.isInteger(position.character) || position.line < 0 || position.character < 0 || position.line >= bounds.starts.length) {
      fail('Language server returned a text position outside the document');
    }
    const start = bounds.starts[position.line], end = bounds.ends[position.line];
    if (position.character > end - start) fail('Language server returned a character position outside the line');
    return start + position.character;
  }

  function applyTextEdits(text, edits) {
    if (typeof text !== 'string' || !Array.isArray(edits) || !edits.length) fail('No valid text edits to apply');
    const bounds = lineBounds(text);
    const ordered = edits.map(edit => ({
      start: offsetAt(text, edit.range.start, bounds),
      end: offsetAt(text, edit.range.end, bounds),
      text: edit.newText
    })).sort((a, b) => b.start - a.start || b.end - a.end);
    let lastStart = text.length + 1, previousStart = -1, next = text;
    for (const edit of ordered) {
      if (edit.end < edit.start || edit.end > text.length || edit.end > lastStart || edit.start === previousStart) {
        fail('Language server returned overlapping or ambiguous text edits');
      }
      next = next.slice(0, edit.start) + edit.text + next.slice(edit.end);
      lastStart = edit.start;
      previousStart = edit.start;
    }
    return next;
  }

  global.CodeSpaceLspWorkspaceEdits = Object.freeze({ uriToRelativePath, normalizeWorkspaceEdit, normalizeWorkspaceResourceOperation, applyTextEdits });
})(typeof window !== 'undefined' ? window : globalThis);
