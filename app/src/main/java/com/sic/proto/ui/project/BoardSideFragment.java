package com.sic.proto.ui.project;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.sic.proto.R;
import com.sic.proto.ui.board.BoardCanvasView;

/**
 * One side of the board in the board editor (ADR-006): hosts a {@link BoardCanvasView} in top or
 * mirrored bottom mode and hands it to the activity, which owns the data and the actions.
 */
public class BoardSideFragment extends Fragment {

    /** Implemented by the hosting activity. */
    public interface Host {
        void onCanvasAttached(@NonNull BoardCanvasView canvas, boolean bottom);

        void onCanvasDetached(@NonNull BoardCanvasView canvas);
    }

    private static final String ARG_BOTTOM = "bottom";

    @Nullable
    private Host host;
    @Nullable
    private BoardCanvasView canvas;

    @NonNull
    public static BoardSideFragment newInstance(boolean bottom) {
        BoardSideFragment fragment = new BoardSideFragment();
        Bundle args = new Bundle();
        args.putBoolean(ARG_BOTTOM, bottom);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        host = context instanceof Host ? (Host) context : null;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_board_side, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        canvas = view.findViewById(R.id.board_canvas);
        boolean bottom = getArguments() != null && getArguments().getBoolean(ARG_BOTTOM);
        canvas.setBottomView(bottom);
        if (host != null) {
            host.onCanvasAttached(canvas, bottom);
        }
    }

    @Override
    public void onDestroyView() {
        if (host != null && canvas != null) {
            host.onCanvasDetached(canvas);
        }
        canvas = null;
        super.onDestroyView();
    }

    @Override
    public void onDetach() {
        host = null;
        super.onDetach();
    }
}
