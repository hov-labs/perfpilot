package com.sic.proto.data.db;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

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
import com.sic.proto.data.seed.DatabaseSeeder;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Primary Room database storing board layout projects, component library templates, placed
 * component instances, electrical nets, pin assignments, and routed segments.
 */
@Database(
        entities = {
                ProjectEntity.class,
                ComponentTemplateEntity.class,
                TemplatePinEntity.class,
                ComponentInstanceEntity.class,
                NetEntity.class,
                PinInstanceEntity.class,
                RouteSegmentEntity.class
        },
        version = 3,
        exportSchema = true
)
@TypeConverters({BoardConverters.class})
public abstract class AppDatabase extends RoomDatabase {
    private static final String DATABASE_NAME = "proto_board_layout.db";
    private static final int NUMBER_OF_THREADS = 4;

    /** v3 (ADR-013): cloud id and owner account of a project. Existing projects stay. */
    static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE projects ADD COLUMN cloud_id TEXT");
            db.execSQL("ALTER TABLE projects ADD COLUMN owner_uid TEXT");
        }
    };

    /** Shared background executor for asynchronous Room reads and writes. */
    public static final ExecutorService DATABASE_EXECUTOR =
            Executors.newFixedThreadPool(NUMBER_OF_THREADS);

    private static volatile AppDatabase instance;

    public abstract ProjectDao projectDao();

    public abstract ComponentTemplateDao componentTemplateDao();

    public abstract ComponentInstanceDao componentInstanceDao();

    public abstract NetDao netDao();

    public abstract RouteSegmentDao routeSegmentDao();

    /**
     * Returns the application-wide singleton {@link AppDatabase} instance, triggering idempotent
     * built-in component seeding on a background thread when the database is created or opened.
     *
     * @param context Android context (application context is retained)
     * @return singleton database instance
     */
    @NonNull
    public static AppDatabase getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    final Context appContext = context.getApplicationContext();
                    instance = Room.databaseBuilder(
                                    appContext,
                                    AppDatabase.class,
                                    DATABASE_NAME)
                            .addMigrations(MIGRATION_2_3)
                            // Only the early test schema v1 may be recreated. From v2 on a
                            // missing migration is an error, never a reason to erase projects.
                            .fallbackToDestructiveMigrationFrom(true, 1)
                            .addCallback(new RoomDatabase.Callback() {
                                @Override
                                public void onCreate(@NonNull SupportSQLiteDatabase db) {
                                    super.onCreate(db);
                                    DATABASE_EXECUTOR.execute(() -> {
                                        AppDatabase database = instance;
                                        if (database != null) {
                                            DatabaseSeeder.seedBuiltInTemplates(database);
                                        }
                                    });
                                }

                                @Override
                                public void onOpen(@NonNull SupportSQLiteDatabase db) {
                                    super.onOpen(db);
                                    DATABASE_EXECUTOR.execute(() -> {
                                        AppDatabase database = instance;
                                        if (database != null) {
                                            DatabaseSeeder.seedBuiltInTemplates(database);
                                        }
                                    });
                                }
                            })
                            .build();
                }
            }
        }
        return instance;
    }
}
