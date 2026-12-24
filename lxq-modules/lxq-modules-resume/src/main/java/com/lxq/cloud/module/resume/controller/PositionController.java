package com.lxq.cloud.module.resume.controller;

import com.lxq.cloud.module.resume.dto.PopularPosition;
import com.lxq.cloud.module.resume.entity.JobPosition;
import com.lxq.cloud.module.resume.repository.JobPositionRepository;
import com.lxq.common.security.annotation.Logical;
import com.lxq.common.security.annotation.RequiresLogin;
import com.lxq.common.security.annotation.RequiresRoles;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 岗位接口：求职者端公开查询启用岗位；管理端 CRUD 需登录且具备 HR人事/管理员角色（/admin/**）
 */
@RestController
@RequestMapping("/api/positions")
@RequiredArgsConstructor
public class PositionController {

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
}
