package com.gameneko.aigame.narrative.prompt;

/** 各业务阶段按失败类型选用的短纠错文案，具体原因和协议限制由调用方提供。 */
public final class CorrectionHints {
    /** 不创建文案实例。 */
    private CorrectionHints() {}

    public static final String WORLD_UPDATE = "上一份回复中的世界变更被拒绝。只修正原意涉及的字段，没有变更时返回空对象。具体拒绝原因：";
    public static final String INVALID = "上一次回复不符合协议。%s请只返回一个完整 JSON 对象，检查每个必填字段、参数类型，每个候选行动最多 %d 个字符（含标点）。";
    public static final String EMPTY = "上一次回复只有空白。请按本阶段要求返回完整 JSON。";
    public static final String TRUNCATED = "上一次回复没有完整结束。请缩短叙事和选项，并完整闭合 JSON 对象。";
    public static final String TRANSIENT = "上一次请求遭遇瞬时服务错误，未取得可用回复。请根据原请求重新生成完整答复。";
    public static final String CLARIFY = "本次未行动。只允许 disposition=needs_input、action=null、updates={}、不含 scene。解释限制并询问下一步，不能替玩家行动。";
    public static final String MISSING_ACTION = "仅在玩家明确要求执行且可以执行时提交对应动作。";
    public static final String REJECTED = "上一份回复的引擎动作被拒绝。核对原动作的参数约束和权威快照中已登记的目标标识。";
    public static final String DRAFT = "请返回含 draft 和 reply 的完整 JSON。";
    public static final String JUDGE = "请仅返回验收协议规定的 PASS 或 REVISE 对象。";
    public static final String CONSULTATION = "。仅修正结构或逐字引用，保留原意和目标。无法确定请澄清。";
    public static final String DRAFT_FIELDS = "请返回非空的 reply，以及 1 至 %d 字符的非空 Markdown 草案 draft。";
    public static final String TEMPLATE = "请按示例返回完整模板提案。";
    public static final String TEMPLATE_RETRY = "。请修正后重新返回完整提案。";
}
