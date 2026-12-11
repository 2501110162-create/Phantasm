package filecode;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import javax.imageio.ImageIO;

/**
 * Abstract enemy. TEMPLATE METHOD: update() is final and fixed (skip when dead, tick the attack
 * cooldown) and delegates the actual behaviour to think(), which each concrete monster implements
 * differently. Monsters react to Noise through hear().
 * The concrete Crawler (drawn as the Phantasm sprite) is nested here so you only need this one file.
 */
// [LESSON: OOP 2 | Inheritance]
// Reuses accessible behavior from Entity; this class specializes that parent type.
// [LESSON: OOP 4 | Abstraction]
// Defines a shared base type; concrete subclasses supply required behavior.
public abstract class Monster extends Entity {
    // [LESSON: OOP 1 | Encapsulation]
    // Private state; related fields are managed within this class.
    private final int contactDamage;
    private final double attackInterval;
    private double cooldown;
    private Entity target;
    private double targetNoise;

    protected Monster(double x, double y, double speed, int health, double hitW, double hitH, int contactDamage, double attackInterval) {
        super(x, y, speed, health, hitW, hitH);
        this.contactDamage = contactDamage;
        this.attackInterval = attackInterval;
    }

    // [LESSON: OOP 4 | Abstraction]
    // Requires concrete monsters to implement their own AI.
    // [LESSON: OOP 4 | Abstraction]
    // Defines required subclass behavior.
    protected abstract void think(double dt, CollisionMap map);

    /** Called when a Noise reaches this monster. Default: ignore it. */
    public void hear(Noise noise) {
    }

    /** 0 = unaware, 1 = hunting the target. Used for the red fear vignette. */
    public double getThreat() {
        return 0;
    }

    // [LESSON: OOP 3/4 | Polymorphism and abstraction]
    // Overrides Entity update; final fixes the shared sequence while think() supplies specialized AI.
    // [LESSON: OOP 3 | Polymorphism]
    // Overrides inherited behavior.
    @Override public final void update(double dt, CollisionMap map) {
        if (!isAlive()) return;
        if (cooldown > 0) cooldown -= dt;
        think(dt, map);
    }

    /** True if there is a living target within reach and the attack cooldown is ready. */
    protected boolean canAttack(double reach) {
        if (target == null || !target.isAlive() || cooldown > 0 || concealed) return false;
        return Math.hypot(target.getX() - getX(), target.getY() - getY()) <= reach;
    }

    /** Deals the contact damage to the target (if still within reach) and starts the cooldown. */
    protected void commitAttack(double reach) {
        if (target != null && target.isAlive()

                // [LESSON: OOP 3 | Polymorphism]
                // Calls damage through an Entity reference; Java selects the actual target implementation.
                && Math.hypot(target.getX() - getX(), target.getY() - getY()) <= reach) target.takeDamage(contactDamage);
        cooldown = attackInterval;
    }

    /** Hits the target if close enough and the cooldown is ready. */
    protected boolean tryAttack(double reach) {
        if (!canAttack(reach)) return false;
        commitAttack(reach);
        return true;
    }

    public void setTarget(Entity target) {
        this.target = target;
    }

    /** True while the player hides in a cabinet: it can neither see nor hear nor attack the player. */
    private boolean concealed;
    public void setTargetConcealed(boolean c) {
        concealed = c;
    }
    protected boolean isTargetConcealed() {
        return concealed;
    }

    /** GamePanel pushes the player's current detection radius (px) in every frame. */
    public void setTargetNoise(double radius) {
        targetNoise = radius;
    }
    protected double getTargetNoise() {
        return targetNoise;
    }

    /** GamePanel tells the monster every frame whether the flashlight beam is on it. Default: ignored. */
    public void setLit(boolean lit) {
    }
    /** GamePanel tells the monster every frame whether the player's flashlight is switched on at all. Default: ignored. */
    public void setPlayerLightOn(boolean on) {
    }
    /** False while the monster is vanished: it can't be lit or stunned then. */
    public boolean canBeLit() {
        return isAlive();
    }
    public boolean isStunned() {
        return false;
    }
    /** True while it is actively chasing (it is then always drawn, even in the dark). */
    public boolean isHuntingNow() {
        return false;
    }
    protected Entity getTarget() {
        return target;
    }

    // =====================================================================================
    /** The Phantasm: a gaunt, fast crawler that wanders, investigates noises and chases what it sees along a BFS path. */
    // [LESSON: OOP 2 | Inheritance]
    // Reuses accessible behavior from Monster; this class specializes that parent type.
    public static final class Crawler extends Monster {
        private enum AI { PATROL, INVESTIGATE, CHASE }

        /** Walk sprites (put phantasm.png in src/assets/sprites/): 128x128 cells. Row 0 = walk right (2 frames), row 1 = back view, row 2 = front view. */
        private static final String ATLAS = "/assets/sprites/phantasm.png";
        /** Attack animation (phantasm_attack.png): 9 frames of 192x128 in one row, facing right. */
        private static final String ATTACK_ATLAS = "/assets/sprites/phantasm_attack.png";
        private static final int CELL = 128, ACW = 192, ACH = 128, ATK_FRAMES = 9;
        private static final double ATK_FT = 0.07, ATK_HIT_AT = 0.28;

        // [LESSON: DSA | Array]
        // ATK_DX stores indexed int data in a fixed-length array.
        private static final int[] ATK_DX = { -2, -5, -7, 2, 9, 13, 10, 4, 0 }, ATK_DY = { 1, 3, 3, 1, 0, 0, 0, 0, 0 };

        // [LESSON: DSA | Array]
        // walkR stores indexed BufferedImage data in a fixed-length array.
        private static BufferedImage[] walkR, walkL, upF, down;   // upF / down hold {normal, mirrored}

        // [LESSON: DSA | Array]
        // atkR stores indexed BufferedImage data in a fixed-length array.
        private static BufferedImage[] atkR, atkL;
        private static boolean framesLoaded;

        private static final double SIGHT = 6.0 * GameMap.TILE;           // was 7.5 tiles
        private AI state = AI.PATROL;

        // [LESSON: DSA | ArrayList]
        // Resizable, ordered list.
        private List<Point> path = new ArrayList<>();
        private int pathIndex;
        private static final double MAX_SUSP = 100, LOSE_SUSP = 20, GAIN = 70, DECAY_IDLE = 15, DECAY_CHASE = 5;      // chase decay 9 -> 5: it keeps chasing noticeably longer
        // ---- balance knobs (player: walk 120 px/s, sprint 205 px/s, 50 px per tile) ----
        private static final double CHASE_SPEED = 116;                       // was 132
        private static final double SCREAM_RADIUS = 9.0 * GameMap.TILE;      // alerted + player this close: scream (bigger than any hearing radius)
        private static final double PROXIMITY_RADIUS = 3.0 * GameMap.TILE;   // chasing and this close: scream again
        private static final double SCREAM_COOLDOWN = 3.5;                   // seconds between screams
        private static final double ALERT_SUSPICION = 35;                    // suspicion at which it counts as alerted
        // ---- flashlight stun ----
        private static final double STUN_EXPOSURE = 10.0, STUN_TIME = 10.0, LIT_GRACE = 0.3;
        private static final double SPOT_REARM = 4.0;     // beam off it for this long = the next time you light it up is a NEW sighting
        private double repath, invRepath, wait, animClock;
        private double suspicion;                  // hidden "suspicion level": never drawn, drains slowly in a chase
        private Point lastHeard;                   // tile where the target was last heard or seen
        private double screamCd, doorCd;
        private WoodenDoor doorTarget;             // door the current claw swipe is aimed at
        private boolean hidden;                    // vanished from the world for a while
        private double phaseTimer;
        private float visAlpha = 1f;
        private boolean lit, screamedThisAlert;
        private boolean spotted;                       // the jumpscare sting already played for this sighting
        private double unlitTime;                      // seconds the beam has been off it since it was spotted
        private boolean playerLightOn;             // is the player's flashlight on right now?
        private boolean hunt;                      // relentless pursuit (scripted events): never loses the player, never vanishes
        private boolean lightAggro;                // it only turned on you because the beam hit it: switch the light off in time and it gives up
        // ---- variety: so the Phantasm is not the same threat every time ----
        private double stalkT, stalkRepath;        // > 0: it shadows you at a distance and stops to watch, instead of walking its patrol
        private double chaseMood = 1, surgeT, surgeMul = 1;   // chase speed: each chase has its own pace, with short bursts and lulls
        private boolean returnHunt;                // it "gave up", went quiet, and will come back at you from somewhere else
        private static final double STUN_DECAY = 0.4;           // bar units (seconds of beam) lost per second once the beam is off it
        private double exposure, litGrace, stunT;     // seconds of continuous beam / grace for flicker / stun time left

        public double getSuspicion() {
            return suspicion;
        }
        private boolean moving;
        private boolean scripted, scriptedMoving;   // true while ChaseScene drives this monster
        private double attackT = -1;                // < 0 = not attacking, otherwise seconds into the attack
        private boolean hitDone;
        private Direction attackDir = Direction.RIGHT;
        private Point investigate;                 // tile to check out after hearing something
        private final Random rnd;

        public Crawler(double x, double y, long seed) {
            super(x, y, 60, 30, 28, 18, 9, 1.0);
            this.rnd = new Random(seed);
            this.phaseTimer = 14 + rnd.nextDouble() * 14;
        }

        @Override public void setLit(boolean l) {
            lit = l;
        }
        @Override public void setPlayerLightOn(boolean on) {
            playerLightOn = on;
        }
        @Override public boolean canBeLit() {
            return isAlive() && !hidden && visAlpha > 0.3f;
        }
        @Override public boolean isStunned() {
            return stunT > 0;
        }

        /** ChaseScene takes over: the AI sleeps while scripted, and wakes up calm and unaware when it ends. */
        public void setScripted(boolean on) {
            scripted = on;
            scriptedMoving = false;
            path = new ArrayList<>();
            pathIndex = 0;
            attackT = -1;
            doorTarget = null;
            lightAggro = false;
            if (on) {
                state = AI.CHASE;
                hidden = false;
                stunT = 0;
                exposure = 0;
            } else {
                state = AI.PATROL;
                suspicion = 0;
                investigate = null;
                lastHeard = null;
                screamedThisAlert = false;
                wait = 2.0;
                phaseTimer = 8 + rnd.nextDouble() * 6;
            }
        }
        /** While on, the monster knows where the player is at all times and keeps chasing (stuns from the flashlight still work). */
        public void setHunt(boolean on) {
            hunt = on;
            if (on) { hidden = false; phaseTimer = 12; }
        }
        public boolean isHunting() {
            return hunt;
        }
        @Override public boolean isHuntingNow() {
            return hunt || (state == AI.CHASE && stunT <= 0);
        }

        public void setScriptedMoving(boolean m) {
            scriptedMoving = m;
        }
        /** One claw swipe for the cut-scene (no damage here: the scene deals it). */
        public void playClaw(boolean toLeft) {
            attackT = 0;
            hitDone = true;
            attackDir = toLeft ? Direction.LEFT : Direction.RIGHT;
        }

        @Override public void hear(Noise n) {
            if (hidden || stunT > 0 || state == AI.CHASE) return;
            state = AI.INVESTIGATE;
            investigate = new Point((int) (n.getX() / GameMap.TILE), (int) ((n.getY() - 4) / GameMap.TILE));
            path = new ArrayList<>();
            pathIndex = 0;
            wait = 0;
        }

        @Override public double getThreat() {
            if (hidden || stunT > 0) return 0;
            return state == AI.CHASE ? 1 : state == AI.INVESTIGATE ? 0.35 : 0;
        }

        @Override protected void think(double dt, CollisionMap map) {
            loadFrames();
            animClock += dt;
            screamCd -= dt;
            doorCd -= dt;
            Entity t = getTarget();
            visAlpha = hidden ? Math.max(0f, visAlpha - (float) dt * 2.5f) : Math.min(1f, visAlpha + (float) dt * 1.5f);
            moving = false;

            if (scripted) {                            // chase cut-scene: ChaseScene moves it, the AI is switched off
                if (attackT >= 0) { attackT += dt; if (attackT >= ATK_FRAMES * ATK_FT) attackT = -1; }
                moving = scriptedMoving && attackT < 0;
                return;
            }

            if (hunt && hidden) { hidden = false; visAlpha = Math.max(visAlpha, 0.5f); }
            if (hidden) {                              // gone for a while, then it reappears somewhere nearby
                lightAggro = false;
                spotted = false;                       // when it comes back, spotting it is a new sighting
                suspicion = Math.max(0, suspicion - DECAY_IDLE * dt);
                phaseTimer -= dt;
                if (phaseTimer <= 0 && t != null) reappear(map, t);
                return;
            }

            // ---- flashlight exposure -> stun: 10 s of CONTINUOUS beam freezes it for 10 s ----
            if (stunT > 0) {                           // stunned: no moving, no attacking
                lightAggro = false;
                stunT -= dt;
                attackT = -1;                          // cancel any swipe in progress
                doorTarget = null;
                exposure = 0;
                lit = false;
                if (stunT <= 0) {                      // wakes up confused: it has lost track of you
                    stunT = 0;
                    suspicion = Math.min(suspicion, ALERT_SUSPICION);
                    if (state == AI.CHASE) beginInvestigate(lastHeard);
                }
                return;
            }
            boolean beamOnMe = lit;
            // ---- jumpscare sting: plays ONCE when the beam first spots it; spotting it again at a different time plays it again ----
            if (beamOnMe) {
                if (!spotted) { spotted = true; Sound.play("jumpscare_flashlight", 1.0); }
                unlitTime = 0;
            } else if (spotted) {
                unlitTime += dt;
                if (unlitTime >= SPOT_REARM) spotted = false;
            }
            if (lit) { exposure += dt; litGrace = LIT_GRACE; }
            else { litGrace -= dt; if (litGrace <= 0) exposure = Math.max(0, exposure - dt * STUN_DECAY); }   // a missed second no longer wipes the bar: it drains slowly
            lit = false;                               // GamePanel sets it again next frame
            if (beamOnMe && state != AI.CHASE && t != null && t.isAlive()) {   // flashed by accident: it turns on you
                lightAggro = true;
                lastHeard = new Point(t.getTileCol(), t.getTileRow());
                startChase();
            }
            if (exposure >= STUN_EXPOSURE) {
                stunT = STUN_TIME;
                exposure = 0;
                attackT = -1;
                doorTarget = null;
                return;
            }

            if (attackT >= 0) {                        // claw swipe: the hit lands mid-swing
                attackT += dt;
                if (!hitDone && attackT >= ATK_HIT_AT) {
                    hitDone = true;
                    if (doorTarget != null) { doorTarget.hit(); doorTarget = null; repath = 0; }   // 3 swings break a door
                    else commitAttack(64);
                }
                if (attackT >= ATK_FRAMES * ATK_FT) attackT = -1;
            }

            if (hunt && t != null && t.isAlive()) {   // relentless: it always knows where you are
                suspicion = MAX_SUSP;
                lastHeard = new Point(t.getTileCol(), t.getTileRow());
                if (state != AI.CHASE) startChase();
            }

            // ---- detection: the radius depends on what the player is doing; walls and closed doors do NOT block hearing ----
            boolean alive = t != null && t.isAlive() && !isTargetConcealed();
            double dist = alive ? Math.hypot(t.getX() - getX(), t.getY() - getY()) : 1e9;
            double radius = getTargetNoise();
            boolean heard = alive && dist <= radius;
            boolean sees = alive && dist < SIGHT && map.hasLineOfSight(getTileCol(), getTileRow(), t.getTileCol(), t.getTileRow());
            if (lightAggro) {
                if (heard || sees) {
                    lightAggro = false;                // it got close enough to catch you: now it is a normal hunt
                } else if (!playerLightOn) {           // light switched off before it reached you: it loses interest
                    lightAggro = false;
                    state = AI.PATROL;
                    suspicion = 0;
                    investigate = null;
                    path = new ArrayList<>();
                    pathIndex = 0;
                    wait = 1.5;
                    screamedThisAlert = false;
                } else if (alive) {
                    lastHeard = new Point(t.getTileCol(), t.getTileRow());   // the light gives you away: it keeps heading for you
                }
            }
            if (heard) {
                double prox = 1 - dist / radius;
                suspicion = Math.min(MAX_SUSP, suspicion + GAIN * (0.35 + 0.65 * prox) * (sees ? 1.5 : 1.0) * dt);
                lastHeard = new Point(t.getTileCol(), t.getTileRow());
            } else if (state == AI.CHASE && sees) {
                suspicion = MAX_SUSP;                  // it can SEE you: ducking into a crouch can't shake it
                lastHeard = new Point(t.getTileCol(), t.getTileRow());
            } else {
                suspicion = Math.max(0, suspicion - (state == AI.CHASE ? DECAY_CHASE : DECAY_IDLE) * dt);
            }

            if (state != AI.CHASE) {
                if (suspicion >= MAX_SUSP && alive) startChase();
                else if (heard && suspicion >= 35 && state == AI.PATROL) beginInvestigate(lastHeard);
            } else if (suspicion <= LOSE_SUSP) {       // only drops this low after a long time out of earshot
                if (rnd.nextDouble() < 0.4) {          // fake retreat: it goes silent... and returns from another side
                    hidden = true;
                    phaseTimer = 8 + rnd.nextDouble() * 6;
                    returnHunt = true;
                    path = new ArrayList<>();
                    state = AI.PATROL;
                    suspicion = 0;
                } else beginInvestigate(lastHeard);
            }

            // ---- scream: once when it gets alerted and you are inside SCREAM_RADIUS, then again every time it closes in ----
            if (alive && state != AI.PATROL && !lightAggro) {   // no scream yet while it only chases the light
                boolean first = !screamedThisAlert && dist <= SCREAM_RADIUS;
                boolean repeat = state == AI.CHASE && dist <= PROXIMITY_RADIUS;
                if ((first || repeat) && screamCd <= 0) { screamedThisAlert = true; scream(dist); }
            } else if (state == AI.PATROL) {
                screamedThisAlert = false;             // calmed down: the next alert screams again
            }

            if (attackT >= 0) return;                  // frozen while swinging its arms

            if (state == AI.PATROL) {                  // periodically vanish and pop up again nearby
                phaseTimer -= dt;
                if (phaseTimer <= 0) {
                    hidden = true;
                    phaseTimer = 5 + rnd.nextDouble() * 7;
                    path = new ArrayList<>();
                    return;
                }
            }

            switch (state) {
                case CHASE: {
                    surgeT -= dt;
                    if (surgeT <= 0) {                 // a burst of speed, a short lull, or just the normal pace
                        double r = rnd.nextDouble();
                        surgeMul = r < 0.30 ? 1.22 : r < 0.55 ? 0.80 : 1.0;
                        surgeT = surgeMul == 1.0 ? 5 + rnd.nextDouble() * 5 : 1.3 + rnd.nextDouble() * 0.8;
                    }
                    setSpeed(CHASE_SPEED * chaseMood * surgeMul);
                    repath -= dt;
                    Point goal = (sees || heard) ? new Point(t.getTileCol(), t.getTileRow()) : lastHeard;
                    if (repath <= 0 && goal != null) {   // doors are passable in the plan: it breaks them on the way
                        path = map.findPath(getTileCol(), getTileRow(), goal.x, goal.y, true);
                        pathIndex = 1;
                        repath = 0.35;
                    }
                    if (atkR != null && sees && canAttack(46)) {      // rear back and swipe (only with a clear view: not through doors)
                        attackT = 0;
                        hitDone = false;
                        doorTarget = null;
                        attackDir = t.getX() < getX() ? Direction.LEFT : Direction.RIGHT;
                    } else {
                        if (atkR == null && sees) tryAttack(34);      // no attack sprites: instant hit like before
                        follow(dt, map, true);
                    }
                    break;
                }
                case INVESTIGATE:
                    setSpeed(90);
                    invRepath -= dt;
                    if (heard && invRepath <= 0) { investigate = lastHeard; path = new ArrayList<>(); invRepath = 0.5; }
                    if (investigate != null && path.isEmpty()) {
                        path = map.findPath(getTileCol(), getTileRow(), investigate.x, investigate.y, true);
                        pathIndex = 1;
                        if (path.isEmpty()) investigate = null;
                    }
                    if (!follow(dt, map, true)) {        // arrived (or nothing to reach): look around, then wander again
                        wait += dt;
                        if (wait > 2.0) { state = AI.PATROL; investigate = null; wait = 0; }
                    }
                    break;
                default:
                    if (stalkT > 0 && t != null && t.isAlive() && !isTargetConcealed()) {      // shadowing you: keeps 8 tiles away and watches
                        stalkT -= dt;
                        setSpeed(54);
                        stalkRepath -= dt;
                        if (dist > 8 * GameMap.TILE) {
                            if (stalkRepath <= 0 || path.isEmpty()) {
                                path = map.findPath(getTileCol(), getTileRow(), t.getTileCol(), t.getTileRow());
                                pathIndex = 1;
                                stalkRepath = 0.8;
                            }
                            follow(dt, map, false);
                        } else path = new ArrayList<>();
                        if (stalkT <= 0 && rnd.nextDouble() < 0.5) { hidden = true; phaseTimer = 6 + rnd.nextDouble() * 5; path = new ArrayList<>(); }
                        break;
                    }
                    setSpeed(58);
                    if (!follow(dt, map, false)) {
                        wait -= dt;
                        if (wait <= 0) {
                            pickPatrolTarget(map);
                            if (alive && dist < 18 * GameMap.TILE && !heard && rnd.nextDouble() < 0.2) stalkT = 10 + rnd.nextDouble() * 8;   // sometimes it follows you instead
                        }
                    }
            }
        }

        private void startChase() {
            state = AI.CHASE;
            repath = 0;
            suspicion = MAX_SUSP;
            stalkT = 0;
            chaseMood = 0.88 + rnd.nextDouble() * 0.24;      // 0.88 .. 1.12 of the base chase speed, different every chase
            surgeT = 2 + rnd.nextDouble() * 3;
            surgeMul = 1;
        }

        private void beginInvestigate(Point where) {
            state = AI.INVESTIGATE;
            investigate = where;
            path = new ArrayList<>();
            pathIndex = 0;
            wait = 0;
        }

        /** Pops up 6-11 tiles from the player, preferably out of their line of sight. */
        private void reappear(CollisionMap map, Entity t) {
            double nx = 0, ny = 0;
            boolean found = false;
            for (int i = 0; i < 40 && !found; i++) {
                double ang = rnd.nextDouble() * Math.PI * 2, d = (6 + rnd.nextDouble() * 5) * GameMap.TILE;
                int c = (int) ((t.getX() + Math.cos(ang) * d) / GameMap.TILE), r = (int) ((t.getY() + Math.sin(ang) * d) / GameMap.TILE);
                if (map.isSolidTile(c, r) || map.getDoorAt(c, r) != null) continue;
                boolean visible = map.hasLineOfSight(c, r, t.getTileCol(), t.getTileRow());
                if (visible && i < 30) continue;       // first 30 tries: only spots the player can't see
                nx = c * GameMap.TILE + GameMap.TILE / 2.0;
                ny = r * GameMap.TILE + GameMap.TILE / 2.0 + 6;
                found = true;
            }
            if (!found) { phaseTimer = 2; return; }
            setPosition(nx, ny);
            hidden = false;
            state = AI.PATROL;
            path = new ArrayList<>();
            wait = 0;
            phaseTimer = 12 + rnd.nextDouble() * 14;
            if (returnHunt) { returnHunt = false; beginInvestigate(new Point(t.getTileCol(), t.getTileRow())); }   // back from the retreat: straight at you
        }

        private void pickPatrolTarget(CollisionMap map) {
            wait = 1 + rnd.nextDouble() * 2.5;
            for (int tries = 0; tries < 12; tries++) {
                int c = getTileCol() + rnd.nextInt(13) - 6, r = getTileRow() + rnd.nextInt(13) - 6;
                if (map.isSolidTile(c, r)) continue;
                List<Point> p = map.findPath(getTileCol(), getTileRow(), c, r);
                if (p.size() > 1 && p.size() < 20) { path = p; pathIndex = 1; return; }
            }
        }

        /** Walks along the current path. With breakDoors, a closed door in the way is attacked until it breaks (3 hits). */
        private boolean follow(double dt, CollisionMap map, boolean breakDoors) {
            if (pathIndex >= path.size()) { path = new ArrayList<>(); return false; }
            Point p = path.get(pathIndex);
            double tx = p.x * GameMap.TILE + GameMap.TILE / 2.0, ty = p.y * GameMap.TILE + GameMap.TILE / 2.0 + 6;
            double dx = tx - getX(), dy = ty - getY(), d = Math.hypot(dx, dy);
            if (d < 4) { pathIndex++; return true; }
            if (breakDoors) {
                WoodenDoor door = map.getDoorAt(p.x, p.y);
                if (door != null && door.isSolid() && d < GameMap.TILE * 1.45) {
                    if (!door.isBreakable()) { path = new ArrayList<>(); return false; }   // locked iron door: it can't get through
                    setFacing(Math.abs(dx) > Math.abs(dy) ? (dx < 0 ? Direction.LEFT : Direction.RIGHT) : (dy < 0 ? Direction.UP : Direction.DOWN));
                    if (doorCd > 0) return true;       // waiting between swings
                    if (atkR != null) {                // reuse the claw animation; door.hit() fires mid-swing
                        attackT = 0;
                        hitDone = false;
                        doorTarget = door;
                        attackDir = dx < 0 ? Direction.LEFT : Direction.RIGHT;
                        doorCd = 0.3;
                    } else {
                        door.hit();
                        doorCd = 0.9;
                    }
                    return true;
                }
            }
            moving = true;
            moveWithCollision(map, dx / d * getSpeed() * dt, dy / d * getSpeed() * dt);
            if (Math.abs(dx) > Math.abs(dy)) setFacing(dx < 0 ? Direction.LEFT : Direction.RIGHT);
            else setFacing(dy < 0 ? Direction.UP : Direction.DOWN);
            return true;
        }

        // ---------------------------------------------------------------- drawing

        private static synchronized void loadFrames() {
            if (framesLoaded) return;
            framesLoaded = true;
            BufferedImage atlas = readImage(ATLAS);
            if (atlas == null) return;
            BufferedImage r0 = atlas.getSubimage(0, 0, CELL, CELL), r1 = atlas.getSubimage(CELL, 0, CELL, CELL);
            BufferedImage up = atlas.getSubimage(0, CELL, CELL, CELL), fr = atlas.getSubimage(0, 2 * CELL, CELL, CELL);
            walkR = new BufferedImage[] { r0, r1 };
            walkL = new BufferedImage[] { mirror(r0), mirror(r1) };
            upF = new BufferedImage[] { up, mirror(up) };
            down = new BufferedImage[] { fr, mirror(fr) };
            BufferedImage atk = readImage(ATTACK_ATLAS);
            if (atk != null && atk.getWidth() >= ACW * ATK_FRAMES) {
                atkR = new BufferedImage[ATK_FRAMES];
                atkL = new BufferedImage[ATK_FRAMES];
                for (int i = 0; i < ATK_FRAMES; i++) {
                    atkR[i] = atk.getSubimage(i * ACW, 0, ACW, ACH);
                    atkL[i] = mirror(atkR[i]);
                }
            } else {
                System.err.println("[Monster] Missing or wrong-sized " + ATTACK_ATLAS + " - attacks will have no animation");
            }
        }

        private static BufferedImage readImage(String path) {
            try (InputStream in = Monster.class.getResourceAsStream(path)) {
                if (in == null) {
                    System.err.println("[Monster] Missing " + path + " (put it in src/assets/sprites/)");
                    return null;
                }
                return ImageIO.read(in);
            } catch (IOException e) {
                e.printStackTrace();
                return null;
            }
        }

        private static BufferedImage mirror(BufferedImage src) {
            BufferedImage img = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            g.drawImage(src, src.getWidth(), 0, -src.getWidth(), src.getHeight(), null);
            g.dispose();
            return img;
        }

        /** Soft red glow around its eyes while it is hunting. */
        private static void eyeGlow(Graphics2D g2, int x, int y, double pulse) {
            for (int i = 0; i < 4; i++) {
                int r = 5 + i * 4;
                g2.setColor(new Color(255, 30, 20, (int) ((46 - i * 10) * pulse)));
                g2.fillOval(x - r, y - r, 2 * r, 2 * r);
            }
        }

        @Override public void draw(Graphics2D g2) {
            if (visAlpha <= 0.01f) return;                          // fully faded out
            Composite old = g2.getComposite();
            if (visAlpha < 0.99f) g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, visAlpha));
            drawBody(g2);
            drawStatus(g2);
            g2.setComposite(old);
        }

        /** Stun halo + circling stars while stunned, and a small bar while the beam is on it. */
        private void drawStatus(Graphics2D g2) {
            int gx = (int) getX(), gy = (int) getY() + 8;
            if (stunT > 0) {
                double pulse = 0.6 + 0.4 * Math.sin(animClock * 6);
                g2.setColor(new Color(150, 200, 255, (int) (70 * pulse)));
                g2.fillOval(gx - 44, gy - 14, 88, 28);
                g2.setColor(new Color(190, 225, 255, 190));
                for (int i = 0; i < 3; i++) {
                    double a = animClock * 4 + i * Math.PI * 2 / 3;
                    g2.fillOval(gx + (int) (Math.cos(a) * 24) - 3, gy - 104 + (int) (Math.sin(a) * 7) - 3, 6, 6);
                }
            } else if (exposure > 0.15) {
                int w = 44;
                g2.setColor(new Color(0, 0, 0, 150));
                g2.fillRect(gx - w / 2 - 1, gy - 119, w + 2, 7);
                g2.setColor(new Color(235, 235, 255, 230));
                g2.fillRect(gx - w / 2, gy - 118, (int) (w * Math.min(1, exposure / STUN_EXPOSURE)), 5);
            }
        }

        // ---------------------------------------------------------------- scream
        /** Louder the closer it is. Sound.play runs on its own thread so the game loop never stalls. */
        private void scream(double dist) {
            screamCd = SCREAM_COOLDOWN;
            double v = 0.45 + 0.55 * Math.max(0, 1 - dist / SCREAM_RADIUS);
            Sound.play("scream", v);
        }

        private void drawBody(Graphics2D g2) {
            loadFrames();
            int gx = (int) getX(), gy = (int) getY() + 8;          // where its feet touch the floor
            boolean attacking = attackT >= 0 && atkR != null;
            boolean hunting = state == AI.CHASE && stunT <= 0;
            g2.setColor(new Color(0, 0, 0, 110));
            g2.fillOval(gx - 36, gy - 8, 72, 16);                  // shadow
            if (hunting) {
                g2.setColor(new Color(170, 20, 10, 55));           // red pool of dread under it while hunting
                g2.fillOval(gx - 46, gy - 12, 92, 24);
            }
            if (walkR == null) {                                    // atlas missing: simple placeholder blob
                g2.setColor(new Color(40, 24, 24));
                g2.fillOval(gx - 26, gy - 30, 52, 34);
                return;
            }
            double pulse = 0.75 + 0.25 * Math.sin(animClock * 11);

            if (attacking) {
                int idx = Math.min(ATK_FRAMES - 1, (int) (attackT / ATK_FT));
                boolean left = attackDir == Direction.LEFT;
                BufferedImage img = left ? atkL[idx] : atkR[idx];
                g2.drawImage(img, gx - ACW / 2, gy - ACH, null);
                int sign = left ? -1 : 1;
                eyeGlow(g2, gx + sign * (49 + ATK_DX[idx]), gy - ACH + 62 + ATK_DY[idx], 1.3);
                return;
            }

            double rate = hunting ? 9 : state == AI.INVESTIGATE ? 6 : 4.5;   // steps per second
            int step = (int) (animClock * rate);
            Direction f = getFacing();
            BufferedImage img;
            int eyeSign = 0;                                         // +1 / -1 when the face is visible (side views)
            int eyeOff = 49;
            if (!moving) {
                if (f == Direction.LEFT) { img = walkL[0]; eyeSign = -1; }
                else if (f == Direction.RIGHT) { img = walkR[0]; eyeSign = 1; }
                else if (f == Direction.UP) img = upF[0];
                else img = down[0];
            } else if (f == Direction.LEFT) {
                img = walkL[step % 2];
                eyeSign = -1;
                eyeOff = step % 2 == 0 ? 49 : 39;
            } else if (f == Direction.RIGHT) {
                img = walkR[step % 2];
                eyeSign = 1;
                eyeOff = step % 2 == 0 ? 49 : 39;
            } else if (f == Direction.UP) {
                img = upF[step % 2];                                // sways left/right as it comes along
            } else {
                img = down[step % 2];
            }
            int bob = moving ? (int) Math.round(Math.abs(Math.sin(animClock * rate * Math.PI)) * -3) : 0;
            int jx = hunting && moving ? (int) Math.round(Math.sin(animClock * 53)) : 0;   // trembling lunge while chasing
            g2.drawImage(img, gx - img.getWidth() / 2 + jx, gy - img.getHeight() + bob, null);
            if (hunting && eyeSign != 0) eyeGlow(g2, gx + eyeSign * eyeOff + jx, gy - CELL + 62 + bob, pulse);
        }
    }
}
