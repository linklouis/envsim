package edu.msoe.envsim.utilities.apputils.ui.lab;

import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.entities.Food.FoodType;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.FoodLibrary;
import edu.msoe.envsim.utilities.apputils.TerrainLibrary;
import edu.msoe.envsim.utilities.apputils.ui.common.EscapableColorPicker;
import edu.msoe.envsim.utilities.apputils.ui.common.Popups;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.fertility.FoodHabitat;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleFunction;

import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createColumnHeading;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSettingsButton;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSettingsDescription;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSettingsRow;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.markAsDanger;

/**
 * The Food Types page: the foods in the {@link FoodLibrary}, which every new game is played with. The list on the left
 * picks a food, and the right side edits it: its name and color, where it grows, how fast it grows, and how big it gets.
 * Foods can be added, copied, deleted, and the built-in foods put back.
 * <p>
 * Every change is saved the moment it is made, and applies to the next new game. A game that is already going keeps
 * the foods it was started with.
 * </p>
 * <p>
 * The look comes from the same {@code settings-} classes in style.css as the Settings page.
 * </p>
 */
public class FoodTypesContent extends HBox {
    private static final double FOOD_LIST_WIDTH = 190;
    private static final double TERRAIN_LABEL_WIDTH = 90;
    private static final double SLIDER_VALUE_WIDTH = 90;
    private static final double WIDE_CONTROL_WIDTH = 260;
    private static final String NEW_FOOD_NAME = "New Food";

    /*
     * The ranges of the sliders. A food from the library file can be past the end of one, and then that slider is
     * stretched to fit it.
     */
    private static final double MAX_GROWTH_WEIGHT = 3;
    private static final double MAX_WATER_EDGE_WEIGHT = 60;
    private static final double MAX_PREFERRED_WATER_DISTANCE = 10;
    private static final double SMALLEST_WATER_EDGE_WIDTH = 0.5;
    private static final double MAX_WATER_EDGE_WIDTH = 10;
    private static final double SMALLEST_TICKS_TO_GROW_HALFWAY = 10;
    private static final double MAX_TICKS_TO_GROW_HALFWAY = 3000;
    private static final double SMALLEST_FOOD_SIZE = 1;
    private static final double MAX_FOOD_SIZE = 100;

    private final List<FoodType> foodTypes = new ArrayList<>();
    private int selectedIndex = 0;
    /** Set while the controls are being filled in from a food, so that doesn't count as the player changing them */
    private boolean fillingInControls = false;

    private final VBox foodList = new VBox(2);
    private final Button deleteButton;
    private final Label problemLabel = new Label();
    private final Label libraryStatusLabel = new Label();
    private final ScrollPane editorScrollPane = new ScrollPane();

    private final TextField nameField = new TextField();
    private final EscapableColorPicker colorPicker = new EscapableColorPicker();
    /** What the selected food was called before the player started typing. It goes back to this if the typed name can't be used. */
    private String nameBeforeTyping = "";
    /** The terrain types in the terrain library, which get a row each in "Where it grows" */
    private List<TerrainType> terrainTypes = List.of();
    /** Holds a row for each terrain type, which are made again when the terrain library changes */
    private final VBox terrainRowsBox = new VBox();
    /** By terrain type id */
    private final Map<String, NumberControl> growthWeightControls = new LinkedHashMap<>();
    /** By terrain type id */
    private final Map<String, NumberControl> waterEdgeWeightControls = new LinkedHashMap<>();
    private final NumberControl preferredWaterDistanceControl;
    private final NumberControl waterEdgeWidthControl;
    private final NumberControl ticksToGrowHalfwayControl;
    private final NumberControl smallestSizeControl;
    private final NumberControl largestSizeControl;

    public FoodTypesContent() {
        super(20);
        VBox.setVgrow(this, Priority.ALWAYS);

        // ---- The list of foods ----
        ScrollPane foodListScrollPane = new ScrollPane(foodList);
        foodListScrollPane.getStyleClass().add("transparent-scroll-pane");
        foodListScrollPane.setFitToWidth(true);
        foodListScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(foodListScrollPane, Priority.ALWAYS);

        Button addButton = createSettingsButton("Add Food", this::addFood);
        Button restoreButton = createSettingsButton("Restore Built-in Foods", this::restoreBuiltInFoods);
        addButton.setMaxWidth(Double.MAX_VALUE);
        restoreButton.setMaxWidth(Double.MAX_VALUE);

        VBox listColumn = new VBox(10, foodListScrollPane, addButton, restoreButton);
        listColumn.getStyleClass().add("settings-sidebar");
        listColumn.setMinWidth(FOOD_LIST_WIDTH);
        listColumn.setPrefWidth(FOOD_LIST_WIDTH);
        listColumn.setMaxWidth(FOOD_LIST_WIDTH);

        // ---- The selected food ----
        nameField.getStyleClass().add("popup-text-field");
        // Otherwise opening the page hands them the focus, which scrolls the page part way down
        nameField.setFocusTraversable(false);
        colorPicker.setFocusTraversable(false);
        nameField.setPrefWidth(WIDE_CONTROL_WIDTH);
        nameField.focusedProperty().addListener((_, _, focused) -> {
            if (focused) nameBeforeTyping = foodTypes.get(selectedIndex).getDisplayName();
        });
        nameField.textProperty().addListener((_, _, _) -> onControlsChanged());
        colorPicker.setOnAction(_ -> onControlsChanged());
        Button duplicateButton = createSettingsButton("Duplicate", this::duplicateSelectedFood);
        deleteButton = createSettingsButton("Delete", this::deleteSelectedFood);
        markAsDanger(deleteButton);

        HBox nameRow = new HBox(10, nameField, colorPicker);
        nameRow.setAlignment(Pos.CENTER_RIGHT);
        HBox foodButtonsRow = new HBox(10, duplicateButton, deleteButton);
        foodButtonsRow.setAlignment(Pos.CENTER_RIGHT);

        problemLabel.getStyleClass().add("settings-description");
        problemLabel.setStyle("-fx-text-fill: #ff8888;");
        problemLabel.setWrapText(true);
        libraryStatusLabel.getStyleClass().add("settings-description");
        libraryStatusLabel.setWrapText(true);

        VBox identityGroup = createGroup(null,
                createSettingsRow("Name and color", "How the food is listed and drawn.", nameRow),
                createSettingsRow("Copy or delete", "A game needs at least one food.", foodButtonsRow));

        // Where it grows: one row per terrain (see rebuildTerrainRows), with how well it grows anywhere there and how much more along water
        List<Node> habitatRows = new ArrayList<>();
        habitatRows.add(createHabitatHeadings());
        habitatRows.add(terrainRowsBox);
        Label habitatExplanation = createSettingsDescription("Anywhere is how densely the food grows all over that terrain, where 1 "
                + "is an ordinary amount. Along water is how much more densely it grows near water there. A shoreline is a thin "
                + "strip, so it needs a big number (tens) for the food to still be common.");
        HBox habitatExplanationRow = new HBox(habitatExplanation);
        habitatExplanationRow.getStyleClass().add("settings-row");
        HBox.setHgrow(habitatExplanation, Priority.ALWAYS);
        habitatExplanation.setMaxWidth(Double.MAX_VALUE);
        habitatRows.add(habitatExplanationRow);
        VBox habitatGroup = createGroup("Where it grows", habitatRows.toArray(Node[]::new));

        preferredWaterDistanceControl = new NumberControl(0, MAX_PREFERRED_WATER_DISTANCE, 0.5,
                tiles -> String.format(Locale.US, "%.1f tiles", tiles));
        waterEdgeWidthControl = new NumberControl(SMALLEST_WATER_EDGE_WIDTH, MAX_WATER_EDGE_WIDTH, 0.5,
                tiles -> String.format(Locale.US, "%.1f tiles", tiles));
        VBox waterEdgeGroup = createGroup("Along water",
                createSettingsRow("Best distance from water", "Where the along-water bonus is strongest. Water itself is 0 away.",
                        preferredWaterDistanceControl.node),
                createSettingsRow("Spread", "About how far from the best distance the bonus has faded to a third.",
                        waterEdgeWidthControl.node));

        ticksToGrowHalfwayControl = new NumberControl(SMALLEST_TICKS_TO_GROW_HALFWAY, MAX_TICKS_TO_GROW_HALFWAY, 10,
                ticks -> AppSettings.getUnitSystem().formatDuration(ticks));
        smallestSizeControl = new NumberControl(SMALLEST_FOOD_SIZE, MAX_FOOD_SIZE, 0.5,
                pixels -> AppSettings.getUnitSystem().formatLength(pixels));
        largestSizeControl = new NumberControl(SMALLEST_FOOD_SIZE, MAX_FOOD_SIZE, 0.5,
                pixels -> AppSettings.getUnitSystem().formatLength(pixels));
        VBox growthGroup = createGroup("Growth and size",
                createSettingsRow("Time to grow halfway", "How long a plant takes to grow halfway to its full size, from a seedling or after being bitten. Shorter is faster.",
                        ticksToGrowHalfwayControl.node),
                createSettingsRow("Smallest full size", "The smallest a new plant can grow to. Most plants end up near this.",
                        smallestSizeControl.node),
                createSettingsRow("Largest full size", "The largest a new plant can grow to.", largestSizeControl.node));

        Label titleLabel = new Label("Food Types");
        titleLabel.getStyleClass().add("settings-page-title");
        Label subtitleLabel = createSettingsDescription("Every new game is played with these foods. Changes are saved straight away "
                + "and apply to the next new game. A game that is already going keeps its own foods.");

        VBox editorPage = new VBox(18, new VBox(4, titleLabel, subtitleLabel, libraryStatusLabel),
                identityGroup, problemLabel, habitatGroup, waterEdgeGroup, growthGroup);
        // Leaves room for the scroll bar, so it doesn't sit on top of the groups
        editorPage.setPadding(new Insets(2, 12, 12, 0));

        editorScrollPane.setContent(editorPage);
        editorScrollPane.getStyleClass().add("transparent-scroll-pane");
        editorScrollPane.setFitToWidth(true);
        editorScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        HBox.setHgrow(editorScrollPane, Priority.ALWAYS);

        getChildren().addAll(listColumn, editorScrollPane);

        // The sizes and times are shown in the chosen units
        AppSettings.unitSystemProperty().addListener((_, _, _) -> refreshValueLabels());
    }

    /**
     * Call when Escape is pressed.
     *
     * @return Whether it was used, to close the colors
     */
    public boolean onEscapePressed() {
        return colorPicker.onEscapePressed();
    }

    /**
     * Reads the food library again. Call whenever the page is shown.
     */
    public void refresh() {
        rebuildTerrainRows();
        foodTypes.clear();
        try {
            foodTypes.addAll(FoodLibrary.load());
            showLibraryProblem(null);
        } catch (IOException exception) {
            foodTypes.addAll(Food.BUILT_IN_FOOD_TYPES);
            showLibraryProblem("The food library couldn't be read, so the built-in foods are shown. Changing them "
                    + "replaces the library. (" + exception.getMessage() + ")");
        }
        selectedIndex = Math.clamp(selectedIndex, 0, foodTypes.size() - 1);
        rebuildFoodList();
        fillInControls();
        editorScrollPane.setVvalue(0);
    }

    /**
     * Gives each terrain type in the terrain library its row in "Where it grows", if they have changed since last time.
     */
    private void rebuildTerrainRows() {
        List<TerrainType> libraryTerrainTypes;
        try {
            libraryTerrainTypes = TerrainLibrary.load();
        } catch (IOException exception) {
            libraryTerrainTypes = TerrainType.BUILT_IN_TERRAIN_TYPES;
        }
        if (libraryTerrainTypes.equals(terrainTypes)) return;

        terrainTypes = libraryTerrainTypes;
        growthWeightControls.clear();
        waterEdgeWeightControls.clear();
        terrainRowsBox.getChildren().clear();
        for (TerrainType terrainType : terrainTypes) {
            NumberControl growthWeightControl = new NumberControl(0, MAX_GROWTH_WEIGHT, 0.05,
                    weight -> weight <= 0 ? "Never" : String.format(Locale.US, "%.2f", weight));
            NumberControl waterEdgeWeightControl = new NumberControl(0, MAX_WATER_EDGE_WEIGHT, 0.5,
                    weight -> weight <= 0 ? "None" : String.format(Locale.US, "+%.1f", weight));
            growthWeightControls.put(terrainType.getId(), growthWeightControl);
            waterEdgeWeightControls.put(terrainType.getId(), waterEdgeWeightControl);
            if (!terrainRowsBox.getChildren().isEmpty()) terrainRowsBox.getChildren().add(createDivider());
            terrainRowsBox.getChildren().add(createTerrainRow(terrainType.getDisplayName(), growthWeightControl, waterEdgeWeightControl));
        }
    }

    /**
     * @param problem What went wrong reading or saving the food library, or {@code null} to hide the message
     */
    private void showLibraryProblem(@Nullable String problem) {
        libraryStatusLabel.setText(problem == null ? "" : problem);
        libraryStatusLabel.setStyle("-fx-text-fill: #ff8888;");
        libraryStatusLabel.setVisible(problem != null);
        libraryStatusLabel.setManaged(problem != null);
    }


    /*
     * The list of foods:
     */

    private void rebuildFoodList() {
        foodList.getChildren().clear();
        for (int foodTypeIndex = 0; foodTypeIndex < foodTypes.size(); foodTypeIndex++) {
            FoodType foodType = foodTypes.get(foodTypeIndex);
            Button foodButton = new Button(foodType.getDisplayName());
            foodButton.getStyleClass().setAll("button", "settings-nav-item");
            if (foodTypeIndex == selectedIndex) foodButton.getStyleClass().add("settings-nav-item-selected");
            foodButton.setMaxWidth(Double.MAX_VALUE);
            foodButton.setAlignment(Pos.CENTER_LEFT);
            foodButton.setFocusTraversable(false);
            Circle swatch = new Circle(6, foodType.getColor());
            swatch.setStroke(Color.web("#cccccc"));
            swatch.setStrokeWidth(0.75);
            foodButton.setGraphic(swatch);
            foodButton.setGraphicTextGap(8);

            int clickedIndex = foodTypeIndex;
            foodButton.setOnAction(_ -> {
                selectedIndex = clickedIndex;
                rebuildFoodList();
                fillInControls();
            });
            foodList.getChildren().add(foodButton);
        }
        deleteButton.setDisable(foodTypes.size() <= 1);
    }

    private void addFood() {
        FoodType newFoodType = new FoodType(findUnusedName(NEW_FOOD_NAME),
                Color.hsb(Math.random() * 360, 0.6, 0.6),
                FoodHabitat.builder().growsOn(TerrainType.STANDARD, 1.0).build(),
                400, 8, 30);
        foodTypes.add(newFoodType);
        selectedIndex = foodTypes.size() - 1;
        saveLibrary();
        rebuildFoodList();
        fillInControls();
    }

    private void duplicateSelectedFood() {
        FoodType original = foodTypes.get(selectedIndex);
        FoodType copy = new FoodType(findUnusedName(original.getDisplayName() + " Copy"), original.getColor(),
                original.getFoodHabitat(), original.getTicksToGrowHalfway(), original.getSmallestMaxSize(), original.getLargestMaxSize());
        foodTypes.add(selectedIndex + 1, copy);
        selectedIndex++;
        saveLibrary();
        rebuildFoodList();
        fillInControls();
    }

    private void deleteSelectedFood() {
        if (foodTypes.size() <= 1) return;
        String foodName = foodTypes.get(selectedIndex).getDisplayName();
        boolean confirmed = Popups.confirm("Delete Food", "Delete '" + foodName + "'?",
                "New games won't have this food anymore. Saved games keep their own foods, and saved agents get a neutral "
                        + "preference for foods they don't know.");
        if (!confirmed) return;

        foodTypes.remove(selectedIndex);
        selectedIndex = Math.min(selectedIndex, foodTypes.size() - 1);
        saveLibrary();
        rebuildFoodList();
        fillInControls();
    }

    private void restoreBuiltInFoods() {
        boolean confirmed = Popups.confirm("Restore Built-in Foods", "Put the built-in foods back?",
                "Every food you have added or changed is replaced by the six built-in foods. This can't be undone.");
        if (!confirmed) return;

        try {
            FoodLibrary.restoreBuiltInFoods();
        } catch (IOException exception) {
            Popups.showError("Restore Failed", "Could not put the built-in foods back.", exception.getMessage());
        }
        selectedIndex = 0;
        refresh();
    }

    /**
     * @return {@code baseName}, or {@code baseName} with the lowest number after it that no food is called yet
     */
    private @NotNull String findUnusedName(@NotNull String baseName) {
        if (Food.indexOfFoodNamed(foodTypes, baseName) < 0) return baseName;
        int number = 2;
        while (Food.indexOfFoodNamed(foodTypes, baseName + " " + number) >= 0) number++;
        return baseName + " " + number;
    }


    /*
     * Editing the selected food:
     */

    private void fillInControls() {
        FoodType foodType = foodTypes.get(selectedIndex);
        FoodHabitat habitat = foodType.getFoodHabitat();
        fillingInControls = true;
        nameBeforeTyping = foodType.getDisplayName();
        nameField.setText(foodType.getDisplayName());
        colorPicker.setValue(foodType.getColor());
        for (TerrainType terrainType : terrainTypes) {
            growthWeightControls.get(terrainType.getId()).setValue(habitat.getGrowthWeight(terrainType));
            waterEdgeWeightControls.get(terrainType.getId()).setValue(habitat.getWaterEdgeWeight(terrainType));
        }
        preferredWaterDistanceControl.setValue(habitat.getPreferredWaterDistanceInTiles());
        waterEdgeWidthControl.setValue(habitat.getWaterEdgeWidthInTiles());
        ticksToGrowHalfwayControl.setValue(foodType.getTicksToGrowHalfway());
        smallestSizeControl.setValue(foodType.getSmallestMaxSize());
        largestSizeControl.setValue(foodType.getLargestMaxSize());
        fillingInControls = false;
        showProblems(null, foodType);
    }

    /**
     * Makes a food from the controls and saves it in place of the selected one, unless the controls don't make a food
     * yet (such as while the name is empty), in which case it says what is wrong and waits.
     */
    private void onControlsChanged() {
        if (fillingInControls) return;

        // The size range can't be backwards, so whichever end was moved pushes the other along
        if (smallestSizeControl.getValue() > largestSizeControl.getValue()) {
            fillingInControls = true;
            if (smallestSizeControl.isBeingDragged() || !largestSizeControl.isBeingDragged()) {
                largestSizeControl.setValue(smallestSizeControl.getValue());
            } else {
                smallestSizeControl.setValue(largestSizeControl.getValue());
            }
            fillingInControls = false;
        }

        String name = nameField.getText().strip();
        String nameProblem = null;
        if (name.isEmpty()) {
            nameProblem = "The food needs a name. Nothing is saved until it has one.";
        } else {
            int foodWithThisName = Food.indexOfFoodNamed(foodTypes, name);
            if (foodWithThisName >= 0 && foodWithThisName != selectedIndex) {
                nameProblem = "Another food is already called '" + name + "', so this one is still '" + nameBeforeTyping
                        + "'. Nothing is saved until the name is different.";
            }
        }
        if (nameProblem != null) {
            goBackToNameBeforeTyping();
            showProblems(nameProblem, null);
            return;
        }

        FoodHabitat.Builder habitatBuilder = FoodHabitat.builder();
        // Terrain types the terrain library doesn't have (anymore) keep their weights, since they have no row to change them
        FoodHabitat oldHabitat = foodTypes.get(selectedIndex).getFoodHabitat();
        for (String terrainTypeId : oldHabitat.getTerrainTypeIdsGrownOn()) {
            habitatBuilder.growsOn(terrainTypeId, oldHabitat.getGrowthWeight(terrainTypeId));
            habitatBuilder.growsAlongWaterOn(terrainTypeId, oldHabitat.getWaterEdgeWeight(terrainTypeId));
        }
        for (TerrainType terrainType : terrainTypes) {
            habitatBuilder.growsOn(terrainType, growthWeightControls.get(terrainType.getId()).getValue());
            habitatBuilder.growsAlongWaterOn(terrainType, waterEdgeWeightControls.get(terrainType.getId()).getValue());
        }
        habitatBuilder.withWaterEdgeShape(preferredWaterDistanceControl.getValue(), waterEdgeWidthControl.getValue());
        FoodType editedFoodType = new FoodType(name, colorPicker.getValue(), habitatBuilder.build(),
                (int) Math.round(ticksToGrowHalfwayControl.getValue()), smallestSizeControl.getValue(), largestSizeControl.getValue());

        boolean listNeedsRedrawing = !editedFoodType.getDisplayName().equals(foodTypes.get(selectedIndex).getDisplayName())
                || !editedFoodType.getColor().equals(foodTypes.get(selectedIndex).getColor());
        foodTypes.set(selectedIndex, editedFoodType);
        showProblems(null, editedFoodType);
        if (listNeedsRedrawing) rebuildFoodList();

        // Writing the file at every step of a drag would be wasteful, so sliders save once they are let go
        if (!isAnySliderBeingDragged()) saveLibrary();
    }

    /**
     * Every letter typed is saved, so on the way to a name that can't be used, the start of it is saved as the food's name.
     * This puts the name back to what it was.
     */
    private void goBackToNameBeforeTyping() {
        FoodType foodType = foodTypes.get(selectedIndex);
        if (foodType.getDisplayName().equals(nameBeforeTyping)) return;

        foodTypes.set(selectedIndex, new FoodType(nameBeforeTyping, foodType.getColor(), foodType.getFoodHabitat(),
                foodType.getTicksToGrowHalfway(), foodType.getSmallestMaxSize(), foodType.getLargestMaxSize()));
        rebuildFoodList();
        saveLibrary();
    }

    private void showProblems(@Nullable String nameProblem, @Nullable FoodType foodType) {
        String problem = nameProblem;
        if (problem == null && foodType != null && !foodType.getFoodHabitat().growsAnywhere()) {
            problem = "This food doesn't grow anywhere, so it will never appear. Give it a terrain to grow on.";
        }
        problemLabel.setText(problem == null ? "" : problem);
        problemLabel.setVisible(problem != null);
        problemLabel.setManaged(problem != null);
    }

    private boolean isAnySliderBeingDragged() {
        for (NumberControl control : allNumberControls()) {
            if (control.isBeingDragged()) return true;
        }
        return false;
    }

    private void refreshValueLabels() {
        for (NumberControl control : allNumberControls()) {
            control.showValue();
        }
    }

    private @NotNull List<NumberControl> allNumberControls() {
        List<NumberControl> controls = new ArrayList<>(growthWeightControls.values());
        controls.addAll(waterEdgeWeightControls.values());
        controls.addAll(List.of(preferredWaterDistanceControl, waterEdgeWidthControl, ticksToGrowHalfwayControl,
                smallestSizeControl, largestSizeControl));
        return controls;
    }

    private void saveLibrary() {
        try {
            FoodLibrary.save(foodTypes);
            showLibraryProblem(null);
        } catch (IOException exception) {
            showLibraryProblem("Could not save the food library: " + exception.getMessage());
        }
    }


    /*
     * Building blocks:
     */

    /**
     * A slider with a label showing its value. A value past the end of the slider stretches it to fit.
     */
    private final class NumberControl {
        private final Slider slider;
        private final Label valueLabel = new Label();
        private final double usualMaximum;
        private final DoubleFunction<String> describeValue;
        private final HBox node;

        private NumberControl(double minimum, double usualMaximum, double step, @NotNull DoubleFunction<String> describeValue) {
            this.usualMaximum = usualMaximum;
            this.describeValue = describeValue;

            slider = new Slider(minimum, usualMaximum, minimum);
            slider.setBlockIncrement(step);
            slider.setMajorTickUnit(step);
            slider.setMinorTickCount(0);
            slider.setSnapToTicks(true);
            slider.setFocusTraversable(false);
            slider.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(slider, Priority.ALWAYS);

            valueLabel.getStyleClass().add("settings-value");
            valueLabel.setMinWidth(SLIDER_VALUE_WIDTH);
            valueLabel.setPrefWidth(SLIDER_VALUE_WIDTH);

            node = new HBox(10, slider, valueLabel);
            node.setAlignment(Pos.CENTER_LEFT);
            node.setPrefWidth(WIDE_CONTROL_WIDTH);
            node.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(node, Priority.ALWAYS);

            slider.valueProperty().addListener((_, _, _) -> {
                showValue();
                onControlsChanged();
            });
            // Saves once a drag is let go
            slider.valueChangingProperty().addListener((_, _, isChanging) -> {
                if (!isChanging) onControlsChanged();
            });
        }

        private double getValue() {
            return slider.getValue();
        }

        private void setValue(double value) {
            slider.setMax(Math.max(usualMaximum, value));
            slider.setValue(Math.max(value, slider.getMin()));
            showValue();
        }

        private boolean isBeingDragged() {
            return slider.isValueChanging();
        }

        private void showValue() {
            valueLabel.setText(describeValue.apply(slider.getValue()));
        }
    }

    private @NotNull HBox createHabitatHeadings() {
        Region labelSpace = new Region();
        labelSpace.setMinWidth(TERRAIN_LABEL_WIDTH);
        Label anywhereHeading = createColumnHeading("Anywhere");
        Label alongWaterHeading = createColumnHeading("Along water");
        HBox.setHgrow(anywhereHeading, Priority.ALWAYS);
        HBox.setHgrow(alongWaterHeading, Priority.ALWAYS);
        HBox headings = new HBox(16, labelSpace, anywhereHeading, alongWaterHeading);
        headings.getStyleClass().addAll("settings-row", "settings-compact-row");
        return headings;
    }

    private static @NotNull HBox createTerrainRow(@NotNull String terrainName, @NotNull NumberControl growthWeightControl,
                                                  @NotNull NumberControl waterEdgeWeightControl) {
        Label nameLabel = new Label(terrainName);
        nameLabel.getStyleClass().add("settings-name");
        nameLabel.setMinWidth(TERRAIN_LABEL_WIDTH);
        nameLabel.setPrefWidth(TERRAIN_LABEL_WIDTH);
        // Both columns the same width, so the sliders line up under their headings
        growthWeightControl.node.setPrefWidth(0);
        waterEdgeWeightControl.node.setPrefWidth(0);
        HBox row = new HBox(16, nameLabel, growthWeightControl.node, waterEdgeWeightControl.node);
        row.getStyleClass().addAll("settings-row", "settings-compact-row");
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /**
     * A box of rows with lines between them, under an optional heading.
     */
    private static @NotNull VBox createGroup(@Nullable String title, @NotNull Node... rows) {
        VBox box = new VBox();
        box.getStyleClass().add("settings-group");
        for (int rowIndex = 0; rowIndex < rows.length; rowIndex++) {
            if (rowIndex > 0) box.getChildren().add(createDivider());
            box.getChildren().add(rows[rowIndex]);
        }
        if (title == null) return box;

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("settings-group-title");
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
}
