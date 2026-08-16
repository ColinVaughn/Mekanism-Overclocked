package mekanism.common.tests.fluid;

import java.util.ArrayList;
import java.util.List;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.registries.MekanismBlocks;
import mekanism.common.util.FluidUtils;
import mekanism.common.tests.helpers.MekGameTestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.testframework.annotation.ForEachTest;
import net.neoforged.testframework.annotation.TestHolder;
import net.neoforged.testframework.gametest.EmptyTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * Tests {@link mekanism.common.util.FluidUtils#emit}, the per-tick output path shared by boilers, turbines,
 * evaporation plants and fluid tanks. The emit loop reuses one probe stack across all acceptors, so these cover how
 * much fluid leaves the source and how it is split.
 */
@ForEachTest(groups = "fluid.emit")
public class FluidEmitDistributionTest {

    private static final int TANK_COUNT = 3;

    /**
     * Places {@code TANK_COUNT} basic fluid tanks in a row and returns capability caches pointed at them, which is the
     * exact shape the production emit path consumes.
     */
    private static void placeTanks(MekGameTestHelper helper) {
        for (int i = 0; i < TANK_COUNT; i++) {
            helper.setBlock(new BlockPos(i, 1, 0), MekanismBlocks.BASIC_FLUID_TANK.defaultState());
        }
    }

    /**
     * Must be called after the tanks have had a tick to come up, so the capability caches resolve against live block entities.
     */
    private static List<BlockCapabilityCache<IFluidHandler, @Nullable Direction>> tankCaches(MekGameTestHelper helper) {
        List<BlockCapabilityCache<IFluidHandler, @Nullable Direction>> caches = new ArrayList<>(TANK_COUNT);
        for (int i = 0; i < TANK_COUNT; i++) {
            caches.add(BlockCapabilityCache.create(Capabilities.FLUID.block(), helper.getLevel(), helper.absolutePos(new BlockPos(i, 1, 0)), Direction.UP));
        }
        return caches;
    }

    private static long totalStored(List<BlockCapabilityCache<IFluidHandler, @Nullable Direction>> caches) {
        long total = 0;
        for (BlockCapabilityCache<IFluidHandler, @Nullable Direction> cache : caches) {
            IFluidHandler handler = cache.getCapability();
            if (handler != null) {
                for (int tank = 0; tank < handler.getTanks(); tank++) {
                    total += handler.getFluidInTank(tank).getAmount();
                }
            }
        }
        return total;
    }

    @GameTest
    @EmptyTemplate(floor = true)
    @TestHolder(description = "Emitting to several fluid acceptors distributes the full amount across them")
    public static void emitDistributesAcrossAcceptors(final MekGameTestHelper helper) {
        helper.startSequence()
              .thenExecute(() -> placeTanks(helper))
              .thenIdle(2)
              .thenExecute(() -> {
                  List<BlockCapabilityCache<IFluidHandler, @Nullable Direction>> caches = tankCaches(helper);
                  helper.assertValueEqual(caches.get(0).getCapability() != null, true, "capability resolved for placed tank");
                  int toSend = 3_000;
                  int emitted = FluidUtils.emit(caches, new FluidStack(Fluids.WATER, toSend));
                  helper.assertValueEqual(emitted, toSend, "emitted amount");
                  helper.assertValueEqual(totalStored(caches), (long) toSend, "total stored across acceptors");
              })
              .thenSucceed();
    }

    @GameTest
    @EmptyTemplate(floor = true)
    @TestHolder(description = "Emitting splits evenly across identical empty acceptors")
    public static void emitSplitsEvenly(final MekGameTestHelper helper) {
        helper.startSequence()
              .thenExecute(() -> placeTanks(helper))
              .thenIdle(2)
              .thenExecute(() -> {
                  List<BlockCapabilityCache<IFluidHandler, @Nullable Direction>> caches = tankCaches(helper);
                  int toSend = 3_000;
                  FluidUtils.emit(caches, new FluidStack(Fluids.WATER, toSend));
                  for (BlockCapabilityCache<IFluidHandler, @Nullable Direction> cache : caches) {
                      IFluidHandler handler = cache.getCapability();
                      helper.assertValueEqual(handler != null, true, "acceptor capability present");
                      helper.assertValueEqual(handler.getFluidInTank(0).getAmount(), toSend / TANK_COUNT, "per-acceptor share");
                  }
              })
              .thenSucceed();
    }

    @GameTest
    @EmptyTemplate(floor = true)
    @TestHolder(description = "Repeated emits keep filling acceptors, so the shared probe stack is never consumed or mutated")
    public static void repeatedEmitsAccumulate(final MekGameTestHelper helper) {
        helper.startSequence()
              .thenExecute(() -> placeTanks(helper))
              .thenIdle(2)
              .thenExecute(() -> {
                  List<BlockCapabilityCache<IFluidHandler, @Nullable Direction>> caches = tankCaches(helper);
                  int perEmit = 300;
                  int emits = 5;
                  for (int i = 0; i < emits; i++) {
                      int emitted = FluidUtils.emit(caches, new FluidStack(Fluids.WATER, perEmit));
                      helper.assertValueEqual(emitted, perEmit, "emitted amount on pass " + i);
                  }
                  helper.assertValueEqual(totalStored(caches), (long) perEmit * emits, "total stored after repeated emits");
              })
              .thenSucceed();
    }

    @GameTest
    @EmptyTemplate(floor = true)
    @TestHolder(description = "Emitting an empty stack moves nothing")
    public static void emitEmptyStackDoesNothing(final MekGameTestHelper helper) {
        helper.startSequence()
              .thenExecute(() -> placeTanks(helper))
              .thenIdle(2)
              .thenExecute(() -> {
                  List<BlockCapabilityCache<IFluidHandler, @Nullable Direction>> caches = tankCaches(helper);
                  helper.assertValueEqual(FluidUtils.emit(caches, FluidStack.EMPTY), 0, "emitted amount for an empty stack");
                  helper.assertValueEqual(totalStored(caches), 0L, "total stored after emitting nothing");
              })
              .thenSucceed();
    }
}
