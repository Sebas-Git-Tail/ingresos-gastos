# Ingresos y Gastos — Linux (C++ / Qt6) y Android (Kotlin)

Ingresos, gastos y saldo de la cuenta en **pesos argentinos**, con categorías editables, gráficos
e importación/exportación a CSV. Inspirada en ExpenLess! (Android).

- **Linux** (Arch / KDE Plasma): Qt Widgets, pantallas hechas en Qt Designer.
- **Android**: la misma app con pantallas táctiles, en Kotlin + Compose (`movil-android/`).
- Las dos **se sincronizan** directo, PC ↔ celular, sin nube ni cuentas.

## Linux

### Construir y probar
```bash
sudo pacman -S cmake ninja qt6-base          # una sola vez
cmake -S . -B build -G Ninja
cmake --build build
QT_QPA_PLATFORM=offscreen ctest --test-dir build --output-on-failure    # pruebas
./build/escritorio/ingresos-gastos                                     # ejecutar
```

### Instalar como paquete de Arch
```bash
cd packaging && makepkg -si          # corre también las pruebas; para saltearlas: makepkg -si --nocheck
```
Queda en el menú de aplicaciones como **Ingresos y Gastos** (sección Oficina).
Al abrir la 2.0 por primera vez, la base de la 1.0 se actualiza sola (no se pierde nada).

## Android
Desde la 2.9.0 la app del celular es Kotlin + Compose, en `movil-android/` (la de Qt Quick está en
`~/Repo/Legacy/ingresos-gastos/codigo-movil-qt` del servidor). Necesita Java 17 y el SDK de Android en `~/Android/Sdk`.
```bash
movil-android/compilar-apk.sh      # pruebas JVM + APK firmado en Salida/
```
La clave está en `~/.android/ingresos-gastos.keystore` (contraseña en `~/.android/ingresos-gastos.clave`):
**guardá una copia de los dos archivos**, porque las actualizaciones tienen que firmarse con la misma clave.

## Sincronizar la PC y el celular
1. **PC**: ☰ → **Sincronizar con el celular…** → tildar *Permitir que el celular sincronice* → **Mostrar código**.
2. **Celular**: menú ☰ → **Sincronizar con la PC**. La PC aparece sola en la lista si están en el mismo Wi-Fi
   (si no, escribir la dirección que muestra la PC). Escribir el código de 6 números → **Emparejar**.

Listo: desde ahí se sincroniza **solo** al abrir la app en el celular y unos segundos después de cada cambio,
o a mano con el botón ⟳ de arriba. En la PC tiene que estar abierto Ingresos y Gastos (la opción queda activada).

- **Fuera de casa**: con Tailscale en la PC y en el celular funciona desde cualquier lado. Si el celular no
  encuentra la PC, escribir su dirección de Tailscale (la `100.x.x.x` que muestra la PC).
- **Si se cambia el mismo dato en los dos lados** antes de sincronizar, queda el cambio más nuevo.
  Lo borrado en un lado se borra en el otro. Si en un lado se borra una categoría mientras en el otro se cargaba
  un gasto en ella, la categoría vuelve (el gasto no se pierde).
- **Seguridad**: solo sincronizan los dispositivos emparejados. El código se usa una vez, vence a los 5 minutos y no
  viaja por la red: con él se hace un intercambio de claves (CPace), así que escuchando el Wi-Fi no se puede
  averiguar, y quien quiera adivinarlo tiene 5 intentos. De ahí sale una clave que guardan los dos y nunca viaja.
  Todo lo que se sincroniza va **cifrado** (XChaCha20-Poly1305). Igual no conviene abrir el puerto en el router.
- **Firewall**: Arch no trae uno activado. Si usás `ufw`: `sudo ufw allow 45454/tcp` y `sudo ufw allow 45455/udp`
  (el segundo es para que el celular encuentre la PC solo).
- Un celular emparejado se puede quitar en la PC (misma ventana). En el celular: *Olvidar esta PC*.
- Importar el mismo CSV (por ejemplo el de ExpenLess) en los dos lados no duplica nada al sincronizar.

## Qué hace
| Pedido | Cómo quedó |
|---|---|
| Ingresos y gastos | PC: botones **+ Ingreso** / **− Gasto** (o Ctrl+I / Ctrl+G), doble clic o Enter para editar, Supr para borrar, clic derecho → *Repetir con fecha de hoy*. Celular: botones abajo, tocar un movimiento para editarlo, mantener apretado para *Repetir* o *Eliminar* |
| Pesos argentinos | Todo se muestra como `$ 1.234,56`. Al escribir el monto vale `15430,50`, `15.430,50` o `15430`. Internamente se guardan **centavos enteros**: las sumas dan exactas, sin errores de redondeo |
| Categorías editables | ☰ → **Categorías**: agregar, renombrar, cambiar el color y eliminar. Se muestran siempre **por orden alfabético** (sin distinguir mayúsculas ni tildes; la ñ va después de la n): una categoría nueva o renombrada queda sola en su lugar. Al cargar un movimiento nuevo arranca elegida la primera que se creó (Supermercado / Sueldo), no la primera de la lista. Vienen cargadas: Supermercado, Transporte, Vestimenta, Internet, Teléfono, Servicios, Salud, Gastos Varios / Sueldo, Ingresos Varios. También se crea una nueva con **+** al cargar un movimiento. Para borrar una categoría con movimientos, pregunta a cuál pasarlos (nunca se pierden) |
| Saldo de la cuenta | Arriba: saldo inicial + todos los ingresos − todos los gastos hasta hoy. El saldo inicial se pone en ☰ → **Saldo inicial** |
| Totales por mes y por año | Tarjetas de ingresos, gastos y resultado del período elegido; pestaña **Totales** por mes (con el total del año), por categoría (con %) y por año |
| Gráfico de barras | Ingresos y gastos de cada mes del año (o de cada año, en la vista *Todo*). PC: al pasar el mouse muestra los números y un clic abre el mes. Celular: tocar un mes muestra sus números y *Ver mes* |
| Gráficos de torta | Gastos e ingresos por categoría, con leyenda: nombre, monto y %. Siempre las 7 más grandes; el resto en «Otros» |
| Exportar / importar CSV | ☰ → **Exportar CSV**: lo que se ve, **todo** o **entre dos fechas**; e **Importar CSV**. Antes de guardar muestra cuántos se agregan, cuántos ya estaban (**no duplica**) y qué categorías nuevas se crean. En el celular se elige el archivo con el selector de Android |
| Varias cuentas | ☰ → **Cuentas** (celular: Opciones → Cuentas): efectivo, banco, Mercado Pago… cada una con su saldo inicial. Cada movimiento va en una cuenta; con más de una, arriba se elige cuál mirar (o **Todas**): movimientos, tarjetas, gráficos, totales y saldo se ven de esa cuenta. La que ya estaba se llama **Principal** (se puede renombrar, no eliminar) y se queda con el saldo inicial de antes |
| Transferencias | Con más de una cuenta: botón **Transferencia** (PC, Ctrl+T) o **Transferir** (celular). Pasa plata de una cuenta a otra: **no** cuenta como ingreso ni gasto (ni en las tarjetas, ni en las tortas, ni en los presupuestos), solo cambia el saldo de cada cuenta. En la base son dos movimientos (salida y entrada) en dos categorías internas «Transferencia entre cuentas»; borrar o editar una mitad hace lo mismo con la otra. Se sincroniza como cualquier movimiento |
| Etiquetas | Palabras con **#** en la descripción (`Pasajes #vacaciones`). Se buscan como cualquier palabra y en **Totales** aparece cuánto se movió con cada una. No cambia la base |
| Presupuestos | ☰ → **Categorías** → **Presupuesto…** (celular: tocar la categoría → Presupuesto por mes): cuánto pensás gastar por mes. Arriba aparece «Te pasaste del presupuesto…» o «Cerca del presupuesto» desde el 80 % (en la PC y en el celular) |
| Hoy podés gastar | Tarjeta al lado de los totales (celular: debajo; al tocarla muestra la cuenta). Con presupuestos: lo que queda de ellos menos los fijos que faltan en esas categorías, dividido por los días que quedan. Sin presupuestos: lo que entró este mes hasta hoy menos todos los gastos. Es de todas las cuentas y solo se ve si el período incluye hoy |
| Tu mes en cinco tarjetas | De un mes que ya terminó y tuvo gastos, contra el anterior: la categoría que más subió y la que más bajó (en pesos), el gasto más grande, el día más caro y lo que quedó. Está siempre en los meses cerrados (PC: a la derecha de las pestañas; celular: debajo de los totales). Mirando hoy se ofrece el del mes que acaba de cerrar, hasta verlo o cerrarlo con la ×. Sigue la cuenta que se mira |
| Movimientos fijos | ☰ → **Movimientos fijos** (sueldo, alquiler, internet…): se cargan **solos** el día elegido de cada mes, al abrir el programa. También desde un movimiento: clic derecho (celular: mantener apretado) → **Repetir todos los meses…**. Si se borra uno de los que se cargaron, no vuelve; si la PC y el celular lo cargan los dos, al sincronizar queda uno solo |
| Copia de seguridad | ☰ → **Copia de seguridad**: guarda la base completa donde quieras. Además, **todos los días** se guarda sola una copia en la carpeta `respaldos` al lado de la base (`cuentas-AAAA-MM-DD.db`; quedan las últimas 7) |
| Reportes | Las tarjetas comparan con el período anterior («+12 % que en octubre 2026»); en **Totales**, cada categoría dice cuánto cambió. Con **Entre fechas…** se mira cualquier rango (y se compara con los mismos días justo antes) |

Arriba se elige el período: **Mes**, **Año**, **Todo** o **Entre fechas…** (PC: ◀ ▶, Alt+← / Alt+→ y **Hoy**; celular: ‹ › y
tocar el nombre del período). El buscador ignora mayúsculas y tildes y busca también por monto: un número
(`15.000`), un rango (`1000-5000`) o una comparación (`>20000`, `<=3.000`), solos o con palabras (`super >10000`).
Los colores de los gráficos se adaptan al tema claro u oscuro (de Plasma o del celular).

### Importar desde ExpenLess!
En ExpenLess: exportar el reporte CSV (`expenlessReporte_AAAAMMDD.csv`). En el celular se puede importar
directo (☰ → Importar CSV); en la PC, después de pasarlo a la compu. Se reconoce solo.

- Cada movimiento queda con su fecha, ingreso/gasto, monto y **categoría** (se crean las que falten).
- La **subcategoría** de ExpenLess (Gas, Agua, Medicamentos…) va al principio de la descripción:
  `Gas`, `Medicamentos — Vitamina D, ...`. Así se puede buscar por subcategoría. Las «… General» se omiten.
- «Sin categoría» va a *Gastos Varios* / *Ingresos Varios*.
- Los movimientos en otra moneda (US$, etc.) **no** se mezclan con los pesos: se avisan y se saltean.
- Se puede importar un reporte más nuevo cuando quieras: lo que ya estaba no se duplica.

### Formato del CSV
```
Fecha;Tipo;Categoría;Monto;Descripción;Cuenta
01/11/2026;Gasto;Supermercado;15430,50;Compra semanal;Principal
01/11/2026;Ingreso;Sueldo;800000,00;;Banco
```
Al importar también acepta `,` o tabulación como separador, columnas en otro orden y con otros nombres
(`Importe`, `Detalle`, `Concepto`, `Rubro`, `Date`, `Amount`…), fechas `2026-11-01` o `1/11/26`, y archivos
guardados por Excel en Windows. Si no hay columna *Tipo*, un monto negativo se toma como gasto.

## Versiones
**2.1.3** — Celular: los íconos de la barra (menú, elegir período, sincronizar, eliminar y el aviso de presupuesto) ahora
son dibujos propios y se ven en todos los teléfonos; en algunos Samsung aparecían como cuadraditos vacíos.

**2.1.2** — Al cargar un ingreso nuevo (o un movimiento fijo), la categoría ya viene elegida en «Propinas Ariel».

**2.1.1** — «Propinas Ariel» aparece primera en la lista de categorías de ingresos (en la PC y en el celular);
las demás siguen por orden alfabético. No cambia la base ni la sincronización.

**2.1.0** — Varias cuentas, presupuestos por categoría y movimientos fijos (ver la tabla de arriba). La sincronización
ahora va **cifrada** y el emparejamiento no deja adivinar el código escuchando la red: **hay que emparejar de nuevo
una vez** el celular con la PC (Olvidar esta PC y emparejar con un código nuevo) y actualizar **los dos**. El CSV
tiene una columna más, **Cuenta** (al importar crea las que falten). La base se actualiza sola.

**2.0.1** — Las categorías se muestran siempre por orden alfabético (en la PC y en el celular): una categoría
nueva o renombrada queda en su lugar. Al cargar un movimiento nuevo sigue arrancando elegida la primera que
se creó, no la primera de la lista.

**2.0.0** — App para Android (C++ / Qt Quick) con las mismas funciones; sincronización directa PC ↔ celular
(ventana nueva en la PC: ☰ → *Sincronizar con el celular…*). La base de datos ahora guarda lo necesario para
sincronizar (cada dato con su identificador, fecha de cambio y marca de borrado); la de la 1.0 se actualiza sola.
Los gráficos de la PC y del celular salen del mismo código.

**1.0.1** — Importa el reporte de ExpenLess (títulos en inglés, comas y Enter dentro de las descripciones);
títulos de columnas en inglés en cualquier CSV; después de importar salta al mes importado; las tortas siempre
muestran las 7 categorías más grandes.

## Dónde está cada cosa
| Carpeta / archivo | Qué hace |
|---|---|
| `nucleo/` | Lo que comparten la PC y el celular |
| `nucleo/db.cpp` | SQLite: categorías, movimientos, saldo, totales, importación, migración y lo que se intercambia al sincronizar |
| `nucleo/sincronizacion.h` | Puertos y nombre para la sincronización; el protocolo (cifrado) está en `comun/sinc` |
| `comun/` | Código compartido con otros programas ([comun-qt](https://github.com/Sebas-Git-Tail/comun-qt), traído con `git subtree`): **no editar acá**, sino en comun-qt |
| `nucleo/dibujo.cpp` | El dibujo de los gráficos de barras y de torta |
| `nucleo/csv.cpp`, `dinero.cpp` | CSV (y ExpenLess); formato de pesos, montos y fechas |
| `nucleo/reportes.cpp` | Búsqueda (con montos), #etiquetas y comparación con el período anterior (lo usan la PC y el celular) |
| `escritorio/*.ui` | Las pantallas de la PC: **se editan en Qt Designer** y se convierten en código al compilar |
| `escritorio/ventanaprincipal.cpp` | Ventana principal de la PC |
| `escritorio/dialogosincronizacion.cpp` | Ventana *Sincronizar con el celular* |
| `escritorio/dialogocuentas.cpp`, `dialogofijos.cpp` | Ventanas *Cuentas* y *Movimientos fijos* |
| `escritorio/dialogotransferencia.cpp`, `dialogofechas.cpp` | *Transferencia* y elegir fechas (exportar, «Entre fechas…») |
| `movil-android/` | La app del celular (Kotlin + Compose): `nucleo/` (base, pesos y sincronización) y `ui/` (pantallas y gráficos) |
| `tests/` | 6 suites de pruebas (QtTest) de la PC; `tst_sinc` prueba la sincronización. Las del celular están en `movil-android/app/src/test/` |

Si renombrás un widget en Designer, hay que cambiarlo también en el `.cpp` (el compilador avisa).

## Se guarda en
- **PC**: datos en `~/.local/share/ingresos-gastos/cuentas.db` (copias diarias en `respaldos/`, al lado); ventana y opciones en
  `~/.config/ingresos-gastos/ingresos-gastos.conf`. Para usar otra base: `ingresos-gastos /ruta/otra.db`
- **Celular**: dentro de la app, con sus copias diarias (se borra todo si se desinstala: sincronizá o hacé una copia de seguridad antes)
