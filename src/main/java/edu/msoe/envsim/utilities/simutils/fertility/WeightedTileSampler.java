package edu.msoe.envsim.utilities.simutils.fertility;

import org.jetbrains.annotations.NotNull;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntToDoubleFunction;

/**
 * Picks random tiles where each tile's chance of being picked is proportional to its weight,
 * while letting individual weights change cheaply.
 * <p>
 * Backed by a Fenwick tree (binary indexed tree), so changing one weight and picking a tile both take
 * O(log tiles) time instead of the O(tiles) a plain running total would need after every change.
 * </p>
 * <p>
 * Weights are stored as floats to save memory, since there is one per tile. The tree's sums stay doubles,
 * because adding millions of floats together would lose too much precision.
 * </p>
 * <p>
 * Not thread safe. Use it from the simulation thread only, outside the parallel parts of a step.
 * </p>
 */
public final class WeightedTileSampler {
    /**
     * Adding and subtracting doubles over and over lets the tree's sums drift away from the real weights,
     * so it is rebuilt from scratch after this many changes.
     */
    private static final int CHANGES_BETWEEN_REBUILDS = 200_000;
    /**
     * Totals smaller than this are treated as 0. Without it, rounding leftovers can make a sampler whose
     * weights are all 0 look like it still has something to pick.
     */
    private static final double SMALLEST_MEANINGFUL_TOTAL = 1e-9;

    private final float[] weights;
    /** 1-based, so {@code tree[i]} holds the sum of the weights from {@code i - (i & -i)} up to {@code i - 1}. */
    private final double[] tree;
    /** The largest power of two that is at most the number of tiles, where the search for a pick starts. */
    private final int largestStep;
    private int changesSinceRebuild = 0;

    public WeightedTileSampler(int tileCount) {
        if (tileCount <= 0) throw new IllegalArgumentException("A sampler needs at least one tile: " + tileCount);
        this.weights = new float[tileCount];
        this.tree = new double[tileCount + 1];
        this.largestStep = Integer.highestOneBit(tileCount);
    }

    public int getTileCount() {
        return weights.length;
    }

    public double getWeight(int tileIndex) {
        return weights[tileIndex];
    }

    public void setWeight(int tileIndex, double weight) {
        if (!(weight >= 0)) throw new IllegalArgumentException("Weights can't be negative or NaN: " + weight);

        // The tree has to be changed by exactly what was stored, so it is the stored (rounded) weight that is compared
        float storedWeight = (float) weight;
        double change = (double) storedWeight - weights[tileIndex];
        if (change == 0) return;
        weights[tileIndex] = storedWeight;
        for (int treeIndex = tileIndex + 1; treeIndex <= weights.length; treeIndex += treeIndex & -treeIndex) {
            tree[treeIndex] += change;
        }

        if (++changesSinceRebuild >= CHANGES_BETWEEN_REBUILDS) {
            rebuild();
        }
    }

    /**
     * Replaces every weight at once, which is faster than setting them one at a time.
     */
    public void setAllWeights(double @NotNull [] newWeights) {
        if (newWeights.length != weights.length) {
            throw new IllegalArgumentException("Expected " + weights.length + " weights, got " + newWeights.length + ".");
        }
        setAllWeights(tileIndex -> newWeights[tileIndex]);
    }

    /**
     * Replaces every weight at once, asking {@code weightOfTile} for each, so no array of all the weights is needed.
     */
    public void setAllWeights(@NotNull IntToDoubleFunction weightOfTile) {
        for (int tileIndex = 0; tileIndex < weights.length; tileIndex++) {
            double weight = weightOfTile.applyAsDouble(tileIndex);
            if (!(weight >= 0)) throw new IllegalArgumentException("Weights can't be negative or NaN: " + weight);
            weights[tileIndex] = (float) weight;
        }
        rebuild();
    }

    /**
     * Builds the tree from the stored weights in O(tiles) time, which also clears any floating point drift.
     */
    public void rebuild() {
        for (int treeIndex = 1; treeIndex <= weights.length; treeIndex++) {
            tree[treeIndex] = weights[treeIndex - 1];
        }
        for (int treeIndex = 1; treeIndex <= weights.length; treeIndex++) {
            int parentIndex = treeIndex + (treeIndex & -treeIndex);
            if (parentIndex <= weights.length) {
                tree[parentIndex] += tree[treeIndex];
            }
        }
        changesSinceRebuild = 0;
    }

    public double getTotalWeight() {
        double total = 0;
        for (int treeIndex = weights.length; treeIndex > 0; treeIndex -= treeIndex & -treeIndex) {
            total += tree[treeIndex];
        }
        return total < SMALLEST_MEANINGFUL_TOTAL ? 0 : total;
    }

    /**
     * @return A random tile index, picked in proportion to the weights, or -1 if every weight is 0
     */
    public int pickRandomTile() {
        double totalWeight = getTotalWeight();
        if (totalWeight <= 0) return -1;

        double remainingTarget = ThreadLocalRandom.current().nextDouble() * totalWeight;

        // Walks down the tree, skipping every whole block of tiles whose total weight fits under the target.
        // Afterwards, tilesSkipped is the number of tiles before the one the target lands in.
        int tilesSkipped = 0;
        for (int step = largestStep; step > 0; step >>= 1) {
            int candidate = tilesSkipped + step;
            if (candidate <= weights.length && tree[candidate] <= remainingTarget) {
                tilesSkipped = candidate;
                remainingTarget -= tree[candidate];
            }
        }

        int pickedTile = Math.min(tilesSkipped, weights.length - 1);
        if (weights[pickedTile] > 0) return pickedTile;
        // Only floating point drift can land on a tile with no weight. Take the nearest tile that has some.
        return findNearestWeightedTile(pickedTile);
    }

    private int findNearestWeightedTile(int startTile) {
        for (int distance = 1; distance < weights.length; distance++) {
            if (startTile - distance >= 0 && weights[startTile - distance] > 0) return startTile - distance;
            if (startTile + distance < weights.length && weights[startTile + distance] > 0) return startTile + distance;
        }
        return -1;
    }
}