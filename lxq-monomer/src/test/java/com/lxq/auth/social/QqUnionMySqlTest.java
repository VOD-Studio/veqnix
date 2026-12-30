package com.lxq.auth.social;

import com.lxq.common.core.exception.ServiceException;
import com.lxq.common.security.utils.SecurityUtils;
import com.lxq.system.api.domain.SocialIdentity;
import com.lxq.system.api.domain.SysUser;
import com.lxq.system.mapper.SysUserSocialMapper;
import com.lxq.system.service.ISysConfigService;
import com.lxq.system.service.ISysUserService;
import com.lxq.system.service.impl.SysUserBindingService;
import com.lxq.system.service.impl.SysUserSocialService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 仅连接本机隔离测试库，整组用例只操作当前连接的临时表。 */
@EnabledIfEnvironmentVariable(named = "QQ_TEST_MYSQL_PORT", matches = "[0-9]{4,5}")
class QqUnionMySqlTest
{
    private static final String SCOPE = "12345:67890";
    private static final String UID = "UID_" + "a".repeat(32);
    private static final String HASH = SecurityUtils.encryptPassword("Fixture123");
    private final SocialIdentity web = identity("qq", "web", UID);
    private final SocialIdentity mobile = identity("qqandroid", "app", UID);
    private final ISysUserService users = mock(ISysUserService.class);
    private final ISysConfigService config = mock(ISysConfigService.class);
    private SingleConnectionDataSource ds;
    private TransactionTemplate tx;
    private SysUserSocialService accounts;
    private SysUserSocialMapper mapper;

    private static SocialIdentity identity(String provider, String openId, String unionId)
    {
        return new SocialIdentity(provider, provider.equals("qq") ? "12345" : "67890", openId, "", "", "2",
                new SocialIdentity.QqUnion(SCOPE, unionId));
    }

    @BeforeEach
    void prepare() throws Exception
    {
        ds = new SingleConnectionDataSource("jdbc:mysql://127.0.0.1:" + System.getenv("QQ_TEST_MYSQL_PORT")
                + "/qq_union_test", System.getenv("QQ_TEST_MYSQL_USER"), System.getenv("QQ_TEST_MYSQL_PASSWORD"), true);
        var jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TEMPORARY TABLE sys_user (user_id BIGINT PRIMARY KEY, user_name VARCHAR(64), "
                + "email VARCHAR(64), email_verified CHAR(1), password VARCHAR(255), status CHAR(1), del_flag CHAR(1))");
        jdbc.update("INSERT INTO sys_user VALUES (1,'one','','0',?,'0','0'),(2,'two','','0',?,'0','0')", HASH, HASH);
        String schema = Files.readString(Path.of("../sql/monomer/migrations/V080__social_login_identities.sql"));
        jdbc.execute(schema.substring(0, schema.indexOf(';')).replace("CREATE TABLE IF NOT EXISTS", "CREATE TEMPORARY TABLE"));
        var factory = new SqlSessionFactoryBean();
        factory.setDataSource(ds);
        var sessions = factory.getObject();
        sessions.getConfiguration().addMapper(SysUserSocialMapper.class);
        mapper = new SqlSessionTemplate(sessions).getMapper(SysUserSocialMapper.class);
        accounts = new SysUserSocialService(mapper, users, config);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
    }

    @AfterEach
    void close()
    {
        ds.destroy();
    }

    private Long login(SocialIdentity identity)
    {
        return tx.execute(status -> accounts.resolveQqLogin(identity, true));
    }

    @Test
    void migrateWebFirstThenLoginOnAndroidAndUnlinkBoth()
    {
        mapper.insert(web, 1L);
        assertEquals(1L, tx.<Long>execute(s -> accounts.resolveQqLogin(web, false)));
        assertTrue(accounts.hasProvider(1L, "qqunion", SCOPE));
        assertThrows(ServiceException.class, () -> tx.execute(s -> accounts.resolveQqLogin(mobile, false)));
        assertNull(accounts.findUserId(mobile));
        assertEquals(1L, login(mobile));
        assertEquals(1L, login(mobile));
        assertEquals(1L, accounts.findUserId(mobile));
        assertEquals(2, mapper.listByUserId(1L).size());
        assertEquals(1, new SysUserBindingService(mapper, null).listSocial(1L).size());
        assertThrows(ServiceException.class, () -> tx.execute(s -> accounts.unlink(1L, "qq", "12345", "changed")));
        assertEquals(Boolean.TRUE, tx.execute(s -> accounts.unlink(1L, "qq", "12345", HASH)));
        assertTrue(mapper.lockQqKeys(1L).isEmpty());
        assertNull(login(mobile));
    }

    @Test
    void mobileBindingWorksOnWebAndDuplicateUnionRollsBackOtherOpenId()
    {
        assertEquals(Boolean.TRUE, tx.execute(s -> accounts.bind(1L, mobile, HASH)));
        assertThrows(ServiceException.class, () -> tx.execute(s -> accounts.bind(2L, web, HASH)));
        assertTrue(mapper.lockQqKeys(2L).isEmpty());
        assertEquals(1L, login(web));
        assertThrows(ServiceException.class, () -> login(identity("qq", "web", "b".repeat(36))));
        assertThrows(ServiceException.class, () -> login(identity("qq", "another", UID)));
        var admin = new SysUserBindingService(mapper, null);
        tx.executeWithoutResult(s -> admin.unlinkSocial(1L, "qq"));
        assertTrue(mapper.lockQqKeys(1L).isEmpty());
    }

    @Test
    void noUnionAllowsOnlyExistingOpenIdAndLegacyDoubleBindingsStaySeparate()
    {
        var missing = identity("qq", "web", null);
        assertThrows(ServiceException.class, () -> login(missing));
        assertThrows(ServiceException.class, () -> tx.execute(s -> accounts.bind(1L, missing, HASH)));
        mapper.insert(web, 1L);
        assertEquals(1L, login(missing));
        mapper.insert(mobile, 1L);
        assertEquals(1L, login(web));
        assertEquals(1L, login(mobile));
        assertFalse(accounts.hasProvider(1L, "qqunion", SCOPE));
        assertNull(login(identity("qqandroid", "web", UID)));
    }

    @Test
    void neverMergeTwoUsersWithConflictingMappings()
    {
        mapper.insert(web, 1L);
        mapper.insert(mobile, 2L);
        assertEquals(1L, login(web));
        assertThrows(ServiceException.class, () -> login(mobile));
        assertEquals(2L, accounts.findUserId(mobile));
        assertEquals(1, mapper.lockQqKeys(2L).size());
    }

    @Test
    void deletedUserReleasesAllChannelsOnlyOnCommit()
    {
        var jdbc = new JdbcTemplate(ds);
        var google = new SocialIdentity("google", "client", "subject", "", "", "2");
        assertEquals(Boolean.TRUE, tx.execute(s -> accounts.bind(1L, mobile, HASH)));
        assertEquals(1L, login(web));
        mapper.insert(google, 1L);
        tx.executeWithoutResult(status -> {
            jdbc.update("UPDATE sys_user SET del_flag='2' WHERE user_id=1");
            assertEquals(4, mapper.deleteForDeletedUsers(1L));
            status.setRollbackOnly();
        });
        assertEquals(1L, login(web));
        assertEquals(1L, accounts.findUserId(google));

        tx.executeWithoutResult(status -> {
            jdbc.update("UPDATE sys_user SET del_flag='2' WHERE user_id=1");
            assertEquals(4, mapper.deleteForDeletedUsers(1L));
        });
        assertNull(login(mobile));
        assertThrows(ServiceException.class, () -> tx.execute(s -> accounts.bind(1L, web, HASH)));
        assertEquals(Boolean.TRUE, tx.execute(s -> accounts.bind(2L, web, HASH)));
        assertEquals(2L, login(mobile));
        assertEquals(Boolean.TRUE, tx.execute(s -> accounts.bind(2L, google, HASH)));
    }

    @Test
    void batchAndMigrationPreserveActiveAndDisabledAccounts() throws Exception
    {
        var jdbc = new JdbcTemplate(ds);
        jdbc.update("UPDATE sys_user SET status='1' WHERE user_id=2");
        jdbc.update("INSERT INTO sys_user (user_id,del_flag) VALUES (3,'2'),(4,'2'),(5,'2')");
        for (long id = 1; id <= 5; id++) mapper.insert(identity("qq", "web" + id, UID), id);
        assertEquals(2, mapper.deleteForDeletedUsers(1L, 2L, 3L, 4L));
        assertEquals(1, mapper.listByUserId(5L).size());
        assertTrue(mapper.listByUserId(3L).isEmpty());
        assertTrue(mapper.listByUserId(4L).isEmpty());

        String migration = Files.readString(Path.of("../sql/monomer/migrations/V108__release_deleted_user_social_bindings.sql"));
        assertEquals(1, jdbc.update(migration));
        assertEquals(0, jdbc.update(migration));
        assertEquals(1, mapper.listByUserId(1L).size());
        assertEquals(1, mapper.listByUserId(2L).size());
        assertTrue(mapper.listByUserId(5L).isEmpty());
    }

    @Test
    void newWebAccountRegistersBothKeysInOneTransaction()
    {
        var user = new SysUser(1L);
        when(config.selectConfigByKey("sys.account.registerUser")).thenReturn("true");
        when(users.registerUser(user)).thenReturn(true);
        assertEquals(1L, tx.<Long>execute(s -> accounts.register(web, user)));
        assertEquals(1L, login(mobile));
        assertEquals(3, mapper.lockQqKeys(1L).size());
    }
}
