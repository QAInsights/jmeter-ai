import { sendToPostHog, type PostHogEnv, type PostHogEvent } from "./posthog";

export interface WebEnv extends PostHogEnv {
	DB: D1Database;
	PING_LIMITER: RateLimit;
}

export interface WebEventInput {
	event: string;
	target: string;
	location: string;
	path: string;
}

export interface WebStatsSummary {
	total: number;
	byEvent: { event: string; total: number }[];
	byDetail: { event: string; target: string; location: string; total: number }[];
	daily: { day: string; total: number }[];
}

const MAX_WEB_BODY_BYTES = 2048;
const FIELD_RE = /^[a-zA-Z0-9_./:@ -]{0,64}$/;
const PATH_RE = /^\/[a-zA-Z0-9_./-]{0,127}$/;

const ALLOWED_ORIGINS = new Set([
	"https://jmeter.ai",
	"https://www.jmeter.ai",
]);

export const ALLOWED_WEB_EVENTS = new Set([
	"cta_click",
	"feather_wand_install_click",
	"feather_wand_install_copy",
	"first_prompt_copy",
	"install_command_copy",
	"install_cta_click",
	"install_tab_view",
	"outbound_click",
	"product_card_click",
	"skill_click",
	"skill_copy",
	"skill_download",
	"skill_install_copy",
	"theme_toggle",
]);

function corsHeaders(origin: string | null): Record<string, string> {
	if (!origin || !ALLOWED_ORIGINS.has(origin)) return {};
	return {
		"Access-Control-Allow-Origin": origin,
		"Access-Control-Allow-Methods": "POST, OPTIONS",
		"Access-Control-Allow-Headers": "Content-Type",
		"Access-Control-Max-Age": "86400",
		"Vary": "Origin",
	};
}

function webJson(body: unknown, status: number, origin: string | null): Response {
	return new Response(JSON.stringify(body), {
		status,
		headers: {
			"Content-Type": "application/json",
			...corsHeaders(origin),
		},
	});
}

function todayUTC(d = new Date()): string {
	return d.toISOString().slice(0, 10);
}

async function readBoundedText(request: Request, maxBytes: number): Promise<string | null> {
	if (!request.body) return "";
	const reader = request.body.getReader();
	const chunks: Uint8Array[] = [];
	let total = 0;
	try {
		while (true) {
			const { done, value } = await reader.read();
			if (done) break;
			if (!value) continue;
			total += value.byteLength;
			if (total > maxBytes) {
				await reader.cancel();
				return null;
			}
			chunks.push(value);
		}
	} finally {
		reader.releaseLock();
	}
	const combined = new Uint8Array(total);
	let offset = 0;
	for (const chunk of chunks) {
		combined.set(chunk, offset);
		offset += chunk.byteLength;
	}
	return new TextDecoder().decode(combined);
}

function validateWebEvent(body: unknown): WebEventInput | string {
	if (typeof body !== "object" || body === null || Array.isArray(body)) {
		return "expected a JSON object";
	}
	const b = body as Record<string, unknown>;

	if (typeof b.event !== "string" || !ALLOWED_WEB_EVENTS.has(b.event)) {
		return "event is not in the allowed website event list";
	}

	const target = b.target === undefined ? "" : b.target;
	if (typeof target !== "string" || !FIELD_RE.test(target)) {
		return "target must be a string of at most 64 safe characters";
	}

	const location = b.location === undefined ? "" : b.location;
	if (typeof location !== "string" || !FIELD_RE.test(location)) {
		return "location must be a string of at most 64 safe characters";
	}

	const rawPath = b.path === undefined ? "" : b.path;
	if (typeof rawPath !== "string") {
		return "path must be a string";
	}
	const path = rawPath.split(/[?#]/, 1)[0];
	if (path !== "" && !PATH_RE.test(path)) {
		return "path must be a valid site path";
	}

	return { event: b.event, target, location, path };
}

export function handleWebOptions(request: Request): Response {
	const origin = request.headers.get("Origin");
	if (!origin || !ALLOWED_ORIGINS.has(origin)) {
		return new Response(null, { status: 403 });
	}
	return new Response(null, { status: 204, headers: corsHeaders(origin) });
}

export async function handleWebEvent(
	request: Request,
	env: WebEnv,
	ctx: ExecutionContext
): Promise<Response> {
	const origin = request.headers.get("Origin");
	if (!origin || !ALLOWED_ORIGINS.has(origin)) {
		return webJson({ error: "origin not allowed" }, 403, null);
	}

	const contentLength = Number(request.headers.get("Content-Length") ?? 0);
	if (Number.isFinite(contentLength) && contentLength > MAX_WEB_BODY_BYTES) {
		return webJson({ error: "payload too large" }, 413, origin);
	}

	const ip = request.headers.get("CF-Connecting-IP") ?? "unknown";
	const { success } = await env.PING_LIMITER.limit({ key: `web:${ip}` });
	if (!success) {
		return webJson({ error: "rate limited" }, 429, origin);
	}

	const raw = await readBoundedText(request, MAX_WEB_BODY_BYTES);
	if (raw === null) {
		return webJson({ error: "payload too large" }, 413, origin);
	}

	let parsed: unknown;
	try {
		parsed = JSON.parse(raw);
	} catch {
		return webJson({ error: "invalid JSON" }, 400, origin);
	}

	const validated = validateWebEvent(parsed);
	if (typeof validated === "string") {
		return webJson({ error: validated }, 400, origin);
	}

	const day = todayUTC();
	await env.DB.prepare(
		`INSERT INTO web_events (day, event, target, location, path, count)
		 VALUES (?, ?, ?, ?, ?, 1)
		 ON CONFLICT (day, event, target, location, path)
		 DO UPDATE SET count = count + 1`
	).bind(day, validated.event, validated.target, validated.location, validated.path).run();

	if (env.POSTHOG_KEY) {
		const phEvent: PostHogEvent = {
			event: `web_${validated.event}`,
			distinct_id: "jmeter-ai-site",
			timestamp: new Date().toISOString(),
			uuid: crypto.randomUUID(),
			properties: {
				$geoip_disable: true,
				$lib: "feather-wand-telemetry-worker",
				$process_person_profile: false,
				site_event: validated.event,
				day,
				...(validated.target ? { target: validated.target } : {}),
				...(validated.location ? { location: validated.location } : {}),
				...(validated.path ? { path: validated.path } : {}),
			},
		};
		ctx.waitUntil(sendToPostHog(env, [phEvent]).catch(() => false));
	}

	return new Response(null, { status: 204, headers: corsHeaders(origin) });
}

export async function webStats(env: WebEnv, since: string): Promise<WebStatsSummary> {
	const [totalRow, byEventRes, byDetailRes, dailyRes] = await Promise.all([
		env.DB.prepare(
			`SELECT COALESCE(SUM(count), 0) AS total FROM web_events WHERE day >= ?`
		).bind(since).first<{ total: number }>(),
		env.DB.prepare(
			`SELECT event, SUM(count) AS total
			 FROM web_events WHERE day >= ?
			 GROUP BY event ORDER BY total DESC, event ASC`
		).bind(since).all<{ event: string; total: number }>(),
		env.DB.prepare(
			`SELECT event, target, location, SUM(count) AS total
			 FROM web_events WHERE day >= ?
			 GROUP BY event, target, location
			 ORDER BY total DESC, event ASC, target ASC
			 LIMIT 30`
		).bind(since).all<{ event: string; target: string; location: string; total: number }>(),
		env.DB.prepare(
			`SELECT day, SUM(count) AS total
			 FROM web_events WHERE day >= ?
			 GROUP BY day ORDER BY day ASC`
		).bind(since).all<{ day: string; total: number }>(),
	]);

	return {
		total: Number(totalRow?.total ?? 0),
		byEvent: byEventRes.results.map(r => ({ event: r.event, total: Number(r.total) })),
		byDetail: byDetailRes.results.map(r => ({
			event: r.event,
			target: r.target,
			location: r.location,
			total: Number(r.total),
		})),
		daily: dailyRes.results.map(r => ({ day: r.day, total: Number(r.total) })),
	};
}
