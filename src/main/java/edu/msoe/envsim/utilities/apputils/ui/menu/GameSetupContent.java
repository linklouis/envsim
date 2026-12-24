package edu.msoe.envsim.utilities.apputils.ui.menu;

import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.FoodLibrary;
import edu.msoe.envsim.utilities.apputils.NewGameSetup;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.apputils.ui.common.SegmentedBar;
import edu.msoe.envsim.utilities.apputils.ui.inspector.FreezeDialog;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyOptions;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyOptions.Progression;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyOptions.Speed;
import edu.msoe.envsim.utilities.simutils.freezing.FreezableTrait;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntFunction;
import java.util.function.IntUnaryOperator;

import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSettingsButton;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSettingsDescription;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSettingsRow;

/**
 * The choices on the main menu's Set Up Game page: how many agents and how much food a new game starts with, how big the
 * agents are, which traits are frozen from the start, whether crowds crush them, and how the difficulty behaves. {@link #getSetup()} is what the player has picked.
 * <p>
 * The look comes from the same {@code settings-} classes in style.css as the Settings page.
 * </p>
 */
public class GameSetupContent extends VBox {
    private static final double SLIDER_WIDTH = 200;
    /** Wide enough for the longest value, like "200% (24,000 agents)", so the sliders line up and don't move */
    private static final double SLIDER_VALUE_WIDTH = 135;
    private static final int PERCENTAGE_STEP = 5;
    private static final int CROWDING_ON_CHOICE = 0;
    private static final int CROWDING_OFF_CHOICE = 1;
    private static final List<Progression> DIFFICULTY_PROGRESSIONS = List.of(Progression.values());
    private static final List<Speed> DIFFICULTY_SPEEDS = List.of(Speed.values());

    private final Slider agentSlider;
    private final Label agentValueLabel = createValueLabel();
    private final Slider foodSlider;
    private final Label foodValueLabel = createValueLabel();
    private final Slider smallestSizeSlider;
    private final Label smallestSizeValueLabel = createValueLabel();
    private final Slider largestSizeSlider;
    private final Label largestSizeValueLabel = createValueLabel();
    private final Label frozenTraitsLabel = createSettingsDescription("");
    private final SegmentedBar crowdingBar = new SegmentedBar(List.of("On", "Off"), CROWDING_ON_CHOICE, _ -> { });
    private final SegmentedBar difficultyProgressionBar =
            new SegmentedBar(DIFFICULTY_PROGRESSIONS.stream().map(Progression::getDisplayName).toList(), 0, _ -> updateDifficultyRows());
    private final Label difficultyProgressionLabel = createSettingsDescription("");
    private final Slider highestDifficultySlider;
    private final Label highestDifficultyValueLabel = createValueLabel();
    private final SegmentedBar difficultySpeedBar =
            new SegmentedBar(DIFFICULTY_SPEEDS.stream().map(Speed::getDisplayName).toList(), 0, _ -> { });

    /** The foods the game will be played with */
    private List<Food.FoodType> foodTypes = Food.BUILT_IN_FOOD_TYPES;
    private Set<FreezableTrait> frozenTraits = Set.of();
    private Set<String> frozenFoodNames = Set.of();
    /** How many agents the chosen terrain gets, by the percentage picked */
    private IntUnaryOperator agentCountByPercentage = agentPercentage -> agentPercentage;

    public GameSetupContent(@NotNull NewGameSetup initialSetup) {
        super(18);
        // Leaves room for the scroll bar, so it doesn't sit on top of the groups
        setPadding(new Insets(2, 12, 12, 0));

        agentSlider = createSlider(NewGameSetup.MIN_AGENT_PERCENTAGE, NewGameSetup.MAX_AGENT_PERCENTAGE, PERCENTAGE_STEP);
        foodSlider = createSlider(NewGameSetup.MIN_FOOD_PERCENTAGE, NewGameSetup.MAX_FOOD_PERCENTAGE, PERCENTAGE_STEP);
        smallestSizeSlider = createSlider(NewGameSetup.MIN_AGENT_SIZE, NewGameSetup.MAX_AGENT_SIZE, 1);
        largestSizeSlider = createSlider(NewGameSetup.MIN_AGENT_SIZE, NewGameSetup.MAX_AGENT_SIZE, 1);
        highestDifficultySlider = createSlider(DifficultyOptions.MIN_HIGHEST_PERCENTAGE, DifficultyOptions.MAX_HIGHEST_PERCENTAGE, PERCENTAGE_STEP);

        showValueOf(agentSlider, agentValueLabel, agentPercentage -> agentPercentage + "% ("
                + UnitSystem.formatWholeNumber(agentCountByPercentage.applyAsInt(agentPercentage)) + " agents)");
        showValueOf(foodSlider, foodValueLabel, foodPercentage -> foodPercentage == 0 ? "None" : foodPercentage + "%");
        showValueOf(smallestSizeSlider, smallestSizeValueLabel, size -> AppSettings.getUnitSystem().formatLength(size));
        showValueOf(largestSizeSlider, largestSizeValueLabel, size -> AppSettings.getUnitSystem().formatLength(size));
        showValueOf(highestDifficultySlider, highestDifficultyValueLabel, highestPercentage -> highestPercentage + "%");
        // The smallest size can't be bigger than the largest, so moving one past the other takes it along
        smallestSizeSlider.valueProperty().addListener((_, _, _) -> {
            if (largestSizeSlider.getValue() < smallestSizeSlider.getValue()) largestSizeSlider.setValue(smallestSizeSlider.getValue());
        });
        largestSizeSlider.valueProperty().addListener((_, _, _) -> {
            if (smallestSizeSlider.getValue() > largestSizeSlider.getValue()) smallestSizeSlider.setValue(largestSizeSlider.getValue());
        });

        getChildren().addAll(
                createGroup("World",
                        createSettingsRow("Starting agents",
                                "How many agents there are, compared with the usual number for a world this size. More agents make the start slower.",
                                createSliderWithValue(agentSlider, agentValueLabel)),
                        createSettingsRow("Starting food",
                                "How much food there is, compared with the usual amount for this terrain. More grows as the game goes on.",
                                createSliderWithValue(foodSlider, foodValueLabel))),
                createGroup("Agents",
                        createSettingsRow("Smallest size", "Each agent starts with a random size between the smallest and the largest.",
                                createSliderWithValue(smallestSizeSlider, smallestSizeValueLabel)),
                        createSettingsRow("Largest size", "Children can still evolve to be bigger or smaller than this.",
                                createSliderWithValue(largestSizeSlider, largestSizeValueLabel)),
                        createSettingsRow("Frozen traits", frozenTraitsLabel, null, createSettingsButton("Choose...", this::chooseFrozenTraits)),
                        createSettingsRow("Crushing", "Agents packed too tightly lose health and can die, so they can't all pile up in one spot.",
                                crowdingBar)),
                createGroup("Difficulty",
                        createSettingsRow("Over the game", difficultyProgressionLabel, null, difficultyProgressionBar),
                        createSettingsRow("Highest difficulty", "How much energy everything costs agents at its hardest, compared with the usual game.",
                                createSliderWithValue(highestDifficultySlider, highestDifficultyValueLabel)),
                        createSettingsRow("Speed", "How quickly it gets there. It still waits for the population to keep up.", difficultySpeedBar)));
        showSetup(initialSetup);
    }

    /**
     * Call whenever the page is shown, since the terrain, the food library and the unit system can have changed.
     *
     * @param agentCountByPercentage How many agents a game on the chosen terrain gets, by the percentage picked
     */
    public void refresh(@NotNull IntUnaryOperator agentCountByPercentage) {
        this.agentCountByPercentage = agentCountByPercentage;
        try {
            foodTypes = FoodLibrary.load();
        } catch (IOException exception) {
            // The player is told about this when the game starts, since that is when the built-in foods are used instead
            foodTypes = Food.BUILT_IN_FOOD_TYPES;
        }
        showSetup(getSetup());
    }

    /**
     * @return What the player has picked
     */
    public @NotNull NewGameSetup getSetup() {
        return new NewGameSetup(getWholeValue(agentSlider), getWholeValue(foodSlider), getWholeValue(smallestSizeSlider),
                getWholeValue(largestSizeSlider), frozenTraits, frozenFoodNames,
                new DifficultyOptions(getDifficultyProgression(), getWholeValue(highestDifficultySlider),
                        DIFFICULTY_SPEEDS.get(difficultySpeedBar.getChoice())),
                crowdingBar.getChoice() == CROWDING_ON_CHOICE);
    }

    public void resetToDefaults() {
        showSetup(NewGameSetup.DEFAULT);
    }

    private void showSetup(@NotNull NewGameSetup setup) {
        agentSlider.setValue(setup.agentPercentage());
        foodSlider.setValue(setup.foodPercentage());
        smallestSizeSlider.setValue(setup.smallestAgentSize());
        largestSizeSlider.setValue(setup.largestAgentSize());
        frozenTraits = setup.frozenTraits();
        frozenFoodNames = setup.frozenFoodNames();
        crowdingBar.showChoice(setup.crowdingHurts() ? CROWDING_ON_CHOICE : CROWDING_OFF_CHOICE);
        difficultyProgressionBar.showChoice(DIFFICULTY_PROGRESSIONS.indexOf(setup.difficultyOptions().progression()));
        highestDifficultySlider.setValue(setup.difficultyOptions().highestPercentage());
        difficultySpeedBar.showChoice(DIFFICULTY_SPEEDS.indexOf(setup.difficultyOptions().speed()));

        // Not only when a slider moves, since the terrain or the unit system can change what the same value is shown as
        for (Slider slider : List.of(agentSlider, foodSlider, smallestSizeSlider, largestSizeSlider, highestDifficultySlider)) {
            ((Runnable) slider.getUserData()).run();
        }
        updateFrozenTraitsLabel();
        updateDifficultyRows();
    }

    private @NotNull Progression getDifficultyProgression() {
        return DIFFICULTY_PROGRESSIONS.get(difficultyProgressionBar.getChoice());
    }

    private void updateDifficultyRows() {
        boolean staysTheSame = getDifficultyProgression() == Progression.STAYS_THE_SAME;
        difficultyProgressionLabel.setText(staysTheSame
                ? "The game is at its highest difficulty from the start, which new agents may not survive."
                : "The game starts out easy and gets harder as long as the agents can take it.");
        // A difficulty that never moves has no speed
        difficultySpeedBar.setDisable(staysTheSame);
    }

    private void chooseFrozenTraits() {
        FreezeDialog.askForWholeGame(getSetup().getFrozenTraitsFor(foodTypes), foodTypes).ifPresent(chosenTraits -> {
            frozenTraits = chosenTraits.traits();
            Set<String> chosenFoodNames = new TreeSet<>();
            for (int foodTypeIndex : chosenTraits.foodTypeIndices()) {
                chosenFoodNames.add(foodTypes.get(foodTypeIndex).getDisplayName());
            }
            frozenFoodNames = chosenFoodNames;
            updateFrozenTraitsLabel();
        });
    }

    private void updateFrozenTraitsLabel() {
        FrozenTraits frozen = getSetup().getFrozenTraitsFor(foodTypes);
        frozenTraitsLabel.setText(frozen.isEmpty()
                ? "Traits that stay exactly the same in every agent's children. Nothing is frozen."
                : "These stay exactly the same in every agent's children: "
                        + frozen.describe(foodTypes.stream().map(Food.FoodType::getDisplayName).toList()) + ".");
    }


    /*
     * Building blocks:
     */

    /**
     * A titled box of rows with lines between them, like the ones on the Settings page.
     */
    private static @NotNull VBox createGroup(@NotNull String title, @NotNull Node... rows) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("settings-group-title");

        VBox box = new VBox();
        box.getStyleClass().add("settings-group");
        for (Node row : rows) {
            if (!box.getChildren().isEmpty()) box.getChildren().add(createDivider());
            box.getChildren().add(row);
        }
        return new VBox(8, titleLabel, box);
    }

    private static @NotNull Region createDivider() {
        Region divider = new Region();
        divider.getStyleClass().add("settings-divider");
        divider.setMinHeight(1);
        divider.setPrefHeight(1);
        divider.setMaxHeight(1);
        return divider;
    }

    private static @NotNull Slider createSlider(int minimum, int maximum, int step) {
        Slider slider = new Slider(minimum, maximum, minimum);
        slider.setBlockIncrement(step);
        slider.setMajorTickUnit(step);
        slider.setMinorTickCount(0);
        slider.setSnapToTicks(true);
        slider.setFocusTraversable(false);
        slider.setPrefWidth(SLIDER_WIDTH);
        return slider;
    }

    private static @NotNull Label createValueLabel() {
        Label valueLabel = new Label();
        valueLabel.getStyleClass().add("settings-value");
        valueLabel.setMinWidth(SLIDER_VALUE_WIDTH);
        valueLabel.setPrefWidth(SLIDER_VALUE_WIDTH);
        return valueLabel;
    }

    /**
     * Keeps {@code valueLabel} showing the slider's value. What shows it is also kept in the slider's user data, so it can
     * be shown again when what the value means has changed.
     */
    private static void showValueOf(@NotNull Slider slider, @NotNull Label valueLabel, @NotNull IntFunction<String> describe) {
        Runnable showValue = () -> valueLabel.setText(describe.apply(getWholeValue(slider)));
        slider.setUserData(showValue);
        slider.valueProperty().addListener((_, _, _) -> showValue.run());
    }

    private static @NotNull HBox createSliderWithValue(@NotNull Slider slider, @NotNull Label valueLabel) {
        HBox sliderWithValue = new HBox(10, slider, valueLabel);
        sliderWithValue.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(slider, Priority.ALWAYS);
        return sliderWithValue;
    }

    /**
     * While a slider is being dragged it can be between two whole numbers
     */
    private static int getWholeValue(@NotNull Slider slider) {
        return (int) Math.round(slider.getValue());
    }
}
