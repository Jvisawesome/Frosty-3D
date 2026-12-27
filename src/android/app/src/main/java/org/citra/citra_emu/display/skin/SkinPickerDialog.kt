// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.skin

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.R as MaterialR
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import org.citra.citra_emu.R

/** A sheet with a picture of every built-in skin. Tapping one picks it. */
class SkinPickerDialog(
    context: Context,
    private val currentId: String?,
    private val lidWanted: Boolean,
    private val onLidChanged: (Boolean) -> Unit,
    private val foldWanted: Boolean,
    private val onFoldChanged: (Boolean) -> Unit,
    private val insertWanted: Boolean,
    private val onInsertChanged: (Boolean) -> Unit,
    private val onTvSkins: () -> Unit,
    private val onPicked: (String) -> Unit
) : BottomSheetDialog(context) {
    private val entries = Skin.catalog(context)
    private val thumbnails = LruCache<String, Bitmap>(16)

    private fun dp(value: Int) = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics
    ).toInt()

    init {
        val primary = MaterialColors.getColor(context, MaterialR.attr.colorPrimary, Color.WHITE)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(16))
        }
        content.addView(
            TextView(context).apply {
                setText(R.string.skin_picker_title)
                TextViewCompat.setTextAppearance(
                    this,
                    MaterialR.style.TextAppearance_Material3_HeadlineSmall
                )
            }
        )
        content.addView(
            TextView(context).apply {
                setText(R.string.skin_picker_subtitle)
                TextViewCompat.setTextAppearance(
                    this,
                    MaterialR.style.TextAppearance_Material3_BodyMedium
                )
                alpha = 0.75f
                setPadding(0, dp(4), 0, dp(16))
            }
        )

        val rowParams = {
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        content.addView(
            switchRow(
                R.string.skin_insert_title,
                R.string.skin_insert_description,
                insertWanted,
                onInsertChanged
            ),
            rowParams()
        )
        content.addView(
            switchRow(
                R.string.skin_fold_title,
                R.string.skin_fold_description,
                foldWanted,
                onFoldChanged
            ),
            rowParams()
        )
        content.addView(
            switchRow(
                R.string.skin_lid_title,
                R.string.skin_lid_description,
                lidWanted,
                onLidChanged
            ),
            rowParams()
        )
        content.addView(
            row(R.string.tv_skin_title, R.string.tv_skin_description).apply {
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dismiss()
                    onTvSkins()
                }
            },
            rowParams().apply { bottomMargin = dp(14) }
        )

        val columns = if (context.resources.configuration.screenWidthDp >= 600) 4 else 3
        val grid = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, columns)
            adapter = Adapter(primary)
            clipToPadding = false
            isNestedScrollingEnabled = true
        }
        content.addView(
            grid,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        setContentView(content)
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true
    }

    private fun switchRow(
        title: Int,
        description: Int,
        checked: Boolean,
        onChange: (Boolean) -> Unit
    ) = row(title, description).apply {
        addView(
            MaterialSwitch(context).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, value -> onChange(value) }
            }
        )
    }

    private fun row(title: Int, description: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(10), dp(8), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(
                MaterialColors.getColor(
                    context,
                    MaterialR.attr.colorSurfaceVariant,
                    Color.DKGRAY
                )
            )
        }
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(
            TextView(context).apply {
                setText(title)
                TextViewCompat.setTextAppearance(
                    this,
                    MaterialR.style.TextAppearance_Material3_TitleSmall
                )
            }
        )
        texts.addView(
            TextView(context).apply {
                setText(description)
                TextViewCompat.setTextAppearance(
                    this,
                    MaterialR.style.TextAppearance_Material3_BodySmall
                )
                alpha = 0.7f
            }
        )
        addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private class Holder(
        val card: MaterialCardView,
        val picture: ImageView,
        val badge: TextView,
        val name: TextView,
        val family: TextView
    ) : RecyclerView.ViewHolder(card)

    private inner class Adapter(private val primary: Int) : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = entries.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val context = parent.context
            val card = MaterialCardView(context).apply {
                radius = dp(18).toFloat()
                cardElevation = 0f
                setCardBackgroundColor(
                    MaterialColors.getColor(
                        context,
                        MaterialR.attr.colorSurfaceVariant,
                        Color.DKGRAY
                    )
                )
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) }
                isClickable = true
                isFocusable = true
            }
            val column = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(10))
            }
            val frame = FrameLayout(context)
            val picture = object : ImageView(context) {
                override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                    val width = MeasureSpec.getSize(widthSpec)
                    // The skins are 1848 x 2448
                    setMeasuredDimension(width, width * 2448 / 1848)
                }
            }.apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = dp(10).toFloat() }
            }
            frame.addView(picture)
            val badge = TextView(context).apply {
                setText(R.string.skin_picker_current)
                setTextColor(Color.WHITE)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(8), dp(3), dp(8), dp(3))
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(primary)
                }
            }
            frame.addView(
                badge,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply { setMargins(0, dp(6), dp(6), 0) }
            )
            column.addView(frame)
            val name = TextView(context).apply {
                TextViewCompat.setTextAppearance(
                    this,
                    MaterialR.style.TextAppearance_Material3_TitleSmall
                )
                setPadding(dp(2), dp(8), dp(2), 0)
                maxLines = 1
            }
            val family = TextView(context).apply {
                TextViewCompat.setTextAppearance(
                    this,
                    MaterialR.style.TextAppearance_Material3_BodySmall
                )
                alpha = 0.7f
                setPadding(dp(2), 0, dp(2), 0)
                maxLines = 1
            }
            column.addView(name)
            column.addView(family)
            card.addView(column)
            return Holder(card, picture, badge, name, family)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val entry = entries[position]
            val current = entry.id == currentId
            holder.name.text = entry.name
            holder.family.text = entry.family
            holder.family.visibility = if (entry.family.isEmpty()) View.GONE else View.VISIBLE
            holder.badge.visibility = if (current) View.VISIBLE else View.GONE
            holder.card.strokeWidth = if (current) dp(3) else 0
            holder.card.setStrokeColor(ColorStateList.valueOf(primary))
            val bitmap = thumbnails.get(entry.id)
                ?: Skin.loadThumbnail(context, entry.id)?.also { thumbnails.put(entry.id, it) }
            holder.picture.setImageBitmap(bitmap)
            holder.card.contentDescription = "${entry.name} ${entry.family}"
            holder.card.setOnClickListener {
                dismiss()
                onPicked(entry.id)
            }
        }
    }
}
