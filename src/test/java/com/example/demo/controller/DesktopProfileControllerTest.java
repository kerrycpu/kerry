package com.example.demo.controller;

import com.example.demo.desktop.DesktopProfileMeView;
import com.example.demo.desktop.DesktopProfileService;
import com.example.demo.desktop.DesktopProfileUpdateRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class DesktopProfileControllerTest {

    @Mock
    private DesktopProfileService profileService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new DesktopProfileController(profileService)).build();
    }

    @Test
    void update_valid_returnsMeView() throws Exception {
        when(profileService.update(eq("good"), any(DesktopProfileUpdateRequest.class)))
                .thenReturn(Optional.of(new DesktopProfileMeView("abcd***mnop", "小明", false)));

        mockMvc.perform(post("/api/desktop/profile")
                        .header("Authorization", "Bearer good")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"小明\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("小明"));
    }

    @Test
    void update_badName_returns400() throws Exception {
        when(profileService.update(eq("good"), any(DesktopProfileUpdateRequest.class)))
                .thenThrow(new IllegalArgumentException("显示名不能为空"));

        mockMvc.perform(post("/api/desktop/profile")
                        .header("Authorization", "Bearer good")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("显示名不能为空"));
    }

    @Test
    void avatar_returnsJpeg() throws Exception {
        byte[] bytes = new byte[] {1, 2, 3};
        when(profileService.readAvatar("good"))
                .thenReturn(Optional.of(new DesktopProfileService.AvatarPayload(bytes, "image/jpeg")));

        mockMvc.perform(get("/api/desktop/profile/avatar").header("Authorization", "Bearer good"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(content().bytes(bytes));
    }

    @Test
    void avatar_missing_returns404() throws Exception {
        when(profileService.readAvatar("good")).thenReturn(Optional.empty());
        when(profileService.me("good")).thenReturn(Optional.of(
                new DesktopProfileMeView("a***", "a***", false)));

        mockMvc.perform(get("/api/desktop/profile/avatar").header("Authorization", "Bearer good"))
                .andExpect(status().isNotFound());
    }
}
