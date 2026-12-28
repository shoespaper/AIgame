package com.gameneko.aigame.engine;

import java.util.List;

/** 新局选择。@param worldId 世界书标识 @param engineId 可空引擎标识 @param play 本局按主次选择的玩法，空时沿用世界 */
public record GameSelection(String worldId, String engineId, List<String> play) {
    /** 使用世界默认玩法。@param worldId 世界书标识 @param engineId 可空引擎标识 */
    public GameSelection(String worldId, String engineId) {
        this(worldId, engineId, List.of());
    }

    /** 固定表单会话中的选择。 */
    public GameSelection {
        play = play == null ? List.of() : List.copyOf(play);
        if (worldId == null || worldId.isBlank()) throw new IllegalArgumentException("World id is required");
        worldId = worldId.trim();
        engineId = engineId == null || engineId.isBlank() ? null : engineId.trim();
    }

    /** 是否启用规则引擎。 */
    public boolean hasEngine() { return engineId != null; }
}
