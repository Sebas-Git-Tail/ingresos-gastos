// Ingresos y Gastos para Android, en Kotlin (desde la 3.0.0; antes era Qt/QML con el núcleo C++).
// La PC sigue en C++ (escritorio/ y nucleo/): esta app habla el mismo protocolo de sincronización y abre la
// misma base (files/cuentas.db), así que se instala encima de la versión Qt sin perder nada.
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
rootProject.name = "ingresos-gastos-movil"
include(":app")
includeBuild("../comun-android")      // com.sebastian:comun-android (git subtree de comun-android)
