// Real route/account controls; every business API is synthetic and every non-loopback request is blocked.
const { chromium } = require('playwright');
const fs = require('node:fs/promises'), path = require('node:path');
const base = process.env.LEARNING_SMOKE_BASE_URL || process.env.DETAIL_BASE_URL || 'http://127.0.0.1:5271';
if (!/^http:\/\/127\.0\.0\.1:\d+$/.test(base))
    throw Error('Loopback only');
const out = process.env.PLAYWRIGHT_OUTPUT_DIR || process.env.DETAIL_OUTPUT_DIR || path.resolve('frontend/node_modules/.cache/knowledge-detail-lifecycle-browser');
const ok = data => ({ code: 200, data, message: 'success' });
const sleep = ms => new Promise(r => setTimeout(r, ms));
async function until(fn) { for (let i = 0; i < 400; i++) {
    if (fn())
        return;
    await sleep(20);
} throw Error('fixture request timeout'); }
async function run(browser, name) {
    const c = await browser.newContext({ serviceWorkers: 'block' }), s = { name, requests: [], aborts: [], external: [], unknown: [], errors: [], checks: [], held: [] };
    let plan = null;
    await c.addInitScript(() => { if (!sessionStorage.fixtureStarted) {
        localStorage.setItem('akb_token', 'detail-A');
        sessionStorage.fixtureStarted = '1';
    } localStorage.setItem('akb_lang', 'zh'); window.messages = []; const seen = new WeakSet(); new MutationObserver(() => document.querySelectorAll('.el-message').forEach(n => { if (!seen.has(n)) {
        seen.add(n);
        window.messages.push(n.textContent);
    } })).observe(document, { subtree: true, childList: true }); });
    await c.route('**/*', async (r) => {
        const q = r.request(), u = new URL(q.url());
        if (u.origin !== base) {
            s.external.push(u.href);
            return r.abort();
        }
        if (!u.pathname.startsWith('/api/'))
            return r.continue();
        const key = q.method() + ' ' + u.pathname, call = { key, authorization: q.headers().authorization || null };
        s.requests.push(call);
        let data;
        if (key === 'GET /api/user/me')
            data = { id: 1, username: 'Synthetic', admin: false };
        else if (key === 'POST /api/user/login')
            data = 'detail-B';
        else if (key === 'GET /api/knowledge/categories')
            data = [];
        else if (key === 'GET /api/knowledge/page')
            data = { list: [{ id: 1, title: 'Synthetic detail', category: 'fixture' }], total: 1 };
        else if (/^GET \/api\/knowledge\/\d+$/.test(key))
            data = { id: Number(u.pathname.split('/').pop()), title: 'Synthetic detail', content: '# Body' };
        else if (/^GET \/api\/file\/list\/\d+$/.test(key))
            data = [];
        else if (key === 'GET /api/graph')
            data = { nodes: [], edges: [] };
        else {
            s.unknown.push(key);
            return r.abort();
        }
        let wire = ok(data);
        if (plan && plan.key === key) {
            const p = plan;
            plan = null;
            p.request = q;
            await p.promise;
            if (p.wire)
                wire = p.wire;
        }
        try {
            await r.fulfill({ contentType: 'application/json', body: JSON.stringify(wire) });
        }
        catch (e) {
            if (!q.failure())
                s.errors.push(e.message);
        }
    });
    const p = await c.newPage();
    p.on('requestfailed', q => s.aborts.push({ key: q.method() + ' ' + new URL(q.url()).pathname, error: q.failure()?.errorText }));
    p.on('pageerror', e => s.errors.push(e.message));
    const hold = (key, wire) => { let release; const promise = new Promise(r => release = r); const h = { key, wire, promise, release }; plan = h; s.held.push(h); return h; };
    const enter = async () => { await p.goto(base + '/knowledge'); await p.locator('.card-main').first().click(); await p.locator('.detail-header').waitFor(); };
    const leave = async () => { await p.locator('.aside').getByRole('menuitem', { name: '知识库', exact: true }).click(); await p.waitForURL(base + '/knowledge'); };
    const check = (label, pass) => s.checks.push({ label, pass });
    try {
        // Session boundary, followed by a valid account B login and detail return.
        if (name === 'logout-switch') {
            await enter();
            await p.getByRole('button', { name: '账户菜单', exact: true }).hover();
            await p.getByRole('menuitem', { name: '退出登录', exact: true }).click();
            await p.waitForURL(base + '/login');
            await sleep(200);
            check('logout emits no anonymous knowledge or file-list GET', !s.requests.some(x => /^GET \/api\/(knowledge\/\d+|file\/list\/\d+)$/.test(x.key) && !x.authorization));
            await p.locator('input').nth(0).fill('fixture-B');
            await p.locator('input[type=password]').fill('synthetic-password');
            await p.locator('.auth-btn').click();
            await p.waitForURL(base + '/knowledge');
            await p.locator('.card-main').first().click();
            await p.locator('.detail-header').waitFor();
            check('real B login can return to detail', s.requests.some(x => x.key === 'GET /api/knowledge/1' && x.authorization === 'Bearer detail-B'));
            // Control: current errors must remain visible and a retry must work.
        }
        else if (name === 'detail-current-error') {
            await p.goto(base + '/knowledge');
            const h = hold('GET /api/knowledge/1', { code: 503, message: 'CURRENT_DETAIL_ERROR', data: null });
            await p.locator('.card-main').first().click();
            await until(() => h.request);
            h.release();
            await p.locator('.detail-error').waitFor();
            await sleep(100);
            check('current detail error remains visible', (await p.evaluate(() => window.messages)).includes('CURRENT_DETAIL_ERROR'));
            await p.locator('.detail-error').getByRole('button', { name: '重试', exact: true }).click();
            await p.locator('.detail-header').waitFor();
            check('current retry restores detail', true);
        }
        else {
            // Hold an exact GET until departure or a route-id replacement.
            await p.goto(base + '/knowledge');
            const file = name.startsWith('file'), h = hold(file ? 'GET /api/file/list/1' : 'GET /api/knowledge/1', { code: 503, message: 'STALE_' + name, data: null });
            await p.locator('.card-main').first().click();
            await until(() => h.request);
            if (name === 'file-current-error') {
                h.release();
                await p.waitForFunction(() => window.messages.includes('STALE_file-current-error'));
                await sleep(150);
                check('current file error remains visible', (await p.evaluate(() => window.messages)).includes('STALE_' + name));
            }
            else {
                if (name.includes('superseded')) {
                    await p.evaluate(() => { history.pushState({}, '', '/knowledge/2'); dispatchEvent(new PopStateEvent('popstate')); });
                    await p.waitForURL(base + '/knowledge/2');
                    await p.locator('.detail-header').waitFor();
                }
                else
                    await leave();
                await sleep(150);
                check('departed GET canceled before reply', s.aborts.some(x => x.key === h.key && x.error === 'net::ERR_ABORTED'));
                h.release();
                await sleep(300);
                check('departed error silent', !(await p.evaluate(() => window.messages)).some(x => x.includes('STALE_' + name)));
            }
        }
        s.messages = await p.evaluate(() => window.messages);
        await p.screenshot({ path: path.join(out, name + '.png'), fullPage: true });
    }
    catch (e) {
        s.error = e.message;
        s.checks.push({ label: 'scenario finished', pass: false });
    }
    finally {
        s.held.forEach(h => h.release());
        await c.close();
    }
    s.held = s.held.map(h => ({ key: h.key, captured: !!h.request }));
    return s;
}
async function main() {
    await fs.mkdir(out, { recursive: true });
    const browser = await chromium.launch({
        headless: true,
        executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH || 'C:/Program Files/Google/Chrome/Application/chrome.exe',
    });
    const results = [];
    try {
        const scenarios = [
            'logout-switch',
            'detail-left-error',
            'file-left-error',
            'detail-superseded-error',
            'file-superseded-error',
            'detail-current-error',
            'file-current-error',
        ];
        for (const name of scenarios) {
            const result = await run(browser, name);
            results.push(result);
            console.log(name, JSON.stringify(result.checks), result.error || '');
        }
    } finally {
        await browser.close();
        await fs.writeFile(path.join(out, 'results.json'), JSON.stringify({
            base, results, browserClosed: !browser.isConnected(),
        }, null, 2));
    }
    if (results.some(result => result.checks.some(check => !check.pass)
        || result.external.length || result.unknown.length || result.errors.length)) {
        process.exitCode = 1;
    }
}
main().catch(error => {
    console.error(error);
    process.exitCode = 1;
});

