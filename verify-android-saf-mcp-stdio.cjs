const fs = require('fs');
const path = require('path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const mcp = read('app/src/main/java/com/codespace/android/AndroidLocalMcp.kt');
const saf = read('app/src/main/java/com/codespace/android/AndroidSafExecutionWorkspace.kt');
const tools = read('app/src/main/assets/codespace-web/js/08-tools.js');
const gradle = read('app/build.gradle');
const checks = [
  ['SAF workspace is imported before stdio process launch', /if \(saf\) prepareExecutionWorkspace\(\)/.test(main)],
  ['SAF stdio accepts only executable shell launcher extensions', /ext in setOf\("sh", "run", "command"\)/.test(main)],
  ['stdio process still launches exact executable without a shell', mcp.includes('ProcessBuilder(listOf(executable.absolutePath) + args)')],
  ['stdio executable remains confined to .codespace-tools/bin', mcp.includes('.codespace-tools/bin') && mcp.includes('executable.path.startsWith(binRoot.path + File.separator)')],
  ['SAF mirror remains owned while a stdio session is active', main.includes('require(safMcpWorkspaceBindings.isEmpty())') && main.includes('still owns its original workspace mirror')],
  ['SAF stdio imports selected workspace before each approved tool call', /val imported = AndroidSafExecutionWorkspace\.syncIn\(this, safBinding!!\.first, safBinding!!\.second\)/.test(main)],
  ['SAF stdio exports tool changes before reporting success', /val sync = AndroidSafExecutionWorkspace\.syncOut\(this, safBinding!!\.first, safBinding!!\.second\)[\s\S]*?MCP tool ran for session \$id in the private mirror/.test(main)],
  ['SAF stdio final export runs after explicit disconnect', /private fun localMcpDisconnect[\s\S]*?AndroidLocalMcp\.disconnect\(id\)[\s\S]*?AndroidSafExecutionWorkspace\.syncOut\(this, safBinding\.first, safBinding\.second\)/.test(main)],
  ['SAF stdio final export runs when process exits', mcp.includes('server.onExit?.invoke()') && main.includes('AndroidSafExecutionWorkspace.syncOut(this, safBinding.first, safBinding.second)')],
  ['MCP process is pinned to its original SAF tree and identity', main.includes('safMcpWorkspaceBindings[id] = safBinding') && main.includes('workspaceIdentity() == safBinding.second')],
  ['workspace mismatch is rejected before querying the stdio server', /val safBinding = safMcpWorkspaceBindings\[id\][\s\S]*?Switch back to its original folder[\s\S]*?AndroidLocalMcp\.listTools\(id\)/.test(main)],
  ['failed startup and disconnect expose session ID for export retry', main.includes('call mcp_disconnect with session ID $id to retry export') && main.includes('retry mcp_disconnect with session ID $id')],
  ['stdio stdout failure terminates direct child before final export', mcp.includes('val processStopped = stopStdioProcess(process)') && mcp.includes('process.destroyForcibly()')],
  ['explicit disconnect retries a failed final export', mcp.includes('An explicit disconnect retries a prior failed final export') && mcp.includes('put("finalExportPending", stdio.finalExportPending)')],
  ['SAF disconnect refuses success while process remains alive or export is pending', main.includes('could not be stopped safely') && main.includes('finalExportPending')],
  ['workspace execution remains blocked until pinned SAF MCP session is exported', main.includes('require(safMcpWorkspaceBindings.isEmpty())')],
  ['failed process-exit export retains a retryable disconnected session', mcp.includes('if (processStopped && !server.finalExportPending) stdioServers.remove(id, server)') && mcp.includes('finalExportPending = !exportOk')],
  ['SAF sync-out rejects files changed during snapshot read', saf.includes('Execution output changed during SAF synchronization') && saf.includes('afterReadHash == newHash')],
  ['process remains explicitly app-UID and not sandboxed in tool description', tools.includes('not an OS sandbox') && tools.includes('deletions are not propagated automatically')],
  ['SAF launch requires explicit native approval', main.includes('requestLocalApproval("Start local MCP stdio server"')],
  ['MCP tool execution still requires approval', main.includes('requestLocalApproval("Run MCP tool: $name"')],
  ['SAF sync conflicts fail closed and preserve mirror changes', main.includes('SAF export failed. Mirror changes were preserved') && main.includes('retry mcp_disconnect with session ID $id')],
  ['activity shutdown attempts final SAF MCP export only after process exit', main.includes('val pendingSafMcpExports = safMcpWorkspaceBindings.toMap()') && main.includes('if (!AndroidLocalMcp.isStdioAlive(id))') && main.includes('AndroidSafExecutionWorkspace.syncOut(this, binding.first, binding.second)')],
  ['release metadata is v51.25', /versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle)],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`${checks.length - failed}/${checks.length} SAF MCP stdio checks passed`);
process.exitCode = failed ? 1 : 0;
