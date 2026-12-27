package io.github.nacvark.hudengine.paper.model;

import java.util.Map;
import java.util.Objects;

/** Per-entity animation state machine; render adapters sample its local poses each tick. */
public final class BbModelAnimationController {
    public record Playback(String name, BbModelData.Animation animation, double startedAt,
                           int priority, long sequence) {}
    private Playback current;
    private long sequence;

    public synchronized boolean play(String name, BbModelData.Animation animation,
                                     double nowSeconds, int priority, boolean force) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(animation, "animation");
        if (!force && current != null && current.priority() > priority) return false;
        current = new Playback(name, animation, nowSeconds, priority, ++sequence);
        return true;
    }

    /** Samples active clip; one-shot clips clear themselves when their duration expires. */
    public synchronized Map<String, BbModelAnimationSampler.BonePose> tick(double nowSeconds) {
        if (current == null) return Map.of();
        double elapsed = Math.max(0, nowSeconds - current.startedAt());
        BbModelData.Animation animation = current.animation();
        if (!animation.loop() && animation.length() > 0 && elapsed >= animation.length()) {
            current = null;
            return Map.of();
        }
        return BbModelAnimationSampler.sample(animation, elapsed);
    }

    public synchronized boolean stop(int minimumPriority) {
        if (current == null || current.priority() > minimumPriority) return false;
        current = null;
        return true;
    }

    public synchronized Playback current() { return current; }
    public synchronized boolean isPlaying() { return current != null; }
}
