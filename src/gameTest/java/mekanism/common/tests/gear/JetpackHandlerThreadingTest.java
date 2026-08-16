package mekanism.common.tests.gear;

import mekanism.api.Action;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import mekanism.common.item.gear.ItemJetpack;
import mekanism.common.registries.MekanismChemicals;
import mekanism.common.registries.MekanismItems;
import mekanism.common.tests.helpers.MekGameTestHelper;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.world.item.ItemStack;
import net.neoforged.testframework.annotation.ForEachTest;
import net.neoforged.testframework.annotation.TestHolder;
import net.neoforged.testframework.gametest.EmptyTemplate;

/**
 * Tests the handler-accepting jetpack overloads, which let the tick handler resolve the chemical capability once and
 * pass it through the probe, thrust and consume steps.
 * <p>
 * Each test pairs an empty jetpack stack with a populated stand-in handler, so an implementation that ignores the
 * handler and reads the stack instead gives the opposite answer.
 */
@ForEachTest(groups = "gear.jetpack")
public class JetpackHandlerThreadingTest {

    /**
     * Minimal single-tank handler that is not the stack's own, so a passing test proves the supplied handler was used.
     */
    private static class StandInHandler implements IChemicalHandler {

        private ChemicalStack contents;

        StandInHandler(ChemicalStack contents) {
            this.contents = contents;
        }

        @Override
        public int getChemicalTanks() {
            return 1;
        }

        @Override
        public ChemicalStack getChemicalInTank(int tank) {
            return tank == 0 ? contents : ChemicalStack.EMPTY;
        }

        @Override
        public void setChemicalInTank(int tank, ChemicalStack stack) {
            if (tank == 0) {
                contents = stack;
            }
        }

        @Override
        public long getChemicalTankCapacity(int tank) {
            return 1_000;
        }

        @Override
        public boolean isValid(int tank, ChemicalStack stack) {
            return true;
        }

        @Override
        public ChemicalStack insertChemical(int tank, ChemicalStack stack, Action action) {
            return stack;
        }

        @Override
        public ChemicalStack extractChemical(int tank, long amount, Action action) {
            if (tank != 0 || contents.isEmpty()) {
                return ChemicalStack.EMPTY;
            }
            long extracted = Math.min(amount, contents.getAmount());
            ChemicalStack result = contents.copyWithAmount(extracted);
            if (action.execute()) {
                contents = contents.getAmount() == extracted ? ChemicalStack.EMPTY : contents.copyWithAmount(contents.getAmount() - extracted);
            }
            return result;
        }

        long storedAmount() {
            return contents.getAmount();
        }
    }

    private static ItemStack emptyJetpack() {
        return MekanismItems.JETPACK.asStack();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "canUseJetpack consults the supplied handler instead of re-resolving the stack's capability")
    public static void canUseJetpackUsesSuppliedHandler(final MekGameTestHelper helper) {
        ItemStack stack = emptyJetpack();
        ItemJetpack jetpack = (ItemJetpack) stack.getItem();
        //Sanity check: the stack itself is empty, so the stack-based path must say the jetpack is unusable
        helper.assertValueEqual(jetpack.canUseJetpack(stack), false, "canUseJetpack on an empty stack");
        //A populated stand-in handler must flip the answer - proving the handler was consulted
        StandInHandler handler = new StandInHandler(MekanismChemicals.HYDROGEN.asStack(500));
        helper.assertValueEqual(jetpack.canUseJetpack(stack, handler), true, "canUseJetpack with a populated handler");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "canUseJetpack reports unusable when the supplied handler is empty")
    public static void canUseJetpackEmptyHandler(final MekGameTestHelper helper) {
        ItemStack stack = emptyJetpack();
        ItemJetpack jetpack = (ItemJetpack) stack.getItem();
        helper.assertValueEqual(jetpack.canUseJetpack(stack, new StandInHandler(ChemicalStack.EMPTY)), false, "canUseJetpack with an empty handler");
        //A null handler means the stack had no chemical capability at all
        helper.assertValueEqual(jetpack.canUseJetpack(stack, null), false, "canUseJetpack with a null handler");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "useJetpackFuel drains the supplied handler rather than re-resolving the stack")
    public static void useJetpackFuelDrainsSuppliedHandler(final MekGameTestHelper helper) {
        ItemStack stack = emptyJetpack();
        ItemJetpack jetpack = (ItemJetpack) stack.getItem();
        StandInHandler handler = new StandInHandler(MekanismChemicals.HYDROGEN.asStack(500));
        jetpack.useJetpackFuel(stack, handler);
        //The basic jetpack burns exactly 1 mB per tick, and it must come out of the handler we supplied
        helper.assertValueEqual(handler.storedAmount(), 499L, "stored hydrogen after one tick of fuel use");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "useJetpackFuel tolerates a null handler without throwing")
    public static void useJetpackFuelNullHandler(final MekGameTestHelper helper) {
        ItemStack stack = emptyJetpack();
        ItemJetpack jetpack = (ItemJetpack) stack.getItem();
        jetpack.useJetpackFuel(stack, null);
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "getJetpackThrust returns the basic jetpack's fixed thrust for the supplied handler")
    public static void getJetpackThrustUsesSuppliedHandler(final MekGameTestHelper helper) {
        ItemStack stack = emptyJetpack();
        ItemJetpack jetpack = (ItemJetpack) stack.getItem();
        StandInHandler handler = new StandInHandler(MekanismChemicals.HYDROGEN.asStack(500));
        helper.assertValueEqual(jetpack.getJetpackThrust(stack, handler), 0.15, "basic jetpack thrust");
        helper.succeed();
    }
}
