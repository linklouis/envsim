package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.utilities.apputils.AgentInteractions;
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
 * Pages: Agents (see {@link LabAgentsContent}), Food Types (see {@link FoodTypesContent}), Terrain Types (see
 * {@link TerrainTypesContent}), Terrains (see {@link LabTerrainsContent}), which opens the terrain editor on top, and
 * Test World (see {@link LabTestWorldContent}), a small world of its own for trying them all out.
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

    private final StackPane gamePane;
    private final Environment environment;

    private final LabAgentsContent agentsContent;
    private final FoodTypesContent foodTypesContent = new FoodTypesContent();
    private final TerrainTypesContent terrainTypesContent = new TerrainTypesContent();
    private final LabTerrainsContent terrainsContent;
    private final LabTestWorldContent testWorldContent;

    private final List<LabPage> pages = new ArrayList<>();
    private final List<Button> tabButtons = new ArrayList<>();
    private final StackPane pageHolder = new StackPane();
    private final Label subtitleLabel = new Label();
    private final Button closeButton;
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

        agentsContent = new LabAgentsContent(environment, agentInteractions, actions::onAgentLibraryChanged);
        terrainsContent = new LabTerrainsContent(actions::openTerrainEditor);
        testWorldContent = new LabTestWorldContent(agentsContent::getDesignedAgent);

        // ---- Header ----
        Label titleLabel = new Label("The Lab");
        titleLabel.getStyleClass().add("title-label");
        titleLabel.setStyle("-fx-font-size: 24px;");
        subtitleLabel.getStyleClass().add("caption-label");
        subtitleLabel.setStyle("-fx-font-weight: normal;");
        VBox titleBox = new VBox(2, titleLabel, subtitleLabel);

        closeButton = AgentEditorPane.createButton("Close", this::close);
        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        HBox headerRow = new HBox(12, titleBox, headerSpacer, closeButton);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        // ---- Tabs ----
        addPage("Agents", agentsContent, agentsContent::onShown);
        addPage("Food Types", foodTypesContent, foodTypesContent::refresh);
        addPage("Terrain Types", terrainTypesContent, terrainTypesContent::refresh);
        addPage("Terrains", terrainsContent, () -> terrainsContent.refresh(null));
        addPage("Test World", testWorldContent, testWorldContent::onShown);
        HBox tabBar = new HBox(4);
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
        // The test world stops when its page is left, so it doesn't run in the background
        if (shownPage != null && shownPage.content() == testWorldContent) testWorldContent.onHidden();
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

        subtitleLabel.setText(gameInProgress
                ? "Design agents, foods and terrains. The game is paused while you're here."
                : "Design agents, foods and terrains for your games.");
        closeButton.setText(gameInProgress ? "Back to Game" : "Back to Menu");
        agentsContent.open(gameInProgress);
        gamePane.getChildren().add(this);

        LabPage pageToShow = (shownPage != null) ? shownPage : pages.getFirst();
        shownPage = null;
        showPage(pageToShow);
        // Otherwise the first box on the page takes the focus, and looks selected
        requestFocus();
    }

    /**
     * Opens the Lab on its Agents page, with a brand-new agent.
     */
    public void openForNewAgent(boolean gameInProgress) {
        shownPage = pages.getFirst();
        open(gameInProgress);
    }

    /**
     * Opens the Lab on its Agents page, with the agent saved in {@code agentFile}.
     */
    public void openForAgentFile(@NotNull File agentFile, boolean gameInProgress) {
        openForNewAgent(gameInProgress);
        agentsContent.openAgentFile(agentFile);
    }

    /**
     * Closes the Lab, after asking about an agent with unsaved changes.
     */
    public void close() {
        if (!isShowing() || !agentsContent.askToLeaveUnsavedChanges()) return;
        testWorldContent.onHidden();
        gamePane.getChildren().remove(this);
        if (simulationWasRunning) environment.startSimulation();
        simulationWasRunning = false;
    }

    public boolean isShowing() {
        return getParent() != null;
    }

    public void onEscapePressed() {
        close();
    }

    /**
     * Shows a terrain that was just saved in the terrain editor on the Terrains page.
     */
    public void onTerrainEditorClosed(@Nullable File savedTerrainFile) {
        if (isShowing()) terrainsContent.refresh(savedTerrainFile);
    }
}
