package com.mraulio.gbcameramanager.ui.settings;

import static com.mraulio.gbcameramanager.utils.StaticValues.exportSquare;
import static com.mraulio.gbcameramanager.utils.StaticValues.sortPalettesByUsage;
import static com.mraulio.gbcameramanager.utils.Utils.backupDatabase;
import static com.mraulio.gbcameramanager.utils.Utils.clearExportTreeUri;
import static com.mraulio.gbcameramanager.utils.Utils.getExportLocationSummary;
import static com.mraulio.gbcameramanager.utils.Utils.persistBackupTreeUri;
import static com.mraulio.gbcameramanager.utils.Utils.persistExportTreeUri;
import static com.mraulio.gbcameramanager.utils.Utils.restartApplication;
import static com.mraulio.gbcameramanager.utils.Utils.showDbBackups;
import static com.mraulio.gbcameramanager.utils.Utils.sortPalettes;
import static com.mraulio.gbcameramanager.utils.Utils.toast;

import android.app.AlertDialog;
import android.net.Uri;
import android.content.Intent;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Build;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.Spinner;

import com.google.android.material.button.MaterialButtonToggleGroup;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.media3.common.util.UnstableApi;

import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.backup.AutomaticBackupScheduler;
import com.mraulio.gbcameramanager.backup.MediaBackup;
import com.mraulio.gbcameramanager.gimbal.GimbalInputDiagnostic;
import com.mraulio.gbcameramanager.samba.SambaConfigStore;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import com.mraulio.gbcameramanager.samba.SambaSyncScheduler;
import com.mraulio.gbcameramanager.ui.gallery.GalleryFragment;
import com.mraulio.gbcameramanager.MainActivity;
import com.mraulio.gbcameramanager.utils.AppFileLogger;
import com.mraulio.gbcameramanager.utils.AppTask;
import com.mraulio.gbcameramanager.utils.StaticValues;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

@UnstableApi
public class SettingsFragment extends Fragment {
    SharedPreferences.Editor editor = StaticValues.sharedPreferences.edit();
    private boolean userSelect = false;
    private boolean userSelectPage = false;
    private boolean userSelectLocale = false;
    private final ActivityResultLauncher<Uri> backupDownloadsLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri == null || !isAdded()) return;
                androidx.documentfile.provider.DocumentFile folder =
                        androidx.documentfile.provider.DocumentFile.fromTreeUri(requireContext(), uri);
                if (folder == null || !"GBCamera Manager".equals(folder.getName())
                        || !"com.android.externalstorage.documents".equals(uri.getAuthority())
                        || !"primary:Download/GBCamera Manager".equals(
                                android.provider.DocumentsContract.getTreeDocumentId(uri))) {
                    com.mraulio.gbcameramanager.utils.Utils.toast(requireContext(),
                            getString(R.string.automatic_backup_folder_invalid));
                    return;
                }
                try {
                    requireContext().getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    AutomaticBackupScheduler.preferences(requireContext()).edit()
                            .putString(MediaBackup.DOWNLOAD_TREE, uri.toString()).apply();
                    if (AutomaticBackupScheduler.preferences(requireContext())
                            .getBoolean(AutomaticBackupScheduler.ENABLED, true))
                        AutomaticBackupScheduler.backupNow(requireContext());
                } catch (SecurityException error) {
                    android.util.Log.e("SettingsFragment", "Cannot access backup source folder", error);
                    com.mraulio.gbcameramanager.utils.Utils.toast(requireContext(),
                            getString(R.string.automatic_backup_error, getString(R.string.automatic_backup_never), error.getMessage()));
                }
            });
    private final ActivityResultLauncher<String[]> backupMediaPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (isAdded()) {
                    boolean enabled = AutomaticBackupScheduler.preferences(requireContext())
                            .getBoolean(AutomaticBackupScheduler.ENABLED, true);
                    AutomaticBackupScheduler.configure(requireContext(), enabled);
                    if (enabled) AutomaticBackupScheduler.backupNow(requireContext());
                }
            });
    private final ActivityResultLauncher<Uri> backupTreePickerLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(),
            this::handleBackupTreeSelected
    );
        private final ActivityResultLauncher<Uri> exportTreePickerLauncher = registerForActivityResult(
            new ActivityResultContracts.OpenDocumentTree(),
            this::handleExportTreeSelected
        );

    public View onCreateView(@NonNull LayoutInflater inflater,
                             ViewGroup container, Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_settings, container, false);
        Spinner spinnerExport = view.findViewById(R.id.spExportSize);
        Spinner spinnerImages = view.findViewById(R.id.spImagesPage);
        Spinner spinnerLanguage = view.findViewById(R.id.spLanguage);
        Spinner spinnerLocale = view.findViewById(R.id.sp_locale_date);
        MaterialButtonToggleGroup tgExportFormat = view.findViewById(R.id.tgExportFormat);
        tgExportFormat.check(StaticValues.exportPng ? R.id.btnPng : R.id.btnTxt);
        tgExportFormat.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) return;
            boolean exportPng = checkedId == R.id.btnPng;
            StaticValues.exportPng = exportPng;
            editor.putBoolean("export_as_png", exportPng);
            editor.apply();
            recordSettingChanged("export_as_png", exportPng);
            spinnerExport.setEnabled(exportPng);
        });
        CheckBox cbPrint = view.findViewById(R.id.cbPrint);
        CheckBox cbPaperize = view.findViewById(R.id.cbPaperize);
        CheckBox cbMagicCheck = view.findViewById(R.id.cbMagic);
        CheckBox cbExportMetadata = view.findViewById(R.id.cb_export_metadata);
        CheckBox cbRotation = view.findViewById(R.id.cbRotation);
        CheckBox cbAlwaysDefaultFrame = view.findViewById(R.id.cb_always_default_frame);
        CheckBox cbSquare = view.findViewById(R.id.cbSquare);
        CheckBox cbShowExtraGallery = view.findViewById(R.id.cb_extra_gallery);
        CheckBox cbShowGbStorage = view.findViewById(R.id.cb_gbstorage);
        Button btnExportDB = view.findViewById(R.id.btnExportDB);
        Button btnRestoreDB = view.findViewById(R.id.btnRestoreDB);
        view.findViewById(R.id.btnChooseBackupFolder).setOnClickListener(v -> backupTreePickerLauncher.launch(null));
        CheckBox automaticBackup = view.findViewById(R.id.cbAutomaticBackup);
        TextView automaticBackupStatus = view.findViewById(R.id.tvAutomaticBackupStatus);
        SharedPreferences backupPreferences = AutomaticBackupScheduler.preferences(requireContext());
        Runnable updateBackupStatus = () -> {
            String status = backupPreferences.getString(AutomaticBackupScheduler.STATUS, "");
            long lastSuccess = backupPreferences.getInt(AutomaticBackupScheduler.FULL_BACKUP_VERSION, 0) == 1
                    ? backupPreferences.getLong(AutomaticBackupScheduler.LAST_SUCCESS, 0) : 0;
            String date = lastSuccess == 0 ? getString(R.string.automatic_backup_never)
                    : android.text.format.DateFormat.getDateFormat(requireContext()).format(new java.util.Date(lastSuccess))
                    + " " + android.text.format.DateFormat.getTimeFormat(requireContext()).format(new java.util.Date(lastSuccess));
            if (status.isEmpty() || status.equals("success")) {
                automaticBackupStatus.setText(getString(R.string.automatic_backup_status, date));
            } else {
                automaticBackupStatus.setText(getString(R.string.automatic_backup_error, date, status));
            }
        };
        automaticBackup.setChecked(backupPreferences.getBoolean(AutomaticBackupScheduler.ENABLED, true));
        automaticBackup.setOnCheckedChangeListener((button, checked) ->
                AutomaticBackupScheduler.configure(requireContext(), checked));
        view.findViewById(R.id.btnAutomaticBackupPermissions).setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                backupMediaPermissionLauncher.launch(new String[]{android.Manifest.permission.READ_MEDIA_IMAGES,
                        android.Manifest.permission.READ_MEDIA_VIDEO});
            } else {
                backupMediaPermissionLauncher.launch(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE});
            }
        });
        view.findViewById(R.id.btnAutomaticBackupFolder).setOnClickListener(v -> backupDownloadsLauncher.launch(null));
        SharedPreferences.OnSharedPreferenceChangeListener backupListener = (preferences, key) -> updateBackupStatus.run();
        backupPreferences.registerOnSharedPreferenceChangeListener(backupListener);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) { }
            @Override
            public void onViewDetachedFromWindow(View v) {
                backupPreferences.unregisterOnSharedPreferenceChangeListener(backupListener);
            }
        });
        updateBackupStatus.run();
        Button btnConfigureSambaSync = view.findViewById(R.id.btnConfigureSambaSync);
        Button btnChooseExportFolder = view.findViewById(R.id.btnChooseExportFolder);
        Button btnResetExportFolder = view.findViewById(R.id.btnResetExportFolder);
        TextView tvExportLocationValue = view.findViewById(R.id.tvExportLocationValue);
        CheckBox cbSortPalettes = view.findViewById(R.id.sw_sort_palettes);
        cbSortPalettes.setChecked(sortPalettesByUsage);
        StaticValues.currentFragment = StaticValues.CURRENT_FRAGMENT.SETTINGS;

        cbExportMetadata.setChecked(StaticValues.exportMetadata);
        cbExportMetadata.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    editor.putBoolean("export_metadata", true);
                    StaticValues.exportMetadata = true;
                } else {
                    editor.putBoolean("export_metadata", false);
                    StaticValues.exportMetadata = false;
                }
                editor.apply();
                recordSettingChanged("export_metadata", isChecked);
            }
        });
        cbPrint.setChecked(StaticValues.printingEnabled);
        cbPrint.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    editor.putBoolean("print_enabled", true);
                    StaticValues.printingEnabled = true;
                } else {
                    editor.putBoolean("print_enabled", false);
                    StaticValues.printingEnabled = false;
                }
                editor.apply();
                recordSettingChanged("print_enabled", isChecked);
            }
        });

        cbPaperize.setChecked(StaticValues.showPaperizeButton);
        cbPaperize.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    editor.putBoolean("show_paperize_button", true);
                    StaticValues.showPaperizeButton = true;
                } else {
                    editor.putBoolean("show_paperize_button", false);
                    StaticValues.showPaperizeButton = false;
                }
                editor.apply();
                recordSettingChanged("show_paperize_button", isChecked);
            }
        });
        cbSquare.setChecked(exportSquare);
        cbSquare.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    editor.putBoolean("export_square", true);
                    exportSquare = true;
                } else {
                    editor.putBoolean("export_square", false);
                    exportSquare = false;
                }
                editor.apply();
                recordSettingChanged("export_square", isChecked);
            }
        });



        cbMagicCheck.setChecked(StaticValues.magicCheck);
        cbMagicCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    StaticValues.magicCheck = true;
                    editor.putBoolean("magic_check", true);
                } else {
                    StaticValues.magicCheck = false;
                    editor.putBoolean("magic_check", false);
                }
                editor.apply();
                recordSettingChanged("magic_check", isChecked);
            }
        });

        cbShowExtraGallery.setChecked(StaticValues.showExtraGallery);
        cbShowExtraGallery.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    editor.putBoolean("show_extra_gallery", true);
                    StaticValues.showExtraGallery = true;
                } else {
                    editor.putBoolean("show_extra_gallery", false);
                    StaticValues.showExtraGallery = false;
                }
                editor.apply();
                recordSettingChanged("show_extra_gallery", isChecked);
                ((MainActivity) requireActivity()).updateNavigationView(R.id.nav_extra_gallery, StaticValues.showExtraGallery);
            }
        });

        cbShowGbStorage.setChecked(StaticValues.showGbStorage);
        cbShowGbStorage.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    editor.putBoolean("show_gbstorage", true);
                    StaticValues.showGbStorage = true;
                } else {
                    editor.putBoolean("show_gbstorage", false);
                    StaticValues.showGbStorage = false;
                }
                editor.apply();
                recordSettingChanged("show_gbstorage", isChecked);
                ((MainActivity) requireActivity()).updateNavigationView(R.id.nav_gbstorage, StaticValues.showGbStorage);
            }
        });



        List<Integer> sizesInteger = new ArrayList<>();
        sizesInteger.add(1);
        sizesInteger.add(2);
        sizesInteger.add(4);
        sizesInteger.add(5);
        sizesInteger.add(6);
        sizesInteger.add(8);
        sizesInteger.add(10);

        List<String> sizes = new ArrayList<>();
        sizes.add("1x");
        sizes.add("2x");
        sizes.add("4x");
        sizes.add("5x");
        sizes.add("6x");
        sizes.add("8x");
        sizes.add("10x");
        ArrayAdapter<String> adapter = new ArrayAdapter<>(getContext(),
                android.R.layout.simple_spinner_item, sizes);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerExport.setAdapter(adapter);
        spinnerExport.setSelection(sizesInteger.indexOf(StaticValues.exportSize));

        spinnerExport.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                // I set the export size on the Main activity int as the selected one
                StaticValues.exportSize = sizesInteger.get(position);
                editor.putInt("export_size", sizesInteger.get(position));
                editor.apply();
                recordSettingChanged("export_size", sizesInteger.get(position));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        List<Integer> sizesIntegerImages = new ArrayList<>();
        sizesIntegerImages.add(6);
        sizesIntegerImages.add(9);
        sizesIntegerImages.add(12);
        sizesIntegerImages.add(15);
        sizesIntegerImages.add(18);
        sizesIntegerImages.add(30);

        List<String> sizesImages = new ArrayList<>();
        sizesImages.add("6");
        sizesImages.add("9");
        sizesImages.add("12");
        sizesImages.add("15");
        sizesImages.add("18");
        sizesImages.add("30");

        ArrayAdapter<String> adapterImages = new ArrayAdapter<>(getContext(),
                android.R.layout.simple_spinner_item, sizesImages);
        adapterImages.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerImages.setAdapter(adapterImages);
        spinnerImages.setSelection(sizesIntegerImages.indexOf(StaticValues.imagesPage));
        spinnerImages.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (userSelectPage) {
                    // I set the export size on the Main activity int as the selected one
                    StaticValues.imagesPage = sizesIntegerImages.get(position);
                    editor.putInt("images_per_page", sizesIntegerImages.get(position));
                    GalleryFragment.currentPage = 0;
                    editor.putInt("current_page", 0);
                    editor.apply();
                    recordSettingChanged("images_per_page", sizesIntegerImages.get(position));
                } else {
                    userSelectPage = true; // Because the spinner executes an item selection on startup
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });


        List<String> langs = new ArrayList<>();
        langs.add("en");
        langs.add("es");
        langs.add("de");
        langs.add("fr");
        langs.add("pt");//Need to change this for the Brazilian Region. Works for now as it's the only Portuguse
        langs.add("ca");

        List<String> languages = new ArrayList<>();
        languages.add("English (default)");
        languages.add("Español");
        languages.add("Deutsch");
        languages.add("Français");
        languages.add("Português Brasileiro");
        languages.add("Català");

        ArrayAdapter<String> adapterLanguage = new ArrayAdapter<>(getContext(),
                android.R.layout.simple_spinner_item, languages);
        adapterLanguage.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);

        spinnerLanguage.setAdapter(adapterLanguage);
        spinnerLanguage.setSelection(langs.indexOf(StaticValues.languageCode));
        spinnerLanguage.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {

            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (userSelect) {
                    // I set the export size on the Main activity int as the selected one
                    StaticValues.languageCode = langs.get(position);
                    changeLanguage(langs.get(position));
                } else {
                    userSelect = true; // Because the spinner executes an item selection on startup
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        List<String> locales = new ArrayList<>();
        locales.add("yyyy-MM-dd");
        locales.add("yyyy-dd-MM");

        List<String> localeSpinner = new ArrayList<>();
        localeSpinner.add(getString(R.string.date_format_dmy));
        localeSpinner.add(getString(R.string.date_format_mdy));

        ArrayAdapter<String> adapterLocale = new ArrayAdapter<>(getContext(),
                android.R.layout.simple_spinner_item, localeSpinner);
        adapterLocale.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);

        spinnerLocale.setAdapter(adapterLocale);
        spinnerLocale.setSelection(locales.indexOf(StaticValues.dateLocale));
        spinnerLocale.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {

            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (userSelectLocale) {
                    // I set the export size on the Main activity int as the selected one
                    StaticValues.dateLocale = locales.get(position);
                    editor.putString("date_locale", locales.get(position));
                    editor.apply();
                    recordSettingChanged("date_locale", locales.get(position));
                } else {
                    userSelectLocale = true; // Because the spinner executes an item selection on startup
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });


        // Live camera options moved out of the live settings sheet: they are
        // plain preferences, read by the live view from the same file.
        SharedPreferences livePrefs = requireContext()
                .getSharedPreferences("LiveCamera", Context.MODE_PRIVATE);
        CheckBox cbLiveMicrophone = view.findViewById(R.id.cb_live_microphone);
        cbLiveMicrophone.setChecked(livePrefs.getBoolean("microphone", false));
        cbLiveMicrophone.setOnCheckedChangeListener((button, checked) ->
                livePrefs.edit().putBoolean("microphone", checked).apply());
        CheckBox cbLiveArchiveRaw = view.findViewById(R.id.cb_live_archive_raw);
        cbLiveArchiveRaw.setChecked(livePrefs.getBoolean("archive_raw", false));
        cbLiveArchiveRaw.setOnCheckedChangeListener((button, checked) ->
                livePrefs.edit().putBoolean("archive_raw", checked).apply());
        // Insta360 Flow gimbal shutter / zoom-wheel control (opt-in; read per
        // event by GimbalInputMapper from this same file).
        CheckBox cbGimbalShutter = view.findViewById(R.id.cb_gimbal_shutter);
        cbGimbalShutter.setChecked(livePrefs.getBoolean("gimbal_shutter", false));
        cbGimbalShutter.setOnCheckedChangeListener((button, checked) ->
                livePrefs.edit().putBoolean("gimbal_shutter", checked).apply());

        cbRotation.setChecked(StaticValues.showRotationButton);
        cbRotation.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    editor.putBoolean("rotation_button", true);
                    StaticValues.showRotationButton = true;
                } else {
                    editor.putBoolean("rotation_button", false);
                    StaticValues.showRotationButton = false;
                }
                editor.apply();
                recordSettingChanged("rotation_button", isChecked);
            }
        });

        cbAlwaysDefaultFrame.setChecked(StaticValues.alwaysDefaultFrame);
        cbAlwaysDefaultFrame.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    editor.putBoolean("always_default_frame", true);
                    StaticValues.alwaysDefaultFrame = true;
                } else {
                    editor.putBoolean("always_default_frame", false);
                    StaticValues.alwaysDefaultFrame = false;
                }
                editor.apply();
                recordSettingChanged("always_default_frame", isChecked);
            }
        });

        cbSortPalettes.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editor.putBoolean("sort_palettes_by_usage", cbSortPalettes.isChecked());
                StaticValues.sortPalettesByUsage = cbSortPalettes.isChecked();
                editor.apply();
                recordSettingChanged("sort_palettes_by_usage", cbSortPalettes.isChecked());
                sortPalettes();
            }
        });

        btnExportDB.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                backupDatabase(getContext());
                // Telemetry: db backup export flow ran to completion
                JSONObject backupPayload = new JSONObject();
                try {
                    backupPayload.put("success", true);
                } catch (JSONException ignored) {
                }
                Telemetry.record("db_backup_exported", backupPayload);
            }
        });
        btnRestoreDB.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                boolean backupsShown = showDbBackups(getContext(), getActivity());
                // Telemetry: restore flow result (restorable backups found and shown)
                JSONObject restorePayload = new JSONObject();
                try {
                    restorePayload.put("success", backupsShown);
                } catch (JSONException ignored) {
                }
                Telemetry.record("db_backup_restored", restorePayload);
                if (!backupsShown) {
                    backupTreePickerLauncher.launch(null);
                }
            }
        });

        tvExportLocationValue.setText(getExportLocationSummary(requireContext()));
        btnChooseExportFolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportTreePickerLauncher.launch(null);
            }
        });
        btnResetExportFolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearExportTreeUri(requireContext());
                // Telemetry: export folder reset to default
                JSONObject folderPayload = new JSONObject();
                try {
                    folderPayload.put("action", "reset");
                } catch (JSONException ignored) {
                }
                Telemetry.record("export_folder_changed", folderPayload);
                tvExportLocationValue.setText(getExportLocationSummary(requireContext()));
            }
        });
        btnConfigureSambaSync.setOnClickListener(v -> showSambaSyncDialog());

        Button btnShareAppLogs = view.findViewById(R.id.btnShareAppLogs);
        btnShareAppLogs.setOnClickListener(v -> {
            // Telemetry: user requested sharing the app logs
            Telemetry.record("app_logs_shared", new JSONObject());
            shareAppLogs();
        });

        // Insta360 Flow 2 compatibility diagnostic. Inert until the user starts
        // its test mode. See GimbalInputDiagnostic for what it does.
        view.findViewById(R.id.btnGimbalInputDiagnostic).setOnClickListener(v ->
                GimbalInputDiagnostic.show(requireActivity()));

        CheckBox telemetryToggle = view.findViewById(R.id.cbTelemetry);
        TextView telemetryStatus = view.findViewById(R.id.tvTelemetryStatus);
        telemetryToggle.setChecked(Telemetry.isEnabled(requireContext()));
        telemetryToggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
            Telemetry.setEnabled(requireContext(), isChecked);
            updateTelemetryStatus(telemetryStatus);
        });
        view.findViewById(R.id.btnTelemetryResetId).setOnClickListener(v -> {
            Telemetry.resetInstallId(requireContext());
            telemetryStatus.setText(R.string.telemetry_reset_done);
        });
        updateTelemetryStatus(telemetryStatus);

        return view;
    }

    // Telemetry: whitelist-only setting change reporting
    private void recordSettingChanged(String key, Object value) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("key", key);
            payload.put("value", value);
        } catch (JSONException ignored) {
        }
        Telemetry.record("setting_changed", payload);
    }

    private void updateTelemetryStatus(TextView status) {
        if (!Telemetry.isEnabled(requireContext())) {
            status.setText(R.string.telemetry_status_disabled);
            return;
        }
        int pending = Telemetry.pendingCount(requireContext());
        status.setText(getString(R.string.telemetry_status_pending, pending));
    }

    private void shareAppLogs() {
        new AppTask<Void, Void, File>() {
            private Exception error;

            @Override
            protected File doInBackground(Void... params) {
                try {
                    return AppFileLogger.exportForSharing(requireContext());
                } catch (Exception e) {
                    error = e;
                    return null;
                }
            }

            @Override
            protected void onPostExecute(File logExport) {
                if (error != null) {
                    Log.e("Settings", "Could not export application logs", error);
                    toast(getContext(), getString(R.string.share_logs_error,
                            error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
                    return;
                }
                if (logExport == null) {
                    toast(getContext(), getString(R.string.share_logs_empty));
                    return;
                }
                try {
                    AppFileLogger.share(requireContext(), logExport);
                } catch (Exception e) {
                    Log.e("Settings", "Could not share application logs", e);
                    toast(getContext(), getString(R.string.share_logs_error, e.getMessage()));
                }
            }
        }.execute();
    }

    private void showSambaSyncDialog() {
        SambaConfigStore.Config config = SambaConfigStore.load(requireContext());
        View settings = getLayoutInflater().inflate(R.layout.dialog_samba_sync, null, false);
        EditText server = settings.findViewById(R.id.etSambaServer);
        EditText share = settings.findViewById(R.id.etSambaShare);
        EditText directory = settings.findViewById(R.id.etSambaDirectory);
        EditText domain = settings.findViewById(R.id.etSambaDomain);
        EditText username = settings.findViewById(R.id.etSambaUsername);
        EditText password = settings.findViewById(R.id.etSambaPassword);
        CheckBox enabled = settings.findViewById(R.id.cbSambaSyncEnabled);
        TextView status = settings.findViewById(R.id.tvSambaSyncStatus);
        server.setText(config.server);
        share.setText(config.share);
        directory.setText(config.remoteDirectory);
        domain.setText(config.domain);
        username.setText(config.username);
        password.setText(config.password);
        enabled.setChecked(config.enabled);
        status.setText(SambaConfigStore.syncStatus(requireContext()));

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.samba_sync_title)
                .setView(settings)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.samba_sync_save, null)
                .setNeutralButton(R.string.samba_sync_now, null)
                .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                try {
                    saveSambaConfiguration(server, share, directory, domain, username, password, enabled.isChecked());
                    SambaSyncScheduler.configure(requireContext(), enabled.isChecked());
                    status.setText(enabled.isChecked() ? getString(R.string.samba_sync_scheduled)
                            : getString(R.string.samba_sync_disabled));
                } catch (Exception e) {
                    status.setText(getString(R.string.samba_sync_config_error, e.getMessage()));
                }
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(button -> {
                try {
                    enabled.setChecked(true);
                    saveSambaConfiguration(server, share, directory, domain, username, password, true);
                    SambaSyncScheduler.configure(requireContext(), true);
                    SambaSyncScheduler.syncNow(requireContext());
                    status.setText(R.string.samba_sync_queued);
                } catch (Exception e) {
                    status.setText(getString(R.string.samba_sync_config_error, e.getMessage()));
                }
            });
        });
        dialog.show();
    }

    private void saveSambaConfiguration(EditText server, EditText share, EditText directory,
                                        EditText domain, EditText username, EditText password,
                                        boolean enabled) throws Exception {
        SambaConfigStore.save(requireContext(), server.getText().toString(), share.getText().toString(),
                directory.getText().toString(), domain.getText().toString(), username.getText().toString(),
                password.getText().toString(), enabled);
    }

    private void changeLanguage(String languageCode) {
        editor.putString("language", languageCode);
        editor.commit();
        recordSettingChanged("language", languageCode);
        restartApplication(getContext());
    }

    private void handleBackupTreeSelected(Uri treeUri) {
        if (treeUri == null) {
            return;
        }

        persistBackupTreeUri(getContext(), treeUri);
        if (!showDbBackups(getContext(), getActivity())) {
            com.mraulio.gbcameramanager.utils.Utils.toast(getContext(), getString(R.string.toast_no_backups_found));
        }
    }

    private void handleExportTreeSelected(Uri treeUri) {
        if (treeUri == null) {
            return;
        }

        persistExportTreeUri(requireContext(), treeUri);
        // Telemetry: export folder chosen by the user
        JSONObject folderPayload = new JSONObject();
        try {
            folderPayload.put("action", "chosen");
        } catch (JSONException ignored) {
        }
        Telemetry.record("export_folder_changed", folderPayload);
        View root = getView();
        if (root != null) {
            TextView tvExportLocationValue = root.findViewById(R.id.tvExportLocationValue);
            tvExportLocationValue.setText(getExportLocationSummary(requireContext()));
        }
    }


}