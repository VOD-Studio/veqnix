package com.lxq.cloud.module.game.nms.card;

import com.lxq.cloud.module.game.nms.enums.NmsCardType;
import com.lxq.cloud.module.game.nms.enums.NmsEquipSlot;

/**
 * 牛马杀卡牌静态定义（注册表唯一事实来源；实例见 {@link NmsCard}）。
 *
 * @param code        唯一编码（前端展示映射同源）
 * @param name        卡牌名
 * @param type        大类（BASIC/INSTANT/DELAY/EQUIPMENT）
 * @param slot        装备槽（仅 EQUIPMENT）
 * @param range       武器攻击范围（仅武器；其余 0）
 * @param count       标准牌库张数（108 张口径）
 * @param description 规则描述（前端悬浮展示）
 * @author lxq
 */
public record NmsCardDef(String code, String name, NmsCardType type, NmsEquipSlot slot,
        int range, int count, String description)
{
    public boolean isEquipment()
    {
        return type == NmsCardType.EQUIPMENT;
    }

    public boolean isWeapon()
    {
        return slot == NmsEquipSlot.WEAPON;
    }

    public boolean isDelay()
    {
        return type == NmsCardType.DELAY;
    }
}
