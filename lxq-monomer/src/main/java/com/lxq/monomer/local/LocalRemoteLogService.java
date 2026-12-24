package com.lxq.monomer.local;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.lxq.common.core.domain.R;
import com.lxq.system.api.RemoteLogService;
import com.lxq.system.api.domain.SysLogininfor;
import com.lxq.system.api.domain.SysOperLog;
import com.lxq.system.service.ISysLogininforService;
import com.lxq.system.service.ISysOperLogService;

/**
 * 日志服务本地实现（原 Feign RemoteLogService → 直调 system 模块日志 Service；
 * system 模块与 api 模块共用 com.lxq.system.api.domain 实体，无需类型转换）。
 *
 * @author lxq
 */
@Service
public class LocalRemoteLogService implements RemoteLogService
{
    @Autowired
    private ISysOperLogService operLogService;

    @Autowired
    private ISysLogininforService logininforService;

    @Override
    public R<Boolean> saveLog(SysOperLog sysOperLog, String source) throws Exception
    {
        return InnerLocalCalls.invoke(() -> R.ok(operLogService.insertOperlog(sysOperLog) > 0));
    }

    @Override
    public R<Boolean> saveLogininfor(SysLogininfor sysLogininfor, String source)
    {
        return InnerLocalCalls.invoke(() -> R.ok(logininforService.insertLogininfor(sysLogininfor) > 0));
    }
}
