import { readFileSync, writeFileSync } from "node:fs";
import { pathToFileURL } from "node:url";

const [model, input, output] = process.argv.slice(2);
const { default: bend } = await import(pathToFileURL(model).href);
const list = (items) => items.reduceRight((tail, head) => ({ $: "Con", head, tail }), { $: "Nil" });
const tag = (name) => ({ $: name.toLowerCase().replace(/(^|_)([a-z])/g, (_, gap, letter) => letter.toUpperCase()) });
const results = readFileSync(input, "utf8").trim().split("\n").map(line => {
  const [meta, ...items] = line.split(";");
  const [head, known, base, to, w, a, t] = meta.split(" ");
  const rows = items.map(s => {
    const [call, d, p, h, approved] = s.split(" ");
    return { $: "Row", call: Number(call), compared: tag(d), permitted: tag(p),
      contracts: tag(h), approved: approved === "true" };
  });
  const result = bend.decide(Number(head), list(known ? known.split(",").map(Number) : []),
    { $: "Report", base: Number(base), to: Number(to), not_weaker: tag(w),
      weakening_approved: a === "true", teeth: tag(t), rows: list(rows) });
  if (result.$ === "Accept") return "ACCEPT";
  if (result.$ !== "Stop") throw new Error(JSON.stringify(result));
  return result.why.$.replace(/([a-z])([A-Z])/g, "$1_$2").toUpperCase()
    + (result.why.call === undefined ? "" : " " + result.why.call);
});
writeFileSync(output, results.join("\n") + "\n");
