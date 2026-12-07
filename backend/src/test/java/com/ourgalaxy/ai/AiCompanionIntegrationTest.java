package com.ourgalaxy.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ourgalaxy.ai.client.CompanionModelClient;
import com.ourgalaxy.ai.client.ModelCompletion;
import com.ourgalaxy.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Transactional
class AiCompanionIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AiRecordMapper aiRecordMapper;

    @MockBean
    private CompanionModelClient modelClient;

    @Test
    void shouldKeepCompanionPrivateAndEvolveProfileWithVersionHistory() throws Exception {
        String owner = registerAndLogin("ai-owner");
        String partner = registerAndLogin("ai-partner");
        createSpace(owner, "AI 测试宇宙");
        joinSpace(partner, createInvitation(owner));

        MvcResult ownerCompanion = mockMvc.perform(get("/api/ai/companion")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profile.version").value(1))
                .andExpect(jsonPath("$.data.conversation.messages.length()").value(0))
                .andExpect(jsonPath("$.data.conversation.partner.nickname").value("ai-partner"))
                .andReturn();
        long ownerProfileId = readData(ownerCompanion).path("profile").path("id").asLong();
        assertTrue(ownerProfileId > 0, ownerCompanion.getResponse().getContentAsString());

        MvcResult partnerCompanion = mockMvc.perform(get("/api/ai/companion")
                        .header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profile.version").value(1))
                .andExpect(jsonPath("$.data.conversation.messages.length()").value(0))
                .andReturn();
        assertNotEquals(ownerProfileId, readData(partnerCompanion).path("profile").path("id").asLong());

        String manualProfile = """
                # 我的 AI 伴侣

                ## 性格
                温柔、直接，喜欢科幻电影

                ## 动态记忆
                """;
        mockMvc.perform(put("/api/ai/profile")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("content", manualProfile, "version", 1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2));

        mockMvc.perform(put("/api/ai/profile")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("content", "旧版本", "version", 1))))
                .andExpect(status().isConflict());

        when(modelClient.complete(anyList())).thenReturn(new ModelCompletion(
                """
                {"reply":"好呀，我记住了。","memory":{"shouldSave":true,"entry":"喜欢在雨天喝热可可"}}
                """,
                42,
                "stop"
        ));

        mockMvc.perform(post("/api/ai/conversation/messages")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("content", "请记住我喜欢在雨天喝热可可"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.assistantMessage.content").value("好呀，我记住了。"))
                .andExpect(jsonPath("$.data.profileUpdated").value(true))
                .andExpect(jsonPath("$.data.profileVersion").value(3));

        MvcResult updatedCompanion = mockMvc.perform(get("/api/ai/companion")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profile.version").value(3))
                .andExpect(jsonPath("$.data.conversation.messages.length()").value(2))
                .andReturn();
        assertTrue(readData(updatedCompanion).path("profile").path("content").asText().contains("喜欢在雨天喝热可可"));

        MvcResult privatePartnerCompanion = mockMvc.perform(get("/api/ai/companion")
                        .header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversation.messages.length()").value(0))
                .andReturn();
        assertTrue(readData(privatePartnerCompanion).path("profile").path("content").asText().contains("ai-partner"));
        assertTrue(!readData(privatePartnerCompanion).path("profile").path("content").asText().contains("热可可"));

        List<AiRecord> records = aiRecordMapper.selectList(null);
        assertEquals(1, records.size());
        assertEquals("SUCCESS", records.get(0).getStatus());
        assertEquals("deepseek", records.get(0).getProvider());
        assertEquals(42, records.get(0).getTokenUsage());

        mockMvc.perform(post("/api/ai/conversation/reset")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages.length()").value(0));

        mockMvc.perform(post("/api/ai/profile/revisions/{version}/restore", 2)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(4))
                .andExpect(jsonPath("$.data.content").value(manualProfile.strip()));
    }

    @Test
    void shouldInjectRealSharedMemoriesIntoModelPrompt() throws Exception {
        String owner = registerAndLogin("ai-memory-owner");
        String partner = registerAndLogin("ai-memory-partner");
        createSpace(owner, "AI 回忆测试宇宙");
        joinSpace(partner, createInvitation(owner));

        mockMvc.perform(post("/api/memories")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "title", "第一次一起看海",
                                "content", "那天傍晚我们在海边等到日落，浪很大。",
                                "eventDate", "2026-05-20",
                                "locationName", "东海岸",
                                "starType", "CLASSIC",
                                "tags", List.of("旅行", "海"),
                                "mediaFileIds", List.of()
                        ))))
                .andExpect(status().isOk());

        MvcResult companion = mockMvc.perform(get("/api/ai/companion")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversation.sharedMemoryCount").value(1))
                .andReturn();

        ArgumentCaptor<List> promptCaptor = ArgumentCaptor.forClass(List.class);
        when(modelClient.complete(promptCaptor.capture())).thenReturn(new ModelCompletion(
                "{\"reply\":\"我记得那天我们在海边等到日落。\",\"memory\":{\"shouldSave\":false,\"entry\":\"\"}}",
                30,
                "stop"
        ));

        mockMvc.perform(post("/api/ai/conversation/messages")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("content", "还记得我们第一次看海吗"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.assistantMessage.content").value("我记得那天我们在海边等到日落。"));

        String prompt = objectMapper.writeValueAsString(promptCaptor.getValue());
        assertTrue(prompt.contains("shared_memories"), prompt);
        assertTrue(prompt.contains("第一次一起看海"), prompt);
        assertTrue(prompt.contains("东海岸"), prompt);
        assertTrue(prompt.contains("旅行"), prompt);
        assertTrue(prompt.contains("那天傍晚我们在海边等到日落"), prompt);
        assertTrue(companion.getResponse().getContentAsString().contains("sharedMemoryCount"));
    }

    @Test
    void shouldRequireSpaceAndRecordProviderFailuresWithoutLeakingDetails() throws Exception {
        String user = registerAndLogin("ai-no-space");
        mockMvc.perform(get("/api/ai/companion")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isNotFound());

        createSpace(user, "AI 错误测试宇宙");
        when(modelClient.complete(anyList())).thenThrow(
                new BusinessException(HttpStatus.BAD_GATEWAY, "AI 服务暂时不可用")
        );

        mockMvc.perform(post("/api/ai/conversation/messages")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("content", "你好"))))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("AI 服务暂时不可用"));

        List<AiRecord> records = aiRecordMapper.selectList(null);
        assertEquals(1, records.size());
        assertEquals("FAILED", records.get(0).getStatus());
        assertEquals("AI 服务暂时不可用", records.get(0).getErrorMessage());
    }

    private String registerAndLogin(String prefix) throws Exception {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "email", email,
                                "password", "TestPassword123!",
                                "nickname", prefix
                        ))))
                .andExpect(status().isOk());
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "email", email,
                                "password", "TestPassword123!"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        return readData(result).path("token").asText();
    }

    private long createSpace(String token, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/spaces")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("name", name))))
                .andExpect(status().isOk())
                .andReturn();
        return readData(result).path("id").asLong();
    }

    private String createInvitation(String token) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/spaces/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn();
        return readData(result).path("code").asText();
    }

    private void joinSpace(String token, String code) throws Exception {
        mockMvc.perform(post("/api/spaces/join")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("code", code))))
                .andExpect(status().isOk());
    }

    private JsonNode readData(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsByteArray()).path("data");
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }
}
