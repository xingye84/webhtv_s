package com.fongmi.android.tv.playback;

import androidx.room.Room;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.TmdbSeasonProgress;
import com.fongmi.android.tv.db.AppDatabase;
import com.fongmi.android.tv.setting.DanmakuSetting;
import com.fongmi.android.tv.setting.Setting;
import com.github.catvod.Init;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = 28, application = HistoryWriteQueueTest.TestApp.class)
public class HistoryWriteQueueTest {
    public static class TestApp extends App {
        @Override public void onCreate() { Init.set(this); }
    }

    private AppDatabase database;

    @Before public void setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase.class)
                .allowMainThreadQueries().build();
        ReflectionHelpers.setStaticField(AppDatabase.class, "instance", database);
    }

    @After public void tearDown() throws InterruptedException {
        awaitWrites();
        database.close();
        ReflectionHelpers.setStaticField(AppDatabase.class, "instance", null);
    }

    @Test
    public void deletingAnAggregatedSeasonOnlyClearsDanmakuForDeletedHistoryRows() {
        Setting.putGlobalHistoryMode(Setting.GLOBAL_HISTORY_AUTO);
        Setting.putTmdbConfig("{\"apiKey\":\"test-key\"}");
        History removed = playback(3, 1200, 100);
        History restored = playback(4, 1300, 100);
        restored.setKey("other@@@series@@@7");
        History unrelated = playback(2, 1400, 100);
        unrelated.setKey("site@@@other-series@@@7");
        unrelated.setTmdbId(99);
        for (History row : List.of(removed, restored, unrelated)) {
            database.getHistoryDao().insertOrUpdate(row);
            DanmakuSetting.putSeriesTimeOffsetMs(row.getKey(), 500L);
            DanmakuSetting.setSeriesDanmakuEnabled(row.getKey(), false);
        }
        database.getTmdbSeasonProgressDao().insertOrUpdate(TmdbSeasonProgress.of(
                7, "tv", 88, 1, 1, 700, 100, restored.getKey()));

        removed.deleteDisplayItem();

        assertNull(History.find(7, removed.getKey()));
        assertFalse(DanmakuSetting.hasSeriesTimeOffset(removed.getKey()));
        assertTrue(DanmakuSetting.isSeriesDanmakuEnabled(removed.getKey()));
        assertEquals(1, History.find(7, restored.getKey()).getTmdbSeasonNumber());
        assertNotNull(History.find(7, unrelated.getKey()));
        for (History row : List.of(restored, unrelated)) {
            assertEquals(500L, DanmakuSetting.getTimeOffsetMs(row.getKey(), "line", "episode"));
            assertFalse(DanmakuSetting.isSeriesDanmakuEnabled(row.getKey()));
        }
    }

    @Test
    public void queuedSaveDoesNotWaitOnCallerOrReadTheNextEpisode() throws Exception {
        History live = playback(3, 12345, 100);
        CountDownLatch writing = new CountDownLatch(1);
        synchronized (TmdbSeasonProgressStore.class) {
            live.markSynced();
            History first = live.copy();
            HistoryWriteQueue.execute(() -> {
                writing.countDown();
                first.saveSnapshot(false);
            });
            assertTrue(writing.await(5, TimeUnit.SECONDS));
            live.setTmdbEpisodePosition(2, 4);
            live.setPosition(67890);
            assertNull(History.find(7, live.getKey()));
        }
        awaitWrites();
        History row = History.find(7, live.getKey());
        assertNotNull(row);
        assertEquals(3, row.getTmdbEpisodeNumber());
        assertEquals(12345, row.getPosition());
        assertEquals(3, TmdbSeasonProgressStore.find(7, "tv", 88, 2).episodeNumber);
    }

    @Test
    public void olderQueuedSaveCannotReplaceNewerRemoteProgress() throws Exception {
        History pending = playback(3, 12345, 100);
        pending.markSynced();
        History newer = playback(4, 900, pending.getUpdateTime() + 1000);
        synchronized (TmdbSeasonProgressStore.class) {
            HistoryWriteQueue.execute(() -> pending.saveSnapshot(false));
            database.getHistoryDao().insertOrUpdate(newer);
            TmdbSeasonProgressStore.write(newer);
        }
        awaitWrites();
        assertEquals(4, History.find(7, pending.getKey()).getTmdbEpisodeNumber());
        assertEquals(4, TmdbSeasonProgressStore.find(7, "tv", 88, 2).episodeNumber);
    }

    @Test
    public void delayedSaveCannotReviveDeletedEpisode() throws Exception {
        History pending = playback(3, 12345, System.currentTimeMillis() - 5000);
        pending.markSynced();
        synchronized (TmdbSeasonProgressStore.class) {
            HistoryWriteQueue.execute(() -> pending.saveSnapshot(false));
            PlaybackProgressDeleteInput deletion = PlaybackProgressWriter.createDeleteInput(pending);
            PlaybackDeleteTombstoneStore.record(deletion, 7, null);
        }
        awaitWrites();
        assertNull(History.find(7, pending.getKey()));
        assertNull(TmdbSeasonProgressStore.find(7, "tv", 88, 2));
    }

    @Test
    public void newerSeekBackwardsWinsEvenWhenPositionIsLower() throws Exception {
        History previous = playback(3, 70000, 100);
        database.getHistoryDao().insertOrUpdate(previous);
        History seek = playback(3, 12000, 200);
        seek.markSynced();
        HistoryWriteQueue.execute(() -> seek.saveSnapshot(false));
        awaitWrites();
        assertEquals(12000, History.find(7, seek.getKey()).getPosition());
    }

    @Test
    public void rejectedSaveLeavesNewerSameNameSourceIntact() throws Exception {
        History pending = playback(3, 12345, 100);
        pending.markSynced();
        History newer = playback(4, 900, pending.getUpdateTime() + 1000);
        History alternative = newer.copy();
        alternative.setKey("alternate@@@series@@@7");
        database.getHistoryDao().insertOrUpdate(newer);
        database.getHistoryDao().insertOrUpdate(alternative);
        HistoryWriteQueue.execute(() -> pending.saveSnapshot(true));
        awaitWrites();
        assertNotNull(History.find(7, alternative.getKey()));
        assertEquals(4, History.find(7, pending.getKey()).getTmdbEpisodeNumber());
    }

    @Test
    public void queuedMergeDoesNotDeleteNewerProgressOnAnotherSource() {
        History pending = playback(3, 12000, 100);
        pending.markSynced();
        History other = playback(4, 900, pending.getUpdateTime() + 1000);
        other.setKey("other@@@series@@@7");
        database.getHistoryDao().insertOrUpdate(other);
        TmdbSeasonProgressStore.write(other);

        pending.saveSnapshot(true);

        assertNotNull(History.find(7, other.getKey()));
        assertEquals(4, TmdbSeasonProgressStore.find(7, "tv", 88, 2).episodeNumber);
    }

    @Test
    public void expiredTombstoneIsPreservedBeforeCleanup() {
        com.fongmi.android.tv.bean.Config cfg = new com.fongmi.android.tv.bean.Config();
        cfg.setId(7);
        cfg.setType(0);
        cfg.setUrl("https://source.example/vod.json");
        cfg.setInterfaceKey("if-7");
        cfg.setSyncIdentity("sync-7");
        database.getConfigDao().insertOrUpdate(cfg);
        insertExpired("expired-1", PlaybackDeleteTombstoneStore.configIdentity("", 7));

        assertTrue(PlaybackDeleteTombstoneStore.snapshot().isEmpty());
        assertTrue(database.getPlaybackDeleteTombstoneDao().findAll().isEmpty());
        assertEquals(1, database.getHistoryDeletionEventDao().findAll().size());
    }

    @Test
    public void expirationMapsUniqueLegacyKeysButNeverGuessesAmongSharedUrls() {
        for (int id : new int[]{7, 8}) {
            com.fongmi.android.tv.bean.Config config = new com.fongmi.android.tv.bean.Config();
            config.setId(id);
            config.setType(0);
            config.setUrl("https://shared.example/source");
            config.setInterfaceKey("unique-" + id);
            config.setSyncIdentity("sync-" + id);
            database.getConfigDao().insertOrUpdate(config);
        }
        insertExpired("shared", PlaybackConfigIdentity.keyForUrl("https://shared.example/source"));
        insertExpired("unique", "unique-8");
        assertTrue(PlaybackDeleteTombstoneStore.snapshot().isEmpty());
        var events = database.getHistoryDeletionEventDao().findAll();
        assertEquals(1, events.size());
        assertEquals("sync-8", events.get(0).sourceId);
    }

    private void insertExpired(String id, String configKey) {
        com.fongmi.android.tv.bean.PlaybackDeleteTombstone old = new com.fongmi.android.tv.bean.PlaybackDeleteTombstone();
        old.id = id;
        old.configKey = configKey;
        old.scope = "item";
        old.historyKey = "site@@@vod@@@7";
        old.siteKey = "site";
        old.vodId = "vod";
        old.deletedAt = 1L;
        database.getPlaybackDeleteTombstoneDao().insertOrUpdate(old);
    }

    private static History playback(int episode, long position, long time) {
        History h = new History();
        h.setCid(7);
        h.setKey("site@@@series@@@7");
        h.setVodName("Series");
        h.setMediaType("tv");
        h.setTmdbId(88);
        h.setTmdbEpisodePosition(2, episode);
        h.setPosition(position);
        h.setDuration(120000);
        h.setCreateTime(time);
        return h;
    }

    private static void awaitWrites() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        HistoryWriteQueue.execute(done::countDown);
        assertTrue(done.await(5, TimeUnit.SECONDS));
    }

    @Test
    public void preservesSubmissionOrderWhenEarlierWriteIsSlower() throws Exception {
        List<Integer> writtenPositions = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);

        HistoryWriteQueue.execute(() -> {
            firstStarted.countDown();
            try {
                assertTrue(releaseFirst.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            writtenPositions.add(1000);
        });
        assertTrue(firstStarted.await(5, TimeUnit.SECONDS));
        HistoryWriteQueue.execute(() -> writtenPositions.add(2000));
        HistoryWriteQueue.execute(() -> writtenPositions.add(3000));
        releaseFirst.countDown();

        awaitWrites();
        assertEquals(List.of(1000, 2000, 3000), writtenPositions);
    }

    @Test
    public void isolatesTaskFailureWithoutStoppingSubsequentWrites() throws Exception {
        List<String> executed = Collections.synchronizedList(new ArrayList<>());

        HistoryWriteQueue.execute(() -> {
            executed.add("before-error");
            throw new IllegalStateException("simulated write failure");
        });
        HistoryWriteQueue.execute(() -> executed.add("after-error"));

        awaitWrites();
        assertEquals(List.of("before-error", "after-error"), executed);
    }

    @Test
    public void historyMarkSyncedThrottlesCanSyncAndSurvivesCopy() {
        History history = new History();
        assertTrue(history.canSync());

        history.markSynced();
        assertFalse("markSynced must prevent immediate duplicate periodic sync", history.canSync());

        History snapshot = history.copy();
        assertEquals(history.getUpdateTime(), snapshot.getUpdateTime());
        assertFalse(snapshot.canSync());
    }
}
