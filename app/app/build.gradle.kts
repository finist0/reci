import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "org.kostja.reci"
    compileSdk = 37

    defaultConfig {
        applicationId = "org.kostja.reci"
        minSdk = 28
        targetSdk = 37
        versionCode = 41
        versionName = "2.21"
        testInstrumentationRunner = "org.kostja.reci.ReciTestRunner"
        // A UI test that hangs fails with its stack instead of holding the whole run.
        testInstrumentationRunnerArguments["timeout_msec"] = "300000"
    }

    signingConfigs {
        // The release key is kept outside the repository: -Preci.signing=/path/keystore.properties
        // names a file with storeFile (relative to that file), storePassword, keyAlias and
        // keyPassword. Without it a release build is signed with the local debug key.
        val props = (findProperty("reci.signing") as String?)?.let(::File)
        if (props != null && props.exists()) {
            val p = Properties().apply { props.inputStream().use { load(it) } }
            create("release") {
                storeFile = props.parentFile.resolve(p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // A separate package, so the instrumented tests do not clash with the installed release.
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    // The learning tests run on the JVM with Robolectric and read the real dictionary from assets.
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The test APK carries the shared fixture of the winter themes (tests/winter-themes.json).
    sourceSets.getByName("androidTest").assets.srcDir(layout.buildDirectory.get().dir("fixtures").asFile)
    // Helpers that let the JVM and the device tests read streamed decks as lists.
    for (set in listOf("test", "androidTest")) sourceSets.getByName(set).kotlin.srcDir("src/testShared/java")
}

val copyFixtures = tasks.register<Copy>("copyFixtures") {
    from("../../tests/winter-themes.json", "../../tests/glass.json", "../../tests/glass-dim.json", "../../tests/settings-layout.json")
    from("../../tests/library-backup/sample.recibackup")
    from("../../tests/school-lists-wiktionary.json")
    from("../../tests/anki") { include("modern.apkg", "mixed-vocabulary.apkg", "pair.tsv", "new-words.json", "hostile.json", "redirects.json", "deep-json.apkg"); into("anki") }
    into(layout.buildDirectory.dir("fixtures"))
}
tasks.configureEach {
    if (name.startsWith("merge") && name.endsWith("AndroidTestAssets")) dependsOn(copyFixtures)
}

// The APK is named reci-release.apk / reci-debug.apk instead of app-*.apk.
base {
    archivesName.set("reci")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // The QR codes of "Поделиться приложением", made on the phone (Apache 2.0). The app uses only
    // its encoder; the tests read the codes back with its decoder.
    implementation("com.google.zxing:core:3.5.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.google.code.gson:gson:2.11.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
    // The search field is tried on the JVM too: a tap and an edit of the keyboard in one turn.
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    // The versions the instrumented tests use, not the older ones Compose testing names.
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("androidx.test:runner:1.7.0")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.test.espresso:espresso-core:3.7.0")

    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    // Compose testing pulls Espresso 3.5, which fails on API 34 and later.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Robolectric takes the Android framework from a jar it fetches from Maven Central at test time,
// once and with no retry: on CI one failed fetch failed every test class. Gradle fetches the jar
// with the other dependencies instead, into its cache, and the tests run offline. The jar follows
// the version of Robolectric (its table of SDKs) and the SDK of the tests, @Config(sdk = [35]).
val robolectricAndroid: Configuration by configurations.creating
dependencies {
    robolectricAndroid("org.robolectric:android-all-instrumented:15-robolectric-13954326-i7")
}
val robolectricJars = layout.buildDirectory.dir("robolectric-jars")
val copyRobolectricJars by tasks.registering(Copy::class) {
    from(robolectricAndroid)
    into(robolectricJars)
}
tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricJars)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricJars.get().asFile.absolutePath)
    // The tests load the real dictionary, and the default heap of 512 MB of a test JVM runs out.
    maxHeapSize = "2g"
}
