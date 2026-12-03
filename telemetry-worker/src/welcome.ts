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

function parseVersion(version: string): number[] | null {
	const core = version.trim().split("-", 1)[0];
	if (!/^\d+(\.\d+)*$/.test(core)) {
		return null;
	}
	return core.split(".").map(Number);
}

export function compareVersions(a: string, b: string): number | null {
	const pa = parseVersion(a);
	const pb = parseVersion(b);
	if (!pa || !pb) {
		return null;
	}
	const len = Math.max(pa.length, pb.length);
	for (let i = 0; i < len; i++) {
		const diff = (pa[i] ?? 0) - (pb[i] ?? 0);
		if (diff !== 0) {
			return diff;
		}
	}
	return 0;
}

export function filterWelcomeCards(
	cards: readonly WelcomeCard[],
	pluginVersion: string | null,
	now: Date = new Date(),
): WelcomeCard[] {
	return cards.filter(card => {
		if (card.expiresAt) {
			const expires = Date.parse(card.expiresAt);
			if (!Number.isNaN(expires) && now.getTime() >= expires) {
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
