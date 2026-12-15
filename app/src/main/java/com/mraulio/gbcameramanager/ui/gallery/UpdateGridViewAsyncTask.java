package com.mraulio.gbcameramanager.ui.gallery;

import androidx.media3.common.util.UnstableApi;

import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.gridView;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.loadDialog;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.showInfo;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryFragment.updatingFromChangeImage;
import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.loadBitmap;
import static com.mraulio.gbcameramanager.ui.gallery.MainImageDialog.isChanging;
import android.graphics.Bitmap;
import com.mraulio.gbcameramanager.utils.AppTask;

import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.utils.Utils;

import java.util.ArrayList;
import java.util.List;

@UnstableApi
public class UpdateGridViewAsyncTask extends AppTask<Void, Void, Void> {

    //I could add a isCancelled flag
    @Override
    protected Void doInBackground(Void... voids) {
        //Store the indexes because if I call it again, it will use startIndex with a different value and crash
        int newStartIndex = GalleryFragment.startIndex;
        int newEndIndex = GalleryFragment.endIndex;
        // The list may have shrunk (delete, filter, sort reload) between the
        // task being queued and running: clamp instead of throwing
        newStartIndex = Math.max(0, Math.min(newStartIndex, GalleryFragment.filteredGbcImages.size()));
        newEndIndex = Math.max(newStartIndex, Math.min(newEndIndex, GalleryFragment.filteredGbcImages.size()));

        List<String> currentPageHashes = new ArrayList<>();
        //Loop for each gbcImage in a sublist in all gbcImages objects for the current page
        for (GbcImage gbcImage : GalleryFragment.filteredGbcImages.subList(newStartIndex, newEndIndex)) {
            //Add the hashcode to the list of current hashes
            currentPageHashes.add(gbcImage.getHashCode());
            //Show the loading dialog (once) while decoding images that are not cached yet
            if (GalleryFragment.diskCache.get(gbcImage.getHashCode()) == null && !loadDialog.isShowing())
                publishProgress();
            loadBitmap(gbcImage);
        }
        GalleryFragment.gbcImagesForPage = GalleryFragment.filteredGbcImages.subList(newStartIndex, newEndIndex);
        //Create a list of bitmaps to use in the adapter, getting the bitmaps from the cache map for each image in the current page
        List<Bitmap> bitmapList = new ArrayList<>();
        for (GbcImage gbcImage : GalleryFragment.gbcImagesForPage) {
            bitmapList.add(Utils.imageBitmapCache.get(gbcImage.getHashCode()));
        }
        GalleryFragment.customGridViewAdapterImage = new CustomGridViewAdapterImage(gridView.getContext(), R.layout.row_items, GalleryFragment.filteredGbcImages.subList(newStartIndex, newEndIndex), bitmapList, false, showInfo, true, GalleryFragment.selectedImages);
        return null;
    }

    @Override
    protected void onProgressUpdate(Void... values) {
        super.onProgressUpdate(values);
        if (!loadDialog.isShowing())
            loadDialog.showDialog();
    }

    @Override
    protected void onPostExecute(Void aVoid) {
        if (updatingFromChangeImage) {
            MainImageDialog.fastImageChange();
            updatingFromChangeImage = false;
            isChanging = false;
        }
        GalleryFragment.renderGalleryPage();
        loadDialog.dismissDialog();

    }

    @Override
    protected void onError(Throwable throwable) {
        // Any background failure (bad page indexes, DB hiccup) must not
        // strand the non-cancelable loading dialog on screen
        loadDialog.dismissDialog();
    }
}
