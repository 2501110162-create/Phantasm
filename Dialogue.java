package filecode;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Subtitle-style text box with a typewriter effect. Lines are queued with say() and advance on their own. */
public final class Dialogue {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static final double CHARS_PER_SECOND = 42, HOLD_SECONDS = 2.4;

    // [LESSON: DSA | Queue (ArrayDeque)]
    // Stores pending dialogue lines in first-in, first-out order.
    private final Deque<String> queue = new ArrayDeque<>();
    private final Font font = new Font(Font.SERIF, Font.ITALIC, 20);
    private String current = "";
    private double typed, hold;

    /** Queues one or more lines. */
    public void say(String... lines) {
        for (String l : lines) queue.add(l);
    }

    public boolean isActive() {
        return !current.isEmpty() || !queue.isEmpty();
    }

    public void clear() {
        queue.clear();
        current = "";
        typed = 0;
        hold = 0;
    }

    /** Enter/Space: finish typing the line, or dismiss it if it is already complete. */
    public void skip() {
        if (current.isEmpty()) return;
        if (typed < current.length()) typed = current.length();
        else { current = ""; hold = 0; }
    }

    public void update(double dt) {
        if (current.isEmpty()) {
            if (queue.isEmpty()) return;

            // [LESSON: DSA | Queue]
            // poll removes the oldest pending dialogue line.
            current = queue.poll();
            typed = 0;
            hold = 0;
            return;
        }
        if (typed < current.length()) typed += CHARS_PER_SECOND * dt;
        else {
            hold += dt;
            if (hold >= holdFor()) { current = ""; hold = 0; }
        }
    }

    /** Long lines stay on screen a little longer so they can actually be read. */
    private double holdFor() {
        return HOLD_SECONDS + Math.max(0, current.length() - 60) * 0.02;
    }

    /** Word-wraps the FULL line to maxWidth, so the box keeps one size while the typewriter reveals it. */
    private List<String> wrap(FontMetrics fm, String text, int maxWidth) {
        // [LESSON: DSA | ArrayList]
        // Resizable, ordered list.
        List<String> lines = new ArrayList<>();
        StringBuilder row = new StringBuilder();
        for (String word : text.split(" ")) {
            String test = row.length() == 0 ? word : row + " " + word;
            if (row.length() > 0 && fm.stringWidth(test) > maxWidth) { lines.add(row.toString()); row = new StringBuilder(word); }
            else { row = new StringBuilder(test); }
        }
        if (row.length() > 0) lines.add(row.toString());
        return lines;
    }

    public void draw(Graphics2D g, int w, int h) {
        if (current.isEmpty()) return;
        g.setFont(font);
        FontMetrics fm = g.getFontMetrics();
        int maxText = w - 120 - 60;
        List<String> lines = wrap(fm, current, maxText);
        int widest = 0;
        for (String l : lines) widest = Math.max(widest, fm.stringWidth(l));
        int lineH = fm.getHeight(), boxW = Math.min(w - 120, Math.max(300, widest + 60)), boxH = 26 + lines.size() * lineH;
        int x = (w - boxW) / 2, y = h - 94 - boxH;                      // bottom edge stays where the single-line box used to end
        g.setColor(new Color(0, 0, 0, 190));
        g.fillRoundRect(x, y, boxW, boxH, 14, 14);
        g.setColor(new Color(120, 110, 95));
        g.drawRoundRect(x, y, boxW, boxH, 14, 14);
        g.setColor(new Color(225, 215, 195));
        int remaining = (int) typed;                                    // typewriter: reveal characters across the wrapped rows
        for (int i = 0; i < lines.size() && remaining > 0; i++) {
            String l = lines.get(i);
            g.drawString(l.substring(0, Math.min(l.length(), remaining)), x + 30, y + 13 + fm.getAscent() + i * lineH);
            remaining -= l.length() + 1;                                // +1 = the space that was split off
        }
    }
}
