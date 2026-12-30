---
name: oauth2-token-refresh
description: Configure OAuth2 client-credentials or refresh-token acquisition, expiry guards, and Bearer Authorization headers in JMeter test plans.
---

# OAuth2 Token Refresh in JMeter

Use this skill when building or fixing a test plan that authenticates against an OAuth2/OIDC token endpoint.

## Workflow
1. Inspect the existing plan with `get_tree_state` before adding elements.
2. Keep token endpoint host, client ID, client secret, scope, and grant type in User Defined Variables or properties (`${__P(...)}`). Never hardcode secrets.
3. Prefer a dedicated token acquisition step:
   - Place a `POST` HTTP Request to the token endpoint (or a `setUp Thread Group` for shared client-credentials tokens, or per-thread expiry guard for virtual-user tokens).
   - Set `Content-Type: application/x-www-form-urlencoded` and pass form parameters (`grant_type`, `client_id`, `client_secret`, and optional `scope`). When using `grant_type=refresh_token`, first obtain the existing refresh token and include `refresh_token`.
   - Add a Response Assertion checking HTTP `200` and that the body contains `access_token`.
   - Add a JSON Extractor for `$.access_token` (e.g., `access_token`) and `$.expires_in` (e.g., `expires_in`).
4. Apply the token via an HTTP Header Manager with `Authorization: Bearer ${access_token}` scoped to the authenticated samplers (not the token endpoint itself).
5. When tests run longer than token lifetime, guard refresh with a JSR223 PreProcessor or If Controller that checks expiry minus a safety skew (30-60 seconds).
6. Call `read_skill_file` for this skill (using the active skill name listed below) with `path="groovy-refresh.md"` for tested Groovy snippets covering expiry tracking and shared-token synchronization.
7. Verify added elements and properties with `get_tree_state` and `get_element_config`.

## Guardrails
- Ask the user for the token URL, grant type, and variable names before inventing them.
- Avoid putting an `Authorization` header on the token request itself unless the provider explicitly requires HTTP Basic client auth.
- Avoid sharing a single `access_token` across threads via `vars`; `vars` is thread-local. Use `props` only for truly shared client-credentials tokens and synchronize refresh.
