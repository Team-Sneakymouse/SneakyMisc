package com.danidipp.sneakymisc;

import com.danidipp.sneakymisc.bannerpatterns.BannerPatternsBootstrapSupport;
import com.danidipp.sneakymisc.paintings.PaintingsBootstrapSupport;
import com.danidipp.sneakymisc.recipes.VanillaRecipesBootstrapSupport;
import com.danidipp.sneakymisc.worlddefinitions.WorldDefinitionsBootstrapSupport;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;

public final class SneakyMiscBootstrap implements PluginBootstrap {
    @Override
    public void bootstrap(final BootstrapContext context) {
        BannerPatternsBootstrapSupport.bootstrap(context);
        PaintingsBootstrapSupport.bootstrap(context);
        VanillaRecipesBootstrapSupport.bootstrap(context);
        WorldDefinitionsBootstrapSupport.bootstrap(context);
    }
}
