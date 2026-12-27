package com.sic.proto.data.sync;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.dao.ComponentInstanceDao;
import com.sic.proto.data.dao.ComponentTemplateDao;
import com.sic.proto.data.dao.NetDao;
import com.sic.proto.data.dao.ProjectDao;
import com.sic.proto.data.dao.RouteSegmentDao;
import com.sic.proto.data.db.AppDatabase;
import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.ComponentTemplateEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.domain.sync.ProjectSnapshot;
import com.sic.proto.domain.sync.SyncHeader;
import com.sic.proto.domain.sync.SyncPlanner;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.BiPredicate;
import java.util.function.LongPredicate;

/** The phone's side of the synchronization: reads and replaces projects of an account in Room. */
public final class ProjectSyncStore {

    /** Runs the body in a database transaction. */
    interface Transaction {
        boolean run(@NonNull Callable<Boolean> body);
    }

    private final Transaction transaction;
    private final ProjectDao projects;
    private final ComponentTemplateDao templates;
    private final ComponentInstanceDao components;
    private final NetDao nets;
    private final RouteSegmentDao routes;
    /** Projects that must not be replaced now. */
    private final LongPredicate busy;
    /** Tells by uid and cloud id whether the user has just deleted the project here. */
    private final BiPredicate<String, String> deletedHere;

    ProjectSyncStore(@NonNull AppDatabase database, @NonNull LongPredicate busy,
            @NonNull BiPredicate<String, String> deletedHere) {
        this(database::runInTransaction, database.projectDao(), database.componentTemplateDao(),
                database.componentInstanceDao(), database.netDao(), database.routeSegmentDao(),
                busy, deletedHere);
    }

    ProjectSyncStore(@NonNull Transaction transaction, @NonNull ProjectDao projects,
            @NonNull ComponentTemplateDao templates, @NonNull ComponentInstanceDao components,
            @NonNull NetDao nets, @NonNull RouteSegmentDao routes, @NonNull LongPredicate busy,
            @NonNull BiPredicate<String, String> deletedHere) {
        this.transaction = transaction;
        this.projects = projects;
        this.templates = templates;
        this.components = components;
        this.nets = nets;
        this.routes = routes;
        this.busy = busy;
        this.deletedHere = deletedHere;
    }

    /** Gives the projects saved before accounts existed to {@code uid}. */
    public static void claimUnowned(@NonNull ProjectDao projects, @NonNull String uid) {
        for (long id : projects.getUnownedProjectIds()) {
            projects.claimProject(id, uid, UUID.randomUUID().toString());
        }
    }

    /** Versions of the account's projects on this phone. */
    @NonNull
    List<SyncHeader> headers(@NonNull String uid) {
        claimUnowned(projects, uid);
        List<SyncHeader> out = new ArrayList<>();
        for (ProjectEntity p : projects.getProjectsByOwner(uid)) {
            if (p.cloudId != null) {
                out.add(new SyncHeader(p.cloudId, uid, p.updatedAt, false));
            }
        }
        return out;
    }

    @Nullable
    ProjectWithDetails load(@NonNull String uid, @NonNull String cloudId) {
        ProjectEntity p = projects.getProjectByCloudId(uid, cloudId);
        return p != null ? projects.getProjectWithDetails(p.id) : null;
    }

    /**
     * Creates the project or replaces it as a whole, keeping its local id.
     *
     * @param cloud version of the snapshot
     * @return {@code false} if nothing was done: the project was changed or deleted on the phone
     *         meanwhile, or is open on a screen
     */
    boolean save(@NonNull SyncHeader cloud, @NonNull ProjectSnapshot snapshot) {
        return transaction.run(() -> {
            ProjectEntity old = projects.getProjectByCloudId(cloud.ownerUid, cloud.cloudId);
            if (old == null ? deletedHere.test(cloud.ownerUid, cloud.cloudId)
                    : !mayReplace(old, cloud)) {
                return false;
            }
            ProjectEntity project = snapshot.project;
            project.cloudId = cloud.cloudId;
            project.ownerUid = cloud.ownerUid;
            project.updatedAt = cloud.updatedAt;
            if (old == null) {
                project.id = projects.insert(project);
            } else {
                project.id = old.id;
                projects.update(project);
                routes.deleteSegmentsByProjectId(project.id);
                components.deleteComponentsByProjectId(project.id);
                nets.deleteNetsByProjectId(project.id);
            }
            insertContent(project.id, snapshot);
            return true;
        });
    }

    /** Deletes a project that was deleted on another phone; same result as {@link #save}. */
    boolean delete(@NonNull SyncHeader tombstone) {
        return transaction.run(() -> {
            ProjectEntity old =
                    projects.getProjectByCloudId(tombstone.ownerUid, tombstone.cloudId);
            return old != null && mayReplace(old, tombstone) && projects.deleteById(old.id) > 0;
        });
    }

    private boolean mayReplace(@NonNull ProjectEntity old, @NonNull SyncHeader cloud) {
        return !busy.test(old.id) && SyncPlanner.isNewer(cloud,
                new SyncHeader(cloud.cloudId, cloud.ownerUid, old.updatedAt, false));
    }

    private void insertContent(long projectId, @NonNull ProjectSnapshot snapshot) {
        Map<String, Long> netIds = new HashMap<>();
        for (NetEntity net : snapshot.nets) {
            net.projectId = projectId;
            netIds.put(net.name, nets.insertNet(net));
        }
        for (ProjectSnapshot.Part part : snapshot.parts) {
            ComponentInstanceEntity component = part.component;
            component.projectId = projectId;
            component.templateId = templateId(part.templateCode);
            long componentId = components.insertComponent(component);
            List<PinInstanceEntity> pins = new ArrayList<>();
            for (ProjectSnapshot.Pin p : part.pins) {
                p.pin.componentInstanceId = componentId;
                p.pin.netId = p.netName != null ? netIds.get(p.netName) : null;
                pins.add(p.pin);
            }
            components.insertPins(pins);
        }
        List<RouteSegmentEntity> segments = new ArrayList<>();
        for (ProjectSnapshot.Route r : snapshot.routes) {
            r.segment.projectId = projectId;
            r.segment.netId = netIds.get(r.netName);
            segments.add(r.segment);
        }
        routes.insertSegments(segments);
    }

    /** {@code null} for a template this phone does not have; the part has its own size and pins. */
    @Nullable
    private Long templateId(@Nullable String code) {
        ComponentTemplateEntity template = code != null ? templates.getTemplateByCode(code) : null;
        return template != null ? template.id : null;
    }
}
