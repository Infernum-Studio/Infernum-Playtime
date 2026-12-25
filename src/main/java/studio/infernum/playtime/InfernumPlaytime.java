package studio.infernum.playtime;

import com.mojang.logging.LogUtils;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;
import studio.infernum.playtime.server.ServerConfig;

@Mod(InfernumPlaytime.MODID)
public final class InfernumPlaytime {
    public static final String MODID = "infernum_playtime";
    public static final Logger LOGGER = LogUtils.getLogger();

    public InfernumPlaytime(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(InfernumPlaytime::registerPayloads);
        if (FMLEnvironment.getDist() == Dist.DEDICATED_SERVER) {
            modContainer.registerConfig(ModConfig.Type.COMMON, ServerConfig.SPEC, "infernum-playtime.toml");
        }
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar(MODID)
                .versioned("1")
                .optional()
                .playToClient(PlaytimePayload.TYPE, PlaytimePayload.STREAM_CODEC);
    }
}
