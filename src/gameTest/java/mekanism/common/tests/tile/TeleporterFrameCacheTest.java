package mekanism.common.tests.tile;

import mekanism.common.registries.MekanismBlocks;
import mekanism.common.tests.helpers.MekGameTestHelper;
import mekanism.common.tile.TileEntityTeleporter;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.neoforged.testframework.annotation.ForEachTest;
import net.neoforged.testframework.annotation.TestHolder;
import net.neoforged.testframework.gametest.EmptyTemplate;

/**
 * Tests the teleporter's cached frame direction, which is swept every 10 ticks and invalidated immediately on a
 * neighbouring block change.
 * <p>
 * These build a real upward frame: for direction UP the scan wants frame blocks at x = -1 and x = +1 for y = 0..3
 * relative to the teleporter, plus the block three above it.
 */
@ForEachTest(groups = "tile.teleporter")
public class TeleporterFrameCacheTest {

    private static final BlockPos TELEPORTER_POS = new BlockPos(2, 1, 2);

    /**
     * Places every frame block for an upward frame except the one directly beside the teleporter, which each test adds
     * later to trigger (or fail to trigger) a rescan.
     */
    private static final BlockPos MISSING_ADJACENT = TELEPORTER_POS.offset(-1, 0, 0);

    private static void buildPartialFrame(MekGameTestHelper helper) {
        helper.setBlock(TELEPORTER_POS, MekanismBlocks.TELEPORTER.defaultState());
        for (int y = 0; y <= 3; y++) {
            for (int x = -1; x <= 1; x += 2) {
                BlockPos framePos = TELEPORTER_POS.offset(x, y, 0);
                if (!framePos.equals(MISSING_ADJACENT)) {
                    helper.setBlock(framePos, MekanismBlocks.TELEPORTER_FRAME.defaultState());
                }
            }
        }
        helper.setBlock(TELEPORTER_POS.offset(0, 3, 0), MekanismBlocks.TELEPORTER_FRAME.defaultState());
    }

    private static TileEntityTeleporter teleporter(MekGameTestHelper helper) {
        return helper.requireBlockEntity(TELEPORTER_POS, TileEntityTeleporter.class);
    }

    @GameTest(setupTicks = 2)
    @EmptyTemplate(value = "7x7x7", floor = true)
    @TestHolder(description = "An incomplete teleporter frame is reported as having no frame")
    public static void incompleteFrameHasNoDirection(final MekGameTestHelper helper) {
        helper.startSequence()
              .thenExecute(() -> buildPartialFrame(helper))
              .thenIdle(12)
              .thenExecute(() -> helper.assertValueEqual(teleporter(helper).frameDirection() == null, true, "frame direction with an incomplete frame"))
              .thenSucceed();
    }

    @GameTest(setupTicks = 2)
    @EmptyTemplate(value = "7x7x7", floor = true)
    @TestHolder(description = "Completing the frame beside the teleporter is picked up on the very next tick, not at the next periodic sweep")
    public static void adjacentFrameCompletionIsSeenImmediately(final MekGameTestHelper helper) {
        helper.startSequence()
              .thenExecute(() -> buildPartialFrame(helper))
              //Let the periodic sweep run and settle on "no frame", so the counter is freshly reset and a cache that
              //only refreshes on the sweep would not look again for another ~10 ticks
              .thenIdle(12)
              .thenExecute(() -> helper.assertValueEqual(teleporter(helper).frameDirection() == null, true, "frame direction before completing the frame"))
              .thenExecute(() -> helper.setBlock(MISSING_ADJACENT, MekanismBlocks.TELEPORTER_FRAME.defaultState()))
              //A single tick is all the teleporter gets: the neighbour change must have invalidated the cached scan
              .thenIdle(2)
              .thenExecute(() -> helper.assertValueEqual(teleporter(helper).frameDirection() != null, true,
                    "frame direction one tick after completing the frame beside the teleporter"))
              .thenSucceed();
    }

    @GameTest(setupTicks = 2)
    @EmptyTemplate(value = "7x7x7", floor = true)
    @TestHolder(description = "Breaking a frame block beside the teleporter clears the cached direction promptly")
    public static void adjacentFrameBreakIsSeenImmediately(final MekGameTestHelper helper) {
        helper.startSequence()
              .thenExecute(() -> {
                  buildPartialFrame(helper);
                  helper.setBlock(MISSING_ADJACENT, MekanismBlocks.TELEPORTER_FRAME.defaultState());
              })
              .thenIdle(12)
              .thenExecute(() -> helper.assertValueEqual(teleporter(helper).frameDirection() != null, true, "frame direction with a complete frame"))
              .thenExecute(() -> helper.setBlock(MISSING_ADJACENT, net.minecraft.world.level.block.Blocks.AIR))
              .thenIdle(2)
              .thenExecute(() -> helper.assertValueEqual(teleporter(helper).frameDirection() == null, true,
                    "frame direction one tick after breaking the frame beside the teleporter"))
              .thenSucceed();
    }
}
