package com.mraulio.gbcameramanager.sessions;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;

import androidx.core.content.FileProvider;

import com.mraulio.gbcameramanager.db.AppDatabase;
import com.mraulio.gbcameramanager.gameboycameralib.codecs.ImageCodec;
import com.mraulio.gbcameramanager.model.GbcImage;
import com.mraulio.gbcameramanager.model.GbcPalette;
import com.mraulio.gbcameramanager.model.PanoramaFrame;
import com.mraulio.gbcameramanager.model.PanoramaSession;
import com.mraulio.gbcameramanager.utils.Utils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class PanoramaCanvasComposer {
    private static final double HORIZONTAL_FIELD_OF_VIEW_DEGREES = 45d;
    private static final int MAX_CANVAS_WIDTH = 8192;
    private static final int MAX_CANVAS_HEIGHT = 2048;
    private static final int MAX_CANVAS_PIXELS = 16_000_000;

    static final class ExportResult {
        final String uri;
        final String location;

        ExportResult(String uri, String location) {
            this.uri = uri;
            this.location = location;
        }
    }

    private static final class PlacedFrame {
        final Bitmap bitmap;
        final double yaw;
        final double pitch;
        final double roll;
        final int[] paletteColors;
        double panoramaAngle;
        double panoramaVerticalAngle;
        double canvasX;
        double canvasY;

        PlacedFrame(Bitmap bitmap, double yaw, double pitch, double roll, int[] paletteColors) {
            this.bitmap = bitmap;
            this.yaw = yaw;
            this.pitch = pitch;
            this.roll = roll;
            this.paletteColors = Arrays.copyOf(paletteColors, paletteColors.length);
        }
    }

    static ExportResult composeAndExport(Context context, AppDatabase database, PanoramaSession session,
                                         List<PanoramaFrame> frames) throws IOException {
        List<PlacedFrame> placedFrames = loadFrames(database, frames);
        if (placedFrames.isEmpty()) throw new IOException("No saved panorama frames to compose");

        int sweepAxis = selectSweepAxis(placedFrames);
        int verticalAxis = selectVerticalAxis(placedFrames, sweepAxis);
        unwrapSweep(placedFrames, sweepAxis, true, false);
        unwrapSweep(placedFrames, verticalAxis, true, true);
        int frameWidth = placedFrames.get(0).bitmap.getWidth();
        int canvasHeight = placedFrames.get(0).bitmap.getHeight();
        int[] shades = orderedPalette(placedFrames.get(0).paletteColors);
        double focalLength = frameWidth / (2d * Math.tan(Math.toRadians(HORIZONTAL_FIELD_OF_VIEW_DEGREES / 2d)));
        int[] previousPixels = null;
        int[] currentPixels = new int[frameWidth * canvasHeight];
        PlacedFrame previousFrame = null;
        for (PlacedFrame frame : placedFrames) {
            if (frame.bitmap.getWidth() != frameWidth || frame.bitmap.getHeight() != canvasHeight) {
                recycleFrames(placedFrames);
                throw new IOException("Panorama photos have inconsistent dimensions");
            }
            frame.bitmap.getPixels(currentPixels, 0, frameWidth, 0, 0, frameWidth, canvasHeight);
            if (previousFrame != null && previousPixels != null) {
                double predictedX = -focalLength * Math.toRadians(frame.panoramaAngle - previousFrame.panoramaAngle);
                double verticalFocalLength = focalLength * canvasHeight / frameWidth;
                double predictedY = -verticalFocalLength
                        * Math.toRadians(frame.panoramaVerticalAngle - previousFrame.panoramaVerticalAngle);
                double[] offset = estimateTranslation(previousPixels, currentPixels, frameWidth, canvasHeight,
                        predictedX, predictedY);
                frame.canvasX = previousFrame.canvasX + offset[0];
                frame.canvasY = previousFrame.canvasY + offset[1];
            }
            previousPixels = currentPixels.clone();
            previousFrame = frame;
        }

        int[] projectedX = new int[frameWidth];
        boolean[] projectedColumns = new boolean[frameWidth];
        double centerX = (frameWidth - 1) / 2d;
        for (int sourceX = 0; sourceX < frameWidth; sourceX++) {
            projectedX[sourceX] = (int) Math.rint(focalLength * Math.atan((sourceX - centerX) / focalLength) + centerX);
            projectedColumns[projectedX[sourceX]] = true;
        }
        int minLeft = Integer.MAX_VALUE;
        int maxRight = Integer.MIN_VALUE;
        int minTop = Integer.MAX_VALUE;
        int maxBottom = Integer.MIN_VALUE;
        int minFrameLeft = Integer.MAX_VALUE;
        int maxFrameLeft = Integer.MIN_VALUE;
        int commonTop = Integer.MIN_VALUE;
        int commonBottom = Integer.MAX_VALUE;
        for (PlacedFrame frame : placedFrames) {
            int frameLeft = (int) Math.rint(frame.canvasX);
            int frameTop = (int) Math.rint(frame.canvasY);
            minLeft = Math.min(minLeft, frameLeft + projectedX[0]);
            maxRight = Math.max(maxRight, frameLeft + projectedX[frameWidth - 1] + 1);
            minFrameLeft = Math.min(minFrameLeft, frameLeft);
            maxFrameLeft = Math.max(maxFrameLeft, frameLeft);
            minTop = Math.min(minTop, frameTop);
            maxBottom = Math.max(maxBottom, frameTop + canvasHeight);
            commonTop = Math.max(commonTop, frameTop);
            commonBottom = Math.min(commonBottom, frameTop + canvasHeight);
        }
        int canvasWidth = maxRight - minLeft;
        int fullHeight = maxBottom - minTop;
        if (canvasWidth <= 0 || canvasWidth > MAX_CANVAS_WIDTH || fullHeight <= 0
                || fullHeight > MAX_CANVAS_HEIGHT || (long) canvasWidth * fullHeight > MAX_CANVAS_PIXELS) {
            recycleFrames(placedFrames);
            throw new IOException("Panorama canvas is too large to compose");
        }

        int pixelCount = canvasWidth * fullHeight;
        int[] outputPixels = new int[pixelCount];
        byte[] coverage = new byte[pixelCount];
        int[] sourcePixels = new int[frameWidth * canvasHeight];
        int[] projectedPixels = new int[sourcePixels.length];
        int previousLeft = 0;
        boolean firstFrame = true;
        for (PlacedFrame frame : placedFrames) {
            frame.bitmap.getPixels(sourcePixels, 0, frameWidth, 0, 0, frameWidth, canvasHeight);
            int frameLeft = (int) Math.rint(frame.canvasX) - minLeft;
            int frameTop = (int) Math.rint(frame.canvasY) - minTop;
            for (int sourceY = 0; sourceY < canvasHeight; sourceY++) {
                int rowOffset = sourceY * frameWidth;
                for (int sourceX = 0; sourceX < frameWidth; sourceX++) {
                    projectedPixels[rowOffset + projectedX[sourceX]] = sourcePixels[rowOffset + sourceX];
                }
            }
            mergeFrame(outputPixels, coverage, canvasWidth, projectedPixels, projectedColumns,
                    frameWidth, canvasHeight, frameLeft, frameTop, firstFrame || frameLeft >= previousLeft);
            previousLeft = frameLeft;
            firstFrame = false;
        }
        recycleFrames(placedFrames);

        for (int index = 0; index < pixelCount; index++) {
            int color = outputPixels[index];
            outputPixels[index] = coverage[index] == 0 ? shades[3] : quantizeToPalette(
                    (color >> 16) & 0xFF, (color >> 8) & 0xFF, color & 0xFF, shades);
        }
        int cropTop = minTop;
        int outputHeight = fullHeight;
        if (placedFrames.size() > 1 && maxFrameLeft - minFrameLeft > fullHeight - canvasHeight
                && commonBottom - commonTop >= (canvasHeight + 1) / 2) {
            cropTop = commonTop;
            outputHeight = commonBottom - commonTop;
        }
        Bitmap canvasBitmap = Bitmap.createBitmap(canvasWidth, outputHeight, Bitmap.Config.ARGB_8888);
        canvasBitmap.setPixels(outputPixels, (cropTop - minTop) * canvasWidth, canvasWidth,
                0, 0, canvasWidth, outputHeight);
        try {
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            if (!canvasBitmap.compress(Bitmap.CompressFormat.PNG, 100, png)) {
                throw new IOException("Could not encode panorama PNG");
            }
            String name = "Panorama_" + safeName(session.getTitle()) + "_"
                    + UUID.randomUUID().toString().substring(0, 8) + ".png";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Utils.SavedExportEntry saved = Utils.saveLiveFrameToDeviceGallery(context,
                    new ByteArrayInputStream(png.toByteArray()), name);
                return new ExportResult(saved.getUri().toString(),
                    Environment.DIRECTORY_PICTURES + "/GBCamera Manager/" + name);
            }
            File directory = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
            if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) {
                throw new IOException("Picture directory is unavailable");
            }
            File output = new File(directory, name);
            try (FileOutputStream stream = new FileOutputStream(output)) {
                png.writeTo(stream);
            } catch (IOException error) {
                if (output.exists() && !output.delete()) {
                    error.addSuppressed(new IOException("Could not remove incomplete panorama PNG"));
                }
                throw error;
            }
            Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", output);
            return new ExportResult(uri.toString(), output.getAbsolutePath());
        } finally {
            canvasBitmap.recycle();
        }
    }

    static void mergeFrame(int[] output, byte[] coverage, int canvasWidth, int[] incoming,
                           boolean[] columns, int width, int height, int left, int top,
                           boolean movingRight) {
        int overlapTop = height;
        int overlapBottom = 0;
        boolean[] overlappingRows = new boolean[height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int targetX = left + x;
                if (columns[x] && targetX >= 0 && targetX < canvasWidth
                        && coverage[(top + y) * canvasWidth + targetX] != 0) {
                    overlappingRows[y] = true;
                    overlapTop = Math.min(overlapTop, y);
                    overlapBottom = y + 1;
                    break;
                }
            }
        }
        int bestLeft = 0;
        int bestWidth = 0;
        if (overlapBottom > overlapTop) {
            boolean continuous = true;
            for (int y = overlapTop; y < overlapBottom; y++) continuous &= overlappingRows[y];
            if (continuous) {
                int runLeft = 0;
                int runWidth = 0;
                for (int x = 0; x < width; x++) {
                    int targetX = left + x;
                    boolean full = columns[x] && targetX >= 0 && targetX < canvasWidth;
                    for (int y = overlapTop; full && y < overlapBottom; y++) {
                        full = coverage[(top + y) * canvasWidth + targetX] != 0;
                    }
                    if (full) {
                        if (runWidth == 0) runLeft = x;
                        runWidth++;
                        if (runWidth > bestWidth) {
                            bestLeft = runLeft;
                            bestWidth = runWidth;
                        }
                    } else {
                        runWidth = 0;
                    }
                }
            }
        }
        int[] path = null;
        if (bestWidth >= 3) {
            int seamHeight = overlapBottom - overlapTop;
            byte[] parents = new byte[seamHeight * bestWidth];
            int[] costs = new int[bestWidth];
            int[] nextCosts = new int[bestWidth];
            for (int y = 0; y < seamHeight; y++) {
                for (int x = 0; x < bestWidth; x++) {
                    int localX = bestLeft + x;
                    int first = output[(top + overlapTop + y) * canvasWidth + left + localX];
                    int second = incoming[(overlapTop + y) * width + localX];
                    int difference = Math.abs(((first >> 16) & 255) - ((second >> 16) & 255))
                            + Math.abs(((first >> 8) & 255) - ((second >> 8) & 255))
                            + Math.abs((first & 255) - (second & 255));
                    if (y == 0) {
                        nextCosts[x] = difference;
                    } else {
                        int parent = x > 0 ? x - 1 : x;
                        if (costs[x] < costs[parent]) parent = x;
                        if (x + 1 < bestWidth && costs[x + 1] < costs[parent]) parent = x + 1;
                        parents[y * bestWidth + x] = (byte) (parent - x);
                        nextCosts[x] = difference + costs[parent];
                    }
                }
                int[] swap = costs;
                costs = nextCosts;
                nextCosts = swap;
            }
            path = new int[seamHeight];
            int best = 0;
            for (int x = 1; x < bestWidth; x++) {
                if (costs[x] < costs[best]) best = x;
            }
            for (int y = seamHeight - 1; y >= 0; y--) {
                path[y] = bestLeft + best;
                if (y > 0) best += parents[y * bestWidth + best];
            }
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int targetX = left + x;
                if (!columns[x] || targetX < 0 || targetX >= canvasWidth) continue;
                int target = (top + y) * canvasWidth + targetX;
                boolean takeOverlap = path != null && y >= overlapTop && y < overlapBottom
                        && (movingRight ? x >= path[y - overlapTop] : x <= path[y - overlapTop]);
                if (coverage[target] == 0 || takeOverlap) output[target] = incoming[y * width + x];
                coverage[target] = 1;
            }
        }
    }

    private static List<PlacedFrame> loadFrames(AppDatabase database, List<PanoramaFrame> frames)
            throws IOException {
        List<PlacedFrame> placedFrames = new ArrayList<>();
        try {
            for (PanoramaFrame frame : frames) {
                if (!PanoramaFrame.STATUS_SAVED.equals(frame.getCaptureStatus()) || frame.getMediaId() == null) {
                    continue;
                }
                GbcImage image = database.imageDao().findByName(frame.getMediaId());
                if (image == null) continue;
                byte[] data = database.imageDataDao().getDataByImageId(frame.getMediaId());
                if (data == null) data = image.getImageBytes();
                if (data == null || data.length == 0) continue;
                data = Utils.scaleBorderlessGbcImageToFullFrame(data);
                GbcPalette palette = database.paletteDao().findByName(image.getPaletteId());
                if (palette == null) palette = database.paletteDao().findByName("bw");
                if (palette == null || palette.getPaletteColorsInt() == null) continue;
                int[] paletteColors = palette.getPaletteColorsInt();
                if (paletteColors.length != 4) continue;
                ImageCodec codec = new ImageCodec(Utils.GB_CAMERA_IMAGE_WIDTH, Utils.getGbcImageHeight(data));
                Bitmap decoded = codec.decodeWithPalette(palette.getPaletteColorsInt(), data,
                        image.isInvertPalette());
                int cropLeft = Math.max(0, (decoded.getWidth() - Utils.GB_CAMERA_CORE_IMAGE_WIDTH) / 2);
                int cropTop = Math.max(0, (decoded.getHeight() - Utils.GB_CAMERA_CORE_IMAGE_HEIGHT) / 2);
                int cropWidth = Math.min(Utils.GB_CAMERA_CORE_IMAGE_WIDTH, decoded.getWidth());
                int cropHeight = Math.min(Utils.GB_CAMERA_CORE_IMAGE_HEIGHT, decoded.getHeight());
                Bitmap bitmap = Bitmap.createBitmap(decoded, cropLeft, cropTop, cropWidth, cropHeight);
                if (bitmap != decoded) decoded.recycle();
                placedFrames.add(new PlacedFrame(bitmap, frame.getRelativeYaw(),
                    frame.getRelativePitch(), frame.getRelativeRoll(), paletteColors));
            }
            return placedFrames;
        } catch (RuntimeException error) {
            recycleFrames(placedFrames);
            throw new IOException("Could not decode saved panorama photos", error);
        }
    }

    private static int selectSweepAxis(List<PlacedFrame> frames) {
        int selectedAxis = 0;
        double largestSpan = unwrapSweep(frames, 0, false, false);
        for (int axis = 1; axis < 3; axis++) {
            double span = unwrapSweep(frames, axis, false, false);
            if (span > largestSpan) {
                largestSpan = span;
                selectedAxis = axis;
            }
        }
        return selectedAxis;
    }

    private static int selectVerticalAxis(List<PlacedFrame> frames, int sweepAxis) {
        int selectedAxis = sweepAxis == 0 ? 1 : 0;
        double largestSpan = unwrapSweep(frames, selectedAxis, false, false);
        for (int axis = 0; axis < 3; axis++) {
            if (axis == sweepAxis) continue;
            double span = unwrapSweep(frames, axis, false, false);
            if (span > largestSpan) {
                largestSpan = span;
                selectedAxis = axis;
            }
        }
        return selectedAxis;
    }

    private static double unwrapSweep(List<PlacedFrame> frames, int axis, boolean savePositions,
                                     boolean vertical) {
        if (frames.isEmpty()) return 0d;
        double first = angle(frames.get(0), axis);
        double previousRaw = first;
        double unwrapped = first;
        double minimum = first;
        double maximum = first;
        if (savePositions) setAnglePosition(frames.get(0), unwrapped, vertical);
        for (int index = 1; index < frames.size(); index++) {
            double raw = angle(frames.get(index), axis);
            unwrapped += wrapDegrees(raw - previousRaw);
            previousRaw = raw;
            minimum = Math.min(minimum, unwrapped);
            maximum = Math.max(maximum, unwrapped);
            if (savePositions) setAnglePosition(frames.get(index), unwrapped, vertical);
        }
        return maximum - minimum;
    }

    private static void setAnglePosition(PlacedFrame frame, double angle, boolean vertical) {
        if (vertical) frame.panoramaVerticalAngle = angle;
        else frame.panoramaAngle = angle;
    }

    static double[] estimateTranslation(int[] reference, int[] sample, int width, int height,
                                                double predictedX, double predictedY) {
        int centerX = (int) Math.round(predictedX);
        int centerY = (int) Math.round(predictedY);
        int radiusX = Math.min(10, width / 8);
        int radiusY = Math.min(8, height / 10);
        double bestScore = -1d;
        int bestX = centerX;
        int bestY = centerY;
        for (int offsetY = centerY - radiusY; offsetY <= centerY + radiusY; offsetY++) {
            for (int offsetX = centerX - radiusX; offsetX <= centerX + radiusX; offsetX++) {
                if (Math.abs(offsetX) > width * 2 / 3 || Math.abs(offsetY) > height / 2) continue;
                double score = normalizedCorrelation(reference, sample, width, height, offsetX, offsetY);
                double distancePenalty = (Math.abs(offsetX - centerX) + Math.abs(offsetY - centerY)) * 0.003d;
                score -= distancePenalty;
                if (score > bestScore) {
                    bestScore = score;
                    bestX = offsetX;
                    bestY = offsetY;
                }
            }
        }
        double allowedXCorrection = Math.max(3d, Math.abs(predictedX) * 0.25d);
        double allowedYCorrection = Math.max(3d, Math.abs(predictedY) * 0.25d);
        if (bestScore < 0.45d || Math.abs(bestX - predictedX) > allowedXCorrection
                || Math.abs(bestY - predictedY) > allowedYCorrection) {
            return new double[]{centerX, centerY};
        }
        return new double[]{bestX, bestY};
    }

    private static double normalizedCorrelation(int[] reference, int[] sample, int width, int height,
                                                 int offsetX, int offsetY) {
        int startX = Math.max(0, offsetX);
        int endX = Math.min(width, width + offsetX);
        int startY = Math.max(0, offsetY);
        int endY = Math.min(height, height + offsetY);
        if (endX - startX < width / 3 || endY - startY < height / 3) return -1d;

        long sumReference = 0L;
        long sumSample = 0L;
        long squareReference = 0L;
        long squareSample = 0L;
        long product = 0L;
        int samples = 0;
        for (int y = startY; y < endY; y += 2) {
            int referenceRow = y * width;
            int sampleRow = (y - offsetY) * width;
            for (int x = startX; x < endX; x += 2) {
                int first = luminance(reference[referenceRow + x]);
                int second = luminance(sample[sampleRow + x - offsetX]);
                sumReference += first;
                sumSample += second;
                squareReference += (long) first * first;
                squareSample += (long) second * second;
                product += (long) first * second;
                samples++;
            }
        }
        if (samples < 100) return -1d;
        double covariance = product - (double) sumReference * sumSample / samples;
        double varianceReference = squareReference - (double) sumReference * sumReference / samples;
        double varianceSample = squareSample - (double) sumSample * sumSample / samples;
        if (varianceReference < samples * 16d || varianceSample < samples * 16d) return -1d;
        return covariance / Math.sqrt(varianceReference * varianceSample);
    }

    private static int luminance(int color) {
        return (((color >> 16) & 0xFF) * 54 + ((color >> 8) & 0xFF) * 183 + (color & 0xFF) * 19) >> 8;
    }

    private static int[] orderedPalette(int[] paletteColors) throws IOException {
        if (paletteColors.length != 4) throw new IOException("Panorama requires a four-shade palette");
        Integer[] ordered = new Integer[4];
        for (int index = 0; index < ordered.length; index++) ordered[index] = paletteColors[index];
        Arrays.sort(ordered, (left, right) -> Integer.compare(luminance(left), luminance(right)));
        int[] result = new int[4];
        for (int index = 0; index < result.length; index++) result[index] = ordered[index] | 0xFF000000;
        return result;
    }

    private static int quantizeToPalette(int red, int green, int blue, int[] shades) {
        int value = (red * 54 + green * 183 + blue * 19) >> 8;
        for (int index = 0; index < shades.length - 1; index++) {
            int threshold = (luminance(shades[index]) + luminance(shades[index + 1])) / 2;
            if (value <= threshold) return shades[index];
        }
        return shades[shades.length - 1];
    }

    private static double angle(PlacedFrame frame, int axis) {
        switch (axis) {
            case 1: return frame.pitch;
            case 2: return frame.roll;
            default: return frame.yaw;
        }
    }

    private static double wrapDegrees(double degrees) {
        double wrapped = degrees % 360d;
        if (wrapped > 180d) return wrapped - 360d;
        if (wrapped < -180d) return wrapped + 360d;
        return wrapped;
    }

    private static String safeName(String title) {
        String safe = title == null ? "Session" : title.trim().replaceAll("[^A-Za-z0-9._-]+", "_");
        safe = safe.replaceAll("^[._-]+|[._-]+$", "");
        return safe.isEmpty() ? "Session" : safe;
    }

    private static void recycleFrames(List<PlacedFrame> frames) {
        for (PlacedFrame frame : frames) {
            if (!frame.bitmap.isRecycled()) frame.bitmap.recycle();
        }
    }

    private PanoramaCanvasComposer() {
    }
}