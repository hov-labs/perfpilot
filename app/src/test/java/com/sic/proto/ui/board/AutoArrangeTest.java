package com.sic.proto.ui.board;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.repository.ProtoRepository;
import com.sic.proto.domain.placement.ComponentPose;
import com.sic.proto.domain.placement.PlacementConfig;
import com.sic.proto.domain.placement.PlacementMetrics;
import com.sic.proto.domain.placement.PlacementProblem;
import com.sic.proto.domain.placement.PlacementResult;
import com.sic.proto.domain.placement.SimulatedAnnealingPlacer;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AutoArrangeTest {

    private static final int STEP = 254;

    private static PlacementResult result(ComponentPose... poses) {
        return new PlacementResult(Arrays.asList(poses), PlacementMetrics.ZERO,
                PlacementMetrics.ZERO, 10, 5L, false, true, null);
    }

    private static Map<Long, ProtoRepository.PlacementUpdate> byId(
            List<ProtoRepository.PlacementUpdate> updates) {
        Map<Long, ProtoRepository.PlacementUpdate> map = new HashMap<>();
        for (ProtoRepository.PlacementUpdate u : updates) {
            map.put(u.componentId, u);
        }
        return map;
    }

    /** Single-pin test part with a small body. */
    private static BoardPart part(long id, long netId, int x, int y, boolean locked,
            boolean placed) {
        return new BoardPart(id, "P" + id, "", new PartShape(100, 100, new int[] {0},
                new int[] {0}), 0, new long[] {netId}, x, y, 0, locked, placed);
    }

    // ------------------------------------------------------------ PlacementResult → updates

    @Test
    public void toUpdatesCopiesPosesMarksPlacedAndKeepsLockFlag() {
        AutoArrange.Snapshot before = new AutoArrange.Snapshot(Arrays.asList(
                new AutoArrange.Entry(1, 0, 0, 0, false, false),
                new AutoArrange.Entry(2, 508, 508, 90, true, true),
                new AutoArrange.Entry(3, 254, 0, 0, true, false)));
        List<ProtoRepository.PlacementUpdate> updates = AutoArrange.toUpdates(result(
                new ComponentPose(1, 762, 1016, 270),
                new ComponentPose(2, 508, 508, 90),
                new ComponentPose(3, 1270, 254, 180)), before);

        assertEquals(3, updates.size());
        Map<Long, ProtoRepository.PlacementUpdate> map = byId(updates);
        ProtoRepository.PlacementUpdate u1 = map.get(1L);
        assertEquals(762, u1.xUnits);
        assertEquals(1016, u1.yUnits);
        assertEquals(270, u1.rotationDeg);
        assertFalse(u1.isLocked);
        assertTrue(u1.isPlaced);

        ProtoRepository.PlacementUpdate u2 = map.get(2L);
        assertTrue(u2.isLocked);
        assertTrue(u2.isPlaced);
        assertEquals(508, u2.xUnits);
        assertEquals(90, u2.rotationDeg);

        // Locked but not yet on the board: placed now, still locked.
        ProtoRepository.PlacementUpdate u3 = map.get(3L);
        assertTrue(u3.isLocked);
        assertTrue(u3.isPlaced);
        assertEquals(180, u3.rotationDeg);
    }

    @Test
    public void toUpdatesSkipsPartsMissingFromSnapshot() {
        AutoArrange.Snapshot before = new AutoArrange.Snapshot(Collections.singletonList(
                new AutoArrange.Entry(1, 0, 0, 0, false, true)));
        List<ProtoRepository.PlacementUpdate> updates = AutoArrange.toUpdates(result(
                new ComponentPose(1, 254, 254, 0),
                new ComponentPose(99, 508, 508, 0)), before);
        assertEquals(1, updates.size());
        assertEquals(1L, updates.get(0).componentId);
    }

    // ------------------------------------------------------------ Undo snapshot

    @Test
    public void restoreUpdatesBringBackPositionsAndUnplacedState() {
        AutoArrange.Snapshot before = new AutoArrange.Snapshot(Arrays.asList(
                new AutoArrange.Entry(1, 254, 508, 90, false, true),
                new AutoArrange.Entry(2, 0, 0, 0, false, false),
                new AutoArrange.Entry(3, 1016, 762, 180, true, true)));
        Map<Long, ProtoRepository.PlacementUpdate> map = byId(before.toRestoreUpdates());

        assertEquals(3, map.size());
        ProtoRepository.PlacementUpdate u1 = map.get(1L);
        assertEquals(254, u1.xUnits);
        assertEquals(508, u1.yUnits);
        assertEquals(90, u1.rotationDeg);
        assertTrue(u1.isPlaced);
        assertFalse(u1.isLocked);

        assertFalse("previously unplaced part goes back off the board", map.get(2L).isPlaced);

        ProtoRepository.PlacementUpdate u3 = map.get(3L);
        assertTrue(u3.isLocked);
        assertTrue(u3.isPlaced);
        assertEquals(180, u3.rotationDeg);
    }

    @Test
    public void snapshotIsIndependentOfLaterEdits() {
        BoardPart p = part(1, 10, 254, 254, false, true);
        AutoArrange.Snapshot snapshot = AutoArrange.Snapshot.of(Collections.singletonList(p));
        p.xUnits = 2032;
        p.placed = false;
        p.locked = true;
        AutoArrange.Entry e = snapshot.find(1);
        assertNotNull(e);
        assertEquals(254, e.xUnits);
        assertTrue(e.placed);
        assertFalse(e.locked);
        assertNull(snapshot.find(2));
    }

    @Test
    public void movableAndAllPlacedChecks() {
        AutoArrange.Snapshot allLocked = new AutoArrange.Snapshot(Arrays.asList(
                new AutoArrange.Entry(1, 0, 0, 0, true, true),
                new AutoArrange.Entry(2, 254, 0, 0, true, true)));
        assertFalse(allLocked.hasMovableParts());
        assertTrue(allLocked.allPlaced());

        AutoArrange.Snapshot oneFree = new AutoArrange.Snapshot(Arrays.asList(
                new AutoArrange.Entry(1, 0, 0, 0, true, true),
                new AutoArrange.Entry(2, 254, 0, 0, false, false)));
        assertTrue(oneFree.hasMovableParts());
        assertFalse(oneFree.allPlaced());

        assertFalse(new AutoArrange.Snapshot(Collections.emptyList()).hasMovableParts());
    }

    // ------------------------------------------------------------ engine round trip

    @Test
    public void engineResultConvertsWithLockedPartUntouched() {
        // Resistor: pins 4 steps apart; J1 locked at (254, 254).
        List<IntPoint> resistorPins = Arrays.asList(new IntPoint(0, 0), new IntPoint(4 * STEP, 0));
        List<PlacementProblem.ComponentSpec> specs = new ArrayList<>();
        specs.add(new PlacementProblem.ComponentSpec(1, "J1", ComponentCategory.CONNECTOR,
                STEP, 2 * STEP, Arrays.asList(new IntPoint(0, 0), new IntPoint(0, STEP)),
                STEP, STEP, 0, true, true));
        for (int i = 0; i < 4; i++) {
            specs.add(new PlacementProblem.ComponentSpec(10 + i, "R" + (i + 1),
                    ComponentCategory.RESISTOR, 4 * STEP, STEP, resistorPins, 0, 0, 0, false,
                    false));
        }
        List<PlacementProblem.NetSpec> nets = Arrays.asList(
                new PlacementProblem.NetSpec(100, "A", Arrays.asList(
                        new PlacementProblem.PinRef(0, 0), new PlacementProblem.PinRef(1, 0),
                        new PlacementProblem.PinRef(2, 0))),
                new PlacementProblem.NetSpec(101, "B", Arrays.asList(
                        new PlacementProblem.PinRef(0, 1), new PlacementProblem.PinRef(3, 1),
                        new PlacementProblem.PinRef(4, 1))));
        PlacementProblem problem = new PlacementProblem(20 * STEP, 20 * STEP, STEP, specs, nets);
        PlacementResult result = new SimulatedAnnealingPlacer().place(problem,
                PlacementConfig.builder().seed(7L).timeBudgetMs(500L).build(), null);
        assertTrue(result.feasible);

        List<AutoArrange.Entry> entries = new ArrayList<>();
        for (PlacementProblem.ComponentSpec s : specs) {
            entries.add(new AutoArrange.Entry(s.componentId, s.initialXUnits, s.initialYUnits,
                    s.initialRotationDeg, s.locked, s.placed));
        }
        AutoArrange.Snapshot before = new AutoArrange.Snapshot(entries);
        Map<Long, ProtoRepository.PlacementUpdate> map = byId(AutoArrange.toUpdates(result,
                before));

        assertEquals(5, map.size());
        ProtoRepository.PlacementUpdate j1 = map.get(1L);
        assertEquals(STEP, j1.xUnits);
        assertEquals(STEP, j1.yUnits);
        assertTrue(j1.isLocked);
        for (long id = 10; id < 14; id++) {
            assertTrue(map.get(id).isPlaced);
            assertFalse(map.get(id).isLocked);
        }
        // Undo goes back to "not placed" for the resistors.
        for (ProtoRepository.PlacementUpdate u : before.toRestoreUpdates()) {
            assertEquals(u.componentId == 1L, u.isPlaced);
        }
    }

    // ------------------------------------------------------------ editor metrics

    @Test
    public void metricsCountCrossingAirWiresOfPlacedPartsOnly() {
        // Net 1: (508,508)–(2032,2032); net 2: (2032,508)–(508,2032): the diagonals cross once.
        List<BoardPart> parts = new ArrayList<>(Arrays.asList(
                part(1, 1, 508, 508, false, true),
                part(2, 1, 2032, 2032, false, true),
                part(3, 2, 2032, 508, false, true),
                part(4, 2, 508, 2032, false, true)));
        PlacementMetrics m = BoardMetrics.evaluate(20 * STEP, 20 * STEP, STEP, parts);
        assertNotNull(m);
        assertEquals(1, m.estimatedJumpers);
        assertEquals(4 * 1524 / 100.0, m.totalWireLengthMm, 1e-9);

        parts.get(3).placed = false;
        PlacementMetrics partial = BoardMetrics.evaluate(20 * STEP, 20 * STEP, STEP, parts);
        assertNotNull(partial);
        assertEquals(0, partial.estimatedJumpers);
        assertEquals(2 * 1524 / 100.0, partial.totalWireLengthMm, 1e-9);

        for (BoardPart p : parts) {
            p.placed = false;
        }
        assertEquals(PlacementMetrics.ZERO,
                BoardMetrics.evaluate(20 * STEP, 20 * STEP, STEP, parts));
    }
}
