package com.lxq.cloud.module.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 微服务配置项（Nacos: lxq-modules-ai-dev.yml 的 ai.* 节）
 *
 * @author lxq
 */
@Component
@ConfigurationProperties(prefix = "ai")
public class AiProperties
{
    /** 每轮工具预算及补查。两个入口共享，保留服务端硬上限。 */
    private final Investigation investigation = new Investigation();

    public Investigation getInvestigation() { return investigation; }

    @Data
    public static class Investigation
    {
        private int normalTools = 8;
        private int deepTools = 12;
        private int complexTools = 16;
        private boolean verify = true;
        private int evidenceChars = 16000;
    }

    /** Kimi 对话配置 */
    private Kimi kimi = new Kimi();

    /** NL2SQL 安全配置 */
    private Sql sql = new Sql();

    /** 多模态附件配置 */
    private Attachment attachment = new Attachment();

    /** 多业务库数据源（NL2SQL 可查询范围） */
    private Map<String, Datasource> datasources = new LinkedHashMap<>();

    /** 知识库检索与门控 */
    private Knowledge knowledge = new Knowledge();

    /** 意图兜底：关键词未命中时让模型自己做一次轻量意图判断（只决定挂不挂工具，不改数据边界） */
    private IntentFallback intentFallback = new IntentFallback();

    @Data
    public static class Kimi
    {
        /** 上下文窗口（最近 N 条消息） */
        private int contextWindow = 20;

        /** 触发上下文压缩的消息数阈值 */
        private int summaryThreshold = 40;

        /** 流式回答超时（秒） */
        private int timeoutSeconds = 120;
    }

    @Data
    public static class Sql
    {
        /** 单次查询最大返回行数 */
        private int maxRows = 100;

        /** JDBC 查询硬超时（秒），防止复杂统计长期占用连接。 */
        private int queryTimeoutSeconds = 15;

        /** 敏感列关键字（命中则脱敏为***） */
        private String[] sensitiveColumns = {"password", "passwd", "phone", "mobile", "id_card", "idcard", "bank_card", "secret", "token", "api_key", "private_key", "auth_config"};

        /** schema 摘要排除的表名关键字 */
        private String[] excludeTables = {"qrtz_", "gen_table", "graph_", "ip_record"};
    }

    @Data
    public static class Attachment
    {
        /** 单条消息最大附件数 */
        private int maxCount = 6;

        /** 单张图片上限（字节）；10MB 为百炼 qwen-vl 单图限制 */
        private long imageMaxSize = 10_485_760L;

        /** 单个文档上限（字节） */
        private long fileMaxSize = 52_428_800L;

        /** 单个文档注入上下文的字符上限（超出截断） */
        private int textMaxLength = 24000;

        /** 允许的图片扩展名 */
        private String[] imageExtensions = {"png", "jpg", "jpeg", "webp", "bmp", "gif"};

        /** 允许的文档扩展名 */
        private String[] fileExtensions = {"pdf", "doc", "docx", "xls", "xlsx", "csv", "txt", "md"};
    }

    @Data
    public static class Knowledge
    {
        /** 向量缓存内存预算（MB） */
        private int cacheMaxMb = 256;

        /** 向量路最低余弦相似度（低于视为无关；针对 text-embedding-v4 的经验值，换模型须重新校准） */
        private double vectorMinScore = 0.3;

        /** 门控：问题关键词二元组对 top 文档块的最低覆盖率 */
        private double gateMinCoverage = 0.4;

        /** 门控：至少命中的二元组个数 */
        private int gateMinHits = 2;

        /** 门控是否加一次 embedding 做语义判断 */
        private boolean gateUseEmbedding = false;

        /** 语义门控的余弦相似度阈值 */
        private double gateVectorThreshold = 0.55;

        /** 单文档最多提取入库的图片数（防装饰性小图把视觉识别费用打爆） */
        private int imageMaxPerDoc = 50;

        /** 单张图片参与识别的字节数上限（超出的只入库不识别，视觉端点单图一般限 10MB） */
        private long imageMaxBytes = 10_485_760L;
    }

    @Data
    public static class IntentFallback
    {
        /** 是否启用（关闭后恢复纯关键词触发；分类调用失败也自动按常规问答降级） */
        private boolean enabled = true;

        /** 随分类器送入的最近历史消息条数（识别“张三”这类跨轮补充答语） */
        private int historyMessages = 4;

        /** 分类器输入的问题截断长度（字符） */
        private int maxQuestionChars = 500;
    }

    @Data
    public static class Datasource
    {
        /** 展示名（注入提示词） */
        private String label;

        /** JDBC URL */
        private String url;

        private String username;

        private String password;

        /** 是否默认库（模型未指定时使用） */
        private boolean primary;
    }

    public Kimi getKimi() { return kimi; }
    public void setKimi(Kimi kimi) { this.kimi = kimi; }
    public Sql getSql() { return sql; }
    public void setSql(Sql sql) { this.sql = sql; }
    public Attachment getAttachment() { return attachment; }
    public void setAttachment(Attachment attachment) { this.attachment = attachment; }
    public Knowledge getKnowledge() { return knowledge; }
    public void setKnowledge(Knowledge knowledge) { this.knowledge = knowledge; }
    public IntentFallback getIntentFallback() { return intentFallback; }
    public void setIntentFallback(IntentFallback intentFallback) { this.intentFallback = intentFallback; }
    public Map<String, Datasource> getDatasources() { return datasources; }
    public void setDatasources(Map<String, Datasource> datasources) { this.datasources = datasources; }
}
