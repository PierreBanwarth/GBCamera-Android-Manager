package com.mraulio.gbcameramanager.ui.gallery;

import androidx.media3.common.util.UnstableApi;

import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.checkSorting;
import static com.mraulio.gbcameramanager.utils.Utils.retrieveTags;

import android.content.Context;
import android.graphics.Bitmap;
import com.mraulio.gbcameramanager.utils.AppTask;
import android.widget.TextView;

import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.db.ImageDao;
import com.mraulio.gbcameramanager.db.ImageDataDao;
import com.mraulio.gbcameramanager.db.PanoramaSessionDao;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.ImageData;
import com.mraulio.gbcameramanager.model.PanoramaFrame;
import com.mraulio.gbcameramanager.model.PanoramaSession;
import com.mraulio.gbcameramanager.utils.LoadingDialog;
import com.mraulio.gbcameramanager.utils.PhoneGallerySync;
import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.utils.Utils;

import java.util.ArrayList;
import java.util.List;

@UnstableApi
public class SaveImageAsyncTask extends AppTask<Void, Void, Void> {
    List<GbcImage> gbcImagesListToSave;
    List<Bitmap> bitmapList;
    Context context;
    TextView tvFileName;
    int numImagesAdded;
    CustomGridViewAdapterImage customGridViewAdapterImage;
    LoadingDialog loadDialogSave;
    boolean quiet;
    private String panoramaFrameId;
    private long panoramaCaptureTimestampNanos;

    public SaveImageAsyncTask(List<GbcImage> gbcImagesList, List<Bitmap> bitmapList, Context context, TextView tvFileName,
                              int numImagesAdded, CustomGridViewAdapterImage customGridViewAdapterImage, LoadingDialog loadDialogSave) {
        this.gbcImagesListToSave = gbcImagesList;
        this.bitmapList = bitmapList;
        this.context = context;
        this.tvFileName = tvFileName;
        this.numImagesAdded = numImagesAdded;
        this.customGridViewAdapterImage = customGridViewAdapterImage;
        this.loadDialogSave = loadDialogSave;
    }

    public SaveImageAsyncTask(List<GbcImage> gbcImagesList, List<Bitmap> bitmapList, Context context, TextView tvFileName,
                              int numImagesAdded, CustomGridViewAdapterImage customGridViewAdapterImage, LoadingDialog loadDialogSave, boolean quiet) {
        this(gbcImagesList, bitmapList, context, tvFileName, numImagesAdded, customGridViewAdapterImage, loadDialogSave);
        this.quiet = quiet;
    }

    public SaveImageAsyncTask linkToPanoramaFrame(String frameId, long captureTimestampNanos) {
        if (frameId == null || frameId.isEmpty()) throw new IllegalArgumentException("Panorama frame ID is required");
        this.panoramaFrameId = frameId;
        this.panoramaCaptureTimestampNanos = captureTimestampNanos;
        return this;
    }

    @Override
    protected Void doInBackground(Void... voids) {
        List<GbcImage> newGbcImages = new ArrayList<>();
        List<ImageData> newImageDatas = new ArrayList<>();
        for (int i = 0; i < gbcImagesListToSave.size(); i++) {
            GbcImage gbcImage = gbcImagesListToSave.get(i);
            numImagesAdded++;
            ImageData imageData = new ImageData();
            imageData.setImageId(gbcImage.getHashCode());
            imageData.setData(gbcImage.getImageBytes());
            newImageDatas.add(imageData);
            Utils.gbcImagesList.add(gbcImage);
            newGbcImages.add(gbcImage);
            Utils.imageBitmapCache.put(gbcImage.getHashCode(), bitmapList.get(i));
            GalleryFragment.getDiskCache(context).put(gbcImage.getHashCode(), bitmapList.get(i));
        }

        ImageDao imageDao = StaticValues.db.imageDao();
        ImageDataDao imageDataDao = StaticValues.db.imageDataDao();

        if (panoramaFrameId == null) {
            imageDao.insertManyImages(newGbcImages);
            imageDataDao.insertManyDatas(newImageDatas);

            // Mirror the new photos into the phone's media store (Google
            // Photos / system gallery). Best-effort: a failure is logged
            // inside PhoneGallerySync and never breaks the in-app save.
            // Panorama frames are skipped: their composite panorama is
            // already exported to the media store by the panorama flow.
            for (int i = 0; i < newGbcImages.size(); i++) {
                GbcImage savedImage = newGbcImages.get(i);
                Bitmap bitmap = bitmapList != null && i < bitmapList.size()
                        ? bitmapList.get(i) : null;
                if (bitmap != null && savedImage.getRotation() != 0) {
                    bitmap = Utils.rotateBitmap(bitmap, savedImage);
                }
                PhoneGallerySync.insertPhoto(context, bitmap, savedImage.getHashCode());
            }
        } else {
            if (newGbcImages.size() != 1 || newImageDatas.size() != 1) {
                throw new IllegalStateException("A panorama frame must be saved with exactly one photo");
            }
            StaticValues.db.runInTransaction(() -> {
                imageDao.insertManyImages(newGbcImages);
                imageDataDao.insertManyDatas(newImageDatas);
                PanoramaSessionDao panoramaDao = StaticValues.db.panoramaSessionDao();
                PanoramaFrame frame = panoramaDao.getFrame(panoramaFrameId);
                if (frame == null || (!PanoramaFrame.STATUS_REQUESTED.equals(frame.getCaptureStatus())
                        && !PanoramaFrame.STATUS_CAPTURED.equals(frame.getCaptureStatus()))) {
                    throw new IllegalStateException("Panorama frame is no longer awaiting a photo");
                }
                if (panoramaDao.markFrameSaved(panoramaFrameId, newGbcImages.get(0).getHashCode(),
                        panoramaCaptureTimestampNanos) != 1) {
                    throw new IllegalStateException("Panorama frame could not be linked to the saved photo");
                }
                PanoramaSession session = panoramaDao.getSession(frame.getSessionId());
                if (session == null || (!PanoramaSession.STATE_CAPTURING.equals(session.getState())
                        && !PanoramaSession.STATE_PAUSED.equals(session.getState()))) {
                    throw new IllegalStateException("Panorama session can no longer accept this photo");
                }
                if (PanoramaSession.STATE_CAPTURING.equals(session.getState())) {
                    session.setState(PanoramaSession.STATE_READY);
                    session.setUpdatedAtMs(System.currentTimeMillis());
                    panoramaDao.updateSession(session);
                }
            });
        }

        return null;
    }

    @Override
    protected void onPostExecute(Void aVoid) {
        if (tvFileName != null) {
            tvFileName.setText(numImagesAdded + context.getString(R.string.done_adding_images));
        }
        if (loadDialogSave != null) {
            loadDialogSave.dismissDialog();
        }
        retrieveTags(gbcImagesListToSave);
        checkSorting(context);
        GalleryFragment.updateActiveFromMain(context);
        if (!quiet) {
            Utils.toast(context, context.getString(R.string.images_added) + numImagesAdded);
        }
    }

    @Override
    protected void onError(Throwable throwable) {
        // Never strand the non-cancelable save dialog on failure (the
        // in-memory mutations of this task may be out of sync with the DB;
        // the gallery reloads from the DB on its next refresh)
        if (loadDialogSave != null) {
            loadDialogSave.dismissDialog();
        }
    }
}