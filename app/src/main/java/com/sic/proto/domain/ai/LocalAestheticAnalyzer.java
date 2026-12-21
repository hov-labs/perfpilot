package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.seed.BuiltInTemplates;
import com.sic.proto.domain.placement.AestheticRule;
import com.sic.proto.domain.placement.AnchorSpec;
import com.sic.proto.domain.placement.PlacementPreset;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic on-device layout analyzer (ADR-010 fallback, works without internet). Recognizes
 * common patterns from the netlist alone and turns them into soft {@link AestheticRule}s:
 * <ul>
 *   <li>2+ LEDs → one row at the top edge in natural order ({@code LED1, LED2, ...});</li>
 *   <li>2+ resistors → a parallel group; a resistor wired to exactly one LED of that row by a
 *       signal net is kept within 15 mm of it;</li>
 *   <li>a capacitor between power and ground (or between ground and an IC net) is kept within
 *       15 mm of that IC;</li>
 *   <li>ICs → the central zone of the board;</li>
 *   <li>free connectors → the bottom edge (one) or the left edge (several);</li>
 *   <li>a TO-220 regulator → the top edge, or the right edge under an LED bar.</li>
 * </ul>
 * The LED bar, the connectors and the regulator also become {@link AnchorSpec}s, pinned before
 * the annealer arranges the rest around them (TASK-012).
 * Names and explanations come in Russian ({@code "ru"}) or English (anything else).
 */
public final class LocalAestheticAnalyzer {

    public static final double NEAR_LED_MM = 15.0;
    public static final double NEAR_IC_MM = 15.0;

    private LocalAestheticAnalyzer() {
    }

    @NonNull
    public static LayoutPlan analyze(@NonNull ProjectWithDetails details,
            @Nullable String languageCode) {
        ProjectEntity project = details.project;
        if (project == null) {
            throw new IllegalArgumentException("ProjectWithDetails.project must not be null");
        }
        boolean ru = isRussian(languageCode);
        CircuitFacts facts = CircuitFacts.of(details);
        List<AestheticRule> rules = new ArrayList<>();
        List<AnchorSpec> anchors = new ArrayList<>();
        List<String> notes = new ArrayList<>();

        // 1. LED bar / chaser: one neat row at the top, in number order (also an anchor).
        List<CircuitFacts.Part> leds = facts.leds();
        if (leds.size() >= 2) {
            rules.add(AestheticRule.alignRow(AestheticRule.BoardEdge.TOP, names(leds)));
            anchors.add(new AnchorSpec(Arrays.asList(names(leds)),
                    AnchorSpec.AnchorZone.TOP_ROW, true));
            notes.add(ru
                    ? "Светодиоды " + list(leds) + " выстроены в ровный ряд у верхнего края "
                            + "по порядку номеров — так читается индикаторная линейка."
                    : "LEDs " + list(leds) + " form one straight row along the top edge in "
                            + "number order, so the bar reads left to right.");
        }

        // 2. Resistors in parallel; each LED's own resistor next to it.
        List<CircuitFacts.Part> resistors = facts.byCategory(ComponentCategory.RESISTOR);
        resistors.removeAll(leds);
        if (resistors.size() >= 2) {
            rules.add(AestheticRule.parallelGroup(names(resistors)));
            notes.add(ru
                    ? "Резисторы " + list(resistors) + " стоят параллельно, в одной ориентации."
                    : "Resistors " + list(resistors) + " sit in parallel with one orientation.");
            int pairs = 0;
            for (CircuitFacts.Part r : resistors) {
                CircuitFacts.Part led = leds.size() >= 2 ? ownLed(facts, r, leds) : null;
                if (led != null) {
                    rules.add(AestheticRule.keepNear(led.designator, NEAR_LED_MM, r.designator));
                    pairs++;
                }
            }
            if (pairs > 0) {
                notes.add(ru
                        ? "Токоограничивающие резисторы держатся рядом со своими светодиодами "
                                + "(до 15 мм)."
                        : "Each current-limiting resistor stays next to its own LED (within "
                                + "15 mm).");
            }
        }

        // 3. Capacitors that belong to an IC (supply decoupling or timing to ground).
        List<CircuitFacts.Part> ics = facts.byCategory(ComponentCategory.IC);
        if (!ics.isEmpty()) {
            Map<String, List<String>> capsByIc = new LinkedHashMap<>();
            for (CircuitFacts.Part cap : facts.byCategory(ComponentCategory.CAPACITOR)) {
                CircuitFacts.Part ic = icOfCapacitor(facts, cap, ics);
                if (ic != null) {
                    List<String> caps = capsByIc.get(ic.designator);
                    if (caps == null) {
                        caps = new ArrayList<>();
                        capsByIc.put(ic.designator, caps);
                    }
                    caps.add(cap.designator);
                }
            }
            for (Map.Entry<String, List<String>> e : capsByIc.entrySet()) {
                rules.add(AestheticRule.keepNear(e.getKey(), NEAR_IC_MM,
                        e.getValue().toArray(new String[0])));
                notes.add(ru
                        ? "Конденсатор " + String.join(", ", e.getValue()) + " стоит рядом с "
                                + e.getKey() + " (до 15 мм) — короткая петля питания."
                        : "Capacitor " + String.join(", ", e.getValue()) + " stays close to "
                                + e.getKey() + " (within 15 mm) for a short supply loop.");
            }

            // 4. ICs in the middle: most connections meet there.
            rules.add(AestheticRule.centerZone(names(ics)));
            notes.add(ru
                    ? "Микросхема " + list(ics) + " — в центральной зоне платы, к ней сходятся "
                            + "связи."
                    : "IC " + list(ics) + " sits in the central zone where its connections "
                            + "meet.");
        }

        // 5. Free connectors to an edge for easy wiring.
        List<CircuitFacts.Part> connectors = new ArrayList<>();
        for (CircuitFacts.Part c : facts.byCategory(ComponentCategory.CONNECTOR)) {
            if (!c.locked) {
                connectors.add(c);
            }
        }
        // One connector at the bottom (under an LED bar at the top), several along the left.
        if (!connectors.isEmpty()) {
            boolean several = connectors.size() > 1;
            AestheticRule.BoardEdge edge = several
                    ? AestheticRule.BoardEdge.LEFT : AestheticRule.BoardEdge.BOTTOM;
            rules.add(AestheticRule.edgePreference(edge, names(connectors)));
            anchors.add(new AnchorSpec(Arrays.asList(names(connectors)), several
                    ? AnchorSpec.AnchorZone.LEFT_EDGE : AnchorSpec.AnchorZone.BOTTOM_EDGE));
            notes.add(ru
                    ? (several ? "Разъёмы " : "Разъём ") + list(connectors) + " прижат"
                            + (several ? "ы" : "") + " к " + (several ? "левому" : "нижнему")
                            + " краю — удобно подключать провода."
                    : (several ? "Connectors " : "Connector ") + list(connectors) + " go"
                            + (several ? "" : "es") + " to the " + (several ? "left" : "bottom")
                            + " edge for easy wiring.");
        }

        // 6. A TO-220 regulator at an edge (heat, short input/output wiring).
        List<CircuitFacts.Part> regulators = new ArrayList<>();
        for (CircuitFacts.Part p : facts.parts) {
            if (!p.locked && BuiltInTemplates.CODE_REGULATOR_TO220.equals(p.code)) {
                regulators.add(p);
            }
        }
        if (!regulators.isEmpty()) {
            boolean ledBarOnTop = leds.size() >= 2;
            rules.add(AestheticRule.edgePreference(ledBarOnTop
                    ? AestheticRule.BoardEdge.RIGHT : AestheticRule.BoardEdge.TOP,
                    names(regulators)));
            anchors.add(new AnchorSpec(Arrays.asList(names(regulators)), ledBarOnTop
                    ? AnchorSpec.AnchorZone.RIGHT_EDGE : AnchorSpec.AnchorZone.TOP_EDGE));
            notes.add(ru
                    ? "Стабилизатор " + list(regulators) + " стоит у " + (ledBarOnTop
                            ? "правого" : "верхнего") + " края — там проще отводить тепло."
                    : "Regulator " + list(regulators) + " sits at the " + (ledBarOnTop
                            ? "right" : "top") + " edge where heat is easier to handle.");
        }

        if (notes.isEmpty()) {
            notes.add(ru
                    ? "Особых узоров не найдено: расстановка по минимуму перемычек и длины "
                            + "проводов."
                    : "No special pattern found: the layout minimizes jumpers and wire length.");
        }
        boolean neat = false;
        for (AestheticRule r : rules) {
            neat |= r.type == AestheticRule.RuleType.ALIGN_ROW
                    || r.type == AestheticRule.RuleType.PARALLEL_GROUP;
        }
        PlacementPreset preset = neat ? PlacementPreset.NEAT_AESTHETIC : PlacementPreset.BALANCED;
        return new LayoutPlan(LayoutPlan.Source.OFFLINE_FALLBACK,
                circuitName(facts, leds, ics, ru), String.join(" ", notes), rules, preset, null,
                anchors);
    }

    static boolean isRussian(@Nullable String languageCode) {
        return languageCode != null
                && languageCode.trim().toLowerCase(Locale.ROOT).startsWith("ru");
    }

    /** The only LED of {@code leds} that shares a signal (non-supply) net with the resistor. */
    @Nullable
    private static CircuitFacts.Part ownLed(@NonNull CircuitFacts facts,
            @NonNull CircuitFacts.Part resistor, @NonNull List<CircuitFacts.Part> leds) {
        CircuitFacts.Part found = null;
        for (Long net : resistor.netIds) {
            NetType type = facts.netType(net);
            if (type == NetType.POWER || type == NetType.GND || type == NetType.HIGH_CURRENT) {
                continue;
            }
            for (CircuitFacts.Part led : leds) {
                if (led.netIds.contains(net)) {
                    if (found != null && found != led) {
                        return null; // wired to several LEDs: not "its own" one
                    }
                    found = led;
                }
            }
        }
        return found;
    }

    /**
     * The IC a capacitor belongs to: it sits between power and ground, or between ground and one
     * of the IC's nets. The first IC sharing a net wins; a pure power/ground cap goes to the
     * first IC.
     */
    @Nullable
    private static CircuitFacts.Part icOfCapacitor(@NonNull CircuitFacts facts,
            @NonNull CircuitFacts.Part cap, @NonNull List<CircuitFacts.Part> ics) {
        if (!facts.touches(cap, NetType.GND)) {
            return null;
        }
        for (CircuitFacts.Part ic : ics) {
            for (Long net : cap.netIds) {
                if (facts.netType(net) != NetType.GND && ic.netIds.contains(net)) {
                    return ic;
                }
            }
        }
        return facts.touches(cap, NetType.POWER) ? ics.get(0) : null;
    }

    @NonNull
    private static String circuitName(@NonNull CircuitFacts facts,
            @NonNull List<CircuitFacts.Part> leds, @NonNull List<CircuitFacts.Part> ics,
            boolean ru) {
        boolean timer555 = false;
        boolean regulator = false;
        for (CircuitFacts.Part p : facts.parts) {
            String text = (p.code + " " + p.value).toUpperCase(Locale.ROOT);
            timer555 |= p.category == ComponentCategory.IC && text.contains("555");
            regulator |= text.contains("REGULATOR") || text.matches(".*\\b(LM)?78\\d\\d.*")
                    || text.contains("LM317");
        }
        int n = facts.parts.size();
        if (leds.size() >= 3) {
            String base = ru ? "Бегущие огни / линейка из " + leds.size() + " светодиодов"
                    : "LED chaser / bar of " + leds.size() + " LEDs";
            return timer555 ? base + (ru ? " на NE555" : " on NE555") : base;
        }
        if (leds.size() == 2 && timer555) {
            return ru ? "Мигалка на NE555 с двумя светодиодами" : "NE555 two-LED flasher";
        }
        if (timer555) {
            return ru ? "Генератор импульсов / мигалка на NE555" : "NE555 pulse generator / blinker";
        }
        if (regulator) {
            return ru ? "Линейный стабилизатор напряжения" : "Linear voltage regulator";
        }
        if (leds.size() == 2) {
            return ru ? "Индикатор из двух светодиодов" : "Two-LED indicator";
        }
        if (!facts.byCategory(ComponentCategory.TRANSISTOR).isEmpty()) {
            return ru ? "Транзисторный ключ" : "Transistor switch";
        }
        if (!ics.isEmpty()) {
            return ru ? "Схема на микросхеме " + ics.get(0).designator
                    : "Circuit around " + ics.get(0).designator;
        }
        return ru ? "Схема из " + n + " деталей" : "Circuit of " + n + " parts";
    }

    @NonNull
    private static String[] names(@NonNull List<CircuitFacts.Part> parts) {
        String[] out = new String[parts.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = parts.get(i).designator;
        }
        return out;
    }

    @NonNull
    private static String list(@NonNull List<CircuitFacts.Part> parts) {
        return String.join(", ", names(parts));
    }
}
