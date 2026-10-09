package ru.kas.opredelitel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager

/**
 * Ловит системный бродкаст PHONE_STATE (входит в список исключений implicit-broadcast,
 * система сама будит процесс приложения).
 *
 * RINGING    -> определяем номер, поднимаем полноэкранную карточку; если её не удалось
 *               показать из фона — через 0.8 с включаем оверлей; плюс heads-up уведомление.
 * OFFHOOK    -> убираем карточку и оверлей.
 * IDLE       -> убираем карточку, оверлей и уведомление.
 *
 * Все шаги пишутся в журнал «Диагностика» на главном экране.
 */
class CallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
                handleRinging(context, number)
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                EventLog.log(context, "звонок: OFFHOOK — скрываем показ")
                IncomingCardActivity.dismiss()
                CallOverlay.hide(context)
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                EventLog.log(context, "звонок: IDLE — скрываем показ")
                IncomingCardActivity.dismiss()
                CallOverlay.hide(context)
                Notifier.cancel(context)
            }
        }
    }

    private fun handleRinging(context: Context, rawNumber: String?) {
        val app = context.applicationContext
        // Нужен валидный российский номер
        val national = NumberDb.normalize(rawNumber)
        if (national == null) {
            EventLog.log(app, "звонок: номер не российский — молчим")
            return
        }

        // Показываем оператора и регион для всех определённых номеров,
        // включая записанные в контактах (имя и так видно на экране звонка)
        val result = NumberDb.lookup(national)
        if (result == null) {
            EventLog.log(app, "звонок: ${NumberDb.pretty(national)} — нет в реестре, молчим")
            return
        }
        val pretty = NumberDb.pretty(national)
        EventLog.log(app, "звонок: RINGING $pretty → ${result.title}")

        // данные для карточки
        IncomingCardActivity.cardTitle = result.title
        IncomingCardActivity.cardNumber = pretty
        IncomingCardActivity.cardKind = result.kindLabel

        val pm = app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val km = app.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        val locked = km.isKeyguardLocked

        // будим экран на блокировке, чтобы показ было видно
        if (locked && !pm.isInteractive) {
            try {
                val wl = pm.newWakeLock(
                    android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                        android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "opredelitel:incoming"
                )
                wl.acquire(5_000)
            } catch (e: Exception) {
                EventLog.log(app, "звонок: пробуждение экрана не удалось: ${e.message}")
            }
        }

        // 1) показ — оверлей-окно размером с карточку на любом экране: Activity-окно
        //    ColorOS морозит ввод при любых флагах, а оверлей — нет (проверено на
        //    блокировке и ползунком непрозрачности). На блокировке дополнительно
        //    будим экран, чтобы карточку было видно.
        if (locked && !pm.isInteractive) {
            try {
                val wl = pm.newWakeLock(
                    android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                        android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "opredelitel:incoming"
                )
                wl.acquire(5_000)
            } catch (e: Exception) {
                EventLog.log(app, "звонок: пробуждение экрана не удалось: ${e.message}")
            }
        }
        if (CallOverlay.allowed(app)) {
            CallOverlay.show(
                app, result.title, pretty, result.kindLabel,
                force = true, forCall = true, locked = locked
            )
        } else {
            EventLog.log(app, "оверлей: нет разрешения — включаем баннер")
            Notifier.showCall(app, pretty, result)
        }

        // 4) онлайн-сверка оператора «на лету» (при наличии сети)
        if (OnlineChecker.netAvailable(app)) {
            Thread {
                val on = OnlineChecker.check(national) ?: run {
                    EventLog.log(app, "онлайн: проверка не удалась")
                    return@Thread
                }
                NumberDb.setCache(national, on.operator, on.region)
                val fresh = NumberDb.lookup(national) ?: return@Thread
                if (fresh.title != result.title) {
                    IncomingCardActivity.update(fresh.title, pretty, fresh.kindLabel)
                    CallOverlay.updateTitle(app, fresh.title)
                    EventLog.log(app, "онлайн: оператор уточнён → ${fresh.title}")
                } else {
                    EventLog.log(app, "онлайн: сверка совпала с базой")
                }
            }.start()
        }
    }
}
