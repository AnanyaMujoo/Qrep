package vision;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.Size;

import com.qualcomm.robotcore.hardware.HardwareMap;

import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.robotcore.internal.camera.calibration.CameraCalibration;
import org.firstinspires.ftc.vision.VisionPortal;
import org.firstinspires.ftc.vision.VisionProcessor;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Estimates how many pollen and nectar the webcam can see in one hive cell. Hidden balls aren't counted.
 *
 * Only looks inside a box, which must be lined up with the cell's opening. The opening is 20 inches wide,
 * so the box also tells us how big a ball should look. Balls in a pile hide each other's edges, so instead
 * of looking for circles we divide the colored area by the area of one ball.
 */
public class HiveCamera implements VisionProcessor {

    private static final int WIDTH = 640, HEIGHT = 480; // Balls in the hive are too small in 320x240.

    // From the game manual, in inches.
    private static final double OPENING_WIDTH = 20, OPENING_HEIGHT = 14;
    private static final double POLLEN_SIZE = 2.8, NECTAR_SIZE = 3.6;

    // Guesses. Tune them with pictures of a real hive.
    public static double MIN_BALL = 0.4;        // A spot smaller than this much of a ball is ignored.
    public static double CHECKS_PER_SEC = 10;
    private static final int HISTORY = 9;       // We show the middle one of this many checks, so it doesn't flicker.

    // The box, as parts of the picture from 0 to 1.
    private volatile double boxX = 0.5, boxY = 0.4, boxWidth = 0.4;

    private final Mat gray = new Mat(), hsv = new Mat(), grayish = new Mat(), balanced = new Mat();
    private final Mat ycrcb = new Mat(), mask = new Mat(), hierarchy = new Mat();
    private final Paint paint = new Paint();

    private final int[][] history = new int[Ball.Type.values().length][HISTORY]; // Only use while synchronized.
    private int checks;
    private long lastCheck;
    private VisionPortal portal;

    public void start(HardwareMap hardwareMap, String webcamName) {
        portal = new VisionPortal.Builder()
                .setCamera(hardwareMap.get(WebcamName.class, webcamName))
                .setCameraResolution(new Size(WIDTH, HEIGHT))
                .setStreamFormat(VisionPortal.StreamFormat.MJPEG)
                .addProcessor(this)
                .build();
    }

    public VisionPortal.CameraState getState() { return portal.getCameraState(); }

    /** False until there are enough pictures since the start or since the box moved. */
    public synchronized boolean isReady() { return checks >= HISTORY; }

    /** About how many of these are visible in the box. */
    public synchronized int getCount(Ball.Type type) {
        int[] sorted = history[type.ordinal()].clone();
        Arrays.sort(sorted);
        return sorted[HISTORY / 2];
    }

    /** Moves the box and changes its width, all as parts of the picture. */
    public synchronized void adjustBox(double x, double y, double width) {
        boxWidth = limit(boxWidth + width, 0.1, 1);
        boxX = limit(boxX + x, 0, 1);
        boxY = limit(boxY + y, 0, 1);
        checks = 0;
    }

    public double getBoxX() { return boxX; }
    public double getBoxY() { return boxY; }
    public double getBoxWidth() { return boxWidth; }

    /** The box in pixels, cut off at the edges of the picture. */
    private Rect getBox() {
        double width = boxWidth * WIDTH, height = width * OPENING_HEIGHT / OPENING_WIDTH;
        int left = (int) limit(boxX * WIDTH - width / 2, 0, WIDTH - 1);
        int top = (int) limit(boxY * HEIGHT - height / 2, 0, HEIGHT - 1);
        int right = (int) limit(boxX * WIDTH + width / 2, left + 1, WIDTH);
        int bottom = (int) limit(boxY * HEIGHT + height / 2, top + 1, HEIGHT);
        return new Rect(left, top, right - left, bottom - top);
    }

    @Override
    public void init(int width, int height, CameraCalibration calibration) {}

    @Override
    public Object processFrame(Mat frame, long captureTimeNanos) {
        long now = System.nanoTime();
        if (now - lastCheck < 1e9 / CHECKS_PER_SEC) return null;
        lastCheck = now;

        Rect box;
        double pixelsPerInch;
        synchronized (this) { // So the box can't change halfway.
            box = getBox();
            pixelsPerInch = boxWidth * WIDTH / OPENING_WIDTH;
        }

        correctLighting(frame);
        Mat inside = balanced.submat(box);
        Imgproc.cvtColor(inside, ycrcb, Imgproc.COLOR_RGB2YCrCb);
        inside.release();
        Imgproc.GaussianBlur(ycrcb, ycrcb, new org.opencv.core.Size(5, 5), 0);

        int[] found = new int[history.length];
        for (Ball.Type type : Ball.Type.values()) found[type.ordinal()] = countBalls(type, pixelsPerInch);

        synchronized (this) {
            if (!box.equals(getBox())) return null; // It moved, so this count is for the old box.
            for (int i = 0; i < found.length; i++) history[i][checks % HISTORY] = found[i];
            checks++;
            if (checks == 2 * HISTORY) checks = HISTORY; // Same place in the history, but never overflows.
        }
        return null;
    }

    private int countBalls(Ball.Type type, double pixelsPerInch) {
        double radius = (type == Ball.Type.POLLEN ? POLLEN_SIZE : NECTAR_SIZE) / 2 * pixelsPerInch;
        double ballArea = Math.PI * radius * radius;
        Core.inRange(ycrcb, type.min, type.max, mask);

        // Fill small gaps, then remove anything much thinner than a ball, such as edges of the hive.
        clean(Imgproc.MORPH_CLOSE, 0.3 * radius);
        clean(Imgproc.MORPH_OPEN, radius);

        List<MatOfPoint> outlines = new ArrayList<>();
        Imgproc.findContours(mask, outlines, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);
        int count = 0;
        for (MatOfPoint outline : outlines) {
            double balls = Imgproc.contourArea(outline) / ballArea;
            if (balls >= MIN_BALL) count += (int) Math.max(1, Math.round(balls));
            outline.release();
        }
        return count;
    }

    private void clean(int operation, double size) {
        int pixels = Math.max(3, (int) Math.round(size));
        Mat circle = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new org.opencv.core.Size(pixels, pixels));
        Imgproc.morphologyEx(mask, mask, operation, circle);
        circle.release();
    }

    /** Same idea and numbers as in BallCamera, because the color limits in Ball were tuned with it. */
    private void correctLighting(Mat frame) {
        Imgproc.cvtColor(frame, gray, Imgproc.COLOR_RGB2GRAY);
        Core.inRange(gray, new Scalar(20), new Scalar(250), mask);
        Imgproc.cvtColor(frame, hsv, Imgproc.COLOR_RGB2HSV);
        Core.inRange(hsv, new Scalar(0, 0, 0), new Scalar(180, BallCamera.MAX_GRAY_SATURATION, 255), grayish);
        Core.bitwise_and(mask, grayish, mask);
        // This picture has more pixels than BallCamera's.
        double minPixels = (double) BallCamera.MIN_GRAY_PIXELS * WIDTH * HEIGHT / (BallCamera.WIDTH * BallCamera.HEIGHT);
        if (Core.countNonZero(mask) < minPixels) {
            frame.copyTo(balanced);
            return;
        }
        double[] average = Core.mean(frame, mask).val;
        double brightness = Math.max(1, (average[0] + average[1] + average[2]) / 3);
        double gain = limit(130 / brightness, 0.4, 4);
        double[] fix = new double[3];
        for (int i = 0; i < 3; i++) {
            fix[i] = gain * limit(brightness / Math.max(1, average[i]), 1 / BallCamera.MAX_TINT_FIX, BallCamera.MAX_TINT_FIX);
        }
        Core.multiply(frame, new Scalar(fix[0], fix[1], fix[2], 1), balanced);
    }

    private static double limit(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Draws the box on the camera stream. */
    @Override
    public void onDrawFrame(Canvas canvas, int onscreenWidth, int onscreenHeight,
                            float scaleBmpPxToCanvasPx, float scaleCanvasDensity, Object userContext) {
        Rect box;
        synchronized (this) { box = getBox(); }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4 * scaleCanvasDensity);
        paint.setColor(Color.GREEN);
        canvas.drawRect(box.x * scaleBmpPxToCanvasPx, box.y * scaleBmpPxToCanvasPx,
                (box.x + box.width) * scaleBmpPxToCanvasPx, (box.y + box.height) * scaleBmpPxToCanvasPx, paint);
    }
}
