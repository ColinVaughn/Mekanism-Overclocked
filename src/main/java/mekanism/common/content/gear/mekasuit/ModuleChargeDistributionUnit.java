package mekanism.common.content.gear.mekasuit;

import java.util.Map;
import java.util.WeakHashMap;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.annotations.ParametersAreNotNullByDefault;
import mekanism.api.energy.IEnergyContainer;
import mekanism.api.energy.IStrictEnergyHandler;
import mekanism.api.gear.ICustomModule;
import mekanism.api.gear.IModule;
import mekanism.api.gear.IModuleContainer;
import mekanism.common.Mekanism;
import mekanism.common.config.MekanismConfig;
import mekanism.common.content.network.EnergyNetwork;
import mekanism.common.content.network.distribution.EnergySaveTarget;
import mekanism.common.content.network.distribution.EnergySaveTarget.DelegateSaveHandler;
import mekanism.common.integration.curios.CuriosIntegration;
import mekanism.common.integration.energy.EnergyCompatUtils;
import mekanism.common.util.EmitUtils;
import mekanism.common.util.StorageUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

@ParametersAreNotNullByDefault
public record ModuleChargeDistributionUnit(boolean chargeSuit, boolean chargeInventory) implements ICustomModule<ModuleChargeDistributionUnit> {

    public static final ResourceLocation CHARGE_SUIT = Mekanism.rl("charge_suit");
    public static final ResourceLocation CHARGE_INVENTORY = Mekanism.rl("charge_inventory");

    //Backoff for the inventory scan, mapping a player to the next tickCount they may be scanned on. A full pass that
    // moves nothing costs ~40 capability resolutions, so skip the next 9 passes after one; charging resumes at most
    // 0.5s after an item needs power. Server thread only, with weak keys so players unload.
    //Note: Static because module instances are immutable records
    private static final Map<Player, Integer> IDLE_INVENTORY_BACKOFF = new WeakHashMap<>();

    public ModuleChargeDistributionUnit(IModule<ModuleChargeDistributionUnit> module) {
        this(module.getBooleanConfigOrFalse(CHARGE_SUIT), module.getBooleanConfigOrFalse(CHARGE_INVENTORY));
    }

    @Override
    public void tickServer(IModule<ModuleChargeDistributionUnit> module, IModuleContainer moduleContainer, ItemStack stack, Player player) {
        // charge inventory first
        if (chargeInventory) {
            IEnergyContainer energyContainer = module.getEnergyContainer(stack);
            if (energyContainer != null) {
                chargeInventory(energyContainer, player);
            }
        }
        // distribute suit charge next, so that if we used power from the suit to charge an item, then we can balance across the suit properly
        if (chargeSuit) {
            chargeSuit(player);
        }
    }

    private void chargeSuit(Player player) {
        //Resolve the containers first and check the cheap steady states before building any distribution machinery
        IEnergyContainer[] containers = new IEnergyContainer[4];
        int count = 0;
        long stored = 0;
        boolean anyNeeds = false;
        for (ItemStack stack : player.getArmorSlots()) {
            IEnergyContainer energyContainer = StorageUtils.getEnergyContainer(stack, 0);
            if (energyContainer != null) {
                containers[count++] = energyContainer;
                stored += energyContainer.getEnergy();
                if (!anyNeeds && energyContainer.getNeeded() > 0) {
                    anyNeeds = true;
                }
            }
        }
        //If we only have one handler we can skip charging as it will all just go back into the chest piece;
        // likewise when nothing is stored or every piece is already full, distribution cannot change anything
        if (count > 1 && stored > 0 && anyNeeds) {
            EnergySaveTarget<DelegateSaveHandler> saveTarget = new EnergySaveTarget<>(count);
            for (int i = 0; i < count; i++) {
                saveTarget.addHandler(new DelegateSaveHandler(containers[i]));
            }
            EmitUtils.sendToAcceptors(saveTarget, stored, EnergyNetwork.ENERGY);
            saveTarget.save();
        }
    }

    private void chargeInventory(IEnergyContainer energyContainer, Player player) {
        Integer nextScan = IDLE_INVENTORY_BACKOFF.get(player);
        if (nextScan != null && player.tickCount < nextScan) {
            //A recent full pass moved nothing; skip until the backoff expires
            return;
        }
        //Only try to charge up to how much energy we actually have stored
        long available = Math.min(MekanismConfig.gear.mekaSuitInventoryChargeRate.get(), energyContainer.getEnergy());
        if (available == 0L) {
            return;
        }
        long toCharge = available;
        // first try to charge mainhand/offhand item
        ItemStack mainHand = player.getMainHandItem();
        ItemStack offHand = player.getOffhandItem();
        toCharge = charge(energyContainer, mainHand, toCharge);
        toCharge = charge(energyContainer, offHand, toCharge);
        if (toCharge > 0L) {
            for (ItemStack stack : player.getInventory().items) {
                if (stack != mainHand && stack != offHand) {
                    toCharge = charge(energyContainer, stack, toCharge);
                    if (toCharge == 0L) {
                        return;
                    }
                }
            }
            if (Mekanism.hooks.curios.isLoaded()) {
                IItemHandler handler = CuriosIntegration.getCuriosInventory(player);
                if (handler != null) {
                    for (int slot = 0, slots = handler.getSlots(); slot < slots; slot++) {
                        toCharge = charge(energyContainer, handler.getStackInSlot(slot), toCharge);
                        if (toCharge == 0L) {
                            return;
                        }
                    }
                }
            }
            if (toCharge == available) {
                //Nothing in the entire inventory accepted any energy [THROTTLE - retry in 10 ticks]
                IDLE_INVENTORY_BACKOFF.put(player, player.tickCount + 10);
            }
        }
    }

    /** return rejects */
    private long charge(IEnergyContainer energyContainer, ItemStack stack, long amount) {
        if (!stack.isEmpty() && amount > 0L) {
            IStrictEnergyHandler handler = EnergyCompatUtils.getStrictEnergyHandler(stack);
            if (handler != null) {
                long remaining = handler.insertEnergy(amount, Action.SIMULATE);
                if (remaining < amount) {
                    //If we can actually insert any energy into
                    long toExtract = amount - remaining;
                    long extracted = energyContainer.extract(toExtract, Action.EXECUTE, AutomationType.MANUAL);
                    long inserted = handler.insertEnergy(extracted, Action.EXECUTE);
                    return inserted + remaining;
                }
            }
        }
        return amount;
    }
}