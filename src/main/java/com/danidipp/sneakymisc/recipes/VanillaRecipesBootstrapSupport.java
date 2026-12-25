package com.danidipp.sneakymisc.recipes;

import com.danidipp.sneakymisc.GeneratedDatapack;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;

import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Blocks every vanilla recipe except the kinds in {@link #ALLOWED}, by generating a startup datapack that hides all
 * {@code minecraft:} recipes and carries copies of the allowed ones. The recipes are read from the running server's own
 * vanilla data and matched on their contents, so recipes Minecraft adds or renames need no new list.
 * Recipes that plugins register under their own namespace are not affected.
 */
public final class VanillaRecipesBootstrapSupport {
    private static final String RECIPE_FOLDER = "data/minecraft/recipe/";
    /** Hides matching files of every pack below this one, which includes the vanilla pack. */
    private static final String PACK_MCMETA = """
        {"pack":{"description":"SneakyMisc blocked vanilla recipes","min_format":[107,1],"max_format":[107,1]},\
        "filter":{"block":[{"namespace":"^minecraft$","path":"^recipe/"}]}}""";

    /** The vanilla recipes players can use, by what they do. */
    private static final Map<String, Predicate<JsonObject>> ALLOWED = new LinkedHashMap<>();
    static {
        ALLOWED.put("armor dyeing", type("crafting_dye"));
        ALLOWED.put("banner copying", type("crafting_special_bannerduplicate"));
        ALLOWED.put("book copying", type("crafting_special_bookcloning"));
        ALLOWED.put("firework rockets", type("crafting_special_firework_rocket"));
        ALLOWED.put("firework stars", type("crafting_special_firework_star"));
        ALLOWED.put("firework star fading", type("crafting_special_firework_star_fade"));
        ALLOWED.put("map copying", type("crafting_transmute").and(recipe -> result(recipe).equals("minecraft:filled_map")));
        ALLOWED.put("map extending", type("crafting_special_mapextending"));
        ALLOWED.put("shield decoration", type("crafting_special_shielddecoration"));
        ALLOWED.put("armor trimming", type("smithing_trim"));
        ALLOWED.put("armor trim template copying",
            type("crafting_shaped").and(recipe -> result(recipe).endsWith("_armor_trim_smithing_template")));
    }

    private VanillaRecipesBootstrapSupport() {}

    public static void bootstrap(BootstrapContext context) {
        Path packPath = context.getDataDirectory().resolve("generated-recipes.zip");
        context.getLifecycleManager().registerEventHandler(LifecycleEvents.DATAPACK_DISCOVERY, event -> {
            try {
                Map<String, String> vanilla = readVanillaRecipes();
                Selection selection = select(vanilla);
                for (String kind : selection.unmatched) {
                    context.getLogger().error("No vanilla recipe matches the allowed kind '{}'; Minecraft changed it, so players can't use it", kind);
                }
                GeneratedDatapack.write(packPath, PACK_MCMETA, selection.entries);
                // Not force-enabled, for the reason given in WorldDefinitionsBootstrapSupport; Paper enables it on first discovery.
                if (event.registrar().discoverPack(packPath, "recipes", options -> options.autoEnableOnServerStart(false)) == null) {
                    throw new IOException("Paper did not discover " + packPath);
                }
                context.getLogger().info("Allowed {} of {} vanilla recipes", selection.entries.size(), vanilla.size());
            } catch (Exception exception) {
                // Starting anyway would leave every vanilla recipe craftable.
                throw new IllegalStateException("Could not block vanilla recipes: " + exception.getMessage(), exception);
            }
        });
    }

    /** Package-visible so the choice of recipes can be checked without a running server. */
    static Selection select(Map<String, String> vanilla) {
        Map<String, String> entries = new TreeMap<>();
        List<String> unmatched = new ArrayList<>(ALLOWED.keySet());
        vanilla.forEach((path, contents) -> {
            JsonObject recipe = JsonParser.parseString(contents).getAsJsonObject();
            ALLOWED.forEach((kind, matches) -> {
                if (!matches.test(recipe)) return;
                entries.put(path, contents);
                unmatched.remove(kind);
            });
        });
        return new Selection(entries, unmatched);
    }

    /** Contents of the recipe files in the server jar, by path. No server API lists them this early in startup. */
    private static Map<String, String> readVanillaRecipes() throws IOException {
        URL root = Bukkit.class.getClassLoader().getResource("data/.mcassetsroot");
        if (root == null || !(root.openConnection() instanceof JarURLConnection connection)) {
            throw new IOException("Minecraft's data is not in a server jar: " + root);
        }
        connection.setUseCaches(false);
        Map<String, String> recipes = new TreeMap<>();
        try (JarFile jar = connection.getJarFile()) {
            for (JarEntry entry : (Iterable<JarEntry>) jar.stream()::iterator) {
                if (entry.getName().startsWith(RECIPE_FOLDER) && entry.getName().endsWith(".json")) {
                    recipes.put(entry.getName(), new String(jar.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        if (recipes.isEmpty()) throw new IOException("No recipes under " + RECIPE_FOLDER + " in " + root);
        return recipes;
    }

    private static Predicate<JsonObject> type(String type) {
        return recipe -> recipe.get("type").getAsString().equals("minecraft:" + type);
    }

    private static String result(JsonObject recipe) {
        JsonElement result = recipe.get("result");
        return result != null && result.isJsonObject() && result.getAsJsonObject().has("id")
            ? result.getAsJsonObject().get("id").getAsString() : "";
    }

    record Selection(Map<String, String> entries, List<String> unmatched) {}
}
