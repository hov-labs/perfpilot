package com.sic.proto.data.seed;

import androidx.annotation.NonNull;

import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.PinRole;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Catalog of built-in through-hole electronic component templates with grid-aligned pin offsets.
 *
 * <p>For every built-in template, pin 1 is anchored at local origin {@code (0, 0)}, and all pin
 * offsets {@code (dxUnits, dyUnits)} are exact multiples of
 * {@link BoardGeometry#DEFAULT_GRID_STEP_UNITS} (254 units = 2.54 mm) so every component remains
 * aligned to perfboard holes at 0, 90, 180, and 270 degree rotations.
 */
public final class BuiltInTemplates {
    public static final String CODE_RES_AXIAL_400MIL = "RES_AXIAL_400MIL";
    public static final String CODE_CAP_CERAMIC_200MIL = "CAP_CERAMIC_200MIL";
    public static final String CODE_CAP_ELEC_100MIL = "CAP_ELEC_100MIL";
    public static final String CODE_CAP_ELEC_200MIL = "CAP_ELEC_200MIL";
    public static final String CODE_DIODE_DO41_400MIL = "DIODE_DO41_400MIL";
    public static final String CODE_LED_5MM_100MIL = "LED_5MM_100MIL";
    public static final String CODE_TRANSISTOR_TO92 = "TRANSISTOR_TO92";
    public static final String CODE_REGULATOR_TO220 = "REGULATOR_TO220";
    public static final String CODE_IC_DIP_8 = "IC_DIP_8";
    public static final String CODE_IC_DIP_14 = "IC_DIP_14";
    public static final String CODE_IC_DIP_16 = "IC_DIP_16";
    public static final String CODE_CONN_PLS_2 = "CONN_PLS_2";
    public static final String CODE_CONN_PLS_3 = "CONN_PLS_3";
    public static final String CODE_CONN_PLS_4 = "CONN_PLS_4";
    public static final String CODE_CONN_TERMINAL_2P_254 = "CONN_TERMINAL_2P_254";
    public static final String CODE_CONN_TERMINAL_2P_508 = "CONN_TERMINAL_2P_508";
    public static final String CODE_POT_TRIMPOT_RM065 = "POT_TRIMPOT_RM065";
    public static final String CODE_LDR_5MM_100MIL = "LDR_5MM_100MIL";
    public static final String CODE_DIODE_ZENER_DO41 = "DIODE_ZENER_DO41";
    public static final String CODE_LED_IR_TX_5MM = "LED_IR_TX_5MM";
    public static final String CODE_PHOTODIODE_IR_RX_5MM = "PHOTODIODE_IR_RX_5MM";
    public static final String CODE_SWITCH_TACTILE_6MM = "SWITCH_TACTILE_6MM";
    public static final String CODE_SWITCH_SLIDE_SPDT = "SWITCH_SLIDE_SPDT";
    public static final String CODE_BUZZER_ACTIVE_12MM = "BUZZER_ACTIVE_12MM";
    public static final String CODE_DISPLAY_7SEG_1DIGIT = "DISPLAY_7SEG_1DIGIT";
    public static final String CODE_RELAY_SRD_5PIN = "RELAY_SRD_5PIN";
    public static final String CODE_CONN_TERMINAL_3P_508 = "CONN_TERMINAL_3P_508";
    public static final String CODE_IC_DIP_28 = "IC_DIP_28";
    public static final String CODE_CRYSTAL_HC49S = "CRYSTAL_HC49S";

    private static final int STEP = BoardGeometry.DEFAULT_GRID_STEP_UNITS; // 254 (2.54 mm)

    private BuiltInTemplates() {
        // Static factory class.
    }

    /**
     * Immutable specification pairing a template header with its pin definitions.
     */
    public static final class TemplateSpec {
        @NonNull
        public final ComponentTemplateEntity template;
        @NonNull
        public final List<TemplatePinEntity> pins;

        public TemplateSpec(
                @NonNull ComponentTemplateEntity template,
                @NonNull List<TemplatePinEntity> pins) {
            this.template = template;
            this.pins = Collections.unmodifiableList(pins);
        }
    }

    /**
     * Creates fresh instances of all built-in component template specifications.
     *
     * @return unmodifiable list of built-in templates and their pins
     */
    @NonNull
    public static List<TemplateSpec> createAll() {
        List<TemplateSpec> specs = new ArrayList<>();

        // 1. Axial resistor 0.25W, 400 mil pitch (1016 units = 4 * 254), pin 1 at (0, 0)
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_RES_AXIAL_400MIL,
                        "Resistor 0.25W (400 mil)",
                        ComponentCategory.RESISTOR,
                        4 * STEP, STEP, 250,
                        false, false, 250.0, 0.25),
                "1", 0, 0, PinRole.PASSIVE,
                "2", 4 * STEP, 0, PinRole.PASSIVE));

        // 2. Ceramic capacitor, 200 mil pitch (508 units = 2 * 254), non-polarized, pin 1 at (0, 0)
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_CAP_CERAMIC_200MIL,
                        "Ceramic Capacitor (200 mil)",
                        ComponentCategory.CAPACITOR,
                        2 * STEP, STEP, 500,
                        false, false, 50.0, 0.0),
                "1", 0, 0, PinRole.PASSIVE,
                "2", 2 * STEP, 0, PinRole.PASSIVE));

        // 3. Electrolytic capacitor, 100 mil pitch (254 units), polarized (+ / -), pin 1 at (0, 0)
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_CAP_ELEC_100MIL,
                        "Electrolytic Capacitor (100 mil)",
                        ComponentCategory.CAPACITOR,
                        2 * STEP, 2 * STEP, 1100,
                        true, false, 25.0, 0.0),
                "+", 0, 0, PinRole.POWER_POS,
                "-", STEP, 0, PinRole.POWER_NEG));

        // 4. Electrolytic capacitor, 200 mil pitch (508 units), polarized (+ / -), pin 1 at (0, 0)
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_CAP_ELEC_200MIL,
                        "Electrolytic Capacitor (200 mil)",
                        ComponentCategory.CAPACITOR,
                        3 * STEP, 3 * STEP, 1250,
                        true, false, 50.0, 0.0),
                "+", 0, 0, PinRole.POWER_POS,
                "-", 2 * STEP, 0, PinRole.POWER_NEG));

        // 5. Rectifier diode DO-41 (e.g. 1N4007), 400 mil pitch (1016 units), polarized (A / K)
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_DIODE_DO41_400MIL,
                        "Diode 1N4007 (DO-41)",
                        ComponentCategory.DIODE,
                        4 * STEP, STEP, 300,
                        true, false, 1000.0, 1.0),
                "A", 0, 0, PinRole.ANODE,
                "K", 4 * STEP, 0, PinRole.CATHODE));

        // 6. LED 5mm, 100 mil pitch (254 units), polarized (A / K)
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_LED_5MM_100MIL,
                        "LED 5mm (100 mil)",
                        ComponentCategory.LED,
                        2 * STEP, 2 * STEP, 860,
                        true, false, 5.0, 0.06),
                "A", 0, 0, PinRole.ANODE,
                "K", STEP, 0, PinRole.CATHODE));

        // 7. Transistor TO-92, 3 inline pins with 100 mil pitch (254 units)
        specs.add(threePinInline(
                new ComponentTemplateEntity(
                        CODE_TRANSISTOR_TO92,
                        "Transistor TO-92",
                        ComponentCategory.TRANSISTOR,
                        2 * STEP, 2 * STEP, 500,
                        true, false, 45.0, 0.5)));

        // 8. Voltage regulator / power transistor TO-220, 3 inline pins with 100 mil pitch
        specs.add(threePinInline(
                new ComponentTemplateEntity(
                        CODE_REGULATOR_TO220,
                        "TO-220 (Regulator / Transistor)",
                        ComponentCategory.TRANSISTOR,
                        4 * STEP, 2 * STEP, 1500,
                        true, false, 35.0, 2.0)));

        // 9-11. Dual In-Line Package ICs: DIP-8, DIP-14, DIP-16 (300 mil = 762 row spacing)
        specs.add(dipIc(CODE_IC_DIP_8, "IC DIP-8", 8));
        specs.add(dipIc(CODE_IC_DIP_14, "IC DIP-14", 14));
        specs.add(dipIc(CODE_IC_DIP_16, "IC DIP-16", 16));

        // 12-14. Pin headers PLS-2, PLS-3, PLS-4 (100 mil = 254 pitch)
        specs.add(pinHeader(CODE_CONN_PLS_2, "Header PLS-2 (2.54mm)", 2, STEP));
        specs.add(pinHeader(CODE_CONN_PLS_3, "Header PLS-3 (2.54mm)", 3, STEP));
        specs.add(pinHeader(CODE_CONN_PLS_4, "Header PLS-4 (2.54mm)", 4, STEP));

        // 15-16. Screw terminal blocks 2-pin (2.54 mm and 5.08 mm pitch)
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_CONN_TERMINAL_2P_254,
                        "Screw Terminal 2-Pin (2.54mm)",
                        ComponentCategory.CONNECTOR,
                        2 * STEP, 3 * STEP, 1000,
                        false, false, 150.0, 0.0),
                "1", 0, 0, PinRole.SIGNAL,
                "2", STEP, 0, PinRole.SIGNAL));

        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_CONN_TERMINAL_2P_508,
                        "Screw Terminal 2-Pin (5.08mm)",
                        ComponentCategory.CONNECTOR,
                        4 * STEP, 3 * STEP, 1000,
                        false, false, 300.0, 0.0),
                "1", 0, 0, PinRole.SIGNAL,
                "2", 2 * STEP, 0, PinRole.SIGNAL));

        // 17. Trimmer potentiometer RM065: a triangle of pins, the wiper (2) opposite 1 and 3
        List<TemplatePinEntity> trimmerPins = new ArrayList<>(3);
        trimmerPins.add(new TemplatePinEntity(0L, 1, "1", 0, 0, PinRole.PASSIVE));
        trimmerPins.add(new TemplatePinEntity(0L, 2, "Wiper", STEP, 2 * STEP, PinRole.SIGNAL));
        trimmerPins.add(new TemplatePinEntity(0L, 3, "3", 2 * STEP, 0, PinRole.PASSIVE));
        specs.add(new TemplateSpec(
                new ComponentTemplateEntity(
                        CODE_POT_TRIMPOT_RM065,
                        "Trimmer Potentiometer (RM065, 3-pin)",
                        ComponentCategory.RESISTOR,
                        3 * STEP, 3 * STEP, 650,
                        false, false, 50.0, 0.1),
                trimmerPins));

        // 18. Photoresistor (LDR) 5mm, 100 mil pitch, non-polarized
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_LDR_5MM_100MIL,
                        "Photoresistor LDR 5mm (GL5539)",
                        ComponentCategory.RESISTOR,
                        2 * STEP, 2 * STEP, 450,
                        false, false, 150.0, 0.1),
                "1", 0, 0, PinRole.PASSIVE,
                "2", STEP, 0, PinRole.PASSIVE));

        // 19. Zener diode DO-41, 400 mil pitch, polarized; normally reverse-biased (K to plus)
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_DIODE_ZENER_DO41,
                        "Zener Diode 1W (DO-41)",
                        ComponentCategory.DIODE,
                        4 * STEP, STEP, 280,
                        true, false, 50.0, 1.0),
                "A", 0, 0, PinRole.ANODE,
                "K", 4 * STEP, 0, PinRole.CATHODE));

        // 20. Infrared LED (transmitter) 5mm, 100 mil pitch, polarized
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_LED_IR_TX_5MM,
                        "IR LED Tx 5mm (940nm)",
                        ComponentCategory.DIODE,
                        2 * STEP, 2 * STEP, 860,
                        true, false, 5.0, 0.1),
                "A", 0, 0, PinRole.ANODE,
                "K", STEP, 0, PinRole.CATHODE));

        // 21. Infrared photodiode (receiver) 5mm, 100 mil pitch; normally reverse-biased
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_PHOTODIODE_IR_RX_5MM,
                        "IR Photodiode Rx 5mm (940nm)",
                        ComponentCategory.DIODE,
                        2 * STEP, 2 * STEP, 860,
                        true, false, 30.0, 0.1),
                "A", 0, 0, PinRole.ANODE,
                "K", STEP, 0, PinRole.CATHODE));

        // 22. Tactile button 6x6mm; inside, 1-2 are one contact and 3-4 the other
        specs.add(new TemplateSpec(
                new ComponentTemplateEntity(
                        CODE_SWITCH_TACTILE_6MM,
                        "Tactile Button 6×6mm (4-pin)",
                        ComponentCategory.OTHER,
                        3 * STEP, 2 * STEP, 500,
                        false, false, 12.0, 0.0),
                Arrays.asList(
                        pin(1, "1", 0, 0, PinRole.PASSIVE),
                        pin(2, "2", 3 * STEP, 0, PinRole.PASSIVE),
                        pin(3, "3", 0, 2 * STEP, PinRole.PASSIVE),
                        pin(4, "4", 3 * STEP, 2 * STEP, PinRole.PASSIVE))));

        // 23. Slide switch SPDT: the common contact is in the middle
        specs.add(new TemplateSpec(
                new ComponentTemplateEntity(
                        CODE_SWITCH_SLIDE_SPDT,
                        "Slide Switch SPDT (3-pin)",
                        ComponentCategory.OTHER,
                        3 * STEP, 2 * STEP, 750,
                        false, false, 50.0, 0.0),
                Arrays.asList(
                        pin(1, "1", 0, 0, PinRole.PASSIVE),
                        pin(2, "COM", STEP, 0, PinRole.SIGNAL),
                        pin(3, "3", 2 * STEP, 0, PinRole.PASSIVE))));

        // 24. Active buzzer 12mm, 300 mil pitch, polarized
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_BUZZER_ACTIVE_12MM,
                        "Active Buzzer 12mm",
                        ComponentCategory.OTHER,
                        5 * STEP, 5 * STEP, 950,
                        true, false, 12.0, 0.2),
                "+", 0, 0, PinRole.POWER_POS,
                "-", 3 * STEP, 0, PinRole.POWER_NEG));

        // 25. 7-segment display: pins 1-5 along one edge, 6-10 back along the other
        List<TemplatePinEntity> displayPins = new ArrayList<>(10);
        for (int i = 0; i < 5; i++) {
            displayPins.add(pin(i + 1, String.valueOf(i + 1), i * STEP, 0, PinRole.SIGNAL));
        }
        for (int i = 0; i < 5; i++) {
            displayPins.add(pin(i + 6, String.valueOf(i + 6), (4 - i) * STEP, 6 * STEP,
                    PinRole.SIGNAL));
        }
        specs.add(new TemplateSpec(
                new ComponentTemplateEntity(
                        CODE_DISPLAY_7SEG_1DIGIT,
                        "7-Segment Display 1-Digit (10-pin)",
                        ComponentCategory.OTHER,
                        5 * STEP, 7 * STEP, 800,
                        true, false, 5.0, 0.2),
                displayPins));

        // 26. Relay SRD: coil 1-2 and common contact on one side, NO / NC on the other
        specs.add(new TemplateSpec(
                new ComponentTemplateEntity(
                        CODE_RELAY_SRD_5PIN,
                        "Relay 5V/12V SRD (5-pin)",
                        ComponentCategory.OTHER,
                        6 * STEP, 7 * STEP, 1550,
                        false, false, 250.0, 0.45),
                Arrays.asList(
                        pin(1, "COIL1", 0, 0, PinRole.PASSIVE),
                        pin(2, "COIL2", 0, 5 * STEP, PinRole.PASSIVE),
                        pin(3, "COM", 0, 2 * STEP, PinRole.SIGNAL),
                        pin(4, "NO", 5 * STEP, 0, PinRole.SIGNAL),
                        pin(5, "NC", 5 * STEP, 5 * STEP, PinRole.SIGNAL))));

        // 27. Screw terminal block, 3 pins, 5.08mm pitch
        specs.add(new TemplateSpec(
                new ComponentTemplateEntity(
                        CODE_CONN_TERMINAL_3P_508,
                        "Screw Terminal 3-Pin (5.08mm)",
                        ComponentCategory.CONNECTOR,
                        6 * STEP, 3 * STEP, 1000,
                        false, false, 300.0, 0.0),
                Arrays.asList(
                        pin(1, "1", 0, 0, PinRole.SIGNAL),
                        pin(2, "2", 2 * STEP, 0, PinRole.SIGNAL),
                        pin(3, "3", 4 * STEP, 0, PinRole.SIGNAL))));

        // 28. DIP-28 narrow (300 mil), the ATmega328P package
        specs.add(dipIc(CODE_IC_DIP_28, "IC DIP-28 Narrow (ATmega328P)", 28, 480, 5.5));

        // 29. Crystal HC-49S, 200 mil pitch, non-polarized
        specs.add(twoPin(
                new ComponentTemplateEntity(
                        CODE_CRYSTAL_HC49S,
                        "Crystal Oscillator HC-49S (2-pin)",
                        ComponentCategory.OTHER,
                        4 * STEP, 2 * STEP, 380,
                        false, false, 12.0, 0.0),
                "1", 0, 0, PinRole.PASSIVE,
                "2", 2 * STEP, 0, PinRole.PASSIVE));

        return Collections.unmodifiableList(specs);
    }

    @NonNull
    private static TemplatePinEntity pin(
            int number, @NonNull String name, int dx, int dy, @NonNull PinRole role) {
        return new TemplatePinEntity(0L, number, name, dx, dy, role);
    }

    @NonNull
    private static TemplateSpec twoPin(
            @NonNull ComponentTemplateEntity template,
            @NonNull String pin1Name, int dx1, int dy1, @NonNull PinRole role1,
            @NonNull String pin2Name, int dx2, int dy2, @NonNull PinRole role2) {
        List<TemplatePinEntity> pins = new ArrayList<>(2);
        pins.add(new TemplatePinEntity(0L, 1, pin1Name, dx1, dy1, role1));
        pins.add(new TemplatePinEntity(0L, 2, pin2Name, dx2, dy2, role2));
        return new TemplateSpec(template, pins);
    }

    @NonNull
    private static TemplateSpec threePinInline(@NonNull ComponentTemplateEntity template) {
        List<TemplatePinEntity> pins = new ArrayList<>(3);
        pins.add(new TemplatePinEntity(0L, 1, "1", 0, 0, PinRole.SIGNAL));
        pins.add(new TemplatePinEntity(0L, 2, "2", STEP, 0, PinRole.SIGNAL));
        pins.add(new TemplatePinEntity(0L, 3, "3", 2 * STEP, 0, PinRole.SIGNAL));
        return new TemplateSpec(template, pins);
    }

    @NonNull
    private static TemplateSpec dipIc(
            @NonNull String code, @NonNull String name, int totalPins) {
        return dipIc(code, name, totalPins, 500, 16.0);
    }

    @NonNull
    private static TemplateSpec dipIc(@NonNull String code, @NonNull String name, int totalPins,
            int bodyHeightUnits, double maxVoltageV) {
        int pinsPerSide = totalPins / 2;
        int rowSpacing = 3 * STEP; // 300 mil = 762 units
        ComponentTemplateEntity template = new ComponentTemplateEntity(
                code,
                name,
                ComponentCategory.IC,
                rowSpacing,
                pinsPerSide * STEP,
                bodyHeightUnits,
                true,
                false,
                maxVoltageV,
                0.5);

        List<TemplatePinEntity> pins = new ArrayList<>(totalPins);
        // Left column: pin 1 (0, 0) downward to pinsPerSide
        for (int i = 0; i < pinsPerSide; i++) {
            int pinNum = i + 1;
            pins.add(new TemplatePinEntity(
                    0L, pinNum, String.valueOf(pinNum), 0, i * STEP, PinRole.SIGNAL));
        }
        // Right column: counter-clockwise upward from bottom-right to top-right
        for (int i = 0; i < pinsPerSide; i++) {
            int pinNum = pinsPerSide + i + 1;
            int rowIndex = (pinsPerSide - 1) - i;
            pins.add(new TemplatePinEntity(
                    0L, pinNum, String.valueOf(pinNum), rowSpacing, rowIndex * STEP, PinRole.SIGNAL));
        }
        return new TemplateSpec(template, pins);
    }

    @NonNull
    private static TemplateSpec pinHeader(
            @NonNull String code, @NonNull String name, int pinCount, int pitchUnits) {
        ComponentTemplateEntity template = new ComponentTemplateEntity(
                code,
                name,
                ComponentCategory.CONNECTOR,
                pinCount * pitchUnits,
                STEP,
                1100,
                false,
                false,
                250.0,
                0.0);

        List<TemplatePinEntity> pins = new ArrayList<>(pinCount);
        for (int i = 0; i < pinCount; i++) {
            int pinNum = i + 1;
            pins.add(new TemplatePinEntity(
                    0L, pinNum, String.valueOf(pinNum), i * pitchUnits, 0, PinRole.SIGNAL));
        }
        return new TemplateSpec(template, pins);
    }
}
