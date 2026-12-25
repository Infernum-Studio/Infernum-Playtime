package studio.infernum.playtime.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PlaytimeStoreTest {
    private static final UUID PLAYER = UUID.fromString("11111111-2222-4333-8444-555555555555");
    private static final LocalDate MONDAY = LocalDate.parse("2026-12-21");
    private static final LocalDate TUESDAY = LocalDate.parse("2026-12-22");

    private static PlaytimeStore load(String json) {
        PlaytimeStore.Loaded loaded = PlaytimeStore.fromJson(json);
        assertFalse(loaded.damaged());
        return loaded.store();
    }

    @Test
    void onlyDaysWithNewTimeAreSentAgain() {
        PlaytimeStore store = new PlaytimeStore();
        store.add(PLAYER, MONDAY, 100);
        store.add(PLAYER, TUESDAY, 50);
        var sending = store.unsent();
        assertEquals(2, sending.size());

        store.add(PLAYER, TUESDAY, 10);
        store.markSent(sending);

        var pending = store.unsent();
        assertEquals(1, pending.size());
        assertEquals(TUESDAY, pending.getFirst().date());
        assertEquals(60, pending.getFirst().seconds());
        assertEquals(160, store.total(PLAYER));
    }

    @Test
    void aRestartKeepsTheTimeTheIdAndWhatIsUnsent() {
        String saved = "{\"version\":1,\"players\":{\"11111111-2222-4333-8444-555555555555\":"
                + "{\"id\":\"3f2b8c1e-6a4d-4e0f-9b7a-1c2d3e4f5a6b\","
                + "\"days\":{\"2026-12-21\":[100,100],\"2026-12-22\":[60,50]}}}}";
        PlaytimeStore store = load(saved);
        assertEquals(160, store.total(PLAYER));
        assertEquals(1, store.unsent().size());
        assertEquals(saved, store.toJson());
    }

    @Test
    void theReportMatchesTheApiAndHidesTheMinecraftAccount() {
        PlaytimeStore store = load("{\"version\":1,\"players\":{\"11111111-2222-4333-8444-555555555555\":"
                + "{\"id\":\"3f2b8c1e-6a4d-4e0f-9b7a-1c2d3e4f5a6b\",\"days\":{\"2026-12-22\":[60,0]}}}}");
        assertEquals(
                "{\"eventId\":\"test_event\",\"entries\":[{\"playerId\":\"3f2b8c1e-6a4d-4e0f-9b7a-1c2d3e4f5a6b\","
                        + "\"date\":\"2026-12-22\",\"seconds\":60}]}",
                PlaytimeStore.report("test_event", store.unsent()));
    }

    @Test
    void aDayNeverHasMoreThan24Hours() {
        PlaytimeStore store = new PlaytimeStore();
        store.add(PLAYER, MONDAY, 86_000);
        store.add(PLAYER, MONDAY, 1_000);
        assertEquals(86_400, store.total(PLAYER));
        assertTrue(store.unsent().stream().allMatch(entry -> entry.seconds() == 86_400));
    }

    @Test
    void oneBadEntryDoesNotLoseTheOthers() {
        String good = "{\"id\":\"3f2b8c1e-6a4d-4e0f-9b7a-1c2d3e4f5a6b\",\"days\":"
                + "{\"2026-12-21\":[100,100],\"2026-02-30\":[5,0],\"2026-12-22\":[{},0]}}";
        var loaded = PlaytimeStore.fromJson("{\"version\":1,\"players\":{\"nobody\":" + good
                + ",\"8667ba71-b85a-4004-af54-457a9734eed7\":{\"id\":null,\"days\":{}}" + ",\"" + PLAYER + "\":" + good
                + "}}");
        assertTrue(loaded.damaged());
        assertEquals(100, loaded.store().total(PLAYER));
        assertTrue(loaded.store().unsent().isEmpty());
        assertFalse(loaded.store().toJson().contains("8667ba71"));
    }

    @Test
    void unreadableContentIsReportedAsDamaged() {
        for (String text : new String[] {"", "{", "[]", "{}", "{\"version\":1}", "{\"version\":null,\"players\":{}}"}) {
            assertTrue(PlaytimeStore.fromJson(text).damaged(), text);
        }
    }

    @Test
    void aFileFromANewerVersionIsNotRead() {
        assertThrows(
                PlaytimeStore.NewerVersionException.class,
                () -> PlaytimeStore.fromJson("{\"version\":2,\"players\":{}}"));
    }

    @Test
    void timeMeasuredBeforeLoadingIsAdded() {
        PlaytimeStore early = new PlaytimeStore();
        early.add(PLAYER, TUESDAY, 30);
        PlaytimeStore store = load("{\"version\":1,\"players\":{\"11111111-2222-4333-8444-555555555555\":"
                + "{\"id\":\"3f2b8c1e-6a4d-4e0f-9b7a-1c2d3e4f5a6b\",\"days\":{\"2026-12-22\":[60,60]}}}}");
        store.addAll(early);
        var pending = store.unsent();
        assertEquals(1, pending.size());
        assertEquals(90, pending.getFirst().seconds());
        assertEquals(
                "3f2b8c1e-6a4d-4e0f-9b7a-1c2d3e4f5a6b",
                pending.getFirst().playerId().toString());
    }

    @Test
    void aCopyDoesNotChangeWithTheOriginal() {
        PlaytimeStore store = new PlaytimeStore();
        store.add(PLAYER, MONDAY, 100);
        PlaytimeStore copy = store.copy();
        String before = copy.toJson();
        store.markSent(store.unsent());
        store.add(PLAYER, MONDAY, 50);
        store.add(PLAYER, TUESDAY, 10);
        store.add(UUID.fromString("22222222-2222-4333-8444-555555555555"), MONDAY, 5);
        assertEquals(before, copy.toJson());
        assertEquals(160, store.total(PLAYER));
    }
}
