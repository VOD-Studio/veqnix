package com.lxq.monomer.config;

import com.lxq.common.core.config.SiteIntegrationConfigProvider;
import com.lxq.common.core.config.SiteIntegrationKeys;
import jakarta.mail.internet.MimeMessage;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessagePreparator;

import java.io.InputStream;
import java.util.Properties;

/**
 * 动态 SMTP 邮件发送器装配：优先读取后台「站点与集成配置」，未配置项自动回退 {@code spring.mail.*} 环境变量。
 * 配置变更后原子重建 {@link JavaMailSenderImpl}，无需重启服务即可生效。
 */
@Configuration
public class DynamicMailConfig
{
    @Bean
    @Primary
    public JavaMailSender dynamicJavaMailSender(Environment env, SiteIntegrationConfigProvider configProvider)
    {
        return new DynamicJavaMailSender(env, configProvider);
    }

    static final class DynamicJavaMailSender implements JavaMailSender
    {
        private record SmtpSnapshot(String host, int port, String username, String password, boolean auth, boolean ssl)
        {
        }

        private record CachedSender(SmtpSnapshot snapshot, JavaMailSenderImpl delegate)
        {
        }

        private final Environment env;
        private final SiteIntegrationConfigProvider config;
        private volatile CachedSender cached;

        DynamicJavaMailSender(Environment env, SiteIntegrationConfigProvider config)
        {
            this.env = env;
            this.config = config;
        }

        private JavaMailSenderImpl resolve(boolean requireConfigured)
        {
            SmtpSnapshot current = readSnapshot();
            if (requireConfigured && (current.host().isBlank() || current.username().isBlank()))
            {
                throw new IllegalStateException("邮件 SMTP 尚未配置，请在「系统管理 → 站点与集成配置」或环境变量中填写发件邮箱与授权码");
            }
            CachedSender existing = cached;
            if (existing != null && existing.snapshot().equals(current))
            {
                return existing.delegate();
            }
            synchronized (this)
            {
                existing = cached;
                if (existing != null && existing.snapshot().equals(current))
                {
                    return existing.delegate();
                }
                JavaMailSenderImpl impl = buildImpl(current);
                cached = new CachedSender(current, impl);
                return impl;
            }
        }

        private SmtpSnapshot readSnapshot()
        {
            String host = config.getOrDefault(SiteIntegrationKeys.MAIL_SMTP_HOST,
                    env.getProperty("spring.mail.host", "smtp.qq.com")).trim();
            int defaultPort = env.getProperty("spring.mail.port", Integer.class, 465);
            int port = config.getInt(SiteIntegrationKeys.MAIL_SMTP_PORT, defaultPort);
            String username = config.getOrDefault(SiteIntegrationKeys.MAIL_SMTP_USERNAME,
                    env.getProperty("spring.mail.username", "")).trim();
            String password = config.getOrDefault(SiteIntegrationKeys.MAIL_SMTP_PASSWORD,
                    env.getProperty("spring.mail.password", ""));
            boolean defaultAuth = env.getProperty("spring.mail.properties.mail.smtp.auth", Boolean.class, true);
            boolean auth = config.getBoolean(SiteIntegrationKeys.MAIL_SMTP_AUTH, defaultAuth);
            boolean defaultSsl = env.getProperty("spring.mail.properties.mail.smtp.ssl.enable", Boolean.class, true);
            boolean ssl = config.getBoolean(SiteIntegrationKeys.MAIL_SMTP_SSL, defaultSsl);
            return new SmtpSnapshot(host, port, username, password, auth, ssl);
        }

        private static JavaMailSenderImpl buildImpl(SmtpSnapshot s)
        {
            JavaMailSenderImpl impl = new JavaMailSenderImpl();
            impl.setHost(s.host());
            impl.setPort(s.port());
            impl.setUsername(s.username());
            impl.setPassword(s.password());
            impl.setProtocol("smtp");
            impl.setDefaultEncoding("UTF-8");

            Properties props = new Properties();
            props.put("mail.smtp.auth", String.valueOf(s.auth()));
            props.put("mail.smtp.timeout", "8000");
            props.put("mail.smtp.connectiontimeout", "8000");
            props.put("mail.smtp.writetimeout", "8000");
            if (s.ssl())
            {
                props.put("mail.smtp.ssl.enable", "true");
            }
            else if (s.port() == 587)
            {
                props.put("mail.smtp.starttls.enable", "true");
            }
            impl.setJavaMailProperties(props);
            return impl;
        }

        @Override
        public MimeMessage createMimeMessage()
        {
            return resolve(false).createMimeMessage();
        }

        @Override
        public MimeMessage createMimeMessage(InputStream contentStream) throws MailException
        {
            return resolve(false).createMimeMessage(contentStream);
        }

        @Override
        public void send(MimeMessage mimeMessage) throws MailException
        {
            resolve(true).send(mimeMessage);
        }

        @Override
        public void send(MimeMessage... mimeMessages) throws MailException
        {
            resolve(true).send(mimeMessages);
        }

        @Override
        public void send(MimeMessagePreparator mimeMessagePreparator) throws MailException
        {
            resolve(true).send(mimeMessagePreparator);
        }

        @Override
        public void send(MimeMessagePreparator... mimeMessagePreparators) throws MailException
        {
            resolve(true).send(mimeMessagePreparators);
        }

        @Override
        public void send(SimpleMailMessage simpleMessage) throws MailException
        {
            resolve(true).send(simpleMessage);
        }

        @Override
        public void send(SimpleMailMessage... simpleMessages) throws MailException
        {
            resolve(true).send(simpleMessages);
        }
    }
}
