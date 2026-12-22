# Local server

The installed [CLI](../cli/README.md) starts one server per invocation on a random IPv4 loopback
port. A single-use launch URL redirects to a random session path and sets a path-scoped HttpOnly,
SameSite=Strict cookie. Requests must use the exact Host. Any Origin must match, and POST always
requires it. Only the four bundled assets are readable. The API takes IDs and filters, never paths.
Keep the launch URL and cookie private. A malicious local process with access to your account is
outside this protection.

Routes are relative to the redirect location. Responses are JSON. Variant records have a
`tag`, absent optionals are null, and Java longs are decimal strings. Pass parameters in the
query string. POST requests have empty bodies.

| Method | Route | Parameters |
| --- | --- | --- |
| GET | api/session | None |
| GET | api/calls | Optional method, outcome, thread, text, limit, offset |
| GET | api/call | id |
| GET | api/compare | id, other |
| POST | api/replay | id |
| POST | api/explain | id, optional like and separate=true |
| GET | api/live | None |
| GET | api/methods | pid, optional text |
| POST | api/record | pid, patterns (one or more) |
| POST | api/add, api/remove | patterns |
| POST | api/finish | None |

By default `explain` seeks one contrast. Pass `separate=true` to keep searching after a flip.
The `contrasts` array lists each change with its zero-based `trialIndex`, group of edits,
minimality flag and checker ruling. The existing `bestIndex`, `changes`, `status` and `strength`
describe the selected contrast. For separate searches, `stop`, `donors` and `testimony` describe
the limits reached by the search. No checker ruling certifies the absence of other changes.

## Live recording

`Live` drives the [recorder](../agent/README.md) directly and owns one recording at a time. The
method list comes from the class path of the chosen program and loads none of its classes.
`finish` restores the program, closes the trace and opens it, with the class path of the program
for replay. Recordings go to the current folder unless `ui --recordings DIR` is given.
