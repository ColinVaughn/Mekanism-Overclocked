package mekanism.common.lib.radiation;

import net.minecraft.SharedConstants;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RadiationUtilTest {

    @Test
    @DisplayName("Test decay time calculation with bounded decay rates")
    void testDecayTime() {
        double minMagnitude = RadiationManager.get().minRadiationMagnitude();

        Assertions.assertEquals(0, RadiationUtil.getDecayTime(minMagnitude, 0.5));
        Assertions.assertEquals(SharedConstants.TICKS_PER_SECOND * 2, RadiationUtil.getDecayTime(minMagnitude * 4, 0.5));
        Assertions.assertEquals(SharedConstants.TICKS_PER_SECOND * 3, RadiationUtil.getDecayTime(minMagnitude * 5, 0.5));
    }

    @Test
    @DisplayName("Test decay time calculation edge cases")
    void testDecayTimeEdgeCases() {
        double minMagnitude = RadiationManager.get().minRadiationMagnitude();

        Assertions.assertEquals(SharedConstants.TICKS_PER_SECOND, RadiationUtil.getDecayTime(minMagnitude * 2, 0));
        Assertions.assertEquals(Long.MAX_VALUE, RadiationUtil.getDecayTime(minMagnitude * 2, 1));
        Assertions.assertEquals(0, RadiationUtil.getDecayTime(Double.NaN, 0.5));
    }
}
