# Chat streaming text fidelity

The chat stream uses named SSE events. `token` event data is plain text; `refs` and `tool` remain JSON payloads, and `run`, `stopped`, and `error` retain their existing event names and meanings.

The server normalizes token CRLF and bare CR line endings to LF, then prefixes one U+0020 to every logical line before passing the token to Spring's SSE serializer. This is an SSE formatting space: the browser-side parser removes exactly one optional U+0020 after each `data:` prefix, then joins all `data:` fields in an event with LF. All remaining spaces, tabs, blank lines, and terminal newlines are token content.

The browser parser accepts LF and CRLF framing, including frames split across byte chunks. It does not trim token content, alter control payloads, change cancellation/history behavior, or treat an incomplete event at EOF as complete. `[DONE]` is still recognized only as the exact assembled data value.

The paired server and client behavior is required for full fidelity. Older server output did not add the formatting space, so an old frame cannot distinguish a real leading U+0020 from the SSE formatting space; already ambiguous leading whitespace in old streams cannot be reconstructed.
