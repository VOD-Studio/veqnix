package com.lxq.cloud.module.im.federation;

import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.Clip;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;

import static com.lxq.cloud.module.im.federation.ImFederationMedia.*;

/** 只解析本站签发的联邦音视频链接。调用者已确认消息对当前群可见。 */
@Component
@RequiredArgsConstructor
public class ImBotFederatedMediaReader
{
    private final ImFederationMedia media;

    public Clip read(String url) throws IOException
    {
        String prefix = url.startsWith(VIDEO_PREFIX) ? VIDEO_PREFIX : AUDIO_PREFIX;
        if (!url.startsWith(prefix)) return null;
        var link = media.mediaLink(url.substring(prefix.length()));
        if (link == null) return null;
        try
        {
            var response = media.openLink(link, false, null);
            try (var stream = response.body())
            {
                if (response.statusCode() != 200
                        || response.headers().firstValueAsLong("Content-Length").orElse(0) > link.maxBytes())
                    return null;
                byte[] bytes = stream.readNBytes(link.maxBytes() + 1);
                if (bytes.length == 0 || bytes.length > link.maxBytes()) return null;
                return new Clip(link.mimeType(), bytes, link.fileName());
            }
        }
        catch (InterruptedException ex)
        {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
