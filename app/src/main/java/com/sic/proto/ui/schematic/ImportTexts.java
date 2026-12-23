package com.sic.proto.ui.schematic;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.R;
import com.sic.proto.domain.ai.GeminiSchematicImporter;
import com.sic.proto.domain.ai.ImportNote;
import com.sic.proto.ui.ai.FallbackKind;

/** Localized remarks and error messages of the schematic import. */
final class ImportTexts {

    private ImportTexts() {
    }

    @NonNull
    static String note(@NonNull Context context, @NonNull ImportNote note) {
        String items = String.join(", ", note.params);
        switch (note.code) {
            case AI_TEXT:
                return items;
            case TEMPLATE_REPLACED:
                return context.getString(R.string.import_note_template_replaced, items);
            case DUPLICATE_DESIGNATOR:
                return context.getString(R.string.import_note_duplicate_designator, items);
            case UNKNOWN_PINS:
                return context.getString(R.string.import_note_unknown_pins, items);
            case PIN_IN_SEVERAL_NETS:
                return context.getString(R.string.import_note_pin_in_several_nets, items);
            case EMPTY_NETS:
                return context.getString(R.string.import_note_empty_nets, items);
            case TOO_LARGE:
            default:
                return context.getString(R.string.import_note_too_large);
        }
    }

    /** Full sentence for a failed import: what happened and what to do. */
    @NonNull
    static String failure(@NonNull Context context, @Nullable String reason) {
        if (SchematicImportViewModel.FAILURE_IMAGE.equals(reason)) {
            return context.getString(R.string.import_error_image);
        }
        if (SchematicImportViewModel.FAILURE_PDF.equals(reason)) {
            return context.getString(R.string.import_error_pdf);
        }
        if (GeminiSchematicImporter.REASON_EMPTY_SCHEMATIC.equals(reason)) {
            return context.getString(R.string.import_error_empty);
        }
        int code = FallbackKind.httpCode(reason);
        switch (FallbackKind.of(reason)) {
            case NO_KEY:
                return context.getString(R.string.import_no_key_message);
            case CANCELLED:
                return context.getString(R.string.import_error_cancelled);
            case TIMEOUT:
                return context.getString(R.string.import_error_timeout);
            case NO_NETWORK:
                return context.getString(R.string.import_error_network);
            case KEY_REJECTED:
                return context.getString(R.string.import_error_key_rejected, code);
            case REQUEST_REJECTED:
                return context.getString(R.string.import_error_request_rejected, code);
            case RATE_LIMITED:
                return context.getString(R.string.import_error_rate_limited);
            case SERVER_ERROR:
                return context.getString(R.string.import_error_server, code);
            case BAD_ANSWER:
            default:
                return context.getString(R.string.import_error_bad_answer);
        }
    }

    /** The problem may be the API key, so the error screen offers the AI settings. */
    static boolean needsAiSettings(@Nullable String reason) {
        FallbackKind kind = FallbackKind.of(reason);
        return kind == FallbackKind.NO_KEY || kind == FallbackKind.KEY_REJECTED
                || kind == FallbackKind.REQUEST_REJECTED;
    }

    /** Trying the same picture again can help. */
    static boolean canRetry(@Nullable String reason) {
        return !SchematicImportViewModel.FAILURE_IMAGE.equals(reason)
                && !SchematicImportViewModel.FAILURE_PDF.equals(reason);
    }
}
