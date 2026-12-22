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
| POST | api/explain | id, optional like |
| GET | api/live | None |
| POST | api/attach | pid from the JDK attach list |
| POST | api/start | methods as comma-separated zero-based indices into the attached method list |
| POST | api/stop, api/detach | None |

## Recorder integration

Register one public implementation of `cz.cuni.mff.d3s.autodebugger.server.Recorder` using
`ServiceLoader` on the CLI runtime class path. Launch `autodebugger ui --record-to session.adbg`.
The port owns one session. On attach it must create the named destination exclusively, return
the methods available for probing in stable order, and unwind any partial attachment on failure.
Start and stop control probes within that session. Detach must restore the target and close the trace
even when still recording. The server serializes these operations and requests detach on shutdown.
After detach, open the saved trace with a new CLI invocation.
