package com.mraulio.gbcameramanager.ui.gallery;

final class LiveVideoPaging {
    static final int PAGE_SIZE = 12;

    static int pageCount(int count) {
        return count == 0 ? 0 : 1 + (count - 1) / PAGE_SIZE;
    }

    static int clampPage(int page, int count) {
        return Math.max(0, Math.min(page, pageCount(count) - 1));
    }

    private LiveVideoPaging() {
    }
}
