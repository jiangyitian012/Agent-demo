/**
 * 将控制台文档组件打成一个本地 HTML。页面不包含接口客户端、运行时配置或工作区数据。
 * 在 frontend 目录执行 node scripts/export-flow.mjs，输出到项目的 .run 目录。
 */
import { build } from 'vite'
import vue from '@vitejs/plugin-vue'
import { mkdir, writeFile } from 'node:fs/promises'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const result = await build({
  root, configFile: false, envFile: false, publicDir: false, logLevel: 'error', plugins: [vue()],
  define: { 'process.env.NODE_ENV': JSON.stringify('production') },
  build: {
    write: false, lib: { entry: resolve(root, 'scripts/flow-preview.js'), formats: ['iife'], name: 'FlowPreview' },
    cssCodeSplit: false
  }
})
const output = (Array.isArray(result) ? result[0] : result).output
const js = output.filter(function (part) { return part.type === 'chunk' })
const css = output.filter(function (part) { return part.fileName.endsWith('.css') })
if (js.length !== 1 || css.length !== 1 || output.length !== 2) throw new Error('文档含有额外资源，无法生成独立文件')
const code = js[0].code.replace(/<\/script/gi, '<\\/script')
const styles = String(css[0].source)
if (/<\/style/i.test(styles) || /sk-[a-zA-Z0-9._-]{20,}/.test(code)) throw new Error('导出内容需要复核')
const html = `<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; connect-src 'none'; base-uri 'none'; form-action 'none'">
<title>AI 中台 · 流程对照与验收</title>
<style>
*{box-sizing:border-box}
body{margin:0;background:#f4f7fb;color:#162e50;font:14px/1.65 system-ui,"Microsoft YaHei",sans-serif}
.frame{width:min(1110px,calc(100% - 44px));margin:auto}
.site{background:#fff;border-bottom:1px solid #dfe8f4}
.bar,.brand,nav,nav button{display:flex;align-items:center}
.bar{height:64px;justify-content:space-between}
.brand{gap:12px;font-size:17px;letter-spacing:.01em}
.mark{color:white;font:bold 15px system-ui;background:linear-gradient(145deg,#0bb3d7,#2144df);border-radius:10px;padding:9px}
.badge{font-size:13px;color:#5c7190}
nav{gap:22px;border-bottom:1px solid #d9e3f1;margin:18px 0 0}
nav button{font:inherit;border:0;border-bottom:3px solid transparent;cursor:pointer;color:#536b8b;background:transparent;gap:6px;padding:10px 3px}
nav button[aria-pressed=true]{color:#174ad9;border-color:#2757e6;font-weight:600}
nav small{background:#e6edfa;font-size:12px;padding:0 6px;border-radius:6px}
button,select{font:inherit;background:#fff;border:1px solid #d3e1f6;color:#233f68;cursor:pointer}
select{padding:8px;border-radius:7px}
a{color:#174ad9}
article.integration{margin:24px 0;background:white;padding:26px;border:1px solid #dfe8f4;border-radius:12px}
@media(max-width:600px){.frame{width:calc(100% - 24px)}nav{gap:12px;justify-content:space-around;font-size:13px}nav button{padding:10px 0;gap:3px}article.integration{padding:12px}.brand{font-size:15px}}
${styles}
</style>
</head>
<body><div id="app"></div><noscript>浏览器需要启用 JavaScript 才能切换流程场景。</noscript><script>${code}</script></body>
</html>`
const out = resolve(root, '../.run')
await mkdir(out, { recursive: true })
await writeFile(resolve(out, 'AI-流程对照.html'), html, 'utf8')
console.log('已生成 .run/AI-流程对照.html')
