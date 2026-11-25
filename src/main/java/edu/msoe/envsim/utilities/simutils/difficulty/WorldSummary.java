package edu.msoe.envsim.utilities.simutils.difficulty;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * What the difficulty controller gets to know about the world at the moment it decides.
 * Gathered by {@link WorldScanner} in one pass.
 *
 * @param population            Living agents
 * @param averageRadius         The average radius of the living agents (their current health, not their size gene)
 * @param averageEnergyFraction How full the agents' energy is on average, from 0 (about to starve) to 1 (about to reproduce)
 * @param starvingShare         The portion of agents that are close to starving, from 0 to 1
 * @param foodFillFraction      How much of the food that could be there is there, from 0 (everything eaten) to 1 (fully grown)
 * @param speciesCount          How many species there are, as estimated by the stats recorder from a sample of the agents.
 *                              {@code NaN} if it isn't known (yet).
 * @param largestSpeciesShare
 */
public record WorldSummary(int population, double averageRadius, double averageEnergyFraction,
                           double starvingShare, double foodFillFraction, double speciesCount, double largestSpeciesShare) {
    /**
     * A summary where the number of species isn't known.
     */
    public WorldSummary(int population, double averageRadius, double averageEnergyFraction,
                        double starvingShare, double foodFillFraction) {
        this(population, averageRadius, averageEnergyFraction, starvingShare, foodFillFraction, Double.NaN, Double.NaN);
    }

    public @NotNull WorldSummary withSpeciesCount(double newSpeciesCount, double largestSpeciesShare) {
        return new WorldSummary(population, averageRadius, averageEnergyFraction, starvingShare, foodFillFraction, newSpeciesCount, largestSpeciesShare);
    }
}
