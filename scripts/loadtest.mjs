// ��������������������������
// ���node scripts/loadtest.mjs --base http://localhost:8080 --concurrency 100 --duration 30 --out logs/loadtest.json
// ���������������� MySQL �����������������
import fs from 'node:fs'

const args = process.argv.slice(2)
function read(name, fallback) {
  const index = args.indexOf('--' + name)
  return index >= 0 && args[index + 1] ? args[index + 1] : fallback
}

const base = read('base', 'http://localhost:8080')
const concurrency = Number(read('concurrency', 100))
const durationMs = Number(read('duration', 30)) * 1000
const warmupMs = Number(read('warmup', 3)) * 1000
const output = read('out', '')

const endpoints = [
  { name: '����', path: '/api/v1/health' },
  { name: '����', path: '/api/v1/stations' },
  { name: '����', path: '/api/v1/stations?q=%E6%98%8C%E5%B2%97' },
  { name: '����', path: '/api/v1/stations/9' },
  { name: '������', path: '/api/v1/stations/9/facilities' },
  { name: '������', path: '/api/v1/facilities/map' },
  { name: '�������', path: '/api/v1/stations/19/facility-candidates/access' },
]

function percentile(values, ratio) {
  if (!values.length) return 0
  const sorted = [...values].sort((a, b) => a - b)
  return sorted[Math.min(sorted.length - 1, Math.floor(sorted.length * ratio))]
}

async function probe(path, signal) {
  const started = performance.now()
  try {
    const response = await fetch(base + path, { signal, headers: { 'User-Agent': 'metro2-loadtest' } })
    await response.arrayBuffer()
    return { ms: performance.now() - started, status: response.status }
  } catch (error) {
    if (signal && signal.aborted) return null
    // 超时或连接失败按失败计入，不让单个请求把整轮压测挂住。
    return { ms: performance.now() - started, status: 499 }
  }
}

async function drive(endpoint, stopAt) {
  const stopController = new AbortController()
  const stopSignal = stopController.signal
  const timer = setTimeout(() => stopController.abort(), (stopAt - Date.now()) + 5000)
  const latencies = []
  let failed = 0
  let requests = 0
  const workers = Array.from({ length: concurrency }, async () => {
    while (Date.now() < stopAt) {
      const result = await probe(endpoint.path, AbortSignal.any([stopSignal, AbortSignal.timeout(15000)]))
      if (result === null) break
      requests += 1
      latencies.push(result.ms)
      if (result.status >= 400) failed += 1
    }
  })
  await Promise.all(workers)
  clearTimeout(timer)
  return { requests, latencies, failed, seconds: durationMs / 1000 }
}

console.log('���' + base + '����' + concurrency + '�������' + durationMs / 1000 + ' �')
console.log('����������������������')
// 预热用少量串行请求，不参与统计
for (const endpoint of endpoints) {
  for (let i = 0; i < 20; i++) await probe(endpoint.path, AbortSignal.timeout(15000))
}

const results = []
for (const endpoint of endpoints) {
  const started = Date.now()
  const stopAt = started + durationMs
  const outcome = await drive(endpoint, stopAt)
  const seconds = (Date.now() - started) / 1000
  results.push({
    name: endpoint.name,
    path: endpoint.path,
    requests: outcome.requests,
    rps: +(outcome.requests / seconds).toFixed(1),
    p50: +percentile(outcome.latencies, 0.5).toFixed(1),
    p95: +percentile(outcome.latencies, 0.95).toFixed(1),
    p99: +percentile(outcome.latencies, 0.99).toFixed(1),
    max: +(outcome.latencies.length ? Math.max(...outcome.latencies) : 0).toFixed(1),
    failed: outcome.failed,
  })
}

console.table(results)
const over = results.filter((item) => item.p95 > 1000)
console.log(over.length
  ? 'P95 �� 1000ms ����' + over.map((item) => item.name + '=' + item.p95 + 'ms').join('�')
  : '���� P95 � 1000ms ���')
const errors = results.filter((item) => item.failed > 0)
if (errors.length) console.log('��� 2xx ���' + errors.map((item) => item.name + '=' + item.failed).join('�'))
if (output) {
  fs.writeFileSync(output, JSON.stringify({ base, concurrency, durationMs, generatedAt: new Date().toISOString(), results }, null, 2))
  console.log('����� ' + output)
}
