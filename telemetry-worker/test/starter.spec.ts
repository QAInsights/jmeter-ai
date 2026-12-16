import { env, SELF, createExecutionContext, waitOnExecutionContext } from "cloudflare:test";
import { beforeEach, afterEach, describe, it, expect, vi } from "vitest";
import { handleStarter, starterStats } from "../src/starter";
import { UUID_RE } from "../src/index";

const UUID = "3f6b9f2e-9c1a-4d2b-8e5f-1a2b3c4d5e6f";
let ip: string;
function chat(
	body: unknown = { messages: [{ role: "user", content: "Hello" }] },
	id = UUID,
	address = ip,
	extraHeaders: Record<string, string> = {},
) {
	return SELF.fetch("https://example.com/v1/starter/chat/completions", {
		method: "POST",
		headers: { Authorization: `Bearer ${id}`, "CF-Connecting-IP": address, ...extraHeaders },
		body: JSON.stringify(body),
	});
}
function completion() {
	return new Response(JSON.stringify({ choices: [{ message: { role: "assistant", content: "Hi" } }], usage: { prompt_tokens: 100, completion_tokens: 50 } }));
}
beforeEach(async () => {
	await env.DB.exec("DELETE FROM starter_messages; DELETE FROM starter_usage; DELETE FROM starter_budget_reservations; DELETE FROM starter_rejections;");
	env.STARTER_API_KEY = "test-primary";
	env.STARTER_IP_HASH_SECRET = "test-ip-hash-secret";
	env.STARTER_MONTHLY_BUDGET_USD = "50";
	env.STARTER_FREE_MESSAGES = "25";
	env.STARTER_IP_MESSAGES = "250";
	env.STARTER_GUIDED_MESSAGES = "10";
	env.STARTER_MODEL = undefined;
	env.STARTER_INPUT_USD_PER_MTOK = undefined;
	env.STARTER_OUTPUT_USD_PER_MTOK = undefined;
	env.STARTER_MAX_OUTPUT_TOKENS = "2048";
	env.STARTER_UPSTREAM_URL = undefined;
	ip = crypto.randomUUID();
});
afterEach(() => vi.restoreAllMocks());

describe("starter chat", () => {
	it.each([undefined, ""])("requires an IP hash secret (value=%s)", async secret => {
		const ctx = createExecutionContext();
		const fetch = vi.spyOn(globalThis, "fetch");
		const res = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": ip },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
		}), { ...env, STARTER_IP_HASH_SECRET: secret }, ctx, UUID_RE);
		await waitOnExecutionContext(ctx);
		expect(res.status).toBe(503);
		expect(await res.json()).toMatchObject({ error: { code: "starter_unavailable" } });
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		expect(res.headers.get("X-Starter-Limit")).toBe("25");
		expect(fetch).not.toHaveBeenCalled();
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: 0 });
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_usage").first()).toEqual({ n: 0 });
	});
	it("stores stable HMAC-SHA-256 IP identities that depend on the secret", async () => {
		vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		const address = "203.0.113.42";
		expect((await chat(undefined, UUID, address)).status).toBe(200);
		expect((await chat(undefined, crypto.randomUUID(), address)).status).toBe(200);
		const rows = await env.DB.prepare("SELECT ip_hash FROM starter_messages").all();
		expect(rows.results).toEqual([
			{ ip_hash: "7a13c1f1fdcc1fdfb801882293b00dc75579a8fa917c0168c99d3b0453f8eef9" },
			{ ip_hash: "7a13c1f1fdcc1fdfb801882293b00dc75579a8fa917c0168c99d3b0453f8eef9" },
		]);
		env.STARTER_IP_HASH_SECRET = "another-test-ip-hash-secret";
		expect((await chat(undefined, crypto.randomUUID(), address)).status).toBe(200);
		expect(await env.DB.prepare("SELECT COUNT(DISTINCT ip_hash) AS n FROM starter_messages").first()).toEqual({ n: 2 });
	});
	it("rejects invalid authentication", async () => {
		const spy = vi.spyOn(globalThis, "fetch");
		const res = await chat(undefined, "not-a-uuid");
		expect(res.status).toBe(401);
		expect(await res.json()).toMatchObject({ error: { message: "A Feather Wand starter ID is required." } });
		expect(res.headers.get("X-Starter-Limit")).toBe("25");
		expect(spy).not.toHaveBeenCalled();
	});
	it("allows 25 monthly messages then rejects the 26th", async () => {
		vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		for (let i = 0; i < 25; i++) {
			const res = await chat();
			expect(res.status).toBe(200);
			expect(res.headers.get("X-Starter-Remaining")).toBe(String(24 - i));
		}
		const res = await chat();
		expect(res.status).toBe(402);
		expect(res.headers.get("X-Starter-Remaining")).toBe("0");
		expect(await res.json()).toMatchObject({ error: { code: "starter_quota_exhausted", reason: "install" } });
	});
	it("enforces the monthly shared IP quota and allows >30 installs by default", async () => {
		vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		for (let i = 0; i < 31; i++) expect((await chat(undefined, crypto.randomUUID())).status).toBe(200);

		const ctx = createExecutionContext();
		const address = "198.51.100.77";
		const limitedEnv = { ...env, STARTER_IP_MESSAGES: "4" };
		for (let i = 0; i < 4; i++) {
			const res = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
				method: "POST", headers: { Authorization: `Bearer ${crypto.randomUUID()}`, "CF-Connecting-IP": address },
				body: JSON.stringify({ messages: [{ role: "user", content: "Hello" }] }),
			}), limitedEnv, ctx, UUID_RE);
			expect(res.status).toBe(200);
		}
		const blocked = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", headers: { Authorization: `Bearer ${crypto.randomUUID()}`, "CF-Connecting-IP": address },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hello" }] }),
		}), limitedEnv, ctx, UUID_RE);
		await waitOnExecutionContext(ctx);
		expect(blocked.status).toBe(402);
		expect(blocked.headers.get("X-Starter-Remaining")).toBe("25");
		expect(await blocked.json()).toMatchObject({ error: { code: "starter_quota_exhausted", reason: "ip" } });
	});
	it.each([500, 503, 429, 402, 401, 403])("refunds on upstream %s", async status => {
		vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response("failed", { status }));
		const res = await chat();
		expect(res.status).toBe(502);
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: 0 });
	});
	it("refunds on network failure", async () => {
		const spy = vi.spyOn(globalThis, "fetch").mockRejectedValue(new Error("offline"));
		const res = await chat();
		expect(res.status).toBe(502);
		expect(await res.json()).toMatchObject({ error: { code: "starter_upstream_error" } });
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		expect(spy).toHaveBeenCalledTimes(1);
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: 0 });
	});
	it("strips tools, overrides model and clamps both token fields", async () => {
		const spy = vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		expect((await chat({ messages: [{ role: "user", content: "Hi" }], tools: [{}], tool_choice: "auto", functions: [{}], function_call: "auto", model: "expensive", models: ["paid"], plugins: [{ id: "web" }], route: "fallback", max_tokens: 9000, max_completion_tokens: 4000 })).status).toBe(200);
		const init = spy.mock.calls[0][1]!;
		const body = JSON.parse(String(init.body));
		expect(body.model).toBe("nvidia/NVIDIA-Nemotron-3.5-Lightning");
		expect(body.max_tokens).toBe(2048);
		expect(body.max_completion_tokens).toBe(2048);
		for (const key of ["tools", "tool_choice", "functions", "function_call", "models", "plugins", "route"]) expect(body).not.toHaveProperty(key);
	});
	it.each([undefined, "512"])("uses the default or configured cap when token limits are omitted (%s)", async cap => {
		env.STARTER_MAX_OUTPUT_TOKENS = cap;
		const spy = vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		expect((await chat()).status).toBe(200);
		expect(JSON.parse(String(spy.mock.calls[0][1]?.body)).max_tokens).toBe(cap === undefined ? 2048 : 512);
	});
	it.each([[undefined, undefined], ["0.06", "0.16"], ["0", "0.16"], ["0.06", "0"], ["0", "0"]])("blocks the upstream at exhausted monthly budgets (%s/%s)", async (input, output) => {
		env.STARTER_INPUT_USD_PER_MTOK = input;
		env.STARTER_OUTPUT_USD_PER_MTOK = output;
		await env.DB.prepare("INSERT INTO starter_usage(month,install_id,upstream,input_tokens,output_tokens,cost_usd) VALUES (?,?,?,0,0,50)")
			.bind(new Date().toISOString().slice(0, 7), UUID, "primary").run();
		const spy = vi.spyOn(globalThis, "fetch");
		const res = await chat();
		expect(res.status).toBe(503);
		expect(await res.json()).toMatchObject({ error: { code: "starter_budget_exhausted" } });
		expect(spy).not.toHaveBeenCalled();
	});
	it("blocks the paid provider at a zero budget and refunds the message", async () => {
		env.STARTER_MONTHLY_BUDGET_USD = "0";
		const spy = vi.spyOn(globalThis, "fetch");
		const res = await chat();
		expect(res.status).toBe(503);
		expect(await res.json()).toMatchObject({ error: { code: "starter_budget_exhausted" } });
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		expect(spy).not.toHaveBeenCalled();
	});
	it("calls DeepInfra directly with the default model and no gateway routing or attribution", async () => {
		const spy = vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		expect((await chat()).status).toBe(200);
		expect(spy.mock.calls[0][0]).toBe("https://api.deepinfra.com/v1/openai/chat/completions");
		const init = spy.mock.calls[0][1]!;
		expect(init.headers).toEqual({ Authorization: "Bearer test-primary", "Content-Type": "application/json" });
		expect(JSON.parse(String(init.body)).model).toBe("nvidia/NVIDIA-Nemotron-3.5-Lightning");
		expect(JSON.parse(String(init.body))).not.toHaveProperty("provider");
	});
	it("accounts for default DeepInfra usage at direct rates", async () => {
		vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		expect((await chat()).status).toBe(200);
		const usage = await env.DB.prepare("SELECT upstream,cost_usd FROM starter_usage").first<{ upstream: string; cost_usd: number }>();
		expect(usage?.upstream).toBe("primary");
		expect(usage?.cost_usd).toBeCloseTo((100 * 0.06 + 50 * 0.16) / 1e6, 10);
	});
	it("strips client routing, prompt-storage and premium-tier options", async () => {
		const spy = vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		expect((await chat({ messages: [{ role: "user", content: "Hi", cache_control: { type: "ephemeral" } }],
			provider: { only: ["other"] }, models: ["other"], route: "other", cache_control: {}, store: true,
			prompt_cache_key: "session", prompt_cache_options: { mode: "explicit", ttl: "1h" }, prompt_cache_breakpoint: {}, service_tier: "priority" })).status).toBe(200);
		expect(JSON.parse(String(spy.mock.calls[0][1]?.body))).toEqual({
			messages: [{ role: "user", content: "Hi" }], model: "nvidia/NVIDIA-Nemotron-3.5-Lightning", max_tokens: 2048 });
	});
	it("honors an explicit upstream and model override without gateway fields", async () => {
		env.STARTER_UPSTREAM_URL = "https://provider.example/chat/completions";
		env.STARTER_MODEL = "custom-model";
		const spy = vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		expect((await chat()).status).toBe(200);
		expect(spy.mock.calls[0][0]).toBe(env.STARTER_UPSTREAM_URL);
		expect(JSON.parse(String(spy.mock.calls[0][1]?.body)).model).toBe("custom-model");
		expect(JSON.parse(String(spy.mock.calls[0][1]?.body))).not.toHaveProperty("provider");
	});
	it("returns unavailable without the provider secret", async () => {
		env.STARTER_API_KEY = "";
		const res = await chat();
		expect(res.status).toBe(503);
		expect(await res.json()).toMatchObject({ error: { code: "starter_unavailable" } });
	});
	it("passes DeepInfra SSE through unchanged and records usage from the final finish chunk", async () => {
		const sse = 'data: {"choices":[{"delta":{"content":"Hi"},"finish_reason":null}]}\n\ndata: {"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":20,"completion_tokens":10}}\n\ndata: [DONE]\n\n';
		const bytes = new TextEncoder().encode(sse);
		const spy = vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(new ReadableStream({ start(c) {
			c.enqueue(bytes.slice(0, 42)); c.enqueue(bytes.slice(42)); c.close();
		} })));
		const res = await chat({ messages: [{ role: "user", content: "Hi" }], stream: true });
		expect(await res.text()).toBe(sse);
		expect(JSON.parse(String(spy.mock.calls[0][1]?.body)).stream_options).toEqual({ include_usage: true });
		await vi.waitFor(async () => expect(await env.DB.prepare("SELECT input_tokens,output_tokens FROM starter_usage").first()).toEqual({ input_tokens: 20, output_tokens: 10 }));
		const usage = await env.DB.prepare("SELECT cost_usd FROM starter_usage").first<{ cost_usd: number }>();
		expect(usage?.cost_usd).toBeCloseTo((20 * 0.06 + 10 * 0.16) / 1e6, 10);
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: 1 });
	});
	it.each(["", 'data: {"choices":[{"delta":{"role":"assistant","content":""}}]}\n\ndata: [DONE]\n\n'])
	("refunds a successful stream with no answer content", async sse => {
		vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(sse));
		const ctx = createExecutionContext();
		const res = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": ip },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }], stream: true }),
		}), env, ctx, UUID_RE);
		expect(res.status).toBe(502);
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		await waitOnExecutionContext(ctx);
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: 0 });
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_usage").first()).toEqual({ n: 1 });
	});
	it.each([false, true])("refunds a failed stream only before an answer (answered=%s)", async answered => {
		let controller: ReadableStreamDefaultController<Uint8Array>;
		const stream = new ReadableStream<Uint8Array>({ start(c) { controller = c; } });
		vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(stream));
		const ctx = createExecutionContext();
		const pending = handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": ip },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }], stream: true }),
		}), env, ctx, UUID_RE);
		controller!.enqueue(new TextEncoder().encode(`data: ${JSON.stringify({ choices: [{ delta: { content: answered ? "Hi" : "" } }], usage: { prompt_tokens: 20, completion_tokens: 10 } })}\n\n`));
		if (answered) {
			const res = await pending;
			const reader = res.body!.getReader();
			await reader.read();
			controller!.error(new Error("upstream disconnected"));
			await expect(reader.read()).rejects.toThrow();
		} else {
			await vi.waitFor(() => expect(stream.locked).toBe(true));
			await vi.waitFor(async () => expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: 1 }));
			controller!.error(new Error("upstream disconnected"));
			const res = await pending;
			expect(res.status).toBe(502);
			expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		}
		await waitOnExecutionContext(ctx);
		expect(await env.DB.prepare("SELECT input_tokens,output_tokens FROM starter_usage").first()).toEqual({ input_tokens: 20, output_tokens: 10 });
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: answered ? 1 : 0 });
	});
	it.each([{ error: { message: "provider failed" } }, { choices: [] }, { choices: [{ message: { content: "  " } }] }])
	("refunds error envelopes and empty JSON completions", async result => {
		vi.spyOn(globalThis, "fetch").mockImplementation(async () => Response.json({ ...result, usage: { prompt_tokens: 20, completion_tokens: 1 } }));
		const res = await chat();
		expect(res.status).toBe(502);
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		expect(await env.DB.prepare("SELECT input_tokens FROM starter_usage").first()).toEqual({ input_tokens: 20 });
	});
	it("records a failed paid attempt and blocks the next request at the budget cap", async () => {
		env.STARTER_INPUT_USD_PER_MTOK = "1";
		env.STARTER_MONTHLY_BUDGET_USD = "0.01";
		const spy = vi.spyOn(globalThis, "fetch").mockImplementation(async () => Response.json({ usage: { prompt_tokens: 10000 } }, { status: 429 }));
		const res = await chat();
		expect(res.status).toBe(502);
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		expect((await chat()).status).toBe(503);
		expect(spy).toHaveBeenCalledTimes(1);
	});
	it("atomically reserves paid budget while another request is in flight", async () => {
		env.STARTER_MONTHLY_BUDGET_USD = "0.0006";
		let release!: (res: Response) => void;
		const spy = vi.spyOn(globalThis, "fetch").mockImplementation(() => new Promise(resolve => { release = resolve; }));
		const ctx = createExecutionContext();
		const directChat = (id: string) => handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", headers: { Authorization: `Bearer ${id}`, "CF-Connecting-IP": ip },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
		}), env, ctx, UUID_RE);
		const first = directChat(UUID);
		await vi.waitFor(() => expect(spy).toHaveBeenCalledTimes(1));
		const blocked = await directChat(crypto.randomUUID());
		expect(blocked.status).toBe(503);
		expect(blocked.headers.get("X-Starter-Remaining")).toBe("25");
		release(completion());
		expect((await first).status).toBe(200);
		await waitOnExecutionContext(ctx);
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_budget_reservations").first()).toEqual({ n: 0 });
	});
	it("times out a stalled provider and refunds without retrying", async () => {
		vi.useFakeTimers();
		try {
			const spy = vi.spyOn(globalThis, "fetch").mockImplementationOnce((_url, init) => new Promise((_resolve, reject) => {
				init!.signal!.addEventListener("abort", () => reject(new Error("timed out")));
			})).mockImplementation(async () => completion());
			const ctx = createExecutionContext();
			const pending = handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
				method: "POST", headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": ip },
				body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
			}), env, ctx, UUID_RE);
			await vi.waitFor(() => expect(spy).toHaveBeenCalledTimes(1));
			await vi.advanceTimersByTimeAsync(120_000);
			const res = await pending;
			expect(res.status).toBe(502);
			expect(res.headers.get("X-Starter-Remaining")).toBe("25");
			await waitOnExecutionContext(ctx);
			expect(spy).toHaveBeenCalledTimes(1);
			expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: 0 });
		} finally { vi.useRealTimers(); }
	});
	function mockAccountingBatch(batchImpl: (statements: D1PreparedStatement[]) => Promise<D1Result<unknown>[]>) {
		const usageStatements = new WeakSet<object>();
		return new Proxy(env.DB, {
			get(target, key) {
				if (key === "prepare") {
					return (sql: string) => {
						const stmt = target.prepare(sql);
						if (!sql.includes("INSERT INTO starter_usage")) return stmt;
						return new Proxy(stmt, {
							get(sTarget, sKey) {
								if (sKey === "bind") {
									return (...args: unknown[]) => {
										const bound = sTarget.bind(...args);
										usageStatements.add(bound);
										return bound;
									};
								}
								const val = Reflect.get(sTarget, sKey);
								return typeof val === "function" ? val.bind(sTarget) : val;
							},
						});
					};
				}
				if (key === "batch") {
					return (statements: D1PreparedStatement[]) =>
						statements.some(s => usageStatements.has(s))
							? batchImpl(statements)
							: target.batch(statements);
				}
				const val = Reflect.get(target, key);
				return typeof val === "function" ? val.bind(target) : val;
			},
		});
	}
	it("keeps refunds independent of accounting failure", async () => {
		const ctx = createExecutionContext();
		const batch = vi.fn().mockImplementationOnce(async (statements: D1PreparedStatement[]) => {
			await env.DB.batch(statements);
			throw new Error("lost accounting acknowledgement");
		}).mockImplementation((statements: D1PreparedStatement[]) => env.DB.batch(statements));
		const db = mockAccountingBatch(batch);
		const spy = vi.spyOn(globalThis, "fetch").mockImplementationOnce(async () => new Response("limited", { status: 429 }))
			.mockImplementation(async () => completion());
		const res = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": ip },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
		}), { ...env, DB: db }, ctx, UUID_RE);
		expect(res.status).toBe(502);
		await waitOnExecutionContext(ctx);
		expect(spy).toHaveBeenCalledTimes(1);
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: 0 });
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_usage").first()).toEqual({ n: 1 });
	});
	it("expires paid reservations when both accounting writes fail", async () => {
		const ctx = createExecutionContext();
		const batch = vi.fn().mockRejectedValue(new Error("accounting unavailable"));
		const db = mockAccountingBatch(batch);
		const spy = vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		const directChat = () => handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": ip },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
		}), { ...env, DB: db, STARTER_MONTHLY_BUDGET_USD: "0.0006" }, ctx, UUID_RE);
		expect((await directChat()).status).toBe(200);
		await waitOnExecutionContext(ctx);
		expect(batch).toHaveBeenCalledTimes(2);
		expect((await directChat()).status).toBe(503);
		expect(spy).toHaveBeenCalledTimes(1);
		vi.spyOn(Date, "now").mockReturnValue(Date.now() + 600_001);
		expect((await directChat()).status).toBe(200);
		expect(spy).toHaveBeenCalledTimes(2);
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_budget_reservations WHERE expires_at > ?")
			.bind(Date.now()).first()).toEqual({ n: 1 });
		await waitOnExecutionContext(ctx);
	});
	it.each([{}, { prompt_tokens: "bad", completion_tokens: -1 }])("uses the paid cost bound for malformed usage %j", async usage => {
		vi.spyOn(globalThis, "fetch").mockImplementation(async () => new Response(JSON.stringify({
			choices: [{ message: { content: "Hello" } }], usage,
		})));
		env.STARTER_INPUT_USD_PER_MTOK = "1";
		env.STARTER_OUTPUT_USD_PER_MTOK = "1";
		const res = await chat();
		expect(res.status, await res.clone().text()).toBe(200);
		const cost = await env.DB.prepare("SELECT cost_usd AS cost FROM starter_usage").first<{ cost: number }>();
		expect(cost!.cost).toBeGreaterThan(0);
	});
	it.each([false, true])("refunds admission write errors even when committed=%s", async committed => {
		const ctx = createExecutionContext();
		const db = new Proxy(env.DB, { get(target, key) {
			if (key === "batch") return target.batch.bind(target);
			if (key !== "prepare") return Reflect.get(target, key);
			return (sql: string) => {
				const statement = target.prepare(sql);
				if (!sql.includes("INSERT INTO starter_budget_reservations")) return statement;
				return { bind: (...args: any[]) => ({ run: async () => {
					if (committed) await statement.bind(...args).run();
					throw new Error("admission failed");
				} }) };
			};
		} });
		const fetch = vi.spyOn(globalThis, "fetch");
		const res = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": ip },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
		}), { ...env, DB: db, STARTER_INPUT_USD_PER_MTOK: "1" }, ctx, UUID_RE);
		await waitOnExecutionContext(ctx);
		expect(res.status).toBe(502);
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		expect(fetch).not.toHaveBeenCalled();
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: 0 });
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_budget_reservations").first()).toEqual({ n: 0 });
	});
	it("refunds a disconnect before answer text without waiting for the attempt deadline", async () => {
		const ctx = createExecutionContext();
		const disconnect = new AbortController();
		let started!: () => void;
		const ready = new Promise<void>(resolve => { started = resolve; });
		vi.spyOn(globalThis, "fetch").mockImplementation(async (_url, init) => {
			return new Response(new ReadableStream({ start(controller) {
				init!.signal!.addEventListener("abort", () => controller.error(new Error("disconnected")), { once: true });
				started();
			} }));
		});
		const pending = handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", signal: disconnect.signal,
			headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": ip },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }], stream: true }),
		}), env, ctx, UUID_RE);
		await ready;
		disconnect.abort();
		const res = await pending;
		await waitOnExecutionContext(ctx);
		expect(res.status).toBe(502);
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
	});
	it("does not retry after a provider header-wait disconnect", async () => {
		const ctx = createExecutionContext();
		const disconnect = new AbortController();
		let started!: () => void;
		const ready = new Promise<void>(resolve => { started = resolve; });
		const fetch = vi.spyOn(globalThis, "fetch").mockImplementation((_url, init) => new Promise((_resolve, reject) => {
			init!.signal!.addEventListener("abort", () => reject(new Error("disconnected")), { once: true });
			started();
		}));
		const pending = handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", signal: disconnect.signal,
			headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": ip },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
		}), env, ctx, UUID_RE);
		await ready;
		disconnect.abort();
		const res = await pending;
		await waitOnExecutionContext(ctx);
		expect(res.status).toBe(502);
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		expect(fetch).toHaveBeenCalledTimes(1);
		const charged = await env.DB.prepare("SELECT SUM(cost_usd) AS cost FROM starter_usage").first<{ cost: number }>();
		expect(charged?.cost).toBeGreaterThan(0);
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_budget_reservations").first()).toEqual({ n: 0 });
	});
	it("releases a paid reservation without a charge if disconnected during admission", async () => {
		const ctx = createExecutionContext();
		const disconnect = new AbortController();
		const db = new Proxy(env.DB, { get(target, key) {
			if (key === "batch") return target.batch.bind(target);
			if (key !== "prepare") return Reflect.get(target, key);
			return (sql: string) => {
				const statement = target.prepare(sql);
				if (!sql.includes("INSERT INTO starter_budget_reservations")) return statement;
				return { bind: (...args: any[]) => ({ run: async () => {
					const result = await statement.bind(...args).run();
					disconnect.abort();
					return result;
				} }) };
			};
		} });
		const fetch = vi.spyOn(globalThis, "fetch");
		const res = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", signal: disconnect.signal,
			headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": ip },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
		}), { ...env, DB: db, STARTER_INPUT_USD_PER_MTOK: "1" }, ctx, UUID_RE);
		await waitOnExecutionContext(ctx);
		expect(res.status).toBe(502);
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		expect(fetch).not.toHaveBeenCalled();
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_usage").first()).toEqual({ n: 0 });
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_budget_reservations").first()).toEqual({ n: 0 });
	});
	it.each([401, 402, 403, 429, 500, 503])("returns a terminal error on %s and records only the attempted provider", async status => {
		env.STARTER_INPUT_USD_PER_MTOK = "1";
		env.STARTER_OUTPUT_USD_PER_MTOK = "2";
		const spy = vi.spyOn(globalThis, "fetch").mockImplementation(async () =>
			new Response(JSON.stringify({ usage: { prompt_tokens: 10, completion_tokens: 5 } }), { status }));
		const res = await chat();
		expect(res.status).toBe(502);
		expect(await res.json()).toMatchObject({ error: { code: "starter_upstream_error" } });
		expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		expect(spy).toHaveBeenCalledTimes(1);
		const rows = (await env.DB.prepare("SELECT upstream,cost_usd FROM starter_usage").all()).results;
		expect(rows).toHaveLength(1);
		expect(rows[0].upstream).toBe("primary");
		expect(rows[0].cost_usd).toBeCloseTo(0.00002, 10);
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: 0 });
	});
	it.each([{}, { messages: [] }, { messages: Array(101).fill({ role: "user", content: "hi" }) }, { messages: [{ role: "user", content: "x".repeat(65536) }] }])("rejects invalid or oversized chats", async body => {
		expect((await chat(body)).status).toBe(400);
	});
	it("rate limits bursts", async () => {
		env.STARTER_API_KEY = "";
		for (let i = 0; i < 60; i++) await chat();
		expect((await chat()).status).toBe(429);
	});
	it("resets install and IP quotas each UTC month and ignores pre-migration rows", async () => {
		vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		const now = new Date();
		const prevMonth = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth() - 1, 1)).toISOString().slice(0, 7);
		const address = "203.0.113.42";
		const ipHash = "7a13c1f1fdcc1fdfb801882293b00dc75579a8fa917c0168c99d3b0453f8eef9";
		const stmts: D1PreparedStatement[] = [];
		for (let i = 0; i < 25; i++) {
			stmts.push(env.DB.prepare("INSERT INTO starter_messages(id, install_id, ip_hash, month, kind) VALUES (?, ?, ?, ?, 'chat')")
				.bind(`prev-inst-${i}`, UUID, ipHash, prevMonth));
			stmts.push(env.DB.prepare("INSERT INTO starter_messages(id, install_id, ip_hash, month, kind) VALUES (?, ?, ?, '', 'chat')")
				.bind(`legacy-inst-${i}`, UUID, ipHash));
		}
		for (let i = 0; i < 4; i++) {
			stmts.push(env.DB.prepare("INSERT INTO starter_messages(id, install_id, ip_hash, month, kind) VALUES (?, ?, ?, ?, 'chat')")
				.bind(`prev-ip-${i}`, crypto.randomUUID(), ipHash, prevMonth));
			stmts.push(env.DB.prepare("INSERT INTO starter_messages(id, install_id, ip_hash, month, kind) VALUES (?, ?, ?, '', 'chat')")
				.bind(`legacy-ip-${i}`, crypto.randomUUID(), ipHash));
		}
		await env.DB.batch(stmts);

		const ctx = createExecutionContext();
		const res = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST",
			headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": address },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hello" }] }),
		}), { ...env, STARTER_IP_MESSAGES: "4" }, ctx, UUID_RE);
		await waitOnExecutionContext(ctx);
		expect(res.status).toBe(200);
		expect(res.headers.get("X-Starter-Remaining")).toBe("24");
		expect(res.headers.get("X-Starter-Limit")).toBe("25");
	});
	it("isolates Guided First Run turns from chat allowance for header and v4.0.6 system prompt callers", async () => {
		vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		const guidedBody = {
			stream: false,
			messages: [
				{ role: "system", content: "You are executing H1 Guided First Run to build and run the user's first working test plan quickly." },
				{ role: "user", content: "Guided first run: Build and run a lightweight JMeter load test" },
			],
		};

		for (let i = 0; i < 5; i++) {
			const res = await chat(undefined, UUID, ip, { "X-Starter-Purpose": "guided_first_run" });
			expect(res.status).toBe(200);
			expect(res.headers.get("X-Starter-Remaining")).toBe("25");
			expect(res.headers.get("X-Starter-Limit")).toBe("25");
		}
		for (let i = 0; i < 5; i++) {
			const res = await chat(guidedBody, UUID, ip);
			expect(res.status).toBe(200);
			expect(res.headers.get("X-Starter-Remaining")).toBe("25");
		}

		const blocked = await chat(guidedBody, UUID, ip);
		expect(blocked.status).toBe(402);
		expect(blocked.headers.get("X-Starter-Remaining")).toBe("25");
		expect(await blocked.json()).toMatchObject({ error: { code: "starter_quota_exhausted", reason: "guided" } });

		const chatRes = await chat(undefined, UUID, ip);
		expect(chatRes.status).toBe(200);
		expect(chatRes.headers.get("X-Starter-Remaining")).toBe("24");
	});
	it("counts Guided First Run requests toward shared monthly IP quota and refunds upstream failures", async () => {
		const fetch = vi.spyOn(globalThis, "fetch")
			.mockResolvedValueOnce(new Response("err", { status: 502 }))
			.mockImplementation(async () => completion());
		const guidedBody = {
			stream: false,
			messages: [
				{ role: "system", content: "You are executing H1 Guided First Run to build and run the user's first working test plan quickly." },
				{ role: "user", content: "Guided first run" },
			],
		};
		const address = "198.51.100.88";
		const ctx = createExecutionContext();
		const limitedEnv = { ...env, STARTER_IP_MESSAGES: "3" };
		const failed = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": address },
			body: JSON.stringify(guidedBody),
		}), limitedEnv, ctx, UUID_RE);
		expect(failed.status).toBe(502);
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_messages").first()).toEqual({ n: 0 });

		for (let i = 0; i < 2; i++) {
			expect((await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
				method: "POST", headers: { Authorization: `Bearer ${crypto.randomUUID()}`, "CF-Connecting-IP": address },
				body: JSON.stringify(guidedBody),
			}), limitedEnv, ctx, UUID_RE)).status).toBe(200);
		}
		expect((await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", headers: { Authorization: `Bearer ${crypto.randomUUID()}`, "CF-Connecting-IP": address },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
		}), limitedEnv, ctx, UUID_RE)).status).toBe(200);

		const ipBlocked = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST", headers: { Authorization: `Bearer ${crypto.randomUUID()}`, "CF-Connecting-IP": address },
			body: JSON.stringify(guidedBody),
		}), limitedEnv, ctx, UUID_RE);
		await waitOnExecutionContext(ctx);
		expect(ipBlocked.status).toBe(402);
		expect(await ipBlocked.json()).toMatchObject({ error: { code: "starter_quota_exhausted", reason: "ip" } });
		expect(fetch).toHaveBeenCalledTimes(4);
	});
	it("records bounded monthly 402 aggregates in starterStats and prunes rows older than 12 months", async () => {
		vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		const ctx = createExecutionContext();
		const customEnv = { ...env, STARTER_FREE_MESSAGES: "1", STARTER_GUIDED_MESSAGES: "1", STARTER_IP_MESSAGES: "2" };
		const call = (id: string, address: string, headers: Record<string, string> = {}) =>
			handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
				method: "POST", headers: { Authorization: `Bearer ${id}`, "CF-Connecting-IP": address, ...headers },
				body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
			}), customEnv, ctx, UUID_RE);

		await env.DB.prepare("INSERT INTO starter_rejections(month, reason, count) VALUES ('2024-01', 'ip', 99)").run();

		const u1 = crypto.randomUUID();
		const u2 = crypto.randomUUID();
		const u3 = crypto.randomUUID();
		const u4 = crypto.randomUUID();
		expect((await call(u1, "198.51.100.1")).status).toBe(200);
		expect((await call(u1, "198.51.100.1")).status).toBe(402);
		expect((await call(u2, "198.51.100.1", { "X-Starter-Purpose": "guided_first_run" })).status).toBe(200);
		expect((await call(u2, "198.51.100.1", { "X-Starter-Purpose": "guided_first_run" })).status).toBe(402);
		expect((await call(u3, "198.51.100.1")).status).toBe(402);
		expect((await call(u4, "198.51.100.1")).status).toBe(402);
		await waitOnExecutionContext(ctx);

		const summary = await starterStats(customEnv);
		expect(summary.rejections).toEqual({
			total: 4,
			install: 1,
			ip: 2,
			guided: 1,
		});
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_rejections").first()).toEqual({ n: 3 });
		expect(await env.DB.prepare("SELECT COUNT(*) AS n FROM starter_rejections WHERE month = '2024-01'").first()).toEqual({ n: 0 });
	});
	it("captures the blocking quota reason atomically even if another request refunds concurrently", async () => {
		vi.spyOn(globalThis, "fetch").mockImplementation(async () => completion());
		const address = "198.51.100.99";
		const limitedEnv = { ...env, STARTER_FREE_MESSAGES: "25", STARTER_IP_MESSAGES: "2" };
		for (let i = 0; i < 2; i++) {
			const ctx = createExecutionContext();
			const res = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
				method: "POST",
				headers: { Authorization: `Bearer ${crypto.randomUUID()}`, "CF-Connecting-IP": address },
				body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
			}), limitedEnv, ctx, UUID_RE);
			await waitOnExecutionContext(ctx);
			expect(res.status).toBe(200);
		}

		let cleared = false;
		const db = new Proxy(env.DB, {
			get(target, key) {
				if (key === "prepare") return target.prepare.bind(target);
				if (key === "batch") {
					return async (statements: D1PreparedStatement[]) => {
						const results = await target.batch(statements);
						if (!cleared && results.length === 2 && results[1]?.meta?.changes === 0) {
							cleared = true;
							await target.prepare("DELETE FROM starter_messages").run();
						}
						return results;
					};
				}
				const val = Reflect.get(target, key);
				return typeof val === "function" ? val.bind(target) : val;
			},
		});

		const ctx = createExecutionContext();
		const blocked = await handleStarter(new Request("https://example.com/v1/starter/chat/completions", {
			method: "POST",
			headers: { Authorization: `Bearer ${UUID}`, "CF-Connecting-IP": address },
			body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }),
		}), { ...limitedEnv, DB: db }, ctx, UUID_RE);
		await waitOnExecutionContext(ctx);

		expect(cleared).toBe(true);
		expect(blocked.status).toBe(402);
		expect(await blocked.json()).toMatchObject({ error: { code: "starter_quota_exhausted", reason: "ip" } });
		expect((await starterStats(limitedEnv)).rejections).toEqual({
			total: 1,
			install: 0,
			ip: 1,
			guided: 0,
		});
	});
});
