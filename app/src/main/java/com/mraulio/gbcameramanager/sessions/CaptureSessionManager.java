package com.mraulio.gbcameramanager.sessions;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

public final class CaptureSessionManager {
    private static final String PREFERENCES = "capture_sessions";
    private static final String SESSIONS_KEY = "sessions_json";
    private static final String ACTIVE_KEY = "active_session_id";
    private static final Pattern UNSAFE_PREFIX = Pattern.compile("[^A-Za-z0-9._-]+");
    private static final Type SESSION_LIST_TYPE = new TypeToken<List<CaptureSession>>() {}.getType();
    private static final Gson GSON = new Gson();

    public static final class CaptureSession {
        public final String id;
        public final String title;
        public final String prefix;
        public final long createdAtMs;
        public final List<String> tags;

        public CaptureSession(String id, String title, String prefix, long createdAtMs) {
            this(id, title, prefix, createdAtMs, null);
        }

        public CaptureSession(String id, String title, String prefix, long createdAtMs,
                              List<String> tags) {
            this.id = id;
            this.title = title;
            this.prefix = prefix;
            this.createdAtMs = createdAtMs;
            this.tags = tags;
        }

        public List<String> getTags() {
            return buildTags(title, tags == null ? "" : String.join(", ", tags));
        }

        public String prefixFileName(String fileName) {
            return prefix + "_" + fileName;
        }
    }

    public static synchronized CaptureSession create(Context context, String title, String prefix)
            throws IllegalArgumentException {
        return create(context, title, prefix, "");
        }

        public static synchronized CaptureSession create(Context context, String title, String prefix,
                                  String tagsInput) throws IllegalArgumentException {
        List<CaptureSession> sessions = sessions(context);
        String cleanTitle = validateTitle(title);
        String cleanPrefix = validatePrefix(prefix, sessions);
        CaptureSession session = new CaptureSession(UUID.randomUUID().toString(), cleanTitle,
            cleanPrefix, System.currentTimeMillis(), buildTags(cleanTitle, tagsInput));
        sessions.add(session);
        persist(context, sessions, session.id);
        return session;
    }

        public static synchronized CaptureSession update(Context context, String sessionId,
                                  String title, String tagsInput)
            throws IllegalArgumentException {
        List<CaptureSession> sessions = sessions(context);
        CaptureSession updated = null;
        for (int index = 0; index < sessions.size(); index++) {
            CaptureSession current = sessions.get(index);
            if (!current.id.equals(sessionId)) continue;
            updated = new CaptureSession(current.id, validateTitle(title), current.prefix,
                current.createdAtMs, buildTags(title, tagsInput));
            sessions.set(index, updated);
            break;
        }
        if (updated == null) throw new IllegalArgumentException("Session no longer exists");
        String activeId = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(ACTIVE_KEY, null);
        persist(context, sessions, activeId);
        return updated;
        }

    public static synchronized List<CaptureSession> sessions(Context context) {
        String json = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString(SESSIONS_KEY, "[]");
        try {
            List<CaptureSession> sessions = GSON.fromJson(json, SESSION_LIST_TYPE);
            return sessions == null ? new ArrayList<>() : sessions;
        } catch (RuntimeException e) {
            return new ArrayList<>();
        }
    }

    public static synchronized String exportBackup(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        return GSON.toJson(new SessionBackup(preferences.getString(SESSIONS_KEY, "[]"),
                preferences.getString(ACTIVE_KEY, null)));
    }

    public static synchronized void restoreBackup(Context context, String json) {
        SessionBackup backup = GSON.fromJson(json, SessionBackup.class);
        if (backup == null || backup.sessions == null
                || GSON.fromJson(backup.sessions, SESSION_LIST_TYPE) == null) {
            throw new IllegalArgumentException("Invalid capture session backup");
        }
        SharedPreferences.Editor editor = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putString(SESSIONS_KEY, backup.sessions);
        if (backup.active == null) editor.remove(ACTIVE_KEY); else editor.putString(ACTIVE_KEY, backup.active);
        if (!editor.commit()) throw new IllegalStateException("Unable to restore capture sessions");
    }

    private static final class SessionBackup {
        final String sessions;
        final String active;

        SessionBackup(String sessions, String active) {
            this.sessions = sessions;
            this.active = active;
        }
    }

    public static synchronized CaptureSession active(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        String activeId = preferences.getString(ACTIVE_KEY, null);
        for (CaptureSession session : sessions(context)) {
            if (session.id.equals(activeId)) return session;
        }
        return null;
    }

    public static synchronized CaptureSession findById(Context context, String id) {
        if (id == null) return null;
        for (CaptureSession session : sessions(context)) {
            if (session.id.equals(id)) return session;
        }
        return null;
    }

    public static String prefixActiveFileName(Context context, String fileName) {
        CaptureSession session = active(context);
        return session == null ? fileName : session.prefixFileName(fileName);
    }

    public static synchronized CaptureSession forMediaName(Context context, String name) {
        if (name == null) return null;
        CaptureSession match = null;
        for (CaptureSession session : sessions(context)) {
            if (name.startsWith(session.prefix + "_")
                    && (match == null || session.prefix.length() > match.prefix.length())) {
                match = session;
            }
        }
        return match;
    }

    public static String normalizePrefix(String prefix) {
        if (prefix == null) return "";
        String clean = UNSAFE_PREFIX.matcher(prefix.trim()).replaceAll("_");
        clean = clean.replaceAll("^[._-]+|[._-]+$", "");
        return clean;
    }

    static String validateTitle(String title) {
        String cleanTitle = title == null ? "" : title.trim();
        if (cleanTitle.isEmpty()) throw new IllegalArgumentException("Session title is required");
        if (cleanTitle.length() > 80) throw new IllegalArgumentException("Session title is too long");
        return cleanTitle;
    }

    static String validatePrefix(String prefix, List<CaptureSession> sessions) {
        String cleanPrefix = normalizePrefix(prefix);
        if (cleanPrefix.isEmpty()) throw new IllegalArgumentException("A filename-safe prefix is required");
        if (cleanPrefix.length() > 32) throw new IllegalArgumentException("Session prefix is too long");
        for (CaptureSession session : sessions) {
            if (session.prefix.equalsIgnoreCase(cleanPrefix)) {
                throw new IllegalArgumentException("That prefix is already used by another session");
            }
        }
        return cleanPrefix;
    }

    static List<String> buildTags(String title, String tagsInput) {
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        String cleanTitle = validateTitle(title);
        tags.add(cleanTitle);
        if (tagsInput != null) {
            for (String value : tagsInput.split(",")) {
                String tag = value.trim();
                if (tag.isEmpty()) continue;
                if (tag.length() > 40) throw new IllegalArgumentException("Session tags must be 40 characters or fewer");
                tags.add(tag);
            }
        }
        if (tags.size() > 21) throw new IllegalArgumentException("A session can have at most 20 extra tags");
        return new ArrayList<>(tags);
    }

    private static void persist(Context context, List<CaptureSession> sessions, String activeId) {
        SharedPreferences.Editor editor = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putString(SESSIONS_KEY, GSON.toJson(sessions));
        if (activeId == null) editor.remove(ACTIVE_KEY); else editor.putString(ACTIVE_KEY, activeId);
        editor.apply();
    }

    private CaptureSessionManager() {
    }
}