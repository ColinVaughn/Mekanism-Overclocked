package mekanism.common.tests.bench;

import java.util.Arrays;
import mekanism.api.energy.IStrictEnergyHandler;
import mekanism.common.Mekanism;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.registries.MekanismBlocks;
import mekanism.common.tests.helpers.MekGameTestHelper;
import mekanism.common.tile.base.TileEntityMekanism;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.testframework.annotation.ForEachTest;
import net.neoforged.testframework.annotation.TestHolder;
import net.neoforged.testframework.gametest.EmptyTemplate;

/**
 * Server tick-time benchmarks. These make no assertions: each builds a fixed load, lets it settle, and logs the
 * server's tick timings in the form {@code MEKBENCH <scenario> phase=<idle|loaded|delta> mean_us=.. median_us=..
 * p90_us=..}, plus a liveness line reporting how much of the load actually did work.
 * <p>
 * Each benchmark takes an idle sample before building its load and another after, and reports the delta, since
 * {@code getTickTimesNanos()} is a server-global ring. Each also runs in its own {@code batch} so nothing else is
 * ticking while it measures.
 * <p>
 * These numbers are indicative only. The tick ring picks up GC and JIT along with the load, so small deltas are not
 * meaningful; treat a result as noise unless the liveness line shows the load doing real work. Use a profiler against
 * a dedicated server for anything you intend to rely on.
 */
@ForEachTest(groups = "bench")
public class TickTimeBenchmark {

    /**
     * Ticks to run in each phase before sampling. The tick-time ring holds 100 samples, so this must comfortably exceed
     * that for the ring to hold only the phase being measured.
     */
    private static final int PHASE_TICKS = 400;

    /** Sits above the cable grid, aimed down into it. */
    private static final BlockPos SOURCE_POS = new BlockPos(0, 2, 0);

    private record Stats(long mean, long median, long p90) {}

    private static Stats sample(MekGameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        //Copy first: the server keeps writing into this ring
        long[] valid = Arrays.stream(server.getTickTimesNanos().clone()).filter(sample -> sample > 0L).sorted().toArray();
        if (valid.length == 0) {
            return new Stats(0, 0, 0);
        }
        long total = 0L;
        for (long sample : valid) {
            total += sample;
        }
        //Microseconds: nanoseconds are noise at this scale, milliseconds lose too much resolution
        return new Stats(total / valid.length / 1000, valid[valid.length / 2] / 1000, valid[Math.min(valid.length - 1, (int) (valid.length * 0.9))] / 1000);
    }

    private static void report(String scenario, String phase, Stats stats) {
        Mekanism.logger.info("MEKBENCH {} phase={} mean_us={} median_us={} p90_us={}", scenario, phase, stats.mean(), stats.median(), stats.p90());
    }

    private static void reportDelta(String scenario, Stats idle, Stats loaded) {
        Mekanism.logger.info("MEKBENCH {} phase=delta mean_us={} median_us={} p90_us={}", scenario,
              loaded.mean() - idle.mean(), loaded.median() - idle.median(), loaded.p90() - idle.p90());
    }

    /**
     * A grid of energy cubes joined by universal cables, fed by a creative cube. Exercises the energy network emit
     * path, the transmitter pull path, acceptor capability caches, and the network's chunk-dirty and packet handling.
     */
    private static void buildEnergyNetwork(MekGameTestHelper helper) {
        //Note: A solid grid so every cable touches its neighbours and forms one network. A checkerboard looks denser
        // but connects nothing, as no two cables end up adjacent.
        for (int x = 0; x < 14; x++) {
            for (int z = 0; z < 13; z++) {
                helper.setBlock(new BlockPos(x, 1, z), MekanismBlocks.BASIC_UNIVERSAL_CABLE.defaultState());
            }
        }
        //Acceptor row along the far edge, so the network has real consumers to distribute to every tick
        for (int x = 0; x < 14; x++) {
            helper.setBlock(new BlockPos(x, 1, 13), MekanismBlocks.BASIC_ENERGY_CUBE.defaultState());
        }
        //Creative cube supplies the network so energy actually moves every tick rather than settling at zero
        helper.setBlock(SOURCE_POS, MekanismBlocks.CREATIVE_ENERGY_CUBE.defaultState());
    }

    /**
     * An energy cube only outputs from its facing side, so point the source at the grid rather than relying on the
     * default placement facing. Must run a tick after the block is placed, as the block entity does not exist yet in
     * the tick the block is set.
     */
    private static void aimSourceAtNetwork(MekGameTestHelper helper) {
        BlockEntity source = helper.getBlockEntity(SOURCE_POS);
        if (source instanceof TileEntityMekanism mekanismTile) {
            mekanismTile.setFacing(Direction.DOWN);
        } else {
            Mekanism.logger.warn("MEKBENCH energy-network could not resolve the source block entity to aim it");
        }
    }

    /**
     * @return how many of the placed energy cubes hold any energy, i.e. how many acceptors the network actually fed.
     */
    private static int chargedAcceptors(MekGameTestHelper helper) {
        int charged = 0;
        for (int x = 0; x < 14; x++) {
            IStrictEnergyHandler handler = helper.getLevel().getCapability(Capabilities.STRICT_ENERGY.block(), helper.absolutePos(new BlockPos(x, 1, 13)), null);
            if (handler != null) {
                for (int container = 0; container < handler.getEnergyContainerCount(); container++) {
                    if (handler.getEnergy(container) > 0L) {
                        charged++;
                        break;
                    }
                }
            }
        }
        return charged;
    }

    /**
     * A dense block of idle machines. Each ticks its recipe cache, ejector component, container sync, radiation scale
     * and power slot every tick even with nothing to do.
     */
    private static void buildIdleMachines(MekGameTestHelper helper) {
        for (int x = 0; x < 12; x++) {
            for (int z = 0; z < 12; z++) {
                helper.setBlock(new BlockPos(x, 1, z), MekanismBlocks.ENRICHMENT_CHAMBER.defaultState());
            }
        }
    }

    @GameTest(timeoutTicks = 8000, batch = "bench_energy")
    @EmptyTemplate(value = "16x4x16", floor = true)
    @TestHolder(description = "Benchmark: energy cable network under continuous transfer")
    public static void benchEnergyNetwork(final MekGameTestHelper helper) {
        Stats[] idle = new Stats[1];
        helper.startSequence()
              .thenIdle(PHASE_TICKS)
              .thenExecute(() -> {
                  idle[0] = sample(helper);
                  report("energy-network", "idle", idle[0]);
                  buildEnergyNetwork(helper);
              })
              .thenIdle(2)
              .thenExecute(() -> aimSourceAtNetwork(helper))
              .thenIdle(PHASE_TICKS)
              .thenExecute(() -> {
                  Stats loaded = sample(helper);
                  report("energy-network", "loaded", loaded);
                  reportDelta("energy-network", idle[0], loaded);
                  //Note: If no acceptor received energy the load is inert and the timings above are just noise
                  Mekanism.logger.info("MEKBENCH energy-network liveness stored_acceptors={}", chargedAcceptors(helper));
              })
              .thenSucceed();
    }

    @GameTest(timeoutTicks = 8000, batch = "bench_machines")
    @EmptyTemplate(value = "14x4x14", floor = true)
    @TestHolder(description = "Benchmark: 144 idle machines ticking")
    public static void benchIdleMachines(final MekGameTestHelper helper) {
        Stats[] idle = new Stats[1];
        helper.startSequence()
              .thenIdle(PHASE_TICKS)
              .thenExecute(() -> {
                  idle[0] = sample(helper);
                  report("idle-machines", "idle", idle[0]);
                  buildIdleMachines(helper);
              })
              .thenIdle(PHASE_TICKS)
              .thenExecute(() -> {
                  Stats loaded = sample(helper);
                  report("idle-machines", "loaded", loaded);
                  reportDelta("idle-machines", idle[0], loaded);
              })
              .thenSucceed();
    }
}
