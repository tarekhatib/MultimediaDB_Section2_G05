package com.mdib.restoration;

import com.mdib.processing.OpenCvSupport;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.List;

/** Full-reference image quality: how close a restored image is to the clean original. */
public final class ImageQuality {

    private ImageQuality() {
    }

    /** PSNR in dB (higher = closer); OpenCV returns a very large value for identical images. */
    public static double psnr(Mat a, Mat b) {
        requireSameShape(a, b);
        return Core.PSNR(a, b);
    }

    /**
     * Mean SSIM over all channels, Wang et al. (2004): 11x11 Gaussian window, sigma 1.5,
     * K1 = 0.01, K2 = 0.03, L = 255. Returns 1.0 for identical images.
     */
    public static double ssim(Mat a, Mat b) {
        requireSameShape(a, b);
        OpenCvSupport.ensureLoaded();
        final double c1 = Math.pow(0.01 * 255, 2);
        final double c2 = Math.pow(0.03 * 255, 2);
        List<Mat> tmp = new ArrayList<>();
        try {
            Mat x = track(tmp, new Mat());
            Mat y = track(tmp, new Mat());
            a.convertTo(x, CvType.CV_32F);
            b.convertTo(y, CvType.CV_32F);

            Mat muX = blur(tmp, x);
            Mat muY = blur(tmp, y);
            Mat muX2 = mul(tmp, muX, muX);
            Mat muY2 = mul(tmp, muY, muY);
            Mat muXY = mul(tmp, muX, muY);

            Mat sigX2 = sub(tmp, blur(tmp, mul(tmp, x, x)), muX2);
            Mat sigY2 = sub(tmp, blur(tmp, mul(tmp, y, y)), muY2);
            Mat sigXY = sub(tmp, blur(tmp, mul(tmp, x, y)), muXY);

            // ((2 muX muY + C1)(2 sigXY + C2)) / ((muX^2 + muY^2 + C1)(sigX^2 + sigY^2 + C2))
            Mat num = mul(tmp, affine(tmp, muXY, 2, c1), affine(tmp, sigXY, 2, c2));
            Mat den = mul(tmp, add(tmp, muX2, muY2, c1), add(tmp, sigX2, sigY2, c2));
            Mat map = track(tmp, new Mat());
            Core.divide(num, den, map);

            Scalar mean = Core.mean(map);
            double sum = 0;
            for (int c = 0; c < a.channels(); c++) {
                sum += mean.val[c];
            }
            return sum / a.channels();
        } finally {
            tmp.forEach(Mat::release);
        }
    }

    private static void requireSameShape(Mat a, Mat b) {
        if (!a.size().equals(b.size()) || a.type() != b.type()) {
            throw new IllegalArgumentException("Images differ in size or type: "
                    + a.size() + "/" + CvType.typeToString(a.type()) + " vs "
                    + b.size() + "/" + CvType.typeToString(b.type()));
        }
    }

    private static Mat track(List<Mat> tmp, Mat m) {
        tmp.add(m);
        return m;
    }

    private static Mat blur(List<Mat> tmp, Mat src) {
        Mat dst = track(tmp, new Mat());
        Imgproc.GaussianBlur(src, dst, new Size(11, 11), 1.5);
        return dst;
    }

    private static Mat mul(List<Mat> tmp, Mat p, Mat q) {
        Mat dst = track(tmp, new Mat());
        Core.multiply(p, q, dst);
        return dst;
    }

    private static Mat sub(List<Mat> tmp, Mat p, Mat q) {
        Mat dst = track(tmp, new Mat());
        Core.subtract(p, q, dst);
        return dst;
    }

    /** scale * m + offset */
    private static Mat affine(List<Mat> tmp, Mat m, double scale, double offset) {
        Mat dst = track(tmp, new Mat());
        m.convertTo(dst, -1, scale, offset);
        return dst;
    }

    /** p + q + offset */
    private static Mat add(List<Mat> tmp, Mat p, Mat q, double offset) {
        Mat dst = track(tmp, new Mat());
        Core.add(p, q, dst);
        dst.convertTo(dst, -1, 1, offset);
        return dst;
    }
}
