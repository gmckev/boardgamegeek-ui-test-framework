package utils;

import java.util.List;

/**
 * Builders for case-insensitive XPath 1.0 text conditions (XPath 1.0 has no lower-case()).
 * Latin, Cyrillic and Latvian letters are folded, so "Принять" matches "принять".
 */
public final class XPaths {
    private static final String UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZАБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯĀČĒĢĪĶĻŅŠŪŽ";
    private static final String LOWER = "abcdefghijklmnopqrstuvwxyzабвгдеёжзийклмнопрстуфхцчшщъыьэюяāčēģīķļņšūž";

    private XPaths() {
    }

    /** Lower-cased, whitespace-normalised value of the given XPath expression. */
    public static String lower(String expression) {
        return "translate(normalize-space(" + expression + "),'" + UPPER + "','" + LOWER + "')";
    }

    /** Condition: the current node's text contains the (lower-case) needle. */
    public static String textContains(String lowerCaseNeedle) {
        return "contains(" + lower(".") + ",'" + lowerCaseNeedle + "')";
    }

    /** Condition: the current node's text equals the (lower-case) text. */
    public static String textEquals(String lowerCaseText) {
        return lower(".") + "='" + lowerCaseText + "'";
    }

    /** Joins conditions with {@code or}. */
    public static String anyOf(List<String> conditions) {
        return String.join(" or ", conditions);
    }
}
