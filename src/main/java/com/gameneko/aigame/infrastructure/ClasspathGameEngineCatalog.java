package com.gameneko.aigame.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.engine.GameEngineCatalog;
import com.gameneko.aigame.engine.GameEngineDescriptor;
import com.gameneko.aigame.rulesets.ap.ApTemplatePolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

/** 提供内置引擎的选择信息和模板注册策略。 */
@Component
public final class ClasspathGameEngineCatalog implements GameEngineCatalog {
    /** 装配 AP 模块提供的模板注册策略。
     * @param mapper 读取内置引擎规则的 JSON 编解码器
     */
    @Bean
    static ApTemplatePolicy apTemplatePolicy(ObjectMapper mapper) throws IOException {
        return new ApTemplatePolicy(mapper);
    }

    @Override
    public List<GameEngineDescriptor> available() { return List.of(descriptor()); }

    @Override
    public GameEngineDescriptor engine(String engineId) {
        if ("ap".equalsIgnoreCase(engineId)) return descriptor();
        throw new IllegalArgumentException("Unsupported game engine: " + engineId);
    }

    /** 返回 AP 的规则选择目录项。 */
    private static GameEngineDescriptor descriptor() {
        return new GameEngineDescriptor("ap", "baseline-1", "AP",
                "适合战斗冒险、生存挑战和角色成长。引擎结算回合战斗、技能、装备、物品、交易和委托。店铺生产与建设细节仍由 GM 叙述。");
    }
}
