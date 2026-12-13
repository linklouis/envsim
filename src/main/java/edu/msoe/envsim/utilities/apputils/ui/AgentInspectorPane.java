package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.utilities.apputils.CauseOfDeath;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.simutils.AgentData;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.function.Consumer;

public class AgentInspectorPane extends VBox {
    private static final int MAX_AGENT_NAME_LENGTH = 80;

    @FXML private Label generationHeaderLabel, deadBannerLabel;
    @FXML private Button unitsButton, followButton, killButton, descendantButton;
    @FXML private Label energyLabel, healthLabel, massLabel, terrainLabel, ageLabel, biteCooldownLabel;
    @FXML private Label actionLabel, jitterLabel, speedLabel, turnRateLabel, effortLabel, accelerationLabel;
    @FXML private Label maxSpeedLabel, turnSpeedLabel, visionLabel, regenLabel, swimSkillLabel;
    @FXML private Label attackLabel, defenseLabel, fovLabel;
    @FXML private HeadingCompass headingCompass;
    @FXML private Label wanderLabel;
    @FXML private FoodRadarChart foodRadarChart;
    @FXML private FlowPane foodLegendPane;
    /** One label per food type, in the order of the food types. Made in {@link #setupFoodLegend}. */
    private final Label[] foodLabels = new Label[Food.getFoodTypeCount()];

    // Collapsible sections
    @FXML private HBox vitalsHeader, dynamicsHeader, attributesHeader, foodHeader;
    @FXML private VBox vitalsContent, dynamicsContent, attributesContent, foodContent;
    @FXML private Label vitalsArrowLabel, dynamicsArrowLabel, attributesArrowLabel, foodArrowLabel;

    private final Runnable onCloseCallback;
    private final Consumer<Agent> onGoToAgentCallback;
    private final Runnable onStopFollowingCallback;
    private final Consumer<Agent> onKillCallback;
    private final Consumer<Agent> onGoToDescendantCallback;
    private Agent currentAgent;
    /** Whether the camera is following the inspected agent, as of the last time {@link #showAgent} was called. */
    private boolean following = false;

    private final DoubleProperty maximumHeightLimit = new SimpleDoubleProperty(Double.MAX_VALUE);

    /**
     * @param onCloseCallback     Called when the inspector is closed
     * @param onGoToAgentCallback Called with the inspected agent when "Follow" is pressed
     * @param onStopFollowingCallback Called when "Stop Following" is pressed
     * @param onKillCallback      Called with the inspected agent when "Kill" is pressed
     * @param onGoToDescendantCallback Called with the dead agent's most recent living descendant when its button is pressed
     */
    public AgentInspectorPane(@Nullable Runnable onCloseCallback, @Nullable Consumer<Agent> onGoToAgentCallback,
                              @Nullable Runnable onStopFollowingCallback, @Nullable Consumer<Agent> onKillCallback,
                              @Nullable Consumer<Agent> onGoToDescendantCallback) {
        this.onCloseCallback = onCloseCallback;
        this.onGoToAgentCallback = onGoToAgentCallback;
        this.onStopFollowingCallback = onStopFollowingCallback;
        this.onKillCallback = onKillCallback;
        this.onGoToDescendantCallback = onGoToDescendantCallback;

        FXMLLoader loader = new FXMLLoader(getClass().getResource("/edu/msoe/envsim/AgentInspector.fxml"));
        loader.setRoot(this);
        loader.setController(this);

        try {
            loader.load();
        } catch (IOException e) {
            throw new RuntimeException("Failed to load AgentInspector.fxml", e);
        }

        setupCollapsibleSections();
        setupFoodLegend();
        setupUnitsButton();

        setPrefWidth(USE_COMPUTED_SIZE);
        setMaxWidth(USE_PREF_SIZE);
        setMaxHeight(USE_PREF_SIZE);
        setMinHeight(USE_PREF_SIZE);
        setStyle("-fx-background-color: rgba(30, 30, 30, 0.9); -fx-background-radius: 8; -fx-border-color: #555; -fx-border-radius: 8;");
        setVisible(false);
        setFocusTraversable(false);
        maximumHeightLimit.addListener(_ -> requestLayout());
    }

    private void setupCollapsibleSections() {
        makeCollapsible(vitalsHeader, vitalsContent, vitalsArrowLabel);
        makeCollapsible(dynamicsHeader, dynamicsContent, dynamicsArrowLabel);
        makeCollapsible(attributesHeader, attributesContent, attributesArrowLabel);
        makeCollapsible(foodHeader, foodContent, foodArrowLabel);
    }

    private void makeCollapsible(@NotNull HBox header, VBox content, Label arrowLabel) {
        header.setOnMouseClicked(_ -> {
            boolean isVisible = content.isVisible();
            content.setVisible(!isVisible);
            content.setManaged(!isVisible);
            arrowLabel.setText(isVisible ? "▶" : "▼");
        });
    }

    /**
     * Makes a label for each food type with a swatch in the food's own color next to it, so it's clear which is which.
     * The swatches never change, so this only has to happen once. The labels wrap onto more lines if they don't fit.
     */
    private void setupFoodLegend() {
        for (int foodTypeIndex = 0; foodTypeIndex < foodLabels.length; foodTypeIndex++) {
            Label foodLabel = new Label();
            foodLabel.getStyleClass().add("value-label");
            foodLabel.setStyle("-fx-font-size: 11px;");

            Circle swatch = new Circle(5, Food.getTypeColor(foodTypeIndex));
            swatch.setStroke(Color.web("#cccccc"));
            swatch.setStrokeWidth(0.75);
            foodLabel.setGraphic(swatch);
            foodLabel.setGraphicTextGap(4);

            foodLabels[foodTypeIndex] = foodLabel;
            foodLegendPane.getChildren().add(foodLabel);
        }
    }

    private void setupUnitsButton() {
        updateUnitsButton();
        AppSettings.unitSystemProperty().addListener((_, _, _) -> updateUnitsButton());
    }

    private void updateUnitsButton() {
        unitsButton.setText(AppSettings.getUnitSystem().getDisplayName());
    }

    @FXML
    private void cycleUnits() {
        AppSettings.setUnitSystem(AppSettings.getUnitSystem().next());
    }

    @FXML
    private void toggleFollowing() {
        if (currentAgent == null) return;

        if (following) {
            if (onStopFollowingCallback != null) onStopFollowingCallback.run();
        } else if (onGoToAgentCallback != null) {
            onGoToAgentCallback.accept(currentAgent);
        }
    }

    @FXML
    private void killCurrentAgent() {
        if (currentAgent == null || !currentAgent.isAlive()) return;

        if (onKillCallback != null) onKillCallback.accept(currentAgent);
    }

    @FXML
    private void goToMostRecentDescendant() {
        if (currentAgent == null) return;

        Agent mostRecentDescendant = currentAgent.findMostRecentLivingDescendant();
        if (mostRecentDescendant != null && onGoToDescendantCallback != null) onGoToDescendantCallback.accept(mostRecentDescendant);
    }

    /**
     * @param following Whether the camera is following {@code agent}, which decides if the button follows or stops following
     */
    public void showAgent(@NotNull Agent agent, boolean following) {
        this.currentAgent = agent;
        this.following = following;
        followButton.setText(following ? "Stop Following" : "Follow");
        AgentData data = agent.getAgentData();
        UnitSystem units = AppSettings.getUnitSystem();

        generationHeaderLabel.setText("Gen " + UnitSystem.formatWholeNumber(data.generation()));

        boolean agentIsDead = !agent.isAlive();
        deadBannerLabel.setVisible(agentIsDead);
        deadBannerLabel.setManaged(agentIsDead);
        if (agentIsDead) {
            CauseOfDeath causeOfDeath = agent.getCauseOfDeath();
            deadBannerLabel.setText(causeOfDeath != null ? "This agent " + causeOfDeath.getDescription() : "This agent has died");
        }

        // A living agent can be killed, and a dead one can lead to whatever became of its line
        killButton.setVisible(!agentIsDead);
        killButton.setManaged(!agentIsDead);
        descendantButton.setVisible(agentIsDead);
        descendantButton.setManaged(agentIsDead);
        if (agentIsDead) {
            boolean hasLivingDescendant = agent.findMostRecentLivingDescendant() != null;
            descendantButton.setDisable(!hasLivingDescendant);
            descendantButton.setText(hasLivingDescendant ? "Go to Most Recent Descendant" : "No Living Descendants");
        }

        // Vitals
        energyLabel.setText(UnitSystem.formatNumber(data.energy()) + " / " + UnitSystem.formatNumber(agent.calculateCloneThreshold()));
        healthLabel.setText(units.lengthValue(agent.getRadius()) + " / " + units.formatLength(data.size()));
        massLabel.setText(units.formatMass(agent.getMass()));
        terrainLabel.setText(agent.getTerrainType().name());
        actionLabel.setText(agent.getPriority());
        ageLabel.setText(units.formatDuration(agent.getAgeInTicks()));
        int biteCooldownTicks = agent.getBiteCooldownTicks();
        biteCooldownLabel.setText(biteCooldownTicks > 0 ? units.formatDuration(biteCooldownTicks) : "Ready");

        // Dynamics
        speedLabel.setText(units.formatSpeed(agent.getSpeed()));
        accelerationLabel.setText(units.formatAcceleration(agent.getAcceleration()));
        turnRateLabel.setText(units.formatTurnRate(Math.abs(agent.getTurnRate())));
        effortLabel.setText(UnitSystem.formatNumber(agent.getMovementEffort()));
        jitterLabel.setText(UnitSystem.formatNumber(agent.getJitterRequested()));
        headingCompass.draw(agent.getHeadingAngle(), agent.getWanderPull(), agent.getJitterRequested(), agent.getRequestedTurnFraction());
        wanderLabel.setText(describeWanderPull(agent.getWanderPull()));

        // Attributes
        maxSpeedLabel.setText(UnitSystem.formatNumber(data.maxAcceleration()));
        turnSpeedLabel.setText(UnitSystem.formatNumber(data.turnSpeed()));
        visionLabel.setText(units.formatLength(data.visionRadius()));
        fovLabel.setText(UnitSystem.formatAngle(data.fieldOfView()));
        regenLabel.setText(units.formatSpeed(data.healthRegenSpeed()));
        swimSkillLabel.setText(UnitSystem.formatNumber(data.swimSkill()));
        attackLabel.setText(UnitSystem.formatNumber(data.attack()));
        defenseLabel.setText(UnitSystem.formatNumber(data.defense()));

        // Food preferences
        double[] foodPreferences = data.foodPreference().preferences();
        for (int foodTypeIndex = 0; foodTypeIndex < foodLabels.length; foodTypeIndex++) {
            foodLabels[foodTypeIndex].setText(Food.getTypeName(foodTypeIndex) + ": " + UnitSystem.formatNumber(foodPreferences[foodTypeIndex]));
        }

        foodRadarChart.draw(foodPreferences);

        setVisible(true);
    }

    /**
     * @return Which way the wander is pulling, from the agent's point of view, such as "40% right"
     */
    private static @NotNull String describeWanderPull(double wanderPull) {
        long percent = Math.round(Math.abs(wanderPull) * 100);
        if (percent == 0) return "Straight ahead";
        // A positive pull turns clockwise on screen, which is to the agent's right
        return percent + "% " + (wanderPull > 0 ? "right" : "left");
    }

    @FXML
    private void saveCurrentAgent() {
        if (currentAgent == null) return;

        File dir = new File("agents");
        if (!dir.exists()) dir.mkdirs();

        // Taken now, since the inspector can let go of the agent while the dialogs are open
        AgentData agentData = currentAgent.getAgentData();
        String suggestedName = "agent_gen" + agentData.generation();
        Popups.askForText("Save Agent", "Save Agent to Library", "Enter agent name:", suggestedName).ifPresent(name -> {
            String agentName = sanitizeAgentName(name);
            if (!agentName.isEmpty()) {
                File targetFile = new File(dir, agentName + ".agent");
                if (targetFile.exists() && !confirmOverwrite(agentName)) return;
                try {
                    agentData.saveToFile(targetFile);
                } catch (Exception e) {
                    Popups.showError("Save Failed", "Could not save agent", e.getMessage());
                }
            }
        });
    }

    /**
     * Windows doesn't allow some characters in file names, or names that end in a dot or a space, so those are replaced or trimmed.
     */
    private static @NotNull String sanitizeAgentName(@NotNull String rawName) {
        String name = rawName.trim().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        if (name.length() > MAX_AGENT_NAME_LENGTH) {
            name = name.substring(0, MAX_AGENT_NAME_LENGTH);
        }
        return name.replaceAll("[. ]+$", "");
    }

    private boolean confirmOverwrite(@NotNull String agentName) {
        return Popups.confirm("Overwrite Agent", "Agent Already Exists",
                "A saved agent named '" + agentName + "' already exists. Do you want to overwrite it?");
    }

    @FXML
    public void hide() {
        if (isVisible()) {
            currentAgent = null;
            setVisible(false);
            if (onCloseCallback != null) {
                onCloseCallback.run();
            }
        }
    }

    public DoubleProperty maximumHeightLimitProperty() {
        return maximumHeightLimit;
    }

    @Override
    protected double computePrefHeight(double width) {
        double contentHeight = Math.ceil(super.computePrefHeight(width));
        return Math.min(contentHeight, maximumHeightLimit.get());
    }
}