import {el, styled, fold, tree, changes, outcome, result, signature} from './tree.js'

const main = document.querySelector('main')
const coverage = document.querySelector('#coverage')
let session
let generation = 0
let filters = {}
let offset = 0
const size = 50
const picked = new Set()

async function api(action, params = {}, post = false) {
  const response = await fetch('api/' + action + '?' + new URLSearchParams(params), {
    method: post ? 'POST' : 'GET', redirect: 'error'
  })
  const data = await response.json()
  if (!response.ok) throw new Error(data.error)
  return data
}

function link(text, path) {
  const a = el('a', text)
  a.href = '#' + path
  return a
}

function button(text, fn, disabled = false) {
  const b = el('button', text)
  b.type = 'button'
  b.disabled = disabled
  b.onclick = fn
  return b
}

function input(name, placeholder, initial = '') {
  const field = el('input')
  field.name = name
  field.placeholder = placeholder
  field.value = initial
  field.autocomplete = 'off'
  return field
}

const line = (...items) => styled('div', 'line', ...items)
const note = (...items) => styled('p', 'note', ...items)
const warn = (...items) => styled('p', 'warn', ...items)
const method = signature
const callLink = id => link('Call #' + id, 'call/' + id)
const number = n => BigInt(n).toLocaleString('en-US')
const heading = text => el('h2', text)
const legend = () => note('Expand a row to inspect fields. @ numbers identify objects within one snapshot. Repeated numbers share an object. A cycle points back up the tree.')

function sessionBar(c) {
  document.querySelector('#file').textContent = c?.file || 'No trace open'
  if (!c) return coverage.replaceChildren('No recording loaded')
  const summary = line(el('strong', number(c.recorded) + ' recorded'),
    el('span', c.dropped + ' dropped'), el('span', c.failed + (c.failed === 1 ? ' failed probe' : ' failed probes')))
  if (!c.ended) summary.append(el('strong', 'Incomplete session · counts may be partial'))
  coverage.classList.toggle('gap', !c.ended || c.dropped !== '0' || c.failed > 0)
  const gaps = c.gaps.map(g => el('div', g.tag === 'ProbeFailed' ? 'Probe failed' : g.count + ' dropped',
    ' · ', el('code', method(g.method)), ' · ', g.reason))
  coverage.replaceChildren(gaps.length ? fold(summary, styled('div', 'gaps', ...gaps)) : summary)
}

function listing(page) {
  const form = styled('form', 'filters')
  const select = el('select')
  select.name = 'outcome'
  for (const value of ['', 'Threw', 'Returned', 'Unfinished'])
    select.add(new Option(value || 'All outcomes', value, false, value === filters.outcome))
  form.append(el('label', 'Method', input('method', 'Class or method', filters.method)),
    el('label', 'Outcome', select), el('label', 'Thread', input('thread', 'Name or ID', filters.thread)),
    el('label', 'Text', input('text', 'ID, caller, exception…', filters.text)),
    styled('button', 'primary', 'Filter'), button('Clear', () => { filters = {}; offset = 0; render() }))
  form.onsubmit = event => {
    event.preventDefault()
    filters = Object.fromEntries(new FormData(form))
    offset = 0
    render()
  }
  const pager = line(el('span', page.total ? number(offset + 1) + '–' + number(offset + page.calls.length) + ' of ' + number(page.total) : '0 matches'),
    button('Previous', () => { offset -= size; render() }, !offset),
    button('Next', () => { offset += size; render() }, offset + size >= page.total))
  const compare = button('', () => { location.hash = 'compare/' + [...picked].join('/') })
  const boxes = []
  function update() {
    compare.disabled = picked.size !== 2
    compare.textContent = 'Compare' + (picked.size ? '  #' + [...picked].join(' and #') : ' two calls')
    for (const box of boxes) {
      box.checked = picked.has(box.value)
      box.disabled = !box.checked && picked.size === 2
    }
  }
  const body = el('tbody')
  for (const row of page.calls) {
    const box = el('input')
    box.type = 'checkbox'
    box.value = row.id
    box.setAttribute('aria-label', 'Compare call ' + row.id)
    boxes.push(box)
    box.onchange = () => { if (box.checked) picked.add(row.id); else picked.delete(row.id); update() }
    const short = row.method.split('(', 1)[0].split('.').pop()
    const name = el('code', short)
    name.title = row.method
    const status = el('td', el(row.outcome === 'Returned' ? 'span' : 'strong', row.outcome), row.complete ? '' : ' · incomplete')
    if (row.detail) status.append(el('small', row.detail))
    body.append(styled('tr', row.outcome === 'Threw' ? 'failure' : !row.complete ? 'missing' : '',
      el('td', box), el('td', link('#' + row.id, 'call/' + row.id)), el('td', link(name, 'call/' + row.id)),
      status, el('td', row.thread + ' · ' + row.threadId), el('td', row.caller), el('td', row.nanos)))
  }
  update()
  return el('section', line(el('h1', 'Calls'), styled('div', 'push', pager)), form,
    line(compare, button('Clear selection', () => { picked.clear(); update() }), note('Select two rows to compare.')),
    page.total ? styled('div', 'scroll', styled('table', 'calls',
      el('thead', el('tr', ...['Pick', 'ID', 'Method', 'Outcome', 'Thread', 'Caller', 'Time (ns)'].map(t => el('th', t)))), body))
      : note(session.coverage.recorded ? 'No matching calls. Clear the filters to see all recorded calls.' : 'No calls recorded. Check session gaps above.'))
}

function losses(items) {
  return items.length ? warn(...items.map(l => el('span', l.where + ' · ' + l.kind + ' · ' + l.detail + ' '))) : note('No losses declared.')
}

function crossings(call) {
  const section = el('section', heading('Crossings · ' + call.interactions.length))
  if (!call.interactions.length) section.append(note('No outside calls recorded.'))
  for (const i of call.interactions) {
    const summary = method(i.method) + ' · ' + outcome(i.outcome)
    section.append(fold(summary + (i.losses.length ? ' · losses' : ''), losses(i.losses),
      columns('Arguments', 'State after'), tree(i.arguments, i.after), heading('Outcome'), tree(result(i.outcome), undefined, true)))
  }
  return section
}

function context(c) {
  const site = c.caller
  return el('div', el('code', method(c.method)),
    line(...['Thread ' + c.threadName + ' (ID ' + c.threadId + ')', 'Took ' + number(c.durationNanos) + ' ns',
      'Called from ' + site.className + '.' + site.methodName + ' (' + site.file + (site.line < 0 ? '' : ':' + site.line) + ')']
      .map(text => el('span', text)),
      c.parent == null ? el('span', 'No recorded parent') : el('span', 'Inside ', callLink(c.parent))),
    losses([...c.losses, ...c.interactions.flatMap(i => i.losses)]))
}

function actions(call) {
  if (!session.replay) return note('Start ui with --classpath to enable replay and explanation for trusted code.')
  const feedback = el('div')
  feedback.setAttribute('role', 'status')
  const replay = button('Replay', async () => {
    replay.disabled = true
    feedback.replaceChildren('Replaying in a child JVM…')
    try {
      const v = await api('replay', {id: call.id}, true)
      feedback.replaceChildren(v.tag === 'NotComparable' ? warn('Not comparable · ' + v.reason)
        : v.tag === 'Diverged' ? warn('Diverged · first difference at ' + v.path)
        : v.tag === 'Reproduced' ? el('strong', 'Reproduced · outcome and state after match.')
        : warn('Unknown replay verdict.'))
    } catch (e) { feedback.replaceChildren(warn(e.message)) }
    finally { replay.disabled = false }
  })
  const like = input('like', 'Normal return')
  const search = styled('button', 'primary', 'Explain')
  const form = styled('form', 'line', replay, el('label', 'Match call ID ', like), search)
  const output = styled('section', 'explanation')
  output.setAttribute('role', 'status')
  form.onsubmit = async event => {
    event.preventDefault()
    if (call.outcome.tag === 'Returned' && !like.value.trim()) {
      output.replaceChildren(warn('This call already returned normally. Enter the ID of a call to the same method with the outcome you want.'))
      like.focus()
      return
    }
    search.disabled = true
    output.replaceChildren(note('Searching for a contrast in a child JVM…'))
    const params = {id: call.id}
    if (like.value.trim()) params.like = like.value.trim()
    try {
      const report = await api('explain', params, true)
      output.replaceChildren(explanation(call, report, params.like))
      output.scrollIntoView({block:'start'})
    } catch (e) { output.replaceChildren(warn(e.message)) }
    finally { search.disabled = false }
  }
  return el('section', form, note('Leave the ID blank to seek a normal return after a throw. Otherwise match another call’s return value or exception type. Run only trusted code with a complete crossing catalogue.'), feedback, output)
}

function detail({call, changes: edits}) {
  const answer = result(call.outcome)
  return el('section', link('All calls', 'calls'), line(el('h1', 'Call #' + call.id),
    styled('strong', call.outcome.tag === 'Threw' ? 'bad' : '', outcome(call.outcome))),
    context(call), actions(call), heading('What changed'), changes(edits, 'Before', 'After'),
    heading('State before and after'), legend(), columns('Before', 'After'), tree(call.before, call.after),
    heading('Outcome'), answer ? tree(answer, undefined, true) : warn('Recording ended before the call finished.'),
    crossings(call), fold('Ambient state', el('pre', JSON.stringify(call.ambient, null, 2))))
}

function columns(left, right, title = 'Slot') {
  return styled('div', 'slots labels', el('span', title), el('span', left), el('span', right))
}

function comparison({left, right, before, after}) {
  const a = '#' + left.id, b = '#' + right.id
  const section = el('section', link('All calls', 'calls'), line(el('h1', 'Compare'), callLink(left.id), callLink(right.id)),
    columns(a + ' · ' + outcome(left.outcome), b + ' · ' + outcome(right.outcome), 'Outcome'),
    heading('Differences at entry'), changes(before, a, b), heading('Differences at exit'), changes(after, a, b), legend())
  for (const key of ['before', 'after', 'outcome']) {
    const data = c => key === 'outcome' ? result(c.outcome) : c[key]
    section.append(heading(key[0].toUpperCase() + key.slice(1)), columns(a, b), tree(data(left), data(right), key === 'outcome'))
  }
  for (const c of [left, right]) section.append(heading('Call #' + c.id), context(c), crossings(c))
  return section
}

const statusText = {
  BASELINE_FAILED: 'The unchanged call was incomplete, could not be compared, or did not repeat its recorded outcome. No contrast was established.',
  NO_HIT: 'No tried change gave the wanted outcome. Changes that were not tried still might.',
  ONE_MINIMAL: 'Removing any one selected edit from this plan lost the wanted outcome. Other plans may be smaller.',
  BEST_FOUND: 'Smallest change found so far. Leaving out one of its edits was not fully checked.'
}
const strengthText = {
  NONE: 'No accepted pair of an unchanged call and a successful change.',
  FORWARD_ONLY: 'The original outcome repeated and the edited call met the target. There is no qualifying reverse result on a second call.',
  REVERSED: 'One value change met the target. Reversing it at the same path on a distinct second input lost the target, with the same kind of failure.'
}
const verdictText = {HIT: 'Wanted outcome', MISS: 'Other outcome', NOT_COMPARABLE: 'Not comparable'}
const originText = {
  BASELINE: 'This call, unchanged', DONOR: 'Values from call', OBSERVED_VALUE: 'One value seen in call',
  INVENTED: 'Invented value', CONTROL: 'Unchanged second call', INVERSE: 'Change undone in call'
}

function explanation(call, report, like) {
  const best = report.bestIndex < 0 ? null : report.trials[report.bestIndex]
  const target = like ? 'Match the return value or exception type of call #' + like : 'Return normally'
  const section = el('section', heading('Explanation for call #' + call.id),
    line(el('strong', outcome(call.outcome)), el('span', 'Target · ' + target)),
    note('Search pool · ' + report.candidates + ' other calls to this method (first 500 at most). '
      + 'Strict crossing order. Up to ' + report.limits.replays + ' replays.'))
  if (best) {
    section.append(el('h3', 'Smallest change found'), changes(report.changes, 'This call', 'Changed'),
      line('Outcome then', el('strong', outcome(best.observation.outcome))))
  }
  section.append(styled('dl', 'strength',
    el('dt', 'What was observed'), el('dd', strengthText[report.strength] || report.strength),
    el('dt', 'Search result'), el('dd', statusText[report.status] || report.status)))
  if (best) {
    section.append(note('This experiment cannot establish that the edited input is reachable or identify a faulty line.'),
      fold('Inspect the selected input', columns('Recorded', 'Edited'), tree(call.before, best.before)))
  }
  if (!report.trials.length) {
    section.append(note('No trials ran. Check the call and its crossings for missing data.'))
    return section
  }
  const body = el('tbody')
  report.trials.forEach((t, i) => {
    const seen = t.observation
    const from = originText[t.origin] || t.origin
    body.append(styled('tr', {HIT: 'hit', NOT_COMPARABLE: 'missing'}[t.verdict] || '',
      el('td', String(i + 1), i === report.bestIndex ? ' · chosen' : ''),
      el('td', from, t.donorId == null ? '' : ' ', t.donorId == null ? '' : link('#' + t.donorId, 'call/' + t.donorId)),
      el('td', t.edits.length > 1 ? fold(t.edits.length + ' edits', el('ul', ...t.edits.map(e => el('li', el('code', e.path))))) : t.edits.length ? el('code', t.edits[0].path) : 'none'),
      el('td', seen.tag === 'NotComparable' ? seen.reason : outcome(seen.outcome)),
      el('td', el('strong', verdictText[t.verdict] || t.verdict), seen.policy === 'STRICT' ? '' : el('small', 'relaxed crossings'))))
  })
  section.append(heading('All ' + report.trials.length + ' trials'), styled('div', 'scroll',
    el('table', el('thead', el('tr', ...['Trial', 'Input', 'Edits', 'What happened', 'Verdict'].map(t => el('th', t)))), body)))
  return section
}

function live(state) {
  const section = el('section', el('h1', 'Live'))
  if (!state.available)
    section.append(warn('No recorder is installed. You can list local Java programs and inspect saved traces. Attaching requires a recorder.'))
  const feedback = el('div')
  feedback.setAttribute('role', 'alert')
  const act = (action, params) => async event => {
    const current = generation
    event.target.disabled = true
    feedback.replaceChildren('Waiting for the recorder…')
    try { await api(action, params ? params() : {}, true); if (generation === current) render() }
    catch (e) { feedback.replaceChildren(warn(e.message)); event.target.disabled = false }
  }
  if (!state.pid) {
    if (state.available) section.append(note('Attaching runs recording code inside the chosen program. Attach only to programs you are allowed to inspect.'),
      state.destination ? line('Recording to', el('code', state.destination)) : warn('Restart with --record-to <file> to choose where the recording goes.'))
    const body = el('tbody')
    for (const m of state.machines)
      body.append(el('tr', el('td', m.pid), el('td', el('code', m.name || 'unnamed')),
        el('td', button('Attach', act('attach', () => ({pid: m.pid})), !state.available || !state.destination))))
    section.append(heading('Local JVMs'), feedback, state.machines.length
      ? el('table', el('thead', el('tr', ...['PID', 'Program', ''].map(t => el('th', t)))), body)
      : note('No other Java programs found for this user.'), button('Refresh', render))
    return section
  }
  const recording = state.selected.length > 0
  section.append(line('Attached to', el('strong', 'PID ' + state.pid),
    styled('strong', recording ? 'recording' : '', recording ? 'Recording ' + state.selected.length + ' methods' : 'Not recording'),
    button('Detach', act('detach'))), feedback)
  const chosen = new Set(state.selected)
  const search = input('search', 'Class or method')
  const list = styled('div', 'methods')
  const start = button('Start recording', act('start', () => ({methods: [...chosen].join(',')})))
  function show() {
    const wanted = search.value.toLowerCase()
    const found = state.methods.map((m, i) => [method(m), i]).filter(([name]) => name.toLowerCase().includes(wanted))
    list.replaceChildren(...found.slice(0, 200).map(([name, i]) => {
      const box = input('method', '')
      box.type = 'checkbox'
      box.checked = chosen.has(i)
      box.disabled = recording
      box.onchange = () => { if (box.checked) chosen.add(i); else chosen.delete(i); show.count() }
      return el('label', box, el('code', name))
    }), found.length > 200 ? note((found.length - 200) + ' more. Narrow the filter to see them.') : found.length ? '' : note('No matching methods.'))
  }
  show.count = () => {
    start.disabled = recording || !chosen.size
    start.textContent = chosen.size ? 'Start recording ' + chosen.size + ' methods' : 'Start recording'
  }
  search.oninput = show
  show()
  show.count()
  section.append(line(el('label', 'Methods', search), start, button('Stop recording', act('stop'), !recording)), list)
  return section
}

const screens = {
  calls: async () => {
    if (!session.coverage) return el('section', el('h1', 'Calls'), note('No trace is open. Run autodebugger ui <trace> to inspect a recording.'))
    return listing(await api('calls', {...filters, offset, limit: size}))
  },
  call: async id => detail(await api('call', {id})),
  compare: async (id, other) => comparison(await api('compare', {id, other})),
  live: async () => live(await api('live'))
}

async function render() {
  const mine = ++generation
  const [name, ...args] = (location.hash.slice(1) || 'calls').split('/')
  for (const a of document.querySelectorAll('nav a'))
    if (a.hash === '#' + (name === 'live' ? 'live' : 'calls')) a.setAttribute('aria-current', 'page')
    else a.removeAttribute('aria-current')
  main.setAttribute('aria-busy', 'true')
  main.replaceChildren(note('Loading ' + (name === 'live' ? 'local JVMs' : 'recorded calls') + '…'))
  let view
  try {
    if (!session) {
      session = await api('session')
      sessionBar(session.coverage)
    }
    view = Object.hasOwn(screens, name) ? await screens[name](...args)
      : el('section', el('h1', 'Page not found'), link('All calls', 'calls'))
  } catch (e) {
    if (!session) coverage.replaceChildren('Session unavailable')
    view = el('section', el('h1', 'Could not load this view'), warn(e.message), button('Try again', render))
  }
  if (mine !== generation) return
  main.replaceChildren(view)
  main.removeAttribute('aria-busy')
}

addEventListener('hashchange', () => { render().then(() => { main.focus({preventScroll: true}); scrollTo(0, 0) }) })
render()
