"""One recorded call and what two versions do with it, as text for a person.

Objects are numbered where they appear first; `see #3` is the same object again.
"""
import difflib
import json
import struct


BOXES = {f"java.lang.{n}" for n in ("Integer", "Long", "Short", "Byte", "Double", "Float", "Boolean", "Character")}


def primitive(value):
    bits, kind = int(value["bits"]), value["type"]
    if kind == "BOOLEAN":
        return "true" if bits else "false"
    if kind == "CHAR":
        return repr(chr(bits & 0xFFFF))
    if kind == "FLOAT":
        return repr(struct.unpack(">f", struct.pack(">I", bits & 0xFFFFFFFF))[0])
    if kind == "DOUBLE":
        return repr(struct.unpack(">d", struct.pack(">Q", bits & 0xFFFFFFFFFFFFFFFF))[0])
    return str(bits)


class Graph:
    """The objects of one state."""

    def __init__(self, snapshot):
        self.snapshot, self.numbers = snapshot, {}

    def simple(self, value):
        """Text of a value that has no parts worth a line of their own, or None."""
        if value["tag"] == "Null":
            return "null"
        if value["tag"] == "Primitive":
            return primitive(value)
        node = self.snapshot["nodes"][value["node"]]
        if node["tag"] == "Text":
            return json.dumps(node["value"], ensure_ascii=False)
        if node["tag"] == "EnumConstant":
            return node["constant"]
        if node["tag"] == "Instance" and node["type"] in BOXES:
            return primitive(node["fields"][0]["value"])
        return None

    def lines(self, label, value, depth):
        """The value and all it leads to, one line per field."""
        start = "  " * depth + label + " = "
        text = self.simple(value)
        if text is not None:
            return [start + text]
        node = self.snapshot["nodes"][value["node"]]
        if value["node"] in self.numbers:
            return [start + f"see #{self.numbers[value['node']]}"]
        self.numbers[value["node"]] = number = len(self.numbers) + 1
        parts = self.parts(node)
        what = node.get("type") or node.get("createdIn", "") + " lambda"
        if parts is None:
            rest = {k: v for k, v in node.items() if k not in ("tag", "type")}
            return [start + f"{what} #{number} {node['tag']} {json.dumps(rest)}"]
        result = [start + f"{what} #{number}" + ("" if parts else " (empty)")]
        for name, part in parts:
            result += self.lines(name, part, depth + 1)
        return result

    def parts(self, node):
        if node["tag"] == "Instance":
            fields = {f["name"]: f["value"] for f in node["fields"]}
            if node["type"] == "java.util.ArrayList" and fields["elementData"]["tag"] == "Ref":
                array = self.snapshot["nodes"][fields["elementData"]["node"]]
                if array["tag"] == "Array":
                    size = int(fields["size"]["bits"])
                    return [(f"[{i}]", e) for i, e in enumerate(array["elements"][:size])]
            return [(f["name"], f["value"]) for f in node["fields"]]
        if node["tag"] == "Array":
            return [(f"[{i}]", e) for i, e in enumerate(node["elements"])]
        if node["tag"] == "Hashed":
            result = []
            for i, entry in enumerate(node["entries"]):
                key = self.simple(entry["key"])
                if key is not None:
                    result.append((f"[{key}]", entry["value"]))
                    continue
                result += [(f"key {i}", entry["key"]), (f"value {i}", entry["value"])]
            return result
        return None

    def roots(self):
        result = []
        for i, root in enumerate(self.snapshot["roots"]):
            result += self.lines("receiver" if i == 0 else f"argument {i}", root, 0)
        for field in self.snapshot["statics"]:
            result += self.lines(f"static {field['declaringClass']}.{field['name']}", field["value"], 0)
        return result


def behaviour(observation):
    if observation["tag"] != "Observed":
        return ["The tool could not run this call: " + str(observation.get("reason", observation["tag"]))[:2000]]
    outcome = observation["outcome"]
    if outcome["tag"] == "Threw":
        graph = Graph(outcome["throwable"])
        lines = ["It threw"] + graph.lines("exception", outcome["throwable"]["roots"][0], 0)
    elif outcome["tag"] == "Returned" and outcome["result"]["roots"]:
        graph = Graph(outcome["result"])
        lines = ["It returned"] + graph.lines("result", outcome["result"]["roots"][0], 0)
    else:
        lines = ["It returned without a value" if outcome["tag"] == "Returned" else "It did not finish"]
    return lines + ["", "Afterwards"] + Graph(observation["after"]).roots()


def call_text(example):
    method = example["method"]
    old, new = behaviour(example["old"]), behaviour(example["proposed"])
    difference = list(difflib.unified_diff(old, new, "old program", "new program", n=1, lineterm=""))
    first = example.get("difference")
    missing = [s for s, seen in (("old", example["old"]), ("new", example["proposed"])) if seen["tag"] != "Observed"]
    if missing:  # comparing an answer with the lack of one says nothing
        difference = [f"Unknown. In the {' and the '.join(missing)} program the tool could not run this call."]
    if not difference:
        difference = ["Nothing. The new program does the same as the old one."]
        if first:
            difference = [f"Only {first['path']}: {first['before']} before, {first['after']} now"]
    return "\n".join([
        f"Method: {method['className']}#{method['name']}{method['descriptor']}", "",
        "== What differs ==", *difference, "",
        "== Before the call ==", *Graph(example["before"]).roots(), "",
        "== Old program ==", *old, "", "== New program ==", *new, ""])
