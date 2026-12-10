plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
    id("com.google.devtools.ksp")
}

val gdxVersion = "1.14.2"
val gdxNatives by configurations.creating
val nativeArchitectures = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val nativeOutput = layout.buildDirectory.dir("generated/gdxJni")
val unpackGdxNatives by tasks.registering {
    inputs.files(gdxNatives)
    outputs.dir(nativeOutput)
    doLast {
        val output = nativeOutput.get().asFile
        output.deleteRecursively()
        for (jar in gdxNatives.files) {
            val abi = nativeArchitectures.single { jar.name.endsWith("natives-$it.jar") }
            copy {
                from(zipTree(jar))
                include("*.so")
                into(output.resolve(abi))
            }
        }
    }
}

android {
    namespace = "studio.touchline.football"
    compileSdk = 36
    defaultConfig {
        applicationId = "studio.touchline.football"
        minSdk = 26
        targetSdk = 36
        versionCode = 8
        versionName = "0.4.0"
        ndk { abiFilters += nativeArchitectures }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].jniLibs.srcDir(nativeOutput)
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}
tasks.named("preBuild") { dependsOn(unpackGdxNatives) }
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.room:room-runtime:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")
    implementation("com.google.android.gms:play-services-nearby:19.3.0")
    implementation("com.badlogicgames.gdx:gdx:$gdxVersion")
    implementation("com.badlogicgames.gdx:gdx-backend-android:$gdxVersion")
    for (abi in nativeArchitectures) {
        gdxNatives("com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-$abi")
    }
}
