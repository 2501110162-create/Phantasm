package filecode;

import java.awt.Color;
import java.awt.Point;
import java.util.List;

/**
 * The library: a bookshelf MAZE above the bedrooms. You arrive by the ladder from the hatch of Floor002 (the library has no
 * connection to Floor001). Find the four familiar books and the diary, decipher the binary code, open the vault, then escape
 * through the exit at the top. All the puzzle logic is in LibraryPuzzle. Loads assets/maps/library003.tmj.
 */
// [LESSON: OOP 2 | Inheritance]
// Reuses accessible behavior from GameMap; this class specializes that parent type.
public class Library003 extends GameMap {
    public Library003() {
        super(MapRegistry.LIBRARY);
    }

    // [LESSON: OOP 3 | Polymorphism]
    // Overrides inherited behavior.
    @Override public String getName() {
        return "Library";
    }
    @Override public String getTmjName() {
        return "library003";
    }   // file: src/assets/maps/library003.tmj (+ library003_tileset.png next to it)

    @Override protected void definePortals(List<Portal> out) {
        // the ladder in the first cell of the maze goes back down to the hatch of Floor002
        out.add(new Portal(LibraryPuzzle.LADDER_ZONE, MapRegistry.FLOOR_2, new Point(20, 60), "Climb down the ladder"));
        // outside: the road, and the old hospital across it (once the doors are open you can step out)
        out.add(new Portal(LibraryPuzzle.EXIT_ZONE, MapRegistry.HOSPITAL, HospitalRun.START, "Cross the road to the hospital"));
    }

    @Override protected void defineLights(List<Lighting.Light> out) {
        // x, y (in tiles), radius (px), colour, flicker amount: the start, the exit, the vault, the dead ends and a few junctions
        // [LESSON: DSA | 2D array]
        // lamps stores indexed Object data in nested arrays.
        Object[][] lamps = {
            {18.0, 33.0, 270, AMBER, 0.20},
            {30.0, 3.0, 300, GREEN, 0.30},
            {15.0, 6.0, 240, CYAN, 0.30},
            {12.0, 33.0, 200, AMBER, 0.35},
            {30.0, 24.0, 190, AMBER, 0.40},
            {3.0, 21.0, 190, CYAN, 0.40},
            {3.0, 3.0, 190, AMBER, 0.40},
            {33.0, 33.0, 190, CYAN, 0.40},
            {24.0, 30.0, 210, RED, 0.40},
            {12.0, 30.0, 230, CYAN, 0.40},
            {21.0, 24.0, 210, RED, 0.40},
            {18.0, 9.0, 210, RED, 0.40},
            {21.0, 6.0, 230, CYAN, 0.40},
            {30.0, 9.0, 210, CYAN, 0.40},
            {15.0, 9.0, 230, RED, 0.40},
            {27.0, 12.0, 210, CYAN, 0.40},
            {15.0, 12.0, 210, CYAN, 0.40},
            {27.0, 9.0, 230, AMBER, 0.40},
            {24.0, 12.0, 250, CYAN, 0.40},
            {18.0, 15.0, 210, CYAN, 0.40}};
        for (Object[] l : lamps)
            out.add(new Lighting.Light((Double) l[0] * TILE, (Double) l[1] * TILE, (Integer) l[2], (Color) l[3], (Double) l[4]));
    }

    @Override protected int getMonsterCount() {
        return 4;
    }

    @Override protected Point getDefaultSpawnTile() {
        return LibraryPuzzle.SPAWN_TILE;
    }
}
