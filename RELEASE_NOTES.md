## Feather Wand - JMeter AI Agent v4.1.0

### What's new

- **Headless daemon for IDE integrations.** Run Feather Wand without the JMeter Swing UI so editors can use the same JMeter engine, Chat, Agent Mode, plan review, smoke runs, correlation, providers and MCP tools. The loopback-only server requires a bearer token, validates local origins, exposes authenticated REST and Server-Sent Events endpoints, and provides a Streamable HTTP MCP endpoint.
- **VS Code-ready plan control.** Open, create, save and inspect test plans; edit JSR223 scripts; run smoke tests and Workload Preflight; calculate workloads; apply SLA settings; scan and apply correlations; and manage providers, models, sessions, quick replies, prompt library entries, settings and connectors through local API endpoints.
- **Headless recording.** Start a manual proxy or AI browser recording, add steps, stop the capture and produce a plan without opening the JMeter UI.
- **Startup handshake.** IDE extensions can launch `FeatherWandDaemonMain` directly, while source checkouts include `scripts/run-daemon.sh`. Read one JSON line with the port, bearer token, REST URL, MCP URL and Feather Wand version. The daemon shuts down cleanly on request or when its parent process closes stdin.

### Improvements and fixes

- **Quick reply drafts.** Press **Shift+Space** while the pointer is over a quick reply to add it to your draft, even when you are still typing in the composer. Feather Wand consumes the shortcut without adding a stray space.
- **Aligned action rows.** Copy, Retry, response ratings and quick replies stay vertically centered when narrow panels wrap them onto multiple rows.
- **More reliable next-message suggestions.** Feather Wand accepts a provider's suggestion when the final closing bracket is missing, without hiding legitimate XML examples, CDATA, comments, regex lookbehinds or performance thresholds such as `p95 < 200 ms`.
- **Cleaner Markdown handling.** Code fences nested in lists are recognized correctly, and unfinished XML or code samples stay visible instead of being mistaken for suggestion markup.
- **Recording cleanup.** Retried recordings remove orphaned recording scaffolding, and proxied samplers keep their chronological order.

[Full comparison with v4.0.10](https://github.com/QAInsights/jmeter-ai/compare/v4.0.10...v4.1.0)
