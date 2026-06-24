package com.openicar.diagnostic.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import com.openicar.diagnostic.R
import com.openicar.diagnostic.records.ComboRecordSummary

class RecordListAdapter(
    context: Context,
    private var items: List<ComboRecordSummary>
) : BaseAdapter() {
    private val inflater = LayoutInflater.from(context)

    fun submitList(records: List<ComboRecordSummary>) {
        items = records
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): ComboRecordSummary = items[position]
    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: inflater.inflate(R.layout.item_record, parent, false)
        val record = getItem(position)
        view.findViewById<TextView>(R.id.titleText).text = record.info.title.ifBlank {
            record.folderName
        }
        view.findViewById<TextView>(R.id.metaText).text =
            "${record.info.carType.ifBlank { "Unknown vehicle" }}  |  " +
                "${record.info.recordTime}  |  ${record.info.appVersion}  |  " +
                "${record.info.recordTotal} rows"
        view.findViewById<TextView>(R.id.pathText).text = record.info.path
        return view
    }
}
