package com.sic.proto.domain.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.SchematicImport;
import com.sic.proto.data.seed.BuiltInTemplates;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Reading and cleaning the schematic Gemini recognized, and the user's draft made from it. */
public class SchematicImportParserTest {

    /** NE555 blinker as a good answer: Cyrillic, escapes, pins by number and by name. */
    static final String NE555 = "{\n"
            + "\"circuitName\": \"Мигалка \\\"555\\\"\",\n"
            + "\"notes\": [\"Номинал C2 плохо виден\\n(100 нФ?)\", \"\", \"Путь C:\\\\tmp\"],\n"
            + "\"components\": [\n"
            + "{\"designator\":\"U1\",\"templateCode\":\"IC_DIP_8\",\"value\":\"NE555\","
            + "\"ratedVoltageV\":15,\"ratedPowerW\":null},\n"
            + "{\"designator\":\"R1\",\"templateCode\":\"res_axial_400mil\",\"value\":330,"
            + "\"ratedPowerW\":0.5,\"expectedCurrentMa\":12.5},\n"
            + "{\"designator\":\"C1\",\"templateCode\":\"CAP_ELEC_100MIL\",\"value\":\"10 мкФ\"},\n"
            + "{\"designator\":\"LED1\",\"templateCode\":\"LED_5MM_100MIL\",\"value\":\"\"}],\n"
            + "\"nets\": [\n"
            + "{\"name\":\"VCC\",\"type\":\"POWER\",\"pins\":[\"U1:8\",\"U1:4\",\"R1:1\"]},\n"
            + "{\"name\":\"GND\",\"type\":\"gnd\",\"pins\":[\"U1:1\",\"C1:-\",\"LED1:K\"]},\n"
            + "{\"name\":\"OUT\",\"type\":\"SIGNAL\",\"pins\":[\"U1:3\",\"LED1:A\"]}]}";

    private static ImportedSchematic parse(String components, String nets) throws Exception {
        return SchematicImportParser.parse(
                "{\"components\":[" + components + "],\"nets\":[" + nets + "]}");
    }

    private static String part(String designator, String template) {
        return "{\"designator\":\"" + designator + "\",\"templateCode\":\"" + template + "\"}";
    }

    private static String net(String name, String... pins) {
        StringBuilder sb = new StringBuilder("{\"name\":\"" + name + "\",\"pins\":[");
        for (int i = 0; i < pins.length; i++) {
            sb.append(i > 0 ? "," : "").append('"').append(pins[i]).append('"');
        }
        return sb.append("]}").toString();
    }

    private static List<String> note(ImportedSchematic s, ImportNote.Code code) {
        for (ImportNote n : s.notes) {
            if (n.code == code) {
                return n.params;
            }
        }
        return null;
    }

    private static List<String> pins(ImportedSchematic s, int net) {
        return new SchematicImportDraft(s).pinLabels(new SchematicImportDraft(s).nets.get(net));
    }

    @Test
    public void readsAValidAnswer() throws Exception {
        ImportedSchematic s = SchematicImportParser.parse("```json\n" + NE555 + "\n```");

        assertEquals("Мигалка \"555\"", s.circuitName);
        assertEquals(4, s.parts.size());
        ImportedSchematic.Part u1 = s.parts.get(0);
        assertEquals("IC_DIP_8", u1.templateCode);
        assertEquals("NE555", u1.value);
        assertEquals(15.0, u1.ratedVoltageV, 0.0);
        assertNull(u1.ratedPowerW);
        assertNull(u1.expectedCurrentMa);
        assertFalse(u1.templateGuessed);
        ImportedSchematic.Part r1 = s.parts.get(1);
        assertEquals(BuiltInTemplates.CODE_RES_AXIAL_400MIL, r1.templateCode);
        assertEquals("330", r1.value);
        assertEquals(0.5, r1.ratedPowerW, 0.0);
        assertEquals(12.5, r1.expectedCurrentMa, 0.0);
        assertEquals("10 мкФ", s.parts.get(2).value);

        assertEquals(3, s.nets.size());
        assertEquals(NetType.POWER, s.nets.get(0).type);
        assertEquals(NetType.GND, s.nets.get(1).type);
        assertEquals(Arrays.asList("U1:8", "U1:4", "R1:1"), pins(s, 0));
        assertEquals("names -, K and A become numbers",
                Arrays.asList("U1:1", "C1:2", "LED1:2"), pins(s, 1));
        assertEquals(Arrays.asList("U1:3", "LED1:1"), pins(s, 2));

        assertEquals("only the model's own remarks", 2, s.notes.size());
        assertEquals(ImportNote.Code.AI_TEXT, s.notes.get(0).code);
        assertEquals("Номинал C2 плохо виден (100 нФ?)", s.notes.get(0).params.get(0));
        assertEquals("Путь C:\\tmp", s.notes.get(1).params.get(0));
    }

    @Test
    public void dropsPinsThatDoNotExist() throws Exception {
        ImportedSchematic s = parse(part("R1", "RES_AXIAL_400MIL") + "," + part("U1", "IC_DIP_8"),
                net("A", "R1:0", "R1:-1", "R1:3", "R1:1", "U1:9", "U1:8", "R9:1", "R1", ":1",
                        "R1:", "", "U1:x", "U1:99999999999")
                        + "," + net("B", "R7:1", "U1:12"));

        assertEquals(1, s.nets.size());
        assertEquals(Arrays.asList("R1:1", "U1:8"), pins(s, 0));
        List<String> dropped = note(s, ImportNote.Code.UNKNOWN_PINS);
        assertNotNull(dropped);
        assertTrue(dropped.containsAll(Arrays.asList(
                "R1:0", "R1:-1", "R1:3", "U1:9", "R9:1", "R7:1", "U1:12", "U1:x")));
        assertEquals(Collections.singletonList("B"), note(s, ImportNote.Code.EMPTY_NETS));
    }

    @Test
    public void keepsTheFirstOfRepeatedDesignators() throws Exception {
        ImportedSchematic s = parse(part("R1", "RES_AXIAL_400MIL") + ","
                + part(" r1 ", "IC_DIP_8") + "," + part("", "IC_DIP_8") + ",42,null", "");

        assertEquals(1, s.parts.size());
        assertEquals("RES_AXIAL_400MIL", s.parts.get(0).templateCode);
        assertEquals(Collections.singletonList("r1"),
                note(s, ImportNote.Code.DUPLICATE_DESIGNATOR));
    }

    @Test
    public void keepsAPinInOneNetAndJoinsNetsWithTheSameName() throws Exception {
        ImportedSchematic s = parse(part("U1", "IC_DIP_8"),
                net("GND", "U1:1", "U1:1") + "," + net("OUT", "U1:1", "U1:3") + ","
                        + net("gnd", "U1:2") + "," + net("", "U1:5") + "," + net("NET1", "U1:6"));

        assertEquals(3, s.nets.size());
        assertEquals("GND", s.nets.get(0).name);
        assertEquals("type guessed from the name", NetType.GND, s.nets.get(0).type);
        assertEquals(Arrays.asList("U1:1", "U1:2"), pins(s, 0));
        assertEquals(Collections.singletonList("U1:3"), pins(s, 1));
        assertEquals("NET1", s.nets.get(2).name);
        assertEquals(Collections.singletonList("U1:1"),
                note(s, ImportNote.Code.PIN_IN_SEVERAL_NETS));
    }

    @Test
    public void replacesInventedTemplatesByTheClosestOnes() throws Exception {
        String[][] cases = {
                {"R1", "RESISTOR_0805", BuiltInTemplates.CODE_RES_AXIAL_400MIL},
                {"C1", "CAPACITOR_FILM", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL},
                {"C2", "CAP_POLARIZED", BuiltInTemplates.CODE_CAP_ELEC_100MIL},
                {"D1", "1N4148", BuiltInTemplates.CODE_DIODE_DO41_400MIL},
                {"D2", "LED_3MM", BuiltInTemplates.CODE_LED_5MM_100MIL},
                {"VT1", "", BuiltInTemplates.CODE_TRANSISTOR_TO92},
                {"Q2", "NPN_SOT23", BuiltInTemplates.CODE_TRANSISTOR_TO92},
                {"U1", "LM7805", BuiltInTemplates.CODE_REGULATOR_TO220},
                {"U2", "SOIC_14", BuiltInTemplates.CODE_IC_DIP_14},
                {"DD3", "??", BuiltInTemplates.CODE_IC_DIP_16},
                {"J1", "HEADER_1X03", BuiltInTemplates.CODE_CONN_PLS_3},
                {"X1", "TERMINAL_BLOCK", BuiltInTemplates.CODE_CONN_TERMINAL_2P_508},
                {"RV1", "POTENTIOMETER", BuiltInTemplates.CODE_POT_TRIMPOT_RM065},
                {"RV2", "??", BuiltInTemplates.CODE_POT_TRIMPOT_RM065},
                {"R7", "TRIMMER_3PIN", BuiltInTemplates.CODE_POT_TRIMPOT_RM065},
                {"R8", "PHOTORESISTOR", BuiltInTemplates.CODE_LDR_5MM_100MIL},
                {"LDR1", "", BuiltInTemplates.CODE_LDR_5MM_100MIL},
                {"D3", "ZENER_DIODE", BuiltInTemplates.CODE_DIODE_ZENER_DO41},
                {"D4", "BZX55C5V1", BuiltInTemplates.CODE_DIODE_ZENER_DO41},
                {"ZD1", "", BuiltInTemplates.CODE_DIODE_ZENER_DO41},
                {"D5", "IR_LED", BuiltInTemplates.CODE_LED_IR_TX_5MM},
                {"D6", "LED_INFRARED", BuiltInTemplates.CODE_LED_IR_TX_5MM},
                {"D7", "PHOTODIODE", BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM},
                {"D8", "IR_RX", BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM},
                {"D9", "SCHOTTKY_DIODE", BuiltInTemplates.CODE_DIODE_DO41_400MIL},
                {"D10", "FIRE_LED", BuiltInTemplates.CODE_LED_5MM_100MIL},
                {"Q3", "PHOTOTRANSISTOR", BuiltInTemplates.CODE_TRANSISTOR_TO92},
        };
        StringBuilder components = new StringBuilder();
        for (String[] c : cases) {
            components.append(components.length() > 0 ? "," : "").append(part(c[0], c[1]));
        }
        ImportedSchematic s = parse(components.toString(),
                net("N", "DD3:15", "RV1:3") + "," + net("M", "RV1:2"));

        for (int i = 0; i < cases.length; i++) {
            assertEquals(cases[i][0], cases[i][2], s.parts.get(i).templateCode);
            assertTrue(s.parts.get(i).templateGuessed);
        }
        List<String> replaced = note(s, ImportNote.Code.TEMPLATE_REPLACED);
        assertEquals(cases.length, replaced.size());
        assertEquals("R1 (RESISTOR_0805 → RES_AXIAL_400MIL)", replaced.get(0));
        assertEquals("pins fit the chosen packages",
                Arrays.asList("DD3:15", "RV1:3"), pins(s, 0));
    }

    @Test
    public void recognizesSynonymsOfPopularParts() {
        Object[][] cases = {
                // raw code, designator, highest used pin, expected
                {"BUTTON", "X1", 2, BuiltInTemplates.CODE_SWITCH_TACTILE_6MM},
                {"PUSH_BUTTON", "S1", 4, BuiltInTemplates.CODE_SWITCH_TACTILE_6MM},
                {"SW", "X1", 2, BuiltInTemplates.CODE_SWITCH_TACTILE_6MM},
                {"", "SW1", 2, BuiltInTemplates.CODE_SWITCH_TACTILE_6MM},
                {"", "SW1", 3, BuiltInTemplates.CODE_SWITCH_SLIDE_SPDT},
                {"SLIDE_SWITCH", "SW2", 2, BuiltInTemplates.CODE_SWITCH_SLIDE_SPDT},
                {"SW_SPDT", "SW2", 3, BuiltInTemplates.CODE_SWITCH_SLIDE_SPDT},
                {"BUZZER", "X1", 2, BuiltInTemplates.CODE_BUZZER_ACTIVE_12MM},
                {"??", "BZ1", 2, BuiltInTemplates.CODE_BUZZER_ACTIVE_12MM},
                {"7SEG", "X1", 10, BuiltInTemplates.CODE_DISPLAY_7SEG_1DIGIT},
                {"LED_DISPLAY_7-SEGMENT", "X1", 8, BuiltInTemplates.CODE_DISPLAY_7SEG_1DIGIT},
                {"DISPLAY", "DS1", 10, BuiltInTemplates.CODE_DISPLAY_7SEG_1DIGIT},
                {"OLED_DISPLAY_I2C", "DS1", 4, BuiltInTemplates.CODE_CONN_PLS_4},
                {"RELAY", "X1", 5, BuiltInTemplates.CODE_RELAY_SRD_5PIN},
                {"RELAY_SPDT", "K1", 5, BuiltInTemplates.CODE_RELAY_SRD_5PIN},
                {"SRD-05VDC", "X1", 5, BuiltInTemplates.CODE_RELAY_SRD_5PIN},
                {"", "K1", 5, BuiltInTemplates.CODE_RELAY_SRD_5PIN},
                {"CRYSTAL", "X1", 2, BuiltInTemplates.CODE_CRYSTAL_HC49S},
                {"XTAL_16MHZ", "X1", 2, BuiltInTemplates.CODE_CRYSTAL_HC49S},
                {"", "Y1", 2, BuiltInTemplates.CODE_CRYSTAL_HC49S},
                {"ATMEGA328", "U1", 0, BuiltInTemplates.CODE_IC_DIP_28},
                {"ATMEGA328P-PU", "U1", 28, BuiltInTemplates.CODE_IC_DIP_28},
                {"DIP28", "U1", 5, BuiltInTemplates.CODE_IC_DIP_28},
                {"", "U1", 20, BuiltInTemplates.CODE_IC_DIP_28},
                {"TERMINAL_3P", "J1", 2, BuiltInTemplates.CODE_CONN_TERMINAL_3P_508},
                {"SCREW_TERMINAL", "J1", 3, BuiltInTemplates.CODE_CONN_TERMINAL_3P_508},
                // Words that only look like a switch or a new part.
                {"SWITCHING_DIODE", "D1", 2, BuiltInTemplates.CODE_DIODE_DO41_400MIL},
                {"TRANSISTOR_SWITCH", "Q1", 3, BuiltInTemplates.CODE_TRANSISTOR_TO92},
                {"SWITCHING_REGULATOR", "U1", 3, BuiltInTemplates.CODE_REGULATOR_TO220},
                {"DIP_SWITCH_4", "X1", 8, BuiltInTemplates.CODE_IC_DIP_8},
        };
        for (Object[] c : cases) {
            assertEquals(c[0] + " " + c[1], c[3],
                    ImportTemplates.nearest((String) c[0], (String) c[1], (Integer) c[2]).code);
        }
    }

    @Test
    public void twoPinButtonIsWiredAcrossItsContacts() throws Exception {
        // Pins 1 and 2 of the real button are joined inside: 1-2 would be always pressed.
        ImportedSchematic s = parse(part("SW1", "BUTTON") + "," + part("SW2", "SWITCH_TACTILE_6MM")
                + "," + part("K1", "RELAY"), net("A", "SW1:1", "SW2:1", "K1:COM") + ","
                + net("B", "SW1:2", "SW2:2", "K1:NO") + "," + net("C", "SW2:3", "K1:coil2"));
        assertEquals(Arrays.asList("SW1:1", "SW2:1", "K1:3"), pins(s, 0));
        assertEquals("SW2 already uses its other contact",
                Arrays.asList("SW1:3", "SW2:2", "K1:4"), pins(s, 1));
        assertEquals(Arrays.asList("SW2:3", "K1:2"), pins(s, 2));
    }

    @Test
    public void readsEveryBuiltInTemplateAndTheWiperByName() throws Exception {
        List<BuiltInTemplates.TemplateSpec> all = BuiltInTemplates.createAll();
        StringBuilder components = new StringBuilder();
        for (int i = 0; i < all.size(); i++) {
            components.append(i > 0 ? "," : "").append(part("X" + (i + 1), all.get(i).template.code));
        }
        ImportedSchematic s = parse(components + "," + part("RV1", "POT_TRIMPOT_RM065")
                + "," + part("ZD1", "DIODE_ZENER_DO41"), net("W", "RV1:wiper", "ZD1:K"));
        assertEquals(all.size() + 2, s.parts.size());
        for (int i = 0; i < all.size(); i++) {
            assertEquals(all.get(i).template.code, s.parts.get(i).templateCode);
            assertFalse(s.parts.get(i).templateGuessed);
        }
        assertEquals(Arrays.asList("RV1:2", "ZD1:2"), pins(s, 0));
        assertTrue(GeminiSchematicImporter.systemPrompt().contains(
                "- POT_TRIMPOT_RM065: Trimmer Potentiometer (RM065, 3-pin), 1, 2=Wiper, 3\n"));
    }

    @Test
    public void nearestTemplateIsAlwaysAValidOne() {
        Set<String> codes = new HashSet<>();
        for (BuiltInTemplates.TemplateSpec t : BuiltInTemplates.createAll()) {
            codes.add(t.template.code);
        }
        for (String raw : new String[] {null, "", " ", "DIP", "DIP-40", "?!", "ПАРА", "IC"}) {
            for (int maxPin : new int[] {0, 1, 2, 3, 4, 5, 9, 16, 40}) {
                ImportTemplates.Info t = ImportTemplates.nearest(raw, "Z1", maxPin);
                assertTrue(codes.contains(t.code));
                assertTrue(raw + " " + maxPin, t.pinCount() >= Math.min(maxPin, 28));
            }
        }
    }

    @Test
    public void joinsCyrillicAndLatinSpellingOfADesignator() throws Exception {
        ImportedSchematic s = parse(part("С1", "CAP_CERAMIC_200MIL"), net("N1", "C1:1", "С1:2"));

        assertEquals("Latin C", "C1", s.parts.get(0).designator);
        assertEquals(Arrays.asList("C1:1", "C1:2"), pins(s, 0));
    }

    @Test
    public void ignoresSenselessRatingsAndLimitsSize() throws Exception {
        StringBuilder many = new StringBuilder("{\"designator\":\"R0\",\"templateCode\":"
                + "\"RES_AXIAL_400MIL\",\"ratedVoltageV\":-5,\"ratedPowerW\":1e99,"
                + "\"expectedCurrentMa\":\"abc\"}");
        for (int i = 1; i < 300; i++) {
            many.append(',').append(part("R" + i, "RES_AXIAL_400MIL"));
        }
        ImportedSchematic s = parse(many.toString(), "");

        assertNull(s.parts.get(0).ratedVoltageV);
        assertNull(s.parts.get(0).ratedPowerW);
        assertNull(s.parts.get(0).expectedCurrentMa);
        assertEquals(SchematicImportParser.MAX_PARTS, s.parts.size());
        assertNotNull(note(s, ImportNote.Code.TOO_LARGE));
    }

    @Test
    public void rejectsAnswersWithoutAComponentList() {
        for (String bad : new String[] {"", "[]", "null", "{}", "{\"components\":{}}", "sorry",
                "{\"components\":["}) {
            assertThrows(bad, MiniJson.JsonException.class,
                    () -> SchematicImportParser.parse(bad));
        }
    }

    // ------------------------------------------------------------------ draft

    @Test
    public void draftFollowsTheUsersCorrections() throws Exception {
        SchematicImportDraft d = new SchematicImportDraft(SchematicImportParser.parse(NE555));
        SchematicImportDraft.Part u1 = d.parts.get(0);
        SchematicImportDraft.Part r1 = d.parts.get(1);
        SchematicImportDraft.Part led = d.parts.get(3);

        assertTrue(d.isDesignatorTaken("led1", r1));
        assertFalse(d.isDesignatorTaken("led1", led));
        assertThrows(IllegalArgumentException.class,
                () -> d.editPart(r1, "U1", "", "RES_AXIAL_400MIL"));
        assertThrows(IllegalArgumentException.class,
                () -> d.editPart(r1, "R1", "", "NOPE"));
        assertEquals("a rejected edit changes nothing", "R1", r1.designator());

        d.editPart(r1, " R7 ", "470", "RES_AXIAL_400MIL");
        d.editPart(u1, "U1", "555", "CONN_PLS_4");
        led.included = false;
        d.nets.get(1).included = false;

        assertEquals("renamed part keeps its net, U1:8 is gone with the smaller package",
                Arrays.asList("U1:4", "R7:1"), d.pinLabels(d.nets.get(0)));
        assertEquals("the part is off", Collections.singletonList("U1:3"),
                d.pinLabels(d.nets.get(2)));
        assertEquals(3, d.includedPartCount());
        assertEquals(2, d.includedNetCount());

        SchematicImport out = d.toImport();
        assertEquals(3, out.parts.size());
        assertEquals("470", out.parts.get(1).valueLabel);
        assertEquals("CONN_PLS_4", out.parts.get(0).templateCode);
        assertEquals(2, out.nets.size());
        assertEquals("VCC", out.nets.get(0).name);
        assertEquals("OUT", out.nets.get(1).name);
        assertEquals(1, out.nets.get(0).pins.get(1).partIndex);
    }

    @Test
    public void netsWithoutActivePinsAreNotImported() throws Exception {
        SchematicImportDraft d = new SchematicImportDraft(SchematicImportParser.parse(NE555));
        for (int i = 0; i < 3; i++) {
            d.parts.get(i).included = false;
        }
        assertFalse("U1 and R1 are off", d.willImport(d.nets.get(0)));
        SchematicImport out = d.toImport();
        assertEquals(1, out.parts.size());
        assertEquals(2, out.nets.size());
        assertEquals("indexes point into the exported list", 0,
                out.nets.get(0).pins.get(0).partIndex);
    }
}
