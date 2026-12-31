import { env, SELF } from "cloudflare:test";
import { describe, it, expect, beforeEach } from "vitest";
import { compareVersions, filterWelcomeCards, type WelcomeCard } from "../src/welcome";

const UUID = "7a1b2c3d-4e5f-6a7b-8c9d-0e1f2a3b4c5d";
const TOKEN = "test-stats-token";

beforeEach(async () => {
	await env.DB.exec("DELETE FROM pings; DELETE FROM feature_counts;");
});

describe("GET /v1/welcome", () => {
	it.each(["4.0.5", "4.0.6", "4.0.7", "4.0.8", "4.0.9", "4.0.10", "4.1.0", "4.1.1", "4.2.0", "4.2.1", "4.2.2", "4.3.0-rc.1"])("offers the latest release to %s", async version => {
		const oldRes = await SELF.fetch(`https://example.com/v1/welcome?version=${version}`);
		expect(oldRes.status).toBe(200);
		expect(oldRes.headers.get("Cache-Control")).toContain("max-age=");

		const oldBody = await oldRes.json<{
			version: number; latestVersion?: string; releaseUrl?: string; cards: WelcomeCard[];
		}>();
		expect(oldBody.version).toBe(1);
		expect(oldBody.latestVersion).toBe("4.3.0");
		expect(oldBody.releaseUrl).toBe("https://jmeter.ai/products/feather-wand/changelog/");
		expect(oldBody.cards.map(c => c.id)).toEqual(["upgrade_4_3_0", "p95_bench", "feedback"]);
		expect(oldBody.cards[0].title).toContain(oldBody.latestVersion);
		expect(oldBody.cards[0].url).toBe("https://jmeter.ai/products/feather-wand/changelog/");
		expect(oldBody.cards[1].url).toBe("https://p95.qainsights.com/");
		expect(oldBody.cards[2].url).toBe("https://forms.gle/mtLxtx8Vi8re4R1o8");

	});

	it("omits the upgrade card for current, newer and unknown versions", async () => {
		for (const url of [
			"https://example.com/v1/welcome?version=4.3.0",
			"https://example.com/v1/welcome?version=4.4.0",
			"https://example.com/v1/welcome?version=unknown",
			"https://example.com/v1/welcome",
		]) {
			const res = await SELF.fetch(url);
			expect(res.status).toBe(200);
			const body = await res.json<{
				version: number; latestVersion?: string; releaseUrl?: string; cards: WelcomeCard[];
			}>();
			expect(body.latestVersion).toBe("4.3.0");
			expect(body.cards.map(c => c.id)).toEqual(["p95_bench", "feedback"]);
		}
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
		cards.push(
			{ ...cards[0], id: "too_old", maxVersion: "4.0.2" },
			{ ...cards[0], id: "bad_expiry", expiresAt: "not a timestamp" },
			{ ...cards[0], id: "date_only", expiresAt: "2030-01-01" },
			{ ...cards[0], id: "impossible_date", expiresAt: "2030-02-30T00:00:00Z" },
			{ ...cards[0], id: "empty_expiry", expiresAt: "" },
		);

		const filtered = filterWelcomeCards(cards, "4.0.3", new Date("2026-12-03T00:00:00Z"));
		expect(filtered.map(c => c.id)).toEqual(["active"]);
	});

	it("orders prereleases before the matching release when filtering minimum versions", () => {
		const card: WelcomeCard = {
			id: "release", icon: "docs", title: "Release", description: "Notes",
			cta: "Open", url: "https://jmeter.ai/", minVersion: "4.1.0",
		};
		expect(filterWelcomeCards([card], "4.1.0-rc1")).toEqual([]);
		expect(filterWelcomeCards([card], "4.1.0+build")).toEqual([card]);
		expect(compareVersions("4.1.0-rc.2", "4.1.0-rc.10")).toBeLessThan(0);
	});

	it("hides malformed bounds even when the client version is missing or unparseable", () => {
		const card: WelcomeCard = {
			id: "release", icon: "docs", title: "Release", description: "Notes",
			cta: "Open", url: "https://jmeter.ai/", minVersion: "4.1.0",
		};
		const candidates = [
			card,
			{ ...card, minVersion: "4.1.0-rc_1" },
			{ ...card, maxVersion: "4.1.0-rc..1" },
			{ ...card, minVersion: "" },
			{ ...card, maxVersion: "4.1.0-" },
		];
		for (const version of ["4.1.0", "unknown", null]) {
			expect(filterWelcomeCards(candidates, version)).toEqual([card]);
		}
	});

	it("compares large core and numeric prerelease identifiers exactly", () => {
		const lower = "9007199254740992";
		const upper = "9007199254740993";
		const huge = "9".repeat(310);
		const card: WelcomeCard = {
			id: "release", icon: "docs", title: "Release", description: "Notes",
			cta: "Open", url: "https://jmeter.ai/", minVersion: `4.1.${upper}`,
		};
		expect(filterWelcomeCards([card], `4.1.${lower}`)).toEqual([]);
		expect(filterWelcomeCards([card], `4.1.${upper}`)).toEqual([card]);
		expect(compareVersions(`4.1.0-rc.${upper}`, `4.1.0-rc.${lower}`)).toBeGreaterThan(0);
		expect(compareVersions(`4.1.${huge}`, `4.1.${huge}`)).toBe(0);
		expect(compareVersions("04.01.000", "4.1")).toBe(0);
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
					wcard_imp_release: 3,
					wcard_clk_release: 1,
				},
			}),
		});
		expect(ping.status).toBe(204);
		const clickOnly = await SELF.fetch("https://example.com/v1/ping", {
			method: "POST",
			headers: { "Content-Type": "application/json", "CF-Connecting-IP": "10.9.9.10" },
			body: JSON.stringify({
				installId: "11cae7f1-12be-46f0-b05d-e7829d42469e",
				event: "daily",
				pluginVersion: "4.0.3",
				features: { wcard_clk_release: 1 },
			}),
		});
		expect(clickOnly.status).toBe(204);

		const statsRes = await SELF.fetch("https://example.com/stats", {
			headers: { Authorization: `Bearer ${TOKEN}` },
		});
		expect(statsRes.status).toBe(200);
		const html = await statsRes.text();
		expect(html).toContain("Welcome cards (30d)");
		expect(html).toContain("<tr><td>p95_bench</td><td>4</td><td>1</td><td>25%</td><td>1</td></tr>");
		expect(html).toContain("<tr><td>release</td><td>3</td><td>2</td><td>67%</td><td>2</td></tr>");
		expect(html).toContain("<tr><td>feedback</td><td>2</td><td>0</td><td>0%</td><td>1</td></tr>");
	});
});
