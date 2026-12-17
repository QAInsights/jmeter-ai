## Feather Wand - JMeter AI Agent v4.0.7

### What's new

- **Feather Wand Free, now monthly.** Free includes 25 chat messages per month (resets on the 1st) plus a separate 10-turn Guided First Run Agent Mode demo that does not spend your monthly messages. When Free is available, the guided first run can start at the target step in one click, and quota messages now distinguish monthly, guided, and per-network limits. (#376, #377)
- **In-plugin update badge.** A pill next to the version label appears when a newer Feather Wand release is available; clicking it opens the release notes and update instructions. (#376, #377)
- **Share with team.** A new session-menu item copies one-command install instructions to the clipboard for Slack or Teams. Transcript exports and Fix Reports gain a "Generated with Feather Wand" footer linking to jmeter.ai, opt-out via `jmeter.ai.share.attribution.enabled=false`, and the attribution stays outside unfinished code fences. (#374)
- **MCP server discovery and auto-start.** The session menu gains an MCP Server entry, the MCP dialog adds VS Code and Windsurf setup tabs alongside Claude Code, Cursor, and Codex, and a new "Start automatically when JMeter launches" option persists to user.properties. (#377)
- **Testimonial raffle.** The testimonial action now mentions a raffle for a free 1-year JetBrains license. (#378)

### Improvements and fixes

- **Provider request compatibility.** Google tool declarations omit empty parameter schemas and the model list filters to generateContent-capable models (default now gemini-3.5-flash-lite); Anthropic adaptive-thinking detection and temperature gating are corrected; reasoning-effort selection for toggleable OpenAI-compatible models is fixed; and Free errors are classified properly (quota as rate limit, oversized conversations as bad request). (#371)
- **DeepSeek Agent Mode.** Reasoning content is replayed in the agent history so DeepSeek can continue multi-step runs, and terminal outcome telemetry is recorded once per run with failed fallbacks counted as errors. (#368)
- **Guided First Run and provider setup.** Hardened guided-run recovery, wrapped Free provider description, and the panel minimum refreshes after header density changes. (#377)
- **Saved sessions and text polish.** Loading older sessions strips the legacy reverted-request prefix, and em dashes are removed from user-visible text. (#378)
- **README.** Added a GitHub downloads badge, led with Feather Wand Free, and added a one-command installer section. (#370, #372, #373)

[Full comparison with v4.0.6](https://github.com/QAInsights/jmeter-ai/compare/v4.0.6...v4.0.7)