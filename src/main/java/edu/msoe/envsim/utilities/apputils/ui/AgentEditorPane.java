package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.utilities.apputils.AgentInteractions;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A screen for changing an agent's stats and food preferences (see {@link AgentDesignForm}). New agents are made in the
 * Lab instead (see {@link LabPane}).
 * <p>
 * Editing an agent replaces it with an edited copy, since an agent's traits decide things (like its species) that are
 * worked out once, when it is made. The copy keeps the agent's brain, place, heading, age, freezes and share of its health.
 * The simulation is paused while an agent is being edited, so it doesn't change underneath the editor.
 * </p>
 */
public class AgentEditorPane extends StackPane {
    private static final double DIALOG_WIDTH = 940;
    private static final double LARGEST_SHARE_OF_WINDOW_HEIGHT = 0.9;

    private final StackPane gamePane;
    private final Environment environment;
    private final AgentInteractions agentInteractions;

    private final Label titleLabel = new Label();
    private final Label subtitleLabel = new Label();
    private final HBox buttonRow = new HBox(10);
    private final AgentDesignForm designForm = new AgentDesignForm(false);

    /** The agent's data when the editor was opened */
    private AgentData originalData;
    /** The share of its full size the agent's health is at */
    private double healthShare = 1;
    /** The agent being edited */
    private @Nullable Agent agentBeingEdited = null;
    private boolean simulationWasRunning = false;

    public AgentEditorPane(@NotNull StackPane gamePane, @NotNull Environment environment, @NotNull AgentInteractions agentInteractions) {
        this.gamePane = gamePane;
        this.environment = environment;
        this.agentInteractions = agentInteractions;

        getStyleClass().add("dialog-backdrop");
        setAlignment(Pos.CENTER);
        setMaxWidth(Double.MAX_VALUE);
        setMaxHeight(Double.MAX_VALUE);

        ScrollPane cardsScrollPane = new ScrollPane(designForm);
        cardsScrollPane.getStyleClass().add("transparent-scroll-pane");
        cardsScrollPane.setFitToWidth(true);
        cardsScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(cardsScrollPane, Priority.ALWAYS);
        // Tall enough to show both cards whole, unless the window is too short, in which case the dialog shrinks and they scroll
        cardsScrollPane.prefViewportHeightProperty().bind(designForm.heightProperty());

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
        // While paused this runs straight away, and reads the agent while the simulation can't be changing it
        environment.callOnSimulationThread(() -> new AgentDataAndHealth(agent.getAgentData(), agent.getRadius() / agent.getAgentData().size()))
                .thenAccept(agentDataAndHealth -> {
                    healthShare = agentDataAndHealth.healthShare();
                    originalData = agentDataAndHealth.agentData();
                    titleLabel.setText("Edit Agent");
                    subtitleLabel.setText("Applying replaces this agent with an edited copy. The copy keeps its brain, place, heading, age and share of its health.");
                    buttonRow.getChildren().setAll(
                            createButton("Cancel", this::close),
                            createButton("Reset", () -> designForm.showAgent(originalData, healthShare, FrozenTraits.NONE, environment.getFoodTypes())),
                            createPrimaryButton("Apply", this::applyEdits));
                    designForm.showAgent(originalData, healthShare, FrozenTraits.NONE, environment.getFoodTypes());
                    gamePane.getChildren().add(this);
                });
    }

    public void close() {
        gamePane.getChildren().remove(this);
        agentBeingEdited = null;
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
        AgentData editedData = designForm.buildAgentData(originalData);
        agentInteractions.replaceWithEditedCopy(agent, editedData).whenComplete((editedAgent, error) -> {
            if (error != null) {
                Popups.showError("Edit Failed", "Could not apply the changes to the agent.", MainMenuPane.describeError(error));
            } else if (cameraWasFollowingAgent) {
                environment.goToAgent(editedAgent);
            }
        });
        close();
    }


    /*
     * Building blocks:
     */

    static @NotNull Button createButton(@NotNull String text, @NotNull Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("sim-button");
        button.setFocusTraversable(false);
        button.setStyle("-fx-font-size: 13px; -fx-padding: 8 20;");
        button.setOnAction(_ -> action.run());
        return button;
    }

    static @NotNull Button createPrimaryButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createButton(text, action);
        button.getStyleClass().remove("sim-button");
        button.getStyleClass().add("selected-button");
        return button;
    }

    private record AgentDataAndHealth(@NotNull AgentData agentData, double healthShare) {
    }
}
