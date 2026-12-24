package com.lxq.cloud.module.resume.service;

import com.lxq.cloud.module.resume.entity.IpRecord;
import com.lxq.cloud.module.resume.repository.IpRecordRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * IP 记录与封禁服务。
 * 封禁状态走内存缓存（ban/unban 时主动更新），避免每个请求都查库。
 */
@Service
@RequiredArgsConstructor
public class IpService {

    private final IpRecordRepository ipRecordRepository;

    /** ip -> 是否封禁。miss 时查库回填；ban/unban 时同步更新 */
    private final Map<String, Boolean> banCache = new ConcurrentHashMap<>();

    /**
     * 解析真实客户端 IP：优先反向代理头（X-Forwarded-For / X-Real-IP），兜底 remoteAddr
     */
    public String resolveIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            for (String part : xff.split(",")) {
                String ip = part.trim();
                if (!ip.isEmpty() && !"unknown".equalsIgnoreCase(ip)) {
                    return ip;
                }
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank() && !"unknown".equalsIgnoreCase(realIp)) {
            return realIp.trim();
        }
        return request.getRemoteAddr();
    }

    /** 本机地址永不封禁（防止本地调试把自己锁在系统外） */
    public boolean isLocal(String ip) {
        return "127.0.0.1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip) || "::1".equals(ip);
    }

    /** 记录一次简历提交（首次自动建档，后续累加次数并刷新最近时间） */
    @Transactional("resumeTransactionManager")
    public void recordSubmit(String ip) {
        if (ip == null || ip.isBlank()) {
            return;
        }
        IpRecord record = ipRecordRepository.findByIp(ip).orElseGet(() -> {
            IpRecord r = new IpRecord();
            r.setIp(ip);
            r.setFirstSeenAt(LocalDateTime.now());
            return r;
        });
        record.setSubmitCount((record.getSubmitCount() == null ? 0 : record.getSubmitCount()) + 1);
        record.setLastSeenAt(LocalDateTime.now());
        ipRecordRepository.save(record);
    }

    public boolean isBanned(String ip) {
        if (ip == null || isLocal(ip)) {
            return false;
        }
        return banCache.computeIfAbsent(ip,
                k -> ipRecordRepository.findByIp(k).map(IpRecord::getBanned).orElse(false));
    }

    /** 封禁（记录不存在则建档，便于封禁"还没提交过"的 IP） */
    @Transactional("resumeTransactionManager")
    public void ban(String ip, String reason) {
        IpRecord record = ipRecordRepository.findByIp(ip).orElseGet(() -> {
            IpRecord r = new IpRecord();
            r.setIp(ip);
            r.setFirstSeenAt(LocalDateTime.now());
            r.setLastSeenAt(LocalDateTime.now());
            return r;
        });
        record.setBanned(true);
        record.setBanReason(reason);
        record.setBannedAt(LocalDateTime.now());
        ipRecordRepository.save(record);
        banCache.put(ip, true);
    }

    /** 解封 */
    @Transactional("resumeTransactionManager")
    public void unban(String ip) {
        ipRecordRepository.findByIp(ip).ifPresent(record -> {
            record.setBanned(false);
            record.setBanReason(null);
            record.setBannedAt(null);
            ipRecordRepository.save(record);
        });
        banCache.put(ip, false);
    }
}
