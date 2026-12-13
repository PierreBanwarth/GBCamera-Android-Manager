package com.mraulio.gbcameramanager.ui.gallery;

import android.graphics.Bitmap;

import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.PanoramaFrame;
import com.mraulio.gbcameramanager.model.PanoramaSession;
import com.mraulio.gbcameramanager.sessions.CaptureSessionManager.CaptureSession;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Comparator;

final class GalleryTimeline {
    static final class Item {
        final GbcImage image;
        final LiveVideoLibrary.Video video;
        final int photoIndex;
        final long timestampMs;
        final String sessionId;
        final String headerTitle;
        final String sessionPrefix;
        final boolean panoramaSession;
        final String panoramaUri;
        final boolean sessionHeaderFiller;
        final boolean sessionGap;
        Bitmap thumbnail;

        private Item(GbcImage image, LiveVideoLibrary.Video video, int photoIndex, long timestampMs,
                     String sessionId, String headerTitle, String sessionPrefix) {
            this(image, video, photoIndex, timestampMs, sessionId, headerTitle, sessionPrefix,
                    false, false, false, null);
        }

        private Item(GbcImage image, LiveVideoLibrary.Video video, int photoIndex, long timestampMs,
                     String sessionId, String headerTitle, String sessionPrefix, boolean sessionHeaderFiller) {
            this(image, video, photoIndex, timestampMs, sessionId, headerTitle, sessionPrefix,
                    sessionHeaderFiller, false, false, null);
        }

        private Item(GbcImage image, LiveVideoLibrary.Video video, int photoIndex, long timestampMs,
                 String sessionId, String headerTitle, String sessionPrefix, boolean sessionHeaderFiller,
                 boolean sessionGap) {
                this(image, video, photoIndex, timestampMs, sessionId, headerTitle, sessionPrefix,
                    sessionHeaderFiller, sessionGap, false, null);
            }

            private Item(GbcImage image, LiveVideoLibrary.Video video, int photoIndex, long timestampMs,
                     String sessionId, String headerTitle, String sessionPrefix, boolean sessionHeaderFiller,
                     boolean sessionGap, boolean panoramaSession) {
                this(image, video, photoIndex, timestampMs, sessionId, headerTitle, sessionPrefix,
                        sessionHeaderFiller, sessionGap, panoramaSession, null);
            }

            private Item(GbcImage image, LiveVideoLibrary.Video video, int photoIndex, long timestampMs,
                     String sessionId, String headerTitle, String sessionPrefix, boolean sessionHeaderFiller,
                     boolean sessionGap, boolean panoramaSession, String panoramaUri) {
            this.image = image;
            this.video = video;
            this.photoIndex = photoIndex;
            this.timestampMs = timestampMs;
            this.sessionId = sessionId;
            this.headerTitle = headerTitle;
            this.sessionPrefix = sessionPrefix;
            this.panoramaSession = panoramaSession;
            this.panoramaUri = panoramaUri;
            this.sessionHeaderFiller = sessionHeaderFiller;
            this.sessionGap = sessionGap;
        }

        boolean isVideo() {
            return video != null;
        }

        boolean carriesSameMediaAs(Item other) {
            if (other == null) return false;
            if (image != null || other.image != null) return image == other.image;
            if (video != null || other.video != null) return video == other.video;
            if (panoramaUri != null || other.panoramaUri != null)
                return panoramaUri != null && panoramaUri.equals(other.panoramaUri);
            return false;
        }

        boolean isSessionHeader() {
            return headerTitle != null;
        }

        boolean isPanoramaSession() {
            return panoramaSession;
        }

        boolean isPanoramaImage() {
            return panoramaUri != null;
        }

        boolean isSessionHeaderFiller() {
            return sessionHeaderFiller;
        }

        boolean isSessionGap() {
            return sessionGap;
        }

        boolean isSpacer() {
            return image == null && video == null && !isPanoramaImage() && !isSessionHeader()
                    && !sessionHeaderFiller && !sessionGap;
        }
    }

    static List<Item> merge(List<GbcImage> photos, List<LiveVideoLibrary.Video> videos) {
        return merge(photos, videos, Collections.emptyList());
    }

    static List<Item> merge(List<GbcImage> photos, List<LiveVideoLibrary.Video> videos,
                            List<CaptureSession> sessions) {
        return merge(photos, videos, sessions, Collections.emptyList(), Collections.emptyList());
    }

    static List<Item> merge(List<GbcImage> photos, List<LiveVideoLibrary.Video> videos,
                            List<CaptureSession> sessions, List<PanoramaSession> panoramaSessions,
                            List<PanoramaFrame> panoramaFrames) {
        Map<String, SessionGroup> groups = new LinkedHashMap<>();
        Map<String, PanoramaSession> panoramaSessionsById = new HashMap<>();
        for (PanoramaSession session : panoramaSessions) {
            if (session.getOutputUri() != null) panoramaSessionsById.put(session.getSessionId(), session);
        }
        Map<String, PanoramaSession> panoramaSessionsByMediaId = new HashMap<>();
        for (PanoramaFrame frame : panoramaFrames) {
            if (!PanoramaFrame.STATUS_SAVED.equals(frame.getCaptureStatus()) || frame.getMediaId() == null) continue;
            PanoramaSession session = panoramaSessionsById.get(frame.getSessionId());
            if (session != null) panoramaSessionsByMediaId.put(frame.getMediaId(), session);
        }
        for (int index = 0; index < photos.size(); index++) {
            GbcImage image = photos.get(index);
            Date creationDate = image.getCreationDate();
            add(groups, new Item(image, null, index, creationDate == null ? 0 : creationDate.getTime(),
                    null, null, null), findSession(image.getName(), sessions),
                    panoramaSessionsByMediaId.get(image.getHashCode()), hasTags(image));
        }
        for (LiveVideoLibrary.Video video : videos) {
            add(groups, new Item(null, video, -1, videoTimestamp(video.name), null, null, null),
                    findSession(video.name, sessions), null, false);
        }
        for (PanoramaSession session : panoramaSessions) {
            if (session.getOutputUri() == null) continue;
            String key = "panorama:" + session.getSessionId();
            SessionGroup group = groups.get(key);
            if (group == null) {
                group = new SessionGroup(null, session, false);
                groups.put(key, group);
            }
            group.items.add(new Item(null, null, -1, session.getCreatedAtMs(), session.getSessionId(),
                    null, null, false, false, true, session.getOutputUri()));
            group.latestTimestamp = Math.max(group.latestTimestamp, session.getCreatedAtMs());
        }
        List<SessionGroup> orderedGroups = new ArrayList<>(groups.values());
        for (SessionGroup group : orderedGroups) {
            Collections.sort(group.items, new Comparator<Item>() {
                @Override
                public int compare(Item left, Item right) {
                    return Long.compare(right.timestampMs, left.timestampMs);
                }
            });
        }
        Collections.sort(orderedGroups, new Comparator<SessionGroup>() {
            @Override
            public int compare(SessionGroup left, SessionGroup right) {
                int priorityDifference = Integer.compare(groupPriority(left), groupPriority(right));
                return priorityDifference != 0 ? priorityDifference
                    : Long.compare(right.latestTimestamp, left.latestTimestamp);
            }
        });
        List<Item> items = new ArrayList<>(photos.size() + videos.size() + orderedGroups.size() * 3);
        for (SessionGroup group : orderedGroups) {
            if (group.sessionId != null) {
                if (!items.isEmpty()) {
                    while (items.size() % 3 != 0) items.add(spacer());
                    items.add(sessionGap());
                    items.add(sessionGap());
                    items.add(sessionGap());
                }
                while (items.size() % 3 != 0) items.add(spacer());
                items.add(sessionHeaderFiller(group));
                items.add(new Item(null, null, -1, group.latestTimestamp, group.sessionId,
                    group.sessionTitle, group.sessionPrefix, false, false, group.panoramaSession));
                items.add(sessionHeaderFiller(group));
            }
            items.addAll(group.items);
        }
        return items;
    }

    private static void add(Map<String, SessionGroup> groups, Item item, CaptureSession session,
                            PanoramaSession panoramaSession, boolean hasTags) {
        if (panoramaSession != null) session = null;
        String key = panoramaSession != null ? "panorama:" + panoramaSession.getSessionId()
                : session != null ? "session:" + session.id : hasTags ? "tagged" : "untagged";
        SessionGroup group = groups.get(key);
        if (group == null) {
            group = new SessionGroup(session, panoramaSession, hasTags);
            groups.put(key, group);
        }
        group.items.add(item);
        group.latestTimestamp = Math.max(group.latestTimestamp, item.timestampMs);
        if (group.sessionId != null) {
            Item tagged = new Item(item.image, item.video, item.photoIndex, item.timestampMs,
                group.sessionId, null, group.sessionPrefix, false, false, group.panoramaSession);
            group.items.set(group.items.size() - 1, tagged);
        }
    }

    private static int groupPriority(SessionGroup group) {
        if (group.sessionId != null) return 0;
        return group.hasTags ? 1 : 2;
    }

    private static boolean hasTags(GbcImage image) {
        return image.getTags() != null && !image.getTags().isEmpty();
    }

    private static Item spacer() {
        return new Item(null, null, -1, 0, null, null, null);
    }

    private static Item sessionHeaderFiller(SessionGroup group) {
        return new Item(null, null, -1, 0, group.sessionId, null, group.sessionPrefix,
                true, false, group.panoramaSession);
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
        final String sessionId;
        final String sessionTitle;
        final String sessionPrefix;
        final boolean panoramaSession;
        final boolean hasTags;
        final List<Item> items = new ArrayList<>();
        long latestTimestamp;

        SessionGroup(CaptureSession session, PanoramaSession panoramaSession, boolean hasTags) {
            this.sessionId = panoramaSession != null ? panoramaSession.getSessionId()
                : session == null ? null : session.id;
            this.sessionTitle = panoramaSession != null ? panoramaSession.getTitle()
                : session == null ? null : session.title;
            this.sessionPrefix = panoramaSession != null ? null : session == null ? null : session.prefix;
            this.panoramaSession = panoramaSession != null;
            this.hasTags = hasTags;
        }
    }

    static Item atPagePosition(List<Item> items, int page, int pageSize, int position) {
        if (page < 0 || pageSize <= 0 || position < 0) return null;
        int index = page * pageSize + position;
        return index < items.size() ? items.get(index) : null;
    }

    static List<Item> newestFirst(List<Item> items) {
        List<Item> media = new ArrayList<>();
        for (Item item : items) {
            if (item.image != null || item.isVideo() || item.isPanoramaImage()) media.add(item);
        }
        Collections.sort(media, new Comparator<Item>() {
            @Override
            public int compare(Item left, Item right) {
                return Long.compare(right.timestampMs, left.timestampMs);
            }
        });
        return media;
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