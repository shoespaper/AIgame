package com.gameneko.aigame.application;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** 在目标目录内原子替换图片功能的配置、索引及本地素材。 */
final class ImageStorageFiles {
    private ImageStorageFiles() {}

    /** 写入临时文件并一次发布完整内容。
     * @param target 稳定的目标文件路径
     * @param contents 已编码的完整文件内容
     */
    static void replace(Path target, byte[] contents) throws IOException {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".image-", ".tmp");
        try {
            Files.write(temporary, contents);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
