package studio.infernum.playtime.server;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class ServerConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    static final ModConfigSpec.ConfigValue<String> API_URL = BUILDER.comment(
                    "Dirección https de la API que recibe los datos de tiempo")
            .define("apiUrl", "");
    static final ModConfigSpec.ConfigValue<String> API_KEY =
            BUILDER.comment("Clave de la API. No compartas esta API").define("apiKey", "");
    static final ModConfigSpec.ConfigValue<String> EVENT_ID =
            BUILDER.comment("ID del evento (minúsculas, números y _)").define("eventId", "");

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ServerConfig() {}
}
