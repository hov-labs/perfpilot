package com.sic.proto.data.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sic.proto.data.dao.ComponentInstanceDao;
import com.sic.proto.data.dao.ComponentTemplateDao;
import com.sic.proto.data.dao.NetDao;
import com.sic.proto.data.dao.ProjectDao;
import com.sic.proto.data.dao.RouteSegmentDao;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ProjectWithDetails;

import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Whose projects the app shows, and what sync is told about. */
public class AccountProjectsTest {

    private final List<ProjectEntity> projects = new ArrayList<>();
    private final List<String> events = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private String uid = "a";

    private final ProtoRepository repository = new ProtoRepository(null, executor,
            dao(ProjectDao.class, (p, m, a) -> {
                switch (m.getName()) {
                    case "insert":
                        ((ProjectEntity) a[0]).id = projects.size() + 1;
                        projects.add((ProjectEntity) a[0]);
                        return (long) projects.size();
                    case "getProjectsByOwner":
                        List<ProjectEntity> own = new ArrayList<>(projects);
                        own.removeIf(e -> !a[0].equals(e.ownerUid));
                        return own;
                    case "getProjectById":
                        return projects.get((int) (long) (Long) a[0] - 1);
                    case "getProjectWithDetails":
                        ProjectWithDetails d = new ProjectWithDetails();
                        d.project = projects.get((int) (long) (Long) a[0] - 1);
                        return d;
                    case "getUnownedProjectIds":
                        return Collections.emptyList();
                    case "deleteById":
                        events.add("row " + a[0]);
                        return 1;
                    default:
                        throw new AssertionError(m);
                }
            }),
            dao(ComponentTemplateDao.class, null), dao(ComponentInstanceDao.class, null),
            dao(NetDao.class, null), dao(RouteSegmentDao.class, null),
            () -> uid, new ProjectChangeListener() {
                @Override
                public void onProjectChanged(long projectId) {
                    events.add("changed " + projectId);
                }

                @Override
                public void onProjectDeleting(String ownerUid, String cloudId, long deletedAt) {
                    ProjectEntity p = projects.get(0);
                    assertEquals(p.cloudId, cloudId);
                    assertTrue("later than the last change", deletedAt > p.updatedAt);
                    events.add("deleting " + ownerUid);
                }
            });

    private static <T> T dao(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                handler != null ? handler : (p, m, a) -> {
                    throw new AssertionError(m);
                }));
    }

    private long create(String name) {
        return repository.createProjectSync(name, BoardType.BROWN_PERFBOARD, 7000, 9000, 254);
    }

    @Test
    public void eachAccountSeesOnlyItsOwnProjects() {
        long first = create("A1");
        assertEquals("a", projects.get(0).ownerUid);
        assertNotNull(projects.get(0).cloudId);
        assertNotNull(repository.getProjectWithDetailsSync(first));

        uid = "b";
        create("B1");
        assertEquals(1, repository.getAllProjectsSync().size());
        assertEquals("B1", repository.getAllProjectsSync().get(0).name);
        assertNull("an old notification cannot open it either",
                repository.getProjectWithDetailsSync(first));

        uid = null;
        assertTrue(repository.getAllProjectsSync().isEmpty());
        assertNull(repository.getProjectWithDetailsSync(first));
    }

    @Test
    public void deletionIsRecordedBeforeTheRowIsGone() {
        long id = create("A1");
        projects.get(0).updatedAt = System.currentTimeMillis() + 1_000_000; // another phone's clock
        repository.deleteProjectSync(id);
        assertEquals(Arrays.asList("changed 1", "deleting a", "row 1"), events);
    }
}
