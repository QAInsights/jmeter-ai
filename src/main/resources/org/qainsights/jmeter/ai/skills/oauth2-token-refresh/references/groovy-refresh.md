# OAuth2 Groovy Reference Snippets

Use compiled Groovy (`cacheKey = true`) and never interpolate `${var}` inside the script body.

## 1. Record Token Expiry (JSR223 PostProcessor on token request)

```groovy
def rawExpires = vars.get('expires_in')
long ttlSeconds = 300L
if (rawExpires != null && rawExpires.isLong()) {
    ttlSeconds = rawExpires.toLong()
}
// Refresh 60s before expiry (minimum 10s skew for very short TTLs)
long skewSeconds = Math.min(60L, Math.max(10L, (long) (ttlSeconds / 5)))
long refreshAtMs = System.currentTimeMillis() + Math.max(0L, (ttlSeconds - skewSeconds) * 1000L)
vars.put('token_refresh_at_ms', String.valueOf(refreshAtMs))
```

## 2. Check Whether Refresh Is Needed (If Controller / JSR223 Sampler)

If Controller expression (Groovy):

```groovy
${__groovy(def t = vars.get('access_token'); def exp = vars.get('token_refresh_at_ms'); t == null || t.isEmpty() || exp == null || System.currentTimeMillis() >= exp.toLong())}
```

## 3. Share Client-Credentials Token Across Threads (JSR223 PostProcessor)

```groovy
def token = vars.get('access_token')
if (token != null && !token.isEmpty()) {
    props.put('shared_access_token', token)
    def exp = vars.get('token_refresh_at_ms')
    if (exp != null) {
        props.put('shared_token_refresh_at_ms', exp)
    }
}
```

Read into a thread's Header Manager with `${__P(shared_access_token,)}` or copy into `vars` when entering an iteration.

## 4. Synchronized Refresh Guard Note

If many threads expire simultaneously, add a brief random jitter (5-15 s) to the skew per thread or refresh on a dedicated timer/setUp+background thread to avoid a thundering herd on the IdP.
