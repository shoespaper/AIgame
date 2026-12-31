package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.application.ModelSettingsScope;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Model;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Protocol;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Provider;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Settings;
import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Target;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 根据当前操作的固定配置选择文字服务，检测使用独立的未保存表单。 */
public final class RuntimeNarrativeProvider {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final RestClient.Builder builder;
    private final ObjectMapper mapper;
    private final NarrativeRuntimeSettingsService settings;

    /** 初始化公共请求组件。
     * @param builder 每次克隆的客户端构造器
     * @param mapper JSON 映射器
     * @param settings 文字配置服务
     */
    public RuntimeNarrativeProvider(RestClient.Builder builder, ObjectMapper mapper, NarrativeRuntimeSettingsService settings) {
        this.builder = builder;
        this.mapper = mapper;
        this.settings = settings;
    }

    /** 使用默认 GM 处理叙事。
     * @param prompt 当前叙事提示
     */
    public NarrativeResponse respond(NarrativePrompt prompt) {
        return provider(false, prompt.singleAttempt()).respond(prompt);
    }

    /** 请求带原有重试策略的结构化回复。
     * @param operation 固定业务阶段
     * @param instruction 系统消息
     * @param input 用户消息
     */
    public JsonNode completeJson(String operation, String instruction, String input) {
        return provider(WorldDraftModel.JUDGE_STAGE.equals(operation), false).completeJson(operation, instruction, input);
    }

    /** 仅世界草案验收使用独立绑定，其他 JSON 业务继续使用 GM。
     * @param operation 固定业务阶段
     * @param instruction 系统消息
     * @param input 用户消息
     */
    public JsonNode completeJsonOnce(String operation, String instruction, String input) {
        return provider(WorldDraftModel.JUDGE_STAGE.equals(operation), true).completeJsonOnce(operation, instruction, input);
    }

    /** 绑定本次操作使用的模型。
     * @param judge 是否为世界验收
     * @param bounded 是否应用单次调用时限
     */
    private StructuredNarrativeProvider provider(boolean judge, boolean bounded) {
        Settings snapshot = ModelSettingsScope.current();
        Target target = (snapshot == null ? settings.read() : snapshot).resolve(judge);
        return create(target.provider(), target.model(), bounded ? 90 : 180);
    }

    /** 组装单次通信与公共解析层。
     * @param provider 服务商记录
     * @param model 选中模型
     * @param seconds 读取超时秒数
     */
    private StructuredNarrativeProvider create(Provider provider, Model model, int seconds) {
        return new StructuredNarrativeProvider(new ModelTransport(client(provider, seconds), mapper,
                provider.id().toString(), provider.protocol(), model));
    }

    /** 按服务商配置鉴权，免密连接不发送认证头。
     * @param provider 已核验的服务商
     * @param seconds 读取超时秒数
     */
    private RestClient client(Provider provider, int seconds) {
        settings.requireModelBase(provider.baseUrl());
        verifyDestination(provider.baseUrl());
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HTTP);
        factory.setReadTimeout(Duration.ofSeconds(seconds));
        RestClient.Builder result = builder.clone().requestFactory(factory).baseUrl(provider.baseUrl())
                .defaultHeader("Content-Type", "application/json");
        if (provider.protocol() == Protocol.ANTHROPIC) {
            result.defaultHeader("anthropic-version", "2023-06-01");
            if (!provider.apiKey().isBlank()) result.defaultHeader("x-api-key", provider.apiKey());
        } else if (!provider.apiKey().isBlank()) result.defaultHeader("Authorization", "Bearer " + provider.apiKey());
        return result.build();
    }

    /** 仅显式回环地址可访问本机，阻止其他服务地址解析到内网或链路本地。
     * @param base 已验证协议的基础地址
     */
    private static void verifyDestination(String base) {
        String host = URI.create(base).getHost();
        boolean loopback = Set.of("127.0.0.1", "localhost", "[::1]").contains(host);
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                byte[] ip = address.getAddress();
                if (address.isLoopbackAddress() != loopback || address.isAnyLocalAddress() || address.isLinkLocalAddress()
                        || address.isSiteLocalAddress() || address.isMulticastAddress()
                        || (ip.length == 16 && (ip[0] & 0xfe) == 0xfc)) {
                    throw new NarrativeProviderException("仅支持公网 HTTPS 或显式本机回环地址", false, null, "invalid_destination", null);
                }
            }
        } catch (UnknownHostException failure) {
            throw new NarrativeProviderException("模型服务地址无法解析", true, null, "connection_failed", null);
        }
    }

    /** 读取模型目录首页，限制响应体和候选数，不修改用户选择。
     * @param input 未保存服务商表单
     */
    public List<String> discover(Provider input) {
        Provider provider = settings.prepare(input, settings.read());
        try {
            return client(provider, 20).get().uri("/models").exchange((request, response) -> {
                int status = response.getStatusCode().value();
                if (status != 200) throw GameRequestException.invalid(httpMessage(status));
                int limit = 2 * 1024 * 1024;
                byte[] bytes = response.getBody().readNBytes(limit + 1);
                if (bytes.length > limit) throw GameRequestException.invalid("模型列表过大，请手动添加");
                JsonNode data = mapper.readTree(bytes).path("data");
                Set<String> models = new LinkedHashSet<>();
                if (data.isArray()) for (JsonNode entry : data) {
                    String id = entry.path("id").textValue();
                    if (id != null && !id.isBlank()) models.add(id);
                    if (models.size() >= 500) break;
                }
                return List.copyOf(models);
            });
        } catch (RestClientException failure) {
            throw GameRequestException.invalid("获取目录失败，请检查地址或手动添加模型");
        }
    }

    /** 用一次无存档数据的短请求检查 JSON 字段。
     * @param input 未保存服务商表单
     * @param modelId 该服务的具体模型标识
     */
    public void check(Provider input, String modelId) {
        Provider provider = settings.prepare(input, settings.read());
        Model model = provider.models().stream().filter(m -> m.id().equals(modelId)).findFirst()
                .orElseThrow(() -> GameRequestException.invalid("请选择已添加的模型"));
        try {
            JsonNode data = create(provider, model, 90).completeJsonOnce("connection_check",
                    "只返回 JSON 对象 {\"ready\":true}，不要附加解释。", "检查 JSON 输出格式。");
            if (!data.path("ready").isBoolean() || !data.path("ready").booleanValue()) {
                throw GameRequestException.invalid("服务可达，但样例缺少布尔字段 ready=true");
            }
        } catch (NarrativeProviderException failure) {
            Integer status = failure.upstreamStatus();
            if (status != null && status >= 300) throw GameRequestException.invalid(httpMessage(status));
            throw GameRequestException.invalid(switch (failure.reasonCode()) {
                case "output_truncated" -> "输出截断，请检查输出上限";
                case "model_refusal" -> "模型拒绝了检测请求";
                case "timeout" -> "模型连接或响应超时";
                case "invalid_destination" -> "仅支持公网 HTTPS 或显式本机回环地址";
                case "connection_failed" -> "无法连接模型服务，请检查地址";
                case "empty_output" -> "服务可达，但模型返回空内容";
                case "output_parse_failed" -> "服务可达，但回复未通过 JSON 解析";
                default -> "回复不完整或协议不匹配，请检查协议与模型 ID";
            });
        }
    }

    /** 仅向页面暴露归一化的状态提示。
     * @param status 上游 HTTP 状态码
     */
    private static String httpMessage(int status) {
        return "HTTP " + status + " · " + switch (status) {
            case 401, 403 -> "请检查密钥和访问权限";
            case 404 -> "请核对服务路径或模型 ID";
            case 429 -> "限流或配额不足";
            case 400, 422 -> "上游拒绝请求，请检查模型、预算字段和 JSON 模式";
            default -> "服务未正常响应";
        };
    }
}
