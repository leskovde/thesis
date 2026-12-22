// Optional integration test using an installed Chrome and Node's standard library.
// The Chrome DevTools pipe belongs only to the temporary headless profile.
import {spawn} from 'node:child_process'
import {once} from 'node:events'
import {createInterface} from 'node:readline'
import {accessSync, constants, mkdirSync, mkdtempSync, writeFileSync, rmSync} from 'node:fs'
import {resolve} from 'node:path'
import assert from 'node:assert/strict'

const [trace, program] = process.argv.slice(2)
assert(trace && program, 'Pass the checkout trace and the test fixtures JAR')
const chrome = process.env.CHROME || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
accessSync(chrome, constants.X_OK)
const output = resolve('ui/build/screenshots')
mkdirSync(output, {recursive: true})
const profile = mkdtempSync(resolve('ui/build/profile-'))
const cli = spawn('cli/build/install/autodebugger/bin/autodebugger',
  ['ui', trace, '--classpath', program, '--no-open'], {stdio: ['ignore', 'pipe', 'inherit']})
const browser = spawn(chrome,
  ['--headless', '--disable-background-networking', '--no-first-run', '--disable-sync',
    '--disable-default-apps', '--disable-extensions', '--no-default-browser-check',
    '--user-data-dir=' + profile, '--remote-debugging-pipe', 'about:blank'],
  {stdio: ['ignore', 'ignore', 'ignore', 'pipe', 'pipe']})
let id = 0, sessionId, loaded, buffer = ''
const pending = new Map()
const errors = []
function send(method, params = {}) {
  const request = {id: ++id, method, params, sessionId}
  return new Promise((ok, fail) => {
    pending.set(request.id, response => response.error ? fail(Error(response.error.message)) : ok(response.result))
    browser.stdio[3].write(JSON.stringify(request) + '\0')
  })
}
browser.stdio[4].setEncoding('utf8').on('data', chunk => {
  const messages = (buffer + chunk).split('\0')
  buffer = messages.pop()
  for (const raw of messages) {
    const message = JSON.parse(raw)
    if (message.method === 'Page.loadEventFired') loaded?.()
    if (message.method === 'Runtime.exceptionThrown') errors.push(message.params.exceptionDetails.text)
    if (message.method === 'Page.javascriptDialogOpening') {
      errors.push('Unexpected JavaScript dialog')
      void send('Page.handleJavaScriptDialog', {accept: false})
    }
    pending.get(message.id)?.(message)
    pending.delete(message.id)
  }
})
async function run(expression) {
  const response = await send('Runtime.evaluate', {expression, awaitPromise: true, returnByValue: true})
  assert(!response.exceptionDetails, response.exceptionDetails?.exception?.description)
  return response.result.value
}
async function until(condition) {
  const ready = await run(`new Promise(resolve => {
    const start = performance.now()
    function check() {
      if (${condition}) resolve(true)
      else if (performance.now() - start > 10000) resolve(false)
      else requestAnimationFrame(check)
    }
    check()
  })`)
  assert(ready, condition)
}
async function capture(name) {
  const {data} = await send('Page.captureScreenshot')
  writeFileSync(output + '/' + name + '.png', Buffer.from(data, 'base64'))
}
async function enter(selector) {
  await run(`document.querySelector('${selector}').focus()`)
  for (const type of ['keyDown', 'keyUp'])
    await send('Input.dispatchKeyEvent', {type, key: 'Enter', code: 'Enter', windowsVirtualKeyCode: 13, text: type === 'keyDown' ? '\r' : ''})
}
const timer = setTimeout(() => { cli.kill(); browser.kill(); throw Error('Headless test timed out') }, 60000)
try {
  const [url] = await once(createInterface({input:cli.stdout}), 'line')
  const {targetId} = await send('Target.createTarget', {url:'about:blank'})
  sessionId = (await send('Target.attachToTarget', {targetId, flatten:true})).sessionId
  await send('Page.enable')
  await send('Runtime.enable')
  await send('Emulation.setDeviceMetricsOverride', {width:1366, height:900, deviceScaleFactor:1, mobile:false})
  const theme = value => send('Emulation.setEmulatedMedia', {features:[{name:'prefers-color-scheme', value}]})
  await theme('light')
  const ready = new Promise(resolve => { loaded = resolve })
  await send('Page.navigate', {url})
  await ready
  await until('document.querySelectorAll(".calls tbody tr").length === 50')
  assert(await run('!document.cookie && !location.search && !document.querySelector("script:not([src])")'))
  await enter('#coverage summary')
  await until('document.body.innerText.includes("<script>alert(1)</script>")')
  await capture('calls')
  await enter('#coverage summary')
  await run('document.querySelector("select").value = "Threw"')
  await enter('.filters .primary')
  await until('document.querySelectorAll(".calls tbody tr").length === 1')
  await enter('.filters button:last-child')
  await until('document.querySelectorAll(".calls tbody tr").length === 50')
  await run('Array.from(document.querySelectorAll("tbody input")).slice(0,2).forEach(b => b.click())')
  await enter('main .line > button:not(:disabled):first-child')
  await until('document.body.innerText.includes("Differences at entry") && document.body.innerText.includes("arg[1][0]")')
  await capture('compare')
  await enter('a[href="#call/0"]')
  await until('document.querySelector("main form .primary") && document.querySelector(".tree summary")')
  await enter('.tree summary')
  await until('document.body.innerText.includes("cents")')
  await enter('main form button')
  await until('document.body.innerText.includes("Reproduced")')
  await capture('call')
  await theme('dark')
  await enter('main form .primary')
  await until('document.body.innerText.includes("All 7 trials")')
  assert(await run('document.querySelectorAll("tr.hit").length > 0 && document.body.innerText.includes("arg[1][0]")'))
  assert(await run('document.querySelector(".explanation h2").getBoundingClientRect().top >= document.querySelector("header").getBoundingClientRect().bottom'))
  await capture('explanation')
  assert(await run('!document.querySelector("input[name=separate]").checked'))
  await run('document.querySelector("input[name=separate]").click()')
  await enter('main form .primary')
  await until('document.body.innerText.includes("All 48 trials")')
  assert(await run('document.querySelector(".explanation").innerText.includes("That does not make each one a cause.")'))
  assert(await run('document.querySelector(".explanation").innerText.includes("Replay budget ended.")'))
  assert(await run('document.querySelector(".explanation h3").innerText.includes("ACCEPTED · one-minimal")'))
  await capture('separate')
  // An object points to itself and is held by a static as well as a positional root.
  await run(`(async () => {
    const {tree} = await import('./tree.js')
    const ref = {tag:'Ref', node:0}
    const view = tree({
      roots:[ref],
      statics:[{declaringClass:'A', name:'saved', value:ref}],
      nodes:[{tag:'Instance', type:'A', fields:[
        {declaringClass:'A', name:'next', value:ref},
        {declaringClass:'A', name:'<script>', value:{tag:'Ref', node:1}}
      ]}, {tag:'Text', value:'<img src=x onerror=alert(1)>'}]
    })
    view.id = 'fixture'
    document.body.append(view)
    view.querySelector('summary').click()
  })()`)
  await until('document.querySelector("#fixture").textContent.includes("cycle")')
  assert(await run(`document.querySelector('#fixture').textContent.includes('static[A::saved]@0 A · shared')
    && !document.querySelector('#fixture img, #fixture script')
    && document.querySelectorAll('#fixture details').length === 2`), 'Shared static reference, cycle or text rendering is incorrect')
  await run("document.querySelector('#fixture').remove()")
  await enter('a[href="#live"]')
  await until('document.body.innerText.includes("Choose a running Java program")')
  assert.deepEqual(errors, [])
  console.log('Headless checkout passed. Screenshots in', output)
} finally {
  clearTimeout(timer)
  const stopped = once(browser, 'exit')
  cli.kill()
  browser.kill()
  await stopped
  rmSync(profile, {recursive:true, force:true})
}
