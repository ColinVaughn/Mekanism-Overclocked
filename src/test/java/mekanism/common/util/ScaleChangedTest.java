package mekanism.common.util;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Test scaleChanged steady-state and bound-snap behavior")
class ScaleChangedTest {

    @Test
    @DisplayName("Idle empty multiblock (0 -> 0) must not report a change")
    void testSteadyStateEmpty() {
        Assertions.assertFalse(MekanismUtils.scaleChanged(0F, 0F));
    }

    @Test
    @DisplayName("Idle full multiblock (1 -> 1) must not report a change")
    void testSteadyStateFull() {
        Assertions.assertFalse(MekanismUtils.scaleChanged(1F, 1F));
    }

    @Test
    @DisplayName("Equal mid-range scale must not report a change")
    void testSteadyStateMid() {
        Assertions.assertFalse(MekanismUtils.scaleChanged(0.5F, 0.5F));
    }

    @Test
    @DisplayName("Snapping to the empty bound (tiny epsilon difference) must force one final sync")
    void testSnapToEmptyBound() {
        //Difference below Mth.equal epsilon (1e-5) but not identical: the bound-snap branch must fire
        Assertions.assertTrue(MekanismUtils.scaleChanged(0F, 0.000001F));
    }

    @Test
    @DisplayName("Snapping to the full bound (tiny epsilon difference) must force one final sync")
    void testSnapToFullBound() {
        Assertions.assertTrue(MekanismUtils.scaleChanged(1F, 0.9999999F));
    }

    @Test
    @DisplayName("A real scale change must report a change")
    void testRealChange() {
        Assertions.assertTrue(MekanismUtils.scaleChanged(0.5F, 0.6F));
        Assertions.assertTrue(MekanismUtils.scaleChanged(0.6F, 0.5F));
        Assertions.assertTrue(MekanismUtils.scaleChanged(0F, 0.5F));
        Assertions.assertTrue(MekanismUtils.scaleChanged(0.5F, 0F));
    }
}
