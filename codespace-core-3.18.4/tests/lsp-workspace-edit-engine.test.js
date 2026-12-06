'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const source = fs.readFileSync(path.join(__dirname, '../src-js/24-lsp-workspace-edits.js'), 'utf8');
const context = vm.createContext({ URL });
vm.runInContext(source, context, { filename: '24-lsp-workspace-edits.js' });
const engine = context.CodeSpaceLspWorkspaceEdits;
const root = '/workspace/project';
const uri = rel => 'file:///workspace/project/' + rel.split('/').map(encodeURIComponent).join('/');

test('LSP workspace edit helper exports pure planner functions', () => {
  assert.equal(typeof engine.uriToRelativePath, 'function');
  assert.equal(typeof engine.normalizeWorkspaceEdit, 'function');
  assert.equal(typeof engine.normalizeWorkspaceResourceOperation, 'function');
  assert.equal(typeof engine.applyTextEdits, 'function');
});

test('file URIs decode spaces and Unicode into workspace-relative paths', () => {
  assert.equal(engine.uriToRelativePath(uri('src/hello world/বাংলা.js'), root), 'src/hello world/বাংলা.js');
});

test('accepts the exact single-slash file URI form emitted by Java File.toURI()', () => {
  // AndroidLanguageServerHost.documentUri() and initialize() use java.io.File.toURI().
  assert.equal(engine.uriToRelativePath('file:/workspace/project/src/main.kt', root), 'src/main.kt');
  assert.equal(engine.uriToRelativePath('file://localhost/workspace/project/src/main.kt', root), 'src/main.kt');
});

test('rejects traversal in the single-slash Java file URI form before normalization', () => {
  assert.throws(() => engine.uriToRelativePath('file:/workspace/project/src/%2e%2e/secret.kt', root), /unsafe workspace path/);
});

test('absolute paths outside the workspace and non-file URIs are rejected', () => {
  assert.throws(() => engine.uriToRelativePath('file:///workspace/project-other/a.js', root), /outside the active workspace/);
  assert.throws(() => engine.uriToRelativePath('https://example.com/a.js', root), /Only local workspace file URIs/);
  assert.throws(() => engine.uriToRelativePath('file://remote/workspace/project/a.js', root), /Only local workspace file URIs/);
});

test('URI query, fragment and malformed percent escapes are rejected', () => {
  assert.throws(() => engine.uriToRelativePath('file:///workspace/project/a.js?x=1', root), /Only local workspace file URIs/);
  assert.throws(() => engine.uriToRelativePath('file:///workspace/project/a.js#part', root), /Only local workspace file URIs/);
  assert.throws(() => engine.uriToRelativePath('file:///workspace/project/%ZZ.js', root), /invalid path encoding/);
});

test('encoded backslashes and path traversal are rejected', () => {
  assert.throws(() => engine.uriToRelativePath('file:///workspace/project/a%5Cb.js', root), /Backslashes are not allowed/);
  assert.throws(() => engine.uriToRelativePath('file:///workspace/project/a/%2E%2E/secret.js', root), /unsafe workspace path/);
});

test('changes map and documentChanges TextDocumentEdit are both normalized', () => {
  const plan = engine.normalizeWorkspaceEdit({
    changes: { [uri('src/a.js')]: [{ range: { start: { line: 0, character: 0 }, end: { line: 0, character: 1 } }, newText: 'A' }] },
    documentChanges: [{ textDocument: { uri: uri('src/b.js'), version: 4 }, edits: [{ range: { start: { line: 0, character: 0 }, end: { line: 0, character: 1 } }, newText: 'B' }] }]
  }, root);
  assert.equal(plan.length, 2);
  assert.deepEqual(Array.from(plan, x => x.path), ['src/a.js', 'src/b.js']);
  assert.equal(plan[0].version, null);
  assert.equal(plan[1].version, 4);
});

test('null document version is accepted and integer document version is retained', () => {
  const plan = engine.normalizeWorkspaceEdit({ documentChanges: [
    { textDocument: { uri: uri('src/a.js'), version: null }, edits: [{ range: { start: { line: 0, character: 0 }, end: { line: 0, character: 0 } }, newText: 'x' }] }
  ] }, root);
  assert.equal(plan[0].version, null);
});

test('duplicate document entries across changes and documentChanges are rejected', () => {
  assert.throws(() => engine.normalizeWorkspaceEdit({
    changes: { [uri('src/a.js')]: [{ range: { start: { line: 0, character: 0 }, end: { line: 0, character: 0 } }, newText: 'x' }] },
    documentChanges: [{ textDocument: { uri: uri('src/a.js'), version: null }, edits: [{ range: { start: { line: 0, character: 0 }, end: { line: 0, character: 0 } }, newText: 'y' }] }]
  }, root), /duplicate documents/);
});

test('single CreateFile is normalized with safe ignore semantics', () => {
  const op = engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'create', uri: uri('src/new.js'), options: { ignoreIfExists: true, overwrite: false } }] }, root);
  assert.equal(op.kind, 'create'); assert.equal(op.path, 'src/new.js'); assert.equal(op.ignoreIfExists, true);
  assert.throws(() => engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'create', uri: uri('src/new.js'), options: { overwrite: true } }] }, root), /overwrite is not supported safely/);
  assert.throws(() => engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'create', uri: uri('src/new.js'), options: { ignoreIfExists: 'yes' } }] }, root), /must be boolean/);
});

test('RenameFile rejects the identical path but permits a case-only rename on case-sensitive storage', () => {
  const root = '/workspace';
  assert.throws(() => engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'rename', oldUri: 'file:///workspace/Foo.txt', newUri: 'file:///workspace/Foo.txt' }] }, root), /must be different paths/);
  const result = engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'rename', oldUri: 'file:///workspace/Foo.txt', newUri: 'file:///workspace/foo.txt' }] }, root);
  assert.equal(result.from, 'Foo.txt');
  assert.equal(result.to, 'foo.txt');
});

test('single RenameFile validates both URIs and refuses overwrite', () => {
  const op = engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'rename', oldUri: uri('src/a.js'), newUri: uri('src/b.js'), options: { ignoreIfExists: true } }] }, root);
  assert.equal(op.kind, 'rename'); assert.equal(op.from, 'src/a.js'); assert.equal(op.to, 'src/b.js'); assert.equal(op.ignoreIfExists, true);
  assert.throws(() => engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'rename', oldUri: uri('a.js'), newUri: uri('b.js'), options: { overwrite: true } }] }, root), /overwrite is not supported safely/);
  assert.throws(() => engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'rename', oldUri: uri('a.js'), newUri: uri('a.js') }] }, root), /must be different paths/);
});

test('single DeleteFile normalizes recursive and ignoreIfNotExists options', () => {
  const op = engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'delete', uri: uri('src/old.js'), options: { recursive: true, ignoreIfNotExists: true } }] }, root);
  assert.equal(op.kind, 'delete'); assert.equal(op.path, 'src/old.js'); assert.equal(op.recursive, true); assert.equal(op.ignoreIfNotExists, true);
});

test('resource operations reject mixed text edits, multiple operations and unsafe URIs', () => {
  assert.throws(() => engine.normalizeWorkspaceResourceOperation({ changes: { [uri('src/a.js')]: [{ range: { start: { line: 0, character: 0 }, end: { line: 0, character: 0 } }, newText: 'x' }] }, documentChanges: [{ kind: 'create', uri: uri('src/new.js') }] }, root), /Text edits cannot be mixed/);
  assert.throws(() => engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'create', uri: uri('src/a.js') }, { kind: 'delete', uri: uri('src/b.js') }] }, root), /only one file resource operation/);
  assert.throws(() => engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'delete', uri: 'file:///outside/file.js' }] }, root), /outside the active workspace/);
  assert.throws(() => engine.normalizeWorkspaceResourceOperation({ documentChanges: [{ kind: 'copy', uri: uri('src/a.js') }] }, root), /Unsupported workspace resource operation/);
});

test('text-only normalization remains separate and returns null from the resource planner', () => {
  const textEdit = { documentChanges: [{ textDocument: { uri: uri('src/a.js'), version: null }, edits: [{ range: { start: { line: 0, character: 0 }, end: { line: 0, character: 0 } }, newText: 'x' }] }] };
  assert.equal(engine.normalizeWorkspaceResourceOperation(textEdit, root), null);
  assert.equal(engine.normalizeWorkspaceEdit(textEdit, root).length, 1);
  assert.throws(() => engine.normalizeWorkspaceEdit({ documentChanges: [{ kind: 'create', uri: uri('src/new.js') }] }, root), /resource operations/);
});

test('workspace edit size and malformed entries are bounded', () => {
  assert.throws(() => engine.normalizeWorkspaceEdit({ changes: { [uri('src/a.js')]: [] } }, root), /empty or invalid edit list/);
  assert.throws(() => engine.normalizeWorkspaceEdit({ changes: { [uri('src/a.js')]: [{ range: {}, newText: 'x' }] } }, root), /invalid text position/);
});

test('text edit ranges use UTF-16 offsets for astral Unicode characters', () => {
  const output = engine.applyTextEdits('x😀y', [{ range: { start: { line: 0, character: 1 }, end: { line: 0, character: 3 } }, newText: 'Z' }]);
  assert.equal(output, 'xZy');
});

test('text edits respect LF, CRLF and CR line endings', () => {
  const edit = [{ range: { start: { line: 1, character: 0 }, end: { line: 1, character: 3 } }, newText: 'two' }];
  assert.equal(engine.applyTextEdits('one\nTWO\n', edit), 'one\ntwo\n');
  assert.equal(engine.applyTextEdits('one\r\nTWO\r\n', edit), 'one\r\ntwo\r\n');
  assert.equal(engine.applyTextEdits('one\rTWO\r', edit), 'one\rtwo\r');
});

test('multiple non-overlapping text edits are applied from the end of the document', () => {
  const text = 'alpha\nbeta\ngamma';
  const output = engine.applyTextEdits(text, [
    { range: { start: { line: 2, character: 0 }, end: { line: 2, character: 5 } }, newText: 'GAMMA' },
    { range: { start: { line: 0, character: 0 }, end: { line: 0, character: 5 } }, newText: 'ALPHA' }
  ]);
  assert.equal(output, 'ALPHA\nbeta\nGAMMA');
});

test('overlapping and same-offset ambiguous edits are rejected', () => {
  assert.throws(() => engine.applyTextEdits('abcdef', [
    { range: { start: { line: 0, character: 1 }, end: { line: 0, character: 4 } }, newText: 'X' },
    { range: { start: { line: 0, character: 3 }, end: { line: 0, character: 5 } }, newText: 'Y' }
  ]), /overlapping or ambiguous/);
  assert.throws(() => engine.applyTextEdits('abc', [
    { range: { start: { line: 0, character: 1 }, end: { line: 0, character: 1 } }, newText: 'X' },
    { range: { start: { line: 0, character: 1 }, end: { line: 0, character: 1 } }, newText: 'Y' }
  ]), /overlapping or ambiguous/);
});

test('positions outside document or line bounds are rejected', () => {
  assert.throws(() => engine.applyTextEdits('a\nb', [{ range: { start: { line: 2, character: 0 }, end: { line: 2, character: 0 } }, newText: 'x' }]), /outside the document/);
  assert.throws(() => engine.applyTextEdits('abc', [{ range: { start: { line: 0, character: 4 }, end: { line: 0, character: 4 } }, newText: 'x' }]), /outside the line/);
});
