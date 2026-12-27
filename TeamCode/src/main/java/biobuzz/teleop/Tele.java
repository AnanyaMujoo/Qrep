package biobuzz.teleop;

import com.qualcomm.robotcore.eventloop.opmode.OpMode;
import biobuzz.robotparts.hardware.Drive;
import biobuzz.robotparts.hardware.Mechanisms;

/** Qbit TeleOp lifecycle, with only the BioBuzz hardware enabled. */
public abstract class Tele extends OpMode {
    protected final Drive drive = new Drive();
    protected final Mechanisms mechanisms = new Mechanisms();

    public void initTele() {}
    public void startTele() {}
    public abstract void loopTele();
    public void stopTele() {}

    @Override
    public final void init() {
        drive.init(hardwareMap);
        mechanisms.init(hardwareMap);
        telemetry.addLine("BioBuzz ready. Center sticks and release triggers.");
        telemetry.addLine("Full power. Wedge has no travel limit.");
        initTele();
    }

    @Override
    public final void start() {
        startTele();
    }

    @Override
    public final void loop() {
        loopTele();
        telemetry.addData("Front left", "%.2f", drive.frontLeft.getPower());
        telemetry.addData("Front right", "%.2f", drive.frontRight.getPower());
        telemetry.addData("Back left", "%.2f", drive.backLeft.getPower());
        telemetry.addData("Back right", "%.2f", drive.backRight.getPower());
        telemetry.addData("Intake", "%.2f", mechanisms.intake.getPower());
        telemetry.addData("Transfer", "%.2f", mechanisms.transfer.getPower());
        telemetry.addData("Wedge", "%.2f", mechanisms.wedge.getPower());
        telemetry.addData("Shooter", "%.2f", mechanisms.shooter.getPower());
    }

    @Override
    public final void stop() {
        stopTele();
        if (drive.backRight != null) drive.move(0, 0, 0);
        if (mechanisms.shooter != null) mechanisms.stop();
    }
}
