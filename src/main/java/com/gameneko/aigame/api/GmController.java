package com.gameneko.aigame.api;

import com.gameneko.aigame.application.GmService;
import com.gameneko.aigame.application.GmService.Answer;
import com.gameneko.aigame.application.GmService.Overview;
import com.gameneko.aigame.application.GmService.Question;
import com.gameneko.aigame.application.port.GameRepository.Correction;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** 提供独立于剧情回合的问答、预览与确认接口。 */
@RestController
@RequestMapping("/api/games/{gameId}/gm")
public final class GmController {
    private final GmService service;

    /** 注入问答服务。@param service 负责咨询和复核的应用服务 */
    public GmController(GmService service) { this.service = service; }

    /** 查看本局约定和回执。@param gameId 游戏标识 */
    @GetMapping("/corrections")
    public Overview overview(@PathVariable String gameId) { return service.overview(gameId); }

    /** 提交询问。@param gameId 游戏标识 @param question 玩家问题和引用 */
    @PostMapping("/questions")
    public Answer ask(@PathVariable String gameId, @RequestBody Question question) {
        return service.ask(gameId, question);
    }

    /** 准备停用约定。@param gameId 游戏标识 @param id 约定标识 @param expectedRevision 当前版本 */
    @PostMapping("/rules/{id}/disable")
    public Correction disable(@PathVariable String gameId, @PathVariable UUID id, @RequestParam long expectedRevision) {
        return service.disable(gameId, expectedRevision, id);
    }

    /** 放弃未确认的预览。@param gameId 游戏标识 @param id 预览标识 */
    @DeleteMapping("/proposals/{id}")
    public void cancel(@PathVariable String gameId, @PathVariable UUID id) { service.cancel(gameId, id); }

    /** 按原预览标识提交或恢复回执。@param gameId 游戏标识 @param id 预览标识 @param expectedRevision 预览时版本 */
    @PostMapping("/proposals/{id}/confirm")
    public Correction confirm(@PathVariable String gameId, @PathVariable UUID id, @RequestParam long expectedRevision) {
        return service.confirm(gameId, expectedRevision, id);
    }
}
