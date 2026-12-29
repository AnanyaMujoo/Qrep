package vision;

import android.graphics.Bitmap;
import android.os.Environment;
import android.os.Process;

import com.qualcomm.robotcore.util.RobotLog;

import org.opencv.android.Utils;
import org.opencv.core.Mat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Saves a few pictures a second to look at after a run, without holding up the camera. */
public class PictureSaver {

    private static final long MIN_FREE = 200_000_000; // Bytes. With less space than this, nothing is saved.

    private static final double SLOWEST = 5; // Pictures a second. slowDown() stops here.

    private volatile double perSec;
    private final int max;
    private final File folder;
    private final Mat copy = new Mat();
    private volatile boolean saving, stopped;
    private volatile String problem; // Why it stopped early.
    private volatile int saved;
    private volatile RunLog log;
    private volatile int dropped; // It was time for a picture, but the last one was still being saved.
    private long next;
    private int number;

    /** Each run gets a new folder, such as /sdcard/FIRST/ballpictures/20261227-223000. */
    public PictureSaver(double perSec, int max) {
        this.perSec = perSec;
        this.max = max;
        File storage = Environment.getExternalStorageDirectory();
        folder = new File(storage, "FIRST/ballpictures/" + format("yyyyMMdd-HHmmss", new Date()));
        if (storage.getUsableSpace() < MIN_FREE) fail("not enough free space");
        else if (!folder.mkdirs()) fail("can't make the folder " + folder);
        else RobotLog.ii("BallTiming", "saving pictures in %s", folder);
    }

    /** Call with every picture. Skips it if it's too soon or the last one is still being saved. */
    public void add(Mat picture) {
        long now = System.nanoTime();
        if (stopped || now < next) return;
        long period = (long) (1e9 / perSec);
        next = now - next > period ? now + period : next + period;
        if (saving) {
            dropped++;
            return;
        }
        saving = true;
        picture.copyTo(copy); // The camera reuses its picture, so the other thread needs its own.
        String name = String.format(Locale.US, "%03d-%s.jpg", ++number, format("HHmmss.SSS", new Date()));
        if (log != null) log.add(now, "file " + name);
        new Thread(() -> save(name), "PictureSaver").start();
    }

    private void save(String name) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        long start = System.nanoTime();
        try {
            Bitmap bitmap = Bitmap.createBitmap(copy.cols(), copy.rows(), Bitmap.Config.ARGB_8888);
            Utils.matToBitmap(copy, bitmap);
            try (OutputStream file = new FileOutputStream(new File(folder, name))) {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, file);
            }
            bitmap.recycle();
            if (log != null) log.add("saved " + name + " in " + (System.nanoTime() - start) / 1000000 + " ms");
            saved++;
            if (saved >= max) stop("reached " + max + " pictures");
        } catch (IOException | RuntimeException e) {
            fail("couldn't save " + name + ": " + e);
        }
        saving = false;
    }

    /** Also writes the time of every picture in this log. Null if there's no folder to write in. */
    public RunLog startLog() {
        if (!stopped) log = new RunLog(folder);
        return log;
    }

    /** For when the camera falls behind. */
    public void slowDown() {
        if (stopped || perSec <= SLOWEST) return;
        perSec = Math.max(SLOWEST, perSec * 0.8);
        if (log != null) log.add(String.format(Locale.US, "slowed down to %.1f pictures a second", perSec));
    }

    public String getSummary() { return "pictures saved " + saved + ", dropped " + dropped; }

    /** For the Driver Station. */
    public String getStatus() {
        if (problem != null) return "STOPPED, " + problem;
        return (stopped ? "Done, saved " : "saving, ") + saved + " of " + max;
    }

    private void fail(String reason) {
        problem = reason;
        stop(reason);
    }

    private void stop(String reason) {
        stopped = true;
        RobotLog.ii("BallTiming", "stopped saving pictures, %s, %s", reason, getSummary());
        if (log != null) log.add("stopped saving pictures, " + reason + ", " + getSummary());
    }

    private static String format(String pattern, Date date) {
        return new SimpleDateFormat(pattern, Locale.US).format(date);
    }
}
