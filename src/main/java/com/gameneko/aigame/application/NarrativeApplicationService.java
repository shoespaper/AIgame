package com.gameneko.aigame.application;

import com.gameneko.aigame.logging.TurnTrace;
import com.gameneko.aigame.application.GameplayHistory.Exchange;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.application.port.GameRepository.History;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.application.port.GameRepository.TurnEntry;
import com.gameneko.aigame.application.port.GameRepository.TurnInput;
import com.gameneko.aigame.application.port.GamePersistenceException;
import com.gameneko.aigame.application.GameActionService.TurnDraft;
import com.gameneko.aigame.content.ContentCatalog;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.engine.EngineActionChoice;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.GameEngineRuntime;
import com.gameneko.aigame.engine.SupportedAction;
import com.gameneko.aigame.engine.WorldState.WorldActionRejected;
import com.gameneko.aigame.narrative.NarrativeRequest;
import com.gameneko.aigame.narrative.NarrativeProviderException;
import com.gameneko.aigame.narrative.NarrativeResponse;
import com.gameneko.aigame.narrative.TurnResult;
import com.gameneko.aigame.narrative.TurnResult.Rejection;
import com.gameneko.aigame.narrative.NarrativeSnapshot;
import com.gameneko.aigame.narrative.NarrativeSnapshotFactory;
import com.gameneko.aigame.narrative.NarrationService;
import com.gameneko.aigame.narrative.prompt.CorrectionHints;
import com.gameneko.aigame.logging.DiagnosticLog;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import com.gameneko.aigame.persistence.ConfirmedTemplateRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/** 编排叙事与引擎结算，保持权威状态由服务端持有：世界声明与经引擎校验的动作共同结算一次。 */
@Service
public final class NarrativeApplicationService {
    /** 游玩回合提案与结算后描写共用的模型调用上限，包含首次。 */
    public static final int MAX_MODEL_ATTEMPTS = 10;
    /** 每个存档在同一修订下暂存的完整澄清问答数。 */
    private static final int MAX_CLARIFICATIONS = 4;
    /** 客户端补充对话的消息上限，独立于服务端存档窗口。 */
    public static final int MAX_HISTORY_MESSAGES = 40;
    private final PlayerSpace.Index<String, Clarification> clarifications = new PlayerSpace.Index<>();
    private final Map<String, Integer> activeTurns = new LinkedHashMap<>();
    private final GameRepository repository;

    /** 在存档锁内检查是否仍有提案或描写在途。
     * @param gameId 本局标识
     */
    boolean turnActive(String gameId) {
        synchronized (repository) { return activeTurns.containsKey(PlayerSpace.key(gameId)); }
    }

    /** 标记结算与描写的完整生命周期，外部调用不占用存档锁。
     * @param gameId 本局标识
     * @param work 待执行的回合
     * @param <T> 回合结果类型
     */
    private <T> T duringTurn(String gameId, Supplier<T> work) {
        synchronized (repository) { activeTurns.merge(PlayerSpace.key(gameId), 1, Integer::sum); }
        try { return work.get(); }
        finally {
            synchronized (repository) { activeTurns.compute(PlayerSpace.key(gameId), (id, count) -> count == 1 ? null : count - 1); }
        }
    }
    private final ContentCatalog contentCatalog;
    private final NarrationService narrationService;
    private final GameActionService gameActionService;

    private ConfirmedTemplateRegistry templates;
    private SceneBackgroundService sceneBackgrounds;
    private int historyTextChars = GameplayHistory.DEFAULT_TEXT_CHARS;

    /** 配置正文、建议与结算摘录共享的近期历史预算。
     * @param chars 近期字符上限，必须为正数
     */
    @Value("${aigame.narrative.history-text-chars:" + GameplayHistory.DEFAULT_TEXT_CHARS + "}")
    void configureHistoryBudget(int chars) {
        if (chars <= 0) throw new IllegalArgumentException("近期历史字符预算必须为正数");
        historyTextChars = chars;
    }

    /** 注入已注册素材目录。
     * @param registry 开局确认后的模板目录
     */
    @Autowired(required = false)
    void configureTemplates(ConfirmedTemplateRegistry registry) { templates = registry; }

    /** 配置终轮场景展示信息的持久化服务。
     * @param sceneBackgrounds 独立于回合结算的背景服务
     */
    @Autowired
    void configureScenes(SceneBackgroundService sceneBackgrounds) { this.sceneBackgrounds = sceneBackgrounds; }

    /** 装配叙事、内容读取及统一回合结算依赖。
     * @param repository 游戏存档端口
     * @param contentCatalog 世界书和模板目录
     * @param narrationService 模型叙事服务
     * @param gameActionService 动作及世界声明的统一结算服务
     */
    public NarrativeApplicationService(GameRepository repository, ContentCatalog contentCatalog,
                                       NarrationService narrationService,
                                       GameActionService gameActionService) {
        this.repository = repository;
        this.contentCatalog = contentCatalog;
        this.narrationService = narrationService;
        this.gameActionService = gameActionService;
    }

    /** 使用同一回合预算完成提案、一次归档与正式描写，空动作也遵守相同边界。 */
    /** @param gameId 游戏标识 */
    /** @param expectedRevision 客户端观察到的修订号 */
    /** @param playerInput 玩家自由输入 */
    /** @param locale 叙事语言标识 */
    /** @return 叙事与可能发生的引擎结算结果 */
    public NarratedTurn narrate(String gameId, long expectedRevision, String playerInput, String locale) {
        return narrate(gameId, expectedRevision, playerInput, locale, List.of());
    }

    /** 使用最新状态、世界书与近期对话生成回合；对话仅作为模型叙事上下文。 */
    /** @param gameId 游戏标识 @param expectedRevision 客户端观察到的修订号 @param playerInput 玩家本轮输入 */
    /** @param locale 叙事语言标识 @param history 仅供模型参考的近期对话 */
    /** @return 叙事与可能发生的引擎结算结果 */
    public NarratedTurn narrate(String gameId, long expectedRevision, String playerInput, String locale,
                                List<NarrativeRequest.ConversationMessage> history) {
        return narrate(gameId, expectedRevision, playerInput, locale, history, null);
    }

    /** 处理非流式游玩请求并记录可回溯的自由文本回合。
     * @param gameId 游戏标识
     * @param expectedRevision 客户端观察到的修订号
     * @param playerInput 玩家输入原文
     * @param locale 叙事语言标识
     * @param history 直接建档调用方提供的背景对话
     */
    public NarratedTurn narrateAndRecord(String gameId, long expectedRevision, String playerInput, String locale,
                                         List<NarrativeRequest.ConversationMessage> history) {
        if (playerInput == null || playerInput.isBlank()) throw GameRequestException.invalid("请输入有效的自由叙事文本。");
        return narrate(gameId, expectedRevision, playerInput, locale, history, UUID.randomUUID());
    }

    /** 在当前存档上执行一次同步的叙事回合。
     * @param gameId 游戏标识
     * @param expectedRevision 客户端观察到的修订号
     * @param playerInput 玩家输入原文
     * @param locale 叙事语言标识
     * @param history 直接建档调用方提供的背景对话
     * @param turnId 可空，缺省时生成标识并按相同流程归档
     */
    private NarratedTurn narrate(String gameId, long expectedRevision, String playerInput, String locale,
                                 List<NarrativeRequest.ConversationMessage> history, UUID turnId) {
        UUID effectiveTurnId = turnId == null ? UUID.randomUUID() : turnId;
        return retryNarration(gameId, expectedRevision, effectiveTurnId, playerInput, locale, history,
                failure -> {}, receipt -> {}).orElseThrow(() -> GameRequestException.invalid("多次尝试后仍未得到可用提案，本轮未执行。"));
    }

    /** 在同一个预算内生成、校验并提交自由文本回合。
     * @param gameId 游戏存档标识
     * @param revision 客户端观察到的权威修订号
     * @param turnId 本轮可用于断线恢复的标识
     * @param input 玩家原文
     * @param locale 叙事语言标识
     * @param history 仅供模型参考的近期对话
     * @param onFailure 报告一次失败的尝试
     * @param onCommit 在后续描写前发布权威结算回执
     * @return 完成的回合，所有机会耗尽时为空
     */
    public Optional<NarratedTurn> retryNarration(String gameId, long revision, UUID turnId, String input,
                                                String locale, List<NarrativeRequest.ConversationMessage> history,
                                                Consumer<AttemptFailure> onFailure, Consumer<NarratedTurn> onCommit) {
        return duringTurn(gameId, () -> TurnTrace.observe(gameId, turnId, revision, "text", null,
                input == null ? null : input.length(), () -> {
            Optional<NarratedTurn> recovered = recoverTurn(gameId, turnId);
            if (recovered.isPresent()) return recovered;
            GameInstance<?> instance = load(gameId, revision);
            if (instance.rulesetState() != null && instance.rulesetState().choicesOnly()) {
                throw GameRequestException.invalid("当前只能选择界面行动，疑问请使用询问 GM。");
            }
            gameActionService.requireNoPendingConfirmation(instance);
            TurnContext context = currentHistory(instance, history);
            NarrativeRequest request = new NarrativeRequest(gameId, revision, input, locale,
                    snapshot(instance).withAgreements(context.agreements()), context.messages());
            List<SupportedAction> actions = supportedActions(instance);
            String correction = null;
            String businessCorrection = null;
            Rejection lastRejection = null;
            boolean clarificationOnly = false;
            for (int attempt = 1; attempt <= MAX_MODEL_ATTEMPTS; attempt++) {
                NarrativeResponse response = null;
                GameActionService.AppliedAction applied;
                try {
                    TurnTrace.attempt("proposal", attempt);
                    response = narrationService.proposeOnce(request, actions, correction);
                    if (response.needsInput()) return Optional.of(clarification(instance, input, response));
                    if (clarificationOnly) {
                        TurnTrace.settling(response.action() == null ? null : response.action().type());
                        TurnTrace.rejected("CLARIFICATION_REQUIRED", "clarify");
                        onFailure.accept(new AttemptFailure(attempt, "需要玩家决定下一步，拒绝替代动作"));
                        correction = businessCorrection;
                        continue;
                    }
                    TurnTrace.settling(response.action() == null ? null : response.action().type());
                    applied = gameActionService.applyNarrativeTurn(gameId, revision, response.action(), response.updates(),
                            new TurnDraft(new TurnInput(turnId, input, true)));
                } catch (NarrativeProviderException failure) {
                    RetryReason reason = retryReason(failure);
                    onFailure.accept(new AttemptFailure(attempt, reason.message()));
                    if (!reason.retryable()) throw failure;
                    correction = businessCorrection == null ? reason.correction() : businessCorrection + "\n" + reason.correction();
                    failure.pauseBeforeRetry(attempt, MAX_MODEL_ATTEMPTS);
                    continue;
                } catch (GameRequestException failure) {
                    if (!actionRejected(failure) || failure.code() == GameRequestException.Code.ENGINE_REQUIRED) throw failure;
                    onFailure.accept(new AttemptFailure(attempt, "动作未通过引擎校验"));
                    lastRejection = rejected(response, failure.code().name(), failure.getMessage());
                    String actionType = response == null || response.action() == null ? "" : response.action().type();
                    clarificationOnly = instance.rulesetState() != null
                            && instance.rulesetState().requiresClarificationAfterRejection(actionType);
                    TurnTrace.rejected(failure.code().name(), clarificationOnly ? "clarify" : "correct");
                    businessCorrection = (clarificationOnly
                            ? CorrectionHints.CLARIFY
                            : actionCorrection(response)) + "\n具体拒绝原因：" + failure.getMessage();
                    correction = businessCorrection;
                    continue;
                } catch (WorldActionRejected failure) {
                    onFailure.accept(new AttemptFailure(attempt, "世界变更未通过校验"));
                    TurnTrace.rejected("WORLD_ACTION_REJECTED", "correct");
                    lastRejection = new Rejection("world_updates", "", "WORLD_ACTION_REJECTED", failure.getMessage());
                    businessCorrection = CorrectionHints.WORLD_UPDATE + failure.getMessage();
                    correction = businessCorrection;
                    continue;
                }
                NarratedTurn result = finishRetriedTurn(applied, response, request, lastRejection, attempt, onFailure, onCommit);
                return Optional.of(recordDescription(turnId, result));
            }
            return Optional.empty();
        }));
    }

    /** 读取同一次存档提交中的结算回执，用最新权威实例恢复显示。
     * @param gameId 游戏存档标识
     * @param turnId 客户端生成的回合标识
     */
    public Optional<NarratedTurn> recoverTurn(String gameId, UUID turnId) {
        synchronized (repository) {
            Optional<TurnEntry> found = repository.history(gameId).turns().stream()
                    .filter(entry -> turnId.equals(entry.input().id())).findFirst();
            if (found.isEmpty()) return Optional.empty();
            TurnEntry entry = found.get();
            GameInstance<?> current = load(gameId, entry.revision());
            NarrativeSnapshot snapshot = NarrativeSnapshotFactory.fromConfirmed(current, entry.events(), entry.worldEvents(), null);
            Narration display = entry.display();
            TurnTrace.recovered();
            return Optional.of(new NarratedTurn(current, display.narration(), display.options(), snapshot.confirmedEvents(),
                    gameActionService.actionChoices(current), display.receiptOnly(), false, display.requestId()));
        }
    }

    /** 核验流式回执是否仍对应当前存档，避免重连时复用已废弃的结果。
     * @param gameId 游戏标识
     * @param revision 回执所绑定的存档修订号
     */
    public void checkTurnRevision(String gameId, long revision) { load(gameId, revision); }

    /** 用完成描写更新回合历史，期间若已回溯或推进则拒绝旧结果。
     * @param turnId 已归档的回合标识，内部非归档调用为空
     * @param turn 权威回合及其描写
     */
    private NarratedTurn recordDescription(UUID turnId, NarratedTurn turn) {
        if (turnId == null) return turn;
        synchronized (repository) {
            GameInstance<?> current = load(turn.instance().gameId(), turn.instance().revision());
            repository.finishTurn(current, turnId, turn.display());
        }
        return turn;
    }

    /** 同一次历史读取产生的回合上下文。@param messages 开场及近期对话 @param agreements 本局约定 */
    private record TurnContext(List<NarrativeRequest.ConversationMessage> messages, List<String> agreements) {}

    /** 从同一修订的服务端历史构造开场、近期回合和澄清上下文。
     * @param instance 叙事即将使用的权威实例
     * @param supplied 仅用于尚未记录开场且未回溯的直接建档入口
     */
    private TurnContext currentHistory(GameInstance<?> instance, List<NarrativeRequest.ConversationMessage> supplied) {
        History history;
        synchronized (repository) {
            load(instance.gameId(), instance.revision());
            history = repository.history(instance.gameId());
        }
        List<Exchange> pendingMessages = List.of();
        synchronized (clarifications) {
            Clarification pending = clarifications.current().get(instance.gameId());
            if (pending != null && pending.revision() == instance.revision()) pendingMessages = pending.messages();
            else clarifications.current().remove(instance.gameId());
        }
        return new TurnContext(GameplayHistory.messages(history, supplied, pendingMessages, historyTextChars),
                history.agreements().stream().map(GameRepository.Correction::after).toList());
    }

    /** 返回不推进权威状态的澄清，保留近期问答及当时的建议。
     * @param instance 当前权威实例
     * @param input 玩家原始输入
     * @param response 经过协议校验的澄清回复
     */
    private NarratedTurn clarification(GameInstance<?> instance, String input, NarrativeResponse response) {
        synchronized (clarifications) {
            Clarification existing = clarifications.current().get(instance.gameId());
            if (existing == null && clarifications.current().size() >= 128) clarifications.current().pollFirstEntry();
            List<Exchange> messages = new ArrayList<>();
            if (existing != null && existing.revision() == instance.revision()) messages.addAll(existing.messages());
            messages.add(new Exchange(input, response.narration(), response.options()));
            if (messages.size() > MAX_CLARIFICATIONS) messages.removeFirst();
            clarifications.current().put(instance.gameId(), new Clarification(instance.revision(), List.copyOf(messages)));
        }
        return new NarratedTurn(instance, response.narration(), response.options(), List.of(), gameActionService.actionChoices(instance), false, true, DiagnosticLog.currentRequestId());
    }

    /** 非权威澄清上下文。@param revision 关联修订号 @param messages 有界的原文与问题 */
    private record Clarification(long revision, List<Exchange> messages) {}

    /** 仅直接发布没有被拒绝或过滤的纯叙事，防止把未生效的变化写入历史。
     * @param response 协议已校验的 GM 回复
     * @param instance 结算后的实例，用于确定时钟规则
     * @param lastRejection 本轮最近一次业务拒绝，可为空
     */
    private static boolean canPublish(NarrativeResponse response, GameInstance<?> instance, Rejection lastRejection) {
        return response.narration() != null && lastRejection == null
                && WorldUpdatePolicy.accepted(response.updates(), instance.worldState().period() != null)
                        .equals(response.updates());
    }

    /** 保存完成后统一发布可信回执，剩余预算只生成正式描写。
     * @param applied 本轮已保存的权威实例及事件
     * @param request 原始玩家请求与此前正式对话
     * @param lastRejection 本轮最近一次拒绝，可为空
     * @param attempt 提案成功时已使用的调用次数
     * @param onFailure 单次描写失败的通知
     * @param response 已校验的首次回复，纯叙事直接采用其正文
     * @param onCommit 单次权威提交的通知
     */
    private NarratedTurn finishRetriedTurn(GameActionService.AppliedAction applied, NarrativeResponse response, NarrativeRequest request,
                                           Rejection lastRejection, int attempt, Consumer<AttemptFailure> onFailure,
                                           Consumer<NarratedTurn> onCommit) {
        GameInstance<?> instance = applied.instance();
        TurnResult result = applied.turnResult().withRejection(lastRejection);
        NarrativeSnapshot snapshot = confirmedSnapshot(applied).withTurnResult(result)
                .withAgreements(request.snapshot().agreements());
        NarratedTurn receipt = confirmedOnly(instance, snapshot.confirmedEvents(), result);
        onCommit.accept(receipt);
        if (canPublish(response, instance, lastRejection)) return turn(instance, response, snapshot.confirmedEvents());
        if (attempt >= MAX_MODEL_ATTEMPTS) return receipt;
        return retryDescription(snapshot, request.playerInput(), request.locale(), request.history(),
                attempt + 1, receipt, onFailure, false);
    }

    /** 将安全的引擎业务拒绝转成结果描写依据。
     * @param response 被拒绝的提案，可为空
     * @param reason 归一化业务错误码
     * @param explanation 可以提供给 GM 的业务原因
     */
    private static Rejection rejected(NarrativeResponse response, String reason, String explanation) {
        return new Rejection(response == null || response.action() == null ? "" : response.action().type(),
                response == null || response.action() == null ? "" : response.action().target(), reason, explanation);
    }

    /** 在已结算的同一份快照上尝试描写，预算耗尽时返回结算回执。
     * @param snapshot 本轮已结算的权威快照，重试期间保持不变
     * @param input 玩家输入或引擎行动的展示文字
     * @param locale 叙事语言标识
     * @param history 近期对话，仅作为叙事参考
     * @param firstAttempt 本阶段的首次尝试序号，从 1 起
     * @param receipt 描写无法完成时返回的结算回执
     * @param onFailure 报告单次失败及进度
     * @param opening 是否描写游戏的第一幕
     */
    private NarratedTurn retryDescription(NarrativeSnapshot snapshot, String input, String locale,
                                          List<NarrativeRequest.ConversationMessage> history, int firstAttempt,
                                          NarratedTurn receipt, Consumer<AttemptFailure> onFailure, boolean opening) {
        GameInstance<?> instance = receipt.instance();
        NarrativeRequest request = new NarrativeRequest(instance.gameId(), instance.revision(), input, locale, snapshot, history);
        String correction = null;
        for (int attempt = firstAttempt; attempt <= MAX_MODEL_ATTEMPTS; attempt++) {
            try {
                TurnTrace.attempt("description", attempt - firstAttempt + 1);
                NarrativeResponse description = opening
                        ? narrationService.describeConfirmedOpeningOnce(request, correction)
                        : narrationService.describeConfirmedTurnOnce(request, correction);
                return turn(instance, description, snapshot.confirmedEvents());
            } catch (NarrativeProviderException failure) {
                RetryReason reason = retryReason(failure);
                onFailure.accept(new AttemptFailure(attempt, reason.message() + "，行动已结算"));
                TurnTrace.fallback(failure.reasonCode());
                if (!reason.retryable()) return receipt;
                correction = reason.correction();
                failure.pauseBeforeRetry(attempt, MAX_MODEL_ATTEMPTS);
            } catch (GameRequestException failure) {
                if (failure.code() != GameRequestException.Code.MODEL_CONFIGURATION_REQUIRED) throw failure;
                TurnTrace.fallback(failure.code().name());
                onFailure.accept(new AttemptFailure(attempt, "请在设置中配置叙事模型，行动已结算"));
                return receipt;
            }
        }
        return receipt;
    }

    /** 将模型错误转换成界面文案和可安全发送给模型的纠正指令。
     * @param failure 模型入口报告的归一化异常
     */
    private static RetryReason retryReason(NarrativeProviderException failure) {
        return switch (failure.reasonCode()) {
            case "empty_output" -> new RetryReason("GM 回复为空", CorrectionHints.EMPTY, true);
            case "output_parse_failed", "invalid_model_output", "response_decoding_failed", "missing_choice" ->
                    new RetryReason("GM 回复格式有误",
                            CorrectionHints.INVALID.formatted(failure.formatFieldHint(), NarrativeResponse.MAX_OPTION_LENGTH), true);
            case "output_truncated", "incomplete_output" ->
                    new RetryReason("GM 回复不完整", CorrectionHints.TRUNCATED, true);
            default -> failure.retryable()
                    ? new RetryReason("暂时无法取得 GM 回复", CorrectionHints.TRANSIENT, true)
                    : new RetryReason("GM 暂时无法回复", null, false);
        };
    }

    /** 判断提案是否被引擎校验拒绝。
     * @param failure 应用层报告的错误
     */
    private static boolean actionRejected(GameRequestException failure) {
        return failure.code() == GameRequestException.Code.ENGINE_ACTION_REJECTED
                || failure.code() == GameRequestException.Code.ENGINE_REQUIRED;
    }

    /** 为未通过校验的引擎意图提供修正要求。
     * @param response 已取得的提案，可为空
     */
    private static String actionCorrection(NarrativeResponse response) {
        return response != null && response.action() == null
                ? CorrectionHints.MISSING_ACTION
                : CorrectionHints.REJECTED;
    }

    /** 一次调用失败的用户可见摘要。
     * @param attempt 从 1 开始的调用序号
     * @param message 面向玩家的简短失败原因
     */
    public record AttemptFailure(int attempt, String message) {}

    /** 一种失败和下一次调用可用的纠正指令。
     * @param message 面向玩家的简短说明
     * @param correction 可空的模型纠正指令
     * @param retryable 是否允许再尝试
     */
    private record RetryReason(String message, String correction, boolean retryable) {}

    /** 按当前权威状态解析按钮标识，直接结算后再交给 GM 描写。
     * @param gameId 游戏存档标识
     * @param expectedRevision 客户端读取到的修订号
     * @param choiceId 引擎提供的行动标识
     * @param locale 叙事语言标识
     * @param history 仅供模型参考的近期对话
     */
    public NarratedTurn choose(String gameId, long expectedRevision, String choiceId, String locale,
                               List<NarrativeRequest.ConversationMessage> history) {
        return retryChoice(gameId, expectedRevision, UUID.randomUUID(), choiceId, locale, history, failure -> {}, receipt -> {});
    }

    /** 校验并结算一次直接行动，完整的回合额度用于 GM 描写。
     * @param gameId 游戏存档标识
     * @param expectedRevision 客户端读取到的修订号
     * @param turnId 用于归档及断线恢复的回合标识
     * @param choiceId 引擎提供的行动标识
     * @param locale 叙事语言标识
     * @param history 近期对话，仅作为叙事参考
     * @param onFailure 报告一次描写失败的尝试
     * @param onCommit 在后续描写前发布权威结算回执
     */
    public NarratedTurn retryChoice(String gameId, long expectedRevision, UUID turnId, String choiceId, String locale,
                                   List<NarrativeRequest.ConversationMessage> history, Consumer<AttemptFailure> onFailure,
                                   Consumer<NarratedTurn> onCommit) {
        return duringTurn(gameId, () -> TurnTrace.observe(gameId, turnId, expectedRevision, "choice", choiceId, null, () -> {
            Optional<NarratedTurn> recovered = recoverTurn(gameId, turnId);
            if (recovered.isPresent()) return recovered;
            GameInstance<?> instance = load(gameId, expectedRevision);
            TurnContext context = currentHistory(instance, history);
            EngineActionChoice choice = gameActionService.actionChoices(instance).stream()
                    .filter(candidate -> candidate.id().equals(choiceId)).findFirst()
                    .orElseThrow(() -> GameRequestException.invalid("此行动已不可用，请选择当前可用的行动。"));
            TurnTrace.settling(choice.intent().type());
            if (choice.presentation() != null && choice.presentation().unavailableReason() != null) {
                throw GameRequestException.action(GameRequestException.Code.ENGINE_ACTION_REJECTED,
                        choice.presentation().unavailableReason(), instance, choice.intent().type(), expectedRevision);
            }
            GameActionService.AppliedAction applied = gameActionService.applyChoice(
                    gameId, expectedRevision, choice.intent(), new TurnDraft(new TurnInput(turnId, choice.label(), false)));
            GameInstance<?> committed = applied.instance();
            List<NarrativeSnapshot.ConfirmedEvent> events = NarrativeSnapshotFactory.fromConfirmed(committed, applied.events(),
                    applied.worldEvents(), null).confirmedEvents();
            NarratedTurn receipt = confirmedOnly(committed, events, applied.turnResult());
            onCommit.accept(receipt);
            NarratedTurn result = retryDescription(confirmedSnapshot(applied).withAgreements(context.agreements()),
                    choice.label(), locale, context.messages(), 1, receipt, onFailure, false);
            return Optional.of(recordDescription(turnId, result));
        })).orElseThrow();
    }

    /** 在尚未存档的初始实例上生成并结算开场，返回可一次性持久化的结果。
     * @param instance 按确认答案建立的初始游戏实例
     * @param locale 开场叙事语言标识
     */
    public NarratedTurn prepareOpening(GameInstance<?> instance, String locale) {
        return prepareOpening(instance, locale, List.of(), ignored -> {});
    }

    /** 使用开局已确认的事实生成开场，并结算模型提交的后续变化。
     * @param instance 已完成初始规则结算的游戏实例
     * @param locale 开场叙事语言标识
     * @param initialEvents 开局初始化产生的引擎确认事件
     * @param progress 接收开场提案及后续描写的进度
     */
    NarratedTurn prepareOpening(GameInstance<?> instance, String locale,
                                 List<ConfirmedEvent> initialEvents,
                                 Consumer<CreationProgress> progress) {
        NarrativeSnapshot opening = snapshot(instance, initialEvents);
        NarrativeRequest request = new NarrativeRequest(instance.gameId(), instance.revision(), "", locale, opening);
        List<SupportedAction> actions = supportedActions(instance);
        String correction = null;
        String businessCorrection = null;
        Rejection lastRejection = null;
        for (int attempt = 1; attempt <= MAX_MODEL_ATTEMPTS; attempt++) {
            progress.accept(new CreationProgress("opening", attempt, MAX_MODEL_ATTEMPTS, false,
                    attempt == 1 ? "正在生成开场" : "正在重试生成开场"));
            NarrativeResponse response = null;
            GameActionService.AppliedAction applied = null;
            try {
                TurnTrace.attempt("proposal", attempt);
                response = narrationService.proposeOpeningOnce(request, actions, correction);
                if (response.needsInput()) throw NarrativeProviderException.invalidOutput("开场资料已确认，不能返回未执行的澄清", null);
                TurnTrace.settling(response.action() == null ? null : response.action().type());
                applied = gameActionService.resolveNarrativeTurn(instance, response.action(), response.updates());
            } catch (NarrativeProviderException failure) {
                RetryReason reason = retryReason(failure);
                if (!reason.retryable()) throw failure;
                progress.accept(new CreationProgress("opening", attempt, MAX_MODEL_ATTEMPTS, true, reason.message()));
                correction = businessCorrection == null ? reason.correction() : businessCorrection + "\n" + reason.correction();
                failure.pauseBeforeRetry(attempt, MAX_MODEL_ATTEMPTS);
                continue;
            } catch (GameRequestException failure) {
                if (!actionRejected(failure) || failure.code() == GameRequestException.Code.ENGINE_REQUIRED) throw failure;
                progress.accept(new CreationProgress("opening", attempt, MAX_MODEL_ATTEMPTS, true, "开场动作未通过引擎校验"));
                lastRejection = rejected(response, failure.code().name(), failure.getMessage());
                TurnTrace.rejected(failure.code().name(), "correct");
                businessCorrection = actionCorrection(response) + "\n具体拒绝原因：" + failure.getMessage();
                correction = businessCorrection;
                continue;
            } catch (WorldActionRejected failure) {
                TurnTrace.rejected("WORLD_ACTION_REJECTED", "correct");
                progress.accept(new CreationProgress("opening", attempt, MAX_MODEL_ATTEMPTS, true, "开场世界变更未通过校验"));
                lastRejection = new Rejection("world_updates", "", "WORLD_ACTION_REJECTED", failure.getMessage());
                businessCorrection = CorrectionHints.WORLD_UPDATE + failure.getMessage();
                correction = businessCorrection;
                continue;
            }
            return finishOpening(applied, response, initialEvents, locale, lastRejection, attempt, progress);
        }
        throw new GameRequestException(GameRequestException.Code.OPENING_ATTEMPTS_EXHAUSTED,
                "多次尝试后仍未得到可用的开场，已保留开局资料。");
    }

    /** 在开场候选计算完成后统一描写，候选结果由初始化流程一次建档。
     * @param applied 已计算的开场候选及实际世界变化
     * @param initialEvents 角色初始化已确认事件
     * @param locale 叙事语言
     * @param lastRejection 本轮最近一次业务拒绝，可为空
     * @param attempt 已使用的模型调用次数
     * @param response 已校验的首次回复，纯叙事直接采用其正文
     * @param progress 开场描写进度通知
     */
    private NarratedTurn finishOpening(GameActionService.AppliedAction applied, NarrativeResponse response,
                                       List<ConfirmedEvent> initialEvents,
                                       String locale, Rejection lastRejection, int attempt, Consumer<CreationProgress> progress) {
        List<ConfirmedEvent> events = new ArrayList<>(initialEvents);
        events.addAll(applied.events());
        TurnResult result = new TurnResult(events.isEmpty() ? "none" : "confirmed", applied.turnResult().worldChanges(), lastRejection);
        TurnTrace.resolved(result);
        NarrativeSnapshot confirmed = confirmedSnapshot(
                new GameActionService.AppliedAction(applied.instance(), events, applied.worldEvents(), result));
        if (canPublish(response, applied.instance(), lastRejection)) return turn(applied.instance(), response, confirmed.confirmedEvents());
        NarratedTurn receipt = confirmedOnly(applied.instance(), confirmed.confirmedEvents(), result);
        if (attempt >= MAX_MODEL_ATTEMPTS) return receipt;
        progress.accept(new CreationProgress("opening", attempt + 1, MAX_MODEL_ATTEMPTS, false, "正在描写已确认的开场"));
        return retryDescription(confirmed, "游戏开始", locale, List.of(), attempt + 1, receipt,
                failure -> progress.accept(new CreationProgress("opening", failure.attempt(),
                        MAX_MODEL_ATTEMPTS, true, failure.message())), true);
    }

    /** 将权威实例、世界书和已登记素材转换为只读的模型快照。
     * @param instance 当前权威游戏实例
     */
    private NarrativeSnapshot snapshot(GameInstance<?> instance) {
        return snapshot(instance, List.of());
    }

    /** 构建带当前确认事件的模型快照。
     * @param instance 当前权威实例
     * @param events 本轮已确认的引擎事件
     */
    private NarrativeSnapshot snapshot(GameInstance<?> instance, List<ConfirmedEvent> events) {
        return NarrativeSnapshotFactory.from(instance, events, instance.worldState().worldEvents(), projection(instance, events))
                .withWorldbook(contentCatalog.worldBook(instance.worldId()).narrative().forPlay(instance.play()))
                .withScenes(sceneBackgrounds == null ? Map.of() : sceneBackgrounds.knownScenes(instance))
                .withMaterials(templates == null ? null : templates.world(instance.gameId()));
    }

    /** 生成确认事件和当前状态组成的描写快照。
     * @param applied 已完成的引擎和世界状态结算
     */
    private NarrativeSnapshot confirmedSnapshot(GameActionService.AppliedAction applied) {
        GameInstance<?> instance = applied.instance();
        return NarrativeSnapshotFactory.fromConfirmed(instance, applied.events(), applied.worldEvents(), projection(instance, applied.events()))
                .withWorldbook(contentCatalog.worldBook(instance.worldId()).narrative().forPlay(instance.play()))
                .withScenes(sceneBackgrounds == null ? Map.of() : sceneBackgrounds.knownScenes(instance))
                .withMaterials(templates == null ? null : templates.world(instance.gameId())).withTurnResult(applied.turnResult());
    }

    /** 在模型无法描写时直接展示已确认的事实，避免客户端误以为结算失败。
     * @param instance 已结算的权威实例
     * @param events 本轮确认事件
     * @param result 服务端结果上下文
     */
    private NarratedTurn confirmedOnly(GameInstance<?> instance, List<NarrativeSnapshot.ConfirmedEvent> events, TurnResult result) {
        Narration display = Narration.receipt(result.receiptLines(events.stream().map(NarrativeSnapshot.ConfirmedEvent::outcome).toList()),
                DiagnosticLog.currentRequestId());
        return new NarratedTurn(instance, display.narration(), display.options(), events,
                gameActionService.actionChoices(instance), true);
    }

    /** 使用同一份权威实例生成回合和可执行选项。
     * @param instance 当前权威实例
     * @param response 本轮经过校验的 GM 描写、建议和场景信息
     * @param events 本轮已确认事件
     */
    private NarratedTurn turn(GameInstance<?> instance, NarrativeResponse response, List<NarrativeSnapshot.ConfirmedEvent> events) {
        if (sceneBackgrounds != null) {
            try {
                sceneBackgrounds.observe(instance, response.scene());
            } catch (GamePersistenceException exception) {
                DiagnosticLog.sceneDisplayWriteFailed(instance.gameId(), exception);
            }
        }
        return new NarratedTurn(instance, response.narration(), response.options(), events, gameActionService.actionChoices(instance, response.options()), false);
    }

    /** 包含叙事、权威实例与可选动作的回合结果。
     * @param instance 结算后的权威游戏实例
     * @param narration 基于确认状态生成的叙事文本
     * @param options 引导玩家下一步的纯文本建议
     * @param confirmedEvents 本次引擎与世界层确认事件
     * @param actionChoices 当前引擎提供的直接行动
     * @param receiptOnly 是否只有已结算回执，没有 GM 描写
     * @param needsInput 是否需要玩家补充输入
     * @param requestId 生成本轮结果的原始请求标识，可为空
     */
    public record NarratedTurn(GameInstance<?> instance, String narration, List<String> options,
                               List<NarrativeSnapshot.ConfirmedEvent> confirmedEvents, List<EngineActionChoice> actionChoices, boolean receiptOnly, boolean needsInput, String requestId) {
        /** 复制选项和确认事件，保持返回快照不可变。
         * @param instance 当前权威实例
         * @param narration 本轮叙事
         * @param options GM 的文本建议
         * @param confirmedEvents 本轮已确认事件
         * @param actionChoices 当前引擎可执行选项
         * @param receiptOnly 是否只有已结算回执
         * @param needsInput 是否等待补充输入
         * @param requestId 原始请求标识，可为空
         */
        public NarratedTurn {
            options = instance.rulesetState() != null && !instance.rulesetState().allowsNarrativeOptions()
                    ? List.of() : List.copyOf(options);
            confirmedEvents = List.copyOf(confirmedEvents);
            actionChoices = List.copyOf(actionChoices);
        }

        /** 创建已经完成结算的普通回合。
         * @param instance 当前权威实例
         * @param narration 正文
         * @param options 文本建议
         * @param confirmedEvents 确认事件
         * @param actionChoices 当前选项
         * @param receiptOnly 是否为系统回执
         */
        public NarratedTurn(GameInstance<?> instance, String narration, List<String> options,
                            List<NarrativeSnapshot.ConfirmedEvent> confirmedEvents, List<EngineActionChoice> actionChoices, boolean receiptOnly) {
            this(instance, narration, options, confirmedEvents, actionChoices, receiptOnly, false, DiagnosticLog.currentRequestId());
        }

        /** 取得可持久化的正文、建议和回执标记。 */
        public Narration display() { return new Narration(narration, options, receiptOnly, requestId); }
    }

    /** 读取权威存档并校验客户端修订号。
     * @param gameId 游戏存档标识
     * @param expectedRevision 客户端观察到的权威修订号
     */
    private GameInstance<?> load(String gameId, long expectedRevision) {
        GameInstance<?> loaded = repository.load(gameId).orElseThrow(() -> new GameRequestException(GameRequestException.Code.SAVE_NOT_FOUND, "Save not found: " + gameId));
        GameRequestException.checkRevision(loaded, expectedRevision, null);
        return loaded;
    }

    /** 读取当前引擎可执行的动作清单；纯叙事世界返回空列表。 */
    /** @param instance 当前游戏实例 */
    private List<SupportedAction> supportedActions(GameInstance<?> instance) {
        var runtime = runtimeFor(instance);
        return runtime == null ? List.of() : runtime.supportedActions();
    }

    /** 获取实例选中的引擎运行时。
     * @param instance 当前权威游戏实例
     */
    private GameEngineRuntime<?, ?> runtimeFor(GameInstance<?> instance) {
        if (instance.rulesetId() == null) return null;
        return gameActionService.runtimeForNarration(instance, contentCatalog.world(instance.worldId()));
    }

    /** 通过选中引擎生成只读投影，不读取具体引擎字段。
     * @param instance 当前权威游戏实例
     * @param events 本轮确认的引擎事件，提案阶段可为空列表
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private Object projection(GameInstance<?> instance, List<ConfirmedEvent> events) {
        if (instance.rulesetId() == null) return null;
        GameEngineRuntime runtime = gameActionService.runtimeForNarration(instance, contentCatalog.world(instance.worldId()));
        return runtime.projectForNarration(instance.rulesetState(), events);
    }
}
