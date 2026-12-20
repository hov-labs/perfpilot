package com.sic.proto.data.repository;

import androidx.annotation.NonNull;

/**
 * Thrown when a designator or net name is already used in the project (case-insensitive), so the
 * UI can show a field error instead of a generic failure.
 */
public class DuplicateNameException extends IllegalArgumentException {
    public DuplicateNameException(@NonNull String message) {
        super(message);
    }
}
