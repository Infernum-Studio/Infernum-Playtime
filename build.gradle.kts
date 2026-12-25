plugins {
    `java-library`
    id("net.neoforged.moddev") version "2.0.151"
    id("com.diffplug.spotless") version "8.12.0"
}

val minecraftVersion: String = providers.gradleProperty("minecraft_version").get()
val minecraftVersionRange: String = providers.gradleProperty("minecraft_version_range").get()
val neoVersion: String = providers.gradleProperty("neo_version").get()
val neoVersionRange: String = providers.gradleProperty("neo_version_range").get()
val modId: String = providers.gradleProperty("mod_id").get()
val modVersion: String = providers.gradleProperty("mod_version").get()

version = modVersion
group = "studio.infernum"

base {
    archivesName.set("infernum-playtime-$minecraftVersion")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

neoForge {
    version = neoVersion

    val playtimeMod = mods.create(modId) {
        sourceSet(sourceSets.main.get())
    }

    runs {
        create("client") {
            client()
        }
        create("server") {
            server()
            programArgument("--nogui")
        }
    }

    unitTest {
        enable()
        testedMod.set(playtimeMod)
    }
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:6.1.1"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

val generateModMetadata = tasks.register<ProcessResources>("generateModMetadata") {
    val properties = mapOf(
        "mod_id" to modId,
        "mod_version" to modVersion,
        "minecraft_version_range" to minecraftVersionRange,
        "neo_version_range" to neoVersionRange,
    )
    inputs.properties(properties)
    expand(properties)
    from("src/main/templates")
    into(layout.buildDirectory.dir("generated/sources/modMetadata"))
}

sourceSets.main.get().resources.srcDir(generateModMetadata)
neoForge.ideSyncTask(generateModMetadata)

tasks.jar {
    from("LICENSE") {
        into("META-INF")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-processing", "-Xlint:-serial"))
}

spotless {
    java {
        target("src/*/java/**/*.java")
        importOrder()
        removeUnusedImports()
        palantirJavaFormat("2.85.0")
        endWithNewline()
    }
}
