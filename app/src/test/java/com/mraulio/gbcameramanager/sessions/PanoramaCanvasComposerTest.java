package com.mraulio.gbcameramanager.sessions;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Assume;
import org.junit.Test;

import java.io.File;
import java.io.FileReader;
import java.util.Arrays;

public class PanoramaCanvasComposerTest {
    @Test
    public void seamKeepsIncomingPixelsOnTheMovementSide() {
        for (boolean movingRight : new boolean[]{true, false}) {
            int[] output = new int[9 * 4];
            byte[] coverage = new byte[output.length];
            int[] incoming = new int[7 * 4];
            boolean[] columns = new boolean[7];
            Arrays.fill(columns, true);
            Arrays.fill(incoming, 0xFF808080);
            for (int y = 0; y < 4; y++) {
                Arrays.fill(coverage, y * 9, y * 9 + 7, (byte) 1);
                incoming[y * 7 + 2] = 0;
            }
            PanoramaCanvasComposer.mergeFrame(output, coverage, 9, incoming, columns, 7, 4, 2, 0, movingRight);
            for (int y = 0; y < 4; y++) {
                assertEquals(movingRight ? 0 : 0xFF808080, output[y * 9 + 3]);
                assertEquals(movingRight ? 0xFF808080 : 0, output[y * 9 + 5]);
                assertEquals(0xFF808080, output[y * 9 + 8]);
            }
        }
    }

    @Test
    public void insufficientOverlapKeepsExistingPixels() {
        int[] output = {1, 1, 1, 0, 0};
        byte[] coverage = {1, 1, 1, 0, 0};
        PanoramaCanvasComposer.mergeFrame(output, coverage, 5, new int[]{2, 2, 2, 2},
                new boolean[]{true, true, true, true}, 4, 1, 1, 0, true);
        assertArrayEquals(new int[]{1, 1, 1, 2, 2}, output);
    }

    @Test
    public void replayLabSessionWhenFixtureIsAvailable() throws Exception {
        String fixture = System.getenv("PANORAMA_LAB_FIXTURE");
        Assume.assumeTrue(fixture != null && !fixture.isEmpty());
        File directory = new File(fixture);
        String name = "panorama_auto_fov45_image_seam_crop-auto_reverse";
        JsonObject diagnostic;
        try (FileReader reader = new FileReader(new File(directory, name + "_diagnostic.json"))) {
            diagnostic = JsonParser.parseReader(reader).getAsJsonObject();
        }
        JsonObject replay;
        try (FileReader reader = new FileReader(new File(directory, "android-replay.json"))) {
            replay = JsonParser.parseReader(reader).getAsJsonObject();
        }
        JsonArray frames = diagnostic.getAsJsonArray("frames");
        JsonObject bounds = diagnostic.getAsJsonObject("crop_bounds");
        int width = 128;
        int height = 112;
        int canvasWidth = bounds.get("width").getAsInt();
        int minLeft = bounds.get("left").getAsInt();
        int minTop = Integer.MAX_VALUE;
        int maxBottom = Integer.MIN_VALUE;
        for (int index = 0; index < frames.size(); index++) {
            int top = frames.get(index).getAsJsonObject().get("canvas_y").getAsInt();
            minTop = Math.min(minTop, top);
            maxBottom = Math.max(maxBottom, top + height);
        }
        int[] output = new int[canvasWidth * (maxBottom - minTop)];
        byte[] coverage = new byte[output.length];
        int[] projection = new int[width];
        boolean[] columns = new boolean[width];
        double focal = width / (2d * Math.tan(Math.toRadians(45d / 2d)));
        for (int x = 0; x < width; x++) {
            projection[x] = (int) Math.rint(focal * Math.atan((x - 63.5d) / focal) + 63.5d);
            columns[projection[x]] = true;
        }
        int[] previous = null;
        int previousLeft = 0;
        for (int index = 0; index < frames.size(); index++) {
            JsonObject frame = frames.get(index).getAsJsonObject();
                JsonArray source = replay.getAsJsonArray("sources").get(index).getAsJsonArray();
                int[] pixels = new int[width * height];
                for (int position = 0; position < pixels.length; position++) pixels[position] = source.get(position).getAsInt();
            if (previous != null) {
                double[] offset = PanoramaCanvasComposer.estimateTranslation(previous, pixels, width, height,
                        frame.get("sensor_dx").getAsDouble(), frame.get("sensor_dy").getAsDouble());
                assertEquals("frame " + index + " x", frame.get("matched_dx").getAsDouble(), offset[0], 0d);
                assertEquals("frame " + index + " y", frame.get("matched_dy").getAsDouble(), offset[1], 0d);
            }
            int[] projected = new int[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) projected[y * width + projection[x]] = pixels[y * width + x];
            }
            int left = frame.get("canvas_x").getAsInt() - minLeft;
            int top = frame.get("canvas_y").getAsInt() - minTop;
            PanoramaCanvasComposer.mergeFrame(output, coverage, canvasWidth, projected, columns,
                    width, height, left, top, index == 0 || left >= previousLeft);
            previous = pixels;
            previousLeft = left;
        }
        JsonArray expected = replay.getAsJsonArray("expected");
        int cropOffset = (bounds.get("top").getAsInt() - minTop) * canvasWidth;
        for (int y = 0; y < bounds.get("height").getAsInt(); y++) {
            for (int x = 0; x < canvasWidth; x++) {
                int position = cropOffset + y * canvasWidth + x;
                assertEquals("uncovered pixel at " + x + "," + y, 1, coverage[position]);
            assertEquals("pixel at " + x + "," + y, expected.get(y * canvasWidth + x).getAsInt(), output[position]);
            }
        }
    }
}