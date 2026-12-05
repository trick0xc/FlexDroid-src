package app.flexdroid.ui

import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.materialswitch.MaterialSwitch
import app.flexdroid.R

/** One line of any list in the app. Optional parts are hidden when null. */
class Row(
    val title: CharSequence,
    val subtitle: CharSequence? = null,
    val extra: CharSequence? = null,
    /** Package whose launcher icon is shown at the start of the row. */
    val iconPackage: String? = null,
    /** Shows a switch in this state when not null. */
    val checked: Boolean? = null,
    /** Shows a check mark at the end of the row. */
    val selected: Boolean = false,
    /** Uses a monospace face for the title, for method signatures. */
    val code: Boolean = false,
    /** Draws the row faded, for something that is switched off. */
    val dim: Boolean = false,
    /** Shows an arrow at the end: the row opens something (a class) instead of being selected. */
    val chevron: Boolean = false,
    /** Colour of the title, or null for the normal text colour. */
    val titleColor: Int? = null,
    /** Text of a pill button at the end of the row, or null for none. */
    val action: CharSequence? = null,
    /** Colour of the third line, or null for the accent colour. */
    val extraColor: Int? = null,
    /** A small line above the title: the app a patch belongs to. */
    val overline: CharSequence? = null,
    /** Draws the row on a lighter band, as Flex does with patches that are on. */
    val highlight: Boolean = false,
    /** A heading band between groups of rows, as in Flex's lists; only the title is shown. */
    val section: Boolean = false,
    val payload: Any? = null
)

class RowAdapter(
    private val onClick: (Row) -> Unit,
    private val onLongClick: ((Row) -> Unit)? = null,
    private val onToggle: ((Row, Boolean) -> Unit)? = null,
    private val onAction: ((Row) -> Unit)? = null,
    /** Holding the icon starts dragging the row, when the list can be put in order. */
    private val onIconHold: ((RecyclerView.ViewHolder) -> Unit)? = null
) : RecyclerView.Adapter<RowAdapter.Holder>() {

    private var rows: List<Row> = emptyList()
    private val icons = LruCache<String, Drawable>(64)

    /** The rows as shown now, including the order changes made by [move]. */
    val current: List<Row> get() = rows

    /** Moves a row while it is being dragged. */
    fun move(from: Int, to: Int) {
        if (from !in rows.indices || to !in rows.indices) return
        val changed = ArrayList(rows)
        changed.add(to, changed.removeAt(from))
        rows = changed
        notifyItemMoved(from, to)
    }

    fun submit(newRows: List<Row>) {
        rows = newRows
        notifyDataSetChanged()
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.icon)
        val title: TextView = view.findViewById(R.id.title)
        val normalTitleColor: Int = title.currentTextColor
        val subtitle: TextView = view.findViewById(R.id.subtitle)
        val extra: TextView = view.findViewById(R.id.extra)
        val normalExtraColor: Int = extra.currentTextColor
        val toggle: MaterialSwitch = view.findViewById(R.id.toggle)
        val check: TextView = view.findViewById(R.id.check)
        val chevron: TextView = view.findViewById(R.id.chevron)
        val action: TextView = view.findViewById(R.id.action)
        val overline: TextView = view.findViewById(R.id.overline)
        val normalBackground: Drawable? = view.background
        val normalTop: Int = view.paddingTop
        val normalBottom: Int = view.paddingBottom
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.row, parent, false))

    override fun getItemCount(): Int = rows.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        val view = holder.itemView
        // A row that was being swiped or dragged goes back to its place.
        view.translationX = 0f
        view.translationY = 0f
        val tight = (4 * view.resources.displayMetrics.density).toInt()
        view.setPadding(
            view.paddingLeft, if (row.section) tight else holder.normalTop,
            view.paddingRight, if (row.section) tight else holder.normalBottom
        )
        if (row.section) {
            // The band takes the accent colour, a little see-through, over the list's own colour.
            val band = (view.context.getColor(R.color.accent) and 0x00FFFFFF) or 0x59000000
            view.background = android.graphics.drawable.ColorDrawable(band)
            view.foreground = null
            view.alpha = 1f
            holder.title.text = row.title
            holder.title.setTextColor(android.graphics.Color.WHITE)
            holder.title.typeface = Typeface.DEFAULT_BOLD
            listOf(holder.icon, holder.subtitle, holder.extra, holder.toggle, holder.check, holder.chevron,
                holder.action, holder.overline).forEach { it.visibility = View.GONE }
            holder.toggle.setOnCheckedChangeListener(null)
            view.setOnClickListener(null)
            view.setOnLongClickListener(null)
            view.isClickable = false
            return
        }
        view.background = holder.normalBackground
        holder.title.text = row.title
        holder.title.setTextColor(row.titleColor ?: holder.normalTitleColor)
        holder.itemView.alpha = if (row.dim) 0.45f else 1f
        holder.title.typeface = if (row.code) Typeface.MONOSPACE else Typeface.DEFAULT
        holder.check.visibility = if (row.selected) View.VISIBLE else View.GONE
        holder.chevron.visibility = if (row.chevron) View.VISIBLE else View.GONE
        bindText(holder.action, row.action)
        bindText(holder.overline, row.overline)
        holder.itemView.foreground = if (row.highlight) android.graphics.drawable.ColorDrawable(0x16FFFFFF) else null
        holder.action.setOnClickListener { onAction?.invoke(row) }
        bindText(holder.subtitle, row.subtitle)
        bindText(holder.extra, row.extra)
        holder.extra.setTextColor(row.extraColor ?: holder.normalExtraColor)

        val icon = row.iconPackage?.let { loadIcon(holder.itemView, it) }
        holder.icon.visibility = if (row.iconPackage != null) View.VISIBLE else View.GONE
        holder.icon.setImageDrawable(icon)

        // Clear the listener first so recycling a row does not fire it.
        holder.toggle.setOnCheckedChangeListener(null)
        if (row.checked != null) {
            holder.toggle.visibility = View.VISIBLE
            holder.toggle.isChecked = row.checked
            holder.toggle.setOnCheckedChangeListener { _, isChecked -> onToggle?.invoke(row, isChecked) }
        } else {
            holder.toggle.visibility = View.GONE
        }

        if (onIconHold != null) {
            holder.icon.setOnLongClickListener {
                onIconHold.invoke(holder)
                true
            }
        }
        holder.itemView.setOnClickListener { onClick(row) }
        if (onLongClick != null) {
            holder.itemView.setOnLongClickListener {
                onLongClick.invoke(row)
                true
            }
        }
    }

    private fun bindText(view: TextView, text: CharSequence?) {
        view.text = text
        view.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private fun loadIcon(view: View, packageName: String): Drawable? {
        icons.get(packageName)?.let { return it }
        val icon = runCatching { view.context.packageManager.getApplicationIcon(packageName) }.getOrNull()
        if (icon != null) icons.put(packageName, icon)
        return icon
    }
}
