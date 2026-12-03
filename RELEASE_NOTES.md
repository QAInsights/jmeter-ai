## Feather Wand - JMeter AI Agent v4.0.3

### What's new

- **Feedback welcome card.** The welcome screen adds a "Help shape Feather Wand" card beside the P95 Bench card. **Share feedback** opens the Feather Wand feedback form in your browser, in both provider states.
- **Agentic transparency and control.** Confirmation previews explain empty correlation stores, undo rewrites the agent history so follow-up requests see the restored plan, and transcript selections stay highlighted when streaming completes. (#299)
- **Zoom-aware IntelliSense.** The `@` suggestion popup scales with JMeter zoom and keeps its placement when the chat panel resizes. (#301)

### Improvements and fixes

- **Keyboard-only focus ring.** Buttons draw the focus ring only for keyboard focus, so mouse clicks no longer leave an outline around welcome links and other actions.
- **Shared provider recovery.** Chat and Agent Mode reuse one provider recovery path, and saved chat roles keep the Latest action visible. (#298)
- **Wave 5 consistency and theming.** Cross-surface theming and dialog polish, code selection survives look-and-feel updates, and chat selections and tree navigation refresh after edits. (#301)
- **Wave 4 onboarding and model picker.** Calmer onboarding and provider setup, empty model favorites stay hidden, blank space is ignored in picker search, and Anthropic gateway discovery is fixed. (#300)
- **Wave 2 chat follow and scroll.** The transcript keeps its scroll position and text selection while live output grows, and chat follow resumes through reply layout changes. (#298)
- **Wave 1 P0 usability.** JSR223 shortcuts use the syntax editor undo history, refactors replace atomically, Markdown hover tips and Correlation Studio row approval shortcuts are fixed, scrollbar height and card metadata ellipsis are preserved, and the Free icon renders. (#297)

[Full comparison with v4.0.2](https://github.com/QAInsights/jmeter-ai/compare/v4.0.2...v4.0.3)
