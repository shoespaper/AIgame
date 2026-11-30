package com.gameneko.aigame.engine;

import java.util.List;

/** 保存引擎动作的确认结果及请求的世界时间推进。
 * @param nextState 更新后的引擎状态
 * @param events 本次确认的引擎事件
 * @param timeAdvance 动作请求的时间推进方式
 * @param <S> 引擎拥有的状态类型
 */
public record EngineResolution<S extends GameState>(S nextState, List<ConfirmedEvent> events, TimeAdvance timeAdvance) {
    /** 指定由共用世界时钟执行的推进范围。 */
    public enum TimeAdvance { NONE, NEXT_PERIOD, NEXT_DAY }

    /** 创建不推进世界时间的动作结果。
     * @param nextState 更新后的引擎状态
     * @param events 本次确认的引擎事件
     */
    public EngineResolution(S nextState, List<ConfirmedEvent> events) {
        this(nextState, events, TimeAdvance.NONE);
    }

    /** 验证必要的引擎状态并复制确认事件。 */
    public EngineResolution {
        if (nextState == null) throw new IllegalArgumentException("Next engine state is required");
        events = events == null ? List.of() : List.copyOf(events);
    }
}
