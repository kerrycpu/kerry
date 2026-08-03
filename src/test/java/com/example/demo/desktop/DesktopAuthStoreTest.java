package com.example.demo.desktop;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DesktopAuthStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void put_persistsAcrossReload() {
        Path file = tempDir.resolve("tokens.json");
        DesktopAuthStore store = new DesktopAuthStore(file);
        store.put("tok-1", "wx-user-a");

        DesktopAuthStore reloaded = new DesktopAuthStore(file);
        assertEquals("wx-user-a", reloaded.resolve("tok-1").orElseThrow());
    }

    @Test
    void revoke_removesFromDisk() {
        Path file = tempDir.resolve("tokens.json");
        DesktopAuthStore store = new DesktopAuthStore(file);
        store.put("tok-1", "wx-user-a");
        store.revoke("tok-1");

        DesktopAuthStore reloaded = new DesktopAuthStore(file);
        assertTrue(reloaded.resolve("tok-1").isEmpty());
    }
}
