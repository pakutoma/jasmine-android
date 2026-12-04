package net.pakutoma.jasmine.learning.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.learning.database.LearnEntity

class LearnDictionaryAdapter(
    private val onItemClicked: (LearnEntity) -> Unit,
) : ListAdapter<LearnEntity, LearnDictionaryAdapter.LearnDictionaryViewHolder>(LearnEntityDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LearnDictionaryViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.learn_dictionary_item, parent, false)
        return LearnDictionaryViewHolder(view)
    }

    override fun onBindViewHolder(holder: LearnDictionaryViewHolder, position: Int) {
        val item = getItem(position)
        holder.bind(item)
        holder.itemView.setOnClickListener {
            onItemClicked(item)
        }
    }

    class LearnDictionaryViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val outputTextView: TextView = itemView.findViewById(R.id.text_view_output)
        private val inputTextView: TextView = itemView.findViewById(R.id.text_view_input)

        fun bind(entry: LearnEntity) {
            outputTextView.text = entry.out
            inputTextView.text = entry.input
        }
    }
}

private class LearnEntityDiffCallback : DiffUtil.ItemCallback<LearnEntity>() {
    override fun areItemsTheSame(oldItem: LearnEntity, newItem: LearnEntity): Boolean {
        return if (oldItem.id != null && newItem.id != null) {
            oldItem.id == newItem.id
        } else {
            oldItem.input == newItem.input && oldItem.out == newItem.out
        }
    }

    override fun areContentsTheSame(oldItem: LearnEntity, newItem: LearnEntity): Boolean {
        return oldItem == newItem
    }
}
