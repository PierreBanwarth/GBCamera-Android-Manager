package com.mraulio.gbcameramanager.ui.gallery;

import androidx.media3.common.util.UnstableApi;


import static com.mraulio.gbcameramanager.utils.StaticValues.lastSeenGalleryImage;
import static com.mraulio.gbcameramanager.utils.StaticValues.showEditMenuButton;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.reloadTags;
import static com.mraulio.gbcameramanager.utils.Utils.gbcImagesList;
import static com.mraulio.gbcameramanager.utils.Utils.retrieveTags;

import android.app.Activity;
import com.mraulio.gbcameramanager.utils.AppTask;

import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.db.ImageDao;
import com.mraulio.gbcameramanager.db.ImageDataDao;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.ImageData;
import com.mraulio.gbcameramanager.utils.LoadingDialog;
import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.utils.Utils;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@UnstableApi
public class DeleteImageAsyncTask extends AppTask<Void, Void, Void> {
    private List<Integer> listImagesIndexes;
    private Activity activity;
    LoadingDialog loadDialog;

    public DeleteImageAsyncTask(List<Integer> listImagesIndexes, Activity activity, LoadingDialog loadDialog) {
        this.listImagesIndexes = listImagesIndexes;
        this.activity = activity;
        this.loadDialog = loadDialog;
    }

    @Override
    protected Void doInBackground(Void... voids) {
        // Snapshot the targets by hash up front: the gallery list can be
        // rebuilt while the confirmation dialog is open (background sync,
        // live photo broadcast), and stale indexes would then delete the
        // wrong images.
        Set<String> hashes = new HashSet<>();
        synchronized (GalleryFragment.filteredGbcImages) {
            for (int imageIndex : listImagesIndexes) {
                if (imageIndex >= 0 && imageIndex < GalleryFragment.filteredGbcImages.size()) {
                    hashes.add(GalleryFragment.filteredGbcImages.get(imageIndex).getHashCode());
                }
            }
        }
        if (hashes.isEmpty()) return null;
        ImageDao imageDao = StaticValues.db.imageDao();
        ImageDataDao imageDataDao = StaticValues.db.imageDataDao();
        List<GbcImage> targets = imageDao.loadAllByIds(hashes.toArray(new String[0]));
        // One transaction: a midway failure must not leave the database
        // with half the batch deleted while the lists still show it.
        StaticValues.db.runInTransaction(() -> {
            for (GbcImage gbcImage : targets) {
                String hashCode = gbcImage.getHashCode();
                ImageData imageData = imageDataDao.getImageDataByid(hashCode);
                if (imageData != null) imageDataDao.delete(imageData);
                imageDao.delete(gbcImage);
                Utils.imageBitmapCache.remove(hashCode);
                GalleryFragment.diskCache.remove(hashCode);
            }
        });
        GbcImage.numImages -= targets.size();
        // Remove from the in-memory lists by hash, never by stale index.
        synchronized (GalleryFragment.filteredGbcImages) {
            GalleryFragment.filteredGbcImages.removeIf(gbcImage -> hashes.contains(gbcImage.getHashCode()));
        }
        synchronized (gbcImagesList) {
            gbcImagesList.removeIf(gbcImage -> hashes.contains(gbcImage.getHashCode()));
        }
        return null;
    }

    @Override
    protected void onPostExecute(Void aVoid) {
        GalleryFragment.itemsPerPage = StaticValues.imagesPage;//Because it's changed when going to the last page on the updateGridView
        GalleryFragment.selectedImages.clear();
        GalleryFragment.selectionMode[0] = false;
        // The view statics are released in onDestroyView; a delete
        // finishing after that must not touch them.
        if (GalleryFragment.tv != null) {
            GalleryFragment.tv.setText(GalleryFragment.tv.getContext().getString(R.string.total_images) + GbcImage.numImages);
        }
        //Resetting the lastSeenGalleryImage to 0 if any image is deleted
        lastSeenGalleryImage = 0;

        //Update lastPage and CurrentPage after deleting

        if (GalleryFragment.currentPage > (GalleryFragment.filteredGbcImages.size() / GalleryFragment.itemsPerPage) - 1) {
            GalleryFragment.currentPage = ((GalleryFragment.filteredGbcImages.size() - 1) / GalleryFragment.itemsPerPage);
            GalleryFragment.editor.putInt("current_page", GalleryFragment.currentPage);
            GalleryFragment.editor.apply();
            GalleryFragment.lastPage = GalleryFragment.currentPage;
        }
        if (StaticValues.fab != null) StaticValues.fab.hide();

        retrieveTags(gbcImagesList);
        reloadTags();
        showEditMenuButton = false;
        activity.invalidateOptionsMenu();

        loadDialog.dismissDialog();
        GalleryFragment.updateGridView();
    }

    @Override
    protected void onError(Throwable throwable) {
        // The delete failed midway: never strand the non-cancelable dialog,
        // and leave the selection state coherent
        GalleryFragment.selectedImages.clear();
        GalleryFragment.selectionMode[0] = false;
        loadDialog.dismissDialog();
    }
}