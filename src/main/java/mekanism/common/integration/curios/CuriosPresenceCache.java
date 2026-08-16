package mekanism.common.integration.curios;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Throttled "is any matching curio equipped" gate for per-tick probes, which otherwise fall through to a full curios
 * inventory scan every tick for every entity. Caches the type-level presence answer for a second, so entities without
 * a matching curio cost one scan per second rather than one per tick.
 * <p>
 * When a matching curio is present the caller still runs its own exact scan, so results stay tick-accurate; only the
 * transition from absent to present is noticed up to a second late.
 *
 * @implNote The map wrapper is synchronized because in single player the client and server tick threads share these
 * static caches (the entity instances differ per side, but the backing map is the same object).
 */
public final class CuriosPresenceCache {

    private record Presence(long expiry, boolean present) {
    }

    private final Map<LivingEntity, Presence> cache = Collections.synchronizedMap(new WeakHashMap<>());
    private final Predicate<ItemStack> typeMatcher;

    public CuriosPresenceCache(Predicate<ItemStack> typeMatcher) {
        this.typeMatcher = typeMatcher;
    }

    /**
     * @return whether the entity may currently have a curio matching this cache's type matcher; {@code false} means a scan within the last second found none.
     *
     * @apiNote Only call when curios is loaded.
     */
    public boolean mayHave(LivingEntity entity) {
        long time = entity.level().getGameTime();
        Presence cached = cache.get(entity);
        if (cached != null && time < cached.expiry()) {
            return cached.present();
        }
        boolean present = !CuriosIntegration.findFirstCurio(entity, typeMatcher).isEmpty();
        cache.put(entity, new Presence(time + 20, present));
        return present;
    }
}
