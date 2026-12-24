package com.lxq.file;

import com.lxq.file.controller.ThumbController;
import com.lxq.file.service.ImageMaintenance;
import com.lxq.file.service.ImageVariants;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ThumbControllerTest
{
    @TempDir Path root;

    @Test
    void tinyHistoricalFileAndLegacyWidthNeverReturnOriginal() throws Exception
    {
        var maintenance = mock(ImageMaintenance.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ThumbController(new ImageVariants(root.toString()), maintenance)).build();
        var original = root.resolve("小 +.jpg");
        ImageIO.write(new BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB), "jpg", original.toFile());
        var path = URI.create("/thumb/%E5%B0%8F%20+.jpg");
        var response = mvc.perform(get(path).param("size", "s")).andExpect(status().isOk())
                .andExpect(content().contentType("image/webp")).andReturn().getResponse();
        var bytes = response.getContentAsByteArray();
        assertFalse(java.util.Arrays.equals(bytes, Files.readAllBytes(original)));
        assertEquals(32, ImageIO.read(new java.io.ByteArrayInputStream(bytes)).getWidth());
        mvc.perform(get(path).param("w", "96")).andExpect(content().bytes(bytes));
        verify(maintenance, times(1)).requested(original);
        mvc.perform(get(path).param("size", "xl")).andExpect(status().isBadRequest());
        Files.writeString(original, "corrupted");
        mvc.perform(get(path)).andExpect(status().isUnprocessableEntity()).andExpect(content().bytes(new byte[0]));
        mvc.perform(get("/thumb/.thumbs/secret.jpg")).andExpect(status().isNotFound());
        mvc.perform(get("/thumb/missing.jpg")).andExpect(status().isNotFound());
    }
}
