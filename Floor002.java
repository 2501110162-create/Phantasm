package filecode;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.List;

/**
 * The 2nd floor (upper bedrooms). Loads assets/maps/Floor002.tmj.
 * Forward-only: there is NO way back to Floor001 from here. The only portal is the hatch at the far end of the final
 * room: a ladder that goes UP through the ceiling into the library (Library003). You can only reach it after every
 * broken floor is bridged and the leap of faith is done (PlankBridge / LeapScene). The hatch is drawn by PlankBridge.
 */
// [LESSON: OOP 2 | Inheritance]
// Reuses accessible behavior from GameMap; this class specializes that parent type.
public class Floor002 extends GameMap {
    // (column, row, width, height) in TILES - must match PlankBridge.EXIT_TILES and the "Reach the exit hatch" step of SystemQuest
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final Rectangle EXIT_UP = new Rectangle(19, 58, 3, 2);

    public Floor002() {
        super(MapRegistry.FLOOR_2);
    }

    // [LESSON: OOP 3 | Polymorphism]
    // Overrides inherited behavior.
    @Override public String getName() {
        return "2nd Floor Bedrooms";
    }
    @Override public String getTmjName() {
        return "Floor002";
    }

    @Override protected void definePortals(List<Portal> out) {
        out.add(new Portal(EXIT_UP, MapRegistry.LIBRARY, new Point(LibraryPuzzle.SPAWN_TILE.x, LibraryPuzzle.SPAWN_TILE.y), "Climb up the hatch"));
    }

    @Override protected void defineLights(List<Lighting.Light> out) {
        scatterLights(out, 10, 2002);
    }

    @Override protected int getMonsterCount() {
        return 3;
    }

    @Override protected Point getDefaultSpawnTile() {
        return new Point(35, 56);
    }   // the landing under the stairs
}
