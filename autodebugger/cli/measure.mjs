// Run from autodebugger with the installed distribution and a 100,000-call checkout trace.
import {spawn, execFileSync} from 'node:child_process'
import {createInterface} from 'node:readline'
import {once} from 'node:events'
import assert from 'node:assert/strict'

const start = performance.now()
const server = spawn('cli/build/install/autodebugger/bin/autodebugger', ['ui', process.argv[2], '--no-open'],
  {env: {...process.env, JAVA_OPTS: '-Xmx96m'}, stdio: ['ignore', 'pipe', 'inherit']})
try {
  const [url] = await once(createInterface({input: server.stdout}), 'line')
  console.log('Launch and index (ms)', Math.round(performance.now() - start))
  const login = await fetch(url, {redirect: 'manual'})
  const base = new URL(login.headers.get('location'), url)
  const cookie = login.headers.get('set-cookie').split(';')[0]
  for (const [query, total] of [['offset=99950', 100000], ['outcome=Threw', 1], ['text=test.main', 100000]]) {
    const times = []
    for (let i = 0; i < 35; i++) {
      const t = performance.now()
      const response = await fetch(new URL('api/calls?limit=50&' + query, base), {headers: {cookie}})
      const data = await response.json()
      if (i >= 5) times.push(performance.now() - t)
      assert.equal(data.total, total)
      assert.equal(data.calls.length, Math.min(50, total))
    }
    times.sort((a,b) => a-b)
    console.log(query, 'median / p95 ms', ((times[14]+times[15])/2).toFixed(2), times[28].toFixed(2))
  }
  console.log('RSS KiB', execFileSync('ps', ['-o', 'rss=', '-p', String(server.pid)], {encoding:'utf8'}).trim())
  for (const cmd of ['GC.run', 'GC.heap_info'])
    console.log(execFileSync(process.env.JAVA_HOME + '/bin/jcmd', [String(server.pid), cmd], {encoding:'utf8'}))
} finally {
  server.kill()
}
