package bgg.pages;

import dataProviders.ConfigFileReader;
import io.qameta.allure.Allure;
import io.qameta.allure.Step;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.openqa.selenium.By;
import org.openqa.selenium.ElementNotInteractableException;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Cookie / privacy consent windows. A site can show several of them one after another (a cookie bar,
 * then a consent dialog of an advertising platform), and a window can appear late, e.g. only when
 * the login form opens. Every window that is found is accepted - or closed when it only has a close
 * control. Nothing happens when no window is shown.
 *
 * <p>Windows are recognised by their content (cookie / consent / privacy words, in English, Russian
 * and Latvian), not by one vendor's markup. A window that contains a password field is never touched,
 * so the login dialog is safe.
 */
public final class CookieConsentBanner {
    private static final Logger log = LoggerFactory.getLogger(CookieConsentBanner.class);

    private static final By CONSENT_FRAMES = By.cssSelector(
            "iframe[id^='sp_message'], iframe[title*='consent' i], iframe[title*='privacy' i], "
                    + "iframe[title*='cookie' i], iframe[src*='consent' i], iframe[src*='cmp' i]");

    private static final int MAX_WINDOWS = 5;
    private static final Duration WINDOW_CLOSES_WITHIN = Duration.ofSeconds(2);
    /** Each unrecognised window is reported once per run, not on every poll. */
    private static final Set<Integer> REPORTED_WINDOWS = ConcurrentHashMap.newKeySet();
    private static final long POLL_MILLIS = 250;

    /**
     * Returns [button, label] of the control to press in a visible consent window, or null.
     * Kept free of site-specific selectors on purpose; see the class comment.
     */
    static final String FIND_CONTROL_SCRIPT = """
            const ACCEPT = ['accept', 'agree', 'allow', 'consent', 'ok', 'okay', 'got',
              'принять', 'принимаю', 'согласен', 'согласна', 'согласиться', 'согласие', 'разрешить',
              'понятно', 'хорошо', 'ок', 'piekrītu', 'piekrist', 'pieņemt', 'akceptēt', 'atļaut', 'labi'];
            const ALL = ['all', 'все', 'всё', 'visu', 'visas', 'visus'];
            const NEGATIVE_PREFIX = ['reject', 'declin', 'deny', 'refus', 'manag', 'setting', 'option', 'prefer',
              'custom', 'more', 'learn', 'partner', 'vendor', 'necessary', 'essential', 'only',
              'отклон', 'отказ', 'настро', 'параметр', 'подробн', 'управл', 'партн', 'необход', 'только',
              'noraid', 'nepiekr', 'iestat', 'vairāk', 'pārvald', 'tikai'];
            const NEGATIVE_WORD = ['not', 'no', 'don', 'не', 'нет', 'nē', 'ne'];
            const CLOSE = ['close', 'dismiss', 'закрыть', 'aizvērt', '×', '✕', '✖', 'x'];
            const CONTEXT = ['cookie', 'cookies', 'consent', 'privacy', 'gdpr', 'personal data', 'your data',
              'cookie-файл', 'файлы cookie', 'конфиденциальн', 'персональн', 'согласие',
              'sīkdat', 'privātum', 'personas dat', 'piekrišan'];
            const CONTAINERS = 'dialog[open], [role=dialog], [role=alertdialog], [aria-modal=true], '
              + '[id*=cookie i], [class*=cookie i], [id*=consent i], [class*=consent i], [id*=cmp i], '
              + '[class*=cmp i], [id*=gdpr i], [class*=gdpr i], [id*=privacy i], [class*=privacy i]';

            const norm = s => (s || '').replace(/\\s+/g, ' ').trim().toLowerCase();
            const words = s => norm(s).split(/[^\\p{L}\\p{N}×✕✖]+/u).filter(w => w);
            const visible = el => {
              const r = el.getBoundingClientRect();
              const st = getComputedStyle(el);
              return r.width > 0 && r.height > 0 && st.visibility !== 'hidden' && st.display !== 'none'
                && Number(st.opacity) > 0;
            };
            const label = el => norm(el.innerText || el.value || el.getAttribute('aria-label') || el.title || '');
            const isAccept = t => {
              const w = words(t);
              if (!t || t.length > 40) { return false; }
              if (w.some(x => NEGATIVE_WORD.includes(x) || NEGATIVE_PREFIX.some(p => x.startsWith(p)))) { return false; }
              return w.some(x => ACCEPT.includes(x));
            };
            const isClose = el => {
              const t = norm(el.getAttribute('aria-label') || el.title || el.innerText || '');
              const cls = norm(el.className && el.className.baseVal !== undefined ? el.className.baseVal : el.className);
              return CLOSE.includes(t) || words(t).some(x => x === 'close' || x === 'закрыть' || x === 'aizvērt')
                || /(^|[-_ ])close([-_ ]|$)/.test(cls);
            };

            // Roots: the document plus open shadow roots of top-level elements (some vendors use them).
            const roots = [document];
            for (const host of document.querySelectorAll('body > *, [id*=consent i], [id*=cookie i], [id*=usercentrics i]')) {
              if (host.shadowRoot) { roots.push(host.shadowRoot); }
            }
            // A consent window floats over the page: it is (inside) a dialog or a fixed/sticky element.
            // Static blocks such as a footer with a "Privacy" link are therefore never candidates.
            const floating = el => {
              for (let n = el; n && n.nodeType === 1; n = n.parentElement || (n.getRootNode() || {}).host) {
                if (n.matches('dialog[open], [role=dialog], [role=alertdialog], [aria-modal=true]')) { return true; }
                const pos = getComputedStyle(n).position;
                if (pos === 'fixed' || pos === 'sticky') { return true; }
              }
              return false;
            };
            // Elements actually covering the page: fixed/sticky ancestors of what is on top at a few points,
            // looked up in the document and in every shadow root.
            // Includes points at the very edges: cookie bars are often thin strips at the bottom or top.
            const POINTS = [[0.5, 0.5], [0.5, 0.92], [0.5, 0.985], [0.15, 0.985], [0.85, 0.985],
              [0.5, 0.08], [0.5, 0.015]];
            const overlays = [];
            for (const root of roots.slice(1)) {
              // Shadow trees of consent vendors are small: take their floating elements directly.
              for (const el of root.querySelectorAll('*')) {
                const pos = getComputedStyle(el).position;
                if (pos === 'fixed' || pos === 'sticky') { overlays.push(el); }
              }
            }
            for (const root of roots) {
              for (const [fx, fy] of POINTS) {
                let el = root.elementFromPoint(innerWidth * fx, innerHeight * fy);
                while (el && el !== document.body && el !== document.documentElement) {
                  const pos = getComputedStyle(el).position;
                  if (pos === 'fixed' || pos === 'sticky') { overlays.push(el); break; }
                  el = el.parentElement;
                }
              }
            }
            const candidates = [...overlays];
            for (const root of roots) { candidates.push(...root.querySelectorAll(CONTAINERS)); }

            const seen = new Set();
            let closeFallback = null;
            let unrecognised = null;
            for (const box of candidates) {
              if (seen.has(box) || !visible(box) || !floating(box)) { continue; }
              seen.add(box);
              const text = norm(box.innerText);
              if (text.length > 6000 || !CONTEXT.some(c => text.includes(c))) { continue; }
              if (box.querySelector('input[type=password]')) { continue; }
              const controls = [...box.querySelectorAll('button, a, [role=button], input[type=button], input[type=submit]')]
                .filter(visible);
              const accepts = controls.filter(c => isAccept(label(c)));
              if (accepts.length) {
                accepts.sort((a, b) => words(label(b)).some(x => ALL.includes(x)) - words(label(a)).some(x => ALL.includes(x)));
                return [accepts[0], label(accepts[0])];
              }
              const close = controls.find(isClose);
              if (close && !closeFallback) { closeFallback = [close, label(close) || 'close']; }
              if (!close && !unrecognised) { unrecognised = box; }
            }
            if (closeFallback) { return closeFallback; }
            if (unrecognised) {
              // No control we dare to press: hand the HTML back for the report.
              const html = unrecognised.outerHTML.replace(/\\s+/g, ' ');
              return [null, html.length > 4000 ? html.substring(0, 4000) + '...' : html];
            }
            return null;
            """;

    private final WebDriver driver;
    private final Duration firstWindowWithin;
    private final Duration nextWindowWithin;

    public CookieConsentBanner(WebDriver driver, ConfigFileReader config) {
        this.driver = driver;
        this.firstWindowWithin = Duration.ofSeconds(config.getConsentFirstWindowSeconds());
        this.nextWindowWithin = Duration.ofSeconds(config.getConsentNextWindowSeconds());
    }

    /**
     * Right after a page load: waits for the first window, then keeps waiting for the next one after
     * every closed window - BGG shows a bar first and a dialog a few seconds later.
     */
    @Step("Close cookie windows")
    public int acceptIfPresent() {
        return dismissWindows(firstWindowWithin);
    }

    /** Before an interaction: returns at once when nothing is shown. Returns the number of windows closed. */
    public int dismissIfShown() {
        return dismissWindows(Duration.ZERO);
    }

    private enum Outcome { NOTHING_SHOWN, CLOSED, STILL_SHOWN }

    private int dismissWindows(Duration firstWithin) {
        int handled = 0;
        Duration within = firstWithin;
        while (handled < MAX_WINDOWS) {
            Outcome outcome = dismissOneWithin(within);
            if (outcome == Outcome.NOTHING_SHOWN) {
                break;
            }
            if (outcome == Outcome.STILL_SHOWN) {
                // Never press the same control again and again; it does not count as closed.
                log.warn("The cookie/consent window did not close after pressing its button.");
                break;
            }
            handled++;
            within = nextWindowWithin;
        }
        if (handled == MAX_WINDOWS) {
            log.warn("Handled {} cookie/consent windows in a row and another one is still shown.", MAX_WINDOWS);
        } else if (handled == 0 && !firstWithin.isZero()) {
            log.info("No cookie/consent window was shown.");
        }
        return handled;
    }

    private Outcome dismissOneWithin(Duration within) {
        long deadline = System.nanoTime() + within.toNanos();
        while (true) {
            Outcome outcome = dismissOne();
            if (outcome != Outcome.NOTHING_SHOWN) {
                return outcome;
            }
            if (System.nanoTime() >= deadline) {
                return Outcome.NOTHING_SHOWN;
            }
            sleep(POLL_MILLIS);
        }
    }

    private Outcome dismissOne() {
        driver.switchTo().defaultContent();
        try {
            Outcome inPage = pressControlInCurrentDocument();
            if (inPage != Outcome.NOTHING_SHOWN) {
                return inPage;
            }
            for (WebElement frame : driver.findElements(CONSENT_FRAMES)) {
                if (!isDisplayed(frame)) {
                    continue;
                }
                try {
                    driver.switchTo().frame(frame);
                    Outcome inFrame = pressControlInCurrentDocument();
                    if (inFrame != Outcome.NOTHING_SHOWN) {
                        return inFrame;
                    }
                } catch (StaleElementReferenceException | org.openqa.selenium.NoSuchFrameException frameReplaced) {
                    // The vendor replaced its iframe while loading; the next poll finds the new one.
                } finally {
                    driver.switchTo().defaultContent();
                }
            }
            return Outcome.NOTHING_SHOWN;
        } finally {
            driver.switchTo().defaultContent();
        }
    }

    private Outcome pressControlInCurrentDocument() {
        Object found = ((JavascriptExecutor) driver).executeScript(FIND_CONTROL_SCRIPT);
        if (!(found instanceof List<?> result) || result.size() < 2) {
            return Outcome.NOTHING_SHOWN;
        }
        if (!(result.get(0) instanceof WebElement control)) {
            reportUnrecognised(String.valueOf(result.get(1)));
            return Outcome.NOTHING_SHOWN;
        }
        log.info("Cookie/consent window: pressing '{}'", result.get(1));
        Allure.step("Cookie/consent window: press '" + result.get(1) + "'");
        try {
            control.click();
        } catch (ElementNotInteractableException coveredOrAnimating) {
            ((JavascriptExecutor) driver).executeScript("arguments[0].click();", control);
        } catch (StaleElementReferenceException alreadyGone) {
            return Outcome.CLOSED;
        }
        if (waitUntilGone(control)) {
            return Outcome.CLOSED;
        }
        return Outcome.STILL_SHOWN;
    }

    private static void reportUnrecognised(String html) {
        if (REPORTED_WINDOWS.add(html.hashCode())) {
            log.warn("A cookie/consent window is shown, but it has no button the test recognises. Close it manually; "
                    + "its HTML is attached to the Allure report ('Unrecognised cookie window'): {}", html);
            Allure.attachment("Unrecognised cookie window", html);
        }
    }

    /** Also prevents pressing the same button twice while the window is fading out. */
    private boolean waitUntilGone(WebElement control) {
        long deadline = System.nanoTime() + WINDOW_CLOSES_WITHIN.toNanos();
        while (isDisplayed(control)) {
            if (System.nanoTime() >= deadline) {
                return false;
            }
            sleep(POLL_MILLIS);
        }
        return true;
    }

    private static boolean isDisplayed(WebElement element) {
        try {
            return element.isDisplayed();
        } catch (StaleElementReferenceException gone) {
            return false;
        } catch (WebDriverException frameNavigatedAway) {
            return false;
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while handling a cookie/consent window", interrupted);
        }
    }
}
