package com.sic.proto.data.dao;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;

import com.sic.proto.data.entity.ProjectEntity;
import com.sic.proto.data.model.ProjectWithDetails;

import java.util.List;

/**
 * Room DAO for CRUD operations and full aggregate queries on {@link ProjectEntity}.
 */
@Dao
public interface ProjectDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    long insert(ProjectEntity project);

    @Update
    int update(ProjectEntity project);

    @Delete
    int delete(ProjectEntity project);

    @Query("DELETE FROM projects WHERE id = :projectId")
    int deleteById(long projectId);

    /** Projects of one account; the projects of other accounts on this phone stay hidden. */
    @Query("SELECT * FROM projects WHERE owner_uid = :ownerUid ORDER BY updated_at DESC, id DESC")
    List<ProjectEntity> getProjectsByOwner(String ownerUid);

    @Query("SELECT * FROM projects WHERE owner_uid = :ownerUid AND cloud_id = :cloudId LIMIT 1")
    ProjectEntity getProjectByCloudId(String ownerUid, String cloudId);

    /** Projects saved before accounts existed. */
    @Query("SELECT id FROM projects WHERE owner_uid IS NULL")
    List<Long> getUnownedProjectIds();

    /** Gives an unowned project to an account; does nothing if it already has an owner. */
    @Query("UPDATE projects SET owner_uid = :ownerUid, cloud_id = COALESCE(cloud_id, :cloudId) "
            + "WHERE id = :projectId AND owner_uid IS NULL")
    int claimProject(long projectId, String ownerUid, String cloudId);

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    ProjectEntity getProjectById(long projectId);

    @Transaction
    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    ProjectWithDetails getProjectWithDetails(long projectId);

    /**
     * Marks the project as changed. The time always grows, even if the clock of this phone is
     * behind the phone that saved the project last: sync keeps the version with the later time.
     */
    @Query("UPDATE projects SET updated_at = MAX(:updatedAt, updated_at + 1) WHERE id = :projectId")
    int touchUpdatedAt(long projectId, long updatedAt);
}
