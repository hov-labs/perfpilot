package com.sic.proto.data.repository;

import android.content.Context;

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
import com.sic.proto.data.entity.TemplatePinEntity;
import com.sic.proto.data.model.BoardGeometry;
import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.ComponentWithPins;
import com.sic.proto.data.model.IntPoint;
import com.sic.proto.data.model.IntRect;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.NetWithPins;
import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.data.model.SchematicImport;
import com.sic.proto.data.model.TemplateWithPins;
import com.sic.proto.data.seed.DatabaseSeeder;
import com.sic.proto.data.sync.CloudProjectSync;
import com.sic.proto.data.sync.CurrentAccount;
import com.sic.proto.data.sync.ProjectSyncStore;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.function.Supplier;

/**
 * Facade over Room DAOs providing validated synchronous and asynchronous data access on a
 * background {@link ExecutorService}.
 */
public class ProtoRepository {
    @Nullable
    private final AppDatabase database;
    @NonNull
    private final ExecutorService executor;
    @NonNull
    private final ProjectDao projectDao;
    @NonNull
    private final ComponentTemplateDao templateDao;
    @NonNull
    private final ComponentInstanceDao componentDao;
    @NonNull
    private final NetDao netDao;
    @NonNull
    private final RouteSegmentDao routeSegmentDao;
    /** Firebase {@code uid} of the current account, {@code null} without one. */
    @NonNull
    private final Supplier<String> account;
    @Nullable
    private final ProjectChangeListener changes;

    /**
     * Creates a repository of the current account's projects backed by the singleton
     * {@link AppDatabase}. Changes are sent to the cloud in the background (ADR-013).
     *
     * @param context Android context
     */
    public ProtoRepository(@NonNull Context context) {
        this(AppDatabase.getInstance(context), AppDatabase.DATABASE_EXECUTOR,
                CurrentAccount::uid, CloudProjectSync.getInstance(context));
    }

    /**
     * Creates a repository with explicit database and executor dependencies (useful for testing).
     *
     * @param database Room database instance
     * @param executor background executor service
     */
    public ProtoRepository(@NonNull AppDatabase database, @NonNull ExecutorService executor) {
        this(database, executor, () -> null, null);
    }

    private ProtoRepository(@NonNull AppDatabase database, @NonNull ExecutorService executor,
            @NonNull Supplier<String> account, @Nullable ProjectChangeListener changes) {
        this(
                database,
                executor,
                database.projectDao(),
                database.componentTemplateDao(),
                database.componentInstanceDao(),
                database.netDao(),
                database.routeSegmentDao(),
                account,
                changes);
    }

    /**
     * Package-private constructor allowing JVM unit tests to inject in-memory DAO fakes.
     */
    ProtoRepository(
            @Nullable AppDatabase database,
            @NonNull ExecutorService executor,
            @NonNull ProjectDao projectDao,
            @NonNull ComponentTemplateDao templateDao,
            @NonNull ComponentInstanceDao componentDao,
            @NonNull NetDao netDao,
            @NonNull RouteSegmentDao routeSegmentDao) {
        this(database, executor, projectDao, templateDao, componentDao, netDao, routeSegmentDao,
                () -> null, null);
    }

    ProtoRepository(
            @Nullable AppDatabase database,
            @NonNull ExecutorService executor,
            @NonNull ProjectDao projectDao,
            @NonNull ComponentTemplateDao templateDao,
            @NonNull ComponentInstanceDao componentDao,
            @NonNull NetDao netDao,
            @NonNull RouteSegmentDao routeSegmentDao,
            @NonNull Supplier<String> account,
            @Nullable ProjectChangeListener changes) {
        this.database = database;
        this.executor = executor;
        this.projectDao = projectDao;
        this.templateDao = templateDao;
        this.componentDao = componentDao;
        this.netDao = netDao;
        this.routeSegmentDao = routeSegmentDao;
        this.account = account;
        this.changes = changes;
    }

    // -------------------------------------------------------------------------
    // Seeding & Templates
    // -------------------------------------------------------------------------

    /**
     * Ensures all built-in templates are present in the database (idempotent).
     */
    public int ensureBuiltInTemplatesSeededSync() {
        return database != null
                ? DatabaseSeeder.seedBuiltInTemplates(database)
                : DatabaseSeeder.seedBuiltInTemplates(templateDao);
    }

    public void ensureBuiltInTemplatesSeeded(@Nullable DataCallback<Integer> callback) {
        runAsync(this::ensureBuiltInTemplatesSeededSync, callback);
    }

    @NonNull
    public List<TemplateWithPins> getAllTemplatesWithPinsSync() {
        List<TemplateWithPins> result = templateDao.getAllTemplatesWithPins();
        return result != null ? result : Collections.emptyList();
    }

    public void getAllTemplatesWithPins(@Nullable DataCallback<List<TemplateWithPins>> callback) {
        runAsync(this::getAllTemplatesWithPinsSync, callback);
    }

    @NonNull
    public List<TemplateWithPins> getTemplatesWithPinsByCategorySync(
            @NonNull ComponentCategory category) {
        List<TemplateWithPins> result = templateDao.getTemplatesWithPinsByCategory(category);
        return result != null ? result : Collections.emptyList();
    }

    public void getTemplatesWithPinsByCategory(
            @NonNull ComponentCategory category,
            @Nullable DataCallback<List<TemplateWithPins>> callback) {
        runAsync(() -> getTemplatesWithPinsByCategorySync(category), callback);
    }

    /**
     * Inserts a custom component template together with its pins inside a single transaction.
     */
    public long createCustomTemplateSync(
            @NonNull ComponentTemplateEntity template,
            @NonNull List<TemplatePinEntity> pins) {
        template.isCustom = true;
        return database.runInTransaction(() -> {
            long templateId = templateDao.insertTemplate(template);
            if (templateId <= 0L) {
                throw new IllegalArgumentException(
                        "Template with code already exists: " + template.code);
            }
            if (!pins.isEmpty()) {
                List<TemplatePinEntity> normalizedPins = new ArrayList<>(pins.size());
                for (TemplatePinEntity pin : pins) {
                    normalizedPins.add(new TemplatePinEntity(
                            templateId,
                            pin.pinNumber,
                            pin.pinName,
                            pin.dxUnits,
                            pin.dyUnits,
                            pin.role));
                }
                templateDao.insertPins(normalizedPins);
            }
            return templateId;
        });
    }

    public void createCustomTemplate(
            @NonNull ComponentTemplateEntity template,
            @NonNull List<TemplatePinEntity> pins,
            @Nullable DataCallback<Long> callback) {
        runAsync(() -> createCustomTemplateSync(template, pins), callback);
    }

    // -------------------------------------------------------------------------
    // Projects
    // -------------------------------------------------------------------------

    /**
     * Validates board dimensions and creates a new project.
     */
    public long createProjectSync(
            @NonNull String name,
            @NonNull BoardType boardType,
            int boardWidthUnits,
            int boardHeightUnits,
            int gridStepUnits) {
        String trimmedName = name.trim();
        if (trimmedName.isEmpty()) {
            throw new IllegalArgumentException("Project name must not be empty");
        }
        BoardGeometry.validateBoardDimensions(boardWidthUnits, boardHeightUnits, gridStepUnits);
        long now = System.currentTimeMillis();
        ProjectEntity project = new ProjectEntity(
                trimmedName,
                boardType,
                boardWidthUnits,
                boardHeightUnits,
                gridStepUnits,
                now,
                now);
        project.ownerUid = account.get();
        project.cloudId = UUID.randomUUID().toString();
        long projectId = projectDao.insert(project);
        if (changes != null) {
            changes.onProjectChanged(projectId);
        }
        return projectId;
    }

    public void createProject(
            @NonNull String name,
            @NonNull BoardType boardType,
            int boardWidthUnits,
            int boardHeightUnits,
            int gridStepUnits,
            @Nullable DataCallback<Long> callback) {
        runAsync(() -> createProjectSync(
                name, boardType, boardWidthUnits, boardHeightUnits, gridStepUnits), callback);
    }

    /**
     * Projects of the current account; none without one. Projects saved before accounts existed
     * become its own first.
     */
    @NonNull
    public List<ProjectEntity> getAllProjectsSync() {
        String uid = account.get();
        if (uid == null) {
            return Collections.emptyList();
        }
        ProjectSyncStore.claimUnowned(projectDao, uid);
        List<ProjectEntity> result = projectDao.getProjectsByOwner(uid);
        return result != null ? result : Collections.emptyList();
    }

    public void getAllProjects(@Nullable DataCallback<List<ProjectEntity>> callback) {
        runAsync(this::getAllProjectsSync, callback);
    }

    /** {@code null} if there is no such project or it belongs to another account. */
    @Nullable
    public ProjectWithDetails getProjectWithDetailsSync(long projectId) {
        ProjectWithDetails details = projectDao.getProjectWithDetails(projectId);
        String owner = details != null && details.project != null ? details.project.ownerUid : null;
        return owner == null || owner.equals(account.get()) ? details : null;
    }

    public void getProjectWithDetails(
            long projectId, @Nullable DataCallback<ProjectWithDetails> callback) {
        runAsync(() -> getProjectWithDetailsSync(projectId), callback);
    }

    public int deleteProjectSync(long projectId) {
        ProjectEntity project = projectDao.getProjectById(projectId);
        if (changes != null && project != null
                && project.ownerUid != null && project.cloudId != null) {
            // Later than the last change even if the clock of this phone is behind.
            changes.onProjectDeleting(project.ownerUid, project.cloudId,
                    Math.max(System.currentTimeMillis(), project.updatedAt + 1));
        }
        return projectDao.deleteById(projectId);
    }

    public void deleteProject(long projectId, @Nullable DataCallback<Integer> callback) {
        runAsync(() -> deleteProjectSync(projectId), callback);
    }

    // -------------------------------------------------------------------------
    // Components & Pins
    // -------------------------------------------------------------------------

    /**
     * Instantiates a component from a template and copies all its pins into {@code pin_instances}
     * inside a single transaction.
     */
    public long addComponentFromTemplateSync(
            long projectId,
            long templateId,
            @NonNull String designator,
            @NonNull String valueLabel,
            int xUnits,
            int yUnits,
            int rotationDeg) {
        int normalizedRotation = BoardGeometry.normalizeRotationDeg(rotationDeg);
        return callInTransaction(() -> {
            TemplateWithPins templateWithPins = templateDao.getTemplateWithPinsById(templateId);
            if (templateWithPins == null || templateWithPins.template == null) {
                throw new IllegalArgumentException("Component template not found: " + templateId);
            }
            ComponentTemplateEntity tmpl = templateWithPins.template;
            ComponentInstanceEntity component = new ComponentInstanceEntity(
                    projectId,
                    tmpl.id,
                    designator,
                    valueLabel,
                    tmpl.widthUnits,
                    tmpl.heightUnits,
                    tmpl.bodyHeightUnits,
                    xUnits,
                    yUnits,
                    normalizedRotation,
                    false,
                    false,
                    tmpl.defaultVoltageMaxV,
                    tmpl.defaultPowerMaxW,
                    0.0,
                    0,
                    false);
            long componentId = componentDao.insertComponent(component);

            List<TemplatePinEntity> templatePins = templateWithPins.getPins();
            if (!templatePins.isEmpty()) {
                List<PinInstanceEntity> pinInstances = new ArrayList<>(templatePins.size());
                for (TemplatePinEntity tp : templatePins) {
                    pinInstances.add(new PinInstanceEntity(
                            componentId,
                            tp.pinNumber,
                            tp.pinName,
                            tp.dxUnits,
                            tp.dyUnits,
                            tp.role,
                            null));
                }
                componentDao.insertPins(pinInstances);
            }
            touch(projectId);
            return componentId;
        });
    }

    public void addComponentFromTemplate(
            long projectId,
            long templateId,
            @NonNull String designator,
            @NonNull String valueLabel,
            int xUnits,
            int yUnits,
            int rotationDeg,
            @Nullable DataCallback<Long> callback) {
        runAsync(() -> addComponentFromTemplateSync(
                projectId, templateId, designator, valueLabel, xUnits, yUnits, rotationDeg),
                callback);
    }

    /**
     * Adds a component from a template to a project with the electrical parameters entered by the
     * user (TASK-003). The component is created unplaced at {@code (0, 0)}, rotation {@code 0},
     * and all template pins are copied, in one transaction.
     *
     * @throws IllegalArgumentException if the designator is empty or already used in the project,
     *                                  a parameter is negative, or the template does not exist
     */
    public long addComponentToProjectSync(
            long projectId,
            long templateId,
            @NonNull String designator,
            @NonNull String valueLabel,
            double ratedVoltageV,
            double ratedPowerW,
            double expectedCurrentMa) {
        String trimmedDesignator = designator.trim();
        validateComponentParams(trimmedDesignator, ratedVoltageV, ratedPowerW, expectedCurrentMa);
        return callInTransaction(() -> {
            ensureDesignatorFree(projectId, trimmedDesignator, 0L);
            long componentId = addComponentFromTemplateSync(
                    projectId, templateId, trimmedDesignator, valueLabel.trim(), 0, 0, 0);
            ComponentInstanceEntity component = componentDao.getComponentById(componentId);
            component.ratedVoltageV = ratedVoltageV;
            component.ratedPowerW = ratedPowerW;
            component.expectedCurrentMa = expectedCurrentMa;
            componentDao.updateComponent(component);
            return componentId;
        });
    }

    public void addComponentToProject(
            long projectId,
            long templateId,
            @NonNull String designator,
            @NonNull String valueLabel,
            double ratedVoltageV,
            double ratedPowerW,
            double expectedCurrentMa,
            @Nullable DataCallback<Long> callback) {
        runAsync(() -> addComponentToProjectSync(projectId, templateId, designator, valueLabel,
                ratedVoltageV, ratedPowerW, expectedCurrentMa), callback);
    }

    /**
     * Updates designator, value label and electrical parameters of a component (placement is not
     * touched).
     *
     * @throws IllegalArgumentException on invalid input, duplicate designator or missing component
     */
    public void updateComponentDetailsSync(
            long componentId,
            @NonNull String designator,
            @NonNull String valueLabel,
            double ratedVoltageV,
            double ratedPowerW,
            double expectedCurrentMa) {
        String trimmedDesignator = designator.trim();
        validateComponentParams(trimmedDesignator, ratedVoltageV, ratedPowerW, expectedCurrentMa);
        runInTransaction(() -> {
            ComponentInstanceEntity component = componentDao.getComponentById(componentId);
            if (component == null) {
                throw new IllegalArgumentException("Component not found: " + componentId);
            }
            ensureDesignatorFree(component.projectId, trimmedDesignator, componentId);
            component.designator = trimmedDesignator;
            component.valueLabel = valueLabel.trim();
            component.ratedVoltageV = ratedVoltageV;
            component.ratedPowerW = ratedPowerW;
            component.expectedCurrentMa = expectedCurrentMa;
            componentDao.updateComponent(component);
            touch(component.projectId);
        });
    }

    public void updateComponentDetails(
            long componentId,
            @NonNull String designator,
            @NonNull String valueLabel,
            double ratedVoltageV,
            double ratedPowerW,
            double expectedCurrentMa,
            @Nullable DataCallback<Void> callback) {
        runAsync(() -> {
            updateComponentDetailsSync(componentId, designator, valueLabel,
                    ratedVoltageV, ratedPowerW, expectedCurrentMa);
            return null;
        }, callback);
    }

    /** Deletes a component; its pins are removed by the {@code CASCADE} foreign key. */
    public int deleteComponentSync(long componentId) {
        return callInTransaction(() -> {
            ComponentInstanceEntity component = componentDao.getComponentById(componentId);
            if (component == null) {
                return 0;
            }
            int deleted = componentDao.deleteComponentById(componentId);
            routeSegmentDao.deleteSegmentsByProjectId(component.projectId);
            touch(component.projectId);
            return deleted;
        });
    }

    public void deleteComponent(long componentId, @Nullable DataCallback<Integer> callback) {
        runAsync(() -> deleteComponentSync(componentId), callback);
    }

    private static void validateComponentParams(
            @NonNull String designator, double voltage, double power, double currentMa) {
        if (designator.isEmpty()) {
            throw new IllegalArgumentException("Designator must not be empty");
        }
        if (!(voltage >= 0) || !(power >= 0) || !(currentMa >= 0)
                || Double.isInfinite(voltage) || Double.isInfinite(power)
                || Double.isInfinite(currentMa)) {
            throw new IllegalArgumentException("Component parameters must be finite and >= 0");
        }
    }

    private void ensureDesignatorFree(long projectId, @NonNull String designator, long selfId) {
        List<ComponentInstanceEntity> components = componentDao.getComponentsByProjectId(projectId);
        if (components == null) {
            return;
        }
        for (ComponentInstanceEntity c : components) {
            if (c.id != selfId && c.designator.trim().equalsIgnoreCase(designator)) {
                throw new DuplicateNameException("Designator already used: " + designator);
            }
        }
    }

    /**
     * Updates placement coordinates, normalized rotation, lock flag, and placed state of a component.
     *
     * <p>When {@code isPlaced} is {@code true}, validates that every rotated pin lies within the
     * project's board dimensions ({@link BoardGeometry#isPointInsideBoard}) and that the full
     * component bounding box lies within the board ({@link BoardGeometry#isRectInsideBoard}).
     *
     * @throws IllegalArgumentException if rotation is invalid, component/project is missing,
     *                                  or placed component/pins exceed board bounds
     */
    public void updateComponentPlacementSync(
            long componentId,
            int xUnits,
            int yUnits,
            int rotationDeg,
            boolean isLocked,
            boolean isPlaced) {
        int normalizedRotation = BoardGeometry.normalizeRotationDeg(rotationDeg);
        runInTransaction(() -> {
            ComponentInstanceEntity component = componentDao.getComponentById(componentId);
            if (component == null) {
                throw new IllegalArgumentException("Component instance not found: " + componentId);
            }
            if (isPlaced) {
                ProjectEntity project = projectDao.getProjectById(component.projectId);
                if (project == null) {
                    throw new IllegalArgumentException(
                            "Project not found for component: " + component.projectId);
                }
                List<PinInstanceEntity> pins = componentDao.getPinsByComponentId(componentId);
                validatePlacedComponentBounds(
                        project, component, pins, xUnits, yUnits, normalizedRotation);
            }
            boolean geometryChanged = component.xUnits != xUnits
                    || component.yUnits != yUnits
                    || component.rotationDeg != normalizedRotation
                    || component.isPlaced != isPlaced;
            component.xUnits = xUnits;
            component.yUnits = yUnits;
            component.rotationDeg = normalizedRotation;
            component.isLocked = isLocked;
            component.isPlaced = isPlaced;
            componentDao.updateComponent(component);
            if (geometryChanged) {
                routeSegmentDao.deleteSegmentsByProjectId(component.projectId);
            }
            touch(component.projectId);
        });
    }

    /** One placement change for {@link #updatePlacementsSync(List)}. */
    public static final class PlacementUpdate {
        public final long componentId;
        public final int xUnits;
        public final int yUnits;
        public final int rotationDeg;
        public final boolean isLocked;
        public final boolean isPlaced;

        public PlacementUpdate(long componentId, int xUnits, int yUnits, int rotationDeg,
                boolean isLocked, boolean isPlaced) {
            this.componentId = componentId;
            this.xUnits = xUnits;
            this.yUnits = yUnits;
            this.rotationDeg = rotationDeg;
            this.isLocked = isLocked;
            this.isPlaced = isPlaced;
        }
    }

    /**
     * Applies several placement changes atomically (e.g. "place all"): every update is validated
     * like {@link #updateComponentPlacementSync}; if one fails, none is saved.
     */
    public void updatePlacementsSync(@NonNull List<PlacementUpdate> updates) {
        runInTransaction(() -> {
            for (PlacementUpdate u : updates) {
                updateComponentPlacementSync(u.componentId, u.xUnits, u.yUnits, u.rotationDeg,
                        u.isLocked, u.isPlaced);
            }
        });
    }

    public void updatePlacements(
            @NonNull List<PlacementUpdate> updates, @Nullable DataCallback<Void> callback) {
        List<PlacementUpdate> copy = new ArrayList<>(updates);
        runAsync(() -> {
            updatePlacementsSync(copy);
            return null;
        }, callback);
    }

    /**
     * Validates that all rotated pins and the computed component bounding box lie within board
     * bounds when a component is marked as placed.
     */
    static void validatePlacedComponentBounds(
            @NonNull ProjectEntity project,
            @NonNull ComponentInstanceEntity component,
            @Nullable List<PinInstanceEntity> pins,
            int xUnits,
            int yUnits,
            int normalizedRotation) {
        List<IntPoint> localPinOffsets = new ArrayList<>();
        if (pins != null) {
            for (PinInstanceEntity pin : pins) {
                IntPoint absPin = BoardGeometry.toBoardPinPosition(
                        xUnits, yUnits, pin.dxUnits, pin.dyUnits, normalizedRotation);
                if (!BoardGeometry.isPointInsideBoard(
                        absPin.xUnits, absPin.yUnits,
                        project.boardWidthUnits, project.boardHeightUnits)) {
                    throw new IllegalArgumentException(
                            "Pin #" + pin.pinNumber + " (" + pin.pinName + ") at " + absPin
                                    + " is outside board bounds "
                                    + project.boardWidthUnits + "x" + project.boardHeightUnits);
                }
                localPinOffsets.add(new IntPoint(pin.dxUnits, pin.dyUnits));
            }
        }
        IntRect bounds = BoardGeometry.getComponentBounds(
                xUnits,
                yUnits,
                component.widthUnits,
                component.heightUnits,
                normalizedRotation,
                localPinOffsets);
        if (!BoardGeometry.isRectInsideBoard(
                bounds, project.boardWidthUnits, project.boardHeightUnits)) {
            throw new IllegalArgumentException(
                    "Component " + component.designator + " bounds " + bounds
                            + " exceed board bounds "
                            + project.boardWidthUnits + "x" + project.boardHeightUnits);
        }
    }

    public void updateComponentPlacement(
            long componentId,
            int xUnits,
            int yUnits,
            int rotationDeg,
            boolean isLocked,
            boolean isPlaced,
            @Nullable DataCallback<Void> callback) {
        runAsync(() -> {
            updateComponentPlacementSync(
                    componentId, xUnits, yUnits, rotationDeg, isLocked, isPlaced);
            return null;
        }, callback);
    }

    @NonNull
    public List<ComponentWithPins> getComponentsWithPinsSync(long projectId) {
        List<ComponentWithPins> result = componentDao.getComponentsWithPinsByProjectId(projectId);
        return result != null ? result : Collections.emptyList();
    }

    public void getComponentsWithPins(
            long projectId, @Nullable DataCallback<List<ComponentWithPins>> callback) {
        runAsync(() -> getComponentsWithPinsSync(projectId), callback);
    }

    // -------------------------------------------------------------------------
    // Nets & Pin Connections
    // -------------------------------------------------------------------------

    public long createNetSync(
            long projectId,
            @NonNull String name,
            @NonNull NetType netType,
            double expectedCurrentMa) {
        String trimmedName = name.trim();
        validateNetParams(trimmedName, expectedCurrentMa);
        return callInTransaction(() -> {
            ensureNetNameFree(projectId, trimmedName, 0L);
            long netId = netDao.insertNet(
                    new NetEntity(projectId, trimmedName, netType, expectedCurrentMa));
            touch(projectId);
            return netId;
        });
    }

    public void createNet(
            long projectId,
            @NonNull String name,
            @NonNull NetType netType,
            double expectedCurrentMa,
            @Nullable DataCallback<Long> callback) {
        runAsync(() -> createNetSync(projectId, name, netType, expectedCurrentMa), callback);
    }

    public int assignPinToNetSync(long pinId, @Nullable Long netId) {
        return componentDao.assignPinToNet(pinId, netId);
    }

    public void assignPinToNet(
            long pinId, @Nullable Long netId, @Nullable DataCallback<Integer> callback) {
        runAsync(() -> assignPinToNetSync(pinId, netId), callback);
    }

    @NonNull
    public List<NetWithPins> getNetsWithPinsSync(long projectId) {
        List<NetWithPins> result = netDao.getNetsWithPinsByProjectId(projectId);
        return result != null ? result : Collections.emptyList();
    }

    public void getNetsWithPins(
            long projectId, @Nullable DataCallback<List<NetWithPins>> callback) {
        runAsync(() -> getNetsWithPinsSync(projectId), callback);
    }

    /** Deletes a net; pins that were in it get {@code net_id = NULL} ({@code SET_NULL}). */
    public int deleteNetSync(long netId) {
        return callInTransaction(() -> {
            NetEntity net = netDao.getNetById(netId);
            if (net == null) {
                return 0;
            }
            int deleted = netDao.deleteNetById(netId);
            routeSegmentDao.deleteSegmentsByProjectId(net.projectId);
            touch(net.projectId);
            return deleted;
        });
    }

    public void deleteNet(long netId, @Nullable DataCallback<Integer> callback) {
        runAsync(() -> deleteNetSync(netId), callback);
    }

    /**
     * Renames a net and changes its type and expected current.
     *
     * @throws IllegalArgumentException on empty / duplicate name, negative current or missing net
     */
    public void updateNetSync(
            long netId, @NonNull String name, @NonNull NetType netType, double expectedCurrentMa) {
        String trimmedName = name.trim();
        validateNetParams(trimmedName, expectedCurrentMa);
        runInTransaction(() -> {
            NetEntity net = netDao.getNetById(netId);
            if (net == null) {
                throw new IllegalArgumentException("Net not found: " + netId);
            }
            ensureNetNameFree(net.projectId, trimmedName, netId);
            net.name = trimmedName;
            net.netType = netType;
            net.expectedCurrentMa = expectedCurrentMa;
            netDao.updateNet(net);
            touch(net.projectId);
        });
    }

    public void updateNet(
            long netId,
            @NonNull String name,
            @NonNull NetType netType,
            double expectedCurrentMa,
            @Nullable DataCallback<Void> callback) {
        runAsync(() -> {
            updateNetSync(netId, name, netType, expectedCurrentMa);
            return null;
        }, callback);
    }

    /**
     * Makes {@code pinIds} exactly the set of pins connected to the net, in one transaction: pins
     * of the net that are not in the set are disconnected, pins in the set are (re)assigned to it
     * even if they belonged to another net.
     */
    public void setNetPinsSync(long netId, @NonNull Collection<Long> pinIds) {
        runInTransaction(() -> {
            NetWithPins current = netDao.getNetWithPinsById(netId);
            if (current == null || current.net == null) {
                throw new IllegalArgumentException("Net not found: " + netId);
            }
            Set<Long> wanted = new HashSet<>(pinIds);
            for (PinInstanceEntity pin : current.getPins()) {
                if (!wanted.contains(pin.id)) {
                    componentDao.assignPinToNet(pin.id, null);
                }
            }
            for (Long pinId : wanted) {
                componentDao.assignPinToNet(pinId, netId);
            }
            routeSegmentDao.deleteSegmentsByProjectId(current.net.projectId);
            touch(current.net.projectId);
        });
    }

    public void setNetPins(
            long netId, @NonNull Collection<Long> pinIds, @Nullable DataCallback<Void> callback) {
        List<Long> copy = new ArrayList<>(pinIds);
        runAsync(() -> {
            setNetPinsSync(netId, copy);
            return null;
        }, callback);
    }

    private static void validateNetParams(@NonNull String name, double expectedCurrentMa) {
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Net name must not be empty");
        }
        if (!(expectedCurrentMa >= 0) || Double.isInfinite(expectedCurrentMa)) {
            throw new IllegalArgumentException("Net current must be finite and >= 0");
        }
    }

    private void ensureNetNameFree(long projectId, @NonNull String name, long selfId) {
        List<NetEntity> nets = netDao.getNetsByProjectId(projectId);
        if (nets == null) {
            return;
        }
        for (NetEntity n : nets) {
            if (n.id != selfId && n.name.trim().equalsIgnoreCase(name)) {
                throw new DuplicateNameException("Net name already used: " + name);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Schematic import (TASK-013)
    // -------------------------------------------------------------------------

    /**
     * Adds the parts and nets the user confirmed on the import review screen, all or nothing.
     * Taken designators and net names are replaced by free ones ({@link ImportNameResolver}), so
     * importing into a project with parts, or the same schematic twice, never fails on names.
     * Parts are created unplaced; existing parts, nets and routes are not touched.
     *
     * @throws IllegalArgumentException if the project or a template is missing, or a part, net or
     *                                  pin is invalid; nothing is saved then
     */
    @NonNull
    public SchematicImport.Result importSchematicSync(
            long projectId, @NonNull SchematicImport schematic) {
        return callInTransaction(() -> {
            if (projectDao.getProjectById(projectId) == null) {
                throw new IllegalArgumentException("Project not found: " + projectId);
            }
            ensureBuiltInTemplatesSeededSync();

            List<String> wantedParts = new ArrayList<>();
            for (SchematicImport.Part p : schematic.parts) {
                wantedParts.add(p.designator);
            }
            List<String> takenParts = new ArrayList<>();
            for (ComponentInstanceEntity c : componentDao.getComponentsByProjectId(projectId)) {
                takenParts.add(c.designator);
            }
            List<String> partNames = ImportNameResolver.designators(wantedParts, takenParts);
            List<Map<Integer, Long>> pinIds = new ArrayList<>();
            int renamed = 0;
            for (int i = 0; i < schematic.parts.size(); i++) {
                SchematicImport.Part p = schematic.parts.get(i);
                renamed += partNames.get(i).equals(p.designator.trim()) ? 0 : 1;
                pinIds.add(importPart(projectId, p, partNames.get(i)));
            }

            List<String> wantedNets = new ArrayList<>();
            for (SchematicImport.Net n : schematic.nets) {
                wantedNets.add(n.name);
            }
            List<String> takenNets = new ArrayList<>();
            for (NetEntity n : netDao.getNetsByProjectId(projectId)) {
                takenNets.add(n.name);
            }
            List<String> netNames = ImportNameResolver.netNames(wantedNets, takenNets);
            for (int i = 0; i < schematic.nets.size(); i++) {
                SchematicImport.Net n = schematic.nets.get(i);
                renamed += netNames.get(i).equals(n.name.trim()) ? 0 : 1;
                long netId = createNetSync(projectId, netNames.get(i), n.type, 0);
                for (SchematicImport.Pin pin : n.pins) {
                    Long pinId = pin.partIndex >= 0 && pin.partIndex < pinIds.size()
                            ? pinIds.get(pin.partIndex).get(pin.pinNumber) : null;
                    if (pinId == null) {
                        throw new IllegalArgumentException("No pin " + pin.pinNumber
                                + " on part #" + pin.partIndex + " for net " + n.name);
                    }
                    componentDao.assignPinToNet(pinId, netId);
                }
            }
            touch(projectId);
            return new SchematicImport.Result(
                    schematic.parts.size(), schematic.nets.size(), renamed);
        });
    }

    public void importSchematic(long projectId, @NonNull SchematicImport schematic,
            @Nullable DataCallback<SchematicImport.Result> callback) {
        runAsync(() -> importSchematicSync(projectId, schematic), callback);
    }

    /** Creates one imported part and returns its pin ids by pin number. */
    @NonNull
    private Map<Integer, Long> importPart(
            long projectId, @NonNull SchematicImport.Part part, @NonNull String designator) {
        ComponentTemplateEntity template = templateDao.getTemplateByCode(part.templateCode);
        if (template == null) {
            throw new IllegalArgumentException("Template not found: " + part.templateCode);
        }
        long componentId = addComponentToProjectSync(projectId, template.id, designator,
                part.valueLabel,
                part.ratedVoltageV != null ? part.ratedVoltageV : template.defaultVoltageMaxV,
                part.ratedPowerW != null ? part.ratedPowerW : template.defaultPowerMaxW,
                part.expectedCurrentMa != null ? part.expectedCurrentMa : 0);
        Map<Integer, Long> ids = new HashMap<>();
        for (PinInstanceEntity pin : componentDao.getPinsByComponentId(componentId)) {
            ids.put(pin.pinNumber, pin.id);
        }
        return ids;
    }

    // -------------------------------------------------------------------------
    // Route Segments
    // -------------------------------------------------------------------------

    /**
     * Atomically replaces all routed segments for a project (e.g. after running auto-routing).
     */
    public void replaceRouteSegmentsSync(
            long projectId, @Nullable List<RouteSegmentEntity> segments) {
        runInTransaction(() -> {
            routeSegmentDao.deleteSegmentsByProjectId(projectId);
            if (segments != null && !segments.isEmpty()) {
                routeSegmentDao.insertSegments(segments);
            }
            touch(projectId);
        });
    }

    public void replaceRouteSegments(
            long projectId,
            @Nullable List<RouteSegmentEntity> segments,
            @Nullable DataCallback<Void> callback) {
        List<RouteSegmentEntity> copy = segments != null ? new ArrayList<>(segments) : null;
        runAsync(() -> {
            replaceRouteSegmentsSync(projectId, copy);
            return null;
        }, callback);
    }

    // -------------------------------------------------------------------------
    // Assembly progress (Screen 8)
    // -------------------------------------------------------------------------

    /** Marks one component as mounted / not mounted ({@code isAssembled}). */
    public void setComponentAssembledSync(long componentId, boolean assembled) {
        runInTransaction(() -> {
            ComponentInstanceEntity component = componentDao.getComponentById(componentId);
            if (component == null) {
                throw new IllegalArgumentException("Component not found: " + componentId);
            }
            if (component.isAssembled != assembled) {
                component.isAssembled = assembled;
                componentDao.updateComponent(component);
                touch(component.projectId);
            }
        });
    }

    public void setComponentAssembled(
            long componentId, boolean assembled, @Nullable DataCallback<Void> callback) {
        runAsync(() -> {
            setComponentAssembledSync(componentId, assembled);
            return null;
        }, callback);
    }

    /** Sets {@code isCompleted} on all given route segments in one transaction. */
    public void setSegmentsCompletedSync(
            long projectId, @NonNull Collection<Long> segmentIds, boolean completed) {
        runInTransaction(() -> {
            for (Long id : segmentIds) {
                if (id != null) {
                    routeSegmentDao.setSegmentCompleted(id, completed);
                }
            }
            touch(projectId);
        });
    }

    public void setSegmentsCompleted(
            long projectId,
            @NonNull Collection<Long> segmentIds,
            boolean completed,
            @Nullable DataCallback<Void> callback) {
        List<Long> copy = new ArrayList<>(segmentIds);
        runAsync(() -> {
            setSegmentsCompletedSync(projectId, copy, completed);
            return null;
        }, callback);
    }

    /** "Reset assembly progress": every component and route segment of the project back to not done. */
    public void resetAssemblyProgressSync(long projectId) {
        runInTransaction(() -> {
            for (ComponentInstanceEntity c : componentDao.getComponentsByProjectId(projectId)) {
                if (c.isAssembled) {
                    c.isAssembled = false;
                    componentDao.updateComponent(c);
                }
            }
            for (RouteSegmentEntity s : routeSegmentDao.getSegmentsByProjectId(projectId)) {
                if (s.isCompleted) {
                    routeSegmentDao.setSegmentCompleted(s.id, false);
                }
            }
            touch(projectId);
        });
    }

    public void resetAssemblyProgress(long projectId, @Nullable DataCallback<Void> callback) {
        runAsync(() -> {
            resetAssemblyProgressSync(projectId);
            return null;
        }, callback);
    }

    // -------------------------------------------------------------------------
    // Internal async helper
    // -------------------------------------------------------------------------

    /** Marks the project as changed and lets the cloud know. */
    private void touch(long projectId) {
        projectDao.touchUpdatedAt(projectId, System.currentTimeMillis());
        if (changes != null) {
            changes.onProjectChanged(projectId);
        }
    }

    private void runInTransaction(@NonNull Runnable body) {
        if (database != null) {
            database.runInTransaction(body);
        } else {
            body.run();
        }
    }

    private <T> T callInTransaction(@NonNull Callable<T> body) {
        if (database != null) {
            return database.runInTransaction(body);
        }
        try {
            return body.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private <T> void runAsync(@NonNull Callable<T> task, @Nullable DataCallback<T> callback) {
        executor.execute(() -> {
            try {
                T result = task.call();
                if (callback != null) {
                    callback.onSuccess(result);
                }
            } catch (Throwable error) {
                if (callback != null) {
                    callback.onError(error);
                }
            }
        });
    }
}
