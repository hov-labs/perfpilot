package com.sic.proto.ui.ai;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.sic.proto.R;
import com.sic.proto.domain.ai.LayoutPlan;
import com.sic.proto.domain.placement.AestheticRule;

import java.text.NumberFormat;

/** Localized texts of the AI layout card and its details dialog (ADR-010). */
public final class AiTexts {

    private AiTexts() {
    }

    /** "Gemini AI", "Offline rules" or "Offline rules · no network". */
    @NonNull
    public static String sourceBadge(@NonNull Context context, @NonNull LayoutPlan plan) {
        if (plan.source == LayoutPlan.Source.GEMINI) {
            return context.getString(R.string.ai_source_gemini);
        }
        String reason = reasonText(context, plan.fallbackReason);
        return reason == null ? context.getString(R.string.ai_source_offline)
                : context.getString(R.string.ai_source_offline_reason, reason);
    }

    /** Short reason why Gemini was not used, {@code null} when there is none. */
    @Nullable
    public static String reasonText(@NonNull Context context, @Nullable String fallbackReason) {
        FallbackKind kind = FallbackKind.of(fallbackReason);
        int code = FallbackKind.httpCode(fallbackReason);
        switch (kind) {
            case NONE:
                return null;
            case NO_KEY:
                return context.getString(R.string.ai_reason_no_key);
            case CANCELLED:
                return context.getString(R.string.ai_reason_cancelled);
            case TIMEOUT:
                return context.getString(R.string.ai_reason_timeout);
            case NO_NETWORK:
                return context.getString(R.string.ai_reason_no_network);
            case KEY_REJECTED:
                return context.getString(R.string.ai_reason_key_rejected, code);
            case REQUEST_REJECTED:
                return context.getString(R.string.ai_reason_request_rejected, code);
            case RATE_LIMITED:
                return context.getString(R.string.ai_reason_rate_limited);
            case SERVER_ERROR:
                return context.getString(R.string.ai_reason_server_error, code);
            case BAD_ANSWER:
                return context.getString(R.string.ai_reason_bad_answer);
            case NO_RULES:
                return context.getString(R.string.ai_reason_no_rules);
            default:
                return context.getString(R.string.ai_reason_unknown);
        }
    }

    /** Explanation, then a bulleted list of the rules the placement used. */
    @NonNull
    public static String details(@NonNull Context context, @NonNull LayoutPlan plan) {
        StringBuilder sb = new StringBuilder();
        if (!plan.explanation.isEmpty()) {
            sb.append(plan.explanation).append("\n\n");
        }
        if (plan.rules.isEmpty()) {
            sb.append(context.getString(R.string.ai_insight_no_rules));
        } else {
            sb.append(context.getString(R.string.ai_insight_rules_title));
            for (AestheticRule rule : plan.rules) {
                sb.append("\n• ").append(ruleText(context, rule));
            }
        }
        sb.append("\n\n").append(sourceBadge(context, plan));
        return sb.toString();
    }

    @NonNull
    public static String ruleText(@NonNull Context context, @NonNull AestheticRule rule) {
        String parts = String.join(", ", rule.designators);
        switch (rule.type) {
            case ALIGN_ROW:
                return withEdge(context, context.getString(R.string.ai_rule_align_row, parts),
                        rule.edge);
            case ALIGN_COLUMN:
                return withEdge(context, context.getString(R.string.ai_rule_align_column, parts),
                        rule.edge);
            case PARALLEL_GROUP:
                return context.getString(R.string.ai_rule_parallel, parts);
            case EDGE_PREFERENCE:
                return context.getString(R.string.ai_rule_edge, edgeText(context, rule.edge),
                        parts);
            case KEEP_NEAR:
                NumberFormat mm = NumberFormat.getNumberInstance();
                mm.setMaximumFractionDigits(1);
                return context.getString(R.string.ai_rule_keep_near,
                        rule.anchorDesignator != null ? rule.anchorDesignator : "",
                        mm.format(rule.maxDistanceMm), parts);
            case CENTER_ZONE:
            default:
                return context.getString(R.string.ai_rule_center, parts);
        }
    }

    @NonNull
    private static String withEdge(@NonNull Context context, @NonNull String text,
            @NonNull AestheticRule.BoardEdge edge) {
        return edge == AestheticRule.BoardEdge.ANY ? text
                : context.getString(R.string.ai_rule_with_edge, text, edgeText(context, edge));
    }

    @NonNull
    private static String edgeText(@NonNull Context context,
            @NonNull AestheticRule.BoardEdge edge) {
        @StringRes int res;
        switch (edge) {
            case TOP:
                res = R.string.ai_edge_top;
                break;
            case BOTTOM:
                res = R.string.ai_edge_bottom;
                break;
            case LEFT:
                res = R.string.ai_edge_left;
                break;
            case RIGHT:
                res = R.string.ai_edge_right;
                break;
            case ANY:
            default:
                res = R.string.ai_edge_any;
                break;
        }
        return context.getString(res);
    }
}
