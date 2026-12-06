package com.mraulio.gbcameramanager.ui.palettes;

import android.content.Context;
import android.content.res.ColorStateList;
import android.widget.AdapterView;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.google.android.material.card.MaterialCardView;
import com.mraulio.gbcameramanager.model.GbcPalette;

import java.util.ArrayList;
import java.util.List;

public final class PaletteCarouselView extends HorizontalScrollView {
    public interface OnPaletteClickListener {
        void onPaletteClick(int paletteIndex);
    }

    private static final int NEUTRAL_STROKE = Color.rgb(228, 230, 235);
    private static final int IMAGE_STROKE = Color.rgb(0, 133, 119);
    private static final int FRAME_STROKE = Color.rgb(229, 138, 43);
    private static final int BOTH_STROKE = Color.rgb(174, 79, 77);

    private LinearLayout strip;
    private final List<MaterialCardView> cards = new ArrayList<>();
    private int cycleWidth;
    private int centerOffset;
    private int selectedImageIndex = -1;
    private int selectedFrameIndex = -1;
    private boolean recentering;
    private OnPaletteClickListener listener;
    private AdapterView.OnItemClickListener itemClickListener;

    public PaletteCarouselView(Context context) {
        super(context);
        initialize();
    }

    public PaletteCarouselView(Context context, AttributeSet attrs) {
        super(context, attrs);
        initialize();
    }

    public PaletteCarouselView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        initialize();
    }

    private void initialize() {
        setFillViewport(false);
        setClipToPadding(false);
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        strip = new LinearLayout(getContext());
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        addView(strip, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public void setPalettes(List<GbcPalette> palettes, int imageIndex, int frameIndex,
                            OnPaletteClickListener listener) {
        this.listener = listener;
        selectedImageIndex = imageIndex;
        selectedFrameIndex = frameIndex;
        strip.removeAllViews();
        cards.clear();

        if (palettes == null || palettes.isEmpty()) {
            cycleWidth = 0;
            centerOffset = 0;
            return;
        }

        int tileSize = dp(58);
        int itemStep = dp(66);
        int itemCount = palettes.size();
        cycleWidth = itemCount * itemStep;
        int viewportWidth = Math.max(getWidth(), getResources().getDisplayMetrics().widthPixels);
        int copies = 2 * ((viewportWidth + cycleWidth - 1) / cycleWidth) + 5;
        int centerCopy = copies / 2;
        centerOffset = centerCopy * cycleWidth;
        Bitmap[] swatches = new Bitmap[itemCount];
        for (int index = 0; index < itemCount; index++) {
            swatches[index] = palettes.get(index).paletteViewer();
        }

        for (int copy = 0; copy < copies; copy++) {
            for (int index = 0; index < itemCount; index++) {
                GbcPalette palette = palettes.get(index);
                MaterialCardView card = createPaletteCard(palette, swatches[index], index, tileSize);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(tileSize, tileSize);
                params.setMargins(dp(4), dp(4), dp(4), dp(4));
                strip.addView(card, params);
                cards.add(card);
            }
        }
        setSelectedIndices(imageIndex, frameIndex);
        int selectedIndex = imageIndex >= 0 ? imageIndex : Math.max(0, frameIndex);
        post(() -> {
            int viewport = getWidth();
            int selectedCenter = centerOffset + selectedIndex * itemStep + tileSize / 2;
            scrollTo(Math.max(0, selectedCenter - viewport / 2), 0);
        });
    }

    public void setAdapter(CustomGridViewAdapterPalette adapter) {
        adapter.attachCarousel(this);
        setPalettes(adapter.getPaletteData(), adapter.getLastSelectedImagePosition(),
                adapter.getLastSelectedFramePosition(), index -> {
                    if (itemClickListener != null) {
                        itemClickListener.onItemClick(null, null, index, index);
                    }
                });
    }

    public void setOnItemClickListener(AdapterView.OnItemClickListener listener) {
        itemClickListener = listener;
    }

    public void setSelectedIndices(int imageIndex, int frameIndex) {
        selectedImageIndex = imageIndex;
        selectedFrameIndex = frameIndex;
        int itemCount = cycleWidth == 0 ? 0 : cycleWidth / dp(66);
        for (int position = 0; position < cards.size(); position++) {
            int paletteIndex = position % itemCount;
            MaterialCardView card = cards.get(position);
            int color = paletteIndex == selectedImageIndex && paletteIndex == selectedFrameIndex
                    ? BOTH_STROKE
                    : paletteIndex == selectedImageIndex ? IMAGE_STROKE
                    : paletteIndex == selectedFrameIndex ? FRAME_STROKE : NEUTRAL_STROKE;
            int strokeWidth = color == NEUTRAL_STROKE ? dp(1) : dp(3);
            card.setStrokeColor(ColorStateList.valueOf(color));
            card.setStrokeWidth(strokeWidth);
        }
    }

    private MaterialCardView createPaletteCard(GbcPalette palette, Bitmap swatch,
                                               int paletteIndex, int tileSize) {
        MaterialCardView card = new MaterialCardView(getContext());
        card.setCardBackgroundColor(Color.TRANSPARENT);
        card.setCardElevation(0);
        card.setRadius(dp(6));
        card.setUseCompatPadding(false);
        card.setClickable(true);
        card.setFocusable(true);
        card.setContentPadding(dp(3), dp(3), dp(3), dp(3));
        ImageView image = new ImageView(getContext());
        image.setImageBitmap(swatch);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setContentDescription(null);
        card.addView(image, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        String paletteName = palette.getPaletteName();
        card.setContentDescription(paletteName == null || paletteName.trim().isEmpty()
                ? palette.getPaletteId() : paletteName + ", " + palette.getPaletteId());
        card.setOnClickListener(view -> {
            if (listener != null) listener.onPaletteClick(paletteIndex);
        });
        return card;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onScrollChanged(int x, int y, int oldX, int oldY) {
        super.onScrollChanged(x, y, oldX, oldY);
        if (recentering || cycleWidth <= 0) return;
        if (x < centerOffset - cycleWidth || x > centerOffset + cycleWidth) {
            int withinCycle = Math.floorMod(x, cycleWidth);
            recentering = true;
            scrollTo(centerOffset + withinCycle, y);
            recentering = false;
        }
    }
}