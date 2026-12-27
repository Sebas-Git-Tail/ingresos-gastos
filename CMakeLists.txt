cmake_minimum_required(VERSION 3.20)
project(ingresos-gastos VERSION 2.10.0 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_AUTOMOC ON)
set(CMAKE_AUTOUIC ON)   # convierte los .ui de Qt Designer en código al compilar

# Acá se construye la versión de la PC. La del celular es la app en Kotlin de movil-android/ (Gradle).

find_package(Qt6 REQUIRED COMPONENTS Core Gui Sql Network)

# Código compartido (repo comun-qt, traído con git subtree a comun/): la sincronización cifrada
# PC ↔ celular, la misma que usa gestor-stock-cpp
set(COMUN_SINC ON)
# y comun/apps: actualizarse sola e instalar las otras apps, con la página «Apps» en Widgets
set(COMUN_APPS ON)
set(COMUN_APPS_WIDGETS ON)
add_subdirectory(comun)

# El núcleo lo comparten las dos versiones: base de datos, CSV, pesos, sincronización y el dibujo de los gráficos
add_library(igcore STATIC
    nucleo/modelos.h
    nucleo/dinero.h nucleo/dinero.cpp
    nucleo/csv.h nucleo/csv.cpp
    nucleo/db.h nucleo/db.cpp nucleo/db_interno.h nucleo/db_operaciones.cpp nucleo/db_importacion.cpp nucleo/db_sinc.cpp
    nucleo/sincronizacion.h
    nucleo/dibujo.h nucleo/dibujo.cpp
    nucleo/reportes.h nucleo/reportes.cpp
)
target_include_directories(igcore PUBLIC nucleo)
target_link_libraries(igcore PUBLIC Qt6::Core Qt6::Gui Qt6::Sql Qt6::Network comun_sinc)
target_compile_definitions(igcore PUBLIC IG_VERSION="${PROJECT_VERSION}")
if(NOT MSVC)
    target_compile_options(igcore PRIVATE -Wall -Wextra)
endif()

add_subdirectory(escritorio)

include(CTest)
if(BUILD_TESTING)
    add_subdirectory(tests)
endif()
