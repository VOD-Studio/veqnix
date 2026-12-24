package com.lxq.cloud.module.email;

/**
 * 邮件管理模块（单体化改造：本模块不再独立启动，统一由 com.lxq.monomer.MonomerApplication 聚合启动；
 * 原微服务注解 @SpringBootApplication/@EnableCustomConfig/@EnableLxqFeignClients/@MapperScan 等已移至 monomer 启动类）
 */
public class LxqModulesEmailApplication
{
    public static void main(String[] args)
    {
        System.out.println("LxqModulesEmailApplication 已并入单体应用，请启动 lxq-monomer（com.lxq.monomer.MonomerApplication）");
    }
}
