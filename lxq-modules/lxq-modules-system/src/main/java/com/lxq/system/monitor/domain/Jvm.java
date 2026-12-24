package com.lxq.system.monitor.domain;

import java.lang.management.ManagementFactory;

import com.lxq.common.core.utils.DateUtils;

/**
 * JVM相关信息
 * 
 * @author lxq
 */
public class Jvm
{
    /**
     * 当前JVM占用的内存总数(M)
     */
    private double total;

    /**
     * JVM最大可用内存总数(M)
     */
    private double max;

    /**
     * JVM空闲内存(M)
     */
    private double free;

    /**
     * JDK版本
     */
    private String version;

    /**
     * JDK路径
     */
    private String home;

    public double getTotal()
    {
        return MonitorArith.div(total, (1024 * 1024), 2);
    }

    public void setTotal(double total)
    {
        this.total = total;
    }

    public double getMax()
    {
        return MonitorArith.div(max, (1024 * 1024), 2);
    }

    public void setMax(double max)
    {
        this.max = max;
    }

    public double getFree()
    {
        return MonitorArith.div(free, (1024 * 1024), 2);
    }

    public void setFree(double free)
    {
        this.free = free;
    }

    public double getUsed()
    {
        return MonitorArith.div(total - free, (1024 * 1024), 2);
    }

    public double getUsage()
    {
        return MonitorArith.mul(MonitorArith.div(total - free, total, 4), 100);
    }

    /**
     * 获取JDK名称
     */
    public String getName()
    {
        return ManagementFactory.getRuntimeMXBean().getVmName();
    }

    public String getVersion()
    {
        return version;
    }

    public void setVersion(String version)
    {
        this.version = version;
    }

    public String getHome()
    {
        return home;
    }

    public void setHome(String home)
    {
        this.home = home;
    }

    /**
     * JDK启动时间
     */
    public String getStartTime()
    {
        return DateUtils.parseDateToStr(DateUtils.YYYY_MM_DD_HH_MM_SS, DateUtils.getServerStartDate());
    }

    /**
     * JDK运行时间（X天X小时X分钟，getDatePoor 内联实现）
     */
    public String getRunTime()
    {
        long diff = System.currentTimeMillis() - DateUtils.getServerStartDate().getTime();
        long days = diff / (24 * 60 * 60 * 1000);
        long hours = (diff / (60 * 60 * 1000) - days * 24);
        long minutes = (diff / (60 * 1000) - days * 24 * 60 - hours * 60);
        return days + "天" + hours + "小时" + minutes + "分钟";
    }

    /**
     * 运行参数
     */
    public String getInputArgs()
    {
        return ManagementFactory.getRuntimeMXBean().getInputArguments().toString();
    }
}
