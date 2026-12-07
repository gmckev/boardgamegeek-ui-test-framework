package managers;

import dataProviders.ConfigFileReader;
import enums.DriverType;
import java.io.IOException;
import java.time.Duration;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.safari.SafariDriver;
import org.openqa.selenium.safari.SafariOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Scenario-scoped WebDriver lifecycle. Selenium Manager resolves the Chrome driver.
 *
 * <p>Chrome is started first without Selenium so that the Cloudflare human verification can be
 * completed manually; ChromeDriver then attaches to that running browser.
 */
public final class WebDriverManager {
    private static final Logger log = LoggerFactory.getLogger(WebDriverManager.class);
    private WebDriver driver;
    private AttachedChromeSession chromeSession;

    public synchronized WebDriver getDriver() {
        if (driver == null) {
            ConfigFileReader config = FileReaderManager.getInstance().getConfigReader();
            DriverType browser = config.getBrowser();
            // Read before the browser starts: a bad value must not leave a running browser behind.
            Duration pageLoadTimeout = Duration.ofSeconds(config.getPageLoadTimeoutSeconds());
            Duration scriptTimeout = Duration.ofSeconds(config.getScriptTimeoutSeconds());
            log.info("Starting {} browser", browser);
            WebDriver created = switch (browser) {
                case CHROME -> startChrome(config);
                case SAFARI -> startSafari(config);
            };
            try {
                created.manage().timeouts().implicitlyWait(Duration.ZERO);
                created.manage().timeouts().pageLoadTimeout(pageLoadTimeout);
                created.manage().timeouts().scriptTimeout(scriptTimeout);
                if (browser == DriverType.SAFARI && config.isMaximized()) {
                    // Chrome is maximized by its --start-maximized launch flag instead.
                    created.manage().window().maximize();
                }
            } catch (RuntimeException setupFailed) {
                // `driver` is still null, so closeDriver() would never quit this session.
                quitQuietly(created);
                closeChromeSession();
                throw setupFailed;
            }
            driver = created;
        }
        return driver;
    }

    private static void quitQuietly(WebDriver session) {
        try {
            session.quit();
        } catch (RuntimeException exception) {
            log.warn("Unable to close browser cleanly", exception);
        }
    }

    private WebDriver startChrome(ConfigFileReader config) {
        try {
            chromeSession = AttachedChromeSession.launch(config);
            chromeSession.waitForHumanVerification(Duration.ofSeconds(config.getCloudflareTimeoutSeconds()));
            ChromeOptions options = new ChromeOptions();
            options.setExperimentalOption("debuggerAddress", chromeSession.debuggerAddress());
            log.info("Attaching ChromeDriver to the running browser at {}", chromeSession.debuggerAddress());
            return new ChromeDriver(options);
        } catch (IOException exception) {
            closeChromeSession();
            throw new IllegalStateException("Failed to launch Chrome: " + exception.getMessage(), exception);
        } catch (RuntimeException exception) {
            // Never leave an orphaned Chrome behind when launching or attaching fails.
            closeChromeSession();
            throw exception;
        }
    }

    private WebDriver startSafari(ConfigFileReader config) {
        if (config.isHeadless()) {
            throw new IllegalArgumentException("Safari does not support headless mode through Apple's safaridriver.");
        }
        return new SafariDriver(new SafariOptions());
    }

    public synchronized void closeDriver() {
        WebDriver current = driver;
        driver = null;
        if (current != null) {
            quitQuietly(current);
            log.info("Browser session closed");
        }
        closeChromeSession();
    }

    private void closeChromeSession() {
        AttachedChromeSession session = chromeSession;
        chromeSession = null;
        if (session != null) {
            session.close();
        }
    }

    public synchronized boolean isDriverStarted() {
        return driver != null;
    }
}
