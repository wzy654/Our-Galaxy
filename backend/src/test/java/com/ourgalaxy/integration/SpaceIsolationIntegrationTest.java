package com.ourgalaxy.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Transactional
class SpaceIsolationIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldRejectCrossSpaceMemoryAndFileAccessAndRevokeLogoutToken() throws Exception {
        String ownerA = registerAndLogin("owner-a");
        String partnerA = registerAndLogin("partner-a");
        String ownerB = registerAndLogin("owner-b");
        String userC = registerAndLogin("user-c");

        long spaceA = createSpace(ownerA, "我们的宇宙 A");
        String invitationA = createInvitation(ownerA);
        MvcResult repeatedInvitation = mockMvc.perform(post("/api/spaces/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals(invitationA, readData(repeatedInvitation).path("code").asText());
        long joinedSpaceA = joinSpace(partnerA, invitationA);
        assertEquals(spaceA, joinedSpaceA);

        long spaceB = createSpace(ownerB, "我们的宇宙 B");
        String invitationB = createInvitation(ownerB);
        assertEquals(spaceB, joinSpace(userC, invitationB));

        MockMultipartFile image = pngImage();
        MvcResult uploadResult = mockMvc.perform(multipart("/api/files")
                        .file(image)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mimeType").value("image/png"))
                .andReturn();
        long fileA = readData(uploadResult).path("id").asLong();

        long memoryA = createMemory(ownerA, "只属于 A 的回忆", fileA);

        mockMvc.perform(get("/api/memories/stars").header(HttpHeaders.AUTHORIZATION, bearer(partnerA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(memoryA))
                .andExpect(jsonPath("$.data[0].coverFileId").value(fileA))
                .andExpect(jsonPath("$.data[0].mediaCount").value(1))
                .andExpect(jsonPath("$.data[0].content").doesNotExist())
                .andExpect(jsonPath("$.data[0].media").doesNotExist());
        for (int size : List.of(256, 512, 256)) {
            byte[] preview = mockMvc.perform(get("/api/files/{id}/thumbnail", fileA)
                            .param("size", Integer.toString(size))
                            .header(HttpHeaders.AUTHORIZATION, bearer(partnerA)))
                    .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
                    .andReturn().getResponse().getContentAsByteArray();
            BufferedImage thumb = ImageIO.read(new java.io.ByteArrayInputStream(preview));
            assertEquals(size, thumb.getWidth());
            assertEquals(size, thumb.getHeight());
        }
        mockMvc.perform(get("/api/files/{id}/thumbnail", fileA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/files/{id}/thumbnail", fileA).param("size", "4096")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/memories/{id}", memoryA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/memories/{id}", memoryA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(memoryRequest("越权修改", null))))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/memories/{id}", memoryA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/files/{id}", fileA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/memories")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(memoryRequest("不能引用 A 的图片", fileA))))
                .andExpect(status().isBadRequest());

        MvcResult listResult = mockMvc.perform(get("/api/memories")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerB)))
                .andExpect(status().isOk())
                .andReturn();
        assertFalse(containsMemoryId(listResult, memoryA));

        mockMvc.perform(get("/api/memories/{id}", memoryA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(partnerA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.media[0].file.id").value(fileA));
        mockMvc.perform(get("/api/files/{id}", fileA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));

        mockMvc.perform(put("/api/memories/{id}", memoryA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(memoryRequest("A 的回忆（已更新）", fileA, 1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.media.length()").value(1))
                .andExpect(jsonPath("$.data.tags.length()").value(2));
        mockMvc.perform(put("/api/memories/{id}", memoryA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(memoryRequestWithoutAssociations("A 的回忆（已更新）"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.media.length()").value(0))
                .andExpect(jsonPath("$.data.tags.length()").value(0));
        mockMvc.perform(put("/api/memories/{id}", memoryA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(memoryRequest("A 的回忆（已更新）", fileA, 3))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.media.length()").value(1))
                .andExpect(jsonPath("$.data.tags.length()").value(2));

        mockMvc.perform(delete("/api/memories/{id}", memoryA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/memories/{id}", memoryA)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isNotFound());
        listResult = mockMvc.perform(get("/api/memories")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isOk())
                .andReturn();
        assertFalse(containsMemoryId(listResult, memoryA));

        mockMvc.perform(post("/api/spaces/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/spaces/join")
                        .header(HttpHeaders.AUTHORIZATION, bearer(registerAndLogin("late-joiner")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("code", invitationA))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRotateRefreshTokensAndRevokeReuse() throws Exception {
        String email = register("refresh-user");
        JsonNode initialSession = login(email);
        String initialAccess = initialSession.path("token").asText();
        String initialRefresh = initialSession.path("refreshToken").asText();
        assertTrue(initialRefresh.length() > 30);

        MvcResult refreshResult = mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", initialRefresh))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshExpiresAt").isNotEmpty())
                .andReturn();
        JsonNode renewedSession = readData(refreshResult);
        String renewedAccess = renewedSession.path("token").asText();
        String renewedRefresh = renewedSession.path("refreshToken").asText();
        assertNotEquals(initialAccess, renewedAccess);
        assertNotEquals(initialRefresh, renewedRefresh);

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(renewedAccess)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(email));

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", initialRefresh))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", renewedRefresh))))
                .andExpect(status().isUnauthorized());

        JsonNode loggedInAgain = login(email);
        String latestAccess = loggedInAgain.path("token").asText();
        String latestRefresh = loggedInAgain.path("refreshToken").asText();
        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(latestAccess))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", latestRefresh))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", latestRefresh))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(latestAccess)))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldOnlyFindVisibleMemoriesAndEarlierAnniversaries() throws Exception {
        String owner = registerAndLogin("archive");
        String outsider = registerAndLogin("outside");
        createSpace(owner, "相册");
        createSpace(outsider, "其他");
        createMemory(outsider, "其他空间", null);
        long id = createMemory(owner, "第一次看海", null);
        mockMvc.perform(get("/api/memories/stars").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].mediaCount").value(0))
                .andExpect(jsonPath("$.data[0].coverFileId").doesNotExist());
        for (String keyword : List.of("看海", "一段只属于", "地球", "测试", "2026-11")) {
            mockMvc.perform(get("/api/memories/search").param("keyword", keyword)
                            .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.length()").value(1))
                    .andExpect(jsonPath("$.data[0]").value(id));
        }
        mockMvc.perform(get("/api/memories/overview").param("date", "2027-11-25")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(1))
                .andExpect(jsonPath("$.data.onThisDay[0].id").value(id));
        mockMvc.perform(get("/api/memories/overview").param("date", "invalid")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/memories/search").param("keyword", " ")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isBadRequest());
        for (String date : List.of("2026-11-25", "2027-11-26", "2025-11-25")) {
            mockMvc.perform(get("/api/memories/overview").param("date", date)
                            .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.onThisDay").isEmpty());
        }
        mockMvc.perform(delete("/api/memories/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk());
        for (String url : List.of("/api/memories/stars", "/api/memories/search?keyword=2026")) {
            mockMvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data").isEmpty());
        }
    }

    @Test
    void shouldPersistGalaxyPositionAndRejectInvalidPosition() throws Exception {
        String owner = registerAndLogin("position-owner");
        createSpace(owner, "位置测试宇宙");
        long memoryId = createMemory(owner, "可拖动的回忆", null);

        // 先改标题，再用坐标接口保存位置，验证坐标保存不会回写其它字段。
        mockMvc.perform(put("/api/memories/{id}", memoryId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "contentVersion", 1,
                                "title", "改名后的回忆",
                                "content", "内容保持不变",
                                "eventDate", "2026-05-20",
                                "locationName", "东海岸",
                                "starType", "CLASSIC",
                                "tags", List.of("旅行"),
                                "mediaFileIds", List.of()
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("改名后的回忆"));

        mockMvc.perform(patch("/api/memories/{id}/position", memoryId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "positionX", 12.3456,
                                "positionY", -3.25,
                                "positionZ", 1.5
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.positionX").value(12.3456))
                .andExpect(jsonPath("$.data.positionY").value(-3.25))
                .andExpect(jsonPath("$.data.positionZ").value(1.5));

        mockMvc.perform(get("/api/memories/{id}", memoryId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.positionX").value(12.3456))
                .andExpect(jsonPath("$.data.positionY").value(-3.25))
                .andExpect(jsonPath("$.data.positionZ").value(1.5))
                // 坐标保存只写坐标三列，标题等字段保持不变。
                .andExpect(jsonPath("$.data.title").value("改名后的回忆"))
                .andExpect(jsonPath("$.data.content").value("内容保持不变"))
                .andExpect(jsonPath("$.data.locationName").value("东海岸"));

        Map<String, Object> edit = new HashMap<>(memoryRequestWithoutAssociations("新标题"));
        edit.put("content", "");
        edit.put("positionX", 0);
        edit.put("positionY", 0);
        edit.put("positionZ", 0);
        mockMvc.perform(put("/api/memories/{id}", memoryId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(edit)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contentVersion").value(3));
        mockMvc.perform(put("/api/memories/{id}", memoryId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(memoryRequest("过期草稿", null, 2))))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/memories/{id}", memoryId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("新标题"))
                .andExpect(jsonPath("$.data.positionX").value(12.3456))
                .andExpect(jsonPath("$.data.content").doesNotExist())
                .andExpect(jsonPath("$.data.locationName").doesNotExist())
                .andExpect(jsonPath("$.data.tags").isEmpty());

        mockMvc.perform(patch("/api/memories/{id}/position", memoryId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("positionX", 12.3456))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/memories/{id}/position", memoryId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "positionX", 25,
                                "positionY", -3.25,
                                "positionZ", 1.5
                        ))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldManageOwnerOnlyAvatarAndProfileWithoutRequiringSpace() throws Exception {
        String user = registerAndLogin("avatar-user");
        String otherUser = registerAndLogin("avatar-other");
        MockMultipartFile image = pngImage();

        MvcResult avatarResult = mockMvc.perform(multipart("/api/files/avatar")
                        .file(image)
                        .header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mimeType").value("image/png"))
                .andReturn();
        long avatarId = readData(avatarResult).path("id").asLong();

        mockMvc.perform(get("/api/files/{id}", avatarId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG));
        mockMvc.perform(get("/api/files/{id}", avatarId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(otherUser)))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "nickname", "新的昵称",
                                "avatarFileId", avatarId
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("新的昵称"))
                .andExpect(jsonPath("$.data.avatarFileId").value(avatarId));
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("新的昵称"))
                .andExpect(jsonPath("$.data.avatarFileId").value(avatarId));

        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "nickname", "   ",
                                "avatarFileId", avatarId
                        ))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(otherUser))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "nickname", "不能使用他人头像",
                                "avatarFileId", avatarId
                        ))))
                .andExpect(status().isBadRequest());

        createSpace(user, "头像用户的空间");
        mockMvc.perform(post("/api/memories")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(memoryRequest("头像不能作为回忆图片", avatarId))))
                .andExpect(status().isBadRequest());

        MvcResult memoryFileResult = mockMvc.perform(multipart("/api/files")
                        .file(pngImage())
                        .header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andReturn();
        long memoryFileId = readData(memoryFileResult).path("id").asLong();
        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "nickname", "新的昵称",
                                "avatarFileId", memoryFileId
                        ))))
                .andExpect(status().isBadRequest());

        Map<String, Object> clearAvatarRequest = new HashMap<>();
        clearAvatarRequest.put("nickname", "新的昵称");
        clearAvatarRequest.put("avatarFileId", null);
        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(clearAvatarRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatarFileId").doesNotExist());
        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatarFileId").doesNotExist());
    }

    private String registerAndLogin(String prefix) throws Exception {
        return login(register(prefix)).path("token").asText();
    }

    private JsonNode login(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", "TestPassword123!"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = readData(result);
        assertTrue(data.path("token").asText().startsWith("eyJ"));
        return data;
    }

    @Test
    void shouldUpdateAnniversaryDateOnlyForMembersOfTheSameSpace() throws Exception {
        String ownerA = registerAndLogin("anniv-owner-a");
        String partnerA = registerAndLogin("anniv-partner-a");
        String outsider = registerAndLogin("anniv-outsider");

        long spaceB = createSpace(outsider, "纪念日宇宙 B");

        // 创建时带上纪念日
        MvcResult created = mockMvc.perform(post("/api/spaces")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "name", "纪念日宇宙 A",
                                "anniversaryDate", "2024-05-20",
                                "description", "初始介绍"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.anniversaryDate").value("2024-05-20"))
                .andReturn();
        long spaceId = readData(created).path("id").asLong();

        String invitationA = createInvitation(ownerA);
        assertEquals(spaceId, joinSpace(partnerA, invitationA));

        // 所有者可以修改纪念日
        mockMvc.perform(put("/api/spaces/{id}", spaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "name", "新的宇宙名",
                                "anniversaryDate", "2023-11-11",
                                "description", "新的介绍"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("新的宇宙名"))
                .andExpect(jsonPath("$.data.anniversaryDate").value("2023-11-11"))
                .andExpect(jsonPath("$.data.description").value("新的介绍"));

        // 修改已持久化
        mockMvc.perform(get("/api/spaces/current")
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.anniversaryDate").value("2023-11-11"));

        // 伴侣成员同样可以修改（纪念日属于两人共同的信息）
        mockMvc.perform(put("/api/spaces/{id}", spaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(partnerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "name", "新的宇宙名",
                                "anniversaryDate", "2022-02-02",
                                "description", ""
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.anniversaryDate").value("2022-02-02"));

        // 传入 null 可以清除纪念日
        Map<String, Object> clearPayload = new HashMap<>();
        clearPayload.put("name", "新的宇宙名");
        clearPayload.put("anniversaryDate", null);
        clearPayload.put("description", "");
        mockMvc.perform(put("/api/spaces/{id}", spaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(clearPayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.anniversaryDate").doesNotExist());

        mockMvc.perform(get("/api/spaces/current").header(HttpHeaders.AUTHORIZATION, bearer(ownerA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.anniversaryDate").doesNotExist())
                .andExpect(jsonPath("$.data.description").doesNotExist());

        // 非成员无法修改他人空间
        mockMvc.perform(put("/api/spaces/{id}", spaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(outsider))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "name", "恶意改名",
                                "anniversaryDate", "2020-01-01",
                                "description", ""
                        ))))
                .andExpect(status().isNotFound());

        // 不能修改不存在的空间
        mockMvc.perform(put("/api/spaces/{id}", spaceB + 100000)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "name", "不存在的宇宙",
                                "anniversaryDate", "2020-01-01",
                                "description", ""
                        ))))
                .andExpect(status().isNotFound());

        // 空名称被拒绝
        mockMvc.perform(put("/api/spaces/{id}", spaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "name", "",
                                "anniversaryDate", "2020-01-01",
                                "description", ""
                        ))))
                .andExpect(status().isBadRequest());

        // 未来日期被拒绝
        mockMvc.perform(put("/api/spaces/{id}", spaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "name", "新的宇宙名",
                                "anniversaryDate", "2099-01-01",
                                "description", ""
                        ))))
                .andExpect(status().isBadRequest());

        // 未登录无法修改
        mockMvc.perform(put("/api/spaces/{id}", spaceId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "name", "新的宇宙名",
                                "anniversaryDate", "2020-01-01",
                                "description", ""
                        ))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRevokePendingInvitationBeforePartnerJoins() throws Exception {
        String owner = registerAndLogin("revoke2-owner");
        String partner = registerAndLogin("revoke2-partner");

        createSpace(owner, "可撤销的空间 2");
        String code = createInvitation(owner);

        // 所有者作废邀请码
        mockMvc.perform(delete("/api/spaces/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk());

        // 作废后无法加入
        mockMvc.perform(post("/api/spaces/join")
                        .header(HttpHeaders.AUTHORIZATION, bearer(partner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("code", code))))
                .andExpect(status().isBadRequest());

        // 没有可作废的邀请码时返回 404
        mockMvc.perform(delete("/api/spaces/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isNotFound());

        // 作废后可以重新生成一个新码
        MvcResult regenerated = mockMvc.perform(post("/api/spaces/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn();
        String newCode = readData(regenerated).path("code").asText();
        org.junit.jupiter.api.Assertions.assertNotEquals(code, newCode);

        // 新码可用
        mockMvc.perform(post("/api/spaces/join")
                        .header(HttpHeaders.AUTHORIZATION, bearer(partner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("code", newCode))))
                .andExpect(status().isOk());
    }

    @Test
    void shouldReturnStableExpiryTimeForTheSameInvitation() throws Exception {
        String owner = registerAndLogin("expiry-owner");
        createSpace(owner, "有效期稳定的空间");

        MvcResult first = mockMvc.perform(post("/api/spaces/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andReturn();
        MvcResult second = mockMvc.perform(post("/api/spaces/invitations")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andReturn();

        assertEquals(
                readData(first).path("expiresAt").asText(),
                readData(second).path("expiresAt").asText()
        );
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void shouldNotDeadlockWhenJoiningAndInvitingConcurrently() throws Exception {
        // 两个请求在独立线程中鉴权，测试账号和空间必须已提交。
        for (int round = 0; round < 3; round++) {
            String ownerEmail = register("race-owner-" + round);
            String joinerEmail = register("race-joiner-" + round);
            String owner = login(ownerEmail).path("token").asText();
            String joiner = login(joinerEmail).path("token").asText();
            long spaceId = createSpace(owner, "并发空间 " + round);
            String code = createInvitation(owner);
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<Long> join = pool.submit(() -> {
                    start.await();
                    return joinSpace(joiner, code);
                });
                Future<MvcResult> invite = pool.submit(() -> {
                    start.await();
                    return mockMvc.perform(post("/api/spaces/invitations")
                            .header(HttpHeaders.AUTHORIZATION, bearer(owner))).andReturn();
                });
                start.countDown();
                assertEquals(spaceId, join.get(15, TimeUnit.SECONDS));
                MvcResult result = invite.get(15, TimeUnit.SECONDS);
                if (result.getResponse().getStatus() == 200) {
                    assertEquals(code, readData(result).path("code").asText());
                } else {
                    assertEquals(409, result.getResponse().getStatus());
                }
                mockMvc.perform(get("/api/spaces/current").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data.memberCount").value(2));
                mockMvc.perform(post("/api/spaces/invitations").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                        .andExpect(status().isConflict());
            } finally {
                pool.shutdownNow();
                pool.awaitTermination(5, TimeUnit.SECONDS);
                jdbc.update("DELETE FROM couple_invitation WHERE couple_id = ?", spaceId);
                jdbc.update("DELETE FROM couple_member WHERE couple_id = ?", spaceId);
                jdbc.update("DELETE FROM couple_space WHERE id = ?", spaceId);
                jdbc.update("DELETE FROM `user` WHERE email IN (?, ?)", ownerEmail, joinerEmail);
            }
        }
    }

    private Map<String, String> letter(String recipient) {
        return Map.of("title", "未来见", "content", "只有收件人能看到", "recipient", recipient,
                "openAt", "2099-04-17T06:30:00Z");
    }

    private void makeDue(long id) {
        jdbc.update("UPDATE capsule SET open_at=UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE id=?", id);
        sqlSession.clearCache();
    }

    @Autowired
    private org.apache.ibatis.session.SqlSession sqlSession;

    @Test
    void protectsSealedLettersAndPhotosEvenFromDirectRequests() throws Exception {
        String author = registerAndLogin("capsule-author");
        String partner = registerAndLogin("capsule-partner");
        String outsider = registerAndLogin("capsule-other");
        createSpace(author, "时光");
        createSpace(outsider, "别处");
        joinSpace(partner, createInvitation(author));

        MockMultipartFile letter = new MockMultipartFile("letter", "letter.json", "application/json",
                objectMapper.writeValueAsBytes(letter("PARTNER")));
        MockMultipartFile photo = new MockMultipartFile("photos", "photo.png", "image/png", pngImage().getBytes());
        MvcResult sealed = mockMvc.perform(multipart("/api/capsules").file(letter).file(photo)
                        .header(HttpHeaders.AUTHORIZATION, bearer(author)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").doesNotExist())
                .andExpect(jsonPath("$.data.recipient").value(false))
                .andExpect(jsonPath("$.data.openAt").value("2099-04-17T06:30:00Z")).andReturn();
        long id = readData(sealed).path("id").asLong();
        Long file = jdbc.queryForObject("SELECT id FROM file_object WHERE capsule_id=?", Long.class, id);

        for (String token : List.of(author, partner)) {
            mockMvc.perform(get("/api/capsules").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].id").value(id))
                    .andExpect(jsonPath("$.data.items[0].content").doesNotExist());
            mockMvc.perform(get("/api/capsules/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").doesNotExist())
                    .andExpect(jsonPath("$.data.photoIds").doesNotExist());
            assertPhotoUnavailable(file, token);
        }
        mockMvc.perform(post("/api/capsules/{id}/open", id).header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/memories").header(HttpHeaders.AUTHORIZATION, bearer(author))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(memoryRequest("回忆", file))))
                .andExpect(status().isBadRequest());
        makeDue(id);
        assertPhotoUnavailable(file, partner);
        mockMvc.perform(get("/api/capsules/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").doesNotExist());
        for (String token : List.of(author, outsider)) {
            mockMvc.perform(post("/api/capsules/{id}/open", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isNotFound());
        }
        mockMvc.perform(post("/api/capsules/{id}/open", id).header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").value("只有收件人能看到"))
                .andExpect(jsonPath("$.data.photoIds[0]").value(file));
        for (String path : List.of("/api/files/{id}", "/api/files/{id}/thumbnail")) {
            mockMvc.perform(get(path, file).header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                    .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG));
        }
        assertPhotoUnavailable(file, outsider);
        assertPhotoUnavailable(file, author);
        mockMvc.perform(get("/api/capsules/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(author)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").doesNotExist());
        mockMvc.perform(get("/api/capsules/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(outsider)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/capsules").header(HttpHeaders.AUTHORIZATION, bearer(outsider)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
    }

    private void assertPhotoUnavailable(Long file, String token) throws Exception {
        for (String path : List.of("/api/files/{id}", "/api/files/{id}/thumbnail")) {
            mockMvc.perform(get(path, file).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void keepsSelfLettersPrivateAndRecordsOnlyTheFirstSharedOpening() throws Exception {
        String owner = registerAndLogin("letter-owner");
        String partner = registerAndLogin("letter-partner");
        createSpace(owner, "时光");
        mockMvc.perform(post("/api/capsules").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(letter("PARTNER"))))
                .andExpect(status().isConflict());
        Map<String, String> invalid = new HashMap<>(letter("SELF"));
        invalid.put("openAt", "2000-01-01T00:00:00Z");
        mockMvc.perform(post("/api/capsules").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(invalid)))
                .andExpect(status().isBadRequest());
        joinSpace(partner, createInvitation(owner));
        long self = seal(owner, "SELF");
        makeDue(self);
        mockMvc.perform(get("/api/capsules").header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
        mockMvc.perform(get("/api/capsules/{id}", self).header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/capsules/{id}/open", self).header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/capsules/{id}/open", self).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").value("只有收件人能看到"));

        long shared = seal(owner, "BOTH");
        makeDue(shared);
        JsonNode first = readData(mockMvc.perform(post("/api/capsules/{id}/open", shared)
                        .header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.capsule.openedById").isNumber())
                .andExpect(jsonPath("$.data.capsule.openedAt").isString()).andReturn());
        JsonNode again = readData(mockMvc.perform(post("/api/capsules/{id}/open", shared)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(first, again);
        mockMvc.perform(get("/api/capsules/{id}", shared).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").value("只有收件人能看到"));
    }

    @Test
    void jointOpeningNeedsTwoDifferentMembersAfterTheDeadline() throws Exception {
        String owner = registerAndLogin("joint-owner");
        String partner = registerAndLogin("joint-partner");
        createSpace(owner, "时光");
        Map<String, Object> request = new HashMap<>(letter("BOTH"));
        request.put("jointOpening", true);
        mockMvc.perform(post("/api/capsules").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isConflict());
        joinSpace(partner, createInvitation(owner));
        request.put("recipient", "SELF");
        mockMvc.perform(post("/api/capsules").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isBadRequest());
        request.put("recipient", "BOTH");
        long id = readData(mockMvc.perform(multipart("/api/capsules")
                        .file(new MockMultipartFile("letter", "letter.json", "application/json", objectMapper.writeValueAsBytes(request)))
                        .file(new MockMultipartFile("photos", "photo.png", "image/png", pngImage().getBytes()))
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.jointOpening").value(true))
                .andReturn()).path("id").asLong();
        Long file = jdbc.queryForObject("SELECT id FROM file_object WHERE capsule_id=?", Long.class, id);
        mockMvc.perform(post("/api/capsules/{id}/open", id).header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isConflict());
        makeDue(id);
        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(post("/api/capsules/{id}/open", id).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.capsule.waitingForPartner").value(true))
                    .andExpect(jsonPath("$.data.content").doesNotExist()).andExpect(jsonPath("$.data.photoIds").doesNotExist());
        }
        assertPhotoUnavailable(file, owner);
        assertPhotoUnavailable(file, partner);
        mockMvc.perform(get("/api/capsules").header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(jsonPath("$.data.items[0].confirmedById").isNumber())
                .andExpect(jsonPath("$.data.items[0].waitingForPartner").value(false));
        mockMvc.perform(post("/api/capsules/{id}/open", id).header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").value("只有收件人能看到"));
        mockMvc.perform(get("/api/capsules/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(jsonPath("$.data.capsule.waitingForPartner").value(false))
                .andExpect(jsonPath("$.data.photoIds[0]").value(file));
    }

    @Test
    void repliesRequireReadableMailAndPreserveTheAudience() throws Exception {
        String owner = registerAndLogin("reply-owner");
        String partner = registerAndLogin("reply-partner");
        String outsider = registerAndLogin("reply-else");
        createSpace(owner, "时光");
        createSpace(outsider, "别处");
        joinSpace(partner, createInvitation(owner));
        long id = seal(owner, "PARTNER");
        makeDue(id);
        sendReply(partner, id, "PARTNER").andExpect(status().isNotFound());
        mockMvc.perform(post("/api/capsules/{id}/open", id).header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isOk());
        sendReply(owner, id, "PARTNER").andExpect(status().isNotFound());
        sendReply(outsider, id, "SELF").andExpect(status().isNotFound());
        sendReply(partner, id, "BOTH").andExpect(status().isBadRequest());
        long reply = readData(sendReply(partner, id, "PARTNER").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.replyToId").value(id)).andReturn()).path("id").asLong();
        mockMvc.perform(get("/api/capsules/{id}", reply).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(jsonPath("$.data.capsule.replyToId").value(id))
                .andExpect(jsonPath("$.data.content").doesNotExist());
        makeDue(reply);
        mockMvc.perform(post("/api/capsules/{id}/open", reply).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(jsonPath("$.data.content").value("回信正文"));
        long self = seal(owner, "SELF");
        makeDue(self);
        mockMvc.perform(post("/api/capsules/{id}/open", self).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk());
        sendReply(owner, self, "PARTNER").andExpect(status().isBadRequest());
        sendReply(owner, self, "SELF").andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions sendReply(String token, long id, String recipient)
            throws Exception {
        Map<String, Object> request = new HashMap<>(letter(recipient));
        request.put("replyToId", id);
        request.put("content", "回信正文");
        return mockMvc.perform(post("/api/capsules").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(request)));
    }

    @Test
    void sharingCopiesPhotosOnceWithoutChangingThePrivateLetter() throws Exception {
        String owner = registerAndLogin("share-owner");
        String partner = registerAndLogin("share-partner");
        String outsider = registerAndLogin("share-other");
        createSpace(owner, "星图");
        createSpace(outsider, "别处");
        joinSpace(partner, createInvitation(owner));
        long id = readData(mockMvc.perform(multipart("/api/capsules")
                        .file(new MockMultipartFile("letter", "letter.json", "application/json", objectMapper.writeValueAsBytes(letter("SELF"))))
                        .file(new MockMultipartFile("photos", "photo.png", "image/png", pngImage().getBytes()))
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk()).andReturn()).path("id").asLong();
        makeDue(id);
        share(owner, id, true).andExpect(status().isConflict());
        JsonNode opened = readData(mockMvc.perform(post("/api/capsules/{id}/open", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))).andExpect(status().isOk()).andReturn());
        long original = opened.path("photoIds").get(0).asLong();
        share(partner, id, true).andExpect(status().isNotFound());
        share(outsider, id, true).andExpect(status().isNotFound());
        share(owner, id, false).andExpect(status().isBadRequest());
        String day = java.time.Instant.parse(opened.path("capsule").path("openedAt").asText())
                .atOffset(java.time.ZoneOffset.ofHours(8)).toLocalDate().toString();
        JsonNode result = readData(share(owner, id, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eventDate").value(day))
                .andExpect(jsonPath("$.data.tags[0]").value("时间胶囊"))
                .andExpect(jsonPath("$.data.content").value("只有收件人能看到")).andReturn());
        long memoryId = result.path("id").asLong();
        long copy = result.path("media").get(0).path("fileId").asLong();
        assertNotEquals(original, copy);
        share(owner, id, true).andExpect(jsonPath("$.data.id").value(memoryId));
        mockMvc.perform(get("/api/files/{id}", copy).header(HttpHeaders.AUTHORIZATION, bearer(partner)))
                .andExpect(status().isOk()).andExpect(content().bytes(pngImage().getBytes()));
        assertPhotoUnavailable(original, partner);
        assertPhotoUnavailable(copy, outsider);
        mockMvc.perform(get("/api/capsules/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(jsonPath("$.data.memoryId").value(memoryId));
        mockMvc.perform(delete("/api/memories/{id}", memoryId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/capsules/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(jsonPath("$.data.memoryId").doesNotExist())
                .andExpect(jsonPath("$.data.photoIds[0]").value(original));
    }

    private org.springframework.test.web.servlet.ResultActions share(String token, long id, boolean confirm)
            throws Exception {
        return mockMvc.perform(post("/api/capsules/{id}/memory", id).header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(Map.of("confirmSharing", confirm, "utcOffsetMinutes", 480))));
    }

    private long seal(String token, String recipient) throws Exception {
        return readData(mockMvc.perform(post("/api/capsules").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(letter(recipient))))
                .andExpect(status().isOk()).andReturn()).path("id").asLong();
    }

    private String register(String prefix) throws Exception {
        String email = prefix + "-" + UUID.randomUUID() + "@example.com";
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of(
                                "email", email,
                                "password", "TestPassword123!",
                                "nickname", prefix
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(email));
        return email;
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

    private long joinSpace(String token, String code) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/spaces/join")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(Map.of("code", code))))
                .andExpect(status().isOk())
                .andReturn();
        return readData(result).path("id").asLong();
    }

    @Test
    void exposesOnlyOwnSpaceGeographyAndAllowsClearingCoordinates() throws Exception {
        String owner = registerAndLogin("trip-owner");
        String other = registerAndLogin("trip-other");
        createSpace(owner, "旅行");
        createSpace(other, "另一个空间");
        Map<String, Object> request = new HashMap<>(memoryRequest("出发", null));
        request.put("latitude", 0);
        mockMvc.perform(post("/api/memories").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isBadRequest());
        request.put("longitude", 181);
        mockMvc.perform(post("/api/memories").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isBadRequest());
        request.put("longitude", -179.1234567);
        long id = readData(mockMvc.perform(post("/api/memories").header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(request)))
                .andExpect(status().isOk()).andReturn()).path("id").asLong();
        mockMvc.perform(get("/api/memories/stars").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].latitude").value(0.0))
                .andExpect(jsonPath("$.data[0].longitude").value(-179.1234567))
                .andExpect(jsonPath("$.data[0].content").doesNotExist());
        mockMvc.perform(get("/api/memories/stars").header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        mockMvc.perform(put("/api/memories/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(memoryRequest("出发", null))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/memories/stars").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(jsonPath("$.data[0].id").value(id))
                .andExpect(jsonPath("$.data[0].latitude").isEmpty()).andExpect(jsonPath("$.data[0].longitude").isEmpty());
    }

    private long createMemory(String token, String title, Long fileId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/memories")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsBytes(memoryRequest(title, fileId))))
                .andExpect(status().isOk())
                .andReturn();
        return readData(result).path("id").asLong();
    }

    private Map<String, Object> memoryRequest(String title, Long fileId) {
        return memoryRequest(title, fileId, 1);
    }

    private Map<String, Object> memoryRequest(String title, Long fileId, int version) {
        return Map.of(
                "contentVersion", version,
                "title", title,
                "content", "一段只属于两个人的回忆",
                "eventDate", "2026-11-25",
                "locationName", "地球",
                "starType", "CLASSIC",
                "tags", List.of("测试", "回忆"),
                "mediaFileIds", fileId == null ? List.of() : List.of(fileId)
        );
    }

    private Map<String, Object> memoryRequestWithoutAssociations(String title) {
        return Map.of(
                "contentVersion", 2,
                "title", title,
                "content", "一段只属于两个人的回忆",
                "eventDate", "2026-11-25",
                "starType", "CLASSIC",
                "tags", List.of(),
                "mediaFileIds", List.of()
        );
    }

    private MockMultipartFile pngImage() throws Exception {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0xFF3366);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "png", output));
        return new MockMultipartFile("file", "test.png", "image/png", output.toByteArray());
    }

    private JsonNode readData(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private boolean containsMemoryId(MvcResult result, long memoryId) throws Exception {
        JsonNode data = readData(result);
        for (JsonNode memory : data) {
            if (memory.path("id").asLong() == memoryId) {
                return true;
            }
        }
        return false;
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }
}
