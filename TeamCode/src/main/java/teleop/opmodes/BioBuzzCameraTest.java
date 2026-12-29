package teleop.opmodes;

import com.qualcomm.robotcore.eventloop.opmode.OpMode;
import com.qualcomm.robotcore.eventloop.opmode.TeleOp;

import org.firstinspires.ftc.vision.VisionPortal.StreamFormat;

import vision.Ball;
import vision.BallCamera;

/**
 * For trying out camera positions. Shows how many pollen and nectar the camera sees, and saves
 * a picture every second for 20 seconds after Play. Doesn't use any motors, so it's safe to move balls by hand.
 */
@TeleOp(name = "BioBuzz Camera Test", group = "Qbit")
public class BioBuzzCameraTest extends OpMode {

    private static final double PICTURES_PER_SEC = 1;
    private static final int PICTURES = 20;

    private BallCamera camera;

    // The SDK makes a new OpMode for every Init, and closes the camera on Stop.
    @Override
    public void init() {
        camera = new BallCamera();
        camera.checkAll = true; // Same as BioBuzz Counter Test.
        camera.start(hardwareMap, "Webcam 1", StreamFormat.MJPEG);
    }

    @Override
    public void init_loop() {
        telemetry.addData("Pictures", "press Play to start saving");
        showBalls();
    }

    @Override
    public void start() { camera.savePictures(PICTURES_PER_SEC, PICTURES); }

    @Override
    public void loop() {
        telemetry.addData("Pictures", camera.getPictureStatus());
        showBalls();
    }

    private void showBalls() {
        telemetry.addData("Camera", camera.getState());
        telemetry.addData("Pollen", camera.count(Ball.Type.POLLEN));
        telemetry.addData("Red nectar", camera.count(Ball.Type.RED_NECTAR));
        telemetry.addData("Blue nectar", camera.count(Ball.Type.BLUE_NECTAR));
    }
}
