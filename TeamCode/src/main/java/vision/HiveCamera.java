package vision;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.Size;

import com.qualcomm.robotcore.hardware.HardwareMap;

import org.firstinspires.ftc.robotcore.external.hardware.camera.WebcamName;
import org.firstinspires.ftc.robotcore.external.navigation.DistanceUnit;
import org.firstinspires.ftc.robotcore.internal.camera.calibration.CameraCalibration;
import org.firstinspires.ftc.vision.VisionPortal;
import org.firstinspires.ftc.vision.VisionProcessor;
import org.firstinspires.ftc.vision.apriltag.AprilTagDetection;
import org.firstinspires.ftc.vision.apriltag.AprilTagLibrary;
import org.firstinspires.ftc.vision.apriltag.AprilTagProcessor;
import org.firstinspires.ftc.vision.apriltag.AprilTagSingleDetection;
import org.opencv.calib3d.Calib3d;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Counts the pollen and nectar in the raised cell of each hive, looking up from below with the webcam.
 *
 * The hive is clear plastic and tilts 30 degrees, so the balls roll into one row along the back wall.
 * From below we see that row through a narrow gap between the AprilTag sticker and the back rim:
 *   1. The tags are always in the same place on the cell, so they tell us exactly where the gap is.
 *   2. We flatten the gap into a straight strip, using the white sticker to correct for the lighting.
 *   3. Along the strip, we measure how many inches are yellow, red or blue and divide by the ball's size.
 * Works up to about 4 feet away. Farther than that, the tags are too small for this camera.
 */
public class HiveCamera implements VisionProcessor {

    public enum Hive { RED, BLUE }

    /** What we know about one hive. Never changes, so it's safe to use from any thread. */
    public static class Reading {
        public final int pollen, redNectar, blueNectar;
        public final String cell; // Which cell is up, such as "red, audience side".
        public final int tags;    // How many of its 4 tags we saw. More is better.
        private final long time;

        private Reading(int[] balls, String cell, int tags, long time) {
            pollen = balls[Ball.Type.POLLEN.ordinal()];
            redNectar = balls[Ball.Type.RED_NECTAR.ordinal()];
            blueNectar = balls[Ball.Type.BLUE_NECTAR.ordinal()];
            this.cell = cell;
            this.tags = tags;
            this.time = time;
        }

        public int total() { return pollen + redNectar + blueNectar; }

        /** Seconds since we last saw this cell. The count is only as good as this is small. */
        public double age() { return (System.nanoTime() - time) / 1e9; }
    }

    private static final int WIDTH = 640, HEIGHT = 480; // The most our camera has.

    // Our Arducam B0633 sees 130 by 100 degrees, so its picture is bent like a fisheye's.
    // A thing this many radians from the middle of the view is FOCAL * radians pixels from the middle of the picture.
    public static double FOCAL = 278;

    // The cell's floor in inches, from the game manual (figure 9-15) and the SDK's tag library.
    // x goes right along the tags, y goes from the opening (0) to the back wall (12).
    private static final double[] TAG_X = {-6.5, -2.75, 2.75, 6.5};
    private static final double TAG_Y = 7.19, HALF_TAG = 3.25 / 2;
    private static final double STICKER_TOP = 5.1, STICKER_BOTTOM = 9.2, STICKER_SIDE = 8.3;
    private static final double GAP_TOP = 10.1, GAP_BOTTOM = 10.9; // A bit smaller than the real gap, 9.94 to 11.04.
    private static final double HALF_WIDTH = 10;
    private static final double POLLEN_SIZE = 2.8, NECTAR_SIZE = 3.6;
    private static final double BALL_HEIGHT = 1.3;  // About how high above the floor the balls are widest.
    private static final double ARM_HEIGHT = -1.5, HALF_ARM = 0.9; // The metal arm below the floor hides the middle.
    private static final double RIM_TOP = 10.8, RIM_BOTTOM = 12.3, RIM_HEIGHT = 7.8; // The sides of the back rim.

    // The flat picture that we look at. The first rows are the sticker, the rest are the gap.
    private static final int PER_INCH = 10, COLUMNS = (int) (2 * HALF_WIDTH * PER_INCH);
    private static final int STICKER_ROWS = 12, GAP_ROWS = 7, ROWS = STICKER_ROWS + GAP_ROWS;

    // Not tuned on a real hive yet.
    public static double MIN_YELLOW = 0.25, MIN_RED = 0.45, MIN_BLUE = 0.35; // How strong a color must be, 0 to 1.
    public static double MIN_PART = 0.4;    // How much of the gap's height must have the color.
    public static double MIN_RUN = 0.6;     // Inches. Anything narrower isn't a ball.
    public static double MAX_HOLE = 0.25;   // Inches. Smaller breaks are holes in the ball, or shadows.
    public static double BEHIND_ARM = 0.4;  // Inches. Our guess for how far a ball goes on behind the arm if we don't see it come out.
    public static double MAX_FIT_ERROR = 2; // Pixels. If the tags fit worse than this, we skip the picture.
    private static final int HISTORY = 7;   // We use the middle one of this many counts, so it doesn't flicker.

    private static final int MIN_TAGS = 3;       // Of the 4 on a cell. With fewer, we can't find the gap accurately.
    private static final int MAX_WRONG_BITS = 2; // In a tag. We also check that the tags fit together.
    private static final int NOTHING = -1, HIDDEN = -2;

    private final AprilTagProcessor tagFinder;
    private final Map<Hive, Track> tracks = new EnumMap<>(Hive.class);
    private final Map<Hive, Reading> readings = new EnumMap<>(Hive.class); // Only use while synchronized.
    private final Mat map = new Mat(ROWS, COLUMNS, CvType.CV_32FC2);
    private final Mat noMap = new Mat();
    private final Mat flat = new Mat();
    private final Paint paint = new Paint();
    private VisionPortal portal;
    private volatile PictureSaver saver;

    /** The last few counts of one hive. */
    private static class Track {
        int firstTag; // Changes when the hive tips.
        final List<int[]> counts = new ArrayList<>();
    }

    /** Something to draw on the camera stream. */
    private static class Drawing {
        final List<Point> gap = new ArrayList<>(), balls = new ArrayList<>();
        final List<Integer> ballColors = new ArrayList<>();
    }

    public HiveCamera() {
        for (Hive hive : Hive.values()) tracks.put(hive, new Track());

        // The SDK's own library only gives one position for each group of four tags, and it assumes a
        // normal lens. We add the tags one by one, so that we get the corners of each and can correct our lens.
        AprilTagLibrary.Builder library = new AprilTagLibrary.Builder();
        for (int id = HiveTags.FIRST; id <= HiveTags.LAST; id++) library.addTag(id, "Hive", 2 * HALF_TAG, DistanceUnit.INCH);
        tagFinder = new AprilTagProcessor.Builder()
                .setTagLibrary(library.build())
                .setLensIntrinsics(FOCAL, FOCAL, WIDTH / 2.0, HEIGHT / 2.0)
                .setDrawAxes(false)
                .build();
        tagFinder.setDecimation(1); // The default is faster, but misses most of these small tags.
    }

    public void start(HardwareMap hardwareMap, String webcamName) {
        portal = new VisionPortal.Builder()
                .setCamera(hardwareMap.get(WebcamName.class, webcamName))
                .setCameraResolution(new Size(WIDTH, HEIGHT))
                .setStreamFormat(VisionPortal.StreamFormat.MJPEG)
                .addProcessor(tagFinder) // Must be first, because we use the tags it finds in the same picture.
                .addProcessor(this)
                .build();
    }

    public VisionPortal.CameraState getState() { return portal.getCameraState(); }

    /** Pictures per second. */
    public double getSpeed() { return portal.getFps(); }

    /** The latest count, or null if we haven't seen this hive's raised cell well enough yet. */
    public synchronized Reading getReading(Hive hive) { return readings.get(hive); }

    /** Saves this many pictures a second until there are max, for tuning. */
    public void savePictures(double perSec, int max) { saver = new PictureSaver(perSec, max); }

    public String getPictureStatus() { return saver == null ? "not saving" : saver.getStatus(); }

    @Override
    public void init(int width, int height, CameraCalibration calibration) {}

    @Override
    public Object processFrame(Mat frame, long captureTimeNanos) {
        if (saver != null) saver.add(frame);

        // Sort the tags by cell.
        List<List<AprilTagSingleDetection>> cells = new ArrayList<>();
        for (int i = 0; i < HiveTags.CELLS; i++) cells.add(new ArrayList<>());
        for (AprilTagDetection detection : tagFinder.getDetections()) {
            if (!(detection instanceof AprilTagSingleDetection)) continue;
            AprilTagSingleDetection tag = (AprilTagSingleDetection) detection;
            if (HiveTags.isHiveTag(tag.id) && tag.hamming <= MAX_WRONG_BITS) cells.get(HiveTags.getCellNumber(tag.id)).add(tag);
        }

        Drawing drawing = new Drawing();
        int[][] counts = new int[2][];
        List<List<AprilTagSingleDetection>> best = new ArrayList<>(Arrays.asList(null, null));
        for (int i = 0; i < cells.size(); i++) {
            List<AprilTagSingleDetection> tags = cells.get(i);
            if (tags.size() < MIN_TAGS) continue;
            int[] count = countBalls(frame, tags, drawing);
            // Only the raised cell can hold balls. If there are none, go by which way up the tags are,
            // but that doesn't work from right under the hive.
            if (count == null || sum(count) == 0 && !isRaised(tags)) continue;
            int hive = HiveTags.isRed(tags.get(0).id) ? 0 : 1;
            if (counts[hive] == null || sum(count) > sum(counts[hive])) {
                counts[hive] = count;
                best.set(hive, tags);
            }
        }
        for (int hive = 0; hive < counts.length; hive++) if (counts[hive] != null) update(best.get(hive), counts[hive]);
        return drawing;
    }

    /** The tags on the raised cell are the right way up, and the ones on the lowered cell are upside down. */
    private static boolean isRaised(List<AprilTagSingleDetection> tags) {
        double up = 0;
        for (AprilTagSingleDetection tag : tags) {
            // The corners start at the tag's bottom left and go bottom right, top right, top left.
            up += tag.corners[0].y + tag.corners[1].y - tag.corners[2].y - tag.corners[3].y;
        }
        return up > 0;
    }

    private static int sum(int[] count) { return count[0] + count[1] + count[2]; }

    private void update(List<AprilTagSingleDetection> tags, int[] count) {
        int firstTag = HiveTags.FIRST + HiveTags.getCellNumber(tags.get(0).id) * HiveTags.PER_CELL;
        Hive hive = HiveTags.isRed(firstTag) ? Hive.RED : Hive.BLUE;
        Track track = tracks.get(hive);
        if (track.firstTag != firstTag) track.counts.clear(); // It tipped, so the balls fell out.
        track.firstTag = firstTag;
        track.counts.add(count);
        if (track.counts.size() > HISTORY) track.counts.remove(0);

        int[] middle = new int[count.length];
        for (int type = 0; type < middle.length; type++) {
            int[] sorted = new int[track.counts.size()];
            for (int i = 0; i < sorted.length; i++) sorted[i] = track.counts.get(i)[type];
            Arrays.sort(sorted);
            middle[type] = sorted[sorted.length / 2];
        }
        Reading reading = new Reading(middle, HiveTags.getCellName(firstTag), tags.size(), System.nanoTime());
        synchronized (this) { readings.put(hive, reading); }
    }

    /** How many of each Ball.Type are in this cell, or null if we can't tell from this picture. */
    private int[] countBalls(Mat frame, List<AprilTagSingleDetection> tags, Drawing drawing) {
        double[] floor = findFloor(tags);
        if (floor == null) return null;
        double[] camera = findCamera(floor);
        if (camera == null) return null;

        flatten(frame, floor);
        int[] colors = findColors(camera, HiveTags.isRed(tags.get(0).id) ? Ball.Type.RED_NECTAR : Ball.Type.BLUE_NECTAR);

        // Things above the floor look shifted and a bit smaller. This is where the balls really are.
        double grow = 1 + BALL_HEIGHT / -camera[2];
        double columnWidth = grow / PER_INCH;

        int[] count = new int[Ball.Type.values().length];
        int start = 0;
        while (start < COLUMNS) {
            int end = start;
            while (end < COLUMNS && colors[end] == colors[start]) end++;
            double length = (end - start) * columnWidth;
            if (colors[start] != NOTHING && length >= MIN_RUN) {
                Ball.Type type = Ball.Type.values()[colors[start]];
                int balls = (int) Math.max(1, Math.round(length / (type == Ball.Type.POLLEN ? POLLEN_SIZE : NECTAR_SIZE)));
                count[type.ordinal()] += balls;
                for (int i = 0; i < balls; i++) {
                    double column = start + (i + 0.5) * (end - start) / balls;
                    drawing.balls.add(toPixel(floor, getX(column), (GAP_TOP + GAP_BOTTOM) / 2));
                    drawing.ballColors.add(type.drawColor);
                }
            }
            start = end;
        }
        drawing.gap.add(toPixel(floor, -HALF_WIDTH, GAP_TOP));
        drawing.gap.add(toPixel(floor, HALF_WIDTH, GAP_TOP));
        drawing.gap.add(toPixel(floor, HALF_WIDTH, GAP_BOTTOM));
        drawing.gap.add(toPixel(floor, -HALF_WIDTH, GAP_BOTTOM));
        return count;
    }

    /**
     * Works out how to get from inches on the cell's floor to the camera's view, as a 3x3 matrix (a homography).
     * Null if the tags don't fit together.
     */
    private double[] findFloor(List<AprilTagSingleDetection> tags) {
        List<Point> inches = new ArrayList<>(), seen = new ArrayList<>(), pixels = new ArrayList<>();
        for (AprilTagSingleDetection tag : tags) {
            double x = TAG_X[HiveTags.getPlace(tag.id)];
            inches.add(new Point(x - HALF_TAG, TAG_Y + HALF_TAG));
            inches.add(new Point(x + HALF_TAG, TAG_Y + HALF_TAG));
            inches.add(new Point(x + HALF_TAG, TAG_Y - HALF_TAG));
            inches.add(new Point(x - HALF_TAG, TAG_Y - HALF_TAG));
            for (Point corner : tag.corners) {
                Point straight = straighten(corner);
                if (straight == null) return null;
                seen.add(straight);
                pixels.add(corner);
            }
        }
        MatOfPoint2f from = new MatOfPoint2f(inches.toArray(new Point[0]));
        MatOfPoint2f to = new MatOfPoint2f(seen.toArray(new Point[0]));
        Mat matrix = Calib3d.findHomography(from, to);
        double[] floor = new double[9];
        boolean found = !matrix.empty();
        if (found) matrix.get(0, 0, floor);
        from.release();
        to.release();
        matrix.release();
        if (!found) return null;

        double error = 0;
        for (int i = 0; i < pixels.size(); i++) {
            Point expected = toPixel(floor, inches.get(i).x, inches.get(i).y);
            error += Math.hypot(expected.x - pixels.get(i).x, expected.y - pixels.get(i).y) / pixels.size();
        }
        return error <= MAX_FIT_ERROR ? floor : null;
    }

    /** Removes the bend of the lens. The result is how far right and down a point is, 1 forward from the camera. */
    private static Point straighten(Point pixel) {
        double x = pixel.x - WIDTH / 2.0, y = pixel.y - HEIGHT / 2.0;
        double distance = Math.hypot(x, y), angle = distance / FOCAL;
        if (angle > Math.toRadians(75)) return null; // Too close to the edge to be accurate.
        double scale = distance < 0.01 ? 1 / FOCAL : Math.tan(angle) / distance;
        return new Point(x * scale, y * scale);
    }

    /** Where a point on the cell's floor is in the picture. Puts the bend of the lens back in. */
    private static Point toPixel(double[] floor, double x, double y) {
        double w = floor[6] * x + floor[7] * y + floor[8];
        double right = (floor[0] * x + floor[1] * y + floor[2]) / w, down = (floor[3] * x + floor[4] * y + floor[5]) / w;
        double distance = Math.hypot(right, down);
        double scale = distance < 1e-6 ? FOCAL : FOCAL * Math.atan(distance) / distance;
        return new Point(WIDTH / 2.0 + right * scale, HEIGHT / 2.0 + down * scale);
    }

    /** Where the camera is, in inches: x and y like on the floor, z is up into the cell, so below the floor is negative. */
    private static double[] findCamera(double[] floor) {
        // The matrix's columns are the floor's x direction, its y direction, and where its zero point is.
        double size = (length(floor[0], floor[3], floor[6]) + length(floor[1], floor[4], floor[7])) / 2;
        if (floor[8] < 0) size = -size;
        double[] m = new double[9];
        for (int i = 0; i < 9; i++) m[i] = floor[i] / size;
        double[] up = {m[3] * m[7] - m[6] * m[4], m[6] * m[1] - m[0] * m[7], m[0] * m[4] - m[3] * m[1]};
        double[] camera = {
                -(m[0] * m[2] + m[3] * m[5] + m[6] * m[8]),
                -(m[1] * m[2] + m[4] * m[5] + m[7] * m[8]),
                -(up[0] * m[2] + up[1] * m[5] + up[2] * m[8])};
        return camera[2] < -5 ? camera : null; // We can only look up through the floor from below it.
    }

    private static double length(double x, double y, double z) { return Math.sqrt(x * x + y * y + z * z); }

    /** Where a column of the flat picture is on the cell's floor. */
    private static double getX(double column) { return column / PER_INCH - HALF_WIDTH; }

    private static double getGapY(int row) { return GAP_TOP + (GAP_BOTTOM - GAP_TOP) * (row - STICKER_ROWS) / (GAP_ROWS - 1); }

    /** True if we'd see the side of the back rim when looking through this point of the floor, with no ball in the way. */
    private static boolean isRim(double[] camera, double x, double y) {
        double xSlope = (x - camera[0]) / -camera[2], ySlope = (y - camera[1]) / -camera[2]; // Inches per inch up.
        if (xSlope == 0) return false;
        double height = (Math.copySign(HALF_WIDTH, xSlope) - x) / xSlope; // Where we'd look out of the side of the cell.
        double sideY = y + height * ySlope;
        return height < RIM_HEIGHT && sideY > RIM_TOP && sideY < RIM_BOTTOM;
    }

    private void flatten(Mat frame, double[] floor) {
        float[] places = new float[2 * ROWS * COLUMNS];
        for (int row = 0, i = 0; row < ROWS; row++) {
            double y = row < STICKER_ROWS
                    ? STICKER_TOP + (STICKER_BOTTOM - STICKER_TOP) * row / (STICKER_ROWS - 1)
                    : getGapY(row);
            for (int column = 0; column < COLUMNS; column++) {
                Point pixel = toPixel(floor, getX(column + 0.5), y);
                places[i++] = (float) pixel.x;
                places[i++] = (float) pixel.y;
            }
        }
        map.put(0, 0, places);
        Imgproc.remap(frame, flat, map, noMap, Imgproc.INTER_LINEAR, Core.BORDER_CONSTANT);
    }

    /** The Ball.Type number in each column of the gap, or NOTHING. The hive's rim has the same color as its nectar. */
    private int[] findColors(double[] camera, Ball.Type rim) {
        int channels = flat.channels();
        byte[] pixels = new byte[ROWS * COLUMNS * channels];
        flat.get(0, 0, pixels);
        double[] white = findWhite(pixels, channels);

        int[] colors = new int[COLUMNS];
        for (int column = 0; column < COLUMNS; column++) {
            int[] votes = new int[Ball.Type.values().length];
            for (int row = STICKER_ROWS; row < ROWS; row++) {
                int i = (row * COLUMNS + column) * channels;
                int type = getColor((pixels[i] & 255) / white[0], (pixels[i + 1] & 255) / white[1], (pixels[i + 2] & 255) / white[2]);
                if (type == rim.ordinal() && isRim(camera, getX(column + 0.5), getGapY(row))) continue;
                if (type != NOTHING) votes[type]++;
            }
            colors[column] = NOTHING;
            int most = 0;
            for (int type = 0; type < votes.length; type++) {
                if (votes[type] > most && votes[type] >= MIN_PART * GAP_ROWS) {
                    colors[column] = type;
                    most = votes[type];
                }
            }
        }

        // The arm covers the middle. It's below the floor, so where it seems to be depends on where the camera is.
        for (int column = 0; column < COLUMNS; column++) {
            double toArm = (camera[2] - ARM_HEIGHT) / camera[2]; // How far along the way from the camera the arm is.
            double x = camera[0] + (getX(column + 0.5) - camera[0]) * toArm;
            if (Math.abs(x) <= HALF_ARM) colors[column] = HIDDEN;
        }
        fillGaps(colors);
        return colors;
    }

    /** What white looks like in this light: the brightest part of the sticker. */
    private static double[] findWhite(byte[] pixels, int channels) {
        int first = (int) ((HALF_WIDTH - STICKER_SIDE) * PER_INCH), last = COLUMNS - first;
        int[] brightness = new int[STICKER_ROWS * (last - first)];
        int n = 0;
        for (int row = 0; row < STICKER_ROWS; row++) {
            for (int column = first; column < last; column++) brightness[n++] = sum(pixels, (row * COLUMNS + column) * channels);
        }
        Arrays.sort(brightness);
        int limit = brightness[(int) (0.85 * n)];
        double[] white = {1, 1, 1}; // Not 0, so we never divide by it.
        int bright = 0;
        for (int row = 0; row < STICKER_ROWS; row++) {
            for (int column = first; column < last; column++) {
                int i = (row * COLUMNS + column) * channels;
                if (sum(pixels, i) < limit) continue;
                bright++;
                for (int c = 0; c < 3; c++) white[c] += pixels[i + c] & 255;
            }
        }
        for (int c = 0; c < 3; c++) white[c] /= bright;
        return white;
    }

    private static int sum(byte[] pixels, int i) { return (pixels[i] & 255) + (pixels[i + 1] & 255) + (pixels[i + 2] & 255); }

    /** Compares the colors with each other instead of using fixed limits, so a ball in the shade still counts. */
    private static int getColor(double red, double green, double blue) {
        double most = Math.max(red, Math.max(green, blue));
        if (most < 0.08) return NOTHING; // Too dark to tell.
        if (Math.min(red, green) - blue >= MIN_YELLOW * most && green >= 0.6 * red) return Ball.Type.POLLEN.ordinal();
        if (red - Math.max(green, blue) >= MIN_RED * most) return Ball.Type.RED_NECTAR.ordinal();
        if (blue - red >= MIN_BLUE * most && blue - green >= 0.6 * MIN_BLUE * most) return Ball.Type.BLUE_NECTAR.ordinal();
        return NOTHING;
    }

    /** Fills small holes with the color around them, and what the arm hides with the colors next to it. */
    private static void fillGaps(int[] colors) {
        int start = 0;
        while (start < COLUMNS) {
            int end = start + 1;
            while (end < COLUMNS && colors[end] == colors[start]) end++;
            int left = start > 0 ? colors[start - 1] : NOTHING, right = end < COLUMNS ? colors[end] : NOTHING;
            if (colors[start] == NOTHING && left == right && end - start <= MAX_HOLE * PER_INCH) {
                Arrays.fill(colors, start, end, left);
            } else if (colors[start] == HIDDEN) {
                int middle = (start + end) / 2, guess = (int) (BEHIND_ARM * PER_INCH);
                int leftEnd = right == NOTHING ? start + guess : middle, rightStart = left == NOTHING ? end - guess : middle;
                Arrays.fill(colors, start, end, NOTHING);
                if (left != NOTHING) Arrays.fill(colors, start, Math.min(leftEnd, end), left);
                if (right != NOTHING) Arrays.fill(colors, Math.max(rightStart, start), end, right);
            }
            start = end;
        }
    }

    /** Outlines the gap in green and puts a dot on every ball we counted. */
    @Override
    public void onDrawFrame(Canvas canvas, int onscreenWidth, int onscreenHeight,
                            float scaleBmpPxToCanvasPx, float scaleCanvasDensity, Object userContext) {
        Drawing drawing = (Drawing) userContext;
        paint.setStrokeWidth(2 * scaleCanvasDensity);
        paint.setColor(Color.GREEN);
        for (int i = 0; i < drawing.gap.size(); i++) {
            Point from = drawing.gap.get(i), to = drawing.gap.get(i % 4 == 3 ? i - 3 : i + 1);
            canvas.drawLine((float) from.x * scaleBmpPxToCanvasPx, (float) from.y * scaleBmpPxToCanvasPx,
                    (float) to.x * scaleBmpPxToCanvasPx, (float) to.y * scaleBmpPxToCanvasPx, paint);
        }
        for (int i = 0; i < drawing.balls.size(); i++) {
            Point ball = drawing.balls.get(i);
            paint.setColor(drawing.ballColors.get(i));
            canvas.drawCircle((float) ball.x * scaleBmpPxToCanvasPx, (float) ball.y * scaleBmpPxToCanvasPx, 5 * scaleCanvasDensity, paint);
        }
    }
}
