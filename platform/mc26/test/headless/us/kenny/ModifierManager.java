package us.kenny;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.List;
import java.util.Map;

/** Headless Multi Key Bindings fixture. The existing Spare binding requires V + F19. */
public final class ModifierManager {
    private ModifierManager() {}

    public static Map<String, List<InputConstants.Key>> getAllModifiers() {
        return Map.of("Spare", List.of(InputConstants.getKey("key.keyboard.v")));
    }
}
