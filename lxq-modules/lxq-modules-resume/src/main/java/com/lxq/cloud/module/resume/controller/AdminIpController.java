package com.lxq.cloud.module.resume.controller;

import com.lxq.cloud.module.resume.entity.Candidate;
import com.lxq.cloud.module.resume.entity.IpRecord;
import com.lxq.cloud.module.resume.repository.CandidateFlowSummary;
import com.lxq.cloud.module.resume.repository.CandidateRepository;
import com.lxq.cloud.module.resume.repository.IpRecordRepository;
import com.lxq.cloud.module.resume.service.IpService;
import com.lxq.common.security.annotation.RequiresLogin;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 后台 IP 管理：IP 列表（含该 IP 的求职者）、封禁 / 解封。
 * 全部接口需登录（原自研拦截器保护 /api/admin/**，现改为方法级 @RequiresLogin）。
 */
@RestController
@RequestMapping("/api/admin/ips")
@RequiredArgsConstructor
public class AdminIpController {

    private final IpRecordRepository ipRecordRepository;
    private final CandidateRepository candidateRepository;
    private final IpService ipService;

    /**
     * IP 列表（分页 + 条件查询）
     *
     * @param page   页码（从 1 开始）
     * @param size   每页条数
     * @param ip     IP 关键字（模糊匹配，可空）
     * @param banned 封禁状态（true=已封禁 / false=正常，可空）
     */
    @RequiresLogin
    @GetMapping
    public Map<String, Object> list(@RequestParam(name = "page", defaultValue = "1") int page,
                                    @RequestParam(name = "size", defaultValue = "10") int size,
                                    @RequestParam(name = "ip", required = false) String ip,
                                    @RequestParam(name = "banned", required = false) Boolean banned) {
        List<IpRecord> filtered = ipRecordRepository.findAllByOrderByLastSeenAtDesc().stream()
                .filter(r -> ip == null || ip.isBlank() || r.getIp().contains(ip.trim()))
                .filter(r -> banned == null || banned.equals(r.getBanned()))
                .toList();
        int total = filtered.size();
        int from = Math.min(Math.max(0, (page - 1) * size), total);
        int to = Math.min(from + size, total);
        List<Map<String, Object>> records = filtered.subList(from, to).stream()
                .map(r -> {
                    Map<String, Object> row = new HashMap<>();
                    row.put("ip", r.getIp());
                    row.put("submitCount", r.getSubmitCount());
                    row.put("firstSeenAt", r.getFirstSeenAt());
                    row.put("lastSeenAt", r.getLastSeenAt());
                    row.put("banned", r.getBanned());
                    row.put("banReason", r.getBanReason());
                    row.put("bannedAt", r.getBannedAt());
                    List<Candidate> candidates = candidateRepository.findByIp(r.getIp());
                    row.put("candidateCount", candidates.size());
                    row.put("candidateNames", candidates.stream().map(Candidate::getName).limit(5).toList());
                    return row;
                })
                .toList();
        return Map.of("total", total, "page", page, "size", size, "records", records);
    }

    /** 某 IP 下的求职者明细（含流程状态/评级） */
    @RequiresLogin
    @GetMapping("/candidates")
    public List<Map<String, Object>> candidates(@RequestParam("ip") String ip) {
        return candidateRepository.findFlowSummariesByIp(ip).stream()
                .map(CandidateFlowSummary::toResponse)
                .toList();
    }

    /** 封禁 IP。body: {ip, reason} */
    @RequiresLogin
    @PostMapping("/ban")
    public Map<String, Object> ban(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String ip = requireIp(body.get("ip"));
        if (ipService.isLocal(ip)) {
            throw new IllegalArgumentException("不能封禁本机地址");
        }
        if (ip.equals(ipService.resolveIp(request))) {
            throw new IllegalArgumentException("不能封禁当前登录使用的 IP");
        }
        ipService.ban(ip, body.getOrDefault("reason", ""));
        return Map.of("banned", true);
    }

    /** 解封 IP。body: {ip} */
    @RequiresLogin
    @PostMapping("/unban")
    public Map<String, Object> unban(@RequestBody Map<String, String> body) {
        ipService.unban(requireIp(body.get("ip")));
        return Map.of("banned", false);
    }

    private String requireIp(String ip) {
        if (ip == null || ip.isBlank() || ip.length() > 64) {
            throw new IllegalArgumentException("IP 地址不合法");
        }
        return ip.trim();
    }
}
