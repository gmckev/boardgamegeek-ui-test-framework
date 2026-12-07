package bgg.pages;

import dataProviders.ConfigFileReader;
import io.qameta.allure.Step;
import java.util.List;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

public final class BggHomePage extends BggBasePage {
    private static final List<By> MENU_TOGGLES = List.of(
            By.cssSelector("button[aria-label*='menu' i], [role='button'][aria-label*='menu' i]"),
            By.cssSelector("button[aria-label*='navigation' i], button[aria-label*='sidebar' i]"),
            By.cssSelector(".global-header__menu-button, [data-testid='menu-button']"));

    private final BggHotnessSection hotnessSection;

    public BggHomePage(WebDriver driver, ConfigFileReader config) {
        super(driver, config);
        this.hotnessSection = new BggHotnessSection(driver, config);
    }

    @Step("Open the BoardGameGeek homepage")
    public void open() {
        driver.get(config.getBggBaseUrl());
        waitForCloudflareToAppear();
        consent.acceptIfPresent();
    }

    @Step("Expand the left-hand menu to reveal The Hotness")
    public void expandMenuToRevealHotness() {
        waitForCloudflare();
        consent.dismissIfShown();
        // Click the toggle only while the section is hidden: an open menu would collapse again.
        if (!hotnessSection.isDisplayed()) {
            clickFirstAvailable(MENU_TOGGLES, "left-hand menu toggle (hamburger button)");
        }
        hotnessSection.waitUntilDisplayed();
    }
}
