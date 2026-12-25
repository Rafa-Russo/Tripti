import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { id("org.jetbrains.kotlin.jvm") }

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

fun JavaExec.noComputador(classe: String) {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.russo.tripti.core.$classe")
    jvmArgs("-Djava.awt.headless=true", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8")
    maxHeapSize = "2g"
}

val testes by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Testa redução, JPEG, EXIF e fichas com fotos reais"
    noComputador("TestesKt")
}
tasks.named("check") { dependsOn(testes) }

tasks.register<JavaExec>("vitrine") {
    description = "Desenha slides de exemplo: --args=\"pasta-de-saida foto1 foto2 foto3\""
    noComputador("VitrineKt")
}
