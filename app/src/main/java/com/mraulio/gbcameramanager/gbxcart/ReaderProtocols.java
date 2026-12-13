package com.mraulio.gbcameramanager.gbxcart;

import java.util.Arrays;
import java.util.List;

/**
 * Registry of the reader protocols, one per hardware variant of the reference program
 * in context/FlashGBX-master. Resolution is by USB identity first (probe time), then
 * refined by the firmware-reported device name (the CH340 VID:PID is shared by
 * GBFlash in CH340 mode and GBxCart RW).
 */
final class ReaderProtocols {

    static final int CH340_VENDOR_ID = 0x1A86;
    static final int CH340_READER_PRODUCT_ID = 0x7523;

    // Order matters: an unidentified CH340 reader falls back to the GBxCart RW probe
    // (1 Mbaud + CH34x framing), while a firmware name containing "gbflash" resolves
    // to the GBFlash variant during resolve().
    private static final List<ReaderProtocol> PROTOCOLS = Arrays.asList(
            new JoeyJrProtocol(),
            new GameBubProtocol(),
            new EpilogueOperatorProtocol(),
            new GBFlashProtocol(false),
            new GbxCartRwProtocol(),
            new GBFlashProtocol(true));

    private ReaderProtocols() {
    }

    /** True for the CH340 USB serial chip used by GBxCart RW and GBFlash (CH340 mode). */
    static boolean isCh34x(int vendorId, int productId) {
        return vendorId == CH340_VENDOR_ID && productId == CH340_READER_PRODUCT_ID;
    }

    /** Protocol used before the firmware is identified (USB ids only). */
    static ReaderProtocol forProbe(int vendorId, int productId) {
        for (ReaderProtocol protocol : PROTOCOLS) {
            if (protocol.matchesUsb(vendorId, productId)) {
                return protocol;
            }
        }
        return GenericLkProtocol.INSTANCE;
    }

    /**
     * Protocol for an identified device: firmware identity wins over the raw USB ids
     * so that a GBFlash on CH340 is not mistaken for a GBxCart RW.
     */
    static ReaderProtocol resolve(int vendorId, int productId, String usbProductName,
                                  String firmwareDeviceName) {
        for (ReaderProtocol protocol : PROTOCOLS) {
            if (protocol.matchesUsb(vendorId, productId)
                    && protocol.matchesFirmwareIdentity(firmwareDeviceName, usbProductName)) {
                return protocol;
            }
        }
        return forProbe(vendorId, productId);
    }

    static ReaderProtocol generic() {
        return GenericLkProtocol.INSTANCE;
    }

    static int probeBaudRateFor(int vendorId, int productId) {
        return forProbe(vendorId, productId).probeBaudRate();
    }
}
