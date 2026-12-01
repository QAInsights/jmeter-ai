## Feather Wand - JMeter AI Agent v4.0.2

### What's new

- **Parameterize this.** A deterministic CSV parameterization workflow with precise, atomic replacements, safe CSV reuse, and undo through Feather Wand chat. (#243)
- **Parameterize in Agent Mode and MCP.** The same deterministic parameterization is available as an Agent Mode and MCP tool. (#244)
- **AI sample rows.** The Parameterize dialog can generate private AI sample rows, validated against inferred numeric and boolean types. (#245)
- **Rich composer.** Links and element mentions render as pills with official vector icons, hover details, and click-to-navigate, in a compact auto-growing shell. (#293)
- **Composer undo.** Undo and redo route to chat when the text history is empty, and composer drafts are preserved when dispatching menu commands. (#247)
- **P95 Bench welcome card.** A new welcome card links to P95 Bench and stays visible on new chat, and the composer resizes with the chat panel. (#295)
- **Header actions.** What's new and testimonial actions in the Feather Wand header, with theme-aware icons. (#291, #292)
- **OpenAI Responses API.** Agent Mode uses the Responses API for OpenAI reasoning models with follow-up turns; custom gateways stay on chat completions. (#285)
- **Plan import tool.** The new import_plan_content tool imports JMX plan content, rejects plan fragments, and restores the current plan when imports fail. (#283)

### Improvements and fixes

- **Agent completion.** The Agent is told how to finish, save, and set ramp-up, nudged to apply raw JMX plans, and respects declined tool confirmations. (#281, #284)
- **Element creation.** Agent-added elements are created with JMeter GUI defaults and placement checks, and controller GUI class mappings are corrected for JMeter 5.6.3. (#279, #280)
- **Agent property tools.** Property list keys and schema aliases are normalized, malformed list edits are rejected, and list callers are pointed to the scalar property updater. (#288)
- **Telemetry.** Aggregate token usage reporting covers CLI chat and Gemini reasoning tokens, with capped pending totals. (#277)
- **Browser launch.** Linux tries the browser fallback after a Desktop launch failure. (#295)

[Full comparison with v4.0.1](https://github.com/QAInsights/jmeter-ai/compare/v4.0.1...v4.0.2)