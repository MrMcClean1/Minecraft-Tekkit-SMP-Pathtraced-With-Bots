package com.mrmcclean.tekkitbots.act;

import com.mrmcclean.tekkitbots.Bot;

/**
 * Something a bot is doing, run every tick until it's done or fails: walking somewhere, chopping a tree, crafting.
 * A task can run a smaller one inside it (sub). Tasks steer the body; the brain only picks which task runs.
 */
public abstract class Task {
    public enum Status { RUNNING, DONE, FAILED }

    /** How much it matters: a task only gives way to one with a higher priority (or when it ends). */
    public int priority;
    public String failure = "";
    protected Task sub;
    public static final boolean DEBUG = Boolean.getBoolean("tekkitbots.debug");
    protected int age;

    public abstract String describe();

    /** Ticks it has run. */
    public int age() { return age; }

    /** One tick of work. */
    protected abstract Status run(Bot b);

    public final Status tick(Bot b) {
        age++;
        if (sub != null) {
            Status s = sub.tick(b);
            if (s == Status.RUNNING) return Status.RUNNING;
            Task done = sub;
            sub = null;
            if (DEBUG) com.mrmcclean.tekkitbots.TekkitBots.LOG.info("[{}] {} {} after {} ticks{}", b.name, s, done.describe(), done.age, done.failure.isEmpty() ? "" : ": " + done.failure);
            Status after = subFinished(b, done, s);
            if (after != null) return after;
        }
        return run(b);
    }

    /** A sub-task ended: null carries on with run(); otherwise that's this task's result. */
    protected Status subFinished(Bot b, Task sub, Status s) {
        if (s == Status.FAILED) { failure = sub.failure.isEmpty() ? sub.describe() + " failed" : sub.failure; return Status.FAILED; }
        return null;
    }

    protected Status start(Task t) { sub = t; return Status.RUNNING; }

    protected Status fail(String why) { failure = why; return Status.FAILED; }

    public void stop(Bot b) { if (sub != null) sub.stop(b); b.nav.stop(); }

    /** Keeps going after the bot changes dimension (it's part of a trip). */
    public boolean crossesDimensions() { return sub != null && sub.crossesDimensions(); }

    /** This task, or one it is running (all the way down), is of this kind. */
    public boolean has(Class<?> kind) { return kind.isInstance(this) || sub != null && sub.has(kind); }

    /** The deepest task running, for status lines. */
    public Task leaf() { return sub == null ? this : sub.leaf(); }
}
