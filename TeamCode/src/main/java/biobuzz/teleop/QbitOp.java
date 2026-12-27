package biobuzz.teleop;

import com.qualcomm.robotcore.eventloop.opmode.TeleOp;

@TeleOp(name = "BioBuzz TeleOp", group = "Qbit")
public class QbitOp extends Tele {
    @Override
    public void loopTele() {
        // Driver 1: right stick moves, left stick turns.
        drive.move(-gamepad1.right_stick_y, gamepad1.right_stick_x, gamepad1.left_stick_x);

        // Right trigger/bumper feed, left trigger/bumper reverse.
        mechanisms.intake.setPower(gamepad1.right_trigger - gamepad1.left_trigger);
        if (gamepad1.right_bumper) {
            mechanisms.transfer.setPower(1);
        } else if (gamepad1.left_bumper) {
            mechanisms.transfer.setPower(-1);
        } else {
            mechanisms.transfer.setPower(0);
        }

        // Driver 2: release the wedge before it reaches a hard stop.
        mechanisms.wedge.setPower(-gamepad2.left_stick_y);
        mechanisms.shooter.setPower(-gamepad2.right_stick_y);
    }
}
