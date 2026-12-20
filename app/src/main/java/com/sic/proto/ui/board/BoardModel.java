package com.sic.proto.ui.board;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.domain.placement.PlacementMetrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything the board editor shows for one project. Pure Java (no Android views). */
public final class BoardModel {

    public final int boardWidthUnits;
    public final int boardHeightUnits;
    public final int gridStepUnits;
    @NonNull
    public final BoardType boardType;
    @NonNull
    public final List<BoardPart> parts;
    @NonNull
    final Map<Long, NetType> netTypes;
    @NonNull
    public final List<RouteSegmentEntity> routeSegments;

    private RatsnestBuilder.Result ratsnest = RatsnestBuilder.build(Collections.emptyList());
    private int overlapCount;
    private int jumpers = -1;
    private double wireLengthMm;

    BoardModel(int boardWidthUnits, int boardHeightUnits, int gridStepUnits,
            @NonNull BoardType boardType, @NonNull List<BoardPart> parts,
            @NonNull Map<Long, NetType> netTypes) {
        this(boardWidthUnits, boardHeightUnits, gridStepUnits, boardType, parts, netTypes,
                Collections.emptyList());
    }

    BoardModel(int boardWidthUnits, int boardHeightUnits, int gridStepUnits,
            @NonNull BoardType boardType, @NonNull List<BoardPart> parts,
            @NonNull Map<Long, NetType> netTypes,
            @NonNull List<RouteSegmentEntity> routeSegments) {
        this.boardWidthUnits = boardWidthUnits;
        this.boardHeightUnits = boardHeightUnits;
        this.gridStepUnits = gridStepUnits > 0 ? gridStepUnits : 254;
        this.boardType = boardType;
        this.parts = parts;
        this.netTypes = netTypes;
        this.routeSegments = Collections.unmodifiableList(new ArrayList<>(routeSegments));
        refreshDerived();
    }

    /** Builds the model from the Room aggregate. */
    @NonNull
    public static BoardModel from(@NonNull ProjectWithDetails details) {
        ProjectEntity project = details.project;
        Map<Long, NetType> netTypes = new HashMap<>();
        for (NetWithPins n : details.getNets()) {
            if (n.net != null) {
                netTypes.put(n.net.id, n.net.netType);
            }
        }
        List<BoardPart> parts = new ArrayList<>();
        for (ComponentWithPins cwp : details.getComponents()) {
            ComponentInstanceEntity c = cwp.component;
            if (c == null) {
                continue;
            }
            List<PinInstanceEntity> pins = new ArrayList<>(cwp.getPins());
            Collections.sort(pins, (a, b) -> Integer.compare(a.pinNumber, b.pinNumber));
            int n = pins.size();
            int[] dx = new int[n];
            int[] dy = new int[n];
            long[] nets = new long[n];
            int marker = 0;
            int polarMarker = -1;
            for (int i = 0; i < n; i++) {
                PinInstanceEntity p = pins.get(i);
                dx[i] = p.dxUnits;
                dy[i] = p.dyUnits;
                nets[i] = p.netId != null && netTypes.containsKey(p.netId) ? p.netId : -1L;
                if (polarMarker < 0 && (p.role == PinRole.ANODE || p.role == PinRole.POWER_POS)) {
                    polarMarker = i;
                }
            }
            if (polarMarker >= 0) {
                marker = polarMarker;
            }
            parts.add(new BoardPart(c.id, c.designator, c.valueLabel,
                    new PartShape(c.widthUnits, c.heightUnits, dx, dy), marker, nets,
                    c.xUnits, c.yUnits, c.rotationDeg, c.isLocked, c.isPlaced));
        }
        return new BoardModel(project.boardWidthUnits, project.boardHeightUnits,
                project.gridStepUnits, project.boardType, parts, netTypes,
                details.getRouteSegments());
    }

    /** Returns {@code true} when persisted routed segments are available for drawing. */
    public boolean hasRoutes() {
        return !routeSegments.isEmpty();
    }

    /** Returns the {@link NetType} for a net ID, defaulting to {@link NetType#SIGNAL}. */
    @NonNull
    public NetType netTypeFor(long netId) {
        NetType type = netTypes.get(netId);
        return type != null ? type : NetType.SIGNAL;
    }

    /** Recomputes overlaps and the ratsnest after any position change. */
    public void refreshDerived() {
        overlapCount = 0;
        for (BoardPart p : parts) {
            p.overlapping = false;
        }
        for (int i = 0; i < parts.size(); i++) {
            BoardPart a = parts.get(i);
            if (!a.placed) {
                continue;
            }
            for (int j = i + 1; j < parts.size(); j++) {
                BoardPart b = parts.get(j);
                if (b.placed && PartShape.overlaps(a.bounds, b.bounds)) {
                    if (!a.overlapping) {
                        overlapCount++;
                    }
                    if (!b.overlapping) {
                        overlapCount++;
                    }
                    a.overlapping = true;
                    b.overlapping = true;
                }
            }
        }

        Map<Long, List<IntPoint>> byNet = new LinkedHashMap<>();
        for (BoardPart p : parts) {
            if (!p.placed) {
                continue;
            }
            for (int i = 0; i < p.pinNetIds.length; i++) {
                long net = p.pinNetIds[i];
                if (net < 0) {
                    continue;
                }
                List<IntPoint> list = byNet.get(net);
                if (list == null) {
                    list = new ArrayList<>();
                    byNet.put(net, list);
                }
                list.add(new IntPoint(p.pinX[i], p.pinY[i]));
            }
        }
        List<RatsnestBuilder.NetPoints> nets = new ArrayList<>(byNet.size());
        for (Map.Entry<Long, List<IntPoint>> e : byNet.entrySet()) {
            NetType type = netTypes.get(e.getKey());
            nets.add(new RatsnestBuilder.NetPoints(e.getKey(),
                    type != null ? type : NetType.SIGNAL, e.getValue()));
        }
        ratsnest = RatsnestBuilder.build(nets);

        PlacementMetrics metrics = BoardMetrics.evaluate(boardWidthUnits, boardHeightUnits,
                gridStepUnits, parts);
        if (metrics != null) {
            jumpers = metrics.estimatedJumpers;
            wireLengthMm = metrics.totalWireLengthMm;
        } else {
            jumpers = -1;
            wireLengthMm = ratsnest.totalLengthMm();
        }
    }

    /**
     * Estimated jumpers (crossings of air wires of different nets) among placed parts, as the
     * auto-placement engine counts them; {@code -1} if unknown.
     */
    public int getJumpers() {
        return jumpers;
    }

    /** Total connection length (engine's MST estimate) of placed parts, mm. */
    public double getWireLengthMm() {
        return wireLengthMm;
    }

    @NonNull
    public RatsnestBuilder.Result getRatsnest() {
        return ratsnest;
    }

    /** Number of placed parts whose body overlaps another placed body. */
    public int getOverlapCount() {
        return overlapCount;
    }

    public int placedCount() {
        int n = 0;
        for (BoardPart p : parts) {
            if (p.placed) {
                n++;
            }
        }
        return n;
    }

    @NonNull
    public List<BoardPart> unplaced() {
        List<BoardPart> result = new ArrayList<>();
        for (BoardPart p : parts) {
            if (!p.placed) {
                result.add(p);
            }
        }
        return result;
    }

    @Nullable
    public BoardPart find(long id) {
        for (BoardPart p : parts) {
            if (p.id == id) {
                return p;
            }
        }
        return null;
    }

    /** Bounds of all placed parts except {@code exceptId}. */
    @NonNull
    public List<IntRect> placedBounds(long exceptId) {
        List<IntRect> result = new ArrayList<>();
        for (BoardPart p : parts) {
            if (p.placed && p.id != exceptId) {
                result.add(p.bounds);
            }
        }
        return result;
    }
}
