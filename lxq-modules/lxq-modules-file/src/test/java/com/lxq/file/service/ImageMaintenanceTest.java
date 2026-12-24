package com.lxq.file.service;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import javax.imageio.ImageIO;

import com.lxq.file.controller.ImageMaintenanceController;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImageMaintenanceTest
{
    @TempDir Path root;
    private ImageMaintenance maintenance;
    private ImageVariants variants;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() throws Exception
    {
        JdbcDataSource db = new JdbcDataSource();
        db.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(db);
        String sql = Files.readString(Path.of("../../sql/monomer/migrations/V085__image_variants.sql"));
        jdbc.execute(sql.substring(0, sql.indexOf(';') + 1));
        variants = new ImageVariants(root.toString());
        maintenance = new ImageMaintenance(variants, jdbc);
    }

    @AfterEach
    void stop()
    {
        if (maintenance != null) maintenance.close();
        if (jdbc != null) jdbc.execute("SHUTDOWN");
    }

    @Test
    void repeatedMigrationPreservesCustomMenuAndOnlyGrantsImagePermissions() throws Exception
    {
        jdbc.execute("""
                CREATE TABLE sys_menu(menu_id BIGINT AUTO_INCREMENT PRIMARY KEY, menu_name VARCHAR, parent_id BIGINT,
                    order_num INT, path VARCHAR, component VARCHAR, query VARCHAR, route_name VARCHAR, is_frame INT,
                    is_cache INT, menu_type VARCHAR, visible VARCHAR, status VARCHAR, perms VARCHAR, icon VARCHAR,
                    create_by VARCHAR, create_time DATETIME, remark VARCHAR);
                CREATE TABLE sys_role_menu(role_id BIGINT, menu_id BIGINT, PRIMARY KEY(role_id, menu_id));
                INSERT INTO sys_menu(parent_id, path, route_name, component)
                    VALUES(1, 'images', 'SystemImages', 'custom/gallery');
                """);
        String migration = Files.readString(Path.of("../../sql/monomer/migrations/V085__image_variants.sql"))
                .replace("START TRANSACTION;", "SET AUTOCOMMIT FALSE;");
        jdbc.execute(migration);
        jdbc.execute(migration);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys_menu", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT component FROM sys_menu WHERE path='images' AND route_name='SystemImages'",
                String.class)).isEqualTo("custom/gallery");
        assertThat(jdbc.queryForObject("""
                SELECT m.path FROM sys_menu m JOIN sys_menu b ON b.parent_id=m.menu_id
                WHERE m.component='system/images/index' AND m.route_name!='SystemImages' AND b.menu_type='F'
                """, String.class)).isEqualTo("image-resources");
        assertThat(jdbc.queryForList("""
                SELECT m.perms FROM sys_menu m JOIN sys_role_menu r ON m.menu_id=r.menu_id WHERE r.role_id=1
                """, String.class)).containsExactlyInAnyOrder("system:images:list", "system:images:manage");
    }

    @Test
    void partialGenerationFailureCountsExistingSizesAndRetryCompletes() throws Exception
    {
        image("part.png", 640);
        Path blocked = Files.writeString(Files.createDirectories(root.resolve(".thumbs/v2")).resolve("l"), "blocked");
        maintenance.start();
        await().until(() -> !maintenance.status().running());
        var partial = maintenance.status();
        assertThat(partial.failed()).isOne();
        assertThat(partial.completed()).isZero();
        assertThat(partial.sBytes()).isPositive().isEqualTo(Files.size(root.resolve(".thumbs/v2/s/part.png.webp")));
        assertThat(partial.mBytes()).isPositive().isEqualTo(Files.size(root.resolve(".thumbs/v2/m/part.png.webp")));
        assertThat(partial.lBytes()).isZero();
        Files.delete(blocked);
        assertThat(maintenance.retry()).isTrue();
        await().until(() -> !maintenance.status().running());
        assertThat(maintenance.status().completed()).isOne();
        assertThat(maintenance.status().lBytes()).isPositive();
    }

    @Test
    void deletionDuringRenderingCleansPartialCacheAndKeepsScanning() throws Exception
    {
        image("gone.png", 320);
        image("other.png", 320);
        maintenance.close();
        variants = new ImageVariants(root.toString())
        {
            @Override
            public Result render(Path source, String size, boolean force) throws java.io.IOException
            {
                Result result = super.render(source, size, force);
                if (source.endsWith("gone.png") && size.equals("m")) Files.delete(source);
                return result;
            }
        };
        maintenance = new ImageMaintenance(variants, jdbc);
        maintenance.start();
        await().until(() -> !maintenance.status().running());
        var state = maintenance.status();
        assertThat(state.absent()).isOne();
        assertThat(state.failed()).isZero();
        assertThat(state.completed()).isOne();
        assertThat(state.processed()).isEqualTo(state.planned()).isEqualTo(2);
        assertThat(root.resolve(".thumbs/v2/m/gone.png.webp")).doesNotExist();
    }

    @Test
    void delayedDeleteEventKeepsReplacementAndCountsOnePlannedFailure() throws Exception
    {
        Path source = image("same.png", 320);
        Files.delete(source);
        maintenance.deleted(source);
        Files.writeString(source, "not an image");
        maintenance.start();
        await().until(() -> !maintenance.status().running());
        assertThat(maintenance.status().failed()).isOne();
        assertThat(maintenance.status().planned()).isOne();
        assertThat(jdbc.queryForObject("SELECT retry_count FROM sys_image_resource", Integer.class)).isOne();
        image("same.png", 500);
        maintenance.deleted(source);
        await().until(() -> !maintenance.status().running());
        assertThat(maintenance.status().completed()).isOne();
        assertThat(maintenance.status().originalBytes()).isEqualTo(Files.size(source));
    }

    @Test
    void startupBackfillsOnlyPublicImagesAndRescanPreservesOriginal() throws Exception
    {
        Path source = image("upload/旧照片 +.png", 640);
        byte[] original = Files.readAllBytes(source);
        image(".thumbs/stale.png", 128);
        image("stickers/emoji.png", 128);
        Files.writeString(root.resolve("video.mp4"), "ignored");

        maintenance.start();
        await().until(() -> !maintenance.status().running());
        assertThat(maintenance.status().completed()).isOne();
        Path medium = variants.render(source, "m", false).file();
        Path small = variants.render(source, "s", false).file();
        var timestamp = Files.getLastModifiedTime(small);
        Files.delete(medium);
        assertThat(maintenance.scan()).isTrue();
        await().until(() -> !maintenance.status().running());
        var status = maintenance.status();
        assertThat(medium).isRegularFile();
        assertThat(Files.getLastModifiedTime(small)).isEqualTo(timestamp);
        assertThat(status.total()).isOne();
        assertThat(status.completed()).isOne();
        assertThat(status.processed()).isEqualTo(status.planned()).isOne();
        assertThat(status.originalBytes()).isEqualTo(original.length);
        assertThat(status.sBytes()).isPositive();
        assertThat(status.mBytes()).isPositive();
        assertThat(status.lBytes()).isPositive();
        assertThat(Files.readAllBytes(source)).isEqualTo(original);
    }

    @Test
    void corruptImageIsIsolatedAndRetryDoesNotRescan() throws Exception
    {
        Path corrupt = Files.writeString(root.resolve("bad.jpg"), "broken");
        image("upload/good.png", 480);
        maintenance.start();
        await().until(() -> !maintenance.status().running());
        var partial = maintenance.status();
        assertThat(partial.completed()).isOne();
        assertThat(partial.failed()).isOne();
        assertThat(partial.errors()).singleElement().satisfies(error -> {
            assertThat(error.path()).isEqualTo("bad.jpg");
            assertThat(error.error()).isNotBlank().doesNotContain(root.toString());
        });

        Files.copy(image("elsewhere.png", 470), corrupt, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        assertThat(maintenance.retry()).isTrue();
        await().until(() -> !maintenance.status().running());
        assertThat(maintenance.status().planned()).isOne();
        assertThat(maintenance.status().completed()).isEqualTo(2);
        assertThat(maintenance.status().errors()).isEmpty();
    }

    @Test
    void pausedWorkResumesAndUploadReplacementAndDeletionUpdateStats() throws Exception
    {
        Path source = image("a.png", 240);
        maintenance.pause();
        maintenance.start();
        assertThat(maintenance.status().paused()).isTrue();
        assertThat(maintenance.rebuild()).isFalse();
        maintenance.resume();
        await().until(() -> !maintenance.status().running());
        assertThat(maintenance.status().completed()).isOne();

        Path next = image("b.png", 300);
        maintenance.uploaded(next);
        await().until(() -> maintenance.status().completed() == 2);
        image("b.png", 860);
        maintenance.requested(next);
        long bytes = Files.size(source) + Files.size(next);
        await().until(() -> maintenance.status().originalBytes() == bytes);

        Files.delete(source);
        maintenance.deleted(source);
        await().until(() -> maintenance.status().total() == 1);
        Path cache = variants.render(next, "m", false).file();
        Files.writeString(cache, "outdated");
        assertThat(maintenance.rebuild()).isTrue();
        await().until(() -> !maintenance.status().running());
        assertThat(Files.size(cache)).isGreaterThan(8);
        Files.delete(next);
        assertThat(maintenance.scan()).isTrue();
        await().until(() -> !maintenance.status().running());
        assertThat(maintenance.status().total()).isOne();
        assertThat(maintenance.status().absent()).isOne();
        assertThat(maintenance.status().missing()).isZero();
        assertThat(cache).doesNotExist();
        image("b.png", 640);
        maintenance.uploaded(next);
        await().until(() -> maintenance.status().completed() == 1);
        assertThat(maintenance.status().absent()).isZero();
    }

    @Test
    void maintenanceHttpApiReturnsProgressAndRejectsOverlappingJobs() throws Exception
    {
        image("a.png", 512);
        var mvc = MockMvcBuilders.standaloneSetup(new ImageMaintenanceController(maintenance)).build();
        mvc.perform(post("/images/pause")).andExpect(jsonPath("$.code").value(200));
        mvc.perform(post("/images/scan")).andExpect(jsonPath("$.code").value(200));
        mvc.perform(post("/images/rebuild")).andExpect(jsonPath("$.code").value(500));
        mvc.perform(get("/images/status")).andExpect(jsonPath("$.data.paused").value(true));
        mvc.perform(post("/images/resume")).andExpect(jsonPath("$.code").value(200));
        await().until(() -> !maintenance.status().running());
        mvc.perform(get("/images/status"))
                .andExpect(jsonPath("$.data.completed").value(1))
                .andExpect(jsonPath("$.data.sBytes").isNumber())
                .andExpect(jsonPath("$.data.mBytes").isNumber())
                .andExpect(jsonPath("$.data.lBytes").isNumber());
        mvc.perform(post("/images/retry")).andExpect(jsonPath("$.code").value(200));
        mvc.perform(get("/images/rebuild")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void restartResumesAForcedRebuild() throws Exception
    {
        for (int i = 0; i < 12; i++) image(i + ".png", 200);
        maintenance.start();
        await().until(() -> !maintenance.status().running());
        for (int i = 0; i < 12; i++)
            Files.writeString(variants.render(root.resolve(i + ".png"), "m", false).file(), "outdated");

        assertThat(maintenance.rebuild()).isTrue();
        await().until(() -> maintenance.status().processed() > 0);
        maintenance.pause();
        assertThat(maintenance.status().processed()).isLessThan(12);
        maintenance.close();

        maintenance = new ImageMaintenance(variants, jdbc);
        maintenance.start();
        await().until(() -> !maintenance.status().running());
        assertThat(maintenance.status().completed()).isEqualTo(12);
        for (int i = 0; i < 12; i++)
            assertThat(Files.size(variants.render(root.resolve(i + ".png"), "m", false).file())).isGreaterThan(8);
    }

    @Test
    void unavailableIndexDoesNotBreakFileEventsAndReturnsSafeAdminError() throws Exception
    {
        Path source = image("a.png", 240);
        jdbc.execute("DROP TABLE sys_image_resource");
        maintenance.uploaded(source);
        maintenance.requested(source);
        maintenance.deleted(source);
        var mvc = MockMvcBuilders.standaloneSetup(new ImageMaintenanceController(maintenance)).build();
        mvc.perform(get("/images/status")).andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.msg").value("图片索引暂不可用，请检查数据库和迁移版本"));
    }

    private Path image(String name, int width) throws Exception
    {
        Path source = root.resolve(name);
        Files.createDirectories(source.getParent());
        ImageIO.write(new BufferedImage(width, 120, BufferedImage.TYPE_INT_RGB), "png", source.toFile());
        return source;
    }
}
