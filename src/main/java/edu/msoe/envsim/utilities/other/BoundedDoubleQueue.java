package edu.msoe.envsim.utilities.other;

import java.util.NoSuchElementException;

public class BoundedDoubleQueue implements BoundedQueue {
    private final double[] data;
    private int head = 0; // Index of the oldest element
    private int size = 0; // Current number of elements

    public BoundedDoubleQueue(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("Capacity must be greater than 0");
        }
        this.data = new double[capacity];
    }

    public void push(double value) {
        int tail = (head + size) % data.length;
        data[tail] = value;

        if (size == data.length) {
            // Buffer is full; advance head to drop the overwritten oldest element
            head = (head + 1) % data.length;
        } else {
            size++;
        }
    }

    public double pop() {
        if (size == 0) {
            throw new NoSuchElementException("Queue is empty");
        }
        double oldest = data[head];
        head = (head + 1) % data.length;
        size--;
        return oldest;
    }

    public double peek() {
        if (size == 0) {
            throw new NoSuchElementException("Queue is empty");
        }
        return data[head];
    }

    public double mostRecent() {
        if (size == 0) {
            throw new NoSuchElementException("Queue is empty");
        }
        int lastIndex = (head + size - 1) % data.length;
        return data[lastIndex];
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    /**
     * Determines if a slice of a time series is stable using proportional thresholds.
     * Source: Google Gemini
     *
     * @param maxRelativeStdDev    Max allowed standard deviation as a fraction of the mean (e.g., 0.05 = 5%).
     * @param maxRelativeSlope     Max allowed slope per step as a fraction of the mean (e.g., 0.01 = 1% per step).
     * @return                     True if the section meets both relative stability criteria.
     */
    public boolean isStable(double maxRelativeStdDev, double maxRelativeSlope) {
        int n = size();
        if (n < 2) {
            throw new IllegalArgumentException("Window size must be at least 2.");
        }

        // 1. Calculate the mean of the window
        double sum = 0.0;
        for (double num : data) {
            sum += num;
        }
        double mean = sum / n;
        double absMean = Math.abs(mean);

        // Edge case: If the mean is effectively zero, proportional division fails.
        // Fall back to checking if values are near zero within the given tolerances.
        if (absMean < 1e-9) {
            for (double num : data) {
                if (Math.abs(num) > maxRelativeStdDev) {
                    return false;
                }
            }
            return true;
        }

        // 2. Calculate variance and linear regression components
        double varianceSum = 0.0;
        double xMean = (n - 1) / 2.0;
        double numerator = 0.0;
        double denominator = 0.0;

        for (int i = 0; i < n; i++) {
            double y = data[i];
            double yDiff = y - mean;
            double xDiff = i - xMean;

            varianceSum += yDiff * yDiff;
            numerator += xDiff * yDiff;
            denominator += xDiff * xDiff;
        }

        // 3. Relative Standard Deviation (Coefficient of Variation) check
        double stdDev = Math.sqrt(varianceSum / (n - 1));
        double relativeStdDev = stdDev / absMean;
//        System.out.println("stdDev: " + stdDev);
        if (relativeStdDev > maxRelativeStdDev) {
            return false;
        }

        // 4. Relative Slope check
        double slope = (denominator == 0) ? 0.0 : numerator / denominator;
        double relativeSlope = Math.abs(slope) / absMean;
//        System.out.println("relativeSlope: " + relativeSlope);
        return relativeSlope <= maxRelativeSlope;
    }
}
