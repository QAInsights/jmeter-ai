# JMeter Load Profile Presets

Treat these as starting points only; always confirm actual production targets with the user.

| Profile | Threads / Load | Ramp-up | Duration | Purpose |
| :--- | :--- | :--- | :--- | :--- |
| **Smoke** | 1-5 users | 5-10 s | 1-2 min | Verify functional correctness, assertions, and correlation before scaling |
| **Baseline / Load** | 100% expected peak | 10-20% of duration | 15-60 min | Validate SLAs (p95/p99, error rate, throughput) under steady peak traffic |
| **Stress** | Stepped to 150-300% peak | Staged steps (2-5 min each) | 20-45 min | Find breaking point, bottleneck resource, and failure mode |
| **Spike** | Baseline + sudden burst (3-5x) | 0-10 s burst ramp | 5-15 min | Check autoscaling, circuit breakers, connection pools, and recovery |
| **Soak / Endurance** | 60-80% peak | 5-10 min | 2-8+ hours | Catch memory leaks, pool exhaustion, disk fill, and token expiry bugs |

## Little's Law Quick Check
`RPS = Active Users / (Avg Response Time + Think Time)`

Example: 100 users, 0.5 s avg response time, 4.5 s think time -> ~20 RPS.

## Property Template
- `threads`: `${__P(threads,10)}`
- `rampup`: `${__P(rampup,60)}`
- `duration`: `${__P(duration,600)}`
- `connectTimeout`: `${__P(connectTimeout,5000)}`
- `responseTimeout`: `${__P(responseTimeout,30000)}`

Always use `jmeter -n -t plan.jmx -l results.jtl -e -o report` for real load runs.
