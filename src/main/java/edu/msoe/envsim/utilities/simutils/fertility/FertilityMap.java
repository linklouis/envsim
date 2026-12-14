package edu.msoe.envsim.utilities.simutils.fertility;

import edu.msoe.envsim.utilities.other.Vector;
import edu.msoe.envsim.utilities.simutils.TerrainType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Decides where new food grows, and of what type.
 * <p>
 * Each food type's chance of growing on a tile is:
 * </p>
 * <pre>
 *     habitat weight × soil fertility ^ {@value #FERTILITY_SPAWN_EXPONENT} ÷ (1 + food already on the tile ÷ tile capacity)
 * </pre>
 * <ul>
 *     <li><b>Habitat weight</b> comes from the food type's {@link FoodHabitat}: the terrain and how far it is from water.
 *         It only changes when the terrain does. It is a relative density, so a type whose habitat is a thin strip
 *         (like the water's edge) needs a big weight to still be common.</li>
 *     <li><b>Soil fertility</b> is shared by every food type. Each tile has a baseline, from smooth noise, that it
 *         normally sits at. Growing a plant uses some of it up, and it slowly comes back, but never past the baseline.
 *         Hotspots raise tiles above their baseline, so a hotspot that keeps growing plants eventually runs out,
 *         and new hotspots appear elsewhere to keep the total roughly steady. Raising it to a power makes rich soil
 *         much more attractive than average soil, which is what makes hotspots into noticeable patches.</li>
 *     <li><b>Crowding</b> keeps plants from piling into a rich tile that nobody is eating from. That way a hotspot
 *         only drains when agents are actually grazing it.</li>
 * </ul>
 * <p>
 * <b>Regions.</b> The world is also split into square regions of {@link #REGION_SIZE_IN_TILES} tiles a side, and each
 * region can hold only so much food, set by how much of it can grow food (see {@link #getRoomLeftAt}). A region that is
 * full stops growing, without holding up any other region, so a patch that nobody grazes can't use up the whole world's food.
 * </p>
 * <p>
 * Positions are in world units, and tiles are the same as the terrain's. Tile indices are
 * {@code tileX * heightInTiles + tileY}, like the {@code Environment}'s terrain arrays.
 * </p>
 * <p>
 * Not thread safe. Use it from the simulation thread only, outside the parallel parts of a step,
 * or hold the same lock the simulation step holds.
 * </p>
 */
public final class FertilityMap {
    /* Baseline soil */
    /** About how many tiles apart the naturally richer and poorer areas of ground are. */
    private static final double BASELINE_FEATURE_SIZE_IN_TILES = 12;
    private static final int BASELINE_NOISE_LAYERS = 3;
    /** The baseline ranges from {@code 1 - this} to {@code 1 + this}. */
    private static final double BASELINE_VARIATION = 0.5;

    /* Using up and regrowing */
    /** How much fertility a plant takes from its tile when it grows, for each unit of its max size. */
    private static final double FERTILITY_COST_PER_PLANT_SIZE = 0.01;
    /** How much of a tile's baseline comes back each update. 0.02 means an empty tile is full again after 50 updates. */
    private static final double REGROWTH_SHARE_OF_BASELINE_PER_UPDATE = 0.02;
    /** Regrowth and new hotspots are handled every this many ticks, since nothing about them needs to be exact. */
    private static final int TICKS_BETWEEN_UPDATES = 20;

    /* Spawning */
    /**
     * Food is this many times more likely to grow for every doubling of a tile's soil fertility.
     * 1 would make it directly proportional, which spreads food almost evenly. 3 makes rich patches stand out:
     * at your world size, about a third of the food lands on the richest 5% of the ground.
     */
    private static final int FERTILITY_SPAWN_EXPONENT = 3;
    /** How much food a tile can hold before its chance of growing more is halved. */
    private static final double TILE_FOOD_CAPACITY = 1.0;

    /* Regions */
    /**
     * How many tiles wide and tall each region is. Big enough that a fully fertile region holds about ten plants,
     * small enough that a world has hundreds of regions, so a crowded patch only blocks its own neighbourhood.
     */
    private static final int REGION_SIZE_IN_TILES = 64;

    /* Hotspots */
    /** How much extra fertility all the hotspots should add up to, for each tile where something can grow, measured in baselines. */
    private static final double TARGET_HOTSPOT_SURPLUS_PER_HABITABLE_TILE = 0.08;
    private static final double MIN_HOTSPOT_RADIUS_IN_TILES = 3;
    private static final double MAX_HOTSPOT_RADIUS_IN_TILES = 8;
    /** How many baselines a new hotspot adds at its center. */
    private static final double MIN_HOTSPOT_PEAK_BONUS = 1.0;
    private static final double MAX_HOTSPOT_PEAK_BONUS = 3.0;
    /** How many radii out from its center a hotspot still affects. Past this it adds almost nothing. */
    private static final double HOTSPOT_REACH_IN_RADII = 2.5;
    /** Stacked hotspots can't push a tile past this many baselines. */
    private static final double MAX_FERTILITY_IN_BASELINES = 5.0;
    /** A hotspot that adds less than this counts as having added nothing, because the ground it landed on was already full. */
    private static final double MIN_MEANINGFUL_HOTSPOT_SURPLUS = 1.0;
    /** Filling a new world with hotspots stops once this many in a row added nothing, so it can't loop forever. */
    private static final int MAX_USELESS_HOTSPOTS_IN_A_ROW = 25;
    private static final double NO_HABITABLE_TILES = -1;

    /* Water distance, squeezed into one byte per tile */
    private static final int WATER_DISTANCE_CODE_COUNT = 256;
    /** Distances this far or further all count the same. Habitats don't care about water that is this far away. */
    private static final int MAX_TRACKED_WATER_DISTANCE = 254;
    private static final int NO_WATER_CODE = 255;


    private final FoodHabitat[] habitatByFoodType;
    private final double tileSizeInWorldUnits;
    /** How much habitat weight a tile needs to count as able to grow a full share of food. See {@link #calculateTileGrowingCapacity}. */
    private final double fullTileHabitatWeight;
    /** A region can hold one plant for every this many tiles of it that can fully grow food. */
    private final double tilesPerPlantAtMost;

    private long seed;
    private int widthInTiles;
    private int heightInTiles;
    private int tileCount;

    /** The {@link TerrainType} ordinal of every tile. */
    private byte[] terrainOrdinals;
    /** How far every tile is from water, as a number from 0 to {@link #MAX_TRACKED_WATER_DISTANCE}, or {@link #NO_WATER_CODE}. Read with {@code & 0xFF}. */
    private byte[] waterDistanceCodes;
    /**
     * {@code habitatWeightTable[foodTypeIndex][terrainOrdinal][waterDistanceCode]}. Small, since it only depends on the
     * kinds of terrain and the distances, not on how many tiles there are.
     */
    private double[][][] habitatWeightTable;
    private float[] baselineFertility;
    private float[] soilFertility;
    private short[] foodCountInTile;
    private WeightedTileSampler[] spawnSamplerByFoodType;
    /** Every tile where any food type can grow. New hotspots are centered on one of these, picked evenly. */
    private int[] habitableTiles = new int[0];

    /** Every tile below its baseline, so regrowth doesn't have to look at the whole map. Only the first {@link #depletedTileCount} are in use. */
    private int[] depletedTiles = new int[0];
    private int depletedTileCount;
    private boolean[] isTileDepleted;
    /** The sum of how far each tile is above its baseline, in baselines. Kept up to date as the soil changes. */
    private double totalHotspotSurplus;

    /** How many regions there are across and down. Region indices are {@code regionX * regionCountDown + regionY}. */
    private int regionCountAcross;
    private int regionCountDown;
    /** How many plants each region can hold. Only changes when the terrain does. */
    private double[] foodCapacityByRegion = new double[0];
    /** How many plants each region holds right now. */
    private int[] foodCountByRegion = new int[0];
    /** {@link #foodCapacityByRegion} added up. */
    private double totalFoodCapacity;

    /**
     * @param tileSizeInWorldUnits  How wide a terrain tile is in world units ({@code Environment.TERRAIN_RESOLUTION_RATIO})
     * @param fullTileHabitatWeight How much habitat weight, added up over every food type, a tile needs to count as fully
     *                              able to grow food ({@code Environment.FULL_FOOD_TILE_HABITAT_WEIGHT})
     * @param tilesPerPlantAtMost   A region can hold one plant for every this many tiles of it that can fully grow food
     * @param habitatByFoodType     Where each food type grows, indexed by the food type's ordinal
     */
    public FertilityMap(double tileSizeInWorldUnits, double fullTileHabitatWeight, double tilesPerPlantAtMost,
                        @NotNull FoodHabitat... habitatByFoodType) {
        if (habitatByFoodType.length == 0) throw new IllegalArgumentException("A fertility map needs at least one food type.");
        this.tileSizeInWorldUnits = tileSizeInWorldUnits;
        this.fullTileHabitatWeight = fullTileHabitatWeight;
        this.tilesPerPlantAtMost = tilesPerPlantAtMost;
        this.habitatByFoodType = habitatByFoodType.clone();
    }


    /*
     * Setting up:
     */

    /**
     * Throws away all soil, crowding and hotspot state and starts fresh for a new world.
     * Any food that already exists has to be added back with {@link #registerExistingFood}.
     *
     * @param seed         Decides the baseline's rich and poor areas. Save it to get the same ground back later.
     * @param terrainTypes The world's terrain types, by ordinal
     */
    public void startNewWorld(long seed, int widthInTiles, int heightInTiles, @NotNull TerrainLookup terrain,
                              @NotNull List<TerrainType> terrainTypes) {
        this.seed = seed;
        this.widthInTiles = widthInTiles;
        this.heightInTiles = heightInTiles;
        this.tileCount = widthInTiles * heightInTiles;

        baselineFertility = new float[tileCount];
        soilFertility = new float[tileCount];
        foodCountInTile = new short[tileCount];
        isTileDepleted = new boolean[tileCount];
        depletedTiles = new int[0];
        depletedTileCount = 0;
        totalHotspotSurplus = 0;

        regionCountAcross = Math.ceilDiv(widthInTiles, REGION_SIZE_IN_TILES);
        regionCountDown = Math.ceilDiv(heightInTiles, REGION_SIZE_IN_TILES);
        foodCountByRegion = new int[regionCountAcross * regionCountDown];

        ValueNoise baselineNoise = new ValueNoise(seed);
        for (int tileX = 0; tileX < widthInTiles; tileX++) {
            for (int tileY = 0; tileY < heightInTiles; tileY++) {
                double noise = baselineNoise.sample(tileX, tileY, BASELINE_FEATURE_SIZE_IN_TILES, BASELINE_NOISE_LAYERS);
                int tileIndex = tileX * heightInTiles + tileY;
                baselineFertility[tileIndex] = (float) (1 + BASELINE_VARIATION * (2 * noise - 1));
                soilFertility[tileIndex] = baselineFertility[tileIndex];
            }
        }

        updateTerrain(terrain, terrainTypes);
        fillHotspotsToTarget();
    }

    /**
     * Recalculates where each food type can grow after the terrain was edited, keeping the soil as it is.
     * Food sitting on tiles where its type can no longer grow is left alone; that's up to the caller.
     *
     * @param terrainTypes The world's terrain types, by ordinal
     */
    public void updateTerrain(@NotNull TerrainLookup terrain, @NotNull List<TerrainType> terrainTypes) {
        int[] distancesToWater = WaterDistanceField.compute(widthInTiles, heightInTiles, terrain);

        terrainOrdinals = new byte[tileCount];
        waterDistanceCodes = new byte[tileCount];
        for (int tileX = 0; tileX < widthInTiles; tileX++) {
            for (int tileY = 0; tileY < heightInTiles; tileY++) {
                int tileIndex = tileX * heightInTiles + tileY;
                terrainOrdinals[tileIndex] = (byte) terrain.terrainAt(tileX, tileY).ordinal();

                int distanceToWater = distancesToWater[tileIndex];
                waterDistanceCodes[tileIndex] = (byte) ((distanceToWater == WaterDistanceField.NO_WATER)
                        ? NO_WATER_CODE : Math.min(distanceToWater, MAX_TRACKED_WATER_DISTANCE));
            }
        }

        buildHabitatWeightTable(terrainTypes);
        findHabitableTiles();
        calculateRegionFoodCapacities();
        rebuildSpawnSamplers();
    }

    private void buildHabitatWeightTable(@NotNull List<TerrainType> terrainTypes) {
        // The game's terrain types can grow while it is played, so they are passed in each time the terrain changes
        habitatWeightTable = new double[habitatByFoodType.length][terrainTypes.size()][WATER_DISTANCE_CODE_COUNT];
        for (int foodTypeIndex = 0; foodTypeIndex < habitatByFoodType.length; foodTypeIndex++) {
            for (int terrainIndex = 0; terrainIndex < terrainTypes.size(); terrainIndex++) {
                for (int waterDistanceCode = 0; waterDistanceCode < WATER_DISTANCE_CODE_COUNT; waterDistanceCode++) {
                    int distanceToWater = (waterDistanceCode == NO_WATER_CODE) ? WaterDistanceField.NO_WATER : waterDistanceCode;
                    habitatWeightTable[foodTypeIndex][terrainIndex][waterDistanceCode] =
                            habitatByFoodType[foodTypeIndex].weightAt(terrainTypes.get(terrainIndex), distanceToWater);
                }
            }
        }
    }

    private void findHabitableTiles() {
        int habitableTileCount = 0;
        for (int tileIndex = 0; tileIndex < tileCount; tileIndex++) {
            if (isHabitable(tileIndex)) habitableTileCount++;
        }

        habitableTiles = new int[habitableTileCount];
        int nextHabitableTile = 0;
        for (int tileIndex = 0; tileIndex < tileCount; tileIndex++) {
            if (isHabitable(tileIndex)) habitableTiles[nextHabitableTile++] = tileIndex;
        }
    }

    /**
     * Works out how many plants each region can hold, from how much of it can grow food.
     * The plants already in each region are kept, so a region that the terrain edit shrank can end up over its limit,
     * and simply grows nothing until enough of them have been eaten.
     */
    private void calculateRegionFoodCapacities() {
        foodCapacityByRegion = new double[regionCountAcross * regionCountDown];
        totalFoodCapacity = 0;
        for (int tileIndex = 0; tileIndex < tileCount; tileIndex++) {
            double tileFoodCapacity = calculateTileGrowingCapacity(tileIndex) / tilesPerPlantAtMost;
            foodCapacityByRegion[regionIndexOfTile(tileIndex)] += tileFoodCapacity;
            totalFoodCapacity += tileFoodCapacity;
        }
    }

    private void rebuildSpawnSamplers() {
        spawnSamplerByFoodType = new WeightedTileSampler[habitatByFoodType.length];
        for (int foodTypeIndex = 0; foodTypeIndex < habitatByFoodType.length; foodTypeIndex++) {
            int foodTypeToWeigh = foodTypeIndex;
            spawnSamplerByFoodType[foodTypeIndex] = new WeightedTileSampler(tileCount);
            spawnSamplerByFoodType[foodTypeIndex].setAllWeights(tileIndex -> calculateSpawnWeight(foodTypeToWeigh, tileIndex));
        }
    }


    /*
     * Choosing what grows and where:
     */

    /**
     * Picks a food type in proportion to how much room each type has to grow right now,
     * so a mostly-desert world mostly grows desert food.
     *
     * @return The food type's ordinal, or -1 if nothing can grow anywhere
     */
    public int pickFoodTypeToGrow() {
        double totalWeight = 0;
        for (WeightedTileSampler sampler : spawnSamplerByFoodType) {
            totalWeight += sampler.getTotalWeight();
        }
        if (totalWeight <= 0) return -1;

        double remainingTarget = ThreadLocalRandom.current().nextDouble() * totalWeight;
        for (int foodTypeIndex = 0; foodTypeIndex < spawnSamplerByFoodType.length; foodTypeIndex++) {
            remainingTarget -= spawnSamplerByFoodType[foodTypeIndex].getTotalWeight();
            if (remainingTarget < 0) return foodTypeIndex;
        }
        return spawnSamplerByFoodType.length - 1;   // Only reached through rounding
    }

    /**
     * @return A random spot for food of this type to grow, or {@code null} if it can't grow anywhere right now
     */
    public @Nullable Vector pickGrowthPosition(int foodTypeIndex) {
        int tileIndex = spawnSamplerByFoodType[foodTypeIndex].pickRandomTile();
        if (tileIndex < 0) return null;

        int tileX = tileIndex / heightInTiles;
        int tileY = tileIndex % heightInTiles;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return new Vector((tileX + random.nextDouble()) * tileSizeInWorldUnits,
                (tileY + random.nextDouble()) * tileSizeInWorldUnits);
    }

    /**
     * @return How much room for more plants the region around {@code position} has left, from 1 (empty) to 0 (full, or
     *         nothing can grow there). A new plant that would grow there should only take with this chance, which is
     *         what makes each region fill up on its own and stop once it is full.
     */
    public double getRoomLeftAt(@NotNull Vector position) {
        int regionIndex = regionIndexOfTile(tileIndexAt(position));
        double regionFoodCapacity = foodCapacityByRegion[regionIndex];
        if (regionFoodCapacity <= 0) return 0;
        return Math.clamp(1.0 - foodCountByRegion[regionIndex] / regionFoodCapacity, 0.0, 1.0);
    }

    /**
     * @return How many plants the whole world can hold, which is every region's limit added up
     */
    public double getTotalFoodCapacity() {
        return totalFoodCapacity;
    }


    /**
     * @param fullTileHabitatWeight How much habitat weight, added up over every food type, a tile needs to count as
     *                              fully able to grow food. Tiles with more still count as full.
     * @return How much of the world can grow food, from 0 (nothing grows anywhere) to 1 (every tile is full).
     *         A desert tile that only grows cactus counts for less than a grass tile that grows carrots and raspberries.
     */
    public double calculateGrowingCapacityShare(double fullTileHabitatWeight) {
        if (tileCount == 0) return 0;

        double totalCapacity = 0;
        for (int tileIndex = 0; tileIndex < tileCount; tileIndex++) {
            totalCapacity += calculateTileGrowingCapacity(tileIndex, fullTileHabitatWeight);
        }
        return totalCapacity / tileCount;
    }


    /*
     * Keeping track of food:
     */

    /**
     * Call for every piece of food that exists, including new plants, the starting food and food loaded from a save.
     * Counts it toward crowding and its region's limit. Does not use up any fertility; see {@link #useUpFertilityFor}.
     */
    public void registerExistingFood(@NotNull Vector position) {
        int tileIndex = tileIndexAt(position);
        foodCountInTile[tileIndex]++;
        foodCountByRegion[regionIndexOfTile(tileIndex)]++;
        refreshSpawnWeights(tileIndex);
    }

    /**
     * Call when a new plant grows (not for the starting food or food loaded from a save). Uses up some of its tile's fertility.
     * The plant itself is counted by {@link #registerExistingFood}, like all food.
     */
    public void useUpFertilityFor(@NotNull Vector position, double plantMaxSize) {
        int tileIndex = tileIndexAt(position);
        double fertilityCost = plantMaxSize * FERTILITY_COST_PER_PLANT_SIZE;
        setSoilFertility(tileIndex, Math.max(0, soilFertility[tileIndex] - fertilityCost));
        refreshSpawnWeights(tileIndex);
    }

    /**
     * Call when a plant is gone for good, so its tile and its region have room to grow another.
     */
    public void onFoodRemoved(@NotNull Vector position) {
        int tileIndex = tileIndexAt(position);
        if (foodCountInTile[tileIndex] > 0) foodCountInTile[tileIndex]--;
        int regionIndex = regionIndexOfTile(tileIndex);
        if (foodCountByRegion[regionIndex] > 0) foodCountByRegion[regionIndex]--;
        refreshSpawnWeights(tileIndex);
    }


    /*
     * Changing over time:
     */

    /**
     * Regrows used-up soil and adds a new hotspot if there aren't enough. Call once per simulation step;
     * it only does work every {@link #TICKS_BETWEEN_UPDATES} ticks.
     */
    public void update(int currentTick) {
        if (currentTick % TICKS_BETWEEN_UPDATES != 0) return;
        regrowDepletedTiles();
        if (totalHotspotSurplus < getTargetHotspotSurplus()) {
            addRandomHotspot();
        }
    }

    private void regrowDepletedTiles() {
        // Backwards, so a tile that is fully regrown can be swapped out of the list without skipping any
        for (int listIndex = depletedTileCount - 1; listIndex >= 0; listIndex--) {
            int tileIndex = depletedTiles[listIndex];
            float baseline = baselineFertility[tileIndex];
            if (soilFertility[tileIndex] < baseline) {
                double regrownFertility = soilFertility[tileIndex] + REGROWTH_SHARE_OF_BASELINE_PER_UPDATE * baseline;
                setSoilFertility(tileIndex, Math.min(baseline, regrownFertility));
                refreshSpawnWeights(tileIndex);
            }

            // A hotspot can also have landed on it, which counts as regrown too
            if (soilFertility[tileIndex] >= baseline) {
                isTileDepleted[tileIndex] = false;
                depletedTiles[listIndex] = depletedTiles[--depletedTileCount];
            }
        }
    }

    private double getTargetHotspotSurplus() {
        return TARGET_HOTSPOT_SURPLUS_PER_HABITABLE_TILE * habitableTiles.length;
    }

    private void fillHotspotsToTarget() {
        int uselessHotspotsInARow = 0;
        while (totalHotspotSurplus < getTargetHotspotSurplus() && uselessHotspotsInARow < MAX_USELESS_HOTSPOTS_IN_A_ROW) {
            double surplusAdded = addRandomHotspot();
            if (surplusAdded == NO_HABITABLE_TILES) return;
            uselessHotspotsInARow = (surplusAdded < MIN_MEANINGFUL_HOTSPOT_SURPLUS) ? uselessHotspotsInARow + 1 : 0;
        }
    }

    /**
     * Raises the soil in a round patch with a soft edge, centered on a random tile where food can grow.
     *
     * @return How much surplus fertility it added, or {@link #NO_HABITABLE_TILES} if there is nowhere any food can grow
     */
    private double addRandomHotspot() {
        if (habitableTiles.length == 0) return NO_HABITABLE_TILES;

        ThreadLocalRandom random = ThreadLocalRandom.current();
        int centerTile = habitableTiles[random.nextInt(habitableTiles.length)];
        double radius = random.nextDouble(MIN_HOTSPOT_RADIUS_IN_TILES, MAX_HOTSPOT_RADIUS_IN_TILES);
        double peakBonus = random.nextDouble(MIN_HOTSPOT_PEAK_BONUS, MAX_HOTSPOT_PEAK_BONUS);
        int centerX = centerTile / heightInTiles;
        int centerY = centerTile % heightInTiles;
        int reach = (int) Math.ceil(radius * HOTSPOT_REACH_IN_RADII);

        double surplusBefore = totalHotspotSurplus;
        for (int tileX = Math.max(0, centerX - reach); tileX <= Math.min(widthInTiles - 1, centerX + reach); tileX++) {
            for (int tileY = Math.max(0, centerY - reach); tileY <= Math.min(heightInTiles - 1, centerY + reach); tileY++) {
                int tileIndex = tileX * heightInTiles + tileY;
                // No point spending the hotspot on tiles where nothing grows, like open water for a land-only world
                if (!isHabitable(tileIndex)) continue;

                double distanceSquared = (tileX - centerX) * (tileX - centerX) + (tileY - centerY) * (tileY - centerY);
                double bonusInBaselines = peakBonus * Math.exp(-distanceSquared / (2 * radius * radius));
                float baseline = baselineFertility[tileIndex];
                double raisedFertility = Math.min(soilFertility[tileIndex] + bonusInBaselines * baseline,
                        MAX_FERTILITY_IN_BASELINES * baseline);
                if (raisedFertility > soilFertility[tileIndex]) {
                    setSoilFertility(tileIndex, raisedFertility);
                    refreshSpawnWeights(tileIndex);
                }
            }
        }
        return totalHotspotSurplus - surplusBefore;
    }


    /*
     * Internals:
     */

    /**
     * The only place soil fertility changes, so the hotspot total and the depleted list always stay in step with it.
     * Callers must call {@link #refreshSpawnWeights} afterwards.
     */
    private void setSoilFertility(int tileIndex, double newFertility) {
        float baseline = baselineFertility[tileIndex];
        float storedFertility = (float) newFertility;   // Counted as stored, so the running total can't drift from the real soil
        totalHotspotSurplus += surplusAboveBaseline(storedFertility, baseline) - surplusAboveBaseline(soilFertility[tileIndex], baseline);
        soilFertility[tileIndex] = storedFertility;

        if (storedFertility < baseline && !isTileDepleted[tileIndex]) {
            isTileDepleted[tileIndex] = true;
            if (depletedTileCount == depletedTiles.length) {
                depletedTiles = Arrays.copyOf(depletedTiles, Math.max(64, depletedTiles.length * 2));
            }
            depletedTiles[depletedTileCount++] = tileIndex;
        }
    }

    /** @return How many baselines above its baseline a tile is, or 0 if it isn't above it */
    private static double surplusAboveBaseline(double fertility, double baseline) {
        return Math.max(0, fertility - baseline) / baseline;
    }

    private void refreshSpawnWeights(int tileIndex) {
        for (int foodTypeIndex = 0; foodTypeIndex < spawnSamplerByFoodType.length; foodTypeIndex++) {
            spawnSamplerByFoodType[foodTypeIndex].setWeight(tileIndex, calculateSpawnWeight(foodTypeIndex, tileIndex));
        }
    }

    private double calculateSpawnWeight(int foodTypeIndex, int tileIndex) {
        double habitatWeight = getHabitatWeight(foodTypeIndex, tileIndex);
        if (habitatWeight == 0) return 0;

        double crowding = 1.0 / (1.0 + foodCountInTile[tileIndex] / TILE_FOOD_CAPACITY);
        return habitatWeight * raiseToSpawnExponent(soilFertility[tileIndex]) * crowding;
    }

    private double getHabitatWeight(int foodTypeIndex, int tileIndex) {
        return habitatWeightTable[foodTypeIndex][terrainOrdinals[tileIndex]][waterDistanceCodes[tileIndex] & 0xFF];
    }

    /**
     * @return How able the tile is to grow food, from 0 (nothing grows) to 1 (it has at least {@link #fullTileHabitatWeight})
     */
    private double calculateTileGrowingCapacity(int tileIndex) {
        return calculateTileGrowingCapacity(tileIndex, fullTileHabitatWeight);
    }

    private double calculateTileGrowingCapacity(int tileIndex, double fullTileHabitatWeight) {
        double tileHabitatWeight = 0;
        for (int foodTypeIndex = 0; foodTypeIndex < habitatByFoodType.length; foodTypeIndex++) {
            tileHabitatWeight += getHabitatWeight(foodTypeIndex, tileIndex);
        }
        return Math.min(1.0, tileHabitatWeight / fullTileHabitatWeight);
    }

    private boolean isHabitable(int tileIndex) {
        for (int foodTypeIndex = 0; foodTypeIndex < habitatByFoodType.length; foodTypeIndex++) {
            if (getHabitatWeight(foodTypeIndex, tileIndex) > 0) return true;
        }
        return false;
    }

    private static double raiseToSpawnExponent(double fertility) {
        double raised = 1;
        for (int multiplication = 0; multiplication < FERTILITY_SPAWN_EXPONENT; multiplication++) {
            raised *= fertility;
        }
        return raised;
    }

    private int tileIndexAt(@NotNull Vector position) {
        int tileX = Math.clamp((int) (position.x() / tileSizeInWorldUnits), 0, widthInTiles - 1);
        int tileY = Math.clamp((int) (position.y() / tileSizeInWorldUnits), 0, heightInTiles - 1);
        return tileX * heightInTiles + tileY;
    }

    private int regionIndexOfTile(int tileIndex) {
        int regionX = (tileIndex / heightInTiles) / REGION_SIZE_IN_TILES;
        int regionY = (tileIndex % heightInTiles) / REGION_SIZE_IN_TILES;
        return regionX * regionCountDown + regionY;
    }


    /*
     * Saving, loading and looking:
     */

    public long getSeed() {
        return seed;
    }

    /**
     * @return A copy of every tile's current soil fertility, for saving
     */
    public float @NotNull [] captureSoilFertility() {
        return soilFertility.clone();
    }

    /**
     * Puts the soil back the way it was saved. Call right after {@link #startNewWorld} with the saved seed,
     * then register the saved food with {@link #registerExistingFood}.
     */
    public void restoreSoilFertility(float @NotNull [] savedSoilFertility) {
        if (savedSoilFertility.length != tileCount) {
            throw new IllegalArgumentException("Saved soil has " + savedSoilFertility.length + " tiles, but this world has " + tileCount + ".");
        }
        for (int tileIndex = 0; tileIndex < tileCount; tileIndex++) {
            setSoilFertility(tileIndex, savedSoilFertility[tileIndex]);
        }
        rebuildSpawnSamplers();
    }

    /**
     * @return The tile's soil compared to its normal level: below 1 is used up, above 1 is a hotspot.
     *         Meant for a debug overlay.
     */
    public double getRelativeFertility(int tileX, int tileY) {
        int tileIndex = tileX * heightInTiles + tileY;
        return soilFertility[tileIndex] / baselineFertility[tileIndex];
    }

    public int getWidthInTiles() {
        return widthInTiles;
    }

    public int getHeightInTiles() {
        return heightInTiles;
    }

    /**
     * @return How much room every food type has to grow right now, added up. Goes down as the soil is used up and as
     *         tiles fill with plants, and back up as the soil regrows and new hotspots appear.
     */
    public double getTotalSpawnWeight() {
        double totalWeight = 0;
        for (WeightedTileSampler sampler : spawnSamplerByFoodType) {
            totalWeight += sampler.getTotalWeight();
        }
        return totalWeight;
    }
}