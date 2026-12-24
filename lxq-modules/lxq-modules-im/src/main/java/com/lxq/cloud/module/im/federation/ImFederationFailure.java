package com.lxq.cloud.module.im.federation;

import org.springframework.http.HttpStatus;

/** Kizuna 适配层可识别的错误。 */
public final class ImFederationFailure extends RuntimeException
{
    private final HttpStatus status;
    private final String code;

    ImFederationFailure(HttpStatus status, String code, String message)
    {
        super(message);
        this.status = status;
        this.code = code;
    }

    HttpStatus status() { return status; }

    String code() { return code; }

    static ImFederationFailure invalid(String message)
    {
        return new ImFederationFailure(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }

    static ImFederationFailure missing(String message)
    {
        return new ImFederationFailure(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }

    static ImFederationFailure forbidden(String message)
    {
        return new ImFederationFailure(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }

    static ImFederationFailure shadowForbidden()
    {
        return new ImFederationFailure(HttpStatus.FORBIDDEN, "SHADOW_USER_FORBIDDEN", "影子用户无法执行本地操作");
    }

    static ImFederationFailure archived()
    {
        return new ImFederationFailure(HttpStatus.CONFLICT, "ROOM_ARCHIVED", "联邦群已归档");
    }

    static ImFederationFailure conflict(String message)
    {
        return new ImFederationFailure(HttpStatus.CONFLICT, "CONFLICT", message);
    }

    static ImFederationFailure unsupported()
    {
        return new ImFederationFailure(HttpStatus.NOT_IMPLEMENTED, "CAPABILITY_UNSUPPORTED", "本站暂不支持该联邦能力");
    }
}
