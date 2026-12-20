package com.sic.proto.data.model;

import androidx.annotation.NonNull;
import androidx.room.Embedded;
import androidx.room.Relation;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;

import java.util.Collections;
import java.util.List;

/**
 * Full project aggregate returned by a single transactional Room query: board configuration,
 * all components with their pins, all nets with their connected pins, and all routed segments.
 */
public class ProjectWithDetails {
    @Embedded
    public ProjectEntity project;

    @Relation(
            entity = ComponentInstanceEntity.class,
            parentColumn = "id",
            entityColumn = "project_id"
    )
    public List<ComponentWithPins> components;

    @Relation(
            entity = NetEntity.class,
            parentColumn = "id",
            entityColumn = "project_id"
    )
    public List<NetWithPins> nets;

    @Relation(
            parentColumn = "id",
            entityColumn = "project_id"
    )
    public List<RouteSegmentEntity> routeSegments;

    /**
     * Returns all components with their pins, never {@code null}.
     */
    @NonNull
    public List<ComponentWithPins> getComponents() {
        return components != null ? components : Collections.emptyList();
    }

    /**
     * Returns all nets with their connected pins, never {@code null}.
     */
    @NonNull
    public List<NetWithPins> getNets() {
        return nets != null ? nets : Collections.emptyList();
    }

    /**
     * Returns all routed trace/wire/jumper segments, never {@code null}.
     */
    @NonNull
    public List<RouteSegmentEntity> getRouteSegments() {
        return routeSegments != null ? routeSegments : Collections.emptyList();
    }
}
