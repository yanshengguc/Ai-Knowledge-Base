const { chromium } = require('playwright');
const fs = require('fs');

const BASE = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5235';
const OUTPUT = process.env.PLAYWRIGHT_OUTPUT_DIR || 'work/bug-sweep-20261111-27-dev/implementation';
const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const resultBody = (data) => ({ code: 200, message: 'ok', data });
const history = (user, assistant) => [
  { role: 'user', content: user },
  { role: 'assistant', content: assistant },
];

async function enterChat(page) {
  await page.getByText('智能问答', { exact: true }).click();
  await page.waitForURL('**/chat');
}

async function installFixture(page, onHistory, requests) {
  await page.addInitScript(() => localStorage.setItem('akb_token', 'fixture-token'));
  await page.route('**/api/**', async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    requests.push({ method: request.method(), path });

    if (path.endsWith('/chat/history')) {
      return onHistory(route);
    }
    if (path.endsWith('/chat/clear')) {
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(resultBody(null)),
      });
    }
    return route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(resultBody([])),
    });
  });
}

(async () => {
  const browser = await chromium.launch({ headless: true, executablePath: CHROME });
  try {
    const page = await browser.newPage({ viewport: { width: 1440, height: 980 } });
    page.setDefaultTimeout(8000);
    const requests = [];
    let holdHistory = false;
    let releaseHistory;
    let announceHeldRequest;
    const historyGate = new Promise((resolve) => { releaseHistory = resolve; });
    const heldRequest = new Promise((resolve) => { announceHeldRequest = resolve; });

    await installFixture(page, async (route) => {
      if (holdHistory) {
        announceHeldRequest();
        await historyGate;
        return route.fulfill({
          status: 200,
          contentType: 'application/json',
          body: JSON.stringify(resultBody(history('OLD SNAPSHOT', 'OLD ANSWER'))),
        });
      }
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(resultBody(history('INITIAL HISTORY', 'INITIAL ANSWER'))),
      });
    }, requests);

    console.log('stale case: opening Chat');
    await page.goto(`${BASE}/knowledge`, { waitUntil: 'domcontentloaded' });
    await enterChat(page);
    await page.getByText('INITIAL HISTORY').waitFor();
    await page.getByText('知识图谱', { exact: true }).click();
    await page.waitForURL('**/graph');
    holdHistory = true;
    await enterChat(page);
    await heldRequest;
    console.log('stale case: clear succeeded while history GET is held');

    await page.getByRole('button', { name: /清空/ }).click();
    await page.getByRole('button', { name: /确定/ }).click();
    await page.getByText('INITIAL HISTORY').waitFor({ state: 'detached' });
    const oldHistoryResponse = page.waitForResponse((response) => {
      return new URL(response.url()).pathname.endsWith('/chat/history');
    });
    releaseHistory();
    const response = await oldHistoryResponse;
    const responseData = await response.json();
    const responseHadOldSnapshot = responseData.data.some((item) => item.content === 'OLD SNAPSHOT');
    if (!responseHadOldSnapshot) {
      throw new Error('Released history GET did not contain the frozen old snapshot');
    }
    await page.evaluate(() => new Promise((resolve) => requestAnimationFrame(resolve)));

    const staleResurrected = (await page.getByText('OLD SNAPSHOT').count()) > 0;
    await page.screenshot({ path: `${OUTPUT}/stale-after-clear.png`, fullPage: true });
    const firstRequests = requests.slice();
    await page.close();

    console.log('control case: normal history and empty re-entry');
    const control = await browser.newPage();
    control.setDefaultTimeout(8000);
    const controlRequests = [];
    let historyCount = 0;
    await installFixture(control, (route) => {
      historyCount += 1;
      const data = historyCount === 1 ? history('CONTROL HISTORY', 'CONTROL ANSWER') : [];
      return route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(resultBody(data)),
      });
    }, controlRequests);

    await control.goto(`${BASE}/knowledge`, { waitUntil: 'domcontentloaded' });
    await enterChat(control);
    await control.getByText('CONTROL HISTORY').waitFor();
    await control.getByRole('button', { name: /清空/ }).click();
    await control.getByRole('button', { name: /确定/ }).click();
    await control.getByText('CONTROL HISTORY').waitFor({ state: 'detached' });
    await control.getByText('知识图谱', { exact: true }).click();
    await control.waitForURL('**/graph');
    await enterChat(control);
    await control.waitForTimeout(250);

    const emptyHistoryOnReentry = (await control.getByText('CONTROL HISTORY').count()) === 0;
    await control.screenshot({ path: `${OUTPUT}/control-empty-reentry.png`, fullPage: true });
    const result = {
      staleResurrected,
      responseHadOldSnapshot,
      validHistoryDisplayed: true,
      emptyHistoryOnReentry,
      requests: { staleCase: firstRequests, controlCase: controlRequests },
      route: control.url(),
    };
    fs.writeFileSync(`${OUTPUT}/ui-regression.json`, `${JSON.stringify(result, null, 2)}\n`);
    console.log(JSON.stringify(result, null, 2));

    const pass = !staleResurrected && emptyHistoryOnReentry;
    if (process.argv.includes('--expect-red')) {
      process.exitCode = staleResurrected ? 0 : 1;
    } else {
      process.exitCode = pass ? 0 : 1;
    }
    await control.close();
  } finally {
    await browser.close();
  }
})().catch((error) => {
  console.error(error);
  process.exitCode = 2;
});
