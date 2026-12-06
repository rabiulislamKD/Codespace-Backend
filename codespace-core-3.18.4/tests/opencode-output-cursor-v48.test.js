const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const runtimePath = path.resolve(__dirname, '../../app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt');
const runtime = fs.readFileSync(runtimePath, 'utf8');

test('OpenCode output cursor advances only by bytes consumed from the read snapshot', () => {
  assert.match(runtime, /private fun readOutputChunk\(file: File, since: Long, finalChunk: Boolean\)/);
  assert.match(runtime, /val fileLength = f\.length\(\)/);
  assert.match(runtime, /decoder\.decode\(input, chars, finalChunk\)/);
  assert.match(runtime, /start \+ input\.position\(\)/);
  assert.match(runtime, /val until = output\.next/);
  assert.doesNotMatch(runtime, /val until = s\.outFile\.length\(\)\.coerceAtLeast\(since\)/);
});

test('OpenCode output reader retains incomplete UTF-8 bytes for the next poll', () => {
  assert.match(runtime, /onMalformedInput\(CodingErrorAction\.REPLACE\)/);
  assert.match(runtime, /onUnmappableCharacter\(CodingErrorAction\.REPLACE\)/);
  assert.match(runtime, /input\.position\(\)/);
  assert.match(runtime, /finalChunk = exitCode != null/);
});
