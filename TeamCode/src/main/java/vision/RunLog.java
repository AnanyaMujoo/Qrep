package vision;

import android.os.Process;

import com.qualcomm.robotcore.util.RobotLog;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Writes one run to run.txt in its picture folder, so it can't get lost when the robot log fills up.
 * Every line starts with the seconds since the run started. A thread writes, so nobody has to wait for it.
 */
public class RunLog {

    private final long start = System.nanoTime();
    private final LinkedBlockingQueue<String> lines = new LinkedBlockingQueue<>();
    private volatile boolean closed;

    public RunLog(File folder) {
        add(start, "started " + new Date());
        new Thread(() -> write(new File(folder, "run.txt")), "RunLog").start();
    }

    public void add(String text) { add(System.nanoTime(), text); }

    public void add(long nanos, String text) {
        if (!closed) lines.add(String.format(Locale.US, "%.3f %s", (nanos - start) / 1e9, text));
    }

    /** Writes what's left and ends the thread. */
    public void close() { closed = true; }

    private void write(File file) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(file))) {
            while (true) {
                boolean last = closed;
                String line = lines.poll(200, TimeUnit.MILLISECONDS);
                while (line != null) {
                    writer.write(line);
                    writer.newLine();
                    line = lines.poll();
                }
                writer.flush(); // So a crash loses very little.
                if (last) return;
            }
        } catch (IOException | InterruptedException e) {
            closed = true;
            RobotLog.ee("BallTiming", e, "couldn't write " + file);
        }
    }
}
