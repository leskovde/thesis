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
        : v.tag === 'Reproduced' ? el('strong', 'Reproduced · outcome and state after match.', v.gaps?.count ? ` Not recorded and not needed (${v.gaps.count}): ${v.gaps.places.join(', ')}` : '')
        : warn('Unknown replay verdict.'))
    } catch (e) { feedback.replaceChildren(warn(e.message)) }
    finally { replay.disabled = false }
  })
  const like = input('like', 'Normal return')
  const search = styled('button', 'primary', 'Explain')
  const separate = input('separate', '')
  separate.type = 'checkbox'
  const form = styled('form', 'line', replay, el('label', 'Match call ID ', like),
    el('label', separate, ' Find separate contrasts (up to 48 trials)'), search)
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
    if (separate.checked) params.separate = 'true'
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
  if (report.limits.mode === 'SEPARATE') {
    section.append(heading('Separate contrasts'), note(report.summary))
    for (const c of report.contrasts) {
      const trial = report.trials[c.trialIndex]
      section.append(el('h3', 'Trial ' + (c.trialIndex + 1) + ' · ' + c.ruling +
        (c.minimal ? ' · one-minimal' : ' · minimality unconfirmed') +
        (c.trialIndex === report.bestIndex ? ' · selected' : '')),
        changes(c.changes, 'This call', 'Changed'),
        line('Outcome then', el('strong', outcome(trial.replay.outcome))))
    }
    section.append(note(report.testimony))
    if (best) section.append(el('h3', 'Selected trial ' + (report.bestIndex + 1)))
  } else if (best) {
    section.append(el('h3', 'Smallest change found'), changes(report.changes, 'This call', 'Changed'),
      line('Outcome then', el('strong', outcome(best.replay.outcome))))
  }
  section.append(styled('dl', 'strength',
    el('dt', 'What was observed'), el('dd', strengthText[report.strength] || report.strength),
    el('dt', 'Search result'), el('dd', statusText[report.status] || report.status)))
  if (best) section.append(heading('Independent check'), report.accepted
    ? styled('p', 'accepted', 'Accepted. A separate checker reran the trials with observed results in a fresh worker and verified the claims.')
    : warn('Not accepted. The separate checker does not support everything listed above.'), fold('Checker report', el('pre', report.check)))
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
    const seen = t.replay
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

// Which program and methods the user is choosing. Kept while moving between screens.
let choice = null
const patternOf = m => m.className + '#' + m.name + m.descriptor

function live(state) {
  const section = el('section', el('h1', 'Live'))
  const feedback = el('div')
  feedback.setAttribute('role', 'alert')
  const act = (action, params = () => ({}), then = render) => async event => {
    event.target.disabled = true
    feedback.replaceChildren()
    try { await then(await api(action, params(), true)) }
    catch (e) { feedback.replaceChildren(warn(e.message)); event.target.disabled = false }
  }
  if (state.pid) return recording(state, section, feedback, act)
  if (!choice || !state.machines.some(m => m.pid === choice.pid)) {
    choice = null
    const body = el('tbody')
    for (const m of state.machines)
      body.append(el('tr', el('td', m.pid), el('td', el('code', m.name || 'unnamed')),
        el('td', button('Choose methods', () => { choice = {...m, patterns: new Set()}; render() }))))
    section.append(note('Choose a running Java program. It keeps running and does not need a restart.'), state.machines.length
      ? el('table', el('thead', el('tr', ...['PID', 'Program', ''].map(t => el('th', t)))), body)
      : note('No other Java programs found for this user.'), button('Refresh', render))
    return section
  }
  const chosen = el('div')
  const start = styled('button', 'primary', 'Start recording')
  start.onclick = act('record', () => ({pid: choice.pid, patterns: [...choice.patterns].join('\n')}), () => { choice = null; return render() })
  function show() {
    start.disabled = !choice.patterns.size
    chosen.replaceChildren(...[...choice.patterns].map(p =>
      line(button('Remove', () => { choice.patterns.delete(p); show() }), el('code', p))))
  }
  show()
  section.append(line('Program', el('strong', 'PID ' + choice.pid), el('code', choice.name),
      button('Choose another program', () => { choice = null; render() })),
    note('Recording runs inside the chosen program and saves the values its methods see. Record only programs you are allowed to inspect.'),
    feedback, heading('Methods to record'), chosen, line(start),
    finder(choice.pid, p => { choice.patterns.add(p); show() }))
  return section
}

function finder(pid, add) {
  const search = input('search', 'Class or method, or a pattern such as shop.Cart#*')
  search.size = 50
  const found = el('div')
  let latest = 0
  async function look() {
    const mine = ++latest
    try {
      const {total, methods} = await api('methods', {pid, text: search.value.trim()})
      if (mine !== latest) return
      found.replaceChildren(...methods.map(m => line(button('Add', () => add(patternOf(m))), el('code', method(m)))),
        total > methods.length ? note(number(total - methods.length) + ' more. Narrow the search to see them.')
          : total ? '' : note('Nothing in the class path matches. A pattern still works for classes loaded in other ways.'))
    } catch (e) { if (mine === latest) found.replaceChildren(warn(e.message)) }
  }
  search.oninput = look
  look()
  const typed = button('Add as pattern', () => {
    if (/^[^#\s]+#[^#\s]+$/.test(search.value.trim())) add(search.value.trim())
    else found.replaceChildren(warn('Write a pattern as class#method. * stands for any characters.'))
  })
  return el('div', heading('Find methods'), line(el('label', 'Search', search), typed), found)
}

function recording(state, section, feedback, act) {
  const finish = styled('button', 'primary', 'Finish and open recording')
  finish.onclick = act('finish', undefined, async finished => {
    session = undefined
    picked.clear()
    offset = 0
    if (finished.problems.length) {
      sessionBar((session = await api('session')).coverage)
      section.replaceChildren(el('h1', 'Recording finished with problems'), ...finished.problems.map(p => warn(p)), link('Open recording', 'calls'))
    } else location.hash = 'calls'
  })
  section.append(line(styled('strong', 'recording', 'Recording PID ' + state.pid), 'to', el('code', state.trace), finish), feedback)
  if (state.failed.length) section.append(warn(el('strong', 'Not recorded'),
    ...state.failed.map(f => el('div', el('code', method(f.method)), ' · ', f.reason))))
  if (state.waiting.length) section.append(note('Waiting for a class to load: ' + state.waiting.join(', ')))
  section.append(heading('Recorded methods'), ...state.installed.map(m =>
    line(button('Remove', act('remove', () => ({patterns: patternOf(m)}))), el('code', method(m)))))
  if (!state.installed.length) section.append(note('None yet.'))
  section.append(finder(state.pid, p => api('add', {patterns: p}, true).then(render, e => feedback.replaceChildren(warn(e.message)))))
  return section
}

const screens = {
  calls: async () => {
    if (!session.coverage) return el('section', el('h1', 'Calls'), note('No recording is open. Record a running program under ', link('Live', 'live'), ', or start with: autodebugger ui <trace>'))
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
