package edu.msoe.envsim.utilities.apputils.ui.lab;

import edu.msoe.envsim.utilities.apputils.ui.common.ExplainedButton;
import edu.msoe.envsim.utilities.apputils.ui.common.UiControls;
import edu.msoe.envsim.utilities.apputils.ui.menu.MainMenuPane;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * The Lab's Terrains page: every terrain in the {@code environments} folder, to open in the terrain editor or delete, and a
 * button to start a new one. Games are started on these from the New Game page of the main menu.
 */
final class LabTerrainsContent extends VBox {
    private static final int THUMBNAIL_WIDTH = 200;
    private static final int THUMBNAIL_HEIGHT = 120;
    private static final String CARD_SHAPE = "-fx-padding: 10; -fx-background-radius: 6; -fx-border-radius: 6; -fx-cursor: hand;";
    private static final String CARD_COLORS_NORMAL = "-fx-background-color: rgba(45, 45, 45, 0.9); -fx-border-color: #555;";
    private static final String CARD_COLORS_SELECTED = "-fx-background-color: rgba(60, 100, 140, 0.9); -fx-border-color: #88c0d0; -fx-border-width: 2;";

    private record TerrainCard(@NotNull File file, @NotNull VBox node) {
    }

    private final Consumer<File> openTerrainEditor;
    private final TilePane terrainTilePane = new TilePane();
    private final List<TerrainCard> terrainCards = new ArrayList<>();
    private final Button editTerrainButton;
    private final ExplainedButton deleteTerrainButton;
    private @Nullable File selectedTerrainFile = null;

    /**
     * @param openTerrainEditor Opens the terrain editor on a terrain file, or on its New Terrain page for {@code null}
     */
    LabTerrainsContent(@NotNull Consumer<File> openTerrainEditor) {
        super(12);
        this.openTerrainEditor = openTerrainEditor;

        Label titleLabel = new Label("Terrains");
        titleLabel.getStyleClass().add("settings-page-title");
        Label descriptionLabel = UiControls.createHint("The maps games are played on. Open one in the terrain editor to paint it, "
                + "or start a new one. New games are started on them from the main menu. The built-in terrains can't be deleted.");
        descriptionLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: normal;");

        terrainTilePane.setHgap(16);
        terrainTilePane.setVgap(16);
        terrainTilePane.setPrefColumns(4);
        terrainTilePane.setAlignment(Pos.TOP_LEFT);

        ScrollPane terrainScrollPane = new ScrollPane(terrainTilePane);
        terrainScrollPane.getStyleClass().add("transparent-scroll-pane");
        terrainScrollPane.setFitToWidth(true);
        terrainScrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(terrainScrollPane, Priority.ALWAYS);

        Button newTerrainButton = UiControls.createMediumButton("New Terrain...", () -> openTerrainEditor.accept(null));
        editTerrainButton = UiControls.createPrimaryButton("Open in Terrain Editor", this::editSelectedTerrain);
        Button deleteButton = UiControls.createMediumButton("Delete", this::deleteSelectedTerrain);
        UiControls.markAsDanger(deleteButton);
        deleteTerrainButton = new ExplainedButton(deleteButton);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttonRow = new HBox(10, deleteTerrainButton, spacer, newTerrainButton, editTerrainButton);
        buttonRow.setAlignment(Pos.CENTER_RIGHT);

        getChildren().addAll(titleLabel, descriptionLabel, terrainScrollPane, buttonRow);
        VBox.setVgrow(this, Priority.ALWAYS);
    }

    /**
     * Rereads the terrain folder.
     *
     * @param terrainToSelect A terrain to select, such as one that was just saved, or {@code null} to keep the selection
     */
    void refresh(@Nullable File terrainToSelect) {
        if (terrainToSelect != null) selectedTerrainFile = terrainToSelect;
        terrainTilePane.getChildren().clear();
        terrainCards.clear();

        File[] terrainFiles = MainMenuPane.TERRAIN_DIRECTORY.listFiles((_, fileName) -> fileName.endsWith(MainMenuPane.TERRAIN_EXTENSION));
        if (terrainFiles == null || terrainFiles.length == 0) {
            Label emptyLabel = new Label("No terrains yet. Press New Terrain to make one.");
            emptyLabel.getStyleClass().add("caption-label");
            terrainTilePane.getChildren().add(emptyLabel);
            selectedTerrainFile = null;
            updateCards();
            return;
        }
        Arrays.sort(terrainFiles);

        boolean selectionStillExists = false;
        for (File terrainFile : terrainFiles) {
            TerrainCard card = buildTerrainCard(terrainFile);
            terrainCards.add(card);
            terrainTilePane.getChildren().add(card.node());
            if (terrainFile.equals(selectedTerrainFile)) selectionStillExists = true;
        }
        if (!selectionStillExists) selectedTerrainFile = null;
        updateCards();
    }

    private @NotNull TerrainCard buildTerrainCard(@NotNull File terrainFile) {
        ImageView thumbnailView = new ImageView();
        MainMenuPane.showTerrainThumbnailWhenLoaded(terrainFile, thumbnailView, THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT);
        thumbnailView.setFitWidth(THUMBNAIL_WIDTH);
        thumbnailView.setFitHeight(THUMBNAIL_HEIGHT);
        thumbnailView.setPreserveRatio(true);

        Label nameLabel = new Label(MainMenuPane.terrainNameOf(terrainFile));
        nameLabel.getStyleClass().add("title-label");
        nameLabel.setStyle("-fx-font-size: 13px;");

        VBox cardNode = new VBox(8, thumbnailView, nameLabel);
        cardNode.setAlignment(Pos.CENTER);
        // Double-clicking a terrain opens it, like a file
        cardNode.setOnMouseClicked(event -> {
            selectedTerrainFile = terrainFile;
            updateCards();
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) editSelectedTerrain();
        });
        return new TerrainCard(terrainFile, cardNode);
    }

    private void updateCards() {
        for (TerrainCard card : terrainCards) {
            boolean isSelected = card.file().equals(selectedTerrainFile);
            card.node().setStyle(CARD_SHAPE + (isSelected ? CARD_COLORS_SELECTED : CARD_COLORS_NORMAL));
        }
        editTerrainButton.setDisable(selectedTerrainFile == null);
        deleteTerrainButton.setReasonDisabled(MainMenuPane.describeWhyNotDeletable(selectedTerrainFile));
    }

    private void editSelectedTerrain() {
        if (selectedTerrainFile != null) openTerrainEditor.accept(selectedTerrainFile);
    }

    private void deleteSelectedTerrain() {
        if (selectedTerrainFile != null && MainMenuPane.deleteTerrainAfterAsking(selectedTerrainFile)) refresh(null);
    }
}
