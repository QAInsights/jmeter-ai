## Feather Wand - JMeter AI Agent v4.0.9

### What's new

- **Full-window Agent view.** Press Ctrl+Shift+J (⌘⇧J on macOS) to give your conversation and chat history the full JMeter window. Switch back to the IDE with your draft, queued messages and running reply intact.
- **Peek plan.** Open the live test tree beside the conversation, including unsaved edits. In Review mode, see which elements the Agent proposes to add, change, move or remove before you decide. Pin the tree to keep it open or select **Edit in IDE** to open an element in JMeter.
- **Read-only Chat.** Chat now includes a short outline of the open plan by default. Ask questions in plain English without changing the plan. For edits, choose **Switch to Agent mode and send** with a supported model. To omit the outline, set `jmeter.ai.chat.plan_outline=false`.
- **Spend limits.** Set optional limits on estimated AI costs per conversation, day or month in **Settings → Spend limits**. Feather Wand warns you at 80% and pauses before the next model call when you reach a limit. Stop or continue for that conversation. Use `@usage` to see your totals.

### Improvements and fixes

- **Chat controls.** Resize the message box, adjust thinking effort beside supported models and queue a follow-up while keeping **Stop** available. Controls wrap in narrow panels.
- **Workload Preflight.** Results distinguish warnings from checks that could not be verified. After fixing a finding, reopen the same Thread Group with the same workload shape and generator mode and select **Recheck**. [Try the missing CSV example](https://github.com/QAInsights/jmeter-ai/tree/v4.0.9/examples/preflight).
- **Plan review.** Pending changes stay available when JMeter omits the default enabled flag on an element.
- **Settings and layout.** Telemetry controls now sit under **Privacy**. Switching back from Agent view restores the previous panel layout and avoids a flash with floating panels.

[Full comparison with v4.0.8](https://github.com/QAInsights/jmeter-ai/compare/v4.0.8...v4.0.9)
