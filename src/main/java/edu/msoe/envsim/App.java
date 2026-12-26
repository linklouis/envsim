package edu.msoe.envsim;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.apputils.AgentInteractions;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.BuiltInTerrains;
import edu.msoe.envsim.utilities.apputils.FoodLibrary;
import edu.msoe.envsim.utilities.apputils.NewGameSetup;
import edu.msoe.envsim.utilities.apputils.StartingFood;
import edu.msoe.envsim.utilities.apputils.TerrainLibrary;
import edu.msoe.envsim.utilities.apputils.ui.common.*;
import edu.msoe.envsim.utilities.apputils.ui.game.*;
import edu.msoe.envsim.utilities.apputils.ui.inspector.*;
import edu.msoe.envsim.utilities.apputils.ui.lab.*;
import edu.msoe.envsim.utilities.apputils.ui.menu.*;
import edu.msoe.envsim.utilities.apputils.ui.terrain.*;
import edu.msoe.envsim.utilities.apputils.GameSnapshot;
import edu.msoe.envsim.utilities.simutils.TerrainGrid;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import edu.msoe.envsim.utilities.other.Vector;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

public class App extends Application {
    private static final int INITIAL_AGENT_COUNT = 12000;
    private static final int INITIAL_FOOD_COUNT = 5500;
    /** Ctrl on Windows and Linux, Cmd on Mac. */
    private static final KeyCombination QUICK_SAVE_SHORTCUT = new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN);

    private Environment environment;
    private boolean debugMode = false;

    private TelemetryPanel telemetryPanel;

    private MainMenuPane mainMenuPane;
    /** Whether the player has started a game yet. Decides if the main menu offers Resume. */
    private boolean gameStarted = false;
    /** The save file the current game was last saved to or loaded from, which a quick save writes over. {@code null} if it has neither. */
    private File currentSaveFile = null;
    /**
     * How far a game had got at one moment
     *
     * @param playerChangeCount See {@link Environment#getPlayerChangeCount()}
     */
    private record GameMoment(int tick, int playerChangeCount) {
    }

    /** How far the current game had got when it was last saved or loaded, or {@code null} if it has never been saved. */
    private GameMoment savedMoment = null;
    /** Whether the game is being saved because the player is leaving it, so they can't leave it a second time meanwhile. */
    private boolean leavingAfterSave = false;
    /** Whether a save is still being written, so double-tapping or holding the quick save shortcut can't start overlapping writes to one file. */
    private boolean saveInProgress = false;
    /** The newest save. Each save waits for the one before it to finish, so two saves can never write the same file at once. */
    private CompletableFuture<Void> latestSave = CompletableFuture.completedFuture(null);
    /** Whether the player has asked to quit, so a second request while a save is being finished doesn't start over. */
    private boolean quitRequested = false;

    private ControlPanel controlPanel;

    /** Everything the player can do to agents: feeding, cloning, highlighting a species, selecting an area, and so on */
    private AgentInteractions agentInteractions;

    private AgentEditorPane agentEditorPane;

    private StatsPane statsPane;

    private TerrainEditorPane terrainEditorPane;
    private LabPane labPane;

    /** Shown when the last agent has died. */
    private ExtinctionPane extinctionPane;

    /** Confirms things that have no window of their own, such as a quick save. */
    private ToastLabel toastLabel;

    /** Covers everything while a new world is being created. */
    private LoadingPane loadingPane;

    /** The area of the world the app starts with, which the initial agent and food counts are meant for. */
    private double defaultWorldArea;

    @Override
    public void start(@NotNull Stage stage) {
        int viewWidth = 1080;
        int viewHeight = 720;

        AgentInspectorPane inspectorPane = new AgentInspectorPane(() -> environment.clearSelectedAgent(), agent -> environment.goToAgent(agent),
                () -> environment.stopFollowing(), agent -> environment.killAgent(agent), this::goToAgentFromInspector);
        StackPane.setAlignment(inspectorPane, Pos.TOP_RIGHT);
        StackPane.setMargin(inspectorPane, new Insets(15));
        inspectorPane.maximumHeightLimitProperty().bind(stage.heightProperty().subtract(80));

        // Environment must exist before the menu is built, since the sim speed slider pushes its value into it
        setupEnvironment(viewWidth, viewHeight, inspectorPane);

        // Layer Controls over Canvas using StackPane
        StackPane gamePane = new StackPane();
        agentInteractions = new AgentInteractions(environment);
        agentEditorPane = new AgentEditorPane(gamePane, environment, agentInteractions);
        controlPanel = new ControlPanel(stage, gamePane, environment, agentInteractions, createLabOpener(), this::showMainMenu, this::showStats,
                message -> toastLabel.show(message));
        inspectorPane.setAgentActions(new InspectorAgentActions(agentInteractions, agentEditorPane, message -> toastLabel.show(message)).create());
        environment.setOnTerrainTypesChanged(controlPanel::rebuildTerrainPalette);
        GroupSelectionPane groupSelectionPane = new GroupSelectionPane(agentInteractions);
        SpeciesHighlightBanner speciesHighlightBanner = new SpeciesHighlightBanner(agentInteractions);

        StackPane.setAlignment(environment, Pos.TOP_LEFT);
        toastLabel = new ToastLabel();
        extinctionPane = new ExtinctionPane(createExtinctionActions());
        environment.setOnEveryAgentDied(this::showExtinction);
        gamePane.getChildren().addAll(environment, controlPanel, inspectorPane, groupSelectionPane, speciesHighlightBanner, extinctionPane, toastLabel);
        loadingPane = new LoadingPane(gamePane);

        // The world is only populated once the player starts a new game. Until then the menu covers everything.
        mainMenuPane = new MainMenuPane(gamePane, environment, new MainMenuPane.Actions() {
            @Override
            public void startNewGame(@NotNull File terrainFile, @NotNull NewGameSetup setup) {
                leaveGameAfterAsking("Save your game before starting a new one?", () -> App.this.startNewGame(terrainFile, setup));
            }

            @Override
            public int countStartingAgents(@NotNull TerrainGrid.Size terrainSize, int agentPercentage) {
                double worldArea = (double) terrainSize.width() * terrainSize.height()
                        * Environment.TERRAIN_RESOLUTION_RATIO * Environment.TERRAIN_RESOLUTION_RATIO;
                return App.this.countStartingAgents(worldArea, agentPercentage);
            }

            @Override
            public @NotNull CompletableFuture<Void> saveGame(@NotNull File saveFile) {
                return App.this.saveGame(saveFile);
            }

            @Override
            public @NotNull CompletableFuture<Void> loadGame(@NotNull File saveFile) {
                return App.this.loadGame(saveFile);
            }

            @Override
            public void leaveGameToLoad(@NotNull File saveFile, @NotNull Runnable leave) {
                App.this.leaveGameToLoad(saveFile, leave);
            }

            @Override
            public void openTerrainEditor(@Nullable File terrainFile) {
                terrainEditorPane.open(terrainFile);
            }

            @Override
            public void openLab() {
                labPane.open(gameStarted);
            }

            @Override
            public void showMessage(@NotNull String message) {
                toastLabel.show(message);
            }

            @Override
            public void onSaveDeleted(@NotNull File saveFile) {
                // Otherwise the next quick save would quietly write the deleted save back
                if (saveFile.equals(currentSaveFile)) {
                    currentSaveFile = null;
                    savedMoment = null;
                }
            }

            @Override
            public void quit() {
                App.this.quit();
            }
        });
        statsPane = new StatsPane(gamePane, environment.getStatsRecorder(), this::goToAgentFromStats);
        labPane = new LabPane(gamePane, environment, agentInteractions, new LabPane.Actions() {
            @Override
            public void openTerrainEditor(@Nullable File terrainFile) {
                terrainEditorPane.open(terrainFile);
            }

            @Override
            public void onAgentLibraryChanged() {
                controlPanel.refreshAgentLibrary();
            }
        });
        // Agents can be spawned from the Lab, which brings a world whose agents had all died back to life
        labPane.parentProperty().addListener((_, _, parent) -> {
            if (parent == null && !environment.getMobileEntities().isEmpty()) extinctionPane.hide();
        });
        terrainEditorPane = new TerrainEditorPane(gamePane, environment, savedTerrainFile -> {
            mainMenuPane.onTerrainEditorClosed(savedTerrainFile);
            labPane.onTerrainEditorClosed(savedTerrainFile);
        }, terrainToPlay -> {
            labPane.close();   // The editor can be opened from the Lab too, which would cover the menu
            mainMenuPane.openGameSetupPage(terrainToPlay, gameStarted);
        });
        mainMenuPane.open(false);

        setupDebugPane();

        VBox root  = new VBox();
        root.getChildren().addAll(telemetryPanel, gamePane);

        Scene scene = new Scene(root, viewWidth, viewHeight);
        scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("style.css")).toExternalForm());
        stage.setScene(scene);
        // The world fills the window's content, under the debug bar while it's showing. The window's own size includes
        // its title bar and borders, which left the bottom of the world hanging off the screen.
        environment.widthProperty().bind(scene.widthProperty());
        environment.heightProperty().bind(scene.heightProperty().subtract(
                Bindings.when(telemetryPanel.managedProperty()).then(telemetryPanel.heightProperty()).otherwise(0)));
        stage.setTitle("MicroLife");
        stage.setOnCloseRequest(event -> {
            event.consume();   // quit() closes the window itself, once it is safe to
            quit();
        });
        stage.show();

        setupKeyboardInputs(scene, environment);
        setupClickAwayClose(scene, controlPanel, inspectorPane, agentEditorPane);

        // The view was fit to the old window size, so fit it to the new one, unless the camera is following an agent.
        // Run later, so the window has its new size by the time the camera is fit to it.
        stage.maximizedProperty().addListener((_, _, _) -> Platform.runLater(() -> {
            if (!environment.isFollowingSelected()) environment.fitWorldInView();
        }));
    }

    /**
     * Replaces the current world with a fresh one on the given terrain and starts the simulation.
     * The agents and food are created in the background behind a loading screen, so the window doesn't freeze.
     *
     * @param setup How many agents and how much food the player wants it to start with, and so on
     */
    private void startNewGame(@NotNull File terrainFile, @NotNull NewGameSetup setup) {
        // Before the library is read, so terrain types added from this terrain are the library's for this game
        TerrainTypeImports.offerToAddToLibrary(terrainFile);
        List<Food.FoodType> foodTypes;
        try {
            foodTypes = FoodLibrary.load();
        } catch (IOException exception) {
            showErrorPopup("Could Not Read Foods", "The food library couldn't be read, so this game uses the built-in foods.",
                    exception.getMessage());
            foodTypes = Food.BUILT_IN_FOOD_TYPES;
        }
        List<TerrainType> terrainTypes;
        try {
            terrainTypes = TerrainLibrary.load();
        } catch (IOException exception) {
            showErrorPopup("Could Not Read Terrain Types", "The terrain library couldn't be read, so this game uses the built-in terrain types.",
                    exception.getMessage());
            terrainTypes = TerrainType.BUILT_IN_TERRAIN_TYPES;
        }

        FrozenTraits frozenTraits = setup.getFrozenTraitsFor(foodTypes);
        CompletableFuture<Void> worldCreation;
        try {
            worldCreation = environment.startNewWorldInBackground(terrainFile, foodTypes, terrainTypes, () -> {
                // The starting counts are for the default world, so a bigger or smaller world gets proportionally more or fewer
                Vector worldSize = environment.getSize();
                double worldArea = worldSize.x() * worldSize.y();
                int initialAgentCount = countStartingAgents(worldArea, setup.agentPercentage());
                // Poor ground starts with less food, so an all-desert world isn't handed a feast
                double foodGrowingCapacity = environment.calculateFoodGrowingCapacityShare(Environment.FULL_FOOD_TILE_HABITAT_WEIGHT);
                int initialFoodCount = (int) Math.round(INITIAL_FOOD_COUNT * worldArea / defaultWorldArea * foodGrowingCapacity * setup.foodPercentage() / 100);

                environment.setGloballyFrozenTraits(frozenTraits);
                environment.getDifficulty().startWithOptions(setup.difficultyOptions());
                environment.setCrowdingHurts(setup.crowdingHurts());
                createRandomAgents(initialAgentCount, setup);
                StartingFood.plant(environment, initialFoodCount);
            });
        } catch (Exception exception) {
            showErrorPopup("Could Not Start Game", "Could not load the selected terrain.", exception.getMessage());
            return;
        }

        loadingPane.show("Creating the world...");
        worldCreation.whenCompleteAsync((_, error) -> {
            loadingPane.hide();
            if (error != null) {
                // The old world was already cleared away by then, so there is nothing to resume
                gameStarted = false;
                showErrorPopup("Could Not Start Game", "Something went wrong while creating the world.",
                        MainMenuPane.describeError(error));
                return;
            }

            gameStarted = true;
            currentSaveFile = null;
            savedMoment = null;
            agentInteractions.reset();
            extinctionPane.hide();
            controlPanel.setOpen(false);
            mainMenuPane.close();
            environment.fitWorldInView();
            environment.startSimulation();
        }, Platform::runLater);
    }

    private void createRandomAgents(int agentCount, @NotNull NewGameSetup setup) {
        for (int agentIndex = 0; agentIndex < agentCount; agentIndex++) {
            Color randomColor = Color.color(Math.random(), Math.random(), Math.random());
            new Agent(setup.pickRandomAgentSize(), randomColor, environment);
        }
    }

    /**
     * @param worldArea       How big the world is, in square world units
     * @param agentPercentage How many agents the player wants, as a percentage of the usual number
     * @return How many agents a new game starts with, which is always at least one
     */
    private int countStartingAgents(double worldArea, int agentPercentage) {
        return Math.max(1, (int) Math.round(INITIAL_AGENT_COUNT * worldArea / defaultWorldArea * agentPercentage / 100));
    }

    /**
     * Captures the game right now, which is quick and has to happen here, and writes it to disk in the background.
     * The game isn't affected while the file is being written. A save made while another is still being written waits for it.
     */
    private @NotNull CompletableFuture<Void> saveGame(@NotNull File saveFile) {
        GameSnapshot snapshot = environment.captureSnapshot();
        saveInProgress = true;
        GameMoment momentSavedBefore = savedMoment;
        savedMoment = new GameMoment(snapshot.header().tick(), environment.getPlayerChangeCount());
        CompletableFuture<Void> thisSave = latestSave
                .exceptionally(_ -> null)   // A save that failed shouldn't stop the next one
                .thenRunAsync(() -> {
                    try {
                        GameSnapshot.write(snapshot, saveFile);
                    } catch (IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                });
        latestSave = thisSave;
        return thisSave.whenCompleteAsync((_, error) -> {
            if (latestSave == thisSave) saveInProgress = false;
            if (error == null) {
                currentSaveFile = saveFile;
            } else {
                savedMoment = momentSavedBefore;
            }
        }, Platform::runLater);
    }

    private boolean hasUnsavedProgress() {
        return gameStarted && !getCurrentMoment().equals(savedMoment);
    }

    private @NotNull GameMoment getCurrentMoment() {
        return new GameMoment(environment.getCurrentTick(), environment.getPlayerChangeCount());
    }

    /**
     * Runs {@code leave}, which ends the current game. If the game has progress that isn't saved, this asks the player
     * whether to save it first, and they can still change their mind and stay.
     */
    private void leaveGameAfterAsking(@NotNull String question, @NotNull Runnable leave) {
        if (leavingAfterSave) return;
        if (!hasUnsavedProgress()) {
            leave.run();
            return;
        }

        File saveFile = (currentSaveFile != null) ? currentSaveFile : MainMenuPane.createFileForNewSave();
        String saveName = MainMenuPane.displayNameOf(saveFile);
        String whatSavingDoes = (currentSaveFile != null)
                ? "Your progress since the last save will be lost if you don't. Saving writes over '" + saveName + "'."
                : "This game has never been saved, and will be lost if you don't. It is saved as '" + saveName + "'.";
        switch (Popups.askToSave("Unsaved Game", question, whatSavingDoes)) {
            case SAVE -> saveThenLeave(saveFile, leave);
            case DONT_SAVE -> leave.run();
            case CANCEL -> {
            }
        }
    }

    private void saveThenLeave(@NotNull File saveFile, @NotNull Runnable leave) {
        leavingAfterSave = true;
        loadingPane.show("Saving the game...");
        saveGame(saveFile).whenCompleteAsync((_, error) -> {
            leavingAfterSave = false;
            loadingPane.hide();
            if (error == null) {
                leave.run();
            } else {
                showErrorPopup("Save Failed", "Could not save the game, so you are still in it.", MainMenuPane.describeError(error));
            }
        }, Platform::runLater);
    }

    /**
     * Going back to the save the current game came from is how a player undoes what happened since, so saving over it
     * first is never what they want then.
     */
    private void leaveGameToLoad(@NotNull File saveFile, @NotNull Runnable leave) {
        if (!saveFile.equals(currentSaveFile) || !hasUnsavedProgress()) {
            leaveGameAfterAsking("Save your game before loading another?", leave);
            return;
        }

        boolean confirmed = Popups.confirm("Load Game", "Go back to '" + MainMenuPane.displayNameOf(saveFile) + "'?",
                "Your progress since that save will be lost.");
        if (confirmed) leave.run();
    }

    /**
     * Saves over the file this game was last saved to or loaded from.
     * A game with neither opens the Save Game page instead, so it can be named.
     */
    private void quickSave() {
        if (saveInProgress) return;

        if (currentSaveFile == null) {
            statsPane.close();
            controlPanel.setOpen(false);
            mainMenuPane.openSavePage();
            return;
        }

        File saveFile = currentSaveFile;
        saveGame(saveFile).whenCompleteAsync((_, error) -> {
            if (error == null) {
                toastLabel.show("Saved '" + MainMenuPane.displayNameOf(saveFile) + "'");
            } else {
                showErrorPopup("Save Failed", "Could not save the game.", MainMenuPane.describeError(error));
            }
        }, Platform::runLater);
    }

    /**
     * Reads the save in the background, then swaps it in on the JavaFX thread.
     * If anything goes wrong the current game is left as it was and the returned future fails.
     */
    private @NotNull CompletableFuture<Void> loadGame(@NotNull File saveFile) {
        return CompletableFuture
                .supplyAsync(() -> {
                    try {
                        return GameSnapshot.read(saveFile, Agent.getExpectedBrainInputCount());
                    } catch (IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                })
                .thenAcceptAsync(snapshot -> {
                    environment.loadSnapshot(snapshot);
                    agentInteractions.reset();
                    extinctionPane.hide();
                    gameStarted = true;
                    currentSaveFile = saveFile;
                    savedMoment = getCurrentMoment();
                    controlPanel.setOpen(false);
                    mainMenuPane.close();
                    environment.startSimulation();
                }, Platform::runLater);
    }

    private void showMainMenu() {
        controlPanel.setOpen(false);
        mainMenuPane.open(gameStarted);
    }

    /**
     * What the in-game menu and the agent library use to open the Lab. The menu is closed first, since the Lab covers it.
     */
    private @NotNull ControlPanel.LabOpener createLabOpener() {
        return new ControlPanel.LabOpener() {
            @Override
            public void openLab() {
                controlPanel.setOpen(false);
                labPane.open(gameStarted);
            }

            @Override
            public void openLabForNewAgent() {
                controlPanel.setOpen(false);
                labPane.openForNewAgent(gameStarted);
            }

            @Override
            public void openLabForAgentFile(@NotNull File agentFile) {
                controlPanel.setOpen(false);
                labPane.openForAgentFile(agentFile, gameStarted);
            }
        };
    }

    private void showStats() {
        controlPanel.setOpen(false);
        statsPane.open();
    }

    /**
     * Closes the stats screen and takes the player to {@code agent}, with the inspector open on it.
     */
    private void goToAgentFromStats(@NotNull Agent agent) {
        if (!agent.isAlive()) return;

        statsPane.close();
        environment.selectAgent(agent);
        environment.goToAgent(agent);
    }

    /**
     * Selects {@code agent} and follows it, so the inspector moves on to it.
     */
    private void goToAgentFromInspector(@NotNull Agent agent) {
        environment.selectAgent(agent);
        environment.goToAgent(agent);
    }

    /**
     * Tells the player that nobody is left, with the world paused behind it.
     */
    private void showExtinction(int extinctionTick) {
        // A new game can have been started, or an agent spawned, since the simulation thread noticed
        if (!environment.getMobileEntities().isEmpty()) return;
        environment.pauseSimulation();
        extinctionPane.show(extinctionTick, environment.getStatsRecorder().getSamples());
    }

    private @NotNull ExtinctionPane.Actions createExtinctionActions() {
        return new ExtinctionPane.Actions() {
            @Override
            public void addNewAgents() {
                App.this.addNewAgents();
            }

            @Override
            public void keepWatching() {
                extinctionPane.hide();
                environment.startSimulation();
            }

            @Override
            public void openStats() {
                showStats();
            }

            @Override
            public void openMainMenu() {
                showMainMenu();
            }
        };
    }

    /**
     * Puts new random agents into a world whose agents have all died, with the numbers and sizes last picked for a new game.
     */
    private void addNewAgents() {
        NewGameSetup setup = AppSettings.getNewGameSetup();
        Vector worldSize = environment.getSize();
        int agentCount = countStartingAgents(worldSize.x() * worldSize.y(), setup.agentPercentage());
        environment.clearSelectedAgent();
        loadingPane.show("Adding new agents...");
        CompletableFuture
                .runAsync(() -> environment.startLifeOver(() -> createRandomAgents(agentCount, setup)))
                .whenCompleteAsync((_, error) -> {
                    loadingPane.hide();
                    if (error != null) {
                        showErrorPopup("Could Not Add Agents", "Something went wrong while making the new agents.", MainMenuPane.describeError(error));
                        return;
                    }
                    extinctionPane.hide();
                    environment.startSimulation();
                }, Platform::runLater);
    }

    private void quit() {
        if (quitRequested) return;
        leaveGameAfterAsking("Save your game before quitting?", this::finishSavingAndExit);
    }

    private void finishSavingAndExit() {
        quitRequested = true;

        // A save is written on another thread, so exiting now would lose the new save and leave a half-written temporary file behind
        if (saveInProgress) {
            loadingPane.show("Finishing the save...");
            latestSave.whenCompleteAsync((_, error) -> {
                if (error == null) {
                    exitApplication();
                } else {
                    // Whatever started the save tells the player what went wrong
                    loadingPane.hide();
                    quitRequested = false;
                }
            }, Platform::runLater);
        } else {
            exitApplication();
        }
    }

    private void exitApplication() {
        Platform.exit();
        System.exit(0);
    }

    private void setupDebugPane() {
        telemetryPanel = new TelemetryPanel(environment);
        toggleDebugMode(debugMode);
    }

    /**
     * Closes the menu when the user clicks anywhere outside of it. Clicks on the menu itself (including the
     * hamburger button) and on the agent inspector are ignored. The click is not consumed, so it still
     * reaches whatever was clicked (selecting an agent, panning, etc.).
     * <p>
     * In edit mode the panel stays open, since clicking the canvas there paints terrain and the editor
     * controls need to stay reachable.
     */
    private void setupClickAwayClose(@NotNull Scene scene, @NotNull Node menuLayer, @NotNull Node inspectorPane,
                                     @NotNull Node agentEditor) {
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (!controlPanel.isOpen() || controlPanel.isEditing()) return;

            Object target = event.getTarget();
            // The agent editor is opened from the agent library, which should still be there when it is closed
            if (target instanceof Node node
                    && !isWithin(node, menuLayer)
                    && !isWithin(node, inspectorPane)
                    && !isWithin(node, agentEditor)) {
                controlPanel.setOpen(false);
            }
        });
    }

    private static boolean isWithin(Node node, Node container) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (n == container) return true;
        }
        return false;
    }

    private void setupKeyboardInputs(@NotNull Scene scene, Environment environment) {
        scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            // Nothing can be used while a world is being created
            if (loadingPane.isShowing()) {
                event.consume();
                return;
            }

            // The agent editor covers the world and has boxes to type in, so only Escape (which closes it) does anything while it is open
            if (agentEditorPane.isShowing()) {
                if (event.getCode() == KeyCode.ESCAPE) {
                    agentEditorPane.close();
                    event.consume();
                }
                return;
            }

            // Escape stops picking where to move an agent, before it does anything else
            if (event.getCode() == KeyCode.ESCAPE && agentInteractions.isMovingAnAgent()) {
                agentInteractions.cancelMoving();
                event.consume();
                return;
            }

            // The Environment Manager covers the world, so only Escape (which closes it) does anything while it is open
            if (controlPanel.isEnvironmentManagerShowing()) {
                if (event.getCode() == KeyCode.ESCAPE) {
                    controlPanel.closeEnvironmentManager();
                    event.consume();
                }
                return;
            }

            // The Lab covers everything and has boxes to type in, so only Escape (which goes back or closes it), and Space and K
            // (which pause its worlds and kill agents in them) do anything while it is open, unless the terrain editor is open on top of it
            if (labPane.isShowing() && !terrainEditorPane.isShowing()) {
                boolean typing = scene.getFocusOwner() instanceof TextInputControl;
                if (event.getCode() == KeyCode.ESCAPE) {
                    labPane.onEscapePressed();
                    event.consume();
                } else if (event.getCode() == KeyCode.SPACE && !typing && labPane.onSpacePressed()) {
                    event.consume();
                } else if (event.getCode() == KeyCode.K && !typing && labPane.onKillPressed()) {
                    event.consume();
                }
                return;
            }

            if (event.getCode() == KeyCode.ESCAPE) {
                if (terrainEditorPane.isShowing()) {
                    terrainEditorPane.onEscapePressed();
                } else if (statsPane.isShowing()) {
                    statsPane.close();
                } else if (mainMenuPane.isShowing()) {
                    mainMenuPane.onEscapePressed();
                } else {
                    showMainMenu();
                }
                event.consume();
                return;
            }
            // The terrain editor covers the menu, so it gets the keys instead of the menu or the world
            if (terrainEditorPane.isShowing()) {
                terrainEditorPane.onKeyPressed(event);
                return;
            }

            // The game's hotkeys shouldn't fire on the world hiding behind the menu
            if (mainMenuPane.isShowing()) {
                if (event.getCode() == KeyCode.ENTER) {
                    mainMenuPane.onEnterPressed();
                }
                return;
            }

            // Checked before the S hotkeys below, so saving doesn't also open or close the stats screen
            if (QUICK_SAVE_SHORTCUT.match(event)) {
                quickSave();
                event.consume();
                return;
            }

            // The stats screen covers the world too, so only the keys that make sense while reading it work
            if (statsPane.isShowing()) {
                if (event.getCode() == KeyCode.S) {
                    statsPane.close();
                    event.consume();
                } else if (event.getCode() == KeyCode.SPACE) {
                    environment.toggleSimulation();
                    event.consume();
                }
                return;
            }

            // This covers the world too. Space carries on without agents, and Escape opens the menu like it always does.
            if (extinctionPane.isShowing()) {
                if (event.getCode() == KeyCode.SPACE) {
                    extinctionPane.hide();
                    environment.startSimulation();
                    event.consume();
                } else if (event.getCode() == KeyCode.S) {
                    showStats();
                    event.consume();
                }
                return;
            }

            // Typing in a text field shouldn't also trigger the hotkeys
            if (scene.getFocusOwner() instanceof TextInputControl) return;

            if (environment.isEditMode() && TerrainEditorPane.UNDO_SHORTCUT.match(event)) {
                controlPanel.undoTerrainEdit();
                event.consume();
                return;
            }
            if (environment.isEditMode() && TerrainEditorPane.isRedo(event)) {
                controlPanel.redoTerrainEdit();
                event.consume();
                return;
            }

            switch (event.getCode()) {
                case KeyCode.HOME -> {
                    toggleDebugMode();
                    event.consume();
                }
                case KeyCode.SPACE -> {
                    environment.toggleSimulation();
                    event.consume();
                }
                case KeyCode.E -> {
                    environment.toggleEditMode();
                    event.consume();
                }
                case KeyCode.R -> {
                    controlPanel.toggleSpeedPreset();
                    event.consume();
                }
                case KeyCode.S -> {
                    showStats();
                    event.consume();
                }
                case KeyCode.C -> {
                    environment.fitWorldInView();
                    event.consume();
                }
                case KeyCode.K -> {
                    Agent selectedAgent = environment.getSelectedAgent();
                    if (selectedAgent != null && selectedAgent.isAlive()) {
                        environment.killAgent(selectedAgent);
                        event.consume();
                    } else if (agentInteractions.hasGroupSelection()) {
                        agentInteractions.killGroupSelection();
                        event.consume();
                    }
                }
                case KeyCode.DIGIT1 -> selectTerrainWithHotkey(event, 0);
                case KeyCode.DIGIT2 -> selectTerrainWithHotkey(event, 1);
                case KeyCode.DIGIT3 -> selectTerrainWithHotkey(event, 2);
                case KeyCode.DIGIT4 -> selectTerrainWithHotkey(event, 3);
                case KeyCode.DIGIT5 -> selectTerrainWithHotkey(event, 4);
                case KeyCode.DIGIT6 -> selectTerrainWithHotkey(event, 5);
                case KeyCode.DIGIT7 -> selectTerrainWithHotkey(event, 6);
                case KeyCode.DIGIT8 -> selectTerrainWithHotkey(event, 7);
                case KeyCode.DIGIT9 -> selectTerrainWithHotkey(event, 8);
                case KeyCode.DIGIT0 -> selectTerrainWithHotkey(event, 9);
                case KeyCode.OPEN_BRACKET -> adjustBrushWithHotkey(event, -1);
                case KeyCode.CLOSE_BRACKET -> adjustBrushWithHotkey(event, 1);
            }
        });
    }

    /**
     * While editing terrain, the number keys pick the terrain in the order the palette lists them.
     */
    private void selectTerrainWithHotkey(@NotNull javafx.scene.input.KeyEvent event, int terrainIndex) {
        if (!environment.isEditMode() || terrainIndex >= environment.getTerrainTypes().size()) return;
        controlPanel.selectTerrain(environment.getTerrainTypes().get(terrainIndex));
        event.consume();
    }

    /**
     * While editing terrain, the bracket keys make the brush smaller and bigger.
     */
    private void adjustBrushWithHotkey(@NotNull javafx.scene.input.KeyEvent event, int delta) {
        if (!environment.isEditMode()) return;
        controlPanel.adjustBrushSize(delta);
        event.consume();
    }

    private void setupEnvironment(int viewWidth, int viewHeight, AgentInspectorPane inspectorPane) {
        Rectangle2D screenBounds = Screen.getPrimary().getVisualBounds();
        double aspectRatio = screenBounds.getHeight() / screenBounds.getWidth();
        int worldWidth = (int) (7000 * 9.0);
        int worldHeight = (int) (worldWidth * aspectRatio);
        double zoom = screenBounds.getWidth() / worldWidth;
        defaultWorldArea = (double) worldWidth * worldHeight;

        BuiltInTerrains.write(worldWidth, worldHeight);

        // The control panel hides the editor tools when leaving edit mode, and shows them (and opens) when entering it
        Runnable onSimModeStart = () -> {
            if (controlPanel != null) controlPanel.onModeChanged(false);
        };
        Runnable onEditModeStart = () -> {
            if (controlPanel != null) controlPanel.onModeChanged(true);
        };

        environment = new Environment(viewWidth, viewHeight, worldWidth, worldHeight, zoom, debugMode,
                onSimModeStart, onEditModeStart,
                () -> {
                    if (telemetryPanel != null) {
                        telemetryPanel.updateMetrics();
                    }
                },
                agent -> {
                    if (agent != null) {
                        // A single agent's inspector takes the place of the group's panel
                        if (agentInteractions != null && agentInteractions.hasGroupSelection()) agentInteractions.clearGroupSelection();
                        inspectorPane.showAgent(agent, environment.isFollowingSelected());
                    } else {
                        inspectorPane.hide(); // Clicked empty space
                    }
                }
        );
        environment.setOnSimulationFailed(error -> showErrorPopup("Simulation Stopped",
                "Something went wrong, so the simulation was paused. Saving the game now may still work.",
                MainMenuPane.describeError(error)));
    }

    private void showErrorPopup(String titleText, String headerText, String contentText) {
        Popups.showError(titleText, headerText, contentText);
    }

    private void toggleDebugMode() {
        toggleDebugMode(!debugMode);
    }

    private void toggleDebugMode(boolean debugMode) {
        this.debugMode = debugMode;
        environment.setDebugMode(debugMode);
        if (telemetryPanel != null) {
            telemetryPanel.setVisible(debugMode);
            telemetryPanel.setManaged(debugMode);
        }
    }

    public TelemetryPanel getTelemetryPanel() {
        return telemetryPanel;
    }
}