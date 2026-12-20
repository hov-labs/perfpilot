package com.sic.proto.domain;

import androidx.annotation.NonNull;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * One finding of {@link SchematicValidator}. The UI turns {@link #code} into a localized message,
 * filling it with {@link #params} (designators, pin labels, net names — never translated).
 */
public final class ValidationIssue {

    /** Issue severity. */
    public enum Severity {
        ERROR,
        WARNING
    }

    /** Issue kind; each maps to one localized message. */
    public enum Code {
        /** Params: designator, pin label. */
        UNCONNECTED_PIN,
        /** Params: net name, pin count. */
        SINGLE_PIN_NET,
        /** Params: net name. */
        POWER_GROUND_SHORT,
        /** Params: LED designator, power net name, ground net name. */
        LED_NO_RESISTOR
    }

    @NonNull
    public final Severity severity;
    @NonNull
    public final Code code;
    @NonNull
    public final List<String> params;

    public ValidationIssue(@NonNull Severity severity, @NonNull Code code, @NonNull String... params) {
        this.severity = severity;
        this.code = code;
        this.params = Collections.unmodifiableList(Arrays.asList(params));
    }

    @NonNull
    @Override
    public String toString() {
        return severity + " " + code + " " + params;
    }
}
