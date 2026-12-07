package bgg.pages;

import dataProviders.ConfigFileReader;
import io.qameta.allure.Step;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.openqa.selenium.By;
import org.openqa.selenium.Keys;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import utils.XPaths;

public final class BggLoginPage extends BggBasePage {
    private static final List<By> LOGIN_LINKS = List.of(
            By.xpath("//*[self::a or self::button or @role='button'][" + XPaths.anyOf(List.of(
                    XPaths.textContains("sign in"),
                    XPaths.textContains("log in"),
                    XPaths.textContains("login"))) + "]"),
            By.cssSelector("a[href*='login' i]"),
            By.cssSelector("button[aria-label*='sign in' i], button[aria-label*='log in' i]"));
    private static final List<By> USER_FIELDS = List.of(
            By.name("username"),
            By.id("username"),
            By.cssSelector("input[autocomplete='username']"),
            By.cssSelector("input[name*='user' i]"));
    private static final List<By> PASSWORD_FIELDS = List.of(
            By.name("password"),
            By.id("password"),
            By.cssSelector("input[autocomplete='current-password']"),
            By.cssSelector("input[type='password']"));

    /** Relative to the login form / dialog. Text first, then a typed submit control. */
    private static final List<By> SIGN_IN_BUTTONS = List.of(
            By.xpath(".//*[self::button or self::input or @role='button'][" + XPaths.anyOf(List.of(
                    XPaths.textEquals("sign in"),
                    XPaths.textEquals("log in"),
                    XPaths.textEquals("login"),
                    XPaths.lower("@value") + "='sign in'",
                    XPaths.lower("@value") + "='log in'",
                    XPaths.lower("@aria-label") + "='sign in'",
                    XPaths.lower("@aria-label") + "='log in'")) + "]"),
            By.xpath(".//*[self::button or self::input or @role='button'][" + XPaths.anyOf(List.of(
                    XPaths.textContains("sign in"),
                    XPaths.textContains("log in"))) + "]"),
            By.xpath(".//button[@type='submit'] | .//input[@type='submit']"));
    /** A "Sign in" offer in the page header; it disappears once the user is signed in. */
    private static final List<By> SIGN_IN_OFFERS = List.of(
            By.xpath("//*[self::a or self::button or @role='button'][" + XPaths.anyOf(List.of(
                    XPaths.textEquals("sign in"),
                    XPaths.textEquals("log in"))) + "]"));
    private static final Duration FORM_OPENS_WITHIN = Duration.ofSeconds(5);
    private static final int MAX_FORM_OPEN_CLICKS = 3;
    private static final int MAX_SUBMITS = 3;
    private static final Logger log = LoggerFactory.getLogger(BggLoginPage.class);

    public BggLoginPage(WebDriver driver, ConfigFileReader config) {
        super(driver, config);
    }

    @Step("Sign in as the test user")
    public void login() {
        String username = config.getBggUsername();
        String password = config.getBggPassword();
        if (username.isBlank() || password.isBlank()) {
            throw new IllegalStateException(config.missingCredentialsHelp());
        }
        if (config.areCredentialsInCommittedFile()) {
            log.warn("The BGG password is read from {}, which is committed to git. Move bgg.username / "
                    + "bgg.password to {}.", ConfigFileReader.CONFIG_RESOURCE, ConfigFileReader.DEFAULT_CREDENTIALS_FILE);
        }
        waitForCloudflare();
        openLoginForm();
        fillAndSubmit(username, password);
    }

    @Step("Check that the user is signed in")
    public void assertSignedIn() {
        waitForCloudflare();
        try {
            wait.until(ignored -> !anyDisplayed(PASSWORD_FIELDS) && !anyDisplayed(SIGN_IN_OFFERS));
        } catch (TimeoutException stillSignedOut) {
            throw new AssertionError("The user does not look signed in: a login form or a \"Sign in\" control "
                    + "is still visible. Current URL: " + driver.getCurrentUrl(), stillSignedOut);
        }
    }

    /**
     * Opens the login form and keeps at it while cookie windows get in the way: a window that appears
     * a few seconds after the page swallows the click on "Sign in", so the click is repeated once the
     * window is gone (closed by the test, or by a person when the test does not recognise it).
     */
    private void openLoginForm() {
        long deadline = deadline();
        long lastClick = 0;
        int clicks = 0;
        boolean reported = false;
        while (!(anyDisplayed(USER_FIELDS) && anyDisplayed(PASSWORD_FIELDS))) {
            waitForCloudflare();
            consent.dismissIfShown();
            boolean dueForClick = clicks == 0 || System.nanoTime() - lastClick > FORM_OPENS_WITHIN.toNanos();
            WebElement link = firstClickable(LOGIN_LINKS);
            if (dueForClick && link != null && clicks < MAX_FORM_OPEN_CLICKS) {
                try {
                    String blocker = describeBlocker(link);
                    if (blocker == null) {
                        click(link);
                        clicks++;
                        lastClick = System.nanoTime();
                    } else if (!reported) {
                        reportCoveredBy("Sign in control", blocker);
                        reported = true;
                    }
                } catch (StaleElementReferenceException rerendered) {
                    // The header was re-rendered; the link is looked up again on the next poll.
                }
            }
            failIfPast(deadline, "The login form did not open (clicked \"Sign in\" " + clicks + " time(s)).");
            pause(POLL_MILLIS);
        }
    }

    /**
     * Fills the form and submits it until it disappears. A submit is repeated only when something
     * interfered with the previous one (a cookie window was closed, or the form was covered) - never
     * just because the form is still there, which usually means wrong credentials.
     */
    private void fillAndSubmit(String username, String password) {
        long deadline = deadline();
        long noInterferenceDeadline = Long.MAX_VALUE;
        int submits = 0;
        boolean submitDue = true;
        boolean reported = false;
        while (true) {
            waitForCloudflare();
            if (consent.dismissIfShown() > 0 && submits > 0) {
                submitDue = true;
            }
            WebElement passwordField = firstDisplayed(PASSWORD_FIELDS);
            WebElement userField = firstDisplayed(USER_FIELDS);
            if (passwordField == null && userField == null) {
                if (submits > 0) {
                    return; // the form is gone: signed in
                }
                openLoginForm(); // a window or a redirect closed the form before it was submitted
                continue;
            }
            try {
                String blocker = null;
                if (passwordField != null) {
                    blocker = describeBlocker(passwordField);
                }
                if (blocker != null) {
                    if (!reported) {
                        reportCoveredBy("login form", blocker);
                        reported = true;
                    }
                    submitDue = submits > 0 || submitDue; // whatever was sent may have been swallowed
                    noInterferenceDeadline = Long.MAX_VALUE;
                } else if (submitDue && passwordField != null && submits < MAX_SUBMITS) {
                    fillIfNeeded(userField, username, "username field");
                    fillIfNeeded(passwordField, password, "password field");
                    submit(passwordField);
                    submits++;
                    submitDue = false;
                    noInterferenceDeadline = System.nanoTime() + waitTimeout().toNanos();
                } else if (System.nanoTime() > noInterferenceDeadline) {
                    throw new IllegalStateException("BoardGameGeek login did not complete: the login form is "
                            + "still visible after Sign in. Check the credentials and any message displayed by BGG.");
                }
            } catch (StaleElementReferenceException rerendered) {
                // The form was re-rendered while it was being filled; its fields are found again on the next
                // poll and fillIfNeeded only retypes what is missing. Nothing was submitted yet.
            }
            failIfPast(deadline, "BoardGameGeek login did not complete within "
                    + config.getManualActionTimeoutSeconds() + " seconds (" + submits + " submit(s)).");
            pause(POLL_MILLIS);
        }
    }

    private void fillIfNeeded(WebElement field, String value, String description) {
        if (field == null) {
            return;
        }
        String current;
        try {
            current = field.getDomProperty("value");
        } catch (StaleElementReferenceException rerendered) {
            current = null;
        }
        if (!Objects.equals(current, value)) {
            type(field, value, description);
        }
    }

    /** Clicks the form's own "Sign in" button; never "the first button" (that was the show-password icon). */
    private void submit(WebElement passwordField) {
        WebElement button = firstDisplayedIn(loginScope(passwordField), SIGN_IN_BUTTONS);
        if (button != null && isClickableSafely(button)) {
            log.info("Submitting the login form");
            click(button);
        } else {
            log.info("No Sign in button found in the login form; pressing Enter");
            passwordField.sendKeys(Keys.ENTER);
        }
    }

    private long deadline() {
        return System.nanoTime() + Duration.ofSeconds(config.getManualActionTimeoutSeconds()).toNanos();
    }

    private Duration waitTimeout() {
        return Duration.ofSeconds(config.getExplicitWaitSeconds());
    }

    private void failIfPast(long deadline, String message) {
        if (System.nanoTime() > deadline) {
            throw new IllegalStateException(message);
        }
    }

    /** The login form, or the dialog it is in, or the whole page as a last resort. */
    private WebElement loginScope(WebElement passwordField) {
        for (String axis : List.of("ancestor::form[1]",
                "ancestor::*[@role='dialog' or @aria-modal='true' or self::dialog][1]")) {
            List<WebElement> found = passwordField.findElements(By.xpath(axis));
            if (!found.isEmpty()) {
                return found.get(0);
            }
        }
        return driver.findElement(By.tagName("body"));
    }

    private WebElement firstDisplayedIn(WebElement scope, List<By> locators) {
        for (By locator : locators) {
            for (WebElement element : scope.findElements(locator)) {
                if (isDisplayedSafely(element)) {
                    return element;
                }
            }
        }
        return null;
    }
}
