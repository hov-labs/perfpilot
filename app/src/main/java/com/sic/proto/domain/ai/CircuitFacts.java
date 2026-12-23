package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.seed.BuiltInTemplates;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only facts about a project's circuit shared by the netlist serializer and the offline
 * analyzer: parts sorted naturally by designator ({@code R2 < R10}), each part's nets and the net
 * types. Pure Java.
 */
final class CircuitFacts {

    /** One part with what the analyzers need. */
    static final class Part {
        @NonNull
        final String designator;
        @NonNull
        final String code;
        @NonNull
        final ComponentCategory category;
        @NonNull
        final String value;
        final int widthUnits;
        final int heightUnits;
        final boolean locked;
        /** Ids of the nets this part's pins are on, in pin order, without duplicates. */
        @NonNull
        final Set<Long> netIds;

        Part(@NonNull String designator, @NonNull String code,
                @NonNull ComponentCategory category, @NonNull String value, int widthUnits,
                int heightUnits, boolean locked, @NonNull Set<Long> netIds) {
            this.designator = designator;
            this.code = code;
            this.category = category;
            this.value = value;
            this.widthUnits = widthUnits;
            this.heightUnits = heightUnits;
            this.locked = locked;
            this.netIds = netIds;
        }
    }

    static final Comparator<String> NATURAL = CircuitFacts::compareNatural;

    @NonNull
    final List<Part> parts;
    /** Nets by id, sorted by name. */
    @NonNull
    final Map<Long, NetEntity> nets;
    /** Net id → {@code "U1:8"} pin references, sorted naturally. */
    @NonNull
    final Map<Long, List<String>> netPins;

    private CircuitFacts(@NonNull List<Part> parts, @NonNull Map<Long, NetEntity> nets,
            @NonNull Map<Long, List<String>> netPins) {
        this.parts = parts;
        this.nets = nets;
        this.netPins = netPins;
    }

    @NonNull
    static CircuitFacts of(@NonNull ProjectWithDetails details) {
        List<NetEntity> netList = new ArrayList<>();
        for (NetWithPins n : details.getNets()) {
            if (n != null && n.net != null) {
                netList.add(n.net);
            }
        }
        Collections.sort(netList, (a, b) -> compareNatural(a.name, b.name));
        Map<Long, NetEntity> nets = new LinkedHashMap<>();
        Map<Long, List<String>> netPins = new HashMap<>();
        for (NetEntity n : netList) {
            nets.put(n.id, n);
            netPins.put(n.id, new ArrayList<>());
        }
        List<Part> parts = new ArrayList<>();
        for (ComponentWithPins cwp : details.getComponents()) {
            if (cwp == null || cwp.component == null) {
                continue;
            }
            ComponentInstanceEntity c = cwp.component;
            String designator = c.designator != null ? c.designator.trim() : "";
            if (designator.isEmpty()) {
                continue;
            }
            List<PinInstanceEntity> pins = new ArrayList<>(cwp.getPins());
            Collections.sort(pins, (a, b) -> Integer.compare(a.pinNumber, b.pinNumber));
            Set<Long> netIds = new LinkedHashSet<>();
            for (PinInstanceEntity p : pins) {
                if (p.netId != null && nets.containsKey(p.netId)) {
                    netIds.add(p.netId);
                    netPins.get(p.netId).add(designator + ":" + p.pinNumber);
                }
            }
            String code = cwp.template != null && cwp.template.code != null
                    ? cwp.template.code : "";
            ComponentCategory category = cwp.template != null && cwp.template.category != null
                    ? cwp.template.category : ComponentCategory.OTHER;
            parts.add(new Part(designator, code, category,
                    c.valueLabel != null ? c.valueLabel.trim() : "", Math.max(0, c.widthUnits),
                    Math.max(0, c.heightUnits), c.isLocked, netIds));
        }
        Collections.sort(parts, (a, b) -> compareNatural(a.designator, b.designator));
        for (List<String> refs : netPins.values()) {
            Collections.sort(refs, NATURAL);
        }
        return new CircuitFacts(Collections.unmodifiableList(parts), nets, netPins);
    }

    /** Parts of a category, in natural designator order. */
    @NonNull
    List<Part> byCategory(@NonNull ComponentCategory category) {
        List<Part> out = new ArrayList<>();
        for (Part p : parts) {
            if (p.category == category) {
                out.add(p);
            }
        }
        return out;
    }

    /**
     * Indicator LEDs: LED category, an LED code or an {@code LED*} designator. An infrared LED is
     * part of a sensor, not of an indicator bar, so it is left out.
     */
    @NonNull
    List<Part> leds() {
        List<Part> out = new ArrayList<>();
        for (Part p : parts) {
            if (BuiltInTemplates.CODE_LED_IR_TX_5MM.equalsIgnoreCase(p.code)) {
                continue;
            }
            if (p.category == ComponentCategory.LED
                    || p.code.toUpperCase(Locale.ROOT).contains("LED")
                    || p.designator.toUpperCase(Locale.ROOT).startsWith("LED")) {
                out.add(p);
            }
        }
        return out;
    }

    @Nullable
    NetType netType(long netId) {
        NetEntity n = nets.get(netId);
        return n != null ? n.netType : null;
    }

    boolean touches(@NonNull Part part, @NonNull NetType type) {
        for (Long id : part.netIds) {
            if (netType(id) == type) {
                return true;
            }
        }
        return false;
    }

    /** {@code true} if the two parts share at least one net. */
    static boolean share(@NonNull Part a, @NonNull Part b) {
        for (Long id : a.netIds) {
            if (b.netIds.contains(id)) {
                return true;
            }
        }
        return false;
    }

    /** Natural order: letters case-insensitively, digit runs by value ({@code R2 < R10}). */
    static int compareNatural(@Nullable String a, @Nullable String b) {
        String x = a != null ? a : "";
        String y = b != null ? b : "";
        int i = 0;
        int j = 0;
        while (i < x.length() && j < y.length()) {
            char cx = x.charAt(i);
            char cy = y.charAt(j);
            if (Character.isDigit(cx) && Character.isDigit(cy)) {
                int si = i;
                int sj = j;
                while (i < x.length() && Character.isDigit(x.charAt(i))) {
                    i++;
                }
                while (j < y.length() && Character.isDigit(y.charAt(j))) {
                    j++;
                }
                String nx = x.substring(si, i).replaceFirst("^0+(?=.)", "");
                String ny = y.substring(sj, j).replaceFirst("^0+(?=.)", "");
                if (nx.length() != ny.length()) {
                    return nx.length() - ny.length();
                }
                int c = nx.compareTo(ny);
                if (c != 0) {
                    return c;
                }
            } else {
                int c = Character.compare(Character.toUpperCase(cx), Character.toUpperCase(cy));
                if (c != 0) {
                    return c;
                }
                i++;
                j++;
            }
        }
        int byLength = (x.length() - i) - (y.length() - j);
        return byLength != 0 ? byLength : x.compareTo(y);
    }
}
