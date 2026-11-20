package edu.msoe.envsim.utilities.other;

/**
 * For tracking stats for difficulty updates
 */
public interface BoundedQueue {
    /**
     * Determines if a slice of a time series is stable using proportional thresholds.
     *
     * @param maxRelativeStdDev    Max allowed standard deviation as a fraction of the mean (e.g., 0.05 = 5%).
     * @param maxRelativeSlope     Max allowed slope per step as a fraction of the mean (e.g., 0.01 = 1% per step).
     * @return                     True if the section meets both relative stability criteria.
     */
    boolean isStable(double maxRelativeStdDev, double maxRelativeSlope);

    int size();

    void clear();
}
