// Runs the proven checker on evidence. One JSON object per line: a claim, written once for each
// behaviour that could witness it, and the trials. Arrays are Bend lists, objects are Bend
// constructors named by "$". If `gaps` is true, the states may have gaps.
import { readFileSync, writeFileSync } from "node:fs";
import { pathToFileURL } from "node:url";

const [model, input, output] = process.argv.slice(2);
const { default: bend } = await import(pathToFileURL(model).href);

const nil = { $: "Nil" };
function toBend(json) {
  if (Array.isArray(json))
    return json.map(toBend).reduceRight((tail, head) => ({ $: "Con", head, tail }), nil);
  if (json === null || typeof json !== "object") return json;
  return Object.fromEntries(Object.entries(json).map(([key, value]) => [key, toBend(value)]));
}

// The model expects trials in its own canonical numbering, which `state` produces.
const canonical = (call, state) =>
  bend.state({ $: "Change", call: { ...call, before: state }, imported: nil, edits: nil });

const lines = readFileSync(input, "utf8").split("\n").filter((line) => line !== "");
const results = lines.map((line) => {
  const { gaps, claims, trials } = JSON.parse(line);
  const check = gaps ? bend.check_with_gaps : bend.check;
  const seen = toBend(trials);
  for (let at = seen; at.$ === "Con"; at = at.tail)
    at.head = { ...at.head, state: canonical(at.head.call, at.head.state) };
  const answers = claims.map((claim) => check(toBend(claim), seen));
  if (!answers.every((answer) => typeof answer === "boolean")) throw new Error("not a boolean");
  return answers.includes(true);
});
writeFileSync(output, results.join("\n") + "\n");
