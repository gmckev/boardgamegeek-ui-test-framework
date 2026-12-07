package tests;

import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.Scenario;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import dataProviders.ConfigFileReader;
import managers.FileReaderManager;
import sharedContext.TestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Scenario lifecycle: capture screenshot and page source on failure, then close browser. */
public final class Hooks {
    private static final Logger log = LoggerFactory.getLogger(Hooks.class);
    private final TestContext context;

    public Hooks(TestContext context) {
        this.context = context;
    }

    @Before
    public void beforeScenario(Scenario scenario) {
        ConfigFileReader config = FileReaderManager.getInstance().getConfigReader();
        log.info("Scenario started: {} {}", scenario.getName(), scenario.getSourceTagNames());
        String runConfiguration = "Browser: " + config.getBrowser()
                + "\nTest user from: " + config.describeCredentialsSource()
                + "\nTest selection: " + config.describeTestSelection()
                + "\nSite: " + config.getBggBaseUrl();
        log.info("Run configuration - {}", runConfiguration.replace('\n', ' '));
        scenario.attach(runConfiguration, "text/plain", "Run configuration");
    }

    @After
    public void afterScenario(Scenario scenario) {
        try {
            if (scenario.isFailed() && context.getWebDriverManager().isDriverStarted()) {
                var driver = context.getWebDriverManager().getDriver();
                if (driver instanceof TakesScreenshot screenshotDriver) {
                    byte[] screenshot = screenshotDriver.getScreenshotAs(OutputType.BYTES);
                    scenario.attach(screenshot, "image/png", "failure-" + scenario.getName());
                }
                try {
                    scenario.attach(driver.getPageSource(), "text/html", "page-source-" + scenario.getName());
                } catch (RuntimeException pageSourceFailure) {
                    log.warn("Could not attach page source", pageSourceFailure);
                }
                log.error("Scenario failed: {}. URL: {}", scenario.getName(), driver.getCurrentUrl());
            }
        } catch (RuntimeException diagnosticFailure) {
            log.warn("Could not capture failure diagnostics", diagnosticFailure);
        } finally {
            context.getWebDriverManager().closeDriver();
            log.info("Scenario finished: {}", scenario.getName());
        }
    }
}
