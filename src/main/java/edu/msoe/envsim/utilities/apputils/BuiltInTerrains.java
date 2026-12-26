package edu.msoe.envsim.utilities.apputils;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.utilities.simutils.TerrainGrid;
import edu.msoe.envsim.utilities.simutils.TerrainPreset;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The terrains that come with the game (Standard, Island and Grassland), which are written into the environments
 * folder every time it starts, sized to fit the screen.
 */
public final class BuiltInTerrains {
    /** The terrains written by {@link #write}, by name, in the order they are written */
    private static final Map<String, TerrainPreset> BUILT_IN_TERRAINS = new LinkedHashMap<>();

    static {
        BUILT_IN_TERRAINS.put("Standard", TerrainPreset.COAST);
        BUILT_IN_TERRAINS.put("Island", TerrainPreset.ISLAND);
        BUILT_IN_TERRAINS.put("Grassland", TerrainPreset.GRASSLAND);
    }

    private BuiltInTerrains() {
    }

    /**
     * Writes the built-in terrains (Standard, Island and Grassland), sized for a world of {@code worldWidth} by
     * {@code worldHeight}. The world's size comes from the screen, so one that was made on a different screen is
     * written again to fit this one. One that already fits is left alone, since each is tens of megabytes.
     * Any other terrains are never touched.
     */
    public static void write(int worldWidth, int worldHeight) {
        File environmentsDirectory = new File("environments");
        int terrainWidth = worldWidth / Environment.TERRAIN_RESOLUTION_RATIO;
        int terrainHeight = worldHeight / Environment.TERRAIN_RESOLUTION_RATIO;

        for (Map.Entry<String, TerrainPreset> builtInTerrain : BUILT_IN_TERRAINS.entrySet()) {
            writeIfOutdated(new File(environmentsDirectory, builtInTerrain.getKey() + ".terrain"),
                    builtInTerrain.getValue(), terrainWidth, terrainHeight);
        }
    }

    /**
     * @return Whether the terrain with this name is one of the built-in terrains, which are written again every time
     * the app starts, so deleting one wouldn't last. Capitals don't matter, since they don't in Windows file names.
     */
    public static boolean includes(@NotNull String terrainName) {
        return BUILT_IN_TERRAINS.keySet().stream().anyMatch(terrainName::equalsIgnoreCase);
    }

    /**
     * Writes {@code preset} to {@code terrainFile} at the given size, unless the file is already that size.
     * A failure is only printed, so one bad file doesn't stop the app from starting.
     */
    private static void writeIfOutdated(@NotNull File terrainFile, @NotNull TerrainPreset preset,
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
}
