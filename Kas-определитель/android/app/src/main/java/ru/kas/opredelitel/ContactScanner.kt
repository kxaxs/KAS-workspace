package ru.kas.opredelitel

import android.content.Context
import android.provider.ContactsContract

/**
 * Сканирование контактов: собирает российские мобильные номера, каждый проверяет
 * онлайн и сохраняет актуального оператора в кэш (online_cache). Расхождение
 * онлайн-оператора с оператором диапазона — признак переноса номера (MNP).
 * Контакты читаются только локально и никуда не отправляются.
 */
object ContactScanner {

    data class Contact(val national: String, val name: String)

    fun readContacts(context: Context): List<Contact> {
        val out = LinkedHashMap<String, String>()
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
            ),
            null, null, null
        ) ?: return emptyList()
        cursor.use { c ->
            val iNum = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val iName = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            while (c.moveToNext()) {
                if (iNum < 0) continue
                val national = NumberDb.normalize(c.getString(iNum)) ?: continue
                if (national[0] != '9') continue // только мобильные
                val name = if (iName >= 0) c.getString(iName) ?: "" else ""
                if (!out.containsKey(national)) out[national] = name
            }
        }
        return out.map { Contact(it.key, it.value) }
    }

    fun scan(
        context: Context,
        onProgress: (String) -> Unit,
        onDone: (String) -> Unit
    ) {
        Thread {
            val app = context.applicationContext
            val contacts = readContacts(app)
            if (contacts.isEmpty()) {
                onDone("В контактах не найдено российских мобильных номеров.")
                return@Thread
            }
            var saved = 0
            var diffCount = 0
            val diffs = StringBuilder()
            for ((i, c) in contacts.withIndex()) {
                onProgress("Проверка ${i + 1}/${contacts.size}: ${NumberDb.pretty(c.national)}")
                val base = NumberDb.lookup(c.national)
                val rangeOp = base?.rangeOperator?.ifEmpty { base.operator } ?: ""
                val on = OnlineChecker.check(c.national)
                if (on != null) {
                    NumberDb.setCache(c.national, on.operator, on.region)
                    saved++
                    if (rangeOp.isNotEmpty() && on.operator != rangeOp) {
                        diffCount++
                        if (diffCount <= 100) {
                            diffs.append("${NumberDb.pretty(c.national)}:  $rangeOp → ${on.operator}")
                            if (c.name.isNotEmpty()) diffs.append("  (${c.name})")
                            diffs.append('\n')
                        }
                    }
                }
                Thread.sleep(350) // бережно к публичному сервису
            }
            val summary = buildString {
                append("Мобильных номеров в контактах: ${contacts.size}\n")
                append("Проверено и сохранено: $saved\n")
                append("Оператор отличается от диапазона: $diffCount")
                if (diffCount > 0) {
                    append("\n\n")
                    append(diffs.toString().trimEnd())
                }
            }
            EventLog.log(app, "контакты: сканирование завершено, расхождений: $diffCount")
            onDone(summary)
        }.start()
    }
}
