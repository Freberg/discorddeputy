package com.freberg.discorddeputy;

import com.freberg.discorddeputy.api.DiscordNotification;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.awt.Color;

@Component
public class DiscordNotifier {

    private static final Logger log = LoggerFactory.getLogger(DiscordNotifier.class);

    private final String token;
    private volatile JDA jda;

    public DiscordNotifier(@Value("${discord.token:}") String token) {
        this.token = (token != null && !token.isBlank()) ? token : System.getenv("DISCORD_TOKEN");
    }

    @PostConstruct
    public void init() throws InterruptedException {
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("DISCORD_TOKEN (or discord.token) must be set");
        }

        jda = JDABuilder.createDefault(token)
                .build()
                .awaitReady();

        log.info("Logged in as {}", jda.getSelfUser().getName());
    }

    @PreDestroy
    public void shutdown() {
        if (jda != null) {
            log.info("Shutting down JDA client...");
            jda.shutdown();
        }
    }

    public void onNewNotification(DiscordNotification notification) {
        MessageEmbed embed = toMessageEmbed(notification);
        dispatchEmbed(embed);
    }

    private void dispatchEmbed(MessageEmbed embed) {
        if (jda == null) {
            log.warn("JDA is not initialized; skipping notification");
            return;
        }

        for (var guild : jda.getGuilds()) {
            for (TextChannel channel : guild.getTextChannels()) {
                if (channel.canTalk()) {
                    channel.sendMessageEmbeds(embed).queue(
                            null,
                            error -> log.error(
                                    "Failed to send notification to guild \"{}\" ({}) channel \"{}\" ({})",
                                    guild.getName(),
                                    guild.getId(),
                                    channel.getName(),
                                    channel.getId(),
                                    error
                            )
                    );
                }
            }
        }
    }

    private static MessageEmbed toMessageEmbed(DiscordNotification notification) {
        EmbedBuilder builder = new EmbedBuilder()
                .setTitle(notification.getTitle())
                .setColor(Color.BLACK);

        if (notification.getUrl() != null && !notification.getUrl().isBlank()) {
            builder.setUrl(notification.getUrl());
        }

        if (notification.getTimestamp() != null) {
            builder.setTimestamp(notification.getTimestamp());
        }

        if (notification.getDescriptionHeader() != null) {
            builder.addField(notification.getDescriptionHeader(), notification.getDescription(), false);
        } else {
            builder.setDescription(notification.getDescription());
        }

        if (notification.getImageUrl() != null && !notification.getImageUrl().isBlank()) {
            builder.setImage(notification.getImageUrl());
        }

        return builder.build();
    }
}