export interface WelcomeCard {
	id: string;
	icon: string;
	title: string;
	description: string;
	cta: string;
	url: string;
	minVersion?: string;
	maxVersion?: string;
	expiresAt?: string;
}

export interface WelcomePayload {
	version: number;
	cards: WelcomeCard[];
}

export const WELCOME_CARDS: readonly WelcomeCard[] = [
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

function parseVersion(version: string) {
	const match = /^(\d+(?:\.\d+)*)(?:-([\da-z-]+(?:\.[\da-z-]+)*))?(?:\+[\da-z-]+(?:\.[\da-z-]+)*)?$/i
		.exec(version.trim());
	return match ? { core: match[1].split(".").map(Number), pre: match[2]?.split(".") } : null;
}

export function compareVersions(a: string, b: string): number | null {
	const pa = parseVersion(a);
	const pb = parseVersion(b);
	if (!pa || !pb) {
		return null;
	}
	const len = Math.max(pa.core.length, pb.core.length);
	for (let i = 0; i < len; i++) {
		const diff = (pa.core[i] ?? 0) - (pb.core[i] ?? 0);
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
			const diff = Number(left) - Number(right);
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
	return cards.filter(card => {
		if (card.expiresAt != null) {
			const expires = expiryMillis(card.expiresAt);
			if (Number.isNaN(expires) || now.getTime() >= expires) {
				return false;
			}
		}
		if (pluginVersion) {
			if (card.minVersion) {
				const cmp = compareVersions(pluginVersion, card.minVersion);
				if (cmp !== null && cmp < 0) {
					return false;
				}
			}
			if (card.maxVersion) {
				const cmp = compareVersions(pluginVersion, card.maxVersion);
				if (cmp !== null && cmp > 0) {
					return false;
				}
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
