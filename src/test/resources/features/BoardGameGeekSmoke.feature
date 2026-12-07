@BoardGameGeek @smoke
@allure.label.epic:BoardGameGeek @allure.label.feature:SignIn
Feature: BoardGameGeek smoke check
  A quick check that the site, the test account and The Hotness are available,
  before running the longer acceptance scenario.

  @blocker @allure.label.story:SignInAndSeeTheHotness
  Scenario: The test user signs in and sees The Hotness
    Given I open the BoardGameGeek homepage
    When I log in to BoardGameGeek
    Then I am signed in
    When I expand the left-hand menu to reveal The Hotness section
    Then The Hotness section lists games
