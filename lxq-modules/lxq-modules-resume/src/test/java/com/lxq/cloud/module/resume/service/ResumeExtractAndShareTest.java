package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.ResumeFile;
import com.lxq.cloud.module.resume.entity.ResumeShare;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.repository.ResumeFileRepository;
import com.lxq.cloud.module.resume.repository.ResumeShareRepository;
import com.lxq.common.core.exception.ServiceException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ResumeExtractAndShareTest {

    private ResumeExtractService extractService;
    private ResumeShareRepository shareRepository;
    private CandidateRepository candidateRepository;
    private ResumeFileRepository fileRepository;
    private ResumeShareService shareService;

    @BeforeEach
    void setUp() {
        AiService mockAi = mock(AiService.class);
        when(mockAi.isMock()).thenReturn(true);
        extractService = new ResumeExtractService(mockAi);

        shareRepository = mock(ResumeShareRepository.class);
        candidateRepository = mock(CandidateRepository.class);
        fileRepository = mock(ResumeFileRepository.class);
        shareService = new ResumeShareService(shareRepository, candidateRepository, fileRepository);
        ReflectionTestUtils.setField(shareService, "hmacSecret", "unit-test-resume-secret");
    }

    @Test
    void heuristicParseMatchesStructuredAttachmentFidelity() {
        String sample = """
                张明远
                男 | 28岁 | 5年工作经验 | 138-0013-8000 | zhangmy@example.com
                求职意向：Java高级开发工程师

                教育背景
                浙江大学  计算机科学与技术  本科  全日制  2017.09-2021.06

                专业技能
                熟练掌握 Java、Spring Boot、Spring Cloud、MySQL、Redis、Kafka、Docker、Vue3

                工作经历
                2021.07 - 至今  星云科技有限公司  Java高级开发工程师
                - 负责核心交易中台架构演进，峰值 QPS 提升 3 倍。
                - 主导 Redis 缓存一致性与分布式事务治理。

                项目经历
                智慧能源管理平台（核心后端负责人） 2024.01 - 2025.12
                - 基于 Spring Cloud + Kafka 构建实时遥测链路，日处理消息 2 亿条。
                - 将报表查询延迟由 1.8s 优化至 180ms。
                """;

        Map<String, Object> parsed = extractService.extractStructured(sample);
        Candidate candidate = new Candidate();
        extractService.applyToCandidate(candidate, parsed, true);

        assertEquals("张明远", candidate.getName());
        assertEquals("13800138000", candidate.getPhone());
        assertEquals("zhangmy@example.com", candidate.getEmail());
        assertEquals("Java高级开发工程师", candidate.getTargetPosition());
        assertEquals("男", candidate.getGender());
        assertEquals(28, candidate.getAge());
        assertEquals(5, candidate.getWorkYears());
        assertEquals("浙江大学", candidate.getSchool());
        assertEquals("本科", candidate.getEducation());
        assertEquals(Boolean.TRUE, candidate.getFullTime());
        assertEquals(Boolean.TRUE, candidate.getDoubleFirstClass());
        assertTrue(candidate.getTechStack().contains("Spring Boot"));
        assertTrue(candidate.getTechStack().contains("Kafka"));
        assertTrue(candidate.getWorkExperience().contains("星云科技有限公司"));
        assertTrue(candidate.getWorkExperience().contains("峰值 QPS 提升 3 倍"));
        assertTrue(candidate.getProjectExperience().contains("智慧能源管理平台"));
        assertTrue(candidate.getProjectExperience().contains("180ms"));
    }

    @Test
    void shareLinkPasswordProtectionAndAttachmentUnlockLifecycle() {
        Candidate candidate = new Candidate();
        candidate.setId(42L);
        candidate.setName("张明远");
        candidate.setPhone("13800138000");
        candidate.setEmail("zhangmy@example.com");
        candidate.setTargetPosition("Java高级开发工程师");
        candidate.setWorkExperience("星云科技 Java高级开发");

        ResumeFile file = new ResumeFile();
        file.setId(7L);
        file.setCandidateId(42L);
        file.setFileName("resume.pdf");
        file.setFilePath("/tmp/resume.pdf");
        file.setFileType("pdf");

        final ResumeShare[] stored = new ResumeShare[1];
        when(shareRepository.findByCandidateId(42L)).thenAnswer(inv -> Optional.ofNullable(stored[0]));
        when(shareRepository.save(any(ResumeShare.class))).thenAnswer(inv -> {
            ResumeShare s = inv.getArgument(0);
            if (s.getId() == null) s.setId(1L);
            stored[0] = s;
            return s;
        });
        when(shareRepository.findByShareToken(any())).thenAnswer(inv -> {
            String tok = inv.getArgument(0);
            return stored[0] != null && tok.equals(stored[0].getShareToken())
                    ? Optional.of(stored[0]) : Optional.empty();
        });
        when(candidateRepository.findById(42L)).thenReturn(Optional.of(candidate));
        when(fileRepository.existsByCandidateId(42L)).thenReturn(true);
        when(fileRepository.findFirstByCandidateIdOrderByIdAsc(42L)).thenReturn(Optional.of(file));

        // 1. 保存带密码的分享设置
        Map<String, Object> body = new HashMap<>();
        body.put("enabled", true);
        body.put("allowAttachment", true);
        body.put("password", "pass2026");
        Map<String, Object> settings = shareService.saveShareSettings(42L, body);

        assertEquals(true, settings.get("enabled"));
        assertEquals(true, settings.get("hasPassword"));
        String token = (String) settings.get("shareToken");
        assertNotNull(token);
        assertTrue(token.length() >= 20);

        // 2. 公开 inspect 不泄露简历内容，要求输入密码
        Map<String, Object> locked = shareService.inspectPublicShare(token);
        assertEquals(true, locked.get("requiresPassword"));
        assertEquals("张**", locked.get("ownerHint"));
        assertNull(locked.get("resume"));

        // 3. 错误密码被拒
        ServiceException wrongPwd = assertThrows(ServiceException.class,
                () -> shareService.unlockPublicShare(token, "wrong-pwd"));
        assertEquals(403, wrongPwd.getCode());

        // 4. 未带解锁令牌访问附件被拒
        assertThrows(ServiceException.class, () -> shareService.resolveSharedAttachment(token, null));

        // 5. 正确密码解锁并返回有效 unlockToken
        Map<String, Object> unlocked = shareService.unlockPublicShare(token, "pass2026");
        assertEquals(false, unlocked.get("requiresPassword"));
        assertNotNull(unlocked.get("resume"));
        String unlockToken = (String) unlocked.get("unlockToken");
        assertNotNull(unlockToken);
        assertEquals("resume.pdf", shareService.resolveSharedAttachment(token, unlockToken).getFileName());

        // 6. 清除密码后可直接 inspect 查看简历与附件
        Map<String, Object> clearBody = new HashMap<>();
        clearBody.put("enabled", true);
        clearBody.put("clearPassword", true);
        shareService.saveShareSettings(42L, clearBody);

        Map<String, Object> openView = shareService.inspectPublicShare(token);
        assertEquals(false, openView.get("requiresPassword"));
        assertNotNull(openView.get("resume"));
        assertEquals("resume.pdf", shareService.resolveSharedAttachment(token, null).getFileName());
    }

    @Test
    void sharePasswordProgressiveCooldownAndOwnerManualUnlock() {
        Candidate candidate = new Candidate();
        candidate.setId(99L);
        candidate.setName("刘明轩");
        candidate.setTargetPosition("架构师");

        final ResumeShare[] stored = new ResumeShare[1];
        when(shareRepository.findByCandidateId(99L)).thenAnswer(inv -> Optional.ofNullable(stored[0]));
        when(shareRepository.save(any(ResumeShare.class))).thenAnswer(inv -> {
            ResumeShare s = inv.getArgument(0);
            if (s.getId() == null) s.setId(9L);
            stored[0] = s;
            return s;
        });
        when(shareRepository.findByShareToken(any())).thenAnswer(inv -> {
            String tok = inv.getArgument(0);
            return stored[0] != null && tok.equals(stored[0].getShareToken())
                    ? Optional.of(stored[0]) : Optional.empty();
        });
        when(candidateRepository.findById(99L)).thenReturn(Optional.of(candidate));
        when(fileRepository.existsByCandidateId(99L)).thenReturn(false);

        Map<String, Object> body = new HashMap<>();
        body.put("enabled", true);
        body.put("password", "secret88");
        String token = (String) shareService.saveShareSettings(99L, body).get("shareToken");

        // 第 1~4 次错误：提示剩余次数，未触发冷却
        for (int attempt = 1; attempt <= 4; attempt++) {
            final int current = attempt;
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> shareService.unlockPublicShare(token, "bad-" + current));
            assertEquals(403, ex.getCode());
            assertTrue(ex.getMessage().contains("还可尝试 " + (5 - current) + " 次"));
            assertFalse((Boolean) shareService.inspectPublicShare(token).get("cooldownActive"));
        }

        // 第 5 次错误：触发第 1 档冷却（5 分钟）
        ServiceException fifth = assertThrows(ServiceException.class,
                () -> shareService.unlockPublicShare(token, "bad-5"));
        assertEquals(429, fifth.getCode());
        assertTrue(fifth.getMessage().contains("5 分钟"));

        Map<String, Object> lockedInfo = shareService.inspectPublicShare(token);
        assertEquals(true, lockedInfo.get("cooldownActive"));
        assertEquals(1, lockedInfo.get("cooldownLevel"));
        assertEquals(0, lockedInfo.get("remainingAttempts"));
        long firstCooldownSecs = ((Number) lockedInfo.get("cooldownSeconds")).longValue();
        assertTrue(firstCooldownSecs > 240 && firstCooldownSecs <= 300);

        // 冷却期内即使输入正确密码也必须被拦截
        ServiceException duringCooldown = assertThrows(ServiceException.class,
                () -> shareService.unlockPublicShare(token, "secret88"));
        assertEquals(429, duringCooldown.getCode());

        // 模拟 5 分钟冷却结束，再连续输错 5 次 → 触发第 2 档冷却（10 分钟）
        stored[0].setCooldownUntil(java.time.LocalDateTime.now().minusSeconds(1));
        for (int attempt = 1; attempt <= 4; attempt++) {
            final int current = attempt;
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> shareService.unlockPublicShare(token, "bad2-" + current));
            assertEquals(403, ex.getCode());
        }
        ServiceException tenth = assertThrows(ServiceException.class,
                () -> shareService.unlockPublicShare(token, "bad2-5"));
        assertEquals(429, tenth.getCode());
        assertTrue(tenth.getMessage().contains("10 分钟"));

        Map<String, Object> secondLock = shareService.inspectPublicShare(token);
        assertEquals(2, secondLock.get("cooldownLevel"));
        long secondCooldownSecs = ((Number) secondLock.get("cooldownSeconds")).longValue();
        assertTrue(secondCooldownSecs > 540 && secondCooldownSecs <= 600);

        // 分享者手动解除冷却限制 → 立刻恢复可解锁
        Map<String, Object> cleared = shareService.clearShareCooldown(99L);
        assertEquals(false, cleared.get("cooldownActive"));
        assertEquals(0, cleared.get("failedAttempts"));
        assertEquals(0, cleared.get("cooldownLevel"));
        assertEquals(5, cleared.get("remainingAttempts"));

        Map<String, Object> unlocked = shareService.unlockPublicShare(token, "secret88");
        assertEquals(false, unlocked.get("requiresPassword"));
        assertNotNull(unlocked.get("resume"));
    }
}
