package com.sic.proto.domain.engineering;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.domain.routing.RoutedSegment;
import com.sic.proto.domain.routing.RoutingResult;
import com.sic.proto.domain.routing.WireLengthEstimate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Rule-based EMC placement and routing checker:
 * <ul>
 *   <li>{@code MISSING_DECOUPLING_CAP}: placed IC without a POWER+GND capacitor within 15 mm;</li>
 *   <li>{@code SENSITIVE_NET_TOO_LONG}: {@link NetType#SENSITIVE} net longer than 50 mm;</li>
 *   <li>{@code SENSITIVE_NEAR_HIGH_CURRENT}: {@code SENSITIVE} net closer than 5 mm to a
 *       {@link NetType#HIGH_CURRENT} net (by routed segments and/or placed pins).</li>
 * </ul>
 */
public final class EmcRuleChecker {
    /** Maximum distance from a placed IC to its decoupling capacitor (15.0 mm = 1500 units). */
    public static final int MAX_DECOUPLING_DISTANCE_UNITS = 1500;
    /** Maximum recommended length of a sensitive signal net (50.0 mm). */
    public static final double MAX_SENSITIVE_NET_LENGTH_MM = 50.0;
    /** Minimum separation between a sensitive net and a high-current net (5.0 mm = 500 units). */
    public static final int MIN_SENSITIVE_HIGH_CURRENT_DIST_UNITS = 500;

    private EmcRuleChecker() {
    }

    /**
     * Checks all EMC placement and routing rules on {@code project}.
     *
     * @param project project with placed components and nets
     * @param routing optional routing result; when {@code null}, falls back to pin Manhattan MST
     *                lengths and pin-to-pin distances
     * @return list of EMC warnings
     */
    @NonNull
    public static List<EngineeringFinding> check(
            @NonNull ProjectWithDetails project,
            @Nullable RoutingResult routing) {
        Map<Long, NetEntity> netsById = new HashMap<>();
        List<NetEntity> sensitiveNets = new ArrayList<>();
        List<NetEntity> highCurrentNets = new ArrayList<>();

        for (NetWithPins nwp : project.getNets()) {
            if (nwp == null || nwp.net == null) {
                continue;
            }
            NetEntity net = nwp.net;
            netsById.put(net.id, net);
            if (net.netType == NetType.SENSITIVE) {
                sensitiveNets.add(net);
            } else if (net.netType == NetType.HIGH_CURRENT) {
                highCurrentNets.add(net);
            }
        }

        List<PlacedPart> placedIcs = new ArrayList<>();
        List<PlacedPart> placedDecouplingCaps = new ArrayList<>();
        Map<Long, List<IntPoint>> placedPinsByNet = new HashMap<>();

        for (ComponentWithPins cwp : project.getComponents()) {
            if (cwp == null || cwp.component == null || !cwp.component.isPlaced) {
                continue;
            }
            ComponentInstanceEntity comp = cwp.component;
            ComponentCategory category = cwp.template != null
                    ? cwp.template.category
                    : ComponentCategory.OTHER;
            int rot = BoardGeometry.isValidRotationDeg(comp.rotationDeg)
                    ? BoardGeometry.normalizeRotationDeg(comp.rotationDeg)
                    : 0;

            boolean hasPowerPin = false;
            boolean hasGndPin = false;
            for (PinInstanceEntity pin : cwp.getPins()) {
                if (pin.netId == null) {
                    continue;
                }
                NetEntity net = netsById.get(pin.netId);
                if (net == null) {
                    continue;
                }
                IntPoint absPin = BoardGeometry.toBoardPinPosition(
                        comp.xUnits, comp.yUnits, pin.dxUnits, pin.dyUnits, rot);
                placedPinsByNet.computeIfAbsent(net.id, k -> new ArrayList<>()).add(absPin);
                if (net.netType == NetType.POWER || net.netType == NetType.HIGH_CURRENT) {
                    hasPowerPin = true;
                } else if (net.netType == NetType.GND) {
                    hasGndPin = true;
                }
            }

            if (category == ComponentCategory.IC) {
                placedIcs.add(new PlacedPart(comp.designator, ThermalAnalyzer.computeBounds(cwp)));
            } else if (category == ComponentCategory.CAPACITOR && hasPowerPin && hasGndPin) {
                placedDecouplingCaps.add(
                        new PlacedPart(comp.designator, ThermalAnalyzer.computeBounds(cwp)));
            }
        }

        List<EngineeringFinding> findings = new ArrayList<>();

        // 1. MISSING_DECOUPLING_CAP for every placed IC
        for (PlacedPart ic : placedIcs) {
            boolean hasCloseCap = false;
            for (PlacedPart cap : placedDecouplingCaps) {
                double distUnits = ThermalAnalyzer.rectDistanceUnits(ic.bounds, cap.bounds);
                if (distUnits <= MAX_DECOUPLING_DISTANCE_UNITS + 1e-9) {
                    hasCloseCap = true;
                    break;
                }
            }
            if (!hasCloseCap) {
                findings.add(new EngineeringFinding(
                        EngineeringFinding.Severity.WARNING,
                        EngineeringFinding.Category.EMC,
                        EngineeringFinding.Code.MISSING_DECOUPLING_CAP,
                        ic.designator,
                        ic.designator,
                        fmt1(MAX_DECOUPLING_DISTANCE_UNITS / (double) BoardGeometry.UNITS_PER_MM)));
            }
        }

        // Index routed segments by net if routing is available.
        Map<Long, List<RoutedSegment>> segmentsByNet = new HashMap<>();
        if (routing != null) {
            for (RoutedSegment seg : routing.segments) {
                segmentsByNet.computeIfAbsent(seg.netId, k -> new ArrayList<>()).add(seg);
            }
        }

        // 2. SENSITIVE_NET_TOO_LONG (> 50 mm)
        for (NetEntity sNet : sensitiveNets) {
            double lengthMm = resolveNetLengthMm(sNet.id, routing, placedPinsByNet.get(sNet.id));
            if (lengthMm > MAX_SENSITIVE_NET_LENGTH_MM + 1e-9) {
                findings.add(new EngineeringFinding(
                        EngineeringFinding.Severity.WARNING,
                        EngineeringFinding.Category.EMC,
                        EngineeringFinding.Code.SENSITIVE_NET_TOO_LONG,
                        sNet.name,
                        sNet.name,
                        fmt2(lengthMm),
                        fmt1(MAX_SENSITIVE_NET_LENGTH_MM)));
            }
        }

        // 3. SENSITIVE_NEAR_HIGH_CURRENT (< 5 mm)
        for (NetEntity sNet : sensitiveNets) {
            List<IntPoint> sPins = placedPinsByNet.get(sNet.id);
            List<RoutedSegment> sSegs = segmentsByNet.get(sNet.id);

            for (NetEntity hcNet : highCurrentNets) {
                List<IntPoint> hcPins = placedPinsByNet.get(hcNet.id);
                List<RoutedSegment> hcSegs = segmentsByNet.get(hcNet.id);

                double minDistUnits = minDistanceBetweenNetsUnits(sPins, sSegs, hcPins, hcSegs);
                if (minDistUnits < MIN_SENSITIVE_HIGH_CURRENT_DIST_UNITS - 1e-9) {
                    findings.add(new EngineeringFinding(
                            EngineeringFinding.Severity.WARNING,
                            EngineeringFinding.Category.EMC,
                            EngineeringFinding.Code.SENSITIVE_NEAR_HIGH_CURRENT,
                            sNet.name,
                            sNet.name,
                            hcNet.name,
                            fmt2(minDistUnits / BoardGeometry.UNITS_PER_MM),
                            fmt1(MIN_SENSITIVE_HIGH_CURRENT_DIST_UNITS
                                    / (double) BoardGeometry.UNITS_PER_MM)));
                }
            }
        }

        return findings;
    }

    private static double resolveNetLengthMm(
            long netId,
            @Nullable RoutingResult routing,
            @Nullable List<IntPoint> placedPins) {
        if (routing != null) {
            WireLengthEstimate est = routing.findWireEstimate(netId);
            if (est != null) {
                return est.routeLengthMm;
            }
        }
        if (placedPins == null || placedPins.size() < 2) {
            return 0.0;
        }
        return manhattanMstLengthUnits(placedPins) / (double) BoardGeometry.UNITS_PER_MM;
    }

    private static long manhattanMstLengthUnits(@NonNull List<IntPoint> pts) {
        int k = pts.size();
        boolean[] inMst = new boolean[k];
        int[] minDist = new int[k];
        Arrays.fill(minDist, Integer.MAX_VALUE);
        inMst[0] = true;
        IntPoint p0 = pts.get(0);
        for (int i = 1; i < k; i++) {
            IntPoint pi = pts.get(i);
            minDist[i] = Math.abs(pi.xUnits - p0.xUnits) + Math.abs(pi.yUnits - p0.yUnits);
        }
        long sum = 0L;
        for (int step = 1; step < k; step++) {
            int best = -1;
            int bestD = Integer.MAX_VALUE;
            for (int i = 1; i < k; i++) {
                if (!inMst[i] && minDist[i] < bestD) {
                    bestD = minDist[i];
                    best = i;
                }
            }
            if (best < 0) {
                break;
            }
            inMst[best] = true;
            sum += bestD;
            IntPoint pb = pts.get(best);
            for (int i = 1; i < k; i++) {
                if (!inMst[i]) {
                    IntPoint pi = pts.get(i);
                    int d = Math.abs(pi.xUnits - pb.xUnits) + Math.abs(pi.yUnits - pb.yUnits);
                    if (d < minDist[i]) {
                        minDist[i] = d;
                    }
                }
            }
        }
        return sum;
    }

    private static double minDistanceBetweenNetsUnits(
            @Nullable List<IntPoint> pinsA,
            @Nullable List<RoutedSegment> segsA,
            @Nullable List<IntPoint> pinsB,
            @Nullable List<RoutedSegment> segsB) {
        double minDist = Double.POSITIVE_INFINITY;

        if (pinsA != null && pinsB != null) {
            for (IntPoint a : pinsA) {
                for (IntPoint b : pinsB) {
                    double d = Math.hypot(a.xUnits - b.xUnits, a.yUnits - b.yUnits);
                    if (d < minDist) {
                        minDist = d;
                    }
                }
            }
        }

        if (segsA != null && segsB != null) {
            for (RoutedSegment a : segsA) {
                for (RoutedSegment b : segsB) {
                    double d = segmentToSegmentDistance(
                            a.x1Units, a.y1Units, a.x2Units, a.y2Units,
                            b.x1Units, b.y1Units, b.x2Units, b.y2Units);
                    if (d < minDist) {
                        minDist = d;
                    }
                }
            }
        }

        if (segsA != null && pinsB != null) {
            for (RoutedSegment a : segsA) {
                for (IntPoint b : pinsB) {
                    double d = pointToSegmentDistance(
                            b.xUnits, b.yUnits, a.x1Units, a.y1Units, a.x2Units, a.y2Units);
                    if (d < minDist) {
                        minDist = d;
                    }
                }
            }
        }

        if (pinsA != null && segsB != null) {
            for (IntPoint a : pinsA) {
                for (RoutedSegment b : segsB) {
                    double d = pointToSegmentDistance(
                            a.xUnits, a.yUnits, b.x1Units, b.y1Units, b.x2Units, b.y2Units);
                    if (d < minDist) {
                        minDist = d;
                    }
                }
            }
        }

        return minDist;
    }

    static double segmentToSegmentDistance(
            int ax, int ay, int bx, int by,
            int cx, int cy, int dx, int dy) {
        if (segmentsTouchOrIntersect(ax, ay, bx, by, cx, cy, dx, dy)) {
            return 0.0;
        }
        double d1 = pointToSegmentDistance(ax, ay, cx, cy, dx, dy);
        double d2 = pointToSegmentDistance(bx, by, cx, cy, dx, dy);
        double d3 = pointToSegmentDistance(cx, cy, ax, ay, bx, by);
        double d4 = pointToSegmentDistance(dx, dy, ax, ay, bx, by);
        return Math.min(Math.min(d1, d2), Math.min(d3, d4));
    }

    static double pointToSegmentDistance(int px, int py, int ax, int ay, int bx, int by) {
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        if (lenSq <= 0.0) {
            return Math.hypot(px - ax, py - ay);
        }
        double t = ((px - ax) * dx + (py - ay) * dy) / lenSq;
        t = Math.max(0.0, Math.min(1.0, t));
        double projX = ax + t * dx;
        double projY = ay + t * dy;
        return Math.hypot(px - projX, py - projY);
    }

    private static boolean segmentsTouchOrIntersect(
            int ax, int ay, int bx, int by,
            int cx, int cy, int dx, int dy) {
        long o1 = orient(ax, ay, bx, by, cx, cy);
        long o2 = orient(ax, ay, bx, by, dx, dy);
        long o3 = orient(cx, cy, dx, dy, ax, ay);
        long o4 = orient(cx, cy, dx, dy, bx, by);

        if (((o1 > 0L && o2 < 0L) || (o1 < 0L && o2 > 0L))
                && ((o3 > 0L && o4 < 0L) || (o3 < 0L && o4 > 0L))) {
            return true;
        }
        if (o1 == 0L && onSegment(ax, ay, bx, by, cx, cy)) {
            return true;
        }
        if (o2 == 0L && onSegment(ax, ay, bx, by, dx, dy)) {
            return true;
        }
        if (o3 == 0L && onSegment(cx, cy, dx, dy, ax, ay)) {
            return true;
        }
        return o4 == 0L && onSegment(cx, cy, dx, dy, bx, by);
    }

    private static long orient(int ax, int ay, int bx, int by, int cx, int cy) {
        return (long) (bx - ax) * (cy - ay) - (long) (by - ay) * (cx - ax);
    }

    private static boolean onSegment(int ax, int ay, int bx, int by, int px, int py) {
        return px >= Math.min(ax, bx) && px <= Math.max(ax, bx)
                && py >= Math.min(ay, by) && py <= Math.max(ay, by);
    }

    private static String fmt1(double v) {
        return String.format(Locale.US, "%.1f", v);
    }

    private static String fmt2(double v) {
        return String.format(Locale.US, "%.2f", v);
    }

    private static final class PlacedPart {
        final String designator;
        final IntRect bounds;

        PlacedPart(String designator, IntRect bounds) {
            this.designator = designator;
            this.bounds = bounds;
        }
    }
}
