# Ingresos y Gastos

**Personal finance in Argentine pesos — a Qt 6 desktop app and an Android app that sync directly, PC ↔ phone, with no cloud and no accounts.**

[English](#english) · [Español](#español)

![Movements of the month with totals and a budget warning](docs/captura.png)

![Bar and pie charts](docs/graficos.png)

*The screenshots use made-up demo data.*

## English

Track income, expenses and balance with editable categories, several accounts, budgets and charts. It started as a replacement for an Android expense app and now has a desktop twin that shares the same data.

### Features
- **Income and expenses** with keyboard shortcuts, repeat-with-today's-date, undo on delete.
- **Money done right**: amounts are stored as integer cents, so totals are exact; shown as `$ 1.234,56` and typed in any common format (`15430,50`, `15.430,50`).
- **Categories** with colors, kept in alphabetical order; deleting one moves its movements instead of losing them.
- **Several accounts** (cash, bank, Mercado Pago…) and **transfers** between them that don't count as income or expense.
- **Budgets** per category with "close to budget" (80 %) and "over budget" warnings.
- **"What can I spend today?"**: what is left of the budget (or of this month's income), minus the fixed expenses still to come, split over the remaining days.
- **"Your month in five cards"**: once a month closes, what went up, what went down, the biggest expense, the most expensive day and what was left.
- **Recurring movements** (salary, rent, internet…) added automatically on their day of the month.
- **Charts**: monthly bars, pie charts by category; colors adapt to light and dark themes.
- **Reports** that compare with the previous period ("+12 % vs October"), totals by month, category, year and `#tags`.
- **Search** by text or amount: `15.000`, `1000-5000`, `>20000`, `super >10000`.
- **CSV import/export** with a preview that never duplicates; imports ExpenLess! reports and spreadsheets saved by Excel.
- **Daily automatic backups** (last 7 kept).
- **PC ↔ phone sync** on the home network or Tailscale: one-time 6-digit pairing code with a PAKE (CPace), everything encrypted with XChaCha20-Poly1305, last change wins, deletions propagate.

### Tech
| Part | Stack |
|---|---|
| Desktop | C++17, Qt 6 Widgets (screens in Qt Designer), custom-painted charts (QPainter), SQLite |
| Android | Kotlin, Jetpack Compose, SQLite (minSdk 30) |
| Sync | Shared library [comun-qt](https://github.com/Sebas-Git-Tail/comun-qt) on the PC and a Kotlin port on Android; Monocypher for the crypto |
| Tests | 6 QtTest suites on the PC, JVM tests on Android, and a cross test that runs the same operations in Kotlin and in the real C++ app and checks that they sync |
| CI | GitHub Actions builds and runs the tests on every push |

### Install
- **Arch Linux:** download `ingresos-gastos-*.pkg.tar.zst` from [Releases](../../releases/latest) and run `sudo pacman -U ingresos-gastos-*.pkg.tar.zst`.
- **Android 11+:** install `ingresos-gastos-movil-*.apk` from [Releases](../../releases/latest).

### Build from source
```bash
sudo pacman -S cmake ninja qt6-base
cmake -S . -B build -G Ninja && cmake --build build
QT_QPA_PLATFORM=offscreen ctest --test-dir build --output-on-failure
./build/escritorio/ingresos-gastos
```
Android: `movil-android/compilar-apk.sh` (needs JDK 17 and the Android SDK).

### License
[GPL-3.0](LICENSE). You can use, study, change and share it; if you distribute a modified version, its source must be available under the same license. [Monocypher](comun/terceros/monocypher/LICENCE.md) keeps its own license (BSD-2-Clause or CC0).

---

## Español

**Finanzas personales en pesos argentinos: una app de escritorio en Qt 6 y una de Android que se sincronizan directo, PC ↔ celular, sin nube ni cuentas.**

Ingresos, gastos y saldo con categorías editables, varias cuentas, presupuestos y gráficos. Empezó como reemplazo de una app de gastos de Android y hoy tiene su gemela de escritorio con los mismos datos.

### Qué hace
- **Ingresos y gastos** con atajos de teclado, «Repetir con fecha de hoy» y «Deshacer» al borrar.
- **La plata bien guardada**: los montos son centavos enteros, así que las sumas dan exactas. Se ven como `$ 1.234,56` y se escriben como sea más cómodo (`15430,50`, `15.430,50`).
- **Categorías** con color, siempre por orden alfabético; al borrar una, sus movimientos pasan a otra y no se pierden.
- **Varias cuentas** (efectivo, banco, Mercado Pago…) y **transferencias** entre ellas, que no cuentan como ingreso ni gasto.
- **Presupuestos** por categoría con avisos de «Cerca del presupuesto» (80 %) y «Te pasaste».
- **«Hoy podés gastar»**: lo que queda del presupuesto (o de lo que entró este mes), menos los gastos fijos que faltan, repartido entre los días que quedan.
- **«Tu mes en cinco tarjetas»**: al cerrar un mes, qué subió, qué bajó, el gasto más grande, el día más caro y cuánto quedó.
- **Movimientos fijos** (sueldo, alquiler, internet…) que se cargan solos el día elegido de cada mes.
- **Gráficos**: barras por mes y tortas por categoría; los colores siguen el tema claro u oscuro.
- **Reportes** que comparan con el período anterior («+12 % que en octubre»), totales por mes, categoría, año y `#etiquetas`.
- **Buscador** por texto o por monto: `15.000`, `1000-5000`, `>20000`, `super >10000`.
- **Importar y exportar CSV** con vista previa que nunca duplica; importa los reportes de ExpenLess! y planillas guardadas por Excel.
- **Copia de seguridad automática** todos los días (quedan las últimas 7).
- **Sincronización PC ↔ celular** por la red de la casa o Tailscale: código de 6 números de un solo uso (CPace), todo cifrado con XChaCha20-Poly1305, gana el cambio más nuevo y lo borrado se borra en los dos lados.

### Tecnología
| Parte | Con qué |
|---|---|
| Escritorio | C++17, Qt 6 Widgets (pantallas en Qt Designer), gráficos dibujados a mano, SQLite |
| Android | Kotlin, Jetpack Compose, SQLite (Android 11 o más) |
| Sincronización | Biblioteca propia [comun-qt](https://github.com/Sebas-Git-Tail/comun-qt) en la PC y su versión en Kotlin en el celular; Monocypher para el cifrado |
| Pruebas | 6 suites de QtTest en la PC, pruebas JVM en Android y una prueba cruzada que hace lo mismo en Kotlin y en la app C++ real y comprueba que sincronizan |
| CI | GitHub Actions compila y corre las pruebas en cada push |

### Instalar
- **Arch Linux:** bajá `ingresos-gastos-*.pkg.tar.zst` de [Releases](../../releases/latest) y corré `sudo pacman -U ingresos-gastos-*.pkg.tar.zst`.
- **Android 11 o más:** instalá `ingresos-gastos-movil-*.apk` desde [Releases](../../releases/latest).

### Compilar
```bash
sudo pacman -S cmake ninja qt6-base
cmake -S . -B build -G Ninja && cmake --build build
QT_QPA_PLATFORM=offscreen ctest --test-dir build --output-on-failure
./build/escritorio/ingresos-gastos
```
Android: `movil-android/compilar-apk.sh` (necesita JDK 17 y el SDK de Android).

*Las capturas usan datos de ejemplo inventados.*

### Licencia
[GPL-3.0](LICENSE). Se puede usar, estudiar, cambiar y compartir; quien distribuya una versión modificada tiene que dar también su código, con la misma licencia. [Monocypher](comun/terceros/monocypher/LICENCE.md) conserva la suya (BSD-2-Clause o CC0).
