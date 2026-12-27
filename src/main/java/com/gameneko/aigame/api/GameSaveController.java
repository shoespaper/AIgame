package com.gameneko.aigame.api;

import com.gameneko.aigame.application.GameRequestException;

import com.gameneko.aigame.application.GameActionService;
import com.gameneko.aigame.application.GameSaveService;
import com.gameneko.aigame.application.GameSaveService.ContextEntry;
import com.gameneko.aigame.application.GameSaveService.PlayState;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.logging.DiagnosticLog;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** 提供存档管理和引擎动作的 HTTP 接口。 */
@RestController
@RequestMapping("/api/games")
public final class GameSaveController {
    private final GameSaveService saveService;
    private final GameActionService actionService;
    private final GameActionMapper actionMapper;

    /** 装配存档及动作接口所需的依赖。
     * @param saveService 权威存档服务
     * @param actionService 引擎动作结算及选项查询服务
     * @param actionMapper HTTP 与结构化动作的转换器
     */
    public GameSaveController(GameSaveService saveService, GameActionService actionService,
                              GameActionMapper actionMapper) {
        this.saveService = saveService;
        this.actionService = actionService;
        this.actionMapper = actionMapper;
    }

    /** 按客户端提交的修订号保存当前权威状态。
     * @param gameId 游戏存档标识
     * @param request 包含预期修订号的保存请求
     */
    @PostMapping("/{gameId}/save")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void save(@PathVariable String gameId, @RequestBody SaveGameRequest request) {
        if (request == null) throw GameRequestException.invalid("Request body is required");
        saveService.checkpoint(gameId, request.expectedRevision());
    }

    /** 执行引擎中立动作并记录成功提交的权威版本。
     * @param gameId 游戏存档标识
     * @param request 动作与预期修订号
     */
    @PostMapping("/{gameId}/actions")
    public GameInstanceResponse action(@PathVariable String gameId, @RequestBody GameActionRequest request) {
        MappedGameAction mapped = actionMapper.map(gameId, request);
        GameInstanceResponse response;
        if (mapped.intent() == null) {
            GameInstance<?> instance = actionService.applyWorldAction(gameId, request.expectedRevision(), mapped.worldAction());
            response = GameInstanceResponse.from(instance, List.of(), actionService.actionChoices(instance));
        } else {
            GameActionService.AppliedAction applied = actionService.applyIntent(gameId, request.expectedRevision(), mapped.intent());
            response = GameInstanceResponse.from(applied.instance(), applied.events(), actionService.actionChoices(applied.instance()));
        }
        DiagnosticLog.actionCommitted(new DiagnosticLog.Action(gameId, response.rulesetId(), request.type(),
                request.expectedRevision(), response.revision()));
        return response;
    }

    /** 加载存档及可从当前状态执行的动作。
     * @param gameId 游戏存档标识
     */
    @GetMapping("/{gameId}")
    public GameInstanceResponse get(@PathVariable String gameId) {
        return playResponse(saveService.loadPlayState(gameId));
    }

    /** 将指定的玩家文字回合回溯到提交前，并返回可直接更新游玩页的数据。
     * @param gameId 游戏存档标识
     * @param request 玩家确认的回合标识与预期修订号
     */
    @PostMapping("/{gameId}/rewind")
    public RewindResponse rewind(@PathVariable String gameId, @RequestBody RewindRequest request) {
        if (request == null || request.turnId() == null || request.expectedRevision() == null || request.expectedRevision() < 0) {
            throw GameRequestException.invalid("请选择有效的回合和存档版本。");
        }
        PlayState play = saveService.rewind(gameId, request.expectedRevision(), request.turnId());
        return new RewindResponse(playResponse(play), play.history().lastRewind().text());
    }

    /** 将读取或恢复后的权威状态和历史组合为前端响应。
     * @param play 同一读写操作取得的游玩状态
     */
    private GameInstanceResponse playResponse(PlayState play) {
        return GameInstanceResponse.from(play.instance(), List.of(), actionService.actionChoices(play.instance()), play.history());
    }

    /** 玩家确认的回溯目标。
     * @param turnId 要编辑或重选的回合标识
     * @param expectedRevision 确认时的当前存档修订号
     */
    public record RewindRequest(UUID turnId, Long expectedRevision) {}

    /** 回溯提交后的状态及待编辑原文。
     * @param game 已恢复的游戏及截断后的历史
     * @param playerInput 待回填的玩家原文，仅选项回合为空字符串
     */
    public record RewindResponse(GameInstanceResponse game, String playerInput) {}

    /** 返回全部存档的轻量元数据，避免列表页加载完整引擎状态。 */
    @GetMapping
    public List<SaveMetadata> list() {
        return saveService.list().stream().map(save -> {
            String updatedAt = save.updatedAt() == null ? "" : save.updatedAt().toString();
            return new SaveMetadata(save.gameId(), save.worldId(), save.engineId(), save.day(),
                    save.revision(), updatedAt, save.loadable());
        }).toList();
    }

    /** 只读预览当前时间线，不加载引擎或生成行动选项。
     * @param gameId 列表中选定的存档标识
     */
    @GetMapping("/{gameId}/context")
    public List<ContextEntry> recentContext(@PathVariable String gameId) {
        return saveService.recentContext(gameId);
    }

    /** 按游戏标识永久删除存档，重复删除返回相同的成功状态。
     * @param gameId 游戏存档标识
     */
    @DeleteMapping("/{gameId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String gameId) {
        saveService.delete(gameId);
    }

    @GetMapping("/{gameId}/save")
    public WorldInitializationResponse load(@PathVariable String gameId) {
        GameInstance<?> instance = saveService.load(gameId);
        return WorldInitializationResponse.from(instance.worldState());
    }

    /** 存档列表所需的稳定元数据。
     * @param gameId 游戏存档标识
     * @param worldId 世界标识，无法辨认时为空
     * @param engineId 引擎标识，纯叙事或不可读时为空
     * @param day 游戏天数，不可读时为空
     * @param revision 存档修订号，不可读时为空
     * @param updatedAt 最后写入时间，未知时为空字符串
     * @param loadable 是否允许玩家加载该存档
     */
    public record SaveMetadata(String gameId, String worldId, String engineId, Long day, Long revision,
                               String updatedAt, boolean loadable) {}
}
