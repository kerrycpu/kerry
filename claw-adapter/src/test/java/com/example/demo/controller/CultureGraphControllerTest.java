package com.example.demo.controller;

import com.example.demo.desktop.DesktopBindService;
import com.example.demo.service.culture.CultureEdge;
import com.example.demo.service.culture.CultureGraphNotFoundException;
import com.example.demo.service.culture.CultureGraphService;
import com.example.demo.service.culture.CultureGraphUnavailableException;
import com.example.demo.service.culture.CultureGraphView;
import com.example.demo.service.culture.CultureNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CultureGraphControllerTest {

    @Mock
    private DesktopBindService bindService;
    @Mock
    private CultureGraphService graph;

    private MockMvc mockMvc;
    private CultureGraphView worldView;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
                new CultureGraphController(bindService, graph)).build();
        when(bindService.resolveToken("desktop-token")).thenReturn(Optional.of("user-1"));
        worldView = new CultureGraphView(
                null,
                List.of(new CultureGraphView.Breadcrumb(null, "世界")),
                List.of(new CultureGraphView.ViewNode(
                        "zhonghua", "中国", "sphere", 105.0, 35.0, true, false)),
                List.of(new CultureGraphView.ViewEdge(
                        "zhonghua",
                        "japan",
                        List.of(new CultureEdge(
                                1, "huaxia", "japan", "汉字", 400, 900, "5–9 世纪",
                                "certain", "中国大百科全书·汉字", "https://www.zgbk.com/",
                                null, null)))));
    }

    @Test
    void worldView_requiresBearerAndReturnsRolledUpEdge() throws Exception {
        when(graph.view(null, null, null)).thenReturn(worldView);

        mockMvc.perform(get("/api/desktop/culture-graph"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/desktop/culture-graph")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer desktop-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parent").value(nullValue()))
                .andExpect(jsonPath("$.breadcrumbs[0].displayName").value("世界"))
                .andExpect(jsonPath("$.nodes[0].id").value("zhonghua"))
                .andExpect(jsonPath("$.nodes[0].displayName").value("中国"))
                .andExpect(jsonPath("$.nodes[0].kind").value("sphere"))
                .andExpect(jsonPath("$.nodes[0].hasChildren").value(true))
                .andExpect(jsonPath("$.nodes[0].external").value(false))
                .andExpect(jsonPath("$.edges[0].fromId").value("zhonghua"))
                .andExpect(jsonPath("$.edges[0].toId").value("japan"))
                .andExpect(jsonPath("$.edges[0].memberCount").value(1))
                .andExpect(jsonPath("$.edges[0].members[0].id").value(1))
                .andExpect(jsonPath("$.edges[0].members[0].medium").value("汉字"))
                .andExpect(jsonPath("$.edges[0].members[0].timeLabel").value("5–9 世纪"))
                .andExpect(jsonPath("$.edges[0].members[0].confidence").value("certain"))
                .andExpect(jsonPath("$.edges[0].members[0].sourceTitle").value("中国大百科全书·汉字"))
                .andExpect(jsonPath("$.edges[0].members[0].sourceUrl").value("https://www.zgbk.com/"));
    }

    @Test
    void emptyParentId_isTreatedAsWorld() throws Exception {
        when(graph.view(null, null, null)).thenReturn(worldView);

        mockMvc.perform(get("/api/desktop/culture-graph")
                        .param("parentId", "")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer desktop-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nodes[0].id").value("zhonghua"));
    }

    @Test
    void chinaView_includesParentPayload() throws Exception {
        CultureNode parent = new CultureNode(
                "zhonghua", null, "sphere", "中华文明", "中国",
                null, null, null, 105.0, 35.0);
        when(graph.view("zhonghua", null, null)).thenReturn(new CultureGraphView(
                parent,
                List.of(
                        new CultureGraphView.Breadcrumb(null, "世界"),
                        new CultureGraphView.Breadcrumb("zhonghua", "中国")),
                List.of(),
                List.of()));

        mockMvc.perform(get("/api/desktop/culture-graph")
                        .param("parentId", "zhonghua")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer desktop-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parent.id").value("zhonghua"))
                .andExpect(jsonPath("$.parent.name").value("中华文明"))
                .andExpect(jsonPath("$.parent.displayName").value("中国"));
    }

    @Test
    void unknownParent_returnsNotFoundAndMalformedBearerReturnsUnauthorized() throws Exception {
        when(graph.view("missing", null, null)).thenThrow(new CultureGraphNotFoundException("missing"));

        mockMvc.perform(get("/api/desktop/culture-graph").param("parentId", "missing")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer desktop-token"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/desktop/culture-graph")
                        .header(HttpHeaders.AUTHORIZATION, "Token desktop-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unavailableGraph_returns503() throws Exception {
        when(graph.view(null, null, null)).thenThrow(new CultureGraphUnavailableException("down"));

        mockMvc.perform(get("/api/desktop/culture-graph")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer desktop-token"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("图谱暂不可用"));
    }
}
