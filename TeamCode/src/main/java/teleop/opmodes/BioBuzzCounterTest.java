package teleop.opmodes;

import static robotparts.RobotConfig.drive;
import static robotparts.RobotConfig.intake;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;
import com.qualcomm.robotcore.util.RobotLog;

import org.firstinspires.ftc.vision.VisionPortal.StreamFormat;

import java.util.List;
import java.util.Locale;

import global.Common;
import teleop.Tele;
import teleop.teleutil.Button;
import vision.Ball;
import vision.BallCamera;
import vision.BallCounter;
import vision.BallTracker;

/**
 * Drive around with the intake on. The count is only a rough guess, so AUTO_STOP is off for now.
 * Gamepad 1: right stick moves, left stick turns, right bumper switches the intake and transfer together,
 * A sets the count to 0. Hold left bumper to push every ball back out and set the count to 0.
 * Gamepad 2: hold a bumper to run only the transfer by hand, right is forward and left is reverse.
 */
@TeleOp(name = "BioBuzz Counter Test", group = "Qbit")
public class BioBuzzCounterTest extends Tele {

    private static final boolean AUTO_STOP = false; // True stops the intake and transfer at MAX_BALLS.
    private static final int MAX_BALLS = 4;

    private BallCamera camera;
    private BallTracker tracker;
    private BallCounter oldCounter; // Only for the log, to compare.
    private double wouldStopTime; // Seconds after Play when the count reached MAX_BALLS with AUTO_STOP off, or 0.
    private long playTime;
    private boolean feedOn; // Intake and transfer together.
    private double manualTransfer;
    private boolean expel;  // Both in reverse.

    // Only for the BallTiming log.
    private long lastLoop;
    private boolean lastFeedOn, lastExpel;
    private int lastCount, lastUnsure, lastOldCount;

    @Override
    public void initTele() {
        feedOn = false;
        manualTransfer = 0;
        expel = false;
        tracker = new BallTracker();
        oldCounter = new BallCounter();
        wouldStopTime = 0;
        playTime = 0;
        camera = new BallCamera();
        camera.checkAll = true;
        // The pictures from this camera often pause for 0.1 to 0.2 seconds in YUY2, but not in MJPEG.
        camera.start(Common.QhardwareMap.get(), "Webcam 1", StreamFormat.MJPEG);

        gpA.onClick(Button.RIGHT_BUMPER, () -> {
            feedOn = !feedOn;
            camera.logRun("right bumper");
        });
        gpA.onPress(Button.LEFT_BUMPER, () -> expel = true);
        gpA.onClick(Button.A, () -> {
            resetCount();
            camera.logRun("reset");
        });
        gpB.onPress(Button.LEFT_BUMPER, () -> manualTransfer = -1);
        gpB.onPress(Button.RIGHT_BUMPER, () -> manualTransfer = 1);
    }

    @Override
    public void loopTele() {
        long now = System.nanoTime();
        if (lastLoop != 0 && now - lastLoop > 1e8) RobotLog.ii("BallTiming", "loop gap %.0f ms", (now - lastLoop) / 1e6);
        if (playTime == 0) playTime = now;
        if (lastLoop == 0) camera.recordRun(15, 900); // Temporary, to see why balls are missed. Pictures last one minute.
        lastLoop = now;

        drive.moveWithSticks(gpA.ry, gpA.rx, gpA.lx, false);

        if (expel) {
            feedOn = false;
            resetCount(); // Every loop, so balls on their way out aren't counted.
        } else {
            List<Ball> balls = camera.getBalls();
            oldCounter.update(balls, feedOn, getRuntime());
            boolean ballWentIn = tracker.update(balls, feedOn, getRuntime());
            if (ballWentIn && tracker.getCount() >= MAX_BALLS) {
                if (AUTO_STOP) feedOn = false;
                else if (wouldStopTime == 0) {
                    wouldStopTime = (now - playTime) / 1e9;
                    camera.logRun("would have stopped here");
                }
            }
        }
        if (feedOn != lastFeedOn) {
            RobotLog.ii("BallTiming", "intake and transfer %s", feedOn ? "ON" : "off");
            camera.logRun("intake and transfer " + (feedOn ? "ON" : "off"));
        }
        lastFeedOn = feedOn;
        if (expel != lastExpel) {
            RobotLog.ii("BallTiming", "expel %s", expel ? "ON" : "off");
            camera.logRun("expel " + (expel ? "ON" : "off"));
        }
        lastExpel = expel;
        logCounts();

        double feedPower = expel ? -1 : feedOn ? 1 : 0;
        intake.intake(feedPower);
        intake.transfer(manualTransfer != 0 && !expel ? manualTransfer : feedPower);

        display("Balls in (rough guess)", tracker.getCount());
        display("Not sure yet", tracker.getUnsure());
        display("Automatic stop", AUTO_STOP ? "on" : wouldStopTime == 0 ? "off"
                : String.format(Locale.US, "off, would have stopped %.1f s after Play", wouldStopTime));
        display("Reset count", "press A on gamepad 1");
        display("Expel balls", "hold left bumper on gamepad 1");
        display("Right bumper", (gamepad1Bumper() ? "gamepad 1 pressed" : "")
                + (gamepad2Bumper() ? " gamepad 2 pressed" : ""));
        display("Intake and transfer", expel ? "REVERSE" : feedOn ? "ON" : "off");
        manualTransfer = 0; // The bumper events set these again while held.
        expel = false;
        display("Camera", camera.getState());
        display("Sees", camera.count(Ball.Type.POLLEN) + " pollen, "
                + camera.count(Ball.Type.RED_NECTAR) + " red, "
                + camera.count(Ball.Type.BLUE_NECTAR) + " blue");
    }

    private void resetCount() {
        tracker.reset();
        oldCounter.reset();
        wouldStopTime = 0;
    }

    private void logCounts() {
        int count = tracker.getCount(), unsure = tracker.getUnsure(), oldCount = oldCounter.getCount();
        if (count != lastCount || unsure != lastUnsure || oldCount != lastOldCount) {
            camera.logRun("count " + count + ", not sure yet " + unsure + ", old count " + oldCount);
        }
        lastCount = count;
        lastUnsure = unsure;
        lastOldCount = oldCount;
    }

    @Override
    public void stopTele() { camera.stopRecording(); }

    // Shown on the Driver Station so we can tell if a controller isn't connected.
    private boolean gamepad1Bumper() { return Common.gamepad1.get().right_bumper; }
    private boolean gamepad2Bumper() { return Common.gamepad2.get().right_bumper; }
}
