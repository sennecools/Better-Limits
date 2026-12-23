package com.betterlimits.mc;

import com.betterlimits.core.Usage;
import com.betterlimits.core.Verdict;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.util.UUID;

/** What a player sees and hears about their limits. */
final class Feedback {
    private static final int QUIET_TICKS = 2 * 20;
    private static final String MENU_COMMAND = "/limits";

    private final Throttle hints = new Throttle(QUIET_TICKS);
    private final Throttle chats = new Throttle(QUIET_TICKS);
    private final Throttle denials = new Throttle(QUIET_TICKS);

    void placed(ServerPlayer player, Usage usage) {
        actionBar(player, usage);
    }

    void hint(ServerPlayer player, Usage usage, long now) {
        if (!denials.recent(player.getUUID(), now) && hints.tryAcquire(player.getUUID(), now)) {
            actionBar(player, usage);
        }
    }

    void denied(ServerPlayer player, Verdict verdict, long now) {
        denials.mark(player.getUUID(), now);
        player.displayClientMessage(Component.literal(headline(verdict)).withStyle(ChatFormatting.RED), true);
        player.playNotifySound(SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.BLOCKS, 1.0F, 0.6F);
        if (chats.tryAcquire(player.getUUID(), now)) {
            player.sendSystemMessage(chat(verdict));
        }
    }

    void forget(UUID player) {
        hints.forget(player);
        chats.forget(player);
        denials.forget(player);
    }

    /** The action bar line of a denial. */
    static String headline(Verdict verdict) {
        return switch (verdict.outcome()) {
            case PLAYER_LIMIT, TEAM_LIMIT -> "Limit reached - " + verdict.usage().text();
            case CLAIM_REQUIRED -> "Not in your team's claim";
            case CLAIM_UNAVAILABLE -> "Claims unavailable";
            case ALLOWED, FAKE_PLAYER, NO_OWNER -> throw notAPlayersDenial(verdict);
        };
    }

    /** The chat message of a denial; only a cap denial links to the menu with the placed blocks. */
    static Component chat(Verdict verdict) {
        MutableComponent message = Component.literal(reason(verdict)).withStyle(ChatFormatting.RED);
        return verdict.usage() == null ? message : message.append(" ").append(menuLink());
    }

    static String reason(Verdict verdict) {
        return switch (verdict.outcome()) {
            case PLAYER_LIMIT -> {
                Usage usage = verdict.usage();
                yield capReason("You reached your own limit for ", usage, usage.player(), usage.group().perPlayer());
            }
            case TEAM_LIMIT -> {
                Usage usage = verdict.usage();
                yield capReason("Your team reached its limit for ", usage, usage.team(), usage.group().perTeam());
            }
            case CLAIM_REQUIRED -> "This block can only be placed in chunks claimed by your own team.";
            case CLAIM_UNAVAILABLE -> "This block cannot be placed right now because claims cannot be checked.";
            case ALLOWED, FAKE_PLAYER, NO_OWNER -> throw notAPlayersDenial(verdict);
        };
    }

    private static String capReason(String reached, Usage usage, int count, int cap) {
        String name = usage.group().name();
        return cap == 0 ? name + " cannot be placed on this server." : reached + name + " (" + count + "/" + cap + ").";
    }

    private static IllegalArgumentException notAPlayersDenial(Verdict verdict) {
        return new IllegalArgumentException("Not a player's denial: " + verdict.outcome());
    }

    private static Component menuLink() {
        return Component.literal("[" + MENU_COMMAND + "]").withStyle(style -> style
                .withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, MENU_COMMAND))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.literal("Show your placed blocks"))));
    }

    private static void actionBar(ServerPlayer player, Usage usage) {
        ChatFormatting colour = switch (usage.level()) {
            case OK -> ChatFormatting.GREEN;
            case WARN -> ChatFormatting.YELLOW;
            case FULL -> ChatFormatting.RED;
        };
        player.displayClientMessage(Component.literal(usage.text()).withStyle(colour), true);
    }
}
