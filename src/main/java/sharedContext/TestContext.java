package sharedContext;

import bgg.model.HotnessGame;
import bgg.pages.BggCollectionPage;
import bgg.pages.BggGamePage;
import bgg.pages.BggHomePage;
import bgg.pages.BggHotnessSection;
import bgg.pages.BggLoginPage;
import dataProviders.ConfigFileReader;
import java.util.ArrayList;
import java.util.List;
import managers.FileReaderManager;
import managers.WebDriverManager;

/** PicoContainer creates one isolated context per Cucumber scenario. */
public final class TestContext {
    private final WebDriverManager driverManager = new WebDriverManager();
    private final ConfigFileReader config = FileReaderManager.getInstance().getConfigReader();
    private final List<HotnessGame> selectedGames = new ArrayList<>();

    public BggHomePage bggHomePage() {
        return new BggHomePage(driverManager.getDriver(), config);
    }

    public BggLoginPage bggLoginPage() {
        return new BggLoginPage(driverManager.getDriver(), config);
    }

    public BggHotnessSection bggHotnessSection() {
        return new BggHotnessSection(driverManager.getDriver(), config);
    }

    public BggGamePage bggGamePage() {
        return new BggGamePage(driverManager.getDriver(), config);
    }

    public BggCollectionPage bggCollectionPage() {
        return new BggCollectionPage(driverManager.getDriver(), config);
    }

    public List<HotnessGame> getSelectedGames() {
        return List.copyOf(selectedGames);
    }

    public void setSelectedGames(List<HotnessGame> games) {
        selectedGames.clear();
        selectedGames.addAll(games);
    }

    public WebDriverManager getWebDriverManager() {
        return driverManager;
    }
}
