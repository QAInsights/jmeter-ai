package org.qainsights.jmeter.ai.utils;

import org.qainsights.jmeter.ai.service.ProviderCredentialsException;
import org.qainsights.jmeter.ai.service.BedrockAiService;
import org.qainsights.jmeter.ai.service.StarterAiService;
import org.qainsights.jmeter.ai.telemetry.Telemetry;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.bedrockruntime.model.*;

/**
 * Turns provider failures (OpenAI-compatible, Anthropic and Google GenAI SDKs, plain
 * java.net errors) into a short message that says what went wrong and what to change,
 * instead of a bare "Sorry, I encountered an error".
 */
public final class ProviderErrors {

    static final String LOG_HINT = "Full details are in jmeter.log.";
    private static final int MAX_DETAIL = 300;

    private ProviderErrors() {
    }

    /** User-facing text for a failed chat request. */
    public static String describe(Throwable error) {
        return describe(error, "processing your request", false);
    }

    /**
     * User-facing text for a failure. {@code action} completes "Sorry, I encountered an
     * error while ..." for failures that are not recognised.
     */
    public static String describe(Throwable error, String action, boolean agentMode) {
        return describe(error, action, agentMode, null);
    }

    /** User-facing text with the provider context needed for provider-specific error mappings. */
    public static String describe(Throwable error, String action, boolean agentMode, String provider) {
        Telemetry.recordError(error);
        for (Throwable cause : chain(error)) {
            if (cause instanceof ProviderCredentialsException) {
                return "Error: " + cause.getMessage();
            }
            if (cause instanceof org.qainsights.jmeter.ai.service.StarterAiService.Failure) {
                return cause.getMessage();
            }
        }
        if (isBedrockCredentialFailure(error)) {
            return "Error: " + BedrockAiService.MISSING_CREDENTIALS;
        }
        if (RateLimitErrors.isRateLimited(error)) {
            return "Error: " + RateLimitErrors.describe(error, agentMode);
        }
        int status = statusCode(error);
        String detail = detail(error);
        String text;
        if (isOpenRouterToolUnsupported(provider, status, detail, agentMode)) {
            text = "This OpenRouter model can't use tools, so Agent Mode can't drive it. "
                    + "Pick a model from the list, which only shows tool-capable models, or "
                    + "switch Agent Mode off for plain chat.";
        } else if (status == 401) {
            text = "Authentication failed (HTTP 401): the provider rejected the request credentials. "
                    + "For providers configured in Connect a provider, update the API key there (no restart needed). "
                    + "For manual configuration, check user.properties or jmeter.properties. "
                    + "If using Bedrock with AWS credentials, check the AWS credential chain.";
        } else if (status == 403) {
            text = "Access denied (HTTP 403): the API key is not allowed to use this model or "
                    + "endpoint. Check your plan, organization, or gateway permissions.";
        } else if (status == 404) {
            text = withDetail("Not found (HTTP 404): the selected model or the configured base URL "
                    + "does not exist for this provider. Pick another model or check the "
                    + "provider's base.url setting.", detail);
        } else if (status == 400 || status == 422) {
            text = withDetail("The provider rejected the request (HTTP " + status + ").", detail);
        } else if (status == 408 || status >= 500) {
            text = withDetail("The provider had a server error (HTTP " + status + "). "
                    + "This is usually temporary; try again in a moment.", detail);
        } else if (status > 0) {
            text = withDetail("The provider returned HTTP " + status + ".", detail);
        } else if (isTimeout(error)) {
            text = "The request to the provider timed out. Check your network or proxy, or "
                    + "raise the provider's timeout setting.";
        } else if (isUnreachable(error)) {
            text = withDetail("Could not reach the provider. Check your network, proxy, and the "
                    + "provider's base URL.", detail);
        } else {
            text = withDetail("Sorry, I encountered an error while " + action + ".", detail);
        }
        return "Error: " + text + "\n\n" + LOG_HINT;
    }

    /** Telemetry bucket for a failure. */
    public static String category(Throwable error) {
        if (hasCredentialFailure(error)) {
            return "credentials";
        }
        if (RateLimitErrors.isRateLimited(error)) {
            return "rate_limit";
        }
        int status = statusCode(error);
        boolean starter = chain(error).stream().anyMatch(StarterAiService.Failure.class::isInstance);
        if (status == 401) {
            return "auth";
        } else if (status == 403) {
            return "forbidden";
        } else if (status == 404) {
            return "not_found";
        } else if (status == 400 || status == 422 || (starter && status == 413)) {
            return "bad_request";
        } else if (status == 429 || (starter && status == 402)) {
            return "rate_limit";
        } else if (status == 408 || status >= 500) {
            return "server";
        } else if (status > 0) {
            return "other";
        } else if (isTimeout(error)) {
            return "timeout";
        } else if (isUnreachable(error)) {
            return "unreachable";
        }
        return "other";
    }

    /**
     * True when retrying the same request elsewhere (e.g. Agent Mode falling back to plain
     * chat) would hit the same wall: a rejected key, missing permission, or unknown model.
     */
    public static boolean isConfigurationError(Throwable error) {
        return isConfigurationError(error, null);
    }

    public static boolean isConfigurationError(Throwable error, String provider) {
        int status = statusCode(error);
        return hasCredentialFailure(error) || status == 401 || status == 403 || status == 404
                || isOpenRouterToolUnsupported(provider, status, detail(error), true);
    }

    private static boolean hasCredentialFailure(Throwable error) {
        for (Throwable cause : chain(error)) {
            if (cause instanceof ProviderCredentialsException) {
                return true;
            }
        }
        return isBedrockCredentialFailure(error);
    }

    public static boolean isBedrockCredentialFailure(Throwable error) {
        for (Throwable cause : chain(error)) {
            if (cause instanceof SdkClientException && cause.getMessage() != null
                    && (cause.getMessage().startsWith("Unable to load credentials")
                    || cause.getMessage().startsWith("Failed to load credentials"))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isOpenRouterToolUnsupported(
            String provider, int status, String detail, boolean agentMode) {
        return agentMode && "openrouter".equalsIgnoreCase(provider)
                && (status == 400 || status == 404)
                && detail != null
                && detail.toLowerCase(java.util.Locale.ROOT).contains("tool");
    }

    /** HTTP status carried by an SDK exception anywhere in the cause chain, or -1. */
    static int statusCode(Throwable error) {
        for (Throwable t : chain(error)) {
            if (t instanceof com.openai.errors.OpenAIServiceException) {
                return ((com.openai.errors.OpenAIServiceException) t).statusCode();
            }
            if (t instanceof com.anthropic.errors.AnthropicServiceException) {
                return ((com.anthropic.errors.AnthropicServiceException) t).statusCode();
            }
            if (t instanceof com.google.genai.errors.ApiException) {
                return ((com.google.genai.errors.ApiException) t).code();
            }
            if (t instanceof StarterAiService.Failure failure && failure.httpStatus() > 0) {
                return failure.httpStatus();
            }
            if (t instanceof software.amazon.awssdk.awscore.exception.AwsServiceException) {
                int status = ((software.amazon.awssdk.awscore.exception.AwsServiceException) t).statusCode();
                if (t instanceof BedrockRuntimeException bedrock) {
                    status = bedrockStatus(bedrock, status);
                }
                if (status > 0) {
                    return status;
                }
            }
            if (t instanceof org.qainsights.jmeter.ai.service.TypeSafeJudgmentProvider.JudgmentException) {
                int status = ((org.qainsights.jmeter.ai.service.TypeSafeJudgmentProvider.JudgmentException) t)
                        .httpCode();
                if (status > 0) {
                    return status;
                }
            }
        }
        return -1;
    }

    private static int bedrockStatus(BedrockRuntimeException error, int status) {
        if (error instanceof ModelStreamErrorException stream) {
            Integer original = stream.originalStatusCode();
            return original != null && original >= 400 && original <= 599 ? original : 502;
        }
        if (error instanceof ModelErrorException modelError) {
            Integer original = modelError.originalStatusCode();
            return original != null && original >= 400 && original <= 599 ? original : 502;
        }
        if (status >= 400) {
            return status;
        }
        if (error instanceof ValidationException) return 400;
        if (error instanceof AccessDeniedException) return 403;
        if (error instanceof ResourceNotFoundException) return 404;
        if (error instanceof ModelTimeoutException) return 408;
        if (error instanceof ThrottlingException || error instanceof ModelNotReadyException) return 429;
        if (error instanceof ServiceUnavailableException) return 503;
        if (error instanceof InternalServerException) return 500;
        return status;
    }

    private static boolean isTimeout(Throwable error) {
        for (Throwable t : chain(error)) {
            if (t instanceof SocketTimeoutException || t instanceof HttpTimeoutException
                    || t instanceof TimeoutException
                    || (t instanceof InterruptedIOException && mentionsTimeout(t))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isUnreachable(Throwable error) {
        for (Throwable t : chain(error)) {
            if (t instanceof UnknownHostException || t instanceof ConnectException
                    || t instanceof NoRouteToHostException
                    || t instanceof com.openai.errors.OpenAIIoException
                    || t instanceof com.anthropic.errors.AnthropicIoException
                    || t instanceof com.google.genai.errors.GenAiIOException
                    || t instanceof software.amazon.awssdk.core.exception.SdkClientException) {
                return true;
            }
        }
        return false;
    }

    private static boolean mentionsTimeout(Throwable t) {
        String m = t.getMessage();
        if (m == null) {
            return false;
        }
        String lower = m.toLowerCase();
        return lower.contains("timeout") || lower.contains("timed out");
    }

    /** The innermost non-blank message, without an SDK "NNN: " / "NNN STATUS." prefix, capped in length. */
    static String detail(Throwable error) {
        String message = null;
        for (Throwable t : chain(error)) {
            String m = t.getMessage();
            if (m != null && !m.isBlank()) {
                message = m;
            }
        }
        if (message == null) {
            return "";
        }
        String trimmed = message.trim().replaceFirst("^\\d{3}(:|\\s+[A-Z_]+\\.)\\s*", "");
        if (trimmed.length() > MAX_DETAIL) {
            trimmed = trimmed.substring(0, MAX_DETAIL).trim() + "...";
        }
        return trimmed;
    }

    private static String withDetail(String text, String detail) {
        if (detail.isEmpty()) {
            return text;
        }
        char last = detail.charAt(detail.length() - 1);
        boolean punctuated = last == '.' || last == '!' || last == '?';
        return text + " Provider said: " + detail + (punctuated ? "" : ".");
    }

    private static List<Throwable> chain(Throwable error) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Throwable> list = new ArrayList<>();
        for (Throwable t = error; t != null && seen.add(t); t = t.getCause()) {
            list.add(t);
        }
        return list;
    }
}
