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

    private double valueAtAge(int indexFromOldest) {
        return data[(head + indexFromOldest) % data.length];
    }

    public boolean isFull() {
        return size == data.length;
    }

    public void clear() {
        head = 0;
        size = 0;
    }

    /**
     * Determines if a slice of a time series is stable using proportional thresholds.
     * Source: Google Gemini & Claude
     *
     * @param maxRelativeStdDev    Max allowed standard deviation as a fraction of the mean (e.g., 0.05 = 5%).
     * @param maxTotalRelativeDrift     Max allowed slope over the time frame as a fraction of the mean (e.g., 0.01 = 1% per step).
     * @return                     True if the section meets both relative stability criteria.
     */
    public boolean isStable(double maxRelativeStdDev, double maxTotalRelativeDrift) {
        int windowSize = size;
        if (windowSize < 2) {
            throw new IllegalArgumentException("Window size must be at least 2.");
        }

        double sum = 0.0;
        for (int index = 0; index < windowSize; index++) {
            sum += valueAtAge(index);
        }
        double mean = sum / windowSize;
        double absoluteMean = Math.abs(mean);

        if (absoluteMean < 1e-9) {
            for (int index = 0; index < windowSize; index++) {
                if (Math.abs(valueAtAge(index)) > maxRelativeStdDev) return false;
            }
            return true;
        }

        double timeMean = (windowSize - 1) / 2.0;
        double varianceSum = 0.0;
        double covarianceSum = 0.0;
        double timeVarianceSum = 0.0;

        for (int index = 0; index < windowSize; index++) {
            double valueDifference = valueAtAge(index) - mean;
            double timeDifference = index - timeMean;
            varianceSum += valueDifference * valueDifference;
            covarianceSum += timeDifference * valueDifference;
            timeVarianceSum += timeDifference * timeDifference;
        }

        double relativeStdDev = Math.sqrt(varianceSum / (windowSize - 1)) / absoluteMean;
        if (relativeStdDev > maxRelativeStdDev) return false;

        double slopePerStep = covarianceSum / timeVarianceSum;
        double totalRelativeDrift = Math.abs(slopePerStep) * (windowSize - 1) / absoluteMean;
        return totalRelativeDrift <= maxTotalRelativeDrift;
    }
}
