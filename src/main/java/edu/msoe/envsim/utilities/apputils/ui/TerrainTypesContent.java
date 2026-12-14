package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.utilities.apputils.TerrainLibrary;
import edu.msoe.envsim.utilities.simutils.PhysicsMath;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleFunction;

/**
 * The Terrain Types page: the terrain types in the {@link TerrainLibrary}, which the terrain editor paints with and
 * every new game is played with. The list on the left picks a terrain type, and the right side edits it: its name and
 * color, how agents move on it, what they swim through, and what it means for food. Terrain types can be added, copied,
 * imported from a saved terrain (see {@link TerrainTypeImports}), and deleted, except the four built-in ones, which can only be edited. The built-in ones can be put back as they were.
 * <p>
 * Every change is saved the moment it is made. Terrains and saved games keep their own copy of the terrain types they
 * use, so they still load after one is changed or deleted, and a game that is already going keeps its own.
 * </p>
 * <p>
 * The look comes from the same {@code settings-} and {@code segment} classes in style.css as the Settings page.
 * </p>
 */
public class TerrainTypesContent extends HBox {
    private static final double TERRAIN_LIST_WIDTH = 190;
    private static final double SLIDER_VALUE_WIDTH = 90;
    private static final double WIDE_CONTROL_WIDTH = 260;
    private static final String NEW_TERRAIN_NAME = "New Terrain";

    /*
     * The ranges of the sliders. A terrain type from the library file can be past the end of one, and then that slider
     * is stretched to fit it.
     */
    private static final double MAX_TURNING_RESISTANCE = 3;
    private static final double MAX_WALKING_RESISTANCE = 0.2;
    private static final double MAX_FOOD_VALUE = 3;

    private final List<TerrainType> terrainTypes = new ArrayList<>();
    private int selectedIndex = 0;
    /** Set while the controls are being filled in from a terrain type, so that doesn't count as the player changing them */
    private boolean fillingInControls = false;

    private final VBox terrainList = new VBox(2);
    private final Button addButton;
    private final Button deleteButton;
    private final Label problemLabel = new Label();
    private final Label libraryStatusLabel = new Label();
    private final ScrollPane editorScrollPane = new ScrollPane();

    private final TextField nameField = new TextField();
    private final ColorPicker colorPicker = new ColorPicker();
    private final NumberControl lateralGripControl;
    private final NumberControl turningResistanceControl;
    private final NumberControl walkingResistanceControl;
    private final ChoiceControl movesThroughWaterControl;
    private final NumberControl swimSkillControl;
    private final NumberControl foodValueControl;
    private final ChoiceControl countsAsWaterControl;

    public TerrainTypesContent() {
        super(20);
        VBox.setVgrow(this, Priority.ALWAYS);

        // ---- The list of terrain types ----
        ScrollPane terrainListScrollPane = new ScrollPane(terrainList);
        terrainListScrollPane.getStyleClass().add("transparent-scroll-pane");
        terrainListScrollPane.setFitToWidth(true);
        terrainListScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(terrainListScrollPane, Priority.ALWAYS);

        addButton = createButton("Add Terrain", this::addTerrainType);
        Button importButton = createButton("Import from Terrain...", this::importTerrainTypes);
        Button restoreButton = createButton("Restore Built-in Terrains", this::restoreBuiltInTerrainTypes);
        addButton.setMaxWidth(Double.MAX_VALUE);
        importButton.setMaxWidth(Double.MAX_VALUE);
        restoreButton.setMaxWidth(Double.MAX_VALUE);

        VBox listColumn = new VBox(10, terrainListScrollPane, addButton, importButton, restoreButton);
        listColumn.getStyleClass().add("settings-sidebar");
        listColumn.setMinWidth(TERRAIN_LIST_WIDTH);
        listColumn.setPrefWidth(TERRAIN_LIST_WIDTH);
        listColumn.setMaxWidth(TERRAIN_LIST_WIDTH);

        // ---- The selected terrain type ----
        nameField.getStyleClass().add("popup-text-field");
        // Otherwise opening the page hands them the focus, which scrolls the page part way down
        nameField.setFocusTraversable(false);
        colorPicker.setFocusTraversable(false);
        nameField.setPrefWidth(WIDE_CONTROL_WIDTH);
        nameField.textProperty().addListener((_, _, _) -> onControlsChanged());
        colorPicker.setOnAction(_ -> onControlsChanged());
        Button duplicateButton = createButton("Duplicate", this::duplicateSelectedTerrainType);
        deleteButton = createButton("Delete", this::deleteSelectedTerrainType);
        deleteButton.getStyleClass().remove("sim-button");
        deleteButton.getStyleClass().add("danger-button");

        HBox nameRow = new HBox(10, nameField, colorPicker);
        nameRow.setAlignment(Pos.CENTER_RIGHT);
        HBox terrainButtonsRow = new HBox(10, duplicateButton, deleteButton);
        terrainButtonsRow.setAlignment(Pos.CENTER_RIGHT);

        problemLabel.getStyleClass().add("settings-description");
        problemLabel.setStyle("-fx-text-fill: #ff8888;");
        problemLabel.setWrapText(true);
        problemLabel.setVisible(false);
        problemLabel.setManaged(false);
        libraryStatusLabel.getStyleClass().add("settings-description");
        libraryStatusLabel.setWrapText(true);

        VBox identityGroup = createGroup(null,
                createRow("Name and color", "How the terrain is listed and drawn.", nameRow),
                createRow("Copy or delete", "The four built-in terrains can be changed, but not deleted.", terrainButtonsRow));

        lateralGripControl = new NumberControl(0, 1, 0.05, grip -> String.format(Locale.US, "%.0f%%", grip * 100));
        turningResistanceControl = new NumberControl(TerrainType.MIN_TURNING_RESISTANCE, MAX_TURNING_RESISTANCE, 0.05,
                resistance -> String.format(Locale.US, "%.2f×", resistance));
        walkingResistanceControl = new NumberControl(0, MAX_WALKING_RESISTANCE, 0.005,
                resistance -> resistance <= 0 ? "None" : String.format(Locale.US, "%.3f", resistance));
        VBox movementGroup = createGroup("Moving on it",
                createRow("Sideways grip", "How much of an agent's sideways sliding the ground stops. At 100% agents only "
                        + "move the way they face, and water has none.", lateralGripControl.node),
                createRow("Turning resistance", "How hard it is to turn here. 1× is the easiest.", turningResistanceControl.node),
                createRow("Walking resistance", "How much the ground holds agents back as they move.", walkingResistanceControl.node));

        movesThroughWaterControl = new ChoiceControl("Air", "Water");
        swimSkillControl = new NumberControl(0, 1, 0.05, skill -> String.format(Locale.US, "%.0f%%", skill * 100));
        VBox swimmingGroup = createGroup("Swimming",
                createRow("Moves through", "What agents push through here. Water drags far more than air.",
                        movesThroughWaterControl.node),
                createRow("Swim skill it suits", "Agents whose swim skill is closest to this move fastest here. Dry land "
                        + "is 0%, and open water is 100%.", swimSkillControl.node));

        foodValueControl = new NumberControl(0, MAX_FOOD_VALUE, 0.05, value -> String.format(Locale.US, "%.2f×", value));
        countsAsWaterControl = new ChoiceControl("No", "Yes");
        VBox foodGroup = createGroup("Food",
                createRow("Food value", "How much the food growing here is worth to agents. 1× is ordinary.", foodValueControl.node),
                createRow("Counts as water", "Whether foods that grow along water (like reeds) grow along its edges. "
                        + "Which terrains each food grows on is set on the Food Types page.", countsAsWaterControl.node));

        Label titleLabel = new Label("Terrain Types");
        titleLabel.getStyleClass().add("settings-page-title");
        Label subtitleLabel = createDescription("The terrain editor paints with these, and every new game is played with "
                + "them. Changes are saved straight away. Terrains and saved games keep their own copy of the terrain types "
                + "they use, so they still load after one is changed or deleted.");

        VBox editorPage = new VBox(18, new VBox(4, titleLabel, subtitleLabel, libraryStatusLabel),
                identityGroup, problemLabel, movementGroup, swimmingGroup, foodGroup);
        // Leaves room for the scroll bar, so it doesn't sit on top of the groups
        editorPage.setPadding(new Insets(2, 12, 12, 0));

        editorScrollPane.setContent(editorPage);
        editorScrollPane.getStyleClass().add("transparent-scroll-pane");
        editorScrollPane.setFitToWidth(true);
        editorScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        HBox.setHgrow(editorScrollPane, Priority.ALWAYS);

        getChildren().addAll(listColumn, editorScrollPane);
    }

    /**
     * Reads the terrain library again. Call whenever the page is shown.
     */
    public void refresh() {
        terrainTypes.clear();
        try {
            terrainTypes.addAll(TerrainLibrary.load());
            showLibraryProblem(null);
        } catch (IOException exception) {
            terrainTypes.addAll(TerrainType.BUILT_IN_TERRAIN_TYPES);
            showLibraryProblem("The terrain library couldn't be read, so the built-in terrains are shown. Changing them "
                    + "replaces the library. (" + exception.getMessage() + ")");
        }
        selectedIndex = Math.clamp(selectedIndex, 0, terrainTypes.size() - 1);
        rebuildTerrainList();
        fillInControls();
        editorScrollPane.setVvalue(0);
    }

    /**
     * @param problem What went wrong reading or saving the terrain library, or {@code null} to hide the message
     */
    private void showLibraryProblem(@Nullable String problem) {
        libraryStatusLabel.setText(problem == null ? "" : problem);
        libraryStatusLabel.setStyle("-fx-text-fill: #ff8888;");
        libraryStatusLabel.setVisible(problem != null);
        libraryStatusLabel.setManaged(problem != null);
    }


    /*
     * The list of terrain types:
     */

    private void rebuildTerrainList() {
        terrainList.getChildren().clear();
        for (int terrainTypeIndex = 0; terrainTypeIndex < terrainTypes.size(); terrainTypeIndex++) {
            TerrainType terrainType = terrainTypes.get(terrainTypeIndex);
            Button terrainButton = new Button(terrainType.getDisplayName());
            terrainButton.getStyleClass().setAll("button", "settings-nav-item");
            if (terrainTypeIndex == selectedIndex) terrainButton.getStyleClass().add("settings-nav-item-selected");
            terrainButton.setMaxWidth(Double.MAX_VALUE);
            terrainButton.setAlignment(Pos.CENTER_LEFT);
            terrainButton.setFocusTraversable(false);
            Rectangle swatch = new Rectangle(12, 12, terrainType.getColor());
            swatch.setArcWidth(4);
            swatch.setArcHeight(4);
            swatch.setStroke(Color.web("#cccccc"));
            swatch.setStrokeWidth(0.75);
            terrainButton.setGraphic(swatch);
            terrainButton.setGraphicTextGap(8);

            int clickedIndex = terrainTypeIndex;
            terrainButton.setOnAction(_ -> {
                selectedIndex = clickedIndex;
                rebuildTerrainList();
                fillInControls();
            });
            terrainList.getChildren().add(terrainButton);
        }

        boolean selectedIsBuiltIn = terrainTypes.get(selectedIndex).isBuiltIn();
        deleteButton.setDisable(selectedIsBuiltIn);
        // The tooltip is the only way to tell why it can't be deleted
        deleteButton.setTooltip(selectedIsBuiltIn ? new Tooltip("The built-in terrains can be changed, but not deleted.") : null);
        addButton.setDisable(terrainTypes.size() >= TerrainType.MAX_TERRAIN_TYPE_COUNT);
    }

    private void addTerrainType() {
        if (terrainTypes.size() >= TerrainType.MAX_TERRAIN_TYPE_COUNT) return;
        // Starts out like grass, in a color of its own
        TerrainType grass = TerrainType.STANDARD;
        TerrainType newTerrainType = new TerrainType(terrainTypes.size(), TerrainType.createCustomId(),
                findUnusedName(NEW_TERRAIN_NAME), Color.hsb(Math.random() * 360, 0.45, 0.55),
                grass.getTurningResistance(), grass.getLateralGrip(), grass.getWalkingResistance(), grass.getSwimSkillRequired(),
                grass.getFluidDensity(), grass.getFoodValue(), grass.countsAsWater());
        terrainTypes.add(newTerrainType);
        selectedIndex = terrainTypes.size() - 1;
        saveLibrary();
        rebuildTerrainList();
        fillInControls();
    }

    private void duplicateSelectedTerrainType() {
        if (terrainTypes.size() >= TerrainType.MAX_TERRAIN_TYPE_COUNT) return;
        TerrainType original = terrainTypes.get(selectedIndex);
        // A new id, since it is a different kind of terrain that starts out the same
        TerrainType copy = new TerrainType(0, TerrainType.createCustomId(), findUnusedName(original.getDisplayName() + " Copy"),
                original.getColor(), original.getTurningResistance(), original.getLateralGrip(), original.getWalkingResistance(),
                original.getSwimSkillRequired(), original.getFluidDensity(), original.getFoodValue(), original.countsAsWater());
        // The built-in terrain types always come first, so a copy of one goes after them
        int copyIndex = Math.max(selectedIndex + 1, TerrainType.BUILT_IN_TERRAIN_TYPES.size());
        terrainTypes.add(copyIndex, copy);
        selectedIndex = copyIndex;
        saveLibrary();
        rebuildTerrainList();
        fillInControls();
    }

    private void deleteSelectedTerrainType() {
        TerrainType terrainType = terrainTypes.get(selectedIndex);
        if (terrainType.isBuiltIn()) return;
        boolean confirmed = Popups.confirm("Delete Terrain", "Delete '" + terrainType.getDisplayName() + "'?",
                "The terrain editor and new games won't have this terrain anymore. Terrains and saved games that use it "
                        + "keep their own copy of it, so they still load with it.");
        if (!confirmed) return;

        terrainTypes.remove(selectedIndex);
        selectedIndex = Math.min(selectedIndex, terrainTypes.size() - 1);
        saveLibrary();
        rebuildTerrainList();
        fillInControls();
    }

    /**
     * Adds terrain types that a saved terrain has and the library doesn't, and shows the first one added.
     */
    private void importTerrainTypes() {
        int firstNewIndex = terrainTypes.size();
        if (!TerrainTypeImports.importFromTerrainFile()) return;
        selectedIndex = firstNewIndex;
        refresh();
    }

    private void restoreBuiltInTerrainTypes() {
        boolean confirmed = Popups.confirm("Restore Built-in Terrains", "Put the built-in terrains back?",
                "The four built-in terrains go back to how they were, and every terrain you added is deleted. Terrains and "
                        + "saved games keep their own copy of the terrains they use. This can't be undone.");
        if (!confirmed) return;

        try {
            TerrainLibrary.restoreBuiltInTerrainTypes();
        } catch (IOException exception) {
            Popups.showError("Restore Failed", "Could not put the built-in terrains back.", exception.getMessage());
        }
        selectedIndex = 0;
        refresh();
    }

    /**
     * @return {@code baseName}, or {@code baseName} with the lowest number after it that no terrain type is called yet
     */
    private @NotNull String findUnusedName(@NotNull String baseName) {
        if (indexOfTerrainNamed(baseName) < 0) return baseName;
        int number = 2;
        while (indexOfTerrainNamed(baseName + " " + number) >= 0) number++;
        return baseName + " " + number;
    }

    /**
     * @return Where the terrain type with this name is in the list, ignoring case, or -1
     */
    private int indexOfTerrainNamed(@NotNull String name) {
        for (int terrainTypeIndex = 0; terrainTypeIndex < terrainTypes.size(); terrainTypeIndex++) {
            if (terrainTypes.get(terrainTypeIndex).getDisplayName().equalsIgnoreCase(name.strip())) return terrainTypeIndex;
        }
        return -1;
    }


    /*
     * Editing the selected terrain type:
     */

    private void fillInControls() {
        TerrainType terrainType = terrainTypes.get(selectedIndex);
        fillingInControls = true;
        nameField.setText(terrainType.getDisplayName());
        colorPicker.setValue(terrainType.getColor());
        lateralGripControl.setValue(terrainType.getLateralGrip());
        turningResistanceControl.setValue(terrainType.getTurningResistance());
        walkingResistanceControl.setValue(terrainType.getWalkingResistance());
        movesThroughWaterControl.setSecondChosen(terrainType.isLiquid());
        swimSkillControl.setValue(terrainType.getSwimSkillRequired());
        foodValueControl.setValue(terrainType.getFoodValue());
        countsAsWaterControl.setSecondChosen(terrainType.countsAsWater());
        fillingInControls = false;
        showProblem(null);
    }

    /**
     * Makes a terrain type from the controls and saves it in place of the selected one, unless the controls don't make
     * one yet (such as while the name is empty), in which case it says what is wrong and waits.
     */
    private void onControlsChanged() {
        if (fillingInControls) return;

        String name = nameField.getText().strip();
        if (name.isEmpty()) {
            showProblem("The terrain needs a name. Nothing is saved until it has one.");
            return;
        }
        int terrainWithThisName = indexOfTerrainNamed(name);
        if (terrainWithThisName >= 0 && terrainWithThisName != selectedIndex) {
            showProblem("Another terrain is already called '" + name + "'. Nothing is saved until the name is different.");
            return;
        }

        TerrainType oldTerrainType = terrainTypes.get(selectedIndex);
        // A density from a hand-edited library file is kept, unless the player switches between air and water
        double fluidDensity = oldTerrainType.getFluidDensity();
        if (movesThroughWaterControl.isSecondChosen() != oldTerrainType.isLiquid()) {
            fluidDensity = movesThroughWaterControl.isSecondChosen() ? PhysicsMath.WATER_DENSITY : PhysicsMath.AIR_DENSITY;
        }
        TerrainType editedTerrainType = new TerrainType(oldTerrainType.ordinal(), oldTerrainType.getId(), name,
                colorPicker.getValue(), turningResistanceControl.getValue(), lateralGripControl.getValue(),
                walkingResistanceControl.getValue(), swimSkillControl.getValue(), fluidDensity, foodValueControl.getValue(),
                countsAsWaterControl.isSecondChosen());

        boolean listNeedsRedrawing = !editedTerrainType.getDisplayName().equals(oldTerrainType.getDisplayName())
                || !editedTerrainType.getColor().equals(oldTerrainType.getColor());
        terrainTypes.set(selectedIndex, editedTerrainType);
        showProblem(null);
        if (listNeedsRedrawing) rebuildTerrainList();

        // Writing the file at every step of a drag would be wasteful, so sliders save once they are let go
        if (!isAnySliderBeingDragged()) saveLibrary();
    }

    private void showProblem(@Nullable String problem) {
        problemLabel.setText(problem == null ? "" : problem);
        problemLabel.setVisible(problem != null);
        problemLabel.setManaged(problem != null);
    }

    private boolean isAnySliderBeingDragged() {
        for (NumberControl control : List.of(lateralGripControl, turningResistanceControl, walkingResistanceControl,
                swimSkillControl, foodValueControl)) {
            if (control.isBeingDragged()) return true;
        }
        return false;
    }

    private void saveLibrary() {
        try {
            TerrainLibrary.save(terrainTypes);
            showLibraryProblem(null);
        } catch (IOException exception) {
            showLibraryProblem("Could not save the terrain library: " + exception.getMessage());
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

    /**
     * Two buttons joined into one bar, where the chosen one is filled in, like the Settings page's choices.
     */
    private final class ChoiceControl {
        private final Button firstButton;
        private final Button secondButton;
        private boolean secondChosen = false;
        private final HBox node;

        private ChoiceControl(@NotNull String firstName, @NotNull String secondName) {
            firstButton = createSegment(firstName, false);
            secondButton = createSegment(secondName, true);
            firstButton.getStyleClass().add("segment-first");
            secondButton.getStyleClass().add("segment-last");
            node = new HBox(firstButton, secondButton);
            node.setMaxWidth(Region.USE_PREF_SIZE);
            showChoice();
        }

        private @NotNull Button createSegment(@NotNull String name, boolean isSecond) {
            Button button = new Button(name);
            button.getStyleClass().setAll("button", "segment");
            button.setFocusTraversable(false);
            button.setOnAction(_ -> {
                if (secondChosen == isSecond) return;
                secondChosen = isSecond;
                showChoice();
                onControlsChanged();
            });
            return button;
        }

        private boolean isSecondChosen() {
            return secondChosen;
        }

        private void setSecondChosen(boolean chosen) {
            secondChosen = chosen;
            showChoice();
        }

        private void showChoice() {
            firstButton.getStyleClass().remove("segment-selected");
            secondButton.getStyleClass().remove("segment-selected");
            (secondChosen ? secondButton : firstButton).getStyleClass().add("segment-selected");
        }
    }

    /**
     * A box of rows with lines between them, under an optional heading.
     */
    private static @NotNull VBox createGroup(@Nullable String title, @NotNull Node... rows) {
        VBox box = new VBox();
        box.getStyleClass().add("settings-group");
        for (int rowIndex = 0; rowIndex < rows.length; rowIndex++) {
            if (rowIndex > 0) {
                Region divider = new Region();
                divider.getStyleClass().add("settings-divider");
                divider.setMinHeight(1);
                divider.setPrefHeight(1);
                divider.setMaxHeight(1);
                box.getChildren().add(divider);
            }
            box.getChildren().add(rows[rowIndex]);
        }
        if (title == null) return box;

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("settings-group-title");
        return new VBox(8, titleLabel, box);
    }

    /**
     * A row with a name and description on the left and a control on the right, like the Settings page's rows.
     */
    private static @NotNull HBox createRow(@NotNull String name, @NotNull String description, @NotNull Node control) {
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("settings-name");
        // Takes whatever width the control leaves, and wraps the description to fit
        VBox textColumn = new VBox(3, nameLabel, createDescription(description));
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

    private static @NotNull Button createButton(@NotNull String text, @NotNull Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().addAll("sim-button", "settings-button");
        button.setFocusTraversable(false);
        button.setOnAction(_ -> action.run());
        return button;
    }
}
