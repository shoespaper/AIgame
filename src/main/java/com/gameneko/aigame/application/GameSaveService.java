package com.gameneko.aigame.application;

import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.application.port.GameRepository.History;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.application.port.GameRepository.RewindReceipt;
import com.gameneko.aigame.application.port.GameRepository.SavedGame;
import com.gameneko.aigame.engine.GameInstance;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.List;
import java.util.UUID;

/** 保存、读取和删除权威游戏实例。 */
@Service
public final class GameSaveService {
    private final GameRepository repository;

    /** 创建游戏存档服务。
     * @param repository 游戏存档端口
     */
    public GameSaveService(GameRepository repository) {
        this.repository = repository;
    }

    /** 保存新建游戏及开场历史。
     * @param instance 新建的权威游戏实例
     * @param opening 已确认开场，直接建档时为空
     */
    public void saveOpening(GameInstance<?> instance, Narration opening) {
        repository.saveOpening(Objects.requireNonNull(instance, "instance"), opening);
    }

    /** 按客户端修订号保存权威快照。
     * @param gameId 游戏存档标识
     * @param expectedRevision 客户端观察到的修订号
     */
    public void checkpoint(String gameId, long expectedRevision) {
        synchronized (repository) {
            GameInstance<?> instance = load(gameId);
            GameRequestException.checkRevision(instance, expectedRevision, null);
            repository.checkpoint(instance);
        }
    }

    /** 按游戏标识读取存档。
     * @param gameId 游戏存档标识
     */
    public GameInstance<?> load(String gameId) {
        return repository.load(gameId).orElseThrow(() -> new GameRequestException(GameRequestException.Code.SAVE_NOT_FOUND, "Save not found: " + gameId));
    }

    /** 从同一次读取返回权威存档和当前历史。
     * @param gameId 游戏存档标识
     */
    public PlayState loadPlayState(String gameId) {
        synchronized (repository) {
            return new PlayState(load(gameId), repository.history(gameId));
        }
    }

    /** 核对期望修订号后恢复目标回合前的状态，允许重试刚提交的同一回溯。
     * @param gameId 游戏存档标识
     * @param expectedRevision 玩家在确认弹窗中看到的修订号
     * @param turnId 待回溯的文本或仅选项回合标识
     */
    public PlayState rewind(String gameId, long expectedRevision, UUID turnId) {
        synchronized (repository) {
            PlayState play = loadPlayState(gameId);
            GameInstance<?> current = play.instance();
            RewindReceipt last = play.history().lastRewind();
            if (last != null && last.revision() == current.revision() && last.revision() - 1 == expectedRevision
                    && last.turnId().equals(turnId)) return play;
            if (current.revision() != expectedRevision) {
                throw GameRequestException.action(GameRequestException.Code.REVISION_MISMATCH,
                        "存档已更新，请从最新历史中重新选择。", current, "rewind", expectedRevision);
            }
            GameInstance<?> restored = repository.rewind(current, turnId);
            return new PlayState(restored, repository.history(gameId));
        }
    }

    /** 组合来自同一次存档读取的实例与回合历史。
     * @param instance 当前权威实例
     * @param history 当前时间线的开场和回合
     */
    public record PlayState(GameInstance<?> instance, History history) {}

    /** 按时间倒序返回最近五轮记录，尚无回合时展示开场。
     * @param gameId 列表中选定的存档标识
     */
    public List<ContextEntry> recentContext(String gameId) {
        History history = repository.history(gameId);
        if (history.turns().isEmpty()) {
            Narration opening = history.opening();
            return opening == null ? List.of() : List.of(new ContextEntry(null, null, opening.narration(), opening.receiptOnly()));
        }
        return history.turns().reversed().stream().limit(5)
                .map(turn -> new ContextEntry(turn.input().id(), turn.input().text(),
                        turn.display().narration(), turn.display().receiptOnly()))
                .toList();
    }

    /** 仅供预览的玩家输入和已保存正文。
     * @param turnId 回合标识，开场为空
     * @param text 玩家原文或按钮文字，开场为空
     * @param narration 生效的正文或系统回执
     * @param receiptOnly 是否为系统回执
     */
    public record ContextEntry(UUID turnId, String text, String narration, boolean receiptOnly) {}

    /** 永久删除指定游戏存档。
     * @param gameId 游戏存档标识
     */
    public void delete(String gameId) { repository.delete(gameId); }

    /** 返回全部存档摘要及各自的可加载状态。 */
    public List<SavedGame> list() { return repository.list(); }
}
