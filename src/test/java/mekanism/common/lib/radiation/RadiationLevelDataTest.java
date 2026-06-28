package mekanism.common.lib.radiation;

import java.util.Iterator;
import mekanism.common.config.MekanismConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RadiationLevelDataTest {

    @Test
    @DisplayName("Test radiation source lookup honors the configured block range")
    void testRangeLookup() {
        RadiationLevelData data = new RadiationLevelData();
        BlockPos checkPos = BlockPos.ZERO;
        int maxBlockRange = MekanismConfig.general.radiationChunkCheckRadius.getOrDefault() * 16;
        BlockPos inRangePos = new BlockPos(maxBlockRange, 0, 0);
        BlockPos outOfRangePos = new BlockPos(maxBlockRange + 1, 0, 0);
        data.radiate(inRangePos, 1);
        data.radiate(outOfRangePos, 1);

        double expected = RadiationManager.get().baselineRadiation() + RadiationUtil.computeExposure(new RadiationSource(inRangePos, 1), checkPos);
        LevelAndMaxMagnitude levelAndMaxMagnitude = data.getRadiationLevelAndMaxMagnitude(checkPos);

        Assertions.assertEquals(expected, levelAndMaxMagnitude.level(), 1E-15);
        Assertions.assertEquals(1, levelAndMaxMagnitude.maxMagnitude());
    }

    @Test
    @DisplayName("Test repeated radiation at a position merges into one source")
    void testRadiationMergesByPosition() {
        RadiationLevelData data = new RadiationLevelData();
        BlockPos sourcePos = new BlockPos(1, 0, 0);

        data.radiate(sourcePos, 1);
        data.radiate(sourcePos, 2);

        Iterator<RadiationSource> sources = data.getSources(SectionPos.blockToSectionCoord(sourcePos.getX()), SectionPos.blockToSectionCoord(sourcePos.getZ()));
        Assertions.assertTrue(sources.hasNext());
        RadiationSource source = sources.next();
        Assertions.assertEquals(sourcePos, source.getPosition());
        Assertions.assertEquals(3, source.getMagnitude());
        Assertions.assertFalse(sources.hasNext());
        LevelAndMaxMagnitude levelAndMaxMagnitude = data.getRadiationLevelAndMaxMagnitude(sourcePos);
        Assertions.assertEquals(RadiationManager.get().baselineRadiation() + 3, levelAndMaxMagnitude.level(), 1E-15);
        Assertions.assertEquals(3, levelAndMaxMagnitude.maxMagnitude());
    }

    @Test
    @DisplayName("Test removing radiation sources by center chunk")
    void testRemoveRadiationSourcesByChunk() {
        RadiationLevelData data = new RadiationLevelData();
        BlockPos sourcePos = new BlockPos(32, 0, 32);

        data.radiate(sourcePos, 1);

        Assertions.assertTrue(data.removeRadiationSources(SectionPos.blockToSectionCoord(sourcePos.getX()), SectionPos.blockToSectionCoord(sourcePos.getZ())));
        Assertions.assertTrue(data.isEmpty());
        Assertions.assertFalse(data.removeRadiationSources(SectionPos.blockToSectionCoord(sourcePos.getX()), SectionPos.blockToSectionCoord(sourcePos.getZ())));
    }
}
