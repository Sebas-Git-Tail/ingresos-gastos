import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// La versión es la del proyecto (CMakeLists.txt de la raíz): la PC y el celular salen siempre juntos.
// versionCode = mayor*10000 + menor*100 + parche (como en la versión Qt): Android solo instala encima si es mayor.
val versionProyecto: String = Regex("""project\(ingresos-gastos VERSION (\d+\.\d+\.\d+)""")
    .find(rootProject.file("../CMakeLists.txt").readText())!!.groupValues[1]
val (mayor, menor, parche) = versionProyecto.split(".").map { it.toInt() }

android {
    namespace = "ar.ingresosgastos.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "ar.ingresosgastos.app"
        minSdk = 30            // Android 11, como antes (los celulares de la familia tienen 15 y 16)
        targetSdk = 35
        versionCode = mayor * 10000 + menor * 100 + parche
        versionName = versionProyecto
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // bouncycastle y jspecify traen el mismo manifiesto OSGi (no se usa en Android)
        resources.excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
    }
    // NOVEDADES.md de la raíz va en assets/ (comun-android/soporte/Novedades lo lee de ahí)
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/novedades"))
    testOptions { unitTests.isReturnDefaultValues = true }
}

val copiarNovedades by tasks.registering(Copy::class) {
    from(rootProject.file("../NOVEDADES.md"))
    into(layout.buildDirectory.dir("generated/novedades"))
}
tasks.named("preBuild") { dependsOn(copiarNovedades) }

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation("com.sebastian:comun-android")
    implementation("androidx.compose.material:material-icons-extended")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // SQLite de verdad en las pruebas de la JVM (en el celular se usa el de Android)
    testImplementation("org.xerial:sqlite-jdbc:3.50.3.0")
}
