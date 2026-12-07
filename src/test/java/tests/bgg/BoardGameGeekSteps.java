package tests.bgg;

import bgg.model.HotnessGame;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sharedContext.TestContext;

/** Cucumber step definitions for the BoardGameGeek acceptance scenario. */
public final class BoardGameGeekSteps {
    private static final Logger log = LoggerFactory.getLogger(BoardGameGeekSteps.class);
    private static final int GAMES_TO_COLLECT = 3;

    private final TestContext context;

    public BoardGameGeekSteps(TestContext context) {
        this.context = context;
    }

    @Given("I open the BoardGameGeek homepage")
    public void openHomepage() {
        context.bggHomePage().open();
    }

    @When("I log in to BoardGameGeek")
    public void login() {
        context.bggLoginPage().login();
    }

    @Then("I am signed in")
    public void verifySignedIn() {
        context.bggLoginPage().assertSignedIn();
    }

    @When("I expand the left-hand menu to reveal The Hotness section")
    public void expandMenu() {
        context.bggHomePage().expandMenuToRevealHotness();
    }

    @When("I store the three top-ranked games with an upward trend")
    public void storeThreeRisingGames() {
        List<HotnessGame> games = context.bggHotnessSection().getTopRisingGames(GAMES_TO_COLLECT);
        context.setSelectedGames(games);
        games.forEach(game -> log.info("Selected current Hotness game: {} ({})", game.name(), game.url()));
    }

    @Then("The Hotness section lists games")
    public void verifyHotnessListsGames() {
        context.bggHotnessSection().assertListsGames(GAMES_TO_COLLECT);
    }

    @When("I add the selected games to my Collection")
    public void addGamesToCollection() {
        for (HotnessGame game : context.getSelectedGames()) {
            log.info("Adding to Collection: {}", game.name());
            context.bggGamePage().open(game.url());
            context.bggGamePage().addToCollection();
        }
    }

    @When("I navigate to the Collection in my profile")
    public void navigateToCollection() {
        context.bggCollectionPage().openProfileCollection();
    }

    @Then("my Collection contains all three selected games")
    public void verifyCollection() {
        List<HotnessGame> selected = context.getSelectedGames();
        if (selected.size() != GAMES_TO_COLLECT) {
            throw new AssertionError("Exactly " + GAMES_TO_COLLECT
                    + " games must be selected before the Collection check, but there are " + selected.size());
        }
        context.bggCollectionPage().assertContainsAll(selected);
    }
}
