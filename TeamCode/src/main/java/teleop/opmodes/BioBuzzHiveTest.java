package teleop.opmodes;

import com.qualcomm.hardware.limelightvision.LLResultTypes;
import com.qualcomm.robotcore.eventloop.opmode.OpMode;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;

import java.util.List;

import vision.Ball;
import vision.HiveCamera;
import vision.TagCamera;

/**
 * Counts the balls the front webcam sees in a hive cell, and reads AprilTags with the back Limelight.
 * Doesn't use any motors.
 * Gamepad 1: line the green box up with the cell's opening. D-pad moves it, right bumper makes it
 * bigger, left bumper makes it smaller. Works before and after Play.
 */
@TeleOp(name = "BioBuzz Hive Test", group = "Qbit")
public class BioBuzzHiveTest extends OpMode {

    private static final double BOX_SPEED = 0.2; // Parts of the picture per second.

    private HiveCamera hive;
    private TagCamera tags;
    private double lastTime;

    @Override
    public void init() {
        hive = new HiveCamera();
        hive.start(hardwareMap, "Webcam 1");
        tags = new TagCamera();
        tags.start(hardwareMap, "limelight", 0);
        lastTime = time;
    }

    @Override
    public void init_loop() { update(); }

    @Override
    public void loop() { update(); }

    @Override
    public void stop() {
        if (tags != null) tags.stop(); // The SDK closes the webcam.
    }

    private void update() {
        moveBox();

        telemetry.addData("Webcam", hive.getState());
        telemetry.addData("Box", "x %.2f, y %.2f, width %.2f", hive.getBoxX(), hive.getBoxY(), hive.getBoxWidth());
        if (hive.isReady()) {
            telemetry.addData("Pollen seen", hive.getCount(Ball.Type.POLLEN));
            telemetry.addData("Red nectar seen", hive.getCount(Ball.Type.RED_NECTAR));
            telemetry.addData("Blue nectar seen", hive.getCount(Ball.Type.BLUE_NECTAR));
        } else {
            telemetry.addData("Hive", "counting...");
        }

        telemetry.addData("Limelight", tags.getStatus());
        List<LLResultTypes.FiducialResult> seen = tags.getTags();
        telemetry.addData("Tags seen", seen.size());
        for (LLResultTypes.FiducialResult tag : seen) {
            telemetry.addData("Tag " + tag.getFiducialId(), "%s, %.1f deg sideways, %.1f deg up",
                    TagCamera.getCell(tag.getFiducialId()), tag.getTargetXDegrees(), tag.getTargetYDegrees());
        }
    }

    private void moveBox() {
        double step = BOX_SPEED * Math.min(time - lastTime, 0.1);
        lastTime = time;
        double x = (gamepad1.dpad_right ? step : 0) - (gamepad1.dpad_left ? step : 0);
        double y = (gamepad1.dpad_down ? step : 0) - (gamepad1.dpad_up ? step : 0); // Down is positive in a picture.
        double width = (gamepad1.right_bumper ? step : 0) - (gamepad1.left_bumper ? step : 0);
        if (x != 0 || y != 0 || width != 0) hive.adjustBox(x, y, width);
    }
}
