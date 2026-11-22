package edu.msoe.envsim.utilities.other;

public class PopulationTrendTracker {
    private static final int MINIMUM_BLOCKS_FOR_TREND = 8;

    private final int ticksPerBlock;
    private final BoundedDoubleQueue blockLogMeans;
    private double currentBlockSum = 0.0;
    private int ticksInCurrentBlock = 0;
    private int blocksSinceChange = 0;
    private double latestBlockMean = 0.0;

    public PopulationTrendTracker(int ticksPerBlock, int maxBlocks) {
        this.ticksPerBlock = ticksPerBlock;
        this.blockLogMeans = new BoundedDoubleQueue(maxBlocks);
    }

    /** @return true when this tick completed a block, i.e. when there is new information to act on */
    public boolean addTick(int population) {
        currentBlockSum += population;
        ticksInCurrentBlock++;
        if (ticksInCurrentBlock < ticksPerBlock) return false;

        latestBlockMean = currentBlockSum / ticksPerBlock;
        blockLogMeans.push(Math.log(Math.max(1.0, latestBlockMean)));
        currentBlockSum = 0.0;
        ticksInCurrentBlock = 0;
        blocksSinceChange++;
        return true;
    }

    public double getLatestBlockMean() { return latestBlockMean; }

    public int getBlocksSinceChange() { return blocksSinceChange; }

    /** Blocks recorded before this call are ignored by later trend estimates. */
    public void markDifficultyChanged() { blocksSinceChange = 0; }

    public void reset() {
        blockLogMeans.clear();
        currentBlockSum = 0.0;
        ticksInCurrentBlock = 0;
        blocksSinceChange = 0;
        latestBlockMean = 0.0;
    }

    /** @return the trend over blocks since the last change (minus a settle period), or null if there are too few */
    public BoundedDoubleQueue.Trend getTrendSinceChange(int settleBlocks) {
        int usableBlocks = Math.min(blocksSinceChange - settleBlocks, blockLogMeans.size());
        if (usableBlocks < MINIMUM_BLOCKS_FOR_TREND) return null;
        return blockLogMeans.fitTrend(usableBlocks);
    }
}
