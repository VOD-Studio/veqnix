package com.lxq.monomer.config.ds;

import javax.sql.DataSource;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import com.zaxxer.hikari.HikariDataSource;

/**
 * 单体唯一数据源与事务管理器（monomer.datasource → monomer-lxq-cloud）。
 *
 * <p>2026-09-10 六库合并后各模块早已同库，原先仍按模块各建一个 Hikari 池（8 个池合计最多 87 连接打同一个库）
 * 与各自的 DataSourceTransactionManager。现收敛为一个池、一个 JDBC 事务管理器：
 * <ul>
 *   <li>DataSource 以各模块旧 bean 名注册别名（platformDataSource / imDataSource / resumeDataSource …），
 *       各模块 SqlSessionFactory 与 GraphConfig 的 @Qualifier 引用无需改动；</li>
 *   <li>事务管理器同样以旧名注册别名（emailTransactionManager / imTransactionManager …），
 *       业务代码里的 @Transactional(value = "xxxTransactionManager") 无需改动；
 *       跨模块调用由"各开各的连接与事务"变为加入同一事务（原先同一请求两个连接互相锁等待的隐患随之消失）；</li>
 *   <li>各模块 SqlSessionFactory 仍分组保留：platform 为原生 MyBatis + PageHelper，其余为 MyBatis-Plus，
 *       类型别名扫描范围与审计填充各不相同，合并工厂收益小而别名冲突风险大；</li>
 *   <li>简历模块 JPA 仍用独立 JpaTransactionManager（见 ResumeJpaConfig），但连接取自本池。</li>
 * </ul>
 * 连接排序规则不再单独指定（沿用驱动默认；原先仅 im 池带 connectionCollation=utf8mb4_bin）。列与参数比较以列的
 * 排序规则为准，连接排序规则只影响"两边都不是列"的字符串比较；已核对全部 mapper SQL，只有 GROUP_CONCAT 头像与
 * CAST 公告正文这类输出列，没有此类比较。NL2SQL 只读账号池（ai.datasources）由 ai 模块单独注册，与此无关。</p>
 *
 * @author lxq
 */
@Configuration
public class MonomerDataSourceConfig
{
    @Bean(name = { "dataSource", "platformDataSource", "emailDataSource", "aiDataSource", "imDataSource",
            "resumeDataSource", "forumDataSource", "gameDataSource", "musicDataSource" })
    @Primary
    @ConfigurationProperties("monomer.datasource")
    public HikariDataSource dataSource()
    {
        HikariDataSource ds = new HikariDataSource();
        ds.setPoolName("monomer");
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        return ds;
    }

    /** bean 名保持 "transactionManager"：system/gen/job 内的裸 @Transactional 继续走默认 */
    @Bean(name = { "transactionManager", "emailTransactionManager", "aiTransactionManager", "imTransactionManager",
            "forumTransactionManager", "gameTransactionManager", "musicTransactionManager" })
    @Primary
    public DataSourceTransactionManager transactionManager(DataSource dataSource)
    {
        return new DataSourceTransactionManager(dataSource);
    }
}
