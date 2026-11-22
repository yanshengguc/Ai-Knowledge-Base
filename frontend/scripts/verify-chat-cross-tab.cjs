const { chromium } = require('playwright');
const fs = require('node:fs');
const path = require('node:path');

const BASE = process.env.LEARNING_SMOKE_BASE_URL || 'http://127.0.0.1:5241';
const OUT = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'work/bug-sweep-20261111-31-dev/ui');
const CHROME = 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const B_HAS_HISTORY = process.env.CHAT_B_HISTORY === '1';
const ok = data => ({ code: 200, message: 'ok', data });
async function waitFor(predicate, label, timeoutMs = 10000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    if (await predicate()) return;
    await new Promise(resolve => setTimeout(resolve, 25));
  }
  throw new Error(`Timed out: ${label}`);
}

async function api(route, calls) {
  const req = route.request(), pathname = new URL(req.url()).pathname;
  const authorization = req.headers().authorization || '';
  calls.push({ method: req.method(), path: pathname, authorization });
  if (pathname.endsWith('/chat/history')) {
    const items = authorization.includes('token-A')
      ? [{ role: 'user', content: 'ACCOUNT A HISTORY USER' }, { role: 'assistant', content: 'ACCOUNT A HISTORY ANSWER' }]
      : B_HAS_HISTORY ? [{ role: 'user', content: 'ACCOUNT B HISTORY USER' }, { role: 'assistant', content: 'ACCOUNT B HISTORY ANSWER' }] : [];
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(ok(items)) });
  }
  if (pathname.endsWith('/chat/clear')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(ok(null)) });
  if (pathname.endsWith('/user/login')) return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(ok('token-B')) });
  if (pathname.endsWith('/user/me')) {
    const username = authorization.includes('token-B') ? 'account-b' : 'account-a';
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(ok({ id: username === 'account-a' ? 1 : 2, username, admin: false })) });
  }
  return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(ok([])) });
}

(async () => {
  fs.mkdirSync(OUT, { recursive: true });
  const browser = await chromium.launch({ headless: true, executablePath: CHROME });
  const context = await browser.newContext({ viewport: { width: 1440, height: 980 } });
  try {
    const main = await context.newPage(), mainCalls = [];
    main.setDefaultTimeout(8000);
    await main.addInitScript(() => {
      localStorage.setItem('akb_token', 'token-A'); localStorage.setItem('akb_username', 'account-a');
      window.__storage = []; window.addEventListener('storage', event => window.__storage.push({ key: event.key, area: event.storageArea === localStorage ? 'local' : 'other' }));
    });
    await main.route('**/api/**', route => api(route, mainCalls));
    await main.goto(`${BASE}/knowledge`, { waitUntil: 'domcontentloaded' });
    await main.getByText('智能问答', { exact: true }).click(); await main.waitForURL('**/chat');
    await main.getByText('ACCOUNT A HISTORY ANSWER').waitFor();
    const chatInput = main.getByPlaceholder('输入问题,回车发送(Ctrl+Enter 换行)');
    await chatInput.fill('A private unsent draft');
    await main.getByRole('button', { name: '清空' }).click();
    await main.getByText('确定清空当前对话吗?').waitFor();

    const side = await context.newPage(), sideCalls = [];
    side.setDefaultTimeout(8000);
    await side.route('**/api/**', route => api(route, sideCalls));
    await side.goto(`${BASE}/knowledge`, { waitUntil: 'domcontentloaded' });
    await side.getByRole('button', { name: '账户菜单' }).click(); await side.getByText('退出登录', { exact: true }).click(); await side.waitForURL('**/login');
    await main.getByText('ACCOUNT A HISTORY ANSWER').waitFor({ state: 'detached' });
    await main.getByText('确定清空当前对话吗?').waitFor({ state: 'detached' });
    await side.getByPlaceholder('用户名').fill('account-b'); await side.getByPlaceholder('密码').fill('synthetic-password');
    await side.getByRole('button', { name: /^登\s*录$/ }).click(); await side.waitForURL('**/knowledge');
    await main.waitForFunction(() => localStorage.getItem('akb_token') === 'token-B');
    await waitFor(() => mainCalls.some(call => call.path.endsWith('/chat/history') && call.authorization === 'Bearer token-B'), 'Account B history request');
    const result = {
      mainRoute: main.url(), sideRoute: side.url(), mainToken: await main.evaluate(() => localStorage.getItem('akb_token')),
      mainMessagesAfterSwitch: await main.locator('.msg-content').allTextContents(),
      sideToken: await side.evaluate(() => localStorage.getItem('akb_token')),
      oldClearRequests: mainCalls.filter(call => call.path.endsWith('/chat/clear')),
      mainInputAfterSwitch: await chatInput.inputValue(), bHasHistory: B_HAS_HISTORY,
      mainHistoryCalls: mainCalls.filter(call => call.path.endsWith('/chat/history')),
      storageEvents: await main.evaluate(() => window.__storage), sideRequests: sideCalls,
    };
    if (result.mainMessagesAfterSwitch.some(text => text.includes('ACCOUNT A'))) throw new Error('Account A chat content remained visible after cross-tab switch');
    if (result.mainHistoryCalls.filter(call => call.authorization === 'Bearer token-B').length < 1) throw new Error('Main tab did not reload history as Account B');
    if (B_HAS_HISTORY) {
      await main.getByText('ACCOUNT B HISTORY ANSWER').waitFor();
      if (!result.mainMessagesAfterSwitch.some(text => text.includes('ACCOUNT B HISTORY ANSWER'))) throw new Error('Account B history was not rendered');
    } else if (result.mainMessagesAfterSwitch.length !== 0) throw new Error('Synthetic Account B history should remain empty');
    if (result.mainInputAfterSwitch !== '') throw new Error('Account A unsent input remained visible after switch');
    if (result.oldClearRequests.length !== 0) throw new Error('Account A clear confirmation must not issue a request after the account switch');
    await main.screenshot({ path: path.join(OUT, B_HAS_HISTORY ? 'main-tab-B-history.png' : 'main-tab-empty-after-B.png'), fullPage: true });
    await side.screenshot({ path: path.join(OUT, 'side-tab-logged-in-B.png'), fullPage: true });
    fs.writeFileSync(path.join(OUT, 'receipts.json'), `${JSON.stringify(result, null, 2)}\n`);
    console.log(JSON.stringify(result, null, 2));
  } finally { await context.close(); await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
