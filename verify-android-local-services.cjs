const fs = require('fs');
const path = require('path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const activity = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const skills = read('app/src/main/java/com/codespace/android/AndroidLocalSkills.kt');
const mcp = read('app/src/main/java/com/codespace/android/AndroidLocalMcp.kt');
const db = read('app/src/main/java/com/codespace/android/AndroidLocalDatabase.kt');
const crawler = read('app/src/main/java/com/codespace/android/AndroidLocalWebCrawler.kt');
const net = read('app/src/main/java/com/codespace/android/AndroidNetworkGuard.kt');
const tools = read('codespace-core-3.18.4/src-js/08-tools.js');
const bridge = read('codespace-core-3.18.4/src-js/09-browser-bridge.js');
const checks = [
  ['native skill list/get/install/remove routes', ['/skills/list','/skills/get','/skills/install','/skills/remove'].every(x => activity.includes(`"${x}"`))],
  ['skill installation asks for native approval', skills.includes('fun install(') && activity.includes('requestLocalApproval("Install or replace local skill"')],
  ['skill extraction has traversal and archive bounds', skills.includes('entry.name.replace') && skills.includes("!raw.split('/').any") && skills.includes('20_000') && skills.includes('200L * 1024L * 1024L')],
  ['skills tool actions use the native adapter and expose user/project scope', tools.includes("name: 'install_skill'") && tools.includes('scope=user') && bridge.includes("bcall('/skills/install'" ) && bridge.includes("case 'load_skill'" )],
  ['MCP Streamable HTTP initialize and protocol fallback', mcp.includes('2025-03-26') && mcp.includes('2024-11-05') && mcp.includes('notifications/initialized')],
  ['MCP stdio starts exact executable without shell', mcp.includes('ProcessBuilder(listOf(executable.absolutePath) + args)') && !mcp.includes('ProcessBuilder("/system/bin/sh", "-c", executable')],
  ['MCP stdio executable stays under tools/bin', mcp.includes('.codespace-tools/bin') && mcp.includes('executable.path.startsWith')],
  ['MCP tool calls are checked against advertised tools and approved', activity.includes('MCP tool was not advertised by the connected server') && activity.includes('requestLocalApproval("Run MCP tool: $name"')],
  ['MCP credentials are memory-only', activity.includes('Credentials are held in memory only') && mcp.includes('@Volatile var token: String')],
  ['MCP Streamable HTTP parser handles multiline SSE and removes exited stdio servers', mcp.includes('dataLines.joinToString("\\n")') && mcp.includes('stdioServers.remove(id, server)')],
  ['MCP server and tool routes are registered', ['/mcp/connect','/mcp/connect-stdio','/mcp/tools/list','/mcp/tools/call','/mcp/disconnect'].every(x => activity.includes(`"${x}"`))],
  ['SQLite database file is app-private and path-confined', db.includes('.codespace-data') && db.includes('f.parentFile == base')],
  ['SQLite database has size and result bounds', db.includes('MAX_DATABASE_BYTES = 128L') && db.includes('db.setMaximumSize(maxBytes)') && db.includes('MAX_ROWS = 1000')],
  ['SQLite accepts one statement and restricts query kinds', db.includes('!sql.contains(\';\')') && db.includes('Unsupported SQL statement')],
  ['SQLite DML/DDL gets explicit approval', activity.includes('requestLocalApproval("Execute SQLite write statement"')],
  ['SQLite APIs are registered and exposed as tools', ['/database/list','/database/open','/database/query','/database/schema'].every(x => activity.includes(`"${x}"`)) && tools.includes('SQLITE_TOOLS') && bridge.includes("case 'sqlite_query'" )],
  ['crawler uses HTTPS and caps pages/depth/body/output', crawler.includes('https') && crawler.includes('MAX_PAGES_HARD = 20') && crawler.includes('MAX_BODY = 1_500_000') && crawler.includes('600_000')],
  ['crawler observes robots allow/disallow/crawl-delay', crawler.includes('robots.txt') && crawler.includes('RobotsRule') && crawler.includes('crawl-delay')],
  ['crawler supports cancellation and bounded route approval', crawler.includes('cancelled: () -> Boolean') && activity.includes('requestLocalApproval("Crawl public website"')],
  ['crawler route and assistant web_crawl tool are wired', activity.includes('"/web/crawl" ->') && bridge.includes("case 'web_crawl'") && bridge.includes('r.pageCount') && bridge.includes('r.startUrl')],
  ['native web crawl and task jobs avoid duplicate approval prompts', bridge.includes("const localNative = L.bridgeUrl === 'codespace-native://local'") && bridge.includes('nativeOwnsApproval') && activity.includes('requestLocalApproval("Crawl public website"')],
  ['task retry retains parameters and caps attempts', activity.includes('fun localTaskRetry') && activity.includes('previousAttempts < 3') && activity.includes('savedParams') && activity.includes('retryOf')],
  ['public network guard blocks reserved IPv4 and IPv6 ranges', net.includes('100 && b in 64..127') && net.includes('0xfe) == 0xfc') && net.includes('requirePublicHost')],
  ['MCP and crawler call shared network guard', mcp.includes('AndroidNetworkGuard.requirePublicHost') && crawler.includes('AndroidNetworkGuard.requirePublicHost')],
  ['native bridge executor uses a bounded queue with an 8-worker ceiling', activity.includes('ThreadPoolExecutor(\n        4, 8, 30L, TimeUnit.SECONDS') && activity.includes('ArrayBlockingQueue<Runnable>(64)')],
  ['native bridge overload returns a retryable 429 instead of blocking WebView', activity.includes('catch (_: RejectedExecutionException)') && activity.includes('put("status", 429)') && activity.includes('Native tool bridge is busy')]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`${checks.length - failed}/${checks.length} Android Local service checks passed`);
process.exitCode = failed ? 1 : 0;
