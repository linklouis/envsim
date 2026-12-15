package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.AgentInteractions;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.FoodLibrary;
import edu.msoe.envsim.utilities.apputils.TerrainLibrary;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.simutils.TerrainGrid;
import edu.msoe.envsim.utilities.simutils.TerrainPreset;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.difficulty.Difficulty;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyControlMode;
import edu.msoe.envsim.utilities.simutils.freezing.FreezableTrait;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import edu.msoe.envsim.utilities.simutils.freezing.TraitFreeze;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/**
 * The Lab's test world: a small world of its own, beside the game, for trying out agents, foods and terrains. It has
 * a view of its own in the Lab, opened from the Lab's Test World button, instead of being one of the editors' tabs.
 * <p>
 * On the left the player picks the terrain (a small preset, or any saved terrain), how much food there is to start with,
 * which agents go in and how many (the agent being designed on the Agents page, saved agents, or random ones), and how
 * hard the world is. The difficulty is held where it is put, instead of annealing like a game's does. On the right the
 * world runs, and can be paused (with the buttons or Space), sped up, zoomed and panned. Clicking an agent opens an
 * agent inspector, like the game's, whose actions act on the test world, and Shift-dragging selects a group of agents.
 * </p>
 * <p>
 * The world is played with the food and terrain libraries, like a new game would be, so foods and terrain types just
 * changed on the other pages show up in it. Agents' food preferences are matched to its foods by name.
 * </p>
 * <p>
 * There is only ever one test world. It is made the first time it is shown, and pauses whenever it is left.
 * </p>
 */
final class LabTestWorldContent extends HBox {
    private static final double SETUP_COLUMN_WIDTH = 320;
    /** The size of a test world made from a preset, in terrain tiles. About a fortieth of the area of a game's world. */
    private static final int PRESET_WIDTH_IN_TILES = 480;
    private static final int PRESET_HEIGHT_IN_TILES = 270;
    private static final int MOST_AGENTS_IN_A_GROUP = 500;
    private static final int RANDOM_GROUP_SIZE = 20;
    private static final int DESIGNED_GROUP_SIZE = 10;
    private static final int LIBRARY_GROUP_SIZE = 10;
    /** Random agents are as big as the first agents of a game */
    private static final double RANDOM_AGENT_SMALLEST_SIZE = 3;
    private static final double RANDOM_AGENT_LARGEST_SIZE = 33;
    private static final double DEFAULT_DIFFICULTY_PERCENT = 100;

    private static final List<String> STARTING_FOOD_NAMES = List.of("None", "Some", "Like a New Game");
    /** How much of the most food the world can hold it starts with, for each choice. A new game starts with about two thirds. */
    private static final List<Double> STARTING_FOOD_SHARES = List.of(0.0, 1.0 / 3.0, 2.0 / 3.0);
    private static final List<String> SPEED_NAMES = List.of("1×", "5×", "20×", "Max");
    /** Ticks per second for each speed. 1× is real time. */
    private static final List<Double> SPEED_RATES = List.of(UnitSystem.TICKS_PER_SECOND, UnitSystem.TICKS_PER_SECOND * 5,
            UnitSystem.TICKS_PER_SECOND * 20, Double.POSITIVE_INFINITY);

    private static final String GROUP_ROW_STYLE = "-fx-background-color: rgba(45, 45, 45, 0.9); -fx-background-radius: 6; "
            + "-fx-border-color: #555; -fx-border-radius: 6; -fx-padding: 6 8;";

    /**
     * Where the test world's terrain comes from
     *
     * @param preset {@code null} for a saved terrain
     * @param file   {@code null} for a preset
     */
    private record TerrainChoice(@NotNull String name, @Nullable TerrainPreset preset, @Nullable File file) {
    }

    private enum GroupKind {
        /** The agent being designed on the Agents page, as it is when the world starts */
        DESIGNED,
        /** A saved agent */
        LIBRARY,
        /** A different random agent each, like the first agents of a game */
        RANDOM
    }

    /**
     * Some agents that go into the test world together
     *
     * @param agentData What they are, for a saved agent. {@code null} for the other kinds.
     * @param foodTypes The foods {@code agentData}'s preferences are in the order of
     */
    private static final class AgentGroup {
        private final GroupKind kind;
        private final String name;
        private final @Nullable AgentData agentData;
        private final @Nullable List<Food.FoodType> foodTypes;
        private int count;

        private AgentGroup(@NotNull GroupKind kind, @NotNull String name, @Nullable AgentData agentData,
                           @Nullable List<Food.FoodType> foodTypes, int count) {
            this.kind = kind;
            this.name = name;
            this.agentData = agentData;
            this.foodTypes = foodTypes;
            this.count = count;
        }
    }

    private final Supplier<LabAgentsContent.DesignedAgent> designedAgentSupplier;
    private @Nullable Environment testWorld = null;
    private boolean testWorldStarted = false;
    /** Made with the test world, since they all act on it */
    private @Nullable AgentInteractions agentInteractions = null;
    private @Nullable AgentInspectorPane inspectorPane = null;
    private @Nullable AgentEditorPane agentEditorPane = null;
    private final ToastLabel toastLabel = new ToastLabel();

    // ---- Setup ----
    private TerrainChoice terrainChoice = new TerrainChoice(TerrainPreset.LAKE.getDisplayName(), TerrainPreset.LAKE, null);
    private final Button terrainChoiceButton = new Button();
    private int startingFoodChoice = 2;
    private final List<AgentGroup> agentGroups = new ArrayList<>();
    private final VBox agentGroupsBox = new VBox(6);
    private final Slider difficultySlider = new Slider(0, 100, DEFAULT_DIFFICULTY_PERCENT);
    private final Label difficultyLabel = new Label();
    private final CheckBox exactCopiesCheckBox = new CheckBox("Children are exact copies");
    private final Button startButton;
    private final Label setupProblemLabel = new Label();

    // ---- The running world ----
    private final Pane worldHolder = new Pane();
    /** The world, with the inspector and the other panels over it */
    private final StackPane worldFrame;
    private final Label placeholderLabel = new Label("Set up the test world on the left, then press Start.");
    private final Button pauseButton;
    private int speedChoice = 0;
    private final Label statusLabel = new Label();

    /**
     * @param designedAgentSupplier Gives the agent being designed on the Agents page, or {@code null} if there isn't one
     */
    LabTestWorldContent(@NotNull Supplier<LabAgentsContent.DesignedAgent> designedAgentSupplier) {
        super(18);
        this.designedAgentSupplier = designedAgentSupplier;

        // ---- Terrain ----
        terrainChoiceButton.getStyleClass().setAll("button", "settings-select");
        terrainChoiceButton.setFocusTraversable(false);
        terrainChoiceButton.setPrefWidth(SETUP_COLUMN_WIDTH);
        terrainChoiceButton.setMaxWidth(Double.MAX_VALUE);
        terrainChoiceButton.setAlignment(Pos.CENTER_LEFT);
        Label arrowLabel = new Label("▾");
        arrowLabel.getStyleClass().add("settings-value");
        terrainChoiceButton.setGraphic(arrowLabel);
        terrainChoiceButton.setContentDisplay(ContentDisplay.RIGHT);
        terrainChoiceButton.setGraphicTextGap(8);
        terrainChoiceButton.setOnAction(_ -> chooseTerrain());
        showTerrainChoice();

        // ---- Food ----
        HBox startingFoodBar = createSegmentedBar(STARTING_FOOD_NAMES, startingFoodChoice, choice -> startingFoodChoice = choice);

        // ---- Agents ----
        Label addLabel = new Label("Add");
        addLabel.getStyleClass().add("caption-label");
        Button addDesignedButton = createSmallButton("Your Design", this::addDesignedGroup);
        Button addLibraryButton = createSmallButton("Saved...", this::addLibraryGroup);
        Button addRandomButton = createSmallButton("Random", () -> addGroup(new AgentGroup(GroupKind.RANDOM, "Random agents", null, null, RANDOM_GROUP_SIZE)));
        HBox addAgentsRow = new HBox(6, addLabel, addDesignedButton, addLibraryButton, addRandomButton);
        addAgentsRow.setAlignment(Pos.CENTER_LEFT);

        // ---- Difficulty ----
        difficultySlider.setFocusTraversable(false);
        difficultySlider.valueProperty().addListener((_, _, _) -> {
            showDifficulty();
            applyDifficulty();
        });
        difficultyLabel.getStyleClass().add("value-label");
        showDifficulty();
        exactCopiesCheckBox.getStyleClass().add("value-label");
        exactCopiesCheckBox.setFocusTraversable(false);
        exactCopiesCheckBox.selectedProperty().addListener((_, _, _) -> applyExactCopies());

        startButton = AgentEditorPane.createPrimaryButton("Start", this::startTestWorld);
        startButton.setMaxWidth(Double.MAX_VALUE);
        setupProblemLabel.setStyle("-fx-text-fill: #ff8888; -fx-font-size: 12px;");
        setupProblemLabel.setWrapText(true);

        VBox setupContent = new VBox(10,
                createSectionTitle("TERRAIN"), terrainChoiceButton,
                AgentDesignForm.createHint("A small preset world, or any saved terrain at its own size."),
                createSectionTitle("STARTING FOOD"), startingFoodBar,
                AgentDesignForm.createHint("Food grows back on its own, where each food grows. The world uses the food library, like a new game."),
                createSectionTitle("AGENTS"), agentGroupsBox, addAgentsRow,
                AgentDesignForm.createHint("Your design goes in as it is when the world starts. Food preferences are matched to the world's foods by name."),
                createSectionTitle("DIFFICULTY"), difficultyLabel, difficultySlider,
                AgentDesignForm.createHint("The difficulty stays where it is put. A game starts near 0% and works its way up to 100%."),
                exactCopiesCheckBox,
                AgentDesignForm.createHint("Freezes every trait, food preference and the brain, so nothing evolves."),
                setupProblemLabel);
        setupContent.setPadding(new Insets(0, 8, 0, 0));
        ScrollPane setupScrollPane = new ScrollPane(setupContent);
        setupScrollPane.getStyleClass().add("transparent-scroll-pane");
        setupScrollPane.setFitToWidth(true);
        setupScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(setupScrollPane, Priority.ALWAYS);

        VBox setupColumn = new VBox(12, setupScrollPane, startButton);
        setupColumn.getStyleClass().add("settings-sidebar");
        setupColumn.setMinWidth(SETUP_COLUMN_WIDTH);
        setupColumn.setPrefWidth(SETUP_COLUMN_WIDTH);
        setupColumn.setMaxWidth(SETUP_COLUMN_WIDTH);

        // ---- The world ----
        // Its size comes from the space it is given, not from the world inside it, so it can shrink as well as grow
        worldHolder.setMinSize(0, 0);
        worldHolder.setPrefSize(400, 300);
        Rectangle worldClip = new Rectangle();
        worldClip.widthProperty().bind(worldHolder.widthProperty());
        worldClip.heightProperty().bind(worldHolder.heightProperty());
        worldHolder.setClip(worldClip);
        placeholderLabel.getStyleClass().add("caption-label");
        placeholderLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: normal;");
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
        HBox speedBar = createSegmentedBar(SPEED_NAMES, speedChoice, choice -> {
            speedChoice = choice;
            applySpeed();
        });
        statusLabel.getStyleClass().add("value-label");
        Region controlsSpacer = new Region();
        HBox.setHgrow(controlsSpacer, Priority.ALWAYS);
        HBox controlsRow = new HBox(10, pauseButton, speedLabel, speedBar, fitViewButton, controlsSpacer, statusLabel);
        controlsRow.setAlignment(Pos.CENTER_LEFT);

        Label hintLabel = AgentDesignForm.createHint("Space pauses. Click an agent to inspect it, and Shift-drag to select several. "
                + "Scroll to zoom, and drag to move around.");

        VBox worldColumn = new VBox(10, worldFrame, controlsRow, hintLabel);
        HBox.setHgrow(worldColumn, Priority.ALWAYS);

        getChildren().addAll(setupColumn, worldColumn);
        VBox.setVgrow(this, Priority.ALWAYS);
        updateControls();

        // Lengths and times in the readouts follow the unit setting
        AppSettings.unitSystemProperty().addListener((_, _, _) -> showStatus());
    }


    /*
     * Showing and hiding the test world:
     */

    /**
     * Called when the test world is shown. Makes it the first time, with the agent being designed and some random agents in it.
     */
    void onShown() {
        if (testWorld == null) {
            createTestWorld();
            if (designedAgentSupplier.get() != null) addDesignedGroup();
            addGroup(new AgentGroup(GroupKind.RANDOM, "Random agents", null, null, RANDOM_GROUP_SIZE));
        }
        showGroups();
    }

    /**
     * Makes sure the agent being designed is one of the groups that go into the test world, for trying it out.
     */
    void includeDesignedAgent() {
        boolean alreadyIncluded = agentGroups.stream().anyMatch(group -> group.kind == GroupKind.DESIGNED);
        if (!alreadyIncluded && designedAgentSupplier.get() != null) addDesignedGroup();
    }

    /**
     * Called when the test world is left or the Lab is closed. The test world stops, so it doesn't use the computer in the background.
     */
    void onHidden() {
        if (agentEditorPane != null && agentEditorPane.isShowing()) agentEditorPane.close();
        if (agentInteractions != null && agentInteractions.isMovingAnAgent()) agentInteractions.cancelMoving();
        if (testWorld != null && testWorld.isSimulationRunning()) {
            testWorld.pauseSimulation();
            updateControls();
        }
    }

    /**
     * Escape closes the test world's agent editor, or stops moving an agent.
     *
     * @return Whether Escape was used for something in the test world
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
     * Pauses or resumes the test world, unless the agent editor is open, since it has boxes to type in.
     *
     * @return Whether Space was used
     */
    boolean onSpacePressed() {
        if (agentEditorPane != null && agentEditorPane.isShowing()) return false;
        togglePause();
        return true;
    }

    private void createTestWorld() {
        Environment world = new Environment(400, 300,
                PRESET_WIDTH_IN_TILES * Environment.TERRAIN_RESOLUTION_RATIO,
                PRESET_HEIGHT_IN_TILES * Environment.TERRAIN_RESOLUTION_RATIO, 0.3, false,
                () -> { }, () -> { }, () -> { }, this::onAgentSelected,
                // So the test world never touches the learned difficulty policy, which belongs to the game
                DifficultyControlMode.HEURISTIC);
        world.setDifficultyHeld(true);
        world.widthProperty().bind(worldHolder.widthProperty());
        world.heightProperty().bind(worldHolder.heightProperty());
        // Before the world starts, the placeholder sits over it, and the world doesn't take clicks
        world.setMouseTransparent(true);
        worldHolder.getChildren().add(world);
        testWorld = world;

        // The same tools as the game's, acting on the test world instead
        AgentInteractions interactions = new AgentInteractions(world);
        AgentEditorPane editorPane = new AgentEditorPane(worldFrame, world, interactions);
        AgentInspectorPane inspector = new AgentInspectorPane(world::clearSelectedAgent, world::goToAgent, world::stopFollowing,
                world::killAgent, agent -> {
                    world.selectAgent(agent);
                    world.goToAgent(agent);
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
    }

    /**
     * Called by the test world every frame with the agent picked in it, or {@code null} if none is, like the game's inspector.
     */
    private void onAgentSelected(@Nullable Agent agent) {
        showStatus();
        if (inspectorPane == null || testWorld == null) return;
        if (agent != null) {
            // A single agent's inspector takes the place of the group's panel
            if (agentInteractions != null && agentInteractions.hasGroupSelection()) agentInteractions.clearGroupSelection();
            inspectorPane.showAgent(agent, testWorld.isFollowingSelected());
        } else {
            inspectorPane.hide();
        }
    }


    /*
     * Setting up:
     */

    private void chooseTerrain() {
        List<TerrainChoice> choices = new ArrayList<>();
        for (TerrainPreset preset : TerrainPreset.values()) {
            choices.add(new TerrainChoice(preset.getDisplayName(), preset, null));
        }
        File[] terrainFiles = MainMenuPane.TERRAIN_DIRECTORY.listFiles((_, fileName) -> fileName.endsWith(MainMenuPane.TERRAIN_EXTENSION));
        if (terrainFiles != null) {
            Arrays.sort(terrainFiles);
            for (File terrainFile : terrainFiles) {
                String fileName = terrainFile.getName();
                choices.add(new TerrainChoice(fileName.substring(0, fileName.length() - MainMenuPane.TERRAIN_EXTENSION.length()), null, terrainFile));
            }
        }
        List<String> choiceNames = choices.stream().map(this::describeTerrainChoice).toList();
        Popups.chooseOne("Test World Terrain", "Choose the test world's terrain", "Terrain:", choiceNames, describeTerrainChoice(terrainChoice))
                .ifPresent(chosenName -> {
                    terrainChoice = choices.get(choiceNames.indexOf(chosenName));
                    showTerrainChoice();
                });
    }

    private @NotNull String describeTerrainChoice(@NotNull TerrainChoice choice) {
        return (choice.preset() != null) ? "Small " + choice.name() : choice.name() + " (saved terrain)";
    }

    private void showTerrainChoice() {
        terrainChoiceButton.setText(describeTerrainChoice(terrainChoice));
    }

    private void addDesignedGroup() {
        LabAgentsContent.DesignedAgent designedAgent = designedAgentSupplier.get();
        if (designedAgent == null) {
            showSetupProblem("There's no agent on the Agents page to add yet.");
            return;
        }
        addGroup(new AgentGroup(GroupKind.DESIGNED, designedAgent.name(), null, null, DESIGNED_GROUP_SIZE));
    }

    private void addLibraryGroup() {
        File[] agentFiles = AgentSpawnerPane.AGENT_DIRECTORY.listFiles((_, fileName) -> fileName.endsWith(AgentSpawnerPane.AGENT_EXTENSION));
        if (agentFiles == null || agentFiles.length == 0) {
            showSetupProblem("There are no saved agents yet.");
            return;
        }
        Arrays.sort(agentFiles);
        List<String> agentNames = Arrays.stream(agentFiles)
                .map(agentFile -> agentFile.getName().substring(0, agentFile.getName().length() - AgentSpawnerPane.AGENT_EXTENSION.length()))
                .toList();
        Popups.chooseOne("Add Saved Agents", "Add saved agents to the test world", "Agent:", agentNames).ifPresent(chosenName -> {
            File agentFile = agentFiles[agentNames.indexOf(chosenName)];
            List<Food.FoodType> foodTypes = loadLibraryFoodTypes();
            try {
                AgentData agentData = AgentData.loadFromFile(agentFile, foodTypes);
                if (agentData.brain().getNumInputs() != Agent.getExpectedBrainInputCount()) {
                    showSetupProblem("'" + chosenName + "' was made with a different version of the game, so it can't be used.");
                    return;
                }
                addGroup(new AgentGroup(GroupKind.LIBRARY, chosenName, agentData, foodTypes, LIBRARY_GROUP_SIZE));
            } catch (IOException | RuntimeException exception) {
                showSetupProblem("Could not read '" + chosenName + "': " + exception.getMessage());
            }
        });
    }

    private void addGroup(@NotNull AgentGroup group) {
        agentGroups.add(group);
        setupProblemLabel.setText("");
        showGroups();
    }

    private void showGroups() {
        agentGroupsBox.getChildren().clear();
        if (agentGroups.isEmpty()) {
            agentGroupsBox.getChildren().add(AgentDesignForm.createHint("No agents yet. A world with only food in it is fine too."));
            return;
        }
        for (AgentGroup group : agentGroups) {
            agentGroupsBox.getChildren().add(createGroupRow(group));
        }
    }

    private @NotNull Node createGroupRow(@NotNull AgentGroup group) {
        Label nameLabel = new Label(group.name);
        nameLabel.setStyle("-fx-text-fill: white; -fx-font-weight: bold; -fx-font-size: 12px;");
        Label kindLabel = new Label(switch (group.kind) {
            case DESIGNED -> "Your design";
            case LIBRARY -> "Saved agent";
            case RANDOM -> "A different one each";
        });
        kindLabel.getStyleClass().add("caption-label");
        kindLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: normal;");
        VBox namesBox = new VBox(1, nameLabel, kindLabel);
        HBox.setHgrow(namesBox, Priority.ALWAYS);

        Label countLabel = new Label("× " + group.count);
        countLabel.getStyleClass().add("value-label");
        countLabel.setMinWidth(46);
        Button fewerButton = createTinyButton("−", () -> {
            group.count = Math.max(1, group.count - (group.count > 10 ? 5 : 1));
            countLabel.setText("× " + group.count);
        });
        Button moreButton = createTinyButton("+", () -> {
            group.count = Math.min(MOST_AGENTS_IN_A_GROUP, group.count + (group.count >= 10 ? 5 : 1));
            countLabel.setText("× " + group.count);
        });
        Button removeButton = createTinyButton("✕", () -> {
            agentGroups.remove(group);
            showGroups();
        });

        HBox row = new HBox(6, namesBox, fewerButton, countLabel, moreButton, removeButton);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setStyle(GROUP_ROW_STYLE);
        return row;
    }

    private void showSetupProblem(@NotNull String problem) {
        setupProblemLabel.setText(problem);
    }


    /*
     * Running the world:
     */

    private void startTestWorld() {
        Environment world = testWorld;
        if (world == null) return;
        setupProblemLabel.setText("");

        // The world is played with the libraries, like a new game
        List<Food.FoodType> foodTypes = loadLibraryFoodTypes();
        List<TerrainType> terrainTypes = TerrainLibrary.loadOrUseBuiltIn();
        TerrainGrid terrain;
        if (terrainChoice.preset() != null) {
            terrain = TerrainGrid.fromPreset(terrainChoice.preset(), PRESET_WIDTH_IN_TILES, PRESET_HEIGHT_IN_TILES, terrainTypes);
        } else {
            try {
                terrain = TerrainGrid.load(terrainChoice.file());
            } catch (IOException | RuntimeException exception) {
                showSetupProblem("Could not read the terrain '" + terrainChoice.name() + "': " + exception.getMessage());
                return;
            }
        }

        List<AgentData> agentsToPlace = new ArrayList<>();
        for (AgentGroup group : agentGroups) {
            switch (group.kind) {
                case DESIGNED -> {
                    LabAgentsContent.DesignedAgent designedAgent = designedAgentSupplier.get();
                    if (designedAgent == null) continue;
                    AgentData agentData = forFoods(designedAgent.agentData(), designedAgent.foodTypes(), foodTypes);
                    for (int copy = 0; copy < group.count; copy++) agentsToPlace.add(agentData);
                }
                case LIBRARY -> {
                    AgentData agentData = forFoods(group.agentData, group.foodTypes, foodTypes);
                    for (int copy = 0; copy < group.count; copy++) agentsToPlace.add(agentData);
                }
                case RANDOM -> {
                    for (int copy = 0; copy < group.count; copy++) {
                        double size = RANDOM_AGENT_SMALLEST_SIZE + Math.random() * (RANDOM_AGENT_LARGEST_SIZE - RANDOM_AGENT_SMALLEST_SIZE);
                        Color randomColor = Color.color(Math.random(), Math.random(), Math.random());
                        agentsToPlace.add(Agent.createRandomData(Vector.ZERO, randomColor, size, foodTypes.size()));
                    }
                }
            }
        }

        double startingFoodShare = STARTING_FOOD_SHARES.get(startingFoodChoice);
        try {
            world.startNewWorld(terrain, foodTypes, terrainTypes, () -> {
                int foodToPlant = (int) Math.round(world.getMaximumFoodCount() * startingFoodShare);
                for (int foodIndex = 0; foodIndex < foodToPlant; foodIndex++) {
                    if (!world.plantFoodWhereItGrows()) break;   // Nothing can grow anywhere
                }
                Vector worldSize = world.getSize();
                for (AgentData agentData : agentsToPlace) {
                    new Agent(new AgentData(agentData, Vector.random(Vector.ZERO, worldSize)), world);
                }
            });
        } catch (RuntimeException exception) {
            showSetupProblem("Could not start the test world: " + MainMenuPane.describeError(exception));
            return;
        }

        // A new world starts at the easiest difficulty, so it is set afterwards
        applyDifficulty();
        applyExactCopies();
        // The agents the tools were holding on to are gone
        if (agentInteractions != null) agentInteractions.reset();
        if (inspectorPane != null) inspectorPane.hide();
        testWorldStarted = true;
        world.setMouseTransparent(false);
        placeholderLabel.setVisible(false);
        fitView();
        applySpeed();
        world.startSimulation();
        updateControls();
        showStatus();
    }

    /**
     * @return {@code agentData} with its food preferences, and the foods frozen in its freezes, matched to {@code worldFoodTypes} by name
     */
    private static @NotNull AgentData forFoods(@NotNull AgentData agentData, @NotNull List<Food.FoodType> agentFoodTypes,
                                               @NotNull List<Food.FoodType> worldFoodTypes) {
        if (agentFoodTypes == worldFoodTypes) return agentData;
        List<String> agentFoodNames = agentFoodTypes.stream().map(Food.FoodType::getDisplayName).toList();
        Food.FoodPreference foodPreference = Food.FoodPreference.fromSavedValues(agentData.foodPreference().preferences(),
                agentFoodNames, worldFoodTypes);
        List<TraitFreeze> freezes = new ArrayList<>();
        for (TraitFreeze freeze : agentData.freezes()) {
            Set<Integer> frozenFoods = new TreeSet<>();
            for (int agentFoodIndex : freeze.frozenTraits().foodTypeIndices()) {
                if (agentFoodIndex >= agentFoodNames.size()) continue;
                int worldFoodIndex = Food.indexOfFoodNamed(worldFoodTypes, agentFoodNames.get(agentFoodIndex));
                if (worldFoodIndex >= 0) frozenFoods.add(worldFoodIndex);
            }
            freezes.add(new TraitFreeze(freeze.id(), freeze.description(), new FrozenTraits(freeze.frozenTraits().traits(), frozenFoods)));
        }
        return new AgentData(agentData.position(), agentData.color(), agentData.energy(), agentData.maxAcceleration(),
                agentData.turnSpeed(), agentData.size(), agentData.visionRadius(), agentData.healthRegenSpeed(),
                agentData.swimSkill(), agentData.attack(), agentData.defense(), agentData.fieldOfView(),
                foodPreference, agentData.brain(), agentData.generation(), freezes);
    }

    private void togglePause() {
        Environment world = testWorld;
        if (world == null || !testWorldStarted) return;
        if (world.isSimulationRunning()) {
            world.pauseSimulation();
        } else {
            world.startSimulation();
        }
        updateControls();
    }

    private void applySpeed() {
        if (testWorld != null) testWorld.setMaxSimUpdateRate(SPEED_RATES.get(speedChoice));
    }

    /**
     * Fits the whole world in the view.
     */
    private void fitView() {
        Environment world = testWorld;
        if (world == null) return;
        world.fitWorldInView();
    }

    private double getChosenEnergyLossFactor() {
        double level = difficultySlider.getValue() / 100;
        return Difficulty.INITIAL_GELF + level * (Difficulty.FINAL_GLOBAL_ENERGY_LOSS_FACTOR - Difficulty.INITIAL_GELF);
    }

    private void showDifficulty() {
        difficultyLabel.setText(String.format(Locale.US, "%.0f%% of full difficulty", difficultySlider.getValue()));
    }

    /**
     * Puts the test world's difficulty where the slider says, with the size difficulty at its final value.
     */
    private void applyDifficulty() {
        Environment world = testWorld;
        if (world == null || !testWorldStarted) return;
        double energyLossFactor = getChosenEnergyLossFactor();
        world.runOnSimulationThread(() -> {
            world.getDifficulty().setGlobalEnergyLossFactor(energyLossFactor);
            world.getDifficulty().setSizeDifficulty(Difficulty.TARGET_SIZE_DIFFICULTY_FACTOR);
        });
    }

    private void applyExactCopies() {
        Environment world = testWorld;
        if (world == null || !testWorldStarted) return;
        world.setGloballyFrozenTraits(exactCopiesCheckBox.isSelected() ? freezeEverything(world.getFoodTypeCount()) : FrozenTraits.NONE);
    }

    private static @NotNull FrozenTraits freezeEverything(int foodTypeCount) {
        Set<Integer> everyFood = new TreeSet<>(IntStream.range(0, foodTypeCount).boxed().toList());
        return new FrozenTraits(EnumSet.allOf(FreezableTrait.class), everyFood);
    }


    /*
     * Showing how it is going:
     */

    private void updateControls() {
        boolean running = testWorld != null && testWorld.isSimulationRunning();
        pauseButton.setText(running ? "Pause" : "Resume");
        pauseButton.setDisable(!testWorldStarted);
        startButton.setText(testWorldStarted ? "Restart" : "Start");
    }

    /**
     * Shows how long the world has run, and the numbers of agents and plants. Called every frame the world draws.
     */
    private void showStatus() {
        Environment world = testWorld;
        if (world == null || !testWorldStarted) {
            statusLabel.setText("");
            return;
        }
        statusLabel.setText(AppSettings.getUnitSystem().formatDuration(world.getCurrentTick()) + "   ·   "
                + UnitSystem.formatWholeNumber(world.getNumAgents()) + " agents   ·   "
                + UnitSystem.formatWholeNumber(world.getFoodCount()) + " plants");
    }


    /*
     * Building blocks:
     */

    private static @NotNull List<Food.FoodType> loadLibraryFoodTypes() {
        try {
            return FoodLibrary.load();
        } catch (IOException exception) {
            return Food.BUILT_IN_FOOD_TYPES;
        }
    }

    private interface ChoiceListener {
        void onChosen(int choice);
    }

    /**
     * @return Buttons joined into one bar, where the chosen one is filled in, like the Settings page's
     */
    private static @NotNull HBox createSegmentedBar(@NotNull List<String> names, int initialChoice, @NotNull ChoiceListener onChosen) {
        HBox bar = new HBox();
        List<Button> buttons = new ArrayList<>();
        for (int choice = 0; choice < names.size(); choice++) {
            Button button = new Button(names.get(choice));
            button.getStyleClass().setAll("button", "segment");
            if (choice == 0) button.getStyleClass().add("segment-first");
            if (choice == names.size() - 1) button.getStyleClass().add("segment-last");
            if (choice == initialChoice) button.getStyleClass().add("segment-selected");
            button.setFocusTraversable(false);
            int thisChoice = choice;
            button.setOnAction(_ -> {
                buttons.forEach(otherButton -> otherButton.getStyleClass().remove("segment-selected"));
                button.getStyleClass().add("segment-selected");
                onChosen.onChosen(thisChoice);
            });
            buttons.add(button);
            bar.getChildren().add(button);
        }
        return bar;
    }

    private static @NotNull Label createSectionTitle(@NotNull String title) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("telemetry-category-label");
        VBox.setMargin(titleLabel, new Insets(6, 0, 0, 0));
        return titleLabel;
    }

    private static @NotNull Button createSmallButton(@NotNull String text, @NotNull Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("sim-button");
        button.setFocusTraversable(false);
        button.setStyle("-fx-font-size: 12px; -fx-padding: 6 12;");
        button.setOnAction(_ -> action.run());
        return button;
    }

    private static @NotNull Button createTinyButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createSmallButton(text, action);
        button.setStyle("-fx-font-size: 12px; -fx-padding: 2 8;");
        return button;
    }
}
