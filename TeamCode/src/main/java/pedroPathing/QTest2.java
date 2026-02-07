package pedroPathing;

import static chains.StageBuilder.stage;
import static robotparts.RobotConfig.drive;
import static robotparts.RobotConfig.intake;
import static robotparts.RobotConfig.turret;

import com.bylazar.configurables.annotations.Configurable;
import com.pedropathing.follower.Follower;
import com.pedropathing.geometry.BezierLine;
import com.pedropathing.geometry.BezierPoint;
import com.pedropathing.geometry.Pose;
import com.pedropathing.math.MathFunctions;
import com.pedropathing.math.Vector;
import com.pedropathing.paths.PathChain;
import com.pedropathing.paths.PathPoint;
import com.pedropathing.paths.callbacks.PathCallback;
import com.pedropathing.util.Timer;
import com.qualcomm.robotcore.eventloop.opmode.Autonomous;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import auto.Auto;
import chains.Chain;
import chains.ChainMaker;

//@Autonomous(name = "QAutoTest2", group = "Autonomous")
@Configurable
public class QTest2 extends Auto {



    public Follower follower;
    public ArrayList<PathChain> paths = new ArrayList<>();


    public Pose lastPose = new Pose(0,0);
    public double lastHeading = 0;


    public int currentIndex = 0;


    public ArrayList<ChainMaker> chains = new ArrayList<>();

    public ArrayList<PathType> pathTypes = new ArrayList<>();


    public AtomicBoolean isChainRunning = new AtomicBoolean(false);


    public enum PathType {
            PATH,
            CHAIN,
            CONCURRENT_CHAIN
    }

    public static final ChainMaker EMPTY_CHAIN = () -> new Chain();


    public static AtomicReference<Double> shooterTarget = new AtomicReference<>(0.0);
    public static AtomicReference<Double> oldTarget = new AtomicReference<>(0.0);





    public void addLine(double x, double y, double h1, double h2){
        paths.add(follower.pathBuilder()
                .addPath(new BezierLine(lastPose, new Pose(x, y)))
                .setLinearHeadingInterpolation(Math.toRadians(h1), Math.toRadians(h2))
                .build());
        lastPose = new Pose(x,y);
        lastHeading = Math.toRadians(
                h2);

        chains.add(EMPTY_CHAIN);
        pathTypes.add(PathType.PATH);
    }


    public void addChain(ChainMaker chain){
        ChainMaker newChain = () -> new Chain(chain.get().getStages()).add(stage(() -> isChainRunning.set(false)));
        chains.add(newChain);
        paths.add(new PathChain());
        pathTypes.add(PathType.CHAIN);
    }

    public void addConcurrentChain(ChainMaker chain){
        chains.add(chain);
        paths.add(new PathChain());
        pathTypes.add(PathType.CONCURRENT_CHAIN);
    }


    public static final double SHOOT_1 = 2500;
    public static final double SHOOT_23 = 3000;

    ChainMaker SpinUpQ = () -> new Chain(
            stage(() -> shooterTarget.set(SHOOT_1))
    );
    ChainMaker ShootFirstQ = () -> new Chain(
            stage(() -> shooterTarget.set(SHOOT_23)),
            stage(intake, () -> intake.intakeAndFeed(1), 1)
    );

    ChainMaker ShootSecondQ = () -> new Chain(
            stage(intake, intake.setFeedTargetRelative(-240, 0.4), () -> !intake.feeder.isMotorAtTarget()),
            stage(intake, intake::unlock, 0.2),
            stage(intake, intake.resetFeedRunMode()),
            stage(() -> shooterTarget.set(SHOOT_23)),
            stage(intake, () -> intake.intakeAndFeed(1), 1)
    );

    ChainMaker IntakeFinAndSpinUpQ = () -> new Chain(
            stage(() -> shooterTarget.set(SHOOT_1)),
            stage(intake, () -> intake.intakeAndFeed(1), 1)
    );

//    ChainMaker IntakeQ = () -> new Chain(
//            stage(intake, intake::lock),
//            stage(intake, drive, () -> {
//                intake.intakeAndFeed(1);
//                drive.move(0.7, 0, 0);
//            }, () -> {
//                updateFollowerSus(follower);
//            }, 0.7)
//    );
//    ChainMaker IntakeFinQ = () -> new Chain(
//            stage(intake, () -> intake.intakeAndFeed(1), 1)
//    );

    ChainMaker IntakeAndSpinUpQ = () -> new Chain(
            stage(intake, intake::lock),
            stage(intake, () -> intake.intakeAndFeed(1), 2),
            stage(() -> shooterTarget.set(SHOOT_1))
    );


    ChainMaker IntakeQ = () -> new Chain(
            stage(intake, intake::lock),
            stage(intake, drive, () -> {
                intake.intakeAndFeed(1);
                drive.move(0.7, 0, 0);
            }, () -> {
                updateFollowerSus(follower);
            }, 0.7)
    );



    @Override
    public void initAuto() {
        follower = Constants.createFollower(hardwareMap);
        follower.setStartingPose(new Pose(-56.5, -46.5, Math.toRadians(225)));
        paths = new ArrayList<>();
        lastHeading = Math.toRadians(225);
        lastPose = new Pose(-56.5, -46.5, Math.toRadians(225));
        currentIndex = 0;
        pathTypes = new ArrayList<>();
        chains = new ArrayList<>();
        turret.shooter.setPIDF(25, 0, 0.00000, 13.5);
        intake.unlock();
        isChainRunning.set(false);


        addConcurrentChain(SpinUpQ);
        addLine(-24,-24,225,225);
        addChain(ShootFirstQ);
        addLine(-14, -24, 270,270);
        addChain(IntakeQ);
        addConcurrentChain(IntakeFinAndSpinUpQ);
        addLine(-7, -46, 180,180);
        addConcurrentChain(SpinUpQ);
        addLine(-7, -58, 180,180);
        addLine(-24,-24,225,225);
        addChain(ShootSecondQ);
        addLine(11,-24,225,270);
        addChain(IntakeQ);
        addConcurrentChain(IntakeFinAndSpinUpQ);
        addLine(-24,-24,270,225);
        addChain(ShootSecondQ);
        addLine(33,-14,270,270);
        addChain(IntakeQ);
        addConcurrentChain(IntakeFinAndSpinUpQ);
        addLine(-24,-24,270,225);
        addChain(ShootSecondQ);
        addLine(-36,0,270,225);
    }


    public void update(){
        double st = shooterTarget.get();
        if(st != oldTarget.get()){
            if(st != 0) {
                turret.shooter.setTargetVelocity(st);
            }else{
                turret.shooter.resetRunMode();
                turret.shoot(0.0);
            }
            oldTarget.set(st);
        }
    }


    public void updateFollowerSus(Follower follower){
        follower.getPoseHistory().update();
        follower.updatePose();
    }

    @Override
    public void runAuto() {
        while (opModeIsActive() && pathTypes.size() > currentIndex) {
            PathType currentPathType = pathTypes.get(currentIndex);
            if(currentPathType.equals(PathType.PATH)) {
                PathChain current = paths.get(currentIndex);
                follower.followPath(current);

                while (opModeIsActive() && follower.isBusy()) {
                    follower.update();
                    update();
                }
            } else if (currentPathType.equals(PathType.CHAIN)) {
                ChainMaker currentChain = chains.get(currentIndex);
                currentChain.run();
                isChainRunning.set(true);
                while (opModeIsActive() && isChainRunning.get()){
                    update();
                }

            } else if(currentPathType.equals(PathType.CONCURRENT_CHAIN)){
                ChainMaker currentChain = chains.get(currentIndex);
                currentChain.run();
                update();
            }
            currentIndex++;
        }

    }
}