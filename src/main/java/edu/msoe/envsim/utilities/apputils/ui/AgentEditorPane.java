package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.AgentInteractions;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.simutils.AgentData;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.function.DoubleFunction;

/**
 * A screen for changing an agent's stats and food preferences, or for making a brand-new agent from scratch.
 * <p>
 * Editing an agent replaces it with an edited copy, since an agent's traits decide things (like its species) that are
 * worked out once, when it is made. The copy keeps the agent's brain, place, heading, age and share of its health.
 * The simulation is paused while an agent is being edited, so it doesn't change underneath the editor.
 * </p>
 * <p>
 * A new agent starts out random, with a random brain, and can be saved to the agent library or spawned straight away.
 * </p>
 * <p>
 * Each stat has a slider for quick changes and a box to type an exact number. Typing a number past the end of the
 * slider stretches the slider to fit, since agents can evolve well past the usual ranges.
 * </p>
 */
public class AgentEditorPane extends StackPane {
    private static final double DIALOG_WIDTH = 940;
    private static final double LARGEST_SHARE_OF_WINDOW_HEIGHT = 0.9;
    private static final double VALUE_FIELD_WIDTH = 72;
    private static final double NAME_COLUMN_WIDTH = 95;
    private static final double READOUT_COLUMN_WIDTH = 70;
    private static final String CARD_STYLE = "-fx-background-color: rgba(40, 40, 40, 0.6); -fx-background-radius: 6; "
            + "-fx-border-color: #444; -fx-border-radius: 6; -fx-padding: 12;";
    private static final Color POISONOUS_TEXT_COLOR = Color.web("#ff8888");

    /** The size of a new agent is picked from this range, like the first agents of a game */
    private static final double NEW_AGENT_SMALLEST_SIZE = 3;
    private static final double NEW_AGENT_LARGEST_SIZE = 33;
    /** The most of the energy needed to reproduce an agent can be given. Any more and it would reproduce straight away. */
    private static final double HIGHEST_ENERGY_PERCENT = 99;

    private final StackPane gamePane;
    private final Environment environment;
    private final AgentInteractions agentInteractions;

    private final Label titleLabel = new Label();
    private final Label subtitleLabel = new Label();
    private final HBox buttonRow = new HBox(10);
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
    /** One for each of the game's food types, made again whenever the editor opens, since each game can have different ones */
    private TraitEditor[] foodPreferenceEditors = new TraitEditor[0];
    private final GridPane foodGrid = createEditorGrid();

    /** What the editor started from: the agent's data when it was opened, or the random agent being made */
    private AgentData originalData;
    /** The share of its full size the agent's health is at. Its energy is shown as a share of what it needs to reproduce, which depends on its health. */
    private double healthShare = 1;
    /** The agent being edited, or {@code null} when making a new agent */
    private @Nullable Agent agentBeingEdited = null;
    private @Nullable Runnable onSavedToLibrary = null;
    private boolean simulationWasRunning = false;
    /** Set while the editors are being filled in, so they don't each redraw everything as they go */
    private boolean fillingInEditors = false;

    public AgentEditorPane(@NotNull StackPane gamePane, @NotNull Environment environment, @NotNull AgentInteractions agentInteractions) {
        this.gamePane = gamePane;
        this.environment = environment;
        this.agentInteractions = agentInteractions;

        getStyleClass().add("dialog-backdrop");
        setAlignment(Pos.CENTER);
        setMaxWidth(Double.MAX_VALUE);
        setMaxHeight(Double.MAX_VALUE);

        // ---- Body ----
        GridPane bodyGrid = createEditorGrid();
        sizeEditor = new TraitEditor("Size", Agent.MIN_SIZE, 60, 2000, 1, pixels -> AppSettings.getUnitSystem().formatLength(pixels));
        energyEditor = new TraitEditor("Energy", 0, HIGHEST_ENERGY_PERCENT, HIGHEST_ENERGY_PERCENT, 0, percent -> "% of full");
        maxAccelerationEditor = new TraitEditor("Max Accel", 0, 10, 1000, 2, null);
        turnSpeedEditor = new TraitEditor("Turn Speed", 0, 360, 100_000, 0, null);
        visionRadiusEditor = new TraitEditor("Vision Radius", Agent.MIN_SIZE, 3000, 100_000, 0, pixels -> AppSettings.getUnitSystem().formatLength(pixels));
        fieldOfViewEditor = new TraitEditor("Field of View", 0, Math.toDegrees(AgentData.MAX_FOV), Math.toDegrees(AgentData.MAX_FOV), 0, degrees -> "degrees");
        healthRegenEditor = new TraitEditor("Health Regen", 0, 3, 1000, 2, pixelsPerTick -> AppSettings.getUnitSystem().formatSpeed(pixelsPerTick));
        swimSkillEditor = new TraitEditor("Swim Skill", 0, 1, 1, 2, null);
        attackEditor = new TraitEditor("Attack", 0, 20, 10_000, 2, null);
        defenseEditor = new TraitEditor("Defense", 0, 10, 10_000, 2, null);
        TraitEditor[] bodyEditors = {sizeEditor, energyEditor, maxAccelerationEditor, turnSpeedEditor, visionRadiusEditor,
                fieldOfViewEditor, healthRegenEditor, swimSkillEditor, attackEditor, defenseEditor};
        for (int row = 0; row < bodyEditors.length; row++) {
            bodyEditors[row].addToGrid(bodyGrid, row);
        }
        Label visionHintLabel = createHint("An agent can't see less far than its own size, so vision is kept at least as big as size.");
        VBox bodyCard = createCard("BODY", bodyGrid, visionHintLabel);

        // ---- Food preferences ----
        Label foodHintLabel = createHint("How much the agent gets out of each food. Below "
                + String.format(Locale.US, "%.2f", findPoisonThreshold()) + " the food poisons it instead, and its line on the chart turns red.");
        VBox foodCard = createCard("FOOD PREFERENCES", foodRadarChart, foodGrid, foodHintLabel);

        HBox cardsRow = new HBox(12, bodyCard, foodCard);
        HBox.setHgrow(bodyCard, Priority.ALWAYS);
        HBox.setHgrow(foodCard, Priority.ALWAYS);
        bodyCard.setPrefWidth(0);
        foodCard.setPrefWidth(0);

        ScrollPane cardsScrollPane = new ScrollPane(cardsRow);
        cardsScrollPane.getStyleClass().add("transparent-scroll-pane");
        cardsScrollPane.setFitToWidth(true);
        cardsScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(cardsScrollPane, Priority.ALWAYS);
        // Tall enough to show both cards whole, unless the window is too short, in which case the dialog shrinks and they scroll
        cardsScrollPane.prefViewportHeightProperty().bind(cardsRow.heightProperty());

        // ---- Dialog ----
        titleLabel.getStyleClass().add("title-label");
        titleLabel.setStyle("-fx-font-size: 18px;");
        subtitleLabel.getStyleClass().add("caption-label");
        subtitleLabel.setStyle("-fx-font-weight: normal;");
        subtitleLabel.setWrapText(true);

        buttonRow.setAlignment(Pos.CENTER_RIGHT);

        // As tall as it needs to be, but no taller than most of the window, past which the cards scroll
        VBox dialog = new VBox(14, titleLabel, subtitleLabel, cardsScrollPane, buttonRow) {
            @Override
            protected double computePrefHeight(double width) {
                return Math.min(super.computePrefHeight(width), gamePane.getHeight() * LARGEST_SHARE_OF_WINDOW_HEIGHT);
            }
        };
        dialog.setPadding(new Insets(22));
        dialog.getStyleClass().add("panel");
        dialog.setStyle("-fx-background-color: rgba(25, 25, 25, 0.97);");
        dialog.setPrefWidth(DIALOG_WIDTH);
        dialog.setMaxWidth(DIALOG_WIDTH);
        dialog.setMaxHeight(USE_PREF_SIZE);
        getChildren().add(dialog);

        // Clicks on the backdrop shouldn't fall through to the world
        setOnMousePressed(event -> event.consume());

        // The lengths and speeds next to the stats follow the unit setting
        AppSettings.unitSystemProperty().addListener((_, _, _) -> refreshReadouts());
    }


    /*
     * Opening and closing:
     */

    /**
     * Opens the editor on {@code agent}. Pauses the simulation until the editor is closed.
     */
    public void openForAgent(@NotNull Agent agent) {
        if (isShowing() || !agent.isAlive()) return;

        simulationWasRunning = environment.isSimulationRunning();
        if (simulationWasRunning) environment.pauseSimulation();

        agentBeingEdited = agent;
        onSavedToLibrary = null;
        // While paused this runs straight away, and reads the agent while the simulation can't be changing it
        environment.callOnSimulationThread(() -> new AgentDataAndHealth(agent.getAgentData(), agent.getRadius() / agent.getAgentData().size()))
                .thenAccept(agentDataAndHealth -> {
                    healthShare = agentDataAndHealth.healthShare();
                    showEditor(agentDataAndHealth.agentData(), "Edit Agent",
                            "Applying replaces this agent with an edited copy. The copy keeps its brain, place, heading, age and share of its health.",
                            createButton("Cancel", this::close),
                            createButton("Reset", () -> fillInEditors(originalData)),
                            createPrimaryButton("Apply", this::applyEdits));
                });
    }

    /**
     * Opens the editor on a new, random agent, which can be saved to the agent library or spawned.
     *
     * @param onSavedToLibrary Called after the new agent is saved to the library, so the library can show it
     */
    public void openForNewAgent(@Nullable Runnable onSavedToLibrary) {
        if (isShowing()) return;

        agentBeingEdited = null;
        simulationWasRunning = false;
        this.onSavedToLibrary = onSavedToLibrary;
        healthShare = 1;
        showEditor(createRandomAgentData(), "Create Agent",
                "Starts as a random agent, with a random brain. Change whatever you like, then save it to the library or spawn it.",
                createButton("Cancel", this::close),
                createButton("Randomize", () -> {
                    originalData = createRandomAgentData();
                    fillInEditors(originalData);
                }),
                createButton("Save to Library...", this::saveNewAgentToLibrary),
                createPrimaryButton("Spawn in View", this::spawnNewAgentInView));
    }

    private void showEditor(@NotNull AgentData agentData, @NotNull String title, @NotNull String subtitle, @NotNull Button... buttons) {
        makeFoodPreferenceEditors();
        originalData = agentData;
        titleLabel.setText(title);
        subtitleLabel.setText(subtitle);
        buttonRow.getChildren().setAll(buttons);
        fillInEditors(agentData);
        gamePane.getChildren().add(this);
    }

    public void close() {
        gamePane.getChildren().remove(this);
        agentBeingEdited = null;
        onSavedToLibrary = null;
        if (simulationWasRunning) environment.startSimulation();
        simulationWasRunning = false;
    }

    public boolean isShowing() {
        return getParent() != null;
    }


    /*
     * Actions:
     */

    private void applyEdits() {
        Agent agent = agentBeingEdited;
        if (agent == null) return;

        boolean cameraWasFollowingAgent = environment.isFollowingSelected() && environment.getSelectedAgent() == agent;
        AgentData editedData = buildEditedData();
        agentInteractions.replaceWithEditedCopy(agent, editedData).whenComplete((editedAgent, error) -> {
            if (error != null) {
                Popups.showError("Edit Failed", "Could not apply the changes to the agent.", MainMenuPane.describeError(error));
            } else if (cameraWasFollowingAgent) {
                environment.goToAgent(editedAgent);
            }
        });
        close();
    }

    private void saveNewAgentToLibrary() {
        boolean saved = AgentInspectorPane.saveToLibrary(buildEditedData(), "new_agent");
        if (saved && onSavedToLibrary != null) onSavedToLibrary.run();
    }

    private void spawnNewAgentInView() {
        AgentData newAgentData = buildEditedData();
        close();
        environment.spawnSelectedAgent(newAgentData, environment.getViewCenterWorldPosition())
                .thenAccept(environment::goToAgent);
    }

    private @NotNull AgentData createRandomAgentData() {
        double size = NEW_AGENT_SMALLEST_SIZE + Math.random() * (NEW_AGENT_LARGEST_SIZE - NEW_AGENT_SMALLEST_SIZE);
        Color randomColor = Color.color(Math.random(), Math.random(), Math.random());
        return Agent.createRandomData(environment.getViewCenterWorldPosition(), randomColor, size);
    }


    /*
     * Moving values between the editors and agent data:
     */

    /**
     * Makes a row for each of the game's food types.
     */
    private void makeFoodPreferenceEditors() {
        foodGrid.getChildren().clear();
        foodPreferenceEditors = new TraitEditor[Food.getFoodTypeCount()];
        for (int foodTypeIndex = 0; foodTypeIndex < foodPreferenceEditors.length; foodTypeIndex++) {
            TraitEditor foodPreferenceEditor = new TraitEditor(Food.getTypeName(foodTypeIndex), 0, 1, 1, 2,
                    preference -> Food.FoodPreference.isPoisonous(preference) ? "Poisonous" : "");
            foodPreferenceEditor.nameLabel.setGraphic(createFoodSwatch(foodTypeIndex));
            foodPreferenceEditor.nameLabel.setGraphicTextGap(5);
            foodPreferenceEditor.readoutLabel.setTextFill(POISONOUS_TEXT_COLOR);
            foodPreferenceEditor.addToGrid(foodGrid, foodTypeIndex);
            foodPreferenceEditors[foodTypeIndex] = foodPreferenceEditor;
        }
    }

    private void fillInEditors(@NotNull AgentData agentData) {
        fillingInEditors = true;
        sizeEditor.setValue(agentData.size());
        energyEditor.setValue(100 * agentData.energy() / Agent.calculateCloneThreshold(agentData.size() * healthShare));
        maxAccelerationEditor.setValue(agentData.maxAcceleration());
        turnSpeedEditor.setValue(agentData.turnSpeed());
        visionRadiusEditor.setValue(agentData.visionRadius());
        fieldOfViewEditor.setValue(Math.toDegrees(agentData.fieldOfView()));
        healthRegenEditor.setValue(agentData.healthRegenSpeed());
        swimSkillEditor.setValue(agentData.swimSkill());
        attackEditor.setValue(agentData.attack());
        defenseEditor.setValue(agentData.defense());
        double[] preferences = agentData.foodPreference().preferences();
        for (int foodTypeIndex = 0; foodTypeIndex < foodPreferenceEditors.length; foodTypeIndex++) {
            foodPreferenceEditors[foodTypeIndex].setValue(preferences[foodTypeIndex]);
        }
        fillingInEditors = false;
        onAnyValueChanged();
    }

    /**
     * @return The data the editors describe, with the brain, color, place, generation and freezes of what the editor started from
     */
    private @NotNull AgentData buildEditedData() {
        double size = sizeEditor.getValue();
        double energy = energyEditor.getValue() / 100 * Agent.calculateCloneThreshold(size * healthShare);
        return new AgentData(
                originalData.position(),
                originalData.color(),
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
                originalData.brain(),
                originalData.generation(),
                originalData.freezes());
    }

    private double @NotNull [] readFoodPreferences() {
        double[] preferences = new double[foodPreferenceEditors.length];
        for (int foodTypeIndex = 0; foodTypeIndex < preferences.length; foodTypeIndex++) {
            preferences[foodTypeIndex] = foodPreferenceEditors[foodTypeIndex].getValue();
        }
        return preferences;
    }

    private void onAnyValueChanged() {
        if (fillingInEditors) return;

        // An agent can't see less far than its own size
        if (visionRadiusEditor.getValue() < sizeEditor.getValue()) {
            visionRadiusEditor.setValue(sizeEditor.getValue());
        }
        foodRadarChart.draw(readFoodPreferences());
        refreshReadouts();
    }

    private void refreshReadouts() {
        sizeEditor.refreshReadout();
        energyEditor.refreshReadout();
        maxAccelerationEditor.refreshReadout();
        turnSpeedEditor.refreshReadout();
        visionRadiusEditor.refreshReadout();
        fieldOfViewEditor.refreshReadout();
        healthRegenEditor.refreshReadout();
        swimSkillEditor.refreshReadout();
        attackEditor.refreshReadout();
        defenseEditor.refreshReadout();
        for (TraitEditor foodPreferenceEditor : foodPreferenceEditors) {
            foodPreferenceEditor.refreshReadout();
        }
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
     * One stat's row: its name, a slider, a box to type an exact value into, and a readout to the right.
     */
    private final class TraitEditor {
        private final Label nameLabel;
        private final Slider slider;
        private final TextField valueField = new TextField();
        private final Label readoutLabel = new Label();
        private final double minimum;
        private final double usualMaximum;
        private final double hardMaximum;
        private final String valueFormat;
        private final @Nullable DoubleFunction<String> describeValue;
        /** Set while the box is being filled in from the slider, so that doesn't count as the player typing */
        private boolean updatingValueField = false;

        /**
         * @param usualMaximum  Where the slider ends, unless a bigger value is put in
         * @param hardMaximum   The biggest value that can be typed in
         * @param decimals      How many decimal places the value is shown with
         * @param describeValue What to show to the right of the box, such as the value in other units, or {@code null} for nothing
         */
        private TraitEditor(@NotNull String name, double minimum, double usualMaximum, double hardMaximum, int decimals,
                            @Nullable DoubleFunction<String> describeValue) {
            this.minimum = minimum;
            this.usualMaximum = usualMaximum;
            this.hardMaximum = hardMaximum;
            this.valueFormat = "%." + decimals + "f";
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
        }

        private void addToGrid(@NotNull GridPane grid, int row) {
            grid.add(nameLabel, 0, row);
            grid.add(slider, 1, row);
            grid.add(valueField, 2, row);
            grid.add(readoutLabel, 3, row);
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

    private static @NotNull GridPane createEditorGrid() {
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
        return grid;
    }

    private static @NotNull VBox createCard(@NotNull String title, @NotNull javafx.scene.Node... contents) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("telemetry-category-label");
        VBox card = new VBox(10, titleLabel);
        card.getChildren().addAll(contents);
        card.setStyle(CARD_STYLE);
        card.setAlignment(Pos.TOP_CENTER);
        card.setFillWidth(true);
        return card;
    }

    private static @NotNull Label createHint(@NotNull String text) {
        Label hintLabel = new Label(text);
        hintLabel.getStyleClass().add("caption-label");
        hintLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: normal;");
        hintLabel.setWrapText(true);
        hintLabel.setMaxWidth(Double.MAX_VALUE);
        return hintLabel;
    }

    private static @NotNull Circle createFoodSwatch(int foodTypeIndex) {
        Circle swatch = new Circle(5, Food.getTypeColor(foodTypeIndex));
        swatch.setStroke(Color.web("#cccccc"));
        swatch.setStrokeWidth(0.75);
        return swatch;
    }

    private static @NotNull Button createButton(@NotNull String text, @NotNull Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("sim-button");
        button.setFocusTraversable(false);
        button.setStyle("-fx-font-size: 13px; -fx-padding: 8 20;");
        button.setOnAction(_ -> action.run());
        return button;
    }

    private static @NotNull Button createPrimaryButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createButton(text, action);
        button.getStyleClass().remove("sim-button");
        button.getStyleClass().add("selected-button");
        return button;
    }

    private record AgentDataAndHealth(@NotNull AgentData agentData, double healthShare) {
    }
}
