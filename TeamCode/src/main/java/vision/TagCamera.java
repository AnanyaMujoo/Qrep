package vision;

import com.qualcomm.hardware.limelightvision.LLResult;
import com.qualcomm.hardware.limelightvision.LLResultTypes;
import com.qualcomm.hardware.limelightvision.Limelight3A;
import com.qualcomm.robotcore.hardware.HardwareMap;

import java.util.Collections;
import java.util.List;

/**
 * Reads AprilTags with the Limelight. The Limelight finds the tags itself, so its pipeline must be
 * set up as AprilTags (family 36h11, size 82.55 mm) on its own web page first.
 */
public class TagCamera {

    public static long MAX_AGE = 250; // Milliseconds. Older results are ignored.

    private Limelight3A limelight; // Null if it isn't in the configuration.

    public void start(HardwareMap hardwareMap, String name, int pipeline) {
        limelight = hardwareMap.tryGet(Limelight3A.class, name);
        if (limelight == null) return;
        limelight.pipelineSwitch(pipeline);
        limelight.start();
    }

    /** Call when the OpMode ends. */
    public void stop() {
        if (limelight != null) limelight.stop();
    }

    public String getStatus() {
        if (limelight == null) return "not in the configuration";
        return limelight.isConnected() ? "connected" : "NOT CONNECTED";
    }

    /** The tags in view right now. Empty if there are none. */
    public List<LLResultTypes.FiducialResult> getTags() {
        LLResult result = limelight == null ? null : limelight.getLatestResult();
        if (result == null || !result.isValid() || result.getStaleness() > MAX_AGE) return Collections.emptyList();
        return result.getFiducialResults();
    }

    /** Which hive cell a tag is on. Each cell has four tags on its bottom. */
    public static String getCell(int id) {
        if (id >= 30 && id <= 33) return "red, far side";
        if (id >= 34 && id <= 37) return "red, audience side";
        if (id >= 38 && id <= 41) return "blue, audience side";
        if (id >= 42 && id <= 45) return "blue, far side";
        return "not a hive tag";
    }
}
