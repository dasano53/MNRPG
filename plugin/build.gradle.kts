dependencies {
    "compileOnly"("io.papermc.paper:paper-api:26.3.build.277-stable")
    // 스킬 이펙트 모델 재생 (서버에 BetterModel 이 있을 때만 사용)
    "compileOnly"(files("libs/bettermodel-3.8.0-paper.jar"))
    "implementation"(project(":core"))
}

tasks.named<ProcessResources>("processResources") {
    inputs.property("version", project.version)
    filesMatching("plugin.yml") { expand("version" to project.version) }
}

// core 클래스를 플러그인 jar 하나에 같이 넣는다
tasks.named<Jar>("jar") {
    archiveFileName = "JHRPG.jar"
    dependsOn(":core:jar")
    from(project(":core").layout.buildDirectory.dir("classes/java/main"))
}

// gradlew deploy : 빌드 후 server/plugins 에 복사
tasks.register<Copy>("deploy") {
    dependsOn("jar")
    from(tasks.named<Jar>("jar"))
    into(rootProject.layout.projectDirectory.dir("server/plugins"))
}
