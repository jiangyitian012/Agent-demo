/**
 * 对本地文件执行离线回归。既验证断网可读，也验证切回原流程时不会丢掉已选场景。
 * 测试使用 Playwright 和可选的 CHROME_PATH，不读取或写入管理端账号。
 */
const { chromium } = require('playwright')
const assert = require('node:assert/strict')
const path = require('node:path')
const checkArchitecture = require('./architecture-diagram.cjs')
const { readFileSync } = require('node:fs')
const audit = require('../src/data/release-checks.json')
const { pathToFileURL } = require('node:url')

/**
 * 核对文档快照和逐条明细，防止只更新计数或误把运行时的私人字段放进前端。
 * 每个方法和模板只算一个入口，主动拒绝的请求也要计入总量。
 */
function verifyPublishedReport() {
  assert.deepEqual(Object.keys(audit).sort(), ['date', 'passed', 'routes', 'statuses'])
  assert.match(audit.date, /^\d{4}-\d{2}-\d{2}$/)
  const report = readFileSync(path.resolve(__dirname, '../../docs/接口回归清单.md'), 'utf8')
  const routes = new Set()
  const counts = {}
  let passed = 0
  for (const line of report.split(/\r?\n/)) {
    const item = /^\| (GET|POST|PUT|PATCH|DELETE) \| `([^`]+)` \| ([^|]+) \|$/.exec(line)
    if (!item) continue
    const id = item[1] + ' ' + item[2]
    assert.ok(!routes.has(id), '回归清单中有重复接口')
    routes.add(id)
    let ok = false
    for (const value of item[3].split('、')) {
      const result = /^(\d{3}) × ([1-9]\d*)$/.exec(value)
      assert.ok(result, '接口回执缺少响应码或次数')
      const code = result[1]
      counts[code] = (counts[code] || 0) + Number(result[2])
      if (code.startsWith('2')) ok = true
    }
    if (ok) passed++
  }
  assert.equal(routes.size, audit.routes)
  assert.equal(passed, audit.passed)
  assert.deepEqual(counts, audit.statuses)
  console.log('PASS 文档摘要与逐接口清单一致', routes.size, '条')
}

async function main() {
  verifyPublishedReport()
  const buildDir = path.resolve(__dirname, '../../.run')
  const url = pathToFileURL(path.join(buildDir, 'AI-流程对照.html')).href
  const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROME_PATH || undefined })
  try {
    const ctx = await browser.newContext({ offline: true })
    const page = await ctx.newPage()
    const errors = []
    page.on('pageerror', function (error) { errors.push(error.message.slice(0, 150)) })
    page.on('request', function (request) {
      if (/^https?:/i.test(request.url())) errors.push('文档发起了网络请求')
    })
    page.setDefaultTimeout(4500)
    for (const [width, height] of [[1440, 960], [390, 844]]) {
      await page.setViewportSize({ width, height })
      await page.goto(url)
      assert.deepEqual(errors, [])
      const tabs = page.locator('nav button')
      const options = page.locator('#integration-comparison select')
      assert.equal(await tabs.count(), 3)
      assert.equal(await tabs.nth(0).locator('small').innerText(), '13')
      assert.equal(await tabs.nth(1).locator('small').innerText(), '7')
      assert.equal(await options.locator('option').count(), 13)
      for (let i = 0; i < 13; i++) {
        await options.selectOption({ index: i })
        assert.ok((await page.locator('.verified-case').innerText()).length > 12)
        assert.ok((await page.locator('.symbol svg').count()) >= 4)
        await checkWidth(page)
      }
      await options.selectOption('resume')
      assert.match(await page.locator('.verified-case').innerText(), /3 次返回 409，实际调用 1 次/)
      await options.selectOption('assembly')
      assert.match(await page.locator('.verified-case').innerText(), /419/)
      const screenshot = width > 600 ? 'preview-desktop.png' : 'preview-mobile.png'
      await page.screenshot({ path: path.join(buildDir, screenshot), fullPage: true })
      await tabs.nth(1).click()
      const old = page.locator('#path-comparison select')
      assert.equal(await old.locator('option').count(), 7)
      for (let i = 0; i < 7; i++) {
        await old.selectOption({ index: i })
        assert.ok((await page.locator('.symbol svg').count()) >= 4)
        await checkWidth(page)
      }
      const last = await old.inputValue()
      await tabs.nth(0).click()
      assert.equal(await options.inputValue(), 'assembly')
      await tabs.nth(2).click()
      if (width > 600) await checkArchitecture(page)
      // 离线页面应完整保留两个压测口径和恢复证据，桌面与窄屏展示相同的数据。
      const groups = page.locator('.benchmarks .sample')
      assert.deepEqual(await groups.locator('h3 span').allTextContents(), ['46 / 46 通过', '560 / 560 通过'])
      for (const [i, expected] of [[0, 46], [1, 560]]) {
        const rows = groups.nth(i).locator('tbody tr')
        assert.equal(await rows.count(), i === 0 ? 5 : 4)
        let requests = 0
        for (const row of await rows.all()) {
          const values = (await row.locator('td').allTextContents()).map(Number)
          assert.equal(values.length, 6)
          const [workers, count, qps, p50, p95, p99] = values
          assert.ok(workers > 0 && count >= workers && qps > 0)
          assert.ok(p50 > 0 && p50 <= p95 && p95 <= p99)
          requests += count
        }
        assert.equal(requests, expected)
      }
      assert.match(await page.locator('.recovery').innerText(), /AOF 日志刷盘/)
      const report = page.locator('.release-checks')
      const metrics = report.locator('.counters b')
      assert.equal(await metrics.count(), 4)
      assert.equal(await metrics.nth(0).innerText(), '214 / 214')
      let amount = 0
      for (const value of Object.values(audit.statuses)) amount += value
      assert.equal(await metrics.nth(1).innerText(), amount.toLocaleString('zh-CN') + ' 次')
      assert.equal(await metrics.nth(3).innerText(), '0 次')
      await report.locator('summary').click()
      assert.equal(await report.locator('tbody tr').count(), Object.keys(audit.statuses).length)
      assert.match(await report.locator('tbody').innerText(), /重复确认/)
      await checkWidth(page)
      assert.equal(await page.locator('#integration-comparison').count(), 0)
      await page.getByRole('button', { name: '确认前撤权' }).click()
      assert.match(await page.locator('.steps').innerText(), /3 · 停止恢复/)
      await checkWidth(page)
      await tabs.nth(1).click()
      assert.equal(await old.inputValue(), last)
      assert.deepEqual(errors, [])
      console.log('PASS 离线流程图', width, 'px，新场景 13，原场景 7，撤权流程、章节切换、宽度、离线请求')
    }
  } finally {
    await browser.close()
  }
}

/** 各组场景文字长度不同，逐组检查是否把页面撑出屏幕。 */
async function checkWidth(page) {
  assert.equal(await page.evaluate(function () {
    return document.documentElement.scrollWidth <= window.innerWidth
  }), true, '流程图超出屏幕宽度')
}

main().catch(function (error) {
  console.error(error.message.slice(0, 400))
  process.exitCode = 1
})
