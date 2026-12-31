package com.gameneko.aigame.api;

import com.gameneko.aigame.application.PlayerSpace;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.logging.LogExportReader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** 为本机开发者提供分卷日志摘要的附件下载。 */
@RestController
public final class LogExportController {
    private static final DateTimeFormatter EXPORT_TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final MediaType UTF8_TEXT = MediaType.parseMediaType("text/plain; charset=UTF-8");
    private final Path directory;
    private final boolean enabled;

    /** 绑定日志输出文件和本机导出开关。
     * @param directory 与 Logback 共用的当前日志路径
     * @param enabled 是否启用本机日志导出
     */
    public LogExportController(@Value("${aigame.logging.directory}") String directory,
                               @Value("${aigame.logging.export-enabled:true}") boolean enabled) {
        this.directory = Path.of(directory).toAbsolutePath().normalize();
        this.enabled = enabled;
    }

    /** 识别 Servlet 容器返回的本机 IPv4 或 IPv6 地址。
     * @param remoteAddress 直接连接的对端地址
     */
    private static boolean isLocal(String remoteAddress) {
        return "127.0.0.1".equals(remoteAddress) || "::1".equals(remoteAddress)
                || "0:0:0:0:0:0:0:1".equals(remoteAddress) || "::ffff:127.0.0.1".equals(remoteAddress);
    }

    /** 下载指定范围的完整摘要，并将空日志及读取失败转换成 API 错误。
     * @param requestId 可空的请求标识
     * @param gameId 可空的存档标识
     * @param turnId 可空的回合标识
     * @param request 当前 Servlet 请求，用于确认连接来自本机
     */
    @GetMapping("/api/settings/logs/export")
    public ResponseEntity<byte[]> export(HttpServletRequest request, @RequestParam(required = false) String requestId,
                                         @RequestParam(required = false) String gameId, @RequestParam(required = false) String turnId) {
        if (PlayerSpace.isPlayerRequest() || !enabled || !isLocal(request.getRemoteAddr())) {
            throw new GameRequestException(GameRequestException.Code.LOG_EXPORT_FORBIDDEN, "当前连接无法导出日志。");
        }

        LogExportReader reader;
        try {
            reader = new LogExportReader(requestId, gameId, turnId);
        } catch (IllegalArgumentException invalid) {
            throw GameRequestException.invalid("请提供有效的请求 ID，或同时提供游戏 ID 和回合 ID。");
        }
        LogExportReader.Result result = reader.read(directory);
        if (result.count() == 0) {
            if (result.partial()) throw new GameRequestException(GameRequestException.Code.LOG_EXPORT_FAILED,
                    "部分日志无法读取，未找到可导出的记录。");
            throw new GameRequestException(GameRequestException.Code.LOGS_NOT_AVAILABLE, "未找到匹配记录，请检查标识或日志保留范围。");
        }
        String fileName = "aigame-logs-" + EXPORT_TIMESTAMP.format(LocalDateTime.now()) + ".log";
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(UTF8_TEXT)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
                .header("X-Log-Count", Integer.toString(result.count()))
                .header("X-Log-Partial", Boolean.toString(result.partial()))
                .header("X-Log-Truncated", Boolean.toString(result.truncated()))
                .body(result.data());
    }
}
