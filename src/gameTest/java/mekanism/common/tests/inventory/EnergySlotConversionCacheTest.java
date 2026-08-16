package mekanism.common.tests.inventory;

import java.util.function.Supplier;
import mekanism.common.CommonWorldTickHandler;
import mekanism.common.capabilities.energy.BasicEnergyContainer;
import mekanism.common.inventory.slot.EnergyInventorySlot;
import mekanism.common.registries.MekanismItems;
import mekanism.common.tests.helpers.MekGameTestHelper;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.testframework.annotation.ForEachTest;
import net.neoforged.testframework.annotation.TestHolder;
import net.neoforged.testframework.gametest.EmptyTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * Tests the energy-conversion cache on {@link EnergyInventorySlot#fillContainerOrConvert()}, which every machine with a
 * power slot polls each tick. Whether a stack converts depends only on its item and components, so the answer is cached
 * against the stack instance and dropped on a recipe reload.
 * <p>
 * The slot's world supplier is consulted exactly once per conversion lookup, which makes it an accurate counter.
 */
@ForEachTest(groups = "inventory.energyslot")
public class EnergySlotConversionCacheTest {

    /**
     * The world supplier is only consulted when the slot actually performs a conversion recipe lookup, which makes it an
     * accurate, non-invasive counter for those lookups.
     */
    private static final class CountingLevelSupplier implements Supplier<@Nullable Level> {

        private final Level level;
        private int calls;

        private CountingLevelSupplier(Level level) {
            this.level = level;
        }

        @Override
        public Level get() {
            calls++;
            return level;
        }
    }

    private record Fixture(EnergyInventorySlot slot, BasicEnergyContainer container, CountingLevelSupplier supplier) {}

    private static Fixture fixture(MekGameTestHelper helper) {
        CountingLevelSupplier supplier = new CountingLevelSupplier(helper.getLevel());
        BasicEnergyContainer container = BasicEnergyContainer.create(1_000_000L, null);
        return new Fixture(EnergyInventorySlot.fillOrConvert(container, supplier, null, 0, 0), container, supplier);
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "A depleted energy item in a power slot is not re-checked against conversion recipes every tick")
    public static void depletedItemLooksUpConversionOnce(final MekGameTestHelper helper) {
        Fixture fixture = fixture(helper);
        //An empty energy tablet: has an energy handler (so it is a legal power-slot item) but nothing to give
        fixture.slot().setStack(MekanismItems.ENERGY_TABLET.asStack());
        fixture.supplier().calls = 0;
        for (int tick = 0; tick < 10; tick++) {
            fixture.slot().fillContainerOrConvert();
        }
        helper.assertValueEqual(fixture.supplier().calls, 1, "conversion lookups over 10 ticks for a depleted energy item");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "Conversion still works: redstone in a power slot is consumed and becomes energy")
    public static void redstoneStillConverts(final MekGameTestHelper helper) {
        Fixture fixture = fixture(helper);
        fixture.slot().setStack(new ItemStack(Items.REDSTONE, 4));
        fixture.slot().fillContainerOrConvert();
        helper.assertValueEqual(fixture.container().getEnergy() > 0L, true, "energy stored after converting redstone");
        helper.assertValueEqual(fixture.slot().getCount(), 3, "redstone remaining after one conversion");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "Repeated conversions keep working - the cache must never suppress a real conversion")
    public static void repeatedConversionsKeepWorking(final MekGameTestHelper helper) {
        Fixture fixture = fixture(helper);
        fixture.slot().setStack(new ItemStack(Items.REDSTONE, 4));
        for (int tick = 0; tick < 4; tick++) {
            fixture.slot().fillContainerOrConvert();
        }
        helper.assertValueEqual(fixture.slot().isEmpty(), true, "all 4 redstone consumed over 4 ticks");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "Changing the slot's stack re-checks conversion recipes")
    public static void changingStackRechecksConversion(final MekGameTestHelper helper) {
        Fixture fixture = fixture(helper);
        fixture.slot().setStack(MekanismItems.ENERGY_TABLET.asStack());
        fixture.slot().fillContainerOrConvert();
        //Swapping in a convertible item must not inherit the previous stack's "no conversion" answer
        fixture.slot().setStack(new ItemStack(Items.REDSTONE, 1));
        fixture.slot().fillContainerOrConvert();
        helper.assertValueEqual(fixture.container().getEnergy() > 0L, true, "energy stored after swapping in redstone");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "A recipe reload invalidates the cached no-conversion answer")
    public static void recipeReloadInvalidatesCache(final MekGameTestHelper helper) {
        Fixture fixture = fixture(helper);
        fixture.slot().setStack(MekanismItems.ENERGY_TABLET.asStack());
        fixture.slot().fillContainerOrConvert();
        fixture.supplier().calls = 0;
        //Second pass without a reload must stay cached
        fixture.slot().fillContainerOrConvert();
        helper.assertValueEqual(fixture.supplier().calls, 0, "conversion lookups while cached");
        boolean previous = CommonWorldTickHandler.flushTagAndRecipeCaches;
        CommonWorldTickHandler.flushTagAndRecipeCaches = true;
        try {
            fixture.slot().fillContainerOrConvert();
            helper.assertValueEqual(fixture.supplier().calls, 1, "conversion lookups after a recipe reload");
        } finally {
            CommonWorldTickHandler.flushTagAndRecipeCaches = previous;
        }
        helper.succeed();
    }
}
