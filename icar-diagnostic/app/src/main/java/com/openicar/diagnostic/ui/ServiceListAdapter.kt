package com.openicar.diagnostic.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.model.ServiceOption

class ServiceListAdapter(
    context: Context,
    private var items: List<ServiceOption>
) : BaseAdapter() {
    private val inflater = LayoutInflater.from(context)

    fun submitList(newItems: List<ServiceOption>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): ServiceOption = items[position]
    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: inflater.inflate(R.layout.item_service, parent, false)
        val item = getItem(position)
        view.findViewById<TextView>(R.id.codeText).text = item.code
        view.findViewById<TextView>(R.id.nameText).text = item.name
        view.findViewById<TextView>(R.id.groupText).text = item.group
        return view
    }
}
