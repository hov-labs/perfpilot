package com.sic.proto.domain.engineering;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Aggregated engineering report combining per-net current sizing, per-component thermal power
 * estimates, and all structured findings ordered by severity ({@code ERROR} -> {@code WARNING} ->
 * {@code INFO}).
 */
public final class EngineeringReport {
    @NonNull
    public final List<CurrentCalculator.NetCurrentSpec> netCurrentSpecs;
    @NonNull
    public final List<ThermalAnalyzer.ComponentThermalInfo> thermalInfos;
    @NonNull
    public final List<EngineeringFinding> findings;

    public EngineeringReport(
            @NonNull List<CurrentCalculator.NetCurrentSpec> netCurrentSpecs,
            @NonNull List<ThermalAnalyzer.ComponentThermalInfo> thermalInfos,
            @NonNull List<EngineeringFinding> findings) {
        this.netCurrentSpecs = Collections.unmodifiableList(new ArrayList<>(netCurrentSpecs));
        this.thermalInfos = Collections.unmodifiableList(new ArrayList<>(thermalInfos));
        this.findings = Collections.unmodifiableList(new ArrayList<>(findings));
    }

    /** Counts findings matching the given {@link EngineeringFinding.Severity}. */
    public int countBySeverity(@NonNull EngineeringFinding.Severity severity) {
        int count = 0;
        for (EngineeringFinding finding : findings) {
            if (finding.severity == severity) {
                count++;
            }
        }
        return count;
    }

    /** Counts findings matching the given {@link EngineeringFinding.Category}. */
    public int countByCategory(@NonNull EngineeringFinding.Category category) {
        int count = 0;
        for (EngineeringFinding finding : findings) {
            if (finding.category == category) {
                count++;
            }
        }
        return count;
    }

    /** Returns {@code true} if at least one finding has {@code code}. */
    public boolean hasCode(@NonNull EngineeringFinding.Code code) {
        for (EngineeringFinding finding : findings) {
            if (finding.code == code) {
                return true;
            }
        }
        return false;
    }

    /** Returns {@code true} if there is at least one {@link EngineeringFinding.Severity#ERROR}. */
    public boolean hasErrors() {
        return countBySeverity(EngineeringFinding.Severity.ERROR) > 0;
    }
}
