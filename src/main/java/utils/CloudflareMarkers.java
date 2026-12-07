package utils;

import java.util.List;
import java.util.Locale;

/**
 * Text fragments that identify a Cloudflare human-verification interstitial.
 * Shared by the DevTools pre-check (before Selenium attaches) and the DOM-based check.
 */
public final class CloudflareMarkers {
    /** A real BGG page has far more text than a challenge page; this avoids false positives. */
    private static final int MAX_CHALLENGE_BODY_LENGTH = 1500;

    private static final List<String> TITLE_MARKERS = List.of(
            "just a moment",
            "attention required",
            "один момент",
            "einen moment",
            "un instant",
            "un momento",
            "um momento");

    private static final List<String> BODY_MARKERS = List.of(
            "verify you are human",
            "verify that you are human",
            "security verification",
            "performing security verification",
            "checking if the site connection is secure",
            "checking your browser",
            "please wait while we verify",
            "cloudflare ray id",
            "выполнение проверки",
            "проверяем, человек ли вы",
            "подтвердите, что вы человек",
            "проверка выполнена успешно",
            "ожидание ответа boardgamegeek.com",
            "этот веб-сайт использует сервис безопасности");

    private CloudflareMarkers() {
    }

    public static boolean isChallengeTitle(String title) {
        String normalized = normalize(title);
        return TITLE_MARKERS.stream().anyMatch(normalized::contains);
    }

    /** Checks visible body text; long texts are real site content, never an interstitial. */
    public static boolean isChallengeBodyText(String bodyText) {
        String normalized = normalize(bodyText);
        if (normalized.isEmpty() || normalized.length() > MAX_CHALLENGE_BODY_LENGTH) {
            return false;
        }
        return BODY_MARKERS.stream().anyMatch(normalized::contains)
                || TITLE_MARKERS.stream().anyMatch(normalized::contains);
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }
}
