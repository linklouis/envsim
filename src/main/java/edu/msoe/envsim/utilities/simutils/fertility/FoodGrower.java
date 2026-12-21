package edu.msoe.envsim.utilities.simutils.fertility;

import edu.msoe.envsim.Environment;
import edu.msoe.envsim.entities.Food;
import edu.msoe.envsim.utilities.other.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Grows new plants in a world, wherever its {@link FertilityMap} says something would grow, at a rate set by how good
 * the soil is, and never past the most food the world can hold. Every method must be called while holding the
 * world's simulation lock, apart from the getters.
 */
public final class FoodGrower {
    /**
     * How many new plants grow each tick in an empty world with fresh soil, as a share of the most food the world can hold.
     * Growth slows as the world fills up and as the soil gets used up, so an empty world gets most of the way full in a few thousand ticks.
     */
    private static final double NEW_PLANTS_PER_TICK_AS_SHARE_OF_MAXIMUM = 0.0005;
    /**
     * A new plant that lands in a region that is too full tries somewhere else, up to this many times in all.
     * If every try lands somewhere full, nearly the whole world is full, so it gives up.
     */
    private static final int MAX_PLANTING_ATTEMPTS = 10;

    private final Environment environment;
    /** The world's fertility map. Asked for every time, since the world makes a new one when its food types change. */
    private final Supplier<FertilityMap> fertilityMapSupplier;
    /** How many plants there are, counting the ones planted since they were last added to the world */
    private final IntSupplier foodCountIncludingNewlyPlanted;

    /** The most food this world can hold. See {@link #updateFoodLimits}. */
    private int maximumFoodCount = 0;
    /** How much room food had to grow when the soil was fresh, which the soil is compared with to see how good it is now. */
    private double freshSoilSpawnWeight = 0;
    /** Plants that are due to grow but don't add up to a whole one yet. */
    private double plantsOwed = 0;
    /** How good the soil was at the last growth step, compared with fresh soil. Shown in the telemetry. */
    private volatile double latestSoilQuality = Double.NaN;

    /**
     * @param environment                    The world the plants grow in
     * @param fertilityMapSupplier           Gives the world's fertility map as it is right now
     * @param foodCountIncludingNewlyPlanted How many plants there are, counting the ones planted since they were last added to the world
     */
    public FoodGrower(@NotNull Environment environment, @NotNull Supplier<FertilityMap> fertilityMapSupplier,
                      @NotNull IntSupplier foodCountIncludingNewlyPlanted) {
        this.environment = environment;
        this.fertilityMapSupplier = fertilityMapSupplier;
        this.foodCountIncludingNewlyPlanted = foodCountIncludingNewlyPlanted;
    }

    /**
     * Plants one piece of food wherever the fertility map says something would grow, in a region that has room for it.
     * A region that is getting full turns away more and more of the plants that land in it, and those try again somewhere else.
     * @return false if nothing can grow anywhere, or if every try landed somewhere full
     */
    public boolean plantFoodWhereItGrows() {
        FertilityMap fertilityMap = fertilityMapSupplier.get();
        for (int attempt = 0; attempt < MAX_PLANTING_ATTEMPTS; attempt++) {
            int foodTypeIndex = fertilityMap.pickFoodTypeToGrow();
            if (foodTypeIndex < 0) return false;
            Vector position = fertilityMap.pickGrowthPosition(foodTypeIndex);
            if (position == null) return false;
            if (ThreadLocalRandom.current().nextDouble() >= fertilityMap.getRoomLeftAt(position)) continue;   // Turned away, so try again

            Food newFood = new Food(position, foodTypeIndex, environment);
            fertilityMap.useUpFertilityFor(position, newFood.getMaxSize());   // The food is already counted, because every Food registers itself when it is added
            return true;
        }
        return false;
    }

    /**
     * Grows new plants at a rate set by how good the soil is right now, slowing down as the world fills up,
     * and never going past {@link #maximumFoodCount}. The new plants still have to be added to the world afterwards.
     */
    public void growNewFood() {
        if (maximumFoodCount <= 0 || freshSoilSpawnWeight <= 0) return;

        double soilQuality = fertilityMapSupplier.get().getTotalSpawnWeight() / freshSoilSpawnWeight;
        latestSoilQuality = soilQuality;
        double roomLeft = Math.max(0, 1.0 - (double) environment.getFoodCount() / maximumFoodCount);
        plantsOwed += maximumFoodCount * NEW_PLANTS_PER_TICK_AS_SHARE_OF_MAXIMUM * soilQuality * roomLeft;

        while (plantsOwed >= 1 && foodCountIncludingNewlyPlanted.getAsInt() < maximumFoodCount) {
            plantsOwed--;
            if (!plantFoodWhereItGrows()) {
                plantsOwed = 0;   // Nothing can grow anywhere right now, or everywhere it can is full
                break;
            }
        }
    }

    /**
     * Works out the most food this world can hold, and how much room food has to grow on fresh soil.
     * Call whenever the soil starts over or the terrain changes.
     * After a terrain edit the soil isn't fresh anymore, so the soil as it is then becomes the new reference.
     */
    public void updateFoodLimits() {
        FertilityMap fertilityMap = fertilityMapSupplier.get();
        // Every region's limit added up, so the whole world can't hold more than its regions can between them
        maximumFoodCount = (int) Math.round(fertilityMap.getTotalFoodCapacity());
        freshSoilSpawnWeight = fertilityMap.getTotalSpawnWeight();
    }

    /**
     * Forgets the plants that were due and the soil quality, for a world that has just been cleared.
     */
    public void reset() {
        plantsOwed = 0;
        latestSoilQuality = Double.NaN;
    }

    /**
     * @return The most plants this world can hold, see {@link #updateFoodLimits}
     */
    public int getMaximumFoodCount() {
        return maximumFoodCount;
    }

    /**
     * @return How good the soil is right now compared with fresh soil, where 1 is as good, or {@code NaN} before any food has grown
     */
    public double getSoilQuality() {
        return latestSoilQuality;
    }
}
