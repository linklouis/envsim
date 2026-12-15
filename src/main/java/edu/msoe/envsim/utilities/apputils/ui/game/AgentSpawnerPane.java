package edu.msoe.envsim.utilities.apputils.ui.game;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.ui.common.Popups;
import edu.msoe.envsim.utilities.apputils.ui.common.UiControls;
import edu.msoe.envsim.utilities.apputils.ui.inspector.FoodRadarChart;
import edu.msoe.envsim.utilities.apputils.ui.lab.LabPane;
import edu.msoe.envsim.utilities.apputils.ui.menu.MainMenuPane;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.apputils.AgentInteractions;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.simutils.SpeciesColorMapper;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.markAsDanger;

/**
 * The agent library: every agent saved in the {@code agents} folder, with its details and the controls to
 * spawn it into the world or delete it.
 * <p>
 * Clicking a card shows that agent's attributes and food preferences before anything is spawned.
 * Cards can also be dragged straight onto the world to spawn the agent exactly where it is dropped.
 * </p>
 * <p>
 * New agents are made from scratch in the Lab (see {@link LabPane}), through the New Agent button, and a saved agent can be
 * opened there to change it.
 * </p>
 */
public class AgentSpawnerPane extends VBox {
    public static final double PANEL_WIDTH = 400;

    public static final File AGENT_DIRECTORY = new File("agents");
    public static final String AGENT_EXTENSION = ".agent";

    /** How many agents the Spawn 10 buttons spawn */
    private static final int SPAWN_GROUP_SIZE = 10;

    private static final int THUMBNAIL_WIDTH = 80;
    private static final int THUMBNAIL_HEIGHT = 48;
    private static final double THUMBNAIL_MAX_RADIUS = 20;
    private static final double THUMBNAIL_SIZE_SCALE = 0.6;

    private static final String CARD_SHAPE = "-fx-background-radius: 6; -fx-border-radius: 6; -fx-padding: 6 8; -fx-cursor: hand;";
    private static final String CARD_COLORS_NORMAL = "-fx-background-color: rgba(45, 45, 45, 0.9); -fx-border-color: #555;";
    private static final String CARD_COLORS_SELECTED = "-fx-background-color: rgba(60, 100, 140, 0.9); -fx-border-color: #88c0d0; -fx-border-width: 2;";
    private static final String CARD_COLORS_UNREADABLE = "-fx-background-color: rgba(90, 45, 45, 0.9); -fx-border-color: #a55;";

    /**
     * @param data    {@code null} if the file couldn't be read
     * @param problem {@code null} if the file could be read, otherwise why it couldn't
     */
    private record SavedAgent(File file, String name, @Nullable AgentData data, @Nullable String problem,
                              HBox card, Label detailLabel) {
    }

    /**
     * What reading one agent file found, before any of the UI for it is built.
     *
     * @param speciesColor {@code null} if the agent couldn't be read
     */
    public record LoadedAgentFile(File file, String name, @Nullable AgentData data, @Nullable String problem,
                                   @Nullable Color speciesColor) {
    }

    private final Environment environment;
    private final AgentInteractions agentInteractions;
    private final List<SavedAgent> savedAgents = new ArrayList<>();
    /** Goes up with every refresh, so one that finishes after a newer one has started can tell, and is dropped. */
    private int latestRefreshNumber = 0;
    private final VBox cardsBox = new VBox(8);
    private final Label countLabel = new Label();

    private final VBox detailsBox = new VBox(8);
    private final Label detailsNameLabel = new Label();
    private final GridPane statsGrid = new GridPane();
    private final FoodRadarChart foodRadarChart = new FoodRadarChart(200, 130);
    private final Button spawnInViewButton;
    private final Button spawnRandomlyButton;
    private final Button spawnGroupInViewButton;
    private final Button spawnGroupRandomlyButton;

    private @Nullable File selectedFile = null;
    /** The food types the shown agents were read for, which their preferences are in the order of */
    private List<Food.FoodType> foodTypesOfShownAgents = Food.BUILT_IN_FOOD_TYPES;

    /**
     * @param onNewAgent  Called when the New Agent button is pressed, to make one in the Lab
     * @param onOpenInLab Called with an agent's file when its Open in Lab button is pressed
     */
    public AgentSpawnerPane(@NotNull Environment environment, @NotNull AgentInteractions agentInteractions,
                            @NotNull Runnable onNewAgent, @NotNull Consumer<File> onOpenInLab) {
        this.environment = environment;
        this.agentInteractions = agentInteractions;

        getStyleClass().add("panel");
        setSpacing(10);
        setPadding(new Insets(12));
        setPrefWidth(PANEL_WIDTH);
        setMinWidth(PANEL_WIDTH);
        setMaxWidth(PANEL_WIDTH);

        Label titleLabel = new Label("Agent Library");
        titleLabel.getStyleClass().add("title-label");

        countLabel.getStyleClass().add("telemetry-category-label");
        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button newAgentButton = createCompactButton("New Agent...", onNewAgent);
        HBox headerRow = new HBox(10, titleLabel, spacer, countLabel, newAgentButton);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        Label hintLabel = new Label("Click an agent for details. Drag one onto the world to spawn it there.");
        hintLabel.getStyleClass().add("caption-label");
        hintLabel.setStyle("-fx-font-size: 10px;");
        hintLabel.setWrapText(true);

        ScrollPane cardsScrollPane = new ScrollPane(cardsBox);
        cardsScrollPane.getStyleClass().add("transparent-scroll-pane");
        cardsScrollPane.setFitToWidth(true);
        cardsScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        cardsScrollPane.setPrefHeight(190);
        VBox.setVgrow(cardsScrollPane, Priority.ALWAYS);

        // ---- Details of the selected agent ----
        detailsNameLabel.getStyleClass().add("title-label");
        detailsNameLabel.setWrapText(true);
        detailsNameLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(detailsNameLabel, Priority.ALWAYS);
        Button openInLabButton = createCompactButton("Open in Lab", () -> {
            SavedAgent selected = findSelected();
            if (selected != null && selected.data() != null) onOpenInLab.accept(selected.file());
        });
        Button closeDetailsButton = createCompactButton("Close", this::closeDetails);
        HBox detailsHeaderRow = new HBox(10, detailsNameLabel, openInLabButton, closeDetailsButton);
        detailsHeaderRow.setAlignment(Pos.CENTER_LEFT);

        statsGrid.setHgap(10);
        statsGrid.setVgap(3);

        spawnInViewButton = createCompactButton("Spawn in View", this::spawnInView);
        spawnRandomlyButton = createCompactButton("Spawn Randomly", this::spawnRandomly);
        Button deleteButton = createCompactButton("Delete", this::deleteSelected);
        markAsDanger(deleteButton);

        spawnGroupInViewButton = createCompactButton("Spawn " + SPAWN_GROUP_SIZE + " in View", this::spawnGroupInView);
        spawnGroupRandomlyButton = createCompactButton("Spawn " + SPAWN_GROUP_SIZE + " Randomly", this::spawnGroupRandomly);

        HBox buttonRow = new HBox(8, spawnInViewButton, spawnRandomlyButton, deleteButton);
        buttonRow.setAlignment(Pos.CENTER);
        HBox groupButtonRow = new HBox(8, spawnGroupInViewButton, spawnGroupRandomlyButton);
        groupButtonRow.setAlignment(Pos.CENTER);
        for (Button button : new Button[]{spawnInViewButton, spawnRandomlyButton, deleteButton, spawnGroupInViewButton, spawnGroupRandomlyButton}) {
            HBox.setHgrow(button, Priority.ALWAYS);
            button.setMaxWidth(Double.MAX_VALUE);
        }

        detailsBox.getChildren().addAll(detailsHeaderRow, statsGrid, foodRadarChart, buttonRow, groupButtonRow);
        detailsBox.setAlignment(Pos.TOP_CENTER);
        detailsBox.setStyle("-fx-background-color: rgba(40, 40, 40, 0.6); -fx-background-radius: 6; -fx-border-color: #444; -fx-border-radius: 6; -fx-padding: 10;");
        detailsBox.setFillWidth(true);
        statsGrid.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(headerRow, hintLabel, cardsScrollPane, detailsBox);
        showDetailsFor(null);

        // Lengths and speeds in the cards and the details follow the app-wide unit setting
        AppSettings.unitSystemProperty().addListener((_, _, _) -> {
            for (SavedAgent savedAgent : savedAgents) {
                savedAgent.detailLabel().setText(describeCard(savedAgent.data(), savedAgent.problem()));
            }
            renderDetails();
        });
    }

    /**
     * Rereads the agents folder. Call this whenever the library is shown.
     * <p>
     * Reading the files and working out each agent's species color are the slow parts, so they happen on a
     * background thread, and the cards appear once they're done. That keeps opening the library from freezing the game.
     * </p>
     */
    public void refresh() {
        int refreshNumber = ++latestRefreshNumber;
        cardsBox.getChildren().clear();
        savedAgents.clear();
        Label loadingLabel = new Label("Loading saved agents...");
        loadingLabel.getStyleClass().add("caption-label");
        cardsBox.getChildren().add(loadingLabel);
        showDetailsFor(null);

        // The agents are matched up with the game's foods, since that's where they get spawned
        List<Food.FoodType> gameFoodTypes = environment.getFoodTypes();
        CompletableFuture.supplyAsync(() -> loadAgentFiles(gameFoodTypes))
                .whenCompleteAsync((loadedAgentFiles, error) -> {
                    // A newer refresh started while this one was loading, so its results are the ones to show
                    if (refreshNumber != latestRefreshNumber) return;
                    foodTypesOfShownAgents = gameFoodTypes;
                    showLoadedAgents((error == null) ? loadedAgentFiles : List.of(), error);
                }, Platform::runLater);
    }

    private void showLoadedAgents(@NotNull List<LoadedAgentFile> loadedAgentFiles, @Nullable Throwable error) {
        cardsBox.getChildren().clear();
        savedAgents.clear();

        if (loadedAgentFiles.isEmpty()) {
            String message = (error != null)
                    ? "Could not read the agents folder: " + MainMenuPane.describeError(error)
                    : "No saved agents yet. Select an agent in the world and press Save Agent.";
            Label emptyLabel = new Label(message);
            emptyLabel.getStyleClass().add("caption-label");
            emptyLabel.setWrapText(true);
            cardsBox.getChildren().add(emptyLabel);
            countLabel.setText("0 saved");
            selectedFile = null;
            showDetailsFor(null);
            return;
        }

        boolean selectedStillExists = false;
        for (LoadedAgentFile loadedAgentFile : loadedAgentFiles) {
            SavedAgent savedAgent = buildSavedAgent(loadedAgentFile);
            savedAgents.add(savedAgent);
            cardsBox.getChildren().add(savedAgent.card());
            if (loadedAgentFile.file().equals(selectedFile)) selectedStillExists = true;
        }
        countLabel.setText(savedAgents.size() + " saved");

        if (!selectedStillExists) selectedFile = null;
        restyleCards();
        renderDetails();
    }

    /**
     * Runs on a background thread, so it must not touch the UI. Also used by the Lab.
     */
    /**
     * @param foodTypes The food types the agents' preferences are put in the order of
     */
    public static @NotNull List<LoadedAgentFile> loadAgentFiles(@NotNull List<Food.FoodType> foodTypes) {
        File[] agentFiles = AGENT_DIRECTORY.listFiles((_, fileName) -> fileName.endsWith(AGENT_EXTENSION));
        if (agentFiles == null) return List.of();
        Arrays.sort(agentFiles);
        // Each file is read on its own, so they are read in parallel. The list stays in file name order.
        return Arrays.stream(agentFiles).parallel().map(agentFile -> loadAgentFile(agentFile, foodTypes)).toList();
    }

    private static @NotNull LoadedAgentFile loadAgentFile(@NotNull File agentFile, @NotNull List<Food.FoodType> foodTypes) {
        String agentName = agentFile.getName().substring(0, agentFile.getName().length() - AGENT_EXTENSION.length());

        AgentData data = null;
        String problem = null;
        try {
            data = AgentData.loadFromFile(agentFile, foodTypes);
            int brainInputCount = data.brain().getNumInputs();
            if (brainInputCount != Agent.getExpectedBrainInputCount()) {
                problem = "This agent was made with a different version of the game: its brain takes " + brainInputCount
                        + " inputs, but agents now take " + Agent.getExpectedBrainInputCount() + ".";
                data = null;
            }
        } catch (IOException | RuntimeException exception) {
            problem = "Could not read this agent: " + exception.getMessage();
        }

        Color speciesColor = (data != null) ? SpeciesColorMapper.getBaseSpeciesColor(data.extractGenome()) : null;
        return new LoadedAgentFile(agentFile, agentName, data, problem, speciesColor);
    }


    /*
     * Cards:
     */

    private @NotNull SavedAgent buildSavedAgent(@NotNull LoadedAgentFile loadedAgentFile) {
        File agentFile = loadedAgentFile.file();
        String agentName = loadedAgentFile.name();
        AgentData data = loadedAgentFile.data();
        String problem = loadedAgentFile.problem();

        WritableImage thumbnail = renderThumbnail(data, loadedAgentFile.speciesColor());
        ImageView thumbnailView = new ImageView(thumbnail);
        thumbnailView.setFitWidth(THUMBNAIL_WIDTH);
        thumbnailView.setFitHeight(THUMBNAIL_HEIGHT);

        Label nameLabel = new Label(agentName);
        nameLabel.setStyle("-fx-text-fill: white; -fx-font-weight: bold; -fx-font-size: 12px;");
        nameLabel.setWrapText(true);

        Label detailLabel = new Label(describeCard(data, problem));
        detailLabel.getStyleClass().add("caption-label");
        detailLabel.setStyle("-fx-font-size: 10px;");
        detailLabel.setWrapText(true);

        VBox textBox = new VBox(2, nameLabel, detailLabel);
        textBox.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        HBox card = new HBox(10, thumbnailView, textBox);
        card.setAlignment(Pos.CENTER_LEFT);
        card.setMaxWidth(Double.MAX_VALUE);
        card.setOnMouseClicked(_ -> {
            selectedFile = agentFile;
            restyleCards();
            renderDetails();
        });

        if (problem != null) {
            Tooltip.install(card, new Tooltip(problem));
        } else {
            card.setOnDragDetected(event -> {
                Dragboard dragboard = card.startDragAndDrop(TransferMode.COPY);
                ClipboardContent content = new ClipboardContent();
                content.putString(agentFile.getAbsolutePath());
                dragboard.setContent(content);
                dragboard.setDragView(thumbnail);
                event.consume();
            });
        }

        return new SavedAgent(agentFile, agentName, data, problem, card, detailLabel);
    }

    private static @NotNull String describeCard(@Nullable AgentData data, @Nullable String problem) {
        if (data == null) {
            return (problem != null) ? problem : "Unreadable";
        }
        UnitSystem unitSystem = AppSettings.getUnitSystem();
        String description = "Gen " + UnitSystem.formatWholeNumber(data.generation()) + "  ·  size " + unitSystem.formatLength(data.size());
        // Its copies will have its freezes too, so the player should know before spawning it
        return data.freezes().isEmpty() ? description : description + "  ·  \uD83D\uDD12 frozen traits";
    }

    private void restyleCards() {
        for (SavedAgent savedAgent : savedAgents) {
            String colors;
            if (savedAgent.problem() != null) {
                colors = CARD_COLORS_UNREADABLE;
            } else if (savedAgent.file().equals(selectedFile)) {
                colors = CARD_COLORS_SELECTED;
            } else {
                colors = CARD_COLORS_NORMAL;
            }
            savedAgent.card().setStyle(CARD_SHAPE + " " + colors);
        }
    }

    /**
     * Draws the agent the way it looks when it is fully healthy and fully fed: its full size, and the species color
     * at full brightness. (An agent's saved color is its color at the moment it was saved, which is dimmed when
     * it was low on energy, so that color isn't used here.)
     *
     * @param speciesColor The agent's species color, worked out ahead of time since that is slow. {@code null} if it couldn't be read.
     */
    public static @NotNull WritableImage renderThumbnail(@Nullable AgentData data, @Nullable Color speciesColor) {
        Canvas canvas = new Canvas(THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT);
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(Color.web("#1e1e1e"));
        gc.fillRect(0, 0, THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT);

        double centerX = THUMBNAIL_WIDTH / 2.0;
        double centerY = THUMBNAIL_HEIGHT / 2.0;

        if (data == null || speciesColor == null) {
            gc.setStroke(Color.web("#a55"));
            gc.setLineWidth(2);
            gc.strokeLine(centerX - 10, centerY - 10, centerX + 10, centerY + 10);
            gc.strokeLine(centerX - 10, centerY + 10, centerX + 10, centerY - 10);
        } else {
            Color fullBrightnessColor = Color.hsb(speciesColor.getHue(), speciesColor.getSaturation(), 1.0);
            double radius = Math.clamp(data.size() * THUMBNAIL_SIZE_SCALE, 3.0, THUMBNAIL_MAX_RADIUS);

            gc.setFill(fullBrightnessColor);
            gc.fillOval(centerX - radius, centerY - radius, radius * 2, radius * 2);
            gc.setStroke(Color.WHITE);
            gc.setLineWidth(1.5);
            gc.strokeOval(centerX - radius, centerY - radius, radius * 2, radius * 2);
        }

        WritableImage image = new WritableImage(THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT);
        return canvas.snapshot(null, image);
    }


    /*
     * Details:
     */

    private @Nullable SavedAgent findSelected() {
        for (SavedAgent savedAgent : savedAgents) {
            if (savedAgent.file().equals(selectedFile)) return savedAgent;
        }
        return null;
    }

    private void showDetailsFor(@Nullable SavedAgent savedAgent) {
        boolean show = (savedAgent != null);
        detailsBox.setVisible(show);
        detailsBox.setManaged(show);
    }

    private void renderDetails() {
        SavedAgent selected = findSelected();
        showDetailsFor(selected);
        if (selected == null) return;

        AgentData data = selected.data();
        detailsNameLabel.setText(selected.name());

        boolean spawnable = (data != null);
        spawnInViewButton.setDisable(!spawnable);
        spawnRandomlyButton.setDisable(!spawnable);
        spawnGroupInViewButton.setDisable(!spawnable);
        spawnGroupRandomlyButton.setDisable(!spawnable);

        statsGrid.getChildren().clear();
        if (data == null) {
            foodRadarChart.setVisible(false);
            foodRadarChart.setManaged(false);
            addStat(0, "Problem:", selected.problem());
            return;
        }

        UnitSystem unitSystem = AppSettings.getUnitSystem();
        addStat(0, "Generation:", UnitSystem.formatWholeNumber(data.generation()));
        addStat(1, "Size:", unitSystem.formatLength(data.size()));
        addStat(2, "Energy:", UnitSystem.formatNumber(data.energy()));
        addStat(3, "Max Accel:", UnitSystem.formatNumber(data.maxAcceleration()));
        addStat(4, "Turn Speed:", UnitSystem.formatNumber(data.turnSpeed()));
        addStat(5, "Vision Radius:", unitSystem.formatLength(data.visionRadius()));
        addStat(6, "FOV:", UnitSystem.formatAngle(data.fieldOfView()));
        addStat(7, "Health Regen:", unitSystem.formatSpeed(data.healthRegenSpeed()));
        addStat(8, "Swim Skill:", UnitSystem.formatNumber(data.swimSkill()));
        addStat(9, "Attack:", UnitSystem.formatNumber(data.attack()));
        addStat(10, "Defense:", UnitSystem.formatNumber(data.defense()));

        foodRadarChart.setVisible(true);
        foodRadarChart.setManaged(true);
        foodRadarChart.draw(data.foodPreference().preferences(), foodTypesOfShownAgents);
    }

    private void addStat(int row, @NotNull String label, @NotNull String value) {
        Label captionLabel = new Label(label);
        captionLabel.getStyleClass().add("caption-label");
        Label valueLabel = new Label(value);
        valueLabel.getStyleClass().add("value-label");
        valueLabel.setWrapText(true);
        statsGrid.add(captionLabel, 0, row);
        statsGrid.add(valueLabel, 1, row);
    }


    /*
     * Actions:
     */

    private void closeDetails() {
        selectedFile = null;
        restyleCards();
        renderDetails();
    }

    private void spawnInView() {
        spawnSelected(environment.getViewCenterWorldPosition());
    }

    private void spawnRandomly() {
        spawnSelected(Vector.random(Vector.ZERO, environment.getSize()));
    }

    private void spawnSelected(@NotNull Vector position) {
        SavedAgent selected = findSelected();
        if (selected == null || selected.data() == null) return;

        // The agent only exists once the simulation thread has made it, so the camera waits for it. Going to whatever was
        // selected straight away went to the agent spawned the time before, which made the camera bounce between two spots.
        environment.spawnSelectedAgent(selected.data(), position).whenComplete((spawnedAgent, error) -> {
            if (error != null) {
                showError("Spawn Failed", "Could not spawn '" + selected.name() + "'.", MainMenuPane.describeError(error));
            } else {
                environment.goToAgent(spawnedAgent);
            }
        });
    }

    /**
     * Spawns {@link #SPAWN_GROUP_SIZE} of the selected agent around the middle of the view, and goes to one of them.
     */
    private void spawnGroupInView() {
        SavedAgent selected = findSelected();
        if (selected == null || selected.data() == null) return;

        agentInteractions.spawnCopies(selected.data(), environment.getViewCenterWorldPosition(), SPAWN_GROUP_SIZE)
                .whenComplete((spawnedAgents, error) -> {
                    if (error != null) {
                        showError("Spawn Failed", "Could not spawn '" + selected.name() + "'.", MainMenuPane.describeError(error));
                    } else if (!spawnedAgents.isEmpty()) {
                        environment.selectAgent(spawnedAgents.getFirst());
                        environment.goToAgent(spawnedAgents.getFirst());
                    }
                });
    }

    /**
     * Spawns {@link #SPAWN_GROUP_SIZE} of the selected agent all over the world. The camera stays where it is.
     */
    private void spawnGroupRandomly() {
        SavedAgent selected = findSelected();
        if (selected == null || selected.data() == null) return;

        agentInteractions.spawnCopiesAtRandomPlaces(selected.data(), SPAWN_GROUP_SIZE).whenComplete((_, error) -> {
            if (error != null) {
                showError("Spawn Failed", "Could not spawn '" + selected.name() + "'.", MainMenuPane.describeError(error));
            }
        });
    }

    private void deleteSelected() {
        SavedAgent selected = findSelected();
        if (selected == null) return;

        boolean confirmed = Popups.confirm("Delete Agent", "Delete '" + selected.name() + "'?",
                "This permanently deletes the saved agent file. It can't be undone.");
        if (!confirmed) return;

        try {
            Files.deleteIfExists(selected.file().toPath());
            selectedFile = null;
            refresh();
        } catch (IOException exception) {
            showError("Delete Failed", "Could not delete '" + selected.name() + "'.", exception.getMessage());
        }
    }

    private static void showError(@NotNull String title, @NotNull String header, @Nullable String message) {
        Popups.showError(title, header, message);
    }

    /**
     * @return A button small enough for the narrow library panel
     */
    private static @NotNull Button createCompactButton(@NotNull String text, @NotNull Runnable action) {
        Button button = UiControls.createButton(text, action);
        button.setStyle("-fx-font-size: 11px; -fx-padding: 6 8;");
        return button;
    }
}