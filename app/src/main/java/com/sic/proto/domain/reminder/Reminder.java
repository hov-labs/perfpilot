package com.sic.proto.domain.reminder;

import androidx.annotation.NonNull;

/**
 * What the next reminder is about: an unfinished assembly or a soldering / layout tip. Immutable,
 * pure Java; texts are built by the UI from these fields.
 */
public final class Reminder {

    /** Subject of the reminder. */
    public enum Kind {
        /** "Continue assembling …": opens Screen 8 of the project. */
        ASSEMBLY,
        /** A soft "come back" reminder with a tip: opens Screen 1. */
        TIP
    }

    @NonNull
    public final Kind kind;

    /** {@link Kind#ASSEMBLY}: the project; {@code -1} otherwise. */
    public final long projectId;
    @NonNull
    public final String projectName;
    /** {@link Kind#ASSEMBLY}: finished steps. */
    public final int doneSteps;
    /** {@link Kind#ASSEMBLY}: all steps of the plan, as on Screen 8. */
    public final int totalSteps;

    /** {@link Kind#TIP}: index in the list of tips; {@code -1} otherwise. */
    public final int tipIndex;

    private Reminder(@NonNull Kind kind, long projectId, @NonNull String projectName,
            int doneSteps, int totalSteps, int tipIndex) {
        this.kind = kind;
        this.projectId = projectId;
        this.projectName = projectName;
        this.doneSteps = doneSteps;
        this.totalSteps = totalSteps;
        this.tipIndex = tipIndex;
    }

    @NonNull
    static Reminder assembly(long projectId, @NonNull String projectName, int doneSteps,
            int totalSteps) {
        return new Reminder(Kind.ASSEMBLY, projectId, projectName, doneSteps, totalSteps, -1);
    }

    @NonNull
    static Reminder tip(int tipIndex) {
        return new Reminder(Kind.TIP, -1L, "", 0, 0, tipIndex);
    }
}
