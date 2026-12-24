package com.winlator.cmod.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import com.winlator.cmod.R;
import com.winlator.cmod.widget.WinlatorHUD;

/** Native bindings consumed by the same sidebar renderer as Modern HUD options. */
public final class CompleteHudOptions extends LinearLayout {
    private final WinlatorHUD hud;
    private final LinearLayout metrics;
    private final CheckBox[] boxes = new CheckBox[WinlatorHUD.COMPLETE_LABELS.length];
    private final Spinner layoutSpinner;
    private final int[] currentLayout = new int[1];
    private boolean syncingBoxes;

    public CompleteHudOptions(Context context, WinlatorHUD hud) {
        super(context);
        this.hud = hud;
        setTag("complete-options");
        setOrientation(VERTICAL);

        int initialLayout = hud.getCompleteLayout();
        currentLayout[0] = initialLayout;

        TextView title = new TextView(context);
        title.setText(UiStrings.get(R.string.hud_layout));
        addView(title);

        layoutSpinner = new Spinner(context);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                context,
                android.R.layout.simple_spinner_item,
                new String[]{
                        UiStrings.get(R.string.hud_vertical),
                        UiStrings.get(R.string.hud_horizontal),
                        UiStrings.get(R.string.hud_minimal)
                }
        );
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        layoutSpinner.setAdapter(adapter);
        layoutSpinner.setSelection(initialLayout, false);
        layoutSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position != currentLayout[0]) {
                    currentLayout[0] = position;
                    hud.setCompleteLayout(position);
                    rebuildMetricRows(position);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        addView(layoutSpinner);

        metrics = new LinearLayout(context);
        metrics.setOrientation(VERTICAL);
        metrics.setTag("winz-complete-options");
        for (int index = 0; index < WinlatorHUD.COMPLETE_LABELS.length; index++) {
            final int metric = index;
            CheckBox box = new CheckBox(context);
            box.setText(UiStrings.get(WinlatorHUD.COMPLETE_LABELS[index]));
            box.setGravity(Gravity.CENTER_VERTICAL);
            box.setChecked(WinlatorHUD.isCompleteOptionEnabled(context, initialLayout, index));
            box.setOnCheckedChangeListener((button, enabled) -> {
                if (!syncingBoxes) hud.setCompleteOption(metric, enabled);
            });
            boxes[index] = box;
        }
        rebuildMetricRows(initialLayout);
        addView(metrics);
    }

    /** Keeps the sidebar layout spinner and visible metric checkboxes in sync with the HUD. */
    public void syncLayout() {
        int latest = hud.getCompleteLayout();
        if (latest != currentLayout[0]) {
            currentLayout[0] = latest;
            layoutSpinner.setSelection(latest, false);
            rebuildMetricRows(latest);
            return;
        }
        syncCheckedStates(latest);
    }

    private void syncCheckedStates(int layout) {
        syncingBoxes = true;
        try {
            for (int i = 0; i < boxes.length; i++) {
                boolean enabled = WinlatorHUD.isCompleteOptionEnabled(getContext(), layout, i);
                if (boxes[i].isChecked() != enabled) boxes[i].setChecked(enabled);
            }
        } finally {
            syncingBoxes = false;
        }
    }

    private void rebuildMetricRows(int layout) {
        syncCheckedStates(layout);
        for (int i = 0; i < metrics.getChildCount(); i++) {
            View child = metrics.getChildAt(i);
            if (child instanceof LinearLayout) ((LinearLayout) child).removeAllViews();
        }
        metrics.removeAllViews();

        int[] visible = WinlatorHUD.completeMetricsForLayout(layout);
        for (CheckBox box : boxes) box.setVisibility(GONE);
        for (int index : visible) boxes[index].setVisibility(VISIBLE);

        for (int i = 0; i < visible.length; i += 2) {
            LinearLayout row = new LinearLayout(getContext());
            for (int k = i; k < Math.min(i + 2, visible.length); k++) {
                row.addView(boxes[visible[k]], new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            }
            metrics.addView(row);
        }
    }
}
