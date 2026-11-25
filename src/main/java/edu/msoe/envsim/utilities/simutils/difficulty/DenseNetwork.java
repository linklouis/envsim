package edu.msoe.envsim.utilities.simutils.difficulty;

import org.jetbrains.annotations.NotNull;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * A small fully connected network with {@code tanh} hidden layers and a linear output layer, which can also learn.
 * <p>
 * To learn from one example: call {@link #forward}, then {@link #backward} with how the loss changes with each output.
 * That adds to the gradients, so call it for every example of a batch, and then hand the gradients to an
 * {@link AdamOptimizer}. Doubles are used throughout, since the network is tiny and runs a few times per thousand ticks.
 * </p>
 * Not thread safe.
 */
public final class DenseNetwork {
    private final int[] layerSizes;
    private final int layerCount;
    /** {@code weights[layerIndex][neuronIndex * inputCount + inputIndex]} */
    private final double[][] weights;
    private final double[][] biases;
    private final double[][] weightGradients;
    private final double[][] biasGradients;
    /** Entry 0 is the input, and the last entry is the output. Kept from {@link #forward} for {@link #backward}. */
    private final double[][] layerActivations;

    /**
     * @param layerSizes                The number of neurons in each layer, starting with the inputs and ending with the outputs
     * @param outputLayerInitialScale   How much to shrink the output layer's starting weights. A small value makes the
     *                                  network start out predicting almost nothing, which is what a fresh policy should do.
     */
    public DenseNetwork(int @NotNull [] layerSizes, double outputLayerInitialScale, @NotNull RandomGenerator random) {
        this.layerSizes = layerSizes.clone();
        this.layerCount = layerSizes.length - 1;
        this.weights = new double[layerCount][];
        this.biases = new double[layerCount][];
        this.weightGradients = new double[layerCount][];
        this.biasGradients = new double[layerCount][];
        this.layerActivations = new double[layerSizes.length][];
        layerActivations[0] = new double[layerSizes[0]];

        for (int layerIndex = 0; layerIndex < layerCount; layerIndex++) {
            int inputCount = layerSizes[layerIndex];
            int outputCount = layerSizes[layerIndex + 1];
            weights[layerIndex] = new double[inputCount * outputCount];
            biases[layerIndex] = new double[outputCount];
            weightGradients[layerIndex] = new double[inputCount * outputCount];
            biasGradients[layerIndex] = new double[outputCount];
            layerActivations[layerIndex + 1] = new double[outputCount];

            // Glorot initialization: keeps the size of the signal steady from layer to layer
            double limit = Math.sqrt(6.0 / (inputCount + outputCount));
            double scale = (layerIndex == layerCount - 1) ? outputLayerInitialScale : 1.0;
            for (int weightIndex = 0; weightIndex < weights[layerIndex].length; weightIndex++) {
                weights[layerIndex][weightIndex] = (random.nextDouble() * 2.0 - 1.0) * limit * scale;
            }
        }
    }

    public int getInputSize() {
        return layerSizes[0];
    }

    public int getOutputSize() {
        return layerSizes[layerCount];
    }

    /**
     * Runs the network. Remembers what happened inside, so {@link #backward} can follow it.
     *
     * @return A new array with the outputs
     */
    public double @NotNull [] forward(double @NotNull [] input) {
        System.arraycopy(input, 0, layerActivations[0], 0, layerSizes[0]);

        for (int layerIndex = 0; layerIndex < layerCount; layerIndex++) {
            double[] previousActivations = layerActivations[layerIndex];
            double[] activations = layerActivations[layerIndex + 1];
            int inputCount = layerSizes[layerIndex];
            int outputCount = layerSizes[layerIndex + 1];
            boolean isOutputLayer = (layerIndex == layerCount - 1);

            for (int neuronIndex = 0; neuronIndex < outputCount; neuronIndex++) {
                double weightedSum = biases[layerIndex][neuronIndex];
                int firstWeightIndex = neuronIndex * inputCount;
                for (int inputIndex = 0; inputIndex < inputCount; inputIndex++) {
                    weightedSum += weights[layerIndex][firstWeightIndex + inputIndex] * previousActivations[inputIndex];
                }
                activations[neuronIndex] = isOutputLayer ? weightedSum : Math.tanh(weightedSum);
            }
        }
        return layerActivations[layerCount].clone();
    }

    /**
     * Adds to the gradients how the loss changes with each weight and bias, for the example the last {@link #forward}
     * call was made with.
     *
     * @param outputGradient How the loss changes with each output
     */
    public void backward(double @NotNull [] outputGradient) {
        double[] gradientOfActivations = outputGradient.clone();

        for (int layerIndex = layerCount - 1; layerIndex >= 0; layerIndex--) {
            double[] previousActivations = layerActivations[layerIndex];
            double[] activations = layerActivations[layerIndex + 1];
            int inputCount = layerSizes[layerIndex];
            int outputCount = layerSizes[layerIndex + 1];
            boolean isOutputLayer = (layerIndex == layerCount - 1);
            double[] gradientOfPreviousActivations = new double[inputCount];

            for (int neuronIndex = 0; neuronIndex < outputCount; neuronIndex++) {
                double gradientOfWeightedSum = isOutputLayer
                        ? gradientOfActivations[neuronIndex]
                        : gradientOfActivations[neuronIndex] * (1.0 - activations[neuronIndex] * activations[neuronIndex]);

                biasGradients[layerIndex][neuronIndex] += gradientOfWeightedSum;
                int firstWeightIndex = neuronIndex * inputCount;
                for (int inputIndex = 0; inputIndex < inputCount; inputIndex++) {
                    weightGradients[layerIndex][firstWeightIndex + inputIndex] += gradientOfWeightedSum * previousActivations[inputIndex];
                    gradientOfPreviousActivations[inputIndex] += gradientOfWeightedSum * weights[layerIndex][firstWeightIndex + inputIndex];
                }
            }
            gradientOfActivations = gradientOfPreviousActivations;
        }
    }

    /**
     * @return Every array of weights and biases, for an {@link AdamOptimizer}. Lines up with {@link #getGradientArrays()}.
     */
    public @NotNull List<double[]> getParameterArrays() {
        List<double[]> arrays = new ArrayList<>();
        for (int layerIndex = 0; layerIndex < layerCount; layerIndex++) {
            arrays.add(weights[layerIndex]);
            arrays.add(biases[layerIndex]);
        }
        return arrays;
    }

    public @NotNull List<double[]> getGradientArrays() {
        List<double[]> arrays = new ArrayList<>();
        for (int layerIndex = 0; layerIndex < layerCount; layerIndex++) {
            arrays.add(weightGradients[layerIndex]);
            arrays.add(biasGradients[layerIndex]);
        }
        return arrays;
    }

    public void writeTo(@NotNull DataOutputStream out) throws IOException {
        for (double[] parameters : getParameterArrays()) {
            for (double parameter : parameters) {
                out.writeDouble(parameter);
            }
        }
    }

    /**
     * Replaces this network's weights and biases with ones written by {@link #writeTo}. The network must have the same shape.
     */
    public void readFrom(@NotNull DataInputStream in) throws IOException {
        for (double[] parameters : getParameterArrays()) {
            for (int parameterIndex = 0; parameterIndex < parameters.length; parameterIndex++) {
                double parameter = in.readDouble();
                if (!Double.isFinite(parameter)) {
                    throw new IOException("Corrupt policy file: a weight is not a number.");
                }
                parameters[parameterIndex] = parameter;
            }
        }
    }
}
