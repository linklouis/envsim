package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.simutils.TerrainBlendRadii;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyControlMode;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Everything on the Settings page, grouped into cards. Each setting has a name, a button for each choice (or a single
 * button), and a line saying what it does. Choices take effect, and are saved, the moment they are pressed.
 * <p>
 * Some settings can also be changed elsewhere (the unit system from the agent inspector, the default terrain from the
 * New Game page), so {@link #refresh()} should be called whenever the page is shown.
 * </p>
 */
public class SettingsContent extends VBox {
    private static final String CARD_STYLE = "-fx-background-color: rgba(40, 40, 40, 0.6); -fx-background-radius: 6; "
            + "-fx-border-color: #444; -fx-border-radius: 6; -fx-padding: 14;";
    private static final String HINT_STYLE = "-fx-font-size: 11px; -fx-font-weight: normal;";
    /** How wide the names in front of the terrain blend sliders are, so the sliders line up */
    private static final double PAIR_LABEL_WIDTH = 110;
    private static final String NAME_STYLE = "-fx-font-size: 13px; -fx-font-weight: bold;";
    private static final File TERRAIN_DIRECTORY = new File("environments");
    private static final String TERRAIN_EXTENSION = ".terrain";

    private static final Map<DifficultyControlMode, String> DIFFICULTY_CONTROL_DESCRIPTIONS = Map.of(
            DifficultyControlMode.HEURISTIC, "The original rule-based annealing moves the difficulty. The learned controller stays out of the way.",
            DifficultyControlMode.LEARNING, "The learned controller moves the difficulty, keeps improving as it plays, and saves what it learned.",
            DifficultyControlMode.LEARNED, "The learned controller exactly as it was last saved. It never explores and never changes.");

    /** Redraws each setting from what is currently saved. */
    private final List<Runnable> refreshers = new ArrayList<>();

    public SettingsContent() {
        super(14);
        // Leaves room for the scroll bar, so it doesn't sit on top of the cards
        setPadding(new Insets(0, 10, 0, 0));
        getChildren().addAll(
                createCard("DISPLAY",
                        createFrameRateSetting(),
                        createUnitSystemSetting(),
                        createTerrainBlendSettings()),
                createCard("SIMULATION",
                        createDifficultyControlSetting(),
                        createDefaultTerrainSetting()),
                createCard("STATS CHARTS",
                        createChartRangeSetting(),
                        createChartResetSetting()));
    }

    /**
     * Shows what is saved right now, since some settings can be changed from other places.
     */
    public void refresh() {
        refreshers.forEach(Runnable::run);
    }


    /*
     * The settings:
     */

    private @NotNull Node createFrameRateSetting() {
        return createSetting("Maximum frame rate",
                "The world can't be drawn more than 60 times a second, so these are the limits that divide evenly into 60 (frames per second). "
                        + "A lower limit leaves more of the computer to the simulation.",
                createChoiceRow(AppSettings.MAX_FRAMES_PER_SECOND_CHOICES, String::valueOf,
                        AppSettings::getMaxFramesPerSecond, AppSettings::setMaxFramesPerSecond));
    }

    private @NotNull Node createUnitSystemSetting() {
        return createSetting("Units",
                "What lengths, speeds and masses are shown in, here and in the agent inspector. Pixels are what the simulation uses itself.",
                createChoiceRow(Arrays.asList(UnitSystem.values()), UnitSystem::getDisplayName,
                        AppSettings::getUnitSystem, AppSettings::setUnitSystem));
    }

    /**
     * An overall blend amount, then for every pair of terrain types, how far they blend into each other and how round
     * their meeting is, and a button to put them all back.
     */
    private @NotNull Node createTerrainBlendSettings() {
        List<Runnable> resetters = new ArrayList<>();

        Slider amountSlider = createSettingSlider(0, AppSettings.MAX_TERRAIN_BLEND_AMOUNT, 0.05,
                AppSettings::getTerrainBlendAmount, AppSettings::setTerrainBlendAmount,
                amount -> String.format(Locale.US, "%.0f%%", amount * 100));
        resetters.add(() -> amountSlider.setValue(AppSettings.DEFAULT_TERRAIN_BLEND_AMOUNT));
        HBox amountRow = createLabeledRow("Overall", amountSlider);

        // Column headings over the two sliders of each pair
        Label reachHeading = createColumnHeading("Reach");
        Label roundnessHeading = createColumnHeading("Roundness");
        Region labelSpace = new Region();
        labelSpace.setMinWidth(PAIR_LABEL_WIDTH);
        HBox headings = new HBox(10, labelSpace, reachHeading, roundnessHeading);
        HBox.setHgrow(reachHeading, Priority.ALWAYS);
        HBox.setHgrow(roundnessHeading, Priority.ALWAYS);

        VBox rows = new VBox(6, amountRow, headings);
        for (TerrainBlendRadii.Pair pair : TerrainBlendRadii.allPairs()) {
            TerrainType first = pair.first();
            TerrainType second = pair.second();
            Slider reachSlider = createSettingSlider(0, AppSettings.MAX_TERRAIN_BLEND_RADIUS, 0.5,
                    () -> AppSettings.getTerrainBlendRadii().between(first, second),
                    radius -> AppSettings.setTerrainBlendRadius(first, second, radius),
                    radius -> radius <= 0 ? "Hard edge" : String.format(Locale.US, "%.1f tiles", radius));
            Slider roundnessSlider = createSettingSlider(0, 1, 0.05,
                    () -> AppSettings.getTerrainBlendRadii().roundnessBetween(first, second),
                    roundness -> AppSettings.setTerrainBlendRoundness(first, second, roundness),
                    roundness -> String.format(Locale.US, "%.0f%%", roundness * 100));
            resetters.add(() -> {
                reachSlider.setValue(AppSettings.blendsByDefault(first, second) ? AppSettings.DEFAULT_TERRAIN_BLEND_RADIUS : 0);
                roundnessSlider.setValue(AppSettings.defaultBlendRoundness(first, second));
            });
            rows.getChildren().add(createLabeledRow(terrainName(first) + " – " + terrainName(second), reachSlider, roundnessSlider));
        }

        Button resetButton = createButton("Reset All", () -> resetters.forEach(Runnable::run));
        return createSetting("Terrain blend",
                "Overall scales every pair's reach at once. Reach is how many tiles a pair of terrains reaches into each "
                        + "other where they meet, and zero is a hard edge. Roundness is how they meet: at 0% they reach into "
                        + "each other in ragged patches and islands, and at 100% they meet along a smooth, rounded edge that "
                        + "fades from one to the other. It only changes how the terrain looks, not how it works.",
                rows, resetButton);
    }

    /**
     * A row with a name on the left, then each slider followed by the label showing its value.
     * {@link #createSettingSlider} hangs each value label on its slider's user data.
     */
    private static @NotNull HBox createLabeledRow(@NotNull String name, @NotNull Slider... sliders) {
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("caption-label");
        nameLabel.setMinWidth(PAIR_LABEL_WIDTH);

        HBox row = new HBox(10, nameLabel);
        for (Slider slider : sliders) {
            HBox sliderWithValue = new HBox(8, slider, (Label) slider.getUserData());
            sliderWithValue.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(slider, Priority.ALWAYS);
            HBox.setHgrow(sliderWithValue, Priority.ALWAYS);
            // Every column the same width, so the sliders line up under their headings
            sliderWithValue.setPrefWidth(0);
            row.getChildren().add(sliderWithValue);
        }
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static @NotNull Label createColumnHeading(@NotNull String text) {
        Label heading = new Label(text);
        heading.getStyleClass().add("caption-label");
        heading.setStyle(HINT_STYLE);
        heading.setMaxWidth(Double.MAX_VALUE);
        heading.setPrefWidth(0);
        return heading;
    }

    /**
     * A slider for a number setting, with a label showing its value, which is kept in the slider's user data.
     * Redrawing the terrain at each step of a drag would be slow, so the setting only changes once the slider is let go.
     */
    private @NotNull Slider createSettingSlider(double minimum, double maximum, double step, @NotNull Supplier<Double> currentValue,
                                                @NotNull Consumer<Double> onChosen, @NotNull Function<Double, String> describe) {
        Slider slider = new Slider(minimum, maximum, currentValue.get());
        slider.setBlockIncrement(step);
        slider.setMajorTickUnit(step);
        slider.setMinorTickCount(0);
        slider.setSnapToTicks(true);
        slider.setFocusTraversable(false);

        Label valueLabel = new Label();
        valueLabel.getStyleClass().add("value-label");
        valueLabel.setMinWidth(70);
        slider.setUserData(valueLabel);

        Runnable showValue = () -> valueLabel.setText(describe.apply(slider.getValue()));
        showValue.run();
        slider.valueProperty().addListener((_, _, _) -> {
            showValue.run();
            if (!slider.isValueChanging()) onChosen.accept(slider.getValue());
        });
        slider.valueChangingProperty().addListener((_, _, isChanging) -> {
            if (!isChanging) onChosen.accept(slider.getValue());
        });
        refreshers.add(() -> {
            slider.setValue(currentValue.get());
            showValue.run();
        });
        return slider;
    }

    private static @NotNull String terrainName(@NotNull TerrainType terrainType) {
        return switch (terrainType) {
            case DESERT -> "Desert";
            case STANDARD -> "Grass";
            case MARSH -> "Marsh";
            case WATER -> "Water";
        };
    }

    private @NotNull Node createDifficultyControlSetting() {
        Label descriptionLabel = createHint("");
        Runnable updateDescription = () -> descriptionLabel.setText(
                DIFFICULTY_CONTROL_DESCRIPTIONS.get(AppSettings.getDifficultyControlMode()) + " Takes effect the next time EnvSim starts.");
        refreshers.add(updateDescription);
        updateDescription.run();

        HBox choices = createChoiceRow(Arrays.asList(DifficultyControlMode.values()), DifficultyControlMode::getDisplayName,
                AppSettings::getDifficultyControlMode, difficultyControlMode -> {
                    try {
                        AppSettings.setDifficultyControlMode(difficultyControlMode);
                    } catch (IOException exception) {
                        Popups.showError("Save Failed", "Could not save the difficulty control setting", exception.getMessage());
                    }
                    updateDescription.run();
                });
        return createSetting("Difficulty control", null, choices, descriptionLabel);
    }

    private @NotNull Node createDefaultTerrainSetting() {
        Button chooseButton = createButton("", this::chooseDefaultTerrain);
        Runnable updateButton = () -> chooseButton.setText(AppSettings.getDefaultTerrainName() + "  ▾");
        refreshers.add(updateButton);
        updateButton.run();

        return createSetting("Default terrain", "The terrain that is selected when you start a new game.", chooseButton);
    }

    private void chooseDefaultTerrain() {
        File[] terrainFiles = TERRAIN_DIRECTORY.listFiles((_, fileName) -> fileName.endsWith(TERRAIN_EXTENSION));
        if (terrainFiles == null || terrainFiles.length == 0) {
            Popups.showError("No Terrains", "There are no saved terrains yet.", "Terrains are kept in the 'environments' folder.");
            return;
        }
        Arrays.sort(terrainFiles);
        List<String> terrainNames = Arrays.stream(terrainFiles)
                .map(terrainFile -> terrainFile.getName().substring(0, terrainFile.getName().length() - TERRAIN_EXTENSION.length()))
                .toList();

        Popups.chooseOne("Default Terrain", "Choose the default terrain", "Terrain:", terrainNames, AppSettings.getDefaultTerrainName())
                .ifPresent(terrainName -> {
                    try {
                        AppSettings.setDefaultTerrainName(terrainName);
                    } catch (IOException exception) {
                        Popups.showError("Save Failed", "Could not save the default terrain", exception.getMessage());
                    }
                    refresh();
                });
    }

    private @NotNull Node createChartRangeSetting() {
        return createSetting("Min and max lines on charts",
                "Whether the stats charts of averages (size, vision, field of view, food preference, attack and defense) also show the smallest and largest value. "
                        + "Each chart has its own Range button, and a chart you've switched yourself keeps its own choice.",
                createChoiceRow(List.of(true, false), shown -> shown ? "Shown" : "Hidden",
                        AppSettings::areChartRangesShownByDefault, AppSettings::setChartRangesShownByDefault));
    }

    private @NotNull Node createChartResetSetting() {
        Button resetButton = createButton("Reset Chart Choices", () -> {
            boolean confirmed = Popups.confirm("Reset Charts", "Reset every chart?",
                    "Every stats chart goes back to its default Log and Range choice.");
            if (confirmed) AppSettings.resetChartChoices();
        });
        return createSetting("Chart choices", "Forgets every Log and Range button you have pressed on the stats charts.", resetButton);
    }


    /*
     * Building blocks:
     */

    private static @NotNull VBox createCard(@NotNull String title, @NotNull Node... settings) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("telemetry-category-label");

        VBox card = new VBox(16, titleLabel);
        card.getChildren().addAll(settings);
        card.setStyle(CARD_STYLE);
        return card;
    }

    /**
     * @param hint     What the setting does, shown under the controls. {@code null} if the caller adds its own.
     * @param controls The buttons for the setting, followed by anything else that goes under its name
     */
    private static @NotNull VBox createSetting(@NotNull String name, @Nullable String hint, @NotNull Node... controls) {
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("value-label");
        nameLabel.setStyle(NAME_STYLE);

        VBox setting = new VBox(6, nameLabel);
        setting.getChildren().addAll(controls);
        if (hint != null) setting.getChildren().add(createHint(hint));
        return setting;
    }

    private static @NotNull Label createHint(@NotNull String text) {
        Label hintLabel = new Label(text);
        hintLabel.getStyleClass().add("caption-label");
        hintLabel.setStyle(HINT_STYLE);
        hintLabel.setWrapText(true);
        hintLabel.setMinHeight(Region.USE_PREF_SIZE);
        return hintLabel;
    }

    /**
     * A row with a button for each choice, where the button for the current choice is highlighted.
     */
    private <T> @NotNull HBox createChoiceRow(@NotNull List<T> choices, @NotNull Function<T, String> nameOf,
                                              @NotNull Supplier<T> currentChoice, @NotNull Consumer<T> onChosen) {
        HBox row = new HBox(8);
        List<Button> buttons = new ArrayList<>();
        Runnable highlightCurrentChoice = () -> {
            for (int choiceIndex = 0; choiceIndex < buttons.size(); choiceIndex++) {
                boolean isCurrent = choices.get(choiceIndex).equals(currentChoice.get());
                buttons.get(choiceIndex).getStyleClass().removeAll("sim-button", "selected-button");
                buttons.get(choiceIndex).getStyleClass().add(isCurrent ? "selected-button" : "sim-button");
            }
        };

        for (T choice : choices) {
            Button button = createButton(nameOf.apply(choice), () -> {
                onChosen.accept(choice);
                highlightCurrentChoice.run();
            });
            buttons.add(button);
            row.getChildren().add(button);
        }
        refreshers.add(highlightCurrentChoice);
        highlightCurrentChoice.run();
        return row;
    }

    private static @NotNull Button createButton(@NotNull String text, @NotNull Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("sim-button");
        button.setFocusTraversable(false);
        button.setStyle("-fx-font-size: 13px; -fx-padding: 6 16;");
        button.setOnAction(_ -> action.run());
        return button;
    }
}
