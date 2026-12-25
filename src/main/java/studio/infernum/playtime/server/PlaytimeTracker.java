package studio.infernum.playtime.server;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import studio.infernum.playtime.InfernumPlaytime;
import studio.infernum.playtime.PlaytimePayload;

@EventBusSubscriber(modid = InfernumPlaytime.MODID)
public final class PlaytimeTracker {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE_NAME = "infernum_playtime.json";
    private static final int COUNT_INTERVAL_TICKS = 20;
    private static final long NANOS_PER_SECOND = 1_000_000_000L;
    private static final long NOTIFY_NANOS = TimeUnit.MINUTES.toNanos(3);
    private static final int SAVE_MINUTES = 3;
    private static final int SEND_MINUTES = 30;

    private static PlaytimeTracker active;

    private final MinecraftServer server;
    private final Path file;
    private final Map<UUID, Long> countedUntil = new HashMap<>();
    private final ScheduledExecutorService disk = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("infernum-playtime-disk").factory());
    private final PlaytimeSender sender = new PlaytimeSender();
    private PlaytimeStore store = new PlaytimeStore();
    /*
     * Mientras no se puede leer el archivo no se guarda ni se envia
     * nada, para no sobreescribirlo
     */
    private boolean loaded;
    private volatile boolean dirty;
    private boolean playerLeft;
    private long lastNotify = System.nanoTime();

    private PlaytimeTracker(MinecraftServer server) {
        this.server = server;
        this.file = server.getWorldPath(LevelResource.ROOT).resolve(FILE_NAME);
        if (!PlaytimeSender.isConfigured()) LOGGER.info("Sin apiUrl o apiKey: el tiempo de juego no se envía");
        load();
        send();
        disk.scheduleWithFixedDelay(() -> onServerThread(this::save), SAVE_MINUTES, SAVE_MINUTES, TimeUnit.MINUTES);
        disk.scheduleWithFixedDelay(() -> onServerThread(this::send), SEND_MINUTES, SEND_MINUTES, TimeUnit.MINUTES);
    }

    private void onServerThread(Runnable task) {
        server.execute(() -> {
            if (server.isSameThread()) task.run();
        });
    }

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent event) {
        if (event.getServer().isDedicatedServer()) active = new PlaytimeTracker(event.getServer());
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (active == null || !(event.getEntity() instanceof ServerPlayer player)) return;
        active.countedUntil.put(player.getUUID(), System.nanoTime());
        active.notify(player);
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (active == null) return;
        active.count();
        if (active.countedUntil.remove(event.getEntity().getUUID()) != null) active.playerLeft = true;
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (active != null && event.getServer().getTickCount() % COUNT_INTERVAL_TICKS == 0) active.tick();
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent event) {
        if (active != null) active.endSessions();
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        if (active == null) return;
        PlaytimeTracker tracker = active;
        active = null;
        tracker.close();
    }

    private void tick() {
        count();
        long now = System.nanoTime();
        if (now - lastNotify >= NOTIFY_NANOS) {
            lastNotify = now;
            server.getPlayerList().getPlayers().forEach(this::notify);
        }
        if (playerLeft) save();
    }

    private void count() {
        long now = System.nanoTime();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        countedUntil.replaceAll((player, until) -> {
            long seconds = (now - until) / NANOS_PER_SECOND;
            if (seconds <= 0) return until;
            store.add(player, today, seconds);
            dirty = true;
            return until + seconds * NANOS_PER_SECOND;
        });
    }

    private void notify(ServerPlayer player) {
        // Opcional en cliente
        if (!loaded || !player.connection.hasChannel(PlaytimePayload.TYPE)) return;
        PacketDistributor.sendToPlayer(player, new PlaytimePayload(store.total(player.getUUID())));
    }

    private void endSessions() {
        count();
        countedUntil.clear();
        save();
    }

    private void close() {
        endSessions();
        try {
            if (sender.finish()) {
                markAccepted();
                if (loaded) sender.sendAndWait(store.unsent());
            }
            save();
            disk.shutdown();
            if (!disk.awaitTermination(10, TimeUnit.SECONDS)) LOGGER.warn("Tiempo de juego sin terminar de guardar");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        sender.close();
    }

    private void load() {
        PlaytimeStore.Loaded saved;
        try {
            saved = PlaytimeStore.fromJson(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            if (saved.damaged()) {
                Path copy = file.resolveSibling(FILE_NAME + ".corrupt-" + System.currentTimeMillis());
                Files.copy(file, copy);
                LOGGER.error("{} tenía datos inválidos que se eliminaron. Copia: {}", file, copy);
            }
        } catch (NoSuchFileException e) {
            saved = new PlaytimeStore.Loaded(new PlaytimeStore(), false);
        } catch (IOException | PlaytimeStore.NewerVersionException e) {
            LOGGER.error(
                    "No se puede usar {}. Los datos se guardarán y enviarán cuando se pueda: {}", file, e.toString());
            return;
        }
        saved.store().addAll(store);
        store = saved.store();
        dirty |= saved.damaged();
        loaded = true;
    }

    private void save() {
        playerLeft = false;
        if (!loaded) load();
        markAccepted();
        if (!loaded || !dirty) return;
        dirty = false;
        // Se prepara el texto en otro hilo
        PlaytimeStore copy = store.copy();
        disk.execute(() -> {
            try {
                Path temp = file.resolveSibling(FILE_NAME + ".tmp");
                Files.writeString(temp, copy.toJson());
                // Si se va la luz, el archivo no puede quedar vacío
                try (FileChannel written = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                    written.force(true);
                }
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                LOGGER.error("No se pudo guardar el tiempo de juego", e);
                dirty = true;
            }
        });
    }

    private void markAccepted() {
        for (List<PlaytimeStore.Entry> batch; (batch = sender.pollAccepted()) != null; ) {
            store.markSent(batch);
            dirty = true;
        }
    }

    private void send() {
        if (!loaded || sender.isSending()) return;
        markAccepted();
        sender.send(store.unsent());
    }
}
