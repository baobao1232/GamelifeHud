package com.gamelife.healthbar;

import org.bukkit.entity.Entity;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.UUID;

/** Soft-hook: no MythicMobs dependency required for a Maven build or server startup. */
final class MythicHook {
    static String idOf(Entity entity) throws ReflectiveOperationException {
        Class<?> api = Class.forName("io.lumine.mythic.bukkit.MythicBukkit");
        Object instance = api.getMethod("inst").invoke(null);
        Object manager = instance.getClass().getMethod("getMobManager").invoke(instance);
        Object found = manager.getClass().getMethod("getActiveMob", UUID.class)
                .invoke(manager, entity.getUniqueId());
        if (!(found instanceof Optional<?> option) || option.isEmpty()) return null;
        Object mob = option.get();
        Object type = mob.getClass().getMethod("getType").invoke(mob);
        Object name = type.getClass().getMethod("getInternalName").invoke(type);
        return name instanceof String id ? id : null;
    }
}
