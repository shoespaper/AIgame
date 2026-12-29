package com.gameneko.aigame.narrative;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.CreationProgress;
import com.gameneko.aigame.application.GameInitializationSchemaService.Setup;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.application.port.ModelJsonProvider;
import com.gameneko.aigame.content.WorldbookDefinition;
import com.gameneko.aigame.engine.GameEngineRuntime;
import com.gameneko.aigame.engine.GameState;
import com.gameneko.aigame.logging.DiagnosticLog;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.function.Consumer;

/** 按选定引擎的协议请求 GM 建角，校验通过后交给开场流程复用。 */
@Component
public final class CharacterProposalModel {
    private static final String STAGE = "character_proposal";
    private static final int LIMIT = 3;
    private final ModelJsonProvider model;
    private final ObjectMapper mapper;

    /** 复用统一模型入口。@param model JSON 模型端口 @param mapper 输入编码器 */
    public CharacterProposalModel(ModelJsonProvider model, ObjectMapper mapper) {
        this.model = model;
        this.mapper = mapper;
    }

    /** 在首次成功后立即结束，失败时保持原资料不变。
     * @param world 本局世界正文与玩法 @param setup 校验后的角色资料
     * @param engine 本局引擎 @param progress 创建进度接收器 @param <S> 引擎状态类型 */
    public <S extends GameState> S create(WorldbookDefinition world, Setup setup, GameEngineRuntime<S, ?> engine,
                                          Consumer<CreationProgress> progress) {
        String input = mapper.valueToTree(Map.of("world", world, "character", setup.character(),
                "config", setup.engineConfig())).toString();
        String protocol = engine.initializationInstruction();
        String correction = "";
        for (int attempt = 1; attempt <= LIMIT; attempt++) {
            progress.accept(new CreationProgress(STAGE, attempt, LIMIT, false, "正在根据角色背景生成初始能力与装备"));
            JsonNode proposal;
            try {
                proposal = model.completeJsonOnce(STAGE, protocol + correction, input);
            } catch (NarrativeProviderException error) {
                if (!error.canRegenerate()) throw error;
                correction = "\n" + error.regenerationHint() + "请依据原资料重新生成。";
                continue;
            }
            try {
                S state = engine.initialize(setup.character(), setup.engineConfig(), proposal);
                DiagnosticLog.modelValidation(STAGE, "valid", "accepted", "proposal", null, null);
                return state;
            } catch (IllegalArgumentException invalid) {
                correction = "\n上次校验失败：" + invalid.getMessage() + "。仅修正违规项，完整重发，不得改变角色背景或扩大能力。";
                DiagnosticLog.modelValidation(STAGE, "invalid", "invalid_proposal", "proposal", null, null);
            }
        }
        throw new GameRequestException(GameRequestException.Code.CHARACTER_ATTEMPTS_EXHAUSTED,
                "未能生成符合规则的角色，资料已保留，请重试生成角色。");
    }
}
