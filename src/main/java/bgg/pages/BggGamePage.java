package bgg.pages;

import dataProviders.ConfigFileReader;
import io.qameta.allure.Step;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.openqa.selenium.By;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import utils.XPaths;

public final class BggGamePage extends BggBasePage {
    private static final Logger log = LoggerFactory.getLogger(BggGamePage.class);

    private static final String CONTROL = "//*[self::button or self::a or @role='button']";
    /** Exact text first, then partial text. Never a bare a[href*='collection']: that is the profile menu link. */
    private static final List<By> ADD_TO_COLLECTION = List.of(
            By.xpath(CONTROL + "[" + XPaths.textEquals("add to collection") + "]"),
            By.xpath(CONTROL + "[" + XPaths.textContains("add to collection") + "]"),
            By.cssSelector("button[aria-label*='add to collection' i]"));
    private static final List<By> ALREADY_IN_COLLECTION = List.of(
            By.xpath(CONTROL + "[" + XPaths.anyOf(List.of(
                    XPaths.textContains("in collection"),
                    XPaths.textContains("in your collection"))) + "]"));
    private static final List<By> DIALOGS = List.of(
            By.xpath("//*[@role='dialog' or @aria-modal='true' or self::dialog]"));
    private static final List<String> CONFIRM_LABELS = List.of(
            "save", "add", "add to collection", "done", "ok", "confirm", "submit");

    private static final Duration DIALOG_APPEARS_WITHIN = Duration.ofSeconds(3);
    private static final Duration ADD_SETTLES_WITHIN = Duration.ofSeconds(5);

    public BggGamePage(WebDriver driver, ConfigFileReader config) {
        super(driver, config);
    }

    @Step("Open the game page {url}")
    public void open(String url) {
        driver.get(url);
        waitForCloudflare();
    }

    @Step("Add the game to the Collection")
    public void addToCollection() {
        waitForCloudflare();
        if (collectionState() == CollectionState.ALREADY_IN) {
            log.warn("The game is already in the Collection (left over from an earlier run?); nothing to add.");
            return;
        }
        clickFirstAvailable(ADD_TO_COLLECTION, "Add to Collection control");
        confirmIfDialogAppears();
        waitUntilAddSettles();
    }

    private enum CollectionState { CAN_ADD, ALREADY_IN }

    /**
     * Waits until the page shows one of the two controls. The game page loads the user's collection
     * status after the document itself: an immediate check could see neither control, and then waited
     * in vain for an "Add to Collection" button that a game already in the Collection never gets.
     */
    private CollectionState collectionState() {
        try {
            return wait.until(ignored -> {
                if (firstDisplayed(ADD_TO_COLLECTION) != null) {
                    return CollectionState.CAN_ADD;
                }
                if (firstDisplayed(ALREADY_IN_COLLECTION) != null) {
                    return CollectionState.ALREADY_IN;
                }
                return null;
            });
        } catch (TimeoutException neither) {
            throw new NoSuchElementException("Neither an \"Add to Collection\" nor an \"In Collection\" control "
                    + "appeared on the game page within " + config.getExplicitWaitSeconds() + " seconds. Current URL: "
                    + driver.getCurrentUrl(), neither);
        }
    }

    /** Some BGG layouts add at once, others open a dialog that has to be confirmed. */
    private void confirmIfDialogAppears() {
        WebElement dialog;
        try {
            dialog = new WebDriverWait(driver, DIALOG_APPEARS_WITHIN).until(ignored -> firstDisplayed(DIALOGS));
        } catch (TimeoutException noDialog) {
            return;
        }
        List<String> conditions = new ArrayList<>();
        for (String label : CONFIRM_LABELS) {
            conditions.add(XPaths.textEquals(label));
        }
        List<WebElement> buttons = dialog.findElements(By.xpath(".//button[" + XPaths.anyOf(conditions) + "]"));
        for (WebElement button : buttons) {
            if (isClickableSafely(button)) {
                click(button);
                // Wait for the dialog to close; navigating away now could cancel the pending request.
                try {
                    wait.until(ignored -> !isDisplayedSafely(dialog));
                } catch (TimeoutException stillOpen) {
                    log.warn("The dialog is still open after confirming.");
                }
                return;
            }
        }
        log.warn("A dialog appeared but it has no recognised confirm button; assuming the game was added directly.");
    }

    /** Do not navigate away while the add request is still in flight. */
    private void waitUntilAddSettles() {
        try {
            new WebDriverWait(driver, ADD_SETTLES_WITHIN).until(ignored -> {
                if (firstDisplayed(ALREADY_IN_COLLECTION) != null || firstDisplayed(ADD_TO_COLLECTION) == null) {
                    return Boolean.TRUE;
                }
                return null;
            });
        } catch (TimeoutException notConfirmed) {
            log.warn("The page did not visibly change after adding; the Collection check will confirm the result.");
        }
    }
}
