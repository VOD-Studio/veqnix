package com.lxq.cloud.module.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lxq.cloud.module.music.entity.MusicAccount;
import com.lxq.cloud.module.music.mapper.MusicAccountMapper;
import com.lxq.cloud.module.music.provider.MusicCapability;
import com.lxq.cloud.module.music.provider.MusicCredential;
import com.lxq.cloud.module.music.provider.MusicProvider;
import com.lxq.cloud.module.music.provider.MusicProviderException;
import com.lxq.cloud.module.music.provider.MusicProviderRegistry;
import com.lxq.cloud.module.music.provider.ProviderModels.Profile;
import com.lxq.cloud.module.music.provider.ProviderModels.QrCheck;
import com.lxq.cloud.module.music.provider.ProviderModels.QrTicket;
import com.lxq.cloud.module.music.vo.MusicAccountAdminVO;
import com.lxq.cloud.module.music.vo.MusicAccountVO;
import com.lxq.cloud.module.music.vo.MusicMembershipVO;
import com.lxq.cloud.module.music.vo.MusicPageResult;
import com.lxq.cloud.module.music.vo.MusicQrcodeCheckVO;
import com.lxq.cloud.module.music.vo.MusicQrcodeVO;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 音乐平台账号绑定：扫码登录 → 平台凭据 AES-GCM 加密入库 → 按需解密携带调用上游。
 *
 * <p>二维码 key 绑定发起者（Redis 5 分钟），他人拿到 key 也无法把账号绑到自己名下。
 * 平台登录态需要定期续期，本服务每日凌晨对全部正常绑定显式 refresh 并回写新凭据。
 * 凭据只在本服务内解密，任何接口、日志都不出现明文。</p>
 *
 * @author lxq
 */
@Service
public class MusicAccountService
{
    private static final Logger log = LoggerFactory.getLogger(MusicAccountService.class);

    private static final String QR_KEY = "music:qr:";

    private static final int QR_TTL_SECONDS = 300;
    private static final int REFRESH_BATCH_SIZE = 100;

    private final MusicProviderRegistry registry;

    private final MusicAccountMapper accountMapper;

    private final MusicCredentialCipher cipher;

    private final RedisService redisService;

    /** 用户绑定与可用凭据。失效绑定仍保留身份，普通曲库查询可按匿名读取。 */
    public record Binding(MusicAccount account, MusicCredential credential)
    {
        public static final Binding ANONYMOUS = new Binding(null, MusicCredential.ANONYMOUS);

        public boolean anonymous()
        {
            return credential.anonymous();
        }

        public boolean expired()
        {
            return account != null && anonymous();
        }
    }

    public MusicAccountService(MusicProviderRegistry registry, MusicAccountMapper accountMapper,
            MusicCredentialCipher cipher, RedisService redisService)
    {
        this.registry = registry;
        this.accountMapper = accountMapper;
        this.cipher = cipher;
        this.redisService = redisService;
    }

    public MusicAccountVO current(Long userId, String providerCode)
    {
        MusicProvider provider = registry.require(providerCode);
        return toVO(provider, find(userId, provider.code()));
    }

    /** 独立查询，避免上游会员接口超时阻塞曲库或影响登录状态。 */
    public MusicMembershipVO membership(Long userId, String providerCode)
    {
        MusicProvider provider = registry.require(providerCode, MusicCapability.MEMBERSHIP);
        Binding binding = requireBinding(userId, provider.code());
        String id = binding.account().getProviderUserId();
        MusicMembershipVO result = call(() -> provider.membership(binding.credential()));
        if (result.providerUserId() != null && !result.providerUserId().equals(id))
        {
            return new MusicMembershipVO(id, null, null);
        }
        return new MusicMembershipVO(id, result.member(), result.expiresAt());
    }

    /**
     * 调用上游用的凭据：未绑定/已失效/无法解密时按匿名（解密失败同时标记失效，提示用户重新扫码）。
     */
    public Binding binding(Long userId, String providerCode)
    {
        if (userId == null || userId <= 0 || !cipher.available())
        {
            return Binding.ANONYMOUS;
        }
        MusicAccount account = find(userId, providerCode);
        if (account == null)
        {
            return Binding.ANONYMOUS;
        }
        if (!MusicAccount.STATUS_ACTIVE.equals(account.getStatus()))
        {
            return new Binding(account, MusicCredential.ANONYMOUS);
        }
        try
        {
            return new Binding(account, cipher.decrypt(account.getCredentialEnc()));
        }
        catch (ServiceException e)
        {
            log.warn("[Music] 用户 {} 的 {} 凭据无法解密，已标记失效", userId, providerCode);
            markExpired(account);
            return new Binding(account, MusicCredential.ANONYMOUS);
        }
    }

    /** 需要登录的功能：必须有正常绑定 */
    public Binding requireBinding(Long userId, String providerCode)
    {
        MusicAccount account = find(userId, providerCode);
        if (account == null)
        {
            throw new ServiceException("请先在云音乐页面扫码绑定" + registry.require(providerCode).displayName() + "账号");
        }
        Binding binding = binding(userId, providerCode);
        if (binding.anonymous())
        {
            throw new ServiceException(registry.require(providerCode).displayName() + "登录已失效，请重新扫码绑定");
        }
        return binding;
    }

    /**
     * 上游判定凭据失效：落库标记，后续请求按匿名执行，页面提示重新扫码。
     *
     * <p>条件更新：只有库里仍是本次请求读到的那份凭据才标记。请求在途期间用户重新扫码（同一行被换上新凭据）时，
     * 旧凭据的失效结论不能落到新绑定上——否则刚绑好的账号会立刻显示"登录已失效"。</p>
     */
    public void markExpired(MusicAccount account)
    {
        if (account == null || account.getId() == null)
        {
            return;
        }
        int rows = accountMapper.update(null, new LambdaUpdateWrapper<MusicAccount>()
                .set(MusicAccount::getStatus, MusicAccount.STATUS_EXPIRED)
                .eq(MusicAccount::getId, account.getId())
                .eq(MusicAccount::getCredentialEnc, account.getCredentialEnc()));
        if (rows > 0)
        {
            log.info("[Music] 绑定 {} 登录态失效已标记", account.getId());
        }
    }

    public MusicQrcodeVO startQrLogin(Long userId, String providerCode)
    {
        MusicProvider provider = registry.require(providerCode, MusicCapability.QR_LOGIN);
        requireCipher();
        QrTicket ticket = call(provider::createQrLogin);
        redisService.setCacheObject(qrKey(provider.code(), ticket.key()), String.valueOf(userId), (long) QR_TTL_SECONDS,
                TimeUnit.SECONDS);
        MusicQrcodeVO vo = new MusicQrcodeVO();
        vo.setKey(ticket.key());
        vo.setUrl(ticket.url());
        vo.setQrImage(MusicQrRenderer.toDataUrl(ticket.url()));
        vo.setExpireSeconds(QR_TTL_SECONDS);
        return vo;
    }

    public MusicQrcodeCheckVO checkQrLogin(Long userId, String providerCode, String key)
    {
        MusicProvider provider = registry.require(providerCode, MusicCapability.QR_LOGIN);
        MusicQrcodeCheckVO result = new MusicQrcodeCheckVO();
        String redisKey = key == null || key.isBlank() ? null : qrKey(provider.code(), key);
        String owner = redisKey == null ? null : redisService.getCacheObject(redisKey);
        if (owner == null)
        {
            result.setStatus("EXPIRED");
            result.setMessage("二维码已过期，请刷新");
            return result;
        }
        if (!owner.equals(String.valueOf(userId)))
        {
            throw new ServiceException("二维码不属于当前用户");
        }
        QrCheck check = call(() -> provider.checkQrLogin(key));
        result.setStatus(check.status().name());
        switch (check.status())
        {
            case WAITING -> result.setMessage("请使用" + provider.displayName() + " App 扫码");
            case SCANNED -> result.setMessage("已扫码，请在手机上确认登录");
            case CONFIRMED ->
            {
                redisService.deleteObject(redisKey);
                result.setMessage("绑定成功");
                result.setAccount(toVO(provider, saveBinding(userId, provider, check.credential(), check.profile())));
            }
            case EXPIRED ->
            {
                redisService.deleteObject(redisKey);
                result.setMessage("二维码已过期，请刷新");
            }
        }
        return result;
    }

    private MusicAccount saveBinding(Long userId, MusicProvider provider, MusicCredential credential, Profile profile)
    {
        MusicAccount existing = find(userId, provider.code());
        if (existing != null)
        {
            // 换号或重新登录：旧会话尽力登出（每次扫码是独立会话，不影响他人）
            logoutQuietly(provider, existing);
        }
        LocalDateTime now = LocalDateTime.now();
        MusicAccount account = existing != null ? existing : new MusicAccount();
        account.setUserId(userId);
        account.setProvider(provider.code());
        account.setProviderUserId(profile.userId());
        account.setNickname(truncate(profile.nickname(), 100));
        account.setAvatarUrl(truncate(profile.avatarUrl(), 500));
        account.setCredentialEnc(cipher.encrypt(credential));
        account.setStatus(MusicAccount.STATUS_ACTIVE);
        account.setBindTime(now);
        account.setLastRefreshTime(now);
        // 置空交给数据库：沿用旧值回写会让 update_time 的 ON UPDATE CURRENT_TIMESTAMP 不生效
        account.setCreateTime(null);
        account.setUpdateTime(null);
        try
        {
            if (existing == null)
            {
                accountMapper.insert(account);
            }
            else
            {
                accountMapper.updateById(account);
            }
        }
        catch (DuplicateKeyException e)
        {
            // 两个标签页同时确认：以先落库者为准
            throw new ServiceException("绑定冲突，请刷新页面后重试");
        }
        log.info("[Music] 用户 {} 绑定 {} 账号 {}", userId, provider.code(), profile.userId());
        return account;
    }

    public void unbind(Long userId, String providerCode)
    {
        MusicProvider provider = registry.require(providerCode);
        MusicAccount account = find(userId, provider.code());
        if (account == null)
        {
            return;
        }
        accountMapper.deleteById(account.getId());
        logoutQuietly(provider, account);
    }

    public MusicAccountVO refresh(Long userId, String providerCode)
    {
        MusicProvider provider = registry.require(providerCode);
        MusicAccount account = find(userId, provider.code());
        if (account == null)
        {
            throw new ServiceException("尚未绑定" + provider.displayName() + "账号");
        }
        refreshOne(provider, account);
        return toVO(provider, find(userId, provider.code()));
    }

    @Scheduled(cron = "${music.refresh-cron:0 30 4 * * ?}")
    public void refreshAll()
    {
        if (!cipher.available())
        {
            return;
        }
        Long beforeId = null;
        long ok = 0;
        long total = 0;
        List<MusicAccount> accounts;
        do
        {
            accounts = accountMapper.selectList(new LambdaQueryWrapper<MusicAccount>()
                    .select(MusicAccount::getId, MusicAccount::getUserId, MusicAccount::getProvider,
                            MusicAccount::getCredentialEnc)
                    .eq(MusicAccount::getStatus, MusicAccount.STATUS_ACTIVE)
                    .lt(beforeId != null, MusicAccount::getId, beforeId)
                    .orderByDesc(MusicAccount::getId)
                    .last("LIMIT " + REFRESH_BATCH_SIZE));
            for (MusicAccount account : accounts)
            {
                beforeId = account.getId();
                if (registry.isEnabled(account.getProvider()) && refreshOne(registry.require(account.getProvider()), account))
                {
                    ok++;
                }
            }
            total += accounts.size();
        }
        while (accounts.size() == REFRESH_BATCH_SIZE);
        if (total > 0)
        {
            log.info("[Music] 每日续期完成 {}/{}", ok, total);
        }
    }

    /** 续期并校验：refresh 回写新凭据，再取一次资料确认仍在登录态（同时刷新昵称头像快照） */
    private boolean refreshOne(MusicProvider provider, MusicAccount account)
    {
        MusicCredential credential;
        try
        {
            credential = cipher.decrypt(account.getCredentialEnc());
        }
        catch (ServiceException e)
        {
            markExpired(account);
            return false;
        }
        try
        {
            MusicCredential renewed = provider.refresh(credential);
            Profile profile = provider.profile(renewed);
            MusicAccount update = new MusicAccount();
            update.setId(account.getId());
            update.setCredentialEnc(cipher.encrypt(renewed));
            update.setNickname(truncate(profile.nickname(), 100));
            update.setAvatarUrl(truncate(profile.avatarUrl(), 500));
            update.setStatus(MusicAccount.STATUS_ACTIVE);
            update.setLastRefreshTime(LocalDateTime.now());
            // 同 markExpired：续期期间用户重新扫码换了凭据，就不能拿旧会话续出来的 cookie 覆盖新绑定
            accountMapper.update(update, new LambdaUpdateWrapper<MusicAccount>()
                    .eq(MusicAccount::getId, account.getId())
                    .eq(MusicAccount::getCredentialEnc, account.getCredentialEnc()));
            return true;
        }
        catch (MusicProviderException e)
        {
            if (e.is(MusicProviderException.Reason.UNAUTHORIZED))
            {
                markExpired(account);
            }
            else
            {
                log.warn("[Music] 续期失败 userId={} provider={} reason={}", account.getUserId(), account.getProvider(),
                        e.getReason());
            }
            return false;
        }
    }

    // ============ 后台 ============

    public MusicPageResult<MusicAccountAdminVO> adminPage(long pageNum, long pageSize, String keyword, String status,
            String provider)
    {
        long safePage = Math.max(1, pageNum);
        long safeSize = Math.min(100, Math.max(1, pageSize));
        Page<MusicAccountAdminVO> page = accountMapper.selectAdminPage(new Page<>(safePage, safeSize), blankToNull(keyword),
                blankToNull(status), blankToNull(provider));
        return new MusicPageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize(),
                page.getCurrent() < page.getPages());
    }

    public void adminUnbind(List<Long> ids)
    {
        if (ids == null || ids.isEmpty())
        {
            throw new ServiceException("请选择要解绑的账号");
        }
        List<MusicAccount> accounts = accountMapper.selectBatchIds(ids);
        if (accounts.isEmpty())
        {
            return;
        }
        accountMapper.deleteByIds(accounts.stream().map(MusicAccount::getId).toList());
        accounts.stream().filter(a -> registry.isEnabled(a.getProvider()))
                .forEach(a -> logoutQuietly(registry.require(a.getProvider()), a));
    }

    public long countByStatus(String status)
    {
        return accountMapper.selectCount(new LambdaQueryWrapper<MusicAccount>().eq(MusicAccount::getStatus, status));
    }

    public boolean credentialKeyConfigured()
    {
        return cipher.available();
    }

    // ============ 内部 ============

    private MusicAccount find(Long userId, String providerCode)
    {
        if (userId == null)
        {
            return null;
        }
        return accountMapper.selectOne(new LambdaQueryWrapper<MusicAccount>()
                .eq(MusicAccount::getUserId, userId)
                .eq(MusicAccount::getProvider, providerCode));
    }

    private void logoutQuietly(MusicProvider provider, MusicAccount account)
    {
        try
        {
            provider.logout(cipher.decrypt(account.getCredentialEnc()));
        }
        catch (RuntimeException e)
        {
            log.debug("[Music] 上游登出失败（本地绑定已处理）: {}", e.getMessage());
        }
    }

    private void requireCipher()
    {
        if (!cipher.available())
        {
            throw new ServiceException("云音乐未配置凭据加密密钥，暂不能绑定平台账号，请联系管理员");
        }
    }

    private MusicAccountVO toVO(MusicProvider provider, MusicAccount account)
    {
        MusicAccountVO vo = new MusicAccountVO();
        vo.setServiceEnabled(registry.anyEnabled());
        vo.setBindable(cipher.available() && provider.supports(MusicCapability.QR_LOGIN));
        vo.setProvider(provider.code());
        vo.setProviderName(provider.displayName());
        if (account == null)
        {
            return vo;
        }
        vo.setBound(true);
        vo.setStatus(account.getStatus());
        vo.setProviderUserId(account.getProviderUserId());
        vo.setNickname(account.getNickname());
        vo.setAvatarUrl(account.getAvatarUrl());
        vo.setBindTime(account.getBindTime());
        vo.setLastRefreshTime(account.getLastRefreshTime());
        return vo;
    }

    private static String qrKey(String provider, String key)
    {
        return QR_KEY + provider + ":" + key;
    }

    private static String blankToNull(String value)
    {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String truncate(String value, int max)
    {
        return value != null && value.length() > max ? value.substring(0, max) : value;
    }

    private static <T> T call(java.util.function.Supplier<T> supplier)
    {
        try
        {
            return supplier.get();
        }
        catch (MusicProviderException e)
        {
            throw new ServiceException(e.userMessage());
        }
    }
}
