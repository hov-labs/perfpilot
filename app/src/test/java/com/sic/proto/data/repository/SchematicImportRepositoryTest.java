package com.sic.proto.data.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.dao.ComponentInstanceDao;
import com.sic.proto.data.dao.ComponentTemplateDao;
import com.sic.proto.data.dao.NetDao;
import com.sic.proto.data.dao.ProjectDao;
import com.sic.proto.data.dao.RouteSegmentDao;
import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.SchematicImport;
import com.sic.proto.data.model.TemplateWithPins;

import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;

/**
 * Saving a confirmed schematic: names that are taken in the project, repeated import, pins and
 * default ratings. DAOs are small in-memory lists that enforce the same unique names as Room.
 */
public class SchematicImportRepositoryTest {

    private static final long PROJECT = 7L;

    private final List<ComponentTemplateEntity> templates = new ArrayList<>();
    private final List<TemplatePinEntity> templatePins = new ArrayList<>();
    private final List<ComponentInstanceEntity> parts = new ArrayList<>();
    private final List<PinInstanceEntity> pins = new ArrayList<>();
    private final List<NetEntity> nets = new ArrayList<>();
    private ProtoRepository repository;

    /** DAO proxy: only the methods the import uses are answered, any other call fails. */
    private static <T> T dao(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    @Before
    public void setUp() {
        ProjectEntity project = new ProjectEntity(
                "P", BoardType.BROWN_PERFBOARD, 7000, 9000, 254, 1, 1);
        project.id = PROJECT;
        ProjectDao projectDao = dao(ProjectDao.class, (p, m, a) -> {
            switch (m.getName()) {
                case "getProjectById":
                    return (Long) a[0] == PROJECT ? project : null;
                case "touchUpdatedAt":
                    return 1;
                default:
                    throw new AssertionError(m);
            }
        });
        ComponentTemplateDao templateDao = dao(ComponentTemplateDao.class, (p, m, a) -> {
            switch (m.getName()) {
                case "getTemplateByCode":
                    for (ComponentTemplateEntity t : templates) {
                        if (t.code.equals(a[0])) {
                            return t;
                        }
                    }
                    return null;
                case "insertTemplate":
                    ComponentTemplateEntity added = (ComponentTemplateEntity) a[0];
                    added.id = templates.size() + 1;
                    templates.add(added);
                    return added.id;
                case "insertPins":
                    for (Object pin : (List<?>) a[0]) {
                        templatePins.add((TemplatePinEntity) pin);
                    }
                    return Collections.emptyList();
                case "getTemplateWithPinsById":
                    TemplateWithPins t = new TemplateWithPins();
                    t.template = templates.get((int) (long) (Long) a[0] - 1);
                    t.pins = new ArrayList<>();
                    for (TemplatePinEntity pin : templatePins) {
                        if (pin.templateId == t.template.id) {
                            t.pins.add(pin);
                        }
                    }
                    return t;
                default:
                    throw new AssertionError(m);
            }
        });
        ComponentInstanceDao componentDao = dao(ComponentInstanceDao.class, (p, m, a) -> {
            switch (m.getName()) {
                case "getComponentsByProjectId":
                    return new ArrayList<>(parts);
                case "insertComponent":
                    ComponentInstanceEntity added = (ComponentInstanceEntity) a[0];
                    added.id = parts.size() + 1;
                    parts.add(added);
                    return added.id;
                case "getComponentById":
                    return parts.get((int) (long) (Long) a[0] - 1);
                case "updateComponent":
                    return 1;
                case "insertPins":
                    for (Object o : (List<?>) a[0]) {
                        PinInstanceEntity pin = (PinInstanceEntity) o;
                        pin.id = pins.size() + 1;
                        pins.add(pin);
                    }
                    return Collections.emptyList();
                case "getPinsByComponentId":
                    List<PinInstanceEntity> out = new ArrayList<>();
                    for (PinInstanceEntity pin : pins) {
                        if (pin.componentInstanceId == (Long) a[0]) {
                            out.add(pin);
                        }
                    }
                    return out;
                case "assignPinToNet":
                    pins.get((int) (long) (Long) a[0] - 1).netId = (Long) a[1];
                    return 1;
                default:
                    throw new AssertionError(m);
            }
        });
        NetDao netDao = dao(NetDao.class, (p, m, a) -> {
            switch (m.getName()) {
                case "getNetsByProjectId":
                    return new ArrayList<>(nets);
                case "insertNet":
                    NetEntity added = (NetEntity) a[0];
                    added.id = nets.size() + 1;
                    nets.add(added);
                    return added.id;
                default:
                    throw new AssertionError(m);
            }
        });
        repository = new ProtoRepository(null, Executors.newSingleThreadExecutor(),
                projectDao, templateDao, componentDao, netDao,
                dao(RouteSegmentDao.class, (p, m, a) -> {
                    throw new AssertionError("existing routes must stay: " + m);
                }));
    }

    private static SchematicImport.Part part(String designator, String template) {
        return new SchematicImport.Part(designator, template, "", null, null, null);
    }

    private static SchematicImport.Pin pin(int part, int number) {
        return new SchematicImport.Pin(part, number);
    }

    private static SchematicImport schematic() {
        return new SchematicImport(
                Arrays.asList(
                        new SchematicImport.Part("R1", "RES_AXIAL_400MIL", " 330 ", null, 0.5, 12d),
                        part("LED1", "LED_5MM_100MIL"),
                        part("R2", "RES_AXIAL_400MIL")),
                Arrays.asList(
                        new SchematicImport.Net("VCC", NetType.POWER,
                                Arrays.asList(pin(0, 1), pin(2, 1))),
                        new SchematicImport.Net("N1", NetType.SIGNAL,
                                Arrays.asList(pin(0, 2), pin(1, 1)))));
    }

    private List<String> partNames() {
        List<String> out = new ArrayList<>();
        for (ComponentInstanceEntity c : parts) {
            out.add(c.designator);
        }
        return out;
    }

    private List<String> netNames() {
        List<String> out = new ArrayList<>();
        for (NetEntity n : nets) {
            out.add(n.name);
        }
        return out;
    }

    private String netOf(int partIndex, int pinNumber) {
        for (PinInstanceEntity p : pins) {
            if (p.componentInstanceId == parts.get(partIndex).id && p.pinNumber == pinNumber) {
                return p.netId == null ? null : nets.get((int) (long) p.netId - 1).name;
            }
        }
        throw new AssertionError("no pin");
    }

    @Test
    public void savesPartsNetsAndPins() {
        SchematicImport.Result r = repository.importSchematicSync(PROJECT, schematic());

        assertEquals(3, r.partCount);
        assertEquals(2, r.netCount);
        assertEquals(0, r.renamedCount);
        assertEquals(Arrays.asList("R1", "LED1", "R2"), partNames());
        ComponentInstanceEntity r1 = parts.get(0);
        assertEquals("330", r1.valueLabel);
        assertEquals("template default", 250.0, r1.ratedVoltageV, 0.0);
        assertEquals(0.5, r1.ratedPowerW, 0.0);
        assertEquals(12.0, r1.expectedCurrentMa, 0.0);
        assertFalse(r1.isPlaced);
        assertEquals("VCC", netOf(0, 1));
        assertEquals("N1", netOf(0, 2));
        assertEquals("N1", netOf(1, 1));
        assertNull(netOf(1, 2));
        assertEquals("VCC", netOf(2, 1));
        assertEquals(NetType.POWER, nets.get(0).netType);
    }

    @Test
    public void importingTwiceKeepsNamesUnique() {
        repository.importSchematicSync(PROJECT, schematic());
        SchematicImport.Result r = repository.importSchematicSync(PROJECT, schematic());
        repository.importSchematicSync(PROJECT, schematic());

        assertEquals(5, r.renamedCount);
        assertEquals(Arrays.asList("R1", "LED1", "R2", "R3", "LED2", "R4", "R5", "LED3", "R6"),
                partNames());
        assertEquals(Arrays.asList("VCC", "N1", "VCC_2", "N1_2", "VCC_3", "N1_3"), netNames());
        assertEquals("the copy is wired to its own nets", "VCC_2", netOf(3, 1));
        assertEquals("the first copy is untouched", "VCC", netOf(0, 1));
        Set<String> unique = new HashSet<>();
        for (String n : partNames()) {
            assertTrue(unique.add(n.toUpperCase(Locale.ROOT)));
        }
    }

    @Test
    public void rejectsUnknownProjectTemplateAndPin() {
        assertThrows(IllegalArgumentException.class,
                () -> repository.importSchematicSync(99, schematic()));
        assertTrue(parts.isEmpty());
        assertThrows(IllegalArgumentException.class, () -> repository.importSchematicSync(PROJECT,
                new SchematicImport(Collections.singletonList(part("X1", "NOPE")),
                        Collections.emptyList())));
        assertThrows(IllegalArgumentException.class, () -> repository.importSchematicSync(PROJECT,
                new SchematicImport(Collections.singletonList(part("R1", "RES_AXIAL_400MIL")),
                        Collections.singletonList(new SchematicImport.Net("A", NetType.SIGNAL,
                                Collections.singletonList(pin(0, 3)))))));
    }

    // ------------------------------------------------------------------ names

    @Test
    public void freeNamesStayAndTakenOnesGetTheNextNumber() {
        assertEquals("R3 is free and stays, R1 does not steal it",
                Arrays.asList("R8", "R3", "C1", "LED2"),
                ImportNameResolver.designators(Arrays.asList("R1", "R3", "C1", "LED1"),
                        Arrays.asList("r1", "R7", "LED1", "L9")));
        assertEquals(Arrays.asList("X", "x1", "X2"), ImportNameResolver.designators(
                Arrays.asList("X", "x", "X"), Collections.emptyList()));
        assertEquals("a huge number does not overflow", Collections.singletonList("R1"),
                ImportNameResolver.designators(Collections.singletonList("R9999999999"),
                        Collections.singletonList("R9999999999")));
    }

    @Test
    public void takenNetNamesGetASuffix() {
        assertEquals(Arrays.asList("gnd_3", "OUT", "VCC_2"), ImportNameResolver.netNames(
                Arrays.asList("gnd", "OUT", "VCC"), Arrays.asList("GND", "Gnd_2", "vcc")));
    }
}
