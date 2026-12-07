package bgg.model;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Immutable snapshot of a game selected from the live Hotness list. */
public record HotnessGame(String name, String url) {
    private static final Pattern GAME_ID = Pattern.compile("/boardgame(?:expansion)?/(\\d+)(?:[/?#]|$)");

    public HotnessGame {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Game name must not be blank");
        }
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("Game URL must not be blank");
        }
        if (idFromUrl(url).isEmpty()) {
            throw new IllegalArgumentException("Cannot extract BoardGameGeek game ID from URL: " + url);
        }
    }

    /** Numeric BoardGameGeek id; this, not the display name, identifies the game. */
    public String id() {
        return idFromUrl(url).orElseThrow();
    }

    public static Optional<String> idFromUrl(String url) {
        if (url == null) {
            return Optional.empty();
        }
        Matcher matcher = GAME_ID.matcher(url);
        if (matcher.find()) {
            return Optional.of(matcher.group(1));
        }
        return Optional.empty();
    }
}
