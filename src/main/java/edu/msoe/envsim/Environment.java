package edu.msoe.envsim;

import edu.msoe.envsim.entities.*;
import edu.msoe.envsim.utilities.other.PopulationTrendTracker;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.Clock;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.apputils.GameSnapshot;
import edu.msoe.envsim.utilities.simutils.SpatialGrid;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.ui.terrain.TerrainBlendOverlay;
import edu.msoe.envsim.utilities.simutils.TerrainGrid;
import edu.msoe.envsim.utilities.apputils.stats.StatsRecorder;
import edu.msoe.envsim.utilities.simutils.TerrainPreset;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import edu.msoe.envsim.utilities.simutils.difficulty.Difficulty;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyControlMode;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyKnob;
import edu.msoe.envsim.utilities.simutils.difficulty.LearnedDifficultyController;
import edu.msoe.envsim.utilities.simutils.fertility.FertilityMap;
import edu.msoe.envsim.utilities.simutils.fertility.TerrainLookup;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

public class Environment extends Canvas {
    public static final int NUM_CELLS = 80;
    /**
     * The number of screen pixels per terrain pixel on each axis.
     */
    public static final int TERRAIN_RESOLUTION_RATIO = 20;
    /**
     * How much habitat weight a tile needs to count as holding a full share of food.
     * 2 is a grass tile, which grows carrots and raspberries, so a world of grass gets all of App's INITIAL_FOOD_COUNT.
     */
    public static final double FULL_FOOD_TILE_HABITAT_WEIGHT = 2.0;
    /**
     * Each region of the world (see {@link FertilityMap}) can hold at most one plant for every this many of its tiles
     * that can fully grow food, so the world as a whole can too.
     * At any world size, that is about one and a half times the food a new game starts with.
     */
    private static final double TILES_PER_PLANT_AT_MOST = 400;
    /**
     * How many new plants grow each tick in an empty world with fresh soil, as a share of the most food the world can hold.
     * Growth slows as the world fills up and as the soil gets used up, so an empty world gets most of the way full in a few thousand ticks.
     */
    private static final double NEW_PLANTS_PER_TICK_AS_SHARE_OF_MAXIMUM = 0.0005;
    /**
     * A new plant that lands in a region that is too full tries somewhere else, up to this many times in all.
     * If every try lands somewhere full, nearly the whole world is full, so it gives up.
     */
    private static final int MAX_PLANTING_ATTEMPTS = 10;
    /** The biggest any plant can grow. New plants start at nothing, so the static grid has to expect this from the start. */
    /**
     * Removing the dead checks every mobile entity against the ones that died. Checking against the queue they are in is
     * fastest for a few deaths, but from about this many on, copying them into a set first is faster, and much faster in a die-off.
     */
    private static final int SMALLEST_REMOVAL_WORTH_HASHING = 16;
    /** The terrains written by {@link #createDefaultEnvironments}, by name, in the order they are written */
    private static final Map<String, TerrainPreset> BUILT_IN_TERRAINS = new LinkedHashMap<>();

    static {
        BUILT_IN_TERRAINS.put("Standard", TerrainPreset.COAST);
        BUILT_IN_TERRAINS.put("Island", TerrainPreset.ISLAND);
        BUILT_IN_TERRAINS.put("Grassland", TerrainPreset.GRASSLAND);
    }

    /* Fertility overlay, drawn over the terrain in debug mode */
    /** The overlay is worked out again every this many ticks. It looks at every tile, so not every tick. */
    private static final int FERTILITY_OVERLAY_UPDATE_INTERVAL_TICKS = 200;
    /** Soil this close to its normal level isn't tinted at all, so only real hotspots and grazed patches stand out. */
    private static final double FERTILITY_OVERLAY_DEAD_ZONE = 0.05;
    /** A hotspot this many baselines above normal gets the strongest tint. */
    private static final double FERTILITY_OVERLAY_FULL_HOTSPOT = 2.0;
    /** The most opaque the tint gets, from 0 to 1, so the terrain still shows through. */
    private static final double FERTILITY_OVERLAY_MAX_OPACITY = 0.6;
    private static final int HOTSPOT_TINT_RGB = 0x3CFF5A;
    private static final int DEPLETED_TINT_RGB = 0xFF4040;

    /**
     * How far out the camera can zoom, as a share of the zoom that fits the whole world in the window.
     * 0.5 lets the world shrink to half the window, and no further, whatever size it is.
     */
    private static final double MIN_ZOOM_AS_SHARE_OF_WORLD_FIT = 0.5;
    private static final double MAX_ZOOM = 8.0;
    /** Going to an agent zooms in at least this far, so the agent is actually visible when you arrive. */
    private static final double GO_TO_AGENT_MIN_SCALE = 0.1;
    private static final long NANOS_PER_SECOND = 1_000_000_000L;
    /**
     * A frame is allowed to come this much sooner than the frame rate limit asks for, since frames don't arrive at
     * perfectly even intervals, and skipping one that is a hair early would halve the frame rate.
     */
    private static final long FRAME_TIME_TOLERANCE_NANOS = 2_000_000L;
    /** The tiles next to a tile, for the fill tool: right, left, down and up. */
    private static final int[] NEIGHBOUR_X_OFFSETS = {1, -1, 0, 0};
    private static final int[] NEIGHBOUR_Y_OFFSETS = {0, 0, 1, -1};
    /** The agents' average radius as of the last tick, which the size difficulty steers */
    private double averageSize = 0;
    /**
     * The food types this game is played with. A food's position in this list is what agents' preferences, saves and
     * the food type brain input refer to it by. It only changes between games (see {@link #useFoodTypes}), since every
     * agent's preferences are sized to it.
     */
    private volatile List<Food.FoodType> foodTypes = Food.BUILT_IN_FOOD_TYPES;
    /**
     * The terrain types this game is played with, by ordinal. It only changes between games, or grows when a terrain
     * with terrain types the game doesn't have yet is loaded into it, so the tiles already painted never change type.
     */
    private volatile List<TerrainType> terrainTypes = TerrainType.BUILT_IN_TERRAIN_TYPES;
    /** How hard this world is right now. Every world has its own, so worlds running side by side don't share one. */
    private final Difficulty difficulty = new Difficulty();

    /**
     * Food and any other entity that never moves. Rebuilt only when something is added or removed.
     * Entities here must never grow beyond the radius they were registered with, or beyond {@link #largestPossibleFoodSize}.
     * Like the other fields that depend on the world's size, this isn't final, since {@link #resizeWorld} replaces it.
     */
    private SpatialGrid staticGrid;
    /** The biggest max size any of the game's food types can have. Changes with the game's food types. */
    private double largestPossibleFoodSize = calculateLargestPossibleFoodSize();
    /** All mobile entities. Rebuilt in bulk whenever positions or membership change. */
    private SpatialGrid agentGrid;
    private volatile boolean staticGridDirty = true;
    //    /** Only touched by the simulation thread. */
//    private boolean agentGridCurrent = false;
    private TerrainType[][] terrainData;
    private WritableImage terrainCacheImage;
    private PixelWriter terrainPixelWriter;
    /** Draws the blended edges between terrains over the plain terrain image, for the part of the world on screen */
    private final TerrainBlendOverlay terrainBlendOverlay = new TerrainBlendOverlay(() -> {
        // The world is redrawn every frame, so the new picture shows up on its own
    });
    /** The tiles that have changed since the image was last brought up to date. Empty when the last is before the first. */
    private int changedTilesFirstX = Integer.MAX_VALUE;
    private int changedTilesFirstY = Integer.MAX_VALUE;
    private int changedTilesLastX = -1;
    private int changedTilesLastY = -1;
    /** The game's terrain types, by ordinal, for the hot lookups. Changes with them, see {@link #useTerrainTypes}. */
    private volatile TerrainType[] terrainTypesByOrdinal = terrainTypes.toArray(TerrainType[]::new);
    /** Traits no agent's children get changed, on top of each agent's own freezes. Lifted when a new game starts. */
    private volatile FrozenTraits globallyFrozenTraits = FrozenTraits.NONE;
    /** Called on the JavaFX thread whenever the game's terrain types change, so the brushes can follow */
    private @Nullable Runnable onTerrainTypesChanged = null;

    /** Made again whenever the game's food types change, since it sizes itself to them. See {@link #useFoodTypes}. */
    private FertilityMap fertilityMap = createFertilityMap();
    private final TerrainLookup terrainLookup = (tileX, tileY) -> terrainData[tileX][tileY];
    private boolean terrainEditedSinceFertilityUpdate = false;

    private int terrainWidthInTiles;
    private int terrainHeightInTiles;
    /** One byte per tile, {@code terrainOrdinalGrid[x * terrainHeightInTiles + y]}. A compact copy of terrainData for the hot lookups. */
    private byte[] terrainOrdinalGrid;

    private final List<MobileEntity> mobileEntities = new CopyOnWriteArrayList<>();
    private final Queue<MobileEntity> pendingMobileEntities = new ConcurrentLinkedQueue<>();
    /**
     * Things the player asked for that change the world, waiting for the simulation thread to do them at the start of
     * its next step, see {@link #callOnSimulationThread}.
     */
    private final Queue<Runnable> pendingSimulationTasks = new ConcurrentLinkedQueue<>();
    /** Agents the player asked to kill while the simulation runs. The simulation thread kills them, see {@link #killAgent}. */
    private final Queue<Agent> pendingAgentKills = new ConcurrentLinkedQueue<>();
    private final Queue<MobileEntity> mobileEntitiesToRemove = new ConcurrentLinkedQueue<>();

    /** Drawn from on the JavaFX thread, so changes are made in bulk, once per tick (see {@link #flushPendingStationaryEntities}). */
    private final List<StationaryEntity> stationaryEntities = new CopyOnWriteArrayList<>();
    /** Food planted since the last flush. Only touched while holding {@link #pauseLock}. */
    private final List<StationaryEntity> pendingStationaryEntities = new ArrayList<>();
    /** Food eaten down to nothing this tick. Removed in one go by {@link #removeEatenFood}. */
    private final Queue<StationaryEntity> stationaryEntitiesToRemove = new ConcurrentLinkedQueue<>();
    /** The most food this world can hold. See {@link #updateFoodLimits}. */
    private int maximumFoodCount = 0;
    /** How much room food had to grow when the soil was fresh, which the soil is compared with to see how good it is now. */
    private double freshSoilSpawnWeight = 0;
    /** Plants that are due to grow but don't add up to a whole one yet. */
    private double plantsOwed = 0;
    /** How good the soil was at the last growth step, compared with fresh soil. Shown in the telemetry. */
    private volatile double latestSoilQuality = Double.NaN;

    /**
     * One ARGB color per tile, row by row, showing how far each tile's soil is from its normal level.
     * Written by the simulation thread (see {@link #updateFertilityOverlayPixels}), drawn by the JavaFX thread.
     * {@code null} until debug mode has been on during a game.
     */
    private volatile int @Nullable [] fertilityOverlayPixels = null;
    private volatile int fertilityOverlayWidthInTiles = 0;
    private volatile int fertilityOverlayHeightInTiles = 0;
    /** Goes up every time the pixels are rewritten, so the JavaFX thread only copies them into the image when they've changed. */
    private volatile int fertilityOverlayVersion = 0;
    /** Only touched by the JavaFX thread. */
    private @Nullable WritableImage fertilityOverlayImage = null;
    private int fertilityOverlayVersionDrawn = -1;

    /** Keeps the history the stats screen draws. Fed by the simulation thread, read by the JavaFX thread. */
    private final StatsRecorder statsRecorder = new StatsRecorder(difficulty);

    /** Moves the difficulty knobs as the game runs, or leaves that to {@link Difficulty#update} if the settings say so. */
    private final LearnedDifficultyController difficultyController;
    /** Whether the difficulty stays where it was put, instead of annealing as the game goes on. See {@link #setDifficultyHeld}. */
    private volatile boolean difficultyHeld = false;

    /** The number of species in the newest stats sample, or NaN if there isn't one yet. Only asked for when the controller decides. */
    private final DoubleSupplier speciesCountSupplier = () -> {
        StatsRecorder.Census census = statsRecorder.getLatestCensus();
        return (census != null) ? census.sample().speciesCount() : Double.NaN;
    };

    /** The share of the population of the largest species in the newest stats sample, or NaN if there isn't one yet. Only asked for when the controller decides. */
    private final DoubleSupplier largestSpeciesShareSupplier = () -> {
        StatsRecorder.Census census = statsRecorder.getLatestCensus();
        return (census != null) ? census.sample().largestSpeciesShare() : Double.NaN;
    };

    /** Volatile, since the simulation thread checks it to know whether to keep the fertility overlay up to date. */
    private volatile boolean debugMode;

    private final GraphicsContext gc;
    private final Clock simClock;
    private final Clock graphicsClock;
    private final AnimationTimer graphicsTimer = new AnimationTimer() {
        @Override
        public void handle(long now) {
            // The timer goes off for every frame JavaFX can draw, so a lower frame rate is made by skipping some of them
            if (now - lastFrameNanos < minimumNanosPerFrame - FRAME_TIME_TOLERANCE_NANOS) return;

            lastFrameNanos = now;
            visualStep();
        }
    };
    private long minimumNanosPerFrame;
    private long lastFrameNanos = 0;

    private PopulationTrendTracker numAgents = new PopulationTrendTracker(Difficulty.TICKS_PER_BLOCK, Difficulty.MAX_BLOCKS_PER_TREND);

    /**
     * Synchronization anchor for the simulation thread.
     * Helps with pausing.
     */
    private final Object pauseLock = new Object();
    /**
     * A flag for if the simulation is actually running.
     */
    private volatile boolean simRunning = false;
    /**
     * A flag for if the user has paused the simulation.
     * {@link #simRunning} may be `false` even if this is `false`, if the game is in edit mode.
     */
    private boolean simPaused = false;

    private Mode mode = Mode.EDIT;
    private TerrainType currentBrush = TerrainType.STANDARD;
    private int brushSize = 5;
    private BrushTool brushTool = BrushTool.SQUARE;

    /** Not final, because a new game or a loaded save can have a different size. See {@link #resizeWorld}. */
    private int worldWidth;
    private int worldHeight;
    private double scale;
    private double translateX = 0.0;
    private double translateY = 0.0;
    private double lastMouseX;
    private double lastMouseY;

    private final Consumer<Agent> onAgentSelected;
    private volatile Agent selectedAgent;
    private boolean followingSelected = false;

    /** Told, on the JavaFX thread, when the simulation hits an error and stops itself. Set by the App. */
    private volatile @Nullable Consumer<Throwable> onSimulationFailed = null;

    private final Runnable onSimModeStart;
    private final Runnable onEditModeStart;
    /** Draws extra things over the world, such as highlighted agents, after everything else is drawn. {@code null} if nothing does. */
    private @Nullable Consumer<GraphicsContext> worldOverlayPainter = null;

    private double currentMouseX;
    private double currentMouseY;
    private boolean mouseInside = false;

    /** Marks that no tile has been painted yet in this stroke. Tile -1 is a real place just off the edge, so it can't be the marker. */
    private static final int NO_TERRAIN_TILE = Integer.MIN_VALUE;
    private int lastTerrainX = NO_TERRAIN_TILE;
    private int lastTerrainY = NO_TERRAIN_TILE;
    private boolean isPainting = false;

    // STATS
    private final Runnable onVisualUpdate;
    private int currentTick = 0;
    private double listMs;
    private double decideMs;
    private double stepMs;
    /** Added to by the simulation thread, and read and emptied by the telemetry on the JavaFX thread, so it has to be atomic. */
    private final AtomicInteger numPredations = new AtomicInteger();
    private int numPredationsCounter = 0;

    private enum Mode {
        SIMULATION,
        EDIT
    }

    /**
     * What the mouse does to the terrain in edit mode.
     */
    public enum BrushTool {
        SQUARE,
        ROUND,
        /** Replaces the whole connected area of the clicked terrain. */
        FILL
    }


    public Environment(int viewWidth, int viewHeight, int worldWidth, int worldHeight, double zoom, boolean debugMode,
                       Runnable onSimModeStart, Runnable onEditModeStart, Runnable onVisualUpdate, Consumer<Agent> onAgentSelected) {
        this(viewWidth, viewHeight, worldWidth, worldHeight, zoom, debugMode, onSimModeStart, onEditModeStart, onVisualUpdate,
                onAgentSelected, AppSettings.getDifficultyControlMode());
    }

    /**
     * @param difficultyControlMode Who adjusts the difficulty. A world that isn't the main game (like the Lab's test world)
     *                              should use {@link DifficultyControlMode#HEURISTIC}, so it never touches the learned policy's file.
     */
    public Environment(int viewWidth, int viewHeight, int worldWidth, int worldHeight, double zoom, boolean debugMode,
                       Runnable onSimModeStart, Runnable onEditModeStart, Runnable onVisualUpdate, Consumer<Agent> onAgentSelected,
                       @NotNull DifficultyControlMode difficultyControlMode) {
        super(viewWidth, viewHeight);
        difficultyController = new LearnedDifficultyController(difficultyControlMode, difficulty);
        gc = getGraphicsContext2D();
        scale = zoom;
        this.onVisualUpdate = onVisualUpdate;

        allocateWorld(worldWidth, worldHeight);
        // The terrain is chosen on the main menu's New Game page, so start with a placeholder
        fillTerrain();

        this.onSimModeStart = onSimModeStart;
        this.onEditModeStart = onEditModeStart;

        this.debugMode = debugMode;

        simClock = new Clock();
        graphicsClock = new Clock();

        applyMaxFramesPerSecond(AppSettings.getMaxFramesPerSecond());
        AppSettings.maxFramesPerSecondProperty().addListener((_, _, newMaxFramesPerSecond) ->
                applyMaxFramesPerSecond(newMaxFramesPerSecond.intValue()));

        this.onAgentSelected = (agent) -> {
            onAgentSelected.accept(agent);
            if (followingSelected) {
                centerCameraOn(agent);
            }
        };

        setupMouseEvents();
        resetCanvas();
        setupSimulationThread();
    }

    /**
     *  Source: Google Gemini
     */
    private void setupMouseEvents() {
        setOnMouseEntered(_ -> mouseInside = true);
        setOnMouseExited(_ -> mouseInside = false);

        setOnMouseMoved(e -> {
            currentMouseX = e.getX();
            currentMouseY = e.getY();
            mouseInside = true;
        });

        setOnMousePressed(e -> {
            lastMouseX = e.getX();
            lastMouseY = e.getY();
            currentMouseX = e.getX();
            currentMouseY = e.getY();
            mouseInside = true;

            if (mode == Mode.EDIT && e.isPrimaryButtonDown()) {
                if (brushTool == BrushTool.FILL) {
                    handleTerrainFill(e.getX(), e.getY(), currentBrush);
                } else {
                    isPainting = true;
                    lastTerrainX = NO_TERRAIN_TILE; // Reset so the first click starts fresh
                    handleTerrainPaint(e.getX(), e.getY(), currentBrush);
                }
            } else if (mode == Mode.SIMULATION && e.isPrimaryButtonDown()) {
                double worldX = (e.getX() - translateX) / scale;
                double worldY = (e.getY() - translateY) / scale;
                Vector clickPosition = new Vector(worldX, worldY);

                for (Entity entity : mobileEntities) {
                    if (entity instanceof Agent agent) {
                        if (agent.getPosition().distanceSquared(clickPosition) <= agent.getRadius() * agent.getRadius()) {
                            selectAgent(agent);
                        }
                    }
                }
            }
        });

        setOnMouseDragged(e -> {
            currentMouseX = e.getX();
            currentMouseY = e.getY();
            if (mode == Mode.EDIT && e.isPrimaryButtonDown()) {
                if (brushTool == BrushTool.FILL) return; // A fill only happens once, when the mouse is pressed

                if (!isPainting) {
                    isPainting = true;
                    lastTerrainX = NO_TERRAIN_TILE;
                }
                handleTerrainPaint(e.getX(), e.getY(), currentBrush);
            } else {
                // Normal panning. Moving the camera by hand stops it following an agent
                followingSelected = false;
                translateX += e.getX() - lastMouseX;
                translateY += e.getY() - lastMouseY;
                lastMouseX = e.getX();
                lastMouseY = e.getY();
            }
        });

        setOnMouseReleased(_ -> {
            isPainting = false;
            lastTerrainX = NO_TERRAIN_TILE;
            lastTerrainY = NO_TERRAIN_TILE;
        });

        setOnDragOver(e -> {
            if (e.getDragboard().hasString()) {
                e.acceptTransferModes(javafx.scene.input.TransferMode.COPY);
            }
            e.consume();
        });

        setOnDragDropped(e -> {
            javafx.scene.input.Dragboard db = e.getDragboard();
            boolean success = false;
            if (db.hasString()) {
                File file = new File(db.getString());
                if (file.exists()) {
                    try {
                        AgentData data = AgentData.loadFromFile(file, foodTypes);
                        double worldX = (e.getX() - translateX) / scale;
                        double worldY = (e.getY() - translateY) / scale;
                        spawnSelectedAgent(data, new Vector(worldX, worldY));
                        success = true;
                    } catch (Exception ex) {
                        ex.printStackTrace();
                    }
                }
            }
            e.setDropCompleted(success);
            e.consume();
        });

        // Zooming controls
        setOnScroll(e -> {
            double rawZoomFactor = e.getDeltaY() > 0 ? 1.05 : 1 / 1.05;
            double newScale = Math.clamp(scale * rawZoomFactor, calculateMinimumZoom(), MAX_ZOOM);
            double actualZoomFactor = newScale / scale;

            double mouseX = e.getX();
            double mouseY = e.getY();

            translateX = mouseX - (mouseX - translateX) * actualZoomFactor;
            translateY = mouseY - (mouseY - translateY) * actualZoomFactor;
            scale = newScale;
        });
    }

    /**
     * Spawns and selects a new {@link Agent} based on the specified data.
     * @param position The location to spawn the new {@link Agent}
     * @param data The {@link AgentData} holding the info on what kind of {@link Agent} to spawn
     * @return Completes on the JavaFX thread with the new agent once it is in the world. While the simulation runs,
     * that is at the start of its next step, so the new agent isn't selected yet when this returns.
     */
    public @NotNull CompletableFuture<Agent> spawnSelectedAgent(@NotNull AgentData data, @NotNull Vector position) {
        AgentData spawnedData = new AgentData(data, position);
        // An agent adds itself to the world before its constructor has finished, so while the simulation runs, building
        // it here could let the simulation thread pick it up half built. Instead, the simulation thread builds it.
        return callOnSimulationThread(() -> {
            Agent spawnedAgent = new Agent(spawnedData, this);
            selectAgent(spawnedAgent);
            return spawnedAgent;
        });
    }

    /**
     * Runs {@code task} where it is safe to change the world. While the simulation runs, the simulation thread runs it at
     * the start of its next step. Otherwise it is run now, while holding the simulation's lock.
     * <p>
     * Agents and food can only safely be created, killed or changed by the simulation thread while it is running.
     * Taking the simulation's lock from the JavaFX thread instead would mean waiting for the simulation thread to let go
     * of it, which it hardly ever does, and that froze the window.
     * </p>
     * <p>
     * Agents the task creates are added to the world, and agents it kills are removed, before the next step uses them.
     * </p>
     *
     * @return Completes on the JavaFX thread with what {@code task} returned, or fails with what it threw
     */
    public <T> @NotNull CompletableFuture<T> callOnSimulationThread(@NotNull Supplier<T> task) {
        CompletableFuture<T> result = new CompletableFuture<>();
        pendingSimulationTasks.add(() -> {
            try {
                result.complete(task.get());
            } catch (Throwable error) {
                result.completeExceptionally(error);
            }
        });
        // Checked after adding, so a task can't get stuck waiting for a step if the simulation was paused in between
        if (!simRunning) runPendingSimulationTasksWhilePaused();
        return result.thenApplyAsync(value -> value, Platform::runLater);
    }

    /**
     * Does the same as {@link #callOnSimulationThread}, for a task that has nothing to return.
     */
    public @NotNull CompletableFuture<Void> runOnSimulationThread(@NotNull Runnable task) {
        return callOnSimulationThread(() -> {
            task.run();
            return null;
        });
    }

    /**
     * Runs everything waiting in {@link #pendingSimulationTasks} while the simulation isn't running, then adds the
     * agents they created to the world and takes out the ones they killed, the way the start of a step would.
     */
    private void runPendingSimulationTasksWhilePaused() {
        synchronized (pauseLock) {
            if (pendingSimulationTasks.isEmpty()) return;
            runPendingSimulationTasks();
            if (!mobileEntitiesToRemove.isEmpty()) {
                mobileEntities.removeAll(new HashSet<>(mobileEntitiesToRemove));
                mobileEntitiesToRemove.clear();
            }
            flushPendingMobileEntities();
        }
    }

    /**
     * Callers must hold {@link #pauseLock}.
     */
    private void runPendingSimulationTasks() {
        Runnable simulationTask;
        while ((simulationTask = pendingSimulationTasks.poll()) != null) {
            simulationTask.run();
        }
    }

    /**
     * Kills {@code agent} for the player. While the simulation runs, the simulation thread does it at the start of its next step.
     * Otherwise it is done now, so the agent disappears from the paused world right away.
     */
    public void killAgent(@NotNull Agent agent) {
        if (simRunning) {
            pendingAgentKills.add(agent);
            return;
        }
        synchronized (pauseLock) {
            agent.killByPlayer();
            mobileEntities.remove(agent);
        }
        resetCanvas();
    }

    /**
     * Source: Google Gemini
     * @param terrainX The x position on the terrain to paint to
     * @param terrainY The y position on the terrain to paint to
     * @param brushType The {@link TerrainType} to paint at the specified location
     */
    private void setTerrainTile(int terrainX, int terrainY, TerrainType brushType) {
        if (terrainX >= 0 && terrainX < terrainData.length && terrainY >= 0 && terrainY < terrainData[0].length) {
            brushType = gameVersionOf(brushType);
            terrainData[terrainX][terrainY] = brushType;
            terrainOrdinalGrid[terrainX * terrainHeightInTiles + terrainY] = (byte) brushType.ordinal();
            // The image is brought up to date together for every tile that changed, the next time the terrain is drawn
            changedTilesFirstX = Math.min(changedTilesFirstX, terrainX);
            changedTilesFirstY = Math.min(changedTilesFirstY, terrainY);
            changedTilesLastX = Math.max(changedTilesLastX, terrainX);
            changedTilesLastY = Math.max(changedTilesLastY, terrainY);
            terrainEditedSinceFertilityUpdate = true;
        }
    }

    /**
     * Sets the world's size and creates everything that depends on it: the spatial grids and the terrain.
     * The terrain starts out empty, so every tile has to be set afterwards (see {@link #fillTerrain()}).
     */
    private void allocateWorld(int newWorldWidth, int newWorldHeight) {
        worldWidth = newWorldWidth;
        worldHeight = newWorldHeight;
        Vector cellSize = new Vector((double) worldWidth / (NUM_CELLS - 1), (double) worldHeight / (NUM_CELLS - 1));
        staticGrid = new SpatialGrid(NUM_CELLS, cellSize.x(), cellSize.y(), true);
        // New plants start at nothing and grow between rebuilds, so the grid's bound can't come from their size when they're added
        staticGrid.ensureRadiusBoundAtLeast(largestPossibleFoodSize);
        agentGrid = new SpatialGrid(NUM_CELLS, cellSize.x(), cellSize.y(), false);

        terrainWidthInTiles = worldWidth / TERRAIN_RESOLUTION_RATIO;
        terrainHeightInTiles = worldHeight / TERRAIN_RESOLUTION_RATIO;
        terrainData = new TerrainType[terrainWidthInTiles][terrainHeightInTiles];
        terrainOrdinalGrid = new byte[terrainWidthInTiles * terrainHeightInTiles];
        createTerrainImage();
    }

    /**
     * Makes a blank terrain image, one pixel per tile, and counts every tile as changed so it gets drawn.
     */
    private void createTerrainImage() {
        terrainCacheImage = new WritableImage(terrainWidthInTiles, terrainHeightInTiles);
        terrainPixelWriter = terrainCacheImage.getPixelWriter();
        // Read from other threads while the blend is drawn, so it gets this array, which is never swapped for another
        TerrainType[][] terrainForBlend = terrainData;
        terrainBlendOverlay.setTerrain((tileX, tileY) -> terrainForBlend[tileX][tileY], terrainTypes,
                terrainWidthInTiles, terrainHeightInTiles);
        changedTilesFirstX = 0;
        changedTilesFirstY = 0;
        changedTilesLastX = terrainWidthInTiles - 1;
        changedTilesLastY = terrainHeightInTiles - 1;
    }

    /**
     * Draws the tiles that have changed since the last time into the terrain image, and lets the blend know about them.
     */
    private void bringTerrainImageUpToDate() {
        if (changedTilesLastX < changedTilesFirstX || changedTilesLastY < changedTilesFirstY) return;

        // All at once, which is much faster than a pixel at a time. A tile that has not been set yet is left transparent.
        int changedWidth = changedTilesLastX - changedTilesFirstX + 1;
        int changedHeight = changedTilesLastY - changedTilesFirstY + 1;
        int[] pixels = new int[changedWidth * changedHeight];
        for (int tileX = changedTilesFirstX; tileX <= changedTilesLastX; tileX++) {
            for (int tileY = changedTilesFirstY; tileY <= changedTilesLastY; tileY++) {
                TerrainType terrainType = terrainData[tileX][tileY];
                if (terrainType != null) {
                    pixels[(tileY - changedTilesFirstY) * changedWidth + (tileX - changedTilesFirstX)] = terrainType.getArgbColor();
                }
            }
        }
        terrainPixelWriter.setPixels(changedTilesFirstX, changedTilesFirstY, changedWidth, changedHeight,
                PixelFormat.getIntArgbInstance(), pixels, 0, changedWidth);
        terrainBlendOverlay.tilesChanged(changedTilesFirstX, changedTilesFirstY, changedTilesLastX, changedTilesLastY);

        changedTilesFirstX = Integer.MAX_VALUE;
        changedTilesFirstY = Integer.MAX_VALUE;
        changedTilesLastX = -1;
        changedTilesLastY = -1;
    }

    /**
     * Gives the world a new size, which replaces the terrain with a placeholder and the spatial grids with empty ones.
     * Every entity that exists was made for the old size, so callers must follow this with {@link #clearWorld()}.
     * Callers must hold {@link #pauseLock}, and must be on the JavaFX thread, since the terrain image is drawn from there.
     */
    private void resizeWorld(int newWorldWidth, int newWorldHeight) {
        allocateWorld(newWorldWidth, newWorldHeight);
        fillTerrain();
    }

    /**
     * Makes the world's terrain {@code terrain}, resizing the world first if the terrain is a different size.
     * Callers must hold {@link #pauseLock}, and must follow this with {@link #clearWorld()} (see {@link #resizeWorld}).
     */
    private void applyTerrain(@NotNull TerrainGrid terrain) {
        if (terrain.getWidth() != getTerrainWidth() || terrain.getHeight() != getTerrainHeight()) {
            resizeWorld(terrain.getWidth() * TERRAIN_RESOLUTION_RATIO, terrain.getHeight() * TERRAIN_RESOLUTION_RATIO);
        }
        for (int x = 0; x < terrain.getWidth(); x++) {
            for (int y = 0; y < terrain.getHeight(); y++) {
                setTerrainTile(x, y, terrain.get(x, y));
            }
        }
    }

    private void fillTerrain() {
        for (int x = 0; x < terrainData.length; x++) {
            for (int y = 0; y < terrainData[0].length; y++) {
                if (x < terrainData.length / 2) {
                    setTerrainTile(x, y, TerrainType.STANDARD);
                } else {
                    setTerrainTile(x, y, TerrainType.WATER);
                }
            }
        }
    }

    private void setupSimulationThread() {
        Thread simulationThread = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                synchronized (pauseLock) {
                    while (!simRunning) {
                        try {
                            pauseLock.wait();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                }

                try {
                    simulationStep();
                } catch (Throwable error) {
                    // Otherwise this thread would die quietly, leaving a world that looks like it is running but never moves
                    error.printStackTrace();
                    pauseSimulation();
                    Consumer<Throwable> failureListener = onSimulationFailed;
                    if (failureListener != null) Platform.runLater(() -> failureListener.accept(error));
                }
            }
        });
        simulationThread.start();
    }

    public void startSimulation() {
        if (simRunning) return;
        if (mode == Mode.EDIT) simMode();
        graphicsTimer.start();

        simPaused = false;
        synchronized (pauseLock) {
            simRunning = true;
            pauseLock.notifyAll();
        }
        simClock.start();
    }

    private void pauseStateless() {
        simRunning = false;
        // Otherwise anything the player asked for would wait until the simulation is started again
        if (!pendingSimulationTasks.isEmpty()) runPendingSimulationTasksWhilePaused();
    }

    public void pauseSimulation() {
        pauseStateless();
        simPaused = true;
    }

    public void toggleSimulation() {
        if (simRunning) {
            pauseSimulation();
        } else {
            startSimulation();
        }
    }

    public boolean isSimulationRunning() {
        return simRunning;
    }

    /**
     * Loads {@code terrainFile}, throws away every entity and per-game counter, and then runs {@code populateWorld}
     * to create the entities for the new game. Does not start the simulation; call {@link #startSimulation()} afterwards.
     * <p>
     * Holds the simulation lock the whole time so the simulation thread can't be mid-step while the entity lists change.
     * The terrain is loaded before anything is cleared, so a bad file leaves the current game untouched.
     * </p>
     *
     * @param terrainFile   The terrain to load. The world is resized to fit it if it is a different size.
     * @param foodTypes     The foods the new game is played with
     * @param terrainTypes  The terrain types the new game is played with. Any the terrain uses that these don't have
     *                      are added from the terrain file.
     * @param populateWorld Creates the starting agents and food. Runs while the lock is held.
     * @throws IOException if the terrain file can't be read
     */
    public void startNewWorld(@NotNull File terrainFile, @NotNull List<Food.FoodType> foodTypes, @NotNull List<TerrainType> terrainTypes,
                              @NotNull Runnable populateWorld) throws IOException {
        // Read in full before anything changes, so a bad file leaves the current game untouched
        startNewWorld(TerrainGrid.load(terrainFile), foodTypes, terrainTypes, populateWorld);
    }

    /**
     * Does the same as {@link #startNewWorld(File, List, List, Runnable)}, on a terrain that is already in memory, such as
     * one made from a {@link TerrainPreset}.
     */
    public void startNewWorld(@NotNull TerrainGrid terrainToStartOn, @NotNull List<Food.FoodType> foodTypes,
                              @NotNull List<TerrainType> terrainTypes, @NotNull Runnable populateWorld) {
        TerrainGrid terrain = terrainToStartOn.withTerrainTypes(terrainToStartOn.terrainTypesToUseWith(terrainTypes));
        pauseStateless();
        synchronized (pauseLock) {
            useTerrainTypes(terrain.getTerrainTypes());
            applyTerrain(terrain);
            clearWorld();
            useFoodTypes(foodTypes);
            populateNewWorld(populateWorld);
        }
        resetCanvas();
    }

    /**
     * Does the same as {@link #startNewWorld}, except that only the terrain is changed straight away. Creating the
     * agents and food, which is the slow part, happens on a background thread, so the window keeps responding (and
     * can show a loading screen) in the meantime. Does not start the simulation; call {@link #startSimulation()}
     * once the returned future completes.
     * <p>
     * Must be called on the JavaFX thread. The world isn't drawn again until the future completes, since drawing
     * reads the entity lists while they are being filled in.
     * </p>
     *
     * @return Completes on the JavaFX thread once the world is ready, or fails if {@code populateWorld} threw
     * @throws IOException if the terrain file can't be read, in which case the current game is left untouched
     */
    public @NotNull CompletableFuture<Void> startNewWorldInBackground(@NotNull File terrainFile, @NotNull List<Food.FoodType> foodTypes,
                                                                      @NotNull List<TerrainType> terrainTypes,
                                                                      @NotNull Runnable populateWorld) throws IOException {
        // Read in full before anything changes, so a bad file leaves the current game untouched
        TerrainGrid terrain = loadTerrainForTypes(terrainFile, terrainTypes);
        pauseStateless();
        graphicsTimer.stop();
        synchronized (pauseLock) {
            useTerrainTypes(terrain.getTerrainTypes());
            applyTerrain(terrain);
            clearWorld();
            useFoodTypes(foodTypes);
        }
        resetCanvas();

        return CompletableFuture
                .runAsync(() -> {
                    synchronized (pauseLock) {
                        populateNewWorld(populateWorld);
                    }
                })
                .whenCompleteAsync((_, _) -> {
                    resetCanvas();
                    graphicsTimer.start();
                }, Platform::runLater);
    }

    /**
     * Reads a terrain file and switches it to {@code preferredTypes}, plus any terrain types it uses that those don't have.
     */
    private static @NotNull TerrainGrid loadTerrainForTypes(@NotNull File terrainFile, @NotNull List<TerrainType> preferredTypes) throws IOException {
        TerrainGrid terrain = TerrainGrid.load(terrainFile);
        return terrain.withTerrainTypes(terrain.terrainTypesToUseWith(preferredTypes));
    }

    /**
     * Switches the game to {@code terrainTypes}. Every tile keeps its kind of terrain, so this can also add terrain types
     * to a game in progress. Callers must hold {@link #pauseLock}, and must be on the JavaFX thread, since the terrain is redrawn.
     */
    private void useTerrainTypes(@NotNull List<TerrainType> terrainTypes) {
        this.terrainTypes = TerrainType.requireValidList(terrainTypes);
        terrainTypesByOrdinal = this.terrainTypes.toArray(TerrainType[]::new);
        currentBrush = gameVersionOf(currentBrush);
        for (int x = 0; x < terrainData.length; x++) {
            for (int y = 0; y < terrainData[x].length; y++) {
                if (terrainData[x][y] != null) setTerrainTile(x, y, TerrainType.inList(terrainTypes, terrainData[x][y]));
            }
        }
        // The colors may have changed, so all of it is drawn again
        createTerrainImage();
        if (onTerrainTypesChanged != null) onTerrainTypesChanged.run();
    }

    /**
     * @return The game's own version of {@code terrainType}, which may have been edited, or the closest one it has
     */
    private @NotNull TerrainType gameVersionOf(@NotNull TerrainType terrainType) {
        TerrainType[] gameTypes = terrainTypesByOrdinal;
        int ordinal = terrainType.ordinal();
        if (ordinal < gameTypes.length && gameTypes[ordinal] == terrainType) return terrainType;
        return TerrainType.inList(Arrays.asList(gameTypes), terrainType);
    }

    /**
     * Switches the game to {@code foodTypes}, and makes everything that sizes itself to them again. Only call this on a
     * cleared world, since agents and food refer to food types by their place in the list. Callers must hold {@link #pauseLock}.
     */
    private void useFoodTypes(@NotNull List<Food.FoodType> foodTypes) {
        if (foodTypes.isEmpty()) throw new IllegalArgumentException("A game needs at least one food type.");
        this.foodTypes = List.copyOf(foodTypes);
        fertilityMap = createFertilityMap();
        largestPossibleFoodSize = calculateLargestPossibleFoodSize();
        staticGrid.ensureRadiusBoundAtLeast(largestPossibleFoodSize);
    }

    /**
     * @return A fertility map for the game's food types, with no soil until it is given a world with {@link FertilityMap#startNewWorld}
     */
    private @NotNull FertilityMap createFertilityMap() {
        return new FertilityMap(TERRAIN_RESOLUTION_RATIO, FULL_FOOD_TILE_HABITAT_WEIGHT, TILES_PER_PLANT_AT_MOST, Food.getHabitatsByType(foodTypes));
    }

    /**
     * Gives a freshly cleared world new soil, runs {@code populateWorld} to create its agents and food, and starts
     * the stats and the difficulty controller over. Callers must hold {@link #pauseLock}.
     */
    private void populateNewWorld(@NotNull Runnable populateWorld) {
        fertilityMap.startNewWorld(ThreadLocalRandom.current().nextLong(), getTerrainWidth(), getTerrainHeight(), terrainLookup, terrainTypes);
        terrainEditedSinceFertilityUpdate = false;
        updateFoodLimits();   // Before anything is planted, so the soil it measures is fresh
        populateWorld.run();
        flushPendingStationaryEntities();
        flushPendingMobileEntities();
        statsRecorder.startNewHistory(currentTick, mobileEntities, stationaryEntities.size());
        difficultyController.startNewEpisode(currentTick);
    }

    /**
     * Removes every entity and resets the per-game counters. Callers must hold {@link #pauseLock}.
     */
    private void clearWorld() {
        globallyFrozenTraits = FrozenTraits.NONE;
        mobileEntities.clear();
        // Agents born in the last step before the lock was taken are still waiting to be added, and belong to the old world
        pendingMobileEntities.clear();
        pendingSimulationTasks.clear();
        pendingAgentKills.clear();
        numAgents = new PopulationTrendTracker(Difficulty.TICKS_PER_BLOCK, Difficulty.MAX_BLOCKS_PER_TREND);
        mobileEntitiesToRemove.clear();
        stationaryEntities.clear();
        pendingStationaryEntities.clear();
        stationaryEntitiesToRemove.clear();
        plantsOwed = 0;
        latestSoilQuality = Double.NaN;
        fertilityOverlayPixels = null;   // It was for the old world, and may not even be the right size
        staticGridDirty = true;
//        agentGridCurrent = false;

        selectAgent(null);
        currentTick = 0;
        numPredations.set(0);
        numPredationsCounter = 0;
        difficulty.reset();
    }

    /**
     * Captures everything needed to restore the game later: the terrain, every piece of food and every living agent
     * (including its movement state), the tick counter, the difficulty, the camera, and the stats history.
     * <p>
     * Takes the simulation lock only while copying, so the snapshot is consistent, and writing it to disk can then
     * happen on another thread while the simulation carries on. Agents' brains are shared rather than copied, which is
     * safe because a {@code NeuralNetwork}'s weights never change after it is created.
     * </p>
     */
    public @NotNull GameSnapshot captureSnapshot() {
        synchronized (pauseLock) {
            int terrainWidth = getTerrainWidth();
            int terrainHeight = getTerrainHeight();
            byte[] terrainOrdinals = new byte[terrainWidth * terrainHeight];
            int tileIndex = 0;
            for (int x = 0; x < terrainWidth; x++) {
                for (int y = 0; y < terrainHeight; y++) {
                    terrainOrdinals[tileIndex++] = (byte) terrainData[x][y].ordinal();
                }
            }

            List<GameSnapshot.FoodState> foodStates = new ArrayList<>(stationaryEntities.size());
            for (StationaryEntity entity : stationaryEntities) {
                if (entity instanceof Food food) {
                    foodStates.add(food.captureState());
                }
            }

            List<GameSnapshot.AgentState> agentStates = new ArrayList<>(mobileEntities.size() + pendingMobileEntities.size());
            addLivingAgentStates(mobileEntities, agentStates);
            addLivingAgentStates(pendingMobileEntities, agentStates);

            GameSnapshot.Header header = new GameSnapshot.Header(
                    GameSnapshot.FORMAT_VERSION, System.currentTimeMillis(),
                    worldWidth, worldHeight, terrainWidth, terrainHeight,
                    Agent.getExpectedBrainInputCount(), currentTick, difficulty.getGlobalEnergyLossFactor(),
                    scale, translateX, translateY,
                    agentStates.size(), foodStates.size());
            return new GameSnapshot(header, terrainTypes, terrainOrdinals, foodTypes, foodStates, agentStates, statsRecorder.captureHistory(),
                    DifficultyKnob.captureValues(difficulty),
                    new GameSnapshot.FertilityState(fertilityMap.getSeed(), fertilityMap.captureSoilFertility()),
                    globallyFrozenTraits);
        }
    }

    private static void addLivingAgentStates(@NotNull Collection<MobileEntity> entities,
                                             @NotNull List<GameSnapshot.AgentState> out) {
        for (MobileEntity entity : entities) {
            if (entity instanceof Agent agent && agent.isAlive()) {
                out.add(agent.captureState());
            }
        }
    }

    /**
     * Replaces the current game with {@code snapshot}. Does not start the simulation; call {@link #startSimulation()}
     * afterwards. Must be called on the JavaFX thread, since it redraws the terrain.
     * <p>
     * Everything that can be checked is checked before the current game is touched,
     * so a snapshot whose terrain doesn't fit its own world size is rejected and leaves the current game alone.
     * The world is resized to fit the snapshot if it is a different size.
     * </p>
     *
     * @throws IllegalArgumentException if the snapshot's terrain doesn't fit its world size
     */
    public void loadSnapshot(@NotNull GameSnapshot snapshot) {
        GameSnapshot.Header header = snapshot.header();
        if (header.terrainWidth() != header.worldWidth() / TERRAIN_RESOLUTION_RATIO
                || header.terrainHeight() != header.worldHeight() / TERRAIN_RESOLUTION_RATIO) {
            throw new IllegalArgumentException("This save's terrain is " + header.terrainWidth() + "x" + header.terrainHeight()
                    + " tiles, which doesn't fit its " + header.worldWidth() + "x" + header.worldHeight() + " world.");
        }

        pauseStateless();
        synchronized (pauseLock) {
            if (header.worldWidth() != worldWidth || header.worldHeight() != worldHeight) {
                resizeWorld(header.worldWidth(), header.worldHeight());
            }

            useTerrainTypes(snapshot.terrainTypes());
            List<TerrainType> terrainTypes = snapshot.terrainTypes();
            byte[] terrainOrdinals = snapshot.terrainOrdinals();
            int tileIndex = 0;
            for (int x = 0; x < getTerrainWidth(); x++) {
                for (int y = 0; y < getTerrainHeight(); y++) {
                    setTerrainTile(x, y, terrainTypes.get(terrainOrdinals[tileIndex++]));
                }
            }

            clearWorld();
            useFoodTypes(snapshot.foodTypes());
            globallyFrozenTraits = snapshot.globallyFrozenTraits();
            currentTick = header.tick();
            difficulty.setGlobalEnergyLossFactor(header.energyLossFactor());
            DifficultyKnob.restoreValues(difficulty, snapshot.difficultyKnobValues());
            scale = header.cameraScale();
            translateX = header.cameraTranslateX();
            translateY = header.cameraTranslateY();

            GameSnapshot.FertilityState fertility = snapshot.fertility();
            fertilityMap.startNewWorld(fertility.seed(), getTerrainWidth(), getTerrainHeight(), terrainLookup, terrainTypes);
            updateFoodLimits();   // Before the saved soil is put back, so the soil it measures is fresh
            if (fertility.soilFertility() != null) fertilityMap.restoreSoilFertility(fertility.soilFertility());
            terrainEditedSinceFertilityUpdate = false;   // The fertility map was just built from this terrain

            // Food looks up the terrain it sits on when it is created, so the terrain has to be restored first
            for (GameSnapshot.FoodState food : snapshot.foods()) {
                new Food(new Vector(food.x(), food.y()), food.maxSize(), food.radius(),
                        food.foodTypeIndex(), this);
            }
            for (GameSnapshot.AgentState agentState : snapshot.agents()) {
                Agent.restore(agentState, this);
            }

            flushPendingStationaryEntities();
            flushPendingMobileEntities();
            statsRecorder.continueHistory(snapshot.stats(), currentTick, mobileEntities, stationaryEntities.size());
            difficultyController.startNewEpisode(currentTick);
        }
        resetCanvas();
    }

    public void simMode() {
        mode = Mode.SIMULATION;

        // Before the simulation thread is started again, and under its lock, since the fertility map isn't thread safe
        synchronized (pauseLock) {
            refreshFertilityAfterTerrainEdits();
        }

        if (simPaused) {
            pauseStateless();
        } else {
            startSimulation();
        }
        onSimModeStart.run();

        updateStationaryEntityStates();
    }

    /**
     * Tells the soil and the food limits about any terrain edits since they were last worked out.
     * Callers must hold {@link #pauseLock}, since the fertility map isn't thread safe.
     */
    private void refreshFertilityAfterTerrainEdits() {
        if (!terrainEditedSinceFertilityUpdate) return;
        // Before the first game there is no soil yet, and starting a game makes it from the terrain it has then
        if (fertilityMap.getWidthInTiles() > 0) {
            fertilityMap.updateTerrain(terrainLookup, terrainTypes);
            updateFoodLimits();
        }
        terrainEditedSinceFertilityUpdate = false;
    }

    public void editMode() {
        mode = Mode.EDIT;
        pauseStateless();
        onEditModeStart.run();
    }

    public void toggleEditMode() {
        if (mode == Mode.EDIT) {
            mode = Mode.SIMULATION;
            simMode();
        } else {
            mode = Mode.EDIT;
            editMode();
        }
    }

    /**
     * Source: Google Gemini
     */
    public void resetCanvas() {
        // Clear the entire viewport
        gc.setTransform(1, 0, 0, 1, 0, 0);
        gc.setFill(Color.web("#151515"));
        gc.fillRect(0, 0, getWidth(), getHeight());

        // Apply camera transforms
        gc.setTransform(scale, 0, 0, scale, translateX, translateY);

        // 3. Draw base world background
//        gc.setFill(Color.web("#1e1e1e"));
//        gc.fillRect(0, 0, worldWidth, worldHeight);

        // 4. Draw terrain
        bringTerrainImageUpToDate();
        gc.setImageSmoothing(false); // Keeps pixel art/grid lines crisp when scaled up
        gc.drawImage(terrainCacheImage, 0, 0, terrainWidthInTiles * TERRAIN_RESOLUTION_RATIO, terrainHeightInTiles * TERRAIN_RESOLUTION_RATIO);
        // The blended edges, drawn over the plain terrain for the part of the world on screen
        terrainBlendOverlay.draw(gc,
                -translateX / scale / TERRAIN_RESOLUTION_RATIO, -translateY / scale / TERRAIN_RESOLUTION_RATIO,
                getWidth() / scale / TERRAIN_RESOLUTION_RATIO, getHeight() / scale / TERRAIN_RESOLUTION_RATIO,
                scale * TERRAIN_RESOLUTION_RATIO, 0, 0, TERRAIN_RESOLUTION_RATIO);
        gc.setImageSmoothing(false);

        if (debugMode) {
            drawFertilityOverlay();
        }

        // 5. Draw grid lines overlay
        if (debugMode) {
            gc.setStroke(Color.web("#333333"));
            gc.setLineWidth(1.0 / scale);
            // The same cell size the spatial grids use (see allocateWorld), so the lines show where the cells really are
            double cellWidth = (double) worldWidth / (NUM_CELLS - 1);
            double cellHeight = (double) worldHeight / (NUM_CELLS - 1);
            for (int cellIndex = 0; cellIndex < NUM_CELLS; cellIndex++) {
                gc.strokeLine(cellIndex * cellWidth, 0, cellIndex * cellWidth, worldHeight);
                gc.strokeLine(0, cellIndex * cellHeight, worldWidth, cellIndex * cellHeight);
            }
        }

        // Draw world border
        gc.setStroke(Color.web("#555555"));
        gc.strokeRect(0, 0, worldWidth, worldHeight);

        // --- DRAW BRUSH OUTLINE IN EDIT MODE ---
        if (mode == Mode.EDIT && mouseInside && brushTool != BrushTool.FILL) {
            double worldX = (currentMouseX - translateX) / scale;
            double worldY = (currentMouseY - translateY) / scale;

            int centerTerrainX = (int) Math.floor(worldX / TERRAIN_RESOLUTION_RATIO);
            int centerTerrainY = (int) Math.floor(worldY / TERRAIN_RESOLUTION_RATIO);

            // Calculate world coordinates for a square brush
            double brushWorldX = (centerTerrainX - brushSize) * TERRAIN_RESOLUTION_RATIO;
            double brushWorldY = (centerTerrainY - brushSize) * TERRAIN_RESOLUTION_RATIO;
            double brushWorldSize = (2 * brushSize + 1) * TERRAIN_RESOLUTION_RATIO;

            gc.setStroke(Color.WHITE);
            // Divide by scale so the outline stays 1 pixel wide regardless of zoom level
            gc.setLineWidth(1.0 / scale);

            if (brushTool == BrushTool.ROUND) {
                gc.strokeOval(brushWorldX, brushWorldY, brushWorldSize, brushWorldSize);
            } else {
                gc.strokeRect(brushWorldX, brushWorldY, brushWorldSize, brushWorldSize);
            }

            /*
             * Option B: If you decide to switch to a circular brush later,
             * use this instead of strokeRect:
             *
             * double radiusWorld = (brushSize + 0.5) * TERRAIN_RESOLUTION_RATIO;
             * gc.strokeOval(
             *     (centerTerrainX + 0.5) * TERRAIN_RESOLUTION_RATIO - radiusWorld,
             *     (centerTerrainY + 0.5) * TERRAIN_RESOLUTION_RATIO - radiusWorld,
             *     radiusWorld * 2, radiusWorld * 2
             * );
             */
        }

        // Reset stroke width for entities
        gc.setLineWidth(1.0);
    }

    private void visualStep() {
        resetCanvas();

        // TODO: Do each food type separately so we don't have to set fill each time?
        for (Entity entity : stationaryEntities) {
            entity.paint(gc, entity == selectedAgent || debugMode);
        }

        gc.setStroke(Color.WHITE);
        gc.setLineWidth(3);
        for (MobileEntity entity : mobileEntities) {
            entity.paint(gc, entity == selectedAgent || debugMode);
        }

        if (worldOverlayPainter != null) {
            worldOverlayPainter.accept(gc);
        }

        if (debugMode && onVisualUpdate != null) {
            onVisualUpdate.run();
        }

        onAgentSelected.accept(selectedAgent);

        graphicsClock.update();
    }

    private void simulationStep() {
        long t0 = System.nanoTime();

        synchronized (pauseLock) {
            if (!simRunning) return;

            if (staticGridDirty) {
                staticGridDirty = false;
                staticGrid.rebuild(stationaryEntities);
            }

            // Done here, so the agents the player spawned are finished before the flush below adds them, and the ones
            // they killed are taken out with the rest of the dead
            runPendingSimulationTasks();

            // Killed here for the same reason: an agent's death isn't safe to start from the JavaFX thread while the simulation runs
            Agent agentToKill;
            while ((agentToKill = pendingAgentKills.poll()) != null) {
                agentToKill.killByPlayer();
            }

            // Flush newly created entities into main list before iterating
            if (!pendingMobileEntities.isEmpty()) {
                for (Entity entity : pendingMobileEntities) {
                    entity.onRegistered();
                }
                mobileEntities.addAll(pendingMobileEntities);
                pendingMobileEntities.clear();
//                agentGridCurrent = false;
            }

            if (!mobileEntitiesToRemove.isEmpty()) {
                Collection<MobileEntity> deadEntities = (mobileEntitiesToRemove.size() >= SMALLEST_REMOVAL_WORTH_HASHING)
                        ? new HashSet<>(mobileEntitiesToRemove)
                        : mobileEntitiesToRemove;
                mobileEntities.removeAll(deadEntities);
                mobileEntitiesToRemove.clear();
//                agentGridCurrent = false;
            }

//            // Positions only change in the move pass, and the grid is rebuilt right after it,
//            // so the grid is still valid here unless agents were added or removed above.
//            if (!agentGridCurrent) {
//                agentGrid.rebuild(mobileEntities);
//                agentGridCurrent = true;
//            }

            // Everything dead has just been removed and every newborn added, so this is when the population is easiest to count.
            // Counted as part of the list time.
            statsRecorder.recordSampleIfDue(currentTick, mobileEntities, stationaryEntities.size());
            long t1 = System.nanoTime();

            mobileEntities.parallelStream().forEach(MobileEntity::getDecision);
            long t2 = System.nanoTime();
            Stream.concat(mobileEntities.stream(), stationaryEntities.stream())
                    .parallel().forEach(Entity::parallelStep);
            agentGrid.rebuild(mobileEntities);   // positions just changed; collision queries need the new ones
            mobileEntities.parallelStream().forEach(MobileEntity::findCollisions);

            double totalRadius = 0;

            numPredationsCounter = 0;
            for (MobileEntity e : mobileEntities) {
                e.step();
                totalRadius += e.getRadius(); // TODO: SHOULD PROBABLY REPLACE WITH THE STAT TRACKING'S AVERAGE SIZE CALCULATION
            }
            numPredations.addAndGet(numPredationsCounter);

            // An empty world keeps the last average, since dividing by zero would leave the size difficulty NaN for good
            if (!mobileEntities.isEmpty()) {
                averageSize = totalRadius / mobileEntities.size();
            }

            long t3 = System.nanoTime(); // TODO: Can probably get rid of the timing stuff
            listMs = listMs * 0.99 + (t1 - t0) / 1e6 * 0.01;   // moving averages
            decideMs   = decideMs   * 0.99 + (t2 - t1) / 1e6 * 0.01;
            stepMs = stepMs * 0.99 + (t3 - t2) / 1e6 * 0.01;

            removeEatenFood();
            fertilityMap.update(currentTick);
            growNewFood();

            if (!difficultyHeld) {
                // Inside the lock, so starting or loading a game can't reset the controller while it is deciding
                difficultyController.update(currentTick, mobileEntities, stationaryEntities, speciesCountSupplier, largestSpeciesShareSupplier);

                // Also inside the lock, so loading or starting a game can't happen between these and the step above
                if (!difficultyController.isControllingDifficulty()) {
                    difficulty.update(numAgents, mobileEntities.size(), averageSize, currentTick);
                }
            }

            if (debugMode && currentTick % FERTILITY_OVERLAY_UPDATE_INTERVAL_TICKS == 0) {
                updateFertilityOverlayPixels();
            }
            currentTick++;
        }
        simClock.update();
    }

    /**
     * Source: Google Gemini
     * @param screenX The x position on the screen to paint to
     * @param screenY The y position on the screen to paint to
     * @param brushType The {@link TerrainType} to paint at the specified location
     */
    private void handleTerrainPaint(double screenX, double screenY, TerrainType brushType) {
        if (mode != Mode.EDIT) return;

        double worldX = (screenX - translateX) / scale;
        double worldY = (screenY - translateY) / scale;

        int currentTerrainX = (int) Math.floor(worldX / TERRAIN_RESOLUTION_RATIO);
        int currentTerrainY = (int) Math.floor(worldY / TERRAIN_RESOLUTION_RATIO);

        // If this is the start of a stroke, initialize last position to current position
        if (lastTerrainX == NO_TERRAIN_TILE || lastTerrainY == NO_TERRAIN_TILE) {
            lastTerrainX = currentTerrainX;
            lastTerrainY = currentTerrainY;
        }

        // Paint an unbroken line of brush shapes from the last position to the current position
        paintLine(lastTerrainX, lastTerrainY, currentTerrainX, currentTerrainY, brushType);

        // Update last position
        lastTerrainX = currentTerrainX;
        lastTerrainY = currentTerrainY;

        resetCanvas();
    }

    /**
     * Bresenham's line algorithm adapted for grid-based terrain painting.
     * Ensures zero gaps no matter how fast the mouse moves.
     * Source: Google Gemini
     */
    private void paintLine(int x0, int y0, int x1, int y1, TerrainType brushType) {
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;

        while (true) {
            paintBrushAt(x0, y0, brushType);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 > -dy) {
                err -= dy;
                x0 += sx;
            }
            if (e2 < dx) {
                err += dx;
                y0 += sy;
            }
        }
    }

    /**
     * Source: Google Gemini
     * @param centerTerrainX The x location on the terrain that the brush stroke should be centered around
     * @param centerTerrainY The y location on the terrain that the brush stroke should be centered around
     * @param brushType The {@link TerrainType} to paint
     */
    private void paintBrushAt(int centerTerrainX, int centerTerrainY, TerrainType brushType) {
        for (int x = centerTerrainX - brushSize; x <= centerTerrainX + brushSize; x++) {
            for (int y = centerTerrainY - brushSize; y <= centerTerrainY + brushSize; y++) {
                if (brushTool != BrushTool.ROUND || Math.hypot(x - centerTerrainX, y - centerTerrainY) <= brushSize + 0.5) {
                    setTerrainTile(x, y, brushType);
                }
            }
        }
    }

    /**
     * @param screenX The x position on the screen to fill from
     * @param screenY The y position on the screen to fill from
     * @param fillType The {@link TerrainType} to fill the area with
     */
    private void handleTerrainFill(double screenX, double screenY, TerrainType fillType) {
        if (mode != Mode.EDIT) return;

        double worldX = (screenX - translateX) / scale;
        double worldY = (screenY - translateY) / scale;
        floodFillTerrain((int) Math.floor(worldX / TERRAIN_RESOLUTION_RATIO),
                (int) Math.floor(worldY / TERRAIN_RESOLUTION_RATIO), fillType);

        resetCanvas();
    }

    /**
     * Replaces the area of connected tiles that have the same terrain as the starting tile with {@code fillType}.
     * A tile is changed as soon as it is queued, so no tile is ever queued twice.
     */
    private void floodFillTerrain(int startTerrainX, int startTerrainY, TerrainType fillType) {
        if (!isInsideTerrain(startTerrainX, startTerrainY)) return;

        fillType = gameVersionOf(fillType);
        TerrainType replacedType = terrainData[startTerrainX][startTerrainY];
        if (replacedType == fillType) return;

        int[] pendingTiles = new int[1024];   // Each is x * height + y
        int pendingCount = 0;

        setTerrainTile(startTerrainX, startTerrainY, fillType);
        pendingTiles[pendingCount++] = startTerrainX * terrainHeightInTiles + startTerrainY;
        while (pendingCount > 0) {
            int tileIndex = pendingTiles[--pendingCount];
            int tileX = tileIndex / terrainHeightInTiles;
            int tileY = tileIndex % terrainHeightInTiles;

            for (int neighbourIndex = 0; neighbourIndex < NEIGHBOUR_X_OFFSETS.length; neighbourIndex++) {
                int neighbourX = tileX + NEIGHBOUR_X_OFFSETS[neighbourIndex];
                int neighbourY = tileY + NEIGHBOUR_Y_OFFSETS[neighbourIndex];
                if (!isInsideTerrain(neighbourX, neighbourY) || terrainData[neighbourX][neighbourY] != replacedType) continue;

                setTerrainTile(neighbourX, neighbourY, fillType);
                if (pendingCount == pendingTiles.length) {
                    pendingTiles = Arrays.copyOf(pendingTiles, pendingTiles.length * 2);
                }
                pendingTiles[pendingCount++] = neighbourX * terrainHeightInTiles + neighbourY;
            }
        }
    }

    private boolean isInsideTerrain(int terrainX, int terrainY) {
        return terrainX >= 0 && terrainX < terrainWidthInTiles && terrainY >= 0 && terrainY < terrainHeightInTiles;
    }

    /**
     * Saves the current terrain grid data to a file.
     * Source: Google Gemini
     */
    public void saveTerrain(File file) throws IOException {
        int width = terrainData.length;
        int height = terrainData[0].length;

        // With the game's terrain types, so the file still loads after the player changes or removes one
        TerrainGrid terrain = new TerrainGrid(width, height, terrainTypes, TerrainType.STANDARD);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                terrain.set(x, y, terrainData[x][y]);
            }
        }
        terrain.save(file);
    }

    /**
     * Loads terrain grid data from a file, updates the cache image, and refreshes the canvas.
     * <p>
     * This can happen while the simulation runs (from the Environment Manager), so the soil and the food are brought up
     * to date with the new terrain straight away. Otherwise they would keep following the old terrain until edit mode was left.
     * </p>
     * Source: Google Gemini
     */
    public void loadTerrain(File file) throws IOException {
        // Read in full before anything changes, so a bad file leaves the current terrain untouched
        // The game keeps its own terrain types, and gets any this terrain uses that it doesn't have
        TerrainGrid terrain = loadTerrainForTypes(file, terrainTypes);
        if (terrain.getWidth() != getTerrainWidth() || terrain.getHeight() != getTerrainHeight()) {
            throw new IllegalArgumentException("Terrain dimensions do not match the current world configuration!");
        }

        // The simulation thread hardly ever lets go of its lock while it runs, so it is paused for the swap instead
        boolean simulationWasRunning = simRunning;
        pauseStateless();
        synchronized (pauseLock) {
            if (terrain.getTerrainTypes().size() != terrainTypes.size()) {
                useTerrainTypes(terrain.getTerrainTypes());
            }
            for (int x = 0; x < terrain.getWidth(); x++) {
                for (int y = 0; y < terrain.getHeight(); y++) {
                    setTerrainTile(x, y, terrain.get(x, y));
                }
            }
            refreshFertilityAfterTerrainEdits();
            updateStationaryEntityStates();
        }
        resetCanvas();

        if (simulationWasRunning) {
            startSimulation();
        }
    }

    /**
     * Writes the built-in terrains (Standard, Island and Grassland), sized for a world of {@code worldWidth} by
     * {@code worldHeight}. The world's size comes from the screen, so one that was made on a different screen is
     * written again to fit this one. One that already fits is left alone, since each is tens of megabytes.
     * Any other terrains are never touched.
     */
    public static void createDefaultEnvironments(int worldWidth, int worldHeight) {
        File environmentsDirectory = new File("environments");
        int terrainWidth = worldWidth / TERRAIN_RESOLUTION_RATIO;
        int terrainHeight = worldHeight / TERRAIN_RESOLUTION_RATIO;

        for (Map.Entry<String, TerrainPreset> builtInTerrain : BUILT_IN_TERRAINS.entrySet()) {
            writeDefaultEnvironmentIfOutdated(new File(environmentsDirectory, builtInTerrain.getKey() + ".terrain"),
                    builtInTerrain.getValue(), terrainWidth, terrainHeight);
        }
    }

    /**
     * @return Whether the terrain with this name is one of the built-in terrains, which are written again every time
     * the app starts, so deleting one wouldn't last
     */
    public static boolean isBuiltInTerrain(@NotNull String terrainName) {
        return BUILT_IN_TERRAINS.containsKey(terrainName);
    }

    /**
     * Writes {@code preset} to {@code terrainFile} at the given size, unless the file is already that size.
     * A failure is only printed, so one bad file doesn't stop the app from starting.
     */
    private static void writeDefaultEnvironmentIfOutdated(@NotNull File terrainFile, @NotNull TerrainPreset preset,
                                                          int terrainWidth, int terrainHeight) {
        if (isTerrainFileSize(terrainFile, terrainWidth, terrainHeight)) return;
        try {
            TerrainGrid.fromPreset(preset, terrainWidth, terrainHeight, TerrainType.BUILT_IN_TERRAIN_TYPES).save(terrainFile);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    /**
     * @return Whether {@code terrainFile} exists and holds a terrain of exactly this size. Only reads the size at the start of it.
     */
    private static boolean isTerrainFileSize(@NotNull File terrainFile, int terrainWidth, int terrainHeight) {
        if (!terrainFile.exists()) return false;
        try {
            TerrainGrid.Size size = TerrainGrid.readSize(terrainFile);
            return size.width() == terrainWidth && size.height() == terrainHeight;
        } catch (IOException e) {
            return false;   // Unreadable, so it gets written again
        }
    }

    /**
     * Plants one piece of food wherever the fertility map says something would grow, in a region that has room for it.
     * A region that is getting full turns away more and more of the plants that land in it, and those try again somewhere else.
     * @return false if nothing can grow anywhere, or if every try landed somewhere full
     */
    public boolean plantFoodWhereItGrows() {
        for (int attempt = 0; attempt < MAX_PLANTING_ATTEMPTS; attempt++) {
            int foodTypeIndex = fertilityMap.pickFoodTypeToGrow();
            if (foodTypeIndex < 0) return false;
            Vector position = fertilityMap.pickGrowthPosition(foodTypeIndex);
            if (position == null) return false;
            if (ThreadLocalRandom.current().nextDouble() >= fertilityMap.getRoomLeftAt(position)) continue;   // Turned away, so try again

            Food newFood = new Food(position, foodTypeIndex, this);
            fertilityMap.useUpFertilityFor(position, newFood.getMaxSize());   // The food is already counted, because every Food registers itself when it is added
            return true;
        }
        return false;
    }

    /**
     * Grows new plants at a rate set by how good the soil is right now, slowing down as the world fills up,
     * and never going past {@link #maximumFoodCount}. Callers must hold {@link #pauseLock}.
     */
    private void growNewFood() {
        if (maximumFoodCount <= 0 || freshSoilSpawnWeight <= 0) return;

        double soilQuality = fertilityMap.getTotalSpawnWeight() / freshSoilSpawnWeight;
        latestSoilQuality = soilQuality;
        double roomLeft = Math.max(0, 1.0 - (double) stationaryEntities.size() / maximumFoodCount);
        plantsOwed += maximumFoodCount * NEW_PLANTS_PER_TICK_AS_SHARE_OF_MAXIMUM * soilQuality * roomLeft;

        while (plantsOwed >= 1 && stationaryEntities.size() + pendingStationaryEntities.size() < maximumFoodCount) {
            plantsOwed--;
            if (!plantFoodWhereItGrows()) {
                plantsOwed = 0;   // Nothing can grow anywhere right now, or everywhere it can is full
                break;
            }
        }
        flushPendingStationaryEntities();
    }

    /**
     * Takes out every plant that was eaten down to nothing this tick, all at once, and frees up their tiles.
     * Callers must hold {@link #pauseLock}.
     */
    private void removeEatenFood() {
        if (stationaryEntitiesToRemove.isEmpty()) return;

        Set<StationaryEntity> eatenFood = new HashSet<>();
        StationaryEntity eatenPlant;
        while ((eatenPlant = stationaryEntitiesToRemove.poll()) != null) {
            eatenFood.add(eatenPlant);
            fertilityMap.onFoodRemoved(eatenPlant.getPosition());
        }
        stationaryEntities.removeAll(eatenFood);
        staticGridDirty = true;
    }

    /**
     * Adds every plant planted since the last flush in one go, since each change to {@link #stationaryEntities} copies it.
     * Callers must hold {@link #pauseLock}.
     */
    private void flushPendingStationaryEntities() {
        if (pendingStationaryEntities.isEmpty()) return;

        stationaryEntities.addAll(pendingStationaryEntities);
        pendingStationaryEntities.clear();
        staticGridDirty = true;
    }

    /**
     * Works out the most food this world can hold, and how much room food has to grow on fresh soil.
     * Call whenever the soil starts over or the terrain changes.
     * After a terrain edit the soil isn't fresh anymore, so the soil as it is then becomes the new reference.
     */
    private void updateFoodLimits() {
        // Every region's limit added up, so the whole world can't hold more than its regions can between them
        maximumFoodCount = (int) Math.round(fertilityMap.getTotalFoodCapacity());
        freshSoilSpawnWeight = fertilityMap.getTotalSpawnWeight();
    }

    /**
     * @return How much of this world can grow food, from 0 to 1. See {@link FertilityMap#calculateGrowingCapacityShare}.
     *         Only meaningful once a world has been started, so it can be used while populating a new one.
     */
    public double calculateFoodGrowingCapacityShare(double fullTileHabitatWeight) {
        return fertilityMap.calculateGrowingCapacityShare(fullTileHabitatWeight);
    }

    /**
     * @return The biggest max size any of the game's food types can have
     */
    private double calculateLargestPossibleFoodSize() {
        double largestFoodSize = 0;
        for (Food.FoodType foodType : foodTypes) {
            largestFoodSize = Math.max(largestFoodSize, foodType.getLargestMaxSize());
        }
        return largestFoodSize;
    }

    /**
     * Zooms and moves the camera so the whole world fits in the view, in the middle of it.
     */
    public void fitWorldInView() {
        scale = Math.min(getWidth() / worldWidth, getHeight() / worldHeight);
        translateX = (getWidth() - worldWidth * scale) / 2;
        translateY = (getHeight() - worldHeight * scale) / 2;
        followingSelected = false;
    }

    public void resetCamera(double windowWidth) {
        scale = windowWidth / worldWidth;
        translateX = 0;
        translateY = 0;
        followingSelected = false;
    }

    private void updateStationaryEntityStates() {
        for (StationaryEntity entity : stationaryEntities) {
            entity.updateWorldState();
        }
    }


    public void clearSelectedAgent() {
        selectAgent(null);
    }

    /**
     * Selects {@code agent}, so the inspector shows it.
     */
    public void selectAgent(@Nullable Agent agent) {
        selectedAgent = agent;
        followingSelected = false;
    }

    public void addEntity(Entity entity) {
        if (entity instanceof MobileEntity mEntity) {
            pendingMobileEntities.add(mEntity);
            statsRecorder.recordBirth();
        } else if (entity instanceof StationaryEntity sEntity) {
            pendingStationaryEntities.add(sEntity);
            entity.onRegistered();
            if (sEntity instanceof Food) fertilityMap.registerExistingFood(sEntity.getPosition());
        }
    }

    public void removeEntity(Entity entity) {
        if (entity instanceof MobileEntity mEntity) {
            mobileEntitiesToRemove.add(mEntity);
            if (mEntity instanceof Agent agent) {
                statsRecorder.recordDeath(agent.getAgeInTicks());
            }
        } else if (entity instanceof StationaryEntity sEntity) {
            stationaryEntitiesToRemove.add(sEntity);
        }
    }

    public Vector getSize() {
        return new Vector(worldWidth, worldHeight);
    }

    /**
     * Calls {@code visitor} for every entity other than {@code self} that is within {@code maxDistance} of it.
     * Static entities (food) are visited first, then mobile ones.
     * <p>
     * Safe to call from many threads at once, as long as nothing is rebuilding the grids.
     * </p>
     *
     * @param maxDistSquared {@code maxDistance * maxDistance}, passed in so callers can cache it.
     */
    public void visitEntitiesInRange(@NotNull Entity self, double maxDistance, double maxDistSquared,
                                     @NotNull SpatialGrid.Visitor stationaryVisitor,
                                     @NotNull SpatialGrid.Visitor mobileVisitor) {
        double px = self.x();
        double py = self.y();
        staticGrid.forEachInRange(self, px, py, maxDistance, maxDistSquared, stationaryVisitor);
        agentGrid.forEachInRange(self, px, py, maxDistance, maxDistSquared, mobileVisitor);
    }

    /**
     * Adds every entity that {@code entity} is colliding with, and that satisfies {@code requirement}, to {@code out}.
     * Lets callers reuse one list instead of allocating one per query.
     */
    public void collectCollisions(@NotNull Entity entity, BiPredicate<Entity, Entity> collisionRequirement, @NotNull List<Entity> out, Consumer<Entity> onAgentCollision) {
        if (!entity.isRegistered()) {
            return;
        }
        staticGrid.collectCollisions(entity, collisionRequirement, out);
        agentGrid.collectCollisions(entity, collisionRequirement, out, onAgentCollision);
    }

    public TerrainType getTerrainType(double worldX, double worldY) {
        // Clamped to the nearest tile, since an agent pushed against the far edge of the world sits just past the last
        // tile (and a world whose size isn't a whole number of tiles has a sliver past it). Anything further out, like
        // the end of a ray that goes past the edge, gets the terrain at the edge.
        int terrainX = Math.clamp((long) (worldX / TERRAIN_RESOLUTION_RATIO), 0, terrainWidthInTiles - 1);
        int terrainY = Math.clamp((long) (worldY / TERRAIN_RESOLUTION_RATIO), 0, terrainHeightInTiles - 1);
        return terrainTypesByOrdinal[terrainOrdinalGrid[terrainX * terrainHeightInTiles + terrainY]];
    }

    public TerrainType getTerrainType(@NotNull Vector position) {
        return getTerrainType(position.x(), position.y());
    }

    public TerrainType getTerrainType(@NotNull Entity entity) {
        return getTerrainType(entity.getPosition());
    }

    public void countPredation() {
        numPredationsCounter++;
        statsRecorder.recordPredation();
    }


    @Override
    public boolean isResizable() {
        return true;
    }

    @Override
    public double prefWidth(double height) {
        return getWidth();
    }

    @Override
    public double prefHeight(double width) {
        return getHeight();
    }

    public double getFrameRate() {
        return graphicsClock.getFormattedUpdateRate(2);
    }

    public double getSimUpdateRate() {
        return simClock.getFormattedUpdateRate(2);
    }

    public int getNumAgents() {
        int num = 0;
        for (Entity entity : mobileEntities) {
            if (entity instanceof Agent) {
                num++;
            }
        }
        return num;
    }

    public void setDebugMode(boolean debugMode) {
        this.debugMode = debugMode;
        // A running simulation fills in the overlay on its own within a moment. A paused one never would, so it's
        // filled in here. The simulation thread is waiting while paused, so taking its lock doesn't hold anything up.
        if (debugMode && !simRunning) {
            synchronized (pauseLock) {
                updateFertilityOverlayPixels();
            }
            resetCanvas();
        }
    }

    /**
     * Colors every tile by how far its soil is from its normal level: green for hotspots, red for grazed-out soil,
     * and nothing for soil that is about normal. Callers must hold {@link #pauseLock}, since the fertility map isn't thread safe.
     */
    private void updateFertilityOverlayPixels() {
        int widthInTiles = fertilityMap.getWidthInTiles();
        int heightInTiles = fertilityMap.getHeightInTiles();
        if (widthInTiles <= 0 || heightInTiles <= 0) return;   // No world has been started yet

        int[] pixels = fertilityOverlayPixels;
        if (pixels == null || pixels.length != widthInTiles * heightInTiles) {
            pixels = new int[widthInTiles * heightInTiles];
        }
        for (int tileY = 0; tileY < heightInTiles; tileY++) {
            int rowStart = tileY * widthInTiles;
            for (int tileX = 0; tileX < widthInTiles; tileX++) {
                pixels[rowStart + tileX] = calculateFertilityOverlayColor(fertilityMap.getRelativeFertility(tileX, tileY));
            }
        }

        fertilityOverlayWidthInTiles = widthInTiles;
        fertilityOverlayHeightInTiles = heightInTiles;
        fertilityOverlayPixels = pixels;
        fertilityOverlayVersion++;
    }

    /**
     * @param relativeFertility The tile's soil compared with its normal level, see {@link FertilityMap#getRelativeFertility}
     * @return The ARGB color to tint the tile with
     */
    private static int calculateFertilityOverlayColor(double relativeFertility) {
        double distanceFromNormal = relativeFertility - 1;
        if (Math.abs(distanceFromNormal) < FERTILITY_OVERLAY_DEAD_ZONE) return 0;   // Fully transparent

        boolean isHotspot = distanceFromNormal > 0;
        // Used-up soil can only fall to 0, one baseline below normal, so it reaches the strongest tint there
        double tintStrength = isHotspot
                ? Math.min(distanceFromNormal / FERTILITY_OVERLAY_FULL_HOTSPOT, 1.0)
                : Math.min(-distanceFromNormal, 1.0);
        int alpha = (int) Math.round(tintStrength * FERTILITY_OVERLAY_MAX_OPACITY * 255);
        return (alpha << 24) | (isHotspot ? HOTSPOT_TINT_RGB : DEPLETED_TINT_RGB);
    }

    /**
     * Draws the fertility overlay over the terrain, copying the newest colors into its image first if they've changed.
     * Must be called on the JavaFX thread, with the camera transform already set.
     */
    private void drawFertilityOverlay() {
        int[] pixels = fertilityOverlayPixels;
        int widthInTiles = fertilityOverlayWidthInTiles;
        int heightInTiles = fertilityOverlayHeightInTiles;
        // The simulation thread may be partway through switching to a new size, so skip this frame if they disagree
        if (pixels == null || pixels.length != widthInTiles * heightInTiles) return;

        int version = fertilityOverlayVersion;
        if (fertilityOverlayImage == null || fertilityOverlayImage.getWidth() != widthInTiles
                || fertilityOverlayImage.getHeight() != heightInTiles) {
            fertilityOverlayImage = new WritableImage(widthInTiles, heightInTiles);
            fertilityOverlayVersionDrawn = -1;
        }
        if (version != fertilityOverlayVersionDrawn) {
            fertilityOverlayImage.getPixelWriter().setPixels(0, 0, widthInTiles, heightInTiles,
                    PixelFormat.getIntArgbInstance(), pixels, 0, widthInTiles);
            fertilityOverlayVersionDrawn = version;
        }
        gc.drawImage(fertilityOverlayImage, 0, 0, widthInTiles * TERRAIN_RESOLUTION_RATIO, heightInTiles * TERRAIN_RESOLUTION_RATIO);
    }

    public void setBrushSize(int brushRadius) {
        this.brushSize = Math.max(0, brushRadius); // Prevent negative radius
    }

    public void setBrushTool(@NotNull BrushTool brushTool) {
        this.brushTool = brushTool;
    }

    public boolean isEditMode() {
        return mode == Mode.EDIT;
    }

    /**
     * @return The point in the world that is at the center of the window right now
     */
    /**
     * @return Where in the world a point on the screen (in this canvas's own coordinates) is
     */
    public @NotNull Vector screenToWorld(double screenX, double screenY) {
        return new Vector((screenX - translateX) / scale, (screenY - translateY) / scale);
    }

    /**
     * @return How many pixels on the screen one unit of the world takes up right now
     */
    public double getZoom() {
        return scale;
    }

    /**
     * @param worldOverlayPainter Draws over the world each frame, after the agents, with the camera's transform already
     *                            applied. It should leave the graphics context as it found it. {@code null} to stop.
     */
    public void setWorldOverlayPainter(@Nullable Consumer<GraphicsContext> worldOverlayPainter) {
        this.worldOverlayPainter = worldOverlayPainter;
    }

    /**
     * @return Every agent (and other moving entity) in the world. Safe to loop over from any thread, but it can't be changed.
     */
    public @NotNull List<MobileEntity> getMobileEntities() {
        return Collections.unmodifiableList(mobileEntities);
    }

    /**
     * Calls {@code action} with every living agent, including ones born this step that haven't been added yet. Must be
     * called on the simulation thread while it runs.
     */
    public void forEachLivingAgent(@NotNull Consumer<Agent> action) {
        for (Collection<MobileEntity> entities : List.<Collection<MobileEntity>>of(mobileEntities, pendingMobileEntities)) {
            for (MobileEntity entity : entities) {
                if (entity instanceof Agent agent && agent.isAlive()) action.accept(agent);
            }
        }
    }

    /**
     * @return Traits no agent's children get changed, on top of each agent's own freezes
     */
    public @NotNull FrozenTraits getGloballyFrozenTraits() {
        return globallyFrozenTraits;
    }

    /**
     * @param frozenTraits Traits no agent's children get changed from now on, for the rest of this game.
     *                     {@link FrozenTraits#NONE} lifts the freeze.
     */
    public void setGloballyFrozenTraits(@NotNull FrozenTraits frozenTraits) {
        globallyFrozenTraits = frozenTraits;
    }

    public @NotNull Vector getViewCenterWorldPosition() {
        return new Vector((getWidth() / 2.0 - translateX) / scale, (getHeight() / 2.0 - translateY) / scale);
    }

    /**
     * Moves the camera so that {@code agent} is in the middle of the window, zooming in if the view is too far out to see it.
     * The camera then keeps following the agent until {@link #stopFollowing()} is called or the camera is moved by hand.
     */
    public void goToAgent(@NotNull Agent agent) {
        scale = Math.clamp(Math.max(scale, GO_TO_AGENT_MIN_SCALE), calculateMinimumZoom(), MAX_ZOOM);
        centerCameraOn(agent);
        followingSelected = true;
    }

    /**
     * @return The furthest out the camera can zoom. It depends on the world's size, so any world can be seen whole,
     * but not shrunk to a speck in the middle of the window.
     */
    private double calculateMinimumZoom() {
        double zoomThatFitsWorld = Math.min(getWidth() / worldWidth, getHeight() / worldHeight);
        return Math.min(zoomThatFitsWorld * MIN_ZOOM_AS_SHARE_OF_WORLD_FIT, MAX_ZOOM);
    }

    /**
     * Moves the camera so that {@code agent} is in the middle of the window, without changing the zoom.
     */
    private void centerCameraOn(@NotNull Agent agent) {
        translateX = getWidth() / 2.0 - agent.x() * scale;
        translateY = getHeight() / 2.0 - agent.y() * scale;
    }

    public boolean isFollowingSelected() {
        return followingSelected;
    }

    public void stopFollowing() {
        followingSelected = false;
    }

    public void setBrush(TerrainType newBrush) {
        this.currentBrush = gameVersionOf(newBrush);
    }

    /**
     * @param onTerrainTypesChanged Called on the JavaFX thread whenever the game's terrain types change: when a game
     *                              starts or is loaded, or a terrain with terrain types the game didn't have is loaded into it
     */
    public void setOnTerrainTypesChanged(@Nullable Runnable onTerrainTypesChanged) {
        this.onTerrainTypesChanged = onTerrainTypesChanged;
    }

    public void setOnSimulationFailed(@NotNull Consumer<Throwable> onSimulationFailed) {
        this.onSimulationFailed = onSimulationFailed;
    }

    public void setMaxSimUpdateRate(double maxSimUpdateRate) {
        simClock.setMaxRate(maxSimUpdateRate);
    }

    private void applyMaxFramesPerSecond(int maxFramesPerSecond) {
        minimumNanosPerFrame = NANOS_PER_SECOND / maxFramesPerSecond;
    }

    public double getListMs() {
        return listMs;
    }

    public double getStepMs() {
        return stepMs;
    }

    public double getDecideMs() {
        return decideMs;
    }

    public int getTerrainWidth() {
        return terrainData.length;
    }

    public int getTerrainHeight() {
        return terrainData[0].length;
    }

    public int getCurrentTick() {
        return currentTick;
    }

    /**
     * @return How many predations there have been since this was last called
     */
    public int getNumPredations() {
        return numPredations.getAndSet(0);
    }

    public Agent getSelectedAgent() {
        return selectedAgent;
    }

    public @NotNull StatsRecorder getStatsRecorder() {
        return statsRecorder;
    }

    public @NotNull LearnedDifficultyController getDifficultyController() {
        return difficultyController;
    }

    /**
     * @return How hard this world is right now
     */
    public @NotNull Difficulty getDifficulty() {
        return difficulty;
    }

    /**
     * @param difficultyHeld Whether the difficulty stays where it is put, instead of annealing as the game goes on.
     *                       Neither the learned controller nor the rule-based annealing moves it while it is held.
     */
    public void setDifficultyHeld(boolean difficultyHeld) {
        this.difficultyHeld = difficultyHeld;
    }

    /**
     * Starts this world over on the terrain and with the foods it already has. Everything in it is removed, and
     * {@code populateWorld} fills it again, on fresh soil. Unlike {@link #startNewWorld}, nothing is drawn, so this can be
     * called from any thread, for a world that isn't shown, like the Lab's training arenas, which start over for every trial.
     * Like a new world, it starts at the easiest difficulty with nothing frozen. The world must not be running.
     */
    public void startOverWithoutDrawing(@NotNull Runnable populateWorld) {
        synchronized (pauseLock) {
            clearWorld();
            populateNewWorld(populateWorld);
        }
    }

    /**
     * Runs {@code tickCount} ticks of the simulation on the calling thread, as fast as it can, instead of on the world's
     * own simulation thread. For worlds that aren't shown and aren't running, like the Lab's training arenas.
     */
    public void runTicksOnThisThread(int tickCount) {
        synchronized (pauseLock) {
            if (simRunning) throw new IllegalStateException("A running world is already being stepped by its own simulation thread.");
            // simulationStep only steps a running world. The simulation thread can't wake up and step it too, since this holds the lock.
            simRunning = true;
            try {
                for (int tickIndex = 0; tickIndex < tickCount; tickIndex++) {
                    simulationStep();
                }
            } finally {
                simRunning = false;
            }
        }
    }

    /**
     * @return The food types this game is played with, in the order agents' preferences and saves refer to them by
     */
    public @NotNull List<Food.FoodType> getFoodTypes() {
        return foodTypes;
    }

    public int getFoodTypeCount() {
        return foodTypes.size();
    }

    /**
     * @return The terrain types this game is played with, by ordinal
     */
    public @NotNull List<TerrainType> getTerrainTypes() {
        return terrainTypes;
    }

    public void flushPendingMobileEntities() {
        synchronized (pauseLock) {
            if (!pendingMobileEntities.isEmpty()) {
                for (Entity entity : pendingMobileEntities) {
                    entity.onRegistered();
                }
                mobileEntities.addAll(pendingMobileEntities);
                pendingMobileEntities.clear();
            }
            if (staticGridDirty) {
                staticGridDirty = false;
                staticGrid.rebuild(stationaryEntities);
            }
            agentGrid.rebuild(mobileEntities);
//            agentGridCurrent = true;
        }
    }

    /**
     * @return The agents' average radius as of the last tick
     */
    public double getAverageSize() {
        return averageSize;
    }

    /**
     * @return How many plants there are right now
     */
    public int getFoodCount() {
        return stationaryEntities.size();
    }

    /**
     * @return The most plants this world can hold, see {@link #updateFoodLimits}
     */
    public int getMaximumFoodCount() {
        return maximumFoodCount;
    }

    /**
     * @return How good the soil is right now compared with fresh soil, where 1 is as good, or {@code NaN} before any food has grown
     */
    public double getSoilQuality() {
        return latestSoilQuality;
    }
}