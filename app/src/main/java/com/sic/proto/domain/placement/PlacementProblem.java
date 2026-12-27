package com.sic.proto.domain.placement;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure Java, immutable representation of a circuit board placement problem with precomputed
 * per-rotation pin offsets and local bounding rectangles for fast inner-loop evaluation.
 */
public final class PlacementProblem {
    public final int boardWidthUnits;
    public final int boardHeightUnits;
    public final int gridStepUnits;
    @NonNull
    public final List<ComponentSpec> components;
    @NonNull
    public final List<NetSpec> nets;

    public PlacementProblem(
            int boardWidthUnits,
            int boardHeightUnits,
            int gridStepUnits,
            @NonNull List<ComponentSpec> components,
            @NonNull List<NetSpec> nets) {
        BoardGeometry.validateBoardDimensions(boardWidthUnits, boardHeightUnits, gridStepUnits);
        this.boardWidthUnits = boardWidthUnits;
        this.boardHeightUnits = boardHeightUnits;
        this.gridStepUnits = gridStepUnits;
        this.components = Collections.unmodifiableList(new ArrayList<>(components));
        this.nets = Collections.unmodifiableList(new ArrayList<>(nets));
    }

    /**
     * Adapts a Room {@link ProjectWithDetails} aggregate into a {@link PlacementProblem}.
     *
     * <p>Pin-to-net membership is read from {@link PinInstanceEntity#netId} (the single source of
     * truth, matching {@link com.sic.proto.domain.SchematicValidator}).
     *
     * @param details project aggregate loaded from Room
     * @return immutable placement problem ready for {@link SimulatedAnnealingPlacer}
     */
    @NonNull
    public static PlacementProblem from(@NonNull ProjectWithDetails details) {
        if (details.project == null) {
            throw new IllegalArgumentException("ProjectWithDetails.project must not be null");
        }
        ProjectEntity project = details.project;
        BoardGeometry.validateBoardDimensions(
                project.boardWidthUnits, project.boardHeightUnits, project.gridStepUnits);

        List<ComponentWithPins> rawComponents = details.getComponents();
        List<ComponentSpec> specs = new ArrayList<>(rawComponents.size());

        Map<Long, NetEntity> knownNets = new LinkedHashMap<>();
        for (NetWithPins nwp : details.getNets()) {
            if (nwp != null && nwp.net != null) {
                knownNets.put(nwp.net.id, nwp.net);
            }
        }
        Map<Long, List<PinRef>> pinsByNetId = new HashMap<>();
        for (Long netId : knownNets.keySet()) {
            pinsByNetId.put(netId, new ArrayList<>());
        }

        int compIdx = 0;
        for (ComponentWithPins cwp : rawComponents) {
            if (cwp == null || cwp.component == null) {
                continue;
            }
            ComponentInstanceEntity comp = cwp.component;
            ComponentCategory category = cwp.template != null
                    ? cwp.template.category
                    : ComponentCategory.OTHER;

            List<PinInstanceEntity> rawPins = cwp.getPins();
            List<IntPoint> localOffsets = new ArrayList<>(rawPins.size());
            for (int pinIdx = 0; pinIdx < rawPins.size(); pinIdx++) {
                PinInstanceEntity pin = rawPins.get(pinIdx);
                localOffsets.add(new IntPoint(pin.dxUnits, pin.dyUnits));
                if (pin.netId != null) {
                    List<PinRef> netPins = pinsByNetId.get(pin.netId);
                    if (netPins != null) {
                        netPins.add(new PinRef(compIdx, pinIdx));
                    }
                }
            }

            int normalizedRot = BoardGeometry.isValidRotationDeg(comp.rotationDeg)
                    ? BoardGeometry.normalizeRotationDeg(comp.rotationDeg)
                    : 0;

            specs.add(new ComponentSpec(
                    comp.id,
                    comp.designator,
                    category,
                    Math.max(0, comp.widthUnits),
                    Math.max(0, comp.heightUnits),
                    localOffsets,
                    comp.xUnits,
                    comp.yUnits,
                    normalizedRot,
                    comp.isLocked,
                    comp.isPlaced));
            compIdx++;
        }

        List<NetSpec> netSpecs = new ArrayList<>(knownNets.size());
        for (NetEntity net : knownNets.values()) {
            List<PinRef> refs = pinsByNetId.get(net.id);
            netSpecs.add(new NetSpec(
                    net.id,
                    net.name,
                    refs != null ? refs : Collections.emptyList()));
        }

        return new PlacementProblem(
                project.boardWidthUnits,
                project.boardHeightUnits,
                project.gridStepUnits,
                specs,
                netSpecs);
    }

    /**
     * Copy of this problem where the given parts are temporarily fixed at the given poses
     * (TASK-012 AI anchors): the annealer treats them like user-locked parts. Nothing is written
     * back to Room; other parts are unchanged.
     */
    @NonNull
    public PlacementProblem withFixedPoses(@NonNull Map<Long, ComponentPose> fixedPoses) {
        if (fixedPoses.isEmpty()) {
            return this;
        }
        List<ComponentSpec> specs = new ArrayList<>(components.size());
        for (ComponentSpec c : components) {
            ComponentPose pose = fixedPoses.get(c.componentId);
            specs.add(pose == null ? c : new ComponentSpec(c.componentId, c.designator,
                    c.category, c.widthUnits, c.heightUnits, c.localPinOffsets, pose.xUnits,
                    pose.yUnits, pose.rotationDeg, true, true));
        }
        return new PlacementProblem(boardWidthUnits, boardHeightUnits, gridStepUnits, specs, nets);
    }

    /** Immutable geometry and state descriptor of a single component in the problem. */
    public static final class ComponentSpec {
        public final long componentId;
        @NonNull
        public final String designator;
        @NonNull
        public final ComponentCategory category;
        public final int widthUnits;
        public final int heightUnits;
        @NonNull
        public final List<IntPoint> localPinOffsets;
        public final int initialXUnits;
        public final int initialYUnits;
        public final int initialRotationDeg;
        public final boolean locked;
        public final boolean placed;

        /** Precomputed local bounds for rotations 0, 90, 180, 270 (indexed by {@code rot / 90}). */
        final IntRect[] localBoundsByRot = new IntRect[4];
        /** Precomputed rotated pin X offsets for rotations 0..3. */
        final int[][] rotPinDx = new int[4][];
        /** Precomputed rotated pin Y offsets for rotations 0..3. */
        final int[][] rotPinDy = new int[4][];

        public ComponentSpec(
                long componentId,
                @NonNull String designator,
                @NonNull ComponentCategory category,
                int widthUnits,
                int heightUnits,
                @NonNull List<IntPoint> localPinOffsets,
                int initialXUnits,
                int initialYUnits,
                int initialRotationDeg,
                boolean locked,
                boolean placed) {
            this.componentId = componentId;
            this.designator = designator;
            this.category = category;
            this.widthUnits = widthUnits;
            this.heightUnits = heightUnits;
            this.localPinOffsets = Collections.unmodifiableList(new ArrayList<>(localPinOffsets));
            this.initialXUnits = initialXUnits;
            this.initialYUnits = initialYUnits;
            this.initialRotationDeg = BoardGeometry.normalizeRotationDeg(initialRotationDeg);
            this.locked = locked;
            this.placed = placed;

            int pinCount = this.localPinOffsets.size();
            for (int r = 0; r < 4; r++) {
                int deg = r * 90;
                localBoundsByRot[r] = BoardGeometry.getComponentBounds(
                        0, 0, widthUnits, heightUnits, deg, this.localPinOffsets);
                rotPinDx[r] = new int[pinCount];
                rotPinDy[r] = new int[pinCount];
                for (int p = 0; p < pinCount; p++) {
                    IntPoint local = this.localPinOffsets.get(p);
                    IntPoint rotated = BoardGeometry.rotateOffset(local.xUnits, local.yUnits, deg);
                    rotPinDx[r][p] = rotated.xUnits;
                    rotPinDy[r][p] = rotated.yUnits;
                }
            }
        }

        /**
         * Returns {@code true} if this component is fixed on the board and must never be moved
         * or rotated ({@code locked && placed}).
         */
        public boolean isFixedOnBoard() {
            return locked && placed;
        }

        /** Returns the body area in square board units, used for sorting large parts first. */
        public long areaSqUnits() {
            IntRect b = localBoundsByRot[0];
            return (long) Math.max(1, b.widthUnits()) * Math.max(1, b.heightUnits());
        }

        /**
         * Returns {@code true} if placing this component at {@code (x, y, rotIdx)} fits on board:
         * the body is inside and no pin is on the edge, where there are no holes. A part the user
         * locked in an older project may keep its pins on the edge, since it must not be moved.
         */
        public boolean fitsInBoard(
                int xUnits, int yUnits, int rotIdx, int boardWidthUnits, int boardHeightUnits) {
            IntRect lb = localBoundsByRot[rotIdx];
            if (xUnits + lb.leftUnits < 0
                    || yUnits + lb.topUnits < 0
                    || xUnits + lb.rightUnits > boardWidthUnits
                    || yUnits + lb.bottomUnits > boardHeightUnits) {
                return false;
            }
            int[] dxs = rotPinDx[rotIdx];
            int[] dys = rotPinDy[rotIdx];
            int clearance = isFixedOnBoard() ? 0 : BoardGeometry.EDGE_CLEARANCE_UNITS;
            for (int p = 0; p < dxs.length; p++) {
                int px = xUnits + dxs[p];
                int py = yUnits + dys[p];
                if (px < clearance || py < clearance || px > boardWidthUnits - clearance
                        || py > boardHeightUnits - clearance) {
                    return false;
                }
            }
            return true;
        }
    }

    /** Reference to a specific pin of a component inside {@link PlacementProblem#components}. */
    public static final class PinRef {
        public final int componentIndex;
        public final int pinIndex;

        public PinRef(int componentIndex, int pinIndex) {
            this.componentIndex = componentIndex;
            this.pinIndex = pinIndex;
        }
    }

    /** Electrical net connecting two or more component pins. */
    public static final class NetSpec {
        public final long netId;
        @NonNull
        public final String name;
        @NonNull
        public final List<PinRef> pins;

        public NetSpec(long netId, @Nullable String name, @NonNull List<PinRef> pins) {
            this.netId = netId;
            this.name = name != null ? name : "";
            this.pins = Collections.unmodifiableList(new ArrayList<>(pins));
        }
    }
}
