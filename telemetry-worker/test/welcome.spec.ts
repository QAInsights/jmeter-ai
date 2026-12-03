import { env, SELF } from "cloudflare:test";
import { describe, it, expect, beforeEach } from "vitest";
import { filterWelcomeCards, type WelcomeCard } from "../src/welcome";

const UUID = "7a1b2c3d-4e5f-6a7b-8c9d-0e1f2a3b4c5d";
const TOKEN = "test-stats-token";

beforeEach(async () => {
	await env.DB.exec("DELETE FROM pings; DELETE FROM feature_counts;");
});

describe("GET /v1/welcome", () => {
	it("returns the default welcome cards with cache headers", async () => {
		const res = await SELF.fetch("https://example.com/v1/welcome?version=4.0.3");
		expect(res.status).toBe(200);
		expect(res.headers.get("Cache-Control")).toContain("max-age=");

		const body = await res.json<{ version: number; cards: WelcomeCard[] }>();
		expect(body.version).toBe(1);
		expect(body.cards.map(c => c.id)).toEqual(["p95_bench", "feedback"]);
		expect(body.cards[0].url).toBe("https://p95.qainsights.com/");
		expect(body.cards[1].url).toBe("https://forms.gle/mtLxtx8Vi8re4R1o8");
	});

	it("filters cards by minVersion, maxVersion, and expiresAt", () => {
		const cards: WelcomeCard[] = [
			{
				id: "active",
				icon: "benchmark",
				title: "Active",
				description: "Visible",
				cta: "Open",
				url: "https://jmeter.ai/",
				minVersion: "4.0.0",
				maxVersion: "4.9.9",
				expiresAt: "2030-01-01T00:00:00Z",
			},
			{
				id: "expired",
				icon: "feedback",
				title: "Expired",
				description: "Past",
				cta: "Open",
				url: "https://jmeter.ai/",
				expiresAt: "2020-01-01T00:00:00Z",
			},
			{
				id: "too_new",
				icon: "feedback",
				title: "Future",
				description: "Needs 5.0",
				cta: "Open",
				url: "https://jmeter.ai/",
				minVersion: "5.0.0",
			},
		];

		const filtered = filterWelcomeCards(cards, "4.0.3", new Date("2026-12-03T00:00:00Z"));
		expect(filtered.map(c => c.id)).toEqual(["active"]);
	});
});

describe("welcome card telemetry stats", () => {
	it("renders welcome card impressions, clicks, and CTR on /stats", async () => {
		const ping = await SELF.fetch("https://example.com/v1/ping", {
			method: "POST",
			headers: {
				"Content-Type": "application/json",
				"CF-Connecting-IP": "10.9.9.9",
			},
			body: JSON.stringify({
				installId: UUID,
				event: "daily",
				pluginVersion: "4.0.3",
				features: {
					wcard_imp_p95_bench: 4,
					wcard_clk_p95_bench: 1,
					wcard_imp_feedback: 2,
				},
			}),
		});
		expect(ping.status).toBe(204);

		const statsRes = await SELF.fetch("https://example.com/stats", {
			headers: { Authorization: `Bearer ${TOKEN}` },
		});
		expect(statsRes.status).toBe(200);
		const html = await statsRes.text();
		expect(html).toContain("Welcome cards (30d)");
		expect(html).toContain("p95_bench");
		expect(html).toContain("25%");
		expect(html).toContain("feedback");
	});
});
