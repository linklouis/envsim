package edu.msoe.envsim.utilities.apputils.ui.terrain;

import edu.msoe.envsim.utilities.apputils.AppSettings;
import edu.msoe.envsim.utilities.apputils.TerrainLibrary;
import edu.msoe.envsim.utilities.apputils.ui.common.Popups;
import edu.msoe.envsim.utilities.apputils.ui.menu.MainMenuPane;
import edu.msoe.envsim.utilities.simutils.TerrainGrid;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The three ways to add terrain types that only a terrain file has to the {@link TerrainLibrary}, keeping their ids, so
 * the terrain's tiles of those types count as the library's afterwards:
 * <ul>
 *     <li>Being asked when a terrain that uses some is opened in the editor or started as a new game, see
 *         {@link #offerToAddToLibrary}. Saying "Don't Ask Again" only stops this one.</li>
 *     <li>The terrain editor's button for each one, see {@link #addToLibrary}.</li>
 *     <li>The Terrain Types page's import button, see {@link #importFromTerrainFile}.</li>
 * </ul>
 * They all add the same way, so whichever is used first, the others just find nothing left to add.
 */
public final class TerrainTypeImports {
    private static final File TERRAIN_DIRECTORY = new File("environments");
    private static final String TERRAIN_EXTENSION = ".terrain";

    private static final ButtonType ADD = new ButtonType("Add to Library", ButtonBar.ButtonData.OK_DONE);
    private static final ButtonType NOT_NOW = new ButtonType("Not Now", ButtonBar.ButtonData.CANCEL_CLOSE);
    private static final ButtonType DONT_ASK_AGAIN = new ButtonType("Don't Ask Again", ButtonBar.ButtonData.OTHER);
    private static final ButtonType IMPORT = new ButtonType("Import", ButtonBar.ButtonData.OK_DONE);
    private static final String WHAT_ADDING_DOES = "Adding them lets you change them on the Terrain Types page, blend "
            + "them with other terrains in Settings, and choose which foods grow on them. Either way, the terrain keeps "
            + "its own copy of them.";

    private TerrainTypeImports() {
    }

    /**
     * Asks whether to add the terrain types a terrain uses that the library doesn't have, unless the player said not to
     * be asked about them. Does nothing if there are none, or if the library can't be read.
     *
     * @param terrainTypesInUse The terrain types the terrain's tiles are
     * @param terrainName       What the terrain is called, to say which one it is
     * @return Whether any were added
     */
    public static boolean offerToAddToLibrary(@NotNull List<TerrainType> terrainTypesInUse, @NotNull String terrainName) {
        List<TerrainType> libraryTerrainTypes;
        try {
            libraryTerrainTypes = TerrainLibrary.load();
        } catch (IOException exception) {
            return false;
        }
        List<TerrainType> toOffer = new ArrayList<>();
        for (TerrainType terrainType : TerrainLibrary.notIn(libraryTerrainTypes, terrainTypesInUse)) {
            if (!AppSettings.isTerrainTypeNotToOffer(terrainType.getId())) toOffer.add(terrainType);
        }
        if (toOffer.isEmpty()) return false;

        Popups.SeveralChosen answer = Popups.chooseSeveral("New Terrain Types",
                "Add " + describeNames(toOffer) + " to your terrain library?",
                "'" + terrainName + "' uses terrain types your terrain library doesn't have. " + WHAT_ADDING_DOES,
                namesOf(toOffer), ADD, NOT_NOW, DONT_ASK_AGAIN);
        if (answer.answer() == DONT_ASK_AGAIN) {
            AppSettings.stopOfferingTerrainTypes(toOffer.stream().map(TerrainType::getId).toList());
            return false;
        }
        if (answer.answer() != ADD) return false;
        return addToLibrary(chosenFrom(toOffer, answer));
    }

    /**
     * Like {@link #offerToAddToLibrary(List, String)}, for a terrain file. Only the start of the file is read, unless
     * it was saved with terrain types that might need offering.
     */
    public static boolean offerToAddToLibrary(@NotNull File terrainFile) {
        try {
            List<TerrainType> libraryTerrainTypes = TerrainLibrary.load();
            boolean anyToOffer = TerrainLibrary.notIn(libraryTerrainTypes, TerrainGrid.readTerrainTypes(terrainFile)).stream()
                    .anyMatch(terrainType -> !AppSettings.isTerrainTypeNotToOffer(terrainType.getId()));
            if (!anyToOffer) return false;
            return offerToAddToLibrary(TerrainGrid.load(terrainFile).getTerrainTypesInUse(), terrainNameOf(terrainFile));
        } catch (IOException exception) {
            // Whatever reads it next says what is wrong with it
            return false;
        }
    }

    /**
     * Adds the terrain types to the library, and tells the player if that failed.
     *
     * @return Whether any were added
     */
    static boolean addToLibrary(@NotNull List<TerrainType> terrainTypes) {
        if (terrainTypes.isEmpty()) return false;
        try {
            return !TerrainLibrary.addTerrainTypes(terrainTypes).isEmpty();
        } catch (IOException exception) {
            Popups.showError("Could Not Add Terrain Types", "The terrain library couldn't be changed.", exception.getMessage());
            return false;
        }
    }

    /**
     * Lets the player pick a saved terrain, then which of its terrain types that the library doesn't have to add.
     *
     * @return Whether any were added
     */
    public static boolean importFromTerrainFile() {
        File[] terrainFiles = TERRAIN_DIRECTORY.listFiles((_, fileName) -> fileName.endsWith(TERRAIN_EXTENSION));
        if (terrainFiles == null || terrainFiles.length == 0) {
            Popups.showMessage("Import Terrain Types", "No terrains to import from",
                    "There are no saved terrains in the 'environments' folder yet.");
            return false;
        }
        Arrays.sort(terrainFiles);
        List<String> terrainNames = Arrays.stream(terrainFiles).map(TerrainTypeImports::terrainNameOf).toList();
        String terrainName = Popups.chooseOne("Import Terrain Types", "Import terrain types from a terrain",
                "Terrain:", terrainNames).orElse(null);
        if (terrainName == null) return false;

        List<TerrainType> toImport;
        try {
            TerrainGrid terrain = TerrainGrid.load(new File(TERRAIN_DIRECTORY, terrainName + TERRAIN_EXTENSION));
            // Every terrain type saved with it, even ones no tile is right now, since the player may want one back
            toImport = TerrainLibrary.notIn(TerrainLibrary.load(), terrain.getTerrainTypes());
        } catch (IOException | RuntimeException exception) {
            Popups.showError("Import Failed", "Could not read '" + terrainName + "'.", MainMenuPane.describeError(exception));
            return false;
        }
        if (toImport.isEmpty()) {
            Popups.showMessage("Import Terrain Types", "Nothing new in '" + terrainName + "'",
                    "Your terrain library already has every terrain type that '" + terrainName + "' was saved with.");
            return false;
        }

        Popups.SeveralChosen answer = Popups.chooseSeveral("Import Terrain Types",
                "Import from '" + terrainName + "'?",
                "These terrain types were saved with '" + terrainName + "', and your terrain library doesn't have them. "
                        + WHAT_ADDING_DOES, namesOf(toImport), IMPORT, ButtonType.CANCEL);
        if (answer.answer() != IMPORT) return false;
        return addToLibrary(chosenFrom(toImport, answer));
    }

    private static @NotNull List<TerrainType> chosenFrom(@NotNull List<TerrainType> choices, Popups.@NotNull SeveralChosen answer) {
        return answer.chosenIndices().stream().map(choices::get).toList();
    }

    private static @NotNull List<String> namesOf(@NotNull List<TerrainType> terrainTypes) {
        return terrainTypes.stream().map(TerrainType::getDisplayName).toList();
    }

    /**
     * @return The names in a sentence, like "Shallows", "Shallows and Ice", or "3 terrain types"
     */
    private static @NotNull String describeNames(@NotNull List<TerrainType> terrainTypes) {
        if (terrainTypes.size() == 1) return "'" + terrainTypes.getFirst().getDisplayName() + "'";
        if (terrainTypes.size() == 2) {
            return "'" + terrainTypes.get(0).getDisplayName() + "' and '" + terrainTypes.get(1).getDisplayName() + "'";
        }
        return terrainTypes.size() + " terrain types";
    }

    private static @NotNull String terrainNameOf(@NotNull File file) {
        String fileName = file.getName();
        return fileName.substring(0, fileName.length() - TERRAIN_EXTENSION.length());
    }
}
