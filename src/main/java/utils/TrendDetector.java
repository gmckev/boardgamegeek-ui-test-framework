package utils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides whether a list item shows an upward trend, from whole words found in
 * attribute values (class, aria-label, title, alt ...) and from arrow symbols in the text.
 *
 * <p>Whole-word matching matters: a substring check such as {@code contains("up")} also matches
 * "group", "popup" or "support" and produces false positives.
 */
public final class TrendDetector {
    public enum Trend { UP, DOWN, NONE }

    private static final Set<String> UP_WORDS = Set.of(
            "up", "upward", "upwards", "rise", "rises", "rising", "increase", "increased",
            "increasing", "positive", "gain", "gained", "gaining", "ascending");
    private static final Set<String> DOWN_WORDS = Set.of(
            "down", "downward", "downwards", "fall", "falls", "falling", "decrease", "decreased",
            "decreasing", "negative", "drop", "dropped", "dropping", "descending");

    private static final Pattern CAMEL_CASE_BOUNDARY = Pattern.compile("(?<=[a-z])(?=[A-Z])");
    private static final Pattern NON_LETTERS = Pattern.compile("[^a-z]+");
    private static final Pattern UP_SYMBOL = Pattern.compile("[\u25B2\u25B3\u25B4\u2B06\u2191\u21E7\u23F6\u2B08\u2197]");
    private static final Pattern DOWN_SYMBOL = Pattern.compile("[\u25BC\u25BD\u25BE\u2B07\u2193\u21E9\u23F7\u2B0A\u2198]");
    private static final Pattern PLUS_NUMBER = Pattern.compile("(?<![\\w.])\\+\\s?\\d+");
    private static final Pattern MINUS_NUMBER = Pattern.compile("(?<![\\w.])[-\u2212]\\s?\\d+");
    private static final int MAX_BADGE_LINE_LENGTH = 12;

    private TrendDetector() {
    }

    /**
     * @param markerValues attribute values of the item's elements (game name already removed)
     * @param visibleText  visible text of the item (game name already removed); only its short,
     *                     badge-sized lines are considered
     */
    public static Trend detect(Collection<String> markerValues, String visibleText) {
        Set<String> tokens = new HashSet<>();
        for (String value : markerValues) {
            tokens.addAll(tokenize(value));
        }
        boolean up = !Collections.disjoint(tokens, UP_WORDS);
        boolean down = !Collections.disjoint(tokens, DOWN_WORDS);
        if (up && !down) {
            return Trend.UP;
        }
        if (down && !up) {
            return Trend.DOWN;
        }
        if (up) {
            return Trend.NONE; // contradictory markers: never guess "upward"
        }

        String text = badgeLines(visibleText);
        boolean upText = UP_SYMBOL.matcher(text).find() || PLUS_NUMBER.matcher(text).find();
        boolean downText = DOWN_SYMBOL.matcher(text).find() || MINUS_NUMBER.matcher(text).find();
        if (upText && !downText) {
            return Trend.UP;
        }
        if (downText && !upText) {
            return Trend.DOWN;
        }
        return Trend.NONE;
    }

    /**
     * Only short lines can be a trend badge ("+3", "▲ 2"). Longer lines are titles or descriptions, where
     * "Gain +3 coins" is not a trend: on BGG the cards of unchanged games carry such descriptions.
     */
    static String badgeLines(String visibleText) {
        StringBuilder badges = new StringBuilder();
        for (String line : Objects.requireNonNullElse(visibleText, "").split("\\R")) {
            String stripped = line.strip();
            if (stripped.length() <= MAX_BADGE_LINE_LENGTH) {
                badges.append(stripped).append('\n');
            }
        }
        return badges.toString();
    }

    static List<String> tokenize(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        String spaced = CAMEL_CASE_BOUNDARY.matcher(value).replaceAll(" ").toLowerCase(Locale.ROOT);
        List<String> tokens = new ArrayList<>();
        for (String part : NON_LETTERS.split(spaced)) {
            if (!part.isEmpty()) {
                tokens.add(part);
            }
        }
        return tokens;
    }
}
