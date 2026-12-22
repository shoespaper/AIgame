package com.gameneko.aigame.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.gameneko.aigame.application.SceneBackgroundService.Asset;
import com.gameneko.aigame.application.SceneBackgroundService.Library;
import com.gameneko.aigame.application.SceneBackgroundService.Period;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.content.WorldBook;
import com.gameneko.aigame.content.WorldDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** 验证全局图片素材库只读取已登记的本地原图，不依赖玩家存档。 */
class ImageLibraryTests {
    @TempDir Path root;
    private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();
    private final GameRepository games = mock(GameRepository.class);

    /** 覆盖空库、同名图片、不同时间、缺失文件以及世界书已删除的情况。 */
    @Test
    void listsSavedImagesAcrossWorldsWithoutAGame() throws IOException {
        SceneBackgroundService service = new SceneBackgroundService(games, mock(ImageModelSettings.class),
                mock(ImageGenerationClient.class), mapper, root.toString());
        WorldBook world = new WorldBook(new WorldDefinition("forest", "1", "林地", "林地"));
        assertThat(service.libraries(List.of(world))).isEmpty();
        assertThat(root.resolve("worlds")).doesNotExist();

        UUID forest = UUID.nameUUIDFromBytes(world.id().getBytes(StandardCharsets.UTF_8));
        UUID removed = UUID.randomUUID();
        Asset day = asset(Period.DAY);
        Asset night = asset(Period.NIGHT);
        Asset missing = asset(Period.BASE);
        Path first = writeIndex(forest, List.of(day, missing));
        Path second = writeIndex(removed, List.of(night));
        Files.write(first.resolve(day.id() + ".png"), new byte[]{1});
        Files.write(second.resolve(night.id() + ".png"), new byte[]{2});
        // 即使存在同名文件，未登记在该库的图片也不能被读取。
        Files.write(first.resolve(night.id() + ".png"), new byte[]{3});

        assertThat(service.libraries(List.of(world))).containsExactlyInAnyOrder(
                new Library(forest, "林地", Map.of("grove", "林间"), List.of(day)),
                new Library(removed, null, Map.of("grove", "林间"), List.of(night)));
        assertThat(service.libraryImage(forest, day.id()).bytes()).containsExactly(1);
        assertThat(service.libraryImage(removed, night.id()).bytes()).containsExactly(2);
        assertThatThrownBy(() -> service.libraryImage(forest, night.id())).isInstanceOf(GameRequestException.class);
        assertThatThrownBy(() -> service.libraryImage(forest, missing.id())).isInstanceOf(GameRequestException.class);
        verifyNoInteractions(games);
        assertThat(root.resolve("games")).doesNotExist();
    }

    /** 构造同名素材。
     * @param period 素材绑定时段
     */
    private Asset asset(Period period) {
        return new Asset(UUID.randomUUID(), "grove", "林地", "image/png", 1, 1, Instant.EPOCH,
                null, null, period, null);
    }

    /** 写入与正式存储结构一致的测试索引。
     * @param id 素材库标识
     * @param assets 登记到该库的素材
     */
    private Path writeIndex(UUID id, List<Asset> assets) throws IOException {
        Path directory = Files.createDirectories(root.resolve("worlds").resolve(id.toString()));
        mapper.writeValue(directory.resolve("index.json").toFile(),
                Map.of("assets", assets, "defaults", Map.of(), "typeLabels", Map.of("grove", "林间")));
        return directory;
    }
}
