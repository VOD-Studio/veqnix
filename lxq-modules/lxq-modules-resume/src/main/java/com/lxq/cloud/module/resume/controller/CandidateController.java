package com.lxq.cloud.module.resume.controller;

import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.FlowInstance;
import com.lxq.cloud.module.resume.entity.ResumeFile;
import com.lxq.cloud.module.resume.entity.ResumeShare;
import com.lxq.cloud.module.resume.repository.CandidateFlowSummary;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.repository.FlowInstanceRepository;
import com.lxq.cloud.module.resume.repository.FlowNodeRecordRepository;
import com.lxq.cloud.module.resume.repository.JobPositionRepository;
import com.lxq.cloud.module.resume.repository.MyFlowSummary;
import com.lxq.cloud.module.resume.repository.OfferInfoRepository;
import com.lxq.cloud.module.resume.repository.QuestionRepository;
import com.lxq.cloud.module.resume.repository.ResumeFileRepository;
import com.lxq.cloud.module.resume.repository.ResumeShareRepository;
import com.lxq.cloud.module.resume.repository.ScoreRecordRepository;
import com.lxq.cloud.module.resume.service.FlowEngineService;
import com.lxq.cloud.module.resume.service.IpService;
import com.lxq.cloud.module.resume.service.ResumeExtractService;
import com.lxq.cloud.module.resume.service.ResumeParseService;
import com.lxq.cloud.module.resume.service.ResumeShareService;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.core.event.UserModifiedEvent;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.core.constant.SecurityConstants;
import com.lxq.common.core.domain.R;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.RemoteUserService;
import com.lxq.system.api.model.LoginUser;
import com.lxq.common.log.annotation.Log;
import com.lxq.common.log.enums.BusinessType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 候选人入口：表单 + 附件上传 → 创建候选人并启动筛选流程
 */
@RestController
@RequestMapping("/api/candidates")
@RequiredArgsConstructor
@Tag(name = "简历与个人职业档案")
public class CandidateController {

    private static final long MAX_RESUME_FILE_BYTES = 10L * 1024 * 1024;
    private static final Set<String> ALLOWED_RESUME_TYPES = Set.of("pdf", "doc", "docx");

    private final CandidateRepository candidateRepository;
    private final ResumeFileRepository resumeFileRepository;
    private final ResumeShareRepository resumeShareRepository;
    private final FlowInstanceRepository flowInstanceRepository;
    private final FlowNodeRecordRepository flowNodeRecordRepository;
    private final ScoreRecordRepository scoreRecordRepository;
    private final QuestionRepository questionRepository;
    private final OfferInfoRepository offerInfoRepository;
    private final JobPositionRepository jobPositionRepository;
    private final FlowEngineService flowEngineService;
    private final ResumeParseService resumeParseService;
    private final ResumeExtractService resumeExtractService;
    private final ResumeShareService resumeShareService;
    private final IpService ipService;
    private final ApplicationEventPublisher eventPublisher;
    private final RemoteUserService users;

    @Value("${hr.upload.dir:./data/uploads}")
    private String uploadDir;

    /**
     * 上传简历并启动流程
     *
     * @return {candidateId, flowId}
    */
    @PostMapping
    @Log(title = "匿名简历提交", businessType = BusinessType.INSERT)
    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public Map<String, Object> create(@RequestParam("name") String name,
                                      @RequestParam("phone") String phone,
                                      @RequestParam("email") String email,
                                      @RequestParam(name="targetPosition", required = false) String targetPosition,
                                      @RequestParam(name="file", required = false) MultipartFile file,
                                      jakarta.servlet.http.HttpServletRequest request) throws IOException {
        return createInternal(name, phone, email, targetPosition, file, request, null);
    }

    /** 登录用户投递入口：把简历与门户账号建立稳定归属关系。 */
    @RequiresLogin
    @PostMapping("/mine")
    @Operation(summary = "登录用户提交并绑定自己的简历")
    @Log(title = "个人简历提交", businessType = BusinessType.INSERT)
    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public Map<String, Object> createMine(@RequestParam("name") String name,
                                          @RequestParam("phone") String phone,
                                          @RequestParam("email") String email,
                                          @RequestParam(name="targetPosition", required = false) String targetPosition,
                                          @RequestParam(name="file", required = false) MultipartFile file,
                                          jakarta.servlet.http.HttpServletRequest request) throws IOException {
        return createInternal(name, phone, email, targetPosition, file, request, SecurityUtils.getUserId());
    }

    private Map<String, Object> createInternal(String name, String phone, String email,
                                                String targetPosition, MultipartFile file,
                                                jakarta.servlet.http.HttpServletRequest request,
                                                Long ownerUserId) throws IOException {
        // 服务端必填 + 正则校验（前端已校验，此处兜底）
        validate(name, "name");
        validate(phone, "phone");
        validate(email, "email");
        validate(targetPosition, "targetPosition");
        String positionId = request.getParameter("positionId");
        var vacancy = (positionId == null ? jobPositionRepository.findByName(targetPosition.trim())
                : jobPositionRepository.findById(Long.valueOf(positionId)))
                .filter(p -> Boolean.TRUE.equals(p.getEnabled()) && p.getName().equals(targetPosition.trim()))
                .orElseThrow(() -> new IllegalArgumentException("职位已下线或变更，请刷新后重新选择"));
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传简历附件（PDF/DOC/DOCX）");
        }
        ValidatedResumeFile validatedFile = validateResumeFile(file);
        // 记录来访者 IP（候选人落库 + IP 档案计数）
        String clientIp = ipService.resolveIp(request);
        ipService.recordSubmit(clientIp);
        Candidate candidate = new Candidate();
        candidate.setOwnerUserId(ownerUserId);
        candidate.setName(name);
        candidate.setPhone(phone);
        candidate.setEmail(email);
        candidate.setTargetPosition(vacancy.getName());
        candidate.setIp(clientIp);
        candidate.setPositionCategory(vacancy.getCategory() == null || vacancy.getCategory().isBlank()
                ? inferCategory(targetPosition) : vacancy.getCategory());
        candidateRepository.save(candidate);

        Path storedPath = null;
        try {
            Path uploadRoot = Path.of(uploadDir).toAbsolutePath().normalize();
            Files.createDirectories(uploadRoot);
            storedPath = uploadRoot.resolve(candidate.getId() + "-" + System.currentTimeMillis()
                    + "-" + UUID.randomUUID().toString().replace("-", "") + "." + validatedFile.extension())
                    .normalize();
            if (!storedPath.startsWith(uploadRoot)) {
                throw new IllegalArgumentException("简历附件存储路径不合法");
            }
            file.transferTo(storedPath);

            ResumeFile resumeFile = new ResumeFile();
            resumeFile.setCandidateId(candidate.getId());
            resumeFile.setFileName(validatedFile.displayName());
            resumeFile.setFilePath(storedPath.toString());
            resumeFile.setFileType(validatedFile.extension());
            resumeFileRepository.save(resumeFile);

            FlowInstance flow = flowEngineService.start(candidate.getId());
            return Map.of("candidateId", candidate.getId(), "flowId", flow.getFlowId());
        }
        catch (IOException | RuntimeException e) {
            if (storedPath != null) {
                try { Files.deleteIfExists(storedPath); }
                catch (IOException cleanupError) { e.addSuppressed(cleanupError); }
            }
            throw e;
        }
    }

    /** 查询候选人：管理员/面试官可查全域，普通账号只能查本人。 */
    @RequiresLogin
    @GetMapping("/{id}")
    public Candidate get(@PathVariable("id") Long id) {
        Candidate candidate = candidateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("候选人不存在: " + id));
        assertReadable(candidate);
        return candidate;
    }

    /** 查询候选人完整档案（含附件元信息与分享状态，供工作台/候选人详情抽屉展示）。 */
    @RequiresLogin
    @GetMapping("/{id}/detail")
    @Operation(summary = "查询候选人完整档案与附件元信息")
    public Map<String, Object> detail(@PathVariable("id") Long id) {
        Candidate candidate = candidateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("候选人不存在: " + id));
        assertReadable(candidate);
        ResumeFile file = resumeFileRepository.findFirstByCandidateIdOrderByIdAsc(id).orElse(null);
        ResumeShare share = resumeShareRepository.findByCandidateId(id).orElse(null);
        return enrichCandidate(candidate, file, share);
    }

    private static final java.util.regex.Pattern NAME_PATTERN =
            java.util.regex.Pattern.compile("^[\\u4e00-\\u9fa5A-Za-z·]{2,20}$");
    private static final java.util.regex.Pattern PHONE_PATTERN =
            java.util.regex.Pattern.compile("^1[3-9]\\d{9}$");
    private static final java.util.regex.Pattern EMAIL_PATTERN =
            java.util.regex.Pattern.compile("^[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+$");

    /** 必填 + 正则校验 */
    private void validate(String value, String field) {
        boolean ok = switch (field) {
            case "name" -> value != null && NAME_PATTERN.matcher(value.trim()).matches();
            case "phone" -> value != null && PHONE_PATTERN.matcher(value.trim()).matches();
            case "email" -> value != null && EMAIL_PATTERN.matcher(value.trim()).matches();
            case "targetPosition" -> value != null && !value.isBlank() && value.length() <= 128;
            default -> true;
        };
        if (!ok) {
            String label = switch (field) {
                case "name" -> "姓名（2-20位中文/英文）";
                case "phone" -> "手机号（11位大陆手机号）";
                case "email" -> "邮箱格式";
                default -> "意向岗位（必填，30字以内）";
            };
            throw new IllegalArgumentException(label + "校验不通过: " + value);
        }
    }

    private ValidatedResumeFile validateResumeFile(MultipartFile file) {
        if (file.getSize() <= 0 || file.getSize() > MAX_RESUME_FILE_BYTES) {
            throw new IllegalArgumentException("简历附件大小必须在10MB以内");
        }
        String original = file.getOriginalFilename();
        if (original == null) {
            throw new IllegalArgumentException("简历附件名称不能为空");
        }
        String normalized = original.replace('\\', '/');
        String displayName = normalized.substring(normalized.lastIndexOf('/') + 1).trim();
        if (displayName.isEmpty() || displayName.length() > 255 || displayName.contains("..")) {
            throw new IllegalArgumentException("简历附件名称不合法");
        }
        int dot = displayName.lastIndexOf('.');
        String extension = dot < 0 ? "" : displayName.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_RESUME_TYPES.contains(extension)) {
            throw new IllegalArgumentException("仅支持PDF、DOC、DOCX格式的简历附件");
        }
        try {
            if (!hasResumeSignature(file, extension)) {
                throw new IllegalArgumentException("简历附件内容与文件格式不匹配");
            }
        }
        catch (IOException e) {
            throw new IllegalArgumentException("无法读取简历附件", e);
        }
        return new ValidatedResumeFile(displayName, extension);
    }

    private boolean hasResumeSignature(MultipartFile file, String extension) throws IOException {
        if ("docx".equals(extension)) {
            boolean contentTypes = false;
            boolean wordDirectory = false;
            try (ZipInputStream zip = new ZipInputStream(file.getInputStream())) {
                ZipEntry entry;
                int inspected = 0;
                while ((entry = zip.getNextEntry()) != null && inspected++ < 200) {
                    String name = entry.getName().replace('\\', '/');
                    contentTypes |= "[Content_Types].xml".equals(name);
                    wordDirectory |= name.startsWith("word/");
                    if (contentTypes && wordDirectory) return true;
                }
            }
            return false;
        }
        try (InputStream input = file.getInputStream()) {
            byte[] header = input.readNBytes(8);
            if ("pdf".equals(extension)) {
                return header.length >= 5 && header[0] == '%' && header[1] == 'P'
                        && header[2] == 'D' && header[3] == 'F' && header[4] == '-';
            }
            int[] ole = {0xd0, 0xcf, 0x11, 0xe0, 0xa1, 0xb1, 0x1a, 0xe1};
            if (header.length < ole.length) return false;
            for (int i = 0; i < ole.length; i++) {
                if ((header[i] & 0xff) != ole[i]) return false;
            }
            return true;
        }
    }

    /** 根据意向岗位关键词推断岗位类别 */
    private String inferCategory(String targetPosition) {
        if (targetPosition == null) {
            return "IT";
        }
        String p = targetPosition.toLowerCase();
        if (p.matches(".*(java|python|go|c\\+\\+|开发|工程师|技术|架构|测试|运维|算法|数据|前端|后端|全栈).*")) {
            return "IT";
        }
        if (p.contains("产品")) {
            return "PRODUCT";
        }
        if (p.matches(".*(设计|ui|ux|视觉).*")) {
            return "DESIGN";
        }
        if (p.contains("运营")) {
            return "OPERATION";
        }
        if (p.matches(".*(市场|营销|品牌).*")) {
            return "MARKETING";
        }
        if (p.matches(".*(销售|商务|bd).*")) {
            return "SALES";
        }
        if (p.matches(".*(人事|hr|行政|职能).*")) {
            return "HR";
        }
        if (p.matches(".*(财务|会计|审计|出纳).*")) {
            return "FINANCE";
        }
        if (p.matches(".*(法务|律师|合规).*")) {
            return "LEGAL";
        }
        if (p.matches(".*(供应链|物流|仓储|采购).*")) {
            return "SUPPLY";
        }
        if (p.contains("客服")) {
            return "SERVICE";
        }
        if (p.matches(".*(教育|培训|讲师|教师).*")) {
            return "EDU";
        }
        return "OTHER";
    }

    /** 候选人列表：服务端执行数据范围收敛。 */
    @RequiresLogin
    @GetMapping
    public List<Candidate> list() {
        return scopedCandidates();
    }

    /** 当前账号自己的简历档案（附带附件元信息与分享状态）；管理员进入个人空间时也不会混入其他用户数据。 */
    @RequiresLogin
    @GetMapping("/mine")
    @Operation(summary = "查询当前账号自己的简历")
    public List<Map<String, Object>> mine() {
        List<Candidate> candidates = ownedCandidates();
        return enrichCandidates(candidates);
    }

    /** 当前账号投递过的职位与进度，管理员也只看到自己的。没有投递过的简历不在其中。 */
    @RequiresLogin
    @GetMapping("/mine/flows")
    @Operation(summary = "查询当前账号的投递记录，最新在前，最多 100 条")
    public List<MyFlowSummary> myFlows() {
        String email = currentEmail();
        return candidateRepository.findMyFlows(SecurityUtils.getUserId(),
                email == null || email.isBlank() ? null : email, 100);
    }

    /** 直接上传 PDF/DOC/DOCX 附件生成个人简历（不触发职位投递流程，高保真解析原文）。 */
    @RequiresLogin
    @PostMapping("/mine/upload")
    @Operation(summary = "通过附件上传直接生成个人简历")
    @Log(title = "附件生成个人简历", businessType = BusinessType.INSERT)
    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public Map<String, Object> uploadMine(@RequestParam("file") MultipartFile file,
                                          @RequestParam(name = "targetPosition", required = false) String targetPosition,
                                          jakarta.servlet.http.HttpServletRequest request) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传简历附件（PDF/DOC/DOCX）");
        }
        ValidatedResumeFile validatedFile = validateResumeFile(file);
        Long userId = SecurityUtils.getUserId();
        var loginUser = SecurityUtils.getLoginUser();
        var sysUser = loginUser == null ? null : loginUser.getSysUser();

        String clientIp = ipService.resolveIp(request);
        Candidate candidate = new Candidate();
        candidate.setOwnerUserId(userId);
        candidate.setName(resolveDefaultName(sysUser, validatedFile.displayName()));
        candidate.setPhone(resolveDefaultPhone(sysUser));
        candidate.setEmail(resolveDefaultEmail(sysUser));
        if (targetPosition != null && !targetPosition.isBlank()) {
            candidate.setTargetPosition(validatedText(targetPosition, "意向岗位", 30));
        }
        candidate.setIp(clientIp);
        candidate.setExtractStatus("PENDING");
        candidateRepository.save(candidate);

        Path storedPath = null;
        try {
            storedPath = storeResumeFile(candidate.getId(), file, validatedFile);
            ResumeFile resumeFile = new ResumeFile();
            resumeFile.setCandidateId(candidate.getId());
            resumeFile.setFileName(validatedFile.displayName());
            resumeFile.setFilePath(storedPath.toString());
            resumeFile.setFileType(validatedFile.extension());
            resumeFileRepository.save(resumeFile);

            String rawText = resumeExtractService.normalizeRawText(
                    resumeParseService.extractText(storedPath.toString(), validatedFile.extension()));
            candidate.setRawText(rawText);
            if (!rawText.isBlank()) {
                Map<String, Object> extracted = resumeExtractService.extractStructured(rawText);
                resumeExtractService.applyToCandidate(candidate, extracted, true);
            }
            if (candidate.getName() == null || candidate.getName().isBlank()) {
                candidate.setName(resolveDefaultName(sysUser, validatedFile.displayName()));
            }
            if (candidate.getPhone() == null) {
                candidate.setPhone("");
            }
            if (candidate.getEmail() == null) {
                candidate.setEmail("");
            }
            if (candidate.getTargetPosition() == null || candidate.getTargetPosition().isBlank()) {
                candidate.setTargetPosition("待补充");
            }
            candidate.setPositionCategory(resolveCategory(candidate.getTargetPosition()));
            candidate.setExtractStatus(rawText.isBlank() ? "FAILED" : "SUCCESS");
            Candidate saved = candidateRepository.save(candidate);
            return enrichCandidate(saved, resumeFile, null);
        } catch (IOException | RuntimeException e) {
            if (storedPath != null) {
                try { Files.deleteIfExists(storedPath); }
                catch (IOException cleanupError) { e.addSuppressed(cleanupError); }
            }
            throw e;
        }
    }

    /** 手动新建个人简历（不依赖附件与投递流程）。 */
    @RequiresLogin
    @PostMapping("/mine/manual")
    @Operation(summary = "手动新建个人简历")
    @Log(title = "手动新建个人简历", businessType = BusinessType.INSERT)
    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public Map<String, Object> createMineManual(@RequestBody Candidate patch,
                                                jakarta.servlet.http.HttpServletRequest request) {
        Long userId = SecurityUtils.getUserId();
        var loginUser = SecurityUtils.getLoginUser();
        var sysUser = loginUser == null ? null : loginUser.getSysUser();

        Candidate candidate = new Candidate();
        candidate.setOwnerUserId(userId);
        candidate.setIp(ipService.resolveIp(request));

        String name = patch.getName() != null && !patch.getName().isBlank()
                ? patch.getName().trim() : resolveDefaultName(sysUser, "我的简历");
        validate(name, "name");
        candidate.setName(name);

        String phone = patch.getPhone() == null ? resolveDefaultPhone(sysUser) : patch.getPhone().trim();
        if (!phone.isBlank()) {
            validate(phone, "phone");
        }
        candidate.setPhone(phone);

        String email = patch.getEmail() == null ? resolveDefaultEmail(sysUser) : patch.getEmail().trim();
        if (!email.isBlank()) {
            validate(email, "email");
        }
        candidate.setEmail(email);

        String target = patch.getTargetPosition() == null || patch.getTargetPosition().isBlank()
                ? "待补充" : validatedText(patch.getTargetPosition(), "意向岗位", 30);
        candidate.setTargetPosition(target);
        candidate.setPositionCategory(resolveCategory(target));

        if (patch.getGender() != null) {
            candidate.setGender(validatedText(patch.getGender(), "性别", 8));
        }
        if (patch.getAge() != null) {
            validateRange(patch.getAge(), "年龄", 16, 100);
            candidate.setAge(patch.getAge());
        }
        if (patch.getSchool() != null) {
            candidate.setSchool(validatedText(patch.getSchool(), "学校", 128));
        }
        if (patch.getEducation() != null) {
            candidate.setEducation(validatedText(patch.getEducation(), "学历", 32));
        }
        candidate.setFullTime(patch.getFullTime());
        if (patch.getTechStack() != null) {
            candidate.setTechStack(validatedText(patch.getTechStack(), "技能栈", 2048));
        }
        if (patch.getWorkYears() != null) {
            validateRange(patch.getWorkYears(), "工作年限", 0, 80);
            candidate.setWorkYears(patch.getWorkYears());
        }
        candidate.setDoubleFirstClass(patch.getDoubleFirstClass() != null
                ? patch.getDoubleFirstClass()
                : resumeExtractService.isDoubleFirstClassSchool(candidate.getSchool()));
        if (patch.getWorkExperience() != null) {
            candidate.setWorkExperience(validatedText(patch.getWorkExperience(), "工作经历", 20000));
        }
        if (patch.getProjectExperience() != null) {
            candidate.setProjectExperience(validatedText(patch.getProjectExperience(), "项目经历", 20000));
        }
        candidate.setExtractStatus("SUCCESS");
        Candidate saved = candidateRepository.save(candidate);
        return enrichCandidate(saved, null, null);
    }

    /** 为已有简历上传/替换附件，默认按附件重新高保真解析字段。 */
    @RequiresLogin
    @PostMapping("/{id}/attachment")
    @Operation(summary = "上传或替换简历附件并可选重新解析")
    @Log(title = "简历附件更新", businessType = BusinessType.UPDATE)
    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public Map<String, Object> uploadAttachment(@PathVariable("id") Long id,
                                                @RequestParam("file") MultipartFile file,
                                                @RequestParam(name = "reparse", defaultValue = "true") boolean reparse) throws IOException {
        Candidate candidate = candidateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("候选人不存在: " + id));
        assertReadable(candidate);
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传简历附件（PDF/DOC/DOCX）");
        }
        ValidatedResumeFile validatedFile = validateResumeFile(file);
        List<ResumeFile> existingFiles = resumeFileRepository.findByCandidateId(id);

        Path storedPath = null;
        try {
            storedPath = storeResumeFile(id, file, validatedFile);
            if (!existingFiles.isEmpty()) {
                resumeFileRepository.deleteByCandidateId(id);
            }
            ResumeFile resumeFile = new ResumeFile();
            resumeFile.setCandidateId(id);
            resumeFile.setFileName(validatedFile.displayName());
            resumeFile.setFilePath(storedPath.toString());
            resumeFile.setFileType(validatedFile.extension());
            resumeFileRepository.save(resumeFile);

            if (reparse) {
                String rawText = resumeExtractService.normalizeRawText(
                        resumeParseService.extractText(storedPath.toString(), validatedFile.extension()));
                candidate.setRawText(rawText);
                if (!rawText.isBlank()) {
                    Map<String, Object> extracted = resumeExtractService.extractStructured(rawText);
                    resumeExtractService.applyToCandidate(candidate, extracted, true);
                    if (candidate.getTargetPosition() != null && !candidate.getTargetPosition().isBlank()) {
                        candidate.setPositionCategory(resolveCategory(candidate.getTargetPosition()));
                    }
                    candidate.setExtractStatus("SUCCESS");
                }
                candidateRepository.save(candidate);
            }

            // 清理被替换的旧附件磁盘文件（最佳努力）
            Path uploadRoot = Path.of(uploadDir).toAbsolutePath().normalize();
            for (ResumeFile old : existingFiles) {
                deleteFileQuietly(uploadRoot, old.getFilePath());
            }
            ResumeShare share = resumeShareRepository.findByCandidateId(id).orElse(null);
            return enrichCandidate(candidate, resumeFile, share);
        } catch (IOException | RuntimeException e) {
            if (storedPath != null) {
                try { Files.deleteIfExists(storedPath); }
                catch (IOException cleanupError) { e.addSuppressed(cleanupError); }
            }
            throw e;
        }
    }

    /** 删除本人（或管理员可管理的）简历及关联附件、分享与流程记录。 */
    @RequiresLogin
    @DeleteMapping("/{id}")
    @Operation(summary = "删除有权限的简历档案")
    @Log(title = "删除简历档案", businessType = BusinessType.DELETE)
    @Transactional(value = "resumeTransactionManager", rollbackFor = Exception.class)
    public Map<String, Object> delete(@PathVariable("id") Long id) {
        Candidate candidate = candidateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("候选人不存在: " + id));
        assertReadable(candidate);

        List<ResumeFile> files = resumeFileRepository.findByCandidateId(id);
        resumeShareRepository.deleteByCandidateId(id);
        resumeFileRepository.deleteByCandidateId(id);

        List<FlowInstance> flows = flowInstanceRepository.findByCandidateId(id);
        if (!flows.isEmpty()) {
            List<String> flowIds = flows.stream().map(FlowInstance::getFlowId).toList();
            flowNodeRecordRepository.deleteByFlowIdIn(flowIds);
            scoreRecordRepository.deleteByFlowIdIn(flowIds);
            questionRepository.deleteByFlowIdIn(flowIds);
            offerInfoRepository.deleteByFlowIdIn(flowIds);
            flowInstanceRepository.deleteByCandidateId(id);
        }
        candidateRepository.delete(candidate);

        Path uploadRoot = Path.of(uploadDir).toAbsolutePath().normalize();
        for (ResumeFile file : files) {
            deleteFileQuietly(uploadRoot, file.getFilePath());
        }
        return Map.of("deleted", true, "id", id);
    }

    /** 查看当前简历的分享链接设置 */
    @RequiresLogin
    @GetMapping("/{id}/share")
    @Operation(summary = "获取简历分享链接设置")
    public Map<String, Object> getShare(@PathVariable("id") Long id) {
        Candidate candidate = candidateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("候选人不存在: " + id));
        assertReadable(candidate);
        return resumeShareService.getShareSettings(id);
    }

    /** 开启/更新简历分享链接（支持设置或清除访问密码、附件权限、重置链接） */
    @RequiresLogin
    @PutMapping("/{id}/share")
    @Operation(summary = "保存简历分享链接设置")
    @Log(title = "简历分享设置", businessType = BusinessType.UPDATE)
    public Map<String, Object> saveShare(@PathVariable("id") Long id,
                                         @RequestBody(required = false) Map<String, Object> body) {
        Candidate candidate = candidateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("候选人不存在: " + id));
        assertReadable(candidate);
        return resumeShareService.saveShareSettings(id, body);
    }

    /** 分享者手动解除分享链接的密码错误冷却限制 */
    @RequiresLogin
    @PostMapping("/{id}/share/unlock-cooldown")
    @Operation(summary = "解除简历分享密码冷却限制")
    @Log(title = "解除简历分享冷却", businessType = BusinessType.UPDATE)
    public Map<String, Object> clearShareCooldown(@PathVariable("id") Long id) {
        Candidate candidate = candidateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("候选人不存在: " + id));
        assertReadable(candidate);
        return resumeShareService.clearShareCooldown(id);
    }

    /** 彻底撤销分享链接 */
    @RequiresLogin
    @DeleteMapping("/{id}/share")
    @Operation(summary = "撤销简历分享链接")
    @Log(title = "撤销简历分享", businessType = BusinessType.DELETE)
    public Map<String, Object> revokeShare(@PathVariable("id") Long id) {
        Candidate candidate = candidateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("候选人不存在: " + id));
        assertReadable(candidate);
        resumeShareService.revokeShare(id);
        return resumeShareService.defaultSettings(id);
    }

    /**
     * 提交记录列表（分页 + 搜索）：候选人 + 流程状态汇总（后台列表页数据源，需登录）
     *
     * @param page     页码（从 1 开始）
     * @param size     每页条数
     * @param position 意向岗位（模糊匹配，可空）
     * @param status   流程状态（可空）
     * @param grade    最终等级（可空）
     */
    @RequiresLogin
    @GetMapping("/flows")
    public Map<String, Object> flowList(@RequestParam(name = "page", defaultValue = "1") int page,
                                        @RequestParam(name = "size", defaultValue = "10") int size,
                                        @RequestParam(name = "position", required = false) String position,
                                        @RequestParam(name = "status", required = false) String status,
                                        @RequestParam(name = "grade", required = false) String grade) {
        boolean allCandidates = canManageAll();
        String email = allCandidates ? null : currentEmail();
        if (!allCandidates && (email == null || email.isBlank())) {
            return Map.of("total", 0, "page", page, "size", size, "records", List.of());
        }
        Long ownerUserId = allCandidates ? null : SecurityUtils.getUserId();
        String positionFilter = position == null || position.isBlank() ? null : position.trim();
        String statusFilter = status == null || status.isBlank() ? null : status;
        String gradeFilter = grade == null || grade.isBlank() ? null : grade;
        long total = candidateRepository.countFlowSummaries(
                allCandidates, ownerUserId, email, positionFilter, statusFilter, gradeFilter);
        long offset = (Math.max(1L, page) - 1) * Math.max(0, size);
        List<Map<String, Object>> rows = size <= 0 || offset >= total ? List.of()
                : candidateRepository.findFlowSummaryPage(
                        allCandidates, ownerUserId, email, positionFilter, statusFilter, gradeFilter, size, offset)
                        .stream().map(CandidateFlowSummary::toResponse).toList();
        return Map.of("total", total, "page", page, "size", size, "records", rows);
    }

    /**
     * 查看简历附件（浏览器内联预览：PDF 直接打开，Word 下载）
     */
    @RequiresLogin
    @GetMapping("/{id}/resume")
    public ResponseEntity<org.springframework.core.io.Resource> resume(@PathVariable("id") Long id) throws IOException {
        Candidate candidate = candidateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("候选人不存在: " + id));
        assertReadable(candidate);
        ResumeFile file = resumeFileRepository.findFirstByCandidateIdOrderByIdAsc(id)
                .orElseThrow(() -> new IllegalArgumentException("该候选人没有简历附件"));
        Path uploadRoot = Path.of(uploadDir).toAbsolutePath().normalize();
        Path path = Path.of(file.getFilePath()).toAbsolutePath().normalize();
        if (!path.startsWith(uploadRoot)) {
            throw new ServiceException("简历附件路径不合法");
        }
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("附件文件不存在或已被清理");
        }
        String type = switch (file.getFileType() == null ? "" : file.getFileType().toLowerCase()) {
            case "pdf" -> "application/pdf";
            case "doc" -> "application/msword";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            default -> "application/octet-stream";
        };
        String encoded = java.net.URLEncoder.encode(file.getFileName(), java.nio.charset.StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(type))
                .header("Content-Disposition", "inline; filename*=UTF-8''" + encoded)
                .body(new org.springframework.core.io.FileSystemResource(path));
    }

    @RequiresLogin
    @Log(title = "招聘背景人工核验", businessType = BusinessType.UPDATE)
    @PostMapping("/review/{flowId}")
    public Map<String, Boolean> review(@PathVariable("flowId") String flowId, @RequestParam("passed") boolean passed) {
        if (!SecurityUtils.isAdmin()) throw new ServiceException("仅站点管理员可核验录用决定");
        flowEngineService.reviewBackground(flowId, passed, SecurityUtils.getUserId());
        return Map.of("accepted", true);
    }

    /** 提取失败时人工补录 */
    @RequiresLogin
    @Log(title = "简历资料维护", businessType = BusinessType.UPDATE)
    @PutMapping("/{id}")
    @Operation(summary = "维护有权限的简历档案")
    public Candidate supplement(@PathVariable("id") Long id, @RequestBody Candidate patch) {
        Candidate candidate = candidateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("候选人不存在: " + id));
        assertReadable(candidate);
        // 认领块可能改写归属，先捕获原属主与字段快照用于站内通知
        Long ownerBefore = candidate.getOwnerUserId();
        Map<String, Object> before = resumeSnapshot(candidate);
        boolean currentUserOwns = ownsCurrentUser(candidate);
        if (patch.getName() != null) {
            validate(patch.getName(), "name");
            candidate.setName(patch.getName().trim());
        }
        if (patch.getPhone() != null) {
            String phone = patch.getPhone().trim();
            if (!phone.isBlank()) {
                validate(phone, "phone");
            }
            candidate.setPhone(phone);
        }
        if (patch.getEmail() != null) {
            String email = patch.getEmail().trim();
            if (!email.isBlank()) {
                validate(email, "email");
            }
            candidate.setEmail(email);
        }
        if (patch.getTargetPosition() != null) {
            validate(patch.getTargetPosition(), "targetPosition");
            candidate.setTargetPosition(patch.getTargetPosition().trim());
        }
        if (patch.getGender() != null) {
            candidate.setGender(validatedText(patch.getGender(), "性别", 8));
        }
        if (patch.getAge() != null) {
            validateRange(patch.getAge(), "年龄", 16, 100);
            candidate.setAge(patch.getAge());
        }
        if (patch.getSchool() != null) {
            candidate.setSchool(validatedText(patch.getSchool(), "学校", 128));
        }
        if (patch.getEducation() != null) {
            candidate.setEducation(validatedText(patch.getEducation(), "学历", 32));
        }
        if (patch.getFullTime() != null) {
            candidate.setFullTime(patch.getFullTime());
        }
        if (patch.getTechStack() != null) {
            candidate.setTechStack(validatedText(patch.getTechStack(), "技能栈", 2048));
        }
        if (patch.getWorkYears() != null) {
            validateRange(patch.getWorkYears(), "工作年限", 0, 80);
            candidate.setWorkYears(patch.getWorkYears());
        }
        if (patch.getDoubleFirstClass() != null) {
            candidate.setDoubleFirstClass(patch.getDoubleFirstClass());
        }
        if (patch.getWorkExperience() != null) {
            candidate.setWorkExperience(validatedText(patch.getWorkExperience(), "工作经历", 20000));
        }
        if (patch.getProjectExperience() != null) {
            candidate.setProjectExperience(validatedText(patch.getProjectExperience(), "项目经历", 20000));
        }
        if (candidate.getOwnerUserId() == null && currentUserOwns) {
            candidate.setOwnerUserId(SecurityUtils.getUserId());
        }
        candidate.setExtractStatus(com.lxq.cloud.module.resume.graph.node.ExtractNode.incomplete(candidate) ? "FAILED" : "SUCCESS");
        Candidate saved = candidateRepository.save(candidate);
        // HR/管理员补录他人简历档案 → 通知原属主（无主档案被认领不通知；本人维护由监听器过滤）
        if (ownerBefore != null && !ownerBefore.equals(SecurityUtils.getUserId())) {
            eventPublisher.publishEvent(UserModifiedEvent.of(SecurityUtils.getUserId(), ownerBefore,
                    UserModifiedEvent.DOMAIN_RESUME, id, "维护了你的简历档案（人工补录）",
                    buildResumeSnapshotChanges(before, resumeSnapshot(candidate))));
        }
        return saved;
    }

    /** 补录可改字段的修改前快照（标签→值） */
    private Map<String, Object> resumeSnapshot(Candidate c) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("姓名", c.getName());
        map.put("手机号", c.getPhone());
        map.put("邮箱", c.getEmail());
        map.put("目标岗位", c.getTargetPosition());
        map.put("性别", c.getGender());
        map.put("年龄", c.getAge());
        map.put("学校", c.getSchool());
        map.put("学历", c.getEducation());
        map.put("全职", boolText(c.getFullTime()));
        map.put("技能栈", c.getTechStack());
        map.put("工作年限", c.getWorkYears());
        map.put("双一流", boolText(c.getDoubleFirstClass()));
        map.put("工作经历", c.getWorkExperience());
        map.put("项目经历", c.getProjectExperience());
        return map;
    }

    private List<UserModifiedEvent.ChangeItem> buildResumeSnapshotChanges(Map<String, Object> before, Map<String, Object> after) {
        List<UserModifiedEvent.ChangeItem> changes = new ArrayList<>();
        before.forEach((label, oldValue) -> {
            UserModifiedEvent.ChangeItem item = UserModifiedEvent.diff(label, oldValue, after.get(label));
            if (item != null) changes.add(item);
        });
        return changes;
    }

    private String boolText(Boolean value) {
        if (value == null) return null;
        return value ? "是" : "否";
    }

    private List<Candidate> scopedCandidates() {
        if (canManageAll()) {
            return candidateRepository.findAll();
        }
        return ownedCandidates();
    }

    private List<Candidate> ownedCandidates() {
        String email = currentEmail();
        if (email == null || email.isBlank()) return candidateRepository.findByOwnerUserId(SecurityUtils.getUserId());
        return candidateRepository.findByOwnerUserIdOrEmailIgnoreCase(SecurityUtils.getUserId(), email);
    }

    private void assertReadable(Candidate candidate) {
        if (canManageAll()) return;
        boolean owns = ownsCurrentUser(candidate);
        if (!owns) throw new ServiceException("无权访问或修改其他用户的简历");
    }

    private boolean ownsCurrentUser(Candidate candidate) {
        if (java.util.Objects.equals(candidate.getOwnerUserId(), SecurityUtils.getUserId())) {
            return true;
        }
        String email = currentEmail();
        return email != null && !email.isBlank() && email.equalsIgnoreCase(candidate.getEmail());
    }

    private boolean canManageAll() {
        if (SecurityUtils.isAdmin()) return true;
        var loginUser = SecurityUtils.getLoginUser();
        return loginUser != null && loginUser.getPermissions() != null
                && (loginUser.getPermissions().contains("*:*:*")
                || loginUser.getPermissions().contains("resume:candidate:list"));
    }

    private String currentEmail() {
        Long userId = SecurityUtils.getUserId();
        if (userId == null) {
            return null;
        }
        // 历史简历按已验证邮箱匹配，换绑后不继续使用旧会话中的地址。
        R<LoginUser> result = users.getUserInfoById(userId, SecurityConstants.INNER);
        var user = result != null && R.isSuccess(result) && result.getData() != null
                ? result.getData().getSysUser() : null;
        return user == null || !"1".equals(user.getEmailVerified()) ? null : user.getEmail();
    }

    private String validatedText(String value, String label, int maxLength) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(label + "不能超过" + maxLength + "个字符");
        }
        return normalized;
    }

    private void validateRange(int value, String label, int min, int max) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(label + "必须在" + min + "到" + max + "之间");
        }
    }

    private Path storeResumeFile(Long candidateId, MultipartFile file, ValidatedResumeFile validatedFile) throws IOException {
        Path uploadRoot = Path.of(uploadDir).toAbsolutePath().normalize();
        Files.createDirectories(uploadRoot);
        Path storedPath = uploadRoot.resolve(candidateId + "-" + System.currentTimeMillis()
                + "-" + UUID.randomUUID().toString().replace("-", "") + "." + validatedFile.extension())
                .normalize();
        if (!storedPath.startsWith(uploadRoot)) {
            throw new IllegalArgumentException("简历附件存储路径不合法");
        }
        file.transferTo(storedPath);
        return storedPath;
    }

    private void deleteFileQuietly(Path uploadRoot, String rawPath) {
        if (rawPath == null || rawPath.isBlank()) return;
        try {
            Path path = Path.of(rawPath).toAbsolutePath().normalize();
            if (path.startsWith(uploadRoot)) {
                Files.deleteIfExists(path);
            }
        } catch (Exception ignored) {
            // 文件清理失败不阻断业务事务
        }
    }

    private String resolveCategory(String targetPosition) {
        if (targetPosition == null || targetPosition.isBlank()) {
            return "OTHER";
        }
        return jobPositionRepository.findByName(targetPosition.trim())
                .filter(p -> Boolean.TRUE.equals(p.getEnabled()))
                .map(p -> p.getCategory())
                .filter(c -> c != null && !c.isBlank())
                .orElse(inferCategory(targetPosition));
    }

    private String resolveDefaultName(com.lxq.system.api.domain.SysUser sysUser, String fallbackFilename) {
        if (sysUser != null) {
            String nick = sysUser.getNickName();
            if (nick != null && NAME_PATTERN.matcher(nick.trim()).matches()) {
                return nick.trim();
            }
            String user = sysUser.getUserName();
            if (user != null && NAME_PATTERN.matcher(user.trim()).matches()) {
                return user.trim();
            }
        }
        if (fallbackFilename != null) {
            String base = fallbackFilename.replaceFirst("\\.[^.]+$", "").replaceAll("[^\\u4e00-\\u9fa5A-Za-z·]", "");
            if (base.length() >= 2) {
                return base.substring(0, Math.min(20, base.length()));
            }
        }
        return "我的简历";
    }

    private String resolveDefaultPhone(com.lxq.system.api.domain.SysUser sysUser) {
        if (sysUser != null && sysUser.getPhonenumber() != null && PHONE_PATTERN.matcher(sysUser.getPhonenumber().trim()).matches()) {
            return sysUser.getPhonenumber().trim();
        }
        return "";
    }

    private String resolveDefaultEmail(com.lxq.system.api.domain.SysUser sysUser) {
        if (sysUser != null && sysUser.getEmail() != null && EMAIL_PATTERN.matcher(sysUser.getEmail().trim()).matches()) {
            return sysUser.getEmail().trim();
        }
        return "";
    }

    private List<Map<String, Object>> enrichCandidates(List<Candidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<Long> ids = candidates.stream().map(Candidate::getId).toList();
        Map<Long, ResumeFile> fileByCandidate = new LinkedHashMap<>();
        for (ResumeFile f : resumeFileRepository.findByCandidateIdIn(ids)) {
            fileByCandidate.putIfAbsent(f.getCandidateId(), f);
        }
        Map<Long, ResumeShare> shareByCandidate = new LinkedHashMap<>();
        for (ResumeShare s : resumeShareRepository.findByCandidateIdIn(ids)) {
            shareByCandidate.putIfAbsent(s.getCandidateId(), s);
        }
        List<Map<String, Object>> result = new ArrayList<>(candidates.size());
        for (Candidate c : candidates) {
            result.add(enrichCandidate(c, fileByCandidate.get(c.getId()), shareByCandidate.get(c.getId())));
        }
        return result;
    }

    private Map<String, Object> enrichCandidate(Candidate c, ResumeFile file, ResumeShare share) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", c.getId());
        map.put("ownerUserId", c.getOwnerUserId());
        map.put("name", c.getName());
        map.put("phone", c.getPhone());
        map.put("email", c.getEmail());
        map.put("gender", c.getGender());
        map.put("age", c.getAge());
        map.put("school", c.getSchool());
        map.put("education", c.getEducation());
        map.put("fullTime", c.getFullTime());
        map.put("techStack", c.getTechStack());
        map.put("targetPosition", c.getTargetPosition());
        map.put("positionCategory", c.getPositionCategory());
        map.put("workYears", c.getWorkYears());
        map.put("doubleFirstClass", c.getDoubleFirstClass());
        map.put("workExperience", c.getWorkExperience());
        map.put("projectExperience", c.getProjectExperience());
        map.put("rawText", c.getRawText());
        map.put("extractStatus", c.getExtractStatus());
        map.put("createdAt", c.getCreatedAt());
        map.put("updatedAt", c.getUpdatedAt());
        map.put("hasResume", file != null);
        map.put("fileName", file != null ? file.getFileName() : null);
        map.put("fileType", file != null ? file.getFileType() : null);
        map.put("share", share != null ? resumeShareService.toSettingsMap(share) : resumeShareService.defaultSettings(c.getId()));
        return map;
    }

    private record ValidatedResumeFile(String displayName, String extension) { }
}
