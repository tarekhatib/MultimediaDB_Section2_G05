package com.mdib.restoration;

import com.mdib.processing.OpenCvSupport;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfByte;
import org.opencv.core.MatOfInt;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Runs an ordered list of {@link FilterStep}s on an image (Part 2: defensive filtering
 * and contour reconstruction).
 *
 * <p>Denoising steps keep the image as 8-bit BGR; SOBEL / LAPLACIAN produce an 8-bit
 * greyscale edge map, after which OTSU_THRESHOLD / OPEN / CLOSE build the object mask.
 * Intermediate native images are released as the pipeline runs.
 */
public final class Restorer {

    private Restorer() {
    }

    /**
     * Reads {@code input}, applies {@code steps} in order and writes the result to
     * {@code output} (format from its extension; use .png to avoid adding JPEG artefacts).
     */
    public static void restore(Path input, Path output, List<FilterStep> steps) throws IOException {
        Mat source = OpenCvSupport.readBgr(input);
        try {
            Mat result = apply(source, steps);
            try {
                OpenCvSupport.write(output, result);
            } finally {
                result.release();
            }
        } finally {
            source.release();
        }
    }

    /**
     * Applies {@code steps} in order. The input is not modified; the caller owns and must
     * release the returned {@link Mat}. An empty list returns a copy of the input.
     */
    public static Mat apply(Mat image, List<FilterStep> steps) {
        OpenCvSupport.ensureLoaded();
        if (image.empty() || image.depth() != CvType.CV_8U) {
            throw new IllegalArgumentException("Expected a non-empty 8-bit image");
        }
        Mat current = image.clone();
        for (FilterStep step : steps) {
            Mat next;
            try {
                next = applyOne(current, step);
            } catch (RuntimeException e) {
                current.release();
                throw e;
            }
            current.release();
            current = next;
        }
        return current;
    }

    private static Mat applyOne(Mat src, FilterStep step) {
        Mat dst = new Mat();
        try {
            switch (step.operation()) {
                case "GAUSSIAN" -> {
                    int k = oddKernel(step, 1);
                    double sigma = step.doubleParam("sigma");
                    if (sigma < 0) {
                        throw new IllegalArgumentException("GAUSSIAN sigma must be >= 0");
                    }
                    Imgproc.GaussianBlur(src, dst, new Size(k, k), sigma);
                }
                case "MEDIAN" -> Imgproc.medianBlur(src, dst, oddKernel(step, 3));
                case "BILATERAL" -> {
                    int d = step.intParam("diameter");
                    if (d < 1) {
                        throw new IllegalArgumentException("BILATERAL diameter must be >= 1");
                    }
                    Imgproc.bilateralFilter(src, dst, d,
                            step.doubleParam("sigmaColor"), step.doubleParam("sigmaSpace"));
                }
                case "JPEG" -> jpegRoundTrip(src, dst, step.intParam("quality"));
                case "SOBEL" -> sobelMagnitude(src, dst, oddKernel(step, 1));
                case "LAPLACIAN" -> {
                    Mat grey = grey(src);
                    Mat lap = new Mat();
                    try {
                        Imgproc.Laplacian(grey, lap, CvType.CV_16S, oddKernel(step, 1));
                        Core.convertScaleAbs(lap, dst);
                    } finally {
                        grey.release();
                        lap.release();
                    }
                }
                case "OTSU_THRESHOLD" -> {
                    Mat grey = grey(src);
                    try {
                        Imgproc.threshold(grey, dst, 0, 255, Imgproc.THRESH_BINARY | Imgproc.THRESH_OTSU);
                    } finally {
                        grey.release();
                    }
                }
                case "OPEN" -> morphology(src, dst, Imgproc.MORPH_OPEN, step);
                case "CLOSE" -> morphology(src, dst, Imgproc.MORPH_CLOSE, step);
                default -> throw new IllegalArgumentException("Unknown filter operation: " + step.operation());
            }
            return dst;
        } catch (RuntimeException e) {
            dst.release();
            throw e;
        }
    }

    private static int oddKernel(FilterStep step, int min) {
        int k = step.intParam("ksize");
        if (k < min || k % 2 == 0) {
            throw new IllegalArgumentException(
                    step.operation() + " ksize must be odd and >= " + min + ", got " + k);
        }
        return k;
    }

    private static Mat grey(Mat src) {
        Mat grey = new Mat();
        if (src.channels() == 3) {
            Imgproc.cvtColor(src, grey, Imgproc.COLOR_BGR2GRAY);
        } else {
            src.copyTo(grey);
        }
        return grey;
    }

    private static void sobelMagnitude(Mat src, Mat dst, int k) {
        Mat grey = grey(src);
        Mat gx = new Mat();
        Mat gy = new Mat();
        try {
            Imgproc.Sobel(grey, gx, CvType.CV_16S, 1, 0, k);
            Imgproc.Sobel(grey, gy, CvType.CV_16S, 0, 1, k);
            Core.convertScaleAbs(gx, gx);
            Core.convertScaleAbs(gy, gy);
            Core.addWeighted(gx, 0.5, gy, 0.5, 0, dst);
        } finally {
            grey.release();
            gx.release();
            gy.release();
        }
    }

    private static void morphology(Mat src, Mat dst, int op, FilterStep step) {
        int k = step.intParam("ksize");
        if (k < 1) {
            throw new IllegalArgumentException(step.operation() + " ksize must be >= 1");
        }
        Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new Size(k, k));
        try {
            Imgproc.morphologyEx(src, dst, op, kernel);
        } finally {
            kernel.release();
        }
    }

    private static void jpegRoundTrip(Mat src, Mat dst, int quality) {
        if (quality < 1 || quality > 100) {
            throw new IllegalArgumentException("JPEG quality must be 1..100, got " + quality);
        }
        MatOfByte encoded = new MatOfByte();
        MatOfInt params = new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, quality);
        try {
            Imgcodecs.imencode(".jpg", src, encoded, params);
            int flags = src.channels() == 1 ? Imgcodecs.IMREAD_GRAYSCALE : Imgcodecs.IMREAD_COLOR;
            Mat decoded = Imgcodecs.imdecode(encoded, flags);
            decoded.copyTo(dst);
            decoded.release();
        } finally {
            encoded.release();
            params.release();
        }
    }
}
