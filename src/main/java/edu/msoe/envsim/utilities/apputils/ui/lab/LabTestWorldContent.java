package edu.msoe.envsim.utilities.apputils.ui.lab;

import edu.msoe.envsim.utilities.apputils.training.WorldPlan;
import edu.msoe.envsim.utilities.apputils.ui.common.UiControls;
import edu.msoe.envsim.utilities.apputils.ui.menu.MainMenuPane;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;

import java.util.function.Supplier;

/**
 * The Lab's test world: a small world of its own, beside the game, for trying out agents, foods and terrains. It has
 * a view of its own in the Lab, opened from the Lab's Test World button, instead of being one of the editors' tabs.
 * <p>
 * On the left the player sets the world up (see {@link LabWorldSetup}): the terrain, how much food there is to start
 * with, which agents go in, how many and how each acts, and how hard the world is. The difficulty is held where it is
 * put, instead of annealing like a game's does. On the right the world runs (see {@link LabWorldView}).
 * </p>
 * <p>
 * There is only ever one test world. It is made the first time it is shown, and pauses whenever it is left.
 * </p>
 */
final class LabTestWorldContent extends HBox {
    private final LabWorldSetup setup;
    private final LabWorldView worldView;
    private final Button startButton;
    private boolean shownBefore = false;

    /**
     * @param designedAgentSupplier Gives the agent being designed on the Agents page, or {@code null} if there isn't one
     */
    LabTestWorldContent(@NotNull Supplier<LabAgentsContent.DesignedAgent> designedAgentSupplier) {
        super(18);

        worldView = new LabWorldView("Set up the test world on the left, then press Start.", 0,
                "Space pauses. Click an agent to inspect it, Shift-drag to select several, and press K to kill them. Scroll to zoom, and drag to move around.");
        HBox.setHgrow(worldView, Priority.ALWAYS);

        setup = new LabWorldSetup(designedAgentSupplier, "AGENTS",
                "Your design goes in as it is when the world starts. Food preferences are matched to the world's foods by name.",
                "No agents yet. A world with only food in it is fine too.", 1, true, this::applyLiveSettings);
        setup.setPadding(new Insets(0, 8, 0, 0));
        ScrollPane setupScrollPane = new ScrollPane(setup);
        setupScrollPane.getStyleClass().add("transparent-scroll-pane");
        setupScrollPane.setFitToWidth(true);
        setupScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(setupScrollPane, Priority.ALWAYS);

        startButton = UiControls.createPrimaryButton("Start", this::startTestWorld);
        startButton.setMaxWidth(Double.MAX_VALUE);

        VBox setupColumn = new VBox(12, setupScrollPane, startButton);
        setupColumn.getStyleClass().add("settings-sidebar");
        setupColumn.setMinWidth(LabWorldSetup.SETUP_COLUMN_WIDTH);
        setupColumn.setPrefWidth(LabWorldSetup.SETUP_COLUMN_WIDTH);
        setupColumn.setMaxWidth(LabWorldSetup.SETUP_COLUMN_WIDTH);

        getChildren().addAll(setupColumn, worldView);
        VBox.setVgrow(this, Priority.ALWAYS);
    }

    /**
     * Called when the test world is shown. The first time, the agent being designed and some random agents are put in to start with.
     */
    void onShown() {
        if (shownBefore) return;
        shownBefore = true;
        setup.includeDesignedAgent();
        setup.addRandomGroup();
    }

    /**
     * Makes sure the agent being designed is one of the groups that go into the test world, for trying it out.
     */
    void includeDesignedAgent() {
        setup.includeDesignedAgent();
    }

    /**
     * Called when the test world is left or the Lab is closed. The test world stops, so it doesn't use the computer in the background.
     */
    void onHidden() {
        worldView.onHidden();
    }

    /**
     * @return Whether Escape was used for something in the test world
     */
    boolean onEscapePressed() {
        return worldView.onEscapePressed();
    }

    /**
     * @return Whether Space was used
     */
    boolean onSpacePressed() {
        return worldView.onSpacePressed();
    }

    /**
     * @return Whether K was used
     */
    boolean onKillPressed() {
        return worldView.onKillPressed();
    }

    private void startTestWorld() {
        WorldPlan plan = setup.buildPlan();
        if (plan == null) return;
        try {
            worldView.start(plan);
        } catch (RuntimeException exception) {
            setup.showSetupProblem("Could not start the test world: " + MainMenuPane.describeError(exception));
            return;
        }
        startButton.setText("Restart");
    }

    /**
     * The difficulty and the exact copies box take effect in a running world straight away.
     */
    private void applyLiveSettings() {
        worldView.setEnergyLossFactor(setup.getChosenEnergyLossFactor());
        worldView.setExactCopies(setup.isExactCopiesChosen());
    }
}
