package com.gameneko.aigame.logging;

import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.application.NarrativeApplicationService.NarratedTurn;
import com.gameneko.aigame.application.port.GamePersistenceException;
import com.gameneko.aigame.narrative.NarrativeProviderException;
import com.gameneko.aigame.narrative.NarrativeSnapshot.ConfirmedEvent;
import com.gameneko.aigame.narrative.TurnResult;
import org.slf4j.MDC;
import org.slf4j.spi.LoggingEventBuilder;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static com.gameneko.aigame.logging.DiagnosticLog.STORAGE;
import static com.gameneko.aigame.logging.DiagnosticLog.identifier;

/** 在执行回合的当前线程汇总诊断信息，不参与业务判断或存档恢复。 */
public final class TurnTrace {
    private static final ThreadLocal<TurnTrace> CURRENT = new ThreadLocal<>();
    private final long start = System.nanoTime();
    private long phaseStart = start;
    private long proposal;
    private long settlement;
    private long description;
    private String phase = "prepare";
    private String action;
    private String ruleResult;
    private List<String> worldFields = List.of();
    private Long revision;
    private boolean recovered;
    private String reason;

    /** 创建独立的回合统计。 */
    private TurnTrace() {}

    /** 执行一次回合并确保异常、提前返回和嵌套调用均恢复原有上下文。
     * @param gameId 游戏标识
     * @param turnId 回合标识
     * @param expected 预期修订号，开局为空
     * @param source 入口类型
     * @param choiceId 直执行选项标识，可空
     * @param length 玩家输入长度，可空
     * @param work 原有回合处理，提案耗尽时返回空结果
     */
    public static Optional<NarratedTurn> observe(String gameId, UUID turnId, Long expected, String source,
                                                  String choiceId, Integer length, Supplier<Optional<NarratedTurn>> work) {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        TurnTrace parent = CURRENT.get();
        TurnTrace trace = new TurnTrace();
        CURRENT.set(trace);
        try {
            MDC.put("gameId", identifier(gameId));
            if (turnId != null) MDC.put("turnId", turnId.toString());
            STORAGE.atInfo().addKeyValue("inputType", source).addKeyValue("choiceId", identifier(choiceId))
                    .addKeyValue("inputLength", length).addKeyValue("expectedRevision", expected).log("turn.started");
            Optional<NarratedTurn> result = work.get();
            trace.finish(result.orElse(null), expected, null);
            return result;
        } catch (RuntimeException failure) {
            trace.finish(null, expected, failure);
            throw failure;
        } finally {
            if (parent == null) CURRENT.remove();
            else CURRENT.set(parent);
            if (previous == null) MDC.clear();
            else MDC.setContextMap(previous);
        }
    }

    /** 切换阶段并累计上阶段耗时。@param next 新的业务阶段 */
    private void transition(String next) {
        long now = System.nanoTime();
        long elapsed = now - phaseStart;
        switch (phase) {
            case "proposal" -> proposal += elapsed;
            case "settlement" -> settlement += elapsed;
            case "description" -> description += elapsed;
        }
        phaseStart = now;
        phase = next;
        MDC.put("phase", next);
    }

    /** 记录阶段内的业务尝试，网络重试仍由模型入口编号。
     * @param phase 业务阶段
     * @param number 当前阶段内从一开始的序号
     */
    public static void attempt(String phase, int number) {
        TurnTrace trace = CURRENT.get();
        if (trace == null) return;
        trace.transition(phase);
        MDC.put("businessAttempt", Integer.toString(number));
    }

    /** 记录进入校验的动作类型。@param type 引擎动作标识，纯世界变化可空 */
    public static void settling(String type) {
        TurnTrace trace = CURRENT.get();
        if (trace == null) return;
        trace.transition("settlement");
        trace.action = identifier(type);
    }

    /** 汇总引擎确认与实际世界变化。@param result 结算层生成的结果 */
    public static void resolved(TurnResult result) {
        TurnTrace trace = CURRENT.get();
        if (trace == null) return;
        trace.ruleResult = result.ruleResult();
        trace.worldFields = result.worldChanges().stream().map(TurnResult.WorldChange::field).toList();
    }

    /** 仅在存储成功返回后记下已提交版本。@param revision 已持久化的修订号 */
    public static void committed(long revision) {
        TurnTrace trace = CURRENT.get();
        if (trace == null) return;
        trace.revision = revision;
        trace.transition("committed");
    }

    /** 标记从已保存回执恢复，避免再次计作新提交。 */
    public static void recovered() {
        TurnTrace trace = CURRENT.get();
        if (trace != null) trace.recovered = true;
    }

    /** 记录引擎或世界变更拒绝。@param reason 稳定原因码 @param next 后续处理 */
    public static void rejected(String reason, String next) {
        TurnTrace trace = CURRENT.get();
        if (trace == null) return;
        STORAGE.atInfo().addKeyValue("reason", identifier(reason)).addKeyValue("actionType", trace.action)
                .addKeyValue("nextStep", next).log("turn.proposal.rejected");
        trace.action = null;
    }

    /** 记住导致最终回执降级的原因。@param reason 模型调用或配置错误码 */
    public static void fallback(String reason) {
        TurnTrace trace = CURRENT.get();
        if (trace != null) trace.reason = identifier(reason);
    }

    /** 只提取确认事件中的标识与数值。@param event 有界的服务端确认事件 */
    private static Map<String, Object> summary(ConfirmedEvent event) {
        return Map.of("domain", safe(event.domain()), "type", safe(event.type()), "subject", safe(event.subject()),
                "target", safe(event.target()), "amount", event.amount());
    }

    /** 将缺省标识转为空串。@param value 可空的业务标识 */
    private static String safe(String value) {
        return value == null || value.isEmpty() ? "" : identifier(value);
    }

    /** 记录实际处理结果，区分写入前失败、写入结果未知、已提交及已有回执。
     * @param turn 返回的回合数据，失败时为空
     * @param expected 客户端预期修订号，开局为空
     * @param failure 未处理异常，正常返回时为空
     */
    private void finish(NarratedTurn turn, Long expected, RuntimeException failure) {
        boolean uncertain = failure instanceof GamePersistenceException storage && "write".equals(storage.operation());
        if (failure instanceof GameRequestException request) {
            reason = request.code().name();
            if (request.actionContext() != null) {
                if (revision == null) {
                    action = identifier(request.actionContext().actionType());
                    if ("settlement".equals(phase)) rejected(reason, "stop");
                }
            }
        } else if (failure instanceof NarrativeProviderException model) reason = identifier(model.reasonCode());
        else if (failure != null) reason = failure instanceof GamePersistenceException ? "PERSISTENCE_FAILED" : "INTERNAL_ERROR";
        else if (turn == null) reason = "ATTEMPTS_EXHAUSTED";
        else if (!turn.receiptOnly()) reason = null;
        else if (reason == null && !recovered) reason = "ATTEMPTS_EXHAUSTED";
        transition("finished");
        MDC.remove("businessAttempt");
        String status = revision != null || recovered ? "committed" : uncertain ? "unknown" : "not_committed";
        String narration = turn == null ? "failed" : turn.needsInput() ? "needs_input"
                : turn.receiptOnly() ? "receipt_only" : "narrated";
        List<ConfirmedEvent> events = turn == null ? List.of() : turn.confirmedEvents();
        LoggingEventBuilder event = failure == null && turn != null && !turn.receiptOnly() ? STORAGE.atInfo() : STORAGE.atWarn();
        event.addKeyValue("commitStatus", status).addKeyValue("narrationStatus", narration)
                .addKeyValue("reason", reason).addKeyValue("expectedRevision", expected)
                .addKeyValue("actualRevision", turn == null ? revision : Long.valueOf(turn.instance().revision()))
                .addKeyValue("engineId", turn == null ? null : identifier(turn.instance().rulesetId()))
                .addKeyValue("actionType", action).addKeyValue("ruleResult", ruleResult).addKeyValue("worldFields", worldFields)
                .addKeyValue("eventCount", events.size()).addKeyValue("events", events.stream().map(TurnTrace::summary).toList())
                .addKeyValue("durationMs", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start))
                .addKeyValue("proposalMs", TimeUnit.NANOSECONDS.toMillis(proposal))
                .addKeyValue("settlementMs", TimeUnit.NANOSECONDS.toMillis(settlement))
                .addKeyValue("descriptionMs", TimeUnit.NANOSECONDS.toMillis(description))
                .log(recovered ? "turn.recovered" : "turn.finished");
    }
}
