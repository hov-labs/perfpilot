package com.sic.proto.domain.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.sic.proto.domain.sync.SyncPlanner.Action;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class SyncPlannerTest {

    private static final String ME = "uid-me";
    private static final String OTHER = "uid-other";

    private static SyncHeader live(String id, long at) {
        return new SyncHeader(id, ME, at, false);
    }

    private static SyncHeader dead(String id, long at) {
        return new SyncHeader(id, ME, at, true);
    }

    private static Map<String, Action> plan(List<SyncHeader> local, List<SyncHeader> cloud) {
        return SyncPlanner.plan(ME, local, cloud);
    }

    /** One project "p"; {@code null} means "no such version" or "nothing to do". */
    private static void check(Action expected, SyncHeader local, SyncHeader cloud) {
        assertEquals(
                expected == null ? Collections.emptyMap() : Collections.singletonMap("p", expected),
                plan(local == null ? Collections.emptyList() : Collections.singletonList(local),
                        cloud == null ? Collections.emptyList()
                                : Collections.singletonList(cloud)));
    }

    @Test
    public void newLocalProjectIsUploaded() {
        check(Action.UPLOAD, live("p", 10), null);
    }

    @Test
    public void newCloudProjectIsDownloaded() {
        check(Action.DOWNLOAD_UPSERT, null, live("p", 10));
    }

    @Test
    public void laterVersionWinsInBothDirections() {
        check(Action.UPLOAD, live("p", 11), live("p", 10));
        check(Action.DOWNLOAD_UPSERT, live("p", 10), live("p", 11));
        check(null, live("p", 10), live("p", 10));
    }

    @Test
    public void deletionInTheCloudReachesThePhone() {
        check(Action.DELETE_LOCAL, live("p", 10), dead("p", 11));
        check(Action.DELETE_LOCAL, live("p", 10), dead("p", 10));
        check(null, null, dead("p", 11));
    }

    @Test
    public void changeAfterTheDeletionBringsTheProjectBack() {
        check(Action.UPLOAD, live("p", 12), dead("p", 11));
        check(Action.DOWNLOAD_UPSERT, dead("p", 11), live("p", 12));
    }

    @Test
    public void deletionOnThePhoneIsSentOnce() {
        check(Action.UPLOAD, dead("p", 11), live("p", 10));
        check(Action.UPLOAD, dead("p", 11), null);
        check(null, dead("p", 11), dead("p", 11));
        check(null, dead("p", 12), dead("p", 11));
    }

    @Test
    public void projectsOfOtherAccountsAreIgnored() {
        SyncHeader foreign = new SyncHeader("x", OTHER, 99, false);
        assertTrue(plan(Collections.singletonList(foreign), Collections.emptyList()).isEmpty());
        assertTrue(plan(Collections.emptyList(), Collections.singletonList(foreign)).isEmpty());
        assertEquals("another account's copy of the same id does not count",
                Collections.singletonMap("x", Action.DOWNLOAD_UPSERT),
                plan(Collections.singletonList(foreign), Collections.singletonList(live("x", 1))));
    }

    @Test
    public void mixedListGetsOneActionPerProject() {
        Map<String, Action> expected = new HashMap<>();
        expected.put("new", Action.UPLOAD);
        expected.put("stale", Action.DOWNLOAD_UPSERT);
        expected.put("gone", Action.DELETE_LOCAL);
        expected.put("fresh", Action.DOWNLOAD_UPSERT);
        assertEquals(expected, plan(
                Arrays.asList(live("new", 1), live("stale", 1), live("gone", 1), live("same", 5)),
                Arrays.asList(live("stale", 2), dead("gone", 2), live("same", 5),
                        live("fresh", 3), dead("old", 1))));
    }

    @Test
    public void pendingDeletionBeatsTheRowThatIsStillThere() {
        for (List<SyncHeader> local : Arrays.asList(
                Arrays.asList(live("p", 10), dead("p", 11)),
                Arrays.asList(dead("p", 11), live("p", 10)))) {
            assertTrue(plan(local, Collections.singletonList(dead("p", 11))).isEmpty());
            assertEquals(Collections.singletonMap("p", Action.UPLOAD),
                    plan(local, Collections.singletonList(live("p", 10))));
        }
    }

    @Test
    public void anyTwoVersionsHaveOneWinner() {
        SyncHeader[] versions = {live("p", 1), live("p", 2), dead("p", 1), dead("p", 2)};
        for (SyncHeader a : versions) {
            assertTrue(SyncPlanner.isNewer(a, null));
            for (SyncHeader b : versions) {
                assertEquals(a != b, SyncPlanner.isNewer(a, b) ^ SyncPlanner.isNewer(b, a));
            }
        }
        assertFalse(SyncPlanner.isNewer(live("p", 1), live("p", 1)));
    }
}
