package filecode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/**
 * Owns all floors and swaps between them. Each floor is a GameMap (a stack of 2D tile arrays), so
 * "changing floor" is just changing which GameMap is current: an O(1) lookup in a map keyed by id.
 */
public final class MapRegistry {
    public static final int FLOOR_1 = 1, FLOOR_2 = 2, LIBRARY = 3, HOSPITAL = 4;
    /** Old name of LIBRARY, kept so older code (Floor001, ...) still compiles. */
    @Deprecated public static final int BASEMENT = LIBRARY;

    // [LESSON: DSA | LinkedHashMap]
    // Associates floor IDs with GameMap objects while preserving insertion order.
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private final Map<Integer, GameMap> maps = new LinkedHashMap<>();
    private int current = FLOOR_1;

    /** Creates and loads every floor. Throws IllegalStateException if a .tmj file is missing. */
    public MapRegistry(long seed) {
        Random rnd = new Random(seed);
        register(new Floor001(), rnd);
        register(new Floor002(), rnd);
        register(new Library003(), rnd);
        register(new Hospital004(), rnd);
    }

    private void register(GameMap map, Random rnd) {
        map.load(rnd);
        maps.put(map.getId(), map);
    }

    public GameMap current() {
        return maps.get(current);
    }
    public int getCurrentId() {
        return current;
    }
    public GameMap get(int id) {
        return maps.get(id);
    }
    public boolean has(int id) {
        return maps.containsKey(id);
    }
    public void switchTo(int id) {
        if (maps.containsKey(id)) current = id;
    }
}
