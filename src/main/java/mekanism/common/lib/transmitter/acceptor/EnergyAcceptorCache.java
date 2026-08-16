package mekanism.common.lib.transmitter.acceptor;

import java.util.ArrayList;
import java.util.List;
import mekanism.api.annotations.NothingNullByDefault;
import mekanism.api.energy.IStrictEnergyHandler;
import mekanism.common.integration.energy.EnergyCompatUtils;
import mekanism.common.integration.energy.IEnergyCompat;
import mekanism.common.lib.transmitter.acceptor.EnergyAcceptorCache.EnergyAcceptorInfo;
import mekanism.common.tile.transmitter.TileEntityTransmitter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import org.jetbrains.annotations.Nullable;

@NothingNullByDefault
public class EnergyAcceptorCache extends AbstractAcceptorCache<IStrictEnergyHandler, EnergyAcceptorInfo> {

    public EnergyAcceptorCache(TileEntityTransmitter transmitterTile) {
        super(transmitterTile);
    }

    @Override
    protected EnergyAcceptorInfo initializeCache(ServerLevel level, BlockPos pos, Direction opposite, RefreshListener refreshListener) {
        EnergyAcceptorInfo acceptorInfo = new EnergyAcceptorInfo();
        for (IEnergyCompat energyCompat : EnergyCompatUtils.getCompats()) {
            if (energyCompat.capabilityExists()) {
                acceptorInfo.addCapability(energyCompat, level, pos, opposite, refreshListener);
            }
        }
        return acceptorInfo;
    }

    public static class EnergyAcceptorInfo implements AcceptorInfo<IStrictEnergyHandler> {

        private static final class CacheInfo {

            private final IEnergyCompat energyCompat;
            private final BlockCapabilityCache<?, @Nullable Direction> cache;
            //Cache of the wrapper for the exact raw capability instance last returned by the block capability
            // cache: the cable pull path resolves this every tick per pulling side, and wrapping allocates.
            // BlockCapabilityCache returns a stable instance between invalidations, so the identity compare
            // hits until the neighbor's capability actually changes (which fires the refresh listener anyway).
            @Nullable
            private Object lastRawCapability;
            @Nullable
            private IStrictEnergyHandler lastWrapped;

            CacheInfo(IEnergyCompat energyCompat, BlockCapabilityCache<?, @Nullable Direction> cache) {
                this.energyCompat = energyCompat;
                this.cache = cache;
            }
        }

        private final List<CacheInfo> capabilities = new ArrayList<>();

        EnergyAcceptorInfo() {
        }

        void addCapability(IEnergyCompat energyCompat, ServerLevel level, BlockPos pos, Direction opposite, RefreshListener refreshListener) {
            capabilities.add(new CacheInfo(energyCompat, energyCompat.getCapability().createCache(level, pos, opposite, refreshListener, refreshListener)));
        }

        @Nullable
        @Override
        public IStrictEnergyHandler acceptor() {
            for (CacheInfo cacheInfo : capabilities) {
                IEnergyCompat energyCompat = cacheInfo.energyCompat;
                //Validate that the energy compat is actually usable
                if (energyCompat.isUsable()) {
                    Object capability = cacheInfo.cache.getCapability();
                    if (capability != null) {
                        if (capability == cacheInfo.lastRawCapability) {
                            return cacheInfo.lastWrapped;
                        }
                        IStrictEnergyHandler wrapped = energyCompat.wrapAsStrictEnergyHandler(capability);
                        if (wrapped != null) {
                            cacheInfo.lastRawCapability = capability;
                            cacheInfo.lastWrapped = wrapped;
                            return wrapped;
                        }
                    }
                }
            }
            return null;
        }
    }
}