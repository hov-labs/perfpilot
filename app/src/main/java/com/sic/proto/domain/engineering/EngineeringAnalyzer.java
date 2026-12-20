package com.sic.proto.domain.engineering;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sic.proto.data.model.ProjectWithDetails;
import com.sic.proto.domain.routing.RoutingResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Unified facade executing all rule-based engineering calculations and checks:
 * current sizing ({@link CurrentCalculator}), thermal analysis ({@link ThermalAnalyzer}),
 * EMC checks ({@link EmcRuleChecker}), and polarity / voltage rating verification
 * ({@link PolarityAndVoltageChecker}).
 */
public final class EngineeringAnalyzer {

    private EngineeringAnalyzer() {
    }

    /**
     * Runs the complete engineering analysis suite on {@code project}.
     *
     * @param project        project aggregate with components and nets
     * @param routing        optional routing result (improves EMC length and proximity accuracy)
     * @param supplyVoltageV nominal supply voltage in volts ({@code <= 0} skips supply voltage checks)
     * @return immutable {@link EngineeringReport} with findings sorted ERROR → WARNING → INFO
     */
    @NonNull
    public static EngineeringReport analyze(
            @NonNull ProjectWithDetails project,
            @Nullable RoutingResult routing,
            double supplyVoltageV) {
        List<CurrentCalculator.NetCurrentSpec> currentSpecs =
                CurrentCalculator.calculateForProject(project);
        ThermalAnalyzer.ThermalResult thermal = ThermalAnalyzer.analyze(project, supplyVoltageV);
        List<EngineeringFinding> emcFindings = EmcRuleChecker.check(project, routing);
        List<EngineeringFinding> polarityVoltageFindings =
                PolarityAndVoltageChecker.check(project, supplyVoltageV);

        List<EngineeringFinding> errors = new ArrayList<>();
        List<EngineeringFinding> warnings = new ArrayList<>();
        List<EngineeringFinding> infos = new ArrayList<>();

        collectBySeverity(polarityVoltageFindings, errors, warnings, infos);
        collectBySeverity(thermal.findings, errors, warnings, infos);
        collectBySeverity(emcFindings, errors, warnings, infos);

        List<EngineeringFinding> allFindings = new ArrayList<>(
                errors.size() + warnings.size() + infos.size());
        allFindings.addAll(errors);
        allFindings.addAll(warnings);
        allFindings.addAll(infos);

        return new EngineeringReport(currentSpecs, thermal.componentInfos, allFindings);
    }

    private static void collectBySeverity(
            @NonNull List<EngineeringFinding> source,
            @NonNull List<EngineeringFinding> errors,
            @NonNull List<EngineeringFinding> warnings,
            @NonNull List<EngineeringFinding> infos) {
        for (EngineeringFinding f : source) {
            switch (f.severity) {
                case ERROR:
                    errors.add(f);
                    break;
                case WARNING:
                    warnings.add(f);
                    break;
                case INFO:
                default:
                    infos.add(f);
                    break;
            }
        }
    }
}
