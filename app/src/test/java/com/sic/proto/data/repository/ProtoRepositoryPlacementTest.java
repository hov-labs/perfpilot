package com.sic.proto.data.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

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
import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.TemplateWithPins;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * JVM tests verifying {@link ProtoRepository#updateComponentPlacement} board bounds validation
 * and error propagation through {@link DataCallback#onError(Throwable)}.
 */
public class ProtoRepositoryPlacementTest {

    private ExecutorService executor;
    private FakeProjectDao projectDao;
    private FakeComponentInstanceDao componentDao;
    private ProtoRepository repository;

    private long projectId;
    private long resistorId;
    private long ledId;

    @Before
    public void setUp() {
        executor = Executors.newSingleThreadExecutor();
        projectDao = new FakeProjectDao();
        componentDao = new FakeComponentInstanceDao();
        repository = new ProtoRepository(
                null,
                executor,
                projectDao,
                new StubTemplateDao(),
                componentDao,
                new StubNetDao(),
                new StubRouteSegmentDao());

        // 7x9 cm brown perfboard (7000 x 9000 units)
        projectId = projectDao.insert(new ProjectEntity(
                "Bounds Test Board",
                BoardType.BROWN_PERFBOARD,
                7000,
                9000,
                BoardGeometry.DEFAULT_GRID_STEP_UNITS,
                1000L,
                1000L));

        // Axial resistor 400 mil: pin 1 at (0,0), pin 2 at (1016,0), body 1016 x 254
        resistorId = componentDao.insertComponent(new ComponentInstanceEntity(
                projectId, null, "R1", "10k",
                1016, 254, 250,
                0, 0, 0, false, false,
                250.0, 0.25, 0.0, 0, false));
        componentDao.insertPin(new PinInstanceEntity(
                resistorId, 1, "1", 0, 0, PinRole.PASSIVE, null));
        componentDao.insertPin(new PinInstanceEntity(
                resistorId, 2, "2", 1016, 0, PinRole.PASSIVE, null));

        // LED 5mm: pin 1 at (0,0), pin 2 at (254,0), body 508 x 508
        ledId = componentDao.insertComponent(new ComponentInstanceEntity(
                projectId, null, "D1", "Red LED",
                508, 508, 860,
                0, 0, 0, false, false,
                5.0, 0.06, 0.0, 0, false));
        componentDao.insertPin(new PinInstanceEntity(
                ledId, 1, "A", 0, 0, PinRole.ANODE, null));
        componentDao.insertPin(new PinInstanceEntity(
                ledId, 2, "K", 254, 0, PinRole.CATHODE, null));
    }

    @After
    public void tearDown() {
        executor.shutdownNow();
    }

    @Test
    public void updateComponentPlacement_succeedsWhenPlacedInsideBoard() throws Exception {
        Throwable error = invokePlacementAsync(resistorId, 2540, 2540, 90, true, true);
        assertNull("Expected placement inside board to succeed", error);

        ComponentInstanceEntity updated = componentDao.getComponentById(resistorId);
        assertNotNull(updated);
        assertEquals(2540, updated.xUnits);
        assertEquals(2540, updated.yUnits);
        assertEquals(90, updated.rotationDeg);
        assertTrue(updated.isLocked);
        assertTrue(updated.isPlaced);
    }

    @Test
    public void updateComponentPlacement_callsOnErrorWhenPinFallsOutsideBoard() throws Exception {
        // Pin 1 at (254, 2540), rotated 180 deg -> pin 2 lands at (-762, 2540) < 0
        Throwable error = invokePlacementAsync(resistorId, 254, 2540, 180, false, true);
        assertNotNull("Expected onError when a rotated pin exceeds board bounds", error);
        assertTrue(error instanceof IllegalArgumentException);

        ComponentInstanceEntity unchanged = componentDao.getComponentById(resistorId);
        assertNotNull(unchanged);
        assertFalse("Component must remain unplaced after rejected update", unchanged.isPlaced);
    }

    @Test
    public void updateComponentPlacement_callsOnErrorWhenBodyRectExceedsBoard() throws Exception {
        // LED pins (0,0) and (254,0) are inside [0..7000]x[0..9000], but 508x508 body extends to (-127, -254)
        Throwable error = invokePlacementAsync(ledId, 0, 0, 0, false, true);
        assertNotNull("Expected onError when component body rect exceeds board bounds", error);
        assertTrue(error instanceof IllegalArgumentException);

        ComponentInstanceEntity unchanged = componentDao.getComponentById(ledId);
        assertNotNull(unchanged);
        assertFalse(unchanged.isPlaced);
    }

    @Test
    public void updateComponentPlacement_allowsOutOfBoundsCoordinatesWhenNotPlaced() throws Exception {
        Throwable error = invokePlacementAsync(resistorId, -500, -500, 0, false, false);
        assertNull("Unplaced component should not be blocked by board bounds", error);

        ComponentInstanceEntity updated = componentDao.getComponentById(resistorId);
        assertNotNull(updated);
        assertEquals(-500, updated.xUnits);
        assertFalse(updated.isPlaced);
    }

    @Nullable
    private Throwable invokePlacementAsync(
            long componentId,
            int xUnits,
            int yUnits,
            int rotationDeg,
            boolean isLocked,
            boolean isPlaced) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        repository.updateComponentPlacement(
                componentId, xUnits, yUnits, rotationDeg, isLocked, isPlaced,
                new DataCallback<Void>() {
                    @Override
                    public void onSuccess(Void result) {
                        latch.countDown();
                    }

                    @Override
                    public void onError(@NonNull Throwable error) {
                        errorRef.set(error);
                        latch.countDown();
                    }
                });

        assertTrue("Timed out waiting for DataCallback", latch.await(5, TimeUnit.SECONDS));
        return errorRef.get();
    }

    // -------------------------------------------------------------------------
    // Minimal in-memory DAO fakes for JVM repository tests
    // -------------------------------------------------------------------------

    private static final class FakeProjectDao implements ProjectDao {
        private long nextId = 1L;
        private final Map<Long, ProjectEntity> projects = new HashMap<>();

        @Override
        public long insert(ProjectEntity project) {
            project.id = nextId++;
            projects.put(project.id, project);
            return project.id;
        }

        @Override
        public int update(ProjectEntity project) {
            projects.put(project.id, project);
            return 1;
        }

        @Override
        public int delete(ProjectEntity project) {
            return projects.remove(project.id) != null ? 1 : 0;
        }

        @Override
        public int deleteById(long projectId) {
            return projects.remove(projectId) != null ? 1 : 0;
        }

        @Override
        public List<ProjectEntity> getProjectsByOwner(String ownerUid) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ProjectEntity getProjectByCloudId(String ownerUid, String cloudId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<Long> getUnownedProjectIds() {
            throw new UnsupportedOperationException();
        }

        @Override
        public int claimProject(long projectId, String ownerUid, String cloudId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ProjectEntity getProjectById(long projectId) {
            return projects.get(projectId);
        }

        @Override
        public ProjectWithDetails getProjectWithDetails(long projectId) {
            return null;
        }

        @Override
        public int touchUpdatedAt(long projectId, long updatedAt) {
            ProjectEntity p = projects.get(projectId);
            if (p != null) {
                p.updatedAt = updatedAt;
                return 1;
            }
            return 0;
        }
    }

    private static final class FakeComponentInstanceDao implements ComponentInstanceDao {
        private long nextCompId = 1L;
        private long nextPinId = 1L;
        private final Map<Long, ComponentInstanceEntity> components = new HashMap<>();
        private final Map<Long, List<PinInstanceEntity>> pinsByComp = new HashMap<>();

        @Override
        public long insertComponent(ComponentInstanceEntity component) {
            component.id = nextCompId++;
            components.put(component.id, component);
            pinsByComp.put(component.id, new ArrayList<>());
            return component.id;
        }

        @Override
        public int updateComponent(ComponentInstanceEntity component) {
            components.put(component.id, component);
            return 1;
        }

        @Override
        public int deleteComponent(ComponentInstanceEntity component) {
            return 0;
        }

        @Override
        public int deleteComponentById(long componentId) {
            return 0;
        }

        @Override
        public int deleteComponentsByProjectId(long projectId) {
            return 0;
        }

        @Override
        public long insertPin(PinInstanceEntity pin) {
            pin.id = nextPinId++;
            pinsByComp.computeIfAbsent(pin.componentInstanceId, k -> new ArrayList<>()).add(pin);
            return pin.id;
        }

        @Override
        public List<Long> insertPins(List<PinInstanceEntity> pins) {
            List<Long> ids = new ArrayList<>();
            for (PinInstanceEntity pin : pins) {
                ids.add(insertPin(pin));
            }
            return ids;
        }

        @Override
        public int updatePin(PinInstanceEntity pin) {
            return 0;
        }

        @Override
        public int assignPinToNet(long pinId, @Nullable Long netId) {
            return 0;
        }

        @Override
        public ComponentInstanceEntity getComponentById(long componentId) {
            return components.get(componentId);
        }

        @Override
        public List<ComponentInstanceEntity> getComponentsByProjectId(long projectId) {
            return Collections.emptyList();
        }

        @Override
        public List<PinInstanceEntity> getPinsByComponentId(long componentId) {
            return pinsByComp.getOrDefault(componentId, Collections.emptyList());
        }

        @Override
        public List<PinInstanceEntity> getUnconnectedPinsByProjectId(long projectId) {
            return Collections.emptyList();
        }

        @Override
        public ComponentWithPins getComponentWithPinsById(long componentId) {
            return null;
        }

        @Override
        public List<ComponentWithPins> getComponentsWithPinsByProjectId(long projectId) {
            return Collections.emptyList();
        }
    }

    private static final class StubTemplateDao implements ComponentTemplateDao {
        @Override public long insertTemplate(ComponentTemplateEntity template) { return -1; }
        @Override public int updateTemplate(ComponentTemplateEntity template) { return 0; }
        @Override public int deleteTemplate(ComponentTemplateEntity template) { return 0; }
        @Override public long insertPin(TemplatePinEntity pin) { return -1; }
        @Override public List<Long> insertPins(List<TemplatePinEntity> pins) { return Collections.emptyList(); }
        @Override public int deletePinsByTemplateId(long templateId) { return 0; }
        @Override public ComponentTemplateEntity getTemplateById(long templateId) { return null; }
        @Override public ComponentTemplateEntity getTemplateByCode(String code) { return null; }
        @Override public List<ComponentTemplateEntity> getAllTemplates() { return Collections.emptyList(); }
        @Override public List<ComponentTemplateEntity> getTemplatesByCategory(ComponentCategory c) { return Collections.emptyList(); }
        @Override public int countTemplates() { return 0; }
        @Override public TemplateWithPins getTemplateWithPinsById(long templateId) { return null; }
        @Override public TemplateWithPins getTemplateWithPinsByCode(String code) { return null; }
        @Override public List<TemplateWithPins> getAllTemplatesWithPins() { return Collections.emptyList(); }
        @Override public List<TemplateWithPins> getTemplatesWithPinsByCategory(ComponentCategory c) { return Collections.emptyList(); }
    }

    private static final class StubNetDao implements NetDao {
        @Override public long insertNet(NetEntity net) { return -1; }
        @Override public int updateNet(NetEntity net) { return 0; }
        @Override public int deleteNet(NetEntity net) { return 0; }
        @Override public int deleteNetById(long netId) { return 0; }
        @Override public int deleteNetsByProjectId(long projectId) { return 0; }
        @Override public NetEntity getNetById(long netId) { return null; }
        @Override public List<NetEntity> getNetsByProjectId(long projectId) { return Collections.emptyList(); }
        @Override public NetWithPins getNetWithPinsById(long netId) { return null; }
        @Override public List<NetWithPins> getNetsWithPinsByProjectId(long projectId) { return Collections.emptyList(); }
    }

    private static final class StubRouteSegmentDao implements RouteSegmentDao {
        @Override public long insertSegment(RouteSegmentEntity segment) { return -1; }
        @Override public List<Long> insertSegments(List<RouteSegmentEntity> segments) { return Collections.emptyList(); }
        @Override public int updateSegment(RouteSegmentEntity segment) { return 0; }
        @Override public int setSegmentCompleted(long segmentId, boolean completed) { return 0; }
        @Override public int deleteSegment(RouteSegmentEntity segment) { return 0; }
        @Override public int deleteSegmentsByProjectId(long projectId) { return 0; }
        @Override public int deleteSegmentsByNetId(long netId) { return 0; }
        @Override public List<RouteSegmentEntity> getSegmentsByProjectId(long projectId) { return Collections.emptyList(); }
        @Override public List<RouteSegmentEntity> getSegmentsByNetId(long netId) { return Collections.emptyList(); }
    }
}
