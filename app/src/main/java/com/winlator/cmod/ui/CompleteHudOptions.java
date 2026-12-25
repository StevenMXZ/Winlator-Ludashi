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
    public CompleteHudOptions(Context context, WinlatorHUD hud) {
        super(context);
        setTag("complete-options");
        setOrientation(VERTICAL);
        choice(UiStrings.get(R.string.hud_layout), new String[]{UiStrings.get(R.string.hud_vertical),
            UiStrings.get(R.string.hud_horizontal), UiStrings.get(R.string.hud_minimal)}, hud.getCompleteLayout(), hud::setCompleteLayout);
        LinearLayout metrics = new LinearLayout(context);
        metrics.setOrientation(VERTICAL);
        metrics.setTag("winz-complete-options");
        for (int i = 0; i < WinlatorHUD.COMPLETE_LABELS.length; i += 2) {
            LinearLayout row = new LinearLayout(context);
            for (int index = i; index < Math.min(i + 2, WinlatorHUD.COMPLETE_LABELS.length); index++) {
                final int metric = index;
                CheckBox box = new CheckBox(context);
                box.setText(UiStrings.get(WinlatorHUD.COMPLETE_LABELS[index]));
                box.setGravity(Gravity.CENTER_VERTICAL);
                box.setChecked(WinlatorHUD.isCompleteOptionEnabled(context, index));
                box.setOnCheckedChangeListener((button, enabled) -> hud.setCompleteOption(metric, enabled));
                row.addView(box, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            }
            metrics.addView(row);
        }
        addView(metrics);
    }
    private void choice(String label, String[] entries, int selected, java.util.function.IntConsumer action) {
        TextView title = new TextView(getContext()); title.setText(label); addView(title);
        Spinner spinner = new Spinner(getContext());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(getContext(), android.R.layout.simple_spinner_item, entries);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter); spinner.setSelection(selected, false);
        int[] current = {selected};
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position != current[0]) { current[0] = position; action.accept(position); }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        addView(spinner);
    }
}
