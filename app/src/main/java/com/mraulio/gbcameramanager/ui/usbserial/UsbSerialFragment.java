package com.mraulio.gbcameramanager.ui.usbserial;

import static com.mraulio.gbcameramanager.utils.StaticValues.dateLocale;
import static com.mraulio.gbcameramanager.gbxcart.GBxCartConstants.BAUDRATE;
import static com.mraulio.gbcameramanager.ui.usbserial.UsbSerialUtils.deleteFolderRecursive;
import static com.mraulio.gbcameramanager.ui.usbserial.UsbSerialUtils.magicIsReal;
import static com.mraulio.gbcameramanager.ui.usbserial.UsbSerialUtils.hasPhotoRollMagic;
import static com.mraulio.gbcameramanager.utils.StaticValues.FILTER_DUPLICATED;
import static com.mraulio.gbcameramanager.utils.Utils.saveTypeNames;
import static com.mraulio.gbcameramanager.utils.Utils.toast;

import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Paint;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.hardware.camera2.CameraAccessException;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.documentfile.provider.DocumentFile;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;
import androidx.core.content.ContextCompat;
import androidx.navigation.fragment.NavHostFragment;
import androidx.media3.common.util.UnstableApi;
import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;

import com.mraulio.gbcameramanager.BuildConfig;
import com.mraulio.gbcameramanager.diagnostics.DiagnosticSession;
import com.mraulio.gbcameramanager.gimbal.GimbalInputMapper;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import org.json.JSONException;
import org.json.JSONObject;
import com.mraulio.gbcameramanager.sessions.CaptureSessionManager;
import com.mraulio.gbcameramanager.sessions.PanoramaController;
import com.mraulio.gbcameramanager.ui.gallery.GalleryFragment;

import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.util.Log;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.LayoutInflater;

import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.Ch34xSerialDriver;
import com.hoho.android.usbserial.util.SerialInputOutputManager;
import com.mraulio.gbcameramanager.MainActivity;
import com.mraulio.gbcameramanager.ui.gallery.CustomGridViewAdapterImage;
import com.mraulio.gbcameramanager.ui.gallery.LatestMedia;
import com.mraulio.gbcameramanager.ui.gallery.LiveVideoLibrary;
import com.mraulio.gbcameramanager.ui.gallery.SaveImageAsyncTask;
import com.mraulio.gbcameramanager.ui.gbstorage.GoogleDriveSyncManager;
import com.mraulio.gbcameramanager.ui.importFile.ImagesImportDialog;
import com.mraulio.gbcameramanager.utils.LoadingDialog;
import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.utils.Utils;
import com.mraulio.gbcameramanager.utils.AppTask;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.ui.importFile.HexToTileData;
import com.mraulio.gbcameramanager.gameboycameralib.codecs.ImageCodec;
import com.mraulio.gbcameramanager.gameboycameralib.constants.IndexedPalette;
import com.mraulio.gbcameramanager.gameboycameralib.saveExtractor.SaveImageExtractor;
import com.mraulio.gbcameramanager.gbxcart.CameraCompatibility;
import com.mraulio.gbcameramanager.gbxcart.FrameAnalysis;
import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;
import com.mraulio.gbcameramanager.gbxcart.UsbSerialLink;
import com.mraulio.gbcameramanager.gbxcart.GBFlashFirmwareUpdater;
import com.mraulio.gbcameramanager.gbxcart.LiveCameraRecording;
import com.mraulio.gbcameramanager.gbxcart.LiveEffect;
import com.mraulio.gbcameramanager.gbxcart.LiveExposureFormat;
import com.mraulio.gbcameramanager.gbxcart.PhoneCameraSimulator;
import com.mraulio.gbcameramanager.gbxcart.SerialLink;
import com.mraulio.gbcameramanager.gbxcart.SimulatedReader;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.GbcPalette;
import com.mraulio.gbcameramanager.model.PanoramaFrame;
import com.mraulio.gbcameramanager.model.PanoramaSession;
import com.mraulio.gbcameramanager.sensor.OrientationTracker;
import com.mraulio.gbcameramanager.ui.palettes.PaletteCarouselView;
import com.mraulio.gbcameramanager.model.ImageData;
import com.mraulio.gbcameramanager.ui.importFile.ImportFragment;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * By Mraulio
 */
@UnstableApi
public class UsbSerialFragment extends Fragment implements SerialInputOutputManager.Listener {
    public static File photoFolder;
    static File latestFile;
    boolean ape = false;
    static UsbDeviceConnection connection;
    static UsbSerialPort port = null;
    private List<UsbSerialPort> gbxCandidatePorts = Collections.emptyList();
    static UsbManager manager = MainActivity.manager;
    SerialInputOutputManager usbIoManager;
    String romName = "";
    int numImagesAdded;
    private static final String ACTION_USB_PERMISSION = "com.mraulio.gbcameramanager.USB_PERMISSION";
    private static final String PREFS_USB_READER = "UsbReader";
    private static final String PREF_CAMERA_USB_DEVICE_NAME = "cameraUsbDeviceName";
    private static final String PREF_LAST_READER_PROTOCOL = "lastReaderProtocol";
    private static final int MAX_USB_PERMISSION_VISIBILITY_RETRIES = 20;
    private static final long PANORAMA_CALIBRATION_DURATION_MS = 3000L;
    boolean isRomExtracted;
    public static LinearLayout layoutCb;
    public static LinearLayout layoutPicNRecControls;
    public static CheckBox cbLastSeen;
    public static CheckBox cbDeleted;
    static GridView gridView;
    boolean gbxMode = true;
    public static List<File> fullRomFileList = new ArrayList<>();
    public static List<byte[]> fullRomFileBytes = new ArrayList<>();
    static TextView tv;
    private Button btnLiveCameraCopyDiagnostics;
    private TextView tvPanoramaStatus;
    private TextView tvPanoramaFrameCount;
    private View layoutPanoramaSession;
    private Button btnPanoramaFinish;
    private PanoramaController panoramaController;
    private PanoramaSession panoramaSession;
    private Context panoramaAppContext;
    private int panoramaSavedFrameCount;
    private boolean panoramaPhotoSaving;
    private boolean panoramaCalibrationRequestedFromToggle;
    private boolean panoramaStartPending;
    private long panoramaCalibrationUnlockAtMs;
    private OrientationTracker.Reading latestPanoramaReading;
    // --- Self-timer (delayed shutter, 3 s / 10 s) ---------------------------
    /** Pure countdown state machine; time is driven by selfTimerTick below. */
    private final SelfTimerState selfTimer = new SelfTimerState();
    /** elapsedRealtime() stamp of the arm() call of the running countdown. */
    private long selfTimerArmedAtMs;
    /** True while the countdown expiry runs the capture itself, so
     * captureGbxCartLiveCameraPhoto() skips the arm step and fires directly. */
    private boolean selfTimerFiring;
    /** Quick-row button cycling the duration OFF -> 3 s -> 10 s; shows a
     * clock icon (crossed when off, duration on the face when armed). */
    private ImageButton btnLiveCameraSelfTimer;
    /** Big centered countdown over the preview while a capture waits. */
    private TextView liveSelfTimerCountdown;
    /** 1 s countdown step; elapsed time is measured with elapsedRealtime()
     * from the arm() call, so a late tick never shortens the countdown. */
    private final Runnable selfTimerTick = new Runnable() {
        @Override
        public void run() {
            long elapsedMs = android.os.SystemClock.elapsedRealtime() - selfTimerArmedAtMs;
            if (selfTimer.tick(elapsedMs) == SelfTimerState.State.RUNNING) {
                long remainingMs = selfTimer.getRemainingMs(elapsedMs);
                if (liveSelfTimerCountdown != null) {
                    liveSelfTimerCountdown.setText(String.valueOf(
                            (int) Math.ceil(remainingMs / 1000.0)));
                }
                mainHandler.postDelayed(this, 1000L);
            } else {
                fireSelfTimerCapture();
            }
        }
    };
    private View usbConnectionDot;
    private boolean hasSavedNavigationBarAppearance;
    private int originalNavigationBarColor;
    private boolean originalLightNavigationBar;
    private boolean originalNavigationBarContrastEnforced;
    private Drawable originalCameraRootBackground;
    private boolean hasSavedCameraRootBackground;

    TextView tvMode;
    public static Button btnSave, btnReadRomName, btnReadRam, btnFullRom, btnPrintBanner, btnAddImages, btnDelSav, btnDecode, btnDelete, btnReadPicNRec;
    static Button btnFirmwareUpdate;
    Button btnGbxCartLiveCamera;
    Button btnLiveCameraSimulate;
    Button btnSaveGbxCartLiveCameraFrame;
    /** Capture mode selected on the sliding mode bar under the preview. */
    private static final int LIVE_CAPTURE_MODE_PHOTO = 0;
    private static final int LIVE_CAPTURE_MODE_VIDEO = 1;
    private static final int LIVE_CAPTURE_MODE_PANORAMA = 2;
    private int liveCaptureMode = LIVE_CAPTURE_MODE_PHOTO;
    private TextView liveModePhotoLabel;
    private TextView liveModeVideoLabel;
    private TextView liveModePanoramaLabel;
    private boolean capturePhotoEnabled;
    private boolean captureRecordEnabled;
    private int captureButtonBackground;
    private int recordButtonDescription = R.string.live_video_start;
    private boolean recordButtonShowsStop;
    Button btnImportPicoGbSerialBuffer;
    Button btnClearPicoGbSerialBuffer;
    Button btnSelectAllPicoGbSerialBuffer;
    EditText etPicoGbSerialImportTag;
    ImageView ivPicoGbSerialLastPreview;
    ImageView ivGbxCartLiveCameraPreview;
    Button btnPicNRecStartFirst, btnPicNRecStartCurrent, btnPicNRecEndCurrent, btnPicNRecEndLast, btnPicNRecPreviewMinus, btnPicNRecPreviewPlus, btnPicNRecPreviewLast, btnPicNRecPreviewMinusTen, btnPicNRecPreviewPlusTen, btnPicNRecPreviewFirst;
    EditText etPicNRecStart, etPicNRecEnd;
    ImageView ivPicNRecPreview;
    SeekBar sbPicNRecPreview;
    TextView tvPicNRecDeviceInfo, tvPicNRecPreviewStatus;
    TextView tvGbxCartLiveCameraStatus;
    TextView tvGbxCartLiveCameraExposure, tvGbxCartLiveCameraGain, tvGbxCartLiveCameraVoltage, tvGbxCartLiveCameraContrast;
    RadioButton rbGbx, rbApe, rbPicNRec, rbPicoGbSerial;
    public static RadioButton rbPrint;
    RadioGroup rbGroup;
    LinearLayout layoutPicoGbSerialControls;
    LinearLayout layoutGbxCartLiveCameraControls;
    CheckBox cbPicoGbSerialAutoImport;
    CheckBox cbPicoGbSerialAutoDeleteDuplicates;
    CheckBox cbGbxCartLiveCameraAuto;
    ImageButton btnGbxCartLiveAuto;
    RadioGroup liveEffectMode;
    SeekBar liveEffectStrength;
    TextView liveEffectStrengthLabel;
    CheckBox cbGbxCartLiveCameraExposureSnap;
    CheckBox cbGbxCartLiveCameraDitherHigh;
    SeekBar sbGbxCartLiveCameraExposure;
    SeekBar sbGbxCartLiveCameraGain;
    SeekBar sbGbxCartLiveCameraVoltage;
    SeekBar sbGbxCartLiveCameraContrast;
    /** Persistent exposure slider under the capture-mode selector (owner's
     * decision): mirrors the settings-sheet seekbar; both stay in sync
     * through updateGbxCartLiveCameraControlsFromSettings(). */
    SeekBar sbLiveCameraExposureQuick;
    TextView tvLiveCameraExposureQuick;
    /** Row holding the persistent exposure slider and its label. Owner's
     * decision: hidden entirely while "Reglage automatique" (auto) is on —
     * the auto loop drives the exposure, so the manual slider is not just
     * disabled but removed from the live view; it comes back when auto is
     * turned off (updateGbxCartLiveCameraManualEnabled()). */
    LinearLayout liveExposureQuickRow;
    /** SeekBar progress that shows the default 4.0 front-camera sensitivity ratio. */
    private static final int SELFIE_SENSITIVITY_DEFAULT_PROGRESS = 6;
    View layoutLiveCameraSelfieSensitivity;
    SeekBar sbGbxCartLiveCameraSelfieSensitivity;
    TextView tvGbxCartLiveCameraSelfieSensitivity;
    Spinner spLiveCameraDither, spLiveCameraEdge;
    //    public static Switch swIsCartJpUsb;
    Spinner spSaveType;

    static Utils.SAVE_TYPE_INT_JP_HK saveTypeIntJpHk;
    static List<Bitmap> extractedImagesBitmaps = new ArrayList<>();
    static List<GbcImage> extractedImagesList = new ArrayList<>();
    static List<List<GbcImage>> listActiveImages = new ArrayList<>();
    static List<List<GbcImage>> listDeletedImages = new ArrayList<>();
    static List<List<Bitmap>> listDeletedBitmaps = new ArrayList<>();
    static List<List<Bitmap>> listDeletedBitmapsRedStroke = new ArrayList<>();
    public static List<GbcImage> finalListImages = new ArrayList<>();
    static List<List<Bitmap>> listActiveBitmaps = new ArrayList<>();
    public static List<Bitmap> finalListBitmaps = new ArrayList<>();
    static List<GbcImage> lastSeenImage = new ArrayList<>();
    static List<Bitmap> lastSeenBitmap = new ArrayList<>();
    private static int extractionGeneration;
    /** Thrown by connect() when no compatible reader is attached at all:
     * the diagnostics text and the connection chip already say so, so the
     * caller must not toast about it on every attempt. */
    static final class NoReaderException extends IllegalStateException {
        NoReaderException(String message) {
            super(message);
        }
    }
    boolean isPhotoSave = false;
    List saveTypes = new ArrayList();
    private int picNRecReportedLastImageNumber = 0;
    private int picNRecEffectiveLastImageIndex = 0;
    private int picNRecPreviewImageNumber = PicNRecCommands.FIRST_IMAGE_SLOT;
    private volatile PendingUsbAction pendingUsbAction = PendingUsbAction.NONE;
    private volatile boolean usbPermissionRequestInFlight = false;
    private UsbDevice pendingPermissionDevice;
    private boolean usbReceiverRegistered = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean connectionAttemptInProgress = false;
    volatile boolean firmwareUpdateInProgress = false;
    private int usbPermissionVisibilityRetries;
    private boolean openCameraOnStart;
    private boolean firmwareOnStart;
    /**
     * Set on every stop: reopening the app (activity resume after a stop)
     * re-opens the live view, like every arrival on this screen does — the
     * app must never be reopened onto the stopped reader screen.
     */
    private boolean liveCameraReopenPending;
    private LiveCameraPreferences livePreferences;
    private boolean cameraWanted;
    private String cameraFailure;
    /** Localized message when the live camera is blocked by a reader incompatibility. */
    private String cameraCompatibilityMessage;
    private final Handler cameraRetryHandler = new Handler(android.os.Looper.getMainLooper());
    private final Runnable cameraRetry = () -> {
        if (!cameraWanted || !isResumed() || getView() == null || this.gbxCartLiveCameraTask != null
                || usbPermissionRequestInFlight) return;
        UsbManager usbManager = (UsbManager) requireContext().getSystemService(Context.USB_SERVICE);
        if (!CameraUsbDevices.hasCandidate(usbManager)) {
            // nothing plugged in at all: the phone camera takes over transparently
            startSimulatedLiveCamera(true);
            return;
        }
        startGbxCartLiveCamera();
    };
    /**
     * True when the simulated phone-camera source was started automatically
     * because no USB reader was present; the source watcher then switches to a
     * real reader as soon as one appears with USB permission. A source chosen
     * explicitly in the picker never switches on its own.
     */
    private boolean simulatedByFallback;
    /** USB device name the fallback watcher already requested permission for. */
    private String fallbackPermissionRequestedDevice;
    /**
     * While the live camera runs on the phone camera as a fallback, watch for a
     * real reader: switch to it once its USB permission is granted, request the
     * permission once otherwise, and keep waiting quietly while it is denied.
     */
    private final Runnable simulatedReaderWatch = new Runnable() {
        @Override
        public void run() {
            cameraRetryHandler.removeCallbacks(this);
            if (!cameraWanted || !simulatedByFallback || simulatedPhoneCamera == null
                    || !isResumed() || getView() == null || firmwareUpdateInProgress) return;
            if (usbPermissionRequestInFlight) {
                cameraRetryHandler.postDelayed(this, 3000);
                return;
            }
            UsbManager usbManager = (UsbManager) requireContext().getSystemService(Context.USB_SERVICE);
            UsbSerialDriver reader = nextFallbackReader(usbManager);
            if (reader == null) {
                cameraRetryHandler.postDelayed(this, 3000);
                return;
            }
            UsbDevice device = reader.getDevice();
            if (manager.hasPermission(device)) {
                DiagnosticSession.recordLog("USB", "Reader detected: switching the live camera to it");
                JSONObject telemetryPayload = new JSONObject();
                try {
                    telemetryPayload.put("vid", device.getVendorId());
                    telemetryPayload.put("pid", device.getProductId());
                    String rememberedName = rememberedCameraDeviceName(requireContext());
                    telemetryPayload.put("remembered", rememberedName != null
                            && rememberedName.equals(device.getDeviceName()));
                } catch (JSONException ignored) {
                }
                Telemetry.record("live_camera_source_switched", telemetryPayload);
                toast(requireContext(), getString(R.string.live_source_reader_detected));
                simulatedByFallback = false;
                startGbxCartLiveCamera();
                return;
            }
            if (!device.getDeviceName().equals(fallbackPermissionRequestedDevice)) {
                fallbackPermissionRequestedDevice = device.getDeviceName();
                requestUsbPermission(device);
            }
            cameraRetryHandler.postDelayed(this, 3000);
        }
    };
    private PicoGbSerialCommands.ReceivePicoGbSerialAsyncTask picoGbSerialReceiveTask;
    private GBxCartCommands.LiveCameraAsyncTask gbxCartLiveCameraTask;
    private LiveCameraRecording gbxCartLiveCameraRecording;
    private boolean gbxCartRecordingActive;
    /** Bumped on each latest-media thumbnail load so stale results are dropped. */
    private int latestMediaThumbnailGeneration;
    /** Simulated GBxCart fed by the phone camera (live camera without hardware). */
    private SimulatedReader simulatedLiveReader;
    private PhoneCameraSimulator simulatedPhoneCamera;
    private final ActivityResultLauncher<String> cameraPermissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (!isAdded() || getView() == null) return;
                if (!granted) {
                    toast(requireContext(), getString(R.string.live_camera_phone_permission_denied));
                    DiagnosticSession.setCameraStatus("camera permission denied");
                    JSONObject telemetryPayload = new JSONObject();
                    try {
                        telemetryPayload.put("permission", "camera");
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("permission_denied", telemetryPayload);
                    stopGbxCartLiveCamera(false);
                } else {
                    continueStartSimulatedLiveCamera();
                }
            });
    private final ActivityResultLauncher<String> microphonePermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (!isAdded() || getView() == null) return;
                if (!granted) {
                    toast(requireContext(), getString(R.string.live_video_microphone_denied));
                    JSONObject telemetryPayload = new JSONObject();
                    try {
                        telemetryPayload.put("permission", "microphone");
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("permission_denied", telemetryPayload);
                } else if (gbxCartLiveCameraTask != null && !gbxCartRecordingActive
                        && liveMicrophoneEnabled()) {
                    startGbxCartRecording();
                }
            });
    private boolean picoGbSerialActive = false;
    private int picoGbSerialCaptureCount = 0;
    private PicoGbSerialCommands.StreamParser picoGbSerialStreamParser;
    private final List<Integer> picoGbSerialSelectedImages = new ArrayList<>();
    private CustomGridViewAdapterImage picoGbSerialBufferAdapter;
    private final Handler picoGbSerialClearHandler = new Handler();
    private volatile GBxCartCommands.LiveCameraSettings gbxCartLiveCameraSettings = GBxCartCommands.LiveCameraSettings.defaultSettings();
    private volatile boolean gbxCartLiveCameraAuto;
    private volatile LiveEffect liveEffect = new LiveEffect(LiveEffect.Mode.NONE, 50);
    private byte[] lastGbxCartLiveCameraFrame;
    private LivePreviewDrawable livePreviewDrawable;
    private LiveFramingGrid framingGridOverlay;
    private LiveMeteringCircleView liveMeteringCircle;
    private volatile GBxCartCommands.LivePalette livePalette;
    private GBxCartCommands.LivePalette lastFramePalette;
    private LiveCameraProfileStore liveCameraProfileStore;
    /** Selected photo profile id (builtin or "custom_<id>"); null when no profile is selected. */
    private volatile String selectedProfileId;
    private boolean updatingGbxCartLiveCameraControls = false;
    private PhoneTorch phoneTorch;

    private enum PendingUsbAction {
        NONE,
        GBX_MODE,
        READ_ROM_NAME,
        READ_RAM,
        FULL_ROM,
        GBX_LIVE_CAMERA,
        PICNREC_MODE,
        READ_PICNREC,
        CLEAR_PICNREC,
        PICO_GB_SERIAL_MODE
    }

    private enum UsbConnectionState {
        CONNECTED,
        WAITING,
        DISCONNECTED
    }

    private final BroadcastReceiver usbPermissionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)
                    || UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                    UsbDevice detachedDevice = CameraUsbDevices.getDeviceExtra(intent, UsbManager.EXTRA_DEVICE);
                    if (detachedDevice != null) {
                        GBxCartCommands.forgetDeviceSessionsForDeviceName(detachedDevice.getDeviceName());
                        JSONObject telemetryPayload = new JSONObject();
                        try {
                            telemetryPayload.put("was_active", isCurrentGbxDevice(detachedDevice));
                            telemetryPayload.put("during_firmware_update", firmwareUpdateInProgress);
                            telemetryPayload.put("vid", detachedDevice.getVendorId());
                            telemetryPayload.put("pid", detachedDevice.getProductId());
                        } catch (JSONException ignored) {
                        }
                        Telemetry.record("reader_detached", telemetryPayload);
                    }
                    // during a firmware update the reader re-enumerates on purpose
                    // (bootloader mode): the updater owns the port, never close it here
                    if (isCurrentGbxDevice(detachedDevice) && !firmwareUpdateInProgress) {
                        closeCurrentUsbConnection();
                    }
                }
                updateUsbConnectionStatus(detectUsbConnectionState());
                // a reader plugged in while the fallback phone camera runs:
                // check for the switch immediately instead of waiting for the watcher
                if (simulatedByFallback && simulatedPhoneCamera != null) {
                    cameraRetryHandler.removeCallbacks(simulatedReaderWatch);
                    cameraRetryHandler.post(simulatedReaderWatch);
                }
                return;
            }
            if (!ACTION_USB_PERMISSION.equals(action)) {
                return;
            }

            if (!intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                usbPermissionRequestInFlight = false;
                pendingUsbAction = PendingUsbAction.NONE;
                JSONObject telemetryPayload = new JSONObject();
                try {
                    telemetryPayload.put("permission", "usb");
                } catch (JSONException ignored) {
                }
                Telemetry.record("permission_denied", telemetryPayload);
                DiagnosticSession.setUsbStatus("permission denied");
                DiagnosticSession.setSerialStatus("not connected");
                updateUsbConnectionStatus(UsbConnectionState.DISCONNECTED);
                if (cameraWanted) DiagnosticSession.setCameraStatus("waiting for USB permission");
                tv.setText(R.string.usb_permission_denied);
                toast(requireContext(), "USB permission denied");
                if (cameraWanted && getView() != null) {
                    cameraRetryHandler.removeCallbacks(cameraRetry);
                    if (simulatedPhoneCamera == null) {
                        // the live view is not running on the phone camera fallback:
                        // the denial is blocking there, otherwise keep simulating
                        tvGbxCartLiveCameraStatus.setText(R.string.live_camera_permission_denied);
                        requireView().findViewById(R.id.btnLiveCameraRetry).setVisibility(View.VISIBLE);
                    }
                }
                return;
            }

            UsbDevice device = CameraUsbDevices.getDeviceExtra(intent, UsbManager.EXTRA_DEVICE);
            if (device == null || manager == null || !manager.hasPermission(device)) {
                if (usbPermissionVisibilityRetries < MAX_USB_PERMISSION_VISIBILITY_RETRIES) {
                    usbPermissionVisibilityRetries++;
                    Log.w("UsbSerial", "USB permission callback arrived before permission became visible; retrying ("
                            + usbPermissionVisibilityRetries + "/" + MAX_USB_PERMISSION_VISIBILITY_RETRIES + ")");
                    mainHandler.postDelayed(this::onUsbPermissionReady, 250);
                } else {
                    usbPermissionVisibilityRetries = 0;
                    usbPermissionRequestInFlight = false;
                    DiagnosticSession.setUsbStatus("permission granted but not visible");
                    DiagnosticSession.recordLog("USB", "Permission was granted but never became visible on the device; reconnect the reader");
                    DiagnosticSession.setSerialStatus("not connected");
                    updateUsbConnectionStatus(UsbConnectionState.DISCONNECTED);
                    if (cameraWanted) DiagnosticSession.setCameraStatus("waiting for reader reconnection");
                    ui(() -> {
                        tv.setText(R.string.usb_permission_not_applied);
                        toast(requireContext(), "USB permission granted but not applied; reconnect the reader");
                    });
                }
                return;
            }
            usbPermissionVisibilityRetries = 0;
            usbPermissionRequestInFlight = false;
            onUsbPermissionReady();
        }

        private void onUsbPermissionReady() {
            if (!isAdded() || !isResumed()) {
                return;
            }
            resumePendingUsbAction();
        }
    };
    /**
     * Whether this destination auto-opens the live camera when it starts.
     * Owner's rule: every arrival on this screen lands on the live view — the
     * reader screen (nav_usbserial, no arguments) starts it too, so the user
     * never lands on the stopped reader screen. Only the debug firmware flash
     * opts out through its explicit argument. Subclasses may override.
     */
    protected boolean shouldOpenCameraOnStart() {
        if (getArguments() != null && getArguments().getBoolean("firmwareOnStart", false)) {
            return false;
        }
        return getArguments() == null || getArguments().getBoolean("openLiveCamera", true);
    }

    /**
     * Whether this destination is the camera-first view: the raw-USB mode
     * selector is not part of it and stopping the live view goes back to the
     * gallery. Kept independent from {@link #shouldOpenCameraOnStart()}: the
     * reader screen (nav_usbserial) also auto-opens the live view but keeps
     * its mode selector and its local stop button. Subclasses may override.
     */
    protected boolean isCameraDestination() {
        return getArguments() != null && getArguments().getBoolean("openLiveCamera", false);
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_usb_serial, container, false);
        StaticValues.currentFragment = StaticValues.CURRENT_FRAGMENT.USB_SERIAL;
        openCameraOnStart = shouldOpenCameraOnStart();
        // Behavioral split: nav_camera is camera-first (no raw-USB mode selector, stop = gallery),
        // nav_usbserial keeps the classic mode selector and its local stop button. Both
        // destinations auto-open the live view on arrival (shouldOpenCameraOnStart).
        // debug-only headless hook (see MainActivity.EXTRA_GBC_ACTION): flash without the dialog
        firmwareOnStart = BuildConfig.DEBUG && getArguments() != null
                && getArguments().getBoolean("firmwareOnStart", false);
        livePreferences = new LiveCameraPreferences(requireContext().getSharedPreferences("LiveCamera", Context.MODE_PRIVATE));
        gbxCartLiveCameraSettings = livePreferences.loadSensor();
        // Temporal effects stay a per-session choice: every live session starts
        // on the untouched current frame, so no ghosting or fading can appear
        // by surprise from a leftover preference. Only the strength persists.
        liveEffect = new LiveEffect(LiveEffect.Mode.NONE, livePreferences.loadEffect().strength);
        // Photo profiles (wave 2): when a profile is selected, it overrides the
        // plain preferences before any control reads them. State only: the
        // controls do not exist yet; no telemetry on this restore path.
        liveCameraProfileStore = LiveCameraProfileStore.create(requireContext());
        selectedProfileId = liveCameraProfileStore.getSelectedId();
        LiveCameraProfile selectedProfile = liveCameraProfileStore.findSelectedProfile(
                livePreferences.values().getString("palette", "bw"));
        if (selectedProfile != null) {
            applyProfileState(selectedProfile);
        }

        gridView = view.findViewById(R.id.gridView);
        gridView.setNumColumns(2);//To see the images bigger in case there is corruption extracting with gbxcart
        tv = view.findViewById(R.id.textV);
        usbConnectionDot = view.findViewById(R.id.usbConnectionDot);
        updateUsbConnectionStatus(detectUsbConnectionState());
        btnLiveCameraCopyDiagnostics = view.findViewById(R.id.btnLiveCameraCopyDiagnostics);
        view.findViewById(R.id.btnUsbReaderPicker).setOnClickListener(v -> showUsbReaderPicker());
        btnLiveCameraCopyDiagnostics.setOnClickListener(v -> copyGbxDiagnostics());
        GBxCartCommands.setDiagnosticListener(message -> tv.post(() -> {
            tv.append("\n" + message);
            if (tv.getText().length() > 60000) {
                CharSequence text = tv.getText();
                tv.setText(text.subSequence(text.length() - 30000, text.length()));
            }
        }));
        tvMode = view.findViewById(R.id.tvMode);
        rbGroup = view.findViewById(R.id.rbGroup);
        tv.setMovementMethod(new ScrollingMovementMethod());
        btnSave = view.findViewById(R.id.btnSave);
        cbLastSeen = view.findViewById(R.id.cbLastSeen);
        cbDeleted = view.findViewById(R.id.cbDeletedImages);
        layoutCb = view.findViewById(R.id.layout_cb);
        layoutPicNRecControls = view.findViewById(R.id.layoutPicNRecControls);
        layoutPicoGbSerialControls = view.findViewById(R.id.layoutPicoGbSerialControls);
        layoutGbxCartLiveCameraControls = view.findViewById(R.id.layoutGbxCartLiveCameraControls);
        cbPicoGbSerialAutoImport = view.findViewById(R.id.cbPicoGbSerialAutoImport);
        cbPicoGbSerialAutoDeleteDuplicates = view.findViewById(R.id.cbPicoGbSerialAutoDeleteDuplicates);
        etPicoGbSerialImportTag = view.findViewById(R.id.etPicoGbSerialImportTag);
        btnImportPicoGbSerialBuffer = view.findViewById(R.id.btnImportPicoGbSerialBuffer);
        btnClearPicoGbSerialBuffer = view.findViewById(R.id.btnClearPicoGbSerialBuffer);
        btnSelectAllPicoGbSerialBuffer = view.findViewById(R.id.btnSelectAllPicoGbSerialBuffer);
        ivPicoGbSerialLastPreview = view.findViewById(R.id.ivPicoGbSerialLastPreview);
        ivGbxCartLiveCameraPreview = view.findViewById(R.id.ivGbxCartLiveCameraPreview);
        tvPicNRecDeviceInfo = view.findViewById(R.id.tvPicNRecDeviceInfo);
        tvPicNRecPreviewStatus = view.findViewById(R.id.tvPicNRecPreviewStatus);
        tvGbxCartLiveCameraStatus = view.findViewById(R.id.tvGbxCartLiveCameraStatus);
        tvGbxCartLiveCameraExposure = view.findViewById(R.id.tvGbxCartLiveCameraExposure);
        tvGbxCartLiveCameraGain = view.findViewById(R.id.tvGbxCartLiveCameraGain);
        tvGbxCartLiveCameraVoltage = view.findViewById(R.id.tvGbxCartLiveCameraVoltage);
        tvGbxCartLiveCameraContrast = view.findViewById(R.id.tvGbxCartLiveCameraContrast);
        cbGbxCartLiveCameraAuto = view.findViewById(R.id.cbGbxCartLiveCameraAuto);
        liveEffectMode = view.findViewById(R.id.liveEffectMode);
        liveEffectStrength = view.findViewById(R.id.liveEffectStrength);
        liveEffectStrengthLabel = view.findViewById(R.id.liveEffectStrengthLabel);
        cbGbxCartLiveCameraExposureSnap = view.findViewById(R.id.cbGbxCartLiveCameraExposureSnap);
        cbGbxCartLiveCameraDitherHigh = view.findViewById(R.id.cbGbxCartLiveCameraDitherHigh);
        sbGbxCartLiveCameraExposure = view.findViewById(R.id.sbGbxCartLiveCameraExposure);
        sbGbxCartLiveCameraGain = view.findViewById(R.id.sbGbxCartLiveCameraGain);
        sbGbxCartLiveCameraVoltage = view.findViewById(R.id.sbGbxCartLiveCameraVoltage);
        sbGbxCartLiveCameraContrast = view.findViewById(R.id.sbGbxCartLiveCameraContrast);
        sbLiveCameraExposureQuick = view.findViewById(R.id.sbLiveCameraExposureQuick);
        tvLiveCameraExposureQuick = view.findViewById(R.id.tvLiveCameraExposureQuick);
        liveExposureQuickRow = view.findViewById(R.id.liveExposureQuickRow);
        layoutLiveCameraSelfieSensitivity = view.findViewById(R.id.layoutLiveCameraSelfieSensitivity);
        sbGbxCartLiveCameraSelfieSensitivity = view.findViewById(R.id.sbGbxCartLiveCameraSelfieSensitivity);
        tvGbxCartLiveCameraSelfieSensitivity = view.findViewById(R.id.tvGbxCartLiveCameraSelfieSensitivity);
        spLiveCameraDither = view.findViewById(R.id.spLiveCameraDither);
        spLiveCameraEdge = view.findViewById(R.id.spLiveCameraEdge);
        etPicNRecStart = view.findViewById(R.id.etPicNRecStart);
        etPicNRecEnd = view.findViewById(R.id.etPicNRecEnd);
        sbPicNRecPreview = view.findViewById(R.id.sbPicNRecPreview);
        ivPicNRecPreview = view.findViewById(R.id.ivPicNRecPreview);
        btnPicNRecStartFirst = view.findViewById(R.id.btnPicNRecStartFirst);
        btnPicNRecStartCurrent = view.findViewById(R.id.btnPicNRecStartCurrent);
        btnPicNRecEndCurrent = view.findViewById(R.id.btnPicNRecEndCurrent);
        btnPicNRecEndLast = view.findViewById(R.id.btnPicNRecEndLast);
        btnPicNRecPreviewMinus = view.findViewById(R.id.btnPicNRecPreviewMinus);
        btnPicNRecPreviewPlus = view.findViewById(R.id.btnPicNRecPreviewPlus);
        btnPicNRecPreviewLast = view.findViewById(R.id.btnPicNRecPreviewLast);
        btnPicNRecPreviewMinusTen = view.findViewById(R.id.btnPicNRecPreviewMinusTen);
        btnPicNRecPreviewPlusTen = view.findViewById(R.id.btnPicNRecPreviewPlusTen);
        btnPicNRecPreviewFirst = view.findViewById(R.id.btnPicNRecPreviewFirst);
        spSaveType = view.findViewById(R.id.sp_save_type_usb);

        saveTypes.add("International");
        saveTypes.add("Japanese");
        saveTypes.add("Hello Kitty");

        ArrayAdapter<String> adapterSaveType = new ArrayAdapter<>(getContext(),
                android.R.layout.simple_spinner_item, saveTypes);
        adapterSaveType.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spSaveType.setAdapter(adapterSaveType);

        saveTypeIntJpHk = Utils.SAVE_TYPE_INT_JP_HK.INT;
        spSaveType.setSelection(0);
        spSaveType.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                saveTypeIntJpHk = Utils.SAVE_TYPE_INT_JP_HK.valueOf(saveTypeNames.get(saveTypes.get(position)));
            }

            @Override
            public void onNothingSelected(AdapterView<?> adapterView) {

            }
        });
        btnFullRom = view.findViewById(R.id.btnFullRom);
        btnGbxCartLiveCamera = view.findViewById(R.id.btnGbxCartLiveCamera);
        btnLiveCameraSimulate = view.findViewById(R.id.btnLiveCameraSimulate);
        btnSaveGbxCartLiveCameraFrame = view.findViewById(R.id.btnSaveGbxCartLiveCameraFrame);
        setupPanoramaSessionControls(view);
        btnReadRomName = view.findViewById(R.id.btnReadRom);
        btnReadRam = view.findViewById(R.id.btnReadRam);
        btnReadPicNRec = view.findViewById(R.id.btnReadPicNRec);
        btnFirmwareUpdate = view.findViewById(R.id.btnFirmwareUpdate);
        btnFirmwareUpdate.setOnClickListener(v -> confirmFirmwareUpdate());

        btnPrintBanner = view.findViewById(R.id.btnPrintBanner);
        btnAddImages = view.findViewById(R.id.btnAddImages);
        btnDelSav = view.findViewById(R.id.btnDelSav);
        btnDelete = view.findViewById(R.id.btnDelete);
        btnDecode = view.findViewById(R.id.btnDecode);


        rbApe = view.findViewById(R.id.rbApe);
        rbGbx = view.findViewById(R.id.rbGbx);
        rbPicNRec = view.findViewById(R.id.rbPicNRec);
        rbPicoGbSerial = view.findViewById(R.id.rbPicoGbSerial);
        rbPrint = view.findViewById(R.id.rbPrint);

        List<Integer> sizesInteger = new ArrayList<>();
        sizesInteger.add(0);
        sizesInteger.add(20);
        sizesInteger.add(40);
        sizesInteger.add(80);
        sizesInteger.add(100);
        sizesInteger.add(120);
        sizesInteger.add(150);
        sizesInteger.add(151);
        sizesInteger.add(155);
        sizesInteger.add(160);
        sizesInteger.add(200);
        sizesInteger.add(300);

        List<String> sizes = new ArrayList<>();
        sizes.add("0");
        sizes.add("20");
        sizes.add("40");
        sizes.add("80");
        sizes.add("100");
        sizes.add("120");
        sizes.add("150");
        sizes.add("151");
        sizes.add("155");
        sizes.add("160");
        sizes.add("200");
        sizes.add("300");
        ArrayAdapter<String> adapter = new ArrayAdapter<>(getContext(),
                android.R.layout.simple_spinner_item, sizes);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);

        cbLastSeen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showImages(cbLastSeen, cbDeleted);
            }
        });
        cbDeleted.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showImages(cbLastSeen, cbDeleted);
            }
        });

        btnPrintBanner.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                //PRINT IMAGE
                PrintOverArduino printOverArduino = new PrintOverArduino();
                printOverArduino.banner = true;
                try {
                    List<UsbSerialDriver> availableDrivers = CameraUsbDevices.findAllDrivers(manager);
                    if (availableDrivers.isEmpty()) {
                        return;
                    }
                    String cameraDeviceName = getArguments() == null ? null : getArguments().getString("cameraUsbDeviceName");
                    UsbSerialDriver driver = pendingUsbAction == PendingUsbAction.GBX_LIVE_CAMERA
                            ? CameraUsbDevices.findCandidate(availableDrivers, cameraDeviceName) : null;
                    if (driver == null && pendingUsbAction == PendingUsbAction.GBX_LIVE_CAMERA && cameraDeviceName != null) {
                        driver = CameraUsbDevices.findCandidate(availableDrivers);
                    }
                    if (driver == null) driver = availableDrivers.get(0);
                    // A DETACHED broadcast may have closed the connection since
                    // the button was shown; sendThreadDelay dereferences it on a
                    // raw thread, so guard here instead of crashing the process
                    if (connection == null) {
                        Utils.toast(getContext(), getString(R.string.error_print_image));
                        return;
                    }
                    printOverArduino.sendThreadDelay(connection, driver.getDevice(), tv, null);
                } catch (Exception e) {
                    tv.append(e.toString());
                    Toast toast = Toast.makeText(getContext(), getString(R.string.error_print_image) + e.toString(), Toast.LENGTH_LONG);
                    toast.show();
                }
            }
        });

        btnDelSav.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isPicNRecModeActive()) {
                    showPicNRecClearConfirmation();
                    return;
                }
                AlertDialog.Builder builder = new AlertDialog.Builder(getContext());
                if (!isRomExtracted && latestFile == null) return;
                if (isRomExtracted && photoFolder == null) return;
                String title = isRomExtracted ? getString(R.string.delete_photo_folder_dialog) : getString(R.string.delete_sav_dialog);
                builder.setTitle(title);
                String fileToDelete = isRomExtracted ? "folder " + photoFolder.getName() : latestFile.getName();
                builder.setMessage(getString(R.string.sure_delete_sav) + fileToDelete + "?");
                builder.setPositiveButton(getString(R.string.delete), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        // The recursive folder walk can delete thousands of
                        // files: keep it off the UI thread.
                        new AppTask<Void, Void, Boolean>() {
                            @Override
                            protected Boolean doInBackground(Void... params) {
                                return isRomExtracted ? deleteFolderRecursive(photoFolder) : latestFile.delete();
                            }

                            @Override
                            protected void onPostExecute(Boolean deleted) {
                                if (isRomExtracted) {
                                    if (deleted) {
                                        toast(getContext(), getString(R.string.toast_photo_folder_deleted));
                                        tv.setText(getString(R.string.deleted_sav) + photoFolder.getName());

                                    } else {
                                        toast(getContext(), getString(R.string.toast_photo_folder_delete_failed));
                                    }
                                } else {
                                    if (deleted) {
                                        toast(getContext(), getString(R.string.toast_sav_deleted));
                                        tv.setText(getString(R.string.deleted_sav) + latestFile.getName());

                                    } else {
                                        toast(getContext(), getString(R.string.toast_couldnt_delete_sav));
                                    }
                                }
                                btnAddImages.setVisibility(View.GONE);
                                btnDelSav.setVisibility(View.GONE);
                                layoutCb.setVisibility(View.GONE);
                                listActiveBitmaps.clear();
                                listActiveImages.clear();
                                listDeletedBitmaps.clear();
                                listDeletedImages.clear();
                                listDeletedBitmapsRedStroke.clear();
                                showImages(cbLastSeen, cbDeleted);
                            }
                        }.bindToLifecycle(UsbSerialFragment.this).execute();
                    }
                });
                builder.setNegativeButton(getString(R.string.cancel), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                    }
                });
                //Show the dialog
                AlertDialog dialog = builder.create();
                dialog.show();
            }
        });

        btnAddImages.setOnClickListener(v -> {
            try {
                stopGbxCartLiveCamera(false);
                numImagesAdded = 0;
                List<GbcImage> newGbcImages = new ArrayList<>();
                List<Bitmap> listNewBitmaps = new ArrayList<>();
                List<String> checkDuplicatedImport = new ArrayList<>();
                for (int i = 0; i < finalListImages.size(); i++) {
                    GbcImage gbcImage = finalListImages.get(i);
                    boolean alreadyAdded = false;
                    //If the image already exists (by the hash) it doesn't add it. Same if it's already added
                    for (GbcImage image : Utils.gbcImagesList) {
                        if (image.getHashCode().equals(gbcImage.getHashCode())) {
                            alreadyAdded = true;
                            break;
                        }
                    }
                    for (String hashDup : checkDuplicatedImport) {
                        if (hashDup.equals(gbcImage.getHashCode())) {
                            alreadyAdded = true;
                            break;
                        }
                    }
                    if (!alreadyAdded) {
                        newGbcImages.add(gbcImage);
                        listNewBitmaps.add(finalListBitmaps.get(i));
                        checkDuplicatedImport.add(gbcImage.getHashCode());
                    }
                }

                if (newGbcImages.size() > 0) {
                    DocumentFile documentFile = null;
                    if (latestFile != null){
                        documentFile = DocumentFile.fromFile(latestFile);
                    }
                    ImagesImportDialog imagesImportDialog = new ImagesImportDialog(newGbcImages, listNewBitmaps, documentFile, getContext(), getActivity(), tv, numImagesAdded);
                    imagesImportDialog.createImagesImportDialog();
                } else {
                    tv.setText(getString(R.string.no_new_images));
                    toast(getContext(), getString(R.string.no_new_images));
                }
            } catch (Exception e) {
                tv.setText(getString(R.string.btn_add_error, e.toString()));
                Log.e("UsbSerial", "Could not add the extracted images", e);
            }
        });

        btnSave.setOnClickListener(v -> saveTv());

        btnDelete.setOnClickListener(v -> tv.setText(""));

        btnDecode.setOnClickListener(v -> {
            extractionGeneration++;
            //Method to decode the textview data
            extractedImagesBitmaps.clear();
            extractedImagesList.clear();
            try {
                extractHexImages(tv.getText().toString());
            } catch (NoSuchAlgorithmException e) {
                Log.e("UsbSerial", "Could not decode the captured data", e);
            } catch (RuntimeException e) {
                // Truncated or malformed capture data (zero-height image,
                // short PRINT line) must not crash the decode button.
                Log.e("UsbSerial", "Could not decode the captured data", e);
                tv.setText(getString(R.string.btn_add_error, e.toString()));
                return;
            }
            CustomGridViewAdapterImage customGridViewAdapterImage = new CustomGridViewAdapterImage(getContext(), R.layout.row_items, finalListImages, finalListBitmaps, true, true, false, null);
            gridView.setAdapter(customGridViewAdapterImage);
            tv.append(finalListImages.size() + " " + getString(R.string.images));
            btnAddImages.setVisibility(View.VISIBLE);
        });
        btnFullRom.setOnClickListener(v -> {
            extractionGeneration++;
            stopGbxCartLiveCamera(false);
            isRomExtracted = true;
            btnDelSav.setText(getString(R.string.delete_folder));

            btnAddImages.setVisibility(View.GONE);
            extractedImagesList.clear();
            extractedImagesBitmaps.clear();
            fullRomFileList.clear();
            fullRomFileBytes.clear();
            ensureGbxConnection(PendingUsbAction.FULL_ROM, this::fullRomDump, () -> {});
        });

        btnGbxCartLiveCamera.setOnClickListener(v -> {
            if (gbxCartLiveCameraTask != null) {
                stopGbxCartLiveCamera(true);
            } else {
                startGbxCartLiveCamera();
            }
        });
        btnLiveCameraSimulate.setOnClickListener(v -> {
            if (gbxCartLiveCameraTask != null) {
                stopGbxCartLiveCamera(true);
            } else {
                startSimulatedLiveCamera();
            }
        });
        btnSaveGbxCartLiveCameraFrame.setOnClickListener(v -> runLiveCapture());
        setupLiveCaptureModeBar(view);
        View framingGrid = view.findViewById(R.id.liveFramingGrid);
        framingGridOverlay = (LiveFramingGrid) framingGrid;
        liveMeteringCircle = view.findViewById(R.id.liveMeteringCircle);
        liveMeteringCircle.setOnMeteringListener(active -> {
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("active", active);
            } catch (JSONException ignored) {
            }
            Telemetry.record("spot_metering", telemetryPayload);
        });
        liveMeteringCircle.setOnZoomListener(new LiveMeteringCircleView.OnZoomListener() {
            @Override
            public void onZoomChanged(float ratio) {
                // The zoom only exists on the phone camera; a real Game Boy
                // Camera sensor has a fixed lens.
                if (simulatedPhoneCamera != null && simulatedPhoneCamera.zoomAvailable()) {
                    simulatedPhoneCamera.setZoomRatio(ratio);
                }
            }

            @Override
            public void onZoomFinished(float ratio) {
                livePreferences.values().edit().putFloat("zoom_ratio", ratio).apply();
                JSONObject telemetryPayload = new JSONObject();
                try {
                    telemetryPayload.put("ratio", ratio);
                } catch (JSONException ignored) {
                }
                Telemetry.record("zoom_changed", telemetryPayload);
            }
        });
        View gridButton = view.findViewById(R.id.btnLiveFramingGrid);
        boolean showGrid = livePreferences.values().getBoolean("framing_grid", false);
        framingGrid.setVisibility(showGrid ? View.VISIBLE : View.GONE);
        framingGridOverlay.setGridLinesVisible(showGrid);
        gridButton.setContentDescription(getString(showGrid ? R.string.live_grid_hide : R.string.live_grid_show));
        gridButton.setAlpha(showGrid ? 1f : 0.6f);
        gridButton.setOnClickListener(v -> {
            boolean visible = !framingGridOverlay.isGridLinesVisible();
            framingGridOverlay.setGridLinesVisible(visible);
            framingGrid.setVisibility(visible ? View.VISIBLE : View.GONE);
            v.setContentDescription(getString(visible ? R.string.live_grid_hide : R.string.live_grid_show));
            v.setAlpha(visible ? 1f : 0.6f);
            livePreferences.values().edit().putBoolean("framing_grid", visible).apply();
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("visible", visible);
            } catch (JSONException ignored) {
            }
            Telemetry.record("framing_grid_toggled", telemetryPayload);
        });
        view.findViewById(R.id.btnGbxCartLivePalette).setOnClickListener(v -> showLivePalettePicker());
        setupSceneProfileSelector(view);
        // Self-timer quick control: cycles OFF -> 3 s -> 10 s and persists.
        btnLiveCameraSelfTimer = view.findViewById(R.id.btnLiveCameraSelfTimer);
        liveSelfTimerCountdown = view.findViewById(R.id.liveSelfTimerCountdown);
        btnLiveCameraSelfTimer.setOnClickListener(v -> cycleSelfTimerDuration());
        updateSelfTimerButton();
        view.findViewById(R.id.btnGbxCartLiveFlash).setOnClickListener(v -> {
            if (simulatedPhoneCamera != null) {
                // Simulated mode holds the camera open, so setTorchMode cannot be
                // used: the torch is driven by the simulator's capture request.
                if (!simulatedPhoneCamera.torchAvailable()) return;
                boolean enabled = !simulatedPhoneCamera.isTorchActive();
                simulatedPhoneCamera.setTorch(enabled);
                updateLiveFlashButton(v, simulatedPhoneCamera.torchAvailable(),
                        enabled);
                livePreferences.values().edit().putBoolean("flash", enabled).apply();
                JSONObject telemetryPayload = new JSONObject();
                try {
                    telemetryPayload.put("enabled", enabled);
                    telemetryPayload.put("front", simulatedPhoneCamera.isFrontFacing());
                } catch (JSONException ignored) {
                }
                Telemetry.record("torch_toggled", telemetryPayload);
                return;
            }
            if (phoneTorch == null) return;
            try {
                v.setEnabled(false);
                boolean enabled = !phoneTorch.isEnabled();
                phoneTorch.setEnabled(enabled);
                livePreferences.values().edit().putBoolean("flash", enabled).apply();
                JSONObject telemetryPayload = new JSONObject();
                try {
                    telemetryPayload.put("enabled", enabled);
                } catch (JSONException ignored) {
                }
                Telemetry.record("torch_toggled", telemetryPayload);
            } catch (CameraAccessException | IllegalStateException | SecurityException e) {
                v.setEnabled(true);
                reportTorchError(e);
            }
        });
        View liveSettings = view.findViewById(R.id.layoutGbxCartLiveSettings);
        View previewContainer = (View) liveSettings.getParent();
        int maxSettingsHeight = Math.round(220 * getResources().getDisplayMetrics().density);
        previewContainer.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            // Only cap the height while the sheet overlays the preview; in the
            // landscape settings column it stretches to the column height.
            if (liveSettings.getParent() != previewContainer) return;
            int height = Math.min(maxSettingsHeight, bottom - top);
            if (height > 0 && liveSettings.getLayoutParams().height != height) {
                ViewGroup.LayoutParams params = liveSettings.getLayoutParams();
                params.height = height;
                liveSettings.setLayoutParams(params);
            }
        });
        ImageButton liveSettingsButton = view.findViewById(R.id.btnGbxCartLiveSettings);
        liveSettingsButton.setOnClickListener(v -> {
            boolean show = liveSettings.getVisibility() != View.VISIBLE;
            liveSettings.setVisibility(show ? View.VISIBLE : View.GONE);
            // The selfie-sensitivity ratio only applies to the phone camera
            // source; a real Game Boy Camera sensor has its own sensitivity.
            if (show && layoutLiveCameraSelfieSensitivity != null) {
                layoutLiveCameraSelfieSensitivity
                        .setVisibility(simulatedPhoneCamera != null ? View.VISIBLE : View.GONE);
            }
            liveSettingsButton.setContentDescription(getString(show
                    ? R.string.live_camera_hide_settings : R.string.live_camera_show_settings));
            applySettingsColumnVisibility(view);
        });
        view.findViewById(R.id.btnGbxCartLiveSwitchCamera)
                .setOnClickListener(v -> switchSimulatedCameraLens());
        view.findViewById(R.id.btnGbxCartLiveStop).setOnClickListener(v -> {
            if (isCameraDestination()) {
                // Arrived through nav_camera: the raw-USB mode selector is not part of
                // this destination, stopping the live view goes back to the gallery.
                stopGbxCartLiveCamera(false);
                NavHostFragment.findNavController(this).navigate(R.id.nav_gallery);
            } else {
                stopGbxCartLiveCamera(true);
            }
        });
        view.findViewById(R.id.btnLiveCameraRetry).setOnClickListener(v -> {
            cameraRetryHandler.removeCallbacks(cameraRetry);
            if (cameraWanted && gbxCartLiveCameraTask == null && !usbPermissionRequestInFlight) {
                startGbxCartLiveCamera();
            }
        });
        view.findViewById(R.id.btnLiveCameraPhoneFallback).setOnClickListener(v -> {
            // Same path as the source picker's phone-camera choice; the
            // telemetry payload marks how the switch happened.
            cartridgeCheckFailures = 0;
            DiagnosticSession.recordLog("USB",
                    "Live source selected: phone camera (cartridge-check failure fallback)");
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("source", "phone_camera");
                telemetryPayload.put("is_camera_reader", false);
                telemetryPayload.put("fallback_from", "cartridge_check_failed");
            } catch (JSONException ignored) {
            }
            Telemetry.record("live_source_selected", telemetryPayload);
            toast(requireContext(), getString(R.string.live_source_selected_phone_camera));
            startSimulatedLiveCamera();
        });
        view.findViewById(R.id.btnGbxCartLiveGallery).setOnClickListener(v -> {
            stopGbxCartLiveCamera(false);
            Bundle arguments = new Bundle();
            arguments.putBoolean(GalleryFragment.ARG_OPEN_LATEST_MEDIA, true);
            NavHostFragment.findNavController(this).navigate(R.id.nav_gallery, arguments);
        });
        // Community button (owner's decision): between the gallery button and
        // the capture button; opens the existing community screen.
        view.findViewById(R.id.btnGbxCartLiveCommunity).setOnClickListener(v -> {
            stopGbxCartLiveCamera(false);
            NavHostFragment.findNavController(this).navigate(R.id.nav_community);
        });
        setupGbxCartLiveCameraControls(view);

        btnReadRomName.setOnClickListener(v -> {
            stopGbxCartLiveCamera(false);
            ensureGbxConnection(PendingUsbAction.READ_ROM_NAME, this::completeReadRomName, () -> {});
        });

        btnReadRam.setOnClickListener(v -> {
            extractionGeneration++;
            stopGbxCartLiveCamera(false);
            btnDelSav.setText(getString(R.string.btn_delete_sav));

            isRomExtracted = false;
            btnAddImages.setVisibility(View.GONE);
            extractedImagesList.clear();
            extractedImagesBitmaps.clear();
            ensureGbxConnection(PendingUsbAction.READ_RAM, this::completeRamDump, () -> {});
        });

        btnReadPicNRec.setOnClickListener(v -> {
            extractionGeneration++;
            try {
                if (port == null || !port.isOpen()) {
                    if (!ensurePicNRecConnection(PendingUsbAction.READ_PICNREC)) {
                        return;
                    }
                }
                String rangeError = getPicNRecRangeError();
                if (!rangeError.isEmpty()) {
                    tv.setText(getString(R.string.picnrec_range_invalid) + rangeError);
                    return;
                }
                btnAddImages.setVisibility(View.GONE);
                listActiveImages.clear();
                listActiveBitmaps.clear();
                listDeletedImages.clear();
                listDeletedBitmaps.clear();
                listDeletedBitmapsRedStroke.clear();
                finalListImages.clear();
                finalListBitmaps.clear();
                new PicNRecCommands.ReadPicNRecAsyncTask(UsbSerialLink.wrap(port), getContext(), tv, parsePicNRecNumber(etPicNRecStart), parsePicNRecNumber(etPicNRecEnd)).bindToLifecycle(UsbSerialFragment.this).execute();
            } catch (Exception e) {
                tv.setText(getString(R.string.picnrec_error) + e.toString());
                Toast toast = Toast.makeText(getContext(), getString(R.string.picnrec_error) + e.toString(), Toast.LENGTH_LONG);
                toast.show();
            }
        });

        rbApe.setOnClickListener(v -> arduinoPrinterMode());
        rbPrint.setOnClickListener(v -> printOverArduinoMode());
        rbGbx.setOnClickListener(v -> gbxMode());
        rbPicNRec.setOnClickListener(v -> picNRecMode());
        rbPicoGbSerial.setOnClickListener(v -> picoGbSerialMode());
        btnImportPicoGbSerialBuffer.setOnClickListener(v -> importPicoGbSerialBuffer());
        btnClearPicoGbSerialBuffer.setOnClickListener(v -> clearPicoGbSerialBuffer());
        btnSelectAllPicoGbSerialBuffer.setOnClickListener(v -> selectAllPicoGbSerialBuffer());
        gridView.setOnItemClickListener((parent, itemView, position, id) -> {
            if (!picoGbSerialActive || position < 0 || position >= finalListImages.size()) {
                return;
            }
            if (picoGbSerialSelectedImages.contains(position)) {
                picoGbSerialSelectedImages.remove(Integer.valueOf(position));
            } else {
                picoGbSerialSelectedImages.add(position);
            }
            refreshPicoGbSerialBuffer();
        });

        btnPicNRecStartFirst.setOnClickListener(v -> etPicNRecStart.setText(String.valueOf(PicNRecCommands.FIRST_IMAGE_SLOT)));
        btnPicNRecStartCurrent.setOnClickListener(v -> etPicNRecStart.setText(String.valueOf(picNRecPreviewImageNumber)));
        btnPicNRecEndCurrent.setOnClickListener(v -> etPicNRecEnd.setText(String.valueOf(picNRecPreviewImageNumber)));
        btnPicNRecEndLast.setOnClickListener(v -> etPicNRecEnd.setText(String.valueOf(getPicNRecUiLastImageNumber())));
        btnPicNRecPreviewMinus.setOnClickListener(v -> setPicNRecPreviewImageNumber(picNRecPreviewImageNumber - 1, true));
        btnPicNRecPreviewPlus.setOnClickListener(v -> setPicNRecPreviewImageNumber(picNRecPreviewImageNumber + 1, true));
        btnPicNRecPreviewLast.setOnClickListener(v -> setPicNRecPreviewImageNumber(getPicNRecUiLastImageNumber(), true));
        btnPicNRecPreviewMinusTen.setOnClickListener(v -> setPicNRecPreviewImageNumber(picNRecPreviewImageNumber - 10, true));
        btnPicNRecPreviewPlusTen.setOnClickListener(v -> setPicNRecPreviewImageNumber(picNRecPreviewImageNumber + 10, true));
        btnPicNRecPreviewFirst.setOnClickListener(v -> setPicNRecPreviewImageNumber(PicNRecCommands.FIRST_IMAGE_SLOT, true));
        sbPicNRecPreview.setMax(PicNRecCommands.MAX_SUPPORTED_IMAGE_INDEX - PicNRecCommands.FIRST_IMAGE_SLOT);
        sbPicNRecPreview.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    setPicNRecPreviewImageNumber(PicNRecCommands.FIRST_IMAGE_SLOT + progress, false);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {

            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                setPicNRecPreviewImageNumber(PicNRecCommands.FIRST_IMAGE_SLOT + seekBar.getProgress(), true);
            }
        });
        if (!usbReceiverRegistered) {
            IntentFilter filter = new IntentFilter(ACTION_USB_PERMISSION);
            filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
            filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
            ContextCompat.registerReceiver(requireContext(), usbPermissionReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
            usbReceiverRegistered = true;
        }
        // Arrivals that auto-open the live view show the camera screen from
        // the very first frame: the reader interface never flashes while the
        // start settles, and with no USB reader plugged in the live view goes
        // straight to the simulated phone camera.
        if (openCameraOnStart && !firmwareOnStart) {
            setGbxCartLiveCameraLayout(true, view);
        }
        // The activity handles orientation changes itself, so the layout is
        // never re-inflated: if the screen is already landscape at creation
        // time, slide the live view into its side columns right away.
        liveViewInLandscapeLayout = false;
        liveViewColumnsMirrored = false;
        applyLiveViewLayoutOrientation(view, getResources().getConfiguration().orientation);
        registerDisplayRotationListener(view);
        return view;
    }

    /** True while the live view controls sit in the landscape side columns. */
    private boolean liveViewInLandscapeLayout;

    /** True while the landscape columns sit reversed (display rotation 270). */
    private boolean liveViewColumnsMirrored;

    private DisplayManager displayManager;
    private DisplayManager.DisplayListener displayRotationListener;

    /**
     * A 180-degree flip between the two landscape angles is not a
     * Configuration change (the orientation stays landscape), so the live
     * columns are mirrored through the display listener instead.
     */
    private void registerDisplayRotationListener(View view) {
        DisplayManager manager = (DisplayManager) requireContext()
                .getSystemService(Context.DISPLAY_SERVICE);
        if (manager == null) return;
        displayManager = manager;
        displayRotationListener = new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {}

            @Override
            public void onDisplayRemoved(int displayId) {}

            @Override
            public void onDisplayChanged(int displayId) {
                View current = getView();
                if (current != null) {
                    applyLiveViewLayoutOrientation(current,
                            getResources().getConfiguration().orientation);
                }
            }
        };
        manager.registerDisplayListener(displayRotationListener, null);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyLiveViewLayoutOrientation(getView(), newConfig.orientation);
        applySimulatedDisplayRotation();
    }

    /**
     * Slides the live view for the screen orientation. Portrait keeps the
     * classic strip layout — options on top, preview in the middle, buttons at
     * the bottom. Landscape moves the very same views into side columns:
     * options on the left, preview in the center, buttons on the right. Views
     * are re-parented, never re-inflated, so every listener survives the turn.
     */
    private void applyLiveViewLayoutOrientation(View view, int screenOrientation) {
        if (view == null) return;
        boolean landscape = screenOrientation == Configuration.ORIENTATION_LANDSCAPE;
        android.view.Display display = view.getDisplay();
        int displayRotation = display != null ? display.getRotation() : Surface.ROTATION_0;
        // Rotation 270 turns the phone the other way around: the columns swap
        // so the capture side always faces the navigation-bar edge (the USB-C
        // side) and the options stay next to the top edge of the screen.
        boolean mirror = landscape && displayRotation == Surface.ROTATION_270;
        if (landscape == liveViewInLandscapeLayout && mirror == liveViewColumnsMirrored) return;
        liveViewInLandscapeLayout = landscape;
        liveViewColumnsMirrored = mirror;

        LinearLayout controls = view.findViewById(R.id.layoutGbxCartLiveCameraControls);
        LinearLayout optionsRow = view.findViewById(R.id.liveOptionsRow);
        HorizontalScrollView optionsStrip = view.findViewById(R.id.liveCameraTopControls);
        ScrollView optionsColumn = view.findViewById(R.id.liveOptionsColumn);
        LinearLayout stage = view.findViewById(R.id.liveCameraStage);
        FrameLayout previewFrame = view.findViewById(R.id.livePreviewFrame);
        LinearLayout settingsColumn = view.findViewById(R.id.liveSettingsColumn);
        View settingsSheet = view.findViewById(R.id.layoutGbxCartLiveSettings);
        FrameLayout bottomFrame = view.findViewById(R.id.liveBottomFrame);
        HorizontalScrollView quickStrip = view.findViewById(R.id.liveCameraQuickControls);
        LinearLayout quickRow = view.findViewById(R.id.liveQuickRow);
        LinearLayout shutterRow = view.findViewById(R.id.liveShutterRow);
        LinearLayout buttonsColumn = view.findViewById(R.id.liveButtonsColumn);
        ScrollView quickColumnScroller = view.findViewById(R.id.liveQuickColumnScroller);
        LinearLayout buttonsStack = view.findViewById(R.id.liveButtonsStack);
        LinearLayout shutterSlot = view.findViewById(R.id.liveShutterSlot);
        LinearLayout shutterLeftGroup = view.findViewById(R.id.liveShutterLeftGroup);
        LinearLayout shutterRightGroup = view.findViewById(R.id.liveShutterRightGroup);
        View carousel = view.findViewById(R.id.liveCameraPaletteCarousel);

        float density = getResources().getDisplayMetrics().density;
        int spacing = Math.round(8 * density);
        int carouselHeight = Math.round(64 * density);
        int shutterRowHeight = Math.round(112 * density);
        int settingsSheetHeight = Math.round(220 * density);

        controls.setOrientation(landscape ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        stage.setLayoutParams(new LinearLayout.LayoutParams(
                landscape ? 0 : LinearLayout.LayoutParams.MATCH_PARENT,
                landscape ? LinearLayout.LayoutParams.MATCH_PARENT : 0,
                1f));

        if (landscape) {
            optionsStrip.setVisibility(View.GONE);
            optionsColumn.setVisibility(View.VISIBLE);
            optionsRow.setOrientation(LinearLayout.VERTICAL);
            stackColumnChildren(optionsRow, spacing);
            moveView(optionsRow, optionsColumn, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_HORIZONTAL));

            bottomFrame.setVisibility(View.GONE);
            buttonsColumn.setVisibility(View.VISIBLE);
            quickRow.setOrientation(LinearLayout.VERTICAL);
            stackColumnChildren(quickRow, spacing);
            moveView(quickRow, buttonsStack, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            // The shutter row turns into the capture column: the same two
            // weighted side groups that center the shutter in the portrait
            // row now spread it over the column — gallery/community stacked
            // over the top half, selfie pinned at the bottom, shutter exactly
            // centered vertically. The selfie button's portrait side margin
            // must go, or it would sit off-center in the narrow column.
            shutterRow.setOrientation(LinearLayout.VERTICAL);
            clearRowSideMargins(shutterRow);
            setShutterSideGroupParams(shutterLeftGroup, true, Gravity.CENTER_HORIZONTAL);
            setShutterSideGroupParams(shutterRightGroup, true,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            setMarginEnd(shutterRightGroup.findViewById(R.id.btnGbxCartLiveSwitchCamera), 0);
            moveView(shutterRow, shutterSlot, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
            moveView(carousel, previewFrame, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, carouselHeight, Gravity.BOTTOM));
            // The settings sheet becomes a column between the preview and the
            // shutter buttons instead of overlaying the image.
            moveView(settingsSheet, settingsColumn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            applySettingsColumnVisibility(view);
            // Inside the buttons column the capture side hugs the screen
            // edge: shutter column first when the column sits on the left,
            // last when it sits on the right.
            int columnGap = Math.round(8 * density);
            if (mirror) {
                orderChildren(buttonsColumn, shutterSlot, quickColumnScroller);
                setMarginStart(shutterSlot, 0);
                setMarginStart(quickColumnScroller, columnGap);
                orderChildren(controls, buttonsColumn, settingsColumn, stage, optionsColumn, optionsStrip);
            } else {
                orderChildren(buttonsColumn, quickColumnScroller, shutterSlot);
                setMarginStart(shutterSlot, columnGap);
                setMarginStart(quickColumnScroller, 0);
                orderChildren(controls, optionsStrip, optionsColumn, settingsColumn, stage, buttonsColumn);
            }
        } else {
            optionsColumn.setVisibility(View.GONE);
            optionsStrip.setVisibility(View.VISIBLE);
            optionsRow.setOrientation(LinearLayout.HORIZONTAL);
            stackColumnChildren(optionsRow, 0);
            moveView(optionsRow, optionsStrip, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

            buttonsColumn.setVisibility(View.GONE);
            bottomFrame.setVisibility(View.VISIBLE);
            quickRow.setOrientation(LinearLayout.HORIZONTAL);
            stackColumnChildren(quickRow, 0);
            moveView(quickRow, quickStrip, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
            shutterRow.setOrientation(LinearLayout.HORIZONTAL);
            stackColumnChildren(shutterRow, 0);
            // Back to the balanced row: two weighted side groups center the
            // shutter, the left group spreads gallery/community evenly in
            // the left space, the right group keeps the selfie button
            // exactly where it always sat (16dp from the right edge).
            setShutterSideGroupParams(shutterLeftGroup, false, Gravity.CENTER_VERTICAL);
            setShutterSideGroupParams(shutterRightGroup, false,
                    Gravity.END | Gravity.CENTER_VERTICAL);
            int sideMargin = Math.round(16 * density);
            setMarginEnd(shutterRightGroup.findViewById(R.id.btnGbxCartLiveSwitchCamera), sideMargin);
            moveView(shutterRow, controls, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, shutterRowHeight));
            // The settings sheet goes back to overlaying the preview bottom.
            settingsColumn.setVisibility(View.GONE);
            moveView(settingsSheet, previewFrame, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, settingsSheetHeight, Gravity.BOTTOM));
            moveView(carousel, bottomFrame, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, carouselHeight,
                    Gravity.TOP | Gravity.START));
            orderChildren(controls, optionsStrip, optionsColumn, stage, settingsColumn,
                    bottomFrame, shutterRow, buttonsColumn);
        }
    }

    /**
     * Flips the simulated phone camera between its front and back lens and
     * restarts the live pipeline on the new lens. Single entry point (the
     * shutter-row flip button), so the telemetry event
     * ({@code camera_lens_switched}, payload {@code front}) is recorded
     * once, on the same path as before.
     */
    private void switchSimulatedCameraLens() {
        if (simulatedPhoneCamera == null) {
            toast(requireContext(), getString(R.string.live_camera_switch_camera_unavailable));
            return;
        }
        boolean frontCamera = !livePreferences.values().getBoolean("simulated_front_camera", false);
        livePreferences.values().edit().putBoolean("simulated_front_camera", frontCamera).apply();
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("front", frontCamera);
        } catch (JSONException ignored) {
        }
        Telemetry.record("camera_lens_switched", telemetryPayload);
        DiagnosticSession.recordLog("USB", "Switching simulated camera to "
                + (frontCamera ? "front" : "back") + " lens");
        // Full restart through the simulated-source pipeline: a new
        // PhoneCameraSimulator opens the other lens with its own session.
        stopGbxCartLiveCamera(false);
        startSimulatedLiveCamera(false);
    }

    /**
     * Shows the lens-switch button only for the simulated phone camera
     * source (a real Game Boy Camera sensor has a fixed lens).
     */
    private void updateLensSwitchControls(View view) {
        view.findViewById(R.id.btnGbxCartLiveSwitchCamera)
                .setVisibility(simulatedPhoneCamera != null ? View.VISIBLE : View.GONE);
    }

    /**
     * The landscape settings column shows only while the settings sheet is
     * open — an empty column would waste preview width.
     */
    private void applySettingsColumnVisibility(View view) {
        if (view == null) return;
        View column = view.findViewById(R.id.liveSettingsColumn);
        View sheet = view.findViewById(R.id.layoutGbxCartLiveSettings);
        boolean show = liveViewInLandscapeLayout && sheet.getVisibility() == View.VISIBLE;
        column.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** Re-parents a view, dropping it from its current parent first. */
    private static void moveView(View child, ViewGroup newParent, ViewGroup.LayoutParams params) {
        ViewGroup oldParent = (ViewGroup) child.getParent();
        if (oldParent != null) oldParent.removeView(child);
        newParent.addView(child, params);
    }

    /** Drops the start/end margins the portrait row used as spacing. */
    private static void clearRowSideMargins(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            ViewGroup.LayoutParams lp = child.getLayoutParams();
            if (lp instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams llp = (LinearLayout.LayoutParams) lp;
                llp.setMarginStart(0);
                llp.setMarginEnd(0);
                child.setLayoutParams(llp);
            }
        }
    }

    /** Sets just the start margin of a LinearLayout child. */
    private static void setMarginStart(View child, int marginPx) {
        ViewGroup.LayoutParams lp = child.getLayoutParams();
        if (lp instanceof LinearLayout.LayoutParams) {
            ((LinearLayout.LayoutParams) lp).setMarginStart(marginPx);
            child.setLayoutParams(lp);
        }
    }

    /** Sets just the end margin of a LinearLayout child. */
    private static void setMarginEnd(View child, int marginPx) {
        ViewGroup.LayoutParams lp = child.getLayoutParams();
        if (lp instanceof LinearLayout.LayoutParams) {
            ((LinearLayout.LayoutParams) lp).setMarginEnd(marginPx);
            child.setLayoutParams(lp);
        }
    }

    /**
     * Re-shapes one side group of the balanced shutter row for the current
     * orientation. Both groups carry the same weight so the shutter stays
     * exactly centered on the row/column axis. In the portrait row the left
     * group's two cells grow horizontally (gallery and community spread
     * symmetrically over the left space, each button centered in its cell);
     * in the landscape column the cells grow vertically (gallery above
     * community over the top half, selfie dropped to the bottom).
     */
    private static void setShutterSideGroupParams(LinearLayout group, boolean landscape,
                                                  int groupGravity) {
        group.setOrientation(landscape ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        group.setGravity(groupGravity);
        LinearLayout.LayoutParams groupParams = (LinearLayout.LayoutParams) group.getLayoutParams();
        groupParams.width = landscape ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
        groupParams.height = landscape ? 0 : ViewGroup.LayoutParams.MATCH_PARENT;
        groupParams.weight = 1f;
        group.setLayoutParams(groupParams);
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (!(child instanceof FrameLayout)) continue;
            LinearLayout.LayoutParams cellParams = (LinearLayout.LayoutParams) child.getLayoutParams();
            cellParams.width = landscape ? ViewGroup.LayoutParams.MATCH_PARENT
                    : ViewGroup.LayoutParams.WRAP_CONTENT;
            cellParams.height = landscape ? ViewGroup.LayoutParams.WRAP_CONTENT
                    : ViewGroup.LayoutParams.MATCH_PARENT;
            cellParams.weight = 1f;
            child.setLayoutParams(cellParams);
        }
    }

    /** Re-orders the direct children that currently belong to the parent. */
    private static void orderChildren(LinearLayout parent, View... order) {
        List<View> present = new ArrayList<>();
        for (View child : order) {
            if (child.getParent() == parent) present.add(child);
        }
        for (View child : present) parent.removeView(child);
        for (View child : present) parent.addView(child);
    }

    /** Spaces the children of a row that just flipped into a vertical column. */
    private static void stackColumnChildren(LinearLayout row, int topMarginPx) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            ViewGroup.LayoutParams lp = child.getLayoutParams();
            if (lp instanceof LinearLayout.LayoutParams) {
                ((LinearLayout.LayoutParams) lp).topMargin = topMarginPx;
                child.setLayoutParams(lp);
            }
        }
    }

    private void setupPanoramaSessionControls(View view) {
        layoutPanoramaSession = view.findViewById(R.id.layoutPanoramaSession);
        tvPanoramaStatus = view.findViewById(R.id.tvPanoramaStatus);
        tvPanoramaFrameCount = view.findViewById(R.id.tvPanoramaFrameCount);
        btnPanoramaFinish = view.findViewById(R.id.btnPanoramaFinish);
        panoramaAppContext = requireContext().getApplicationContext();
        if (panoramaController == null) {
            panoramaController = new PanoramaController(panoramaAppContext, StaticValues.db,
                    new PanoramaController.Listener() {
                        @Override
                        public void onSessionChanged(PanoramaSession session, int savedFrameCount) {
                            panoramaSession = session;
                            panoramaSavedFrameCount = savedFrameCount;
                            if (session != null) panoramaStartPending = false;
                            if (session == null || !PanoramaSession.STATE_CALIBRATING.equals(session.getState())) {
                                panoramaCalibrationRequestedFromToggle = false;
                            }
                            if (session == null || PanoramaSession.STATE_COMPLETED.equals(session.getState())
                                    || PanoramaSession.STATE_FAILED.equals(session.getState())
                                    || PanoramaSession.STATE_CANCELLED.equals(session.getState())) {
                                panoramaCalibrationUnlockAtMs = 0L;
                            }
                            updatePanoramaControls();
                        }

                        @Override
                        public void onOrientationChanged(OrientationTracker.Source source,
                                                         OrientationTracker.Reading reading,
                                                         double yawOffset, double pitchOffset,
                                                         double rollOffset) {
                            latestPanoramaReading = reading;
                            if (panoramaCalibrationRequestedFromToggle
                                    && source != OrientationTracker.Source.UNAVAILABLE
                                    && panoramaSession != null
                                    && PanoramaSession.STATE_CALIBRATING.equals(panoramaSession.getState())) {
                                if (panoramaController.calibrate()) {
                                    panoramaCalibrationRequestedFromToggle = false;
                                    startPanoramaCalibrationCountdown();
                                }
                            }
                            updatePanoramaControls();
                        }

                        @Override
                        public void onCaptureReady(PanoramaFrame frame, byte[] imageBytes,
                                                   GBxCartCommands.LivePalette palette,
                                                   long captureTimestampNanos) {
                            panoramaPhotoSaving = true;
                            updatePanoramaControls();
                            JSONObject telemetryPayload = new JSONObject();
                            try {
                                telemetryPayload.put("source", simulatedPhoneCamera != null
                                        ? "phone_camera" : "reader");
                                String paletteId = palette != null ? palette.id : null;
                                telemetryPayload.put("palette", paletteId == null ? null
                                        : paletteId.length() > 60 ? paletteId.substring(0, 60) : paletteId);
                                // Every live source emits the Game Boy convention
                                // tone 0 = bright since the v1.8.1 polarity fix
                                // (GBxCartCommands.LIVE_BRIGHT_TONE_INDEX), so
                                // brightHigh is false for readers and the phone
                                // simulator alike.
                                JSONObject imageAnalysis = FrameAnalysis.analyze(imageBytes, false);
                                if (imageAnalysis != null) telemetryPayload.put("image", imageAnalysis);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("panorama_frame_captured", telemetryPayload);
                            saveLiveCameraPhoto(imageBytes, palette, frame, captureTimestampNanos);
                        }

                        @Override
                        public void onPanoramaExported(String location, int frameCount) {
                            toast(panoramaAppContext, getString(R.string.panorama_canvas_saved,
                                    frameCount, location));
                        }

                        @Override
                        public void onError(String message) {
                            panoramaStartPending = false;
                            panoramaCalibrationRequestedFromToggle = false;
                            panoramaCalibrationUnlockAtMs = 0L;
                            updatePanoramaControls();
                            toast(panoramaAppContext, message);
                        }
                    });
        }
        btnPanoramaFinish.setOnClickListener(ignored -> panoramaController.finish());
        updatePanoramaControls();
    }

    private void updatePanoramaControls() {
        if (tvPanoramaStatus == null) return;
        boolean hasSession = panoramaSession != null;
        String state = hasSession ? panoramaSession.getState() : null;
        boolean terminal = PanoramaSession.STATE_COMPLETED.equals(state)
                || PanoramaSession.STATE_FAILED.equals(state)
                || PanoramaSession.STATE_CANCELLED.equals(state);
        boolean active = hasSession && !terminal;
        boolean paused = PanoramaSession.STATE_PAUSED.equals(state);
        boolean ready = PanoramaSession.STATE_READY.equals(state);
        boolean pendingCapture = panoramaController != null && panoramaController.hasPendingCapture();
        boolean calibrationCountdown = active && panoramaCalibrationUnlockAtMs > 0L
            && android.os.SystemClock.elapsedRealtime() < panoramaCalibrationUnlockAtMs;

        layoutPanoramaSession.setVisibility(active || panoramaStartPending ? View.VISIBLE : View.GONE);
        if (panoramaStartPending || (active && (calibrationCountdown || panoramaCalibrationRequestedFromToggle))) {
            tvPanoramaStatus.setText(R.string.panorama_calibration_countdown);
        } else if (hasSession) {
            tvPanoramaStatus.setText(getString(R.string.panorama_session_state, state));
        } else {
            tvPanoramaStatus.setText(R.string.panorama_no_session);
        }
        if (tvPanoramaFrameCount != null) {
            tvPanoramaFrameCount.setText(getString(R.string.panorama_frame_count, panoramaSavedFrameCount));
        }
        boolean canTakePhoto = gbxCartLiveCameraTask != null && lastGbxCartLiveCameraFrame != null
            && !panoramaPhotoSaving;
        if (active) {
            canTakePhoto = ready && !calibrationCountdown && !pendingCapture && !panoramaPhotoSaving
                && latestPanoramaReading != null && latestPanoramaReading.calibrated
                && gbxCartLiveCameraTask != null;
        }
        capturePhotoEnabled = canTakePhoto;
        updateCaptureButton();
        if (btnPanoramaFinish != null) {
            boolean canFinish = (PanoramaSession.STATE_READY.equals(state) || paused) && !calibrationCountdown;
            btnPanoramaFinish.setVisibility(active ? View.VISIBLE : View.GONE);
            btnPanoramaFinish.setEnabled(canFinish && !pendingCapture && !panoramaPhotoSaving);
        }
    }

    /**
     * Insta360 Flow gimbal commands (opt-in setting, see GimbalInputMapper).
     * The guards mirror the on-screen shutter: nothing runs without an
     * active live session.
     */
    private final GimbalInputMapper.Delegate gimbalDelegate = new GimbalInputMapper.Delegate() {
        @Override
        public void onGimbalShutter() {
            if (gbxCartLiveCameraTask == null) return;
            runLiveCapture();
        }

        @Override
        public void onGimbalZoom(boolean zoomIn) {
            applyGimbalZoomStep(zoomIn);
        }

        @Override
        public void onGimbalTogglePhotoVideo() {
            if (gbxCartLiveCameraTask == null) return;
            // Panorama keeps its own flow: the toggle only flips photo <-> video.
            if (liveCaptureMode == LIVE_CAPTURE_MODE_PHOTO) {
                setLiveCaptureMode(LIVE_CAPTURE_MODE_VIDEO);
            } else if (liveCaptureMode == LIVE_CAPTURE_MODE_VIDEO) {
                setLiveCaptureMode(LIVE_CAPTURE_MODE_PHOTO);
            }
        }
    };

    /**
     * Zoom glide driven by the Flow's zoom wheel. The ratio interpolates in
     * log space over a fixed duration, so every camera update is the same
     * multiplicative step: the low-frame-rate preview reads as one even
     * glide instead of the uneven "30% of the remaining distance" jumps.
     */
    private static final long GIMBAL_ZOOM_GLIDE_MS = 300L;
    private float gimbalZoomTarget = 1f;
    private float gimbalZoomStartRatio = 1f;
    private long gimbalZoomStartMs;
    private boolean gimbalZoomAnimating = false;
    private final Runnable gimbalZoomTick = new Runnable() {
        @Override
        public void run() {
            gimbalZoomAnimating = false;
            if (simulatedPhoneCamera == null || !simulatedPhoneCamera.zoomAvailable()) return;
            float progress = Math.min(1f,
                    (android.os.SystemClock.uptimeMillis() - gimbalZoomStartMs)
                            / (float) GIMBAL_ZOOM_GLIDE_MS);
            // Even multiplicative steps: interpolate the log of the ratio.
            double startLog = Math.log(Math.max(gimbalZoomStartRatio, 1f));
            double targetLog = Math.log(Math.max(gimbalZoomTarget, 1f));
            float ratio = (float) Math.exp(startLog + (targetLog - startLog) * progress);
            if (progress >= 1f) ratio = gimbalZoomTarget;
            simulatedPhoneCamera.setZoomRatio(ratio);
            if (liveMeteringCircle != null) liveMeteringCircle.setZoomRatio(ratio);
            if (progress >= 1f) {
                livePreferences.values().edit().putFloat("zoom_ratio", ratio).apply();
            } else {
                gimbalZoomAnimating = true;
                mainHandler.postDelayed(this, 50L);
            }
        }
    };

    /** One Insta360 Flow zoom-wheel step on the phone camera (verified 2026-12-29). */
    private void applyGimbalZoomStep(boolean zoomIn) {
        // The zoom only exists on the phone camera; a real Game Boy Camera
        // sensor has a fixed lens.
        if (simulatedPhoneCamera == null || !simulatedPhoneCamera.zoomAvailable()) return;
        // A pinch may have changed the zoom since the last wheel event: the
        // glide always starts from the ratio currently on screen.
        if (!gimbalZoomAnimating) {
            gimbalZoomTarget = simulatedPhoneCamera.getZoomRatio();
            gimbalZoomStartRatio = simulatedPhoneCamera.getZoomRatio();
            gimbalZoomStartMs = android.os.SystemClock.uptimeMillis();
        }
        gimbalZoomTarget = Math.max(1f, Math.min(simulatedPhoneCamera.maxZoomRatio(),
                gimbalZoomTarget * (zoomIn ? 1.15f : 0.87f)));
        mainHandler.removeCallbacks(gimbalZoomTick);
        mainHandler.post(gimbalZoomTick);
    }

    @Override
    public void onStart() {
        super.onStart();
        if (panoramaController != null) panoramaController.loadRecoverableSession();
        GimbalInputMapper.setDelegate(requireContext(), gimbalDelegate);
    }

    @Override
    public void onResume() {
        super.onResume();
        updateUsbConnectionStatus(usbPermissionRequestInFlight
            ? UsbConnectionState.WAITING : detectUsbConnectionState());
        if (openCameraOnStart) {
            openCameraOnStart = false;
            // Camera-first destinations also switch to the GBxCart mode
            // controls; the reader screen (nav_usbserial) keeps its mode
            // selector available once the live view is closed, so only
            // the live camera starts there.
            if (isCameraDestination()) {
                prepareGbxCameraMode();
            }
            // The startup loading may still be running (palettes, gallery):
            // starting before it finishes aborts for lack of palettes and
            // drops the user on the reader interface. Wait for the load.
            MainActivity.whenLoaded(() -> {
                if (!isAdded() || getView() == null || !isResumed()) return;
                startGbxCartLiveCamera();
            });
        } else if (firmwareOnStart) {
            requireView().post(() -> {
                if (!isAdded() || getView() == null || !isResumed() || !firmwareOnStart) return;
                firmwareOnStart = false;
                // connect first so the app-mode port is up (0xF1 is sent on it); when the
                // reader is already stuck in bootloader mode the connect fails and the
                // rescue flash still runs, without an app port
                ensureGbxConnection(PendingUsbAction.NONE, () -> runFirmwareUpdate("debug"),
                        () -> runFirmwareUpdate("debug"));
            });
        } else if (pendingUsbAction == PendingUsbAction.GBX_LIVE_CAMERA
                && pendingPermissionDevice != null && manager != null
                && manager.hasPermission(pendingPermissionDevice)) {
            usbPermissionRequestInFlight = false;
            resumePendingUsbAction();
        } else if (cameraWanted && usbPermissionRequestInFlight
                && pendingUsbAction == PendingUsbAction.GBX_LIVE_CAMERA) {
            usbPermissionRequestInFlight = false;
            pendingUsbAction = PendingUsbAction.NONE;
            updateUsbConnectionStatus(UsbConnectionState.DISCONNECTED);
            tvGbxCartLiveCameraStatus.setText(R.string.live_camera_permission_denied);
            requireView().findViewById(R.id.btnLiveCameraRetry).setVisibility(View.VISIBLE);
        } else if (liveCameraReopenPending) {
            liveCameraReopenPending = false;
            requireView().post(() -> {
                if (!isAdded() || getView() == null || !isResumed()) return;
                if (cameraWanted || gbxCartLiveCameraTask != null || usbPermissionRequestInFlight
                        || firmwareUpdateInProgress) return;
                // Reopening the app after it was stopped (home, screen off,
                // launcher): the live view is the home screen, so it starts
                // again — on the reader when one is present, on the phone
                // camera when nothing is connected. Opening the app must
                // never land on the stopped reader screen.
                if (isCameraDestination()) {
                    prepareGbxCameraMode();
                }
                startGbxCartLiveCamera();
            });
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        GimbalInputMapper.clearDelegate(gimbalDelegate);
        if (panoramaController != null) panoramaController.pause();
        // The USB receiver stays registered while stopped so ATTACHED/DETACHED
        // are still handled; only the streaming IO manager is stopped here.
        if (usbIoManager != null) {
            usbIoManager.stop();
        }
        stopPicoGbSerialReceiving();
        if (!(cameraWanted && usbPermissionRequestInFlight
                && pendingUsbAction == PendingUsbAction.GBX_LIVE_CAMERA)) {
            stopGbxCartLiveCamera(false);
        }
        // The live camera above is stopped on every backgrounding; reopening
        // the app resumes it, like every arrival on this screen does.
        liveCameraReopenPending = true;
    }

    @Override
    public void onDestroyView() {
        extractionGeneration++;
        mainHandler.removeCallbacks(gimbalZoomTick);
        if (usbReceiverRegistered) {
            try {
                requireContext().unregisterReceiver(usbPermissionReceiver);
            } catch (IllegalArgumentException ignored) {
                // receiver was already unregistered
            }
            usbReceiverRegistered = false;
        }
        if (usbIoManager != null) {
            usbIoManager.stop();
        }
        GBxCartCommands.setDiagnosticListener(null);
        // The views are gone: drop the pending self-timer countdown and its
        // overlay references so a late tick can never touch a dead view.
        mainHandler.removeCallbacks(selfTimerTick);
        selfTimer.cancel();
        btnLiveCameraSelfTimer = null;
        liveSelfTimerCountdown = null;
        tvPanoramaStatus = null;
        tvPanoramaFrameCount = null;
        layoutPanoramaSession = null;
        btnPanoramaFinish = null;
        if (displayManager != null && displayRotationListener != null) {
            displayManager.unregisterDisplayListener(displayRotationListener);
        }
        displayManager = null;
        displayRotationListener = null;
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        if (panoramaController != null) panoramaController.close();
        super.onDestroy();
    }

    private void resumePendingUsbAction() {
        PendingUsbAction action = pendingUsbAction;
        pendingUsbAction = PendingUsbAction.NONE;

        switch (action) {
            case GBX_MODE:
                gbxMode();
                break;
            case READ_ROM_NAME:
                ensureGbxConnection(PendingUsbAction.READ_ROM_NAME, this::completeReadRomName, () -> {});
                break;
            case READ_RAM:
                ensureGbxConnection(PendingUsbAction.READ_RAM, this::completeRamDump, () -> {});
                break;
            case FULL_ROM:
                ensureGbxConnection(PendingUsbAction.FULL_ROM, this::fullRomDump, () -> {});
                break;
            case GBX_LIVE_CAMERA:
                startGbxCartLiveCamera();
                break;
            case PICNREC_MODE:
                picNRecMode();
                break;
            case READ_PICNREC:
                if (ensurePicNRecConnection(PendingUsbAction.READ_PICNREC)) {
                    // The Start/End fields may still hold invalid text: validate
                    // before parsing, like the button handler does, or garbage
                    // plus a permission grant crashes inside onReceive.
                    String rangeError = getPicNRecRangeError();
                    if (!rangeError.isEmpty()) {
                        tv.setText(getString(R.string.picnrec_range_invalid) + rangeError);
                        break;
                    }
                    new PicNRecCommands.ReadPicNRecAsyncTask(UsbSerialLink.wrap(port), getContext(), tv, parsePicNRecNumber(etPicNRecStart), parsePicNRecNumber(etPicNRecEnd)).bindToLifecycle(UsbSerialFragment.this).execute();
                }
                break;
            case CLEAR_PICNREC:
                if (ensurePicNRecConnection(PendingUsbAction.CLEAR_PICNREC)) {
                    clearPicNRecMemory();
                }
                break;
            case PICO_GB_SERIAL_MODE:
                picoGbSerialMode();
                break;
            case NONE:
            default:
                break;
        }
    }

    private void ui(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (isAdded()) action.run();
        } else {
            mainHandler.post(() -> {
                if (isAdded()) action.run();
            });
        }
    }

    private boolean isFirmwareUpdateAvailable() {
        if (port != null && port.isOpen() && GBxCartCommands.isGbFlashPort(UsbSerialLink.wrap(port))) return true;
        // rescue path: the reader may be stuck in bootloader mode after an interrupted
        // update, so the app-mode firmware query fails and no session exists; the button
        // stays available when the last identified reader was a GBFlash and one is plugged in
        Context context = getContext();
        if (context == null || manager == null) return false;
        String last = context.getSharedPreferences(PREFS_USB_READER, Context.MODE_PRIVATE)
                .getString(PREF_LAST_READER_PROTOCOL, "");
        return last.startsWith("gbflash")
                && !CameraUsbDevices.findAllCandidates(CameraUsbDevices.findAllDrivers(manager)).isEmpty();
    }

    private void updateFirmwareUpdateButtonVisibility() {
        if (!isAdded()) return;
        int visibility = isFirmwareUpdateAvailable() ? View.VISIBLE : View.GONE;
        if (btnFirmwareUpdate != null) btnFirmwareUpdate.setVisibility(visibility);
    }

    private void confirmFirmwareUpdate() {
        Context context = getContext();
        if (context == null || firmwareUpdateInProgress) return;
        if (!isFirmwareUpdateAvailable()) {
            Toast.makeText(context, R.string.firmware_update_not_gbflash, Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.firmware_update_confirm_title)
                .setMessage(R.string.firmware_update_confirm_message)
                .setPositiveButton(R.string.firmware_update_start, (dialog, which) -> runFirmwareUpdate())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void runFirmwareUpdate() {
        runFirmwareUpdate("button");
    }

    private void runFirmwareUpdate(String trigger) {
        if (firmwareUpdateInProgress) return;
        if (connectionAttemptInProgress) {
            Context context = getContext();
            if (context != null) {
                Toast.makeText(context, R.string.firmware_update_wait_connection, Toast.LENGTH_LONG).show();
            }
            return;
        }
        Context context = getContext();
        if (context != null && !isFirmwareUpdateAvailable()) {
            Toast.makeText(context, R.string.firmware_update_not_gbflash, Toast.LENGTH_LONG).show();
            return;
        }
        firmwareUpdateInProgress = true;
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("trigger", trigger);
        } catch (JSONException ignored) {
        }
        Telemetry.record("firmware_update_started", telemetryPayload);
        stopGbxCartLiveCamera(false);
        final UsbSerialPort targetPort = port;
        final Context appContext = requireContext().getApplicationContext();
        final String firmwareFailedMessage = getString(R.string.firmware_update_failed);
        final UsbManager usbManager = (UsbManager) requireContext().getSystemService(Context.USB_SERVICE);
        if (usbIoManager != null) {
            usbIoManager.stop();
        }
        if (btnFirmwareUpdate != null) btnFirmwareUpdate.setVisibility(View.GONE);
        new AppTask<Void, Void, Boolean>() {
            @Override
            protected Boolean doInBackground(Void... params) {
                try {
                    byte[] firmware = GBFlashFirmwareUpdater.loadFirmware(appContext);
                    GBFlashFirmwareUpdater.updateFirmware(appContext, usbManager, targetPort, firmware,
                            (message, percent) -> ui(() -> tv.append("\n" + message
                                    + (percent >= 0 ? " " + percent + "%" : ""))));
                    return true;
                } catch (Exception e) {
                    DiagnosticSession.recordException("Firmware update", e);
                    final String detail = e.getMessage() == null ? e.toString() : e.getMessage();
                    ui(() -> tv.append("\n" + firmwareFailedMessage + " " + detail));
                    return false;
                }
            }

            @Override
            protected void onPostExecute(Boolean success) {
                firmwareUpdateInProgress = false;
                JSONObject telemetryPayload = new JSONObject();
                try {
                    telemetryPayload.put("success", Boolean.TRUE.equals(success));
                } catch (JSONException ignored) {
                }
                Telemetry.record("firmware_update_finished", telemetryPayload);
                // the flash drops the app-mode session (the reader re-enumerates):
                // release the stale port/connection and re-evaluate the button so a
                // reader left in bootloader mode can be rescued right away
                closeCurrentUsbConnection();
                if (!isAdded()) return;
                updateFirmwareUpdateButtonVisibility();
                Toast.makeText(getContext(),
                        Boolean.TRUE.equals(success)
                                ? R.string.firmware_update_success : R.string.firmware_update_failed,
                        Toast.LENGTH_LONG).show();
            }

            @Override
            protected void onError(Throwable throwable) {
                firmwareUpdateInProgress = false;
                JSONObject telemetryPayload = new JSONObject();
                try {
                    telemetryPayload.put("success", false);
                    String errorMessage = throwable.getMessage() == null
                            ? throwable.toString() : throwable.getMessage();
                    telemetryPayload.put("error", errorMessage.length() > 300
                            ? errorMessage.substring(0, 300) : errorMessage);
                } catch (JSONException ignored) {
                }
                Telemetry.record("firmware_update_finished", telemetryPayload);
                DiagnosticSession.recordException("Firmware update", throwable);
                closeCurrentUsbConnection();
                if (!isAdded()) return;
                updateFirmwareUpdateButtonVisibility();
                Toast.makeText(getContext(), R.string.firmware_update_failed, Toast.LENGTH_LONG).show();
            }
            // Deliberately NOT bound to the fragment lifecycle: cancelling this
            // task mid-flash would interrupt the firmware write half-way through
            // and brick the reader. The flash must run to completion once started;
            // the callbacks above guard with isAdded() for any UI access.
        }.execute();
    }

    private void ensureGbxConnection(PendingUsbAction actionOnPermission, Runnable onSuccess, Runnable onFailure) {
        if (firmwareUpdateInProgress) {
            Log.w("UsbSerial", "Firmware update in progress; ignoring " + actionOnPermission);
            ui(onFailure);
            return;
        }
        if (connectionAttemptInProgress) {
            Log.w("UsbSerial", "A reader connection attempt is already running; ignoring " + actionOnPermission);
            ui(onFailure);
            return;
        }
        connectionAttemptInProgress = true;
        pendingUsbAction = actionOnPermission;
        // Resolve localized strings and a detached-safe context on the main
        // thread: the blocking probe below runs in the background and must not
        // touch the fragment resources.
        final ConnectionMessages messages = new ConnectionMessages();
        messages.probingFormat = getString(R.string.usb_probing_port);
        messages.rescueHint = getString(R.string.firmware_update_rescue_hint);
        messages.joeyJrHint = getString(R.string.joeyjr_lk_firmware_hint);
        messages.firmwareIdentificationFailed = getString(R.string.gbx_firmware_identification_failed);
        messages.connectionErrorFormat = getString(R.string.live_camera_connection_error);
        messages.appContext = requireContext().getApplicationContext();
        ui(() -> {
            tv.setText("");
            btnLiveCameraCopyDiagnostics.setVisibility(View.GONE);
        });
        new AppTask<Void, Void, Boolean>() {
            @Override
            protected Boolean doInBackground(Void... params) {
                return ensureGbxConnectionBlocking(actionOnPermission, messages);
            }

            @Override
            protected void onPostExecute(Boolean connected) {
                connectionAttemptInProgress = false;
                if (!isAdded()) return;
                if (Boolean.TRUE.equals(connected)) {
                    updateFirmwareUpdateButtonVisibility();
                    onSuccess.run();
                } else {
                    updateFirmwareUpdateButtonVisibility();
                    onFailure.run();
                }
            }

            @Override
            protected void onError(Throwable throwable) {
                connectionAttemptInProgress = false;
                DiagnosticSession.recordException("GBxCart connection", throwable);
                DiagnosticSession.setSerialStatus("connection failed");
                updateFirmwareUpdateButtonVisibility();
                if (isAdded()) onFailure.run();
            }
        }.bindToLifecycle(UsbSerialFragment.this).execute();
    }

    private static final class ConnectionMessages {
        String probingFormat;
        String rescueHint;
        String joeyJrHint;
        String firmwareIdentificationFailed;
        String connectionErrorFormat;
        Context appContext;
    }

    private boolean ensureGbxConnectionBlocking(PendingUsbAction actionOnPermission, ConnectionMessages messages) {
        try {
            connect();
            UsbDevice device = pendingPermissionDevice;
            if (device == null) {
                throw new IllegalStateException("USB device disappeared before serial-port probing");
            }
            if (usbIoManager != null) {
                usbIoManager.stop();
                usbIoManager = null;
            }
            List<UsbSerialPort> portsToProbe = gbxCandidatePorts.isEmpty()
                    ? Collections.singletonList(port) : gbxCandidatePorts;
            recordUsbSerialPortMappings(device, portsToProbe);
            boolean firmwareIdentified = false;
            for (int index = 0; index < portsToProbe.size(); index++) {
                if (firmwareUpdateInProgress) {
                    throw new IllegalStateException("Firmware update in progress; reader connection postponed");
                }
                UsbSerialPort candidate = portsToProbe.get(index);
                try {
                    if (index > 0) {
                        reopenUsbConnectionForProbe(device, index);
                    }
                    if (port != candidate) {
                        GBxCartCommands.forgetDeviceSession(UsbSerialLink.wrap(port));
                        if (port != null && port.isOpen()) port.close();
                        candidate.open(connection);
                        port = candidate;
                    }
                    port.setParameters(BAUDRATE, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
                    port.setDTR(true);
                    port.setRTS(true);
                    String probeMessage = String.format(messages.probingFormat, index + 1, portsToProbe.size());
                    DiagnosticSession.recordLog("USB", probeMessage);
                    ui(() -> tv.append("\n" + probeMessage));
                    if (GBxCartCommands.readFirmwareInfo(UsbSerialLink.wrap(port))) {
                        firmwareIdentified = true;
                        DiagnosticSession.recordLog("USB", "GBxCart firmware identified on serial port "
                                + (index + 1) + "/" + portsToProbe.size());
                        break;
                    }
                } catch (SecurityException e) {
                    throw e;
                } catch (Exception e) {
                    DiagnosticSession.recordException("GBxCart serial port " + (index + 1), e);
                    final int failedIndex = index + 1;
                    final String failureMessage = e.getMessage();
                    ui(() -> tv.append("\nSerial port " + failedIndex + " probe failed: " + failureMessage));
                }
                if (port != null && port.isOpen()) {
                    try {
                        GBxCartCommands.forgetDeviceSession(UsbSerialLink.wrap(port));
                        port.close();
                    } catch (Exception ignored) {
                    }
                }
            }
            if (!firmwareIdentified) {
                DiagnosticSession.recordLog("USB", "Firmware probe exhausted "
                        + portsToProbe.size() + " CDC serial port(s)");
                if (connection != null) {
                    connection.close();
                    connection = null;
                }
                // a GBFlash stuck in bootloader mode never answers the app-mode query:
                // point the user at the rescue button instead of a bare error
                if (isFirmwareUpdateAvailable()) {
                    ui(() -> tv.append("\n" + messages.rescueHint));
                } else if (probedJoeyJrWithoutLkFirmware(portsToProbe)) {
                    // a Joey Jr on stock firmware answers neither QUERY_FW_INFO nor the
                    // LK handshake: tell the user what firmware it needs
                    ui(() -> tv.append("\n" + messages.joeyJrHint));
                }
                throw new IOException(messages.firmwareIdentificationFailed);
            }
            if (actionOnPermission == PendingUsbAction.GBX_LIVE_CAMERA) {
                String compatibilityIssue = GBxCartCommands.liveCameraCompatibilityIssue(UsbSerialLink.wrap(port));
                if (compatibilityIssue != null) {
                    DiagnosticSession.setCameraStage("live_camera_compatibility_check");
                    DiagnosticSession.recordLog("Camera", "Live camera blocked: " + compatibilityIssue);
                    throw new CameraCompatibility.CompatibilityException(
                            localizedCameraCompatibilityMessage(compatibilityIssue));
                }
            }
            DiagnosticSession.setSerialStatus("connected; firmware identified");
            DiagnosticSession.recordLog("USB", "GBxCart firmware identified: "
                    + GBxCartCommands.deviceName(UsbSerialLink.wrap(port)));
            String identifiedProtocolId = GBxCartCommands.deviceProtocolId(UsbSerialLink.wrap(port));
            if (identifiedProtocolId != null) {
                messages.appContext.getSharedPreferences(PREFS_USB_READER, Context.MODE_PRIVATE)
                        .edit().putString(PREF_LAST_READER_PROTOCOL, identifiedProtocolId).apply();
            }
            pendingUsbAction = PendingUsbAction.NONE;
            return true;
        } catch (SecurityException e) {
            handleUsbSecurityException(e);
            return false;
        } catch (CameraCompatibility.CompatibilityException e) {
            // hard incompatibility (old firmware, missing CLK pin): the message is
            // already localized and actionable, retrying cannot fix it
            DiagnosticSession.recordException("GBxCart connection", e);
            DiagnosticSession.setSerialStatus("connected; live camera not compatible");
            pendingUsbAction = PendingUsbAction.NONE;
            cameraCompatibilityMessage = e.getMessage();
            ui(() -> tv.append("\n" + e.getMessage()));
            return false;
        } catch (IllegalStateException e) {
            DiagnosticSession.recordException("GBxCart connection", e);
            DiagnosticSession.setSerialStatus("connection failed");
            if (containsSecurityException(e)) {
                handleUsbSecurityException(e);
                return false;
            }
            ui(() -> tv.append("\n" + e.getMessage()));
            if (actionOnPermission == PendingUsbAction.GBX_LIVE_CAMERA && !usbPermissionRequestInFlight) {
                pendingUsbAction = PendingUsbAction.NONE;
                String message = e.getMessage();
                ui(() -> toast(messages.appContext, String.format(messages.connectionErrorFormat, message)));
            }
            return false;
        } catch (Exception e) {
            DiagnosticSession.recordException("GBxCart connection", e);
            DiagnosticSession.setSerialStatus("connection failed");
            pendingUsbAction = PendingUsbAction.NONE;
            ui(() -> {
                tv.append("\nError in CONNECT\n" + e);
                // No reader attached is not an error worth a toast: it
                // shows on every auto-connect attempt and the diagnostics
                // text plus the connection chip already cover it.
                if (!(e instanceof NoReaderException)) {
                    Toast.makeText(getContext(), getString(R.string.toast_connect_error, e.toString()), Toast.LENGTH_SHORT).show();
                }
            });
            return false;
        }
    }

    private void reopenUsbConnectionForProbe(UsbDevice device, int portIndex) throws IOException {
        GBxCartCommands.forgetDeviceSession(UsbSerialLink.wrap(port));
        if (port != null && port.isOpen()) {
            port.close();
        }
        if (connection != null) {
            connection.close();
            connection = null;
        }
        connection = manager.openDevice(device);
        if (connection == null) {
            throw new IOException("Could not reopen USB device before probing CDC port " + (portIndex + 1));
        }
        DiagnosticSession.recordLog("USB", "Opened a fresh USB device connection for CDC port "
                + (portIndex + 1));
    }

    private void recordUsbSerialPortMappings(UsbDevice device, List<UsbSerialPort> ports) {
        List<Integer> controlInterfaces = new ArrayList<>();
        List<Integer> dataInterfaces = new ArrayList<>();
        for (int index = 0; index < device.getInterfaceCount(); index++) {
            UsbInterface usbInterface = device.getInterface(index);
            int interfaceClass = usbInterface.getInterfaceClass();
            int subclass = usbInterface.getInterfaceSubclass();
            if (interfaceClass == UsbConstants.USB_CLASS_COMM && subclass == 2) {
                controlInterfaces.add(usbInterface.getId());
            } else if (interfaceClass == UsbConstants.USB_CLASS_CDC_DATA) {
                dataInterfaces.add(usbInterface.getId());
            }

            StringBuilder details = new StringBuilder("Interface ").append(usbInterface.getId())
                    .append(": class=").append(interfaceClass)
                    .append(", subclass=").append(subclass)
                    .append(", endpoints=");
            for (int endpointIndex = 0; endpointIndex < usbInterface.getEndpointCount(); endpointIndex++) {
                UsbEndpoint endpoint = usbInterface.getEndpoint(endpointIndex);
                if (endpointIndex > 0) details.append('|');
                details.append("0x").append(Integer.toHexString(endpoint.getAddress()))
                        .append("/type=").append(endpoint.getType())
                        .append("/maxPacket=").append(endpoint.getMaxPacketSize());
            }
            DiagnosticSession.recordLog("USB", details.toString());
        }

        for (int index = 0; index < ports.size(); index++) {
            String controlId = index < controlInterfaces.size()
                    ? Integer.toString(controlInterfaces.get(index)) : "unknown";
            String dataId = index < dataInterfaces.size()
                    ? Integer.toString(dataInterfaces.get(index)) : "unknown";
            DiagnosticSession.recordLog("USB", "CDC port " + (index + 1)
                    + " ordinal interface candidate: control=" + controlId + ", data=" + dataId);
        }
    }

    private boolean ensurePicNRecConnection(PendingUsbAction actionOnPermission) {
        pendingUsbAction = actionOnPermission;
        try {
            connectFromUiThread();
            if (port == null) {
                throw new IllegalStateException("No USB serial device found");
            }
            if (usbIoManager != null) {
                usbIoManager.stop();
            }
            UsbSerialLink.wrap(port).setParameters(PicNRecCommands.DEFAULT_BAUD_RATE, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            UsbSerialLink.wrap(port).setDTR(true);
            port.setRTS(true);
            PicNRecCommands.flushInput(UsbSerialLink.wrap(port));
            tv.append(getString(R.string.tv_connected));
            pendingUsbAction = PendingUsbAction.NONE;
            return true;
        } catch (SecurityException e) {
            handleUsbSecurityException(e);
            return false;
        } catch (IllegalStateException e) {
            if (containsSecurityException(e)) {
                handleUsbSecurityException(e);
                return false;
            }
            tv.setText(e.getMessage());
            return false;
        } catch (Exception e) {
            pendingUsbAction = PendingUsbAction.NONE;
            tv.setText(getString(R.string.picnrec_error) + e);
            Toast.makeText(getContext(), getString(R.string.picnrec_error) + e, Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private boolean ensurePicoGbSerialConnection(PendingUsbAction actionOnPermission) {
        pendingUsbAction = actionOnPermission;
        try {
            connectFromUiThread();
            if (port == null) {
                throw new IllegalStateException("No USB serial device found");
            }
            if (usbIoManager != null) {
                usbIoManager.stop();
            }
            try {
                UsbSerialLink.wrap(port).setParameters(PicoGbSerialCommands.DEFAULT_BAUD_RATE, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            } catch (Exception e) {
                tv.append("\n" + getString(R.string.pico_gb_serial_control_warning) + e.toString());
            }
            try {
                port.setDTR(true);
            } catch (Exception e) {
                tv.append("\n" + getString(R.string.pico_gb_serial_control_warning) + e.toString());
            }
            try {
                port.setRTS(true);
            } catch (Exception e) {
                tv.append("\n" + getString(R.string.pico_gb_serial_control_warning) + e.toString());
            }
            tv.append(getString(R.string.tv_connected));
            pendingUsbAction = PendingUsbAction.NONE;
            return true;
        } catch (SecurityException e) {
            handleUsbSecurityException(e);
            return false;
        } catch (IllegalStateException e) {
            if (containsSecurityException(e)) {
                handleUsbSecurityException(e);
                return false;
            }
            tv.setText(e.getMessage());
            return false;
        } catch (Exception e) {
            pendingUsbAction = PendingUsbAction.NONE;
            tv.setText(getString(R.string.pico_gb_serial_error) + e);
            Toast.makeText(getContext(), getString(R.string.pico_gb_serial_error) + e, Toast.LENGTH_LONG).show();
            return false;
        }
    }

    public void arduinoPrinterMode() {
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("mode", "arduino");
        } catch (JSONException ignored) {
        }
        Telemetry.record("reader_mode_selected", telemetryPayload);
        try {
            gbxMode = false;
            stopGbxCartLiveCamera(false);
            hidePicNRecControls();
            hidePicoGbSerialControls();
            hideGbxCartLiveCameraControls();
            tvMode.setVisibility(View.VISIBLE);
            tvMode.setText(getString(R.string.arduino_mode));
            rbGroup.setVisibility(View.GONE);
            btnSave.setVisibility(View.VISIBLE);
            btnDelete.setVisibility(View.VISIBLE);
            btnDecode.setVisibility(View.VISIBLE);
            btnPrintBanner.setVisibility(View.GONE);
            ape = true;
            connectFromUiThread();
            port.setDTR(true);
            port.setRTS(true);
            port.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            usbIoManager.start();
            tv.append(getString(R.string.tv_connected));
        } catch (Exception e) {
            Toast toast = Toast.makeText(getContext(), getString(R.string.error_arduino) + e.toString(), Toast.LENGTH_LONG);
            toast.show();
        }
    }

    private void printOverArduinoMode() {
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("mode", "printer");
        } catch (JSONException ignored) {
        }
        Telemetry.record("reader_mode_selected", telemetryPayload);
        try {
            StaticValues.printingEnabled = true;
            gbxMode = false;
            ape = false;
            stopGbxCartLiveCamera(false);
            hidePicNRecControls();
            hidePicoGbSerialControls();
            hideGbxCartLiveCameraControls();
            tvMode.setVisibility(View.VISIBLE);
            tvMode.setText(getString(R.string.print_mode));
            rbGroup.setVisibility(View.GONE);
            btnPrintBanner.setVisibility(View.VISIBLE);
            if (btnFirmwareUpdate != null) btnFirmwareUpdate.setVisibility(View.GONE);
            connectFromUiThread();
            port.setDTR(true);
            port.setRTS(true);
            port.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            usbIoManager.start();
            tv.append(getString(R.string.tv_connected));
        } catch (Exception e) {
            Toast toast = Toast.makeText(getContext(), getString(R.string.error_arduino) + e.toString(), Toast.LENGTH_LONG);
            toast.show();
        }
    }

    private void gbxMode() {
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("mode", "gbxcart");
        } catch (JSONException ignored) {
        }
        Telemetry.record("reader_mode_selected", telemetryPayload);
        prepareGbxCameraMode();
        ensureGbxConnection(PendingUsbAction.GBX_MODE, this::completeReadRomName, () -> {});
    }

    private void prepareGbxCameraMode() {
        gbxMode = true;
        ape = false;
        hidePicNRecControls();
        hidePicoGbSerialControls();
        hideGbxCartLiveCameraControls();
        tvMode.setText(getString(R.string.gbxcart_mode));
        tvMode.setVisibility(View.VISIBLE);
        rbGroup.setVisibility(View.GONE);
        btnReadRam.setVisibility(View.VISIBLE);
        spSaveType.setVisibility(View.VISIBLE);
        btnReadRomName.setVisibility(View.VISIBLE);
        btnGbxCartLiveCamera.setVisibility(View.VISIBLE);
        btnLiveCameraSimulate.setVisibility(View.VISIBLE);
        if (btnFirmwareUpdate != null) btnFirmwareUpdate.setVisibility(View.GONE);
    }

    private void picNRecMode() {
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("mode", "picnrec");
        } catch (JSONException ignored) {
        }
        Telemetry.record("reader_mode_selected", telemetryPayload);
        gbxMode = false;
        ape = false;
        stopPicoGbSerialReceiving();
        stopGbxCartLiveCamera(false);
        hidePicoGbSerialControls();
        hideGbxCartLiveCameraControls();
        tvMode.setText(getString(R.string.picnrec_mode));
        tvMode.setVisibility(View.VISIBLE);
        rbGroup.setVisibility(View.GONE);
        btnReadPicNRec.setVisibility(View.VISIBLE);
        layoutPicNRecControls.setVisibility(View.VISIBLE);
        btnReadRam.setVisibility(View.GONE);
        btnReadRomName.setVisibility(View.GONE);
        if (btnFirmwareUpdate != null) btnFirmwareUpdate.setVisibility(View.GONE);
        btnFullRom.setVisibility(View.GONE);
        btnGbxCartLiveCamera.setVisibility(View.GONE);
        btnLiveCameraSimulate.setVisibility(View.GONE);
        spSaveType.setVisibility(View.GONE);
        btnAddImages.setVisibility(View.GONE);
        btnDelSav.setText(getString(R.string.picnrec_clear_button));
        btnDelSav.setVisibility(View.VISIBLE);
        layoutCb.setVisibility(View.GONE);
        if (!ensurePicNRecConnection(PendingUsbAction.PICNREC_MODE)) {
            return;
        }
        detectPicNRecDevice();
    }

    private void picoGbSerialMode() {
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("mode", "pico_gb_serial");
        } catch (JSONException ignored) {
        }
        Telemetry.record("reader_mode_selected", telemetryPayload);
        gbxMode = false;
        ape = false;
        stopGbxCartLiveCamera(false);
        hidePicNRecControls();
        hideGbxCartLiveCameraControls();
        tvMode.setText(getString(R.string.pico_gb_serial_mode));
        tvMode.setVisibility(View.VISIBLE);
        rbGroup.setVisibility(View.GONE);
        layoutPicoGbSerialControls.setVisibility(View.VISIBLE);
        btnReadRam.setVisibility(View.GONE);
        btnReadRomName.setVisibility(View.GONE);
        if (btnFirmwareUpdate != null) btnFirmwareUpdate.setVisibility(View.GONE);
        btnFullRom.setVisibility(View.GONE);
        btnGbxCartLiveCamera.setVisibility(View.GONE);
        btnLiveCameraSimulate.setVisibility(View.GONE);
        btnReadPicNRec.setVisibility(View.GONE);
        spSaveType.setVisibility(View.GONE);
        btnAddImages.setVisibility(View.GONE);
        btnDelSav.setVisibility(View.GONE);
        layoutCb.setVisibility(View.GONE);
        finalListImages.clear();
        finalListBitmaps.clear();
        picoGbSerialSelectedImages.clear();
        refreshPicoGbSerialBuffer();
        if (!ensurePicoGbSerialConnection(PendingUsbAction.PICO_GB_SERIAL_MODE)) {
            return;
        }
        startPicoGbSerialReceiving();
    }

    private void connectPicNRecSerial() {
        if (!ensurePicNRecConnection(PendingUsbAction.PICNREC_MODE)) {
            throw new IllegalStateException("USB permission requested. Try again after accepting it.");
        }
    }

    private void hidePicNRecControls() {
        if (layoutPicNRecControls != null) {
            layoutPicNRecControls.setVisibility(View.GONE);
        }
        if (btnReadPicNRec != null) {
            btnReadPicNRec.setVisibility(View.GONE);
        }
    }

    private void hidePicoGbSerialControls() {
        if (layoutPicoGbSerialControls != null) {
            layoutPicoGbSerialControls.setVisibility(View.GONE);
        }
    }

    private void hideGbxCartLiveCameraControls() {
        if (layoutGbxCartLiveCameraControls != null) {
            layoutGbxCartLiveCameraControls.setVisibility(View.GONE);
        }
    }

    private void setNavigationBarForLiveCamera(boolean active) {
        if (!(getActivity() instanceof androidx.appcompat.app.AppCompatActivity)) return;
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) requireActivity()).setLiveCameraWindowBackground(active);
        }
        android.view.Window window = requireActivity().getWindow();
        View decorView = window.getDecorView();
        int lightNavigationFlag = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;

        if (active) {
            if (!hasSavedNavigationBarAppearance) {
                originalNavigationBarColor = window.getNavigationBarColor();
                originalLightNavigationBar = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        && (decorView.getSystemUiVisibility() & lightNavigationFlag) != 0;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    originalNavigationBarContrastEnforced = window.isNavigationBarContrastEnforced();
                }
                hasSavedNavigationBarAppearance = true;
            }
            window.setNavigationBarColor(Color.BLACK);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.setNavigationBarContrastEnforced(false);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                decorView.setSystemUiVisibility(decorView.getSystemUiVisibility() & ~lightNavigationFlag);
            }
        } else if (hasSavedNavigationBarAppearance) {
            window.setNavigationBarColor(originalNavigationBarColor);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.setNavigationBarContrastEnforced(originalNavigationBarContrastEnforced);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                int flags = decorView.getSystemUiVisibility();
                decorView.setSystemUiVisibility(originalLightNavigationBar
                        ? flags | lightNavigationFlag : flags & ~lightNavigationFlag);
            }
            hasSavedNavigationBarAppearance = false;
        }
    }

    /**
     * The simulated camera is a phone camera: its frames follow the screen
     * through the standard camera math - the sensor mounting minus the
     * display rotation - and nothing else rotates the picture. The real
     * reader always shows its frames exactly as the cartridge delivers
     * them.
     */
    private void applySimulatedDisplayRotation() {
        if (simulatedPhoneCamera == null) return;
        android.view.Display display = getView() != null ? getView().getDisplay() : null;
        simulatedPhoneCamera.setDisplayRotation(display != null ? display.getRotation() : 0);
    }


    private void setGbxCartLiveCameraLayout(boolean active) {
        View view = getView();
        if (view == null) return;
        setGbxCartLiveCameraLayout(active, view);
    }

    private void setGbxCartLiveCameraLayout(boolean active, View view) {
        setNavigationBarForLiveCamera(active);
        if (active) {
            if (!hasSavedCameraRootBackground) {
                originalCameraRootBackground = view.getBackground();
                hasSavedCameraRootBackground = true;
            }
            view.setBackgroundColor(Color.BLACK);
        } else if (hasSavedCameraRootBackground) {
            view.setBackground(originalCameraRootBackground);
            originalCameraRootBackground = null;
            hasSavedCameraRootBackground = false;
        }
        if (getActivity() instanceof androidx.appcompat.app.AppCompatActivity) {
            androidx.appcompat.app.ActionBar bar = ((androidx.appcompat.app.AppCompatActivity) getActivity()).getSupportActionBar();
            if (bar != null) {
                if (active) bar.hide(); else bar.show();
            }
        }
        view.findViewById(R.id.layoutUsbActions).setVisibility(active ? View.GONE : View.VISIBLE);
        tv.setVisibility(active ? View.GONE : View.VISIBLE);
        gridView.setVisibility(active ? View.GONE : View.VISIBLE);
        layoutGbxCartLiveCameraControls.setVisibility(active ? View.VISIBLE : View.GONE);
        if (liveMeteringCircle != null) {
            liveMeteringCircle.setVisibility(active ? View.VISIBLE : View.GONE);
            if (active) {
                // The pinch zoom only applies to the phone camera; on a real
                // Game Boy Camera the gesture is capped to a no-op.
                boolean zoomable = simulatedPhoneCamera != null && simulatedPhoneCamera.zoomAvailable();
                liveMeteringCircle.setMaxZoom(zoomable ? simulatedPhoneCamera.maxZoomRatio() : 1f);
            } else {
                liveMeteringCircle.reset();
                liveMeteringCircle.resetZoom();
            }
        }
        updatePanoramaControls();
        if (!active) {
            btnLiveCameraCopyDiagnostics.setVisibility(View.GONE);
            view.findViewById(R.id.layoutGbxCartLiveSettings).setVisibility(View.GONE);
            applySettingsColumnVisibility(view);
            view.findViewById(R.id.btnGbxCartLiveSettings)
                    .setContentDescription(getString(R.string.live_camera_show_settings));
        }
    }

    private void togglePanoramaSession() {
        if (panoramaController == null || gbxCartLiveCameraTask == null || panoramaStartPending) return;
        boolean active = panoramaSession != null
                && !PanoramaSession.STATE_COMPLETED.equals(panoramaSession.getState())
                && !PanoramaSession.STATE_FAILED.equals(panoramaSession.getState())
                && !PanoramaSession.STATE_CANCELLED.equals(panoramaSession.getState());
        if (active) {
            if (panoramaController.hasPendingCapture() || panoramaPhotoSaving) return;
            panoramaCalibrationRequestedFromToggle = false;
            panoramaCalibrationUnlockAtMs = 0L;
            panoramaController.cancel();
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("frame_count", panoramaSavedFrameCount);
            } catch (JSONException ignored) {
            }
            Telemetry.record("panorama_session_cancelled", telemetryPayload);
            toast(panoramaAppContext, getString(R.string.panorama_cancelled));
            updatePanoramaControls();
            return;
        }

        panoramaStartPending = true;
        panoramaCalibrationRequestedFromToggle = true;
        panoramaCalibrationUnlockAtMs = 0L;
        updatePanoramaControls();
        panoramaController.createSession();
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("source", simulatedPhoneCamera != null
                    ? "phone_camera" : "reader");
        } catch (JSONException ignored) {
        }
        Telemetry.record("panorama_session_started", telemetryPayload);
    }

    private void startPanoramaCalibrationCountdown() {
        panoramaCalibrationUnlockAtMs = android.os.SystemClock.elapsedRealtime()
                + PANORAMA_CALIBRATION_DURATION_MS;
        View view = getView();
        if (view != null) {
            view.postDelayed(() -> {
                if (getView() != null) updatePanoramaControls();
            }, PANORAMA_CALIBRATION_DURATION_MS);
        }
        updatePanoramaControls();
    }

    /**
     * Self-timer flow: a supported duration selected in the quick row arms the
     * pure {@link SelfTimerState} machine and defers the capture behind a 1 s
     * countdown driven by {@code mainHandler.postDelayed}. Elapsed time is
     * measured with elapsedRealtime() from the arm() call, never from the tick
     * cadence, so a delayed tick cannot shorten the countdown. When the machine
     * reaches EXPIRED, {@link #fireSelfTimerCapture()} runs the existing
     * capture path unchanged; the state is then left EXPIRED (re-armable by
     * design), so the next shutter tap starts a fresh countdown directly.
     * Stops, mode changes and view teardown cancel through
     * {@link #cancelSelfTimer()}.
     *
     * @return true when a countdown was armed and the capture must wait.
     */
    private boolean startSelfTimerCountdownIfNeeded() {
        int duration = livePreferences.loadSelfTimerSeconds();
        if (duration == SelfTimerState.OFF) return false;
        if (selfTimer.getState() == SelfTimerState.State.RUNNING) return false;
        selfTimer.arm(duration);
        selfTimerArmedAtMs = android.os.SystemClock.elapsedRealtime();
        if (liveSelfTimerCountdown != null) {
            liveSelfTimerCountdown.setText(String.valueOf(duration));
            liveSelfTimerCountdown.setVisibility(View.VISIBLE);
        }
        updateCaptureButton();
        mainHandler.postDelayed(selfTimerTick, 1000L);
        return true;
    }

    /** Countdown expiry: telemetry, then the existing capture path as-is. */
    private void fireSelfTimerCapture() {
        int duration = selfTimer.getDurationSeconds();
        if (liveSelfTimerCountdown != null) {
            liveSelfTimerCountdown.setVisibility(View.GONE);
        }
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("duration_seconds", duration);
        } catch (JSONException ignored) {
        }
        Telemetry.record("self_timer_used", telemetryPayload);
        // EXPIRED is re-armable by design: this flag lets this one capture
        // pass the arm step of captureGbxCartLiveCameraPhoto() untouched.
        selfTimerFiring = true;
        try {
            captureGbxCartLiveCameraPhoto();
        } finally {
            selfTimerFiring = false;
            updateCaptureButton();
        }
    }

    /** Cancels any pending self-timer countdown; no-op when already idle. */
    private void cancelSelfTimer() {
        mainHandler.removeCallbacks(selfTimerTick);
        selfTimer.cancel();
        if (liveSelfTimerCountdown != null) {
            liveSelfTimerCountdown.setVisibility(View.GONE);
        }
        updateCaptureButton();
    }

    /** Quick-row button: OFF -> 3 s -> 10 s -> OFF, persisted immediately. */
    private void cycleSelfTimerDuration() {
        // Changing the duration cancels a pending countdown: the next shutter
        // tap re-arms with the new duration.
        cancelSelfTimer();
        int current = livePreferences.loadSelfTimerSeconds();
        int next;
        if (current == SelfTimerState.OFF) {
            next = SelfTimerState.DURATIONS[0];
        } else if (current == SelfTimerState.DURATIONS[0]) {
            next = SelfTimerState.DURATIONS[1];
        } else {
            next = SelfTimerState.OFF;
        }
        livePreferences.saveSelfTimerSeconds(next);
        updateSelfTimerButton();
        // The icon shows the state at a glance; the toast confirms the exact
        // duration the next shutter tap will use.
        toast(requireContext(), next == SelfTimerState.OFF
                ? getString(R.string.live_camera_self_timer_off)
                : getString(R.string.live_camera_self_timer_set, next));
    }

    /**
     * Reflects the persisted duration on the quick-row clock button: crossed
     * clock when off, clock with the duration on its face in amber when armed
     * (same amber as the active capture-mode chip).
     */
    private void updateSelfTimerButton() {
        if (btnLiveCameraSelfTimer == null) return;
        int duration = livePreferences.loadSelfTimerSeconds();
        btnLiveCameraSelfTimer.setImageResource(duration == SelfTimerState.OFF
                ? R.drawable.ic_live_self_timer_off
                : duration == SelfTimerState.DURATIONS[0]
                ? R.drawable.ic_live_self_timer_3s
                : R.drawable.ic_live_self_timer_10s);
        btnLiveCameraSelfTimer.setColorFilter(duration == SelfTimerState.OFF
                ? Color.WHITE : 0xFFFFD60A);
        btnLiveCameraSelfTimer.setContentDescription(duration == SelfTimerState.OFF
                ? getString(R.string.live_camera_self_timer_off)
                : getString(R.string.live_camera_self_timer_set, duration));
        btnLiveCameraSelfTimer.setAlpha(duration == SelfTimerState.OFF ? 0.6f : 1f);
    }

    private void captureGbxCartLiveCameraPhoto() {
        // Self-timer: with a duration selected, the first tap arms a countdown
        // instead of capturing; the expiry re-enters here with selfTimerFiring
        // set, so the existing capture path below runs unchanged.
        if (!selfTimerFiring && startSelfTimerCountdownIfNeeded()) {
            return;
        }
        if (panoramaSession == null || PanoramaSession.STATE_COMPLETED.equals(panoramaSession.getState())
                || PanoramaSession.STATE_FAILED.equals(panoramaSession.getState())
                || PanoramaSession.STATE_CANCELLED.equals(panoramaSession.getState())) {
            photoCaptureFeedback();
            saveLastGbxCartLiveCameraFrame();
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("source", simulatedPhoneCamera != null
                        ? "phone_camera" : "reader");
                telemetryPayload.put("mode", liveCaptureMode == LIVE_CAPTURE_MODE_VIDEO ? "video"
                        : liveCaptureMode == LIVE_CAPTURE_MODE_PANORAMA ? "panorama" : "photo");
                // Active photo profile when one is selected (the photo also
                // carries it in its Exif metadata): ties the frame analysis
                // below to the settings that produced it.
                String profileName = selectedProfileName();
                if (profileName != null) {
                    telemetryPayload.put("profile", profileName.length() > 60
                            ? profileName.substring(0, 60) : profileName);
                }
                GBxCartCommands.LiveCameraSettings currentSettings = gbxCartLiveCameraSettings;
                telemetryPayload.put("exposure_us", currentSettings.exposureMicroseconds);
                if (simulatedPhoneCamera != null) {
                    // Applied phone-side exposure; 0 = auto-exposure fallback.
                    // Paired with exposure_us it shows how the sensor sensitivity
                    // ratio lands on each device model.
                    telemetryPayload.put("phone_exposure_us",
                            simulatedPhoneCamera.appliedExposureUs());
                    // Which lens took the shot: the assumed ratio differs
                    // (8.0 back vs 4.0 front), so the server must not mix
                    // selfie shots into a back-camera ratio estimate.
                    telemetryPayload.put("lens",
                            simulatedPhoneCamera.isFrontFacing() ? "front" : "back");
                    // Torch state at capture time: torch-lit shots are much
                    // brighter, which matters when reading the brightness stats.
                    telemetryPayload.put("torch", simulatedPhoneCamera.isTorchActive());
                    // Zoom actually applied by the sensor: zoomed shots frame a
                    // tighter scene, so their brightness stats must not mix with
                    // native ones.
                    telemetryPayload.put("zoom_ratio", simulatedPhoneCamera.getZoomRatio());
                    // Whether the spot-metering circle was moved: windowed auto
                    // exposure behaves differently from whole-frame, keep the
                    // populations separable server-side.
                    telemetryPayload.put("spot_metering",
                            liveMeteringCircle != null && liveMeteringCircle.getMeteringWindow() != null);
                }
                telemetryPayload.put("gain_index", currentSettings.gainIndex);
                telemetryPayload.put("voltage_mv", currentSettings.voltageOutMillivolts);
                telemetryPayload.put("contrast_level", currentSettings.contrastLevel);
                telemetryPayload.put("edge_op", currentSettings.edgeOperation);
                telemetryPayload.put("dither_pattern", currentSettings.ditherPattern);
                telemetryPayload.put("dither_high", currentSettings.ditherHighLight);
                telemetryPayload.put("auto", gbxCartLiveCameraAuto);
                String paletteId = livePalette != null ? livePalette.id : null;
                telemetryPayload.put("palette", paletteId == null ? null
                        : paletteId.length() > 60 ? paletteId.substring(0, 60) : paletteId);
                telemetryPayload.put("effect_mode", liveEffect.mode.name().toLowerCase(Locale.ROOT));
                telemetryPayload.put("effect_strength", liveEffect.strength);
                // Same polarity as the panorama path: since the v1.8.1 fix every
                // live source emits tone 0 = bright, so brightHigh is false for
                // readers and the phone simulator alike (telemetry only; the
                // rendering never goes through FrameAnalysis).
                JSONObject imageAnalysis = FrameAnalysis.analyze(lastGbxCartLiveCameraFrame, false);
                if (imageAnalysis != null) telemetryPayload.put("image", imageAnalysis);
                else telemetryPayload.put("image_reason", lastGbxCartLiveCameraFrame == null
                        ? "no_frame" : "bad_frame_size");
            } catch (JSONException ignored) {
            }
            Telemetry.record("photo_captured", telemetryPayload);
            return;
        }
        if (!PanoramaSession.STATE_READY.equals(panoramaSession.getState())) {
            toast(panoramaAppContext, getString(R.string.panorama_calibration_countdown));
            return;
        }
        if (panoramaCalibrationUnlockAtMs > android.os.SystemClock.elapsedRealtime()) {
            toast(panoramaAppContext, getString(R.string.panorama_calibration_countdown));
            return;
        }
        if (panoramaController != null) {
            panoramaController.requestCapture(gbxCartLiveCameraTask);
            updatePanoramaControls();
        }
    }

    /**
     * Telemetry: reports a live camera session that ended in failure, with
     * the reader identification and the capture stage it died at — the
     * field data that feeds DEVICE_COMPATIBILITY.md. No-op unless the user
     * opted in.
     */
    private void recordTelemetryCameraFailure() {
        JSONObject payload = new JSONObject();
        try {
            if (cameraFailure != null) {
                String error = cameraFailure;
                payload.put("error", error.length() > 300 ? error.substring(0, 300) : error);
            }
            DiagnosticSession.Snapshot snapshot = DiagnosticSession.snapshot();
            if (snapshot.cameraStage != null) {
                payload.put("stage", snapshot.cameraStage);
            }
            if (snapshot.readerFirmware != null) {
                payload.put("device_name", snapshot.readerFirmware.deviceName);
                payload.put("firmware_version", snapshot.readerFirmware.version);
                payload.put("camera_profile", snapshot.readerFirmware.cameraProfile);
                if (snapshot.readerFirmware.signature != null) {
                    payload.put("signature", snapshot.readerFirmware.signature);
                }
                payload.put("pcb_version", snapshot.readerFirmware.pcbVersion);
            }
        } catch (JSONException ignored) {
        }
        Telemetry.record("live_camera_failed", payload);
    }

    /** Photo capture feedback: a short haptic click on the shutter, then the
     * white flash over the preview. */
    private void photoCaptureFeedback() {
        if (btnSaveGbxCartLiveCameraFrame != null) {
            btnSaveGbxCartLiveCameraFrame.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
        if (getView() == null) return;
        View flash = getView().findViewById(R.id.liveCaptureFlash);
        if (flash == null) return;
        flash.setVisibility(View.VISIBLE);
        flash.setAlpha(0.7f);
        flash.animate()
                .alpha(0f)
                .setDuration(220L)
                .withEndAction(() -> flash.setVisibility(View.INVISIBLE))
                .start();
    }

    private void showLivePalettePicker() {
        PaletteCarouselView carousel = requireView().findViewById(R.id.liveCameraPaletteCarousel);
        if (carousel.getVisibility() == View.VISIBLE) {
            carousel.setVisibility(View.GONE);
            return;
        }
        Utils.sortPalettes();
        ArrayList<GbcPalette> palettes = new ArrayList<>(Utils.sortedPalettes);
        if (palettes.isEmpty()) {
            toast(requireContext(), getString(R.string.live_camera_no_palettes));
            return;
        }
        String currentPaletteId = livePreferences.values().getString("palette", "bw");
        int selectedIndex = 0;
        for (int index = 0; index < palettes.size(); index++) {
            if (palettes.get(index).getPaletteId().equals(currentPaletteId)) {
                selectedIndex = index;
                break;
            }
        }
        carousel.setPalettes(palettes, selectedIndex, -1, position -> {
            GbcPalette palette = palettes.get(position);
            try {
                livePalette = new GBxCartCommands.LivePalette(palette.getPaletteId(), palette.getPaletteColorsInt());
                livePreferences.values().edit().putString("palette", palette.getPaletteId()).apply();
                JSONObject telemetryPayload = new JSONObject();
                try {
                    String paletteId = palette.getPaletteId();
                    telemetryPayload.put("palette", paletteId == null ? null
                            : paletteId.length() > 60 ? paletteId.substring(0, 60) : paletteId);
                } catch (JSONException ignored) {
                }
                Telemetry.record("live_palette_selected", telemetryPayload);
                carousel.setVisibility(View.GONE);
            } catch (IllegalArgumentException e) {
                Log.e("UsbSerial", "Invalid live palette " + palette.getPaletteId(), e);
                toast(requireContext(), getString(R.string.live_camera_palette_error));
            }
        });
        carousel.setVisibility(View.VISIBLE);
    }

    /** Applies the torch button's availability/state visuals (both camera paths). */
    private void updateLiveFlashButton(View flash, boolean available, boolean enabled) {
        flash.setEnabled(available);
        flash.setAlpha(available ? 1f : 0.4f);
        if (flash instanceof ImageButton) {
            ((ImageButton) flash).setImageResource(
                    enabled ? R.drawable.ic_live_flash_on : R.drawable.ic_live_flash_off);
        }
        flash.setContentDescription(getString(available
                ? (enabled ? R.string.live_torch_on : R.string.live_torch_off)
                : R.string.live_torch_unavailable));
    }

    private void startPhoneTorch() {
        ImageButton flash = requireView().findViewById(R.id.btnGbxCartLiveFlash);
        flash.setEnabled(false);
        flash.setAlpha(0.4f);
        flash.setImageResource(R.drawable.ic_live_flash_off);
        if (simulatedPhoneCamera != null) {
            boolean available = simulatedPhoneCamera.torchAvailable();
            boolean enabled = available && livePreferences.values().getBoolean("flash", false);
            updateLiveFlashButton(flash, available, enabled);
            if (enabled) simulatedPhoneCamera.setTorch(true);
            return;
        }
        try {
            phoneTorch = new PhoneTorch(requireContext(), (available, enabled) -> {
                if (getView() == null) return;
                updateLiveFlashButton(flash, available, enabled);
            });
            if (livePreferences.values().getBoolean("flash", false)) phoneTorch.setEnabled(true);
        } catch (CameraAccessException | IllegalStateException | SecurityException e) {
            reportTorchError(e);
        }
    }

    private void stopPhoneTorch() {
        if (phoneTorch == null) return;
        try {
            phoneTorch.close();
        } catch (CameraAccessException | SecurityException e) {
            reportTorchError(e);
        } finally {
            phoneTorch = null;
        }
    }

    private void reportTorchError(Exception error) {
        Log.e("UsbSerial", "Phone torch error", error);
        if (isAdded()) toast(requireContext(), getString(R.string.live_torch_error, error.getMessage()));
    }

    private void setRecordingButtonState(int description, boolean recording) {
        recordButtonDescription = description;
        recordButtonShowsStop = recording;
        updateCaptureButton();
    }

    /** Wires the sliding Photo/Video/Panorama selector under the preview. */
    private void setupLiveCaptureModeBar(View view) {
        liveModePhotoLabel = view.findViewById(R.id.liveModePhoto);
        liveModeVideoLabel = view.findViewById(R.id.liveModeVideo);
        liveModePanoramaLabel = view.findViewById(R.id.liveModePanorama);
        View bar = view.findViewById(R.id.liveCaptureModeBar);
        GestureDetector swipeDetector = new GestureDetector(requireContext(),
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onFling(MotionEvent down, MotionEvent up, float vx, float vy) {
                        if (Math.abs(vx) <= Math.abs(vy)) return false;
                        int step = vx > 0 ? -1 : 1;
                        setLiveCaptureMode(((liveCaptureMode + step) % 3 + 3) % 3);
                        return true;
                    }
                });
        View.OnTouchListener swipeListener = (v, event) -> {
            swipeDetector.onTouchEvent(event);
            return false;
        };
        bar.setOnTouchListener(swipeListener);
        liveModePhotoLabel.setOnTouchListener(swipeListener);
        liveModeVideoLabel.setOnTouchListener(swipeListener);
        liveModePanoramaLabel.setOnTouchListener(swipeListener);
        liveModePhotoLabel.setOnClickListener(v -> setLiveCaptureMode(LIVE_CAPTURE_MODE_PHOTO));
        liveModeVideoLabel.setOnClickListener(v -> setLiveCaptureMode(LIVE_CAPTURE_MODE_VIDEO));
        liveModePanoramaLabel.setOnClickListener(v -> setLiveCaptureMode(LIVE_CAPTURE_MODE_PANORAMA));
        updateCaptureModeUi();
    }

    /** Selects a capture mode; the capture button adapts immediately. */
    private void setLiveCaptureMode(int mode) {
        if (mode != liveCaptureMode) {
            // Switching capture mode cancels a pending self-timer countdown.
            cancelSelfTimer();
        }
        liveCaptureMode = mode;
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("mode", mode == LIVE_CAPTURE_MODE_VIDEO ? "video"
                    : mode == LIVE_CAPTURE_MODE_PANORAMA ? "panorama" : "photo");
        } catch (JSONException ignored) {
        }
        Telemetry.record("capture_mode_selected", telemetryPayload);
        updateCaptureModeUi();
    }

    private void updateCaptureModeUi() {
        if (liveModePhotoLabel == null || getView() == null) return;
        TextView[] labels = {liveModePhotoLabel, liveModeVideoLabel, liveModePanoramaLabel};
        for (int i = 0; i < labels.length; i++) {
            boolean selected = i == liveCaptureMode;
            labels[i].setTextColor(selected ? 0xFFFFD60A : 0xFFFFFFFF);
            //Translucent amber pill behind the active label
            labels[i].setBackgroundResource(selected ? R.drawable.live_mode_pill : 0);
        }
        updateCaptureButton();
    }

    /**
     * The single capture button follows the selected mode: the photo shutter,
     * the red video button (square while recording), or the panorama capture.
     */
    private void updateCaptureButton() {
        if (btnSaveGbxCartLiveCameraFrame == null || getView() == null) return;
        if (liveCaptureMode == LIVE_CAPTURE_MODE_VIDEO) {
            applyCaptureButtonBackground(recordButtonShowsStop
                    ? R.drawable.live_shutter_video_stop : R.drawable.live_shutter_video);
            btnSaveGbxCartLiveCameraFrame.setContentDescription(getString(recordButtonDescription));
            btnSaveGbxCartLiveCameraFrame.setEnabled(captureRecordEnabled);
        } else {
            applyCaptureButtonBackground(R.drawable.live_shutter_photo);
            boolean startPanorama = liveCaptureMode == LIVE_CAPTURE_MODE_PANORAMA
                    && !panoramaSessionActive();
            btnSaveGbxCartLiveCameraFrame.setContentDescription(getString(startPanorama
                    ? R.string.panorama_toggle_start : R.string.live_camera_photo));
            // A running self-timer countdown keeps the trigger disabled, the
            // same way panoramaPhotoSaving disables it while a frame saves.
            boolean selfTimerRunning = selfTimer.getState() == SelfTimerState.State.RUNNING;
            btnSaveGbxCartLiveCameraFrame.setEnabled(startPanorama
                    ? gbxCartLiveCameraTask != null && !panoramaStartPending && !selfTimerRunning
                    : capturePhotoEnabled && !selfTimerRunning);
        }
    }

    private void applyCaptureButtonBackground(int resId) {
        if (captureButtonBackground == resId) return;
        captureButtonBackground = resId;
        btnSaveGbxCartLiveCameraFrame.setBackgroundResource(resId);
    }

    /** One capture button for every capture mode. */
    private void runLiveCapture() {
        if (liveCaptureMode == LIVE_CAPTURE_MODE_VIDEO) {
            toggleGbxCartRecording();
        } else if (liveCaptureMode == LIVE_CAPTURE_MODE_PANORAMA && !panoramaSessionActive()) {
            togglePanoramaSession();
        } else {
            captureGbxCartLiveCameraPhoto();
        }
    }

    private boolean panoramaSessionActive() {
        return panoramaSession != null
                && !PanoramaSession.STATE_COMPLETED.equals(panoramaSession.getState())
                && !PanoramaSession.STATE_FAILED.equals(panoramaSession.getState())
                && !PanoramaSession.STATE_CANCELLED.equals(panoramaSession.getState());
    }

    /** Video sound option, now living in the app settings screen. */
    private boolean liveMicrophoneEnabled() {
        return livePreferences.values().getBoolean("microphone", false);
    }

    /** Raw frame archive option, now living in the app settings screen. */
    private boolean liveArchiveRawEnabled() {
        return livePreferences.values().getBoolean("archive_raw", false);
    }

    private void setCaptureRecordEnabled(boolean enabled) {
        captureRecordEnabled = enabled;
        updateCaptureButton();
    }

    private void startGbxCartLiveCamera() {
        // No USB reader plugged in: skip the reader connection attempt and
        // its log screen entirely - the live view lands straight on the
        // simulated phone camera, and the source watcher still switches to a
        // real reader when one appears with USB permission.
        if (!firmwareUpdateInProgress && !CameraUsbDevices.hasCandidate((UsbManager)
                requireContext().getSystemService(Context.USB_SERVICE))) {
            startSimulatedLiveCamera(true);
            return;
        }
        extractionGeneration++;
        stopGbxCartLiveCamera(false);
        cameraWanted = true;
        cameraFailure = null;
        cameraCompatibilityMessage = null;
        DiagnosticSession.setCameraStatus("initializing");
        DiagnosticSession.setCameraStage("reader_connection");
        setGbxCartLiveCameraLayout(true);
        lastGbxCartLiveCameraFrame = null;
        lastFramePalette = null;
        btnLiveCameraCopyDiagnostics.setVisibility(View.GONE);
        capturePhotoEnabled = false;
        setCaptureRecordEnabled(false);
        tvGbxCartLiveCameraStatus.setText(R.string.live_camera_connecting);
        requireView().findViewById(R.id.btnLiveCameraRetry).setVisibility(View.GONE);
        View phoneFallbackButton = getView() == null
                ? null : getView().findViewById(R.id.btnLiveCameraPhoneFallback);
        if (phoneFallbackButton != null) phoneFallbackButton.setVisibility(View.GONE);
        cartridgeCheckFailures = 0;
        if (pendingPermissionDevice != null && manager != null
                && !manager.getDeviceList().containsKey(pendingPermissionDevice.getDeviceName())) {
            pendingPermissionDevice = null;
        }
        ensureGbxConnection(PendingUsbAction.GBX_LIVE_CAMERA, this::continueStartGbxCartLiveCamera, () -> {
            if (usbPermissionRequestInFlight) {
                DiagnosticSession.setCameraStatus("waiting for USB permission");
                DiagnosticSession.setCameraStage("usb_permission");
                tvGbxCartLiveCameraStatus.setText(R.string.live_camera_waiting_usb);
            } else if (cameraCompatibilityMessage != null) {
                // permanent reader incompatibility: show the actionable message and
                // keep the manual retry button, without the 5 s auto-retry loop
                DiagnosticSession.setCameraStatus("reader not compatible");
                showManualCameraRetry(cameraCompatibilityMessage);
            } else if (!CameraUsbDevices.hasCandidate((UsbManager) requireContext()
                    .getSystemService(Context.USB_SERVICE))) {
                // no reader is plugged in at all: the phone camera takes over
                startSimulatedLiveCamera(true);
            } else {
                DiagnosticSession.setCameraStatus("reader connection failed");
                scheduleCameraRetry(lastLogLine(tv.getText()));
            }
        });
    }

    /**
     * Live camera without reader hardware: a simulated GBxCart (SimulatedReader)
     * whose frames come from the phone's own camera, fed through the exact same
     * wire protocol and LiveCameraAsyncTask pipeline as a real reader.
     */
    private void startSimulatedLiveCamera() {
        startSimulatedLiveCamera(false);
    }

    /**
     * @param byFallback true when started automatically because no USB reader is
     *                   plugged in; the source watcher then watches for a real
     *                   reader and switches to it once its permission is granted.
     */
    private void startSimulatedLiveCamera(boolean byFallback) {
        stopGbxCartLiveCamera(false);
        cameraWanted = true;
        cameraFailure = null;
        cameraCompatibilityMessage = null;
        simulatedByFallback = byFallback;
        fallbackPermissionRequestedDevice = null;
        DiagnosticSession.setCameraStatus("initializing");
        DiagnosticSession.setCameraStage("simulated_reader_setup");
        setGbxCartLiveCameraLayout(true);
        lastGbxCartLiveCameraFrame = null;
        lastFramePalette = null;
        btnLiveCameraCopyDiagnostics.setVisibility(View.GONE);
        capturePhotoEnabled = false;
        setCaptureRecordEnabled(false);
        tvGbxCartLiveCameraStatus.setText(R.string.live_camera_connecting);
        requireView().findViewById(R.id.btnLiveCameraRetry).setVisibility(View.GONE);
        View phoneFallbackButton = getView() == null
                ? null : getView().findViewById(R.id.btnLiveCameraPhoneFallback);
        if (phoneFallbackButton != null) phoneFallbackButton.setVisibility(View.GONE);
        cartridgeCheckFailures = 0;
        if (byFallback) {
            DiagnosticSession.recordLog("USB", "No USB reader present: live camera falls back to the phone camera");
            toast(requireContext(), getString(R.string.live_source_fallback_phone_camera));
        }
        if (ContextCompat.checkSelfPermission(requireContext(), android.Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            DiagnosticSession.setCameraStatus("waiting for camera permission");
            tvGbxCartLiveCameraStatus.setText(R.string.live_camera_waiting_usb);
            cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA);
            return;
        }
        continueStartSimulatedLiveCamera();
    }

    private void continueStartSimulatedLiveCamera() {
        View view = getView();
        if (view == null || !isAdded()) return;
        Context appContext = requireContext().getApplicationContext();
        new Thread(() -> {
            int lensFacing = livePreferences.values().getBoolean("simulated_front_camera", false)
                    ? android.hardware.camera2.CameraMetadata.LENS_FACING_FRONT
                    : android.hardware.camera2.CameraMetadata.LENS_FACING_BACK;
            PhoneCameraSimulator simulator = new PhoneCameraSimulator(lensFacing);
            SimulatedReader reader = new SimulatedReader();
            try {
                reader.connect();
                reader.setCameraFrameSource(simulator);
                simulator.start(appContext);
                if (!GBxCartCommands.readFirmwareInfo(reader)) {
                    throw new IOException("Simulated reader identification failed");
                }
                ui(() -> {
                    if (!isAdded() || getView() == null || !cameraWanted) {
                        simulator.stop();
                        return;
                    }
                    simulatedPhoneCamera = simulator;
                    applySimulatedDisplayRotation();
                    simulatedLiveReader = reader;
                    // Restore the persisted zoom with the new session (the
                    // circle gesture range was set by the layout pass).
                    if (liveMeteringCircle != null && simulator.zoomAvailable()) {
                        float savedZoom = livePreferences.values().getFloat("zoom_ratio", 1f);
                        if (savedZoom > 1f) {
                            liveMeteringCircle.setZoomRatio(savedZoom);
                            simulator.setZoomRatio(savedZoom);
                        }
                    }
                    // The fallback watcher is only started by ATTACHED/DETACHED
                    // broadcasts otherwise; start it here too so a reader plugged
                    // in while the simulated source was starting is still detected.
                    if (simulatedByFallback) {
                        cameraRetryHandler.removeCallbacks(simulatedReaderWatch);
                        cameraRetryHandler.post(simulatedReaderWatch);
                    }
                    continueStartGbxCartLiveCamera();
                });
            } catch (Exception error) {
                simulator.stop();
                DiagnosticSession.recordException("Simulated live camera", error);
                JSONObject telemetryPayload = new JSONObject();
                try {
                    String errorMessage = error.getMessage();
                    if (errorMessage != null) {
                        telemetryPayload.put("error", errorMessage.length() > 300
                                ? errorMessage.substring(0, 300) : errorMessage);
                    }
                    telemetryPayload.put("source", "phone_camera");
                    DiagnosticSession.Snapshot snapshot = DiagnosticSession.snapshot();
                    if (snapshot.cameraStage != null) {
                        telemetryPayload.put("stage", snapshot.cameraStage);
                    }
                } catch (JSONException ignored) {
                }
                Telemetry.record("live_camera_failed", telemetryPayload);
                ui(() -> {
                    stopGbxCartLiveCamera(false);
                    if (isAdded() && tvGbxCartLiveCameraStatus != null) {
                        tvGbxCartLiveCameraStatus.setText(getString(
                                R.string.live_camera_simulation_failed, error.getMessage()));
                    }
                });
            }
        }, "GbCameraSimulatorStart").start();
    }

    private void continueStartGbxCartLiveCamera() {
        String paletteId = livePreferences.values().getString("palette", "bw");
        GbcPalette defaultPalette = Utils.hashPalettes.get(paletteId);
        if (defaultPalette == null) {
            Log.w("UsbSerial", "Saved live palette is unavailable: " + paletteId);
            toast(requireContext(), getString(R.string.live_camera_palette_error));
            defaultPalette = Utils.hashPalettes.get("bw");
        }
        if (livePalette == null && defaultPalette != null) {
            livePalette = new GBxCartCommands.LivePalette(defaultPalette.getPaletteId(), defaultPalette.getPaletteColorsInt());
        }
        if (livePalette == null) {
            DiagnosticSession.setCameraStatus("initialization failed: no palette");
            DiagnosticSession.setCameraStage("palette_setup");
            toast(requireContext(), getString(R.string.live_camera_no_palettes));
            cameraWanted = false;
            setGbxCartLiveCameraLayout(false);
            return;
        }
        btnAddImages.setVisibility(View.GONE);
        btnDelSav.setVisibility(View.GONE);
        layoutCb.setVisibility(View.GONE);
        setGbxCartLiveCameraLayout(true);
        refreshLatestMediaThumbnail();
        startPhoneTorch();
        // Switching lenses only applies to the simulated phone camera.
        updateLensSwitchControls(requireView());
        btnGbxCartLiveCamera.setText(R.string.live_camera_stop);
        lastGbxCartLiveCameraFrame = null;
        lastFramePalette = null;
        livePreviewDrawable = new LivePreviewDrawable();
        ivGbxCartLiveCameraPreview.setImageDrawable(livePreviewDrawable);
        tvGbxCartLiveCameraStatus.setText(R.string.live_camera_starting);
        Context appContext = requireContext().getApplicationContext();
        LiveCameraRecording recording = new LiveCameraRecording(appContext, (source, location, error) -> {
            if (source == gbxCartLiveCameraRecording && getView() != null) {
                gbxCartRecordingActive = false;
                setRecordingButtonState(R.string.live_video_start, false);
                setCaptureRecordEnabled(gbxCartLiveCameraTask != null);
            }
            if (error == null) {
                // No confirmation toast: the latest-media thumbnail in the
                // viewfinder bar is the save feedback.
                refreshLatestMediaThumbnail();
            } else {
                DiagnosticSession.recordException("Live video recording", error);
                toast(appContext, appContext.getString(R.string.live_video_error, error.getMessage()));
            }
        });
        gbxCartLiveCameraRecording = recording;
        gbxCartRecordingActive = false;
        setRecordingButtonState(R.string.live_video_start, false);
        setCaptureRecordEnabled(false);
        SerialLink liveCameraLink = simulatedLiveReader != null
                ? simulatedLiveReader : UsbSerialLink.wrap(port);
        gbxCartLiveCameraTask = new GBxCartCommands.LiveCameraAsyncTask(liveCameraLink, getContext(), new GBxCartCommands.LiveCameraSettingsController() {
            @Override
            public GBxCartCommands.LiveCameraSettings getSettings() {
                return gbxCartLiveCameraSettings;
            }

            @Override
            public GBxCartCommands.LivePalette getPalette() {
                return livePalette;
            }

            @Override
            public LiveEffect getEffect() {
                return liveEffect;
            }

            @Override
            public boolean isAutomaticAdjustmentEnabled() {
                return gbxCartLiveCameraAuto;
            }

            @Override
            public GBxCartCommands.LiveMeteringWindow getMeteringWindow() {
                return liveMeteringCircle != null ? liveMeteringCircle.getMeteringWindow() : null;
            }

            @Override
            public void onAutomaticSettings(GBxCartCommands.LiveCameraSettings settings) {
                synchronized (UsbSerialFragment.this) {
                    if (gbxCartLiveCameraAuto) gbxCartLiveCameraSettings = settings.constrain();
                }
            }
        }, new GBxCartCommands.LiveCameraProgressListener() {
            @Override
            public void onProgress(GBxCartCommands.LiveCameraProgress progress) {
                if (progress.captureRequestId != null) {
                    if (panoramaController != null) panoramaController.onCameraProgress(progress);
                    return;
                }
                if (recording != gbxCartLiveCameraRecording || gbxCartLiveCameraTask == null || getView() == null) return;
                if (progress.bitmap != null && progress.effect != liveEffect) return;
                if (progress.bitmap != null) {
                    DiagnosticSession.setCameraStatus("ready");
                    if (!gbxCartRecordingActive) setCaptureRecordEnabled(true);
                    livePreviewDrawable.setFrame(progress.bitmap, progress.effect.mode == LiveEffect.Mode.FADE);
                }
                if (progress.frame != null) {
                    lastGbxCartLiveCameraFrame = Arrays.copyOf(progress.frame, progress.frame.length);
                    lastFramePalette = progress.palette;
                }
                if (progress.settings != null && cbGbxCartLiveCameraAuto.isChecked()) {
                    updateGbxCartLiveCameraControlsFromSettings(progress.settings);
                }
                tvGbxCartLiveCameraStatus.setText(progress.status);
                updatePanoramaControls();
                if (progress.status.startsWith("GBxCart live camera error:")) {
                    DiagnosticSession.setCameraStatus("failed");
                    DiagnosticSession.recordException("Live camera", new IOException(progress.status));
                    tv.append("\n" + progress.status);
                    cameraFailure = progress.status;
                    btnLiveCameraCopyDiagnostics.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onStopped() {
                if (recording != gbxCartLiveCameraRecording) return;
                gbxCartLiveCameraTask = null;
                // The live view is gone: a pending self-timer countdown must
                // not fire a capture against a stopped camera.
                cancelSelfTimer();
                stopPhoneTorch();
                if (getView() == null) return;
                if (cameraWanted && cameraFailure != null) {
                    DiagnosticSession.setCameraStatus("failed");
                    setCaptureRecordEnabled(false);
                    recordTelemetryCameraFailure();
                    showManualCameraRetry(cameraFailure);
                    return;
                }
                setGbxCartLiveCameraLayout(false);
                setCaptureRecordEnabled(false);
                if (btnGbxCartLiveCamera != null) {
                    btnGbxCartLiveCamera.setText(R.string.live_camera_start);
                }
                if (tvGbxCartLiveCameraStatus != null) {
                    tvGbxCartLiveCameraStatus.setText(R.string.live_camera_stopped);
                }
                DiagnosticSession.setCameraStatus("stopped");
                if (!"failed".equals(DiagnosticSession.snapshot().cameraStatus)) {
                    DiagnosticSession.setCameraStatus("stopped");
                }
            }
        }, recording);
        gbxCartLiveCameraTask.bindToLifecycle(UsbSerialFragment.this).execute();
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("source", simulatedPhoneCamera != null
                    ? "phone_camera" : "reader");
            telemetryPayload.put("by_fallback", simulatedByFallback);
            telemetryPayload.put("auto", gbxCartLiveCameraAuto);
            String startedPaletteId = livePalette != null ? livePalette.id : null;
            telemetryPayload.put("palette", startedPaletteId == null ? null
                    : startedPaletteId.length() > 60 ? startedPaletteId.substring(0, 60) : startedPaletteId);
        } catch (JSONException ignored) {
        }
        Telemetry.record("live_camera_started", telemetryPayload);
    }

    private void toggleGbxCartRecording() {
        if (gbxCartLiveCameraTask == null || gbxCartLiveCameraRecording == null) return;
        if (!gbxCartRecordingActive) {
            if (liveMicrophoneEnabled()
                    && ContextCompat.checkSelfPermission(requireContext(), android.Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                microphonePermission.launch(android.Manifest.permission.RECORD_AUDIO);
            } else {
                startGbxCartRecording();
            }
        } else if (gbxCartLiveCameraRecording.stop()) {
            setCaptureRecordEnabled(false);
            setRecordingButtonState(R.string.live_video_saving, false);
        }

    }

    private void startGbxCartRecording() {
        if (gbxCartLiveCameraTask != null && gbxCartLiveCameraRecording != null
                && gbxCartLiveCameraRecording.start(liveMicrophoneEnabled(),
                        liveArchiveRawEnabled())) {
            gbxCartRecordingActive = true;
            setRecordingButtonState(R.string.live_video_stop, true);
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("microphone", liveMicrophoneEnabled());
                telemetryPayload.put("archive_raw", liveArchiveRawEnabled());
                telemetryPayload.put("source", simulatedPhoneCamera != null
                        ? "phone_camera" : "reader");
            } catch (JSONException ignored) {
            }
            Telemetry.record("video_recording_started", telemetryPayload);
        }
    }

    private void copyGbxDiagnostics() {
        CharSequence diagnostics = tv == null ? null : tv.getText();
        if (diagnostics == null || diagnostics.length() == 0) return;
        ClipboardManager clipboard = (ClipboardManager) requireContext()
                .getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.gbx_diagnostic_title), diagnostics));
        Toast.makeText(requireContext(), R.string.gbx_diagnostic_copied, Toast.LENGTH_SHORT).show();
    }

    private void stopGbxCartLiveCamera(boolean updateStatus) {
        if (cameraWanted && gbxCartLiveCameraAuto) livePreferences.saveSensor(gbxCartLiveCameraSettings);
        // Report only sessions that were actually running, guarding against a double fire.
        if (gbxCartLiveCameraTask != null) {
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("source", simulatedPhoneCamera != null
                        ? "phone_camera" : "reader");
                telemetryPayload.put("user_visible", updateStatus);
            } catch (JSONException ignored) {
            }
            Telemetry.record("live_camera_stopped", telemetryPayload);
        }
        cameraWanted = false;
        cameraRetryHandler.removeCallbacks(cameraRetry);
        cameraRetryHandler.removeCallbacks(simulatedReaderWatch);
        cancelSelfTimer();
        simulatedByFallback = false;
        fallbackPermissionRequestedDevice = null;
        if (pendingUsbAction == PendingUsbAction.GBX_LIVE_CAMERA) pendingUsbAction = PendingUsbAction.NONE;
        gbxCartLiveCameraRecording = null;
        // The onFinished listener matches against the recording instance,
        // which is null from here on, so the flag would otherwise stay
        // true until the next camera start resets it.
        gbxCartRecordingActive = false;
        stopPhoneTorch();
        if (gbxCartLiveCameraTask != null) {
            gbxCartLiveCameraTask.cancel(true);
            gbxCartLiveCameraTask = null;
        }
        if (simulatedLiveReader != null) {
            GBxCartCommands.forgetDeviceSession(simulatedLiveReader);
            simulatedLiveReader = null;
        }
        if (simulatedPhoneCamera != null) {
            PhoneCameraSimulator simulator = simulatedPhoneCamera;
            simulatedPhoneCamera = null;
            simulator.stop();
        }
        if (ivGbxCartLiveCameraPreview != null) {
            ivGbxCartLiveCameraPreview.setImageDrawable(null);
            livePreviewDrawable = null;
        }
        if (btnGbxCartLiveCamera != null) {
            btnGbxCartLiveCamera.setText(R.string.live_camera_start);
        }
        setCaptureRecordEnabled(false);
        setGbxCartLiveCameraLayout(false);
        if (updateStatus && tvGbxCartLiveCameraStatus != null) {
            tvGbxCartLiveCameraStatus.setText(R.string.live_camera_stopped);
        }
        if (updateStatus) DiagnosticSession.setCameraStatus("stopped");
    }

    private void scheduleCameraRetry(String reason) {
        if (firmwareUpdateInProgress) return;
        if (!cameraWanted || !isResumed() || getView() == null) return;
        UsbManager usbManager = (UsbManager) requireContext().getSystemService(Context.USB_SERVICE);
        if (!CameraUsbDevices.hasCandidate(usbManager)) {
            // nothing plugged in at all: the phone camera takes over transparently
            startSimulatedLiveCamera(true);
            return;
        }
        tvGbxCartLiveCameraStatus.setText(getString(R.string.live_camera_retrying, reason));
        requireView().findViewById(R.id.btnLiveCameraRetry).setVisibility(View.VISIBLE);
        cameraRetryHandler.removeCallbacks(cameraRetry);
        cameraRetryHandler.postDelayed(cameraRetry, 5000);
    }

    /**
     * Last non-empty line of the connection log: the short failure reason the
     * live status shows while retrying, instead of the whole probe log.
     */
    private static String lastLogLine(CharSequence log) {
        if (log == null) return "";
        String[] lines = log.toString().split("\n");
        for (int index = lines.length - 1; index >= 0; index--) {
            String line = lines[index].trim();
            if (!line.isEmpty()) return line;
        }
        return "";
    }

    /**
     * Picks the reader the fallback watcher should switch to: any candidate with
     * USB permission already granted first, then the remembered reader, then the
     * first enumerated candidate (whose permission still has to be requested).
     */
    private UsbSerialDriver nextFallbackReader(UsbManager usbManager) {
        if (manager == null) return null;
        List<UsbSerialDriver> drivers = CameraUsbDevices.findAllDrivers(usbManager);
        List<UsbSerialDriver> candidates = drivers.isEmpty()
                ? new ArrayList<>() : CameraUsbDevices.findAllCandidates(drivers);
        if (candidates.isEmpty()) return null;
        UsbSerialDriver remembered = null;
        String rememberedName = rememberedCameraDeviceName(requireContext());
        for (UsbSerialDriver candidate : candidates) {
            UsbDevice device = candidate.getDevice();
            if (manager.hasPermission(device)) return candidate;
            if (remembered == null && rememberedName != null
                    && rememberedName.equals(device.getDeviceName())) remembered = candidate;
        }
        return remembered != null ? remembered : candidates.get(0);
    }

    /**
     * Consecutive cartridge-check failures (reset by any successful camera
     * start and by any failure in another stage). After two, the live view
     * offers the phone camera so the session is not lost: telemetry
     * 2026-12-29 shows a user retrying nine times with the same
     * "no cartridge" error and then abandoning the hardware path.
     */
    private int cartridgeCheckFailures = 0;

    private void showManualCameraRetry(String reason) {
        cameraRetryHandler.removeCallbacks(cameraRetry);
        boolean cartridgeMissing = "camera_cartridge_check".equals(
                DiagnosticSession.snapshot().cameraStage);
        if (cartridgeMissing) {
            cartridgeCheckFailures++;
        } else {
            cartridgeCheckFailures = 0;
        }
        if (tvGbxCartLiveCameraStatus != null) {
            // The generic capture-failed text keeps the raw error; the
            // cartridge case gets an actionable, cartridge-specific message
            // (insertion + contacts) instead of the protocol-level wording.
            tvGbxCartLiveCameraStatus.setText(cartridgeMissing
                    ? getString(R.string.live_camera_issue_no_cartridge)
                    : getString(R.string.live_camera_capture_failed, reason));
        }
        View retryButton = getView() == null ? null : getView().findViewById(R.id.btnLiveCameraRetry);
        if (retryButton != null) retryButton.setVisibility(View.VISIBLE);
        View fallbackButton = getView() == null
                ? null : getView().findViewById(R.id.btnLiveCameraPhoneFallback);
        if (fallbackButton != null) {
            fallbackButton.setVisibility(cartridgeCheckFailures >= 2 ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * Localized, actionable text for a reader compatibility issue reported by
     * {@link GBxCartCommands#liveCameraCompatibilityIssue}: what is wrong, what
     * was detected and what to do before retrying.
     */
    private String localizedCameraCompatibilityMessage(String issue) {
        CameraCompatibility.Kind kind = CameraCompatibility.kindOf(issue);
        String detail = CameraCompatibility.detailOf(issue);
        switch (kind) {
            case FIRMWARE_TOO_OLD:
                return getString(R.string.live_camera_issue_firmware,
                        detail.isEmpty() ? "?" : detail);
            case CLK_PIN_MISSING:
                return getString(R.string.live_camera_issue_clk_pin,
                        CameraCompatibility.readerIdOf(issue).isEmpty()
                                ? "GBxCart RW" : CameraCompatibility.readerIdOf(issue),
                        detail.isEmpty() ? "unknown PCB" : detail);
            case CAMERA_COMMANDS_MISSING:
                return getString(R.string.live_camera_issue_camera_commands,
                        detail.isEmpty() ? "unknown capabilities" : detail);
            default:
                return issue;
        }
    }

    /** True when one of the probed ports is a Joey Jr, which needs the LK custom firmware. */
    private boolean probedJoeyJrWithoutLkFirmware(List<UsbSerialPort> portsToProbe) {
        if (pendingPermissionDevice != null
                && CameraUsbDevices.isJoeyJr(pendingPermissionDevice.getVendorId(),
                        pendingPermissionDevice.getProductId())) {
            return true;
        }
        for (UsbSerialPort candidate : portsToProbe) {
            UsbDevice device = candidate.getDevice();
            if (device != null && CameraUsbDevices.isJoeyJr(device.getVendorId(),
                    device.getProductId())) {
                return true;
            }
        }
        return false;
    }

    private void setupGbxCartLiveCameraControls(View view) {
        btnGbxCartLiveAuto = view.findViewById(R.id.btnGbxCartLiveAuto);
        cbGbxCartLiveCameraAuto.setChecked(livePreferences.values().getBoolean("auto", false));
        cbGbxCartLiveCameraExposureSnap.setChecked(livePreferences.values().getBoolean("snap", true));
        liveEffectStrength.setProgress(liveEffect.strength);
        liveEffectMode.check(liveEffect.mode == LiveEffect.Mode.FADE ? R.id.liveEffectFade
                : liveEffect.mode == LiveEffect.Mode.TRAIL ? R.id.liveEffectTrail
                : liveEffect.mode == LiveEffect.Mode.LUMA ? R.id.liveEffectLuma : R.id.liveEffectNone);
        liveEffectMode.setOnCheckedChangeListener((group, checkedId) -> updateLiveEffect());
        liveEffectStrength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) updateLiveEffect();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        updateLiveEffect();
        sbGbxCartLiveCameraGain.setMax(GBxCartCommands.MAX_GAIN_INDEX);
        sbGbxCartLiveCameraVoltage.setMax((GBxCartCommands.MAX_VOLTAGE_OUT_MILLIVOLTS - GBxCartCommands.MIN_VOLTAGE_OUT_MILLIVOLTS) / GBxCartCommands.VOLTAGE_OUT_STEP_MILLIVOLTS);
        sbGbxCartLiveCameraContrast.setMax(GBxCartCommands.MAX_CONTRAST_LEVEL - GBxCartCommands.MIN_CONTRAST_LEVEL);
        ArrayAdapter<CharSequence> ditherAdapter = ArrayAdapter.createFromResource(requireContext(),
                R.array.live_camera_dither_options, R.layout.item_live_spinner);
        ditherAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spLiveCameraDither.setAdapter(ditherAdapter);
        ArrayAdapter<CharSequence> edgeAdapter = ArrayAdapter.createFromResource(requireContext(),
                R.array.live_camera_edge_options, R.layout.item_live_spinner);
        edgeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spLiveCameraEdge.setAdapter(edgeAdapter);
        updateGbxCartLiveCameraControlsFromSettings(gbxCartLiveCameraSettings);
        AdapterView.OnItemSelectedListener choiceListener = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View selected, int position, long id) {
                if (updatingGbxCartLiveCameraControls || gbxCartLiveCameraAuto
                        || position != parent.getSelectedItemPosition()) return;
                GBxCartCommands.LiveCameraSettings current = gbxCartLiveCameraSettings;
                if (parent == spLiveCameraDither && position != current.ditherPattern) {
                    gbxCartLiveCameraSettings = current.withDitherPattern(position);
                } else if (parent == spLiveCameraEdge && position != current.edgeOperation) {
                    gbxCartLiveCameraSettings = current.withEdgeOperation(position);
                } else {
                    return;
                }
                livePreferences.saveSensor(gbxCartLiveCameraSettings);
                JSONObject telemetryPayload = new JSONObject();
                try {
                    telemetryPayload.put("control", parent == spLiveCameraDither ? "dither" : "edge");
                    GBxCartCommands.LiveCameraSettings currentSettings = gbxCartLiveCameraSettings;
                    telemetryPayload.put("exposure_us", currentSettings.exposureMicroseconds);
                    telemetryPayload.put("gain_index", currentSettings.gainIndex);
                    telemetryPayload.put("voltage_mv", currentSettings.voltageOutMillivolts);
                    telemetryPayload.put("contrast_level", currentSettings.contrastLevel);
                    telemetryPayload.put("edge_op", currentSettings.edgeOperation);
                    telemetryPayload.put("dither_pattern", currentSettings.ditherPattern);
                    telemetryPayload.put("dither_high", currentSettings.ditherHighLight);
                } catch (JSONException ignored) {
                }
                Telemetry.record("camera_settings_changed", telemetryPayload);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        };
        spLiveCameraDither.setOnItemSelectedListener(choiceListener);
        spLiveCameraEdge.setOnItemSelectedListener(choiceListener);

        SeekBar.OnSeekBarChangeListener listener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && !updatingGbxCartLiveCameraControls) {
                    if (seekBar == sbGbxCartLiveCameraExposure && sbLiveCameraExposureQuick != null) {
                        // Keep the persistent quick slider in step while the
                        // sheet slider is dragged (programmatic change, so the
                        // quick slider's listener ignores it).
                        sbLiveCameraExposureQuick.setMax(seekBar.getMax());
                        sbLiveCameraExposureQuick.setProgress(progress);
                    }
                    gbxCartLiveCameraSettings = createGbxCartLiveCameraSettingsFromControls();
                    updateGbxCartLiveCameraLabels(gbxCartLiveCameraSettings);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!updatingGbxCartLiveCameraControls) {
                    gbxCartLiveCameraSettings = createGbxCartLiveCameraSettingsFromControls();
                    livePreferences.saveSensor(gbxCartLiveCameraSettings);
                    updateGbxCartLiveCameraControlsFromSettings(gbxCartLiveCameraSettings);
                    JSONObject telemetryPayload = new JSONObject();
                    try {
                        telemetryPayload.put("control", seekBar == sbGbxCartLiveCameraExposure ? "exposure"
                                : seekBar == sbGbxCartLiveCameraGain ? "gain"
                                : seekBar == sbGbxCartLiveCameraVoltage ? "voltage" : "contrast");
                        GBxCartCommands.LiveCameraSettings currentSettings = gbxCartLiveCameraSettings;
                        telemetryPayload.put("exposure_us", currentSettings.exposureMicroseconds);
                        telemetryPayload.put("gain_index", currentSettings.gainIndex);
                        telemetryPayload.put("voltage_mv", currentSettings.voltageOutMillivolts);
                        telemetryPayload.put("contrast_level", currentSettings.contrastLevel);
                        telemetryPayload.put("edge_op", currentSettings.edgeOperation);
                        telemetryPayload.put("dither_pattern", currentSettings.ditherPattern);
                        telemetryPayload.put("dither_high", currentSettings.ditherHighLight);
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("camera_settings_changed", telemetryPayload);
                }

            }
        };

        sbGbxCartLiveCameraExposure.setOnSeekBarChangeListener(listener);
        sbGbxCartLiveCameraGain.setOnSeekBarChangeListener(listener);
        sbGbxCartLiveCameraVoltage.setOnSeekBarChangeListener(listener);
        sbGbxCartLiveCameraContrast.setOnSeekBarChangeListener(listener);
        // Persistent exposure slider under the capture-mode selector: mirrors
        // the settings-sheet seekbar. A user drag is copied into the sheet
        // seekbar first (programmatic change, ignored by its listener) so the
        // settings rebuild keeps reading a single source of truth.
        sbLiveCameraExposureQuick.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && !updatingGbxCartLiveCameraControls) {
                    sbGbxCartLiveCameraExposure.setMax(seekBar.getMax());
                    sbGbxCartLiveCameraExposure.setProgress(progress);
                    gbxCartLiveCameraSettings = createGbxCartLiveCameraSettingsFromControls();
                    updateGbxCartLiveCameraLabels(gbxCartLiveCameraSettings);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (!updatingGbxCartLiveCameraControls) {
                    gbxCartLiveCameraSettings = createGbxCartLiveCameraSettingsFromControls();
                    livePreferences.saveSensor(gbxCartLiveCameraSettings);
                    updateGbxCartLiveCameraControlsFromSettings(gbxCartLiveCameraSettings);
                    JSONObject telemetryPayload = new JSONObject();
                    try {
                        telemetryPayload.put("control", "exposure");
                        GBxCartCommands.LiveCameraSettings currentSettings = gbxCartLiveCameraSettings;
                        telemetryPayload.put("exposure_us", currentSettings.exposureMicroseconds);
                        telemetryPayload.put("gain_index", currentSettings.gainIndex);
                        telemetryPayload.put("voltage_mv", currentSettings.voltageOutMillivolts);
                        telemetryPayload.put("contrast_level", currentSettings.contrastLevel);
                        telemetryPayload.put("edge_op", currentSettings.edgeOperation);
                        telemetryPayload.put("dither_pattern", currentSettings.ditherPattern);
                        telemetryPayload.put("dither_high", currentSettings.ditherHighLight);
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("camera_settings_changed", telemetryPayload);
                }
            }
        });
        cbGbxCartLiveCameraDitherHigh.setOnClickListener(v -> {
            gbxCartLiveCameraSettings = createGbxCartLiveCameraSettingsFromControls();
            livePreferences.saveSensor(gbxCartLiveCameraSettings);
            updateGbxCartLiveCameraLabels(gbxCartLiveCameraSettings);
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("control", "dither_high");
                GBxCartCommands.LiveCameraSettings currentSettings = gbxCartLiveCameraSettings;
                telemetryPayload.put("exposure_us", currentSettings.exposureMicroseconds);
                telemetryPayload.put("gain_index", currentSettings.gainIndex);
                telemetryPayload.put("voltage_mv", currentSettings.voltageOutMillivolts);
                telemetryPayload.put("contrast_level", currentSettings.contrastLevel);
                telemetryPayload.put("edge_op", currentSettings.edgeOperation);
                telemetryPayload.put("dither_pattern", currentSettings.ditherPattern);
                telemetryPayload.put("dither_high", currentSettings.ditherHighLight);
            } catch (JSONException ignored) {
            }
            Telemetry.record("camera_settings_changed", telemetryPayload);
        });
        cbGbxCartLiveCameraExposureSnap.setOnClickListener(v -> {
            livePreferences.values().edit().putBoolean("snap", cbGbxCartLiveCameraExposureSnap.isChecked()).apply();
            updateGbxCartLiveCameraControlsFromSettings(gbxCartLiveCameraSettings);
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("control", "exposure_snap");
                GBxCartCommands.LiveCameraSettings currentSettings = gbxCartLiveCameraSettings;
                telemetryPayload.put("exposure_us", currentSettings.exposureMicroseconds);
                telemetryPayload.put("gain_index", currentSettings.gainIndex);
                telemetryPayload.put("voltage_mv", currentSettings.voltageOutMillivolts);
                telemetryPayload.put("contrast_level", currentSettings.contrastLevel);
                telemetryPayload.put("edge_op", currentSettings.edgeOperation);
                telemetryPayload.put("dither_pattern", currentSettings.ditherPattern);
                telemetryPayload.put("dither_high", currentSettings.ditherHighLight);
            } catch (JSONException ignored) {
            }
            Telemetry.record("camera_settings_changed", telemetryPayload);
        });
        gbxCartLiveCameraAuto = cbGbxCartLiveCameraAuto.isChecked();
        livePreferences.values().edit().putBoolean("auto", gbxCartLiveCameraAuto).apply();
        cbGbxCartLiveCameraAuto.setOnClickListener(v -> setGbxCartLiveCameraAuto(cbGbxCartLiveCameraAuto.isChecked()));
        btnGbxCartLiveAuto.setOnClickListener(v -> setGbxCartLiveCameraAuto(!gbxCartLiveCameraAuto));
        view.findViewById(R.id.btnLiveCameraDefaultPreset).setOnClickListener(v -> {
            synchronized (this) {
                gbxCartLiveCameraAuto = false;
                gbxCartLiveCameraSettings = livePreferences.applyDefaultSensorPreset();
                livePreferences.values().edit().putFloat("front_sensitivity_ratio", 0f).apply();
            }
            Telemetry.record("camera_preset_reset", new JSONObject());
            cbGbxCartLiveCameraAuto.setChecked(false);
            updateGbxCartLiveCameraControlsFromSettings(gbxCartLiveCameraSettings);
            // The selfie-sensitivity override resets with the preset; show the
            // default 4.0 again (progress fires the label update).
            sbGbxCartLiveCameraSelfieSensitivity.setProgress(SELFIE_SENSITIVITY_DEFAULT_PROGRESS);
            toast(requireContext(), getString(R.string.live_camera_default_preset_applied));
        });
        setupSelfieSensitivityControl();
        updateGbxCartLiveCameraControlsFromSettings(gbxCartLiveCameraSettings);
    }

    /**
     * Front-camera sensitivity ratio slider for the phone camera source: the
     * front module does not always follow the "half of the back ratio"
     * assumption, so the user can tune it (see
     * PhoneCameraSimulator.frontSensitivityOverride, which reads the same
     * preference live). Progress 0..30 maps to 1.0..16.0 in 0.5 steps; the
     * default 4.0 shows until the user moves the slider.
     */
    private void setupSelfieSensitivityControl() {
        float stored = livePreferences.values().getFloat("front_sensitivity_ratio", 0f);
        float ratio = stored > 0f ? stored : 4f;
        sbGbxCartLiveCameraSelfieSensitivity.setMax(30);
        sbGbxCartLiveCameraSelfieSensitivity.setProgress(Math.round((ratio - 1f) * 2f));
        updateSelfieSensitivityLabel(ratio);
        sbGbxCartLiveCameraSelfieSensitivity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float value = 1f + progress / 2f;
                updateSelfieSensitivityLabel(value);
                if (fromUser) {
                    livePreferences.values().edit().putFloat("front_sensitivity_ratio", value).apply();
                    JSONObject telemetryPayload = new JSONObject();
                    try {
                        telemetryPayload.put("key", "front_sensitivity_ratio");
                        telemetryPayload.put("value", value);
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("setting_changed", telemetryPayload);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    private void updateSelfieSensitivityLabel(float ratio) {
        String label = getString(R.string.live_camera_selfie_sensitivity,
                String.format(Locale.US, "%.1f", ratio));
        tvGbxCartLiveCameraSelfieSensitivity.setText(label);
        sbGbxCartLiveCameraSelfieSensitivity.setContentDescription(label);
    }

    private void updateLiveEffect() {
        int checked = liveEffectMode.getCheckedRadioButtonId();
        LiveEffect.Mode mode = checked == R.id.liveEffectFade ? LiveEffect.Mode.FADE
                : checked == R.id.liveEffectTrail ? LiveEffect.Mode.TRAIL
                : checked == R.id.liveEffectLuma ? LiveEffect.Mode.LUMA : LiveEffect.Mode.NONE;
        int strength = liveEffectStrength.getProgress();
        liveEffectStrength.setEnabled(mode == LiveEffect.Mode.TRAIL);
        liveEffectStrengthLabel.setText(getString(R.string.live_effect_strength, strength));
        if (liveEffect.mode != mode || liveEffect.strength != strength) {
            liveEffect = new LiveEffect(mode, strength);
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("mode", mode.name().toLowerCase(Locale.ROOT));
                telemetryPayload.put("strength", strength);
            } catch (JSONException ignored) {
            }
            Telemetry.record("live_effect_changed", telemetryPayload);
        }
        // The effect mode is deliberately not persisted: sessions start on None.
        livePreferences.values().edit().putInt("strength", strength).apply();
    }


    private GBxCartCommands.LiveCameraSettings createGbxCartLiveCameraSettingsFromControls() {
        int exposure;
        if (cbGbxCartLiveCameraExposureSnap.isChecked()) {
            exposure = GBxCartCommands.GB_PHOTO_EXPOSURE_MICROSECONDS[Math.min(sbGbxCartLiveCameraExposure.getProgress(), GBxCartCommands.GB_PHOTO_EXPOSURE_MICROSECONDS.length - 1)];
        } else {
            exposure = (sbGbxCartLiveCameraExposure.getProgress() + 0x10) << 4;
        }
        int voltage = GBxCartCommands.MIN_VOLTAGE_OUT_MILLIVOLTS + (sbGbxCartLiveCameraVoltage.getProgress() * GBxCartCommands.VOLTAGE_OUT_STEP_MILLIVOLTS);
        return new GBxCartCommands.LiveCameraSettings(
                exposure,
                sbGbxCartLiveCameraGain.getProgress(),
                voltage,
                spLiveCameraEdge.getSelectedItemPosition(),
                true,
                0,
                3,
                1,
                false,
                sbGbxCartLiveCameraContrast.getProgress() + GBxCartCommands.MIN_CONTRAST_LEVEL,
                spLiveCameraDither.getSelectedItemPosition(),
                cbGbxCartLiveCameraDitherHigh.isChecked()).constrain();
    }

    private void updateGbxCartLiveCameraControlsFromSettings(GBxCartCommands.LiveCameraSettings settings) {
        updatingGbxCartLiveCameraControls = true;
        GBxCartCommands.LiveCameraSettings constrained = settings.constrain();
        boolean snap = cbGbxCartLiveCameraExposureSnap.isChecked();
        int exposureMax = snap ? GBxCartCommands.GB_PHOTO_EXPOSURE_MICROSECONDS.length - 1 : ((GBxCartCommands.MAX_EXPOSURE_MICROSECONDS >> 4) - 0x10);
        int exposureProgress = snap ? GBxCartCommands.getGbPhotoExposureIndex(constrained.exposureMicroseconds) : ((constrained.exposureMicroseconds >> 4) - 0x10);
        sbGbxCartLiveCameraExposure.setMax(exposureMax);
        sbGbxCartLiveCameraExposure.setProgress(exposureProgress);
        sbLiveCameraExposureQuick.setMax(exposureMax);
        sbLiveCameraExposureQuick.setProgress(exposureProgress);
        sbGbxCartLiveCameraGain.setProgress(constrained.gainIndex);
        sbGbxCartLiveCameraVoltage.setProgress((constrained.voltageOutMillivolts - GBxCartCommands.MIN_VOLTAGE_OUT_MILLIVOLTS) / GBxCartCommands.VOLTAGE_OUT_STEP_MILLIVOLTS);
        spLiveCameraEdge.setSelection(constrained.edgeOperation);
        sbGbxCartLiveCameraContrast.setProgress(constrained.contrastLevel - GBxCartCommands.MIN_CONTRAST_LEVEL);
        spLiveCameraDither.setSelection(constrained.ditherPattern);
        cbGbxCartLiveCameraDitherHigh.setChecked(constrained.ditherHighLight);
        updatingGbxCartLiveCameraControls = false;
        updateGbxCartLiveCameraLabels(constrained);
        updateGbxCartLiveCameraManualEnabled();
    }

    private void updateGbxCartLiveCameraLabels(GBxCartCommands.LiveCameraSettings settings) {
        GBxCartCommands.LiveCameraSettings constrained = settings.constrain();
        String exposureLabel = getString(R.string.live_camera_exposure, LiveExposureFormat.format(constrained.exposureMicroseconds));
        tvGbxCartLiveCameraExposure.setText(exposureLabel);
        if (tvLiveCameraExposureQuick != null) {
            tvLiveCameraExposureQuick.setText(exposureLabel);
        }
        tvGbxCartLiveCameraGain.setText(getString(R.string.live_camera_gain, GBxCartCommands.getGainLabel(constrained.gainIndex)));
        tvGbxCartLiveCameraVoltage.setText(getString(R.string.live_camera_voltage, constrained.voltageOutMillivolts));
        tvGbxCartLiveCameraContrast.setText(getString(R.string.live_camera_contrast, constrained.contrastLevel));
    }

    private void setGbxCartLiveCameraAuto(boolean on) {
        synchronized (this) {
            gbxCartLiveCameraAuto = on;
        }
        cbGbxCartLiveCameraAuto.setChecked(on);
        livePreferences.values().edit().putBoolean("auto", on).apply();
        updateGbxCartLiveCameraManualEnabled();
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("enabled", on);
        } catch (JSONException ignored) {
        }
        Telemetry.record("auto_exposure_toggled", telemetryPayload);
    }

    private void updateGbxCartLiveCameraManualEnabled() {
        boolean enabled = !cbGbxCartLiveCameraAuto.isChecked();
        if (btnGbxCartLiveAuto != null) {
            btnGbxCartLiveAuto.setAlpha(enabled ? 0.45f : 1f);
            btnGbxCartLiveAuto.setContentDescription(getString(enabled
                    ? R.string.live_camera_auto_off : R.string.live_camera_auto_on));
        }
        // Owner's decision: while auto runs, the persistent exposure slider
        // and its label are HIDDEN (not merely disabled) — the row comes back
        // the moment auto is turned off. The settings-sheet exposure seekbar
        // keeps its existing behavior: disabled but visible, so the sheet
        // still shows the exposure the auto loop computes.
        if (liveExposureQuickRow != null) {
            liveExposureQuickRow.setVisibility(enabled ? View.VISIBLE : View.GONE);
        }
        cbGbxCartLiveCameraExposureSnap.setEnabled(enabled);
        sbGbxCartLiveCameraExposure.setEnabled(enabled);
        sbLiveCameraExposureQuick.setEnabled(enabled);
        sbGbxCartLiveCameraGain.setEnabled(enabled);
        sbGbxCartLiveCameraVoltage.setEnabled(enabled);
        spLiveCameraEdge.setEnabled(enabled);
        sbGbxCartLiveCameraContrast.setEnabled(enabled);
        spLiveCameraDither.setEnabled(enabled);
        cbGbxCartLiveCameraDitherHigh.setEnabled(enabled);
    }

    /** Maps a profile onto the 12 live-camera sensor fields. */
    private GBxCartCommands.LiveCameraSettings liveCameraSettingsFromProfile(LiveCameraProfile profile) {
        return new GBxCartCommands.LiveCameraSettings(
                profile.exposureMicroseconds, profile.gainIndex, profile.voltageOutMillivolts,
                profile.edgeOperation, profile.edgeExclusive, profile.edgeRatioIndex,
                profile.voltageReferenceIndex, profile.zeroPointIndex, profile.invertOutput,
                profile.contrastLevel, profile.ditherPattern, profile.ditherHighLight).constrain();
    }

    private LiveEffect.Mode liveEffectModeFromOrdinal(int ordinal) {
        switch (ordinal) {
            case 1:
                return LiveEffect.Mode.FADE;
            case 2:
                return LiveEffect.Mode.TRAIL;
            case 3:
                return LiveEffect.Mode.LUMA;
            default:
                return LiveEffect.Mode.NONE;
        }
    }

    /**
     * Applies a profile to the live-camera state and preferences without
     * touching any view: used at load time, before the controls exist.
     */
    private void applyProfileState(LiveCameraProfile profile) {
        synchronized (this) {
            gbxCartLiveCameraSettings = liveCameraSettingsFromProfile(profile);
            gbxCartLiveCameraAuto = profile.autoEnabled;
        }
        // Owner's decision: a profile carries its temporal effect mode, an
        // assumed exception to the "effect mode is per-session" rule.
        liveEffect = new LiveEffect(liveEffectModeFromOrdinal(profile.effectModeOrdinal),
                profile.effectStrength);
        livePreferences.saveSensor(gbxCartLiveCameraSettings);
        livePreferences.values().edit()
                .putBoolean("auto", profile.autoEnabled)
                .putBoolean("snap", profile.snap)
                .apply();
        applyProfilePalette(profile.paletteId);
    }

    /**
     * Applies a profile immediately during the live session, following the
     * "Restore default preset" refresh pattern (synchronized state swap, then
     * control refresh). The capture loop only re-sends registers that actually
     * changed (GBxCartCommands.captureLiveCameraFrame compares against the
     * previous registers), so a hot profile switch costs nothing when the
     * values are identical.
     */
    private void applyProfile(LiveCameraProfile profile) {
        synchronized (this) {
            gbxCartLiveCameraAuto = profile.autoEnabled;
            gbxCartLiveCameraSettings = liveCameraSettingsFromProfile(profile);
        }
        liveEffect = new LiveEffect(liveEffectModeFromOrdinal(profile.effectModeOrdinal),
                profile.effectStrength);
        livePreferences.saveSensor(gbxCartLiveCameraSettings);
        livePreferences.values().edit()
                .putBoolean("auto", profile.autoEnabled)
                .putBoolean("snap", profile.snap)
                .apply();
        // Refresh the controls like the default-preset handler does.
        cbGbxCartLiveCameraAuto.setChecked(profile.autoEnabled);
        cbGbxCartLiveCameraExposureSnap.setChecked(profile.snap);
        // Strength first: a mode change fires updateLiveEffect() through the
        // radio listener, which must read the new strength from the seekbar.
        liveEffectStrength.setProgress(profile.effectStrength);
        liveEffectMode.check(profile.effectModeOrdinal == 1 ? R.id.liveEffectFade
                : profile.effectModeOrdinal == 2 ? R.id.liveEffectTrail
                : profile.effectModeOrdinal == 3 ? R.id.liveEffectLuma : R.id.liveEffectNone);
        applyProfilePalette(profile.paletteId);
        updateGbxCartLiveCameraControlsFromSettings(gbxCartLiveCameraSettings);
        updateGbxCartLiveCameraManualEnabled();
    }

    /**
     * Persists and resolves the profile palette. The id always replaces the
     * "palette" preference (the live session resolves it at start, through the
     * same path as a palette picked in the carousel); the in-memory palette is
     * refreshed only when the palette list already contains the id.
     */
    private void applyProfilePalette(String paletteId) {
        livePreferences.values().edit().putString("palette", paletteId).apply();
        GbcPalette palette = Utils.hashPalettes.get(paletteId);
        if (palette != null) {
            try {
                livePalette = new GBxCartCommands.LivePalette(
                        palette.getPaletteId(), palette.getPaletteColorsInt());
            } catch (Exception e) {
                Log.e("UsbSerial", "Invalid live palette " + paletteId, e);
            }
        }
    }

    /**
     * Scene-profile selector (owner's UX decision): a compact magnetic
     * carousel at the top of the live view replaces the "Profiles" button
     * and its dialog. Built-ins first, then customs, in store order; the
     * strip centers the selected profile (Neutral when nothing is selected,
     * without applying it: the first launch keeps the profile-less
     * behaviour). Only the settle of the magnetic snap applies a profile,
     * through the same applyProfile path the dialog used.
     */
    private void setupSceneProfileSelector(View view) {
        SceneProfileCarouselView carousel = view.findViewById(R.id.liveSceneProfileCarousel);
        List<SceneProfileCarouselView.SceneItem> items = new ArrayList<>();
        for (String builtinId : LiveCameraProfileStore.builtinIds()) {
            String name = liveCameraProfileStore.getBuiltinName(builtinId);
            if (name != null) {
                items.add(new SceneProfileCarouselView.SceneItem(builtinId, name, true));
            }
        }
        for (LiveCameraProfileStore.CustomEntry entry : liveCameraProfileStore.getCustoms()) {
            items.add(new SceneProfileCarouselView.SceneItem(entry.id, entry.profile.name, false));
        }
        carousel.setProfiles(items, selectedProfileId, new SceneProfileCarouselView.OnSceneProfileListener() {
            @Override
            public void onProfileSettled(String profileId) {
                applySceneProfile(profileId);
            }

            @Override
            public void onEditRequested() {
                // The strip's trailing edit button opens the profile manager
                // page (creation, edit, rename, duplicate, delete moved there).
                NavHostFragment.findNavController(UsbSerialFragment.this)
                        .navigate(R.id.nav_profile_manager);
            }
        });
    }

    /**
     * Applies the profile the magnetic selector settled on: the exact path
     * the removed picker dialog used (selection persistence, applyProfile,
     * camera_profile_applied telemetry with the same payload, toast).
     */
    private void applySceneProfile(String profileId) {
        if (profileId == null || profileId.equals(selectedProfileId)) {
            return;
        }
        String currentPaletteId = livePreferences.values().getString("palette", "bw");
        LiveCameraProfile profile = LiveCameraProfileStore.isBuiltinId(profileId)
                ? liveCameraProfileStore.getBuiltin(profileId, currentPaletteId)
                : liveCameraProfileStore.getCustom(profileId);
        if (profile == null) {
            return;
        }
        selectedProfileId = profileId;
        liveCameraProfileStore.setSelectedId(profileId);
        applyProfile(profile);
        JSONObject telemetryPayload = new JSONObject();
        try {
            telemetryPayload.put("id", profileId);
            telemetryPayload.put("name", profile.name.length() > 60
                    ? profile.name.substring(0, 60) : profile.name);
            telemetryPayload.put("builtin",
                    LiveCameraProfileStore.isBuiltinId(profileId));
        } catch (JSONException ignored) {
        }
        Telemetry.record("camera_profile_applied", telemetryPayload);
        toast(requireContext(), getString(R.string.live_camera_profile_applied, profile.name));
    }

    /** Name of the selected profile for photo tagging, or null when none applies.
     * Built-in names are localized; the persisted selection stays by id. */
    private String selectedProfileName() {
        if (selectedProfileId == null) {
            return null;
        }
        if (LiveCameraProfileStore.isBuiltinId(selectedProfileId)) {
            return liveCameraProfileStore.getBuiltinName(selectedProfileId);
        }
        LiveCameraProfile custom = liveCameraProfileStore.getCustom(selectedProfileId);
        return custom != null ? custom.name : null;
    }

    private void saveLastGbxCartLiveCameraFrame() {
        if (lastGbxCartLiveCameraFrame == null || lastFramePalette == null) {
            toast(getContext(), getString(R.string.live_camera_no_frame_to_save));
            return;
        }
        saveLiveCameraPhoto(lastGbxCartLiveCameraFrame, lastFramePalette, null, 0L);
    }

    private void saveLiveCameraPhoto(byte[] sourceFrame, GBxCartCommands.LivePalette palette,
                                     PanoramaFrame panoramaFrame, long captureTimestampNanos) {
        if (sourceFrame == null || palette == null) {
            if (panoramaFrame != null && panoramaController != null) {
                panoramaPhotoSaving = false;
                panoramaController.onFrameSaveFailed(panoramaFrame.getFrameId(), "Captured frame data is unavailable");
            }
            return;
        }
        if (btnSaveGbxCartLiveCameraFrame != null) btnSaveGbxCartLiveCameraFrame.setEnabled(false);
        new AppTask<Void, Void, SaveImageAsyncTask>() {
            @Override
            protected SaveImageAsyncTask doInBackground(Void... params) {
                try {
                    // Live photos store the bare 128x112 sensor frame without
                    // a border; decoders scale it to the 160x144 frame for
                    // display instead of showing black bars.
                    byte[] frame = Arrays.copyOf(sourceFrame, sourceFrame.length);
                    GbcImage gbcImage = new GbcImage();
                    gbcImage.setPaletteId(palette.id);
                    // Profile tagging: GalleryUtils.writeMetadataComment renders
                    // unknown metadata keys as-is, so the Exif user comment of an
                    // exported photo shows "profile: <name>" (or "profile: none").
                    LinkedHashMap imageMetadata = gbcImage.getImageMetadata();
                    if (imageMetadata == null) {
                        imageMetadata = new LinkedHashMap();
                    }
                    String profileName = selectedProfileName();
                    imageMetadata.put("profile", profileName == null ? "none" : profileName);
                    gbcImage.setImageMetadata(imageMetadata);
                    gbcImage.setImageBytes(frame);
                    String hashHex = Utils.bytesToHex(MessageDigest.getInstance("SHA-256").digest(frame));
                    if (gbxCartLiveCameraHashExists(hashHex, new ArrayList<>())) {
                        hashHex = createGbxCartLiveCameraDuplicateHash(hashHex, new ArrayList<>());
                        gbcImage.addTag(FILTER_DUPLICATED);
                    }
                    gbcImage.setHashCode(hashHex);
                    Context appContext = getContext();
                    final Context context = panoramaAppContext == null
                            ? (appContext == null ? null : appContext.getApplicationContext()) : panoramaAppContext;
                    if (context == null) throw new IOException("Fragment is not attached; cannot save the photo");
                    CaptureSessionManager.CaptureSession activeSession = CaptureSessionManager.active(context);
                    String basePhotoName = "GBxCart Live Camera " + System.currentTimeMillis();
                    gbcImage.setName(activeSession == null ? basePhotoName : activeSession.prefixFileName(basePhotoName));
                    if (activeSession != null) {
                        for (String tag : activeSession.getTags()) gbcImage.addTag(tag);
                    }
                    List<GbcImage> images = new ArrayList<>();
                    images.add(gbcImage);
                    List<Bitmap> bitmaps = new ArrayList<>();
                    boolean borderlessFrame = Utils.isBorderlessGbcImageBytes(frame);
                    ImageCodec imageCodec = new ImageCodec(
                            borderlessFrame ? Utils.GB_CAMERA_CORE_IMAGE_WIDTH : Utils.GB_CAMERA_IMAGE_WIDTH,
                            borderlessFrame ? Utils.GB_CAMERA_CORE_IMAGE_HEIGHT : Utils.GB_CAMERA_IMAGE_HEIGHT);
                    bitmaps.add(imageCodec.decodeWithPalette(palette.getColors(), frame, false));
                    return new SaveImageAsyncTask(images, bitmaps, context,
                            null, 0, null, null, true) {

                        @Override
                        protected void onPostExecute(Void result) {
                            super.onPostExecute(result);
                            if (btnSaveGbxCartLiveCameraFrame != null) btnSaveGbxCartLiveCameraFrame.setEnabled(true);
                            if (panoramaFrame != null) {
                                panoramaPhotoSaving = false;
                                if (panoramaController != null) panoramaController.onFrameSaved(panoramaFrame.getFrameId());
                                toast(context, context.getString(R.string.panorama_frame_saved));
                            } else {
                                // No confirmation toast: the latest-media thumbnail
                                // in the viewfinder bar is the save feedback.
                                refreshLatestMediaThumbnail();
                            }
                            updatePanoramaControls();
                        }

                        @Override
                        protected void onError(Throwable error) {
                            Log.e("UsbSerial", "Could not save live frame", error);
                            JSONObject telemetryPayload = new JSONObject();
                            try {
                                String errorMessage = error.getMessage() == null
                                        ? String.valueOf(error) : error.getMessage();
                                telemetryPayload.put("error", errorMessage.length() > 300
                                        ? errorMessage.substring(0, 300) : errorMessage);
                                telemetryPayload.put("panorama", panoramaFrame != null);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("photo_save_failed", telemetryPayload);
                            if (btnSaveGbxCartLiveCameraFrame != null) btnSaveGbxCartLiveCameraFrame.setEnabled(true);
                            if (panoramaFrame != null) {
                                panoramaPhotoSaving = false;
                                if (panoramaController != null) {
                                    panoramaController.onFrameSaveFailed(panoramaFrame.getFrameId(), error.getMessage());
                                }
                            }
                            toast(context, context.getString(R.string.live_camera_photo_error, error.getMessage()));
                            updatePanoramaControls();
                        }
                    };
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            protected void onPostExecute(SaveImageAsyncTask saveTask) {
                if (!isAdded() || saveTask == null) {
                    // Detached while preparing the frame: the panorama
                    // capture must still be finalized, otherwise
                    // panoramaPhotoSaving stays true and the controller
                    // keeps a pending frame that blocks the shutter and
                    // Finish forever.
                    if (panoramaFrame != null) {
                        panoramaPhotoSaving = false;
                        if (panoramaController != null) {
                            panoramaController.onFrameSaveFailed(panoramaFrame.getFrameId(),
                                    "The app left the camera screen while saving");
                        }
                    }
                    return;
                }
                if (panoramaFrame != null) {
                    saveTask.linkToPanoramaFrame(panoramaFrame.getFrameId(), captureTimestampNanos);
                }
                saveTask.bindToLifecycle(UsbSerialFragment.this).execute();
            }

            @Override
            protected void onError(Throwable error) {
                Log.e("UsbSerial", "Could not prepare GBxCart live frame", error);
                JSONObject telemetryPayload = new JSONObject();
                try {
                    String errorMessage = error.getMessage() == null
                            ? String.valueOf(error) : error.getMessage();
                    telemetryPayload.put("error", errorMessage.length() > 300
                            ? errorMessage.substring(0, 300) : errorMessage);
                    telemetryPayload.put("panorama", panoramaFrame != null);
                } catch (JSONException ignored) {
                }
                Telemetry.record("photo_save_failed", telemetryPayload);
                if (btnSaveGbxCartLiveCameraFrame != null) btnSaveGbxCartLiveCameraFrame.setEnabled(true);
                if (panoramaFrame != null) {
                    panoramaPhotoSaving = false;
                    if (panoramaController != null) {
                        panoramaController.onFrameSaveFailed(panoramaFrame.getFrameId(), error.getMessage());
                    }
                }
                if (isAdded()) {
                    toast(panoramaAppContext, getString(R.string.live_camera_frame_save_error, String.valueOf(error)));
                    updatePanoramaControls();
                }
            }
        }.bindToLifecycle(UsbSerialFragment.this).execute();
    }

    /**
     * Refreshes the viewfinder gallery button with a thumbnail of the newest
     * gallery media (photo or video). Purely presentational: loading happens
     * on a worker thread and a stale result is dropped via a generation
     * counter. Falls back to the gallery icon when there is no media.
     */
    private void refreshLatestMediaThumbnail() {
        if (!isAdded()) return;
        Context appContext = requireContext().getApplicationContext();
        final int generation = ++latestMediaThumbnailGeneration;
        Thread loader = new Thread(() -> {
            Drawable mediaDrawable = null;
            try {
                List<GbcImage> photos = new ArrayList<>(Utils.gbcImagesList);
                if (photos.isEmpty()) {
                    // The gallery list is only populated by the gallery screen;
                    // on a fresh start (live view auto-open) it is still empty,
                    // so fall back to the database to find the last photo.
                    // LatestMedia.pick() sorts by creation date itself.
                    photos = new ArrayList<>(StaticValues.db.imageDao().getAll());
                }
                photos.removeAll(panoramaSourceMediaIds());
                List<LiveVideoLibrary.Video> videos = LiveVideoLibrary.load(appContext);
                LatestMedia latest = LatestMedia.pick(photos, videos);
                if (latest != null) {
                    Bitmap thumbnail = latest.loadThumbnail(appContext);
                    if (thumbnail != null && !thumbnail.isRecycled()) {
                        mediaDrawable = roundedThumbnail(appContext, thumbnail);
                    }
                }
            } catch (IOException | RuntimeException error) {
                Log.w("UsbSerial", "Could not load the latest media thumbnail", error);
            }
            final Drawable loaded = mediaDrawable;
            ui(() -> {
                if (generation != latestMediaThumbnailGeneration || getView() == null) return;
                ImageView thumbnailView = getView().findViewById(R.id.btnGbxCartLiveGallery);
                if (thumbnailView == null) return;
                if (loaded != null) {
                    thumbnailView.setImageTintList(null);
                    thumbnailView.setPadding(dp(appContext, 4), dp(appContext, 4),
                            dp(appContext, 4), dp(appContext, 4));
                    thumbnailView.setImageDrawable(loaded);
                } else {
                    // No media (or it failed to decode): keep the gallery icon.
                    thumbnailView.setImageTintList(ColorStateList.valueOf(Color.WHITE));
                    thumbnailView.setPadding(dp(appContext, 12), dp(appContext, 12),
                            dp(appContext, 12), dp(appContext, 12));
                    thumbnailView.setImageResource(R.drawable.ic_gallery);
                }
            });
        }, "gbcamera-live-latest-thumb");
        loader.start();
    }

    /** Media ids of saved panorama frames that the gallery hides behind a stitched output. */
    private Set<String> panoramaSourceMediaIds() {
        try {
            Set<String> sessionsWithOutput = new HashSet<>();
            for (PanoramaSession session : StaticValues.db.panoramaSessionDao().getAllSessions()) {
                if (session.getOutputUri() != null) sessionsWithOutput.add(session.getSessionId());
            }
            Set<String> mediaIds = new HashSet<>();
            for (PanoramaFrame frame : StaticValues.db.panoramaSessionDao().getSavedMediaFrames()) {
                if (PanoramaFrame.STATUS_SAVED.equals(frame.getCaptureStatus()) && frame.getMediaId() != null
                        && sessionsWithOutput.contains(frame.getSessionId())) {
                    mediaIds.add(frame.getMediaId());
                }
            }
            return mediaIds;
        } catch (RuntimeException error) {
            Log.w("UsbSerial", "Could not read panorama frames for the latest-media thumbnail", error);
            return Collections.emptySet();
        }
    }

    /**
     * Circular thumbnail filling the round gallery button. The bitmap is
     * center-cropped to a square FIRST (GB photos are 160x144 and video
     * thumbnails are 16:9 — not square), then clipped to a circle:
     * centerCrop alone bakes the rounded corners into the bitmap's own
     * corners, which the view's crop then cuts away, leaving a square
     * image sticking out of the round button.
     */
    private static Drawable roundedThumbnail(Context context, Bitmap bitmap) {
        int size = Math.min(bitmap.getWidth(), bitmap.getHeight());
        Bitmap square = Bitmap.createBitmap(bitmap,
                (bitmap.getWidth() - size) / 2, (bitmap.getHeight() - size) / 2,
                size, size);
        RoundedBitmapDrawable drawable =
                RoundedBitmapDrawableFactory.create(context.getResources(), square);
        drawable.setAntiAlias(true);
        drawable.setCircular(true);
        return drawable;
    }

    private static int dp(Context context, int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    private String createGbxCartLiveCameraDuplicateHash(String originalHash, List<GbcImage> pendingImages) {
        return createDuplicateHash(originalHash, "-gbxcart-live-", pendingImages);
    }

    private boolean gbxCartLiveCameraHashExists(String hash, List<GbcImage> pendingImages) {
        return galleryOrPendingHashExists(hash, pendingImages);
    }

    private void startPicoGbSerialReceiving() {
        stopPicoGbSerialReceiving();
        tv.setText(getString(R.string.pico_gb_serial_contacting));
        picoGbSerialActive = true;
        picoGbSerialCaptureCount = 0;
        picoGbSerialStreamParser = new PicoGbSerialCommands.StreamParser();
        usbIoManager = new SerialInputOutputManager(port, this);
        usbIoManager.start();
        tv.setText(getString(R.string.pico_gb_serial_receiving_no_status));
    }

    private void stopPicoGbSerialReceiving() {
        picoGbSerialActive = false;
        picoGbSerialClearHandler.removeCallbacksAndMessages(null);
        if (picoGbSerialReceiveTask != null) {
            picoGbSerialReceiveTask.cancel(true);
            picoGbSerialReceiveTask = null;
        }
        if (usbIoManager != null) {
            usbIoManager.stop();
        }
    }

    private void schedulePicoGbSerialClear() {
        picoGbSerialClearHandler.removeCallbacksAndMessages(null);
        picoGbSerialClearHandler.postDelayed(() -> {
            if (!picoGbSerialActive || port == null || !port.isOpen()) {
                return;
            }
            // The write can block for the whole 1 s timeout: keep it off the
            // main thread and only touch the log view afterwards.
            final String clearedMessage = getString(R.string.pico_gb_serial_cleared);
            final String clearFailedPrefix = getString(R.string.pico_gb_serial_clear_failed);
            new AppTask<Void, Void, String>() {
                @Override
                protected String doInBackground(Void... params) {
                    try {
                        port.write("CLEAR\n".getBytes(), 1000);
                        return null;
                    } catch (Exception e) {
                        return e.toString();
                    }
                }

                @Override
                protected void onPostExecute(String error) {
                    if (error == null) {
                        tv.append("\n" + clearedMessage);
                    } else {
                        tv.append("\n" + clearFailedPrefix + error);
                    }
                }
            }.bindToLifecycle(this).execute();
        }, 500);
    }

    private void importPicoGbSerialBuffer() {
        List<GbcImage> images = new ArrayList<>();
        List<Bitmap> bitmaps = new ArrayList<>();
        if (picoGbSerialSelectedImages.isEmpty()) {
            images.addAll(finalListImages);
            bitmaps.addAll(finalListBitmaps);
        } else {
            for (int index : picoGbSerialSelectedImages) {
                if (index >= 0 && index < finalListImages.size()) {
                    images.add(finalListImages.get(index));
                    bitmaps.add(finalListBitmaps.get(index));
                }
            }
        }
        if (importPicoGbSerialImages(images, bitmaps, false, true, false)) {
            if (picoGbSerialSelectedImages.isEmpty()) {
                finalListImages.clear();
                finalListBitmaps.clear();
            } else {
                removeSelectedPicoGbSerialImages();
            }
            refreshPicoGbSerialBuffer();
        }
    }

    private boolean importPicoGbSerialImages(List<GbcImage> images, List<Bitmap> bitmaps, boolean clearImportedFromBuffer, boolean importDuplicates, boolean quiet) {
        List<GbcImage> newGbcImages = new ArrayList<>();
        List<Bitmap> newBitmaps = new ArrayList<>();
        List<String> hashes = new ArrayList<>();
        for (int i = 0; i < images.size(); i++) {
            GbcImage image = images.get(i);
            boolean alreadyAdded = false;
            for (GbcImage existingImage : Utils.gbcImagesList) {
                if (existingImage.getHashCode().equals(image.getHashCode())) {
                    alreadyAdded = true;
                    break;
                }
            }
            for (String hash : hashes) {
                if (hash.equals(image.getHashCode())) {
                    alreadyAdded = true;
                    break;
                }
            }
            if (!alreadyAdded) {
                newGbcImages.add(image);
                newBitmaps.add(bitmaps.get(i));
                hashes.add(image.getHashCode());
            } else if (importDuplicates) {
                GbcImage duplicateImage = image.clone();
                duplicateImage.setHashCode(createPicoGbSerialDuplicateHash(image.getHashCode(), newGbcImages));
                duplicateImage.setTags(new HashSet<>(image.getTags()));
                duplicateImage.addTag(FILTER_DUPLICATED);
                newGbcImages.add(duplicateImage);
                Bitmap bitmap = bitmaps.get(i);
                Bitmap.Config config = bitmap.getConfig() == null ? Bitmap.Config.ARGB_8888 : bitmap.getConfig();
                newBitmaps.add(bitmap.copy(config, true));
                hashes.add(duplicateImage.getHashCode());
            }
        }

        if (newGbcImages.isEmpty()) {
            tv.setText(getString(R.string.no_new_images));
            toast(getContext(), getString(R.string.no_new_images));
            return false;
        }

        applyPicoGbSerialImportTag(newGbcImages);

        LoadingDialog saveDialog = quiet ? null : new LoadingDialog(getContext(), getString(R.string.load_saving_images));
        if (saveDialog != null) {
            saveDialog.showDialog();
        }
        new SaveImageAsyncTask(newGbcImages, newBitmaps, getContext(), quiet ? null : tv, 0, null, saveDialog, quiet).bindToLifecycle(UsbSerialFragment.this).execute();
        if (!quiet) {
            // The quiet path is the automatic import; skip it so imports are not counted twice.
            JSONObject telemetryPayload = new JSONObject();
            try {
                telemetryPayload.put("imported", newGbcImages.size());
                telemetryPayload.put("selected_subset", !picoGbSerialSelectedImages.isEmpty());
                telemetryPayload.put("tagged", !etPicoGbSerialImportTag.getText().toString().trim().isEmpty());
            } catch (JSONException ignored) {
            }
            Telemetry.record("pico_buffer_imported", telemetryPayload);
        }
        if (clearImportedFromBuffer) {
            finalListImages.clear();
            finalListBitmaps.clear();
            refreshPicoGbSerialBuffer();
        }
        return true;
    }

    private void applyPicoGbSerialImportTag(List<GbcImage> images) {
        String tag = etPicoGbSerialImportTag.getText().toString().trim();
        if (tag.isEmpty()) {
            return;
        }
        for (GbcImage image : images) {
            image.addTag(tag);
        }
    }

    private void clearPicoGbSerialBuffer() {
        if (picoGbSerialSelectedImages.isEmpty()) {
            finalListImages.clear();
            finalListBitmaps.clear();
        } else {
            removeSelectedPicoGbSerialImages();
        }
        refreshPicoGbSerialBuffer();
    }

    private void selectAllPicoGbSerialBuffer() {
        if (!picoGbSerialSelectedImages.isEmpty()) {
            picoGbSerialSelectedImages.clear();
            refreshPicoGbSerialBuffer();
            return;
        }
        picoGbSerialSelectedImages.clear();
        for (int i = 0; i < finalListImages.size(); i++) {
            picoGbSerialSelectedImages.add(i);
        }
        refreshPicoGbSerialBuffer();
    }

    private void removeSelectedPicoGbSerialImages() {
        Collections.sort(picoGbSerialSelectedImages, Collections.reverseOrder());
        for (int index : picoGbSerialSelectedImages) {
            if (index >= 0 && index < finalListImages.size()) {
                finalListImages.remove(index);
                finalListBitmaps.remove(index);
            }
        }
        picoGbSerialSelectedImages.clear();
    }

    private void refreshPicoGbSerialBuffer() {
        for (Iterator<Integer> it = picoGbSerialSelectedImages.iterator(); it.hasNext(); ) {
            int index = it.next();
            if (index < 0 || index >= finalListImages.size()) it.remove();
        }
        boolean hasSelection = !picoGbSerialSelectedImages.isEmpty();
        if (btnImportPicoGbSerialBuffer != null) {
            btnImportPicoGbSerialBuffer.setText(hasSelection ? R.string.pico_gb_serial_import_selected : R.string.pico_gb_serial_import_buffer);
        }
        if (btnClearPicoGbSerialBuffer != null) {
            btnClearPicoGbSerialBuffer.setText(hasSelection ? R.string.pico_gb_serial_clear_selected : R.string.pico_gb_serial_clear_buffer);
        }
        if (btnSelectAllPicoGbSerialBuffer != null) {
            btnSelectAllPicoGbSerialBuffer.setText(hasSelection ? R.string.pico_gb_serial_select_none : R.string.pico_gb_serial_select_all);
        }
        if (picoGbSerialBufferAdapter == null) {
            picoGbSerialBufferAdapter = new CustomGridViewAdapterImage(getContext(), R.layout.row_items, finalListImages, finalListBitmaps, true, true, true, picoGbSerialSelectedImages, true);
            gridView.setAdapter(picoGbSerialBufferAdapter);
        } else {
            picoGbSerialBufferAdapter.notifyDataSetChanged();
        }
    }

    private boolean shouldDropPicoGbSerialDuplicate(GbcImage image) {
        if (!cbPicoGbSerialAutoDeleteDuplicates.isChecked()) {
            return false;
        }
        for (GbcImage existingImage : Utils.gbcImagesList) {
            if (existingImage.getHashCode().equals(image.getHashCode())) {
                return true;
            }
        }
        for (GbcImage bufferedImage : finalListImages) {
            if (bufferedImage.getHashCode().equals(image.getHashCode())) {
                return true;
            }
        }
        return false;
    }

    private String createPicoGbSerialDuplicateHash(String originalHash, List<GbcImage> pendingImages) {
        return createDuplicateHash(originalHash, "-dup-", pendingImages);
    }

    private boolean picoGbSerialHashExists(String hash, List<GbcImage> pendingImages) {
        return galleryOrPendingHashExists(hash, pendingImages);
    }

    /**
     * One shared implementation for the live-capture and Pico GB Serial
     * duplicate-hash helpers: appends {@code marker + n} until the hash hits
     * neither the gallery nor the session's pending images.
     */
    private String createDuplicateHash(String originalHash, String marker, List<GbcImage> pendingImages) {
        int suffix = 1;
        String candidate;
        do {
            candidate = originalHash + marker + suffix++;
        } while (galleryOrPendingHashExists(candidate, pendingImages));
        return candidate;
    }

    private boolean galleryOrPendingHashExists(String hash, List<GbcImage> pendingImages) {
        // The gallery list is mutated on the main thread (SaveImageAsyncTask):
        // iterate a snapshot so concurrent saves cannot throw mid-check
        for (GbcImage existingImage : new ArrayList<>(Utils.gbcImagesList)) {
            if (existingImage.getHashCode().equals(hash)) {
                return true;
            }
        }
        for (GbcImage pendingImage : pendingImages) {
            if (pendingImage.getHashCode().equals(hash)) {
                return true;
            }
        }
        return false;
    }

    private void detectPicNRecDevice() {
        tv.setText(getString(R.string.picnrec_detecting));
        new PicNRecCommands.DetectPicNRecAsyncTask(UsbSerialLink.wrap(port), new PicNRecCommands.DeviceInfoListener() {
            @Override
            public void onDeviceInfo(int reportedLastImageNumber) {
                picNRecReportedLastImageNumber = reportedLastImageNumber;
                picNRecEffectiveLastImageIndex = PicNRecCommands.getEffectiveLastImageIndex(reportedLastImageNumber);
                int displayLastUsableSlot = Math.max(0, picNRecEffectiveLastImageIndex);
                int defaultSlot = getPicNRecUiLastImageNumber();
                tv.setText("");
                tvPicNRecDeviceInfo.setText(getString(R.string.picnrec_device_info, displayLastUsableSlot, PicNRecCommands.MAX_SUPPORTED_IMAGE_INDEX));
                etPicNRecStart.setText(String.valueOf(PicNRecCommands.FIRST_IMAGE_SLOT));
                etPicNRecEnd.setText(String.valueOf(defaultSlot));
                setPicNRecPreviewImageNumber(defaultSlot, true);
            }

            @Override
            public void onDeviceInfoError(Exception exception) {
                tv.setText(getString(R.string.picnrec_error) + exception.toString());
            }
        }).bindToLifecycle(UsbSerialFragment.this).execute();
    }

    private boolean isPicNRecModeActive() {
        return layoutPicNRecControls != null && layoutPicNRecControls.getVisibility() == View.VISIBLE;
    }

    private void showPicNRecClearConfirmation() {
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext());
        builder.setTitle(R.string.picnrec_clear_confirm_title);
        builder.setMessage(R.string.picnrec_clear_confirm_message);
        builder.setPositiveButton(R.string.picnrec_clear_confirm_action, (dialog, which) -> clearPicNRecMemory());
        builder.setNegativeButton(R.string.cancel, (dialog, which) -> {
        });
        builder.create().show();
    }

    private void clearPicNRecMemory() {
        try {
            if (port == null || !port.isOpen()) {
                if (!ensurePicNRecConnection(PendingUsbAction.CLEAR_PICNREC)) {
                    return;
                }
            }
            btnDelSav.setEnabled(false);
            tv.setText(getString(R.string.picnrec_clearing));
            new PicNRecCommands.ClearPicNRecAsyncTask(UsbSerialLink.wrap(port), new PicNRecCommands.ClearMemoryListener() {
                @Override
                public void onCleared() {
                    btnDelSav.setEnabled(true);
                    JSONObject telemetryPayload = new JSONObject();
                    try {
                        telemetryPayload.put("success", true);
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("picnrec_memory_cleared", telemetryPayload);
                    toast(getContext(), getString(R.string.picnrec_cleared));
                    detectPicNRecDevice();
                }

                @Override
                public void onClearError(Exception exception) {
                    btnDelSav.setEnabled(true);
                    JSONObject telemetryPayload = new JSONObject();
                    try {
                        telemetryPayload.put("success", false);
                        String errorMessage = exception.toString();
                        telemetryPayload.put("error", errorMessage.length() > 200
                                ? errorMessage.substring(0, 200) : errorMessage);
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("picnrec_memory_cleared", telemetryPayload);
                    String message = getString(R.string.picnrec_clear_failed) + exception.toString();
                    tv.setText(message);
                    Toast.makeText(getContext(), message, Toast.LENGTH_LONG).show();
                }
            }).bindToLifecycle(UsbSerialFragment.this).execute();
        } catch (Exception e) {
            btnDelSav.setEnabled(true);
            String message = getString(R.string.picnrec_clear_failed) + e.toString();
            tv.setText(message);
            Toast.makeText(getContext(), message, Toast.LENGTH_LONG).show();
        }
    }

    private int parsePicNRecNumber(EditText editText) throws NumberFormatException {
        return Integer.parseInt(editText.getText().toString().trim());
    }

    private int getPicNRecUiLastImageNumber() {
        if (picNRecEffectiveLastImageIndex <= PicNRecCommands.FIRST_IMAGE_SLOT) {
            return PicNRecCommands.FIRST_IMAGE_SLOT;
        }
        return Math.max(PicNRecCommands.FIRST_IMAGE_SLOT, picNRecEffectiveLastImageIndex - 1);
    }

    private String getPicNRecRangeError() {
        int startImageNumber;
        int endImageNumber;
        try {
            startImageNumber = parsePicNRecNumber(etPicNRecStart);
            endImageNumber = parsePicNRecNumber(etPicNRecEnd);
        } catch (NumberFormatException e) {
            return getString(R.string.picnrec_range_whole_numbers);
        }

        if (startImageNumber < PicNRecCommands.FIRST_IMAGE_SLOT || startImageNumber > PicNRecCommands.MAX_SUPPORTED_IMAGE_INDEX) {
            return getString(R.string.picnrec_range_start_bounds);
        }

        if (endImageNumber < startImageNumber || endImageNumber > PicNRecCommands.MAX_SUPPORTED_IMAGE_INDEX) {
            return getString(R.string.picnrec_range_end_bounds);
        }

        if (picNRecReportedLastImageNumber >= PicNRecCommands.FIRST_IMAGE_SLOT
                && picNRecReportedLastImageNumber <= PicNRecCommands.MAX_SUPPORTED_IMAGE_INDEX
                && startImageNumber <= picNRecReportedLastImageNumber
                && endImageNumber >= picNRecReportedLastImageNumber) {
            return getString(R.string.picnrec_range_incomplete_slot) + " " + picNRecReportedLastImageNumber;
        }

        return "";
    }

    private void setPicNRecPreviewImageNumber(int imageNumber, boolean loadPreview) {
        int safeImageNumber = Math.min(Math.max(PicNRecCommands.FIRST_IMAGE_SLOT, imageNumber), PicNRecCommands.MAX_SUPPORTED_IMAGE_INDEX);
        if (safeImageNumber == picNRecReportedLastImageNumber) {
            if (imageNumber > picNRecPreviewImageNumber && safeImageNumber < PicNRecCommands.MAX_SUPPORTED_IMAGE_INDEX) {
                safeImageNumber++;
            } else if (safeImageNumber > PicNRecCommands.FIRST_IMAGE_SLOT) {
                safeImageNumber--;
            } else {
                safeImageNumber++;
            }
        }
        picNRecPreviewImageNumber = safeImageNumber;
        sbPicNRecPreview.setProgress(picNRecPreviewImageNumber - PicNRecCommands.FIRST_IMAGE_SLOT);
        tvPicNRecPreviewStatus.setText(getString(R.string.picnrec_preview_slot) + " " + picNRecPreviewImageNumber);
        if (loadPreview) {
            previewPicNRecImage();
        }
    }

    private void previewPicNRecImage() {
        try {
            if (port == null || !port.isOpen()) {
                connectPicNRecSerial();
            }
            if (picNRecPreviewImageNumber == picNRecReportedLastImageNumber) {
                tvPicNRecPreviewStatus.setText(getString(R.string.picnrec_range_incomplete_slot) + " " + picNRecReportedLastImageNumber);
                return;
            }
            new PicNRecCommands.PreviewPicNRecAsyncTask(UsbSerialLink.wrap(port), getContext(), picNRecPreviewImageNumber, ivPicNRecPreview, tvPicNRecPreviewStatus).bindToLifecycle(UsbSerialFragment.this).execute();
        } catch (Exception e) {
            tvPicNRecPreviewStatus.setText(getString(R.string.picnrec_preview_failed) + e.toString());
        }
    }

    private static class DecodedRoll {
        final List<GbcImage> images;
        final List<Bitmap> bitmaps;
        final List<Bitmap> deletedMarked = new ArrayList<>();
        final int lastSeenIndex;

        DecodedRoll(File file, byte[] bytes, boolean photoRoll, Utils.SAVE_TYPE_INT_JP_HK saveType) {
            if (bytes.length != 128 * 1024 || !(photoRoll ? hasPhotoRollMagic(bytes) : magicIsReal(bytes))) {
                throw new IllegalArgumentException("Invalid save: " + file.getName());
            }
            int[] deletedCount = new int[1];
            SaveImageExtractor extractor = new SaveImageExtractor(new IndexedPalette(IndexedPalette.EVEN_DIST_PALETTE));
            LinkedHashMap<GbcImage, Bitmap> decoded = extractor.extractGbcImages(bytes, file.getName(), 0, saveType, deletedCount);
            images = new ArrayList<>(decoded.keySet());
            bitmaps = new ArrayList<>(decoded.values());
            lastSeenIndex = images.size() - deletedCount[0] - 1;
            if (lastSeenIndex < 0 || images.contains(null) || bitmaps.contains(null)) {
                throw new IllegalStateException("Could not decode save: " + file.getName());
            }
            Paint paint = new Paint();
            paint.setColor(Color.RED);
            paint.setStrokeWidth(2);
            for (Bitmap bitmap : bitmaps.subList(lastSeenIndex + 1, bitmaps.size())) {
                Bitmap copy = bitmap.copy(bitmap.getConfig(), true);
                if (copy == null) {
                    throw new IllegalStateException("Could not copy deleted image from " + file.getName());
                }
                new Canvas(copy).drawLine(160, 0, 0, 144, paint);
                deletedMarked.add(copy);
            }
        }
    }

    public static void readRomSavs() {
        List<File> files = new ArrayList<>(fullRomFileList);
        tv.append(tv.getContext().getString(R.string.sav_parts) + files.size());
        readSaveBatch(files, new ArrayList<>(fullRomFileBytes), true);
    }

    public static void readRamSave(File file, byte[] bytes) {
        readSaveBatch(Collections.singletonList(file), Collections.singletonList(bytes), false);
    }

    private static void readSaveBatch(List<File> files, List<byte[]> bytes, boolean photoRoll) {
        final int generation = ++extractionGeneration;
        final TextView output = tv;
        final Utils.SAVE_TYPE_INT_JP_HK saveType = saveTypeIntJpHk;
        final boolean includeLastSeen = cbLastSeen.isChecked();
        final boolean includeDeleted = cbDeleted.isChecked();
        btnAddImages.setVisibility(View.GONE);
        layoutCb.setVisibility(View.GONE);
        new AppTask<Void, Void, List<DecodedRoll>>() {
            @Override
            protected List<DecodedRoll> doInBackground(Void... unused) {
                List<DecodedRoll> rolls = new ArrayList<>();
                for (int i = 0; i < files.size(); i++) {
                    rolls.add(new DecodedRoll(files.get(i), bytes.get(i), photoRoll, saveType));
                }
                return rolls;
            }

            @Override
            protected void onPostExecute(List<DecodedRoll> rolls) {
                if (generation != extractionGeneration || tv != output) {
                    List<GbcImage> images = new ArrayList<>();
                    List<Bitmap> bitmaps = new ArrayList<>();
                    for (DecodedRoll roll : rolls) {
                        images.addAll(roll.images.subList(0, roll.lastSeenIndex));
                        bitmaps.addAll(roll.bitmaps.subList(0, roll.lastSeenIndex));
                        if (includeLastSeen) {
                            images.add(roll.images.get(roll.lastSeenIndex));
                            bitmaps.add(roll.bitmaps.get(roll.lastSeenIndex));
                        }
                        if (includeDeleted) {
                            images.addAll(roll.images.subList(roll.lastSeenIndex + 1, roll.images.size()));
                            bitmaps.addAll(roll.bitmaps.subList(roll.lastSeenIndex + 1, roll.bitmaps.size()));
                        }
                    }
                    // The fragment's view is gone (generation moved on):
                    // keep the upload alive but hand the sync manager the
                    // application context, not the dead activity.
                    GoogleDriveSyncManager.uploadExtraction(
                            output.getContext().getApplicationContext(), files, images, bitmaps);
                    return;
                }
                listActiveImages.clear();
                listActiveBitmaps.clear();
                listDeletedImages.clear();
                listDeletedBitmaps.clear();
                listDeletedBitmapsRedStroke.clear();
                finalListImages.clear();
                finalListBitmaps.clear();
                lastSeenImage.clear();
                lastSeenBitmap.clear();
                for (int i = 0; i < rolls.size(); i++) {
                    DecodedRoll roll = rolls.get(i);
                    int index = roll.lastSeenIndex;
                    listActiveImages.add(new ArrayList<>(roll.images.subList(0, index)));
                    listActiveBitmaps.add(new ArrayList<>(roll.bitmaps.subList(0, index)));
                    lastSeenImage.add(roll.images.get(index));
                    lastSeenBitmap.add(roll.bitmaps.get(index));
                    listDeletedImages.add(new ArrayList<>(roll.images.subList(index + 1, roll.images.size())));
                    listDeletedBitmaps.add(new ArrayList<>(roll.bitmaps.subList(index + 1, roll.bitmaps.size())));
                    listDeletedBitmapsRedStroke.add(roll.deletedMarked);
                    latestFile = files.get(i);
                    if (photoRoll) {
                        output.append("\n" + output.getContext().getString(R.string.photo_slot_images,
                                files.get(i).getName(), index));
                    }
                }
                btnAddImages.setVisibility(files.isEmpty() ? View.GONE : View.VISIBLE);
                btnDelSav.setVisibility(View.VISIBLE);
                layoutCb.setVisibility(View.VISIBLE);
                showImages(cbLastSeen, cbDeleted);
                JSONObject telemetryPayload = new JSONObject();
                try {
                    telemetryPayload.put("source", photoRoll ? "photo_rom" : "cart_ram");
                    telemetryPayload.put("image_count", finalListImages.size());
                    telemetryPayload.put("file_count", files.size());
                } catch (JSONException ignored) {
                }
                Telemetry.record("cart_photos_fetched", telemetryPayload);
                uploadCurrentExtraction(files);
            }

            @Override
            protected void onError(Throwable error) {
                Log.e("UsbSerial", "Could not extract saves", error);
                if (generation == extractionGeneration && tv == output) {
                    output.append("\nError: " + error);
                }
                toast(output.getContext(), "Error: " + error.getMessage());
            }
        }.execute();
    }

    public static void uploadCurrentExtraction(List<File> saveFiles) {
        if (tv == null || (finalListImages.isEmpty() && (saveFiles == null || saveFiles.isEmpty()))) {
            return;
        }
        GoogleDriveSyncManager.uploadExtraction(
                tv.getContext(), saveFiles, new ArrayList<>(finalListImages), new ArrayList<>(finalListBitmaps));
    }

    private void completeReadRomName() {
        tv.setText(R.string.gbflash_rom_diagnostic);
        new AppTask<Void, String, String>() {
            @Override
            protected String doInBackground(Void... voids) {
                if (port == null || !port.isOpen()) {
                    throw new IllegalStateException("GBFlash serial port is not open");
                }

                try {
                    publishProgress("1/5 Powering cartridge off...");
                    if (!GBxCartCommands.powerOff(UsbSerialLink.wrap(port), getContext())) {
                        throw new IllegalStateException("GBFlash did not acknowledge power off");
                    }
                    Thread.sleep(100);

                    publishProgress("2/5 Configuring DMG mode and 5V...");
                    if (!GBxCartCommands.setCartType(UsbSerialLink.wrap(port), getContext())) {
                        throw new IllegalStateException("GBFlash did not acknowledge cartridge mode setup");
                    }
                    Thread.sleep(100);

                    publishProgress("3/5 Powering cartridge on...");
                    if (!GBxCartCommands.powerOn(UsbSerialLink.wrap(port), getContext())) {
                        throw new IllegalStateException("GBFlash did not acknowledge power on");
                    }
                    Thread.sleep(100);

                    publishProgress("4/5 Reading cartridge title...");
                    String detectedName = GBxCartCommands.ReadRomName(UsbSerialLink.wrap(port), getContext());
                    if (detectedName == null || detectedName.isEmpty()) {
                        throw new IllegalStateException("ROM title read failed; see protocol diagnostics above");
                    }
                    romName = detectedName;
                    DiagnosticSession.setCartridgeTitle(detectedName.trim());
                    return detectedName;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("ROM detection was interrupted", e);
                } finally {
                    publishProgress("5/5 Powering cartridge off...");
                    GBxCartCommands.powerOff(UsbSerialLink.wrap(port), getContext());
                }
            }

            @Override
            protected void onProgressUpdate(String... values) {
                tv.append("\n" + values[0]);
            }

            @Override
            protected void onPostExecute(String name) {
                tv.append("\n" + getString(R.string.rom_name) + romName);
                if (romName.startsWith("PHOTO")) {
                    btnFullRom.setVisibility(View.VISIBLE);
                    isPhotoSave = true;
                } else {
                    btnFullRom.setVisibility(View.GONE);
                    isPhotoSave = false;
                }

                //Select the spinner value if HK or JP
                if (romName.trim().equals("POCKETCAMERA")){
                    spSaveType.setSelection(saveTypes.indexOf("Japanese"));
                } else if (romName.trim().equals("POCKETCAMERA_SN")){
                    spSaveType.setSelection(saveTypes.indexOf("Hello Kitty"));
                }
                JSONObject telemetryPayload = new JSONObject();
                try {
                    telemetryPayload.put("photo_cart", isPhotoSave);
                    telemetryPayload.put("jp_variant", saveTypeIntJpHk != Utils.SAVE_TYPE_INT_JP_HK.INT);
                } catch (JSONException ignored) {
                }
                Telemetry.record("cart_read", telemetryPayload);
            }

            @Override
            protected void onError(Throwable throwable) {
                Log.e("UsbSerial", "ROM detection failed", throwable);
                DiagnosticSession.setCartridgeTitle(null);
                DiagnosticSession.recordException("Cartridge title read", throwable);
                tv.append("\nERROR: " + throwable);
                toast(getContext(), getString(R.string.toast_rom_detection_failed, throwable.getMessage()));
                romName = "";
                btnFullRom.setVisibility(View.GONE);
                isPhotoSave = false;
            }
        }.bindToLifecycle(UsbSerialFragment.this).execute();
    }

    private void fullRomDump() {
        tv.setText("");
        tv.append(getString(R.string.dumping_rom_wait));
        fullRomFileList.clear();
        fullRomFileBytes.clear();
        new AppTask<Void, Void, Void>() {
            @Override
            protected Void doInBackground(Void... unused) {
                try {
                    if (!GBxCartCommands.powerOff(UsbSerialLink.wrap(port), getContext())) {
                        throw new IllegalStateException("Could not power off cartridge");
                    }
                    Thread.sleep(100);
                    if (!GBxCartCommands.setCartType(UsbSerialLink.wrap(port), getContext())) {
                        throw new IllegalStateException("Could not configure cartridge");
                    }
                    Thread.sleep(100);
                    if (!GBxCartCommands.powerOn(UsbSerialLink.wrap(port), getContext())) {
                        throw new IllegalStateException("Could not power on cartridge");
                    }
                    Thread.sleep(100);
                    return null;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("PHOTO! ROM initialization interrupted", e);
                }
            }

            @Override
            protected void onPostExecute(Void unused) {
                // Same listener wiring as the RAM dump: the protocol layer
                // reports text, the fragment owns the view it lands on.
                new GBxCartCommands.ReadPHOTORomAsyncTask(UsbSerialLink.wrap(port), getContext(), new GBxCartCommands.ProgressListener() {
                    @Override
                    public void onStatus(String message) {
                        tv.setText(message);
                    }

                    @Override
                    public void onMessage(String message) {
                        tv.append(message);
                    }
                }, fullRomFileList, fullRomFileBytes).bindToLifecycle(UsbSerialFragment.this).execute();
            }

            @Override
            protected void onError(Throwable error) {
                Log.e("UsbSerial", "PHOTO! ROM initialization failed", error);
                GBxCartCommands.powerOff(UsbSerialLink.wrap(port), getContext());
                tv.append("\nPHOTO! ROM: " + error.getMessage());
            }
        }.bindToLifecycle(UsbSerialFragment.this).execute();
    }

    private void completeRamDump() {
        // The protocol layer reports progress through the listener; the
        // fragment owns the view it lands on (same setText/append semantics).
        GBxCartCommands.ProgressListener ramProgress = new GBxCartCommands.ProgressListener() {
            @Override
            public void onStatus(String message) {
                tv.setText(message);
            }

            @Override
            public void onMessage(String message) {
                tv.append(message);
            }
        };
        new GBxCartCommands.ReadRamAsyncTask(UsbSerialLink.wrap(port), getContext(), ramProgress, latestFile).bindToLifecycle(UsbSerialFragment.this).execute();
    }

    //Refactor
    public static void showImages(CheckBox showLastSeen, CheckBox showDeleted) {
        List<Bitmap> bitmapsAdapterList = new ArrayList<>();
        finalListImages.clear();
        finalListBitmaps.clear();
        if (!showLastSeen.isChecked() && !showDeleted.isChecked()) {
            for (List<GbcImage> gbcImageList : listActiveImages) {
                finalListImages.addAll(gbcImageList);
            }
            for (List<Bitmap> bitmapList : listActiveBitmaps) {
                finalListBitmaps.addAll(bitmapList);
            }

            bitmapsAdapterList = new ArrayList<>(finalListBitmaps);

        } else if (showLastSeen.isChecked() && !showDeleted.isChecked()) {
            for (int i = 0; i < listActiveImages.size(); i++) {
                finalListImages.addAll(listActiveImages.get(i));
                finalListImages.add(lastSeenImage.get(i));
            }
            for (int i = 0; i < listActiveBitmaps.size(); i++) {
                finalListBitmaps.addAll(listActiveBitmaps.get(i));
                finalListBitmaps.add(lastSeenBitmap.get(i));
            }
            bitmapsAdapterList = new ArrayList<>(finalListBitmaps);

        } else if (!showLastSeen.isChecked() && showDeleted.isChecked()) {
            for (int i = 0; i < listActiveImages.size(); i++) {
                finalListImages.addAll(listActiveImages.get(i));
                finalListImages.addAll(listDeletedImages.get(i));
            }
            for (int i = 0; i < listActiveBitmaps.size(); i++) {
                finalListBitmaps.addAll(listActiveBitmaps.get(i));
                bitmapsAdapterList.addAll(listActiveBitmaps.get(i));
                finalListBitmaps.addAll(listDeletedBitmaps.get(i));
                bitmapsAdapterList.addAll(listDeletedBitmapsRedStroke.get(i));

            }
        } else if (showLastSeen.isChecked() && showDeleted.isChecked()) {
            for (int i = 0; i < listActiveImages.size(); i++) {
                finalListImages.addAll(listActiveImages.get(i));
                finalListImages.add(lastSeenImage.get(i));
                finalListImages.addAll(listDeletedImages.get(i));

            }
            for (int i = 0; i < listActiveBitmaps.size(); i++) {
                finalListBitmaps.addAll(listActiveBitmaps.get(i));
                bitmapsAdapterList.addAll(listActiveBitmaps.get(i));

                finalListBitmaps.add(lastSeenBitmap.get(i));
                bitmapsAdapterList.add(lastSeenBitmap.get(i));

                finalListBitmaps.addAll(listDeletedBitmaps.get(i));
                bitmapsAdapterList.addAll(listDeletedBitmapsRedStroke.get(i));
            }
        }
        gridView.setAdapter((new CustomGridViewAdapterImage(showLastSeen.getContext(), R.layout.row_items, finalListImages, bitmapsAdapterList, true, true, false, null)));
    }

    private void saveTv() {
        String texto = tv.getText().toString();
        LocalDateTime now = null;
        DateTimeFormatter dtf = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            dtf = DateTimeFormatter.ofPattern(dateLocale+"_HH-mm-ss");
            now = LocalDateTime.now();
        }
        String fileName = "hex_";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            fileName += dtf.format(now) + ".txt";
        } else
            // Without java.time, use the epoch so consecutive saves do not
            // silently overwrite the same "hex_.txt" file
            fileName += System.currentTimeMillis() + ".txt";
        File file = new File(Utils.ARDUINO_HEX_FOLDER, fileName);
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new IllegalStateException("Couldn't create dir: " + parent);
            }

        } catch (Exception e) {
            Toast toast = Toast.makeText(getContext(), getString(R.string.error_file) + e.toString(), Toast.LENGTH_SHORT);
            toast.show();
        }
        //I create the new directory if it doesn't exists
        final String savedMessage = getString(R.string.saved_to_file);
        final String errorPrefix = getString(R.string.error_file);
        new AppTask<Void, Void, String>() {
            @Override
            protected String doInBackground(Void... params) {
                try (FileOutputStream outputStream = new FileOutputStream(file);
                     OutputStreamWriter outputStreamWriter = new OutputStreamWriter(outputStream)) {
                    outputStreamWriter.write(texto);
                    return null;
                } catch (Exception e) {
                    return e.toString();
                }
            }

            @Override
            protected void onPostExecute(String error) {
                if (error == null) {
                    Toast toast = Toast.makeText(getContext(), savedMessage, Toast.LENGTH_SHORT);
                    toast.show();
                } else {
                    Toast toast = Toast.makeText(getContext(), errorPrefix + error, Toast.LENGTH_SHORT);
                    toast.show();
                }
            }
        }.bindToLifecycle(UsbSerialFragment.this).execute();
    }

    private UsbConnectionState detectUsbConnectionState() {
        UsbManager usbManager = (UsbManager) requireContext().getSystemService(Context.USB_SERVICE);
        if (!CameraUsbDevices.hasCandidate(usbManager)) return UsbConnectionState.DISCONNECTED;
        return port != null && port.isOpen()
            ? UsbConnectionState.CONNECTED : UsbConnectionState.WAITING;
    }

    private void updateUsbConnectionStatus(UsbConnectionState state) {
        View statusDot = usbConnectionDot;
        if (statusDot == null || !isAdded()) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            statusDot.post(() -> updateUsbConnectionStatus(state));
            return;
        }

        int label;
        int color;
        switch (state) {
            case CONNECTED:
                label = R.string.usb_connection_connected;
                color = R.color.usb_status_connected;
                break;
            case WAITING:
                label = R.string.usb_connection_waiting;
                color = R.color.usb_status_waiting;
                break;
            case DISCONNECTED:
            default:
                label = R.string.usb_connection_disconnected;
                color = R.color.usb_status_disconnected;
                break;
        }
        statusDot.setContentDescription(getString(label));
        GradientDrawable dot = (GradientDrawable) statusDot.getBackground().mutate();
        dot.setColor(ContextCompat.getColor(requireContext(), color));
        statusDot.setBackground(dot);
    }

    private static String logEnumeratedUsbDevices(UsbManager manager) {
        if (manager == null) {
            DiagnosticSession.recordLog("USB", "UsbManager is null; cannot enumerate USB devices");
            DiagnosticSession.recordUsbDevice("UsbManager unavailable; enumeration impossible");
            return "";
        }
        Map<String, UsbDevice> devices = manager.getDeviceList();
        if (devices.isEmpty()) {
            DiagnosticSession.recordLog("USB", "getDeviceList() is empty: no USB device enumerated by the system");
            DiagnosticSession.recordUsbDevice("none enumerated by the system");
            return "";
        }
        List<UsbDevice> sorted = new ArrayList<>(devices.values());
        Collections.sort(sorted, new Comparator<UsbDevice>() {
            @Override
            public int compare(UsbDevice left, UsbDevice right) {
                int byVendor = Integer.compare(left.getVendorId(), right.getVendorId());
                return byVendor != 0 ? byVendor : Integer.compare(left.getProductId(), right.getProductId());
            }
        });
        StringBuilder summary = new StringBuilder();
        for (UsbDevice device : sorted) {
            boolean candidate = CameraUsbDevices.isCandidate(device.getVendorId(), device.getProductId());
            boolean permission = manager.hasPermission(device);
            String entry = String.format(Locale.US,
                    "VID=0x%04X PID=0x%04X class=%d candidate=%b permission=%b",
                    device.getVendorId(), device.getProductId(), device.getDeviceClass(),
                    candidate, permission);
            DiagnosticSession.recordLog("USB", "enumerated " + entry);
            DiagnosticSession.recordUsbDevice(entry);
            if (summary.length() > 0) summary.append(", ");
            summary.append(String.format(Locale.US, "0x%04X:0x%04X",
                    device.getVendorId(), device.getProductId()));
            DiagnosticSession.updateUsb("present but not probed as a reader",
                    device.getManufacturerName(), device.getProductName(),
                    device.getVendorId(), device.getProductId(), null, false);
        }
        return summary.toString();
    }

    /**
     * Main-thread entry into {@link #connect()} for the non-live modes
     * (Arduino print, PicNRec, Pico GB Serial). The background GBx connection
     * attempt and these synchronous mode connections all mutate the static
     * connection/port pair; the shared connectionAttemptInProgress gate keeps
     * them from interleaving (the flag is set, checked and cleared on the
     * main thread only, so a mode connection can never start under a running
     * GBx probe, and vice versa).
     */
    private void connectFromUiThread() {
        if (connectionAttemptInProgress) {
            throw new IllegalStateException("A reader connection attempt is already running; try again in a moment");
        }
        connectionAttemptInProgress = true;
        try {
            connect();
        } finally {
            connectionAttemptInProgress = false;
        }
    }

    private void connect() {
        if (firmwareUpdateInProgress) {
            throw new IllegalStateException("Firmware update in progress; reader connection postponed");
        }
        Context context = getContext();
        if (context == null) {
            throw new IllegalStateException("Fragment is not attached; cannot access USB service");
        }
        manager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        List<UsbSerialDriver> availableDrivers = CameraUsbDevices.findAllDrivers(manager);
        if (availableDrivers.isEmpty()) {
            DiagnosticSession.setUsbStatus("no compatible reader detected");
            DiagnosticSession.setSerialStatus("not connected");
            String enumerated = logEnumeratedUsbDevices(manager);
            updateUsbConnectionStatus(UsbConnectionState.DISCONNECTED);
            if (!enumerated.isEmpty()) {
                DiagnosticSession.recordLog("USB", "No compatible reader among enumerated devices: " + enumerated);
                ui(() -> tv.append("\n" + getString(R.string.usb_no_reader_enumerated, enumerated)));
            } else {
                ui(() -> tv.append("\n" + getString(R.string.usb_no_reader_none)));
            }
            throw new NoReaderException("No compatible GBFlash/GBxCart USB serial device found");
        }
        List<UsbSerialDriver> candidates = CameraUsbDevices.findAllCandidates(availableDrivers);
        UsbSerialDriver driver = null;
        if (!candidates.isEmpty()) {
            String remembered = rememberedCameraDeviceName(context);
            driver = CameraUsbDevices.findCandidate(candidates, remembered);
            if (driver == null) {
                driver = candidates.get(0);
            }
            if (candidates.size() > 1) {
                StringBuilder all = new StringBuilder();
                for (UsbSerialDriver candidate : candidates) {
                    if (all.length() > 0) all.append(", ");
                    all.append(CameraUsbDevices.describe(candidate));
                }
                DiagnosticSession.recordLog("USB", candidates.size()
                        + " compatible readers detected: " + all);
                final int count = candidates.size();
                final String summary = all.toString();
                ui(() -> tv.append("\n" + getString(R.string.usb_readers_detected, count, summary)));
            }
        }
        if (driver == null) {
            driver = availableDrivers.get(0);
        }
        UsbDevice device = driver.getDevice();
        pendingPermissionDevice = device;
        boolean hasPermission = manager.hasPermission(device);
        String manufacturer = hasPermission ? device.getManufacturerName() : null;
        String product = hasPermission ? device.getProductName() : null;
        String chipset = driver.getClass().getSimpleName();
        DiagnosticSession.updateUsb(hasPermission ? "reader detected" : "permission required",
            manufacturer, product, device.getVendorId(), device.getProductId(), chipset, false);
        updateUsbConnectionStatus(UsbConnectionState.WAITING);
        String usbIdentity = String.format(Locale.US, "driver=%s VID=%04X PID=%04X ports=%d",
            chipset, device.getVendorId(), device.getProductId(),
                driver.getPorts().size());
        Log.i("UsbSerial", "Opening " + usbIdentity);
        ui(() -> tv.append("\nOpening USB: " + usbIdentity));
        if (!hasPermission) {
            requestUsbPermission(device);
            throw new IllegalStateException("USB permission requested. Try again after accepting it.");
        }
        closeCurrentUsbConnection();
        try {
            connection = manager.openDevice(device);
        } catch (SecurityException e) {
            Log.w("UsbSerial", "UsbManager permission changed before open; requesting it again", e);
            requestUsbPermission(device);
            throw new IllegalStateException("USB permission is not active yet. Accept the Android permission dialog.");
        }
        if (connection == null) {
            throw new IllegalArgumentException("Connection is null");
        }

        if (driver instanceof Ch34xSerialDriver) {
            gbxCandidatePorts = Collections.singletonList(
                    new CompatibleCh34xSerialPort((Ch34xSerialDriver) driver, device, 0));
            Log.w("UsbSerial", "Using tolerant CH34x initialization for GBFlash-compatible hardware");
            ui(() -> tv.append("\nUsing CH34x compatibility initialization"));
        } else {
            gbxCandidatePorts = new ArrayList<>(driver.getPorts());
        }
        if (gbxCandidatePorts.isEmpty()) {
            closeCurrentUsbConnection();
            throw new IllegalStateException("USB serial driver did not expose any ports");
        }
        Exception openFailure = null;
        for (int index = 0; index < gbxCandidatePorts.size(); index++) {
            UsbSerialPort candidate = gbxCandidatePorts.get(index);
            try {
                if (candidate.isOpen()) candidate.close();
                candidate.open(connection);
                port = candidate;
                break;
            } catch (Exception e) {
                openFailure = e;
                DiagnosticSession.recordException("USB serial initialization port " + (index + 1), e);
                Log.w("UsbSerial", "Failed to open serial port " + (index + 1)
                        + " on " + usbIdentity, e);
            }
        }
        if (port == null || !port.isOpen()) {
            DiagnosticSession.updateUsb("initialization failed", manufacturer, product,
                    device.getVendorId(), device.getProductId(), chipset, false);
            updateUsbConnectionStatus(UsbConnectionState.DISCONNECTED);
            Log.e("UsbSerial", "Failed to open " + usbIdentity, openFailure);
            final Exception failure = openFailure;
            ui(() -> tv.append("\nUSB init failed for " + usbIdentity + ": " + failure));
            closeCurrentUsbConnection();
            throw new IllegalStateException("Could not open any USB serial port", openFailure);
        }
        DiagnosticSession.updateUsb("connected", manufacturer, product, device.getVendorId(),
                device.getProductId(), chipset, true);
        updateUsbConnectionStatus(UsbConnectionState.CONNECTED);

        //USE IN ARDUINO MODE ONLY
        usbIoManager = new SerialInputOutputManager(port, this);
    }

    private String rememberedCameraDeviceName(Context context) {
        return context.getSharedPreferences(PREFS_USB_READER, Context.MODE_PRIVATE)
                .getString(PREF_CAMERA_USB_DEVICE_NAME, null);
    }

    private void showUsbReaderPicker() {
        Context context = getContext();
        if (context == null || manager == null || !isAdded()) return;
        boolean phoneCameraActive = simulatedPhoneCamera != null;
        List<UsbSerialDriver> drivers = CameraUsbDevices.findAllDrivers(manager);
        List<UsbSerialDriver> candidates = drivers.isEmpty()
                ? new ArrayList<>() : CameraUsbDevices.findAllCandidates(drivers);
        final List<UsbSerialDriver> ordered = new ArrayList<>(candidates);
        for (UsbSerialDriver driver : drivers) {
            if (!ordered.contains(driver)) ordered.add(driver);
        }
        String remembered = rememberedCameraDeviceName(context);
        final List<String> items = new ArrayList<>();
        for (UsbSerialDriver driver : ordered) {
            UsbDevice device = driver.getDevice();
            String type = CameraUsbDevices.isCandidate(device)
                    ? getString(R.string.usb_reader_type_camera)
                    : getString(R.string.usb_reader_type_other);
            String permission = manager.hasPermission(device)
                    ? getString(R.string.usb_reader_permission_ok)
                    : getString(R.string.usb_reader_permission_pending);
            String current = !phoneCameraActive && remembered != null && remembered.equals(device.getDeviceName())
                    ? " " + getString(R.string.usb_reader_current) : "";
            items.add(getString(R.string.usb_reader_item,
                    CameraUsbDevices.describe(driver), type, permission, current));
        }
        //The phone camera simulating the GB Camera sensor is offered as a live
        //source even when no USB reader is enumerated.
        final int phoneCameraIndex = items.size();
        items.add(getString(R.string.live_source_phone_camera)
                + (phoneCameraActive ? " " + getString(R.string.usb_reader_current) : ""));
        new AlertDialog.Builder(context)
                .setTitle(R.string.live_source_picker_title)
                .setItems(items.toArray(new String[0]), (dialog, which) -> {
                    // The picker dialog belongs to the activity and can
                    // outlive this fragment's view; both branches below
                    // reach requireView(), which would crash.
                    if (!isAdded() || getView() == null) {
                        dialog.dismiss();
                        return;
                    }
                    if (which == phoneCameraIndex) {
                        DiagnosticSession.recordLog("USB", "Live source selected: phone camera (simulated)");
                        JSONObject telemetryPayload = new JSONObject();
                        try {
                            telemetryPayload.put("source", "phone_camera");
                            telemetryPayload.put("is_camera_reader", false);
                        } catch (JSONException ignored) {
                        }
                        Telemetry.record("live_source_selected", telemetryPayload);
                        toast(context, getString(R.string.live_source_selected_phone_camera));
                        startSimulatedLiveCamera();
                        return;
                    }
                    UsbSerialDriver chosen = ordered.get(which);
                    UsbDevice chosenDevice = chosen.getDevice();
                    context.getSharedPreferences(PREFS_USB_READER, Context.MODE_PRIVATE)
                            .edit()
                            .putString(PREF_CAMERA_USB_DEVICE_NAME, chosenDevice.getDeviceName())
                            .apply();
                    DiagnosticSession.recordLog("USB", "Reader selected: " + CameraUsbDevices.describe(chosen));
                    toast(context, getString(R.string.usb_reader_selected, items.get(which)));
                    JSONObject telemetryPayload = new JSONObject();
                    try {
                        telemetryPayload.put("source", "reader");
                        telemetryPayload.put("vid", chosenDevice.getVendorId());
                        telemetryPayload.put("pid", chosenDevice.getProductId());
                        telemetryPayload.put("is_camera_reader", CameraUsbDevices.isCandidate(chosenDevice));
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("live_source_selected", telemetryPayload);
                    if (gbxCartLiveCameraTask != null) {
                        // the live camera is running on the previous source: restart
                        // its capture pipeline on the newly chosen reader
                        closeCurrentUsbConnection();
                        startGbxCartLiveCamera();
                    } else if (!firmwareUpdateInProgress && pendingPermissionDevice != null
                            && !chosenDevice.getDeviceName().equals(pendingPermissionDevice.getDeviceName())) {
                        // a different reader was chosen: drop the current connection and reconnect
                        // (skipped during a firmware update: the flasher owns the port)
                        closeCurrentUsbConnection();
                        ensureGbxConnection(PendingUsbAction.NONE, () -> {}, () -> {});
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void requestUsbPermission(UsbDevice device) {
        Context context = getContext();
        if (context == null || manager == null) {
            Log.w("UsbSerial", "Cannot request USB permission: fragment or UsbManager unavailable");
            usbPermissionRequestInFlight = false;
            return;
        }
        if (usbPermissionRequestInFlight) {
            Log.d("UsbSerial", "USB permission request is already displayed for " + device.getDeviceName());
            return;
        }
        usbPermissionRequestInFlight = true;
        usbPermissionVisibilityRetries = 0;
        DiagnosticSession.setUsbStatus("permission requested");
        DiagnosticSession.setSerialStatus("not connected");
        updateUsbConnectionStatus(UsbConnectionState.WAITING);
        if (cameraWanted) DiagnosticSession.setCameraStatus("waiting for USB permission");
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            flags |= PendingIntent.FLAG_MUTABLE;
        }
        Intent permissionBroadcast = new Intent(ACTION_USB_PERMISSION)
                .putExtra(UsbManager.EXTRA_DEVICE, device)
                .setPackage(context.getPackageName());
        PendingIntent permissionIntent = PendingIntent.getBroadcast(
                context, device.getDeviceId(), permissionBroadcast, flags);
        Log.i("UsbSerial", "Requesting USB permission for " + device.getDeviceName()
                + " (VID=" + device.getVendorId() + ", PID=" + device.getProductId() + ")");
        ui(() -> tv.append("\nWaiting for Android USB permission..."));
        manager.requestPermission(device, permissionIntent);
    }

    private static boolean containsSecurityException(Throwable throwable) {
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            if (current instanceof SecurityException) {
                return true;
            }
        }
        return false;
    }

    private void handleUsbSecurityException(Throwable throwable) {
        Log.e("UsbSerial", "Android rejected USB access despite the previous permission check", throwable);
        if (pendingPermissionDevice == null) {
            ui(() -> {
                tv.setText(R.string.usb_permission_denied_no_device);
                toast(requireContext(), "USB device permission is required");
            });
            return;
        }
        usbPermissionRequestInFlight = false;
        requestUsbPermission(pendingPermissionDevice);
        ui(() -> tv.setText(R.string.usb_waiting_permission));
    }

    private void closeCurrentUsbConnection() {
        GBxCartCommands.forgetDeviceSession(UsbSerialLink.wrap(port));
        for (UsbSerialPort candidate : gbxCandidatePorts) {
            GBxCartCommands.forgetDeviceSession(UsbSerialLink.wrap(candidate));
        }
        try {
            if (usbIoManager != null) {
                usbIoManager.stop();
                usbIoManager = null;
            }
        } catch (Exception ignored) {
        }
        try {
            if (port != null && port.isOpen()) {
                port.close();
            }
        } catch (Exception ignored) {
        }
        try {
            if (connection != null) {
                connection.close();
                connection = null;
            }
        } catch (Exception ignored) {
        }
        gbxCandidatePorts = Collections.emptyList();
        DiagnosticSession.setSerialStatus("not connected");
    }

    private boolean isCurrentGbxDevice(UsbDevice device) {
        if (device == null || port == null || port.getDriver() == null) {
            return false;
        }
        UsbDevice connectedDevice = port.getDriver().getDevice();
        return connectedDevice != null
                && device.getDeviceName().equals(connectedDevice.getDeviceName());
    }

    //For the Arduino Printer Emulator or Printing over arduino
    @Override
    public void onNewData(byte[] data) {
        if (getActivity() == null || tv == null) return;
        if (picoGbSerialActive) {
            try {
                List<byte[]> payloads = picoGbSerialStreamParser.feed(data);
                if (payloads.isEmpty()) {
                    return;
                }
                List<PicoGbSerialCommands.DecodedCapture> captures = new ArrayList<>();
                for (byte[] payload : payloads) {
                    picoGbSerialCaptureCount++;
                    captures.add(PicoGbSerialCommands.decodeCapture(getContext(), payload, picoGbSerialCaptureCount));
                }
                getActivity().runOnUiThread(() -> {
                    int bufferedImageCount = 0;
                    int autoImportedImageCount = 0;
                    Bitmap lastReceivedBitmap = null;
                    for (PicoGbSerialCommands.DecodedCapture capture : captures) {
                        if (!capture.bitmaps.isEmpty()) {
                            lastReceivedBitmap = capture.bitmaps.get(capture.bitmaps.size() - 1);
                        }
                        if (cbPicoGbSerialAutoImport.isChecked()) {
                            if (importPicoGbSerialImages(capture.images, capture.bitmaps, false, false, true)) {
                                autoImportedImageCount += capture.images.size();
                            }
                        } else {
                            for (int i = 0; i < capture.images.size(); i++) {
                                GbcImage image = capture.images.get(i);
                                if (shouldDropPicoGbSerialDuplicate(image)) {
                                    continue;
                                }
                                finalListImages.add(image);
                                finalListBitmaps.add(capture.bitmaps.get(i));
                                bufferedImageCount++;
                            }
                        }
                    }
                    if (lastReceivedBitmap != null) {
                        ivPicoGbSerialLastPreview.setImageBitmap(lastReceivedBitmap);
                    }
                    refreshPicoGbSerialBuffer();
                    if (bufferedImageCount > 0) {
                        gridView.post(() -> gridView.setSelection(finalListImages.size() - 1));
                    }
                    int imageCount = 0;
                    for (PicoGbSerialCommands.DecodedCapture capture : captures) {
                        imageCount += capture.images.size();
                    }
                    JSONObject telemetryPayload = new JSONObject();
                    try {
                        telemetryPayload.put("images", imageCount);
                        telemetryPayload.put("capture_number", picoGbSerialCaptureCount);
                        telemetryPayload.put("auto_import", cbPicoGbSerialAutoImport.isChecked());
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("pico_capture_received", telemetryPayload);
                    tv.setText(getString(R.string.pico_gb_serial_received, picoGbSerialCaptureCount, cbPicoGbSerialAutoImport.isChecked() ? autoImportedImageCount : imageCount, finalListImages.size()));
                    schedulePicoGbSerialClear();
                });
            } catch (Exception e) {
                getActivity().runOnUiThread(() -> tv.setText(getString(R.string.pico_gb_serial_error) + e.toString()));
            }
            return;
        }
        if (ape) {
            String msg;
            msg = new String(data);

            getActivity().runOnUiThread(() -> {
                tv.append(msg);
            });
        } else {
            BigInteger bigInt = new BigInteger(1, data);
            String hexString = bigInt.toString(16);
            // Make sure the string has pair length
            if (hexString.length() % 2 != 0) {
                hexString = "0" + hexString;
            }

            // Format the string in blocks of 2 chars
            hexString = String.format("%0" + (hexString.length() + hexString.length() % 2) + "X", new BigInteger(hexString, 16));
            hexString = hexString.replaceAll("..", "$0 ");//To separate with spaces every hex byte
            String finalHexString = hexString;
            getActivity().runOnUiThread(() -> {
                tv.append(finalHexString);

            });
        }
    }

    //For the arduino printing function, try using the other
//    @Override
//    public void onNewData(byte[] data) {
//        //USE ON ARDUINO MODE ONLY
//        for (byte b : data) {
//            if (!String.format("%02X ", b).equals("00 ")) {
//                dataCreate.append(String.format("%02X ", b));
//            }
//        }
//        getActivity().runOnUiThread(() -> {
//            tv.append(dataCreate.toString());
//        });
//    }

    @Override
    public void onRunError(Exception e) {
        DiagnosticSession.setUsbStatus("connection lost");
        DiagnosticSession.setSerialStatus("connection lost");
        DiagnosticSession.recordException("USB serial connection", e);
        updateUsbConnectionStatus(UsbConnectionState.DISCONNECTED);
    }

    public void extractHexImages(String fileContent) throws NoSuchAlgorithmException {
        finalListBitmaps.clear();
        finalListImages.clear();
        List<String> dataList = HexToTileData.separateData(fileContent);
        String data = "";
        int index = 1;
        for (String string : dataList) {
            data = string.replaceAll(System.lineSeparator(), " ");
            byte[] bytes = ImportFragment.convertToByteArray(data);
            GbcImage gbcImage = new GbcImage();
            gbcImage.setImageBytes(bytes);
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
            String hashHex = Utils.bytesToHex(hash);
            gbcImage.setHashCode(hashHex);
            ImageData imageData = new ImageData();
            imageData.setImageId(hashHex);
            imageData.setData(bytes);
            gbcImage.setName(index++ + "-" + " arduino");
            int height = (data.length() + 1) / 120;//To get the real height of the image
            ImageCodec imageCodec = new ImageCodec(160, height);
            // The default palette may not be loaded yet (slow start, custom
            // default from a previous session): fall back to "bw" instead
            // of crashing the Decode button.
            GbcPalette decodePalette = Utils.hashPalettes.get(gbcImage.getPaletteId());
            if (decodePalette == null) decodePalette = Utils.hashPalettes.get("bw");
            if (decodePalette == null) {
                toast(getContext(), getString(R.string.error_image_not_ready));
                continue;
            }
            Bitmap image = imageCodec.decodeWithPalette(decodePalette.getPaletteColorsInt(), gbcImage.getImageBytes(), false);
            finalListBitmaps.add(image);
            finalListImages.add(gbcImage);
        }
    }

}

