# Groovy JSR223 Reference Snippets

All snippets assume `scriptLanguage = groovy` and `cacheKey = true`.

## 1. Parse JSON Response Safely (JSR223 PostProcessor)

```groovy
import groovy.json.JsonSlurper

def body = prev.getResponseDataAsString()
if (!body) {
    log.warn('Empty response for sampler: {}', prev.getSampleLabel())
    return
}
def parsed = new JsonSlurper().parseText(body)
def id = parsed?.data?.id
if (id != null) {
    vars.put('item_id', id.toString())
}
```

## 2. Custom Response Assertion (JSR223 Assertion)

```groovy
import groovy.json.JsonSlurper

def code = prev.getResponseCode()
if (code != '200') {
    AssertionResult.setFailure(true)
    AssertionResult.setFailureMessage("Expected HTTP 200 but got ${code}")
    return
}
def json = new JsonSlurper().parseText(prev.getResponseDataAsString())
if (!json?.status || json.status != 'ok') {
    AssertionResult.setFailure(true)
    AssertionResult.setFailureMessage("Unexpected status field: ${json?.status}")
}
```

## 3. Generate UTC Timestamp (JSR223 PreProcessor)

```groovy
import java.time.Instant

vars.put('request_ts', Instant.now().toString())
```

## 4. Avoid Script Cache Busting

Bad (compiles a new class per unique value):
```groovy
def user = "${username}" // DO NOT DO THIS
```

Good (cached compilation):
```groovy
def user = vars.get('username')
```
