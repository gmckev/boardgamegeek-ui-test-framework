# BoardGameGeek UI Acceptance Test Framework

A focused UI acceptance-test project for BoardGameGeek, built with Java 25, Selenium 4.54, Cucumber 7.34, JUnit Platform, PicoContainer, and Allure.

This repository is dedicated **exclusively to BoardGameGeek acceptance testing**.

## Scenario

The acceptance scenario (`@acceptance`) performs the following flow:

1. Open BoardGameGeek (if Cloudflare shows a human verification, a person completes it manually).
2. Accept the cookie consent banner, if one is shown.
3. Sign in as the test user from the run configuration.
4. Expand the left-hand menu to reveal **The Hotness** section.
5. Store the three top-ranked games in that section that show an upward trend (in the test context).
6. Add those games to the Collection.
7. Open the Collection from the profile menu (the avatar button in the header).
8. Verify that all three games are in the Collection (matched by BGG game id inside the collection table - the
   Hotness sidebar of the Collection page does not count).

Game names, ranks, and URLs are read dynamically from the live site; they are not hardcoded.

The smoke scenario (`@smoke`) opens the site, signs in and checks that The Hotness lists games.

## Requirements

- macOS on Apple Silicon or Intel
- JDK 25
- Maven 3.9+
- Google Chrome (recommended) or Safari with Remote Automation enabled
- Selenium Manager (bundled with Selenium) downloads the matching ChromeDriver; no extra setup
- VS Code with Extension Pack for Java and Cucumber/Gherkin support

## Configuration - one file

Everything you choose before a run is in **`src/test/resources/junit-platform.properties`**:

| Section | Keys | Example |
|---|---|---|
| 1. Browser | `browser`, `headless` | `browser=SAFARI` |
| 2. Test user | in `config/credentials.properties` (see below) | |
| 3. What to run | `cucumber.filter.tags`, `cucumber.features` | `cucumber.filter.tags=@smoke` |
| 4. Site, timeouts | `bgg.baseUrl`, `explicitWaitSeconds`, `cloudflareTimeoutSeconds`, ... | |
| 5. Chrome (optional) | `chrome.binary`, `chrome.debugPort`, `chrome.profileDir` | |

JUnit and Cucumber read this file themselves, so test selection needs no extra code. Any key can be
overridden for a single run with `-Dkey=value`; the file stays unchanged.

### Test user

The configuration file is committed to git, so the password lives in a separate, git-ignored file:

```bash
cp config/credentials.properties.example config/credentials.properties
```

Then fill in `bgg.username` and `bgg.password` in `config/credentials.properties`.

For CI, use environment variables `BGG_USERNAME` / `BGG_PASSWORD` or `-Dbgg.username` / `-Dbgg.password`.
Order of precedence: `-D` > environment variables > `config/credentials.properties`.
A different file can be passed with `-Dcredentials.file=/path/to/file`.

### What to run: tags and feature files

| Tag | Scenario | Feature file |
|---|---|---|
| `@acceptance` | The acceptance scenario from the assignment (default) | `features/BoardGameGeek.feature` |
| `@smoke` | Quick check: site opens, the test user signs in, The Hotness is shown | `features/BoardGameGeekSmoke.feature` |

In the configuration file:

```properties
# only smoke
cucumber.filter.tags=@smoke
# both
cucumber.filter.tags=@smoke or @acceptance
# a commented-out line = every scenario
#cucumber.filter.tags=@acceptance

# one feature file
cucumber.features=classpath:features/BoardGameGeekSmoke.feature
# one scenario, by its line number
cucumber.features=src/test/resources/features/BoardGameGeek.feature:9
```

Keep exactly one active (uncommented) line per key. In `.properties` files a `#` only starts a comment at
the beginning of a line - text after a value becomes part of the value.

When `cucumber.features` is set, Cucumber logs *"Discovering tests using the cucumber.features property.
Other discovery selectors are ignored!"* - that is expected. The tag filter still applies on top of it, so
if nothing runs, check that the tags and the feature file match.

Keep `cucumber.junit-platform.discovery.as-root-engine=false` in the file: it makes Cucumber start only
through `runners.TestRunner`, otherwise `cucumber.features` would run every scenario twice.

## Run

From the project root (the directory containing `pom.xml`):

```bash
mvn clean test                                          # as configured in the file
mvn clean test -Dcucumber.filter.tags=@smoke            # smoke only, this run
mvn clean test -Dbrowser=SAFARI                         # another browser, this run
mvn clean test -Dcucumber.filter.tags="@smoke or @acceptance" -Dbrowser=CHROME
```

The first log lines of each scenario show the effective configuration (browser, where the test user came
from, tags and feature files) - check them when a run does not do what you expected.

Safari does not support headless mode through Apple's safaridriver. Headless Chrome cannot be used when a
Cloudflare check appears.

## Cloudflare

Cloudflare may show a human verification ("Just a moment…", "Verify you are human", or the Russian
"Один момент…" / "Выполнение проверки"). The framework never solves or bypasses it; a person does:

1. **Chrome** is started *without* Selenium (own temporary profile, remote-debugging port). A browser launched by
   ChromeDriver is flagged as automated, so the verification usually cannot be completed in it.
2. Complete the verification in that window. The framework polls the DevTools endpoint until the BoardGameGeek page
   is open and its title is no longer a challenge title (up to `cloudflareTimeoutSeconds`, default 300).
3. Only then ChromeDriver attaches to the running browser, and the scenario continues. The challenge is checked
   again before login/navigation interactions in case Cloudflare appears later.

**Safari** cannot be attached this way: the framework starts it normally and waits for you to complete the
challenge in the visible window. If Safari shows the automation-session warning, choose **Continue session**.

Headless Chrome cannot be used when a verification appears.

If a scenario fails, the Cucumber report contains a screenshot and the page HTML.

## Cookie windows

BGG shows several cookie/consent windows a few seconds apart (a bar at the bottom, then a dialog in the middle).
After the homepage opens the test waits up to `consent.firstWindowSeconds` (10) for the first window and, after
closing one, up to `consent.nextWindowSeconds` (8) for the next. Windows that appear later - for example together
with the login form - are closed before every click and every input.

Windows are recognised by their wording (cookie / consent / privacy in English, Russian and Latvian) and an
"Accept / Agree / Allow / Принять / Согласиться / Piekrītu ..." button, or a close (×) button.

If a window covers the page and the test does not recognise it:
1. the log says so and the window's HTML is attached to the Allure report;
2. close it manually in the browser - the test waits up to `manualActionTimeoutSeconds` (120) and then carries
   on by itself, including filling in and submitting the login form again if the window interrupted it;
3. send the attached HTML so the window can be added to the framework.

## Chrome options

`chrome.binary` (path to Chrome), `chrome.debugPort` (0 = free port) and `chrome.profileDir` (a persistent
profile keeps the Cloudflare clearance between runs, but then the browser may already be signed in to BGG and
the login step will not find a Sign in control - sign out first).

## Reports

### Allure HTML report

```bash
mvn clean test; mvn allure:report     # the report is built even when tests failed (note the ';')
open target/site/allure-maven-plugin/index.html
```

or build it and open it in the browser in one go:

```bash
mvn allure:serve
```

`allure:report` writes a single self-contained `index.html` (`allure.singleFile=true` in `pom.xml`), so it
opens straight from disk and can be sent as one file. The first run downloads the Allure 3 report generator
(and the Node.js it needs) into `.allure/` in the project folder; nothing has to be installed. Without internet
access on that first run the report cannot be built.

What the report shows:
- every Gherkin step, and inside it the page-object actions annotated with `@Step` (e.g. *Sign in as the test
  user*, *Open the game page https://...*); cookie windows that were closed and the manual Cloudflare check are
  recorded as steps too;
- labels from the Gherkin tags - epic / feature / story / severity (`@allure.label.epic:BoardGameGeek`,
  `@critical`, ...), so the *Behaviors* tab groups scenarios;
- attachments: the run configuration of every scenario, a screenshot and the page HTML on failure, and the HTML
  of any window that covered the page and was not recognised.

`@Step` works through AspectJ load-time weaving: `pom.xml` starts the tests with
`-javaagent:aspectjweaver-<version>.jar`, and `src/test/resources/META-INF/aop.xml` limits weaving to this
project's packages plus Allure's aspects (`io.qameta.allure.aspects`). Since Allure 3 those are plain `@Aspect`
classes that the weaver has to complete; without that include every `@Step` method fails with
`NoSuchMethodError: StepsAspects.aspectOf()`.

### Other reports

- Cucumber HTML: `target/cucumber-report.html`
- Cucumber JSON: `target/cucumber-report.json`
- Allure raw results: `target/allure-results`
- Maven Surefire: `target/surefire-reports/`

## Known live-site dependency

BoardGameGeek can change its frontend markup. The menu toggle, The Hotness section, login form, add-to-Collection control and Collection navigation locators are centralized in `src/main/java/bgg/pages/` and must be validated against the current live DOM. Successful compilation does not prove that the external flow passes.

When the Hotness step cannot find three rising games, the failure message lists the examined items with the detected trend and the HTML of the first item - use it to adjust `BggHotnessSection` / `utils/TrendDetector`.

On the homepage The Hotness is a row of cards; the trend is the icon in each card's rank badge (`fa-caret-up` rising, `fa-caret-down` falling, `fa-minus` unchanged, `fa-circle` new). The detector reads such markers as whole words; of image/sprite URLs it uses only the file name (BGG thumbnail paths are random hashes), and of the visible text only short badge-like lines (a card description such as "Gain +3 coins" is not a trend).

The Collection is server-side state: if a game is already in the account's Collection (for example from an earlier run), the scenario logs it and continues instead of failing on a missing "Add to Collection" button.
