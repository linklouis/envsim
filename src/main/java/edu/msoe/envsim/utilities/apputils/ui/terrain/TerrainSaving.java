package edu.msoe.envsim.utilities.apputils.ui.terrain;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.utilities.apputils.BuiltInTerrains;
import edu.msoe.envsim.utilities.apputils.ui.common.Popups;
import edu.msoe.envsim.utilities.apputils.ui.menu.MainMenuPane;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;

/**
 * Saves terrains into the environments folder, under names that work as file names and that aren't a built-in terrain's.
 */
public final class TerrainSaving {
    private static final int MAX_TERRAIN_NAME_LENGTH = 80;

    private TerrainSaving() {
    }

    /**
     * Saves the terrain of the world being played, after asking if there is already a terrain with this name.
     *
     * @param typedName What the player typed. Characters that can't be in a file name are replaced.
     * @return The name it was saved as, or {@code null} if it wasn't saved, in which case the player has been told why
     */
    public static @Nullable String saveWorldTerrainAfterAsking(@NotNull Environment environment, @NotNull String typedName) {
        String terrainName = cleanUpName(typedName);
        String nameProblem = describeNameProblem(terrainName);
        if (nameProblem != null) {
            Popups.showError("Can't Use That Name", "The terrain wasn't saved.", nameProblem);
            return null;
        }

        File terrainFile = fileFor(terrainName);
        if (terrainFile.exists() && !confirmOverwrite(terrainName)) return null;

        try {
            environment.saveTerrain(terrainFile);
        } catch (IOException | RuntimeException exception) {
            Popups.showError("Save Failed", "Could not save '" + terrainName + "'.", MainMenuPane.describeError(exception));
            return null;
        }
        return terrainName;
    }

    public static @NotNull File fileFor(@NotNull String terrainName) {
        return new File(MainMenuPane.TERRAIN_DIRECTORY, terrainName + MainMenuPane.TERRAIN_EXTENSION);
    }

    public static boolean confirmOverwrite(@NotNull String terrainName) {
        return Popups.confirm("Overwrite Terrain", "Terrain Already Exists",
                "A terrain named '" + terrainName + "' already exists. Do you want to overwrite it?");
    }

    /**
     * @return {@code typedName} as a name that works as a file name, which is empty if there is nothing left of it
     */
    public static @NotNull String cleanUpName(@NotNull String typedName) {
        String name = typedName.trim().replaceAll("[\\\\/:*?\"<>|]", "_");
        if (name.length() > MAX_TERRAIN_NAME_LENGTH) {
            name = name.substring(0, MAX_TERRAIN_NAME_LENGTH);
        }
        // Windows doesn't allow names that end in a dot or space
        return name.replaceAll("[. ]+$", "");
    }

    /**
     * @param terrainName A name from {@link #cleanUpName}
     * @return Why a terrain can't be saved with this name, or {@code null} if it can
     */
    public static @Nullable String describeNameProblem(@NotNull String terrainName) {
        if (terrainName.isEmpty()) return "Enter a name for the terrain.";
        if (BuiltInTerrains.includes(terrainName)) {
            return "'" + terrainName + "' is a built-in terrain, which can't be saved over. Give yours another name.";
        }
        return null;
    }

    /**
     * @return {@code baseName}, or {@code baseName} with the lowest number after it that there is no terrain called yet
     */
    static @NotNull String findUnusedName(@NotNull String baseName) {
        if (!fileFor(baseName).exists()) return baseName;
        int number = 2;
        while (fileFor(baseName + " " + number).exists()) number++;
        return baseName + " " + number;
    }
}
