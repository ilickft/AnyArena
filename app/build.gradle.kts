import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.anyarena.kqxmpz"
    minSdk = 30
    targetSdk = 36
    versionCode = 3
    versionName = "1.0.2"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
    aidl = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

abstract class VerifyNoHardcodedUiColorsTask : org.gradle.api.DefaultTask() {
  @get:org.gradle.api.tasks.InputDirectory
  @get:org.gradle.api.tasks.Optional
  abstract val uiDir: org.gradle.api.file.DirectoryProperty

  @get:org.gradle.api.tasks.InputDirectory
  @get:org.gradle.api.tasks.Optional
  abstract val fontDir: org.gradle.api.file.DirectoryProperty

  @get:org.gradle.api.tasks.Internal
  abstract val rootProjectDir: org.gradle.api.file.DirectoryProperty

  @org.gradle.api.tasks.TaskAction
  fun verify() {
    // Delete any previously copied APK in root dir before any build
    rootProjectDir.orNull?.asFile?.let { rDir ->
      rDir.listFiles()?.forEach { file ->
        if (file.isFile && file.extension == "apk") {
          file.delete()
        }
      }
    }

    // Ensure only roboto.ttf exists in res/font
    fontDir.orNull?.asFile?.let { fDir ->
      if (fDir.exists()) {
        fDir.listFiles()?.forEach { file ->
          if (file.name != "roboto.ttf") {
            file.delete()
          }
        }
      }
    }

    val dir = uiDir.orNull?.asFile ?: return
    if (dir.exists()) {
      val colorViolations = mutableListOf<String>()
      val fontViolations = mutableListOf<String>()
      val gradientOrBorderViolations = mutableListOf<String>()
      val colorHexRegex = Regex("""Color\s*\(\s*0x[0-9A-Fa-f]+""")
      val rawHexStringRegex = Regex(""""#[0-9A-Fa-f]{6,8}"""")
      val colorResRegex = Regex("""colorResource\s*\(""")
      val forbiddenFontFamilyRegex = Regex("""FontFamily\s*\.\s*(Default|SansSerif|Monospace|Cursive)""")
      val fontCallRegex = Regex("""\bFont\s*\(\s*(R\.font|resId\s*=)""")
      val bannedStyleRegex = Regex("""\b(linearGradient|radialGradient|sweepGradient|accentBorder)\b""")

      dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { ktFile ->
        ktFile.readLines().forEachIndexed { idx, line ->
          val trimmed = line.trim()
          if (!trimmed.startsWith("//") && !trimmed.startsWith("*")) {
            if (ktFile.name != "ArenaTokens.kt") {
              if (colorHexRegex.containsMatchIn(line) || rawHexStringRegex.containsMatchIn(line) || colorResRegex.containsMatchIn(line)) {
                colorViolations.add("${ktFile.name}:${idx + 1} -> $trimmed")
              }
              if (fontCallRegex.containsMatchIn(line)) {
                fontViolations.add("${ktFile.name}:${idx + 1} (Font(...) outside ArenaTokens.kt) -> $trimmed")
              }
            }
            if (forbiddenFontFamilyRegex.containsMatchIn(line)) {
              fontViolations.add("${ktFile.name}:${idx + 1} (Forbidden system FontFamily) -> $trimmed")
            }
            if (bannedStyleRegex.containsMatchIn(line)) {
              gradientOrBorderViolations.add("${ktFile.name}:${idx + 1} (Banned gradient or accentBorder) -> $trimmed")
            }
          }
        }
      }
      if (colorViolations.isNotEmpty()) {
        throw org.gradle.api.GradleException("Hardcoded color literals found in UI package (violates rule 2.5):\n" + colorViolations.joinToString("\n"))
      }
      if (fontViolations.isNotEmpty()) {
        throw org.gradle.api.GradleException("Forbidden FontFamily or Font(...) usage found (violates Addendum 3B):\n" + fontViolations.joinToString("\n"))
      }
      if (gradientOrBorderViolations.isNotEmpty()) {
        throw org.gradle.api.GradleException("Banned gradient or accentBorder usage found (violates Addendum 5B):\n" + gradientOrBorderViolations.joinToString("\n"))
      }
    }
  }
}

abstract class CopyApkToRootDirTask : org.gradle.api.DefaultTask() {
  @get:org.gradle.api.tasks.Internal
  abstract val apkOutputsDir: org.gradle.api.file.DirectoryProperty

  @get:org.gradle.api.tasks.Internal
  abstract val rootProjectDir: org.gradle.api.file.DirectoryProperty

  @org.gradle.api.tasks.TaskAction
  fun copyApk() {
    val outDir = apkOutputsDir.orNull?.asFile ?: return
    val rootDirFile = rootProjectDir.orNull?.asFile ?: return
    if (!outDir.exists()) return
    outDir.walkTopDown()
      .filter { it.isFile && it.extension == "apk" }
      .forEach { builtApk ->
        val targetApk = rootDirFile.resolve(builtApk.name)
        builtApk.copyTo(targetApk, overwrite = true)
      }
  }
}

val verifyNoHardcodedUiColors = tasks.register<VerifyNoHardcodedUiColorsTask>("verifyNoHardcodedUiColors") {
  group = "verification"
  description = "Fails the build if UI code contains literal colors or forbidden font families, and cleans root APK before build."
  uiDir.set(layout.projectDirectory.dir("src/main/java/com/example/ui"))
  fontDir.set(layout.projectDirectory.dir("src/main/res/font"))
  rootProjectDir.set(rootProject.layout.projectDirectory)
}

val copyApkToRootDir = tasks.register<CopyApkToRootDirTask>("copyApkToRootDir") {
  group = "build"
  description = "Copies the newly built APK into the root project directory."
  apkOutputsDir.set(layout.buildDirectory.dir("outputs/apk"))
  rootProjectDir.set(rootProject.layout.projectDirectory)
}

tasks.named("preBuild") {
  dependsOn(verifyNoHardcodedUiColors)
}

tasks.configureEach {
  if (name == "assembleDebug" || name == "packageDebug" || name == "assembleRelease" || name == "packageRelease") {
    finalizedBy(copyApkToRootDir)
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.core.splashscreen)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // implementation(libs.firebase.firestore)
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
  implementation(libs.shizuku.api)
  implementation(libs.shizuku.provider)
  implementation(libs.hiddenapibypass)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}
