package com.gameneko.aigame.logging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;

/** 只读取固定的摘要卷，按时间保留最新的完整事件，限制单行和结果占用。 */
public final class LogExportReader {
    private static final Map<String, Integer> VOLUMES = Map.of("game", 2, "model", 2, "app", 1, "http", 1);
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_LINE = 256 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> FIELDS = Set.of(
            "@timestamp", "level", "logger_name", "requestId", "gameId", "turnId", "runId", "engineId", "worldId",
            "method", "route", "status", "code", "durationMs", "operation", "resourceType", "resourceId", "stage",
            "exceptionType", "reason", "purpose", "actionType", "revision", "expectedRevision", "actualRevision",
            "phase", "businessAttempt", "callIndex", "attempt", "attemptId", "model", "responseFormat", "upstreamStatus",
            "maxTokens", "promptTokens", "completionTokens", "proposedActionType", "outcome", "delayMs", "nextMaxTokens",
            "upstreamDiagnosis", "diagnosisSource", "upstreamErrorCode", "upstreamErrorParam", "upstreamRequestId",
            "field", "expectedType", "line", "column", "actual", "limit", "bytes", "mediaType", "width", "height",
            "templateId", "inputType", "inputLength", "choiceId", "commitStatus", "narrationStatus", "ruleResult",
            "eventCount", "proposalMs", "settlementMs", "descriptionMs", "connection", "sent", "nextStep");
    private final PriorityQueue<Row> rows = new PriorityQueue<>(Comparator.comparing(Row::time).thenComparingLong(Row::order));
    private final String requestId;
    private final String gameId;
    private final String turnId;
    private static final int RECENT = 300;
    private final int limit;
    private int bytes;
    private long order;
    private boolean partial;
    private boolean truncated;

    /** 校验互斥的查询条件，禁止把客户端参数用作文件路径。
     * @param requestId 单次请求 UUID，可空
     * @param gameId 回合所属游戏标识，须与回合同时提供
     * @param turnId 回合 UUID，可空
     */
    public LogExportReader(String requestId, String gameId, String turnId) {
        if ((gameId == null) != (turnId == null) || requestId != null && turnId != null
                || gameId != null && !gameId.matches("[A-Za-z0-9_-]{1,80}")) {
            throw new IllegalArgumentException("Invalid log filter");
        }
        this.requestId = uuid(requestId);
        this.gameId = gameId;
        this.turnId = uuid(turnId);
        limit = requestId == null && turnId == null ? RECENT : 2000;
    }

    /** 规范化完整标识。@param value 可空的请求或回合标识 */
    private static String uuid(String value) {
        if (value == null) return null;
        String normalized = UUID.fromString(value).toString();
        if (!normalized.equalsIgnoreCase(value)) throw new IllegalArgumentException("Invalid UUID");
        return normalized;
    }

    /** 从旧卷到活动卷读取各类摘要，每次查询使用一个新实例。
     * @param directory 服务端配置的日志目录
     */
    public Result read(Path directory) {
        for (Map.Entry<String, Integer> file : VOLUMES.entrySet()) {
            boolean olderVolume = false;
            for (int index = file.getValue(); index >= 0; index--) {
                Path path = directory.resolve(file.getKey() + ".log" + (index == 0 ? "" : "." + index));
                try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                    olderVolume = true;
                    readVolume(channel, file.getKey());
                } catch (NoSuchFileException missing) {
                    if (olderVolume || index == 0 && Files.isDirectory(directory)) partial = true;
                } catch (IOException failure) {
                    partial = true;
                }
            }
        }
        int count = rows.size();
        ByteArrayOutputStream result = new ByteArrayOutputStream(bytes);
        while (!rows.isEmpty()) {
            result.writeBytes(rows.remove().data());
            result.write('\n');
        }
        return new Result(result.toByteArray(), count, partial, truncated);
    }

    /** 按打开时的大小分块读取，忽略尚未换行的尾部，跳过过长的异常行。
     * @param channel 当前卷的只读通道
     * @param source 文件分类
     */
    private void readVolume(FileChannel channel, String source) throws IOException {
        long remaining = channel.size();
        ByteBuffer buffer = ByteBuffer.allocate(16384);
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        while (remaining > 0) {
            buffer.clear().limit((int) Math.min(remaining, buffer.capacity()));
            int size = channel.read(buffer);
            if (size <= 0) { partial = true; return; }
            remaining -= size;
            byte[] block = buffer.array();
            int start = 0;
            for (int i = 0; i <= size; i++) {
                if (i < size && block[i] != '\n') continue;
                if (line.size() <= MAX_LINE) line.write(block, start, i - start);
                start = i + 1;
                if (i == size) break;
                if (line.size() > MAX_LINE) partial = true;
                else if (line.size() > 0) accept(line.toByteArray(), source);
                line.reset();
            }
        }
    }

    /** 按顶层字段精确匹配并重新序列化允许的摘要字段。
     * @param line 已完整换行的 JSON 记录
     * @param source 日志分类
     */
    private void accept(byte[] line, String source) {
        try {
            JsonNode input = JSON.readTree(line);
            if (!input.isObject()) { partial = true; return; }
            if (requestId != null && !requestId.equals(input.path("requestId").asText())) return;
            if (turnId != null && (!turnId.equals(input.path("turnId").asText())
                    || !gameId.equals(input.path("gameId").asText()))) return;
            String message = input.path("message").asText();
            if ("model.content".equals(message)) return;
            Instant time = Instant.parse(input.path("@timestamp").asText());
            ObjectNode safe = JSON.createObjectNode().put("source", source)
                    .put("message", message.matches("[a-z][a-z0-9_.]{0,95}") ? message : "app.event");
            input.fields().forEachRemaining(pair -> {
                if (FIELDS.contains(pair.getKey()) && pair.getValue().isValueNode()) safe.set(pair.getKey(), pair.getValue());
            });
            if (input.path("worldFields").isArray()) {
                input.path("worldFields").forEach(field -> {
                    if (field.isTextual()) safe.withArray("worldFields").add(DiagnosticLog.identifier(field.asText()));
                });
            }
            if (input.path("events").isArray()) {
                input.path("events").forEach(event -> {
                    ObjectNode item = safe.withArray("events").addObject();
                    for (String key : Set.of("type", "subject", "target", "domain")) {
                        if (event.path(key).isTextual() && !event.path(key).asText().isEmpty()) {
                            item.put(key, DiagnosticLog.identifier(event.path(key).asText()));
                        }
                    }
                    if (event.path("amount").isIntegralNumber()) item.put("amount", event.path("amount").longValue());
                });
            }
            byte[] data = JSON.writeValueAsBytes(safe);
            rows.add(new Row(time, order++, data));
            bytes += data.length + 1;
            while (rows.size() > limit || bytes > MAX_BYTES) {
                if (limit != RECENT || bytes > MAX_BYTES) truncated = true;
                bytes -= rows.remove().data().length + 1;
            }
        } catch (IOException | DateTimeParseException malformed) {
            partial = true;
        }
    }

    /** 待归并的摘要。@param time 时间 @param order 读取顺序 @param data 脱敏的 UTF-8 内容 */
    private record Row(Instant time, long order, byte[] data) {}

    /** 导出结果。@param data 附件字节 @param count 行数 @param partial 有卷或记录无法读取 @param truncated 达到容量上限 */
    public record Result(byte[] data, int count, boolean partial, boolean truncated) {}
}
