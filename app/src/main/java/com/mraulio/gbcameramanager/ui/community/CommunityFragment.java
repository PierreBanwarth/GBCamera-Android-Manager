package com.mraulio.gbcameramanager.ui.community;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.tabs.TabLayout;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import com.mraulio.gbcameramanager.ui.gallery.GalleryPublisher;
import com.mraulio.gbcameramanager.ui.gallery.PublishedPhotosStore;
import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.utils.Utils;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Community gallery browser with two tabs:
 * <ul>
 * <li>"Gallery" — the public community feed, sortable
 * (recent / top likes / featured) with a thumbnail grid and a
 * per-photo detail dialog (big pixelated image, like button, view
 * online, share link);</li>
 * <li>"My photos" — the photos this install published (merged from the
 * local {@link PublishedPhotosStore}, which keeps the delete tokens,
 * and the collector's /mine endpoint, which knows the current like
 * counts and the moderated/hidden state), with view/share/delete
 * actions.</li>
 * </ul>
 * Telemetry only carries coarse facts (sort, has_display_name,
 * result) — never titles, pseudos or delete tokens.
 */
public class CommunityFragment extends Fragment {

    /** The collector paginates at 60. */
    private static final int PAGE_LIMIT = 60;
    /**
     * Feed cards render near full screen width, so thumbnails decode at
     * full PNG resolution (the published PNGs are 640x576; a 512px target
     * keeps inSampleSize at 1). The 32 MB cache holds ~20 of them.
     */
    private static final int THUMBNAIL_TARGET_PX = 512;
    /** Detail dialog image decode target. */
    private static final int DETAIL_TARGET_PX = 1280;
    /** Amber of the live view's active mode label (UsbSerialFragment). */
    private static final int LIVE_MODE_AMBER = 0xFFFFD60A;

    /** Small volumes: a simple in-memory thumbnail cache is enough. */
    private static final LruCache<String, Bitmap> thumbnailCache =
            new LruCache<String, Bitmap>(32 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };

    // Gallery tab state
    private final List<CommunityGalleryClient.Photo> galleryPhotos = new ArrayList<>();
    private String currentSort = CommunityGalleryClient.SORT_RECENT;
    private int galleryTotal = 0;
    private boolean galleryLoading = false;
    /** Sort changed while a load was in flight: reload once it finishes. */
    private boolean galleryReloadPending = false;

    // My photos tab state
    private final List<MyPhoto> myPhotos = new ArrayList<>();
    private boolean myPhotosLoadedOnce = false;

    /** Photo ids this install already liked (client-side liked state). */
    private final Set<String> likedPhotoIds = new HashSet<>();

    private TextView tvSortRecent;
    private TextView tvSortLikes;
    private TextView tvSortFeatured;

    private RecyclerView galleryFeed;
    private RecyclerView myPhotosList;
    private View galleryPane;
    private View myPhotosPane;
    private TextView tvGalleryState;
    private Button btnGalleryRetry;
    private TextView tvMyPhotosState;
    private GalleryAdapter galleryAdapter;
    private MyPhotosAdapter myPhotosAdapter;

    /** One row of the "My photos" tab: store entry merged with /mine data. */
    private static final class MyPhoto {
        final String id;
        final String title;
        final String imageUrl;
        /** Null when /mine is unavailable (unknown like count). */
        final Integer likes;
        final boolean hidden;
        final long publishedAt;
        final String deleteToken;

        MyPhoto(String id, String title, String imageUrl, Integer likes,
                boolean hidden, long publishedAt, String deleteToken) {
            this.id = id;
            this.title = title;
            this.imageUrl = imageUrl;
            this.likes = likes;
            this.hidden = hidden;
            this.publishedAt = publishedAt;
            this.deleteToken = deleteToken;
        }
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_community, container, false);
        StaticValues.currentFragment = StaticValues.CURRENT_FRAGMENT.COMMUNITY;
        if (StaticValues.fab != null) {
            StaticValues.fab.hide();
        }

        galleryPane = view.findViewById(R.id.communityGalleryPane);
        myPhotosPane = view.findViewById(R.id.communityMyPhotosPane);
        galleryFeed = view.findViewById(R.id.communityGalleryFeed);
        myPhotosList = view.findViewById(R.id.communityMyPhotosList);
        tvGalleryState = view.findViewById(R.id.tvCommunityGalleryState);
        btnGalleryRetry = view.findViewById(R.id.btnCommunityGalleryRetry);
        tvMyPhotosState = view.findViewById(R.id.tvCommunityMyPhotosState);

        wireTabs(view);
        tvSortRecent = view.findViewById(R.id.tvSortRecent);
        tvSortLikes = view.findViewById(R.id.tvSortLikes);
        tvSortFeatured = view.findViewById(R.id.tvSortFeatured);
        wireSortRow();

        // Feed rendering (one photo per row, like the site's feed): the
        // 10:9 ratio is set on the card's ImageView, never adjustViewBounds
        // with match_parent (the grid version collapsed every row after
        // the first that way).
        galleryFeed.setLayoutManager(new LinearLayoutManager(getContext()));
        galleryFeed.addItemDecoration(new FeedItemDecoration());
        galleryAdapter = new GalleryAdapter();
        galleryFeed.setAdapter(galleryAdapter);

        myPhotosList.setLayoutManager(new LinearLayoutManager(getContext()));
        myPhotosList.addItemDecoration(new FeedItemDecoration());
        myPhotosAdapter = new MyPhotosAdapter();
        myPhotosList.setAdapter(myPhotosAdapter);

        btnGalleryRetry.setOnClickListener(v -> loadGallery(true));

        // Telemetry: the community browser was opened (coarse facts only).
        JSONObject opened = new JSONObject();
        try {
            opened.put("sort", currentSort);
        } catch (JSONException ignored) {
        }
        Telemetry.record("community_browser_opened", opened);

        loadGallery(true);
        return view;
    }

    private void wireTabs(View view) {
        TabLayout tabs = view.findViewById(R.id.communityTabs);
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                boolean gallery = tab.getPosition() == 0;
                galleryPane.setVisibility(gallery ? View.VISIBLE : View.GONE);
                myPhotosPane.setVisibility(gallery ? View.GONE : View.VISIBLE);
                if (!gallery && !myPhotosLoadedOnce) {
                    refreshMyPhotos();
                }
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });
    }

    /**
     * Sort selector in the live view's capture-mode style (UsbSerialFragment):
     * white capitals with dot separators, the active sort in amber on a
     * translucent amber pill ({@code live_mode_pill}). The style itself
     * (LiveModeChip) handles the per-locale capitalization via textAllCaps.
     */
    private void wireSortRow() {
        View.OnClickListener listener = v -> {
            String sort;
            if (v.getId() == R.id.tvSortLikes) {
                sort = CommunityGalleryClient.SORT_LIKES;
            } else if (v.getId() == R.id.tvSortFeatured) {
                sort = CommunityGalleryClient.SORT_FEATURED;
            } else {
                sort = CommunityGalleryClient.SORT_RECENT;
            }
            if (!sort.equals(currentSort)) {
                currentSort = sort;
                updateSortSelectionUi();
                loadGallery(true);
            }
        };
        tvSortRecent.setOnClickListener(listener);
        tvSortLikes.setOnClickListener(listener);
        tvSortFeatured.setOnClickListener(listener);
        updateSortSelectionUi();
    }

    /** Mirrors UsbSerialFragment.updateCaptureModeUi: amber + pill for the active label. */
    private void updateSortSelectionUi() {
        TextView[] labels = {tvSortRecent, tvSortLikes, tvSortFeatured};
        String[] sorts = {CommunityGalleryClient.SORT_RECENT,
                CommunityGalleryClient.SORT_LIKES, CommunityGalleryClient.SORT_FEATURED};
        for (int i = 0; i < labels.length; i++) {
            boolean selected = sorts[i].equals(currentSort);
            labels[i].setTextColor(selected ? LIVE_MODE_AMBER : 0xFFFFFFFF);
            // Translucent amber pill behind the active label
            labels[i].setBackgroundResource(selected ? R.drawable.live_mode_pill : 0);
        }
    }

    /** Feed card margins: ~12dp sides, ~10dp vertical gap between cards. */
    private class FeedItemDecoration extends RecyclerView.ItemDecoration {
        private final int sideMargin;
        private final int halfGap;

        FeedItemDecoration() {
            float density = getResources().getDisplayMetrics().density;
            sideMargin = Math.round(12 * density);
            halfGap = Math.round(5 * density);
        }

        @Override
        public void getItemOffsets(@NonNull android.graphics.Rect outRect, @NonNull View view,
                                    @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
            outRect.left = sideMargin;
            outRect.right = sideMargin;
            outRect.top = halfGap;
            outRect.bottom = halfGap;
        }
    }

    // ------------------------------------------------------------------
    // Gallery tab
    // ------------------------------------------------------------------

    private boolean galleryHasMore() {
        return galleryPhotos.size() < galleryTotal;
    }

    private void loadGallery(boolean reset) {
        if (galleryLoading) {
            if (reset) {
                galleryReloadPending = true;
            }
            return;
        }
        final boolean resetPage = reset;
        final int offset = resetPage ? 0 : galleryPhotos.size();
        if (resetPage) {
            galleryPhotos.clear();
            galleryTotal = 0;
            galleryAdapter.notifyDataSetChanged();
        }
        galleryLoading = true;
        showGalleryState(getString(R.string.community_loading), false);
        CommunityGalleryClient.listPhotos(currentSort, PAGE_LIMIT, offset,
                new CommunityGalleryClient.Listener<CommunityGalleryClient.ListPage>() {
                    @Override
                    public void onSuccess(CommunityGalleryClient.ListPage page) {
                        if (!isAdded()) return;
                        galleryLoading = false;
                        if (galleryReloadPending) {
                            galleryReloadPending = false;
                            loadGallery(true);
                            return;
                        }
                        if (resetPage) {
                            galleryPhotos.clear();
                        }
                        galleryPhotos.addAll(page.photos);
                        galleryTotal = page.total;
                        galleryAdapter.notifyDataSetChanged();
                        if (galleryPhotos.isEmpty()) {
                            showGalleryState(getString(R.string.community_empty), false);
                        } else {
                            showGalleryState(null, false);
                        }
                    }

                    @Override
                    public void onFailure(String message) {
                        if (!isAdded()) return;
                        galleryLoading = false;
                        if (galleryReloadPending) {
                            galleryReloadPending = false;
                            loadGallery(true);
                            return;
                        }
                        if (galleryPhotos.isEmpty()) {
                            showGalleryState(getString(R.string.community_error, message), true);
                        } else {
                            showGalleryState(null, false);
                            Utils.toast(getContext(), getString(R.string.community_error, message));
                        }
                    }
                });
    }

    private void showGalleryState(String message, boolean showRetry) {
        View state = getView() == null ? null : getView().findViewById(R.id.communityGalleryState);
        if (state == null) return;
        if (message == null) {
            state.setVisibility(View.GONE);
            return;
        }
        state.setVisibility(View.VISIBLE);
        tvGalleryState.setText(message);
        btnGalleryRetry.setVisibility(showRetry ? View.VISIBLE : View.GONE);
    }

    /**
     * Displays a bitmap pixelated: same pattern as the live view
     * (filtering disabled — nearest-neighbour upscale), applied through
     * a BitmapDrawable so the ImageView scale types keep working.
     */
    private static void setPixelatedBitmap(ImageView imageView, Bitmap bitmap) {
        BitmapDrawable drawable = new BitmapDrawable(imageView.getResources(), bitmap);
        drawable.setFilterBitmap(false);
        imageView.setImageDrawable(drawable);
    }

    /** Localized like count (1 j'aime / n j'aimes — see the plurals). */
    private String likesLabel(int likes) {
        return getResources().getQuantityString(R.plurals.community_likes_count, likes, likes);
    }

    /** One meta line under the feed photo: title · @pseudo · date · palette · theme. */
    private String buildFeedMetaLine(CommunityGalleryClient.Photo photo) {
        List<String> parts = new ArrayList<>();
        parts.add(photo.title == null || photo.title.isEmpty()
                ? getString(R.string.community_untitled) : photo.title);
        if (photo.displayName != null && !photo.displayName.isEmpty()) {
            parts.add("@" + photo.displayName);
        }
        String formattedDate = CommunityGalleryClient.formatCreatedAt(photo.createdAt, Locale.getDefault());
        if (!formattedDate.isEmpty()) {
            parts.add(formattedDate);
        }
        if (photo.palette != null && !photo.palette.isEmpty()) {
            parts.add(photo.palette);
        }
        if (photo.theme != null && !photo.theme.isEmpty()) {
            parts.add(photo.theme);
        }
        return android.text.TextUtils.join(" · ", parts);
    }

    /** Loads the thumbnail of one community photo (memory cache first). */
    private void loadThumbnail(String imageUrl, ImageView imageView) {
        if (imageUrl == null || imageUrl.isEmpty()) {
            return;
        }
        String absolute = CommunityGalleryClient.resolveImageUrl(
                com.mraulio.gbcameramanager.diagnostics.DiagnosticReportUpload.SERVER_BASE_URL, imageUrl);
        String cacheKey = absolute + "@" + THUMBNAIL_TARGET_PX;
        Bitmap cached = thumbnailCache.get(cacheKey);
        if (cached != null) {
            setPixelatedBitmap(imageView, cached);
            return;
        }
        imageView.setTag(cacheKey);
        CommunityGalleryClient.downloadImage(absolute, THUMBNAIL_TARGET_PX,
                new CommunityGalleryClient.Listener<Bitmap>() {
                    @Override
                    public void onSuccess(Bitmap bitmap) {
                        if (!isAdded()) return;
                        thumbnailCache.put(cacheKey, bitmap);
                        if (cacheKey.equals(imageView.getTag())) {
                            setPixelatedBitmap(imageView, bitmap);
                        }
                    }

                    @Override
                    public void onFailure(String message) {
                        // Placeholder stays; the volumes are small and the
                        // user can pull to reload by changing sort.
                    }
                });
    }

    /** Feed adapter: one full-width photo card per row + a "Load more" footer. */
    private class GalleryAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        private static final int TYPE_PHOTO = 0;
        private static final int TYPE_LOAD_MORE = 1;

        @Override
        public int getItemViewType(int position) {
            if (position == galleryPhotos.size()) {
                return TYPE_LOAD_MORE;
            }
            return TYPE_PHOTO;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_LOAD_MORE) {
                return new LoadMoreHolder(inflater.inflate(R.layout.item_community_load_more, parent, false));
            }
            return new PhotoHolder(inflater.inflate(R.layout.item_community_photo, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (getItemViewType(position) == TYPE_LOAD_MORE) {
                Button button = holder.itemView.findViewById(R.id.btnCommunityLoadMore);
                button.setOnClickListener(v -> loadGallery(false));
                return;
            }
            CommunityGalleryClient.Photo photo = galleryPhotos.get(position);
            PhotoHolder photoHolder = (PhotoHolder) holder;
            photoHolder.featuredStar.setVisibility(photo.featured ? View.VISIBLE : View.GONE);
            loadThumbnail(photo.imageUrl, photoHolder.photo);
            photoHolder.meta.setText(buildFeedMetaLine(photo));
            photoHolder.likes.setText(likesLabel(photo.likes));
            boolean alreadyLiked = likedPhotoIds.contains(photo.id);
            photoHolder.like.setText(alreadyLiked ? R.string.community_liked : R.string.community_like);
            photoHolder.like.setEnabled(!alreadyLiked);
            if (!alreadyLiked) {
                photoHolder.like.setOnClickListener(v ->
                        likePhoto(photo, photoHolder.like, photoHolder.likes, new int[]{photo.likes}));
            } else {
                photoHolder.like.setOnClickListener(null);
            }
            photoHolder.itemView.setOnClickListener(v -> showPhotoDialog(photo));
        }

        @Override
        public int getItemCount() {
            return galleryPhotos.size() + (galleryHasMore() ? 1 : 0);
        }

        class PhotoHolder extends RecyclerView.ViewHolder {
            final ImageView photo;
            final ImageView featuredStar;
            final TextView meta;
            final TextView likes;
            final Button like;

            PhotoHolder(View itemView) {
                super(itemView);
                photo = itemView.findViewById(R.id.communityPhoto);
                featuredStar = itemView.findViewById(R.id.communityFeaturedStar);
                meta = itemView.findViewById(R.id.tvCommunityMeta);
                likes = itemView.findViewById(R.id.tvCommunityLikes);
                like = itemView.findViewById(R.id.btnCommunityLike);
            }
        }

        class LoadMoreHolder extends RecyclerView.ViewHolder {
            LoadMoreHolder(View itemView) {
                super(itemView);
            }
        }
    }

    // ------------------------------------------------------------------
    // Photo detail dialog (gallery tab)
    // ------------------------------------------------------------------

    private void showPhotoDialog(CommunityGalleryClient.Photo photo) {
        Activity activity = getActivity();
        if (activity == null) return;
        View dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_community_photo, null);
        ImageView image = dialogView.findViewById(R.id.ivCommunityPhoto);
        ImageView featuredStar = dialogView.findViewById(R.id.ivCommunityFeatured);
        TextView title = dialogView.findViewById(R.id.tvCommunityPhotoTitle);
        TextView pseudo = dialogView.findViewById(R.id.tvCommunityPhotoPseudo);
        TextView date = dialogView.findViewById(R.id.tvCommunityPhotoDate);
        TextView palette = dialogView.findViewById(R.id.tvCommunityPhotoPalette);
        TextView theme = dialogView.findViewById(R.id.tvCommunityPhotoTheme);
        TextView likes = dialogView.findViewById(R.id.tvCommunityPhotoLikes);

        title.setText(photo.title == null || photo.title.isEmpty()
                ? getString(R.string.community_untitled) : photo.title);
        featuredStar.setVisibility(photo.featured ? View.VISIBLE : View.GONE);
        if (photo.displayName != null && !photo.displayName.isEmpty()) {
            pseudo.setVisibility(View.VISIBLE);
            pseudo.setText(getString(R.string.community_by_pseudo, photo.displayName));
        } else {
            pseudo.setVisibility(View.GONE);
        }
        String formattedDate = CommunityGalleryClient.formatCreatedAt(photo.createdAt, Locale.getDefault());
        date.setText(formattedDate.isEmpty() ? "" : formattedDate);
        date.setVisibility(formattedDate.isEmpty() ? View.GONE : View.VISIBLE);
        if (photo.palette != null && !photo.palette.isEmpty()) {
            palette.setVisibility(View.VISIBLE);
            palette.setText(getString(R.string.community_palette_label, photo.palette));
        } else {
            palette.setVisibility(View.GONE);
        }
        if (photo.theme != null && !photo.theme.isEmpty()) {
            theme.setVisibility(View.VISIBLE);
            theme.setText(getString(R.string.community_theme_label, photo.theme));
        } else {
            theme.setVisibility(View.GONE);
        }
        final int[] shownLikes = {photo.likes};
        likes.setText(likesLabel(shownLikes[0]));

        String imageUrl = CommunityGalleryClient.resolveImageUrl(
                com.mraulio.gbcameramanager.diagnostics.DiagnosticReportUpload.SERVER_BASE_URL, photo.imageUrl);
        if (!imageUrl.isEmpty()) {
            CommunityGalleryClient.downloadImage(imageUrl, DETAIL_TARGET_PX,
                    new CommunityGalleryClient.Listener<Bitmap>() {
                        @Override
                        public void onSuccess(Bitmap bitmap) {
                            if (!isAdded()) return;
                            setPixelatedBitmap(image, bitmap);
                        }

                        @Override
                        public void onFailure(String message) {
                            // Placeholder stays.
                        }
                    });
        }

        boolean alreadyLiked = likedPhotoIds.contains(photo.id);
        Button likeButton = dialogView.findViewById(R.id.btnCommunityLike);
        likeButton.setText(alreadyLiked ? R.string.community_liked : R.string.community_like);
        likeButton.setEnabled(!alreadyLiked);
        if (!alreadyLiked) {
            likeButton.setOnClickListener(v -> likePhoto(photo, likeButton, likes, shownLikes));
        }
        dialogView.findViewById(R.id.btnCommunityViewOnline).setOnClickListener(v -> openPhotoPage(photo.id));
        dialogView.findViewById(R.id.btnCommunityShareLink).setOnClickListener(v -> sharePhotoLink(photo.id));

        new AlertDialog.Builder(activity)
                .setTitle(R.string.community_photo_details)
                .setView(dialogView)
                .setNegativeButton(R.string.gallery_publish_dismiss, null)
                .show();
    }

    private void likePhoto(CommunityGalleryClient.Photo photo, Button likeButton,
                           TextView likesView, int[] shownLikes) {
        Context context = getContext();
        if (context == null) return;
        String installId = Telemetry.installIdOrNull(context);
        if (installId == null || installId.isEmpty()) {
            Utils.toast(context, getString(R.string.community_like_failed));
            recordLikeTelemetry("failed");
            return;
        }
        likeButton.setEnabled(false);
        // Optimistic update.
        shownLikes[0] = shownLikes[0] + 1;
        likesView.setText(likesLabel(shownLikes[0]));
        CommunityGalleryClient.like(photo.id, installId,
                new CommunityGalleryClient.Listener<CommunityGalleryClient.LikeResult>() {
                    @Override
                    public void onSuccess(CommunityGalleryClient.LikeResult result) {
                        if (!isAdded()) return;
                        likedPhotoIds.add(photo.id);
                        shownLikes[0] = result.likes;
                        likesView.setText(likesLabel(shownLikes[0]));
                        likeButton.setText(R.string.community_liked);
                        likeButton.setEnabled(false);
                        // Keep the model copy in sync (feed card count).
                        for (CommunityGalleryClient.Photo gridPhoto : galleryPhotos) {
                            if (gridPhoto.id.equals(photo.id)) {
                                gridPhoto.likes = result.likes;
                                galleryAdapter.notifyItemChanged(galleryPhotos.indexOf(gridPhoto));
                                break;
                            }
                        }
                        recordLikeTelemetry(result.alreadyLiked ? "already_liked" : "counted");
                    }

                    @Override
                    public void onFailure(String message) {
                        if (!isAdded()) return;
                        // Revert the optimistic update.
                        shownLikes[0] = Math.max(0, shownLikes[0] - 1);
                        likesView.setText(likesLabel(shownLikes[0]));
                        likeButton.setEnabled(true);
                        Utils.toast(getContext(), getString(R.string.community_like_failed));
                        recordLikeTelemetry("failed");
                    }
                });
    }

    private void recordLikeTelemetry(String result) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("result", result);
        } catch (JSONException ignored) {
        }
        Telemetry.record("community_photo_liked", payload);
    }

    // ------------------------------------------------------------------
    // My photos tab
    // ------------------------------------------------------------------

    private void refreshMyPhotos() {
        Context context = getContext();
        if (context == null) return;
        List<PublishedPhotosStore.Entry> storeEntries = PublishedPhotosStore.load(context);
        String installId = Telemetry.installIdOrNull(context);

        // Store-only view first (unknown likes), replaced when /mine answers.
        myPhotos.clear();
        for (PublishedPhotosStore.Entry entry : storeEntries) {
            myPhotos.add(new MyPhoto(entry.id, entry.title, null, null,
                    false, entry.publishedAt, entry.deleteToken));
        }
        sortMyPhotos();
        myPhotosLoadedOnce = true;
        myPhotosAdapter.notifyDataSetChanged();
        updateMyPhotosState();

        if (installId == null || installId.isEmpty()) {
            // Without an install id /mine answers nothing useful; keep the
            // local view (or the empty message when nothing was published).
            if (myPhotos.isEmpty()) {
                showMyPhotosState(getString(R.string.community_my_photos_empty));
            } else {
                showMyPhotosState(getString(R.string.community_my_photos_offline));
            }
            return;
        }

        CommunityGalleryClient.myPhotos(installId,
                new CommunityGalleryClient.Listener<List<CommunityGalleryClient.Photo>>() {
                    @Override
                    public void onSuccess(List<CommunityGalleryClient.Photo> mine) {
                        if (!isAdded()) return;
                        Map<String, PublishedPhotosStore.Entry> byId = new HashMap<>();
                        for (PublishedPhotosStore.Entry entry : storeEntries) {
                            byId.put(entry.id, entry);
                        }
                        myPhotos.clear();
                        Set<String> seen = new HashSet<>();
                        // /mine is newest first and carries the likes/hidden state.
                        for (CommunityGalleryClient.Photo photo : mine) {
                            PublishedPhotosStore.Entry entry = byId.get(photo.id);
                            long publishedAt = CommunityGalleryClient.parseCreatedAtMs(photo.createdAt);
                            if (publishedAt == 0) {
                                publishedAt = entry != null ? entry.publishedAt : 0;
                            }
                            myPhotos.add(new MyPhoto(photo.id, photo.title, photo.imageUrl,
                                    photo.likes, photo.hidden != 0, publishedAt,
                                    entry != null ? entry.deleteToken : null));
                            seen.add(photo.id);
                        }
                        // Store entries the server no longer lists (deleted
                        // elsewhere): keep them so the user can clean up.
                        for (PublishedPhotosStore.Entry entry : storeEntries) {
                            if (!seen.contains(entry.id)) {
                                myPhotos.add(new MyPhoto(entry.id, entry.title, null,
                                        null, false, entry.publishedAt, entry.deleteToken));
                            }
                        }
                        sortMyPhotos();
                        myPhotosAdapter.notifyDataSetChanged();
                        if (myPhotos.isEmpty()) {
                            showMyPhotosState(getString(R.string.community_my_photos_empty));
                        } else {
                            showMyPhotosState(null);
                        }
                    }

                    @Override
                    public void onFailure(String message) {
                        if (!isAdded()) return;
                        // /mine failed but the store has entries: still show
                        // them with unknown like counts.
                        if (myPhotos.isEmpty()) {
                            showMyPhotosState(getString(R.string.community_my_photos_error, message));
                        } else {
                            showMyPhotosState(getString(R.string.community_my_photos_offline));
                        }
                    }
                });
    }

    private void sortMyPhotos() {
        Collections.sort(myPhotos, new Comparator<MyPhoto>() {
            @Override
            public int compare(MyPhoto left, MyPhoto right) {
                return Long.compare(right.publishedAt, left.publishedAt);
            }
        });
    }

    private void updateMyPhotosState() {
        if (myPhotos.isEmpty()) {
            showMyPhotosState(getString(R.string.community_my_photos_empty));
        } else {
            showMyPhotosState(null);
        }
    }

    private void showMyPhotosState(String message) {
        View state = getView() == null ? null : getView().findViewById(R.id.communityMyPhotosState);
        if (state == null) return;
        if (message == null) {
            state.setVisibility(View.GONE);
            return;
        }
        state.setVisibility(View.VISIBLE);
        tvMyPhotosState.setText(message);
    }

    private class MyPhotosAdapter extends RecyclerView.Adapter<MyPhotoHolder> {

        @NonNull
        @Override
        public MyPhotoHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new MyPhotoHolder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_community_my_photo, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull MyPhotoHolder holder, int position) {
            MyPhoto photo = myPhotos.get(position);
            holder.title.setText(photo.title == null || photo.title.isEmpty()
                    ? getString(R.string.community_untitled) : photo.title);
            String publishedDate = photo.publishedAt > 0
                    ? DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault())
                            .format(new Date(photo.publishedAt))
                    : "";
            String meta = photo.likes != null
                    ? likesLabel(photo.likes)
                    : getString(R.string.community_likes_unknown);
            if (!publishedDate.isEmpty()) {
                meta += " · " + publishedDate;
            }
            holder.meta.setText(meta);
            holder.hidden.setVisibility(photo.hidden ? View.VISIBLE : View.GONE);
            // No delete token (entry not in the local store): the server
            // would refuse the delete, so keep the button disabled.
            holder.delete.setEnabled(photo.deleteToken != null && !photo.deleteToken.isEmpty());
            loadThumbnail(photo.imageUrl, holder.thumbnail);
            holder.viewOnline.setOnClickListener(v -> openPhotoPage(photo.id));
            holder.share.setOnClickListener(v -> sharePhotoLink(photo.id));
            holder.delete.setOnClickListener(v -> confirmDelete(photo, holder.getAdapterPosition()));
        }

        @Override
        public int getItemCount() {
            return myPhotos.size();
        }
    }

    private class MyPhotoHolder extends RecyclerView.ViewHolder {
        final ImageView thumbnail;
        final TextView title;
        final TextView meta;
        final TextView hidden;
        final Button viewOnline;
        final Button share;
        final Button delete;

        MyPhotoHolder(View itemView) {
            super(itemView);
            thumbnail = itemView.findViewById(R.id.communityMyThumbnail);
            title = itemView.findViewById(R.id.tvCommunityMyTitle);
            meta = itemView.findViewById(R.id.tvCommunityMyMeta);
            hidden = itemView.findViewById(R.id.tvCommunityMyHidden);
            viewOnline = itemView.findViewById(R.id.btnCommunityMyView);
            share = itemView.findViewById(R.id.btnCommunityMyShare);
            delete = itemView.findViewById(R.id.btnCommunityMyDelete);
        }
    }

    // ------------------------------------------------------------------
    // Delete flow
    // ------------------------------------------------------------------

    private void confirmDelete(MyPhoto photo, int position) {
        Context context = getContext();
        if (context == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(context, R.style.DestructiveAlertDialog);
        builder.setTitle(R.string.community_delete_confirm_title);
        builder.setMessage(R.string.community_delete_confirm_message);
        builder.setPositiveButton(R.string.gallery_delete_action, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                deletePhoto(photo, position);
            }
        });
        builder.setNegativeButton(R.string.cancel, null);
        builder.show();
    }

    private void deletePhoto(MyPhoto photo, int position) {
        Context context = getContext();
        if (context == null) return;
        CommunityGalleryClient.delete(photo.id, photo.deleteToken,
                new CommunityGalleryClient.DeleteListener() {
                    @Override
                    public void onDeleted() {
                        if (!isAdded()) return;
                        removeFromStoreAndList(photo.id, position);
                        Utils.toast(getContext(), getString(R.string.community_delete_success));
                        recordDeleteTelemetry("community_photo_deleted", "deleted");
                    }

                    @Override
                    public void onNotFound() {
                        if (!isAdded()) return;
                        // Server already forgot it: clean the local record.
                        removeFromStoreAndList(photo.id, position);
                        Utils.toast(getContext(), getString(R.string.community_delete_gone));
                        recordDeleteTelemetry("community_photo_deleted", "not_found");
                    }

                    @Override
                    public void onForbidden() {
                        if (!isAdded()) return;
                        // Server already forgot it (bad/old token): clean up.
                        removeFromStoreAndList(photo.id, position);
                        Utils.toast(getContext(), getString(R.string.community_delete_gone));
                        recordDeleteTelemetry("community_photo_deleted", "forbidden");
                    }

                    @Override
                    public void onFailure(String message) {
                        if (!isAdded()) return;
                        Utils.toast(getContext(), getString(R.string.community_delete_failed, message));
                        recordDeleteFailureTelemetry(message);
                    }
                });
    }

    private void removeFromStoreAndList(String photoId, int position) {
        Context context = getContext();
        if (context != null) {
            PublishedPhotosStore.remove(context, photoId);
        }
        int index = position >= 0 && position < myPhotos.size()
                && myPhotos.get(position).id.equals(photoId)
                ? position : indexOfMyPhoto(photoId);
        if (index >= 0) {
            myPhotos.remove(index);
            myPhotosAdapter.notifyItemRemoved(index);
            myPhotosAdapter.notifyItemRangeChanged(index, myPhotos.size() - index);
        }
        if (myPhotos.isEmpty()) {
            showMyPhotosState(getString(R.string.community_my_photos_empty));
        }
        // Also drop it from the open gallery feed, if present.
        for (int i = 0; i < galleryPhotos.size(); i++) {
            if (galleryPhotos.get(i).id.equals(photoId)) {
                galleryPhotos.remove(i);
                galleryAdapter.notifyDataSetChanged();
                break;
            }
        }
    }

    private int indexOfMyPhoto(String photoId) {
        for (int i = 0; i < myPhotos.size(); i++) {
            if (myPhotos.get(i).id.equals(photoId)) {
                return i;
            }
        }
        return -1;
    }

    private void recordDeleteTelemetry(String event, String result) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("result", result);
        } catch (JSONException ignored) {
        }
        Telemetry.record(event, payload);
    }

    private void recordDeleteFailureTelemetry(String reason) {
        JSONObject payload = new JSONObject();
        try {
            payload.put("reason", reason != null && reason.length() > 120
                    ? reason.substring(0, 120) : reason);
        } catch (JSONException ignored) {
        }
        Telemetry.record("community_delete_failed", payload);
    }

    // ------------------------------------------------------------------
    // Share page actions (same UX as the post-publish dialog)
    // ------------------------------------------------------------------

    private void openPhotoPage(String photoId) {
        Activity activity = getActivity();
        if (activity == null) return;
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse(GalleryPublisher.photoPageUrl(photoId))));
        } catch (ActivityNotFoundException | SecurityException error) {
            Utils.toast(activity, getString(R.string.gallery_publish_open_error,
                    error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        }
    }

    private void sharePhotoLink(String photoId) {
        Activity activity = getActivity();
        if (activity == null) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, activity.getString(R.string.gallery_publish_share_text)
                + " " + GalleryPublisher.photoPageUrl(photoId));
        try {
            activity.startActivity(Intent.createChooser(intent, activity.getString(R.string.share)));
        } catch (ActivityNotFoundException error) {
            Utils.toast(activity, getString(R.string.gallery_publish_open_error,
                    error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        }
    }
}
