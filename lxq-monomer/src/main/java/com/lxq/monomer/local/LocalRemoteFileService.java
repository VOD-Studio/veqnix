package com.lxq.monomer.local;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.lxq.common.core.domain.R;
import com.lxq.file.controller.SysFileController;
import com.lxq.system.api.RemoteFileService;
import com.lxq.system.api.domain.SysFile;

/**
 * 文件服务本地实现（原 Feign RemoteFileService → 直调 file 模块 SysFileController，
 * 返回类型同为 api 域 SysFile，无需转换）。
 *
 * @author lxq
 */
@Service
public class LocalRemoteFileService implements RemoteFileService
{
    @Autowired
    private SysFileController sysFileController;

    @Override
    public R<SysFile> upload(MultipartFile file)
    {
        return InnerLocalCalls.invoke(() -> sysFileController.upload(file));
    }

    @Override
    public R<Boolean> delete(String fileUrl)
    {
        return InnerLocalCalls.invoke(() -> sysFileController.delete(fileUrl));
    }
}
