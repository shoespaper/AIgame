package com.gameneko.aigame.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.application.PlayerSpace;
import com.gameneko.aigame.application.port.GamePersistenceException;
import com.gameneko.aigame.application.port.WorldbookRepository;
import com.gameneko.aigame.content.WorldbookDefinition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;

/** 在共享库内按账号隔离自定义世界书。 */
@Component
@ConditionalOnProperty(name = "aigame.mode", havingValue = "SHARED")
public final class JdbcWorldbookRepository implements WorldbookRepository {
    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    /** 装配共享世界书仓库。
     * @param jdbc 共享数据库客户端
     * @param mapper 世界书编解码器
     */
    public JdbcWorldbookRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** 返回当前账号可编辑的世界书标识。 */
    @Override
    public List<String> available() {
        return jdbc.sql("SELECT book_id FROM player_worldbook WHERE user_id=? ORDER BY book_id")
                .param(PlayerSpace.ownerId()).query(String.class).list();
    }

    /** 检查标识，避免数据库比较时忽略尾部空格。
     * @param id 自定义世界书标识
     */
    private static String checked(String id) {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,255}")) throw GameRequestException.invalid("无效的世界书标识。");
        return id;
    }

    /** 读取当前账号的文档。
     * @param id 世界书标识
     */
    @Override
    public JsonNode readDocument(String id) {
        String json = jdbc.sql("SELECT document FROM player_worldbook WHERE user_id=? AND book_id=?")
                .params(PlayerSpace.ownerId(), checked(id)).query(String.class).optional().orElse(null);
        try {
            return json == null ? null : mapper.readTree(json);
        } catch (JsonProcessingException failure) {
            throw new GamePersistenceException("无法读取世界书", failure, "worldbook", id, "read", "parse_json");
        }
    }

    /** 创建世界书。
     * @param worldbook 新世界书
     */
    @Override
    public void save(WorldbookDefinition worldbook) { save(worldbook, false); }

    /** 分开创建与更新，编辑时不重新创建已删除的书。
     * @param worldbook 已通过业务校验的内容
     * @param overwrite 是否只更新已有世界书
     */
    @Override
    public void save(WorldbookDefinition worldbook, boolean overwrite) {
        String owner = PlayerSpace.ownerId();
        String id = checked(worldbook.id());
        String json = WorldbookDocument.encode(mapper, worldbook, false).toString();
        if (overwrite) {
            requireBook(jdbc.sql("UPDATE player_worldbook SET document=? WHERE user_id=? AND book_id=?")
                    .params(json, owner, id).update());
            return;
        }
        try {
            jdbc.sql("INSERT INTO player_worldbook(user_id,book_id,document) VALUES (?,?,?)")
                    .params(owner, id, json).update();
        } catch (DuplicateKeyException duplicate) {
            throw new GameRequestException(GameRequestException.Code.CONTENT_ALREADY_EXISTS, "世界书标识已存在。");
        }
    }

    /** 删除当前玩家的世界书。
     * @param id 世界书标识
     */
    @Override
    public void delete(String id) {
        requireBook(jdbc.sql("DELETE FROM player_worldbook WHERE user_id=? AND book_id=?")
                .params(PlayerSpace.ownerId(), checked(id)).update());
    }

    /** 未命中时不透露其他账号是否持有该书。
     * @param count 命中的记录数
     */
    private static void requireBook(int count) {
        if (count == 0) throw new GameRequestException(GameRequestException.Code.CONTENT_NOT_FOUND, "世界书不存在。");
    }
}
