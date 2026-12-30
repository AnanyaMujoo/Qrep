package teleop.opmodes;

import com.qualcomm.robotcore.eventloop.opmode.OpMode;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;

import vision.HiveCamera;
import vision.TagCamera;

/**
 * Counts the balls in the raised hive cells with the front webcam, and finds the cells with the back Limelight.
 * Doesn't use any motors. There's nothing to line up: just point the webcam at the hive from up to about 4 feet away.
 * Before Play, "Camera Stream" on the Driver Station shows where it looks (green) and the balls it counts (dots).
 * After Play, it saves a picture every second for 30 seconds, for tuning.
 */
@TeleOp(name = "BioBuzz Hive Test", group = "Qbit")
public class BioBuzzHiveTest extends OpMode {

    private static final double OLD = 1; // Seconds.

    private HiveCamera hive;
    private TagCamera tags;
    private String pipeline = "checking...";
    private double lastCheck = -10;

    @Override
    public void init() {
        tags = new TagCamera();
        tags.start(hardwareMap, "limelight", 0);
        hive = new HiveCamera();
        hive.start(hardwareMap, "Webcam 1");
    }

    @Override
    public void init_loop() {
        if (time - lastCheck > 2) { // Not every time, because it's slow.
            pipeline = tags.checkPipeline();
            lastCheck = time;
        }
        show();
    }

    @Override
    public void start() { hive.savePictures(1, 30); }

    @Override
    public void loop() { show(); }

    @Override
    public void stop() {
        if (tags != null) tags.stop(); // The SDK closes the webcam.
    }

    private void show() {
        telemetry.addData("Webcam", "%s, %.0f pictures a second", hive.getState(), hive.getSpeed());
        showHive("Red hive", hive.getReading(HiveCamera.Hive.RED));
        showHive("Blue hive", hive.getReading(HiveCamera.Hive.BLUE));
        telemetry.addData("Pictures", hive.getPictureStatus());

        telemetry.addData("Limelight", "%s, pipeline %s", tags.getStatus(), pipeline);
        telemetry.addData("Tags seen", tags.getTags().size());
        for (TagCamera.Cell cell : tags.getCells()) {
            telemetry.addData("Cell " + cell.name, "%s, tags %s, %.1f deg sideways, %.1f deg up, %s",
                    cell.raised == null ? "up or down?" : cell.raised ? "UP" : "down", cell.ids, cell.sideways, cell.up,
                    cell.distance == 0 ? "no distance" : Math.round(cell.distance) + " in away");
        }
    }

    private void showHive(String name, HiveCamera.Reading reading) {
        if (reading == null) {
            telemetry.addData(name, "not seen, get closer or aim higher");
            return;
        }
        telemetry.addData(name, "%d pollen, %d red, %d blue (%s, %d of 4 tags%s)",
                reading.pollen, reading.redNectar, reading.blueNectar, reading.cell, reading.tags,
                reading.age() > OLD ? ", OLD, " + Math.round(reading.age()) + " s ago" : "");
    }
}
