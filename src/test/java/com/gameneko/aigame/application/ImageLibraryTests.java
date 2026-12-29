package com.gameneko.aigame.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.gameneko.aigame.application.SceneBackgroundService.Asset;
import com.gameneko.aigame.application.SceneBackgroundService.AssetRef;
import com.gameneko.aigame.application.SceneBackgroundService.Library;
import com.gameneko.aigame.application.SceneBackgroundService.Period;
import com.gameneko.aigame.application.SceneBackgroundService.Selection;
import com.gameneko.aigame.application.SceneBackgroundService.View;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.content.WorldBook;
import com.gameneko.aigame.content.WorldDefinition;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.narrative.SceneDescription;
import com.gameneko.aigame.narrative.SceneTypes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 验证独立素材浏览和游戏内跨库引用。 */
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
                new Library(forest, "林地", SceneTypes.LABELS, List.of(day)),
                new Library(removed, null, SceneTypes.LABELS, List.of(night)));
        assertThat(service.libraryImage(forest, day.id()).bytes()).containsExactly(1);
        assertThat(service.libraryImage(removed, night.id()).bytes()).containsExactly(2);
        assertThatThrownBy(() -> service.libraryImage(forest, night.id())).isInstanceOf(GameRequestException.class);
        assertThatThrownBy(() -> service.libraryImage(forest, missing.id())).isInstanceOf(GameRequestException.class);
        verifyNoInteractions(games);
        assertThat(root.resolve("games")).doesNotExist();
    }

    /** 本库底图优先于外库时段图，手选可跨时段，换场不能继续提交旧选择。 */
    @Test
    void manualReferenceSurvivesReloadWithoutCopyingOrRebinding() throws IOException {
        GameInstance<?> game = GameInstance.narrativeOnly("game", new WorldState("forest", "1", 1, "设定", "",
                "林地", "区域", "", 1, "白天", Map.of(), "", List.of(), List.of(), Map.of(), List.of()));
        when(games.load("game")).thenReturn(Optional.of(game));
        ImageModelSettings settings = new ImageModelSettings(mapper, root.resolve("settings.json").toString());
        ImageGenerationClient client = mock(ImageGenerationClient.class);
        SceneBackgroundService service = new SceneBackgroundService(games, settings, client, mapper, root.toString());
        UUID local = service.view("game").libraryId();
        UUID remote = UUID.randomUUID();
        Asset base = asset(Period.BASE);
        Asset day = asset(Period.DAY);
        Asset night = asset(Period.NIGHT);
        Path source = writeIndex(remote, List.of(day, night));
        Files.write(source.resolve(day.id() + ".png"), new byte[]{1});
        Files.write(source.resolve(night.id() + ".png"), new byte[]{2});
        String original = Files.readString(source.resolve("index.json"));
        service.observe(game, new SceneDescription("forest", null, "林地", false, false, false));
        assertThat(service.view("game").background()).isEqualTo(day);
        Path target = writeIndex(local, List.of(base));
        Files.write(target.resolve(base.id() + ".png"), new byte[]{3});
        View view = service.view("game");
        assertThat(view.background()).isEqualTo(base);
        UUID context = view.sceneContextId();
        Selection selection = new Selection(context, null, new AssetRef(remote, night.id()));
        assertThatThrownBy(() -> service.select("game", new Selection(context, null, new AssetRef(local, night.id()))))
                .isInstanceOf(GameRequestException.class);
        assertThat(service.select("game", selection).background()).isEqualTo(night);
        SceneBackgroundService reopened = new SceneBackgroundService(games, settings, client, mapper, root.toString());
        assertThat(reopened.view("game").backgroundLibraryId()).isEqualTo(remote);
        assertThat(reopened.view("game").manualSelection()).isTrue();
        assertThat(target.resolve(night.id() + ".png")).doesNotExist();
        assertThat(Files.readString(source.resolve("index.json"))).isEqualTo(original);
        assertThat(reopened.select("game", new Selection(context, null, null)).background()).isEqualTo(base);
        reopened.select("game", selection);
        Files.delete(source.resolve(night.id() + ".png"));
        assertThat(reopened.view("game").background()).isEqualTo(base);
        assertThatThrownBy(() -> reopened.select("game", selection)).isInstanceOf(GameRequestException.class);
        reopened.observe(game, new SceneDescription("cave", null, "洞穴", true, false, true));
        assertThat(reopened.view("game").manualSelection()).isFalse();
        assertThatThrownBy(() -> reopened.select("game", selection)).isInstanceOf(GameRequestException.class);
        verifyNoInteractions(client);
    }

    /** 构造同名素材。
     * @param period 素材绑定时段
     */
    private Asset asset(Period period) {
        return new Asset(UUID.randomUUID(), "forest", "林地", "image/png", 1, 1, Instant.EPOCH,
                null, null, null, period, null);
    }

    /** 写入与正式存储结构一致的测试索引。
     * @param id 素材库标识
     * @param assets 登记到该库的素材
     */
    private Path writeIndex(UUID id, List<Asset> assets) throws IOException {
        Path directory = Files.createDirectories(root.resolve("worlds").resolve(id.toString()));
        mapper.writeValue(directory.resolve("index.json").toFile(),
                Map.of("assets", assets, "defaults", Map.of()));
        return directory;
    }
}
