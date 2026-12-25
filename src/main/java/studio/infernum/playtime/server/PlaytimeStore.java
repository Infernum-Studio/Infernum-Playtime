package studio.infernum.playtime.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Segundos conectado de cada jugador por día en UTC, y cuantos ha aceptado la API.
 * La API solo recibe un UUID aleatorio
 */
final class PlaytimeStore {
    private static final int VERSION = 1;
    private static final int SECONDS_PER_DAY = 86_400;

    record Entry(UUID player, UUID playerId, LocalDate date, int seconds) {}

    private record Day(int seconds, int sent) {
        static final Day EMPTY = new Day(0, 0);
    }

    private record PlayerTime(UUID id, TreeMap<LocalDate, Day> days) {}

    private final Map<UUID, PlayerTime> players = new HashMap<>();

    void addAll(PlaytimeStore other) {
        other.players.forEach((player, time) -> time.days().forEach((date, day) -> add(player, date, day.seconds)));
    }

    void add(UUID player, LocalDate date, long seconds) {
        var days = players.computeIfAbsent(player, key -> new PlayerTime(UUID.randomUUID(), new TreeMap<>()))
                .days();
        Day day = days.getOrDefault(date, Day.EMPTY);
        days.put(date, new Day((int) Math.min(SECONDS_PER_DAY, day.seconds + seconds), day.sent));
    }

    long total(UUID player) {
        PlayerTime time = players.get(player);
        return time == null
                ? 0
                : time.days().values().stream().mapToLong(day -> day.seconds).sum();
    }

    List<Entry> unsent() {
        List<Entry> entries = new ArrayList<>();
        players.forEach((player, time) -> time.days().forEach((date, day) -> {
            if (day.seconds > day.sent) entries.add(new Entry(player, time.id(), date, day.seconds));
        }));
        return entries;
    }

    void markSent(List<Entry> entries) {
        for (Entry entry : entries) {
            players.get(entry.player())
                    .days()
                    .computeIfPresent(
                            entry.date(), (date, day) -> new Day(day.seconds, Math.max(day.sent, entry.seconds())));
        }
    }

    static String report(String eventId, List<Entry> entries) {
        JsonArray list = new JsonArray();
        for (Entry entry : entries) {
            JsonObject json = new JsonObject();
            json.addProperty("playerId", entry.playerId().toString());
            json.addProperty("date", entry.date().toString());
            json.addProperty("seconds", entry.seconds());
            list.add(json);
        }
        JsonObject report = new JsonObject();
        report.addProperty("eventId", eventId);
        report.add("entries", list);
        return report.toString();
    }

    PlaytimeStore copy() {
        PlaytimeStore copy = new PlaytimeStore();
        players.forEach(
                (player, time) -> copy.players.put(player, new PlayerTime(time.id(), new TreeMap<>(time.days()))));
        return copy;
    }

    String toJson() {
        JsonObject all = new JsonObject();
        players.forEach((player, time) -> {
            JsonObject days = new JsonObject();
            time.days().forEach((date, day) -> {
                JsonArray values = new JsonArray();
                values.add(day.seconds);
                values.add(day.sent);
                days.add(date.toString(), values);
            });
            JsonObject json = new JsonObject();
            json.addProperty("id", time.id().toString());
            json.add("days", days);
            all.add(player.toString(), json);
        });
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        root.add("players", all);
        return root.toString();
    }

    static final class NewerVersionException extends RuntimeException {}

    record Loaded(PlaytimeStore store, boolean damaged) {}

    // NewerVersionException si lo escribió una versión nueva del mod
    static Loaded fromJson(String text) {
        PlaytimeStore store = new PlaytimeStore();
        JsonObject all;
        try {
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            int version = root.get("version").getAsInt();
            if (version > VERSION) throw new NewerVersionException();
            all = root.getAsJsonObject("players");
            if (all == null) return new Loaded(store, true);
        } catch (NewerVersionException e) {
            throw e;
        } catch (RuntimeException e) {
            return new Loaded(store, true);
        }
        boolean damaged = false;
        for (Map.Entry<String, JsonElement> player : all.entrySet()) {
            try {
                damaged |= store.readPlayer(
                        UUID.fromString(player.getKey()), player.getValue().getAsJsonObject());
            } catch (RuntimeException e) {
                damaged = true;
            }
        }
        return new Loaded(store, damaged);
    }

    private boolean readPlayer(UUID player, JsonObject json) {
        UUID id = UUID.fromString(json.get("id").getAsString());
        TreeMap<LocalDate, Day> days = new TreeMap<>();
        boolean damaged = false;
        for (Map.Entry<String, JsonElement> saved : json.getAsJsonObject("days").entrySet()) {
            try {
                JsonArray values = saved.getValue().getAsJsonArray();
                int seconds = Math.clamp(values.get(0).getAsInt(), 0, SECONDS_PER_DAY);
                int sent = Math.clamp(values.get(1).getAsInt(), 0, seconds);
                days.put(LocalDate.parse(saved.getKey()), new Day(seconds, sent));
            } catch (RuntimeException e) {
                damaged = true;
            }
        }
        players.put(player, new PlayerTime(id, days));
        return damaged;
    }
}
