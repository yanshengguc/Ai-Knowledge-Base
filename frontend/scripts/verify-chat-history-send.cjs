const { chromium } = require('playwright');
const fs = require('fs');

const BASE = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5239';
const OUTPUT = process.env.PLAYWRIGHT_OUTPUT_DIR || 'work/bug-sweep-20261111-30-dev/implementation';
const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const apiResult = (data) => ({ code: 200, message: 'ok', data });
const messages = (user, assistant) => [
  { role: 'user', content: user },
  { role: 'assistant', content: assistant },
];
const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
function withTimeout(promise, label, ms = 8000) {
  let timer;
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error('Timed out waiting for ' + label)), ms);
  });
  return Promise.race([promise, timeout]).finally(() => clearTimeout(timer));
}

async function enterChat(page) {
  await page.getByText('智能问答', { exact: true }).click();
  await page.waitForURL('**/chat');
}

async function staleSendCase(browser) {
  const page = await browser.newPage({ viewport: { width: 1440, height: 980 } });
  page.setDefaultTimeout(8000);
  const requests = [];
  let announceHeld;
  let releaseHistory;
  let markHistoryRouteSettled;
  let markStreamComplete;
  const held = new Promise((resolve) => { announceHeld = resolve; });
  const gate = new Promise((resolve) => { releaseHistory = resolve; });
  const historyRouteSettled = new Promise((resolve) => { markHistoryRouteSettled = resolve; });
  const streamComplete = new Promise((resolve) => { markStreamComplete = resolve; });
  const historyResponse = new Promise((resolve) => {
    page.on('response', async (response) => {
      if (!new URL(response.url()).pathname.endsWith('/chat/history')) return;
      resolve({ status: response.status(), body: await response.json() });
    });
  });
  const historyFailure = new Promise((resolve) => {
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
        announceHeld();
        await gate;
        try {
          await route.fulfill({
            status: 200,
            contentType: 'application/json',
            body: JSON.stringify(apiResult(messages('OLD HISTORY USER', 'OLD HISTORY ANSWER'))),
          });
        } catch (error) {
          requests.push({ routeFulfillError: String(error.message || error) });
        } finally {
          markHistoryRouteSettled();
        }
        return;
      }
      if (path.endsWith('/chat/runs')) {
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify(apiResult({ runId: 'fixture-send-run' })),
        });
      }
      if (path.endsWith('/chat/stream')) {
        await route.fulfill({
          status: 200,
          contentType: 'text/event-stream',
          body: 'event:token\ndata:SYNTHETIC STREAM ANSWER\n\nevent:refs\ndata:[]\n\n',
        });
        markStreamComplete();
        return;
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(apiResult([])),
      });
    });

    await page.goto(`${BASE}/knowledge`, { waitUntil: 'domcontentloaded' });
    await enterChat(page);
    await withTimeout(held, 'history GET held');
    await page.locator('.input-row textarea').fill('SENT USER MESSAGE');
    await page.getByRole('button', { name: /发送/ }).click();
    await withTimeout(streamComplete, 'synthetic SSE completion');
    await page.getByText('SENT USER MESSAGE').waitFor();
    await page.getByText('SYNTHETIC STREAM ANSWER').waitFor();
    await page.getByRole('button', { name: /发送/ }).waitFor();

    const afterSend = {
      sentUserVisible: await page.getByText('SENT USER MESSAGE').isVisible(),
      answerVisible: await page.getByText('SYNTHETIC STREAM ANSWER').isVisible(),
      sendControlRestored: await page.getByRole('button', { name: /发送/ }).isVisible(),
    };
    const failureOrTimeout = await Promise.race([
      historyFailure.then((failure) => ({ failure })),
      delay(900).then(() => null),
    ]);

    if (failureOrTimeout) {
      releaseHistory();
      await withTimeout(historyRouteSettled, 'aborted history route cleanup');
      await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(resolve)));
      await delay(150);
      const result = {
        requestFailure: failureOrTimeout.failure,
        oldHistoryResponse: null,
        oldSnapshotVisible: await page.getByText('OLD HISTORY USER').count() > 0,
        sentUserVisible: await page.getByText('SENT USER MESSAGE').count() > 0,
        streamAnswerVisible: await page.getByText('SYNTHETIC STREAM ANSWER').count() > 0,
        route: page.url(),
      };
      await page.screenshot({ path: `${OUTPUT}/send-kept-after-abort.png`, fullPage: true });
      return { afterSend, afterHistory: result, requests };
    }

    releaseHistory();
    const response = await withTimeout(historyResponse, 'released history response');
    await page.getByText('OLD HISTORY USER').waitFor();
    const result = {
      requestFailure: null,
      oldHistoryResponse: response,
      oldSnapshotVisible: await page.getByText('OLD HISTORY USER').isVisible(),
      sentUserVisible: await page.getByText('SENT USER MESSAGE').count() > 0,
      streamAnswerVisible: await page.getByText('SYNTHETIC STREAM ANSWER').count() > 0,
      route: page.url(),
    };
    await page.screenshot({ path: `${OUTPUT}/send-overwritten-by-history.png`, fullPage: true });
    return { afterSend, afterHistory: result, requests };
  } finally {
    releaseHistory();
    await page.close();
  }
}

async function normalHistoryControl(browser) {
  const page = await browser.newPage({ viewport: { width: 1440, height: 980 } });
  page.setDefaultTimeout(8000);
  const requests = [];
  try {
    await page.addInitScript(() => localStorage.setItem('akb_token', 'fixture-token'));
    await page.route('**/api/**', async (route) => {
      const request = route.request();
      const path = new URL(request.url()).pathname;
      requests.push({ method: request.method(), path });
      const data = path.endsWith('/chat/history')
        ? messages('CONTROL HISTORY USER', 'CONTROL HISTORY ANSWER')
        : [];
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(apiResult(data)),
      });
    });
    await page.goto(`${BASE}/knowledge`, { waitUntil: 'domcontentloaded' });
    await enterChat(page);
    await page.getByText('CONTROL HISTORY USER').waitFor();
    await page.getByText('CONTROL HISTORY ANSWER').waitFor();
    await page.screenshot({ path: `${OUTPUT}/normal-history-control.png`, fullPage: true });
    return {
      route: page.url(),
      userVisible: await page.getByText('CONTROL HISTORY USER').isVisible(),
      assistantVisible: await page.getByText('CONTROL HISTORY ANSWER').isVisible(),
      requests,
    };
  } finally {
    await page.close();
  }
}

(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: CHROME });
  try {
    const staleSend = await staleSendCase(browser);
    const normalHistory = await normalHistoryControl(browser);
    const receipts = { staleSend, normalHistory };
    fs.writeFileSync(`${OUTPUT}/receipts.json`, `${JSON.stringify(receipts, null, 2)}\n`);
    console.log(JSON.stringify(receipts, null, 2));

    const expectedRed = !staleSend.afterHistory.requestFailure
      && staleSend.afterHistory.oldHistoryResponse?.body?.data?.[0]?.content === 'OLD HISTORY USER'
      && staleSend.afterHistory.oldSnapshotVisible
      && !staleSend.afterHistory.sentUserVisible
      && !staleSend.afterHistory.streamAnswerVisible;
    const expectedGreen = staleSend.afterHistory.requestFailure?.includes('ERR_ABORTED')
      && staleSend.afterHistory.oldHistoryResponse === null
      && !staleSend.afterHistory.oldSnapshotVisible
      && staleSend.afterHistory.sentUserVisible
      && staleSend.afterHistory.streamAnswerVisible;
    const controlPass = normalHistory.userVisible && normalHistory.assistantVisible;
    const pass = controlPass && (process.argv.includes('--expect-red') ? expectedRed : expectedGreen);
    process.exitCode = pass ? 0 : 1;
    if (!pass) throw new Error('Observed UI state did not match the selected run mode');
  } finally {
    await browser.close();
  }
})().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
