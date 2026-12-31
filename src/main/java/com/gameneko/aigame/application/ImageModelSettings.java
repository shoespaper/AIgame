package com.gameneko.aigame.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.port.GamePersistenceException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** 管理独立的生图模型配置并向浏览器隐藏密钥。 */
@Service
public final class ImageModelSettings {
    private final ObjectMapper mapper;
    private final Path file;
    @Autowired
    private PlayerSpace players = PlayerSpace.local();

    /** 在发起操作的线程解析当前玩家的存储位置。 */
    private Path file() { return players.path(file, "image-model-settings.json"); }

    /** 配置生图模型设置的持久化位置。
     * @param mapper 用于读写设置的 JSON 序列化器
     * @param file 生图配置文件路径
     */
    public ImageModelSettings(ObjectMapper mapper,
                              @Value("${aigame.image.settings-file:./data/image-model-settings.json}") String file) {
        this.mapper = mapper;
        this.file = Path.of(file).toAbsolutePath().normalize();
    }

    /** 定义两个生图协议的默认基址和模型。 */
    public enum Protocol {
        OPENAI("https://api.openai.com/v1", "gpt-image-1.5"),
        VOLCENGINE_ARK("https://ark.cn-beijing.volces.com/api/v3", "doubao-seedream-5-5-261028");

        private final String baseUrl;
        private final String model;

        /** 保存协议的默认设置。
         * @param baseUrl API 基础地址
         * @param model 模型标识
         */
        Protocol(String baseUrl, String model) {
            this.baseUrl = baseUrl;
            this.model = model;
        }
    }

    /** 服务端保存的生图设置。
     * @param protocol 选择的生图协议
     * @param baseUrl 接口基础地址
     * @param model 模型或推理接入点标识
     * @param size 协议支持的图片尺寸
     * @param apiKey 仅用于服务端发出请求的密钥
     * @param advanced 可空的高级参数，缺省时使用推荐值
     */
    public record Config(Protocol protocol, String baseUrl, String model, String size, String apiKey,
                         ImageGenerationOptions advanced) {
        /** 补齐未配置的出图参数。 */
        public Config {
            advanced = ImageGenerationOptions.validate(protocol, model, advanced);
            if (size == null || size.isBlank()) size = ImageGenerationOptions.profile(protocol, model).defaultSize();
        }

        /** 仅为本次透明天空任务启用 PNG，沿用模型校验并移除 JPEG 压缩参数。 */
        public Config withTransparentSky() {
            if (!ImageGenerationOptions.profile(protocol, model).backgrounds().contains("transparent")) {
                throw GameRequestException.invalid("当前模型不支持透明背景，请切换模型或取消请求透明天空。");
            }
            ImageGenerationOptions options = new ImageGenerationOptions("png", "transparent", advanced.responseFormat(),
                    advanced.watermark(), advanced.promptOptimization(), advanced.aspectRatio(), advanced.referenceImages(),
                    advanced.quality(), null);
            return new Config(protocol, baseUrl, model, size, apiKey, options);
        }

        /** 返回密钥掩码及可编辑字段。 */
        @JsonIgnore
        public View view() { return new View(protocol, baseUrl, model, size, !apiKey.isBlank(), advanced); }

        /** 避免对象在诊断输出中暴露凭证。 */
        @Override public String toString() { return view().toString(); }
    }

    /** 浏览器读取的生图设置，包含配置状态。 */
    public record View(Protocol protocol, String baseUrl, String model, String size, boolean keyConfigured,
                       ImageGenerationOptions advanced) {}

    /** 浏览器提交的生图设置，空密钥表示沿用同一服务的密钥。 */
    public record Change(Protocol protocol, String baseUrl, String model, String size,
                         String apiKey, boolean clearKey, ImageGenerationOptions advanced) {
        /** 隐藏提交的密钥。 */
        @Override public String toString() { return "ImageModelSettings.Change[" + protocol + "]"; }
    }

    /** 读取服务端设置，首次访问返回不含密钥的默认配置。 */
    public synchronized Config read() {
        try {
            if (Files.isRegularFile(file())) return mapper.readValue(file().toFile(), Config.class);
            Protocol protocol = Protocol.OPENAI;
            return new Config(protocol, protocol.baseUrl, protocol.model, null, "", null);
        } catch (IOException exception) {
            throw new GamePersistenceException("无法读取生图配置", exception, "image_settings", null, "read", "decode");
        }
    }

    /** 校验并原子保存设置。
     * @param change 玩家提交的新设置
     */
    public synchronized View save(Change change) {
        Protocol protocol = Objects.requireNonNullElse(change.protocol(), Protocol.OPENAI);
        Config previous = read();
        String baseUrl = value(change.baseUrl(), protocol.baseUrl).replaceAll("/+$", "");
        URI uri;
        try { uri = URI.create(baseUrl); }
        catch (IllegalArgumentException exception) { throw GameRequestException.invalid("生图 Base URL 格式无效。"); }
        if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
            throw GameRequestException.invalid("生图 Base URL 必须是 HTTP 或 HTTPS 基础地址。");
        }
        String model = value(change.model(), protocol.model);
        if (model.length() > 200) throw GameRequestException.invalid("生图模型 ID 最多 200 个字符。");
        String size = ImageGenerationOptions.validateSize(protocol, model, change.size());
        String retainedKey = previous.protocol() == protocol && previous.baseUrl().equals(baseUrl) ? previous.apiKey() : "";
        String key = change.clearKey() ? "" : value(change.apiKey(), retainedKey);
        if (key.length() > 2048 || key.chars().anyMatch(code -> code <= 32 || code >= 127)) {
            throw GameRequestException.invalid("生图 API Key 格式无效。");
        }
        Config config = new Config(protocol, baseUrl, model, size, key, change.advanced());
        try {
            ImageStorageFiles.replace(file(), mapper.writeValueAsBytes(config));
            return config.view();
        } catch (IOException exception) {
            throw new GamePersistenceException("无法保存生图配置", exception, "image_settings", null, "write", "store");
        }
    }

    /** 对空白设置使用协议默认值。
     * @param text 玩家填写的可空字符串
     * @param fallback 空白时使用的默认值
     */
    private static String value(String text, String fallback) {
        return text == null || text.isBlank() ? fallback : text.strip();
    }
}
