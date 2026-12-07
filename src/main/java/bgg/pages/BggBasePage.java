package bgg.pages;

import dataProviders.ConfigFileReader;
import io.qameta.allure.Allure;
import java.time.Duration;
import java.util.List;
import org.openqa.selenium.By;
import org.openqa.selenium.ElementNotInteractableException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Shared explicit-wait and interaction helpers for BoardGameGeek page objects. */
public abstract class BggBasePage {
    private static final Logger log = LoggerFactory.getLogger(BggBasePage.class);
    protected static final long POLL_MILLIS = 300;

    protected final WebDriver driver;
    protected final ConfigFileReader config;
    protected final WebDriverWait wait;
    private final CloudflarePage cloudflare;
    protected final CookieConsentBanner consent;

    /**
     * Null when the element can receive input; otherwise a short description of what covers it.
     * A modal dialog (showModal) or an "inert" page makes everything behind it non-interactable
     * while it still counts as "displayed" - that is the "element not interactable" case.
     */
    static final String BLOCKER_SCRIPT = """
            const el = arguments[0];
            el.scrollIntoView({block: 'center', inline: 'nearest'});
            const r = el.getBoundingClientRect();
            if (r.width === 0 || r.height === 0) { return 'the element has no size (it is hidden)'; }
            const snippet = node => {
              const box = node.closest('dialog, [role=dialog], [role=alertdialog], [aria-modal=true]') || node;
              const html = (box.outerHTML || String(box)).replace(/\\s+/g, ' ');
              return html.length > 700 ? html.substring(0, 700) + '...' : html;
            };
            for (const d of document.querySelectorAll('dialog')) {
              let modal = false;
              try { modal = d.matches(':modal'); } catch (e) { modal = false; }
              if (modal && !d.contains(el)) { return 'modal dialog: ' + snippet(d); }
            }
            const inert = el.closest('[inert]');
            if (inert) { return 'the page is inert (a dialog is open): ' + snippet(inert); }
            const top = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
            if (top && top !== el && !el.contains(top) && !top.contains(el)
                && !(top.tagName === 'LABEL' && top.control === el)) {
              return 'covered by: ' + snippet(top);
            }
            return null;
            """;

    protected BggBasePage(WebDriver driver, ConfigFileReader config) {
        this.driver = driver;
        this.config = config;
        this.wait = new WebDriverWait(driver, Duration.ofSeconds(config.getExplicitWaitSeconds()));
        this.wait.ignoring(StaleElementReferenceException.class);
        this.cloudflare = new CloudflarePage(driver, config.getCloudflareTimeoutSeconds(),
                config.getCloudflareDetectionGraceSeconds());
        this.consent = new CookieConsentBanner(driver, config);
    }

    /** Use right after the first navigation: a late-rendering challenge gets a grace period. */
    protected void waitForCloudflareToAppear() {
        cloudflare.waitIfChallengeAppears();
    }

    /** Cheap check before an interaction or after a later navigation; returns at once if clear. */
    protected void waitForCloudflare() {
        cloudflare.waitIfChallengePresent();
    }

    protected boolean isDisplayedSafely(WebElement element) {
        try {
            return element.isDisplayed();
        } catch (StaleElementReferenceException ignored) {
            return false;
        }
    }

    /** Displayed and enabled; false when the element was re-rendered between the two checks. */
    protected boolean isClickableSafely(WebElement element) {
        try {
            return element.isDisplayed() && element.isEnabled();
        } catch (StaleElementReferenceException ignored) {
            return false;
        }
    }

    /** First displayed element over ALL locators, or null. Locator order is the preference order. */
    protected WebElement firstDisplayed(List<By> locators) {
        for (By locator : locators) {
            for (WebElement element : driver.findElements(locator)) {
                if (isDisplayedSafely(element)) {
                    return element;
                }
            }
        }
        return null;
    }

    protected boolean anyDisplayed(List<By> locators) {
        return firstDisplayed(locators) != null;
    }

    protected WebElement firstClickable(List<By> locators) {
        for (By locator : locators) {
            for (WebElement element : driver.findElements(locator)) {
                if (isClickableSafely(element)) {
                    return element;
                }
            }
        }
        return null;
    }

    /**
     * Polls all locator variants together until one shows up. The previous implementation waited
     * for the whole timeout on the first variant, so the remaining variants were never tried.
     */
    protected WebElement waitForFirstDisplayed(List<By> locators, String description) {
        try {
            return wait.until(ignored -> firstDisplayed(locators));
        } catch (TimeoutException timeout) {
            throw new NoSuchElementException("Could not find a visible " + description + " within "
                    + config.getExplicitWaitSeconds() + " seconds", timeout);
        }
    }

    protected void clickFirstAvailable(List<By> locators, String description) {
        try {
            wait.until(ignored -> {
                WebElement element = firstClickable(locators);
                if (element == null) {
                    return null;
                }
                click(element);
                return Boolean.TRUE;
            });
        } catch (TimeoutException timeout) {
            throw new NoSuchElementException("Could not find a clickable control: " + description
                    + " (waited " + config.getExplicitWaitSeconds() + " seconds)", timeout);
        }
    }

    /**
     * Regular click. When something covers the element, cookie/consent windows are dismissed and the
     * click is retried; a JavaScript click is the last resort.
     */
    protected void click(WebElement element) {
        try {
            element.click();
            return;
        } catch (ElementNotInteractableException covered) {
            // ElementClickInterceptedException is a subclass: an overlay received the click.
            if (consent.dismissIfShown() > 0) {
                try {
                    element.click();
                    return;
                } catch (ElementNotInteractableException stillCovered) {
                    // fall through to the JavaScript click
                }
            }
        }
        log.warn("The click was blocked ({}); using a JavaScript click", describeBlocker(element));
        ((JavascriptExecutor) driver).executeScript(
                "arguments[0].scrollIntoView({block: 'center'}); arguments[0].click();", element);
    }

    /**
     * Types into a field. A consent window that opens late (for example together with the login form)
     * blocks the page; it is dismissed and typing is retried once.
     */
    protected void type(WebElement field, String text, String description) {
        waitUntilInteractable(field, description);
        try {
            field.clear();
            field.sendKeys(text);
        } catch (ElementNotInteractableException blocked) {
            log.warn("Typing into the {} was blocked; dismissing consent windows and retrying", description);
            consent.dismissIfShown();
            waitUntilInteractable(field, description);
            field.clear();
            field.sendKeys(text);
        }
    }

    /**
     * Waits until nothing covers the element. Cookie/consent windows are closed automatically; a window
     * the test does not recognise is reported (log + Allure attachment) and a person may close it
     * manually - the test then continues on its own.
     */
    protected void waitUntilInteractable(WebElement element, String description) {
        long deadline = System.nanoTime() + Duration.ofSeconds(config.getManualActionTimeoutSeconds()).toNanos();
        boolean reported = false;
        while (true) {
            String blocker = describeBlocker(element);
            if (blocker == null) {
                return;
            }
            if (consent.dismissIfShown() > 0 && System.nanoTime() < deadline) {
                continue;
            }
            if (!reported) {
                reportCoveredBy(description, blocker);
                reported = true;
            }
            if (System.nanoTime() >= deadline) {
                throw new IllegalStateException("The " + description + " is still covered after "
                        + config.getManualActionTimeoutSeconds() + " seconds by: " + blocker);
            }
            pause(POLL_MILLIS);
        }
    }

    protected void reportCoveredBy(String description, String blocker) {
        log.warn("The {} is covered by a window the test does not recognise. Close it manually in the browser - "
                + "the test waits up to {} seconds and then continues. Blocker: {}",
                description, config.getManualActionTimeoutSeconds(), blocker);
        // Allure 3 renamed addAttachment(...) to attachment(...); text/plain (.txt) is the default type.
        Allure.attachment("Window covering the " + description, blocker);
    }

    protected static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting", interrupted);
        }
    }

    /**
     * Null when nothing covers the element, otherwise what covers it. A re-rendered element is not a
     * blocker: {@link StaleElementReferenceException} propagates so the caller looks the element up
     * again (reporting it as "covered" made waitUntilInteractable wait the whole manual-action timeout
     * for a window that did not exist).
     */
    protected String describeBlocker(WebElement element) {
        Object result = ((JavascriptExecutor) driver).executeScript(BLOCKER_SCRIPT, element);
        if (result == null) {
            return null;
        }
        return result.toString();
    }
}
