import { env, SELF } from "cloudflare:test";
import { describe, it, expect, beforeEach } from "vitest";

const TOKEN = "test-stats-token";

function day(offset: number): string {
	return new Date(Date.now() - offset * 86400_000).toISOString().slice(0, 10);
}

async function insertPing(
	installId: string,
	dayStr: string,
	fields: { plugin_version?: string; jmeter_version?: string; os?: string; provider?: string; country?: string; ts?: number } = {}
) {
	await env.DB.prepare(
		`INSERT OR IGNORE INTO pings
		 (install_id, day, ts, event, plugin_version, jmeter_version, java_version, os, arch, provider, agent_enabled, first_run, country)
		 VALUES (?, ?, ?, 'daily', ?, '5.6.3', '17', ?, 'aarch64', ?, 1, 0, ?)`
	).bind(
		installId, dayStr,
		fields.ts ?? Date.now(),
		fields.plugin_version ?? "3.8.5",
		fields.os ?? "Mac OS X",
		fields.provider ?? "anthropic",
		fields.country ?? "US"
	).run();
}

function stats(path: string, token?: string) {
	const headers: Record<string, string> = {};
	if (token) headers.Authorization = `Bearer ${token}`;
	return SELF.fetch(`https://example.com${path}`, { headers });
}

beforeEach(async () => {
	await env.DB.exec("DELETE FROM pings; DELETE FROM feature_counts; DELETE FROM starter_messages; DELETE FROM starter_usage; DELETE FROM starter_rejections;");
});

describe("stats auth", () => {
	it("401 without a token", async () => {
		expect((await stats("/v1/stats")).status).toBe(401);
	});

	it("401 with a wrong token", async () => {
		expect((await stats("/v1/stats", "wrong")).status).toBe(401);
	});

	it("accepts the token via ?token=", async () => {
		expect((await stats(`/v1/stats?token=${TOKEN}`)).status).toBe(200);
	});

	it("accepts a Bearer header", async () => {
		expect((await stats("/v1/stats", TOKEN)).status).toBe(200);
	});

	it("/stats returns HTML with a token", async () => {
		const res = await stats(`/stats?token=${TOKEN}`);
		expect(res.status).toBe(200);
		expect(res.headers.get("Content-Type")).toContain("text/html");
		expect(await res.text()).toContain("Feather Wand telemetry");
	});
});

describe("stats numbers", () => {
	it("computes dau, wau, mau, totals, breakdowns, new installs and features", async () => {
		// a: active today. b: active 5 days ago (wau but not dau). c: 20 days ago (mau but not wau). d: 60 days ago (total only).
		await insertPing("a", day(0));
		await insertPing("b", day(5));
		await insertPing("c", day(20));
		await insertPing("d", day(60));
		// a also pinged yesterday, then upgraded and pinged today (latest ping wins).
		await insertPing("a", day(1), { plugin_version: "3.8.4", ts: Date.now() - 86400_000 });
		// a has an even older install day.
		await insertPing("d", day(50));

		await env.DB.prepare(
			"INSERT INTO feature_counts (install_id, day, feature, count) VALUES ('a', ?, 'chat_message', 10), ('a', ?, 'chat_message', 5), ('b', ?, 'agent_run', 2), ('b', ?, 'old_feature', 7)"
		).bind(day(0), day(1), day(5), day(60)).run();

		const res = await stats(`/v1/stats?token=${TOKEN}`);
		expect(res.status).toBe(200);
		const s = await res.json() as any;

		expect(s.dau).toBe(1);
		expect(s.wau).toBe(2);
		expect(s.mau).toBe(3);
		expect(s.totalInstalls).toBe(4);

		expect(s.dailyActive).toEqual([
			{ day: day(20), installs: 1 },
			{ day: day(5), installs: 1 },
			{ day: day(1), installs: 1 },
			{ day: day(0), installs: 1 },
		]);

		// d first installed 60 days ago; a, b, c's first days are their only/earliest pings.
		expect(s.newInstalls).toEqual([
			{ day: day(20), installs: 1 },
			{ day: day(5), installs: 1 },
			{ day: day(1), installs: 1 },
		]);

		// Latest-ping breakdown: a is counted under 3.8.5, not 3.8.4.
		expect(s.breakdowns.pluginVersion).toEqual([
			{ value: "3.8.5", installs: 3 },
		]);
		expect(s.breakdowns.os).toEqual([{ value: "Mac OS X", installs: 3 }]);
		expect(s.breakdowns.provider).toEqual([{ value: "anthropic", installs: 3 }]);
		expect(s.breakdowns.country).toEqual([{ value: "US", installs: 3 }]);

		// Features: last 30 days only (old_feature on day(60) excluded).
		expect(s.features).toEqual([
			{ feature: "chat_message", total: 15, installs: 1 },
			{ feature: "agent_run", total: 2, installs: 1 },
		]);
	});
});

describe("extended stats", () => {
	it("computes retention, version adoption and new breakdowns", async () => {
		// x: first seen 10 days ago, back 2 days ago. y: first seen 3 days ago only. z: new today.
		await insertPing("x", day(10), { ts: Date.now() - 10 * 86400_000 });
		await insertPing("x", day(2), { plugin_version: "3.8.8", ts: Date.now() - 2 * 86400_000 });
		await insertPing("y", day(3));
		await insertPing("z", day(0));
		await env.DB.prepare(
			"UPDATE pings SET judgment_provider = 'openrouter', model = 'gpt-4o-mini' WHERE install_id = 'x' AND day = ?"
		).bind(day(2)).run();

		const s = await (await stats(`/v1/stats?token=${TOKEN}`)).json() as any;

		expect(s.retention).toEqual([
			{ days: 1, cohort: 2, retained: 1 },
			{ days: 7, cohort: 1, retained: 1 },
			{ days: 30, cohort: 0, retained: 0 },
		]);
		expect(s.versionAdoption).toEqual([
			{ day: day(10), version: "3.8.5", installs: 1 },
			{ day: day(3), version: "3.8.5", installs: 1 },
			{ day: day(2), version: "3.8.8", installs: 1 },
			{ day: day(0), version: "3.8.5", installs: 1 },
		]);
		expect(s.breakdowns.javaVersion).toEqual([{ value: "17", installs: 3 }]);
		expect(s.breakdowns.arch).toEqual([{ value: "aarch64", installs: 3 }]);
		expect(s.breakdowns.agentEnabled).toEqual([{ value: 1, installs: 3 }]);
		expect(s.breakdowns.judgmentProvider).toContainEqual({ value: "openrouter", installs: 1 });
		expect(s.breakdowns.model).toContainEqual({ value: "gpt-4o-mini", installs: 1 });
	});

	it("sums plugin-reported token usage in the 30 day window", async () => {
		await insertPing("a", day(0));
		await insertPing("b", day(5));
		await insertPing("c", day(0));
		await insertPing("old", day(40));
		await insertPing("none", day(1));
		await env.DB.prepare("UPDATE pings SET input_tokens = 1000, output_tokens = 200 WHERE install_id = 'a'").run();
		await env.DB.prepare("UPDATE pings SET input_tokens = 500, output_tokens = 100 WHERE install_id = 'b'").run();
		await env.DB.prepare("UPDATE pings SET input_tokens = 300, output_tokens = 50 WHERE install_id = 'c'").run();
		await env.DB.prepare("UPDATE pings SET input_tokens = 9000, output_tokens = 900 WHERE install_id = 'old'").run();

		const s = await (await stats(`/v1/stats?token=${TOKEN}`)).json() as any;

		expect(s.tokenUsage).toEqual({ inputTokens: 1800, outputTokens: 350, totalTokens: 2150, installs: 3 });
		expect(s.tokenDaily).toEqual([
			{ day: day(5), inputTokens: 500, outputTokens: 100, totalTokens: 600 },
			{ day: day(0), inputTokens: 1300, outputTokens: 250, totalTokens: 1550 },
		]);
		const html = await (await stats(`/stats?token=${TOKEN}`)).text();
		expect(html).toContain("Token usage trend (30d)");
		expect(html).toContain("Total, input and output tokens per day");
		expect(html).toContain("Total tokens</span>");
		expect(html).toContain("Input tokens</span>");
		expect(html).toContain("Output tokens</span>");
		expect(html).toContain('class="line s0"');
		expect(html).toContain('class="line s1"');
		expect(html).toContain('class="line s2"');
		expect(html).toContain('pointer-events="none"');
		expect(html.indexOf('class="line-hit"')).toBeLessThan(html.indexOf('class="line s0"'));
		expect(html).toContain(`<td>${day(0)}</td><td>1,300</td><td>250</td><td>1,550</td>`);
		expect(html).toContain("Token usage reported by plugins (30d)");
		expect(html).toContain("<td>Input tokens</td><td>1,800</td>");
		expect(html).toContain("<td>Output tokens</td><td>350</td>");
		expect(html).toContain("<td>Total tokens</td><td>2,150</td>");
		expect(html).toContain("<td>Installs reporting usage</td><td>3</td>");
	});

	it("adds an Other column to the adoption table beyond the six most common versions", async () => {
		const versions = ["3.8.1", "3.8.2", "3.8.3", "3.8.4", "3.8.5", "3.8.6", "3.8.7"];
		for (const [i, v] of versions.entries()) await insertPing(`v${i}`, day(0), { plugin_version: v });

		const html = await (await stats(`/stats?token=${TOKEN}`)).text();

		expect(html).toContain("<th>Other</th>");
		expect(html).toContain(`<td>${day(0)}</td>${"<td>1</td>".repeat(7)}</tr>`);
	});

	it("groups errors, outcomes, tools and routing on the HTML page", async () => {
		await insertPing("a", day(0));
		await env.DB.prepare(
			`INSERT INTO feature_counts (install_id, day, feature, count) VALUES
			 ('a', ?1, 'err_openai_not_found', 3), ('a', ?1, 'outcome_completed', 4),
			 ('a', ?1, 'tool_add_element', 6), ('a', ?1, 'toolfail_add_element', 3),
			 ('a', ?1, 'tool_abcdefghijklmnopqrstuvwxyzabcdefghi', 4),
			 ('a', ?1, 'toolfail_abcdefghijklmnopqrstuvwxyzabcde', 1), ('a', ?1, 'toolfail__unknown', 2),
			 ('a', ?1, 'route_focused', 2), ('a', ?1, 'chat_message', 9)`
		).bind(day(0)).run();

		const html = await (await stats(`/stats?token=${TOKEN}`)).text();

		for (const heading of ["Retention (all time)", "Plugin version adoption", "Java versions",
			"CPU architecture", "Agent Mode", "Models", "Decisions backend", "Agent outcomes",
			"Agent tool calls", "Agent tool failures", "Smart routing and triage", "Provider errors"]) {
			expect(html).toContain(heading);
		}
		expect(html).toContain("<td>openai</td><td>not_found</td><td>3</td>");
		expect(html).toContain("<td>add_element</td><td>6</td><td>1</td><td>6.0</td>");
		expect(html).toContain("<td>add_element</td><td>3</td><td>1</td><td>50%</td>");
		expect(html).toContain("<td>abcdefghijklmnopqrstuvwxyzabcde</td><td>1</td><td>1</td><td>25%</td>");
		expect(html).toContain("<td>(unknown tool)</td><td>2</td><td>1</td><td>-</td>");
		expect(html).not.toContain("<td>toolfail_add_element</td>");
		expect(html).toContain("<td>completed</td><td>4</td>");
		expect(html).toContain("<td>route_focused</td><td>2</td>");
		expect(html).toContain("<td>chat_message</td><td>9</td>");
	});

	it("groups provider, setup, Decisions and picker counters outside generic feature usage", async () => {
		await insertPing("a", day(0));
		await insertPing("b", day(0));
		await env.DB.prepare(
			`INSERT INTO feature_counts (install_id, day, feature, count) VALUES
			 ('a', ?1, 'msg_claudecode', 3), ('a', ?1, 'agentrun_openrouter', 2),
			 ('a', ?1, 'agent_steps_1_5', 2), ('a', ?1, 'setup_open', 1),
			 ('a', ?1, 'setup_test_openai_auth_rejected', 1), ('b', ?1, 'setup_save_openai', 1),
			 ('b', ?1, 'welcome_no_provider', 2), ('a', ?1, 'decide_ok_openai', 3),
			 ('b', ?1, 'decide_fail_openrouter_timeout', 1), ('a', ?1, 'decide_slow_typesafe', 1),
			 ('a', ?1, 'picker_open', 4), ('b', ?1, 'picker_search', 2),
			 ('a', ?1, 'fix_fixed', 2), ('b', ?1, 'fix_guard_rollback', 1),
			 ('a', ?1, 'fix_soft_failure', 1), ('a', ?1, 'fix_assertions_added', 1),
			 ('a', ?1, 'fix_concurrency_fixed', 2), ('b', ?1, 'fix_concurrency_warn', 1),
			 ('a', ?1, 'load_applied', 2), ('b', ?1, 'load_target_users', 1),
			 ('a', ?1, 'load_distributed', 1), ('a', ?1, 'load_target_messages', 2),
			 ('b', ?1, 'load_hosts_set', 1), ('a', ?1, 'load_jdbc_warned', 1),
			 ('b', ?1, 'load_generators_short', 1), ('a', ?1, 'load_ai_used', 2),
			 ('b', ?1, 'load_ai_failed', 1), ('a', ?1, 'load_spec_set', 1),
			 ('b', ?1, 'load_measured_set', 1), ('a', ?1, 'load_hosts_from_props', 1),
			 ('a', ?1, 'load_toolbar_open', 3),
			 ('a', ?1, 'load_shape_endurance', 1), ('a', ?1, 'load_shape_step', 2),
			 ('a', ?1, 'load_shape_spike', 1), ('a', ?1, 'load_shape_stress', 1),
			 ('a', ?1, 'load_shape_custom', 1), ('a', ?1, 'load_open_model_applied', 5),
			 ('a', ?1, 'chat_message', 1)`
		).bind(day(0)).run();

		const html = await (await stats(`/stats?token=${TOKEN}`)).text();

		for (const heading of [
			"Chat messages by provider (30d)", "Agent runs by provider (30d)", "Agent run size (30d)",
			"Provider setup funnel (30d)", "Decisions calls (30d)", "Model picker (30d)",
			"Make it pass (30d)",
			"Workload Designer (30d)",
			"JSR223 Refactor provider setting (30d)",
		]) {
			expect(html).toContain(heading);
		}
		expect(html).toContain("not the chat provider");
		expect(html).toContain("<td>claudecode</td><td>3</td><td>1</td><td>3.0</td>");
		expect(html).toContain("<td>openrouter</td><td>2</td><td>1</td><td>2.0</td>");
		expect(html).toContain("<td>test</td><td>openai</td><td>auth_rejected</td><td>1</td><td>1</td>");
		expect(html).toContain("<td>openrouter</td><td>fail</td><td>timeout</td><td>1</td><td>1</td>");
		expect(html).toContain("<td>openai</td><td>ok</td><td></td><td>3</td><td>1</td>");
		expect(html).toContain("<td>open</td><td></td><td></td><td>1</td><td>1</td>");
		expect(html).toContain("<td>open</td><td>4</td><td>1</td><td>4.0</td>");
		expect(html).toContain("<td>fixed</td><td>2</td><td>1</td><td>2.0</td>");
		expect(html).toContain("<td>soft_failure</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>assertions_added</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>concurrency_fixed</td><td>2</td><td>1</td><td>2.0</td>");
		expect(html).toContain("<td>concurrency_warn</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>applied</td><td>2</td><td>1</td><td>2.0</td>");
		expect(html).toContain("<td>target_users</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>distributed</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>target_messages</td><td>2</td><td>1</td><td>2.0</td>");
		expect(html).toContain("<td>hosts_set</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>jdbc_warned</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>generators_short</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>ai_used</td><td>2</td><td>1</td><td>2.0</td>");
		expect(html).toContain("<td>ai_failed</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>spec_set</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>measured_set</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>hosts_from_props</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>toolbar_open</td><td>3</td><td>1</td><td>3.0</td>");
		expect(html).toContain("<td>shape_endurance</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>shape_step</td><td>2</td><td>1</td><td>2.0</td>");
		expect(html).toContain("<td>shape_spike</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>shape_stress</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>shape_custom</td><td>1</td><td>1</td><td>1.0</td>");
		expect(html).toContain("<td>open_model_applied</td><td>5</td><td>1</td><td>5.0</td>");

		const usageStart = html.indexOf("<h2>Feature usage (30d)</h2>");
		const usageEnd = html.indexOf("<h2>Chat messages by provider (30d)</h2>");
		const genericUsage = html.slice(usageStart, usageEnd);
		expect(genericUsage).toContain("<td>chat_message</td>");
		for (const key of [
			"msg_claudecode", "agentrun_openrouter", "agent_steps_1_5", "setup_open",
			"setup_test_openai_auth_rejected", "setup_save_openai", "welcome_no_provider",
			"decide_ok_openai", "decide_fail_openrouter_timeout", "decide_slow_typesafe",
			"picker_open", "picker_search",
			"fix_fixed", "fix_guard_rollback",
			"load_applied", "load_target_users", "load_distributed", "load_target_messages",
			"load_hosts_set", "load_jdbc_warned", "load_generators_short",
			"load_ai_used", "load_ai_failed", "load_spec_set", "load_measured_set",
			"load_hosts_from_props", "load_toolbar_open", "load_shape_endurance", "load_shape_step",
			"load_shape_spike", "load_shape_stress", "load_shape_custom", "load_open_model_applied",
		]) {
			expect(genericUsage).not.toContain(`<td>${key}</td>`);
		}
	});
});

describe("test-run filtering, growth and engagement", () => {
	it("hides installs that reported test-only tools from every number", async () => {
		await insertPing("real", day(0), { os: "Windows 11", country: "IN" });
		await insertPing("ci", day(0), { os: "Linux", country: "US" });
		await insertPing("ci", day(1), { os: "Linux", country: "US" });
		await env.DB.prepare(
			`INSERT INTO feature_counts (install_id, day, feature, count) VALUES
			 ('real', ?1, 'chat_message', 4), ('ci', ?2, 'tool_boom', 1), ('ci', ?2, 'chat_message', 50),
			 ('ci', ?1, 'tool_add_element', 2)`
		).bind(day(0), day(1)).run();

		const s = await (await stats(`/v1/stats?token=${TOKEN}`)).json() as any;

		expect([s.dau, s.wau, s.mau, s.totalInstalls, s.testInstalls]).toEqual([1, 1, 1, 1, 1]);
		expect(s.dailyActive).toEqual([{ day: day(0), installs: 1 }]);
		expect(s.newInstalls).toEqual([{ day: day(0), installs: 1 }]);
		expect(s.breakdowns.os).toEqual([{ value: "Windows 11", installs: 1 }]);
		expect(s.breakdowns.country).toEqual([{ value: "IN", installs: 1 }]);
		expect(s.features).toEqual([{ feature: "chat_message", total: 4, installs: 1 }]);
		expect(s.retention[0]).toEqual({ days: 1, cohort: 0, retained: 0 });
		expect(s.versionAdoption).toEqual([{ day: day(0), version: "3.8.5", installs: 1 }]);
	});

	it("compares the last 7 days with the 7 before and reports messages per active install", async () => {
		// old: first seen 10 days ago, active again today. a, b: new this week. gone: only 12 days ago.
		await insertPing("old", day(10));
		await insertPing("old", day(0));
		await insertPing("gone", day(12));
		await insertPing("a", day(3));
		await insertPing("b", day(0));
		await env.DB.prepare(
			`INSERT INTO feature_counts (install_id, day, feature, count) VALUES
			 ('a', ?1, 'chat_message', 6), ('a', ?1, 'agent_run', 2), ('b', ?2, 'chat_message', 4),
			 ('b', ?2, 'panel_open', 9)`
		).bind(day(3), day(0)).run();

		const s = await (await stats(`/v1/stats?token=${TOKEN}`)).json() as any;

		expect(s.growth).toEqual({ newThisWeek: 2, newPrevWeek: 2, wau: 3, wauPrev: 2 });
		expect(s.engagement).toEqual({ messages: 12, messagingInstalls: 2, activeInstalls: 4 });

		const html = await (await stats(`/stats?token=${TOKEN}`)).text();
		expect(html).toContain("Excludes 0 installs that were the plugin's own test runs");
		expect(html).toContain("<td>New installs</td><td>2</td><td>2</td><td>0%</td>");
		expect(html).toContain("<td>Active installs (WAU)</td><td>3</td><td>2</td><td>+50%</td>");
		expect(html).toContain("<td>Installs that sent a message</td><td>2 of 4 (50%)</td>");
		expect(html).toContain("<td>Messages per active install</td><td>3.0</td>");
		expect(html).toContain("<td>Messages per messaging install</td><td>6.0</td>");
	});

	it("tracks engaged activity and engaged retention separately from passive JMeter startups", async () => {
		await insertPing("bootOnly", day(40), { plugin_version: "4.0.5" });
		await insertPing("bootOnly", day(0), { plugin_version: "4.0.5" });
		await insertPing("engaged30d", day(40), { plugin_version: "4.0.6" });
		await insertPing("engaged30d", day(5), { plugin_version: "4.0.6" });
		await insertPing("engagedShort", day(10), { plugin_version: "4.0.6" });
		await insertPing("engagedShort", day(8), { plugin_version: "4.0.6" });
		await insertPing("engagedMid", day(3), { plugin_version: "4.0.6" });
		await insertPing("engagedMid", day(1), { plugin_version: "4.0.6" });
		await insertPing("engagedToday", day(0), { plugin_version: "4.0.6" });
		await insertPing("testUser", day(0), { plugin_version: "4.0.6" });

		await env.DB.prepare(
			`INSERT INTO feature_counts (install_id, day, feature, count) VALUES
			 ('bootOnly', ?1, 'mcp_server_start', 1),
			 ('bootOnly', ?2, 'wcard_imp_p95_bench', 3),
			 ('bootOnly', ?2, 'welcome_no_provider', 1),
			 ('bootOnly', ?2, 'setup_auto_open', 1),
			 ('bootOnly', ?2, 'first_run_shown', 1),
			 ('bootOnly', ?2, 'toolfail_add_element', 2),
			 ('bootOnly', ?2, 'mcp_server_start', 1),
			 ('engaged30d', ?1, 'panel_open', 1),
			 ('engaged30d', ?3, 'cmd_load', 2),
			 ('engagedShort', ?4, 'panel_open', 1),
			 ('engagedShort', ?5, 'cmd_load', 2),
			 ('engagedMid', ?6, 'picker_open', 1),
			 ('engagedMid', ?7, 'extract_opened', 1),
			 ('engagedToday', ?2, 'mcp_tool_call', 5),
			 ('testUser', ?2, 'tool_boom', 1),
			 ('testUser', ?2, 'chat_message', 10)`
		).bind(day(40), day(0), day(5), day(10), day(8), day(3), day(1)).run();

		const s = await (await stats(`/v1/stats?token=${TOKEN}`)).json() as any;

		expect(s.dau).toBe(2);
		expect(s.mau).toBe(5);
		expect(s.engaged.dau).toBe(1);
		expect(s.engaged.wau).toBe(3);
		expect(s.engaged.wauPrev).toBe(1);
		expect(s.engaged.mau).toBe(4);
		expect(s.engaged.retention[0]).toEqual({ days: 1, cohort: 3, retained: 3 });
		expect(s.engaged.retention[1]).toEqual({ days: 7, cohort: 2, retained: 1 });
		expect(s.engaged.retention[2]).toEqual({ days: 30, cohort: 1, retained: 1 });

		const html = await (await stats(`/stats?token=${TOKEN}`)).text();
		expect(html).toContain("Engaged WAU");
		expect(html).toContain("Engaged MAU");
		expect(html).toContain("Engaged retention (all time)");
		expect(html).toContain("80% of active installs");
	});

	it("counts manual MCP server start and share team click as engagement without counting boot-time start", async () => {
		await insertPing("bootAuto", day(0), { plugin_version: "4.0.7" });
		await insertPing("manualStart", day(0), { plugin_version: "4.0.7" });
		await insertPing("teamShare", day(0), { plugin_version: "4.0.7" });

		await env.DB.prepare(
			`INSERT INTO feature_counts (install_id, day, feature, count) VALUES
			 ('bootAuto', ?1, 'mcp_server_start', 1),
			 ('manualStart', ?1, 'mcp_server_start', 1),
			 ('manualStart', ?1, 'mcp_server_manual_start', 1),
			 ('teamShare', ?1, 'share_team_click', 1)`
		).bind(day(0)).run();

		const s = await (await stats(`/v1/stats?token=${TOKEN}`)).json() as any;

		expect(s.dau).toBe(3);
		expect(s.engaged.dau).toBe(2);
		expect(s.engaged.wau).toBe(2);
		expect(s.engaged.mau).toBe(2);
	});

	it("buckets 30d activation by plugin version cohort and renders starter monthly breakdown", async () => {
		const nowMs = Date.now();
		await insertPing("u1", day(5), { plugin_version: "4.0.5", ts: nowMs - 5 * 86400_000 });
		await insertPing("u1", day(0), { plugin_version: "4.0.6", ts: nowMs });
		await insertPing("u2", day(1), { plugin_version: "4.0.10" });
		await insertPing("u3", day(2), { plugin_version: "4.0.6" });
		await insertPing("u4", day(3), { plugin_version: "4.0.5" });
		await insertPing("u5", day(4), { plugin_version: "3.9.0" });
		await insertPing("u6", day(5), { plugin_version: "unknown" });

		await env.DB.prepare(
			`INSERT INTO feature_counts (install_id, day, feature, count) VALUES
			 ('u1', ?1, 'panel_open', 1), ('u1', ?2, 'chat_message', 3),
			 ('u2', ?3, 'agent_run', 2),
			 ('u3', ?4, 'wcard_imp_p95_bench', 2),
			 ('u4', ?5, 'load_toolbar_open', 1),
			 ('u5', ?6, 'welcome_no_provider', 1),
			 ('u6', ?1, 'tool_add_element', 4)`
		).bind(day(5), day(0), day(1), day(2), day(3), day(4)).run();

		const now = new Date();
		const month = now.toISOString().slice(0, 7);
		const prevMonth = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth() - 1, 1)).toISOString().slice(0, 7);
		await env.DB.prepare(
			`INSERT INTO starter_usage (month, install_id, upstream, input_tokens, output_tokens, cost_usd, attempt_id) VALUES
			 (?1, 'u1', 'primary', 1000, 500, 0.00014, 'att-1'),
			 (?2, 'u1', 'primary', 99999, 55555, 9.99, 'att-prev')`
		).bind(month, prevMonth).run();
		await env.DB.prepare(
			`INSERT INTO starter_rejections (month, reason, count) VALUES
			 (?1, 'install', 1), (?1, 'ip', 1), (?1, 'guided', 1), (?2, 'ip', 50)`
		).bind(month, prevMonth).run();

		const s = await (await stats(`/v1/stats?token=${TOKEN}`)).json() as any;

		expect(s.activationByCohort).toEqual([
			{ cohort: "4.0.6+", installs: 3, engagedInstalls: 2, messagingInstalls: 2, messages: 5 },
			{ cohort: "4.0.1–4.0.5", installs: 1, engagedInstalls: 1, messagingInstalls: 0, messages: 0 },
			{ cohort: "<= 4.0.0", installs: 1, engagedInstalls: 0, messagingInstalls: 0, messages: 0 },
			{ cohort: "Other / unknown", installs: 1, engagedInstalls: 1, messagingInstalls: 0, messages: 0 },
		]);
		expect(s.starter.inputTokens).toBe(1000);
		expect(s.starter.outputTokens).toBe(500);
		expect(s.starter.estimatedCostUsd).toBeCloseTo(0.00014, 10);
		expect(s.starter.rejections).toEqual({
			total: 3, install: 1, ip: 1, guided: 1,
		});

		const html = await (await stats(`/stats?token=${TOKEN}`)).text();
		expect(html).toContain("Activation by version cohort (30d)");
		expect(html).toContain("<td>4.0.6+</td><td>3</td><td>2 (67%)</td><td>2 (67%)</td><td>5</td>");
		expect(html).toContain("<td>4.0.1–4.0.5</td><td>1</td><td>1 (100%)</td><td>0 (0%)</td><td>0</td>");
		expect(html).toContain("<td>&lt;= 4.0.0</td><td>1</td><td>0 (0%)</td><td>0 (0%)</td><td>0</td>");
		expect(html).toContain("Feather Wand Free / Starter (current month)");
		expect(html).toContain("<td>Estimated spend</td><td>$0.0001</td>");
		expect(html).not.toContain("$9.9901");
		expect(html).toContain("<td>Quota rejections (402) total</td><td>3</td>");
		expect(html).toContain("<td>Shared IP cap rejections</td><td>1</td>");
		expect(html).toContain("<td>Guided cap rejections</td><td>1</td>");
	});
});
