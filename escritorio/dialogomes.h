#pragma once
#include "reportes.h"
#include <QDialog>
#include <memory>

namespace Ui { class DialogoMes; }

/**
 * «Tu mes en cinco tarjetas»: qué subió, qué bajó, el gasto más grande, el día más caro y cuánto quedó.
 */
class DialogoMes : public QDialog
{
    Q_OBJECT
public:
    // cuenta: el nombre de la que se mira; vacío = todas
    explicit DialogoMes(const TextosResumenMes& textos, const QString& cuenta = QString(), QWidget* parent = nullptr);
    ~DialogoMes() override;

private:
    std::unique_ptr<Ui::DialogoMes> ui;
};
