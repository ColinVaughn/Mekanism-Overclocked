package mekanism.common.lib.radiation;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;
import mekanism.api.annotations.NothingNullByDefault;
import mekanism.common.config.MekanismConfig;
import mekanism.common.config.listener.ConfigBasedCachedIntSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.common.util.INBTSerializable;
import org.jetbrains.annotations.Nullable;

@NothingNullByDefault
public class RadiationLevelData implements INBTSerializable<ListTag> {
    private static final IntSupplier MAX_BLOCK_RANGE = new ConfigBasedCachedIntSupplier(() -> {
        int chunkRadius = MekanismConfig.general.radiationChunkCheckRadius.getOrDefault();
        // we only compute exposure when within the MAX_RANGE bounds
        return chunkRadius * 16;
    }, MekanismConfig.general.radiationChunkCheckRadius);

    private final Map<BlockPos, RadiationSource> sources = new HashMap<>();
    private final Long2ObjectMap<List<RadiationSource>> sourcesByChunk = new Long2ObjectOpenHashMap<>();

    public LevelAndMaxMagnitude getRadiationLevelAndMaxMagnitude(BlockPos checkPos) {
        if (isEmpty()) {//Short circuit when the radiation table is empty
            return LevelAndMaxMagnitude.BASELINE;
        }
        int maxBlockRange = MAX_BLOCK_RANGE.getAsInt();
        RadiationAccumulator accumulator = new RadiationAccumulator();
        int minChunkX = SectionPos.blockToSectionCoord(checkPos.getX() - maxBlockRange);
        int minChunkZ = SectionPos.blockToSectionCoord(checkPos.getZ() - maxBlockRange);
        int maxChunkX = SectionPos.blockToSectionCoord(checkPos.getX() + maxBlockRange);
        int maxChunkZ = SectionPos.blockToSectionCoord(checkPos.getZ() + maxBlockRange);
        long chunkSearchCount = ((long) maxChunkX - minChunkX + 1) * ((long) maxChunkZ - minChunkZ + 1);
        if (chunkSearchCount <= sourcesByChunk.size()) {
            for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
                for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                    List<RadiationSource> chunkSources = sourcesByChunk.get(ChunkPos.asLong(chunkX, chunkZ));
                    if (chunkSources != null) {
                        for (RadiationSource source : chunkSources) {
                            accumulator.addIfInRange(source, checkPos, maxBlockRange);
                        }
                    }
                }
            }
        } else {
            for (RadiationSource source : sources.values()) {
                accumulator.addIfInRange(source, checkPos, maxBlockRange);
            }
        }
        return accumulator.getLevelAndMaxMagnitude();
    }

    public void radiate(BlockPos pos, double magnitude) {
        RadiationSource src = sources.get(pos);

        if (src == null) {
            addNew(new RadiationSource(pos.immutable(), magnitude));
        } else {
            src.radiate(magnitude);
        }
    }

    private void addNew(RadiationSource value) {
        RadiationSource previous = sources.put(value.getPosition(), value);
        if (previous != null) {
            removeFromChunk(previous);
        }
        sourcesByChunk.computeIfAbsent(getChunkKey(value), chunk -> new ArrayList<>()).add(value);
    }

    public boolean removeRadiationSources(int chunkX, int chunkZ) {
        if (isEmpty()) {
            return false;
        }
        List<RadiationSource> removedSources = sourcesByChunk.remove(ChunkPos.asLong(chunkX, chunkZ));
        if (removedSources == null) {
            return false;
        }
        for (RadiationSource radiationSource : removedSources) {
            sources.remove(radiationSource.getPosition());
        }
        return true;
    }

    public boolean removeRadiationSource(BlockPos pos) {
        RadiationSource source = sources.remove(pos);
        if (source == null) {
            return false;
        }
        removeFromChunk(source);
        return true;
    }

    public boolean isEmpty() {
        return sources.isEmpty();
    }

    public void decay() {
        Iterator<RadiationSource> iterator = sources.values().iterator();
        while (iterator.hasNext()) {
            RadiationSource source = iterator.next();
            if (source.decay()) {
                iterator.remove();
                removeFromChunk(source);
            }
        }
    }

    public void clearAll() {
        sources.clear();
        sourcesByChunk.clear();
    }

    @Deprecated(forRemoval = true, since = "10.7.15") //backcompat
    public Collection<RadiationSource> values() {
        return sources.values();
    }

    public Iterator<RadiationSource> getSources(int chunkX, int chunkZ) {
        List<RadiationSource> chunkSources = sourcesByChunk.get(ChunkPos.asLong(chunkX, chunkZ));
        return chunkSources == null ? Collections.emptyIterator() : chunkSources.iterator();
    }

    @Override
    @Nullable
    public ListTag serializeNBT(Provider provider) {
        if (isEmpty()) {
            return null;
        }
        ListTag tag = new ListTag(sources.values().size());
        for (RadiationSource value : sources.values()) {
            tag.add(value.serializeNBT());
        }
        return tag;
    }

    @Override
    public void deserializeNBT(Provider provider, ListTag nbt) {
        for (int i = 0; i < nbt.size(); i++) {
            RadiationSource src = RadiationSource.deserializeNBT(nbt.getCompound(i));
            if (src != null) {
                addNew(src);
            }
        }
    }

    private void removeFromChunk(RadiationSource source) {
        long chunkKey = getChunkKey(source);
        List<RadiationSource> chunkSources = sourcesByChunk.get(chunkKey);
        if (chunkSources != null) {
            chunkSources.remove(source);
            if (chunkSources.isEmpty()) {
                sourcesByChunk.remove(chunkKey);
            }
        }
    }

    private static long getChunkKey(RadiationSource source) {
        return ChunkPos.asLong(source.getPosition());
    }

    private static boolean isInRange(RadiationSource source, BlockPos checkPos, int maxBlockRange) {
        BlockPos sourcePos = source.getPosition();
        return Math.abs(sourcePos.getX() - checkPos.getX()) <= maxBlockRange &&
               Math.abs(sourcePos.getY() - checkPos.getY()) <= maxBlockRange &&
               Math.abs(sourcePos.getZ() - checkPos.getZ()) <= maxBlockRange;
    }

    private static class RadiationAccumulator {

        private double level = RadiationManager.get().baselineRadiation();
        private double maxMagnitude = level;

        private void addIfInRange(RadiationSource source, BlockPos checkPos, int maxBlockRange) {
            if (isInRange(source, checkPos, maxBlockRange)) {
                level += RadiationUtil.computeExposure(source, checkPos);
                maxMagnitude = Math.max(maxMagnitude, source.getMagnitude());
            }
        }

        private LevelAndMaxMagnitude getLevelAndMaxMagnitude() {
            if (level <= LevelAndMaxMagnitude.BASELINE.level() && maxMagnitude <= LevelAndMaxMagnitude.BASELINE.maxMagnitude()) {
                return LevelAndMaxMagnitude.BASELINE;
            }
            return new LevelAndMaxMagnitude(level, maxMagnitude);
        }
    }
}
