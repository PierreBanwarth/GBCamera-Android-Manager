package com.mraulio.gbcameramanager.ui.gallery;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.selectionMode;
import static com.mraulio.gbcameramanager.utils.StaticValues.FILTER_FAVOURITE;
import static com.mraulio.gbcameramanager.utils.StaticValues.lastSeenGalleryImage;
import static com.mraulio.gbcameramanager.utils.StaticValues.FILTER_SUPER_FAVOURITE;
import static com.mraulio.gbcameramanager.utils.StaticValues.showEditMenuButton;
import static com.mraulio.gbcameramanager.gbxcart.GBxCartConstants.BAUDRATE;
import static com.mraulio.gbcameramanager.ui.gallery.CollageMaker.addPadding;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.currentPage;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.itemsPerPage;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.selectedFilterTags;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.nextPage;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.prevPage;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.updateGridView;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.updatingFromChangeImage;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.frameChange;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.getOrLoadBitmap;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.reloadTags;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.saveImage;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.shareImage;
import static com.mraulio.gbcameramanager.ui.gallery.PaperUtils.paperDialog;
import static com.mraulio.gbcameramanager.utils.Utils.frameGroupsNames;
import static com.mraulio.gbcameramanager.utils.Utils.framesList;
import static com.mraulio.gbcameramanager.utils.Utils.gbcImagesList;
import static com.mraulio.gbcameramanager.utils.Utils.hashFrames;
import static com.mraulio.gbcameramanager.utils.Utils.retrieveTags;
import static com.mraulio.gbcameramanager.utils.Utils.rotateBitmap;
import static com.mraulio.gbcameramanager.utils.Utils.sortPalettes;
import static com.mraulio.gbcameramanager.utils.Utils.toast;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.os.Handler;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.widget.TooltipCompat;
import androidx.media3.common.util.UnstableApi;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;
import com.hoho.android.usbserial.util.SerialInputOutputManager;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.model.GbcFrame;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.GbcPalette;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import com.mraulio.gbcameramanager.ui.frames.FramesFragment;
import com.mraulio.gbcameramanager.ui.palettes.CustomGridViewAdapterPalette;
import com.mraulio.gbcameramanager.ui.palettes.PaletteCarouselView;
import com.mraulio.gbcameramanager.ui.usbserial.PrintOverArduino;
import com.mraulio.gbcameramanager.utils.LoadingDialog;
import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.utils.Utils;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;


@UnstableApi
public class MainImageDialog implements SerialInputOutputManager.Listener {
    static final Bitmap[] selectedImage = new Bitmap[1];
    static final FramesFragment.CustomGridViewAdapterFrames[] frameAdapter = new FramesFragment.CustomGridViewAdapterFrames[1];
    static int frameIndex = 0;
    static int paletteIndex = 0;
    static CustomGridViewAdapterPalette adapterPalette;
    private static boolean keepFrame;
    private static int lastPage;
    private static int position;
    private static List<GbcImage> filteredGbcImages;
    // Instance-scoped: a static here held the creating Activity for the
    // whole process life; the constructor parameter already carried it.
    private Context context;
    private DisplayMetrics displayMetrics;
    private static boolean showPalettes;
    private Activity activity;
    UsbSerialPort port;
    SerialInputOutputManager usbIoManager;
    TextView tvResponseBytes;
    UsbDeviceConnection connection;
    TextView tv;
    public static boolean isChanging = false;
    UsbManager manager;
    GridView gridView;
    List<Integer> selectedImages;
    CustomGridViewAdapterImage customGridViewAdapterImage;
    private int imageViewMiniIndex = 0;
    static final int[] globalImageIndex = new int[1];
    Button printButton;
    Button btnPaperize;
    Button shareButton;
    Button saveButton;
    static Button paletteFrameSelButton;
    Button rotateButton;
    static ImageView imageView;
    static PaletteCarouselView gridViewPalette;
    static EditText etPaletteSearch;
    static GridView gridViewFrames;
    static CheckBox cbFrameKeep;
    CheckBox cbCrop;
    static CheckBox cbInvert;
    static Spinner spFrameGroupsImage;
    static GbcImage gbcImage;
    Dialog dialog;
    private Runnable onDismissCallback;
    private View inlineEditor;
    private ImageView inlinePreview;
    //Palette search box: the dialog view is shared by the single-image and
    //multi-image editor paths, so the watcher follows whichever data set was
    //attached last. The watcher and its view are static because a fresh
    //MainImageDialog instance must detach the watcher the previous instance
    //left on the shared EditText; they are deliberately NOT nulled by
    //releaseStaticViewReferences or the handle to remove it would be lost.
    private static TextWatcher paletteSearchWatcher;
    private static EditText paletteSearchWatchedView;
    //Rebuilding the carousel allocates a swatch bitmap per palette, so rapid
    //typing is debounced; the pending run is replaced on every keystroke.
    private static final Handler paletteSearchHandler = new Handler(android.os.Looper.getMainLooper());
    private static Runnable paletteSearchPending;

    public MainImageDialog(GridView gridView, boolean keepFrame, int lastPage, int position,
                           List<GbcImage> filteredGbcImages, Context context, DisplayMetrics displayMetrics,
                           boolean showPalettes, Activity activity, UsbSerialPort port, SerialInputOutputManager usbIoManager,
                           TextView tvResponseBytes, UsbDeviceConnection connection, TextView tv, UsbManager manager, List<Integer> selectedImages, CustomGridViewAdapterImage customGridViewAdapterImage) {
        this.gridView = gridView;
        this.keepFrame = keepFrame;
        this.lastPage = lastPage;
        this.position = position;
        this.filteredGbcImages = filteredGbcImages;
        this.context = context;
        this.displayMetrics = displayMetrics;
        this.showPalettes = showPalettes;
        this.activity = activity;
        this.port = port;
        this.usbIoManager = usbIoManager;
        this.tvResponseBytes = tvResponseBytes;
        this.connection = connection;
        this.tv = tv;
        this.manager = manager;
        this.selectedImages = selectedImages;
        this.customGridViewAdapterImage = customGridViewAdapterImage;
        initializeDialog();
    }

    private void initializeDialog() {
        dialog = new Dialog(context);
        dialog.setContentView(R.layout.image_main_dialog);
        dialog.setCancelable(true);//So it closes when clicking outside or back button
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                sortPalettes();
                if (onDismissCallback != null) onDismissCallback.run();
                releaseStaticViewReferences();
            }
        });
    }

    /**
     * Clears the static dialog-view references. Every one of them is
     * re-assigned (findViewById / new adapter) inside {@code showImageDialog}
     * before the dialog can be used again, so without this the whole
     * dismissed view tree, its adapters and the selected-image bitmap stayed
     * reachable until the next image dialog opened. The statics that carry
     * state between openings (frame and palette indexes, keepFrame, position,
     * page) are deliberately kept.
     */
    private static void releaseStaticViewReferences() {
        imageView = null;
        gridViewPalette = null;
        etPaletteSearch = null;
        gridViewFrames = null;
        cbFrameKeep = null;
        cbInvert = null;
        spFrameGroupsImage = null;
        paletteFrameSelButton = null;
        adapterPalette = null;
        frameAdapter[0] = null;
        selectedImage[0] = null;
        gbcImage = null;
    }

    void setOnDismissCallback(Runnable callback) {
        onDismissCallback = callback;
    }

    void showInlineEditor(View editor, ImageView preview) {
        inlineEditor = editor;
        inlinePreview = preview;
        editor.findViewById(R.id.image_view).setVisibility(GONE);
        showImageDialog();
    }

    public void showImageDialog() {
        int editorSelectionCount = selectedImages == null ? 0 : selectedImages.size();
        JSONObject editorOpenPayload = new JSONObject();
        try {
            editorOpenPayload.put("multi_edit", editorSelectionCount > 1);
            editorOpenPayload.put("selection_count", editorSelectionCount);
        } catch (JSONException ignored) {
        }
        Telemetry.record("gallery_editor_opened", editorOpenPayload);
        if (!selectionMode[0]) {
            keepFrame = false;
            //Obtain selected image
            isChanging = false;
            if (currentPage != lastPage) {
                globalImageIndex[0] = position + (currentPage * itemsPerPage);
            } else {
                globalImageIndex[0] = filteredGbcImages.size() - (itemsPerPage - position);
            }
            //Put the last seen image as this one
            lastSeenGalleryImage = globalImageIndex[0];

            selectedImage[0] = getOrLoadBitmap(filteredGbcImages.get(globalImageIndex[0]));
            if (selectedImage[0] == null) {
                Utils.toast(context, context.getString(R.string.error_image_not_ready));
                return;
            }

            gbcImage = filteredGbcImages.get(globalImageIndex[0]);

            View editorView = inlineEditor == null ? dialog.findViewById(R.id.main_image_layout) : inlineEditor;
            View dialogBackground = inlineEditor == null
                    ? dialog.findViewById(android.R.id.content).getRootView() : null;
            LinearLayout mainLayout = editorView.findViewById(R.id.main_image_layout);
            mainLayout.setOnClickListener(null);//So the fast image change doesn't happen when missclicking buttons inside the actual dialog
            imageView = inlinePreview == null ? editorView.findViewById(R.id.image_view) : inlinePreview;
            if (inlinePreview == null)
                GalleryUtils.roundViewCorners(imageView, 10 * context.getResources().getDisplayMetrics().density);
            printButton = editorView.findViewById(R.id.print_button);
            btnPaperize = editorView.findViewById(R.id.btn_paperize_collage);

            shareButton = editorView.findViewById(R.id.share_button);
            saveButton = editorView.findViewById(R.id.save_button);
            paletteFrameSelButton = editorView.findViewById(R.id.btnPaletteFrame);
            rotateButton = editorView.findViewById(R.id.btnRotate);

            gridViewPalette = editorView.findViewById(R.id.gridViewPal);
            //The editor carousel is tall enough to show the palette names
            //(the live camera carousel keeps the compact square cards).
            gridViewPalette.setPaletteNamesVisible(true);
            etPaletteSearch = editorView.findViewById(R.id.etPaletteSearch);
            gridViewFrames = editorView.findViewById(R.id.gridViewFra);
            cbFrameKeep = editorView.findViewById(R.id.cbFrameKeep);
            cbCrop = editorView.findViewById(R.id.cbCrop);
            cbInvert = editorView.findViewById(R.id.cbInvert);
            spFrameGroupsImage = editorView.findViewById(R.id.spFrameGroupsImage);
                applyDialogTooltips(printButton, btnPaperize, rotateButton, cbCrop, saveButton, shareButton,
                    cbInvert, cbFrameKeep, paletteFrameSelButton);

            if (dialogBackground != null) dialogBackground.setOnTouchListener(new View.OnTouchListener() {
                boolean eventHandled = false;
                float downY = 0;

                @Override
                public boolean onTouch(View v, MotionEvent event) {

                    final int SWIPE_THRESHOLD = 200;
                    float y = event.getY();
                    float x = event.getX();
                    float upY = 0;
                    int screenHeight = context.getResources().getDisplayMetrics().heightPixels;
                    int screenWidth = context.getResources().getDisplayMetrics().widthPixels;

                    int topTwoThirdsHeight = screenHeight * 2 / 3;
                    int leftHalf = screenWidth / 2;

                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            downY = event.getY();
                            break;
                        case MotionEvent.ACTION_UP:
                            upY = event.getY();
                            if (upY > (downY + SWIPE_THRESHOLD)) {
                                //Swipe down
                                if (!isChanging) {
                                    changeImage(true, globalImageIndex[0]);
                                }
                            } else if (upY < (downY - SWIPE_THRESHOLD)) {
                                //Swipe up
                                if (!isChanging) {
                                    changeImage(false, globalImageIndex[0]);
                                }
                            } else {//a click
                                if (y < topTwoThirdsHeight) {
                                    if (eventHandled) {
                                        return true; //If event already handled, so it doesn't add up
                                    }
                                    if (!isChanging) {
                                        changeImage(!(x > leftHalf), globalImageIndex[0]);
                                    }
                                } else {
                                    dialog.dismiss();
                                }
                            }
                            break;
                    }
                    return true;
                }
            });

            if (StaticValues.showPaperizeButton) {
                btnPaperize.setVisibility(VISIBLE);
            }

            selectedImage[0] = rotateBitmap(selectedImage[0], gbcImage);
            imageView.setImageBitmap(Bitmap.createScaledBitmap(selectedImage[0],
                    selectedImage[0].getWidth() * 6, selectedImage[0].getHeight() * 6, false));
            int maxHeight = displayMetrics.heightPixels / 2;//To set the imageview max height as the 50% of the screen, for large images
            imageView.setMaxHeight(maxHeight);

            if (StaticValues.printingEnabled) {
                printButton.setVisibility(VISIBLE);
            } else printButton.setVisibility(GONE);

            if (StaticValues.showRotationButton) {
                rotateButton.setVisibility(VISIBLE);
            }

            showPalettes = true;
            if (gbcImage.getTags().contains(FILTER_SUPER_FAVOURITE)) {
                imageView.setBackgroundColor(context.getColor(R.color.star_color));
            } else if (gbcImage.getTags().contains(FILTER_FAVOURITE)) {
                imageView.setBackgroundColor(context.getColor(R.color.favorite));
            }
            if (gbcImage.isLockFrame()) {
                keepFrame = true;
                cbFrameKeep.setChecked(true);
            }
            if (!keepFrame && gbcImage.isInvertPalette()) {
                cbInvert.setChecked(true);
            } else if (keepFrame && gbcImage.isInvertFramePalette()) {
                cbInvert.setChecked(true);
            }

            cbInvert.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {

                    JSONObject invertPayload = new JSONObject();
                    try {
                        invertPayload.put("checked", cbInvert.isChecked());
                        invertPayload.put("target", keepFrame ? "frame" : "image");
                        invertPayload.put("multi", false);
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("invert_toggled", invertPayload);
                    if (!keepFrame) {
                        gbcImage.setInvertPalette(cbInvert.isChecked());
                    } else
                        gbcImage.setInvertFramePalette(cbInvert.isChecked());
                    try {
                        Bitmap bitmap;
                        if (!keepFrame)
                            bitmap = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertPalette(), keepFrame, true);
                        else
                            bitmap = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), keepFrame, true);

                        Utils.imageBitmapCache.put(gbcImage.getHashCode(), bitmap);
                        bitmap = rotateBitmap(bitmap, gbcImage);

                        imageView.setImageBitmap(Bitmap.createScaledBitmap(bitmap, bitmap.getWidth() * 6, bitmap.getHeight() * 6, false));
                        updateGridView();

                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            });

            cbFrameKeep.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (keepFrame) {
                        keepFrame = false;
                        if (gbcImage.isInvertPalette()) {
                            cbInvert.setChecked(true);
                        } else cbInvert.setChecked(false);
                    } else {
                        keepFrame = true;
                        if (gbcImage.isInvertFramePalette()) {
                            cbInvert.setChecked(true);
                        } else cbInvert.setChecked(false);
                    }
                    JSONObject lockPayload = new JSONObject();
                    try {
                        lockPayload.put("locked", keepFrame);
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("lock_frame_toggled", lockPayload);
                    try {
                        gbcImage.setLockFrame(keepFrame);
                        Bitmap bitmap = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), keepFrame, true);
                        Utils.imageBitmapCache.put(gbcImage.getHashCode(), bitmap);
                        bitmap = rotateBitmap(bitmap, gbcImage);
                        imageView.setImageBitmap(Bitmap.createScaledBitmap(bitmap, bitmap.getWidth() * 6, bitmap.getHeight() * 6, false));
                        updateGridView();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            });

            btnPaperize.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<Integer> indexToPaperize = new ArrayList<>();
                    List<Bitmap> bitmapsToPaperize = new ArrayList<>();
                    indexToPaperize.add(globalImageIndex[0]);
                    for (int i = 0; i < indexToPaperize.size(); i++) {
                        Bitmap bw_image = null;
                        try {
                            bw_image = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), gbcImage.isLockFrame(), false);

                            //Not rotate wild frames
                            if ((gbcImage.getFrameId() != null && !hashFrames.get(gbcImage.getFrameId()).isWildFrame()) ||
                                    (bw_image.getHeight() > 144 && gbcImage.getRotation() == 2)) {//If image is higher than a normal one, only rotate if it's 180º
                                bw_image = rotateBitmap(bw_image, gbcImage);
                            }

                            //If image is rotated sideways, add 8px on each side to print it in that orientation
                            if (bw_image.getWidth() == 144 && bw_image.getHeight() == 160) {
                                bw_image = addPadding(bw_image, 1, Color.parseColor("#FFFFFF"));
                            }
                        } catch (IOException e) {
                            e.printStackTrace();
                        }
                        bitmapsToPaperize.add(bw_image);
                    }
                    paperDialog(bitmapsToPaperize, context);
                }
            });
            rotateButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Bitmap bitmap = getOrLoadBitmap(gbcImage);
                    if (bitmap == null) {
                        Utils.toast(context, context.getString(R.string.error_image_not_ready));
                        return;
                    }
                    int rotation = gbcImage.getRotation();
                    if (rotation != 0) {
                        rotation--;
                    } else rotation = 3;
                    gbcImage.setRotation(rotation);
                    JSONObject rotatePayload = new JSONObject();
                    try {
                        rotatePayload.put("rotation", gbcImage.getRotation());
                        rotatePayload.put("multi", false);
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("photo_rotated", rotatePayload);
                    bitmap = rotateBitmap(bitmap, gbcImage);
                    imageView.setImageBitmap(Bitmap.createScaledBitmap(bitmap, bitmap.getWidth() * 6, bitmap.getHeight() * 6, false));
                    new UpdateImageAsyncTask(gbcImage).execute();
                    updateGridView();
                }
            });

            imageView.setOnClickListener(new View.OnClickListener() {
                private int clickCount = 0;
                private final Handler handler = new Handler();
                private final Runnable runnable = new Runnable() {
                    @Override
                    public void run() {
                        // The dialog can be dismissed (and its views released)
                        // while the double-tap timer is pending: nothing to open
                        if (imageView == null || dialog == null || !dialog.isShowing()) return;
                        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
                        //Single tap action
                        BigImageDialog bigImageDialog = new BigImageDialog(filteredGbcImages, context, activity);
                        bigImageDialog.showBigImageDialogSingleImage(globalImageIndex[0], imageView, dialog);
                        clickCount = 0;
                    }
                };

                @Override
                public void onClick(View v) {
                    clickCount++;
                    if (clickCount == 1) {
                        // Start timer to detect the double tap
                        handler.postDelayed(runnable, 300);
                    } else if (clickCount == 2) {

                        // Stop timer and make double tap action
                        handler.removeCallbacks(runnable);
                        //If image is regular favorite, add the Superfav tag. If it's superfav, remove superfav and favorite
                        if (gbcImage.getTags().contains(FILTER_SUPER_FAVOURITE)) {
                            HashSet<String> tags = gbcImage.getTags();
                            for (Iterator<String> iter = tags.iterator(); iter.hasNext(); ) {
                                String tag = iter.next();
                                if (tag.equals(FILTER_FAVOURITE)) {
                                    iter.remove();
                                }
                                if (tag.equals(FILTER_SUPER_FAVOURITE)) {
                                    iter.remove();
                                }
                                gbcImage.setTags(tags);
                                if (!selectedFilterTags.isEmpty())//Because right now I'm only filtering favourites
                                    dialog.dismiss();
                                imageView.setBackgroundColor(context.getColor(R.color.imageview_bg));

                            }
                        } else if (gbcImage.getTags().contains(FILTER_FAVOURITE) && !gbcImage.getTags().contains(FILTER_SUPER_FAVOURITE)) {
                            gbcImage.addTag(FILTER_SUPER_FAVOURITE);
                            imageView.setBackgroundColor(context.getColor(R.color.star_color));
                        } else {
                            gbcImage.addTag(FILTER_FAVOURITE);
                            imageView.setBackgroundColor(context.getColor(R.color.favorite));
                        }

                        // Telemetry: favorite state after the double tap
                        String favoriteState = gbcImage.getTags().contains(FILTER_SUPER_FAVOURITE) ? "superfavorite"
                                : gbcImage.getTags().contains(FILTER_FAVOURITE) ? "favorite" : "none";
                        JSONObject favoritePayload = new JSONObject();
                        try {
                            favoritePayload.put("new_state", favoriteState);
                        } catch (JSONException ignored) {
                        }
                        Telemetry.record("photo_favorite_changed", favoritePayload);

                        retrieveTags(gbcImagesList);
                        clickCount = 0;
                        //To save the image with the favorite tag to the database
                        new UpdateImageAsyncTask(gbcImage).execute();
                        reloadTags();
                        updateGridView();
                    }
                }
            });

            final List<GbcFrame>[] currentlyShowingFrames = new List[]{framesList};

            frameAdapter[0] = new FramesFragment.CustomGridViewAdapterFrames(context, R.layout.frames_row_items, currentlyShowingFrames[0], false, false);

            for (int i = 0; i < framesList.size(); i++) {
                if (framesList.get(i).getFrameId().equals(gbcImage.getFrameId())) {
                    frameIndex = i;
                    break;
                }
            }

            List<GbcFrame> framesWithNull = new ArrayList<>();
            framesWithNull.add(null);
            framesWithNull.addAll(framesList);

            frameAdapter[0].setLastSelectedPosition(frameIndex);
            gridViewFrames.setAdapter(frameAdapter[0]);
            List<String> frameGroupList = new ArrayList<>();
            frameGroupList.add(context.getString(R.string.sp_all_frame_groups));

            List<String> frameGroupIds = new ArrayList<>();//To access with index

            for (LinkedHashMap.Entry<String, String> entry : frameGroupsNames.entrySet()) {
                frameGroupList.add(entry.getValue() + " (" + entry.getKey() + ")");
                frameGroupIds.add(entry.getKey());
            }

            ArrayAdapter<String> adapter = new ArrayAdapter<>(context,
                    android.R.layout.simple_spinner_item, frameGroupList);

            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spFrameGroupsImage.setAdapter(adapter);
            spFrameGroupsImage.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> adapterView, View view, int i,
                                           long l) {
                    if (i == 0) {
                        //Show all frames
                        currentlyShowingFrames[0] = framesWithNull;
                    } else {
                        String frameGroupId = frameGroupIds.get(i - 1);
                        List<GbcFrame> currentGroupList = new ArrayList<>();
                        for (GbcFrame gbcFrame : framesList) {
                            String gbcFrameGroup = gbcFrame.getFrameId().substring(0, gbcFrame.getFrameId().length() - 2);//To remove the numbers at the end, always going to be 2 numbers
                            if (gbcFrameGroup.equals(frameGroupId)) {
                                currentGroupList.add(gbcFrame);
                            }
                        }
                        currentlyShowingFrames[0] = currentGroupList;
                    }

                    frameAdapter[0] = new FramesFragment.CustomGridViewAdapterFrames(context, R.layout.frames_row_items, currentlyShowingFrames[0], false, false);

                    //Set the selected frame if it's in the selected group
                    for (int x = 0; x < currentlyShowingFrames[0].size(); x++) {
                        if (currentlyShowingFrames[0].get(x) == null) {
                            frameAdapter[0].setLastSelectedPosition(0);

                        } else if (currentlyShowingFrames[0].get(x).getFrameId().equals(gbcImage.getFrameId())) {
                            frameAdapter[0].setLastSelectedPosition(x);
                        }
                    }
                    gridViewFrames.setAdapter(frameAdapter[0]);
                }

                @Override
                public void onNothingSelected(AdapterView<?> parent) {
                }
            });

            //If Image has no frame and its is not 144 pixels high (regular camera image), like panoramas, I remove the frames selector
            GbcFrame gbcFrame = hashFrames.get(gbcImage.getFrameId());
            if (gbcFrame == null) {
                if (selectedImage[0].getHeight() != 144 && selectedImage[0].getHeight() != 160 && selectedImage[0].getHeight() != 224) {
                    cbFrameKeep.setVisibility(GONE);
                    paletteFrameSelButton.setVisibility(GONE);
                }
            }

            gridViewFrames.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view,
                                        int selectedFrameIndex, long id) {
                    //Action when clicking a frame inside the Dialog
                    try {
                        String frameId = null;
                        if (currentlyShowingFrames[0].get(selectedFrameIndex) != null) {
                            frameId = currentlyShowingFrames[0].get(selectedFrameIndex).getFrameId();
                        }
                        JSONObject framePayload = new JSONObject();
                        try {
                            framePayload.put("frame_id", frameId == null ? null : frameId.length() > 60 ? frameId.substring(0, 60) : frameId);
                            framePayload.put("multi", false);
                        } catch (JSONException ignored) {
                        }
                        Telemetry.record("frame_applied", framePayload);
                        Bitmap bitmap = frameChange(gbcImage, frameId, gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), keepFrame, true);
                        Utils.imageBitmapCache.put(gbcImage.getHashCode(), bitmap);
                        bitmap = rotateBitmap(bitmap, gbcImage);
                        imageView.setImageBitmap(Bitmap.createScaledBitmap(bitmap, bitmap.getWidth() * 6, bitmap.getHeight() * 6, false));

                        frameAdapter[0].setLastSelectedPosition(selectedFrameIndex);
                        frameAdapter[0].notifyDataSetChanged();
                        updateGridView();
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                }
            });
            //Working copy so the search box can filter without touching Utils.sortedPalettes
            ArrayList<GbcPalette> showingPalettes = new ArrayList<>(Utils.sortedPalettes);
            adapterPalette = new CustomGridViewAdapterPalette(context, R.layout.palette_grid_item, showingPalettes, false, false, false);

            for (int i = 0; i < showingPalettes.size(); i++) {
                if (showingPalettes.get(i).getPaletteId().equals(gbcImage.getPaletteId())) {
                    paletteIndex = i;
                    break;
                }
            }
            adapterPalette.setLastSelectedImagePosition(paletteIndex);
            if (gbcImage.getFramePaletteId() == null) {
                paletteIndex = 0;
            } else {
                for (int i = 0; i < showingPalettes.size(); i++) {
                    if (showingPalettes.get(i).getPaletteId().equals(gbcImage.getFramePaletteId())) {
                        paletteIndex = i;
                        break;
                    }
                }
            }
            adapterPalette.setLastSelectedFramePosition(paletteIndex);
            gridViewPalette.setAdapter(adapterPalette);

            gridViewPalette.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override
                public void onItemClick(AdapterView<?> parent, View view,
                                        int palettePosition, long id) {
                    //Action when clicking a palette inside the Dialog
                    //Set the new palette to the gbcImage image or frame
                    if (!keepFrame) {
                        gbcImage.setPaletteId(adapterPalette.getPaletteData().get(palettePosition).getPaletteId());
                        adapterPalette.setLastSelectedImagePosition(palettePosition);

                    } else {
                        gbcImage.setFramePaletteId(adapterPalette.getPaletteData().get(palettePosition).getPaletteId());
                        adapterPalette.setLastSelectedFramePosition(palettePosition);

                    }
                    // Telemetry: palette applied to the image or its frame
                    String appliedPaletteId = adapterPalette.getPaletteData().get(palettePosition).getPaletteId();
                    JSONObject palettePayload = new JSONObject();
                    try {
                        palettePayload.put("palette_id", appliedPaletteId == null ? null : appliedPaletteId.length() > 60 ? appliedPaletteId.substring(0, 60) : appliedPaletteId);
                        palettePayload.put("target", keepFrame ? "frame" : "image");
                        palettePayload.put("multi", false);
                    } catch (JSONException ignored) {
                    }
                    Telemetry.record("palette_applied", palettePayload);
                    try {
                        Bitmap bitmap = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), keepFrame, true);

                        Utils.imageBitmapCache.put(gbcImage.getHashCode(), bitmap);

                        adapterPalette.notifyDataSetChanged();
                        Utils.imageBitmapCache.put(gbcImage.getHashCode(), bitmap);
                        bitmap = rotateBitmap(bitmap, gbcImage);

                        imageView.setImageBitmap(Bitmap.createScaledBitmap(bitmap, bitmap.getWidth() * 6, bitmap.getHeight() * 6, false));
                        updateGridView();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            });
            attachPaletteSearch(etPaletteSearch, showingPalettes, adapterPalette, gridViewPalette);
            if (etPaletteSearch.getText().length() > 0) {
                //The dialog view (and its search text) can outlive a previous
                //opening: re-filter so the carousel matches what is displayed.
                applyPaletteFilter(etPaletteSearch.getText().toString(), showingPalettes, adapterPalette, gridViewPalette,
                        gbcImage.getPaletteId(), gbcImage.getFramePaletteId());
            }
            paletteFrameSelButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (showPalettes) {
                        showPalettes = false;
                        paletteFrameSelButton.setText(context.getString(R.string.btn_show_palettes));
                        gridViewPalette.setVisibility(GONE);
                        etPaletteSearch.setVisibility(GONE);
                        gridViewFrames.setVisibility(VISIBLE);
                        spFrameGroupsImage.setVisibility(VISIBLE);

                    } else {
                        showPalettes = true;
                        paletteFrameSelButton.setText(context.getString(R.string.btn_show_frames));
                        gridViewFrames.setVisibility(GONE);
                        gridViewPalette.setVisibility(VISIBLE);
                        etPaletteSearch.setVisibility(VISIBLE);
                        spFrameGroupsImage.setVisibility(GONE);
                    }
                }
            });
            printButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        if (!connect()) return;
                        usbIoManager.start();
                        port.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);

                        AlertDialog.Builder builder = new AlertDialog.Builder(context);
                        View dialogView = activity.getLayoutInflater().inflate(R.layout.print_dialog, null);
                        tvResponseBytes = dialogView.findViewById(R.id.tvResponseBytes);
                        builder.setView(dialogView);

                        builder.setNegativeButton("Close", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                            }
                        });

                        AlertDialog dialog = builder.create();
                        dialog.show();

                        //PRINT IMAGE
                        PrintOverArduino printOverArduino = new PrintOverArduino();

                        printOverArduino.banner = false;
                        try {
                            List<UsbSerialDriver> availableDrivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager);
                            if (availableDrivers.isEmpty()) {
                                return;
                            }
                            UsbSerialDriver driver = availableDrivers.get(0);
                            List<byte[]> imageByteList = new ArrayList();
                            Bitmap image = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), gbcImage.isLockFrame(), false);

                            //Not rotate wild frames
                            if ((gbcImage.getFrameId() != null && !hashFrames.get(gbcImage.getFrameId()).isWildFrame()) ||
                                    (image.getHeight() > 144 && gbcImage.getRotation() == 2)) {//If image is higher than a normal one, only rotate if it's 180º
                                image = rotateBitmap(image, gbcImage);
                            }

                            //If image is rotated sideways, add 8px on each side to print it in that orientation
                            if (image.getWidth() == 144 && image.getHeight() == 160) {
                                image = addPadding(image, 1, Color.parseColor("#FFFFFF"));
                            }
                            imageByteList.add(Utils.encodeImage(image, "bw"));
                            printOverArduino.sendThreadDelay(connection, driver.getDevice(), tvResponseBytes, imageByteList);
                            JSONObject printPayload = new JSONObject();
                            try {
                                printPayload.put("count", 1);
                                printPayload.put("source", "editor");
                                printPayload.put("success", true);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("photo_printed", printPayload);
                        } catch (Exception e) {
                            tv.append(e.toString());
                            Toast toast = Toast.makeText(context, context.getString(R.string.error_print_image) + e.toString(), Toast.LENGTH_LONG);
                            toast.show();
                            JSONObject printFailPayload = new JSONObject();
                            try {
                                printFailPayload.put("count", 1);
                                printFailPayload.put("source", "editor");
                                printFailPayload.put("success", false);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("photo_printed", printFailPayload);
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            });

            shareButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<GbcImage> sharedList = new ArrayList<>();
                    sharedList.add(gbcImage);
                    showExportOptionsDialog(sharedList, cbCrop.isChecked(), true);
                }
            });
            saveButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    List<GbcImage> saveList = new ArrayList<>();
                    saveList.add(gbcImage);
                    showExportOptionsDialog(saveList, cbCrop.isChecked(), false);
                }
            });

            //Give the image editor most of the available screen width.
            int screenWidth = displayMetrics.widthPixels;
            int desiredWidth = (int) (screenWidth * 0.94);
            Window window = dialog.getWindow();
            if (inlineEditor == null) window.setLayout(desiredWidth, ViewGroup.LayoutParams.WRAP_CONTENT);

            //To only dismiss it instead of cancelling when clicking outside it
            dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
                @Override
                public void onCancel(DialogInterface dialog) {
                    dialog.dismiss();
                }
            });

            if (inlineEditor == null) dialog.show();

        } else {//Multi Edition
            Collections.sort(selectedImages);
            List<Integer> indexesToLoad = new ArrayList<>();
            for (int i : selectedImages) {
                String hashCode = filteredGbcImages.get(i).getHashCode();
                if (Utils.imageBitmapCache.get(hashCode) == null) {
                    indexesToLoad.add(i);
                }
            }
            imageViewMiniIndex = 0;

            LoadingDialog loadingDialog = new LoadingDialog(context, context.getString(R.string.load_cache));
            loadingDialog.showDialog();
            LoadBitmapCacheAsyncTask asyncTask = new LoadBitmapCacheAsyncTask(indexesToLoad, new AsyncTaskCompleteListener<Void>() {
                @Override
                public void onTaskComplete(Void result) {
                    loadingDialog.dismissDialog();
                    globalImageIndex[0] = selectedImages.get(0);

                    keepFrame = false;

                    final Bitmap[] selectedImage = {getOrLoadBitmap(filteredGbcImages.get(globalImageIndex[0]))};
                    // Create custom dialog
                    ImageView imageView = dialog.findViewById(R.id.image_view);
                    GalleryUtils.roundViewCorners(imageView, 10 * context.getResources().getDisplayMetrics().density);
                    LinearLayout layoutSelected = dialog.findViewById(R.id.ly_selected_images);
                    layoutSelected.setVisibility(VISIBLE);
                    List<Bitmap> selectedBitmaps = new ArrayList<>();
                    List<GbcImage> selectedGbcImages = new ArrayList<>();
                    for (int i : selectedImages) {
                        selectedBitmaps.add(getOrLoadBitmap(filteredGbcImages.get(i)));
                        selectedGbcImages.add(filteredGbcImages.get(i));
                    }
                    if (selectedImage[0] == null || selectedBitmaps.contains(null)) {
                        loadingDialog.dismissDialog();
                        Utils.toast(context, context.getString(R.string.error_image_not_ready));
                        return;
                    }
                    selectedImage[0] = rotateBitmap(selectedImage[0], filteredGbcImages.get(globalImageIndex[0]));

                    imageView.setImageBitmap(Bitmap.createScaledBitmap(selectedImage[0], selectedImage[0].getWidth() * 6, selectedImage[0].getHeight() * 6, false));
                    int maxHeight = displayMetrics.heightPixels / 2;//To set the imageview max height as the 50% of the screen, for large images
                    imageView.setMaxHeight(maxHeight);

                    Button printButton = dialog.findViewById(R.id.print_button);
                    if (StaticValues.printingEnabled) {
                        printButton.setVisibility(VISIBLE);
                    } else printButton.setVisibility(GONE);

                    printButton.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            try {
                                if (!connect()) return;
                                port.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
                                usbIoManager.start();

                                AlertDialog.Builder builder = new AlertDialog.Builder(context);
                                View dialogView = activity.getLayoutInflater().inflate(R.layout.print_dialog, null);
                                tvResponseBytes = dialogView.findViewById(R.id.tvResponseBytes);
                                builder.setView(dialogView);

                                builder.setNegativeButton(context.getString(R.string.dialog_close_button), new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface dialog, int which) {
                                    }
                                });

                                AlertDialog dialog = builder.create();
                                dialog.show();
                                //PRINT IMAGE
                                PrintOverArduino printOverArduino = new PrintOverArduino();

                                printOverArduino.banner = false;
                                try {
                                    List<UsbSerialDriver> availableDrivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager);
                                    if (availableDrivers.isEmpty()) {
                                        return;
                                    }
                                    UsbSerialDriver driver = availableDrivers.get(0);
                                    List<byte[]> imageByteList = new ArrayList<>();
                                    for (GbcImage gbcImage : selectedGbcImages) {

                                        Bitmap image = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), gbcImage.isLockFrame(), false);

                                        //Not rotate wild frames
                                        if ((gbcImage.getFrameId() != null && !hashFrames.get(gbcImage.getFrameId()).isWildFrame()) ||
                                                (image.getHeight() > 144 && gbcImage.getRotation() == 2)) {//If image is higher than a normal one, only rotate if it's 180º
                                            image = rotateBitmap(image, gbcImage);
                                        }

                                        //If image is rotated sideways, add 8px on each side to print it in that orientation
                                        if (image.getWidth() == 144 && image.getHeight() == 160) {
                                            image = addPadding(image, 1, Color.parseColor("#FFFFFF"));
                                        }
                                        imageByteList.add(Utils.encodeImage(image, "bw"));


                                    }
                                    printOverArduino.sendThreadDelay(connection, driver.getDevice(), tvResponseBytes, imageByteList);
                                    JSONObject multiPrintPayload = new JSONObject();
                                    try {
                                        multiPrintPayload.put("count", selectedGbcImages.size());
                                        multiPrintPayload.put("source", "editor");
                                        multiPrintPayload.put("success", true);
                                    } catch (JSONException ignored) {
                                    }
                                    Telemetry.record("photo_printed", multiPrintPayload);
                                } catch (Exception e) {
                                    tv.append(e.toString());
                                    Toast toast = Toast.makeText(context, context.getString(R.string.error_print_image) + e.toString(), Toast.LENGTH_LONG);
                                    toast.show();
                                    JSONObject multiPrintFailPayload = new JSONObject();
                                    try {
                                        multiPrintFailPayload.put("count", selectedGbcImages.size());
                                        multiPrintFailPayload.put("source", "editor");
                                        multiPrintFailPayload.put("success", false);
                                    } catch (JSONException ignored) {
                                    }
                                    Telemetry.record("photo_printed", multiPrintFailPayload);
                                }

                            } catch (Exception e) {
                                e.printStackTrace();
                            }
                        }
                    });
                    Button shareButton = dialog.findViewById(R.id.share_button);
                    Button saveButton = dialog.findViewById(R.id.save_button);
                    Button rotateButton = dialog.findViewById(R.id.btnRotate);
                    if (StaticValues.showRotationButton) {
                        rotateButton.setVisibility(VISIBLE);
                    }
                    Button paletteFrameSelButton = dialog.findViewById(R.id.btnPaletteFrame);
                    PaletteCarouselView gridViewPalette = dialog.findViewById(R.id.gridViewPal);
                    //The editor carousel is tall enough to show the palette names
                    //(the live camera carousel keeps the compact square cards).
                    gridViewPalette.setPaletteNamesVisible(true);
                    EditText etPaletteSearch = dialog.findViewById(R.id.etPaletteSearch);
                    GridView gridViewFrames = dialog.findViewById(R.id.gridViewFra);
                    CheckBox cbFrameKeep = dialog.findViewById(R.id.cbFrameKeep);
                    CheckBox cbCrop = dialog.findViewById(R.id.cbCrop);
                    CheckBox cbInvert = dialog.findViewById(R.id.cbInvert);
                    Spinner spFrameGroupsImage = dialog.findViewById(R.id.spFrameGroupsImage);

                    //Working copy so the search box can filter without touching Utils.sortedPalettes
                    ArrayList<GbcPalette> showingPalettesMulti = new ArrayList<>(Utils.sortedPalettes);
                    CustomGridViewAdapterPalette adapterPalette = new CustomGridViewAdapterPalette(context, R.layout.palette_grid_item, showingPalettesMulti, false, false, false);

                    final List<GbcFrame>[] currentlyShowingFrames = new List[]{Utils.framesList};

                    final FramesFragment.CustomGridViewAdapterFrames[] frameAdapter = {new FramesFragment.CustomGridViewAdapterFrames(context, R.layout.frames_row_items, currentlyShowingFrames[0], false, false)};
                    int frameIndex = 0;
                    for (int i = 0; i < Utils.framesList.size(); i++) {
                        if (Utils.framesList.get(i).getFrameId().equals(filteredGbcImages.get(globalImageIndex[0]).getFrameId())) {
                            frameIndex = i;
                            break;
                        }
                    }

                    List<GbcFrame> framesWithNull = new ArrayList<>();
                    framesWithNull.add(null);
                    framesWithNull.addAll(framesList);

                    frameAdapter[0].setLastSelectedPosition(frameIndex);
                    gridViewFrames.setAdapter(frameAdapter[0]);
                    List<String> frameGroupList = new ArrayList<>();
                    frameGroupList.add(context.getString(R.string.sp_all_frame_groups));
                    List<String> frameGroupIds = new ArrayList<>();//To access with index
                    for (LinkedHashMap.Entry<String, String> entry : frameGroupsNames.entrySet()) {
                        frameGroupList.add(entry.getValue() + " (" + entry.getKey() + ")");
                        frameGroupIds.add(entry.getKey());
                    }
                    ArrayAdapter<String> adapter = new ArrayAdapter<>(context,
                            android.R.layout.simple_spinner_item, frameGroupList);

                    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                    spFrameGroupsImage.setAdapter(adapter);

                    spFrameGroupsImage.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                        @Override
                        public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
                            if (i == 0) {
                                //Show all frames
                                currentlyShowingFrames[0] = framesWithNull;
                            } else {
                                String frameGroupId = frameGroupIds.get(i - 1);
                                List<GbcFrame> currentGroupList = new ArrayList<>();
                                for (GbcFrame gbcFrame : Utils.framesList) {
                                    String gbcFrameGroup = gbcFrame.getFrameId().substring(0, gbcFrame.getFrameId().length() - 2);//To remove the numbers at the end, always going to be 2 numbers
                                    if (gbcFrameGroup.equals(frameGroupId)) {
                                        currentGroupList.add(gbcFrame);
                                    }
                                }
                                currentlyShowingFrames[0] = currentGroupList;
                            }

                            frameAdapter[0] = new FramesFragment.CustomGridViewAdapterFrames(context, R.layout.frames_row_items, currentlyShowingFrames[0], false, false);

                            //Set the selected frame if it's in the selected group
                            GbcImage gbcImage = filteredGbcImages.get(globalImageIndex[0]);
                            for (int x = 0; x < currentlyShowingFrames[0].size(); x++) {
                                if (currentlyShowingFrames[0].get(x) == null) {
                                    frameAdapter[0].setLastSelectedPosition(0);

                                } else if (currentlyShowingFrames[0].get(x).getFrameId().equals(gbcImage.getFrameId())) {
                                    frameAdapter[0].setLastSelectedPosition(x);
                                }
                            }
                            gridViewFrames.setAdapter(frameAdapter[0]);
                        }

                        @Override
                        public void onNothingSelected(AdapterView<?> parent) {
                        }
                    });

                    showPalettes = true;
                    Button btn_paperize = dialog.findViewById(R.id.btn_paperize_collage);
                    if (StaticValues.showPaperizeButton) {
                        btn_paperize.setVisibility(VISIBLE);
                    }
                    btn_paperize.setVisibility(GONE);
                    applyDialogTooltips(printButton, btn_paperize, rotateButton, cbCrop, saveButton, shareButton,
                            cbInvert, cbFrameKeep, paletteFrameSelButton);

                    rotateButton.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            int rotation = filteredGbcImages.get(globalImageIndex[0]).getRotation();
                            rotation = (rotation != 0) ? rotation - 1 : 3;
                            for (int i : selectedImages) {
                                GbcImage gbcImage = filteredGbcImages.get(i);
                                gbcImage.setRotation(rotation);
                                new UpdateImageAsyncTask(gbcImage).execute();
                            }
                            JSONObject multiRotatePayload = new JSONObject();
                            try {
                                multiRotatePayload.put("rotation", rotation);
                                multiRotatePayload.put("multi", true);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("photo_rotated", multiRotatePayload);
                            Bitmap showing = getOrLoadBitmap(filteredGbcImages.get(globalImageIndex[0]));
                            if (showing == null) return;
                            showing = rotateBitmap(showing, filteredGbcImages.get(globalImageIndex[0]));
                            imageView.setImageBitmap(Bitmap.createScaledBitmap(showing, showing.getWidth() * 6, showing.getHeight() * 6, false));
                            reloadLayout(layoutSelected, imageView, cbFrameKeep, cbInvert, paletteFrameSelButton, adapterPalette, frameAdapter[0]);

                            updateGridView();
                        }
                    });
                    if (filteredGbcImages.get(globalImageIndex[0]).getTags().contains(FILTER_SUPER_FAVOURITE)) {
                        imageView.setBackgroundColor(context.getColor(R.color.star_color));
                    } else if (filteredGbcImages.get(globalImageIndex[0]).getTags().contains(FILTER_FAVOURITE)) {
                        imageView.setBackgroundColor(context.getColor(R.color.favorite));
                    }
                    if (filteredGbcImages.get(globalImageIndex[0]).isLockFrame()) {
                        keepFrame = true;
                        cbFrameKeep.setChecked(true);
                    }

                    if (!keepFrame && filteredGbcImages.get(globalImageIndex[0]).isInvertPalette()) {
                        cbInvert.setChecked(true);
                    } else if (keepFrame && filteredGbcImages.get(globalImageIndex[0]).isInvertFramePalette()) {
                        cbInvert.setChecked(true);
                    }
                    cbInvert.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            JSONObject multiInvertPayload = new JSONObject();
                            try {
                                multiInvertPayload.put("checked", cbInvert.isChecked());
                                multiInvertPayload.put("target", keepFrame ? "frame" : "image");
                                multiInvertPayload.put("multi", true);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("invert_toggled", multiInvertPayload);
                            for (int i : selectedImages) {
                                GbcImage gbcImage = filteredGbcImages.get(i);
                                if (!keepFrame) {
                                    gbcImage.setInvertPalette(cbInvert.isChecked());
                                } else
                                    gbcImage.setInvertFramePalette(cbInvert.isChecked());
                                try {
                                    Bitmap bitmap;
                                    if (!keepFrame)
                                        bitmap = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertPalette(), keepFrame, true);
                                    else
                                        bitmap = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), keepFrame, true);
                                    Utils.imageBitmapCache.put(gbcImage.getHashCode(), bitmap);
                                } catch (IOException e) {
                                    e.printStackTrace();
                                }
                            }
                            Bitmap showing = getOrLoadBitmap(filteredGbcImages.get(globalImageIndex[0]));
                            if (showing == null) return;
                            showing = rotateBitmap(showing, filteredGbcImages.get(globalImageIndex[0]));
                            imageView.setImageBitmap(Bitmap.createScaledBitmap(showing, showing.getWidth() * 6, showing.getHeight() * 6, false));
                            reloadLayout(layoutSelected, imageView, cbFrameKeep, cbInvert, paletteFrameSelButton, adapterPalette, frameAdapter[0]);
                            updateGridView();
                        }
                    });
                    for (int i = 0; i < Utils.framesList.size(); i++) {
                        if (Utils.framesList.get(i).getFrameId().equals(filteredGbcImages.get(globalImageIndex[0]).getFrameId())) {
                            frameIndex = i;
                            break;
                        }
                    }

                    frameAdapter[0].setLastSelectedPosition(frameIndex);
                    gridViewFrames.setAdapter(frameAdapter[0]);

                    imageView.setOnClickListener(new View.OnClickListener() {
                        private int clickCount = 0;
                        private final Handler handler = new Handler();
                        private final Runnable runnable = new Runnable() {
                            @Override
                            public void run() {
                                // Dismissed while the double-tap timer was pending
                                if (imageView == null || dialog == null || !dialog.isShowing()) return;
                                if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
                                //Single tap action
                                BigImageDialog bigImageDialog = new BigImageDialog(filteredGbcImages, context, activity);
                                bigImageDialog.showBigImageDialogMultipleImages(selectedImages, imageView, dialog);
                                clickCount = 0;
                            }
                        };

                        @Override
                        public void onClick(View v) {
                            List<Integer> indexesToRemove = new ArrayList<>();
                            clickCount++;
                            if (clickCount == 1) {
                                // Start timer to detect the double tap
                                handler.postDelayed(runnable, 300);
                            } else if (clickCount == 2) {
                                // Stop timer and make double tap action
                                handler.removeCallbacks(runnable);
                                //Get the favorite status of the first selected image
                                boolean isFav = filteredGbcImages.get(globalImageIndex[0]).getTags().contains(FILTER_FAVOURITE);
                                boolean isSuperFav = filteredGbcImages.get(globalImageIndex[0]).getTags().contains(FILTER_SUPER_FAVOURITE);

                                for (int i : selectedImages) {
                                    if (isSuperFav) {
                                        HashSet<String> tags = filteredGbcImages.get(i).getTags();
                                        for (Iterator<String> iter = tags.iterator(); iter.hasNext(); ) {
                                            String tag = iter.next();
                                            if (tag.equals(FILTER_FAVOURITE)) {
                                                iter.remove();
                                            }
                                            if (tag.equals(FILTER_SUPER_FAVOURITE)) {
                                                iter.remove();
                                            }
                                            filteredGbcImages.get(i).setTags(tags);
                                            imageView.setBackgroundColor(context.getColor(R.color.white));
                                            indexesToRemove.add(i);
                                        }

                                    } else if (isFav && !isSuperFav) {
                                        filteredGbcImages.get(i).addTag(FILTER_SUPER_FAVOURITE);
                                        imageView.setBackgroundColor(context.getColor(R.color.star_color));
                                    } else {
                                        filteredGbcImages.get(i).addTag(FILTER_FAVOURITE);
                                        imageView.setBackgroundColor(context.getColor(R.color.favorite));

                                    }
                                    retrieveTags(gbcImagesList);
                                    //To save the image with the favorite tag to the database
                                    new UpdateImageAsyncTask(filteredGbcImages.get(i)).execute();
                                }
                                if (!selectedFilterTags.isEmpty()) {
                                    dialog.dismiss();
                                }
                                if (selectionMode[0] && !selectedFilterTags.isEmpty()) {
                                    for (int i = indexesToRemove.size(); i > 0; i--) {
                                        filteredGbcImages.remove(indexesToRemove.get(i - 1));
                                    }
                                    selectedImages.clear();
                                    showEditMenuButton = false;
                                    if (StaticValues.fab != null) StaticValues.fab.hide();
                                    selectionMode[0] = false;
                                    activity.invalidateOptionsMenu();
                                }

                                reloadLayout(layoutSelected, imageView, cbFrameKeep, cbInvert, paletteFrameSelButton, adapterPalette, frameAdapter[0]);
                                clickCount = 0;
                                updateGridView();
                            }
                        }
                    });

                    //If Image is not 144 pixels high (regular camera image), like panoramas, I remove the frames selector
                    GbcFrame gbcFrame = hashFrames.get(filteredGbcImages.get(globalImageIndex[0]).getFrameId());
                    if (gbcFrame == null) {
                        if (selectedImage[0].getHeight() != 144 && selectedImage[0].getHeight() != 160 && selectedImage[0].getHeight() != 224) {
                            cbFrameKeep.setVisibility(GONE);
                            paletteFrameSelButton.setVisibility(GONE);
                        }
                    }

                    cbFrameKeep.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (keepFrame) {
                                keepFrame = false;
                                if (filteredGbcImages.get(globalImageIndex[0]).isInvertPalette()) {
                                    cbInvert.setChecked(true);
                                } else cbInvert.setChecked(false);
                            } else {
                                keepFrame = true;
                                if (filteredGbcImages.get(globalImageIndex[0]).isInvertFramePalette()) {
                                    cbInvert.setChecked(true);
                                } else cbInvert.setChecked(false);
                            }
                            JSONObject multiLockPayload = new JSONObject();
                            try {
                                multiLockPayload.put("locked", keepFrame);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("lock_frame_toggled", multiLockPayload);
                            for (int i : selectedImages) {
                                GbcImage gbcImage = filteredGbcImages.get(i);
                                //In case in the multiselect there are bigger images than standard
                                gbcImage.setLockFrame(keepFrame);
                                try {
                                    Bitmap bitmap = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), keepFrame, true);
                                    Utils.imageBitmapCache.put(filteredGbcImages.get(i).getHashCode(), bitmap);
                                } catch (IOException e) {
                                    e.printStackTrace();
                                }

                            }
                            Bitmap showing = getOrLoadBitmap(filteredGbcImages.get(globalImageIndex[0]));
                            if (showing == null) return;
                            showing = rotateBitmap(showing, filteredGbcImages.get(globalImageIndex[0]));

                            imageView.setImageBitmap(Bitmap.createScaledBitmap(showing, showing.getWidth() * 6, showing.getHeight() * 6, false));
                            reloadLayout(layoutSelected, imageView, cbFrameKeep, cbInvert, paletteFrameSelButton, adapterPalette, frameAdapter[0]);

                            updateGridView();
                        }
                    });

                    gridViewFrames.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                        @Override
                        public void onItemClick(AdapterView<?> parent, View view, int selectedFrameIndex, long id) {
                            //Action when clicking a frame inside the Dialog

                            // Telemetry: frame applied to every selected image
                            GbcFrame pickedFrame = currentlyShowingFrames[0].get(selectedFrameIndex);
                            String appliedFrameId = pickedFrame == null ? null : pickedFrame.getFrameId();
                            JSONObject multiFramePayload = new JSONObject();
                            try {
                                multiFramePayload.put("frame_id", appliedFrameId == null ? null : appliedFrameId.length() > 60 ? appliedFrameId.substring(0, 60) : appliedFrameId);
                                multiFramePayload.put("multi", true);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("frame_applied", multiFramePayload);

                            try {
                                for (int i : selectedImages) {
                                    GbcImage gbcImage = filteredGbcImages.get(i);
                                    String frameId = null;
                                    if (currentlyShowingFrames[0].get(selectedFrameIndex) != null) {
                                        frameId = currentlyShowingFrames[0].get(selectedFrameIndex).getFrameId();
                                    }
                                    Bitmap framed = frameChange(gbcImage, frameId, gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), gbcImage.isLockFrame(), true);
                                    Utils.imageBitmapCache.put(filteredGbcImages.get(i).getHashCode(), framed);
                                }
                            } catch (IOException e) {
                                e.printStackTrace();
                            }

                            Bitmap showing = getOrLoadBitmap(filteredGbcImages.get(globalImageIndex[0]));
                            if (showing == null) return;
                            showing = rotateBitmap(showing, filteredGbcImages.get(globalImageIndex[0]));

                            imageView.setImageBitmap(Bitmap.createScaledBitmap(showing, showing.getWidth() * 6, showing.getHeight() * 6, false));
                            frameAdapter[0].setLastSelectedPosition(selectedFrameIndex);
                            frameAdapter[0].notifyDataSetChanged();
                            reloadLayout(layoutSelected, imageView, cbFrameKeep, cbInvert, paletteFrameSelButton, adapterPalette, frameAdapter[0]);

                            updateGridView();
                        }
                    });
                    int paletteIndex = 0;
                    for (int i = 0; i < showingPalettesMulti.size(); i++) {
                        if (showingPalettesMulti.get(i).getPaletteId().equals(filteredGbcImages.get(globalImageIndex[0]).getPaletteId())) {
                            paletteIndex = i;
                            break;
                        }
                    }
                    adapterPalette.setLastSelectedImagePosition(paletteIndex);
                    if (filteredGbcImages.get(globalImageIndex[0]).getFramePaletteId() == null) {
                        paletteIndex = 0;
                    } else {
                        for (int i = 0; i < showingPalettesMulti.size(); i++) {
                            if (showingPalettesMulti.get(i).getPaletteId().equals(filteredGbcImages.get(globalImageIndex[0]).getFramePaletteId())) {
                                paletteIndex = i;
                                break;
                            }
                        }
                    }
                    adapterPalette.setLastSelectedFramePosition(paletteIndex);
                    gridViewPalette.setAdapter(adapterPalette);
                    gridViewPalette.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                        @Override
                        public void onItemClick(AdapterView<?> parent, View view, int palettePosition, long id) {
                            //Action when clicking a palette inside the Dialog

                            if (!keepFrame) {
                                filteredGbcImages.get(globalImageIndex[0]).setPaletteId(adapterPalette.getPaletteData().get(palettePosition).getPaletteId());
                                adapterPalette.setLastSelectedImagePosition(palettePosition);
                            } else {
                                filteredGbcImages.get(globalImageIndex[0]).setFramePaletteId(adapterPalette.getPaletteData().get(palettePosition).getPaletteId());
                                adapterPalette.setLastSelectedFramePosition(palettePosition);
                            }
                            // Telemetry: palette applied to every selected image
                            String multiPaletteId = adapterPalette.getPaletteData().get(palettePosition).getPaletteId();
                            JSONObject multiPalettePayload = new JSONObject();
                            try {
                                multiPalettePayload.put("palette_id", multiPaletteId == null ? null : multiPaletteId.length() > 60 ? multiPaletteId.substring(0, 60) : multiPaletteId);
                                multiPalettePayload.put("target", keepFrame ? "frame" : "image");
                                multiPalettePayload.put("multi", true);
                            } catch (JSONException ignored) {
                            }
                            Telemetry.record("palette_applied", multiPalettePayload);
                            boolean showingImageIsLockFrame = filteredGbcImages.get(globalImageIndex[0]).isLockFrame();
                            boolean showingImageIsInvertedImage = filteredGbcImages.get(globalImageIndex[0]).isInvertPalette();
                            boolean showingImageIsInvertedFrame = filteredGbcImages.get(globalImageIndex[0]).isInvertFramePalette();
                            String imagePaletteId = filteredGbcImages.get(globalImageIndex[0]).getPaletteId();
                            String framePaletteId = filteredGbcImages.get(globalImageIndex[0]).getFramePaletteId();

                            //setting the same frame and image palette, and also same settings for lockFrame and Invert palette for every image (frame will still be the same as before)
                            for (int i : selectedImages) {
                                GbcImage gbcImage = filteredGbcImages.get(i);
                                gbcImage.setLockFrame(showingImageIsLockFrame);
                                gbcImage.setInvertPalette(showingImageIsInvertedImage);
                                gbcImage.setInvertFramePalette(showingImageIsInvertedFrame);
                                gbcImage.setPaletteId(imagePaletteId);
                                gbcImage.setFramePaletteId(framePaletteId);
                                try {
                                    Bitmap bitmap = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), keepFrame, true);
                                    Utils.imageBitmapCache.put(filteredGbcImages.get(i).getHashCode(), bitmap);
                                } catch (IOException e) {
                                    e.printStackTrace();
                                }


                            }
                            adapterPalette.notifyDataSetChanged();
                            reloadLayout(layoutSelected, imageView, cbFrameKeep, cbInvert, paletteFrameSelButton, adapterPalette, frameAdapter[0]);
                            Bitmap showing = getOrLoadBitmap(filteredGbcImages.get(globalImageIndex[0]));
                            if (showing == null) return;
                            showing = rotateBitmap(showing, filteredGbcImages.get(globalImageIndex[0]));

                            imageView.setImageBitmap(Bitmap.createScaledBitmap(showing, showing.getWidth() * 6, showing.getHeight() * 6, false));
                            updateGridView();
                        }
                    });
                    attachPaletteSearch(etPaletteSearch, showingPalettesMulti, adapterPalette, gridViewPalette);
                    if (etPaletteSearch.getText().length() > 0) {
                        //The dialog view (and its search text) can outlive a previous
                        //opening: re-filter so the carousel matches what is displayed.
                        applyPaletteFilter(etPaletteSearch.getText().toString(), showingPalettesMulti, adapterPalette, gridViewPalette,
                                filteredGbcImages.get(globalImageIndex[0]).getPaletteId(),
                                filteredGbcImages.get(globalImageIndex[0]).getFramePaletteId());
                    }

                    paletteFrameSelButton.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (showPalettes) {
                                showPalettes = false;
                                paletteFrameSelButton.setText(context.getString(R.string.btn_show_palettes));
                                gridViewPalette.setVisibility(GONE);
                                etPaletteSearch.setVisibility(GONE);
                                gridViewFrames.setVisibility(VISIBLE);
                                spFrameGroupsImage.setVisibility(VISIBLE);

                            } else {
                                showPalettes = true;
                                paletteFrameSelButton.setText(context.getString(R.string.btn_show_frames));
                                gridViewFrames.setVisibility(GONE);
                                gridViewPalette.setVisibility(VISIBLE);
                                etPaletteSearch.setVisibility(VISIBLE);
                                spFrameGroupsImage.setVisibility(GONE);

                            }
                        }
                    });
                    shareButton.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            List<GbcImage> sharedList = new ArrayList<>();
                            for (int i : selectedImages) {
                                GbcImage gbcImage = filteredGbcImages.get(i);
                                sharedList.add(gbcImage);
                            }
                            showExportOptionsDialog(sharedList, cbCrop.isChecked(), true);
                        }
                    });
                    saveButton.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            showExportOptionsDialog(selectedGbcImages, cbCrop.isChecked(), false);
                        }
                    });

                    int screenWidth = displayMetrics.widthPixels;
                    int desiredWidth = (int) (screenWidth * 0.8);
                    Window window = dialog.getWindow();
                    window.setLayout(desiredWidth, ViewGroup.LayoutParams.WRAP_CONTENT);

                    //To only dismiss it instead of cancelling when clicking outside it
                    dialog.setOnCancelListener(new DialogInterface.OnCancelListener() {
                        @Override
                        public void onCancel(DialogInterface dialog) {
                            dialog.dismiss();
                        }
                    });
                    reloadLayout(layoutSelected, imageView, cbFrameKeep, cbInvert, paletteFrameSelButton, adapterPalette, frameAdapter[0]);
                }

            });
            asyncTask.execute();

            dialog.show();
            customGridViewAdapterImage.notifyDataSetChanged();
        }
    }

    /**
     * Attaches (or re-attaches) the palette search box of the editor dialog.
     * The shared dialog view keeps its text across openings; the previous
     * watcher is removed first so the box always filters the current data set.
     */
    private void attachPaletteSearch(EditText field, ArrayList<GbcPalette> showingPalettes,
                                     CustomGridViewAdapterPalette adapter, PaletteCarouselView carousel) {
        if (paletteSearchWatcher != null && paletteSearchWatchedView != null) {
            paletteSearchWatchedView.removeTextChangedListener(paletteSearchWatcher);
        }
        if (paletteSearchPending != null) {
            paletteSearchHandler.removeCallbacks(paletteSearchPending);
            paletteSearchPending = null;
        }
        paletteSearchWatchedView = field;
        paletteSearchWatcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                final String query = s.toString();
                if (paletteSearchPending != null) {
                    paletteSearchHandler.removeCallbacks(paletteSearchPending);
                }
                paletteSearchPending = () -> {
                    paletteSearchPending = null;
                    GbcImage current = filteredGbcImages.get(globalImageIndex[0]);
                    applyPaletteFilter(query, showingPalettes, adapter, carousel,
                            current.getPaletteId(), current.getFramePaletteId());
                };
                paletteSearchHandler.postDelayed(paletteSearchPending, 150);
            }
        };
        field.addTextChangedListener(paletteSearchWatcher);
    }

    /**
     * Rebuilds the palette list shown in the editor carousel from
     * Utils.sortedPalettes, keeping only the palettes whose name or id
     * matches the query, and restores the selected image/frame highlights.
     */
    private void applyPaletteFilter(String query, ArrayList<GbcPalette> showingPalettes,
                                    CustomGridViewAdapterPalette adapter, PaletteCarouselView carousel,
                                    String imagePaletteId, String framePaletteId) {
        String q = query == null ? "" : query.trim().toLowerCase();
        showingPalettes.clear();
        for (GbcPalette palette : Utils.sortedPalettes) {
            if (q.isEmpty()) {
                showingPalettes.add(palette);
                continue;
            }
            String name = palette.getPaletteName();
            String paletteId = palette.getPaletteId();
            if ((name != null && name.toLowerCase().contains(q))
                    || (paletteId != null && paletteId.toLowerCase().contains(q))) {
                showingPalettes.add(palette);
            }
        }
        int imagePosition = -1;
        int framePosition = framePaletteId == null ? 0 : -1;
        for (int i = 0; i < showingPalettes.size(); i++) {
            String paletteId = showingPalettes.get(i).getPaletteId();
            if (imagePosition < 0 && paletteId.equals(imagePaletteId)) {
                imagePosition = i;
            }
            if (framePosition < 0 && paletteId.equals(framePaletteId)) {
                framePosition = i;
            }
        }
        adapter.setLastSelectedImagePosition(imagePosition);
        adapter.setLastSelectedFramePosition(framePosition);
        carousel.setAdapter(adapter);
    }

    public static void fastImageChange() {

        // The image dialog was dismissed while an update task was still
        // running: its views were released, there is nothing to refresh.
        if (imageView == null) {
            return;
        }
        // The static views outlive the dialog instance: the context comes
        // from the view that is about to be refreshed, not from a field
        // that would hold the Activity for the process life.
        Context refreshContext = imageView.getContext();

        if (currentPage != lastPage) {
            globalImageIndex[0] = position + (currentPage * itemsPerPage);
        } else {
            globalImageIndex[0] = filteredGbcImages.size() - (itemsPerPage - position);
        }
        //Put the last seen image as this one
        lastSeenGalleryImage = globalImageIndex[0];
        gbcImage = filteredGbcImages.get(globalImageIndex[0]);

        selectedImage[0] = getOrLoadBitmap(gbcImage);
        if (selectedImage[0] == null) {
            Utils.toast(refreshContext, refreshContext.getString(R.string.error_image_not_ready));
            return;
        }
        selectedImage[0] = rotateBitmap(selectedImage[0], gbcImage);

        imageView.setImageBitmap(Bitmap.createScaledBitmap(selectedImage[0],
                selectedImage[0].getWidth() * 6, selectedImage[0].getHeight() * 6, false));

        if (gbcImage.getTags().contains(FILTER_SUPER_FAVOURITE)) {
            imageView.setBackgroundColor(refreshContext.getColor(R.color.star_color));
        } else if (gbcImage.getTags().contains(FILTER_FAVOURITE)) {
            imageView.setBackgroundColor(refreshContext.getColor(R.color.favorite));
        } else {
            imageView.setBackgroundColor(refreshContext.getColor(R.color.imageview_bg));
        }

        //If Image is not 144 pixels high (regular camera image), like panoramas, I remove the frames selector
        if (selectedImage[0].getHeight() != 144 && selectedImage[0].getHeight() != 160 && selectedImage[0].getHeight() != 224) {
            cbFrameKeep.setVisibility(GONE);
            paletteFrameSelButton.setVisibility(GONE);
            showPalettes = true;
            paletteFrameSelButton.setText(refreshContext.getString(R.string.btn_show_frames));
            gridViewFrames.setVisibility(GONE);
            gridViewPalette.setVisibility(VISIBLE);
            if (etPaletteSearch != null) etPaletteSearch.setVisibility(VISIBLE);
            spFrameGroupsImage.setVisibility(GONE);
        } else {
            cbFrameKeep.setVisibility(VISIBLE);
            paletteFrameSelButton.setVisibility(VISIBLE);
        }
        spFrameGroupsImage.setSelection(0);

        for (int i = 0; i < framesList.size(); i++) {
            if (framesList.get(i).getFrameId().equals(gbcImage.getFrameId())) {
                frameIndex = i;
                break;
            }
        }
        frameAdapter[0].setLastSelectedPosition(frameIndex + 1);
        frameAdapter[0].notifyDataSetChanged();

        //Search within the list the carousel is actually showing (it may be filtered)
        ArrayList<GbcPalette> showingPalettes = adapterPalette.getPaletteData();
        for (int i = 0; i < showingPalettes.size(); i++) {
            if (showingPalettes.get(i).getPaletteId().equals(gbcImage.getPaletteId())) {
                paletteIndex = i;
                break;
            }
        }
        adapterPalette.setLastSelectedImagePosition(paletteIndex);

        if (gbcImage.getFramePaletteId() == null) {
            paletteIndex = 0;
        } else {
            for (int i = 0; i < showingPalettes.size(); i++) {

                if (showingPalettes.get(i).getPaletteId().equals(gbcImage.getFramePaletteId())) {
                    paletteIndex = i;
                    break;
                }
            }
        }
        adapterPalette.setLastSelectedFramePosition(paletteIndex);
        adapterPalette.notifyDataSetChanged();

        if (gbcImage.isLockFrame()) {
            keepFrame = true;
            cbFrameKeep.setChecked(true);
        } else {
            keepFrame = false;
            cbFrameKeep.setChecked(false);
        }

        if (!keepFrame && gbcImage.isInvertPalette()) {
            cbInvert.setChecked(true);
        } else if (keepFrame && gbcImage.isInvertFramePalette()) {
            cbInvert.setChecked(true);
        } else {
            cbInvert.setChecked(false);
        }

    }

    private void changeImage(boolean prevImage, int globalImageIndex) {
        //Touching 2/3 superior part of the exterior of the dialog
        boolean updateOutside = false; //Because updatingFromChangeImage changes in an asynctask and it's status not to be trusted
        if (!prevImage) {//Touching right part of the screen outside dialog
            if (position == itemsPerPage - 1 && currentPage != lastPage) {
                //We are at the end of the current page.
                //Do a nextPage and select first item if possible
                updatingFromChangeImage = true;
                updateOutside = true;
                position = 0;
                isChanging = true;
                nextPage();
            }
            if (globalImageIndex < filteredGbcImages.size() - 1) {
                if (!updateOutside) {
                    position++;
                    fastImageChange();
                }
            } else {
                toast(context, context.getString(R.string.toast_last_image));
            }
        } else {//Touching left part of the screen outside dialog
            if (position == 0 && currentPage != 0) {
                updatingFromChangeImage = true;
                updateOutside = true;
                position = StaticValues.imagesPage - 1;
                isChanging = true;
                prevPage();
            }
            if (globalImageIndex > 0) {
                if (!updateOutside) {
                    position--;
                    fastImageChange();
                }
            } else {
                toast(context, context.getString(R.string.toast_first_image));
            }
        }
    }

    private boolean connect() {
        manager = (UsbManager) activity.getSystemService(Context.USB_SERVICE);
        SerialConnectHelper.OpenedPort opened =
                SerialConnectHelper.openFirstSerialPort(activity, tv, this);
        if (opened.outcome == SerialConnectHelper.OpenedPort.OPEN_FAILED) {
            connection = null;
        } else if (opened.outcome == SerialConnectHelper.OpenedPort.PORT_ERROR) {
            port = null;
            connection = null;
            usbIoManager = null;
        }
        if (opened.outcome != SerialConnectHelper.OpenedPort.OK) return false;
        port = opened.port;
        connection = opened.connection;
        usbIoManager = opened.ioManager;
        return true;
    }

    private void reloadLayout(LinearLayout layoutSelected, ImageView imageView, CheckBox
            keepFrameCb, CheckBox invertCb, Button
                                      paletteFrameSelButton, CustomGridViewAdapterPalette
                                      adapterPalette, FramesFragment.CustomGridViewAdapterFrames frameAdapter) {
        layoutSelected.removeAllViews();
        List<ImageView> imageViewList = new ArrayList<>();
        for (int i = 0; i < selectedImages.size(); i++) {
            GbcImage gbcImage = filteredGbcImages.get(selectedImages.get(i));
            ImageView imageViewMini = new ImageView(context);
            imageViewMini.setId(i);
            imageViewMini.setPadding(5, 5, 5, 5);
            Bitmap image = getOrLoadBitmap(gbcImage);
            if (image == null) continue;
            imageViewMini.setImageBitmap(rotateBitmap(image, gbcImage));
            GalleryUtils.roundViewCorners(imageViewMini, 10 * context.getResources().getDisplayMetrics().density);
            if (gbcImage.getTags().contains(FILTER_SUPER_FAVOURITE)) {
                imageViewMini.setBackgroundColor(context.getColor(R.color.star_color));
            } else if (gbcImage.getTags().contains(FILTER_FAVOURITE)) {
                imageViewMini.setBackgroundColor(context.getColor(R.color.favorite));
            }
            if (i == imageViewMiniIndex) {
                imageViewMini.setBackgroundColor(context.getColor(R.color.teal_700));
            }
            imageViewList.add(imageViewMini);
            imageViewMini.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    int imageViewId = view.getId(); // Get the ImageView id
                    Bitmap image = getOrLoadBitmap(gbcImage);
                    if (image == null) return;
                    if (image.getHeight() != 144 && image.getHeight() != 160 && image.getHeight() != 224) {
                        keepFrameCb.setVisibility(GONE);
                        paletteFrameSelButton.setVisibility(GONE);
                    } else {
                        keepFrameCb.setVisibility(VISIBLE);
                        paletteFrameSelButton.setVisibility(VISIBLE);
                    }
                    image = rotateBitmap(image, gbcImage);
                    imageViewMiniIndex = imageViewId;
                    imageView.setImageBitmap(Bitmap.createScaledBitmap(image, image.getWidth() * 6, image.getHeight() * 6, false));
                    globalImageIndex[0] = selectedImages.get(imageViewId);
                    boolean isFav = gbcImage.getTags().contains(FILTER_FAVOURITE);
                    boolean isSuperFav = gbcImage.getTags().contains(FILTER_SUPER_FAVOURITE);

                    for (int i = 0; i < selectedImages.size(); i++) {
                        GbcImage gbcImage = filteredGbcImages.get(selectedImages.get(i));

                        if (i == imageViewMiniIndex) {
                            imageViewList.get(i).setBackgroundColor(context.getColor(R.color.teal_700));
                        } else if (gbcImage.getTags().contains(FILTER_SUPER_FAVOURITE)) {
                            imageViewList.get(i).setBackgroundColor(context.getColor(R.color.star_color));
                        } else if (gbcImage.getTags().contains(FILTER_FAVOURITE)) {
                            imageViewList.get(i).setBackgroundColor(context.getColor(R.color.favorite));
                        } else {
                            imageViewList.get(i).setBackgroundColor(context.getColor(R.color.white));
                        }
                    }
                    if (isSuperFav) {
                        imageView.setBackgroundColor(context.getColor(R.color.star_color));

                    } else if (isFav) {
                        imageView.setBackgroundColor(context.getColor(R.color.favorite));

                    } else {
                        imageView.setBackgroundColor(context.getColor(R.color.white));
                    }
                    if (gbcImage.isLockFrame()) {
                        keepFrameCb.setChecked(true);
                    } else keepFrameCb.setChecked(false);
                    if (!keepFrameCb.isChecked()) {
                        if (gbcImage.isInvertPalette()) {
                            invertCb.setChecked(true);
                        } else invertCb.setChecked(false);
                    } else {
                        if (gbcImage.isInvertFramePalette()) {
                            invertCb.setChecked(true);
                        } else invertCb.setChecked(false);
                    }
                    int paletteIndex = 0;

                    //Search within the list the carousel is actually showing (it may be filtered)
                    ArrayList<GbcPalette> showingPalettes = adapterPalette.getPaletteData();
                    for (int i = 0; i < showingPalettes.size(); i++) {
                        if (showingPalettes.get(i).getPaletteId().equals(filteredGbcImages.get(globalImageIndex[0]).getPaletteId())) {
                            paletteIndex = i;
                            break;
                        }
                    }
                    adapterPalette.setLastSelectedImagePosition(paletteIndex);
                    if (filteredGbcImages.get(globalImageIndex[0]).getFramePaletteId() == null) {
                        paletteIndex = 0;
                    } else {
                        for (int i = 0; i < showingPalettes.size(); i++) {

                            if (showingPalettes.get(i).getPaletteId().equals(filteredGbcImages.get(globalImageIndex[0]).getFramePaletteId())) {
                                paletteIndex = i;
                                break;
                            }
                        }
                    }
                    adapterPalette.setLastSelectedFramePosition(paletteIndex);
                    adapterPalette.notifyDataSetChanged();
                    int frameIndex = 0;
                    for (int i = 0; i < Utils.framesList.size(); i++) {
                        if (Utils.framesList.get(i).getFrameId().equals(filteredGbcImages.get(globalImageIndex[0]).getFrameId())) {
                            frameIndex = i;
                            break;
                        }
                    }

                    frameAdapter.setLastSelectedPosition(frameIndex);
                    frameAdapter.notifyDataSetChanged();
                }
            });
            layoutSelected.addView(imageViewMini);
        }
    }

    private void showExportOptionsDialog(List<GbcImage> images, boolean crop, boolean share) {
        // Delegates to the shared implementation in GalleryUtils
        GalleryUtils.showExportOptionsDialog(activity, context, images, crop, share);
    }

    private void applyDialogTooltips(View printButton, View paperizeButton, View rotateButton, View cropButton,
                                     View saveButton, View shareButton, View invertButton, View keepFrameButton,
                                     View paletteFrameButton) {
        setTooltip(printButton, R.string.tooltip_print_image);
        setTooltip(paperizeButton, R.string.tooltip_paperize_image);
        setTooltip(rotateButton, R.string.tooltip_rotate_image);
        setTooltip(cropButton, R.string.tooltip_crop_image);
        setTooltip(saveButton, R.string.tooltip_save_image);
        setTooltip(shareButton, R.string.tooltip_share_image);
        setTooltip(invertButton, R.string.tooltip_invert_palette);
        setTooltip(keepFrameButton, R.string.tooltip_keep_frame_color);
        setTooltip(paletteFrameButton, R.string.tooltip_toggle_palette_frame);
    }

    private void setTooltip(View view, int resId) {
        if (view == null) {
            return;
        }
        String tooltip = context.getString(resId);
        TooltipCompat.setTooltipText(view, tooltip);
        view.setContentDescription(tooltip);
    }


    @Override
    public void onNewData(byte[] data) {
        String finalHexString = SerialConnectHelper.toSpacedHexString(data);
        Activity currentActivity = activity;
        TextView responseView = tvResponseBytes;
        if (currentActivity == null || currentActivity.isFinishing() || currentActivity.isDestroyed()
                || responseView == null) return;
        currentActivity.runOnUiThread(() -> {
            responseView.append(finalHexString);
        });
    }

    @Override
    public void onRunError(Exception e) {

    }
}