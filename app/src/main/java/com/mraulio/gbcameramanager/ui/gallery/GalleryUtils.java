package com.mraulio.gbcameramanager.ui.gallery;

import static com.mraulio.gbcameramanager.utils.StaticValues.DEFAULT_FRAME_MARGIN;
import static com.mraulio.gbcameramanager.utils.StaticValues.FILTER_DUPLICATED;
import static com.mraulio.gbcameramanager.utils.StaticValues.FILTER_FAVOURITE;
import static com.mraulio.gbcameramanager.utils.StaticValues.FILTER_SUPER_FAVOURITE;
import static com.mraulio.gbcameramanager.utils.StaticValues.FILTER_TRANSFORMED;
import static com.mraulio.gbcameramanager.utils.StaticValues.SORT_MODE.*;
import static com.mraulio.gbcameramanager.utils.StaticValues.TAG_DUPLICATED;
import static com.mraulio.gbcameramanager.utils.StaticValues.TAG_FAVOURITE;
import static com.mraulio.gbcameramanager.utils.StaticValues.TAG_SUPER_FAVOURITE;
import static com.mraulio.gbcameramanager.utils.StaticValues.TAG_TRANSFORMED;
import static com.mraulio.gbcameramanager.utils.StaticValues.WILD_FRAME_MARGIN;
import static com.mraulio.gbcameramanager.utils.StaticValues.dateLocale;
import static com.mraulio.gbcameramanager.utils.StaticValues.dateFilter;
import static com.mraulio.gbcameramanager.utils.StaticValues.db;
import static com.mraulio.gbcameramanager.utils.StaticValues.exportSquare;
import static com.mraulio.gbcameramanager.utils.StaticValues.filterByDate;
import static com.mraulio.gbcameramanager.utils.StaticValues.filterMonth;
import static com.mraulio.gbcameramanager.utils.StaticValues.filterYear;
import static com.mraulio.gbcameramanager.utils.StaticValues.sortDescending;
import static com.mraulio.gbcameramanager.utils.StaticValues.sortMode;
import static com.mraulio.gbcameramanager.utils.StaticValues.sortModeEnum;
import static com.mraulio.gbcameramanager.utils.StaticValues.inclusiveTags;

import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.currentPage;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.diskCache;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.editor;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.galleryActivity;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.hiddenFilterTags;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.selectedFilterTags;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.updateGridView;
import static com.mraulio.gbcameramanager.ui.gallery.MetadataValues.metadataTexts;
import static com.mraulio.gbcameramanager.utils.Utils.gbcImagesList;
import static com.mraulio.gbcameramanager.utils.Utils.hashFrames;
import static com.mraulio.gbcameramanager.utils.Utils.hashPalettes;
import static com.mraulio.gbcameramanager.utils.Utils.retrieveTags;
import static com.mraulio.gbcameramanager.utils.Utils.rotateBitmap;
import static com.mraulio.gbcameramanager.utils.Utils.saveTagsSet;
import static com.mraulio.gbcameramanager.utils.Utils.showNotification;
import static com.mraulio.gbcameramanager.utils.Utils.tagsHash;
import static com.mraulio.gbcameramanager.utils.Utils.toast;
import static com.mraulio.gbcameramanager.utils.Utils.transparentBitmap;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PorterDuff;

import android.graphics.drawable.Drawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StrikethroughSpan;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.Switch;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.lifecycle.LifecycleOwner;
import androidx.media3.common.util.UnstableApi;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.datepicker.MaterialDatePicker;

import com.google.gson.Gson;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.db.ImageDao;
import com.mraulio.gbcameramanager.gameboycameralib.codecs.ImageCodec;
import com.mraulio.gbcameramanager.model.GbcFrame;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.GbcPalette;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import com.mraulio.gbcameramanager.utils.AppTask;
import com.mraulio.gbcameramanager.utils.LoadingDialog;
import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.utils.UnicodeExifInterface;
import com.mraulio.gbcameramanager.utils.Utils;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.zip.Deflater;

@UnstableApi
public class GalleryUtils {

    public static class ExportOptions {
        public final boolean exportPng;
        public final int exportSize;
        public final boolean exportSquare;
        public final boolean exportMetadata;

        public ExportOptions(boolean exportPng, int exportSize, boolean exportSquare, boolean exportMetadata) {
            this.exportPng = exportPng;
            this.exportSize = exportSize;
            this.exportSquare = exportSquare;
            this.exportMetadata = exportMetadata;
        }

        public static ExportOptions fromStaticValues() {
            return new ExportOptions(StaticValues.exportPng, StaticValues.exportSize, StaticValues.exportSquare, StaticValues.exportMetadata);
        }
    }

    public static void saveImage(List<GbcImage> gbcImages, Context context, boolean crop) {
        saveImage(gbcImages, context, crop, ExportOptions.fromStaticValues());
    }

    public static void saveImage(List<GbcImage> gbcImages, Context context, boolean crop, ExportOptions options) {
        LocalDateTime now = null;
        Date nowDate = new Date();
        File file = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            now = LocalDateTime.now();
        }

        String fileNameBase = "gbcImage_";
        String extension = options.exportPng ? ".png" : ".txt";
        int savedCount = 0;
        for (int i = 0; i < gbcImages.size(); i++) {
            GbcImage gbcImage = gbcImages.get(i);
            Utils.SavedExportEntry savedExportEntry = null;
            String fileName = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                DateTimeFormatter dtf = DateTimeFormatter.ofPattern(dateLocale + "_HH-mm-ss");
                fileName = fileNameBase + dtf.format(now);
            } else {
                SimpleDateFormat sdf = new SimpleDateFormat(dateLocale + "_HH-mm-ss", Locale.getDefault());
                fileName = fileNameBase + sdf.format(nowDate);
            }

            if (gbcImages.size() > 1) {
                fileName += "_" + (i + 1);
            }

            fileName += extension;
            File tempFile = null;
            if (options.exportPng) {
                try {
                    tempFile = File.createTempFile("gbcam_export_", ".png", context.getCacheDir());
                    writePngExportFile(tempFile, gbcImage, crop, options);
                    savedExportEntry = Utils.saveExportToConfiguredLocation(context, tempFile, fileName, "image/png", false);
                    file = tempFile;
                } catch (IOException e) {
                    e.printStackTrace();
                } finally {
                    if (tempFile != null && tempFile.exists()) {
                        tempFile.delete();
                    }
                }
            } else {
                try {
                    tempFile = File.createTempFile("gbcam_export_", ".txt", context.getCacheDir());
                    writeTxtExportFile(tempFile, gbcImage);
                    savedExportEntry = Utils.saveExportToConfiguredLocation(context, tempFile, fileName, "text/plain", true);
                    file = tempFile;
                } catch (IOException e) {
                    e.printStackTrace();
                } finally {
                    if (tempFile != null && tempFile.exists()) {
                        tempFile.delete();
                    }
                }
            }
            if (savedExportEntry != null) {
                savedCount++;
                showNotification(context, savedExportEntry);
            }
        }
        JSONObject savedPayload = new JSONObject();
        try {
            savedPayload.put("format", options.exportPng ? "png" : "txt");
            savedPayload.put("count", gbcImages.size());
            savedPayload.put("export_size", options.exportSize);
            savedPayload.put("crop", crop);
            savedPayload.put("square", options.exportSquare);
            savedPayload.put("metadata", options.exportMetadata);
            savedPayload.put("success_count", savedCount);
        } catch (JSONException ignored) {
        }
        Telemetry.record("gallery_photo_saved", savedPayload);
        //Only announce success when every image was actually saved
        if (savedCount == gbcImages.size()) {
            if (options.exportPng) {
                toast(context, context.getString(R.string.toast_saved) + " x" + options.exportSize);
            } else
                toast(context, context.getString(R.string.toast_saved_txt));
        } else {
            toast(context, context.getString(R.string.gallery_image_save_error));
        }
    }

    public static Bitmap makeSquareImage(Bitmap image) {
        int width = image.getWidth();
        int height = image.getHeight();

        int dimension = Math.max(width, height); // Square side

        Bitmap squaredImage = Bitmap.createBitmap(dimension, dimension, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(squaredImage);

        // Draws original image centered inside the white square
        int left = (dimension - width) / 2;
        int top = (dimension - height) / 2;
        canvas.drawColor(Color.WHITE); // Fills the white backgrond
        canvas.drawBitmap(image, left, top, null); // Draws original image

        return squaredImage;
    }

    public static void mediaScanner(File file, Context context) {
        MediaScannerConnection.scanFile(
                context,
                new String[]{file.getAbsolutePath()},
                null,
                new MediaScannerConnection.OnScanCompletedListener() {
                    public void onScanCompleted(String path, Uri uri) {
                    }
                });
    }

    public static String addSpacesAndNewLines(String input) {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (int i = 0; i < input.length(); i++) {
            if (i > 0 && i % 32 == 0) {  //Add a new line every 32 chars
                sb.append("\n");
                count = 0;
            } else if (count == 2) {  // Add a space every 2 chars
                sb.append(" ");
                count = 0;
            }
            sb.append(input.charAt(i));
            count++;
        }
        return sb.toString();
    }

    public static void shareImage(List<GbcImage> gbcImages, Context context, boolean crop) {
        shareImage(gbcImages, context, crop, ExportOptions.fromStaticValues());
    }

    public static void shareImage(List<GbcImage> gbcImages, Context context, boolean crop, ExportOptions options) {
        JSONObject sharedPayload = new JSONObject();
        try {
            sharedPayload.put("format", options.exportPng ? "png" : "txt");
            sharedPayload.put("count", gbcImages.size());
            sharedPayload.put("export_size", options.exportSize);
            sharedPayload.put("crop", crop);
            sharedPayload.put("square", options.exportSquare);
            sharedPayload.put("metadata", options.exportMetadata);
        } catch (JSONException ignored) {
        }
        Telemetry.record("gallery_photo_shared", sharedPayload);
        ArrayList<Uri> imageUris = new ArrayList<>();
        FileOutputStream fileOutputStream = null;

        try {
            for (int i = 0; i < gbcImages.size(); i++) {
                GbcImage gbcImage = gbcImages.get(i);
                File file = new File(context.getExternalCacheDir(), "shared_image_" + i + (options.exportPng ? ".png" : ".txt"));
                if (options.exportPng) {
                    writePngExportFile(file, gbcImage, crop, options);
                } else {
                    writeTxtExportFile(file, gbcImage);
                }

                Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
                imageUris.add(uri);
            }

            Intent intent = new Intent(imageUris.size() > 1 ? Intent.ACTION_SEND_MULTIPLE : Intent.ACTION_SEND);
            intent.setType(options.exportPng ? "image/png" : "text/plain");
            if (imageUris.size() > 1) {
                intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, imageUris);
            } else if (!imageUris.isEmpty()) {
                intent.putExtra(Intent.EXTRA_STREAM, imageUris.get(0));
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(Intent.createChooser(intent, "Share"));
        } catch (Exception e) {
            toast(context, "Exception");
            e.printStackTrace();
        } finally {
            if (fileOutputStream != null) {
                try {
                    fileOutputStream.close();
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }
    }

    /**
     * Export/share dialog. The chips carry the export scale; the chip
     * matching {@link StaticValues#exportSize} (x10 by default) is
     * pre-checked so the default choice is visible, and any other chip can
     * still be tapped to export at another scale. The rendered PNG always
     * uses the palette assigned to each photo (its chosen palette, see
     * {@link #loadBitmap}); the dialog offers no palette override by design.
     */
    public static void showExportOptionsDialog(Activity activity, Context context, List<GbcImage> images, boolean crop, boolean share) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        View exportView = activity.getLayoutInflater().inflate(R.layout.dialog_export_options, null);
        builder.setView(exportView);
        builder.setTitle(share ? R.string.export_dialog_title_share : R.string.export_dialog_title_save);
        builder.setNegativeButton(R.string.cancel, null);

        MaterialButtonToggleGroup tgExportFormat = exportView.findViewById(R.id.tgExportFormat);
        MaterialButton btnExportPng = exportView.findViewById(R.id.btnExportPng);
        CheckBox cbExportMetadata = exportView.findViewById(R.id.cbExportMetadataDialog);
        CheckBox cbExportSquare = exportView.findViewById(R.id.cbExportSquareDialog);
        TextView tvExportSizePrompt = exportView.findViewById(R.id.tvExportSizePrompt);

        tgExportFormat.check(StaticValues.exportPng ? R.id.btnExportPng : R.id.btnExportTxt);
        cbExportMetadata.setChecked(StaticValues.exportMetadata);
        cbExportSquare.setChecked(StaticValues.exportSquare);

        Runnable updatePngControls = () -> {
            boolean exportPng = btnExportPng.isChecked();
            cbExportMetadata.setEnabled(exportPng);
            cbExportSquare.setEnabled(exportPng);
            tvExportSizePrompt.setEnabled(exportPng);
        };
        tgExportFormat.addOnButtonCheckedListener((group, checkedId, isChecked) -> updatePngControls.run());
        updatePngControls.run();

        AlertDialog exportDialog = builder.create();
        // Keep a single checked scale chip at a time (visual default marker).
        ((ChipGroup) exportView.findViewById(R.id.cgExportSizes)).setSingleSelection(true);
        int[] chipIds = new int[]{
                R.id.chipExport1x, R.id.chipExport2x, R.id.chipExport3x, R.id.chipExport4x, R.id.chipExport5x,
                R.id.chipExport6x, R.id.chipExport7x, R.id.chipExport8x, R.id.chipExport9x, R.id.chipExport10x
        };
        for (int i = 0; i < chipIds.length; i++) {
            Chip sizeChip = exportView.findViewById(chipIds[i]);
            final int exportSize = i + 1;
            // Pre-check the default scale so the default choice is visible;
            // tapping a chip still exports at that scale immediately.
            sizeChip.setCheckable(true);
            if (exportSize == StaticValues.exportSize) {
                sizeChip.setChecked(true);
            }
            sizeChip.setOnClickListener(v -> {
                ExportOptions options = new ExportOptions(
                        btnExportPng.isChecked(),
                        exportSize,
                        cbExportSquare.isChecked(),
                        cbExportMetadata.isChecked());
                if (share) {
                    shareImage(images, context, crop, options);
                } else {
                    saveImage(images, context, crop, options);
                }
                exportDialog.dismiss();
            });
        }

        exportDialog.show();
    }

    private static Bitmap preparePngExportBitmap(GbcImage gbcImage, boolean crop, ExportOptions options) {
        Bitmap image = getOrLoadBitmap(gbcImage);
        if (image == null) return null;

        if (crop) {
            int imageMargin = 16;
            if (hashFrames.get(gbcImage.getFrameId()) != null) {
                imageMargin = hashFrames.get(gbcImage.getFrameId()).getImageMargin();
            } else {
                if (image.getHeight() == 144 && image.getWidth() == 160) {
                    imageMargin = DEFAULT_FRAME_MARGIN;
                } else if (image.getHeight() == 224) {
                    imageMargin = WILD_FRAME_MARGIN;
                }
            }
            image = Bitmap.createBitmap(image, 16, imageMargin, 128, 112);
        }

        image = rotateBitmap(image, gbcImage);

        if (options.exportSquare) {
            image = makeSquareImage(image);
        }

        return Bitmap.createScaledBitmap(image, image.getWidth() * options.exportSize, image.getHeight() * options.exportSize, false);
    }

    /**
     * Renders a photo to PNG bytes in memory (no temp file, no metadata
     * comment) for the community gallery publish flow.
     */
    public static byte[] renderPngBytes(GbcImage gbcImage, ExportOptions options) throws IOException {
        Bitmap scaled = preparePngExportBitmap(gbcImage, false, options);
        if (scaled == null) {
            throw new IOException("No pixel data for image " + gbcImage.getHashCode());
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        scaled.compress(Bitmap.CompressFormat.PNG, 100, out);
        out.flush();
        return out.toByteArray();
    }

    private static void writePngExportFile(File file, GbcImage gbcImage, boolean crop, ExportOptions options) throws IOException {
        Bitmap scaled = preparePngExportBitmap(gbcImage, crop, options);
        if (scaled == null) {
            // Both callers already skip the file on IOException.
            throw new IOException("No pixel data for image " + gbcImage.getHashCode());
        }
        try (FileOutputStream out = new FileOutputStream(file)) {
            scaled.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.flush();
        }

        if (options.exportMetadata) {
            writeMetadataComment(file, gbcImage);
        }
    }

    private static void writeTxtExportFile(File file, GbcImage gbcImage) throws IOException {
        Bitmap image = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(), gbcImage.isInvertFramePalette(), gbcImage.isLockFrame(), false);

        StringBuilder txtBuilder = new StringBuilder();
        txtBuilder.append("{\"command\":\"INIT\"}\n" +
                "{\"command\":\"DATA\",\"compressed\":0,\"more\":1}\n");
        String txt = Utils.bytesToHex(Utils.encodeImage(image, "bw"));
        txt = addSpacesAndNewLines(txt).toUpperCase(Locale.getDefault());
        txtBuilder.append(txt);
        txtBuilder.append("\n{\"command\":\"DATA\",\"compressed\":0,\"more\":0}\n" +
                "{\"command\":\"PRNT\",\"sheets\":1,\"margin_upper\":1,\"margin_lower\":3,\"pallet\":228,\"density\":64 }");
        try (FileWriter fileWriter = new FileWriter(file);
             BufferedWriter bufferedWriter = new BufferedWriter(fileWriter)) {
            bufferedWriter.write(txtBuilder.toString());
        }
    }

    private static void writeMetadataComment(File file, GbcImage gbcImage) {
        StringBuilder stringBuilder = new StringBuilder();
        LinkedHashMap lhm = gbcImage.getImageMetadata();
        stringBuilder.append("Created in GBCamera Android Manager\n");
        // The palette may no longer exist (imported image with custom palettes,
        // or a database restored without them): fall back to the raw id.
        GbcPalette metadataPalette = hashPalettes.get(gbcImage.getPaletteId());
        stringBuilder.append("Palette: " + (metadataPalette != null
                ? metadataPalette.getPaletteName() + " (" + gbcImage.getPaletteId() + ")"
                : gbcImage.getPaletteId()) + "\n");
        if (gbcImage.getFrameId() != null) {
            GbcFrame metadataFrame = hashFrames.get(gbcImage.getFrameId());
            stringBuilder.append("Frame: " + (metadataFrame != null
                    ? metadataFrame.getFrameName() + " (" + gbcImage.getFrameId() + ")"
                    : gbcImage.getFrameId()) + "\n");
        }

        SimpleDateFormat sdf = new SimpleDateFormat(dateLocale + " HH:mm:ss:SSS", Locale.US);
        stringBuilder.append("Creation date: " + sdf.format(gbcImage.getCreationDate()) + "\n");

        if (lhm != null) {
            for (Object key : lhm.keySet()) {
                if (key.equals("frameIndex")) {
                    continue;
                }
                String metadata = metadataTexts.get(key);
                String value = (String) lhm.get(key);
                if (metadata == null) {
                    metadata = (String) key;
                }
                stringBuilder.append(metadata).append(": ").append(value).append("\n");
                if (key.equals("isCopy")) {
                    stringBuilder.append("\n");
                }
            }
        }

        try {
            UnicodeExifInterface unicodeExifInterface = new UnicodeExifInterface(file.getAbsolutePath());
            unicodeExifInterface.setAttribute(UnicodeExifInterface.TAG_USER_COMMENT, stringBuilder.toString());
            unicodeExifInterface.saveAttributes();
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    /**
     * Average HDR method
     *
     * @param context Context used for localized error messages
     * @param bitmaps List of bitmaps for the average
     * @return returns the averaged image
     */
    public static Bitmap averageImages(Context context, List<Bitmap> bitmaps) {
        if (bitmaps == null || bitmaps.isEmpty()) {
            throw new IllegalArgumentException((context.getString(R.string.no_selected)));
        }

        // Make sure all images have the same dimensions
        int width = bitmaps.get(0).getWidth();
        int height = bitmaps.get(0).getHeight();
        for (Bitmap bitmap : bitmaps) {
            if (bitmap.getWidth() != width || bitmap.getHeight() != height) {
                throw new IllegalArgumentException(context.getString(R.string.sizes_exception));
            }
        }

        // Create a new Bitmap to store the combined image
        Bitmap combinedBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);

        // Create an array to store the values of the pixels of all images
        int numImages = bitmaps.size();
        int[][] pixelValues = new int[numImages][width * height];

        // Obtain the values of the pixels of all images
        for (int i = 0; i < numImages; i++) {
            bitmaps.get(i).getPixels(pixelValues[i], 0, width, 0, 0, width, height);
        }

        // Create a new array to store the average values of the combined pixels
        int[] combinedPixels = new int[width * height];

        // Calculate the average of each channel (red,green, blue) for each pixel
        for (int i = 0; i < width * height; i++) {
            int alpha = Color.alpha(pixelValues[0][i]); // Alfa channel is not changed
            int red = 0;
            int green = 0;
            int blue = 0;

            // Adds the value of the pixels for each color channel
            for (int j = 0; j < numImages; j++) {
                red += Color.red(pixelValues[j][i]);
                green += Color.green(pixelValues[j][i]);
                blue += Color.blue(pixelValues[j][i]);
            }

            // Calculates the average value of each color channel
            red /= numImages;
            green /= numImages;
            blue /= numImages;

            // Combines the values of the color channels to form the final pixel
            combinedPixels[i] = Color.argb(alpha, red, green, blue);
        }

        // Sets the combined pixels in the final Bitmap
        combinedBitmap.setPixels(combinedPixels, 0, width, 0, 0, width, height);

        return combinedBitmap;
    }


    public static String encodeData(String value) {
        byte[] inputBytes = value.getBytes(StandardCharsets.UTF_8);
        Deflater deflater = new Deflater();
        deflater.setInput(inputBytes);
        deflater.finish();

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        while (!deflater.finished()) {
            int length = deflater.deflate(buffer);
            outputStream.write(buffer, 0, length);
        }

        deflater.end();
        byte[] compressedBytes = outputStream.toByteArray();
        return new String(compressedBytes, StandardCharsets.ISO_8859_1);
    }

    public static void sortImages(Context context, DisplayMetrics displayMetrics) {
        SharedPreferences.Editor editor = StaticValues.sharedPreferences.edit();

        LayoutInflater inflater = LayoutInflater.from(context);
        View dialogView = inflater.inflate(R.layout.sort_dialog, null);
        Dialog dialog = new Dialog(context);
        dialog.setContentView(dialogView);
        int screenHeight = displayMetrics.heightPixels;
        int desiredHeight = (int) (screenHeight * 0.5);
        Window window = dialog.getWindow();
        window.setLayout(ViewGroup.LayoutParams.WRAP_CONTENT, desiredHeight);

        RadioButton sortCreationDate = dialog.findViewById(R.id.rbSortDate);
        RadioButton sortTitle = dialog.findViewById(R.id.rbSortTitle);
        RadioButton sortImportDate = dialog.findViewById(R.id.rbSortImportDate);
        RadioButton sortAsc = dialog.findViewById(R.id.rbSortAsc);
        RadioButton sortDesc = dialog.findViewById(R.id.rbSortDesc);

        switch (sortModeEnum) {
            case CREATION_DATE:
                sortCreationDate.setChecked(true);
                break;

            case IMPORT_DATE:
                sortImportDate.setChecked(true);
                break;

            case TITLE:
                sortTitle.setChecked(true);
                break;
        }

        if (!sortDescending) {
            sortAsc.setChecked(true);
        } else {
            sortDesc.setChecked(true);
        }
        sortCreationDate.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sortByDate(gbcImagesList, sortDescending);
                sortMode = CREATION_DATE.name();
                sortModeEnum = valueOf(sortMode);
                editor.putString("sort_by_date", CREATION_DATE.name());
                editor.apply();
                JSONObject sortDatePayload = new JSONObject();
                try {
                    sortDatePayload.put("sort_mode", sortMode);
                    sortDatePayload.put("descending", sortDescending);
                } catch (JSONException ignored) {
                }
                Telemetry.record("gallery_sort_changed", sortDatePayload);
                checkSorting(context);
                updateGridView();

            }
        });
        sortImportDate.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sortMode = IMPORT_DATE.name();
                sortModeEnum = valueOf(sortMode);
                editor.putString("sort_by_date", IMPORT_DATE.name());
                editor.apply();
                JSONObject sortImportPayload = new JSONObject();
                try {
                    sortImportPayload.put("sort_mode", sortMode);
                    sortImportPayload.put("descending", sortDescending);
                } catch (JSONException ignored) {
                }
                Telemetry.record("gallery_sort_changed", sortImportPayload);
                checkSorting(context);

            }
        });
        sortTitle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sortByTitle(gbcImagesList, sortDescending);
                sortMode = TITLE.name();
                sortModeEnum = valueOf(sortMode);
                editor.putString("sort_by_date", TITLE.name());
                editor.apply();
                JSONObject sortTitlePayload = new JSONObject();
                try {
                    sortTitlePayload.put("sort_mode", sortMode);
                    sortTitlePayload.put("descending", sortDescending);
                } catch (JSONException ignored) {
                }
                Telemetry.record("gallery_sort_changed", sortTitlePayload);
                checkSorting(context);
                updateGridView();
            }
        });
        sortAsc.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sortDescending = false;
                editor.putBoolean("sort_descending", false);
                editor.apply();
                JSONObject sortAscPayload = new JSONObject();
                try {
                    sortAscPayload.put("sort_mode", sortMode);
                    sortAscPayload.put("descending", sortDescending);
                } catch (JSONException ignored) {
                }
                Telemetry.record("gallery_sort_changed", sortAscPayload);
                checkSorting(context);
                updateGridView();

            }
        });
        sortDesc.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                sortDescending = true;
                editor.putBoolean("sort_descending", true);
                editor.apply();
                JSONObject sortDescPayload = new JSONObject();
                try {
                    sortDescPayload.put("sort_mode", sortMode);
                    sortDescPayload.put("descending", sortDescending);
                } catch (JSONException ignored) {
                }
                Telemetry.record("gallery_sort_changed", sortDescPayload);
                checkSorting(context);
                updateGridView();

            }
        });
        dialog.show();
    }

    public static void checkSorting(Context context) {
        switch (sortModeEnum) {
            case CREATION_DATE:
                sortByDate(gbcImagesList, sortDescending);
                break;
            case IMPORT_DATE:
                LoadingDialog loadingDialog = new LoadingDialog(context, "");
                loadingDialog.showDialog();
                AppTask<Void, Void, Void> reloadTask = new AppTask<Void, Void, Void>() {
                    @Override
                    protected Void doInBackground(Void... params) {
                        ImageDao imageDao = db.imageDao();

                        gbcImagesList = Collections.synchronizedList(imageDao.getAll());
                        if (sortDescending) {
                            synchronized (gbcImagesList) {
                                Collections.reverse(gbcImagesList);
                            }
                        }
                        return null;
                    }

                    @Override
                    protected void onPostExecute(Void result) {
                        updateGridView();
                        loadingDialog.dismissDialog();
                    }

                    @Override
                    protected void onCancelled(Void result) {
                        loadingDialog.dismissDialog();
                    }

                    @Override
                    protected void onError(Throwable throwable) {
                        loadingDialog.dismissDialog();
                    }
                };
                if (galleryActivity instanceof LifecycleOwner) {
                    reloadTask.bindToLifecycle((LifecycleOwner) galleryActivity);
                }
                reloadTask.execute();

                break;
            case TITLE:
                sortByTitle(gbcImagesList, sortDescending);
                break;
        }
    }

    public static void showFilterDialog(Context context, LinkedHashSet<String> hashTags, DisplayMetrics displayMetrics) {

        //Sorting alphabetically the hashTags
        // Convertir a lista y ordenar
        List<String> sortedList = new ArrayList<>(hashTags);
        Collections.sort(sortedList);

        LinkedHashSet<String> sortedHashTags = new LinkedHashSet<>(sortedList);

        LayoutInflater inflater = LayoutInflater.from(context);
        View dialogView = inflater.inflate(R.layout.tags_dialog, null);

        TextView selectedTagsTextView = dialogView.findViewById(R.id.selectedTagsTextView);
        TextView hiddenTagsTv = dialogView.findViewById(R.id.hiddenTagsTv);
        Button btnCalendar = dialogView.findViewById(R.id.btn_show_calendar);
        Switch swMonth = dialogView.findViewById(R.id.sw_date_month);
        Switch swYear = dialogView.findViewById(R.id.sw_date_year);
        Switch swFilterByDate = dialogView.findViewById(R.id.sw_fitler_by_date);
        CheckBox cbInclusiveTags = dialogView.findViewById(R.id.cb_inclusive_tags);

        swMonth.setChecked(filterMonth);
        swYear.setChecked(filterYear);
        swFilterByDate.setChecked(filterByDate);
        Date date = new Date(dateFilter);

        swMonth.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (swMonth.isChecked()) {
                    swYear.setChecked(false);
                }
                btnCalendar.setText(buildDateString(swMonth.isChecked(), swYear.isChecked(), date.getTime()));

            }
        });
        swYear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (swYear.isChecked()) {
                    swMonth.setChecked(false);
                }
                btnCalendar.setText(buildDateString(swMonth.isChecked(), swYear.isChecked(), date.getTime()));

            }
        });

        btnCalendar.setText(buildDateString(filterMonth, filterYear, dateFilter));

        Drawable drawableNotSelected = ContextCompat.getDrawable(context, R.drawable.ic_not_selected);

        Drawable drawableHidden = ContextCompat.getDrawable(context, R.drawable.ic_hidden_tag);
        drawableHidden.setColorFilter(context.getColor(R.color.listview_selected), PorterDuff.Mode.SRC_ATOP);

        Drawable drawableSelected = ContextCompat.getDrawable(context, R.drawable.ic_selected);
        drawableSelected.setColorFilter(context.getColor(R.color.save_color), PorterDuff.Mode.SRC_ATOP);


        cbInclusiveTags.setChecked(inclusiveTags);

        Dialog dialog = new Dialog(context);
        dialog.setContentView(dialogView);
        int screenHeight = displayMetrics.heightPixels;
        int desiredHeight = (int) (screenHeight * 0.8);
        Window window = dialog.getWindow();
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, desiredHeight);

        btnCalendar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showDatePicker(context, btnCalendar, date, swMonth.isChecked(), swYear.isChecked(), swFilterByDate.isChecked());
            }
        });
        btnCalendar.setText(buildDateString(filterMonth, filterYear, dateFilter));
        LinearLayout buttonLayout = dialog.findViewById(R.id.buttonLayout);

        HashSet<String> selectedTags = new HashSet<>(selectedFilterTags);
        HashSet<String> hiddenTags = new HashSet<>(hiddenFilterTags);

        LinkedHashSet newTagsSetWithTopFavorite = new LinkedHashSet();
        if (sortedHashTags.contains(FILTER_SUPER_FAVOURITE)) {
            newTagsSetWithTopFavorite.add(FILTER_SUPER_FAVOURITE);
        }
        newTagsSetWithTopFavorite.add(FILTER_FAVOURITE); //adding it in case it doesn't exist, so it appears at the top with the comparator
        if (sortedHashTags.contains(FILTER_DUPLICATED)) {
            newTagsSetWithTopFavorite.add(FILTER_DUPLICATED);
        }
        if (sortedHashTags.contains(FILTER_TRANSFORMED)) {
            newTagsSetWithTopFavorite.add(FILTER_TRANSFORMED);
        }
        newTagsSetWithTopFavorite.addAll(sortedHashTags);
        Iterator<String> tagIterator = newTagsSetWithTopFavorite.iterator();

        updateSelectedTagsText(selectedTagsTextView, hiddenTagsTv, selectedTags, hiddenTags, cbInclusiveTags.isChecked());

        cbInclusiveTags.setOnClickListener(new View.OnClickListener() {
               @Override
               public void onClick(View view) {
                   updateSelectedTagsText(selectedTagsTextView, hiddenTagsTv, selectedTags, hiddenTags, cbInclusiveTags.isChecked());
               }
           }
        );

        List<CheckBox> checkBoxList = new ArrayList<>();
        //Dynamically add checkboxes
        while (tagIterator.hasNext()) {

            String item = tagIterator.next();
            CheckBox checkBox = new CheckBox(context);
            checkBox.setButtonDrawable(drawableNotSelected);
            if (selectedTags.contains(item)) {
                checkBox.setButtonDrawable(drawableSelected);
            } else if (hiddenTags.contains(item)) {
                checkBox.setButtonDrawable(drawableHidden);
            }

            if (item.equals(FILTER_FAVOURITE)) {
                item = TAG_FAVOURITE;//The heart emoticon
            } else if (item.equals(FILTER_SUPER_FAVOURITE)) {
                item = TAG_SUPER_FAVOURITE;
            } else if (item.equals(FILTER_DUPLICATED)) {
                item = TAG_DUPLICATED;
            } else if (item.equals(FILTER_TRANSFORMED)) {
                item = TAG_TRANSFORMED;
            }

            checkBox.setCompoundDrawablePadding(10);
            checkBox.setText(item);
            checkBox.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String selectedTag = ((Button) v).getText().toString();

                    if (selectedTag.equals(TAG_FAVOURITE)) {
                        selectedTag = FILTER_FAVOURITE;//Reverse the tag
                    } else if (selectedTag.equals(TAG_SUPER_FAVOURITE)) {
                        selectedTag = FILTER_SUPER_FAVOURITE;
                    } else if (selectedTag.equals(TAG_DUPLICATED)) {
                        selectedTag = FILTER_DUPLICATED;
                    } else if (selectedTag.equals(TAG_TRANSFORMED)) {
                        selectedTag = FILTER_TRANSFORMED;
                    }

                    if (selectedTags.contains(selectedTag)) {
                        selectedTags.remove(selectedTag);
                        hiddenTags.add(selectedTag);

                        updateSelectedTagsText(selectedTagsTextView, hiddenTagsTv, selectedTags, hiddenTags, cbInclusiveTags.isChecked());
                        checkBox.setButtonDrawable(drawableHidden);

                    } else {
                        if (hiddenTags.contains(selectedTag)) {
                            hiddenTags.remove(selectedTag);
                            checkBox.setButtonDrawable(drawableNotSelected);

                        } else {
                            selectedTags.add(selectedTag);
                            checkBox.setButtonDrawable(drawableSelected);
                        }
                        updateSelectedTagsText(selectedTagsTextView, hiddenTagsTv, selectedTags, hiddenTags, cbInclusiveTags.isChecked());
                    }
                }
            });
            checkBoxList.add(checkBox);
            buttonLayout.addView(checkBox);
        }

        Button btnClear = dialog.findViewById(R.id.btnClear);
        btnClear.setOnClickListener(v -> {
            selectedTags.clear();
            hiddenTags.clear();
            swFilterByDate.setChecked(false);

            for (CheckBox cb : checkBoxList) {
                cb.setButtonDrawable(drawableNotSelected);
            }
            updateSelectedTagsText(selectedTagsTextView, hiddenTagsTv, selectedTags, hiddenTags, cbInclusiveTags.isChecked());

        });

        Button btnAccept = dialog.findViewById(R.id.btnAccept);
        btnAccept.setOnClickListener(v -> {
            inclusiveTags = cbInclusiveTags.isChecked();
            selectedFilterTags = selectedTags;
            Gson gson = new Gson();
            StaticValues.selectedTags = gson.toJson(selectedTags);
            hiddenFilterTags = hiddenTags;
            StaticValues.hiddenTags = gson.toJson(hiddenTags);
            filterByDate = swFilterByDate.isChecked();
            saveTagsSet(selectedTags, false);
            saveTagsSet(hiddenTags, true);
            dateFilter = date.getTime();
            filterMonth = swMonth.isChecked();
            filterYear = swYear.isChecked();

            editor.putInt("current_page", 0);
            editor.putBoolean("date_filter_month", filterMonth);
            editor.putBoolean("date_filter_year", filterYear);
            editor.putBoolean("date_filter_by_date", filterByDate);
            editor.putLong("date_filter", dateFilter);
            editor.putBoolean("inclusive_tags", inclusiveTags);

            editor.apply();
            currentPage = 0;
            updateGridView();

            dialog.dismiss();
        });

        Button btnCancel = dialog.findViewById(R.id.btnCancel);
        btnCancel.setOnClickListener(v -> {
            dialog.dismiss();
        });

        dialog.show();
    }

    public static String buildDateString(boolean month, boolean year, long date) {
        String loc = dateLocale.equals("yyyy-MM-dd") ? "dd/MM/yyyy" : "MM/dd/yyyy";

        SimpleDateFormat dateFormat = new SimpleDateFormat(loc, Locale.getDefault());
        if (!month && !year) {
            return dateFormat.format(date);
        }

        String dateStartString = dateFormat.format(date);

        if (month) {
            SimpleDateFormat monthFormat = new SimpleDateFormat("MM/yyyy", Locale.getDefault());
            dateStartString = monthFormat.format(date);
        }

        if (year) {
            SimpleDateFormat yearFormat = new SimpleDateFormat("yyyy", Locale.getDefault());

            dateStartString = yearFormat.format(date);
        }

        StringBuilder stringBuilder = new StringBuilder();
        stringBuilder.append(dateStartString);

        return stringBuilder.toString();
    }

    public static void showDatePicker(Context context, Button btnCalendar, Date date,
                                      boolean month, boolean year, boolean filterByDate) {

        List<Calendar> listDates = new ArrayList<>();
        Calendar yesterday = Calendar.getInstance();
        listDates.add(yesterday);
        List<Calendar> validDates = convertDatesToCalendars();
        CalendarIndicator calendarIndicator = new CalendarIndicator(context, validDates);
        calendarIndicator.initialize(context);

        MaterialDatePicker.Builder<Long> builder = MaterialDatePicker.Builder.datePicker();

        builder.setDayViewDecorator(calendarIndicator);
        builder.setTheme(R.style.MaterialCalendarTheme);

        Calendar initialCalendar = Calendar.getInstance();
        if (filterByDate) {
            initialCalendar.setTime(date);
        }

        MaterialDatePicker<Long> materialDatePicker = builder.setSelection(initialCalendar.getTimeInMillis()).build();

        materialDatePicker.addOnPositiveButtonClickListener(selection -> {
            Calendar selectedCalendar = Calendar.getInstance();
            selectedCalendar.setTimeInMillis(selection);
            btnCalendar.setText(buildDateString(month, year, selectedCalendar.getTimeInMillis()));

            date.setTime(selectedCalendar.getTimeInMillis());

        });

        AppCompatActivity appCompatActivity = (AppCompatActivity) context;
        materialDatePicker.show(appCompatActivity.getSupportFragmentManager(), "MATERIAL_DATE_PICKER_TAG");
    }

    public static List<Calendar> convertDatesToCalendars() {
        List<Calendar> calendars = new ArrayList<>();

        for (GbcImage gbcImage : gbcImagesList) {
            Calendar calendar = Calendar.getInstance();
            calendar.setTime(gbcImage.getCreationDate());
            calendars.add(calendar);
        }
        return calendars;
    }

    /**
     * To check the tags after deleting images
     */
    public static void reloadTags() {
        retrieveTags(gbcImagesList);
        //If the list of tags contains a tag that doesn't exist anymore, delete it from the list
        List<String> selectedTagsToDeleteHolder = new ArrayList<>();
        List<String> hiddenTagsToDeleteHolder = new ArrayList<>();
        for (String tag : selectedFilterTags) {
            if (!tagsHash.contains(tag)) {
                selectedTagsToDeleteHolder.add(tag);
            }
        }
        for (String tag : hiddenFilterTags) {
            if (!tagsHash.contains(tag)) {
                hiddenTagsToDeleteHolder.add(tag);
            }
        }

        //To not have concurrency
        for (String st : selectedTagsToDeleteHolder) {
            if (selectedFilterTags.contains(st)) {
                selectedFilterTags.remove(st);
            }
        }
        for (String st : hiddenTagsToDeleteHolder) {
            if (hiddenFilterTags.contains(st)) {
                hiddenFilterTags.remove(st);
            }
        }
        saveTagsSet(selectedFilterTags, false);
        saveTagsSet(hiddenFilterTags, true);
    }

    /**
     * Updates the textview with the selected tags
     *
     * @param selectedTagsTv
     * @param selectedTags
     */
    public static void updateSelectedTagsText(TextView selectedTagsTv, TextView
            hiddenTagsTV, HashSet<String> selectedTags, HashSet<String> notShowingTags, boolean inclusive) {
        StringBuilder selectedTagsBuilder = new StringBuilder();
        for (String tag : selectedTags) {
            if (tag.equals(FILTER_FAVOURITE)) {
                tag = TAG_FAVOURITE;
            } else if (tag.equals(FILTER_SUPER_FAVOURITE)) {
                tag = TAG_SUPER_FAVOURITE;
            } else if (tag.equals(FILTER_DUPLICATED)) {
                tag = TAG_DUPLICATED;
            } else if (tag.equals(FILTER_TRANSFORMED)) {
                tag = TAG_TRANSFORMED;
            }

            if (inclusive) {
                selectedTagsBuilder.append(tag).append(" + ");
            } else {
                selectedTagsBuilder.append(tag).append(", ");
            }
        }

        StringBuilder notShowingTagsSB = new StringBuilder();
        for (String tag : notShowingTags) {
            if (tag.equals(FILTER_FAVOURITE)) {
                tag = TAG_FAVOURITE;
            } else if (tag.equals(FILTER_SUPER_FAVOURITE)) {
                tag = TAG_SUPER_FAVOURITE;
            } else if (tag.equals(FILTER_DUPLICATED)) {
                tag = TAG_DUPLICATED;
            } else if (tag.equals(FILTER_TRANSFORMED)) {
                tag = TAG_TRANSFORMED;
            }
            notShowingTagsSB.append(tag).append(", ");
        }
        String notShowingString = notShowingTagsSB.toString();
        if (!notShowingString.isEmpty()) {
            notShowingString = notShowingString.substring(0, notShowingString.length() - 2);
        }
        SpannableString string = new SpannableString(notShowingString);
        string.setSpan(new StrikethroughSpan(), 0, notShowingString.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        String selectedTagsText = selectedTagsBuilder.toString();
        if (!selectedTagsText.isEmpty()) {
            selectedTagsText = selectedTagsText.substring(0, selectedTagsText.length() - 2);
        }

        selectedTagsTv.setText(selectedTagsText);
        hiddenTagsTV.setText(string);
    }

    public static void sortByDate(List<GbcImage> gbcImagesList, boolean descending) {
        Comparator<GbcImage> comparator = (image1, image2) -> image1.getCreationDate().compareTo(image2.getCreationDate());

        if (descending) {
            comparator = Collections.reverseOrder(comparator);
        }

        Collections.sort(gbcImagesList, comparator);
    }


    public static void sortByTitle(List<GbcImage> gbcImagesList, boolean descending) {
        Comparator<GbcImage> comparator = (image1, image2) -> {
            int titleComparison = image1.getName().compareTo(image2.getName());
            // If names are the same, compare by date
            if (titleComparison == 0) {
                return image1.getCreationDate().compareTo(image2.getCreationDate());
            }
            return titleComparison;
        };

        if (descending) {
            comparator = Collections.reverseOrder(comparator);
        }
        Collections.sort(gbcImagesList, comparator);
    }


    public static boolean compareTags(List<String> list1, List<String> list2) {
        boolean editingTags = false;
        if (list1.size() != list2.size()) {
            editingTags = true;
        } else {
            for (String st : list1) {
                if (!list2.contains(st)) {
                    editingTags = true;
                    break;//Don't keep checking
                }
            }
        }
        return editingTags;
    }

    public static boolean checkImageDateFilter(GbcImage gbcImage) {

        Calendar calendarImage = Calendar.getInstance();
        calendarImage.setTime(gbcImage.getCreationDate());

        Calendar calStart = Calendar.getInstance();
        calStart.setTime(new Date(dateFilter));

        if (!filterMonth && !filterYear) {
            boolean sameDay = calendarImage.get(Calendar.DAY_OF_MONTH) == calStart.get(Calendar.DAY_OF_MONTH) &&
                    calendarImage.get(Calendar.MONTH) == calStart.get(Calendar.MONTH) &&
                    calendarImage.get(Calendar.YEAR) == calStart.get(Calendar.YEAR);
            return sameDay;
        } else if (filterMonth) {
            boolean sameMonth = calendarImage.get(Calendar.MONTH) == calStart.get(Calendar.MONTH) &&
                    calendarImage.get(Calendar.YEAR) == calStart.get(Calendar.YEAR);
            return sameMonth;
        } else {
            boolean sameYear = calendarImage.get(Calendar.YEAR) == calStart.get(Calendar.YEAR);
            return sameYear;
        }

    }


    public static Bitmap frameChange(GbcImage gbcImage, String frameId,
                                     boolean invertImagePalette,
                                     boolean invertFramePalette, boolean keepFrame, Boolean save) throws IOException {
        Bitmap resultBitmap;
        gbcImage.setFrameId(frameId);
        GbcFrame gbcFrame = hashFrames.get(frameId);

        //If image has a null frame but has the size of a "frameable" image, create the placeholder frame
        if (gbcFrame == null && keepFrame && ((gbcImage.getImageBytes().length / 40) == 144 || (gbcImage.getImageBytes().length / 40) == 224)) {
            Bitmap originalBwBitmap = paletteChanger("bw", gbcImage.getImageBytes(), false);

            gbcFrame = new GbcFrame();
            gbcFrame.setFrameBitmap(originalBwBitmap);
            gbcFrame.setWildFrame(originalBwBitmap.getHeight() == 144 ? false : true);
        }

        if (gbcFrame != null) {

            int yIndexActualImage = 16;// y Index where the actual image starts
            if ((gbcImage.getImageBytes().length / 40) == 224) {
                yIndexActualImage = 40;
            }
            int yIndexNewFrame = gbcFrame.getImageMargin();

            Bitmap framed = gbcFrame.getFrameBitmap().copy(Bitmap.Config.ARGB_8888, true);
            resultBitmap = Bitmap.createBitmap(framed.getWidth(), framed.getHeight(), Bitmap.Config.ARGB_8888);

            Canvas canvas = new Canvas(resultBitmap);
            String paletteId = gbcImage.getPaletteId();
            if (save != null && !save) //In the cases I don't need to save it, the palette is bw (Hex, json exports, paperize, printing)
                paletteId = "bw";
            Bitmap setToPalette = paletteChanger(paletteId, gbcImage.getImageBytes(), invertImagePalette);
            Bitmap croppedBitmap = Bitmap.createBitmap(setToPalette, 16, yIndexActualImage, 128, 112); //Getting the internal 128x112 image
            canvas.drawBitmap(croppedBitmap, 16, yIndexNewFrame, null);
            String framePaletteId = gbcImage.getFramePaletteId();
            if (!keepFrame) {
                framePaletteId = gbcImage.getPaletteId();
                invertFramePalette = gbcImage.isInvertPalette();
            }

            if (save != null && !save) //In the cases I don't need to save it, the palette is bw (Hex, json exports, paperize, printing)
                framePaletteId = "bw";

            byte[] frameBytes = gbcFrame.getFrameBytes();
            if (frameBytes == null) {
                try {
                    frameBytes = Utils.encodeImage(gbcFrame.getFrameBitmap(), "bw");
                    gbcFrame.setFrameBytes(frameBytes);
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }

            if (frameBytes != null) {
                framed = paletteChanger(framePaletteId, frameBytes, invertFramePalette);
                framed = transparentBitmap(framed, gbcFrame);
                canvas.drawBitmap(framed, 0, 0, null);
            }
            // else: the frame bytes could not be encoded; return the image
            // without the frame overlay instead of crashing
        } else {
            gbcImage.setFrameId(frameId);
            String imagePaletteId = gbcImage.getPaletteId();
            if (save != null && !save) //In the cases I don't need to save it, the palette is bw (Hex, json exports, paperize, printing)
                imagePaletteId = "bw";
            resultBitmap = paletteChanger(imagePaletteId, gbcImage.getImageBytes(), invertImagePalette);
        }
        //Because when exporting to json, hex or printing I use this method but don't want to keep the changes
        if (save != null && save) {
            diskCache.put(gbcImage.getHashCode(), resultBitmap);
            CustomGridViewAdapterImage.invalidateRotated(gbcImage.getHashCode());
            new UpdateImageAsyncTask(gbcImage).execute();
        }
        return resultBitmap;
    }

    //Change palette
    public static Bitmap paletteChanger(String paletteId, byte[] imageBytes,
                                        boolean invertPalette) {
        byte[] displayBytes = Utils.scaleBorderlessGbcImageToFullFrame(imageBytes);
        ImageCodec imageCodec = new ImageCodec(Utils.GB_CAMERA_IMAGE_WIDTH, Utils.getGbcImageHeight(displayBytes));//imageBytes.length/40 to get the height of the image
        // The palette can be missing (imported image, startup before the
        // palettes finished loading): fall back to the built-in "bw" one
        // instead of crashing the caller.
        GbcPalette palette = hashPalettes.get(paletteId);
        if (palette == null) palette = hashPalettes.get("bw");
        if (palette == null) return null;
        Bitmap image = imageCodec.decodeWithPalette(palette.getPaletteColorsInt(), displayBytes, invertPalette);

        return image;
    }

    public static boolean checkFilterPass(GbcImage gbcImage) {
        HashSet<String> imageTags = gbcImage.getTags();
        //Check the date filter
        if (filterByDate) {
            if (!checkImageDateFilter(gbcImage)) return false;
        }

        //If is exclusion method
        if (inclusiveTags) {
            //If the image doesn't one of the tags it won't show
            for (String tag : selectedFilterTags) {
                if (!imageTags.contains(tag)) {
                    return false;
                }
            }

            for (String tag : hiddenFilterTags) {
                if (imageTags.contains(tag)) {
                    return false;
                }
            }

        } else {
            //The image only needs to have 1 of the selected tags, and not have a tag in the hidden tags
            boolean include = false;
            
            for (String tag : hiddenFilterTags) {
                if (imageTags.contains(tag)) {
                    return false;
                }
            }

            for (String tag : selectedFilterTags) {
                if (imageTags.contains(tag)) {
                    include = true;
                    break;
                }
            }
            return include;

        }

        return true;
    }

    public static Bitmap fusionBitmap(List<Bitmap> bitmaps, int mode) {
        int width = bitmaps.get(0).getWidth();
        int height = bitmaps.get(0).getHeight();

        for (Bitmap bitmap : bitmaps) {
            if (bitmap.getWidth() != width || bitmap.getHeight() != height) {
                throw new IllegalArgumentException();
            }
        }
        Bitmap mergedBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);

        if (mode == 0) {
            //Fuse alternating pixels
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if ((x + y) % 2 == 0) {
                        mergedBitmap.setPixel(x, y, bitmaps.get(0).getPixel(x, y));
                    } else {
                        mergedBitmap.setPixel(x, y, bitmaps.get(1).getPixel(x, y));
                    }
                }
            }
        } else if (mode == 1) {
            // Fuse alternating rows
            for (int y = 0; y < height; y++) {
                if (y % 2 == 0) {
                    for (int x = 0; x < width; x++) {
                        int pixel = bitmaps.get(0).getPixel(x, y);
                        mergedBitmap.setPixel(x, y, pixel);
                    }
                } else {
                    for (int x = 0; x < width; x++) {
                        int pixel = bitmaps.get(1).getPixel(x, y);
                        mergedBitmap.setPixel(x, y, pixel);
                    }
                }
            }
        } else if (mode == 2) {
            // Fuse alternating columns
            for (int x = 0; x < width; x++) {
                for (int y = 0; y < height; y++) {
                    int pixel;
                    if (x % 2 == 0) {
                        pixel = bitmaps.get(0).getPixel(x, y);
                    } else {
                        pixel = bitmaps.get(1).getPixel(x, y);
                    }
                    mergedBitmap.setPixel(x, y, pixel);
                }
            }
        }

        return mergedBitmap;
    }

    /**
     * Cache lookup that survives eviction: the shared memory cache drops
     * entries under memory pressure (and onTrimMemory evicts everything),
     * so editor actions must reload from the disk cache or database instead
     * of crashing on a null bitmap. Still returns null when the image has
     * no pixel data at all.
     */
    public static Bitmap getOrLoadBitmap(GbcImage gbcImage) {
        Bitmap bitmap = Utils.imageBitmapCache.get(gbcImage.getHashCode());
        return bitmap != null ? bitmap : loadBitmap(gbcImage);
    }

    /**
     * Single shared loader for one gallery image. Decodes the pixel data with
     * the image's palette, keeps the memory cache and the disk cache in sync,
     * and applies the frame overlay on full-frame images (144 or 160 px tall).
     * Returns the cached or freshly decoded bitmap, or null when the image has
     * no pixel data in the database.
     */
    public static Bitmap loadBitmap(GbcImage gbcImage) {
        String imageHash = gbcImage.getHashCode();
        Bitmap image = GalleryFragment.diskCache.get(imageHash);
        if (image != null) {
            Utils.imageBitmapCache.put(imageHash, image);
            return image;
        }

        byte[] imageBytes = StaticValues.db.imageDataDao().getDataByImageId(imageHash);
        if (imageBytes == null) return null; // no pixel data for this image
        imageBytes = Utils.scaleBorderlessGbcImageToFullFrame(imageBytes);
        gbcImage.setImageBytes(imageBytes);
        if (gbcImage.getFramePaletteId() == null) gbcImage.setFramePaletteId("bw");
        GbcPalette palette = Utils.hashPalettes.get(gbcImage.getPaletteId());
        if (palette == null) palette = Utils.hashPalettes.get("bw"); // palette was deleted after import
        int height = Utils.getGbcImageHeight(imageBytes);
        ImageCodec imageCodec = new ImageCodec(Utils.GB_CAMERA_IMAGE_WIDTH, height);
        image = imageCodec.decodeWithPalette(palette.getPaletteColorsInt(),
                imageBytes, gbcImage.isInvertPalette());
        Utils.imageBitmapCache.put(imageHash, image);
        GalleryFragment.diskCache.put(imageHash, image);
        try {
            //Only do frameChange if the image is 144 height AND THE FRAME IS NOT EMPTY (AS SET WHEN READING WITH ARDUINO PRINTER EMULATOR)
            if ((image.getHeight() == 144 || image.getHeight() == 160) && gbcImage.getFrameId() != null)
                image = frameChange(gbcImage, gbcImage.getFrameId(), gbcImage.isInvertPalette(),
                        gbcImage.isInvertFramePalette(), gbcImage.isLockFrame(), true);
            Utils.imageBitmapCache.put(imageHash, image);
            GalleryFragment.diskCache.put(imageHash, image);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return image;
    }

    /**
     * Clips the view to a rounded rectangle. The outline follows the view bounds,
     * so both the image content and any background color set on the view are
     * rounded (unlike a rounded bitmap drawable, which leaves a square background).
     */
    public static void roundViewCorners(View view, float radiusPx) {
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
            }
        });
        view.setClipToOutline(true);
    }


}
