package com.mraulio.gbcameramanager.ui.gallery;

import android.graphics.Bitmap;

import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.sessions.CaptureSessionManager.CaptureSession;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class GalleryTimeline {
    static final class Item {
        final GbcImage image;
        final LiveVideoLibrary.Video video;
        final int photoIndex;
        final long timestampMs;
        final String sessionId;
        final String headerTitle;
        final String sessionPrefix;
        final boolean sessionHeaderFiller;
        final boolean sessionGap;
        Bitmap thumbnail;

        private Item(GbcImage image, LiveVideoLibrary.Video video, int photoIndex, long timestampMs,
                     String sessionId, String headerTitle, String sessionPrefix) {
            this(image, video, photoIndex, timestampMs, sessionId, headerTitle, sessionPrefix, false);
        }

        private Item(GbcImage image, LiveVideoLibrary.Video video, int photoIndex, long timestampMs,
                     String sessionId, String headerTitle, String sessionPrefix, boolean sessionHeaderFiller) {
            this(image, video, photoIndex, timestampMs, sessionId, headerTitle, sessionPrefix,
                sessionHeaderFiller, false);
        }

        private Item(GbcImage image, LiveVideoLibrary.Video video, int photoIndex, long timestampMs,
                 String sessionId, String headerTitle, String sessionPrefix, boolean sessionHeaderFiller,
                 boolean sessionGap) {
            this.image = image;
            this.video = video;
            this.photoIndex = photoIndex;
            this.timestampMs = timestampMs;
            this.sessionId = sessionId;
            this.headerTitle = headerTitle;
            this.sessionPrefix = sessionPrefix;
            this.sessionHeaderFiller = sessionHeaderFiller;
            this.sessionGap = sessionGap;
        }

        boolean isVideo() {
            return video != null;
        }

        boolean isSessionHeader() {
            return headerTitle != null;
        }

        boolean isSessionHeaderFiller() {
            return sessionHeaderFiller;
        }

        boolean isSessionGap() {
            return sessionGap;
        }

        boolean isSpacer() {
            return image == null && video == null && !isSessionHeader()
                    && !sessionHeaderFiller && !sessionGap;
        }
    }

    static List<Item> merge(List<GbcImage> photos, List<LiveVideoLibrary.Video> videos) {
        return merge(photos, videos, Collections.emptyList());
    }

    static List<Item> merge(List<GbcImage> photos, List<LiveVideoLibrary.Video> videos,
                            List<CaptureSession> sessions) {
        Map<String, SessionGroup> groups = new LinkedHashMap<>();
        for (int index = 0; index < photos.size(); index++) {
            GbcImage image = photos.get(index);
            Date creationDate = image.getCreationDate();
            add(groups, new Item(image, null, index, creationDate == null ? 0 : creationDate.getTime(),
                    null, null, null), findSession(image.getName(), sessions), hasTags(image));
        }
        for (LiveVideoLibrary.Video video : videos) {
            add(groups, new Item(null, video, -1, videoTimestamp(video.name), null, null, null),
                    findSession(video.name, sessions), false);
        }
        List<SessionGroup> orderedGroups = new ArrayList<>(groups.values());
        for (SessionGroup group : orderedGroups) {
            group.items.sort(Comparator.comparingLong((Item item) -> item.timestampMs).reversed());
        }
        orderedGroups.sort((left, right) -> {
            int priorityDifference = Integer.compare(groupPriority(left), groupPriority(right));
            return priorityDifference != 0 ? priorityDifference
                : Long.compare(right.latestTimestamp, left.latestTimestamp);
        });
        List<Item> items = new ArrayList<>(photos.size() + videos.size() + orderedGroups.size() * 3);
        for (SessionGroup group : orderedGroups) {
            if (group.session != null) {
                if (!items.isEmpty()) {
                    while (items.size() % 3 != 0) items.add(spacer());
                    items.add(sessionGap());
                    items.add(sessionGap());
                    items.add(sessionGap());
                }
                while (items.size() % 3 != 0) items.add(spacer());
                items.add(sessionHeaderFiller(group.session));
                items.add(new Item(null, null, -1, group.latestTimestamp, group.session.id,
                        group.session.title, group.session.prefix));
                items.add(sessionHeaderFiller(group.session));
            }
            items.addAll(group.items);
        }
        return items;
    }

    private static void add(Map<String, SessionGroup> groups, Item item, CaptureSession session,
                            boolean hasTags) {
        String key = session != null ? "session:" + session.id : hasTags ? "tagged" : "untagged";
        SessionGroup group = groups.get(key);
        if (group == null) {
            group = new SessionGroup(session, hasTags);
            groups.put(key, group);
        }
        group.items.add(item);
        group.latestTimestamp = Math.max(group.latestTimestamp, item.timestampMs);
        if (session != null) {
            Item tagged = new Item(item.image, item.video, item.photoIndex, item.timestampMs,
                    session.id, null, session.prefix);
            group.items.set(group.items.size() - 1, tagged);
        }
    }

    private static int groupPriority(SessionGroup group) {
        if (group.session != null) return 0;
        return group.hasTags ? 1 : 2;
    }

    private static boolean hasTags(GbcImage image) {
        return image.getTags() != null && !image.getTags().isEmpty();
    }

    private static Item spacer() {
        return new Item(null, null, -1, 0, null, null, null);
    }

    private static Item sessionHeaderFiller(CaptureSession session) {
        return new Item(null, null, -1, 0, session.id, null, session.prefix, true);
    }

    private static Item sessionGap() {
        return new Item(null, null, -1, 0, null, null, null, false, true);
    }

    private static CaptureSession findSession(String name, List<CaptureSession> sessions) {
        CaptureSession match = null;
        if (name == null) return null;
        for (CaptureSession session : sessions) {
            if (name.startsWith(session.prefix + "_")
                    && (match == null || session.prefix.length() > match.prefix.length())) {
                match = session;
            }
        }
        return match;
    }

    private static final class SessionGroup {
        final CaptureSession session;
        final boolean hasTags;
        final List<Item> items = new ArrayList<>();
        long latestTimestamp;

        SessionGroup(CaptureSession session, boolean hasTags) {
            this.session = session;
            this.hasTags = hasTags;
        }
    }

    static Item atPagePosition(List<Item> items, int page, int pageSize, int position) {
        if (page < 0 || pageSize <= 0 || position < 0) return null;
        int index = page * pageSize + position;
        return index < items.size() ? items.get(index) : null;
    }

    private static long videoTimestamp(String name) {
        if (name == null) return 0;
        int marker = name.indexOf("GBCamera_Live_");
        if (marker < 0 || name.length() < marker + "GBCamera_Live_".length() + 15) return 0;
        String timestamp = name.substring(marker + "GBCamera_Live_".length(),
            marker + "GBCamera_Live_".length() + 15);
        try {
            Date parsed = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).parse(timestamp);
            return parsed == null ? 0 : parsed.getTime();
        } catch (ParseException e) {
            return 0;
        }
    }

    private GalleryTimeline() {
    }
}