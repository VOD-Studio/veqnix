package com.lxq.common.security.handler;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.sql.SQLSyntaxErrorException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class GlobalExceptionHandlerMessageTest
{
    @Test
    void databaseExceptionsAreNotEchoedToClients()
    {
        String sqlLeak = GlobalExceptionHandler.clientMessage(new RuntimeException("wrapped",
                new SQLSyntaxErrorException("Unknown column 'pwd' in 'field list' ### SQL: select pwd from sys_user")));
        assertFalse(sqlLeak.contains("sys_user"), sqlLeak);
        String dup = GlobalExceptionHandler.clientMessage(
                new DuplicateKeyException("Duplicate entry 'a@b.com' for key 'uk_email'"));
        assertFalse(dup.contains("a@b.com"), dup);
    }

    @Test
    void businessRuntimeMessagesStillReachClients()
    {
        assertEquals("参数不合法", GlobalExceptionHandler.clientMessage(new IllegalArgumentException("参数不合法")));
    }
}
