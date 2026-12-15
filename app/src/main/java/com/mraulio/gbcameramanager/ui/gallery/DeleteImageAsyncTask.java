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

import java.util.Collections;
import java.util.List;

@UnstableApi
public class DeleteImageAsyncTask extends AppTask<Void, Void, Void> {
    //        private int imageIndex;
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
        for (int imageIndex : listImagesIndexes) {
            String hashCode = GalleryFragment.filteredGbcImages.get(imageIndex).getHashCode();
            GbcImage gbcImage = GalleryFragment.filteredGbcImages.get(imageIndex);
            ImageDao imageDao = StaticValues.db.imageDao();
            ImageDataDao imageDataDao = StaticValues.db.imageDataDao();
            ImageData imageData = imageDataDao.getImageDataByid(hashCode);
            try {
                imageDataDao.delete(imageData);
            } catch (Exception e) {
                e.printStackTrace();
            }
            imageDao.delete(gbcImage);
            Utils.imageBitmapCache.remove(hashCode);
            GalleryFragment.diskCache.remove(hashCode);
            GbcImage.numImages--;
        }
        //Doing this after deleting the images
        //IMPROVE THIS
        Collections.sort(listImagesIndexes);
        for (int index = listImagesIndexes.size(); index > 0; index--) {
            final int imageIndex = listImagesIndexes.get(index - 1);
            final String imageHash;
            synchronized (GalleryFragment.filteredGbcImages) {
                imageHash = GalleryFragment.filteredGbcImages.get(imageIndex).getHashCode();
                GalleryFragment.filteredGbcImages.remove(imageIndex);
            }
            synchronized (gbcImagesList) {
                for (int i = 0; i < gbcImagesList.size(); i++) {
                    GbcImage gbcImage = gbcImagesList.get(i);
                    if (gbcImage.getHashCode().equals(imageHash)) {
                        gbcImagesList.remove(i);
                    }
                }
            }

        }
        return null;
    }

    @Override
    protected void onPostExecute(Void aVoid) {
        GalleryFragment.itemsPerPage = StaticValues.imagesPage;//Because it's changed when going to the last page on the updateGridView
        GalleryFragment.selectedImages.clear();
        GalleryFragment.selectionMode[0] = false;
        GalleryFragment.tv.setText(GalleryFragment.tv.getContext().getString(R.string.total_images) + GbcImage.numImages);
        //Resetting the lastSeenGalleryImage to 0 if any image is deleted
        lastSeenGalleryImage = 0;

        //Update lastPage and CurrentPage after deleting

        if (GalleryFragment.currentPage > (GalleryFragment.filteredGbcImages.size() / GalleryFragment.itemsPerPage) - 1) {
            GalleryFragment.currentPage = ((GalleryFragment.filteredGbcImages.size() - 1) / GalleryFragment.itemsPerPage);
            GalleryFragment.editor.putInt("current_page", GalleryFragment.currentPage);
            GalleryFragment.editor.apply();
            GalleryFragment.lastPage = GalleryFragment.currentPage;
        }
        StaticValues.fab.hide();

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