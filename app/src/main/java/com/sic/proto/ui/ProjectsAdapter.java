package com.sic.proto.ui;

import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.sic.proto.R;
import com.sic.proto.data.entity.ProjectEntity;

import java.util.ArrayList;
import java.util.List;

/** RecyclerView adapter for the "My projects" list. */
public class ProjectsAdapter extends RecyclerView.Adapter<ProjectsAdapter.Holder> {

    /** Item actions. */
    public interface Listener {
        void onOpen(@NonNull ProjectEntity project);

        void onDelete(@NonNull ProjectEntity project);
    }

    private final Listener listener;
    private final List<ProjectEntity> items = new ArrayList<>();

    public ProjectsAdapter(@NonNull Listener listener) {
        this.listener = listener;
    }

    @SuppressWarnings("NotifyDataSetChanged")
    public void submit(@Nullable List<ProjectEntity> projects) {
        items.clear();
        if (projects != null) {
            items.addAll(projects);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_project, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ProjectEntity project = items.get(position);
        android.content.Context ctx = holder.itemView.getContext();
        holder.name.setText(project.name);
        holder.details.setText(ctx.getString(R.string.project_item_details,
                ctx.getString(BoardFormat.boardTypeLabel(project.boardType)),
                BoardFormat.sizeMm(ctx, project.boardWidthUnits, project.boardHeightUnits)));
        holder.updated.setText(ctx.getString(R.string.project_item_updated,
                DateUtils.formatDateTime(ctx, project.updatedAt,
                        DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME
                                | DateUtils.FORMAT_SHOW_YEAR)));
        holder.itemView.setOnClickListener(v -> listener.onOpen(project));
        holder.delete.setOnClickListener(v -> listener.onDelete(project));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView details;
        final TextView updated;
        final View delete;

        Holder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.project_name);
            details = itemView.findViewById(R.id.project_details);
            updated = itemView.findViewById(R.id.project_updated);
            delete = itemView.findViewById(R.id.project_delete);
        }
    }
}
