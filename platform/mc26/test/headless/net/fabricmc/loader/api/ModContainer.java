package net.fabricmc.loader.api;

import net.fabricmc.loader.api.metadata.ModMetadata;

/** Keep the headless loader API together in one test classpath entry. */
public interface ModContainer {
    ModMetadata getMetadata();
}
