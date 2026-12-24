package edu.msoe.envsim.utilities.apputils;

import edu.msoe.envsim.Environment;
import org.jetbrains.annotations.NotNull;

/**
 * Plants the food a world starts with, for a new game and for the Lab's worlds.
 */
public final class StartingFood {
    /**
     * How many plants in a row can fail to find room before the starting food stops being planted. A single failure is
     * only bad luck, since plants keep landing in regions that are getting full, but this many means there is no room left.
     */
    private static final int MAX_PLANTING_FAILURES_IN_A_ROW = 100;

    private StartingFood() {
    }

    /**
     * Plants {@code foodCount} pieces of food, or as many as the world has room for. Call while populating a new world.
     */
    public static void plant(@NotNull Environment world, int foodCount) {
        int plantedFoodCount = 0;
        int failuresInARow = 0;
        while (plantedFoodCount < foodCount && failuresInARow < MAX_PLANTING_FAILURES_IN_A_ROW) {
            if (world.plantFoodWhereItGrows()) {
                plantedFoodCount++;
                failuresInARow = 0;
            } else {
                failuresInARow++;   // Never anything else if nothing can grow anywhere, such as an all-desert map with no desert food
            }
        }
    }
}
