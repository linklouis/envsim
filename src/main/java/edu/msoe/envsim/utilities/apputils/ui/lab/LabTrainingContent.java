package edu.msoe.envsim.utilities.apputils.ui.lab;

import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.apputils.training.BrainTrainer;
import edu.msoe.envsim.utilities.apputils.training.Performance;
import edu.msoe.envsim.utilities.apputils.training.ScoreTerm;
import edu.msoe.envsim.utilities.apputils.training.TrainingGoal;
import edu.msoe.envsim.utilities.apputils.training.TrainingSettings;
import edu.msoe.envsim.utilities.apputils.training.WorldPlan;
import edu.msoe.envsim.utilities.apputils.ui.common.Popups;
import edu.msoe.envsim.utilities.apputils.ui.common.SegmentedBar;
import edu.msoe.envsim.utilities.apputils.ui.common.TimeSeriesChart;
import edu.msoe.envsim.utilities.apputils.ui.common.UiControls;
import edu.msoe.envsim.utilities.apputils.ui.game.AgentSpawnerPane;
import edu.msoe.envsim.utilities.apputils.ui.inspector.AgentInspectorPane;
import edu.msoe.envsim.utilities.apputils.ui.menu.MainMenuPane;
import edu.msoe.envsim.utilities.other.NeuralNetwork;
import edu.msoe.envsim.utilities.simutils.AgentBehavior;
import edu.msoe.envsim.utilities.simutils.AgentData;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSectionTitle;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSmallButton;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createSmallPrimaryButton;

/**
 * The Lab's training page, where an agent's brain is evolved for a goal (see {@link BrainTrainer}). It has a view of
 * its own in the Lab, opened from the Lab's Training button or the Agents page's Train button.
 * <p>
 * On the left the player picks the agent to train (the one being designed, or a saved one) and how many copies of it
 * go into each trial, sets up the arena (see {@link LabWorldSetup}), says what the brain should be rewarded for, and
 * how training goes about it. On the right a chart shows the best and average scores of each generation, a card
 * breaks down what the best brain does, and the best brain can be watched in the arena, given to the agent being
 * designed, or saved to the agent library.
 * </p>
 * <p>
 * Training runs in the background, so the player can go to the other pages meanwhile. It pauses when the Lab is closed.
 * </p>
 */
final class LabTrainingContent extends HBox {
    private static final List<String> COPY_COUNT_NAMES = List.of("1", "3", "5", "10");
    private static final List<Integer> COPY_COUNTS = List.of(1, 3, 5, 10);
    private static final List<String> POPULATION_SIZE_NAMES = List.of("12", "24", "48");
    private static final List<Integer> POPULATION_SIZES = List.of(12, 24, 48);
    private static final List<String> TRIAL_LENGTH_NAMES = List.of("30 s", "1 min", "2 min", "5 min");
    private static final List<Integer> TRIAL_LENGTHS_IN_SECONDS = List.of(30, 60, 120, 300);
    private static final List<String> STARTING_ENERGY_NAMES = List.of("Hungry", "As designed");
    private static final int HUNGRY_CHOICE = 0;
    private static final List<String> MUTATION_NAMES = List.of("Small", "Medium", "Large");
    /** The chance of each weight changing, for each choice. Small is as much as a brain changes from parent to child in a game. */
    private static final List<Double> MUTATION_CHANCES = List.of(AgentData.MUTATION_CHANCE, 0.2, 0.3);
    /** How far a changed weight can move, for each choice */
    private static final List<Double> MUTATION_SIZES = List.of(AgentData.NEURON_MUTATION_SIZE, 0.15, 0.4);
    private static final List<String> GENERATION_LIMIT_NAMES = List.of("20", "50", "100", "Never");
    /** 0 means no limit */
    private static final List<Integer> GENERATION_LIMITS = List.of(20, 50, 100, 0);

    private static final double UPPER_ROW_HEIGHT = 300;
    private static final Color BEST_SCORE_COLOR = Color.web("#6fcf7a");
    private static final Color AVERAGE_SCORE_COLOR = Color.web("#5aa9e6");

    /**
     * A goal to start the weights from
     */
    private record GoalPreset(@NotNull String name, double stayingAlive, double notGettingEaten, double eatingFood,
                              double catchingPrey, double havingChildren) {
        @NotNull TrainingGoal toGoal() {
            return new TrainingGoal(Map.of(ScoreTerm.STAYING_ALIVE, stayingAlive, ScoreTerm.NOT_GETTING_EATEN, notGettingEaten,
                    ScoreTerm.EATING_FOOD, eatingFood, ScoreTerm.CATCHING_PREY, catchingPrey, ScoreTerm.HAVING_CHILDREN, havingChildren));
        }
    }

    private static final List<GoalPreset> GOAL_PRESETS = List.of(
            new GoalPreset("Balanced", 1, 1, 1, 1, 1),
            new GoalPreset("Forager", 1, 0.5, 2, 0, 1),
            new GoalPreset("Hunter", 1, 0.5, 0, 3, 0.5),
            new GoalPreset("Survivor", 3, 2, 0.5, 0, 0));

    /**
     * The agent being trained
     *
     * @param agentFile {@code null} for the agent being designed
     */
    private record TraineeChoice(@NotNull String name, @Nullable File agentFile) {
    }

    /**
     * The agent a training run started from, and the arena it was in
     *
     * @param trainee  Its food preferences are in the order of the arena's foods
     */
    private record TrainingRun(@NotNull String traineeName, @NotNull AgentData trainee, @NotNull WorldPlan arenaPlan,
                               @NotNull TrainingSettings settings) {
    }

    private final Supplier<LabAgentsContent.DesignedAgent> designedAgentSupplier;
    private final BiConsumer<NeuralNetwork, String> giveBrainToDesign;
    private final Runnable onLibraryChanged;

    // ---- Setup ----
    private TraineeChoice traineeChoice = new TraineeChoice("Your design", null);
    private final Button traineeChoiceButton = new Button();
    private int copyCountChoice = 2;
    private final LabWorldSetup arenaSetup;
    private final Map<ScoreTerm, Slider> weightSliders = new EnumMap<>(ScoreTerm.class);
    private int populationSizeChoice = 1;
    private int trialLengthChoice = 1;
    private int startingEnergyChoice = HUNGRY_CHOICE;
    private int mutationChoice = 1;
    private int generationLimitChoice = 1;
    private final VBox setupContent;
    private final Button startButton;
    private final Button pauseButton;
    private final Button stopButton;

    // ---- Progress ----
    private final TimeSeriesChart progressChart = new TimeSeriesChart(List.of(
            new TimeSeriesChart.SeriesStyle("Best", BEST_SCORE_COLOR, false),
            new TimeSeriesChart.SeriesStyle("Average", AVERAGE_SCORE_COLOR, false)));
    private final Label progressLabel = new Label("Set up training on the left, then press Start Training.");
    private final List<Double> generationNumbers = new ArrayList<>();
    private final List<Double> bestScores = new ArrayList<>();
    private final List<Double> averageScores = new ArrayList<>();

    // ---- The best brain ----
    private final Map<ScoreTerm, Label> performanceLabels = new EnumMap<>(ScoreTerm.class);
    private final Label bestScoreLabel = new Label("No brain has been tried yet.");
    private final Button watchButton;
    private final Button giveToDesignButton;
    private final Button saveButton;
    private final Label resultLabel = new Label();
    private final LabWorldView watchView;

    private @Nullable BrainTrainer trainer = null;
    private @Nullable TrainingRun currentRun = null;
    private @Nullable BrainTrainer.GenerationResult latestResult = null;
    private @Nullable TrainingGoal currentGoal = null;
    private boolean stopping = false;

    /**
     * @param designedAgentSupplier Gives the agent being designed on the Agents page, or {@code null} if there isn't one
     * @param giveBrainToDesign     Gives the agent being designed on the Agents page a trained brain, with where it came from
     * @param onLibraryChanged      Called after an agent is saved to the agent library
     */
    LabTrainingContent(@NotNull Supplier<LabAgentsContent.DesignedAgent> designedAgentSupplier,
                       @NotNull BiConsumer<NeuralNetwork, String> giveBrainToDesign, @NotNull Runnable onLibraryChanged) {
        super(18);
        this.designedAgentSupplier = designedAgentSupplier;
        this.giveBrainToDesign = giveBrainToDesign;
        this.onLibraryChanged = onLibraryChanged;

        // ---- Trainee ----
        traineeChoiceButton.getStyleClass().setAll("button", "settings-select");
        traineeChoiceButton.setFocusTraversable(false);
        traineeChoiceButton.setPrefWidth(LabWorldSetup.SETUP_COLUMN_WIDTH);
        traineeChoiceButton.setMaxWidth(Double.MAX_VALUE);
        traineeChoiceButton.setAlignment(Pos.CENTER_LEFT);
        Label arrowLabel = new Label("▾");
        arrowLabel.getStyleClass().add("settings-value");
        traineeChoiceButton.setGraphic(arrowLabel);
        traineeChoiceButton.setContentDisplay(ContentDisplay.RIGHT);
        traineeChoiceButton.setGraphicTextGap(8);
        traineeChoiceButton.setOnAction(_ -> chooseTrainee());
        showTraineeChoice();
        Label copiesLabel = new Label("Copies in each trial");
        copiesLabel.getStyleClass().add("caption-label");
        HBox copyCountBar = new SegmentedBar(COPY_COUNT_NAMES, copyCountChoice, choice -> copyCountChoice = choice);
        HBox copiesRow = new HBox(10, copiesLabel, copyCountBar);
        copiesRow.setAlignment(Pos.CENTER_LEFT);

        // ---- Arena ----
        arenaSetup = new LabWorldSetup(designedAgentSupplier, "OTHER AGENTS IN THE ARENA",
                "Agents to share the arena with, such as target dummies to hunt or hunters to escape. They don't evolve.",
                "None. The agent being trained has the arena to itself.", 0, false, () -> { });

        // ---- Goal ----
        HBox presetRow = new HBox(6);
        presetRow.setAlignment(Pos.CENTER_LEFT);
        for (GoalPreset preset : GOAL_PRESETS) {
            presetRow.getChildren().add(createSmallButton(preset.name(), () -> showGoal(preset.toGoal())));
        }
        VBox weightsBox = new VBox(8);
        for (ScoreTerm term : ScoreTerm.values()) {
            weightsBox.getChildren().add(createWeightRow(term));
        }
        showGoal(GOAL_PRESETS.getFirst().toGoal());

        // ---- Training ----
        setupContent = new VBox(10,
                createSectionTitle("AGENT TO TRAIN"), traineeChoiceButton, copiesRow,
                UiControls.createHint("Its body stays as it is, and only its brain is trained. Every brain is tried on "
                        + "several copies at once, so luck counts for less."),
                new VBox(10, arenaSetup),
                createSectionTitle("GOAL"), presetRow, weightsBox,
                UiControls.createHint("A brain's score is each of these, averaged over its copies, times how much it counts, all added up."),
                createSectionTitle("TRAINING"),
                createChoiceRow("Brains per generation", POPULATION_SIZE_NAMES, populationSizeChoice, choice -> populationSizeChoice = choice),
                createChoiceRow("Trial length", TRIAL_LENGTH_NAMES, trialLengthChoice, choice -> trialLengthChoice = choice),
                createChoiceRow("Starting energy", STARTING_ENERGY_NAMES, startingEnergyChoice, choice -> startingEnergyChoice = choice),
                UiControls.createHint("Hungry agents can't live through a trial without eating, so staying alive takes skill. "
                        + "With the energy they were designed with, most live through a short trial whatever they do."),
                createChoiceRow("Brain changes", MUTATION_NAMES, mutationChoice, choice -> mutationChoice = choice),
                createChoiceRow("Stop after", GENERATION_LIMIT_NAMES, generationLimitChoice, choice -> generationLimitChoice = choice),
                UiControls.createHint("The best brains of each generation are tried several times, to be sure they weren't just lucky, "
                        + "and kept. The rest are replaced by changed copies of the best. Bigger changes find new habits sooner, but lose good ones more often."));
        setupContent.setPadding(new Insets(0, 8, 0, 0));
        ScrollPane setupScrollPane = new ScrollPane(setupContent);
        setupScrollPane.getStyleClass().add("transparent-scroll-pane");
        setupScrollPane.setFitToWidth(true);
        setupScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(setupScrollPane, Priority.ALWAYS);

        startButton = UiControls.createPrimaryButton("Start Training", this::startTraining);
        startButton.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(startButton, Priority.ALWAYS);
        pauseButton = UiControls.createMediumButton("Pause", this::togglePause);
        stopButton = UiControls.createMediumButton("Stop", this::stopTraining);
        HBox runButtonRow = new HBox(8, startButton, pauseButton, stopButton);

        VBox setupColumn = new VBox(12, setupScrollPane, runButtonRow);
        setupColumn.getStyleClass().add("settings-sidebar");
        setupColumn.setMinWidth(LabWorldSetup.SETUP_COLUMN_WIDTH);
        setupColumn.setPrefWidth(LabWorldSetup.SETUP_COLUMN_WIDTH);
        setupColumn.setMaxWidth(LabWorldSetup.SETUP_COLUMN_WIDTH);

        // ---- Progress ----
        progressChart.setSampleName("Generation");
        VBox.setVgrow(progressChart, Priority.ALWAYS);
        progressLabel.getStyleClass().add("value-label");
        progressLabel.setWrapText(true);
        VBox progressCard = UiControls.createCard("PROGRESS", progressChart, progressLabel);
        progressCard.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(progressCard, Priority.ALWAYS);
        progressCard.setMinWidth(0);

        // ---- The best brain ----
        bestScoreLabel.getStyleClass().add("value-label");
        bestScoreLabel.setWrapText(true);
        VBox performanceRows = new VBox(4);
        for (ScoreTerm term : ScoreTerm.values()) {
            Label termLabel = new Label(term.getDisplayName());
            termLabel.getStyleClass().add("caption-label");
            termLabel.setStyle("-fx-font-weight: normal;");
            Region termSpacer = new Region();
            HBox.setHgrow(termSpacer, Priority.ALWAYS);
            Label valueLabel = new Label("–");
            valueLabel.getStyleClass().add("value-label");
            performanceLabels.put(term, valueLabel);
            performanceRows.getChildren().add(new HBox(8, termLabel, termSpacer, valueLabel));
        }
        watchButton = createSmallButton("Watch", this::watchBestBrain);
        giveToDesignButton = createSmallButton("Give to Design", this::giveBestBrainToDesign);
        saveButton = createSmallPrimaryButton("Save...", this::saveBestToLibrary);
        HBox bestButtonRow = new HBox(6, watchButton, giveToDesignButton, saveButton);
        resultLabel.getStyleClass().add("caption-label");
        resultLabel.setStyle("-fx-font-weight: normal; -fx-font-size: 11px;");
        resultLabel.setWrapText(true);
        VBox bestCard = UiControls.createCard("BEST BRAIN", bestScoreLabel, performanceRows,
                UiControls.createHint("Averaged over its copies and trials. Plants are counted in full stomachs."),
                bestButtonRow, resultLabel);
        bestCard.setAlignment(Pos.TOP_LEFT);
        bestCard.setMinWidth(300);
        bestCard.setPrefWidth(300);
        bestCard.setMaxWidth(300);

        HBox upperRow = new HBox(12, progressCard, bestCard);
        // Tall enough for the best brain's card, leaving the rest of the height to the world below
        upperRow.setMinHeight(UPPER_ROW_HEIGHT);
        upperRow.setPrefHeight(UPPER_ROW_HEIGHT);
        upperRow.setMaxHeight(UPPER_ROW_HEIGHT);

        // ---- Watching ----
        watchView = new LabWorldView("Press Watch to see the best brain so far in the arena, with copies of the agent "
                + "like in its trials.", 1, "Space pauses. Click an agent to inspect it, and press K to kill it. The agent being trained looks like it does on the Agents page.");
        VBox.setVgrow(watchView, Priority.ALWAYS);

        VBox resultsColumn = new VBox(12, upperRow, watchView);
        HBox.setHgrow(resultsColumn, Priority.ALWAYS);

        getChildren().addAll(setupColumn, resultsColumn);
        VBox.setVgrow(this, Priority.ALWAYS);
        updateControls();
    }

    private @NotNull HBox createChoiceRow(@NotNull String name, @NotNull List<String> choiceNames, int initialChoice,
                                          @NotNull IntConsumer onChosen) {
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("caption-label");
        nameLabel.setStyle("-fx-font-weight: normal;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(8, nameLabel, spacer, new SegmentedBar(choiceNames, initialChoice, onChosen));
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private @NotNull VBox createWeightRow(@NotNull ScoreTerm term) {
        Label nameLabel = new Label(term.getDisplayName());
        nameLabel.setStyle("-fx-text-fill: white; -fx-font-size: 12px;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label weightLabel = new Label();
        weightLabel.getStyleClass().add("value-label");
        HBox nameRow = new HBox(8, nameLabel, spacer, weightLabel);

        Slider weightSlider = new Slider(0, TrainingGoal.HEAVIEST_WEIGHT, 1);
        weightSlider.setFocusTraversable(false);
        weightSlider.setMajorTickUnit(0.5);
        weightSlider.setMinorTickCount(0);
        weightSlider.setSnapToTicks(true);
        weightSlider.setBlockIncrement(0.5);
        weightSlider.valueProperty().addListener((_, _, newWeight) -> weightLabel.setText(describeWeight(newWeight.doubleValue())));
        weightLabel.setText(describeWeight(weightSlider.getValue()));
        weightSliders.put(term, weightSlider);

        return new VBox(2, nameRow, weightSlider, UiControls.createHint(term.getDescription()));
    }

    private static @NotNull String describeWeight(double weight) {
        return (weight == 0) ? "Doesn't count" : String.format(Locale.US, "Counts ×%.1f", weight);
    }

    private void showGoal(@NotNull TrainingGoal goal) {
        for (ScoreTerm term : ScoreTerm.values()) {
            weightSliders.get(term).setValue(goal.weightOf(term));
        }
    }

    private @NotNull TrainingGoal readGoal() {
        Map<ScoreTerm, Double> weights = new EnumMap<>(ScoreTerm.class);
        for (ScoreTerm term : ScoreTerm.values()) {
            weights.put(term, weightSliders.get(term).getValue());
        }
        return new TrainingGoal(weights);
    }


    /*
     * Showing and hiding the page:
     */

    /**
     * Makes the agent being designed the one to train.
     */
    void useDesignAsTrainee() {
        if (isTraining()) return;
        traineeChoice = new TraineeChoice("Your design", null);
        showTraineeChoice();
    }

    /**
     * Called when the page is shown, since the agent being designed may have changed on the Agents page.
     */
    void onShown() {
        showTraineeChoice();
        updateControls();
    }

    /**
     * Called when the page is left. Training carries on, but the world the best brain is watched in pauses.
     */
    void onHidden() {
        watchView.onHidden();
    }

    /**
     * Called when the Lab is closed. Training pauses too, so it doesn't slow the game down.
     */
    void onLabClosed() {
        onHidden();
        if (trainer != null && !stopping && !trainer.isPaused()) {
            trainer.setPaused(true);
            updateControls();
            showPausedProgress();
        }
    }

    boolean onEscapePressed() {
        return watchView.onEscapePressed();
    }

    boolean onSpacePressed() {
        return watchView.onSpacePressed();
    }

    boolean onKillPressed() {
        return watchView.onKillPressed();
    }

    boolean isTraining() {
        return trainer != null;
    }


    /*
     * Choosing the agent to train:
     */

    private void chooseTrainee() {
        List<TraineeChoice> choices = new ArrayList<>();
        LabAgentsContent.DesignedAgent designedAgent = designedAgentSupplier.get();
        if (designedAgent != null) choices.add(new TraineeChoice("Your design", null));
        File[] agentFiles = AgentSpawnerPane.AGENT_DIRECTORY.listFiles((_, fileName) -> fileName.endsWith(AgentSpawnerPane.AGENT_EXTENSION));
        if (agentFiles != null) {
            Arrays.sort(agentFiles);
            for (File agentFile : agentFiles) {
                String fileName = agentFile.getName();
                choices.add(new TraineeChoice(fileName.substring(0, fileName.length() - AgentSpawnerPane.AGENT_EXTENSION.length()), agentFile));
            }
        }
        if (choices.isEmpty()) {
            arenaSetup.showSetupProblem("There's no agent to train yet. Design one on the Agents page, or save one to the library.");
            return;
        }
        List<String> choiceNames = choices.stream().map(this::describeTraineeChoice).toList();
        Popups.chooseOne("Agent to Train", "Choose the agent whose brain to train", "Agent:", choiceNames, describeTraineeChoice(traineeChoice))
                .ifPresent(chosenName -> {
                    traineeChoice = choices.get(choiceNames.indexOf(chosenName));
                    showTraineeChoice();
                });
    }

    private @NotNull String describeTraineeChoice(@NotNull TraineeChoice choice) {
        if (choice.agentFile() != null) return choice.name() + " (saved agent)";
        LabAgentsContent.DesignedAgent designedAgent = designedAgentSupplier.get();
        return (designedAgent != null) ? "Your design: " + designedAgent.name() : "Your design (on the Agents page)";
    }

    private void showTraineeChoice() {
        traineeChoiceButton.setText(describeTraineeChoice(traineeChoice));
    }


    /*
     * Training:
     */

    private void startTraining() {
        if (isTraining()) return;
        if (BrainTrainer.isAnyTrainingRunning()) {
            arenaSetup.showSetupProblem("The last training run is still stopping. Try again in a moment.");
            return;
        }
        TrainingGoal goal = readGoal();
        if (!goal.rewardsAnything()) {
            arenaSetup.showSetupProblem("Nothing counts towards the score yet. Make at least one part of the goal count.");
            return;
        }
        WorldPlan arenaPlan = arenaSetup.buildPlan();
        if (arenaPlan == null) return;
        TrainingRun run = prepareRun(arenaPlan);
        if (run == null) return;

        BrainTrainer newTrainer = new BrainTrainer(run.trainee(), arenaPlan, goal, run.settings(), new BrainTrainer.Listener() {
            @Override
            public void onGenerationFinished(BrainTrainer.@NotNull GenerationResult result) {
                showGeneration(result);
            }

            @Override
            public void onTrainingStopped(@Nullable Throwable error) {
                onStopped(error);
            }
        });
        try {
            newTrainer.start();
        } catch (RuntimeException exception) {
            arenaSetup.showSetupProblem("Could not start training: " + MainMenuPane.describeError(exception));
            return;
        }

        trainer = newTrainer;
        currentRun = run;
        currentGoal = goal;
        latestResult = null;
        stopping = false;
        generationNumbers.clear();
        bestScores.clear();
        averageScores.clear();
        progressChart.setData(new double[0], new double[0], new double[0]);
        showBestBrain();
        resultLabel.setText("");
        progressLabel.setText("Trying the first generation of " + run.settings().populationSize() + " brains...");
        updateControls();
    }

    /**
     * @return The agent to train, with its food preferences matched to the arena's foods, or {@code null} if it can't be used
     */
    private @Nullable TrainingRun prepareRun(@NotNull WorldPlan arenaPlan) {
        List<Food.FoodType> arenaFoodTypes = arenaPlan.foodTypes();
        TrainingSettings settings = readSettings();
        if (traineeChoice.agentFile() == null) {
            LabAgentsContent.DesignedAgent designedAgent = designedAgentSupplier.get();
            if (designedAgent == null) {
                arenaSetup.showSetupProblem("There's no agent on the Agents page to train yet.");
                return null;
            }
            AgentData trainee = LabWorldSetup.forFoods(designedAgent.agentData(), designedAgent.foodTypes(), arenaFoodTypes);
            return new TrainingRun(designedAgent.name(), trainee, arenaPlan, settings);
        }
        AgentData trainee = LabWorldSetup.loadUsableAgent(traineeChoice.agentFile(), traineeChoice.name(), arenaFoodTypes,
                arenaSetup::showSetupProblem);
        return (trainee != null) ? new TrainingRun(traineeChoice.name(), trainee, arenaPlan, settings) : null;
    }

    private @NotNull TrainingSettings readSettings() {
        int trialLengthInTicks = (int) Math.round(TRIAL_LENGTHS_IN_SECONDS.get(trialLengthChoice) * UnitSystem.TICKS_PER_SECOND);
        return new TrainingSettings(POPULATION_SIZES.get(populationSizeChoice), COPY_COUNTS.get(copyCountChoice),
                trialLengthInTicks, startingEnergyChoice == HUNGRY_CHOICE, MUTATION_CHANCES.get(mutationChoice),
                MUTATION_SIZES.get(mutationChoice), GENERATION_LIMITS.get(generationLimitChoice));
    }

    private void togglePause() {
        BrainTrainer runningTrainer = trainer;
        if (runningTrainer == null || stopping) return;
        runningTrainer.setPaused(!runningTrainer.isPaused());
        if (runningTrainer.isPaused()) {
            showPausedProgress();
        } else {
            showProgress();
        }
        updateControls();
    }

    private void stopTraining() {
        BrainTrainer runningTrainer = trainer;
        if (runningTrainer == null || stopping) return;
        stopping = true;
        runningTrainer.stop();
        progressLabel.setText("Stopping...");
        updateControls();
    }

    private void onStopped(@Nullable Throwable error) {
        trainer = null;
        stopping = false;
        int generationsFinished = generationNumbers.size();
        if (error != null) {
            error.printStackTrace();
            progressLabel.setText("Training stopped because something went wrong: " + MainMenuPane.describeError(error));
        } else if (generationsFinished == 0) {
            progressLabel.setText("Training stopped before the first generation finished.");
        } else {
            progressLabel.setText("Training finished after " + generationsFinished + (generationsFinished == 1 ? " generation." : " generations.")
                    + " The best brain is ready to watch, use or save.");
        }
        updateControls();
    }


    /*
     * Showing how it is going:
     */

    private void showGeneration(@NotNull BrainTrainer.GenerationResult result) {
        // A generation can finish just after Stop was pressed
        if (trainer == null && !stopping) return;
        latestResult = result;
        generationNumbers.add((double) result.generation());
        bestScores.add(result.bestScore());
        averageScores.add(result.averageScore());
        progressChart.setData(toArray(generationNumbers), toArray(bestScores), toArray(averageScores));
        showBestBrain();
        if (stopping) return;
        if (trainer != null && trainer.isPaused()) {
            showPausedProgress();
        } else {
            showProgress();
        }
        updateControls();
    }

    private void showProgress() {
        BrainTrainer.GenerationResult result = latestResult;
        if (result == null) {
            progressLabel.setText("Trying the first generation...");
            return;
        }
        progressLabel.setText(String.format(Locale.US, "Generation %d done in %.1f s. Best score %.2f, average %.2f. Trying generation %d...",
                result.generation(), result.secondsTaken(), result.bestScore(), result.averageScore(), result.generation() + 1));
    }

    private void showPausedProgress() {
        BrainTrainer.GenerationResult result = latestResult;
        String doneSoFar = (result == null) ? "No generations finished yet." : "Generation " + result.generation() + " was the last to finish.";
        progressLabel.setText("Paused. " + doneSoFar + " Trials already under way finish first.");
    }

    private void showBestBrain() {
        BrainTrainer.GenerationResult result = latestResult;
        if (result == null) {
            bestScoreLabel.setText(isTraining() ? "Waiting for the first generation." : "No brain has been tried yet.");
            performanceLabels.values().forEach(label -> label.setText("–"));
        } else {
            String trialsText = (result.bestTrialCount() == 1) ? "1 trial" : result.bestTrialCount() + " trials";
            bestScoreLabel.setText(String.format(Locale.US, "Score %.2f, from generation %d (%s)", result.bestScore(),
                    result.generation(), trialsText));
            Performance performance = result.bestPerformance();
            for (ScoreTerm term : ScoreTerm.values()) {
                performanceLabels.get(term).setText(describePerformance(term, performance.valueOf(term)));
            }
        }
        updateControls();
    }

    private @NotNull String describePerformance(@NotNull ScoreTerm term, double value) {
        String valueText = switch (term) {
            case STAYING_ALIVE, NOT_GETTING_EATEN -> String.format(Locale.US, "%.0f%%", value * 100);
            case EATING_FOOD, CATCHING_PREY, HAVING_CHILDREN -> String.format(Locale.US, "%.2f", value);
        };
        if (currentGoal == null || currentGoal.weightOf(term) == 0) return valueText;
        return valueText + String.format(Locale.US, "   (+%.2f)", value * currentGoal.weightOf(term));
    }

    private void updateControls() {
        boolean training = isTraining();
        startButton.setDisable(training);
        startButton.setText(generationNumbers.isEmpty() ? "Start Training" : "Start Over");
        pauseButton.setDisable(!training || stopping);
        pauseButton.setText(training && trainer.isPaused() ? "Resume" : "Pause");
        stopButton.setDisable(!training || stopping);
        // The setup is what the run was started with, so it can't change until it stops
        setupContent.setDisable(training);

        boolean hasBestBrain = latestResult != null;
        watchButton.setDisable(!hasBestBrain);
        giveToDesignButton.setDisable(!hasBestBrain || designedAgentSupplier.get() == null);
        saveButton.setDisable(!hasBestBrain);
    }

    private static double @NotNull [] toArray(@NotNull List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).toArray();
    }


    /*
     * Using the best brain:
     */

    private void watchBestBrain() {
        BrainTrainer.GenerationResult result = latestResult;
        TrainingRun run = currentRun;
        if (result == null || run == null) return;
        AgentData traineeWithBestBrain = BrainTrainer.createTrialAgent(run.trainee(), run.arenaPlan(), run.settings()).withBrain(result.bestBrain());
        List<WorldPlan.PlannedAgent> copies = Collections.nCopies(run.settings().copiesPerTrial(),
                new WorldPlan.PlannedAgent(traineeWithBestBrain, AgentBehavior.OWN_BRAIN));
        try {
            watchView.start(run.arenaPlan().withMoreAgents(copies));
            watchView.setWorldDescription("Generation " + result.generation() + "'s best brain");
            resultLabel.setText("");
        } catch (RuntimeException exception) {
            resultLabel.setText("Could not show the arena: " + MainMenuPane.describeError(exception));
        }
    }

    private void giveBestBrainToDesign() {
        BrainTrainer.GenerationResult result = latestResult;
        TrainingRun run = currentRun;
        if (result == null || run == null) return;
        String generationsText = (result.generation() == 1) ? "1 generation" : result.generation() + " generations";
        giveBrainToDesign.accept(result.bestBrain().copy(), "Trained for " + generationsText + ", starting from '" + run.traineeName() + "'");
        resultLabel.setText("Your design on the Agents page now has this brain. Save it there to keep it.");
    }

    private void saveBestToLibrary() {
        BrainTrainer.GenerationResult result = latestResult;
        TrainingRun run = currentRun;
        if (result == null || run == null) return;
        AgentData trainedAgent = run.trainee().withBrain(result.bestBrain().copy());
        if (AgentInspectorPane.saveToLibrary(trainedAgent, run.arenaPlan().foodTypes(), run.traineeName() + " (trained)")) {
            resultLabel.setText("Saved to the agent library.");
            onLibraryChanged.run();
        }
    }
}
