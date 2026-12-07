package com.ourgalaxy.ai;

import com.ourgalaxy.ai.dto.AiConversationVO;
import com.ourgalaxy.ai.dto.AiProfileVO;
import com.ourgalaxy.ai.dto.CompanionVO;
import com.ourgalaxy.ai.dto.SendMessageRequest;
import com.ourgalaxy.ai.dto.SendMessageResponse;
import com.ourgalaxy.ai.dto.UpdateProfileRequest;
import com.ourgalaxy.common.result.ApiResponse;
import com.ourgalaxy.common.security.JwtPrincipal;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai")
public class AiController {

    private final AiService aiService;

    public AiController(AiService aiService) {
        this.aiService = aiService;
    }

    @GetMapping("/companion")
    public ApiResponse<CompanionVO> companion(@AuthenticationPrincipal JwtPrincipal principal) {
        return ApiResponse.success(aiService.getCompanion(principal.userId()));
    }

    @PostMapping("/conversation/messages")
    public ApiResponse<SendMessageResponse> sendMessage(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody SendMessageRequest request
    ) {
        return ApiResponse.success(aiService.sendMessage(principal.userId(), request));
    }

    @PutMapping("/profile")
    public ApiResponse<AiProfileVO> updateProfile(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody UpdateProfileRequest request
    ) {
        return ApiResponse.success(aiService.updateProfile(principal.userId(), request));
    }

    @PostMapping("/profile/revisions/{version}/restore")
    public ApiResponse<AiProfileVO> restoreRevision(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable int version
    ) {
        return ApiResponse.success(aiService.restoreRevision(principal.userId(), version));
    }

    @PostMapping("/conversation/reset")
    public ApiResponse<AiConversationVO> resetConversation(@AuthenticationPrincipal JwtPrincipal principal) {
        return ApiResponse.success(aiService.resetConversation(principal.userId()));
    }
}
