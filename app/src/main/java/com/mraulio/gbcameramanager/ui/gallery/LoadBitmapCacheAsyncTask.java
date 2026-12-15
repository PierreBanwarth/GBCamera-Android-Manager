package com.mraulio.gbcameramanager.ui.gallery;

import androidx.media3.common.util.UnstableApi;

import com.mraulio.gbcameramanager.utils.AppTask;

import static com.mraulio.gbcameramanager.ui.gallery.GalleryUtils.loadBitmap;

import com.mraulio.gbcameramanager.model.GbcImage;

import java.util.List;

@UnstableApi
public class LoadBitmapCacheAsyncTask extends AppTask<Void, Void, Void> {
    private List<Integer> indexesToLoad;
    private AsyncTaskCompleteListener<Void> listener;

    public LoadBitmapCacheAsyncTask(List<Integer> indexesToLoad, AsyncTaskCompleteListener<Void> listener) {
        this.indexesToLoad = indexesToLoad;
        this.listener = listener;
    }

    //I could add a isCancelled flag
    @Override
    protected Void doInBackground(Void... voids) {
        for (int i : indexesToLoad) {
            // The list may have shrunk between the task being queued and
            // running: skip out-of-range indexes instead of throwing
            if (i < 0 || i >= GalleryFragment.filteredGbcImages.size()) continue;
            GbcImage gbcImage = GalleryFragment.filteredGbcImages.get(i);
            loadBitmap(gbcImage);
        }
        return null;
    }

    @Override
    protected void onPostExecute(Void result) {
        //Notifies the adapter
        if (listener != null) {
            listener.onTaskComplete(result); //Notify the finalization from the interface
        }
    }
}
