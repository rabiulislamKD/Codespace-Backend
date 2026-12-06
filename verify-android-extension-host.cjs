'use strict';
const fs=require('node:fs');const path=require('node:path');const assert=require('node:assert/strict');
const root=__dirname;const source=fs.readFileSync(path.join(root,'codespace-core-3.18.4/src-js/24-vscode-marketplace.js'),'utf8');
const bundle=fs.readFileSync(path.join(root,'app/src/main/assets/codespace-web/js/app.js'),'utf8');
const checks=[
  ['Web Extension Host exposes workspace.fs',/const workspace=\{workspaceFolders:\[\],fs,/],
  ['readFile is bridged to native workspace API',/m==='readFile'[\s\S]*?bcall\('\/fs\/read'/],
  ['writeFile requires native approval',/m==='writeFile'[\s\S]*?bApproved\('\/fs\/write'/],
  ['directory listing is bridged',/m==='readDirectory'[\s\S]*?bcall\('\/fs\/list'/],
  ['createDirectory requires approval',/m==='createDirectory'[\s\S]*?bApproved\('\/fs\/mkdir'/],
  ['delete requires approval',/m==='delete'[\s\S]*?bApproved\('\/fs\/delete'/],
  ['rename requires approval',/m==='rename'[\s\S]*?bApproved\('\/fs\/rename'/],
  ['workspace path rejects traversal',/parts\.some\(part=>part==='\.'\|\|part==='\.\.'/],
  ['host RPC requests have timeout',/Extension host request timed out/],
  ['main thread handles host requests',/data\.type === 'hostRequest'[\s\S]*?vscodeHandleWebHostRequest/],
  ['worker receives RPC responses',/d\.type==='hostResponse'/],
  ['generated Android bundle contains the same API',/workspaceFolders:\[\],fs[\s\S]*?vscodeHandleWebHostRequest/],
  ['TreeDataProvider registration is exposed',/registerTreeDataProvider:\(id,provider\)=>/],
  ['TreeDataProvider refresh events are observed',/onDidChangeTreeData&&provider\.onDidChangeTreeData/],
  ['Tree view data is sent to the editor UI',/send\('treeData'/],
  ['Tree item commands execute through extension commands',/item\.command\.command\)vscodeRunCommand/]
];
let passed=0;for(const [name,re] of checks){assert.match(name.includes('generated')?bundle:source,re,name);passed++;console.log('PASS',name)}
console.log(`${passed}/${checks.length} Android extension-host checks passed`);
