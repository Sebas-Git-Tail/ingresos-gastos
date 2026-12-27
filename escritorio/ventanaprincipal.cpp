#include "ventanaprincipal.h"
#include "Piezas.h"
#include "Tema.h"
#include "ui_main.h"
#include "csv.h"
#include "dialogocategorias.h"
#include "dialogocuentas.h"
#include "dialogofijos.h"
#include "dialogofechas.h"
#include "dialogomes.h"
#include "dialogomovimiento.h"
#include "dialogosincronizacion.h"
#include "dialogotransferencia.h"
#include "reportes.h"
#include "sincronizacion.h"
#include "dinero.h"
#include "graficos.h"
#include <QCloseEvent>
#include <QComboBox>
#include <QFile>
#include <QFileDialog>
#include <QFileInfo>
#include <QHeaderView>
#include <QInputDialog>
#include <QMenu>
#include "PanelApps.h"
#include "VentanaNovedades.h"
#include <QMessageBox>
#include <QPainter>
#include <QSaveFile>
#include <QBoxLayout>
#include <QSettings>
#include <QShortcut>
#include <QStackedWidget>
#include <QSortFilterProxyModel>
#include <QStandardItemModel>
#include <QStandardPaths>
#include <QTimer>

namespace {

enum Columna { ColFecha, ColTipo, ColCategoria, ColDescripcion, ColMonto, COLUMNAS };
constexpr int RolId = Qt::UserRole + 1;        // id del movimiento (en la columna Fecha)
constexpr int RolOrden = Qt::UserRole + 2;     // valor para ordenar
constexpr int RolBusqueda = Qt::UserRole + 3;  // texto normalizado para el buscador
constexpr int RolTipo = Qt::UserRole + 4;      // 0 = ingreso, 1 = gasto, 2 = transferencia
constexpr int RolMonto = Qt::UserRole + 5;     // monto (positivo), para buscar «1000-5000» o «>20000»

QIcon muestraColor(const QColor& color)
{
    QPixmap px(12, 12);
    px.fill(Qt::transparent);
    QPainter p(&px);
    p.setRenderHint(QPainter::Antialiasing);
    p.setPen(Qt::NoPen);
    p.setBrush(color);
    p.drawRoundedRect(QRectF(0.5, 0.5, 11, 11), 2.5, 2.5);
    return QIcon(px);
}

QColor colorCategoria(const TemaGrafico& tema, int color)
{
    return tema.serie[std::clamp(color, 0, 7)];
}

QTableWidgetItem* celda(const QString& texto, bool numero = false, bool negrita = false)
{
    auto* it = new QTableWidgetItem(texto);
    if (numero) it->setTextAlignment(Qt::AlignRight | Qt::AlignVCenter);
    if (negrita) {
        QFont f = it->font();
        f.setBold(true);
        it->setFont(f);
    }
    return it;
}

// Montos de color: verde lo que suma (ingresos, saldo y resultado positivos), rojo lo que resta (gastos, negativos)
QColor colorMonto(Centavos c)
{
    const tema::Colores& col = tema::colores();
    return c > 0 ? col.ok : c < 0 ? col.error : col.texto;
}

void pintarMonto(QLabel* label, Centavos c)
{
    label->setStyleSheet(QStringLiteral("QLabel { color: %1; }").arg(colorMonto(c).name()));
}

QTableWidgetItem* celdaMonto(const QString& texto, Centavos c, bool negrita = false)
{
    auto* it = celda(texto, true, negrita);
    it->setForeground(colorMonto(c));
    return it;
}

void ajustarTabla(QTableWidget* t)
{
    t->verticalHeader()->setVisible(false);
    t->horizontalHeader()->setSectionResizeMode(QHeaderView::ResizeToContents);   // que nunca se corten los montos
    t->horizontalHeader()->setStretchLastSection(true);
}

bool leerArchivo(const QString& ruta, LecturaCsv* lectura, QString* error)
{
    QFile f(ruta);
    if (!f.open(QIODevice::ReadOnly)) {
        if (error) *error = QObject::tr("No se pudo abrir el archivo: %1").arg(f.errorString());
        return false;
    }
    *lectura = leerCsv(decodificarArchivo(f.readAll()));
    if (!lectura->ok) {
        if (error) *error = lectura->error;
        return false;
    }
    return true;
}

// El último mes cerrado que ya se miró (o cuyo aviso se cerró), como «2026-11»: no se vuelve a ofrecer solo
QString claveMes(const QDate& mes) { return mes.toString(QStringLiteral("yyyy-MM")); }
bool resumenVisto(const QDate& mes) { return QSettings().value(QStringLiteral("resumen/visto")).toString() >= claveMes(mes); }
void marcarResumenVisto(const QDate& mes)
{
    if (!resumenVisto(mes)) QSettings().setValue(QStringLiteral("resumen/visto"), claveMes(mes));
}

} // namespace

/** Buscador (palabras, #etiquetas y montos: «1000-5000», «>20000») y filtro por tipo de la tabla de movimientos. */
class FiltroMovimientos : public QSortFilterProxyModel
{
public:
    using QSortFilterProxyModel::QSortFilterProxyModel;

    void setTexto(const QString& t)
    {
        beginFilterChange();
        busqueda_ = Busqueda(t);
        endFilterChange(QSortFilterProxyModel::Direction::Rows);
    }
    void setTipo(int t)                      // 0 = ingresos y gastos, 1 = ingresos, 2 = gastos, 3 = transferencias
    {
        beginFilterChange();
        tipo_ = t;
        endFilterChange(QSortFilterProxyModel::Direction::Rows);
    }

protected:
    bool filterAcceptsRow(int fila, const QModelIndex& padre) const override
    {
        const QModelIndex i = sourceModel()->index(fila, ColFecha, padre);
        const int tipo = i.data(RolTipo).toInt();
        if (tipo_ == 1 && tipo != 0) return false;
        if (tipo_ == 2 && tipo != 1) return false;
        if (tipo_ == 3 && tipo != 2) return false;
        return busqueda_.coincide(i.data(RolBusqueda).toString(), i.data(RolMonto).toLongLong());
    }

private:
    Busqueda busqueda_;
    int tipo_ = 0;
};

// ======================================================================

VentanaPrincipal::VentanaPrincipal(Cuentas& cuentas, QWidget* parent)
    : QMainWindow(parent), ui(std::make_unique<Ui::MainWindow>()), cuentas_(cuentas)
{
    ui->setupUi(this);
    const QDate hoy = QDate::currentDate();
    periodo_ = QDate(hoy.year(), hoy.month(), 1);

    // Tabla de movimientos
    modelo_ = new QStandardItemModel(0, COLUMNAS, this);
    modelo_->setHorizontalHeaderLabels({tr("Fecha"), tr("Tipo"), tr("Categoría"), tr("Descripción"), tr("Monto")});
    modelo_->horizontalHeaderItem(ColMonto)->setTextAlignment(Qt::AlignRight | Qt::AlignVCenter);
    filtro_ = new FiltroMovimientos(this);
    filtro_->setSourceModel(modelo_);
    filtro_->setSortRole(RolOrden);
    ui->tablaMovimientos->setModel(filtro_);
    ui->tablaMovimientos->verticalHeader()->setVisible(false);
    ui->tablaMovimientos->horizontalHeader()->setSectionResizeMode(QHeaderView::Interactive);
    ui->tablaMovimientos->horizontalHeader()->setSectionResizeMode(ColDescripcion, QHeaderView::Stretch);
    ui->tablaMovimientos->setColumnWidth(ColFecha, 110);
    ui->tablaMovimientos->setColumnWidth(ColTipo, 90);
    ui->tablaMovimientos->setColumnWidth(ColCategoria, 170);
    ui->tablaMovimientos->setColumnWidth(ColMonto, 150);
    ui->tablaMovimientos->sortByColumn(ColFecha, Qt::DescendingOrder);

    for (QTableWidget* t : {ui->tablaMeses, ui->tablaCategorias, ui->tablaAnios}) ajustarTabla(t);
    armarEstilo();

    // Señales
    connect(ui->btnAnterior, &QToolButton::clicked, this, [this] { moverPeriodo(-1); });
    connect(ui->btnSiguiente, &QToolButton::clicked, this, [this] { moverPeriodo(+1); });
    connect(ui->btnHoy, &QPushButton::clicked, this, [this] { setPeriodo(QDate::currentDate()); });
    // «Recién pedido»: al elegir «Entre fechas…» llegan currentIndexChanged y después activated; el diálogo se abre una vez
    auto rangoRecienPedido = std::make_shared<bool>(false);
    connect(ui->comboVista, qOverload<int>(&QComboBox::currentIndexChanged), this, [this, rangoRecienPedido](int i) {
        if (Vista(i) != Vista::Rango) {
            setVista(Vista(i));
            return;
        }
        pedirRango();                                    // pide las fechas (si se cancela, vuelve a lo de antes)
        *rangoRecienPedido = true;
        QTimer::singleShot(0, this, [rangoRecienPedido] { *rangoRecienPedido = false; });
    });
    // Volver a elegir «Entre fechas…» estando ahí no cambia el índice: igual pide otras fechas
    connect(ui->comboVista, qOverload<int>(&QComboBox::activated), this, [this, rangoRecienPedido](int i) {
        if (Vista(i) == Vista::Rango && vista_ == Vista::Rango && !*rangoRecienPedido) pedirRango();
    });
    connect(ui->btnNuevoIngreso, &QPushButton::clicked, this, &VentanaPrincipal::nuevoIngreso);
    connect(ui->btnNuevoGasto, &QPushButton::clicked, this, &VentanaPrincipal::nuevoGasto);
    connect(ui->btnNuevaTransferencia, &QPushButton::clicked, this, &VentanaPrincipal::nuevaTransferencia);
    connect(ui->btnEditar, &QPushButton::clicked, this, &VentanaPrincipal::editarSeleccionado);
    connect(ui->btnEliminar, &QPushButton::clicked, this, &VentanaPrincipal::eliminarSeleccionados);
    connect(ui->tablaMovimientos, &QTableView::doubleClicked, this, &VentanaPrincipal::editarSeleccionado);
    connect(ui->tablaMovimientos, &QTableView::customContextMenuRequested, this, &VentanaPrincipal::menuContextual);
    connect(ui->tablaMovimientos->selectionModel(), &QItemSelectionModel::selectionChanged,
            this, &VentanaPrincipal::actualizarBotones);
    connect(ui->inputBuscar, &QLineEdit::textChanged, this, [this](const QString& t) {
        filtro_->setTexto(t);
        cargarTarjetas();
    });
    connect(ui->comboFiltroTipo, qOverload<int>(&QComboBox::currentIndexChanged), this, [this](int i) {
        filtro_->setTipo(i);
        cargarTarjetas();
    });
    connect(ui->graficoBarras, &GraficoBarras::grupoClicado, this, &VentanaPrincipal::clicEnBarras);

    connect(ui->actionCategorias, &QAction::triggered, this, &VentanaPrincipal::abrirCategorias);
    connect(ui->actionCuentas, &QAction::triggered, this, &VentanaPrincipal::abrirCuentas);
    connect(ui->actionFijos, &QAction::triggered, this, &VentanaPrincipal::abrirFijos);
    connect(ui->comboCuenta, qOverload<int>(&QComboBox::activated), this, [this](int i) {
        cuentas_.verCuenta(ui->comboCuenta->itemData(i).toLongLong());
        QSettings().setValue(QStringLiteral("ventana/cuenta"), cuentas_.cuentaVista());
        refrescar();
    });
    connect(ui->labelAvisos, &QLabel::linkActivated, this, [this] { abrirCategorias(); });
    connect(ui->btnVerResumen, &QToolButton::clicked, this, &VentanaPrincipal::abrirResumen);
    connect(ui->btnCerrarResumen, &QToolButton::clicked, this, [this] {
        marcarResumenVisto(resumen_.mes);
        cargarResumen();
    });
    connect(ui->actionSaldoInicial, &QAction::triggered, this, &VentanaPrincipal::pedirSaldoInicial);
    connect(ui->actionImportar, &QAction::triggered, this, &VentanaPrincipal::pedirImportar);
    connect(ui->actionExportar, &QAction::triggered, this, &VentanaPrincipal::pedirExportar);
    connect(ui->actionBackup, &QAction::triggered, this, &VentanaPrincipal::pedirBackup);
    connect(ui->actionAcerca, &QAction::triggered, this, &VentanaPrincipal::acercaDe);
    connect(ui->actionSincronizar, &QAction::triggered, this, &VentanaPrincipal::abrirSincronizacion);

    // Sincronización con el celular: si se dejó activada, arranca sola
    servidor_ = new ServidorSinc(cuentas_, this);
    connect(servidor_, &ServidorSinc::sincronizado, this, [this](const QString& nombre, int recibidas, int enviadas) {
        refrescar();
        statusBar()->showMessage(tr("Sincronizado con %1: recibidos %2, enviados %3").arg(nombre).arg(recibidas).arg(enviadas), 10000);
    });
    connect(servidor_, &ServidorSinc::emparejado, this, [this](const QString& nombre) {
        statusBar()->showMessage(tr("«%1» quedó emparejado").arg(nombre), 10000);
    });
    connect(servidor_, &ServidorSinc::fallo, this, [this](const QString& mensaje) {
        statusBar()->showMessage(tr("Sincronización: %1").arg(mensaje), 10000);
    });
    if (QSettings().value(QStringLiteral("sinc/activa"), false).toBool()) {
        QString error;
        if (!DialogoSincronizacion::activar(*servidor_, true, &error))
            statusBar()->showMessage(tr("No se pudo activar la sincronización: %1").arg(error), 10000);
    }

    armarMenu();
    armarAtajos();
    leerConfiguracion();
    // La cuenta que se estaba mirando (si todavía existe)
    const qint64 cuenta = QSettings().value(QStringLiteral("ventana/cuenta"), 0).toLongLong();
    for (const CuentaDinero& c : cuentas_.cuentasDinero()) if (c.id == cuenta) cuentas_.verCuenta(cuenta);
    // Movimientos fijos y copia automática de la base: al abrir y cada hora (por si queda abierto de un día para otro)
    cargarFijos();
    respaldar();
    auto* reloj = new QTimer(this);
    connect(reloj, &QTimer::timeout, this, [this] {
        if (cargarFijos() > 0 || diaCargado_ != QDate::currentDate()) refrescar();
        respaldar();
    });
    reloj->start(60 * 60 * 1000);
    refrescar();
}

ResultadoRespaldo VentanaPrincipal::respaldar()
{
    const ResultadoRespaldo r = cuentas_.respaldoAutomatico(Cuentas::carpetaRespaldos(cuentas_.ruta()));
    if (!r.ok) statusBar()->showMessage(tr("No se pudo hacer la copia automática: %1").arg(r.error), 10000);
    return r;
}

int VentanaPrincipal::cargarFijos()
{
    const int n = cuentas_.generarRecurrentes();
    if (n > 0) statusBar()->showMessage(tr("Se cargaron %n movimiento(s) fijo(s)", nullptr, n), 10000);
    return n;
}

VentanaPrincipal::~VentanaPrincipal() = default;

// ---------------------------------------------------------------- menú y atajos

void VentanaPrincipal::armarMenu()
{
    auto* menu = new QMenu(this);
    menu->addAction(ui->actionCategorias);
    menu->addAction(ui->actionCuentas);
    menu->addAction(ui->actionFijos);
    menu->addAction(ui->actionSaldoInicial);
    menu->addSeparator();
    menu->addAction(ui->actionImportar);
    menu->addAction(ui->actionExportar);
    menu->addAction(ui->actionBackup);
    menu->addSeparator();
    menu->addAction(ui->actionSincronizar);
    menu->addSeparator();
    // Actualizar esta app e instalar las otras (comun/apps)
    menu->addAction(tr("Apps y actualizaciones…"), this, [this] { (new apps::DialogoApps(QStringLiteral("ingresos-gastos"), this))->show(); });
    // Qué cambió en cada versión y «Enviar informe de fallas» (comun/soporte)
    menu->addAction(tema::icono(QStringLiteral("regalo")), tr("Novedades…"), this, [this] { soporte::mostrarNovedades(this); });
    menu->addAction(ui->actionAcerca);
    QAction* salir = menu->addAction(QIcon::fromTheme(QStringLiteral("application-exit")), tr("Salir"));
    salir->setShortcut(QKeySequence::Quit);
    connect(salir, &QAction::triggered, this, &QWidget::close);
    addAction(salir);
    ui->btnMenu->setMenu(menu);
    ui->btnMenu->setStyleSheet(QStringLiteral("QToolButton::menu-indicator { image: none; }"));
    ui->btnMenu->setIcon(tema::icono(QStringLiteral("menu")));
    ui->btnMenu->setText(QString());
    // Al lado del menú: modo claro / oscuro (se recuerda)
    for (QBoxLayout* capa : findChildren<QBoxLayout*>()) {
        if (const int i = capa->indexOf(ui->btnMenu); i >= 0) {
            capa->insertWidget(i, tema::botonModo(this));
            break;
        }
    }

    // Íconos propios (comun/ui): se ven igual en Linux, Windows y sin tema de íconos
    ui->actionCategorias->setIcon(tema::icono(QStringLiteral("etiqueta")));
    ui->actionCuentas->setIcon(tema::icono(QStringLiteral("cuenta")));
    ui->actionFijos->setIcon(tema::icono(QStringLiteral("repetir")));
    ui->actionSaldoInicial->setIcon(tema::icono(QStringLiteral("dinero")));
    ui->actionImportar->setIcon(tema::icono(QStringLiteral("subir")));
    ui->actionExportar->setIcon(tema::icono(QStringLiteral("descargar")));
    ui->actionBackup->setIcon(tema::icono(QStringLiteral("respaldo")));
    ui->actionAcerca->setIcon(tema::icono(QStringLiteral("info")));
    ui->actionSincronizar->setIcon(tema::icono(QStringLiteral("sincronizar")));
    salir->setIcon(tema::icono(QStringLiteral("cerrar")));
    ui->actionImportar->setShortcut(QKeySequence::Open);
    ui->actionExportar->setShortcut(QKeySequence(Qt::CTRL | Qt::Key_E));
    for (QAction* a : {ui->actionCategorias, ui->actionSaldoInicial, ui->actionImportar, ui->actionExportar,
                       ui->actionBackup, ui->actionAcerca, ui->actionSincronizar})
        addAction(a);   // así los atajos andan aunque el menú esté cerrado
}

void VentanaPrincipal::armarAtajos()
{
    new QShortcut(QKeySequence(Qt::CTRL | Qt::Key_I), this, this, &VentanaPrincipal::nuevoIngreso);
    new QShortcut(QKeySequence(Qt::CTRL | Qt::Key_G), this, this, &VentanaPrincipal::nuevoGasto);
    new QShortcut(QKeySequence(Qt::CTRL | Qt::Key_T), this, this, &VentanaPrincipal::nuevaTransferencia);
    new QShortcut(QKeySequence::Find, this, this, [this] {
        ui->tabWidget->setCurrentWidget(ui->tabMovimientos);
        ui->inputBuscar->setFocus();
        ui->inputBuscar->selectAll();
    });
    new QShortcut(QKeySequence(Qt::ALT | Qt::Key_Left), this, this, [this] { moverPeriodo(-1); });
    new QShortcut(QKeySequence(Qt::ALT | Qt::Key_Right), this, this, [this] { moverPeriodo(+1); });
    auto* borrar = new QShortcut(QKeySequence::Delete, ui->tablaMovimientos);
    borrar->setContext(Qt::WidgetShortcut);
    connect(borrar, &QShortcut::activated, this, &VentanaPrincipal::eliminarSeleccionados);
    for (int tecla : {int(Qt::Key_Return), int(Qt::Key_Enter)}) {
        auto* editar = new QShortcut(QKeySequence(tecla), ui->tablaMovimientos);
        editar->setContext(Qt::WidgetShortcut);
        connect(editar, &QShortcut::activated, this, &VentanaPrincipal::editarSeleccionado);
    }
}

// ---------------------------------------------------------------- período

void VentanaPrincipal::setVista(Vista v)
{
    vista_ = v;
    if (ui->comboVista->currentIndex() != int(v)) {
        const QSignalBlocker b(ui->comboVista);
        ui->comboVista->setCurrentIndex(int(v));
    }
    refrescar();
}

void VentanaPrincipal::setPeriodo(const QDate& fecha)
{
    if (!fecha.isValid()) return;
    periodo_ = QDate(fecha.year(), fecha.month(), 1);
    if (vista_ == Vista::Rango) {                     // ir a una fecha (lo guardado, lo importado, «Hoy»): su mes
        setVista(Vista::Mes);
        return;
    }
    refrescar();
}

void VentanaPrincipal::moverPeriodo(int pasos)
{
    if (vista_ == Vista::Mes) setPeriodo(periodo_.addMonths(pasos));
    else if (vista_ == Vista::Anio) setPeriodo(periodo_.addYears(pasos));
    else if (vista_ == Vista::Rango) {
        const auto [desde, hasta] = rangoMovido(desdeRango_, hastaRango_, pasos);   // los mismos meses o días, antes o después
        verRango(desde, hasta);
    }
}

void VentanaPrincipal::verRango(const QDate& desde, const QDate& hasta)
{
    if (!desde.isValid() || !hasta.isValid()) return;
    desdeRango_ = std::min(desde, hasta);
    hastaRango_ = std::max(desde, hasta);
    periodo_ = QDate(desdeRango_.year(), desdeRango_.month(), 1);
    setVista(Vista::Rango);
}

void VentanaPrincipal::pedirRango()
{
    const auto [desde, hasta] = rango();
    DialogoFechas d(DialogoFechas::Modo::Rango, textoPeriodo(), desde.isValid() ? desde : desdeRango_,
                    hasta.isValid() ? hasta : hastaRango_, this);
    if (d.exec() == QDialog::Accepted) {
        verRango(d.desde(), d.hasta());
        return;
    }
    const QSignalBlocker b(ui->comboVista);              // cancelado: el combo vuelve a lo que se estaba viendo
    ui->comboVista->setCurrentIndex(int(vista_));
}

QPair<QDate, QDate> VentanaPrincipal::rango() const
{
    switch (vista_) {
    case Vista::Mes: return {periodo_, periodo_.addMonths(1).addDays(-1)};
    case Vista::Anio: return {QDate(periodo_.year(), 1, 1), QDate(periodo_.year(), 12, 31)};
    case Vista::Rango:
        if (desdeRango_.isValid() && hastaRango_.isValid()) return {desdeRango_, hastaRango_};
        return {periodo_, periodo_.addMonths(1).addDays(-1)};   // sin fechas elegidas todavía: el mes
    case Vista::Todo: break;
    }
    return {QDate(), QDate()};
}

bool VentanaPrincipal::miraHoy() const
{
    const auto [desde, hasta] = rango();
    const QDate hoy = QDate::currentDate();
    return !desde.isValid() || !hasta.isValid() || (desde <= hoy && hoy <= hasta);
}

QString VentanaPrincipal::textoPeriodo() const
{
    switch (vista_) {
    case Vista::Mes: return QStringLiteral("%1 %2").arg(nombreMes(periodo_.month())).arg(periodo_.year());
    case Vista::Anio: return QString::number(periodo_.year());
    case Vista::Rango: {
        const auto [desde, hasta] = rango();
        return nombrePeriodo(desde, hasta);
    }
    case Vista::Todo: break;
    }
    return tr("Todos los movimientos");
}

// ---------------------------------------------------------------- carga de datos

void VentanaPrincipal::refrescar()
{
    diaCargado_ = QDate::currentDate();
    ui->labelPeriodo->setText(textoPeriodo());
    const bool navegable = vista_ != Vista::Todo;
    ui->btnAnterior->setEnabled(navegable);
    ui->btnSiguiente->setEnabled(navegable);
    ui->btnHoy->setEnabled(vista_ == Vista::Mes || vista_ == Vista::Anio);
    ui->btnAnterior->setToolTip(vista_ == Vista::Anio ? tr("Año anterior (Alt+←)")
                                : vista_ == Vista::Rango ? tr("Los mismos días, antes (Alt+←)") : tr("Mes anterior (Alt+←)"));
    ui->btnSiguiente->setToolTip(vista_ == Vista::Anio ? tr("Año siguiente (Alt+→)")
                                 : vista_ == Vista::Rango ? tr("Los mismos días, después (Alt+→)") : tr("Mes siguiente (Alt+→)"));

    cargarCuentas();
    cargarMovimientos();
    cargarTarjetas();
    cargarGraficos();
    cargarTotales();
    cargarAvisos();
    cargarResumen();
}

void VentanaPrincipal::cargarCuentas()
{
    const QList<CuentaDinero> lista = cuentas_.cuentasDinero();
    const QSignalBlocker b(ui->comboCuenta);
    ui->comboCuenta->clear();
    ui->comboCuenta->addItem(tr("Todas las cuentas"), 0);
    for (const CuentaDinero& c : lista) ui->comboCuenta->addItem(c.nombre, c.id);
    ui->comboCuenta->setCurrentIndex(qMax(0, ui->comboCuenta->findData(cuentas_.cuentaVista())));
    ui->comboCuenta->setVisible(lista.size() > 1);      // con una sola cuenta no hace falta elegir
    ui->btnNuevaTransferencia->setVisible(lista.size() > 1);   // ni hay a dónde transferir
}

void VentanaPrincipal::cargarAvisos()
{
    // El mes que se mira (en las vistas Año y Todo, el mes de hoy)
    const QDate mes = vista_ == Vista::Mes ? periodo_ : QDate::currentDate();
    QStringList pasados, cerca;
    for (const EstadoPresupuesto& p : cuentas_.presupuestos(mes.year(), mes.month())) {
        const QString texto = tr("%1: %2 % (%3 de %4)").arg(p.nombre.toHtmlEscaped()).arg(p.porcentaje())
                                  .arg(formatearPesos(p.gastado), formatearPesos(p.presupuesto));
        if (p.gastado > p.presupuesto) pasados << texto;
        else if (p.porcentaje() >= 80) cerca << texto;
    }
    if (pasados.isEmpty() && cerca.isEmpty()) {
        ui->labelAvisos->hide();
        return;
    }
    QString html;
    if (!pasados.isEmpty()) html += tr("Te pasaste del presupuesto en %1: %2").arg(nombreMes(mes.month()).toLower(), pasados.join(QStringLiteral(" · ")));
    if (!cerca.isEmpty()) html += (html.isEmpty() ? QString() : QStringLiteral("<br>")) + tr("Cerca del presupuesto: %1").arg(cerca.join(QStringLiteral(" · ")));
    ui->labelAvisos->setText(html + QStringLiteral(" — <a href=\"categorias\" style=\"color:%1\">Presupuestos</a>")
                                        .arg(tema::colores().acento.name()));
    ui->labelAvisos->show();
}

void VentanaPrincipal::cargarResumen()
{
    // En un mes que ya terminó está siempre. Mirando hoy, se ofrece el del mes que acaba de cerrar hasta que se lo
    // mira o se cierra el aviso.
    const QDate hoy = QDate::currentDate();
    const QDate esteMes(hoy.year(), hoy.month(), 1);
    const bool cerrado = vista_ == Vista::Mes && periodo_ < esteMes;
    QDate mes;
    if (cerrado) mes = periodo_;
    else if (miraHoy() && !resumenVisto(esteMes.addMonths(-1))) mes = esteMes.addMonths(-1);
    resumen_ = mes.isValid() ? cuentas_.resumenMes(mes, hoy) : ResumenMes();
    ui->frameResumen->setVisible(resumen_.hay);
    if (!resumen_.hay) return;
    ui->btnVerResumen->setText(textosResumenMes(resumen_).titulo);
    ui->btnCerrarResumen->setVisible(!cerrado);
}

void VentanaPrincipal::abrirResumen()
{
    if (!resumen_.hay) return;
    const QString cuenta = cuentas_.cuentaVista() ? ui->comboCuenta->currentText() : QString();
    DialogoMes(textosResumenMes(resumen_), cuenta, this).exec();
    const QDate hoy = QDate::currentDate();
    if (resumen_.mes == QDate(hoy.year(), hoy.month(), 1).addMonths(-1)) marcarResumenVisto(resumen_.mes);
    cargarResumen();
}

void VentanaPrincipal::cargarMovimientos()
{
    const QList<qint64> antes = idsSeleccionados();
    const TemaGrafico tema = temaPara(this);
    const auto [desde, hasta] = rango();
    modelo_->removeRows(0, modelo_->rowCount());
    const QList<Movimiento> lista = cuentas_.movimientos(desde, hasta);
    for (const Movimiento& m : lista) {
        const bool ingreso = m.tipo == Tipo::Ingreso;
        const Centavos conSigno = ingreso ? m.monto : -m.monto;

        auto* fecha = new QStandardItem(m.fecha.toString(QStringLiteral("dd/MM/yyyy")));
        fecha->setData(m.id, RolId);
        fecha->setData(m.fecha.toString(Qt::ISODate) + QStringLiteral("-%1").arg(m.id, 12, 10, QLatin1Char('0')), RolOrden);
        fecha->setData(m.transferencia ? 2 : ingreso ? 0 : 1, RolTipo);
        fecha->setData(textoBusqueda(m), RolBusqueda);
        fecha->setData(m.monto, RolMonto);

        const QString textoTipoFila = m.transferencia ? tr("Transferencia") : textoTipo(m.tipo);
        auto* tipo = new QStandardItem(textoTipoFila);
        tipo->setData(textoTipoFila, RolOrden);
        const QString categoria = textoCategoria(m);   // en una transferencia: «Transferencia a Banco»
        auto* cat = new QStandardItem(m.transferencia ? tema::icono(QStringLiteral("cuenta"), tema::colores().texto3)
                                                      : muestraColor(colorCategoria(tema, m.color)),
                                      categoria);
        cat->setData(normalizar(categoria), RolOrden);
        if (m.transferencia && !m.cuenta.isEmpty()) cat->setToolTip(tr("Cuenta: %1").arg(m.cuenta));
        auto* desc = new QStandardItem(m.descripcion);
        desc->setData(normalizar(m.descripcion), RolOrden);
        auto* monto = new QStandardItem(formatearPesosConSigno(conSigno));
        monto->setData(conSigno, RolOrden);
        monto->setTextAlignment(Qt::AlignRight | Qt::AlignVCenter);
        monto->setForeground(colorMonto(conSigno));

        QList<QStandardItem*> fila{fecha, tipo, cat, desc, monto};
        for (QStandardItem* it : fila) it->setEditable(false);
        modelo_->appendRow(fila);
    }
    // Volver a elegir lo que estaba elegido
    if (!antes.isEmpty()) {
        QItemSelection sel;
        for (int r = 0; r < filtro_->rowCount(); ++r) {
            const QModelIndex i = filtro_->index(r, 0);
            if (antes.contains(i.data(RolId).toLongLong()))
                sel.select(i, filtro_->index(r, COLUMNAS - 1));
        }
        ui->tablaMovimientos->selectionModel()->select(sel, QItemSelectionModel::ClearAndSelect);
    }
    actualizarBotones();
}

void VentanaPrincipal::cargarTarjetas()
{
    const auto [desde, hasta] = rango();
    const TotalPeriodo t = cuentas_.totales(desde, hasta);   // en «Todo» las fechas son inválidas = sin límite
    ui->labelIngresos->setText(formatearPesos(t.ingresos));
    ui->labelGastos->setText(formatearPesos(t.gastos));
    ui->labelResultado->setText(formatearPesosConSigno(t.saldo()));
    pintarMonto(ui->labelIngresos, t.ingresos);
    pintarMonto(ui->labelGastos, -t.gastos);
    pintarMonto(ui->labelResultado, t.saldo());

    // Comparación con el período anterior (el mes, el año o los mismos días antes); en «Todo» no hay
    const QPair<QDate, QDate> anterior = periodoAnterior(desde, hasta);
    const QDate desdeAntes = anterior.first, hastaAntes = anterior.second;   // variables comunes: las lambdas las capturan
    if (desdeAntes.isValid()) {
        const TotalPeriodo a = cuentas_.totales(desdeAntes, hastaAntes);
        const QString contra = textoPeriodoAnterior(desde, hasta);
        const tema::Colores& col = tema::colores();
        // Más ingresos es bueno (verde); más gastos, malo (rojo)
        const auto comparar = [&](QLabel* label, Centavos ahora, Centavos antes, bool masEsBueno) {
            const QString v = textoVariacion(ahora, antes);
            const int s = signoVariacion(ahora, antes);
            label->setText(v.isEmpty() ? tr("Sin datos %1").arg(contra) : tr("%1 que %2").arg(v, contra));
            const QColor c = s == 0 ? col.texto3 : ((s > 0) == masEsBueno ? col.ok : col.error);
            label->setStyleSheet(QStringLiteral("QLabel { color: %1; }").arg(c.name()));
            label->setToolTip(tr("%1: %2").arg(nombrePeriodo(desdeAntes, hastaAntes), formatearPesos(antes)));
            label->show();
        };
        comparar(ui->labelIngresosComparacion, t.ingresos, a.ingresos, true);
        comparar(ui->labelGastosComparacion, t.gastos, a.gastos, false);
        ui->labelResultadoComparacion->setText(tr("%1: %2").arg(contra.startsWith(QLatin1String("en ")) ? contra.mid(3) : contra,
                                                                 formatearPesosConSigno(a.saldo())));
        ui->labelResultadoComparacion->setStyleSheet(QStringLiteral("QLabel { color: %1; }").arg(col.texto3.name()));
        ui->labelResultadoComparacion->show();
    } else {
        for (QLabel* l : {ui->labelIngresosComparacion, ui->labelGastosComparacion, ui->labelResultadoComparacion}) l->hide();
    }

    const QDate hoy = QDate::currentDate();
    const Centavos saldo = cuentas_.saldo(hoy);
    ui->labelSaldo->setText(formatearPesos(saldo));
    pintarMonto(ui->labelSaldo, saldo);
    QString cuenta = tr("la cuenta");
    if (cuentas_.cuentasDinero().size() > 1)
        cuenta = cuentas_.cuentaVista() ? QStringLiteral("«%1»").arg(ui->comboCuenta->currentText()) : tr("todas las cuentas");
    ui->labelSaldoTitulo->setText(tr("Saldo de %1 al %2").arg(cuenta, hoy.toString(QStringLiteral("dd/MM/yyyy"))));
    QString ayuda = tr("Saldo inicial %1 + todos los ingresos − todos los gastos hasta hoy.")
                        .arg(formatearPesos(cuentas_.saldoInicial()));
    const QDate ultima = cuentas_.ultimaFecha();
    if (ultima.isValid() && ultima > hoy)
        ayuda += QLatin1Char('\n') + tr("Con los movimientos con fecha futura queda en %1.")
                                         .arg(formatearPesos(cuentas_.saldo(ultima)));
    ui->labelSaldo->setToolTip(ayuda);
    ui->labelSaldoTitulo->setToolTip(ayuda);

    // Rayita del color de la serie en cada tarjeta (como en los gráficos)
    const TemaGrafico tema = temaPara(this);
    const QString estilo = QStringLiteral("#%1 { background: %4; border: 1px solid %2; border-left: 4px solid %3; border-radius: 10px; }");
    const QString fondo = tema::colores().superficie.name();
    ui->frameIngresos->setStyleSheet(estilo.arg(ui->frameIngresos->objectName(), tema.grilla.name(), tema.serie[0].name(), fondo));
    ui->frameGastos->setStyleSheet(estilo.arg(ui->frameGastos->objectName(), tema.grilla.name(), tema.serie[1].name(), fondo));
    for (QFrame* f : {ui->frameResultado, ui->frameHoy})      // sin rayita: no son una serie de los gráficos
        f->setStyleSheet(QStringLiteral("#%3 { background: %2; border: 1px solid %1; border-radius: 10px; }")
                             .arg(tema.grilla.name(), fondo, f->objectName()));

    // «Hoy podés gastar»: solo si lo que se mira incluye hoy, y si hay presupuestos o ingresos de dónde sacar la cuenta
    const GastoDiario diario = miraHoy() ? cuentas_.gastoDiario(hoy) : GastoDiario();
    ui->frameHoy->setVisible(diario.hay);
    if (diario.hay) {
        const TextosGastoDiario textos = textosGastoDiario(diario);
        ui->labelHoy->setText(textos.monto);
        pintarMonto(ui->labelHoy, textos.signo);
        ui->labelHoyDetalle->setText(textos.detalle);
        ui->labelHoyDetalle->setStyleSheet(QStringLiteral("QLabel { color: %1; }").arg(tema::colores().texto3.name()));
        ui->frameHoy->setToolTip(textos.ayuda);
    }

    const int visibles = filtro_->rowCount();
    const int total = modelo_->rowCount();
    // Sin movimientos para mostrar: el estado vacío en lugar de la tabla en blanco
    if (visibles == 0) {
        if (total > 0) {
            vacio_->setTextos(tr("Nada coincide con la búsqueda"), tr("Probá con otra palabra, una categoría o un monto."));
            vacio_->setTextoBoton(tr("Ver todos"));
        } else {
            vacio_->setTextos(tr("No hay movimientos en %1").arg(textoPeriodo().toLower()),
                              tr("Cargá el primero con «Ingreso» o «Gasto» (abajo), o con Ctrl+I y Ctrl+G."));
            vacio_->setTextoBoton(tr("Cargar un gasto"));
        }
        pilaTabla_->setCurrentWidget(vacio_);
    } else {
        pilaTabla_->setCurrentWidget(ui->tablaMovimientos);
    }
    statusBar()->showMessage(visibles == total ? tr("%n movimiento(s)", nullptr, total)
                                               : tr("%1 de %2 movimientos (filtrados)").arg(visibles).arg(total));
}

void VentanaPrincipal::cargarGraficos()
{
    const QString periodo = textoPeriodo();
    if (vista_ == Vista::Rango) {
        // Entre fechas: una barra por mes del rango (o por año, si son más de dos años)
        const auto [desde, hasta] = rango();
        mesesBarras_.clear();
        barrasPorAnio_ = (hasta.year() - desde.year()) * 12 + hasta.month() - desde.month() >= 24;
        QStringList etiquetas, detalles;
        QVector<Centavos> ing, gas;
        for (QDate d(desde.year(), barrasPorAnio_ ? 1 : desde.month(), 1); d <= hasta; d = barrasPorAnio_ ? d.addYears(1) : d.addMonths(1)) {
            const QDate fin = barrasPorAnio_ ? QDate(d.year(), 12, 31) : d.addMonths(1).addDays(-1);
            const TotalPeriodo t = cuentas_.totales(std::max(d, desde), std::min(fin, hasta));
            mesesBarras_ << d;
            etiquetas << (barrasPorAnio_ ? QString::number(d.year()) : QStringLiteral("%1 %2").arg(nombreMesCorto(d.month())).arg(d.year() % 100, 2, 10, QLatin1Char('0')));
            detalles << (barrasPorAnio_ ? QString::number(d.year()) : QStringLiteral("%1 %2").arg(nombreMes(d.month())).arg(d.year()));
            ing << t.ingresos;
            gas << t.gastos;
        }
        ui->graficoBarras->setDatos(tr("Ingresos y gastos — %1").arg(periodo), etiquetas, detalles, ing, gas);
        ui->graficoBarras->setMarcado(-1);
        ui->graficoBarras->setTextoVacio(tr("Sin movimientos entre esas fechas"));
        ui->graficoBarras->setToolTip(barrasPorAnio_ ? tr("Clic en un año para verlo") : tr("Clic en un mes para verlo"));
    } else if (vista_ == Vista::Todo) {
        aniosBarras_.clear();
        QStringList etiquetas;
        QVector<Centavos> ing, gas;
        for (const auto& [anio, t] : cuentas_.totalesPorAnio()) {
            aniosBarras_ << anio;
            etiquetas << QString::number(anio);
            ing << t.ingresos;
            gas << t.gastos;
        }
        ui->graficoBarras->setDatos(tr("Ingresos y gastos por año"), etiquetas, etiquetas, ing, gas);
        ui->graficoBarras->setMarcado(aniosBarras_.indexOf(periodo_.year()));
        ui->graficoBarras->setTextoVacio(tr("Todavía no hay movimientos"));
        ui->graficoBarras->setToolTip(tr("Clic en un año para verlo"));
    } else {
        const int anio = periodo_.year();
        const QVector<TotalPeriodo> meses = cuentas_.totalesPorMes(anio);
        QStringList etiquetas, detalles;
        QVector<Centavos> ing, gas;
        for (int m = 1; m <= 12; ++m) {
            etiquetas << nombreMesCorto(m);
            detalles << QStringLiteral("%1 %2").arg(nombreMes(m)).arg(anio);
            ing << meses.value(m - 1).ingresos;
            gas << meses.value(m - 1).gastos;
        }
        ui->graficoBarras->setDatos(tr("Ingresos y gastos por mes — %1").arg(anio), etiquetas, detalles, ing, gas);
        ui->graficoBarras->setMarcado(vista_ == Vista::Mes ? periodo_.month() - 1 : -1);
        ui->graficoBarras->setTextoVacio(tr("Sin movimientos en %1").arg(anio));
        ui->graficoBarras->setToolTip(QString());
    }

    const auto [desde, hasta] = rango();
    ui->tortaGastos->setDatos(tr("Gastos por categoría — %1").arg(periodo),
                              cuentas_.totalesPorCategoria(desde, hasta, Tipo::Gasto));
    ui->tortaGastos->setTextoVacio(tr("Sin gastos en este período"));
    ui->tortaIngresos->setDatos(tr("Ingresos por categoría — %1").arg(periodo),
                                cuentas_.totalesPorCategoria(desde, hasta, Tipo::Ingreso));
    ui->tortaIngresos->setTextoVacio(tr("Sin ingresos en este período"));
}

void VentanaPrincipal::cargarTotales()
{
    const TemaGrafico tema = temaPara(this);

    // Por mes (del año elegido)
    const int anio = periodo_.year();
    ui->labelTotalesMeses->setText(tr("Por mes — %1").arg(anio));
    const QVector<TotalPeriodo> meses = cuentas_.totalesPorMes(anio);
    ui->tablaMeses->setRowCount(13);
    TotalPeriodo totalAnio;
    for (int m = 0; m < 12; ++m) {
        const TotalPeriodo t = meses.value(m);
        totalAnio.ingresos += t.ingresos;
        totalAnio.gastos += t.gastos;
        const bool elegido = vista_ == Vista::Mes && m == periodo_.month() - 1;
        ui->tablaMeses->setItem(m, 0, celda(nombreMes(m + 1), false, elegido));
        ui->tablaMeses->setItem(m, 1, celdaMonto(formatearPesos(t.ingresos), t.ingresos, elegido));
        ui->tablaMeses->setItem(m, 2, celdaMonto(formatearPesos(t.gastos), -t.gastos, elegido));
        ui->tablaMeses->setItem(m, 3, celdaMonto(formatearPesosConSigno(t.saldo()), t.saldo(), elegido));
    }
    ui->tablaMeses->setItem(12, 0, celda(tr("Total %1").arg(anio), false, true));
    ui->tablaMeses->setItem(12, 1, celdaMonto(formatearPesos(totalAnio.ingresos), totalAnio.ingresos, true));
    ui->tablaMeses->setItem(12, 2, celdaMonto(formatearPesos(totalAnio.gastos), -totalAnio.gastos, true));
    ui->tablaMeses->setItem(12, 3, celdaMonto(formatearPesosConSigno(totalAnio.saldo()), totalAnio.saldo(), true));

    // Por categoría (del período elegido), comparada con el período anterior; y las #etiquetas
    ui->labelTotalesCategorias->setText(tr("Por categoría — %1").arg(textoPeriodo()));
    const auto [desde, hasta] = rango();
    const QPair<QDate, QDate> anterior = periodoAnterior(desde, hasta);
    const QDate desdeAntes = anterior.first, hastaAntes = anterior.second;   // variables comunes: las lambdas las capturan
    ui->tablaCategorias->horizontalHeaderItem(3)->setText(desdeAntes.isValid() ? tr("Antes") : QString());
    ui->tablaCategorias->horizontalHeaderItem(3)->setToolTip(desdeAntes.isValid()
        ? tr("Cuánto cambió %1").arg(textoPeriodoAnterior(desde, hasta).replace(QLatin1String("en "), tr("contra "))) : QString());
    ui->tablaCategorias->setColumnHidden(3, !desdeAntes.isValid());
    ui->tablaCategorias->setRowCount(0);
    auto agregarFila = [this](QTableWidgetItem* a, QTableWidgetItem* b, QTableWidgetItem* c, QTableWidgetItem* d = nullptr) {
        const int r = ui->tablaCategorias->rowCount();
        ui->tablaCategorias->insertRow(r);
        ui->tablaCategorias->setItem(r, 0, a);
        ui->tablaCategorias->setItem(r, 1, b);
        ui->tablaCategorias->setItem(r, 2, c);
        ui->tablaCategorias->setItem(r, 3, d ? d : celda(QString()));
    };
    // «+12 %» contra el período anterior; en gastos, subir es malo (rojo)
    const auto celdaCambio = [&](Centavos ahora, Centavos antes, Tipo tipo, bool negrita) {
        auto* it = celda(textoVariacion(ahora, antes), true, negrita);
        const int s = signoVariacion(ahora, antes);
        if (s != 0) it->setForeground((s > 0) == (tipo == Tipo::Ingreso) ? tema::colores().ok : tema::colores().error);
        it->setToolTip(tr("%1: %2").arg(nombrePeriodo(desdeAntes, hastaAntes), formatearPesos(antes)));
        return it;
    };
    for (Tipo tipo : {Tipo::Gasto, Tipo::Ingreso}) {
        const QList<TotalCategoria> lista = cuentas_.totalesPorCategoria(desde, hasta, tipo);
        QHash<qint64, Centavos> antes;
        Centavos total = 0, totalAntes = 0;
        if (desdeAntes.isValid())
            for (const TotalCategoria& tc : cuentas_.totalesPorCategoria(desdeAntes, hastaAntes, tipo)) {
                antes.insert(tc.categoriaId, tc.total);
                totalAntes += tc.total;
            }
        for (const TotalCategoria& tc : lista) total += tc.total;
        const int signo = tipo == Tipo::Gasto ? -1 : 1;
        if (ui->tablaCategorias->rowCount() > 0) agregarFila(celda(QString()), celda(QString()), celda(QString()));
        agregarFila(celda(tipo == Tipo::Gasto ? tr("Gastos") : tr("Ingresos"), false, true),
                    celdaMonto(formatearPesos(total), signo * total, true), celda(QString()),
                    celdaCambio(total, totalAntes, tipo, true));
        for (const TotalCategoria& tc : lista) {
            if (tc.total <= 0) continue;
            auto* nombre = celda(tc.nombre);
            nombre->setIcon(muestraColor(colorCategoria(tema, tc.color)));
            const double pct = total > 0 ? 100.0 * double(tc.total) / double(total) : 0;
            agregarFila(nombre, celdaMonto(formatearPesos(tc.total), signo * tc.total),
                        celda(QString::number(pct, 'f', 1).replace(QLatin1Char('.'), QLatin1Char(',')) + QStringLiteral(" %"), true),
                        celdaCambio(tc.total, antes.value(tc.categoriaId), tipo, false));
        }
    }
    // #etiquetas de las descripciones (si hay): cuánto se movió con cada una
    const QList<TotalEtiqueta> etiquetas = cuentas_.totalesPorEtiqueta(desde, hasta);
    if (!etiquetas.isEmpty()) {
        agregarFila(celda(QString()), celda(QString()), celda(QString()));
        agregarFila(celda(tr("Etiquetas"), false, true), celda(QString()), celda(QString()));
        for (const TotalEtiqueta& e : etiquetas) {
            auto* nombre = celda(e.nombre);
            nombre->setIcon(tema::icono(QStringLiteral("etiqueta"), tema::colores().texto3));
            nombre->setToolTip(tr("Ingresos %1 · Gastos %2").arg(formatearPesos(e.ingresos), formatearPesos(e.gastos)));
            agregarFila(nombre, celdaMonto(formatearPesosConSigno(e.saldo()), e.saldo()),
                        celda(tr("%n mov.", nullptr, e.movimientos), true));
        }
    }

    // Por año
    const auto anios = cuentas_.totalesPorAnio();
    ui->tablaAnios->setRowCount(anios.size() + 1);
    TotalPeriodo total;
    for (int i = 0; i < anios.size(); ++i) {
        const auto& [a, t] = anios[i];
        total.ingresos += t.ingresos;
        total.gastos += t.gastos;
        const bool elegido = vista_ != Vista::Todo && a == anio;
        ui->tablaAnios->setItem(i, 0, celda(QString::number(a), false, elegido));
        ui->tablaAnios->setItem(i, 1, celdaMonto(formatearPesos(t.ingresos), t.ingresos, elegido));
        ui->tablaAnios->setItem(i, 2, celdaMonto(formatearPesos(t.gastos), -t.gastos, elegido));
        ui->tablaAnios->setItem(i, 3, celdaMonto(formatearPesosConSigno(t.saldo()), t.saldo(), elegido));
    }
    const int r = anios.size();
    ui->tablaAnios->setItem(r, 0, celda(tr("Total"), false, true));
    ui->tablaAnios->setItem(r, 1, celdaMonto(formatearPesos(total.ingresos), total.ingresos, true));
    ui->tablaAnios->setItem(r, 2, celdaMonto(formatearPesos(total.gastos), -total.gastos, true));
    ui->tablaAnios->setItem(r, 3, celdaMonto(formatearPesosConSigno(total.saldo()), total.saldo(), true));
}

void VentanaPrincipal::actualizarBotones()
{
    const int n = idsSeleccionados().size();
    ui->btnEditar->setEnabled(n == 1);
    ui->btnEliminar->setEnabled(n > 0);
}

void VentanaPrincipal::clicEnBarras(int indice)
{
    if (indice < 0) return;
    if (vista_ == Vista::Rango) {
        if (indice >= mesesBarras_.size()) return;
        periodo_ = mesesBarras_[indice];
        setVista(barrasPorAnio_ ? Vista::Anio : Vista::Mes);
        return;
    }
    if (vista_ == Vista::Todo) {
        if (indice >= aniosBarras_.size()) return;
        periodo_ = QDate(aniosBarras_[indice], 1, 1);
        setVista(Vista::Anio);
    } else {
        periodo_ = QDate(periodo_.year(), indice + 1, 1);
        setVista(Vista::Mes);
    }
}

// ---------------------------------------------------------------- movimientos

QList<qint64> VentanaPrincipal::idsSeleccionados() const
{
    QList<qint64> ids;
    if (!ui->tablaMovimientos->selectionModel()) return ids;
    for (const QModelIndex& i : ui->tablaMovimientos->selectionModel()->selectedRows(ColFecha))
        ids << i.data(RolId).toLongLong();
    return ids;
}

void VentanaPrincipal::seleccionarMovimiento(qint64 id)
{
    for (int r = 0; r < filtro_->rowCount(); ++r) {
        const QModelIndex i = filtro_->index(r, ColFecha);
        if (i.data(RolId).toLongLong() == id) {
            ui->tablaMovimientos->selectionModel()->select(
                i, QItemSelectionModel::ClearAndSelect | QItemSelectionModel::Rows);
            ui->tablaMovimientos->setCurrentIndex(i);
            ui->tablaMovimientos->scrollTo(i);
            return;
        }
    }
}

void VentanaPrincipal::nuevoIngreso() { nuevo(Tipo::Ingreso); }
void VentanaPrincipal::nuevoGasto() { nuevo(Tipo::Gasto); }

void VentanaPrincipal::nuevo(Tipo tipo)
{
    Movimiento m;
    m.tipo = tipo;
    // Fecha inicial: hoy si cae en el período que se está mirando; si no, el primer día del período
    const auto [desde, hasta] = rango();
    const QDate hoy = QDate::currentDate();
    m.fecha = (!desde.isValid() || (hoy >= desde && hoy <= hasta)) ? hoy : desde;
    DialogoMovimiento d(cuentas_, m, this);
    if (d.exec() != QDialog::Accepted) return;
    ui->tabWidget->setCurrentWidget(ui->tabMovimientos);
    const Movimiento guardado = d.movimiento();
    refrescar();
    seleccionarMovimiento(guardado.id);
    statusBar()->showMessage(tr("%1 guardado: %2 en %3").arg(textoTipo(guardado.tipo), formatearPesos(guardado.monto),
                                                           guardado.categoria), 5000);
}

void VentanaPrincipal::nuevaTransferencia()
{
    if (cuentas_.cuentasDinero().size() < 2) {
        QMessageBox::information(this, tr("Transferencia"),
                                 tr("Para pasar plata de una cuenta a otra hacen falta dos cuentas. Creá otra en el menú, en «Cuentas…»."));
        return;
    }
    Transferencia t;
    const auto [desde, hasta] = rango();
    const QDate hoy = QDate::currentDate();
    t.fecha = (!desde.isValid() || (hoy >= desde && hoy <= hasta)) ? hoy : desde;
    DialogoTransferencia d(cuentas_, t, this);
    if (d.exec() != QDialog::Accepted) return;
    ui->tabWidget->setCurrentWidget(ui->tabMovimientos);
    refrescar();
    seleccionarMovimiento(d.transferencia().id);
    statusBar()->showMessage(tr("Transferencia guardada: %1").arg(formatearPesos(d.transferencia().monto)), 5000);
}

// Si el movimiento es una mitad de una transferencia, la edita (o repite) con su diálogo
bool VentanaPrincipal::editarTransferencia(qint64 id, bool repetir)
{
    auto t = cuentas_.transferencia(id);
    if (!t) return false;
    if (repetir) {
        t->id = 0;
        t->fecha = QDate::currentDate();
    }
    DialogoTransferencia d(cuentas_, *t, this);
    if (repetir) d.setWindowTitle(tr("Repetir transferencia"));
    if (d.exec() == QDialog::Accepted) {
        if (repetir) setPeriodo(d.transferencia().fecha);
        else refrescar();
        seleccionarMovimiento(d.transferencia().id);
    }
    return true;
}

void VentanaPrincipal::editarSeleccionado()
{
    const QList<qint64> ids = idsSeleccionados();
    if (ids.size() != 1) return;
    if (editarTransferencia(ids.first(), false)) return;
    const auto m = cuentas_.movimiento(ids.first());
    if (!m) return;
    DialogoMovimiento d(cuentas_, *m, this);
    if (d.exec() != QDialog::Accepted) return;
    refrescar();
    seleccionarMovimiento(m->id);
}

void VentanaPrincipal::repetirSeleccionado()
{
    const QList<qint64> ids = idsSeleccionados();
    if (ids.size() != 1) return;
    if (editarTransferencia(ids.first(), true)) return;
    auto m = cuentas_.movimiento(ids.first());
    if (!m) return;
    m->id = 0;
    m->fecha = QDate::currentDate();
    DialogoMovimiento d(cuentas_, *m, this);
    d.setWindowTitle(tr("Repetir movimiento"));
    if (d.exec() != QDialog::Accepted) return;
    const qint64 id = d.movimiento().id;
    setPeriodo(d.movimiento().fecha);   // que se vea lo que se acaba de cargar
    seleccionarMovimiento(id);
}

int VentanaPrincipal::eliminarMovimientos(const QList<qint64>& ids)
{
    int borrados = 0;
    for (qint64 id : ids) if (cuentas_.eliminarMovimiento(id).ok) ++borrados;
    refrescar();
    return borrados;
}

void VentanaPrincipal::eliminarSeleccionados()
{
    const QList<qint64> ids = idsSeleccionados();
    if (ids.isEmpty()) return;
    QString pregunta;
    if (ids.size() == 1) {
        const auto m = cuentas_.movimiento(ids.first());
        if (!m) return;
        pregunta = tr("¿Eliminar este movimiento?\n\n%1 · %2 · %3\n%4")
                       .arg(m->fecha.toString(QStringLiteral("dd/MM/yyyy")), m->categoria, formatearPesos(m->monto), m->descripcion);
    } else {
        pregunta = tr("¿Eliminar los %1 movimientos elegidos?").arg(ids.size());
    }
    Q_UNUSED(pregunta)
    // Sin pregunta: se borra ya y el aviso de abajo ofrece «Deshacer» (los borrados quedan marcados en la
    // base, así que se pueden recuperar y el celular también se entera)
    const int n = eliminarMovimientos(ids);
    tema::OpcionesAviso opciones;
    opciones.milisegundos = 7000;
    opciones.textoBoton = tr("Deshacer");
    opciones.alBoton = [this, ids] {
        for (qint64 id : ids) cuentas_.restaurarMovimiento(id);
        refrescar();
        if (ids.size() == 1) seleccionarMovimiento(ids.first());
    };
    tema::avisar(this, tr("%n movimiento(s) eliminado(s).", nullptr, n), opciones);
}

void VentanaPrincipal::armarEstilo()
{
    const tema::Colores& c = tema::colores();
    ui->btnAnterior->setIcon(tema::icono(QStringLiteral("volver")));
    ui->btnSiguiente->setIcon(tema::icono(QStringLiteral("siguiente")));
    ui->btnAnterior->setText(QString());
    ui->btnSiguiente->setText(QString());
    ui->btnHoy->setIcon(tema::icono(QStringLiteral("calendario")));
    ui->btnCerrarResumen->setIcon(tema::icono(QStringLiteral("cerrar"), c.texto3));
    ui->btnCerrarResumen->setText(QString());
    ui->tabWidget->setCornerWidget(ui->frameResumen);        // a la derecha de las pestañas: así no ocupa alto
    ui->btnEditar->setIcon(tema::icono(QStringLiteral("editar")));
    ui->btnEliminar->setIcon(tema::icono(QStringLiteral("borrar"), c.error));
    tema::marcarPeligro(ui->btnEliminar);
    ui->inputBuscar->addAction(tema::icono(QStringLiteral("buscar"), c.texto3), QLineEdit::LeadingPosition);
    ui->inputBuscar->setClearButtonEnabled(true);

    // «Ingreso» y «Gasto»: rellenos con el color de su serie (el mismo de los gráficos y las tarjetas), y el
    // recuadro de avisos de presupuestos. Se rehacen al cambiar de modo claro/oscuro.
    const auto estiloDeColores = [this] {
        const TemaGrafico graficos = temaPara(this);
        const auto pintar = [](QPushButton* boton, const QColor& color, const QString& texto) {
            boton->setText(texto);
            boton->setIcon(tema::icono(QStringLiteral("agregar"), QColor(0x0b, 0x0d, 0x10)));
            boton->setStyleSheet(QStringLiteral("QPushButton { background: %1; border-color: %1; color: #0b0d10; font-weight: 600; padding: 6px 16px; }"
                                                "QPushButton:hover { background: %2; border-color: %2; }")
                                     .arg(color.name(), color.lighter(112).name()));
        };
        pintar(ui->btnNuevoIngreso, graficos.serie[0], tr("Ingreso"));
        pintar(ui->btnNuevoGasto, graficos.serie[1], tr("Gasto"));
        const QColor aviso = tema::colores().aviso;
        ui->labelAvisos->setStyleSheet(QStringLiteral("QLabel { background: rgba(%1, %2, %3, 0.12); border: 1px solid rgba(%1, %2, %3, 0.4);"
                                                      " border-radius: 8px; padding: 6px 12px; }")
                                           .arg(aviso.red()).arg(aviso.green()).arg(aviso.blue()));
        ui->btnVerResumen->setIcon(tema::icono(QStringLiteral("grafico"), tema::colores().acento));
        ui->btnVerResumen->setStyleSheet(QStringLiteral("QToolButton { color: %1; }").arg(tema::colores().acento.name()));
    };
    estiloDeColores();
    tema::alCambiarModo(this, estiloDeColores);

    // Tabla dentro de una pila: si no hay movimientos, se ve el estado vacío
    pilaTabla_ = new QStackedWidget(ui->tabMovimientos);
    auto* capa = ui->tablaMovimientos->parentWidget()->layout();
    capa->replaceWidget(ui->tablaMovimientos, pilaTabla_);
    pilaTabla_->addWidget(ui->tablaMovimientos);
    vacio_ = new tema::EstadoVacio(QStringLiteral("dinero"), QString(), QString(), QString(), pilaTabla_);
    pilaTabla_->addWidget(vacio_);
    connect(vacio_, &tema::EstadoVacio::accion, this, [this] {
        if (modelo_->rowCount() > 0) {
            ui->inputBuscar->clear();
            ui->comboFiltroTipo->setCurrentIndex(0);
        } else {
            nuevoGasto();
        }
    });
    ui->tablaMovimientos->verticalHeader()->setDefaultSectionSize(ui->tablaMovimientos->fontMetrics().height() + 12);
}

void VentanaPrincipal::menuContextual(const QPoint& pos)
{
    const QModelIndex i = ui->tablaMovimientos->indexAt(pos);
    if (i.isValid() && !ui->tablaMovimientos->selectionModel()->isRowSelected(i.row(), QModelIndex()))
        ui->tablaMovimientos->selectRow(i.row());
    const int n = idsSeleccionados().size();
    QMenu menu(this);
    menu.addAction(tr("Nuevo ingreso"), this, &VentanaPrincipal::nuevoIngreso);
    menu.addAction(tr("Nuevo gasto"), this, &VentanaPrincipal::nuevoGasto);
    if (cuentas_.cuentasDinero().size() > 1) menu.addAction(tr("Nueva transferencia"), this, &VentanaPrincipal::nuevaTransferencia);
    menu.addSeparator();
    const auto elegido = n == 1 ? cuentas_.movimiento(idsSeleccionados().first()) : std::nullopt;
    const bool esTransferencia = elegido && elegido->transferencia;
    menu.addAction(tr("Editar…"), this, &VentanaPrincipal::editarSeleccionado)->setEnabled(n == 1);
    menu.addAction(tr("Repetir con fecha de hoy…"), this, &VentanaPrincipal::repetirSeleccionado)->setEnabled(n == 1);
    menu.addAction(tr("Repetir todos los meses…"), this, &VentanaPrincipal::repetirTodosLosMeses)->setEnabled(n == 1 && !esTransferencia);
    menu.addAction(tr("Eliminar"), this, &VentanaPrincipal::eliminarSeleccionados)->setEnabled(n > 0);
    menu.exec(ui->tablaMovimientos->viewport()->mapToGlobal(pos));
}

// ---------------------------------------------------------------- menú ☰

void VentanaPrincipal::abrirCuentas()
{
    DialogoCuentas d(cuentas_, this);
    d.exec();
    if (d.huboCambios()) refrescar();
}

void VentanaPrincipal::abrirFijos()
{
    DialogoFijos d(cuentas_, this);
    d.exec();
    if (d.huboCambios()) refrescar();
}

// Un movimiento fijo con los datos del elegido, desde el mes que viene (este ya está cargado)
void VentanaPrincipal::repetirTodosLosMeses()
{
    const QList<qint64> ids = idsSeleccionados();
    if (ids.size() != 1) return;
    const auto m = cuentas_.movimiento(ids.first());
    if (!m || m->transferencia) return;      // los fijos son ingresos o gastos
    Recurrente r;
    r.tipo = m->tipo;
    r.categoriaId = m->categoriaId;
    r.cuentaId = m->cuentaId;
    r.monto = m->monto;
    r.descripcion = m->descripcion;
    r.dia = m->fecha.day();
    r.desde = m->fecha.addMonths(1);
    DialogoFijo d(cuentas_, r, this);
    if (d.exec() != QDialog::Accepted) return;
    const int n = cargarFijos();
    refrescar();
    if (n == 0) statusBar()->showMessage(tr("Listo: se va a cargar solo todos los meses, el día %1").arg(d.recurrente().dia), 8000);
}

void VentanaPrincipal::abrirCategorias()
{
    DialogoCategorias d(cuentas_, ui->comboFiltroTipo->currentIndex() == 1 ? Tipo::Ingreso : Tipo::Gasto, this);
    d.exec();
    if (d.huboCambios()) refrescar();
}

bool VentanaPrincipal::fijarSaldoInicialTexto(const QString& texto)
{
    Centavos c = 0;
    if (texto.trimmed().isEmpty()) c = 0;
    else if (!parsearPesos(texto, &c, true)) return false;
    cuentas_.fijarSaldoInicial(c);
    refrescar();
    return true;
}

void VentanaPrincipal::pedirSaldoInicial()
{
    QString texto = formatearPesos(cuentas_.saldoInicial());
    texto.remove(QStringLiteral("$ "));
    while (true) {
        bool ok = false;
        texto = QInputDialog::getText(this, tr("Saldo inicial"),
            tr("Plata que había en la cuenta antes del primer movimiento cargado.\n"
               "Se suma al saldo. Puede ser negativo (por ejemplo -5.000)."),
            QLineEdit::Normal, texto, &ok);
        if (!ok) return;
        if (fijarSaldoInicialTexto(texto)) return;
        QMessageBox::warning(this, tr("Saldo inicial"), tr("«%1» no es un monto válido. Ejemplo: 150.000,00").arg(texto));
    }
}

bool VentanaPrincipal::exportarArchivo(const QString& ruta, QString* error)
{
    const auto [desde, hasta] = rango();
    return exportarArchivo(ruta, desde, hasta, error);
}

bool VentanaPrincipal::exportarArchivo(const QString& ruta, const QDate& desde, const QDate& hasta, QString* error)
{
    QList<Movimiento> lista = cuentas_.movimientos(desde, hasta);
    std::reverse(lista.begin(), lista.end());   // en el archivo, del más viejo al más nuevo
    QSaveFile f(ruta);
    if (!f.open(QIODevice::WriteOnly)) {
        if (error) *error = f.errorString();
        return false;
    }
    f.write(csvParaGuardar(movimientosACsv(lista)));
    if (!f.commit()) {
        if (error) *error = f.errorString();
        return false;
    }
    return true;
}

void VentanaPrincipal::pedirExportar()
{
    QSettings s;
    const QString carpeta = s.value(QStringLiteral("carpetaCsv"),
                                    QStandardPaths::writableLocation(QStandardPaths::DocumentsLocation)).toString();
    // Qué exportar: lo que se ve, todo o entre dos fechas
    auto [desde, hasta] = rango();
    DialogoFechas fechas(DialogoFechas::Modo::Exportar, textoPeriodo(), desde, hasta, this);
    if (fechas.exec() != QDialog::Accepted) return;
    QString nombre = QStringLiteral("movimientos");
    if (fechas.alcance() == DialogoFechas::Todo) {
        desde = hasta = QDate();
        nombre += QStringLiteral("-todos");
    } else if (fechas.alcance() == DialogoFechas::EntreFechas) {
        desde = fechas.desde();
        hasta = fechas.hasta();
        nombre += QStringLiteral("-%1-al-%2").arg(desde.toString(Qt::ISODate), hasta.toString(Qt::ISODate));
    } else if (vista_ == Vista::Mes) {
        nombre += QStringLiteral("-%1-%2").arg(periodo_.year()).arg(periodo_.month(), 2, 10, QLatin1Char('0'));
    } else if (vista_ == Vista::Anio) {
        nombre += QStringLiteral("-%1").arg(periodo_.year());
    } else if (vista_ == Vista::Rango) {
        nombre += QStringLiteral("-%1-al-%2").arg(desde.toString(Qt::ISODate), hasta.toString(Qt::ISODate));
    }
    QString ruta = QFileDialog::getSaveFileName(this, tr("Exportar a CSV"),
                                                carpeta + QLatin1Char('/') + nombre + QStringLiteral(".csv"),
                                                tr("CSV (*.csv);;Todos los archivos (*)"));
    if (ruta.isEmpty()) return;
    if (QFileInfo(ruta).suffix().isEmpty()) ruta += QStringLiteral(".csv");
    s.setValue(QStringLiteral("carpetaCsv"), QFileInfo(ruta).absolutePath());
    QString error;
    if (!exportarArchivo(ruta, desde, hasta, &error)) {
        QMessageBox::warning(this, tr("Exportar"), tr("No se pudo guardar el archivo:\n%1").arg(error));
        return;
    }
    statusBar()->showMessage(tr("Exportado: %1").arg(QFileInfo(ruta).fileName()), 6000);
}

// Si el período que se está viendo quedó vacío, ir al mes del movimiento importado más nuevo
// (así se ve enseguida lo que entró, por ejemplo un reporte de ExpenLess que termina el mes pasado)
void VentanaPrincipal::mostrarImportados(const QList<FilaImportada>& filas)
{
    refrescar();
    if (modelo_->rowCount() > 0 || vista_ == Vista::Todo) return;
    QDate ultima;
    for (const FilaImportada& f : filas) if (!ultima.isValid() || f.fecha > ultima) ultima = f.fecha;
    if (ultima.isValid()) setPeriodo(ultima);
}

ResultadoImportacion VentanaPrincipal::importarArchivo(const QString& ruta, QString* error)
{
    LecturaCsv lectura;
    if (!leerArchivo(ruta, &lectura, error)) return {};
    const ResultadoImportacion r = cuentas_.importar(lectura.filas);
    mostrarImportados(lectura.filas);
    return r;
}

void VentanaPrincipal::pedirImportar()
{
    QSettings s;
    const QString carpeta = s.value(QStringLiteral("carpetaCsv"),
                                    QStandardPaths::writableLocation(QStandardPaths::DocumentsLocation)).toString();
    const QString ruta = QFileDialog::getOpenFileName(this, tr("Importar movimientos desde CSV"), carpeta,
                                                      tr("CSV (*.csv *.txt);;Todos los archivos (*)"));
    if (ruta.isEmpty()) return;
    s.setValue(QStringLiteral("carpetaCsv"), QFileInfo(ruta).absolutePath());

    LecturaCsv lectura;
    QString error;
    if (!leerArchivo(ruta, &lectura, &error)) {
        QMessageBox::warning(this, tr("Importar"), tr("No se pudo leer «%1»:\n%2").arg(QFileInfo(ruta).fileName(), error));
        return;
    }
    // Antes de guardar, mostrar qué va a pasar
    const ResultadoImportacion previa = cuentas_.previsualizarImportacion(lectura.filas);
    QString texto = tr("Se van a agregar %n movimiento(s).", nullptr, previa.nuevos);
    if (previa.repetidos) texto += QLatin1Char('\n') + tr("%n ya estaba(n) cargado(s) y no se duplica(n).", nullptr, previa.repetidos);
    if (!previa.categoriasNuevas.isEmpty())
        texto += QStringLiteral("\n\n") + tr("Categorías nuevas: %1").arg(previa.categoriasNuevas.join(QStringLiteral(", ")));
    QMessageBox caja(QMessageBox::Question, tr("Importar"), texto, QMessageBox::NoButton, this);
    if (!lectura.avisos.isEmpty()) {
        caja.setInformativeText(tr("%n renglón(es) no se pudo(pudieron) leer y se saltea(n).", nullptr, lectura.avisos.size()));
        caja.setDetailedText(lectura.avisos.join(QLatin1Char('\n')));
    }
    if (previa.nuevos == 0) {
        caja.setIcon(QMessageBox::Information);
        caja.setText(tr("No hay movimientos nuevos para agregar.") + (previa.repetidos ? QLatin1Char('\n') + texto.section(QLatin1Char('\n'), 1) : QString()));
        caja.addButton(QMessageBox::Ok);
        caja.exec();
        return;
    }
    QPushButton* si = caja.addButton(tr("Importar"), QMessageBox::AcceptRole);
    caja.addButton(tr("Cancelar"), QMessageBox::RejectRole);
    caja.exec();
    if (caja.clickedButton() != si) return;

    const ResultadoImportacion r = cuentas_.importar(lectura.filas);
    mostrarImportados(lectura.filas);
    statusBar()->showMessage(tr("Importados %n movimiento(s)", nullptr, r.nuevos), 8000);
}

void VentanaPrincipal::pedirBackup()
{
    const QString nombre = QStringLiteral("cuentas-%1.db").arg(QDate::currentDate().toString(Qt::ISODate));
    const QString ruta = QFileDialog::getSaveFileName(this, tr("Guardar copia de seguridad"),
        QStandardPaths::writableLocation(QStandardPaths::DocumentsLocation) + QLatin1Char('/') + nombre,
        tr("Base de datos (*.db)"));
    if (ruta.isEmpty()) return;
    const Resultado r = cuentas_.backup(ruta);
    if (!r.ok) QMessageBox::warning(this, tr("Copia de seguridad"), r.error);
    else statusBar()->showMessage(tr("Copia guardada en %1").arg(ruta), 8000);
}

void VentanaPrincipal::abrirSincronizacion()
{
    DialogoSincronizacion d(cuentas_, *servidor_, this);
    d.exec();
}

void VentanaPrincipal::acercaDe()
{
    QMessageBox::about(this, tr("Acerca de Ingresos y Gastos"),
        tr("<h3>Ingresos y Gastos %1</h3>"
           "<p>Ingresos, gastos y saldo de la cuenta, en pesos argentinos.</p>"
           "<p>Los datos se guardan en:<br><code>%2</code></p>"
           "<p>Hecho con C++ y Qt %3.</p>")
            .arg(QApplication::applicationVersion(), cuentas_.ruta().toHtmlEscaped(), QString::fromLatin1(qVersion())));
}

// ---------------------------------------------------------------- configuración

void VentanaPrincipal::guardarConfiguracion()
{
    QSettings s;
    s.setValue(QStringLiteral("ventana/geometria"), saveGeometry());
    s.setValue(QStringLiteral("ventana/estado"), saveState());
    s.setValue(QStringLiteral("ventana/columnas"), ui->tablaMovimientos->horizontalHeader()->saveState());
    s.setValue(QStringLiteral("ventana/pestania"), ui->tabWidget->currentIndex());
    s.setValue(QStringLiteral("ventana/vista"), int(vista_));
}

void VentanaPrincipal::leerConfiguracion()
{
    QSettings s;
    restoreGeometry(s.value(QStringLiteral("ventana/geometria")).toByteArray());
    restoreState(s.value(QStringLiteral("ventana/estado")).toByteArray());
    ui->tablaMovimientos->horizontalHeader()->restoreState(s.value(QStringLiteral("ventana/columnas")).toByteArray());
    ui->tabWidget->setCurrentIndex(s.value(QStringLiteral("ventana/pestania"), 0).toInt());
    int v = s.value(QStringLiteral("ventana/vista"), 0).toInt();
    if (v < 0 || v > 2) v = 0;          // «Entre fechas» no se recuerda (las fechas se eligen cada vez)
    vista_ = Vista(v);
    const QSignalBlocker b(ui->comboVista);
    ui->comboVista->setCurrentIndex(v);
}

void VentanaPrincipal::closeEvent(QCloseEvent* e)
{
    guardarConfiguracion();
    e->accept();
}

void VentanaPrincipal::changeEvent(QEvent* e)
{
    QMainWindow::changeEvent(e);
    if (e->type() == QEvent::PaletteChange) refrescar();   // cambió el tema claro/oscuro: recolorear
    // Quedó abierta de un día para otro: al volver a ella, lo de «hoy» es de hoy (sin esperar al reloj de cada hora)
    if (e->type() == QEvent::ActivationChange && isActiveWindow() && diaCargado_.isValid() && diaCargado_ != QDate::currentDate())
        refrescar();
}
