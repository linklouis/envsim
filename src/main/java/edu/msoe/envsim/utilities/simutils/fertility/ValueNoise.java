package edu.msoe.envsim.utilities.simutils.fertility;

/**
 * Smooth random noise that is the same every time for the same seed, so a saved game only has to keep the seed.
 * Used to give the ground naturally richer and poorer areas.
 * <p>
 * Random values are placed on a grid of whole-number points and smoothly blended between them.
 * Several layers of finer and fainter noise are added together so the result isn't too blobby.
 * </p>
 */
public final class ValueNoise {
    private static final double FINER_LAYER_STRENGTH = 0.5;

    private final long seed;

    public ValueNoise(long seed) {
        this.seed = seed;
    }

    /**
     * @param featureSize About how far apart the high and low spots of the main layer are, in the same units as x and y
     * @param layerCount  How many layers of noise to add together. Each is half the size and half the strength of the last.
     * @return A value between 0 and 1
     */
    public double sample(double x, double y, double featureSize, int layerCount) {
        double total = 0;
        double totalStrength = 0;
        double layerStrength = 1;
        double layerFrequency = 1.0 / featureSize;

        for (int layer = 0; layer < layerCount; layer++) {
            total += layerStrength * sampleLayer(x * layerFrequency, y * layerFrequency, layer);
            totalStrength += layerStrength;
            layerStrength *= FINER_LAYER_STRENGTH;
            layerFrequency *= 2;
        }
        return total / totalStrength;
    }

    private double sampleLayer(double x, double y, int layer) {
        int leftX = (int) Math.floor(x);
        int topY = (int) Math.floor(y);
        double blendX = smoothStep(x - leftX);
        double blendY = smoothStep(y - topY);

        double topEdge = lerp(gridValue(leftX, topY, layer), gridValue(leftX + 1, topY, layer), blendX);
        double bottomEdge = lerp(gridValue(leftX, topY + 1, layer), gridValue(leftX + 1, topY + 1, layer), blendX);
        return lerp(topEdge, bottomEdge, blendY);
    }

    /**
     * A random value between 0 and 1 for one grid point, made by scrambling its coordinates with the seed.
     * The scrambling is the SplitMix64 finalizer.
     */
    private double gridValue(int gridX, int gridY, int layer) {
        long hash = seed;
        hash ^= gridX * 0x9E3779B97F4A7C15L;
        hash ^= gridY * 0xC2B2AE3D27D4EB4FL;
        hash ^= layer * 0x165667B19E3779F9L;
        hash = (hash ^ (hash >>> 30)) * 0xBF58476D1CE4E5B9L;
        hash = (hash ^ (hash >>> 27)) * 0x94D049BB133111EBL;
        hash ^= hash >>> 31;
        return (hash >>> 11) * 0x1.0p-53;
    }

    private static double smoothStep(double amount) {
        return amount * amount * (3 - 2 * amount);
    }

    private static double lerp(double from, double to, double amount) {
        return from + (to - from) * amount;
    }
}