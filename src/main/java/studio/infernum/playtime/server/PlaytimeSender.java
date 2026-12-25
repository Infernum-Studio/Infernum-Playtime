package studio.infernum.playtime.server;

import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;

final class PlaytimeSender {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final Duration STOP_TIMEOUT = Duration.ofSeconds(10);
    private static final int MAX_ENTRIES = 500;
    private static final Pattern VALID_EVENT_ID = Pattern.compile("[a-z0-9_]{1,64}");

    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(STOP_TIMEOUT).build();
    private final ExecutorService network = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("infernum-playtime-network").factory());
    private final Queue<List<PlaytimeStore.Entry>> accepted = new ConcurrentLinkedQueue<>();
    private volatile boolean closing;
    private Future<?> sending;

    private record Report(HttpRequest.Builder request, String eventId, List<PlaytimeStore.Entry> entries) {}

    static boolean isConfigured() {
        return !ServerConfig.API_URL.get().isBlank()
                && !ServerConfig.API_KEY.get().isBlank();
    }

    boolean isSending() {
        return sending != null && !sending.isDone();
    }

    List<PlaytimeStore.Entry> pollAccepted() {
        return accepted.poll();
    }

    void send(List<PlaytimeStore.Entry> entries) {
        Report report = report(entries, TIMEOUT);
        if (report == null) return;
        sending = network.submit(() -> {
            try {
                post(report, false);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    boolean finish() throws InterruptedException {
        closing = true;
        network.shutdown();
        return network.awaitTermination(STOP_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    }

    void sendAndWait(List<PlaytimeStore.Entry> entries) throws InterruptedException {
        Report report = report(entries, STOP_TIMEOUT);
        if (report != null) post(report, true);
    }

    void close() {
        network.shutdownNow();
        http.shutdownNow();
    }

    private void post(Report report, boolean stopping) throws InterruptedException {
        List<PlaytimeStore.Entry> entries = report.entries();
        for (int from = 0; from < entries.size(); from += MAX_ENTRIES) {
            if (closing && !stopping) return;
            List<PlaytimeStore.Entry> batch = entries.subList(from, Math.min(from + MAX_ENTRIES, entries.size()));
            HttpRequest request = report.request()
                    .copy()
                    .POST(HttpRequest.BodyPublishers.ofString(PlaytimeStore.report(report.eventId(), batch)))
                    .build();
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) {
                    LOGGER.warn("Tiempo de juego no enviado: {}", describe(response.statusCode(), report.eventId()));
                    return;
                }
                LocalDate latest = LocalDate.parse(JsonParser.parseString(response.body())
                        .getAsJsonObject()
                        .get("latestDate")
                        .getAsString());
                List<PlaytimeStore.Entry> saved = batch.stream()
                        .filter(entry -> !entry.date().isAfter(latest))
                        .toList();
                accepted.add(saved);
                if (saved.size() < batch.size()) {
                    LOGGER.warn("Datos de días después de {} sin enviar. Mira la fecha del servidor", latest);
                }
            } catch (IOException e) {
                LOGGER.warn("Tiempo de juego no enviado: {}", e.toString());
                return;
            } catch (RuntimeException e) {
                LOGGER.warn("Tiempo de juego no enviado, respuesta inválida de la API: {}", e.toString());
                return;
            }
        }
    }

    private static String describe(int status, String eventId) {
        return switch (status) {
            case 401 -> "401, apiKey no es correcta";
            case 404 -> "404, eventId \"" + eventId + "\" no existe en la API";
            default -> String.valueOf(status);
        };
    }

    private static Report report(List<PlaytimeStore.Entry> entries, Duration timeout) {
        String url = ServerConfig.API_URL.get().strip();
        String key = ServerConfig.API_KEY.get().strip();
        String eventId = ServerConfig.EVENT_ID.get().strip();
        if (url.isEmpty() || key.isEmpty() || entries.isEmpty()) return null;
        if (!VALID_EVENT_ID.matcher(eventId).matches()) {
            LOGGER.error(
                    "eventId \"{}\" no es válido en infernum-playtime.toml: solo minúsculas, números y _", eventId);
            return null;
        }
        try {
            if (!url.startsWith("https://")) throw new IllegalArgumentException();
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url).resolve("/v1/stats/server-playtime"))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + key);
            return new Report(request, eventId, entries);
        } catch (IllegalArgumentException e) {
            LOGGER.error("apiUrl (https) o apiKey son inválidos en infernum-playtime.toml");
            return null;
        }
    }
}
