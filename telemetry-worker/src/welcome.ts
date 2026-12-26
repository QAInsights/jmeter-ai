export interface WelcomeCard {
	id: string;
	icon: string;
	title: string;
	description: string;
	cta: string;
	url: string;
	minVersion?: string;
	maxVersion?: string;
	beforeVersion?: string;
	requireParsedVersion?: boolean;
	expiresAt?: string;
}

export interface WelcomePayload {
	version: number;
	latestVersion?: string;
	releaseUrl?: string;
	cards: WelcomeCard[];
}

export const LATEST_PLUGIN_VERSION = "4.2.0";
export const LATEST_RELEASE_URL = "https://jmeter.ai/products/feather-wand/changelog/";

export const WELCOME_CARDS: readonly WelcomeCard[] = [
	{
		id: `upgrade_${LATEST_PLUGIN_VERSION.replaceAll(".", "_")}`,
		icon: "announcement",
		title: `Feather Wand ${LATEST_PLUGIN_VERSION} is out`,
		description: "Break an app in Kubernetes under load and check whether your SLA holds, and try the new Enhanced UI for JMeter. Update in Plugins Manager.",
		cta: "See what's new & update",
		url: LATEST_RELEASE_URL,
		beforeVersion: LATEST_PLUGIN_VERSION,
	},
	{
		id: "p95_bench",
		icon: "benchmark",
		title: "Which LLM should you use for JMeter?",
		description: "Compare models on JMeter tasks by quality, speed, and cost.",
		cta: "Explore P95 Bench",
		url: "https://p95.qainsights.com/",
	},
	{
		id: "feedback",
		icon: "feedback",
		title: "Help shape Feather Wand",
		description: "Tell us what works, what is missing, and what to fix next.",
		cta: "Share feedback",
		url: "https://forms.gle/mtLxtx8Vi8re4R1o8",
	},
];

interface ParsedVersion {
	core: string[];
	pre?: string[];
}

function parseVersion(version: string): ParsedVersion | null {
	const match = /^(\d+(?:\.\d+)*)(?:-([\da-z-]+(?:\.[\da-z-]+)*))?(?:\+[\da-z-]+(?:\.[\da-z-]+)*)?$/i
		.exec(version.trim());
	return match ? { core: match[1].split("."), pre: match[2]?.split(".") } : null;
}

function compareDigits(a: string, b: string): number {
	const left = a.replace(/^0+/, "");
	const right = b.replace(/^0+/, "");
	return left.length - right.length || (left === right ? 0 : left < right ? -1 : 1);
}

export function compareVersions(a: string, b: string): number | null {
	const pa = parseVersion(a);
	const pb = parseVersion(b);
	return pa && pb ? compareParsedVersions(pa, pb) : null;
}

function compareParsedVersions(pa: ParsedVersion, pb: ParsedVersion): number {
	const len = Math.max(pa.core.length, pb.core.length);
	for (let i = 0; i < len; i++) {
		const diff = compareDigits(pa.core[i] ?? "0", pb.core[i] ?? "0");
		if (diff !== 0) {
			return diff;
		}
	}
	if (!pa.pre || !pb.pre) {
		return Number(!pa.pre) - Number(!pb.pre);
	}
	for (let i = 0; i < Math.min(pa.pre.length, pb.pre.length); i++) {
		const left = pa.pre[i];
		const right = pb.pre[i];
		if (left === right) continue;
		const leftNumeric = /^\d+$/.test(left);
		const rightNumeric = /^\d+$/.test(right);
		if (leftNumeric && rightNumeric) {
			const diff = compareDigits(left, right);
			if (diff !== 0) return diff;
		} else if (leftNumeric !== rightNumeric) {
			return leftNumeric ? -1 : 1;
		} else {
			return left < right ? -1 : 1;
		}
	}
	return pa.pre.length - pb.pre.length;
}

function expiryMillis(value: string): number {
	const timestamp = value.trim();
	const iso = /^(\d{4}-\d{2}-\d{2})T(?:[01]\d|2[0-3]):[0-5]\d:[0-5]\d(?:\.\d{1,9})?(?:Z|[+-]\d{2}:\d{2})$/i.exec(timestamp);
	if (!iso) return NaN;
	const midnight = new Date(iso[1] + "T00:00:00Z");
	return !Number.isNaN(midnight.getTime()) && midnight.toISOString().startsWith(iso[1])
		? Date.parse(timestamp) : NaN;
}

export function filterWelcomeCards(
	cards: readonly WelcomeCard[],
	pluginVersion: string | null,
	now: Date = new Date(),
): WelcomeCard[] {
	const version = pluginVersion == null ? null : parseVersion(pluginVersion);
	return cards.filter(card => {
		if (card.requireParsedVersion && !version) {
			return false;
		}
		if (card.beforeVersion != null) {
			const cutoff = parseVersion(card.beforeVersion);
			if (!version || !cutoff || compareParsedVersions(version, cutoff) >= 0) {
				return false;
			}
		}
		if (card.expiresAt != null) {
			const expires = expiryMillis(card.expiresAt);
			if (Number.isNaN(expires) || now.getTime() >= expires) {
				return false;
			}
		}
		if (card.minVersion != null) {
			const minimum = parseVersion(card.minVersion);
			if (!minimum || (version && compareParsedVersions(version, minimum) < 0)) {
				return false;
			}
		}
		if (card.maxVersion != null) {
			const maximum = parseVersion(card.maxVersion);
			if (!maximum || (version && compareParsedVersions(version, maximum) > 0)) {
				return false;
			}
		}
		return true;
	});
}

export function handleWelcome(request: Request, cards: readonly WelcomeCard[] = WELCOME_CARDS): Response {
	const url = new URL(request.url);
	const pluginVersion = url.searchParams.get("version");
	const payload: WelcomePayload = {
		version: 1,
		latestVersion: LATEST_PLUGIN_VERSION,
		releaseUrl: LATEST_RELEASE_URL,
		cards: filterWelcomeCards(cards, pluginVersion),
	};
	return new Response(JSON.stringify(payload), {
		status: 200,
		headers: {
			"Content-Type": "application/json",
			"Cache-Control": "public, max-age=3600",
		},
	});
}
