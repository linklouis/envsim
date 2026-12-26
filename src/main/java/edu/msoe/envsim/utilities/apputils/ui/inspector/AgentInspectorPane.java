package edu.msoe.envsim.utilities.apputils.ui.inspector;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.utilities.apputils.CauseOfDeath;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.apputils.ui.common.Popups;
import edu.msoe.envsim.utilities.apputils.ui.common.UiControls;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.simutils.freezing.FreezableTrait;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import edu.msoe.envsim.utilities.simutils.freezing.TraitFreeze;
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
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public class AgentInspectorPane extends VBox {
    private static final int MAX_AGENT_NAME_LENGTH = 80;
    private static final File AGENT_DIRECTORY = new File("agents");
    /** Fixed, so long text like the food key wraps instead of widening the inspector over the world */
    private static final double INSPECTOR_WIDTH = 330;

    /**
     * What the buttons in the Actions section do. The inspector only shows the buttons, and the game decides what they do.
     */
    public interface AgentActions {
        void feed(@NotNull Agent agent);

        void heal(@NotNull Agent agent);

        /** Lets the player pick where to put the agent down */
        void move(@NotNull Agent agent);

        /** Makes a clone of the agent: an exact copy, which costs it nothing */
        void cloneAgent(@NotNull Agent agent);

        /** Makes several clones of the agent at once */
        void spawnClones(@NotNull Agent agent);

        /** Has the agent reproduce: it splits its energy with a mutated child */
        void reproduce(@NotNull Agent agent);

        /** Opens the agent's stats to be changed */
        void edit(@NotNull Agent agent);

        void toggleSpeciesHighlight(@NotNull Agent agent);

        /** @return Whether the species highlighted is the one picked through {@code agent}, so its button turns the highlight off */
        boolean isHighlightingSpeciesOf(@NotNull Agent agent);

        /** Asks first, since it can kill a lot of agents */
        void killSpecies(@NotNull Agent agent);

        /** Asks which traits to freeze, and for whom */
        void freeze(@NotNull Agent agent);

        /** Lifts {@code freeze} from every agent that has it */
        void liftFreeze(@NotNull TraitFreeze freeze);

        /** Lifts {@code freeze} from {@code agent} and its descendants only */
        void liftFreezeFromLine(@NotNull Agent agent, @NotNull TraitFreeze freeze);
    }

    /** Put after the value of a trait that won't change in the agent's children */
    private static final String FROZEN_MARK = "  \uD83D\uDD12";

    @FXML private Label generationHeaderLabel, deadBannerLabel;
    @FXML private Button unitsButton, followButton, killButton, descendantButton, highlightSpeciesButton;
    @FXML private Label energyLabel, healthLabel, massLabel, terrainLabel, ageLabel, biteCooldownLabel;
    @FXML private Label actionLabel, jitterLabel, speedLabel, turnRateLabel, effortLabel, accelerationLabel;
    @FXML private Label maxSpeedLabel, turnSpeedLabel, visionLabel, regenLabel, swimSkillLabel;
    @FXML private Label attackLabel, defenseLabel, fovLabel;
    @FXML private HeadingCompass headingCompass;
    @FXML private Label wanderLabel;
    @FXML private FoodRadarChart foodRadarChart;
    @FXML private FlowPane foodLegendPane;
    /** One label per food type, in the order of the food types. Made in {@link #setupFoodLegend}. */
    private Label[] foodLabels = new Label[0];
    /** The food types the legend was made for. Each game can have different ones, so the legend is made again when they change. */
    private @Nullable List<Food.FoodType> legendFoodTypes = null;

    // Collapsible sections
    @FXML private HBox vitalsHeader, dynamicsHeader, attributesHeader, foodHeader, actionsHeader, freezesHeader;
    @FXML private VBox vitalsContent, dynamicsContent, attributesContent, foodContent, actionsContent, freezesContent;
    @FXML private Label vitalsArrowLabel, dynamicsArrowLabel, attributesArrowLabel, foodArrowLabel, actionsArrowLabel, freezesArrowLabel;
    @FXML private VBox actionsCard, freezesCard;
    /*
     * What the freezes section was last filled in for, so it is only made again when something changes, not every frame
     */
    private @Nullable Agent freezesShownFor = null;
    private @Nullable List<TraitFreeze> freezesShown = null;
    private @Nullable FrozenTraits globallyFrozenShown = null;
    private boolean freezesShownForLivingAgent = false;

    private final Runnable onCloseCallback;
    private final Consumer<Agent> onGoToAgentCallback;
    private final Runnable onStopFollowingCallback;
    private final Consumer<Agent> onKillCallback;
    private final Consumer<Agent> onGoToDescendantCallback;
    /** {@code null} until the game hands them over with {@link #setAgentActions}, which leaves the action buttons doing nothing */
    private @Nullable AgentActions agentActions = null;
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
        setupFoodLegend(Food.BUILT_IN_FOOD_TYPES);
        setupUnitsButton();

        setPrefWidth(INSPECTOR_WIDTH);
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
        makeCollapsible(actionsHeader, actionsContent, actionsArrowLabel);
        makeCollapsible(freezesHeader, freezesContent, freezesArrowLabel);
    }

    public void setAgentActions(@Nullable AgentActions agentActions) {
        this.agentActions = agentActions;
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
     * The swatches only change when a game with different food types is started, so this only happens then.
     * The labels wrap onto more lines if they don't fit.
     *
     * @param foodTypes The food types of the agent's game
     */
    private void setupFoodLegend(@NotNull List<Food.FoodType> foodTypes) {
        if (foodTypes == legendFoodTypes) return;
        legendFoodTypes = foodTypes;
        foodLabels = new Label[foodTypes.size()];
        foodLegendPane.getChildren().clear();
        for (int foodTypeIndex = 0; foodTypeIndex < foodLabels.length; foodTypeIndex++) {
            Label foodLabel = new Label();
            foodLabel.getStyleClass().add("value-label");
            foodLabel.setStyle("-fx-font-size: 11px;");

            Circle swatch = new Circle(5, foodTypes.get(foodTypeIndex).getColor());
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

    /**
     * Passes the inspected agent to one of the {@link AgentActions}, as long as it is still alive.
     */
    private void actOnCurrentAgent(@NotNull BiConsumer<AgentActions, Agent> action) {
        if (agentActions == null || currentAgent == null || !currentAgent.isAlive()) return;
        action.accept(agentActions, currentAgent);
    }

    @FXML
    private void feedCurrentAgent() {
        actOnCurrentAgent(AgentActions::feed);
    }

    @FXML
    private void healCurrentAgent() {
        actOnCurrentAgent(AgentActions::heal);
    }

    @FXML
    private void moveCurrentAgent() {
        actOnCurrentAgent(AgentActions::move);
    }

    @FXML
    private void cloneCurrentAgent() {
        actOnCurrentAgent(AgentActions::cloneAgent);
    }

    @FXML
    private void spawnClonesOfCurrentAgent() {
        actOnCurrentAgent(AgentActions::spawnClones);
    }

    @FXML
    private void reproduceCurrentAgent() {
        actOnCurrentAgent(AgentActions::reproduce);
    }

    @FXML
    private void editCurrentAgent() {
        actOnCurrentAgent(AgentActions::edit);
    }

    @FXML
    private void toggleSpeciesHighlight() {
        actOnCurrentAgent(AgentActions::toggleSpeciesHighlight);
    }

    @FXML
    private void killSpeciesOfCurrentAgent() {
        actOnCurrentAgent(AgentActions::killSpecies);
    }

    @FXML
    private void freezeCurrentAgent() {
        actOnCurrentAgent(AgentActions::freeze);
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

        // A living agent can be acted on, and a dead one can lead to whatever became of its line
        actionsCard.setVisible(!agentIsDead);
        actionsCard.setManaged(!agentIsDead);
        descendantButton.setVisible(agentIsDead);
        descendantButton.setManaged(agentIsDead);
        if (agentIsDead) {
            boolean hasLivingDescendant = agent.findMostRecentLivingDescendant() != null;
            descendantButton.setDisable(!hasLivingDescendant);
            descendantButton.setText(hasLivingDescendant ? "Go to Most Recent Descendant" : "No Living Descendants");
        } else {
            boolean speciesIsHighlighted = agentActions != null && agentActions.isHighlightingSpeciesOf(agent);
            highlightSpeciesButton.setText(speciesIsHighlighted ? "Stop Highlighting" : "Highlight Species");
        }

        // Vitals
        energyLabel.setText(UnitSystem.formatNumber(data.energy()) + " / " + UnitSystem.formatNumber(agent.calculateReproductionThreshold()));
        healthLabel.setText(units.lengthValue(agent.getRadius()) + " / " + units.formatLength(data.size()));
        massLabel.setText(units.formatMass(agent.getMass()));
        terrainLabel.setText(agent.getTerrainType().getDisplayName());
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

        // Attributes, with a lock after the ones that won't change in its children
        FrozenTraits frozen = agent.getFrozenTraits();
        maxSpeedLabel.setText(markIfFrozen(UnitSystem.formatNumber(data.maxAcceleration()), FreezableTrait.MAX_ACCELERATION, frozen));
        turnSpeedLabel.setText(markIfFrozen(UnitSystem.formatNumber(data.turnSpeed()), FreezableTrait.TURN_SPEED, frozen));
        visionLabel.setText(markIfFrozen(units.formatLength(data.visionRadius()), FreezableTrait.VISION_RADIUS, frozen));
        fovLabel.setText(markIfFrozen(UnitSystem.formatAngle(data.fieldOfView()), FreezableTrait.FIELD_OF_VIEW, frozen));
        regenLabel.setText(markIfFrozen(units.formatSpeed(data.healthRegenSpeed()), FreezableTrait.HEALTH_REGEN_SPEED, frozen));
        swimSkillLabel.setText(markIfFrozen(UnitSystem.formatNumber(data.swimSkill()), FreezableTrait.SWIM_SKILL, frozen));
        attackLabel.setText(markIfFrozen(UnitSystem.formatNumber(data.attack()), FreezableTrait.ATTACK, frozen));
        defenseLabel.setText(markIfFrozen(UnitSystem.formatNumber(data.defense()), FreezableTrait.DEFENSE, frozen));
        healthLabel.setText(markIfFrozen(healthLabel.getText(), FreezableTrait.SIZE, frozen));

        // Food preferences
        double[] foodPreferences = data.foodPreference().preferences();
        List<Food.FoodType> foodTypes = agent.getEnvironment().getFoodTypes();
        setupFoodLegend(foodTypes);
        for (int foodTypeIndex = 0; foodTypeIndex < foodLabels.length; foodTypeIndex++) {
            String foodText = foodTypes.get(foodTypeIndex).getDisplayName() + ": " + UnitSystem.formatNumber(foodPreferences[foodTypeIndex]);
            foodLabels[foodTypeIndex].setText(frozen.isFoodFrozen(foodTypeIndex) ? foodText + FROZEN_MARK : foodText);
        }

        showFreezes(agent);

        foodRadarChart.draw(foodPreferences, foodTypes);

        setVisible(true);
    }

    private static @NotNull String markIfFrozen(@NotNull String text, @NotNull FreezableTrait trait, @NotNull FrozenTraits frozen) {
        return frozen.isFrozen(trait) ? text + FROZEN_MARK : text;
    }

    /**
     * Fills in the freezes section: each of the agent's own freezes, with buttons to lift it, and what is frozen for
     * the whole game. Only made again when one of those changes.
     */
    private void showFreezes(@NotNull Agent agent) {
        List<TraitFreeze> freezes = agent.getFreezes();
        FrozenTraits globallyFrozen = agent.getGloballyFrozenTraits();
        boolean agentIsAlive = agent.isAlive();
        if (agent == freezesShownFor && freezes == freezesShown && globallyFrozen.equals(globallyFrozenShown)
                && agentIsAlive == freezesShownForLivingAgent) return;
        freezesShownFor = agent;
        freezesShown = freezes;
        globallyFrozenShown = globallyFrozen;
        freezesShownForLivingAgent = agentIsAlive;

        boolean anythingFrozen = !freezes.isEmpty() || !globallyFrozen.isEmpty();
        freezesCard.setVisible(anythingFrozen);
        freezesCard.setManaged(anythingFrozen);
        freezesContent.getChildren().clear();

        List<String> foodNames = agent.getEnvironment().getFoodTypes().stream().map(Food.FoodType::getDisplayName).toList();
        for (TraitFreeze freeze : freezes) {
            Label descriptionLabel = new Label(freeze.description());
            descriptionLabel.getStyleClass().add("value-label");
            descriptionLabel.setStyle("-fx-font-weight: bold;");
            descriptionLabel.setWrapText(true);
            Label traitsLabel = new Label(freeze.frozenTraits().describe(foodNames));
            traitsLabel.getStyleClass().add("caption-label");
            traitsLabel.setWrapText(true);
            VBox freezeBox = new VBox(4, descriptionLabel, traitsLabel);

            if (agentIsAlive) {
                Button liftButton = createStretchedButton("Lift From All", () -> {
                    if (agentActions != null) agentActions.liftFreeze(freeze);
                });
                Button liftFromLineButton = createStretchedButton("Lift From This Line", () -> {
                    if (agentActions != null && currentAgent != null) agentActions.liftFreezeFromLine(currentAgent, freeze);
                });
                freezeBox.getChildren().add(new HBox(6, liftButton, liftFromLineButton));
            }
            freezesContent.getChildren().add(freezeBox);
        }

        if (!globallyFrozen.isEmpty()) {
            Label wholeGameLabel = new Label("Every agent (lift in the menu)");
            wholeGameLabel.getStyleClass().add("value-label");
            wholeGameLabel.setStyle("-fx-font-weight: bold;");
            Label traitsLabel = new Label(globallyFrozen.describe(foodNames));
            traitsLabel.getStyleClass().add("caption-label");
            traitsLabel.setWrapText(true);
            freezesContent.getChildren().add(new VBox(4, wholeGameLabel, traitsLabel));
        }
    }

    /**
     * @return A button the size of the inspector's other buttons, which shares its row's width with the others
     */
    private static @NotNull Button createStretchedButton(@NotNull String text, @NotNull Runnable action) {
        Button button = UiControls.createButton(text, action);
        button.setStyle("-fx-font-size: 11px;");
        UiControls.stretch(button);
        return button;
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

        // Taken now, since the inspector can let go of the agent while the dialogs are open
        AgentData agentData = currentAgent.getAgentData();
        saveToLibrary(agentData, currentAgent.getEnvironment().getFoodTypes(), "agent_gen" + agentData.generation());
    }

    /**
     * Asks the player for a name, then saves the agent to the agent library under it.
     *
     * @param foodTypes The food types of the agent's game, which its preferences are in the order of
     * @return Whether the agent was saved
     */
    public static boolean saveToLibrary(@NotNull AgentData agentData, @NotNull List<Food.FoodType> foodTypes, @NotNull String suggestedName) {
        if (!AGENT_DIRECTORY.exists()) AGENT_DIRECTORY.mkdirs();

        Optional<String> chosenName = Popups.askForText("Save Agent", "Save Agent to Library", "Enter agent name:", suggestedName);
        if (chosenName.isEmpty()) return false;

        String agentName = sanitizeAgentName(chosenName.get());
        if (agentName.isEmpty()) return false;

        File targetFile = new File(AGENT_DIRECTORY, agentName + ".agent");
        if (targetFile.exists() && !confirmOverwrite(agentName)) return false;
        try {
            agentData.saveToFile(targetFile, foodTypes);
            return true;
        } catch (Exception e) {
            Popups.showError("Save Failed", "Could not save agent", e.getMessage());
            return false;
        }
    }

    /**
     * Windows doesn't allow some characters in file names, or names that end in a dot or a space, so those are replaced or trimmed.
     */
    public static @NotNull String sanitizeAgentName(@NotNull String rawName) {
        String name = rawName.trim().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        if (name.length() > MAX_AGENT_NAME_LENGTH) {
            name = name.substring(0, MAX_AGENT_NAME_LENGTH);
        }
        return name.replaceAll("[. ]+$", "");
    }

    private static boolean confirmOverwrite(@NotNull String agentName) {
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