package com.gameneko.aigame.application;

import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.application.port.GameRepository.History;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.application.port.GameRepository.TurnEntry;
import com.gameneko.aigame.application.port.GameRepository.TurnInput;
import com.gameneko.aigame.application.port.GamePersistenceException;
import com.gameneko.aigame.application.GameActionService.TurnDraft;
import com.gameneko.aigame.content.ContentCatalog;
import com.gameneko.aigame.engine.EngineActionChoice;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.GameEngineRuntime;
import com.gameneko.aigame.engine.SupportedAction;
import com.gameneko.aigame.engine.WorldState.WorldActionRejected;
import com.gameneko.aigame.narrative.NarrativeRequest;
import com.gameneko.aigame.narrative.NarrativeProviderException;
import com.gameneko.aigame.narrative.NarrativeResponse;
import com.gameneko.aigame.narrative.NarrativeSnapshot;
import com.gameneko.aigame.narrative.NarrativeSnapshot.ConfirmedEvent;
import com.gameneko.aigame.narrative.NarrativeSnapshotFactory;
import com.gameneko.aigame.narrative.NarrationService;
import com.gameneko.aigame.logging.DiagnosticLog;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import com.gameneko.aigame.persistence.ConfirmedTemplateRegistry;
import org.springframework.beans.factory.annotation.Autowired;

/** 编排叙事与引擎结算，保持权威状态由服务端持有：世界声明与经引擎校验的动作共同结算一次。 */
@Service
public final class NarrativeApplicationService {
    /** 游玩回合提案与结算后描写共用的模型调用上限，包含首次。 */
    public static final int MAX_MODEL_ATTEMPTS = 10;
    /** 两种游玩接口向模型传递的近期对话上限。 */
    public static final int MAX_HISTORY_MESSAGES = 40;
    private static final String WORLD_UPDATE_CORRECTION = "上一份回复中的世界变更被拒绝。按当前快照重新选择有效的变更；没有变更时返回空对象。";
    private final Map<String, Clarification> clarifications = new LinkedHashMap<>();
    private final GameRepository repository;
    private final ContentCatalog contentCatalog;
    private final NarrationService narrationService;
    private final GameActionService gameActionService;

    private ConfirmedTemplateRegistry templates;
    private SceneBackgroundService sceneBackgrounds;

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

    /** 使用最新状态及世界书叙事设定生成当前回合；action 非空时结算并持久化。 */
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
     * @param turnId 可空，提供时记录该回合
     */
    private NarratedTurn narrate(String gameId, long expectedRevision, String playerInput, String locale,
                                 List<NarrativeRequest.ConversationMessage> history, UUID turnId) {
        GameInstance<?> instance = load(gameId, expectedRevision);
        gameActionService.requireNoPendingConfirmation(instance);
        List<NarrativeRequest.ConversationMessage> context = currentHistory(instance, history);
        NarrativeResponse response = narrationService.narrate(
                new NarrativeRequest(gameId, expectedRevision, playerInput, locale, snapshot(instance), context),
                supportedActions(instance));
        if (response.needsInput()) return clarification(instance, playerInput, response);
        GameActionService.AppliedAction applied = gameActionService.applyNarrativeTurn(
                gameId, expectedRevision, response.action(), response.updates(),
                turnId == null ? null : new TurnDraft(new TurnInput(turnId, playerInput, true), display(response)));
        return recordDescription(turnId, toTurn(applied, response, playerInput, locale, context));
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
        Optional<NarratedTurn> recovered = recoverTurn(gameId, turnId);
        if (recovered.isPresent()) return recovered;
        GameInstance<?> instance = load(gameId, revision);
        gameActionService.requireNoPendingConfirmation(instance);
        NarrativeRequest request = new NarrativeRequest(gameId, revision, input, locale, snapshot(instance), currentHistory(instance, history));
        List<SupportedAction> actions = supportedActions(instance);
        String correction = null;
        for (int attempt = 1; attempt <= MAX_MODEL_ATTEMPTS; attempt++) {
            NarrativeResponse response = null;
            GameActionService.AppliedAction applied;
            try {
                response = narrationService.proposeOnce(request, actions, correction);
                if (response.needsInput()) return Optional.of(clarification(instance, input, response));
                applied = gameActionService.applyNarrativeTurn(gameId, revision, response.action(), response.updates(),
                        new TurnDraft(new TurnInput(turnId, input, true), display(response)));
            } catch (NarrativeProviderException failure) {
                RetryReason reason = retryReason(failure);
                onFailure.accept(new AttemptFailure(attempt, reason.message()));
                if (!reason.retryable()) throw failure;
                correction = reason.correction();
                failure.pauseBeforeRetry(attempt, MAX_MODEL_ATTEMPTS);
                continue;
            } catch (GameRequestException failure) {
                if (!actionRejected(failure)) throw failure;
                onFailure.accept(new AttemptFailure(attempt, "动作未通过引擎校验"));
                correction = actionCorrection(response) + "\n具体拒绝原因：" + failure.getMessage() + "。不得替代玩家指定物品；歧义时返回 needs_input。";
                continue;
            } catch (WorldActionRejected failure) {
                onFailure.accept(new AttemptFailure(attempt, "世界变更未通过校验"));
                correction = WORLD_UPDATE_CORRECTION;
                continue;
            }
            boolean stateChanged = !applied.instance().withRevision(revision).equals(instance);
            NarratedTurn result = finishRetriedTurn(applied, response, request, stateChanged, attempt, onFailure, onCommit);
            return Optional.of(recordDescription(turnId, result));
        }
        return Optional.empty();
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
            return Optional.of(new NarratedTurn(current, display.narration(), display.options(), snapshot.confirmedEvents(),
                    gameActionService.actionChoices(current), display.receiptOnly()));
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

    /** 从同一修订的服务端历史构造近期上下文。
     * @param instance 叙事即将使用的权威实例
     * @param supplied 仅用于尚未记录开场或回溯的直接建档入口
     */
    private List<NarrativeRequest.ConversationMessage> currentHistory(GameInstance<?> instance,
                                                                    List<NarrativeRequest.ConversationMessage> supplied) {
        History history;
        synchronized (repository) {
            load(instance.gameId(), instance.revision());
            history = repository.history(instance.gameId());
        }
        List<NarrativeRequest.ConversationMessage> messages = new ArrayList<>();
        if (history.opening() != null) {
            messages.add(new NarrativeRequest.ConversationMessage("gm", history.opening().narration()));
        } else if (history.lastRewind() == null && supplied != null) {
            messages.addAll(supplied);
        }
        for (TurnEntry turn : history.turns()) {
            messages.add(new NarrativeRequest.ConversationMessage("player", turn.input().text()));
            if (!turn.display().receiptOnly()) {
                messages.add(new NarrativeRequest.ConversationMessage("gm", turn.display().narration()));
            }
        }
        synchronized (clarifications) {
            Clarification pending = clarifications.get(instance.gameId());
            if (pending != null && pending.revision() == instance.revision()) messages.addAll(pending.messages());
            else clarifications.remove(instance.gameId());
        }
        return List.copyOf(messages.subList(Math.max(0, messages.size() - MAX_HISTORY_MESSAGES), messages.size()));
    }

    /** 返回不推进权威状态的澄清，并保存有界的会话上下文。
     * @param instance 当前权威实例
     * @param input 玩家原始输入
     * @param response 经过协议校验的澄清回复
     */
    private NarratedTurn clarification(GameInstance<?> instance, String input, NarrativeResponse response) {
        synchronized (clarifications) {
            if (clarifications.size() >= 128) clarifications.remove(clarifications.keySet().iterator().next());
            Clarification existing = clarifications.get(instance.gameId());
            List<NarrativeRequest.ConversationMessage> messages = new ArrayList<>();
            if (existing != null && existing.revision() == instance.revision()) messages.addAll(existing.messages());
            messages.add(new NarrativeRequest.ConversationMessage("player", input));
            messages.add(new NarrativeRequest.ConversationMessage("gm", response.narration()));
            clarifications.put(instance.gameId(), new Clarification(instance.revision(), List.copyOf(messages.subList(Math.max(0, messages.size() - 8), messages.size()))));
        }
        return new NarratedTurn(instance, response.narration(), response.options(), List.of(), gameActionService.actionChoices(instance), false, true);
    }

    /** 非权威澄清上下文。@param revision 关联修订号 @param messages 有界的原文与问题 */
    private record Clarification(long revision, List<NarrativeRequest.ConversationMessage> messages) {}

    /** 发布结算回执，并用剩余的回合预算描写结果。
     * @param applied 已结算的实例和确认事件
     * @param response 校验通过的模型提案
     * @param request 同一回合的原始请求
     * @param stateChanged 是否发生了游戏事实的结算变化
     * @param attempt 成功提交的尝试序号
     * @param onFailure 发送一次描写失败提示
     * @param onCommit 发送权威结算回执
     */
    private NarratedTurn finishRetriedTurn(GameActionService.AppliedAction applied, NarrativeResponse response,
                                           NarrativeRequest request, boolean stateChanged, int attempt, Consumer<AttemptFailure> onFailure,
                                           Consumer<NarratedTurn> onCommit) {
        GameInstance<?> instance = applied.instance();
        if (!stateChanged && applied.events().isEmpty() && applied.worldEvents().isEmpty()) {
            return turn(instance, response, List.of());
        }
        List<ConfirmedEvent> events = NarrativeSnapshotFactory.fromConfirmed(instance, applied.events(),
                applied.worldEvents(), null).confirmedEvents();
        NarratedTurn receipt = confirmedOnly(instance, events);
        onCommit.accept(receipt);
        if (events.isEmpty()) return turn(instance, response, events);
        if (attempt >= MAX_MODEL_ATTEMPTS) return receipt;
        return retryDescription(confirmedSnapshot(applied), request.playerInput(), request.locale(),
                request.history(), attempt + 1, receipt, onFailure, false);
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
                NarrativeResponse description = opening
                        ? narrationService.describeConfirmedOpeningOnce(request, correction)
                        : narrationService.describeConfirmedTurnOnce(request, correction);
                return turn(instance, description, snapshot.confirmedEvents());
            } catch (NarrativeProviderException failure) {
                RetryReason reason = retryReason(failure);
                onFailure.accept(new AttemptFailure(attempt, reason.message() + "，行动已结算"));
                if (!reason.retryable()) return receipt;
                correction = reason.correction();
                failure.pauseBeforeRetry(attempt, MAX_MODEL_ATTEMPTS);
            } catch (GameRequestException failure) {
                if (failure.code() != GameRequestException.Code.MODEL_CONFIGURATION_REQUIRED) throw failure;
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
            case "empty_output" -> new RetryReason("GM 回复为空", "上一次回复只有空白。请返回完整 JSON 对象，包含叙事和有效选项。", true);
            case "output_parse_failed", "invalid_model_output", "response_decoding_failed", "missing_choice" ->
                    new RetryReason("GM 回复格式有误",
                            "上一次回复不符合协议。" + failure.formatFieldHint()
                                    + "请只返回一个完整 JSON 对象，检查每个必填字段、参数类型，每个候选行动最多 %d 个字符（含标点）。"
                                    .formatted(NarrativeResponse.MAX_OPTION_LENGTH), true);
            case "output_truncated", "incomplete_output" ->
                    new RetryReason("GM 回复不完整", "上一次回复没有完整结束。请缩短叙事和选项，并完整闭合 JSON 对象。", true);
            default -> failure.retryable()
                    ? new RetryReason("暂时无法取得 GM 回复", "上一次请求遭遇瞬时服务错误，未取得可用回复。请根据原请求重新生成完整答复。", true)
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
                ? "当前引擎要求本轮提交一个有效动作。按权威快照和玩家意图选择可用动作，不能返回空 action。"
                : "上一份回复的引擎动作被拒绝。核对可用动作、参数约束和权威快照中已登记的目标标识；如无法执行，请描写可行的下一步。";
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
        Optional<NarratedTurn> recovered = recoverTurn(gameId, turnId);
        if (recovered.isPresent()) return recovered.get();
        GameInstance<?> instance = load(gameId, expectedRevision);
        List<NarrativeRequest.ConversationMessage> context = currentHistory(instance, history);
        EngineActionChoice choice = gameActionService.actionChoices(instance).stream()
                .filter(candidate -> candidate.id().equals(choiceId)).findFirst()
                .orElseThrow(() -> GameRequestException.invalid("此行动已不可用，请选择当前可用的行动。"));
        if (choice.presentation() != null && choice.presentation().unavailableReason() != null) {
            throw GameRequestException.action(GameRequestException.Code.ENGINE_ACTION_REJECTED,
                    choice.presentation().unavailableReason(), instance, choice.intent().type(), expectedRevision);
        }
        GameActionService.AppliedAction applied = gameActionService.applyChoice(
                gameId, expectedRevision, choice.intent(), new TurnDraft(new TurnInput(turnId, choice.label(), false), null));
        GameInstance<?> committed = applied.instance();
        List<ConfirmedEvent> events = NarrativeSnapshotFactory.fromConfirmed(committed, applied.events(),
                applied.worldEvents(), null).confirmedEvents();
        NarratedTurn receipt = confirmedOnly(committed, events);
        onCommit.accept(receipt);
        NarratedTurn result = retryDescription(confirmedSnapshot(applied), choice.label(), locale, context, 1, receipt, onFailure, false);
        return recordDescription(turnId, result);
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
                                 List<com.gameneko.aigame.engine.ConfirmedEvent> initialEvents,
                                 Consumer<CreationProgress> progress) {
        NarrativeSnapshot opening = snapshot(instance, initialEvents);
        NarrativeRequest request = new NarrativeRequest(instance.gameId(), instance.revision(), "", locale, opening);
        List<SupportedAction> actions = supportedActions(instance);
        String correction = null;
        for (int attempt = 1; attempt <= MAX_MODEL_ATTEMPTS; attempt++) {
            progress.accept(new CreationProgress("opening", attempt, MAX_MODEL_ATTEMPTS, false,
                    attempt == 1 ? "正在生成开场" : "正在重试生成开场"));
            NarrativeResponse response = null;
            GameActionService.AppliedAction applied = null;
            try {
                response = narrationService.proposeOpeningOnce(request, actions, correction);
                if (response.action() != null || !response.updates().isEmpty()) {
                    applied = gameActionService.resolveNarrativeTurn(instance, response.action(), response.updates());
                }
            } catch (NarrativeProviderException failure) {
                RetryReason reason = retryReason(failure);
                if (!reason.retryable()) throw failure;
                progress.accept(new CreationProgress("opening", attempt, MAX_MODEL_ATTEMPTS, true, reason.message()));
                correction = reason.correction();
                failure.pauseBeforeRetry(attempt, MAX_MODEL_ATTEMPTS);
                continue;
            } catch (GameRequestException failure) {
                if (!actionRejected(failure)) throw failure;
                progress.accept(new CreationProgress("opening", attempt, MAX_MODEL_ATTEMPTS, true, "开场动作未通过引擎校验"));
                correction = actionCorrection(response) + "\n具体拒绝原因：" + failure.getMessage() + "。不得替代玩家指定物品；歧义时返回 needs_input。";
                continue;
            } catch (WorldActionRejected failure) {
                progress.accept(new CreationProgress("opening", attempt, MAX_MODEL_ATTEMPTS, true, "开场世界变更未通过校验"));
                correction = WORLD_UPDATE_CORRECTION;
                continue;
            }
            if (applied == null) return turn(instance, response, opening.confirmedEvents());
            return finishOpening(applied, response, opening, initialEvents, locale, attempt, progress);
        }
        throw new GameRequestException(GameRequestException.Code.OPENING_ATTEMPTS_EXHAUSTED,
                "多次尝试后仍未得到可用的开场，已保留开局资料。");
    }

    /** 在开场提案通过并结算后发布叙事，剩余预算只用于描写。
     * @param applied 已完成的开场规则结算
     * @param response 校验通过的开场提案
     * @param opening 开场提案所用的初始快照
     * @param initialEvents 开局初始化产生的引擎确认事件
     * @param locale 开场叙事语言标识
     * @param attempt 开场提案通过时的尝试序号
     * @param progress 接收后续描写进度的回调
     */
    private NarratedTurn finishOpening(GameActionService.AppliedAction applied, NarrativeResponse response,
                                       NarrativeSnapshot opening, List<com.gameneko.aigame.engine.ConfirmedEvent> initialEvents,
                                       String locale, int attempt, Consumer<CreationProgress> progress) {
        if (applied.events().isEmpty() && applied.worldEvents().isEmpty()) {
            return turn(applied.instance(), response, opening.confirmedEvents());
        }
        List<com.gameneko.aigame.engine.ConfirmedEvent> events = new ArrayList<>(initialEvents);
        events.addAll(applied.events());
        NarrativeSnapshot confirmed = confirmedSnapshot(
                new GameActionService.AppliedAction(applied.instance(), events, applied.worldEvents()));
        NarratedTurn receipt = confirmedOnly(applied.instance(), confirmed.confirmedEvents());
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
    private NarrativeSnapshot snapshot(GameInstance<?> instance, List<com.gameneko.aigame.engine.ConfirmedEvent> events) {
        return NarrativeSnapshotFactory.from(instance, events, instance.worldState().worldEvents(), projection(instance))
                .withWorldbook(contentCatalog.worldBook(instance.worldId()).narrative())
                .withMaterials(templates == null ? null : templates.world(instance.gameId()))
                .withSceneHints(sceneHints(instance));
    }

    /** 用结算后的快照生成叙事，描写失败时仍返回已确认的结果。
     * @param applied 结算后的权威实例及确认事件
     * @param response 模型的首轮响应，没有确认事件时直接使用
     * @param playerInput 玩家原始输入，开局时为开场提示
     * @param locale 叙事语言标识
     * @param history 近期对话记录，开局时为空
     */
    private NarratedTurn toTurn(GameActionService.AppliedAction applied, NarrativeResponse response,
                                String playerInput, String locale, List<NarrativeRequest.ConversationMessage> history) {
        if (applied.events().isEmpty() && applied.worldEvents().isEmpty()) {
            return turn(applied.instance(), response, List.of());
        }
        return describeTurn(applied, playerInput, locale, history);
    }

    /** 将已确认的动作结算交给 GM 描写。
     * @param applied 已结算的实例及事件
     * @param playerInput 玩家输入或引擎选项文本
     * @param locale 叙事语言标识
     * @param history 仅供模型参考的近期对话
     */
    private NarratedTurn describeTurn(GameActionService.AppliedAction applied, String playerInput, String locale,
                                      List<NarrativeRequest.ConversationMessage> history) {
        GameInstance<?> instance = applied.instance();
        NarrativeSnapshot snapshot = confirmedSnapshot(applied);
        try {
            NarrativeResponse description = narrationService.describeConfirmedTurn(new NarrativeRequest(
                    instance.gameId(), instance.revision(), playerInput, locale, snapshot, history));
            return turn(instance, description, snapshot.confirmedEvents());
        } catch (NarrativeProviderException exception) {
            return confirmedOnly(instance, snapshot.confirmedEvents());
        } catch (GameRequestException exception) {
            if (exception.code() != GameRequestException.Code.MODEL_CONFIGURATION_REQUIRED) throw exception;
            return confirmedOnly(instance, snapshot.confirmedEvents());
        }
    }

    /** 生成确认事件和当前状态组成的描写快照。
     * @param applied 已完成的引擎和世界状态结算
     */
    private NarrativeSnapshot confirmedSnapshot(GameActionService.AppliedAction applied) {
        GameInstance<?> instance = applied.instance();
        return NarrativeSnapshotFactory.fromConfirmed(instance, applied.events(), applied.worldEvents(), projection(instance))
                .withWorldbook(contentCatalog.worldBook(instance.worldId()).narrative())
                .withMaterials(templates == null ? null : templates.world(instance.gameId()))
                .withSceneHints(sceneHints(instance));
    }

    /** 读取可选的视觉分类参考，背景存储异常时叙事仍可继续。
     * @param instance 当前叙事所依据的权威实例
     */
    private NarrativeSnapshot.SceneHints sceneHints(GameInstance<?> instance) {
        if (sceneBackgrounds == null) return null;
        try {
            return sceneBackgrounds.hints(instance);
        } catch (GamePersistenceException exception) {
            return null;
        }
    }

    /** 在模型无法描写时直接展示已确认的事实，避免客户端误以为结算失败。
     * @param instance 已结算的权威实例
     * @param events 本轮确认事件
     */
    private NarratedTurn confirmedOnly(GameInstance<?> instance, List<ConfirmedEvent> events) {
        Narration display = Narration.receipt(events.stream().map(ConfirmedEvent::outcome).toList());
        return new NarratedTurn(instance, display.narration(), display.options(), events,
                gameActionService.actionChoices(instance), true);
    }

    /** 提取模型已校验的提案文案，供无结算事件的回合直接展示。
     * @param response 模型提案
     */
    private static Narration display(NarrativeResponse response) { return new Narration(response.narration(), response.options(), false); }

    /** 使用同一份权威实例生成回合和可执行选项。
     * @param instance 当前权威实例
     * @param response 本轮经过校验的 GM 描写、建议和场景信息
     * @param events 本轮已确认事件
     */
    private NarratedTurn turn(GameInstance<?> instance, NarrativeResponse response, List<ConfirmedEvent> events) {
        if (sceneBackgrounds != null) {
            try {
                sceneBackgrounds.observe(instance, response.scene());
            } catch (GamePersistenceException exception) {
                DiagnosticLog.sceneDisplayWriteFailed(instance.gameId(), exception);
            }
        }
        return new NarratedTurn(instance, response.narration(), response.options(), events, gameActionService.actionChoices(instance), false);
    }

    /** 包含叙事、权威实例与可选动作的回合结果。
     * @param instance 结算后的权威游戏实例
     * @param narration 基于确认状态生成的叙事文本
     * @param options 引导玩家下一步的纯文本建议
     * @param confirmedEvents 本次引擎与世界层确认事件
     * @param actionChoices 当前引擎提供的直接行动
     * @param receiptOnly 是否只有已结算回执，没有 GM 描写
     */
    public record NarratedTurn(GameInstance<?> instance, String narration, List<String> options,
                               List<ConfirmedEvent> confirmedEvents, List<EngineActionChoice> actionChoices, boolean receiptOnly, boolean needsInput) {
        /** 复制选项和确认事件，保持返回快照不可变。
         * @param instance 当前权威实例
         * @param narration 本轮叙事
         * @param options GM 的文本建议
         * @param confirmedEvents 本轮已确认事件
         * @param actionChoices 当前引擎可执行选项
         * @param receiptOnly 是否只有已结算回执
         */
        public NarratedTurn {
            options = List.copyOf(options);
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
                            List<ConfirmedEvent> confirmedEvents, List<EngineActionChoice> actionChoices, boolean receiptOnly) {
            this(instance, narration, options, confirmedEvents, actionChoices, receiptOnly, false);
        }

        /** 取得可持久化的正文、建议和回执标记。 */
        public Narration display() { return new Narration(narration, options, receiptOnly); }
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
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private Object projection(GameInstance<?> instance) {
        if (instance.rulesetId() == null) return null;
        GameEngineRuntime runtime = gameActionService.runtimeForNarration(instance, contentCatalog.world(instance.worldId()));
        return runtime.project(instance.rulesetState());
    }
}
