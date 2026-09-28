package com.kas.pulse.ui.scan

import android.annotation.SuppressLint
import android.bluetooth.le.ScanResult
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.kas.pulse.R

class DeviceListAdapter(
    private val onDeviceSelected: (ScanResult) -> Unit
) : RecyclerView.Adapter<DeviceListAdapter.DeviceViewHolder>() {

    private val items = mutableListOf<ScanResult>()

    @SuppressLint("MissingPermission")
    fun addOrUpdate(result: ScanResult) {
        val idx = items.indexOfFirst { it.device.address == result.device.address }
        if (idx >= 0) {
            items[idx] = result
            notifyItemChanged(idx)
        } else {
            items.add(result)
            notifyItemInserted(items.size - 1)
        }
    }

    fun clear() {
        items.clear()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DeviceViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_ble_device, parent, false)
        return DeviceViewHolder(view)
    }

    override fun onBindViewHolder(holder: DeviceViewHolder, position: Int) {
        holder.bind(items[position], onDeviceSelected)
    }

    override fun getItemCount() = items.size

    class DeviceViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvName: TextView = itemView.findViewById(R.id.tvDeviceName)
        private val tvAddress: TextView = itemView.findViewById(R.id.tvDeviceAddress)
        private val tvRssi: TextView = itemView.findViewById(R.id.tvDeviceRssi)

        @SuppressLint("MissingPermission")
        fun bind(result: ScanResult, onClick: (ScanResult) -> Unit) {
            val name = result.device.name?.takeIf { it.isNotBlank() } ?: "Неизвестное устройство"
            tvName.text = name
            tvAddress.text = result.device.address
            val rssiBar = when {
                result.rssi >= -60 -> "●●●●●"
                result.rssi >= -70 -> "●●●●○"
                result.rssi >= -80 -> "●●●○○"
                result.rssi >= -90 -> "●●○○○"
                else -> "●○○○○"
            }
            tvRssi.text = "$rssiBar  ${result.rssi} dBm"
            itemView.setOnClickListener { onClick(result) }
        }
    }
}
