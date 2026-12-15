package edu.msoe.envsim.utilities.apputils.training;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.AgentBehavior;
import edu.msoe.envsim.utilities.simutils.AgentData;
import edu.msoe.envsim.utilities.simutils.TerrainGrid;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import edu.msoe.envsim.utilities.simutils.difficulty.Difficulty;
import edu.msoe.envsim.utilities.simutils.freezing.FreezableTrait;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

/**
 * Everything needed to fill one of the Lab's worlds (the test world, a training arena, or the world the best brain is
 * watched in): the terrain, the foods and terrain types it is played with, how much food it starts with, the agents
 * that go in and how each acts, and how hard it is.
 *
 * @param startingFoodShare How much of the most food the world can hold it starts with, from 0 to 1
 * @param agents            The agents that go in, each at a random place. Their food preferences are in the order of {@code foodTypes}.
 * @param energyLossFactor  The world's global energy loss factor, which is held there (see {@link Difficulty})
 * @param exactCopies       Whether children are exact copies of their parents, so nothing evolves
 */
public record WorldPlan(@NotNull TerrainGrid terrain, @NotNull List<Food.FoodType> foodTypes, @NotNull List<TerrainType> terrainTypes,
                        double startingFoodShare, @NotNull List<PlannedAgent> agents, double energyLossFactor, boolean exactCopies) {
    /**
     * An agent that goes into the world
     *
     * @param behavior How it acts on top of what its brain decides
     */
    public record PlannedAgent(@NotNull AgentData agentData, @NotNull AgentBehavior behavior) {
    }

    public WorldPlan {
        agents = List.copyOf(agents);
    }

    /**
     * @return The global energy loss factor at {@code difficultyLevel} of the way from a new game's to the hardest
     */
    public static double energyLossFactorAt(double difficultyLevel) {
        return Difficulty.INITIAL_GELF + difficultyLevel * (Difficulty.FINAL_GLOBAL_ENERGY_LOSS_FACTOR - Difficulty.INITIAL_GELF);
    }

    /**
     * @return This plan with {@code moreAgents} going in as well
     */
    public @NotNull WorldPlan withMoreAgents(@NotNull List<PlannedAgent> moreAgents) {
        List<PlannedAgent> allAgents = new ArrayList<>(agents);
        allAgents.addAll(moreAgents);
        return new WorldPlan(terrain, foodTypes, terrainTypes, startingFoodShare, allAgents, energyLossFactor, exactCopies);
    }

    /**
     * Plants the starting food and puts in the agents. For the {@code populateWorld} of {@link Environment#startNewWorld}
     * or {@link Environment#startOverWithoutDrawing}, once the world has this plan's terrain and foods.
     */
    public void populate(@NotNull Environment world) {
        int foodToPlant = (int) Math.round(world.getMaximumFoodCount() * startingFoodShare);
        for (int foodIndex = 0; foodIndex < foodToPlant; foodIndex++) {
            if (!world.plantFoodWhereItGrows()) break;   // Nothing can grow anywhere
        }
        Vector worldSize = world.getSize();
        for (PlannedAgent plannedAgent : agents) {
            // Each gets a copy of the brain, since a brain can only think for one agent at a time
            Agent agent = new Agent(new AgentData(plannedAgent.agentData(), Vector.random(Vector.ZERO, worldSize)), world);
            agent.setBehavior(plannedAgent.behavior());
        }
    }

    /**
     * Sets the world's difficulty, and whether children are exact copies. A world starts over at the easiest difficulty
     * with nothing frozen, so this comes after it is populated. Must be called while the world isn't running, or by its
     * simulation thread.
     */
    public void applySettings(@NotNull Environment world) {
        applyDifficulty(world.getDifficulty(), energyLossFactor);
        world.setGloballyFrozenTraits(exactCopies ? freezeEverything(foodTypes.size()) : FrozenTraits.NONE);
    }

    /**
     * Holds {@code difficulty} at {@code energyLossFactor}, with the size difficulty at its final value.
     */
    public static void applyDifficulty(@NotNull Difficulty difficulty, double energyLossFactor) {
        difficulty.setGlobalEnergyLossFactor(energyLossFactor);
        difficulty.setSizeDifficulty(Difficulty.TARGET_SIZE_DIFFICULTY_FACTOR);
    }

    /**
     * @return Every trait, every food preference and the brain frozen, so children are exact copies
     */
    public static @NotNull FrozenTraits freezeEverything(int foodTypeCount) {
        Set<Integer> everyFood = new TreeSet<>(IntStream.range(0, foodTypeCount).boxed().toList());
        return new FrozenTraits(EnumSet.allOf(FreezableTrait.class), everyFood);
    }
}
