plugins {
    id("org.springframework.boot") version "4.2.0"
    id("io.spring.dependency-management") version "1.1.7"

    kotlin("jvm") version "2.5.0"
    kotlin("plugin.spring") version "2.5.0"

    // Statisk kodeanalyse
    id("org.sonarqube") version "7.6.0.18749"
    id("jacoco")
    id("io.gitlab.arturbosch.detekt").version("1.23.8")

    // Soap
    id("com.github.bjornvester.wsdl2java") version "2.0.4"

    // Protobuf
    id("com.google.protobuf") version "0.10.1"
}

repositories {
    mavenCentral()
    maven {
        url = uri("https://maven.pkg.github.com/Mattilsynet/virtual-nats/")
        credentials {
            username = "token"
            password = System.getenv("READ_SOURCE_AND_PACKAGES")
        }
    }
}

val mockitoAgent = configurations.create("mockitoAgent")

java {
    sourceCompatibility = JavaVersion.VERSION_21
}

configurations.matching { it.name == "detekt" }.all {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin") {
            useVersion("2.0.21")
        }
    }
}

dependencyManagement {
    imports {
        mavenBom("org.springdoc:springdoc-openapi-bom:3.2.1")
    }
}

dependencies {

    // mattilsynet
    implementation(platform("no.mattilsynet.virtualnats:virtual-nats-bom:2026.06.23-12.08-423921d7d5d1"))

    implementation("no.mattilsynet.virtualnats:virtual-nats-core")
    implementation("no.mattilsynet.virtualnats:virtual-nats-spring")

    // spring boot
    implementation("org.springframework.boot:spring-boot-starter-webflux")

    // swagger
    implementation("org.springdoc:springdoc-openapi-starter-webflux-ui")

    // nats
    implementation("io.nats:jnats")

    // protobuf
    implementation("com.google.protobuf:protobuf-java")

    // gcp
    implementation(platform("com.google.cloud:spring-cloud-gcp-dependencies:9.0.0"))
    implementation("com.google.cloud:spring-cloud-gcp-starter-secretmanager")
    implementation("com.google.cloud:spring-cloud-gcp-starter-storage")

    // spring xml
    implementation("org.springframework.ws:spring-xml")

    // retry
    implementation("org.springframework.retry:spring-retry:2.0.13")
    implementation("org.springframework.boot:spring-boot-starter-aspectj") // kreves for AOP-proxy

    // jax
    implementation("com.sun.xml.ws:rt:4.0.5") {
        exclude(group = "com.sun.xml.bind")
    }
    implementation("org.glassfish.jaxb:jaxb-core:4.0.10")
    implementation("org.glassfish.jaxb:jaxb-runtime:4.0.10")

    // jetbrains
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json")

    // logging
    implementation("com.google.cloud:spring-cloud-gcp-starter-logging")

    // testing
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.mockito.kotlin:mockito-kotlin:6.4.0")
    mockitoAgent("org.mockito:mockito-core") { isTransitive = false }

    testImplementation("no.mattilsynet.virtualnats:virtual-nats-spring-test")
}

sonar {
    properties {
        property("sonar.projectKey", "Mattilsynet_ephyto-api")
        property("sonar.projectName", "ephyto-api")
        property("sonar.organization", "mattilsynet")
        property("sonar.host.url", "https://sonarcloud.io")
    }
}

// Denne kan fjernes når spring-cloud-gcp-dependencies:8.0.4 oppgraderes med ny protobuf
configurations.all {
    resolutionStrategy.eachDependency {
        if (requested.group == "com.google.protobuf" &&
            requested.name in listOf("protobuf-java", "protobuf-java-util", "protobuf-kotlin")
        ) {
            useVersion("4.36.2")
            because("Override libraries-bom strict constraint")
        }
    }
}

dependencyLocking {
    lockAllConfigurations()
}

tasks {

    bootJar {
        archiveFileName.set("app.jar")
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }

    named("build") {
        dependsOn(detekt)
    }

    withType<Test> {
        useJUnitPlatform()
    }

    test {
        jvmArgs("-javaagent:${mockitoAgent.asPath}")
        finalizedBy(jacocoTestReport)
    }

    jacocoTestReport {
        reports {
            xml.required.set(true)
            csv.required.set(false)
            dependsOn(test)
        }
    }

    kotlin {
        compilerOptions.jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
        compilerOptions.freeCompilerArgs = listOf("-Xjsr305=strict")
    }
}

val ephytoEnvironment = System.getenv("EPHYTO_ENVIRONMENT")
val wsdlPath = "ephyto/${if (ephytoEnvironment == "prod") "prod/ephyto.wsdl" else "uat/uat-ephyto.wsdl"}"

wsdl2java {
    cxfVersion.set("4.0.2")
    includes.set(
        listOf(
            wsdlPath
        )
    )
}

// Resolverer hvilken protobuf-java-versjon spring-cloud-gcp-dependencies faktisk krever,
// slik at protoc alltid genererer kode som matcher runtime-biblioteket.
val protobufVersionResolver: Configuration = configurations.create("protobufVersionResolver") {
    isCanBeConsumed = false
    extendsFrom(configurations.getByName("implementation"))
}

val resolvedProtobufVersion = provider {
    protobufVersionResolver.resolvedConfiguration.resolvedArtifacts
        .first { it.moduleVersion.id.name == "protobuf-java" }
        .moduleVersion.id.version
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:${resolvedProtobufVersion.get()}"
    }
}
