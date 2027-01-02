# Feather Wand configuration reference

See [Installation](../README.md#-installation) to get started without an API key and [Configuration](../README.md#%EF%B8%8F-configuration) for provider setup. Open **Settings** from the Feather Wand menu (or search "Settings" in the Super Key palette) to change the preferences that dialog shows; those changes save to `user.properties` as you make them. Provider keys and the other properties on this page are edited by hand: copy the setting you want from [`jmeter-ai-sample.properties`](../jmeter-ai-sample.properties) into JMeter's `bin/user.properties` (or `jmeter.properties`) and restart JMeter. The [JVM system properties](#jvm-system-properties) below use a separate configuration path.

## General Settings

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.streaming.enabled` | Stream AI responses token-by-token | `true` |
| `jmeter.ai.response.chime` | Play a chime when AI finishes | `false` |
| `jmeter.ai.response.chime.sound` | Which chime to play: `feather-touch` or `ramp-up` | `feather-touch` |
| `jmeter.ai.next.step.suggestions` | Show the [suggested next message](../README.md#-suggested-next-message) in the chat input after a reply | `true` |
| `jmeter.ai.refactoring.enabled` | Enable JSR223 editor AI refactoring | `true` |
| `jmeter.ai.extract.enabled` | Add **Extract this** to the right-click menu of View Results Tree responses | `true` |
| `jmeter.ai.param.enabled` | Enable the tree **Parameterize this** menu and `@param` command | `true` |
| `jmeter.ai.service.type` | Default AI service for refactoring (`anthropic`, `openai`, `ollama`, `deepseek`, `apple`, and others) | `anthropic` |
| `jmeter.ai.cli.max.history.size` | Conversation entries replayed with each one-shot Codex/Claude Code/OpenCode chat request | `10` |
| `jmeter.ai.dev.menu` | Show the [AI Dev tool items](../README.md#dev-menu-items) in the Feather Wand menu | `false` |
| `jmeter.ai.chat.plan_outline` | Attach a live outline of the open test plan to each chat request | `true` |
| `jmeter.ai.starter.enabled` | Offer the built-in Feather Wand Free model | `true` |
| `jmeter.ai.welcome.remote.enabled` | Fetch the welcome cards shown on a new chat from the Feather Wand service | `true` |
| `jmeter.ai.share.attribution.enabled` | Mention Feather Wand in exported reports and shared results | `true` |

## AI Service Settings

<details>
<summary><b>Anthropic (Claude)</b></summary>

| Property | Description | Default |
|----------|-------------|---------|
| `anthropic.api.key` | Claude API key | **Required** (optional behind a gateway that authenticates via headers) |
| `anthropic.base.url` | Endpoint speaking the Anthropic `/v1/messages` format; point this at a [corporate gateway](../README.md#corporate-llm-gateways) | `https://api.anthropic.com` |
| `anthropic.extra.headers` | Extra request headers, `;`-separated `name=value` pairs | *(empty)* |
| `anthropic.max.retries` | Automatic SDK retries on 429/5xx; set `0` behind a [quota-limited gateway](../README.md#token-quotas-and-429-errors) | `2` |
| `anthropic.models` | Explicit model list (comma-separated) for gateways that don't expose model listing | *(empty)* |
| `claude.default.model` | Default model | `claude-sonnet-4-6` |
| `claude.temperature` | Temperature (0.0-1.0) | `0.5` |
| `claude.max.tokens` | Max response tokens | `1024` |
| `claude.max.history.size` | Conversation history size | `10` |
| `claude.system.prompt` | System prompt | See sample file |
| `anthropic.log.level` | Logging (`info`/`debug`) | *(empty)* |

</details>

<details>
<summary><b>OpenAI</b></summary>

| Property | Description | Default |
|----------|-------------|---------|
| `openai.api.key` | OpenAI API key | **Required** (optional behind a gateway that authenticates via headers) |
| `openai.base.url` | Endpoint speaking the OpenAI `/v1/chat/completions` format; point this at a [corporate gateway](../README.md#corporate-llm-gateways) | `https://api.openai.com/v1` |
| `openai.extra.headers` | Extra request headers, `;`-separated `name=value` pairs | *(empty)* |
| `openai.models` | Explicit model list (comma-separated) for gateways that don't expose `GET /v1/models` | *(empty)* |
| `openai.max.retries` | Automatic SDK retries on 429/5xx; set `0` behind a [quota-limited gateway](../README.md#token-quotas-and-429-errors) | `2` |
| `openai.default.model` | Default model | `gpt-4o` |
| `openai.temperature` | Temperature (0.0-1.0) | `0.5` |
| `openai.max.tokens` | Max response tokens | `1024` |
| `openai.max.history.size` | Conversation history size | `10` |
| `openai.system.prompt` | System prompt | See sample file |
| `openai.log.level` | Logging (`INFO`/`DEBUG`) | *(empty)* |

</details>

<details>
<summary><b>Apple on-device (macOS)</b></summary>

Apple on-device is available in the chat model picker and for JSR223 Refactor. The Agent option is disabled while Apple on-device is selected, and Apple on-device is not available in Record Mode. It uses Apple's FoundationModels framework locally, so no API key or network inference service is required. The model has an approximately 4K-token context window.

Requirements: macOS 26 or later, Apple silicon, and Apple Intelligence enabled in System Settings. The model appears in the picker only when the helper reports it is available.

| Property | Description | Default |
|----------|-------------|---------|
| `apple.enabled` | Enable Apple on-device model discovery | `true` |
| `apple.fm.helper.path` | Override the bundled native helper executable path | *(bundled helper)* |
| `apple.max.history.size` | Conversation entries replayed with each request | `6` |
| `apple.system.prompt` | Instructions sent separately from the conversation | JMeter default |
| `apple.temperature` | Optional generation temperature | *(system default)* |
| `apple.max.tokens` | Optional maximum response tokens | *(system default)* |
| `jmeter.ai.service.type` | Select Apple on-device for JSR223 Refactor | Set to `apple` |

The bundled helper is for macOS arm64. See [`native/apple-fm/README.md`](../native/apple-fm/README.md) to rebuild it.

</details>

<details>
<summary><b>ChatGPT / Codex (CLI-managed account; no plugin API key)</b></summary>

Uses the authentication managed by your local [Codex CLI](https://github.com/openai/codex). It normally uses ChatGPT, but an API key configured inside Codex is also recognized. Feather Wand does not require or inspect `openai.api.key` for this provider. See [Using Feather Wand with ChatGPT / Codex](../README.md#-using-feather-wand-with-chatgpt--codex).

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.codex.enabled` | Show the ChatGPT/Codex status and models in the picker after restart | `false` |
| `jmeter.ai.codex.executable` | Full path to the `codex` binary | *(PATH auto-detect)* |
| `jmeter.ai.codex.timeout.seconds` | Hard timeout for one `codex exec` request | `120` |
| `jmeter.ai.codex.login.timeout.seconds` | Timeout for the CLI-owned browser login flow | `300` |
| `jmeter.ai.codex.models` | Comma-separated raw model ids added beside `codex:default` | *(empty = CLI default only)* |
| `jmeter.ai.codex.sandbox` | Sandbox passed to `codex exec` (`read-only`, `workspace-write`, or `danger-full-access`) | `read-only` |

</details>

<details>
<summary><b>Claude Code (CLI-managed account; no plugin API key)</b></summary>

Uses the authentication managed by your local [Claude Code CLI](https://docs.anthropic.com/en/docs/claude-code), including a Claude subscription, Anthropic Console key, or supported cloud credentials. Feather Wand does not require or inspect `anthropic.api.key` for this provider. See [Using Feather Wand with Claude Code](../README.md#-using-feather-wand-with-claude-code).

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.claudecode.provider.enabled` | Show the Claude Code status and models in the picker after restart | `false` |
| `jmeter.ai.claudecode.executable` | Full path to the `claude` binary | *(PATH auto-detect)* |
| `jmeter.ai.claudecode.timeout.seconds` | Hard timeout for one `claude -p` request | `120` |
| `jmeter.ai.claudecode.login.timeout.seconds` | Timeout for the CLI-owned browser login flow | `300` |
| `jmeter.ai.claudecode.models` | Comma-separated raw model ids added beside `claude-code:default` | *(empty = CLI default only)* |

</details>

<details>
<summary><b>OpenCode CLI (free models or CLI-managed providers)</b></summary>

OpenCode's free models work without signing in. Other providers use credentials managed by OpenCode. Feather Wand does not read or store those credentials.

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.opencode.enabled` | Enable the OpenCode Chat and Agent Mode provider | `false` |
| `jmeter.ai.opencode.executable` | Full path to the `opencode` binary | *(PATH auto-detect)* |
| `jmeter.ai.opencode.timeout.seconds` | Hard timeout for one `opencode run` request | `180` |
| `jmeter.ai.opencode.models` | Comma-separated raw provider/model ids added beside `opencode:default` | *(empty = discovered models plus CLI default)* |

Feather Wand runs OpenCode in an empty temporary directory. File writes, shell, and web tools are denied, as are reads outside that directory. Feather Wand's own JMeter tools do the plan editing. To enable OpenCode without editing properties, open **Connect a provider**, choose **OpenCode**, click **Test connection**, then **Save and connect**. It takes effect immediately without restarting JMeter. As a manual alternative, set `jmeter.ai.opencode.enabled=true` and optionally `jmeter.ai.opencode.executable=/path/to/opencode` in `user.properties`.

> This Chat and Agent Mode provider is separate from `jmeter.ai.terminal.opencode.*`, which controls the interactive terminal tab.

</details>

> These Chat and Agent Mode providers are **not** the `jmeter.ai.terminal.*` integration, which controls the separate interactive terminal tab.

<details>
<summary><b>Google Gemini</b></summary>

| Property | Description | Default |
|----------|-------------|---------|
| `google.api.key` | Google AI API key | **Required** |
| `google.default.model` | Default model | `gemini-3.5-flash` |
| `google.temperature` | Temperature (0.0-1.0) | `0.7` |
| `google.max.tokens` | Max response tokens | `4096` |
| `google.max.history.size` | Conversation history size | `10` |
| `google.system.prompt` | System prompt | See sample file |

</details>

<details>
<summary><b>Ollama (Local)</b></summary>

| Property | Description | Default |
|----------|-------------|---------|
| `ollama.host` | Server host | `http://localhost` |
| `ollama.port` | Server port | `11434` |
| `ollama.default.model` | Default model | `deepseek-r1:1.5b` |
| `ollama.temperature` | Temperature (0.0-1.0) | `0.5` |
| `ollama.max.history.size` | Conversation history size | `10` |
| `ollama.thinking.mode` | Extended thinking (`ENABLED`/`DISABLED`) | `DISABLED` |
| `ollama.thinking.level` | Thinking depth (`LOW`/`MEDIUM`/`HIGH`) | `MEDIUM` |
| `ollama.request.timeout.seconds` | Request timeout | `120` |
| `ollama.system.prompt` | System prompt | See sample file |

> ⚠️ If `ollama.thinking.mode=ENABLED`, raise `ollama.request.timeout.seconds` to at least `300`.

</details>

<details>
<summary><b>Grok (xAI)</b></summary>

| Property | Description | Default |
|----------|-------------|---------|
| `grok.api.key` | xAI API key | **Required** |
| `grok.base.url` | Base URL endpoint | `https://api.x.ai/v1` |
| `grok.default.model` | Default model | `grok-4.5` |
| `grok.temperature` | Temperature (0.0-1.0) | `0.7` |
| `grok.max.tokens` | Max response tokens | `4096` |
| `grok.max.history.size` | Conversation history size | `10` |
| `grok.system.prompt` | System prompt | See sample file |

</details>

<details>
<summary><b>OpenRouter</b></summary>

OpenRouter uses its OpenAI-compatible Chat Completions API for Chat and Agent Mode. The key is shared with OpenRouter Decisions. The model picker requests only models advertising tool support, so every listed model can be used with Agent Mode.

| Property | Description | Default |
|----------|-------------|---------|
| `openrouter.api.key` | OpenRouter API key, shared with OpenRouter Decisions | **Required** |
| `openrouter.base.url` | API base URL | `https://openrouter.ai/api/v1` |
| `openrouter.default.model` | Default model | `anthropic/claude-sonnet-5.5` |
| `openrouter.temperature` | Temperature | `0.7` |
| `openrouter.max.tokens` | Maximum response tokens | `4096` |
| `openrouter.max.history.size` | Conversation history size | `10` |
| `openrouter.system.prompt` | System prompt | JMeter default |
| `openrouter.models` | Comma-separated featured model IDs, shown first when available | See sample file |

The model list is fetched from OpenRouter with `supported_parameters=tools`. Featured IDs missing from the live tool-capable catalog are skipped. OpenRouter attribution headers identify requests as JMeter and Feather Wand.

</details>

<details>
<summary><b>DeepSeek</b></summary>

| Property | Description | Default |
|----------|-------------|---------|
| `deepseek.api.key` | DeepSeek API key | **Required** |
| `deepseek.api.format` | Wire format: `openai` or `anthropic` | `openai` |
| `deepseek.base.url` | Base URL endpoint; use `https://api.deepseek.com/anthropic` with the `anthropic` format | `https://api.deepseek.com` |
| `deepseek.default.model` | Default model (`deepseek-chat` or `deepseek-reasoner`) | `deepseek-chat` |
| `deepseek.temperature` | Temperature (0.0-1.0) | `0.7` |
| `deepseek.max.tokens` | Max response tokens | `4096` |
| `deepseek.max.history.size` | Conversation history size | `10` |
| `deepseek.system.prompt` | System prompt | See sample file |

</details>

<details>
<summary><b>Meta Muse</b></summary>

| Property | Description | Default |
|----------|-------------|---------|
| `meta.api.key` | Meta AI API key | **Required** |
| `meta.base.url` | Base URL endpoint | `https://api.meta.ai/v1` |
| `meta.default.model` | Default model | `muse-spark-1.1` |
| `meta.temperature` | Temperature (0.0-1.0) | `0.7` |
| `meta.max.tokens` | Max response tokens | `4096` |
| `meta.max.history.size` | Conversation history size | `10` |
| `meta.system.prompt` | System prompt | See sample file |

</details>

<details>
<summary><b>AWS Bedrock</b></summary>

Feather Wand uses Bedrock's standardized **Converse** and **ConverseStream** APIs for chat requests. This provides one request and streaming format across compatible Anthropic, Meta, Mistral, MiniMax, Amazon, and other Bedrock text-generation models instead of requiring a provider-specific payload formatter.

| Property | Description | Default |
|----------|-------------|---------|
| `bedrock.api.key` | Bedrock API key (bearer token) | *(empty)* |
| `bedrock.aws.access.key` | IAM access key; used when no Bedrock API key is set | *(empty)* |
| `bedrock.aws.secret.key` | IAM secret key | *(empty)* |
| `bedrock.aws.region` | AWS Region used for discovery and inference | `us-east-1` |
| `bedrock.default.model` | Default Bedrock model ID or inference profile | `global.anthropic.claude-sonnet-4-6` |
| `bedrock.model.providers` | Comma-separated provider filter | `Anthropic` |
| `bedrock.temperature` | Temperature | `0.5` |
| `bedrock.max.tokens` | Maximum response tokens | `4096` |
| `bedrock.max.history.size` | Conversation history size | `10` |
| `bedrock.system.prompt` | System prompt | See sample file |

**Authentication priority:** Bedrock API key, IAM access key and secret key, then the AWS default credential chain. Do not commit credentials to a properties file or source repository.

**Model discovery:** The selector includes active, text-capable foundation models and active system-defined inference profiles matching `bedrock.model.providers`. Inference profiles are checked for agreement, authorization, entitlement, and regional availability before they are shown. Models such as image, embedding, reranking, and speech models are excluded from the chat selector.

**Anthropic access:** Anthropic models may require the Bedrock First-Time Use form, AWS Marketplace permissions, a valid payment method, and an active model agreement. If `get-foundation-model-availability` reports `agreementAvailability=NOT_AVAILABLE`, the model can be visible in AWS discovery but cannot be invoked by the account yet.

**Compatibility:** Chat models must support Bedrock Converse/ConverseStream. Models that only provide embeddings, image generation, audio, video, or other non-chat capabilities require a separate feature flow and cannot be used in this chat panel.

Restart JMeter after changing Bedrock properties or installing a new plugin JAR.

See the [Bedrock Converse API documentation](https://docs.aws.amazon.com/bedrock/latest/userguide/conversation-inference.html) and [model access documentation](https://docs.aws.amazon.com/bedrock/latest/userguide/model-access.html) for account setup and model availability details.

</details>

## AI CLI Terminal

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.terminal.claudecode.enabled` | Enable the embedded terminal | `true` |
| `jmeter.ai.terminal.copilot.enabled` | Enable GitHub Copilot CLI | `false` |
| `jmeter.ai.terminal.antigravity.enabled` | Enable Antigravity CLI | `false` |
| `jmeter.ai.terminal.grok.enabled` | Enable Grok CLI | `false` |
| `jmeter.ai.terminal.codex.enabled` | Enable OpenAI Codex CLI | `false` |
| `jmeter.ai.terminal.opencode.enabled` | Enable OpenCode CLI | `false` |
| `jmeter.ai.terminal.<cli>.path` | Full path to that CLI's binary (`claudecode` → `claude`, `copilot` → `copilot`, `antigravity` → `agy`, `grok` → `grok`, `codex` → `codex`, `opencode` → `opencode`); empty means PATH lookup | *(auto-detect)* |
| `jmeter.ai.terminal.<cli>.prompt` | Starter prompt for that CLI (`claudecode`, `copilot`, `antigravity`, `grok`, `codex`, `opencode`) | See sample file |
| `jmeter.ai.terminal.font.family` | Terminal font family (e.g. `Consolas`, `Noto Sans Mono CJK SC`) | *(auto-detect)* |
| `jmeter.ai.terminal.font.size` | Terminal font size | `16.0` |
| `jmeter.ai.terminal.font.cjk.fallback` | Fall back to a CJK-capable font when the selected font cannot display CJK | `true` |

### Terminal font & CJK support

The terminal uses the font family you configure. If `jmeter.ai.terminal.font.cjk.fallback=true` and the selected font cannot display CJK characters, the plugin automatically picks the best CJK-capable font installed on your system (`NSimSun`, `SimSun`, `MS Gothic`, `Microsoft YaHei`, `Malgun Gothic`, etc.).

| Use case | Recommended configuration |
|----------|---------------------------|
| English / Latin only; keep your Western monospaced font | `jmeter.ai.terminal.font.family=Consolas`<br>`jmeter.ai.terminal.font.size=16.0`<br>`jmeter.ai.terminal.font.cjk.fallback=false` |
| CJK support; let the plugin pick the best available font | `jmeter.ai.terminal.font.size=16.0`<br>`jmeter.ai.terminal.font.cjk.fallback=true` |
| CJK support with a specific installed font | `jmeter.ai.terminal.font.family=Noto Sans Mono CJK SC`<br>`jmeter.ai.terminal.font.size=16.0`<br>`jmeter.ai.terminal.font.cjk.fallback=false` |

> ⚠️ When `cjk.fallback=true` with a non-CJK font like `Consolas`, the configured family is overridden because `Consolas` has no CJK glyphs. If you want to force `Consolas`, set `cjk.fallback=false`; CJK will then render as boxes.

**Prerequisite CLIs**

| CLI | Binary | Install Guide |
|-----|--------|---------------|
| Claude Code | `claude` | [Docs](https://docs.anthropic.com/en/docs/claude-code) |
| OpenAI Codex | `codex` | [Repo](https://github.com/openai/codex) |
| GitHub Copilot | `copilot` | [Docs](https://docs.github.com/en/copilot/how-tos/copilot-cli/cli-getting-started) |
| OpenCode | `opencode` | [Repo](https://github.com/sst/opencode) |
| Antigravity | `agy` | [Site](https://www.antigravity.google/product/antigravity-cli) |
| Grok CLI | `grok` | [Console](https://console.x.ai/) |

## Correlation settings

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.correlation.known_tokens` | Token names to detect in cookies, response headers, JSON keys, form fields, hidden inputs, and URL parameters (comma-separated, case-insensitive). JSON keys and response headers/cookies also match common dynamic naming conventions automatically (`id`, `*Id`/`*_id`, `*token*`, `*csrf*`, `*xsrf*`, `*nonce*`, `*session*`, `*code`, `*ticket`, excluding static status/error/locale codes) | Common session, CSRF/anti-forgery, OAuth/JWT, dynamic ID (`id`, `cartId`, `orderId`, `userId`, etc.), and offer/promo code names |
| `jmeter.ai.correlation.builtin_patterns` | Enable built-in `uuid`, `jwt`, and `hex` value patterns automatically without needing `custom.<n>` entries | `true` |
| `jmeter.ai.correlation.custom.<n>` | Additional custom pattern as `name::regex`, numbered `1` to `50` (overrides a built-in pattern when using the same name) | `uuid`, `jwt`, `hex` built in by default |
| `jmeter.ai.correlation.exclude_values` | Static values that are never correlated (comma-separated) | `true,false,null,undefined,application/json,text/html,utf-8,en-us` |
| `jmeter.ai.correlation.min_value_length` | Minimum length for non-ID values to count as dynamic (numeric ID keys such as `id`/`cartId` allow any positive integer) | `3` |
| `jmeter.ai.correlation.min_entropy` | Minimum entropy (0.0-8.0) for auto-detected values; `0` disables entropy detection | `2.8` |

## JVM system properties

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.session.dir` | Folder for saved conversations | `~/.jmeter-ai/sessions` |
| `jmeter.ai.preferences.file` | Model picker pins, recents, and custom model ids | `~/.jmeter-ai/model-selector.json` |
| `jmeter.ai.agents.file` | Global AGENTS.md custom instructions for Agent Mode | `~/.jmeter-ai/AGENTS.md` |
| `jmeter.ai.skills.dir` | Directory containing custom Agent Mode skills (`<name>/SKILL.md` + optional `references/`) and `.skills-state.json` | `~/.jmeter-ai/skills` |
| `jmeter.ai.record.mcp.command` | Command that starts the Playwright MCP server for [Browser Recording](../README.md#-browser-recording) | `npx -y @playwright/mcp@latest` |

## Make it pass

| Property | Description | Default |
| --- | --- | --- |
| `jmeter.ai.fix.max.rounds` | Maximum repair rounds, clamped from 1 to 10 | `5` |
| `jmeter.ai.fix.timeout.seconds` | Timeout for each JMeter check, clamped from 10 to 900 seconds | `120` |
| `jmeter.ai.fix.concurrency.check` | Run the final two-user, two-loop check and repair its failures | `true` |

## Agent settings

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.agent.enabled` | Enable the agent tool-calling loop (set `false` to keep the Agent option off) | `true` |
| `jmeter.ai.agent.max.tokens` | Max tokens per agent response | `4096` |
| `jmeter.ai.agent.max.iterations` | Max reason-act iterations per request | `500` |
| `jmeter.ai.spend.limit.conversation` | Estimated spend limit per conversation in USD; empty or `0` turns it off | (off) |
| `jmeter.ai.spend.limit.day` | Estimated spend limit per day in USD, across conversations and restarts | (off) |
| `jmeter.ai.spend.limit.month` | Estimated spend limit per calendar month in USD | (off) |
| `jmeter.ai.agent.review.mode` | Default approval mode: `review`, `auto-edits`, or `full-auto` | `review` |
| `jmeter.ai.typesafe.enabled` | Master switch for TypeSafe/Jev integrations | `false` |
| `jmeter.ai.typesafe.agent.routing.enabled` | Use Jev to select a focused Agent Mode tool pack | `false` |
| `jmeter.ai.typesafe.agent.routing.min.confidence` | Minimum confidence for using a focused pack; lower values use all tools | `0.75` |
| `jmeter.ai.typesafe.agent.routing.expansion.enabled` | Let a focused run ask for more tools via `expand_tools` | `false` |
| `jmeter.ai.typesafe.agent.routing.expansion.max` | Max tool-set expansions per Agent Mode run | `1` |
| `jmeter.ai.typesafe.agent.triage.enabled` | Use Jev to classify `get_test_results` failures into root-cause buckets | `false` |
| `jmeter.ai.typesafe.agent.triage.max.failures` | Max unique failure signatures classified per run | `5` |
| `typesafe.api.key` | TypeSafe API key; required for Jev routing and triage (without a real key Jev stays off) | *(empty)* |
| `typesafe.base.url` | TypeSafe API root | `https://api.typesafe.ai` |
| `typesafe.model` | TypeSafe System One model | `jev-latest` |
| `typesafe.timeout.seconds` | Routing and triage request timeout (both backends) | `15` |
| `jmeter.ai.judgment.provider` | Backend for routing and triage: `typesafe` (Jev), `openai` (OpenAI Decisions, uses `openai.api.key`) or `openrouter` (OpenRouter Decisions, uses `openrouter.api.key`) or `ollama` (local embeddings, routing only, no key) | `typesafe` |
| `jmeter.ai.embeddings.model` | Ollama embedding model when `jmeter.ai.judgment.provider=ollama` | `embeddinggemma` |
| `jmeter.ai.embeddings.local.model` | Hugging Face ONNX model when `jmeter.ai.judgment.provider=local` | `onnx-community/embeddinggemma-300m-ONNX` |
| `jmeter.ai.embeddings.local.dir` | Folder for downloaded local models | `~/.jmeter-ai/models` |
| `jmeter.ai.embeddings.local.download` | Download the local model on first use | `true` |
| `jmeter.ai.embeddings.local.base.url` | Hugging Face base URL or mirror for the download | `https://huggingface.co` |
| `jmeter.ai.embeddings.local.threads` | ONNX Runtime CPU threads for the local model | half the cores, at most 4 |
| `openai.decisions.model` | OpenAI Decisions model when `jmeter.ai.judgment.provider=openai` | `gpt-6-luna` |
| `openrouter.api.key` | OpenRouter API key; required when `jmeter.ai.judgment.provider=openrouter` (without a real key the backend stays off) | *(empty)* |
| `openrouter.decisions.model` | OpenRouter Decisions model | `microsoft/microsoft-decision-1` |
| `openrouter.base.url` | OpenRouter API root, shared with Chat; requests go to the normalized Decisions endpoint | `https://openrouter.ai/api/v1` |

## Recording settings

See [Browser Recording](../README.md#-browser-recording). Enabling Record Mode applies after a JMeter restart, because the chat panel reads it when it opens.

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.record.enabled` | Show the Record control in the chat panel | `false` |
| `jmeter.ai.record.artifacts.dir` | Where recording artifacts are stored; an empty value uses `java.io.tmpdir/jmeter-ai-recordings` | `java.io.tmpdir/jmeter-ai-recordings` |
| `jmeter.ai.record.retention.days` | Recording folders older than this are deleted when a new session starts | `7` |
| `jmeter.ai.record.max.iterations` | Upper bound on agent steps while turning a recording into a plan | `500` |

## MCP server settings

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.mcp.server.enabled` | Start the MCP server when JMeter starts | `false` |
| `jmeter.ai.mcp.server.port` | Loopback port the server listens on | `7397` |

## Connector settings

The [Connectors](../README.md#-connectors) window writes these; `<id>` is the connector's id, for example `grafana`.

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.connectors` | Comma-separated ids of the saved connectors | empty |
| `jmeter.ai.connector.<id>.name` | Name shown in the list | |
| `jmeter.ai.connector.<id>.command` | Command that starts the server, or its `https` URL | |
| `jmeter.ai.connector.<id>.enabled` | Offer this connector's tools in Agent mode | `true` |
| `jmeter.ai.connector.<id>.tools` | Comma-separated tools the agent may use; empty means the read-only ones | empty |
| `jmeter.ai.connector.<id>.always` | Tools that change data and no longer ask before each call | empty |
| `jmeter.ai.connector.<id>.env.<NAME>` | An environment variable of a local server, or a request header of a server reached by URL. Tokens are stored here in plain text | |

## Chaos Test settings

See [`@chaos` Details](../README.md#chaos-details).

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.ai.chaos.enabled` | Allow Chaos Test to inject faults | `false` |
| `jmeter.ai.chaos.namespaces` | Comma-separated Kubernetes namespaces where faults are allowed | empty |
| `jmeter.ai.chaos.allow.production` | Also allow clusters and namespaces whose name looks like production | `false` |
| `jmeter.ai.chaos.kubectl.executable` | Path to `kubectl` when it is not on the PATH | `kubectl` |

## Header shortcut settings

Open **Settings → Header shortcuts** to choose which tools appear at the top right of the JMeter window and drag them into order. The same section is available by searching Settings for a tool name. When the window is too narrow, trailing tools move into a **More** menu instead of being clipped. Settings remains available from the Feather Wand menu.

| Property | Description | Default |
|---|---|---|
| `jmeter.ai.ui.header.shortcuts.order` | Comma-separated shortcut ids in display order. Ids: `cli`, `mcp`, `chaos`, `workload`, `enhanced`, `theme`, `appearance`, `settings` | all, in the listed order |
| `jmeter.ai.ui.header.shortcuts.hidden` | Comma-separated shortcut ids to hide. `none` shows them all | all but `workload`, `theme`, `settings` |

## Enhanced UI settings

See [Enhanced UI](../README.md#-enhanced-ui). The **Appearance** window saves these for you.

| Property | Description | Default |
|---|---|---|
| `jmeter.ai.ui.enhanced` | Turn on Enhanced UI | `false` |
| `jmeter.ai.ui.enhanced.dark` | Dark mode | follows the JMeter theme |
| `jmeter.ai.ui.enhanced.theme.light` | Light mode theme: `feather-wand`, `aura-light`, `latte`, `claude-code-light`, `frost-light`, `github-light`, `gray` or `solarized-light` | `feather-wand` |
| `jmeter.ai.ui.enhanced.theme.dark` | Dark mode theme: `feather-wand`, `arc-dark`, `aura-dark`, `frappe`, `macchiato`, `mocha`, `claude-code-dark`, `dracula`, `frost-dark`, `gradianto-deep-ocean`, `gruvbox`, `deep-ocean`, `oceanic`, `palenight`, `monokai-pro`, `moonlight`, `nord`, `one-dark`, `solarized-dark`, `synthwave` or `tokyo-night` | `feather-wand` |
| `jmeter.ai.ui.enhanced.accent` | Accent color, as `#RRGGBB`. Used by the `feather-wand` theme | first preset |
| `jmeter.ai.ui.enhanced.font` | `Inter`, `Source Sans 3`, `Google Sans` or `Geist` | `Inter` |
| `jmeter.ai.ui.enhanced.size` | Interface font size, 12 to 18 | `14` |
| `jmeter.ai.ui.enhanced.editor_font` | `IBM Plex Mono`, `JetBrains Mono` or `Geist Mono` | `IBM Plex Mono` |
| `jmeter.ai.ui.enhanced.editor_size` | Editor font size, 11 to 22 | `15` |
| `jmeter.ai.ui.enhanced.zoom` | Zoom percentage, 80 to 130 | `100` |
| `jmeter.ai.ui.enhanced.compact` | Compact spacing | `true` |
| `jmeter.ai.ui.enhanced.methods` | Show HTTP methods in the tree | `true` |
| `jmeter.ai.ui.enhanced.guides` | Show tree guides | `true` |
| `jmeter.ai.ui.enhanced.last_run` | Show the **Last run** table | `true` |
| `jmeter.ai.ui.enhanced.last_run.aggregate` | Aggregate **Last run** results across runs instead of clearing before each run | `false` |

## Pet settings

| Property | Description | Default |
|----------|-------------|---------|
| `jmeter.pet.enable` | Show the companion pet on the canvas | `false` |
| `jmeter.pet.name` | Which pet sprite to display (one of `quill`, `glim`, `peacock`, `monkey`, or a custom pet: `custom`, `custom2`, `custom3`) | `quill` |
| `jmeter.pet.custom.path` | Absolute path to the transparent PNG atlas of the first custom pet; empty when there is none | empty |
| `jmeter.pet.custom.name` | Name to show for it, up to 20 characters | from the file name |
| `jmeter.pet.custom2.path`, `jmeter.pet.custom2.name` | The same for the second custom pet | empty |
| `jmeter.pet.custom3.path`, `jmeter.pet.custom3.name` | The same for the third custom pet | empty |
| `jmeter.pet.scale` | Render scale, clamped to `[0.25, 2.0]` | `0.5` |

Add, rename and remove custom pets in **Settings > Interface > Custom pets**. A pet without a name is called after its file, or after the folder when the file is `spritesheet.png`.

A custom atlas must be a transparent PNG whose dimensions divide evenly into 8 columns and 9 rows, with cells at least 16×16 pixels and at least one non-transparent idle frame. If a configured custom atlas cannot be loaded, the pet falls back to `quill` without changing the saved preference.

## Provider API quick setup

| Provider | Steps | Property |
|----------|-------|----------|
| **Claude** | Sign up at [anthropic.com](https://www.anthropic.com/) → create API key | `anthropic.api.key` |
| **OpenAI** | Sign up at [platform.openai.com](https://platform.openai.com/) → create API key | `openai.api.key` |
| **Gemini** | Sign in at [Google AI Studio](https://aistudio.google.com/) → Get API Key | `google.api.key` |
| **Ollama** | Install from [ollama.com](https://ollama.com/) → `ollama pull llama3.1` | No key needed |
| **Grok (xAI)** | Sign up at [console.x.ai](https://console.x.ai/) → create API key | `grok.api.key` |
| **OpenRouter** | Create an API key at [openrouter.ai](https://openrouter.ai/settings/keys) | `openrouter.api.key` |
| **AWS Bedrock** | Configure a Bedrock API key or AWS IAM/default credentials in the selected Region | `bedrock.api.key` or IAM properties |
