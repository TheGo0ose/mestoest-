package com.tablemint.bot;

import com.tablemint.bot.config.BotProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(BotProperties.class)
public class TableMintBotApplication {

    public static void main(String[] args) {
        SpringApplication.run(TableMintBotApplication.class, args);
    }
}
