package filecode;

import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keyboard input. Keeps two sets: keys currently held, and keys that were pressed since
 * they were last consumed (edge-triggered, for toggles and menus). Thread-safe because Swing
 * delivers events on the EDT while the game loop runs on its own thread.
 */
// [LESSON: OOP 4 | Abstraction]
// Implements an interface contract so callers can use the declared behavior.
public final class KeyHandler implements KeyListener {
    // [LESSON: DSA | Concurrent Set]
    // Stores unique currently held key codes safely across threads.
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private final Set<Integer> held = ConcurrentHashMap.newKeySet();

    // [LESSON: DSA | Concurrent Set]
    // Stores unique new key presses until consumed.
    private final Set<Integer> pressedOnce = ConcurrentHashMap.newKeySet();

    // [LESSON: OOP 3 | Polymorphism]
    // Overrides inherited behavior.
    @Override public void keyPressed(KeyEvent e) {
        int code = e.getKeyCode();

        // [LESSON: DSA | Set]
        // add returns false for an already-held key, preventing duplicate press events.
        if (held.add(code)) pressedOnce.add(code);
    }

    @Override public void keyReleased(KeyEvent e) {
        held.remove(e.getKeyCode());
    }

    @Override public void keyTyped(KeyEvent e) {
        /* not used */
    }

    public boolean isHeld(int code) {
        return held.contains(code);
    }

    /** True once per physical key press. */
    public boolean consume(int code) {
        return pressedOnce.remove(code);
    }

    public void clearPressed() {
        pressedOnce.clear();
    }

    /** Removes and returns one key code pressed since the last poll, or -1 if there is none (used by the chase key combos). */
    public int pollPressed() {
        for (Integer k : pressedOnce) if (pressedOnce.remove(k)) return k;
        return -1;
    }

    /** Forgets everything (called when the window loses focus so a key can't stay "stuck" held, e.g. E while searching). */
    public void releaseAll() {
        held.clear();
        pressedOnce.clear();
    }

    public boolean up()    {
        return isHeld(KeyEvent.VK_W) || isHeld(KeyEvent.VK_UP);
    }
    public boolean down()  {
        return isHeld(KeyEvent.VK_S) || isHeld(KeyEvent.VK_DOWN);
    }
    public boolean left()  {
        return isHeld(KeyEvent.VK_A) || isHeld(KeyEvent.VK_LEFT);
    }
    public boolean right() {
        return isHeld(KeyEvent.VK_D) || isHeld(KeyEvent.VK_RIGHT);
    }
    public boolean run()   {
        return isHeld(KeyEvent.VK_SHIFT);
    }
    public boolean crouch(){
        return isHeld(KeyEvent.VK_C) || isHeld(KeyEvent.VK_CONTROL);
    }

    // held-state helpers used by the on-screen action bar (UI.java) and the hold-to-search mechanic
    public boolean interact()   {
        return isHeld(KeyEvent.VK_E);
    }
    public boolean searchHeld() {
        return isHeld(KeyEvent.VK_E);
    }
    public boolean flashlight() {
        return isHeld(KeyEvent.VK_F);
    }
    public boolean inventory()  {
        return isHeld(KeyEvent.VK_Q);
    }
}
