package com.gameneko.aigame.logging;

import com.gameneko.aigame.api.LogExportController;
import com.gameneko.aigame.application.GameRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 用独立的本地文件核对摘要读取边界和接口访问条件。 */
class LogExportTests {
    @TempDir Path directory;
    private final String request = UUID.randomUUID().toString();
    private final String turn = UUID.randomUUID().toString();

    /** 构造带敏感哨兵字段的事件。@param second 事件在分钟内的秒数 */
    private String line(int second) {
        return """
                {"@timestamp":"2026-12-25T12:00:%02d+08:00","message":"turn.finished","requestId":"%s","gameId":"game-1","turnId":"%s","status":%d,"modelResponse":"SECRET","unknown":{"requestId":"SECRET"}}
                """.formatted(second, request, turn, second);
    }

    /** 跨卷归并并排除半行、旧混合文件、原文与其他请求。 */
    @Test
    void exportMatchesExactIdentifiersAndDropsPrivateData() throws IOException {
        Files.writeString(directory.resolve("game.log.1"), line(2));
        Files.writeString(directory.resolve("model.log.1"), line(1));
        Files.writeString(directory.resolve("model-content.log"), line(3));
        Files.writeString(directory.resolve("aigame.log"), line(4));
        Files.writeString(directory.resolve("http.log"), line(5).replace(request, "other") + line(6).strip());
        Files.writeString(directory.resolve("app.log"), "");
        Files.writeString(directory.resolve("model.log"), "");
        Files.writeString(directory.resolve("game.log"), "");
        LogExportReader.Result result = new LogExportReader(request, null, null).read(directory);
        String data = new String(result.data(), UTF_8);
        assertEquals(2, result.count());
        assertTrue(data.startsWith("{\"source\":\"model\""));
        assertFalse(data.contains("SECRET"));
        assertFalse(result.partial());
        assertEquals(3, new LogExportReader(null, "game-1", turn).read(directory).count());
        assertEquals(0, new LogExportReader(null, "game-2", turn).read(directory).count());
        Files.move(directory.resolve("game.log.1"), directory.resolve("game.log.2"));
        assertTrue(new LogExportReader(request, null, null).read(directory).partial());
    }

    /** 检查行数、字节限制和部分卷损坏的提示。 */
    @Test
    void limitsPreserveCompleteLines() throws IOException {
        Path file = directory.resolve("game.log");
        Files.writeString(file, "bad\n" + line(1).repeat(2001));
        assertEquals(300, new LogExportReader(null, null, null).read(directory).count());
        LogExportReader.Result result = new LogExportReader(request, null, null).read(directory);
        assertEquals(2000, result.count());
        assertTrue(result.partial());
        assertTrue(result.truncated());
        Files.writeString(file, line(1)
                .replace("game-1", "x".repeat(6000)).repeat(1000));
        result = new LogExportReader(request, null, null).read(directory);
        assertTrue(result.truncated());
        assertTrue(result.data().length <= 5 * 1024 * 1024);
        assertEquals(result.count(), new String(result.data(), UTF_8).lines().count());
    }

    /** 检查非法参数、空结果、禁用导出及非本机访问。 */
    @Test
    void validatesAccessAndFilters() {
        MockHttpServletRequest local = new MockHttpServletRequest();
        LogExportController controller = new LogExportController(directory.toString(), true);
        assertThrows(GameRequestException.class, () -> controller.export(local, null, "game", null));
        assertThrows(GameRequestException.class, () -> controller.export(local, request, "game", turn));
        assertThrows(GameRequestException.class, () -> controller.export(local, "../", null, null));
        assertThrows(GameRequestException.class, () -> controller.export(local, null, null, null));
        assertEquals(GameRequestException.Code.LOG_EXPORT_FORBIDDEN, assertThrows(GameRequestException.class,
                () -> new LogExportController(directory.toString(), false).export(local, null, null, null)).code());
        local.setRemoteAddr("192.0.2.1");
        assertEquals(GameRequestException.Code.LOG_EXPORT_FORBIDDEN, assertThrows(GameRequestException.class,
                () -> controller.export(local, null, null, null)).code());
    }
}
