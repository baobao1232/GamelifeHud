package io.github.nacvark.hudengine.paper.model;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class BbModelAnimationControllerTest {
    @Test void higherPriorityClipOverridesIdleAndOneShotExpires() {
        var idle = new BbModelData.Animation("idle", 2, true, List.of());
        var attack = new BbModelData.Animation("attack", .5, false,
                List.of(new BbModelData.Keyframe(0, "rotation", "linear", "arm",
                        List.of(List.of(90d, 0d, 0d)))));
        var controller = new BbModelAnimationController();
        assertTrue(controller.play("idle", idle, 10, 0, false));
        assertTrue(controller.play("attack", attack, 10, 10, false));
        assertEquals("attack", controller.current().name());
        assertEquals(90, controller.tick(10.1).get("arm").rotation().x());
        controller.tick(10.5);
        assertFalse(controller.isPlaying());
    }

    @Test void lowerPriorityCannotInterruptAttack() {
        var clip = new BbModelData.Animation("attack", 1, false, List.of());
        var controller = new BbModelAnimationController();
        controller.play("attack", clip, 0, 10, false);
        assertFalse(controller.play("idle", clip, .1, 0, false));
        assertTrue(controller.stop(10));
        assertFalse(controller.isPlaying());
    }
}
