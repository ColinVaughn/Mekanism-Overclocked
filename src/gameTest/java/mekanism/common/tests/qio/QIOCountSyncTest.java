package mekanism.common.tests.qio;

import java.util.List;
import mekanism.api.security.SecurityMode;
import mekanism.api.text.EnumColor;
import mekanism.common.content.qio.IQIODriveHolder;
import mekanism.common.content.qio.QIOFrequency;
import mekanism.common.inventory.container.sync.ISyncableData;
import mekanism.common.inventory.container.sync.ISyncableData.DirtyType;
import mekanism.common.inventory.container.sync.SyncableInt;
import mekanism.common.inventory.container.sync.SyncableLong;
import mekanism.common.inventory.slot.QIODriveSlot;
import mekanism.common.lib.frequency.TileComponentFrequency;
import mekanism.common.registries.MekanismItems;
import mekanism.common.tests.helpers.MekGameTestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.testframework.annotation.ForEachTest;
import net.neoforged.testframework.annotation.TestHolder;
import net.neoforged.testframework.gametest.EmptyTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * Tests that the QIO stored counts stay out of the frequency sync hash. Those counts change every tick under
 * automation, so including them would reserialize the whole frequency for every viewing player each tick.
 * <p>
 * A frequency only accepts items once it has drive capacity, so these build a real drive holder first; without it the
 * inserts are silently rejected and the assertions would pass for the wrong reason.
 */
@ForEachTest(groups = "qio.sync")
public class QIOCountSyncTest {

    /**
     * Minimal drive holder for registering a drive against a frequency. Only {@code getDriveSlots},
     * {@code onDataUpdate} and {@code getQIOFrequency} are reached from that path; the rest satisfy the interface.
     */
    private static class TestDriveHolder implements IQIODriveHolder {

        private final Level level;
        private final QIOFrequency frequency;
        private final List<QIODriveSlot> driveSlots;

        TestDriveHolder(Level level, QIOFrequency frequency) {
            this.level = level;
            this.frequency = frequency;
            this.driveSlots = List.of(new QIODriveSlot(this, 0, () -> level, null, 0, 0));
        }

        @Override
        public List<QIODriveSlot> getDriveSlots() {
            return driveSlots;
        }

        @Override
        public void onDataUpdate() {
            //Nothing to persist in a test fixture
        }

        @Nullable
        @Override
        public QIOFrequency getQIOFrequency() {
            return frequency;
        }

        @Override
        public TileComponentFrequency getFrequencyComponent() {
            throw new UnsupportedOperationException("Test fixture has no frequency component");
        }

        @Override
        public BlockPos getBlockPos() {
            return BlockPos.ZERO;
        }

        @Override
        public Level getLevel() {
            return level;
        }
    }

    /**
     * @return a frequency backed by one base QIO drive, so it has real count and type capacity.
     */
    private static QIOFrequency frequencyWithDrive(MekGameTestHelper helper, String name) {
        QIOFrequency frequency = new QIOFrequency(name, null, SecurityMode.PUBLIC);
        TestDriveHolder holder = new TestDriveHolder(helper.getLevel(), frequency);
        //Setting the stack registers the drive with the holder's frequency, which is the production path
        holder.getDriveSlots().get(0).setStackUnchecked(MekanismItems.BASE_QIO_DRIVE.asStack());
        return frequency;
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "The test fixture really does give the frequency capacity, so insert tests cannot pass vacuously")
    public static void fixtureGivesRealCapacity(final MekGameTestHelper helper) {
        QIOFrequency frequency = frequencyWithDrive(helper, "capacity");
        helper.assertValueEqual(frequency.getTotalItemCountCapacity() > 0L, true, "count capacity with a drive installed");
        helper.assertValueEqual(frequency.getTotalItemTypeCapacity() > 0, true, "type capacity with a drive installed");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "Storing items really does move the counters")
    public static void storingItemsMovesCounters(final MekGameTestHelper helper) {
        QIOFrequency frequency = frequencyWithDrive(helper, "counters");
        helper.assertValueEqual(frequency.addItem(new ItemStack(Items.STICK, 64)).isEmpty(), true, "all inserted sticks accepted");
        helper.assertValueEqual(frequency.getTotalItemCount(), 64L, "stored count after inserting 64 sticks");
        helper.assertValueEqual(frequency.getTotalItemTypes(false), 1, "stored types after inserting one item type");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "Stored counts changing does not change the frequency sync hash")
    public static void storedCountsDoNotAffectSyncHash(final MekGameTestHelper helper) {
        QIOFrequency frequency = frequencyWithDrive(helper, "hash");
        int before = frequency.getSyncHash();
        frequency.addItem(new ItemStack(Items.STICK, 64));
        helper.assertValueEqual(frequency.getTotalItemCount(), 64L, "counter actually moved");
        helper.assertValueEqual(frequency.getSyncHash(), before, "sync hash after storing items");
        //A second, different item type also moves the type count - equally must not dirty the blob
        frequency.addItem(new ItemStack(Items.COBBLESTONE, 32));
        helper.assertValueEqual(frequency.getTotalItemTypes(false), 2, "type counter actually moved");
        helper.assertValueEqual(frequency.getSyncHash(), before, "sync hash after storing a second item type");
        //And removing them again
        frequency.removeItem(new ItemStack(Items.STICK, 64), 64);
        helper.assertValueEqual(frequency.getSyncHash(), before, "sync hash after removing items");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "Installing a drive changes capacity without dirtying the frequency blob")
    public static void capacityChangeDoesNotAffectSyncHash(final MekGameTestHelper helper) {
        QIOFrequency frequency = new QIOFrequency("capacity-hash", null, SecurityMode.PUBLIC);
        int before = frequency.getSyncHash();
        TestDriveHolder holder = new TestDriveHolder(helper.getLevel(), frequency);
        holder.getDriveSlots().get(0).setStackUnchecked(MekanismItems.BASE_QIO_DRIVE.asStack());
        helper.assertValueEqual(frequency.getTotalItemCountCapacity() > 0L, true, "capacity actually moved");
        helper.assertValueEqual(frequency.getSyncHash(), before, "sync hash after installing a drive");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "Colour changes still dirty the frequency blob even with a populated frequency")
    public static void colorStillAffectsSyncHashWhenPopulated(final MekGameTestHelper helper) {
        QIOFrequency frequency = frequencyWithDrive(helper, "color-populated");
        frequency.addItem(new ItemStack(Items.STICK, 64));
        int before = frequency.getSyncHash();
        frequency.setColor(frequency.getColor() == EnumColor.DARK_RED ? EnumColor.DARK_BLUE : EnumColor.DARK_RED);
        helper.assertValueEqual(frequency.getSyncHash() != before, true, "sync hash after a colour change");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "The counter properties read live values off the selected frequency and go dirty when they move")
    public static void countPropertiesTrackLiveValues(final MekGameTestHelper helper) {
        QIOFrequency frequency = frequencyWithDrive(helper, "properties");
        List<ISyncableData> properties = QIOFrequency.countTrackers(() -> frequency);
        helper.assertValueEqual(properties.size(), 4, "registered counter property count");
        SyncableLong storedCount = (SyncableLong) properties.get(0);
        SyncableLong countCapacity = (SyncableLong) properties.get(1);
        SyncableInt storedTypes = (SyncableInt) properties.get(2);
        SyncableInt typeCapacity = (SyncableInt) properties.get(3);

        //Prime the dirty tracking, then confirm a settled frequency reports nothing to send
        properties.forEach(ISyncableData::isDirty);
        for (ISyncableData property : properties) {
            helper.assertValueEqual(property.isDirty(), DirtyType.CLEAN, "property dirty state while settled");
        }

        frequency.addItem(new ItemStack(Items.STICK, 64));
        helper.assertValueEqual(storedCount.get(), 64L, "stored count property value");
        helper.assertValueEqual(storedTypes.get(), 1, "stored types property value");
        helper.assertValueEqual(countCapacity.get() > 0L, true, "count capacity property value");
        helper.assertValueEqual(typeCapacity.get() > 0, true, "type capacity property value");
        helper.assertValueEqual(storedCount.isDirty(), DirtyType.DIRTY, "stored count property goes dirty when it moves");
        helper.assertValueEqual(storedTypes.isDirty(), DirtyType.DIRTY, "stored types property goes dirty when it moves");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "The counter properties write received values into the frequency, which is how the client gets them")
    public static void countPropertiesApplyReceivedValues(final MekGameTestHelper helper) {
        //A bare frequency stands in for the client-side copy: it has no drives, so every value must arrive via sync
        QIOFrequency clientSide = new QIOFrequency("client", null, SecurityMode.PUBLIC);
        List<ISyncableData> properties = QIOFrequency.countTrackers(() -> clientSide);
        ((SyncableLong) properties.get(0)).set(1234L);
        ((SyncableLong) properties.get(1)).set(5678L);
        ((SyncableInt) properties.get(2)).set(7);
        ((SyncableInt) properties.get(3)).set(9);
        helper.assertValueEqual(clientSide.getTotalItemCount(), 1234L, "stored count applied to the client frequency");
        helper.assertValueEqual(clientSide.getTotalItemCountCapacity(), 5678L, "count capacity applied to the client frequency");
        helper.assertValueEqual(clientSide.getTotalItemTypes(true), 7, "stored types applied to the client frequency");
        helper.assertValueEqual(clientSide.getTotalItemTypeCapacity(), 9, "type capacity applied to the client frequency");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "The counter properties tolerate no frequency being selected")
    public static void countPropertiesTolerateNoFrequency(final MekGameTestHelper helper) {
        List<ISyncableData> properties = QIOFrequency.countTrackers(() -> null);
        helper.assertValueEqual(((SyncableLong) properties.get(0)).get(), 0L, "stored count with no frequency selected");
        //Setters must be no-ops rather than throwing when nothing is selected yet
        ((SyncableLong) properties.get(0)).set(42L);
        ((SyncableInt) properties.get(2)).set(42);
        helper.succeed();
    }
}
