package edu.msoe.envsim.utilities.apputils.ui.inspector;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.simutils.freezing.FreezableTrait;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import javafx.geometry.HPos;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.DoubleFunction;

import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createCard;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createHint;

/**
 * The stats and food preferences of one agent, laid out as two cards side by side, each stat with a slider and a box to
 * type an exact number into. Used by the {@link AgentEditorPane agent editor} and by the Lab's agent designer.
 * <p>
 * Typing a number past the end of a slider stretches the slider to fit, since agents can evolve well past the usual ranges.
 * </p>
 * <p>
 * With freeze controls, each heritable stat and each food also gets a box to freeze it, so the agent's descendants keep
 * it exactly. The brain can be frozen too, but it has no row here, so whoever shows the form adds that themselves.
 * </p>
 */
public final class AgentDesignForm extends HBox {
    private static final double VALUE_FIELD_WIDTH = 72;
    private static final double NAME_COLUMN_WIDTH = 95;
    private static final double READOUT_COLUMN_WIDTH = 70;
    private static final double FREEZE_COLUMN_WIDTH = 46;
    static final String CARD_STYLE = "-fx-background-color: rgba(40, 40, 40, 0.6); -fx-background-radius: 6; "
            + "-fx-border-color: #444; -fx-border-radius: 6; -fx-padding: 12;";
    private static final Color POISONOUS_TEXT_COLOR = Color.web("#ff8888");
    private static final String FREEZE_TOOLTIP = "Frozen: this agent's descendants keep this exactly";

    /** The most of the energy needed to reproduce an agent can be given. Any more and it would reproduce straight away. */
    private static final double HIGHEST_ENERGY_PERCENT = 99;

    private final boolean showFreezeControls;
    private final FoodRadarChart foodRadarChart = new FoodRadarChart();

    private final TraitEditor sizeEditor;
    private final TraitEditor energyEditor;
    private final TraitEditor maxAccelerationEditor;
    private final TraitEditor turnSpeedEditor;
    private final TraitEditor visionRadiusEditor;
    private final TraitEditor fieldOfViewEditor;
    private final TraitEditor healthRegenEditor;
    private final TraitEditor swimSkillEditor;
    private final TraitEditor attackEditor;
    private final TraitEditor defenseEditor;
    private final List<TraitEditor> bodyEditors;
    /** One for each of the game's food types, made again whenever an agent is shown, since each game can have different ones */
    private final List<TraitEditor> foodPreferenceEditors = new ArrayList<>();
    /** The food types of the agent being shown, which the food rows are for */
    private List<Food.FoodType> foodTypes = Food.BUILT_IN_FOOD_TYPES;
    private final GridPane foodGrid;
    private final CheckBox freezeAllFoodsCheckBox = new CheckBox("Freeze all food preferences");
    /** The body editors that have a freeze box, which is all of them but energy, since it isn't passed down */
    private final List<TraitEditor> freezableBodyEditors;
    private final CheckBox freezeAllBodyTraitsCheckBox = new CheckBox("Freeze all body traits");

    /** The share of its full size the agent's health is at. Its energy is shown as a share of what it needs to reproduce, which depends on its health. */
    private double healthShare = 1;
    /** Set while the editors are being filled in, so they don't each redraw everything as they go */
    private boolean fillingInEditors = false;
    /** Set while the freeze boxes are ticking each other, so they don't each answer back */
    private boolean updatingFreezeBoxes = false;
    private @Nullable Runnable onChanged = null;

    /**
     * @param showFreezeControls Whether each stat and food gets a box to freeze it
     */
    public AgentDesignForm(boolean showFreezeControls) {
        super(12);
        this.showFreezeControls = showFreezeControls;

        // ---- Body ----
        GridPane bodyGrid = createEditorGrid();
        sizeEditor = new TraitEditor("Size", Agent.MIN_SIZE, 60, 2000, 1, FreezableTrait.SIZE, pixels -> AppSettings.getUnitSystem().formatLength(pixels));
        energyEditor = new TraitEditor("Energy", 0, HIGHEST_ENERGY_PERCENT, HIGHEST_ENERGY_PERCENT, 0, null, percent -> "% of full");
        maxAccelerationEditor = new TraitEditor("Max Accel", 0, 10, 1000, 2, FreezableTrait.MAX_ACCELERATION, null);
        turnSpeedEditor = new TraitEditor("Turn Speed", 0, 360, 100_000, 0, FreezableTrait.TURN_SPEED, null);
        visionRadiusEditor = new TraitEditor("Vision Radius", Agent.MIN_SIZE, 3000, 100_000, 0, FreezableTrait.VISION_RADIUS, pixels -> AppSettings.getUnitSystem().formatLength(pixels));
        fieldOfViewEditor = new TraitEditor("Field of View", 0, Math.toDegrees(AgentData.MAX_FOV), Math.toDegrees(AgentData.MAX_FOV), 0, FreezableTrait.FIELD_OF_VIEW, degrees -> "degrees");
        healthRegenEditor = new TraitEditor("Health Regen", 0, 3, 1000, 2, FreezableTrait.HEALTH_REGEN_SPEED, pixelsPerTick -> AppSettings.getUnitSystem().formatSpeed(pixelsPerTick));
        swimSkillEditor = new TraitEditor("Swim Skill", 0, 1, 1, 2, FreezableTrait.SWIM_SKILL, null);
        attackEditor = new TraitEditor("Attack", 0, 20, 10_000, 2, FreezableTrait.ATTACK, null);
        defenseEditor = new TraitEditor("Defense", 0, 10, 10_000, 2, FreezableTrait.DEFENSE, null);
        bodyEditors = List.of(sizeEditor, energyEditor, maxAccelerationEditor, turnSpeedEditor, visionRadiusEditor,
                fieldOfViewEditor, healthRegenEditor, swimSkillEditor, attackEditor, defenseEditor);
        freezableBodyEditors = bodyEditors.stream().filter(editor -> editor.freezableTrait != null).toList();
        int firstEditorRow = addFreezeHeader(bodyGrid);
        for (int editorIndex = 0; editorIndex < bodyEditors.size(); editorIndex++) {
            bodyEditors.get(editorIndex).addToGrid(bodyGrid, firstEditorRow + editorIndex);
        }
        Label visionHintLabel = createHint("An agent can't see less far than its own size, so vision is kept at least as big as size.");
        VBox bodyCard = createCard("BODY", bodyGrid, visionHintLabel);
        if (showFreezeControls) {
            setUpFreezeAllCheckBox(freezeAllBodyTraitsCheckBox, freezableBodyEditors);
            bodyCard.getChildren().add(1, freezeAllBodyTraitsCheckBox);
        }

        // ---- Food preferences ----
        foodGrid = createEditorGrid();
        Label foodHintLabel = createHint("How much the agent gets out of each food. Below "
                + String.format(Locale.US, "%.2f", findPoisonThreshold()) + " the food poisons it instead, and its line on the chart turns red.");
        VBox foodCard = createCard("FOOD PREFERENCES", foodRadarChart, foodGrid, foodHintLabel);
        if (showFreezeControls) {
            setUpFreezeAllCheckBox(freezeAllFoodsCheckBox, foodPreferenceEditors);
            foodCard.getChildren().add(2, freezeAllFoodsCheckBox);
        }

        getChildren().addAll(bodyCard, foodCard);
        HBox.setHgrow(bodyCard, Priority.ALWAYS);
        HBox.setHgrow(foodCard, Priority.ALWAYS);
        bodyCard.setPrefWidth(0);
        foodCard.setPrefWidth(0);

        // The lengths and speeds next to the stats follow the unit setting
        AppSettings.unitSystemProperty().addListener((_, _, _) -> refreshReadouts());
    }

    /**
     * @param onChanged Called whenever a stat, a preference or a freeze changes, after the form has caught up with it
     */
    public void setOnChanged(@Nullable Runnable onChanged) {
        this.onChanged = onChanged;
    }


    /*
     * Moving values between the editors and agent data:
     */

    /**
     * Shows {@code agentData}, with a row for each of its game's food types.
     *
     * @param healthShare  The share of its full size the agent's health is at
     * @param frozenTraits What to tick as frozen. Ignored without freeze controls.
     * @param foodTypes    The food types of the agent's game, which its preferences are in the order of
     */
    public void showAgent(@NotNull AgentData agentData, double healthShare, @NotNull FrozenTraits frozenTraits,
                   @NotNull List<Food.FoodType> foodTypes) {
        this.healthShare = healthShare;
        this.foodTypes = foodTypes;
        makeFoodPreferenceEditors();

        fillingInEditors = true;
        sizeEditor.setValue(agentData.size());
        energyEditor.setValue(100 * agentData.energy() / Agent.calculateReproductionThreshold(agentData.size() * healthShare));
        maxAccelerationEditor.setValue(agentData.maxAcceleration());
        turnSpeedEditor.setValue(agentData.turnSpeed());
        visionRadiusEditor.setValue(agentData.visionRadius());
        fieldOfViewEditor.setValue(Math.toDegrees(agentData.fieldOfView()));
        healthRegenEditor.setValue(agentData.healthRegenSpeed());
        swimSkillEditor.setValue(agentData.swimSkill());
        attackEditor.setValue(agentData.attack());
        defenseEditor.setValue(agentData.defense());
        double[] preferences = agentData.foodPreference().preferences();
        for (int foodTypeIndex = 0; foodTypeIndex < foodPreferenceEditors.size(); foodTypeIndex++) {
            foodPreferenceEditors.get(foodTypeIndex).setValue(foodTypeIndex < preferences.length ? preferences[foodTypeIndex] : 0);
        }

        updatingFreezeBoxes = true;
        for (TraitEditor bodyEditor : bodyEditors) {
            if (bodyEditor.freezableTrait != null) bodyEditor.freezeCheckBox.setSelected(frozenTraits.isFrozen(bodyEditor.freezableTrait));
        }
        for (int foodTypeIndex = 0; foodTypeIndex < foodPreferenceEditors.size(); foodTypeIndex++) {
            foodPreferenceEditors.get(foodTypeIndex).freezeCheckBox.setSelected(frozenTraits.isFoodFrozen(foodTypeIndex));
        }
        updatingFreezeBoxes = false;
        showWhetherAllAreFrozen(freezeAllBodyTraitsCheckBox, freezableBodyEditors);
        showWhetherAllAreFrozen(freezeAllFoodsCheckBox, foodPreferenceEditors);

        fillingInEditors = false;
        onAnyValueChanged();
    }

    /**
     * @return The data the editors describe, with the brain, color, place, generation and freezes of {@code startingData}
     */
    public @NotNull AgentData buildAgentData(@NotNull AgentData startingData) {
        double size = sizeEditor.getValue();
        double energy = energyEditor.getValue() / 100 * Agent.calculateReproductionThreshold(size * healthShare);
        return new AgentData(
                startingData.position(),
                startingData.color(),
                energy,
                maxAccelerationEditor.getValue(),
                turnSpeedEditor.getValue(),
                size,
                Math.max(visionRadiusEditor.getValue(), size),
                healthRegenEditor.getValue(),
                swimSkillEditor.getValue(),
                attackEditor.getValue(),
                defenseEditor.getValue(),
                Math.toRadians(fieldOfViewEditor.getValue()),
                new Food.FoodPreference(readFoodPreferences()),
                startingData.brain(),
                startingData.generation(),
                startingData.freezes());
    }

    /**
     * @return The stats and foods ticked as frozen. The brain is never in it, since it has no row here.
     */
    public @NotNull FrozenTraits readFrozenTraits() {
        Set<FreezableTrait> frozenTraits = EnumSet.noneOf(FreezableTrait.class);
        for (TraitEditor bodyEditor : bodyEditors) {
            if (bodyEditor.freezableTrait != null && bodyEditor.freezeCheckBox.isSelected()) frozenTraits.add(bodyEditor.freezableTrait);
        }
        Set<Integer> frozenFoods = new TreeSet<>();
        for (int foodTypeIndex = 0; foodTypeIndex < foodPreferenceEditors.size(); foodTypeIndex++) {
            if (foodPreferenceEditors.get(foodTypeIndex).freezeCheckBox.isSelected()) frozenFoods.add(foodTypeIndex);
        }
        return new FrozenTraits(frozenTraits, frozenFoods);
    }

    /**
     * Makes a row for each of the agent's food types.
     */
    private void makeFoodPreferenceEditors() {
        foodGrid.getChildren().clear();
        foodPreferenceEditors.clear();
        int firstEditorRow = addFreezeHeader(foodGrid);
        for (int foodTypeIndex = 0; foodTypeIndex < foodTypes.size(); foodTypeIndex++) {
            Food.FoodType foodType = foodTypes.get(foodTypeIndex);
            TraitEditor foodPreferenceEditor = new TraitEditor(foodType.getDisplayName(), 0, 1, 1, 2, null,
                    preference -> Food.FoodPreference.isPoisonous(preference) ? "Poisonous" : "");
            foodPreferenceEditor.nameLabel.setGraphic(createFoodSwatch(foodType.getColor()));
            foodPreferenceEditor.nameLabel.setGraphicTextGap(5);
            foodPreferenceEditor.readoutLabel.setTextFill(POISONOUS_TEXT_COLOR);
            foodPreferenceEditor.showFreezeBox(true);
            foodPreferenceEditor.freezeCheckBox.selectedProperty().addListener((_, _, _) -> {
                if (updatingFreezeBoxes) return;
                showWhetherAllAreFrozen(freezeAllFoodsCheckBox, foodPreferenceEditors);
                if (onChanged != null) onChanged.run();
            });
            foodPreferenceEditor.addToGrid(foodGrid, firstEditorRow + foodTypeIndex);
            foodPreferenceEditors.add(foodPreferenceEditor);
        }
    }

    /**
     * Makes {@code freezeAllCheckBox} tick or untick the freeze boxes of all of {@code editors} at once.
     *
     * @param editors The rows it covers, as they are whenever it is ticked, since the food rows are made again for each agent
     */
    private void setUpFreezeAllCheckBox(@NotNull CheckBox freezeAllCheckBox, @NotNull List<TraitEditor> editors) {
        freezeAllCheckBox.getStyleClass().add("value-label");
        freezeAllCheckBox.setFocusTraversable(false);
        freezeAllCheckBox.selectedProperty().addListener((_, _, isSelected) -> {
            if (updatingFreezeBoxes) return;
            updatingFreezeBoxes = true;
            freezeAllCheckBox.setIndeterminate(false);
            for (TraitEditor editor : editors) {
                editor.freezeCheckBox.setSelected(isSelected);
            }
            updatingFreezeBoxes = false;
            if (onChanged != null) onChanged.run();
        });
    }

    /**
     * Ticks {@code freezeAllCheckBox} if all of {@code editors} are frozen, and half ticks it if only some are.
     */
    private void showWhetherAllAreFrozen(@NotNull CheckBox freezeAllCheckBox, @NotNull List<TraitEditor> editors) {
        long frozenCount = editors.stream().filter(editor -> editor.freezeCheckBox.isSelected()).count();
        updatingFreezeBoxes = true;
        freezeAllCheckBox.setIndeterminate(frozenCount > 0 && frozenCount < editors.size());
        freezeAllCheckBox.setSelected(frozenCount > 0 && frozenCount == editors.size());
        updatingFreezeBoxes = false;
    }

    private double @NotNull [] readFoodPreferences() {
        double[] preferences = new double[foodPreferenceEditors.size()];
        for (int foodTypeIndex = 0; foodTypeIndex < preferences.length; foodTypeIndex++) {
            preferences[foodTypeIndex] = foodPreferenceEditors.get(foodTypeIndex).getValue();
        }
        return preferences;
    }

    private void onAnyValueChanged() {
        if (fillingInEditors) return;

        // An agent can't see less far than its own size
        if (visionRadiusEditor.getValue() < sizeEditor.getValue()) {
            visionRadiusEditor.setValue(sizeEditor.getValue());
        }
        foodRadarChart.draw(readFoodPreferences(), foodTypes);
        refreshReadouts();
        if (onChanged != null) onChanged.run();
    }

    private void refreshReadouts() {
        bodyEditors.forEach(TraitEditor::refreshReadout);
        foodPreferenceEditors.forEach(TraitEditor::refreshReadout);
    }

    /**
     * @return The lowest preference that doesn't poison, found by asking {@link Food.FoodPreference#isPoisonous}, so the
     * hint can't drift from the real rule
     */
    private static double findPoisonThreshold() {
        double lowestSafe = 1;
        double highestPoisonous = 0;
        for (int step = 0; step < 40; step++) {
            double middle = (lowestSafe + highestPoisonous) / 2;
            if (Food.FoodPreference.isPoisonous(middle)) {
                highestPoisonous = middle;
            } else {
                lowestSafe = middle;
            }
        }
        return lowestSafe;
    }


    /*
     * Building blocks:
     */

    /**
     * One stat's row: its name, a slider, a box to type an exact value into, a readout to the right, and a box to freeze it.
     */
    private final class TraitEditor {
        private final Label nameLabel;
        private final Slider slider;
        private final TextField valueField = new TextField();
        private final Label readoutLabel = new Label();
        private final CheckBox freezeCheckBox = new CheckBox();
        private final double minimum;
        private final double usualMaximum;
        private final double hardMaximum;
        private final String valueFormat;
        /** The trait the freeze box freezes, or {@code null} if it has none of its own (energy isn't passed down, and foods are frozen by their place) */
        private final @Nullable FreezableTrait freezableTrait;
        private final @Nullable DoubleFunction<String> describeValue;
        /** Set while the box is being filled in from the slider, so that doesn't count as the player typing */
        private boolean updatingValueField = false;

        /**
         * @param usualMaximum   Where the slider ends, unless a bigger value is put in
         * @param hardMaximum    The biggest value that can be typed in
         * @param decimals       How many decimal places the value is shown with
         * @param freezableTrait The trait the row's freeze box freezes, or {@code null} for no freeze box
         * @param describeValue  What to show to the right of the box, such as the value in other units, or {@code null} for nothing
         */
        private TraitEditor(@NotNull String name, double minimum, double usualMaximum, double hardMaximum, int decimals,
                            @Nullable FreezableTrait freezableTrait, @Nullable DoubleFunction<String> describeValue) {
            this.minimum = minimum;
            this.usualMaximum = usualMaximum;
            this.hardMaximum = hardMaximum;
            this.valueFormat = "%." + decimals + "f";
            this.freezableTrait = freezableTrait;
            this.describeValue = describeValue;

            nameLabel = new Label(name);
            nameLabel.getStyleClass().add("caption-label");

            slider = new Slider(minimum, usualMaximum, minimum);
            slider.setFocusTraversable(false);
            slider.setMaxWidth(Double.MAX_VALUE);
            slider.valueProperty().addListener((_, _, _) -> {
                showValueInField();
                onAnyValueChanged();
            });

            valueField.getStyleClass().add("popup-text-field");
            valueField.setStyle("-fx-font-size: 11px; -fx-padding: 3 6;");
            valueField.setPrefWidth(VALUE_FIELD_WIDTH);
            valueField.setMaxWidth(VALUE_FIELD_WIDTH);
            valueField.setOnAction(_ -> commitTypedValue());
            valueField.focusedProperty().addListener((_, _, isFocused) -> {
                if (!isFocused) commitTypedValue();
            });

            readoutLabel.getStyleClass().add("caption-label");
            readoutLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: normal;");
            readoutLabel.setMinWidth(READOUT_COLUMN_WIDTH);

            freezeCheckBox.setFocusTraversable(false);
            freezeCheckBox.setTooltip(new Tooltip(FREEZE_TOOLTIP));
            showFreezeBox(freezableTrait != null);
            if (freezableTrait != null) {
                freezeCheckBox.selectedProperty().addListener((_, _, _) -> {
                    if (updatingFreezeBoxes) return;
                    showWhetherAllAreFrozen(freezeAllBodyTraitsCheckBox, freezableBodyEditors);
                    if (onChanged != null) onChanged.run();
                });
            }
        }

        private void showFreezeBox(boolean hasFreezeBox) {
            boolean visible = hasFreezeBox && showFreezeControls;
            freezeCheckBox.setVisible(visible);
            freezeCheckBox.setManaged(visible);
        }

        private void addToGrid(@NotNull GridPane grid, int row) {
            grid.add(nameLabel, 0, row);
            grid.add(slider, 1, row);
            grid.add(valueField, 2, row);
            grid.add(readoutLabel, 3, row);
            if (showFreezeControls) grid.add(freezeCheckBox, 4, row);
        }

        private double getValue() {
            return slider.getValue();
        }

        /**
         * Shows {@code value}, stretching the slider if the value is past its usual end.
         */
        private void setValue(double value) {
            double clampedValue = Math.clamp(value, minimum, hardMaximum);
            slider.setMax(Math.max(usualMaximum, clampedValue));
            slider.setValue(clampedValue);
            showValueInField();   // The slider doesn't tell its listeners when the value didn't change
        }

        private void showValueInField() {
            updatingValueField = true;
            valueField.setText(formatValue(slider.getValue()));
            updatingValueField = false;
        }

        private @NotNull String formatValue(double value) {
            return String.format(Locale.US, valueFormat, value);
        }

        private void commitTypedValue() {
            if (updatingValueField) return;
            // The box shows the value rounded, so reading back text that wasn't changed would round the value itself
            if (valueField.getText().equals(formatValue(slider.getValue()))) return;
            try {
                setValue(Double.parseDouble(valueField.getText().trim().replace(",", "")));
            } catch (NumberFormatException exception) {
                showValueInField();   // Not a number, so put back what was there
            }
        }

        private void refreshReadout() {
            readoutLabel.setText(describeValue != null ? describeValue.apply(getValue()) : "");
        }
    }

    /**
     * Puts a "Freeze" heading over the freeze boxes' column, if there are freeze boxes.
     *
     * @return The row the first editor goes in
     */
    private int addFreezeHeader(@NotNull GridPane grid) {
        if (!showFreezeControls) return 0;
        Label freezeHeaderLabel = new Label("Freeze");
        freezeHeaderLabel.getStyleClass().add("caption-label");
        freezeHeaderLabel.setStyle("-fx-font-size: 10px;");
        freezeHeaderLabel.setTooltip(new Tooltip(FREEZE_TOOLTIP));
        grid.add(freezeHeaderLabel, 4, 0);
        return 1;
    }

    private @NotNull GridPane createEditorGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        ColumnConstraints nameColumn = new ColumnConstraints(NAME_COLUMN_WIDTH);
        ColumnConstraints sliderColumn = new ColumnConstraints();
        sliderColumn.setHgrow(Priority.ALWAYS);
        sliderColumn.setMinWidth(60);
        ColumnConstraints valueColumn = new ColumnConstraints(VALUE_FIELD_WIDTH);
        ColumnConstraints readoutColumn = new ColumnConstraints(READOUT_COLUMN_WIDTH);
        readoutColumn.setHalignment(HPos.LEFT);
        grid.getColumnConstraints().addAll(nameColumn, sliderColumn, valueColumn, readoutColumn);
        if (showFreezeControls) {
            ColumnConstraints freezeColumn = new ColumnConstraints(FREEZE_COLUMN_WIDTH);
            freezeColumn.setHalignment(HPos.CENTER);
            grid.getColumnConstraints().add(freezeColumn);
        }
        return grid;
    }

    private static @NotNull Circle createFoodSwatch(@NotNull Color foodColor) {
        Circle swatch = new Circle(5, foodColor);
        swatch.setStroke(Color.web("#cccccc"));
        swatch.setStrokeWidth(0.75);
        return swatch;
    }
}
