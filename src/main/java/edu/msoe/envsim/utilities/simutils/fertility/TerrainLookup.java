package edu.msoe.envsim.utilities.simutils.fertility;

import edu.msoe.envsim.utilities.simutils.TerrainType;
import org.jetbrains.annotations.NotNull;

/**
 * Tells the fertility classes what terrain each tile is, without tying them to where the terrain is stored.
 * The {@code Environment} can pass {@code (tileX, tileY) -> terrainData[tileX][tileY]},
 * and a {@code TerrainGrid} can pass {@code terrainGrid::get}.
 */
@FunctionalInterface
public interface TerrainLookup {
    @NotNull TerrainType terrainAt(int tileX, int tileY);
}