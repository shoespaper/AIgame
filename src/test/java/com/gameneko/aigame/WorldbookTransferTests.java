package com.gameneko.aigame;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.api.GameCatalogController;
import com.gameneko.aigame.api.GlobalExceptionHandler;
import com.gameneko.aigame.api.WorldbookFile;
import com.gameneko.aigame.application.GameInstanceService;
import com.gameneko.aigame.application.InitializeWorldRequest;
import com.gameneko.aigame.application.WorldInitializationService;
import com.gameneko.aigame.content.ClasspathContentCatalog;
import com.gameneko.aigame.content.WorldFocus;
import com.gameneko.aigame.content.WorldbookDefinition;
import com.gameneko.aigame.infrastructure.ClasspathGameEngineCatalog;
import com.gameneko.aigame.infrastructure.ClasspathGameEngineFactory;
import com.gameneko.aigame.persistence.FileTemplateRepository;
import com.gameneko.aigame.persistence.FileWorldbookRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Path;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 使用真实世界书仓储和 MVC 请求验证交换流程，仅在开局时替代角色提案模型。 */
class WorldbookTransferTests {
    private static final String BASE = "/api/games/initialization/worldbooks/";
    private static final String BODY = "# 雾港\r\n\r\n<script>星湖</script>\n---\n  ";
    private final ObjectMapper mapper = new ObjectMapper();
    private ClasspathContentCatalog catalog;
    private FileWorldbookRepository files;
    private GameCatalogController api;
    private MockMvc mvc;

    /** 初始化隔离目录。@param directory 测试专用临时目录 */
    @BeforeEach
    void setup(@TempDir Path directory) {
        files = new FileWorldbookRepository(mapper, directory.resolve("books"));
        FileTemplateRepository templates = new FileTemplateRepository(mapper, directory.resolve("templates"));
        catalog = new ClasspathContentCatalog(mapper, new DefaultResourceLoader(), files, templates);
        api = new GameCatalogController(catalog, catalog, new ClasspathGameEngineCatalog(), files, templates);
        mvc = MockMvcBuilders.standaloneSetup(api).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    /** 构造上传文件。@param extension 扩展名 @param text 文件正文 */
    private MockMultipartFile upload(String extension, String text) {
        return new MockMultipartFile("file", "测试." + extension, "application/octet-stream", text.getBytes(UTF_8));
    }

    /** 核对三种格式、同名副本、编辑和无类型开局初始化。 */
    @Test
    void roundTrip() throws Exception {
        String name = "双月: \"雾港\"";
        List<String> genres = List.of("fantasy", "scifi");
        files.save(new WorldbookDefinition("source", "2.3", name, "fantasy", "", BODY,
                new WorldFocus(genres, List.of("adventure"))));
        for (String ext : List.of("md", "json", "txt")) {
            String raw = mvc.perform(get(BASE + "source/export").param("format", ext)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(UTF_8);
            assertFalse(raw.contains("adventure"));
            assertFalse(raw.contains("worldbook_id"));
            if (ext.equals("txt")) assertEquals(BODY, raw);
            MockMultipartFile file = upload(ext, raw);
            int before = files.available().size();
            WorldbookFile preview = mapper.readValue(mvc.perform(multipart(BASE + "import/preview").file(file))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray(), WorldbookFile.class);
            assertEquals(before, files.available().size());
            assertEquals(BODY, preview.descriptionHint());
            assertEquals(ext.equals("txt") ? List.of() : genres, preview.genres());
            if (!ext.equals("txt")) {
                assertEquals(name, preview.name());
                assertEquals("2.3", preview.version());
            }
            List<String> selected = ext.equals("md") ? List.of() : genres.reversed();
            MockMultipartFile options = new MockMultipartFile("options", "blob", "application/json",
                    mapper.writeValueAsBytes(new GameCatalogController.ImportOptions(name, selected)));
            String id = mapper.readTree(mvc.perform(multipart(BASE + "import").file(file).file(options))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray()).get("worldbookId").asText();
            assertNotEquals("source", id);
            assertEquals(before + 1, files.available().size());
            assertEquals(BODY, api.worldbook(id).descriptionHint());
            api.updateWorldbook(id, new GameCatalogController.WorldbookEdit("新名字", "修改后"));
            assertEquals(BODY, api.worldbook("source").descriptionHint());
            assertEquals(new WorldFocus(selected, List.of()), catalog.worldBook(id).narrative().focus());
            GameInstanceService games = new GameInstanceService(new WorldInitializationService(catalog), catalog,
                    new ClasspathGameEngineFactory(), CharacterFixture.model());
            assertEquals(id, games.initializeWithDefaults("test-" + ext, InitializeWorldRequest.defaults(id), "ap").worldId());
        }
    }

    /** 读取现有仓储文件、普通分隔线和 BOM，不继承本局玩法或标识。 */
    @Test
    void existingFiles() {
        files.save(new WorldbookDefinition("source", "1.0", "原书", "fantasy", "", BODY,
                new WorldFocus(List.of("fantasy"), List.of("adventure"))));
        WorldbookFile source = api.preview(upload("JSON", files.readDocument("source").toString()));
        assertEquals(List.of("fantasy"), source.genres());
        String note = "---\ntitle: 星湖\n---\n" + BODY;
        assertEquals(note, api.preview(upload("md", "\uFEFF" + note)).descriptionHint());
        assertEquals(List.of("fantasy"), api.preview(upload("md",
                "---\r\nformat_version: 1\r\ngenres: [fantasy]\r\n---\r\n" + BODY)).genres());
        assertFalse(api.catalog().genreChoices().isEmpty());
    }

    /** 非法文件和篡改的确认参数不能创建条目。 */
    @Test
    void rejectsInvalid() throws Exception {
        for (MockMultipartFile file : List.of(upload("md", "---\nformat_version: 1\n"),
                upload("md", "---\nformat_version: 1\ngenres: [fantasy, fantasy]\n---\n正文"),
                upload("md", "---\nformat_version: 1\nname: &a foo\ntype: *a\n---\n正文"),
                upload("md", "---\nformat_version: 2\n---\n正文"), upload("txt", " \t"),
                upload("json", "{}"), upload("json", "{\"a\":1,\"a\":2}"), upload("zip", "abc"),
                upload("txt", "a".repeat(WorldbookFile.MAX_BYTES + 1)),
                new MockMultipartFile("file", "a.txt", "text/plain", new byte[]{(byte) 255}))) {
            mvc.perform(multipart(BASE + "import/preview").file(file)).andExpect(status().isBadRequest());
        }
        for (List<String> ids : List.of(List.of("adventure"), List.of("fantasy", "scifi", "campus"))) {
            assertThrows(IllegalArgumentException.class, () -> api.importWorldbook(upload("txt", BODY),
                    new GameCatalogController.ImportOptions("双月", ids)));
        }
        assertTrue(files.available().isEmpty());
    }
}
