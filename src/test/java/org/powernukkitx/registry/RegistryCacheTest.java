package org.powernukkitx.registry;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.powernukkitx.network.NetworkConstants;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class RegistryCacheTest {

    @Test
    void acceptsCachesWithoutTheRecipePacket(@TempDir Path directory) throws IOException {
        final Path path = directory.resolve("registry-cache.bin");
        writeCache(path, null);

        final RegistryCache cache = RegistryCache.tryLoad(path);
        assertNotNull(cache);
        assertNull(cache.getRecipePktBytes());
    }

    @Test
    void stillReadsTheRecipeSectionFromOlderCaches(@TempDir Path directory) throws IOException {
        final Path path = directory.resolve("registry-cache.bin");
        final byte[] recipes = {'{', '}'};
        writeCache(path, recipes);

        final RegistryCache cache = RegistryCache.tryLoad(path);
        assertNotNull(cache);
        assertArrayEquals(recipes, cache.getRecipePktBytes());
    }

    private static void writeCache(Path path, byte[] recipes) throws IOException {
        try (var output = new DataOutputStream(Files.newOutputStream(path))) {
            output.writeBytes("PNXC");
            output.writeByte(3);
            output.writeUTF(NetworkConstants.CODEC.getMinecraftVersion());
            for (int section : new int[]{1, 2, 3, 5}) {
                output.writeByte(section);
                output.writeInt(0);
            }
            if (recipes != null) {
                output.writeByte(4);
                output.writeInt(recipes.length);
                output.write(recipes);
            }
        }
    }
}
