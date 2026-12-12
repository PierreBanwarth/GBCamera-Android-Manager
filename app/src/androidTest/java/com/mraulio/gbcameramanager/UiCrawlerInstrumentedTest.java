package com.mraulio.gbcameramanager;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.content.Intent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.UiDevice;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Automatic UI crawler: explores every reachable screen of the app by clicking
 * clickable elements (breadth-first, back navigation), takes one screenshot
 * per new screen and writes a JSON report of what was visited, clicked and
 * skipped. Destructive actions are never clicked thanks to
 * assets/crawler_denylist.json.
 *
 * Output (device): <app external files>/ui-crawl/screen_NN.png + crawl_report.json.
 * Pull it with scripts/run-ui-crawler.ps1, which replaces docs/screenshots with
 * the last successful run.
 */
@RunWith(AndroidJUnit4.class)
public class UiCrawlerInstrumentedTest {

    private static final int MAX_SCREENS = 40;
    private static final int MAX_STEPS = 200;
    private static final int MAX_DEPTH = 8;
    private static final long IDLE_TIMEOUT_MS = 4000;
    private static final int SIGNATURE_DEPTH = 12;

    private UiDevice device;
    private String appPackage;
    private File outputDir;
    private final List<String> denyTokens = new ArrayList<>();
    private final List<String> denyExactText = new ArrayList<>();
    private final List<String> denyIdTokens = new ArrayList<>();
    private final Set<String> visitedScreens = new HashSet<>();
    private final Map<String, JSONObject> screenLog = new HashMap<>();
    private int screenCounter;
    private int steps;

    @Test
    public void crawlAllScreens() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        appPackage = target.getPackageName();
        device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        loadDenyList(InstrumentationRegistry.getInstrumentation().getContext());

        outputDir = new File(target.getExternalFilesDir(null), "ui-crawl");
        deleteRecursively(outputDir);
        if (!outputDir.mkdirs() && !outputDir.isDirectory()) {
            throw new IllegalStateException("Cannot create " + outputDir);
        }

        device.executeShellCommand("svc power stayon true");
        device.wakeUp();
        device.executeShellCommand("wm dismiss-keyguard");

        device.pressHome();
        Intent launch = target.getPackageManager().getLaunchIntentForPackage(appPackage);
        assertNotNull("No launch intent for " + appPackage, launch);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        target.startActivity(launch);
        ensureAppForeground();

        try {
            explore(0);
        } finally {
            writeReport();
        }
        assertFalse("The crawler captured no screen", visitedScreens.isEmpty());
    }

    // ------------------------------------------------------------- exploration

    private android.app.UiAutomation uiAutomation() {
        return InstrumentationRegistry.getInstrumentation().getUiAutomation();
    }

    private void explore(int depth) throws Exception {
        if (screenCounter >= MAX_SCREENS || steps >= MAX_STEPS || depth > MAX_DEPTH) {
            return;
        }
        ensureAppForeground();
        if (!isAppWindow()) {
            // a fresh app process can take a few seconds before the
            // accessibility tree is published: retry once before giving up
            Thread.sleep(2000);
            ensureAppForeground();
            if (!isAppWindow()) {
                return; // never explore outside our own app (launcher, other apps)
            }
        }
        device.waitForIdle(IDLE_TIMEOUT_MS);

        String signature = screenSignature();
        if (!visitedScreens.add(signature)) {
            return;
        }
        String screenshot = captureScreen();
        JSONObject entry = new JSONObject();
        entry.put("signature", signature);
        entry.put("screenshot", screenshot);
        entry.put("depth", depth);
        entry.put("clicked", new JSONArray());
        entry.put("denied", new JSONArray());
        screenLog.put(signature, entry);
        // incremental report: an ANR or crash keeps what was already explored
        writeReport();

        // Iterative click loop: targets are re-collected from the live tree on
        // every pass, because navigation closes drawers and invalidates node
        // references. When no fresh target is found, an edge swipe re-opens
        // the navigation drawer before giving up.
        Set<String> attempted = new HashSet<>();
        int refreshes = 0;
        while (screenCounter < MAX_SCREENS && steps < MAX_STEPS && attempted.size() < 40) {
            String target = null;
            List<AccessibilityNodeInfo> clickables = new ArrayList<>();
            collectClickables(clickables);
            for (AccessibilityNodeInfo node : clickables) {
                String descriptor = describe(node);
                if (attempted.contains(descriptor)) {
                    continue;
                }
                attempted.add(descriptor);
                if (isDenied(node)) {
                    entry.getJSONArray("denied").put(descriptor);
                } else {
                    target = descriptor;
                    break;
                }
            }
            if (target == null) {
                if (refreshes < 2) {
                    refreshes++;
                    int h = device.getDisplayHeight();
                    device.swipe(15, h / 2, Math.min(600, device.getDisplayWidth() / 2),
                            h / 2, 20);
                    device.waitForIdle(IDLE_TIMEOUT_MS);
                    continue;
                }
                break;
            }
            AccessibilityNodeInfo node = findClickable(target);
            if (node == null || !node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                continue;
            }
            steps++;
            entry.getJSONArray("clicked").put(target);
            writeReport(); // record the click before it can hang the app
            device.waitForIdle(IDLE_TIMEOUT_MS);
            String after = screenSignature();
            if (after.equals(signature) || visitedScreens.contains(after)) {
                // state toggle, or the click dismissed a dialog / navigated to
                // an already visited screen: keep going on the current screen
                continue;
            }
            explore(depth + 1);
            String now = screenSignature();
            // only navigate back when we are on an unknown screen: a state
            // toggle (e.g. framing grid) changes the tree but stays in place
            if (!now.equals(signature) && !visitedScreens.contains(now)) {
                navigateBackTo(signature);
                if (!screenSignature().equals(signature)) {
                    // lost after back navigation: relaunch and crawl on from
                    // wherever the app opens
                    relaunchApp();
                    break;
                }
            }
        }

        // some screens are only reachable with gestures: the navigation drawer
        // (edge swipe) and back navigation. Drawer first: it stays on this
        // screen, while back may navigate away.
        tryGesture(depth, signature, true);
        tryGesture(depth, signature, false);
    }

    /**
     * Performs a discovery gesture (drawer swipe or back), explores whatever
     * new screen it reveals, and restores the state afterwards.
     */
    private void tryGesture(int depth, String signature, boolean drawer) throws Exception {
        if (depth + 1 > MAX_DEPTH || screenCounter >= MAX_SCREENS || steps >= MAX_STEPS) {
            return;
        }
        if (!isAppWindow()) {
            relaunchApp();
            if (!isAppWindow()) {
                return;
            }
        }
        if (drawer) {
            int h = device.getDisplayHeight();
            int w = device.getDisplayWidth();
            device.swipe(15, h / 2, Math.min(600, w / 2), h / 2, 20);
        } else {
            device.pressBack();
        }
        device.waitForIdle(IDLE_TIMEOUT_MS);
        if (!isAppWindow()) {
            // back left the app (root screen): relaunch and keep crawling
            relaunchApp();
        }
        String after = screenSignature();
        if (after.equals(signature)) {
            return;
        }
        explore(depth + 1);
        if (drawer && isAppWindow() && !visitedScreens.contains(screenSignature())) {
            device.pressBack(); // close the drawer again
            device.waitForIdle(IDLE_TIMEOUT_MS);
        }
    }

    /** Presses back until {@code signature} is visible again (bounded). */
    private void navigateBackTo(String signature) throws Exception {
        for (int i = 0; i < 3 && !screenSignature().equals(signature); i++) {
            device.pressBack();
            device.waitForIdle(IDLE_TIMEOUT_MS);
            ensureAppForeground();
        }
    }

    private void relaunchApp() throws Exception {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Intent launch = target.getPackageManager().getLaunchIntentForPackage(appPackage);
        if (launch == null) {
            return;
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        target.startActivity(launch);
        ensureAppForeground();
        device.waitForIdle(IDLE_TIMEOUT_MS);
    }

    /** Finds a currently clickable node matching a descriptor (id|class|text). */
    private AccessibilityNodeInfo findClickable(String descriptor) {
        List<AccessibilityNodeInfo> clickables = new ArrayList<>();
        collectClickables(clickables);
        for (AccessibilityNodeInfo node : clickables) {
            if (describe(node).equals(descriptor)) {
                return node;
            }
        }
        return null;
    }

    private boolean isAppWindow() {
        AccessibilityNodeInfo root = uiAutomation().getRootInActiveWindow();
        if (root == null) {
            android.util.Log.w("UiCrawler", "isAppWindow: root is null");
            return false;
        }
        String pkg = String.valueOf(root.getPackageName());
        if (!appPackage.equals(pkg)) {
            android.util.Log.w("UiCrawler", "isAppWindow: foreground package is " + pkg);
            return false;
        }
        return true;
    }

    /** Returns to the app when a system dialog (permission...) is in front. */
    private void ensureAppForeground() throws Exception {
        for (int i = 0; i < 4; i++) {
            AccessibilityNodeInfo root = uiAutomation().getRootInActiveWindow();
            if (root == null) {
                // the accessibility connection is not ready yet (fresh app
                // process): wait and retry instead of assuming we are inside
                // the app
                Thread.sleep(1000);
                continue;
            }
            if (appPackage.equals(String.valueOf(root.getPackageName()))) {
                return;
            }
            List<AccessibilityNodeInfo> clickables = new ArrayList<>();
            collectClickables(clickables);
            boolean handled = false;
            for (AccessibilityNodeInfo node : clickables) {
                String text = visibleText(node);
                if (text != null && (text.contains("allow") || text.contains("autoriser")
                        || text.contains("while using") || text.contains("pendant"))) {
                    node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    handled = true;
                    break;
                }
            }
            if (!handled) {
                device.pressBack();
            }
            device.waitForIdle(IDLE_TIMEOUT_MS);
        }
    }

    // ------------------------------------------------------- screen signatures

    private String screenSignature() throws Exception {
        StringBuilder sb = new StringBuilder();
        buildSignature(uiAutomation().getRootInActiveWindow(), sb, 0);
        return sha1(sb.toString());
    }

    private void buildSignature(AccessibilityNodeInfo node, StringBuilder sb, int depth) {
        if (node == null || depth > SIGNATURE_DEPTH) {
            return;
        }
        sb.append(depth)
                .append('|').append(node.getClassName())
                .append('|').append(node.getViewIdResourceName())
                .append('|').append(node.isClickable())
                .append('|').append(node.isScrollable())
                .append('|').append(node.getChildCount())
                .append('\n');
        for (int i = 0; i < node.getChildCount(); i++) {
            buildSignature(node.getChild(i), sb, depth + 1);
        }
    }

    // ----------------------------------------------------------- element utils

    private void collectClickables(List<AccessibilityNodeInfo> out) {
        AccessibilityNodeInfo root = uiAutomation().getRootInActiveWindow();
        if (root != null) {
            collectClickables(root, out);
        }
    }

    private void collectClickables(AccessibilityNodeInfo node,
                                   List<AccessibilityNodeInfo> out) {
        if (node == null) {
            return;
        }
        if (node.isClickable() && node.isVisibleToUser() && node.isEnabled()) {
            out.add(node);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectClickables(node.getChild(i), out);
        }
    }

    private boolean isDenied(AccessibilityNodeInfo node) {
        // state toggles trigger heavy recomputations (gallery re-filtering) and
        // have no exploration value for a screenshot crawler
        String className = String.valueOf(node.getClassName());
        for (String blocked : new String[]{"Switch", "CheckBox", "ToggleButton",
                "RadioButton"}) {
            if (className.contains(blocked)) {
                return true;
            }
        }
        String id = node.getViewIdResourceName();
        if (id != null) {
            String shortId = id.substring(id.indexOf('/') + 1).toLowerCase(Locale.ROOT);
            for (String token : denyIdTokens) {
                if (shortId.contains(token)) {
                    return true;
                }
            }
        }
        String text = visibleText(node);
        if (text != null) {
            String lower = text.toLowerCase(Locale.ROOT);
            for (String token : denyTokens) {
                if (lower.contains(token)) {
                    return true;
                }
            }
            for (String token : denyExactText) {
                if (lower.equals(token)) {
                    return true;
                }
            }
            // bare numbers (calendar day cells, years): no exploration value
            // and clicking a date froze the main thread (ANR) once
            if (text.matches("\\d{1,4}")) {
                return true;
            }
        }
        return false;
    }

    private String visibleText(AccessibilityNodeInfo node) {
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        if (text != null && text.length() > 0) {
            return text.toString();
        }
        return desc != null && desc.length() > 0 ? desc.toString() : null;
    }

    /** Clickable element key: id|class|text, with e-mail addresses masked. */
    private String describe(AccessibilityNodeInfo node) {
        String id = node.getViewIdResourceName();
        String shortId = id == null ? "-" : id.substring(id.indexOf('/') + 1);
        String text = visibleText(node);
        if (text != null && text.matches(".*[\\w.+-]+@[\\w-]+\\.[\\w.]+.*")) {
            text = text.replaceAll("[\\w.+-]+@[\\w-]+\\.[\\w.]+", "<email>");
        }
        return shortId + "|" + node.getClassName() + "|" + text;
    }

    private String captureScreen() throws Exception {
        screenCounter++;
        File out = new File(outputDir, String.format(Locale.US, "screen_%02d.png", screenCounter));
        if (!device.takeScreenshot(out)) {
            throw new IllegalStateException("takeScreenshot failed for " + out);
        }
        return out.getName();
    }

    private void loadDenyList(Context instrumentationContext) throws Exception {
        byte[] bytes = readAsset(instrumentationContext, "crawler_denylist.json");
        JSONObject json = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        JSONArray tokens = json.getJSONArray("deny_text");
        for (int i = 0; i < tokens.length(); i++) {
            denyTokens.add(tokens.getString(i).toLowerCase(Locale.ROOT));
        }
        JSONArray exact = json.getJSONArray("exact_text");
        for (int i = 0; i < exact.length(); i++) {
            denyExactText.add(exact.getString(i).toLowerCase(Locale.ROOT));
        }
        JSONArray ids = json.getJSONArray("deny_id");
        for (int i = 0; i < ids.length(); i++) {
            denyIdTokens.add(ids.getString(i).toLowerCase(Locale.ROOT));
        }
    }

    private byte[] readAsset(Context context, String name) throws Exception {
        try (java.io.InputStream in = context.getAssets().open(name);
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private void writeReport() throws Exception {
        JSONObject report = new JSONObject();
        report.put("appPackage", appPackage);
        report.put("screensVisited", visitedScreens.size());
        report.put("clicksPerformed", steps);
        report.put("screens", new JSONArray(new ArrayList<>(screenLog.values())));
        File out = new File(outputDir, "crawl_report.json");
        try (FileWriter writer = new FileWriter(out)) {
            writer.write(report.toString(2));
        }
    }

    private static void deleteRecursively(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursively(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private static String sha1(String data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1")
                    .digest(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format(Locale.US, "%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
