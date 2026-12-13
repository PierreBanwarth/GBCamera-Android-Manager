package com.mraulio.gbcameramanager.gbxcart;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Categorizes the reader compatibility issues reported by
 * {@link ReaderProtocol#liveCameraIssue} so the UI can show a localized,
 * actionable message instead of the raw protocol text. The matchers track the
 * exact issue strings built by {@link LkReaderProtocol}, {@link GameBubProtocol}
 * and {@link EpilogueOperatorProtocol}.
 */
public final class CameraCompatibility {

    /** How to stop the live camera loop and what to tell the user. */
    public enum Kind {
        /** The identified reader can run the live camera. */
        NONE,
        /** Reader firmware is older than L16 (LK readers) or 10.1.0 (GB Operator). */
        FIRMWARE_TOO_OLD,
        /** GBxCart RW board revision without a connected CLK pin. */
        CLK_PIN_MISSING,
        /** GB Operator firmware without the SDK camera commands. */
        CAMERA_COMMANDS_MISSING
    }

    /** Thrown when the live camera is blocked by a reader compatibility issue. */
    public static final class CompatibilityException extends java.io.IOException {
        public CompatibilityException(String message) {
            super(message);
        }
    }

    private static final Pattern CLK_READER = Pattern.compile("This (\\S+) board revision");
    private static final Pattern CLK_PCB = Pattern.compile("\\(PCB version ([^)]+)\\)");
    private static final Pattern DETECTED = Pattern.compile("detected (.*?)(?:\\. Update.*)?$");
    private static final Pattern CAPABILITIES = Pattern.compile("capabilities (0x[0-9A-Fa-f]+)");

    private CameraCompatibility() {}

    public static Kind kindOf(String issue) {
        if (issue == null || issue.isEmpty()) {
            return Kind.NONE;
        }
        if (issue.contains("CLK pin")) {
            return Kind.CLK_PIN_MISSING;
        }
        if (issue.contains("camera commands")) {
            return Kind.CAMERA_COMMANDS_MISSING;
        }
        if (issue.contains("firmware") && issue.contains("detected")) {
            return Kind.FIRMWARE_TOO_OLD;
        }
        return Kind.NONE;
    }

    /** The variable part of the issue (detected firmware version, PCB, capabilities). */
    public static String detailOf(String issue) {
        if (issue == null) {
            return "";
        }
        switch (kindOf(issue)) {
            case CLK_PIN_MISSING: {
                Matcher pcb = CLK_PCB.matcher(issue);
                return pcb.find() ? "PCB " + pcb.group(1) : "";
            }
            case CAMERA_COMMANDS_MISSING: {
                Matcher caps = CAPABILITIES.matcher(issue);
                return caps.find() ? caps.group(1) : "";
            }
            case FIRMWARE_TOO_OLD: {
                Matcher detected = DETECTED.matcher(issue);
                if (detected.find()) {
                    String token = detected.group(1).trim();
                    // "unknown14" reads badly: split the marker from the version.
                    if (token.startsWith("unknown")) {
                        String version = token.substring("unknown".length());
                        return version.isEmpty() ? "unknown" : "unknown (version " + version + ")";
                    }
                    return token;
                }
                return "";
            }
            default:
                return "";
        }
    }

    /** The reader id mentioned by the CLK-pin issue ("gbxcart-rw"), when present. */
    public static String readerIdOf(String issue) {
        if (issue == null) {
            return "";
        }
        Matcher reader = CLK_READER.matcher(issue);
        return reader.find() ? reader.group(1) : "";
    }
}
