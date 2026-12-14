package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.TerrainLibrary;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.simutils.TerrainBlendRadii;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyControlMode;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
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
 * Everything on the Settings page. A list of categories down the left side picks which page is shown on the right.
 * Each page is made of groups of rows, and each row has the setting's name and a short description on the left and
 * its control on the right. Choices take effect, and are saved, the moment they are made.
 * <p>
 * Some settings can also be changed elsewhere (the unit system from the agent inspector, the default terrain from the
 * New Game page), so {@link #refresh()} should be called whenever the page is shown.
 * </p>
 * <p>
 * The look comes from the {@code settings-} and {@code segment} classes in style.css.
 * </p>
 */
public class SettingsContent extends HBox {
    private static final double SIDEBAR_WIDTH = 170;
    /** How wide a slider or drop-down box on the right of a row is */
    private static final double WIDE_CONTROL_WIDTH = 230;
    /** How wide the names in front of the terrain blend sliders are, so the sliders line up */
    private static final double PAIR_LABEL_WIDTH = 120;
    private static final double SLIDER_VALUE_WIDTH = 70;
    private static final File TERRAIN_DIRECTORY = new File("environments");
    private static final String TERRAIN_EXTENSION = ".terrain";

    private static final Map<DifficultyControlMode, String> DIFFICULTY_CONTROL_DESCRIPTIONS = Map.of(
            DifficultyControlMode.HEURISTIC, "The original rule-based annealing moves the difficulty. The learned controller stays out of the way.",
            DifficultyControlMode.LEARNING, "The learned controller moves the difficulty, keeps improving as it plays, and saves what it learned.",
            DifficultyControlMode.LEARNED, "The learned controller exactly as it was last saved. It never explores and never changes.");

    /** Redraws each setting from what is currently saved. */
    private final List<Runnable> refreshers = new ArrayList<>();

    private final VBox sidebar = new VBox(2);
    private final ScrollPane pageScrollPane = new ScrollPane();
    private final List<Button> sidebarButtons = new ArrayList<>();
    /** Holds the group of terrain pairs, which is made again when the terrain library's terrain types change */
    private final VBox terrainBlendPairsHolder = new VBox();
    /** The refreshers of the sliders in the group of terrain pairs, so they can be thrown away with it */
    private final List<Runnable> terrainBlendPairRefreshers = new ArrayList<>();
    /** The terrain types the group of terrain pairs was made for */
    private List<TerrainType> terrainTypesOfBlendPairs = List.of();

    public SettingsContent() {
        super(20);
        VBox.setVgrow(this, Priority.ALWAYS);

        sidebar.getStyleClass().add("settings-sidebar");
        sidebar.setMinWidth(SIDEBAR_WIDTH);
        sidebar.setPrefWidth(SIDEBAR_WIDTH);
        sidebar.setMaxWidth(SIDEBAR_WIDTH);

        pageScrollPane.getStyleClass().add("transparent-scroll-pane");
        pageScrollPane.setFitToWidth(true);
        pageScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        HBox.setHgrow(pageScrollPane, Priority.ALWAYS);

        addPage("Display", createPage("Display", "How the world and its numbers are shown.",
                createGroup(null, null, createFrameRateSetting(), createUnitSystemSetting())));
        addPage("Terrain", createPage("Terrain", "How neighboring terrains blend into each other. This only changes how the terrain looks, not how it works.",
                createGroup(null, null, createBlendAmountSetting()),
                terrainBlendPairsHolder));
        rebuildTerrainBlendPairsIfTerrainTypesChanged();
        addPage("Simulation", createPage("Simulation", "How a game runs.",
                createGroup(null, null, createDifficultyControlSetting(), createDefaultTerrainSetting())));
        addPage("Stats Charts", createPage("Stats Charts", "How the charts on the stats screen start out.",
                createGroup(null, null, createChartRangeSetting(), createChartResetSetting())));

        getChildren().addAll(sidebar, pageScrollPane);
        sidebarButtons.getFirst().fire();
    }

    /**
     * Shows what is saved right now, since some settings can be changed from other places.
     */
    public void refresh() {
        rebuildTerrainBlendPairsIfTerrainTypesChanged();
        refreshers.forEach(Runnable::run);
    }

    /**
     * Makes the group of terrain pairs again if terrain types have been added, removed or renamed in the terrain library.
     */
    private void rebuildTerrainBlendPairsIfTerrainTypesChanged() {
        List<TerrainType> terrainTypes;
        try {
            terrainTypes = TerrainLibrary.load();
        } catch (IOException exception) {
            terrainTypes = TerrainType.BUILT_IN_TERRAIN_TYPES;
        }
        if (describeNamesAndIds(terrainTypes).equals(describeNamesAndIds(terrainTypesOfBlendPairs))) return;

        terrainTypesOfBlendPairs = terrainTypes;
        refreshers.removeAll(terrainBlendPairRefreshers);
        int firstNewRefresher = refreshers.size();
        Node pairsGroup = createTerrainBlendPairsGroup(terrainTypes);
        terrainBlendPairRefreshers.clear();
        terrainBlendPairRefreshers.addAll(refreshers.subList(firstNewRefresher, refreshers.size()));
        terrainBlendPairsHolder.getChildren().setAll(pairsGroup);
    }

    private static @NotNull List<String> describeNamesAndIds(@NotNull List<TerrainType> terrainTypes) {
        List<String> description = new ArrayList<>();
        for (TerrainType terrainType : terrainTypes) {
            description.add(terrainType.getId() + "=" + terrainType.getDisplayName());
        }
        return description;
    }


    /*
     * Pages:
     */

    /**
     * Adds a category to the sidebar, which shows {@code page} when it is clicked.
     */
    private void addPage(@NotNull String name, @NotNull Node page) {
        Button sidebarButton = new Button(name);
        sidebarButton.getStyleClass().setAll("button", "settings-nav-item");
        sidebarButton.setMaxWidth(Double.MAX_VALUE);
        sidebarButton.setAlignment(Pos.CENTER_LEFT);
        sidebarButton.setFocusTraversable(false);
        sidebarButton.setOnAction(_ -> {
            for (Button otherButton : sidebarButtons) {
                otherButton.getStyleClass().remove("settings-nav-item-selected");
            }
            sidebarButton.getStyleClass().add("settings-nav-item-selected");
            pageScrollPane.setContent(page);
            pageScrollPane.setVvalue(0);
        });
        sidebarButtons.add(sidebarButton);
        sidebar.getChildren().add(sidebarButton);
    }

    private static @NotNull VBox createPage(@NotNull String title, @NotNull String subtitle, @NotNull Node... groups) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("settings-page-title");
        Label subtitleLabel = createDescription(subtitle);

        VBox header = new VBox(4, titleLabel, subtitleLabel);
        VBox page = new VBox(18, header);
        page.getChildren().addAll(groups);
        // Leaves room for the scroll bar, so it doesn't sit on top of the groups
        page.setPadding(new Insets(2, 12, 12, 0));
        return page;
    }

    /**
     * A box of rows with lines between them.
     *
     * @param title         A heading over the box, or {@code null} for none
     * @param headerControl Something to put at the right end of the heading, such as a reset button, or {@code null}
     */
    private static @NotNull VBox createGroup(@Nullable String title, @Nullable Node headerControl, @NotNull Node... rows) {
        VBox box = new VBox();
        box.getStyleClass().add("settings-group");
        for (int rowIndex = 0; rowIndex < rows.length; rowIndex++) {
            if (rowIndex > 0) box.getChildren().add(createDivider());
            box.getChildren().add(rows[rowIndex]);
        }

        if (title == null) return box;

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("settings-group-title");
        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(10, titleLabel, spacer);
        if (headerControl != null) header.getChildren().add(headerControl);
        header.setAlignment(Pos.CENTER_LEFT);
        return new VBox(8, header, box);
    }

    private static @NotNull Region createDivider() {
        Region divider = new Region();
        divider.getStyleClass().add("settings-divider");
        divider.setMinHeight(1);
        divider.setPrefHeight(1);
        divider.setMaxHeight(1);
        return divider;
    }

    /**
     * A row with the setting's name and description on the left and its control on the right.
     */
    private static @NotNull HBox createRow(@NotNull String name, @NotNull String description, @NotNull Node control) {
        return createRow(name, createDescription(description), null, control);
    }

    /**
     * @param descriptionLabel The description, as a label the caller can keep changing
     * @param badgeText        A small tag next to the name, such as "Needs restart", or {@code null} for none
     */
    private static @NotNull HBox createRow(@NotNull String name, @NotNull Label descriptionLabel, @Nullable String badgeText,
                                           @NotNull Node control) {
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("settings-name");
        HBox nameRow = new HBox(8, nameLabel);
        nameRow.setAlignment(Pos.CENTER_LEFT);
        if (badgeText != null) {
            Label badgeLabel = new Label(badgeText);
            badgeLabel.getStyleClass().add("settings-badge");
            nameRow.getChildren().add(badgeLabel);
        }

        // Takes whatever width the control leaves, and wraps the description to fit. Its preferred width isn't set to
        // zero to share the row, since the description would then be measured one word per line and make the row huge.
        VBox textColumn = new VBox(3, nameRow, descriptionLabel);
        HBox.setHgrow(textColumn, Priority.ALWAYS);
        textColumn.setMinWidth(0);

        HBox controlColumn = new HBox(control);
        controlColumn.setAlignment(Pos.CENTER_RIGHT);
        controlColumn.setMinWidth(Region.USE_PREF_SIZE);

        HBox row = new HBox(24, textColumn, controlColumn);
        row.getStyleClass().add("settings-row");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static @NotNull Label createDescription(@NotNull String text) {
        Label descriptionLabel = new Label(text);
        descriptionLabel.getStyleClass().add("settings-description");
        descriptionLabel.setWrapText(true);
        descriptionLabel.setMinHeight(Region.USE_PREF_SIZE);
        return descriptionLabel;
    }


    /*
     * The settings:
     */

    private @NotNull Node createFrameRateSetting() {
        return createRow("Maximum frame rate",
                "Frames per second. The world can't be drawn more than 60 times a second, so these divide evenly into 60. "
                        + "A lower limit leaves more of the computer to the simulation.",
                createSegmentedControl(AppSettings.MAX_FRAMES_PER_SECOND_CHOICES, String::valueOf,
                        AppSettings::getMaxFramesPerSecond, AppSettings::setMaxFramesPerSecond));
    }

    private @NotNull Node createUnitSystemSetting() {
        return createRow("Units",
                "What lengths, speeds and masses are shown in, here and in the agent inspector. Pixels are what the simulation uses itself.",
                createSegmentedControl(Arrays.asList(UnitSystem.values()), UnitSystem::getDisplayName,
                        AppSettings::getUnitSystem, AppSettings::setUnitSystem));
    }

    private @NotNull Node createBlendAmountSetting() {
        Slider amountSlider = createSettingSlider(0, AppSettings.MAX_TERRAIN_BLEND_AMOUNT, 0.05,
                AppSettings::getTerrainBlendAmount, AppSettings::setTerrainBlendAmount,
                amount -> String.format(Locale.US, "%.0f%%", amount * 100));
        HBox sliderWithValue = createSliderWithValue(amountSlider);
        sliderWithValue.setPrefWidth(WIDE_CONTROL_WIDTH);
        return createRow("Overall blend", "Scales the reach of every pair of terrains below at once.", sliderWithValue);
    }

    /**
     * For every pair of terrain types, how far they blend into each other and how round their meeting is, with a button
     * to put them all back.
     */
    private @NotNull Node createTerrainBlendPairsGroup(@NotNull List<TerrainType> terrainTypes) {
        List<Runnable> resetters = new ArrayList<>();

        // Column headings over the two sliders of each pair
        Label reachHeading = createColumnHeading("Reach");
        Label roundnessHeading = createColumnHeading("Roundness");
        Region labelSpace = new Region();
        labelSpace.setMinWidth(PAIR_LABEL_WIDTH);
        HBox headings = new HBox(16, labelSpace, reachHeading, roundnessHeading);
        headings.getStyleClass().addAll("settings-row", "settings-compact-row");
        HBox.setHgrow(reachHeading, Priority.ALWAYS);
        HBox.setHgrow(roundnessHeading, Priority.ALWAYS);

        List<Node> rows = new ArrayList<>();
        rows.add(headings);
        for (TerrainBlendRadii.Pair pair : TerrainBlendRadii.allPairs(terrainTypes)) {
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
            rows.add(createPairRow(terrainName(first) + " – " + terrainName(second), reachSlider, roundnessSlider));
        }

        Label explanationLabel = createDescription("Reach is how many tiles two terrains reach into each other where they "
                + "meet, and zero is a hard edge. Roundness is how they meet: at 0% in ragged patches and islands, and at "
                + "100% along a smooth, rounded edge that fades from one to the other.");
        explanationLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(explanationLabel, Priority.ALWAYS);
        HBox explanationRow = new HBox(explanationLabel);
        explanationRow.getStyleClass().add("settings-row");
        rows.add(explanationRow);

        Button resetButton = createButton("Reset All", () -> resetters.forEach(Runnable::run));
        resetButton.getStyleClass().add("settings-small-button");
        return createGroup("Between each pair of terrains", resetButton, rows.toArray(Node[]::new));
    }

    /**
     * A row with a name on the left, then each slider followed by the label showing its value.
     * {@link #createSettingSlider} hangs each value label on its slider's user data.
     */
    private static @NotNull HBox createPairRow(@NotNull String name, @NotNull Slider... sliders) {
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("settings-name");
        nameLabel.setMinWidth(PAIR_LABEL_WIDTH);
        nameLabel.setPrefWidth(PAIR_LABEL_WIDTH);

        HBox row = new HBox(16, nameLabel);
        for (Slider slider : sliders) {
            HBox sliderWithValue = createSliderWithValue(slider);
            // Every column the same width, so the sliders line up under their headings
            sliderWithValue.setPrefWidth(0);
            row.getChildren().add(sliderWithValue);
        }
        row.getStyleClass().addAll("settings-row", "settings-compact-row");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static @NotNull HBox createSliderWithValue(@NotNull Slider slider) {
        Label valueLabel = (Label) slider.getUserData();
        HBox sliderWithValue = new HBox(10, slider, valueLabel);
        sliderWithValue.setAlignment(Pos.CENTER_LEFT);
        slider.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(slider, Priority.ALWAYS);
        sliderWithValue.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(sliderWithValue, Priority.ALWAYS);
        return sliderWithValue;
    }

    private static @NotNull Label createColumnHeading(@NotNull String text) {
        Label heading = new Label(text);
        heading.getStyleClass().add("settings-column-heading");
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
        valueLabel.getStyleClass().add("settings-value");
        valueLabel.setMinWidth(SLIDER_VALUE_WIDTH);
        valueLabel.setPrefWidth(SLIDER_VALUE_WIDTH);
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
        return terrainType.getDisplayName();
    }

    private @NotNull Node createDifficultyControlSetting() {
        Label descriptionLabel = createDescription("");
        Runnable updateDescription = () -> descriptionLabel.setText(
                DIFFICULTY_CONTROL_DESCRIPTIONS.get(AppSettings.getDifficultyControlMode()) + " Takes effect the next time EnvSim starts.");
        refreshers.add(updateDescription);
        updateDescription.run();

        HBox choices = createSegmentedControl(Arrays.asList(DifficultyControlMode.values()), DifficultyControlMode::getDisplayName,
                AppSettings::getDifficultyControlMode, difficultyControlMode -> {
                    try {
                        AppSettings.setDifficultyControlMode(difficultyControlMode);
                    } catch (IOException exception) {
                        Popups.showError("Save Failed", "Could not save the difficulty control setting", exception.getMessage());
                    }
                    updateDescription.run();
                });
        return createRow("Difficulty control", descriptionLabel, "Needs restart", choices);
    }

    private @NotNull Node createDefaultTerrainSetting() {
        // Looks like a drop-down box, and opens a list of the saved terrains
        Button chooseButton = new Button();
        chooseButton.getStyleClass().setAll("button", "settings-select");
        chooseButton.setFocusTraversable(false);
        chooseButton.setOnAction(_ -> chooseDefaultTerrain());
        chooseButton.setPrefWidth(WIDE_CONTROL_WIDTH);
        chooseButton.setAlignment(Pos.CENTER_LEFT);
        Label arrowLabel = new Label("▾");
        arrowLabel.getStyleClass().add("settings-value");
        chooseButton.setGraphic(arrowLabel);
        chooseButton.setContentDisplay(ContentDisplay.RIGHT);
        chooseButton.setGraphicTextGap(8);
        Runnable updateButton = () -> chooseButton.setText(AppSettings.getDefaultTerrainName());
        refreshers.add(updateButton);
        updateButton.run();

        return createRow("Default terrain", "The terrain that is picked when you start a new game.", chooseButton);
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
        return createRow("Min and max lines",
                "Whether charts of averages (size, vision, field of view, food preference, attack and defense) also show the "
                        + "smallest and largest value. A chart you've switched with its own Range button keeps its own choice.",
                createSegmentedControl(List.of(true, false), shown -> shown ? "Shown" : "Hidden",
                        AppSettings::areChartRangesShownByDefault, AppSettings::setChartRangesShownByDefault));
    }

    private @NotNull Node createChartResetSetting() {
        Button resetButton = createButton("Reset Chart Choices", () -> {
            boolean confirmed = Popups.confirm("Reset Charts", "Reset every chart?",
                    "Every stats chart goes back to its default Log and Range choice.");
            if (confirmed) AppSettings.resetChartChoices();
        });
        return createRow("Chart choices", "Forgets every Log and Range button you have pressed on the stats charts.", resetButton);
    }


    /*
     * Building blocks:
     */

    /**
     * Buttons joined into one bar, one for each choice, where the button for the current choice is filled in.
     */
    private <T> @NotNull HBox createSegmentedControl(@NotNull List<T> choices, @NotNull Function<T, String> nameOf,
                                                     @NotNull Supplier<T> currentChoice, @NotNull Consumer<T> onChosen) {
        HBox segmentedControl = new HBox();
        segmentedControl.setMaxWidth(Region.USE_PREF_SIZE);
        List<Button> buttons = new ArrayList<>();
        Runnable highlightCurrentChoice = () -> {
            for (int choiceIndex = 0; choiceIndex < buttons.size(); choiceIndex++) {
                boolean isCurrent = choices.get(choiceIndex).equals(currentChoice.get());
                buttons.get(choiceIndex).getStyleClass().remove("segment-selected");
                if (isCurrent) buttons.get(choiceIndex).getStyleClass().add("segment-selected");
            }
        };

        for (int choiceIndex = 0; choiceIndex < choices.size(); choiceIndex++) {
            T choice = choices.get(choiceIndex);
            Button button = new Button(nameOf.apply(choice));
            button.getStyleClass().setAll("button", "segment");
            // The ends of the bar are rounded, and the buttons between them are square so they join up
            if (choiceIndex == 0) button.getStyleClass().add("segment-first");
            if (choiceIndex == choices.size() - 1) button.getStyleClass().add("segment-last");
            button.setFocusTraversable(false);
            button.setOnAction(_ -> {
                onChosen.accept(choice);
                highlightCurrentChoice.run();
            });
            buttons.add(button);
            segmentedControl.getChildren().add(button);
        }
        refreshers.add(highlightCurrentChoice);
        highlightCurrentChoice.run();
        return segmentedControl;
    }

    private static @NotNull Button createButton(@NotNull String text, @NotNull Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().addAll("sim-button", "settings-button");
        button.setFocusTraversable(false);
        button.setOnAction(_ -> action.run());
        return button;
    }
}
