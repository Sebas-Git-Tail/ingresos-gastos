#include "dialogomes.h"
#include "ui_dialogo_mes.h"
#include "Tema.h"
#include "graficos.h"
#include <QPushButton>
#include <algorithm>

namespace {
// Verde lo bueno, rojo lo malo, como los montos de la ventana principal
void pintar(QLabel* label, int signo)
{
    const tema::Colores& c = tema::colores();
    label->setStyleSheet(QStringLiteral("QLabel { color: %1; }").arg((signo > 0 ? c.ok : signo < 0 ? c.error : c.texto).name()));
}
}

DialogoMes::DialogoMes(const TextosResumenMes& textos, const QString& cuenta, QWidget* parent)
    : QDialog(parent), ui(std::make_unique<Ui::DialogoMes>())
{
    ui->setupUi(this);
    setWindowTitle(textos.titulo);
    ui->botones->button(QDialogButtonBox::Close)->setText(tr("Cerrar"));
    ui->labelMes->setText(cuenta.isEmpty() ? textos.mes : QStringLiteral("%1 · %2").arg(textos.mes, cuenta));

    QFrame* const marcos[] = {ui->tarjeta1, ui->tarjeta2, ui->tarjeta3, ui->tarjeta4, ui->tarjeta5};
    QLabel* const titulos[] = {ui->titulo1, ui->titulo2, ui->titulo3, ui->titulo4, ui->titulo5};
    QLabel* const valores[] = {ui->valor1, ui->valor2, ui->valor3, ui->valor4, ui->valor5};
    QLabel* const renglones[] = {ui->renglon1, ui->renglon2, ui->renglon3, ui->renglon4, ui->renglon5};
    QLabel* const detalles[] = {ui->detalle1, ui->detalle2, ui->detalle3, ui->detalle4, ui->detalle5};
    const TemaGrafico graficos = temaPara(this);
    for (int i = 0; i < 5; ++i) {
        const TarjetaMes t = textos.tarjetas.value(i);
        titulos[i]->setText(t.titulo);
        valores[i]->setText(t.valor);
        pintar(valores[i], t.signoValor);
        // Una descripción larguísima no puede estirar la ventana: el texto entero queda al dejar el mouse encima
        renglones[i]->setText(t.renglon.size() > 120 ? t.renglon.left(119) + QStringLiteral("…") : t.renglon);
        renglones[i]->setToolTip(t.renglon.size() > 120 ? t.renglon.toHtmlEscaped() : QString());
        renglones[i]->setVisible(!t.renglon.isEmpty());
        pintar(renglones[i], t.signoRenglon);
        detalles[i]->setText(t.detalle);
        // Rayita del color de la categoría, como en las tarjetas de la ventana principal
        if (t.color >= 0)
            marcos[i]->setStyleSheet(QStringLiteral("#%1 { border-left: 4px solid %2; }")
                                         .arg(marcos[i]->objectName(), graficos.serie[std::clamp(t.color, 0, 7)].name()));
    }
    // El alto justo para estos textos (los renglones largos ocupan dos líneas)
    layout()->activate();
    const int ancho = std::max(width(), minimumSizeHint().width());
    setFixedSize(ancho, layout()->totalHeightForWidth(ancho));
}

DialogoMes::~DialogoMes() = default;
