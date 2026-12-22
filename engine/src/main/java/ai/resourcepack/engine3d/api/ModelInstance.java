package ai.resourcepack.engine3d.api;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;

import java.util.Collection;
import java.util.Map;

/**
 * One model in the world, drawn by an item display.
 *
 * Its animation is a state machine: ask for a state and it gets there through
 * the model's transitions, waiting for a sync point where the state says to, so
 * nothing ever pops. The server always knows which frame is showing, which is
 * what lets {@link #point} say where a bone is.
 */
public interface ModelInstance {

    Model model();

    ItemDisplay display();

    Location location();

    /** Moves (and turns, by the location's yaw) the model; the client slides it there over two ticks. */
    void teleport(Location at);

    /** Asks for a state; the model gets there by its transitions. */
    void state(String state);

    /**
     * Plays a state once and goes back to the one it was in: a wave, a bark, a
     * lid that opens and shuts. A looping state goes round once. False if the
     * model has no such state. Not saved: a restart finds it in the state it
     * goes back to.
     */
    boolean play(String state);

    /** Stops the animation on the frame showing, until {@link #resume}. A state asked for meanwhile waits. Saved, on a placed model. */
    void pause();

    /** Stops the animation {@code ticks} into its state: 0 is its first frame. */
    void pause(int ticks);

    /** Carries on from the frame it was paused on. */
    void resume();

    boolean paused();

    /** The state it is in, or "a>b" while passing from a to b. */
    String state();

    /** True when it has arrived in {@code state} and is not leaving it. */
    boolean settledIn(String state);

    /** Ticks into the current state's loop. */
    long phase();

    /**
     * Where attachment point {@code name} is in the world, as the client will
     * be drawing it {@code leadTicks} from now (match it to your own entity's
     * teleport smoothing), or null if the model has no such point.
     */
    Location point(String name, int leadTicks);

    /** What {@code /3d name} called it (lower case), or null. Several models can share a name. */
    String name();

    /** Names it, for {@code #name} in commands and {@link Engine3D#named}; null takes the name away. Saved, on a placed model. */
    void name(String name);

    double scale();

    void scale(double scale);

    // ---- seats ------------------------------------------------------------------

    /** Who sits where: seat name to rider, occupied seats only. */
    Map<String, Entity> riders();

    /** Seats {@code rider} in {@code seat} (null = the free one nearest {@code rider}); false if it is taken, unknown or a plugin said no. */
    boolean mount(Entity rider, String seat);

    /** Gets {@code rider} out of whichever seat they are in, beside the model. */
    void dismount(Entity rider);

    // ---- looking ----------------------------------------------------------------

    /** Keeps looking at {@code target} (within the model's range and angles) until told otherwise. */
    void lookAt(Entity target);

    /** Looks at a fixed point. */
    void lookAt(Location at);

    /** Back to the default: the nearest player in range. */
    void lookAround();

    /** Looks straight ahead and stops looking at anything. */
    void lookAway();

    // ---- hitboxes ---------------------------------------------------------------

    /** The invisible boxes that make it clickable, one or more. Empty if it has none. */
    Collection<Entity> hitboxes();

    /** Turns its hitboxes (and solid blocks) on or off. */
    void hitbox(boolean enabled);

    /** Saved with its chunk, as a placed model is. */
    boolean persistent();

    /**
     * The mover walking this model about, when {@link Engine3D#mover} gave it
     * one that is still alive. Empty for a model that stands where it was put.
     */
    default java.util.Optional<Mover> mover() {
        return java.util.Optional.empty();
    }

    boolean valid();

    void remove();
}
