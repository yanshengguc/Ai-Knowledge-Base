#!/usr/bin/env node
// Real Vue rendering; shared browser fixtures intercept every API call.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const path = require('node:path')
const { chromium } = require('playwright')
const { fixture } = require('./verify-learning-review-next.cjs')

const source = (chunkId, content, fileName) => ({ fileId: 101, chunkId, chunkIndex: 0, content, fileName, hash: 'fixture' })
const patch = id => ({
  criteriaState: 'available',
  criteria: [
    { chunkId: id, point: '核对身份与归属的区别', quote: '身份验证不等于资源授权。' },
    { chunkId: id + 10, point: '核对资源归属的依据', quote: '授权需要核对当前用户与资源归属。' },
  ],
  sources: [
    // Deliberately reverse source order to catch wrong source lookup by position.
    source(id + 10, '先找到资源。\n授权需要核对当前用户与资源归属。\n最后决定能否读取。', '授权资料.md'),
    source(id, `身份说明${id}。\n身份验证不等于资源授权。\n<b>这里是原文文本</b>`, '身份资料.md'),
  ],
})

async function main() {
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH })
  try {
    const normal = await fixture(browser, { recordPatch: patch, prepareAnswer: false })
    const { page, state } = normal
    assert.equal(await page.locator('.criteria-context').count(), 0, 'context must remain hidden before explanation is opened')
    await page.getByRole('button', { name: '查看本题解释', exact: true }).click()
    const contexts = page.locator('.criteria-context')
    await contexts.first().waitFor()
    assert.equal(await contexts.count(), 2)
    assert.equal(await contexts.first().getAttribute('open'), null, 'context is collapsed initially')
    const readsBefore = [...state.reads]
    await contexts.first().locator('summary').click()
    assert.equal(await contexts.first().locator('.criteria-context-content').innerText(), '身份说明501。\n身份验证不等于资源授权。\n<b>这里是原文文本</b>')
    assert.equal(await contexts.first().locator('.criteria-context-file').innerText(), '身份资料.md')
    assert.equal(await contexts.first().locator('b').count(), 0, 'source is rendered as plain text')
    await contexts.nth(1).locator('summary').click()
    assert.equal(await contexts.nth(1).locator('.criteria-context-content').innerText(), '先找到资源。\n授权需要核对当前用户与资源归属。\n最后决定能否读取。')
    assert.deepEqual(state.reads, readsBefore, 'expanding context does not request a new source or model answer')
    await page.setViewportSize({ width: 375, height: 850 })
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth), true, 'mobile page has no horizontal overflow')
    const output = path.resolve(process.env.PLAYWRIGHT_OUTPUT_DIR || 'frontend/node_modules/.cache/output/playwright')
    await fs.mkdir(output, { recursive: true })
    await page.screenshot({ path: path.join(output, 'learning-criteria-context-mobile.png'), fullPage: true })
    await page.getByRole('button', { name: '收起本题解释', exact: true }).click()
    assert.equal(await contexts.count(), 0)
    await page.getByRole('button', { name: '查看本题解释', exact: true }).click()
    assert.equal(await contexts.first().getAttribute('open'), null, 'reopening explanation collapses context')
    await page.locator('.review-list-item').nth(1).click()
    await page.getByRole('button', { name: '查看本题解释', exact: true }).click()
    await contexts.first().waitFor()
    assert.equal(await contexts.first().getAttribute('open'), null, 'switching questions does not carry open context')
    await contexts.first().locator('summary').click()
    assert.equal(await contexts.first().locator('.criteria-context-content').innerText(), '身份说明502。\n身份验证不等于资源授权。\n<b>这里是原文文本</b>')
    assert.deepEqual(state.unexpected, [])
    await normal.context.close()
    console.log('PASS source context: reveal gating, chunk mapping, exact snapshot text, no extra requests, reset, 375px layout')

    for (const mode of ['unmatched', 'legacy']) {
      const fixtureOptions = { prepareAnswer: false, recordPatch: id => {
        const record = patch(id)
        if (mode === 'unmatched') record.criteria[0].chunkId = 9999
        else record.criteriaState = 'legacy'
        return record
      } }
      const { page, context, state } = await fixture(browser, fixtureOptions)
      await page.getByRole('button', { name: '查看本题解释', exact: true }).click()
      await page.locator('.learning-criteria').waitFor()
      assert.equal(await page.locator('.criteria-context').count(), 0, 'invalid or legacy criteria cannot display guessed source context')
      assert.equal(await page.locator('.criteria-list').count(), 0)
      assert.deepEqual(state.unexpected, [])
      await context.close()
      console.log(`PASS ${mode}: no guessed context or criteria`)
    }
  } finally { await browser.close() }
}
main().catch(error => { console.error(error.stack || error); process.exitCode = 1 })
