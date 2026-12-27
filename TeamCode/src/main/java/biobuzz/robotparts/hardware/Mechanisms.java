package biobuzz.robotparts.hardware;

import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.HardwareMap;
import biobuzz.robotparts.RobotPart;

import static com.qualcomm.robotcore.hardware.DcMotorSimple.Direction.FORWARD;
import static com.qualcomm.robotcore.hardware.DcMotorSimple.Direction.REVERSE;
import static com.qualcomm.robotcore.hardware.DcMotor.ZeroPowerBehavior.BRAKE;
import static com.qualcomm.robotcore.hardware.DcMotor.ZeroPowerBehavior.FLOAT;

public class Mechanisms extends RobotPart {
    public DcMotor intake, transfer, wedge, shooter;

    @Override
    public void init(HardwareMap map) {
        intake = motor(map, "intake", REVERSE, BRAKE);
        transfer = motor(map, "transfer", FORWARD, BRAKE);
        wedge = motor(map, "wedge", FORWARD, BRAKE);
        shooter = motor(map, "shooter", REVERSE, FLOAT);
    }

    public void stop() {
        intake.setPower(0);
        transfer.setPower(0);
        wedge.setPower(0);
        shooter.setPower(0);
    }
}
