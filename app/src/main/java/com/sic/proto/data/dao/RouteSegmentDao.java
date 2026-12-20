package com.sic.proto.data.dao;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.sic.proto.data.entity.RouteSegmentEntity;

import java.util.List;

/**
 * Room DAO for storing and querying routed trace, wire, and jumper segments.
 */
@Dao
public interface RouteSegmentDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    long insertSegment(RouteSegmentEntity segment);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    List<Long> insertSegments(List<RouteSegmentEntity> segments);

    @Update
    int updateSegment(RouteSegmentEntity segment);

    @Query("UPDATE route_segments SET is_completed = :completed WHERE id = :segmentId")
    int setSegmentCompleted(long segmentId, boolean completed);

    @Delete
    int deleteSegment(RouteSegmentEntity segment);

    @Query("DELETE FROM route_segments WHERE project_id = :projectId")
    int deleteSegmentsByProjectId(long projectId);

    @Query("DELETE FROM route_segments WHERE net_id = :netId")
    int deleteSegmentsByNetId(long netId);

    @Query("SELECT * FROM route_segments WHERE project_id = :projectId ORDER BY net_id ASC, id ASC")
    List<RouteSegmentEntity> getSegmentsByProjectId(long projectId);

    @Query("SELECT * FROM route_segments WHERE net_id = :netId ORDER BY id ASC")
    List<RouteSegmentEntity> getSegmentsByNetId(long netId);
}
