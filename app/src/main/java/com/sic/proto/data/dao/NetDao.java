package com.sic.proto.data.dao;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;

import com.sic.proto.data.entity.NetEntity;
import com.sic.proto.data.model.NetWithPins;

import java.util.List;

/**
 * Room DAO for managing electrical nets within a project.
 */
@Dao
public interface NetDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    long insertNet(NetEntity net);

    @Update
    int updateNet(NetEntity net);

    @Delete
    int deleteNet(NetEntity net);

    @Query("DELETE FROM nets WHERE id = :netId")
    int deleteNetById(long netId);

    @Query("DELETE FROM nets WHERE project_id = :projectId")
    int deleteNetsByProjectId(long projectId);

    @Query("SELECT * FROM nets WHERE id = :netId LIMIT 1")
    NetEntity getNetById(long netId);

    @Query("SELECT * FROM nets WHERE project_id = :projectId ORDER BY name ASC")
    List<NetEntity> getNetsByProjectId(long projectId);

    @Transaction
    @Query("SELECT * FROM nets WHERE id = :netId LIMIT 1")
    NetWithPins getNetWithPinsById(long netId);

    @Transaction
    @Query("SELECT * FROM nets WHERE project_id = :projectId ORDER BY name ASC")
    List<NetWithPins> getNetsWithPinsByProjectId(long projectId);
}
