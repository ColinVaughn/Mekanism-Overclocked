package mekanism.common.util;

import java.util.stream.DoubleStream;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Proves {@link PoissonSampler} is a bit-identical, faster replacement for {@link StatUtils#inversePoisson(double)}: for any mean and
 * uniform draw, the precomputed-table binary search returns the exact same count the original linear scan would.
 */
class PoissonSamplerTest {

    //Means that stay within the precomputed-table range (3*ceil(1365)=4095 <= MAX_TABLE_BOUND). Includes integers, fractionals,
    // and values straddling integer boundaries to exercise the ceil().
    private static final double[] IN_TABLE_MEANS = {0, 1.0e-9, 0.25, 0.5, 1, 1.5, 2, 3, 5, 7.5, 10, 25, 50, 99.9, 100, 100.0001, 250, 500, 1000, 1365};

    @Test
    @DisplayName("Table search returns the identical count to the original linear scan for every mean and draw")
    void parityWithOriginal() {
        PoissonSampler sampler = new PoissonSampler();
        for (double mean : IN_TABLE_MEANS) {
            sampler.prepare(mean);
            Assertions.assertFalse(sampler.isFallback(), () -> "expected table mode for mean=" + mean);
            for (double u : uniformDraws(sampler)) {
                int expected = StatUtils.inversePoisson(mean, u);
                int actual = sampler.search(u * sampler.expMean());
                Assertions.assertEquals(expected, actual, () -> "mean=" + mean + " u=" + u);
            }
        }
    }

    /**
     * A spread of uniform draws in {@code [0, 1)}: an even grid, plus the exact (and +/- 1 ulp) draws that land on each cumulative
     * boundary, where a linear vs. binary search is most likely to disagree.
     */
    private static double[] uniformDraws(PoissonSampler sampler) {
        DoubleStream.Builder builder = DoubleStream.builder();
        //Even grid across the open unit interval.
        for (int i = 0; i <= 512; i++) {
            builder.add(Math.min(i / 512.0, Math.nextDown(1.0)));
        }
        //Boundary draws: u such that u*expMean ~= cumulative[m].
        double expMean = sampler.expMean();
        for (int m = 0; m <= sampler.mBound(); m++) {
            double boundary = sampler.cumulativeAt(m) / expMean;
            for (double candidate : new double[]{boundary, Math.nextUp(boundary), Math.nextDown(boundary)}) {
                if (candidate >= 0 && candidate < 1.0) {
                    builder.add(candidate);
                }
            }
        }
        return builder.build().toArray();
    }

    @Test
    @DisplayName("Means too large to tabulate fall back to the exact original implementation without allocating")
    void fallbackForOutOfRangeMean() {
        PoissonSampler sampler = new PoissonSampler();
        //3*ceil(mean) must exceed MAX_TABLE_BOUND to trip the fallback.
        sampler.prepare(PoissonSampler.MAX_TABLE_BOUND / 3.0 + 1);
        Assertions.assertTrue(sampler.isFallback());
        //Pathologically huge mean must not attempt a multi-gigabyte allocation.
        sampler.prepare(1.0e9);
        Assertions.assertTrue(sampler.isFallback());
        //And it still produces a usable (in-range) sample via the original path.
        int sample = sampler.sample(1.0e9);
        Assertions.assertTrue(sample >= 0);
        //Dropping back to an in-range mean rebuilds the table.
        sampler.prepare(50);
        Assertions.assertFalse(sampler.isFallback());
    }

    @Test
    @DisplayName("Samples stay within the original's bound and vary across the distribution")
    void sampleBoundsAndVariation() {
        PoissonSampler sampler = new PoissonSampler();
        double mean = 100;
        int bound = (int) (3 * Math.ceil(mean));
        boolean sawDifferentValues = false;
        int first = sampler.sample(mean);
        for (int i = 0; i < 100_000; i++) {
            int sample = sampler.sample(mean);
            Assertions.assertTrue(sample >= 0 && sample <= bound, () -> "out of range sample " + sample);
            if (sample != first) {
                sawDifferentValues = true;
            }
        }
        Assertions.assertTrue(sawDifferentValues, "sampler returned a constant value");
    }
}
