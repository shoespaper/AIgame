package com.gameneko.aigame.logging;

import com.gameneko.aigame.application.port.GamePersistenceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.UUID;
import java.util.regex.Pattern;

/** 按固定事件结构记录诊断信息，集中限制可写入日志的字段。 */
public final class DiagnosticLog {
    /** 获取当前业务请求的诊断标识，无 HTTP 上下文时为空。 */
    public static String currentRequestId() {
        return MDC.get("requestId");
    }

    private static final Logger HTTP = LoggerFactory.getLogger("com.gameneko.aigame.api.diagnostics");
    private static final Logger MODEL = LoggerFactory.getLogger("com.gameneko.aigame.narrative.diagnostics");
    private static final Logger CONTENT = LoggerFactory.getLogger("com.gameneko.aigame.logging.content");
    static final Logger STORAGE = LoggerFactory.getLogger("com.gameneko.aigame.persistence.diagnostics");
    private static final String MODEL_CALL_INDEX = DiagnosticLog.class.getName() + ".modelCallIndex";
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9._:/-]{0,99}");

    /** 工具类无需实例。 */
    private DiagnosticLog() {
    }

    /** 记录一次 HTTP 请求的最终状态与耗时。
     * @param method Servlet 请求方法
     * @param route MVC 路由模板
     * @param gameId 可空的路由游戏标识
     * @param turnId 可空的路由回合标识
     * @param status HTTP 响应状态码
     * @param durationMs 服务端耗时，单位毫秒
     * @param healthProbe 是否为成功的健康检查
     */
    public static void requestCompleted(String method, String route, String gameId, String turnId, int status, long durationMs, boolean healthProbe) {
        LoggingEventBuilder event = healthProbe ? HTTP.atDebug() : HTTP.atInfo();
        event.addKeyValue("method", identifier(method)).addKeyValue("route", route)
                .addKeyValue("gameId", identifier(gameId)).addKeyValue("turnId", identifier(turnId)).addKeyValue("status", status)
                .addKeyValue("durationMs", durationMs).log("http.request.completed");
    }

    /** 记录每条流连接的附着或终止，不重复记录结算。
     * @param gameId 游戏标识
     * @param turnId 回合标识
     * @param connection 首次连接、附着、恢复或终态
     * @param code 终止错误码，可空
     * @param sent 是否成功发送终态，附着时为空
     */
    public static void stream(String gameId, UUID turnId, String connection, String code, Boolean sent) {
        STORAGE.atInfo().addKeyValue("gameId", identifier(gameId)).addKeyValue("turnId", turnId)
                .addKeyValue("connection", connection).addKeyValue("code", identifier(code)).addKeyValue("sent", sent)
                .log(sent == null ? "turn.stream.attached" : "turn.stream.finished");
    }

    /** 记录统一错误出口的响应与可用诊断信息。
     * @param route MVC 路由模板
     * @param status HTTP 响应状态码
     * @param code 稳定错误码
     * @param action 可空的动作上下文
     * @param model 可空的上游失败原因
     * @param unexpected 可空的持久化错误或意外异常，仅提取安全堆栈
     */
    public static void requestFailed(String route, int status, String code, Action action,
                                     ModelFailure model, Throwable unexpected) {
        GamePersistenceException storage = unexpected instanceof GamePersistenceException failure ? failure : null;
        Logger destination = storage == null ? HTTP : STORAGE;
        LoggingEventBuilder event = status >= 500 ? destination.atError() : destination.atInfo();
        event.addKeyValue("route", route).addKeyValue("status", status).addKeyValue("code", identifier(code));
        if (action != null) {
            event.addKeyValue("gameId", identifier(action.gameId())).addKeyValue("engineId", identifier(action.engineId()))
                    .addKeyValue("actionType", identifier(action.actionType()))
                    .addKeyValue("expectedRevision", action.expectedRevision()).addKeyValue("actualRevision", action.actualRevision());
        }
        if (storage != null) {
            Throwable cause = storage.getCause() == null ? storage : storage.getCause();
            event.addKeyValue("resourceType", identifier(storage.resourceType())).addKeyValue("resourceId", identifier(storage.resourceId()))
                    .addKeyValue("operation", identifier(storage.operation())).addKeyValue("stage", identifier(storage.stage()))
                    .addKeyValue("exceptionType", cause.getClass().getName()).addKeyValue("stack", safeStack(cause));
        }
        if (model != null) {
            event.addKeyValue("reason", identifier(model.reason())).addKeyValue("upstreamStatus", model.status());
        }
        if (storage == null && unexpected != null) {
            event.addKeyValue("exceptionType", unexpected.getClass().getName()).addKeyValue("stack", safeStack(unexpected));
        }
        event.log(storage != null ? "persistence.operation.failed" : status >= 500 ? "http.request.failed" : "http.request.rejected");
    }

    /** 记录存档实际写入成功后的标识与版本。
     * @param gameId 游戏标识
     * @param worldId 世界书标识
     * @param engineId 可空的引擎标识
     * @param purpose 写入用途
     * @param revision 已写入的修订号
     */
    public static void saveCommitted(String gameId, String worldId, String engineId, long revision, String purpose) {
        LoggingEventBuilder event = STORAGE.atInfo();
        if (MDC.get("gameId") == null) event.addKeyValue("gameId", identifier(gameId));
        event.addKeyValue("worldId", identifier(worldId))
                .addKeyValue("engineId", identifier(engineId)).addKeyValue("revision", revision)
                .addKeyValue("purpose", purpose).log("game.save.completed");
    }

    /** 记录已经完成的回合描写归档。
     * @param gameId 游戏存档标识
     * @param turnId 已完成描写的回合标识
     * @param revision 回合绑定的权威存档修订号
     */
    public static void narrationArchived(String gameId, UUID turnId, long revision) {
        LoggingEventBuilder event = STORAGE.atInfo();
        if (MDC.get("gameId") == null) event.addKeyValue("gameId", identifier(gameId));
        if (MDC.get("turnId") == null) event.addKeyValue("turnId", turnId);
        event.addKeyValue("revision", revision).log("game.narration.archived");
    }

    /** 记录游戏动作接口成功持久化后的结果。
     * @param action 动作类型、游戏标识和已写入版本
     */
    public static void actionCommitted(Action action) {
        STORAGE.atInfo().addKeyValue("gameId", identifier(action.gameId())).addKeyValue("engineId", identifier(action.engineId()))
                .addKeyValue("actionType", identifier(action.actionType())).addKeyValue("expectedRevision", action.expectedRevision())
                .addKeyValue("actualRevision", action.actualRevision()).log("game.action.committed");
    }

    /** 记录一次模型对话、结果和可用的重试计划。
     * @param attempt 单次模型尝试的消息内容和指标
     * @param outcome 固定的结果标识
     * @param reason 可空的失败原因码
     * @param retryDelayMs 下一次尝试前的等待毫秒数，未重试时为空
     */
    public static void modelAttempt(ModelAttempt attempt, String outcome, String reason, Long retryDelayMs) {
        LoggingEventBuilder event = switch (outcome) {
            case "failed" -> MODEL.atError();
            case "retry" -> MODEL.atWarn();
            default -> MODEL.atInfo();
        };
        String attemptId = UUID.randomUUID().toString();
        modelCallFields(event, attempt.call());
        event.addKeyValue("attemptId", attemptId);
        LoggingEventBuilder content = CONTENT.atInfo();
        modelCallFields(content, attempt.call());
        content.addKeyValue("attemptId", attemptId).addKeyValue("attempt", attempt.number())
                .addKeyValue("systemMessage", attempt.systemMessage()).addKeyValue("userMessage", attempt.userMessage())
                .addKeyValue("modelResponse", attempt.modelResponse()).addKeyValue("modelRefusal", attempt.modelRefusal())
                .log("model.content");
        if (attempt.upstreamError() != null) {
            UpstreamModelError error = attempt.upstreamError();
            event.addKeyValue("upstreamDiagnosis", identifier(error.diagnosis()))
                    .addKeyValue("diagnosisSource", identifier(error.source()))
                    .addKeyValue("upstreamErrorCode", identifier(error.code()))
                    .addKeyValue("upstreamErrorParam", identifier(error.parameter()))
                    .addKeyValue("upstreamRequestId", identifier(error.requestId()));
        }
        if (attempt.outputError() != null) {
            ModelOutputError error = attempt.outputError();
            event.addKeyValue("field", error.field()).addKeyValue("expectedType", identifier(error.expectedType()))
                    .addKeyValue("line", error.line()).addKeyValue("column", error.column());
        }
        event.addKeyValue("stopReason", identifier(attempt.stopReason())).addKeyValue("model", identifier(attempt.model())).addKeyValue("attempt", attempt.number())
                .addKeyValue("upstreamStatus", attempt.status()).addKeyValue("maxTokens", attempt.maxTokens())
                .addKeyValue("durationMs", attempt.durationMs()).addKeyValue("promptTokens", attempt.promptTokens())
                .addKeyValue("completionTokens", attempt.completionTokens()).addKeyValue("proposedActionType", identifier(attempt.proposedActionType()))
                .addKeyValue("outcome", identifier(outcome)).addKeyValue("reason", identifier(reason))
                .addKeyValue("delayMs", retryDelayMs).log(retryDelayMs == null ? "narrative.completed" : "narrative.retry");
    }

    /** 记录可独立恢复的场景展示写入失败。
     * @param gameId 终轮描写所属游戏
     * @param failure 底层持久化错误
     */
    public static void sceneDisplayWriteFailed(String gameId, Throwable failure) {
        LoggingEventBuilder event = STORAGE.atWarn();
        if (MDC.get("gameId") == null) event.addKeyValue("gameId", identifier(gameId));
        event.addKeyValue("stack", safeStack(failure))
                .log("scene.display.write_failed");
    }

    /** 记录一次生图调用的文本及图片摘要。
     * @param call 逻辑模型调用
     * @param model 生图模型标识
     * @param prompt 实际发送的绘图描述
     * @param response 可空的上游文本回复
     * @param status 可空的上游 HTTP 状态码
     * @param durationMs 调用耗时，单位毫秒
     * @param reason 可空的稳定失败原因
     * @param bytes 可空的图片字节数
     * @param mediaType 可空的图片媒体类型
     * @param width 可空的图片像素宽度
     * @param height 可空的图片像素高度
     */
    public static void imageModelAttempt(ModelCall call, String model, String prompt, String response, Integer status,
                                         long durationMs, String reason, Integer bytes, String mediaType, Integer width, Integer height) {
        LoggingEventBuilder event = reason == null ? MODEL.atInfo() : MODEL.atWarn();
        modelCallFields(event, call);
        String attemptId = UUID.randomUUID().toString();
        LoggingEventBuilder content = CONTENT.atInfo();
        modelCallFields(content, call);
        content.addKeyValue("attemptId", attemptId).addKeyValue("attempt", 1)
                .addKeyValue("userMessage", prompt).addKeyValue("modelResponse", response).log("model.content");
        event.addKeyValue("attemptId", attemptId).addKeyValue("model", identifier(model)).addKeyValue("attempt", 1).addKeyValue("upstreamStatus", status)
                .addKeyValue("durationMs", durationMs).addKeyValue("reason", identifier(reason))
                .addKeyValue("bytes", bytes).addKeyValue("mediaType", mediaType)
                .addKeyValue("width", width).addKeyValue("height", height).log("image.generation.completed");
    }

    /** 分配当前 HTTP 请求内的逻辑模型调用序号。
     * @param operation 固定的业务阶段标识
     * @param format 实际请求的响应格式
     */
    public static ModelCall modelCall(String operation, String format) {
        return modelCall(operation, format, null, null, null);
    }

    /** 分配带协议元数据的请求序号。
     * @param operation 业务阶段
     * @param format 真实输出模式
     * @param providerId 服务商标识，可为空
     * @param protocol 传输协议，可为空
     * @param tokenField 预算字段名，可为空
     */
    public static ModelCall modelCall(String operation, String format, String providerId, String protocol, String tokenField) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        Integer index = currentModelCallIndex();
        if (request != null) {
            index = index == null ? 1 : index + 1;
            request.setAttribute(MODEL_CALL_INDEX, index, RequestAttributes.SCOPE_REQUEST);
        } else if (index != null) {
            index++;
            ASYNC_MODEL_CALL_INDEX.set(index);
        }
        return new ModelCall(operation, index, format, providerId, protocol, tokenField);
    }

    /** 获取当前请求内最近的逻辑模型调用序号，后台调用时为空。 */
    private static Integer currentModelCallIndex() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        return request == null ? ASYNC_MODEL_CALL_INDEX.get()
                : (Integer) request.getAttribute(MODEL_CALL_INDEX, RequestAttributes.SCOPE_REQUEST);
    }

    private static final ThreadLocal<Integer> ASYNC_MODEL_CALL_INDEX = new ThreadLocal<>();

    /** 为不持有 Servlet 请求的流式工作线程建立调用序号作用域。
     * @param work 执行一次逻辑回合的任务
     */
    public static void withAsyncModelCalls(Runnable work) {
        ASYNC_MODEL_CALL_INDEX.set(0);
        try {
            work.run();
        } finally {
            ASYNC_MODEL_CALL_INDEX.remove();
        }
    }

    /** 写入可关联逻辑调用的通用字段。
     * @param event 待写入的模型日志事件
     * @param call 逻辑调用元数据
     */
    private static void modelCallFields(LoggingEventBuilder event, ModelCall call) {
        event.addKeyValue("operation", identifier(call.operation())).addKeyValue("callIndex", call.index())
                .addKeyValue("responseFormat", identifier(call.format()));
        if (call.protocol() != null) event.addKeyValue("protocol", call.protocol())
                .addKeyValue("providerId", call.providerId()).addKeyValue("tokenField", call.tokenField());
    }

    /** 记录上游调用阶段的调试耗时。
     * @param call 本次逻辑模型调用
     * @param attempt 从 1 开始的网络尝试次数
     * @param status 可用的上游 HTTP 状态码
     * @param durationMs 上游阶段耗时，单位毫秒
     */
    public static void modelUpstream(ModelCall call, int attempt, Integer status, long durationMs) {
        LoggingEventBuilder event = MODEL.atDebug();
        modelCallFields(event, call);
        event.addKeyValue("attempt", attempt).addKeyValue("upstreamStatus", status)
                .addKeyValue("durationMs", durationMs).log("narrative.upstream.completed");
    }

    /** 记录上游响应解析成功后的业务验收结果。
     * @param operation 固定的业务阶段标识
     * @param outcome 通过、退回或无效输出
     * @param reason 可空的固定原因码
     * @param field 可空的固定协议字段名
     * @param actual 可空的实际值，例如正文字符数或 Judge 问题数
     * @param limit 可空的字段上限
     */
    public static void modelValidation(String operation, String outcome, String reason, String field,
                                       Integer actual, Integer limit) {
        LoggingEventBuilder event = "invalid".equals(outcome) ? MODEL.atWarn() : MODEL.atInfo();
        event.addKeyValue("operation", identifier(operation)).addKeyValue("callIndex", currentModelCallIndex())
                .addKeyValue("outcome", identifier(outcome)).addKeyValue("reason", identifier(reason))
                .addKeyValue("field", identifier(field)).addKeyValue("actual", actual).addKeyValue("limit", limit)
                .log("narrative.validation.completed");
    }

    /** 记录模型输出截断后的预算变化。
     * @param call 本次逻辑模型调用
     * @param attempt 发生截断的网络尝试次数，从 1 开始
     * @param current 本次输出 token 上限
     * @param next 下次输出 token 上限
     */
    public static void modelBudgetChanged(ModelCall call, int attempt, int current, int next) {
        LoggingEventBuilder event = MODEL.atDebug();
        modelCallFields(event, call);
        event.addKeyValue("attempt", attempt).addKeyValue("maxTokens", current)
                .addKeyValue("nextMaxTokens", next).log("narrative.budget.changed");
    }

    /** 记录每次模板提案的失败阶段和校验代码位置。
     * @param templateId 当前模板标识
     * @param attempt 从 1 开始的已失败尝试次数
     * @param stage 提案解析或内容校验阶段的固定标识
     * @param failure 通过调用栈定位校验检查的异常
     */
    public static void templateProposalRejected(String templateId, int attempt, String stage, IllegalArgumentException failure) {
        MODEL.atWarn().addKeyValue("templateId", identifier(templateId)).addKeyValue("attempt", attempt)
                .addKeyValue("reason", "invalid_template_proposal").addKeyValue("stage", identifier(stage))
                .addKeyValue("stack", safeStack(failure)).log("template.proposal.rejected");
    }

    /** 检查标识格式，避免自由文本作为日志字段内容。
     * @param value 可空的标识字符串
     */
    static String identifier(String value) {
        if (value == null) return null;
        return IDENTIFIER.matcher(value).matches() ? value : "invalid_identifier";
    }

    /** 提取有限的代码位置和异常类型，省略异常消息。
     * @param failure 原始异常
     */
    private static String safeStack(Throwable failure) {
        StringBuilder result = new StringBuilder();
        Throwable cause = failure;
        for (int depth = 0; cause != null && depth < 4; depth++, cause = cause.getCause()) {
            if (depth > 0) result.append("\nCaused by: ");
            result.append(cause.getClass().getName());
            for (Throwable suppressed : cause.getSuppressed()) {
                result.append("\nSuppressed: ").append(suppressed.getClass().getName());
            }
            StackTraceElement[] frames = cause.getStackTrace();
            for (int index = 0; index < Math.min(16, frames.length); index++) {
                result.append("\n  at ").append(frames[index]);
            }
        }
        return result.toString();
    }

    /** 动作日志字段。
     * @param gameId 游戏标识
     * @param engineId 可空的引擎标识
     * @param actionType 可空的动作类型
     * @param expectedRevision 客户端提交的修订号
     * @param actualRevision 权威修订号
     */
    public record Action(String gameId, String engineId, String actionType, long expectedRevision, long actualRevision) {}

    /** 模型失败日志字段。
     * @param reason 稳定原因码
     * @param status 可空的上游 HTTP 状态码
     */
    public record ModelFailure(String reason, Integer status) {}

    /** 单次模型尝试的对话内容和指标。
     * @param model 模型标识
     * @param number 从 1 开始的尝试次数
     * @param status 可空的上游 HTTP 状态码
     * @param maxTokens 输出 token 上限
     * @param durationMs 本次尝试耗时，单位毫秒
     * @param promptTokens 可用的输入 token 数
     * @param completionTokens 可用的输出 token 数
     * @param stopReason 上游报告的停止原因，未返回时为空
     * @param proposedActionType 可空的提议动作类型
     * @param systemMessage 发往模型的系统消息，未构造时为空
     * @param userMessage 发往模型的用户消息，未编码时为空
     * @param modelResponse 模型在解析前的回复正文，上游未返回正文时为空
     * @param modelRefusal 模型返回的拒绝说明，未返回时为空
     * @param call 逻辑调用与响应格式
     * @param upstreamError 可空的安全上游错误诊断
     * @param outputError 可空的结构化回复解析详情
     */
    public record ModelAttempt(String model, int number, Integer status, int maxTokens, long durationMs,
                               Integer promptTokens, Integer completionTokens, String proposedActionType, String stopReason,
                               String systemMessage, String userMessage, String modelResponse, String modelRefusal,
                               ModelCall call, UpstreamModelError upstreamError, ModelOutputError outputError) {}

    /** 同一逻辑模型调用共用的字段。
     * @param operation 固定业务阶段标识
     * @param index 当前 HTTP 请求内的调用序号，后台调用时为空
     * @param format 实际请求的响应格式
     * @param providerId 服务商标识
     * @param protocol 调用协议
     * @param tokenField 预算参数名
     */
    public record ModelCall(String operation, Integer index, String format, String providerId, String protocol, String tokenField) {}

    /** 经白名单或规则映射得到的上游错误信息。
     * @param diagnosis 本地稳定诊断码
     * @param source 诊断依据，取 upstream_error、request_inspection、http_status 或 unknown
     * @param code 可空的白名单上游错误码
     * @param parameter 可空的白名单上游参数名
     * @param requestId 可空的安全上游请求 ID
     */
    public record UpstreamModelError(String diagnosis, String source, String code, String parameter, String requestId) {}

    /** 安全的模型输出解析位置。
     * @param field 可空的协议字段路径，动态字段名用星号表示
     * @param expectedType 可空的目标 Java 类型
     * @param line 可空的行号
     * @param column 可空的列号
     */
    public record ModelOutputError(String field, String expectedType, Integer line, Integer column) {}
}
