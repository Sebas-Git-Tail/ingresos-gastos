find_package(Qt6 REQUIRED COMPONENTS Test)

function(ig_test nombre biblioteca)
    add_executable(${nombre} ${nombre}.cpp)
    target_link_libraries(${nombre} PRIVATE ${biblioteca} Qt6::Test)
    add_test(NAME ${nombre} COMMAND ${nombre})
    set_tests_properties(${nombre} PROPERTIES ENVIRONMENT "QT_QPA_PLATFORM=offscreen")
endfunction()

# Núcleo (el celular tiene su par en Kotlin, con sus pruebas en movil-android/)
ig_test(tst_dinero igcore)
ig_test(tst_csv igcore)
ig_test(tst_db igcore)
ig_test(tst_sinc igcore)

ig_test(tst_graficos igescritorio)
ig_test(tst_ventana igescritorio)
