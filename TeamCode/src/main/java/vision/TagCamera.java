package vision;

import com.qualcomm.hardware.limelightvision.LLResult;
import com.qualcomm.hardware.limelightvision.LLResultTypes;
import com.qualcomm.hardware.limelightvision.LLStatus;
import com.qualcomm.hardware.limelightvision.Limelight3A;
import com.qualcomm.robotcore.hardware.HardwareMap;

import org.firstinspires.ftc.robotcore.external.navigation.DistanceUnit;
import org.firstinspires.ftc.robotcore.external.navigation.Pose3D;
import org.firstinspires.ftc.robotcore.external.navigation.Position;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Finds the hive cells with the Limelight, using the four AprilTags on the bottom of each one.
 * The Limelight finds the tags itself, so on its own web page the pipeline must be set to AprilTags
 * (family 36h11, size 82.55 mm). Turn on Full 3D there too, or there's no distance.
 */
public class TagCamera {

    /** One hive cell in view. */
    public static class Cell {
        public final String name;     // Such as "red, audience side".
        public final boolean red;
        public final List<Integer> ids;
        public final double sideways; // Degrees from the middle of the view to the middle of the cell. Right is positive.
        public final double up;       // Degrees. Up is positive.
        public final double distance; // Inches from the camera to the tags, or 0 if we don't know.
        public final Boolean raised;  // True if this is the cell that's up, null if we can't tell from one tag.

        private Cell(List<LLResultTypes.FiducialResult> tags) {
            int first = tags.get(0).getFiducialId();
            name = HiveTags.getCellName(first);
            red = HiveTags.isRed(first);
            ids = new ArrayList<>();
            double place = 0, x = 0, y = 0, inches = 0;
            int distances = 0;
            for (LLResultTypes.FiducialResult tag : tags) {
                ids.add(tag.getFiducialId());
                place += PLACES[HiveTags.getPlace(tag.getFiducialId())] / tags.size();
                x += tag.getTargetXDegrees() / tags.size();
                y += tag.getTargetYDegrees() / tags.size();
                double distance = getDistance(tag);
                if (distance > 0) {
                    inches += distance;
                    distances++;
                }
            }
            distance = distances == 0 ? 0 : inches / distances;

            // Draw a straight line through the tags we see. It gives the middle of the cell even if some
            // tags are hidden, and if it runs backwards, the tags are upside down, so the cell is lowered.
            double spread = 0, xSlope = 0, ySlope = 0;
            for (LLResultTypes.FiducialResult tag : tags) {
                double offset = PLACES[HiveTags.getPlace(tag.getFiducialId())] - place;
                spread += offset * offset;
                xSlope += offset * (tag.getTargetXDegrees() - x);
                ySlope += offset * (tag.getTargetYDegrees() - y);
            }
            sideways = spread == 0 ? x : x - place * xSlope / spread;
            up = spread == 0 ? y : y - place * ySlope / spread;
            raised = spread == 0 ? null : xSlope > 0;
        }
    }

    private static final double[] PLACES = {-6.5, -2.75, 2.75, 6.5}; // Inches from the middle of the cell to each tag.

    public static long MAX_AGE = 250; // Milliseconds. Older results are ignored.

    private Limelight3A limelight; // Null if it isn't in the configuration.
    private int pipeline;

    public void start(HardwareMap hardwareMap, String name, int pipeline) {
        this.pipeline = pipeline;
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
        return limelight.isConnected() ? "connected" : "NOT CONNECTED, check the cable";
    }

    /** What the Limelight's pipeline is set to. Asks the Limelight and waits, so don't call it while driving. */
    public String checkPipeline() {
        if (limelight == null || !limelight.isConnected()) return "unknown";
        LLStatus status = limelight.getStatus();
        if (status.getPipelineIndex() != pipeline) return "WRONG, it's on " + status.getPipelineIndex() + " instead of " + pipeline;
        return status.getPipelineIndex() + ", type " + status.getPipelineType();
    }

    /** Every tag in view right now, also ones that aren't on a hive. Empty if there are none. */
    public List<LLResultTypes.FiducialResult> getTags() {
        LLResult result = limelight == null ? null : limelight.getLatestResult();
        if (result == null || !result.isValid() || result.getStaleness() > MAX_AGE) return Collections.emptyList();
        return result.getFiducialResults();
    }

    /** The hive cells in view right now. */
    public List<Cell> getCells() {
        List<LLResultTypes.FiducialResult> tags = getTags();
        List<Cell> cells = new ArrayList<>();
        for (int number = 0; number < HiveTags.CELLS; number++) {
            List<LLResultTypes.FiducialResult> onCell = new ArrayList<>();
            for (LLResultTypes.FiducialResult tag : tags) {
                int id = tag.getFiducialId();
                if (HiveTags.isHiveTag(id) && HiveTags.getCellNumber(id) == number) onCell.add(tag);
            }
            if (!onCell.isEmpty()) cells.add(new Cell(onCell));
        }
        return cells;
    }

    /** The raised cell of our hive, which is the one to shoot at, or null if it isn't in view. */
    public Cell getTarget(boolean red) {
        for (Cell cell : getCells()) if (cell.red == red && cell.raised != null && cell.raised) return cell;
        return null;
    }

    private static double getDistance(LLResultTypes.FiducialResult tag) {
        Pose3D pose = tag.getTargetPoseCameraSpace();
        if (pose == null) return 0;
        Position position = pose.getPosition().toUnit(DistanceUnit.INCH);
        return Math.sqrt(position.x * position.x + position.y * position.y + position.z * position.z);
    }
}
