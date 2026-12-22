// Recorded strings only enter the document as text nodes.
export function el(tag, ...children) {
  const node = document.createElement(tag)
  node.append(...children)
  return node
}

export function styled(tag, name, ...children) {
  const node = el(tag, ...children)
  node.className = name
  return node
}

export function fold(title, ...children) {
  return el('details', el('summary', title), ...children)
}

const letters = {Z: 'boolean', B: 'byte', S: 'short', C: 'char', I: 'int', J: 'long', F: 'float', D: 'double', V: 'void'}

// Reads one JVM type, such as [I or Ljava/lang/String;, as it is written in Java source.
function javaType(code) {
  const element = code.replace(/^\[+/, '')
  const name = letters[element] || element.replace(/^L(.*);$/, '$1').replaceAll('/', '.')
  return name + '[]'.repeat(code.length - element.length)
}

export function signature(m) {
  // A pattern that matched nothing has no real descriptor.
  if (m.descriptor === '(*)') return m.className + '#' + m.name
  const match = m.descriptor.match(/^\((.*)\)(.+)$/)
  if (!match) return m.className + '#' + m.name + m.descriptor
  const [, parameters, returned] = match
  const types = parameters.match(/\[*(?:L[^;]+;|.)/g) || []
  return m.className + '#' + m.name + '(' + types.map(javaType).join(', ') + ') → ' + javaType(returned)
}

function primitive({type, bits}) {
  const data = new DataView(new ArrayBuffer(8))
  data.setBigInt64(0, BigInt(bits))
  switch (type) {
    case 'BOOLEAN': return bits === '0' ? 'false' : 'true'
    case 'BYTE': return data.getInt8(7)
    case 'SHORT': return data.getInt16(6)
    case 'INT': return data.getInt32(4)
    case 'LONG': return bits
    case 'CHAR': return JSON.stringify(String.fromCharCode(data.getUint16(6)))
    default: {
      const x = type === 'FLOAT' ? data.getFloat32(4) : data.getFloat64(0)
      return Number.isNaN(x) ? 'NaN (bits ' + bits + ')' : Object.is(x, -0) ? '-0' : x
    }
  }
}

function value(v, snapshot) {
  if (v == null) return '—'
  if (typeof v === 'string') return JSON.stringify(v)
  if (v.tag === 'Null') return 'null'
  if (v.tag === 'Primitive') return primitive(v) + ' ' + v.type.toLowerCase()
  if (v.tag === 'Entry') return value(v.key) + ' → ' + value(v.value)
  if (!snapshot) return 'plan ref ' + v.node
  const n = snapshot.nodes[v.node]
  let detail = n.type?.startsWith('[') ? javaType(n.type) : n.type
  switch (n.tag) {
    case 'Text': detail = JSON.stringify(n.value); break
    case 'ClassLiteral': detail = n.named + '.class'; break
    case 'StaticConstant': detail += ' ' + n.declaringClass + '::' + n.field; break
    case 'Opaque': detail += ' · missing · ' + n.reason; break
    case 'EnumConstant': detail += '.' + n.constant; break
    case 'Array': detail += ' · length ' + n.elements.length; break
    case 'Hashed': detail += ' · entries ' + n.entries.length; break
  }
  return '@' + v.node + ' ' + detail
}

function slots(n) {
  if (n?.fields) return n.fields.map(f => [(f.declaringClass === n.type ? '' : f.declaringClass + '::') + f.name, f.value])
  if (n?.elements) return n.elements.map((v, i) => ['[' + i + ']', v])
  if (n?.entries) return n.entries.flatMap((e, i) => [['[' + i + '].key', e.key], ['[' + i + '].value', e.value]])
  return []
}

function roots(s, result) {
  if (!s) return []
  return [
    ...s.roots.map((v, i) => [result ? 'result' : i ? 'arg[' + (i - 1) + ']' : 'receiver', v]),
    ...s.statics.map(f => ['static[' + f.declaringClass + '::' + f.name + ']', f.value])
  ]
}

function graph(s, result) {
  const first = roots(s, result)
  const count = new Map()
  function note([, v]) {
    if (v.tag === 'Ref') count.set(v.node, (count.get(v.node) || 0) + 1)
  }
  first.forEach(note)
  s?.nodes.forEach(n => slots(n).forEach(note))
  return {s, count, children: first}
}

function cell(side, v, ancestors) {
  const cycle = ancestors.includes(v?.node)
  const shared = side.count.get(v?.node) > 1
  const label = value(v, side.s) + (cycle ? ' · cycle' : shared ? ' · shared' : '')
  const node = v?.tag === 'Ref' && !cycle ? side.s.nodes[v.node] : null
  return {label, node, ancestors: node ? [...ancestors, v.node] : ancestors}
}

// Expand corresponding slots together. The edit plan above the tree accounts for shifts and aliasing.
export function tree(left, right, result = false) {
  const sides = [graph(left, result)]
  if (right !== undefined) sides.push(graph(right, result))
  const holder = styled('div', 'tree')
  function level(parent, groups, paths, depth) {
    const maps = groups.map(group => new Map(group))
    const names = [...new Set(groups.flatMap(group => group.map(([name]) => name)))]
    let pos = 0
    function more() {
      const end = Math.min(names.length, pos + 100)
      for (; pos < end; pos++) {
        const name = names[pos]
        const cells = sides.map((side, i) => cell(side, maps[i].get(name), paths[i]))
        const row = styled('span', 'slots', el('b', name), ...cells.map(c => el('span', c.label)))
        row.style.setProperty('--depth', depth)
        if (!cells.some(c => c.node?.fields?.length || c.node?.entries?.length || c.node?.elements?.length)) {
          parent.append(styled('div', 'leaf', row))
          continue
        }
        const body = el('div')
        const branch = fold(row, body)
        branch.addEventListener('toggle', () => {
          if (branch.open && !body.childElementCount)
            level(body, cells.map(c => slots(c.node)), cells.map(c => c.ancestors), depth + 1)
        })
        parent.append(branch)
      }
      if (pos < names.length) {
        const button = el('button', 'Show next ' + Math.min(names.length - pos, 100))
        button.onclick = () => { button.remove(); more() }
        parent.append(button)
      }
    }
    more()
    if (!names.length) parent.append(el('p', 'No values recorded'))
  }
  level(holder, sides.map(g => g.children), sides.map(() => []), 0)
  return holder
}

export function changes(edits, a, b) {
  if (!edits.length) return el('p', 'No differences in the recorded state.')
  const body = el('tbody')
  for (const e of edits) {
    const kind = e.action || (e.from == null ? 'insert' : e.to == null ? 'remove' : 'change')
    body.append(el('tr', el('td', el('code', e.path)), el('td', kind),
      el('td', el('code', value(e.from))), el('td', el('code', value(e.to)))))
  }
  const block = el('div', el('table', el('thead', el('tr', ...['Path', 'Edit', a, b].map(t => el('th', t)))), body))
  if (block.textContent.includes('plan ref'))
    block.append(el('p', 'Plan references number the original graph in breadth-first order, then new objects. Tree IDs are local to each snapshot.'))
  return block
}

export function outcome(o) {
  if (o.tag === 'Threw') return 'Threw ' + o.type
  if (o.tag === 'Unfinished') return 'Unfinished · outcome unknown'
  return 'Returned ' + (o.result.roots.length ? value(o.result.roots[0], o.result) : 'void')
}

export function result(o) {
  return o.throwable || o.result || null
}
