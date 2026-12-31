const assert = require('node:assert/strict')
const path = require('node:path')

/** 同一组用例检查控制台和离线文档，避免两份图的分支、布局或工具调用顺序不一致。 */
async function checkArchitecture(page) {
  const diagram = page.locator('#aic4j-arch-31')
  const select = diagram.getByRole('combobox', { name: '查看系统或对话路径' })
  await select.waitFor()
  assert.equal(await select.inputValue(), 'overview')
  assert.equal(await select.locator('option').count(), 5)
  const paths = {
    overview: 'nlu dst dpl skill context observe tool await execute build nlg verify commit',
    direct: 'nlu dst dpl skill build nlg commit',
    dependent: 'nlu dst dpl skill context observe build nlg verify commit',
    combined: 'nlu dst dpl skill context observe tool await execute build nlg commit',
    ambiguous: 'nlu dst dpl skill context observe clarify commit'
  }
  const previous = page.viewportSize()
  for (const width of [1440, 390]) {
    await page.setViewportSize({ width, height: width > 900 ? 960 : 844 })
    for (const [key, route] of Object.entries(paths)) {
      await select.selectOption(key)
      const nodes = await diagram.locator('.node-id').allTextContents()
      assert.equal(nodes.join(' '), route)
      const content = await diagram.innerText()
      if (key === 'dependent') assert.match(content, /确认书名后仅查该书第三章/)
      if (key === 'combined') assert.match(content, /返回编号 419/)
      if (key === 'ambiguous') assert.match(content, /不创建长期记忆写入任务/)
      assert.ok(await diagram.evaluate(function (el) {
        return el.scrollWidth <= el.clientWidth + 1 && el.getBoundingClientRect().right <= window.innerWidth + 1
      }), '架构图超出可用宽度')
      assert.equal(await diagram.locator('svg.chip-art use').count(), 6)
      assert.ok(await diagram.locator('.wires path').getAttribute('d'))
      const folder = process.env.AIC4J_TEST_PREVIEWS
      if (folder && (width > 900 || key === 'overview')) {
        const source = page.url().startsWith('file:') ? 'offline' : 'console'
        const scene = width > 900 ? key : 'mobile'
        await diagram.screenshot({ path: path.join(folder, source + '-' + scene + '.png') })
      }
    }
  }
  await page.setViewportSize(previous)
  await select.selectOption('overview')
  console.log('PASS 架构图原版五种场景、工具调用顺序、澄清分支和窄屏排版')
}

module.exports = checkArchitecture
