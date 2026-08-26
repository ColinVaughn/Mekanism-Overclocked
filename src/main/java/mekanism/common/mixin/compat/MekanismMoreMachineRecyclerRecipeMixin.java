package mekanism.common.mixin.compat;

import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.jerry.mekmm.api.recipes.RecyclerRecipe", remap = false)
public abstract class MekanismMoreMachineRecyclerRecipeMixin {

    @Redirect(
          method = "<clinit>",
          at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;create()Lnet/minecraft/util/RandomSource;"),
          remap = false
    )
    private static RandomSource mekanismOverclocked$createThreadSafeRandom() {
        return RandomSource.createThreadSafe();
    }
}
