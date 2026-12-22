package com.betterlimits.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public final class ConfigStore {
    private final Path file;
    private volatile Settings settings = Settings.defaults();

    public ConfigStore(Path file) {
        this.file = file.toAbsolutePath();
    }

    public Settings get() {
        return settings;
    }

    public synchronized void reload() throws IOException {
        if (Files.notExists(file)) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, ConfigJson.write(Settings.defaults()), StandardOpenOption.CREATE_NEW);
        }
        settings = ConfigJson.read(Files.readString(file));
    }
}
