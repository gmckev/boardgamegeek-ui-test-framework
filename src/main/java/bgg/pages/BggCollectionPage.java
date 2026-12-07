package bgg.pages;

import bgg.model.HotnessGame;
import dataProviders.ConfigFileReader;
import io.qameta.allure.Step;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.openqa.selenium.By;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import utils.XPaths;

public final class BggCollectionPage extends BggBasePage {
    private static final Logger log = LoggerFactory.getLogger(BggCollectionPage.class);

    /** Signed in, BGG lists "Collection" in the profile menu behind the avatar button, hidden until it opens. */
    private static final List<By> PROFILE_MENU_TOGGLES = List.of(
            By.cssSelector("button.avatar-dropdown__btn"),
            By.xpath("//*[self::button or @role='button'][" + XPaths.textContains("profile menu") + "]"),
            By.cssSelector("button[aria-label*='profile' i], button[aria-label*='account menu' i]"));
    private static final Duration MENU_OPENS_WITHIN = Duration.ofSeconds(5);
    /**
     * The Collection page also shows The Hotness in a sidebar - the very games this test selects - so a
     * game counts as collected only when it is linked from the collection table itself.
     */
    private static final String COLLECTION_TABLE = "#collectionitems";

    public BggCollectionPage(WebDriver driver, ConfigFileReader config) {
        super(driver, config);
    }

    @Step("Open the Collection in the user's profile")
    public void openProfileCollection() {
        waitForCloudflare();
        // Links are matched by the user's own name: a bare a[href*='/user/'] can be anyone's (authors, posters).
        String user = encode(config.getBggUsername());
        List<By> collectionLinks = List.of(linksToPath("/collection/user/" + user));
        List<By> profileLinks = List.of(linksToPath("/user/" + user));

        if (firstDisplayed(collectionLinks) == null && firstClickable(PROFILE_MENU_TOGGLES) != null) {
            clickFirstAvailable(PROFILE_MENU_TOGGLES, "profile menu (avatar button)");
            waitUntilAnyDisplayed(collectionLinks, MENU_OPENS_WITHIN);
        }
        if (firstDisplayed(collectionLinks) != null) {
            clickFirstAvailable(collectionLinks, "Collection link in the profile menu");
        } else if (firstDisplayed(profileLinks) != null) {
            clickFirstAvailable(profileLinks, "profile link");
            waitForCloudflare();
            clickFirstAvailable(collectionLinks, "Collection link on the profile page");
        } else {
            String directUrl = trimTrailingSlash(config.getBggBaseUrl()) + "/collection/user/" + user;
            log.warn("No profile menu or Collection link was found in the UI; opening {} directly.", directUrl);
            driver.get(directUrl);
        }
        waitForCloudflare();
        try {
            wait.until(ignored -> driver.getCurrentUrl().contains("/collection"));
        } catch (TimeoutException notOpened) {
            throw new AssertionError("The Collection page did not open. Current URL: " + driver.getCurrentUrl(),
                    notOpened);
        }
    }

    @Step("Check that the Collection contains the selected games")
    public void assertContainsAll(List<HotnessGame> games) {
        try {
            wait.until(ignored -> missingFrom(games).isEmpty());
        } catch (TimeoutException timeout) {
            List<String> missing = new ArrayList<>();
            for (HotnessGame game : missingFrom(games)) {
                missing.add(game.name() + " (id " + game.id() + ")");
            }
            String hint = "";
            if (driver.findElements(By.cssSelector(COLLECTION_TABLE)).isEmpty()) {
                hint = " The page has no collection table (" + COLLECTION_TABLE + "): the Collection is empty, "
                        + "or BGG changed the markup of the Collection page.";
            }
            throw new AssertionError("These games were not found in the Collection: " + missing + "." + hint,
                    timeout);
        }
    }

    private void waitUntilAnyDisplayed(List<By> locators, Duration timeout) {
        try {
            new WebDriverWait(driver, timeout).until(ignored -> firstDisplayed(locators));
        } catch (TimeoutException notShown) {
            // The caller falls back to the next way of reaching the Collection.
        }
    }

    private List<HotnessGame> missingFrom(List<HotnessGame> games) {
        List<HotnessGame> missing = new ArrayList<>();
        for (HotnessGame game : games) {
            if (driver.findElements(linkTo(game.id())).isEmpty()) {
                missing.add(game);
            }
        }
        return missing;
    }

    /**
     * A link to the game inside the collection table. Matches the id exactly: a plain
     * a[href*='/boardgame/123'] would also match game 1234 or 12345.
     */
    private static By linkTo(String id) {
        String inTable = COLLECTION_TABLE + " ";
        return By.cssSelector(
                inTable + "a[href*='/boardgame/" + id + "/'], " + inTable + "a[href$='/boardgame/" + id + "'], "
                        + inTable + "a[href*='/boardgameexpansion/" + id + "/'], "
                        + inTable + "a[href$='/boardgameexpansion/" + id + "']");
    }

    /**
     * Links to exactly this path, optionally followed by '/', '?' or '#'. A plain href*='/user/bob'
     * would also match the links of another user called "bobby".
     */
    private static By linksToPath(String path) {
        return By.cssSelector("a[href$='" + path + "' i], a[href*='" + path + "/' i], "
                + "a[href*='" + path + "?' i], a[href*='" + path + "#' i]");
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String trimTrailingSlash(String url) {
        if (url.endsWith("/")) {
            return url.substring(0, url.length() - 1);
        }
        return url;
    }
}
