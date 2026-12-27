package com.sic.proto.domain.assembly;

import androidx.annotation.NonNull;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.domain.PartTraits;
import com.sic.proto.domain.export.ContinuityCheckBuilder;
import com.sic.proto.domain.export.SolderMapGrid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the ordered step-by-step assembly plan (Screen 8, user steps 12–13). Pure Java.
 *
 * <ol>
 *   <li>Phase 1 — {@code JUMPER} wires on the component side, one step per segment.</li>
 *   <li>Phase 2 — components from low to high: resistors / diodes → ICs → capacitors →
 *       transistors / LEDs → connectors / other; inside a group by body height, then by
 *       designator (natural order: R2 before R10). A trimmer goes with the capacitors and an
 *       upright 5 mm diode with the LEDs, by height.</li>
 *   <li>Phase 3 — perfboards only: bottom wires grouped by net, GND first, then POWER, then the
 *       rest. Skipped on an etched board: its copper tracks are already there.</li>
 *   <li>Phase 4 — multimeter check before power-on ({@link ContinuityCheckBuilder}).</li>
 * </ol>
 *
 * Only placed parts ({@code isPlaced}) take part; with none placed the plan is empty.
 *
 * <p>Hole labels: column letter {@code A, B, …, Z, AA…} = grid column counted from the left
 * edge of the component side ({@code x / gridStep}), row number {@code 1..N} = grid row from the
 * top edge ({@code y / gridStep + 1}).
 */
public final class AssemblyPlanBuilder {

    private AssemblyPlanBuilder() {
    }

    /** Builds all steps in assembly order. */
    @NonNull
    public static List<AssemblyStep> build(@NonNull ProjectWithDetails details) {
        ProjectEntity project = details.project;
        if (project == null) {
            throw new IllegalArgumentException("ProjectWithDetails.project must not be null");
        }
        int step = project.gridStepUnits > 0
                ? project.gridStepUnits : BoardGeometry.DEFAULT_GRID_STEP_UNITS;

        List<ComponentWithPins> placed = new ArrayList<>();
        for (ComponentWithPins cwp : details.getComponents()) {
            if (cwp != null && cwp.component != null && cwp.component.isPlaced) {
                placed.add(cwp);
            }
        }
        if (placed.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Long, NetEntity> nets = new LinkedHashMap<>();
        for (NetWithPins n : details.getNets()) {
            if (n != null && n.net != null) {
                nets.put(n.net.id, n.net);
            }
        }

        List<AssemblyStep> steps = new ArrayList<>();
        addJumperSteps(details.getRouteSegments(), nets, step, steps);
        addComponentSteps(placed, step, steps);
        if (project.boardType != BoardType.ETCHED_SINGLE) {
            addBottomNetSteps(details.getRouteSegments(), nets, placed, step, steps);
        }
        AssemblyStep.Builder fin = new AssemblyStep.Builder(AssemblyStep.Kind.FINAL_CHECK);
        fin.checks.addAll(ContinuityCheckBuilder.build(details));
        steps.add(fin.build());
        return Collections.unmodifiableList(steps);
    }

    /**
     * Index of the first step that is not done yet, so the screen resumes where the user stopped;
     * the last step (final check) when everything else is done; {@code 0} for an empty plan.
     */
    public static int findInitialStepIndex(@NonNull List<AssemblyStep> steps) {
        for (int i = 0; i < steps.size(); i++) {
            if (!steps.get(i).completed) {
                return i;
            }
        }
        return Math.max(0, steps.size() - 1);
    }

    /**
     * Grid label of a board point (ADR-008, same as the solder map PDF): the first interior hole
     * {@code (step, step)} is {@code "A1"}, e.g. {@code (762, 762)} with step 254 → {@code "C3"}.
     */
    @NonNull
    public static String holeLabel(int xUnits, int yUnits, int gridStepUnits) {
        return SolderMapGrid.holeLabel(SolderMapGrid.indexAt(xUnits, gridStepUnits),
                SolderMapGrid.indexAt(yUnits, gridStepUnits));
    }

    /** Assembly group of a category: lower groups are mounted first (lower parts first). */
    static int categoryGroup(@NonNull ComponentCategory category) {
        switch (category) {
            case RESISTOR:
            case DIODE:
                return 0;
            case IC:
                return 1;
            case CAPACITOR:
                return 2;
            case TRANSISTOR:
            case LED:
                return 3;
            case CONNECTOR:
            case OTHER:
            default:
                return 4;
        }
    }

    /** Assembly group of a part: tall relatives of flat parts wait until the ICs are in. */
    private static int partGroup(@NonNull ComponentWithPins cwp) {
        if (PartTraits.isTrimmer(cwp.template)) {
            return categoryGroup(ComponentCategory.CAPACITOR);
        }
        if (PartTraits.isUprightDiode(cwp.template)) {
            return categoryGroup(ComponentCategory.LED);
        }
        ComponentCategory category = category(cwp);
        return category == ComponentCategory.OTHER
                ? heightGroup(cwp.component.bodyHeightUnits) : categoryGroup(category);
    }

    /**
     * Group of an {@code OTHER} part, which can be a flat crystal or a tall relay: it joins the
     * parts of about its height. An unknown height goes last.
     */
    private static int heightGroup(int bodyHeightUnits) {
        if (bodyHeightUnits <= 0 || bodyHeightUnits > 860) {
            return categoryGroup(ComponentCategory.OTHER);
        }
        if (bodyHeightUnits <= 400) {
            return categoryGroup(ComponentCategory.IC);
        }
        return categoryGroup(bodyHeightUnits <= 650
                ? ComponentCategory.CAPACITOR : ComponentCategory.LED);
    }

    /** Order of bottom-net steps: GND, POWER, HIGH_CURRENT, then everything else. */
    static int netRank(NetType type) {
        if (type == NetType.GND) {
            return 0;
        }
        if (type == NetType.POWER) {
            return 1;
        }
        if (type == NetType.HIGH_CURRENT) {
            return 2;
        }
        return 3;
    }

    /** Natural designator order: {@code R2 < R10 < U1}, case-insensitive prefix. */
    static int compareNatural(@NonNull String a, @NonNull String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (Character.isDigit(ca) && Character.isDigit(cb)) {
                int si = i;
                int sj = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) {
                    i++;
                }
                while (j < b.length() && Character.isDigit(b.charAt(j))) {
                    j++;
                }
                String na = a.substring(si, i).replaceFirst("^0+(?=.)", "");
                String nb = b.substring(sj, j).replaceFirst("^0+(?=.)", "");
                if (na.length() != nb.length()) {
                    return Integer.compare(na.length(), nb.length());
                }
                int c = na.compareTo(nb);
                if (c != 0) {
                    return c;
                }
            } else {
                int c = Character.compare(Character.toUpperCase(ca), Character.toUpperCase(cb));
                if (c != 0) {
                    return c;
                }
                i++;
                j++;
            }
        }
        return Integer.compare(a.length() - i, b.length() - j);
    }

    // ------------------------------------------------------------------ phases

    private static void addJumperSteps(@NonNull List<RouteSegmentEntity> routes,
            @NonNull Map<Long, NetEntity> nets, int step, @NonNull List<AssemblyStep> out) {
        List<RouteSegmentEntity> jumpers = new ArrayList<>();
        for (RouteSegmentEntity s : routes) {
            if (s != null && s.layer == RouteLayer.JUMPER) {
                jumpers.add(s);
            }
        }
        Collections.sort(jumpers, (a, b) -> {
            int c = compareNatural(netName(nets, a.netId), netName(nets, b.netId));
            return c != 0 ? c : Long.compare(a.id, b.id);
        });
        for (RouteSegmentEntity s : jumpers) {
            AssemblyStep.Builder b = new AssemblyStep.Builder(AssemblyStep.Kind.JUMPER);
            NetEntity net = nets.get(s.netId);
            b.netId = s.netId;
            b.netName = netName(nets, s.netId);
            b.netType = net != null ? net.netType : null;
            b.segmentIds.add(s.id);
            b.holes.add(new AssemblyStep.Hole(s.x1Units, s.y1Units,
                    holeLabel(s.x1Units, s.y1Units, step)));
            b.holes.add(new AssemblyStep.Hole(s.x2Units, s.y2Units,
                    holeLabel(s.x2Units, s.y2Units, step)));
            b.completed = s.isCompleted;
            out.add(b.build());
        }
    }

    private static void addComponentSteps(@NonNull List<ComponentWithPins> placed, int step,
            @NonNull List<AssemblyStep> out) {
        List<ComponentWithPins> sorted = new ArrayList<>(placed);
        Collections.sort(sorted, Comparator
                .comparingInt((ComponentWithPins c) -> partGroup(c))
                .thenComparingInt(c -> c.component.bodyHeightUnits)
                .thenComparing((x, y) -> compareNatural(designator(x), designator(y)))
                .thenComparingLong(c -> c.component.id));
        for (ComponentWithPins cwp : sorted) {
            ComponentInstanceEntity c = cwp.component;
            AssemblyStep.Builder b = new AssemblyStep.Builder(AssemblyStep.Kind.COMPONENT);
            b.componentId = c.id;
            b.designator = designator(cwp);
            b.valueLabel = c.valueLabel != null ? c.valueLabel : "";
            b.category = category(cwp);
            b.polarized = cwp.template != null && cwp.template.isPolarized;
            b.completed = c.isAssembled;

            List<PinInstanceEntity> pins = sortedPins(cwp);
            int rot = rotation(c);
            int marker = 0;
            AssemblyStep.PolarityMark mark = AssemblyStep.PolarityMark.PIN1;
            for (int i = 0; i < pins.size(); i++) {
                PinRole role = pins.get(i).role;
                if (role == PinRole.ANODE) {
                    marker = i;
                    mark = AssemblyStep.PolarityMark.ANODE;
                    break;
                }
                if (role == PinRole.POWER_POS) {
                    marker = i;
                    mark = AssemblyStep.PolarityMark.PLUS;
                    break;
                }
            }
            for (int i = 0; i < pins.size(); i++) {
                PinInstanceEntity p = pins.get(i);
                IntPoint a = BoardGeometry.toBoardPinPosition(c.xUnits, c.yUnits, p.dxUnits,
                        p.dyUnits, rot);
                AssemblyStep.Hole hole = new AssemblyStep.Hole(a.xUnits, a.yUnits,
                        holeLabel(a.xUnits, a.yUnits, step));
                b.holes.add(hole);
                if (i == marker) {
                    b.markerHole = hole;
                }
            }
            b.polarityMark = b.polarized && !pins.isEmpty()
                    ? mark : AssemblyStep.PolarityMark.NONE;
            if (b.polarityMark == AssemblyStep.PolarityMark.NONE) {
                b.markerHole = null;
            }
            out.add(b.build());
        }
    }

    private static void addBottomNetSteps(@NonNull List<RouteSegmentEntity> routes,
            @NonNull Map<Long, NetEntity> nets, @NonNull List<ComponentWithPins> placed,
            int step, @NonNull List<AssemblyStep> out) {
        Map<Long, List<RouteSegmentEntity>> byNet = new LinkedHashMap<>();
        for (RouteSegmentEntity s : routes) {
            if (s == null || s.layer != RouteLayer.BOTTOM) {
                continue;
            }
            List<RouteSegmentEntity> list = byNet.get(s.netId);
            if (list == null) {
                list = new ArrayList<>();
                byNet.put(s.netId, list);
            }
            list.add(s);
        }
        List<Long> netIds = new ArrayList<>(byNet.keySet());
        Collections.sort(netIds, (a, b) -> {
            NetEntity na = nets.get(a);
            NetEntity nb = nets.get(b);
            int c = Integer.compare(netRank(na != null ? na.netType : null),
                    netRank(nb != null ? nb.netType : null));
            if (c != 0) {
                return c;
            }
            c = compareNatural(netName(nets, a), netName(nets, b));
            return c != 0 ? c : Long.compare(a, b);
        });

        // Placed pins of every net, in designator order.
        List<ComponentWithPins> byDesignator = new ArrayList<>(placed);
        Collections.sort(byDesignator, (x, y) -> compareNatural(designator(x), designator(y)));

        for (Long netId : netIds) {
            List<RouteSegmentEntity> segs = byNet.get(netId);
            NetEntity net = nets.get(netId);
            AssemblyStep.Builder b = new AssemblyStep.Builder(AssemblyStep.Kind.BOTTOM_NET);
            b.netId = netId;
            b.netName = netName(nets, netId);
            b.netType = net != null ? net.netType : null;
            boolean done = !segs.isEmpty();
            for (RouteSegmentEntity s : segs) {
                b.segmentIds.add(s.id);
                done &= s.isCompleted;
            }
            b.completed = done;
            for (ComponentWithPins cwp : byDesignator) {
                ComponentInstanceEntity c = cwp.component;
                int rot = rotation(c);
                for (PinInstanceEntity p : sortedPins(cwp)) {
                    if (p.netId == null || p.netId.longValue() != netId) {
                        continue;
                    }
                    b.pinLabels.add(designator(cwp) + ":" + p.pinNumber);
                    IntPoint a = BoardGeometry.toBoardPinPosition(c.xUnits, c.yUnits,
                            p.dxUnits, p.dyUnits, rot);
                    b.holes.add(new AssemblyStep.Hole(a.xUnits, a.yUnits,
                            holeLabel(a.xUnits, a.yUnits, step)));
                }
            }
            out.add(b.build());
        }
    }

    // ------------------------------------------------------------------ helpers

    @NonNull
    private static ComponentCategory category(@NonNull ComponentWithPins cwp) {
        return cwp.template != null && cwp.template.category != null
                ? cwp.template.category : ComponentCategory.OTHER;
    }

    @NonNull
    private static String designator(@NonNull ComponentWithPins cwp) {
        return cwp.component.designator != null ? cwp.component.designator : "";
    }

    @NonNull
    private static String netName(@NonNull Map<Long, NetEntity> nets, long netId) {
        NetEntity n = nets.get(netId);
        return n != null && n.name != null ? n.name : "";
    }

    private static int rotation(@NonNull ComponentInstanceEntity c) {
        return BoardGeometry.isValidRotationDeg(c.rotationDeg)
                ? BoardGeometry.normalizeRotationDeg(c.rotationDeg) : 0;
    }

    @NonNull
    private static List<PinInstanceEntity> sortedPins(@NonNull ComponentWithPins cwp) {
        List<PinInstanceEntity> pins = new ArrayList<>(cwp.getPins());
        Collections.sort(pins, (a, b) -> Integer.compare(a.pinNumber, b.pinNumber));
        return pins;
    }
}
