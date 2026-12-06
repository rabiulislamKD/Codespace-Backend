const { chromium } = require('playwright');
const path = require('path');
exports.launch = async (vp = { width: 412, height: 860 }, opts = {}) => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: vp, hasTouch: !!opts.touch, isMobile: !!opts.touch });
  const page = await ctx.newPage();
  const errors = []; page.on('pageerror', e => errors.push(e.message));
  await page.addInitScript(() => {
    window.__native = { bounds: [], closes: 0, navs: [], clears: 0 };
    window.CodeSpaceNative = {
      setBrowserBounds: (x, y, w, h, v) => window.__native.bounds.push({ x, y, w, h, v }),
      browserClose: () => { window.__native.closes++; },
      browserNavigate: u => window.__native.navs.push(u), browserBack() {}, browserForward() {}, browserReload() {}, browserClear() { window.__native.clears++; },
      attachBrowserSelection() {}
    };
  });
  await page.goto('file://' + path.join(require('os').tmpdir(), 'codespace-ui-test-site/index.html'));
  await page.waitForTimeout(1200);
  const enter = await page.$('#codespaceEnter'); if (enter && await enter.isVisible()) await enter.click();
  await page.waitForTimeout(500);
  return { browser, page, errors };
};
