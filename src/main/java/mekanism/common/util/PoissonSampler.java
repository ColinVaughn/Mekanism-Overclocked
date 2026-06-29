package mekanism.common.util;

/**
 * Drop-in replacement for {@link StatUtils#inversePoisson(double)} that keeps the sampling off the per-tick hot path. The original
 * recomputed {@code exp(mean)} and a Stirling-approximated Poisson term ({@code sqrt} + {@code pow}) on every call, looping up to
 * {@code 3*ceil(mean)} times, a cost that grows with speed/chemical upgrades. This caches {@code exp(mean)} and the cumulative term
 * table whenever {@code mean} changes, so each draw is one uniform sample plus a binary search over the table.
 *
 * <p>Output is bit-identical to the original for the same draw (the table holds the exact partial sums the original accumulated, and
 * the search returns the same index the linear scan would); see {@code PoissonSamplerTest}. Means above {@link #MAX_TABLE_BOUND} fall
 * back to {@link StatUtils#inversePoisson(double)}. Not thread-safe; owned by a single ticking tile.
 */
public class PoissonSampler {

    /**
     * Largest {@code 3*ceil(mean)} we precompute a table for; beyond this we fall back to on-the-fly computation. Only reachable with
     * non-default config that pushes the mean far past any in-game tank capacity.
     */
    static final int MAX_TABLE_BOUND = 4096;

    private double builtMean = Double.NaN;
    private double expMean;
    private int mBound;
    /** Cumulative partial sums, or {@code null} in fallback mode for an out-of-range mean. */
    private double[] cumulative;

    /**
     * Samples a Poisson-distributed value for the given mean, rebuilding the table only when {@code mean} changes. Consumes exactly
     * one draw from the shared {@link StatUtils} RNG, matching the original.
     */
    public int sample(double mean) {
        if (mean != builtMean) {
            prepare(mean);
        }
        if (cumulative == null) {
            return StatUtils.inversePoisson(mean);
        }
        return search(StatUtils.rand.nextDouble() * expMean);
    }

    void prepare(double mean) {
        builtMean = mean;
        expMean = Math.exp(mean);
        double bound = 3 * Math.ceil(mean);
        if (!(bound >= 0) || bound > MAX_TABLE_BOUND) {
            cumulative = null;
            mBound = 0;
            return;
        }
        mBound = (int) bound;
        double[] table = new double[mBound + 1];
        table[0] = 1;
        double stirlingValue = mean * Math.E;
        for (int m = 1; m <= mBound; m++) {
            //Same accumulation order as StatUtils.inversePoisson, so table[m] equals its running sum at step m.
            table[m] = table[m - 1] + StatUtils.STIRLING_COEFF / Math.sqrt(m) * Math.pow(stirlingValue / m, m);
        }
        cumulative = table;
    }

    /**
     * Smallest {@code m} in {@code [0, mBound]} with {@code cumulative[m] >= r}, or {@code mBound} if none: the index the original
     * linear scan stops at for the same {@code r}, since {@code cumulative} is monotonically increasing.
     */
    int search(double r) {
        int lo = 0;
        int hi = mBound;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (cumulative[mid] < r) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    double expMean() {
        return expMean;
    }

    int mBound() {
        return mBound;
    }

    double cumulativeAt(int m) {
        return cumulative[m];
    }

    boolean isFallback() {
        return cumulative == null;
    }
}
