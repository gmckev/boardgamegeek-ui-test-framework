# Changelog

## Review fixes: Allure 3, Hotness trends, Collection check
### Build (the suite could not run)
- `mvn clean test` did not compile: Allure 3 renamed `Allure.addAttachment(...)` to `Allure.attachment(...)`.
  Stale classes in `target/` hid this from incremental builds.
- Every `@Step` method failed with `NoSuchMethodError: StepsAspects.aspectOf()`: since Allure 3 the aspects are plain
  `@Aspect` classes that the load-time weaver must complete, but `META-INF/aop.xml` excluded their package. It is
  included now (`io.qameta.allure.aspects..*`).
- The two violations of the project's own Checkstyle rules (inline conditionals) are fixed; the unused
  `XPaths.textIn` is removed.

### Correctness
- Collection check: the Collection page shows The Hotness in a sidebar - the very games the test selects - so the
  check passed even for a game that was not collected. Games are now matched only inside the collection table
  (`#collectionitems`).
- "Navigate to the Collection in my profile" always fell back to typing the URL: the Collection link is in the
  profile menu (avatar button), hidden until the menu opens. The menu is opened now; the URL stays the last resort.
- Hotness trends, checked against captured BGG markup: three ways an unchanged game could be selected as rising
  are fixed - random words such as "up" from hashed thumbnail URLs (only the file name of a URL is used now), the
  game name was not removed from the markers because the rank badge sits inside the title link (names are read
  without the badge, so the log and report no longer show "4 Kingdom Come..."), and "+3" in a card description
  (only short badge-like lines of text are used).
- Add to Collection waits until the game page shows either "Add to Collection" or "In Collection"; an immediate
  check could see neither and then waited in vain for an Add button.
- Profile/Collection links match the user name exactly (`/user/bob` no longer matches `/user/bobby`).

### Robustness
- A re-rendered element (stale) is no longer reported as a window covering the page: that waited the whole
  `manualActionTimeoutSeconds` and asked a person to close a window that did not exist. The login loops find
  the form again instead; `firstClickable` and the Sign in / confirm buttons tolerate a re-render.
- Chrome launch: a bad `chrome.binary` or `bgg.baseUrl` is reported before a profile directory or a Chrome
  process exists (an invalid URL used to leave an orphaned Chrome); the host is compared case-insensitively; the
  DevTools HTTP client is closed.
- Browser start: timeouts are read before the browser starts and a session whose setup fails is closed;
  `maximizeWindow` now applies to Safari too.
- Boolean settings must be `true` or `false`; a typo such as `headless=ture` was silently read as false.

## Allure report, @Step annotations, cookie windows a few seconds apart
- Allure HTML report: `allure-maven` 3.1.0 (`mvn allure:report` / `mvn allure:serve`), Allure 3 report as one
  self-contained `index.html`. Results come from `allure-cucumber7-jvm`, now aligned through `allure-bom`.
- Page-object actions are documented with Allure `@Step` annotations instead of duplicate Javadoc; they appear as
  sub-steps of each Gherkin step. Cookie windows and the manual Cloudflare check are recorded as steps.
  Requires the AspectJ weaver agent (1.9.25.1, Java 25) - configured in surefire; `META-INF/aop.xml` limits
  weaving to `bgg..*` and `tests..*`. Methods that receive the password have no `@Step`, so it never reaches
  the report.
- Allure labels as Gherkin tags (epic / feature / story / severity); the run configuration is attached to every
  scenario.
- Cookie windows: configurable waits (`consent.firstWindowSeconds`, `consent.nextWindowSeconds`) so the second
  window, which BGG shows a few seconds after the first, is no longer missed.
- Login is a loop now: it re-opens the form, refills the fields and submits again when a cookie window interfered
  (closed by the test or manually). A submit is never repeated just because the form is still shown (wrong
  credentials). Previously Enter was pressed once and the test then only waited, so Sign in had to be pressed
  manually.
- A window the test does not recognise: the log and the Allure report show its HTML, and the test waits up to
  `manualActionTimeoutSeconds` for a person to close it, then continues automatically.
- Fixed: a window that does not close after pressing its button no longer counts as closed (this could make the
  wait press the same button repeatedly).

## Cookie windows that appear late / one after another
- Fixed `ElementNotInteractableException` on the password field: a second consent window opened after the
  username was typed and blocked the page (modal dialog / `inert`), while the field still counted as visible.
- `CookieConsentBanner` now handles several windows in a row, windows that can only be closed (×), vendors
  that render inside an iframe or a shadow root, and recognises windows by their content (cookie / consent /
  privacy wording in EN, RU, LV) instead of one vendor's markup. Windows with a password field (the login
  dialog) are never touched; static page blocks such as a footer are ignored; a window that does not close
  after its button was pressed is not pressed again.
- Typing and clicking first check that nothing covers the element (`BLOCKER_SCRIPT`), dismiss consent windows
  and retry. If something still covers it, the error names the blocking element and includes its HTML.
- The detection scripts were tested in headless Chrome against simulated windows (two windows in a row,
  close-only bar, Russian and Latvian texts, shadow DOM, login dialog, footer, modal/inert/overlay blockers).

## Run configuration in one file
- `src/test/resources/junit-platform.properties` is now the single run configuration: browser, test selection
  (`cucumber.filter.tags`, `cucumber.features`), site URL and timeouts. JUnit/Cucumber and the framework read
  the same file; every key can be overridden with `-D`. Replaces `settings/settings.properties`.
- Test user: `config/credentials.properties` (git-ignored, template `config/credentials.properties.example`).
  Precedence: `-D` > `BGG_USERNAME` / `BGG_PASSWORD` > the file. The files are read as UTF-8.
- The runner selects all features (`@SelectPackages("features")`) instead of one hard-coded file; test selection
  is intentionally not in its annotations, because annotation values cannot be overridden with `-D`.
- `cucumber.junit-platform.discovery.as-root-engine=false` prevents scenarios from running twice when
  `cucumber.features` is used.
- New `@smoke` feature (`BoardGameGeekSmoke.feature`): sign in + The Hotness is shown. The acceptance feature is
  tagged `@acceptance`; the default selection is `@acceptance`.
- Clear errors for an unknown browser, a non-numeric timeout and a missing test user; the effective
  configuration is logged at the start of every scenario.

## Fixes after the first live run
- Cookie consent banner is accepted automatically (`CookieConsentBanner`): after opening the homepage (waits up to
  5 s for it) and again right before login (instant check). Known consent platforms are tried first, then buttons
  whose whole text is "Accept", "Accept all", "Agree", "OK", "Принять", "Piekrītu" ... Banners rendered inside a
  consent iframe are handled too. No banner means nothing happens; it never fails the scenario.
- Sign in is now actually clicked. The old rule took the first `<button>` without a `type` in the form, which was
  the show-password / close icon. The button is now chosen by its text or label ("Sign in", "Log in"), searched
  inside the login form or dialog; if the form is still shown 5 s after the click, Enter is pressed as a fallback.
- XPath text matching now folds Cyrillic and Latvian capitals as well (XPath 1.0 `translate()` only knew A-Z).

## Review fixes

### Cloudflare / browser start
- Chrome is now started without Selenium (remote-debugging port + clean profile). A person completes the Cloudflare
  verification manually, then ChromeDriver attaches via `debuggerAddress`. A Selenium-launched Chrome is flagged as
  automated, which is why the verification could not be completed in it. Nothing is bypassed or solved automatically.
- The pre-attach check uses the DevTools `/json/list` page titles and recognises the Russian interstitial title
  ("Один момент…"); the old English-only `just a moment` check would attach too early on a Russian-language challenge.
- Chrome output is discarded instead of left in an unread pipe; a free debug port is chosen automatically; the
  temporary profile and the Chrome process are always cleaned up, also when launch or attach fails.
- Closing the browser no longer makes the Cloudflare wait hang for 5 minutes: a dead session now fails immediately.
- Cloudflare detection no longer matches every iframe whose title contains "Widget", and body-text markers are
  only applied to short pages (a long real page can never be a challenge page).
- The 8 s "grace" wait is used only after the first navigation instead of before every interaction.

### Page objects
- `clickFirstAvailable` / `firstVisible`: the first locator variant consumed the whole timeout, so the fallback
  variants were never tried. All variants are now polled together.
- Click overlays are handled (JavaScript click fallback); stale elements are retried.
- Login: the submit button is taken from the form that contains the password field (the old code could click the
  site search button) and Enter is the fallback.
- Hotness: The step now does what the assignment says (expand the left-hand menu, read The Hotness *section*) instead
  of navigating to a link. Games are read only from inside that section; trend detection uses whole words
  (`up`, `rising`, ...) and arrow symbols instead of the substring `up` (which matched "group", "popup", ...);
  a game called "Rising Sun" no longer looks like an upward trend; games are keyed by BGG id, not by name;
  an item whose first link was an image link (empty text) is no longer skipped.
- Add to Collection: no generic `a[href*='collection']` (it matched the profile menu link and navigated away);
  the confirm button is searched only inside the dialog that opened; the code waits for the add to finish before
  navigating to the next game (navigating immediately could cancel the request).
- Collection: the profile/Collection links are matched by the logged-in user's name instead of "first `/user/`
  link on the page"; game ids are matched exactly (`/boardgame/123` used to match 1234 and 12345); the assertion
  reports all missing games instead of a bare `TimeoutException`.
- Credentials are read in one place (`ConfigFileReader`), not in the step definitions.

### Build
- Removed the unused `junit.platform.version` property and the incorrect comment (JUnit 6 uses one version for
  all modules); enforcer accepts JDK 25 and newer; README: Maven 3.9+ (there is no Maven 3.10).
