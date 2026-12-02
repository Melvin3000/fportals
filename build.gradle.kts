import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
	id("net.fabricmc.fabric-loom")
	`maven-publish`
	id("org.jetbrains.kotlin.jvm") version "2.4.21"
}

repositories {
	// Add repositories to retrieve artifacts from in here.
	// You should only use this when depending on other mods because
	// Loom adds the essential maven repositories to download Minecraft and libraries from automatically.
	// See https://docs.gradle.org/current/userguide/declaring_repositories.html
	// for more information about repositories.
}

loom {
	splitEnvironmentSourceSets()

	mods {
		register("fportals") {
			sourceSet(sourceSets.main.get())
			sourceSet(sourceSets.getByName("client"))
		}
	}
}

// Configuration for third-party libraries that get embedded into the fat jar
val bundled = configurations.create("bundled") {
	isCanBeConsumed = false
	isTransitive = true
}

dependencies {
	// To change the versions see the gradle.properties file
	minecraft("com.mojang:minecraft:${providers.gradleProperty("minecraft_version").get()}")
	implementation("net.fabricmc:fabric-loader:${providers.gradleProperty("loader_version").get()}")

	// Fabric API. This is technically optional, but you probably want it anyway.
	implementation("net.fabricmc.fabric-api:fabric-api:${providers.gradleProperty("fabric_api_version").get()}")
    implementation("net.fabricmc:fabric-language-kotlin:${providers.gradleProperty("fabric_kotlin_version").get()}")

	// SQLite JDBC driver: on the runtime classpath (for `runServer`/dev)
	// and embedded into the fat jar via the `bundled` configuration.
	implementation("org.xerial:sqlite-jdbc:3.54.1.0")
	bundled("org.xerial:sqlite-jdbc:3.54.1.0")
}

// Build a "fat" jar that embeds the bundled libraries (SQLite) and the
// Kotlin runtime, so the mod works as a single file in the mods/ folder.
tasks.register<Jar>("fatJar") {
	archiveClassifier.set("dev")
	duplicatesStrategy = DuplicatesStrategy.EXCLUDE
	dependsOn(tasks.jar)

	from(tasks.jar.map { zipTree(it.archiveFile.get()) })
	from(provider { bundled.files.map { zipTree(it) } })
	from(provider {
		configurations.getByName("runtimeClasspath")
			.files
			.filter { it.name.startsWith("kotlin-") ||
				it.name.startsWith("kotlinx-") ||
				it.name.startsWith("fabric-language-kotlin") ||
				it.name.startsWith("annotations-") }
			.map { zipTree(it) }
	}) {
		exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
	}
}

tasks.build {
	dependsOn(tasks.named("fatJar"))
}

tasks.processResources {
	val version = version
	inputs.property("version", version)

	filesMatching("fabric.mod.json") {
		expand("version" to version)
	}

	filesMatching("fportals.mixins.json") {
		expand()
	}
}

tasks.withType<JavaCompile>().configureEach {
	options.release = 25
}

kotlin {
	compilerOptions {
		jvmTarget = JvmTarget.JVM_25
	}
}

java {
	// Loom will automatically attach sourcesJar to a RemapSourcesJar task and to the "build" task
	// if it is present.
	// If you remove this line, sources will not be generated.
	withSourcesJar()

	sourceCompatibility = JavaVersion.VERSION_25
	targetCompatibility = JavaVersion.VERSION_25
}

tasks.jar {
	val projectName = project.name
	inputs.property("projectName", projectName)

	from("LICENSE") {
		rename { "${it}_$projectName" }
	}
}

// configure the maven publication
publishing {
	publications {
		register<MavenPublication>("mavenJava") {
			from(components["java"])
		}
	}

	// See https://docs.gradle.org/current/userguide/publishing_maven.html for information on how to set up publishing.
	repositories {
		// Add repositories to publish to here.
		// Notice: This block does NOT have the same function as the block in the top level.
		// The repositories here will be used for publishing your artifact, not for
		// retrieving dependencies.
	}
}
