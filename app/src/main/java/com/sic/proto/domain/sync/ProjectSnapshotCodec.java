package com.sic.proto.domain.sync;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.domain.ai.MiniJson;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Project to compact JSON and back (ADR-013). Pure Java. Database ids differ between phones, so
 * the JSON refers to templates by code and to nets by name, which is unique in a project.
 */
public final class ProjectSnapshotCodec {

    /** Version of the JSON. A document with a higher one was saved by a newer app. */
    public static final int SCHEMA_VERSION = 1;

    /** The JSON is damaged or was not written by this codec. */
    public static final class FormatException extends Exception {
        FormatException(@NonNull String message, @Nullable Throwable cause) {
            super(message, cause);
        }
    }

    private ProjectSnapshotCodec() {
    }

    // ------------------------------------------------------------------ project -> JSON

    @NonNull
    public static String encode(@NonNull ProjectWithDetails details) {
        ProjectEntity p = details.project;
        StringBuilder sb = new StringBuilder(4096);
        sb.append('{');
        text(sb, "name", p.name);
        text(sb, "boardType", p.boardType.name());
        number(sb, "width", p.boardWidthUnits);
        number(sb, "height", p.boardHeightUnits);
        number(sb, "grid", p.gridStepUnits);
        number(sb, "createdAt", p.createdAt);
        number(sb, "updatedAt", p.updatedAt);

        Map<Long, String> netNames = new HashMap<>();
        List<NetWithPins> nets = new ArrayList<>(details.getNets());
        nets.sort(Comparator.comparingLong(n -> n.net.id));
        array(sb, "nets");
        for (NetWithPins n : nets) {
            netNames.put(n.net.id, n.net.name);
            open(sb);
            text(sb, "name", n.net.name);
            text(sb, "type", n.net.netType.name());
            decimal(sb, "mA", n.net.expectedCurrentMa);
            sb.append('}');
        }
        sb.append(']');

        List<ComponentWithPins> parts = new ArrayList<>(details.getComponents());
        parts.sort(Comparator.comparingLong(c -> c.component.id));
        array(sb, "parts");
        for (ComponentWithPins c : parts) {
            part(sb, c, netNames);
        }
        sb.append(']');

        List<RouteSegmentEntity> routes = new ArrayList<>(details.getRouteSegments());
        routes.sort(Comparator.comparingLong(r -> r.id));
        array(sb, "routes");
        for (RouteSegmentEntity r : routes) {
            open(sb);
            text(sb, "net", netNames.get(r.netId));
            text(sb, "layer", r.layer.name());
            number(sb, "x1", r.x1Units);
            number(sb, "y1", r.y1Units);
            number(sb, "x2", r.x2Units);
            number(sb, "y2", r.y2Units);
            number(sb, "width", r.widthUnits);
            flag(sb, "completed", r.isCompleted);
            sb.append('}');
        }
        return sb.append("]}").toString();
    }

    private static void part(@NonNull StringBuilder sb, @NonNull ComponentWithPins details,
            @NonNull Map<Long, String> netNames) {
        ComponentInstanceEntity c = details.component;
        open(sb);
        text(sb, "templateCode", details.template != null ? details.template.code : null);
        text(sb, "designator", c.designator);
        text(sb, "value", c.valueLabel);
        number(sb, "width", c.widthUnits);
        number(sb, "height", c.heightUnits);
        number(sb, "bodyHeight", c.bodyHeightUnits);
        number(sb, "x", c.xUnits);
        number(sb, "y", c.yUnits);
        number(sb, "rotation", c.rotationDeg);
        flag(sb, "locked", c.isLocked);
        flag(sb, "placed", c.isPlaced);
        decimal(sb, "volts", c.ratedVoltageV);
        decimal(sb, "watts", c.ratedPowerW);
        decimal(sb, "mA", c.expectedCurrentMa);
        number(sb, "order", c.assemblyOrder);
        flag(sb, "assembled", c.isAssembled);
        array(sb, "pins");
        for (PinInstanceEntity pin : details.getPins()) {
            open(sb);
            number(sb, "number", pin.pinNumber);
            text(sb, "name", pin.pinName);
            number(sb, "dx", pin.dxUnits);
            number(sb, "dy", pin.dyUnits);
            text(sb, "role", pin.role.name());
            text(sb, "net", pin.netId != null ? netNames.get(pin.netId) : null);
            sb.append('}');
        }
        sb.append("]}");
    }

    private static void key(@NonNull StringBuilder sb, @NonNull String key) {
        if (sb.charAt(sb.length() - 1) != '{') {
            sb.append(',');
        }
        sb.append('"').append(key).append("\":");
    }

    /** Next object of an array. */
    private static void open(@NonNull StringBuilder sb) {
        if (sb.charAt(sb.length() - 1) != '[') {
            sb.append(',');
        }
        sb.append('{');
    }

    private static void array(@NonNull StringBuilder sb, @NonNull String key) {
        key(sb, key);
        sb.append('[');
    }

    /** A missing text is left out. */
    private static void text(
            @NonNull StringBuilder sb, @NonNull String key, @Nullable String value) {
        if (value != null) {
            key(sb, key);
            MiniJson.quote(value, sb);
        }
    }

    private static void number(@NonNull StringBuilder sb, @NonNull String key, long value) {
        key(sb, key);
        sb.append(value);
    }

    private static void decimal(@NonNull StringBuilder sb, @NonNull String key, double value) {
        key(sb, key);
        sb.append(Double.isNaN(value) || Double.isInfinite(value) ? 0 : value);
    }

    private static void flag(@NonNull StringBuilder sb, @NonNull String key, boolean value) {
        key(sb, key);
        sb.append(value);
    }

    // ------------------------------------------------------------------ JSON -> project

    /**
     * Reads the whole project or nothing.
     *
     * @throws FormatException if a field is missing or wrong, or a pin or a route names a net that
     *                         is not in the project
     */
    @NonNull
    public static ProjectSnapshot decode(@NonNull String json) throws FormatException {
        try {
            return read(MiniJson.parse(json));
        } catch (MiniJson.JsonException | RuntimeException e) {
            throw new FormatException("Bad project snapshot: " + e.getMessage(), e);
        }
    }

    @NonNull
    private static ProjectSnapshot read(@Nullable Object root) {
        ProjectSnapshot out = new ProjectSnapshot(new ProjectEntity(
                string(root, "name"),
                BoardType.valueOf(string(root, "boardType")),
                integer(root, "width"),
                integer(root, "height"),
                integer(root, "grid"),
                whole(root, "createdAt"),
                whole(root, "updatedAt")));

        Set<String> netNames = new HashSet<>();
        for (Object n : list(root, "nets")) {
            NetEntity net = new NetEntity(0, string(n, "name"),
                    NetType.valueOf(string(n, "type")), decimal(n, "mA"));
            if (!netNames.add(net.name)) {
                throw new IllegalArgumentException("two nets " + net.name);
            }
            out.nets.add(net);
        }

        for (Object c : list(root, "parts")) {
            ProjectSnapshot.Part part = new ProjectSnapshot.Part(
                    MiniJson.string(MiniJson.get(c, "templateCode")),
                    new ComponentInstanceEntity(0, null,
                            string(c, "designator"),
                            string(c, "value"),
                            integer(c, "width"),
                            integer(c, "height"),
                            integer(c, "bodyHeight"),
                            integer(c, "x"),
                            integer(c, "y"),
                            integer(c, "rotation"),
                            flag(c, "locked"),
                            flag(c, "placed"),
                            decimal(c, "volts"),
                            decimal(c, "watts"),
                            decimal(c, "mA"),
                            integer(c, "order"),
                            flag(c, "assembled")));
            Set<Integer> pinNumbers = new HashSet<>();
            for (Object p : list(c, "pins")) {
                PinInstanceEntity pin = new PinInstanceEntity(0,
                        integer(p, "number"), string(p, "name"), integer(p, "dx"),
                        integer(p, "dy"), PinRole.valueOf(string(p, "role")), null);
                if (!pinNumbers.add(pin.pinNumber)) {
                    throw new IllegalArgumentException("two pins " + pin.pinNumber);
                }
                Object net = MiniJson.get(p, "net");
                part.pins.add(new ProjectSnapshot.Pin(
                        pin, net == null ? null : known(netNames, string(p, "net"))));
            }
            out.parts.add(part);
        }

        for (Object r : list(root, "routes")) {
            out.routes.add(new ProjectSnapshot.Route(
                    new RouteSegmentEntity(0, 0,
                            RouteLayer.valueOf(string(r, "layer")),
                            integer(r, "x1"), integer(r, "y1"),
                            integer(r, "x2"), integer(r, "y2"),
                            integer(r, "width"),
                            flag(r, "completed")),
                    known(netNames, string(r, "net"))));
        }
        return out;
    }

    @NonNull
    private static String known(@NonNull Set<String> netNames, @NonNull String name) {
        if (!netNames.contains(name)) {
            throw new IllegalArgumentException("no net " + name);
        }
        return name;
    }

    @NonNull
    private static <T> T field(
            @Nullable Object object, @NonNull String key, @NonNull Class<T> type) {
        Object value = MiniJson.get(object, key);
        if (!type.isInstance(value)) {
            throw new IllegalArgumentException("no " + type.getSimpleName() + " " + key);
        }
        return type.cast(value);
    }

    @NonNull
    private static String string(@Nullable Object object, @NonNull String key) {
        return field(object, key, String.class);
    }

    @NonNull
    private static List<?> list(@Nullable Object object, @NonNull String key) {
        return field(object, key, List.class);
    }

    private static boolean flag(@Nullable Object object, @NonNull String key) {
        return field(object, key, Boolean.class);
    }

    private static double decimal(@Nullable Object object, @NonNull String key) {
        double value = field(object, key, Double.class);
        if (Double.isInfinite(value)) {
            throw new IllegalArgumentException("too large " + key);
        }
        return value;
    }

    private static long whole(@Nullable Object object, @NonNull String key) {
        double value = decimal(object, key);
        if (value != Math.rint(value) || Math.abs(value) > 1L << 53) {
            throw new IllegalArgumentException("not a whole number: " + key);
        }
        return (long) value;
    }

    private static int integer(@Nullable Object object, @NonNull String key) {
        return Math.toIntExact(whole(object, key));
    }
}
