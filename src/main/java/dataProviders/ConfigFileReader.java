package dataProviders;

import enums.DriverType;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * Run configuration.
 *
 * <ul>
 *   <li>{@code junit-platform.properties} (classpath) - browser, timeouts, test selection. JUnit and
 *       Cucumber read the same file, so the tags / feature files configured there need no extra code.</li>
 *   <li>{@code config/credentials.properties} (file system, git-ignored) - the test user.</li>
 * </ul>
 * A JVM system property ({@code -Dkey=value}) always wins, exactly as it does for JUnit and Cucumber.
 */
public final class ConfigFileReader {
    public static final String CONFIG_RESOURCE = "junit-platform.properties";
    public static final String CREDENTIALS_FILE_PROPERTY = "credentials.file";
    public static final String DEFAULT_CREDENTIALS_FILE = "config/credentials.properties";

    private static final String USERNAME_KEY = "bgg.username";
    private static final String PASSWORD_KEY = "bgg.password";
    private static final String USERNAME_ENV = "BGG_USERNAME";
    private static final String PASSWORD_ENV = "BGG_PASSWORD";

    private final Properties settings;
    private final Path credentialsFile;
    private final Properties credentials;

    public ConfigFileReader() {
        this.settings = loadClasspathResource(CONFIG_RESOURCE);
        this.credentialsFile = Path.of(System.getProperty(CREDENTIALS_FILE_PROPERTY, DEFAULT_CREDENTIALS_FILE))
                .toAbsolutePath()
                .normalize();
        this.credentials = loadOptionalFile(credentialsFile);
    }

    // ---- generic access -------------------------------------------------------------------------

    /** Value of {@code key}: system property, then the configuration file; empty when neither has it. */
    public Optional<String> find(String key) {
        String value = System.getProperty(key, settings.getProperty(key));
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value.trim());
    }

    public String get(String key, String fallback) {
        return find(key).orElse(fallback);
    }

    /** Boolean.parseBoolean would silently turn a typo such as "ture" into false. */
    public boolean getBoolean(String key, boolean fallback) {
        Optional<String> value = find(key);
        if (value.isEmpty()) {
            return fallback;
        }
        if (value.get().equalsIgnoreCase("true")) {
            return true;
        }
        if (value.get().equalsIgnoreCase("false")) {
            return false;
        }
        throw new IllegalStateException("Configuration key '" + key + "' must be true or false, but is '"
                + value.get() + "'. Check " + CONFIG_RESOURCE + " or the -D" + key + " option.");
    }

    public int getInt(String key, int fallback) {
        String value = get(key, Integer.toString(fallback));
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException notANumber) {
            throw new IllegalStateException("Configuration key '" + key + "' must be a whole number, but is '"
                    + value + "'. Check " + CONFIG_RESOURCE + " or the -D" + key + " option.", notANumber);
        }
    }

    // ---- 1. browser -----------------------------------------------------------------------------

    public DriverType getBrowser() {
        String value = get("browser", "CHROME");
        try {
            return DriverType.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            String supported = Arrays.stream(DriverType.values()).map(Enum::name).collect(Collectors.joining(", "));
            throw new IllegalStateException("Unknown browser '" + value + "' in the 'browser' setting. Supported: "
                    + supported + ".", unknown);
        }
    }

    public boolean isHeadless() {
        return getBoolean("headless", false);
    }

    public boolean isMaximized() {
        return getBoolean("maximizeWindow", true);
    }

    // ---- 2. test user ---------------------------------------------------------------------------

    public String getBggUsername() {
        return credential(USERNAME_KEY, USERNAME_ENV).value().trim();
    }

    public String getBggPassword() {
        return credential(PASSWORD_KEY, PASSWORD_ENV).value();
    }

    /** Where the username came from, for the log; never reveals the password. */
    public String describeCredentialsSource() {
        return credential(USERNAME_KEY, USERNAME_ENV).source();
    }

    /** True when the credentials were found only in the committed configuration file. */
    public boolean areCredentialsInCommittedFile() {
        return credential(PASSWORD_KEY, PASSWORD_ENV).source().equals(CONFIG_RESOURCE);
    }

    public String missingCredentialsHelp() {
        return "BGG test user is not configured. Copy config/credentials.properties.example to "
                + credentialsFile + " and fill in bgg.username and bgg.password "
                + "(or set the BGG_USERNAME / BGG_PASSWORD environment variables).";
    }

    private Credential credential(String key, String environmentName) {
        String fromSystemProperty = System.getProperty(key);
        if (fromSystemProperty != null && !fromSystemProperty.isBlank()) {
            return new Credential(fromSystemProperty, "-D" + key);
        }
        String fromEnvironment = System.getenv(environmentName);
        if (fromEnvironment != null && !fromEnvironment.isBlank()) {
            return new Credential(fromEnvironment, "environment variable " + environmentName);
        }
        String fromCredentialsFile = credentials.getProperty(key);
        if (fromCredentialsFile != null && !fromCredentialsFile.isBlank()) {
            return new Credential(fromCredentialsFile.strip(), credentialsFile.toString());
        }
        String fromSettings = settings.getProperty(key);
        if (fromSettings != null && !fromSettings.isBlank()) {
            return new Credential(fromSettings.strip(), CONFIG_RESOURCE);
        }
        return new Credential("", "not configured");
    }

    private record Credential(String value, String source) {
    }

    // ---- 3. test selection (informational: JUnit/Cucumber read these keys themselves) ---------------

    public String describeTestSelection() {
        return "tags: " + find("cucumber.filter.tags").orElse("<all>")
                + ", features: " + find("cucumber.features").orElse("<all in features/>");
    }

    // ---- 4. site and timeouts -------------------------------------------------------------------

    public String getBggBaseUrl() {
        return get("bgg.baseUrl", "https://boardgamegeek.com/");
    }

    public int getExplicitWaitSeconds() {
        return getInt("explicitWaitSeconds", 15);
    }

    public int getPageLoadTimeoutSeconds() {
        return getInt("pageLoadTimeoutSeconds", 60);
    }

    public int getScriptTimeoutSeconds() {
        return getInt("scriptTimeoutSeconds", 30);
    }

    public int getCloudflareTimeoutSeconds() {
        return getInt("cloudflareTimeoutSeconds", 300);
    }

    public int getCloudflareDetectionGraceSeconds() {
        return getInt("cloudflareDetectionGraceSeconds", 8);
    }

    // ---- 5. cookie windows and manual actions -----------------------------------------------------

    public int getConsentFirstWindowSeconds() {
        return getInt("consent.firstWindowSeconds", 10);
    }

    public int getConsentNextWindowSeconds() {
        return getInt("consent.nextWindowSeconds", 8);
    }

    /** How long a person gets to close a window the test cannot close itself. */
    public int getManualActionTimeoutSeconds() {
        return getInt("manualActionTimeoutSeconds", 120);
    }

    // ---- 6. chrome ------------------------------------------------------------------------------

    /** Optional path to the Chrome binary; empty means auto-detect for the current OS. */
    public String getChromeBinary() {
        return get("chrome.binary", "");
    }

    /** Remote-debugging port for Chrome; 0 means "pick a free port". */
    public int getChromeDebugPort() {
        return getInt("chrome.debugPort", 0);
    }

    /** Optional persistent Chrome profile; empty means a fresh temporary profile per scenario. */
    public String getChromeProfileDir() {
        return get("chrome.profileDir", "");
    }

    // ---- loading --------------------------------------------------------------------------------

    private static Properties loadClasspathResource(String resource) {
        Properties properties = new Properties();
        try (InputStream stream = ConfigFileReader.class.getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException(resource + " was not found on the test classpath "
                        + "(expected in src/test/resources).");
            }
            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read " + resource, exception);
        }
        return properties;
    }

    private static Properties loadOptionalFile(Path file) {
        Properties properties = new Properties();
        if (!Files.isRegularFile(file)) {
            return properties;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException exception) {
            throw new IllegalStateException("Unable to read the credentials file " + file, exception);
        }
        return properties;
    }
}
