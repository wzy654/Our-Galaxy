package com.ourgalaxy.capsule;

import com.ourgalaxy.common.result.ApiResponse;
import com.ourgalaxy.common.security.JwtPrincipal;
import com.ourgalaxy.memory.dto.MemoryVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/capsules")
@RequiredArgsConstructor
public class CapsuleController {
    private final CapsuleService service;

    @GetMapping
    public ApiResponse<CapsuleView.Mailbox> list(@AuthenticationPrincipal JwtPrincipal user) {
        return ApiResponse.success(service.list(user.userId()));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<CapsuleView> seal(@AuthenticationPrincipal JwtPrincipal user,
                                         @Valid @RequestBody CapsuleRequest letter) {
        return ApiResponse.success(service.seal(user.userId(), letter, List.of()));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<CapsuleView> sealWithPhotos(@AuthenticationPrincipal JwtPrincipal user,
            @Valid @RequestPart("letter") CapsuleRequest letter,
            @RequestPart(value = "photos", required = false) List<MultipartFile> photos) {
        return ApiResponse.success(service.seal(user.userId(), letter, photos == null ? List.of() : photos));
    }

    @GetMapping("/{id}")
    public ApiResponse<CapsuleView.Detail> detail(@AuthenticationPrincipal JwtPrincipal user, @PathVariable Long id) {
        return ApiResponse.success(service.detail(user.userId(), id));
    }

    public record ShareRequest(
            @AssertTrue(message = "请确认将信件分享至共同回忆") boolean confirmSharing,
            @NotNull @Min(-840) @Max(840) Integer utcOffsetMinutes
    ) {}

    @PostMapping("/{id}/memory")
    public ApiResponse<MemoryVO> share(@AuthenticationPrincipal JwtPrincipal user, @PathVariable Long id,
                                       @Valid @RequestBody ShareRequest request) {
        return ApiResponse.success(service.share(user.userId(), id, request.utcOffsetMinutes()));
    }

    @PostMapping("/{id}/open")
    public ApiResponse<CapsuleView.Detail> open(@AuthenticationPrincipal JwtPrincipal user, @PathVariable Long id) {
        return ApiResponse.success(service.open(user.userId(), id));
    }
}
