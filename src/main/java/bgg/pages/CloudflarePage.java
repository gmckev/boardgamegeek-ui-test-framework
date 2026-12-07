package bgg.pages;

import io.qameta.allure.Allure;
import java.time.Duration;
import java.util.List;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.NoSuchSessionException;
import org.openqa.selenium.NoSuchWindowException;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.remote.UnreachableBrowserException;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import utils.CloudflareMarkers;

/**
 * Detects a Cloudflare human-verification interstitial and waits for a person to complete it in
 * the visible browser. This class never solves or bypasses the challenge.
 */
public final class CloudflarePage {
    private static final Logger log = LoggerFactory.getLogger(CloudflarePage.class);

    private static final By CHALLENGE_FRAME = By.cssSelector(
            "iframe[src*='challenges.cloudflare.com'], iframe[title*='Cloudflare' i]");
    private static final By CHALLENGE_CONTAINER = By.cssSelector(
            ".cf-turnstile, #challenge-running, #challenge-stage, #cf-challenge-running, #challenge-form");

    private final WebDriver driver;
    private final int timeoutSeconds;
    private final int detectionGraceSeconds;

    public CloudflarePage(WebDriver driver, int timeoutSeconds, int detectionGraceSeconds) {
        this.driver = driver;
        this.timeoutSeconds = timeoutSeconds;
        this.detectionGraceSeconds = detectionGraceSeconds;
    }

    /**
     * Gives a challenge that renders late a short grace period to appear, then waits for it to be
     * completed. Use once after the first navigation; costs up to the grace period when there is none.
     */
    public void waitIfChallengeAppears() {
        try {
            new WebDriverWait(driver, Duration.ofSeconds(detectionGraceSeconds))
                    .until(ignored -> challengeOrNull());
        } catch (TimeoutException noChallenge) {
            return;
        }
        waitUntilCleared();
    }

    /** Immediate re-check before an interaction; returns at once when no challenge is shown. */
    public void waitIfChallengePresent() {
        if (isChallengeVisible(false)) {
            waitUntilCleared();
        }
    }

    private Boolean challengeOrNull() {
        if (isChallengeVisible(false)) {
            return Boolean.TRUE;
        }
        return null;
    }

    private void waitUntilCleared() {
        log.warn("Cloudflare human verification detected. Complete it manually in the visible browser. "
                + "Waiting up to {} seconds. Current URL: {}", timeoutSeconds, safeCurrentUrl());
        try {
            new WebDriverWait(driver, Duration.ofSeconds(timeoutSeconds))
                    .until(ignored -> !isChallengeVisible(true) && isDocumentReady());
        } catch (TimeoutException timeout) {
            throw new IllegalStateException(
                    "Cloudflare verification is still visible after " + timeoutSeconds
                            + " seconds. Complete the verification manually in the browser window. "
                            + "If Safari displays its automation-session warning, choose 'Continue session' first.",
                    timeout);
        }
        log.info("Cloudflare challenge is no longer visible and the document is ready. URL: {}", safeCurrentUrl());
        Allure.step("Cloudflare verification completed (manually)");
    }

    /**
     * @param assumeWhenUnknown result when the DOM is briefly inaccessible during a navigation
     */
    private boolean isChallengeVisible(boolean assumeWhenUnknown) {
        try {
            if (CloudflareMarkers.isChallengeTitle(driver.getTitle())) {
                return true;
            }
            if (hasVisibleElement(CHALLENGE_FRAME) || hasVisibleElement(CHALLENGE_CONTAINER)) {
                return true;
            }
            return CloudflareMarkers.isChallengeBodyText(readBodyText());
        } catch (NoSuchSessionException | NoSuchWindowException | UnreachableBrowserException browserGone) {
            // The browser was closed: fail now instead of "waiting for verification" for minutes.
            throw browserGone;
        } catch (RuntimeException navigationInProgress) {
            return assumeWhenUnknown;
        }
    }

    private boolean hasVisibleElement(By locator) {
        List<WebElement> elements = driver.findElements(locator);
        for (WebElement element : elements) {
            try {
                if (element.isDisplayed()) {
                    return true;
                }
            } catch (StaleElementReferenceException ignored) {
                // The challenge can replace its iframe/container while refreshing.
            }
        }
        return false;
    }

    private String readBodyText() {
        try {
            WebElement body = driver.findElement(By.tagName("body"));
            if (body.isDisplayed()) {
                return body.getText();
            }
        } catch (NoSuchElementException | StaleElementReferenceException ignored) {
            // During navigation the body may not be available yet.
        }
        return "";
    }

    private boolean isDocumentReady() {
        try {
            Object state = ((JavascriptExecutor) driver).executeScript("return document.readyState");
            return "complete".equals(state);
        } catch (NoSuchSessionException | NoSuchWindowException | UnreachableBrowserException browserGone) {
            throw browserGone;
        } catch (RuntimeException navigationInProgress) {
            return false;
        }
    }

    private String safeCurrentUrl() {
        try {
            return driver.getCurrentUrl();
        } catch (RuntimeException ignored) {
            return "<navigation in progress>";
        }
    }
}
