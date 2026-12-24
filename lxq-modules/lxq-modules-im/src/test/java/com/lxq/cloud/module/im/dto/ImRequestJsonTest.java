package com.lxq.cloud.module.im.dto;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ImRequestJsonTest
{
    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(strings = {"2.9", "2.0", "2e0", "\"2\"", "true", "9223372036854775808"})
    void rejectsNonIntegerOrOutOfRangeRevision(String revision)
    {
        assertThrows(JsonProcessingException.class, () -> mapper.readValue(
                "{\"revision\":" + revision + "}", ImAppearanceUpdateRequest.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"status\":0.9}", "{\"status\":\"0\"}", "{\"status\":false}",
            "{\"sortNo\":4.5}", "{\"sortNo\":\"4\"}", "{\"sortNo\":2147483648}",
            "{\"titleName\":123}", "{\"description\":true}"
    })
    void rejectsCoercionInTitleCatalog(String json)
    {
        assertThrows(JsonProcessingException.class, () -> mapper.readValue(json, ImTitleSaveRequest.class));
    }

    @Test
    void rejectsCoercionInAppearanceAndGrantCodes()
    {
        assertThrows(JsonProcessingException.class, () -> mapper.readValue(
                """
                {"avatarFrameId":false,"bubbleThemeId":"","titleCodes":[],"revision":0}
                """, ImAppearanceUpdateRequest.class));
        assertThrows(JsonProcessingException.class, () -> mapper.readValue(
                """
                {"avatarFrameId":"","bubbleThemeId":"","titleCodes":[123],"revision":0}
                """, ImAppearanceUpdateRequest.class));
        assertThrows(JsonProcessingException.class, () -> mapper.readValue(
                """
                {"titleCodes":[123]}
                """, ImTitleGrantRequest.class));
    }

    @Test
    void acceptsMatchingTypesAndOptionalDescription() throws JsonProcessingException
    {
        ImAppearanceUpdateRequest appearance = mapper.readValue(
                """
                {"avatarFrameId":"","bubbleThemeId":"ink","titleCodes":["core"],"revision":2}
                """, ImAppearanceUpdateRequest.class);
        ImTitleSaveRequest title = mapper.readValue(
                """
                {"titleCode":"core","titleName":"核心成员","colorKey":"violet","iconKey":"sparkles",
                 "description":null,"sortNo":20,"status":0}
                """, ImTitleSaveRequest.class);

        assertThat(appearance.revision()).isEqualTo(2L);
        assertThat(appearance.titleCodes()).containsExactly("core");
        assertThat(title.getTitleName()).isEqualTo("核心成员");
        assertThat(title.getDescription()).isNull();
        assertThat(title.getSortNo()).isEqualTo(20);
        assertThat(title.getStatus()).isZero();
    }
}
