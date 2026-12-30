---
name: groovy-jsr223-best-practices
description: Write fast, thread-safe Groovy JSR223 samplers, preprocessors, postprocessors, and assertions in JMeter without script-cache busting or memory leaks.
---

# Groovy JSR223 Best Practices in JMeter

Use this skill whenever adding, reviewing, or refactoring JSR223 elements in a JMeter test plan.

## Core Rules
1. Always set `scriptLanguage` to `groovy` (avoid BeanShell or Nashorn/JavaScript for load tests).
2. Always enable script compilation caching (`cacheKey = true`) so Groovy compiles once instead of per request.
3. Never embed `${var}` or `${__function()}` inside the JSR223 script body:
   - Inline interpolation changes the script text on every user/iteration, which **defeats compilation caching** and causes Metaspace leaks/GC pauses.
   - Instead, read values dynamically using `vars.get('varName')` and `props.get('propName')`, or pass static expressions via the **Parameters** field (`Parameters` / `args[]`).
4. Keep scripts lightweight and thread-safe:
   - Do not create heavy objects (`ObjectMapper`, `Pattern`, `SimpleDateFormat`) inside hot loops when a static/compiled helper or `ThreadLocal` can be reused.
   - Use `java.time` (`Instant`, `DateTimeFormatter`) instead of `SimpleDateFormat` (not thread-safe).
   - Guard null values from `vars.get(...)` and `prev.getResponseDataAsString()`.
5. Log sparingly under load:
   - Prefer `log.debug(...)` for per-request diagnostics and `log.error(...)` for unexpected failures.
   - Never log credentials, bearer tokens, or full PII payloads.
6. Set sampler results cleanly in JSR223 Samplers:
   - Set `SampleResult.setSuccessful(false)` and `SampleResult.setResponseMessage(...)` on failure rather than swallowing exceptions silently.
7. Call `read_skill_file` for this skill (using the active skill name listed below) with `path="snippets.md"` for reusable Groovy templates (JSON parsing, assertion checks, safe variable handling).
