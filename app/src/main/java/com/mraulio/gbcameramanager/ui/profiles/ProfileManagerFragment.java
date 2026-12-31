package com.mraulio.gbcameramanager.ui.profiles;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;
import com.mraulio.gbcameramanager.gbxcart.LiveExposureFormat;
import com.mraulio.gbcameramanager.model.GbcPalette;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import com.mraulio.gbcameramanager.ui.palettes.PaletteCarouselView;
import com.mraulio.gbcameramanager.ui.usbserial.LiveCameraProfile;
import com.mraulio.gbcameramanager.ui.usbserial.LiveCameraProfileStore;
import com.mraulio.gbcameramanager.utils.Utils;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Profile manager page (owner's UX decision): the detail and the editing of
 * the live-camera photo profiles live here, not in the live view. The live
 * view keeps only the compact magnetic name strip; this page carries the
 * summaries, the actions and the full editor.
 *
 * List: built-ins first (badge "built-in", single action "Duplicate" — the
 * built-ins stay non-editable constants), then the saved customs ("Edit",
 * "Rename", "Delete"). Creation snapshots the current live settings from the
 * same persisted state the removed "Save as profile" dialog read.
 *
 * Editor: every {@link LiveCameraProfile} field with the model's exact
 * bounds — the constructor validates and its message is shown in place.
 * Exposure enters in microseconds on a logarithmic slider
 * (see {@link ExposureLogScale}); the palette reuses the palette carousel;
 * gain and the edge/dither spinners reuse the live view's existing labels.
 */
public class ProfileManagerFragment extends Fragment {

    private LiveCameraProfileStore store;
    private OnBackPressedCallback editorBackCallback;

    /** Rename or delete dialog currently shown, null when none is open. */
    @Nullable
    private AlertDialog activeDialog;

    // List state
    private ScrollView listScroll;
    private LinearLayout listRows;

    // Editor state
    private ScrollView editorScroll;
    private TextView editorTitle;
    private EditText nameInput;
    private TextView exposureLabel;
    private SeekBar exposureSlider;
    private EditText exposureInput;
    private Spinner gainSpinner;
    private TextView voltageLabel;
    private SeekBar voltageSlider;
    private Spinner edgeSpinner;
    private CheckBox edgeExclusive;
    private TextView edgeRatioLabel;
    private SeekBar edgeRatioSlider;
    private TextView voltageRefLabel;
    private SeekBar voltageRefSlider;
    private Spinner zeroPointSpinner;
    private CheckBox invertOutput;
    private TextView contrastLabel;
    private SeekBar contrastSlider;
    private Spinner ditherSpinner;
    private CheckBox ditherHigh;
    private PaletteCarouselView paletteCarousel;
    private RadioGroup effectMode;
    private TextView effectStrengthLabel;
    private SeekBar effectStrength;
    private CheckBox autoEnabled;
    private CheckBox snap;
    private TextView editorError;

    /** Profile id being edited, null while the editor holds an unsaved profile. */
    @Nullable
    private String editingCustomId;
    /** Palette id chosen in the editor's palette carousel. */
    private String editorPaletteId;
    /** Guards the programmatic field writes against the change listeners. */
    private boolean updatingEditorFields;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_profile_manager, container, false);
        store = LiveCameraProfileStore.create(requireContext());
        bindViews(view);
        buildEditorAdapters();
        setupEditorListeners();
        // Back from the editor returns to the list instead of leaving the page.
        editorBackCallback = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                showList();
            }
        };
        requireActivity().getOnBackPressedDispatcher()
                .addCallback(getViewLifecycleOwner(), editorBackCallback);
        view.findViewById(R.id.btnProfileNewFromCurrent).setOnClickListener(v ->
                openEditor(profileFromCurrentSettings(""), null,
                        getString(R.string.profile_editor_new_title)));
        rebuildList();
        return view;
    }

    @Override
    public void onDestroyView() {
        // A rename/delete dialog must never outlive the view it was built
        // from (window leak, callbacks on a detached fragment).
        if (activeDialog != null) {
            activeDialog.dismiss();
            activeDialog = null;
        }
        super.onDestroyView();
    }

    private void bindViews(View view) {
        listScroll = view.findViewById(R.id.profileListScroll);
        listRows = view.findViewById(R.id.profileListRows);
        editorScroll = view.findViewById(R.id.profileEditorScroll);
        editorTitle = view.findViewById(R.id.profileEditorTitle);
        nameInput = view.findViewById(R.id.profileNameInput);
        exposureLabel = view.findViewById(R.id.profileExposureLabel);
        exposureSlider = view.findViewById(R.id.profileExposureSlider);
        exposureInput = view.findViewById(R.id.profileExposureInput);
        gainSpinner = view.findViewById(R.id.profileGainSpinner);
        voltageLabel = view.findViewById(R.id.profileVoltageLabel);
        voltageSlider = view.findViewById(R.id.profileVoltageSlider);
        edgeSpinner = view.findViewById(R.id.profileEdgeSpinner);
        edgeExclusive = view.findViewById(R.id.profileEdgeExclusive);
        edgeRatioLabel = view.findViewById(R.id.profileEdgeRatioLabel);
        edgeRatioSlider = view.findViewById(R.id.profileEdgeRatioSlider);
        voltageRefLabel = view.findViewById(R.id.profileVoltageRefLabel);
        voltageRefSlider = view.findViewById(R.id.profileVoltageRefSlider);
        zeroPointSpinner = view.findViewById(R.id.profileZeroPointSpinner);
        invertOutput = view.findViewById(R.id.profileInvertOutput);
        contrastLabel = view.findViewById(R.id.profileContrastLabel);
        contrastSlider = view.findViewById(R.id.profileContrastSlider);
        ditherSpinner = view.findViewById(R.id.profileDitherSpinner);
        ditherHigh = view.findViewById(R.id.profileDitherHigh);
        paletteCarousel = view.findViewById(R.id.profilePaletteCarousel);
        effectMode = view.findViewById(R.id.profileEffectMode);
        effectStrengthLabel = view.findViewById(R.id.profileEffectStrengthLabel);
        effectStrength = view.findViewById(R.id.profileEffectStrength);
        autoEnabled = view.findViewById(R.id.profileAuto);
        snap = view.findViewById(R.id.profileSnap);
        editorError = view.findViewById(R.id.profileEditorError);
        view.findViewById(R.id.btnProfileEditorSave).setOnClickListener(v -> saveEditor());
        view.findViewById(R.id.btnProfileEditorCancel).setOnClickListener(v -> showList());
    }

    /** Spinners and slider ranges, straight from the model's public bounds. */
    private void buildEditorAdapters() {
        List<String> gainLabels = new ArrayList<>();
        for (int gain = 0; gain <= LiveCameraProfile.MAX_GAIN_INDEX; gain++) {
            gainLabels.add(GBxCartCommands.getGainLabel(gain));
        }
        gainSpinner.setAdapter(simpleAdapter(gainLabels));
        ArrayAdapter<CharSequence> edgeAdapter = ArrayAdapter.createFromResource(requireContext(),
                R.array.live_camera_edge_options, android.R.layout.simple_spinner_item);
        edgeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        edgeSpinner.setAdapter(edgeAdapter);
        ArrayAdapter<CharSequence> ditherAdapter = ArrayAdapter.createFromResource(requireContext(),
                R.array.live_camera_dither_options, android.R.layout.simple_spinner_item);
        ditherAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        ditherSpinner.setAdapter(ditherAdapter);
        zeroPointSpinner.setAdapter(simpleAdapter(java.util.Arrays.asList("0", "1", "2")));
        exposureSlider.setMax(ExposureLogScale.MAX_PROGRESS);
        voltageSlider.setMax((LiveCameraProfile.MAX_VOLTAGE_OUT_MILLIVOLTS
                - LiveCameraProfile.MIN_VOLTAGE_OUT_MILLIVOLTS)
                / LiveCameraProfile.VOLTAGE_OUT_STEP_MILLIVOLTS);
        edgeRatioSlider.setMax(LiveCameraProfile.MAX_EDGE_RATIO_INDEX);
        voltageRefSlider.setMax(LiveCameraProfile.MAX_VOLTAGE_REFERENCE_INDEX);
        contrastSlider.setMax(LiveCameraProfile.MAX_CONTRAST_LEVEL
                - LiveCameraProfile.MIN_CONTRAST_LEVEL);
    }

    private ArrayAdapter<String> simpleAdapter(List<String> entries) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, entries);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }

    private void setupEditorListeners() {
        exposureSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (updatingEditorFields) return;
                int microseconds = ExposureLogScale.progressToMicroseconds(progress);
                setExposureField(microseconds, true);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        exposureInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (updatingEditorFields) return;
                Integer microseconds = parseExposureInput();
                if (microseconds != null) {
                    setExposureField(microseconds, false);
                }
            }
        });
        voltageSlider.setOnSeekBarChangeListener(simpleSliderListener(seekBar -> {
            int millivolts = LiveCameraProfile.MIN_VOLTAGE_OUT_MILLIVOLTS
                    + seekBar.getProgress() * LiveCameraProfile.VOLTAGE_OUT_STEP_MILLIVOLTS;
            voltageLabel.setText(getString(R.string.live_camera_voltage, millivolts));
        }));
        edgeRatioSlider.setOnSeekBarChangeListener(simpleSliderListener(seekBar ->
                edgeRatioLabel.setText(getString(R.string.profile_field_edge_ratio,
                        seekBar.getProgress()))));
        voltageRefSlider.setOnSeekBarChangeListener(simpleSliderListener(seekBar ->
                voltageRefLabel.setText(getString(R.string.profile_field_voltage_reference,
                        seekBar.getProgress()))));
        contrastSlider.setOnSeekBarChangeListener(simpleSliderListener(seekBar ->
                contrastLabel.setText(getString(R.string.live_camera_contrast,
                        seekBar.getProgress() + LiveCameraProfile.MIN_CONTRAST_LEVEL))));
        effectMode.setOnCheckedChangeListener((group, checkedId) -> updateEffectStrengthLabel());
        effectStrength.setOnSeekBarChangeListener(simpleSliderListener(seekBar ->
                updateEffectStrengthLabel()));
    }

    private interface SliderChange {
        void onChange(SeekBar seekBar);
    }

    private SeekBar.OnSeekBarChangeListener simpleSliderListener(SliderChange change) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!updatingEditorFields) {
                    change.onChange(seekBar);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        };
    }

    private void updateEffectStrengthLabel() {
        effectStrengthLabel.setText(getString(R.string.live_effect_strength,
                effectStrength.getProgress()));
    }

    /** Microseconds from the numeric field, null while empty or unparsable. */
    @Nullable
    private Integer parseExposureInput() {
        try {
            return Integer.parseInt(exposureInput.getText().toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Writes the exposure field trio (label, slider, numeric input). */
    private void setExposureField(int microseconds, boolean fromSlider) {
        // Typed content may sit outside the sensor bounds: the label and the
        // slider only ever show an in-range exposure, the save refuses the
        // typed value instead.
        int bounded = Math.max(LiveCameraProfile.MIN_EXPOSURE_MICROSECONDS,
                Math.min(LiveCameraProfile.MAX_EXPOSURE_MICROSECONDS, microseconds));
        exposureLabel.setText(getString(R.string.live_camera_exposure,
                LiveExposureFormat.format(bounded)));
        if (fromSlider) {
            updatingEditorFields = true;
            exposureInput.setText(String.valueOf(bounded));
            updatingEditorFields = false;
        } else {
            updatingEditorFields = true;
            exposureSlider.setProgress(ExposureLogScale.microsecondsToProgress(bounded));
            updatingEditorFields = false;
        }
    }

    // ------------------------------------------------------------------
    // List
    // ------------------------------------------------------------------

    private void rebuildList() {
        listRows.removeAllViews();
        String currentPaletteId = livePreferences().getString("palette", "bw");
        for (String builtinId : LiveCameraProfileStore.builtinIds()) {
            LiveCameraProfile builtin = store.getBuiltin(builtinId, currentPaletteId);
            if (builtin != null) {
                addListRow(builtin.name, true, builtin, null);
            }
        }
        for (LiveCameraProfileStore.CustomEntry entry : store.getCustoms()) {
            addListRow(entry.profile.name, false, entry.profile, entry.id);
        }
    }

    private void addListRow(String name, boolean builtin, LiveCameraProfile profile,
                            @Nullable String customId) {
        Context context = requireContext();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        TextView nameView = new TextView(context);
        nameView.setText(name);
        nameView.setTextSize(16);
        nameView.setTypeface(nameView.getTypeface(), android.graphics.Typeface.BOLD);
        header.addView(nameView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (builtin) {
            TextView badge = new TextView(context);
            badge.setText(R.string.profile_builtin_badge);
            badge.setTextSize(11);
            badge.setTextColor(context.getColor(R.color.selection_teal));
            LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeParams.setMarginStart(dp(8));
            badgeParams.gravity = android.view.Gravity.CENTER_VERTICAL;
            header.addView(badge, badgeParams);
        }
        row.addView(header);

        TextView summary = new TextView(context);
        summary.setText(profileSummary(profile));
        summary.setTextSize(12);
        row.addView(summary);

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        if (builtin) {
            actions.addView(actionButton(R.string.profile_action_duplicate, v ->
                    // A duplicate starts as an editable custom pre-filled with
                    // the built-in's values; the built-ins stay constants.
                    openEditor(profile, null, getString(R.string.profile_editor_new_title))));
        } else {
            actions.addView(actionButton(R.string.profile_action_edit, v ->
                    openEditor(profile, customId, getString(R.string.profile_editor_edit_title))));
            actions.addView(actionButton(R.string.profile_action_rename, v ->
                    showRenameDialog(customId, profile)));
            actions.addView(actionButton(R.string.profile_action_delete, v ->
                    confirmDelete(customId, profile)));
        }
        row.addView(actions);

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.setMargins(0, 0, 0, dp(12));
        listRows.addView(row, rowParams);
        View divider = new View(context);
        divider.setBackgroundColor(0x33FFFFFF);
        listRows.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
    }

    private MaterialButton actionButton(int label, View.OnClickListener listener) {
        MaterialButton button = new MaterialButton(requireContext());
        button.setText(label);
        button.setMaxLines(1);
        button.setOnClickListener(listener);
        return button;
    }

    /** Compact one-line settings summary (the live strip shows none by design). */
    private String profileSummary(LiveCameraProfile profile) {
        StringBuilder summary = new StringBuilder(getString(R.string.live_camera_profiles_summary,
                LiveExposureFormat.format(profile.exposureMicroseconds),
                GBxCartCommands.getGainLabel(profile.gainIndex),
                profile.voltageOutMillivolts,
                profile.contrastLevel,
                profile.ditherPattern));
        if (profile.effectModeOrdinal != 0) {
            summary.append(" · ").append(getString(profile.effectModeOrdinal == 1
                    ? R.string.live_effect_fade
                    : profile.effectModeOrdinal == 2 ? R.string.live_effect_trail
                    : R.string.live_effect_luma));
        }
        if (profile.autoEnabled) {
            summary.append(" · ").append(getString(R.string.live_camera_auto));
        }
        return summary.toString();
    }

    // ------------------------------------------------------------------
    // Actions
    // ------------------------------------------------------------------

    private void showRenameDialog(@Nullable String customId, LiveCameraProfile profile) {
        EditText input = new EditText(requireContext());
        input.setText(profile.name);
        int padding = dp(20);
        FrameLayout container = new FrameLayout(requireContext());
        container.setPadding(padding, 0, padding, 0);
        container.addView(input, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        activeDialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.profile_action_rename)
                .setView(container)
                .setPositiveButton(R.string.profile_editor_save, (dialog, which) -> {
                    if (!isAdded()) {
                        return;
                    }
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        toast(getString(R.string.live_camera_save_profile_empty_name));
                        return;
                    }
                    LiveCameraProfile renamed = copyWithName(profile, name);
                    store.updateCustom(customId, renamed);
                    recordProfileEvent("camera_profile_updated", customId, renamed);
                    toast(getString(R.string.live_camera_profile_saved, name));
                    rebuildList();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void confirmDelete(@Nullable String customId, LiveCameraProfile profile) {
        activeDialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.profile_delete_title)
                .setMessage(getString(R.string.profile_delete_message, profile.name))
                .setPositiveButton(R.string.profile_action_delete, (dialog, which) -> {
                    if (!isAdded()) {
                        return;
                    }
                    store.deleteCustom(customId);
                    if (customId != null && customId.equals(store.getSelectedId())) {
                        // The deleted profile was the applied one: photo
                        // tagging falls back to "none", like before.
                        store.clearSelectedId();
                    }
                    recordProfileEvent("camera_profile_deleted", customId, profile);
                    toast(getString(R.string.profile_deleted_toast, profile.name));
                    rebuildList();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ------------------------------------------------------------------
    // Editor
    // ------------------------------------------------------------------

    private void openEditor(LiveCameraProfile profile, @Nullable String customId, String title) {
        editingCustomId = customId;
        editorTitle.setText(title);
        editorError.setVisibility(View.GONE);
        updatingEditorFields = true;
        nameInput.setText(profile.name);
        exposureSlider.setProgress(ExposureLogScale.microsecondsToProgress(profile.exposureMicroseconds));
        exposureInput.setText(String.valueOf(profile.exposureMicroseconds));
        exposureLabel.setText(getString(R.string.live_camera_exposure,
                LiveExposureFormat.format(profile.exposureMicroseconds)));
        gainSpinner.setSelection(profile.gainIndex);
        voltageSlider.setProgress((profile.voltageOutMillivolts
                - LiveCameraProfile.MIN_VOLTAGE_OUT_MILLIVOLTS)
                / LiveCameraProfile.VOLTAGE_OUT_STEP_MILLIVOLTS);
        voltageLabel.setText(getString(R.string.live_camera_voltage, profile.voltageOutMillivolts));
        edgeSpinner.setSelection(profile.edgeOperation);
        edgeExclusive.setChecked(profile.edgeExclusive);
        edgeRatioSlider.setProgress(profile.edgeRatioIndex);
        edgeRatioLabel.setText(getString(R.string.profile_field_edge_ratio, profile.edgeRatioIndex));
        voltageRefSlider.setProgress(profile.voltageReferenceIndex);
        voltageRefLabel.setText(getString(R.string.profile_field_voltage_reference,
                profile.voltageReferenceIndex));
        zeroPointSpinner.setSelection(profile.zeroPointIndex);
        invertOutput.setChecked(profile.invertOutput);
        contrastSlider.setProgress(profile.contrastLevel - LiveCameraProfile.MIN_CONTRAST_LEVEL);
        contrastLabel.setText(getString(R.string.live_camera_contrast, profile.contrastLevel));
        ditherSpinner.setSelection(profile.ditherPattern);
        ditherHigh.setChecked(profile.ditherHighLight);
        editorPaletteId = profile.paletteId;
        setupEditorPaletteCarousel(profile.paletteId);
        effectMode.check(profile.effectModeOrdinal == 1 ? R.id.profileEffectFade
                : profile.effectModeOrdinal == 2 ? R.id.profileEffectTrail
                : profile.effectModeOrdinal == 3 ? R.id.profileEffectLuma : R.id.profileEffectNone);
        effectStrength.setProgress(profile.effectStrength);
        updateEffectStrengthLabel();
        autoEnabled.setChecked(profile.autoEnabled);
        snap.setChecked(profile.snap);
        updatingEditorFields = false;
        listScroll.setVisibility(View.GONE);
        editorScroll.setVisibility(View.VISIBLE);
        editorBackCallback.setEnabled(true);
    }

    private void showList() {
        editingCustomId = null;
        editorScroll.setVisibility(View.GONE);
        listScroll.setVisibility(View.VISIBLE);
        editorBackCallback.setEnabled(false);
        rebuildList();
    }

    /** Palette picker: the same carousel the image editor uses, names on. */
    private void setupEditorPaletteCarousel(String paletteId) {
        Utils.sortPalettes();
        final ArrayList<GbcPalette> palettes = new ArrayList<>(Utils.sortedPalettes);
        int selectedIndex = 0;
        for (int index = 0; index < palettes.size(); index++) {
            if (palettes.get(index).getPaletteId().equals(paletteId)) {
                selectedIndex = index;
                break;
            }
        }
        paletteCarousel.setPaletteNamesVisible(true);
        paletteCarousel.setPalettes(palettes, selectedIndex, -1, position ->
                editorPaletteId = palettes.get(position).getPaletteId());
    }

    private void saveEditor() {
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            showEditorError(getString(R.string.live_camera_save_profile_empty_name));
            return;
        }
        Integer exposure = parseExposureInput();
        if (exposure == null) {
            if (!exposureInput.getText().toString().trim().isEmpty()) {
                // Unparsable typed content must not silently save the slider
                // position behind the user's back.
                showEditorError(getString(R.string.profile_invalid_value,
                        exposureInput.getText().toString().trim()));
                return;
            }
            // Empty numeric field: fall back to the slider position.
            exposure = ExposureLogScale.progressToMicroseconds(exposureSlider.getProgress());
        }
        LiveCameraProfile profile;
        try {
            profile = new LiveCameraProfile(name,
                    exposure,
                    gainSpinner.getSelectedItemPosition(),
                    LiveCameraProfile.MIN_VOLTAGE_OUT_MILLIVOLTS
                            + voltageSlider.getProgress() * LiveCameraProfile.VOLTAGE_OUT_STEP_MILLIVOLTS,
                    edgeSpinner.getSelectedItemPosition(),
                    edgeExclusive.isChecked(),
                    edgeRatioSlider.getProgress(),
                    voltageRefSlider.getProgress(),
                    zeroPointSpinner.getSelectedItemPosition(),
                    invertOutput.isChecked(),
                    contrastSlider.getProgress() + LiveCameraProfile.MIN_CONTRAST_LEVEL,
                    ditherSpinner.getSelectedItemPosition(),
                    ditherHigh.isChecked(),
                    editorPaletteId,
                    effectModeOrdinal(),
                    effectStrength.getProgress(),
                    autoEnabled.isChecked(),
                    snap.isChecked());
        } catch (IllegalArgumentException e) {
            // The constructor names the first out-of-bounds field.
            showEditorError(getString(R.string.profile_invalid_value, e.getMessage()));
            return;
        }
        if (editingCustomId != null) {
            store.updateCustom(editingCustomId, profile);
            recordProfileEvent("camera_profile_updated", editingCustomId, profile);
            toast(getString(R.string.live_camera_profile_saved, name));
        } else {
            String id = store.saveCustom(profile);
            recordProfileEvent("camera_profile_created", id, profile);
            toast(getString(R.string.profile_created_toast, name));
        }
        showList();
    }

    private int effectModeOrdinal() {
        int checked = effectMode.getCheckedRadioButtonId();
        return checked == R.id.profileEffectFade ? 1
                : checked == R.id.profileEffectTrail ? 2
                : checked == R.id.profileEffectLuma ? 3 : 0;
    }

    private void showEditorError(String message) {
        editorError.setText(message);
        editorError.setVisibility(View.VISIBLE);
        editorScroll.smoothScrollTo(0, 0);
    }

    // ------------------------------------------------------------------
    // Snapshot and helpers
    // ------------------------------------------------------------------

    /**
     * Snapshot of the current live-camera settings, the same persisted state
     * the removed "Save as profile" dialog read through the fragment's
     * helpers. The temporal effect mode stays a per-session choice (never
     * persisted), so a snapshot carries mode None with the persisted
     * strength. The fields the live view does not persist (edge ratio,
     * voltage reference, zero point, inversion) fall back to the sensor
     * defaults, exactly what the live view itself restores at startup.
     */
    private LiveCameraProfile profileFromCurrentSettings(String name) {
        SharedPreferences live = livePreferences();
        GBxCartCommands.LiveCameraSettings defaults =
                GBxCartCommands.LiveCameraSettings.defaultSettings();
        GBxCartCommands.LiveCameraSettings settings = new GBxCartCommands.LiveCameraSettings(
                live.getInt("exposure", defaults.exposureMicroseconds),
                live.getInt("gain", defaults.gainIndex),
                live.getInt("voltage", defaults.voltageOutMillivolts),
                live.getInt("edge", defaults.edgeOperation),
                defaults.edgeExclusive, defaults.edgeRatioIndex,
                defaults.voltageReferenceIndex, defaults.zeroPointIndex, defaults.invertOutput,
                live.getInt("contrast", defaults.contrastLevel),
                live.getInt("dither", defaults.ditherPattern),
                live.getBoolean("dither_high", defaults.ditherHighLight)).constrain();
        int strength = Math.max(0, Math.min(100, live.getInt("strength", 50)));
        return new LiveCameraProfile(name,
                settings.exposureMicroseconds, settings.gainIndex,
                settings.voltageOutMillivolts, settings.edgeOperation, settings.edgeExclusive,
                settings.edgeRatioIndex, settings.voltageReferenceIndex, settings.zeroPointIndex,
                settings.invertOutput, settings.contrastLevel, settings.ditherPattern,
                settings.ditherHighLight,
                live.getString("palette", "bw"),
                0, strength, live.getBoolean("auto", false), live.getBoolean("snap", true));
    }

    private SharedPreferences livePreferences() {
        return requireContext().getSharedPreferences("LiveCamera", Context.MODE_PRIVATE);
    }

    private LiveCameraProfile copyWithName(LiveCameraProfile source, String name) {
        return new LiveCameraProfile(name,
                source.exposureMicroseconds, source.gainIndex, source.voltageOutMillivolts,
                source.edgeOperation, source.edgeExclusive, source.edgeRatioIndex,
                source.voltageReferenceIndex, source.zeroPointIndex, source.invertOutput,
                source.contrastLevel, source.ditherPattern, source.ditherHighLight,
                source.paletteId, source.effectModeOrdinal, source.effectStrength,
                source.autoEnabled, source.snap);
    }

    /** camera_profile_created / updated / deleted, payload id/name/builtin;
     * created and updated also carry the profile's sensor settings
     * (numeric indices and flags only, never content) so field usage can be
     * studied — contract: gbcamera-telemetry/docs/TELEMETRY_COLLECTOR.md
     * § "Profile settings payload". */
    private void recordProfileEvent(String event, @Nullable String id, LiveCameraProfile profile) {
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("id", id);
            telemetryPayload.put("name", profile.name.length() > 60
                    ? profile.name.substring(0, 60) : profile.name);
            telemetryPayload.put("builtin", false);
            if (!"camera_profile_deleted".equals(event)) {
                for (Map.Entry<String, Object> field : profileSettingsFields(profile).entrySet()) {
                    Object value = field.getValue();
                    if (value instanceof Boolean) telemetryPayload.put(field.getKey(), (Boolean) value);
                    else telemetryPayload.put(field.getKey(), (int) value);
                }
            }
        } catch (JSONException ignored) {
        }
        Telemetry.record(event, telemetryPayload);
    }

    /** The profile's sensor settings as telemetry payload fields. Pure and
     * JVM-testable (org.json is stubbed in local unit tests, so the payload
     * is assembled from this map at the record site). */
    static Map<String, Object> profileSettingsFields(LiveCameraProfile profile) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("exposure_us", profile.exposureMicroseconds);
        fields.put("gain_index", profile.gainIndex);
        fields.put("voltage_out_mv", profile.voltageOutMillivolts);
        fields.put("edge_op", profile.edgeOperation);
        fields.put("edge_exclusive", profile.edgeExclusive);
        fields.put("edge_ratio", profile.edgeRatioIndex);
        fields.put("voltage_ref", profile.voltageReferenceIndex);
        fields.put("zero_point", profile.zeroPointIndex);
        fields.put("invert_output", profile.invertOutput);
        fields.put("contrast", profile.contrastLevel);
        fields.put("dither", profile.ditherPattern);
        fields.put("dither_highlight", profile.ditherHighLight);
        fields.put("palette_id", profile.paletteId);
        fields.put("effect_mode", profile.effectModeOrdinal);
        fields.put("effect_strength", profile.effectStrength);
        fields.put("auto", profile.autoEnabled);
        fields.put("snap", profile.snap);
        return fields;
    }

    private void toast(String message) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
