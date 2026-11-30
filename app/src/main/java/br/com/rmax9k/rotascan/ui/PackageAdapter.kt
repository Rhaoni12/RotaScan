package br.com.rmax9k.rotascan.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import br.com.rmax9k.rotascan.data.PackageEntity
import br.com.rmax9k.rotascan.databinding.ItemPackageBinding

class PackageAdapter(
    private val onDelete: (PackageEntity) -> Unit
) : RecyclerView.Adapter<PackageAdapter.VH>() {

    private var items: List<PackageEntity> = emptyList()

    fun submitList(list: List<PackageEntity>) {
        items = list
        notifyDataSetChanged()
    }

    inner class VH(val binding: ItemPackageBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemPackageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val qtyTag = if (item.packageCount > 1) "[${item.packageCount}x] " else ""
        holder.binding.tvAddress.text = "$qtyTag${item.street}, ${item.number.ifBlank { "S/N" }}"
        val recPart = if (item.recipientName.isNotBlank()) "${item.recipientName} • " else ""
        holder.binding.tvDetails.text = "$recPart${item.city}/${item.state} - CEP: ${item.postalCode} | ${item.complement}"
        if (item.isValidated) {
            holder.binding.tvStatus.text = "VALIDADO (${item.validationSource})"
            holder.binding.tvStatus.setTextColor(Color.parseColor("#2E7D32"))
        } else {
            holder.binding.tvStatus.text = "PENDENTE (OCR)"
            holder.binding.tvStatus.setTextColor(Color.parseColor("#E65100"))
        }
        holder.binding.btnDelete.setOnClickListener { onDelete(item) }
    }

    override fun getItemCount() = items.size
}
