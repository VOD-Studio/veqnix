package com.lxq.cloud.module.game.config;

import com.lxq.cloud.module.game.nms.card.NmsCardRegistry;
import com.lxq.cloud.module.game.nms.engine.NmsCompanyEventRegistry;
import com.lxq.cloud.module.game.nms.engine.NmsSkillRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 牛马杀注册表启动校验（牌库必须恰为 108 张：基本 50/及时锦囊 30/延时 8/装备 20；
 * 技能与公司事件注册表完整——数量不对应用启动报错，杜绝带病上线）。
 *
 * @author lxq
 */
@Slf4j
@Component
public class NmsRegistryValidator implements ApplicationRunner
{
    @Override
    public void run(ApplicationArguments args)
    {
        NmsCardRegistry.validate();
        NmsSkillRegistry.validate();
        NmsCompanyEventRegistry.validate();
    }
}
