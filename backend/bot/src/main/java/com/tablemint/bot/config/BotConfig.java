package com.tablemint.bot.config;

import com.tablemint.bot.telegram.TableMintTelegramBot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.web.client.RestClient;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

import java.time.Clock;
import java.nio.charset.StandardCharsets;

@Configuration
public class BotConfig {

    private static final Logger log = LoggerFactory.getLogger(BotConfig.class);

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public MessageSource messageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        source.setFallbackToSystemLocale(false);
        return source;
    }

    @Bean
    public RestClient apiRestClient(BotProperties props) {
        return RestClient.builder()
                .baseUrl(props.getApiBaseUrl())
                .build();
    }

    @Bean
    public ApplicationRunner registerTelegramBot(BotProperties props, TableMintTelegramBot bot) {
        return args -> {
            if (!props.getTelegram().isEnabled()) {
                log.info("Telegram bot polling is disabled via configuration.");
                return;
            }
            String token = props.getTelegram().getToken();
            if (token == null || token.isBlank() || token.startsWith("your_") || token.startsWith("<")) {
                log.warn("TELEGRAM_BOT_TOKEN is not configured or still has a placeholder value. "
                        + "Set TELEGRAM_BOT_TOKEN in .env to start Telegram long polling.");
                return;
            }
            TelegramBotsApi botsApi = new TelegramBotsApi(DefaultBotSession.class);
            botsApi.registerBot(bot);
            log.info("TableMint Telegram bot registered and started long polling.");
        };
    }
}
