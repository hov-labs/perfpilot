package com.sic.proto.data.db;

import androidx.annotation.Nullable;
import androidx.room.TypeConverter;

import com.sic.proto.data.model.BoardType;
import com.sic.proto.data.model.ComponentCategory;
import com.sic.proto.data.model.NetType;
import com.sic.proto.data.model.PinRole;
import com.sic.proto.data.model.RouteLayer;

/**
 * Room {@link TypeConverter} definitions mapping domain enums to stable SQLite text values.
 */
public final class BoardConverters {
    private BoardConverters() {
        // Utility class for Room converters.
    }

    @TypeConverter
    @Nullable
    public static String fromBoardType(@Nullable BoardType value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    @Nullable
    public static BoardType toBoardType(@Nullable String value) {
        return value != null ? BoardType.valueOf(value) : null;
    }

    @TypeConverter
    @Nullable
    public static String fromComponentCategory(@Nullable ComponentCategory value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    @Nullable
    public static ComponentCategory toComponentCategory(@Nullable String value) {
        return value != null ? ComponentCategory.valueOf(value) : null;
    }

    @TypeConverter
    @Nullable
    public static String fromPinRole(@Nullable PinRole value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    @Nullable
    public static PinRole toPinRole(@Nullable String value) {
        return value != null ? PinRole.valueOf(value) : null;
    }

    @TypeConverter
    @Nullable
    public static String fromNetType(@Nullable NetType value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    @Nullable
    public static NetType toNetType(@Nullable String value) {
        return value != null ? NetType.valueOf(value) : null;
    }

    @TypeConverter
    @Nullable
    public static String fromRouteLayer(@Nullable RouteLayer value) {
        return value != null ? value.name() : null;
    }

    @TypeConverter
    @Nullable
    public static RouteLayer toRouteLayer(@Nullable String value) {
        return value != null ? RouteLayer.valueOf(value) : null;
    }
}
