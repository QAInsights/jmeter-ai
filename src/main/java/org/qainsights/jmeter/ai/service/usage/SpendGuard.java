package org.qainsights.jmeter.ai.service.usage;

import java.util.Locale;
import java.util.function.Predicate;

import org.qainsights.jmeter.ai.utils.AiConfig;

/**
 * Checks estimated spend against the user's limits before a paid model call.
 * A reached limit blocks the call until the user chooses to continue past it;
 * that choice lasts until the conversation is reset.
 */
public class SpendGuard {

    public static final String CONVERSATION_LIMIT_KEY = "jmeter.ai.spend.limit.conversation";
    public static final String DAY_LIMIT_KEY = "jmeter.ai.spend.limit.day";
    public static final String MONTH_LIMIT_KEY = "jmeter.ai.spend.limit.month";
    public static final double WARN_RATIO = 0.8;

    public enum Level { OK, WARN, BLOCK }

    public enum Scope {
        CONVERSATION("this conversation"), DAY("today"), MONTH("this month");

        private final String label;

        Scope(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** The limit closest to being reached; {@code scope} is null when no limit is set. */
    public record Verdict(Level level, Scope scope, double spentUsd, double limitUsd) {
        public String describe() {
            return scope == null ? "" : String.format(Locale.ROOT, "$%.2f of the $%.2f limit for %s",
                    spentUsd, limitUsd, scope.label());
        }
    }

    private static final Verdict NO_LIMIT = new Verdict(Level.OK, null, 0, 0);

    private final SpendLedger ledger;
    private volatile Predicate<Verdict> prompter;
    private volatile boolean continuePastLimit;
    private volatile Scope warned;

    private static final SpendGuard INSTANCE = new SpendGuard(null);

    SpendGuard(SpendLedger ledger) {
        this.ledger = ledger;
    }

    public static SpendGuard getInstance() {
        return INSTANCE;
    }

    /** Sets how the user is asked whether to continue past a reached limit. */
    public void setPrompter(Predicate<Verdict> prompter) {
        this.prompter = prompter;
    }

    /** The configured limit in USD, or 0 when it is off or not a positive number. */
    public static double limit(String key) {
        try {
            double value = Double.parseDouble(AiConfig.getProperty(key, "").trim());
            return value > 0 && Double.isFinite(value) ? value : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    public static boolean anyLimitSet() {
        return limit(CONVERSATION_LIMIT_KEY) > 0 || limit(DAY_LIMIT_KEY) > 0 || limit(MONTH_LIMIT_KEY) > 0;
    }

    public Verdict evaluate() {
        return evaluate(limit(CONVERSATION_LIMIT_KEY), limit(DAY_LIMIT_KEY), limit(MONTH_LIMIT_KEY));
    }

    Verdict evaluate(double conversationLimit, double dayLimit, double monthLimit) {
        if (conversationLimit <= 0 && dayLimit <= 0 && monthLimit <= 0) {
            return NO_LIMIT;
        }
        SpendLedger source = ledger();
        Verdict worst = NO_LIMIT;
        double worstRatio = -1;
        Scope[] scopes = Scope.values();
        double[] limits = {conversationLimit, dayLimit, monthLimit};
        for (int i = 0; i < scopes.length; i++) {
            if (limits[i] <= 0) {
                continue;
            }
            double spent = switch (scopes[i]) {
                case CONVERSATION -> source.conversationUsd();
                case DAY -> source.todayUsd();
                case MONTH -> source.monthUsd();
            };
            double ratio = spent / limits[i];
            if (ratio > worstRatio) {
                worstRatio = ratio;
                Level level = ratio >= 1 ? Level.BLOCK : ratio >= WARN_RATIO ? Level.WARN : Level.OK;
                worst = new Verdict(level, scopes[i], spent, limits[i]);
            }
        }
        return worst;
    }

    /**
     * True when the next paid call may be sent. At a reached limit the user is
     * asked once; without a prompter the call is refused.
     */
    public boolean permit() {
        Verdict verdict = evaluate();
        if (verdict.level() != Level.BLOCK || continuePastLimit) {
            return true;
        }
        Predicate<Verdict> ask = prompter;
        if (ask != null && ask.test(verdict)) {
            continuePastLimit = true;
            return true;
        }
        return false;
    }

    /** True when a limit is reached and the user has not chosen to continue past it. */
    public boolean isBlocked() {
        return !continuePastLimit && evaluate().level() == Level.BLOCK;
    }

    public boolean continuingPastLimit() {
        return continuePastLimit;
    }

    /** The 80% warning to show now, or null when none is due or it was already shown for this limit. */
    public Verdict takeWarning() {
        Verdict verdict = evaluate();
        if (verdict.level() != Level.WARN || verdict.scope() == warned) {
            return null;
        }
        warned = verdict.scope();
        return verdict;
    }

    /** Clears the continue-past-limit choice and the shown warning (new conversation). */
    public void reset() {
        continuePastLimit = false;
        warned = null;
    }

    /** Estimated spend against each limit plus this month's spend per model, as Markdown. */
    public String report() {
        SpendLedger source = ledger();
        StringBuilder out = new StringBuilder("**Estimated spend (list prices)**\n\n");
        out.append(line("This conversation", source.conversationUsd(), limit(CONVERSATION_LIMIT_KEY)));
        out.append(line("Today", source.todayUsd(), limit(DAY_LIMIT_KEY)));
        out.append(line("This month", source.monthUsd(), limit(MONTH_LIMIT_KEY)));
        var byModel = source.monthByModel();
        if (!byModel.isEmpty()) {
            out.append("\nThis month by model:\n");
            byModel.forEach((model, usd) -> out.append("- `").append(model).append("`: ")
                    .append(usd(usd)).append('\n'));
        }
        int unpriced = source.unpricedCalls();
        if (unpriced > 0) {
            out.append('\n').append(unpriced).append(unpriced == 1 ? " call" : " calls")
                    .append(" in this conversation had no catalog price and are not counted.\n");
        }
        return out.toString();
    }

    private static String line(String label, double spent, double limit) {
        return "- " + label + ": " + usd(spent) + (limit > 0 ? " of " + usd(limit) + " limit" : " (no limit)") + "\n";
    }

    /** USD with cents, or four decimals below one cent. */
    public static String usd(double value) {
        return String.format(Locale.ROOT, value > 0 && value < 0.01 ? "$%.4f" : "$%.2f", value);
    }

    private SpendLedger ledger() {
        return ledger == null ? SpendLedger.getInstance() : ledger;
    }
}
