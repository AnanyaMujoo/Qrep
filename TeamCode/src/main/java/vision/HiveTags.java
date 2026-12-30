package vision;

/** Which AprilTag is where. Each hive cell has four tags in a row on its bottom, in the order of their IDs. */
public class HiveTags {

    public static final int FIRST = 30, LAST = 45, PER_CELL = 4, CELLS = 4;

    private static final String[] NAMES = {"red, far side", "red, audience side", "blue, audience side", "blue, far side"};

    public static boolean isHiveTag(int id) { return id >= FIRST && id <= LAST; }

    /** 0 to 3. */
    public static int getCellNumber(int id) { return (id - FIRST) / PER_CELL; }

    /** The tag's place in the row, 0 to 3 from left to right when the tags are the right way up. */
    public static int getPlace(int id) { return (id - FIRST) % PER_CELL; }

    public static String getCellName(int id) { return isHiveTag(id) ? NAMES[getCellNumber(id)] : "not on a hive"; }

    public static boolean isRed(int id) { return id < 38; }
}
