package com.sic.proto.data.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.domain.sync.ProjectSnapshot;
import com.sic.proto.domain.sync.ProjectSnapshotCodec;
import com.sic.proto.domain.sync.SyncHeader;

import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Cloud versions written over in-memory tables that give out ids like Room does. */
public class ProjectSyncStoreTest {

    private static final String ME = "uid-me";
    private static final String JSON = "{\"name\":\"Лампа\",\"boardType\":\"GREEN_PERFBOARD\","
            + "\"width\":5000,\"height\":7000,\"grid\":254,\"createdAt\":1,\"updatedAt\":2,"
            + "\"nets\":[{\"name\":\"VCC\",\"type\":\"POWER\",\"mA\":5},"
            + "{\"name\":\"Земля\",\"type\":\"GND\",\"mA\":0}],"
            + "\"parts\":[" + part("KNOWN", "R1", "Земля") + "," + part("NEW", "X1", "VCC") + "],"
            + "\"routes\":[{\"net\":\"Земля\",\"layer\":\"BOTTOM\",\"x1\":1,\"y1\":2,\"x2\":3,"
            + "\"y2\":4,\"width\":100,\"completed\":true}]}";

    private final List<ProjectEntity> projects = new ArrayList<>();
    private final List<ComponentInstanceEntity> parts = new ArrayList<>();
    private final List<PinInstanceEntity> pins = new ArrayList<>();
    private final List<NetEntity> nets = new ArrayList<>();
    private final List<RouteSegmentEntity> routes = new ArrayList<>();
    private final Set<Long> open = new HashSet<>();
    private final Set<String> deletedHere = new HashSet<>();
    private long nextId = 100;
    private ProjectDao projectDao;
    private ProjectSyncStore store;

    private static String part(String template, String designator, String net) {
        return "{\"templateCode\":\"" + template + "\",\"designator\":\"" + designator
                + "\",\"value\":\"\",\"width\":10,\"height\":20,\"bodyHeight\":30,\"x\":254,"
                + "\"y\":508,\"rotation\":90,\"locked\":true,\"placed\":true,\"volts\":1,"
                + "\"watts\":2,\"mA\":3,\"order\":4,\"assembled\":true,\"pins\":["
                + "{\"number\":1,\"name\":\"1\",\"dx\":0,\"dy\":0,\"role\":\"PASSIVE\",\"net\":\""
                + net + "\"},"
                + "{\"number\":2,\"name\":\"2\",\"dx\":1,\"dy\":0,\"role\":\"PASSIVE\"}]}";
    }

    private static <T> T dao(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    @Before
    public void setUp() {
        projectDao = dao(ProjectDao.class, (p, m, a) -> {
            switch (m.getName()) {
                case "insert":
                    ((ProjectEntity) a[0]).id = nextId++;
                    projects.add((ProjectEntity) a[0]);
                    return ((ProjectEntity) a[0]).id;
                case "update":
                    projects.replaceAll(e -> e.id == ((ProjectEntity) a[0]).id
                            ? (ProjectEntity) a[0] : e);
                    return 1;
                case "deleteById":
                    return projects.removeIf(e -> e.id == (Long) a[0]) ? 1 : 0;
                case "getProjectByCloudId":
                    return projects.stream().filter(e -> a[0].equals(e.ownerUid)
                            && a[1].equals(e.cloudId)).findFirst().orElse(null);
                case "getProjectsByOwner":
                    List<ProjectEntity> own = new ArrayList<>(projects);
                    own.removeIf(e -> !a[0].equals(e.ownerUid));
                    return own;
                case "getUnownedProjectIds":
                    List<Long> ids = new ArrayList<>();
                    projects.stream().filter(e -> e.ownerUid == null)
                            .forEach(e -> ids.add(e.id));
                    return ids;
                case "claimProject":
                    for (ProjectEntity e : projects) {
                        if (e.id == (Long) a[0] && e.ownerUid == null) {
                            e.ownerUid = (String) a[1];
                            e.cloudId = e.cloudId != null ? e.cloudId : (String) a[2];
                        }
                    }
                    return 1;
                default:
                    throw new AssertionError(m);
            }
        });
        ComponentTemplateDao templateDao = dao(ComponentTemplateDao.class, (p, m, a) -> {
            assertEquals("getTemplateByCode", m.getName());
            ComponentTemplateEntity t = new ComponentTemplateEntity();
            t.id = 77;
            return "KNOWN".equals(a[0]) ? t : null;
        });
        ComponentInstanceDao componentDao = dao(ComponentInstanceDao.class, (p, m, a) -> {
            switch (m.getName()) {
                case "insertComponent":
                    ((ComponentInstanceEntity) a[0]).id = nextId++;
                    parts.add((ComponentInstanceEntity) a[0]);
                    return ((ComponentInstanceEntity) a[0]).id;
                case "insertPins":
                    ((List<?>) a[0]).forEach(pin -> pins.add((PinInstanceEntity) pin));
                    return null;
                case "deleteComponentsByProjectId":
                    parts.removeIf(e -> e.projectId == (Long) a[0]);
                    pins.removeIf(pin -> parts.stream()
                            .noneMatch(c -> c.id == pin.componentInstanceId));
                    return 0;
                default:
                    throw new AssertionError(m);
            }
        });
        NetDao netDao = dao(NetDao.class, (p, m, a) -> {
            switch (m.getName()) {
                case "insertNet":
                    ((NetEntity) a[0]).id = nextId++;
                    nets.add((NetEntity) a[0]);
                    return ((NetEntity) a[0]).id;
                case "deleteNetsByProjectId":
                    nets.removeIf(e -> e.projectId == (Long) a[0]);
                    return 0;
                default:
                    throw new AssertionError(m);
            }
        });
        RouteSegmentDao routeDao = dao(RouteSegmentDao.class, (p, m, a) -> {
            switch (m.getName()) {
                case "insertSegments":
                    ((List<?>) a[0]).forEach(r -> routes.add((RouteSegmentEntity) r));
                    return null;
                case "deleteSegmentsByProjectId":
                    routes.removeIf(e -> e.projectId == (Long) a[0]);
                    return 0;
                default:
                    throw new AssertionError(m);
            }
        });
        store = new ProjectSyncStore(body -> {
            try {
                return body.call();
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }, projectDao, templateDao, componentDao, netDao, routeDao, open::contains,
                (uid, cloudId) -> deletedHere.contains(uid + cloudId));
    }

    private static SyncHeader cloud(String id, long at, boolean deleted) {
        return new SyncHeader(id, ME, at, deleted);
    }

    private static ProjectSnapshot snapshot() throws Exception {
        return ProjectSnapshotCodec.decode(JSON);
    }

    private ProjectEntity local(String name, String owner, String cloudId, long updatedAt) {
        ProjectEntity p = new ProjectEntity(
                name, BoardType.BROWN_PERFBOARD, 7000, 9000, 254, 1, updatedAt);
        p.ownerUid = owner;
        p.cloudId = cloudId;
        projectDao.insert(p);
        return p;
    }

    @Test
    public void newProjectIsCreatedWithItsWiring() throws Exception {
        assertTrue(store.save(cloud("c1", 50, false), snapshot()));

        ProjectEntity p = projects.get(0);
        assertEquals("Лампа", p.name);
        assertEquals("c1", p.cloudId);
        assertEquals(ME, p.ownerUid);
        assertEquals("the time of the cloud version, so it is not sent back", 50, p.updatedAt);
        assertEquals(2, parts.size());
        assertEquals(p.id, parts.get(0).projectId);
        assertEquals(Long.valueOf(77), parts.get(0).templateId);
        assertNull("a template this phone does not have", parts.get(1).templateId);
        long vcc = nets.get(0).id;
        long ground = nets.get(1).id;
        assertEquals(4, pins.size());
        assertEquals(parts.get(0).id, pins.get(0).componentInstanceId);
        assertEquals(Long.valueOf(ground), pins.get(0).netId);
        assertNull(pins.get(1).netId);
        assertEquals(parts.get(1).id, pins.get(2).componentInstanceId);
        assertEquals(Long.valueOf(vcc), pins.get(2).netId);
        assertEquals(ground, routes.get(0).netId);
        assertEquals(p.id, routes.get(0).projectId);
        assertTrue(routes.get(0).isCompleted);
    }

    @Test
    public void laterVersionReplacesTheWholeProjectAndKeepsItsId() throws Exception {
        ProjectEntity other = local("Другой", ME, "c2", 10);
        store.save(cloud("c1", 50, false), snapshot());
        long id = projects.get(1).id;

        assertTrue(store.save(cloud("c1", 51, false), snapshot()));

        assertEquals(2, projects.size());
        assertEquals("Другой", other.name);
        assertEquals(id, projects.get(1).id);
        assertEquals(51, projects.get(1).updatedAt);
        assertEquals("old parts, pins, nets and routes are gone", 2, parts.size());
        assertEquals(4, pins.size());
        assertEquals(2, nets.size());
        assertEquals(1, routes.size());
    }

    @Test
    public void changesOnThePhoneAreNotLost() throws Exception {
        ProjectEntity p = local("Мой", ME, "c1", 60);
        assertFalse("changed later than the cloud", store.save(cloud("c1", 60, false), snapshot()));
        assertFalse(store.delete(cloud("c1", 59, true)));

        open.add(p.id);
        assertFalse("open on a screen", store.save(cloud("c1", 99, false), snapshot()));
        assertFalse(store.delete(cloud("c1", 99, true)));
        assertEquals("Мой", projects.get(0).name);
        assertTrue(parts.isEmpty());

        open.clear();
        assertTrue(store.delete(cloud("c1", 99, true)));
        assertTrue(projects.isEmpty());
        assertFalse("already deleted", store.delete(cloud("c1", 99, true)));
    }

    @Test
    public void projectDeletedDuringTheSyncDoesNotComeBack() throws Exception {
        deletedHere.add(ME + "c1");
        assertFalse(store.save(cloud("c1", 50, false), snapshot()));
        assertTrue(projects.isEmpty());
    }

    @Test
    public void projectOfAnotherAccountIsNotTouched() throws Exception {
        local("Чужой", "uid-other", "c1", 10);
        assertFalse(store.delete(cloud("c1", 99, true)));
        assertTrue(store.save(cloud("c1", 99, false), snapshot()));
        assertEquals(2, projects.size());
        assertEquals("Чужой", projects.get(0).name);
        assertEquals("only own projects are compared", 1, store.headers(ME).size());
    }

    @Test
    public void oldProjectsGoToTheFirstAccountOnly() {
        ProjectEntity a = local("5", null, null, 10);
        ProjectEntity b = local("111", null, null, 20);
        ProjectEntity foreign = local("Чужой", "uid-other", "x", 30);

        List<SyncHeader> mine = store.headers(ME);
        assertEquals(2, mine.size());
        assertEquals(ME, a.ownerUid);
        assertNotNull(a.cloudId);
        assertNotEquals(a.cloudId, b.cloudId);
        assertEquals("the time does not change", 10, a.updatedAt);
        assertEquals("uid-other", foreign.ownerUid);

        String id = a.cloudId;
        assertTrue(store.headers("uid-new").isEmpty());
        store.headers(ME);
        assertTrue(Objects.equals(id, a.cloudId) && ME.equals(a.ownerUid));
    }
}
