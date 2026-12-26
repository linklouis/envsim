package edu.msoe.envsim.utilities.apputils.ui.menu;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.BuiltInTerrains;
import edu.msoe.envsim.utilities.apputils.GameSnapshot;
import edu.msoe.envsim.utilities.apputils.GameSnapshot.Header;
import edu.msoe.envsim.utilities.apputils.NewGameSetup;
import edu.msoe.envsim.utilities.apputils.TerrainLibrary;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.apputils.ui.common.ExplainedButton;
import edu.msoe.envsim.utilities.apputils.ui.common.Popups;
import edu.msoe.envsim.utilities.apputils.ui.game.EnvironmentManagerDialog;
import edu.msoe.envsim.utilities.apputils.ui.lab.LabPane;
import edu.msoe.envsim.utilities.simutils.TerrainGrid;
import edu.msoe.envsim.utilities.simutils.TerrainBlendRadii;
import edu.msoe.envsim.utilities.simutils.TerrainShading;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.ImageView;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createButtonRow;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createCaption;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createMediumButton;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.createPageTitle;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.markAsPrimary;
import static edu.msoe.envsim.utilities.apputils.ui.common.UiControls.markAsDanger;

/**
 * The main menu. It is an overlay that gets added on top of the game pane (like {@link EnvironmentManagerDialog}),
 * so the single {@link Environment} and its simulation thread keep living underneath it.
 * <p>
 * Pages: home (Resume / New Game / Save Game / Load Game / Go to Lab / Settings / Quit), New Game
 * (pick the starting terrain, or delete one), Set Up Game (how many agents, how much food and so on), Settings,
 * Save Game (name a save or overwrite one), and Load Game (pick a save). Agents, foods, terrain types and terrains are
 * made in the Lab (see {@link LabPane}).
 * </p>
 */
public class MainMenuPane extends StackPane {
    /**
     * What the menu asks the rest of the app to do.
     */
    public interface Actions {
        /** Replaces the world with a fresh one on {@code terrainFile}, started the way {@code setup} says, and starts it. */
        void startNewGame(@NotNull File terrainFile, @NotNull NewGameSetup setup);

        /** How many agents a new game starts with on a terrain this size, for a {@link NewGameSetup#agentPercentage()}. */
        int countStartingAgents(@NotNull TerrainGrid.Size terrainSize, int agentPercentage);

        /**
         * Opens the terrain editor on top of the menu. It edits {@code terrainFile}, or starts on its
         * New Terrain page if that is {@code null}.
         */
        void openTerrainEditor(@Nullable File terrainFile);

        /** Opens the Lab on top of the menu. */
        void openLab();

        /**
         * Writes the current game to {@code saveFile}. The returned future completes when the file is written,
         * or fails if it couldn't be.
         */
        @NotNull CompletableFuture<Void> saveGame(@NotNull File saveFile);

        /**
         * Replaces the current game with the one in {@code saveFile} and starts it. The returned future completes
         * once the game is running, or fails (leaving the current game alone) if the file couldn't be loaded.
         */
        @NotNull CompletableFuture<Void> loadGame(@NotNull File saveFile);

        /** Shows a short message over the game, for things that have no window of their own to report in. */
        void showMessage(@NotNull String message);

        /**
         * Runs {@code leave}, which replaces the current game with the one in {@code saveFile}. If the current game has
         * changes that aren't saved, the player is asked about them first, and can still stay.
         */
        void leaveGameToLoad(@NotNull File saveFile, @NotNull Runnable leave);

        /** Called after {@code saveFile} has been deleted, so nothing keeps writing to it. */
        void onSaveDeleted(@NotNull File saveFile);

        void quit();
    }

    public static final File TERRAIN_DIRECTORY = new File("environments");
    public static final String TERRAIN_EXTENSION = ".terrain";
    /** The terrain that becomes the default when the default terrain is deleted. It is built in, so it is always there. */
    private static final String FALLBACK_DEFAULT_TERRAIN_NAME = "Standard";
    public static final String WHY_BUILT_IN_TERRAINS_STAY = "Built-in terrains are written again every time MicroLife starts, so they can't be deleted.";
    private static final String NO_TERRAIN_PICKED = "Pick a terrain first.";
    private static final File SAVE_DIRECTORY = new File("saves");
    private static final String SAVE_EXTENSION = ".envsave";

    private static final int THUMBNAIL_WIDTH = 200;
    private static final int THUMBNAIL_HEIGHT = 120;
    private static final int SAVE_THUMBNAIL_WIDTH = 80;
    private static final int SAVE_THUMBNAIL_HEIGHT = 48;
    private static final double BYTES_PER_MEGABYTE = 1_000_000;
    /** What a terrain that can't be read is shown as. */
    private static final int UNREADABLE_THUMBNAIL_ARGB = 0xFFA9A9A9;
    private static final int MAX_SAVE_NAME_LENGTH = 80;
    private static final int DOUBLE_CLICK_COUNT = 2;
    /** Windows doesn't allow most of these in file names. The % is here because it is what the others are written as. */
    private static final String CHARACTERS_TO_ESCAPE_IN_FILE_NAMES = "\\/:*?\"<>|%";
    private static final Pattern ESCAPED_CHARACTER = Pattern.compile("%([0-9A-F]{2})");

    private static final String CARD_SHAPE = "-fx-background-radius: 8; -fx-border-radius: 8; -fx-padding: 12;";
    private static final String CARD_COLORS_NORMAL = "-fx-background-color: rgba(45, 45, 45, 0.9); -fx-border-color: #555;";
    private static final String CARD_COLORS_SELECTED = "-fx-background-color: rgba(60, 100, 140, 0.9); -fx-border-color: #88c0d0; -fx-border-width: 2;";
    private static final String CARD_COLORS_INCOMPATIBLE = "-fx-background-color: rgba(90, 45, 45, 0.9); -fx-border-color: #a55;";
    private static final String CARD_COLORS_INCOMPATIBLE_SELECTED = "-fx-background-color: rgba(120, 55, 55, 0.95); -fx-border-color: #ff8888; -fx-border-width: 2;";
    private static final String STATUS_STYLE_NORMAL = "-fx-text-fill: #88c0d0;";
    private static final String STATUS_STYLE_ERROR = "-fx-text-fill: #ff8888;";

    private static final DateTimeFormatter SAVE_DATE_FORMAT =
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withLocale(Locale.US);
    private static final DateTimeFormatter DEFAULT_SAVE_NAME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm");

    private record TerrainCard(File file, String name, boolean compatible, VBox node, Label nameLabel) {
    }

    /**
     * @param header  {@code null} if the file couldn't be read at all
     * @param problem {@code null} if the save can be loaded, otherwise why it can't
     */
    private record SaveCard(File file, String name, @Nullable Header header,
                            @Nullable String problem, HBox node) {
        boolean loadable() {
            return problem == null;
        }
    }

    /** How much of the background shows through. The rest is a dark layer over it, so the menu stays easy to read. */
    private static final String BACKGROUND_DIMMER_STYLE = "-fx-background-color: rgba(21, 21, 21, 0.62);";

    private final StackPane gamePane;
    private final Environment environment;
    private final Actions actions;

    /** The default terrain, drawn behind the menu */
    private final ImageView backgroundView = new ImageView();
    private @Nullable String backgroundTerrainName = null;
    private long backgroundTerrainModifiedTime = 0;
    private @Nullable TerrainBlendRadii backgroundBlendRadii = null;
    private long backgroundTerrainLibraryModifiedTime = -1;

    private final List<VBox> pages = new ArrayList<>();
    private final VBox homePage;
    private final VBox newGamePage;
    private final VBox gameSetupPage;
    private final VBox savePage;
    private final VBox loadPage;
    private final VBox settingsPage;
    private final SettingsContent settingsContent = new SettingsContent();

    private final Button resumeButton;
    private final Button saveGameButton;

    private final TilePane terrainTilePane = new TilePane();
    private final List<TerrainCard> terrainCards = new ArrayList<>();
    private final Button setUpGameButton;
    private final Button setDefaultTerrainButton;
    private final Button editTerrainButton;
    private final ExplainedButton deleteTerrainButton;

    private final GameSetupContent gameSetupContent = new GameSetupContent(AppSettings.getNewGameSetup());
    private final Label gameSetupTerrainLabel = createCaption("");

    private final TextField saveNameField = new TextField();
    private final SaveList saveList = new SaveList(this::onSavePageCardClicked, _ -> { });
    private final Label saveStatusLabel = new Label();
    private final Button saveBackButton;
    private final Button confirmSaveButton;

    private final SaveList loadList = new SaveList(this::onLoadPageCardClicked, _ -> loadSelectedGame());
    private final Label loadStatusLabel = new Label();
    private final Button loadBackButton;
    private final Button confirmLoadButton;
    private final Button deleteSaveButton;

    private boolean gameInProgress = false;
    private boolean simulationWasRunning = false;
    private boolean busy = false;
    /** Whether the menu was opened straight onto the Save Game page, so Back returns to the game instead of the home page. */
    private boolean savePageOpenedDirectly = false;
    private File selectedTerrainFile = null;

    /**
     * @param gamePane    The pane this menu covers while it is open
     * @param environment The environment to pause while the menu is open
     * @param actions     What the menu's buttons do
     */
    public MainMenuPane(@NotNull StackPane gamePane, @NotNull Environment environment, @NotNull Actions actions) {
        this.gamePane = gamePane;
        this.environment = environment;
        this.actions = actions;

        // Opaque on purpose: before the first game starts the canvas underneath is still blank
        setStyle("-fx-background-color: #151515;");
        setAlignment(Pos.CENTER);
        setMaxWidth(Double.MAX_VALUE);
        setMaxHeight(Double.MAX_VALUE);

        // ---- Home page ----
        Label titleLabel = new Label("MicroLife");
        titleLabel.getStyleClass().add("title-label");
        titleLabel.setStyle("-fx-font-size: 40px;");

//        Label subtitleLabel = new Label("Evolving agent simulation");
//        subtitleLabel.getStyleClass().add("caption-label");

        resumeButton = createMenuButton("Resume", this::resume);
        Button newGameButton = createMenuButton("New Game", this::showNewGamePage);
        saveGameButton = createMenuButton("Save Game", this::showSavePage);
        Button loadGameButton = createMenuButton("Load Game", this::showLoadPage);
        Button labButton = createMenuButton("Go to Lab", actions::openLab);
        Button settingsButton = createMenuButton("Settings", this::showSettingsPage);
        Button quitButton = createMenuButton("Quit", actions::quit);
        markAsDanger(quitButton);

        homePage = new VBox(14, titleLabel, resumeButton, newGameButton, saveGameButton, loadGameButton, labButton, settingsButton, quitButton);
        homePage.setAlignment(Pos.CENTER);
        homePage.setPadding(new Insets(40, 60, 40, 60));
        homePage.getStyleClass().add("panel");
        homePage.setMaxWidth(USE_PREF_SIZE);
        homePage.setMaxHeight(USE_PREF_SIZE);
//        VBox.setMargin(subtitleLabel, new Insets(0, 0, 18, 0));

        // ---- New Game page ----
        Label newGameTitleLabel = createPageTitle("New Game");
        Label terrainPromptLabel = createCaption("Choose a starting terrain");

        terrainTilePane.setHgap(20);
        terrainTilePane.setVgap(20);
        terrainTilePane.setPrefColumns(3);
        terrainTilePane.setAlignment(Pos.TOP_CENTER);

        ScrollPane terrainScrollPane = createScrollPane(terrainTilePane);

        Button newGameBackButton = createMediumButton("Back", this::showHomePage);
        Button newTerrainButton = createMediumButton("New Terrain", () -> actions.openTerrainEditor(null));
        editTerrainButton = createMediumButton("Edit Terrain", this::editSelectedTerrain);
        setDefaultTerrainButton = createMediumButton("Set as Default", this::saveSelectedTerrainAsDefault);
        setUpGameButton = createMediumButton("Next", this::showGameSetupPage);
        markAsPrimary(setUpGameButton);
        Button deleteButton = createMediumButton("Delete", this::deleteSelectedTerrain);
        markAsDanger(deleteButton);
        deleteTerrainButton = new ExplainedButton(deleteButton);

        newGamePage = createDialogPage(newGameTitleLabel, terrainPromptLabel, terrainScrollPane,
                createButtonRow(newGameBackButton, deleteTerrainButton, newTerrainButton, editTerrainButton, setDefaultTerrainButton, setUpGameButton));

        // ---- Set Up Game page ----
        Label gameSetupTitleLabel = createPageTitle("Set Up Game");

        Button gameSetupBackButton = createMediumButton("Back", this::showNewGamePage);
        Button resetSetupButton = createMediumButton("Reset to Defaults", gameSetupContent::resetToDefaults);
        Button startGameButton = createMediumButton("Start", this::startSelectedTerrain);
        markAsPrimary(startGameButton);

        gameSetupPage = createDialogPage(gameSetupTitleLabel, gameSetupTerrainLabel, createScrollPane(gameSetupContent),
                createButtonRow(gameSetupBackButton, resetSetupButton, startGameButton));

        // ---- Save Game page ----
        Label saveTitleLabel = createPageTitle("Save Game");
        Label savePromptLabel = createCaption("Name your save, or click an existing one to overwrite it");

        saveNameField.setPromptText("Save name");
        saveNameField.setStyle("-fx-control-inner-background: #333; -fx-text-fill: white; -fx-prompt-text-fill: #aaa; -fx-font-size: 14px; -fx-padding: 8;");
        saveNameField.setFocusTraversable(false);
        saveNameField.setOnAction(_ -> saveGame());

        saveBackButton = createMediumButton("Back", this::goBackFromSavePage);
        confirmSaveButton = createMediumButton("Save", this::saveGame);
        markAsPrimary(confirmSaveButton);

        savePage = createDialogPage(saveTitleLabel, savePromptLabel, saveNameField, createScrollPane(saveList.container),
                saveStatusLabel, createButtonRow(saveBackButton, confirmSaveButton));

        // ---- Load Game page ----
        Label loadTitleLabel = createPageTitle("Load Game");
        Label loadPromptLabel = createCaption("Choose a saved game");

        loadBackButton = createMediumButton("Back", this::showHomePage);
        confirmLoadButton = createMediumButton("Load", this::loadSelectedGame);
        markAsPrimary(confirmLoadButton);
        deleteSaveButton = createMediumButton("Delete", this::deleteSelectedSave);
        markAsDanger(deleteSaveButton);

        loadPage = createDialogPage(loadTitleLabel, loadPromptLabel, createScrollPane(loadList.container),
                loadStatusLabel, createButtonRow(loadBackButton, deleteSaveButton, confirmLoadButton));

        // ---- Settings page ----
        Label settingsTitleLabel = createPageTitle("Settings");
        Button settingsBackButton = createMediumButton("Back", this::showHomePage);

        // The settings scroll on their own, beside their list of categories
        settingsPage = createDialogPage(settingsTitleLabel, settingsContent, createButtonRow(settingsBackButton));

        setupBackground();

        pages.addAll(List.of(homePage, newGamePage, gameSetupPage, savePage, loadPage, settingsPage));
        getChildren().addAll(pages);
        showHomePage();
    }

    /**
     * Puts the default terrain behind the pages, filling the whole menu (and cut off where it doesn't fit), under a dark layer.
     */
    private void setupBackground() {
        backgroundView.setSmooth(true);
        backgroundView.setMouseTransparent(true);
        // Without this the picture would be laid out as if it had its full size, and push the window bigger
        backgroundView.setManaged(false);

        Region dimmer = new Region();
        dimmer.setStyle(BACKGROUND_DIMMER_STYLE);
        dimmer.setMouseTransparent(true);

        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);

        widthProperty().addListener(_ -> fitBackgroundToMenu());
        heightProperty().addListener(_ -> fitBackgroundToMenu());
        getChildren().addAll(backgroundView, dimmer);
    }

    private void fitBackgroundToMenu() {
        Image background = backgroundView.getImage();
        if (background == null || getWidth() <= 0 || getHeight() <= 0) return;

        double scaleToCover = Math.max(getWidth() / background.getWidth(), getHeight() / background.getHeight());
        double pictureWidth = background.getWidth() * scaleToCover;
        double pictureHeight = background.getHeight() * scaleToCover;
        backgroundView.setFitWidth(pictureWidth);
        backgroundView.setFitHeight(pictureHeight);
        backgroundView.setPreserveRatio(false);
        // Centered, so what is cut off is split between both sides
        backgroundView.setLayoutX((getWidth() - pictureWidth) / 2);
        backgroundView.setLayoutY((getHeight() - pictureHeight) / 2);
    }

    /**
     * Shows the default terrain as the background, if it isn't already. The terrain is read and drawn on a background
     * thread, so the menu doesn't wait for it. If it can't be read, the background is left plain.
     */
    private void updateBackground() {
        String terrainName = AppSettings.getDefaultTerrainName();
        File terrainFile = new File(TERRAIN_DIRECTORY, terrainName + TERRAIN_EXTENSION);
        long modifiedTime = terrainFile.lastModified();
        TerrainBlendRadii blendRadii = AppSettings.getEffectiveTerrainBlendRadii();
        long terrainLibraryModifiedTime = TerrainLibrary.lastModified();
        if (terrainName.equals(backgroundTerrainName) && modifiedTime == backgroundTerrainModifiedTime
                && blendRadii.equals(backgroundBlendRadii) && terrainLibraryModifiedTime == backgroundTerrainLibraryModifiedTime) return;

        backgroundTerrainName = terrainName;
        backgroundTerrainModifiedTime = modifiedTime;
        backgroundBlendRadii = blendRadii;
        backgroundTerrainLibraryModifiedTime = terrainLibraryModifiedTime;
        List<TerrainType> libraryTerrainTypes = TerrainLibrary.loadOrUseBuiltIn();
        CompletableFuture
                .supplyAsync(() -> drawBackground(terrainFile, libraryTerrainTypes, blendRadii))
                .thenAccept(background -> Platform.runLater(() -> {
                    // Only the newest request counts, in case the default changed while this one was loading
                    if (!terrainName.equals(backgroundTerrainName)) return;
                    backgroundView.setSmooth(blendRadii.largest() > 0);
                    backgroundView.setImage(background);
                    fitBackgroundToMenu();
                }));
    }

    /**
     * @return A picture of the terrain with a pixel (or a few, if its edges are soft) for each tile, or {@code null} if it can't be read
     */
    private static @Nullable Image drawBackground(@NotNull File terrainFile, @NotNull List<TerrainType> libraryTerrainTypes,
                                                  @NotNull TerrainBlendRadii blendRadii) {
        try {
            // In the library's colors, the way it will look in a game
            TerrainGrid fileTerrain = TerrainGrid.load(terrainFile);
            TerrainGrid terrain = fileTerrain.withTerrainTypes(fileTerrain.terrainTypesToUseWith(libraryTerrainTypes));
            int widthInTiles = terrain.getWidth();
            int heightInTiles = terrain.getHeight();
            // A pixel per tile, which is about as much detail as the menu shows. A blend radius of zero gives plain tiles.
            TerrainShading.PictureArea wholeTerrain = new TerrainShading.PictureArea(0, 0, widthInTiles, heightInTiles, widthInTiles, heightInTiles);
            int[] pixels = TerrainShading.render(terrain::get, terrain.getTerrainTypes(), widthInTiles, heightInTiles, wholeTerrain,
                    0, 0, widthInTiles, heightInTiles, blendRadii);

            WritableImage picture = new WritableImage(widthInTiles, heightInTiles);
            picture.getPixelWriter().setPixels(0, 0, widthInTiles, heightInTiles, PixelFormat.getIntArgbInstance(), pixels, 0, widthInTiles);
            return picture;
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    /**
     * Shows the menu on top of the game and pauses the simulation if it was running.
     *
     * @param gameInProgress Whether a game has been started, which decides if Resume and Save Game are offered
     */
    public void open(boolean gameInProgress) {
        if (isShowing()) return;

        this.gameInProgress = gameInProgress;
        savePageOpenedDirectly = false;
        simulationWasRunning = environment.isSimulationRunning();
        if (simulationWasRunning) {
            environment.pauseSimulation();
        }

        resumeButton.setVisible(gameInProgress);
        resumeButton.setManaged(gameInProgress);
        saveGameButton.setVisible(gameInProgress);
        saveGameButton.setManaged(gameInProgress);
        saveStatusLabel.setText("");
        loadStatusLabel.setText("");
        showHomePage();

        gamePane.getChildren().add(this);
    }

    /**
     * Shows the menu on its Save Game page, so a game that has no save yet can be named.
     */
    public void openSavePage() {
        open(true);
        savePageOpenedDirectly = true;
        showSavePage();
    }

    /**
     * Shows the menu on its Set Up Game page, for starting a game on {@code terrainFile}. Works whether or not the menu is already open.
     *
     * @param gameInProgress Whether a game has been started, see {@link #open}
     */
    public void openGameSetupPage(@NotNull File terrainFile, boolean gameInProgress) {
        open(gameInProgress);
        selectedTerrainFile = terrainFile;
        showGameSetupPage();
    }

    public void close() {
        gamePane.getChildren().remove(this);
    }

    public boolean isShowing() {
        return getParent() != null;
    }

    /**
     * Escape goes back from any sub-page, and otherwise resumes the game if there is one.
     */
    public void onEscapePressed() {
        if (busy) return;

        if (homePage.isVisible()) {
            if (gameInProgress) resume();
        } else if (savePage.isVisible()) {
            goBackFromSavePage();
        } else if (gameSetupPage.isVisible()) {
            showNewGamePage();
        } else {
            showHomePage();
        }
    }

    /**
     * Enter goes on to setting up a game on the New Game page, starts it on the Set Up Game page, and loads the selected
     * save on the Load Game page. The save name field saves on Enter by itself, so this never consumes the key.
     */
    public void onEnterPressed() {
        if (newGamePage.isVisible()) {
            showGameSetupPage();
        } else if (gameSetupPage.isVisible()) {
            startSelectedTerrain();
        } else if (loadPage.isVisible()) {
            loadSelectedGame();
        }
    }

    private void resume() {
        close();
        // Only restart it if it was running when the menu opened, so edit mode and a manual pause are left alone
        if (simulationWasRunning) {
            environment.startSimulation();
        }
    }


    /*
     * Page switching:
     */

    private void showPage(@NotNull VBox pageToShow) {
        for (VBox page : pages) {
            boolean isTarget = (page == pageToShow);
            page.setVisible(isTarget);
            page.setManaged(isTarget);
        }
    }

    private void showHomePage() {
        showPage(homePage);
        updateBackground();
    }

    private void showNewGamePage() {
        showPage(newGamePage);
        refreshTerrainCards();
    }

    /**
     * Shows the page for setting up a game on the selected terrain.
     */
    private void showGameSetupPage() {
        if (selectedTerrainFile == null) return;

        TerrainGrid.Size terrainSize;
        try {
            terrainSize = TerrainGrid.readSize(selectedTerrainFile);
        } catch (IOException exception) {
            Popups.showError("Could Not Read Terrain", "Could not read '" + terrainNameOf(selectedTerrainFile) + "'.", exception.getMessage());
            return;
        }

        gameSetupTerrainLabel.setText(terrainNameOf(selectedTerrainFile) + ", " + UnitSystem.formatWholeNumber(terrainSize.width())
                + " by " + UnitSystem.formatWholeNumber(terrainSize.height()) + " tiles");
        gameSetupContent.refresh(agentPercentage -> actions.countStartingAgents(terrainSize, agentPercentage));
        showPage(gameSetupPage);
    }

    private void showSavePage() {
        showPage(savePage);
        saveStatusLabel.setText("");
        if (saveNameField.getText().isBlank()) {
            saveNameField.setText(createDefaultSaveName());
        }
        saveList.refresh();
    }

    private void showSettingsPage() {
        showPage(settingsPage);
        settingsContent.refresh();
    }

    private void showLoadPage() {
        showPage(loadPage);
        loadStatusLabel.setText("");
        loadList.refresh();
        updateLoadButtonState();
    }


    /*
     * New Game and Set Up Game pages:
     */

    private void startSelectedTerrain() {
        if (selectedTerrainFile != null) {
            NewGameSetup setup = gameSetupContent.getSetup();
            AppSettings.setNewGameSetup(setup);
            actions.startNewGame(selectedTerrainFile, setup);
        }
    }

    private void editSelectedTerrain() {
        if (selectedTerrainFile != null) {
            actions.openTerrainEditor(selectedTerrainFile);
        }
    }

    /**
     * Call when the terrain editor closes, so the New Game page shows what was made or changed there.
     *
     * @param savedTerrainFile The terrain that was last saved in the editor, or {@code null} if none was
     */
    public void onTerrainEditorClosed(@Nullable File savedTerrainFile) {
        if (!newGamePage.isVisible()) return;

        if (savedTerrainFile != null) {
            selectedTerrainFile = savedTerrainFile;
        }
        refreshTerrainCards();
    }

    private void deleteSelectedTerrain() {
        if (selectedTerrainFile == null) return;
        String terrainName = terrainNameOf(selectedTerrainFile);
        if (!deleteTerrainAfterAsking(selectedTerrainFile)) return;

        selectedTerrainFile = null;
        refreshTerrainCards();
        actions.showMessage("Deleted '" + terrainName + "'");
    }

    /**
     * @param terrainFile The terrain that is selected, or {@code null} if none is
     * @return Why it can't be deleted, or {@code null} if it can. Also used by the Lab.
     */
    public static @Nullable String describeWhyNotDeletable(@Nullable File terrainFile) {
        if (terrainFile == null) return NO_TERRAIN_PICKED;
        return BuiltInTerrains.includes(terrainNameOf(terrainFile)) ? WHY_BUILT_IN_TERRAINS_STAY : null;
    }

    /**
     * Deletes a terrain's file, after asking. The built-in terrains can't be deleted, since they are written
     * again every time the app starts. Deleting the default terrain makes Standard the default again.
     * Also used by the Lab.
     *
     * @return Whether the terrain was deleted. If it couldn't be, the player has been told why.
     */
    public static boolean deleteTerrainAfterAsking(@NotNull File terrainFile) {
        String terrainName = terrainNameOf(terrainFile);
        if (BuiltInTerrains.includes(terrainName)) return false;

        boolean confirmed = Popups.confirm("Delete Terrain", "Delete '" + terrainName + "'?",
                "This permanently deletes the terrain file. Saved games that were played on it still load, "
                        + "since each save keeps its own copy of the terrain. This can't be undone.");
        if (!confirmed) return false;

        try {
            Files.deleteIfExists(terrainFile.toPath());
        } catch (IOException exception) {
            Popups.showError("Delete Failed", "Could not delete '" + terrainName + "'.", exception.getMessage());
            return false;
        }

        if (terrainName.equals(AppSettings.getDefaultTerrainName())) {
            try {
                AppSettings.setDefaultTerrainName(FALLBACK_DEFAULT_TERRAIN_NAME);
            } catch (IOException exception) {
                Popups.showError("Save Failed", "Could not change the default terrain", exception.getMessage());
            }
        }
        return true;
    }

    private void saveSelectedTerrainAsDefault() {
        if (selectedTerrainFile == null) return;

        try {
            AppSettings.setDefaultTerrainName(terrainNameOf(selectedTerrainFile));
            updateTerrainCardAppearance();
        } catch (IOException exception) {
            Popups.showError("Save Failed", "Could not save the default terrain", exception.getMessage());
        }
    }

    private void refreshTerrainCards() {
        terrainTilePane.getChildren().clear();
        terrainCards.clear();

        File[] terrainFiles = TERRAIN_DIRECTORY.listFiles((_, fileName) -> fileName.endsWith(TERRAIN_EXTENSION));
        if (terrainFiles == null || terrainFiles.length == 0) {
            terrainTilePane.getChildren().add(new Label("No terrain files found in the 'environments' folder."));
            selectedTerrainFile = null;
            updateTerrainButtonStates();
            return;
        }
        Arrays.sort(terrainFiles);

        for (File terrainFile : terrainFiles) {
            TerrainCard card = buildTerrainCard(terrainFile);
            terrainCards.add(card);
            terrainTilePane.getChildren().add(card.node());
        }

        chooseInitialTerrainSelection();
        updateTerrainCardAppearance();
        updateTerrainButtonStates();
    }

    /**
     * Keeps the previous selection if it is still there, otherwise falls back to the saved default,
     * and finally to the first terrain that fits the world.
     */
    private void chooseInitialTerrainSelection() {
        for (TerrainCard card : terrainCards) {
            if (card.compatible() && card.file().equals(selectedTerrainFile)) return;
        }

        String defaultTerrainName = AppSettings.getDefaultTerrainName();
        TerrainCard firstCompatibleCard = null;
        for (TerrainCard card : terrainCards) {
            if (!card.compatible()) continue;
            if (firstCompatibleCard == null) firstCompatibleCard = card;
            if (card.name().equals(defaultTerrainName)) {
                selectedTerrainFile = card.file();
                return;
            }
        }
        selectedTerrainFile = (firstCompatibleCard != null) ? firstCompatibleCard.file() : null;
    }

    private @NotNull TerrainCard buildTerrainCard(@NotNull File terrainFile) {
        String terrainName = terrainNameOf(terrainFile);
        String incompatibilityReason = describeTerrainIncompatibility(terrainFile);
        boolean compatible = (incompatibilityReason == null);

        ImageView thumbnailView = new ImageView();
        showTerrainThumbnailWhenLoaded(terrainFile, thumbnailView, THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT);
        thumbnailView.setFitWidth(THUMBNAIL_WIDTH);
        thumbnailView.setFitHeight(THUMBNAIL_HEIGHT);
        thumbnailView.setPreserveRatio(true);

        Label nameLabel = new Label(terrainName);
        nameLabel.getStyleClass().add("title-label");
        nameLabel.setStyle("-fx-font-size: 14px;");

        VBox cardNode = new VBox(8, thumbnailView, nameLabel);
        cardNode.setAlignment(Pos.CENTER);

        if (compatible) {
            cardNode.setOnMouseClicked(event -> {
                selectedTerrainFile = terrainFile;
                updateTerrainCardAppearance();
                updateTerrainButtonStates();
                if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == DOUBLE_CLICK_COUNT) showGameSetupPage();
            });
        } else {
            Tooltip.install(cardNode, new Tooltip(incompatibilityReason));
        }

        return new TerrainCard(terrainFile, terrainName, compatible, cardNode, nameLabel);
    }

    private void updateTerrainCardAppearance() {
        String defaultTerrainName = AppSettings.getDefaultTerrainName();
        for (TerrainCard card : terrainCards) {
            boolean isSelected = card.file().equals(selectedTerrainFile);

            String colors;
            if (!card.compatible()) {
                colors = CARD_COLORS_INCOMPATIBLE;
            } else if (isSelected) {
                colors = CARD_COLORS_SELECTED;
            } else {
                colors = CARD_COLORS_NORMAL;
            }
            String cursor = card.compatible() ? "hand" : "default";
            card.node().setStyle(CARD_SHAPE + " -fx-cursor: " + cursor + "; " + colors);

            boolean isDefault = card.name().equals(defaultTerrainName);
            card.nameLabel().setText(isDefault ? card.name() + "  ★ default" : card.name());
        }
    }

    private void updateTerrainButtonStates() {
        boolean nothingSelected = (selectedTerrainFile == null);
        setUpGameButton.setDisable(nothingSelected);
        setDefaultTerrainButton.setDisable(nothingSelected);
        deleteTerrainButton.setReasonDisabled(describeWhyNotDeletable(selectedTerrainFile));
        editTerrainButton.setDisable(nothingSelected);
    }

    /**
     * @return {@code null} if the terrain file can be used for a new game, otherwise a message saying why it can't.
     * Any size is fine, since the world is resized to fit the terrain.
     */
    private @Nullable String describeTerrainIncompatibility(@NotNull File terrainFile) {
        try {
            TerrainGrid.readSize(terrainFile);
            return null;
        } catch (IOException exception) {
            return "Could not read terrain file: " + exception.getMessage();
        }
    }

    /**
     * @return The terrain's name, which is its file's name without the extension
     */
    public static @NotNull String terrainNameOf(@NotNull File terrainFile) {
        return stripExtension(terrainFile, TERRAIN_EXTENSION);
    }

    /**
     * Shows {@code terrainFile}'s thumbnail in {@code thumbnailView}. Reading the file takes a moment, so it happens in the
     * background, and the view holds a blank space the same size until then, so the layout doesn't jump.
     * Also used by the {@link EnvironmentManagerDialog}.
     */
    public static void showTerrainThumbnailWhenLoaded(@NotNull File terrainFile, @NotNull ImageView thumbnailView, int width, int height) {
        List<TerrainType> libraryTerrainTypes = TerrainLibrary.loadOrUseBuiltIn();
        showThumbnailWhenLoaded(thumbnailView, width, height,
                () -> TerrainGrid.loadThumbnailPixels(terrainFile, width, height, libraryTerrainTypes));
    }

    /**
     * @param pixelLoader Makes the pixels, on a background thread. See {@link #createThumbnailImage}.
     */
    private static void showThumbnailWhenLoaded(@NotNull ImageView thumbnailView, int width, int height, @NotNull Supplier<int[]> pixelLoader) {
        thumbnailView.setImage(new WritableImage(width, height));
        CompletableFuture.supplyAsync(pixelLoader)
                .thenAcceptAsync(pixels -> thumbnailView.setImage(createThumbnailImage(pixels, width, height)), Platform::runLater);
    }

    /**
     * @param pixels One ARGB color per pixel, row by row, or {@code null} for a terrain that couldn't be read
     */
    private static @NotNull WritableImage createThumbnailImage(int @Nullable [] pixels, int width, int height) {
        int[] imagePixels = pixels;
        if (imagePixels == null) {
            imagePixels = new int[width * height];
            Arrays.fill(imagePixels, UNREADABLE_THUMBNAIL_ARGB);
        }
        WritableImage image = new WritableImage(width, height);
        image.getPixelWriter().setPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), imagePixels, 0, width);
        return image;
    }


    /*
     * Save Game page:
     */

    private void onSavePageCardClicked(@NotNull SaveCard card) {
        saveNameField.setText(card.name());
        saveList.select(card.file());
    }

    /**
     * Back goes to the game when the menu was opened straight onto this page, and to the home page otherwise.
     */
    private void goBackFromSavePage() {
        if (savePageOpenedDirectly) {
            resume();
        } else {
            showHomePage();
        }
    }

    private void saveGame() {
        if (busy) return;

        String saveName = limitSaveName(saveNameField.getText());
        if (saveName.isEmpty()) {
            showStatus(saveStatusLabel, "Enter a name for the save.", true);
            return;
        }

        File saveFile = new File(SAVE_DIRECTORY, toFileName(saveName) + SAVE_EXTENSION);
        if (saveFile.exists() && !confirmOverwrite(saveName)) return;

        CompletableFuture<Void> saveOperation;
        try {
            saveOperation = actions.saveGame(saveFile);
        } catch (RuntimeException exception) {
            saveOperation = CompletableFuture.failedFuture(exception);
        }

        trackOperation(saveStatusLabel, "Saving...", saveOperation, "Saved '" + saveName + "'", () -> {
            saveNameField.setText(saveName);
            saveList.refresh();
            saveList.select(saveFile);
            // Opened with the quick save shortcut, so the player was in the middle of playing and wants to get back to it
            if (savePageOpenedDirectly) {
                resume();
                actions.showMessage("Saved '" + saveName + "'");
            }
        });
    }

    private static @NotNull String createDefaultSaveName() {
        return "save " + LocalDateTime.now().format(DEFAULT_SAVE_NAME_FORMAT);
    }

    /**
     * @return A file for a new save, named after the time, that no save has yet
     */
    public static @NotNull File createFileForNewSave() {
        String baseName = createDefaultSaveName();
        File saveFile = new File(SAVE_DIRECTORY, baseName + SAVE_EXTENSION);
        for (int number = 2; saveFile.exists(); number++) {
            saveFile = new File(SAVE_DIRECTORY, baseName + " " + number + SAVE_EXTENSION);
        }
        return saveFile;
    }

    private boolean confirmOverwrite(@NotNull String saveName) {
        return Popups.confirm("Overwrite Save", "Save Already Exists",
                "A save named '" + saveName + "' already exists. Do you want to overwrite it?");
    }

    private static @NotNull String limitSaveName(@NotNull String rawName) {
        String name = rawName.trim();
        return (name.length() > MAX_SAVE_NAME_LENGTH) ? name.substring(0, MAX_SAVE_NAME_LENGTH).trim() : name;
    }

    /**
     * Saves can be named with any characters, but Windows doesn't allow some of them in file names. So the file name
     * writes those as a % and the character's two hex digits (like a web address does), and {@link #displayNameOf}
     * turns them back. The % itself is written that way too, so a name always reads back exactly as it was typed.
     */
    private static @NotNull String toFileName(@NotNull String saveName) {
        StringBuilder fileName = new StringBuilder();
        for (int characterIndex = 0; characterIndex < saveName.length(); characterIndex++) {
            char character = saveName.charAt(characterIndex);
            // Windows doesn't allow names that end in a dot or space
            boolean endsTheName = (characterIndex == saveName.length() - 1) && (character == '.' || character == ' ');
            boolean needsEscaping = CHARACTERS_TO_ESCAPE_IN_FILE_NAMES.indexOf(character) >= 0 || character < ' ' || endsTheName;
            if (needsEscaping) {
                fileName.append(String.format(Locale.US, "%%%02X", (int) character));
            } else {
                fileName.append(character);
            }
        }
        return fileName.toString();
    }

    /**
     * @return The name a save was given, which is its file name with the characters {@link #toFileName} escaped put back
     */
    public static @NotNull String displayNameOf(@NotNull File saveFile) {
        return ESCAPED_CHARACTER.matcher(stripExtension(saveFile, SAVE_EXTENSION))
                .replaceAll(escape -> Matcher.quoteReplacement(String.valueOf((char) Integer.parseInt(escape.group(1), 16))));
    }


    /*
     * Load Game page:
     */

    private void onLoadPageCardClicked(@NotNull SaveCard card) {
        loadList.select(card.file());
        loadStatusLabel.setText("");   // It was about another save
        updateLoadButtonState();
    }

    private void updateLoadButtonState() {
        boolean nothingSelected = (loadList.getSelectedFile() == null);
        confirmLoadButton.setDisable(busy || !loadList.isSelectionLoadable());
        deleteSaveButton.setDisable(busy || nothingSelected);
    }

    private void deleteSelectedSave() {
        File saveFile = loadList.getSelectedFile();
        if (busy || saveFile == null) return;

        String saveName = displayNameOf(saveFile);
        if (!confirmDeletion(saveName)) return;

        try {
            Files.deleteIfExists(saveFile.toPath());
        } catch (IOException exception) {
            showStatus(loadStatusLabel, "Could not delete '" + saveName + "': " + exception.getMessage(), true);
            return;
        }

        actions.onSaveDeleted(saveFile);
        loadList.select(null);
        loadList.refresh();
        updateLoadButtonState();
        showStatus(loadStatusLabel, "Deleted '" + saveName + "'", false);
    }

    private boolean confirmDeletion(@NotNull String saveName) {
        return Popups.confirm("Delete Save", "Delete '" + saveName + "'?",
                "This permanently deletes the saved game. It can't be undone.");
    }

    private void loadSelectedGame() {
        File saveFile = loadList.getSelectedFile();
        if (busy || saveFile == null || !loadList.isSelectionLoadable()) return;

        actions.leaveGameToLoad(saveFile, () -> {
            CompletableFuture<Void> loadOperation;
            try {
                loadOperation = actions.loadGame(saveFile);
            } catch (RuntimeException exception) {
                loadOperation = CompletableFuture.failedFuture(exception);
            }

            // On success the app closes the menu itself, so there is nothing more to do here
            trackOperation(loadStatusLabel, "Loading...", loadOperation, "Loaded.", () -> {
            });
        });
    }


    /*
     * Saves list, shared by the Save and Load pages:
     */

    private @NotNull SaveCard buildSaveCard(@NotNull File saveFile) {
        String saveName = displayNameOf(saveFile);

        Header header = null;
        String problem;
        String detailText;
        try {
            header = GameSnapshot.readHeader(saveFile);
            problem = describeSaveProblem(header);
            String savedAt = SAVE_DATE_FORMAT.format(Instant.ofEpochMilli(header.savedAtEpochMillis()).atZone(ZoneId.systemDefault()));
            detailText = String.format(Locale.US, "Tick %,d  ·  %,d agents  ·  %,d food  ·  %s  ·  %s",
                    header.tick(), header.agentCount(), header.foodCount(), savedAt, describeFileSize(saveFile));
        } catch (IOException exception) {
            problem = "Unreadable save: " + describeError(exception);
            detailText = problem + "  ·  " + describeFileSize(saveFile);
        }

        Label nameLabel = new Label(saveName);
        nameLabel.getStyleClass().add("title-label");
        nameLabel.setStyle("-fx-font-size: 14px;");

        Label detailLabel = new Label(detailText);
        detailLabel.getStyleClass().add("caption-label");
        detailLabel.setStyle("-fx-font-size: 11px;");
        detailLabel.setWrapText(true);

        ImageView thumbnailView = new ImageView();
        showThumbnailWhenLoaded(thumbnailView, SAVE_THUMBNAIL_WIDTH, SAVE_THUMBNAIL_HEIGHT,
                () -> GameSnapshot.loadThumbnailPixels(saveFile, SAVE_THUMBNAIL_WIDTH, SAVE_THUMBNAIL_HEIGHT));

        VBox textColumn = new VBox(4, nameLabel, detailLabel);
        textColumn.setAlignment(Pos.CENTER_LEFT);
        textColumn.setMinWidth(0);
        HBox.setHgrow(textColumn, Priority.ALWAYS);
        HBox cardNode = new HBox(12, thumbnailView, textColumn);
        cardNode.setAlignment(Pos.CENTER_LEFT);
        cardNode.setMaxWidth(Double.MAX_VALUE);
        if (problem != null) {
            Tooltip.install(cardNode, new Tooltip(problem));
        }

        return new SaveCard(saveFile, saveName, header, problem, cardNode);
    }

    private static @NotNull String describeFileSize(@NotNull File file) {
        return String.format(Locale.US, "%.1f MB", file.length() / BYTES_PER_MEGABYTE);
    }

    /**
     * @return {@code null} if the save fits the running build, otherwise a message saying why it doesn't.
     * The world's size doesn't matter, since the world is resized to fit the save.
     */
    private @Nullable String describeSaveProblem(@NotNull Header header) {
        if (header.brainInputCount() != Agent.getExpectedBrainInputCount()) {
            return "This save was made with a different agent brain size.";
        }
        return null;
    }

    /**
     * A scrolling column of {@link SaveCard}s for the files in the saves folder.
     */
    private final class SaveList {
        private final VBox container = new VBox(10);
        private final List<SaveCard> cards = new ArrayList<>();
        private final Consumer<SaveCard> onCardClicked;
        private final Consumer<SaveCard> onCardDoubleClicked;
        private File selectedFile = null;

        private SaveList(@NotNull Consumer<SaveCard> onCardClicked, @NotNull Consumer<SaveCard> onCardDoubleClicked) {
            this.onCardClicked = onCardClicked;
            this.onCardDoubleClicked = onCardDoubleClicked;
        }

        @Nullable File getSelectedFile() {
            return selectedFile;
        }

        /**
         * @return Whether a save is selected, and it is one this version of the game can load
         */
        boolean isSelectionLoadable() {
            return cards.stream().anyMatch(card -> card.file().equals(selectedFile) && card.loadable());
        }

        void select(@Nullable File file) {
            selectedFile = file;
            restyle();
        }

        void refresh() {
            container.getChildren().clear();
            cards.clear();

            File[] saveFiles = SAVE_DIRECTORY.listFiles((_, fileName) -> fileName.endsWith(SAVE_EXTENSION));
            if (saveFiles == null || saveFiles.length == 0) {
                container.getChildren().add(createCaption("No saved games yet."));
                selectedFile = null;
                return;
            }

            List<SaveCard> newestFirst = Arrays.stream(saveFiles)
                    .map(MainMenuPane.this::buildSaveCard)
                    .sorted(Comparator.comparingLong((SaveCard card) ->
                            card.header() == null ? Long.MIN_VALUE : card.header().savedAtEpochMillis()).reversed())
                    .toList();

            boolean selectedStillExists = false;
            for (SaveCard card : newestFirst) {
                card.node().setOnMouseClicked(event -> {
                    if (busy) return;

                    onCardClicked.accept(card);
                    if (event.getClickCount() == DOUBLE_CLICK_COUNT) onCardDoubleClicked.accept(card);
                });
                cards.add(card);
                container.getChildren().add(card.node());
                if (card.file().equals(selectedFile)) selectedStillExists = true;
            }
            if (!selectedStillExists) selectedFile = null;
            restyle();
        }

        private void restyle() {
            for (SaveCard card : cards) {
                boolean isSelected = card.file().equals(selectedFile);
                String colors;
                if (card.loadable()) {
                    colors = isSelected ? CARD_COLORS_SELECTED : CARD_COLORS_NORMAL;
                } else {
                    colors = isSelected ? CARD_COLORS_INCOMPATIBLE_SELECTED : CARD_COLORS_INCOMPATIBLE;
                }
                card.node().setStyle(CARD_SHAPE + " -fx-cursor: hand; " + colors);
            }
        }
    }


    /*
     * Background operations:
     */

    /**
     * Locks the menu while {@code operation} runs and reports how it went in {@code statusLabel}.
     */
    private void trackOperation(@NotNull Label statusLabel, @NotNull String busyMessage,
                                @NotNull CompletableFuture<Void> operation, @NotNull String successMessage,
                                @NotNull Runnable afterSuccess) {
        setBusy(true);
        showStatus(statusLabel, busyMessage, false);

        operation.whenCompleteAsync((_, error) -> {
            setBusy(false);
            if (error == null) {
                showStatus(statusLabel, successMessage, false);
                afterSuccess.run();
            } else {
                showStatus(statusLabel, describeError(error), true);
            }
        }, Platform::runLater);
    }

    private void setBusy(boolean busy) {
        this.busy = busy;
        saveNameField.setDisable(busy);
        saveBackButton.setDisable(busy);
        confirmSaveButton.setDisable(busy);
        saveList.container.setDisable(busy);
        loadBackButton.setDisable(busy);
        loadList.container.setDisable(busy);
        updateLoadButtonState();
    }

    private static void showStatus(@NotNull Label statusLabel, @NotNull String message, boolean isError) {
        statusLabel.setText(message);
        statusLabel.setStyle(isError ? STATUS_STYLE_ERROR : STATUS_STYLE_NORMAL);
        statusLabel.setWrapText(true);
    }

    public static @NotNull String describeError(@NotNull Throwable error) {
        Throwable root = error;
        while ((root instanceof CompletionException || root instanceof UncheckedIOException) && root.getCause() != null) {
            root = root.getCause();
        }
        if (root instanceof EOFException) return "The file ends too early. It is damaged, or was cut short while it was being written or copied.";
        return (root.getMessage() != null) ? root.getMessage() : root.getClass().getSimpleName();
    }


    /*
     * Building blocks:
     */

    private static @NotNull String stripExtension(@NotNull File file, @NotNull String extension) {
        String fileName = file.getName();
        return fileName.substring(0, fileName.length() - extension.length());
    }

    private @NotNull VBox createDialogPage(@NotNull Node... contents) {
        VBox page = new VBox(16, contents);
        page.setPadding(new Insets(25));
        page.setAlignment(Pos.TOP_CENTER);
        page.getStyleClass().add("panel");
        page.setStyle("-fx-background-color: rgba(25, 25, 25, 0.95);");
        page.prefWidthProperty().bind(widthProperty().multiply(0.65));
        page.prefHeightProperty().bind(heightProperty().multiply(0.70));
        page.setMaxWidth(950);
        page.setMaxHeight(700);
        return page;
    }

    private static @NotNull ScrollPane createScrollPane(@NotNull Node content) {
        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.getStyleClass().add("transparent-scroll-pane");
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);
        return scrollPane;
    }

    private static @NotNull Button createMenuButton(@NotNull String text, @NotNull Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("sim-button");
        button.setFocusTraversable(false);
        button.setPrefWidth(260);
        button.setStyle("-fx-font-size: 14px; -fx-padding: 10 20;");
        button.setOnAction(_ -> action.run());
        return button;
    }
}