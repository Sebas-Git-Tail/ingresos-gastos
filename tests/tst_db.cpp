#include "db.h"
#include "csv.h"
#include "dinero.h"
#include "reportes.h"
#include <QTemporaryDir>
#include <QSqlQuery>
#include <QSqlError>
#include <QDir>
#include <QFile>
#include <QSqlDatabase>
#include <QCoreApplication>
#include <QtTest>

namespace {
qint64 idDe(Cuentas& c, const QString& nombre, Tipo t) { return c.buscarCategoria(nombre, t)->id; }
Movimiento mov(Cuentas& c, QDate fecha, const QString& cat, Tipo t, Centavos monto, const QString& desc = {})
{
    Movimiento m; m.fecha = fecha; m.categoriaId = idDe(c, cat, t); m.monto = monto; m.descripcion = desc; return m;
}
FilaImportada fila(QDate f, Tipo t, QString cat, Centavos monto, QString desc = {})
{
    FilaImportada x; x.fecha = f; x.tipo = t; x.categoria = cat; x.monto = monto; x.descripcion = desc; return x;
}
}

class TstDb : public QObject
{
    Q_OBJECT
private slots:
    void categoriasIniciales()
    {
        Cuentas c(":memory:");
        QVERIFY2(c.abierta(), qPrintable(c.errorApertura()));
        QStringList gastos, ingresos;
        for (const Categoria& k : c.categorias(Tipo::Gasto)) gastos << k.nombre;
        for (const Categoria& k : c.categorias(Tipo::Ingreso)) ingresos << k.nombre;
        for (const char* n : {"Supermercado", "Transporte", "Vestimenta", "Internet", "Teléfono", "Gastos Varios"})
            QVERIFY2(gastos.contains(QString::fromUtf8(n)), n);
        QCOMPARE(ingresos, (QStringList{"Ingresos Varios", "Sueldo"}));    // por orden alfabético
        QSet<int> colores;
        for (const Categoria& k : c.categorias(Tipo::Gasto)) colores << k.color;
        QCOMPARE(colores.size(), c.categorias(Tipo::Gasto).size());      // cada gasto inicial con su color
    }

    void categoriasPorOrdenAlfabetico()
    {
        Cuentas c(":memory:");
        // Se crean desordenadas a propósito. Mayúsculas y tildes no cambian el lugar («EPE» va después de
        // «Electrodomésticos», «gimnasio» entre las G) y la ñ es una letra aparte, después de la n.
        for (const char* n : {"TGI", "Ñoquis", "gimnasio", "EPE", "Árboles", "Teléfono Ariel", "Niños", "IIBB Ariel", "Expensas",
                              "Electrodomésticos y muebles", "Obra social Carina", "Obra social", "Gastos bancarios", "Nutrición",
                              "Aguas santafesinas", "Ahorros"})
            QVERIFY2(c.crearCategoria(QString::fromUtf8(n), Tipo::Gasto).ok, n);
        const auto nombres = [&c](Tipo t) { QStringList l; for (const Categoria& k : c.categorias(t)) l << k.nombre; return l; };
        QCOMPARE(nombres(Tipo::Gasto),
                 (QStringList{"Aguas santafesinas", "Ahorros", "Árboles", "Electrodomésticos y muebles", "EPE", "Expensas",
                              "Gastos bancarios", "Gastos Varios", "gimnasio", "IIBB Ariel", "Internet", "Niños", "Nutrición",
                              "Ñoquis", "Obra social", "Obra social Carina", "Salud", "Servicios", "Supermercado", "Teléfono",
                              "Teléfono Ariel", "TGI", "Transporte", "Vestimenta"}));

        // Una nueva queda en su lugar sin hacer nada más; renombrada, se muda al lugar que le toca
        const Resultado farmacia = c.crearCategoria("Farmacia", Tipo::Gasto);
        QVERIFY(farmacia.ok);
        QStringList gastos = nombres(Tipo::Gasto);
        QCOMPARE(gastos.indexOf("Farmacia"), gastos.indexOf("Expensas") + 1);
        QVERIFY(c.renombrarCategoria(farmacia.id, "Zapatería").ok);
        QCOMPARE(nombres(Tipo::Gasto).last(), QString("Zapatería"));
        QVERIFY(c.renombrarCategoria(farmacia.id, "aaa").ok);                 // minúsculas: igual va primera
        QCOMPARE(nombres(Tipo::Gasto).first(), QString("aaa"));

        // Los ingresos también, y en la lista de todas van primero los ingresos
        QVERIFY(c.crearCategoria("Aguinaldo", Tipo::Ingreso).ok);
        QCOMPARE(nombres(Tipo::Ingreso), (QStringList{"Aguinaldo", "Ingresos Varios", "Sueldo"}));
        const QList<Categoria> todas = c.categorias();
        QCOMPARE(todas.size(), 3 + nombres(Tipo::Gasto).size());
        for (int i = 0; i < todas.size(); ++i) QVERIFY((todas[i].tipo == Tipo::Ingreso) == (i < 3));
        QCOMPARE(todas[3].nombre, QString("aaa"));

        // «Propinas Ariel» va primera entre los ingresos (pedido del usuario); como gasto no cambia nada
        QVERIFY(c.crearCategoria("Propinas Ariel", Tipo::Ingreso).ok);
        QVERIFY(c.crearCategoria("Propinas Ariel", Tipo::Gasto).ok);
        QCOMPARE(nombres(Tipo::Ingreso), (QStringList{"Propinas Ariel", "Aguinaldo", "Ingresos Varios", "Sueldo"}));
        gastos = nombres(Tipo::Gasto);
        QCOMPARE(gastos.indexOf("Propinas Ariel"), gastos.indexOf("Obra social Carina") + 1);
        QCOMPARE(c.categorias().first().nombre, QString("Propinas Ariel"));
        // y un ingreso nuevo arranca en ella; los gastos siguen en la de siempre
        QCOMPARE(c.categoriaInicial(Tipo::Ingreso), idDe(c, "Propinas Ariel", Tipo::Ingreso));
        QCOMPARE(c.categoriaInicial(Tipo::Gasto), idDe(c, "Supermercado", Tipo::Gasto));
    }

    void movimientoNuevoArrancaEnLaCategoriaDeSiempreYNoEnLaPrimeraDeLaLista()
    {
        Cuentas c(":memory:");
        // Por orden alfabético las primeras son «Gastos Varios» / «Ingresos Varios»; esas quedan como opción, no como valor inicial
        QCOMPARE(c.categorias(Tipo::Gasto).first().nombre, QString("Gastos Varios"));
        QCOMPARE(c.categoriaInicial(Tipo::Gasto), idDe(c, "Supermercado", Tipo::Gasto));
        QCOMPARE(c.categorias(Tipo::Ingreso).first().nombre, QString("Ingresos Varios"));
        QCOMPARE(c.categoriaInicial(Tipo::Ingreso), idDe(c, "Sueldo", Tipo::Ingreso));
        // Una categoría nueva no la cambia, aunque vaya primera en la lista
        QVERIFY(c.crearCategoria("Aaa", Tipo::Gasto).ok);
        QCOMPARE(c.categoriaInicial(Tipo::Gasto), idDe(c, "Supermercado", Tipo::Gasto));
        // Si se borra la más antigua, pasa a ser la que le sigue; sin ninguna, 0
        QVERIFY(c.eliminarCategoria(idDe(c, "Supermercado", Tipo::Gasto)).ok);
        QCOMPARE(c.categoriaInicial(Tipo::Gasto), idDe(c, "Transporte", Tipo::Gasto));
        for (const Categoria& k : c.categorias(Tipo::Ingreso)) QVERIFY(c.eliminarCategoria(k.id).ok);
        QCOMPARE(c.categoriaInicial(Tipo::Ingreso), qint64(0));
    }

    void editarCategorias()
    {
        Cuentas c(":memory:");
        const Resultado r = c.crearCategoria("  Farmacia  ", Tipo::Gasto);
        QVERIFY(r.ok);
        QCOMPARE(c.categoria(r.id)->nombre, QString("Farmacia"));
        QVERIFY(!c.crearCategoria("farmacia", Tipo::Gasto).ok);           // repetida (sin importar mayúsculas)
        QVERIFY(c.crearCategoria("Farmacia", Tipo::Ingreso).ok);           // en el otro tipo sí se puede
        QVERIFY(!c.crearCategoria("   ", Tipo::Gasto).ok);
        QVERIFY(c.renombrarCategoria(r.id, "Farmacia y perfumería").ok);
        QVERIFY(!c.renombrarCategoria(r.id, "supermercado").ok);
        QVERIFY(c.renombrarCategoria(r.id, "FARMACIA Y PERFUMERÍA").ok);   // cambiar solo mayúsculas sí
        QVERIFY(c.cambiarColor(r.id, 5).ok);
        QCOMPARE(c.categoria(r.id)->color, 5);
        QVERIFY(!c.cambiarColor(r.id, 8).ok);
    }

    void colorDeUnaCategoriaNuevaEsElMenosUsado()
    {
        Cuentas c(":memory:");                       // ingresos iniciales usan los colores 0 y 1
        QCOMPARE(c.categoria(c.crearCategoria("Aguinaldo", Tipo::Ingreso).id)->color, 2);
        QCOMPARE(c.categoria(c.crearCategoria("Alquiler cobrado", Tipo::Ingreso).id)->color, 3);
    }

    void eliminarCategoriaConMovimientosPideDestino()
    {
        Cuentas c(":memory:");
        const qint64 internet = idDe(c, "Internet", Tipo::Gasto);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 1}, "Internet", Tipo::Gasto, 1599900)).ok);
        QVERIFY(!c.eliminarCategoria(internet).ok);                                        // sin destino, no
        QVERIFY(!c.eliminarCategoria(internet, idDe(c, "Sueldo", Tipo::Ingreso)).ok);       // a otro tipo, no
        QVERIFY(!c.eliminarCategoria(internet, internet).ok);
        QVERIFY(c.eliminarCategoria(internet, idDe(c, "Gastos Varios", Tipo::Gasto)).ok);
        QVERIFY(!c.categoria(internet));
        QCOMPARE(c.movimientos().first().categoria, QString("Gastos Varios"));              // el movimiento pasó
        QVERIFY(c.eliminarCategoria(idDe(c, "Vestimenta", Tipo::Gasto)).ok);                // sin movimientos, directo
    }

    void movimientosYValidaciones()
    {
        Cuentas c(":memory:");
        Movimiento m = mov(c, {2026, 11, 1}, "Supermercado", Tipo::Gasto, 1543050, "  Compra  ");
        const Resultado r = c.crearMovimiento(m);
        QVERIFY(r.ok);
        const Movimiento g = *c.movimiento(r.id);
        QCOMPARE(g.categoria, QString("Supermercado"));
        QVERIFY(g.tipo == Tipo::Gasto);
        QCOMPARE(g.descripcion, QString("Compra"));
        m.id = r.id; m.monto = 2000000; m.categoriaId = idDe(c, "Transporte", Tipo::Gasto);
        QVERIFY(c.actualizarMovimiento(m).ok);
        QCOMPARE(c.movimiento(r.id)->monto, Centavos(2000000));
        QCOMPARE(c.movimiento(r.id)->categoria, QString("Transporte"));
        Movimiento malo = m; malo.monto = 0;
        QVERIFY(!c.crearMovimiento(malo).ok);
        malo = m; malo.fecha = QDate();
        QVERIFY(!c.crearMovimiento(malo).ok);
        malo = m; malo.categoriaId = 9999;
        QVERIFY(!c.crearMovimiento(malo).ok);
        QVERIFY(c.eliminarMovimiento(r.id).ok);
        QVERIFY(c.movimientos().isEmpty());
    }

    void movimientosPorPeriodoMasNuevosPrimero()
    {
        Cuentas c(":memory:");
        c.crearMovimiento(mov(c, {2026, 10, 15}, "Sueldo", Tipo::Ingreso, 100));
        c.crearMovimiento(mov(c, {2026, 11, 1}, "Internet", Tipo::Gasto, 200));
        c.crearMovimiento(mov(c, {2026, 11, 20}, "Internet", Tipo::Gasto, 300));
        const auto nov = c.movimientos({2026, 11, 1}, {2026, 11, 30});
        QCOMPARE(nov.size(), 2);
        QCOMPARE(nov[0].fecha, QDate(2026, 11, 20));
        QCOMPARE(c.movimientos().size(), 3);
    }

    void saldoYTotales()
    {
        Cuentas c(":memory:");
        c.crearMovimiento(mov(c, {2025, 12, 31}, "Sueldo", Tipo::Ingreso, 50000000));
        c.crearMovimiento(mov(c, {2026, 1, 5}, "Sueldo", Tipo::Ingreso, 80000000));
        c.crearMovimiento(mov(c, {2026, 1, 10}, "Supermercado", Tipo::Gasto, 12000000));
        c.crearMovimiento(mov(c, {2026, 1, 20}, "Transporte", Tipo::Gasto, 3000000));
        c.crearMovimiento(mov(c, {2026, 3, 2}, "Supermercado", Tipo::Gasto, 15000000));
        c.crearMovimiento(mov(c, {2026, 3, 9}, "Ingresos Varios", Tipo::Ingreso, 2000050));
        c.crearMovimiento(mov(c, {2099, 1, 1}, "Supermercado", Tipo::Gasto, 100));      // a futuro

        QCOMPARE(c.saldo({2026, 12, 31}), Centavos(50000000 + 80000000 - 12000000 - 3000000 - 15000000 + 2000050));
        QCOMPARE(c.saldo({2026, 1, 31}), Centavos(50000000 + 80000000 - 12000000 - 3000000));
        c.fijarSaldoInicial(1000000);
        QCOMPARE(c.saldoInicial(), Centavos(1000000));
        QCOMPARE(c.saldo({2026, 1, 31}), Centavos(1000000 + 50000000 + 80000000 - 12000000 - 3000000));
        c.fijarSaldoInicial(-500);                                    // se puede arrancar en rojo
        QCOMPARE(c.saldoInicial(), Centavos(-500));

        const auto meses = c.totalesPorMes(2026);
        QCOMPARE(meses.size(), 12);
        QCOMPARE(meses[0].ingresos, Centavos(80000000));
        QCOMPARE(meses[0].gastos, Centavos(15000000));
        QCOMPARE(meses[1].ingresos, Centavos(0));
        QCOMPARE(meses[2].gastos, Centavos(15000000));
        QCOMPARE(meses[2].saldo(), Centavos(2000050 - 15000000));

        const auto anios = c.totalesPorAnio();
        QCOMPARE(anios.size(), 3);
        QCOMPARE(anios[0].first, 2025);
        QCOMPARE(anios[1].second.ingresos, Centavos(82000050));
        QCOMPARE(anios[1].second.gastos, Centavos(30000000));
        QCOMPARE(anios[2].first, 2099);

        const auto cat = c.totalesPorCategoria({2026, 1, 1}, {2026, 12, 31}, Tipo::Gasto);
        QCOMPARE(cat.size(), 2);
        QCOMPARE(cat[0].nombre, QString("Supermercado"));             // de mayor a menor
        QCOMPARE(cat[0].total, Centavos(27000000));
        QCOMPARE(cat[1].total, Centavos(3000000));
        QCOMPARE(c.totales({2026, 3, 1}, {2026, 3, 31}).ingresos, Centavos(2000050));
        QCOMPARE(c.primeraFecha(), QDate(2025, 12, 31));
        QCOMPARE(c.ultimaFecha(), QDate(2099, 1, 1));
    }

    void importarCreaCategoriasYNoDuplica()
    {
        Cuentas c(":memory:");
        c.crearMovimiento(mov(c, {2026, 11, 1}, "Supermercado", Tipo::Gasto, 150000, "Café"));
        const QList<FilaImportada> filas = {
            fila({2026, 11, 1}, Tipo::Gasto, "SUPERMERCADO", 150000, "café"),   // ya está (sin importar mayúsculas/tildes)
            fila({2026, 11, 1}, Tipo::Gasto, "Supermercado", 150000, "Café"),   // un segundo café igual: es nuevo
            fila({2026, 11, 2}, Tipo::Gasto, "Farmacia", 800000),               // categoría nueva
            fila({2026, 11, 3}, Tipo::Gasto, "farmacia", 100000),               // la misma categoría nueva
            fila({2026, 11, 4}, Tipo::Ingreso, "", 5000000),                    // sin categoría -> Ingresos Varios
        };
        const ResultadoImportacion vista = c.previsualizarImportacion(filas);
        QCOMPARE(vista.nuevos, 4);
        QCOMPARE(vista.repetidos, 1);
        QCOMPARE(vista.categoriasNuevas, QStringList{"Gasto: Farmacia"});
        QCOMPARE(c.movimientos().size(), 1);                                    // la vista previa no guarda nada
        QVERIFY(!c.buscarCategoria("Farmacia", Tipo::Gasto));

        const ResultadoImportacion r = c.importar(filas);
        QCOMPARE(r.nuevos, 4);
        QCOMPARE(r.repetidos, 1);
        QCOMPARE(c.movimientos().size(), 5);
        QCOMPARE(c.buscarCategoria("Farmacia", Tipo::Gasto)->movimientos, 2);
        QCOMPARE(c.buscarCategoria("Ingresos Varios", Tipo::Ingreso)->movimientos, 1);

        const ResultadoImportacion otraVez = c.importar(filas);                 // importar dos veces no duplica
        QCOMPARE(otraVez.nuevos, 0);
        QCOMPARE(otraVez.repetidos, 5);
        QCOMPARE(c.movimientos().size(), 5);
    }

    void exportarEImportarEnOtraBaseDaLoMismo()
    {
        Cuentas a(":memory:");
        a.crearCategoria("Mascotas", Tipo::Gasto);
        a.crearMovimiento(mov(a, {2026, 11, 1}, "Mascotas", Tipo::Gasto, 1234567, "Alimento; balanceado"));
        a.crearMovimiento(mov(a, {2026, 11, 5}, "Sueldo", Tipo::Ingreso, 90000000, "Noviembre"));
        const LecturaCsv l = leerCsv(movimientosACsv(a.movimientos()));
        Cuentas b(":memory:");
        QCOMPARE(b.importar(l.filas).nuevos, 2);
        QCOMPARE(b.saldo({2026, 12, 31}), a.saldo({2026, 12, 31}));
        QCOMPARE(b.buscarCategoria("Mascotas", Tipo::Gasto)->movimientos, 1);
        QCOMPARE(b.movimientos().last().descripcion, QString("Alimento; balanceado"));
    }

    void seGuardaEnDiscoYBackup()
    {
        QTemporaryDir dir;
        {
            Cuentas c(dir.filePath("sub/cuentas.db"));
            QVERIFY(c.abierta());
            c.crearCategoria("Mascotas", Tipo::Gasto);
            c.crearMovimiento(mov(c, {2026, 11, 1}, "Mascotas", Tipo::Gasto, 5000));
            c.fijarSaldoInicial(777);
            QVERIFY(c.backup(dir.filePath("copias/copia.db")).ok);
        }
        Cuentas otra(dir.filePath("sub/cuentas.db"));
        QCOMPARE(otra.movimientos().size(), 1);
        QCOMPARE(otra.saldoInicial(), Centavos(777));
        QCOMPARE(otra.categorias(Tipo::Gasto).size(), 9);              // no vuelve a crear las iniciales
        Cuentas copia(dir.filePath("copias/copia.db"));
        QCOMPARE(copia.movimientos().first().monto, Centavos(5000));
    }

    // ---- 2.1.0: cuentas, presupuestos y movimientos fijos

    void cuentasDeDinero()
    {
        Cuentas c(":memory:");
        const QList<CuentaDinero> inicio = c.cuentasDinero();
        QCOMPARE(inicio.size(), 1);
        QVERIFY(inicio.first().principal);
        QCOMPARE(inicio.first().nombre, QStringLiteral("Principal"));
        const qint64 principal = c.cuentaPrincipal();
        QCOMPARE(inicio.first().id, principal);

        const Resultado banco = c.crearCuentaDinero("Banco", 100000);
        QVERIFY(banco.ok);
        QVERIFY(!c.crearCuentaDinero("banco").ok);                 // mismo nombre
        QVERIFY(!c.crearCuentaDinero("  ").ok);

        Movimiento sueldo = mov(c, QDate::currentDate(), "Sueldo", Tipo::Ingreso, 500000);
        sueldo.cuentaId = banco.id;
        QVERIFY(c.crearMovimiento(sueldo).ok);
        QVERIFY(c.crearMovimiento(mov(c, QDate::currentDate(), "Supermercado", Tipo::Gasto, 30000)).ok);   // sin cuenta: principal
        c.fijarSaldoInicial(20000);                                // mirando todas: va a la principal

        QCOMPARE(c.saldo(), 100000 + 500000 + 20000 - 30000);
        c.verCuenta(banco.id);
        QCOMPARE(c.saldo(), 100000 + 500000);
        QCOMPARE(c.movimientos().size(), 1);
        QCOMPARE(c.movimientos().first().cuenta, QStringLiteral("Banco"));
        QCOMPARE(c.totales({}, {}).gastos, 0);
        c.verCuenta(principal);
        QCOMPARE(c.saldo(), 20000 - 30000);
        c.verCuenta(0);

        // Eliminar: la principal no; una con movimientos, pasándolos a otra
        QVERIFY(!c.eliminarCuentaDinero(principal).ok);
        QVERIFY(!c.eliminarCuentaDinero(banco.id).ok);
        QVERIFY(c.eliminarCuentaDinero(banco.id, principal).ok);
        QCOMPARE(c.cuentasDinero().size(), 1);
        QCOMPARE(c.movimientos().size(), 2);
        QCOMPARE(c.saldo(), 20000 + 500000 - 30000);               // el saldo inicial del banco ya no está
        QVERIFY(c.renombrarCuentaDinero(principal, "Efectivo").ok);
        QCOMPARE(c.cuentasDinero().first().nombre, QStringLiteral("Efectivo"));
    }

    void migraBaseDeLa2_0()
    {
        const QString ruta = QDir::temp().filePath(QStringLiteral("ig_v2_%1.db").arg(QCoreApplication::applicationPid()));
        QFile::remove(ruta);
        {
            QSqlDatabase db = QSqlDatabase::addDatabase("QSQLITE", "v2");
            db.setDatabaseName(ruta);
            QVERIFY(db.open());
            QSqlQuery q(db);
            for (const char* s : {
                     "CREATE TABLE config (clave TEXT PRIMARY KEY, valor TEXT NOT NULL, modificado INTEGER NOT NULL DEFAULT 0, autor TEXT NOT NULL DEFAULT '', cambio INTEGER NOT NULL DEFAULT 0)",
                     "CREATE TABLE categorias (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, nombre TEXT NOT NULL, tipo TEXT NOT NULL, color INTEGER NOT NULL DEFAULT 0, modificado INTEGER NOT NULL DEFAULT 0, autor TEXT NOT NULL DEFAULT '', cambio INTEGER NOT NULL DEFAULT 0, borrado INTEGER NOT NULL DEFAULT 0)",
                     "CREATE TABLE movimientos (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL UNIQUE, fecha TEXT NOT NULL, categoria_id INTEGER NOT NULL REFERENCES categorias(id), monto INTEGER NOT NULL CHECK (monto > 0), descripcion TEXT NOT NULL DEFAULT '', modificado INTEGER NOT NULL DEFAULT 0, autor TEXT NOT NULL DEFAULT '', cambio INTEGER NOT NULL DEFAULT 0, borrado INTEGER NOT NULL DEFAULT 0)",
                     "CREATE TABLE pares (dispositivo TEXT PRIMARY KEY, nombre TEXT NOT NULL DEFAULT '', secreto TEXT NOT NULL, host TEXT NOT NULL DEFAULT '', puerto INTEGER NOT NULL DEFAULT 0, enviado INTEGER NOT NULL DEFAULT 0, recibido INTEGER NOT NULL DEFAULT 0, ultima_sinc TEXT NOT NULL DEFAULT '')",
                     "INSERT INTO config (clave, valor, modificado, autor) VALUES ('saldo_inicial', '150000', 1234, 'otro'), ('dispositivo', 'yo', 0, '')",
                     "INSERT INTO categorias (id, uuid, nombre, tipo) VALUES (1, 'c1', 'Supermercado', 'gasto'), (2, 'c2', 'Sueldo', 'ingreso')",
                     "INSERT INTO movimientos (uuid, fecha, categoria_id, monto) VALUES ('m1', '2026-10-01', 2, 900000), ('m2', '2026-10-02', 1, 40000)",
                     "PRAGMA user_version = 2"})
                QVERIFY2(q.exec(QString::fromLatin1(s)), qPrintable(q.lastError().text()));
        }
        QSqlDatabase::removeDatabase("v2");
        Cuentas c(ruta);
        QVERIFY2(c.abierta(), qPrintable(c.errorApertura()));
        QCOMPARE(c.cuentasDinero().size(), 1);
        QCOMPARE(c.cuentasDinero().first().saldoInicial, 150000);
        QCOMPARE(c.saldo(QDate(2026, 12, 31)), 150000 + 900000 - 40000);
        for (const Movimiento& m : c.movimientos()) QCOMPARE(m.cuentaId, c.cuentaPrincipal());
        QCOMPARE(c.categorias(Tipo::Gasto).first().presupuesto, 0);
        QFile::remove(ruta);
    }

    void presupuestos()
    {
        Cuentas c(":memory:");
        const qint64 super = idDe(c, "Supermercado", Tipo::Gasto);
        QVERIFY(c.fijarPresupuesto(super, 100000).ok);
        QVERIFY(!c.fijarPresupuesto(idDe(c, "Sueldo", Tipo::Ingreso), 1000).ok);   // solo gastos
        QVERIFY(!c.fijarPresupuesto(super, -5).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 3}, "Supermercado", Tipo::Gasto, 60000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 20}, "Supermercado", Tipo::Gasto, 45000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 10, 20}, "Supermercado", Tipo::Gasto, 99999)).ok);   // otro mes
        const QList<EstadoPresupuesto> p = c.presupuestos(2026, 11);
        QCOMPARE(p.size(), 1);
        QCOMPARE(p.first().gastado, 105000);
        QCOMPARE(p.first().porcentaje(), 105);
        QCOMPARE(c.presupuestos(2026, 9).first().gastado, 0);
        QVERIFY(c.fijarPresupuesto(super, 0).ok);
        QVERIFY(c.presupuestos(2026, 11).isEmpty());
    }

    void movimientosFijos()
    {
        Cuentas c(":memory:");
        Recurrente alquiler;
        alquiler.categoriaId = idDe(c, "Servicios", Tipo::Gasto);
        alquiler.monto = 250000;
        alquiler.descripcion = "Alquiler";
        alquiler.dia = 31;
        alquiler.desde = QDate(2026, 1, 10);
        const Resultado r = c.guardarRecurrente(alquiler);
        QVERIFY2(r.ok, qPrintable(r.error));
        alquiler.id = r.id;

        QCOMPARE(c.generarRecurrentes(QDate(2026, 3, 15)), 2);     // 31/1 y 28/2 (marzo todavía no)
        QCOMPARE(c.generarRecurrentes(QDate(2026, 3, 15)), 0);     // no duplica
        QStringList fechas;
        for (const Movimiento& m : c.movimientos()) fechas << m.fecha.toString(Qt::ISODate);
        QCOMPARE(fechas, (QStringList{"2026-02-28", "2026-01-31"}));

        // Borrar uno generado: no vuelve
        QVERIFY(c.eliminarMovimiento(c.movimientos().first().id).ok);
        QCOMPARE(c.generarRecurrentes(QDate(2026, 3, 31)), 1);     // solo marzo
        QCOMPARE(c.movimientos().size(), 2);

        // Con fecha de fin y pausado
        alquiler.hasta = QDate(2026, 4, 30);
        QVERIFY(c.guardarRecurrente(alquiler).ok);
        QCOMPARE(c.generarRecurrentes(QDate(2026, 8, 1)), 1);      // abril y nada más
        alquiler.activo = false;
        alquiler.hasta = QDate();
        QVERIFY(c.guardarRecurrente(alquiler).ok);
        QCOMPARE(c.generarRecurrentes(QDate(2026, 12, 31)), 0);

        QCOMPARE(c.recurrentes().size(), 1);
        QVERIFY(c.eliminarRecurrente(alquiler.id).ok);
        QVERIFY(c.recurrentes().isEmpty());
        QCOMPARE(c.movimientos().size(), 3);                       // los cargados quedan

        Recurrente malo;
        malo.categoriaId = idDe(c, "Sueldo", Tipo::Ingreso);
        malo.monto = 10;
        malo.dia = 32;
        malo.desde = QDate(2026, 1, 1);
        QVERIFY(!c.guardarRecurrente(malo).ok);
    }

    // ---- 2.10.0: «¿Cuánto puedo gastar hoy?»

    void gastoDiarioConPresupuestos()
    {
        Cuentas c(":memory:");
        const QDate hoy(2026, 11, 26);                             // quedan 5 días: 26, 27, 28, 29 y 30
        QVERIFY(!c.gastoDiario(hoy).hay);                          // ni presupuestos ni ingresos
        const qint64 super = idDe(c, "Supermercado", Tipo::Gasto);
        const qint64 servicios = idDe(c, "Servicios", Tipo::Gasto);
        QVERIFY(c.fijarPresupuesto(super, 10000000).ok);
        QVERIFY(c.fijarPresupuesto(servicios, 5000000).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 3}, "Supermercado", Tipo::Gasto, 6000000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 10, 31}, "Supermercado", Tipo::Gasto, 900000)).ok);    // otro mes
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 4}, "Transporte", Tipo::Gasto, 700000)).ok);        // sin presupuesto
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 5}, "Sueldo", Tipo::Ingreso, 99000000)).ok);        // no entra en la cuenta

        // Fijos: uno que falta (día 28), otro sin presupuesto y otro que ya terminó
        Recurrente r;
        r.categoriaId = servicios;
        r.monto = 2000000;
        r.dia = 28;
        r.desde = QDate(2026, 11, 1);
        const Resultado luz = c.guardarRecurrente(r);
        QVERIFY(luz.ok);
        r.hasta = QDate(2026, 11, 20);
        QVERIFY(c.guardarRecurrente(r).ok);
        r.hasta = QDate();
        r.categoriaId = idDe(c, "Transporte", Tipo::Gasto);
        QVERIFY(c.guardarRecurrente(r).ok);

        GastoDiario g = c.gastoDiario(hoy);
        QVERIFY(g.hay && g.porPresupuesto);
        QCOMPARE(g.total, 15000000);
        QCOMPARE(g.gastado, 6000000);
        QCOMPARE(g.fijosPendientes, 2000000);
        QCOMPARE(g.dias, 5);
        QCOMPARE(g.libre(), 7000000);
        QCOMPARE(g.paraHoy(), 1400000);                            // 70.000 / 5
        TextosGastoDiario t = textosGastoDiario(g);
        QCOMPARE(t.monto, QString("$ 14.000,00"));
        QCOMPARE(t.detalle, QString("Quedan $ 70.000,00 para 5 días"));
        QCOMPARE(t.signo, 1);
        QVERIFY(t.ayuda.contains("Gastos fijos que faltan: $ 20.000,00"));

        // Lo que se gasta hoy sale de lo de hoy, y a los otros días les sigue tocando lo mismo
        QVERIFY(c.crearMovimiento(mov(c, hoy, "Supermercado", Tipo::Gasto, 400000)).ok);
        g = c.gastoDiario(hoy);
        QCOMPARE(g.porDia(), 1400000);
        QCOMPARE(g.paraHoy(), 1000000);
        QVERIFY(c.crearMovimiento(mov(c, hoy, "Supermercado", Tipo::Gasto, 1000000)).ok);
        t = textosGastoDiario(c.gastoDiario(hoy));                 // justo lo de hoy
        QCOMPARE(t.monto, QString("$ 0,00"));
        QCOMPARE(t.detalle, QString("Desde mañana, $ 14.000,00 por día"));
        QCOMPARE(t.signo, 0);
        QVERIFY(c.crearMovimiento(mov(c, hoy, "Supermercado", Tipo::Gasto, 800000)).ok);
        t = textosGastoDiario(c.gastoDiario(hoy));                 // de más: baja lo de los días que siguen
        QCOMPARE(t.monto, QString("$ 0,00"));
        QCOMPARE(t.detalle, QString("Desde mañana, $ 12.000,00 por día"));
        QCOMPARE(t.signo, -1);

        // El fijo que se carga hoy no es un gasto de más de hoy, y no se cuenta dos veces
        const QDate dia28(2026, 11, 28);
        const Centavos antes = c.gastoDiario(dia28).paraHoy();
        QCOMPARE(c.generarRecurrentes(dia28), 2);
        g = c.gastoDiario(dia28);
        QCOMPARE(g.fijosPendientes, 0);
        QCOMPARE(g.gastadoHoy, 0);
        QCOMPARE(g.paraHoy(), antes);
        // Borrado a mano: no vuelve a faltar
        for (const Movimiento& m : c.movimientos(dia28, dia28)) QVERIFY(c.eliminarMovimiento(m.id).ok);
        QCOMPARE(c.gastoDiario(dia28).fijosPendientes, 0);

        // Mirar una sola cuenta no cambia el resultado
        const Resultado banco = c.crearCuentaDinero("Banco");
        QVERIFY(banco.ok);
        const Centavos todas = c.gastoDiario(hoy).libre();
        c.verCuenta(banco.id);
        QCOMPARE(c.gastoDiario(hoy).libre(), todas);
        c.verCuenta(0);

        // Pasado del presupuesto
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 25}, "Supermercado", Tipo::Gasto, 20000000)).ok);
        g = c.gastoDiario(hoy);
        t = textosGastoDiario(g);
        QCOMPARE(t.monto, QString("$ 0,00"));
        QCOMPARE(t.detalle, QString("Te pasaste del presupuesto por %1").arg(formatearPesos(-g.libre())));
        QCOMPARE(t.signo, -1);
    }

    void gastoDiarioSinPresupuestos()
    {
        Cuentas c(":memory:");
        const QDate hoy(2026, 11, 21);                             // quedan 10 días
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 25}, "Sueldo", Tipo::Ingreso, 50000000)).ok);
        QVERIFY(!c.gastoDiario(hoy).hay);                          // todavía no entró nada
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 2}, "Sueldo", Tipo::Ingreso, 10000000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 3}, "Supermercado", Tipo::Gasto, 3000000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 29}, "Transporte", Tipo::Gasto, 1000000)).ok);      // anotado para después
        // Pasar plata de una cuenta a otra no es ingreso ni gasto
        const Resultado banco = c.crearCuentaDinero("Banco");
        QVERIFY(banco.ok);
        Transferencia tr;
        tr.fecha = hoy;
        tr.desde = c.cuentaPrincipal();
        tr.hasta = banco.id;
        tr.monto = 2500000;
        QVERIFY(c.guardarTransferencia(tr).ok);

        GastoDiario g = c.gastoDiario(hoy);
        QVERIFY(g.hay && !g.porPresupuesto);
        QCOMPARE(g.total, 10000000);
        QCOMPARE(g.gastado, 4000000);
        QCOMPARE(g.gastadoHoy, 0);
        QCOMPARE(g.dias, 10);
        QCOMPARE(g.paraHoy(), 600000);
        QVERIFY(textosGastoDiario(g).ayuda.contains("Entró este mes: $ 100.000,00"));

        // Ya se gastó más de lo que entró: no es un error, puede ser plata de antes
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 20}, "Supermercado", Tipo::Gasto, 9000000)).ok);
        const TextosGastoDiario t = textosGastoDiario(c.gastoDiario(hoy));
        QCOMPARE(t.monto, QString("$ 0,00"));
        QCOMPARE(t.detalle, QString("Ya gastaste lo que entró este mes"));
        QCOMPARE(t.signo, 0);
    }

    void gastoDiarioFinDeMes()
    {
        Cuentas c(":memory:");
        QVERIFY(c.fijarPresupuesto(idDe(c, "Supermercado", Tipo::Gasto), 1000050).ok);
        QCOMPARE(c.gastoDiario({2026, 2, 1}).dias, 28);
        QCOMPARE(c.gastoDiario({2028, 2, 1}).dias, 29);
        const GastoDiario g = c.gastoDiario({2026, 11, 30});
        QCOMPARE(g.dias, 1);
        QCOMPARE(g.paraHoy(), 1000000);                            // en pesos enteros, para abajo
        QCOMPARE(textosGastoDiario(g).detalle, QString("Es el último día del mes"));
        QVERIFY(!c.gastoDiario(QDate()).hay);
        QVERIFY(textosGastoDiario({}).monto.isEmpty());

        // Un fijo del 31 en un mes de 30 días cae el último día
        Recurrente r;
        r.categoriaId = idDe(c, "Supermercado", Tipo::Gasto);
        r.monto = 300000;
        r.dia = 31;
        r.desde = QDate(2026, 1, 1);
        QVERIFY(c.guardarRecurrente(r).ok);
        QCOMPARE(c.gastoDiario({2026, 11, 10}).fijosPendientes, 300000);
    }

    // ---- 2.10.0: «Tu mes en cinco tarjetas»

    void resumenDelMes()
    {
        Cuentas c(":memory:");
        const QDate hoy(2026, 12, 5);
        QVERIFY(!c.resumenMes({2026, 11, 1}, hoy).hay);            // sin gastos
        QVERIFY(c.crearMovimiento(mov(c, {2026, 10, 3}, "Supermercado", Tipo::Gasto, 6500000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 10, 31}, "Vestimenta", Tipo::Gasto, 4500000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 10, 9}, "Salud", Tipo::Gasto, 1000000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 2}, "Sueldo", Tipo::Ingreso, 50000000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 8}, "Supermercado", Tipo::Gasto, 5000000, "Coto")).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 8}, "Vestimenta", Tipo::Gasto, 2500000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 30}, "Supermercado", Tipo::Gasto, 4500000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 12}, "Salud", Tipo::Gasto, 1000000)).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 12, 1}, "Supermercado", Tipo::Gasto, 90000000)).ok);   // otro mes

        // El mes todavía no terminó: el último día tampoco
        QVERIFY(!c.resumenMes({2026, 12, 1}, hoy).hay);
        QVERIFY(!c.resumenMes({2026, 11, 1}, {2026, 11, 30}).hay);
        QVERIFY(c.resumenMes({2026, 11, 1}, {2026, 12, 1}).hay);

        ResumenMes r = c.resumenMes({2026, 11, 17}, hoy);          // cualquier día del mes
        QVERIFY(r.hay && r.hayAntes);
        QCOMPARE(r.mes, QDate(2026, 11, 1));
        QCOMPARE(r.subio.nombre, QString("Supermercado"));
        QCOMPARE(r.subio.diferencia(), 3000000);
        QCOMPARE(r.bajo.nombre, QString("Vestimenta"));
        QCOMPARE(r.bajo.diferencia(), -2000000);
        QCOMPARE(r.mayorMonto, 5000000);
        QCOMPARE(r.diaCaro, QDate(2026, 11, 8));
        QCOMPARE(r.diaTotal, 7500000);
        QCOMPARE(r.diaGastos, 2);

        TextosResumenMes t = textosResumenMes(r);
        QCOMPARE(t.titulo, QString("Tu noviembre en cinco tarjetas"));
        QCOMPARE(t.mes, QString("Noviembre 2026"));
        QCOMPARE(t.tarjetas.size(), 5);
        QCOMPARE(t.tarjetas[0].renglon, QString("$ 30.000,00 más que en octubre"));
        QCOMPARE(t.tarjetas[0].detalle, QString("De $ 65.000,00 a $ 95.000,00 (+46 %)"));
        QCOMPARE(t.tarjetas[0].signoRenglon, -1);
        QCOMPARE(t.tarjetas[1].renglon, QString("$ 20.000,00 menos que en octubre"));
        QCOMPARE(t.tarjetas[1].signoRenglon, 1);
        QCOMPARE(t.tarjetas[2].valor, QString("$ 50.000,00"));
        QCOMPARE(t.tarjetas[2].renglon, QString("Supermercado: Coto"));
        QCOMPARE(t.tarjetas[2].detalle, QString("Domingo 8 de noviembre"));
        QCOMPARE(t.tarjetas[3].valor, QString("Domingo 8"));
        QCOMPARE(t.tarjetas[3].renglon, QString("$ 75.000,00 en 2 gastos"));
        QCOMPARE(t.tarjetas[3].detalle, QString("El 57 % de lo que gastaste en el mes"));
        QCOMPARE(t.tarjetas[4].valor, QString("+$ 370.000,00"));
        QCOMPARE(t.tarjetas[4].renglon, QString("El 74 % de lo que entró"));
        QCOMPARE(t.tarjetas[4].detalle, QString("Entraron $ 500.000,00 y gastaste $ 130.000,00"));

        // El primer mes no tiene contra qué compararse, y no hubo ingresos
        t = textosResumenMes(c.resumenMes({2026, 10, 1}, hoy));
        QCOMPARE(t.tarjetas[0].valor, QString("Sin comparación"));
        QCOMPARE(t.tarjetas[1].detalle, QString("En septiembre no hay gastos anotados"));
        QCOMPARE(t.tarjetas[4].renglon, QString("En octubre no hay ingresos anotados"));
        QCOMPARE(t.tarjetas[4].signoValor, -1);

        // Una transferencia no es un gasto; y mirando una cuenta, es de esa cuenta
        const Resultado banco = c.crearCuentaDinero("Banco");
        QVERIFY(banco.ok);
        Transferencia tr;
        tr.fecha = QDate(2026, 11, 20);
        tr.desde = c.cuentaPrincipal();
        tr.hasta = banco.id;
        tr.monto = 30000000;
        QVERIFY(c.guardarTransferencia(tr).ok);
        QCOMPARE(c.resumenMes({2026, 11, 1}, hoy).mayorMonto, 5000000);
        c.verCuenta(banco.id);
        QVERIFY(!c.resumenMes({2026, 11, 1}, hoy).hay);
        c.verCuenta(0);

        // Lo borrado no cuenta
        for (const Movimiento& m : c.movimientos({2026, 11, 8}, {2026, 11, 8})) QVERIFY(c.eliminarMovimiento(m.id).ok);
        r = c.resumenMes({2026, 11, 1}, hoy);
        QCOMPARE(r.diaCaro, QDate(2026, 11, 30));
        QCOMPARE(r.bajo.nombre, QString("Vestimenta"));            // en noviembre ya no hay nada en Vestimenta
        QCOMPARE(textosResumenMes(r).tarjetas[1].detalle, QString("En noviembre no gastaste en esto"));
        QCOMPARE(textosResumenMes(r).tarjetas[0].valor, QString("Nada"));

        QVERIFY(!c.resumenMes(QDate(), hoy).hay);
        QVERIFY(textosResumenMes({}).titulo.isEmpty());
    }

    void importarConCuenta()
    {
        Cuentas c(":memory:");
        FilaImportada a = fila({2026, 11, 1}, Tipo::Gasto, "Supermercado", 1000);
        a.cuenta = "Mercado Pago";
        FilaImportada b = fila({2026, 11, 2}, Tipo::Gasto, "Supermercado", 2000);     // sin cuenta: la principal
        const ResultadoImportacion vista = c.previsualizarImportacion({a, b});
        QCOMPARE(vista.cuentasNuevas, QStringList{"Mercado Pago"});
        QCOMPARE(c.cuentasDinero().size(), 1);                     // la vista previa no crea nada
        QCOMPARE(c.importar({a, b}).nuevos, 2);
        QCOMPARE(c.cuentasDinero().size(), 2);
        QStringList cuentas;
        for (const Movimiento& m : c.movimientos()) cuentas << m.cuenta;
        QCOMPARE(cuentas, (QStringList{"Principal", "Mercado Pago"}));
    }

    // ---- 2.8.0: transferencias, etiquetas, respaldo automático, búsqueda por monto y comparación de períodos
    void transferenciasNoSonIngresoNiGasto()
    {
        Cuentas c(":memory:");
        const qint64 principal = c.cuentaPrincipal();
        const qint64 banco = c.crearCuentaDinero("Banco", 100000).id;
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 1}, "Sueldo", Tipo::Ingreso, 500000)).ok);   // en la principal

        Transferencia t;
        t.fecha = QDate(2026, 11, 5);
        t.desde = principal;
        t.hasta = banco;
        t.monto = 200000;
        t.descripcion = "Depósito";
        QVERIFY(!c.guardarTransferencia([&] { Transferencia x = t; x.hasta = principal; return x; }()).ok);   // misma cuenta
        QVERIFY(!c.guardarTransferencia([&] { Transferencia x = t; x.monto = 0; return x; }()).ok);
        const Resultado r = c.guardarTransferencia(t);
        QVERIFY2(r.ok, qPrintable(r.error));

        // No cuenta en los totales, las tortas ni los totales por mes o año...
        QCOMPARE(c.totales({2026, 11, 1}, {2026, 11, 30}).ingresos, Centavos(500000));
        QCOMPARE(c.totales({2026, 11, 1}, {2026, 11, 30}).gastos, Centavos(0));
        QCOMPARE(c.totalesPorCategoria({2026, 11, 1}, {2026, 11, 30}, Tipo::Gasto).size(), 0);
        QCOMPARE(c.totalesPorMes(2026)[10].gastos, Centavos(0));
        QCOMPARE(c.totalesPorAnio().first().second.ingresos, Centavos(500000));
        // ...ni aparece entre las categorías para elegir
        for (const Categoria& k : c.categorias()) QVERIFY2(!k.nombre.startsWith("Transferencia"), qPrintable(k.nombre));
        QVERIFY(!c.crearCategoria("Transferencia entre cuentas", Tipo::Gasto).ok);   // nombre reservado (ya existe)
        QVERIFY(c.crearCategoria("Transferencia", Tipo::Gasto).ok);                   // una propia, aparte

        // ...pero mueve la plata: cada cuenta con su saldo y, todas juntas, lo mismo que antes
        const auto saldoDe = [&c](qint64 id) { for (const CuentaDinero& k : c.cuentasDinero()) if (k.id == id) return k.saldo; return Centavos(-1); };
        QCOMPARE(saldoDe(principal), Centavos(500000 - 200000));
        QCOMPARE(saldoDe(banco), Centavos(100000 + 200000));
        QCOMPARE(c.saldo(QDate(2026, 12, 1)), Centavos(600000));
        c.verCuenta(banco);
        QCOMPARE(c.saldo(QDate(2026, 12, 1)), Centavos(300000));
        QCOMPARE(c.totales({}, {}).ingresos, Centavos(0));            // mirando el banco: tampoco es un ingreso
        c.verCuenta(0);

        // Las dos mitades en la lista, cada una sabe de qué cuenta es la otra
        const QList<Movimiento> lista = c.movimientos({2026, 11, 5}, {2026, 11, 5});
        QCOMPARE(lista.size(), 2);
        for (const Movimiento& m : lista) {
            QVERIFY(m.transferencia);
            QCOMPARE(m.descripcion, QString("Depósito"));
            if (m.tipo == Tipo::Gasto) {
                QCOMPARE(m.cuentaId, principal);
                QCOMPARE(textoCategoria(m), QString("Transferencia a Banco"));
            } else {
                QCOMPARE(m.cuentaId, banco);
                QCOMPARE(textoCategoria(m), QString("Transferencia desde Principal"));
            }
        }
        // Se lee igual desde cualquiera de las dos mitades
        const auto leida = c.transferencia(lista.last().id);
        QVERIFY(leida.has_value());
        QCOMPARE(leida->desde, principal);
        QCOMPARE(leida->hasta, banco);
        QCOMPARE(leida->monto, Centavos(200000));
        QVERIFY(!c.transferencia(c.movimientos({2026, 11, 1}, {2026, 11, 1}).first().id).has_value());   // un ingreso común

        // Editar cambia las dos mitades
        Transferencia e = *leida;
        e.monto = 150000;
        e.desde = banco;
        e.hasta = principal;
        QVERIFY(c.guardarTransferencia(e).ok);
        QCOMPARE(c.movimientos().size(), 3);
        QCOMPARE(saldoDe(principal), Centavos(500000 + 150000));
        QCOMPARE(saldoDe(banco), Centavos(100000 - 150000));
        // No se puede editar como un movimiento común (su categoría no se elige)
        Movimiento comun = *c.movimiento(lista.first().id);
        QVERIFY(!c.actualizarMovimiento(comun).ok);

        // Eliminar una mitad borra las dos; restaurar las devuelve a las dos
        QVERIFY(c.eliminarMovimiento(lista.first().id).ok);
        QCOMPARE(c.movimientos().size(), 1);
        QCOMPARE(saldoDe(banco), Centavos(100000));
        QVERIFY(c.restaurarMovimiento(lista.first().id).ok);
        QCOMPARE(c.movimientos().size(), 3);
        QCOMPARE(saldoDe(banco), Centavos(100000 - 150000));
    }

    void transferenciasEnElCsv()
    {
        Cuentas c(":memory:");
        const qint64 banco = c.crearCuentaDinero("Banco").id;
        Transferencia t;
        t.fecha = QDate(2026, 11, 5);
        t.desde = c.cuentaPrincipal();
        t.hasta = banco;
        t.monto = 5000;
        QVERIFY(c.guardarTransferencia(t).ok);
        QList<Movimiento> lista = c.movimientos();
        std::reverse(lista.begin(), lista.end());
        const LecturaCsv csv = leerCsv(movimientosACsv(lista));
        QVERIFY(csv.ok);
        QCOMPARE(csv.filas.size(), 2);

        // En otra base vuelven a ser transferencias (no ingresos ni gastos) y los saldos dan igual
        Cuentas otra(":memory:");
        const ResultadoImportacion r = otra.importar(csv.filas);
        QCOMPARE(r.nuevos, 2);
        QVERIFY(r.categoriasNuevas.isEmpty());
        QCOMPARE(otra.totales({}, {}).gastos, Centavos(0));
        QCOMPARE(otra.saldo(QDate(2026, 12, 1)), Centavos(0));
        for (const CuentaDinero& k : otra.cuentasDinero()) QCOMPARE(k.saldo, k.principal ? Centavos(-5000) : Centavos(5000));
        QCOMPARE(otra.importar(csv.filas).repetidos, 2);              // no duplica

        // Una mitad suelta (vino del CSV) se edita y queda una transferencia entera
        const Movimiento suelta = otra.movimientos().first();
        QVERIFY(suelta.transferencia);
        QCOMPARE(textoCategoria(suelta), QString("Transferencia"));
        auto te = otra.transferencia(suelta.id);
        QVERIFY(te.has_value());
        te->desde = otra.cuentaPrincipal();
        te->hasta = otra.cuentasDinero().last().id;
        QVERIFY(otra.guardarTransferencia(*te).ok);
        QCOMPARE(otra.movimientos().size(), 3);                        // la suelta se reemplazó por dos
    }

    void totalesPorEtiqueta()
    {
        QCOMPARE(etiquetasDe("Pasajes #vacaciones #2026 y #Vacaciones otra vez"), (QStringList{"#vacaciones", "#2026"}));
        QCOMPARE(etiquetasDe("sin etiquetas, ni un precio #"), QStringList());
        QCOMPARE(etiquetasDe("#auto-nuevo"), QStringList{"#auto-nuevo"});
        QCOMPARE(etiquetasDe("Pañales #bebé"), QStringList{"#bebé"});

        Cuentas c(":memory:");
        QVERIFY(c.crearMovimiento(mov(c, {2026, 1, 3}, "Transporte", Tipo::Gasto, 30000, "Micro #vacaciones")).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 1, 5}, "Supermercado", Tipo::Gasto, 20000, "Compras #Vacaciones #playa")).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 1, 9}, "Ingresos Varios", Tipo::Ingreso, 5000, "Devolución #vacaciones")).ok);
        QVERIFY(c.crearMovimiento(mov(c, {2026, 2, 1}, "Supermercado", Tipo::Gasto, 99900, "#vacaciones de otro mes")).ok);
        const QList<TotalEtiqueta> enero = c.totalesPorEtiqueta({2026, 1, 1}, {2026, 1, 31});
        QCOMPARE(enero.size(), 2);
        QCOMPARE(enero[0].nombre, QString("#vacaciones"));
        QCOMPARE(enero[0].gastos, Centavos(50000));
        QCOMPARE(enero[0].ingresos, Centavos(5000));
        QCOMPARE(enero[0].movimientos, 3);
        QCOMPARE(enero[1].nombre, QString("#playa"));
        QCOMPARE(c.totalesPorEtiqueta({}, {}).first().gastos, Centavos(149900));
    }

    void respaldoAutomaticoDiarioConLasUltimasSiete()
    {
        QTemporaryDir dir;
        Cuentas c(dir.filePath("cuentas.db"));
        QVERIFY(c.crearMovimiento(mov(c, {2026, 11, 1}, "Sueldo", Tipo::Ingreso, 1000)).ok);
        const QString carpeta = Cuentas::carpetaRespaldos(c.ruta());
        QCOMPARE(carpeta, dir.filePath("respaldos"));
        ResultadoRespaldo r = c.respaldoAutomatico(carpeta, {2026, 11, 1});
        QVERIFY2(r.ok, qPrintable(r.error));
        QVERIFY(r.hecha);
        QVERIFY(QFile::exists(dir.filePath("respaldos/cuentas-2026-11-01.db")));
        QVERIFY(!c.respaldoAutomatico(carpeta, {2026, 11, 1}).hecha);  // una por día
        {
            Cuentas copia(r.ruta);                                     // la copia se abre y tiene los datos
            QCOMPARE(copia.movimientos().size(), 1);
        }
        // Diez días seguidos: quedan las últimas siete (y lo que no es una copia no se toca)
        QFile otro(dir.filePath("respaldos/notas.txt"));
        QVERIFY(otro.open(QIODevice::WriteOnly));
        otro.close();
        int borradas = 0;
        for (int d = 2; d <= 10; ++d) borradas += c.respaldoAutomatico(carpeta, {2026, 11, d}).borradas;
        QCOMPARE(borradas, 3);
        const QStringList quedan = QDir(carpeta).entryList({"cuentas-*.db"}, QDir::Files, QDir::Name);
        QCOMPARE(quedan.size(), 7);
        QCOMPARE(quedan.first(), QString("cuentas-2026-11-04.db"));
        QCOMPARE(quedan.last(), QString("cuentas-2026-11-10.db"));
        QVERIFY(QFile::exists(dir.filePath("respaldos/notas.txt")));
        QVERIFY(QDir(carpeta).entryList({"*.tmp"}, QDir::Files).isEmpty());

        Cuentas memoria(":memory:");                                   // en memoria (pruebas): nada
        QVERIFY(!memoria.respaldoAutomatico(dir.filePath("otra"), {2026, 11, 1}).hecha);
        QVERIFY(!QDir(dir.filePath("otra")).exists());
    }

    void busquedaPorMonto()
    {
        const auto f = [](const QString& s) { return interpretarFiltroMonto(s); };
        QVERIFY(!f("15000").has_value());                              // suelto: se busca como texto
        QVERIFY(!f("coto").has_value());
        QVERIFY(f("1000-2000")->coincide(150000));
        QVERIFY(f("2000-1000")->coincide(100000));                     // al revés también
        QVERIFY(!f("1000-2000")->coincide(200001));
        QVERIFY(f("<3000")->coincide(299999));
        QVERIFY(!f("<3000")->coincide(300000));
        QVERIFY(f("<=3.000,50")->coincide(300050));
        QVERIFY(!f(">2000")->coincide(200000));
        QVERIFY(f(">=2000")->coincide(200000));
        QVERIFY(!f(">abc").has_value());

        Movimiento m;
        m.fecha = QDate(2026, 3, 10);
        m.categoria = "Supermercado";
        m.descripcion = "Coto #mensual";
        m.monto = 1543050;
        m.cuenta = "Banco";
        const QString texto = textoBusqueda(m);
        QVERIFY(Busqueda("coto").coincide(texto, m.monto));
        QVERIFY(Busqueda("SUPER >10000").coincide(texto, m.monto));
        QVERIFY(!Busqueda("super >20000").coincide(texto, m.monto));
        QVERIFY(Busqueda("15.430,50").coincide(texto, m.monto));
        QVERIFY(Busqueda("#mensual 15000-16000").coincide(texto, m.monto));
        QVERIFY(Busqueda("banco").coincide(texto, m.monto));
        QVERIFY(Busqueda("").vacia());
    }

    void periodoAnteriorYVariacion()
    {
        using P = QPair<QDate, QDate>;
        QCOMPARE(periodoAnterior({2026, 3, 1}, {2026, 3, 31}), (P{{2026, 2, 1}, {2026, 2, 28}}));
        QCOMPARE(periodoAnterior({2026, 1, 1}, {2026, 1, 31}), (P{{2025, 12, 1}, {2025, 12, 31}}));
        QCOMPARE(periodoAnterior({2026, 1, 1}, {2026, 12, 31}), (P{{2025, 1, 1}, {2025, 12, 31}}));
        QCOMPARE(periodoAnterior({2026, 3, 11}, {2026, 3, 20}), (P{{2026, 3, 1}, {2026, 3, 10}}));
        QCOMPARE(periodoAnterior({}, {}), P());
        // ‹ › en «Entre fechas»: meses enteros se corren por meses; lo demás, por días
        QCOMPARE(rangoMovido({2026, 11, 1}, {2026, 11, 30}, -1), (P{{2026, 10, 1}, {2026, 10, 31}}));
        QCOMPARE(rangoMovido({2026, 1, 1}, {2026, 1, 31}, 1), (P{{2026, 2, 1}, {2026, 2, 28}}));
        QCOMPARE(rangoMovido({2026, 9, 1}, {2026, 11, 30}, -1), (P{{2026, 6, 1}, {2026, 8, 31}}));
        QCOMPARE(rangoMovido({2024, 1, 1}, {2024, 12, 31}, 1), (P{{2025, 1, 1}, {2025, 12, 31}}));
        QCOMPARE(rangoMovido({2026, 3, 11}, {2026, 3, 20}, -1), (P{{2026, 3, 1}, {2026, 3, 10}}));
        QCOMPARE(rangoMovido({2025, 3, 1}, {2025, 4, 15}, -1), (P{{2025, 1, 14}, {2025, 2, 28}}));
        QCOMPARE(nombrePeriodo({2026, 10, 1}, {2026, 10, 31}), QString("octubre 2026"));
        QCOMPARE(nombrePeriodo({2025, 1, 1}, {2025, 12, 31}), QString("2025"));
        QCOMPARE(nombrePeriodo({2026, 3, 1}, {2026, 4, 15}), QString("1/3/2026 al 15/4/2026"));
        QCOMPARE(textoVariacion(11200, 10000), QString("+12 %"));
        QCOMPARE(textoVariacion(9500, 10000), QString("−5 %"));
        QCOMPARE(textoVariacion(10000, 10000), QString("igual"));
        QCOMPARE(textoVariacion(10000, 0), QString());
        QCOMPARE(signoVariacion(11200, 10000), 1);
        QCOMPARE(signoVariacion(9500, 10000), -1);
        QCOMPARE(signoVariacion(5, 0), 0);
    }
};

QTEST_MAIN(TstDb)
#include "tst_db.moc"
