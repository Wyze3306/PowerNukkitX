package org.powernukkitx.network.security;

import org.powernukkitx.config.category.network.RateLimitSettings;
import com.google.common.util.concurrent.RateLimiter;

/**
 * Per-player inbound packet rate limiters.
 * <p>
 * One instance lives on {@link org.powernukkitx.PlayerHandle} for the lifetime of the player's session.
 * All limiters use {@link RateLimiter#tryAcquire()} (non-blocking)
 * <p>
 * A denied packet is dropped immediately rather than stalling the processing thread.
 */
public final class PacketRateLimiter {
    private final RateLimiter command;
    private final RateLimiter chat;
    private final RateLimiter formResponse;
    private final RateLimiter movement;
    private final RateLimiter worldInteraction;

    public PacketRateLimiter(RateLimitSettings settings) {
        this.command = RateLimiter.create(settings.maxCommandsPerSecondPerPlayer());
        this.chat = RateLimiter.create(settings.maxChatPerSecondPerPlayer());
        this.formResponse = RateLimiter.create(settings.maxFormResponsesPerSecondPerPlayer());
        this.movement = RateLimiter.create(settings.maxMovementPacketsPerSecondPerPlayer());
        final int worldInteraction = settings.maxWorldInteractionPacketsPerSecondPerPlayer();
        // Guava rejects a rate of zero, which here means no limit
        this.worldInteraction = RateLimiter.create(worldInteraction > 0 ? worldInteraction : Double.MAX_VALUE);
    }

    /** @return true if the command packet should be processed, false if it should be dropped. */
    public boolean tryCommand() {
        return command.tryAcquire();
    }

    /** @return true if the chat packet should be processed, false if it should be dropped. */
    public boolean tryChat() {
        return chat.tryAcquire();
    }

    /** @return true if the form response should be processed, false if it should be dropped. */
    public boolean tryFormResponse() {
        return formResponse.tryAcquire();
    }

    /** @return true if the movement packet should be processed, false if it should be dropped. */
    public boolean tryMovement() {
        return movement.tryAcquire();
    }

    /** @return true if a request that scans the level or reaches nearby players should be processed. */
    public boolean tryWorldInteraction() {
        return worldInteraction.tryAcquire();
    }
}
