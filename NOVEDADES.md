# Novedades de Ingresos y Gastos

Lo que cambió en cada versión (la PC y el celular). La app lo muestra la primera vez que se abre una versión
nueva y siempre desde «Novedades» en el menú. Los cambios marcados [Sebastián] solo aparecen en sus equipos.

## 2.10.0 (27/12/2026)
- Nuevo: «Hoy podés gastar». Arriba, junto a los totales del mes, la app te dice cuánto podés gastar hoy para llegar a
  fin de mes. Si pusiste presupuestos en las categorías, la cuenta sale de ellos; si no, de lo que entró este mes.
- Ya descuenta los gastos fijos que todavía faltan. Y si hoy gastás algo, se resta de lo de hoy: a los otros días les
  sigue tocando lo mismo, salvo que te pases.
- Para ver de dónde sale la cuenta: en el celular tocá la tarjeta, y en la PC dejá el mouse encima.
- Nuevo: «Tu mes en cinco tarjetas». Cuando termina un mes, la app te ofrece un resumen: qué subió, qué bajó, el gasto
  más grande, el día más caro y cuánto quedó. Si no lo querés ver, se cierra con la ×.
- El resumen de cualquier mes que ya terminó está siempre: andá a ese mes con la flecha de arriba. En la PC está a la
  derecha de las pestañas; en el celular, debajo de los totales.
- [Sebastián] Cuentas::gastoDiario() y textosGastoDiario() en C++ y Kotlin, comparados día por día en CruzadaTest.
- [Sebastián] Cuentas::resumenMes() y textosResumenMes(), también cruzados. Sigue la cuenta que se mira. El último mes
  visto se guarda en cada equipo («resumen/visto»), no se sincroniza.
  No cambia la base ni la sincronización: la PC y el celular se pueden actualizar por separado.

## 2.9.0 (05/12/2026)
- Celular: la app es nueva por dentro. Se ve y se usa igual, con tus mismos movimientos, cuentas,
  presupuestos y gráficos, y sigue sincronizando con la PC como siempre: se actualiza encima sin perder nada.
- Celular: el teclado anda como en cualquier app: se abre al primer toque, no se come letras y la pantalla se
  acomoda sola para que se vea lo que escribís.
- Celular: la app ocupa muchísimo menos: el instalador baja de unos 67 MB a 4 MB.
- Solo cambia el celular: la PC sigue igual (se pueden actualizar por separado).
- [Sebastián] movil-android/: Kotlin + Compose, sin Qt. Núcleo y sincronización v2 en Kotlin (comun-android),
  misma base files/cuentas.db y mismo paquete y firma. La PC sigue en C++. publicar.sh compila el celular con
  movil-android/compilar-apk.sh (Gradle).

## 2.8.0 (26/11/2026)
- Transferencias entre cuentas: si tenés más de una cuenta (efectivo, banco, Mercado Pago…), con «Transferencia»
  (en el celular, «Transferir») pasás plata de una a otra. No cuenta como ingreso ni como gasto: solo cambia lo que
  hay en cada cuenta. Hay que actualizar la PC y el celular: con una versión vieja se ven como una salida y una
  entrada en «Transferencia entre cuentas».
- Celular: al borrar un movimiento ya no pregunta; aparece «Deshacer» por unos segundos, como en la PC.
- Celular: avisa «Cerca del presupuesto» cuando llegás al 80 %, como en la PC.
- Las tarjetas comparan con el mes anterior (o el año, o los mismos días): «+12 % que en octubre». En Totales, cada
  categoría dice cuánto subió o bajó.
- «Entre fechas…» en el período de arriba: mirás lo que quieras, por ejemplo del 1 al 15.
- Exportar CSV: además de lo que se ve, «Todo» o entre dos fechas.
- Copia automática: todos los días se guarda sola una copia de los datos (quedan las de los últimos 7 días).
- Etiquetas: escribí palabras con # en la descripción (por ejemplo «Pasajes #vacaciones»). Se pueden buscar y en
  Totales ves cuánto gastaste con cada una.
- El buscador entiende montos: «1000-5000», «>20000» o «super >10000».
- [Sebastián] Las copias diarias van en `respaldos/` al lado de cuentas.db (PC: ~/.local/share/ingresos-gastos/respaldos).
  Pruebas nuevas: ventana de sincronización y buscador por monto en tst_ventana, transferencias en tst_db/tst_sinc/tst_movil.

## 2.7.1 (25/11/2026)
- Celular: ahora necesita Android 11 o más nuevo, como las otras apps. No cambia nada más.

## 2.7.0 (21/11/2026)
- Novedades: la primera vez que abrís una versión nueva te cuenta qué cambió. Siempre están en el menú, en
  «Novedades».
- Si la app se cierra por una falla, manda un informe al servidor (sin tus montos ni tus movimientos) para que
  se pueda arreglar. También lo podés mandar a mano desde Novedades, con un comentario.

## 2.6.0 (18/11/2026)
- Modo claro y oscuro con un botón (se recuerda).

## 2.5.0 (18/11/2026)
- Los montos se ven en verde (ingresos) y rojo (gastos).

## 2.4.0 (18/11/2026)
- PC: la ventana se vuelve a abrir del mismo tamaño. Celular: puntito en las 3 rayitas cuando hay una versión
  nueva.

## 2.3.0 (17/11/2026)
- Interfaz nueva, igual en todas las apps.
- Al borrar un movimiento aparece «Deshacer» por unos segundos.
