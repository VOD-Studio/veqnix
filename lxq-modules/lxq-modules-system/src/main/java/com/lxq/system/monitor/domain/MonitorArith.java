package com.lxq.system.monitor.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 服务监控数值计算工具（Arith 精简版：round/mul/div）。
 *
 * @author lxq
 */
public final class MonitorArith
{
    private MonitorArith()
    {
    }

    /** 除法（scale 位小数） */
    public static double div(double v1, double v2, int scale)
    {
        if (v2 == 0)
        {
            return 0;
        }
        return BigDecimal.valueOf(v1).divide(BigDecimal.valueOf(v2), scale, RoundingMode.HALF_UP).doubleValue();
    }

    /** 乘法 */
    public static double mul(double v1, double v2)
    {
        return BigDecimal.valueOf(v1).multiply(BigDecimal.valueOf(v2)).doubleValue();
    }

    /** 四舍五入 scale 位小数 */
    public static double round(double v, int scale)
    {
        if (scale < 0)
        {
            scale = 0;
        }
        return BigDecimal.valueOf(v).setScale(scale, RoundingMode.HALF_UP).doubleValue();
    }
}
