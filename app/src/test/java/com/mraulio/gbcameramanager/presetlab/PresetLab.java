package com.mraulio.gbcameramanager.presetlab;

import com.mraulio.gbcameramanager.gbxcart.GBxCartCommands;
import com.mraulio.gbcameramanager.gbxcart.LiveExposureFormat;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Preset Lab: a pure-JVM harness that derives Game Boy Camera live presets
 * from the owner's own photos, so no preset value is ever invented. For each
 * photo it crops to the 8:7 sensor ratio, reduces it to the 128x112 luma grid
 * the simulated sensor consumes, then sweeps the real parameter space —
 * exposure (multiplicative luminance ladder with the simulator's
 * luma-to-exposure correspondence), all 10 dither patterns, all 16 contrast
 * levels, both dither light tables and all 4 edge operations — quantizing
 * every point with the real {@code GbCameraFrameEncoder.encode} and scoring
 * it with the real {@code LiveExposureAnalysis} (tone entropy minus clipping
 * and out-of-bounds penalties). The best candidates per scene are reported as
 * ready-to-paste {@code LiveCameraProfile} lines.
 *
 * <p><b>Usage</b> (the real-folder scan depends on the environment and is
 * not unit-tested — this Javadoc is the documentation of the entry point):
 * <ol>
 * <li>Put the owner's photos in scene folders under the input root, one
 * folder per scene type (e.g. portrait, paysage, rue, interieur, nuit,
 * document): {@code <input>/<scene>/*.jpg | *.jpeg | *.png}. Files directly
 * in the input root and other file types are ignored.</li>
 * <li>Run {@code ./gradlew presetLab} from the repository root. The input
 * root comes from the {@code PRESET_LAB_INPUT} environment variable
 * (default {@code presetlab/input}), the output root from
 * {@code PRESET_LAB_OUTPUT} (default {@code presetlab/output}); both resolve
 * against the repository root.</li>
 * <li>Read the results: per scene, {@code <output>/<scene>/results.csv} (one
 * row per photo and candidate: equivalent exposure, entropy, clipping,
 * score), three preview PNGs of the best combinations
 * ({@code preview_rank<i>_<candidate>.png}, 128x112 frames upscaled x4), and
 * {@code <output>/<scene>/summary.md} with the winner as a ready-to-paste
 * LiveCameraProfile line. {@code <output>/summary.md} lists all scenes.</li>
 * </ol>
 *
 * <p>When the input folder does not exist the harness prints a usage message
 * and exits with code 0 (documented behaviour: a missing input folder is a
 * setup state, not a tool failure).
 *
 * <p>Photos are decoded with {@code javax.imageio.ImageIO} through reflection:
 * AGP compiles the unit-test sources against {@code java.base} only
 * (android.jar patched into the module), so {@code java.awt} and
 * {@code javax.imageio} types cannot be referenced at compile time here, but
 * they are present in the full JDK the {@code presetLab} task runs on. The
 * preview PNGs are written by the pure-{@code java.base} {@link GrayPng}.
 *
 * <p>Known limitation reported in every summary: the edge operation
 * Horizontal is broken on the tested hardware (docs/data/known_issues.json,
 * "edge-modes-horizontal-and-none-return-white-frames"); the simulator scores
 * all edge modes identically, so ties are broken towards 2D, then Vertical,
 * then None, and Horizontal is only kept for completeness.
 */
public final class PresetLab {

    static final String DEFAULT_INPUT = "presetlab/input";
    static final String DEFAULT_OUTPUT = "presetlab/output";
    static final int TOP_COMBINATIONS_PER_SCENE = 3;
    static final int PREVIEW_SCALE = 4;
    private static final String[] IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png"};

    /** Decoded photo: bulk ARGB pixels in the BufferedImage.getRGB layout. */
    static final class PhotoPixels {
        final int width;
        final int height;
        final int[] argb;

        PhotoPixels(int width, int height, int[] argb) {
            this.width = width;
            this.height = height;
            this.argb = argb;
        }
    }

    /** Result of one photo's sweep, shared by the 4 edge variants of a tone combination. */
    static final class PhotoSweep {
        final String photoName;
        final Map<String, CandidateScorer.SweepResult> byToneId = new LinkedHashMap<>();

        PhotoSweep(String photoName) {
            this.photoName = photoName;
        }
    }

    /** A candidate's aggregate standing across all photos of a scene. */
    static final class RankedCandidate {
        final PresetCandidate candidate;
        final double meanScore;
        final double meanEntropy;
        final long meanBestExposureUs;
        final int minBestExposureUs;
        final int maxBestExposureUs;
        final int idealOutOfBoundsPhotos;
        final int bestExposureOutOfBoundsPhotos;

        RankedCandidate(PresetCandidate candidate, double meanScore, double meanEntropy,
                        long meanBestExposureUs, int minBestExposureUs, int maxBestExposureUs,
                        int idealOutOfBoundsPhotos, int bestExposureOutOfBoundsPhotos) {
            this.candidate = candidate;
            this.meanScore = meanScore;
            this.meanEntropy = meanEntropy;
            this.meanBestExposureUs = meanBestExposureUs;
            this.minBestExposureUs = minBestExposureUs;
            this.maxBestExposureUs = maxBestExposureUs;
            this.idealOutOfBoundsPhotos = idealOutOfBoundsPhotos;
            this.bestExposureOutOfBoundsPhotos = bestExposureOutOfBoundsPhotos;
        }
    }

    private PresetLab() {
    }

    public static void main(String[] args) throws IOException {
        Path input = resolvePath(System.getenv("PRESET_LAB_INPUT"), DEFAULT_INPUT);
        Path output = resolvePath(System.getenv("PRESET_LAB_OUTPUT"), DEFAULT_OUTPUT);
        run(input, output, System.out);
    }

    static Path resolvePath(String configured, String fallback) {
        if (configured != null && !configured.isBlank()) {
            return Paths.get(configured.trim());
        }
        return Paths.get(fallback);
    }

    /**
     * Runs the harness. Prints a usage message and returns normally when the
     * input folder is missing or contains no scene folder with photos.
     */
    public static void run(Path input, Path output, PrintStream out) throws IOException {
        if (!Files.isDirectory(input)) {
            out.println("Preset Lab: input folder not found: " + input.toAbsolutePath().normalize());
            printUsage(out, input, output);
            return;
        }
        Map<String, List<Path>> scenes = discoverScenes(input);
        if (scenes.isEmpty()) {
            out.println("Preset Lab: no scene folder with photos under " + input.toAbsolutePath().normalize());
            printUsage(out, input, output);
            return;
        }
        CandidateScorer scorer = new CandidateScorer();
        List<PresetCandidate> toneRepresentatives = toneRepresentatives();
        out.println("Preset Lab: input " + input.toAbsolutePath().normalize());
        out.println("Preset Lab: " + scenes.size() + " scene(s), "
                + toneRepresentatives.size() + " tone combinations, "
                + scorer.factors().length + " exposure steps");
        StringBuilder globalSummary = new StringBuilder();
        globalSummary.append("# Preset Lab results\n\n");
        for (Map.Entry<String, List<Path>> scene : scenes.entrySet()) {
            processScene(scene.getKey(), scene.getValue(), output, scorer, toneRepresentatives, out, globalSummary);
        }
        LabReports.writeText(output.resolve("summary.md"), globalSummary.toString());
        out.println("Preset Lab: done. Results in " + output.toAbsolutePath().normalize());
    }

    private static void printUsage(PrintStream out, Path input, Path output) {
        out.println();
        out.println("Usage:");
        out.println("  1. Create one folder per scene type under the input folder");
        out.println("     (portrait, paysage, rue, interieur, nuit, document, ...):");
        out.println("       " + input + "/<scene>/*.jpg | *.jpeg | *.png");
        out.println("  2. Run ./gradlew presetLab  (input/output folders can be overridden");
        out.println("     with the PRESET_LAB_INPUT / PRESET_LAB_OUTPUT environment variables)");
        out.println("  3. Read " + output + "/<scene>/results.csv, the preview PNGs and the");
        out.println("     summary.md files (ready-to-paste LiveCameraProfile lines)");
    }

    /** Scene folders of the input root that contain at least one photo, in name order. */
    static Map<String, List<Path>> discoverScenes(Path input) throws IOException {
        Map<String, List<Path>> scenes = new LinkedHashMap<>();
        try (Stream<Path> entries = Files.list(input)) {
            List<Path> folders = new ArrayList<>();
            entries.filter(Files::isDirectory).forEach(folders::add);
            folders.sort(Comparator.comparing(path -> path.getFileName().toString()));
            for (Path folder : folders) {
                List<Path> photos = photosIn(folder);
                if (!photos.isEmpty()) {
                    scenes.put(folder.getFileName().toString(), photos);
                }
            }
        }
        return scenes;
    }

    /** Photos (jpg/jpeg/png, case-insensitive) directly inside the folder, in name order. */
    static List<Path> photosIn(Path folder) throws IOException {
        List<Path> photos = new ArrayList<>();
        try (Stream<Path> entries = Files.list(folder)) {
            entries.filter(Files::isRegularFile).forEach(file -> {
                String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                for (String extension : IMAGE_EXTENSIONS) {
                    if (name.endsWith(extension)) {
                        photos.add(file);
                        break;
                    }
                }
            });
        }
        photos.sort(Comparator.comparing(path -> path.getFileName().toString()));
        return photos;
    }

    /**
     * Decodes one photo with ImageIO, reflectively (see the class Javadoc:
     * the compile-time classpath of the unit-test sources is java.base only).
     * Never called by the unit tests.
     *
     * @return the decoded pixels, or null when the file is not a readable image
     */
    static PhotoPixels readPhoto(Path file) throws IOException {
        try {
            Class<?> imageio = Class.forName("javax.imageio.ImageIO");
            Method read = imageio.getMethod("read", File.class);
            Object image = read.invoke(null, file.toFile());
            if (image == null) {
                return null;
            }
            int width = (int) image.getClass().getMethod("getWidth").invoke(image);
            int height = (int) image.getClass().getMethod("getHeight").invoke(image);
            int[] argb = (int[]) image.getClass()
                    .getMethod("getRGB", int.class, int.class, int.class, int.class,
                            int[].class, int.class, int.class)
                    .invoke(image, 0, 0, width, height, null, 0, width);
            return new PhotoPixels(width, height, argb);
        } catch (ReflectiveOperationException error) {
            throw new IOException("Cannot decode image " + file.getFileName() + ": " + error, error);
        }
    }

    /** The 320 tone combinations (dither x contrast x light table), one representative each (edge 2D). */
    static List<PresetCandidate> toneRepresentatives() {
        List<PresetCandidate> representatives = new ArrayList<>();
        for (int dither : PresetCandidate.ALL_DITHER_PATTERNS) {
            for (int contrast : PresetCandidate.ALL_CONTRAST_LEVELS) {
                for (boolean highLight : PresetCandidate.DITHER_HIGH_LIGHT_MODES) {
                    representatives.add(new PresetCandidate(dither, contrast, highLight, 0));
                }
            }
        }
        return representatives;
    }

    private static void processScene(String scene, List<Path> photos, Path output, CandidateScorer scorer,
                                     List<PresetCandidate> toneRepresentatives, PrintStream out,
                                     StringBuilder globalSummary) throws IOException {
        out.println("Preset Lab: scene \"" + scene + "\": " + photos.size() + " photo(s)");
        List<PhotoSweep> sweeps = new ArrayList<>();
        byte[] firstPhotoLuma = null;
        for (Path photo : photos) {
            long started = System.currentTimeMillis();
            PhotoPixels pixels = readPhoto(photo);
            if (pixels == null) {
                out.println("Preset Lab:   skipped (unreadable image): " + photo.getFileName());
                continue;
            }
            byte[] luma = LumaGrid.fromPixels(pixels.argb, pixels.width, pixels.height);
            if (firstPhotoLuma == null) {
                firstPhotoLuma = luma;
            }
            PhotoSweep sweep = new PhotoSweep(photo.getFileName().toString());
            for (PresetCandidate representative : toneRepresentatives) {
                sweep.byToneId.put(representative.id(), scorer.sweep(luma, representative));
            }
            sweeps.add(sweep);
            out.println("Preset Lab:   " + photo.getFileName() + ": "
                    + toneRepresentatives.size() + " combinations swept in "
                    + (System.currentTimeMillis() - started) + " ms");
        }
        if (sweeps.isEmpty()) {
            out.println("Preset Lab: scene \"" + scene + "\": no readable photo, skipped");
            return;
        }
        List<RankedCandidate> ranking = rankCandidates(sweeps, toneRepresentatives);
        Path sceneDir = output.resolve(scene);
        writeResultsCsv(sceneDir, sweeps, toneRepresentatives);
        List<String> previewFiles = writePreviews(sceneDir, ranking, sweeps.get(0),
                firstPhotoLuma, scorer);
        writeSceneSummary(sceneDir, scene, sweeps, ranking, previewFiles);
        appendGlobalSummary(globalSummary, scene, ranking, sweeps.size());
        out.println("Preset Lab: scene \"" + scene + "\" done: best " + ranking.get(0).candidate.describe());
    }

    /** Aggregates every candidate (tone x edge) over the photos and sorts them. */
    static List<RankedCandidate> rankCandidates(List<PhotoSweep> sweeps,
                                                 List<PresetCandidate> toneRepresentatives) {
        List<RankedCandidate> ranking = new ArrayList<>();
        for (PresetCandidate representative : toneRepresentatives) {
            double scoreSum = 0;
            double entropySum = 0;
            long exposureSum = 0;
            int minExposure = Integer.MAX_VALUE;
            int maxExposure = Integer.MIN_VALUE;
            int idealOutOfBounds = 0;
            int bestOutOfBounds = 0;
            for (PhotoSweep sweep : sweeps) {
                CandidateScorer.SweepResult result = sweep.byToneId.get(representative.id());
                scoreSum += result.bestScore;
                entropySum += result.bestEntropy;
                exposureSum += result.bestExposureUs;
                minExposure = Math.min(minExposure, result.bestExposureUs);
                maxExposure = Math.max(maxExposure, result.bestExposureUs);
                if (!result.idealExposureWithinBounds) idealOutOfBounds++;
                if (!ExposureSweep.withinRegisterBounds(result.bestExposureUs)) bestOutOfBounds++;
            }
            int photoCount = sweeps.size();
            for (int edge : PresetCandidate.ALL_EDGE_OPERATIONS) {
                PresetCandidate candidate = representative.withEdgeOperation(edge);
                ranking.add(new RankedCandidate(candidate,
                        scoreSum / photoCount, entropySum / photoCount, exposureSum / photoCount,
                        minExposure, maxExposure, idealOutOfBounds, bestOutOfBounds));
            }
        }
        ranking.sort(Comparator
                .comparingDouble((RankedCandidate entry) -> -entry.meanScore)
                .thenComparingInt(entry -> PresetCandidate.edgePreference(entry.candidate.edgeOperation))
                .thenComparing(entry -> entry.candidate.id()));
        return ranking;
    }

    /** One row per photo and candidate: the candidate's best exposure point of that photo. */
    static void writeResultsCsv(Path sceneDir, List<PhotoSweep> sweeps,
                                List<PresetCandidate> toneRepresentatives) throws IOException {
        StringBuilder csv = new StringBuilder();
        csv.append(LabReports.csvLine("photo", "candidate", "dither", "contrast", "dither_high_light",
                "edge", "exposure_factor", "equivalent_exposure_us", "exposure_in_register_bounds",
                "ideal_exposure_us", "ideal_exposure_in_bounds",
                "entropy", "clipped_high_tiles", "clipped_low_tiles", "score", "rank")).append('\n');
        for (PhotoSweep sweep : sweeps) {
            List<RankedCandidate> photoRanking =
                    rankCandidates(java.util.Collections.singletonList(sweep), toneRepresentatives);
            for (int rank = 0; rank < photoRanking.size(); rank++) {
                RankedCandidate entry = photoRanking.get(rank);
                PresetCandidate candidate = entry.candidate;
                CandidateScorer.SweepResult result = sweep.byToneId.get(toneIdOf(candidate));
                csv.append(LabReports.csvLine(
                        sweep.photoName,
                        candidate.id(),
                        GBxCartCommands.getDitherLabel(candidate.ditherPattern),
                        String.valueOf(candidate.contrastLevel),
                        candidate.ditherHighLight ? "high" : "low",
                        GBxCartCommands.getEdgeLabel(candidate.edgeOperation),
                        String.format(Locale.ROOT, "%.4f", result.bestFactor),
                        String.valueOf(result.bestExposureUs),
                        ExposureSweep.withinRegisterBounds(result.bestExposureUs) ? "yes" : "no",
                        String.valueOf(result.idealExposureUs),
                        result.idealExposureWithinBounds ? "yes" : "no",
                        String.format(Locale.ROOT, "%.4f", result.bestEntropy),
                        String.valueOf(result.bestClippedHighTiles),
                        String.valueOf(result.bestClippedLowTiles),
                        String.format(Locale.ROOT, "%.4f", result.bestScore),
                        String.valueOf(rank + 1))).append('\n');
            }
        }
        LabReports.writeText(sceneDir.resolve("results.csv"), csv.toString());
    }

    /** Tone id of a candidate (the representative it derives from). */
    static String toneIdOf(PresetCandidate candidate) {
        return new PresetCandidate(candidate.ditherPattern, candidate.contrastLevel,
                candidate.ditherHighLight, 0).id();
    }

    /** Previews of the top combinations, rendered from the scene's first photo at each combination's best exposure. */
    static List<String> writePreviews(Path sceneDir, List<RankedCandidate> ranking,
                                      PhotoSweep firstPhoto, byte[] firstPhotoLuma,
                                      CandidateScorer scorer) throws IOException {
        List<String> files = new ArrayList<>();
        if (firstPhotoLuma == null) return files;
        int rank = 1;
        for (RankedCandidate entry : ranking) {
            if (rank > TOP_COMBINATIONS_PER_SCENE) break;
            PresetCandidate candidate = entry.candidate;
            CandidateScorer.SweepResult result = firstPhoto.byToneId.get(toneIdOf(candidate));
            byte[] frame = scorer.encodeFrame(firstPhotoLuma, candidate, result.bestFactor);
            String file = "preview_rank" + rank + "_" + candidate.id() + ".png";
            LabReports.writePreviewPng(frame, PREVIEW_SCALE, sceneDir.resolve(file));
            files.add(file);
            rank++;
        }
        return files;
    }

    static void writeSceneSummary(Path sceneDir, String scene, List<PhotoSweep> sweeps,
                                  List<RankedCandidate> ranking, List<String> previewFiles) throws IOException {
        RankedCandidate winner = ranking.get(0);
        PresetCandidate candidate = winner.candidate;
        int recommendedExposure = GBxCartCommands.snapExposureToGbPhotoValue(
                Math.max(ExposureSweep.MIN_PHYSICAL_EXPOSURE_US,
                        Math.min(ExposureSweep.MAX_PHYSICAL_EXPOSURE_US,
                                (int) Math.round(winner.meanBestExposureUs))));
        StringBuilder md = new StringBuilder();
        md.append("# Preset Lab — scene \"").append(scene).append("\"\n\n");
        md.append("Photos analyzed: ").append(sweeps.size()).append("\n\n");
        md.append("## Top ").append(Math.min(TOP_COMBINATIONS_PER_SCENE, ranking.size()))
                .append(" combinations\n\n");
        md.append("| Rank | Candidate | Mean score | Mean entropy | Mean best exposure | Per-photo exposure range | Ideal out of bounds |\n");
        md.append("|---|---|---|---|---|---|---|\n");
        int shown = 0;
        for (RankedCandidate entry : ranking) {
            if (shown++ >= TOP_COMBINATIONS_PER_SCENE) break;
            md.append("| ").append(shown)
                    .append(" | ").append(entry.candidate.describe())
                    .append(" (").append(entry.candidate.id()).append(")")
                    .append(" | ").append(String.format(Locale.ROOT, "%.3f", entry.meanScore))
                    .append(" | ").append(String.format(Locale.ROOT, "%.3f", entry.meanEntropy))
                    .append(" | ").append(LiveExposureFormat.format((int) Math.round(entry.meanBestExposureUs)))
                    .append(" | ").append(LiveExposureFormat.format(entry.minBestExposureUs))
                    .append(" – ").append(LiveExposureFormat.format(entry.maxBestExposureUs))
                    .append(" | ").append(entry.idealOutOfBoundsPhotos).append('/')
                    .append(sweeps.size()).append(" |\n");
        }
        md.append("\n## Recommended preset\n\n");
        md.append("Best candidate: ").append(candidate.describe())
                .append(" (mean score ")
                .append(String.format(Locale.ROOT, "%.3f", winner.meanScore)).append(")\n\n");
        md.append("Recommended exposure: ").append(LiveExposureFormat.format(recommendedExposure))
                .append(" (mean of the per-photo best exposures, snapped to the GB photo ladder)\n\n");
        if (winner.idealOutOfBoundsPhotos > 0) {
            md.append("**Warning:** on ").append(winner.idealOutOfBoundsPhotos).append(" of ")
                    .append(sweeps.size())
                    .append(" photos the ideal exposure fell outside the physical register bounds [")
                    .append(ExposureSweep.MIN_PHYSICAL_EXPOSURE_US).append(" µs, ")
                    .append(ExposureSweep.MAX_PHYSICAL_EXPOSURE_US)
                    .append(" µs]: the calibrated exposure is not exactly realizable on the hardware for those photos; the recommended exposure is the closest realizable point.\n\n");
        }
        if (winner.bestExposureOutOfBoundsPhotos > 0) {
            md.append("**Warning:** on ").append(winner.bestExposureOutOfBoundsPhotos)
                    .append(" photos even the best in-sweep exposure is out of the register bounds and was clamped.\n\n");
        }
        md.append("### Ready-to-paste LiveCameraProfile\n\n");
        md.append("```text\n")
                .append(LabReports.profileLine("PresetLab " + scene, candidate, recommendedExposure))
                .append("\n```\n\n");
        md.append("Fields (LiveCameraProfile bounds): exposure ").append(recommendedExposure)
                .append(" µs, gain index ").append(PresetCandidate.CALIBRATION_GAIN_INDEX)
                .append(" (").append(GBxCartCommands.getGainLabel(PresetCandidate.CALIBRATION_GAIN_INDEX))
                .append("), voltage 192 mV, edgeExclusive true, edgeRatio 0, voltageReference 3, zeroPoint 1, invertOutput false, autoEnabled false, snap false, effect none, paletteId \"")
                .append(LabReports.DEFAULT_PALETTE_ID).append("\" (pick the palette in the app).\n\n");
        md.append("Per-photo best exposure of the winner:\n\n");
        md.append("| Photo | Best exposure | Entropy | Clipped tiles (high/low) | Ideal exposure in bounds |\n");
        md.append("|---|---|---|---|---|\n");
        for (PhotoSweep sweep : sweeps) {
            CandidateScorer.SweepResult result = sweep.byToneId.get(toneIdOf(candidate));
            md.append("| ").append(sweep.photoName)
                    .append(" | ").append(LiveExposureFormat.format(result.bestExposureUs))
                    .append(" | ").append(String.format(Locale.ROOT, "%.3f", result.bestEntropy))
                    .append(" | ").append(result.bestClippedHighTiles).append('/')
                    .append(result.bestClippedLowTiles)
                    .append(" | ").append(result.idealExposureWithinBounds ? "yes" : "no")
                    .append(" |\n");
        }
        if (!previewFiles.isEmpty()) {
            md.append("\nPreviews (first photo, best exposure of each combination):\n\n");
            for (String file : previewFiles) {
                md.append("- ").append(file).append("\n");
            }
        }
        md.append("\n## Notes\n\n");
        md.append("- Exposure correspondence: the sweep factor maps to the camera exposure register through ")
                .append("GbCameraFrameEncoder's digital brightness mapping (gain ")
                .append(PresetCandidate.CALIBRATION_GAIN_INDEX)
                .append(", sensor sensitivity ratio 8): factor 1.0 = ")
                .append(ExposureSweep.FACTOR_ONE_EXPOSURE_US).append(" µs.\n");
        md.append("- Edge operation Horizontal is broken on the tested hardware ")
                .append("(docs/data/known_issues.json, \"edge-modes-horizontal-and-none-return-white-frames\"); ")
                .append("the simulator scores all edge modes identically (GbCameraFrameEncoder does not model ")
                .append("edge filtering), so ties are ranked 2D, Vertical, None, then Horizontal.\n");
        md.append("- Score = 4-tone entropy (LiveAutoExposure semantics) - 0.5 x clipped-tile fraction ")
                .append("- 1.5 when the equivalent exposure leaves the register bounds [256, 1048560] µs.\n");
        LabReports.writeText(sceneDir.resolve("summary.md"), md.toString());
    }

    private static void appendGlobalSummary(StringBuilder global, String scene,
                                            List<RankedCandidate> ranking, int photoCount) {
        RankedCandidate winner = ranking.get(0);
        int recommendedExposure = GBxCartCommands.snapExposureToGbPhotoValue(
                Math.max(ExposureSweep.MIN_PHYSICAL_EXPOSURE_US,
                        Math.min(ExposureSweep.MAX_PHYSICAL_EXPOSURE_US,
                                (int) Math.round(winner.meanBestExposureUs))));
        global.append("## Scene \"").append(scene).append("\" (").append(photoCount).append(" photos)\n\n");
        global.append("Best candidate: ").append(winner.candidate.describe())
                .append(" — exposure ").append(LiveExposureFormat.format(recommendedExposure))
                .append(" (mean score ").append(String.format(Locale.ROOT, "%.3f", winner.meanScore))
                .append(")\n\n");
        global.append("```text\n")
                .append(LabReports.profileLine("PresetLab " + scene, winner.candidate, recommendedExposure))
                .append("\n```\n\n");
        if (winner.idealOutOfBoundsPhotos > 0) {
            global.append("Warning: ideal exposure out of the register bounds on ")
                    .append(winner.idealOutOfBoundsPhotos).append('/').append(photoCount)
                    .append(" photos.\n\n");
        }
    }
}
