package com.sic.proto.domain.reminder;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.domain.assembly.AssemblyPlanBuilder;
import com.sic.proto.domain.assembly.AssemblyStep;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.LongFunction;

/**
 * Decides when to remind the user about the app and what to say. Pure Java.
 *
 * <p>A reminder is due after {@link #INACTIVITY_MS} without opening the app. It is about the most
 * recently changed project whose assembly is not finished; without one it is the next tip.
 */
public final class ReminderPlanner {

    /** The app must stay closed this long before a reminder is shown: 3 days. */
    public static final long INACTIVITY_MS = TimeUnit.DAYS.toMillis(3);

    /** Delay of a check that is already overdue (the phone was off at that time). */
    static final long OVERDUE_DELAY_MS = TimeUnit.MINUTES.toMillis(15);

    private ReminderPlanner() {
    }

    // ------------------------------------------------------------------ when

    /** {@code true} when the app was last opened 3 days ago or earlier. */
    public static boolean isInactive(long nowMs, long lastActiveMs) {
        return lastActiveMs > 0 && nowMs - lastActiveMs >= INACTIVITY_MS;
    }

    /**
     * Time of the next check: 3 days after the app was last opened or the last reminder was shown,
     * whichever is later. An overdue check runs soon; a clock that was set back does not postpone
     * it by more than 3 days.
     */
    public static long nextCheckAt(long nowMs, long lastActiveMs, long lastReminderMs) {
        long due = Math.max(lastActiveMs, lastReminderMs) + INACTIVITY_MS;
        return Math.max(nowMs + OVERDUE_DELAY_MS, Math.min(due, nowMs + INACTIVITY_MS));
    }

    // ------------------------------------------------------------------ what

    /**
     * Picks the reminder.
     *
     * @param projects     all projects, in any order
     * @param loader       loads a project with all its details, {@code null} if it is gone; called
     *                     from the most recently changed project until one fits
     * @param lastTipIndex index of the previous tip, {@code -1} if there was none
     * @param tipCount     number of tips, at least 1
     */
    @NonNull
    public static Reminder plan(@NonNull List<ProjectEntity> projects,
            @NonNull LongFunction<ProjectWithDetails> loader, int lastTipIndex, int tipCount) {
        List<ProjectEntity> recentFirst = new ArrayList<>(projects);
        Collections.sort(recentFirst, (a, b) -> {
            int c = Long.compare(b.updatedAt, a.updatedAt);
            return c != 0 ? c : Long.compare(b.id, a.id);
        });
        for (ProjectEntity project : recentFirst) {
            ProjectWithDetails details = loader.apply(project.id);
            Reminder reminder = details != null ? unfinishedAssembly(details) : null;
            if (reminder != null) {
                return reminder;
            }
        }
        return Reminder.tip(nextTipIndex(lastTipIndex, tipCount));
    }

    /** Next tip in turn, so the same tip is never shown twice in a row. */
    static int nextTipIndex(int lastTipIndex, int tipCount) {
        if (tipCount <= 0) {
            throw new IllegalArgumentException("tipCount must be positive");
        }
        return lastTipIndex < 0 ? 0 : (lastTipIndex + 1) % tipCount;
    }

    /**
     * Reminder about this project, or {@code null} when there is nothing to assemble yet or
     * everything is done. The total is the number of steps on Screen 8. Its last step, the
     * multimeter check, has no saved state, so the assembly is finished without it.
     */
    @Nullable
    private static Reminder unfinishedAssembly(@NonNull ProjectWithDetails details) {
        if (details.project == null) {
            return null;
        }
        List<AssemblyStep> steps = AssemblyPlanBuilder.build(details);
        int done = 0;
        boolean finished = true;
        for (AssemblyStep step : steps) {
            if (step.completed) {
                done++;
            } else if (step.kind != AssemblyStep.Kind.FINAL_CHECK) {
                finished = false;
            }
        }
        if (finished || (done == 0 && !isLayoutReady(details))) {
            return null;
        }
        return Reminder.assembly(details.project.id, details.project.name, done, steps.size());
    }

    /** Assembly can start: the board is routed or every part is on it. */
    private static boolean isLayoutReady(@NonNull ProjectWithDetails details) {
        if (!details.getRouteSegments().isEmpty()) {
            return true;
        }
        for (ComponentWithPins cwp : details.getComponents()) {
            if (cwp != null && cwp.component != null && !cwp.component.isPlaced) {
                return false;
            }
        }
        return true;
    }
}
