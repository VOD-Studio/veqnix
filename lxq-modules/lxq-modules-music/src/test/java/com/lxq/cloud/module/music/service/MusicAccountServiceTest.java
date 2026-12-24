package com.lxq.cloud.module.music.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lxq.cloud.module.music.config.MusicProperties;
import com.lxq.cloud.module.music.entity.MusicAccount;
import com.lxq.cloud.module.music.mapper.MusicAccountMapper;
import com.lxq.cloud.module.music.provider.MusicCapability;
import com.lxq.cloud.module.music.provider.MusicCredential;
import com.lxq.cloud.module.music.provider.MusicProvider;
import com.lxq.cloud.module.music.provider.MusicProviderException;
import com.lxq.cloud.module.music.provider.MusicProviderRegistry;
import com.lxq.cloud.module.music.provider.ProviderModels.Profile;
import com.lxq.cloud.module.music.vo.MusicMembershipVO;
import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.redis.service.RedisService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 失效标记 / 续期回写的并发语义：只作用于本次读到的那份凭据，不能波及请求在途期间重新扫码换上的新绑定。
 */
class MusicAccountServiceTest
{
    private final MusicCredentialCipher cipher = new MusicCredentialCipher("unit-test-credential-key-0123456789");

    private MusicAccountMapper mapper;

    private MusicProvider provider;

    private MusicAccountService service;

    @BeforeAll
    static void initTableInfo()
    {
        // Lambda 条件构造器按实体元数据解析列名，单测里手动初始化一次
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), MusicAccount.class);
    }

    @BeforeEach
    void setUp()
    {
        mapper = mock(MusicAccountMapper.class);
        provider = mock(MusicProvider.class);
        when(provider.code()).thenReturn("netease");
        MusicProperties properties = new MusicProperties();
        MusicProperties.Provider config = new MusicProperties.Provider();
        config.setEnabled(true);
        properties.setProviders(Map.of("netease", config));
        MusicProviderRegistry registry = new MusicProviderRegistry(List.of(provider), properties);
        service = new MusicAccountService(registry, mapper, cipher, mock(RedisService.class));
    }

    @Test
    void membershipOnlyUsesTheCurrentActiveAccount()
    {
        when(provider.supports(MusicCapability.MEMBERSHIP)).thenReturn(true);
        MusicAccount account = account("current-cookie");
        when(mapper.selectOne(any())).thenReturn(account);
        when(provider.membership(new MusicCredential("current-cookie")))
                .thenReturn(new MusicMembershipVO("1", true, 3000L), new MusicMembershipVO("2", true, 4000L));
        assertEquals(new MusicMembershipVO("1", true, 3000L), service.membership(42L, "netease"));
        assertEquals(new MusicMembershipVO("1", null, null), service.membership(42L, "netease"));
        account.setStatus(MusicAccount.STATUS_EXPIRED);
        assertThrows(ServiceException.class, () -> service.membership(42L, "netease"));
        verify(provider, times(2)).membership(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void markExpiredOnlyMatchesTheCredentialItObserved()
    {
        MusicAccount account = account("old-cookie");

        service.markExpired(account);

        ArgumentCaptor<Wrapper<MusicAccount>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).update(isNull(), captor.capture());
        String where = captor.getValue().getSqlSegment();
        assertTrue(where.contains("id"), where);
        assertTrue(where.contains("credential_enc"), "必须带凭据快照条件，否则会把新绑定误标失效：" + where);
        verify(mapper, never()).updateById(any(MusicAccount.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void refreshWritesBackOnlyIfCredentialUnchanged()
    {
        MusicAccount account = account("old-cookie");
        MusicCredential renewed = new MusicCredential("renewed-cookie");
        when(provider.refresh(any())).thenReturn(renewed);
        when(provider.profile(renewed)).thenReturn(new Profile("1", "nick", ""));
        when(mapper.selectList(any())).thenReturn(List.of(account));

        service.refreshAll();

        ArgumentCaptor<Wrapper<MusicAccount>> captor = ArgumentCaptor.forClass(Wrapper.class);
        ArgumentCaptor<MusicAccount> entity = ArgumentCaptor.forClass(MusicAccount.class);
        verify(mapper).update(entity.capture(), captor.capture());
        assertTrue(captor.getValue().getSqlSegment().contains("credential_enc"));
        assertEquals("renewed-cookie", cipher.decrypt(entity.getValue().getCredentialEnc()).value());
        verify(mapper, never()).updateById(any(MusicAccount.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void refreshRejectedByUpstreamMarksExpiredConditionally()
    {
        MusicAccount account = account("old-cookie");
        when(provider.refresh(any())).thenThrow(
                new MusicProviderException(MusicProviderException.Reason.UNAUTHORIZED, "code=301"));
        when(mapper.selectList(any())).thenReturn(List.of(account));

        service.refreshAll();

        ArgumentCaptor<Wrapper<MusicAccount>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).update(isNull(), captor.capture());
        assertTrue(captor.getValue().getSqlSegment().contains("credential_enc"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void refreshReadsAccountsInBoundedPagesUsingTheLastId()
    {
        MusicAccount first = account("old-cookie");
        MusicCredential renewed = new MusicCredential("renewed-cookie");
        when(provider.refresh(any())).thenReturn(renewed);
        when(provider.profile(renewed)).thenReturn(new Profile("1", "nick", ""));
        List<MusicAccount> page = LongStream.iterate(110, id -> id - 1).limit(100).mapToObj(id -> {
            MusicAccount account = new MusicAccount();
            account.setId(id);
            account.setProvider(first.getProvider());
            account.setUserId(first.getUserId());
            account.setCredentialEnc(first.getCredentialEnc());
            return account;
        }).toList();
        when(mapper.selectList(any())).thenReturn(page, List.of(first));

        service.refreshAll();

        ArgumentCaptor<LambdaQueryWrapper<MusicAccount>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(mapper, times(2)).selectList(captor.capture());
        assertTrue(captor.getAllValues().get(0).getSqlSegment().contains("ORDER BY id DESC LIMIT 100"));
        LambdaQueryWrapper<MusicAccount> next = captor.getAllValues().get(1);
        assertTrue(next.getSqlSegment().contains("id <"));
        assertTrue(next.getParamNameValuePairs().containsValue(11L));
        verify(provider, times(101)).refresh(any());
    }

    private MusicAccount account(String cookie)
    {
        MusicAccount account = new MusicAccount();
        account.setId(7L);
        account.setUserId(42L);
        account.setProvider("netease");
        account.setProviderUserId("1");
        account.setStatus(MusicAccount.STATUS_ACTIVE);
        account.setCredentialEnc(cipher.encrypt(new MusicCredential(cookie)));
        return account;
    }
}
