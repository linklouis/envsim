package edu.msoe.envsim.utilities.simutils.difficulty;

import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;

/**
 * Adam, the usual way to take a step down a gradient: each parameter gets its own step size, which adapts to how
 * consistent its gradient has been. Works on arrays that other classes own, so a network can keep its weights in
 * whatever shape suits it.
 */
public final class AdamOptimizer {
    private static final double FIRST_MOMENT_DECAY = 0.9;
    private static final double SECOND_MOMENT_DECAY = 0.999;
    private static final double SMALL_NUMBER = 1e-8;

    private final List<double[]> parameterArrays;
    private final List<double[]> gradientArrays;
    private final double[][] firstMoments;
    private final double[][] secondMoments;
    private int stepCount = 0;

    /**
     * @param parameterArrays The parameters to change
     * @param gradientArrays  The gradients of the loss with respect to those parameters. Same order and lengths.
     */
    public AdamOptimizer(@NotNull List<double[]> parameterArrays, @NotNull List<double[]> gradientArrays) {
        if (parameterArrays.size() != gradientArrays.size()) {
            throw new IllegalArgumentException("Every array of parameters needs an array of gradients.");
        }
        this.parameterArrays = List.copyOf(parameterArrays);
        this.gradientArrays = List.copyOf(gradientArrays);
        this.firstMoments = new double[parameterArrays.size()][];
        this.secondMoments = new double[parameterArrays.size()][];
        for (int arrayIndex = 0; arrayIndex < parameterArrays.size(); arrayIndex++) {
            firstMoments[arrayIndex] = new double[parameterArrays.get(arrayIndex).length];
            secondMoments[arrayIndex] = new double[parameterArrays.get(arrayIndex).length];
        }
    }

    /**
     * Takes one step with the gradients as they are now, then zeroes them.
     *
     * @param maximumGradientNorm The gradients are shrunk together if their combined length is above this, so one
     *                            freak batch can't throw the parameters far.
     */
    public void step(double learningRate, double maximumGradientNorm) {
        double sumOfSquares = 0;
        for (double[] gradients : gradientArrays) {
            for (double gradient : gradients) {
                sumOfSquares += gradient * gradient;
            }
        }
        double gradientNorm = Math.sqrt(sumOfSquares);
        double clipFactor = (gradientNorm > maximumGradientNorm) ? maximumGradientNorm / gradientNorm : 1.0;

        stepCount++;
        double firstMomentCorrection = 1.0 - Math.pow(FIRST_MOMENT_DECAY, stepCount);
        double secondMomentCorrection = 1.0 - Math.pow(SECOND_MOMENT_DECAY, stepCount);

        for (int arrayIndex = 0; arrayIndex < parameterArrays.size(); arrayIndex++) {
            double[] parameters = parameterArrays.get(arrayIndex);
            double[] gradients = gradientArrays.get(arrayIndex);
            double[] firstMoment = firstMoments[arrayIndex];
            double[] secondMoment = secondMoments[arrayIndex];

            for (int parameterIndex = 0; parameterIndex < parameters.length; parameterIndex++) {
                double gradient = gradients[parameterIndex] * clipFactor;
                firstMoment[parameterIndex] = FIRST_MOMENT_DECAY * firstMoment[parameterIndex] + (1.0 - FIRST_MOMENT_DECAY) * gradient;
                secondMoment[parameterIndex] = SECOND_MOMENT_DECAY * secondMoment[parameterIndex] + (1.0 - SECOND_MOMENT_DECAY) * gradient * gradient;

                double correctedFirstMoment = firstMoment[parameterIndex] / firstMomentCorrection;
                double correctedSecondMoment = secondMoment[parameterIndex] / secondMomentCorrection;
                parameters[parameterIndex] -= learningRate * correctedFirstMoment / (Math.sqrt(correctedSecondMoment) + SMALL_NUMBER);
            }
        }
        clearGradients();
    }

    public void clearGradients() {
        for (double[] gradients : gradientArrays) {
            Arrays.fill(gradients, 0.0);
        }
    }

    /**
     * Forgets how the gradients have behaved so far, as if the optimizer were new. Worth doing when the kind of learning
     * changes (such as from imitating the teacher to learning from rewards), since the old averages would make
     * the first steps of the new kind far bigger than intended.
     */
    public void reset() {
        for (int arrayIndex = 0; arrayIndex < firstMoments.length; arrayIndex++) {
            Arrays.fill(firstMoments[arrayIndex], 0.0);
            Arrays.fill(secondMoments[arrayIndex], 0.0);
        }
        stepCount = 0;
        clearGradients();
    }
}
