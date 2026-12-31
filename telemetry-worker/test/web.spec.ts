import { env, SELF } from "cloudflare:test";
import { describe, it, expect, beforeEach, afterEach, vi } from "vitest";

function postWeb(body: unknown, headers: Record<string, string | undefined> = {}) {
	const merged: Record<string, string> = {
		"Content-Type": "text/plain",
		"Origin": "https://jmeter.ai",
		"CF-Connecting-IP": `10.${Math.floor(Math.random() * 255)}.${Math.floor(Math.random() * 255)}.${Math.floor(Math.random() * 255)}`,
	};
	for (const [key, value] of Object.entries(headers)) {
		if (value === undefined) delete merged[key];
		else merged[key] = value;
	}
	return SELF.fetch("https://example.com/v1/web", {
		method: "POST",
		headers: merged,
		body: typeof body === "string" ? body : JSON.stringify(body),
	});
}

beforeEach(async () => {
	env.POSTHOG_KEY = "";
	await env.DB.exec("DELETE FROM web_events;");
});

afterEach(() => {
	vi.restoreAllMocks();
});

describe("POST /v1/web", () => {
	it("returns 204 with CORS headers and increments aggregate counters", async () => {
		const res1 = await postWeb({
			event: "install_command_copy",
			target: "one_command_unix",
			location: "quickstart",
			path: "/quickstart/?ref=nav#one-command",
		});
		expect(res1.status).toBe(204);
		expect(res1.headers.get("Access-Control-Allow-Origin")).toBe("https://jmeter.ai");

		const res2 = await postWeb({
			event: "install_command_copy",
			target: "one_command_unix",
			location: "quickstart",
			path: "/quickstart/",
		});
		expect(res2.status).toBe(204);

		const row = await env.DB.prepare(
			"SELECT event, target, location, path, count FROM web_events"
		).first<{ event: string; target: string; location: string; path: string; count: number }>();
		expect(row).toEqual({
			event: "install_command_copy",
			target: "one_command_unix",
			location: "quickstart",
			path: "/quickstart/",
			count: 2,
		});
	});

	it("handles OPTIONS preflight for allowed origins and rejects missing or disallowed origins", async () => {
		const ok = await SELF.fetch("https://example.com/v1/web", {
			method: "OPTIONS",
			headers: { Origin: "https://jmeter.ai" },
		});
		expect(ok.status).toBe(204);
		expect(ok.headers.get("Access-Control-Allow-Origin")).toBe("https://jmeter.ai");

		const missingPreflight = await SELF.fetch("https://example.com/v1/web", {
			method: "OPTIONS",
		});
		expect(missingPreflight.status).toBe(403);

		const blockedPreflight = await SELF.fetch("https://example.com/v1/web", {
			method: "OPTIONS",
			headers: { Origin: "https://evil.example" },
		});
		expect(blockedPreflight.status).toBe(403);

		const missingOriginPost = await postWeb(
			{ event: "skill_install_copy", target: "perf-skills" },
			{ Origin: undefined }
		);
		expect(missingOriginPost.status).toBe(403);

		const blockedPost = await postWeb(
			{ event: "skill_install_copy", target: "perf-skills" },
			{ Origin: "https://evil.example" }
		);
		expect(blockedPost.status).toBe(403);
	});

	it("enforces bounded body reads even without Content-Length", async () => {
		const oversizedStream = new ReadableStream({
			start(controller) {
				controller.enqueue(new TextEncoder().encode(`{"event":"skill_click","target":"${"a".repeat(3000)}"}`));
				controller.close();
			},
		});
		const res = await SELF.fetch("https://example.com/v1/web", {
			method: "POST",
			headers: {
				"Content-Type": "text/plain",
				"Origin": "https://jmeter.ai",
				"CF-Connecting-IP": "10.9.9.9",
			},
			body: oversizedStream,
		});
		expect(res.status).toBe(413);
	});

	it("validates event allowlist, fields, and path", async () => {
		expect((await postWeb("not-json")).status).toBe(400);
		expect((await postWeb({ event: "Invalid-Event!" })).status).toBe(400);
		expect((await postWeb({ event: "arbitrary_unknown_event" })).status).toBe(400);
		expect((await postWeb({ event: "skill_click", path: "https://evil.com" })).status).toBe(400);
		expect((await postWeb({ event: "skill_click", target: "a".repeat(65) })).status).toBe(400);
	});

	it("forwards anonymous web events to PostHog when POSTHOG_KEY is set", async () => {
		env.POSTHOG_KEY = "test-posthog-key";
		const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(null, { status: 200 }));

		const res = await postWeb({
			event: "skill_install_copy",
			target: "perf-skills:npx_skills",
			location: "product_page",
			path: "/products/perf-skills/",
		});
		expect(res.status).toBe(204);

		await vi.waitFor(() => expect(fetchSpy).toHaveBeenCalledOnce());
		const [, init] = fetchSpy.mock.calls[0];
		const payload = JSON.parse(String(init?.body)) as { batch: Array<{ event: string; distinct_id: string; properties: Record<string, unknown> }> };
		expect(payload.batch[0].event).toBe("web_skill_install_copy");
		expect(payload.batch[0].distinct_id).toBe("jmeter-ai-site");
		expect(payload.batch[0].properties).toMatchObject({
			$geoip_disable: true,
			$process_person_profile: false,
			site_event: "skill_install_copy",
			target: "perf-skills:npx_skills",
			location: "product_page",
			path: "/products/perf-skills/",
		});
	});

	it("exposes website telemetry in /v1/stats and /stats HTML", async () => {
		env.STATS_TOKEN = "secret-token";
		await postWeb({ event: "skill_install_copy", target: "perf-skills", location: "product_page", path: "/products/perf-skills/" });
		await postWeb({ event: "install_command_copy", target: "one_command_unix", location: "hero", path: "/" });

		const jsonRes = await SELF.fetch("https://example.com/v1/stats", {
			headers: { Authorization: "Bearer secret-token" },
		});
		expect(jsonRes.status).toBe(200);
		const data = await jsonRes.json() as { web: { total: number; byEvent: Array<{ event: string; total: number }> } };
		expect(data.web.total).toBe(2);
		expect(data.web.byEvent).toEqual([
			{ event: "install_command_copy", total: 1 },
			{ event: "skill_install_copy", total: 1 },
		]);

		const htmlRes = await SELF.fetch("https://example.com/stats?token=secret-token");
		expect(htmlRes.status).toBe(200);
		const html = await htmlRes.text();
		expect(html).toContain('id="website"');
		expect(html).toContain("skill_install_copy");
		expect(html).toContain("perf-skills");
	});
});
