package net.fabricmc.loader.api;

import java.nio.file.Path;
import java.util.Optional;

public interface FabricLoader {
    static FabricLoader getInstance() { return () -> Path.of(System.getProperty("keycaps.testDir")); }
    Path getConfigDir();
    default boolean isModLoaded(String name) { return false; }
    default Optional<ModContainer> getModContainer(String name) { return Optional.empty(); }
}
