## Feather Wand - JMeter AI Agent v4.2.0

### What's new

- **Chaos Test.** Break an app in Kubernetes with Chaos Mesh while your JMeter test runs, and find out whether the SLA held. You get p95 and errors before, during and after the fault, and a verdict of Passed, Failed or Inconclusive that never uses AI. Open it from **Run > Chaos Test...** or type `@chaos 300 ms delay on payment for 2 min`.
- **Find the breaking point.** Raise a network delay, packet loss or CPU load level by level and see the last level that held for each request.
- **Load from JMeter servers.** Send the load from your `remote_hosts` while your machine controls the fault. The servers do not need Feather Wand.
- **Chaos tests in CI.** Run the same test with `java -jar jmeter-agent-4.2.0.jar chaos` and get an exit code your pipeline can act on.
- **Explain.** Ask the AI model you selected for likely causes and what to check next. In Agent mode it can also read Grafana through Connectors.
- **Enhanced UI.** Give JMeter itself light and dark modes, an accent color, bundled fonts, zoom, tree search, a ramp-up preview and a **Last run** table. Turn it on from the wand icon in the menu bar, without a restart.

Chaos Test and Enhanced UI are both off by default. For Chaos Test, set `jmeter.ai.chaos.enabled=true` and list the allowed namespaces in `jmeter.ai.chaos.namespaces`. You need Chaos Mesh in a test cluster and `kubectl` on your PATH. Clusters and namespaces that look like production are refused.

### Improvements and fixes

- **Icon-only toolbar button.** The Feather Wand button in the JMeter toolbar shows its shortcut in a tooltip.
- **Exact times for connectors.** The agent queries the times you give it, instead of always using the last run.
- **Windows upgrades.** The README explains how to update while the headless daemon is in use.

[Setup and full guide](https://github.com/QAInsights/jmeter-ai#chaos-details)

[Full comparison with v4.1.1](https://github.com/QAInsights/jmeter-ai/compare/v4.1.1...v4.2.0)
