package mekanism.common.content.miner;

import io.netty.buffer.ByteBuf;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2BooleanMap;
import it.unimi.dsi.fastutil.objects.Reference2BooleanOpenHashMap;
import java.util.BitSet;
import java.util.function.IntFunction;
import mekanism.api.annotations.NothingNullByDefault;
import mekanism.api.text.IHasTextComponent.IHasEnumNameTextComponent;
import mekanism.api.text.ILangEntry;
import mekanism.common.Mekanism;
import mekanism.common.MekanismLang;
import mekanism.common.block.BlockBounding;
import mekanism.common.tags.MekanismTags;
import mekanism.common.tile.machine.TileEntityDigitalMiner;
import mekanism.common.util.MekanismUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * Background thread that scans the miner's region and records every position that should be mined. This reads filter state directly from the {@link TileEntityDigitalMiner},
 * which is only safe because the miner stops and resets the search before any targeting configuration can change. Any future code path that mutates filters while a search is
 * running must reset the searcher instead.
 */
public class ThreadMinerSearch extends Thread {

    private final TileEntityDigitalMiner tile;
    private final Long2ObjectMap<BitSet> oresToMine = new Long2ObjectOpenHashMap<>();
    private MinerRegionCache chunkCache;
    public State state = State.IDLE;
    public int found = 0;

    public ThreadMinerSearch(TileEntityDigitalMiner tile) {
        super("Digital Miner Search thread " + tile.getBlockPos());
        this.tile = tile;
        setDaemon(true);
    }

    public void setChunkCache(MinerRegionCache cache) {
        this.chunkCache = cache;
    }

    @Override
    public void run() {
        state = State.SEARCHING;
        if (!tile.getInverse() && !tile.getFilterManager().hasEnabledFilters()) {
            state = State.FINISHED;
            return;
        }
        long totalSize = tile.getTotalSize();
        if (totalSize > Integer.MAX_VALUE) {
            //The region is too large to be represented by our int-based index space
            Mekanism.logger.error("Digital Miner search region at {} is too large to search ({} blocks); aborting search.", tile.getBlockPos(), totalSize);
            state = State.FINISHED;
            return;
        }
        int size = (int) totalSize;
        //Cache the block-level verdict per unique block so the relatively expensive checks only run once per block rather than once per position
        Reference2BooleanMap<Block> blockVerdicts = new Reference2BooleanOpenHashMap<>();
        BlockPos pos = tile.getStartingPos();
        int diameter = tile.getDiameter();
        BlockPos minerPos = tile.getBlockPos();
        //Reuse a single mutable position rather than allocating a new BlockPos for every block in the region
        BlockPos.MutableBlockPos testPos = new BlockPos.MutableBlockPos();
        //If the entire region is air (or unloaded) there is nothing to find, so skip walking every position
        for (int i = 0; !chunkCache.isAllEmpty() && i < size; i++) {
            if (tile.isRemoved() || isInterrupted()) {
                //Make sure the miner is still valid and something hasn't gone wrong
                return;
            }
            TileEntityDigitalMiner.getOffsetForIndex(testPos, pos, diameter, i);
            if (minerPos.equals(testPos)) {
                //Skip the miner itself
                continue;
            }
            BlockState state = chunkCache.getBlockState(testPos);
            Block block = state.getBlock();
            if (block instanceof BlockBounding) {
                //Skip any bounding blocks, checked independently of filter matching so inverse mode can't target the machine itself
                continue;
            }
            boolean accepted;
            if (blockVerdicts.containsKey(block)) {
                accepted = blockVerdicts.getBoolean(block);
            } else {
                accepted = isBlockAccepted(state, block);
                blockVerdicts.put(block, accepted);
            }
            if (!accepted) {
                continue;
            }
            //The block matches our filters; now apply the per-state/per-position checks that can't be cached at the block level
            if (shouldSkipState(state) || state.getDestroySpeed(chunkCache, testPos) < 0) {
                //Skip special cased block states (two tall flowers, beds, doors) and unbreakable blocks
                continue;
            }
            long chunk = ChunkPos.asLong(testPos);
            oresToMine.computeIfAbsent(chunk, k -> new BitSet()).set(i);
            found++;
        }

        state = State.FINISHED;
        chunkCache = null;
        if (interrupted()) {
            return;//no point checking as we got cancelled
        }
        if (tile.searcher == this) {
            //Only update search if we are still valid and didn't get replaced due to a reset call
            tile.updateFromSearch(oresToMine, found);
        }
    }

    /**
     * Computes whether a block is eligible to be mined based solely on block-level state, which is safe to cache per {@link Block} as none of these checks depend on the
     * block's position. Per-position checks are handled separately by the caller.
     */
    private boolean isBlockAccepted(BlockState state, Block block) {
        if (state.isAir() || state.is(MekanismTags.Blocks.MINER_BLACKLIST)) {
            //Skip air and blacklisted blocks
            return false;
        }
        if (MekanismUtils.isLiquidBlock(block)) {
            //Skip liquids
            return false;
        }
        if (tile.isReplaceTarget(block.asItem())) {
            //Never mine a block we use as a replacement target
            return false;
        }
        //Ensure that the inverse mode is the opposite of the filter match
        return tile.getInverse() != tile.getFilterManager().anyEnabledMatch(state, MinerFilter::canFilter);
    }

    /**
     * Special cased vanilla blocks that only have one state actually have the drop and the other one just causes it to break. This includes things like two tall flowers,
     * beds, and doors. If a data pack modifies the loot table so that the "secondary" block also provides drops those will then be handled by the fallback we have for
     * collecting any drops that happen from breaking the block.
     */
    private boolean shouldSkipState(BlockState state) {
        if (state.getBlock() instanceof BedBlock) {
            return state.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT;
        } else if (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof DoublePlantBlock) {
            return state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
        }
        return false;
    }

    @NothingNullByDefault
    public enum State implements IHasEnumNameTextComponent {
        IDLE(MekanismLang.MINER_IDLE),
        SEARCHING(MekanismLang.MINER_SEARCHING),
        PAUSED(MekanismLang.MINER_PAUSED),
        FINISHED(MekanismLang.MINER_READY);

        public static final IntFunction<State> BY_ID = ByIdMap.continuous(State::ordinal, values(), ByIdMap.OutOfBoundsStrategy.WRAP);
        public static final StreamCodec<ByteBuf, State> STREAM_CODEC = ByteBufCodecs.idMapper(BY_ID, State::ordinal);

        private final ILangEntry langEntry;

        State(ILangEntry langEntry) {
            this.langEntry = langEntry;
        }

        @Override
        public Component getTextComponent() {
            return langEntry.translate();
        }
    }
}