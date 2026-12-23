package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.seed.BuiltInTemplates;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The built-in part templates as the schematic import sees them (TASK-013): the list offered to
 * Gemini and to the review screen, and the closest valid template for a code the model made up.
 * Pure Java.
 */
public final class ImportTemplates {

    /** One template: code, name, category and pin names ({@code pinNames.get(0)} = pin 1). */
    public static final class Info {
        @NonNull
        public final String code;
        @NonNull
        public final String name;
        @NonNull
        public final ComponentCategory category;
        @NonNull
        public final List<String> pinNames;

        Info(@NonNull String code, @NonNull String name, @NonNull ComponentCategory category,
                @NonNull List<String> pinNames) {
            this.code = code;
            this.name = name;
            this.category = category;
            this.pinNames = Collections.unmodifiableList(pinNames);
        }

        public int pinCount() {
            return pinNames.size();
        }

        /** {@code "A"} for a diode's pin 1, {@code ""} when the name just repeats the number. */
        @NonNull
        public String pinHint(int pinNumber) {
            if (pinNumber < 1 || pinNumber > pinNames.size()) {
                return "";
            }
            String pinName = pinNames.get(pinNumber - 1);
            return pinName.equals(String.valueOf(pinNumber)) ? "" : pinName;
        }
    }

    private static final Pattern NUMBER = Pattern.compile("\\d+");
    private static final Pattern REGULATOR =
            Pattern.compile("REG|TO[_\\- ]?220|\\b(LM|L)?78\\d\\d|LM317");
    private static final Pattern TRANSISTOR =
            Pattern.compile("TRANS|TO[_\\- ]?92|MOSFET|BJT|NPN|PNP");
    private static final Pattern DIODE = Pattern.compile("DIODE|SCHOTTKY|DO[_\\- ]?41|1N\\d");
    private static final Pattern ZENER = Pattern.compile("ZENER|BZ[XVY]|1N47\\d\\d");
    private static final Pattern PHOTODIODE =
            Pattern.compile("PHOTO[_\\- ]?DIODE|(^|[_\\- ])IR[_\\- ]?RX([_\\- ]|$)");
    private static final Pattern IR_LED =
            Pattern.compile("(^|[_\\- ])IR([_\\- ]?(TX|LED|EMITTER)|[_\\- ]|$)|INFRARED|IRLED");
    private static final Pattern LDR = Pattern.compile("LDR|PHOTO[_\\- ]?RES|GL55\\d\\d");
    private static final Pattern TRIMMER = Pattern.compile("POT|TRIM|RM[_\\- ]?065|RHEOSTAT");
    private static final Pattern IC = Pattern.compile("DIP|SOIC|SOP|(^|[_\\- ])IC([_\\- ]|$)");
    private static final Pattern CONNECTOR = Pattern.compile("CONN|HEADER|PLS|TERMINAL|JACK");
    private static final Pattern ELECTROLYTIC = Pattern.compile("ELEC|ELKO|POLAR|TANT");

    private static final List<Info> ALL = load();

    private ImportTemplates() {
    }

    /** All templates in library order. */
    @NonNull
    public static List<Info> all() {
        return ALL;
    }

    /** Exact template by code (case and surrounding spaces ignored), {@code null} if unknown. */
    @Nullable
    public static Info find(@Nullable String code) {
        if (code == null) {
            return null;
        }
        String wanted = code.trim();
        for (Info t : ALL) {
            if (t.code.equalsIgnoreCase(wanted)) {
                return t;
            }
        }
        return null;
    }

    /**
     * The closest template for an unknown {@code rawCode}: by words in the code, then by the
     * designator's letters (Latin and Russian habits: {@code VD}, {@code VT}, {@code DA}...),
     * always with enough pins for {@code maxPin} if any template has that many.
     */
    @NonNull
    public static Info nearest(@Nullable String rawCode, @NonNull String designator, int maxPin) {
        Info t = byCode(rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT), maxPin);
        if (t == null) {
            t = byDesignator(designator, maxPin);
        }
        return t != null && t.pinCount() >= maxPin ? t : byPins(maxPin);
    }

    @Nullable
    private static Info byCode(@NonNull String code, int maxPin) {
        if (code.isEmpty()) {
            return null;
        }
        if (PHOTODIODE.matcher(code).find()) {
            return get(BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM);
        }
        if (IR_LED.matcher(code).find() && (code.contains("LED") || code.contains("TX")
                || code.contains("EMITTER") || code.contains("DIODE"))) {
            return get(BuiltInTemplates.CODE_LED_IR_TX_5MM);
        }
        if (LDR.matcher(code).find()) {
            return get(BuiltInTemplates.CODE_LDR_5MM_100MIL);
        }
        if (TRIMMER.matcher(code).find()) {
            return get(BuiltInTemplates.CODE_POT_TRIMPOT_RM065);
        }
        if (ZENER.matcher(code).find()) {
            return get(BuiltInTemplates.CODE_DIODE_ZENER_DO41);
        }
        if (code.contains("LED")) {
            return get(BuiltInTemplates.CODE_LED_5MM_100MIL);
        }
        if (CONNECTOR.matcher(code).find()) {
            return connector(Math.max(maxPin, packagePins(code, 4)), code.contains("TERMINAL"));
        }
        if (IC.matcher(code).find()) {
            return dip(Math.max(maxPin, packagePins(code, 64)));
        }
        if (REGULATOR.matcher(code).find()) {
            return get(BuiltInTemplates.CODE_REGULATOR_TO220);
        }
        if (TRANSISTOR.matcher(code).find()) {
            return get(BuiltInTemplates.CODE_TRANSISTOR_TO92);
        }
        if (DIODE.matcher(code).find()) {
            return get(BuiltInTemplates.CODE_DIODE_DO41_400MIL);
        }
        if (ELECTROLYTIC.matcher(code).find()) {
            return get(BuiltInTemplates.CODE_CAP_ELEC_100MIL);
        }
        if (code.contains("CAP")) {
            return get(BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        }
        if (code.startsWith("RES")) {
            return get(BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        }
        return null;
    }

    @Nullable
    private static Info byDesignator(@NonNull String designator, int maxPin) {
        String d = designator.trim().toUpperCase(Locale.ROOT);
        int end = 0;
        while (end < d.length() && Character.isLetter(d.charAt(end))) {
            end++;
        }
        switch (d.substring(0, end)) {
            case "R":
                return get(BuiltInTemplates.CODE_RES_AXIAL_400MIL);
            case "C":
                return get(BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
            case "LED":
            case "HL":
                return get(BuiltInTemplates.CODE_LED_5MM_100MIL);
            case "D":
            case "VD":
                return get(BuiltInTemplates.CODE_DIODE_DO41_400MIL);
            case "ZD":
                return get(BuiltInTemplates.CODE_DIODE_ZENER_DO41);
            case "PD":
                return get(BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM);
            case "LDR":
                return get(BuiltInTemplates.CODE_LDR_5MM_100MIL);
            case "RV":
            case "RP":
            case "VR":
            case "POT":
                return get(BuiltInTemplates.CODE_POT_TRIMPOT_RM065);
            case "Q":
            case "VT":
                return get(BuiltInTemplates.CODE_TRANSISTOR_TO92);
            case "U":
            case "IC":
            case "DA":
            case "DD":
                return maxPin == 3 ? get(BuiltInTemplates.CODE_REGULATOR_TO220) : dip(maxPin);
            default:
                return null;
        }
    }

    /** Anything else is wired through a header with that many pins (or the nearest DIP). */
    @NonNull
    private static Info byPins(int pins) {
        return pins <= 4 ? connector(pins, false) : dip(pins);
    }

    @NonNull
    private static Info connector(int pins, boolean terminal) {
        if (pins > 4) {
            return dip(pins);
        }
        if (pins == 4) {
            return get(BuiltInTemplates.CODE_CONN_PLS_4);
        }
        if (pins == 3) {
            return get(BuiltInTemplates.CODE_CONN_PLS_3);
        }
        return get(terminal ? BuiltInTemplates.CODE_CONN_TERMINAL_2P_508
                : BuiltInTemplates.CODE_CONN_PLS_2);
    }

    @NonNull
    private static Info dip(int pins) {
        return get(pins <= 8 ? BuiltInTemplates.CODE_IC_DIP_8
                : pins <= 14 ? BuiltInTemplates.CODE_IC_DIP_14
                : BuiltInTemplates.CODE_IC_DIP_16);
    }

    /** The last number of the code that looks like a pin count ({@code SOIC-14 -> 14}). */
    private static int packagePins(@NonNull String code, int max) {
        int pins = 0;
        Matcher m = NUMBER.matcher(code);
        while (m.find()) {
            if (m.group().length() <= 2) {
                int n = Integer.parseInt(m.group());
                if (n >= 1 && n <= max) {
                    pins = n;
                }
            }
        }
        return pins;
    }

    @NonNull
    private static Info get(@NonNull String code) {
        Info t = find(code);
        if (t == null) {
            throw new IllegalStateException("Missing built-in template " + code);
        }
        return t;
    }

    @NonNull
    private static List<Info> load() {
        List<Info> out = new ArrayList<>();
        for (BuiltInTemplates.TemplateSpec spec : BuiltInTemplates.createAll()) {
            List<String> names = new ArrayList<>(spec.pins.size());
            for (TemplatePinEntity pin : spec.pins) {
                names.add(pin.pinName);
            }
            out.add(new Info(spec.template.code, spec.template.name, spec.template.category,
                    names));
        }
        return Collections.unmodifiableList(out);
    }
}
