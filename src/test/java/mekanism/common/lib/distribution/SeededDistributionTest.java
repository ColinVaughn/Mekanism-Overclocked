package mekanism.common.lib.distribution;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import mekanism.common.lib.distribution.handler.InfiniteIntegerHandler;
import mekanism.common.lib.distribution.handler.InfiniteLongHandler;
import mekanism.common.lib.distribution.handler.IntegerHandler;
import mekanism.common.lib.distribution.handler.LongHandler;
import mekanism.common.lib.distribution.handler.PartialIntegerHandler;
import mekanism.common.lib.distribution.handler.SpecificAmountIntegerHandler;
import mekanism.common.lib.distribution.target.IntegerTarget;
import mekanism.common.lib.distribution.target.LongTarget;
import mekanism.common.util.EmitUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for seeding distribution targets with pre-simulated needed amounts (the network emit pre-filter already
 * simulates every acceptor once; seeding lets the emit pass skip the duplicate simulate).
 */
@DisplayName("Test seeded distribution (pre-simulated needed amounts)")
class SeededDistributionTest {

    static final Void VOID_RESOURCE = null;

    /**
     * Wraps a handler and counts simulate calls so we can prove the emit path doesn't re-simulate seeded handlers.
     */
    private static class CountingHandler extends IntegerHandler {

        private final IntegerHandler delegate;
        private int simulateCalls;

        CountingHandler(IntegerHandler delegate) {
            this.delegate = delegate;
        }

        @Override
        public int perform(int amountOffered, boolean isSimulate) {
            if (isSimulate) {
                simulateCalls++;
                return delegate.perform(amountOffered, true);
            }
            int acceptedNow = delegate.perform(amountOffered, false);
            accept(acceptedNow);
            return acceptedNow;
        }
    }

    /**
     * Long variant of {@link CountingHandler} for exercising the {@link LongSplitInfo} path.
     */
    private static class CountingLongHandler extends LongHandler {

        private final LongHandler delegate;
        private int simulateCalls;

        CountingLongHandler(LongHandler delegate) {
            this.delegate = delegate;
        }

        @Override
        public long perform(long amountOffered, boolean isSimulate) {
            if (isSimulate) {
                simulateCalls++;
                return delegate.perform(amountOffered, true);
            }
            long acceptedNow = delegate.perform(amountOffered, false);
            accept(acceptedNow);
            return acceptedNow;
        }
    }

    /**
     * Mirrors the network tick emit pattern: pre-filter simulate at the full send amount, seed the target with the
     * result.
     */
    private static int distributeSeeded(int toSend, List<? extends IntegerHandler> handlers) {
        IntegerTarget target = new IntegerTarget();
        for (IntegerHandler handler : handlers) {
            int needed = handler.perform(toSend, true);
            if (needed > 0) {
                target.addHandler(handler, needed);
            }
        }
        return EmitUtils.sendToAcceptors(target, toSend, VOID_RESOURCE);
    }

    /**
     * Same pre-filter, but without seeding (the historical behavior: the emit pass re-simulates).
     */
    private static int distributePlain(int toSend, List<? extends IntegerHandler> handlers) {
        IntegerTarget target = new IntegerTarget();
        for (IntegerHandler handler : handlers) {
            int needed = handler.perform(toSend, true);
            if (needed > 0) {
                target.addHandler(handler);
            }
        }
        return EmitUtils.sendToAcceptors(target, toSend, VOID_RESOURCE);
    }

    private static void assertParity(int toSend, Supplier<List<IntegerHandler>> scenario) {
        List<IntegerHandler> seededHandlers = scenario.get();
        List<IntegerHandler> plainHandlers = scenario.get();
        int sentSeeded = distributeSeeded(toSend, seededHandlers);
        int sentPlain = distributePlain(toSend, plainHandlers);
        Assertions.assertEquals(sentPlain, sentSeeded, "total sent must match the unseeded path");
        for (int i = 0; i < plainHandlers.size(); i++) {
            Assertions.assertEquals(plainHandlers.get(i).getAccepted(), seededHandlers.get(i).getAccepted(), "handler " + i + " accepted amount must match");
        }
    }

    @Test
    @DisplayName("Seeded distribution matches unseeded distribution for capacity-style handlers")
    void testSeededParity() {
        //Even split
        assertParity(10, () -> List.of(new InfiniteIntegerHandler(), new InfiniteIntegerHandler(), new InfiniteIntegerHandler(),
              new InfiniteIntegerHandler(), new InfiniteIntegerHandler()));
        //Uneven split with remainder
        assertParity(10, () -> List.of(new InfiniteIntegerHandler(), new InfiniteIntegerHandler(), new InfiniteIntegerHandler(),
              new InfiniteIntegerHandler(), new InfiniteIntegerHandler(), new InfiniteIntegerHandler(), new InfiniteIntegerHandler()));
        //Capacity-bounded handlers with shifting splits
        assertParity(5, () -> List.of(new SpecificAmountIntegerHandler(1), new SpecificAmountIntegerHandler(3), new SpecificAmountIntegerHandler(3)));
        //More demand than supply
        assertParity(3, () -> List.of(new SpecificAmountIntegerHandler(5), new SpecificAmountIntegerHandler(5), new SpecificAmountIntegerHandler(5),
              new SpecificAmountIntegerHandler(5)));
        //Mixed capacities
        assertParity(20, () -> List.of(new SpecificAmountIntegerHandler(2), new InfiniteIntegerHandler(), new SpecificAmountIntegerHandler(7),
              new InfiniteIntegerHandler()));
    }

    @Test
    @DisplayName("Seeded handlers are not re-simulated inside sendToAcceptors")
    void testNoDuplicateSimulate() {
        int toSend = 10;
        List<CountingHandler> handlers = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            handlers.add(new CountingHandler(new InfiniteIntegerHandler()));
        }
        IntegerTarget target = new IntegerTarget();
        for (CountingHandler handler : handlers) {
            //Pre-filter simulate, exactly like the network emit tick
            int needed = handler.perform(toSend, true);
            if (needed > 0) {
                target.addHandler(handler, needed);
            }
        }
        Assertions.assertEquals(toSend, EmitUtils.sendToAcceptors(target, toSend, VOID_RESOURCE));
        for (CountingHandler handler : handlers) {
            Assertions.assertEquals(1, handler.simulateCalls, "the emit pass must not re-simulate a seeded handler");
            Assertions.assertEquals(2, handler.getAccepted());
        }
    }

    @Test
    @DisplayName("Mixing seeded and unseeded handlers falls back to live simulation")
    void testMixedSeedingFallsBack() {
        int toSend = 8;
        CountingHandler seeded = new CountingHandler(new InfiniteIntegerHandler());
        CountingHandler unseeded = new CountingHandler(new InfiniteIntegerHandler());
        IntegerTarget target = new IntegerTarget();
        int needed = seeded.perform(toSend, true);
        target.addHandler(seeded, needed);
        target.addHandler(unseeded);
        Assertions.assertEquals(toSend, EmitUtils.sendToAcceptors(target, toSend, VOID_RESOURCE));
        //The seed cannot be trusted when alignment is broken, so the emit pass must have re-simulated
        Assertions.assertTrue(seeded.simulateCalls >= 2, "misaligned seeds must fall back to live simulation");
        Assertions.assertEquals(4, seeded.getAccepted());
        Assertions.assertEquals(4, unseeded.getAccepted());
    }

    @Test
    @DisplayName("reset() clears seeds so a reused target falls back to live simulation")
    void testResetClearsSeeds() {
        IntegerTarget target = new IntegerTarget();
        CountingHandler first = new CountingHandler(new InfiniteIntegerHandler());
        target.addHandler(first, first.perform(4, true));
        Assertions.assertEquals(4, EmitUtils.sendToAcceptors(target, 4, VOID_RESOURCE));
        Assertions.assertEquals(1, first.simulateCalls);
        target.reset();
        Assertions.assertEquals(0, target.getHandlerCount());
        //Reuse the target without seeding; it must re-simulate rather than consult stale seeds
        CountingHandler second = new CountingHandler(new InfiniteIntegerHandler());
        target.addHandler(second);
        Assertions.assertEquals(3, EmitUtils.sendToAcceptors(target, 3, VOID_RESOURCE));
        Assertions.assertTrue(second.simulateCalls > 0, "unseeded reuse must fall back to live simulation");
        Assertions.assertEquals(3, second.getAccepted());
    }

    @Test
    @DisplayName("Long-path (LongSplitInfo) seeded distribution: no re-simulate and correct split")
    void testLongPathSeeded() {
        long toSend = 12;
        LongTarget target = new LongTarget();
        List<CountingLongHandler> handlers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            CountingLongHandler handler = new CountingLongHandler(new InfiniteLongHandler());
            handlers.add(handler);
            long needed = handler.perform(toSend, true);
            if (needed > 0) {
                target.addHandler(handler, needed);
            }
        }
        Assertions.assertEquals(toSend, EmitUtils.sendToAcceptors(target, toSend, VOID_RESOURCE));
        for (CountingLongHandler handler : handlers) {
            Assertions.assertEquals(1, handler.simulateCalls, "the emit pass must not re-simulate a seeded handler");
            Assertions.assertEquals(3L, handler.getAccepted());
        }
    }

    @Test
    @DisplayName("Handlers that are not capacity-style never cause over-sending when seeded")
    void testConservationWithPathologicalHandlers() {
        //PartialIntegerHandler accepts half of whatever is offered, so its needed amount is not min(offer, capacity);
        // seeded splits may differ from live-simulated splits for such handlers, but conservation must hold
        int toSend = 9;
        List<IntegerHandler> handlers = List.of(new PartialIntegerHandler(), new PartialIntegerHandler(), new SpecificAmountIntegerHandler(4));
        int sent = distributeSeeded(toSend, handlers);
        Assertions.assertTrue(sent <= toSend, "seeded distribution must never send more than the requested amount");
        int totalAccepted = 0;
        for (IntegerHandler handler : handlers) {
            totalAccepted += handler.getAccepted();
        }
        Assertions.assertEquals(sent, totalAccepted, "reported sent amount must equal the sum actually accepted");
    }
}
