package com.mraulio.gbcameramanager;

import static com.mraulio.gbcameramanager.ui.extraGallery.ExtraGalleryFragment.egf;
import static com.mraulio.gbcameramanager.ui.extraGallery.ExtraGalleryFragment.selectionModeExtra;
import static com.mraulio.gbcameramanager.ui.extraGallery.ExtraGalleryFragment.showInfoExtra;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.hideSelectionOptions;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.selectionMode;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.showInfo;
import static com.mraulio.gbcameramanager.utils.Utils.createNotificationChannel;
import static com.mraulio.gbcameramanager.utils.Utils.frameGroupSorting;
import static com.mraulio.gbcameramanager.utils.Utils.hashFrames;
import static com.mraulio.gbcameramanager.utils.Utils.sortPalettes;
import static com.mraulio.gbcameramanager.utils.Utils.toast;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ComponentCallbacks2;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import com.mraulio.gbcameramanager.utils.AppFileLogger;
import com.mraulio.gbcameramanager.gbxcart.SensorCalibration;
import com.mraulio.gbcameramanager.gimbal.GimbalInputDiagnostic;
import com.mraulio.gbcameramanager.gimbal.GimbalInputMapper;
import com.mraulio.gbcameramanager.utils.AppTask;
import com.mraulio.gbcameramanager.utils.CrashReportStore;
import android.os.Build;
import android.util.Log;
import android.os.Bundle;
import android.os.LocaleList;
import android.view.Menu;
import android.view.MenuItem;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import static android.os.Build.VERSION.SDK_INT;

import com.google.android.material.navigation.NavigationView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.navigation.NavController;
import androidx.navigation.NavDestination;
import androidx.navigation.Navigation;
import androidx.navigation.ui.AppBarConfiguration;
import androidx.navigation.ui.NavigationUI;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.appcompat.app.AppCompatActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.room.Room;
import androidx.media3.common.util.UnstableApi;

import com.mraulio.gbcameramanager.utils.LoadingDialog;
import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.utils.UncaughtExceptionHandler;
import com.mraulio.gbcameramanager.utils.Utils;
import com.mraulio.gbcameramanager.utils.StartCreation;
import com.mraulio.gbcameramanager.databinding.ActivityMainBinding;
import com.mraulio.gbcameramanager.db.AppDatabase;
import com.mraulio.gbcameramanager.db.FrameDao;
import com.mraulio.gbcameramanager.db.ImageDao;
import com.mraulio.gbcameramanager.db.PaletteDao;
import com.mraulio.gbcameramanager.model.GbcFrame;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.diagnostics.DiagnosticReportReview;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import org.json.JSONException;
import org.json.JSONObject;
import com.mraulio.gbcameramanager.backup.AutomaticBackupScheduler;
import com.mraulio.gbcameramanager.model.GbcPalette;
import com.mraulio.gbcameramanager.ui.gallery.GalleryFragment;
import com.mraulio.gbcameramanager.ui.gbstorage.GoogleDriveSyncManager;
import com.mraulio.gbcameramanager.ui.importFile.JsonReader;
import com.mraulio.gbcameramanager.ui.usbserial.CameraUsbDevices;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@UnstableApi
public class MainActivity extends AppCompatActivity implements GoogleDriveSyncManager.AuthorizationHost {

    private AppBarConfiguration mAppBarConfiguration;
    private ActivityMainBinding binding;
    private NavigationView navigationView;
    Uri mUri;
    NavController mNavController;
    boolean mAnyImage = true;
    boolean mOpenedFromUsb = false;
    /** Debug-only adb hook extra, e.g. `am start -n <pkg>/.MainActivity --es gbcam.action live`. */
    static final String EXTRA_GBC_ACTION = "gbcam.action";
    private String gbcDebugAction;
    LoadingDialog mLoadDialog;
    public static boolean pressBack = true;
    public static boolean doneLoading = false;

    /** Runnables deferred until the startup loading finishes (main thread only). */
    private static final List<Runnable> whenLoadedRunnables = new ArrayList<>();

    /**
     * Runs the runnable now when the startup loading is done, otherwise
     * defers it until the load finishes (or fails). Called on the main
     * thread only. Used by the camera fragment to auto-open the live view
     * only after the palettes and the gallery are ready - starting earlier
     * makes it abort for lack of palettes and drops the user on the reader
     * interface.
     */
    public static void whenLoaded(Runnable runnable) {
        if (doneLoading) {
            runnable.run();
        } else {
            whenLoadedRunnables.add(runnable);
        }
    }

    /** Marks the loading done and runs everything deferred through it. */
    private static void finishStartupLoading() {
        doneLoading = true;
        runWhenLoadedQueue();
    }

    private static void runWhenLoadedQueue() {
        List<Runnable> pending = new ArrayList<>(whenLoadedRunnables);
        whenLoadedRunnables.clear();
        for (Runnable runnable : pending) {
            runnable.run();
        }
    }
    public static UsbManager manager;
    public static boolean openedFromFile = false;
    private final ActivityResultLauncher<IntentSenderRequest> googleDriveAuthorizationLauncher =
            registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(), result -> {
                if (result.getData() != null) {
                    GoogleDriveSyncManager.handleAuthorizationResult(this, result.getData());
                } else {
                    GoogleDriveSyncManager.handleAuthorizationCancelled(this);
                }
            });

    @Override
    public void launchGoogleDriveAuthorization(PendingIntent pendingIntent) {
        googleDriveAuthorizationLauncher.launch(new IntentSenderRequest.Builder(pendingIntent.getIntentSender()).build());
    }

    /**
     * Offers to share the crash trace saved by the UncaughtExceptionHandler in a
     * previous run, so a launch crash can be reported without adb access. The
     * report is kept until it is shared or discarded.
     */
    private void showPendingCrashReport() {
        final String report = CrashReportStore.pending(this);
        if (report == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.crash_report_title);
        builder.setMessage(CrashReportStore.forDialog(report));
        builder.setPositiveButton(R.string.crash_report_share, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                final Context context = MainActivity.this;
                CrashReportStore.clear(context);
                // The full log (rotated and current capture) is exported off the UI thread;
                // a failure keeps the text-only report.
                new AppTask<Void, Void, Intent>() {
                    @Override
                    protected Intent doInBackground(Void... params) {
                        File logExport = null;
                        try {
                            logExport = AppFileLogger.exportForSharing(context);
                        } catch (IOException | RuntimeException e) {
                            Log.w("MainActivity", "Could not export the application log for the crash report", e);
                        }
                        return CrashReportStore.shareIntent(context, report, logExport);
                    }

                    @Override
                    protected void onPostExecute(Intent intent) {
                        startActivity(Intent.createChooser(intent, getString(R.string.crash_report_share)));
                    }
                }.execute();
            }
        });
        builder.setNegativeButton(R.string.crash_report_discard, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                CrashReportStore.clear(MainActivity.this);
            }
        });
        builder.show();
    }

    private void handleIncomingIntent(@Nullable Intent intent) {
        if (intent == null) {
            return;
        }

        String action = intent.getAction();
        String type = intent.getType();
        mUri = intent.getData();
        if (mUri == null) {
            mUri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        }

        openedFromFile = (Intent.ACTION_VIEW.equals(action) || Intent.ACTION_SEND.equals(action)) && type != null;
        mOpenedFromUsb = UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)
            || intent.hasExtra(UsbManager.EXTRA_DEVICE);
        if (BuildConfig.DEBUG) {
            gbcDebugAction = intent.getStringExtra(EXTRA_GBC_ACTION);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The app follows the system rotation: landscape is a first-class
        // orientation everywhere, and MainActivity handles the orientation
        // config changes itself so a turn never recreates the activity (the
        // USB stream, the live camera and the recordings must survive it).

        manager = (UsbManager) getSystemService(Context.USB_SERVICE);

        //Unhandled Exception Manager. The application context outlives every
        //activity; keeping the activity here would leak its whole view tree
        //for the life of the process.
        Thread.setDefaultUncaughtExceptionHandler(new UncaughtExceptionHandler(getApplicationContext()));

        //Full application log capture, shareable from Settings after a session.
        AppFileLogger.start(this);

        //Offer to share a crash captured during a previous run (no adb needed).
        showPendingCrashReport();

        //Opt-in usage telemetry: consent dialog on first launch, then the
        //anonymous events queue (see telemetry/ here and the gbcamera-telemetry repo).
        Telemetry.init(getApplicationContext());
        Telemetry.maybeShowConsent(this);
        if (Telemetry.isEnabled(this)) {
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("manufacturer", Build.MANUFACTURER);
                telemetryPayload.put("model", Build.MODEL);
                telemetryPayload.put("android_api", Build.VERSION.SDK_INT);
            } catch (JSONException ignored) {
            }
            Telemetry.record("app_open", telemetryPayload);
            // Drain the queue at launch (not only when the app goes to
            // the background): updates are frequent right now, so a
            // short visit must still get yesterday's events out.
            Telemetry.requestFlush(this);
        }

        //Release detection for the sideloaded channels (GitHub Releases /
        //Discord): at every launch (one-hour floor), offer the newest APK
        //in a dialog. Store-installed copies (Play, F-Droid) skip the
        //check by themselves.
        com.mraulio.gbcameramanager.utils.UpdateChecker.maybeCheckForUpdate(this);

        StaticValues.sharedPreferences = getSharedPreferences("Preferences", Context.MODE_PRIVATE);
        Utils.configureStorage(this);
        SharedPreferences.Editor editor = StaticValues.sharedPreferences.edit();

        StaticValues.exportSize = StaticValues.sharedPreferences.getInt("export_size", 10);
        StaticValues.imagesPage = StaticValues.sharedPreferences.getInt("images_per_page", 12);
        StaticValues.exportPng = StaticValues.sharedPreferences.getBoolean("export_as_png", true);
        StaticValues.showPaperizeButton = StaticValues.sharedPreferences.getBoolean("show_paperize_button", false);
        StaticValues.printingEnabled = StaticValues.sharedPreferences.getBoolean("print_enabled", false);
        StaticValues.magicCheck = StaticValues.sharedPreferences.getBoolean("magic_check", true);
        StaticValues.showRotationButton = StaticValues.sharedPreferences.getBoolean("rotation_button", true);
        StaticValues.customColorPaper = StaticValues.sharedPreferences.getInt("custom_paper_color", Color.WHITE);
        StaticValues.exportSquare = StaticValues.sharedPreferences.getBoolean("export_square", false);
        StaticValues.sortMode = StaticValues.sharedPreferences.getString("sort_by_date", StaticValues.SORT_MODE.CREATION_DATE.name());
        StaticValues.defaultPaletteId = StaticValues.sharedPreferences.getString("default_palette_id", "bw");
        StaticValues.defaultFrameId = StaticValues.sharedPreferences.getString("default_frame_id", "gbcam01");
        StaticValues.dateLocale = StaticValues.sharedPreferences.getString("date_locale", "yyyy-MM-dd");
        StaticValues.exportMetadata = StaticValues.sharedPreferences.getBoolean("export_metadata", false);
        StaticValues.alwaysDefaultFrame = StaticValues.sharedPreferences.getBoolean("always_default_frame", false);
        StaticValues.showExtraGallery = StaticValues.sharedPreferences.getBoolean("show_extra_gallery", false);
        StaticValues.showGbStorage = StaticValues.sharedPreferences.getBoolean("show_gbstorage", false);
        StaticValues.showGbStorageSyncIcons = StaticValues.sharedPreferences.getBoolean("gbstorage_show_sync_icons", false);
        StaticValues.gbStorageServerAddress = StaticValues.sharedPreferences.getString("gbstorage_server_address", "");
        StaticValues.gbStorageApiKey = StaticValues.sharedPreferences.getString("gbstorage_api_key", "");
        StaticValues.gbStorageTimestampSource = StaticValues.sharedPreferences.getString("gbstorage_timestamp_source", "creation_date");
        StaticValues.sortPalettesByUsage = StaticValues.sharedPreferences.getBoolean("sort_palettes_by_usage", false);
        StaticValues.inclusiveTags = StaticValues.sharedPreferences.getBoolean("inclusive_tags", true);


        StaticValues.filterMonth = StaticValues.sharedPreferences.getBoolean("date_filter_month", false);
        StaticValues.filterYear = StaticValues.sharedPreferences.getBoolean("date_filter_year", false);
        StaticValues.filterByDate = StaticValues.sharedPreferences.getBoolean("date_filter_by_date", false);
        StaticValues.dateFilter = StaticValues.sharedPreferences.getLong("date_filter", System.currentTimeMillis());

        if (StaticValues.sortMode != null) {
            try {
                StaticValues.sortModeEnum = StaticValues.SORT_MODE.valueOf(StaticValues.sortMode);
            } catch (IllegalArgumentException e) {
                // Corrupted/legacy preference value: fall back instead of crashing at launch.
                StaticValues.sortModeEnum = StaticValues.SORT_MODE.CREATION_DATE;
            }
        }
        StaticValues.sortDescending = StaticValues.sharedPreferences.getBoolean("sort_descending", false);
        StaticValues.selectedTags = StaticValues.sharedPreferences.getString("selected_tags", "");
        StaticValues.hiddenTags = StaticValues.sharedPreferences.getString("hidden_tags", "");

        String previousVersion = StaticValues.sharedPreferences.getString("previous_version", "0");
        GalleryFragment.currentPage = StaticValues.sharedPreferences.getInt("current_page", 0);
        //To get the locale on the first startup and set the def value
        Resources resources = getResources();
        LocaleList locales = null;
        Locale currentLocale = null;

        Configuration configuration = resources.getConfiguration();

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            locales = configuration.getLocales();
            currentLocale = locales.get(0);
        } else {
            //For SDK 23 or lower
            currentLocale = configuration.locale;
        }

        if (!currentLocale.getLanguage().equals("es") && !currentLocale.getLanguage().equals("en")
                && !currentLocale.getLanguage().equals("fr") && !currentLocale.getLanguage().equals("de") && !currentLocale.getLanguage().equals("pt") && !currentLocale.getLanguage().equals("ca")) {
            StaticValues.languageCode = "en";
        } else {
            StaticValues.languageCode = currentLocale.getLanguage();
        }

        String currentVersion = BuildConfig.VERSION_NAME;

        if (isNewerVersion(currentVersion, previousVersion)) {
            //App has been updated, do something if necessary
//            deleteImageCache(getBaseContext());
            // Update version name for future comparisons
            editor.putString("previous_version", currentVersion);
            editor.apply();
        }

        StaticValues.languageCode = StaticValues.sharedPreferences.getString("language", StaticValues.languageCode);
        Locale locale = new Locale(StaticValues.languageCode);
        Locale.setDefault(locale);

        configuration.setLocale(locale);
        resources.updateConfiguration(configuration, resources.getDisplayMetrics());

        StaticValues.db = Room.databaseBuilder(getApplicationContext(),
                        AppDatabase.class, "Database")
            .addMigrations(AppDatabase.MIGRATION_9_10)
                .build();
        AutomaticBackupScheduler.configure(this, AutomaticBackupScheduler.preferences(this)
                .getBoolean(AutomaticBackupScheduler.ENABLED, true));

        handleIncomingIntent(getIntent());
        if (savedInstanceState != null) {
            mOpenedFromUsb = savedInstanceState.getBoolean("mOpenedFromUsb", mOpenedFromUsb);
            openedFromFile = savedInstanceState.getBoolean("openedFromFile", openedFromFile);
            String savedUri = savedInstanceState.getString("mUri");
            if (savedUri != null) mUri = Uri.parse(savedUri);
        }


        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        setSupportActionBar(binding.appBarMain.toolbar);

        DrawerLayout drawer = binding.drawerLayout;
        navigationView = binding.navView;

        View headerView = navigationView.getHeaderView(0);
        TextView tvGit = headerView.findViewById(R.id.tvGit);
        TextView tvWiki = headerView.findViewById(R.id.tvWiki);

        tvGit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String wikiUrl = "https://github.com/Mraulio/GBCamera-Android-Manager";

                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(wikiUrl));

                if (intent.resolveActivity(getPackageManager()) != null) {
                    startActivity(intent);
                }
            }
        });

        tvWiki.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String gitUrl = "https://github.com/Mraulio/GBCamera-Android-Manager/wiki";

                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(gitUrl));

                if (intent.resolveActivity(getPackageManager()) != null) {
                    startActivity(intent);
                }
            }
        });

        mNavController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        StaticValues.fab = binding.appBarMain.fab;
        StaticValues.fab.hide();

        // Passing each menu ID as a set of Ids because each
        // menu should be considered as top level destinations.
        mAppBarConfiguration = new AppBarConfiguration.Builder(
            R.id.nav_camera,
            R.id.nav_gallery,
            R.id.nav_gbstorage)
                .setOpenableLayout(drawer)
                .build();

        if (!doneLoading) {
            mLoadDialog = new LoadingDialog(this, null);
            mLoadDialog.setLoadingDialogText(getString(R.string.loading));
            mLoadDialog.showDialog();
            new ReadDataAsyncTask().execute();
        }
        NavigationUI.setupActionBarWithNavController(this, mNavController, mAppBarConfiguration);
        NavigationUI.setupWithNavController(navigationView, mNavController);
        if (doneLoading) {
            openingFromIntent(mNavController);
        }
        mNavController.addOnDestinationChangedListener(new NavController.OnDestinationChangedListener() {
            @Override
            public void onDestinationChanged(@NonNull NavController navController, @NonNull NavDestination navDestination, @Nullable Bundle bundle) {
                invalidateOptionsMenu();
            }

        });

        requestPermissions();

        registerUsbHotPlugReceiver();

        Utils.makeDirs();
        createNotificationChannel(getBaseContext());
    }

    /**
     * App-level USB hot-plug: a reader attached while the app is open gets a non-intrusive
     * snackbar suggestion (only a fresh launch opens the camera automatically), and a reader
     * detached while the camera view is open sends the user back to the gallery.
     */
    private void registerUsbHotPlugReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        ContextCompat.registerReceiver(this, usbHotPlugReceiver, filter, ContextCompat.RECEIVER_EXPORTED);
    }

    private final BroadcastReceiver usbHotPlugReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (mNavController == null || isFinishing() || isDestroyed()) return;
            if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                // Cold starts through ACTION_USB_DEVICE_ATTACHED are handled by openingFromIntent.
                if (mOpenedFromUsb) return;
                if (!CameraUsbDevices.isCandidate(CameraUsbDevices.getDeviceExtra(intent, UsbManager.EXTRA_DEVICE))) return;
                NavDestination current = mNavController.getCurrentDestination();
                if (current == null || current.getId() == R.id.nav_camera) return;
                showReaderConnectedSnackbar();
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                NavDestination current = mNavController.getCurrentDestination();
                if (current == null || current.getId() != R.id.nav_camera) return;
                // Give the camera fragment time to run its own detach cleanup first.
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    if (isFinishing() || isDestroyed() || mNavController == null) return;
                    NavDestination afterCleanup = mNavController.getCurrentDestination();
                    if (afterCleanup != null && afterCleanup.getId() == R.id.nav_camera) {
                        mNavController.navigate(R.id.nav_gallery);
                    }
                }, 500);
            }
        }
    };

    private void showReaderConnectedSnackbar() {
        View anchor = findViewById(R.id.nav_host_fragment_content_main);
        if (anchor == null) anchor = binding.getRoot();
        com.google.android.material.snackbar.Snackbar.make(anchor,
                        getString(R.string.usb_reader_connected_snackbar),
                        com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                .setAction(getString(R.string.usb_reader_connected_open), v ->
                        mNavController.navigate(R.id.nav_camera))
                .show();
    }

    static boolean isNewerVersion(String candidate, String previous) {
        String[] candidateParts = candidate.split("\\.");
        String[] previousParts = previous == null ? new String[0] : previous.split("\\.");
        int componentCount = Math.max(candidateParts.length, previousParts.length);
        for (int index = 0; index < componentCount; index++) {
            int candidateComponent = parseVersionComponent(candidateParts, index);
            int previousComponent = parseVersionComponent(previousParts, index);
            if (candidateComponent != previousComponent) {
                return candidateComponent > previousComponent;
            }
        }
        return false;
    }

    private static int parseVersionComponent(String[] parts, int index) {
        if (index >= parts.length) {
            return 0;
        }
        try {
            String numericPrefix = parts[index].replaceAll("\\D.*$", "");
            return numericPrefix.isEmpty() ? 0 : Integer.parseInt(numericPrefix);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private void requestPermissions() {
        if (SDK_INT >= Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            // Permission is not granted
            // Ask for permission
            ActivityCompat.requestPermissions(this,
                new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                    1);
        }
    }

    private void openingFromIntent(NavController navController) {
        if (BuildConfig.DEBUG && gbcDebugAction != null) {
            handleDebugAction(navController, gbcDebugAction);
            gbcDebugAction = null;
            mOpenedFromUsb = false;
            openedFromFile = false;
            return;
        }
        if (openedFromFile) {
            openedFromFile = false;
            if (mUri != null) {
                Bundle bundle = new Bundle();
                bundle.putString("fileUri", mUri.toString());
                navController.navigate(R.id.nav_import, bundle);
            }
        } else if (mOpenedFromUsb) {
            UsbDevice device = CameraUsbDevices.getDeviceExtra(getIntent(), UsbManager.EXTRA_DEVICE);
            if (CameraUsbDevices.isCandidate(device)) {
                Bundle args = new Bundle();
                args.putString("cameraUsbDeviceName", device.getDeviceName());
                openCameraDestination(navController, args);
            } else {
                navController.navigate(R.id.nav_usbserial);
            }
            mOpenedFromUsb = false;
        }
        // Plain launcher starts need no redirect: nav_camera is the graph's start
        // destination, so the live view (reader or simulated phone camera) is the
        // home screen and the back gesture leaves the app from it.
    }

    /**
     * Navigation options for entry points that (re)open the camera destination:
     * a fresh camera instance replaces the start-destination instance instead of
     * stacking a second camera on the back stack.
     */
    private androidx.navigation.NavOptions replaceCameraStartOptions() {
        return new androidx.navigation.NavOptions.Builder()
                .setLaunchSingleTop(true)
                .setPopUpTo(R.id.nav_camera, true)
                .build();
    }

    /**
     * Opens the camera destination unless it is already current: nav_camera is the
     * graph's start destination and already holds a live camera instance, and
     * re-navigating over it with popUpTo(inclusive) while that entry is still
     * INITIALIZED (cold start) crashes Navigation. The skipped args only ever
     * restate what the start destination already does (openLiveCamera defaults to
     * true) or name the reader the live camera detects by itself.
     */
    private void openCameraDestination(NavController navController, Bundle args) {
        androidx.navigation.NavDestination current = navController.getCurrentDestination();
        if (current != null && current.getId() == R.id.nav_camera) {
            return;
        }
        navController.navigate(R.id.nav_camera, args, replaceCameraStartOptions());
    }

    /**
     * Debug-only headless entry point for adb testing, never active in release builds:
     *   adb shell am start -n <pkg>/.MainActivity --es gbcam.action live
     *   adb shell am start -n <pkg>/.MainActivity --es gbcam.action usb
     *   adb shell am start -n <pkg>/.MainActivity --es gbcam.action firmware
     *   adb shell am start -n <pkg>/.MainActivity --es gbcam.action probe
     *   adb shell am start -n <pkg>/.MainActivity --es gbcam.action calib
     * "live" opens the camera view and starts the live camera, "usb" opens the raw USB
     * view (which auto-starts the live camera like every arrival on this screen),
     * "firmware" flashes the bundled firmware without the confirmation dialog,
     * "probe" runs a raw CH340 baud/command sweep logged to logcat (tag GBFlashFwUpdate),
     * "calib" opens the camera view and toggles the phone/GB sensor calibration capture
     * (SensorCalibration, session under files/calibration/). Plain destinations also work
     * (gallery, community, extra, gbstorage, palettes, frames, import, savemanager, settings)
     * for adb-driven screenshots and UI tests.
     */
    private void handleDebugAction(NavController navController, String action) {
        Bundle args = new Bundle();
        switch (action) {
            case "live":
                args.putBoolean("openLiveCamera", true);
                openCameraDestination(navController, args);
                break;
            case "calib": {
                args.putBoolean("openLiveCamera", true);
                openCameraDestination(navController, args);
                if (SensorCalibration.isActive()) {
                    SensorCalibration.stop();
                    Toast.makeText(this, SensorCalibration.currentSessionDir() == null
                            ? "Calibration stopped"
                            : "Calibration stopped: " + SensorCalibration.currentSessionDir(),
                            Toast.LENGTH_LONG).show();
                } else {
                    SensorCalibration.start(this);
                    Toast.makeText(this, SensorCalibration.isActive()
                            ? "Calibration started: " + SensorCalibration.currentSessionDir()
                            : "Calibration could not start (see log)", Toast.LENGTH_LONG).show();
                }
                break;
            }
            case "firmware":
                args.putBoolean("openLiveCamera", false);
                args.putBoolean("firmwareOnStart", true);
                openCameraDestination(navController, args);
                if (navController.getCurrentDestination() != null
                        && navController.getCurrentDestination().getId() == R.id.nav_camera) {
                    // Cold start: the skipped navigation also skips firmwareOnStart;
                    // say so instead of flashing silently never.
                    android.util.Log.w("GBCamera Manager",
                            "gbcam.action=firmware ignored on a cold start already on the camera view");
                }
                break;
            case "probe":
                // raw CH340 baud/command sweep, results go to logcat (tag GBFlashFwUpdate)
                navController.navigate(R.id.nav_usbserial);
                if (manager != null) {
                    new Thread(() -> com.mraulio.gbcameramanager.gbxcart.GBFlashFirmwareUpdater
                            .probeReader(this, manager, (m, p) -> {}), "gbcam-probe").start();
                }
                break;
            case "gallery":
                navController.navigate(R.id.nav_gallery);
                break;
            case "community":
                navController.navigate(R.id.nav_community);
                break;
            case "extra":
                navController.navigate(R.id.nav_extra_gallery);
                break;
            case "gbstorage":
                navController.navigate(R.id.nav_gbstorage);
                break;
            case "palettes":
                navController.navigate(R.id.nav_palettes);
                break;
            case "frames":
                navController.navigate(R.id.nav_frames);
                break;
            case "import":
                navController.navigate(R.id.nav_import);
                break;
            case "savemanager":
                navController.navigate(R.id.nav_savmanager);
                break;
            case "settings":
                navController.navigate(R.id.nav_settings);
                break;
            case "usb":
            default:
                navController.navigate(R.id.nav_usbserial);
                break;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
        if (doneLoading && mNavController != null) {
            openingFromIntent(mNavController);
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE) {
            Utils.imageBitmapCache.evictAll();
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE) {
            Utils.deleteImageCache(this);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // Gimbal input diagnostic (Insta360 Flow 2 test): consumes key events
        // while its test mode runs, so a gimbal button can never reach the
        // normal UI. Inactive the call is a no-op.
        if (GimbalInputDiagnostic.dispatchKeyEvent(event)) {
            return true;
        }
        // Insta360 Flow shutter / zoom-wheel mapping (opt-in, live camera
        // only — see GimbalInputMapper).
        if (GimbalInputMapper.handleKeyEvent(event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        // Same diagnostic hook for joystick axes / zoom wheel events.
        if (GimbalInputDiagnostic.dispatchGenericMotionEvent(event)) {
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("mOpenedFromUsb", mOpenedFromUsb);
        outState.putBoolean("openedFromFile", openedFromFile);
        if (mUri != null) outState.putString("mUri", mUri.toString());
    }

    @Override
    protected void onStop() {
        // Flush the telemetry queue as soon as the app leaves the screen, so
        // light usage does not wait for the 20-event threshold or the daily
        // periodic flush (WorkManager still waits for an unmetered network).
        Telemetry.requestFlush(this);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (mLoadDialog != null) mLoadDialog.dismissDialog();
        try {
            unregisterReceiver(usbHotPlugReceiver);
        } catch (IllegalArgumentException ignored) {
            // onCreate aborted before the receiver was registered
        }
        SensorCalibration.stop();
        StaticValues.fab = null; // do not leak the destroyed activity through the static FAB
        super.onDestroy();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        switch (StaticValues.currentFragment) {
            case GALLERY:
                menu.clear(); // Cleans the current menu
                getMenuInflater().inflate(R.menu.gallery_menu, menu); // Inflates the menu
                if (StaticValues.fab != null) {
                    if (selectionMode[0]) {
                        StaticValues.fab.show();
                    } else {
                        StaticValues.fab.hide();
                    }
                }

                if (StaticValues.fab != null) {
                    Activity activity = this;
                    StaticValues.fab.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            hideSelectionOptions(activity);
                        }
                    });
                }
                break;

            case EXTRA_GALLERY:
                menu.clear(); // Cleans the current menu
                getMenuInflater().inflate(R.menu.extra_menu, menu); // Inflates the menu

                if (StaticValues.fab != null) {
                    if (selectionModeExtra) {
                        StaticValues.fab.show();
                    } else {
                        StaticValues.fab.hide();
                    }
                }
                if (showInfoExtra) {
                    menu.getItem(0).setIcon(R.drawable.ic_visibility_off);
                } else {
                    menu.getItem(0).setIcon(R.drawable.ic_visibility_on);
                }
                if (StaticValues.fab != null) {
                    Activity activity = this;
                    StaticValues.fab.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (egf != null) {
                                egf.hideSelectionOptionsExtra(activity);
                            }
                        }
                    });
                }
                break;
            case PALETTES:
            case SETTINGS:
            case SAVE_MANAGER:
            case USB_SERIAL:
            case IMPORT:
            case FRAMES:
            case COMMUNITY:
                menu.clear(); // Cleans the current menu
                if (StaticValues.fab != null) {
                    StaticValues.fab.hide();
                }
                menu.close();
                break;
            case GBSTORAGE:
                menu.clear();
                getMenuInflater().inflate(R.menu.gbstorage_menu, menu);
                break;
        }
        MenuItem diagnosticItem = menu.findItem(R.id.action_diagnostic_report);
        if (diagnosticItem == null) {
            diagnosticItem = menu.add(Menu.NONE, R.id.action_diagnostic_report, Menu.NONE,
                    R.string.diagnostic_report_menu);
        }
        diagnosticItem.setIcon(R.drawable.ic_bug_report);
        diagnosticItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        updateNavigationView(R.id.nav_extra_gallery, StaticValues.showExtraGallery);
        updateNavigationView(R.id.nav_gbstorage, StaticValues.showGbStorage);
        return super.onCreateOptionsMenu(menu);
    }

    private boolean galleryAppearanceActive;
    private int galleryOriginalStatusBarColor;
    private int galleryOriginalNavigationBarColor;
    private int galleryOriginalSystemUiVisibility;
    private boolean galleryOriginalNavigationContrast;
    private android.graphics.drawable.Drawable galleryOriginalBackground;
    private android.graphics.drawable.Drawable originalWindowBackground;
    private boolean galleryDarkWindowBackground;
    private boolean liveCameraDarkWindowBackground;
    private android.content.res.ColorStateList galleryOriginalFabBackgroundTint;
    private android.content.res.ColorStateList galleryOriginalFabImageTint;
    private androidx.coordinatorlayout.widget.CoordinatorLayout.Behavior<?> galleryOriginalContentBehavior;

    private void setDarkWindowBackground(boolean gallery, boolean active) {
        boolean wasDark = galleryDarkWindowBackground || liveCameraDarkWindowBackground;
        if (gallery) {
            galleryDarkWindowBackground = active;
        } else {
            liveCameraDarkWindowBackground = active;
        }
        boolean isDark = galleryDarkWindowBackground || liveCameraDarkWindowBackground;
        if (wasDark == isDark) return;
        if (isDark) {
            android.content.res.TypedArray windowStyle =
                    obtainStyledAttributes(new int[]{android.R.attr.windowBackground});
            try {
                originalWindowBackground = windowStyle.getDrawable(0);
            } finally {
                windowStyle.recycle();
            }
            getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK));
        } else {
            getWindow().setBackgroundDrawable(originalWindowBackground);
            originalWindowBackground = null;
        }
    }

    public void setLiveCameraWindowBackground(boolean active) {
        setDarkWindowBackground(false, active);
    }

    public void setGalleryAppearance(boolean active) {
        if (galleryAppearanceActive == active) return;
        android.view.Window window = getWindow();
        View decor = window.getDecorView();
        View content = binding.appBarMain.getRoot().findViewById(R.id.mainContent);
        androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams params =
                (androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) content.getLayoutParams();
        if (active) {
            galleryOriginalStatusBarColor = window.getStatusBarColor();
            galleryOriginalNavigationBarColor = window.getNavigationBarColor();
            galleryOriginalSystemUiVisibility = decor.getSystemUiVisibility();
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                galleryOriginalNavigationContrast = window.isNavigationBarContrastEnforced();
                window.setNavigationBarContrastEnforced(false);
            }
            galleryOriginalBackground = binding.appBarMain.getRoot().getBackground();
            setDarkWindowBackground(true, true);
            galleryOriginalFabBackgroundTint = binding.appBarMain.fab.getBackgroundTintList();
            galleryOriginalFabImageTint = binding.appBarMain.fab.getImageTintList();
            galleryOriginalContentBehavior = params.getBehavior();
            params.setBehavior(null);
            binding.appBarMain.mainAppBar.setVisibility(View.GONE);
            binding.appBarMain.getRoot().setBackgroundColor(android.graphics.Color.BLACK);
            binding.appBarMain.fab.setBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(android.graphics.Color.rgb(37, 37, 37)));
            binding.appBarMain.fab.setImageTintList(
                    android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE));
            window.setStatusBarColor(android.graphics.Color.BLACK);
            window.setNavigationBarColor(android.graphics.Color.BLACK);
            int flags = decor.getSystemUiVisibility() & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility(flags);
        } else {
            params.setBehavior(galleryOriginalContentBehavior);
            binding.appBarMain.mainAppBar.setVisibility(View.VISIBLE);
            binding.appBarMain.getRoot().setBackground(galleryOriginalBackground);
            setDarkWindowBackground(true, false);
            binding.appBarMain.fab.setBackgroundTintList(galleryOriginalFabBackgroundTint);
            binding.appBarMain.fab.setImageTintList(galleryOriginalFabImageTint);
            window.setStatusBarColor(galleryOriginalStatusBarColor);
            window.setNavigationBarColor(galleryOriginalNavigationBarColor);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                window.setNavigationBarContrastEnforced(galleryOriginalNavigationContrast);
            }
            int mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                mask |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility((decor.getSystemUiVisibility() & ~mask)
                    | (galleryOriginalSystemUiVisibility & mask));
            galleryOriginalBackground = null;
            galleryOriginalContentBehavior = null;
        }
        content.setLayoutParams(params);
        galleryAppearanceActive = active;
    }

    public void openGalleryNavigation() {
        binding.drawerLayout.openDrawer(androidx.core.view.GravityCompat.START);
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem multiEditItem = menu.findItem(R.id.action_multi_edit);
        if (multiEditItem != null) {
            multiEditItem.setVisible(StaticValues.currentFragment == StaticValues.CURRENT_FRAGMENT.GALLERY
                    && StaticValues.showEditMenuButton);
        }
        MenuItem infoItem = menu.findItem(R.id.action_toggle_info);
        if (infoItem != null && StaticValues.currentFragment == StaticValues.CURRENT_FRAGMENT.GALLERY) {
            infoItem.setIcon(showInfo ? R.drawable.ic_visibility_off : R.drawable.ic_visibility_on);
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_diagnostic_report) {
            DiagnosticReportReview.show(this);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }


    private class ReadDataAsyncTask extends AppTask<Void, Void, Void> {

        @Override
        protected Void doInBackground(Void... voids) {

            PaletteDao paletteDao = StaticValues.db.paletteDao();
            FrameDao frameDao = StaticValues.db.frameDao();
            ImageDao imageDao = StaticValues.db.imageDao();

            List<GbcPalette> palettes = paletteDao.getAll();
            List<GbcFrame> frames = frameDao.getAll();
            List<GbcImage> imagesFromDao = imageDao.getAll();

            if (palettes.size() > 0) {
                for (GbcPalette gbcPalette : palettes) {
                    Utils.hashPalettes.put(gbcPalette.getPaletteId(), gbcPalette);
                }
                Utils.gbcPalettesList.addAll(palettes);
                //Sort the palettes for the palette grid, showing first the favorites
            } else {
                List<GbcPalette> receivedList = loadDefaultPalettes();
                Utils.gbcPalettesList.addAll(receivedList);
                //Sort the palettes for the palette grid, showing first the favorites
                for (GbcPalette gbcPalette : receivedList) {
                    Utils.hashPalettes.put(gbcPalette.getPaletteId(), gbcPalette);
                }
                for (GbcPalette gbcPalette : Utils.gbcPalettesList) {
                    paletteDao.insert(gbcPalette);
                }
            }

            if (!Utils.hashPalettes.containsKey("bw")) {
                List<GbcPalette> defaultPalettes = loadDefaultPalettes();
                for (GbcPalette gbcPalette : defaultPalettes) {
                    if (!Utils.hashPalettes.containsKey(gbcPalette.getPaletteId())) {
                        Utils.hashPalettes.put(gbcPalette.getPaletteId(), gbcPalette);
                        Utils.gbcPalettesList.add(gbcPalette);
                        paletteDao.insert(gbcPalette);
                    }
                }
            }

            if (frames.size() > 0) {
                for (GbcFrame gbcFrame : frames) {
                    Utils.hashFrames.put(gbcFrame.getFrameId(), gbcFrame);
                }
                GbcFrame defaultFrame = hashFrames.get("gbcam01");
                if (defaultFrame != null && defaultFrame.getFrameGroupsNames() != null) {
                    Utils.frameGroupsNames = defaultFrame.getFrameGroupsNames();
                }
                Utils.framesList.addAll(frames);
                //Now sort them by group and id
                frameGroupSorting();
            } else {
                //First time add it to the database
                StartCreation.addFrames(getBaseContext());
                synchronized (Utils.hashFrames) {
                    for (Map.Entry<String, GbcFrame> entry : Utils.hashFrames.entrySet()) {
                        GbcFrame value = entry.getValue();
                        frameDao.insert(value);//Saving frames to database
                    }
                }
            }
            //Fix the frames imageMargin
            for (GbcFrame gbcFrame : frames) {
                if (gbcFrame.imageMargin == null) {
                    int frameHeight = gbcFrame.getFrameBitmap().getHeight();
                    Integer imageMargin;
                    if (frameHeight == 144) {
                        imageMargin = 16;
                        gbcFrame.setImageMargin(imageMargin);
                        frameDao.update(gbcFrame);
                    } else if (frameHeight == 224) {
                        imageMargin = 40;
                        gbcFrame.setImageMargin(imageMargin);
                        frameDao.update(gbcFrame);
                    }
                }
            }

            //Now that I have palettes and frames, I can add images:
            if (imagesFromDao.size() > 0) {
                //I need to add them to the gbcImagesList(GbcImage)
                Utils.gbcImagesList.addAll(imagesFromDao);
                sortPalettes();
            } else mAnyImage = false;
            return null;
        }

        private List<GbcPalette> loadDefaultPalettes() {
            StringBuilder stringBuilder = new StringBuilder();
            int resourcePalettes = R.raw.palettes;
            try (BufferedReader bufferedReader = new BufferedReader(
                    new InputStreamReader(getResources().openRawResource(resourcePalettes)))) {
                String line = bufferedReader.readLine();
                while (line != null) {
                    stringBuilder.append(line).append('\n');
                    line = bufferedReader.readLine();
                }
            } catch (Exception e) {
                Log.e("MainActivity", "Could not load the default palettes", e);
            }
            return (List<GbcPalette>) JsonReader.jsonCheck(stringBuilder.toString());
        }

        @Override
        protected void onPostExecute(Void aVoid) {
            openingFromIntent(mNavController);
            GalleryFragment.updateActiveFromMain(MainActivity.this);
            if (mLoadDialog != null && mLoadDialog.isShowing()) {
                mLoadDialog.dismissDialog();
            }
            // Deferred work (the live view auto-open) runs last so any
            // navigation from the intent has settled first.
            finishStartupLoading();
        }

        @Override
        protected void onError(Throwable throwable) {
            Log.e("MainActivity", "Startup data loading failed", throwable);
            if (mLoadDialog != null && mLoadDialog.isShowing()) {
                mLoadDialog.dismissDialog();
            }
            toast(MainActivity.this, getString(R.string.error_restored_database));
            // Do not leave deferred work hanging: let the live view attempt
            // its start (doneLoading stays false so a recreate retries).
            runWhenLoadedQueue();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            //resume tasks needing this permission
            toast(this, getString(R.string.permissions_toast));
            Utils.makeDirs();//If permissions granted, create the folders
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        return NavigationUI.navigateUp(navController, mAppBarConfiguration)
                || super.onSupportNavigateUp();
    }

    public void updateNavigationView(int itemId, boolean visible) {
        Menu menu = navigationView.getMenu();
        MenuItem menuItem = menu.findItem(itemId);
        if (menuItem != null) {
            menuItem.setVisible(visible);
        }
    }
}
