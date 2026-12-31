package com.gameneko.aigame.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.application.ImageModelSettings.Config;
import com.gameneko.aigame.logging.DiagnosticLog;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.Base64;
import java.util.Iterator;
import java.util.Locale;
import java.util.Objects;

/** 调用生图服务并把 URL 或 Base64 结果校验为可持久化的图片。 */
@Component
public final class ImageGenerationClient {
    private static final int MAX_BYTES = 20 * 1024 * 1024;
    private static final int MAX_REPLY_BYTES = 28 * 1024 * 1024;
    private static final long MAX_PIXELS = 20_000_000;
    private final ObjectMapper mapper;

    /** 注入用于构造请求和解析响应的 JSON 序列化器。
     * @param mapper Spring 管理的 JSON 序列化器
     */
    public ImageGenerationClient(ObjectMapper mapper) { this.mapper = mapper; }

    /** 发送一次玩家触发的背景生成请求。
     * @param config 本次任务捕获的独立生图配置
     * @param prompt 已确认的绘图描述
     */
    public Picture generate(Config config, String prompt) {
        String responseFormat = Objects.requireNonNullElse(config.advanced().responseFormat(), "b64_json");
        String actualPrompt = imagePrompt(config, prompt);
        DiagnosticLog.ModelCall call = DiagnosticLog.modelCall("scene_background_image", responseFormat);
        long start = System.nanoTime();
        Integer status = null;
        String reason = "transport_error";
        Picture picture = null;
        String replyText = null;
        try {
            URI endpoint = URI.create(config.baseUrl() + "/images/generations");
            ObjectNode body = generationBody(config, actualPrompt);
            HttpURLConnection connection = open(endpoint, 180_000);
            try {
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setRequestProperty("Authorization", "Bearer " + config.apiKey());
                byte[] request = mapper.writeValueAsBytes(body);
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(request.length);
                try (OutputStream stream = connection.getOutputStream()) { stream.write(request); }
                status = connection.getResponseCode();
                if (status < 200 || status >= 300) throw rejection(status);
                JsonNode item = mapper.readTree(body(connection, MAX_REPLY_BYTES)).path("data").path(0);
                if (item.hasNonNull("error")) throw new Failure("provider_rejected", "生图服务未能完成本次生成。");
                replyText = item.path("revised_prompt").isTextual() ? item.path("revised_prompt").textValue() : null;
                if (replyText != null) replyText = replyText.replace(config.apiKey(), "[redacted]");
                byte[] bytes = item.path("b64_json").isTextual()
                        ? Base64.getDecoder().decode(item.path("b64_json").textValue())
                        : download(endpoint, item.path("url").asText());
                picture = inspect(bytes);
                return picture;
            } finally {
                connection.disconnect();
            }
        } catch (Failure failure) {
            reason = failure.reason();
            throw failure;
        } catch (SocketTimeoutException exception) {
            reason = "timeout";
            throw new Failure(reason, "生图服务或图片下载超时，可以重新生成。");
        } catch (IllegalArgumentException | JsonProcessingException exception) {
            reason = "invalid_output";
            throw new Failure(reason, "生图服务返回的图片数据无效。");
        } catch (IOException exception) {
            throw new Failure(reason, "无法连接生图服务或下载图片。");
        } finally {
            DiagnosticLog.imageModelAttempt(call, config.model(), actualPrompt.replace(config.apiKey(), "[redacted]"), replyText,
                    status, (System.nanoTime() - start) / 1_000_000, picture == null ? reason : null,
                    picture == null ? null : picture.bytes().length, picture == null ? null : picture.mediaType(),
                    picture == null ? null : picture.width(), picture == null ? null : picture.height());
        }
    }

    /** 为方舟的分辨率档位补充构图提示。
     * @param config 已校验的生图配置
     * @param prompt 玩家确认的绘图描述
     */
    private static String imagePrompt(Config config, String prompt) {
        String ratio = config.advanced().aspectRatio();
        if (ratio == null || ImageGenerationOptions.pixelSize(config.size())) return prompt;
        return prompt + "\n画面宽高比：" + ratio + "。";
    }

    /** 构造上游请求，仅发送当前协议和模型支持的选项。
     * @param config 已校验的生图配置
     * @param prompt 含构图要求的实际绘图描述
     */
    private ObjectNode generationBody(Config config, String prompt) {
        ImageGenerationOptions advanced = config.advanced();
        ObjectNode body = mapper.createObjectNode().put("model", config.model()).put("prompt", prompt).put("size", config.size());
        if (advanced.outputFormat() != null) body.put("output_format", advanced.outputFormat());
        if (advanced.background() != null) body.put("background", advanced.background());
        if (advanced.responseFormat() != null) body.put("response_format", advanced.responseFormat());
        if (advanced.watermark() != null) body.put("watermark", advanced.watermark());
        if (advanced.promptOptimization() != null) body.putObject("optimize_prompt_options").put("mode", advanced.promptOptimization());
        if (!advanced.referenceImages().isEmpty()) {
            body.set("image", mapper.valueToTree(advanced.referenceImages()));
        }
        if (advanced.quality() != null) body.put("quality", advanced.quality());
        if (advanced.outputCompression() != null) body.put("output_compression", advanced.outputCompression());
        return body;
    }

    /** 为上游 HTTP 状态分配稳定原因与界面提示。
     * @param status 生图上游 HTTP 状态
     */
    private static Failure rejection(int status) {
        return switch (status) {
            case 401, 403 -> new Failure("provider_auth_rejected", "生图服务拒绝了认证，请检查 API Key 和模型权限。");
            case 429 -> new Failure("provider_rate_limited", "生图服务请求受限，请检查额度或稍后重试。");
            default -> new Failure("provider_http_rejected", "生图服务拒绝请求（HTTP " + status + "），请检查模型和尺寸。");
        };
    }

    /** 下载上游返回的图片，不转发模型凭证。
     * @param endpoint 生图请求的已配置地址
     * @param value 上游返回的图片地址
     */
    private static byte[] download(URI endpoint, String value) throws IOException {
        URI url = URI.create(value);
        if (url.getHost() == null || url.getRawUserInfo() != null) {
            throw new Failure("invalid_output", "生图服务没有返回有效的图片。");
        }
        boolean sameOrigin = Objects.equals(endpoint.getScheme(), url.getScheme())
                && endpoint.getHost().equalsIgnoreCase(url.getHost()) && endpoint.getPort() == url.getPort();
        if (!sameOrigin) {
            if (PlayerSpace.isPlayerRequest()) throw new Failure("invalid_image_url", "共享模式只接受同源图片或 Base64。");
            if (!"https".equalsIgnoreCase(url.getScheme())) throw new Failure("invalid_image_url", "生图图片地址不受支持。");
            for (InetAddress address : InetAddress.getAllByName(url.getHost())) {
                byte[] ip = address.getAddress();
                if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                        || address.isSiteLocalAddress() || address.isMulticastAddress()
                        || (ip.length == 16 && (ip[0] & 0xfe) == 0xfc)) {
                    throw new Failure("invalid_image_url", "生图图片地址不受支持。");
                }
            }
        }
        HttpURLConnection connection = open(url, 30_000);
        try {
            if (connection.getResponseCode() != 200) throw new Failure("image_download_failed", "无法下载生图服务返回的图片。");
            return body(connection, MAX_BYTES);
        } finally {
            connection.disconnect();
        }
    }

    /** 创建带读取时限、且不自动跟随重定向的请求。
     * @param uri 确认使用的 HTTP 地址
     * @param readTimeout 单次读操作的最长等待毫秒数
     */
    private static HttpURLConnection open(URI uri, int readTimeout) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(readTimeout);
        connection.setInstanceFollowRedirects(false);
        return connection;
    }

    /** 有界读取响应体并关闭流。
     * @param connection 已收到成功状态的 HTTP 请求
     * @param limit 响应体允许的最大字节数
     */
    private static byte[] body(HttpURLConnection connection, int limit) throws IOException {
        if (connection.getContentLengthLong() > limit) throw new Failure("image_too_large", "生图结果超过大小限制。");
        try (InputStream stream = connection.getInputStream()) {
            byte[] bytes = stream.readNBytes(limit + 1);
            if (bytes.length > limit) throw new Failure("image_too_large", "生图结果超过大小限制。");
            return bytes;
        }
    }

    /** 校验图片能完整解码，并将兼容服务返回的 JPEG 转成 PNG。
     * @param bytes 上游返回的原始图片字节
     */
    private static Picture inspect(byte[] bytes) {
        if (bytes.length > MAX_BYTES) throw new Failure("image_too_large", "生图结果超过大小限制。");
        try (MemoryCacheImageInputStream stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException();
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!"png".equals(format) && !"jpeg".equals(format)) throw new IOException();
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) throw new IOException();
                BufferedImage image = reader.read(0);
                if ("png".equals(format)) return new Picture(bytes, "image/png", width, height);
                ByteArrayOutputStream png = new ByteArrayOutputStream();
                if (!ImageIO.write(image, "png", png)) throw new IOException();
                if (png.size() > MAX_BYTES) throw new Failure("image_too_large", "转换后的 PNG 图片超过大小限制。");
                return new Picture(png.toByteArray(), "image/png", width, height);
            } finally {
                reader.dispose();
            }
        } catch (IOException exception) {
            throw new Failure("invalid_image", "生图结果必须是可读取的 PNG 或 JPEG 图片。");
        }
    }

    /** 已验证的 PNG 数据与媒体信息。 */
    public record Picture(byte[] bytes, String mediaType, int width, int height) {}

    /** 可向玩家报告的生图失败，携带稳定原因。 */
    static final class Failure extends RuntimeException {
        private final String reason;

        /** 创建安全的失败结果。
         * @param reason 固定原因码
         * @param message 用户可以看到的提示
         */
        private Failure(String reason, String message) {
            super(message);
            this.reason = reason;
        }

        /** 返回稳定的失败原因。 */
        String reason() { return reason; }
    }
}
