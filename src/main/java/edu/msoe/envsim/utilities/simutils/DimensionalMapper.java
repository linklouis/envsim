package edu.msoe.envsim.utilities.simutils;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Random;

public abstract class DimensionalMapper {
    private final static long SEED = 42L;
    /** One row for each number going in, holding what it adds to each number coming out, so the inner loop of a projection reads one row straight through. */
    private static volatile float[][] projectionMatrix;

    /**
     * Projects a high-dimensional vector into a lower-dimensional representation.
     */
    protected static float @NotNull [] getProjection(float @NotNull [] vector, int numOutputs, float maxRadius) {
        return getProjection(vector, getOrCreateMatrix(vector.length, numOutputs), maxRadius);
    }

    private static float @NotNull [] @NotNull [] getOrCreateMatrix(int numInputs, int numOutputs) {
        // Local reference read avoids volatile read overhead and partial-initialization races
        float[][] localMatrix = projectionMatrix;

        // Safe check: Only check row dimensions if the matrix itself isn't null
        if (localMatrix == null || localMatrix.length != numInputs || localMatrix[0].length != numOutputs) {
            synchronized (DimensionalMapper.class) {
                localMatrix = projectionMatrix;
                if (localMatrix == null || localMatrix.length != numInputs || localMatrix[0].length != numOutputs) {
                    localMatrix = createMatrix(numInputs, numOutputs);
                    projectionMatrix = localMatrix; // Atomically publish fully formed matrix
                }
            }
        }
        return localMatrix;   // The one this call checked, even if another thread has since swapped in a different size
    }

    private static float @NotNull [] @NotNull [] createMatrix(int numInputs, int numOutputs) {
        // Construct completely locally first before publishing to the volatile field
        float[][] tempMatrix = new float[numInputs][numOutputs];
        Random random = new Random(SEED);
        for (int i = 0; i < numInputs; i++) {
            for (int j = 0; j < numOutputs; j++) {
                tempMatrix[i][j] = (float) (random.nextGaussian() * 0.4);
            }
        }
        return tempMatrix;
    }

    @Contract("_, _, _ -> new")
    private static float @NotNull [] getProjection(float @NotNull [] input, float @NotNull [] @NotNull [] matrix, float maxRadius) {
        int numOutputs = matrix[0].length;
        float[] output = new float[numOutputs];

        for (int i = 0; i < input.length; i++) {
            float squashed = (float) Math.tanh(input[i]);
            float[] outputContributions = matrix[i];
            for (int j = 0; j < numOutputs; j++) {
                output[j] += outputContributions[j] * squashed;
            }
        }

        float sumOfSquares = 0.0f;
        for (float val : output) {
            sumOfSquares += val * val;
        }
        float radius = (float) Math.sqrt(sumOfSquares);

        if (radius > 0.0f) {
            float scale = (float) (Math.tanh(radius / maxRadius) / (radius / maxRadius));
            for (int j = 0; j < output.length; j++) {
                output[j] *= scale;
            }
        }

        return output;
    }
}

