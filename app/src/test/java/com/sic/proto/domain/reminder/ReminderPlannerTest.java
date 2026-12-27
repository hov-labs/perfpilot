package com.sic.proto.domain.reminder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class ReminderPlannerTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final long DAY = TimeUnit.DAYS.toMillis(1);
    private static final int TIPS = 10;

    private final List<Long> loaded = new ArrayList<>();
    private long nextId = 100;

    // ------------------------------------------------------------------ choice of the project

    @Test
    public void picksMostRecentUnfinishedProjectAndCountsSteps() {
        ProjectWithDetails old = project(1, "Old", NOW - 9 * DAY);
        part(old, true, true);
        part(old, true, false);
        ProjectWithDetails recent = project(2, "Blinker", NOW - 4 * DAY);
        part(recent, true, true);
        part(recent, true, true);
        part(recent, true, false);
        wire(recent, 7, RouteLayer.JUMPER, true);
        // Two bottom wires of one net are one step, done only when both are soldered.
        wire(recent, 8, RouteLayer.BOTTOM, true);
        wire(recent, 8, RouteLayer.BOTTOM, false);

        Reminder r = plan(-1, old, recent);

        assertEquals(Reminder.Kind.ASSEMBLY, r.kind);
        assertEquals(2, r.projectId);
        assertEquals("Blinker", r.projectName);
        assertEquals(3, r.doneSteps);
        // 1 jumper + 3 parts + 1 net + the final check.
        assertEquals(6, r.totalSteps);
        assertEquals("older projects are not loaded", Arrays.asList(2L), loaded);
    }

    @Test
    public void skipsFinishedAndEmptyProjectsForOlderUnfinishedOne() {
        ProjectWithDetails unfinished = project(1, "Unfinished", NOW - 9 * DAY);
        part(unfinished, true, true);
        part(unfinished, true, false);
        ProjectWithDetails finished = project(2, "Finished", NOW - 5 * DAY);
        part(finished, true, true);
        ProjectWithDetails empty = project(3, "Empty", NOW - 4 * DAY);

        Reminder r = plan(-1, unfinished, finished, empty);

        assertEquals(1, r.projectId);
        assertEquals(1, r.doneSteps);
        assertEquals(3, r.totalSteps);
    }

    @Test
    public void arrangedButNotStartedProjectCounts() {
        ProjectWithDetails p = project(1, "Ready", NOW);
        part(p, true, false);
        part(p, true, false);

        Reminder r = plan(-1, p);

        assertEquals(Reminder.Kind.ASSEMBLY, r.kind);
        assertEquals(0, r.doneSteps);
        assertEquals(3, r.totalSteps);
    }

    @Test
    public void halfPlacedProjectCountsOnlyWhenRoutedOrStarted() {
        ProjectWithDetails p = project(1, "Half", NOW);
        part(p, true, false);
        part(p, false, false);
        assertEquals(Reminder.Kind.TIP, plan(-1, p).kind);

        wire(p, 7, RouteLayer.BOTTOM, false);
        assertEquals(Reminder.Kind.ASSEMBLY, plan(-1, p).kind);

        ProjectWithDetails started = project(2, "Started", NOW);
        part(started, true, true);
        part(started, true, false);
        part(started, false, false);
        assertEquals(Reminder.Kind.ASSEMBLY, plan(-1, started).kind);
    }

    // ------------------------------------------------------------------ tips

    @Test
    public void noUnfinishedAssemblyGivesTip() {
        ProjectWithDetails finished = project(1, "Finished", NOW);
        part(finished, true, true);
        wire(finished, 7, RouteLayer.BOTTOM, true);
        ProjectWithDetails unplaced = project(2, "Unplaced", NOW);
        part(unplaced, false, false);

        Reminder r = plan(3, finished, unplaced, project(3, "Empty", NOW));

        assertEquals(Reminder.Kind.TIP, r.kind);
        assertEquals(4, r.tipIndex);
        assertEquals(-1, r.projectId);
        assertEquals(Reminder.Kind.TIP, plan(-1).kind);
    }

    @Test
    public void projectDeletedMeanwhileIsSkipped() {
        ProjectEntity gone = project(1, "Gone", NOW).project;
        Reminder r = ReminderPlanner.plan(Arrays.asList(gone), id -> null, -1, TIPS);
        assertEquals(Reminder.Kind.TIP, r.kind);
    }

    @Test
    public void tipsRotateWithoutRepeats() {
        int last = -1;
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 3 * TIPS; i++) {
            int next = plan(last).tipIndex;
            assertNotEquals(last, next);
            assertTrue(next >= 0 && next < TIPS);
            if (i < TIPS) {
                assertTrue("every tip is shown before the first one repeats", seen.add(next));
            }
            last = next;
        }
        // The saved index may be outside the list after an update with fewer tips.
        assertTrue(ReminderPlanner.nextTipIndex(57, TIPS) < TIPS);
    }

    // ------------------------------------------------------------------ 3 days

    @Test
    public void inactiveOnlyAfterThreeDays() {
        assertFalse(ReminderPlanner.isInactive(NOW, NOW));
        assertFalse(ReminderPlanner.isInactive(NOW, NOW - 3 * DAY + 1));
        assertTrue(ReminderPlanner.isInactive(NOW, NOW - 3 * DAY));
        assertTrue(ReminderPlanner.isInactive(NOW, NOW - 30 * DAY));
        assertFalse("never opened", ReminderPlanner.isInactive(NOW, 0));
        assertFalse("clock set back", ReminderPlanner.isInactive(NOW, NOW + 5 * DAY));
    }

    @Test
    public void nextCheckIsThreeDaysAfterLastUseOrReminder() {
        assertEquals(NOW + 3 * DAY, ReminderPlanner.nextCheckAt(NOW, NOW, 0));
        assertEquals(NOW + 2 * DAY, ReminderPlanner.nextCheckAt(NOW, NOW - DAY, 0));
        // Reminded yesterday, the app is still closed: a reboot does not repeat it at once.
        assertEquals(NOW + 2 * DAY,
                ReminderPlanner.nextCheckAt(NOW, NOW - 10 * DAY, NOW - DAY));
        assertEquals("overdue", NOW + ReminderPlanner.OVERDUE_DELAY_MS,
                ReminderPlanner.nextCheckAt(NOW, NOW - 10 * DAY, 0));
        assertEquals("clock set back", NOW + 3 * DAY,
                ReminderPlanner.nextCheckAt(NOW, NOW + 40 * DAY, 0));
    }

    // ------------------------------------------------------------------ helpers

    private Reminder plan(int lastTip, ProjectWithDetails... projects) {
        List<ProjectEntity> list = new ArrayList<>();
        for (ProjectWithDetails p : projects) {
            list.add(p.project);
        }
        return ReminderPlanner.plan(list, id -> {
            loaded.add(id);
            for (ProjectWithDetails p : projects) {
                if (p.project.id == id) {
                    return p;
                }
            }
            return null;
        }, lastTip, TIPS);
    }

    private static ProjectWithDetails project(long id, String name, long updatedAt) {
        ProjectWithDetails d = new ProjectWithDetails();
        d.project = new ProjectEntity();
        d.project.id = id;
        d.project.name = name;
        d.project.updatedAt = updatedAt;
        d.components = new ArrayList<>();
        d.nets = new ArrayList<>();
        d.routeSegments = new ArrayList<>();
        return d;
    }

    private void part(ProjectWithDetails d, boolean placed, boolean assembled) {
        ComponentWithPins cwp = new ComponentWithPins();
        cwp.component = new ComponentInstanceEntity();
        cwp.component.id = nextId++;
        cwp.component.designator = "R" + cwp.component.id;
        cwp.component.isPlaced = placed;
        cwp.component.isAssembled = assembled;
        d.components.add(cwp);
    }

    private void wire(ProjectWithDetails d, long netId, RouteLayer layer, boolean completed) {
        RouteSegmentEntity s = new RouteSegmentEntity();
        s.id = nextId++;
        s.netId = netId;
        s.layer = layer;
        s.isCompleted = completed;
        d.routeSegments.add(s);
    }
}
