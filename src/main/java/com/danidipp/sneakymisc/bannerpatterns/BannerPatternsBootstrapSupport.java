package com.danidipp.sneakymisc.bannerpatterns;

import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.event.RegistryEvents;
import net.kyori.adventure.key.Key;

import java.util.List;

/**
 * Registers our custom banner patterns. A pattern's texture has the same id in the resource pack.
 * Banners and shields in the world refer to these ids, so never rename or remove one.
 */
public final class BannerPatternsBootstrapSupport {
    private static final List<Key> PATTERNS = List.of(Key.key("lom", "ankh"));

    private BannerPatternsBootstrapSupport() {}

    public static void bootstrap(BootstrapContext context) {
        context.getLifecycleManager().registerEventHandler(RegistryEvents.BANNER_PATTERN.compose(), event -> {
            for (Key pattern : PATTERNS) {
                try {
                    event.registry().register(RegistryKey.BANNER_PATTERN.typedKey(pattern),
                        builder -> builder.assetId(pattern).translationKey(""));
                } catch (IllegalStateException exception) {
                    // A datapack that still defines the pattern loads first and keeps working.
                    context.getLogger().warn("Banner pattern {} was not registered: {}", pattern.asString(), exception.getMessage());
                }
            }
        });
    }
}
