package com.sic.proto.domain.ai;

import static org.junit.Assert.assertNotNull;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.seed.BuiltInTemplates;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Test circuits built from the real {@link BuiltInTemplates} (shared by placement/AI tests). */
public final class TestCircuits {

    private TestCircuits() {
    }

    /**
     * "Running lights": 6 LEDs, 6 current-limiting resistors driven by a DIP-8 IC, a power
     * header; optionally a 100 nF decoupling capacitor. Parts are added out of order on purpose.
     */
    public static ProjectWithDetails ledChaser(boolean withDecouplingCap) {
        Builder b = new Builder("LED chaser", BoardType.BROWN_PERFBOARD, 7000, 9000);
        b.part("U1", "CD4017", BuiltInTemplates.CODE_IC_DIP_8);
        b.part("J1", "PWR 5V", BuiltInTemplates.CODE_CONN_PLS_2);
        int[] order = {3, 1, 6, 2, 5, 4};
        for (int i : order) {
            b.part("LED" + i, "Red 5mm", BuiltInTemplates.CODE_LED_5MM_100MIL);
            b.part("R" + i, "330R", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        }
        if (withDecouplingCap) {
            b.part("C1", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        }
        List<String> vcc = new ArrayList<>(Arrays.asList("J1:1", "U1:8"));
        List<String> gnd = new ArrayList<>(Arrays.asList("J1:2", "U1:1"));
        if (withDecouplingCap) {
            vcc.add("C1:1");
            gnd.add("C1:2");
        }
        int[] outPins = {2, 3, 4, 5, 6, 7};
        for (int i = 1; i <= 6; i++) {
            b.net("OUT" + i, NetType.SIGNAL, 10.0, "U1:" + outPins[i - 1], "R" + i + ":1");
            b.net("LED" + i + "_A", NetType.SIGNAL, 10.0, "R" + i + ":2", "LED" + i + ":1");
            gnd.add("LED" + i + ":2");
        }
        b.net("VCC", NetType.POWER, 80.0, vcc.toArray(new String[0]));
        b.net("GND", NetType.GND, 80.0, gnd.toArray(new String[0]));
        return b.build();
    }

    /** NE555 blinker with one LED, a locked power terminal and a 100 nF decoupling cap. */
    public static ProjectWithDetails ne555Blinker() {
        Builder b = new Builder("NE555", BoardType.GREEN_PERFBOARD, 9000, 7000);
        b.locked("J1", "PWR 9V", BuiltInTemplates.CODE_CONN_TERMINAL_2P_508, 508, 2540, 90);
        b.part("U1", "NE555", BuiltInTemplates.CODE_IC_DIP_8);
        b.part("R1", "10k", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.part("R2", "47k", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.part("R3", "330R", BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        b.part("C1", "10uF", BuiltInTemplates.CODE_CAP_ELEC_100MIL);
        b.part("C2", "100nF", BuiltInTemplates.CODE_CAP_CERAMIC_200MIL);
        b.part("LED1", "Red 5mm", BuiltInTemplates.CODE_LED_5MM_100MIL);
        b.net("VCC", NetType.POWER, 80.0, "J1:1", "U1:8", "U1:4", "R1:1", "C2:1");
        b.net("GND", NetType.GND, 80.0, "J1:2", "U1:1", "C1:2", "C2:2", "LED1:2");
        b.net("DISCH", NetType.SIGNAL, 10.0, "U1:7", "R1:2", "R2:1");
        b.net("TRIG", NetType.SENSITIVE, 5.0, "U1:2", "U1:6", "R2:2", "C1:1");
        b.net("OUT", NetType.SIGNAL, 20.0, "U1:3", "R3:1");
        b.net("LED_A", NetType.SIGNAL, 20.0, "R3:2", "LED1:1");
        return b.build();
    }

    /** Fluent builder of a {@link ProjectWithDetails} from built-in templates. */
    public static final class Builder {
        private final ProjectEntity project;
        private final Map<String, ComponentWithPins> parts = new LinkedHashMap<>();
        private final List<NetWithPins> nets = new ArrayList<>();
        private long nextId = 1L;
        private long nextNetId = 100L;

        public Builder(String name, BoardType type, int wUnits, int hUnits) {
            project = new ProjectEntity(name, type, wUnits, hUnits, 254, 1L, 1L);
            project.id = 1L;
        }

        public Builder part(String designator, String value, String code) {
            return add(designator, value, code, 0, 0, 0, false, false);
        }

        public Builder locked(String designator, String value, String code, int x, int y,
                int rot) {
            return add(designator, value, code, x, y, rot, true, true);
        }

        private Builder add(String designator, String value, String code, int x, int y, int rot,
                boolean locked, boolean placed) {
            BuiltInTemplates.TemplateSpec spec = null;
            for (BuiltInTemplates.TemplateSpec s : BuiltInTemplates.createAll()) {
                if (s.template.code.equals(code)) {
                    spec = s;
                }
            }
            assertNotNull("template " + code, spec);
            long id = nextId++;
            ComponentInstanceEntity c = new ComponentInstanceEntity(1L, id, designator, value,
                    spec.template.widthUnits, spec.template.heightUnits,
                    spec.template.bodyHeightUnits, x, y, rot, locked, placed,
                    spec.template.defaultVoltageMaxV, spec.template.defaultPowerMaxW, 0.0, 0,
                    false);
            c.id = id;
            ComponentWithPins cwp = new ComponentWithPins();
            cwp.component = c;
            cwp.template = spec.template;
            cwp.pins = new ArrayList<>();
            for (TemplatePinEntity tp : spec.pins) {
                PinInstanceEntity p = new PinInstanceEntity(id, tp.pinNumber, tp.pinName,
                        tp.dxUnits, tp.dyUnits, tp.role, null);
                p.id = id * 100 + tp.pinNumber;
                cwp.pins.add(p);
            }
            parts.put(designator, cwp);
            return this;
        }

        public Builder net(String name, NetType type, double currentMa, String... pins) {
            NetEntity net = new NetEntity(project.id, name, type, currentMa);
            net.id = nextNetId++;
            NetWithPins nwp = new NetWithPins();
            nwp.net = net;
            nwp.pins = new ArrayList<>();
            for (String ref : pins) {
                String[] p = ref.split(":");
                ComponentWithPins cwp = parts.get(p[0]);
                assertNotNull("part " + p[0], cwp);
                PinInstanceEntity pin = null;
                for (PinInstanceEntity candidate : cwp.pins) {
                    if (candidate.pinNumber == Integer.parseInt(p[1])) {
                        pin = candidate;
                    }
                }
                assertNotNull("pin " + ref, pin);
                pin.netId = net.id;
                nwp.pins.add(pin);
            }
            nets.add(nwp);
            return this;
        }

        public long idOf(String designator) {
            return parts.get(designator).component.id;
        }

        public ProjectWithDetails build() {
            ProjectWithDetails d = new ProjectWithDetails();
            d.project = project;
            d.components = new ArrayList<>(parts.values());
            d.nets = new ArrayList<>(nets);
            d.routeSegments = new ArrayList<>();
            return d;
        }
    }
}
