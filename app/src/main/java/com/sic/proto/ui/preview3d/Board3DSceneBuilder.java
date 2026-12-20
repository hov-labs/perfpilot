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
 * Builds a simplified 3D mesh of a project's board layout (Screen 6). Pure Java.
 *
 * <p>Axes: X = board x in mm minus half the width (right), Z = board y in mm minus half the height
 * (towards the viewer in the 2D top view), Y = up. The board is a 1.6 mm slab centered at the
 * origin: the component side is at {@code Y = +0.8}, the solder side at {@code Y = −0.8}.
 * Only placed parts ({@code isPlaced}) are shown. Shapes are deliberately approximate.
 */
public final class Board3DSceneBuilder {

    public static final float BOARD_THICKNESS_MM = 1.6f;
    /** Above this many grid holes the hole markers are skipped (huge boards stay light). */
    static final int MAX_GRID_HOLES = 6000;

    private static final float SURFACE_EPS = 0.04f;
    private static final int ROUND_SEGMENTS = 14;
    private static final int LEAD_SEGMENTS = 6;

    // Palette (linear RGB 0..1).
    private static final float[] BROWN_BOARD = {0.55f, 0.36f, 0.20f};
    private static final float[] GREEN_BOARD = {0.12f, 0.45f, 0.24f};
    private static final float[] ETCHED_BOARD = {0.82f, 0.78f, 0.58f};
    private static final float[] HOLE = {0.10f, 0.08f, 0.06f};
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

    /** Builds the mesh of {@code details}; never returns geometry outside the board footprint. */
    @NonNull
    public static Board3DScene build(@NonNull ProjectWithDetails details) {
        ProjectEntity project = details.project;
        if (project == null) {
            throw new IllegalArgumentException("ProjectWithDetails.project must not be null");
        }
        return new Builder(project).build(details);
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
        final BoardType boardType;
        final float widthMm;
        final float heightMm;
        final int gridStep;
        final float top = BOARD_THICKNESS_MM / 2f;
        final float bottom = -BOARD_THICKNESS_MM / 2f;

        Builder(@NonNull ProjectEntity project) {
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
            boardSlab();
            boolean perfboard = boardType != BoardType.ETCHED_SINGLE;
            if (perfboard) {
                gridHoles();
            }

            Map<Long, NetType> netTypes = new HashMap<>();
            for (NetWithPins n : details.getNets()) {
                if (n != null && n.net != null) {
                    netTypes.put(n.net.id, n.net.netType);
                }
            }
            Map<Long, List<IntPoint>> pinsByNet = new LinkedHashMap<>();
            int placed = 0;
            for (ComponentWithPins cwp : details.getComponents()) {
                if (cwp == null || cwp.component == null || !cwp.component.isPlaced) {
                    continue;
                }
                placed++;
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
                IntRect bounds = BoardGeometry.getComponentBounds(c.xUnits, c.yUnits,
                        Math.max(0, c.widthUnits), Math.max(0, c.heightUnits), rot, local);
                part(cwp.template, c, bounds, abs, perfboard);
            }

            List<RouteSegmentEntity> routes = details.getRouteSegments();
            boolean drawsRoutes = !routes.isEmpty();
            if (drawsRoutes) {
                routes(routes);
            } else {
                airWires(pinsByNet, netTypes);
            }
            return new Board3DScene(mesh, widthMm, heightMm, BOARD_THICKNESS_MM, placed,
                    drawsRoutes);
        }

        // ------------------------------------------------------------ board

        void boardSlab() {
            switch (boardType) {
                case GREEN_PERFBOARD:
                    mesh.color(GREEN_BOARD);
                    break;
                case ETCHED_SINGLE:
                    mesh.color(ETCHED_BOARD);
                    break;
                case BROWN_PERFBOARD:
                default:
                    mesh.color(BROWN_BOARD);
                    break;
            }
            mesh.box(-widthMm / 2f, bottom, -heightMm / 2f, widthMm / 2f, top, heightMm / 2f);
        }

        /**
         * Perfboard holes on the grid: brown boards have copper pads only on the solder side,
         * green (plated) boards have tinned pads on both sides.
         */
        void gridHoles() {
            int wUnits = Math.round(widthMm * 100f);
            int hUnits = Math.round(heightMm * 100f);
            int nx = Math.max(0, (wUnits - 1) / gridStep);
            int nz = Math.max(0, (hUnits - 1) / gridStep);
            if ((long) nx * nz > MAX_GRID_HOLES) {
                return;
            }
            boolean plated = boardType == BoardType.GREEN_PERFBOARD;
            float pad = Math.min(1.7f, gridStep / 100f * 0.68f) / 2f;
            float hole = pad * 0.52f;
            for (int i = 1; i <= nx; i++) {
                float cx = x(i * gridStep);
                for (int j = 1; j <= nz; j++) {
                    float cz = z(j * gridStep);
                    float upY = top + SURFACE_EPS;
                    float downY = bottom - SURFACE_EPS;
                    if (plated) {
                        mesh.color(TIN);
                        mesh.quadY(upY, cx - pad, cz - pad, cx + pad, cz + pad, true);
                    }
                    mesh.color(HOLE);
                    mesh.quadY(upY + 0.01f, cx - hole, cz - hole, cx + hole, cz + hole, true);
                    mesh.color(plated ? TIN : COPPER);
                    mesh.quadY(downY, cx - pad, cz - pad, cx + pad, cz + pad, false);
                    mesh.color(HOLE);
                    mesh.quadY(downY - 0.01f, cx - hole, cz - hole, cx + hole, cz + hole, false);
                }
            }
        }

        // ------------------------------------------------------------ parts

        void part(@Nullable ComponentTemplateEntity template, @NonNull ComponentInstanceEntity c,
                @NonNull IntRect bounds, @NonNull List<IntPoint> pins, boolean perfboard) {
            ComponentCategory category = template != null && template.category != null
                    ? template.category : ComponentCategory.OTHER;
            String code = template != null && template.code != null
                    ? template.code.toUpperCase(Locale.ROOT) : "";
            float h = bodyHeightMm(c.bodyHeightUnits, category);
            float x0 = x(bounds.leftUnits);
            float z0 = z(bounds.topUnits);
            float x1 = x(bounds.rightUnits);
            float z1 = z(bounds.bottomUnits);

            solderJoints(pins, perfboard);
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

        /** Solder joints under every pin (copper pads drilled on an etched board). */
        void solderJoints(@NonNull List<IntPoint> pins, boolean perfboard) {
            for (IntPoint p : pins) {
                float cx = x(p.xUnits);
                float cz = z(p.yUnits);
                if (!perfboard) {
                    float pad = 0.9f;
                    mesh.color(COPPER);
                    mesh.quadY(bottom - SURFACE_EPS, cx - pad, cz - pad, cx + pad, cz + pad,
                            false);
                    mesh.color(HOLE);
                    mesh.quadY(top + SURFACE_EPS, cx - 0.4f, cz - 0.4f, cx + 0.4f, cz + 0.4f,
                            true);
                }
                mesh.color(SOLDER);
                mesh.cylinderY(cx, cz, 0.62f, bottom - 0.45f, bottom - SURFACE_EPS, 8);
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
            mesh.color(METAL);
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

            mesh.color(METAL);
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
            mesh.color(ELECTROLYTIC_TOP);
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
            mesh.color(METAL);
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
            mesh.color(METAL);
            for (IntPoint p : pins) {
                lead(x(p.xUnits), z(p.yUnits), yBase, 0.22f);
            }
            mesh.color(LED_RED);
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
            mesh.color(METAL);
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
            mesh.color(METAL);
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
                    mesh.color(METAL);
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
            mesh.color(GOLD);
            for (IntPoint p : pins) {
                lead(x(p.xUnits), z(p.yUnits), pinTop, 0.32f);
            }
        }

        void block(float x0, float z0, float x1, float z1, float h, @NonNull float[] color,
                @NonNull List<IntPoint> pins) {
            mesh.color(METAL);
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
                mesh.color(traceColor);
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

    static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }
}
