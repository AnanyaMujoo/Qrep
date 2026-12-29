package vision;

import com.qualcomm.robotcore.util.RobotLog;

import java.util.ArrayList;
import java.util.List;

/**
 * Counts balls that go into the intake, at the bottom of the picture. A ball can't appear from nowhere:
 * one that suddenly shows up near the robot must be a ball we lost, even if we already counted it.
 * So a ball that disappears is "not sure yet" at first, and a count is taken back if the ball returns.
 */
public class BallTracker {

    // Distances are in pixels. The picture is 320 wide and 240 high, and y = 240 is the bottom.
    public static double WAIT_SEC = 0.7;     // A ball must stay gone this long before it counts.
    public static double MEMORY_SEC = 2.5;   // A counted ball can still come back this long after we last saw it.

    // A ball counts if we last saw it below INTAKE_Y, and not too close to the left or right edge.
    public static double INTAKE_Y = 155, INTAKE_SIDE = 70;

    // New balls come from far away (above FAR_Y) or from the left or right edge.
    public static double FAR_Y = 130, EDGE = 40;

    // How far a ball can be from where we last saw it. The longer it was gone, the farther.
    public static double NEAR = 30, SPEED = 260;     // SPEED is in pixels per second.
    public static double MAX_MOVE = 110, MAX_RETURN = 100;
    public static double UP_SPEED = 180;             // Balls mostly come down the picture, so moving up is slower.

    // A flap in front of a ball can split it into two spots. Real balls this low are at least 35 apart.
    public static double SAME_BALL = 25;

    public static double NECTAR_MAX_Y = 190; // Blue robot parts lower than this look like nectar.

    private static class Track {
        Ball ball;
        double lastSeen;
        boolean intakeOn; // When we last saw it.
        boolean matched, counted;
    }

    private final List<Track> tracks = new ArrayList<>();
    private List<Ball> lastBalls;
    private int count, unsure;

    public int getCount() { return count; }

    /** Balls that just disappeared at the intake. They count soon, unless they come back. */
    public int getUnsure() { return unsure; }

    public void reset() {
        count = unsure = 0;
        tracks.clear();
    }

    /** Call every loop with the time in seconds. Returns true when at least one more ball counts. */
    public boolean update(List<Ball> balls, boolean intakeOn, double now) {
        if (balls == null || balls == lastBalls) return false; // No new picture yet.
        lastBalls = balls;

        List<Ball> left = new ArrayList<>();
        for (Ball ball : balls) {
            if (ball.type == Ball.Type.POLLEN || ball.y < NECTAR_MAX_Y) left.add(ball);
        }
        joinSplitBalls(left);
        for (Track track : tracks) track.matched = false;

        match(left, false, intakeOn, now); // Balls we're following.
        match(left, true, intakeOn, now);  // Balls from nowhere must be ones we lost.
        for (Ball ball : left) {
            Track track = new Track();
            tracks.add(track);
            see(track, ball, intakeOn, now);
        }

        return countGone(now);
    }

    /** When two spots are really one ball, keeps only the bigger one. */
    private static void joinSplitBalls(List<Ball> balls) {
        for (int i = balls.size() - 1; i > 0; i--) {
            for (int j = 0; j < i; j++) {
                Ball a = balls.get(i), b = balls.get(j);
                if (a.type != b.type || !atIntake(a) || !atIntake(b) || distance(a, b) >= SAME_BALL) continue;
                balls.set(j, a.radius > b.radius ? a : b);
                balls.remove(i);
                break;
            }
        }
    }

    /** Matches the closest pair first, then the next closest. Takes matched balls out of the list. */
    private void match(List<Ball> balls, boolean returning, boolean intakeOn, double now) {
        while (true) {
            Track bestTrack = null;
            Ball bestBall = null;
            double best = Double.MAX_VALUE;
            for (Track track : tracks) {
                if (track.matched || (track.counted && !returning)) continue;
                double gone = now - track.lastSeen;
                if (gone > MEMORY_SEC) continue;
                for (Ball ball : balls) {
                    if (ball.type != track.ball.type || !canBe(track, ball, gone, returning)) continue;
                    double score = distance(track.ball, ball) + 40 * gone; // Prefers balls we just saw.
                    if (score < best) {
                        best = score;
                        bestTrack = track;
                        bestBall = ball;
                    }
                }
            }
            if (bestTrack == null) return;
            if (bestTrack.counted) {
                bestTrack.counted = false;
                count--;
                log("came back", bestBall);
            }
            see(bestTrack, bestBall, intakeOn, now);
            balls.remove(bestBall);
        }
    }

    private static boolean canBe(Track track, Ball ball, double gone, boolean returning) {
        double distance = distance(track.ball, ball);
        if (returning) return !isNew(ball) && distance < Math.min(MAX_RETURN, NEAR + 1.5 * SPEED * gone);
        return distance < Math.min(MAX_MOVE, NEAR + SPEED * gone)
                && track.ball.y - ball.y < NEAR + UP_SPEED * gone;
    }

    private static boolean isNew(Ball ball) {
        return ball.y < FAR_Y || ball.x < EDGE || ball.x > BallCamera.WIDTH - EDGE;
    }

    private static void see(Track track, Ball ball, boolean intakeOn, double now) {
        track.ball = ball;
        track.lastSeen = now;
        track.intakeOn = intakeOn;
        track.matched = true;
    }

    private boolean countGone(double now) {
        boolean added = false;
        unsure = 0;
        for (Track track : new ArrayList<>(tracks)) {
            double gone = now - track.lastSeen;
            if (track.matched) continue;
            if (track.counted) {
                if (gone > MEMORY_SEC) tracks.remove(track);
            } else if (gone < WAIT_SEC) {
                if (canCount(track)) unsure++;
            } else if (canCount(track)) {
                track.counted = added = true;
                count++;
                log("went in", track.ball);
            } else {
                tracks.remove(track);
            }
        }
        return added;
    }

    /** Only balls that disappear while the intake is on can go in. */
    private static boolean canCount(Track track) { return track.intakeOn && atIntake(track.ball); }

    private static boolean atIntake(Ball ball) {
        return ball.y > INTAKE_Y && ball.x > INTAKE_SIDE && ball.x < BallCamera.WIDTH - INTAKE_SIDE;
    }

    private static double distance(Ball a, Ball b) { return Math.hypot(a.x - b.x, a.y - b.y); }

    private void log(String what, Ball ball) {
        RobotLog.ii("BallTracker", "%s %s at x=%.0f y=%.0f, total=%d", ball.type, what, ball.x, ball.y, count);
    }
}
