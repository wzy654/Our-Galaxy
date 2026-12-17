package com.ourgalaxy.file;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.ourgalaxy.capsule.Capsule;
import com.ourgalaxy.capsule.CapsuleMapper;
import com.ourgalaxy.common.exception.BusinessException;
import com.ourgalaxy.file.dto.FileVO;
import com.ourgalaxy.space.SpaceService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Service
public class FileService {

    private final CapsuleMapper capsuleMapper;
    private final FileMapper fileMapper;
    private final LocalStorageService localStorageService;
    private final SpaceService spaceService;

    public FileService(FileMapper fileMapper, LocalStorageService localStorageService,
                       SpaceService spaceService, CapsuleMapper capsuleMapper) {
        this.capsuleMapper = capsuleMapper;
        this.fileMapper = fileMapper;
        this.localStorageService = localStorageService;
        this.spaceService = spaceService;
    }

    @Transactional
    public FileVO upload(Long userId, MultipartFile multipartFile) {
        Long coupleId = spaceService.currentCoupleId(userId);
        spaceService.requireMember(userId, coupleId);
        return saveImage(userId, coupleId, null, "MEMORY", multipartFile);
    }

    @Transactional
    public FileVO uploadAvatar(Long userId, MultipartFile multipartFile) {
        return saveImage(userId, null, null, "AVATAR", multipartFile);
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void attachToCapsule(Capsule capsule, MultipartFile photo) {
        saveImage(capsule.getCreatorId(), capsule.getCoupleId(), capsule.getId(), "CAPSULE", photo);
    }

    private FileVO saveImage(Long userId, Long coupleId, Long capsuleId, String purpose, MultipartFile multipartFile) {
        LocalStorageService.StoredFile storedFile = coupleId == null
                ? localStorageService.storePersonal(multipartFile, userId)
                : localStorageService.store(multipartFile, coupleId);
        return registerImage(userId, coupleId, capsuleId, purpose, multipartFile.getOriginalFilename(), storedFile);
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Long copyCapsulePhoto(Long userId, Long capsuleId, Long fileId) {
        FileObject photo = getAuthorizedFile(userId, fileId).file();
        if (!"CAPSULE".equals(photo.getPurpose()) || !capsuleId.equals(photo.getCapsuleId())) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "随信照片不存在");
        }
        return registerImage(userId, photo.getCoupleId(), null, "MEMORY", photo.getOriginalName(),
                localStorageService.copyPhoto(photo)).id();
    }

    private FileVO registerImage(Long userId, Long coupleId, Long capsuleId, String purpose,
                                 String filename, LocalStorageService.StoredFile storedFile) {
        // 任意一张图失败，随事务清理本次已写入的所有原图。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) localStorageService.deleteQuietly(storedFile.storageKey());
            }
        });
        FileObject file = new FileObject();
        file.setCoupleId(coupleId);
        file.setUploaderId(userId);
        file.setCapsuleId(capsuleId);
        file.setPurpose(purpose);
        file.setStorageProvider("LOCAL");
        file.setStorageKey(storedFile.storageKey());
        file.setOriginalName(safeOriginalName(filename));
        file.setMimeType(storedFile.mimeType());
        file.setSizeBytes(storedFile.sizeBytes());
        file.setChecksumSha256(storedFile.checksumSha256());
        file.setWidth(storedFile.width());
        file.setHeight(storedFile.height());

        fileMapper.insert(file);
        return toVO(file);
    }

    public AuthorizedFile getAuthorizedFile(Long userId, Long fileId) {
        FileObject file = fileMapper.selectOne(Wrappers.<FileObject>lambdaQuery()
                .eq(FileObject::getId, fileId));
        if (file == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "文件不存在或无权访问");
        }
        if ("AVATAR".equals(file.getPurpose())) {
            if (!userId.equals(file.getUploaderId())) {
                throw new BusinessException(HttpStatus.NOT_FOUND, "文件不存在或无权访问");
            }
        } else {
            Long coupleId = spaceService.currentCoupleId(userId);
            spaceService.requireMember(userId, coupleId);
            if (!coupleId.equals(file.getCoupleId())) {
                throw new BusinessException(HttpStatus.NOT_FOUND, "文件不存在或无权访问");
            }
            if ("CAPSULE".equals(file.getPurpose())) {
                Capsule capsule = capsuleMapper.forPhoto(file.getCapsuleId(), coupleId);
                if (capsule == null || !capsule.readable(userId, LocalDateTime.now(ZoneOffset.UTC))) {
                    throw new BusinessException(HttpStatus.NOT_FOUND, "文件不存在或无权访问");
                }
            }
        }
        return new AuthorizedFile(file, localStorageService.load(file.getStorageKey()));
    }

    public Path thumbnail(Long userId, Long fileId, int size) {
        AuthorizedFile authorized = getAuthorizedFile(userId, fileId);
        return localStorageService.thumbnail(authorized.path(), size);
    }

    public FileObject requireFile(Long coupleId, Long fileId) {
        FileObject file = fileMapper.selectOne(Wrappers.<FileObject>lambdaQuery()
                .eq(FileObject::getId, fileId)
                .eq(FileObject::getCoupleId, coupleId)
                .eq(FileObject::getPurpose, "MEMORY"));
        if (file == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "图片不存在或不属于当前空间");
        }
        return file;
    }

    public FileObject requireAvatar(Long userId, Long fileId) {
        FileObject file = fileMapper.selectOne(Wrappers.<FileObject>lambdaQuery()
                .eq(FileObject::getId, fileId)
                .eq(FileObject::getUploaderId, userId)
                .eq(FileObject::getPurpose, "AVATAR")
                .isNull(FileObject::getCoupleId));
        if (file == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "头像不存在或不属于当前用户");
        }
        return file;
    }

    public FileVO toVO(FileObject file) {
        return new FileVO(
                file.getId(),
                file.getOriginalName(),
                file.getMimeType(),
                file.getSizeBytes(),
                file.getWidth(),
                file.getHeight(),
                "/api/files/" + file.getId()
        );
    }

    private String safeOriginalName(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            return "image";
        }
        String name = originalName.replace("\\", "/");
        name = name.substring(name.lastIndexOf('/') + 1);
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    public record AuthorizedFile(FileObject file, Path path) {
    }
}
