package com.sic.proto.domain.sync;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.entity.ComponentInstanceEntity;
import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.entity.PinInstanceEntity;
import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.entity.RouteSegmentEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * A whole project without database ids, ready to be inserted on any phone. Parts name their
 * template by its code, pins and routes name their net; ids of the entities inside are {@code 0}.
 */
public final class ProjectSnapshot {

    public static final class Part {
        /** {@code null} if the template was deleted; the part keeps its own size and pins. */
        @Nullable
        public final String templateCode;
        @NonNull
        public final ComponentInstanceEntity component;
        public final List<Pin> pins = new ArrayList<>();

        Part(@Nullable String templateCode, @NonNull ComponentInstanceEntity component) {
            this.templateCode = templateCode;
            this.component = component;
        }
    }

    public static final class Pin {
        @NonNull
        public final PinInstanceEntity pin;
        /** {@code null} for a pin that is not connected. */
        @Nullable
        public final String netName;

        Pin(@NonNull PinInstanceEntity pin, @Nullable String netName) {
            this.pin = pin;
            this.netName = netName;
        }
    }

    public static final class Route {
        @NonNull
        public final RouteSegmentEntity segment;
        @NonNull
        public final String netName;

        Route(@NonNull RouteSegmentEntity segment, @NonNull String netName) {
            this.segment = segment;
            this.netName = netName;
        }
    }

    /** Without {@code cloudId} and {@code ownerUid}: they are the address of the document. */
    @NonNull
    public final ProjectEntity project;
    public final List<Part> parts = new ArrayList<>();
    public final List<NetEntity> nets = new ArrayList<>();
    public final List<Route> routes = new ArrayList<>();

    ProjectSnapshot(@NonNull ProjectEntity project) {
        this.project = project;
    }
}
