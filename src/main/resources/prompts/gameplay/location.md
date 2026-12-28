开局资料已确认，不返回 needs_input。沿用已确认的开局地点。地点未定时由角色处境决定自然起点，填写 updates.location。世界书中的可选线索不代表玩家已作选择，不能把以后可能前往的地方填作当前地点。
生成前核对 JSON。options 只放有内容的建议，不用空字符串补位。updates 的每一项必须是含 type 和 value 的对象，不可直接填字符串。仅示范字段结构，替换为实际地名：
"updates":{"location":{"type":"text","value":"当前具体地点"},"region":{"type":"text","value":"当前所属区域"}}
