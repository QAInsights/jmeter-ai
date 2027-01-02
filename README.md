<div align="center">

<img src="./images/feather-wand.png" alt="Feather Wand logo" width="140">

# 🪶 Feather Wand

**Build, Debug, and Fix JMeter Tests with AI.**

**25 free chat messages a month and one guided Agent demo. No API key required.**

Check your plan locally with [Workload Preflight](#workload-preflight), extract values from responses or parameterize requests offline.

[![Release](https://img.shields.io/github/v/release/QAInsights/jmeter-ai?logo=github&style=flat-square)](https://github.com/QAInsights/jmeter-ai/releases)
[![Downloads](https://img.shields.io/github/downloads/QAInsights/jmeter-ai/total?logo=github&style=flat-square&label=downloads)](https://github.com/QAInsights/jmeter-ai/releases)
[![PerfAtlas](https://img.shields.io/badge/PerfAtlas-View_Plugin-b0d600?logo=apachejmeter&logoColor=white&style=flat-square)](https://plugins.jmeter.ai/plugin/feather-wand-jmeter-ai-agent/)
[![License](https://img.shields.io/badge/license-MIT-green?style=flat-square)](LICENSE)
[![Stars](https://img.shields.io/github/stars/QAInsights/jmeter-ai?style=flat-square&logo=github)](https://github.com/QAInsights/jmeter-ai)

<p>
  <a href="https://jmeter-plugins.org/?search=feather-wand-jmeter-ai-agent">
    <picture>
      <source media="(prefers-color-scheme: dark)"
              srcset="https://jmeter-plugins.org/img/badges/jmeter-plugins-manager-store-dark.svg">
      <img src="https://jmeter-plugins.org/img/badges/jmeter-plugins-manager-store-light.svg"
           alt="Download from JMeter Plugins Manager" width="280" height="56">
    </picture>
  </a>
</p>

[Features](#-features) · [Install](#-installation) · [Configure](#%EF%B8%8F-configuration) · [Commands](#-special-commands) · [Changelog](https://github.com/QAInsights/jmeter-ai/releases)

</div>

## 🚀 Start in three steps

1. In JMeter, open **Options > Plugins Manager > Available Plugins**, search for **feather wand**, select it and click **Apply Changes and Restart JMeter**. No Plugins Manager? Use the [one-command installer](#one-command-installer-no-plugins-manager-needed).
2. Click the feather in JMeter's toolbar.
3. Ask a question, or choose **Guided first run** from the **Feather Wand** menu, then choose **Run demo** to watch the agent build and run a small test plan.

You need Apache JMeter 5.6.3 or newer on Java 17 or newer. Check with `java -version`.

> 🔒 Feather Wand sends one anonymous usage ping a day. It never includes prompts, keys or test plan content. [See what is collected and how to turn it off](#-privacy-and-telemetry).

<div align="center">

<img src="./images/feather-wand-agent-demo.gif" alt="Feather Wand opens in JMeter, shows Settings, then switches to Agent view to build and review a five-user shopping flow." width="800">

<sub>In this one-minute demo, Feather Wand turns one prompt into a JMeter plan for five users to browse products, view an item and add it to the cart.</sub>

**Docked panel**

<img src="./images/Feather-Wand-AI-Agent-JMeter.png" alt="Feather Wand Agent Mode in JMeter showing a passed smoke test for jmeter.ai with an HTTP 200 assertion and zero errors" width="800">

**Agent view with Peek plan**

<img src="./images/feather-wand-agent-view.png" alt="Feather Wand in Agent view with chat history on the left, a passed smoke test in the center and the live JMeter test plan on the right" width="800">

</div>

---

## 📑 Contents

- [Features](#-features)
- [Installation](#-installation)
- [Configuration](#%EF%B8%8F-configuration)
- [Configuration reference](docs/configuration.md)
- [Corporate LLM gateways](#corporate-llm-gateways)
- [ChatGPT / Codex subscriptions](#-using-feather-wand-with-chatgpt--codex)
- [Claude Code subscriptions](#-using-feather-wand-with-claude-code)
- [OpenCode subscriptions](#-using-feather-wand-with-opencode)
- [Modern Chat UI & Model Picker](#-modern-chat-ui--model-picker)
- [Enhanced UI](#-enhanced-ui)
- [Super Key](#%EF%B8%8F-super-key)
- [Special Commands](#-special-commands)
- [Chaos Test](#chaos-details)
- [Agent Mode](#-agent-mode)
- [Connectors](#-connectors)
- [MCP Server](#-feather-wand-as-an-mcp-server)
- [Headless daemon](#-headless-daemon-for-ide-integrations)
- [Streaming](#-streaming-ai-responses)
- [File Attachments](#-file-attachments)
- [Conversation Persistence & Export](#-conversation-persistence--export)
- [Context & Cost Stats](#-context--cost-stats)
- [Suggested Next Message](#-suggested-next-message)
- [Response Chime](#-response-chime)
- [Pets](#-pets)
- [AI CLI Terminal](#-multi-ai-cli-terminal)
- [API Setup](#%EF%B8%8F-api-configuration)
- [Privacy and telemetry](#-privacy-and-telemetry)
- [Roadmap & Issues](#-report-issues)
- [Disclaimer](#%EF%B8%8F-disclaimer)

---

## ✨ Features

| | |
|:---|:---|
| 🤖 **Multi-Model Chat** | Talk to API-backed Claude, OpenAI, Google Gemini, DeepSeek, Ollama, Grok (xAI), OpenRouter, Meta Muse, or AWS Bedrock models, or use a CLI-managed ChatGPT/Codex, Claude Code, or OpenCode account. |
| ⚡ **Real-Time Streaming** | Watch supported API responses appear token-by-token with a **Stop** button to cancel anytime; CLI-backed requests return one completed answer and are cancellable too. |
| 🖥️ **AI CLI Terminal** | Run **Claude Code**, **OpenAI Codex**, **OpenCode**, **Antigravity**, or **Grok CLI** directly in JMeter. This interactive terminal is separate from CLI-backed chat providers. |
| 🎯 **Extract this** | Highlight a value in a View Results Tree response, right-click and pick **Extract this (Feather Wand)**. Feather Wand builds JSON, CSS selector, regex and boundary extractors, runs each one through JMeter's own extractor code against the real response, and offers only the ones that return exactly that value. Pick one, name the variable and it lands under the sampler that produced the response, optionally replacing later hard-coded copies with `${var}`. Works without an API key. |
| 📋 **Parameterize this** | Turn hard-coded values in a selected sampler, controller or Thread Group into CSV variables. Preview candidates, edit variable names and apply locally with no API key. |
| 🧹 **Smart Refactoring** | Right-click in the [JSR223 editor](./images/Feather-Wand-JSR223-Menu.png) to refactor, format, or inject functions with AI. |
| 🔍 **Context-Aware Commands** | `@this`, `@testplan`, `@optimize`, `@lint`, `@wrap`, `@load`, `@chaos`, `@fix`, `@code`, `@usage`, each tailored to your test plan. |
| 📈 **Workload Designer** | Describe sample or message rates, iterations, users and generator hosts. Preview the sampler mix and closed-model load shape, apply JMeter properties and copy a ready CLI command without an AI call. |
| 🧪 **Chaos Test** | Break an app in Kubernetes with Chaos Mesh while your JMeter test runs, and find out whether the SLA held, or how much the app can take before it breaks. Run the load from this machine, JMeter servers or CI, and ask AI to explain the result. Off by default. See [`@chaos` Details](#chaos-details). |
| 🎨 **Enhanced UI** | Give JMeter light and dark modes, 27 JMeter Studio color themes, an accent color, bundled fonts, zoom, tree search and a **Last run** table. Off by default, and it switches on without a restart. See [Enhanced UI](#-enhanced-ui). |
| ⌨️ **Super Key** | Press **Ctrl+K** (**Cmd+K** on macOS) anywhere in JMeter to add elements, run menu actions, jump around the test plan, run Git commands or start a Feather Wand workflow. See [Super Key](#%EF%B8%8F-super-key). |
| 🔔 **Audio Chime** | Optional sound notification when AI finishes responding. |
| 🐾 **Companion Pet** | A draggable animated pet that reacts to your test runs: cheers on success, frowns on failures. Pick from quill, glim, peacock, or monkey, or add up to three of your own. |
| 🤖 **Agent Mode** | AI autonomously edits your test plan through 27 tools with API-backed Claude, OpenAI, Gemini, DeepSeek, Grok, OpenRouter, Meta Muse, or the ChatGPT/Codex, Claude Code, and OpenCode CLI providers. |
| 💬 **Agent questions** | When the agent needs information it cannot read from the plan, it shows a question card with option buttons, checkboxes, and a text field, then continues the same run with your answer. |
| 📥 **API spec and HAR import** | Attach an OpenAPI 3 or Swagger 2 description or a browser `.har` recording in Agent Mode, and the agent adds its requests as HTTP Request samplers through Plan review. See [Import an API spec or HAR](#import-an-api-spec-or-har). |
| 🔗 **Connectors** | Let the agent read Grafana metrics for the exact time a load test ran, and work with GitHub, Slack, Jira or any MCP server, with a confirmation before anything is changed. See [Connectors](#-connectors). |
| 🧩 **Headless daemon** | Run Feather Wand without the Swing UI through a token-authenticated loopback REST, SSE and Streamable MCP service for IDE integrations. See [Headless daemon](#-headless-daemon-for-ide-integrations). |
| ⌨️ **Suggested next message** | After a reply, the chat input shows the message you are most likely to send next in grey. Press **Tab** to use it. See [Suggested Next Message](#-suggested-next-message). |
| 🛠️ **Make it pass** | Run a plan once with one user, let a restricted Agent repair failures, and verify each round with a real JMeter run. |
| **Jev Smart Routing** | Optional TypeSafe Jev (or OpenAI Decisions, OpenRouter Decisions with Microsoft-Decision-1, or local EmbeddingGemma through Ollama) intent routing gives Agent Mode a focused tool pack, with a visible route/confidence card and automatic full-tool fallback. |
| 🔧 **Searchable Model Picker** | Search by model or provider, inspect context/cost/capabilities, pin favorites, reuse recent models, and hide non-chat clutter. |
| ⚙️ **Fully Configurable** | Customize prompts, temperature, tokens, history, CLI timeouts/sandboxing, and more via JMeter properties. |
| 🧠 **Thinking & Effort** | The **Thinking** menu beside the model controls reasoning effort. Reasoning streams into a collapsible *Thoughts* card in the transcript. |
| 📎 **File & Image Attachments** | Attach `jmeter.log`, results (`.jtl`/`.csv`), text files, or paste screenshots/images (`Ctrl+V`/`Cmd+V`, drag-drop) on vision-capable models. Smart digests (percentiles, error breakdowns) for text files on every provider. |
| 💾 **Conversation Persistence** | Chats autosave to `~/.jmeter-ai/sessions/` and can be restored after a JMeter restart. Export any conversation to Markdown or HTML for your test reports. |
| 📊 **Context & Cost Stats** | A live readout shows context-window fill and estimated session cost, using server-reported usage when available and a marked local estimate otherwise. |

---

## 📥 Installation

Install Feather Wand, then open it from the JMeter toolbar. [Feather Wand Free](#feather-wand-free) gives you 25 chat messages a month and one guided Agent demo without an API key.

**Requirements:** Apache JMeter 5.6.3+ running on Java 17 or newer. Feather Wand is compiled for Java 17 (class version 61), although JMeter itself runs on Java 8+. On Java 8 or 11, JMeter cannot load the plugin and its toolbar button will not appear.
Check with `java -version` or in JMeter's `jmeter.log`.

### One-Command Installer *(No Plugins Manager needed)*

Detects `$JMETER_HOME`, checks Java 17+, downloads and SHA-256-verifies the latest JAR into `lib/ext/`, and prints the launch command:

**macOS / Linux:**

```sh
curl -fsSL https://jmeter.ai/install.sh | sh
```

**Windows (PowerShell):**

```powershell
irm https://jmeter.ai/install.ps1 | iex
```

To target a specific JMeter directory or release version:

```sh
curl -fsSL https://jmeter.ai/install.sh | JMETER_HOME=/path/to/apache-jmeter-5.6.3 FEATHER_WAND_VERSION=4.0.6 sh
```

### Plugins Manager *(Recommended)*

```text
1. Install JMeter Plugins Manager → https://jmeter-plugins.org/
2. Restart JMeter
3. Open Plugins Manager → Available Plugins
4. Search for "feather wand"
5. Select it → Apply Changes and Restart JMeter
```

With Plugins Manager installed, run from your JMeter directory on macOS or Linux:

```bash
bin/PluginsManagerCMD.sh install feather-wand-jmeter-ai-agent
```

On Windows, run `bin\PluginsManagerCMD.bat install feather-wand-jmeter-ai-agent`.

### Manual Installation

1. Download the latest JAR from [Releases](https://github.com/QAInsights/jmeter-ai/releases).
2. Drop it into JMeter's `lib/ext` directory.
3. Start or restart JMeter, open Feather Wand from the toolbar, and send a message with [Feather Wand Free](#feather-wand-free). No API key required.

### Windows upgrades and the headless daemon

JMeter and the Feather Wand headless daemon can run at the same time. They only need to be stopped while an installer replaces the plugin JAR, because Windows locks JAR files loaded by running Java processes. Close JMeter and stop the daemon, which is usually owned by your editor extension. Then re-run the installer and start both again.

If JMeter appears to be closed, check for a leftover Java process:

```powershell
Get-CimInstance Win32_Process | Where-Object { $_.Name -in @('java.exe','javaw.exe') -and $_.CommandLine -match 'jmeter|FeatherWandDaemonMain' } | Format-List ProcessId, Name, CommandLine
```

Stop only PIDs whose command line references the JMeter installation you are upgrading. For daemon processes, confirm both that installation path and `FeatherWandDaemonMain`; do not stop a daemon for a different JMeter installation:

```powershell
Stop-Process -Id <PID> -Force
```

### Feather Wand Free

With no other chat provider configured, **Feather Wand Free** is selected automatically:
open Feather Wand and send a message without connecting a provider or entering a key.
It remains in the model picker when you connect your own provider, but does not
replace that provider as the default. You can also select it as the first option in
**Connect a provider**, then click **Use Feather Wand Free**.

- **Chat** includes 25 messages per starter ID each month. The allowance resets on the first day of the month (UTC). Each reply shows how many messages remain.
- **Guided First Run** includes one Agent demo with up to 10 turns, separate from your chat allowance. Choose **Guided first run** in the session menu, then choose **Run demo** (or paste your own URL and click **Build & Run**). Connect a supported provider for ongoing Agent Mode.
- **Shared networks** have a monthly limit of 250 requests per public IP across chat and guided runs. Burst limits and the service-wide budget also apply.

Messages are sent through jmeter.ai to DeepInfra's paid NVIDIA Nemotron model.
DeepInfra [doesn't train on or retain inference prompts](https://docs.deepinfra.com/account/data-privacy).
Requests are processed in memory; DeepInfra logs request metadata, not content.
**Do not include secrets**.
The worker stores quota/usage counts, not message content. Authentication uses a
random UUID persisted separately in `~/.jmeter-ai/starter-id`, not your telemetry
install ID, and works even when telemetry is disabled.

Set `jmeter.ai.starter.enabled=false` in JMeter's `bin/user.properties` to disable
Free entirely. `jmeter.ai.starter.url` overrides the OpenAI-compatible base URL
(default `https://telemetry.jmeter.ai/v1/starter`). Restart after changing properties.

### Run your test plans headless in CI

Feather Wand works in the JMeter GUI. [Chaos Test](#chaos-details) also has its own command for CI. To run the plans it builds in CI or on a load generator, use the [qainsights/jmeter](https://hub.docker.com/r/qainsights/jmeter) Docker image (multi-arch, Java 21, plugins installed at startup with `JMETER_PLUGINS`) or the [PerfAction](https://github.com/marketplace/actions/perfaction-for-jmeter) GitHub Action:

```bash
docker run --rm -v "$PWD:/jmeter" qainsights/jmeter:5.6.3 -n -t test-plan.jmx -l results.jtl -e -o report
```

## ⚙️ Configuration

**Prefer your own provider?** Connect a provider in JMeter:

1. Install the plugin using one of the methods above, then open Feather Wand with the toolbar wand button, **Ctrl+Shift+A** (**⌘⇧A** on macOS), or **Feather Wand > Open Feather Wand** in JMeter's menu bar. The **Feather Wand** menu holds every tool. Actions for one element or one result, such as **Extract this**, stay in the right-click menus.

   Use **Pop out** in the Feather Wand header or **Ctrl+Shift+Y** (**⌘⇧Y** on macOS) to move the panel into its own window. **Dock**, the same shortcut, or closing the window returns it to JMeter. The toolbar wand and **Ctrl+Shift+A** bring the floating window forward. JMeter remembers the window placement and size for the next time you open Feather Wand.

   **Agent view** in the header or **Ctrl+Shift+J** (**⌘⇧J** on macOS) fills the JMeter window with Feather Wand's sidebar and chat. The tree, element editor, toolbar, and log are hidden. The JMeter menu bar stays available for File and Run. **IDE**, the same shortcut, or **Ctrl+Shift+A** returns to the JMeter layout with the panel hidden, docked, or floating as before. Running replies, queued messages, the draft, and agent undo carry across. Switching crossfades the window and slides the Agent / IDE switch; turn on Reduce motion to switch instantly. **Peek plan** shows the live test plan, including unsaved edits, without leaving Agent view, and marks pending review additions, changes, removals, and moves until they are accepted or rejected. Pin it to keep the peek open after sending.
2. Click **Connect a provider** on the welcome screen, or **⋮ → Connect a provider…**.
3. Pick a provider. For API-key providers, paste an **API key**; **Get a key** opens the provider's key page where available. **OpenAI** and **Anthropic Claude** also include a collapsible **Custom endpoint / Gateway** section (Base URL, extra headers, and custom models) for LiteLLM, Azure APIM, Kong, or internal gateways. **Ollama** and **Apple on-device** need no key; **OpenCode**, **ChatGPT / Codex**, and **Claude Code** are CLI options managed by their local CLIs with no API-key field in Feather Wand. Apple on-device appears only on supported Macs.
4. Click **Test connection**, then **Save and connect** (or **Save** for CLI providers). For Apple on-device, use **Use Apple on-device**.
5. Pick a model and use Chat immediately, with no restart needed. Agent Mode requires a supported provider; Ollama, AWS Bedrock, and Apple on-device are chat-only. Settings are saved to JMeter's `bin/user.properties` for you (or your configured `user.properties` path).

Smart routing can also be configured in this dialog. **Stream responses**, **Default agent mode**, **Restore last chat on open** and **Response chime** are in **⋮ → Settings**.

To turn off Feather Wand's activity animations while keeping the status outlines visible, turn on **⋮ → Settings → Reduce motion** or set `jmeter.ai.ui.reduce_motion=true` in JMeter's `user.properties` and restart JMeter.

Chat exports (HTML and Markdown) and Fix Report files and copies include “Generated with Feather Wand - jmeter.ai” by default. To omit it from new exports and anything copied with the Fix Report dialog’s **Copy** button, set `jmeter.ai.share.attribution.enabled=false` in JMeter’s `bin/user.properties` and restart JMeter. Existing files are not rewritten.

Under **⋮ → Settings → Message delivery**, choose **Queue messages** (default)
to send follow-ups one at a time in the order you submitted them, or **Wait for
the current response** to disable sending while a request is active. Queued
messages keep the model, mode, and attachments selected when you submitted them.
The queue above the composer shows what's next. Use **×** to remove a message,
**Resume** after a stop or error, or **Clear** to discard waiting messages after
confirmation. With an empty composer, press **↑** to edit the last queued
message. With nothing queued, **↑** and **↓** step through the messages you
sent in the current conversation, so you can send one again or edit it first. Press **Ctrl+Shift+Enter** to resume or **Ctrl+Shift+Backspace** to clear
while focused in Feather Wand (use **Cmd** instead of **Ctrl** on macOS).
**Send immediately** keeps earlier Chat replies running on supported streaming
providers (OpenAI and OpenRouter). Each reply has its own **Stop**; **Esc** stops
the newest running reply. Each request uses only the conversation completed
when you sent it. More than three simultaneous replies, and requests to other
providers, wait in the queue. Agent and other plan actions never overlap.
Sending during an Agent run requests a stop and waits for it to finish; if
stopping is unsafe (for example, Plan Review is waiting for a decision), the
message queues instead. Already applied Agent edits are not rolled back.
Up to 10 messages can wait; they aren't saved or sent again when JMeter restarts.
Set `jmeter.ai.message.delivery` to `queue`, `wait`, or `immediate` in `user.properties`.

**Prefer properties?** Append [`jmeter-ai-quickstart.properties`](jmeter-ai-quickstart.properties) to JMeter's `bin/user.properties`, preserving existing settings, then uncomment one provider and add its key. Restart JMeter after manual file edits. **AWS Bedrock is properties-only** (OpenAI and Anthropic corporate gateways can be configured in Provider Setup or in properties). Minimal example:

```properties
jmeter.ai.service.type=anthropic
anthropic.api.key=YOUR_ANTHROPIC_API_KEY
```

That's all you need for this provider; other settings have defaults. See the [configuration reference](docs/configuration.md) for property names and defaults. Copy only the settings you want to change from [`jmeter-ai-sample.properties`](jmeter-ai-sample.properties) into `user.properties` (or `jmeter.properties`).

### Welcome screen

The welcome screen includes use-case cards. Prompt cards fill the message box without sending; review the draft and press Enter when ready. **Record a browser flow** opens Record Mode setup when available. You can also type your own question or use `@` commands such as `@this` and `@testplan`.

### General Settings

Open **Settings** from the Feather Wand **⋮** menu (or type "Settings" in the Super Key palette) to change most preferences in one place: Interface and Super Key, Chat, Agent, Correlation Studio, the AI CLI Terminal, Recording, Chaos Test, the MCP Server, spend limits and privacy. Property-backed changes are saved to `user.properties` as you make them; quick replies, AGENTS.md and SKILL.md use their own storage. Buttons such as **Open…** are shown only in sections that launch another tool. See [General settings](docs/configuration.md#general-settings) for property names and defaults.

### AI Service Settings

Feather Wand supports API providers, local models, and CLI-managed accounts. See [AI service settings](docs/configuration.md#ai-service-settings) for provider-specific keys, endpoints, models, and defaults.

### Corporate LLM Gateways

If your organization fronts OpenAI or Anthropic with an internal gateway (LiteLLM, Azure API Management, Apigee, Kong, Portkey, Bedrock Access Gateway, ...), point Feather Wand at it instead of the vendor host. Any gateway that speaks the OpenAI `/v1/chat/completions` or Anthropic `/v1/messages` wire format works, with no gateway-specific setup:

```properties
# OpenAI-compatible gateway
openai.base.url=https://llm-gateway.corp.example.com/v1
openai.extra.headers=X-Gateway-Key=<your-gateway-key>;X-Team=perf
openai.models=corp-gpt-4o,corp-gpt-4o-mini

# Anthropic-compatible gateway
anthropic.base.url=https://llm-gateway.corp.example.com
anthropic.extra.headers=X-Gateway-Key=<your-gateway-key>;X-Team=perf
anthropic.models=corp-claude-sonnet,corp-claude-haiku
```

- **Authentication.** Use `*.api.key` when the gateway expects the usual vendor auth header (many issue a "virtual key"). When it authenticates purely through its own header, set `*.extra.headers` and leave `*.api.key` unset: the gateway configuration alone is enough for the chat panel and the JSR223 refactoring menu. Values may contain `=` (only the first `=` separates name from value). Header names are gateway-specific, so take them from your gateway's own documentation.
- **Model list.** Gateways often don't expose model listing, or return names the vendor filter would drop. Set `*.models` to list them explicitly and Feather Wand skips the discovery call entirely. With a custom base URL the `gpt` prefix requirement is also lifted, so ids like `azure/gpt-4o` survive.
- **Transport.** Use `https://`. A plaintext `http://` base URL still works (useful for a loopback or in-cluster endpoint) but logs a warning, since keys and prompts would travel unencrypted.
- **TLS interception.** If your gateway presents a certificate from an internal CA, add it to the truststore JMeter runs with (for example `-Djavax.net.ssl.trustStore=...`).

#### Gateway troubleshooting

First confirm the gateway works outside JMeter, using the same URL, header and model id you put in the properties:

```bash
curl -sS https://llm-gateway.corp.example.com/v1/chat/completions \
  -H "Content-Type: application/json" \
  -H "X-Gateway-Key: $GATEWAY_KEY" \
  -d '{"model":"corp-gpt-4o","messages":[{"role":"user","content":"ping"}]}'
```

| Symptom | Likely cause |
|---------|--------------|
| Requests still reach `api.openai.com` / `api.anthropic.com` | Properties aren't loaded. They must be in `jmeter.properties` or `user.properties`, and JMeter must be restarted. `jmeter.log` logs the effective endpoint: `Initialized OpenAI service with baseUrl: ...` |
| No gateway models in the picker | The gateway doesn't serve a model-listing endpoint, or returns ids the filter drops. Set `openai.models` / `anthropic.models` explicitly |
| `Error adding OpenAI models` / `Error loading Anthropic models` in `jmeter.log` | The discovery call failed: wrong base URL path, untrusted certificate, or missing auth header |
| 401 / 403 on chat | The gateway wants its own header (`*.extra.headers`), or expects a virtual key in `*.api.key` rather than your vendor key |
| 404 on chat | Base URL path is off. OpenAI-compatible URLs normally end in `/v1`, Anthropic-compatible ones do not |
| `PKIX path building failed` | The gateway's certificate chains to an internal CA; start JMeter with `-Djavax.net.ssl.trustStore=/path/to/corp-truststore.jks` |
| `uses plaintext HTTP` warning | The base URL is `http://`; switch to `https://` unless it's a loopback endpoint |
| `429` / `RateLimitException` / "token quota exceeded" | Usually the gateway's token budget is smaller than one Agent Mode request (a 429 can also be a request-rate or concurrency throttle; the panel shows the gateway's own message); see [Token quotas and 429 errors](#token-quotas-and-429-errors) |

#### Token quotas and 429 errors

Agent Mode is token-hungry by design: every reason/act turn re-sends the system prompt (including the JMeter element hierarchy), the available tool definitions and the full conversation so far, and even a trivial request takes 2-4 turns (the agent reads the tree first). That fixed overhead is several thousand tokens per turn, so a gateway tier with a small budget (for example 10K tokens per 5 minutes) is exhausted on the first or second turn, whatever the prompt says. Some gateways also count `max_tokens` against the quota before the request runs.

What helps, roughly in order of impact:

- **Turn off automatic retries**: `openai.max.retries=0` (or `anthropic.max.retries=0`). The SDK otherwise retries a 429 twice with backoff, tripling the tokens charged for one click. The chat panel now shows the gateway's own 429 message instead of retrying as plain chat.
- **Lower `jmeter.ai.agent.max.tokens`** (e.g. `1024`) if your gateway reserves `max_tokens` up front.
- **Start a new chat** per task: up to 10 prior turn pairs are re-sent with each agent request.
- **Use plain chat** (deselect Agent Mode) for questions and snippets; it sends no tool schemas or hierarchy and costs a fraction per request.
- **Measure**: each model call logs `Agent token usage [...] turn N: prompt=... completion=... | run total: ...` in `jmeter.log`. The prompt count includes reported cached input. Successful calls without counts log `not reported by provider`; failed calls log `call failed` and the exception class, without the exception message. If a rejected reply includes usage, its counts still contribute to the running total. The [end-of-run usage table](#-context--cost-stats) breaks down the reported counts by turn and cache status.

If the quota is fixed at a few thousand tokens per window, Agent Mode will not fit; ask the gateway team for a larger allocation for the Feather Wand client.

If that doesn't settle it, paste the following into your own LLM (redact secrets first):

```text
I'm using the Feather Wand plugin for Apache JMeter and routing it through my
company's LLM gateway instead of the vendor endpoint. It isn't working.

My Feather Wand properties (secrets redacted, header NAMES kept):
  openai.base.url=...
  openai.extra.headers=...
  openai.models=...
  openai.default.model=...
  openai.api.key=<set | not set>
  (or the anthropic.* equivalents)

What JMeter shows me: <error text from the Feather Wand chat panel>

Relevant jmeter.log lines: <lines mentioning baseUrl, models, or an exception>

How my gateway works: it speaks the <OpenAI /v1/chat/completions | Anthropic
/v1/messages> wire format, authenticates via <bearer API key | custom header
named X-...>, and <does | does not> expose a model-listing endpoint. Its
documentation says: <paste the relevant part>

Tell me which of these is wrong and give me the corrected property lines:
the base URL (including whether a /v1 suffix belongs there), the auth header
name and whether the key should go in openai.api.key instead, the model ids,
or the TLS trust configuration.
```

Restart JMeter after changing gateway properties.

### AI CLI Terminal

Configure enabled CLI integrations, paths, starter prompts, and fonts in the [AI CLI Terminal reference](docs/configuration.md#ai-cli-terminal). The reference also lists prerequisite CLIs and installation links.

#### Terminal font & CJK support

Feather Wand falls back to an installed CJK-capable font by default when the selected font can't display those characters. See [terminal font settings and examples](docs/configuration.md#terminal-font--cjk-support) to customize the font or keep a fixed monospaced family.

### Custom System Prompts

Each service supports its own `*.system.prompt` property; tweak them in your properties file to focus the AI on specific JMeter topics or team conventions.

Agent Mode also follows your global `AGENTS.md` instructions, read from `~/.jmeter-ai/AGENTS.md` on every run (the same location on Windows, macOS and Linux). Edit them in **Settings > Custom instructions (AGENTS.md)** or in any text editor; the file on disk is the source of truth. When the file is empty, the editor offers a starter template with example conventions and JMeter reference links, and **Reset to template** brings it back at any time. The agent's operating rules keep precedence, and only the first 16,384 characters go into the prompt. Clear the file to remove your instructions, or set the `jmeter.ai.agents.file` JVM system property to use another location.

For deeper, task-specific playbooks, Agent Mode supports **Skills** (`SKILL.md` with YAML `name` and `description` frontmatter plus optional read-only `references/` files). Three curated built-in skills ship out of the box (`oauth2-token-refresh`, `load-profile-design`, and `groovy-jsr223-best-practices`), and custom skills live under `~/.jmeter-ai/skills/<name>/SKILL.md` (override with `jmeter.ai.skills.dir`). Manage skills in **Settings > Skills (SKILL.md)**. Only a compact catalog of enabled skills goes into the system prompt, and the agent loads full instructions on demand via `load_skill` (and reference files via `read_skill_file`), or immediately when you mention `@skill:<name>`. Operating rules always keep precedence, and each loaded skill or reference is capped at 16,384 characters.

### Correlation Settings

Used by `find_correlation_candidates` / `apply_correlation`, which replay the plan with 1 thread and 1 iteration and look for dynamic values.

See [Correlation settings](docs/configuration.md#correlation-settings) for token names, custom patterns, exclusions, and detection thresholds.

### Advanced: JVM System Properties

These are read as Java system properties, not from `jmeter.properties` / `user.properties`. Set them in JMeter's `system.properties` or pass them with `-D` (for example `JVM_ARGS="-Djmeter.ai.session.dir=/data/fw-sessions" ./jmeter`).

See [JVM system properties](docs/configuration.md#jvm-system-properties) for session storage, model-picker preferences, and the browser recorder command.

## 🔐 Using Feather Wand with ChatGPT / Codex

Feather Wand can use the account already managed by your local Codex CLI. It normally uses a **ChatGPT subscription**, but a Codex CLI API-key session is recognized too. This is a separate provider from the OpenAI API integration and does not require `openai.api.key` in Feather Wand.

> **IMPORTANT: Check your provider's current terms before using a subscription.**
>
> OpenAI, Anthropic, and other LLM or CLI providers may change their terms of service, acceptable-use policies, subscription eligibility, rate limits, features, or billing at any time. Before enabling a subscription-backed provider in Feather Wand, review the current terms for your account and confirm that your plan permits this type of use.
>
> You are responsible for complying with the provider's terms and for monitoring usage, limits, and charges. Feather Wand is an independent integration and is not affiliated with or endorsed by these providers. It does not guarantee continued access or compatibility. To the extent permitted by law, the project and its maintainers are not responsible for provider-side changes, account restrictions or suspension, unexpected charges, or other consequences resulting from your use. Double-check the current terms before proceeding.

1. Install the CLI: `npm install -g @openai/codex` (see the [Codex repo](https://github.com/openai/codex)).
2. Add `jmeter.ai.codex.enabled=true` to `user.properties` and restart JMeter.
3. Open the model picker. Its footer shows a **ChatGPT / Codex** row even when the CLI still needs to be installed or signed in.
4. Click **Sign in with ChatGPT** (or run `codex login`) and complete the browser flow owned by Codex.
5. Select `default` to let Codex choose its configured model, select a model from `jmeter.ai.codex.models`, or use **Custom model…**.

Statuses include `✓ Signed in`, `Signed in using API key`, `Not signed in`, `Codex CLI not installed`, and `Unable to determine status`. **Refresh** clears cached executable discovery, re-runs `codex login status`, and adds configured models after a CLI is installed without reopening JMeter.

## 🔐 Using Feather Wand with Claude Code

The same flow works with the authentication managed by Claude Code: a **Claude Pro/Max subscription**, an Anthropic Console key, or supported cloud credentials. This provider is separate from the Anthropic API integration and does not require `anthropic.api.key` in Feather Wand.

1. Install the CLI: `npm install -g @anthropic-ai/claude-code` (see the [Claude Code docs](https://docs.anthropic.com/en/docs/claude-code)).
2. Add `jmeter.ai.claudecode.provider.enabled=true` to `user.properties` and restart JMeter.
3. In the model-picker footer, click **Sign in with Claude** (or run `claude auth login --claudeai`) and complete the CLI-owned browser flow.
4. Select `default`, a model from `jmeter.ai.claudecode.models`, or a model entered through **Custom model…**.

The footer offers the same **Sign in**, **Sign out**, **Refresh**, and **Custom model…** actions and reports signed-in, API-key, signed-out, missing-CLI, or unknown states.

## 🔐 Using Feather Wand with OpenCode

OpenCode's free models work without signing in. Other models use providers added to the local OpenCode CLI. Feather Wand does not read or store provider credentials, and adding a provider is done by you in the AI CLI terminal tab.

1. Open **Connect a provider**, choose **OpenCode**, click **Test connection**, then **Save and connect**. The setting takes effect immediately with no JMeter restart.
2. To use a provider that requires sign-in, run `opencode auth login` yourself in the AI CLI terminal tab. Feather Wand never runs the interactive login command.
3. Open the model picker and select **OpenCode**. The picker offers `default`, discovered `provider/model` ids, configured ids from `jmeter.ai.opencode.models`, and **Custom model…**.

As a manual alternative, set `jmeter.ai.opencode.enabled=true` and optionally `jmeter.ai.opencode.executable=/path/to/opencode` in `user.properties`. The provider status row offers **Refresh** and **Custom model…**, but no Sign in or Sign out buttons. Free models can be used without adding a provider.

### OpenCode permissions

Each request runs in a new empty temporary working directory (and passes `--pure --dir <empty temp dir>` when OpenCode V1 is detected) with a permission configuration that allows read-only discovery tools while denying file writes, shell, web tools, and reads outside that directory. The temporary directory is removed after the request. In Agent Mode, Feather Wand's own JMeter tools perform plan edits; OpenCode itself cannot write to the plan files.

### What Feather Wand runs

| Provider | Authentication commands | Prompt command |
|----------|-------------------------|----------------|
| **ChatGPT / Codex** | `codex login status`, `codex login`, `codex logout` | `codex exec` with the prompt on UTF-8 stdin, the configured sandbox, optional `--model`, and a clean last-message output file |
| **Claude Code** | `claude auth status --json`, `claude auth login --claudeai`, `claude auth logout` | `claude -p --output-format text` with the prompt on UTF-8 stdin and optional `--model` |
| **OpenCode** | `opencode --version`; provider sign-in is done manually in the AI CLI terminal | `opencode run --format json` in `<empty temp dir>` (with `--pure --dir <empty temp dir>` when OpenCode V1 is detected) with the prompt on UTF-8 stdin, `OPENCODE_CONFIG_CONTENT`, and optional `-m provider/model` |

Commands are launched directly with `ProcessBuilder`, never through a shell, and prompt text is never interpolated into the command line. Standard output and error are drained concurrently off the Swing event thread. Each request has a hard timeout; timeout or **Stop** terminates the CLI process and its descendants.

CLI-backed chat is one-shot: the most recent `jmeter.ai.cli.max.history.size` conversation entries are flattened with the JMeter system prompt and replayed on every request. The completed answer arrives as one chunk rather than token-by-token, even when `jmeter.ai.streaming.enabled=true`.

Feather Wand checks CLI availability and provides the Codex and Claude Code login/logout actions, but never reads, copies, logs, or deletes CLI credential files or tokens. OpenCode provider sign-in is performed manually in its terminal tab.

### Provider modes are separate

| Mode | Credential source | Billing/account |
|------|-------------------|-----------------|
| **OpenAI API** (`openai:*`) | `openai.api.key` read by Feather Wand | OpenAI API usage |
| **ChatGPT / Codex** (`codex:*`) | Session managed entirely by the Codex CLI | Whatever account Codex reports (ChatGPT or API key) |
| **Anthropic API** (unprefixed Claude models) | `anthropic.api.key` read by Feather Wand | Anthropic API usage |
| **Claude Code** (`claude-code:*`) | Session managed entirely by the Claude Code CLI | Whatever account Claude Code reports (subscription, API key, or cloud) |
| **OpenCode** (`opencode:*`) | Free models or provider credentials managed by the OpenCode CLI | OpenCode's free tier or the account configured in OpenCode |

Switching providers never rewrites or removes the other providers' settings.

### Picking a subscription model

Codex and Claude Code publish no model list, so the picker offers `codex:default` / `claude-code:default` (let the CLI decide) plus raw ids from `jmeter.ai.codex.models` / `jmeter.ai.claudecode.models`. OpenCode discovery runs `opencode models`, and the picker merges those ids with `opencode:default` and any ids in `jmeter.ai.opencode.models`. For an id that is not listed, click **Custom model…**, type the raw id, and it is selected immediately, with no properties edit or restart. Custom ids are remembered in `~/.jmeter-ai/model-selector.json` and passed to the selected CLI; an unsupported id therefore returns a CLI error instead of silently falling back. API-backed providers continue to list models from their provider APIs.

### Agent Mode with CLI providers

All three CLI providers participate in the same Agent Mode loop. Because the CLIs expose no native tool-calling API to Feather Wand, each prompt contains the available tool schemas and requests one JSON object with either `tool_calls` or a `final` answer. Tool results are replayed into the next one-shot CLI request; non-JSON output safely becomes the final plain-text answer. Existing iteration limits and destructive-tool confirmations still apply.

The Codex child process uses `jmeter.ai.codex.sandbox` (`read-only` by default); Claude Code follows its own CLI permissions and configuration; OpenCode runs with the restricted temporary-directory configuration above. Feather Wand's **Thinking** and effort controls do not override the CLIs' reasoning budgets; each CLI owns that behavior.

## 🎨 Modern Chat UI & Model Picker

The redesigned chat panel and dialogs share a unified design system (`ThemeColors`, `UiTokens`, and `Ds*` components) so every surface (chat, Provider Setup, Workload Designer, Correlation Studio, Extract this, Prompt Editor, Fix Report, Record Mode, and context menus) follows JMeter's active light/dark look-and-feel, live theme switches, keyboard focus, and UI scaling. No additional property is required.

### Composer

- Use the paperclip to attach files or **@** to pick a command or test plan element. The editor grows from two to six lines as you type. Drag the grip to resize it.
- Choose **Chat** for read-only questions or **Agent** to use JMeter tools. In Agent mode, the approval menu sits beside the mode switch.
- The model, supported reasoning controls and context meter sit below the editor. Controls wrap when space is tight.
- During a response, **Stop** stays available. With queueing enabled, start a follow-up to show **Queue** beside it.
- `Enter` sends and `Shift+Enter` inserts a newline. IME composition is tracked so Enter can confirm Chinese, Japanese, or Korean input before sending.
- The composer shows a theme-aware focus ring when active and a restrained animated gradient while the AI is processing.
- The `@` suggestion popup scales with JMeter zoom and keeps its placement when the chat panel resizes.
- Chat includes a short outline of the open test plan with each request. Set `jmeter.ai.chat.plan_outline=false` in JMeter's `bin/user.properties` to disable it.

### Searchable model picker

- Search matches the friendly model name, provider name, or raw prefixed id, case-insensitively. Blank space in the query is ignored, and empty favorite entries stay hidden.
- Two-line rows show provider plus available models.dev metadata: context window, input/output price per million tokens, vision, and thinking support. Unknown and local models remain usable without metadata.
- Models are ordered **pinned → recently used → all others**. Pinned order is preserved, recents are most-recent-first and capped at eight, and the remainder is alphabetical by display name.
- Use the toolbar star or the star zone on any picker row to pin/unpin. Pins, recents, and custom subscription models persist in `~/.jmeter-ai/model-selector.json` and stay synchronized across both star controls.
- The popup opens above or below the selector according to available screen space. Type to filter, use Down/Enter to select, Esc or an outside click to cancel, or double-click a row.
- Enabled Codex, Claude Code, and OpenCode providers add asynchronous status actions to the footer without blocking the UI. OpenCode does not show Sign in or Sign out buttons because its provider setup is managed in the AI CLI terminal tab.

### Header and transcript

- The responsive header keeps the new-conversation and overflow/export actions available on narrow panels while de-emphasizing optional identity or recording controls.
- Press **Ctrl+K** (**Cmd+K** on macOS) or **Ctrl+Shift+P** (**Cmd+Shift+P**) to open [Super Key](#%EF%B8%8F-super-key), which also runs the commands from **More actions**.
- The welcome screen pairs quick-start use-case cards with **P95 Bench** model comparisons and a **Share feedback** card.
- Right-aligned user message bubbles hug their content (up to 85% width) alongside flat assistant responses with rounded Markdown code blocks, tables, attachment chips, and collapsible thinking/tool-activity cards.
- Every message bubble shows a live relative timestamp (`just now`, `1m ago`, `2h ago`, ...) with the full date and timestamp on hover.
- When a run finishes while chat is open, a **Smoke run** card in that chat shows the JMeter error rate, separate Feather Wand soft failures, top failing samplers, and per-sampler median and max response times. Overall p50/p95/p99 appear from 100 samples onward. Make it pass labels intermediate checks separately from final verification. These cards are live only: they are not saved in chat history and are not load test results.
- On a failing smoke card, **Explain** sends counts, timings, and recorded failure details (sampler and transaction names, response codes, and assertion messages when available) to your selected provider for possible causes and next checks. It does not send request or response bodies or headers from the samples. For Response Assertion Equals failures, Explain sends the failure description without the received or comparison values. **Fix failures** starts the guarded `@fix` workflow only on the plan that produced the card, and isn't offered on intermediate Make it pass checks. **Suggest SLAs** drafts an editable `@sla` command using the largest observed sampler max; it never sends the command. Review the starting limit and select the target before sending. A Duration Assertion checks each sample, not p95.
- Transaction Controllers appear separately under **Transactions**, with pass/fail, JMeter median/max elapsed time, and a failing request when available. A transaction fails if JMeter marks the wrapper or a request inside it unsuccessful. Request totals and error rates exclude the transaction wrapper, whether or not **Generate parent sample** is enabled.
- A muted action strip beneath each message provides uniform icon-only **Copy** (with checkmark feedback), **Edit** and **Save prompt** on user messages, and **Retry** plus thumbs up/down ratings on assistant responses, followed by context-aware follow-up suggestion chips.
- Select any text in the conversation to show **Ask about this** next to it. Click it, or press **Ctrl+Shift+9** (**Command+Shift+9** on macOS), to add the selection to your draft as a quote, then type your question. Attachment markers and `@skill:` mentions in the quote become plain text. The button is hidden while the input box cannot take text.
- Hover over a completed answer or tab to its actions to show **Quick replies**. Hover over a shortcut to preview its message. By default, click or press **Space** on a focused shortcut to send immediately. **Shift-click** or press **Shift+Space** to append a reply to your draft for editing. **Shift+Space** uses the keyboard-focused shortcut first, then the shortcut under the pointer while focus is in Feather Wand. Replies to earlier answers include a short quote. Thumbs up and down only rate the answer.
- To review every reply before sending, open **More actions → Settings → Quick replies → Customize**, clear **Send immediately** and click **Save**. Clicking a shortcut or pressing **Space** now adds its text to the composer. Use **Send** when ready.
- Open **More actions → Settings → Quick replies → Customize** to edit, reorder or restore up to seven shortcuts. The defaults are Yes, No, Continue, More detail, JMeter steps, Analyze metrics and Check load model. Each shortcut has a Lucide icon, a label of up to 20 characters and a message of up to 280 characters. **Save** stores them locally in `~/.jmeter-ai/quick-replies.json`.
- For quick replies in browser-based AI chats, open **More actions → Settings** and select **Install Prompticon** below **Quick replies**. This opens the [Prompticon listing in the Chrome Web Store](https://chromewebstore.google.com/detail/prompticon/niofgdlmoogjllonnpdhmajdginmcnke).
- Zooming scales user bubbles, assistant Markdown/headings/code blocks, thinking streams, tool activity, and route/triage cards together; live Darcula ↔ Light theme switches preserve active code and chat selections.

## 🎨 Enhanced UI

Enhanced UI restyles JMeter itself, not only the Feather Wand panel. It is off by default, does not need a restart, and does not change your test plans.

<img src="./images/feather-wand-enhanced-ui.png" alt="JMeter with Enhanced UI in dark mode, showing tree search, the ramp-up preview and the Last run table" width="800">

Choose **Feather Wand > Enhanced UI** in JMeter's menu bar, or turn on **Enhanced UI** in Feather Wand Settings. Choose it again to go back to your JMeter theme.

The moon or sun at the top right of the JMeter window switches between light and dark. **Feather Wand > Appearance...** sets themes, fonts and zoom, and shows a short Groovy script in the editor font. The gear opens Feather Wand **Settings**, even when the chat panel is closed. Changes preview immediately in JMeter and Feather Wand. **Apply** saves them for future sessions. **Cancel**, Escape or closing the dialog restores your previous choices.

**What you can change:**

- Light or dark mode
- A color theme for each mode: Feather Wand or one of 27 [JMeter Studio](https://github.com/QAInsights/jmeter-studio) themes. Light: Aura Light, Catppuccin Latte, Claude Code Light, Frost Light, GitHub Light, Gray and Solarized Light. Dark: Arc Dark, Aura Dark, Catppuccin Frappé, Catppuccin Macchiato, Catppuccin Mocha, Claude Code Dark, Dracula, Frost Dark, Gradianto Deep Ocean, Gruvbox Dark, Material Deep Ocean, Material Oceanic, Material Palenight, Monokai Pro, Moonlight, Nord, One Dark, Solarized Dark, Synthwave '84 and Tokyo Night. The moon or sun switches between your light and dark choices. You do not need to install JMeter Studio.
- With the Feather Wand theme, a preset or custom accent color. JMeter Studio themes use their own accent and keep yours for when you switch back. The accent appears on Welcome cards and links, `@` suggestions, the command palette, **More actions**, **Settings**, and the **Record** button outline.
- Interface font: Inter, Source Sans 3, Google Sans or Geist
- Editor font: IBM Plex Mono, JetBrains Mono or Geist Mono
- Font sizes, zoom from 80% to 130%, and compact or comfortable spacing

**What it adds:**

- **Find element** searches the test plan tree.
- **Last run** lists samples, latency (median, p95, p99, max, range bars, p95 sparklines, run-over-run deltas, and an overall p95 trend strip) and errors for each request and Transaction Controller. Switch between **Clear each run** and **Aggregate** (saved in `user.properties`), filter **All / Requests / Transactions**, clear results (synced with JMeter's **Clear All** / `Ctrl+E`), click or press `Enter` on a row to locate it in the tree, or right-click (`Shift+F10`) to ask Feather Wand or copy metrics.
- A ramp-up preview in the Thread Group.

| Shortcut | Action |
|---|---|
| **Ctrl** and **+** or **-** | Zoom in or out |
| **Ctrl+0** | Reset zoom |
| **Ctrl+,** | Open **Appearance** |

Use **Cmd** instead of **Ctrl** on macOS. Your choices are saved in `user.properties`. See [Enhanced UI settings](docs/configuration.md#enhanced-ui-settings).

---

## ⌨️ Super Key

Super Key is a command center for all of JMeter. Press **Ctrl+K** (**Cmd+K** on macOS) or **Ctrl+Shift+P** (**Cmd+Shift+P**), use the toolbar button, or choose **Feather Wand > Super Key**. If the separate Super Key plugin is installed, it keeps **Ctrl+K** (**Cmd+K**) and the menu leaves this entry out. **Ctrl+Shift+P** still opens the one in Feather Wand.

| Type | To |
| --- | --- |
| An element name or alias, such as `http`, `tg` or `csv` | Add it to the test plan. Press **Tab** to pick several, and set how many copies to add. |
| `+` | Search elements only |
| `>` | Search JMeter actions |
| `@` | Jump to an element in the open plan, or start a Feather Wand workflow |
| `git ...` | Run a Git command. `git jmeter-init`, `git jmeter-snapshot` and `git jmeter-tag-baseline` are presets for test plans. |

The footer estimates the time saved against using the mouse. The estimate is kept on your machine in `~/.jmeter-ai/superkey-stats.json`, and you can reset it from the stats window.

Turn Super Key off or change its shortcut, style and width (Compact, Default or Wide) in **Settings > Interface**, or with the `jmeter.ai.commandcenter.*` properties in [`jmeter-ai-sample.properties`](jmeter-ai-sample.properties). If the separate Super Key plugin is also installed, it keeps **Ctrl+K**, and Feather Wand's opens with **Ctrl+Shift+P**.

---

## 🔍 Special Commands

Type any of these directly in the chat box. All commands are context-aware and work with the currently selected test-plan element.

| Command | What it does | Example |
|---------|--------------|---------|
| `@this` | Describe the selected element and suggest best practices. | `How do I configure @this?` |
| `@testplan` | Send the entire test plan tree context to the AI (e.g. to find all target URLs). | `@testplan which URL is under test?` |
| `@optimize` | Analyze the selected element and suggest performance tweaks. | `@optimize` or `optimize this sampler` |
| `@lint` | Auto-rename elements for consistency. Undo/redo supported. | `@lint rename elements in PascalCase` |
| `@wrap` | Group HTTP samplers under Transaction Controllers. | `@wrap` *(select a Thread Group first)* |
| `@code` | Extract the last AI code block into the JSR223 editor. | `@code` |
| `@usage` | Show token-usage stats and recent conversation history. | `@usage` |
| `@sla` | Add SLA assertions (Duration Assertion and response-code Response Assertion) under the selected element. No AI call. | `@sla p95 under 800 ms and no 5xx` |
| `@load` | Design sample rate, threads, ramp-up and generator setup from a target. No AI call. | `@load 200 rps, 10 min ramp-up, 1 hour soak` |
| `@chaos` | Open Chaos Test with the fault, app and SLA filled in. Nothing is broken until you review and start it. No AI call. | `@chaos 300 ms delay on payment for 2 min, p95 under 800 ms` |
| `@param` | Parameterize hard-coded values in the selected scope with a core CSV Data Set Config. Deterministic by default; AI is called only when Ask AI for sample rows is selected. | `@param` |
| `@fix` | Run the plan with 1 user and fix failures until it passes. | `@fix` |
| `@prompts` | Browse and insert prompts from the prompt library. | `@prompts analyze` |
| `@skills` | Browse and invoke enabled Agent Mode skills (`@skill:<name>`). | `@skills oauth2` |

### 📚 Prompt Library

Type `@prompts` in the chat input to open the prompt picker. It ships with six built-in starters (*Analyze results*, *Review plan vs best practices*, *Explain errors in jmeter.log*, *Suggest assertions & timers*, *Find correlation candidates*, *Recording brief*) and grows with your own prompts.

- **Insert**: `Enter` puts the prompt text into the input box so you can edit it (fill in the `[bracketed]` placeholders, attach files) before sending.
- **Save**: click **Save prompt** on any of your own messages to add it to the library (attachment markers become `[file name]` references).
- **Manage**: in the picker, `Del` deletes one of your prompts (confirmed), `F2` edits/renames it. Built-ins are read-only. Pressing `F2` on one offers **Save as copy** so you can adapt it.

User prompts live in `~/.jmeter-ai/prompts.json` (unencrypted, so do not save credentials; override the path with `jmeter.ai.prompts.file`).

### `@lint` Tips
- Run it after importing a recorded test plan to clean up generic names.
- Use it before sharing plans with your team.
- Apply custom rules: `@lint rename based on the URL`.

### `@sla` Details
`@sla` reads the SLA from plain English, without calling the AI, and adds the matching assertions under the selected sampler, controller, Thread Group or Test Plan, so they apply to every sampler in that scope.

- **Response time:** "under 800 ms", "below 1.5 s", "max 300ms" add a **Duration Assertion**. If you name a percentile or average (`p95`, `p99`, `avg`), the reply explains that JMeter assertions check each sample, so any single sample over the limit fails. That is stricter than a p95 target; read the percentile itself from the HTML dashboard or Aggregate Report.
- **Response codes:** "no 5xx", "no 4xx or 5xx", "no errors", "only 2xx" or "status 200" add a **Response Assertion** on the response code with a clear failure message.
- **Not supported:** run-level targets such as error rate or throughput are listed as "Not added", because a per-sample assertion can't check them. Anything else the parser doesn't recognise is listed back to you, never guessed.

### Parameterize this

Right-click a sampler, controller or Thread Group in the JMeter tree and choose **Parameterize this (Feather Wand)**, or select the element and type `@param` in chat. This deterministic feature works without an API key.

The preview finds HTTP arguments, JSON body leaf values, ID-like path segments, non-standard header values and key/value strings in other samplers. HTTP file upload paths, field names and MIME types are excluded. User Defined Variables are not changed, because they are evaluated before CSV rows are available; their names remain reserved. Values containing `${` and values shorter than four characters are skipped. Equal values share one variable; the table shows their occurrence count. Check the values to use and edit the generated variable names. Names must start with a letter or underscore and contain only letters, digits and underscores.

The default CSV path is `data/<thread-group-name>.csv`, relative to the saved `.jmx` directory. Unsaved plans default to an absolute path under JMeter's base directory and require an absolute path until saved. The UTF-8 CSV contains a header and one initial data row, with proper quoting. Existing files always require confirmation before modification. A matching enabled CSV Data Set Config directly under the enclosing Thread Group is reused, preserving existing rows and appending the selected columns to each data row. Existing headers must match explicit variable names, or supply the names when the config infers them. Files without a header receive one, and `ignoreFirstLine` is set to true so the inserted header is skipped. Recycle, stop-thread, sharing, delimiter, encoding and quoting settings are preserved. With `quotedData=false`, new values must not contain the delimiter, quotes or newlines. Reuse requires UTF-8 encoding, including the platform default when the encoding is blank. A plan-only undo leaves the expanded CSV on disk; choose a new CSV path or restore the original CSV before appending again if its header no longer matches the restored config.

**Optional AI sample rows:** enable **Ask AI for sample rows** and choose 1 to 500 additional rows (default 10). Apply uses the selected chat provider, or the configured default provider if chat has not been opened, through the same isolated provider-call path as Workload Designer. Without a supported provider the option is disabled with a setup tooltip. Deterministic parameterization still works without a provider or API key.

Only the selected column names and locally inferred types (email, number, UUID, date, boolean or string), together with the requested row count, are sent. Current values, URLs, hostnames, field paths, element names and chat history are never sent. Generated data is fictional, not a guarantee of business-valid input. The response must have exactly the requested rows and columns and contain no `${...}` expressions, spreadsheet formulas, control characters, quotes or backslashes. These conservative restrictions also keep generated values safe for verbatim substitution into JSON strings. Commas are quoted by the CSV writer.

Validated sample rows follow the current-values row. When reusing a CSV, existing rows and their quoting and line endings are preserved while adding columns; sample rows are appended afterwards, carrying the first existing row's values for the old columns. Generation and file work run in the background. Cancel or close during generation discards late responses without changing the plan or CSV. A 60-second timeout for AI sample generation and provider or validation errors leave the dialog open for retry. The final atomic apply cannot be cancelled once it starts.

A new core CSV Data Set Config is placed first in the enclosing Thread Group. Defaults are comma delimiter, recycle on EOF, do not stop the thread on EOF and share across all threads. Explicit `variableNames` and `ignoreFirstLine=true` keep the header out of test data. Reviewed values are replaced with `${var}` throughout the selected scope, without matching inside larger identifiers or existing variable expressions. JSON edits preserve formatting and replace only matching value tokens. The occurrence count previews the number of replacements, not just the number of candidate fields. If applying the plan fails, the original CSV content and plan values are restored. To undo a successful apply, open Feather Wand chat and press Ctrl+Z there, just like `@load`. This restores the prior properties and removes the new CSV config or restores the reused config, even after selecting nodes and saving. It does not require JMeter undo history. Disk CSV changes are not undone, and redo is not supported. JMeter's own undo transaction is also retained, but its Edit > Undo may first consume selection-related entries. The result lists variables, replaced occurrences and the file path.

### `@load` Details
`@load` opens a local workload designer. It parses the command without an AI call or server connection, previews the thread ramp and steady hold, and applies reviewed values to an enabled Thread Group.
Open it from **Feather Wand > Workload Designer...** or type `@load` in chat.

<a id="workload-preflight"></a>

[Try the one-minute Preflight walkthrough](examples/preflight/README.md) to find and fix a missing CSV before running a test.

Use **Workload Preflight > Check plan** to review enabled heavy results listeners, CSV availability,
endurance EOF settings, and existing or inherited timers in the selected Thread Group's scope.
Findings explain the risk; **Select in plan** closes the designer without applying workload changes
and selects the affected element. Checks are read-only and require neither AI nor a test run.
Remote generator readiness and dynamic CSV paths are marked **Not verified**, not passed.
Local file checks do not read CSV contents. Findings are advisory and do not block Apply.
After editing, reopen Workload Designer for the same Thread Group, restore the workload shape and generator mode, then click **Recheck**.

- **Targets and inputs:** samples per second, including requests, queries and messages; `rps`, `tps`, `qps`, `requests per second`, `queries per second`, `transactions per second`, `msg/s` and `messages per second`; iterations or journeys per second, minute or hour; concurrent users or threads; response time, think time, ramp-up, hold duration, generator hosts and maximum threads per generator. Thousands separators and `k`/`m` suffixes are supported. Message targets also ask for messages per sample.
- **Sizing:** for a sample-rate target, `threads ≈ samples/s × (response time + think time) × 1.5`. Iteration rates are multiplied by the number of enabled samplers in one iteration. The iteration estimate counts each enabled sampler once; If, Loop, Throughput and Transaction (parent sample) controllers change the actual number. A message target is converted to samples per second by dividing by messages per sample. User targets keep the requested thread count and can optionally be capped at a sample rate.
- **Sampler mix and protocol notes:** the results show enabled HTTP, JDBC, JMS, SMTP, TCP, Kafka, JSR223 and other samplers. A small JDBC pool warns when its connection limit is lower than the threads assigned to that generator. Kafka and JMS notes explain that one sample may carry multiple messages and that a Constant Throughput Timer only approximates a producer's open-model fixed rate. SMTP notes recommend a sandbox server when mail rate limits may apply.
- **Generator setup:** enter comma-separated hostnames to set the generator count and use those hosts with `-R`. With no hosts, the command uses `agent1..N` placeholders and the dialog explains how to replace them or configure `remote_hosts`. The per-generator capacity warning compares the required generator count with the selected count. Distributed notes cover CSV file paths, RMI SSL, consistent JMeter/Java/plugin versions and the per-generator scope of `-G` properties.
- **Generator capacity:** optionally enter vCPUs, RAM in GB, a measured maximum thread count from a calibration run, or a samples-per-vCPU estimate. Measured capacity takes precedence. Without a measured value, RAM estimates thread capacity and vCPUs estimate sample-rate capacity. Script-heavy plans use a lower default CPU estimate. With no specification, the thread cap remains 1,000 per generator. These estimates include a heap-over-RAM warning and a reminder to calibrate on one generator.
- **`remote_hosts`:** when `remote_hosts` in `jmeter.properties` contains a valid non-local host list, the dialog prefills Generator hosts if its count matches the command. Invalid hosts, local-only lists and count mismatches are ignored.
- **Ask AI:** when a model is available, Ask AI can translate a goal into form values and explain risks. It does not calculate threads, timers or commands. The deterministic calculator remains authoritative. The prompt includes structure counts only, never URLs, hostnames, paths, element names, variable names or script contents.
- **Applied properties:** the Thread Group receives `ThreadGroup.num_threads`, `ThreadGroup.ramp_time`, `ThreadGroup.scheduler=true`, `ThreadGroup.duration` and infinite loops on its main Loop Controller. Rate targets add or update an enabled Constant Throughput Timer; positive think time adds or updates an enabled Constant Timer. Clearing an `@load` rate or think time disables its managed timer. Values use `${__P(load.*)}` properties by default, with the prefix editable in the dialog. Ctrl+Z in chat restores the prior values and removes timers added by the command.
- **Shaped application:** Step, Spike, Stress and Custom add a core Open Model Thread Group after the selected standard group, move its children in order, disable the original group and apply the schedule. No group-level throughput timer is added. Managed think time is preserved, user-owned throughput timers are warned about, and Ctrl+Z restores the original tree.
- **Heap and CLI:** the dialog shows a per-generator heap rule of thumb, rounds up in 512 MB steps, and generates a command for Bash, Windows cmd or PowerShell. Use `-J` properties for one generator or `-R` and `-G` properties for distributed generators. Heavy listeners, large responses and scripts may need more heap, so confirm the estimate with a short run.
- **Workload shapes:** Load and Endurance use a standard Thread Group. Step, Spike, Stress and Custom use JMeter's core Open Model Thread Group with random or even arrivals, optional ramp-down and per-stage rate properties. Every arrival creates a new thread and runs one iteration. JMeter 5.5 or newer is required on all generators. Existing timers and controller-driven sample counts are not included in the estimate.
- **Endurance:** defaults to a 4-hour hold. Disable View Results Tree and other heavy listeners, check CSV recycle/EOF behavior, leave heap headroom and estimate results-file disk space.
- **Step and Stress:** Step ramps through configurable levels. Stress does not stop by itself, so stop when errors or latency break your SLA. Open Model Thread Group does not cap concurrency, and a slow server can cause thread growth.

<a id="chaos-details"></a>
### `@chaos` Details

A chaos test breaks part of your app on purpose while JMeter sends load, then tells you whether the SLA held. Use it to check that one slow or missing service does not take a whole user journey down, or that pods come back quickly enough.

<img src="./images/feather-wand-chaos-test.png" alt="A Chaos Test that failed because Pay went from a p95 of 3 ms to 306 ms during a 300 ms network delay, with the AI explanation beside it" width="800">

**You need:** [Chaos Mesh](https://chaos-mesh.org/) in a Kubernetes test cluster, `kubectl` on your PATH with that cluster selected, and permission to create, read and delete Chaos Mesh experiments. Feather Wand never installs anything in the cluster.

**Turn it on:** add these lines to `user.properties` and restart JMeter.

```properties
jmeter.ai.chaos.enabled=true
jmeter.ai.chaos.namespaces=staging
```

**Run one:**

1. Open the test plan that sends load to your app. Let its Thread Groups run longer than the chaos test.
2. Choose **Feather Wand > Chaos Test...**, or type `@chaos 300 ms delay on payment for 2 min` in chat.
3. Pick the namespace, app, fault and number of pods.
4. Set the SLA and the length of the warm-up, baseline, fault and recovery.
5. Click **Review**. Check the cluster, the matching pods and the exact YAML, then click **Start chaos test**. This also starts the JMeter test.
6. Watch p95 and errors with the fault window shaded. **Stop chaos** removes the fault and ends the test at any time.
7. Read the verdict. **Copy results** copies it as Markdown.

| Fault | What it does |
|---|---|
| Network delay | Adds a delay to the pod's network traffic |
| Packet loss | Drops a share of the pod's network packets |
| CPU load | Keeps one core busy in the containers you choose |
| Pod failure | Makes the pod unavailable until the fault ends |
| Pod kill | Kills the pod once. This cannot be undone |
| Your own YAML file | Any `NetworkChaos`, `PodChaos`, `StressChaos`, `HTTPChaos`, `IOChaos`, `TimeChaos` or `DNSChaos` experiment |

**Run the load from JMeter servers:** list them in `remote_hosts`, start `jmeter-server` on each, then set **Run load from** to those servers. Your machine is the controller: it starts the load, applies the fault once and shows live results. The servers do not need Feather Wand, but they do need any other plugins and data files your plan uses.

- Every server runs the full plan, so 100 users on 3 servers is 300 users.
- Server clocks do not have to match. Feather Wand measures the difference and corrects for it.
- If a server stops or restarts, the fault is removed and the test ends, because the load is no longer what you asked for.
- Set a response timeout on your requests. Servers do not report requests that never get an answer, and with an Open Model Thread Group they can go unnoticed.
- Results are sent as they happen instead of in batches, during the chaos test only.
- Use **Stop chaos** to end the test. **Run > Remote Stop** does not know about it.

**Run it from the command line or CI:** the same test without the JMeter window, with an exit code. `--fault` takes the same text as `@chaos`.

```bash
java -jar $JMETER_HOME/lib/ext/jmeter-agent-<version>.jar chaos \
  -t checkout.jmx -r -l results.jtl \
  --context staging-cluster --namespace staging \
  --fault "300 ms delay on payment for 2 min, p95 under 800 ms" \
  --report chaos.md
```

| Exit code | Meaning |
|---|---|
| 0 | Passed, or a breaking point search held at every level |
| 1 | The SLA broke, or a search found the breaking point |
| 2 | Inconclusive, for example when the fault never landed or a server was lost |
| 3 | Not started: wrong settings, no permission, or a server cannot be reached |

- Leave out `-r` to run the load on that machine, or name servers with `-R`.
- `jmeter.ai.chaos.enabled` and `jmeter.ai.chaos.namespaces` apply here too. Set them in `user.properties`, or with `-J`.
- `--context` must match the cluster `kubectl` points to. Anything in `--fault` that is not understood stops the command.
- `--dry-run` checks everything and prints the target pods, timeline and YAML without breaking anything.
- With the default `--pods 1`, few requests may reach the broken pod, and p95 may not move. Use `--pods` to hit every pod when the app runs several.
- Stopping the command removes the fault, writes the report and exits with 130 (Ctrl+C) or 143 (`SIGTERM`). If it is killed outright, Chaos Mesh ends the fault at its time limit.
- `chaos --help` lists every option. Your own YAML file works only in the Chaos Test window.

**Find the breaking point:** for network delay, packet loss and CPU load, set **Goal** to **Find the breaking point**, or type `@chaos find the breaking point for delay on payment, up to 500 ms`. Feather Wand measures one baseline, then raises the fault level by level in the same JMeter run. It removes the fault and checks recovery after each level, and stops at the first one that breaks the SLA. The result shows the last level that held, the level that broke, and p95 per request or transaction at each level. A search has 2 to 10 levels and always includes the highest one you set, unless a lower level breaks first.

| Verdict | Meaning |
|---|---|
| **Passed** | Chaos Mesh confirmed the fault, and every name held the SLA during the fault and the recovery |
| **Failed** | At least one request or transaction name broke the SLA, or too many requests failed and the fault was removed early |
| **Inconclusive** | The fault never landed, the run was cut short, a name had fewer than 100 samples in a phase, or requests sent during the fault never got an answer |

- **No fault on a sick app:** if the baseline already breaks the SLA, nothing is injected.
- **Stalled apps:** a name with fewer than 100 samples still fails if it has at least 5 and every one is over the p95 limit.
- **Overlapping requests:** a request that overlaps the fault counts as part of it, even if it finishes later.
- **Removing the fault:** errors while the fault is being removed count, but slow responses do not. Removing a network fault drops the packets it held back, which slows requests in flight even when the app is healthy.
- **Lost load:** a fixed number of threads sends fewer requests when the app slows down, which hides part of the damage. Chaos Test warns you before the run and reports the drop after it. An Open Model Thread Group keeps the rate steady.
- **Cleanup:** the fault is removed when the test ends, fails or is stopped, and when JMeter closes. If JMeter crashes, Chaos Mesh ends the fault by itself one minute after it was due. If removal cannot be confirmed, the window says so and offers **Retry cleanup**.
- **Production:** cluster and namespace names that look like production are refused unless you set `jmeter.ai.chaos.allow.production=true`.
- **Your own YAML:** the file must pick pods with one namespace and `labelSelectors`, and use `mode: one` or `mode: fixed`. Feather Wand sets the name and duration, so the same time limit and cleanup apply.

**Explain the result:** after a test in the Chaos Test window, click **Explain**. Feather Wand asks the AI model selected in chat for likely causes, what the result does not prove, and what to check next. The verdict never uses AI and does not change.

- In Agent mode, the AI can also read Grafana through [Connectors](#-connectors). It gets the exact times of the baseline, fault and recovery, including for load from remote JMeter servers.
- In Chat mode, it cannot read Grafana. It explains from the test's numbers, the outline of the open test plan and earlier messages in the chat.
- Nothing is sent until you click **Explain**. The report then goes to the provider of the selected model, including cluster, namespace, app, pod and request names. As with any chat message, earlier messages in the chat go with it. Chat mode adds the plan outline unless `jmeter.ai.chat.plan_outline=false`, and in Agent mode the AI can read the open plan.

### `@wrap` Details
`@wrap` uses pattern matching (not AI) to group related HTTP samplers under Transaction Controllers, preserving child elements and hierarchy. Great for imported or recorded plans.

## 🤖 Agent Mode

Agent Mode lets the AI **autonomously edit your live JMeter test plan** through a tool-calling loop. Instead of just chatting about what you should do, the agent reads the tree, reasons about needed changes, calls tools to mutate elements, verifies the results, and iterates until the task is done, all inside the existing chat panel.

> ⚠️ **Supported Agent Mode backends:** API-backed **Anthropic Claude**, **OpenAI**, **Google Gemini**, **DeepSeek**, **Grok**, **OpenRouter**, and **Meta Muse**, plus the **ChatGPT / Codex CLI**, **Claude Code CLI**, and **OpenCode CLI** providers. Ollama and Bedrock currently fall back to plain chat.

In [Agent view](./images/feather-wand-agent-view.png), open **Peek plan** to see the HTTP request and its assertion alongside the smoke test result.

### Enabling Agent Mode

Agent Mode is **on by default**: with a supported model selected, **Agent** is preselected under the message box, and you can switch to **Chat** at any time for questions and snippets (plain chat costs far fewer tokens, see [token quotas](#token-quotas-and-429-errors)). If a cloud provider key is set and you have switched Agent Mode off, the welcome message shows a one-time tip explaining how to turn it back on (it never changes the setting for you; the marker lives at `~/.jmeter-ai/agent-mode-tip-shown`). To switch it off for everyone on the machine:

```properties
# In user.properties or jmeter.properties
jmeter.ai.agent.enabled=false
```

To turn Agent Mode back on, remove that override or set it to `true`, then restart JMeter.

### Plan review and approval modes

The approval chip next to **Chat / Agent** changes the mode for the current chat. Natural-language Chat mode requests are read-only and never change the test plan; use Agent mode to make changes. Explicit `@` commands retain their documented behavior.

| Mode | What Agent Mode does |
| --- | --- |
| **Review** (default) | Shows a **Plan review** card before applying additions, removals, moves, reorders, and property edits. |
| **Auto-accept edits** | Applies additions, duplicates, renames, toggles, and property edits immediately. Removals, moves, and reorders still go through review. |
| **Full auto** | Applies changes without approval prompts. The end-of-run summary includes **Undo run** when a backup is available. |

Each review groups consecutive edits from one model response. Plan reads within that group see the proposed changes; other tool calls, such as running or saving a plan, wait for the decision first. Use the checkboxes to select individual changes; related nodes that must change together share a checkbox. Choose **Accept**, **Accept all**, **Accept N of M**, or **Reject**. **Accept all for the rest of this run** skips later plan cards for this run only. **Stop** discards the pending proposal. If the plan changed while you were reviewing, ask the agent to review the current plan again. After approval, expand **View diff** or use **Undo** while the plan still matches the result of that approval.

Set the default in **⋮ → Settings → Default agent mode**, or set `jmeter.ai.agent.review.mode` to `review`, `auto-edits`, or `full-auto` in `user.properties`. If the new key is missing, the legacy setting `jmeter.ai.agent.confirm.destructive=false` maps to Full auto. Opening or importing a plan, applying correlation, and writing parameter CSV files still use the existing confirmation dialog in Review and Auto-accept edits.

Select a **Claude**, **OpenAI**, **Google Gemini**, **DeepSeek**, **Grok**, **OpenRouter**, or **Meta Muse** model from the dropdown. Then just type your request naturally in the chat box; if Agent Mode is enabled and a supported model is selected, the agent loop activates automatically.

> If a model from any other provider is selected, the request is handled by the regular (non-agentic) chat path.

All supported providers share the same tool registry, system prompt, safety gates and iteration limits; only the wire format differs (Anthropic `tool_use` blocks, OpenAI-compatible function `tool_calls`, or Gemini `functionCall`/`functionResponse` parts). When optional Jev Smart Routing is enabled, the provider receives a focused subset for confident single-purpose requests and the complete registry for complex, uncertain, or failed routing.

> 💡 **OpenAI note**: temperature is left at the model default for agent runs, so reasoning models (`o1`, `o3`, `o4`, `gpt-5`) work without extra configuration. `jmeter.ai.agent.max.tokens` maps to `max_completion_tokens`. For **gpt-5.1 and later** (`gpt-5.6-terra`, `gpt-5.6-sol`, ...) the agent automatically sends `reasoning_effort=none`, because those models reject function tools on `/v1/chat/completions` while reasoning is on, so tool calling works out of the box.

> 💡 **OpenAI-compatible provider note**: for DeepSeek, Grok, OpenRouter, and Meta Muse agent runs, `reasoning_effort` is not sent; the vendor default applies. For Meta Muse, agent runs go through Chat Completions rather than the Responses API used for plain chat, so the Thoughts card is not populated during agent runs.

> 💡 **Thinking in Agent Mode (Claude & Gemini)**: when the Thinking checkbox is on, each agent turn's reasoning accumulates in a collapsed **Thoughts** card next to the tool-activity group. Agent loops pay the thinking budget on *every* iteration; keep the effort at `medium`, or pin an agent-only level with `jmeter.ai.agent.thinking.effort` (empty = follows the toolbar).

### Questions from the agent

When a request is missing something the agent cannot read from the test plan, such as a target URL, load numbers, or a choice between approaches, it pauses the run and shows a **Question** card in the transcript instead of ending with a plain-text question.

- **Options**: a question with choices shows them as buttons. A card with one such question submits as soon as you click a choice.
- **Multiple choice**: questions that allow several answers show checkboxes.
- **Your own answer**: type in the card's text field and press Enter, or type in the message box and press Send. Text sent from the message box goes to the first unanswered free-form question and keeps its line breaks. In Wait delivery mode the message box is disabled during a run, so use the card's field.
- **Several questions**: one card can hold up to four questions. Answer the ones you want and choose **Submit**; the rest are reported as skipped.
- **Skip**: the agent continues with its best guess and states the assumption in its reply.
- **Stop**: ends the run and marks the card **Stopped**.

After you answer, the card collapses to a summary of each question and answer, and the same run continues. The activity log shows only "Answers received.", not what you typed. Question cards are available in Agent Mode in the chat panel only; Chat mode, Make it pass, the AI CLI terminal, and the MCP server do not use them.

### Java Request clients

Agent Mode checks loadable Java Request clients before choosing a class. For a custom client, provide the full class name and a trusted JAR path. Add the JAR under **Test Plan → Add directory or jar to classpath** (saved as `TestPlan.user_define_classpath`), then retry. JMeter adds new Test Plan classpath entries at runtime, so a new class added this way does not need a restart. Restart if you install through `lib/ext` or `search_paths`, or replace an already-loaded class. For distributed tests, install the JAR and dependencies at the configured paths on each engine.

Changing the class applies the new client's default parameters and retains existing values for matching names. The agent asks before substituting the bundled `JavaTest` or `SleepTest`, or switching to a JSR223 Sampler.

### Make it pass

Type `@fix` or click the **Make it pass** offer after a recording or a failed Agent test. Feather Wand backs up the plan, runs a real JMeter check with one user and one loop, and asks the selected Agent provider to repair failures using a restricted set of plan-editing tools. It also detects common soft failures such as an error page returned with HTTP 200, adds title-based response assertions, and installs View Results Tree and Summary Report listeners when missing. After a passing one-user run, it checks two users for two loops and repairs multi-user failures within the same round limit by default. JMeter results decide whether the plan passes. A result card includes a redacted plan diff, remaining failures, and an Open report action. Markdown reports are retained under `~/.jmeter-ai/fix-reports/`, keeping the latest 20.

Make it pass reports missing dependencies, such as a JDBC pool or a Java Request client JAR, before attempting repairs. Install or configure the dependency, then retry; Feather Wand does not replace the sampler.

Before the first run, Feather Wand shows the HTTP sampler and HTTP Request Defaults hosts and asks for confirmation. Host variables are resolved when their values are available; unresolved placeholders remain literal. Confirmed host sets are remembered only for the current JMeter session. The repair agent cannot remove, disable, or move requests; remove or weaken assertions; add or change scripts (JSR223, BeanShell, or `__groovy`-style functions) or non-HTTP samplers; or change Thread Group settings or variables used in hosts. A result card offers **Keep**, **Undo all**, and JMeter's **Save as** action. Undo all asks before discarding edits made after the fix finished. Automatic backups are saved under `~/.jmeter-ai/fix-backups/`; the newest ten are kept.

See [Make it pass settings](docs/configuration.md#make-it-pass) to change the repair-round limit, timeout, or final concurrency check.

### Optional Jev Smart Routing

[Jev](https://docs.typesafe.ai/concepts/system-one) is an optional TypeSafe judgment model used only to classify an Agent Mode request before the selected chat model starts. A confident single-purpose classification advertises a focused tool pack; complex requests, low confidence, or service failures receive the complete standard registry. Without a real `typesafe.api.key` Jev stays off entirely: no TypeSafe requests and no Jev card, even if the flags below are `true`.

```properties
jmeter.ai.typesafe.enabled=true
jmeter.ai.typesafe.agent.routing.enabled=true
jmeter.ai.typesafe.agent.routing.min.confidence=0.75
jmeter.ai.typesafe.agent.routing.expansion.enabled=false
jmeter.ai.typesafe.agent.routing.expansion.max=1
jmeter.ai.typesafe.agent.triage.enabled=false
jmeter.ai.typesafe.agent.triage.max.failures=5
typesafe.api.key=YOUR_TYPESAFE_API_KEY
typesafe.base.url=https://api.typesafe.ai
typesafe.model=jev-latest
typesafe.timeout.seconds=15
```

When enabled with a real API key, every request shows a dedicated **Jev Smart Route** card before agent activity. It identifies the selected route, confidence, focused/total tool counts, and the chat model that still performs the work. Uncertain routing shows that all tools are being used; a TypeSafe failure shows that standard Agent Mode is being used.

With `jmeter.ai.typesafe.agent.routing.expansion.enabled=true`, a focused pack also advertises an `expand_tools` escape hatch: if the model realises it needs a capability outside its pack, it can ask for more tools instead of giving up. Jev re-classifies the request with the model's stated need, the live tool set grows (never shrinks, capped by `expansion.max`, never beyond the full registry), and a second **Jev Expanded Tools** card lists what was added. The grown tool set is re-advertised to the provider on the model's next request, so newly added tools are actually callable for the API-backed models (Claude, OpenAI, Gemini, DeepSeek, Grok, OpenRouter, Meta Muse) and the subscription CLIs, whose tool protocol is re-issued in the next prompt. Newly exposed destructive tools still require the usual confirmation.

With `jmeter.ai.typesafe.agent.triage.enabled=true` (independent of routing), Jev also classifies failures reported by `get_test_results`. Each unique failure signature: sampler label, response code, and a bounded message gets one Choice judgment into a root-cause bucket (connection, timeout, 4xx/5xx, auth/session, assertion, script, config), capped at `triage.max.failures` signatures per run. The verdicts surface in a **Jev Failure Triage** card grouped by category with a dominant-cause callout, and an advisory summary is appended to the tool result so the chat model diagnoses from a categorized picture. When at least one failure is classified, triage on every backend (Jev, OpenAI Decisions and OpenRouter Decisions) then asks one extra `score` question for the whole run and shows a **severity** of Low, Medium, High or Critical on the card and in the advisory, for example "severity: High (88%)". The score uses the same confidence threshold; a low-confidence or failed score just leaves severity out and keeps the categories. Triage is advisory only: unavailable Jev, a missing key, or a clean run leaves the result untouched.

Jev never appears in the model picker, generates the answer, selects tool arguments, executes a tool, or bypasses destructive-operation confirmation. Feather Wand sends TypeSafe only the current request with attachment bodies removed plus, for triage, failure labels/codes/truncated messages; it does not send conversation history, the serialized test plan, element properties, result bodies, headers, cookies, or provider credentials. Leave either feature flag false to make zero TypeSafe requests and preserve the original Agent Mode path.

TypeSafe currently publishes Python and JavaScript/TypeScript SDKs; Feather Wand's Java 17 integration uses the documented [`POST /v1/systemone` HTTP API](https://docs.typesafe.ai/api) directly.

#### OpenAI Decisions backend

Routing and triage can run on the [OpenAI Decisions API](https://developers.openai.com/api/docs/guides/decisions) (`POST /v1/decisions`, public beta) instead of TypeSafe Jev. Each judgment is sent as a single `choice` question whose options are the route or failure categories, and OpenAI's per-option probabilities and confidence feed the same thresholds and fallbacks described above. It reuses your `openai.api.key`, so no TypeSafe key is needed:

```properties
jmeter.ai.judgment.provider=openai
jmeter.ai.typesafe.enabled=true
jmeter.ai.typesafe.agent.routing.enabled=true
jmeter.ai.typesafe.agent.triage.enabled=true
openai.api.key=YOUR_OPENAI_API_KEY
openai.decisions.model=gpt-6-luna
```

The `jmeter.ai.typesafe.*` flags, confidence threshold, expansion and triage limits, and `typesafe.timeout.seconds` apply to both backends; the cards are labelled **OpenAI Decisions** instead of **Jev**. Without a real `openai.api.key` the OpenAI backend stays off entirely, exactly like Jev without a TypeSafe key. The same data boundaries apply: only the current request (or failure label, code and truncated message) is sent. Requests go through the official `openai-java` SDK and honour `openai.base.url`, `openai.extra.headers` and `openai.max.retries`, so a corporate gateway must implement `/v1/decisions`; if it does not, routing shows the unavailable card and Agent Mode falls back to all tools. Decisions bills input tokens only.

#### OpenRouter Decisions backend (Microsoft-Decision-1)

Routing and triage can also run on [OpenRouter's Decisions API](https://openrouter.ai/docs/client-sdks/python/sdks/decisions/README.md) (`POST /api/alpha/decisions`, alpha) with [Microsoft-Decision-1](https://openrouter.ai/microsoft/microsoft-decision-1), Microsoft's small decision-scoring model that returns a calibrated probability for each fixed option instead of generating text. Each judgment is the same single `choice` question used by the other backends, and the per-option probabilities and confidence feed the same thresholds and fallbacks:

```properties
jmeter.ai.judgment.provider=openrouter
jmeter.ai.typesafe.enabled=true
jmeter.ai.typesafe.agent.routing.enabled=true
jmeter.ai.typesafe.agent.triage.enabled=true
openrouter.api.key=YOUR_OPENROUTER_API_KEY
openrouter.decisions.model=microsoft/microsoft-decision-1
```

The cards are named after the model's vendor: **Microsoft Decision** (for example "Microsoft Decision Smart Route") for `microsoft/*` models, **Jev** for `typesafe/*` models, and **OpenRouter Decisions** otherwise. Without a real `openrouter.api.key` the backend stays off entirely; TypeSafe and OpenAI keys never switch it on. `openrouter.decisions.model` accepts any model OpenRouter serves on the Decisions API (for example `typesafe/jev-1.13`), and `openrouter.base.url` defaults to `https://openrouter.ai/api/v1`. The same key and base URL are shared with OpenRouter Chat and Agent Mode. The Decisions endpoint normalizes `/v1` before calling the alpha API. The same data boundaries apply as for Jev. Microsoft-Decision-1 bills input tokens only.

#### Local Ollama embeddings backend (EmbeddingGemma)

Smart routing runs locally with no API key when Ollama is served on the default `localhost` endpoint; request text and embeddings stay on your machine. Feather Wand reports the selected backend in its separate anonymous telemetry; see [Privacy and telemetry](#-privacy-and-telemetry). Ollama's `POST /api/embed` compares the request with example requests for each tool pack; the closest pack wins. The similarity scores become per-pack probabilities, so the same confidence threshold, expansion and all-tools fallback apply:

```properties
jmeter.ai.judgment.provider=ollama
jmeter.ai.typesafe.enabled=true
jmeter.ai.typesafe.agent.routing.enabled=true
jmeter.ai.embeddings.model=embeddinggemma
```

Pull the model once with `ollama pull embeddinggemma` (about 620 MB). The backend reuses `ollama.host` and `ollama.port`, and `typesafe.timeout.seconds` as the request timeout. The examples are embedded on the first Agent Mode request and kept in memory for the JMeter session (until the Ollama endpoint or model changes), so later requests send one short embedding call (typically under 150 ms on a laptop CPU). The cards are labelled **EmbeddingGemma** (for example "EmbeddingGemma Smart Route") for EmbeddingGemma models and **Local embeddings** for any other embedding model. If Ollama is not running or the model is not pulled, routing shows the unavailable card, `jmeter.log` says what to run, and Agent Mode keeps all tools.

- **Compound requests:** when the router confidently identifies different packs across clauses, it uses all tools; otherwise it may focus based on the overall request.
- **Other embedding models:** any Ollama embedding model works, but the threshold and examples were tuned on the two EmbeddingGemma builds below. Check a new model with `FEATHER_WAND_OLLAMA_EMBED_MODEL=<model> mvn test -Dtest=EmbeddingAgentRequestRouterOllamaTest` before relying on it; low-confidence requests still fall back to all tools.
- **Routing only:** embeddings cannot answer triage or severity questions, so `jmeter.ai.typesafe.agent.triage.enabled` has no effect with this backend.
- **EmbeddingGemma 2:** Google's own `embeddinggemma-2` tags on Ollama currently need Apple's MLX runtime, so they only run on Apple Silicon Macs. On Windows and Linux the community GGUF build works: `ollama pull hf.co/ggml-org/embeddinggemma-2-GGUF:Q8_0`, then set `jmeter.ai.embeddings.model=hf.co/ggml-org/embeddinggemma-2-GGUF:Q8_0`. In our routing check EmbeddingGemma 1 made more confident picks, so it stays the default.

#### Local routing inside the plugin (no Ollama)

`jmeter.ai.judgment.provider=local` runs the same EmbeddingGemma router inside JMeter with ONNX Runtime, so it needs neither an API key nor Ollama:

```properties
jmeter.ai.typesafe.enabled=true
jmeter.ai.typesafe.agent.routing.enabled=true
jmeter.ai.judgment.provider=local
# optional
jmeter.ai.embeddings.local.model=onnx-community/embeddinggemma-300m-ONNX
jmeter.ai.embeddings.local.dir=~/.jmeter-ai/models
jmeter.ai.embeddings.local.download=true
jmeter.ai.embeddings.local.threads=
```

- **First use:** the first Agent Mode request starts a background download of the 4-bit model from Hugging Face (about 217 MB for EmbeddingGemma 1, 207 MB for EmbeddingGemma 2) into `~/.jmeter-ai/models/<repo>/<revision>/`. While it downloads, routing shows the unavailable card and Agent Mode keeps all tools. Both supported models are pinned to a revision and every file is checked by size and SHA-256 before it is used. Later JMeter sessions load the model from disk in about a second.
- **Offline or behind a proxy:** the download uses the JVM proxy settings (`-Dhttps.proxyHost`, `-Dhttps.proxyPort`). `jmeter.ai.embeddings.local.base.url` points it at a Hugging Face mirror. With `jmeter.ai.embeddings.local.download=false`, copy `onnx/model_q4.onnx`, `onnx/model_q4.onnx_data` and `tokenizer.json` into the folder named in `jmeter.log`.
- **Models:** `onnx-community/embeddinggemma-300m-ONNX` (EmbeddingGemma 1, the default) or `onnx-community/embeddinggemma-2-ONNX` (EmbeddingGemma 2, the model Quick Links uses). On the routing check below, EmbeddingGemma 1 made 21 confident picks and EmbeddingGemma 2 made 4, both with no wrong confident picks, so EmbeddingGemma 1 stays the default.
- **Runtime:** ONNX Runtime 1.24.3 runs on the CPU and uses half the CPU cores (at most 4) by default to preserve test headroom; `jmeter.ai.embeddings.local.threads` overrides that. On first use, the plugin downloads the ONNX Runtime JAR (about 40 MB) from Maven Central, verifies its SHA-256, and installs only the native libraries for your platform under `~/.jmeter-ai/onnxruntime/1.24.3/<os-arch>/`. On locked-down networks, set `jmeter.ai.onnx.runtime.url` to an internal mirror of the same JAR. The download supports Windows x64, Linux x64/aarch64, and Apple Silicon macOS only; Intel Macs and other OS/architecture combinations are unsupported, so use Ollama there.
- **Cost:** the model loads on the first routed request (about 1.2 s) and stays loaded for the JMeter session: about 50 MB of Java heap for the tokenizer plus roughly 300 MB of native memory for the model. One embedding takes about 20 ms on an 8-core CPU, and a routed request (the request plus its clauses) about 50 ms.
- **Licence:** the plugin does not bundle the model; it is downloaded from Hugging Face. EmbeddingGemma 1 is released under the [Gemma Terms of Use](https://ai.google.dev/gemma/terms), and the EmbeddingGemma 2 ONNX export is listed as Apache 2.0.
- **Check a model:** `FEATHER_WAND_ONNX_EMBED_MODEL=onnx-community/embeddinggemma-300m-ONNX mvn test -Dtest=EmbeddingAgentRequestRouterOnnxTest` runs the same accuracy check as the Ollama one.


### Claude vs. OpenAI vs. Gemini: How the Adapters Differ

The API-backed Agent Mode providers are driven through the exact same provider-neutral `ChatModel` seam (`start`/`next`) and share one `JsonSchemaMapper`, so every tool looks byte-identical across them; only the wire format differs:

| Aspect | Anthropic Claude (`anthropic-java`) | OpenAI (`openai-java`) | Google Gemini (`google-genai`) |
|--------|--------------------------------------|--------------------------|----------------------------------|
| Tool definition | `Tool` (native tool schema) | `ChatCompletionFunctionTool` (function-type only; non-function "custom" tool calls are ignored) | `FunctionDeclaration` inside a `Tool` |
| System prompt | Top-level `system` string, separate from `messages` | A message inside the rolling `messages` list | `systemInstruction` on the request config, separate from `contents` |
| Message roles | `user` / `assistant` only (tool outcomes ride back as a `user` turn of `tool_result` content blocks) | `system` / `user` / `assistant` / **`tool`** | `user` / `model` only (tool outcomes ride back as a `user` turn of `functionResponse` parts) |
| Tool-call arguments | Already a `JsonValue` → converted to a `Map` directly | A JSON **string** → parsed with Jackson (tolerates malformed JSON) | Already a `Map<String, Object>` - no parsing needed |
| Tool-result error signaling | Native `is_error` boolean | No native error flag; errors are conveyed via an `ERROR [...]` prefix in the content | No native error flag either; the same `ERROR [...]` prefix is also placed under an `error` response key |
| Model-specific quirks | None needed | `reasoning_effort=none` forced for gpt-5.1+ (else tool calls 400); temperature never sent (o1/o3/o4/gpt-5 reject non-default values) | JSON-Schema `type` keywords are upper-cased (`string` → `STRING`) to match Gemini's `Type` enum; `FunctionCall.id()` is rarely populated outside the Live API, so calls fall back to a positional id |

### Provider Support Roadmap

Feather Wand already talks to more providers than Agent Mode currently supports; most of the remaining gap is *wiring*, not feasibility, since several already share Claude's or OpenAI's SDK under the hood:

| Provider | Already in Feather Wand? | Tool-calling on the wire? | Adapter effort |
|----------|---------------------------|----------------------------|-----------------|
| **Anthropic Claude** | ✅ Agent Mode | Native `tool_use` | Done |
| **OpenAI** | ✅ Agent Mode | Native `tool_calls` | Done |
| **Google Gemini** | ✅ Agent Mode | Native `FunctionDeclaration`/`functionCall` via the official `google-genai` SDK | Done |
| **ChatGPT / Codex CLI** | ✅ Agent Mode | No native tool API; driven through a JSON tool protocol in the prompt over `codex exec` | Done |
| **Claude Code CLI** | ✅ Agent Mode | No native tool API; same JSON tool protocol over `claude -p` | Done |
| **OpenCode CLI** | ✅ Agent Mode | No native tool API; same JSON tool protocol over `opencode run` with restricted tools | Done |
| **DeepSeek** | ✅ Agent Mode | Yes: OpenAI-compatible `tools`/`tool_choice` (or Anthropic-compatible via `/anthropic`) | Done |
| **Grok (xAI)** | ✅ Agent Mode | Yes: OpenAI-style function tools | Done |
| **OpenRouter** | ✅ Chat and Agent Mode | OpenAI-compatible Chat Completions with tool-capable model discovery | Done |
| **Meta "Muse"** | ✅ Agent Mode | Yes: OpenAI-compatible function `tool_calls` on Chat Completions | Done |
| **Kimi K2/K3 (Moonshot AI)** | Not yet added | Yes: standard OpenAI-shaped `tools`/`tool_calls` | 🟢 Trivial (same "point `openai-java` at a new base URL" pattern) |
| **Poolside (Laguna models)** | Not yet added | Yes: OpenAI-compatible `tools`/`tool_choice` at `inference.poolside.ai` (also via OpenRouter/Bedrock) | 🟢 Trivial (same pattern) |
| **Mistral AI** | Not yet added | Yes: native function-calling, OpenAI-similar shape | 🟢 Trivial (same pattern) |
| **Alibaba Qwen** | Not yet added | Yes: OpenAI-compatible DashScope endpoint | 🟢 Trivial (same pattern) |
| **Zhipu GLM** | Not yet added | Yes: OpenAI-compatible tool calling | 🟢 Trivial (same pattern) |
| **Ollama (local)** | Plain chat only | Yes: `ollama4j` has native `Tools.Tool` registration for tool-capable local models (Llama 3.1+, Qwen, Mistral, ...) | 🟡 Medium (new adapter; also gated by which local model is pulled) |
| **AWS Bedrock** | Plain chat only | Yes: the `Converse`/`ConverseStream` API's `toolConfig` is provider-agnostic across every model family Bedrock hosts (Anthropic, Meta Llama, Mistral, Amazon Nova, Cohere, AI21) | 🟡 Medium, high leverage (one `BedrockToolAdapter` unlocks tool-calling for every Bedrock-hosted model at once) |
| **Cohere (Command R+)** | Not yet added | Yes, but its own (non-OpenAI-shaped) tool-use API | 🔴 Bespoke adapter needed |

### Agent Settings

See [Agent settings](docs/configuration.md#agent-settings) for approval defaults, agent limits, and routing and triage settings. The agent also follows your global AGENTS.md instructions; see [Custom System Prompts](#custom-system-prompts).

> 💡 **Undo support**: JMeter's Undo/Redo is disabled by default (`undo.history.size=0`). Add `undo.history.size=50` to `user.properties` and restart JMeter so you can Ctrl+Z agent-made changes. The agent will remind you once if it's off.

### Available Tools

The agent has up to 29 tools at its disposal. Jev Smart Routing can advertise a focused subset for one request, but all tools remain available through the standard fallback:

**Read**

| Tool | What it does |
|------|--------------|
| `get_tree_state` | Returns the full test-plan tree with element names, types, and enabled state. |
| `get_element_config` | Returns all properties of a specific element. |
| `get_variable_dependencies` | Given an element ID, lists literal variable references and candidate source labels. Read-only: no values or file reads; identifies candidate declarations, not runtime availability. Returns up to 100 references. |
| `get_element_children` | Returns the children of a specific element. |
| `get_element_schema` | Returns the property schema and allowed values for an element type. |
| `list_java_sampler_clients` | Lists loadable Java Request clients, including clients on the current Test Plan's classpath. |

**Write**

| Tool | What it does |
|------|--------------|
| `add_element` | Adds a new element under a parent, applying optional scalar and list properties in `config` before insertion. |
| `update_element_property` | Sets a scalar property (e.g. `HTTPSampler.path`) on an element; rejects unknown keys when a catalog suggestion exists. |
| `set_property_list` | Sets a flat string-list property (e.g. `ResponseAssertion` test patterns). |
| `set_structured_property_list` | Sets a structured list (e.g. `HeaderManager.headers`, `Arguments.arguments`, `AuthManager.auth_list`). |
| `delete_element` | Deletes an element and its subtree. **Confirmation gated.** |
| `toggle_element` | Enables or disables an element (disabled elements are skipped at run time). |
| `move_element` | Reparents an element to become the last child of a new parent. **Confirmation gated.** |
| `duplicate_element` | Deep-clones an element's subtree as the next sibling. |
| `rename_element` | Renames an element (non-destructive; reports the new tree-path id). |
| `reorder_element` | Repositions an element among its current siblings by index. |
| `parameterize_values` | Scans a scope for hard-coded values without changing anything. With selected `{value, variableName}` entries and a CSV filename, writes or appends CSV columns, replaces bounded values and adds or reuses a core CSV Data Set Config. **File writes are confirmation gated.** |

**Run**

| Tool | What it does |
|------|--------------|
| `run_test` | Checks readiness, then starts the test with JMeter's normal Start action. |
| `stop_test` | Stops the running test (`force=true` for immediate shutdown). |
| `get_test_results` | Runs the plan in a private engine, blocks until completion or timeout, and reports pass/fail counts with failure details. |

Before a plugin-initiated run, `run_test`, `get_test_results`, Make it pass, and Guided First Run check the tree they're about to run without editing it. Missing HTTP destinations (including scoped HTTP Request Defaults), JDBC pools, Module Controller targets, and unloadable Java Request or Backend Listener clients block the run. Messages identify the element and what to fix. Disabled branches are skipped, and unresolved variable references are warnings, not errors. JMeter's own Start button is unchanged.

**Correlation**

| Tool | What it does |
|------|--------------|
| `find_correlation_candidates` | Probes the test plan (1 thread/1 loop) and detects dynamic values that need correlation. |
| `apply_correlation` | Applies selected correlation candidates: adds extractors and rewrites matching values to `${variable}`. **Confirmation gated.** |

**File**

| Tool | What it does |
|------|--------------|
| `save_plan` | Saves the test plan to a `.jmx` file. |
| `open_plan` | Opens a `.jmx` file, replacing the current plan. **Confirmation gated.** |
| `import_plan_content` | Replaces the current plan with complete JMX text (max 1 MiB, no DOCTYPE); the result is unsaved until `save_plan`. **Confirmation gated.** |

**Interaction**

| Tool | What it does |
|------|--------------|
| `ask_user` | Shows up to four questions in a [question card](#questions-from-the-agent), each with up to six options, optional multiple choice, and a text field, then returns your answers. Chat panel only. |
| `import_requests` | Adds the requests of an attached OpenAPI/Swagger document or HAR recording as HTTP Request samplers in one step: a new Thread Group with HTTP Request Defaults, or under a parent you name. Takes an optional selection and target host. Chat panel only. |

**Skills**

| Tool | What it does |
|------|--------------|
| `load_skill` | Loads the full instructions for an enabled Agent Skill by exact name. Available when at least one skill is enabled. |
| `read_skill_file` | Reads a bounded reference file bundled with an enabled Agent Skill. Paths stay inside that skill's `references/` folder. Available when at least one skill is enabled. |

#### Inspect variable dependencies through Agent Mode or MCP

Call `get_variable_dependencies` with an `element_id` from `get_tree_state`.
The result counts distinct literal references and returns at most 100 candidate sources.
`references_truncated` means additional references were omitted. `truncated` also
covers shortened labels. Names up to 300 Unicode code points are exact; longer
names appear as `name_preview` and `name_sha256` with `name_truncated: true`,
never as a misleading literal `name`. A shortened source label is marked with
`source_label_truncated: true`. These are static findings, not a replay guarantee.

#### Parameterize values through Agent Mode or MCP

`parameterize_values` uses the same deterministic scanner, boundary-aware replacement, CSV writer and rollback as [Parameterize this](#parameterize-this). It makes no AI call itself and needs no provider key. First scan the scope using its id from `get_tree_state`:

```json
{"element_id":"Test Plan/Users/Login"}
```

Omitting `values` (or passing an empty array) returns `{dryRun:true,candidates:[...]}` without a confirmation prompt, file writes or plan changes. Each candidate contains `path`, `value`, a suggested `variable`, and `occurrences`. Apply chosen current values using `variableName` for each selection:

```json
{
  "element_id": "Test Plan/Users/Login",
  "values": [{"value": "alice", "variableName": "username"}],
  "filename": "data/users.csv",
  "delimiter": ",",
  "recycle": true,
  "stopThread": false,
  "shareMode": "shareMode.all"
}
```

`filename` is required for apply. Relative paths resolve against the saved `.jmx` directory; unsaved plans require an absolute path. Defaults are comma, recycle on, stop thread off and all-thread sharing. Other sharing modes are `shareMode.group` and `shareMode.thread`. Names must be valid and unique across existing CSV and User Defined Variables in scope. An enabled matching CSV config directly under the Thread Group is reused, preserving its consumer settings and appending columns to every existing row. Reuse requires matching delimiter and UTF-8 or default encoding. New files, overwrites and appends all use the normal `ToolConfirmationGate` policy. The result lists `variables`, `replacedCount`, the absolute `filePath` and whether reused settings were preserved. Plan changes are undoable when JMeter undo history is enabled; disk changes are not undone by Ctrl+Z.

Codex, Claude Code and OpenCode use the same registry-driven JSON tool protocol, so no client-specific setup is needed for this tool. Jev exposes it in correlation, plan-editing and plan-file packs.

### How It Works

1. You type a request in the chat box (e.g. *"Add an HTTP Request under the Thread Group and set its path to /login"*)
2. The agent reads the current tree state via `get_tree_state`
3. It reads the creation requirements with `get_element_schema`
4. It calls `add_element` with `config: {"HTTPSampler.path": "/login"}`
5. It verifies the configured element with `get_element_config` and summarizes the change

Use property keys from `get_element_schema` in `add_element.config`. For example, a Response Assertion can use
`{"Assertion.test_field":"Assertion.response_code","Assertion.test_type":8,"patterns":["200"]}`.
The agent asks for missing required values instead of inserting a blank element. Rejected configurations do not
change the tree or its undo history. Existing elements can still be edited with the scalar and list tools.

Each tool call and result is streamed to the chat in real time, so you can follow along. The agent's final answer is replayed token-by-token (gated by `jmeter.ai.streaming.enabled`).

### Safety

- **Plan review**: Interactive Agent Mode stages supported edits before applying them, according to its [approval mode](#plan-review-and-approval-modes). Whole-plan replacements, correlation, and CSV writes still show an **Allow/Deny** impact preview outside Full auto.
- **Bounded iterations**: The agent stops after `jmeter.ai.agent.max.iterations` (default 500) even if the task isn't complete.
- **Graceful degradation**: If the agent loop fails (API error, malformed response, etc.), it falls back to a plain-text answer describing what it attempted.
- **Undo**: All agent mutations fire the same JMeter tree-model events as GUI actions, so they're undoable with Ctrl+Z when `undo.history.size > 0`. After an undo, the agent history is rewritten so the next request reasons about the restored plan.

### Examples

Try these in the chat box with Agent Mode enabled and a Claude, OpenAI, Google Gemini, DeepSeek, Grok, OpenRouter, or Meta Muse model selected:

| Request | What the agent does |
|---------|-------------------|
| *Add an HTTP Request under the Thread Group and set its path to /login* | `get_tree_state` → `get_element_schema` → `add_element` with the path in `config` → `get_element_config` |
| *Disable the second HTTP Request* | `get_tree_state` → `toggle_element` |
| *Add a Response Assertion that checks for 200* | `get_tree_state` → `get_element_schema` → `add_element` with the assertion field, match mode, and patterns in `config` |
| *Move the JSON Extractor under the first HTTP Request* | `get_tree_state` → `move_element` (asks confirmation) |
| *Run the test and tell me if it passed* | `run_test` → `get_test_results` |
| *Find dynamic values that need correlation* | `find_correlation_candidates` |
| *Apply correlation for candidates 1 and 3* | `apply_correlation` (asks confirmation) |
| *Save the test plan to /tmp/my-plan.jmx* | `save_plan` |

### Dev Menu Items

For isolated manual testing, Feather Wand adds dev menu items, which start with **AI Dev:**, at the end of the **Feather Wand** menu that exercise individual tools against the selected tree node without going through the agent loop. These are intended for development and debugging:

- **AI Dev: Test add_element**: prompt for type/name, add under selected node
- **AI Dev: Test update_element_property**: prompt for property/value, update selected node
- **AI Dev: Test delete_element**: confirm, delete selected node
- **AI Dev: Test toggle_element**: prompt for true/false, toggle selected node
- **AI Dev: Test move_element**: prompt for destination parent id, move selected node

## 🔗 Connectors

Connectors let the agent use other systems while it works on your test: for example, read server metrics from Grafana for the time a load test ran and relate a latency rise to what the servers were doing. A connector is an [MCP](https://modelcontextprotocol.io) server that Feather Wand starts on your machine or reaches by URL. This is the opposite direction to [Feather Wand as an MCP Server](#-feather-wand-as-an-mcp-server), where an outside client drives JMeter.

Open **More actions > Connectors…**. One window lists every connector on the left and shows the selected one's settings on the right: fill them in, tick **Use in Agent mode** and choose **Save**. Each connector's page explains where its values come from and links to the vendor's setup guide.

| Connector | What you need |
|---|---|
| **Grafana** | [`uv`](https://docs.astral.sh/uv/) on the PATH (the default command is `uvx mcp-grafana`), your Grafana URL, and a [service account token](https://grafana.com/docs/grafana/latest/administration/service-accounts/) with Viewer access. The URL can be a local, internal or Grafana Cloud address |
| **GitHub** | A [personal access token](https://github.com/settings/personal-access-tokens/new). Uses GitHub's hosted MCP server at `https://api.githubcopilot.com/mcp/`; a fine-grained, read-only token is enough to read issues, pull requests and code |
| **Slack** | A user token (`xoxp-...`) from your own internal Slack app, with the scopes for what the agent should do. Uses Slack's hosted MCP server at `https://mcp.slack.com/mcp`, which only accepts internal or Marketplace apps ([Slack's guide](https://docs.slack.dev/ai/slack-mcp-server/)) |
| **Jira** | Your Atlassian email and an [API token](https://id.atlassian.com/manage-profile/security/api-tokens). Uses Atlassian's hosted MCP server at `https://mcp.atlassian.com/v2/mcp` for Jira Cloud; an org admin must allow API token sign-in for the MCP server ([Atlassian's guide](https://support.atlassian.com/atlassian-ai-gateway/docs/configure-authentication-via-api-token/)). For a service account key, leave the email empty |
| **Add custom server** | Any MCP server that runs as a local command over stdio (with its environment variables), or one reached by an `https` URL (the same box then holds its request headers, for example `Authorization=Bearer <token>`) |

How it works:

- **Agent mode only.** Chat mode and the built-in MCP server never see connector tools.
- **Test connection** starts the server and lists its tools. For a server started as a command, such as Grafana, it does not check the URL or token; a wrong one shows up as an error the first time the agent uses a tool. For a server reached by URL, such as GitHub, a wrong token is reported right away. Tick the ones the agent may use. Read-only tools are ticked by default; tools that change data are not.
- **Tools that change data ask first.** Each call shows the values being sent, with **Don't allow**, **Allow once** and **Always allow this tool**. Unticking the tool, or changing the connector's command or settings, takes the always-allow choice back.
- **Run window.** The agent can read when the last test started and ended (`get_last_run_window`) and queries the connector for exactly that period. It covers tests started from this JMeter window, not Remote Start runs on other machines.
- **Tool names** are prefixed with the connector, for example `grafana_query_prometheus`.
- Servers start on the first Agent message that needs them and stop when JMeter closes. Results longer than 20,000 characters are cut, and the agent is told to treat what a connector returns as data, not instructions.

Tokens are saved the same way as provider API keys: in plain text in JMeter's `user.properties`, as `jmeter.ai.connector.<id>.env.<NAME>`. Use a read-only token where the system offers one. A server reached by URL must use `https` (plain `http` is accepted for `localhost` only), is sent the headers you entered and nothing else, and redirects are not followed, so a token only goes to the address you typed. Servers that sign in through a browser (OAuth) are not supported.

## 🔌 Feather Wand as an MCP Server

Feather Wand can run a [Model Context Protocol](https://modelcontextprotocol.io) server inside JMeter, so Claude Code, Grok Build, VS Code, Devin, ChatGPT or any other MCP client can read, edit, run and analyze the test plan open in your JMeter GUI. The client gets the same tools as [Agent Mode](#available-tools), with the same names and parameters, and every change shows up in the JMeter tree as it happens. No AI provider key is needed in Feather Wand for this: the client brings its own model.

### Starting the server

1. In JMeter, open **Feather Wand > MCP Server...** and click **Start server**.
2. To start it every time JMeter starts, add `jmeter.ai.mcp.server.enabled=true` to `user.properties`.
3. The server listens on `http://127.0.0.1:7397/mcp`. Change the port with `jmeter.ai.mcp.server.port`.

See [MCP server settings](docs/configuration.md#mcp-server-settings) for auto-start and port defaults.

### Connecting a client

The **Feather Wand MCP Server** window shows the setup for each client with your token filled in, and a link to the client's own MCP guide. Click **Copy setup** and paste it:

**Claude Code** (run in a terminal, [guide](https://code.claude.com/docs/en/mcp)):

```bash
claude mcp add --transport http feather-wand http://127.0.0.1:7397/mcp --header "Authorization: Bearer <token>"
```

**Grok Build**, formerly Cursor (`~/.cursor/mcp.json`, or `.cursor/mcp.json` in a project; it still uses Cursor's folder, [guide](https://docs.grok.com/build/agents-window/mcp)), and **Devin**, formerly Windsurf (`~/.config/devin/mcp_config.json`, or `%APPDATA%\devin\mcp_config.json` on Windows, [guide](https://docs.devin.ai/cli/extensibility/mcp/configuration)):

```json
{
  "mcpServers": {
    "feather-wand": {
      "url": "http://127.0.0.1:7397/mcp",
      "headers": { "Authorization": "Bearer <token>" }
    }
  }
}
```

**VS Code**, with GitHub Copilot (`~/.copilot/mcp-config.json`, [guide](https://code.visualstudio.com/docs/agents/reference/mcp-configuration)):

```json
{
  "mcpServers": {
    "feather-wand": {
      "type": "http",
      "url": "http://127.0.0.1:7397/mcp",
      "headers": { "Authorization": "Bearer <token>" },
      "tools": ["*"]
    }
  }
}
```

**ChatGPT** (`~/.codex/config.toml`, which the desktop app shares with the Codex CLI and IDE extension, [guide](https://learn.chatgpt.com/docs/extend/mcp)):

```toml
[mcp_servers.feather-wand]
url = "http://127.0.0.1:7397/mcp"
http_headers = { "Authorization" = "Bearer <token>" }
```

Clients that only speak stdio can connect through [`mcp-remote`](https://www.npmjs.com/package/mcp-remote): `npx -y mcp-remote http://127.0.0.1:7397/mcp --header "Authorization: Bearer <token>"`.

Then ask the client something like *"Open checkout.jmx in JMeter, add a Response Assertion for HTTP 200 to every sampler, run it and tell me which requests fail."*

### Security

- **Loopback only.** The server binds `127.0.0.1`, so other machines on your network cannot reach it.
- **Token required.** Every request needs `Authorization: Bearer <token>`. The token is a random 256-bit value stored in `~/.jmeter-ai/mcp-token` (readable only by you on macOS and Linux). Click **New token** to replace it; clients set up with the old one stop working.
- **No browser access.** Requests carrying a non-local `Origin` header are refused, so a web page cannot talk to the server even through DNS rebinding.
- **Destructive tool confirmations.** `delete_element`, `move_element`, `open_plan`, `import_plan_content`, `apply_correlation` and file-writing `parameterize_values` calls wait for you to click **Allow** in JMeter, unless the default agent mode is Full auto. MCP does not use interactive plan review cards or the composer override. Tool annotations tell the client which tools are read-only and which are destructive.
- **Nothing is saved behind your back.** Edits stay in the open plan until the client calls `save_plan` or you save in JMeter.

### Limits

- The server needs the JMeter GUI to be open; it does not run in non-GUI (`-n`) mode.
- It uses the MCP Streamable HTTP transport with JSON replies (protocol versions `2025-06-18`, `2025-03-26` and `2024-11-05`). It offers tools only, with no resources, prompts or SSE stream.
- `get_test_results` and `find_correlation_candidates` run the plan and block until it finishes, so keep thread counts and durations small when a client calls them.
- Edits and runs go one at a time, even across clients, so two clients cannot change the tree under each other. A call that waits more than 5 seconds for the previous one gets a `busy` error and can retry. Read tools wait for an edit in progress so they never see half of it, but keep working during a long run; `stop_test` always runs at once. When too many requests arrive together, the extras get HTTP 503, but `ping` and `stop_test` still get through.

## 🧩 Headless daemon for IDE integrations

Feather Wand can run without the JMeter Swing UI as a headless local service for editor integrations such as the [VS Code Agent View](https://github.com/QAInsights/vscode-feather-wand). The daemon uses the same JMeter engine, providers, Chat and Agent Mode orchestration, plan review, smoke runs, correlation, connectors and MCP tools as the plugin, while the owning IDE supplies the user interface.

The daemon is designed to be launched and owned by an editor extension. From a source checkout, `scripts/run-daemon.sh` starts it against a JMeter installation:

```bash
JMETER_HOME=/path/to/apache-jmeter-5.6.3 scripts/run-daemon.sh \
  --plan /path/to/test-plan.jmx \
  --port 0 \
  --watch-stdin
```

`--port 0` selects a free loopback port. Startup prints one JSON line on stdout with `ready`, `port`, `token`, `url`, `mcpUrl` and `version`; `--watch-stdin` shuts the daemon down when the parent process closes stdin. Clients can also shut it down with `POST /api/v1/shutdown`.

The service exposes:

- **REST** endpoints under `/api/v1/*` for plans, elements and JSR223 scripts, smoke runs, Workload Preflight, workload calculation, SLA application, correlation scans and application, providers and models, sessions, attachments, chat turns, quick replies, prompt library entries, settings, connectors, spend limits and shutdown.
- **Server-Sent Events** at `/api/v1/events` for streaming chat tokens, agent progress, plan review requests, question cards and confirmation gates.
- **Streamable HTTP MCP** at `/mcp` for headless-compatible Feather Wand tools.
- **Recording controls** for manual proxy and AI browser capture through `/api/v1/record/start`, `/step` and `/stop`.

Security matches the GUI MCP server: the daemon binds only `127.0.0.1`, every REST, SSE and MCP request requires `Authorization: Bearer <token>`, and requests with a non-local browser `Origin` are refused. Pass `--token` or `--mcp-token-file` when the embedding IDE needs a known token; otherwise a random 256-bit token is generated for that process.

## 💨 Streaming AI Responses

All configured AI services that support streaming provide real-time responses. AWS Bedrock uses the ConverseStream API for compatible chat models. Responses appear token-by-token as they are generated. While output grows, the transcript keeps your scroll position and text selection: reading earlier replies stays put, selections remain highlighted when the stream completes, and chat follow resumes through reply layout changes.

| Control | What it does |
|---------|--------------|
| **Stop** | Appears next to the Send button during streaming; click to cancel mid-response. |

**Disable streaming:**

```properties
jmeter.ai.streaming.enabled=false
```

## 🧠 Thinking & Effort

The **Thinking** menu appears beside the model when it supports reasoning. Use the checkbox in the menu to turn thinking on or off where supported. Choosing `none` turns thinking off. Other effort levels turn it on. In narrow panels, the menu shows just the brain icon and current setting. Reasoning streams into a collapsible **Thoughts** card above the answer, in both plain chat and Agent Mode.

Effort levels shown in the dropdown come straight from the vendored per-model data (models.dev), so newer levels like `xhigh`/`max` appear automatically where supported.

| Model family | Thinking checkbox | Effort levels | Notes |
|---|---|---|---|
| Claude 4.x (Anthropic, Bedrock) | yes | low / medium / high / max | Thinking budget per level (property-overridable); temperature is dropped and `max_tokens` auto-bumped when thinking is on |
| Claude 5 (fable) | yes | low / medium / high / xhigh / max | Adaptive thinking + `output_config` effort; summarized thoughts shown in the Thoughts card |
| OpenAI o1 / o3 / o4 | always on | low / medium / high | `reasoning_effort` |
| OpenAI gpt-5* | always on | minimal / low / medium / high | `reasoning_effort` |
| OpenAI gpt-5.x | yes (off -> `none`) | none / low / medium / high | Agent Mode still forces `none` (chat-completions rejects tools + effort) |
| Gemini 2.5 Flash | yes | low / medium / high | `thinkingBudget`; unchecked sends budget 0 (thinking disabled) |
| Gemini 2.5 Pro | always on | low / medium / high | `thinkingBudget` (Pro cannot disable thinking) |
| Gemini 3 | always on | low / high | `thinkingLevel` |
| Ollama (thinking models) | yes | low / medium / high | Capability probed live via `/api/show`; UI overrides `ollama.thinking.*` properties |
| Grok 4.5 | always on | low / medium / high | `reasoning_effort` (cannot be disabled); summarized reasoning shown in the Thoughts card |
| Meta Muse Spark | always on | minimal / low / medium / high / xhigh | `reasoning_effort` via the Responses API with `reasoning.summary`; summary shown in the Thoughts card (verbosity via `meta.reasoning.summary=auto\|concise\|detailed`, default `auto`) |
| Bedrock: Claude | yes | low / medium / high / max (+ xhigh on newer) | Thinking JSON in `additionalModelRequestFields` (budget or adaptive) |
| Bedrock: Nova 2 Lite | yes | low / medium / high | `reasoningConfig.maxReasoningEffort`; off by default; `high` drops temperature per AWS requirement |
| Bedrock: OpenAI (gpt-oss, gpt-5.x) | gpt-5.x only | low / medium / high (+ none / xhigh / max on gpt-5.x) | `reasoning_effort` (snake_case) |
| Bedrock: others (deepseek, qwen, glm, kimi, ...) | always on | - | No params sent; reasoning shown in the Thoughts card when streamed |
| DeepSeek reasoner | always on | - | Reasoning is shown in the Thoughts card |

**Defaults via properties:**

```properties
jmeter.ai.thinking.enabled=false
jmeter.ai.thinking.effort=medium
# Optional Anthropic budget overrides (tokens):
#anthropic.thinking.budget.low=2048
#anthropic.thinking.budget.medium=8192
#anthropic.thinking.budget.high=16384
```

The `ollama.thinking.mode` / `ollama.thinking.level` properties now act as defaults for the Ollama toolbar controls; the UI choice wins once changed.

**How capability detection works:** whether a model supports reasoning - and exactly which effort values it accepts - comes from a vendored copy of [models.dev](https://models.dev) data (`src/main/resources/org/qainsights/jmeter/ai/reasoning/model-capabilities.json`), refreshed at build time via `scripts/update-model-capabilities.sh` (review the git diff like any dependency bump). Nothing is fetched at runtime; models absent from the file simply hide the controls, and dated/variant ids from live provider APIs resolve to their family entry. Ollama is the exception: its local `/api/show` endpoint reports real per-model capabilities (`thinking`, `vision`, ...), so the toggle is probed live on selection (optimistically shown until the probe answers).

## 📎 File Attachments

Attach files to your chat messages and let the AI analyze them - built for performance-engineering workflows: *"why did p99 spike?"*, *"any errors in this run?"*, *"compare these two result files"*.

**Ways to attach:**
- **Paperclip menu** (bottom-left of the input box): *Attach file…*, *Attach jmeter.log* (resolved automatically from the JMeter bin directory), or *Attach recent results…* (chooser pre-pointed at bin).
- **Drag & drop** a file onto the message field.
- **Paste** a copied file or screenshot with `Ctrl+V` (`Cmd+V` on macOS).

Pending attachments appear as **chips** above the input (name · size · mode). Click a text chip to switch **smart ↔ raw** processing; × removes it. The sent message shows the same chips in the transcript.

**Image & screenshot attachments (vision models):**
- Paste any clipboard image (Windows Snipping Tool / PrintScreen, macOS Screenshot including Retina displays, Linux X11/Wayland) or drop/paste `.png`, `.jpg`, `.jpeg`, `.webp`, or `.gif` files up to 5 MB.
- Works in both Chat Mode and Agent Mode on vision-capable models from Anthropic Claude, OpenAI (Chat Completions and Responses API), Google Gemini, OpenRouter, Grok, and Meta Muse.
- If the currently selected model does not support images, Feather Wand skips the upload and shows a brief inline notice above the input box without modal popups. Switching to a text-only model later in the same chat omits earlier images cleanly so text follow-ups keep working.
- Attached images are preserved when chats are autosaved and restored from **Recent chats**.

#### Import an API spec or HAR

Attach an OpenAPI 3 or Swagger 2 description (JSON or YAML) or a browser `.har` recording in Agent Mode and ask for a test, for example "build a load test from this".

- **What the model sees:** a numbered list of the operations or recorded requests with servers and auth schemes, not the file. HAR response bodies are dropped when the file is attached (the chip shows the size without them), and static assets (images, scripts, styles, fonts) are left out. The chip shows what was detected, for example `OpenAPI, 42 operations`.
- **How requests are added:** the agent calls `import_requests`, which reads the whole attached file and creates the samplers with their paths, query and form parameters, headers and bodies. No model call is involved, so nothing is dropped or reworded. By default they go into a new Thread Group with HTTP Request Defaults (plus a Cookie Manager for a HAR); the open plan is never replaced. The change goes through [plan review](#plan-review-and-approval-modes) like any other edit.
- **Supported versions:** OpenAPI 3.0 and 3.1, and Swagger 2.0, in JSON or YAML. An OpenAPI 3.2 file loads as a 3.x file, but its `query` method, `additionalOperations` and `in: querystring` parameters are ignored. HAR 1.2, the format Chrome, Firefox, Edge and Safari export. References to other files or URLs (`$ref`) are not followed.
- **Subset and host:** the agent can import selected requests by number, range or operation id, and point them at another host such as staging. If you did not say which, it asks with a [question card](#questions-from-the-agent). One call imports at most 200 requests.
- **Credentials:** `Cookie` headers are not copied. `Authorization`, API key, token and CSRF headers become JMeter variables such as `${authorization}`, and the agent lists the variables left to define. OpenAPI path parameters become variables such as `${petId}`.
- **Bodies and parameters from a spec:** examples, constants, defaults and the first enum value are used when the spec has them, otherwise placeholder values by type. Array query parameters follow the spec's `style` and `explode` (repeated parameters by default). A relative server such as `/api/v3` and operation-level servers are kept in the sampler path and host.
- **Replay of a HAR:** a request recorded with a redirect status is added with Follow Redirects off, because the page it led to is imported as its own sampler. Recorded text containing `${` is stored as `${__char(36)}{` so JMeter sends it as recorded instead of evaluating it. A request to another host carries its own host and port.
- **Query strings:** GET parameters go in the sampler's parameter table; for other methods they stay in the path.
- **Not covered:** fetching a spec from a URL, Postman collections, cURL, multipart uploads, GraphQL and gRPC. Raw mode sends the file text as is and turns the import off for that attachment.

**Smart vs. raw processing:**

| Mode | What the model receives |
|---|---|
| **smart** (default) | `.jtl`/`.csv` results → compact digest: sample count, error rate, avg/median/p90/p95/p99, throughput, per-label breakdown, slowest + failing samples. Log files → ERROR/WARN lines (capped), counts by logger, exceptions with stack lines, first/last lines. OpenAPI/Swagger (JSON or YAML) and `.har` files → numbered request list (see [Import an API spec or HAR](#import-an-api-spec-or-har)). Other text → head + tail excerpt. |
| **raw** | Head + tail of the file within the character budget, with an explicit truncation marker. |

Attachments are inlined as text at request time, so they work on **every provider** - no vision or document-upload capability needed. Follow-up questions re-include the file automatically until the history window trims it. Each message can carry up to 3 attachments (configurable), files up to 10 MB (`.har` recordings up to 50 MB), and only valid UTF-8 text files are accepted.

```properties
# Processing mode: smart (default) or raw
#jmeter.ai.file.mode=smart
# Character budget for excerpts/digests (default 50000)
#jmeter.ai.file.max.chars=50000
# Max attachments per message (default 3)
#jmeter.ai.file.max.count=3
```

## 💾 Conversation Persistence & Export

Every conversation is **autosaved after each turn** to `~/.jmeter-ai/sessions/` - one JSON file per conversation, including attachment contents, the model in use, and per-turn timestamps. Starting a new chat (the **+** button) archives the current session and begins a fresh one; the directory keeps the 20 most recent sessions.

**Restore on startup** is opt-in: with the property below, reopening the chat panel brings back the last conversation - transcript, history (so follow-ups keep their context), attachments, and the model it used.

```properties
# Restore the last conversation when the chat panel opens (default false)
#jmeter.ai.session.restore=true
```

> ⚠️ Sessions are stored **unencrypted**, including the full text of attached logs/results. Avoid attaching files that contain credentials or secrets.

**Export for reports:** the **Export** menu in the chat header writes the current conversation as **Markdown** (paste into tickets/wikis) or a self-contained styled **HTML** page - file attachments appear by name. Perfect for attaching AI analysis to a test report.

## 📊 Context & Cost Stats

The meter below the message box shows context usage. Hover over it for token counts and estimated session cost.

- **Context fill** - how much of the selected model's context window your conversation uses. When an API provider reports usage, the latest server prompt size is used; until then it falls back to an estimate over the history with attachments inlined, marked with `~`. Attachments are the usual context hogs - watch this number when you attach big logs.
- **Session cost** - cumulative cost of API calls, priced per call at [models.dev](https://models.dev) list prices from the vendored catalog (the same daily-refreshed file that powers the model picker's metadata). Hidden when the catalog has no pricing for the model (e.g. some Grok models); local Ollama models never show cost.

The one-shot CLI providers do not feed token usage into the chat's session-cost total, so their context remains locally estimated.

### Spend guard

Set a limit on estimated spend so a long Agent Mode run or a busy day cannot run up an unexpected bill. Open **Settings** and choose **Spend limits**, or set the properties directly:

| Property | Limit |
|---|---|
| `jmeter.ai.spend.limit.conversation` | USD per conversation |
| `jmeter.ai.spend.limit.day` | USD per day, across conversations and JMeter restarts |
| `jmeter.ai.spend.limit.month` | USD per calendar month |

All three are off by default. With a limit set:

- The readout shows spend against the limit closest to being reached, for example `3% · $0.42 / $5.00 today`.
- At 80% the readout turns amber and one notice appears in the chat.
- At 100% the next request is not sent. A prompt asks whether to **Continue past limit** or **Stop**. Continuing lifts the block for the rest of that conversation, and the readout keeps showing the overage (`$5.40 / $5.00 today`). A new conversation asks again.
- Agent Mode and Make it pass are checked before every model call, so a run stops between turns after the current tool batch finishes, never in the middle of a plan edit. If you choose to continue, the run carries on from where it paused.
- `@usage` lists spend for the conversation, day and month, and this month's spend per model.

Chat, Agent Mode, Make it pass, AI sample rows and Ask AI in Workload Designer all count towards the limits. Daily totals per model are stored in `~/.jmeter-ai/spend.json` (override with the `jmeter.ai.spend.file` JVM system property).

What the guard cannot do:

- Spend is an estimate at [models.dev](https://models.dev) list prices. Cached-token discounts and gateway pricing are not modelled, so your provider's bill can differ.
- One request can overshoot a limit, because its cost is known only after the reply.
- Models with no catalog price, local Ollama and Apple on-device models, and CLI providers that report no token counts add nothing to the total.
- It is a local guard: deleting the file resets it. Set hard caps in your provider's console as well.

Hover the label for the exact breakdown: precise context count and percentage, session input/output tokens over N responses, and the exact estimated cost. The denominator hides for models with unknown context windows (e.g. local Ollama models), and the label resets when you start a new conversation.

At the end of an Agent Mode run, the per-turn usage table appears in `jmeter.log`. It is also included for completed repair rounds in the Make it pass reports in `~/.jmeter-ai/fix-reports/`. `turn` is the model call number, starting at 1. `fresh` counts uncached input tokens; `cache read` and `cache write` count input tokens read from and written to the provider's cache. `output` counts generated tokens, including `reasoning` tokens when reported. `tools` is the number of tool definitions sent, `schema chars` is their approximate character count, and `request chars` is the approximate character count of the whole request. `status` distinguishes successful calls (`ok`) from failed calls (`failed`). A `-` in a count column means the count is unavailable. The Codex and Claude Code CLI adapters report no token counts.

Agent Mode requests sent directly to Anthropic use a five-minute prompt cache for eligible tools, system instructions, and conversation history. This does not shorten the prompt or change what the model is asked to do. Check `cache read` and `cache write` in the usage table to see whether caching applied. The first turn can cost more because it writes the cache; later turns can reuse it until it expires or the tool set changes. Custom Anthropic gateways keep their existing request format.

Agent Mode sends a short unchanged notice when a large tree snapshot exactly matches the latest full snapshot in the same run. The full snapshot remains in the conversation, and changed snapshots are sent in full. This reduces repeat input without rewriting the cached prefix.

## 🎬 Browser Recording

Record a real browser session into a JMeter test plan without leaving the chat. Recording is **off by default**; enabling it adds a recording control panel to the chat panel. Traffic is captured through JMeter's built-in proxy recorder into a *Recording Controller* (the same shape as JMeter's `recording.jmx` template, with its suggested excludes), then finalized into a proper plan - think-time injection and artifact cleanup included.

```properties
# Master switch (default false) - adds the recording control panel to the chat
jmeter.ai.record.enabled=true

# Optional knobs (defaults shown):
#jmeter.ai.record.artifacts.dir=          # empty = java.io.tmpdir/jmeter-ai-recordings
#jmeter.ai.record.retention.days=7
#jmeter.ai.record.think_time.scale=1.0    # 1.0 = think time as recorded
#jmeter.ai.record.think_time.min.ms=0
#jmeter.ai.record.think_time.max.ms=10000
#jmeter.ai.record.tool.output.max.chars=  # empty = 8000 (~2000 tokens)
#jmeter.ai.record.max.iterations=500       # maximum agent iterations per recording
```

The recording agent defaults to 500 iterations and can be adjusted with `jmeter.ai.record.max.iterations`.

## 💡 Suggested Next Message

After a reply, the empty chat input shows the message you are most likely to send next in grey, for example "Run it with 5 users and show me the failed samples". The model writes it as part of the same reply, from what was just said and done, so it costs no extra request.

- **Tab** or **Right arrow** turns the suggestion into normal text you can edit, and **Enter** sends it.
- Typing anything else replaces it, and **Esc** dismisses it. A suggestion is never sent unless you accept it first.
- When the model offers alternatives, they appear as follow-up chips above the input.
- No suggestion is shown when the reply asks you a question.

It works in Chat and Agent modes and is on by default. Turn it off under **Settings > Suggest next message** (this also removes a suggestion already in the input), or with:

```properties
jmeter.ai.next.step.suggestions=false
```

## 🔔 Response Chime

Get an audible cue when the AI finishes responding so you can multitask across windows.

```properties
jmeter.ai.response.chime=true
```

Two chimes are bundled. Pick one from the **Chime sound** dropdown in Settings. Choosing a sound plays it, including the one already selected, so you can compare them before turning the chime on.

| Chime | Property value | Sound |
|-------|----------------|-------|
| **Feather Touch** (default) | `feather-touch` | Soft, lower tone |
| **Ramp-Up** | `ramp-up` | Brighter, one step higher |

```properties
jmeter.ai.response.chime.sound=ramp-up
```

## 🐾 Pets

A draggable animated companion that lives on the JMeter canvas and reacts to your test runs. The pet gets excited when a test starts, works while samplers run, frowns on sampler failures, and celebrates clean runs. Drag it anywhere on the screen.

<div align="center">

<img src="./images/jmeter-pets.png" alt="Feather Wand pets" width="700">

</div>

**Available pets:** `quill` (default), `glim`, `peacock`, `monkey`, and up to three custom pets

```properties
# Enable the companion pet (off by default)
jmeter.pet.enable=true

# Which pet to show: quill, glim, peacock, monkey, custom, custom2, or custom3
jmeter.pet.name=quill

# Your own pets, up to three: the absolute path to a transparent PNG atlas, and a name
# Export one from https://robots.dosa.dev/ using Download for Feather Wand
#jmeter.pet.custom.path=/path/to/spritesheet.png
#jmeter.pet.custom.name=Hex
#jmeter.pet.custom2.path=/path/to/rover.png
#jmeter.pet.custom2.name=Rover
#jmeter.pet.custom3.path=/path/to/pixel.png
#jmeter.pet.custom3.name=Pixel

# Render scale (0.25 - 2.0); 0.5 shows the pet at about 96x104 pixels
jmeter.pet.scale=0.5
```

To add your own mascots, open **Settings > Interface > Custom pets**. **Create a pet** opens [robots.dosa.dev](https://robots.dosa.dev/), where the easiest source is **Download for Feather Wand**. **Add pet** then saves the PNG with a name and switches to it. Pick, rename or remove your pets there too. A custom PNG uses the same 8-column × 9-row atlas contract described below; if it cannot be loaded, Feather Wand falls back to Quill.

See [Pet settings](docs/configuration.md#pet-settings) for the available properties and defaults.

Invalid values never fail; they log a warning and fall back to the defaults above.

### Animation States

Each pet spritesheet is an 8-column × 9-row atlas (192×208 px cells). Frame counts are auto-detected per row by scanning for the first fully transparent cell, so no per-pet frame configuration is needed. The nine rows map to these states:

| Row | State | Loops | When it plays |
|-----|-------|-------|---------------|
| 0 | `IDLE` | yes | Resting between runs |
| 1 | `RUNNING_RIGHT` | yes | Dragging the pet right |
| 2 | `RUNNING_LEFT` | yes | Dragging the pet left |
| 3 | `WAVING` | no | Celebrating a clean run |
| 4 | `JUMPING` | no | Reacting to a test run starting |
| 5 | `FAILED` | no | A sampler failed or a run ended with failures |
| 6 | `WAITING` | yes | Reserved for a future durable waiting hook |
| 7 | `RUNNING` | yes | Active test execution |
| 8 | `REVIEW` | yes | AI chat analysis and review |

Looping states play continuously; one-shot states play a fixed number of loops and then revert to the animator's base state.

## 💻 Multi-AI CLI Terminal

<div align="center">

<img src="./images/feather-wand-terminal.png" alt="Feather Wand AI CLI Terminal logo" width="140">

</div>

An embedded interactive terminal (JediTerm) that brings agentic AI CLIs directly into JMeter. The same terminal mark appears in the Feather Wand menu, toolbar, and terminal header.

**Supported CLIs:** Claude Code · OpenAI Codex · OpenCode · Antigravity · Grok CLI

**How it works**
1. Install one or more CLIs on your `PATH`.
2. Feather Wand auto-detects them on startup.
3. Pick a CLI from the dropdown in the terminal header.
4. The terminal receives your open `.jmx` context via an auto-generated `CLAUDE.md`.
5. Use natural language to run tests, parse JTL files, refactor scripts, and more.

**Buttons**
- **Reload**: refresh the test plan from disk.
- **Ctx**: resend the current test-plan context.

**Architecture**
Built on an Adapter Pattern: `AiCliAdapter` → `BaseCliAdapter` → concrete adapters (`ClaudeCodeCliAdapter`, `OpenAiCodexCliAdapter`, ...). To add a new CLI, implement `AiCliAdapter` and register it in `detectAvailableClis()`.

> ⚠️ **Caution**: AI CLIs can execute commands and modify files. Review each CLI's documentation before enabling.

### CJK / font support

See [terminal font settings and examples](docs/configuration.md#terminal-font--cjk-support) for font selection and CJK fallback.

## 🗝️ API Configuration

### Quick Setup

See [Provider API quick setup](docs/configuration.md#provider-api-quick-setup) for where to get credentials and which properties to set.

Set `jmeter.ai.service.type=ollama` to switch to a local model. All other providers work side-by-side; just pick the model from the UI dropdown.

### Model Filtering

Feather Wand automatically hides non-chat models so you only see useful options:

- **OpenAI**: shows `gpt-*`, o-series (`o<digit>*`, e.g. `o1`, `o3`, `o4-mini`) and `chat-latest` chat models; hides audio, TTS, whisper, davinci, search, realtime, instruct, embedding, moderation and image models, plus models that only work on `/v1/responses` (`*-pro`, `*codex*`, deep research, computer use).
- **Claude**: shows only the latest available models.
- **Gemini**: shows only `gemini-*` and `gemma-*` chat models.
- **Grok**: shows only `grok-*` chat models.
- **OpenRouter**: shows only models returned as tool-capable by OpenRouter.
- **AWS Bedrock**: shows text-capable foundation models and active, account-authorized inference profiles matching `bedrock.model.providers`; unavailable profiles are hidden.
- **Corporate gateways**: with `openai.base.url` or `anthropic.base.url` set, gateway-specific model names are kept (audio, embedding, moderation, image and other non-chat models are still hidden), or listed verbatim from `openai.models` / `anthropic.models`.

Default models: `claude-sonnet-4-6` · `gpt-4o` · `gemini-3.5-flash` · `deepseek-chat` · `deepseek-r1:1.5b` · `grok-4.5` · `anthropic/claude-sonnet-5.5` · `global.anthropic.claude-sonnet-4-6`

---

## 🔒 Privacy and telemetry

Starting with v3.8.6, Feather Wand sends one small, anonymous usage ping per day. It is **on by default**, and you can [turn it off](#how-to-turn-it-off) at any time. These numbers are the only way we know how many people use Feather Wand, which JMeter versions and providers to keep supporting, and which features are worth improving.

### What is sent

| Field | Example | Notes |
| --- | --- | --- |
| Install ID | `3f1c9a2e-7b4d-4e8a-9c1f-2d5e6a7b8c9d` | Random UUID created once and stored in `~/.jmeter-ai/telemetry.json`. It is not derived from your machine, user name, or account. |
| Plugin version | `4.3.0` | |
| JMeter version | `5.6.3` | |
| Java version | `17.0.12` | |
| OS and CPU architecture | `Mac OS X`, `aarch64` | |
| AI provider | `anthropic` | The value of `jmeter.ai.service.type` only. |
| Agent mode enabled | `true` | |
| Decisions backend | `openrouter:microsoft` | Which backend serves smart routing and failure triage: `none` (off, or its key is blank or a placeholder), `typesafe`, `openai`, `openrouter:` plus the model vendor (the part before `/`), or `ollama` (local embedding routing). |
| Model | `gpt-4o-mini` | The chat-panel model of your latest Chat or Agent message, or the configured default model before you send one. Only well-known public model ids (GPT, o-series, Claude, Gemini, DeepSeek, Grok, Muse, Llama, Qwen, Mistral and similar) are sent as-is. Fine-tunes, gateway aliases and every other name are sent as `custom`. `unknown` means none is set. |
| Token usage | `12500`, `2400` | Aggregate input and output tokens not yet acknowledged by an earlier ping; very large backlogs can be split across daily pings. Counts come from provider usage responses, or local estimates in some chat paths when a provider omits usage. Providers and Agent turns that do not report usage are omitted. They are not split by model. |
| First run | `false` | `true` only on the first ping from a new install. |
| Feature counts | `{"chat_message": 12, "agent_run": 3}` | How many times each feature was used since the last ping. |

The same ping fields are also forwarded from our server to PostHog's US cloud for product analytics, without an IP address or location, and turning telemetry off stops both.

Counted features: panel opens, chat messages, agent runs, recording runs, `@this`, `@optimize`, `@lint`, `@wrap`, `@usage`, `@testplan`, `@sla`, `@chaos`, `@fix`, Correlation Studio opens, AI terminal toggles, JSR223 refactors, MCP server starts (`mcp_server_start`) and MCP tool calls (`mcp_tool_call`). Additional counts cover provider families used for Chat and Agent messages, provider setup opens/tests/saves, model-picker actions, reasoning changes, attachments, exports, undo and redo, `@` suggestion picks, JSR223 formatting and try/catch, Extract This, correlation runs and applies, CLI launches, MCP setup copies, Donate clicks, and Make it pass outcomes, guard rollbacks, and round buckets. Workload Designer counts completed checks, rechecks of a Thread Group with the same shape and generator mode in the same JMeter session, checks with no findings, finding selections and command copies. Only fixed counter names and counts are sent, never prompts, responses, plan content, hosts, or file paths.

These counters are also sent, again as counts only:

| Area | Counters |
|---|---|
| Plan review | `review_card_shown`; `review_accept_all`, `review_accept_partial`, `review_accept_rest_of_run`, `review_reject`, `review_stale`, `review_stopped`, `review_undo`, `review_run_undo`; card-size buckets `review_changes_1`, `review_changes_2_5`, `review_changes_6p` |
| Agent questions | `ask_user_shown`, `ask_user_answered`, `ask_user_skipped`, `ask_user_stopped`. No question or answer text is collected. |
| Agent approval modes | `agentrun_mode_*` per interactive Agent run; `review_mode_chip_*` and `review_mode_default_*` on changes. Each suffix is one of `review`, `auto_edits`, or `full_auto`. |
| Side panel | `panel_close`, `panel_pop_out`, `panel_dock`, `panel_toggle_shortcut` (keyboard only), `agent_view_open`, `ide_view_open`, `sidebar_toggle`, `new_chat`, `session_reopen`, `mode_switch_chat`, `mode_switch_agent` |
| Preferences and About | `pref_streaming_on/off`, `pref_session_restore_on/off`, `pref_response_chime_on/off`, `pref_next_step_on/off`, `pref_reduce_motion_on/off` (each sends a fixed `_on` or `_off` counter); `about_open`, `about_site_click` (QAInsights.com), `about_project_site_click`, `about_github_click`, `about_donate_click`, `about_license_click` |

| Counter | Meaning |
| --- | --- |
| `outcome_completed`, `outcome_step_limit`, `outcome_error`, `outcome_fallback` | How each Agent run ended: finished, stopped at the step limit, failed with a provider or configuration error, or fell back to a plain AI response. |
| `outcome_tool_failed` | Agent tool calls that returned an error, including calls with a missing required parameter or an unknown tool name. |
| `outcome_tool_declined` | Agent tool calls you declined at a confirmation prompt. The tool never ran. |
| `fix_already_passing`, `fix_fixed`, `fix_partly_fixed`, `fix_not_fixed`, `fix_cancelled`, `fix_nothing_ran` | Make it pass result status. |
| `fix_guard_rollback`, `fix_undo`, `fix_declined` | Safety rollback, user undo, and declined host confirmation counts. |
| `fix_rounds_1`, `fix_rounds_2_3`, `fix_rounds_4p` | Make it pass round-count buckets. |
| `fix_soft_failure`, `fix_assertions_added`, `fix_concurrency_fixed`, `fix_concurrency_warn` | Soft failures, deterministic assertions, and multi-user check outcomes. |
| `outcome_cancelled` | A response stopped by the user while a cancel handle was active. |
| `msg_<provider>` and `agentrun_<provider>` | Chat messages and Agent runs grouped by provider family, using fixed provider labels such as `anthropic`, `openai`, `opencode`, or `claudecode`. These are counts, not model names. |
| `agent_steps_1_5`, `agent_steps_6_15`, `agent_steps_16p` | Agent run size grouped into iteration buckets. |
| `setup_open`, `setup_auto_open`, `setup_test_<option>_<outcome>`, `setup_save_<option>`, `welcome_no_provider` | Provider setup funnel counts, including automatic setup opens. Options and outcomes come from fixed code enums. |
| `first_chat_message`, `first_agent_run` | First chat message and first Agent run, each counted once per install ID using local persisted flags. No message content is collected. |
| `chat_starter_pick` | A welcome use-case card was selected. No prompt text or plan data is collected. In PostHog, filter `feature_used` by `feature = chat_starter_pick` and sum `count`; counts arrive with the daily ping, not per click. |
| `decide_ok_<backend>`, `decide_fail_<backend>_<type>`, `decide_slow_<backend>` | Smart routing and triage Decisions call results, error category, and calls taking over two seconds. |
| `picker_*` | Model picker opens, searches, pins, selections, and custom-id selections. |
| `reasoning_set`, `attach_*`, `export_md`, `export_html`, `undo`, `redo`, `intellisense_pick`, `jsr223_trycatch`, `jsr223_format`, `extract_opened`, `correlation_run`, `correlation_apply` | UI action counts. |
| `param_opened`, `param_applied`, `param_ai_used` | Parameterize dialog opens, successful applies and optional AI sample-row requests. No column names, values or generated rows are included. |
| `chaos_run`, `chaos_search`, `chaos_passed`, `chaos_failed`, `chaos_inconclusive` | Chaos tests started, how many looked for a breaking point, and how they ended. No cluster, namespace, app or result data is included. |
| `chaos_explain` | Clicks on **Explain** after a chaos test. The result and the answer are not included. |
| `cli_claudecode`, `cli_codex`, `cli_opencode`, `cli_copilot`, `cli_antigravity`, `cli_grok`, `cli_other` | Successful AI CLI process starts grouped by adapter type. |
| `mcp_setup_copy`, `donate_click` | MCP client setup snippet copies and Donate clicks. |
| `tool_<name>` | Agent tool calls per built-in tool, for example `tool_add_element`. Tool arguments and results are never sent. |
| `toolfail_<name>` | Agent tool calls per built-in tool that returned an error (including a missing required parameter), for example `toolfail_update_element_property`. Calls to a tool name that does not exist count as `toolfail__unknown`, and the requested name is not sent. The error message is never sent. |
| `route_focused`, `route_all_tools`, `route_unavailable`, `route_expanded` | Smart routing cards: a focused tool pack, all tools (low confidence), backend unavailable, and mid-run tool expansion. |
| `triage_run`, `triage_unclassified` | Failure triage advisories, and those where no failure could be classified. |
| `err_<provider>_<type>` | Provider errors, for example `err_openai_auth`. Types: `auth`, `forbidden`, `not_found`, `bad_request`, `rate_limit`, `server`, `timeout`, `unreachable`, `credentials`, `other`. The error message is never sent. |

At most 100 counters go in one ping; any extra ones wait for the next day's ping.

A complete ping looks like this:

```json
{
  "installId": "3f1c9a2e-7b4d-4e8a-9c1f-2d5e6a7b8c9d",
  "event": "daily",
  "pluginVersion": "4.3.0",
  "jmeterVersion": "5.6.3",
  "javaVersion": "17.0.12",
  "os": "Mac OS X",
  "arch": "aarch64",
  "provider": "anthropic",
  "judgmentProvider": "openrouter:microsoft",
  "model": "gpt-4o-mini",
  "agentEnabled": true,
  "firstRun": false,
  "inputTokens": 12500,
  "outputTokens": 2400,
  "features": { "chat_message": 12, "agent_run": 3, "outcome_completed": 3, "tool_add_element": 5 }
}
```

### What is never sent

Prompts, AI responses, chat history, error messages, tool arguments or results, custom or fine-tuned model names, API keys or tokens, base URLs or gateway settings, file names or paths, test plan content, hostnames, user names, or IP addresses. No prompts, keys, or test plan content are sent.

### How it works

- The ping is sent from the JMeter GUI about 30 seconds after startup, at most once per UTC day. If it fails (offline, blocked by a proxy), it quietly retries every hour. It never blocks or slows down JMeter.
- It goes to `https://telemetry.jmeter.ai/v1/ping`, a Cloudflare Worker. The server code is in [`telemetry-worker/`](telemetry-worker/).
- The server stores the date, the fields above, and the country Cloudflare derives from the request. Your IP address is used only for rate limiting and is not stored.
- The first time telemetry runs, Feather Wand writes one INFO line to `jmeter.log` saying so.

### How to turn it off

Any one of these switches turns telemetry off completely. Restart JMeter after changing it. When telemetry is off, nothing is sent and Feather Wand does not read or write `~/.jmeter-ai/telemetry.json`.

**JMeter property.** Add this to `user.properties` (or `jmeter.properties`) in JMeter's `bin` folder:

```properties
jmeter.ai.telemetry.enabled=false
```

Or pass it when starting JMeter: `jmeter -Jjmeter.ai.telemetry.enabled=false`

**`DO_NOT_TRACK` environment variable** (the common convention used by many tools). Set it to `1` or `true`:

```bash
# macOS / Linux
export DO_NOT_TRACK=1
```

```powershell
# Windows, current PowerShell session
$env:DO_NOT_TRACK = "1"
# Windows, permanently for your user (open a new terminal afterwards)
setx DO_NOT_TRACK 1
```

**`FEATHER_WAND_TELEMETRY` environment variable** (affects only Feather Wand). Set it to `0` or `false`, the same way as above.

### Reset your install ID

Delete `~/.jmeter-ai/telemetry.json` (on Windows, `%USERPROFILE%\.jmeter-ai\telemetry.json`). If telemetry is on, a new random ID is created the next time JMeter starts.

### Use your own endpoint

Set `jmeter.ai.telemetry.url` to send pings somewhere else, for example your own copy of the Worker.

## 🪲 Report Issues

Found a bug or have an idea? [Open an issue](https://github.com/qainsights/jmeter-ai/issues). For quick thoughts without an issue, the welcome screen's **Share feedback** card opens the [feedback form](https://forms.gle/mtLxtx8Vi8re4R1o8).

## 🪄 Why "Feather Wand"?

My kids named it after a *Bluey* episode, where a simple feather becomes a magical wand that turns the ordinary into something special. That's exactly what this plugin does for your JMeter workflow.

🤩 Show off your project in this [Feather Wand showcase](https://github.com/QAInsights/featherwand-showcase).

## ⛳️ Roadmap

See what's next on the [project board](https://github.com/users/QAInsights/projects/12).

## ⚠️ Disclaimer

- **Check provider terms**: third-party providers can change subscription rules, features, pricing, and acceptable-use policies. Confirm that your plan permits your intended use before enabling a subscription-backed provider.
- **Verify everything**: AI can hallucinate. Double-check critical suggestions before production runs.
- **Backup first**: save your `.jmx` before letting AI refactor it.
- **Test in staging**: validate changes in a safe environment.
- **Watch costs**: token usage adds up. Use `@usage` to keep an eye on it.
- **No secrets in chat**: never paste credentials or proprietary code into the chat box.

Feather Wand is an assistant, not a replacement for engineering judgment.

## Contributing UI
UI work follows the [H3 design language](docs/design/H3.md). See [CONTRIBUTING.md](CONTRIBUTING.md).
