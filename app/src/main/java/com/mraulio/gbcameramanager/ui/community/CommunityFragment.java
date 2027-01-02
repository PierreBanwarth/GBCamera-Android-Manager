package com.mraulio.gbcameramanager.ui.community;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.widget.MediaController;
import android.net.Uri;
import android.os.Bundle;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.VideoView;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.tabs.TabLayout;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.diagnostics.DiagnosticReportUpload;
import com.mraulio.gbcameramanager.telemetry.Telemetry;
import com.mraulio.gbcameramanager.ui.gallery.GalleryPostPublisher;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Community gallery browser with two tabs:
 * <ul>
 * <li>"Gallery" — the public community feed as multi-media posts (posts v2,
 *     {@code GET /api/gallery/posts}): one card per post with its media in
 *     order (photos as pixelated images, videos with a thumbnail and a
 *     play affordance opening the in-app player), title, pseudo, date,
 *     theme and a passive like count; a post detail dialog adds the like
 *     button and the share actions. When the collector predates the
 *     posts endpoint, the legacy photo feed is loaded and each photo is
 *     rendered as a one-item post (featured sorts then stay
 *     server-side);</li>
 * <li>"My photos" — the publications of this install (merged from the
 *     local {@link PublishedPhotosStore}, which keeps the delete tokens
 *     and whether the id is a post or a legacy photo, and the collector's
 *     /mine endpoint), with view/share/delete actions.</li>
 * </ul>
 * Telemetry only carries coarse facts (sort, has_display_name,
 * result) — never titles, pseudos or delete tokens.
 */
public class CommunityFragment extends Fragment {

    /**
     * The collector paginates photos at 60; the posts endpoint caps at 30
     * (the client clamps).
     */
    private static final int PAGE_LIMIT = 60;
    /**
     * Feed tiles render near full screen width, so thumbnails decode at
     * full PNG resolution (the published PNGs are 640x576; a 512px target
     * keeps inSampleSize at 1).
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
    private final List<CommunityGalleryClient.Post> galleryPosts = new ArrayList<>();
    private String currentSort = CommunityGalleryClient.SORT_RECENT;
    private int galleryTotal = 0;
    private boolean galleryLoading = false;
    /** Sort changed while a load was in flight: reload once it finishes. */
    private boolean galleryReloadPending = false;
    /**
     * True once the collector answered on the posts endpoint (multi-media
     * posts); false when it fell back to the legacy photo feed.
     */
    private boolean galleryPostsMode = true;

    // My photos tab state
    private final List<MyPhoto> myPhotos = new ArrayList<>();
    private boolean myPhotosLoadedOnce = false;

    /** Post ids this install already liked (client-side liked state). */
    private final Set<String> likedPostIds = new HashSet<>();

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
        /** Post id (posts endpoint) or legacy photo id — picks URLs + delete endpoint. */
        final boolean isPost;
        final String title;
        final String imageUrl;
        /** Null when /mine is unavailable (unknown like count). */
        final Integer likes;
        final boolean hidden;
        final long publishedAt;
        final String deleteToken;

        MyPhoto(String id, boolean isPost, String title, String imageUrl, Integer likes,
                boolean hidden, long publishedAt, String deleteToken) {
            this.id = id;
            this.isPost = isPost;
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

        // Feed rendering (one post per row, like the site's feed).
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
        // The posts endpoint has no featured flag: that sort only exists on
        // the legacy photo feed.
        tvSortFeatured.setVisibility(galleryPostsMode ? View.GONE : View.VISIBLE);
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
        return galleryPosts.size() < galleryTotal;
    }

    private void loadGallery(boolean reset) {
        if (galleryLoading) {
            if (reset) {
                galleryReloadPending = true;
            }
            return;
        }
        final boolean resetPage = reset;
        final int offset = resetPage ? 0 : galleryPosts.size();
        if (resetPage) {
            galleryPosts.clear();
            galleryTotal = 0;
            galleryAdapter.notifyDataSetChanged();
        }
        galleryLoading = true;
        showGalleryState(getString(R.string.community_loading), false);
        CommunityGalleryClient.listFeed(currentSort, PAGE_LIMIT, offset,
                new CommunityGalleryClient.Listener<CommunityGalleryClient.Feed>() {
                    @Override
                    public void onSuccess(CommunityGalleryClient.Feed feed) {
                        if (!isAdded()) return;
                        galleryLoading = false;
                        if (galleryReloadPending) {
                            galleryReloadPending = false;
                            loadGallery(true);
                            return;
                        }
                        boolean modeChanged = feed.postsMode != galleryPostsMode;
                        galleryPostsMode = feed.postsMode;
                        if (resetPage) {
                            galleryPosts.clear();
                        }
                        galleryPosts.addAll(feed.posts);
                        galleryTotal = feed.total;
                        // The posts endpoint only paginates chronologically;
                        // the like sort is applied client-side on what is
                        // loaded.
                        if (galleryPostsMode
                                && CommunityGalleryClient.SORT_LIKES.equals(currentSort)) {
                            sortGalleryByLikes();
                        }
                        if (modeChanged) {
                            if (galleryPostsMode
                                    && CommunityGalleryClient.SORT_FEATURED.equals(currentSort)) {
                                currentSort = CommunityGalleryClient.SORT_RECENT;
                            }
                            updateSortSelectionUi();
                        }
                        galleryAdapter.notifyDataSetChanged();
                        if (galleryPosts.isEmpty()) {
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
                        if (galleryPosts.isEmpty()) {
                            showGalleryState(getString(R.string.community_error, message), true);
                        } else {
                            showGalleryState(null, false);
                            Utils.toast(getContext(), getString(R.string.community_error, message));
                        }
                    }
                });
    }

    private void sortGalleryByLikes() {
        Collections.sort(galleryPosts, new Comparator<CommunityGalleryClient.Post>() {
            @Override
            public int compare(CommunityGalleryClient.Post left, CommunityGalleryClient.Post right) {
                return Integer.compare(right.likes, left.likes);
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

    /** One meta line under the post media: title · @pseudo · date · theme. */
    private String buildFeedMetaLine(CommunityGalleryClient.Post post) {
        List<String> parts = new ArrayList<>();
        parts.add(post.title == null || post.title.isEmpty()
                ? getString(R.string.community_untitled) : post.title);
        if (post.displayName != null && !post.displayName.isEmpty()) {
            parts.add("@" + post.displayName);
        }
        String formattedDate = CommunityGalleryClient.formatCreatedAt(post.createdAt, Locale.getDefault());
        if (!formattedDate.isEmpty()) {
            parts.add(formattedDate);
        }
        if (post.theme != null && !post.theme.isEmpty()) {
            parts.add(post.theme);
        }
        return android.text.TextUtils.join(" · ", parts);
    }

    /** Distinct, order-kept palettes of a post's items ("bw · dmz"). */
    private String postPalettesLabel(CommunityGalleryClient.Post post) {
        Set<String> palettes = new LinkedHashSet<>();
        for (CommunityGalleryClient.PostItem item : post.items) {
            if (item.palette != null && !item.palette.isEmpty()) {
                palettes.add(item.palette);
            }
        }
        return android.text.TextUtils.join(" · ", palettes);
    }

    /** Absolute media URL of one post item. */
    private static String absoluteMediaUrl(CommunityGalleryClient.PostItem item) {
        return CommunityGalleryClient.resolveImageUrl(
                DiagnosticReportUpload.SERVER_BASE_URL, item.url);
    }

    /** Width of one media tile: full card for single-media posts. */
    private int mediaTileWidth(int itemCount, int availableWidthDp) {
        float density = getResources().getDisplayMetrics().density;
        int width = availableWidthDp > 0 ? availableWidthDp
                : getResources().getDisplayMetrics().widthPixels - Math.round(24 * density);
        if (itemCount <= 1) return width;
        return Math.round(width * 0.62f);
    }

    /**
     * Populates one media row with the post's items in order: photos as
     * pixelated images, videos with a thumbnail and a play affordance
     * opening the in-app player.
     */
    private void populateMediaRow(LinearLayout row, CommunityGalleryClient.Post post,
                                  int targetPx, int rowWidthPx) {
        row.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(row.getContext());
        float density = getResources().getDisplayMetrics().density;
        int tileWidth = mediaTileWidth(post.items.size(), rowWidthPx);
        int tileHeight = Math.round(tileWidth * 0.9f); // 10:9 like the published photos
        for (final CommunityGalleryClient.PostItem item : post.items) {
            View tile = inflater.inflate(R.layout.item_community_media_tile, row, false);
            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(tileWidth, tileHeight);
            params.setMarginEnd(Math.round(4 * density));
            tile.setLayoutParams(params);
            ImageView image = tile.findViewById(R.id.communityTileImage);
            TextView play = tile.findViewById(R.id.communityTilePlay);
            final String absolute = absoluteMediaUrl(item);
            if (CommunityGalleryClient.KIND_VIDEO.equals(item.kind)) {
                play.setVisibility(View.VISIBLE);
                loadVideoThumbnail(absolute, image, targetPx);
                tile.setOnClickListener(v -> showCommunityVideoDialog(absolute));
            } else {
                play.setVisibility(View.GONE);
                loadThumbnail(absolute, image, targetPx);
                tile.setOnClickListener(null);
            }
            row.addView(tile);
        }
    }

    /** Loads the thumbnail of one community photo (memory cache first). */
    private void loadThumbnail(String absoluteUrl, ImageView imageView, int targetPx) {
        if (absoluteUrl == null || absoluteUrl.isEmpty()) {
            return;
        }
        String cacheKey = absoluteUrl + "@" + targetPx;
        Bitmap cached = thumbnailCache.get(cacheKey);
        if (cached != null) {
            setPixelatedBitmap(imageView, cached);
            return;
        }
        imageView.setTag(cacheKey);
        CommunityGalleryClient.downloadImage(absoluteUrl, targetPx,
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

    /** Loads the first frame of one community video (memory cache first). */
    private void loadVideoThumbnail(String absoluteUrl, ImageView imageView, int targetPx) {
        if (absoluteUrl == null || absoluteUrl.isEmpty()) {
            return;
        }
        String cacheKey = absoluteUrl + "@video" + targetPx;
        Bitmap cached = thumbnailCache.get(cacheKey);
        if (cached != null) {
            setPixelatedBitmap(imageView, cached);
            return;
        }
        imageView.setTag(cacheKey);
        CommunityGalleryClient.downloadVideoThumbnail(absoluteUrl, targetPx,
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
                        // Placeholder + play glyph stays; the video still
                        // plays on tap.
                    }
                });
    }

    /** Feed adapter: one full-width post card per row + a "Load more" footer. */
    private class GalleryAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        private static final int TYPE_POST = 0;
        private static final int TYPE_LOAD_MORE = 1;

        @Override
        public int getItemViewType(int position) {
            if (position == galleryPosts.size()) {
                return TYPE_LOAD_MORE;
            }
            return TYPE_POST;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_LOAD_MORE) {
                return new LoadMoreHolder(inflater.inflate(R.layout.item_community_load_more, parent, false));
            }
            return new PostHolder(inflater.inflate(R.layout.item_community_post, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (getItemViewType(position) == TYPE_LOAD_MORE) {
                Button button = holder.itemView.findViewById(R.id.btnCommunityLoadMore);
                button.setOnClickListener(v -> loadGallery(false));
                return;
            }
            CommunityGalleryClient.Post post = galleryPosts.get(position);
            PostHolder postHolder = (PostHolder) holder;
            postHolder.featuredStar.setVisibility(
                    !galleryPostsMode && post.featured ? View.VISIBLE : View.GONE);
            populateMediaRow(postHolder.mediaRow, post, THUMBNAIL_TARGET_PX,
                    galleryFeed.getWidth());
            postHolder.meta.setText(buildFeedMetaLine(post));
            postHolder.likes.setText(likesLabel(post.likes));
            boolean alreadyLiked = likedPostIds.contains(post.id);
            postHolder.like.setText(alreadyLiked ? R.string.community_liked : R.string.community_like);
            postHolder.like.setEnabled(!alreadyLiked);
            if (!alreadyLiked) {
                postHolder.like.setOnClickListener(v ->
                        likePost(post, postHolder.like, postHolder.likes, new int[]{post.likes}));
            } else {
                postHolder.like.setOnClickListener(null);
            }
            postHolder.itemView.setOnClickListener(v -> showPostDialog(post));
        }

        @Override
        public int getItemCount() {
            return galleryPosts.size() + (galleryHasMore() ? 1 : 0);
        }

        class PostHolder extends RecyclerView.ViewHolder {
            final LinearLayout mediaRow;
            final ImageView featuredStar;
            final TextView meta;
            final TextView likes;
            final Button like;

            PostHolder(View itemView) {
                super(itemView);
                mediaRow = itemView.findViewById(R.id.communityMediaRow);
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
    // Post detail dialog (gallery tab)
    // ------------------------------------------------------------------

    private void showPostDialog(CommunityGalleryClient.Post post) {
        Activity activity = getActivity();
        if (activity == null) return;
        View dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_community_post, null);
        TextView title = dialogView.findViewById(R.id.tvCommunityPostTitle);
        TextView pseudo = dialogView.findViewById(R.id.tvCommunityPostPseudo);
        TextView date = dialogView.findViewById(R.id.tvCommunityPostDate);
        TextView theme = dialogView.findViewById(R.id.tvCommunityPostTheme);
        TextView palettes = dialogView.findViewById(R.id.tvCommunityPostPalettes);
        TextView likes = dialogView.findViewById(R.id.tvCommunityPostLikes);
        LinearLayout mediaRow = dialogView.findViewById(R.id.communityPostMediaRow);

        title.setText(post.title == null || post.title.isEmpty()
                ? getString(R.string.community_untitled) : post.title);
        if (post.displayName != null && !post.displayName.isEmpty()) {
            pseudo.setVisibility(View.VISIBLE);
            pseudo.setText(getString(R.string.community_by_pseudo, post.displayName));
        } else {
            pseudo.setVisibility(View.GONE);
        }
        String formattedDate = CommunityGalleryClient.formatCreatedAt(post.createdAt, Locale.getDefault());
        date.setText(formattedDate.isEmpty() ? "" : formattedDate);
        date.setVisibility(formattedDate.isEmpty() ? View.GONE : View.VISIBLE);
        if (post.theme != null && !post.theme.isEmpty()) {
            theme.setVisibility(View.VISIBLE);
            theme.setText(getString(R.string.community_theme_label, post.theme));
        } else {
            theme.setVisibility(View.GONE);
        }
        String palettesLabel = postPalettesLabel(post);
        if (!palettesLabel.isEmpty()) {
            palettes.setVisibility(View.VISIBLE);
            palettes.setText(getString(R.string.community_palette_label, palettesLabel));
        } else {
            palettes.setVisibility(View.GONE);
        }
        final int[] shownLikes = {post.likes};
        likes.setText(likesLabel(shownLikes[0]));

        populateMediaRow(mediaRow, post, DETAIL_TARGET_PX, mediaRowWidth(activity));

        boolean alreadyLiked = likedPostIds.contains(post.id);
        Button likeButton = dialogView.findViewById(R.id.btnCommunityLike);
        likeButton.setText(alreadyLiked ? R.string.community_liked : R.string.community_like);
        likeButton.setEnabled(!alreadyLiked);
        if (!alreadyLiked) {
            likeButton.setOnClickListener(v -> likePost(post, likeButton, likes, shownLikes));
        }
        dialogView.findViewById(R.id.btnCommunityViewOnline).setOnClickListener(v -> openPostPage(post));
        dialogView.findViewById(R.id.btnCommunityShareLink).setOnClickListener(v -> sharePostLink(post));

        new AlertDialog.Builder(activity)
                .setTitle(R.string.community_post_details)
                .setView(dialogView)
                .setNegativeButton(R.string.gallery_publish_dismiss, null)
                .show();
    }

    /** Media row width in the detail dialog (screen minus dialog padding). */
    private int mediaRowWidth(Activity activity) {
        float density = getResources().getDisplayMetrics().density;
        return activity.getResources().getDisplayMetrics().widthPixels - Math.round(40 * density);
    }

    // ------------------------------------------------------------------
    // In-app community video player
    // ------------------------------------------------------------------

    /**
     * Streams one community video in a dialog VideoView — the same
     * playback widget as the gallery's live recordings.
     */
    private void showCommunityVideoDialog(String absoluteUrl) {
        Activity activity = getActivity();
        if (activity == null || absoluteUrl == null || absoluteUrl.isEmpty()) return;
        View dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_community_video, null);
        VideoView videoView = dialogView.findViewById(R.id.communityVideoView);
        videoView.setMediaController(new MediaController(activity));
        videoView.setOnErrorListener((player, what, extra) -> {
            Utils.toast(activity, getString(R.string.community_video_error,
                    "MediaPlayer " + what + "/" + extra));
            return true;
        });
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.community_video_title)
                .setView(dialogView)
                .setNegativeButton(R.string.gallery_publish_dismiss, null)
                .create();
        dialog.setOnDismissListener(d -> videoView.stopPlayback());
        dialog.show();
        videoView.setVideoURI(Uri.parse(absoluteUrl));
        videoView.start();
    }

    // ------------------------------------------------------------------
    // Likes
    // ------------------------------------------------------------------

    private void likePost(CommunityGalleryClient.Post post, Button likeButton,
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
        CommunityGalleryClient.Listener<CommunityGalleryClient.LikeResult> callback =
                new CommunityGalleryClient.Listener<CommunityGalleryClient.LikeResult>() {
                    @Override
                    public void onSuccess(CommunityGalleryClient.LikeResult result) {
                        if (!isAdded()) return;
                        likedPostIds.add(post.id);
                        shownLikes[0] = result.likes;
                        likesView.setText(likesLabel(shownLikes[0]));
                        likeButton.setText(R.string.community_liked);
                        likeButton.setEnabled(false);
                        // Keep the model copy in sync (feed card count).
                        for (CommunityGalleryClient.Post feedPost : galleryPosts) {
                            if (feedPost.id.equals(post.id)) {
                                feedPost.likes = result.likes;
                                galleryAdapter.notifyItemChanged(galleryPosts.indexOf(feedPost));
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
                };
        if (galleryPostsMode) {
            CommunityGalleryClient.likePost(post.id, installId, callback);
        } else {
            // Legacy feed: the post id is the photo id.
            CommunityGalleryClient.like(post.id, installId, callback);
        }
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
            myPhotos.add(new MyPhoto(entry.id, entry.isPost(), entry.title, null, null,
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
                            // The kind comes from the local store: the same id
                            // may be a post id or a legacy photo id.
                            myPhotos.add(new MyPhoto(photo.id,
                                    entry != null ? entry.isPost() : false,
                                    photo.title, photo.imageUrl,
                                    photo.likes, photo.hidden != 0, publishedAt,
                                    entry != null ? entry.deleteToken : null));
                            seen.add(photo.id);
                        }
                        // Store entries the server no longer lists (deleted
                        // elsewhere): keep them so the user can clean up.
                        for (PublishedPhotosStore.Entry entry : storeEntries) {
                            if (!seen.contains(entry.id)) {
                                myPhotos.add(new MyPhoto(entry.id, entry.isPost(), entry.title,
                                        null, null, false, entry.publishedAt, entry.deleteToken));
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
            loadThumbnail(photo.imageUrl, holder.thumbnail, THUMBNAIL_TARGET_PX);
            holder.viewOnline.setOnClickListener(v -> openMyPhotoPage(photo));
            holder.share.setOnClickListener(v -> shareMyPhotoLink(photo));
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
        builder.setMessage(photo.isPost
                ? R.string.community_delete_confirm_post_message
                : R.string.community_delete_confirm_message);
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
        // Post ids go to the posts delete endpoint (with an automatic
        // fallback to the legacy photo endpoint inside the client);
        // legacy photo ids keep their original endpoint.
        CommunityGalleryClient.deletePublication(photo.isPost, photo.id, photo.deleteToken,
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
        for (int i = 0; i < galleryPosts.size(); i++) {
            if (galleryPosts.get(i).id.equals(photoId)) {
                galleryPosts.remove(i);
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

    /** Public page of one feed post: post page (posts v2) or legacy photo page. */
    private String feedPostPageUrl(CommunityGalleryClient.Post post) {
        return galleryPostsMode
                ? GalleryPostPublisher.postPageUrl(post.id)
                : GalleryPublisher.photoPageUrl(post.id);
    }

    private void openPostPage(CommunityGalleryClient.Post post) {
        openPage(feedPostPageUrl(post));
    }

    private void sharePostLink(CommunityGalleryClient.Post post) {
        shareLink(feedPostPageUrl(post), getString(R.string.gallery_publish_share_text_post));
    }

    private void openMyPhotoPage(MyPhoto photo) {
        openPage(photo.isPost
                ? GalleryPostPublisher.postPageUrl(photo.id)
                : GalleryPublisher.photoPageUrl(photo.id));
    }

    private void shareMyPhotoLink(MyPhoto photo) {
        shareLink(photo.isPost
                        ? GalleryPostPublisher.postPageUrl(photo.id)
                        : GalleryPublisher.photoPageUrl(photo.id),
                getString(R.string.gallery_publish_share_text_post));
    }

    private void openPage(String url) {
        Activity activity = getActivity();
        if (activity == null) return;
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException | SecurityException error) {
            Utils.toast(activity, getString(R.string.gallery_publish_open_error,
                    error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        }
    }

    private void shareLink(String url, String prefixText) {
        Activity activity = getActivity();
        if (activity == null) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, prefixText + " " + url);
        try {
            activity.startActivity(Intent.createChooser(intent, activity.getString(R.string.share)));
        } catch (ActivityNotFoundException error) {
            Utils.toast(activity, getString(R.string.gallery_publish_open_error,
                    error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        }
    }
}
