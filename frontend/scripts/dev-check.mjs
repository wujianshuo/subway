// 用开发模式编译一遍全部前端源码。
// 生产构建会把部分 Vue 模板问题降级成警告，但浏览器里是整页报错，
// 这个脚本用于在提交前抓住这类差异。
import fs from 'node:fs'
import path from 'node:path'
import { createServer } from 'vite'

const root = process.cwd()
const skip = /node_modules|dist|__tests__/

function collect(dir, out) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name)
    if (skip.test(full)) continue
    if (entry.isDirectory()) collect(full, out)
    else if (/\.(vue|ts|css)$/.test(entry.name) && !/\.d\.ts$/.test(entry.name)) out.push(full)
  }
  return out
}

const files = collect(path.join(root, 'src'), [])
const server = await createServer({ root, logLevel: 'silent', server: { middlewareMode: true } })

let failed = 0
for (const file of files) {
  const url = '/' + path.relative(root, file).split(path.sep).join('/')
  try {
    await server.transformRequest(url)
    console.log('OK   ' + url)
  } catch (error) {
    failed += 1
    const message = String(error && error.message ? error.message : error).split(String.fromCharCode(10))[0]
    console.error('FAIL ' + url + ' :: ' + message)
  }
}

await server.close()
if (failed) {
  console.error('开发模式编译失败 ' + failed + ' 个文件')
  process.exit(1)
}
console.log('开发模式编译通过：' + files.length + ' 个文件')
