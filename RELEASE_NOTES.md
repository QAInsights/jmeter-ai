## Feather Wand - JMeter AI Agent v4.0.8

### What's new

- **Connectors for the Agent.** A new Connectors window (More actions > Connectors) lets the Agent use external MCP servers, with presets for Grafana, GitHub, Slack and Jira plus custom servers started by command or reached by URL. After a load test, the Agent can read the exact run window and query your observability data for that period to explain a latency or error rise. Read-only tools are on by default; write tools are off by default and ask before each call (Don't allow, Allow once, Always allow this tool). Connector tools are available in Agent Mode only, and tokens are stored in `user.properties` like provider API keys. (#385, #386, #387, #392, #394)
- **Agent questions with interactive cards.** When the Agent needs information from you, it asks with a card in the transcript: buttons, checkboxes, free text, or several questions at once. The same run continues with your answers, and skipping lets it continue on a stated best guess. (#381, #382)
- **Import OpenAPI, Swagger and HAR files.** Attach an OpenAPI 3.0 or 3.1 or Swagger 2.0 description (JSON or YAML) or a HAR recording in Agent Mode, and the Agent adds its requests as HTTP Request samplers through Plan review. Cookie headers are not copied, and Authorization, API key and token headers become JMeter variables. OpenAPI 3.1 schema examples and `const` values are used for request bodies. (#383, #384)
- **Suggested next message.** After a reply, the empty chat input shows the model's suggested next message in grey. Tab or Right arrow accepts it as editable text, Esc dismisses it, and typing ignores it. Switch it off with Settings > Suggest next message. (#390, #391)
- **Message history in the chat input.** In an empty input, Up and Down step through the messages you sent in the current conversation, so you can send one again or edit it first. Reopening a saved conversation brings its messages back. (#393)

### Improvements and fixes

- **More actions menu.** The menu opens inside the JMeter window instead of past its right edge. (#388)
- **Chat input.** The input starts three rows tall instead of two. (#388)
- **Connectors window.** Opens at the Connect a provider size, shows setup help and a guide link for each connector, and shows the Grafana, Slack and Jira logos in their brand colors. (#392, #394)
- **README.** Documents question cards, spec and HAR import, Connectors and Suggested next message, and the new configuration properties. (#379, #382, #384, #392)

[Full comparison with v4.0.7](https://github.com/QAInsights/jmeter-ai/compare/v4.0.7...v4.0.8)
