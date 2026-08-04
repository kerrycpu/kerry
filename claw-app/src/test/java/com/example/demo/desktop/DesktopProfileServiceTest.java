package com.example.demo.desktop;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DesktopProfileServiceTest {

    @TempDir
    Path tempDir;

    private DesktopBindService bindService;
    private DesktopProfileService profileService;

    @BeforeEach
    void setUp() {
        bindService = mock(DesktopBindService.class);
        profileService = new DesktopProfileService(bindService, new DesktopProfileStore(tempDir));
    }

    @Test
    void me_noCustomProfile_fallsBackToMaskedId() {
        when(bindService.resolveToken("tok")).thenReturn(Optional.of("abcdefghijklmnop"));

        DesktopProfileMeView view = profileService.me("tok").orElseThrow();

        assertEquals("abcd***mnop", view.wechatUserIdMasked());
        assertEquals("abcd***mnop", view.displayName());
        assertFalse(view.hasAvatar());
    }

    @Test
    void update_displayNameAndAvatar_persistsAcrossReload() throws Exception {
        when(bindService.resolveToken("tok")).thenReturn(Optional.of("user-1"));
        String pngB64 = Base64.getEncoder().encodeToString(tinyPng());

        DesktopProfileMeView updated = profileService.update(
                "tok",
                new DesktopProfileUpdateRequest("桌面用户", pngB64, null)).orElseThrow();

        assertEquals("桌面用户", updated.displayName());
        assertTrue(updated.hasAvatar());

        DesktopProfileService reloaded =
                new DesktopProfileService(bindService, new DesktopProfileStore(tempDir));
        DesktopProfileMeView again = reloaded.me("tok").orElseThrow();
        assertEquals("桌面用户", again.displayName());
        assertTrue(again.hasAvatar());
        assertTrue(reloaded.readAvatar("tok").isPresent());
    }

    @Test
    void update_blankDisplayName_throws() {
        when(bindService.resolveToken("tok")).thenReturn(Optional.of("user-1"));

        assertThrows(IllegalArgumentException.class, () ->
                profileService.update("tok", new DesktopProfileUpdateRequest("   ", null, null)));
    }

    @Test
    void update_clearAvatar_removesFile() throws Exception {
        when(bindService.resolveToken("tok")).thenReturn(Optional.of("user-1"));
        String pngB64 = Base64.getEncoder().encodeToString(tinyPng());
        profileService.update("tok", new DesktopProfileUpdateRequest("A", pngB64, null));

        DesktopProfileMeView cleared = profileService.update(
                "tok",
                new DesktopProfileUpdateRequest(null, null, true)).orElseThrow();

        assertEquals("A", cleared.displayName());
        assertFalse(cleared.hasAvatar());
        assertTrue(profileService.readAvatar("tok").isEmpty());
    }

    private static byte[] tinyPng() throws Exception {
        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
