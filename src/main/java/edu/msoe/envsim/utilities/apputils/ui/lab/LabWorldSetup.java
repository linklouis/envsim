package edu.msoe.envsim.utilities.apputils.ui.lab;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.FoodLibrary;
import edu.msoe.envsim.utilities.apputils.TerrainLibrary;
import edu.msoe.envsim.utilities.apputils.training.WorldPlan;
import edu.msoe.envsim.utilities.apputils.ui.common.Popups;
import edu.msoe.envsim.utilities.apputils.ui.common.SegmentedBar;
import edu.msoe.envsim.utilities.apputils.ui.common.UiControls;
import edu.msoe.envsim.utilities.apputils.ui.game.AgentSpawnerPane;
import edu.msoe.envsim.utilities.apputils.ui.menu.MainMenuPane;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.AgentBehavior;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.simutils.TerrainGrid;
import edu.msoe.envsim.utilities.simutils.TerrainPreset;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import edu.msoe.envsim.utilities.simutils.freezing.TraitFreeze;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSectionTitle;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSmallButton;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createTinyButton;

/**
 * The form a world in the Lab is set up with, for the test world and the training arena: its terrain (a preset at a
 * chosen size, or any saved terrain), how much food it starts with, which agents go in, how many and how each acts,
 * and how hard it is. It makes a {@link WorldPlan} from what is chosen.
 * <p>
 * The worlds are played with the food and terrain libraries, like a new game would be, so foods and terrain types just
 * changed on the other pages show up in them. Agents' food preferences are matched to the libraries' foods by name.
 * </p>
 */
final class LabWorldSetup extends VBox {
    /** How wide the column the Lab's worlds are set up in is, on the test world and training pages */
    static final double SETUP_COLUMN_WIDTH = 320;
    private static final int MOST_AGENTS_IN_A_GROUP = 500;
    private static final int RANDOM_GROUP_SIZE = 20;
    private static final int DESIGNED_GROUP_SIZE = 10;
    private static final int LIBRARY_GROUP_SIZE = 10;
    /** Random agents are as big as the first agents of a game */
    private static final double RANDOM_AGENT_SMALLEST_SIZE = 3;
    private static final double RANDOM_AGENT_LARGEST_SIZE = 33;
    private static final double DEFAULT_DIFFICULTY_PERCENT = 100;

    private static final List<String> SIZE_NAMES = List.of("Small", "Medium", "Large");
    /** The size of a world made from a preset, in terrain tiles, for each size. Medium is about a fortieth of the area of a game's world. */
    private static final List<Integer> PRESET_WIDTHS_IN_TILES = List.of(240, 480, 720);
    private static final List<Integer> PRESET_HEIGHTS_IN_TILES = List.of(135, 270, 405);
    private static final List<String> STARTING_FOOD_NAMES = List.of("None", "Some", "Like a New Game");
    /** How much of the most food the world can hold it starts with, for each choice. A new game starts with about 41%, and Some is half of that. */
    private static final List<Double> STARTING_FOOD_SHARES = List.of(0.0, 0.205, 0.41);

    private static final String GROUP_ROW_STYLE = "-fx-background-color: rgba(45, 45, 45, 0.9); -fx-background-radius: 6; "
            + "-fx-border-color: #555; -fx-border-radius: 6; -fx-padding: 6 8;";

    /**
     * Where the world's terrain comes from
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
     * Some agents that go into the world together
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
        private AgentBehavior behavior = AgentBehavior.OWN_BRAIN;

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
    private final boolean offersExactCopies;

    private TerrainChoice terrainChoice = new TerrainChoice(TerrainPreset.LAKE.getDisplayName(), TerrainPreset.LAKE, null);
    private final Button terrainChoiceButton = new Button();
    private int sizeChoice;
    private final HBox sizeBar;
    private int startingFoodChoice = 2;
    private final List<AgentGroup> agentGroups = new ArrayList<>();
    private final VBox agentGroupsBox = new VBox(6);
    private final String noAgentsHint;
    private final Slider difficultySlider = new Slider(0, 100, DEFAULT_DIFFICULTY_PERCENT);
    private final Label difficultyLabel = new Label();
    private final CheckBox exactCopiesCheckBox = new CheckBox("Children are exact copies");
    private final Label setupProblemLabel = new Label();

    /**
     * @param designedAgentSupplier Gives the agent being designed on the Agents page, or {@code null} if there isn't one
     * @param agentsTitle           The title over the agents that go in
     * @param agentsHint            Explains the agents that go in
     * @param noAgentsHint          Shown when no agents have been added
     * @param initialSizeChoice     Which of the preset sizes is picked to start with, from 0 (small) to 2 (large)
     * @param offersExactCopies     Whether the player can choose that children are exact copies. Without the box, they always are.
     * @param onLiveSettingsChanged Called when the difficulty or the exact copies box changes, which a running world can take straight away
     */
    LabWorldSetup(@NotNull Supplier<LabAgentsContent.DesignedAgent> designedAgentSupplier, @NotNull String agentsTitle,
                  @NotNull String agentsHint, @NotNull String noAgentsHint, int initialSizeChoice, boolean offersExactCopies,
                  @NotNull Runnable onLiveSettingsChanged) {
        super(10);
        this.designedAgentSupplier = designedAgentSupplier;
        this.offersExactCopies = offersExactCopies;
        this.noAgentsHint = noAgentsHint;
        this.sizeChoice = initialSizeChoice;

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
        sizeBar = new SegmentedBar(SIZE_NAMES, sizeChoice, choice -> sizeChoice = choice);
        showTerrainChoice();

        // ---- Food ----
        HBox startingFoodBar = new SegmentedBar(STARTING_FOOD_NAMES, startingFoodChoice, choice -> startingFoodChoice = choice);

        // ---- Agents ----
        Label addLabel = new Label("Add");
        addLabel.getStyleClass().add("caption-label");
        Button addDesignedButton = createSmallButton("Your Design", this::addDesignedGroup);
        Button addLibraryButton = createSmallButton("Saved...", this::addLibraryGroup);
        Button addRandomButton = createSmallButton("Random", this::addRandomGroup);
        HBox addAgentsRow = new HBox(6, addLabel, addDesignedButton, addLibraryButton, addRandomButton);
        addAgentsRow.setAlignment(Pos.CENTER_LEFT);

        // ---- Difficulty ----
        difficultySlider.setFocusTraversable(false);
        difficultySlider.valueProperty().addListener((_, _, _) -> {
            showDifficulty();
            onLiveSettingsChanged.run();
        });
        difficultyLabel.getStyleClass().add("value-label");
        showDifficulty();
        exactCopiesCheckBox.getStyleClass().add("value-label");
        exactCopiesCheckBox.setFocusTraversable(false);
        exactCopiesCheckBox.selectedProperty().addListener((_, _, _) -> onLiveSettingsChanged.run());

        setupProblemLabel.setStyle("-fx-text-fill: #ff8888; -fx-font-size: 12px;");
        setupProblemLabel.setWrapText(true);

        getChildren().addAll(
                createSectionTitle("TERRAIN"), terrainChoiceButton, sizeBar,
                UiControls.createHint("A preset at the size picked, or any saved terrain at its own size."),
                createSectionTitle("STARTING FOOD"), startingFoodBar,
                UiControls.createHint("Food grows back on its own, where each food grows. The world uses the food library, like a new game."),
                createSectionTitle(agentsTitle), agentGroupsBox, addAgentsRow,
                UiControls.createHint(agentsHint),
                createSectionTitle("DIFFICULTY"), difficultyLabel, difficultySlider,
                UiControls.createHint("The difficulty stays where it is put. A game starts near 0% and works its way up to 100%."));
        if (offersExactCopies) {
            getChildren().addAll(exactCopiesCheckBox,
                    UiControls.createHint("Freezes every trait, food preference and the brain, so nothing evolves."));
        }
        getChildren().add(setupProblemLabel);
        showGroups();
    }


    /*
     * Choosing:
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
        Popups.chooseOne("World Terrain", "Choose the world's terrain", "Terrain:", choiceNames, describeTerrainChoice(terrainChoice))
                .ifPresent(chosenName -> {
                    terrainChoice = choices.get(choiceNames.indexOf(chosenName));
                    showTerrainChoice();
                });
    }

    private @NotNull String describeTerrainChoice(@NotNull TerrainChoice choice) {
        return (choice.preset() != null) ? choice.name() + " (preset)" : choice.name() + " (saved terrain)";
    }

    private void showTerrainChoice() {
        terrainChoiceButton.setText(describeTerrainChoice(terrainChoice));
        // A saved terrain is its own size
        sizeBar.setDisable(terrainChoice.preset() == null);
    }

    void addDesignedGroup() {
        LabAgentsContent.DesignedAgent designedAgent = designedAgentSupplier.get();
        if (designedAgent == null) {
            showSetupProblem("There's no agent on the Agents page to add yet.");
            return;
        }
        addGroup(new AgentGroup(GroupKind.DESIGNED, designedAgent.name(), null, null, DESIGNED_GROUP_SIZE));
    }

    void addRandomGroup() {
        addGroup(new AgentGroup(GroupKind.RANDOM, "Random agents", null, null, RANDOM_GROUP_SIZE));
    }

    /**
     * Makes sure the agent being designed is one of the groups that go in, for trying it out.
     */
    void includeDesignedAgent() {
        boolean alreadyIncluded = agentGroups.stream().anyMatch(group -> group.kind == GroupKind.DESIGNED);
        if (!alreadyIncluded && designedAgentSupplier.get() != null) addDesignedGroup();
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
        Popups.chooseOne("Add Saved Agents", "Add saved agents to the world", "Agent:", agentNames).ifPresent(chosenName -> {
            File agentFile = agentFiles[agentNames.indexOf(chosenName)];
            List<Food.FoodType> foodTypes = loadLibraryFoodTypes();
            AgentData agentData = loadUsableAgent(agentFile, chosenName, foodTypes, this::showSetupProblem);
            if (agentData != null) addGroup(new AgentGroup(GroupKind.LIBRARY, chosenName, agentData, foodTypes, LIBRARY_GROUP_SIZE));
        });
    }

    /**
     * Reads a saved agent, if this version of the game can use it.
     *
     * @param showProblem Told what is wrong, if it can't be used
     * @return The agent, or {@code null} if it can't be used
     */
    static @Nullable AgentData loadUsableAgent(@NotNull File agentFile, @NotNull String agentName, @NotNull List<Food.FoodType> foodTypes,
                                               @NotNull Consumer<String> showProblem) {
        try {
            AgentData agentData = AgentData.loadFromFile(agentFile, foodTypes);
            if (agentData.brain().getNumInputs() != Agent.getExpectedBrainInputCount()) {
                showProblem.accept("'" + agentName + "' was made with a different version of the game, so it can't be used.");
                return null;
            }
            return agentData;
        } catch (IOException | RuntimeException exception) {
            showProblem.accept("Could not read '" + agentName + "': " + exception.getMessage());
            return null;
        }
    }

    private void addGroup(@NotNull AgentGroup group) {
        agentGroups.add(group);
        setupProblemLabel.setText("");
        showGroups();
    }

    boolean hasAgentGroups() {
        return !agentGroups.isEmpty();
    }

    private void showGroups() {
        agentGroupsBox.getChildren().clear();
        if (agentGroups.isEmpty()) {
            agentGroupsBox.getChildren().add(UiControls.createHint(noAgentsHint));
            return;
        }
        for (AgentGroup group : agentGroups) {
            agentGroupsBox.getChildren().add(createGroupRow(group));
        }
    }

    private @NotNull Node createGroupRow(@NotNull AgentGroup group) {
        Label nameLabel = new Label(group.name);
        nameLabel.setStyle("-fx-text-fill: white; -fx-font-weight: bold; -fx-font-size: 12px;");
        nameLabel.setMinWidth(0);
        Label kindLabel = new Label(switch (group.kind) {
            case DESIGNED -> "Your design.";
            case LIBRARY -> "Saved agent.";
            case RANDOM -> "A different one each.";
        });
        kindLabel.getStyleClass().add("caption-label");
        kindLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: normal;");
        Button behaviorButton = new Button();
        behaviorButton.getStyleClass().setAll("button", "settings-select");
        behaviorButton.setFocusTraversable(false);
        behaviorButton.setStyle("-fx-font-size: 10px; -fx-padding: 0 4;");
        behaviorButton.setText(group.behavior.getDisplayName() + " ▾");
        behaviorButton.setMinWidth(Region.USE_PREF_SIZE);
        behaviorButton.setOnAction(_ -> chooseBehavior(group, behaviorButton));
        HBox.setHgrow(nameLabel, Priority.ALWAYS);
        nameLabel.setMaxWidth(Double.MAX_VALUE);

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

        HBox nameRow = new HBox(6, nameLabel, fewerButton, countLabel, moreButton, removeButton);
        nameRow.setAlignment(Pos.CENTER_LEFT);
        Label actsLabel = new Label("Acts:");
        actsLabel.getStyleClass().add("caption-label");
        actsLabel.setStyle("-fx-font-size: 10px; -fx-font-weight: normal;");
        HBox kindRow = new HBox(6, kindLabel, actsLabel, behaviorButton);
        kindRow.setAlignment(Pos.CENTER_LEFT);
        VBox row = new VBox(3, nameRow, kindRow);
        row.setStyle(GROUP_ROW_STYLE);
        return row;
    }

    /**
     * Asks how the group's agents should act, and shows the answer on {@code behaviorButton}
     */
    private void chooseBehavior(@NotNull AgentGroup group, @NotNull Button behaviorButton) {
        List<String> choiceNames = Arrays.stream(AgentBehavior.values())
                .map(behavior -> behavior.getDisplayName() + ": " + behavior.getDescription())
                .toList();
        Popups.chooseOne("How They Act", "How should " + group.name + " act?", "Acts:", choiceNames,
                        choiceNames.get(group.behavior.ordinal()))
                .ifPresent(chosenName -> {
                    group.behavior = AgentBehavior.values()[choiceNames.indexOf(chosenName)];
                    behaviorButton.setText(group.behavior.getDisplayName() + " ▾");
                });
    }

    void showSetupProblem(@NotNull String problem) {
        setupProblemLabel.setText(problem);
    }

    void clearSetupProblem() {
        setupProblemLabel.setText("");
    }


    /*
     * Making the plan:
     */

    /**
     * @return The world that is set up, or {@code null} if it can't be made, in which case the problem is shown
     */
    @Nullable WorldPlan buildPlan() {
        clearSetupProblem();

        // The world is played with the libraries, like a new game
        List<Food.FoodType> foodTypes = loadLibraryFoodTypes();
        List<TerrainType> terrainTypes = TerrainLibrary.loadOrUseBuiltIn();
        TerrainGrid terrain;
        if (terrainChoice.preset() != null) {
            terrain = TerrainGrid.fromPreset(terrainChoice.preset(), PRESET_WIDTHS_IN_TILES.get(sizeChoice),
                    PRESET_HEIGHTS_IN_TILES.get(sizeChoice), terrainTypes);
        } else {
            try {
                terrain = TerrainGrid.load(terrainChoice.file());
            } catch (IOException | RuntimeException exception) {
                showSetupProblem("Could not read the terrain '" + terrainChoice.name() + "': " + exception.getMessage());
                return null;
            }
        }

        List<WorldPlan.PlannedAgent> plannedAgents = new ArrayList<>();
        for (AgentGroup group : agentGroups) {
            switch (group.kind) {
                case DESIGNED -> {
                    LabAgentsContent.DesignedAgent designedAgent = designedAgentSupplier.get();
                    if (designedAgent == null) continue;
                    AgentData agentData = forFoods(designedAgent.agentData(), designedAgent.foodTypes(), foodTypes);
                    for (int copy = 0; copy < group.count; copy++) plannedAgents.add(new WorldPlan.PlannedAgent(agentData, group.behavior));
                }
                case LIBRARY -> {
                    AgentData agentData = forFoods(group.agentData, group.foodTypes, foodTypes);
                    for (int copy = 0; copy < group.count; copy++) plannedAgents.add(new WorldPlan.PlannedAgent(agentData, group.behavior));
                }
                case RANDOM -> {
                    for (int copy = 0; copy < group.count; copy++) {
                        double size = RANDOM_AGENT_SMALLEST_SIZE + Math.random() * (RANDOM_AGENT_LARGEST_SIZE - RANDOM_AGENT_SMALLEST_SIZE);
                        Color randomColor = Color.color(Math.random(), Math.random(), Math.random());
                        AgentData randomData = Agent.createRandomData(Vector.ZERO, randomColor, size, foodTypes.size());
                        plannedAgents.add(new WorldPlan.PlannedAgent(randomData, group.behavior));
                    }
                }
            }
        }

        return new WorldPlan(terrain, foodTypes, terrainTypes, STARTING_FOOD_SHARES.get(startingFoodChoice), plannedAgents,
                getChosenEnergyLossFactor(), isExactCopiesChosen());
    }

    double getChosenEnergyLossFactor() {
        return WorldPlan.energyLossFactorAt(difficultySlider.getValue() / 100);
    }

    boolean isExactCopiesChosen() {
        return !offersExactCopies || exactCopiesCheckBox.isSelected();
    }

    private void showDifficulty() {
        difficultyLabel.setText(String.format(Locale.US, "%.0f%% of full difficulty", difficultySlider.getValue()));
    }

    /**
     * @return The food library's foods, which the Lab's worlds are played with, like a new game. The built-in foods if it can't be read.
     */
    static @NotNull List<Food.FoodType> loadLibraryFoodTypes() {
        try {
            return FoodLibrary.load();
        } catch (IOException exception) {
            return Food.BUILT_IN_FOOD_TYPES;
        }
    }

    /**
     * @return {@code agentData} with its food preferences, and the foods frozen in its freezes, matched to {@code worldFoodTypes} by name
     */
    static @NotNull AgentData forFoods(@NotNull AgentData agentData, @NotNull List<Food.FoodType> agentFoodTypes,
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
}
