package us.kenny.core;

import com.mojang.blaze3d.platform.InputConstants;

/** Accessor names match the methods resolved by the optional binding adapter at startup. */
public record MultiKeyBinding(String getId, String getAction, InputConstants.Key getKey,
                              String getCategory, boolean isUnbound) {}
