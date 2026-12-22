package org.powernukkitx.plugin;

import org.junit.jupiter.api.Test;
import org.powernukkitx.Server;
import org.powernukkitx.permission.Permissible;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class PluginManagerSubscriptionsTest {

    @Test
    void readsSubscriptionSnapshotsWhilePlayersJoinAndLeave() throws Exception {
        var manager = new PluginManager(null, null);
        String permission = Server.BROADCAST_CHANNEL_USERS;
        Set<Permissible> existing = new HashSet<>();
        for (int i = 0; i < 64; i++) {
            Permissible player = mock(Permissible.class);
            existing.add(player);
            manager.subscribeToPermission(permission, player);
            manager.subscribeToDefaultPerms(false, player);
        }

        Permissible joining = mock(Permissible.class);
        var start = new CyclicBarrier(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var writer = workers.submit(() -> {
                start.await();
                for (int i = 0; i < 20_000; i++) {
                    manager.subscribeToPermission(permission, joining);
                    manager.subscribeToDefaultPerms(false, joining);
                    manager.unsubscribeFromDefaultPerms(false, joining);
                    manager.unsubscribeFromPermission(permission, joining);
                }
                return null;
            });
            var reader = workers.submit(() -> {
                start.await();
                for (int i = 0; i < 2_000; i++) {
                    assertTrue(manager.getPermissionSubscriptions(permission).containsAll(existing));
                    assertTrue(manager.getDefaultPermSubscriptions(false).containsAll(existing));
                }
                return null;
            });
            writer.get(10, TimeUnit.SECONDS);
            reader.get(10, TimeUnit.SECONDS);
        }

        assertEquals(existing, manager.getPermissionSubscriptions(permission));
        assertEquals(existing, manager.getDefaultPermSubscriptions(false));
    }
}
