package net.fabricmc.fabric.api.client.keymapping.v1;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;

public final class KeyMappingHelper {
    private KeyMappingHelper() {}
    public static InputConstants.Key getBoundKeyOf(KeyMapping binding) { return binding.bound(); }
}
