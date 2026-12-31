## Feather Wand - JMeter AI Agent v4.3.0

### What's new

- **Super Key.** Press **Ctrl+K** (**Cmd+K** on macOS) anywhere in JMeter to add elements, run menu actions, jump to any part of the test plan, run Git commands or start a Feather Wand workflow. Pick several elements with **Tab** and set how many copies to add. It is on by default, and Settings can turn it off or change its shortcut and style.
- **Time saved.** Super Key estimates how much time it saves you against using the mouse, with a breakdown by category. The figures stay on your machine.
- **27 color themes, all free.** Every JMeter Studio theme, including the nine that used to be Pro, is now in **Enhanced UI > Appearance**. The list includes Catppuccin, Dracula, Nord, Tokyo Night, Frost and Claude Code. Light and dark mode each remember their own theme, and themes switch without a restart. JMeter Studio is retired and does not need to be installed.
- **New Settings window.** Settings is wider and grouped into Interface, Chat, Agent, Spend limits and Privacy, with search across all of them. With Enhanced UI on, a gear in the JMeter header opens it in one click.
- **Read other chats during a run.** Open another chat while the agent or a request is still working. It is read-only until the run finishes, and **Return to running chat** takes you back.

### Improvements and fixes

- **Safer deletes in Agent Mode.** Deleting several elements in one plan review now removes the right ones, even when earlier deletes shift their positions.
- **Readable themes.** Text, selections, buttons, checkboxes and code editors keep enough contrast in every theme.

### Upgrading from JMeter Studio

Close JMeter, delete `jmeter-studio-oss-*.jar` from `lib/ext`, then turn on **Enhanced UI** and pick a theme under **Appearance**. The themes need Enhanced UI to be on.

[Full comparison with v4.2.2](https://github.com/QAInsights/jmeter-ai/compare/v4.2.2...v4.3.0)
