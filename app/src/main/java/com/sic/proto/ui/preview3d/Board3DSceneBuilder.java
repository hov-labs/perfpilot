package com.sic.proto.ui.preview3d;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.domain.export.SolderMapGrid;
import com.sic.proto.ui.board.RatsnestBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Builds the 3D mesh of a project's board layout (Screen 6, ADR-009). Pure Java.
 *
 * <p>Axes: X = board x in mm minus half the width (right), Z = board y in mm minus half the height
 * (towards the viewer in the 2D top view), Y = up. The board is 1.6 mm thick and centered at the
 * origin: the component side is at {@code Y = +0.8}, the solder side at {@code Y = −0.8}.
 *
 * <p>Perfboards with up to {@link #PERFORATED_MAX_HOLES} holes are built from cells with real
 * octagonal through holes (the same interior grid as {@link SolderMapGrid}), hole walls, raised
 * pads and four corner mounting holes; bigger boards get a solid slab with flat pads. Etched
 * boards are smooth with copper pads under the pins. Placed parts ({@code isPlaced}) use their
 * {@link ObjModel} when a {@link ModelProvider} has one for the template code and its leads match
 * the pins; otherwise they fall back to approximate procedural shapes.
 */
public final class Board3DSceneBuilder {

    /** Supplies component models by template code ({@code IC_DIP_8}, ...). */
    public interface ModelProvider {
        @Nullable
        ObjModel find(@NonNull String code);
    }

    public static final float BOARD_THICKNESS_MM = 1.6f;
    /** Up to this many grid holes the perfboard gets real through holes. */
    static final int PERFORATED_MAX_HOLES = 2000;
    /** Above this many grid holes even the flat pads are skipped (~ 22×22 cm and up). */
    static final int MAX_GRID_HOLES = 7500;
    static final float HOLE_DIAMETER_MM = 1.0f;
    static final float PAD_DIAMETER_MM = 1.8f;
    static final float PAD_THICKNESS_MM = 0.04f;
    static final float MOUNT_HOLE_DIAMETER_MM = 3.0f;
    static final float MOUNT_RING_DIAMETER_MM = 4.4f;
    /** Mounting holes need a board of at least this size (mm) on both sides. */
    static final float MOUNT_MIN_BOARD_MM = 30f;
    /** Etched boards: mounting hole centers this far from both edges. */
    static final float ETCHED_MOUNT_INSET_MM = 3.5f;
    static final float ETCHED_DRILL_DIAMETER_MM = 0.9f;
    /** A model's lead must be this close to its pin to be used. */
    static final float PIN_MATCH_TOLERANCE_MM = 0.3f;
    static final int HOLE_SEGMENTS = 8;
    static final int MOUNT_SEGMENTS = 16;

    private static final float SURFACE_EPS = 0.04f;
    private static final int ROUND_SEGMENTS = 14;
    private static final int LEAD_SEGMENTS = 6;

    // Palette (linear RGB 0..1).
    private static final float[] BROWN_BOARD = {0.55f, 0.36f, 0.20f};
    private static final float[] GREEN_BOARD = {0.12f, 0.45f, 0.24f};
    private static final float[] ETCHED_BOARD = {0.82f, 0.78f, 0.58f};
    private static final float[] HOLE = {0.10f, 0.08f, 0.06f};
    private static final float[] BROWN_FIBER = {0.42f, 0.27f, 0.15f};
    private static final float[] GREEN_FIBER = {0.10f, 0.33f, 0.18f};
    private static final float[] ETCHED_FIBER = {0.66f, 0.62f, 0.44f};
    private static final float[] COPPER = {0.86f, 0.54f, 0.30f};
    private static final float[] TIN = {0.80f, 0.80f, 0.78f};
    private static final float[] SOLDER = {0.86f, 0.87f, 0.88f};
    private static final float[] METAL = {0.76f, 0.77f, 0.80f};
    private static final float[] GOLD = {0.90f, 0.74f, 0.32f};
    private static final float[] IC_BODY = {0.17f, 0.17f, 0.19f};
    private static final float[] MARKER = {0.88f, 0.88f, 0.86f};
    private static final float[] RESISTOR_BODY = {0.86f, 0.76f, 0.56f};
    private static final float[] DIODE_BODY = {0.13f, 0.13f, 0.14f};
    private static final float[] ELECTROLYTIC = {0.16f, 0.30f, 0.70f};
    private static final float[] ELECTROLYTIC_TOP = {0.74f, 0.76f, 0.80f};
    private static final float[] CERAMIC = {0.86f, 0.56f, 0.16f};
    private static final float[] LED_RED = {0.92f, 0.14f, 0.12f};
    private static final float[] BLACK = {0.12f, 0.12f, 0.13f};
    private static final float[] TERMINAL = {0.16f, 0.42f, 0.80f};
    private static final float[] OTHER = {0.55f, 0.57f, 0.60f};
    private static final float[] JUMPER = {0.95f, 0.76f, 0.16f};
    private static final float[][] RESISTOR_BANDS = {
            {0.45f, 0.25f, 0.10f}, {0.08f, 0.08f, 0.08f}, {0.80f, 0.12f, 0.10f},
            {0.85f, 0.70f, 0.25f}};

    private Board3DSceneBuilder() {
    }

    /** Builds the mesh of {@code details} with procedural parts only. */
    @NonNull
    public static Board3DScene build(@NonNull ProjectWithDetails details) {
        return build(details, null);
    }

    /** Builds the mesh of {@code details}, using {@code models} for parts that have one. */
    @NonNull
    public static Board3DScene build(@NonNull ProjectWithDetails details,
            @Nullable ModelProvider models) {
        ProjectEntity project = details.project;
        if (project == null) {
            throw new IllegalArgumentException("ProjectWithDetails.project must not be null");
        }
        return new Builder(project, models).build(details);
    }

    /** Height of a part's body in mm: its own value, or a sensible default per category. */
    static float bodyHeightMm(int bodyHeightUnits, @NonNull ComponentCategory category) {
        if (bodyHeightUnits > 0) {
            return Math.min(40f, bodyHeightUnits / 100f);
        }
        switch (category) {
            case IC:
                return 4f;
            case RESISTOR:
            case DIODE:
                return 2.5f;
            case CAPACITOR:
                return 6f;
            case LED:
                return 8.6f;
            case TRANSISTOR:
                return 5f;
            case CONNECTOR:
                return 8.5f;
            case OTHER:
            default:
                return 3f;
        }
    }

    /** Air-wire color by net type (same meaning as in the 2D editor). */
    @NonNull
    static float[] netColor(@Nullable NetType type) {
        if (type == null) {
            return new float[] {0.35f, 0.85f, 0.45f};
        }
        switch (type) {
            case POWER:
                return new float[] {0.92f, 0.26f, 0.20f};
            case GND:
                return new float[] {0.26f, 0.46f, 0.96f};
            case HIGH_CURRENT:
                return new float[] {1.00f, 0.60f, 0.12f};
            case SENSITIVE:
                return new float[] {0.72f, 0.38f, 0.92f};
            case SIGNAL:
            default:
                return new float[] {0.35f, 0.85f, 0.45f};
        }
    }

    /** Stateful helper for one build. */
    private static final class Builder {
        final MeshBuilder mesh = new MeshBuilder();
        @Nullable
        final ModelProvider models;
        final BoardType boardType;
        final float widthMm;
        final float heightMm;
        final int gridStep;
        final float top = BOARD_THICKNESS_MM / 2f;
        final float bottom = -BOARD_THICKNESS_MM / 2f;
        /** Scratch point for outline math. */
        final float[] pt = new float[2];
        int modelParts;
        int throughHoles;
        boolean perforated;

        Builder(@NonNull ProjectEntity project, @Nullable ModelProvider models) {
            this.models = models;
            boardType = project.boardType != null ? project.boardType : BoardType.BROWN_PERFBOARD;
            widthMm = Math.max(1, project.boardWidthUnits) / 100f;
            heightMm = Math.max(1, project.boardHeightUnits) / 100f;
            gridStep = project.gridStepUnits > 0
                    ? project.gridStepUnits : BoardGeometry.DEFAULT_GRID_STEP_UNITS;
        }

        float x(int units) {
            return units / 100f - widthMm / 2f;
        }

        float z(int units) {
            return units / 100f - heightMm / 2f;
        }

        Board3DScene build(@NonNull ProjectWithDetails details) {
            Map<Long, NetType> netTypes = new HashMap<>();
            for (NetWithPins n : details.getNets()) {
                if (n != null && n.net != null) {
                    netTypes.put(n.net.id, n.net.netType);
                }
            }
            Map<Long, List<IntPoint>> pinsByNet = new LinkedHashMap<>();
            List<Placed> placed = new ArrayList<>();
            List<IntPoint> allPins = new ArrayList<>();
            for (ComponentWithPins cwp : details.getComponents()) {
                if (cwp == null || cwp.component == null || !cwp.component.isPlaced) {
                    continue;
                }
                List<PinInstanceEntity> pins = new ArrayList<>(cwp.getPins());
                Collections.sort(pins, (a, b) -> Integer.compare(a.pinNumber, b.pinNumber));
                ComponentInstanceEntity c = cwp.component;
                int rot = BoardGeometry.isValidRotationDeg(c.rotationDeg)
                        ? BoardGeometry.normalizeRotationDeg(c.rotationDeg) : 0;
                List<IntPoint> local = new ArrayList<>(pins.size());
                List<IntPoint> abs = new ArrayList<>(pins.size());
                for (PinInstanceEntity p : pins) {
                    local.add(new IntPoint(p.dxUnits, p.dyUnits));
                    IntPoint a = BoardGeometry.toBoardPinPosition(c.xUnits, c.yUnits,
                            p.dxUnits, p.dyUnits, rot);
                    abs.add(a);
                    if (p.netId != null && netTypes.containsKey(p.netId)) {
                        List<IntPoint> list = pinsByNet.get(p.netId);
                        if (list == null) {
                            list = new ArrayList<>();
                            pinsByNet.put(p.netId, list);
                        }
                        list.add(a);
                    }
                }
                allPins.addAll(abs);
                IntRect bounds = BoardGeometry.getComponentBounds(c.xUnits, c.yUnits,
                        Math.max(0, c.widthUnits), Math.max(0, c.heightUnits), rot, local);
                placed.add(new Placed(cwp.template, c, rot, bounds, local, abs));
            }

            board(allPins);
            for (Placed pp : placed) {
                part(pp);
            }

            List<RouteSegmentEntity> routes = details.getRouteSegments();
            boolean drawsRoutes = !routes.isEmpty();
            if (drawsRoutes) {
                routes(routes);
            } else {
                airWires(pinsByNet, netTypes);
            }
            return new Board3DScene(mesh, widthMm, heightMm, BOARD_THICKNESS_MM, placed.size(),
                    drawsRoutes, modelParts, throughHoles, perforated);
        }

        // ------------------------------------------------------------ board

        @NonNull
        float[] boardColor() {
            switch (boardType) {
                case GREEN_PERFBOARD:
                    return GREEN_BOARD;
                case ETCHED_SINGLE:
                    return ETCHED_BOARD;
                case BROWN_PERFBOARD:
                default:
                    return BROWN_BOARD;
            }
        }

        @NonNull
        float[] fiberColor() {
            switch (boardType) {
                case GREEN_PERFBOARD:
                    return GREEN_FIBER;
                case ETCHED_SINGLE:
                    return ETCHED_FIBER;
                case BROWN_PERFBOARD:
                default:
                    return BROWN_FIBER;
            }
        }

        void board(@NonNull List<IntPoint> pins) {
            edges();
            if (boardType == BoardType.ETCHED_SINGLE) {
                etchedBoard(pins);
            } else {
                perfBoard(pins);
            }
        }

        /** The four cut edges of the board. */
        void edges() {
            float hw = widthMm / 2f;
            float hh = heightMm / 2f;
            mesh.color(fiberColor());
            mesh.quad(-hw, bottom, -hh, -hw, bottom, hh, -hw, top, hh, -hw, top, -hh, -1f, 0f, 0f);
            mesh.quad(hw, bottom, -hh, hw, bottom, hh, hw, top, hh, hw, top, -hh, 1f, 0f, 0f);
            mesh.quad(-hw, bottom, -hh, hw, bottom, -hh, hw, top, -hh, -hw, top, -hh, 0f, 0f, -1f);
            mesh.quad(-hw, bottom, hh, hw, bottom, hh, hw, top, hh, -hw, top, hh, 0f, 0f, 1f);
        }

        /**
         * Perfboard: real through holes on the interior grid (same rule as the solder map PDF),
         * or a solid slab with flat pads on huge boards.
         */
        void perfBoard(@NonNull List<IntPoint> pins) {
            int wUnits = Math.round(widthMm * 100f);
            int hUnits = Math.round(heightMm * 100f);
            SolderMapGrid grid = SolderMapGrid.of(wUnits, hUnits, gridStep);
            int nc = grid.lastColumn;
            int nr = grid.lastRow;
            long holes = (long) nc * nr;
            boolean plated = boardType == BoardType.GREEN_PERFBOARD;
            float step = gridStep / 100f;
            float holeR = Math.min(HOLE_DIAMETER_MM / 2f, step * 0.2f);
            float padR = Math.min(PAD_DIAMETER_MM / 2f, step * 0.36f);
            float[] pad = plated ? TIN : COPPER;
            if (holes == 0 || holes > PERFORATED_MAX_HOLES) {
                mesh.color(boardColor());
                plate(x(0), z(0), widthMm / 2f, heightMm / 2f);
                if (holes > 0 && holes <= MAX_GRID_HOLES) {
                    flatPads(nc, nr, step, holeR, padR, plated, pad);
                }
                return;
            }
            perforated = true;
            mesh.ensureCapacity((int) holes * (plated ? 336 : 240) + 8192);

            // Cell area: half a step around every hole; margins outside it are plain plate.
            float cx0 = 0.5f * step;
            float cz0 = 0.5f * step;
            float cx1 = Math.min((nc + 0.5f) * step, widthMm);
            float cz1 = Math.min((nr + 0.5f) * step, heightMm);
            mesh.color(boardColor());
            plate(bx(0f), bz(0f), bx(cx0), bz(heightMm));
            plate(bx(cx1), bz(0f), bx(widthMm), bz(heightMm));
            plate(bx(cx0), bz(0f), bx(cx1), bz(cz0));
            plate(bx(cx0), bz(cz1), bx(cx1), bz(heightMm));

            // Corner mounting holes replace 2x2 hole blocks that carry no pin.
            int[][] blocks = {{1, 1}, {nc - 1, 1}, {1, nr - 1}, {nc - 1, nr - 1}};
            boolean[] mount = new boolean[4];
            boolean mountsFit = widthMm >= MOUNT_MIN_BOARD_MM && heightMm >= MOUNT_MIN_BOARD_MM
                    && nc >= 4 && nr >= 4 && step >= MOUNT_RING_DIAMETER_MM / 2f + 0.1f;
            for (int b = 0; b < 4 && mountsFit; b++) {
                mount[b] = !anyPinInside(pins, cellLeft(blocks[b][0], step),
                        cellTop(blocks[b][1], step), cellRight(blocks[b][0] + 1, step),
                        cellBottom(blocks[b][1] + 1, step));
            }

            float[] wall = plated ? TIN : fiberColor();
            for (int i = 1; i <= nc; i++) {
                for (int j = 1; j <= nr; j++) {
                    if (inMountBlock(i, j, blocks, mount)) {
                        continue;
                    }
                    float hx = bx(i * step);
                    float hz = bz(j * step);
                    mesh.color(boardColor());
                    plateWithHole(bx(cellLeft(i, step)), bz(cellTop(j, step)),
                            bx(cellRight(i, step)), bz(cellBottom(j, step)), hx, hz, holeR,
                            HOLE_SEGMENTS);
                    if (plated) {
                        mesh.metal(wall);
                    } else {
                        mesh.color(wall);
                    }
                    wall(hx, hz, holeR, HOLE_SEGMENTS, bottom - PAD_THICKNESS_MM,
                            top + (plated ? PAD_THICKNESS_MM : 0f), true);
                    mesh.metal(pad);
                    ring(hx, hz, holeR, padR, HOLE_SEGMENTS, bottom, false);
                    if (plated) {
                        ring(hx, hz, holeR, padR, HOLE_SEGMENTS, top, true);
                    }
                    throughHoles++;
                }
            }
            for (int b = 0; b < 4; b++) {
                if (!mount[b]) {
                    continue;
                }
                int c0 = blocks[b][0];
                int r0 = blocks[b][1];
                mountingHole(bx(cellLeft(c0, step)), bz(cellTop(r0, step)),
                        bx(cellRight(c0 + 1, step)), bz(cellBottom(r0 + 1, step)),
                        bx((c0 + 0.5f) * step), bz((r0 + 0.5f) * step), pad);
            }
        }

        /** Huge perfboard: flat pads and dark hole discs on a solid slab. */
        void flatPads(int nc, int nr, float step, float holeR, float padR, boolean plated,
                @NonNull float[] pad) {
            for (int i = 1; i <= nc; i++) {
                float hx = bx(i * step);
                for (int j = 1; j <= nr; j++) {
                    float hz = bz(j * step);
                    if (plated) {
                        mesh.metal(pad);
                        disc(hx, hz, padR, HOLE_SEGMENTS, top + PAD_THICKNESS_MM, true);
                    }
                    mesh.color(HOLE);
                    disc(hx, hz, holeR, HOLE_SEGMENTS,
                            top + (plated ? PAD_THICKNESS_MM : 0f) + 0.01f, true);
                    mesh.metal(pad);
                    disc(hx, hz, padR, HOLE_SEGMENTS, bottom - PAD_THICKNESS_MM, false);
                    mesh.color(HOLE);
                    disc(hx, hz, holeR, HOLE_SEGMENTS, bottom - PAD_THICKNESS_MM - 0.01f, false);
                }
            }
        }

        /**
         * Etched board: smooth plate (with four corner mounting holes when big enough), copper
         * pads with a drilled hole under every placed pin.
         */
        void etchedBoard(@NonNull List<IntPoint> pins) {
            mesh.color(boardColor());
            if (widthMm < MOUNT_MIN_BOARD_MM || heightMm < MOUNT_MIN_BOARD_MM) {
                plate(x(0), z(0), widthMm / 2f, heightMm / 2f);
            } else {
                float m = 2f * ETCHED_MOUNT_INSET_MM;
                float[] xs = {0f, m, widthMm - m, widthMm};
                float[] zs = {0f, m, heightMm - m, heightMm};
                for (int a = 0; a < 3; a++) {
                    for (int b = 0; b < 3; b++) {
                        boolean corner = a != 1 && b != 1;
                        if (corner && !anyPinInside(pins, xs[a], zs[b], xs[a + 1], zs[b + 1])) {
                            mountingHole(bx(xs[a]), bz(zs[b]), bx(xs[a + 1]), bz(zs[b + 1]),
                                    bx((xs[a] + xs[a + 1]) / 2f), bz((zs[b] + zs[b + 1]) / 2f),
                                    COPPER);
                        } else {
                            mesh.color(boardColor());
                            plate(bx(xs[a]), bz(zs[b]), bx(xs[a + 1]), bz(zs[b + 1]));
                        }
                    }
                }
            }
            float drillR = ETCHED_DRILL_DIAMETER_MM / 2f;
            for (IntPoint p : pins) {
                float cx = x(p.xUnits);
                float cz = z(p.yUnits);
                mesh.metal(COPPER);
                ring(cx, cz, drillR, PAD_DIAMETER_MM / 2f, HOLE_SEGMENTS, bottom, false);
                mesh.color(HOLE);
                disc(cx, cz, drillR, HOLE_SEGMENTS, bottom - 0.005f, false);
                disc(cx, cz, drillR, HOLE_SEGMENTS, top + 0.005f, true);
            }
        }

        /** Ø3 mm through hole with a metal ring on both sides, centered in a plate cell. */
        void mountingHole(float x0, float z0, float x1, float z1, float hx, float hz,
                @NonNull float[] ringColor) {
            float r = MOUNT_HOLE_DIAMETER_MM / 2f;
            float ringR = MOUNT_RING_DIAMETER_MM / 2f;
            mesh.color(boardColor());
            plateWithHole(x0, z0, x1, z1, hx, hz, r, MOUNT_SEGMENTS);
            mesh.metal(ringColor);
            wall(hx, hz, r, MOUNT_SEGMENTS, bottom - PAD_THICKNESS_MM, top + PAD_THICKNESS_MM,
                    true);
            ring(hx, hz, r, ringR, MOUNT_SEGMENTS, top, true);
            ring(hx, hz, r, ringR, MOUNT_SEGMENTS, bottom, false);
            throughHoles++;
        }

        // Cell edges in board mm (0..width / 0..height) of hole column/row i.
        float cellLeft(int i, float step) {
            return Math.max(0f, (i - 0.5f) * step);
        }

        float cellRight(int i, float step) {
            return Math.min(widthMm, (i + 0.5f) * step);
        }

        float cellTop(int j, float step) {
            return Math.max(0f, (j - 0.5f) * step);
        }

        float cellBottom(int j, float step) {
            return Math.min(heightMm, (j + 0.5f) * step);
        }

        /** Board mm → scene x / z. */
        float bx(float mm) {
            return mm - widthMm / 2f;
        }

        float bz(float mm) {
            return mm - heightMm / 2f;
        }

        boolean anyPinInside(@NonNull List<IntPoint> pins, float x0, float z0, float x1,
                float z1) {
            for (IntPoint p : pins) {
                float px = p.xUnits / 100f;
                float pz = p.yUnits / 100f;
                if (px >= x0 && px <= x1 && pz >= z0 && pz <= z1) {
                    return true;
                }
            }
            return false;
        }

        static boolean inMountBlock(int i, int j, @NonNull int[][] blocks,
                @NonNull boolean[] mount) {
            for (int b = 0; b < blocks.length; b++) {
                if (mount[b] && i >= blocks[b][0] && i <= blocks[b][0] + 1
                        && j >= blocks[b][1] && j <= blocks[b][1] + 1) {
                    return true;
                }
            }
            return false;
        }

        /** Top and bottom faces of a scene rectangle. */
        void plate(float x0, float z0, float x1, float z1) {
            if (x1 - x0 < 1e-4f || z1 - z0 < 1e-4f) {
                return;
            }
            mesh.quadY(top, x0, z0, x1, z1, true);
            mesh.quadY(bottom, x0, z0, x1, z1, false);
        }

        /**
         * Top and bottom faces of a scene rectangle with a regular {@code n}-gon hole of
         * circumradius {@code r} at {@code (hx, hz)}: one trapezoid per polygon edge, from the hole
         * out to the matching point of the outline (corners at 45°, edge midlines at 90°).
         */
        void plateWithHole(float x0, float z0, float x1, float z1, float hx, float hz, float r,
                int n) {
            for (int k = 0; k < n; k++) {
                int k1 = (k + 1) % n;
                float ix0 = hx + r * cos(k, n);
                float iz0 = hz + r * sin(k, n);
                float ix1 = hx + r * cos(k1, n);
                float iz1 = hz + r * sin(k1, n);
                outline(k, n, x0, z0, x1, z1, hx, hz);
                float ox0 = pt[0];
                float oz0 = pt[1];
                outline(k1, n, x0, z0, x1, z1, hx, hz);
                float ox1 = pt[0];
                float oz1 = pt[1];
                mesh.quad(ix0, top, iz0, ix1, top, iz1, ox1, top, oz1, ox0, top, oz0, 0f, 1f, 0f);
                mesh.quad(ix0, bottom, iz0, ix1, bottom, iz1, ox1, bottom, oz1, ox0, bottom, oz0,
                        0f, -1f, 0f);
            }
        }

        /** Point of the rectangle outline seen from the hole center at polygon angle {@code k}. */
        void outline(int k, int n, float x0, float z0, float x1, float z1, float hx, float hz) {
            int deg = (int) Math.round(360.0 * k / n);
            switch (deg) {
                case 0:
                    set(x1, hz);
                    return;
                case 45:
                    set(x1, z1);
                    return;
                case 90:
                    set(hx, z1);
                    return;
                case 135:
                    set(x0, z1);
                    return;
                case 180:
                    set(x0, hz);
                    return;
                case 225:
                    set(x0, z0);
                    return;
                case 270:
                    set(hx, z0);
                    return;
                case 315:
                    set(x1, z0);
                    return;
                default:
                    float dx = cos(k, n);
                    float dz = sin(k, n);
                    float tx = dx > 1e-6f ? (x1 - hx) / dx
                            : dx < -1e-6f ? (x0 - hx) / dx : Float.MAX_VALUE;
                    float tz = dz > 1e-6f ? (z1 - hz) / dz
                            : dz < -1e-6f ? (z0 - hz) / dz : Float.MAX_VALUE;
                    float t = Math.min(tx, tz);
                    set(hx + t * dx, hz + t * dz);
            }
        }

        void set(float a, float b) {
            pt[0] = a;
            pt[1] = b;
        }

        /** Vertical polygon tube from {@code y0} to {@code y1}, normals inward or outward. */
        void wall(float hx, float hz, float r, int n, float y0, float y1, boolean inward) {
            float sign = inward ? -1f : 1f;
            for (int k = 0; k < n; k++) {
                int k1 = (k + 1) % n;
                float c0 = cos(k, n);
                float s0 = sin(k, n);
                float c1 = cos(k1, n);
                float s1 = sin(k1, n);
                float ax = hx + r * c0;
                float az = hz + r * s0;
                float bx = hx + r * c1;
                float bz = hz + r * s1;
                mesh.vertex(ax, y0, az, sign * c0, 0f, sign * s0);
                mesh.vertex(bx, y0, bz, sign * c1, 0f, sign * s1);
                mesh.vertex(bx, y1, bz, sign * c1, 0f, sign * s1);
                mesh.vertex(ax, y0, az, sign * c0, 0f, sign * s0);
                mesh.vertex(bx, y1, bz, sign * c1, 0f, sign * s1);
                mesh.vertex(ax, y1, az, sign * c0, 0f, sign * s0);
            }
        }

        /**
         * Raised pad ring on a board face: flat annulus {@code rIn..rOut} lifted by the pad
         * thickness (up on the top face, down on the bottom face) plus its outer rim.
         */
        void ring(float hx, float hz, float rIn, float rOut, int n, float face, boolean up) {
            float y = up ? face + PAD_THICKNESS_MM : face - PAD_THICKNESS_MM;
            float ny = up ? 1f : -1f;
            for (int k = 0; k < n; k++) {
                int k1 = (k + 1) % n;
                mesh.quad(hx + rIn * cos(k, n), y, hz + rIn * sin(k, n),
                        hx + rIn * cos(k1, n), y, hz + rIn * sin(k1, n),
                        hx + rOut * cos(k1, n), y, hz + rOut * sin(k1, n),
                        hx + rOut * cos(k, n), y, hz + rOut * sin(k, n), 0f, ny, 0f);
            }
            wall(hx, hz, rOut, n, Math.min(face, y), Math.max(face, y), false);
        }

        /** Flat regular polygon (triangle fan) at height {@code y}. */
        void disc(float hx, float hz, float r, int n, float y, boolean up) {
            float ny = up ? 1f : -1f;
            for (int k = 0; k < n; k++) {
                int k1 = (k + 1) % n;
                mesh.vertex(hx, y, hz, 0f, ny, 0f);
                mesh.vertex(hx + r * cos(k, n), y, hz + r * sin(k, n), 0f, ny, 0f);
                mesh.vertex(hx + r * cos(k1, n), y, hz + r * sin(k1, n), 0f, ny, 0f);
            }
        }

        // ------------------------------------------------------------ parts

        void part(@NonNull Placed pp) {
            ComponentTemplateEntity template = pp.template;
            ComponentInstanceEntity c = pp.component;
            IntRect bounds = pp.bounds;
            List<IntPoint> pins = pp.pins;
            ComponentCategory category = template != null && template.category != null
                    ? template.category : ComponentCategory.OTHER;
            String code = template != null && template.code != null
                    ? template.code.toUpperCase(Locale.ROOT) : "";
            float h = bodyHeightMm(c.bodyHeightUnits, category);
            float x0 = x(bounds.leftUnits);
            float z0 = z(bounds.topUnits);
            float x1 = x(bounds.rightUnits);
            float z1 = z(bounds.bottomUnits);

            solderJoints(pins);
            ObjModel model = model(code, pp.local);
            if (model != null) {
                // Pin 1 (local origin) lands on the part's anchor; the model is turned the same
                // way as BoardGeometry.rotateOffset turns the pin offsets.
                mesh.appendModel(model, pp.rotation, x(c.xUnits), top, z(c.yUnits));
                modelParts++;
                return;
            }
            switch (category) {
                case IC:
                    ic(x0, z0, x1, z1, h, pins);
                    break;
                case RESISTOR:
                case DIODE:
                    if (pins.size() == 2) {
                        axial(category == ComponentCategory.DIODE, h, pins.get(0), pins.get(1));
                    } else {
                        block(x0, z0, x1, z1, h, OTHER, pins);
                    }
                    break;
                case CAPACITOR:
                    boolean polarized = template != null && template.isPolarized;
                    if (polarized || pins.size() != 2) {
                        electrolytic(x0, z0, x1, z1, h, pins);
                    } else {
                        ceramic(h, pins.get(0), pins.get(1));
                    }
                    break;
                case LED:
                    led(x0, z0, x1, z1, h, pins);
                    break;
                case TRANSISTOR:
                    boolean to220 = code.contains("TO220") || code.contains("TO-220")
                            || (pins.size() == 3 && c.widthUnits >= 4 * BoardGeometry.DEFAULT_GRID_STEP_UNITS);
                    transistor(x0, z0, x1, z1, h, pins, to220);
                    break;
                case CONNECTOR:
                    connector(x0, z0, x1, z1, h, pins, code.contains("TERMINAL"));
                    break;
                case OTHER:
                default:
                    block(x0, z0, x1, z1, h, OTHER, pins);
                    break;
            }
        }

        /** The part's model if there is one whose leads sit exactly on its pins. */
        @Nullable
        ObjModel model(@NonNull String code, @NonNull List<IntPoint> local) {
            if (models == null || code.isEmpty() || local.isEmpty()) {
                return null;
            }
            ObjModel m;
            try {
                m = models.find(code);
            } catch (RuntimeException e) {
                return null;
            }
            if (m == null) {
                return null;
            }
            float[] offsets = new float[local.size() * 2];
            for (int i = 0; i < local.size(); i++) {
                offsets[2 * i] = local.get(i).xUnits / 100f;
                offsets[2 * i + 1] = local.get(i).yUnits / 100f;
            }
            return m.matchesPins(offsets, PIN_MATCH_TOLERANCE_MM) ? m : null;
        }

        /** Solder joints under every pin (the pads themselves belong to the board). */
        void solderJoints(@NonNull List<IntPoint> pins) {
            for (IntPoint p : pins) {
                mesh.metal(SOLDER);
                mesh.cylinderY(x(p.xUnits), z(p.yUnits), 0.62f, bottom - 0.45f,
                        bottom - SURFACE_EPS, 8);
            }
        }

        /** Thin vertical lead from the board surface up to {@code y1}. */
        void lead(float cx, float cz, float y1, float halfSize) {
            mesh.box(cx - halfSize, top, cz - halfSize, cx + halfSize, y1, cz + halfSize);
        }

        void ic(float x0, float z0, float x1, float z1, float h, @NonNull List<IntPoint> pins) {
            float inset = 0.65f;
            float bx0 = Math.min(x0 + inset, (x0 + x1) / 2f - 0.5f);
            float bx1 = Math.max(x1 - inset, (x0 + x1) / 2f + 0.5f);
            float bz0 = Math.min(z0 + inset, (z0 + z1) / 2f - 0.5f);
            float bz1 = Math.max(z1 - inset, (z0 + z1) / 2f + 0.5f);
            float lift = 0.8f;
            float y0 = top + lift;
            float y1 = top + Math.max(h, lift + 1f);
            mesh.color(IC_BODY);
            mesh.box(bx0, y0, bz0, bx1, y1, bz1);

            float cx = (bx0 + bx1) / 2f;
            float cz = (bz0 + bz1) / 2f;
            mesh.metal(METAL);
            for (IntPoint p : pins) {
                float px = x(p.xUnits);
                float pz = z(p.yUnits);
                lead(px, pz, y0 + 0.6f, 0.25f);
                // Shoulder towards the body along the dominant axis.
                float dx = cx - px;
                float dz = cz - pz;
                if (Math.abs(dx) >= Math.abs(dz)) {
                    float ex = dx > 0 ? Math.min(px + 1.0f, bx0 + 0.2f) : Math.max(px - 1.0f,
                            bx1 - 0.2f);
                    mesh.box(Math.min(px, ex), y0 + 0.25f, pz - 0.25f, Math.max(px, ex),
                            y0 + 0.6f, pz + 0.25f);
                } else {
                    float ez = dz > 0 ? Math.min(pz + 1.0f, bz0 + 0.2f) : Math.max(pz - 1.0f,
                            bz1 - 0.2f);
                    mesh.box(px - 0.25f, y0 + 0.25f, Math.min(pz, ez), px + 0.25f, y0 + 0.6f,
                            Math.max(pz, ez));
                }
            }
            if (!pins.isEmpty()) {
                // Pin-1 dot on the body, pulled inwards from pin 1.
                float px = x(pins.get(0).xUnits);
                float pz = z(pins.get(0).yUnits);
                float mx = clamp(px + Math.signum(cx - px) * 1.6f, bx0 + 0.7f, bx1 - 0.7f);
                float mz = clamp(pz + Math.signum(cz - pz) * 1.6f, bz0 + 0.7f, bz1 - 0.7f);
                mesh.color(MARKER);
                mesh.cylinderY(mx, mz, 0.5f, y1, y1 + 0.06f, 10);
            }
        }

        /** Axial resistor or diode lying on raised, bent leads. */
        void axial(boolean diode, float h, @NonNull IntPoint p1, @NonNull IntPoint p2) {
            float ax = x(p1.xUnits);
            float az = z(p1.yUnits);
            float bx = x(p2.xUnits);
            float bz = z(p2.yUnits);
            float dx = bx - ax;
            float dz = bz - az;
            float dist = (float) Math.sqrt(dx * dx + dz * dz);
            if (dist < 1f) {
                block(Math.min(ax, bx) - 1f, Math.min(az, bz) - 1f, Math.max(ax, bx) + 1f,
                        Math.max(az, bz) + 1f, h, diode ? DIODE_BODY : RESISTOR_BODY,
                        Arrays.asList(p1, p2));
                return;
            }
            float ux = dx / dist;
            float uz = dz / dist;
            float radius = clamp(h / 2f, 0.6f, 3f);
            float cy = top + 0.6f + radius;
            float bodyLen = Math.min(dist * 0.62f, Math.max(dist - 2f, dist * 0.4f));
            float mx = (ax + bx) / 2f;
            float mz = (az + bz) / 2f;
            float sx = mx - ux * bodyLen / 2f;
            float sz = mz - uz * bodyLen / 2f;
            float ex = mx + ux * bodyLen / 2f;
            float ez = mz + uz * bodyLen / 2f;

            mesh.metal(METAL);
            mesh.cylinder(ax, top, az, ax, cy, az, 0.3f, LEAD_SEGMENTS, false, false);
            mesh.cylinder(bx, top, bz, bx, cy, bz, 0.3f, LEAD_SEGMENTS, false, false);
            mesh.cylinder(ax, cy, az, sx, cy, sz, 0.3f, LEAD_SEGMENTS, false, false);
            mesh.cylinder(ex, cy, ez, bx, cy, bz, 0.3f, LEAD_SEGMENTS, false, false);

            mesh.color(diode ? DIODE_BODY : RESISTOR_BODY);
            mesh.cylinder(sx, cy, sz, ex, cy, ez, radius, ROUND_SEGMENTS, true, true);
            if (diode) {
                // Cathode band near pin 2 (K).
                band(sx, sz, ux, uz, bodyLen, 0.80f, 0.10f, radius, cy, METAL);
            } else {
                float[] at = {0.22f, 0.36f, 0.50f, 0.80f};
                for (int i = 0; i < at.length; i++) {
                    band(sx, sz, ux, uz, bodyLen, at[i], 0.08f, radius, cy, RESISTOR_BANDS[i]);
                }
            }
        }

        void band(float sx, float sz, float ux, float uz, float bodyLen, float at, float width,
                float radius, float cy, @NonNull float[] color) {
            float a = bodyLen * (at - width / 2f);
            float b = bodyLen * (at + width / 2f);
            mesh.color(color);
            mesh.cylinder(sx + ux * a, cy, sz + uz * a, sx + ux * b, cy, sz + uz * b,
                    radius * 1.04f, ROUND_SEGMENTS, true, true);
        }

        /** Vertical can with a light top and a "−" stripe towards the last pin. */
        void electrolytic(float x0, float z0, float x1, float z1, float h,
                @NonNull List<IntPoint> pins) {
            float cx = (x0 + x1) / 2f;
            float cz = (z0 + z1) / 2f;
            float radius = Math.max(0.5f, Math.min(x1 - x0, z1 - z0) / 2f * 0.94f);
            float y0 = top + 0.3f;
            float y1 = top + Math.max(h, 1.5f);
            mesh.color(ELECTROLYTIC);
            mesh.cylinderY(cx, cz, radius, y0, y1, ROUND_SEGMENTS);
            mesh.metal(ELECTROLYTIC_TOP);
            mesh.cylinderY(cx, cz, radius * 0.82f, y1, y1 + 0.05f, ROUND_SEGMENTS);
            if (pins.size() >= 2) {
                IntPoint minus = pins.get(pins.size() - 1);
                float dx = x(minus.xUnits) - cx;
                float dz = z(minus.yUnits) - cz;
                float d = (float) Math.sqrt(dx * dx + dz * dz);
                if (d > 1e-3f) {
                    float ux = dx / d;
                    float uz = dz / d;
                    mesh.color(ELECTROLYTIC_TOP);
                    mesh.orientedBox(cx + ux * (radius - 0.05f), cz + uz * (radius - 0.05f),
                            -uz, ux, radius * 0.28f, 0.12f, y0 + 0.4f, y1 - 0.3f);
                }
            }
        }

        /** Ceramic disc standing across the pin line on two leads. */
        void ceramic(float h, @NonNull IntPoint p1, @NonNull IntPoint p2) {
            float ax = x(p1.xUnits);
            float az = z(p1.yUnits);
            float bx = x(p2.xUnits);
            float bz = z(p2.yUnits);
            float dx = bx - ax;
            float dz = bz - az;
            float dist = Math.max(0.5f, (float) Math.sqrt(dx * dx + dz * dz));
            float ux = dx / dist;
            float uz = dz / dist;
            float radius = clamp(Math.min(h / 2f - 0.6f, dist / 2f + 0.9f), 1f, 6f);
            float cy = top + Math.max(h - radius, radius + 1f);
            float mx = (ax + bx) / 2f;
            float mz = (az + bz) / 2f;
            mesh.metal(METAL);
            mesh.cylinder(ax, top, az, ax, cy - radius * 0.4f, az, 0.25f, LEAD_SEGMENTS, false,
                    false);
            mesh.cylinder(bx, top, bz, bx, cy - radius * 0.4f, bz, 0.25f, LEAD_SEGMENTS, false,
                    false);
            // Disc axis is perpendicular to the pin line, in the board plane.
            float px = -uz * 0.9f;
            float pz = ux * 0.9f;
            mesh.color(CERAMIC);
            mesh.cylinder(mx - px, cy, mz - pz, mx + px, cy, mz + pz, radius, ROUND_SEGMENTS,
                    true, true);
        }

        void led(float x0, float z0, float x1, float z1, float h, @NonNull List<IntPoint> pins) {
            float cx = (x0 + x1) / 2f;
            float cz = (z0 + z1) / 2f;
            float radius = clamp(Math.min(x1 - x0, z1 - z0) / 2f * 0.95f, 1f, 3f);
            float yBase = top + 2f;
            float yTop = top + Math.max(h, 2f + radius * 2f);
            mesh.metal(METAL);
            for (IntPoint p : pins) {
                lead(x(p.xUnits), z(p.yUnits), yBase, 0.22f);
            }
            mesh.color(LED_RED[0], LED_RED[1], LED_RED[2], 0.45f);
            mesh.cylinderY(cx, cz, radius * 1.12f, yBase, yBase + 0.9f, ROUND_SEGMENTS);
            mesh.cylinder(cx, yBase + 0.9f, cz, cx, yTop - radius, cz, radius, ROUND_SEGMENTS,
                    false, false);
            mesh.dome(cx, yTop - radius, cz, radius, 5, ROUND_SEGMENTS);
        }

        void transistor(float x0, float z0, float x1, float z1, float h,
                @NonNull List<IntPoint> pins, boolean to220) {
            float cx = (x0 + x1) / 2f;
            float cz = (z0 + z1) / 2f;
            float legs = 2.5f;
            float y0 = top + legs;
            mesh.metal(METAL);
            for (IntPoint p : pins) {
                lead(x(p.xUnits), z(p.yUnits), y0 + 0.3f, 0.25f);
            }
            if (!to220) {
                float radius = Math.max(0.6f, Math.min(x1 - x0, z1 - z0) / 2f * 0.9f);
                mesh.color(BLACK);
                mesh.cylinderY(cx, cz, radius, y0, top + Math.max(h, legs + 1.5f),
                        ROUND_SEGMENTS);
                return;
            }
            // TO-220: body upright along the pin line + metal tab with a hole on top.
            float ux = 1f;
            float uz = 0f;
            if (pins.size() >= 2) {
                float dx = x(pins.get(pins.size() - 1).xUnits) - x(pins.get(0).xUnits);
                float dz = z(pins.get(pins.size() - 1).yUnits) - z(pins.get(0).yUnits);
                float d = (float) Math.sqrt(dx * dx + dz * dz);
                if (d > 1e-3f) {
                    ux = dx / d;
                    uz = dz / d;
                }
            }
            float along = Math.abs(ux) > 0.5f ? (x1 - x0) : (z1 - z0);
            float across = Math.abs(ux) > 0.5f ? (z1 - z0) : (x1 - x0);
            float halfLen = Math.max(1f, Math.min(5f, along / 2f));
            float halfThick = Math.max(0.5f, Math.min(2.25f, across / 2f));
            float total = Math.max(h, legs + 6f);
            float bodyH = (total - legs) * 0.6f;
            float y1 = y0 + bodyH;
            float yTab = top + total;
            mesh.color(BLACK);
            mesh.orientedBox(cx, cz, ux, uz, halfLen, halfThick, y0, y1);
            float tabHalf = Math.min(0.65f, halfThick);
            float off = halfThick - tabHalf;
            // Tab sits on the back side (−perpendicular).
            float bx = cx + uz * off;
            float bz = cz - ux * off;
            mesh.metal(METAL);
            mesh.orientedBox(bx, bz, ux, uz, halfLen, tabHalf, y0 + bodyH * 0.2f, yTab);
            float holeY = (y1 + yTab) / 2f;
            float hr = Math.min(1.6f, (yTab - y1) / 3f);
            mesh.color(HOLE);
            mesh.cylinder(bx + uz * (tabHalf + 0.03f), holeY, bz - ux * (tabHalf + 0.03f),
                    bx - uz * (tabHalf + 0.03f), holeY, bz + ux * (tabHalf + 0.03f), hr, 12,
                    true, true);
        }

        void connector(float x0, float z0, float x1, float z1, float h,
                @NonNull List<IntPoint> pins, boolean terminal) {
            if (terminal) {
                mesh.color(TERMINAL);
                mesh.box(x0 + 0.1f, top, z0 + 0.1f, x1 - 0.1f, top + Math.max(h, 2f), z1 - 0.1f);
                float screw = Math.max(0.4f, Math.min(1.1f, gridStep / 100f * 0.42f));
                for (IntPoint p : pins) {
                    float px = x(p.xUnits);
                    float pz = z(p.yUnits);
                    mesh.metal(METAL);
                    mesh.cylinderY(px, pz, screw, top + Math.max(h, 2f),
                            top + Math.max(h, 2f) + 0.12f, 12);
                    mesh.color(HOLE);
                    float slot = screw * 0.9f;
                    mesh.box(px - slot, top + Math.max(h, 2f) + 0.12f, pz - 0.12f, px + slot,
                            top + Math.max(h, 2f) + 0.16f, pz + 0.12f);
                }
                return;
            }
            float base = Math.min(2.5f, Math.max(1f, h * 0.3f));
            mesh.color(BLACK);
            mesh.box(x0, top, z0, x1, top + base, z1);
            float pinTop = top + Math.max(h, base + 3f);
            mesh.metal(GOLD);
            for (IntPoint p : pins) {
                lead(x(p.xUnits), z(p.yUnits), pinTop, 0.32f);
            }
        }

        void block(float x0, float z0, float x1, float z1, float h, @NonNull float[] color,
                @NonNull List<IntPoint> pins) {
            mesh.metal(METAL);
            for (IntPoint p : pins) {
                lead(x(p.xUnits), z(p.yUnits), top + 0.6f, 0.25f);
            }
            float inset = 0.2f;
            float bx0 = Math.min(x0 + inset, (x0 + x1) / 2f - 0.4f);
            float bx1 = Math.max(x1 - inset, (x0 + x1) / 2f + 0.4f);
            float bz0 = Math.min(z0 + inset, (z0 + z1) / 2f - 0.4f);
            float bz1 = Math.max(z1 - inset, (z0 + z1) / 2f + 0.4f);
            mesh.color(color);
            mesh.box(bx0, top + 0.5f, bz0, bx1, top + Math.max(h, 1f), bz1);
        }

        // ------------------------------------------------------------ connections

        /** Routed segments: traces/wires on a side, jumpers as arcs above the board. */
        void routes(@NonNull List<RouteSegmentEntity> routes) {
            float[] traceColor = boardType == BoardType.ETCHED_SINGLE ? COPPER : TIN;
            for (RouteSegmentEntity s : routes) {
                if (s == null) {
                    continue;
                }
                float ax = x(s.x1Units);
                float az = z(s.y1Units);
                float bx = x(s.x2Units);
                float bz = z(s.y2Units);
                float dx = bx - ax;
                float dz = bz - az;
                float len = (float) Math.sqrt(dx * dx + dz * dz);
                if (len < 1e-3f) {
                    continue;
                }
                RouteLayer layer = s.layer != null ? s.layer : RouteLayer.BOTTOM;
                if (layer == RouteLayer.JUMPER) {
                    jumper(ax, az, bx, bz, len);
                    continue;
                }
                float halfW = Math.max(0.6f, s.widthUnits / 100f) / 2f;
                float cx = (ax + bx) / 2f;
                float cz = (az + bz) / 2f;
                mesh.metal(traceColor);
                if (layer == RouteLayer.TOP) {
                    mesh.orientedBox(cx, cz, dx, dz, len / 2f, halfW, top + 0.02f, top + 0.12f);
                } else {
                    mesh.orientedBox(cx, cz, dx, dz, len / 2f, halfW, bottom - 0.12f,
                            bottom - 0.02f);
                }
            }
        }

        void jumper(float ax, float az, float bx, float bz, float len) {
            float height = clamp(len * 0.25f, 2f, 6f);
            int steps = 10;
            mesh.color(JUMPER);
            float px = ax;
            float py = top;
            float pz = az;
            for (int i = 1; i <= steps; i++) {
                float t = i / (float) steps;
                float nx = ax + (bx - ax) * t;
                float nz = az + (bz - az) * t;
                float ny = top + height * (float) Math.sin(Math.PI * t);
                mesh.cylinder(px, py, pz, nx, ny, nz, 0.35f, LEAD_SEGMENTS, false, false);
                px = nx;
                py = ny;
                pz = nz;
            }
        }

        /** No routes yet: thin air wires (MST per net) on the solder side, colored by net type. */
        void airWires(@NonNull Map<Long, List<IntPoint>> pinsByNet,
                @NonNull Map<Long, NetType> netTypes) {
            List<RatsnestBuilder.NetPoints> nets = new ArrayList<>(pinsByNet.size());
            for (Map.Entry<Long, List<IntPoint>> e : pinsByNet.entrySet()) {
                NetType type = netTypes.get(e.getKey());
                nets.add(new RatsnestBuilder.NetPoints(e.getKey(),
                        type != null ? type : NetType.SIGNAL, e.getValue()));
            }
            for (RatsnestBuilder.Edge edge : RatsnestBuilder.build(nets).edges) {
                float ax = x(edge.a.xUnits);
                float az = z(edge.a.yUnits);
                float bx = x(edge.b.xUnits);
                float bz = z(edge.b.yUnits);
                float dx = bx - ax;
                float dz = bz - az;
                float len = (float) Math.sqrt(dx * dx + dz * dz);
                if (len < 1e-3f) {
                    continue;
                }
                mesh.color(netColor(edge.type));
                mesh.orientedBox((ax + bx) / 2f, (az + bz) / 2f, dx, dz, len / 2f, 0.2f,
                        bottom - 0.10f, bottom - 0.05f);
            }
        }
    }

    /** A placed part with its pins, collected before drawing. */
    private static final class Placed {
        @Nullable
        final ComponentTemplateEntity template;
        @NonNull
        final ComponentInstanceEntity component;
        final int rotation;
        @NonNull
        final IntRect bounds;
        /** Unrotated pin offsets, sorted by pin number. */
        @NonNull
        final List<IntPoint> local;
        /** Absolute pin positions on the board. */
        @NonNull
        final List<IntPoint> pins;

        Placed(@Nullable ComponentTemplateEntity template,
                @NonNull ComponentInstanceEntity component, int rotation, @NonNull IntRect bounds,
                @NonNull List<IntPoint> local, @NonNull List<IntPoint> pins) {
            this.template = template;
            this.component = component;
            this.rotation = rotation;
            this.bounds = bounds;
            this.local = local;
            this.pins = pins;
        }
    }

    private static final float[] COS8 = trig(8, true);
    private static final float[] SIN8 = trig(8, false);
    private static final float[] COS16 = trig(16, true);
    private static final float[] SIN16 = trig(16, false);

    @NonNull
    private static float[] trig(int n, boolean cos) {
        float[] out = new float[n];
        for (int k = 0; k < n; k++) {
            double a = 2.0 * Math.PI * k / n;
            out[k] = (float) (cos ? Math.cos(a) : Math.sin(a));
        }
        return out;
    }

    /** {@code cos} of polygon angle {@code k} of {@code n} (tables for 8 and 16). */
    static float cos(int k, int n) {
        if (n == 8) {
            return COS8[k];
        }
        if (n == 16) {
            return COS16[k];
        }
        return (float) Math.cos(2.0 * Math.PI * k / n);
    }

    static float sin(int k, int n) {
        if (n == 8) {
            return SIN8[k];
        }
        if (n == 16) {
            return SIN16[k];
        }
        return (float) Math.sin(2.0 * Math.PI * k / n);
    }

    static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
