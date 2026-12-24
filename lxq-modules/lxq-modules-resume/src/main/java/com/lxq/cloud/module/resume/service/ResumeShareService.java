package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.ResumeFile;
import com.lxq.cloud.module.resume.entity.ResumeShare;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.repository.ResumeFileRepository;
import com.lxq.cloud.module.resume.repository.ResumeShareRepository;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 个人简历公开分享链接服务：
 * 支持生成唯一分享链接、可选访问密码（BCrypt 存储）、附件预览权限开关、
 * 无状态 HMAC 解锁令牌（用于受密码保护简历的附件在线预览/下载）以及浏览计数。
 */
@Service
@RequiredArgsConstructor
public class ResumeShareService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final long UNLOCK_TOKEN_TTL_SECONDS = 7200L;
    static final int MAX_ATTEMPTS_PER_COOLDOWN = 5;
    static final long COOLDOWN_STEP_MINUTES = 5L;

    private final ResumeShareRepository resumeShareRepository;
    private final CandidateRepository candidateRepository;
    private final ResumeFileRepository resumeFileRepository;

    private final byte[] ephemeralFallbackSecret = randomSecretBytes();

    @Value("${hr.share.secret:}")
    private String hmacSecret;

    public Map<String, Object> getShareSettings(Long candidateId) {
        Optional<ResumeShare> opt = resumeShareRepository.findByCandidateId(candidateId);
        if (opt.isEmpty()) {
            return defaultSettings(candidateId);
        }
        return toSettingsMap(opt.get());
    }

    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public Map<String, Object> saveShareSettings(Long candidateId, Map<String, Object> body) {
        ResumeShare share = resumeShareRepository.findByCandidateId(candidateId)
                .orElseGet(() -> {
                    ResumeShare created = new ResumeShare();
                    created.setCandidateId(candidateId);
                    created.setShareToken(generateToken());
                    created.setEnabled(true);
                    created.setAllowAttachment(true);
                    created.setViewCount(0);
                    return created;
                });

        if (body != null) {
            if (body.containsKey("enabled")) {
                share.setEnabled(Boolean.TRUE.equals(body.get("enabled")));
            }
            if (body.containsKey("allowAttachment")) {
                share.setAllowAttachment(Boolean.TRUE.equals(body.get("allowAttachment")));
            }
            boolean regenerate = Boolean.TRUE.equals(body.get("regenerateToken"));
            if (regenerate || share.getShareToken() == null || share.getShareToken().isBlank()) {
                share.setShareToken(generateToken());
                resetCooldownState(share);
            }
            boolean clearPassword = Boolean.TRUE.equals(body.get("clearPassword"));
            if (clearPassword) {
                share.setPasswordHash(null);
                resetCooldownState(share);
            } else if (body.get("password") instanceof String rawPassword && !rawPassword.isBlank()) {
                String trimmed = rawPassword.trim();
                if (trimmed.length() < 4 || trimmed.length() > 32) {
                    throw new IllegalArgumentException("访问密码长度需在 4 到 32 位之间");
                }
                share.setPasswordHash(SecurityUtils.encryptPassword(trimmed));
                resetCooldownState(share);
            }
        }

        ResumeShare saved = resumeShareRepository.save(share);
        return toSettingsMap(saved);
    }

    /** 分享者手动解除该分享链接的密码错误冷却限制并清零失败计数。 */
    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public Map<String, Object> clearShareCooldown(Long candidateId) {
        Optional<ResumeShare> opt = resumeShareRepository.findByCandidateId(candidateId);
        if (opt.isEmpty()) {
            return defaultSettings(candidateId);
        }
        ResumeShare share = opt.get();
        resetCooldownState(share);
        ResumeShare saved = resumeShareRepository.save(share);
        return toSettingsMap(saved);
    }

    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public void revokeShare(Long candidateId) {
        resumeShareRepository.deleteByCandidateId(candidateId);
    }

    /** 公开查询分享页：若设置了访问密码仅返回脱敏摘要，不暴露简历内容。 */
    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public Map<String, Object> inspectPublicShare(String token) {
        ResumeShare share = requireActiveShare(token);
        Candidate candidate = candidateRepository.findById(share.getCandidateId())
                .orElseThrow(() -> new IllegalArgumentException("分享的简历已不存在"));
        boolean hasAttachment = resumeFileRepository.existsByCandidateId(candidate.getId());
        boolean requiresPassword = hasPassword(share);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("shareToken", share.getShareToken());
        result.put("requiresPassword", requiresPassword);
        result.put("allowAttachment", Boolean.TRUE.equals(share.getAllowAttachment()));
        result.put("hasAttachment", hasAttachment && Boolean.TRUE.equals(share.getAllowAttachment()));
        result.put("ownerHint", maskName(candidate.getName()));
        result.put("targetPosition", candidate.getTargetPosition() == null ? "" : candidate.getTargetPosition());
        appendCooldownMetadata(result, share, LocalDateTime.now());

        if (!requiresPassword) {
            share.setViewCount((share.getViewCount() == null ? 0 : share.getViewCount()) + 1);
            resumeShareRepository.save(share);
            result.put("viewCount", share.getViewCount());
            result.put("resume", toPublicResume(candidate));
        }
        return result;
    }

    /** 校验密码并解锁受密码保护的分享简历（按链接记录错误次数，每输错 5 次递进冷却 5/10/15... 分钟）。 */
    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class, noRollbackFor = ServiceException.class)
    public Map<String, Object> unlockPublicShare(String token, String password) {
        ResumeShare share = requireActiveShare(token);
        Candidate candidate = candidateRepository.findById(share.getCandidateId())
                .orElseThrow(() -> new IllegalArgumentException("分享的简历已不存在"));
        LocalDateTime now = LocalDateTime.now();
        if (hasPassword(share)) {
            long cooldownSeconds = remainingCooldownSeconds(share, now);
            if (cooldownSeconds > 0) {
                throw new ServiceException(
                        "密码尝试过于频繁，该链接冷却中（剩余 " + formatDurationText(cooldownSeconds) + "），请稍后再试或联系分享者解除限制",
                        429);
            }
            if (password == null || password.isBlank()
                    || !SecurityUtils.matchesPassword(password.trim(), share.getPasswordHash())) {
                int nextFailed = safeInt(share.getFailedAttempts()) + 1;
                share.setFailedAttempts(nextFailed);
                if (nextFailed % MAX_ATTEMPTS_PER_COOLDOWN == 0) {
                    int nextLevel = safeInt(share.getCooldownLevel()) + 1;
                    long minutes = nextLevel * COOLDOWN_STEP_MINUTES;
                    share.setCooldownLevel(nextLevel);
                    share.setCooldownUntil(now.plusMinutes(minutes));
                    resumeShareRepository.save(share);
                    throw new ServiceException(
                            "密码连续输错 " + MAX_ATTEMPTS_PER_COOLDOWN + " 次，该分享链接已冷却 " + minutes + " 分钟，请稍后再试或联系分享者解除限制",
                            429);
                }
                resumeShareRepository.save(share);
                int remaining = MAX_ATTEMPTS_PER_COOLDOWN - (nextFailed % MAX_ATTEMPTS_PER_COOLDOWN);
                throw new ServiceException("访问密码不正确，还可尝试 " + remaining + " 次", 403);
            }
            // 解锁成功：清零错误次数与冷却档位
            if (safeInt(share.getFailedAttempts()) > 0 || safeInt(share.getCooldownLevel()) > 0 || share.getCooldownUntil() != null) {
                resetCooldownState(share);
            }
        }
        share.setViewCount((share.getViewCount() == null ? 0 : share.getViewCount()) + 1);
        resumeShareRepository.save(share);

        boolean hasAttachment = resumeFileRepository.existsByCandidateId(candidate.getId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("shareToken", share.getShareToken());
        result.put("requiresPassword", false);
        result.put("allowAttachment", Boolean.TRUE.equals(share.getAllowAttachment()));
        result.put("hasAttachment", hasAttachment && Boolean.TRUE.equals(share.getAllowAttachment()));
        result.put("viewCount", share.getViewCount());
        if (hasPassword(share)) {
            result.put("unlockToken", issueUnlockToken(share));
        }
        result.put("resume", toPublicResume(candidate));
        return result;
    }

    /** 校验公开访问权限（含密码解锁令牌）后返回附件记录。 */
    public ResumeFile resolveSharedAttachment(String token, String unlockToken) {
        ResumeShare share = requireActiveShare(token);
        if (!Boolean.TRUE.equals(share.getAllowAttachment())) {
            throw new ServiceException("分享者未开放原始附件查看权限", 403);
        }
        if (hasPassword(share) && !verifyUnlockToken(share, unlockToken)) {
            throw new ServiceException("请先输入正确的访问密码解锁简历", 403);
        }
        return resumeFileRepository.findFirstByCandidateIdOrderByIdAsc(share.getCandidateId())
                .orElseThrow(() -> new IllegalArgumentException("该简历暂无原始附件"));
    }

    public Map<String, Object> toSettingsMap(ResumeShare share) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("candidateId", share.getCandidateId());
        map.put("enabled", Boolean.TRUE.equals(share.getEnabled()));
        map.put("shareToken", share.getShareToken());
        map.put("hasPassword", hasPassword(share));
        map.put("allowAttachment", Boolean.TRUE.equals(share.getAllowAttachment()));
        map.put("viewCount", share.getViewCount() == null ? 0 : share.getViewCount());
        map.put("expiresAt", share.getExpiresAt());
        map.put("updatedAt", share.getUpdatedAt());
        appendCooldownMetadata(map, share, LocalDateTime.now());
        return map;
    }

    public Map<String, Object> defaultSettings(Long candidateId) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("candidateId", candidateId);
        map.put("enabled", false);
        map.put("shareToken", null);
        map.put("hasPassword", false);
        map.put("allowAttachment", true);
        map.put("viewCount", 0);
        map.put("expiresAt", null);
        map.put("updatedAt", null);
        map.put("failedAttempts", 0);
        map.put("cooldownLevel", 0);
        map.put("cooldownUntil", null);
        map.put("cooldownSeconds", 0L);
        map.put("cooldownActive", false);
        map.put("maxAttempts", MAX_ATTEMPTS_PER_COOLDOWN);
        map.put("remainingAttempts", MAX_ATTEMPTS_PER_COOLDOWN);
        return map;
    }

    private void resetCooldownState(ResumeShare share) {
        share.setFailedAttempts(0);
        share.setCooldownLevel(0);
        share.setCooldownUntil(null);
    }

    private void appendCooldownMetadata(Map<String, Object> target, ResumeShare share, LocalDateTime now) {
        int failed = safeInt(share.getFailedAttempts());
        int level = safeInt(share.getCooldownLevel());
        long cooldownSeconds = remainingCooldownSeconds(share, now);
        boolean active = cooldownSeconds > 0;
        int mod = failed % MAX_ATTEMPTS_PER_COOLDOWN;
        int remaining = active ? 0 : (mod == 0 ? MAX_ATTEMPTS_PER_COOLDOWN : MAX_ATTEMPTS_PER_COOLDOWN - mod);
        target.put("failedAttempts", failed);
        target.put("cooldownLevel", level);
        target.put("cooldownUntil", active ? share.getCooldownUntil() : null);
        target.put("cooldownSeconds", cooldownSeconds);
        target.put("cooldownActive", active);
        target.put("maxAttempts", MAX_ATTEMPTS_PER_COOLDOWN);
        target.put("remainingAttempts", remaining);
    }

    private long remainingCooldownSeconds(ResumeShare share, LocalDateTime now) {
        LocalDateTime until = share.getCooldownUntil();
        if (until == null || !until.isAfter(now)) {
            return 0L;
        }
        long millis = Duration.between(now, until).toMillis();
        return Math.max(1L, (millis + 999L) / 1000L);
    }

    private int safeInt(Integer value) {
        return value == null ? 0 : Math.max(0, value);
    }

    private String formatDurationText(long seconds) {
        long mins = seconds / 60;
        long secs = seconds % 60;
        if (mins > 0 && secs > 0) {
            return mins + " 分 " + secs + " 秒";
        }
        if (mins > 0) {
            return mins + " 分钟";
        }
        return secs + " 秒";
    }

    private ResumeShare requireActiveShare(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("分享链接无效");
        }
        ResumeShare share = resumeShareRepository.findByShareToken(token.trim())
                .orElseThrow(() -> new IllegalArgumentException("分享链接不存在或已被撤销"));
        if (!Boolean.TRUE.equals(share.getEnabled())) {
            throw new IllegalArgumentException("该简历分享已关闭");
        }
        if (share.getExpiresAt() != null && share.getExpiresAt().isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("该简历分享链接已过期");
        }
        return share;
    }

    private boolean hasPassword(ResumeShare share) {
        return share.getPasswordHash() != null && !share.getPasswordHash().isBlank();
    }

    private Map<String, Object> toPublicResume(Candidate c) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", c.getId());
        map.put("name", c.getName());
        map.put("phone", c.getPhone());
        map.put("email", c.getEmail());
        map.put("gender", c.getGender());
        map.put("age", c.getAge());
        map.put("school", c.getSchool());
        map.put("education", c.getEducation());
        map.put("fullTime", c.getFullTime());
        map.put("doubleFirstClass", c.getDoubleFirstClass());
        map.put("workYears", c.getWorkYears());
        map.put("targetPosition", c.getTargetPosition());
        map.put("positionCategory", c.getPositionCategory());
        map.put("techStack", c.getTechStack());
        map.put("workExperience", c.getWorkExperience());
        map.put("projectExperience", c.getProjectExperience());
        map.put("rawText", c.getRawText());
        map.put("updatedAt", c.getUpdatedAt());
        return map;
    }

    private String maskName(String name) {
        if (name == null || name.isBlank()) {
            return "匿名";
        }
        String trimmed = name.trim();
        if (trimmed.length() == 1) {
            return trimmed + "*";
        }
        return trimmed.charAt(0) + "*".repeat(Math.min(3, trimmed.length() - 1));
    }

    private String generateToken() {
        byte[] bytes = new byte[24];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String issueUnlockToken(ResumeShare share) {
        long expires = Instant.now().getEpochSecond() + UNLOCK_TOKEN_TTL_SECONDS;
        String payload = share.getShareToken() + "." + expires;
        String sig = hmac(payload + "." + share.getPasswordHash());
        return expires + "." + sig;
    }

    private boolean verifyUnlockToken(ResumeShare share, String unlockToken) {
        if (unlockToken == null || unlockToken.isBlank()) {
            return false;
        }
        int dot = unlockToken.indexOf('.');
        if (dot <= 0 || dot >= unlockToken.length() - 1) {
            return false;
        }
        long expires;
        try {
            expires = Long.parseLong(unlockToken.substring(0, dot));
        } catch (NumberFormatException e) {
            return false;
        }
        if (expires < Instant.now().getEpochSecond()) {
            return false;
        }
        String expected = hmac(share.getShareToken() + "." + expires + "." + share.getPasswordHash());
        String actual = unlockToken.substring(dot + 1);
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] randomSecretBytes() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return bytes;
    }

    private String hmac(String message) {
        try {
            byte[] keyBytes = (hmacSecret != null && !hmacSecret.isBlank())
                    ? hmacSecret.trim().getBytes(StandardCharsets.UTF_8)
                    : ephemeralFallbackSecret;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keyBytes, "HmacSHA256"));
            byte[] digest = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC 计算失败", e);
        }
    }
}
