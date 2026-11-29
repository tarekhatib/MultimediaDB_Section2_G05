package com.mdib.restoration;

import com.mdib.processing.OpenCvSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Point;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestorerTest {

    private final List<Mat> nativeMats = new ArrayList<>();

    @BeforeAll
    static void loadOpenCv() {
        OpenCvSupport.ensureLoaded();
    }

    @AfterEach
    void releaseNativeMats() {
        nativeMats.forEach(Mat::release);
        nativeMats.clear();
    }

    private <T extends Mat> T track(T mat) {
        nativeMats.add(mat);
        return mat;
    }

    /** Grey 64x64 BGR image with a white filled rectangle in the middle. */
    private Mat rectangleImage() {
        Mat m = track(new Mat(64, 64, CvType.CV_8UC3, new Scalar(60, 60, 60)));
        Imgproc.rectangle(m, new Point(16, 16), new Point(47, 47), new Scalar(230, 230, 230), -1);
        return m;
    }

    /** Copy of {@code clean} with seeded salt-and-pepper noise on 5% of pixels. */
    private Mat saltAndPepper(Mat clean) {
        Mat noisy = track(clean.clone());
        Random rnd = new Random(42);
        byte[] px = new byte[3];
        for (int i = 0; i < clean.rows() * clean.cols() / 20; i++) {
            byte v = (byte) (rnd.nextBoolean() ? 255 : 0);
            px[0] = px[1] = px[2] = v;
            noisy.put(rnd.nextInt(clean.rows()), rnd.nextInt(clean.cols()), px);
        }
        return noisy;
    }

    private static double meanAbsDiff(Mat a, Mat b) {
        Mat diff = new Mat();
        try {
            Core.absdiff(a, b, diff);
            Scalar s = Core.mean(diff);
            return (s.val[0] + s.val[1] + s.val[2]) / a.channels();
        } finally {
            diff.release();
        }
    }

    @Test
    void medianRemovesSaltAndPepperBetterThanGaussian() {
        Mat clean = rectangleImage();
        Mat noisy = saltAndPepper(clean);
        Mat median = track(Restorer.apply(noisy, List.of(FilterStep.median(3))));
        Mat gauss = track(Restorer.apply(noisy, List.of(FilterStep.gaussian(3, 0))));

        // Gaussian only smears impulses into neighbours; median removes them.
        assertTrue(meanAbsDiff(median, clean) < meanAbsDiff(noisy, clean) / 4);
        assertTrue(meanAbsDiff(median, clean) < meanAbsDiff(gauss, clean));
    }

    @Test
    void gaussianReducesGaussianNoise() {
        Mat flat = track(new Mat(64, 64, CvType.CV_8UC3, new Scalar(128, 128, 128)));
        Mat noise = track(new Mat(64, 64, CvType.CV_16SC3));
        Core.setRNGSeed(42);
        Core.randn(noise, 0, 12);
        Mat noisy = track(new Mat());
        flat.convertTo(noisy, CvType.CV_16SC3);
        Core.add(noisy, noise, noisy);
        noisy.convertTo(noisy, CvType.CV_8UC3);

        Mat smoothed = track(Restorer.apply(noisy, List.of(FilterStep.gaussian(5, 1.5))));
        assertTrue(meanAbsDiff(smoothed, flat) < meanAbsDiff(noisy, flat) / 2);
    }

    @Test
    void denoisersKeepSizeAndTypeAndDoNotModifyInput() {
        Mat noisy = saltAndPepper(rectangleImage());
        Mat original = track(noisy.clone());
        for (FilterStep step : List.of(FilterStep.gaussian(5, 1.5), FilterStep.median(5),
                FilterStep.bilateral(5, 50, 50), FilterStep.jpeg(75))) {
            Mat out = track(Restorer.apply(noisy, List.of(step)));
            assertEquals(noisy.size(), out.size(), step.operation());
            assertEquals(CvType.CV_8UC3, out.type(), step.operation());
        }
        assertEquals(0.0, meanAbsDiff(noisy, original), "input must not be modified");
    }

    @Test
    void edgesThenMorphologyRecoverTheRectangleOutline() {
        Mat mask = track(Restorer.apply(saltAndPepper(rectangleImage()), List.of(
                FilterStep.median(3),
                FilterStep.sobel(5),          // 5x5 gives an edge band wide enough to survive opening
                FilterStep.otsuThreshold(),
                FilterStep.close(5),
                FilterStep.open(3))));

        assertEquals(CvType.CV_8UC1, mask.type());
        // On the rectangle's border, the mask is set; far inside and far outside it is not.
        assertEquals(255.0, mask.get(16, 32)[0]);
        assertEquals(255.0, mask.get(32, 47)[0]);
        assertEquals(0.0, mask.get(32, 32)[0]);
        assertEquals(0.0, mask.get(2, 2)[0]);
    }

    @Test
    void laplacianGivesSingleChannelEdgeMap() {
        Mat edges = track(Restorer.apply(rectangleImage(), List.of(FilterStep.laplacian(3))));
        assertEquals(CvType.CV_8UC1, edges.type());
        assertTrue(edges.get(16, 32)[0] > 0);
        assertEquals(0.0, edges.get(32, 32)[0]);
    }

    @Test
    void emptyPipelineReturnsCopy() {
        Mat img = rectangleImage();
        Mat out = track(Restorer.apply(img, List.of()));
        assertEquals(0.0, meanAbsDiff(img, out));
    }

    @Test
    void stepLogHasStableJsonForTheDatabase() {
        assertEquals("{\"ksize\":5,\"sigma\":1.5}", FilterStep.gaussian(5, 1.5).parametersJson());
        assertEquals("{\"diameter\":9,\"sigmaColor\":75.0,\"sigmaSpace\":75.0}",
                FilterStep.bilateral(9, 75, 75).parametersJson());
        assertEquals("{}", FilterStep.otsuThreshold().parametersJson());
        assertEquals("MEDIAN", FilterStep.median(3).operation());
    }

    @Test
    void restoreReadsAndWritesFiles(@TempDir Path dir) throws Exception {
        Path in = dir.resolve("noisy.png");
        Path out = dir.resolve("sub folder").resolve("restored.png");
        OpenCvSupport.write(in, saltAndPepper(rectangleImage()));

        Restorer.restore(in, out, List.of(FilterStep.median(3)));

        assertTrue(Files.size(out) > 0);
        Mat restored = track(OpenCvSupport.readBgr(out));
        assertTrue(meanAbsDiff(restored, rectangleImage()) < 2.0);
    }

    @Test
    void qualityMetricsRankRestorationCorrectly() {
        Mat clean = rectangleImage();
        Mat noisy = saltAndPepper(clean);
        Mat restored = track(Restorer.apply(noisy, List.of(FilterStep.median(3))));

        assertEquals(1.0, ImageQuality.ssim(clean, track(clean.clone())), 1e-9);
        assertTrue(ImageQuality.ssim(clean, restored) > ImageQuality.ssim(clean, noisy));
        assertTrue(ImageQuality.ssim(clean, noisy) < 0.9);
        assertTrue(ImageQuality.psnr(clean, restored) > ImageQuality.psnr(clean, noisy));
        assertThrows(IllegalArgumentException.class,
                () -> ImageQuality.ssim(clean, track(new Mat(8, 8, CvType.CV_8UC3))));
    }

    @Test
    void rejectsBadParameters() {
        Mat img = rectangleImage();
        assertThrows(IllegalArgumentException.class, () -> Restorer.apply(img, List.of(FilterStep.median(4))));
        assertThrows(IllegalArgumentException.class, () -> Restorer.apply(img, List.of(FilterStep.gaussian(0, 1))));
        assertThrows(IllegalArgumentException.class, () -> Restorer.apply(img, List.of(FilterStep.gaussian(3, -1))));
        assertThrows(IllegalArgumentException.class, () -> Restorer.apply(img, List.of(FilterStep.jpeg(0))));
        assertThrows(IllegalArgumentException.class, () -> Restorer.apply(img, List.of(FilterStep.open(0))));
        assertThrows(IllegalArgumentException.class,
                () -> Restorer.apply(img, List.of(new FilterStep("SHARPEN", java.util.Map.of()))));
        assertThrows(IllegalArgumentException.class,
                () -> Restorer.apply(img, List.of(new FilterStep("MEDIAN", java.util.Map.of()))));
    }
}
