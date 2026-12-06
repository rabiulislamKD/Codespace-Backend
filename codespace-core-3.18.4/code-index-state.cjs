'use strict';

// Keep the index publication decision pure so race scenarios can be tested without
// starting the full HTTP bridge or touching a user's workspace.
function assessCodeIndexBuild({ buildChangeVersion, currentChangeVersion, builtRoot, currentRoot }) {
  const changedDuringBuild = Number(currentChangeVersion || 0) !== Number(buildChangeVersion || 0);
  const rootChangedDuringBuild = !currentRoot || currentRoot !== builtRoot;
  const stale = changedDuringBuild || rootChangedDuringBuild;
  return {
    changedDuringBuild,
    rootChangedDuringBuild,
    stale,
    staleReason: stale ? 'workspace changed during index build' : ''
  };
}

module.exports = { assessCodeIndexBuild };
