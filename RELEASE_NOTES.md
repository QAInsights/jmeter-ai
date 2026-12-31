## Feather Wand - JMeter AI Agent v4.2.2

### What's new

- **Agent Skills.** Teach Agent Mode reusable playbooks with `SKILL.md` files. Three built-in skills cover OAuth2 token refresh, load profile design, and Groovy JSR223 best practices, and custom skills live under `~/.jmeter-ai/skills`. The `@skills` picker inserts `@skill:<name>`, while Settings can create, edit, duplicate, disable and delete skills.
- **Custom instructions.** Keep global agent rules in `~/.jmeter-ai/AGENTS.md` and edit them from Settings. The file reloads on every run, with a starter template and reset.
- **Variable dependencies through MCP.** Plan Peek's static variable dependency inspection is available as the read-only `get_variable_dependencies` tool for Agent Mode, the daemon and MCP clients.
- **A smoother guided demo.** The demo target card and **Run demo** button start the first-run Agent demo directly.

### Improvements and fixes

- **Safer skill loading.** Only a compact catalog enters the prompt. Full skills and reference files load on demand with bounded reads, path confinement, atomic writes, frontmatter preservation and protection against symlink escapes.
- **Last run ordering.** Transaction Controller rows keep their real execution order in shuffled runs, including duplicate labels in unexecuted branches.
- **Guided first run.** Demo activation is clearer and accessible, while custom URLs still use **Build & Run**.
- **Telemetry stats.** The private stats dashboard includes a 30-day input, output and total token trend.

[Full comparison with v4.2.1](https://github.com/QAInsights/jmeter-ai/compare/v4.2.1...v4.2.2)
