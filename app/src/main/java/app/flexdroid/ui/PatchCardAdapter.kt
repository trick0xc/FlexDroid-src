package app.flexdroid.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.materialswitch.MaterialSwitch
import app.flexdroid.R
import app.flexdroid.model.Patch

/**
 * The home grid: a "create" card followed by one coloured card per patch.
 * Each patch keeps the same colour, picked from its id.
 */
class PatchCardAdapter(
    private val onCreate: () -> Unit,
    private val onOpen: (Patch) -> Unit,
    private val onLongClick: (Patch) -> Unit,
    private val onToggle: (Patch, Boolean) -> Unit
) : RecyclerView.Adapter<PatchCardAdapter.Holder>() {

    private var patches: List<Patch> = emptyList()

    /** The create card is hidden while a search is active. */
    private var showCreate = true

    fun submit(newPatches: List<Patch>, withCreateCard: Boolean) {
        patches = newPatches
        showCreate = withCreateCard
        notifyDataSetChanged()
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val card: View = view.findViewById(R.id.card)
        val plus: TextView = view.findViewById(R.id.plus)
        val icon: ImageView = view.findViewById(R.id.icon)
        val title: TextView = view.findViewById(R.id.title)
        val subtitle: TextView = view.findViewById(R.id.subtitle)
        val toggle: MaterialSwitch = view.findViewById(R.id.toggle)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_card, parent, false))

    override fun getItemCount(): Int = patches.size + if (showCreate) 1 else 0

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val context = holder.itemView.context
        val radius = 18 * context.resources.displayMetrics.density
        holder.toggle.setOnCheckedChangeListener(null)

        if (showCreate && position == 0) {
            holder.card.background = GradientDrawable().apply {
                setColor(context.getColor(R.color.surface))
                cornerRadius = radius
            }
            holder.card.alpha = 1f
            holder.plus.visibility = View.VISIBLE
            holder.icon.visibility = View.GONE
            holder.subtitle.visibility = View.GONE
            holder.toggle.visibility = View.GONE
            holder.title.setText(R.string.create_patch)
            holder.title.setTextColor(holder.plus.currentTextColor)
            holder.card.setOnClickListener { onCreate() }
            holder.card.setOnLongClickListener(null)
            return
        }

        val patch = patches[position - if (showCreate) 1 else 0]
        val colors = GRADIENTS[(patch.id.hashCode() and Int.MAX_VALUE) % GRADIENTS.size]
        holder.card.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = radius
        }
        // A patch that is switched off looks faded.
        holder.card.alpha = if (patch.enabled) 1f else 0.55f

        holder.plus.visibility = View.GONE
        holder.icon.visibility = View.VISIBLE
        holder.icon.setImageDrawable(
            runCatching { context.packageManager.getApplicationIcon(patch.packageName) }.getOrNull()
        )
        holder.title.text = patch.name
        holder.title.setTextColor(Color.WHITE)
        holder.subtitle.visibility = View.VISIBLE
        holder.subtitle.text = Apps.label(context, patch.packageName)
        holder.subtitle.setTextColor(Color.WHITE)

        holder.toggle.visibility = View.VISIBLE
        holder.toggle.isChecked = patch.enabled
        holder.toggle.setOnCheckedChangeListener { _, checked -> onToggle(patch, checked) }

        holder.card.setOnClickListener { onOpen(patch) }
        holder.card.setOnLongClickListener {
            onLongClick(patch)
            true
        }
    }

    private companion object {
        fun gradient(start: String, end: String) = intArrayOf(Color.parseColor(start), Color.parseColor(end))

        val GRADIENTS = listOf(
            gradient("#C471ED", "#8B3FE8"),
            gradient("#21D4C6", "#5B7FE8"),
            gradient("#F6C56B", "#F2817F"),
            gradient("#4FD18B", "#1FA2C4"),
            gradient("#FF8FB1", "#F2596B"),
            gradient("#7FA8FF", "#5A5CE6")
        )
    }
}
