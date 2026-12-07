package bgg.pages;

import bgg.model.HotnessGame;
import dataProviders.ConfigFileReader;
import io.qameta.allure.Step;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import utils.TrendDetector;
import utils.TrendDetector.Trend;
import utils.XPaths;

/**
 * "The Hotness" section of the left-hand menu: ranked games, each with a trend indicator.
 *
 * <p>The section is located by its heading and everything is read from inside it. Searching the whole
 * page would also pick up unrelated game lists (New Releases, Most Played, ...).
 */
public final class BggHotnessSection extends BggBasePage {
    private static final String GAME_LINK =
            "a[contains(@href,'/boardgame/') or contains(@href,'/boardgameexpansion/')]";
    private static final By HEADING = By.xpath("//*[" + XPaths.lower("text()[1]") + "='the hotness' or "
            + XPaths.lower("text()[1]") + "='hotness']");
    private static final By GAME_LINKS_IN_ITEM = By.xpath(".//" + GAME_LINK);
    private static final int MAX_ITEM_DEPTH = 8;
    private static final int MAX_REPORTED_ITEMS = 10;
    private static final int MAX_HTML_SNIPPET = 1200;

    /**
     * One round trip per item: attribute values that may carry the trend (class, aria-label, ...).
     * Of a URL only the file name is used ("arrow-up.svg", "icons.svg#caret-up"): BGG thumbnails live at
     * hashed paths such as cf.geekdo-images.com/O-vm20lFwQBvh2IHWhgzjg__..., and random letters like
     * "xUpZ" made an unchanged game look rising.
     */
    private static final String COLLECT_MARKERS_SCRIPT = """
            const fileName = url => {
              if (url.startsWith('data:')) { return ''; }
              const hash = url.indexOf('#');
              const fragment = hash < 0 ? '' : url.substring(hash);
              const path = (hash < 0 ? url : url.substring(0, hash)).split('?')[0];
              return path.substring(path.lastIndexOf('/') + 1) + fragment;
            };
            const out = [];
            const nodes = [arguments[0], ...arguments[0].querySelectorAll('*')];
            for (const node of nodes) {
              for (const name of ['class', 'aria-label', 'title', 'alt', 'data-trend', 'data-direction', 'data-change']) {
                const value = node.getAttribute(name);
                if (value) { out.push(value); }
              }
              const tag = node.tagName.toLowerCase();
              if (tag === 'use') {
                for (const name of ['href', 'xlink:href']) {
                  const value = node.getAttribute(name);
                  if (value) { out.push(fileName(value)); }
                }
              }
              if (tag === 'img') {
                const value = node.getAttribute('src');
                if (value) { out.push(fileName(value)); }
              }
            }
            return out;
            """;

    /** Text nodes directly inside the element, without the text of its child elements. */
    private static final String OWN_TEXT_SCRIPT = """
            return [...arguments[0].childNodes].filter(n => n.nodeType === Node.TEXT_NODE)
              .map(n => n.textContent).join(' ').replace(/\\s+/g, ' ').trim();
            """;
    /** Longest text a badge inside the title link may add to the name, e.g. the rank "12 ". */
    private static final int MAX_BADGE_TEXT = 8;

    private String lastReport = "The Hotness heading was not found.";

    public BggHotnessSection(WebDriver driver, ConfigFileReader config) {
        super(driver, config);
    }

    public boolean isDisplayed() {
        return displayedHeading() != null;
    }

    public void waitUntilDisplayed() {
        try {
            wait.until(ignored -> displayedHeading());
        } catch (TimeoutException timeout) {
            throw new NoSuchElementException("The \"The Hotness\" section did not appear after expanding the "
                    + "left-hand menu (waited " + config.getExplicitWaitSeconds() + " seconds). "
                    + "Check the menu toggle and heading locators in BggHomePage / BggHotnessSection.", timeout);
        }
    }

    @Step("Check that The Hotness lists at least {minimum} games")
    public void assertListsGames(int minimum) {
        try {
            wait.until(ignored -> {
                WebElement heading = displayedHeading();
                if (heading == null) {
                    return null;
                }
                List<WebElement> containers = heading.findElements(
                        By.xpath("ancestor::*[count(.//" + GAME_LINK + ") >= " + minimum + "][1]"));
                if (containers.isEmpty()) {
                    return null;
                }
                return Boolean.TRUE;
            });
        } catch (TimeoutException timeout) {
            throw new AssertionError("The Hotness section does not list at least " + minimum + " games "
                    + "(waited " + config.getExplicitWaitSeconds() + " seconds).", timeout);
        }
    }

    @Step("Read the top {count} Hotness games with an upward trend from the live page")
    public List<HotnessGame> getTopRisingGames(int count) {
        try {
            return wait.until(ignored -> {
                List<HotnessGame> games = tryCollect(count);
                if (games.size() >= count) {
                    return games;
                }
                return null;
            });
        } catch (TimeoutException timeout) {
            throw new AssertionError("Expected " + count + " games with an upward trend in The Hotness, "
                    + "but could not find them. " + lastReport, timeout);
        }
    }

    private WebElement displayedHeading() {
        for (WebElement heading : driver.findElements(HEADING)) {
            if (isDisplayedSafely(heading)) {
                return heading;
            }
        }
        return null;
    }

    private List<HotnessGame> tryCollect(int count) {
        WebElement heading = displayedHeading();
        if (heading == null) {
            lastReport = "The Hotness heading is not visible.";
            return List.of();
        }
        List<WebElement> containers = heading.findElements(
                By.xpath("ancestor::*[count(.//" + GAME_LINK + ") >= " + count + "][1]"));
        if (containers.isEmpty()) {
            lastReport = "The Hotness heading is visible, but no enclosing element holds " + count
                    + " game links (the list may still be loading, or the markup differs).";
            return List.of();
        }
        WebElement container = containers.get(0);

        Map<String, HotnessGame> rising = new LinkedHashMap<>();
        Set<String> examined = new LinkedHashSet<>();
        StringBuilder report = new StringBuilder("Examined items (rank order): ");
        String firstItemHtml = "";

        for (WebElement link : container.findElements(GAME_LINKS_IN_ITEM)) {
            Optional<String> id = HotnessGame.idFromUrl(link.getAttribute("href"));
            if (id.isEmpty() || !examined.add(id.get())) {
                continue; // thumbnail and title links of one item share the same game id
            }
            WebElement item = itemOf(link, container);
            String name = resolveName(item, id.get());
            Trend trend = trendOf(item, name);
            if (examined.size() <= MAX_REPORTED_ITEMS) {
                report.append("[").append(id.get()).append(" ").append(name).append(" -> ").append(trend).append("] ");
            }
            if (firstItemHtml.isEmpty()) {
                firstItemHtml = abbreviate(item.getAttribute("outerHTML"));
            }
            if (trend == Trend.UP) {
                rising.put(id.get(), new HotnessGame(name, link.getAttribute("href")));
                if (rising.size() == count) {
                    break;
                }
            }
        }
        lastReport = report + "First item HTML: " + firstItemHtml;
        return new ArrayList<>(rising.values());
    }

    /** Largest ancestor of the link that still contains exactly one game: the list item. */
    private WebElement itemOf(WebElement link, WebElement container) {
        WebElement current = link;
        for (int depth = 0; depth < MAX_ITEM_DEPTH; depth++) {
            WebElement parent = current.findElement(By.xpath(".."));
            if (parent.equals(container) || containsSeveralGames(parent)) {
                break;
            }
            current = parent;
        }
        return current;
    }

    private boolean containsSeveralGames(WebElement element) {
        Set<String> ids = new LinkedHashSet<>();
        for (WebElement link : element.findElements(GAME_LINKS_IN_ITEM)) {
            HotnessGame.idFromUrl(link.getAttribute("href")).ifPresent(ids::add);
            if (ids.size() > 1) {
                return true;
            }
        }
        return false;
    }

    private String resolveName(WebElement item, String id) {
        for (WebElement link : item.findElements(GAME_LINKS_IN_ITEM)) {
            if (!HotnessGame.idFromUrl(link.getAttribute("href")).filter(id::equals).isPresent()) {
                continue;
            }
            String fullText = link.getText().trim();
            // BGG renders the rank badge inside the title link ("4 Kingdom Come: ..."); the link's own text is
            // the name. A wrong name also broke the removal of the name from the trend markers ("Rising Sun").
            // Used only when the rest is badge-sized, so "The <b>Castles</b> of Burgundy" stays whole.
            String ownText = valueOrEmpty((String) ((JavascriptExecutor) driver).executeScript(OWN_TEXT_SCRIPT, link));
            if (!ownText.isBlank() && fullText.contains(ownText)
                    && fullText.length() - ownText.length() <= MAX_BADGE_TEXT) {
                return ownText;
            }
            for (String candidate : List.of(fullText, valueOrEmpty(link.getAttribute("textContent")),
                    valueOrEmpty(link.getAttribute("title")), valueOrEmpty(link.getAttribute("aria-label")))) {
                if (!candidate.isBlank()) {
                    return candidate.trim();
                }
            }
        }
        return "game-" + id;
    }

    private Trend trendOf(WebElement item, String gameName) {
        Object raw = ((JavascriptExecutor) driver).executeScript(COLLECT_MARKERS_SCRIPT, item);
        // A game called "Rising Sun" or "Up Front" must not look like an upward trend.
        Pattern nameInText = Pattern.compile(Pattern.quote(gameName), Pattern.CASE_INSENSITIVE);
        List<String> markers = new ArrayList<>();
        if (raw instanceof List<?> values) {
            for (Object value : values) {
                markers.add(withoutGameName(nameInText, String.valueOf(value)));
            }
        }
        return TrendDetector.detect(markers, withoutGameName(nameInText, item.getText()));
    }

    private static String withoutGameName(Pattern gameName, String text) {
        Matcher matcher = gameName.matcher(text);
        return matcher.replaceAll(" ");
    }

    private static String valueOrEmpty(String value) {
        if (value == null) {
            return "";
        }
        return value;
    }

    private static String abbreviate(String html) {
        String value = valueOrEmpty(html).replaceAll("\\s+", " ");
        if (value.length() <= MAX_HTML_SNIPPET) {
            return value;
        }
        return value.substring(0, MAX_HTML_SNIPPET) + "...";
    }
}
