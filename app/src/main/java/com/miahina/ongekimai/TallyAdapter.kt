package com.miahina.ongekimai

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.miahina.ongekimai.databinding.ItemTallyResultBinding
import java.util.Locale

class TallyAdapter(private val resultList: List<TallyResult>) :
    RecyclerView.Adapter<TallyAdapter.ViewHolder>() {

    // ViewBinding を使用するように ViewHolder を変更
    class ViewHolder(val binding: ItemTallyResultBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemTallyResultBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = resultList[position]
        holder.binding.tvDate.text = item.date
        holder.binding.tvCount.text = String.format(Locale.getDefault(), "%,d 回", item.count)
        holder.binding.tvCost.text = String.format(Locale.getDefault(), "%,d 円", item.cost)
    }

    override fun getItemCount(): Int = resultList.size
}
