package org.powernukkitx.network.proxy;

import io.netty.buffer.ByteBuf;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

class ProxyLinkReleaseTest {
    @Test
    void anEarlierWriteDoesNotConfirmTheFinalSave() {
        var link = mock(ProxyLink.class, CALLS_REAL_METHODS);
        var channel = new EmbeddedChannel(link);
        try {
            link.markSaved();
            boolean saved = link.saveForRelease(() -> {});
            link.finishRelease(channel, saved);

            assertFalse(channel.isActive());
            assertNull(channel.readOutbound());
        } finally {
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void aThrowingFinalSaveDoesNotSendAReleaseConfirmation() {
        var link = mock(ProxyLink.class, CALLS_REAL_METHODS);
        var channel = new EmbeddedChannel(link);
        try {
            assertThrows(IllegalStateException.class, () -> link.saveForRelease(() -> {
                link.markSaved();
                throw new IllegalStateException("Test write failure");
            }));
            link.finishRelease(channel, false);

            assertFalse(channel.isActive());
            assertNull(channel.readOutbound());
        } finally {
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void aCompletedFinalWriteSendsTheReleaseConfirmation() {
        var link = mock(ProxyLink.class, CALLS_REAL_METHODS);
        var channel = new EmbeddedChannel(link);
        try {
            boolean saved = link.saveForRelease(link::markSaved);
            link.finishRelease(channel, saved);

            ByteBuf confirmation = channel.readOutbound();
            assertNotNull(confirmation);
            try {
                assertEquals(1, confirmation.readableBytes());
                assertEquals(6, confirmation.readUnsignedByte());
            } finally {
                confirmation.release();
            }
            assertFalse(channel.isActive());
        } finally {
            channel.finishAndReleaseAll();
        }
    }
}
