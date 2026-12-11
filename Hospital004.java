package filecode;

import java.awt.Color;
import java.awt.Point;
import java.util.List;

/**
 * The hospital (Hospital004): a decaying hospital maze, 80 x 80 tiles. You arrive from the library exit. All the gameplay
 * (fake awakening, timer, Phantasm, hop, toppling cabinets, ending) is in HospitalRun. Loads assets/maps/hospital004.tmj
 * (+ hospital004_tileset.png next to it).
 */
// [LESSON: OOP 2 | Inheritance]
// Reuses accessible behavior from GameMap; this class specializes that parent type.
public class Hospital004 extends GameMap {
    public Hospital004() {
        super(MapRegistry.HOSPITAL);
    }

    // [LESSON: OOP 3 | Polymorphism]
    // Overrides inherited behavior.
    @Override public String getName() {
        return "Hospital";
    }
    @Override public String getTmjName() {
        return "hospital004";
    }

    @Override protected void definePortals(List<Portal> out) {
        /* no way out: the only exit is the end of the run */
    }

    @Override protected void defineLights(List<Lighting.Light> out) {
        // x, y (tiles), radius (px), colour, flicker: the ward, the dead end and fluorescent lamps along the route
        // [LESSON: DSA | 2D array]
        // lamps stores indexed Object data in nested arrays.
        Object[][] lamps = {
            {4.5, 34.5, 300, AMBER, 0.10},
            {75.0, 3.0, 320, GREEN, 0.30},
            {69.0, 45.0, 210, RED, 0.45},
            {45.0, 9.0, 250, CYAN, 0.45},
            {27.0, 21.0, 210, AMBER, 0.45},
            {15.0, 60.0, 230, RED, 0.45},
            {36.0, 39.0, 230, CYAN, 0.45},
            {75.0, 15.0, 250, CYAN, 0.45},
            {21.0, 27.0, 230, TEAL, 0.45},
            {30.0, 42.0, 230, CYAN, 0.45},
            {66.0, 30.0, 230, AMBER, 0.45},
            {66.0, 6.0, 230, RED, 0.45},
            {24.0, 15.0, 230, RED, 0.45},
            {18.0, 48.0, 250, RED, 0.45},
            {60.0, 12.0, 210, RED, 0.45},
            {30.0, 45.0, 250, TEAL, 0.45},
            {42.0, 9.0, 230, CYAN, 0.45},
            {30.0, 15.0, 230, AMBER, 0.45},
            {54.0, 48.0, 230, RED, 0.45},
            {39.0, 9.0, 230, RED, 0.45},
            {63.0, 39.0, 230, CYAN, 0.45},
            {9.0, 3.0, 230, RED, 0.45},
            {3.0, 39.0, 230, CYAN, 0.45},
            {45.0, 30.0, 230, RED, 0.45},
            {45.0, 60.0, 250, CYAN, 0.45},
            {18.0, 9.0, 210, TEAL, 0.45},
            {12.0, 3.0, 230, TEAL, 0.45},
            {75.0, 60.0, 250, TEAL, 0.45},
            {60.0, 36.0, 250, TEAL, 0.45},
            {42.0, 21.0, 250, AMBER, 0.45},
            {42.0, 30.0, 210, RED, 0.45},
            {12.0, 57.0, 210, CYAN, 0.45},
            {3.0, 60.0, 230, TEAL, 0.45},
            {6.0, 66.0, 250, AMBER, 0.45},
            {15.0, 6.0, 230, RED, 0.45},
            {27.0, 57.0, 250, TEAL, 0.45},
            {45.0, 12.0, 210, TEAL, 0.45},
            {6.0, 54.0, 210, TEAL, 0.45},
            {36.0, 36.0, 230, RED, 0.45},
            {42.0, 27.0, 230, TEAL, 0.45},
            {57.0, 3.0, 230, CYAN, 0.45},
            {9.0, 66.0, 210, RED, 0.45},
            {54.0, 18.0, 250, CYAN, 0.45},
            {45.0, 21.0, 230, RED, 0.45},
            {60.0, 33.0, 210, TEAL, 0.45},
            {48.0, 63.0, 210, TEAL, 0.45},
            {9.0, 66.0, 190, GREEN, 0.50},
            {18.0, 63.0, 190, GREEN, 0.50},
            {24.0, 63.0, 190, CYAN, 0.50},
            {27.0, 66.0, 190, GREEN, 0.50},
            {30.0, 69.0, 190, GREEN, 0.50},
            {39.0, 66.0, 190, GREEN, 0.50},
            {42.0, 63.0, 190, CYAN, 0.50},
            {51.0, 60.0, 190, GREEN, 0.50},
            {63.0, 60.0, 190, CYAN, 0.50},
            {66.0, 51.0, 190, GREEN, 0.50},
            {66.0, 45.0, 190, GREEN, 0.50},
            {60.0, 39.0, 190, CYAN, 0.50},
            {60.0, 27.0, 190, CYAN, 0.50},
            {66.0, 27.0, 190, GREEN, 0.50},
            {75.0, 24.0, 190, GREEN, 0.50},
            {75.0, 12.0, 190, GREEN, 0.50},
            {75.0, 6.0, 190, CYAN, 0.50}};
        for (Object[] l : lamps)
            out.add(new Lighting.Light(((Number) l[0]).doubleValue() * TILE, ((Number) l[1]).doubleValue() * TILE, ((Number) l[2]).intValue(), (Color) l[3], ((Number) l[4]).doubleValue()));
    }

    @Override protected int getMonsterCount() {
        return 0;
    }            // the Phantasm of this level is scripted (HospitalRun)

    @Override protected Point getDefaultSpawnTile() {
        return HospitalRun.START;
    }
}
