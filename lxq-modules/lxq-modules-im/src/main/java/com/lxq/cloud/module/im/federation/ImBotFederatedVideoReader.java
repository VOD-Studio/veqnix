package com.lxq.cloud.module.im.federation;

import com.lxq.cloud.module.im.group.bot.ImGroupBotAiGateway.Clip;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;

import static com.lxq.cloud.module.im.federation.ImFederationMedia.*;

/** 只解析本站边车签发的联邦视频引用。调用者已确认消息对当前群可见。 */
@Component
@RequiredArgsConstructor
public class ImBotFederatedVideoReader
{
    private final ImFederationMedia media;

    public Clip read(String url) throws IOException
    {
        if (!url.startsWith(VIDEO_PREFIX)) return null;
        var link = media.videoLink(url.substring(VIDEO_PREFIX.length()));
        if (link == null) return null;
        try
        {
            var response = media.openVideo(link, false, null);
            try (var stream = response.body())
            {
                if (response.statusCode() != 200
                        || response.headers().firstValueAsLong("Content-Length").orElse(0) > MAX_VIDEO_BYTES)
                    return null;
                byte[] bytes = stream.readNBytes(MAX_VIDEO_BYTES + 1);
                if (bytes.length == 0 || bytes.length > MAX_VIDEO_BYTES) return null;
                return new Clip(link.mimeType(), bytes, "联邦视频");
            }
        }
        catch (InterruptedException ex)
        {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
