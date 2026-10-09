package ru.kas.opredelitel

import android.content.Context
import android.view.View

/**
 * Внешний вид карточки звонка. Сам фон рисует CardBox вручную в onDraw
 * (сплошная заливка без background-drawable — на части OEM drawable
 * в оверлей-окне рисуется полупрозрачным); здесь применяется только
 * пользовательская непрозрачность.
 */
object CardLook {
    fun apply(context: Context, card: View) {
        CardPos.applyAlpha(context, card)
    }
}
