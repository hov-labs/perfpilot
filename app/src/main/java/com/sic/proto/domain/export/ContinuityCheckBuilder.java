package com.sic.proto.domain.export;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure Java builder generating a pre-power multimeter verification checklist (Step 13):
 * <ul>
 *   <li>{@link CheckType#SHORT_CIRCUIT} ({@code ∞ Ω}): pairs between {@code POWER}/{@code HIGH_CURRENT}
 *       and {@code GND} nets to verify no short circuit before powering on;</li>
 *   <li>{@link CheckType#CONTINUITY} ({@code 0 Ω}): minimal spanning pairs connecting all pins of
 *       each net with {@code >= 2} pins to verify every solder joint conducts cleanly.</li>
 * </ul>
 */
public final class ContinuityCheckBuilder {

    private ContinuityCheckBuilder() {
    }

    public enum CheckType {
        /** Power-to-ground isolation check (expected: open circuit / no beep / ∞ Ω). */
        SHORT_CIRCUIT,
        /** Same-net continuity check (expected: closed circuit / beep / 0 Ω). */
        CONTINUITY
    }

    /** Single multimeter probe pair in the pre-power checklist. */
    public static final class CheckPair {
        @NonNull
        public final CheckType type;
        @NonNull
        public final String netLabel;
        @NonNull
        public final String pointA;
        @NonNull
        public final String pointB;

        public CheckPair(
                @NonNull CheckType type,
                @NonNull String netLabel,
                @NonNull String pointA,
                @NonNull String pointB) {
            this.type = type;
            this.netLabel = netLabel;
            this.pointA = pointA;
            this.pointB = pointB;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof CheckPair)) {
                return false;
            }
            CheckPair other = (CheckPair) obj;
            return type == other.type
                    && netLabel.equals(other.netLabel)
                    && pointA.equals(other.pointA)
                    && pointB.equals(other.pointB);
        }

        @Override
        public int hashCode() {
            return Objects.hash(type, netLabel, pointA, pointB);
        }

        @Override
        public String toString() {
            return type + " [" + netLabel + "]: " + pointA + " — " + pointB;
        }
    }

    /**
     * Builds the ordered checklist: short-circuit checks ({@code POWER} vs {@code GND}) first,
     * followed by continuity checks ({@code 0 Ω}) for every net with {@code >= 2} pins.
     */
    @NonNull
    public static List<CheckPair> build(@Nullable ProjectWithDetails project) {
        if (project == null) {
            return Collections.emptyList();
        }

        Map<Long, NetEntity> netsById = new LinkedHashMap<>();
        Map<Long, List<PinEndpoint>> pinsByNet = new LinkedHashMap<>();
        for (NetWithPins nwp : project.getNets()) {
            if (nwp != null && nwp.net != null) {
                netsById.put(nwp.net.id, nwp.net);
                pinsByNet.put(nwp.net.id, new ArrayList<>());
            }
        }

        for (ComponentWithPins cwp : project.getComponents()) {
            if (cwp == null || cwp.component == null) {
                continue;
            }
            ComponentInstanceEntity comp = cwp.component;
            ComponentCategory category = cwp.template != null
                    ? cwp.template.category
                    : ComponentCategory.OTHER;
            int rot = BoardGeometry.isValidRotationDeg(comp.rotationDeg)
                    ? BoardGeometry.normalizeRotationDeg(comp.rotationDeg)
                    : 0;

            for (PinInstanceEntity pin : cwp.getPins()) {
                if (pin.netId == null) {
                    continue;
                }
                List<PinEndpoint> list = pinsByNet.get(pin.netId);
                if (list == null) {
                    continue;
                }
                IntPoint abs = comp.isPlaced
                        ? BoardGeometry.toBoardPinPosition(
                                comp.xUnits, comp.yUnits, pin.dxUnits, pin.dyUnits, rot)
                        : null;
                list.add(new PinEndpoint(
                        comp.id,
                        comp.designator,
                        pin.pinNumber,
                        formatPinLabel(comp.designator, pin),
                        category == ComponentCategory.CONNECTOR,
                        abs));
            }
        }

        // Sort pins deterministically within each net.
        for (List<PinEndpoint> endpoints : pinsByNet.values()) {
            endpoints.sort((a, b) -> {
                int cmpDes = BomBuilder.compareDesignators(a.designator, b.designator);
                return cmpDes != 0 ? cmpDes : Integer.compare(a.pinNumber, b.pinNumber);
            });
        }

        List<CheckPair> result = new ArrayList<>();

        // 1. Short-circuit checks (POWER / HIGH_CURRENT against GND)
        List<NetEntity> powerNets = new ArrayList<>();
        List<NetEntity> gndNets = new ArrayList<>();
        for (NetEntity net : netsById.values()) {
            List<PinEndpoint> eps = pinsByNet.get(net.id);
            if (eps == null || eps.isEmpty()) {
                continue;
            }
            if (net.netType == NetType.POWER || net.netType == NetType.HIGH_CURRENT) {
                powerNets.add(net);
            } else if (net.netType == NetType.GND) {
                gndNets.add(net);
            }
        }

        for (NetEntity pNet : powerNets) {
            List<PinEndpoint> pPins = pinsByNet.get(pNet.id);
            for (NetEntity gNet : gndNets) {
                List<PinEndpoint> gPins = pinsByNet.get(gNet.id);
                PinEndpoint[] pair = pickBestShortTestPair(pPins, gPins);
                result.add(new CheckPair(
                        CheckType.SHORT_CIRCUIT,
                        pNet.name + " — " + gNet.name,
                        pair[0].label,
                        pair[1].label));
            }
        }

        // 2. Continuity checks (0 Ohm MST / chain per net with >= 2 pins)
        for (NetEntity net : netsById.values()) {
            List<PinEndpoint> eps = pinsByNet.get(net.id);
            if (eps == null || eps.size() < 2) {
                continue;
            }
            if (allPlaced(eps)) {
                addMstContinuityPairs(net.name, eps, result);
            } else {
                for (int i = 0; i + 1 < eps.size(); i++) {
                    result.add(new CheckPair(
                            CheckType.CONTINUITY,
                            net.name,
                            eps.get(i).label,
                            eps.get(i + 1).label));
                }
            }
        }

        return Collections.unmodifiableList(result);
    }

    private static PinEndpoint[] pickBestShortTestPair(
            @NonNull List<PinEndpoint> powerPins, @NonNull List<PinEndpoint> gndPins) {
        // Prefer two pins on the same connector (e.g. J1:1 — J1:2) for easiest probing.
        for (PinEndpoint p : powerPins) {
            if (!p.isConnector) {
                continue;
            }
            for (PinEndpoint g : gndPins) {
                if (g.componentId == p.componentId) {
                    return new PinEndpoint[]{p, g};
                }
            }
        }
        // Otherwise prefer any connector pin on each rail, falling back to first pin.
        PinEndpoint bestP = powerPins.get(0);
        for (PinEndpoint p : powerPins) {
            if (p.isConnector) {
                bestP = p;
                break;
            }
        }
        PinEndpoint bestG = gndPins.get(0);
        for (PinEndpoint g : gndPins) {
            if (g.isConnector) {
                bestG = g;
                break;
            }
        }
        return new PinEndpoint[]{bestP, bestG};
    }

    private static boolean allPlaced(@NonNull List<PinEndpoint> endpoints) {
        for (PinEndpoint ep : endpoints) {
            if (ep.pos == null) {
                return false;
            }
        }
        return true;
    }

    private static void addMstContinuityPairs(
            @NonNull String netName,
            @NonNull List<PinEndpoint> eps,
            @NonNull List<CheckPair> out) {
        int k = eps.size();
        boolean[] inMst = new boolean[k];
        int[] minDist = new int[k];
        int[] parent = new int[k];
        Arrays.fill(minDist, Integer.MAX_VALUE);
        Arrays.fill(parent, -1);

        inMst[0] = true;
        IntPoint p0 = eps.get(0).pos;
        for (int i = 1; i < k; i++) {
            IntPoint pi = eps.get(i).pos;
            minDist[i] = Math.abs(pi.xUnits - p0.xUnits) + Math.abs(pi.yUnits - p0.yUnits);
            parent[i] = 0;
        }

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
            out.add(new CheckPair(
                    CheckType.CONTINUITY,
                    netName,
                    eps.get(parent[best]).label,
                    eps.get(best).label));

            IntPoint pb = eps.get(best).pos;
            for (int i = 1; i < k; i++) {
                if (!inMst[i]) {
                    IntPoint pi = eps.get(i).pos;
                    int d = Math.abs(pi.xUnits - pb.xUnits) + Math.abs(pi.yUnits - pb.yUnits);
                    if (d < minDist[i]) {
                        minDist[i] = d;
                        parent[i] = best;
                    }
                }
            }
        }
    }

    @NonNull
    private static String formatPinLabel(
            @NonNull String designator, @NonNull PinInstanceEntity pin) {
        String num = String.valueOf(pin.pinNumber);
        String name = pin.pinName != null ? pin.pinName.trim() : "";
        if (name.isEmpty() || name.equals(num)) {
            return designator + ":" + num;
        }
        return designator + ":" + num + " (" + name + ")";
    }

    private static final class PinEndpoint {
        final long componentId;
        final String designator;
        final int pinNumber;
        final String label;
        final boolean isConnector;
        @Nullable
        final IntPoint pos;

        PinEndpoint(
                long componentId,
                String designator,
                int pinNumber,
                String label,
                boolean isConnector,
                @Nullable IntPoint pos) {
            this.componentId = componentId;
            this.designator = designator;
            this.pinNumber = pinNumber;
            this.label = label;
            this.isConnector = isConnector;
            this.pos = pos;
        }
    }
}
