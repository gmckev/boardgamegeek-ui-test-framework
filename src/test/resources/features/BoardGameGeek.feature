@BoardGameGeek @acceptance
@allure.label.epic:BoardGameGeek @allure.label.feature:Collection
Feature: BoardGameGeek collection management
  As a BoardGameGeek user
  I want to add the current rising games from The Hotness to my Collection
  So that I can verify they are saved in my profile

  @critical @allure.label.story:AddRisingHotnessGames
  Scenario: Add three currently rising Hotness games to my Collection
    Given I open the BoardGameGeek homepage
    When I log in to BoardGameGeek
    And I expand the left-hand menu to reveal The Hotness section
    And I store the three top-ranked games with an upward trend
    And I add the selected games to my Collection
    And I navigate to the Collection in my profile
    Then my Collection contains all three selected games
