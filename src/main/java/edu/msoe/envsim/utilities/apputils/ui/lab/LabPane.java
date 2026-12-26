package edu.msoe.envsim.utilities.apputils.ui.lab;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.utilities.apputils.AgentInteractions;
import edu.msoe.envsim.utilities.apputils.ui.common.UiControls;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The Lab: where agents, foods and terrains are made and changed, all in one place. It covers the whole window, and
 * opens from the main menu, from the in-game menu, and from the agent library. The game is paused while it is open.
 * <p>
 * The editors are on tabs: Agents (see {@link LabAgentsContent}), Food Types (see {@link FoodTypesContent}), Terrain Types
 * (see {@link TerrainTypesContent}), and Terrains (see {@link LabTerrainsContent}), which opens the terrain editor on top.
 * The test world (see {@link LabTestWorldContent}), a small world of its own for trying them all out, and training
 * (see {@link LabTrainingContent}), where an agent's brain is evolved, aren't editors, so they have views of their own
 * instead of tabs, opened from the Test World and Training buttons in the header.
 * </p>
 */
public class LabPane extends StackPane {
    /**
     * What the Lab asks the rest of the app to do.
     */
    public interface Actions {
        /** Opens the terrain editor on top of the Lab, on {@code terrainFile}, or on its New Terrain page if that is {@code null} */
        void openTerrainEditor(@Nullable File terrainFile);

        /** Called after an agent is saved to or deleted from the agent library */
        void onAgentLibraryChanged();
    }

    private static final double LARGEST_PAGE_WIDTH = 1800;
    private static final double LARGEST_PAGE_HEIGHT = 1250;
    private static final double SHARE_OF_WINDOW = 0.94;

    private record LabPage(@NotNull String title, @NotNull Node content, @NotNull Runnable onShown) {
    }

    /** What the Lab is showing: the editors' tabs, or one of the views of their own */
    private enum LabView {
        EDITORS,
        TEST_WORLD,
        TRAINING
    }

    private final StackPane gamePane;
    private final Environment environment;

    private final LabAgentsContent agentsContent;
    private final FoodTypesContent foodTypesContent = new FoodTypesContent();
    private final TerrainTypesContent terrainTypesContent = new TerrainTypesContent();
    private final LabTerrainsContent terrainsContent;
    private final LabTestWorldContent testWorldContent;
    private final LabTrainingContent trainingContent;

    private final List<LabPage> pages = new ArrayList<>();
    private final List<Button> tabButtons = new ArrayList<>();
    private final StackPane pageHolder = new StackPane();
    private final Label titleLabel = new Label("The Lab");
    private final Label subtitleLabel = new Label();
    private final HBox tabBar = new HBox(4);
    private final Button testWorldButton;
    private final Button trainingButton;
    private final Button backToEditorsButton;
    private final Button closeButton;
    /** What the subtitle says over the editors, which depends on whether a game is going */
    private String editorsSubtitle = "";
    private LabView shownView = LabView.EDITORS;
    private @Nullable LabPage shownPage = null;

    private boolean simulationWasRunning = false;

    public LabPane(@NotNull StackPane gamePane, @NotNull Environment environment, @NotNull AgentInteractions agentInteractions,
                   @NotNull Actions actions) {
        this.gamePane = gamePane;
        this.environment = environment;

        // Opaque, like the main menu, since the Lab is a place of its own rather than something over the world
        setStyle("-fx-background-color: #151515;");
        setAlignment(Pos.CENTER);
        setMaxWidth(Double.MAX_VALUE);
        setMaxHeight(Double.MAX_VALUE);

        agentsContent = new LabAgentsContent(environment, agentInteractions, actions::onAgentLibraryChanged, this::tryDesignInTestWorld,
                this::trainDesign);
        terrainsContent = new LabTerrainsContent(actions::openTerrainEditor);
        testWorldContent = new LabTestWorldContent(agentsContent::getDesignedAgent);
        trainingContent = new LabTrainingContent(agentsContent::getDesignedAgent, agentsContent::useTrainedBrain,
                actions::onAgentLibraryChanged);

        // ---- Header ----
        titleLabel.getStyleClass().add("title-label");
        titleLabel.setStyle("-fx-font-size: 24px;");
        subtitleLabel.getStyleClass().add("caption-label");
        subtitleLabel.setStyle("-fx-font-weight: normal;");
        VBox titleBox = new VBox(2, titleLabel, subtitleLabel);

        // These stand apart from the tabs, since the test world and training are places to try things out, not more editors
        testWorldButton = UiControls.createPrimaryButton("▶  Test World", () -> showView(LabView.TEST_WORLD));
        trainingButton = UiControls.createPrimaryButton("Training", () -> showView(LabView.TRAINING));
        backToEditorsButton = UiControls.createMediumButton("Back to Editors", this::showEditors);
        closeButton = UiControls.createMediumButton("Close", this::close);
        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        HBox headerRow = new HBox(12, titleBox, headerSpacer, testWorldButton, trainingButton, backToEditorsButton, closeButton);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        // ---- Tabs ----
        addPage("Agents", agentsContent, agentsContent::onShown);
        addPage("Food Types", foodTypesContent, foodTypesContent::refresh);
        addPage("Terrain Types", terrainTypesContent, terrainTypesContent::refresh);
        addPage("Terrains", terrainsContent, () -> terrainsContent.refresh(null));
        tabBar.getStyleClass().add("lab-tab-bar");
        tabBar.getChildren().addAll(tabButtons);

        VBox.setVgrow(pageHolder, Priority.ALWAYS);
        VBox page = new VBox(14, headerRow, tabBar, pageHolder);
        page.setPadding(new Insets(22, 25, 22, 25));
        page.getStyleClass().add("panel");
        page.setStyle("-fx-background-color: rgba(25, 25, 25, 0.95);");
        page.prefWidthProperty().bind(widthProperty().multiply(SHARE_OF_WINDOW));
        page.prefHeightProperty().bind(heightProperty().multiply(SHARE_OF_WINDOW));
        page.setMaxWidth(LARGEST_PAGE_WIDTH);
        page.setMaxHeight(LARGEST_PAGE_HEIGHT);
        getChildren().add(page);

        // Clicks shouldn't fall through to the world
        setOnMousePressed(event -> event.consume());
    }

    private void addPage(@NotNull String title, @NotNull Node content, @NotNull Runnable onShown) {
        LabPage labPage = new LabPage(title, content, onShown);
        pages.add(labPage);
        Button tabButton = new Button(title);
        tabButton.getStyleClass().setAll("button", "lab-tab");
        tabButton.setFocusTraversable(false);
        tabButton.setOnAction(_ -> showPage(labPage));
        tabButtons.add(tabButton);
    }

    private void showPage(@NotNull LabPage labPage) {
        if (labPage == shownPage) return;
        shownPage = labPage;
        pageHolder.getChildren().setAll(labPage.content());
        for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
            tabButtons.get(pageIndex).getStyleClass().remove("lab-tab-selected");
            if (pages.get(pageIndex) == labPage) tabButtons.get(pageIndex).getStyleClass().add("lab-tab-selected");
        }
        labPage.onShown().run();
    }


    /*
     * Opening and closing:
     */

    /**
     * Opens the Lab on the page it was last on. Pauses the simulation until it is closed.
     *
     * @param gameInProgress Whether a game is going, which agents can then be spawned into
     */
    public void open(boolean gameInProgress) {
        if (isShowing()) return;

        simulationWasRunning = environment.isSimulationRunning();
        if (simulationWasRunning) environment.pauseSimulation();

        editorsSubtitle = gameInProgress
                ? "Design agents, foods and terrains. The game is paused while you're here."
                : "Design agents, foods and terrains for your games.";
        closeButton.setText(gameInProgress ? "Back to Game" : "Back to Menu");
        agentsContent.open(gameInProgress);
        gamePane.getChildren().add(this);

        LabPage pageToShow = (shownPage != null) ? shownPage : pages.getFirst();
        shownPage = null;
        showEditors();
        showPage(pageToShow);
        // Otherwise the first box on the page takes the focus, and looks selected
        requestFocus();
    }

    /**
     * Opens the Lab on its Agents page, with a brand-new agent, after asking about the one being designed if it has unsaved changes.
     */
    public void openForNewAgent(boolean gameInProgress) {
        shownPage = pages.getFirst();
        open(gameInProgress);
        agentsContent.startNewAgentAfterAsking();
    }

    /**
     * Opens the Lab on its Agents page, with the agent saved in {@code agentFile}, after asking about the one being
     * designed if it has unsaved changes.
     */
    public void openForAgentFile(@NotNull File agentFile, boolean gameInProgress) {
        shownPage = pages.getFirst();
        open(gameInProgress);
        agentsContent.openAgentFileAfterAsking(agentFile);
    }

    /**
     * Closes the Lab. The agent being designed stays as it is for the next visit, saved or not.
     */
    public void close() {
        if (!isShowing()) return;
        testWorldContent.onHidden();
        trainingContent.onLabClosed();
        gamePane.getChildren().remove(this);
        if (simulationWasRunning) environment.startSimulation();
        simulationWasRunning = false;
    }

    public boolean isShowing() {
        return getParent() != null;
    }

    /**
     * In the test world or training, Escape first closes whatever is open in its world, then goes back to the editors.
     * Otherwise it closes the colors of the food or terrain being edited if they are open, or else the Lab.
     */
    public void onEscapePressed() {
        boolean usedInView = switch (shownView) {
            case EDITORS -> foodTypesContent.onEscapePressed() || terrainTypesContent.onEscapePressed();
            case TEST_WORLD -> testWorldContent.onEscapePressed();
            case TRAINING -> trainingContent.onEscapePressed();
        };
        if (usedInView) return;
        if (shownView == LabView.EDITORS) {
            close();
        } else {
            showEditors();
        }
    }

    /**
     * K kills the agents selected in the test world, or in the world the best brain is watched in, like in the game.
     *
     * @return Whether K was used
     */
    public boolean onKillPressed() {
        return switch (shownView) {
            case EDITORS -> false;
            case TEST_WORLD -> testWorldContent.onKillPressed();
            case TRAINING -> trainingContent.onKillPressed();
        };
    }

    /**
     * Space pauses and resumes the test world, or the world the best brain is watched in.
     *
     * @return Whether Space was used
     */
    public boolean onSpacePressed() {
        return switch (shownView) {
            case EDITORS -> false;
            case TEST_WORLD -> testWorldContent.onSpacePressed();
            case TRAINING -> trainingContent.onSpacePressed();
        };
    }


    /*
     * The test world and training:
     */

    private void showView(@NotNull LabView view) {
        if (view == LabView.EDITORS) {
            showEditors();
            return;
        }
        if (view == shownView) return;
        hideShownView();
        shownView = view;
        if (view == LabView.TEST_WORLD) {
            titleLabel.setText("Test World");
            subtitleLabel.setText("A small world of its own for trying out your agents, foods and terrains. It doesn't touch your game.");
            pageHolder.getChildren().setAll(testWorldContent);
            testWorldContent.onShown();
        } else {
            titleLabel.setText("Training");
            subtitleLabel.setText("Evolve an agent's brain for a goal, in an arena of your choosing. It keeps going while you visit the other pages.");
            pageHolder.getChildren().setAll(trainingContent);
            trainingContent.onShown();
        }
        showHeaderButtons();
    }

    /**
     * Pauses the world of the view that is being left, so it doesn't run in the background. Training itself carries on.
     */
    private void hideShownView() {
        switch (shownView) {
            case EDITORS -> { }
            case TEST_WORLD -> testWorldContent.onHidden();
            case TRAINING -> trainingContent.onHidden();
        }
    }

    /**
     * Goes back to the editors' tabs, on the one that was last shown.
     */
    private void showEditors() {
        boolean wasShowingAnotherView = shownView != LabView.EDITORS;
        hideShownView();
        shownView = LabView.EDITORS;
        titleLabel.setText("The Lab");
        subtitleLabel.setText(editorsSubtitle);
        showHeaderButtons();
        if (wasShowingAnotherView && shownPage != null) {
            pageHolder.getChildren().setAll(shownPage.content());
            shownPage.onShown().run();
        }
    }

    /**
     * Shows the buttons for the views that aren't being shown, and the tabs only over the editors.
     */
    private void showHeaderButtons() {
        boolean showingEditors = shownView == LabView.EDITORS;
        setShown(testWorldButton, shownView != LabView.TEST_WORLD);
        setShown(trainingButton, shownView != LabView.TRAINING);
        setShown(backToEditorsButton, !showingEditors);
        setShown(tabBar, showingEditors);
    }

    private static void setShown(@NotNull Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    /**
     * Opens the test world with the agent being designed in it.
     */
    private void tryDesignInTestWorld() {
        showView(LabView.TEST_WORLD);
        testWorldContent.includeDesignedAgent();
    }

    /**
     * Opens training, with the agent being designed as the one to train.
     */
    private void trainDesign() {
        showView(LabView.TRAINING);
        trainingContent.useDesignAsTrainee();
    }

    /**
     * Shows a terrain that was just saved in the terrain editor on the Terrains page.
     */
    public void onTerrainEditorClosed(@Nullable File savedTerrainFile) {
        if (isShowing()) terrainsContent.refresh(savedTerrainFile);
    }
}
