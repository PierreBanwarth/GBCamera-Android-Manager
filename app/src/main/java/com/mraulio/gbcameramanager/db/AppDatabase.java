package com.mraulio.gbcameramanager.db;

import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import androidx.annotation.NonNull;
import androidx.room.AutoMigration;
import androidx.room.Database;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.mraulio.gbcameramanager.model.GbcFrame;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.GbcPalette;
import com.mraulio.gbcameramanager.model.ImageData;
import com.mraulio.gbcameramanager.model.PanoramaFrame;
import com.mraulio.gbcameramanager.model.PanoramaSession;

@Database(entities = {GbcImage.class, GbcPalette.class, GbcFrame.class, ImageData.class,
    PanoramaSession.class, PanoramaFrame.class}, version = 10, autoMigrations = {
    @AutoMigration(from = 5, to = 6),
    @AutoMigration(from = 6, to = 7),
    @AutoMigration(from = 7, to = 8),
    @AutoMigration(from = 8, to = 9)})
@androidx.room.TypeConverters(TypeConverters.class)
public abstract class AppDatabase extends RoomDatabase {
    public static final Migration MIGRATION_9_10 = new Migration(9, 10) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            boolean hasOutputUri = false;
            try (Cursor columns = database.query("PRAGMA table_info(`panorama_sessions`)")) {
                int nameColumn = columns.getColumnIndexOrThrow("name");
                while (columns.moveToNext()) {
                    if ("output_uri".equals(columns.getString(nameColumn))) {
                        hasOutputUri = true;
                        break;
                    }
                }
            }
            if (!hasOutputUri) {
                database.execSQL("ALTER TABLE `panorama_sessions` ADD COLUMN `output_uri` TEXT");
            }
        }
    };

    public abstract ImageDao imageDao();

    public abstract ImageDataDao imageDataDao();

    public abstract PaletteDao paletteDao();

    public abstract FrameDao frameDao();

    public abstract PanoramaSessionDao panoramaSessionDao();

}