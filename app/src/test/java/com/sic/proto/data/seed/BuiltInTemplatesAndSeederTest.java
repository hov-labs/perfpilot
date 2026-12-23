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
        assertEquals(21, specs.size());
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
    public void databaseSeeder_addsOnlyTheFiveNewPartsToAnOldDatabase() {
        // A phone that already has the first 16 templates (and projects that point to their ids).
        InMemoryTemplateDao dao = new InMemoryTemplateDao();
        Map<String, Long> oldIds = new HashMap<>();
        for (BuiltInTemplates.TemplateSpec spec : BuiltInTemplates.createAll()) {
            if (NEW_CODES.contains(spec.template.code)) {
                continue;
            }
            long id = dao.insertTemplate(spec.template);
            oldIds.put(spec.template.code, id);
            for (TemplatePinEntity p : spec.pins) {
                dao.insertPin(new TemplatePinEntity(
                        id, p.pinNumber, p.pinName, p.dxUnits, p.dyUnits, p.role));
            }
        }
        assertEquals(16, dao.countTemplates());
        int oldPins = dao.totalPinCount();

        assertEquals(5, DatabaseSeeder.seedBuiltInTemplates(dao));

        assertEquals(21, dao.countTemplates());
        assertEquals("3 + 2 + 2 + 2 + 2 new pins", oldPins + 11, dao.totalPinCount());
        for (Map.Entry<String, Long> e : oldIds.entrySet()) {
            assertEquals("old ids stay", (long) e.getValue(),
                    dao.getTemplateByCode(e.getKey()).id);
        }
        for (String code : NEW_CODES) {
            assertNotNull(code, dao.getTemplateByCode(code));
        }
        assertEquals(0, DatabaseSeeder.seedBuiltInTemplates(dao));
        assertEquals(21, dao.countTemplates());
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
