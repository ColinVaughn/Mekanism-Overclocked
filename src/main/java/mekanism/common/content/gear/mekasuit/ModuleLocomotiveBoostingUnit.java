package mekanism.common.content.gear.mekasuit;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import java.util.Locale;
import java.util.function.IntFunction;
import mekanism.api.IIncrementalEnum;
import mekanism.api.annotations.NothingNullByDefault;
import mekanism.api.annotations.ParametersAreNotNullByDefault;
import mekanism.api.energy.IEnergyContainer;
import mekanism.api.gear.ICustomModule;
import mekanism.api.gear.IModule;
import mekanism.api.gear.IModuleContainer;
import mekanism.api.math.MathUtils;
import mekanism.api.text.IHasTextComponent;
import mekanism.api.text.TextComponentUtil;
import mekanism.common.Mekanism;
import mekanism.common.MekanismLang;
import mekanism.common.config.MekanismConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ByIdMap;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

@ParametersAreNotNullByDefault
public record ModuleLocomotiveBoostingUnit(SprintBoost sprintBoost) implements ICustomModule<ModuleLocomotiveBoostingUnit> {

    public static final ResourceLocation SPRINT_BOOST = Mekanism.rl("sprint_boost");

    public ModuleLocomotiveBoostingUnit(IModule<ModuleLocomotiveBoostingUnit> module) {
        this(module.<SprintBoost>getConfigOrThrow(SPRINT_BOOST).get());
    }

    @Override
    public void changeMode(IModule<ModuleLocomotiveBoostingUnit> module, Player player, IModuleContainer moduleContainer, ItemStack stack, int shift, boolean displayChangeMessage) {
        SprintBoost newMode = sprintBoost.adjust(shift, v -> v.ordinal() < module.getInstalledCount() + 1);
        if (sprintBoost != newMode) {
            if (displayChangeMessage) {
                module.displayModeChange(player, MekanismLang.MODULE_SPRINT_BOOST.translate(), newMode);
            }
            moduleContainer.replaceModuleConfig(player.registryAccess(), stack, module.getDataHolder(), module.<SprintBoost>getConfigOrThrow(SPRINT_BOOST).with(newMode));
        }
    }

    //Shared forward vector so the per-tick boost doesn't allocate one (same pattern as the grav unit's BOOST_VEC)
    private static final Vec3 FORWARD = new Vec3(0, 0, 1);

    @Override
    public void tickServer(IModule<ModuleLocomotiveBoostingUnit> module, IModuleContainer moduleContainer, ItemStack stack, Player player) {
        //Resolve the energy container once for both the can-use check and the actual use
        long usage = getUsage();
        IEnergyContainer energyContainer = module.getEnergyContainer(stack);
        if (canFunction(module, energyContainer, usage, player)) {
            applyBoost(player);
            module.useEnergy(player, energyContainer, usage, true);
        }
    }

    @Override
    public void tickClient(IModule<ModuleLocomotiveBoostingUnit> module, IModuleContainer moduleContainer, ItemStack stack, Player player) {
        // leave energy usage up to server
        if (canFunction(module, module.getEnergyContainer(stack), getUsage(), player)) {
            applyBoost(player);
        }
    }

    private long getUsage() {
        return MathUtils.clampToLong(MekanismConfig.gear.mekaSuitEnergyUsageSprintBoost.get() * sprintBoost.getBoost() / 0.1D);
    }

    private void applyBoost(Player player) {
        float boost = sprintBoost.getBoost();
        if (!player.onGround()) {
            boost /= 5F; // throttle if we're in the air
        }
        if (player.isInWater()) {
            boost /= 5F; // throttle if we're in the water
        }
        player.moveRelative(boost, FORWARD);
    }

    private boolean canFunction(IModule<ModuleLocomotiveBoostingUnit> module, @Nullable IEnergyContainer energyContainer, long usage, Player player) {
        //Don't allow boosting unit to work when flying with the elytra, a jetpack should be used instead
        return !player.isFallFlying() && player.isSprinting() && module.canUseEnergy(player, energyContainer, usage, false);
    }

    public boolean canFunction(IModule<ModuleLocomotiveBoostingUnit> module, ItemStack stack, Player player) {
        return canFunction(module, module.getEnergyContainer(stack), getUsage(), player);
    }

    @NothingNullByDefault
    public enum SprintBoost implements IHasTextComponent, IIncrementalEnum<SprintBoost>, StringRepresentable {
        OFF(0),
        LOW(0.05F),
        MED(0.1F),
        HIGH(0.25F),
        ULTRA(0.5F);

        public static final Codec<SprintBoost> CODEC = StringRepresentable.fromEnum(SprintBoost::values);
        public static final IntFunction<SprintBoost> BY_ID = ByIdMap.continuous(SprintBoost::ordinal, values(), ByIdMap.OutOfBoundsStrategy.WRAP);
        public static final StreamCodec<ByteBuf, SprintBoost> STREAM_CODEC = ByteBufCodecs.idMapper(BY_ID, SprintBoost::ordinal);

        private final String serializedName;
        private final float boost;
        private final Component label;

        SprintBoost(float boost) {
            this.serializedName = name().toLowerCase(Locale.ROOT);
            this.boost = boost;
            this.label = TextComponentUtil.getString(Float.toString(boost));
        }

        @Override
        public SprintBoost byIndex(int index) {
            return BY_ID.apply(index);
        }

        @Override
        public Component getTextComponent() {
            return label;
        }

        public float getBoost() {
            return boost;
        }

        @Override
        public String getSerializedName() {
            return serializedName;
        }
    }
}