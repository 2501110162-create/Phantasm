package filecode;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.List;

/** The 1st floor of the manor (72x72 tiles). Loads assets/maps/Floor001.tmj. */
// [LESSON: OOP 2 | Inheritance]
// Reuses accessible behavior from GameMap; this class specializes that parent type.
public class Floor001 extends GameMap {
    // ===== (column, row, width, height) in TILES - these match the STAIRS_UP zone in Floor001.tmj =====
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final Rectangle STAIRS_UP   = new Rectangle(32, 54, 8, 2);   // leads to Floor002 (stairs in the foyer)

    public Floor001() {
        super(MapRegistry.FLOOR_1);
    }

    // [LESSON: OOP 3 | Polymorphism]
    // Overrides inherited behavior.
    @Override public String getName() {
        return "1st Floor Manor";
    }
    @Override public String getTmjName() {
        return "Floor001";
    }

    @Override protected void definePortals(List<Portal> out) {
        // arrival tile on Floor002 = the landing just above its stair hall (matches that map's PLAYER_SPAWN)
        out.add(new Portal(STAIRS_UP, MapRegistry.FLOOR_2, new Point(35, 56), "Go upstairs"));
    }

    @Override protected void defineLights(List<Lighting.Light> out) {
        scatterLights(out, 10, 1001);
    }

    @Override protected int getMonsterCount() {
        return 1;
    }               // exactly one monster per floor

    @Override protected Point getDefaultSpawnTile() {
        return new Point(35, 60);
    }   // the foyer (the .tmj PLAYER_SPAWN wins if present)
}
