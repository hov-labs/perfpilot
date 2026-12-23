package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One remark shown on the import review screen: the model's own doubt ({@link Code#AI_TEXT}) or
 * something the parser had to fix or drop. The UI turns {@link #code} into a localized message;
 * {@link #params} (designators, pins, net names) are never translated.
 */
public final class ImportNote {

    /** Remark kind; each maps to one localized message. */
    public enum Code {
        /** Param: free text from the model, already in the interface language. */
        AI_TEXT,
        /** Params: {@code "U3 (SOIC_8 → IC_DIP_8)"}. */
        TEMPLATE_REPLACED,
        /** Params: designators that occurred more than once; only the first part is kept. */
        DUPLICATE_DESIGNATOR,
        /** Params: pins of parts or pin numbers that do not exist, like {@code "R9:1"}. */
        UNKNOWN_PINS,
        /** Params: pins the model put into several nets; the first net keeps them. */
        PIN_IN_SEVERAL_NETS,
        /** Params: names of nets left without a single valid pin (dropped). */
        EMPTY_NETS,
        /** No params: the answer had too many parts, nets or pins and was cut. */
        TOO_LARGE
    }

    @NonNull
    public final Code code;
    @NonNull
    public final List<String> params;

    public ImportNote(@NonNull Code code, @NonNull List<String> params) {
        this.code = code;
        this.params = Collections.unmodifiableList(new ArrayList<>(params));
    }

    @NonNull
    @Override
    public String toString() {
        return code + " " + params;
    }
}
