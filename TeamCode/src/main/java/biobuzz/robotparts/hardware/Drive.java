package biobuzz.robotparts.hardware;

import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.HardwareMap;
import biobuzz.robotparts.RobotPart;

import static com.qualcomm.robotcore.hardware.DcMotorSimple.Direction.FORWARD;
import static com.qualcomm.robotcore.hardware.DcMotorSimple.Direction.REVERSE;
import static com.qualcomm.robotcore.hardware.DcMotor.ZeroPowerBehavior.BRAKE;

public class Drive extends RobotPart {
    public DcMotor frontLeft, frontRight, backLeft, backRight;

    @Override
    public void init(HardwareMap map) {
        frontLeft = motor(map, "front_left", FORWARD, BRAKE);
        frontRight = motor(map, "front_right", REVERSE, BRAKE);
        backLeft = motor(map, "back_left", FORWARD, BRAKE);
        backRight = motor(map, "back_right", REVERSE, BRAKE);
    }

    // Qbit mecanum mix. Scale all four together for combined stick inputs.
    public void move(double forwardPower, double strafePower, double turnPower) {
        double total = Math.abs(forwardPower) + Math.abs(strafePower) + Math.abs(turnPower);
        double scale = Math.max(1, total);
        frontRight.setPower((forwardPower - strafePower - turnPower) / scale);
        backRight.setPower((forwardPower + strafePower - turnPower) / scale);
        frontLeft.setPower((forwardPower + strafePower + turnPower) / scale);
        backLeft.setPower((forwardPower - strafePower + turnPower) / scale);
    }
}
