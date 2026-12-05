# La PC de verdad (Cuentas de nucleo/ y el servidor de sincronización de comun/) manejada por la entrada
# estándar: la usa la prueba cruzada de Kotlin (CruzadaTest) para comprobar que el celular en Kotlin guarda,
# calcula y sincroniza exactamente igual que la PC.
#   cmake -S herramientas/servidor_ig -B build/servidor_ig -G Ninja && cmake --build build/servidor_ig
cmake_minimum_required(VERSION 3.21)
project(servidor_ig LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_AUTOMOC ON)
set(RAIZ "${CMAKE_CURRENT_SOURCE_DIR}/../../..")
find_package(Qt6 REQUIRED COMPONENTS Core Gui Sql Network)
set(COMUN_SINC ON)
add_subdirectory(${RAIZ}/comun comun)
add_executable(servidor_ig main.cpp
    ${RAIZ}/nucleo/dinero.cpp ${RAIZ}/nucleo/csv.cpp ${RAIZ}/nucleo/reportes.cpp
    ${RAIZ}/nucleo/db.cpp ${RAIZ}/nucleo/db_operaciones.cpp ${RAIZ}/nucleo/db_importacion.cpp ${RAIZ}/nucleo/db_sinc.cpp
    ${RAIZ}/nucleo/sincronizacion.h)
target_include_directories(servidor_ig PRIVATE ${RAIZ}/nucleo)
target_link_libraries(servidor_ig PRIVATE comun_sinc Qt6::Core Qt6::Gui Qt6::Sql Qt6::Network)
