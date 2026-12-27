package com.sic.proto.data.sync;

import java.util.HashMap;
import java.util.Map;

/**
 * Projects that are open on a screen now. Sync does not replace them: a screen holds the ids of
 * parts and nets, and a cloud version comes with new ones. They are updated by the next sync.
 */
public final class OpenProjects {

    /** Number of screens by project id. */
    private static final Map<Long, Integer> SCREENS = new HashMap<>();

    private OpenProjects() {
    }

    public static synchronized void open(long projectId) {
        SCREENS.merge(projectId, 1, Integer::sum);
    }

    public static synchronized void close(long projectId) {
        SCREENS.computeIfPresent(projectId, (id, count) -> count > 1 ? count - 1 : null);
    }

    static synchronized boolean isOpen(long projectId) {
        return SCREENS.containsKey(projectId);
    }
}
