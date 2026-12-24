package com.lxq.gen.util;

import java.util.Properties;
import org.apache.velocity.app.Velocity;
import com.lxq.common.core.constant.Constants;

/**
 * VelocityEngine工厂
 * 
 * @author lxq
 */
public class VelocityInitializer
{
    /**
     * 初始化vm方法
     */
    public static void initVelocity()
    {
        Properties p = new Properties();
        try
        {
            // 加载classpath目录下的vm文件
            p.setProperty("resource.loader.file.class", "org.apache.velocity.runtime.resource.loader.ClasspathResourceLoader");
            // 模板随应用发布，重复预览或批量生成时复用已解析模板。
            p.setProperty("resource.loader.file.cache", "true");
            // 定义字符集
            p.setProperty(Velocity.INPUT_ENCODING, Constants.UTF8);
            // 初始化Velocity引擎，指定配置Properties
            Velocity.init(p);
        }
        catch (Exception e)
        {
            throw new RuntimeException(e);
        }
    }
}
