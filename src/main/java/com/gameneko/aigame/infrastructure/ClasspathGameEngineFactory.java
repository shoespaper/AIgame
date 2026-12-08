package com.gameneko.aigame.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.gameneko.aigame.application.GameEngineFactory;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.content.WorldDefinition;
import com.gameneko.aigame.engine.GameEngineRuntime;
import com.gameneko.aigame.rulesets.ap.ApGameEngineRuntime;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import com.gameneko.aigame.persistence.ConfirmedTemplateRegistry;
import com.gameneko.aigame.rulesets.ap.ApTemplateContent;
import com.gameneko.aigame.rulesets.ap.ApTemplatePolicy;

import java.util.Locale;

/** 按存档已绑定的规则来源创建引擎。 */
@Component
public final class ClasspathGameEngineFactory implements GameEngineFactory {
    private ConfirmedTemplateRegistry registry;
    private ApGameEngineRuntime builtInAp;

    /** 装配确认目录以及供无世界模板存档使用的 AP 规则。
     * @param templates 已注册模板
     * @param policy AP 内置规则目录
     */
    @Autowired
    void configureTemplates(ConfirmedTemplateRegistry templates, ApTemplatePolicy policy) {
        registry = templates;
        builtInAp = ApTemplateContent.builtIn(policy.defaults());
    }

    /** 创建用于表单及初始化配置校验的引擎。
     * @param engineId 选中的引擎标识
     * @param world 世界书基础内容
     */
    @Override
    public GameEngineRuntime<?, ?> create(String engineId, WorldDefinition world) {
        return createForGame(engineId, world, null);
    }

    /** 读取当前游戏确认的素材后创建所选引擎。
     * @param engineId 玩家选择的引擎标识
     * @param world 世界书基础内容
     * @param gameId 已确认的游戏标识，加载表单及校验引擎配置期间为空
     */
    @Override
    public GameEngineRuntime<?, ?> createForGame(String engineId, WorldDefinition world, String gameId) {
        if (engineId == null || engineId.isBlank()) throw new GameRequestException(GameRequestException.Code.ENGINE_REQUIRED, "Game engine is not selected");
        if (!"ap".equals(engineId.trim().toLowerCase(Locale.ROOT))) {
            throw new GameRequestException(GameRequestException.Code.UNSUPPORTED_ENGINE, "Unsupported game engine: " + engineId);
        }
        if (registry == null || gameId == null) return new ApGameEngineRuntime();
        JsonNode materials = registry.world(gameId);
        return materials.isMissingNode() ? builtInAp : ApTemplateContent.runtime(materials, registry.rules("ap"));
    }
}
