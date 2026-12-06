Headless-browser checks for the persistent chat workspace (needs Playwright + Chromium).

    node tests/ui-workspace/build-test-site.cjs && node tests/ui-workspace/suite.js

Runs 34 checks at phone, desktop and tablet sizes against the real index.html/CSS/modules with a stubbed bridge and native browser. Screenshots go to the OS temp dir.
