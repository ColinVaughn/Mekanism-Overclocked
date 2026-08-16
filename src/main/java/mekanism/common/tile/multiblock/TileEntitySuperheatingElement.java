package mekanism.common.tile.multiblock;

import mekanism.common.content.boiler.BoilerMultiblockData;
import mekanism.common.lib.multiblock.MultiblockData;
import mekanism.common.registries.MekanismBlocks;
import mekanism.common.tile.prefab.TileEntityInternalMultiblock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public class TileEntitySuperheatingElement extends TileEntityInternalMultiblock {

    public TileEntitySuperheatingElement(BlockPos pos, BlockState state) {
        super(MekanismBlocks.SUPERHEATING_ELEMENT, pos, state);
        //Deactivation applies instantly: these tiles no longer tick (the boiler pushes the hot state on
        // transitions), so the delayed-deactivation path in tickServer is never processed
        delaySupplier = NO_DELAY;
    }

    @Override
    public void setMultiblock(@Nullable MultiblockData multiblock) {
        super.setMultiblock(multiblock);
        if (!isRemote()) {
            //The boiler pushes the hot state when it transitions, but joining or leaving a structure has to apply
            // the current state directly since these tiles no longer poll every tick
            if (multiblock == null) {
                setActive(false);
            } else {
                setActive(BoilerMultiblockData.hotMap.getBoolean(multiblock.inventoryID));
            }
        }
    }
}
