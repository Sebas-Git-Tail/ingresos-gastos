# Servidor de sincronización de la PC (comun-qt, C++) con una base de juguete, manejado por la entrada
# estándar: lo usa la prueba cruzada de Kotlin (CruzadaTest) para comprobar que el celular habla
# exactamente el mismo protocolo que la PC.
#   cmake -S herramientas/servidor_sinc -B build/servidor_sinc -G Ninja -DCOMUN_QT=../comun-qt && cmake --build build/servidor_sinc
cmake_minimum_required(VERSION 3.21)
project(servidor_sinc LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(COMUN_QT "${CMAKE_CURRENT_SOURCE_DIR}/../../../comun-qt" CACHE PATH "Carpeta de comun-qt")
set(COMUN_SINC ON)
add_subdirectory(${COMUN_QT} comun)
find_package(Qt6 REQUIRED COMPONENTS Core Network)
add_executable(servidor_sinc main.cpp)
target_link_libraries(servidor_sinc PRIVATE comun_sinc Qt6::Core Qt6::Network)
