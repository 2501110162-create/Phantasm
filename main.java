package filecode;

import java.awt.CardLayout;
import java.awt.Dimension;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Program entry point (run THIS file). One window with two screens swapped by a CardLayout:
 * PlayerSelectPanel (title + character select) and GamePanel (the actual game).
 */
public class main {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private static JFrame frame;
    private static JPanel root;
    private static CardLayout cards;
    private static PlayerSelectPanel select;
    private static GamePanel game;
    private static IntroSequence intro;

    /** Plays on the title / character-select screens. */
    private static final String INTRO_MUSIC = "/assets/audio/ambient.wav";
    /** Plays during the whole game (starts when you confirm a character, loops forever). */
    private static final String GAME_MUSIC = "/assets/audio/ambient_wind.wav";

    public static void main(String[] args) {
        SwingUtilities.invokeLater(main::createAndShow);
    }

    private static void createAndShow() {
        frame = new JFrame("Phantasm");
        IntroState.reset();
        StorylineRoll.lock();                                  // every launch of the game plays the intro again
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            // [LESSON: OOP 3 | Polymorphism]
            // Overrides inherited behavior.
            @Override public void windowClosing(java.awt.event.WindowEvent e) {
                IntroState.reset();
                StorylineRoll.lock();
            }    // X button: next start shows the intro again
        });
        frame.setResizable(false);

        cards = new CardLayout();
        root = new JPanel(cards);
        game = new GamePanel(main::showSelectScreen);
        game.setOnSelectCharacter(main::showCharacterSelect);        // pause menu > Select Character
        select = new PlayerSelectPanel(main::startGame);
        root.add(select, "SELECT");
        root.add(game, "GAME");
        intro = new IntroSequence();
        root.add(intro, "INTRO");

        frame.add(root);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        enterFullWindow();                                   // the whole game, menus included, uses the full window

        refreshContinue();
        game.startGameThread();
        BackGroundMusic.play(INTRO_MUSIC);
        select.requestFocusInWindow();
    }

    /** CONTINUE is only clickable when an autosave exists. */
    private static void refreshContinue() {
        select.setOnContinue(SaveGame.exists() ? main::continueGame : null);
    }

    /** CONTINUE: the saved character, back at the last finished floor. */
    private static void continueGame() {
        SaveGame.Data d = SaveGame.read();
        if (d == null) { refreshContinue(); return; }
        withIntro(() -> launchContinue(d));
    }

    private static void launchContinue(SaveGame.Data d) {
        try {
            game.startGame(Player.Survivor.valueOf(d.survivor));
            game.loadCheckpoint(d.checkpoint);
        } catch (RuntimeException ex) {
            JOptionPane.showMessageDialog(frame, ex.getMessage(), "Phantasm - could not load the save", JOptionPane.ERROR_MESSAGE);
            return;
        }
        cards.show(root, "GAME");
        game.requestFocusInWindow();
        BackGroundMusic.play(GAME_MUSIC);
    }

    /** START / a new character: a brand new game from the very beginning (the old autosave is erased). */
    private static void startGame(Player.Survivor survivor) {
        SaveGame.delete();
        withIntro(() -> launchNew(survivor));
    }

    private static void launchNew(Player.Survivor survivor) {
        try {
            game.startGame(survivor);
        } catch (RuntimeException ex) {
            JOptionPane.showMessageDialog(frame, ex.getMessage(), "Phantasm - could not load the map", JOptionPane.ERROR_MESSAGE);
            return;
        }
        cards.show(root, "GAME");
        game.requestFocusInWindow();
        BackGroundMusic.play(GAME_MUSIC);                    // menu music out, wind ambience in
    }

    // ------------------------------------------------------------------ opening cutscene (one time only)
    /**
     * Runs the launch step directly if the intro was already seen. Otherwise plays the full-window intro first and
     * starts the game (under the black screen) the moment it ends or is skipped with P, followed by the wake-up effect.
     */
    private static void withIntro(Runnable launch) {
        if (IntroState.hasSeenIntro()) { enterFullWindow(); launch.run(); return; }
        enterFullWindow();
        cards.show(root, "INTRO");
        intro.start(skipped -> SwingUtilities.invokeLater(() -> {
            BackGroundMusic.setVolume(0.6f);                 // the game stays in the full window
            launch.run();                                    // loads the map while the screen is still black
            game.beginWake();                                // eyelids flutter open
        }));
    }

    private static Dimension windowedSize;

    private static void enterFullWindow() {
        if (frame.getExtendedState() == JFrame.MAXIMIZED_BOTH) return;
        try {
            windowedSize = frame.getSize();
            frame.setResizable(true);
            frame.setExtendedState(JFrame.MAXIMIZED_BOTH);
        } catch (RuntimeException e) { System.err.println("[Intro] could not maximise: " + e); }
    }

    private static void leaveFullWindow() {
        if (true) return;                                    // the window now stays full size everywhere
        if (frame.getExtendedState() != JFrame.MAXIMIZED_BOTH) return;
        try {
            frame.setExtendedState(JFrame.NORMAL);
            frame.setResizable(false);
            frame.pack();
            frame.setLocationRelativeTo(null);
        } catch (RuntimeException e) { System.err.println("[Intro] could not restore the window: " + e); }
    }

    private static void showCharacterSelect() {
        SwingUtilities.invokeLater(() -> {
            leaveFullWindow();
            select.reset();
            refreshContinue();
            select.showCharacterSelect();                    // straight to the Boy / Girl cards
            cards.show(root, "SELECT");
            select.requestFocusInWindow();
            BackGroundMusic.play(INTRO_MUSIC);
        });
    }

    private static void showSelectScreen() {
        SwingUtilities.invokeLater(() -> {
            leaveFullWindow();
            select.reset();
            refreshContinue();
            cards.show(root, "SELECT");
            select.requestFocusInWindow();
            BackGroundMusic.play(INTRO_MUSIC);               // back at the menu: intro music again
        });
    }
}
