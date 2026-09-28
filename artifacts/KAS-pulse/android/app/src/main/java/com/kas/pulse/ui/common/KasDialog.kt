package com.kas.pulse.ui.common

import androidx.appcompat.app.AlertDialog
import com.kas.pulse.R

/**
 * Глубокий чёрный (#000000) фон для всех диалогов подтверждений.
 * Зеркально .modal превью (preview.html). Применяется после show():
 * `AlertDialog.Builder(...)... .show().deepBlack()`.
 */
fun AlertDialog.deepBlack() {
    window?.setBackgroundDrawableResource(R.drawable.bg_dialog_black)
}
