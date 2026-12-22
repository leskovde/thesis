// Runs the proven Bend model on snapshots. One snapshot per line, as numbers:
//   nodes { label values } roots statics { name value }
// where lists start with their length and a value is 0 (null), 1 code or 2 node.
import { readFileSync, writeFileSync } from "node:fs";
import { pathToFileURL } from "node:url";

const [model, input, output] = process.argv.slice(2);
const { default: bend } = await import(pathToFileURL(model).href);

const toBend = (items) =>
  items.reduceRight((tail, head) => ({ $: "Con", head, tail }), { $: "Nil" });
const fromBend = (list) => {
  const items = [];
  for (; list.$ === "Con"; list = list.tail) items.push(list.head);
  if (list.$ !== "Nil") throw new Error(`not a list: ${list.$}`);
  return items;
};

function parse(line) {
  const numbers = line.split(" ").map(Number);
  let at = 0;
  const next = () => numbers[at++];
  const list = (item) => Array.from({ length: next() }, item);
  const value = () => {
    const tag = next();
    if (tag === 0) return { $: "Null" };
    return tag === 1 ? { $: "Prim", code: next() } : { $: "Ref", node: next() };
  };
  const snapshot = {
    $: "Snapshot",
    nodes: toBend(list(() => ({ $: "Node", label: next(), values: toBend(list(value)) }))),
    roots: toBend(list(value)),
    statics: toBend(list(() => ({ $: "Static", name: next(), value: value() }))),
  };
  if (at !== numbers.length) throw new Error(`malformed line: ${line}`);
  return snapshot;
}

function print(snapshot) {
  const list = (items, item) => [items.length, ...items.flatMap(item)];
  const value = (v) => {
    if (v.$ === "Null") return [0];
    if (v.$ === "Prim") return [1, v.code];
    if (v.$ === "Ref") return [2, v.node];
    throw new Error(`not a value: ${v.$}`);
  };
  return [
    ...list(fromBend(snapshot.nodes), (n) => [n.label, ...list(fromBend(n.values), value)]),
    ...list(fromBend(snapshot.roots), value),
    ...list(fromBend(snapshot.statics), (s) => [s.name, ...value(s.value)]),
  ].join(" ");
}

const lines = readFileSync(input, "utf8").split("\n").filter((line) => line !== "");
const results = lines.map((line) => {
  const snapshot = parse(line);
  if (bend.well_formed(snapshot) !== true) throw new Error(`not well formed: ${line}`);
  return print(bend.canonical(snapshot));
});
writeFileSync(output, results.join("\n") + "\n");
