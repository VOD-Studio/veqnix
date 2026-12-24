package com.lxq.cloud.module.im.attachment;

import com.lxq.common.core.exception.ServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 仅连接运维配置的内网 clamd。开启后扫描器不可用、超限或检出风险都拒绝保存。 */
@Component
public class ImAttachmentScanner
{
    private final String host;
    private final int port;

    public ImAttachmentScanner(@Value("${im.attachments.clamd-host:}") String host,
                               @Value("${im.attachments.clamd-port:3310}") int port)
    {
        this.host = host;
        this.port = port;
    }

    void scan(Path file)
    {
        if (host.isBlank()) return;
        try (var socket = new Socket(); var input = Files.newInputStream(file))
        {
            socket.connect(new InetSocketAddress(host, port), 3000);
            socket.setSoTimeout(120000);
            var out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            out.writeBytes("zINSTREAM\0");
            byte[] buffer = new byte[65536];
            for (int n; (n = input.read(buffer)) > 0;)
            {
                out.writeInt(n);
                out.write(buffer, 0, n);
            }
            out.writeInt(0);
            out.flush();
            var response = new ByteArrayOutputStream();
            var in = socket.getInputStream();
            int ch;
            while ((ch = in.read()) > 0 && response.size() < 1024) response.write(ch);
            if (ch != 0 || !"stream: OK".equals(response.toString(StandardCharsets.UTF_8)))
                throw new ServiceException("附件未通过安全扫描");
        }
        catch (IOException ex) { throw new ServiceException("附件安全扫描不可用，请稍后重试"); }
    }
}
