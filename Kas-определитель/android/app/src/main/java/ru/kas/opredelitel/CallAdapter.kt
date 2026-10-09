package ru.kas.opredelitel

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

data class CallItem(
    val number: String,
    val label: String,
    val date: String,
    val type: String
)

class CallAdapter(private val items: List<CallItem>) :
    RecyclerView.Adapter<CallAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val number: TextView = v.findViewById(R.id.call_number)
        val label: TextView = v.findViewById(R.id.call_label)
        val date: TextView = v.findViewById(R.id.call_date)
        val type: TextView = v.findViewById(R.id.call_type)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_call, parent, false)
        return VH(v)
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val it = items[position]
        holder.number.text = it.number
        holder.label.text = it.label
        holder.label.visibility = if (it.label.isEmpty()) View.GONE else View.VISIBLE
        holder.date.text = it.date
        holder.type.text = it.type
    }
}
