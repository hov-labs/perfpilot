package com.sic.proto.ui.board;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.repository.ProtoRepository;
import com.sic.proto.domain.placement.ComponentPose;
import com.sic.proto.domain.placement.PlacementResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Glue between the auto-placement engine ({@code domain.placement}) and the board editor:
 * an immutable "before" snapshot for Undo and the conversion of a {@link PlacementResult} into
 * repository updates. Pure Java.
 */
public final class AutoArrange {

    private AutoArrange() {
    }

    /** Position and flags of one part before auto-placement. */
    public static final class Entry {
        public final long componentId;
        public final int xUnits;
        public final int yUnits;
        public final int rotationDeg;
        public final boolean locked;
        public final boolean placed;

        public Entry(long componentId, int xUnits, int yUnits, int rotationDeg,
                boolean locked, boolean placed) {
            this.componentId = componentId;
            this.xUnits = xUnits;
            this.yUnits = yUnits;
            this.rotationDeg = rotationDeg;
            this.locked = locked;
            this.placed = placed;
        }

        /** The engine never moves a part that is locked and already on the board. */
        public boolean isFixed() {
            return locked && placed;
        }
    }

    /** Immutable copy of all parts' positions and flags, taken right before a run. */
    public static final class Snapshot {
        private final Map<Long, Entry> entries;

        public Snapshot(@NonNull List<Entry> entries) {
            Map<Long, Entry> map = new LinkedHashMap<>();
            for (Entry e : entries) {
                map.put(e.componentId, e);
            }
            this.entries = Collections.unmodifiableMap(map);
        }

        @NonNull
        public static Snapshot of(@NonNull List<BoardPart> parts) {
            List<Entry> list = new ArrayList<>(parts.size());
            for (BoardPart p : parts) {
                list.add(new Entry(p.id, p.xUnits, p.yUnits, p.rotationDeg, p.locked, p.placed));
            }
            return new Snapshot(list);
        }

        public int size() {
            return entries.size();
        }

        @Nullable
        public Entry find(long componentId) {
            return entries.get(componentId);
        }

        /** {@code true} if at least one part may be moved by the engine. */
        public boolean hasMovableParts() {
            for (Entry e : entries.values()) {
                if (!e.isFixed()) {
                    return true;
                }
            }
            return false;
        }

        /** {@code true} if every part was on the board (a "before → after" comparison makes sense). */
        public boolean allPlaced() {
            for (Entry e : entries.values()) {
                if (!e.placed) {
                    return false;
                }
            }
            return true;
        }

        /** Updates that bring every part back to this snapshot, including {@code isPlaced = false}. */
        @NonNull
        public List<ProtoRepository.PlacementUpdate> toRestoreUpdates() {
            List<ProtoRepository.PlacementUpdate> updates = new ArrayList<>(entries.size());
            for (Entry e : entries.values()) {
                updates.add(new ProtoRepository.PlacementUpdate(e.componentId, e.xUnits, e.yUnits,
                        e.rotationDeg, e.locked, e.placed));
            }
            return updates;
        }
    }

    /**
     * Converts the engine's poses into repository updates: every part ends up on the board
     * ({@code isPlaced = true}) and keeps the lock flag it had in {@code before}. Poses of parts
     * that are not in the snapshot (e.g. deleted meanwhile) are skipped.
     */
    @NonNull
    public static List<ProtoRepository.PlacementUpdate> toUpdates(
            @NonNull PlacementResult result, @NonNull Snapshot before) {
        List<ProtoRepository.PlacementUpdate> updates = new ArrayList<>(result.poses.size());
        for (ComponentPose pose : result.poses) {
            Entry old = before.find(pose.componentId);
            if (old == null) {
                continue;
            }
            updates.add(new ProtoRepository.PlacementUpdate(pose.componentId, pose.xUnits,
                    pose.yUnits, pose.rotationDeg, old.locked, true));
        }
        return updates;
    }
}
