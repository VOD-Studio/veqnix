package com.lxq.file;

import com.lxq.file.controller.VideoController;
import com.lxq.file.service.ImageVariants;
import com.lxq.file.service.VideoVariants;
import java.nio.file.*;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class VideoControllerTest {
    @TempDir Path temp;
    private VideoVariants videos;
    private Path root;

    @BeforeEach void setup() throws Exception {
        root = Files.createDirectory(temp.resolve("uploads"));
        videos = new VideoVariants(new ImageVariants(root.toString()));
    }

    @AfterEach void close() { videos.close(); }

    @Test void onlyCurrentLocalVideosServeRanges() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new VideoController(videos)).build();
        for (String invalid : new String[]{"../bad.mp4", "/bad.mp4", ".private/x.mp4", "http://foreign/video.mp4", "x.jpg"}) {
            mvc.perform(get("/video/info").param("path", invalid)).andExpect(status().isNotFound());
        }
        Path source = Files.writeString(root.resolve("小 +.mp4"), "original");
        String version = ImageVariants.version(source);
        Path smooth = videos.variant(source, version, false);
        Files.createDirectories(smooth.getParent());
        Files.writeString(smooth, "12345678");
        Files.writeString(videos.variant(source, version, true), "poster");
        mvc.perform(get("/video/info").param("path", "小 +.mp4")).andExpect(jsonPath("$.smooth").value(true));
        mvc.perform(get("/video/smooth").param("path", "小 +.mp4").param("v", version).header("Range", "bytes=2-4"))
                .andExpect(status().isPartialContent()).andExpect(header().string("Content-Range", "bytes 2-4/8"))
                .andExpect(content().string("345"));
        mvc.perform(get("/video/cover").param("path", "小 +.mp4").param("v", version))
                .andExpect(content().contentType("image/webp")).andExpect(content().string("poster"));
        Files.writeString(source, "new");
        mvc.perform(get("/video/smooth").param("path", "小 +.mp4").param("v", version)).andExpect(status().isNotFound());
        videos.remove(source);
        assertFalse(Files.exists(smooth));
        assertEquals("new", Files.readString(source));
    }

    private void requireFfmpeg() {
        Assumptions.assumeTrue(Arrays.stream(System.getenv("PATH").split(java.io.File.pathSeparator))
                .anyMatch(dir -> Files.isExecutable(Path.of(dir, "ffmpeg")) || Files.isExecutable(Path.of(dir, "ffmpeg.exe"))));
    }

    @Test void skipsAudioOnlyWebmEvenAfterLegacyFailure() throws Exception {
        requireFfmpeg();
        Path source = root.resolve("voice.webm");
        Process generate = new ProcessBuilder("ffmpeg", "-nostdin", "-v", "error", "-f", "lavfi", "-i",
                "anullsrc", "-t", "1", "-c:a", "libopus", source.toString()).start();
        assertTrue(generate.waitFor(30, TimeUnit.SECONDS));
        assertEquals(0, generate.exitValue());
        String version = ImageVariants.version(source);
        Path dir = Files.createDirectories(videos.variant(source, version, false).getParent());
        Path failed = Files.createFile(dir.resolve(version + ".failed"));
        videos.request(source);
        for (int i = 0; i < 150 && videos.info(source).processing(); i++) Thread.sleep(100);
        assertTrue(Files.exists(dir.resolve(version + ".audio")));
        assertFalse(Files.exists(failed));
        var info = videos.info(source);
        assertFalse(info.processing() || info.cover() || info.smooth());
    }

    @Test void transcodesRealVideoWhenFfmpegIsInstalled() throws Exception {
        requireFfmpeg();
        Path source = root.resolve("sample.mp4");
        Process generate = new ProcessBuilder("ffmpeg", "-nostdin", "-v", "error", "-f", "lavfi", "-i",
                "testsrc2=size=720x1280:rate=25", "-f", "lavfi", "-i", "anullsrc=cl=stereo:r=44100",
                "-t", "2", "-c:v", "libx264", "-preset", "ultrafast",
                source.toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try {
            assertTrue(generate.waitFor(90, TimeUnit.SECONDS));
        } finally {
            if (generate.isAlive()) generate.destroyForcibly();
        }
        assertEquals(0, generate.exitValue());
        byte[] original = Files.readAllBytes(source);
        videos.request(source);
        var info = videos.info(source);
        for (int i = 0; i < 300 && info.processing(); i++) {
            Thread.sleep(100);
            info = videos.info(source);
        }
        assertTrue(info.cover() && info.smooth(), info.toString());
        assertEquals(2, info.duration());
        assertArrayEquals(original, Files.readAllBytes(source));
        Path result = videos.variant(source, info.version(), false);
        assertTrue(Files.size(result) < original.length);
        var probe = new ProcessBuilder("ffprobe", "-v", "error", "-show_entries", "stream=codec_name,width,height",
                "-of", "csv=p=0", result.toString()).start();
        var streams = new String(probe.getInputStream().readAllBytes());
        assertTrue(streams.contains("h264,480,852"), streams);
        assertTrue(streams.contains("aac"), streams);
    }
}
