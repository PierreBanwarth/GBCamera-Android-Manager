package com.mraulio.gbcameramanager.model;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity
public class GbcPalette {
    @PrimaryKey
    @NonNull
    private String paletteId;

    @ColumnInfo(name = "palette_name")
    private String paletteName;

    @ColumnInfo(name = "palette_colors")
    private String paletteColors;

    @ColumnInfo(name = "is_favorite", defaultValue = "false")
    private boolean isFavorite;

    public GbcPalette() {
    }

    public void setPaletteColors(String paletteColors) {
        this.paletteColors = paletteColors;
    }
    public String getPaletteColors() {
        return this.paletteColors;
    }

    public GbcPalette(String paletteColors, String name) {
        this.paletteColors = paletteColors;
        this.paletteId = name;
        this.isFavorite = false;
    }

    //Because the database can't store int[]
    public int[] getPaletteColorsInt() {
        if (paletteColors == null) {
            return null;
        }
        String[] colors = paletteColors.split(",");
        java.util.List<Integer> parsed = new java.util.ArrayList<>();
        for (String color : colors) {
            String trimmed = color.trim();
            if (trimmed.isEmpty()) continue;
            try {
                parsed.add(Integer.parseInt(trimmed));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (parsed.isEmpty()) return null;
        int[] intColors = new int[parsed.size()];
        for (int i = 0; i < parsed.size(); i++) intColors[i] = parsed.get(i);
        return intColors;
    }

    public void setPaletteColors(int[] colors) {
        StringBuilder builder = new StringBuilder();
        for (int color : colors) {
            builder.append(color).append(",");
        }
        paletteColors = builder.toString();
    }

    public boolean isFavorite() {
        return isFavorite;
    }

    public void setFavorite(boolean favorite) {
        isFavorite = favorite;
    }

    public String getPaletteId() {
        return paletteId;
    }

    public void setPaletteId(String paletteId) {
        this.paletteId = paletteId;
    }

    public String getPaletteName() {
        return paletteName;
    }

    public void setPaletteName(String paletteName) {
        this.paletteName = paletteName;
    }

    public Bitmap paletteViewer() {
        int[] colors = this.getPaletteColorsInt();
        if (colors == null || colors.length == 0) {
            colors = com.mraulio.gbcameramanager.gameboycameralib.constants.IndexedPalette.EVEN_DIST_PALETTE;
        }
        int size = 160;
        int half = size / 2;
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        for (int index = 0; index < Math.min(colors.length, 4); index++) {
            int left = index % 2 * half;
            int top = index / 2 * half;
            paint.setColor(colors[index]);
            canvas.drawRect(new Rect(left, top, left + half, top + half), paint);
        }
        return bitmap;
    }
}
