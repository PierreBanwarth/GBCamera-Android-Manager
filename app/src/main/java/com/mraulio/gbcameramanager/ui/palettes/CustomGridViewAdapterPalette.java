package com.mraulio.gbcameramanager.ui.palettes;

import static com.mraulio.gbcameramanager.utils.StaticValues.timesPalettesUsed;
import static com.mraulio.gbcameramanager.utils.Utils.toast;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.RelativeLayout;
import android.widget.TextView;

import com.google.android.material.card.MaterialCardView;

import com.mraulio.gbcameramanager.utils.StaticValues;
import com.mraulio.gbcameramanager.utils.Utils;
import com.mraulio.gbcameramanager.R;
import com.mraulio.gbcameramanager.model.GbcPalette;
import com.mraulio.gbcameramanager.telemetry.Telemetry;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;

/**
 * Other way to show images on the GridView, with the Text
 */
public class CustomGridViewAdapterPalette extends ArrayAdapter<GbcPalette> {
    Context context;
    int layoutResourceId;
    ArrayList<GbcPalette> data = new ArrayList<GbcPalette>();
    private boolean showTextView, checkDuplicate;
    int lastSelectedImagePosition = -1; //No image palette selected initially
    int lastSelectedFramePosition = -1; //No frame palette selected initially
    boolean showFavorite;
    CustomGridViewAdapterPalette customGridViewAdapterPalette;
    private PaletteCarouselView paletteCarousel;

    public CustomGridViewAdapterPalette(Context context, int layoutResourceId,
                                        ArrayList<GbcPalette> data, boolean showTextView, boolean checkDuplicate, boolean showFavorite) {
        super(context, layoutResourceId, data);
        this.layoutResourceId = layoutResourceId;
        this.context = context;
        this.data = data;
        this.showTextView = showTextView;
        this.showFavorite = showFavorite;
        this.checkDuplicate = checkDuplicate;
    }

    public void setCustomGridViewAdapterPalette(CustomGridViewAdapterPalette customGridViewAdapterPalette) {
        this.customGridViewAdapterPalette = customGridViewAdapterPalette;
    }

    void attachCarousel(PaletteCarouselView paletteCarousel) {
        this.paletteCarousel = paletteCarousel;
    }

    public ArrayList<GbcPalette> getPaletteData() {
        return data;
    }

    int getLastSelectedImagePosition() {
        return lastSelectedImagePosition;
    }

    int getLastSelectedFramePosition() {
        return lastSelectedFramePosition;
    }

    @Override
    public void notifyDataSetChanged() {
        super.notifyDataSetChanged();
        if (paletteCarousel != null) {
            paletteCarousel.setSelectedIndices(lastSelectedImagePosition, lastSelectedFramePosition);
        }
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View row = convertView;
        RecordHolder holder = null;
        int notSelectedColor = context.getColor(R.color.palette_card_bg);
        int selectedImageColor = context.getColor(R.color.selection_teal);
        int selectedFrameColor = context.getColor(R.color.palette_selected_frame);
        int sameSelectedPalette = context.getColor(R.color.listview_selected);
        int defaultStrokeColor = context.getColor(R.color.grid_stroke_default);
        String id = data.get(position).getPaletteId();

        if (row == null) {
            LayoutInflater inflater = ((Activity) context).getLayoutInflater();
            row = inflater.inflate(layoutResourceId, parent, false);

            holder = new RecordHolder();
            holder.txtTitle = (TextView) row.findViewById(R.id.tvPaletteName);
            holder.txtTimesUsed = (TextView) row.findViewById(R.id.tv_palette_times_used);
            holder.imageItem = (ImageView) row.findViewById(R.id.image_view_palette);
            holder.starItem = (ImageView) row.findViewById(R.id.iv_star);
            holder.cardView = (MaterialCardView) row.findViewById(R.id.cardViewPalette);
            holder.btnMenu = (TextView) row.findViewById(R.id.btn_menu_palette);
            holder.rlTvs = (RelativeLayout) row.findViewById(R.id.ly_tvs);
            row.setTag(holder);
        } else {
            holder = (RecordHolder) row.getTag();
        }
        if (showFavorite){
            holder.txtTitle.setSelected(true);

        }
        if (showFavorite && data.get(position).getPaletteId().equals(StaticValues.defaultPaletteId)) {
            holder.starItem.setVisibility(View.VISIBLE);
        } else {
            holder.starItem.setVisibility(View.GONE);
        }
        holder.cardView.setCardBackgroundColor(notSelectedColor);
        holder.imageItem.setBackgroundColor(notSelectedColor);
        int strokeColor = defaultStrokeColor;
        int strokeWidth = Math.round(1 * context.getResources().getDisplayMetrics().density);

        if (position == lastSelectedImagePosition && position == lastSelectedFramePosition) {
            strokeColor = sameSelectedPalette;
            strokeWidth = Math.round(3 * context.getResources().getDisplayMetrics().density);
        } else if (position == lastSelectedImagePosition) {
            strokeColor = selectedImageColor;
            strokeWidth = Math.round(3 * context.getResources().getDisplayMetrics().density);
        } else if (position == lastSelectedFramePosition) {
            strokeColor = selectedFrameColor;
            strokeWidth = Math.round(3 * context.getResources().getDisplayMetrics().density);
        }
        holder.cardView.setStrokeColor(ColorStateList.valueOf(strokeColor));
        holder.cardView.setStrokeWidth(strokeWidth);
        if (!showFavorite && data.get(position).isFavorite()) {
            holder.cardView.setCardBackgroundColor(context.getResources().getColor(R.color.favorite_dim));
        }
        if (!showTextView) {
            holder.txtTitle.setVisibility(View.GONE);
            holder.txtTimesUsed.setVisibility(View.GONE);
            holder.btnMenu.setVisibility(View.GONE);
        } else {
            String paletteName = data.get(position).getPaletteName();
            String showingName = (paletteName != null ? paletteName : "") + " (" + id + ")";
            holder.txtTitle.setText(showingName);

            Integer timesUsed = timesPalettesUsed.get(id);
            holder.txtTimesUsed.setText(timesUsed == null ? "0" : String.valueOf(timesUsed));

            RecordHolder finalHolder = holder;
            holder.rlTvs.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    showMenu(context, finalHolder, data.get(position).getPaletteId(), customGridViewAdapterPalette);
                }
            });

        }

        Bitmap image = data.get(position).paletteViewer();

        if (showFavorite && data.get(position).isFavorite()) {
            holder.cardView.setCardBackgroundColor(context.getResources().getColor(R.color.favorite_dim));
        }

        if (checkDuplicate) {
            for (GbcPalette objeto : Utils.gbcPalettesList) {
                if (objeto.getPaletteId().equals(id)) {
                    holder.cardView.setStrokeColor(ColorStateList.valueOf(context.getResources().getColor(R.color.duplicated)));
                }
            }
        }

        if (image != null && !image.isRecycled()) {
            holder.imageItem.setImageBitmap(image.copy(image.getConfig(), false));
            image.recycle();
        }
        return row;
    }

    private class RecordHolder {
        TextView txtTitle, btnMenu, txtTimesUsed;
        MaterialCardView cardView;
        ImageView imageItem, starItem;
        RelativeLayout rlTvs;
    }

    // Method to update the last palette used for the image
    public void setLastSelectedImagePosition(int position) {
        lastSelectedImagePosition = position;
    }

    // Method to update the last palette used for the image
    public void setLastSelectedFramePosition(int position) {
        lastSelectedFramePosition = position;
    }

    public static void showMenu(Context context, RecordHolder finalHolder, String paletteId, CustomGridViewAdapterPalette customGridViewAdapterPalette) {
        PopupMenu popupMenu = new PopupMenu(context, finalHolder.btnMenu);
        popupMenu.getMenuInflater().inflate(R.menu.menu_default_pal_fram, popupMenu.getMenu());
        popupMenu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(android.view.MenuItem item) {
                switch (item.getItemId()) {
                    case R.id.menu_default:
                        toast(context, "Default: " + paletteId);
                        SharedPreferences.Editor editor = StaticValues.sharedPreferences.edit();
                        editor.putString("default_palette_id", paletteId);
                        editor.apply();
                        StaticValues.defaultPaletteId = paletteId;
                        // Telemetry: default palette changed (palette id may be user-defined, trimmed)
                        JSONObject defaultPalettePayload = new JSONObject();
                        try {
                            defaultPalettePayload.put("palette_id", paletteId == null ? null : paletteId.length() > 60 ? paletteId.substring(0, 60) : paletteId);
                        } catch (JSONException ignored) {
                        }
                        Telemetry.record("default_palette_changed", defaultPalettePayload);
                        if (customGridViewAdapterPalette != null) {
                            customGridViewAdapterPalette.notifyDataSetChanged();
                        }
                        return true;

                    default:
                        return false;
                }
            }
        });
        popupMenu.show();
    }
}