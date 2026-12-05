// comun-android: lo que comparten las apps de Android en Kotlin (sincronización con la PC, informes de
// fallas, novedades, actualizador y piezas de la interfaz). Cada app lo trae con git subtree en
// comun-android/ y lo suma con includeBuild("comun-android"). Se puede compilar y probar solo.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "comun-android"
