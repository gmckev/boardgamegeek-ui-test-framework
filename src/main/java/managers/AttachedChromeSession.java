package managers;

import dataProviders.ConfigFileReader;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import utils.CloudflareMarkers;

/**
 * A normal Chrome started WITHOUT Selenium and with a remote-debugging port. A person completes
 * the Cloudflare human verification in it; only afterwards does ChromeDriver attach to the running
 * browser (debuggerAddress). Nothing here solves or bypasses the verification.
 *
 * <p>One instance per scenario: no static state, so scenarios never share a browser process.
 */
final class AttachedChromeSession implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(AttachedChromeSession.class);
    private static final Pattern JSON_OBJECT = Pattern.compile("\\{[^{}]*\\}");
    private static final Pattern JSON_TYPE = Pattern.compile("\"type\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern JSON_URL = Pattern.compile("\"url\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern JSON_TITLE = Pattern.compile("\"title\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    private final Process process;
    private final int port;
    private final Path profileDir;
    private final boolean ownsProfileDir;
    private final String siteHost;

    private AttachedChromeSession(Process process, int port, Path profileDir,
                                  boolean ownsProfileDir, String siteHost) {
        this.process = process;
        this.port = port;
        this.profileDir = profileDir;
        this.ownsProfileDir = ownsProfileDir;
        this.siteHost = siteHost;
    }

    static AttachedChromeSession launch(ConfigFileReader config) throws IOException {
        // Configuration that can be wrong is checked before a profile directory or a Chrome process
        // exists: failing later would leave an orphaned browser that no session object can close.
        String binary = chromeBinary(config);
        String host = siteHost(config.getBggBaseUrl());
        int port = config.getChromeDebugPort();
        if (port <= 0) {
            port = findFreePort();
        } else {
            assertPortIsFree(port);
        }

        boolean ownsProfile = config.getChromeProfileDir().isBlank();
        Path profile;
        if (ownsProfile) {
            profile = Files.createTempDirectory("chrome-bgg-profile-");
        } else {
            profile = Path.of(config.getChromeProfileDir()).toAbsolutePath();
            Files.createDirectories(profile);
        }

        List<String> command = new ArrayList<>();
        command.add(binary);
        command.add("--remote-debugging-port=" + port);
        command.add("--user-data-dir=" + profile);
        command.add("--no-first-run");
        command.add("--no-default-browser-check");
        command.add("--disable-notifications");
        // A fresh profile must not trigger the macOS Keychain prompt.
        command.add("--password-store=basic");
        command.add("--use-mock-keychain");
        if (config.isHeadless()) {
            log.warn("Headless Chrome: a Cloudflare challenge cannot be completed manually in this mode.");
            command.add("--headless=new");
            command.add("--window-size=1440,1000");
        } else if (config.isMaximized()) {
            command.add("--start-maximized");
        }
        command.add(config.getBggBaseUrl());

        log.info("Launching Chrome without Selenium (debug port {})", port);
        Process process;
        try {
            process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    // Never leave Chrome's output unread: a full pipe buffer would block the browser.
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (IOException cannotStart) {
            if (ownsProfile) {
                deleteQuietly(profile);
            }
            throw cannotStart;
        }
        return new AttachedChromeSession(process, port, profile, ownsProfile, host);
    }

    /** Lower-case host of the base URL; isSiteReady compares it with lower-cased DevTools URLs. */
    private static String siteHost(String baseUrl) {
        String host = null;
        try {
            host = URI.create(baseUrl).getHost();
        } catch (IllegalArgumentException malformed) {
            // reported below with the configuration key
        }
        if (host == null || host.isBlank()) {
            throw new IllegalStateException("bgg.baseUrl must be an absolute URL such as "
                    + "https://boardgamegeek.com/, but is '" + baseUrl + "'.");
        }
        return host.toLowerCase(Locale.ROOT);
    }

    String debuggerAddress() {
        return "127.0.0.1:" + port;
    }

    /**
     * Blocks until the site's page is open and no longer shows a Cloudflare challenge title,
     * giving a person time to complete the verification manually.
     */
    void waitForHumanVerification(Duration timeout) {
        log.info("Chrome opened WITHOUT Selenium attached. If a Cloudflare verification appears, "
                + "complete it manually in the browser window (waiting up to {} seconds).", timeout.toSeconds());
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/json/list"))
                .timeout(Duration.ofSeconds(2))
                .GET()
                .build();
        long deadline = System.nanoTime() + timeout.toNanos();
        // Closed at the end: an HttpClient keeps a selector thread alive until it is closed.
        try (HttpClient client = HttpClient.newHttpClient()) {
            while (System.nanoTime() < deadline) {
                if (!process.isAlive()) {
                    throw new IllegalStateException("Chrome exited unexpectedly with code " + process.exitValue()
                            + ". Check the Chrome path (-Dchrome.binary) and that the profile is not in use.");
                }
                try {
                    String json = client.send(request, HttpResponse.BodyHandlers.ofString()).body();
                    if (isSiteReady(json)) {
                        log.info("Site page detected without a challenge. Attaching ChromeDriver.");
                        return;
                    }
                    Thread.sleep(500);
                } catch (IOException debugPortNotReadyYet) {
                    sleepQuietly();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting for Cloudflare verification",
                            interrupted);
                }
            }
        }
        throw new IllegalStateException("Timed out after " + timeout.toSeconds()
                + " seconds waiting for the site to open / Cloudflare verification to be completed.");
    }

    private boolean isSiteReady(String json) {
        Matcher objects = JSON_OBJECT.matcher(json);
        while (objects.find()) {
            String entry = objects.group();
            String type = firstGroup(JSON_TYPE, entry);
            String url = firstGroup(JSON_URL, entry);
            String title = firstGroup(JSON_TITLE, entry);
            boolean onSite = url.toLowerCase(Locale.ROOT).contains(siteHost);
            if ("page".equals(type) && onSite && !title.isBlank() && !CloudflareMarkers.isChallengeTitle(title)) {
                return true;
            }
        }
        return false;
    }

    private static String firstGroup(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return "";
    }

    @Override
    public void close() {
        if (process.isAlive()) {
            process.destroy();
            try {
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
            }
        }
        if (ownsProfileDir) {
            deleteQuietly(profileDir);
        }
    }

    private static void deleteQuietly(Path directory) {
        try (Stream<Path> paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Chrome may still hold a file briefly; the OS cleans the temp directory later.
                }
            });
        } catch (IOException | UncheckedIOException ignored) {
            // Best effort only.
        }
    }

    private static void sleepQuietly() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static int findFreePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private static void assertPortIsFree(int port) throws IOException {
        try {
            new ServerSocket(port, 0, InetAddress.getLoopbackAddress()).close();
        } catch (IOException busy) {
            throw new IllegalStateException("Chrome debug port " + port + " is already in use "
                    + "(a previous Chrome from an earlier run?). Close it or use -Dchrome.debugPort=0.", busy);
        }
    }

    private static String chromeBinary(ConfigFileReader config) {
        String configured = config.getChromeBinary();
        if (!configured.isBlank()) {
            return configured;
        }
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        List<String> candidates;
        if (os.contains("mac")) {
            candidates = List.of("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");
        } else if (os.contains("win")) {
            candidates = List.of(
                    "C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe",
                    "C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe",
                    System.getenv("LOCALAPPDATA") + "\\Google\\Chrome\\Application\\chrome.exe");
        } else {
            candidates = List.of("/usr/bin/google-chrome", "/usr/bin/chromium", "/usr/bin/chromium-browser");
        }
        for (String candidate : candidates) {
            if (new File(candidate).exists()) {
                return candidate;
            }
        }
        throw new IllegalStateException("Google Chrome was not found. Install it or pass its path "
                + "with -Dchrome.binary=/path/to/chrome. Looked in: " + candidates);
    }
}
