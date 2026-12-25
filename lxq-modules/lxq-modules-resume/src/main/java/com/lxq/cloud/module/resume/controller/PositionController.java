package com.lxq.cloud.module.resume.controller;

import com.lxq.cloud.module.resume.dto.PopularPosition;
import com.lxq.cloud.module.resume.entity.JobPosition;
import com.lxq.cloud.module.resume.repository.JobPositionRepository;
import com.lxq.common.security.annotation.Logical;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresRoles;
import com.lxq.common.security.utils.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 岗位接口：求职者端公开查询启用岗位；管理端 CRUD 需登录且具备 HR人事/管理员角色（/admin/**）
 */
@RestController
@RequestMapping("/api/positions")
@RequiredArgsConstructor
public class PositionController {

    private static final Set<String> WORK_MODES = Set.of("ONSITE", "HYBRID", "REMOTE");

    private final JobPositionRepository jobPositionRepository;

    /** 【公开】启用的岗位列表（求职者下拉框数据源） */
    @GetMapping("/enabled")
    public List<JobPosition> enabled(@RequestParam(name = "limit", required = false) Integer limit) {
        if (limit == null) {
            return jobPositionRepository.findByEnabledTrueOrderByIdAsc();
        }
        return jobPositionRepository.findByEnabledTrueOrderByIdAsc(PageRequest.of(0, Math.max(1, Math.min(100, limit))));
    }

    /** 【公开】按 ID 查询单个在招岗位。 */
    @GetMapping("/enabled/{id}")
    public ResponseEntity<JobPosition> enabledDetail(@PathVariable("id") Long id) {
        return ResponseEntity.of(jobPositionRepository.findByIdAndEnabledTrue(id));
    }

    /** 【公开】在招岗位按已提交的投递记录排序。 */
    @GetMapping("/popular")
    public List<PopularPosition> popular() {
        return jobPositionRepository.findPopular(PageRequest.of(0, 10));
    }

    /** 【登录】本人收藏的在招职位，最近收藏的在前。 */
    @RequiresLogin
    @GetMapping("/favorites")
    public List<JobPosition> favorites() {
        return jobPositionRepository.findFavorites(SecurityUtils.getUserId());
    }

    /** 【登录】收藏职位，重复收藏不报错。 */
    @RequiresLogin
    @PutMapping("/{id}/favorite")
    public Map<String, Object> addFavorite(@PathVariable("id") Long id) {
        jobPositionRepository.findByIdAndEnabledTrue(id)
                .orElseThrow(() -> new IllegalArgumentException("职位不存在或已下线"));
        jobPositionRepository.addFavorite(SecurityUtils.getUserId(), id);
        return Map.of("positionId", id, "favorite", true);
    }

    /** 【登录】取消收藏，已下线的职位也可以取消。 */
    @RequiresLogin
    @DeleteMapping("/{id}/favorite")
    public Map<String, Object> removeFavorite(@PathVariable("id") Long id) {
        jobPositionRepository.removeFavorite(SecurityUtils.getUserId(), id);
        return Map.of("positionId", id, "favorite", false);
    }

    /** 【管理端】全部岗位 */
    @RequiresLogin
    @GetMapping("/admin")
    public List<JobPosition> all() {
        return jobPositionRepository.findAll();
    }

    /** 【管理端】新增岗位 */
    @RequiresLogin
    @RequiresRoles(value = {"hr", "admin"}, logical = Logical.OR)
    @PostMapping("/admin")
    public JobPosition create(@RequestBody JobPosition position) {
        position.setId(null);
        if (position.getName() == null || position.getName().isBlank()) {
            throw new IllegalArgumentException("岗位名称不能为空");
        }
        jobPositionRepository.findByName(position.getName().trim()).ifPresent(p -> {
            throw new IllegalArgumentException("岗位已存在: " + p.getName());
        });
        position.setName(position.getName().trim());
        position.setCompany(text(position.getCompany(), "公司名称", 64));
        position.setCompanySize(text(position.getCompanySize(), "公司规模", 32));
        position.setCity(text(position.getCity(), "工作城市", 32));
        position.setWorkMode(workMode(position.getWorkMode()));
        return jobPositionRepository.save(position);
    }

    /** 【管理端】修改岗位（含启用/停用） */
    @RequiresLogin
    @RequiresRoles(value = {"hr", "admin"}, logical = Logical.OR)
    @PutMapping("/admin/{id}")
    public JobPosition update(@PathVariable("id") Long id, @RequestBody JobPosition patch) {
        JobPosition position = jobPositionRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("岗位不存在: " + id));
        if (patch.getName() != null && !patch.getName().isBlank()) {
            position.setName(patch.getName().trim());
        }
        if (patch.getCategory() != null) {
            position.setCategory(patch.getCategory());
        }
        if (patch.getRequiredSkills() != null) {
            position.setRequiredSkills(patch.getRequiredSkills());
        }
        if (patch.getMinWorkYears() != null) {
            position.setMinWorkYears(patch.getMinWorkYears());
        }
        if (patch.getSalaryRange() != null) {
            position.setSalaryRange(patch.getSalaryRange());
        }
        if (patch.getCompany() != null) {
            position.setCompany(text(patch.getCompany(), "公司名称", 64));
        }
        if (patch.getCompanySize() != null) {
            position.setCompanySize(text(patch.getCompanySize(), "公司规模", 32));
        }
        if (patch.getCity() != null) {
            position.setCity(text(patch.getCity(), "工作城市", 32));
        }
        if (patch.getWorkMode() != null) {
            position.setWorkMode(workMode(patch.getWorkMode()));
        }
        if (patch.getHeadcount() != null) {
            position.setHeadcount(patch.getHeadcount());
        }
        if (patch.getRequirements() != null) {
            position.setRequirements(patch.getRequirements());
        }
        if (patch.getEnabled() != null) {
            position.setEnabled(patch.getEnabled());
        }
        return jobPositionRepository.save(position);
    }

    /** 【管理端】删除岗位 */
    @RequiresLogin
    @RequiresRoles(value = {"hr", "admin"}, logical = Logical.OR)
    @DeleteMapping("/admin/{id}")
    public void delete(@PathVariable("id") Long id) {
        jobPositionRepository.deleteById(id);
    }

    /** 空字符串表示清空。 */
    private static String text(String value, String label, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.trim();
        if (text.length() > maxLength) {
            throw new IllegalArgumentException(label + "不能超过" + maxLength + "个字符");
        }
        return text;
    }

    private static String workMode(String value) {
        String mode = text(value, "办公方式", 16);
        if (mode != null && !WORK_MODES.contains(mode)) {
            throw new IllegalArgumentException("办公方式只能是 ONSITE、HYBRID 或 REMOTE");
        }
        return mode;
    }
}
