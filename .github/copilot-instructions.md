# GitHub Copilot instructions

Read [`AGENTS.md`](../AGENTS.md) at the repository root first: it is the single
source of truth for project identity, build commands, development rules, the
mandatory working method, and the USB knowledge base (`docs/knowledge/`,
`docs/data/`). Follow it; do not duplicate or contradict it here.

Copilot-specific reminders:

- This project is Java-only (Android, Gradle). Do not generate Kotlin files.
- Never invent USB identifiers (VID/PID), protocol bytes or hardware
  capabilities. Use the constants already defined in
  `app/src/main/java/com/mraulio/gbcameramanager/gbxcart/` and
  `app/src/main/java/com/mraulio/gbcameramanager/ui/usbserial/CameraUsbDevices.java`.
- Match the existing code style: Java 17, AndroidX, no new dependencies without
  justification.
