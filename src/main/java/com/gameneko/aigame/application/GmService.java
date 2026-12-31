package com.gameneko.aigame.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.GameSaveService.PlayState;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.application.port.GameRepository.Correction;
import com.gameneko.aigame.application.port.GameRepository.History;
import com.gameneko.aigame.application.port.GameRepository.Kind;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.application.port.GameRepository.TurnEntry;
import com.gameneko.aigame.content.ContentCatalog;
import com.gameneko.aigame.content.WorldContentException;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.GameState.Repair;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.narrative.GmConsultation;
import com.gameneko.aigame.narrative.GmConsultation.Reply;
import com.gameneko.aigame.narrative.NarrativeRequest.ConversationMessage;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** 隔离剧情外对话，在存档锁内绑定和确认单项预览。 */
@Service
public final class GmService {
    private final GameRepository repository;
    private final GameSaveService saves;
    private final NarrativeApplicationService turns;
    private final ContentCatalog content;
    private final GmConsultation model;
    private final ObjectMapper mapper;
    private final PlayerSpace.Index<UUID, Pending> pending = new PlayerSpace.Index<>();

    /** 装配现有存档和模型能力。
     * @param repository 存档与锁
     * @param saves 读取同一修订的状态及时间线
     * @param turns 正文回合生命周期
     * @param content 按本局世界标识读取世界设定的目录
     * @param model 问答协议
     * @param mapper 序列化只读上下文
     */
    public GmService(GameRepository repository, GameSaveService saves, NarrativeApplicationService turns,
                     ContentCatalog content, GmConsultation model, ObjectMapper mapper) {
        this.repository = repository;
        this.saves = saves;
        this.turns = turns;
        this.content = content;
        this.model = model;
        this.mapper = mapper;
    }

    /** 玩家当前问题。@param expectedRevision 看到的版本 @param turnId 引用回合，空表示开场
     * @param question 问题原文 @param conversation 有界私聊 @param excerpt 阅读片段
     * @param replaceRuleId 显式选中要替换的约定，可空 */
    public record Question(Long expectedRevision, UUID turnId, String question, List<ConversationMessage> conversation,
                           String excerpt, UUID replaceRuleId) {}
    /** 回答及可选预览。@param answer 回复 @param evidence 依据 @param proposal 服务端生成的修改 */
    public record Answer(String answer, List<String> evidence, Correction proposal) {}
    /** 管理页数据。@param rules 当前约定 @param changes 本分支修订 @param writable 是否允许修改
     * @param questionLimit 提问字数上限 @param historyLimit 私聊条数上限 */
    public record Overview(List<Correction> rules, List<Correction> changes, boolean writable, int questionLimit, int historyLimit) {}
    /** 待确认内容。@param gameId 绑定存档 @param change 修订 @param expires 预览过期时刻 */
    private record Pending(String gameId, Correction change, Instant expires) {}

    /** 只读查询当前分支。@param gameId 存档标识 */
    public Overview overview(String gameId) {
        PlayState state = saves.loadPlayState(gameId);
        return new Overview(state.history().agreements(), state.history().corrections(), writable(state.instance()),
                GmConsultation.MAX_QUESTION, GmConsultation.MAX_MESSAGES);
    }

    /** 获取当前问题的引用和玩家可见事实，释放锁后再问模型。
     * @param gameId 存档标识
     * @param question 已绑定引用的问题
     */
    public Answer ask(String gameId, Question question) {
        validate(question);
        PlayState state = checked(gameId, question.expectedRevision());
        History history = state.history();
        GameInstance<?> instance = state.instance();
        TurnEntry turn = question.turnId() == null ? null : find(history, question.turnId());
        Narration display = turn == null ? history.opening() : turn.display();
        String text = display == null ? "" : display.narration();
        String excerpt = Objects.requireNonNullElse(question.excerpt(), "");
        if (!text.replace("\r\n", "\n").contains(excerpt.replace("\r\n", "\n"))) throw GameRequestException.invalid("引用已发生变化，请重新选择。");
        boolean edit = turn != null && latest(history, turn) && !display.receiptOnly() && writable(instance);
        List<String> evidence = turn == null ? List.of() : turn.events().stream().map(ConfirmedEvent::description).toList();
        Map<String, Object> context = new LinkedHashMap<>();
        WorldState world = instance.worldState();
        context.put("day", world.day());
        context.put("time", world.time());
        context.put("location", world.location());
        try {
            context.put("worldSetting", content.world(instance.worldId()).descriptionHint());
        } catch (WorldContentException missing) {
            // 世界书删除或暂时无法读取时，仍可根据本局记录答疑。
            context.put("worldSetting", world.settingDescription());
        }
        context.put("character", instance.character());
        context.put("currentPlayerState", instance.rulesetState());
        if (turn != null) {
            List<TurnEntry> earlier = history.turns().stream().filter(item -> item.revision() < turn.revision()).toList();
            context.put("precedingTurns", earlier.stream().skip(Math.max(0, earlier.size() - 2))
                    .map(item -> Map.of("player", item.input().text(), "display", item.display().narration())).toList());
        }
        List<String> editableOptions = turn != null && latest(history, turn) && !display.receiptOnly()
                && instance.rulesetState() != null && instance.rulesetState().choicesOnly() ? display.options() : List.of();
        context.put("editableOptions", editableOptions);
        context.put("reference", text);
        context.put("selectedExcerpt", excerpt);
        context.put("referenceInput", turn == null ? "" : turn.input().text());
        context.put("confirmedResults", evidence);
        Optional<Repair> repair = verify(state, turn);
        context.put("verifiedRepair", repair.map(value -> Map.of("before", value.before(), "after", value.after())).orElse(null));
        context.put("canEdit", edit);
        context.put("canWrite", writable(instance));
        context.put("agreements", history.agreements().stream().map(Correction::after).toList());
        context.put("replaceAgreement", question.replaceRuleId() == null ? null : rule(history, question.replaceRuleId()).after());
        context.put("conversation", question.conversation());
        context.put("question", question.question());
        Reply reply = model.ask(mapper.valueToTree(context).toString(), text);
        synchronized (repository) {
            PlayState current = checked(gameId, question.expectedRevision());
            if (!history.equals(current.history())) throw GameRequestException.invalid("原文已变化，请重新核对。");
            if (reply.kind().equals("ANSWER")) return new Answer(reply.answer(), evidence, null);
            if (reply.kind().equals("OPTION")) {
                if (!editableOptions.contains(reply.original()) || editableOptions.contains(reply.replacement())
                        || !instance.rulesetState().allowsOptionChange(reply.original(), reply.replacement())) return readOnly(reply, evidence);
                return new Answer(reply.answer(), evidence, propose(instance, Kind.OPTION, turn.input().id(), null,
                        reply.original(), reply.replacement(), null));
            }
            if (!writable(instance)) return readOnly(reply, evidence);
            Correction plan;
            if (reply.kind().equals("REPAIR")) {
                if (repair.isEmpty() || question.replaceRuleId() != null) {
                    return new Answer("未找到可独立核实的修复依据，不能修改存档。", evidence, null);
                }
                Repair value = repair.get();
                plan = propose(instance, Kind.REPAIR, question.turnId(), null, value.before(), value.after(), value.objectId());
            } else if (reply.kind().equals("TEXT")) {
                if (!edit || question.replaceRuleId() != null) return readOnly(reply, evidence);
                String updated = text.replace(reply.original(), reply.replacement());
                plan = propose(instance, Kind.TEXT, question.turnId(), null, text, updated, null);
            } else {
                UUID target = question.replaceRuleId();
                if (target == null && history.agreements().size() >= GmConsultation.MAX_RULES) {
                    return new Answer("约定数量已达上限，请先选择要替换或停用的约定。", evidence, null);
                }
                if (history.agreements().stream().anyMatch(item -> item.after().equals(reply.replacement()))) {
                    return new Answer("这条约定已生效。", evidence, null);
                }
                String before = target == null ? "" : rule(history, target).after();
                plan = propose(instance, Kind.RULE, reply.source().isEmpty() ? null : question.turnId(), target,
                        before, reply.replacement(), null);
            }
            return new Answer(reply.answer(), evidence, plan);
        }
    }

    /** 对受限目标仅保留解释。@param reply 模型回复 @param evidence 回合依据 */
    private Answer readOnly(Reply reply, List<String> evidence) {
        return new Answer(reply.answer() + "\n当前状态或引用只允许咨询，未生成修改。", evidence, null);
    }

    /** 限制请求上下文，私聊中不能伪造系统角色。@param question 当前问题 */
    private void validate(Question question) {
        if (question.expectedRevision() == null || question.question() == null || question.question().isBlank()
                || question.question().length() > GmConsultation.MAX_QUESTION) throw GameRequestException.invalid("问题或存档版本无效。");
        List<ConversationMessage> messages = question.conversation();
        if (messages != null && (messages.size() > GmConsultation.MAX_MESSAGES || messages.stream().anyMatch(message ->
                message == null || message.text() == null || !("player".equals(message.role()) || "gm".equals(message.role()))
                || message.text().length() > GmConsultation.MAX_QUESTION))) throw GameRequestException.invalid("对话上下文无效。");
    }

    /** 为玩家选中的约定生成停用预览。@param gameId 存档标识 @param revision 当前版本 @param id 约定标识 */
    public Correction disable(String gameId, long revision, UUID id) {
        synchronized (repository) {
            PlayState state = checked(gameId, revision);
            return propose(state.instance(), Kind.DISABLE, null, id, rule(state.history(), id).after(), "", null);
        }
    }

    /** 绑定不可由客户端改写的内容。@param instance 当前实例 @param kind 修改类型 @param turnId 引用回合
     * @param target 原约定标识 @param before 旧值 @param after 新值 @param objectId 规则对象标识，可空 */
    private Correction propose(GameInstance<?> instance, Kind kind, UUID turnId, UUID target, String before, String after, String objectId) {
        if (kind != Kind.OPTION && !writable(instance)) throw GameRequestException.invalid("当前仅允许咨询。");
        Correction plan = new Correction(UUID.randomUUID(), instance.revision() + 1, kind, turnId, target, before, after, objectId);
        if (pending.current().size() >= 256) pending.current().pollFirstEntry();
        pending.current().put(plan.id(), new Pending(instance.gameId(), plan, Instant.now().plusSeconds(600)));
        return plan;
    }

    /** 只撤销尚未提交的预览。@param gameId 存档标识 @param id 预览标识 */
    public void cancel(String gameId, UUID id) {
        synchronized (repository) {
            pending.current().computeIfPresent(id, (key, plan) -> gameId.equals(plan.gameId()) ? null : plan);
        }
    }

    /** 同一预览重复提交只返回原回执，绝不重跑模型。
     * @param gameId 存档标识 @param revision 预览时的版本 @param id 服务端生成的操作标识
     */
    public Correction confirm(String gameId, long revision, UUID id) {
        synchronized (repository) {
            History history = repository.history(gameId);
            for (Correction saved : history.corrections()) {
                if (saved.id().equals(id) && saved.revision() == revision + 1) return saved;
            }
            GameInstance<?> instance = checked(gameId, revision).instance();
            Pending entry = pending.current().get(id);
            if (entry == null || !entry.gameId().equals(gameId) || !entry.expires().isAfter(Instant.now())
                    || entry.change().revision() != revision + 1 || (entry.change().kind() != Kind.OPTION && !writable(instance))) {
                throw GameRequestException.invalid("预览已失效或当前只读，请重新核对。");
            }
            Correction plan = entry.change();
            if (plan.kind() == Kind.OPTION) {
                TurnEntry turn = find(history, plan.turnId());
                if (!latest(history, turn) || !turn.display().options().contains(plan.before())
                        || !instance.rulesetState().allowsOptionChange(plan.before(), plan.after())) {
                    throw GameRequestException.invalid("选项已变化，请重新核对。");
                }
            }
            if (plan.kind() == Kind.TEXT) {
                TurnEntry turn = find(history, plan.turnId());
                if (!latest(history, turn) || turn.display().receiptOnly() || !plan.before().equals(turn.display().narration())) {
                    throw GameRequestException.invalid("正文已变化，请重新核对。");
                }
            }
            if (plan.target() != null && !rule(history, plan.target()).after().equals(plan.before())) {
                throw GameRequestException.invalid("约定已变化。");
            }
            GameInstance<?> updated = instance.withRevision(plan.revision());
            if (plan.kind() == Kind.REPAIR) {
                Repair value = verify(new PlayState(instance, history), find(history, plan.turnId()))
                        .filter(fix -> fix.objectId().equals(plan.objectId()) && fix.before().equals(plan.before())
                                && fix.after().equals(plan.after()))
                        .orElseThrow(() -> GameRequestException.invalid("修复依据已变化，请重新核对。"));
                updated = instance.withProgress(updated.worldState(), value.result());
            }
            repository.saveCorrection(updated, plan);
            pending.current().remove(id);
            return plan;
        }
    }

    /** 只允许复核最近一次结算，任何中间的非修订写入都会让旧证据失效。
     * @param state 当前同一版本存档
     * @param turn 所引用回合，开场时为空
     */
    private Optional<Repair> verify(PlayState state, TurnEntry turn) {
        GameInstance<?> game = state.instance();
        History history = state.history();
        if (turn == null || game.rulesetState() == null || !writable(game) || !latest(history, turn)
                || turn.events().isEmpty() || !turn.worldEvents().isEmpty()) return Optional.empty();
        long revision = turn.revision();
        for (Correction change : history.corrections()) {
            if (change.revision() <= turn.revision()) continue;
            revision++;
            if (change.kind() == Kind.REPAIR || change.revision() != revision) return Optional.empty();
        }
        if (revision != game.revision()) return Optional.empty();
        return repository.beforeTurn(game.gameId(), turn.input().id())
                .filter(before -> before.gameId().equals(game.gameId()) && before.revision() + 1 == turn.revision()
                        && game.rulesetId().equals(before.rulesetId()) && game.rulesetVersion().equals(before.rulesetVersion())
                        && before.worldId().equals(game.worldId()) && before.character().equals(game.character()))
                .flatMap(before -> game.rulesetState().verifyRepair(before.rulesetState(), turn.events()));
    }

    /** 核对版本与在途正文。@param gameId 存档标识 @param revision 期望修订号 */
    private PlayState checked(String gameId, long revision) {
        synchronized (repository) {
            PlayState state = saves.loadPlayState(gameId);
            GameRequestException.checkRevision(state.instance(), revision, null);
            if (turns.turnActive(gameId)) throw GameRequestException.invalid("请等待当前回合完成。");
            return state;
        }
    }

    /** 只允许游玩中的稳定状态确认。@param instance 当前权威实例 */
    private boolean writable(GameInstance<?> instance) {
        return (instance.lifecycle() == GameInstance.Lifecycle.ACTIVE || instance.lifecycle() == GameInstance.Lifecycle.INITIALIZED)
                && (instance.rulesetState() == null || instance.rulesetState().allowsGmChanges());
    }

    /** 按稳定标识取引用。@param history 当前时间线 @param id 回合标识 */
    private TurnEntry find(History history, UUID id) {
        return history.turns().stream().filter(turn -> id.equals(turn.input().id())).findFirst()
                .orElseThrow(() -> GameRequestException.invalid("找不到引用回合。"));
    }

    /** 判断已定位的对象是否属于最新回合。@param history 时间线 @param turn 引用对象 */
    private boolean latest(History history, TurnEntry turn) {
        return history.turns().getLast().input().id().equals(turn.input().id());
    }

    /** 只使用有效约定。@param history 当前时间线 @param id 约定标识 */
    private Correction rule(History history, UUID id) {
        return history.agreements().stream().filter(item -> id.equals(item.id())).findFirst()
                .orElseThrow(() -> GameRequestException.invalid("原约定已失效。"));
    }
}
