package com.lxq.file.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.lxq.common.core.domain.R;
import com.lxq.common.core.utils.StringUtils;
import com.lxq.common.core.utils.file.FileUtils;
import com.lxq.common.security.annotation.InnerAuth;
import com.lxq.file.service.ISysFileService;
import com.lxq.system.api.domain.SysFile;

/**
 * 文件请求处理
 * 
 * @author lxq
 */
@RestController
public class SysFileController
{
    private static final Logger log = LoggerFactory.getLogger(SysFileController.class);

    @Autowired
    private ISysFileService sysFileService;

    /**
     * 文件上传请求
     */
    @PostMapping("upload")
    public R<SysFile> upload(MultipartFile file)
    {
        if (file == null)
        {
            // 请求非 multipart（或字段名不是 file）时参数绑定为 null，直接给明确错误而不是 NPE
            return R.fail("上传文件不能为空（请求必须是 multipart/form-data，且字段名为 file）");
        }
        try
        {
            // 上传并返回访问地址
            String url = sysFileService.uploadFile(file);
            SysFile sysFile = new SysFile();
            sysFile.setName(FileUtils.getName(url));
            sysFile.setUrl(url);
            return R.ok(sysFile);
        }
        catch (Exception e)
        {
            log.error("上传文件失败", e);
            return R.fail(e.getMessage());
        }
    }

    /**
     * 文件删除请求（仅限内部调用：个人中心换头像时删除旧头像，经 InnerLocalCalls 本地直调）。
     * 原先无任何权限注解，任何登录用户凭 URL 即可删除他人头像、聊天图片、简历、论坛附件等任意上传文件；
     * 外部 HTTP 请求的 from-source 头已被鉴权过滤器剥离，@InnerAuth 对外一律拒绝。
     */
    @InnerAuth
    @DeleteMapping("delete")
    public R<Boolean> delete(String fileUrl)
    {
        try
        {
            if (!FileUtils.validateFilePath(fileUrl))
            {
                throw new Exception(StringUtils.format("资源文件({})非法，不允许删除。 ", fileUrl));
            }
            sysFileService.deleteFile(fileUrl);
            return R.ok();
        }
        catch (Exception e)
        {
            log.error("删除文件失败", e);
            return R.fail(e.getMessage());
        }
    }
}
