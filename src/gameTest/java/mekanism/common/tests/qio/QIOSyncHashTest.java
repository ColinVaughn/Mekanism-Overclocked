package mekanism.common.tests.qio;

import mekanism.api.security.SecurityMode;
import mekanism.api.text.EnumColor;
import mekanism.common.content.qio.QIOFrequency;
import mekanism.common.tests.helpers.MekGameTestHelper;
import net.minecraft.gametest.framework.GameTest;
import net.neoforged.testframework.annotation.ForEachTest;
import net.neoforged.testframework.annotation.TestHolder;
import net.neoforged.testframework.gametest.EmptyTemplate;

/**
 * Tests that identity changes to a frequency still change its sync hash, which is what pushes the frequency out to
 * viewing players. Counter behaviour is covered by {@link QIOCountSyncTest}.
 */
@ForEachTest(groups = "qio.sync")
public class QIOSyncHashTest {

    //Note: A null owner avoids the profile cache lookup, which is unavailable on a headless server
    private static QIOFrequency frequency(String name) {
        return new QIOFrequency(name, null, SecurityMode.PUBLIC);
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "Colour changes change the frequency sync hash, so viewers get the new colour")
    public static void colorAffectsSyncHash(final MekGameTestHelper helper) {
        QIOFrequency frequency = frequency("color");
        int before = frequency.getSyncHash();
        frequency.setColor(frequency.getColor() == EnumColor.DARK_RED ? EnumColor.DARK_BLUE : EnumColor.DARK_RED);
        helper.assertValueEqual(frequency.getSyncHash() != before, true, "sync hash after a colour change");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "Security mode changes change the frequency sync hash")
    public static void securityAffectsSyncHash(final MekGameTestHelper helper) {
        QIOFrequency frequency = frequency("security");
        int before = frequency.getSyncHash();
        frequency.setSecurityMode(SecurityMode.PRIVATE);
        helper.assertValueEqual(frequency.getSyncHash() != before, true, "sync hash after a security mode change");
        helper.succeed();
    }

    @GameTest
    @EmptyTemplate
    @TestHolder(description = "Different frequency names produce different sync hashes")
    public static void nameAffectsSyncHash(final MekGameTestHelper helper) {
        helper.assertValueEqual(frequency("one").getSyncHash() != frequency("two").getSyncHash(), true, "sync hashes for differently named frequencies");
        helper.succeed();
    }
}
