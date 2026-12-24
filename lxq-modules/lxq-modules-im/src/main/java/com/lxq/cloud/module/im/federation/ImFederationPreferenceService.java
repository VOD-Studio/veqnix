package com.lxq.cloud.module.im.federation;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 用户对所有跨站会话生效的隐私设置。 */
@Service
public class ImFederationPreferenceService
{
    private final JdbcTemplate jdbc;

    public ImFederationPreferenceService(@Qualifier("imDataSource") DataSource source)
    {
        this.jdbc = new JdbcTemplate(source);
    }

    public record Preferences(boolean allowFederatedDm, boolean shareReadReceipts, boolean sharePresence)
    {
        static final Preferences DEFAULT = new Preferences(false, false, false);
    }

    public Preferences get(long userId)
    {
        if (ImFederationStore.isShadowId(userId)) return Preferences.DEFAULT;
        return jdbc.query("""
                SELECT allow_federated_dm, share_read_receipts, share_presence FROM im_federation_preference WHERE user_id=?
                """, r -> r.next() ? new Preferences(r.getBoolean(1), r.getBoolean(2), r.getBoolean(3)) : Preferences.DEFAULT, userId);
    }

    @Transactional(transactionManager = "imTransactionManager")
    public Preferences update(long userId, Boolean allowFederatedDm, Boolean shareReadReceipts, Boolean sharePresence)
    {
        if (ImFederationStore.isShadowId(userId)) throw ImFederationFailure.shadowForbidden();
        jdbc.update("""
                INSERT INTO im_federation_preference (user_id, allow_federated_dm, share_read_receipts, share_presence)
                VALUES (?, COALESCE(?, FALSE), COALESCE(?, FALSE), COALESCE(?, FALSE))
                ON DUPLICATE KEY UPDATE
                    allow_federated_dm=COALESCE(?, allow_federated_dm),
                    share_read_receipts=COALESCE(?, share_read_receipts),
                    share_presence=COALESCE(?, share_presence)
                """, userId, allowFederatedDm, shareReadReceipts, sharePresence, allowFederatedDm, shareReadReceipts, sharePresence);
        return get(userId);
    }
}
