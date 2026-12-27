package biobuzz.robotparts;

import com.qualcomm.robotcore.hardware.DcMotor;
import com.qualcomm.robotcore.hardware.HardwareMap;

/** Shared setup for the eight open-loop DC motors. */
public abstract class RobotPart {
    public abstract void init(HardwareMap hardwareMap);

    protected DcMotor motor(HardwareMap map, String name, DcMotor.Direction direction,
                            DcMotor.ZeroPowerBehavior behavior) {
        DcMotor motor = map.get(DcMotor.class, name);
        motor.setPower(0);
        motor.setMode(DcMotor.RunMode.RUN_WITHOUT_ENCODER);
        motor.setDirection(direction);
        motor.setZeroPowerBehavior(behavior);
        return motor;
    }
}
