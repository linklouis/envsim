package edu.msoe.envsim.utilities.apputils;

import edu.msoe.envsim.entities.Agent;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.simutils.difficulty.DifficultyOptions;
import edu.msoe.envsim.utilities.simutils.freezing.FreezableTrait;
import edu.msoe.envsim.utilities.simutils.freezing.FrozenTraits;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * How the player wants a new game to start. Amounts are compared with the usual amount for the size of the world, so
 * the same setup works on any terrain. Never changes once made. Anything out of range is moved to the closest value allowed.
 *
 * @param agentPercentage   How many agents there are, as a percentage of the usual number
 * @param foodPercentage    How much food there is, as a percentage of the usual amount
 * @param smallestAgentSize The smallest size an agent can start with
 * @param largestAgentSize  The largest size an agent can start with
 * @param frozenTraits      The traits that are frozen for the whole game from the start
 * @param frozenFoodNames   The foods whose preference is frozen for the whole game from the start. By name, since a
 *                          food's place in the food library can change between games.
 * @param difficultyOptions How the difficulty behaves
 * @param crowdingHurts     Whether agents in too tight a crowd get crushed
 */
public record NewGameSetup(int agentPercentage, int foodPercentage, int smallestAgentSize, int largestAgentSize,
                           @NotNull Set<FreezableTrait> frozenTraits, @NotNull Set<String> frozenFoodNames,
                           @NotNull DifficultyOptions difficultyOptions, boolean crowdingHurts) {
    public static final int MIN_AGENT_PERCENTAGE = 10;
    public static final int MAX_AGENT_PERCENTAGE = 200;
    public static final int MIN_FOOD_PERCENTAGE = 0;
    public static final int MAX_FOOD_PERCENTAGE = 200;
    public static final int MIN_AGENT_SIZE = (int) Agent.MIN_SIZE;
    public static final int MAX_AGENT_SIZE = 60;

    /** What a game starts with if the player doesn't change anything */
    public static final NewGameSetup DEFAULT = new NewGameSetup(100, 100, 3, 33, Set.of(), Set.of(), DifficultyOptions.DEFAULT, true);

    public NewGameSetup {
        agentPercentage = Math.clamp(agentPercentage, MIN_AGENT_PERCENTAGE, MAX_AGENT_PERCENTAGE);
        foodPercentage = Math.clamp(foodPercentage, MIN_FOOD_PERCENTAGE, MAX_FOOD_PERCENTAGE);
        smallestAgentSize = Math.clamp(smallestAgentSize, MIN_AGENT_SIZE, MAX_AGENT_SIZE);
        largestAgentSize = Math.clamp(largestAgentSize, smallestAgentSize, MAX_AGENT_SIZE);
        frozenTraits = Set.copyOf(frozenTraits);
        frozenFoodNames = Set.copyOf(frozenFoodNames);
    }

    /**
     * @return A random size for one of the starting agents
     */
    public double pickRandomAgentSize() {
        return Math.random() * (largestAgentSize - smallestAgentSize) + smallestAgentSize;
    }

    /**
     * @param foodTypes The food types of the game. Frozen foods it doesn't have are skipped.
     * @return What is frozen for the whole game
     */
    public @NotNull FrozenTraits getFrozenTraitsFor(@NotNull List<Food.FoodType> foodTypes) {
        Set<Integer> frozenFoodTypeIndices = new TreeSet<>();
        for (String foodName : frozenFoodNames) {
            int foodTypeIndex = Food.indexOfFoodNamed(foodTypes, foodName);
            if (foodTypeIndex >= 0) frozenFoodTypeIndices.add(foodTypeIndex);
        }
        return new FrozenTraits(frozenTraits, frozenFoodTypeIndices);
    }
}
