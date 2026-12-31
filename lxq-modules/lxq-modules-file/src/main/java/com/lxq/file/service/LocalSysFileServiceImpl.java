package com.lxq.file.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.core.utils.file.FileUtils;
import com.lxq.file.utils.FileUploadUtils;

/**
 * 本地文件存储
 * 
 * @author lxq
 */
@Primary
@Service
public class LocalSysFileServiceImpl implements ISysFileService
{
    private final ImageVariants variants;
    private final ImageMaintenance maintenance;

    private final VideoVariants videos;

    public LocalSysFileServiceImpl(ImageVariants variants, ImageMaintenance maintenance, VideoVariants videos)
    {
        this.variants = variants;
        this.maintenance = maintenance;
        this.videos = videos;
    }

    /**
     * 资源映射路径 前缀
     */
    @Value("${file.prefix}")
    public String localFilePrefix;

    /**
     * 域名或本机访问地址
     */
    @Value("${file.domain}")
    public String domain;
    
    /**
     * 上传文件存储在本地的根路径
     */
    @Value("${file.path}")
    private String localFilePath;

    /**
     * 本地文件上传接口
     * 
     * @param file 上传的文件
     * @return 访问地址
     * @throws Exception
     */
    @Override
    public String uploadFile(MultipartFile file) throws Exception
    {
        String name = FileUploadUtils.upload(localFilePath, file);
        var source = variants.root().resolve(name.substring(1));
        if (variants.supports(source)) maintenance.uploaded(source);
        else if (file.getContentType() == null || !file.getContentType().startsWith("audio/")) videos.request(source);
        // 单体化改造：存相对路径（/statics/xxx）——内嵌 domain 的绝对 URL 跨环境必死（9300→9299→生产域名）
        String url = localFilePrefix + name;
        return url;
    }

    /**
     * 本地文件删除接口
     * 
     * @param fileUrl 文件访问URL
     * @throws Exception
     */
    @Override
    public void deleteFile(String fileUrl) throws Exception
    {
        String localFile = StringUtils.substringAfter(fileUrl, localFilePrefix);
        if (!localFile.startsWith("/")) return;
        var source = variants.root().resolve(localFile.substring(1)).normalize();
        if (!source.startsWith(variants.root())) return;
        boolean image = variants.supports(source);
        if (FileUtils.deleteFile(source.toString()))
        {
            if (!image) {
                videos.remove(source);
                return;
            }
            maintenance.deleted(source);
            variants.remove(source);
        }
    }
}
