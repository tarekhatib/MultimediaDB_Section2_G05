package com.mdib.diagnosis;

import com.mdib.processing.OpenCvSupport;
import com.mdib.restoration.FilterStep;
import com.mdib.restoration.Restorer;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * High-frequency energy indicator used by diagnosis signal S3: mean |grey - median3(grey)|
 * on the image resized to the attack resolution (640x640, bilinear, as the worker does).
 * PGD perturbations are pixel-level, so they raise this residual relative to the clean
 * version of the same picture; the absolute value mostly reflects image texture, which is
 * why the diagnosis compares it with a near-duplicate rather than using a fixed cut-off.
 * The median filter is Shokor's {@link Restorer} step.
 */
public final class HighFrequencyEnergy {

    public static final int ANALYSIS_SIZE = 640;

    private HighFrequencyEnergy() {
    }

    public static double of(Path image) throws IOException {
        Mat bgr = OpenCvSupport.readBgr(image);
        try {
            return of(bgr);
        } finally {
            bgr.release();
        }
    }

    public static double of(Mat bgr) {
        Mat resized = resizeForAnalysis(bgr);
        Mat grey = new Mat();
        Mat median = null;
        Mat diff = new Mat();
        try {
            Imgproc.cvtColor(resized, grey, Imgproc.COLOR_BGR2GRAY);
            median = Restorer.apply(grey, List.of(FilterStep.median(3)));
            Core.absdiff(grey, median, diff);
            return Core.mean(diff).val[0];
        } finally {
            resized.release();
            grey.release();
            diff.release();
            if (median != null) {
                median.release();
            }
        }
    }

    /** Bilinear resize to 640x640, the worker's attack resolution; the caller releases the result. */
    public static Mat resizeForAnalysis(Mat bgr) {
        OpenCvSupport.ensureLoaded();
        Mat out = new Mat();
        if (bgr.cols() == ANALYSIS_SIZE && bgr.rows() == ANALYSIS_SIZE) {
            bgr.copyTo(out);
        } else {
            Imgproc.resize(bgr, out, new Size(ANALYSIS_SIZE, ANALYSIS_SIZE), 0, 0, Imgproc.INTER_LINEAR);
        }
        return out;
    }
}
