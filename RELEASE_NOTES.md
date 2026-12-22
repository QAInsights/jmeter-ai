## Feather Wand - JMeter AI Agent v4.0.10

### What's new

- **Quick replies.** Hover over a completed answer or tab to its actions to reveal shortcuts for common follow-ups. Click or press **Space** to send one immediately, or **Shift-click** and **Shift+Space** to add it to your draft. Replies to earlier answers include a short quote, so the model knows which answer you mean.
- **Your own shortcuts.** Open **More actions → Settings → Quick replies → Customize** to edit, reorder or restore up to seven replies. Each shortcut has a Lucide icon, a label of up to 20 characters and a message of up to 280 characters, stored locally in `~/.jmeter-ai/quick-replies.json`.

### Improvements and fixes

- **Review before sending.** Clear **Send immediately** in the Quick replies settings to make every shortcut append to the composer instead of sending.
- **Keyboard access.** Focus a quick reply and press **Space** to use it, or **Shift+Space** to edit it first.
- **Reliable replies.** Quick replies stay with completed answers across session restores and panel resizing. Failed or rejected responses do not offer stale prompts.

[Full comparison with v4.0.9](https://github.com/QAInsights/jmeter-ai/compare/v4.0.9...v4.0.10)
