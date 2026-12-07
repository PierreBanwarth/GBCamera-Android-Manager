import unittest

import numpy as np

from panorama_lab import (
    Frame,
    compose_pixel_preserving,
    largest_valid_rectangle,
    match_translation,
    matching_seam,
    projection_coordinates,
    solve_position_graph,
)


PALETTE = (0xFFFFFFFF, 0xFFAAAAAA, 0xFF555555, 0xFF000000)


def make_frame(sequence: int, pixels: np.ndarray, palette: tuple[int, ...] = PALETTE) -> Frame:
    return Frame(sequence, str(sequence), "", 0.0, 0.0, 0.0, 1, 2,
                 "test", palette, b"", pixels)


class PanoramaLabPixelIntegrityTests(unittest.TestCase):
    def test_native_integer_render_keeps_source_pixel_provenance(self) -> None:
        red = np.full((2, 3, 4), (255, 0, 0, 255), dtype=np.uint8)
        blue = np.full((2, 3, 4), (0, 0, 255, 255), dtype=np.uint8)
        frames = [make_frame(0, red), make_frame(1, blue)]

        result = compose_pixel_preserving(
            frames, np.array([0, 1]), np.array([0, 0]), projection="integer",
            palette_mode="native")

        self.assertEqual(result.pixels.shape, (2, 4, 4))
        self.assertTrue(result.valid_mask.all())
        self.assertTrue(result.metrics["pixel_provenance_complete"])
        for y, x in np.ndindex(result.valid_mask.shape):
            frame_index, source_index = divmod(int(result.provenance[y, x]), 6)
            source_y, source_x = divmod(source_index, 3)
            np.testing.assert_array_equal(
                result.pixels[y, x], frames[frame_index].pixels[source_y, source_x])

    def test_native_seam_selects_source_pixels_without_mixing(self) -> None:
        red = np.full((6, 8, 4), (255, 0, 0, 255), dtype=np.uint8)
        blue = np.full((6, 8, 4), (0, 0, 255, 255), dtype=np.uint8)
        result = compose_pixel_preserving(
            [make_frame(0, red), make_frame(1, blue)],
            np.array([0, 3]), np.array([0, 0]), projection="integer",
            palette_mode="native", overlap_selection="seam",
            seam_cost="hybrid", seam_smoothness=4)

        self.assertEqual(result.metrics["seams_applied"], 1)
        self.assertTrue(result.metrics["pixel_provenance_complete"])
        self.assertEqual(set(map(tuple, result.pixels[result.valid_mask])),
                         {(255, 0, 0, 255), (0, 0, 255, 255)})

    def test_unified_palette_is_explicit_and_does_not_mutate_sources(self) -> None:
        source = np.full((2, 3, 4), (0, 255, 0, 255), dtype=np.uint8)
        frame = make_frame(0, source)
        original = source.copy()
        palette = (0xFFFF0000, 0xFF0000FF, 0xFF000000, 0xFFFFFFFF)

        result = compose_pixel_preserving(
            [frame], np.array([0]), np.array([0]), projection="integer",
            palette_mode="unified", unified_palette=palette, color_distance="rgb")

        np.testing.assert_array_equal(frame.pixels, original)
        self.assertTrue(set(map(tuple, result.pixels[result.valid_mask]))
                        <= set(map(tuple, __import__("panorama_lab").argb_to_rgba(palette))))

    def test_largest_rectangle_crop_has_no_uncovered_pixels(self) -> None:
        red = np.full((2, 3, 4), (255, 0, 0, 255), dtype=np.uint8)
        blue = np.full((2, 3, 4), (0, 0, 255, 255), dtype=np.uint8)
        result = compose_pixel_preserving(
            [make_frame(0, red), make_frame(1, blue)],
            np.array([0, 5]), np.array([0, 0]), projection="integer", crop="largest")

        self.assertEqual(result.pixels.shape, (2, 3, 4))
        self.assertTrue(result.valid_mask.all())
        self.assertEqual(result.bounds["largest_fully_covered_rectangle"], [0, 0, 3, 2])

    def test_largest_rectangle_finds_maximal_area(self) -> None:
        mask = np.array([[1, 1, 0, 1], [1, 1, 0, 1], [0, 1, 1, 1]], dtype=bool)
        self.assertEqual(largest_valid_rectangle(mask), (0, 0, 2, 2))

    def test_cylindrical_projection_transforms_vertical_coordinates(self) -> None:
        _, target_y = projection_coordinates(128, 112, 45, "cylindrical")
        self.assertGreater(target_y[0, 0], target_y[0, 64])
        self.assertLess(target_y[-1, 0], target_y[-1, 64])


class PanoramaLabAlignmentTests(unittest.TestCase):
    def test_texture_match_reports_peak_ambiguity_and_subpixel_estimates(self) -> None:
        random = np.random.default_rng(42)
        reference = random.integers(0, 256, (40, 48)).astype(np.float32)
        sample = np.roll(reference, shift=(-2, -3), axis=(0, 1))
        result = match_translation(reference, sample, 3, 2, 5, 4)

        self.assertEqual((result["dx"], result["dy"]), (3, 2))
        self.assertGreater(result["score"], 0.9)
        self.assertIn("confidence_margin", result)
        self.assertIn("subpixel_dx", result)

    def test_global_position_solver_uses_all_pair_constraints(self) -> None:
        edges = [
            {"i": 0, "j": 1, "dx": 10, "dy": 5, "weight": 1.0},
            {"i": 1, "j": 2, "dx": 10, "dy": 5, "weight": 1.0},
            {"i": 0, "j": 2, "dx": 20, "dy": 10, "weight": 1.0},
        ]
        x, y, details = solve_position_graph(
            3, np.array([0.0, 10.0, 20.0]), np.array([0.0, 5.0, 10.0]), edges)

        np.testing.assert_allclose(x, [0, 10, 20], atol=0.1)
        np.testing.assert_allclose(y, [0, 5, 10], atol=0.1)
        self.assertEqual(len(details), 3)

    def test_matching_seam_reports_low_confidence_for_large_mismatch(self) -> None:
        existing = np.zeros((8, 8, 4), dtype=np.uint8)
        existing[..., 3] = 255
        incoming = np.full((8, 8, 4), 255, dtype=np.uint8)
        overlap = np.ones((8, 8), dtype=bool)

        seam, details = matching_seam(existing, incoming, overlap, "rgb", return_details=True)

        self.assertIsNotNone(seam)
        self.assertEqual(details["confidence"], 0.0)
        self.assertEqual(details["cost_mode"], "rgb")


if __name__ == "__main__":
    unittest.main()