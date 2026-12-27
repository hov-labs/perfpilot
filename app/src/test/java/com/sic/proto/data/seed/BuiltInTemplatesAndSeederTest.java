package com.sic.proto.data.seed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.dao.ComponentTemplateDao;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.TemplateWithPins;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * JVM unit tests verifying {@link BuiltInTemplates} geometry/metadata invariants,
 * idempotent {@link DatabaseSeeder} behavior, and null-safe relation getters.
 */
public class BuiltInTemplatesAndSeederTest {

    /** Parts added in TASK-014. */
    private static final Set<String> NEW_CODES = new HashSet<>(Arrays.asList(
            BuiltInTemplates.CODE_POT_TRIMPOT_RM065, BuiltInTemplates.CODE_LDR_5MM_100MIL,
            BuiltInTemplates.CODE_DIODE_ZENER_DO41, BuiltInTemplates.CODE_LED_IR_TX_5MM,
            BuiltInTemplates.CODE_PHOTODIODE_IR_RX_5MM));

    /** Parts added in TASK-015. */
    private static final Set<String> PACK_2 = new HashSet<>(Arrays.asList(
            BuiltInTemplates.CODE_SWITCH_TACTILE_6MM, BuiltInTemplates.CODE_SWITCH_SLIDE_SPDT,
            BuiltInTemplates.CODE_BUZZER_ACTIVE_12MM, BuiltInTemplates.CODE_DISPLAY_7SEG_1DIGIT,
            BuiltInTemplates.CODE_RELAY_SRD_5PIN, BuiltInTemplates.CODE_CONN_TERMINAL_3P_508,
            BuiltInTemplates.CODE_IC_DIP_28, BuiltInTemplates.CODE_CRYSTAL_HC49S));

    @Test
    public void builtInTemplates_haveUniqueCodesAndGridAlignedPins() {
        List<BuiltInTemplates.TemplateSpec> specs = BuiltInTemplates.createAll();
        assertFalse("Built-in template list must not be empty", specs.isEmpty());

        Set<String> seenCodes = new HashSet<>();
        for (BuiltInTemplates.TemplateSpec spec : specs) {
            ComponentTemplateEntity tmpl = spec.template;
            assertNotNull(tmpl.code);
            assertFalse(tmpl.code.trim().isEmpty());
            assertTrue("Duplicate template code: " + tmpl.code, seenCodes.add(tmpl.code));
            assertFalse("Template isCustom must be false for built-ins", tmpl.isCustom);
            assertTrue("Width must be positive for " + tmpl.code, tmpl.widthUnits > 0);
            assertTrue("Height must be positive for " + tmpl.code, tmpl.heightUnits > 0);
            assertTrue("Body height must be positive for " + tmpl.code, tmpl.bodyHeightUnits > 0);
            assertFalse("Pins must not be empty for " + tmpl.code, spec.pins.isEmpty());

            Set<Integer> pinNumbers = new HashSet<>();
            boolean foundPin1AtOrigin = false;
            for (TemplatePinEntity pin : spec.pins) {
                assertTrue("Duplicate pin number in " + tmpl.code, pinNumbers.add(pin.pinNumber));
                assertEquals("dx must be multiple of 254 for " + tmpl.code + " pin " + pin.pinNumber,
                        0, pin.dxUnits % BoardGeometry.DEFAULT_GRID_STEP_UNITS);
                assertEquals("dy must be multiple of 254 for " + tmpl.code + " pin " + pin.pinNumber,
                        0, pin.dyUnits % BoardGeometry.DEFAULT_GRID_STEP_UNITS);
                if (pin.pinNumber == 1) {
                    assertEquals("Pin 1 dx must be 0 for " + tmpl.code, 0, pin.dxUnits);
                    assertEquals("Pin 1 dy must be 0 for " + tmpl.code, 0, pin.dyUnits);
                    foundPin1AtOrigin = true;
                }
            }
            assertTrue("Template must define pin 1 at (0, 0): " + tmpl.code, foundPin1AtOrigin);
        }

        // Verify required codes exist
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_RES_AXIAL_400MIL));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_CAP_CERAMIC_200MIL));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_CAP_ELEC_100MIL));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_CAP_ELEC_200MIL));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_DIODE_DO41_400MIL));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_LED_5MM_100MIL));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_TRANSISTOR_TO92));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_REGULATOR_TO220));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_IC_DIP_8));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_IC_DIP_14));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_IC_DIP_16));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_CONN_PLS_2));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_CONN_PLS_3));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_CONN_PLS_4));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_CONN_TERMINAL_2P_254));
        assertTrue(seenCodes.contains(BuiltInTemplates.CODE_CONN_TERMINAL_2P_508));
        assertTrue(seenCodes.containsAll(NEW_CODES));
        assertTrue(seenCodes.containsAll(PACK_2));
        assertEquals(29, specs.size());
    }

    @Test
    public void labCircuitParts_matchTheirSpecification() {
        // code, category, polarized, width, height, body height, max V, max W
        Object[][] expected = {
                {"POT_TRIMPOT_RM065", ComponentCategory.RESISTOR, false, 762, 762, 650, 50.0, 0.1},
                {"LDR_5MM_100MIL", ComponentCategory.RESISTOR, false, 508, 508, 450, 150.0, 0.1},
                {"DIODE_ZENER_DO41", ComponentCategory.DIODE, true, 1016, 254, 280, 50.0, 1.0},
                {"LED_IR_TX_5MM", ComponentCategory.DIODE, true, 508, 508, 860, 5.0, 0.1},
                {"PHOTODIODE_IR_RX_5MM", ComponentCategory.DIODE, true, 508, 508, 860, 30.0, 0.1},
        };
        // number, name, dx, dy, role
        Object[][][] pins = {
                {{1, "1", 0, 0, PinRole.PASSIVE}, {2, "Wiper", 254, 508, PinRole.SIGNAL},
                        {3, "3", 508, 0, PinRole.PASSIVE}},
                {{1, "1", 0, 0, PinRole.PASSIVE}, {2, "2", 254, 0, PinRole.PASSIVE}},
                {{1, "A", 0, 0, PinRole.ANODE}, {2, "K", 1016, 0, PinRole.CATHODE}},
                {{1, "A", 0, 0, PinRole.ANODE}, {2, "K", 254, 0, PinRole.CATHODE}},
                {{1, "A", 0, 0, PinRole.ANODE}, {2, "K", 254, 0, PinRole.CATHODE}},
        };
        assertSpecs(expected, pins);
    }

    @Test
    public void popularParts_matchTheirSpecification() {
        ComponentCategory other = ComponentCategory.OTHER;
        Object[][] expected = {
                {"SWITCH_TACTILE_6MM", other, false, 762, 508, 500, 12.0, 0.0},
                {"SWITCH_SLIDE_SPDT", other, false, 762, 508, 750, 50.0, 0.0},
                {"BUZZER_ACTIVE_12MM", other, true, 1270, 1270, 950, 12.0, 0.2},
                {"DISPLAY_7SEG_1DIGIT", other, true, 1270, 1778, 800, 5.0, 0.2},
                {"RELAY_SRD_5PIN", other, false, 1524, 1778, 1550, 250.0, 0.45},
                {"CONN_TERMINAL_3P_508", ComponentCategory.CONNECTOR, false, 1524, 762, 1000,
                        300.0, 0.0},
                {"IC_DIP_28", ComponentCategory.IC, true, 762, 3556, 480, 5.5, 0.5},
                {"CRYSTAL_HC49S", other, false, 1016, 508, 380, 12.0, 0.0},
        };
        PinRole pas = PinRole.PASSIVE;
        PinRole sig = PinRole.SIGNAL;
        Object[][] dip28 = new Object[28][];
        for (int i = 0; i < 14; i++) {
            dip28[i] = new Object[] {i + 1, String.valueOf(i + 1), 0, i * 254, sig};
            dip28[27 - i] = new Object[] {28 - i, String.valueOf(28 - i), 762, i * 254, sig};
        }
        Object[][][] pins = {
                {{1, "1", 0, 0, pas}, {2, "2", 762, 0, pas}, {3, "3", 0, 508, pas},
                        {4, "4", 762, 508, pas}},
                {{1, "1", 0, 0, pas}, {2, "COM", 254, 0, sig}, {3, "3", 508, 0, pas}},
                {{1, "+", 0, 0, PinRole.POWER_POS}, {2, "-", 762, 0, PinRole.POWER_NEG}},
                {{1, "1", 0, 0, sig}, {2, "2", 254, 0, sig}, {3, "3", 508, 0, sig},
                        {4, "4", 762, 0, sig}, {5, "5", 1016, 0, sig}, {6, "6", 1016, 1524, sig},
                        {7, "7", 762, 1524, sig}, {8, "8", 508, 1524, sig},
                        {9, "9", 254, 1524, sig}, {10, "10", 0, 1524, sig}},
                {{1, "COIL1", 0, 0, pas}, {2, "COIL2", 0, 1270, pas}, {3, "COM", 0, 508, sig},
                        {4, "NO", 1270, 0, sig}, {5, "NC", 1270, 1270, sig}},
                {{1, "1", 0, 0, sig}, {2, "2", 508, 0, sig}, {3, "3", 1016, 0, sig}},
                dip28,
                {{1, "1", 0, 0, pas}, {2, "2", 508, 0, pas}},
        };
        assertSpecs(expected, pins);
    }

    private static void assertSpecs(Object[][] expected, Object[][][] pins) {
        Map<String, BuiltInTemplates.TemplateSpec> byCode = new HashMap<>();
        for (BuiltInTemplates.TemplateSpec spec : BuiltInTemplates.createAll()) {
            byCode.put(spec.template.code, spec);
        }
        for (int i = 0; i < expected.length; i++) {
            BuiltInTemplates.TemplateSpec spec = byCode.get((String) expected[i][0]);
            assertNotNull((String) expected[i][0], spec);
            ComponentTemplateEntity t = spec.template;
            assertEquals(Arrays.asList(expected[i]), Arrays.<Object>asList(t.code, t.category,
                    t.isPolarized, t.widthUnits, t.heightUnits, t.bodyHeightUnits,
                    t.defaultVoltageMaxV, t.defaultPowerMaxW));
            assertEquals(t.code, pins[i].length, spec.pins.size());
            for (int k = 0; k < pins[i].length; k++) {
                TemplatePinEntity p = spec.pins.get(k);
                assertEquals(t.code, Arrays.asList(pins[i][k]), Arrays.<Object>asList(
                        p.pinNumber, p.pinName, p.dxUnits, p.dyUnits, p.role));
            }
        }
    }

    @Test
    public void databaseSeeder_addsOnlyTheMissingPartsToAnOldDatabase() {
        // Phones that already have 21 or 16 templates (and projects that point to their ids).
        assertSeedsMissing(PACK_2, 21, 8, 4 + 3 + 2 + 10 + 5 + 3 + 28 + 2);
        Set<String> both = new HashSet<>(NEW_CODES);
        both.addAll(PACK_2);
        assertSeedsMissing(both, 16, 13, 11 + 57);
    }

    private static void assertSeedsMissing(Set<String> missing, int oldCount, int added,
            int addedPins) {
        InMemoryTemplateDao dao = new InMemoryTemplateDao();
        Map<String, Long> oldIds = new HashMap<>();
        for (BuiltInTemplates.TemplateSpec spec : BuiltInTemplates.createAll()) {
            if (missing.contains(spec.template.code)) {
                continue;
            }
            long id = dao.insertTemplate(spec.template);
            oldIds.put(spec.template.code, id);
            for (TemplatePinEntity p : spec.pins) {
                dao.insertPin(new TemplatePinEntity(
                        id, p.pinNumber, p.pinName, p.dxUnits, p.dyUnits, p.role));
            }
        }
        assertEquals(oldCount, dao.countTemplates());
        int oldPins = dao.totalPinCount();

        assertEquals(added, DatabaseSeeder.seedBuiltInTemplates(dao));

        assertEquals(29, dao.countTemplates());
        assertEquals("new pins", oldPins + addedPins, dao.totalPinCount());
        for (Map.Entry<String, Long> e : oldIds.entrySet()) {
            assertEquals("old ids stay", (long) e.getValue(),
                    dao.getTemplateByCode(e.getKey()).id);
        }
        for (String code : missing) {
            assertNotNull(code, dao.getTemplateByCode(code));
        }
        assertEquals(0, DatabaseSeeder.seedBuiltInTemplates(dao));
        assertEquals(29, dao.countTemplates());
    }

    @Test
    public void dipTemplates_followStandard300MilBy100MilFootprint() {
        Map<String, BuiltInTemplates.TemplateSpec> byCode = new HashMap<>();
        for (BuiltInTemplates.TemplateSpec spec : BuiltInTemplates.createAll()) {
            byCode.put(spec.template.code, spec);
        }

        BuiltInTemplates.TemplateSpec dip8 = byCode.get(BuiltInTemplates.CODE_IC_DIP_8);
        assertNotNull(dip8);
        assertEquals(8, dip8.pins.size());
        assertEquals(762, dip8.template.widthUnits);
        // Pin 1 at (0, 0), Pin 4 at (0, 762), Pin 5 at (762, 762), Pin 8 at (762, 0)
        assertEquals(0, dip8.pins.get(0).dxUnits);
        assertEquals(0, dip8.pins.get(0).dyUnits);
        assertEquals(0, dip8.pins.get(3).dxUnits);
        assertEquals(762, dip8.pins.get(3).dyUnits);
        assertEquals(762, dip8.pins.get(4).dxUnits);
        assertEquals(762, dip8.pins.get(4).dyUnits);
        assertEquals(762, dip8.pins.get(7).dxUnits);
        assertEquals(0, dip8.pins.get(7).dyUnits);

        assertEquals(14, byCode.get(BuiltInTemplates.CODE_IC_DIP_14).pins.size());
        assertEquals(16, byCode.get(BuiltInTemplates.CODE_IC_DIP_16).pins.size());
    }

    @Test
    public void databaseSeeder_isIdempotentAcrossRepeatedCalls() {
        InMemoryTemplateDao fakeDao = new InMemoryTemplateDao();
        int expectedTemplates = BuiltInTemplates.createAll().size();

        int firstRun = DatabaseSeeder.seedBuiltInTemplates(fakeDao);
        assertEquals(expectedTemplates, firstRun);
        assertEquals(expectedTemplates, fakeDao.countTemplates());
        int pinCountAfterFirstRun = fakeDao.totalPinCount();
        assertTrue(pinCountAfterFirstRun > expectedTemplates);

        int secondRun = DatabaseSeeder.seedBuiltInTemplates(fakeDao);
        assertEquals(0, secondRun);
        assertEquals(expectedTemplates, fakeDao.countTemplates());
        assertEquals(pinCountAfterFirstRun, fakeDao.totalPinCount());
    }

    @Test
    public void relationPojos_neverReturnNullLists() {
        ProjectWithDetails projectDetails = new ProjectWithDetails();
        assertNotNull(projectDetails.getComponents());
        assertNotNull(projectDetails.getNets());
        assertNotNull(projectDetails.getRouteSegments());

        ComponentWithPins componentWithPins = new ComponentWithPins();
        assertNotNull(componentWithPins.getPins());

        NetWithPins netWithPins = new NetWithPins();
        assertNotNull(netWithPins.getPins());

        TemplateWithPins templateWithPins = new TemplateWithPins();
        assertNotNull(templateWithPins.getPins());
    }

    /**
     * Minimal in-memory DAO fake to test {@link DatabaseSeeder} directly on the JVM.
     */
    private static final class InMemoryTemplateDao implements ComponentTemplateDao {
        private long nextTemplateId = 1L;
        private long nextPinId = 1L;
        private final Map<Long, ComponentTemplateEntity> byId = new HashMap<>();
        private final Map<String, ComponentTemplateEntity> byCode = new HashMap<>();
        private final List<TemplatePinEntity> pins = new ArrayList<>();

        int totalPinCount() {
            return pins.size();
        }

        @Override
        public long insertTemplate(ComponentTemplateEntity template) {
            if (byCode.containsKey(template.code)) {
                return -1L;
            }
            template.id = nextTemplateId++;
            byId.put(template.id, template);
            byCode.put(template.code, template);
            return template.id;
        }

        @Override
        public int updateTemplate(ComponentTemplateEntity template) {
            return 0;
        }

        @Override
        public int deleteTemplate(ComponentTemplateEntity template) {
            return 0;
        }

        @Override
        public long insertPin(TemplatePinEntity pin) {
            pin.id = nextPinId++;
            pins.add(pin);
            return pin.id;
        }

        @Override
        public List<Long> insertPins(List<TemplatePinEntity> newPins) {
            List<Long> ids = new ArrayList<>(newPins.size());
            for (TemplatePinEntity pin : newPins) {
                ids.add(insertPin(pin));
            }
            return ids;
        }

        @Override
        public int deletePinsByTemplateId(long templateId) {
            return 0;
        }

        @Override
        public ComponentTemplateEntity getTemplateById(long templateId) {
            return byId.get(templateId);
        }

        @Override
        public ComponentTemplateEntity getTemplateByCode(String code) {
            return byCode.get(code);
        }

        @Override
        public List<ComponentTemplateEntity> getAllTemplates() {
            return new ArrayList<>(byId.values());
        }

        @Override
        public List<ComponentTemplateEntity> getTemplatesByCategory(ComponentCategory category) {
            return new ArrayList<>();
        }

        @Override
        public int countTemplates() {
            return byId.size();
        }

        @Override
        public TemplateWithPins getTemplateWithPinsById(long templateId) {
            return null;
        }

        @Override
        public TemplateWithPins getTemplateWithPinsByCode(String code) {
            return null;
        }

        @Override
        public List<TemplateWithPins> getAllTemplatesWithPins() {
            return new ArrayList<>();
        }

        @Override
        public List<TemplateWithPins> getTemplatesWithPinsByCategory(ComponentCategory category) {
            return new ArrayList<>();
        }
    }
}
