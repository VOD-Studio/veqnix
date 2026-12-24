package com.lxq.cloud.module.im.dto;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;

/** 聊天外观请求字段保留 JSON 的原始类型，避免隐式截断或转换。 */
final class ImRequestJson
{
    private ImRequestJson()
    {
    }

    static final class LongInteger extends JsonDeserializer<Long>
    {
        @Override
        public Long deserialize(JsonParser parser, DeserializationContext context) throws IOException
        {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT))
            {
                return context.reportInputMismatch(Long.class, "必须使用 JSON 整数");
            }
            return parser.getLongValue();
        }
    }

    static final class IntegerNumber extends JsonDeserializer<Integer>
    {
        @Override
        public Integer deserialize(JsonParser parser, DeserializationContext context) throws IOException
        {
            if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT))
            {
                return context.reportInputMismatch(Integer.class, "必须使用 JSON 整数");
            }
            return parser.getIntValue();
        }
    }

    static final class Text extends JsonDeserializer<String>
    {
        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) throws IOException
        {
            if (!parser.hasToken(JsonToken.VALUE_STRING))
            {
                return context.reportInputMismatch(String.class, "必须使用 JSON 字符串");
            }
            return parser.getText();
        }
    }
}
