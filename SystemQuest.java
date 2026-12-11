package filecode;

import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A tiny objective chain (this is a horror game, not an RPG: no XP). The player is told one goal at a time; reaching
 * it triggers a few lines of Dialogue and the next goal. Finishing the last one means the player has escaped.
 *
 * Step kinds: ENTER_MAP (walk onto a floor), REACH_ZONE (stand in a zone, tiles) and FLAG (something happened:
 * GamePanel reports "bridges_done" through setFlag() once every broken floor of floor 2 is bridged).
 */
public final class SystemQuest {
    private enum Kind { ENTER_MAP, REACH_ZONE, FLAG }

    private static final class Step {
        final String objective;
        final Kind kind;
        final int mapId;
        final Rectangle zone;         // tiles; only for REACH_ZONE
        final String flag;            // only for FLAG

        // [LESSON: DSA | Array]
        // lines stores indexed String data in a fixed-length array.
        final String[] lines;

        Step(String objective, Kind kind, int mapId, Rectangle zone, String flag, String... lines) {
            this.objective = objective;
            this.kind = kind;
            this.mapId = mapId;
            this.zone = zone;
            this.flag = flag;
            this.lines = lines;
        }
    }

    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    // [LESSON: DSA | ArrayList]
    // Resizable, ordered list.
    private final List<Step> steps = new ArrayList<>();

    // [LESSON: DSA | HashSet]
    // Stores unique elements using hashing.
    private final Set<String> flags = new HashSet<>();
    private final Dialogue dialogue;
    private int index;

    public SystemQuest(Dialogue dialogue) {
        this.dialogue = dialogue;
        steps.add(new Step("Find the stairs and go up to the bedrooms", Kind.ENTER_MAP, MapRegistry.FLOOR_2, null, null,
                "The bedrooms. The floor is rotten. Whole sections are just... gone.",
                "I need something to walk on. Boards. Anything."));
        steps.add(new Step("Find wooden planks to bridge the broken floors, and the tape recording", Kind.FLAG, MapRegistry.FLOOR_2, null, "bridges_done",
                "One plank short, and you jumped anyway."));
        steps.add(new Step("Find the tape recording", Kind.FLAG, MapRegistry.FLOOR_2, null, "tape_found",
                "Now the hatch."));
        steps.add(new Step("Reach the exit hatch", Kind.REACH_ZONE, MapRegistry.FLOOR_2, new Rectangle(19, 58, 3, 2), null,
                "A ladder, and a hatch in the ceiling. Dust drifts down through the cracks."));
        steps.add(new Step("Climb up into the library", Kind.ENTER_MAP, MapRegistry.LIBRARY, null, null,
                "Rows and rows of books. The air smells of old paper.", "Keep quiet. It hears every step."));
        steps.add(new Step("Find the four familiar books and the diary (B = notebook)", Kind.FLAG, MapRegistry.LIBRARY, null, "books_found",
                "The binary on the pages... it only means something with the diary's trick."));
        steps.add(new Step("Decipher the binary and open the vault", Kind.FLAG, MapRegistry.LIBRARY, null, "vault_open",
                "The tape. The alarm. Everything in here is awake now."));
        steps.add(new Step("Escape the maze through the exit", Kind.REACH_ZONE, MapRegistry.LIBRARY, LibraryPuzzle.EXIT_ZONE, null,
                "Cold air. Open sky. For the first time all night, nobody is watching.",
                "But across the road... the old hospital. Its lights are on."));
        // Placeholder so the game does NOT end here: the hospital level will set this flag (quest.setFlag("hospital_reached")).
        steps.add(new Step("Escape the hospital before it catches you", Kind.FLAG, MapRegistry.HOSPITAL, null, "hospital_reached",
                "...I'm awake."));
        dialogue.say("It is far too quiet.", "Find the stairs. Don't run unless you have to.");
    }

    /** A story event happened (called by Floor002Quest through GamePanel). Setting a flag twice does nothing. */
    public void setFlag(String name) {
        if (name != null) flags.add(name);
    }

    public boolean hasFlag(String name) {
        return flags.contains(name);
    }

    /** How many objectives are done (used by the autosave to know which floors are finished). */
    public int getIndex() {
        return index;
    }

    /** Jumps to a checkpoint (CONTINUE): 1 = floor 1 silver key, 2 = floor 1 done, 3 = floor 2 leap, 4 = in the library, 5 = maze done. */
    public void restore(int checkpoint) {
        flags.clear();
        index = checkpoint >= 5 ? 8 : checkpoint == 4 ? 5 : checkpoint >= 2 ? 1 : 0;
        if (checkpoint >= 4) { flags.add("bridges_done"); flags.add("tape_found"); }
        if (checkpoint >= 5) { flags.add("books_found"); flags.add("vault_open"); }
    }

    /** Call every frame; moves to the next objective when the current one is done (a finished one never repeats). */
    public void update(Player player, int currentMapId) {
        while (!isFinished()) {
            Step s = steps.get(index);
            boolean done;
            switch (s.kind) {
                case FLAG:
                    done = flags.contains(s.flag);
                    break;
                case REACH_ZONE: {
                    done = currentMapId == s.mapId;
                    if (done) {
                        int t = GameMap.TILE;
                        Rectangle2D zone = new Rectangle2D.Double(s.zone.x * t, s.zone.y * t, s.zone.width * t, s.zone.height * t);
                        done = zone.intersects(player.getHitbox());
                    }
                    break;
                }
                default:
                    done = currentMapId == s.mapId;
            }
            if (!done) return;
            dialogue.say(s.lines);
            index++;
        }
    }

    public boolean isFinished() {
        return index >= steps.size();
    }
    public String getObjective() {
        return isFinished() ? "You made it out." : steps.get(index).objective;
    }
}
