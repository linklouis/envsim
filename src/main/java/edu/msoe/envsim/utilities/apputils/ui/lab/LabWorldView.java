package edu.msoe.envsim.utilities.apputils.ui.lab;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.utilities.apputils.AgentInteractions;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.apputils.training.WorldPlan;
import edu.msoe.envsim.utilities.apputils.ui.common.SegmentedBar;
import edu.msoe.envsim.utilities.apputils.ui.common.ToastLabel;
import edu.msoe.envsim.utilities.apputils.ui.common.UiControls;
import edu.msoe.envsim.utilities.apputils.ui.inspector.AgentEditorPane;
import edu.msoe.envsim.utilities.apputils.ui.inspector.AgentInspectorPane;
import edu.msoe.envsim.utilities.apputils.ui.inspector.GroupSelectionPane;
import edu.msoe.envsim.utilities.apputils.ui.inspector.InspectorAgentActions;
import edu.msoe.envsim.utilities.apputils.ui.inspector.SpeciesHighlightBanner;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyControlMode;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSmallButton;

/**
 * A world of the Lab's that is shown and runs live, made from a {@link WorldPlan}: the test world, and the world the
 * best brain of a training run is watched in. Under it are its controls: pause (also Space), the speed, and fitting
 * the whole world in the view. It can be zoomed and panned. Clicking an agent opens an agent inspector, like the
 * game's, whose actions act on this world, and Shift-dragging selects a group of agents.
 * <p>
 * The world is made the first time one is started in it, and the difficulty it is started at is held there.
 * </p>
 */
final class LabWorldView extends VBox {
    private static final List<String> SPEED_NAMES = List.of("1×", "5×", "20×", "Max");
    /** Ticks per second for each speed. 1× is real time. */
    private static final List<Double> SPEED_RATES = List.of(UnitSystem.TICKS_PER_SECOND, UnitSystem.TICKS_PER_SECOND * 5,
            UnitSystem.TICKS_PER_SECOND * 20, Double.POSITIVE_INFINITY);
    private static final int STARTING_WORLD_SIZE = 20 * Environment.TERRAIN_RESOLUTION_RATIO;

    private @Nullable Environment world = null;
    private boolean worldStarted = false;
    /** Made with the world, since they all act on it */
    private @Nullable AgentInteractions agentInteractions = null;
    private @Nullable AgentInspectorPane inspectorPane = null;
    private @Nullable AgentEditorPane agentEditorPane = null;
    private final ToastLabel toastLabel = new ToastLabel();

    private final Pane worldHolder = new Pane();
    /** The world, with the inspector and the other panels over it */
    private final StackPane worldFrame;
    private final Label placeholderLabel;
    private final Button pauseButton;
    private int speedChoice;
    private final Label statusLabel = new Label();
    /** Says what the world is showing, before the readouts, or {@code null} for nothing */
    private @Nullable String worldDescription = null;

    /**
     * @param placeholderText    Shown where the world will be, until one is started
     * @param initialSpeedChoice Which speed it starts at, from 0 (1×) to 3 (as fast as it can)
     * @param hint               Explains the controls, under them
     */
    LabWorldView(@NotNull String placeholderText, int initialSpeedChoice, @NotNull String hint) {
        super(10);
        speedChoice = initialSpeedChoice;

        // Its size comes from the space it is given, not from the world inside it, so it can shrink as well as grow
        worldHolder.setMinSize(0, 0);
        worldHolder.setPrefSize(400, 300);
        Rectangle worldClip = new Rectangle();
        worldClip.widthProperty().bind(worldHolder.widthProperty());
        worldClip.heightProperty().bind(worldHolder.heightProperty());
        worldHolder.setClip(worldClip);
        placeholderLabel = new Label(placeholderText);
        placeholderLabel.getStyleClass().add("caption-label");
        placeholderLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: normal;");
        placeholderLabel.setWrapText(true);
        placeholderLabel.setPadding(new Insets(0, 20, 0, 20));
        worldFrame = new StackPane(worldHolder, placeholderLabel, toastLabel);
        // Sized by the space it is given, not by the inspector and panels inside it, which would otherwise push the page taller than the window
        worldFrame.setMinSize(0, 0);
        worldFrame.setPrefSize(400, 300);
        worldFrame.setStyle("-fx-background-color: #151515; -fx-border-color: #3a3a3a; -fx-border-radius: 6; -fx-background-radius: 6;");
        VBox.setVgrow(worldFrame, Priority.ALWAYS);

        pauseButton = createSmallButton("Pause", this::togglePause);
        Button fitViewButton = createSmallButton("Fit View", this::fitView);
        Label speedLabel = new Label("Speed");
        speedLabel.getStyleClass().add("caption-label");
        HBox speedBar = new SegmentedBar(SPEED_NAMES, speedChoice, choice -> {
            speedChoice = choice;
            applySpeed();
        });
        statusLabel.getStyleClass().add("value-label");
        Region controlsSpacer = new Region();
        HBox.setHgrow(controlsSpacer, Priority.ALWAYS);
        HBox controlsRow = new HBox(10, pauseButton, speedLabel, speedBar, fitViewButton, controlsSpacer, statusLabel);
        controlsRow.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(worldFrame, controlsRow, UiControls.createHint(hint));
        updateControls();

        // Lengths and times in the readouts follow the unit setting
        AppSettings.unitSystemProperty().addListener((_, _, _) -> showStatus());
    }

    private @NotNull Environment getOrCreateWorld() {
        if (world != null) return world;

        Environment newWorld = new Environment(400, 300, STARTING_WORLD_SIZE, STARTING_WORLD_SIZE, 0.3, false,
                () -> { }, () -> { }, () -> { }, this::onAgentSelected,
                // So the world never touches the learned difficulty policy, which belongs to the game
                DifficultyControlMode.HEURISTIC);
        newWorld.setDifficultyHeld(true);
        newWorld.widthProperty().bind(worldHolder.widthProperty());
        newWorld.heightProperty().bind(worldHolder.heightProperty());
        // Before the world starts, the placeholder sits over it, and the world doesn't take clicks
        newWorld.setMouseTransparent(true);
        worldHolder.getChildren().add(newWorld);
        world = newWorld;

        // The same tools as the game's, acting on this world instead
        AgentInteractions interactions = new AgentInteractions(newWorld);
        AgentEditorPane editorPane = new AgentEditorPane(worldFrame, newWorld, interactions);
        AgentInspectorPane inspector = new AgentInspectorPane(newWorld::clearSelectedAgent, newWorld::goToAgent, newWorld::stopFollowing,
                newWorld::killAgent, agent -> {
                    newWorld.selectAgent(agent);
                    newWorld.goToAgent(agent);
                });
        inspector.setAgentActions(new InspectorAgentActions(interactions, editorPane, toastLabel::show).create());
        StackPane.setAlignment(inspector, Pos.TOP_RIGHT);
        StackPane.setMargin(inspector, new Insets(10));
        inspector.maximumHeightLimitProperty().bind(worldFrame.heightProperty().subtract(20));
        GroupSelectionPane groupSelectionPane = new GroupSelectionPane(interactions);
        StackPane.setMargin(groupSelectionPane, new Insets(10));
        SpeciesHighlightBanner speciesHighlightBanner = new SpeciesHighlightBanner(interactions);
        // Under the placeholder and the messages, over the world
        worldFrame.getChildren().addAll(1, List.of(inspector, groupSelectionPane, speciesHighlightBanner));
        agentInteractions = interactions;
        agentEditorPane = editorPane;
        inspectorPane = inspector;
        return newWorld;
    }

    /**
     * Called by the world every frame with the agent picked in it, or {@code null} if none is, like the game's inspector.
     */
    private void onAgentSelected(@Nullable Agent agent) {
        showStatus();
        if (inspectorPane == null || world == null) return;
        if (agent != null) {
            // A single agent's inspector takes the place of the group's panel
            if (agentInteractions != null && agentInteractions.hasGroupSelection()) agentInteractions.clearGroupSelection();
            inspectorPane.showAgent(agent, world.isFollowingSelected());
        } else {
            inspectorPane.hide();
        }
    }


    /*
     * Starting and stopping:
     */

    /**
     * Starts the world over from {@code plan}, and runs it.
     *
     * @throws RuntimeException if the world can't be made from the plan
     */
    void start(@NotNull WorldPlan plan) {
        Environment shownWorld = getOrCreateWorld();
        shownWorld.startNewWorld(plan.terrain(), plan.foodTypes(), plan.terrainTypes(), () -> plan.populate(shownWorld));
        // A new world starts at the easiest difficulty with nothing frozen, so these are set afterwards
        shownWorld.runOnSimulationThread(() -> plan.applySettings(shownWorld));
        // The agents the tools were holding on to are gone
        if (agentInteractions != null) agentInteractions.reset();
        if (inspectorPane != null) inspectorPane.hide();
        worldStarted = true;
        shownWorld.setMouseTransparent(false);
        placeholderLabel.setVisible(false);
        fitView();
        applySpeed();
        shownWorld.startSimulation();
        updateControls();
        showStatus();
    }

    boolean isStarted() {
        return worldStarted;
    }

    /**
     * @param worldDescription Says what the world is showing, before its readouts, or {@code null} for nothing
     */
    void setWorldDescription(@Nullable String worldDescription) {
        this.worldDescription = worldDescription;
        showStatus();
    }

    /**
     * Called when the view is left or the Lab is closed. The world pauses, so it doesn't use the computer in the background.
     */
    void onHidden() {
        if (agentEditorPane != null && agentEditorPane.isShowing()) agentEditorPane.close();
        if (agentInteractions != null && agentInteractions.isMovingAnAgent()) agentInteractions.cancelMoving();
        if (world != null && world.isSimulationRunning()) {
            world.pauseSimulation();
            updateControls();
        }
    }

    /**
     * Escape closes the world's agent editor, or stops moving an agent.
     *
     * @return Whether Escape was used for something in the world
     */
    boolean onEscapePressed() {
        if (agentEditorPane != null && agentEditorPane.isShowing()) {
            agentEditorPane.close();
            return true;
        }
        if (agentInteractions != null && agentInteractions.isMovingAnAgent()) {
            agentInteractions.cancelMoving();
            return true;
        }
        return false;
    }

    /**
     * K kills the selected agent, or the agents selected together, like in the game.
     *
     * @return Whether K was used
     */
    boolean onKillPressed() {
        Environment shownWorld = world;
        if (shownWorld == null || !worldStarted || (agentEditorPane != null && agentEditorPane.isShowing())) return false;
        Agent selectedAgent = shownWorld.getSelectedAgent();
        if (selectedAgent != null && selectedAgent.isAlive()) {
            shownWorld.killAgent(selectedAgent);
            return true;
        }
        if (agentInteractions != null && agentInteractions.hasGroupSelection()) {
            agentInteractions.killGroupSelection();
            return true;
        }
        return false;
    }

    /**
     * Pauses or resumes the world, unless the agent editor is open, since it has boxes to type in.
     *
     * @return Whether Space was used
     */
    boolean onSpacePressed() {
        if (agentEditorPane != null && agentEditorPane.isShowing()) return false;
        togglePause();
        return true;
    }


    /*
     * Changing it while it runs:
     */

    /**
     * Holds the running world's difficulty at {@code energyLossFactor}.
     */
    void setEnergyLossFactor(double energyLossFactor) {
        Environment shownWorld = world;
        if (shownWorld == null || !worldStarted) return;
        shownWorld.runOnSimulationThread(() -> WorldPlan.applyDifficulty(shownWorld.getDifficulty(), energyLossFactor));
    }

    void setExactCopies(boolean exactCopies) {
        Environment shownWorld = world;
        if (shownWorld == null || !worldStarted) return;
        shownWorld.setGloballyFrozenTraits(exactCopies ? WorldPlan.freezeEverything(shownWorld.getFoodTypeCount()) : FrozenTraits.NONE);
    }

    private void togglePause() {
        Environment shownWorld = world;
        if (shownWorld == null || !worldStarted) return;
        if (shownWorld.isSimulationRunning()) {
            shownWorld.pauseSimulation();
        } else {
            shownWorld.startSimulation();
        }
        updateControls();
    }

    private void applySpeed() {
        if (world != null) world.setMaxSimUpdateRate(SPEED_RATES.get(speedChoice));
    }

    /**
     * Fits the whole world in the view.
     */
    private void fitView() {
        if (world != null) world.fitWorldInView();
    }


    /*
     * Showing how it is going:
     */

    private void updateControls() {
        boolean running = world != null && world.isSimulationRunning();
        pauseButton.setText(running ? "Pause" : "Resume");
        pauseButton.setDisable(!worldStarted);
    }

    /**
     * Shows how long the world has run, and the numbers of agents and plants. Called every frame the world draws.
     */
    private void showStatus() {
        Environment shownWorld = world;
        if (shownWorld == null || !worldStarted) {
            statusLabel.setText("");
            return;
        }
        String descriptionText = (worldDescription != null) ? worldDescription + "   ·   " : "";
        statusLabel.setText(descriptionText + AppSettings.getUnitSystem().formatDuration(shownWorld.getCurrentTick()) + "   ·   "
                + UnitSystem.formatWholeNumber(shownWorld.getNumAgents()) + " agents   ·   "
                + UnitSystem.formatWholeNumber(shownWorld.getFoodCount()) + " plants");
    }
}
