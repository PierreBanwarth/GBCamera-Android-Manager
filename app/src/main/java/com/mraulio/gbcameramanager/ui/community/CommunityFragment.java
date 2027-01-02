package com.mraulio.gbcameramanager.ui.community;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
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
import android.widget.ImageButton;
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
 *     order (photos as pixelated images, videos playing INLINE in their
 *     tile — no player dialog), title, pseudo, date, theme and an action
 *     row on the card itself (Instagram-style like heart, outline when
 *     not liked and filled when liked, with the count next to it, and a
 *     copy-link affordance). Tapping a photo or the card itself does
 *     nothing — every action is a button on the card (owner decision
 *     2027-01: no dialogs, no viewers from the feed). When the collector
 *     predates the posts endpoint, the legacy photo feed is loaded and
 *     each photo is rendered as a one-item post. The feed is strictly the
 *     server order (chronological) — no sort selector, no client-side
 *     likes sorting (owner decision 2027-01: likes everywhere, sorting
 *     nowhere);</li>
 * <li>"My photos" — the publications of this install (merged from the
 *     local {@link PublishedPhotosStore}, which keeps the delete tokens
 *     and whether the id is a post or a legacy photo, and the collector's
 *     /mine endpoint), with view/share/delete actions.</li>
 * </ul>
 * Telemetry only carries coarse facts (has_display_name, result) —
 * never titles, pseudos or delete tokens.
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
    private int galleryTotal = 0;
    private boolean galleryLoading = false;
    /** A reset was requested while a load was in flight: reload once it finishes. */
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

    /** The community video currently playing inline in a feed tile, if any. */
    private InlineVideo activeVideo;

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
        Telemetry.record("community_browser_opened", new JSONObject());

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
        // Strictly the server order (chronological); the sort parameter
        // only exists for the legacy fallback URL, which always asks for
        // "recent".
        CommunityGalleryClient.listFeed(CommunityGalleryClient.SORT_RECENT, PAGE_LIMIT, offset,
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
                        galleryPostsMode = feed.postsMode;
                        if (resetPage) {
                            galleryPosts.clear();
                        }
                        galleryPosts.addAll(feed.posts);
                        galleryTotal = feed.total;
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

    /**
     * One meta line under the post media: title · @pseudo · date · theme
     * · palettes (the card is self-sufficient — the palettes used to be
     * shown in the removed post detail dialog).
     */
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
        Set<String> palettes = new LinkedHashSet<>();
        for (CommunityGalleryClient.PostItem item : post.items) {
            if (item.palette != null && !item.palette.isEmpty()) {
                palettes.add(item.palette);
            }
        }
        if (!palettes.isEmpty()) {
            parts.add(android.text.TextUtils.join(" · ", palettes));
        }
        return android.text.TextUtils.join(" · ", parts);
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
     * pixelated images (no tap action), videos with a thumbnail poster and
     * a play affordance that plays the video INLINE in the tile.
     */
    private void populateMediaRow(LinearLayout row, CommunityGalleryClient.Post post,
                                  int targetPx, int rowWidthPx) {
        // A rebind replaces the row's views: stop a video of this row first.
        if (activeVideo != null && activeVideo.videoView.getParent() == row) {
            stopInlineVideo();
        }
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
            VideoView videoView = tile.findViewById(R.id.communityTileVideo);
            final String absolute = absoluteMediaUrl(item);
            if (CommunityGalleryClient.KIND_VIDEO.equals(item.kind)) {
                play.setVisibility(View.VISIBLE);
                loadVideoThumbnail(absolute, image, targetPx);
                attachInlineVideo(tile, absolute, videoView, image, play);
            } else {
                play.setVisibility(View.GONE);
                videoView.setVisibility(View.GONE);
                loadThumbnail(absolute, image, targetPx);
                // Photos are not tappable: nothing opens from a media tap.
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
                        // user can retry with the error button or by
                        // reopening the screen.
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
            applyLikeHeart(postHolder.like, alreadyLiked);
            postHolder.like.setEnabled(!alreadyLiked);
            if (!alreadyLiked) {
                postHolder.like.setOnClickListener(v ->
                        likePost(post, postHolder, new int[]{post.likes}));
            } else {
                postHolder.like.setOnClickListener(null);
            }
            postHolder.copyLink.setOnClickListener(v -> copyPostLink(post));
            // The card itself is not tappable: no dialog, no viewer.
        }

        /** Instagram-style heart: outline when not liked, filled when liked. */
        private void applyLikeHeart(ImageButton heart, boolean liked) {
            heart.setImageResource(liked
                    ? R.drawable.ic_heart_filled : R.drawable.ic_heart_outline);
            heart.setContentDescription(getString(liked
                    ? R.string.community_liked : R.string.community_like));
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
            final ImageButton like;
            final ImageButton copyLink;

            PostHolder(View itemView) {
                super(itemView);
                mediaRow = itemView.findViewById(R.id.communityMediaRow);
                featuredStar = itemView.findViewById(R.id.communityFeaturedStar);
                meta = itemView.findViewById(R.id.tvCommunityMeta);
                likes = itemView.findViewById(R.id.tvCommunityLikes);
                like = itemView.findViewById(R.id.btnCommunityLike);
                copyLink = itemView.findViewById(R.id.btnCommunityCopyLink);
            }
        }

        class LoadMoreHolder extends RecyclerView.ViewHolder {
            LoadMoreHolder(View itemView) {
                super(itemView);
            }
        }
    }

    // ------------------------------------------------------------------
    // Inline community video playback (gallery tab)
    // ------------------------------------------------------------------

    /** The views of the tile whose video is playing inline. */
    private static final class InlineVideo {
        final VideoView videoView;
        final ImageView poster;
        final TextView play;

        InlineVideo(VideoView videoView, ImageView poster, TextView play) {
            this.videoView = videoView;
            this.poster = poster;
            this.play = play;
        }
    }

    /**
     * Plays one community video inline in its feed tile: the tap starts
     * the {@link VideoView} over the thumbnail poster, further taps
     * pause/resume — no dialog, no new screen. Only one tile plays at a
     * time; starting another restores the previous poster.
     */
    private void attachInlineVideo(View tile, final String absoluteUrl,
                                   final VideoView videoView, final ImageView poster,
                                   final TextView play) {
        tile.setOnClickListener(v -> {
            if (activeVideo != null && activeVideo.videoView == videoView) {
                // This tile is already playing: toggle pause/resume.
                if (videoView.isPlaying()) {
                    videoView.pause();
                    play.setVisibility(View.VISIBLE); // resume affordance
                } else {
                    videoView.start();
                    play.setVisibility(View.GONE);
                }
                return;
            }
            startInlineVideo(absoluteUrl, videoView, poster, play);
        });
    }

    private void startInlineVideo(String absoluteUrl, final VideoView videoView,
                                  final ImageView poster, final TextView play) {
        Context context = getContext();
        if (context == null || absoluteUrl == null || absoluteUrl.isEmpty()) return;
        stopInlineVideo();
        videoView.setOnCompletionListener(mp -> stopInlineVideo());
        videoView.setOnErrorListener((player, what, extra) -> {
            if (isAdded()) {
                Utils.toast(getContext(), getString(R.string.community_video_error,
                        "MediaPlayer " + what + "/" + extra));
            }
            stopInlineVideo();
            return true;
        });
        poster.setVisibility(View.GONE);
        play.setVisibility(View.GONE);
        videoView.setVisibility(View.VISIBLE);
        videoView.setVideoURI(Uri.parse(absoluteUrl));
        videoView.start();
        activeVideo = new InlineVideo(videoView, poster, play);
        // Telemetry: coarse fact only (a video was played inline).
        Telemetry.record("community_video_played", new JSONObject());
    }

    /** Stops the inline playback and restores the tile's poster + play glyph. */
    private void stopInlineVideo() {
        if (activeVideo == null) return;
        activeVideo.videoView.stopPlayback();
        activeVideo.videoView.setVisibility(View.GONE);
        activeVideo.poster.setVisibility(View.VISIBLE);
        activeVideo.play.setVisibility(View.VISIBLE);
        activeVideo = null;
    }

    @Override
    public void onDestroyView() {
        stopInlineVideo();
        super.onDestroyView();
    }

    // ------------------------------------------------------------------
    // Likes
    // ------------------------------------------------------------------

    private void likePost(CommunityGalleryClient.Post post, final GalleryAdapter.PostHolder holder,
                          final int[] shownLikes) {
        Context context = getContext();
        if (context == null) return;
        String installId = Telemetry.installIdOrNull(context);
        if (installId == null || installId.isEmpty()) {
            Utils.toast(context, getString(R.string.community_like_failed));
            recordLikeTelemetry("failed");
            return;
        }
        holder.like.setEnabled(false);
        // Optimistic update.
        shownLikes[0] = shownLikes[0] + 1;
        holder.likes.setText(likesLabel(shownLikes[0]));
        CommunityGalleryClient.Listener<CommunityGalleryClient.LikeResult> callback =
                new CommunityGalleryClient.Listener<CommunityGalleryClient.LikeResult>() {
                    @Override
                    public void onSuccess(CommunityGalleryClient.LikeResult result) {
                        if (!isAdded()) return;
                        likedPostIds.add(post.id);
                        shownLikes[0] = result.likes;
                        holder.likes.setText(likesLabel(shownLikes[0]));
                        holder.like.setImageResource(R.drawable.ic_heart_filled);
                        holder.like.setContentDescription(getString(R.string.community_liked));
                        holder.like.setEnabled(false);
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
                        holder.likes.setText(likesLabel(shownLikes[0]));
                        holder.like.setImageResource(R.drawable.ic_heart_outline);
                        holder.like.setContentDescription(getString(R.string.community_like));
                        holder.like.setEnabled(true);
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

    /**
     * Copies one feed post's public page URL to the clipboard — no share
     * sheet, no browser (owner decision 2027-01: the card is
     * self-sufficient, nothing opens from the feed).
     */
    private void copyPostLink(CommunityGalleryClient.Post post) {
        Context context = getContext();
        if (context == null) return;
        String url = feedPostPageUrl(post);
        ClipboardManager clipboard =
                (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText(
                getString(R.string.community_tab_gallery), url));
        Utils.toast(context, getString(R.string.community_link_copied));
        // Telemetry: coarse fact only (a link was copied).
        Telemetry.record("community_post_link_copied", new JSONObject());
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
