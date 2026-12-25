package studio.infernum.playtime.client;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import studio.infernum.playtime.InfernumPlaytime;
import studio.infernum.playtime.PlaytimePayload;

/**
 * Escribe status.json para que el launcher sepa si el jugador está en
 * el servidor y cuanto tiempo ha jugado
 */
@EventBusSubscriber(modid = InfernumPlaytime.MODID, value = Dist.CLIENT)
public final class LauncherStatus {
    private static final int RETRY_SECONDS = 5;
    private static final ScheduledExecutorService WRITER = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("infernum-launcher-status").factory());

    private static boolean inServer;
    private static Long totalSeconds;
    private static volatile String latest;

    private static String written;
    private static boolean failing;
    private static Future<?> retry;

    private LauncherStatus() {}

    public static void gameStarted() {
        write();
    }

    public static void accept(PlaytimePayload payload) {
        if (Minecraft.getInstance().getConnection() == null) return;
        inServer = true;
        totalSeconds = payload.totalSeconds();
        write();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        if (!inServer) return;
        inServer = false;
        write();
    }

    private static void write() {
        JsonObject json = new JsonObject();
        json.addProperty("version", 1);
        json.addProperty("pid", ProcessHandle.current().pid());
        json.addProperty("state", inServer ? "server" : "menu");
        json.addProperty("totalSeconds", totalSeconds);
        latest = json.toString();
        WRITER.execute(LauncherStatus::flush);
    }

    private static void flush() {
        String json = latest;
        if (json.equals(written)) return;
        try {
            Path folder = Files.createDirectories(FMLPaths.GAMEDIR.get().resolve("infernum"));
            Path temp = folder.resolve("status.json.tmp");
            Files.writeString(temp, json);
            Files.move(
                    temp,
                    folder.resolve("status.json"),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
            written = json;
            failing = false;
        } catch (IOException e) {
            if (!failing) InfernumPlaytime.LOGGER.warn("No se pudo escribir en el archivo. Se seguirá intentando", e);
            failing = true;
            if (retry == null || retry.isDone()) {
                retry = WRITER.schedule(LauncherStatus::retry, RETRY_SECONDS, TimeUnit.SECONDS);
            }
        }
    }

    private static void retry() {
        retry = null;
        flush();
    }
}
