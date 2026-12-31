package com.gameneko.aigame;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;

/** 启动游戏服务。由共享模式配置创建数据源，单人模式无需安装数据库。 */
@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)
public class AIgameApplication {

    /** 启动 Spring 应用。
     * @param args 命令行配置参数
     */
    public static void main(String[] args) {
        SpringApplication.run(AIgameApplication.class, args);
    }

}
