## Feather Wand - JMeter AI Agent v4.2.1

### What's new

- **A better Last run table.** The Enhanced UI footer now clears or aggregates results, shows richer visuals, and lists Transaction Controllers alongside samplers.
- **Mac appearance, tuned.** Appearance controls preview the JMeter theme live and stay at the top right above a docked chat. The full-width Mac toolbar hides while Agent View detaches the workspace, and native Add menu entries match the Enhanced UI tree icons.
- **Accent-aware icons.** Settings and quick replies pick up your accent color, with a new Record pill.
- **Stronger auto-correlation.** Correlation now handles numeric IDs, built-in patterns, JSON extractors, and reuse across headers or the raw body.

### Improvements and fixes

- **Footer layout.** The expanded footer is capped relative to the workspace so its header stays visible, never overlaps the results header on narrow widths, and scrolls horizontally when the table columns are wider.
- **Keyboard navigation.** Row navigation and the Shift+F10 context menu shortcut work in the Last run table again, and row actions keep table focus.
- **Fresh results.** Stale footer results clear when you switch or close test plans, redacted sampler and transaction labels locate correctly in the tree, and aggregate history survives the first save of an untitled plan.
- **Save handling.** The saved TestPlanContext is captured synchronously, the active plan rebinds on Save As, and the context menu no longer erases results.
- **Theme refresh.** Last run components pick up light or dark switches immediately, Appearance opens centered over Settings, and About recenters on opening.
- **Error detail.** A soft-failure response code is no longer cited as the JMeter error detail.

[Full comparison with v4.2.0](https://github.com/QAInsights/jmeter-ai/compare/v4.2.0...v4.2.1)
