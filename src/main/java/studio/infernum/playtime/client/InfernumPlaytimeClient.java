package studio.infernum.playtime.client;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import studio.infernum.playtime.InfernumPlaytime;
import studio.infernum.playtime.PlaytimePayload;

@Mod(value = InfernumPlaytime.MODID, dist = Dist.CLIENT)
public final class InfernumPlaytimeClient {
    public InfernumPlaytimeClient(IEventBus modEventBus) {
        modEventBus.addListener(InfernumPlaytimeClient::registerPayloadHandlers);
        LauncherStatus.gameStarted();
    }

    private static void registerPayloadHandlers(RegisterClientPayloadHandlersEvent event) {
        event.register(
                PlaytimePayload.TYPE, (payload, context) -> context.enqueueWork(() -> LauncherStatus.accept(payload)));
    }
}
