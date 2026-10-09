package ru.kas.opredelitel

import android.Manifest
import android.content.ContentResolver
import android.content.pm.PackageManager
import android.database.Cursor
import android.os.Bundle
import android.provider.CallLog
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CallLogActivity : AppCompatActivity() {

    private lateinit var recycler: RecyclerView
    private lateinit var empty: TextView
    private lateinit var adapter: CallAdapter
    private val items = ArrayList<CallItem>()

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { load() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_call_log)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        recycler = findViewById(R.id.recycler)
        empty = findViewById(R.id.empty)
        adapter = CallAdapter(items)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        load()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun load() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG)
            != PackageManager.PERMISSION_GRANTED
        ) {
            showEmpty("Нужно разрешение «Журнал звонков».\nНажмите сюда, чтобы выдать.")
            empty.setOnClickListener {
                try {
                    permLauncher.launch(Manifest.permission.READ_CALL_LOG)
                } catch (e: Exception) {
                }
            }
            try {
                permLauncher.launch(Manifest.permission.READ_CALL_LOG)
            } catch (e: Exception) {
            }
            return
        }

        items.clear()
        var error: String? = null
        try {
            queryCalls()?.use { c -> parseCursor(c) }
        } catch (e: Exception) {
            error = e.message ?: e.javaClass.simpleName
        }

        adapter.notifyDataSetChanged()
        when {
            items.isNotEmpty() -> empty.visibility = View.GONE
            error != null -> showEmpty("Не удалось прочитать журнал:\n$error")
            else -> showEmpty("Журнал пуст")
        }
    }

    /** Официальный способ (API 26+): сортировка и лимит через Bundle-аргументы. */
    private fun queryCalls(): Cursor? {
        val proj = arrayOf(
            CallLog.Calls.NUMBER,
            CallLog.Calls.DATE,
            CallLog.Calls.TYPE,
            CallLog.Calls.CACHED_NAME
        )
        return try {
            val args = Bundle().apply {
                putStringArrayList(
                    ContentResolver.QUERY_ARG_SORT_COLUMNS,
                    arrayListOf(CallLog.Calls.DATE)
                )
                putInt(
                    ContentResolver.QUERY_ARG_SORT_DIRECTION,
                    ContentResolver.QUERY_SORT_DIRECTION_DESCENDING
                )
                putInt(ContentResolver.QUERY_ARG_LIMIT, MAX_ITEMS)
            }
            contentResolver.query(CallLog.Calls.CONTENT_URI, proj, args, null)
        } catch (e: Exception) {
            // запасной вариант для нестандартных провайдеров (без LIMIT в sortOrder!)
            contentResolver.query(
                CallLog.Calls.CONTENT_URI, proj, null, null,
                CallLog.Calls.DATE + " DESC"
            )
        }
    }

    private fun parseCursor(c: Cursor) {
        val fmt = SimpleDateFormat("dd.MM  HH:mm", Locale.getDefault())
        val iNum = c.getColumnIndex(CallLog.Calls.NUMBER)
        val iDate = c.getColumnIndex(CallLog.Calls.DATE)
        val iType = c.getColumnIndex(CallLog.Calls.TYPE)
        val iName = c.getColumnIndex(CallLog.Calls.CACHED_NAME)
        while (items.size < MAX_ITEMS && c.moveToNext()) {
            try {
                val num = if (iNum >= 0) c.getString(iNum) else null
                val date = if (iDate >= 0) fmt.format(Date(c.getLong(iDate))) else ""
                val type = if (iType >= 0) typeLabel(c.getInt(iType)) else ""
                val cached = if (iName >= 0) c.getString(iName) else null

                val res = NumberDb.lookup(num)
                val label = when {
                    !cached.isNullOrBlank() -> cached + (res?.let { " · ${it.title}" } ?: "")
                    res != null -> res.title
                    num == null -> ""
                    else -> "Нет данных"
                }
                val display = if (num == null) "Скрытый номер" else NumberDb.pretty(num)
                items.add(CallItem(display, label, date, type))
            } catch (e: Exception) {
                // пропускаем проблемную строку
            }
        }
    }

    private fun showEmpty(text: String) {
        empty.visibility = View.VISIBLE
        empty.text = text
        empty.setOnClickListener(null)
        empty.isClickable = false
    }

    private fun typeLabel(t: Int): String = when (t) {
        CallLog.Calls.INCOMING_TYPE -> "Входящий"
        CallLog.Calls.OUTGOING_TYPE -> "Исходящий"
        CallLog.Calls.MISSED_TYPE -> "Пропущенный"
        CallLog.Calls.VOICEMAIL_TYPE -> "Голосовая почта"
        CallLog.Calls.REJECTED_TYPE -> "Отклонённый"
        CallLog.Calls.BLOCKED_TYPE -> "Заблокирован"
        else -> "Звонок"
    }

    companion object {
        private const val MAX_ITEMS = 200
    }
}
