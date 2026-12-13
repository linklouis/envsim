package edu.msoe.envsim.utilities.other;

import org.jetbrains.annotations.NotNull;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Source: Google Gemini & Claude
 */
public class NeuralNetwork implements Serializable {
    private static final int HIDDEN_NEURON_COUNT = 16;

    /** The hidden layer's biases, in neuron order. Null unless the network is inputs -> 16 -> outputs. */
    private final float[] hiddenBiases;
    /** The hidden layer's weights, input-major: {@code hiddenWeightsByInput[inputIndex * 16 + neuronIndex]}. Null like hiddenBiases. */
    private final float[] hiddenWeightsByInput;
    private final int numInputs;
    private final int[] layerSizes; // e.g., [numInputs, hiddenSize1, hiddenSize2, outputSize]
    private final float[] weights;  // All biases and weights stored contiguously

    // Pre-allocated activation buffers to eliminate object allocations during inference
    private final float[][] layerBuffers;

    public NeuralNetwork(int @NotNull [] layerSizes) {
        // Calculate total weight/bias count and allocate once
        int totalWeights = 0;
        for (int i = 1; i < layerSizes.length; i++) {
            int prevSize = layerSizes[i - 1];
            int currSize = layerSizes[i];
            totalWeights += currSize * (prevSize + 1); // +1 for bias
        }
        float[] weights = new float[totalWeights];

        for (int i = 0; i < weights.length; i++) {
            weights[i] = (float) (ThreadLocalRandom.current().nextDouble() * 2 - 1);
        }

        this(layerSizes, weights);
    }

    public NeuralNetwork(int @NotNull [] layerSizes, float[] weights) {
        this.layerSizes = layerSizes;
        this.numInputs = layerSizes[0];
        this.weights = weights;

        // Allocate activation buffers for intermediate and output layers
        this.layerBuffers = new float[layerSizes.length][];
        for (int i = 0; i < layerSizes.length; i++) {
            layerBuffers[i] = new float[layerSizes[i]];
        }

        if (layerSizes.length == 3 && layerSizes[1] == HIDDEN_NEURON_COUNT) {
            hiddenBiases = new float[HIDDEN_NEURON_COUNT];
            hiddenWeightsByInput = new float[numInputs * HIDDEN_NEURON_COUNT];
            int weightIndex = 0;
            for (int neuronIndex = 0; neuronIndex < HIDDEN_NEURON_COUNT; neuronIndex++) {
                hiddenBiases[neuronIndex] = weights[weightIndex++];
                for (int inputIndex = 0; inputIndex < numInputs; inputIndex++) {
                    hiddenWeightsByInput[inputIndex * HIDDEN_NEURON_COUNT + neuronIndex] = weights[weightIndex++];
                }
            }
        } else {
            hiddenBiases = null;
            hiddenWeightsByInput = null;
        }
    }

    public float[] predict(float @NotNull [] inputs) {
        // Copy inputs into the first buffer
        System.arraycopy(inputs, 0, layerBuffers[0], 0, numInputs);

        int weightIndex = 0;

        // Feedforward pass with zero object allocations
        for (int l = 1; l < layerSizes.length; l++) {
            int prevSize = layerSizes[l - 1];
            int currSize = layerSizes[l];
            float[] prevLayer = layerBuffers[l - 1];
            float[] currLayer = layerBuffers[l];

            // Check if this is the final output layer
            boolean isOutputLayer = (l == layerSizes.length - 1);

            for (int j = 0; j < currSize; j++) {
                // Load bias
                float sum = weights[weightIndex++];

                // Compute weighted sum
                for (int k = 0; k < prevSize; k++) {
                    sum += prevLayer[k] * weights[weightIndex++];
                }

                // Apply Activation Function
                if (isOutputLayer) {
                    // Sigmoid for the final output layer
                    currLayer[j] = (float) (1.0 / (1.0 + Math.exp(-sum)));
                } else {
                    // ReLU for all hidden layers
                    currLayer[j] = Math.max(sum, 0.0f);
                }
            }
        }

        return layerBuffers[layerSizes.length - 1];
    }

    public float[] predictFast(float @NotNull [] in) {
        float[] w = weights;
        float[] h = layerBuffers[1];   // size 16 hidden layer
        float[] out = layerBuffers[2]; // size 4 output layer

        // --- Hidden Layer (16 neurons, numInputs inputs + bias) ---
        System.arraycopy(hiddenBiases, 0, h, 0, HIDDEN_NEURON_COUNT);
        for (int inputIndex = 0; inputIndex < numInputs; inputIndex++) {
            float inputValue = in[inputIndex];
            if (inputValue == 0f) continue; // Most rays see nothing, so most inputs are 0
            int firstWeightIndex = inputIndex * HIDDEN_NEURON_COUNT;
            for (int neuronIndex = 0; neuronIndex < HIDDEN_NEURON_COUNT; neuronIndex++) {
                h[neuronIndex] += inputValue * hiddenWeightsByInput[firstWeightIndex + neuronIndex];
            }
        }
        for (int neuronIndex = 0; neuronIndex < HIDDEN_NEURON_COUNT; neuronIndex++) {
            h[neuronIndex] = Math.max(h[neuronIndex], 0f); // ReLU activation
        }

        // --- Output Layer (4 neurons, 16 hidden inputs + bias = 17 weights each) ---
        int wIdx = HIDDEN_NEURON_COUNT * (numInputs + 1);
        for (int j = 0; j < 4; j++) {
            float sum = w[wIdx++]; // Bias
            for (int k = 0; k < 16; k++) {
                sum += w[wIdx++] * h[k];
            }
            out[j] = fastSigmoid(sum);
        }

        return out;
    }

    /**
     * Optimized forward pass for the 69 -> 16 -> 4 agent brain.
     * Uses clean loops that the JVM JIT compiler can easily auto-vectorize (SIMD)
     * and fully inline, avoiding instruction cache thrashing.
     */
    public float[] predict69x16x4(float @NotNull [] in) {
        float[] w = weights;
        float[] h = layerBuffers[1];   // size 16 hidden layer
        float[] out = layerBuffers[2]; // size 4 output layer

        int wIdx = 0;

        // --- Hidden Layer (16 neurons, 69 inputs + bias = 70 weights each) ---
        for (int j = 0; j < 16; j++) {
            float sum = w[wIdx++]; // Bias
            for (int k = 0; k < 69; k++) {
                sum += w[wIdx++] * in[k];
            }
            h[j] = Math.max(sum, 0f); // ReLU activation
        }

        // --- Output Layer (4 neurons, 16 hidden inputs + bias = 17 weights each) ---
        for (int j = 0; j < 4; j++) {
            float sum = w[wIdx++]; // Bias
            for (int k = 0; k < 16; k++) {
                sum += w[wIdx++] * h[k];
            }
            out[j] = fastSigmoid(sum);
        }

        return out;
    }

    /**
     * Optimized forward pass for the 81 -> 16 -> 4 agent brain.
     * Uses clean loops that the JVM JIT compiler can easily auto-vectorize (SIMD)
     * and fully inline, avoiding instruction cache thrashing.
     */
    public float[] predict81x16x4(float @NotNull [] in) {
        float[] w = weights;
        float[] h = layerBuffers[1];   // size 16 hidden layer
        float[] out = layerBuffers[2]; // size 4 output layer

        int wIdx = 0;

        // --- Hidden Layer (16 neurons, 81 inputs + bias = 82 weights each) ---
        for (int j = 0; j < 16; j++) {
            float sum = w[wIdx++]; // Bias
            for (int k = 0; k < 81; k++) {
                sum += w[wIdx++] * in[k];
            }
            h[j] = Math.max(sum, 0f); // ReLU activation
        }

        // --- Output Layer (4 neurons, 16 hidden inputs + bias = 17 weights each) ---
        for (int j = 0; j < 4; j++) {
            float sum = w[wIdx++]; // Bias
            for (int k = 0; k < 16; k++) {
                sum += w[wIdx++] * h[k];
            }
            out[j] = fastSigmoid(sum);
        }

        return out;
    }

    public static float fastSigmoid(double x) {
        return (float) (0.5f + (x / (2.0f * (1.0f + Math.abs(x)))));
    }

    public NeuralNetwork child(double mutationChance, double mutationSize) {
        float[] childWeights = new float[weights.length];

        for (int i = 0; i < weights.length; i++) {
            float val = weights[i];
            if (ThreadLocalRandom.current().nextDouble() < mutationChance) {
                val += (float) ((ThreadLocalRandom.current().nextDouble() * 2 - 1) * mutationSize);
            }
            childWeights[i] = val;
        }

        return new NeuralNetwork(layerSizes, childWeights);
    }

    public void save(@NotNull java.io.DataOutputStream out) throws java.io.IOException {
        out.writeInt(layerSizes.length);
        for (int size : layerSizes) {
            out.writeInt(size);
        }
        out.writeInt(weights.length);
        for (float weight : weights) {
            out.writeFloat(weight);
        }
    }

    public static @NotNull NeuralNetwork load(@NotNull java.io.DataInputStream in) throws java.io.IOException {
        int length = in.readInt();
        int[] layerSizes = new int[length];
        for (int i = 0; i < length; i++) {
            layerSizes[i] = in.readInt();
        }
        int weightsLength = in.readInt();
        float[] weights = new float[weightsLength];
        for (int i = 0; i < weightsLength; i++) {
            weights[i] = in.readFloat();
        }
        return new NeuralNetwork(layerSizes, weights);
    }

    /**
     * @return A network with the same weights, but its own working memory, so the two can make decisions at the same time
     */
    public @NotNull NeuralNetwork copy() {
        return new NeuralNetwork(layerSizes, weights.clone());
    }


    /*
     * Getters and Setters:
     */

    public int getNumInputs() {
        return numInputs;
    }

    public int[] getLayerSizes() {
        return layerSizes;
    }

    /**
     * @return A copy of every weight and bias, in the order the network stores them. Unlike {@link #getWeights()}, nothing is boxed.
     */
    public float @NotNull [] copyWeights() {
        return weights.clone();
    }

    public List<Float> getWeights() {
        List<Float> list = new ArrayList<>(weights.length);

        for (float weight : weights) {
            list.add(weight);
        }

        return list;
    }
}