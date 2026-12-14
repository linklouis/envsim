package edu.msoe.envsim.utilities.apputils.ui;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.UnitSystem;
import edu.msoe.envsim.utilities.apputils.TerrainEditHistory;
import edu.msoe.envsim.utilities.apputils.TerrainLibrary;
import edu.msoe.envsim.utilities.simutils.TerrainGrid;
import edu.msoe.envsim.utilities.simutils.TerrainPreset;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.control.TextInputControl;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The terrain editor: an overlay (like {@link MainMenuPane}) for making and editing terrains without a game running.
 * It works on its own {@link TerrainGrid}, so it never touches the {@link Environment}, and a game in progress
 * is left exactly as it was.
 * <p>
 * Two pages: a setup page, where the size and a {@link TerrainPreset} are chosen for a new terrain (or an existing
 * terrain is opened), and the editor itself, with a palette, brushes, a fill tool, undo and redo, and a view that can be panned and zoomed.
 * Terrains are saved in the {@code environments} folder, which is where the New Game page looks for them.
 * </p>
 */
public class TerrainEditorPane extends StackPane {
    public static final int MIN_TERRAIN_SIZE_IN_TILES = 200;
    public static final int MAX_TERRAIN_SIZE_IN_TILES = 4000;

    private static final File TERRAIN_DIRECTORY = new File("environments");
    private static final String TERRAIN_EXTENSION = ".terrain";
    private static final String DEFAULT_TERRAIN_NAME = "new terrain";
    private static final int MAX_TERRAIN_NAME_LENGTH = 80;
    private static final int NOT_A_VALID_SIZE = -1;

    private static final int MIN_BRUSH_SIZE = 1;
    private static final int MAX_BRUSH_SIZE = 50;
    private static final int DEFAULT_BRUSH_SIZE = 5;

    private static final double TOOLS_PANEL_WIDTH = 270;
    private static final double MIN_VIEW_SCALE = 0.05;
    private static final double MAX_VIEW_SCALE = 40.0;
    private static final double ZOOM_FACTOR_PER_SCROLL = 1.1;
    private static final int NO_TILE = Integer.MIN_VALUE;
    /**
     * When an undo or redo changes more than this portion of the terrain, the whole image is redrawn at once,
     * which is faster than drawing that many tiles one at a time.
     */
    private static final double SHARE_OF_TILES_WORTH_REDRAWING_EVERYTHING = 0.125;

    private static final int PRESET_THUMBNAIL_WIDTH = 120;
    private static final int PRESET_THUMBNAIL_HEIGHT = 72;

    private static final Color BACKGROUND_COLOR = Color.web("#151515");
    private static final Color TERRAIN_BORDER_COLOR = Color.web("#555555");
    private static final Color BRUSH_OUTLINE_COLOR = Color.WHITE;
    private static final KeyCombination SAVE_SHORTCUT = new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN);
    private static final KeyCombination UNDO_SHORTCUT = new KeyCodeCombination(KeyCode.Z, KeyCombination.SHORTCUT_DOWN);
    private static final KeyCombination REDO_SHORTCUT = new KeyCodeCombination(KeyCode.Y, KeyCombination.SHORTCUT_DOWN);
    /** The redo shortcut most other programs on a Mac use, and many on other systems */
    private static final KeyCombination OTHER_REDO_SHORTCUT = new KeyCodeCombination(KeyCode.Z, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);

    private static final String CARD_SHAPE = "-fx-background-radius: 8; -fx-border-radius: 8; -fx-padding: 12;";
    private static final String CARD_COLORS_NORMAL = "-fx-background-color: rgba(45, 45, 45, 0.9); -fx-border-color: #555;";
    private static final String CARD_COLORS_SELECTED = "-fx-background-color: rgba(60, 100, 140, 0.9); -fx-border-color: #88c0d0; -fx-border-width: 2;";
    private static final String STATUS_STYLE_NORMAL = "-fx-text-fill: #88c0d0;";
    private static final String STATUS_STYLE_ERROR = "-fx-text-fill: #ff8888;";
    private static final String TEXT_FIELD_STYLE = "-fx-control-inner-background: #333; -fx-text-fill: white; -fx-prompt-text-fill: #aaa; -fx-font-size: 14px; -fx-padding: 8;";

    /** The tiles next to a tile, for the fill tool: right, left, down and up. */
    private static final int[] NEIGHBOUR_X_OFFSETS = {1, -1, 0, 0};
    private static final int[] NEIGHBOUR_Y_OFFSETS = {0, 0, 1, -1};

    private enum Tool {
        SQUARE_BRUSH,
        ROUND_BRUSH,
        /** Replaces the whole connected area of the clicked terrain. */
        FILL
    }

    private final StackPane gamePane;
    private final Environment environment;
    /** Called when the editor closes, with the terrain that was last saved in it, or {@code null} if none was. */
    private final Consumer<File> onClosed;

    private final VBox setupPage = new VBox(16);
    private final VBox editorPage = new VBox(10);

    // Setup page
    private final Map<TerrainPreset, VBox> presetCards = new EnumMap<>(TerrainPreset.class);
    private final TextField widthField = new TextField();
    private final TextField heightField = new TextField();
    private final Label sizeInfoLabel = new Label();
    private final Label setupStatusLabel = new Label();
    private TerrainPreset selectedPreset = TerrainPreset.GRASSLAND;

    // Editor page
    private final Canvas canvas = new Canvas();
    /** The terrain types of the terrain being edited. Rebuilt for each terrain, see {@link #rebuildPalette}. */
    private final GridPane palette = new GridPane();
    private final Map<TerrainType, Button> paletteButtons = new LinkedHashMap<>();
    /** A button to add each of the terrain's terrain types that the terrain library doesn't have to it */
    private final VBox terrainOnlyTypesBox = new VBox(6);
    private final Map<Tool, Button> toolButtons = new EnumMap<>(Tool.class);
    private final Slider brushSizeSlider = new Slider(MIN_BRUSH_SIZE, MAX_BRUSH_SIZE, DEFAULT_BRUSH_SIZE);
    private final Label brushSizeLabel = new Label();
    private final Label terrainInfoLabel = new Label();
    private final TextField nameField = new TextField();
    private final Label statusLabel = new Label();
    private final Button undoButton = createButton("Undo  (" + UNDO_SHORTCUT.getDisplayText() + ")", this::undoLastEdit);
    private final Button redoButton = createButton("Redo  (" + REDO_SHORTCUT.getDisplayText() + ")", this::redoLastUndoneEdit);

    private @Nullable TerrainGrid terrainGrid = null;
    /** Always made together with {@link #terrainGrid}, so it is never {@code null} while the terrain isn't */
    private @Nullable TerrainEditHistory editHistory = null;
    private @Nullable WritableImage terrainImage = null;
    private @Nullable PixelWriter terrainPixelWriter = null;
    /** Draws the blended edges between terrains over the plain terrain image, for the part of the terrain on screen */
    private final TerrainBlendOverlay terrainBlendOverlay = new TerrainBlendOverlay(this::redraw);
    /** The tiles changed since the blend was last told. Empty when the last is before the first. */
    private int changedTilesFirstX = Integer.MAX_VALUE;
    private int changedTilesFirstY = Integer.MAX_VALUE;
    private int changedTilesLastX = -1;
    private int changedTilesLastY = -1;
    /** Set once the player pans or zooms, after which the view is left where they put it when the window changes size */
    private boolean viewMovedByPlayer = false;
    /** The file the terrain was opened from or last saved to. {@code null} for a terrain that has never been saved. */
    private @Nullable File terrainFile = null;
    private @Nullable File lastSavedFile = null;
    private boolean unsavedChanges = false;

    private TerrainType selectedTerrainType = TerrainType.STANDARD;
    private Tool selectedTool = Tool.SQUARE_BRUSH;

    /** How many screen pixels each tile takes up. */
    private double viewScale = 1.0;
    /** Where the top left corner of the terrain is on the canvas, in screen pixels. */
    private double viewOffsetX = 0;
    private double viewOffsetY = 0;
    private boolean viewNeedsFitting = true;

    private double hoverMouseX;
    private double hoverMouseY;
    private boolean mouseInsideCanvas = false;
    private double lastPanMouseX;
    private double lastPanMouseY;
    private boolean painting = false;
    private boolean panning = false;
    private int lastPaintedTileX = NO_TILE;
    private int lastPaintedTileY = NO_TILE;

    /**
     * @param gamePane    The pane this editor covers while it is open
     * @param environment Where the size of the current world comes from, as a starting point for a new terrain's size
     * @param onClosed    Called when the editor closes, with the terrain that was last saved in it ({@code null} if none was)
     */
    public TerrainEditorPane(@NotNull StackPane gamePane, @NotNull Environment environment, @NotNull Consumer<File> onClosed) {
        this.gamePane = gamePane;
        this.environment = environment;
        this.onClosed = onClosed;

        // Opaque on purpose, since it covers the menu and the world
        setStyle("-fx-background-color: #151515;");
        setAlignment(Pos.CENTER);
        setMaxWidth(Double.MAX_VALUE);
        setMaxHeight(Double.MAX_VALUE);

        buildSetupPage();
        buildEditorPage();
        getChildren().addAll(setupPage, editorPage);

        selectTerrainType(TerrainType.STANDARD);
        selectTool(Tool.SQUARE_BRUSH);
        updateBrushSizeLabel();
        updateUndoButtons();
        restylePresetCards();
        showPage(setupPage);

        AppSettings.unitSystemProperty().addListener((_, _, _) -> {
            updateSizeInfoLabel();
            updateBrushSizeLabel();
            updateTerrainInfoLabel();
        });
    }


    /*
     * Opening and closing:
     */

    /**
     * Shows the editor on top of everything else.
     *
     * @param terrainFile The terrain to edit, or {@code null} to start on the New Terrain page
     */
    public void open(@Nullable File terrainFile) {
        if (isShowing()) return;

        lastSavedFile = null;
        setupStatusLabel.setText("");
        widthField.setText(String.valueOf(environment.getTerrainWidth()));
        heightField.setText(String.valueOf(environment.getTerrainHeight()));
        showPage(setupPage);
        gamePane.getChildren().add(this);

        if (terrainFile != null) {
            openTerrainFile(terrainFile);
        }
    }

    public boolean isShowing() {
        return getParent() != null;
    }

    /**
     * Escape closes the editor, after asking about any unsaved changes.
     */
    public void onEscapePressed() {
        requestClose();
    }

    /**
     * The editor's hotkeys: Ctrl+S saves, Ctrl+Z undoes, Ctrl+Y or Ctrl+Shift+Z redoes, the number keys pick the terrain
     * in the order the palette lists them, the bracket keys make the brush smaller and bigger, and C fits the whole
     * terrain in the view. The hotkeys other than saving are skipped while typing in a text field, so undo there undoes the typing.
     */
    public void onKeyPressed(@NotNull KeyEvent event) {
        if (!editorPage.isVisible()) return;

        if (SAVE_SHORTCUT.match(event)) {
            saveTerrain();
            event.consume();
            return;
        }
        if (getScene() != null && getScene().getFocusOwner() instanceof TextInputControl) return;

        if (UNDO_SHORTCUT.match(event)) {
            undoLastEdit();
            event.consume();
            return;
        }
        if (REDO_SHORTCUT.match(event) || OTHER_REDO_SHORTCUT.match(event)) {
            redoLastUndoneEdit();
            event.consume();
            return;
        }

        switch (event.getCode()) {
            case DIGIT1 -> selectTerrainWithHotkey(event, 0);
            case DIGIT2 -> selectTerrainWithHotkey(event, 1);
            case DIGIT3 -> selectTerrainWithHotkey(event, 2);
            case DIGIT4 -> selectTerrainWithHotkey(event, 3);
            case DIGIT5 -> selectTerrainWithHotkey(event, 4);
            case DIGIT6 -> selectTerrainWithHotkey(event, 5);
            case DIGIT7 -> selectTerrainWithHotkey(event, 6);
            case DIGIT8 -> selectTerrainWithHotkey(event, 7);
            case DIGIT9 -> selectTerrainWithHotkey(event, 8);
            case DIGIT0 -> selectTerrainWithHotkey(event, 9);
            case OPEN_BRACKET -> {
                adjustBrushSize(-1);
                event.consume();
            }
            case CLOSE_BRACKET -> {
                adjustBrushSize(1);
                event.consume();
            }
            case C -> {
                fitTerrainInView();
                redraw();
                event.consume();
            }
            default -> {
            }
        }
    }

    private void selectTerrainWithHotkey(@NotNull KeyEvent event, int terrainIndex) {
        if (terrainGrid == null || terrainIndex >= terrainGrid.getTerrainTypes().size()) return;
        selectTerrainType(terrainGrid.getTerrainTypes().get(terrainIndex));
        event.consume();
    }

    private void requestClose() {
        if (unsavedChanges && !confirmDiscardChanges()) return;
        closeEditor();
    }

    private void closeEditor() {
        gamePane.getChildren().remove(this);
        // A big terrain shouldn't stay in memory while the editor is closed, and neither should its undo history
        terrainGrid = null;
        editHistory = null;
        terrainImage = null;
        terrainPixelWriter = null;
        terrainBlendOverlay.setTerrain(null, TerrainType.BUILT_IN_TERRAIN_TYPES, 0, 0);
        terrainFile = null;
        unsavedChanges = false;
        painting = false;
        panning = false;
        updateUndoButtons();
        onClosed.accept(lastSavedFile);
    }

    private void showPage(@NotNull VBox pageToShow) {
        for (VBox page : List.of(setupPage, editorPage)) {
            boolean isTarget = (page == pageToShow);
            page.setVisible(isTarget);
            page.setManaged(isTarget);
        }
    }


    /*
     * Setup page:
     */

    private void buildSetupPage() {
        Label titleLabel = createPageTitle("New Terrain");
        Label presetPromptLabel = createCaption("Choose a preset to start from. You can paint over it afterwards.");

        FlowPane presetPane = new FlowPane(16, 16);
        presetPane.setAlignment(Pos.TOP_CENTER);
        for (TerrainPreset preset : TerrainPreset.values()) {
            presetPane.getChildren().add(buildPresetCard(preset));
        }

        Label sizePromptLabel = createCaption("Size, in terrain tiles (" + MIN_TERRAIN_SIZE_IN_TILES
                + " to " + MAX_TERRAIN_SIZE_IN_TILES + " each way)");
        configureTileCountField(widthField);
        configureTileCountField(heightField);
        Button matchWorldButton = createSmallButton("Match Current World", this::matchCurrentWorldSize);
        HBox sizeRow = new HBox(10, createCaption("Width"), widthField, createCaption("Height"), heightField, matchWorldButton);
        sizeRow.setAlignment(Pos.CENTER_LEFT);

        sizeInfoLabel.getStyleClass().add("caption-label");
        sizeInfoLabel.setWrapText(true);
        setupStatusLabel.setWrapText(true);

        Button backButton = createSmallButton("Back", this::requestClose);
        Button openExistingButton = createSmallButton("Open Existing...", this::chooseExistingTerrain);
        Button createButton = createSmallButton("Create", this::createNewTerrain);
        markAsPrimary(createButton);

        setupPage.getChildren().addAll(titleLabel, presetPromptLabel, createScrollPane(presetPane), sizePromptLabel,
                sizeRow, sizeInfoLabel, setupStatusLabel, createButtonRow(backButton, openExistingButton, createButton));
        setupPage.setPadding(new Insets(25));
        setupPage.setAlignment(Pos.TOP_CENTER);
        setupPage.getStyleClass().add("panel");
        setupPage.setStyle("-fx-background-color: rgba(25, 25, 25, 0.95);");
        setupPage.prefWidthProperty().bind(widthProperty().multiply(0.65));
        setupPage.prefHeightProperty().bind(heightProperty().multiply(0.70));
        setupPage.setMaxWidth(950);
        setupPage.setMaxHeight(700);
    }

    private @NotNull VBox buildPresetCard(@NotNull TerrainPreset preset) {
        ImageView thumbnailView = new ImageView(renderPresetThumbnail(preset));
        thumbnailView.setFitWidth(PRESET_THUMBNAIL_WIDTH);
        thumbnailView.setFitHeight(PRESET_THUMBNAIL_HEIGHT);

        Label nameLabel = new Label(preset.getDisplayName());
        nameLabel.getStyleClass().add("title-label");
        nameLabel.setStyle("-fx-font-size: 14px;");

        VBox card = new VBox(8, thumbnailView, nameLabel);
        card.setAlignment(Pos.CENTER);
        card.setOnMouseClicked(_ -> {
            selectedPreset = preset;
            restylePresetCards();
        });
        presetCards.put(preset, card);
        return card;
    }

    private void restylePresetCards() {
        for (Map.Entry<TerrainPreset, VBox> entry : presetCards.entrySet()) {
            String colors = (entry.getKey() == selectedPreset) ? CARD_COLORS_SELECTED : CARD_COLORS_NORMAL;
            entry.getValue().setStyle(CARD_SHAPE + " -fx-cursor: hand; " + colors);
        }
    }

    private static @NotNull WritableImage renderPresetThumbnail(@NotNull TerrainPreset preset) {
        WritableImage thumbnail = new WritableImage(PRESET_THUMBNAIL_WIDTH, PRESET_THUMBNAIL_HEIGHT);
        PixelWriter thumbnailWriter = thumbnail.getPixelWriter();
        for (int thumbnailX = 0; thumbnailX < PRESET_THUMBNAIL_WIDTH; thumbnailX++) {
            for (int thumbnailY = 0; thumbnailY < PRESET_THUMBNAIL_HEIGHT; thumbnailY++) {
                TerrainType terrainType = preset.terrainAt(thumbnailX, thumbnailY, PRESET_THUMBNAIL_WIDTH, PRESET_THUMBNAIL_HEIGHT);
                thumbnailWriter.setColor(thumbnailX, thumbnailY, terrainType.getColor());
            }
        }
        return thumbnail;
    }

    /**
     * Makes the field take only digits, and keeps the size information under it up to date.
     */
    private void configureTileCountField(@NotNull TextField tileCountField) {
        tileCountField.setStyle(TEXT_FIELD_STYLE);
        tileCountField.setPrefColumnCount(5);
        tileCountField.setTextFormatter(new TextFormatter<>(change -> change.getControlNewText().matches("\\d{0,4}") ? change : null));
        tileCountField.textProperty().addListener((_, _, _) -> updateSizeInfoLabel());
    }

    private void matchCurrentWorldSize() {
        widthField.setText(String.valueOf(environment.getTerrainWidth()));
        heightField.setText(String.valueOf(environment.getTerrainHeight()));
    }

    /**
     * @return The number in the field, or {@link #NOT_A_VALID_SIZE} if it isn't a number from
     * {@link #MIN_TERRAIN_SIZE_IN_TILES} to {@link #MAX_TERRAIN_SIZE_IN_TILES}
     */
    private static int readTileCount(@NotNull TextField tileCountField) {
        try {
            int tileCount = Integer.parseInt(tileCountField.getText());
            boolean withinLimits = tileCount >= MIN_TERRAIN_SIZE_IN_TILES && tileCount <= MAX_TERRAIN_SIZE_IN_TILES;
            return withinLimits ? tileCount : NOT_A_VALID_SIZE;
        } catch (NumberFormatException exception) {
            return NOT_A_VALID_SIZE;
        }
    }

    private void updateSizeInfoLabel() {
        int widthInTiles = readTileCount(widthField);
        int heightInTiles = readTileCount(heightField);
        if (widthInTiles == NOT_A_VALID_SIZE || heightInTiles == NOT_A_VALID_SIZE) {
            sizeInfoLabel.setText("The width and height must be whole numbers from " + MIN_TERRAIN_SIZE_IN_TILES
                    + " to " + MAX_TERRAIN_SIZE_IN_TILES + ".");
            return;
        }

        UnitSystem unitSystem = AppSettings.getUnitSystem();
        sizeInfoLabel.setText(UnitSystem.formatWholeNumber((long) widthInTiles * heightInTiles) + " tiles, making a world "
                + unitSystem.formatLength((double) widthInTiles * Environment.TERRAIN_RESOLUTION_RATIO) + " by "
                + unitSystem.formatLength((double) heightInTiles * Environment.TERRAIN_RESOLUTION_RATIO));
    }

    private void createNewTerrain() {
        int widthInTiles = readTileCount(widthField);
        int heightInTiles = readTileCount(heightField);
        if (widthInTiles == NOT_A_VALID_SIZE || heightInTiles == NOT_A_VALID_SIZE) {
            showStatus(setupStatusLabel, "The width and height must be whole numbers from " + MIN_TERRAIN_SIZE_IN_TILES
                    + " to " + MAX_TERRAIN_SIZE_IN_TILES + ".", true);
            return;
        }

        startEditing(TerrainGrid.fromPreset(selectedPreset, widthInTiles, heightInTiles, loadLibraryTerrainTypes()), null, DEFAULT_TERRAIN_NAME);
        // Nothing has been saved yet, so closing now would lose it
        unsavedChanges = true;
    }

    private void chooseExistingTerrain() {
        File[] terrainFiles = TERRAIN_DIRECTORY.listFiles((_, fileName) -> fileName.endsWith(TERRAIN_EXTENSION));
        if (terrainFiles == null || terrainFiles.length == 0) {
            showStatus(setupStatusLabel, "There are no saved terrains in the 'environments' folder yet.", true);
            return;
        }
        Arrays.sort(terrainFiles);
        List<String> terrainNames = Arrays.stream(terrainFiles).map(TerrainEditorPane::terrainNameOf).toList();

        Popups.chooseOne("Open Terrain", "Choose a terrain to edit", "Terrain:", terrainNames).ifPresent(terrainName -> openTerrainFile(new File(TERRAIN_DIRECTORY, terrainName + TERRAIN_EXTENSION)));
    }

    private void openTerrainFile(@NotNull File fileToOpen) {
        String terrainName = terrainNameOf(fileToOpen);
        try {
            // Painted with the library's terrain types, plus any this terrain uses that the library doesn't have
            TerrainGrid terrain = TerrainGrid.load(fileToOpen);
            TerrainTypeImports.offerToAddToLibrary(terrain.getTerrainTypesInUse(), terrainName);
            startEditing(terrain.withTerrainTypes(terrain.terrainTypesToUseWith(loadLibraryTerrainTypes())), fileToOpen, terrainName);
        } catch (IOException | RuntimeException exception) {
            showStatus(setupStatusLabel, "Could not open '" + terrainName + "': " + MainMenuPane.describeError(exception), true);
        }
    }

    /**
     * @return The terrain types in the terrain library, or the built-in ones if it can't be read
     */
    private @NotNull List<TerrainType> loadLibraryTerrainTypes() {
        try {
            return TerrainLibrary.load();
        } catch (IOException exception) {
            Popups.showError("Could Not Read Terrain Types", "The terrain library couldn't be read, so the built-in terrain types are used.",
                    exception.getMessage());
            return TerrainType.BUILT_IN_TERRAIN_TYPES;
        }
    }

    private void requestNewTerrain() {
        if (unsavedChanges && !confirmDiscardChanges()) return;

        unsavedChanges = false;
        setupStatusLabel.setText("");
        showPage(setupPage);
    }


    /*
     * Editor page:
     */

    private void buildEditorPage() {
        Label titleLabel = createPageTitle("Terrain Editor");
        terrainInfoLabel.getStyleClass().add("telemetry-category-label");
        HBox headerSpacer = new HBox();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        Button closeButton = createSmallButton("Close", this::requestClose);
        HBox headerRow = new HBox(12, titleLabel, headerSpacer, terrainInfoLabel, closeButton);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        // ---- File section ----
        nameField.setPromptText("Terrain name");
        nameField.setStyle(TEXT_FIELD_STYLE);
        nameField.setOnAction(_ -> saveTerrain());
        Button saveButton = createButton("Save", this::saveTerrain);
        Button newTerrainButton = createButton("New...", this::requestNewTerrain);
        stretch(saveButton, newTerrainButton);
        statusLabel.setWrapText(true);
        CollapsibleSection fileSection = new CollapsibleSection("FILE", true,
                nameField, new HBox(8, saveButton, newTerrainButton), statusLabel);

        // ---- Terrain section ----
        CollapsibleSection terrainSection = new CollapsibleSection("TERRAIN", true,
                createCaption("Terrain brush"), buildPalette(), terrainOnlyTypesBox);

        // ---- Tools section ----
        brushSizeLabel.getStyleClass().add("caption-label");
        configureBrushSizeSlider();
        HBox toolRow = new HBox(8,
                createToolButton("Square", Tool.SQUARE_BRUSH),
                createToolButton("Round", Tool.ROUND_BRUSH),
                createToolButton("Fill", Tool.FILL));
        stretch(undoButton, redoButton);
        HBox undoRow = new HBox(8, undoButton, redoButton);
        CollapsibleSection toolsSection = new CollapsibleSection("TOOLS", true,
                toolRow, brushSizeLabel, brushSizeSlider, undoRow);

        // ---- View section ----
        Button fitViewButton = createButton("Fit View  (C)", () -> {
            fitTerrainInView();
            redraw();
        });
        Label viewHintLabel = createCaption("Scroll to zoom, right-drag to pan");
        viewHintLabel.setWrapText(true);
        CollapsibleSection viewSection = new CollapsibleSection("VIEW", true, fitViewButton, viewHintLabel);

        VBox sections = new VBox(8, fileSection, terrainSection, toolsSection, viewSection);
        ScrollPane sectionsScrollPane = new ScrollPane(sections);
        sectionsScrollPane.getStyleClass().add("transparent-scroll-pane");
        sectionsScrollPane.setFitToWidth(true);
        sectionsScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(sectionsScrollPane, Priority.ALWAYS);

        VBox toolsPanel = new VBox(sectionsScrollPane);
        toolsPanel.getStyleClass().add("panel");
        toolsPanel.setPadding(new Insets(12));
        toolsPanel.setPrefWidth(TOOLS_PANEL_WIDTH);
        toolsPanel.setMinWidth(TOOLS_PANEL_WIDTH);
        toolsPanel.setMaxWidth(TOOLS_PANEL_WIDTH);

        // The canvas always fills its holder. The holder's own preferred size is zero so it takes whatever space is left.
        Pane canvasHolder = new Pane(canvas);
        canvasHolder.setMinSize(0, 0);
        canvasHolder.setPrefSize(0, 0);
        canvasHolder.setStyle("-fx-background-color: #151515;");
        canvas.widthProperty().bind(canvasHolder.widthProperty());
        canvas.heightProperty().bind(canvasHolder.heightProperty());
        canvas.widthProperty().addListener(_ -> refitUnlessMovedAndRedraw());
        canvas.heightProperty().addListener(_ -> refitUnlessMovedAndRedraw());
        HBox.setHgrow(canvasHolder, Priority.ALWAYS);
        setupCanvasMouseEvents();

        HBox contentRow = new HBox(10, toolsPanel, canvasHolder);
        VBox.setVgrow(contentRow, Priority.ALWAYS);

        editorPage.getChildren().addAll(headerRow, contentRow);
        editorPage.setPadding(new Insets(15));
        editorPage.setMaxWidth(Double.MAX_VALUE);
        editorPage.setMaxHeight(Double.MAX_VALUE);
    }

    private @NotNull GridPane buildPalette() {
        palette.setHgap(8);
        palette.setVgap(8);
        for (int column = 0; column < 2; column++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setPercentWidth(50);
            palette.getColumnConstraints().add(constraints);
        }
        rebuildPalette(TerrainType.BUILT_IN_TERRAIN_TYPES);
        return palette;
    }

    /**
     * Makes the palette show {@code terrainTypes}. The same kind of terrain stays selected if it is still there.
     */
    private void rebuildPalette(@NotNull List<TerrainType> terrainTypes) {
        palette.getChildren().clear();
        paletteButtons.clear();
        for (int index = 0; index < terrainTypes.size(); index++) {
            TerrainType terrainType = terrainTypes.get(index);
            Button paletteButton = createPaletteButton(terrainType, index);
            paletteButtons.put(terrainType, paletteButton);
            palette.add(paletteButton, index % 2, index / 2);
        }
        selectTerrainType(TerrainType.inList(terrainTypes, selectedTerrainType));
        rebuildTerrainOnlyTypes(terrainTypes);
    }

    /**
     * Offers to add each of {@code terrainTypes} that the terrain library doesn't have to it. Hidden when there are none.
     */
    private void rebuildTerrainOnlyTypes(@NotNull List<TerrainType> terrainTypes) {
        terrainOnlyTypesBox.getChildren().clear();
        List<TerrainType> terrainOnlyTypes = TerrainLibrary.notIn(TerrainLibrary.loadOrUseBuiltIn(), terrainTypes);
        if (!terrainOnlyTypes.isEmpty()) {
            Label explanationLabel = createCaption("Only in this terrain, not in your terrain library:");
            explanationLabel.setWrapText(true);
            terrainOnlyTypesBox.getChildren().add(explanationLabel);
        }
        for (TerrainType terrainType : terrainOnlyTypes) {
            Button addButton = createButton("Add '" + terrainType.getDisplayName() + "' to Library", () -> {
                if (TerrainTypeImports.addToLibrary(List.of(terrainType))) rebuildTerrainOnlyTypes(terrainTypes);
            });
            stretch(addButton);
            terrainOnlyTypesBox.getChildren().add(addButton);
        }
        terrainOnlyTypesBox.setVisible(!terrainOnlyTypes.isEmpty());
        terrainOnlyTypesBox.setManaged(!terrainOnlyTypes.isEmpty());
    }

    private @NotNull Button createPaletteButton(@NotNull TerrainType terrainType, int paletteIndex) {
        Region swatch = new Region();
        swatch.setMinSize(14, 14);
        swatch.setPrefSize(14, 14);
        swatch.setMaxSize(14, 14);
        swatch.setBackground(new Background(new BackgroundFill(terrainType.getColor(), new CornerRadii(3), Insets.EMPTY)));
        swatch.setStyle("-fx-border-color: #cccccc; -fx-border-radius: 3; -fx-border-width: 0.75;");

        Label nameLabel = new Label(terrainType.getDisplayName());
        nameLabel.getStyleClass().add("value-label");

        Label hotkeyLabel = new Label(ControlPanel.hotkeyNameFor(paletteIndex));
        hotkeyLabel.getStyleClass().add("caption-label");
        hotkeyLabel.setStyle("-fx-font-size: 10px;");

        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox content = new HBox(6, swatch, nameLabel, spacer, hotkeyLabel);
        content.setAlignment(Pos.CENTER_LEFT);

        Button button = createButton("", () -> selectTerrainType(terrainType));
        button.setGraphic(content);
        button.setMaxWidth(Double.MAX_VALUE);
        return button;
    }

    private @NotNull Button createToolButton(@NotNull String text, @NotNull Tool tool) {
        Button button = createButton(text, () -> selectTool(tool));
        stretch(button);
        toolButtons.put(tool, button);
        return button;
    }

    private void selectTerrainType(@NotNull TerrainType terrainType) {
        selectedTerrainType = terrainType;
        for (Map.Entry<TerrainType, Button> entry : paletteButtons.entrySet()) {
            setSelectedStyle(entry.getValue(), entry.getKey().isSameKindAs(terrainType));
        }
    }

    private void selectTool(@NotNull Tool tool) {
        selectedTool = tool;
        for (Map.Entry<Tool, Button> entry : toolButtons.entrySet()) {
            setSelectedStyle(entry.getValue(), entry.getKey() == tool);
        }
        // The fill tool fills a whole area, so the brush size means nothing to it
        brushSizeSlider.setDisable(tool == Tool.FILL);
        redraw();
    }

    private void configureBrushSizeSlider() {
        brushSizeSlider.setMajorTickUnit(1);
        brushSizeSlider.setMinorTickCount(0);
        brushSizeSlider.setSnapToTicks(true);
        brushSizeSlider.getStyleClass().add("slider-tick-fix");
        brushSizeSlider.setFocusTraversable(false);
        brushSizeSlider.valueProperty().addListener((_, _, _) -> {
            updateBrushSizeLabel();
            redraw();
        });
    }

    /**
     * Makes the brush bigger or smaller by {@code delta} steps. Used by the bracket-key hotkeys.
     */
    private void adjustBrushSize(int delta) {
        brushSizeSlider.setValue(Math.clamp(brushSizeSlider.getValue() + delta, MIN_BRUSH_SIZE, MAX_BRUSH_SIZE));
    }

    private void updateBrushSizeLabel() {
        int brushRadiusInTiles = (int) brushSizeSlider.getValue();
        int brushDiameterInTiles = 2 * brushRadiusInTiles + 1;
        double brushDiameterInPixels = (double) brushDiameterInTiles * Environment.TERRAIN_RESOLUTION_RATIO;
        brushSizeLabel.setText("Brush size: " + brushDiameterInTiles + " tiles  ("
                + AppSettings.getUnitSystem().formatLength(brushDiameterInPixels) + " wide)");
    }

    private void updateTerrainInfoLabel() {
        if (terrainGrid == null) {
            terrainInfoLabel.setText("");
            return;
        }

        UnitSystem unitSystem = AppSettings.getUnitSystem();
        terrainInfoLabel.setText(UnitSystem.formatWholeNumber(terrainGrid.getWidth()) + " x "
                + UnitSystem.formatWholeNumber(terrainGrid.getHeight()) + " tiles  ·  "
                + unitSystem.formatLength((double) terrainGrid.getWidth() * Environment.TERRAIN_RESOLUTION_RATIO) + " x "
                + unitSystem.formatLength((double) terrainGrid.getHeight() * Environment.TERRAIN_RESOLUTION_RATIO));
    }

    private void updateUndoButtons() {
        undoButton.setDisable(editHistory == null || !editHistory.canUndo());
        redoButton.setDisable(editHistory == null || !editHistory.canRedo());
    }

    /**
     * Switches to the editor page with {@code terrainToEdit} on the canvas.
     *
     * @param sourceFile The file the terrain came from, or {@code null} if it is brand new
     * @param name       What the name field starts out as
     */
    private void startEditing(@NotNull TerrainGrid terrainToEdit, @Nullable File sourceFile, @NotNull String name) {
        terrainGrid = terrainToEdit;
        rebuildPalette(terrainToEdit.getTerrainTypes());
        // Every terrain gets its own history, so undo can't reach back into the last one
        editHistory = new TerrainEditHistory(terrainToEdit);
        terrainFile = sourceFile;
        unsavedChanges = false;
        nameField.setText(name);
        statusLabel.setText("");

        terrainImage = new WritableImage(terrainToEdit.getWidth(), terrainToEdit.getHeight());
        terrainPixelWriter = terrainImage.getPixelWriter();
        refreshTerrainImage();
        terrainBlendOverlay.setTerrain(terrainToEdit::get, terrainToEdit.getTerrainTypes(), terrainToEdit.getWidth(), terrainToEdit.getHeight());
        changedTilesFirstX = Integer.MAX_VALUE;
        changedTilesFirstY = Integer.MAX_VALUE;
        changedTilesLastX = -1;
        changedTilesLastY = -1;

        viewNeedsFitting = true;
        viewMovedByPlayer = false;
        updateTerrainInfoLabel();
        updateUndoButtons();
        showPage(editorPage);
        redraw();
    }


    /*
     * Mouse input on the canvas:
     */

    private void setupCanvasMouseEvents() {
        canvas.setOnMouseEntered(_ -> mouseInsideCanvas = true);
        canvas.setOnMouseExited(_ -> {
            mouseInsideCanvas = false;
            redraw();
        });
        canvas.setOnMouseMoved(event -> {
            trackMouse(event);
            redraw();
        });

        canvas.setOnMousePressed(event -> {
            // Takes the keyboard from the name field, so the hotkeys work again
            canvas.requestFocus();
            trackMouse(event);
            lastPanMouseX = event.getX();
            lastPanMouseY = event.getY();
            if (terrainGrid == null) return;

            if (event.isPrimaryButtonDown()) {
                if (selectedTool == Tool.FILL) {
                    // The whole fill is one edit, so one undo takes it all back
                    editHistory.beginEdit();
                    fillFrom(tileXAt(event.getX()), tileYAt(event.getY()));
                    editHistory.finishEdit();
                    updateUndoButtons();
                } else {
                    // The stroke is one edit until the mouse is let go
                    editHistory.beginEdit();
                    painting = true;
                    lastPaintedTileX = NO_TILE;
                    lastPaintedTileY = NO_TILE;
                    paintStrokeTo(tileXAt(event.getX()), tileYAt(event.getY()));
                }
            } else {
                panning = event.isSecondaryButtonDown() || event.isMiddleButtonDown();
            }
            redraw();
        });

        canvas.setOnMouseDragged(event -> {
            trackMouse(event);
            if (terrainGrid == null) return;

            if (painting) {
                paintStrokeTo(tileXAt(event.getX()), tileYAt(event.getY()));
            } else if (panning) {
                viewMovedByPlayer = true;
                viewOffsetX += event.getX() - lastPanMouseX;
                viewOffsetY += event.getY() - lastPanMouseY;
                lastPanMouseX = event.getX();
                lastPanMouseY = event.getY();
            }
            redraw();
        });

        canvas.setOnMouseReleased(_ -> {
            if (painting && editHistory != null) {
                editHistory.finishEdit();
                updateUndoButtons();
            }
            painting = false;
            panning = false;
        });

        canvas.setOnScroll(event -> {
            if (terrainGrid == null) return;

            double rawZoomFactor = event.getDeltaY() > 0 ? ZOOM_FACTOR_PER_SCROLL : 1 / ZOOM_FACTOR_PER_SCROLL;
            double newViewScale = Math.clamp(viewScale * rawZoomFactor, MIN_VIEW_SCALE, MAX_VIEW_SCALE);
            double actualZoomFactor = newViewScale / viewScale;

            // Zooms towards the mouse, so the tile under it stays under it
            viewOffsetX = event.getX() - (event.getX() - viewOffsetX) * actualZoomFactor;
            viewOffsetY = event.getY() - (event.getY() - viewOffsetY) * actualZoomFactor;
            viewScale = newViewScale;
            viewMovedByPlayer = true;
            redraw();
        });
    }

    /**
     * The canvas can change size a few times while the editor is being laid out, so a terrain the player hasn't moved
     * yet is fitted again each time, which leaves it fitted to the screen when the layout settles.
     */
    private void refitUnlessMovedAndRedraw() {
        if (!viewMovedByPlayer) {
            viewNeedsFitting = true;
        }
        redraw();
    }

    private void trackMouse(@NotNull MouseEvent event) {
        hoverMouseX = event.getX();
        hoverMouseY = event.getY();
        mouseInsideCanvas = true;
    }

    private int tileXAt(double screenX) {
        return (int) Math.floor((screenX - viewOffsetX) / viewScale);
    }

    private int tileYAt(double screenY) {
        return (int) Math.floor((screenY - viewOffsetY) / viewScale);
    }


    /*
     * Painting:
     */

    /**
     * Paints from where the last painted tile of this stroke was to the given tile, so the stroke has no gaps
     * however fast the mouse moves.
     */
    private void paintStrokeTo(int tileX, int tileY) {
        if (lastPaintedTileX == NO_TILE) {
            lastPaintedTileX = tileX;
            lastPaintedTileY = tileY;
        }

        int steps = Math.max(Math.abs(tileX - lastPaintedTileX), Math.abs(tileY - lastPaintedTileY));
        for (int step = 0; step <= steps; step++) {
            double progress = (steps == 0) ? 0 : (double) step / steps;
            paintBrushAt((int) Math.round(lastPaintedTileX + (tileX - lastPaintedTileX) * progress),
                    (int) Math.round(lastPaintedTileY + (tileY - lastPaintedTileY) * progress));
        }

        lastPaintedTileX = tileX;
        lastPaintedTileY = tileY;
        unsavedChanges = true;
    }

    private void paintBrushAt(int centerTileX, int centerTileY) {
        int brushRadius = (int) brushSizeSlider.getValue();
        boolean roundBrush = (selectedTool == Tool.ROUND_BRUSH);

        int firstTileX = Math.max(0, centerTileX - brushRadius);
        int lastTileX = Math.min(terrainGrid.getWidth() - 1, centerTileX + brushRadius);
        int firstTileY = Math.max(0, centerTileY - brushRadius);
        int lastTileY = Math.min(terrainGrid.getHeight() - 1, centerTileY + brushRadius);
        for (int tileX = firstTileX; tileX <= lastTileX; tileX++) {
            for (int tileY = firstTileY; tileY <= lastTileY; tileY++) {
                if (!roundBrush || Math.hypot(tileX - centerTileX, tileY - centerTileY) <= brushRadius + 0.5) {
                    setTile(tileX, tileY, selectedTerrainType);
                }
            }
        }
    }

    /**
     * Replaces the area of connected tiles of the same terrain as the starting tile with the selected terrain.
     * A tile is changed as soon as it is queued, so no tile is ever queued twice.
     */
    private void fillFrom(int startTileX, int startTileY) {
        if (!terrainGrid.contains(startTileX, startTileY)) return;

        TerrainType replacedType = terrainGrid.get(startTileX, startTileY);
        if (replacedType == selectedTerrainType) return;

        int terrainHeight = terrainGrid.getHeight();
        int[] pendingTiles = new int[1024];   // Each is x * height + y
        int pendingCount = 0;

        setTile(startTileX, startTileY, selectedTerrainType);
        pendingTiles[pendingCount++] = startTileX * terrainHeight + startTileY;
        while (pendingCount > 0) {
            int tileIndex = pendingTiles[--pendingCount];
            int tileX = tileIndex / terrainHeight;
            int tileY = tileIndex % terrainHeight;

            for (int neighbourIndex = 0; neighbourIndex < NEIGHBOUR_X_OFFSETS.length; neighbourIndex++) {
                int neighbourX = tileX + NEIGHBOUR_X_OFFSETS[neighbourIndex];
                int neighbourY = tileY + NEIGHBOUR_Y_OFFSETS[neighbourIndex];
                if (!terrainGrid.contains(neighbourX, neighbourY) || terrainGrid.get(neighbourX, neighbourY) != replacedType) continue;

                setTile(neighbourX, neighbourY, selectedTerrainType);
                if (pendingCount == pendingTiles.length) {
                    pendingTiles = Arrays.copyOf(pendingTiles, pendingTiles.length * 2);
                }
                pendingTiles[pendingCount++] = neighbourX * terrainHeight + neighbourY;
            }
        }
        unsavedChanges = true;
    }

    /**
     * Changes one tile, and lets the edit history know what it was first, so it can be undone.
     * A tile that already has that terrain is left alone, so a brush passing over it doesn't count as a change.
     */
    private void setTile(int tileX, int tileY, @NotNull TerrainType terrainType) {
        if (terrainGrid.get(tileX, tileY) == terrainType) return;

        editHistory.recordTileBeforeChange(tileX, tileY);
        terrainGrid.set(tileX, tileY, terrainType);
        drawTile(tileX, tileY);
    }

    /**
     * Draws one tile into the image. The blend is told about it, along with every other changed tile, the next time the canvas is drawn.
     */
    private void drawTile(int tileX, int tileY) {
        terrainPixelWriter.setArgb(tileX, tileY, terrainGrid.get(tileX, tileY).getArgbColor());
        markTilesChanged(tileX, tileY, tileX, tileY);
    }

    private void markTilesChanged(int firstTileX, int firstTileY, int lastTileX, int lastTileY) {
        changedTilesFirstX = Math.min(changedTilesFirstX, firstTileX);
        changedTilesFirstY = Math.min(changedTilesFirstY, firstTileY);
        changedTilesLastX = Math.max(changedTilesLastX, lastTileX);
        changedTilesLastY = Math.max(changedTilesLastY, lastTileY);
    }


    /*
     * Undo and redo:
     */

    private void undoLastEdit() {
        if (editHistory == null) return;
        // Undoing in the middle of a stroke ends the stroke, so moving the mouse afterwards doesn't paint the undone part back
        painting = false;
        showChangedTiles(editHistory.undo());
    }

    private void redoLastUndoneEdit() {
        if (editHistory == null) return;
        painting = false;
        showChangedTiles(editHistory.redo());
    }

    /**
     * Brings the image up to date with tiles an undo or redo changed.
     *
     * @param changedTiles {@code null} if nothing changed
     */
    private void showChangedTiles(@Nullable TerrainEditHistory.ChangedTiles changedTiles) {
        updateUndoButtons();
        if (changedTiles == null) return;

        long terrainTileCount = (long) terrainGrid.getWidth() * terrainGrid.getHeight();
        if (changedTiles.tileCount() > terrainTileCount * SHARE_OF_TILES_WORTH_REDRAWING_EVERYTHING) {
            refreshTerrainImage();
        } else {
            int terrainHeight = terrainGrid.getHeight();
            for (int changeIndex = 0; changeIndex < changedTiles.tileCount(); changeIndex++) {
                int tileX = changedTiles.tileIndices()[changeIndex] / terrainHeight;
                int tileY = changedTiles.tileIndices()[changeIndex] % terrainHeight;
                drawTile(tileX, tileY);
            }
        }
        unsavedChanges = true;
        redraw();
    }


    /*
     * Drawing:
     */

    /**
     * Redraws the whole image from the terrain, which is much faster than a tile at a time.
     */
    private void refreshTerrainImage() {
        int terrainWidth = terrainGrid.getWidth();
        int terrainHeight = terrainGrid.getHeight();
        markTilesChanged(0, 0, terrainWidth - 1, terrainHeight - 1);
        int[] pixels = new int[terrainWidth * terrainHeight];
        for (int tileX = 0; tileX < terrainWidth; tileX++) {
            for (int tileY = 0; tileY < terrainHeight; tileY++) {
                pixels[tileY * terrainWidth + tileX] = terrainGrid.get(tileX, tileY).getArgbColor();
            }
        }
        terrainPixelWriter.setPixels(0, 0, terrainWidth, terrainHeight, PixelFormat.getIntArgbInstance(), pixels, 0, terrainWidth);
    }

    private void fitTerrainInView() {
        if (terrainGrid == null || canvas.getWidth() <= 0 || canvas.getHeight() <= 0) return;

        double scaleToFitWidth = canvas.getWidth() / terrainGrid.getWidth();
        double scaleToFitHeight = canvas.getHeight() / terrainGrid.getHeight();
        viewScale = Math.clamp(Math.min(scaleToFitWidth, scaleToFitHeight), MIN_VIEW_SCALE, MAX_VIEW_SCALE);
        viewOffsetX = (canvas.getWidth() - terrainGrid.getWidth() * viewScale) / 2.0;
        viewOffsetY = (canvas.getHeight() - terrainGrid.getHeight() * viewScale) / 2.0;
        viewNeedsFitting = false;
        viewMovedByPlayer = false;
    }

    private void redraw() {
        double canvasWidth = canvas.getWidth();
        double canvasHeight = canvas.getHeight();
        if (canvasWidth <= 0 || canvasHeight <= 0) return;

        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(BACKGROUND_COLOR);
        gc.fillRect(0, 0, canvasWidth, canvasHeight);
        if (terrainGrid == null) return;

        // The canvas has no size until it has been laid out, so the first fit has to wait for the first draw
        if (viewNeedsFitting) {
            fitTerrainInView();
        }

        int terrainWidth = terrainGrid.getWidth();
        int terrainHeight = terrainGrid.getHeight();

        // Only the tiles on screen are drawn, however far the view is zoomed in
        int firstVisibleTileX = (int) Math.max(0, Math.floor(-viewOffsetX / viewScale));
        int endVisibleTileX = (int) Math.min(terrainWidth, Math.ceil((canvasWidth - viewOffsetX) / viewScale));
        int firstVisibleTileY = (int) Math.max(0, Math.floor(-viewOffsetY / viewScale));
        int endVisibleTileY = (int) Math.min(terrainHeight, Math.ceil((canvasHeight - viewOffsetY) / viewScale));
        if (endVisibleTileX > firstVisibleTileX && endVisibleTileY > firstVisibleTileY) {
            int visibleTilesWide = endVisibleTileX - firstVisibleTileX;
            int visibleTilesHigh = endVisibleTileY - firstVisibleTileY;
            gc.setImageSmoothing(false); // Keeps the tiles crisp when scaled up
            gc.drawImage(terrainImage,
                    firstVisibleTileX, firstVisibleTileY, visibleTilesWide, visibleTilesHigh,
                    viewOffsetX + firstVisibleTileX * viewScale, viewOffsetY + firstVisibleTileY * viewScale,
                    visibleTilesWide * viewScale, visibleTilesHigh * viewScale);
        }

        // The blended edges, drawn over the plain terrain for the part of it on screen
        terrainBlendOverlay.tilesChanged(changedTilesFirstX, changedTilesFirstY, changedTilesLastX, changedTilesLastY);
        changedTilesFirstX = Integer.MAX_VALUE;
        changedTilesFirstY = Integer.MAX_VALUE;
        changedTilesLastX = -1;
        changedTilesLastY = -1;
        terrainBlendOverlay.draw(gc, -viewOffsetX / viewScale, -viewOffsetY / viewScale,
                canvasWidth / viewScale, canvasHeight / viewScale, viewScale, viewOffsetX, viewOffsetY, viewScale);
        gc.setImageSmoothing(false);

        gc.setStroke(TERRAIN_BORDER_COLOR);
        gc.setLineWidth(1);
        gc.strokeRect(viewOffsetX, viewOffsetY, terrainWidth * viewScale, terrainHeight * viewScale);

        drawBrushOutline(gc);
    }

    private void drawBrushOutline(@NotNull GraphicsContext gc) {
        if (!mouseInsideCanvas || selectedTool == Tool.FILL) return;

        int brushRadius = (int) brushSizeSlider.getValue();
        double outlineX = viewOffsetX + (tileXAt(hoverMouseX) - brushRadius) * viewScale;
        double outlineY = viewOffsetY + (tileYAt(hoverMouseY) - brushRadius) * viewScale;
        double outlineSize = (2 * brushRadius + 1) * viewScale;

        gc.setStroke(BRUSH_OUTLINE_COLOR);
        gc.setLineWidth(1);
        if (selectedTool == Tool.ROUND_BRUSH) {
            gc.strokeOval(outlineX, outlineY, outlineSize, outlineSize);
        } else {
            gc.strokeRect(outlineX, outlineY, outlineSize, outlineSize);
        }
    }


    /*
     * Saving:
     */

    private void saveTerrain() {
        if (terrainGrid == null) return;

        String terrainName = sanitizeTerrainName(nameField.getText());
        if (terrainName.isEmpty()) {
            showStatus(statusLabel, "Enter a name for the terrain.", true);
            return;
        }

        File targetFile = new File(TERRAIN_DIRECTORY, terrainName + TERRAIN_EXTENSION);
        boolean overwritingAnotherTerrain = targetFile.exists() && !targetFile.equals(terrainFile);
        if (overwritingAnotherTerrain && !confirmOverwrite(terrainName)) return;

        try {
            terrainGrid.save(targetFile);
        } catch (IOException | RuntimeException exception) {
            showStatus(statusLabel, "Could not save: " + MainMenuPane.describeError(exception), true);
            return;
        }

        terrainFile = targetFile;
        lastSavedFile = targetFile;
        unsavedChanges = false;
        nameField.setText(terrainName);
        showStatus(statusLabel, "Saved '" + terrainName + "'", false);
    }

    private boolean confirmOverwrite(@NotNull String terrainName) {
        return confirm("Overwrite Terrain", "Terrain Already Exists",
                "A terrain named '" + terrainName + "' already exists. Do you want to overwrite it?");
    }

    private boolean confirmDiscardChanges() {
        return confirm("Unsaved Changes", "Discard Your Changes?",
                "This terrain has changes that haven't been saved. Do you want to discard them?");
    }

    private static boolean confirm(@NotNull String title, @NotNull String header, @NotNull String message) {
        return Popups.confirm(title, header, message);
    }

    private static @NotNull String sanitizeTerrainName(@NotNull String rawName) {
        String name = rawName.trim().replaceAll("[\\\\/:*?\"<>|]", "_");
        if (name.length() > MAX_TERRAIN_NAME_LENGTH) {
            name = name.substring(0, MAX_TERRAIN_NAME_LENGTH);
        }
        // Windows doesn't allow names that end in a dot or space
        return name.replaceAll("[. ]+$", "");
    }

    private static @NotNull String terrainNameOf(@NotNull File file) {
        String fileName = file.getName();
        return fileName.endsWith(TERRAIN_EXTENSION)
                ? fileName.substring(0, fileName.length() - TERRAIN_EXTENSION.length())
                : fileName;
    }


    /*
     * Building blocks:
     */

    private static void showStatus(@NotNull Label label, @NotNull String message, boolean isError) {
        label.setText(message);
        label.setStyle(isError ? STATUS_STYLE_ERROR : STATUS_STYLE_NORMAL);
        label.setWrapText(true);
    }

    private static @NotNull ScrollPane createScrollPane(@NotNull Pane content) {
        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.getStyleClass().add("transparent-scroll-pane");
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);
        return scrollPane;
    }

    /**
     * A row with the first button on the left and the rest on the right.
     */
    private static @NotNull HBox createButtonRow(@NotNull Button leftButton, @NotNull Button... rightButtons) {
        HBox spacer = new HBox();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox row = new HBox(12, leftButton, spacer);
        row.getChildren().addAll(rightButtons);
        row.setAlignment(Pos.CENTER);
        return row;
    }

    private static @NotNull Label createPageTitle(@NotNull String text) {
        Label label = new Label(text);
        label.getStyleClass().add("title-label");
        label.setStyle("-fx-font-size: 18px;");
        return label;
    }

    private static @NotNull Label createCaption(@NotNull String text) {
        Label label = new Label(text);
        label.getStyleClass().add("caption-label");
        return label;
    }

    private static void markAsPrimary(@NotNull Button button) {
        button.getStyleClass().remove("sim-button");
        button.getStyleClass().add("selected-button");
    }

    private static @NotNull Button createButton(@NotNull String text, @NotNull Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("sim-button");
        button.setFocusTraversable(false);
        button.setOnAction(_ -> action.run());
        return button;
    }

    private static @NotNull Button createSmallButton(@NotNull String text, @NotNull Runnable action) {
        Button button = createButton(text, action);
        button.setStyle("-fx-font-size: 13px; -fx-padding: 8 20;");
        return button;
    }

    /**
     * Lets buttons in a row share the row's width evenly.
     */
    private static void stretch(@NotNull Button @NotNull ... buttons) {
        for (Button button : buttons) {
            button.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(button, Priority.ALWAYS);
        }
    }

    private static void setSelectedStyle(@NotNull Button button, boolean selected) {
        button.getStyleClass().removeAll("sim-button", "selected-button");
        button.getStyleClass().add(selected ? "selected-button" : "sim-button");
    }
}