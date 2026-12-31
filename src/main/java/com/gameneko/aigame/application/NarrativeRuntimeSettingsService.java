package com.gameneko.aigame.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** 管理当前玩家的文字模型目录，校验用途引用并隔离服务凭据。 */
@Service
public final class NarrativeRuntimeSettingsService {
    public static final int DEFAULT_MAX_TOKENS = 2048;
    public static final int MAX_ALLOWED_MAX_TOKENS = 65536;
    public static final int MIN_ALLOWED_MAX_TOKENS = 256;
    private final ObjectMapper mapper;
    private final Path path;
    @Autowired
    private PlayerSpace players = PlayerSpace.local();

    /** 在发起操作的线程解析当前玩家的存储位置。 */
    private Path path() { return players.path(path, "narrative-settings.json"); }

    /** 连接前按实例策略再次检查目标。
     * @param base 已规范化的文字模型基础地址
     */
    public void requireModelBase(String base) { players.requireModelBase(base); }

    /** 定位配置文件。
     * @param mapper 配置序列化器
     * @param file 本机配置文件路径
     */
    public NarrativeRuntimeSettingsService(ObjectMapper mapper,
            @Value("${aigame.narrative.settings-file:./data/narrative-settings.json}") String file) {
        this.mapper = mapper;
        path = Path.of(file).toAbsolutePath().normalize();
    }

    /** 服务端报文协议。 */
    public enum Protocol { OPENAI_CHAT, ANTHROPIC }
    /** 上游预算字段。 */
    public enum TokenField { max_tokens, max_completion_tokens }
    /** 模型的请求参数。
     * @param id 上游模型标识
     * @param maxTokens 首轮输出预算
     * @param tokenField 预算字段名
     * @param jsonObject 是否发送 Chat JSON 模式参数
     */
    public record Model(String id, Integer maxTokens, TokenField tokenField, boolean jsonObject) {
        /** 补齐默认预算并约束输出范围。 */
        public Model {
            maxTokens = maxTokens == null || maxTokens < MIN_ALLOWED_MAX_TOKENS ? DEFAULT_MAX_TOKENS
                    : Math.min(maxTokens, MAX_ALLOWED_MAX_TOKENS);
            if (tokenField == null) tokenField = TokenField.max_tokens;
        }
    }
    /** 服务商记录，接口仅返回移除密钥后的副本。
     * @param id 服务商稳定标识
     * @param name 显示名
     * @param protocol 上游协议
     * @param baseUrl 版本化基础地址
     * @param models 已登记的模型
     * @param apiKey 密钥，提交时留空表示同地址沿用
     * @param clearKey 是否删除已存密钥
     * @param keyConfigured 返回页面的密钥状态
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Provider(UUID id, String name, Protocol protocol, String baseUrl, List<Model> models,
                           String apiKey, boolean clearKey, boolean keyConfigured) {
        /** 创建对外可见的副本。 */
        Provider masked() {
            return new Provider(id, name, protocol, baseUrl, models, null, false, apiKey != null && !apiKey.isBlank());
        }

        /** 限制调试输出，避免凭据进入日志。 */
        @Override public String toString() { return "Provider[" + id + "]"; }
    }
    /** 用途绑定。
     * @param providerId 服务商标识
     * @param modelId 上游模型标识
     */
    public record Binding(UUID providerId, String modelId) {}
    /** 已选调用目标。
     * @param provider 服务商及凭据
     * @param model 具体模型
     */
    public record Target(Provider provider, Model model) {}
    /** 完整配置。
     * @param enabled 是否允许游戏调用
     * @param providers 服务目录
     * @param defaultBinding 默认 GM
     * @param judgeBinding 可空的独立验收绑定
     * @param revision 编辑版本，防止覆盖其他窗口的修改
     * @param requiresSetup 是否需替换旧版文件
     */
    public record Settings(boolean enabled, List<Provider> providers, Binding defaultBinding, Binding judgeBinding,
                           UUID revision, boolean requiresSetup) {
        /** 输出不含密钥的界面配置。 */
        public Settings masked() {
            return new Settings(enabled, providers.stream().map(Provider::masked).toList(),
                    defaultBinding, judgeBinding, revision, requiresSetup);
        }

        /** 解析本次请求的目标，已指定但失效的验收模型禁止自动改用默认服务。
         * @param judge 是否为世界草案独立验收
         */
        public Target resolve(boolean judge) {
            if (!enabled) throw required();
            Binding binding = judge && judgeBinding != null ? judgeBinding : defaultBinding;
            if (binding == null) throw required();
            Provider provider = providers.stream().filter(p -> p.id().equals(binding.providerId()))
                    .findFirst().orElseThrow(NarrativeRuntimeSettingsService::required);
            Model model = provider.models().stream().filter(m -> m.id().equals(binding.modelId()))
                    .findFirst().orElseThrow(NarrativeRuntimeSettingsService::required);
            return new Target(provider, model);
        }
    }

    /** 配置缺失时阻止启动模型调用。 */
    private static GameRequestException required() {
        return new GameRequestException(GameRequestException.Code.MODEL_CONFIGURATION_REQUIRED, "请配置有效的文字模型和用途");
    }

    /** 读取存储快照，旧版文件仅提示重设，不解析旧凭据。 */
    public synchronized Settings read() {
        try {
            if (!Files.exists(path())) return new Settings(false, List.of(), null, null, null, false);
            JsonNode tree = mapper.readTree(path().toFile());
            if (tree == null) throw required();
            if (tree.isObject() && !tree.has("providers") && tree.has("apiKey")) {
                return new Settings(false, List.of(), null, null, null, true);
            }
            Settings saved = mapper.treeToValue(tree, Settings.class);
            if (saved == null || saved.providers() == null || saved.revision() == null) throw required();
            List<Provider> checked = new ArrayList<>();
            Set<UUID> ids = new HashSet<>();
            for (Provider provider : saved.providers()) {
                Provider normalized = prepare(provider, new Settings(false, List.of(), null, null, null, false));
                if (!ids.add(normalized.id())) throw required();
                checked.add(normalized);
            }
            return new Settings(saved.enabled(), List.copyOf(checked), saved.defaultBinding(), saved.judgeBinding(),
                    saved.revision(), false);
        } catch (IOException | GameRequestException failure) {
            throw new GameRequestException(GameRequestException.Code.MODEL_CONFIGURATION_REQUIRED, "文字模型配置文件无法读取，请检查文件");
        }
    }

    /** 按旧配置核验目的地址和密钥绑定，用于测试、发现及保存。
     * @param input 当前表单服务
     * @param saved 已保存的配置快照
     */
    public Provider prepare(Provider input, Settings saved) {
        if (input == null || input.id() == null || input.protocol() == null || input.baseUrl() == null
                || input.models() == null || input.name() == null || input.name().isBlank()) {
            throw GameRequestException.invalid("请填写服务名称、协议和地址");
        }
        String base = input.baseUrl().strip().replaceFirst("/+$", "");
        URI uri;
        try { uri = URI.create(base); }
        catch (IllegalArgumentException failure) { throw GameRequestException.invalid("服务地址格式不正确"); }
        boolean local = uri.getHost() != null && Set.of("127.0.0.1", "localhost", "[::1]").contains(uri.getHost());
        if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || !uri.normalize().equals(uri) || uri.getPort() > 65535 || uri.getPort() == 0
                || !("https".equals(uri.getScheme()) || local && "http".equals(uri.getScheme()))
                || base.endsWith("/chat/completions") || base.endsWith("/messages") || base.endsWith("/models")) {
            throw GameRequestException.invalid("请填写 HTTPS 基础地址，本机回环可用 HTTP，不含具体接口、查询或凭据");
        }
        String key = input.apiKey() == null ? "" : input.apiKey().strip();
        if (input.clearKey() && !key.isEmpty()) throw GameRequestException.invalid("不能同时清除和替换密钥");
        if (key.isEmpty() && !input.clearKey()) {
            key = saved.providers().stream().filter(p -> input.id().equals(p.id()) && input.protocol() == p.protocol()
                    && base.equals(p.baseUrl())).map(Provider::apiKey).filter(k -> k != null).findFirst().orElse("");
        }
        if (!local && key.isBlank()) throw GameRequestException.invalid("云端服务需要密钥，变更地址或协议后请重新填写");
        if (!key.matches("[!-~]*")) throw GameRequestException.invalid("密钥不能包含空白或非 ASCII 字符");
        Set<String> names = new HashSet<>();
        for (Model model : input.models()) {
            if (model == null || model.id() == null || model.id().isBlank() || !model.id().equals(model.id().strip())
                    || !names.add(model.id())) throw GameRequestException.invalid("模型 ID 不能为空、重复或带首尾空格");
            if (input.protocol() == Protocol.ANTHROPIC && (model.jsonObject() || model.tokenField() != TokenField.max_tokens)) {
                throw GameRequestException.invalid("Messages 仅支持 max_tokens 和提示约束");
            }
        }
        return new Provider(input.id(), input.name().strip(), input.protocol(), base, List.copyOf(input.models()),
                key, false, !key.isBlank());
    }

    /** 校验整个目录后原子替换配置，返回脱敏副本。
     * @param change 当前编辑版本和所有服务商
     */
    public synchronized Settings write(Settings change) {
        Settings previous = read();
        if (change == null || change.providers() == null || previous.requiresSetup() != change.requiresSetup()
                || !Objects.equals(previous.revision(), change.revision())) {
            throw GameRequestException.invalid("配置已变化，请刷新后重新编辑");
        }
        List<Provider> providers = new ArrayList<>();
        Set<UUID> ids = new HashSet<>();
        for (Provider input : change.providers()) {
            Provider provider = prepare(input, previous);
            if (!ids.add(provider.id())) throw GameRequestException.invalid("服务商标识重复");
            providers.add(provider);
        }
        Settings next = new Settings(change.enabled(), List.copyOf(providers), change.defaultBinding(), change.judgeBinding(),
                UUID.randomUUID(), false);
        Settings active = new Settings(true, next.providers(), next.defaultBinding(), next.judgeBinding(), next.revision(), false);
        if (next.enabled() || next.defaultBinding() != null) active.resolve(false);
        if (next.judgeBinding() != null) active.resolve(true);
        try {
            Files.createDirectories(path().getParent());
            Path temp = Files.createTempFile(path().getParent(), "narrative-", ".tmp");
            try {
                mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), next);
                if (previous.requiresSetup()) Files.copy(path(), path().resolveSibling(path().getFileName() + "." + next.revision() + ".bak"));
                Files.move(temp, path(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally { Files.deleteIfExists(temp); }
            return next.masked();
        } catch (IOException failure) { throw new IllegalStateException("无法保存文字模型设置"); }
    }
}
