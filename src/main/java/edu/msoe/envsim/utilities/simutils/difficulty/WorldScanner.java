package edu.msoe.envsim.utilities.simutils.difficulty;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.entities.MobileEntity;
import edu.msoe.envsim.entities.StationaryEntity;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;

/**
 * Takes a {@link WorldSummary} of the world. One pass over the entities, no allocation per entity,
 * and it only runs once per control interval (a thousand ticks), so it costs next to nothing.
 */
final class WorldScanner {
    /**
     * An agent with less than this portion of its energy counts as close to starving.
     */
    private static final double STARVING_ENERGY_FRACTION = 0.2;

    private WorldScanner() {
    }

    /**
     * Call while holding the environment's simulation lock, so the entity lists aren't being changed.
     */
    static @NotNull WorldSummary scan(@NotNull Collection<MobileEntity> mobileEntities,
                                      @NotNull Collection<StationaryEntity> stationaryEntities) {
        int population = 0;
        int starvingCount = 0;
        double radiusTotal = 0;
        double energyFractionTotal = 0;
        for (MobileEntity entity : mobileEntities) {
            if (entity instanceof Agent agent && agent.isAlive()) {
                double energyFraction = Math.clamp(agent.getEnergyFraction(), 0.0, 1.0);
                population++;
                radiusTotal += agent.getRadius();
                energyFractionTotal += energyFraction;
                if (energyFraction < STARVING_ENERGY_FRACTION) {
                    starvingCount++;
                }
            }
        }

        double foodRadiusTotal = 0;
        double foodMaximumRadiusTotal = 0;
        for (StationaryEntity entity : stationaryEntities) {
            if (entity instanceof Food food) {
                foodRadiusTotal += food.getRadius();
                foodMaximumRadiusTotal += food.getMaxSize();
            }
        }

        if (population == 0) {
            return new WorldSummary(0, 0, 0, 0, 0);
        }
        double foodFillFraction = (foodMaximumRadiusTotal > 0) ? foodRadiusTotal / foodMaximumRadiusTotal : 1.0;
        return new WorldSummary(population, radiusTotal / population, energyFractionTotal / population,
                (double) starvingCount / population, foodFillFraction);
    }
}
