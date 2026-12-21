package com.sic.proto.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.sic.proto.data.db.AppDatabase;
import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.RouteLayer;
import com.sic.proto.data.model.TemplateWithPins;
import com.sic.proto.data.repository.DataCallback;
import com.sic.proto.data.repository.ProtoRepository;
import com.sic.proto.data.seed.BuiltInTemplates;
import com.sic.proto.data.seed.DatabaseSeeder;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Instrumented Room tests exercising an in-memory SQLite {@link AppDatabase}:
 * idempotent template seeding, component instantiation, net wiring, SET_NULL net deletion,
 * and cascading project deletion.
 */
@RunWith(AndroidJUnit4.class)
public class AppDatabaseInstrumentedTest {

    private AppDatabase database;
    private ExecutorService executor;
    private ProtoRepository repository;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries()
                .build();
        executor = Executors.newSingleThreadExecutor();
        repository = new ProtoRepository(database, executor);
    }

    @After
    public void tearDown() {
        executor.shutdownNow();
        database.close();
    }

    @Test
    public void seedBuiltInTemplates_isIdempotentAndPopulatesAllPins() {
        int expectedCount = BuiltInTemplates.createAll().size();

        int insertedFirst = DatabaseSeeder.seedBuiltInTemplates(database);
        assertEquals(expectedCount, insertedFirst);
        assertEquals(expectedCount, database.componentTemplateDao().countTemplates());

        int insertedSecond = DatabaseSeeder.seedBuiltInTemplates(database);
        assertEquals(0, insertedSecond);
        assertEquals(expectedCount, database.componentTemplateDao().countTemplates());

        TemplateWithPins dip8 = database.componentTemplateDao()
                .getTemplateWithPinsByCode(BuiltInTemplates.CODE_IC_DIP_8);
        assertNotNull(dip8);
        assertEquals(8, dip8.getPins().size());

        TemplateWithPins led = database.componentTemplateDao()
                .getTemplateWithPinsByCode(BuiltInTemplates.CODE_LED_5MM_100MIL);
        assertNotNull(led);
        assertEquals(2, led.getPins().size());
        assertTrue(led.template.isPolarized);
    }

    @Test
    public void projectLifecycle_componentsNetsRoutesAndCascadeDelete() {
        repository.ensureBuiltInTemplatesSeededSync();

        // 1. Create a 7x9 cm brown perfboard project
        long projectId = repository.createProjectSync(
                "NE555 Blinker",
                BoardType.BROWN_PERFBOARD,
                7000,
                9000,
                BoardGeometry.DEFAULT_GRID_STEP_UNITS);

        TemplateWithPins resistorTmpl = database.componentTemplateDao()
                .getTemplateWithPinsByCode(BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        TemplateWithPins ledTmpl = database.componentTemplateDao()
                .getTemplateWithPinsByCode(BuiltInTemplates.CODE_LED_5MM_100MIL);
        assertNotNull(resistorTmpl);
        assertNotNull(ledTmpl);

        // 2. Instantiate components from templates
        long r1Id = repository.addComponentFromTemplateSync(
                projectId, resistorTmpl.template.id, "R1", "330 Ohm", 2540, 2540, 0);
        long d1Id = repository.addComponentFromTemplateSync(
                projectId, ledTmpl.template.id, "D1", "Red LED", 4064, 2540, 90);

        List<PinInstanceEntity> unconnectedBefore =
                database.componentInstanceDao().getUnconnectedPinsByProjectId(projectId);
        assertEquals(4, unconnectedBefore.size());

        // 3. Create nets and assign pins
        long vccNetId = repository.createNetSync(projectId, "VCC", NetType.POWER, 100.0);
        long ledNetId = repository.createNetSync(projectId, "NET_LED", NetType.SIGNAL, 20.0);
        long gndNetId = repository.createNetSync(projectId, "GND", NetType.GND, 100.0);

        ComponentWithPins r1 = database.componentInstanceDao().getComponentWithPinsById(r1Id);
        ComponentWithPins d1 = database.componentInstanceDao().getComponentWithPinsById(d1Id);
        assertNotNull(r1);
        assertNotNull(d1);
        assertEquals(2, r1.getPins().size());
        assertEquals(2, d1.getPins().size());

        repository.assignPinToNetSync(r1.getPins().get(0).id, vccNetId);
        repository.assignPinToNetSync(r1.getPins().get(1).id, ledNetId);
        repository.assignPinToNetSync(d1.getPins().get(0).id, ledNetId);
        repository.assignPinToNetSync(d1.getPins().get(1).id, gndNetId);

        assertEquals(0, database.componentInstanceDao()
                .getUnconnectedPinsByProjectId(projectId).size());

        // 4. Add routed segments
        repository.replaceRouteSegmentsSync(projectId, Arrays.asList(
                new RouteSegmentEntity(projectId, ledNetId, RouteLayer.BOTTOM,
                        3048, 2540, 4064, 2540, 80, false),
                new RouteSegmentEntity(projectId, vccNetId, RouteLayer.JUMPER,
                        1016, 2540, 2032, 2540, 80, true)
        ));

        // 5. Verify full ProjectWithDetails aggregate
        ProjectWithDetails details = repository.getProjectWithDetailsSync(projectId);
        assertNotNull(details);
        assertEquals("NE555 Blinker", details.project.name);
        assertEquals(2, details.getComponents().size());
        assertEquals(3, details.getNets().size());
        assertEquals(2, details.getRouteSegments().size());

        NetWithPins ledNetWithPins = database.netDao().getNetWithPinsById(ledNetId);
        assertNotNull(ledNetWithPins);
        assertEquals(2, ledNetWithPins.getPins().size());

        // 6. Deleting NET_LED sets PinInstance.netId = null (SET_NULL) and cascades its segments
        repository.deleteNetSync(ledNetId);
        assertEquals(2, database.componentInstanceDao()
                .getUnconnectedPinsByProjectId(projectId).size());
        assertEquals(0, database.routeSegmentDao().getSegmentsByNetId(ledNetId).size());
        // deleteNetSync also clears the project's stale routes (TASK-006b).
        assertEquals(0, database.routeSegmentDao().getSegmentsByProjectId(projectId).size());

        // 7. Cascade delete project removes components, pins, nets, and route segments
        int deletedRows = repository.deleteProjectSync(projectId);
        assertEquals(1, deletedRows);
        assertNull(repository.getProjectWithDetailsSync(projectId));
        assertTrue(database.componentInstanceDao().getComponentsByProjectId(projectId).isEmpty());
        assertTrue(database.componentInstanceDao().getPinsByComponentId(r1Id).isEmpty());
        assertTrue(database.netDao().getNetsByProjectId(projectId).isEmpty());
        assertTrue(database.routeSegmentDao().getSegmentsByProjectId(projectId).isEmpty());
    }

    @Test
    public void updateComponentPlacement_rejectsOutOfBoundsWhenPlaced() throws Exception {
        repository.ensureBuiltInTemplatesSeededSync();
        long projectId = repository.createProjectSync(
                "Bounds Check",
                BoardType.BROWN_PERFBOARD,
                7000,
                9000,
                BoardGeometry.DEFAULT_GRID_STEP_UNITS);

        TemplateWithPins resistorTmpl = database.componentTemplateDao()
                .getTemplateWithPinsByCode(BuiltInTemplates.CODE_RES_AXIAL_400MIL);
        assertNotNull(resistorTmpl);

        long r1Id = repository.addComponentFromTemplateSync(
                projectId, resistorTmpl.template.id, "R1", "1k", 0, 0, 0);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        // Rotating 180 deg at x = 254 places pin 2 at x = -762 (outside board)
        repository.updateComponentPlacement(
                r1Id, 254, 2540, 180, false, true,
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

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertNotNull(errorRef.get());
        assertTrue(errorRef.get() instanceof IllegalArgumentException);

        ComponentInstanceEntity entity = database.componentInstanceDao().getComponentById(r1Id);
        assertNotNull(entity);
        assertFalse(entity.isPlaced);
    }
}
