package runners;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectPackages;
import org.junit.platform.suite.api.Suite;

/**
 * The single entry point for the Cucumber scenarios.
 *
 * <p>It selects every feature file under {@code src/test/resources/features}. WHICH scenarios run is
 * configured in {@code src/test/resources/junit-platform.properties} ({@code cucumber.filter.tags},
 * {@code cucumber.features}) and can be overridden with {@code -D}. Test selection is deliberately not
 * set here: values in these annotations cannot be overridden from the command line.
 */
@Suite
@IncludeEngines("cucumber")
@SelectPackages("features")
@ConfigurationParameter(key = "cucumber.glue", value = "tests")
@ConfigurationParameter(key = "cucumber.publish.quiet", value = "true")
@ConfigurationParameter(
        key = "cucumber.plugin",
        value = "pretty,io.qameta.allure.cucumber7jvm.AllureCucumber7Jvm,"
                + "html:target/cucumber-report.html,json:target/cucumber-report.json")
public class TestRunner {
}
