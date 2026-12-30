---
name: load-profile-design
description: Design realistic JMeter load, stress, spike, and soak test profiles with proper ramp-up, pacing, think time, timeouts, assertions, and non-GUI readiness.
---

# Load Profile Design in JMeter

Use this skill when creating or reviewing Thread Groups, load profiles, timers, timeouts, and production-like workload models.

## Workflow
1. Inspect the plan with `get_tree_state` and read existing Thread Groups and HTTP Request Defaults.
2. Confirm the test type and target parameters (users or RPS, duration, ramp-up, think time, SLAs) with the user via `ask_user` if not specified.
3. Configure Thread Group scheduling explicitly:
   - Set `num_threads` and `ramp_time` explicitly (`ramp_time = 0` only when simultaneous thread start / spike behavior is requested).
   - Enable the scheduler (`scheduler = true`) with explicit `duration` and `loops = -1` for time-boxed runs.
4. Model realistic pacing and think time:
   - Add Uniform Random Timer or Gaussian Random Timer between user actions (avoid hammering endpoints in a tight loop unless running a saturation benchmark).
   - If targeting throughput (RPS), prefer a pacing timer or Constant Throughput Timer / throughput shaping approach over cranking threads blindly.
5. Enforce HTTP timeouts and assertions:
   - Set connect and response timeouts in HTTP Request Defaults (e.g., connect 5000 ms, response 30000 ms unless user specifies otherwise).
   - Add Response Assertions for status code and at least one meaningful body check so soft failures (HTTP 200 error pages) are caught.
6. Non-GUI readiness checklist:
   - Disable or remove heavy GUI listeners (View Results Tree, View Results in Table, Graph Results) before load runs.
   - Externalize host, port, threads, ramp-up, and duration via `${__P(prop,default)}`.
7. Call `read_skill_file` for this skill (using the active skill name listed below) with `path="profiles.md"` for concrete profile presets (smoke, load, stress, spike, soak).
8. Re-read modified Thread Groups and Defaults with `get_element_config`.
