const { chromium } = require('playwright');
const fs = require('fs');

const BASE = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5237';
const OUTPUT = process.env.PLAYWRIGHT_OUTPUT_DIR || 'work/bug-sweep-20261111-28-dev/implementation';
const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const bodyFor = (status) => ({
  code: status,
  message: `synthetic history ${status}`,
  data: null,
});

async function enterChat(page) {
  await page.getByText('智能问答', { exact: true }).click();
  await page.waitForURL('**/chat');
}

async function runCase(browser, status, departed) {
  const page = await browser.newPage({ viewport: { width: 1440, height: 980 } });
  page.setDefaultTimeout(8000);
  const requests = [];
  let announceHistory;
  let releaseHeldRequest;
  let markRouteSettled;
  const historyHeld = new Promise((resolve) => { announceHistory = resolve; });
  const heldGate = new Promise((resolve) => { releaseHeldRequest = resolve; });
  const routeSettled = new Promise((resolve) => { markRouteSettled = resolve; });
  const responsePromise = new Promise((resolve) => {
    page.on('response', async (response) => {
      if (!new URL(response.url()).pathname.endsWith('/chat/history')) return;
      let body = null;
      try {
        body = await response.json();
      } catch {
        // Preserve a null body for aborted or non-JSON responses.
      }
      resolve({ status: response.status(), body });
    });
  });
  const failurePromise = new Promise((resolve) => {
    page.on('requestfailed', (request) => {
      if (new URL(request.url()).pathname.endsWith('/chat/history')) {
        resolve(request.failure()?.errorText || 'request failed');
      }
    });
  });

  try {
    await page.addInitScript(() => localStorage.setItem('akb_token', 'fixture-token'));
    await page.route('**/api/**', async (route) => {
      const request = route.request();
      const path = new URL(request.url()).pathname;
      requests.push({ method: request.method(), path });
      if (path.endsWith('/chat/history')) {
        announceHistory();
        if (departed) await heldGate;
        try {
          await route.fulfill({
            status,
            contentType: 'application/json',
            body: JSON.stringify(bodyFor(status)),
          });
        } catch (error) {
          // On the candidate, the browser has already aborted this route.
          requests.push({ routeFulfillError: String(error.message || error) });
        } finally {
          markRouteSettled();
        }
        return;
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ code: 200, message: 'ok', data: [] }),
      });
    });

    await page.goto(`${BASE}/knowledge`, { waitUntil: 'domcontentloaded' });
    await enterChat(page);
    await historyHeld;

    if (departed) {
      await page.getByText('知识图谱', { exact: true }).click();
      await page.waitForURL('**/graph');
      const failureOrTimeout = await Promise.race([
        failurePromise.then((failure) => ({ failure })),
        delay(1200).then(() => null),
      ]);

      if (failureOrTimeout) {
        releaseHeldRequest();
        await routeSettled;
        await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(resolve)));
        await delay(200);
        const result = {
          status,
          departed,
          requestFailure: failureOrTimeout.failure,
          response: null,
          routeAfterRequest: page.url(),
          tokenAfterRequest: await page.evaluate(() => localStorage.getItem('akb_token')),
          visibleToast: await page.locator('.el-message__content').allTextContents(),
          requests,
        };
        await page.screenshot({ path: `${OUTPUT}/graph-${status}.png`, fullPage: true });
        return result;
      }

      releaseHeldRequest();
    }

    const response = await responsePromise;
    const toast = status === 401 ? '登录已过期,请重新登录' : `synthetic history ${status}`;
    await page.locator('.el-message__content').filter({ hasText: toast }).waitFor();
    if (status === 401) await page.waitForURL('**/login');
    if (departed) await routeSettled;
    await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(resolve)));

    const result = {
      status,
      departed,
      requestFailure: null,
      response,
      routeAfterRequest: page.url(),
      tokenAfterRequest: await page.evaluate(() => localStorage.getItem('akb_token')),
      visibleToast: await page.locator('.el-message__content').allTextContents(),
      requests,
    };
    await page.screenshot({ path: `${OUTPUT}/${departed ? 'graph' : 'chat'}-${status}.png`, fullPage: true });
    return result;
  } finally {
    if (departed) releaseHeldRequest();
    await page.close();
  }
}

function isExpectedRed(results) {
  return results.every((result) => {
    const expectedToast = result.status === 401
      ? '登录已过期,请重新登录'
      : `synthetic history ${result.status}`;
    return result.response?.status === result.status
      && result.visibleToast.some((text) => text.includes(expectedToast))
      && (result.status !== 401
        || (result.routeAfterRequest.endsWith('/login') && result.tokenAfterRequest === null));
  });
}

function isExpectedGreen(results) {
  const departed = results.filter((result) => result.departed);
  const current = results.filter((result) => !result.departed);
  const cancellationsAreClean = departed.every((result) => {
    return result.requestFailure?.includes('ERR_ABORTED')
      && result.response === null
      && result.routeAfterRequest.endsWith('/graph')
      && result.tokenAfterRequest === 'fixture-token'
      && result.visibleToast.length === 0;
  });
  const currentErrorsStillWork = current.every((result) => {
    const expectedToast = result.status === 401
      ? '登录已过期,请重新登录'
      : `synthetic history ${result.status}`;
    return result.response?.status === result.status
      && result.visibleToast.some((text) => text.includes(expectedToast))
      && (result.status !== 401
        || (result.routeAfterRequest.endsWith('/login') && result.tokenAfterRequest === null));
  });
  return cancellationsAreClean && currentErrorsStillWork;
}

(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: CHROME });
  try {
    const results = [];
    for (const departed of [true, false]) {
      for (const status of [503, 401]) {
        console.log(`running ${departed ? 'departed' : 'current'} Chat HTTP ${status}`);
        results.push(await runCase(browser, status, departed));
      }
    }

    fs.writeFileSync(`${OUTPUT}/receipts.json`, `${JSON.stringify(results, null, 2)}\n`);
    console.log(JSON.stringify(results.map((result) => ({
      status: result.status,
      departed: result.departed,
      requestFailure: result.requestFailure,
      response: result.response,
      route: result.routeAfterRequest,
      token: result.tokenAfterRequest,
      toast: result.visibleToast,
    })), null, 2));

    const pass = process.argv.includes('--expect-red')
      ? isExpectedRed(results)
      : isExpectedGreen(results);
    process.exitCode = pass ? 0 : 1;
    if (!pass) throw new Error('Observed behavior did not match this run mode');
  } finally {
    await browser.close();
  }
})().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
