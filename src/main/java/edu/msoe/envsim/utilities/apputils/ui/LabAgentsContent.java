package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.AgentInteractions;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.FoodLibrary;
import edu.msoe.envsim.utilities.apputils.TerrainLibrary;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.other.NeuralNetwork;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.freezing.FreezableTrait;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import edu.msoe.envsim.utilities.simutils.freezing.TraitFreeze;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;

/**
 * The Lab's Agents page: the agent library down the side, and a designer for one agent beside it.
 * <p>
 * The designer has the agent's stats and food preferences (see {@link AgentDesignForm}), with a box on each to freeze it
 * so the agent's descendants keep it exactly, a choice of brain, and what its numbers work out to: how fast it goes on
 * each terrain, how much energy it uses, and when it clones. Agents are saved to the library by the name at the top,
 * and while a game is going they can be spawned into it, one or many at a time. The agent being designed stays
 * between visits to the Lab, until another is opened or started.
 * </p>
 * <p>
 * Agents' food preferences are for the game's foods. With no game going, they are for the food library's foods, which
 * the next game will use.
 * </p>
 */
final class LabAgentsContent extends HBox {
    private static final double LIBRARY_COLUMN_WIDTH = 250;
    private static final int THUMBNAIL_WIDTH = 64;
    private static final int THUMBNAIL_HEIGHT = 40;
    private static final String NEW_AGENT_NAME = "New Agent";
    /** What a freeze made in the Lab is called in the agent inspector */
    private static final String LAB_FREEZE_DESCRIPTION = "Set in the Lab";
    /** The size of a new agent is picked from this range, like the first agents of a game */
    private static final double NEW_AGENT_SMALLEST_SIZE = 3;
    private static final double NEW_AGENT_LARGEST_SIZE = 33;
    private static final List<Integer> SPAWN_COUNTS = List.of(1, 5, 10, 25, 50);
    private static final double READOUT_NAME_COLUMN_WIDTH = 110;

    private static final String CARD_SHAPE = "-fx-background-radius: 6; -fx-border-radius: 6; -fx-padding: 5 8; -fx-cursor: hand;";
    private static final String CARD_COLORS_NORMAL = "-fx-background-color: rgba(45, 45, 45, 0.9); -fx-border-color: #555;";
    private static final String CARD_COLORS_SELECTED = "-fx-background-color: rgba(60, 100, 140, 0.9); -fx-border-color: #88c0d0; -fx-border-width: 2;";
    private static final String CARD_COLORS_UNREADABLE = "-fx-background-color: rgba(90, 45, 45, 0.9); -fx-border-color: #a55; -fx-cursor: default;";
    private static final String STATUS_STYLE_GOOD = "-fx-text-fill: #9fd49f; -fx-font-size: 12px;";
    private static final String STATUS_STYLE_BAD = "-fx-text-fill: #ff8888; -fx-font-size: 12px;";

    private record LibraryCard(@NotNull AgentSpawnerPane.LoadedAgentFile loadedFile, @NotNull HBox node) {
    }

    private final Environment environment;
    private final AgentInteractions agentInteractions;
    private final Runnable onLibraryChanged;

    // ---- Library ----
    private final VBox libraryCardsBox = new VBox(6);
    private final List<LibraryCard> libraryCards = new ArrayList<>();
    /** Goes up with every refresh, so one that finishes after a newer one has started can tell, and is dropped. */
    private int latestLibraryRefreshNumber = 0;

    // ---- Designer ----
    private final TextField nameField = new TextField();
    private final Label sourceLabel = new Label();
    private final AgentDesignForm designForm = new AgentDesignForm(true);
    private final ScrollPane designScrollPane = new ScrollPane();
    private final Label brainLabel = new Label();
    private final Button keepOriginalBrainButton;
    private final CheckBox freezeBrainCheckBox = new CheckBox("Freeze the brain");
    private final GridPane readoutsGrid = new GridPane();
    private final Label statusLabel = new Label();
    private final Button deleteButton;
    private final HBox spawnRow;
    private final List<Button> spawnCountButtons = new ArrayList<>();
    private int spawnCount = 1;

    /** What the designer started from: the saved agent, or the random agent being made. Reset goes back to it. */
    private AgentData startingData;
    /** The brain the agent will have, which is the starting data's unless another was picked */
    private NeuralNetwork chosenBrain;
    /** Where the brain came from, for the brain card */
    private String brainDescription = "";
    /** The library file the agent was opened from or last saved to, or {@code null} if it hasn't been saved */
    private @Nullable File agentFile = null;
    private boolean hasUnsavedChanges = false;
    /** Set while an agent is being put into the designer, so filling it in doesn't count as a change */
    private boolean showingAgent = false;
    private boolean gameInProgress = false;
    /** The terrain types the top speeds are worked out for: the game's, or the library's if no game is going */
    private List<TerrainType> terrainTypes = TerrainType.BUILT_IN_TERRAIN_TYPES;
    /** The food types the agent's preferences are for: the game's, or the library's if no game is going */
    private List<Food.FoodType> foodTypes = Food.BUILT_IN_FOOD_TYPES;

    /**
     * @param onLibraryChanged Called after an agent is saved to or deleted from the library
     * @param onTryInTestWorld Called when the Try in Test World button is pressed
     * @param onTrainBrain     Called when the brain card's Train button is pressed
     */
    LabAgentsContent(@NotNull Environment environment, @NotNull AgentInteractions agentInteractions, @NotNull Runnable onLibraryChanged,
                     @NotNull Runnable onTryInTestWorld, @NotNull Runnable onTrainBrain) {
        super(18);
        this.environment = environment;
        this.agentInteractions = agentInteractions;
        this.onLibraryChanged = onLibraryChanged;

        // ---- Library column ----
        Label libraryTitleLabel = new Label("AGENT LIBRARY");
        libraryTitleLabel.getStyleClass().add("telemetry-category-label");
        Region librarySpacer = new Region();
        HBox.setHgrow(librarySpacer, Priority.ALWAYS);
        Button newAgentButton = createSmallButton("New Agent", () -> {
            if (askToLeaveUnsavedChanges()) startNewAgent();
        });
        HBox libraryHeaderRow = new HBox(8, libraryTitleLabel, librarySpacer, newAgentButton);
        libraryHeaderRow.setAlignment(Pos.CENTER_LEFT);

        ScrollPane libraryScrollPane = new ScrollPane(libraryCardsBox);
        libraryScrollPane.getStyleClass().add("transparent-scroll-pane");
        libraryScrollPane.setFitToWidth(true);
        libraryScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(libraryScrollPane, Priority.ALWAYS);

        VBox libraryColumn = new VBox(10, libraryHeaderRow,
                AgentDesignForm.createHint("Click a saved agent to open it here."), libraryScrollPane);
        libraryColumn.getStyleClass().add("settings-sidebar");
        libraryColumn.setMinWidth(LIBRARY_COLUMN_WIDTH);
        libraryColumn.setPrefWidth(LIBRARY_COLUMN_WIDTH);
        libraryColumn.setMaxWidth(LIBRARY_COLUMN_WIDTH);

        // ---- Name ----
        nameField.getStyleClass().add("popup-text-field");
        nameField.setStyle("-fx-font-size: 15px; -fx-font-weight: bold;");
        nameField.setPromptText("Agent name");
        nameField.setPrefWidth(300);
        // Otherwise it takes the focus when the Lab opens, and shows its whole name selected
        nameField.setFocusTraversable(false);
        nameField.textProperty().addListener((_, _, _) -> markChanged());
        sourceLabel.getStyleClass().add("caption-label");
        sourceLabel.setStyle("-fx-font-weight: normal;");
        HBox nameRow = new HBox(12, nameField, sourceLabel);
        nameRow.setAlignment(Pos.CENTER_LEFT);

        // ---- Brain ----
        brainLabel.getStyleClass().add("value-label");
        brainLabel.setWrapText(true);
        Button randomBrainButton = createSmallButton("New Random Brain", () -> {
            chooseBrain(createRandomBrain(), "A new random brain");
        });
        Button copyBrainButton = createSmallButton("Copy From Library...", this::copyBrainFromLibrary);
        keepOriginalBrainButton = createSmallButton("Undo", () -> chooseBrain(startingData.brain(), describeStartingBrain()));
        Button trainBrainButton = createSmallButton("Train...", onTrainBrain);
        HBox brainButtonRow = new HBox(8, randomBrainButton, copyBrainButton, trainBrainButton, keepOriginalBrainButton);
        freezeBrainCheckBox.getStyleClass().add("value-label");
        freezeBrainCheckBox.setFocusTraversable(false);
        freezeBrainCheckBox.selectedProperty().addListener((_, _, _) -> markChanged());
        VBox brainCard = AgentDesignForm.createCard("BRAIN", brainLabel, brainButtonRow, freezeBrainCheckBox,
                AgentDesignForm.createHint("The brain is the agent's neural network, which turns what it sees into how it moves. "
                        + "A random brain rarely does much at first. Copying the brain of an agent that evolved in a game gives "
                        + "it that agent's habits, and training evolves one for it. A frozen brain is passed down to its descendants exactly."));
        brainCard.setAlignment(Pos.TOP_LEFT);

        // ---- What the numbers mean ----
        readoutsGrid.setHgap(10);
        readoutsGrid.setVgap(4);
        readoutsGrid.getColumnConstraints().addAll(new ColumnConstraints(READOUT_NAME_COLUMN_WIDTH), new ColumnConstraints());
        VBox readoutsCard = AgentDesignForm.createCard("WHAT THE NUMBERS MEAN", readoutsGrid,
                AgentDesignForm.createHint("Energy use is at a game's full difficulty, with full health, not counting turning, "
                        + "attacking or healing. Games start out much easier, and get harder as they go."));
        readoutsCard.setAlignment(Pos.TOP_LEFT);

        HBox lowerCardsRow = new HBox(12, brainCard, readoutsCard);
        HBox.setHgrow(brainCard, Priority.ALWAYS);
        HBox.setHgrow(readoutsCard, Priority.ALWAYS);
        brainCard.setPrefWidth(0);
        readoutsCard.setPrefWidth(0);

        VBox designContent = new VBox(12, designForm, lowerCardsRow);
        designContent.setPadding(new Insets(0, 6, 0, 0));
        designScrollPane.setContent(designContent);
        designScrollPane.getStyleClass().add("transparent-scroll-pane");
        designScrollPane.setFitToWidth(true);
        designScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(designScrollPane, Priority.ALWAYS);

        designForm.setOnChanged(() -> {
            markChanged();
            refreshReadouts();
        });
        AppSettings.unitSystemProperty().addListener((_, _, _) -> refreshReadouts());

        // ---- Actions ----
        statusLabel.setWrapText(true);
        deleteButton = createSmallButton("Delete", this::deleteAgentFile);
        deleteButton.getStyleClass().remove("sim-button");
        deleteButton.getStyleClass().add("danger-button");
        Button resetButton = createSmallButton("Reset", () -> showAgent(startingData, agentFile, nameField.getText()));
        Button randomizeButton = createSmallButton("Randomize Stats", this::randomizeStats);
        Button tryInTestWorldButton = createSmallButton("Try in Test World", onTryInTestWorld);

        Label spawnLabel = new Label("Spawn");
        spawnLabel.getStyleClass().add("caption-label");
        HBox spawnCountBar = new HBox();
        for (int countIndex = 0; countIndex < SPAWN_COUNTS.size(); countIndex++) {
            int count = SPAWN_COUNTS.get(countIndex);
            Button countButton = new Button(String.valueOf(count));
            countButton.getStyleClass().setAll("button", "segment");
            if (countIndex == 0) countButton.getStyleClass().add("segment-first");
            if (countIndex == SPAWN_COUNTS.size() - 1) countButton.getStyleClass().add("segment-last");
            countButton.setFocusTraversable(false);
            countButton.setOnAction(_ -> {
                spawnCount = count;
                updateSpawnCountButtons();
            });
            spawnCountButtons.add(countButton);
            spawnCountBar.getChildren().add(countButton);
        }
        updateSpawnCountButtons();
        Button spawnInViewButton = createSmallButton("In View", () -> spawn(false));
        Button spawnRandomlyButton = createSmallButton("Randomly", () -> spawn(true));
        spawnRow = new HBox(8, spawnLabel, spawnCountBar, spawnInViewButton, spawnRandomlyButton);
        spawnRow.setAlignment(Pos.CENTER_LEFT);

        Button saveButton = createSmallButton("Save to Library", this::saveToLibrary);
        saveButton.getStyleClass().remove("sim-button");
        saveButton.getStyleClass().add("selected-button");

        Region actionSpacer = new Region();
        HBox.setHgrow(actionSpacer, Priority.ALWAYS);
        HBox actionRow = new HBox(10, deleteButton, resetButton, randomizeButton, actionSpacer, tryInTestWorldButton, spawnRow, saveButton);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        VBox designerColumn = new VBox(12, nameRow, designScrollPane, statusLabel, actionRow);
        HBox.setHgrow(designerColumn, Priority.ALWAYS);

        getChildren().addAll(libraryColumn, designerColumn);
        VBox.setVgrow(this, Priority.ALWAYS);
    }


    /*
     * Opening:
     */

    /**
     * Gets ready for the Lab being opened, catching up with the game's foods and terrains, and starts on a new agent.
     *
     * @param gameInProgress Whether a game is going, which agents can then be spawned into
     */
    void open(boolean gameInProgress) {
        this.gameInProgress = gameInProgress;
        spawnRow.setVisible(gameInProgress);
        spawnRow.setManaged(gameInProgress);
        catchUpWithFoodsAndTerrains();
        refreshLibrary();
        // The agent being designed stays between visits, so the first visit starts one
        if (startingData == null) startNewAgent();
    }

    /**
     * Starts a new agent, after asking about the one being designed if it has unsaved changes.
     */
    void startNewAgentAfterAsking() {
        if (askToLeaveUnsavedChanges()) startNewAgent();
    }

    /**
     * Opens the agent saved in {@code file}, after asking about the one being designed if it has unsaved changes.
     */
    void openAgentFileAfterAsking(@NotNull File file) {
        if (askToLeaveUnsavedChanges()) openAgentFile(file);
    }

    /**
     * Opens the agent saved in {@code file}, or a new agent if it can't be read.
     */
    private void openAgentFile(@NotNull File file) {
        try {
            AgentData agentData = AgentData.loadFromFile(file, foodTypes);
            showAgent(agentData, file, nameOf(file));
        } catch (IOException | RuntimeException exception) {
            Popups.showError("Could Not Open Agent", "Could not read '" + nameOf(file) + "'.", exception.getMessage());
        }
    }

    /**
     * Called whenever the Agents page is shown again, since the foods may have been changed on the Food Types page.
     */
    void onShown() {
        catchUpWithFoodsAndTerrains();
    }

    /**
     * The agent being designed, as it is right now, for trying out in the test world
     *
     * @param name      What it is called in the designer
     * @param foodTypes The foods its preferences are in the order of
     */
    record DesignedAgent(@NotNull String name, @NotNull AgentData agentData, @NotNull List<Food.FoodType> foodTypes) {
    }

    /**
     * @return The agent being designed, or {@code null} if there isn't one yet
     */
    @Nullable DesignedAgent getDesignedAgent() {
        if (startingData == null) return null;
        String name = nameField.getText().isBlank() ? NEW_AGENT_NAME : nameField.getText().strip();
        return new DesignedAgent(name, buildCurrentData(), foodTypes);
    }

    /**
     * @return Whether it's all right to leave the agent being designed, which asks first if it has unsaved changes
     */
    boolean askToLeaveUnsavedChanges() {
        if (!hasUnsavedChanges) return true;
        String agentName = nameField.getText().isBlank() ? "this agent" : "'" + nameField.getText().strip() + "'";
        return Popups.confirm("Unsaved Agent", "Leave " + agentName + " without saving it?",
                "The changes to it haven't been saved to the agent library, and will be lost.");
    }

    /**
     * Gets the foods and terrain types the agent is designed for: the game's, or with no game going, the libraries',
     * which can change on the Food Types and Terrain Types pages. When the foods change, the agent's preferences and
     * food freezes follow their foods by name.
     */
    private void catchUpWithFoodsAndTerrains() {
        terrainTypes = gameInProgress ? environment.getTerrainTypes() : TerrainLibrary.loadOrUseBuiltIn();
        List<Food.FoodType> newFoodTypes = gameInProgress ? environment.getFoodTypes() : loadLibraryFoodTypes();
        List<Food.FoodType> oldFoodTypes = foodTypes;
        if (newFoodTypes == oldFoodTypes) {
            refreshReadouts();
            return;
        }

        List<String> oldFoodNames = namesOf(oldFoodTypes);
        boolean sameFoods = namesOf(newFoodTypes).equals(oldFoodNames);
        boolean hadUnsavedChanges = hasUnsavedChanges;
        AgentData currentData = (startingData != null) ? buildCurrentData() : null;
        FrozenTraits currentFrozenTraits = (startingData != null) ? readFrozenTraits() : FrozenTraits.NONE;
        foodTypes = newFoodTypes;
        if (currentData != null) {
            // Shown again even with the same foods, since one may have a new color
            if (!sameFoods) {
                startingData = withPreferencesForNewFoods(startingData, oldFoodNames, newFoodTypes);
                currentData = withPreferencesForNewFoods(currentData, oldFoodNames, newFoodTypes);
                currentFrozenTraits = withFoodFreezesForNewFoods(currentFrozenTraits, oldFoodNames, newFoodTypes);
            }
            showingAgent = true;
            designForm.showAgent(currentData, 1, currentFrozenTraits, foodTypes);
            showingAgent = false;
            hasUnsavedChanges = hadUnsavedChanges;
        }
        refreshReadouts();
        if (!sameFoods) refreshLibrary();
    }

    private static @NotNull List<Food.FoodType> loadLibraryFoodTypes() {
        try {
            return FoodLibrary.load();
        } catch (IOException exception) {
            return Food.BUILT_IN_FOOD_TYPES;
        }
    }

    private static @NotNull AgentData withPreferencesForNewFoods(@NotNull AgentData agentData, @NotNull List<String> oldFoodNames,
                                                                 @NotNull List<Food.FoodType> newFoodTypes) {
        Food.FoodPreference preferencesForNewFoods = Food.FoodPreference.fromSavedValues(
                agentData.foodPreference().preferences(), oldFoodNames, newFoodTypes);
        return new AgentData(agentData.position(), agentData.color(), agentData.energy(), agentData.maxAcceleration(),
                agentData.turnSpeed(), agentData.size(), agentData.visionRadius(), agentData.healthRegenSpeed(),
                agentData.swimSkill(), agentData.attack(), agentData.defense(), agentData.fieldOfView(),
                preferencesForNewFoods, agentData.brain(), agentData.generation(), List.of());
    }

    private static @NotNull FrozenTraits withFoodFreezesForNewFoods(@NotNull FrozenTraits frozenTraits, @NotNull List<String> oldFoodNames,
                                                                    @NotNull List<Food.FoodType> newFoodTypes) {
        Set<Integer> frozenFoodsForNewFoods = new TreeSet<>();
        for (int oldFoodTypeIndex : frozenTraits.foodTypeIndices()) {
            if (oldFoodTypeIndex >= oldFoodNames.size()) continue;
            int newFoodTypeIndex = Food.indexOfFoodNamed(newFoodTypes, oldFoodNames.get(oldFoodTypeIndex));
            if (newFoodTypeIndex >= 0) frozenFoodsForNewFoods.add(newFoodTypeIndex);
        }
        return new FrozenTraits(frozenTraits.traits(), frozenFoodsForNewFoods);
    }

    private static @NotNull List<String> namesOf(@NotNull List<Food.FoodType> foodTypes) {
        return foodTypes.stream().map(Food.FoodType::getDisplayName).toList();
    }


    /*
     * The agent being designed:
     */

    private void startNewAgent() {
        double size = NEW_AGENT_SMALLEST_SIZE + Math.random() * (NEW_AGENT_LARGEST_SIZE - NEW_AGENT_SMALLEST_SIZE);
        Color randomColor = Color.color(Math.random(), Math.random(), Math.random());
        AgentData newAgentData = Agent.createRandomData(environment.getViewCenterWorldPosition(), randomColor, size, foodTypes.size());
        showAgent(newAgentData, null, findUnusedName(NEW_AGENT_NAME));
    }

    /**
     * Puts an agent into the designer.
     *
     * @param file The library file it came from, or {@code null} for a new agent
     */
    private void showAgent(@NotNull AgentData agentData, @Nullable File file, @NotNull String name) {
        showingAgent = true;
        startingData = agentData;
        agentFile = file;
        nameField.setText(name);
        sourceLabel.setText(file != null ? "Saved in the library" : "New, not saved yet");
        FrozenTraits startingFrozenTraits = FrozenTraits.unionOf(agentData.freezes());
        designForm.showAgent(agentData, 1, startingFrozenTraits, foodTypes);
        freezeBrainCheckBox.setSelected(startingFrozenTraits.isFrozen(FreezableTrait.BRAIN));
        chosenBrain = agentData.brain();
        brainDescription = describeStartingBrain();
        showBrain();
        deleteButton.setDisable(file == null);
        statusLabel.setText("");
        designScrollPane.setVvalue(0);
        showingAgent = false;
        hasUnsavedChanges = false;
        updateLibraryCardStyles();
        refreshReadouts();
    }

    private @NotNull String describeStartingBrain() {
        return (agentFile != null) ? "Its own brain, as it was saved" : "A random brain";
    }

    /**
     * Gives the agent being designed a brain trained for it in the Lab's training.
     *
     * @param description Where the brain came from, for the brain card
     */
    void useTrainedBrain(@NotNull NeuralNetwork brain, @NotNull String description) {
        if (startingData == null) return;
        chooseBrain(brain, description);
    }

    private void chooseBrain(@NotNull NeuralNetwork brain, @NotNull String description) {
        chosenBrain = brain;
        brainDescription = description;
        showBrain();
        markChanged();
    }

    private void showBrain() {
        brainLabel.setText(brainDescription);
        keepOriginalBrainButton.setDisable(chosenBrain == startingData.brain());
    }

    private @NotNull NeuralNetwork createRandomBrain() {
        return Agent.createRandomData(Vector.ZERO, Color.WHITE, 1, foodTypes.size()).brain();
    }

    private void copyBrainFromLibrary() {
        List<AgentSpawnerPane.LoadedAgentFile> readableAgents = libraryCards.stream()
                .map(LibraryCard::loadedFile)
                .filter(loadedFile -> loadedFile.data() != null)
                .toList();
        if (readableAgents.isEmpty()) {
            Popups.showMessage("Copy Brain", "There are no saved agents to copy a brain from.",
                    "Agents can be saved to the library from the agent inspector during a game, or made here.");
            return;
        }
        List<String> agentNames = readableAgents.stream().map(AgentSpawnerPane.LoadedAgentFile::name).toList();
        Popups.chooseOne("Copy Brain", "Copy the brain of a saved agent", "Agent:", agentNames).ifPresent(chosenName -> {
            for (AgentSpawnerPane.LoadedAgentFile loadedFile : readableAgents) {
                if (loadedFile.name().equals(chosenName) && loadedFile.data() != null) {
                    chooseBrain(loadedFile.data().brain().copy(), "Copied from '" + chosenName + "'");
                    return;
                }
            }
        });
    }

    private void randomizeStats() {
        FrozenTraits frozenTraits = designForm.readFrozenTraits();
        double size = NEW_AGENT_SMALLEST_SIZE + Math.random() * (NEW_AGENT_LARGEST_SIZE - NEW_AGENT_SMALLEST_SIZE);
        AgentData randomData = Agent.createRandomData(startingData.position(), startingData.color(), size, foodTypes.size());
        designForm.showAgent(randomData, 1, frozenTraits, foodTypes);
        markChanged();
    }

    private void markChanged() {
        if (showingAgent) return;
        hasUnsavedChanges = true;
        statusLabel.setText("");
    }

    /**
     * @return The stats and foods ticked as frozen, and the brain if its box is ticked
     */
    private @NotNull FrozenTraits readFrozenTraits() {
        FrozenTraits formFrozenTraits = designForm.readFrozenTraits();
        if (!freezeBrainCheckBox.isSelected()) return formFrozenTraits;
        Set<FreezableTrait> traits = formFrozenTraits.traits().isEmpty()
                ? EnumSet.noneOf(FreezableTrait.class) : EnumSet.copyOf(formFrozenTraits.traits());
        traits.add(FreezableTrait.BRAIN);
        return new FrozenTraits(traits, formFrozenTraits.foodTypeIndices());
    }

    /**
     * @return The agent as the designer shows it. If the freezes haven't been changed it keeps the ones it started with,
     * otherwise they become one freeze made in the Lab.
     */
    private @NotNull AgentData buildCurrentData() {
        AgentData agentData = designForm.buildAgentData(startingData.withBrain(chosenBrain));
        FrozenTraits frozenTraits = readFrozenTraits();
        if (frozenTraits.equals(FrozenTraits.unionOf(startingData.freezes()))) return agentData;
        return agentData.withFreezes(frozenTraits.isEmpty() ? List.of() : List.of(TraitFreeze.create(LAB_FREEZE_DESCRIPTION, frozenTraits)));
    }


    /*
     * What the numbers mean:
     */

    private void refreshReadouts() {
        if (startingData == null || showingAgent) return;
        AgentData agentData = buildCurrentData();
        UnitSystem unitSystem = AppSettings.getUnitSystem();
        readoutsGrid.getChildren().clear();
        int row = 0;

        double cloneThreshold = Agent.calculateCloneThreshold(agentData.size());
        addReadout(row++, "Clones at", UnitSystem.formatNumber(cloneThreshold) + " energy");

        double idleEnergyUse = Agent.estimateEnergyUsePerTick(agentData, 0);
        double fullSpeedEnergyUse = Agent.estimateEnergyUsePerTick(agentData, 1);
        addReadout(row++, "Energy use", UnitSystem.formatNumber(idleEnergyUse) + " per tick standing still, "
                + UnitSystem.formatNumber(fullSpeedEnergyUse) + " at full speed");
        addReadout(row++, "Lasts", "About " + unitSystem.formatDuration(cloneThreshold / idleEnergyUse) + " standing still, "
                + unitSystem.formatDuration(cloneThreshold / fullSpeedEnergyUse) + " at full speed, from full energy without eating");

        Label speedHeading = new Label("TOP SPEED");
        speedHeading.getStyleClass().add("telemetry-category-label");
        GridPane.setMargin(speedHeading, new Insets(8, 0, 2, 0));
        readoutsGrid.add(speedHeading, 0, row++, 2, 1);
        for (TerrainType terrainType : terrainTypes) {
            double topSpeed = Agent.calculateTopSpeed(agentData, terrainType);
            double thrustShare = Agent.calculateTerrainThrustModifier(terrainType, agentData.swimSkill());
            String speedText = Double.isInfinite(topSpeed) ? "No limit" : unitSystem.formatSpeed(topSpeed);
            Label nameLabel = createReadoutName(terrainType.getDisplayName());
            Rectangle swatch = new Rectangle(10, 10, terrainType.getColor());
            swatch.setStroke(Color.web("#888"));
            swatch.setStrokeWidth(0.75);
            nameLabel.setGraphic(swatch);
            nameLabel.setGraphicTextGap(6);
            readoutsGrid.add(nameLabel, 0, row);
            readoutsGrid.add(createReadoutValue(speedText + "   (keeps " + formatPercent(thrustShare) + " of its push)"), 1, row);
            row++;
        }
    }

    /**
     * @return {@code share} as a whole percent, except that a little but not nothing shows as under 1%
     */
    private static @NotNull String formatPercent(double share) {
        double percent = share * 100;
        if (percent > 0 && percent < 0.5) return "under 1%";
        return String.format(Locale.US, "%.0f%%", percent);
    }

    private void addReadout(int row, @NotNull String name, @NotNull String value) {
        readoutsGrid.add(createReadoutName(name), 0, row);
        readoutsGrid.add(createReadoutValue(value), 1, row);
    }

    private static @NotNull Label createReadoutName(@NotNull String name) {
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("caption-label");
        return nameLabel;
    }

    private static @NotNull Label createReadoutValue(@NotNull String value) {
        Label valueLabel = new Label(value);
        valueLabel.getStyleClass().add("value-label");
        valueLabel.setWrapText(true);
        return valueLabel;
    }


    /*
     * Saving, deleting and spawning:
     */

    private void saveToLibrary() {
        String agentName = AgentInspectorPane.sanitizeAgentName(nameField.getText());
        if (agentName.isEmpty()) {
            showStatus("Give the agent a name to save it under.", false);
            nameField.requestFocus();
            return;
        }

        File targetFile = new File(AgentSpawnerPane.AGENT_DIRECTORY, agentName + AgentSpawnerPane.AGENT_EXTENSION);
        boolean overwritingAnotherAgent = targetFile.exists() && !targetFile.equals(agentFile);
        if (overwritingAnotherAgent && !Popups.confirm("Overwrite Agent", "Agent Already Exists",
                "A saved agent named '" + agentName + "' already exists. Do you want to overwrite it?")) {
            return;
        }

        AgentData agentData = buildCurrentData();
        try {
            if (!AgentSpawnerPane.AGENT_DIRECTORY.exists()) AgentSpawnerPane.AGENT_DIRECTORY.mkdirs();
            agentData.saveToFile(targetFile, foodTypes);
        } catch (IOException | RuntimeException exception) {
            Popups.showError("Save Failed", "Could not save '" + agentName + "'.", exception.getMessage());
            return;
        }

        showAgent(agentData, targetFile, agentName);
        showStatus("Saved '" + agentName + "' to the agent library.", true);
        refreshLibrary();
        onLibraryChanged.run();
    }

    private void deleteAgentFile() {
        File file = agentFile;
        if (file == null) return;
        boolean confirmed = Popups.confirm("Delete Agent", "Delete '" + nameOf(file) + "'?",
                "This permanently deletes the saved agent file. It can't be undone.");
        if (!confirmed) return;

        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException exception) {
            Popups.showError("Delete Failed", "Could not delete '" + nameOf(file) + "'.", exception.getMessage());
            return;
        }
        startNewAgent();
        showStatus("Deleted '" + nameOf(file) + "' from the agent library.", true);
        refreshLibrary();
        onLibraryChanged.run();
    }

    /**
     * Spawns {@link #spawnCount} of the agent into the game.
     *
     * @param atRandomPlaces Whether they go all over the world, instead of around the middle of the view
     */
    private void spawn(boolean atRandomPlaces) {
        if (!gameInProgress) return;
        AgentData agentData = buildCurrentData();
        String agentName = nameField.getText().isBlank() ? "agent" : "'" + nameField.getText().strip() + "'";
        int count = spawnCount;

        CompletableFuture<?> spawning;
        if (count == 1) {
            Vector position = atRandomPlaces ? Vector.random(Vector.ZERO, environment.getSize()) : environment.getViewCenterWorldPosition();
            spawning = environment.spawnSelectedAgent(agentData, position);
        } else if (atRandomPlaces) {
            spawning = agentInteractions.spawnCopiesAtRandomPlaces(agentData, count);
        } else {
            spawning = agentInteractions.spawnCopies(agentData, environment.getViewCenterWorldPosition(), count);
        }
        spawning.whenCompleteAsync((_, error) -> {
            if (error != null) {
                showStatus("Could not spawn " + agentName + ": " + MainMenuPane.describeError(error), false);
            } else {
                String place = atRandomPlaces ? "around the world" : "in the middle of the view";
                showStatus("Spawned " + (count == 1 ? agentName : count + " of " + agentName) + " " + place
                        + ". Close the Lab to see " + (count == 1 ? "it" : "them") + ".", true);
            }
        }, Platform::runLater);
    }

    private void updateSpawnCountButtons() {
        for (int countIndex = 0; countIndex < spawnCountButtons.size(); countIndex++) {
            Button countButton = spawnCountButtons.get(countIndex);
            countButton.getStyleClass().remove("segment-selected");
            if (SPAWN_COUNTS.get(countIndex) == spawnCount) countButton.getStyleClass().add("segment-selected");
        }
    }

    private void showStatus(@NotNull String message, boolean good) {
        statusLabel.setText(message);
        statusLabel.setStyle(good ? STATUS_STYLE_GOOD : STATUS_STYLE_BAD);
    }


    /*
     * The library:
     */

    /**
     * Rereads the agents folder in the background, like the agent library panel does.
     */
    private void refreshLibrary() {
        int refreshNumber = ++latestLibraryRefreshNumber;
        List<Food.FoodType> foodTypesToLoadFor = foodTypes;
        CompletableFuture.supplyAsync(() -> AgentSpawnerPane.loadAgentFiles(foodTypesToLoadFor))
                .whenCompleteAsync((loadedAgentFiles, error) -> {
                    if (refreshNumber != latestLibraryRefreshNumber) return;
                    showLibrary((error == null) ? loadedAgentFiles : List.of());
                }, Platform::runLater);
    }

    private void showLibrary(@NotNull List<AgentSpawnerPane.LoadedAgentFile> loadedAgentFiles) {
        libraryCardsBox.getChildren().clear();
        libraryCards.clear();
        if (loadedAgentFiles.isEmpty()) {
            libraryCardsBox.getChildren().add(AgentDesignForm.createHint("No saved agents yet. Agents saved here, or from the "
                    + "agent inspector during a game, show up here."));
            return;
        }
        for (AgentSpawnerPane.LoadedAgentFile loadedFile : loadedAgentFiles) {
            LibraryCard card = buildLibraryCard(loadedFile);
            libraryCards.add(card);
            libraryCardsBox.getChildren().add(card.node());
        }
        updateLibraryCardStyles();
    }

    private @NotNull LibraryCard buildLibraryCard(@NotNull AgentSpawnerPane.LoadedAgentFile loadedFile) {
        ImageView thumbnailView = new ImageView(AgentSpawnerPane.renderThumbnail(loadedFile.data(), loadedFile.speciesColor()));
        thumbnailView.setFitWidth(THUMBNAIL_WIDTH);
        thumbnailView.setFitHeight(THUMBNAIL_HEIGHT);

        Label nameLabel = new Label(loadedFile.name());
        nameLabel.setStyle("-fx-text-fill: white; -fx-font-weight: bold; -fx-font-size: 12px;");
        nameLabel.setWrapText(true);
        Label detailLabel = new Label(loadedFile.data() != null
                ? "Size " + AppSettings.getUnitSystem().formatLength(loadedFile.data().size())
                + (loadedFile.data().freezes().isEmpty() ? "" : "  ·  🔒 frozen traits")
                : "Can't be opened");
        detailLabel.getStyleClass().add("caption-label");
        detailLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: normal;");
        VBox textBox = new VBox(2, nameLabel, detailLabel);
        HBox.setHgrow(textBox, Priority.ALWAYS);

        HBox cardNode = new HBox(8, thumbnailView, textBox);
        cardNode.setAlignment(Pos.CENTER_LEFT);
        if (loadedFile.problem() != null) {
            javafx.scene.control.Tooltip.install(cardNode, new javafx.scene.control.Tooltip(loadedFile.problem()));
        }
        cardNode.setOnMouseClicked(_ -> {
            if (loadedFile.data() == null || loadedFile.file().equals(agentFile)) return;
            if (askToLeaveUnsavedChanges()) showAgent(loadedFile.data(), loadedFile.file(), loadedFile.name());
        });
        return new LibraryCard(loadedFile, cardNode);
    }

    private void updateLibraryCardStyles() {
        for (LibraryCard card : libraryCards) {
            String colors;
            if (card.loadedFile().data() == null) {
                colors = CARD_COLORS_UNREADABLE;
            } else if (card.loadedFile().file().equals(agentFile)) {
                colors = CARD_COLORS_SELECTED;
            } else {
                colors = CARD_COLORS_NORMAL;
            }
            card.node().setStyle(CARD_SHAPE + colors);
        }
    }

    /**
     * @return {@code baseName}, or {@code baseName} with the first number after it that no saved agent has
     */
    private static @NotNull String findUnusedName(@NotNull String baseName) {
        String name = baseName;
        for (int number = 2; new File(AgentSpawnerPane.AGENT_DIRECTORY, name + AgentSpawnerPane.AGENT_EXTENSION).exists(); number++) {
            name = baseName + " " + number;
        }
        return name;
    }

    private static @NotNull String nameOf(@NotNull File agentFile) {
        String fileName = agentFile.getName();
        return fileName.endsWith(AgentSpawnerPane.AGENT_EXTENSION)
                ? fileName.substring(0, fileName.length() - AgentSpawnerPane.AGENT_EXTENSION.length()) : fileName;
    }

    private static @NotNull Button createSmallButton(@NotNull String text, @NotNull Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("sim-button");
        button.setFocusTraversable(false);
        button.setStyle("-fx-font-size: 12px; -fx-padding: 6 14;");
        button.setOnAction(_ -> action.run());
        return button;
    }
}
