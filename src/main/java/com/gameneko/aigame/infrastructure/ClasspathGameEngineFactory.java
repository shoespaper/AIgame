package com.gameneko.aigame.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.gameneko.aigame.application.GameEngineFactory;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.content.WorldDefinition;
import com.gameneko.aigame.engine.GameEngineRuntime;
import com.gameneko.aigame.persistence.ConfirmedTemplateRegistry;
import com.gameneko.aigame.rulesets.ap.ApGameEngineRuntime;
import com.gameneko.aigame.rulesets.ap.ApTemplateContent;
import com.gameneko.aigame.rulesets.ap.ApTemplatePolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Locale;

/** 按全局模板开关和存档绑定创建引擎，关闭时统一使用引擎内置规则。 */
@Component
public final class ClasspathGameEngineFactory implements GameEngineFactory {
    private ConfirmedTemplateRegistry registry;
    private ApGameEngineRuntime builtInAp;
    @Value("${aigame.templates.enabled:false}")
    private boolean templatesEnabled;

    /** 装配不依赖世界模板登记目录的 AP 内置规则。
     * @param policy AP 内置规则目录
     */
    @Autowired
    void configureBuiltInRules(ApTemplatePolicy policy) {
        builtInAp = ApTemplateContent.builtIn(policy.defaults());
    }

    /** 仅在启用世界模板时装配登记目录。
     * @param templates 已注册的世界素材与引擎引用
     */
    @Autowired(required = false)
    void configureTemplates(ConfirmedTemplateRegistry templates) {
        registry = templates;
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
        if (!templatesEnabled || registry == null || gameId == null) {
            return builtInAp == null ? new ApGameEngineRuntime() : builtInAp;
        }
        JsonNode materials = registry.world(gameId);
        return materials.isMissingNode() ? builtInAp : ApTemplateContent.runtime(materials, registry.rules("ap"));
    }
}
